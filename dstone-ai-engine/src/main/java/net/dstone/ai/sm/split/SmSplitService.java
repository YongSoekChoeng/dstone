package net.dstone.ai.sm.split;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import net.dstone.ai.common.definition.agent.AgentDefinition;
import net.dstone.ai.common.registry.AgentRegistry;
import net.dstone.ai.common.security.ApiKeyAuthFilter;
import net.dstone.ai.runtime.agent.AgentExecutor;
import net.dstone.ai.sm.common.SmSettings;
import net.dstone.ai.sm.request.SmAttachmentService;
import net.dstone.ai.sm.request.SmContent;
import net.dstone.ai.sm.request.SmRequestService;
import net.dstone.ai.sm.request.SmStatus;
import net.dstone.ai.sm.security.SmUser;
import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * 넓은 업무 요청을 단계로 나눈 초안을 만듭니다(현업요청 검토의 [작업 나누기]).
 * Agent의 답을 기계로 한 번 검사해 함께 돌려줍니다. 아무것도 저장하지 않습니다.
 * </pre>
 */
@Service
public class SmSplitService extends BaseObject {

	/** 단계 하나에 넣는 기능 수의 상한. Agent 지시와 같아야 합니다 */
	static final int MAX_STAGE_FEATURES = 8;
	private static final String ALREADY = "이미 있";

	/** 초안을 만드는 중인 요청 */
	private final Set<String> busy = ConcurrentHashMap.newKeySet();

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
		Map<String, Object> request = this.requestService.requireOps(requestId, user);
		if (!List.of(SmStatus.REVIEW, SmStatus.FEEDBACK, SmStatus.CONFIRM_WAIT, SmStatus.CONFIRMED).contains(request.get("status"))) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "지금 상태에서는 할 수 없습니다. 화면을 새로 읽어 주십시오.");
		}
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
			result.put("problems", problems(answer));
			return result;
		} finally {
			this.busy.remove(requestId);
		}
	}

	/**
	 * <pre>
	 * 초안에서 기계로 알 수 있는 문제를 사람이 읽을 글로 돌려줍니다.
	 * 배정(빠짐, 겹침, 없는 id), 단계 크기, 순서, 현업 확인 없이 뺀 기능을 봅니다.
	 * 처음부터 기능 목록에 없는 것은 알 수 없습니다.
	 * </pre>
	 */
	static List<String> problems(Map<?, ?> draft) {
		List<String> problems = new ArrayList<String>();
		Map<String, String> names = new LinkedHashMap<String, String>();
		for (Map<?, ?> feature : maps(draft.get("features"))) {
			String id = String.valueOf(feature.get("id"));
			if (names.put(id, String.valueOf(feature.get("name"))) != null) {
				problems.add("기능 id가 겹칩니다: " + id);
			}
		}
		Set<String> assigned = new HashSet<String>();
		Set<String> twice = new LinkedHashSet<String>();
		Set<String> unknown = new LinkedHashSet<String>();
		for (Map<?, ?> stage : maps(draft.get("stages"))) {
			int step = number(stage.get("step"));
			Object ids = stage.get("featureIds");
			int count = 0;
			if (ids instanceof List<?> list) {
				count = list.size();
				for (Object id : list) {
					assign(String.valueOf(id), names, assigned, twice, unknown);
				}
			}
			if (count > MAX_STAGE_FEATURES) {
				problems.add(step + "단계의 기능이 " + count + "개입니다(상한 " + MAX_STAGE_FEATURES + "개). 나누는 것이 좋습니다.");
			}
			if (stage.get("after") instanceof List<?> after) {
				for (Object earlier : after) {
					if (number(earlier) >= step) {
						problems.add(step + "단계가 뒤나 자기 자신인 " + number(earlier) + "단계를 먼저 끝나야 한다고 적었습니다.");
					}
				}
			}
		}
		for (Map<?, ?> excluded : maps(draft.get("excluded"))) {
			String id = String.valueOf(excluded.get("featureId"));
			assign(id, names, assigned, twice, unknown);
			if (!String.valueOf(excluded.get("reason")).contains(ALREADY) && names.containsKey(id)) {
				problems.add("현업 확인이 필요한 제외: " + names.get(id) + " — " + excluded.get("reason"));
			}
		}
		for (Map.Entry<String, String> feature : names.entrySet()) {
			if (!assigned.contains(feature.getKey())) {
				problems.add("어느 단계에도 없는 기능: " + feature.getValue());
			}
		}
		for (String id : twice) {
			problems.add("두 곳에 들어간 기능: " + names.get(id));
		}
		if (!unknown.isEmpty()) {
			problems.add("기능 목록에 없는 id가 단계에 있습니다: " + String.join(", ", unknown));
		}
		return problems;
	}

	private static void assign(String id, Map<String, String> names, Set<String> assigned, Set<String> twice, Set<String> unknown) {
		if (!names.containsKey(id)) {
			unknown.add(id);
		} else if (!assigned.add(id)) {
			twice.add(id);
		}
	}

	private static List<Map<?, ?>> maps(Object value) {
		List<Map<?, ?>> maps = new ArrayList<Map<?, ?>>();
		if (value instanceof List<?> list) {
			for (Object one : list) {
				if (one instanceof Map<?, ?> map) {
					maps.add(map);
				}
			}
		}
		return maps;
	}

	private static int number(Object value) {
		return value instanceof Number number ? number.intValue() : 0;
	}

}
