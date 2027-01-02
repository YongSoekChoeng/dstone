package net.dstone.ai.sm.assist;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.annotation.PreDestroy;
import net.dstone.ai.api.dto.PendingApproval;
import net.dstone.ai.api.service.WorkFlowExecutionService;
import net.dstone.ai.api.service.WorkFlowFileService;
import net.dstone.ai.common.consts.Constants;
import net.dstone.ai.common.definition.workflow.step.StepDefinition;
import net.dstone.ai.common.definition.workflow.step.ToolStepDefinition;
import net.dstone.ai.common.exception.ProviderErrorMessage;
import net.dstone.ai.common.expression.ContextResolver;
import net.dstone.ai.common.registry.AgentRegistry;
import net.dstone.ai.common.security.ApiKeyAuthFilter;
import net.dstone.ai.runtime.agent.AgentExecutor;
import net.dstone.ai.runtime.definitionset.DefinitionSets;
import net.dstone.ai.runtime.step.StepOutcome;
import net.dstone.ai.runtime.step.ToolStepExecutor;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.runtime.workflow.file.FileAccessRule;
import net.dstone.ai.sm.common.SmSettings;
import net.dstone.ai.sm.common.SmStore;
import net.dstone.ai.sm.request.SmContent;
import net.dstone.ai.sm.request.SmRequestService;
import net.dstone.ai.tools.file.FileTool;
import net.dstone.ai.sm.request.SmStatus;
import net.dstone.ai.sm.run.SmRunService;
import net.dstone.ai.sm.security.SmAccessPolicy;
import net.dstone.ai.sm.security.SmUser;
import net.dstone.common.core.BaseObject;
import net.dstone.common.utils.StringUtil;

/**
 * <pre>
 * SM 도우미입니다. 현업요청 검토 화면과 실행의 승인 단계에서 담당자와 대화합니다(설정 dstone.ai.sm.assist-*).
 *
 * 붙는 자리는 두 가지입니다.
 * - 승인(executionId 있음): 실행이 assist-stages의 승인에서 기다릴 때. 단계는 spec, impact, design, develop입니다.
 * - 요청(executionId 없음): 현업요청 검토 화면. 전산 담당자가 요청서와 분석 문서를 두고 묻습니다. 단계는 request이고 문서는 고치지 않습니다.
 *
 * - 점검: 사람이 점검 요청 단추를 누를 때만 도우미가 문서 전체의 걸리는 점을 말합니다(mode briefing).
 *   분석 문서가 있는 단계(설정 plan-check-document-{단계})는 도우미 대신 PlanCheck가 요청한 대로인지와 지금 하던 일이 그대로 되는지를 확인합니다.
 *   코드 점검을 정해 둔 단계(설정 code-check-steps-{단계})는 CodeCheck가 바뀐 코드를 따라가 봅니다.
 *   승인에 도착하거나 화면을 열 때 저절로 하지 않습니다. 한 번에 1~5분이 걸리는데, 읽지 않는 검토가 결정·반영마다 되풀이됐기 때문입니다(2026-12-05).
 * - 대화: 사람의 말 한 번에 Agent를 한 번 부릅니다. Agent는 Tool로 시스템을 조사하므로 시간이 걸려 뒤에서 돌리고,
 *   화면은 busy가 풀릴 때까지 다시 읽습니다.
 * - 반영: Agent는 문서를 고치지 않고 제안만 합니다. 고칠 수 있는 것은 원본(JSON)에서 그려 내는 문서(설정 assist-originals)뿐이라, 원본의 항목 단위로
 *   제안받아 고치고 그 실행 정의의 그리기 step을 돌려 다시 그립니다. 그리지 못하면 원본을 되돌립니다.
 *   원본 파일이 없는 옛 실행은 고칠 수 없는 문서로 보이며, 옛 제안을 [반영]하면 거절합니다.
 *
 * 대화는 두 줄기입니다. 현업요청 검토 화면(현업에게 무엇을 물을지)과 실행 화면(문서를 어떻게 고칠지)은 하는 일이 달라 서로의 말을 보지 않습니다.
 * 실행 화면끼리는 한 줄기라, 검토용 실행에서 나눈 말도 본 실행의 도우미가 이어서 봅니다.
 * 엔진은 이 기능을 모릅니다. 문서 이름과 승인 step은 설정으로 받습니다.
 * </pre>
 */
@Service
public class SmAssistService extends BaseObject {

	/** 현업요청 검토 화면에서 도우미를 부를 때의 단계 이름 */
	public static final String STAGE_REQUEST = "request";

	/** 현업요청 검토 장면의 요청서 문서 이름(파일이 아니라 지금 내용으로 만듭니다) */
	private static final String REQUEST_DOCUMENT = "00.request.md";

	/** 도우미가 한 번에 남기는 '분석 문서에서 고칠 것'의 최대 수 */
	private static final int MAX_DOCUMENT_FIXES = 10;
	/** 대화 기록에 남기는 단계 이름의 사람용 말 */
	private static final Map<String, String> STAGE_NAMES = Map.of(STAGE_REQUEST, "현업요청 검토", "spec", "요구 명세 승인", "design", "설계 승인", "develop", "개발 승인");
	/** 도우미를 부를 수 있는 요청 상태(현업요청 검토 화면) */
	private static final List<String> REQUEST_STATUSES = List.of(SmStatus.REVIEW, SmStatus.FEEDBACK, SmStatus.CONFIRM_WAIT, SmStatus.CONFIRMED);
	/** 작업 폴더에서 알려 주는 파일 수의 상한 */
	private static final int MAX_FILES = 200;
	/** 실행의 state 값 하나를 넘길 때의 글자 수 상한 */
	private static final int STATE_CHARS = 8000;
	/** 이어서 물어볼 말의 수 */
	private static final int MAX_FOLLOWUPS = 3;

	/** Agent에 넘기는 최근 대화 수 */
	private static final int HISTORY_MESSAGES = 16;
	/** 문서 하나의 글자 수 상한 */
	private static final int DOC_CHARS = 30000;
	/** 문서 전체의 글자 수 상한. 넘으면 앞 단계 문서부터 줄입니다(지금 단계의 문서가 가장 중요합니다) */
	private static final int TOTAL_DOC_CHARS = 90000;
	private static final int MAX_MESSAGE = 4000;
	private static final long MAX_DOC_BYTES = 2L * 1024 * 1024;

	/** 원본 없이 글을 바꾸던 옛 제안을 [반영]할 때 돌려주는 말 */
	private static final String OLD_FORMAT = "이 실행은 옛 형식이라 반영할 수 없습니다. 의견으로 적어 주세요.";

	public static final String STATE_OPEN = "open";
	public static final String STATE_APPLIED = "applied";
	public static final String STATE_IGNORED = "ignored";

	/** 도우미가 일하는 중인 요청. 같은 요청에서 문서 검토와 대화가 겹치지 않게 합니다. */
	private final Set<String> busy = ConcurrentHashMap.newKeySet();
	/** 제안 반영은 문서와 처리 결과를 함께 바꾸므로 하나씩 합니다. */
	private final Object applyLock = new Object();
	private final ObjectMapper objectMapper = new ObjectMapper();
	private final ThreadPoolExecutor workers;

	@Autowired
	private SmStore store;
	@Autowired
	private SmSettings settings;
	@Autowired
	private SmRunService runService;
	@Autowired
	private SmAccessPolicy accessPolicy;
	@Autowired
	private SmRequestService requestService;
	@Autowired
	private WorkFlowExecutionService executionService;
	@Autowired
	private WorkFlowFileService fileService;
	@Autowired
	private AgentRegistry agentRegistry;
	@Autowired
	private AgentExecutor agentExecutor;
	@Autowired
	private FileTool fileTool;
	@Autowired
	private DefinitionSets definitionSets;
	@Autowired
	private ToolStepExecutor toolStepExecutor;
	@Autowired
	private PlanCheck planCheck;
	@Autowired
	private CodeCheck codeCheck;

	public SmAssistService() {
		final AtomicInteger count = new AtomicInteger();
		this.workers = new ThreadPoolExecutor(2, 2, 60L, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>(20), new ThreadFactory() {
			@Override
			public Thread newThread(Runnable runnable) {
				Thread thread = new Thread(runnable, "sm-assist-" + count.incrementAndGet());
				thread.setDaemon(true);
				return thread;
			}
		});
	}

	@PreDestroy
	public void shutdown() {
		this.workers.shutdownNow();
	}

	/* ============================== 화면 API ============================== */

	/**
	 * <pre>
	 * 화면이 읽는 대화입니다. 읽기만 하고 도우미를 부르지 않습니다.
	 * </pre>
	 *
	 * @param executionId 실행 화면이면 실행ID, 현업요청 검토 화면이면 null
	 * @return {active, stage, stepId, arrivedAt, canTalk, busy, codeCheck, editable, messages}
	 */
	public Map<String, Object> view(String requestId, String executionId, SmUser user) {
		Scene scene;
		boolean canTalk;
		if (executionId == null) {
			Map<String, Object> request = this.requestService.requireOps(requestId, user);
			scene = REQUEST_STATUSES.contains(request.get("status")) ? this.sceneOfRequest(requestId) : null;
			canTalk = scene != null;
		} else {
			WorkFlowExecution execution = this.requireRead(requestId, executionId, user);
			scene = this.sceneOf(executionId);
			canTalk = scene != null && this.canOperate(execution, user);
		}
		Map<String, Object> view = new LinkedHashMap<String, Object>();
		view.put("active", Boolean.valueOf(scene != null));
		view.put("stage", scene == null ? null : scene.stage);
		view.put("stepId", scene == null ? null : scene.stepId);
		view.put("arrivedAt", this.arrivedAt(scene));
		view.put("canTalk", Boolean.valueOf(canTalk));
		view.put("busy", Boolean.valueOf(this.busy.contains(requestId)));
		view.put("codeCheck", Boolean.valueOf(this.canCheckCode(scene)));
		view.put("editable", scene == null ? Collections.emptyList() : this.settings.assistEditable(scene.stage));
		if (executionId == null) {
			List<Map<String, Object>> asked = scene == null ? new ArrayList<Map<String, Object>>() : this.requestMessagesWithHashes(requestId);
			Map<String, String> hashes = scene == null ? new LinkedHashMap<String, String>() : analysisHashesOf(scene);
			view.put("openFixes", openFixesOf(asked, hashes));
			view.put("openOpinion", scene == null || !canFixNow(scene.waiting) ? null : openOpinionOf(asked, hashes));
		}
		List<Map<String, Object>> messages = this.messages(requestId, executionId == null);
		this.showNumbers(scene, messages);
		view.put("messages", messages);
		return view;
	}

	/** 도우미가 이 요청을 점검하거나 답을 만드는 중인지. 실행 상태에 잡히지 않는 일이라 요청 목록이 따로 묻습니다. */
	public boolean isBusy(String requestId) {
		return this.busy.contains(requestId);
	}

	/**
	 * <pre>
	 * 실행이 지금 승인에 도착한 때입니다. 그 전의 말은 같은 승인이어도 지난 대화로 접습니다.
	 * 실행 화면은 실행 이력으로 따로 알지만, 현업요청 검토 화면은 이 값을 씁니다. 모르면 null입니다.
	 * </pre>
	 */
	private String arrivedAt(Scene scene) {
		if (scene == null || scene.execution == null) {
			return null;
		}
		String to = SmContent.text(ContextResolver.resolve("${arrival.to:}", scene.execution.context(), null));
		String at = SmContent.text(ContextResolver.resolve("${arrival.at:}", scene.execution.context(), null));
		return scene.stepId.equals(to) && !StringUtil.isEmpty(at) ? at : null;
	}

	/** 사람의 말을 남기고 답은 뒤에서 만듭니다. */
	public Map<String, Object> talk(String requestId, String executionId, SmUser user, String text) {
		Scene scene = this.requireTalk(requestId, executionId, user);
		final String message = text == null ? "" : SmContent.cut(text.trim(), MAX_MESSAGE);
		if (StringUtil.isEmpty(message)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "내용을 입력해 주십시오.");
		}
		if (!this.busy.add(requestId)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "도우미가 앞의 일을 하는 중입니다. 끝나면 다시 보내 주십시오.");
		}
		final String userId = user.userId();
		final String finalExecutionId = executionId;
		try {
			this.save(scene, "user", "chat", userId, message, null, null);
			this.workers.execute(new Runnable() {
				@Override
				public void run() {
					try {
						Scene latest = latestScene(requestId, finalExecutionId);
						if (latest != null) {
							answer(latest, "chat", message);
						}
					} finally {
						busy.remove(requestId);
					}
				}
			});
		} catch (RejectedExecutionException e) {
			this.busy.remove(requestId);
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "도우미가 다른 요청을 처리하느라 바쁩니다. 잠시 뒤에 다시 보내 주십시오.");
		} catch (RuntimeException e) {
			this.busy.remove(requestId);
			throw e;
		}
		return this.view(requestId, executionId, user);
	}

	/** 점검 요청: 도우미가 지금 문서를 시스템과 대조해 확인한 것과 걸리는 점을 말합니다. 답은 뒤에서 만듭니다. */
	public Map<String, Object> recheck(String requestId, String executionId, SmUser user) {
		this.requireTalk(requestId, executionId, user);
		if (!this.busy.add(requestId)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "도우미가 앞의 일을 하는 중입니다. 끝나면 다시 눌러 주십시오.");
		}
		final String finalExecutionId = executionId;
		try {
			this.workers.execute(new Runnable() {
				@Override
				public void run() {
					try {
						Scene latest = latestScene(requestId, finalExecutionId);
						if (latest != null) {
							answer(latest, "briefing", null);
						}
					} catch (RuntimeException e) {
						info("도우미가 점검을 하지 못했습니다(requestId=" + requestId + "): " + e.getMessage());
					} finally {
						busy.remove(requestId);
					}
				}
			});
		} catch (RejectedExecutionException e) {
			this.busy.remove(requestId);
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "도우미가 다른 요청을 처리하느라 바쁩니다. 잠시 뒤에 다시 눌러 주십시오.");
		}
		return this.view(requestId, executionId, user);
	}

	/**
	 * <pre>
	 * 수정 제안 하나를 반영하거나 무시합니다.
	 * 반영은 그 제안을 낸 승인에서 아직 기다릴 때만, before가 문서에 정확히 한 번 있을 때만 합니다.
	 * 파일 저장은 실행 화면의 문서 저장과 같은 규칙입니다(저장 기능 설정, 실행 중 금지, 그사이 바뀐 파일 거절).
	 * </pre>
	 *
	 * @param action apply / ignore
	 */
	public Map<String, Object> decideProposal(String requestId, String executionId, SmUser user, long messageId, int index, String action) {
		Scene scene = this.requireTalk(requestId, executionId, user);
		synchronized (this.applyLock) {
			Map<String, Object> message = this.store.one("selectAssistMessage", SmStore.params("requestId", requestId, "messageId", Long.valueOf(messageId)));
			if (message == null) {
				throw new ResponseStatusException(HttpStatus.NOT_FOUND, "제안을 찾을 수 없습니다.");
			}
			if (!executionId.equals(message.get("executionId")) || !scene.stepId.equals(message.get("stepId"))) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "지난 단계에서 낸 제안이라 지금 문서에는 반영할 수 없습니다.");
			}
			String expected = SmContent.text(message.get("detailJson"));
			Map<String, Object> detail = this.mapOf(expected);
			List<Map<String, Object>> proposals = listOfMaps(detail.get("proposals"));
			if (index < 0 || index >= proposals.size()) {
				throw new ResponseStatusException(HttpStatus.NOT_FOUND, "제안을 찾을 수 없습니다.");
			}
			Map<String, Object> proposal = proposals.get(index);
			if (!STATE_OPEN.equals(proposal.get("state"))) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 처리한 제안입니다.");
			}
			if ("apply".equals(action)) {
				this.applyProposal(scene, proposal);
				proposal.put("state", STATE_APPLIED);
			} else if ("ignore".equals(action)) {
				proposal.put("state", STATE_IGNORED);
			} else {
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "action은 apply나 ignore입니다.");
			}
			proposal.put("decidedBy", user.userId());
			proposal.put("decidedAt", Instant.now().toString());
			detail.put("proposals", proposals);
			if (this.store.write("updateAssistDetail", SmStore.params("requestId", requestId, "messageId", Long.valueOf(messageId),
				"detailJson", this.json(detail), "expected", expected)) != 1) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "다른 곳에서 먼저 처리했습니다. 화면을 다시 읽어 주십시오.");
			}
		}
		return this.view(requestId, executionId, user);
	}

	private void applyProposal(Scene scene, Map<String, Object> proposal) {
		String name = SmContent.text(proposal.get("document"));
		// 원본 제안에는 고칠 목록(list)이 늘 있습니다. 없으면 글을 바꾸던 옛 제안입니다.
		if (!proposal.containsKey("list")) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, OLD_FORMAT);
		}
		Doc doc = scene.doc(name);
		if (doc == null || !doc.editable || doc.original == null) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "이 단계에서 고칠 수 없는 문서입니다: " + name);
		}
		this.applyToOriginal(scene, doc, proposal);
	}

	/**
	 * <pre>
	 * 원본(JSON)에 항목 하나를 넣거나 고치거나 빼고, 문서를 다시 그립니다. 그리지 못하면 원본을 고치기 전 그대로 되돌립니다.
	 * </pre>
	 */
	private void applyToOriginal(Scene scene, Doc doc, Map<String, Object> proposal) {
		String path = FileAccessRule.normalize(doc.file.getPath());
		this.fileService.requireEditable(scene.executionId, path);
		List<ToolStepDefinition> renders = new ArrayList<ToolStepDefinition>();
		for (String stepId : doc.original.steps()) {
			renders.add(this.renderStepOf(scene.execution, stepId));
		}
		String list = SmContent.text(proposal.get("list"));
		String key = SmContent.text(proposal.get("key"));
		String remove = SmContent.text(proposal.get("remove"));
		if (doc.original.locked(list)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "이 목록(" + list.trim() + ")은 도우미의 제안으로 고칠 수 없습니다. "
				+ "승인 화면의 '결정 필요 사항'에서 답하거나 의견에 적어 주십시오.");
		}
		SmSettings.ItemNumber number = doc.original.numberOf(list);
		byte[] before;
		String answer;
		synchronized (FileTool.EDIT_LOCK) {
			try {
				before = Files.readAllBytes(doc.file.toPath());
			} catch (IOException e) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "원본을 읽지 못했습니다: " + e.getMessage());
			}
			if (number != null && !remove.isEmpty()) {
				String used = AssistNumbers.blockedRemove(listOfMaps(this.mapOf(new String(before, StandardCharsets.UTF_8)).get(list.trim())),
					keyOf(proposal), number, remove);
				if (used != null) {
					throw new ResponseStatusException(HttpStatus.CONFLICT, used);
				}
			}
			answer = remove.isEmpty() ? this.fileTool.recordItem(path, mapItem(proposal.get("item")), key, list, Boolean.TRUE, SmContent.text(proposal.get("afterKey")).trim())
				: this.fileTool.removeItem(path, remove, key, list);
		}
		if (answer.startsWith(Constants.Outcome.FAIL_PREFIX) || answer.startsWith("없음")) {
			if (number != null) {
				// 사유에는 id가 섞여 있어 사람에게는 보이지 않고 로그에 남깁니다
				this.warn("도우미 제안을 원본에 반영하지 못했습니다: " + path + " (" + answer + ")");
				answer = "그사이 문서가 바뀌었을 수 있으니 도우미에게 다시 물어 주세요.";
			}
			throw new ResponseStatusException(HttpStatus.CONFLICT, "원본을 고치지 못했습니다. " + answer);
		}
		String problem = null;
		for (ToolStepDefinition render : renders) {
			problem = problem == null ? this.draw(scene, render) : problem;
		}
		if (problem == null) {
			return;
		}
		synchronized (FileTool.EDIT_LOCK) {
			try {
				Files.write(doc.file.toPath(), before);
			} catch (IOException e) {
				this.error("도우미 반영을 되돌리지 못했습니다: " + path + " (" + e.getMessage() + ")");
			}
		}
		// 앞 step이 이미 그린 문서가 있을 수 있어, 되돌린 원본으로 모두 다시 그려 맞춥니다.
		for (ToolStepDefinition render : renders) {
			String again = this.draw(scene, render);
			if (again != null) {
				this.error("되돌린 원본으로 문서를 다시 그리지 못했습니다: " + path + " (" + again + ")");
			}
		}
		if (number != null) {
			// 그리기 사유의 번호는 고친 뒤의 차례라 지금 문서와 어긋납니다. 짧게 알리고 사유는 로그에 남깁니다
			this.warn("도우미 제안으로는 문서를 그리지 못했습니다: " + path + " (" + problem + ")");
			throw new ResponseStatusException(HttpStatus.CONFLICT,
				"이대로는 앞 줄의 순서가 어긋나거나 빈칸이 생겨 반영하지 않았습니다. 도우미에게 다시 고쳐 달라고 해 주세요.");
		}
		throw new ResponseStatusException(HttpStatus.CONFLICT, "문서를 다시 그리지 못해 반영하지 않았습니다: " + problem);
	}

	/** 번호로 보이는 목록이 있는 원본 문서는, 대화와 제안의 항목 id를 지금 문서의 번호로 바꿔 보입니다. 저장된 값은 그대로입니다 */
	private void showNumbers(Scene scene, List<Map<String, Object>> messages) {
		if (scene == null) {
			return;
		}
		for (Doc doc : scene.docs) {
			if (doc.original == null || doc.original.itemNumbers() == null) {
				continue;
			}
			for (SmSettings.ItemNumber number : doc.original.itemNumbers()) {
				AssistNumbers.show(messages, doc.name, number, listOfMaps(this.mapOf(doc.text).get(number.list())));
			}
		}
	}

	/** 그리는 step 하나를 돌립니다. 성공하면 null, 아니면 사유 */
	private String draw(Scene scene, ToolStepDefinition render) {
		try {
			Object arguments = ContextResolver.resolve(render.input(), scene.execution.context(), null);
			StepOutcome outcome = this.toolStepExecutor.run(scene.execution, render, mapItem(arguments));
			return outcome.success() ? null : outcome.error();
		} catch (RuntimeException e) {
			return e.getMessage();
		}
	}

	/** 실행에 고정된 정의에서 문서를 그리는 TOOL step을 찾습니다. 없으면 409 */
	private ToolStepDefinition renderStepOf(WorkFlowExecution execution, String stepId) {
		for (StepDefinition step : this.definitionSets.of(execution).resolveWorkflow(execution.workflowId(), execution.caller()).steps()) {
			if (step instanceof ToolStepDefinition && step.id().equals(stepId)) {
				return (ToolStepDefinition) step;
			}
		}
		throw new ResponseStatusException(HttpStatus.CONFLICT, "이 실행의 정의에는 문서를 그리는 step이 없습니다: " + stepId);
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> mapItem(Object value) {
		return value instanceof Map ? (Map<String, Object>) value : new LinkedHashMap<String, Object>();
	}

	/**
	 * <pre>
	 * 원본에서 항목을 가리는 칸의 이름입니다. 제안에 없으면 id입니다.
	 * Agent가 칸 이름 대신 항목의 값(예: key에 "T-11")을 적는 일이 있습니다.
	 * 그 값이 item의 어느 칸 값과 같으면 그 칸을, 지울 항목(remove)과 같으면 id를 가리는 칸으로 읽습니다.
	 * 그래야 내용이 맞는 제안이 형식 하나 때문에 버려지지 않습니다.
	 * </pre>
	 */
	private static String keyOf(Map<?, ?> item) {
		String key = SmContent.text(item.get("key")).trim();
		if (key.isEmpty()) {
			return "id";
		}
		if (item.get("item") instanceof Map<?, ?> fields) {
			if (fields.containsKey(key)) {
				return key;
			}
			for (Map.Entry<?, ?> field : fields.entrySet()) {
				if (key.equals(SmContent.text(field.getValue()).trim())) {
					return String.valueOf(field.getKey());
				}
			}
		}
		if (key.equals(SmContent.text(item.get("remove")).trim())) {
			return "id";
		}
		return key;
	}

	/** 원본 글의 list에서 key 칸의 값이 value인 항목. 없으면 null */
	private Map<String, Object> itemIn(String text, String list, String key, String value) {
		for (Map<String, Object> item : listOfMaps(this.mapOf(text).get(list))) {
			if (value.equals(String.valueOf(item.get(key)))) {
				return item;
			}
		}
		return null;
	}

	/** 화면의 '지금'과 '바꾼 뒤'에 보일 "칸: 값" 줄. fields의 칸만 from에서 가져옵니다 */
	static String fieldLines(Map<?, ?> from, Iterable<?> fields) {
		StringBuilder text = new StringBuilder();
		for (Object field : fields) {
			Object value = from.get(field);
			String shown = "";
			if (value instanceof List<?>) {
				List<String> parts = new ArrayList<String>();
				for (Object one : (List<?>) value) {
					parts.add(String.valueOf(one));
				}
				shown = String.join(", ", parts);
			} else if (value != null) {
				shown = String.valueOf(value);
			}
			text.append(text.length() == 0 ? "" : "\n").append(field).append(": ").append(shown);
		}
		return text.toString();
	}

	/* ============================== Agent 부르기 ============================== */

	/**
	 * <pre>
	 * 요청이 지금 어느 상태이고 요청 화면에서 무엇을 할 수 있는지를 도우미에게 알려 줄 말입니다.
	 * 이것이 없으면 이미 확정된 요청에 [현업에 확정 요청]을 누르라는 식의 안내가 나옵니다. 할 수 있는 일은 SmRequestService의 상태 검사와 맞춥니다.
	 * 검토 중에는 검토용 분석을 이미 했는지(analysis, SmRunService.ANALYSIS_*)에 따라 [검토용 분석 시작]을 권할지가 달라집니다.
	 * 화면이 [현업에 확정 요청]을 주 단추로 바꾸는 때와 같은 기준입니다.
	 * </pre>
	 */
	private static String requestStatusText(Object status, String analysis) {
		if (SmStatus.REVIEW.equals(status)) {
			if (SmRunService.ANALYSIS_CURRENT.equals(analysis)) {
				return "전산 담당자가 검토 중. 지금 요청 내용으로 검토용 분석을 이미 했습니다(분석 문서는 documents에 있습니다). 아직 현업에 확정을 요청하지 않았습니다."
					+ " [다시 분석]은 이미 한 일이라 권하지 않습니다. 요청 화면에서 할 수 있는 일: [현업에게 질문], [현업에 확정 요청], [진행하지 않음]."
					+ " 현업에게 더 물을 것이 없으면 다음 일은 [현업에 확정 요청]입니다.";
			}
			if (SmRunService.ANALYSIS_STALE.equals(analysis)) {
				return "전산 담당자가 검토 중. 검토용 분석을 한 뒤에 요청 내용이 바뀌었거나 현업의 답이 더해졌습니다. 아직 현업에 확정을 요청하지 않았습니다."
					+ " 요청 화면에서 할 수 있는 일: [현업에게 질문], [다시 분석](바뀐 내용으로 다시 분석), [현업에 확정 요청](다시 분석하지 않고 보내는 사유를 적어야 합니다), [진행하지 않음].";
			}
			return "전산 담당자가 검토 중. 아직 현업에 확정을 요청하지 않았습니다. 요청 화면에서 할 수 있는 일: [현업에게 질문], [검토용 분석 시작], [현업에 확정 요청], [진행하지 않음].";
		}
		if (SmStatus.FEEDBACK.equals(status)) {
			return "현업에 질문을 보내고 답을 기다리는 중. 답이 오기 전에는 요청을 바꾸거나 [현업에 확정 요청]을 할 수 없습니다. 지금 할 일은 답을 기다리는 것입니다.";
		}
		if (SmStatus.CONFIRM_WAIT.equals(status)) {
			return "이미 확정을 요청했고 현업의 확정을 기다리는 중. [현업에 확정 요청]은 이미 한 일입니다. 현업이 확정하거나 수정을 요청하기 전에는 요청을 바꿀 수 없습니다.";
		}
		if (SmStatus.CONFIRMED.equals(status)) {
			return "현업이 이미 확정했습니다. [현업에 확정 요청]도 [현업에게 질문]도 이 상태에서는 할 수 없습니다. 요청 화면에서 할 수 있는 일: 설계자와 개발자를 골라 [설계 시작], [진행하지 않음]."
				+ " 업무 판단이 더 필요하면 현업에게 따로 확인한 뒤, 설계를 시작하면 설계자가 '요구 명세 승인'에서 [요구사항 수정]에 답을 적습니다.";
		}
		if (SmStatus.DESIGN.equals(status) || SmStatus.DEVELOP.equals(status)) {
			return "현업이 확정했고 본 실행(" + (SmStatus.DESIGN.equals(status) ? "설계" : "개발") + ")이 진행 중. 확정 요청과 현업 질문 단추는 없습니다. 고칠 것은 지금 승인의 결정으로 보냅니다.";
		}
		return "";
	}

	/**
	 * <pre>
	 * Agent를 부릅니다. 답이 권한 단추에 넣을 내용이 답에 없으면, 그 답을 보여 주고 한 번만 고쳐 받습니다.
	 * 제안 없이 "[반영]을 누르세요"라고 하면 누를 단추가 없고, 정한 내용도 문서에 남지 않습니다(2026-12-29).
	 * 고쳐 받다가 실패하거나 고친 답도 어긋나면 처음 답에 알림을 붙여 씁니다.
	 * </pre>
	 */
	private Map<?, ?> checkedAnswer(Map<String, Object> input, boolean requestStage, boolean openProposal) {
		Map<?, ?> first = this.askAgent(input);
		String wrong = requestStage ? "" : missingDraft(first, openProposal);
		if (wrong.isEmpty()) {
			return first;
		}
		this.info("도우미의 답이 권한 단추에 넣을 내용이 없어 한 번 고쳐 받습니다: " + wrong);
		Map<String, Object> again = new LinkedHashMap<String, Object>(input);
		again.put("correction", "방금 낸 답:\n" + this.json(first) + "\n\n고칠 것: " + wrong);
		try {
			Map<?, ?> second = this.askAgent(again);
			if (!StringUtil.isEmpty(SmContent.text(second.get("reply"))) && missingDraft(second, openProposal).isEmpty()) {
				return second;
			}
		} catch (RuntimeException e) {
			this.info("도우미의 답을 고쳐 받지 못해 처음 답을 씁니다: " + ProviderErrorMessage.of(e));
		}
		Map<Object, Object> noted = new LinkedHashMap<Object, Object>(first);
		noted.put("reply", SmContent.text(first.get("reply")).trim()
			+ "\n\n(이 답에는 단추로 바로 넣을 내용이 없습니다. 문서에 남기려면 정한 내용을 의견 칸에 직접 적어 고치는 결정을 보내 주십시오.)");
		return noted;
	}

	private Map<?, ?> askAgent(Map<String, Object> input) {
		Object result = this.agentExecutor.callWithMedia(this.agentRegistry.resolve(this.settings.assistAgent(), ApiKeyAuthFilter.CONSOLE_CALLER),
			ApiKeyAuthFilter.CONSOLE_CALLER, input, null);
		return result instanceof Map<?, ?> map ? map : Collections.emptyMap();
	}

	/**
	 * <pre>
	 * 답이 누르라고 한 단추에 넣을 내용이 답에 없으면 무엇을 고칠지, 맞으면 빈 글을 돌려줍니다.
	 * 앞서 낸 제안이 아직 남아 있으면(openProposal) [반영]은 그 제안을 말하는 것일 수 있어 넘어갑니다.
	 * </pre>
	 */
	static String missingDraft(Map<?, ?> answer, boolean openProposal) {
		String reply = SmContent.text(answer.get("reply"));
		boolean proposals = answer.get("proposals") instanceof List<?> list && !list.isEmpty();
		boolean opinion = answer.get("opinion") instanceof Map<?, ?> map && !StringUtil.isEmpty(SmContent.text(map.get("text")).trim());
		// 두 길을 보여 주고 사람이 고르게 하는 답이면 초안이 없는 것이 맞다
		boolean clashes = answer.get("clashes") instanceof List<?> found && !found.isEmpty();
		StringBuilder wrong = new StringBuilder();
		if (reply.contains("[반영]") && !proposals && !openProposal) {
			wrong.append("[반영]을 누르라고 했는데 proposals가 비어 있다. 문서에 넣을 내용이 있으면 proposals를 만들고, 없으면 그 말을 뺀다. ");
		}
		if (reply.contains("[의견에 넣기]") && !opinion && !clashes) {
			wrong.append("[의견에 넣기]를 누르라고 했는데 opinion이 없다. 보낼 내용이 있으면 opinion을 만들고, 없으면 그 말을 뺀다.");
		}
		return wrong.toString().trim();
	}

	/** 지난 답의 제안 가운데 아직 반영도 무시도 하지 않은 것이 있는지 */
	private boolean hasOpenProposal(List<Map<String, Object>> history) {
		for (Map<String, Object> message : history) {
			for (Map<String, Object> proposal : listOfMaps(this.mapOf(SmContent.text(message.get("detailJson"))).get("proposals"))) {
				if (STATE_OPEN.equals(proposal.get("state"))) {
					return true;
				}
			}
		}
		return false;
	}

	/** Agent를 부르고 답을 남깁니다. 실패해도 예외를 올리지 않고 실패했다는 말을 남깁니다(뒤에서 돌기 때문입니다). */
	private void answer(Scene scene, String mode, String message) {
		boolean briefing = "briefing".equals(mode);
		List<Map<String, Object>> history = conversationOf(this.store.list("selectAssistMessageList", SmStore.params("requestId", scene.requestId)),
			STAGE_REQUEST.equals(scene.stage));
		Map<String, Object> input = new LinkedHashMap<String, Object>();
		input.put("mode", mode);
		input.put("stage", scene.stage);
		input.put("run_type", scene.runType);
		String analysis = scene.request == null ? SmRunService.ANALYSIS_NONE : this.runService.analysisState(scene.request, this.runService.runs(scene.requestId));
		input.put("request_status", requestStatusText(scene.request == null ? null : scene.request.get("status"), analysis));
		input.put("project_id", SmContent.text(scene.request.get("projectId")));
		input.put("project_name", SmContent.text(scene.request.get("projectName")));
		input.put("source_dir", scene.sourceRoot);
		input.put("documents", this.documentsInput(scene));
		input.put("files", this.filesText(scene));
		input.put("results", this.resultsText(scene));
		input.put("decisions", this.decisionsText(scene));
		input.put("notes", this.notesText(scene.pending));
		input.put("waiting", this.waitingText(scene));
		input.put("history", this.historyText(history, briefing ? null : message));
		if (briefing) {
			input.put("changed", this.changedText(scene, history));
		} else {
			input.put("message", message);
		}
		Map<String, Object> docHashes = new LinkedHashMap<String, Object>();
		for (Doc doc : scene.docs) {
			docHashes.put(doc.name, doc.hash);
		}
		try {
			if (briefing && this.canCheckCode(scene)) {
				this.checkCode(scene, docHashes);
				return;
			}
			String plan = briefing ? this.planText(scene, this.settings.planCheckDocuments(scene.stage)) : "";
			if (!plan.isEmpty()) {
				this.checkPlan(scene, plan, history, docHashes);
				return;
			}
			Map<?, ?> answer = this.checkedAnswer(input, STAGE_REQUEST.equals(scene.stage), hasOpenProposal(history));
			Map<String, Object> detail = new LinkedHashMap<String, Object>();
			detail.put("evidence", answer.get("evidence") instanceof List<?> list ? list : Collections.emptyList());
			// 요구와 지금 시스템이 부딪치는 곳. 시스템의 조건을 푸는 제안은 빼고, 어느 쪽을 고칠지 사람이 정하게 한다
			AssistClashes clashes = new AssistClashes(answer.get("clashes"), saidText(scene, history));
			scene.loosening = looseningOf(answer.get("proposals"), answer.get("issues"));
			StringBuilder reply = new StringBuilder(replyOf(answer));
			detail.put("proposals", this.proposalsOf(scene, answer.get("proposals"), reply));
			boolean fixRequirement = briefing && !clashes.isEmpty() && !STAGE_REQUEST.equals(scene.stage);
			String requirementDecision = fixRequirement ? this.requirementDecision(scene) : "";
			// 대화의 답도 정할 것을 낸다. 말로만 권하면 문서에 남지 않는다. 화면에 없는 목록을 만들지 않게 비면 넣지 않는다
			if (!briefing && !STAGE_REQUEST.equals(scene.stage) && answer.get("issues") instanceof List<?> list) {
				List<Map<String, Object>> issues = this.issuesOf(scene, list, answer.get("proposals"));
				if (!issues.isEmpty()) {
					detail.put("issues", issues);
				}
			}
			if (briefing) {
				List<Map<String, Object>> issues = fixRequirement ? clashes.issues(requirementDecision) : new ArrayList<Map<String, Object>>();
				issues.addAll(this.issuesOf(scene, answer.get("issues") instanceof List<?> list ? list : Collections.emptyList(), answer.get("proposals")));
				detail.put("issues", issues);
			}
			// 의견 초안은 결정을 보내는 화면(실행 화면)의 것입니다. 현업요청 검토 화면에는 넣을 의견 칸이 없습니다
			if (!STAGE_REQUEST.equals(scene.stage) && answer.get("opinion") instanceof Map<?, ?> opinion && !StringUtil.isEmpty(SmContent.text(opinion.get("text")))) {
				Map<String, Object> draft = new LinkedHashMap<String, Object>();
				String decision = SmContent.text(opinion.get("decision")).trim();
				draft.put("decision", this.routesOf(scene).contains(decision) ? decision : "");
				draft.put("text", SmContent.text(opinion.get("text")).trim());
				detail.put("opinion", draft);
			}
			if (fixRequirement && clashes.needsChoice()) {
				// 어느 쪽인지 사람이 정하기 전에 한쪽 글을 채워 두면 그대로 보내게 된다
				if (detail.remove("opinion") != null) {
					reply.append("\n\n(요구와 지금 시스템 가운데 어느 쪽을 고칠지 먼저 정해야 해서 의견 초안은 넣지 않았습니다. 위의 '승인하기 전에 고치거나 정할 것'에서 골라 주세요.)");
				}
			} else if (!requirementDecision.isEmpty() && !(detail.get("opinion") instanceof Map<?, ?> kept && requirementDecision.equals(kept.get("decision")))) {
				// 요구가 바뀌면 뒤 문서도 다시 맞추므로, 다른 결정을 먼저 권한 초안은 버린다
				Map<String, Object> draft = new LinkedHashMap<String, Object>();
				draft.put("decision", requirementDecision);
				draft.put("text", clashes.opinionText());
				detail.put("opinion", draft);
				reply.append("\n\n(요구와 지금 시스템이 어긋나는 곳이 있어, 의견 초안은 [").append(requirementDecision).append("]으로 준비했습니다. 요구를 먼저 고치면 뒤 문서를 거기에 맞춰 다시 고칩니다.)");
			}
			if (!StringUtil.isEmpty(SmContent.text(answer.get("question")))) {
				detail.put("question", SmContent.text(answer.get("question")).trim());
			}
			List<String> followups = followupsOf(answer.get("followups"));
			if (!followups.isEmpty()) {
				detail.put("followups", followups);
			}
			// 현업요청 검토 화면에서 분석 문서에 고칠 것이 있다고 본 것. [설계 시작] 확인 창이 고치지 않은 채 시작하지 않게 보여 줍니다(openFixes).
			// 현업요청 검토의 말은 그때 문서가 무엇이었는지도 남겨, 그 뒤에 문서를 고쳤는지 가립니다.
			boolean requestStage = STAGE_REQUEST.equals(scene.stage);
			if (requestStage) {
				detail.put("documentFixes", textsOf(answer.get("documentFixes"), MAX_DOCUMENT_FIXES, 400));
			}
			if (briefing || requestStage) {
				detail.put("docHashes", docHashes);
			}
			this.save(scene, "assistant", briefing ? "briefing" : "chat", null, reply.length() == 0 ? "(답이 비어 있습니다)" : reply.toString(), detail,
				briefing ? scene.hash : null);
		} catch (RuntimeException e) {
			this.error("도우미가 답을 만들지 못했습니다(requestId=" + scene.requestId + ", mode=" + mode + "): " + ProviderErrorMessage.of(e)
				+ "\n" + ProviderErrorMessage.stackTraceOf(e));
			Map<String, Object> detail = new LinkedHashMap<String, Object>();
			if (briefing) {
				detail.put("docHashes", docHashes);
			}
			// 점검이 실패해도 그때의 지문을 남겨 둡니다. 점검 요청 단추로 다시 부릅니다.
			this.save(scene, "assistant", "failed", null, "죄송합니다. 답을 만들지 못했습니다. 잠시 뒤에 "
				+ (briefing ? "점검 요청 단추를 다시 눌러 주십시오." : "다시 말씀해 주십시오.") + " (원인: " + SmContent.cut(ProviderErrorMessage.of(e), 300) + ")",
				detail, briefing ? scene.hash : null);
		}
	}

	/** 사람에게 보일 답. 화면이 어떻게 되는지 물었으면 보이는 모습(seen)을 맨 위에 둡니다. 규칙부터 설명하면 반대로 알아듣습니다. */
	static String replyOf(Map<?, ?> answer) {
		String seen = SmContent.text(answer.get("seen")).trim();
		String reply = SmContent.text(answer.get("reply")).trim();
		return seen.isEmpty() ? reply : "**화면에는 이렇게 보입니다**\n\n" + seen + "\n\n" + reply;
	}

	/**
	 * <pre>
	 * [점검 요청]에서 쓰는 사람의 눈으로 볼 문서. 이 단계에 정해 두지 않았거나 아직 만들어지지 않았으면 null이고, 그때는 도우미가 점검합니다.
	 * 도우미가 원본(JSON)을 고치는 단계의 문서 목록에는 사람용 문서 대신 원본이 들어 있습니다. 그래서 목록에 없으면 작업 폴더에서 읽습니다.
	 * 목록만 보았더니 승인의 점검을 도우미가 대신했습니다(2026-12-31).
	 * </pre>
	 */
	Doc planOf(Scene scene, String name) {
		if (name.isEmpty()) {
			return null;
		}
		Doc doc = scene.doc(name);
		return doc != null || scene.workFolder == null ? doc : this.readDoc(name, new File(scene.workFolder, name));
	}

	/** 점검에서 볼 문서들을 이은 글. 하나라도 아직 없으면 빈 글이고, 그때는 도우미가 점검합니다. 하나뿐이면 그 문서 그대로입니다. */
	String planText(Scene scene, List<String> names) {
		StringBuilder text = new StringBuilder();
		for (String name : names) {
			Doc doc = this.planOf(scene, name);
			if (doc == null) {
				return "";
			}
			text.append(names.size() > 1 ? "## " + name + "\n" : "").append(doc.text).append(names.size() > 1 ? "\n\n" : "");
		}
		return text.toString();
	}

	/**
	 * <pre>
	 * 분석 문서를 쓰는 사람의 눈으로 점검하고(PlanCheck), 찾은 것과 그것을 한 번에 고칠 의견을 남깁니다.
	 * 분석 단계에서 찾은 것은 모두 무엇을 만들지에 대한 것이라 요구 명세부터 고치게 합니다. 요구가 바뀌면 뒤 문서도 따라 맞춥니다.
	 * 예시가 적힌 문서를 정해 둔 단계(설정 plan-check-examples)는 그 예시를 계획대로 해 보고, 찾은 것을 그 단계의 결정으로 고치게 합니다.
	 * </pre>
	 */
	private void checkPlan(Scene scene, String plan, List<Map<String, Object>> history, Map<String, Object> docHashes) {
		String decided = this.runService.decidedText(scene.requestId);
		String later = decided.isEmpty() ? "" : "\n\n## 요청서 뒤에 담당자가 정한 것\n" + decided;
		String said = saidText(scene, history) + later;
		Doc code = this.planOf(scene, this.settings.planCheckSources(scene.stage));
		String sources = code != null ? code.text : PlanCheck.sourcesOf(plan, scene.sourceRoot.isEmpty() ? null : new File(scene.sourceRoot));
		Doc examples = this.planOf(scene, this.settings.planCheckExamples(scene.stage));
		PlanCheck.Found found = examples == null ? this.planCheck.run(said, plan, sources) : this.planCheck.walk(examples.text + later, plan, sources);
		AssistClashes clashes = new AssistClashes(found.clashes, said);
		boolean requestStage = STAGE_REQUEST.equals(scene.stage);
		Scene place = requestStage ? scene.waiting : scene;
		String own = this.settings.planCheckDecision(scene.stage);
		String decision = place == null ? "" : this.routesOf(place).contains(own) ? own : this.requirementDecision(place);
		List<Map<String, Object>> issues = clashes.issues(decision);
		List<String> fixes = new ArrayList<String>();
		List<Map<String, String>> evidence = new ArrayList<Map<String, String>>();
		for (Map<String, String> item : found.items) {
			Map<String, Object> issue = new LinkedHashMap<String, Object>();
			issue.put("title", item.get("title"));
			issue.put("fix", item.get("fix"));
			issue.put("decision", item.get("fix").isEmpty() ? "" : decision);
			issue.put("proposals", new ArrayList<Integer>());
			issues.add(issue);
			if (!item.get("fix").isEmpty() && !fixes.contains(item.get("fix"))) {
				fixes.add(item.get("fix"));
			}
			if (!item.get("why").isEmpty()) {
				evidence.add(Map.of("where", item.get("why"), "note", item.get("title")));
			}
		}
		StringBuilder opinion = new StringBuilder(clashes.isEmpty() || clashes.needsChoice() ? "" : clashes.opinionText() + "\n");
		for (String fix : fixes) {
			opinion.append("- ").append(fix).append("\n");
		}
		String text = opinion.toString().trim();
		Map<String, Object> detail = new LinkedHashMap<String, Object>();
		detail.put("evidence", evidence);
		detail.put("proposals", Collections.emptyList());
		if (!found.forDesign.isEmpty()) {
			detail.put(SmRunService.FOR_DESIGN, found.forDesign);
		}
		if (requestStage) {
			List<String> documentFixes = new ArrayList<String>();
			for (Map<String, Object> issue : issues) {
				String fix = SmContent.text(issue.get("fix")).isEmpty() ? SmContent.text(issue.get("title")) : SmContent.text(issue.get("fix"));
				if (!documentFixes.contains(fix)) {
					documentFixes.add(fix);
				}
			}
			detail.put("documentFixes", textsOf(documentFixes, MAX_DOCUMENT_FIXES, 400));
		} else {
			detail.put("issues", issues);
		}
		// 요구와 시스템 가운데 어느 쪽을 고칠지 사람이 정하기 전에는 한쪽 글을 채워 두지 않는다
		boolean ready = !text.isEmpty() && !decision.isEmpty() && !clashes.needsChoice() && (!requestStage || canFixNow(place));
		if (ready) {
			detail.put("opinion", Map.of("decision", decision, "text", text));
		}
		String guide = issues.isEmpty() ? (requestStage ? nextStep(scene.request) : "") : ready || !requestStage ? "권하는 답은 흔히 쓰는 방식으로 적었습니다. 뜻과 다른 것은 고치거나 지우고 보내 주세요."
			: "**지금 하실 일**: " + this.fixPlace(scene.request, place, decision) + " 뜻과 다른 줄은 고치거나 지워 주세요.\n\n" + text;
		detail.put("docHashes", docHashes);
		this.save(scene, "assistant", "briefing", null, checkReply(issues, requestStage, guide, found), detail, scene.hash);
	}

	/** 이 자리의 [점검 요청]이 바뀐 코드를 따라가 보는 점검인지. 찾은 것을 고칠 결정이 없는 승인(개발하기 전)은 아닙니다. */
	private boolean canCheckCode(Scene scene) {
		if (scene == null || scene.execution == null || scene.pending == null || !this.routesOf(scene).contains(this.settings.codeCheckDecision(scene.stage))) {
			return false;
		}
		return this.codeCheck.ready(scene.execution, this.settings.codeCheckSteps(scene.stage));
	}

	/**
	 * <pre>
	 * 바뀐 코드를 코드 검토 Agent에게 따라가 보게 하고, 찾은 것을 그대로 남깁니다.
	 * 일부러 바꾼 것도 섞여 있을 수 있어 의견을 한꺼번에 채우지 않습니다. 개발자가 하나씩 [의견에 넣기]로 고릅니다.
	 * 점검하는 동안 결정을 보내 코드가 바뀌었으면 '점검'으로 남기지 않습니다. 화면이 지금 코드를 점검한 것으로 세지 않게 하려는 것입니다.
	 * </pre>
	 */
	private void checkCode(Scene scene, Map<String, Object> docHashes) {
		String arrived = this.arrivedAt(scene);
		CodeCheck.Found found = this.codeCheck.run(scene.execution, this.settings.codeCheckSteps(scene.stage));
		List<Map<String, Object>> issues = new ArrayList<Map<String, Object>>();
		List<Map<String, String>> evidence = new ArrayList<Map<String, String>>();
		for (Map<String, String> item : found.items) {
			Map<String, Object> issue = new LinkedHashMap<String, Object>();
			issue.put("title", item.get("title"));
			issue.put("fix", item.get("fix"));
			issue.put("decision", this.settings.codeCheckDecision(scene.stage));
			issue.put("proposals", new ArrayList<Integer>());
			issues.add(issue);
			if (!item.get("why").isEmpty()) {
				evidence.add(Map.of("where", item.get("why"), "note", item.get("title")));
			}
		}
		Map<String, Object> detail = new LinkedHashMap<String, Object>();
		detail.put("evidence", evidence);
		detail.put("proposals", Collections.emptyList());
		detail.put("issues", issues);
		detail.put("docHashes", docHashes);
		Scene now = this.sceneOf(scene.executionId);
		boolean same = now != null && now.stepId.equals(scene.stepId) && Objects.equals(arrived, this.arrivedAt(now));
		this.save(scene, "assistant", same ? "briefing" : "chat", null, codeReply(found, same), detail, scene.hash);
	}

	/** 코드 점검의 결과를 개발자에게 하는 말로 만듭니다. 실행해 본 것이 아니므로 잘 된다고 하지 않습니다. */
	static String codeReply(CodeCheck.Found found, boolean same) {
		StringBuilder reply = new StringBuilder(same ? "" : "점검하는 동안 결정을 보내셔서, 이 결과는 그 전의 코드를 본 것입니다.\n\n");
		reply.append("바뀐 코드를 ").append(found.looked).append("가지 항목으로 따라가 보았습니다. 실행해 본 것은 아닙니다.\n\n");
		if (found.items.isEmpty()) {
			reply.append("깨진 것으로 보이는 동작을 찾지 못했습니다.\n");
		} else {
			reply.append("깨졌거나 달라진 것으로 보이는 동작을 **").append(found.items.size()).append("가지** 찾았습니다. 고칠 것만 [의견에 넣기]를 눌러 주세요.\n");
		}
		if (!found.unknown.isEmpty()) {
			reply.append("\n**코드만으로는 알 수 없어 화면에서 봐야 하는 것**\n\n");
			for (String one : found.unknown) {
				reply.append("- ").append(one).append("\n");
			}
		}
		return reply.toString().trim();
	}

	/** 검토용 분석이 끝나 [분석 문서 고치기]로 문서를 고칠 수 있는지. */
	private static boolean canFixNow(Scene waiting) {
		return waiting != null && SmRunService.REVIEW.equals(waiting.runType);
	}

	/** 현업요청 검토 화면의 점검에서 고칠 것이 없을 때, 다음에 누를 단추를 알려 주는 말입니다. 누를 것이 없는 상태면 빈 글입니다. */
	static String nextStep(Map<String, Object> request) {
		Object status = request == null ? null : request.get("status");
		if (SmStatus.REVIEW.equals(status)) {
			return "**지금 하실 일**: 왼쪽에 '요청서에 없던 결정'이 보이면 먼저 읽어 주세요. 현업에게 물을 것이 없으면 [현업에 확정 요청]을 눌러 주세요.";
		}
		return SmStatus.CONFIRMED.equals(status) ? "**지금 하실 일**: 설계자와 개발자를 고르고 [설계 시작]을 눌러 주세요." : "";
	}

	/** 현업요청 검토 화면에서, 보낼 의견을 어디에 적는지 알려 주는 말입니다. */
	private String fixPlace(Map<String, Object> request, Scene waiting, String decision) {
		if (request != null && SmStatus.CONFIRMED.equals(request.get("status"))) {
			return "현업이 확정했으니 여기서는 고치지 않습니다. [설계 시작]을 누르면 설계자가 '" + STAGE_NAMES.get("spec") + "'에서 먼저 봅니다. 아래 글을 설계자에게 전해 주세요.";
		}
		if (waiting == null || decision.isEmpty()) {
			return "지금은 분석 문서를 고칠 수 있는 분석이 없습니다. 아래 내용을 요청한 사람에게 확인해 답을 받은 뒤 다시 분석해 주세요.";
		}
		return (SmRunService.REVIEW.equals(waiting.runType) ? "[분석 문서 고치기]를 눌러 여는 화면에서 " : "실행 화면의 '" + STAGE_NAMES.getOrDefault(waiting.stage, waiting.stage) + "'에서 ")
			+ "[" + decision + "]을 고르고, 의견 칸에 아래 글을 넣어 보내 주세요.";
	}

	/**
	 * <pre>
	 * 점검 결과를 사람에게 하는 말로 만듭니다.
	 * 실행 화면은 찾은 것을 따로 보이므로 몇 가지인지와 할 일만 적습니다. 현업요청 검토 화면은 찾은 것도 적습니다(listed).
	 * 찾지 못했다는 말이 통과로 읽히지 않게, 무엇을 확인했고 무엇은 확인하지 않았는지를 늘 함께 적습니다.
	 * </pre>
	 */
	static String checkReply(List<Map<String, Object>> issues, boolean listed, String guide, PlanCheck.Found found) {
		StringBuilder reply = new StringBuilder();
		if (issues.isEmpty()) {
			// 확인하지 못한 것까지 "찾지 못했다"고 하면 문제가 없다는 말로 읽힌다
			if (!found.checked.isEmpty()) {
				reply.append(String.join(", ", found.checked)).append("을 찾지 못했습니다. 통과했다는 뜻은 아닙니다.\n");
			}
			if (!guide.isEmpty()) {
				reply.append("\n").append(guide).append("\n");
			}
		} else {
			reply.append("이대로 만들면 요청과 다르거나 쓰는 데 문제가 될 곳을 **").append(issues.size()).append("가지** 찾았습니다.\n");
			if (listed) {
				reply.append("\n");
				for (int i = 0; i < issues.size(); i++) {
					reply.append(i + 1).append(". ").append(SmContent.text(issues.get(i).get("title"))).append("\n");
				}
			}
			reply.append("\n").append(guide).append("\n");
		}
		if (!found.forDesign.isEmpty()) {
			// 같은 문제가 두 점검에서 다른 말로 나오므로 몇 가지인지는 말하지 않는다
			reply.append("\n**설계에서 풀 것**: ");
			if (listed) {
				reply.append("만드는 방법에 대한 것도 찾았습니다. 설계할 때 AI가 이어받습니다. 지금 하실 일은 없습니다.\n");
			} else {
				reply.append("아래는 만드는 방법에 대한 것이라 요구 명세에는 넣지 않아도 됩니다. 승인할 때 의견에 적으면 설계하는 AI가 받습니다.\n\n");
				for (Map<String, String> note : found.forDesign) {
					reply.append("- ").append(note.get("problem")).append("\n");
				}
			}
		}
		if (!found.works.isEmpty()) {
			reply.append("\n**확인한 것**: ").append(found.made ? "요구 명세의 예시 " : "지금 할 수 있는 일 ").append(found.works.size())
				.append(found.made ? "가지를 설계대로 하나씩 해 보았습니다.\n" : "가지를 바뀐 뒤에도 되는지 따라가 보았습니다.\n");
		}
		if (!found.missed.isEmpty()) {
			reply.append("\n**확인하지 못한 것**: ").append(String.join(", ", found.missed)).append("\n");
		}
		reply.append("\n**확인하지 않은 것**: ").append(found.made ? "예시에 없는 동작, 실제로 실행한 결과" : "요청서에 없이 정한 것이 요청한 사람의 뜻과 맞는지").append("\n");
		return reply.toString().trim();
	}

	private static String sourceRootOf(WorkFlowExecution execution) {
		return execution == null ? "" : SmContent.text(ContextResolver.resolve("${state.projectRevision.sourceRoot:}", execution.context(), null));
	}

	/** 목록 속 글만 앞뒤 공백을 지워 모읍니다. 빈 글은 빼고 max개까지, 글마다 cut자까지입니다. */
	static List<String> textsOf(Object raw, int max, int cut) {
		List<String> texts = new ArrayList<String>();
		if (raw instanceof List<?> list) {
			for (Object item : list) {
				String text = SmContent.text(item).trim();
				if (!text.isEmpty() && texts.size() < max) {
					texts.add(SmContent.cut(text, cut));
				}
			}
		}
		return texts;
	}

	/**
	 * <pre>
	 * 현업요청 검토의 도우미가 분석 문서에서 고칠 것이 있다고 했는데 아직 문서가 그대로면 그 목록, 아니면 빈 목록입니다.
	 * 도우미의 가장 최근 답만 봅니다(나중 답이 "고칠 것 없음"이면 빈 목록). 그 답 뒤로 분석 문서가 바뀌었으면 고친 것으로 봅니다.
	 * [설계 시작]은 기다리던 검토용 실행을 끝내고 그때의 문서를 설계로 넘기므로, 고치지 않은 채 시작하면 도우미와 확인한 사실이 사라집니다.
	 * 요청서(00.request.md)는 보지 않습니다. 확정 뒤에는 바뀌지 않고, 고칠 대상은 분석 문서입니다.
	 * </pre>
	 */
	@SuppressWarnings("unchecked")
	static List<String> openFixesOf(List<Map<String, Object>> messages, Map<String, String> currentHashes) {
		for (int i = messages.size() - 1; i >= 0; i--) {
			Map<String, Object> message = messages.get(i);
			if (!"assistant".equals(message.get("role")) || "failed".equals(message.get("kind"))) {
				continue;
			}
			Object detail = message.get("detail");
			Map<String, Object> map = detail instanceof Map<?, ?> ? (Map<String, Object>) detail : Collections.<String, Object>emptyMap();
			List<String> fixes = textsOf(map.get("documentFixes"), MAX_DOCUMENT_FIXES, 400);
			return changedSince(map, currentHashes) ? new ArrayList<String>() : fixes;
		}
		return new ArrayList<String>();
	}

	/**
	 * <pre>
	 * 현업요청 검토의 마지막 점검이 만든, 아직 문서에 반영하지 않은 의견 {decision, text}입니다. 없으면 null입니다.
	 * 점검 뒤에 도우미에게 다른 것을 물어도 남아 있고, 문서가 바뀌거나 다시 점검하면 없어집니다.
	 * </pre>
	 */
	@SuppressWarnings("unchecked")
	static Object openOpinionOf(List<Map<String, Object>> messages, Map<String, String> currentHashes) {
		for (int i = messages.size() - 1; i >= 0; i--) {
			if ("briefing".equals(messages.get(i).get("kind")) && messages.get(i).get("detail") instanceof Map<?, ?> detail) {
				return changedSince((Map<String, Object>) detail, currentHashes) ? null : detail.get("opinion");
			}
		}
		return null;
	}

	/** 그 말을 한 뒤로 분석 문서가 하나라도 바뀌었는지 */
	private static boolean changedSince(Map<String, Object> detail, Map<String, String> currentHashes) {
		if (detail.get("docHashes") instanceof Map<?, ?> then) {
			for (Map.Entry<String, String> entry : currentHashes.entrySet()) {
				Object before = then.get(entry.getKey());
				if (before != null && !before.equals(entry.getValue())) {
					return true;
				}
			}
		}
		return false;
	}

	/** 답 아래에 단추로 보일 '이어서 물어볼 말' */
	private static List<String> followupsOf(Object raw) {
		List<String> followups = new ArrayList<String>();
		if (raw instanceof List<?> list) {
			for (Object one : list) {
				String text = SmContent.text(one).trim();
				if (!text.isEmpty() && followups.size() < MAX_FOLLOWUPS) {
					followups.add(SmContent.cut(text, 200));
				}
			}
		}
		return followups;
	}

	/**
	 * <pre>
	 * 작업 폴더 아래에서 이 단계가 봐야 하는 폴더(설정 assist-folders-{단계})의 파일 경로입니다.
	 * 개발 단계의 도우미가 바뀐 소스를 열어 보는 데 씁니다. 내용은 넘기지 않고 Agent가 Tool로 읽습니다.
	 * </pre>
	 */
	private String filesText(Scene scene) {
		if (scene.workFolder == null) {
			return "";
		}
		List<String> paths = new ArrayList<String>();
		for (String name : this.settings.assistFolders(scene.stage)) {
			collectFiles(new File(scene.workFolder, name), paths);
		}
		Collections.sort(paths);
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < Math.min(paths.size(), MAX_FILES); i++) {
			text.append(paths.get(i)).append("\n");
		}
		if (paths.size() > MAX_FILES) {
			text.append("...(더 있음. searchInFiles로 찾으십시오)\n");
		}
		return text.toString();
	}

	private static void collectFiles(File folder, List<String> paths) {
		File[] files = folder.listFiles();
		if (files == null) {
			return;
		}
		for (File file : files) {
			if (paths.size() > MAX_FILES) {
				return;
			}
			if (Files.isSymbolicLink(file.toPath())) {
				continue;
			}
			if (file.isDirectory()) {
				collectFiles(file, paths);
			} else {
				paths.add(FileAccessRule.normalize(file.getPath()));
			}
		}
	}

	/** 이 단계가 함께 보는 실행 결과(설정 assist-state-{단계}의 state 이름). 값이 없는 이름은 뺍니다 */
	private String resultsText(Scene scene) {
		if (scene.execution == null) {
			return "";
		}
		StringBuilder text = new StringBuilder();
		for (String name : this.settings.assistState(scene.stage)) {
			Object value = ContextResolver.resolve("${state." + name + ":}", scene.execution.context(), null);
			if (value == null || value instanceof String string && string.isEmpty()) {
				continue;
			}
			text.append("[").append(name).append("]\n").append(SmContent.cut(value instanceof String string ? string : this.json(value), STATE_CHARS)).append("\n");
		}
		return text.toString();
	}

	/**
	 * <pre>
	 * 점검이 짚은 '승인하기 전에 고치거나 정할 것'입니다. 화면이 답 위에 이 목록을 보입니다.
	 * Agent가 적은 제안 번호는 빼기 전의 번호라 남은 제안의 번호로 바꿉니다. 하나라도 남지 않았으면 바로 고칠 수 없는 것이라 빈 목록으로 둡니다.
	 * </pre>
	 */
	private List<Map<String, Object>> issuesOf(Scene scene, List<?> raw, Object rawProposals) {
		List<?> all = rawProposals instanceof List<?> list ? list : Collections.emptyList();
		List<Integer> kept = new ArrayList<Integer>();
		int next = 0;
		for (Object one : all) {
			kept.add(one instanceof Map<?, ?> item && this.keeps(scene, item) ? Integer.valueOf(next++) : null);
		}
		List<Map<String, Object>> issues = new ArrayList<Map<String, Object>>();
		for (Object one : raw) {
			if (!(one instanceof Map<?, ?> item) || SmContent.text(item.get("title")).trim().isEmpty()) {
				continue;
			}
			List<Integer> indexes = new ArrayList<Integer>();
			boolean loosens = false;
			if (item.get("proposals") instanceof List<?> numbers) {
				for (Object number : numbers) {
					int at = number instanceof Number value ? value.intValue() : -1;
					if (at >= 0 && at < all.size() && scene.loosening.contains(all.get(at))) {
						loosens = true;
						break;
					}
					if (at < 0 || at >= kept.size() || kept.get(at) == null) {
						indexes.clear();
						break;
					}
					indexes.add(kept.get(at));
				}
			}
			if (loosens) {
				continue; // 시스템의 조건을 풀어 해결하자는 것. 부딪치는 곳은 clashes가 따로 보인다
			}
			Map<String, Object> issue = new LinkedHashMap<String, Object>();
			issue.put("title", SmContent.text(item.get("title")).trim());
			issue.put("fix", SmContent.text(item.get("fix")).trim());
			// 이 승인에 있는 결정일 때만 화면에 권한다
			String decision = SmContent.text(item.get("decision")).trim();
			issue.put("decision", this.routesOf(scene).contains(decision) ? decision : "");
			issue.put("proposals", indexes);
			issues.add(issue);
		}
		return issues;
	}

	/** 요청서와 담당자가 도우미에게 한 말입니다. 도우미가 "요청한 사람이 말했다"고 옮겨 적은 글을 여기서 찾습니다. */
	private static String saidText(Scene scene, List<Map<String, Object>> history) {
		Doc request = scene.doc(REQUEST_DOCUMENT);
		StringBuilder text = new StringBuilder(request == null || request.text == null ? "" : request.text);
		for (Map<String, Object> message : history) {
			if ("user".equals(message.get("role"))) {
				text.append("\n").append(SmContent.text(message.get("body")));
			}
		}
		return text.toString();
	}

	/** 이 승인에서 고를 수 있는 결정 가운데 첫 문서(요구 명세)부터 고치는 결정입니다(설정 fix-chain, fix-decisions). 없으면 빈 글 */
	@SuppressWarnings("unchecked")
	private String requirementDecision(Scene scene) {
		Map<String, Object> guide = this.settings.fixGuide();
		List<String> chain = (List<String>) guide.get("chain");
		List<String> routes = this.routesOf(scene);
		for (Map.Entry<String, Map<String, String>> one : ((Map<String, Map<String, String>>) guide.get("decisions")).entrySet()) {
			if (!chain.isEmpty() && chain.get(0).equals(one.getValue().get("start")) && routes.contains(one.getKey())) {
				return one.getKey();
			}
		}
		return "";
	}

	/**
	 * <pre>
	 * 시스템의 기존 조건을 푸는 제안(loosens가 있는 것)을 고릅니다. 같은 문제(issue)를 함께 고치는 제안도 넣습니다.
	 * 변경 대상과 고칠 곳처럼 짝을 이루는 제안은 하나에만 loosens를 적는 일이 있어, 하나만 빼면 반쪽이 남습니다.
	 * </pre>
	 */
	static List<Object> looseningOf(Object rawProposals, Object rawIssues) {
		List<Object> loosening = new ArrayList<Object>();
		List<?> proposals = rawProposals instanceof List<?> list ? list : Collections.emptyList();
		for (Object one : proposals) {
			if (one instanceof Map<?, ?> item && !SmContent.text(item.get("loosens")).trim().isEmpty()) {
				loosening.add(one);
			}
		}
		for (Object issue : rawIssues instanceof List<?> list ? list : Collections.emptyList()) {
			List<Object> together = new ArrayList<Object>();
			boolean loosens = false;
			if (issue instanceof Map<?, ?> item && item.get("proposals") instanceof List<?> numbers) {
				for (Object number : numbers) {
					int at = number instanceof Number value ? value.intValue() : -1;
					if (at >= 0 && at < proposals.size()) {
						together.add(proposals.get(at));
						loosens = loosens || loosening.contains(proposals.get(at));
					}
				}
			}
			if (loosens) {
				loosening.addAll(together);
			}
		}
		return loosening;
	}

	private boolean keeps(Scene scene, Map<?, ?> item) {
		return dropReason(scene, item) == null;
	}

	/** 제안을 뺄 까닭입니다. 남길 제안이면 null, 고칠 수 없는 문서면 DROP_DOCUMENT, 항목을 가리지 못하면 DROP_FORM, 시스템의 기존 조건을 풀면 DROP_LOOSENS */
	private static String dropReason(Scene scene, Map<?, ?> item) {
		Doc doc = scene.doc(SmContent.text(item.get("document")).trim());
		if (doc == null || !doc.editable || doc.original == null) {
			return DROP_DOCUMENT;
		}
		if (scene.loosening.contains(item)) {
			return DROP_LOOSENS;
		}
		if (SmContent.text(item.get("list")).trim().isEmpty()) {
			return DROP_FORM;
		}
		if (!SmContent.text(item.get("remove")).trim().isEmpty()) {
			return null;
		}
		boolean named = item.get("item") instanceof Map<?, ?> fields && !SmContent.text(fields.get(keyOf(item))).isEmpty();
		return named ? null : DROP_FORM;
	}

	private static final String DROP_DOCUMENT = "document";
	private static final String DROP_FORM = "form";
	private static final String DROP_LOOSENS = "loosens";

	/**
	 * <pre>
	 * 고칠 수 있는 문서에 대한 제안만 남깁니다. 뺀 제안은 몇 건인지, 왜 뺐는지 답 끝에 알립니다.
	 * 하나도 남지 않으면 답 본문이 [반영]을 말해도 화면에는 누를 것이 없다고 분명히 적습니다.
	 * </pre>
	 */
	private List<Map<String, Object>> proposalsOf(Scene scene, Object raw, StringBuilder reply) {
		List<Map<String, Object>> proposals = new ArrayList<Map<String, Object>>();
		int lockedDocs = 0;
		int badForms = 0;
		int loosening = 0;
		if (raw instanceof List<?> list) {
			for (Object one : list) {
				if (!(one instanceof Map<?, ?> item)) {
					continue;
				}
				String name = SmContent.text(item.get("document")).trim();
				String reason = dropReason(scene, item);
				if (DROP_DOCUMENT.equals(reason)) {
					lockedDocs++;
					continue;
				}
				if (DROP_FORM.equals(reason)) {
					badForms++;
					continue;
				}
				if (DROP_LOOSENS.equals(reason)) {
					loosening++;
					continue;
				}
				Map<String, Object> proposal = new LinkedHashMap<String, Object>();
				proposal.put("document", name);
				Doc doc = scene.doc(name);
				this.describeItemChange(doc, item, proposal);
				proposal.put("reason", SmContent.text(item.get("reason")));
				proposal.put("state", STATE_OPEN);
				proposals.add(proposal);
			}
		}
		reply.append(droppedNotice(lockedDocs, badForms, loosening, proposals.size()));
		return proposals;
	}

	/** 뺀 제안을 알리는 글입니다. 뺀 것이 없으면 빈 글 */
	static String droppedNotice(int lockedDocs, int badForms, int loosening, int kept) {
		if (lockedDocs + badForms + loosening == 0) {
			return "";
		}
		List<String> parts = new ArrayList<String>();
		if (lockedDocs > 0) {
			parts.add("이 단계에서 고칠 수 없는 문서에 대한 제안 " + lockedDocs + "건");
		}
		if (badForms > 0) {
			parts.add("고칠 항목을 가리키지 못한 제안 " + badForms + "건");
		}
		if (loosening > 0) {
			parts.add("시스템의 기존 조건을 푸는 제안 " + loosening + "건");
		}
		String notice = "\n\n(" + String.join(", ", parts) + "은 뺐습니다.";
		if (kept == 0) {
			notice += " 그래서 이 답에는 [반영]할 제안이 없습니다. 고칠 내용은 의견으로 보내 주시고, 필요하면 의견 초안을 요청해 주십시오.)";
		} else {
			notice += " 남은 제안 " + kept + "건만 [반영]할 수 있습니다. 뺀 내용이 필요하면 의견 초안을 요청해 주십시오.)";
		}
		return notice;
	}

	/** 원본 제안을 옮겨 담고, 화면이 보일 이름(label)과 '지금'·'바꾼 뒤' 글을 채웁니다. */
	private void describeItemChange(Doc doc, Map<?, ?> item, Map<String, Object> proposal) {
		String list = SmContent.text(item.get("list")).trim();
		String key = keyOf(item);
		String remove = SmContent.text(item.get("remove")).trim();
		proposal.put("label", doc.original.document());
		proposal.put("list", list);
		proposal.put("key", key);
		if (!remove.isEmpty()) {
			proposal.put("remove", remove);
			Map<String, Object> current = this.itemIn(doc.text, list, key, remove);
			proposal.put("before", current == null ? remove : fieldLines(current, current.keySet()));
			proposal.put("after", "(삭제)");
			return;
		}
		Map<String, Object> fields = mapItem(item.get("item"));
		proposal.put("item", fields);
		Map<String, Object> current = this.itemIn(doc.text, list, key, SmContent.text(fields.get(key)));
		proposal.put("before", current == null ? "(새 항목)" : fieldLines(current, fields.keySet()));
		proposal.put("after", fieldLines(fields, fields.keySet()));
		// 자리를 정한 제안이면 어디에 놓이는지도 보입니다
		String afterKey = SmContent.text(item.get("afterKey")).trim();
		if (!afterKey.isEmpty()) {
			proposal.put("afterKey", afterKey);
			proposal.put("after", proposal.get("after") + "\n" + (FileTool.FIRST_PLACE.equals(afterKey) ? "(자리: 맨 앞)" : "(자리: " + afterKey + " 뒤)"));
		}
	}

	private List<Map<String, Object>> documentsInput(Scene scene) {
		// 뒤 문서(지금 단계의 문서)부터 글자 수를 나눠 줍니다.
		int left = TOTAL_DOC_CHARS;
		String[] contents = new String[scene.docs.size()];
		for (int i = scene.docs.size() - 1; i >= 0; i--) {
			String text = scene.docs.get(i).text;
			int limit = Math.min(DOC_CHARS, Math.max(0, left));
			if (text.length() <= limit) {
				contents[i] = numberLines(text);
			} else if (limit <= 0) {
				contents[i] = "(문서가 많아 내용을 넣지 않았습니다. 필요하면 readFileLines나 readMarkdownSection으로 path를 읽으십시오.)";
			} else {
				contents[i] = numberLines(text.substring(0, limit)) + "\n...(뒷부분 생략. 전체 " + text.length() + "자. 필요하면 readFileLines로 path를 읽으십시오.)";
			}
			left -= Math.min(text.length(), limit);
		}
		List<Map<String, Object>> documents = new ArrayList<Map<String, Object>>();
		for (int i = 0; i < scene.docs.size(); i++) {
			Doc doc = scene.docs.get(i);
			Map<String, Object> one = new LinkedHashMap<String, Object>();
			one.put("name", doc.name);
			one.put("path", doc.file == null ? "" : FileAccessRule.normalize(doc.file.getPath()));
			one.put("editable", Boolean.valueOf(doc.editable));
			one.put("content", contents[i]);
			documents.add(one);
		}
		return documents;
	}

	/**
	 * <pre>
	 * 문서 글의 줄마다 readFileLines와 같은 모양("12: 내용")으로 줄 번호를 붙입니다.
	 * 도우미는 근거와 안내에 "문서:줄"을 적어야 합니다. 번호 없이 넘기면 이미 받은 문서를
	 * 줄 번호를 알아내려고 다시 읽어서, 말 한 번에 LLM 호출이 열 번까지 늘었습니다(2026-12-28, 3분 30초).
	 * </pre>
	 */
	static String numberLines(String text) {
		String[] lines = text.split("\n", -1);
		// 끝 줄바꿈 뒤의 빈 줄은 파일에 없는 줄이라 번호를 붙이지 않습니다.
		int count = lines.length > 1 && lines[lines.length - 1].isEmpty() ? lines.length - 1 : lines.length;
		StringBuilder numbered = new StringBuilder(text.length() + count * 5);
		for (int i = 0; i < count; i++) {
			if (i > 0) {
				numbered.append('\n');
			}
			numbered.append(i + 1).append(": ").append(lines[i]);
		}
		return numbered.toString();
	}

	/** 화면이 보이는 결정과 같게, 검토용 실행에서는 고를 수 있는 결정만. 관리자 전용 결정은 권하지 않게 뺍니다 */
	private List<String> routesOf(Scene scene) {
		List<String> routes = new ArrayList<String>();
		if (scene.pending == null) {
			return routes;
		}
		for (String route : scene.pending.routes()) {
			if (this.settings.adminOnly(scene.stepId, route)) {
				continue;
			}
			if (!SmRunService.REVIEW.equals(scene.runType) || route.equals(this.settings.stopDecision()) || this.settings.reviewReviseDecisions().contains(route)) {
				routes.add(route);
			}
		}
		return routes;
	}

	/** 승인의 결정. 승인이 아닌 화면(request)이면 설정에 적은, 그 화면에서 할 수 있는 일 */
	private String decisionsText(Scene scene) {
		if (scene.pending == null) {
			return this.settings.assistActions(scene.stage);
		}
		StringBuilder text = new StringBuilder();
		Map<String, String> hints = scene.pending == null || scene.pending.hints() == null ? Collections.<String, String>emptyMap() : scene.pending.hints();
		for (String route : this.routesOf(scene)) {
			text.append("- ").append(route);
			if (!StringUtil.isEmpty(hints.get(route))) {
				text.append(": ").append(hints.get(route));
			}
			text.append("\n");
		}
		// 검토용 실행은 승인하지 않고 문서만 고친다. 현업 질문과 확정 요청은 요청 화면의 단추라 따로 알린다
		String extra = SmRunService.REVIEW.equals(scene.runType) ? this.settings.assistActions("review") : "";
		if (!StringUtil.isEmpty(extra)) {
			text.append("이 결정 말고 할 수 있는 일:\n").append(extra).append("\n");
		}
		return text.toString();
	}

	/**
	 * <pre>
	 * 현업요청 검토 화면에서, 이 요청의 가장 최근 실행이 승인에서 기다리면 그 승인과 고를 수 있는 결정을 알려 줍니다.
	 * 도우미가 이 화면에 없는 승인 단추를 이 화면의 일처럼 안내하지 않고, 어느 승인에서 무엇을 고르면 되는지 말하게 하려는 것입니다.
	 * 기다리는 실행이 없으면 빈 글입니다.
	 * </pre>
	 */
	private String waitingText(Scene scene) {
		Scene waiting = scene.waiting;
		// 현업이 확정한 뒤에는 검토 화면에서 문서를 고치지 않는다. 설계자가 요구 명세 승인에서 고친다
		if (waiting == null || SmRunService.REVIEW.equals(waiting.runType) && scene.request != null && SmStatus.CONFIRMED.equals(scene.request.get("status"))) {
			return "";
		}
		String place = STAGE_NAMES.getOrDefault(StringUtil.nullCheck(waiting.stage, ""), waiting.stepId);
		// 검토용 실행의 승인은 설계자의 승인이 아니라 전산 담당자가 지금 열 수 있는 화면이다. 그 화면을 여는 단추를 말해 주지 않으면 설계자의 일로 읽는다.
		String where = SmRunService.REVIEW.equals(waiting.runType)
			? " 이 승인은 설계자가 아니라 전산 담당자가 처리하고, 설계자를 정하기 전에도 이 화면의 [분석 문서 고치기]를 눌러 열 수 있습니다. 안내할 때는 '" + place + "' 이름만 말하지 말고 [분석 문서 고치기]로 연다고 함께 말합니다."
			: "";
		return (SmRunService.REVIEW.equals(waiting.runType) ? "검토용 실행" : "본 실행") + "이 '" + place + "' 승인에서 결정을 기다립니다." + where
			+ " 분석 문서를 고치거나 다시 분석하는 일은 이 화면이 아니라 그 승인에서 합니다. 그 승인에서 고를 수 있는 결정(이것 말고는 고를 수 없습니다):\n"
			+ this.decisionsText(waiting);
	}

	private String notesText(PendingApproval pending) {
		StringBuilder text = new StringBuilder();
		if (pending != null && pending.notes() != null) {
			for (Map.Entry<String, List<String>> note : pending.notes().entrySet()) {
				text.append("- ").append(note.getKey()).append(": ").append(String.join(" / ", note.getValue())).append("\n");
			}
		}
		return text.toString();
	}

	/** 최근 대화와 제안의 처리 결과. 이번 말(방금 남긴 사람의 말)은 message로 따로 넘기므로 뺍니다 */
	private String historyText(List<Map<String, Object>> messages, String currentMessage) {
		int end = messages.size();
		if (currentMessage != null && end > 0 && "user".equals(messages.get(end - 1).get("role"))) {
			end--;
		}
		StringBuilder text = new StringBuilder();
		for (int i = Math.max(0, end - HISTORY_MESSAGES); i < end; i++) {
			Map<String, Object> message = messages.get(i);
			String stage = STAGE_NAMES.getOrDefault(SmContent.text(message.get("stage")), SmContent.text(message.get("stage")));
			boolean user = "user".equals(message.get("role"));
			text.append("[").append(stage).append("] ").append(user ? "담당자: " : "도우미: ").append(SmContent.cut(SmContent.text(message.get("body")), 1500)).append("\n");
			Map<String, Object> detail = this.mapOf(SmContent.text(message.get("detailJson")));
			List<Map<String, Object>> proposals = listOfMaps(detail.get("proposals"));
			for (int p = 0; p < proposals.size(); p++) {
				Map<String, Object> proposal = proposals.get(p);
				String state = SmContent.text(proposal.get("state"));
				text.append("  제안 ").append(p + 1).append(" (").append(proposal.get("document")).append(", ")
					.append(STATE_APPLIED.equals(state) ? "반영함" : STATE_IGNORED.equals(state) ? "무시함" : "아직 처리하지 않음").append("): ")
					.append(SmContent.cut(SmContent.text(proposal.get("reason")), 300)).append("\n");
			}
			if (detail.get("opinion") instanceof Map<?, ?> opinion) {
				text.append("  의견 초안 (").append(opinion.get("decision")).append("): ").append(SmContent.cut(SmContent.text(opinion.get("text")), 500)).append("\n");
			}
		}
		return text.toString();
	}

	/** 같은 단계의 지난 점검 뒤에 바뀐 문서. 처음이면 빈 글 */
	private String changedText(Scene scene, List<Map<String, Object>> messages) {
		for (int i = messages.size() - 1; i >= 0; i--) {
			Map<String, Object> message = messages.get(i);
			if (!scene.stage.equals(message.get("stage")) || !"briefing".equals(message.get("kind"))) {
				continue;
			}
			Object hashes = this.mapOf(SmContent.text(message.get("detailJson"))).get("docHashes");
			Map<?, ?> before = hashes instanceof Map<?, ?> map ? map : Collections.emptyMap();
			List<String> changed = new ArrayList<String>();
			for (Doc doc : scene.docs) {
				if (!doc.hash.equals(before.get(doc.name))) {
					changed.add(doc.name + (before.containsKey(doc.name) ? " (바뀜)" : " (새로 생김)"));
				}
			}
			return changed.isEmpty() ? "지난 점검 뒤에 바뀐 문서가 없습니다." : String.join(", ", changed);
		}
		return "";
	}

	/* ============================== 장면(지금 도우미가 붙은 승인) ============================== */

	/** 실행이 도우미가 붙는 승인에서 기다리고 있으면 그 장면, 아니면 null */
	private Scene sceneOf(String executionId) {
		Map<String, Object> owner = this.store.one("selectRunOwner", SmStore.params("executionId", executionId));
		if (owner == null) {
			return null;
		}
		WorkFlowExecution execution = this.executionService.find(executionId);
		PendingApproval pending = this.executionService.pendingApproval(execution);
		if (pending == null) {
			return null;
		}
		String stage = this.settings.assistStages().get(pending.stepId());
		File workFolder = this.runService.workFolderOf(executionId);
		if (stage == null || workFolder == null) {
			return null;
		}
		Scene scene = new Scene();
		scene.requestId = SmContent.text(owner.get("requestId"));
		scene.executionId = executionId;
		scene.runType = SmContent.text(owner.get("runType"));
		scene.stepId = pending.stepId();
		scene.stage = stage;
		scene.execution = execution;
		scene.pending = pending;
		scene.sourceRoot = sourceRootOf(execution);
		scene.workFolder = workFolder;
		scene.request = this.store.one("selectRequest", SmStore.params("requestId", scene.requestId));
		List<String> editable = this.settings.assistEditable(stage);
		for (String name : this.settings.assistDocuments(stage)) {
			Doc original = editable.contains(name) ? this.originalDoc(name, workFolder) : null;
			if (original != null) {
				scene.docs.add(original);
				continue;
			}
			File file = new File(workFolder, name);
			if (!file.isFile() && workFolder.getParentFile() != null) {
				file = new File(workFolder.getParentFile(), name);
			}
			Doc doc = this.readDoc(name, file);
			if (doc != null) {
				// 원본 없이 읽은 문서는 고칠 수 없습니다(원본이 있어야 [반영]할 수 있습니다).
				doc.editable = false;
				scene.docs.add(doc);
			}
		}
		scene.hash = hashOf(scene);
		return scene;
	}

	/**
	 * <pre>
	 * 현업요청 검토 화면의 장면입니다. 지금 요청서와, 가장 최근 실행이 만든 분석 문서를 봅니다.
	 * 승인이 없으므로 실행ID와 step id는 빈 글로 남기고, 고칠 수 있는 문서가 없습니다.
	 * </pre>
	 */
	private Scene sceneOfRequest(String requestId) {
		Scene scene = new Scene();
		scene.requestId = requestId;
		scene.executionId = "";
		scene.stepId = "";
		scene.stage = STAGE_REQUEST;
		scene.runType = SmRunService.REVIEW;
		scene.request = this.store.one("selectRequest", SmStore.params("requestId", requestId));
		if (scene.request == null) {
			return null;
		}
		// 요청서는 파일이 아니라 지금 내용으로 만듭니다(실행에 넘긴 뒤에 고쳤을 수 있습니다).
		Doc request = new Doc();
		request.name = REQUEST_DOCUMENT;
		request.text = this.requestService.document(scene.request);
		request.hash = sha256(request.text);
		scene.docs.add(request);
		List<Map<String, Object>> runs = this.store.list("selectRunList", SmStore.params("requestId", requestId));
		File workFolder = runs.isEmpty() ? null : this.runService.workFolderOf(SmContent.text(runs.get(0).get("executionId")));
		if (!runs.isEmpty()) {
			scene.waiting = this.waitingOf(runs.get(0));
			scene.sourceRoot = sourceRootOf(this.executionService.find(SmContent.text(runs.get(0).get("executionId"))));
		}
		// 지금 코드를 모아 둔 문서처럼 목록에 없는 것은 점검이 작업 폴더에서 읽는다(planOf). 비워 두었더니 지금 하던 일을 늘 확인하지 못했다
		scene.workFolder = workFolder;
		for (String name : this.settings.assistDocuments(STAGE_REQUEST)) {
			if (workFolder == null || request.name.equals(name)) {
				continue;
			}
			Doc doc = this.readDoc(name, new File(workFolder, name));
			if (doc != null) {
				scene.docs.add(doc);
			}
		}
		scene.hash = hashOf(scene);
		return scene;
	}

	/** 실행이 승인에서 기다리면 그 승인만 담은 장면(문서는 읽지 않습니다), 아니면 null */
	private Scene waitingOf(Map<String, Object> run) {
		WorkFlowExecution execution = this.executionService.find(SmContent.text(run.get("executionId")));
		PendingApproval pending = execution == null ? null : this.executionService.pendingApproval(execution);
		if (pending == null) {
			return null;
		}
		Scene waiting = new Scene();
		waiting.runType = SmContent.text(run.get("runType"));
		waiting.stepId = pending.stepId();
		waiting.stage = this.settings.assistStages().get(pending.stepId());
		waiting.pending = pending;
		return waiting;
	}

	/** 일을 시작하는 때의 장면을 다시 읽습니다(그사이 문서나 단계가 바뀌었을 수 있습니다) */
	private Scene latestScene(String requestId, String executionId) {
		return executionId == null ? this.sceneOfRequest(requestId) : this.sceneOf(executionId);
	}

	/** 문서 name에 원본이 설정돼 있고 작업 폴더에 그 원본이 있으면 원본을 고칠 수 있는 문서로 돌려줍니다. 아니면 null */
	private Doc originalDoc(String name, File workFolder) {
		for (SmSettings.AssistOriginal original : this.settings.assistOriginals()) {
			if (original.document().equals(name)) {
				Doc doc = this.readDoc(original.source(), new File(workFolder, original.source()));
				if (doc != null) {
					doc.editable = true;
					doc.original = original;
				}
				return doc;
			}
		}
		return null;
	}

	/** 문서 하나를 읽습니다. 없거나 너무 크거나 읽지 못하면 null */
	private Doc readDoc(String name, File file) {
		if (!file.isFile() || file.length() > MAX_DOC_BYTES) {
			return null;
		}
		Doc doc = new Doc();
		doc.name = name;
		doc.file = file;
		try {
			doc.text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
		} catch (IOException e) {
			this.warn("도우미가 문서를 읽지 못했습니다: " + file + " (" + e.getMessage() + ")");
			return null;
		}
		doc.hash = sha256(doc.text);
		return doc;
	}

	private static String hashOf(Scene scene) {
		StringBuilder all = new StringBuilder();
		for (Doc doc : scene.docs) {
			all.append(doc.name).append('\n').append(doc.hash).append('\n');
		}
		return sha256(scene.stepId + "\n" + all);
	}

	/**
	 * <pre>
	 * 실행의 결정 목록(decisions.json)에서 항목마다 적힌 기본안과, 개발 전에 고를 것으로 표시된 항목을 돌려줍니다({defaults: {D-01: 글}, keys: [D-01]}).
	 * 화면이 '기본안대로'를 적용할 항목을 서버와 같은 기준으로 가르려고 읽습니다. 기본안 칸이 없는 예전 항목은 담지 않고,
	 * 목록이 없거나 읽지 못하면 빈 목록입니다.
	 * </pre>
	 */
	public Map<String, Object> decisionDefaults(String requestId, String executionId, SmUser user) {
		this.requireRead(requestId, executionId, user);
		Map<String, Object> defaults = new LinkedHashMap<String, Object>();
		List<String> keys = new ArrayList<String>();
		File workFolder = this.runService.workFolderOf(executionId);
		File ledger = workFolder == null ? null : new File(workFolder, "decisions.json");
		if (ledger != null && ledger.isFile()) {
			try {
				List<Map<String, Object>> entries = this.objectMapper.readValue(ledger, new TypeReference<List<Map<String, Object>>>() {
				});
				for (Map<String, Object> entry : entries) {
					if (entry.containsKey("default")) {
						defaults.put(SmContent.text(entry.get("id")), SmContent.text(entry.get("default")));
					}
					if (Boolean.TRUE.equals(entry.get("first"))) {
						keys.add(SmContent.text(entry.get("id")));
					}
				}
			} catch (IOException e) {
				this.info("결정 목록을 읽지 못했습니다(" + executionId + "): " + e.getMessage());
			}
		}
		Map<String, Object> answer = new LinkedHashMap<String, Object>();
		answer.put("defaults", defaults);
		answer.put("keys", keys);
		// 결정 카드의 [해당 없음]이 바로 뺄 수 있는 항목인지 가립니다. 근거를 못 읽은 대상은 화면이 바로 빼지 않게 안내합니다
		String basisFile = this.settings.decisionBasisFile();
		answer.put("basis", workFolder == null || basisFile.isEmpty() ? Collections.emptyMap()
			: this.basisOf(new File(workFolder, basisFile), this.settings.decisionBasisList()));
		answer.put("removableBasis", this.settings.decisionRemovableBasis());
		return answer;
	}

	/** 원본 JSON의 목록(listName)에서 id → basis. 파일이 없거나 읽지 못하면 빈 맵입니다 */
	private Map<String, String> basisOf(File original, String listName) {
		if (!original.isFile() || listName.isEmpty()) {
			return Collections.emptyMap();
		}
		try {
			return basisOf(this.objectMapper.readValue(original, new TypeReference<Map<String, Object>>() {
			}).get(listName));
		} catch (IOException e) {
			this.info("근거를 읽을 원본을 읽지 못했습니다(" + original + "): " + e.getMessage());
			return Collections.emptyMap();
		}
	}

	/** 목록의 항목마다 id → basis. id나 basis가 빈 항목은 뺍니다 */
	static Map<String, String> basisOf(Object list) {
		Map<String, String> basis = new LinkedHashMap<String, String>();
		for (Map<String, Object> item : listOfMaps(list)) {
			String id = SmContent.text(item.get("id")).trim();
			String value = SmContent.text(item.get("basis")).trim();
			if (!id.isEmpty() && !value.isEmpty()) {
				basis.put(id, value);
			}
		}
		return basis;
	}

	/** 실행이 이 요청의 것이고 볼 수 있는 사람인지 */
	private WorkFlowExecution requireRead(String requestId, String executionId, SmUser user) {
		Map<String, Object> owner = this.store.one("selectRunOwner", SmStore.params("executionId", executionId));
		if (owner == null || !requestId.equals(owner.get("requestId"))) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "이 요청의 실행이 아닙니다.");
		}
		WorkFlowExecution execution = this.executionService.find(executionId);
		if (!user.admin()) {
			String denial = this.accessPolicy.denyRead(execution, user.userId());
			if (denial != null) {
				throw new ResponseStatusException(HttpStatus.FORBIDDEN, denial);
			}
		}
		return execution;
	}

	/** 지금 도우미와 대화하고 제안을 반영할 수 있는지(그 단계의 담당자와 관리자) */
	private Scene requireTalk(String requestId, String executionId, SmUser user) {
		if (executionId == null) {
			Map<String, Object> request = this.requestService.requireOps(requestId, user);
			if (!REQUEST_STATUSES.contains(request.get("status"))) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "검토 중인 요청에서만 도우미와 대화할 수 있습니다. 설계와 개발 중에는 실행 화면에서 이어서 물어 주십시오.");
			}
			return this.sceneOfRequest(requestId);
		}
		WorkFlowExecution execution = this.requireRead(requestId, executionId, user);
		Scene scene = this.sceneOf(executionId);
		if (scene == null) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "지금은 도우미와 대화하는 단계가 아닙니다. 담당자의 결정을 기다리는 승인 단계에서 쓸 수 있습니다.");
		}
		if (!this.canOperate(execution, user)) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, this.accessPolicy.denyOperate(execution, user.userId()));
		}
		return scene;
	}

	private boolean canOperate(WorkFlowExecution execution, SmUser user) {
		return user.admin() || this.accessPolicy.denyOperate(execution, user.userId()) == null;
	}

	/* ============================== 저장 ============================== */

	private void save(Scene scene, String role, String kind, String authorId, String body, Map<String, Object> detail, String docHash) {
		this.store.write("insertAssistMessage", SmStore.params("requestId", scene.requestId, "executionId", scene.executionId, "stepId", scene.stepId,
			"stage", scene.stage, "role", role, "kind", kind, "authorId", authorId, "body", body, "detailJson", detail == null ? null : this.json(detail),
			"docHash", docHash));
	}

	/** 한 줄기의 말만 남깁니다. request가 true면 현업요청 검토 화면의 말, false면 실행 화면의 말입니다 */
	static List<Map<String, Object>> conversationOf(List<Map<String, Object>> messages, boolean request) {
		List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
		for (Map<String, Object> message : messages) {
			if (STAGE_REQUEST.equals(message.get("stage")) == request) {
				result.add(message);
			}
		}
		return result;
	}

	/** 현업요청 검토 화면의 말을 저장된 detail(docHashes 포함)을 풀어 돌려줍니다(openFixesOf용) */
	private List<Map<String, Object>> requestMessagesWithHashes(String requestId) {
		List<Map<String, Object>> messages = conversationOf(this.store.list("selectAssistMessageList", SmStore.params("requestId", requestId)), true);
		for (Map<String, Object> message : messages) {
			message.put("detail", this.mapOf(SmContent.text(message.get("detailJson"))));
		}
		return messages;
	}

	/** 장면의 분석 문서(요청서 빼고) 이름 → 지문 */
	private static Map<String, String> analysisHashesOf(Scene scene) {
		Map<String, String> hashes = new LinkedHashMap<String, String>();
		for (Doc doc : scene.docs) {
			if (!REQUEST_DOCUMENT.equals(doc.name)) {
				hashes.put(doc.name, doc.hash);
			}
		}
		return hashes;
	}

	/** 화면에 보낼 대화. 저장 형식(detailJson, docHash)은 풀어서 보냅니다 */
	/** 정한 것 가운데 도우미가 권한 글을 그대로 보낸 줄에 advised를 적습니다. 글이 한 자라도 다르면 사람이 고친 것으로 봅니다. */
	public List<Map<String, Object>> markAdvised(String requestId, List<Map<String, Object>> items) {
		List<Map<String, Object>> messages = new ArrayList<Map<String, Object>>(this.messages(requestId, true));
		messages.addAll(this.messages(requestId, false));
		markAdvised(items, messages);
		return items;
	}

	static void markAdvised(List<Map<String, Object>> items, List<Map<String, Object>> messages) {
		Set<String> advised = new HashSet<String>();
		for (Map<String, Object> message : messages) {
			if (message.get("detail") instanceof Map<?, ?> detail && detail.get("opinion") instanceof Map<?, ?> opinion) {
				for (String line : SmContent.text(opinion.get("text")).split("\r?\n")) {
					advised.add(line.trim().replaceFirst("^-\\s+", ""));
				}
			}
		}
		for (Map<String, Object> item : items) {
			if (advised.contains(item.get("text"))) {
				item.put("advised", Boolean.TRUE);
			}
		}
	}

	private List<Map<String, Object>> messages(String requestId, boolean request) {
		List<Map<String, Object>> messages = conversationOf(this.store.list("selectAssistMessageList", SmStore.params("requestId", requestId)), request);
		for (Map<String, Object> message : messages) {
			Map<String, Object> detail = this.mapOf(SmContent.text(message.remove("detailJson")));
			detail.remove("docHashes");
			message.put("detail", detail);
			message.remove("docHash");
		}
		return messages;
	}

	private Map<String, Object> mapOf(String json) {
		if (StringUtil.isEmpty(json)) {
			return new LinkedHashMap<String, Object>();
		}
		try {
			return this.objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {
			});
		} catch (IOException e) {
			this.warn("도우미 대화의 내용을 읽지 못했습니다: " + e.getMessage());
			return new LinkedHashMap<String, Object>();
		}
	}

	private String json(Object value) {
		try {
			return this.objectMapper.writeValueAsString(value);
		} catch (IOException e) {
			throw new IllegalStateException("도우미 대화를 저장할 모양으로 바꾸지 못했습니다: " + e.getMessage(), e);
		}
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> listOfMaps(Object value) {
		List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
		if (value instanceof List<?> list) {
			for (Object one : list) {
				if (one instanceof Map<?, ?>) {
					result.add((Map<String, Object>) one);
				}
			}
		}
		return result;
	}

	private static String sha256(String text) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
			StringBuilder hex = new StringBuilder();
			for (byte b : digest) {
				hex.append(String.format("%02x", Integer.valueOf(b & 0xff)));
			}
			return hex.toString();
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/** 도우미가 일하는 자리 하나: 단계와 문서. 승인 자리면 실행과 기다리는 승인도 담습니다(요청 자리는 둘 다 null) */
	static class Scene {
		String requestId;
		String executionId;
		String runType;
		String stepId;
		String stage;
		WorkFlowExecution execution;
		/** 지금 단계의 문서가 기준으로 삼은 소스 폴더. 모르면 빈 글 */
		String sourceRoot = "";
		PendingApproval pending;
		/** 현업요청 검토 화면에서, 이 요청의 가장 최근 실행이 기다리는 승인. 없으면 null */
		Scene waiting;
		File workFolder;
		Map<String, Object> request;
		List<Doc> docs = new ArrayList<Doc>();
		/** 단계와 문서 내용의 지문. 점검 기록에 남깁니다 */
		String hash;
		/** 시스템의 기존 조건을 푸는 제안과, 그것과 한 문제를 함께 고치는 제안. 화면에 내지 않습니다 */
		List<Object> loosening = new ArrayList<Object>();

		Doc doc(String name) {
			for (Doc doc : this.docs) {
				if (doc.name.equals(name)) {
					return doc;
				}
			}
			return null;
		}
	}

	static class Doc {
		String name;
		File file;
		boolean editable;
		/** 원본(JSON)이면 그 설정. 글로 고치는 문서면 null */
		SmSettings.AssistOriginal original;
		String text;
		String hash;
	}

}
