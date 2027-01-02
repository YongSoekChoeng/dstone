package net.dstone.ai.sm.chat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.ai.content.Media;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import net.dstone.ai.common.definition.agent.AgentDefinition;
import net.dstone.ai.common.registry.AgentRegistry;
import net.dstone.ai.common.security.ApiKeyAuthFilter;
import net.dstone.ai.runtime.agent.AgentExecutor;
import net.dstone.ai.sm.common.SmSettings;
import net.dstone.ai.sm.common.SmStore;
import net.dstone.ai.sm.request.SmAttachmentService;
import net.dstone.ai.sm.request.SmContent;
import net.dstone.ai.sm.request.SmRequestService;
import net.dstone.ai.sm.security.SmUser;
import net.dstone.ai.tools.knowledge.KnowledgeDocTool;
import net.dstone.common.core.BaseObject;
import net.dstone.common.utils.StringUtil;

/**
 * <pre>
 * 업무 요청 화면에서 AI를 부르는 일입니다. 말 한 번에 Agent를 한 번 부릅니다.
 * 대화 기억은 Redis가 아니라 DB의 요청 초안과 최근 대화를 입력으로 넘겨 이어 갑니다.
 * </pre>
 */
@Service
public class SmChatService extends BaseObject {

	private static final int HISTORY_MESSAGES = 12;
	private static final int HISTORY_FINDINGS = 30;
	/** 점검에서 짚은 곳에 답한 말의 머리글. 화면(sm-request.js)이 붙입니다 */
	private static final String FINDING_PREFIX = "[점검에서 짚은 곳] ";
	/** 첨부 하나의 내용을 Agent에 넘기는 글자 수 상한. 화면 요약(SmAttachmentService)도 이 길이에 맞춘다 */
	public static final int PROMPT_ATTACHMENT_CHARS = 6000;
	/** 앞에서 올린 파일의 내용을 다시 넘길 때의 전체 글자 수 상한 */
	private static final int PROMPT_EARLIER_CHARS = 12000;
	private static final int MAX_MESSAGE = 8000;
	private static final int MAX_IMAGES = 4;
	/** 이보다 짧은 말("네", 선택지 하나)은 문서를 찾지 않습니다 */
	private static final int MIN_SEARCH_CHARS = 12;
	private static final int SEARCH_COUNT = 3;

	/** 답을 만드는 중인 요청. 같은 요청의 말이 겹치지 않게 합니다. */
	private final Set<String> busy = ConcurrentHashMap.newKeySet();

	@Autowired
	private SmStore store;
	@Autowired
	private SmSettings settings;
	@Autowired
	private SmRequestService requestService;
	@Autowired
	private SmAttachmentService attachmentService;
	@Autowired
	private AgentRegistry agentRegistry;
	@Autowired
	private AgentExecutor agentExecutor;
	@Autowired
	private KnowledgeDocTool knowledgeDocTool;
	@Autowired
	private SmScreenSources screenSources;

	/**
	 * 작성자의 말과 첨부를 Agent에 넘기고, 답과 초안 변경분을 저장합니다.
	 *
	 * @return {changed: 바뀐 칸, newItem: 새 항목 제안(없으면 null)}
	 */
	public Map<String, Object> turn(String requestId, SmUser user, String itemId, String text, List<Long> attachmentIds) {
		Map<String, Object> request = this.requestService.requireEditable(requestId, user);
		String message = text == null ? "" : SmContent.cut(text.trim(), MAX_MESSAGE);
		if (StringUtil.isEmpty(message) && attachmentIds.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "내용을 입력해 주십시오.");
		}
		if (!this.busy.add(requestId)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "앞의 말씀에 답하는 중입니다. 잠시만 기다려 주십시오.");
		}
		try {
			String projectId = SmContent.text(request.get("projectId"));
			List<Map<String, Object>> files = new ArrayList<Map<String, Object>>();
			List<Media> images = new ArrayList<Media>();
			StringBuilder names = new StringBuilder();
			for (Map<String, Object> attachment : this.attachmentService.list(requestId)) {
				if (!attachmentIds.contains(Long.valueOf(((Number) attachment.get("attachmentId")).longValue()))) {
					continue;
				}
				Map<String, Object> file = new LinkedHashMap<String, Object>();
				file.put("id", String.valueOf(attachment.get("attachmentId")));
				file.put("name", attachment.get("fileName"));
				String mediaType = SmContent.text(attachment.get("mediaType"));
				if (mediaType.startsWith("image/") && images.size() < MAX_IMAGES) {
					images.add(this.attachmentService.mediaOf(this.attachmentService.fileOf(projectId, requestId, attachment), mediaType));
					file.put("content", "이 메시지에 함께 보낸 " + images.size() + "번째 이미지");
				} else {
					String content = SmContent.text(attachment.get("contentText"));
					file.put("content", StringUtil.isEmpty(content) ? "(내용을 읽지 못했습니다)" : SmContent.cut(content, PROMPT_ATTACHMENT_CHARS));
				}
				files.add(file);
				names.append("\n📎 ").append(attachment.get("fileName"));
			}

			Map<String, Object> input = new LinkedHashMap<String, Object>();
			input.put("project_id", projectId);
			input.put("project_name", SmContent.text(request.get("projectName")));
			input.put("request_title", SmContent.text(request.get("title")));
			input.put("draft", this.requestService.contentOf(request));
			input.put("current_item", StringUtil.isEmpty(itemId) ? "" : itemId);
			input.put("history", this.recentHistory(requestId));
			input.put("questions", this.openQuestions(requestId));
			input.put("message", StringUtil.isEmpty(message) ? "(파일만 올렸습니다)" : message);
			input.put("attachments", files);
			input.put("previous_attachments", this.earlierAttachments(requestId, attachmentIds));
			input.put("documents", this.relatedDocuments(projectId, message));
			List<Map<String, Object>> screens = this.currentScreens(projectId, request, itemId, message);
			input.put("current_screens", screens);

			Map<?, ?> answer = (Map<?, ?>) this.agentExecutor.callWithMedia(this.agent(this.settings.interviewAgent()), ApiKeyAuthFilter.CONSOLE_CALLER, input, images);

			// 답을 만드는 사이에 요청을 지웠거나 넘겼으면 아무것도 남기지 않는다
			this.requestService.requireEditable(requestId, user);
			this.requestService.addMessage(requestId, "user", user.userId(), itemId, (message + names).strip(), null);
			// 바뀐 화면 모습은 반영하기 전의 내용과 견줘 새로 그린 것만 말풍선에 보인다
			String reply = SmContent.withDrawing(SmContent.spoken(SmContent.text(answer.get("reply")).trim()),
				this.requestService.contentOf(this.requestService.requireEditable(requestId, user)), answer.get("changes"));
			List<String> changed = this.applyChanges(requestId, user, answer.get("changes"), answer.get("basis"), screens);
			this.saveDescriptions(requestId, attachmentIds, answer.get("attachments"));

			List<Object> choices = new ArrayList<Object>();
			String questionItem = itemId;
			if (answer.get("question") instanceof Map<?, ?> question && !StringUtil.isEmpty(SmContent.text(question.get("text")))) {
				String asked = SmContent.spoken(SmContent.text(question.get("text")).trim());
				if (!reply.contains(asked)) {
					reply = (reply + "\n\n" + asked).strip();
				}
				if (question.get("choices") instanceof List<?> list) {
					choices.addAll(list);
				}
				questionItem = SmContent.text(question.get("itemId"));
			}
			this.requestService.addMessage(requestId, "assistant", null, SmContent.cut(questionItem, 10), reply, choices);
			this.requestService.writeDocument(requestId);

			Map<String, Object> result = new LinkedHashMap<String, Object>();
			result.put("changed", changed);
			result.put("newItem", answer.get("newItem") instanceof Map<?, ?> item ? item.get("title") : null);
			return result;
		} finally {
			this.busy.remove(requestId);
		}
	}

	/**
	 * <pre>
	 * 앞에서 올린 파일의 읽은 내용입니다. 문서는 뽑아 둔 글, 이미지는 올렸을 때 AI가 읽어 둔 설명이라 이미지를 다시 보내지 않습니다.
	 * 이 값이 없으면 Agent는 다음 말부터 파일을 알 수 없습니다. 최근 파일부터 정해진 글자 수까지만 담고, 같은 내용은 한 번만 넣습니다.
	 * </pre>
	 */
	private List<Map<String, Object>> earlierAttachments(String requestId, List<Long> sentIds) {
		List<Map<String, Object>> all = this.attachmentService.list(requestId);
		List<Map<String, Object>> files = new ArrayList<Map<String, Object>>();
		Set<String> seen = new HashSet<String>();
		int left = PROMPT_EARLIER_CHARS;
		for (int i = all.size() - 1; i >= 0; i--) {
			Map<String, Object> attachment = all.get(i);
			long id = ((Number) attachment.get("attachmentId")).longValue();
			String content = SmContent.text(attachment.get("contentText"));
			if (sentIds.contains(Long.valueOf(id)) || (!StringUtil.isEmpty(content) && !seen.add(content))) {
				continue;
			}
			Map<String, Object> file = new LinkedHashMap<String, Object>();
			file.put("id", String.valueOf(id));
			file.put("name", attachment.get("fileName"));
			if (StringUtil.isEmpty(content)) {
				file.put("content", "(읽어 둔 내용이 없습니다)");
			} else if (left <= 0) {
				file.put("content", "(앞의 파일이 많아 내용을 생략했습니다)");
			} else {
				String part = SmContent.cut(content, Math.min(PROMPT_ATTACHMENT_CHARS, left));
				left -= part.length();
				file.put("content", part);
			}
			files.add(file);
		}
		return files;
	}

	/** 앞에서 그림의 바탕으로 삼은 화면과, 이번 말과 가까운 지금 화면의 소스. 대상 화면을 들었으면 함께 찾습니다. */
	private List<Map<String, Object>> currentScreens(String projectId, Map<String, Object> request, String itemId, String message) {
		Map<String, Object> item = SmContent.find(this.requestService.contentOf(request), itemId);
		Map<String, Object> target = item == null ? null : SmContent.field(item, "target");
		String query = message.length() < MIN_SEARCH_CHARS ? "" : ((target == null ? "" : SmContent.text(target.get("text")) + "\n") + message).strip();
		return this.screenSources.find(projectId, item == null ? List.of() : SmContent.screens(item), query);
	}

	/**
	 * <pre>
	 * 이번 말과 가까운 업무 문서 조각(묶음 이름 = 프로젝트ID)을 한 번 찾습니다.
	 * Agent가 직접 검색하게 하면 대화 한 번에 검색을 수십 번 되풀이할 수 있어 서버가 정해진 만큼만 찾아 넘깁니다.
	 * 문서가 없거나 검색 서버에 닿지 못하면 빈 글입니다.
	 * </pre>
	 */
	private String relatedDocuments(String projectId, String message) {
		if (message.length() < MIN_SEARCH_CHARS) {
			return "";
		}
		try {
			String found = this.knowledgeDocTool.knowledgeSearchDocs(SmContent.cut(message, 500), projectId, null, Integer.valueOf(SEARCH_COUNT));
			return found != null && found.contains("documentId=") ? SmContent.cut(found, PROMPT_ATTACHMENT_CHARS) : "";
		} catch (RuntimeException e) {
			this.info("업무 문서를 찾지 못했습니다: " + e.getMessage());
			return "";
		}
	}

	/** 보내기 전에 요청서의 모호한 곳, 어긋난 곳, 빠진 곳을 AI가 짚습니다. 판정이 아니라 참고용입니다. */
	public Object check(String requestId, SmUser user) {
		Map<String, Object> request = this.requestService.require(requestId, user);
		Map<String, Object> input = new LinkedHashMap<String, Object>();
		input.put("document", this.requestService.document(request));
		input.put("answered", this.answeredFindings(requestId));
		Map<?, ?> answer = (Map<?, ?>) this.agentExecutor.callWithMedia(this.agent(this.settings.reviewAgent()), ApiKeyAuthFilter.CONSOLE_CALLER, input, null);
		return answer.get("findings");
	}

	/**
	 * <pre>
	 * 앞선 점검에서 짚은 곳과 작성자가 한 답입니다. 점검 Agent는 대화를 보지 못해, 이 값이 없으면 답을 받은 것을 다시 짚습니다.
	 * 최근 것부터 정해진 개수까지만 담습니다.
	 * </pre>
	 */
	private String answeredFindings(String requestId) {
		List<Map<String, Object>> messages = this.store.list("selectMessageList", SmStore.params("requestId", requestId));
		StringBuilder answered = new StringBuilder();
		int count = 0;
		for (int i = messages.size() - 1; i >= 0 && count < HISTORY_FINDINGS; i--) {
			String body = SmContent.text(messages.get(i).get("body"));
			if ("user".equals(messages.get(i).get("role")) && body.startsWith(FINDING_PREFIX)) {
				answered.insert(0, SmContent.cut(body.substring(FINDING_PREFIX.length()), 600) + "\n\n");
				count++;
			}
		}
		return answered.toString().strip();
	}

	/** 전산 담당자의 질문을 현업이 읽기 쉬운 말로 바꿔 제안합니다. 보낼지는 담당자가 정합니다. */
	public Object polish(String requestId, SmUser user, String itemId, String question) {
		Map<String, Object> request = this.requestService.requireOps(requestId, user);
		if (StringUtil.isEmpty(question)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "바꿀 질문을 입력해 주십시오.");
		}
		Map<String, Object> input = new LinkedHashMap<String, Object>();
		input.put("document", this.requestService.document(request));
		input.put("item_id", StringUtil.isEmpty(itemId) ? "" : itemId);
		input.put("question", SmContent.cut(question, 4000));
		return this.agentExecutor.callWithMedia(this.agent(this.settings.questionAgent()), ApiKeyAuthFilter.CONSOLE_CALLER, input, null);
	}

	private AgentDefinition agent(String agentId) {
		return this.agentRegistry.resolve(agentId, ApiKeyAuthFilter.CONSOLE_CALLER);
	}

	/** 답을 만드는 사이에 작성자가 직접 고쳤을 수 있어, 최신 내용을 다시 읽어 변경분만 얹습니다. */
	private List<String> applyChanges(String requestId, SmUser user, Object changes, Object basis, List<Map<String, Object>> screens) {
		for (int attempt = 0; attempt < 3; attempt++) {
			Map<String, Object> latest = this.requestService.requireEditable(requestId, user);
			Map<String, Object> content = this.requestService.contentOf(latest);
			List<String> changed = SmContent.apply(content, changes);
			SmContent.rememberScreens(content, changed, basis, screens);
			if (changed.isEmpty()) {
				return changed;
			}
			String title = SmContent.text(latest.get("title"));
			String firstName = SmContent.text(SmContent.items(content).get(0).get("name"));
			if ("새 요청".equals(title) && !StringUtil.isEmpty(firstName)) {
				title = firstName;
			}
			if (this.requestService.saveContent(requestId, title, content, ((Number) latest.get("revision")).intValue())) {
				this.requestService.backToReview(latest, user);
				return changed;
			}
		}
		throw new ResponseStatusException(HttpStatus.CONFLICT, "저장이 겹쳤습니다. 다시 말씀해 주십시오.");
	}

	private void saveDescriptions(String requestId, List<Long> sentIds, Object descriptions) {
		if (!(descriptions instanceof List<?> list)) {
			return;
		}
		for (Map<String, Object> attachment : this.attachmentService.list(requestId)) {
			long id = ((Number) attachment.get("attachmentId")).longValue();
			// 문서는 뽑아 둔 글자를 그대로 두고, 이미지만 AI가 읽은 설명을 적습니다.
			if (!sentIds.contains(Long.valueOf(id)) || !SmContent.text(attachment.get("mediaType")).startsWith("image/")) {
				continue;
			}
			for (Object one : list) {
				if (one instanceof Map<?, ?> found && String.valueOf(id).equals(SmContent.text(found.get("id")))) {
					this.store.write("updateAttachmentText", SmStore.params("requestId", requestId, "attachmentId", Long.valueOf(id),
						"contentText", SmContent.cut(SmContent.text(found.get("description")), 8000)));
				}
			}
		}
	}

	private String recentHistory(String requestId) {
		List<Map<String, Object>> messages = this.store.list("selectMessageList", SmStore.params("requestId", requestId));
		StringBuilder history = new StringBuilder();
		for (int i = Math.max(0, messages.size() - HISTORY_MESSAGES); i < messages.size(); i++) {
			Map<String, Object> message = messages.get(i);
			history.append("user".equals(message.get("role")) ? "작성자: " : "도우미: ").append(SmContent.cut(SmContent.text(message.get("body")), 1500)).append("\n");
		}
		return history.toString();
	}

	private String openQuestions(String requestId) {
		StringBuilder questions = new StringBuilder();
		for (Map<String, Object> one : this.store.list("selectFeedbackList", SmStore.params("requestId", requestId))) {
			if (one.get("answer") == null) {
				questions.append(SmContent.text(one.get("itemId"))).append(" ").append(one.get("question")).append("\n");
			}
		}
		return questions.toString();
	}

}
