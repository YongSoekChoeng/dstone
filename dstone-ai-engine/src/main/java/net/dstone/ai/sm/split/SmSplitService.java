package net.dstone.ai.sm.split;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.common.definition.agent.AgentDefinition;
import net.dstone.ai.common.registry.AgentRegistry;
import net.dstone.ai.common.security.ApiKeyAuthFilter;
import net.dstone.ai.runtime.agent.AgentExecutor;
import net.dstone.ai.sm.common.SmSettings;
import net.dstone.ai.sm.common.SmStore;
import net.dstone.ai.sm.request.SmAttachmentService;
import net.dstone.ai.sm.request.SmContent;
import net.dstone.ai.sm.request.SmRequestService;
import net.dstone.ai.sm.request.SmStatus;
import net.dstone.ai.sm.security.SmUser;
import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * 넓은 업무 요청을 단계로 나눕니다(현업요청 검토의 [작업 나누기]).
 * Agent가 만든 초안은 저장하지 않고, 담당자가 고친 단계표를 저장합니다(AI_SM_PLAN). 둘 다 SmPlan의 검사 결과를 함께 돌려줍니다.
 * </pre>
 */
@Service
public class SmSplitService extends BaseObject {

	private final ObjectMapper objectMapper = new ObjectMapper();

	/** 초안을 만드는 중인 요청 */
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

	/**
	 * @param current 대상 앱에 지금 있는 것(담당자가 적은 글). 비어도 됩니다
	 * @return {draft: Agent의 답, problems: 기계 검사에서 걸린 것}
	 */
	public Map<String, Object> draft(String requestId, SmUser user, String current) {
		Map<String, Object> request = this.requireSplittable(requestId, user);
		if (!this.busy.add(requestId)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "이 요청의 초안을 만드는 중입니다. 잠시만 기다려 주십시오.");
		}
		try {
			List<Map<String, Object>> attachments = new ArrayList<Map<String, Object>>();
			for (Map<String, Object> attachment : this.attachmentService.list(requestId)) {
				String content = SmContent.text(attachment.get("contentText"));
				if (!content.isEmpty()) {
					Map<String, Object> one = new LinkedHashMap<String, Object>();
					one.put("name", SmContent.text(attachment.get("fileName")));
					one.put("content", content);
					attachments.add(one);
				}
			}
			Map<String, Object> input = new LinkedHashMap<String, Object>();
			input.put("request", this.requestService.document(request));
			input.put("attachments", attachments);
			input.put("current", SmContent.cut(current == null ? "" : current, 4000));
			AgentDefinition agent = this.agentRegistry.resolve(this.settings.splitAgent(), ApiKeyAuthFilter.CONSOLE_CALLER);
			Map<?, ?> answer = (Map<?, ?>) this.agentExecutor.callWithMedia(agent, ApiKeyAuthFilter.CONSOLE_CALLER, input, null);
			Map<String, Object> result = new LinkedHashMap<String, Object>();
			result.put("draft", answer);
			result.put("problems", SmPlan.problems(answer));
			return result;
		} finally {
			this.busy.remove(requestId);
		}
	}

	/** 저장한 단계표. 없으면 plan이 null이고 revision이 0입니다. */
	public Map<String, Object> load(String requestId, SmUser user) {
		this.requestService.requireOps(requestId, user);
		Map<String, Object> row = this.store.one("selectPlan", SmStore.params("requestId", requestId));
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		if (row == null) {
			result.put("plan", null);
			result.put("revision", Integer.valueOf(0));
			result.put("problems", new ArrayList<String>());
			return result;
		}
		Map<String, Object> plan = this.parse(SmContent.text(row.remove("planJson")));
		result.put("plan", plan);
		result.putAll(row);
		result.put("problems", SmPlan.problems(plan));
		return result;
	}

	/**
	 * <pre>
	 * 단계표를 저장합니다. 문제가 남아 있어도 저장하고, 문제는 함께 돌려줍니다.
	 * </pre>
	 *
	 * @param revision 화면이 읽은 판. 처음 저장이면 0. 그 사이 다른 저장이 있었으면 409
	 */
	public Map<String, Object> save(String requestId, SmUser user, Map<?, ?> input, int revision) {
		this.requireSplittable(requestId, user);
		Map<String, Object> row = this.store.one("selectPlan", SmStore.params("requestId", requestId));
		Map<String, Object> previous = row == null ? new LinkedHashMap<String, Object>() : this.parse(SmContent.text(row.get("planJson")));
		String json;
		try {
			json = this.objectMapper.writeValueAsString(SmPlan.normalize(input, previous, user.userId(), OffsetDateTime.now().toString()));
		} catch (IllegalArgumentException e) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("단계표를 JSON으로 만들지 못했습니다: " + requestId, e);
		}
		Map<String, Object> param = SmStore.params("requestId", requestId, "planJson", json, "userId", user.userId(), "revision", Integer.valueOf(revision));
		if (this.store.write(revision == 0 ? "insertPlan" : "updatePlan", param) != 1) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "다른 곳에서 먼저 저장했습니다. 창을 닫고 다시 열어 주십시오.");
		}
		return this.load(requestId, user);
	}

	/** 나눌 수 있는 상태의 요청을 그 전산 담당자가 다룰 때만 돌려줍니다. */
	private Map<String, Object> requireSplittable(String requestId, SmUser user) {
		Map<String, Object> request = this.requestService.requireOps(requestId, user);
		SmRequestService.requireUnlocked(request, user);
		if (!List.of(SmStatus.REVIEW, SmStatus.FEEDBACK, SmStatus.CONFIRM_WAIT, SmStatus.CONFIRMED).contains(request.get("status"))) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "지금 상태에서는 할 수 없습니다. 화면을 새로 읽어 주십시오.");
		}
		return request;
	}

	private Map<String, Object> parse(String json) {
		try {
			return this.objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {
			});
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("저장한 단계표를 읽지 못했습니다.", e);
		}
	}

}
