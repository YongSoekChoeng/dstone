package net.dstone.ai.sm.run;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.FileSystemUtils;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.sm.security.SmAccessPolicy;
import net.dstone.ai.api.dto.PendingApproval;
import net.dstone.ai.api.service.WorkFlowExecutionService;
import net.dstone.ai.common.consts.Constants;
import net.dstone.ai.common.consts.WorkFlowExecutionStatus;
import net.dstone.ai.common.definition.workflow.WorkFlowDefinition;
import net.dstone.ai.common.definition.workflow.step.StepDefinition;
import net.dstone.ai.common.expression.ContextResolver;
import net.dstone.ai.common.expression.DecisionText;
import net.dstone.ai.common.registry.WorkFlowRegistry;
import net.dstone.ai.runtime.definitionset.DefinitionSets;
import net.dstone.ai.common.security.ApiKeyAuthFilter;
import net.dstone.ai.runtime.workflow.execution.StepHistoryEntry;
import net.dstone.ai.runtime.workflow.execution.WorkFlowContext;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.sm.common.SmSettings;
import net.dstone.ai.sm.common.SmStore;
import net.dstone.ai.sm.request.SmContent;
import net.dstone.ai.sm.request.SmRequestService;
import net.dstone.ai.sm.request.SmStatus;
import net.dstone.ai.sm.security.SmUser;
import net.dstone.common.core.BaseObject;
import net.dstone.common.utils.StringUtil;

/**
 * <pre>
 * 업무 요청과 Workflow 실행을 잇습니다.
 * - 검토용 실행(REVIEW): 전산 담당자가 요청을 판단할 분석 문서를 만듭니다. 승인해 설계로 넘기지는 않습니다.
 *   전산 담당자는 의견을 주어 문서를 고칠 수 있습니다.
 * - 본 실행(MAIN): 확정된 요청을 처음부터 실행합니다. 설계자와 개발자가 실행 관리 화면에서 승인합니다.
 * - 새 실행은 앞선 실행의 분석 문서를 이어받습니다. 검토하며 바로잡은 내용이 사라지지 않게 하기 위해서입니다.
 * </pre>
 */
@Service
public class SmRunService extends BaseObject {

	public static final String REVIEW = "REVIEW";
	public static final String MAIN = "MAIN";

	/** 검토용 분석 상태: 끝낸 분석이 없음 / 분석 뒤에 요청이 바뀜 / 지금 요청 내용으로 분석함 */
	public static final String ANALYSIS_NONE = "NONE";
	public static final String ANALYSIS_STALE = "STALE";
	public static final String ANALYSIS_CURRENT = "CURRENT";

	private static final long MAX_DOCUMENT_BYTES = 1024L * 1024;

	/** 요청 폴더 아래, 다음 실행에 넘길 문서를 두는 폴더. sm-workflow가 읽는 이름입니다. */
	private static final String CARRY_OVER_FOLDER = "carry-over";
	/** 그 폴더에 함께 두는, 앞선 실행에서 사람이 정한 것. sm-workflow가 읽는 이름입니다. */
	private static final String EARLIER_DECISIONS = "earlier-decisions.md";
	/** 도우미의 점검이 설계로 넘긴 것을 모은 파일 */
	private static final String CHECK_NOTES = "check-notes.json";
	/** 점검이 찾은 것 가운데 만드는 방법으로 풀 것. 도우미 말의 detail과 CHECK_NOTES의 칸 이름입니다 */
	public static final String FOR_DESIGN = "forDesign";

	private final ObjectMapper objectMapper = new ObjectMapper();

	@Autowired
	private SmStore store;
	@Autowired
	private SmSettings settings;
	@Autowired
	private SmRequestService requestService;
	@Autowired
	private WorkFlowExecutionService executionService;
	@Autowired
	private WorkFlowRegistry workFlowRegistry;
	@Autowired
	private DefinitionSets definitionSets;
	@Autowired
	private SmAccessPolicy accessPolicy;

	/**
	 * 실행마다 이 사람이 지금 결정하고 조작할 수 있는지(canAct)를 담습니다. 화면은 이 값으로 버튼을 보입니다.
	 * 규칙은 서버가 거절할 때와 같은 SmAccessPolicy를 씁니다.
	 */
	public List<Map<String, Object>> markActions(List<Map<String, Object>> runs, Object requestStatus, SmUser user) {
		for (Map<String, Object> run : runs) {
			boolean canAct = false;
			if (!"UNKNOWN".equals(run.get("status"))) {
				WorkFlowExecution execution = this.executionService.find(SmContent.text(run.get("executionId")));
				canAct = user.admin() || this.accessPolicy.denyOperate(execution, user.userId()) == null;
			}
			run.put("canAct", Boolean.valueOf(canAct));
			// 담당자인데도 현업을 기다리느라 못 하는 경우, 화면이 이유를 보여 줍니다.
			run.put("lockReason", !canAct && REVIEW.equals(run.get("runType")) ? SmStatus.lockReason(requestStatus) : null);
		}
		return runs;
	}

	public String startReview(String requestId, SmUser user) {
		Map<String, Object> request = this.requestService.requireOps(requestId, user);
		SmRequestService.requireUnlocked(request, user);
		if (!List.of(SmStatus.REVIEW, SmStatus.FEEDBACK, SmStatus.CONFIRM_WAIT).contains(request.get("status"))) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "검토 중인 요청만 분석할 수 있습니다.");
		}
		synchronized (this) {
			this.stopReviews(requestId, user.userId(), true);
			return this.start(requestId, REVIEW, user.userId());
		}
	}

	/**
	 * <pre>
	 * 지금 요청 내용을 검토용 분석이 보았는지 알려 줍니다(ANALYSIS_*).
	 * 요구 명세 승인(review-done-step)까지 간 가장 최근 검토용 실행을 봅니다. 그 실행을 시작한 뒤에
	 * 요청 내용이 바뀌었거나 현업이 답변 또는 첨부를 더했으면 STALE입니다.
	 * </pre>
	 *
	 * @param request 요청 행(requestId, revision)
	 * @param runs    runs(requestId)의 결과(최근 것부터)
	 */
	public String analysisState(Map<String, Object> request, List<Map<String, Object>> runs) {
		Map<String, Object> run = this.analyzedRun(runs);
		return run == null ? ANALYSIS_NONE : this.isChangedSince(request, run) ? ANALYSIS_STALE : ANALYSIS_CURRENT;
	}

	/** 요구 명세까지 만든 가장 최근 검토용 실행. 없으면 null */
	private Map<String, Object> analyzedRun(List<Map<String, Object>> runs) {
		for (Map<String, Object> run : runs) {
			if (REVIEW.equals(run.get("runType")) && this.isAnalyzed(run)) {
				return run;
			}
		}
		return null;
	}

	/**
	 * <pre>
	 * 확정하기 전에 보는 '이렇게 만듭니다'(SpecPlan). 검토자와 현업이 같은 것을 봅니다.
	 * 지금 요청 내용을 본 분석이 없으면 빈 맵입니다. 지난 내용으로 만든 것을 보고 확정하면 안 됩니다.
	 * </pre>
	 */
	public Map<String, Object> plan(Map<String, Object> request) {
		Map<String, Object> run = this.analyzedRun(this.runs(SmContent.text(request.get("requestId"))));
		File folder = run == null || this.isChangedSince(request, run) ? null : this.workFolderOf(SmContent.text(run.get("executionId")));
		File spec = folder == null ? null : new File(folder, this.settings.specDocument());
		if (spec == null || !spec.isFile()) {
			return Map.of();
		}
		try {
			return SpecPlan.of(this.objectMapper.readValue(spec, Map.class));
		} catch (IOException e) {
			throw new IllegalStateException("요구 명세를 읽지 못했습니다: " + spec, e);
		}
	}

	/**
	 * <pre>
	 * 현업에게 확정을 요청합니다. 지금 요청 내용을 분석하지 않았으면 그대로 보내는 사유가 있어야 하고,
	 * 사유는 요청 이력에 남습니다.
	 * </pre>
	 */
	public void requestConfirm(String requestId, SmUser user, String reason) {
		this.requireIdle(requestId, user);
		Map<String, Object> request = this.requestService.require(requestId, user);
		String state = this.analysisState(request, this.runs(requestId));
		String skipped = null;
		if (!ANALYSIS_CURRENT.equals(state)) {
			if (StringUtil.isEmpty(reason) || reason.trim().isEmpty()) {
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST, (ANALYSIS_NONE.equals(state) ? "검토용 분석을 하지 않았습니다." : "분석한 뒤에 요청 내용이 바뀌었습니다.")
					+ " 이대로 확정을 요청하시려면 사유를 적어 주십시오.");
			}
			skipped = (ANALYSIS_NONE.equals(state) ? "분석 없이 요청: " : "내용이 바뀐 뒤 다시 분석하지 않고 요청: ") + reason.trim();
		}
		this.requestService.requestConfirm(requestId, user, skipped);
	}

	/** 요구 명세 승인을 기다리고 있거나, 그 step을 지나간 실행인지 */
	private boolean isAnalyzed(Map<String, Object> run) {
		String status = SmContent.text(run.get("status"));
		if (isActive(status) || "UNKNOWN".equals(status)) {
			return false;
		}
		String doneStep = this.settings.reviewDoneStep();
		if (doneStep.equals(run.get("pendingStepId"))) {
			return true;
		}
		for (StepHistoryEntry entry : this.executionService.history(SmContent.text(run.get("executionId")))) {
			if (doneStep.equals(entry.stepId())) {
				return true;
			}
		}
		return false;
	}

	private boolean isChangedSince(Map<String, Object> request, Map<String, Object> run) {
		Number analyzed = (Number) run.get("requestRevision");
		// 리비전을 남기기 전의 실행은 무엇을 보았는지 알 수 없어 바뀐 것으로 봅니다.
		if (analyzed == null || analyzed.intValue() != ((Number) request.get("revision")).intValue()) {
			return true;
		}
		Date started = (Date) run.get("createdAt");
		Map<String, Object> key = SmStore.params("requestId", request.get("requestId"));
		return isAnyAfter(this.store.list("selectFeedbackList", key), "answeredAt", started)
			|| isAnyAfter(this.store.list("selectAttachmentList", key), "createdAt", started);
	}

	private static boolean isAnyAfter(List<Map<String, Object>> rows, String column, Date time) {
		for (Map<String, Object> row : rows) {
			Date value = (Date) row.get(column);
			if (value != null && value.after(time)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * <pre>
	 * 분석이나 설계·개발이 도는 동안(대기 포함)에는 전산 담당자도 요청을 바꿀 수 없습니다.
	 * 실행은 시작할 때의 요청 내용으로 문서를 만들고 있어, 그사이 바꾸면 요청과 문서가 어긋납니다.
	 * </pre>
	 */
	public void requireIdle(String requestId, SmUser user) {
		this.requestService.requireOps(requestId, user);
		for (Map<String, Object> run : this.runs(requestId)) {
			if (isActive(SmContent.text(run.get("status")))) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "실행 중에는 바꿀 수 없습니다. 끝나거나 결정을 기다릴 때 다시 해 주십시오.");
			}
		}
	}

	public String startMain(String requestId, SmUser user, String architectId, String developerId) {
		Map<String, Object> request = this.requestService.requireOps(requestId, user);
		this.requestService.requireAssignable(architectId, SmUser.MENU_DESIGN, "설계자를 선택해 주십시오.");
		this.requestService.requireAssignable(developerId, SmUser.MENU_DEVELOP, "개발자를 선택해 주십시오.");
		synchronized (this) {
			this.sync(request);
			Object status = request.get("status");
			if (!SmStatus.CONFIRMED.equals(status)) {
				Map<String, Object> last = this.latest(requestId, MAIN);
				// 본 실행이 실패하거나 취소된 요청만 다시 시작할 수 있습니다.
				if (!(SmStatus.DESIGN.equals(status) || SmStatus.DEVELOP.equals(status)) || last == null || !isEnded(SmContent.text(last.get("status")))) {
					throw new ResponseStatusException(HttpStatus.CONFLICT, "확정된 요청만 설계를 시작할 수 있습니다.");
				}
			}
			// 검토용 실행이 문서를 고치는 중이면 반쯤 고친 문서를 넘기게 되므로 거절합니다.
			this.stopReviews(requestId, user.userId(), true);
			this.requestService.writeDocument(requestId);
			// 실행 목록의 "내 실행"에 보이도록 설계자가 시작한 실행으로 남깁니다.
			String executionId = this.start(requestId, MAIN, architectId);
			this.requestService.move(request, SmStatus.DESIGN, "설계를 시작함", user.userId(), SmStore.params("architectId", architectId, "developerId", developerId));
			return executionId;
		}
	}

	private String start(String requestId, String runType, String requestedBy) {
		// 문서를 쓰기 전에 읽습니다. 그사이 내용이 바뀌면 "바뀐 것"으로 보는 쪽이 안전합니다.
		Object revision = this.store.one("selectRequest", SmStore.params("requestId", requestId)).get("revision");
		File document = this.requestService.writeDocument(requestId);
		this.carryOver(requestId, document.getParentFile());
		WorkFlowDefinition workflow = this.workFlowRegistry.resolve(this.settings.workflowId(), ApiKeyAuthFilter.CONSOLE_CALLER);
		String input = document.getParentFile().getAbsolutePath().replace('\\', '/');
		String executionId = this.executionService.submitAsync(workflow, UUID.randomUUID().toString(), ApiKeyAuthFilter.CONSOLE_CALLER, input, requestedBy);
		this.store.write("insertRun", SmStore.params("executionId", executionId, "requestId", requestId, "runType", runType, "startedBy", requestedBy,
			"requestRevision", revision));
		return executionId;
	}

	/**
	 * <pre>
	 * 앞선 실행이 만든 분석 문서를 요청 폴더의 carry-over/에 모읍니다. 새 실행의 workflow가 가져다 씁니다.
	 * 문서마다 그 문서가 있는 가장 최근 실행의 것을 고릅니다. 중간에 실패해 문서를 못 만든 실행은 건너뜁니다.
	 * 문서의 기준 사본 폴더({이름}.basis/, 예: 01.customer_requirement.basis/)가 있으면 그 문서와 같은 실행의 것을 함께 옮깁니다.
	 * 기준 사본은 "이 문서를 어느 앞 문서에 맞춰 썼나"라서, 다른 실행의 것과 섞이면 바뀐 곳을 잘못 알게 됩니다.
	 * 앞선 실행에서 사람이 정한 것(decidedText)도 함께 넘깁니다. 문서만 넘기면 새 실행이 그 내용의 근거를 찾지 못해,
	 * 요청서의 예전 답으로 되돌리거나 AI의 추정으로 낮춥니다(2026-12-31).
	 * </pre>
	 */
	private void carryOver(String requestId, File requestFolder) {
		File target = new File(requestFolder, CARRY_OVER_FOLDER);
		List<Map<String, Object>> runs = this.store.list("selectRunList", SmStore.params("requestId", requestId));
		try {
			FileSystemUtils.deleteRecursively(target.toPath());
			for (String name : this.settings.carryOverDocuments()) {
				for (Map<String, Object> run : runs) {
					File folder = this.workFolderOf(SmContent.text(run.get("executionId")));
					File source = folder == null ? null : new File(folder, name);
					if (source != null && source.isFile()) {
						Files.createDirectories(target.toPath());
						Files.copy(source.toPath(), new File(target, name).toPath());
						File basis = new File(folder, basisFolderName(name));
						if (basis.isDirectory()) {
							FileSystemUtils.copyRecursively(basis.toPath(), new File(target, basis.getName()).toPath());
						}
						break;
					}
				}
			}
			if (!runs.isEmpty()) {
				Files.createDirectories(target.toPath());
				Files.writeString(new File(target, EARLIER_DECISIONS).toPath(), this.decidedText(requestId), StandardCharsets.UTF_8);
				Files.writeString(new File(target, CHECK_NOTES).toPath(), this.objectMapper.writeValueAsString(Map.of(FOR_DESIGN,
					this.checkNotes(this.store.list("selectAssistMessageList", SmStore.params("requestId", requestId))))), StandardCharsets.UTF_8);
			}
		} catch (IOException e) {
			// 넘기지 못한 채 시작하면 검토한 내용이 조용히 사라지므로 시작하지 않습니다.
			throw new IllegalStateException("앞선 분석 문서를 넘기지 못했습니다: " + target + " (" + e.getMessage() + ")", e);
		}
	}

	/** 도우미가 가장 최근에 설계로 넘긴 것({problem, where} 목록). 나중 점검이 아무것도 넘기지 않았어도 앞의 것을 씁니다. 점검마다 찾는 것이 달라서입니다. */
	List<?> checkNotes(List<Map<String, Object>> messages) throws IOException {
		for (int i = messages.size() - 1; i >= 0; i--) {
			String detail = SmContent.text(messages.get(i).get("detailJson"));
			if (!detail.isEmpty() && this.objectMapper.readValue(detail, Map.class).get(FOR_DESIGN) instanceof List<?> notes && !notes.isEmpty()) {
				return notes;
			}
		}
		return List.of();
	}

	/**
	 * <pre>
	 * 이 요청의 모든 실행에서, 사람이 문서를 고치는 결정과 함께 적은 의견을 오래된 것부터 모읍니다. 없으면 빈 글입니다.
	 * 의견마다 언제 정했는지를 적습니다. 서로 다르면 나중에 정한 것이 맞습니다.
	 * </pre>
	 */
	public String decidedText(String requestId) {
		StringBuilder text = new StringBuilder();
		Set<?> fixDecisions = ((Map<?, ?>) this.settings.fixGuide().get("decisions")).keySet();
		List<Map<String, Object>> runs = this.store.list("selectRunList", SmStore.params("requestId", requestId));
		for (int i = runs.size() - 1; i >= 0; i--) {
			WorkFlowExecution execution = this.executionService.find(SmContent.text(runs.get(i).get("executionId")));
			if (execution != null) {
				text.append(decidedText(execution.context().get(Constants.WorkFlow.Context.DECISIONS), fixDecisions));
			}
		}
		return text.toString();
	}

	/** 실행 하나의 결정 기록에서 문서를 고치는 결정(fixDecisions)의 의견만 모읍니다. 글 모양은 ${decisions}와 같습니다(리뷰는 승인자가 적힌 것만 사람의 결정으로 봅니다). */
	static String decidedText(Object decisions, Set<?> fixDecisions) {
		StringBuilder text = new StringBuilder();
		if (decisions instanceof List<?> list) {
			for (Object item : list) {
				if (!(item instanceof Map<?, ?> one) || !fixDecisions.contains(one.get("decision"))) {
					continue;
				}
				if (!SmContent.text(one.get("comment")).trim().isEmpty()) {
					String at = SmContent.cut(SmContent.text(one.get("at")).replace('T', ' '), 16).trim();
					text.append("\n").append(at.isEmpty() ? "" : "[" + at + "] ").append(DecisionText.of(one)).append("\n");
				}
			}
		}
		return text.toString();
	}

	/**
	 * <pre>
	 * 이 요청의 모든 실행에서, 사람이 문서를 고치는 결정과 함께 정한 것을 오래된 것부터 한 줄씩 모읍니다.
	 * 명세에 들어가면 요청서에 적힌 것과 구분되지 않으므로 화면이 따로 보여 줍니다.
	 * 줄마다 {executionId, text, question(답일 때만), approver, at}입니다.
	 * </pre>
	 */
	public List<Map<String, Object>> decidedItems(String requestId) {
		List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
		Set<?> fixDecisions = ((Map<?, ?>) this.settings.fixGuide().get("decisions")).keySet();
		List<Map<String, Object>> runs = this.store.list("selectRunList", SmStore.params("requestId", requestId));
		for (int i = runs.size() - 1; i >= 0; i--) {
			String executionId = SmContent.text(runs.get(i).get("executionId"));
			try {
				WorkFlowExecution execution = this.executionService.find(executionId);
				for (Map<String, Object> item : decidedItems(execution.context().get(Constants.WorkFlow.Context.DECISIONS), fixDecisions)) {
					item.put("executionId", executionId);
					items.add(item);
				}
			} catch (RuntimeException e) {
				// 지난 실행 기록 하나를 읽지 못해도 나머지는 보여 줍니다
				this.warn("실행에서 정한 것을 읽지 못했습니다(" + executionId + "): " + e.getMessage());
			}
		}
		return items;
	}

	/** 실행 하나의 결정 기록에서 문서를 고치는 결정(fixDecisions)의 의견을 한 줄씩 나눕니다. */
	static List<Map<String, Object>> decidedItems(Object decisions, Set<?> fixDecisions) {
		List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
		if (decisions instanceof List<?> list) {
			for (Object item : list) {
				if (!(item instanceof Map<?, ?> one) || !fixDecisions.contains(one.get("decision"))) {
					continue;
				}
				for (Map<String, String> line : DecidedItems.of(SmContent.text(one.get("comment")))) {
					Map<String, Object> row = new LinkedHashMap<String, Object>(line);
					row.put("approver", SmContent.text(one.get("approver")));
					row.put("at", SmContent.text(one.get("at")));
					items.add(row);
				}
			}
		}
		return items;
	}

	/** 문서의 기준 사본 폴더 이름입니다. 01.customer_requirement.json → 01.customer_requirement.basis */
	static String basisFolderName(String documentName) {
		int dot = documentName.lastIndexOf('.');
		return (dot > 0 ? documentName.substring(0, dot) : documentName) + ".basis";
	}

	/** 실행의 작업 폴더. 실행 기록이 없거나 폴더가 아직 없으면 null */
	public File workFolderOf(String executionId) {
		WorkFlowExecution execution;
		try {
			execution = this.executionService.find(executionId);
		} catch (RuntimeException e) {
			this.info("실행을 찾지 못했습니다(" + executionId + "): " + e.getMessage());
			return null;
		}
		String folder = SmContent.text(ContextResolver.resolve("${input}/${state.now:}", execution.context(), null));
		File directory = new File(folder);
		return folder.endsWith("/") || !directory.isDirectory() ? null : directory;
	}

	/**
	 * 승인을 기다리는 검토용 실행을 끝냅니다.
	 *
	 * @param refuseRunning true면 아직 돌고 있는 검토용 실행이 있을 때 409로 거절합니다
	 */
	private void stopReviews(String requestId, String userId, boolean refuseRunning) {
		for (Map<String, Object> run : this.runs(requestId)) {
			if (!REVIEW.equals(run.get("runType"))) {
				continue;
			}
			String status = SmContent.text(run.get("status"));
			if (refuseRunning && isActive(status)) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "검토용 분석이 아직 실행 중입니다. 끝난 뒤에 다시 시작해 주십시오.");
			}
			if (WorkFlowExecutionStatus.WAITING_APPROVAL.name().equals(status)) {
				try {
					this.executionService.decide(SmContent.text(run.get("executionId")), this.settings.stopDecision(), null, userId, "검토용 실행 종료");
				} catch (ResponseStatusException e) {
					this.info("검토용 실행을 끝내지 못했습니다(" + run.get("executionId") + "): " + e.getReason());
				}
			}
		}
	}

	/** 요청의 실행 목록(최근 것부터). 지금 상태와 기다리는 승인을 함께 담습니다. */
	public List<Map<String, Object>> runs(String requestId) {
		List<Map<String, Object>> runs = this.store.list("selectRunList", SmStore.params("requestId", requestId));
		for (Map<String, Object> run : runs) {
			try {
				WorkFlowExecution execution = this.executionService.find(SmContent.text(run.get("executionId")));
				run.put("status", execution.status().name());
				run.put("errorMessage", execution.errorMessage());
				PendingApproval approval = this.executionService.pendingApproval(execution);
				if (REVIEW.equals(run.get("runType"))) {
					run.put("reviseDecisions", this.settings.reviewReviseDecisions());
					run.put("stopDecision", this.settings.stopDecision());
				}
				if (approval != null) {
					run.put("pendingRole", approval.approverRole());
					run.put("pendingStepId", approval.stepId());
					run.put("pendingStepName", this.stepNameOf(execution, approval.stepId()));
				}
			} catch (RuntimeException e) {
				// 실행 기록을 지웠거나 Workflow 정의가 바뀐 경우에도 요청 화면은 열려야 합니다.
				run.put("status", "UNKNOWN");
				run.put("errorMessage", e.getMessage());
			}
		}
		return runs;
	}

	/** <pre>
	 * 화면에 보일 step 이름입니다. 정의의 name에서 흐름 순번(NN- 또는 NN-M-)은 뗍니다. name이 없으면 null입니다.
	 * </pre> */
	private String stepNameOf(WorkFlowExecution execution, String stepId) {
		WorkFlowDefinition workflow = this.definitionSets.of(execution).resolveWorkflow(execution.workflowId(), execution.caller());
		for (StepDefinition step : workflow.steps()) {
			if (step.id().equals(stepId) && step.name() != null) {
				return step.name().replaceFirst("^\\d+(-\\d+)*-", "");
			}
		}
		return null;
	}

	private Map<String, Object> latest(String requestId, String runType) {
		for (Map<String, Object> run : this.runs(requestId)) {
			if (runType == null || runType.equals(run.get("runType"))) {
				return run;
			}
		}
		return null;
	}

	/** 설계·개발 중인 요청의 상태를 본 실행의 진행에 맞춥니다. */
	public void sync(Map<String, Object> request) {
		Object status = request.get("status");
		if (!SmStatus.DESIGN.equals(status) && !SmStatus.DEVELOP.equals(status)) {
			return;
		}
		Map<String, Object> run = this.latest(SmContent.text(request.get("requestId")), MAIN);
		if (run == null) {
			return;
		}
		String next = null;
		if (WorkFlowExecutionStatus.DONE.name().equals(run.get("status"))) {
			next = SmStatus.DONE;
		} else if (this.settings.developerRole().equals(run.get("pendingRole"))) {
			next = SmStatus.DEVELOP;
		} else if (this.settings.architectRole().equals(run.get("pendingRole"))) {
			next = SmStatus.DESIGN;
		}
		if (next != null && !next.equals(status)) {
			try {
				this.requestService.move(request, next, SmStatus.DONE.equals(next) ? "개발 완료를 승인함" : "실행 진행", null, null);
			} catch (ResponseStatusException e) {
				// 다른 조회가 먼저 맞췄습니다.
				this.info("요청 상태를 이미 맞췄습니다: " + request.get("requestId"));
			}
		}
	}

	/** 가장 최근 실행의 작업 폴더에 있는 문서(md). 아직 없으면 빈 목록 */
	public List<Map<String, Object>> documents(String requestId) {
		List<Map<String, Object>> documents = new ArrayList<Map<String, Object>>();
		Map<String, Object> run = this.latest(requestId, null);
		if (run == null) {
			return documents;
		}
		File directory = this.workFolderOf(SmContent.text(run.get("executionId")));
		if (directory == null) {
			return documents;
		}
		File[] files = directory.listFiles();
		if (files == null) {
			return documents;
		}
		Arrays.sort(files);
		List<String> hidden = this.settings.hiddenDocuments();
		for (File file : files) {
			if (!file.isFile() || !file.getName().endsWith(".md") || file.length() > MAX_DOCUMENT_BYTES || hidden.contains(file.getName())) {
				continue;
			}
			try {
				Map<String, Object> document = new LinkedHashMap<String, Object>();
				document.put("name", file.getName());
				document.put("text", new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
				documents.add(document);
			} catch (IOException e) {
				this.warn("문서를 읽지 못했습니다: " + file + " (" + e.getMessage() + ")");
			}
		}
		return documents;
	}

	private static boolean isActive(String status) {
		return WorkFlowExecutionStatus.QUEUED.name().equals(status) || WorkFlowExecutionStatus.RUNNING.name().equals(status);
	}

	private static boolean isEnded(String status) {
		return "FAILED".equals(status) || "CANCELLED".equals(status) || "UNKNOWN".equals(status);
	}

}
