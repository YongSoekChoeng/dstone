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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
import net.dstone.ai.api.dto.WorkFlowFileContent;
import net.dstone.ai.api.service.WorkFlowExecutionService;
import net.dstone.ai.api.service.WorkFlowFileService;
import net.dstone.ai.common.exception.ProviderErrorMessage;
import net.dstone.ai.common.expression.ContextResolver;
import net.dstone.ai.common.registry.AgentRegistry;
import net.dstone.ai.common.security.ApiKeyAuthFilter;
import net.dstone.ai.runtime.agent.AgentExecutor;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.runtime.workflow.file.FileAccessRule;
import net.dstone.ai.sm.common.SmSettings;
import net.dstone.ai.sm.common.SmStore;
import net.dstone.ai.sm.request.SmContent;
import net.dstone.ai.sm.run.SmRunService;
import net.dstone.ai.sm.security.SmAccessPolicy;
import net.dstone.ai.sm.security.SmUser;
import net.dstone.common.core.BaseObject;
import net.dstone.common.utils.StringUtil;

/**
 * <pre>
 * 설계 도우미입니다. 영향도 분석 승인과 설계 승인에서 담당자와 대화합니다(설정 dstone.ai.sm.assist-*).
 *
 * - 첫 말: 실행이 그 승인에서 멈추면(SmAssistTrigger) 도우미가 문서를 먼저 확인해 말을 겁니다.
 *   문서가 지난번 첫 말 때와 같으면 다시 만들지 않습니다. 화면을 열 때도 한 번 더 확인합니다(서버를 다시 띄운 경우 등).
 * - 대화: 사람의 말 한 번에 Agent를 한 번 부릅니다. Agent는 Tool로 시스템을 조사하므로 시간이 걸려 뒤에서 돌리고,
 *   화면은 busy가 풀릴 때까지 다시 읽습니다.
 * - 반영: Agent는 문서를 고치지 않고 변경 전/후만 제안합니다. 사람이 [반영]하면 실행 문서 저장과 같은 규칙(WorkFlowFileService)으로 고칩니다.
 *
 * 대화는 요청 하나에 한 줄기입니다. 검토용 실행에서 나눈 말도 본 실행의 도우미가 이어서 봅니다.
 * 엔진은 이 기능을 모릅니다. 문서 이름과 승인 step은 설정으로 받습니다.
 * </pre>
 */
@Service
public class SmAssistService extends BaseObject {

	/** Agent에 넘기는 최근 대화 수 */
	private static final int HISTORY_MESSAGES = 16;
	/** 문서 하나의 글자 수 상한 */
	private static final int DOC_CHARS = 30000;
	/** 문서 전체의 글자 수 상한. 넘으면 앞 단계 문서부터 줄입니다(지금 단계의 문서가 가장 중요합니다) */
	private static final int TOTAL_DOC_CHARS = 90000;
	private static final int MAX_MESSAGE = 4000;
	private static final long MAX_DOC_BYTES = 2L * 1024 * 1024;

	public static final String STATE_OPEN = "open";
	public static final String STATE_APPLIED = "applied";
	public static final String STATE_IGNORED = "ignored";

	/** 도우미가 일하는 중인 요청. 같은 요청에서 첫 말과 대화가 겹치지 않게 합니다. */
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
	private WorkFlowExecutionService executionService;
	@Autowired
	private WorkFlowFileService fileService;
	@Autowired
	private AgentRegistry agentRegistry;
	@Autowired
	private AgentExecutor agentExecutor;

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
	 * 실행 화면이 읽는 대화입니다. 지금 도우미가 붙는 승인에서 기다리는데 첫 말이 없거나 지난 것이면 뒤에서 만들기 시작합니다.
	 * </pre>
	 *
	 * @return {active, stage, stepId, canTalk, busy, editable, messages}
	 */
	public Map<String, Object> view(String requestId, String executionId, SmUser user) {
		WorkFlowExecution execution = this.requireRead(requestId, executionId, user);
		Scene scene = this.sceneOf(executionId);
		boolean preparing = false;
		if (scene != null && !this.busy.contains(requestId) && !scene.hash.equals(this.lastBriefingHash(scene))) {
			preparing = this.submitBriefing(executionId, false);
		}
		Map<String, Object> view = new LinkedHashMap<String, Object>();
		view.put("active", Boolean.valueOf(scene != null));
		view.put("stage", scene == null ? null : scene.stage);
		view.put("stepId", scene == null ? null : scene.stepId);
		view.put("canTalk", Boolean.valueOf(scene != null && this.canOperate(execution, user)));
		view.put("busy", Boolean.valueOf(preparing || this.busy.contains(requestId)));
		view.put("editable", scene == null ? Collections.emptyList() : this.settings.assistEditable(scene.stage));
		view.put("messages", this.messages(requestId));
		return view;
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
						Scene latest = sceneOf(finalExecutionId);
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

	/** [다시 확인]: 문서가 그대로여도 첫 말을 새로 만듭니다. */
	public Map<String, Object> recheck(String requestId, String executionId, SmUser user) {
		this.requireTalk(requestId, executionId, user);
		if (this.busy.contains(requestId)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "도우미가 앞의 일을 하는 중입니다.");
		}
		this.submitBriefing(executionId, true);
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
		Doc doc = scene.doc(name);
		if (doc == null || !doc.editable) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "이 단계에서 고칠 수 없는 문서입니다: " + name);
		}
		String path = FileAccessRule.normalize(doc.file.getPath());
		WorkFlowFileContent content = this.fileService.read(scene.executionId, path);
		String text = content.text();
		String before = SmContent.text(proposal.get("before")).replace("\r\n", "\n");
		String after = SmContent.text(proposal.get("after")).replace("\r\n", "\n");
		if (before.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "바꿀 곳(변경 전)이 비어 있어 반영할 수 없습니다.");
		}
		int first = text.indexOf(before);
		if (first < 0) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "문서에서 바꿀 곳을 찾지 못했습니다. 그사이 문서가 바뀌었을 수 있습니다. 도우미에게 다시 물어 주십시오.");
		}
		if (text.indexOf(before, first + 1) >= 0) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "바꿀 곳이 문서에 여러 군데 있어 어디를 고칠지 정할 수 없습니다. 도우미에게 다시 물어 주십시오.");
		}
		String changed = text.substring(0, first) + after + text.substring(first + before.length());
		this.fileService.save(scene.executionId, path, changed, content.hash());
	}

	/* ============================== 첫 말 ============================== */

	/** 실행이 승인 대기로 멈췄습니다(SmAssistTrigger). 도우미가 붙는 승인이면 첫 말을 준비합니다. */
	public void arrived(String executionId) {
		this.submitBriefing(executionId, false);
	}

	/** @return 뒤에서 만들기 시작했으면 true */
	private boolean submitBriefing(final String executionId, final boolean force) {
		try {
			this.workers.execute(new Runnable() {
				@Override
				public void run() {
					brief(executionId, force);
				}
			});
			return true;
		} catch (RejectedExecutionException e) {
			this.info("도우미가 바빠 첫 말을 미뤘습니다(executionId=" + executionId + ")");
			return false;
		}
	}

	private void brief(String executionId, boolean force) {
		Scene scene;
		try {
			scene = this.sceneOf(executionId);
		} catch (RuntimeException e) {
			this.info("도우미가 실행을 읽지 못했습니다(executionId=" + executionId + "): " + e.getMessage());
			return;
		}
		if (scene == null || (!force && scene.hash.equals(this.lastBriefingHash(scene)))) {
			return;
		}
		if (!this.busy.add(scene.requestId)) {
			return;
		}
		try {
			this.answer(scene, "briefing", null);
		} finally {
			this.busy.remove(scene.requestId);
		}
	}

	private String lastBriefingHash(Scene scene) {
		return this.store.text("selectLastBriefingHash", SmStore.params("requestId", scene.requestId, "executionId", scene.executionId, "stepId", scene.stepId));
	}

	/* ============================== Agent 부르기 ============================== */

	/** Agent를 부르고 답을 남깁니다. 실패해도 예외를 올리지 않고 실패했다는 말을 남깁니다(뒤에서 돌기 때문입니다). */
	private void answer(Scene scene, String mode, String message) {
		boolean briefing = "briefing".equals(mode);
		List<Map<String, Object>> history = this.store.list("selectAssistMessageList", SmStore.params("requestId", scene.requestId));
		Map<String, Object> input = new LinkedHashMap<String, Object>();
		input.put("mode", mode);
		input.put("stage", scene.stage);
		input.put("run_type", scene.runType);
		input.put("project_id", SmContent.text(scene.request.get("projectId")));
		input.put("project_name", SmContent.text(scene.request.get("projectName")));
		input.put("source_dir", SmContent.text(ContextResolver.resolve("${state.projectRevision.sourceRoot:}", scene.execution.context(), null)));
		input.put("documents", this.documentsInput(scene));
		input.put("decisions", this.decisionsText(scene));
		input.put("notes", this.notesText(scene.pending));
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
			Object result = this.agentExecutor.callWithMedia(this.agentRegistry.resolve(this.settings.assistAgent(), ApiKeyAuthFilter.CONSOLE_CALLER),
				ApiKeyAuthFilter.CONSOLE_CALLER, input, null);
			Map<?, ?> answer = result instanceof Map<?, ?> map ? map : Collections.emptyMap();
			Map<String, Object> detail = new LinkedHashMap<String, Object>();
			detail.put("evidence", answer.get("evidence") instanceof List<?> list ? list : Collections.emptyList());
			StringBuilder reply = new StringBuilder(SmContent.text(answer.get("reply")).trim());
			detail.put("proposals", this.proposalsOf(scene, answer.get("proposals"), reply));
			if (answer.get("opinion") instanceof Map<?, ?> opinion && !StringUtil.isEmpty(SmContent.text(opinion.get("text")))) {
				Map<String, Object> draft = new LinkedHashMap<String, Object>();
				String decision = SmContent.text(opinion.get("decision")).trim();
				draft.put("decision", this.routesOf(scene).contains(decision) ? decision : "");
				draft.put("text", SmContent.text(opinion.get("text")).trim());
				detail.put("opinion", draft);
			}
			if (!StringUtil.isEmpty(SmContent.text(answer.get("question")))) {
				detail.put("question", SmContent.text(answer.get("question")).trim());
			}
			if (briefing) {
				detail.put("docHashes", docHashes);
			}
			this.save(scene, "assistant", briefing ? "briefing" : "chat", null, reply.length() == 0 ? "(답이 비어 있습니다)" : reply.toString(), detail,
				briefing ? scene.hash : null);
		} catch (RuntimeException e) {
			this.error("설계 도우미가 답을 만들지 못했습니다(requestId=" + scene.requestId + ", mode=" + mode + "): " + ProviderErrorMessage.of(e)
				+ "\n" + ProviderErrorMessage.stackTraceOf(e));
			Map<String, Object> detail = new LinkedHashMap<String, Object>();
			if (briefing) {
				detail.put("docHashes", docHashes);
			}
			// 첫 말이 실패해도 지문을 남겨, 화면을 열 때마다 다시 부르지 않게 합니다. [다시 확인]으로 다시 부릅니다.
			this.save(scene, "assistant", "failed", null, "답을 만들지 못했습니다. 잠시 뒤에 " + (briefing ? "[다시 확인]을 누르거나 " : "") + "다시 말씀해 주십시오. ("
				+ SmContent.cut(ProviderErrorMessage.of(e), 300) + ")", detail, briefing ? scene.hash : null);
		}
	}

	/** 고칠 수 있는 문서에 대한 제안만 남깁니다. 나머지는 몇 건 뺐는지 답 끝에 알립니다. */
	private List<Map<String, Object>> proposalsOf(Scene scene, Object raw, StringBuilder reply) {
		List<Map<String, Object>> proposals = new ArrayList<Map<String, Object>>();
		int dropped = 0;
		if (raw instanceof List<?> list) {
			for (Object one : list) {
				if (!(one instanceof Map<?, ?> item)) {
					continue;
				}
				String name = SmContent.text(item.get("document")).trim();
				Doc doc = scene.doc(name);
				if (doc == null || !doc.editable || StringUtil.isEmpty(SmContent.text(item.get("before")))) {
					dropped++;
					continue;
				}
				Map<String, Object> proposal = new LinkedHashMap<String, Object>();
				proposal.put("document", name);
				proposal.put("before", SmContent.text(item.get("before")));
				proposal.put("after", SmContent.text(item.get("after")));
				proposal.put("reason", SmContent.text(item.get("reason")));
				proposal.put("state", STATE_OPEN);
				proposals.add(proposal);
			}
		}
		if (dropped > 0) {
			reply.append("\n\n(이 단계에서 바로 고칠 수 없는 문서에 대한 제안 ").append(dropped).append("건은 뺐습니다. 필요하면 의견 초안을 요청해 주십시오.)");
		}
		return proposals;
	}

	private List<Map<String, Object>> documentsInput(Scene scene) {
		// 뒤 문서(지금 단계의 문서)부터 글자 수를 나눠 줍니다.
		int left = TOTAL_DOC_CHARS;
		String[] contents = new String[scene.docs.size()];
		for (int i = scene.docs.size() - 1; i >= 0; i--) {
			String text = scene.docs.get(i).text;
			int limit = Math.min(DOC_CHARS, Math.max(0, left));
			if (text.length() <= limit) {
				contents[i] = text;
			} else if (limit <= 0) {
				contents[i] = "(문서가 많아 내용을 넣지 않았습니다. 필요하면 readFileLines나 readMarkdownSection으로 path를 읽으십시오.)";
			} else {
				contents[i] = text.substring(0, limit) + "\n...(뒷부분 생략. 전체 " + text.length() + "자. 필요하면 readFileLines로 path를 읽으십시오.)";
			}
			left -= Math.min(text.length(), limit);
		}
		List<Map<String, Object>> documents = new ArrayList<Map<String, Object>>();
		for (int i = 0; i < scene.docs.size(); i++) {
			Doc doc = scene.docs.get(i);
			Map<String, Object> one = new LinkedHashMap<String, Object>();
			one.put("name", doc.name);
			one.put("path", FileAccessRule.normalize(doc.file.getPath()));
			one.put("editable", Boolean.valueOf(doc.editable));
			one.put("content", contents[i]);
			documents.add(one);
		}
		return documents;
	}

	/** 화면이 보이는 결정과 같게, 검토용 실행에서는 고를 수 있는 결정만 */
	private List<String> routesOf(Scene scene) {
		List<String> routes = new ArrayList<String>();
		for (String route : scene.pending.routes()) {
			if (!SmRunService.REVIEW.equals(scene.runType) || route.equals(this.settings.stopDecision()) || this.settings.reviewReviseDecisions().contains(route)
				|| this.settings.reviewProceedDecisions().contains(route)) {
				routes.add(route);
			}
		}
		return routes;
	}

	private String decisionsText(Scene scene) {
		StringBuilder text = new StringBuilder();
		Map<String, String> hints = scene.pending.hints() == null ? Collections.<String, String>emptyMap() : scene.pending.hints();
		for (String route : this.routesOf(scene)) {
			text.append("- ").append(route);
			if (!StringUtil.isEmpty(hints.get(route))) {
				text.append(": ").append(hints.get(route));
			}
			text.append("\n");
		}
		return text.toString();
	}

	private String notesText(PendingApproval pending) {
		StringBuilder text = new StringBuilder();
		if (pending.notes() != null) {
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
			String stage = "impact".equals(message.get("stage")) ? "영향도 분석 승인" : "설계 승인";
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

	/** 같은 단계의 지난 첫 말 뒤에 바뀐 문서. 처음이면 빈 글 */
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
			return changed.isEmpty() ? "지난 첫 말 뒤에 바뀐 문서가 없습니다." : String.join(", ", changed);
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
		scene.request = this.store.one("selectRequest", SmStore.params("requestId", scene.requestId));
		List<String> editable = this.settings.assistEditable(stage);
		StringBuilder all = new StringBuilder();
		for (String name : this.settings.assistDocuments(stage)) {
			File file = new File(workFolder, name);
			if (!file.isFile() && workFolder.getParentFile() != null) {
				file = new File(workFolder.getParentFile(), name);
			}
			if (!file.isFile() || file.length() > MAX_DOC_BYTES) {
				continue;
			}
			Doc doc = new Doc();
			doc.name = name;
			doc.file = file;
			doc.editable = editable.contains(name);
			try {
				doc.text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
			} catch (IOException e) {
				this.warn("도우미가 문서를 읽지 못했습니다: " + file + " (" + e.getMessage() + ")");
				continue;
			}
			doc.hash = sha256(doc.text);
			all.append(name).append('\n').append(doc.hash).append('\n');
			scene.docs.add(doc);
		}
		scene.hash = sha256(scene.stepId + "\n" + all);
		return scene;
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
		WorkFlowExecution execution = this.requireRead(requestId, executionId, user);
		Scene scene = this.sceneOf(executionId);
		if (scene == null) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "지금은 도우미와 대화하는 단계가 아닙니다. 영향도 분석 승인이나 설계 승인을 기다릴 때 쓸 수 있습니다.");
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

	/** 화면에 보낼 대화. 저장 형식(detailJson, docHash)은 풀어서 보냅니다 */
	private List<Map<String, Object>> messages(String requestId) {
		List<Map<String, Object>> messages = this.store.list("selectAssistMessageList", SmStore.params("requestId", requestId));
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

	/** 도우미가 붙은 승인 하나: 실행, 기다리는 승인, 그 단계의 문서 */
	private static class Scene {
		String requestId;
		String executionId;
		String runType;
		String stepId;
		String stage;
		WorkFlowExecution execution;
		PendingApproval pending;
		Map<String, Object> request;
		List<Doc> docs = new ArrayList<Doc>();
		/** 단계와 문서 내용의 지문. 바뀌면 첫 말을 새로 만듭니다 */
		String hash;

		Doc doc(String name) {
			for (Doc doc : this.docs) {
				if (doc.name.equals(name)) {
					return doc;
				}
			}
			return null;
		}
	}

	private static class Doc {
		String name;
		File file;
		boolean editable;
		String text;
		String hash;
	}

}
