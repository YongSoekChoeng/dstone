package net.dstone.ai.tools.build;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;
import net.dstone.ai.common.consts.Constants;
import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.tools.build.testserver.TestServerRegistry;
import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * forEach로 도는 step에서, 이번 항목에 참고할 앞의 조작을 모읍니다. 두 가지입니다.
 * 1) sameItem: 지난 회차 기록(파일)에 같은 step의 같은 항목이 있고 항목 내용이 글자까지 같은가. 같으면 replayChecks로 그대로 다시 할 수 있습니다.
 * 2) similar: 이번 회차에서 앞서 끝낸 항목 가운데 sameField 값이 같은 것의 조작. 값만 바꿔 다시 쓸 수 있습니다(쓰기는 뺍니다).
 * 무엇이 '같은 항목'인지는 부르는 쪽이 칸 이름으로 정합니다. 읽기만 합니다.
 * </pre>
 */
@AiTool
public class RecordedStepsTool extends BaseObject {

	private static final ObjectMapper JSON = new ObjectMapper();
	private static final int DEFAULT_MAX_CHARS = 6000;
	private static final int DEFAULT_MAX_SIMILAR = 2;

	@Autowired
	private TestServerService service;

	@Autowired
	private Environment environment;

	@Tool(description = "이번 항목에 참고할 앞의 조작을 모은다. sameItem은 지난 회차에 같은 내용으로 해 본 항목(found, identical), "
		+ "similar는 이번 회차에 앞서 끝낸 비슷한 항목의 조작이다.")
	@ReplaySafe(read = { "filePath" })
	public Map<String, Object> recordedSteps(
			@ToolParam(description = "프로젝트ID") String projectId,
			@ToolParam(required = false, description = "테스트 서버를 띄운 리비전") String revision,
			@ToolParam(required = false, description = "forEach step id") String stepId,
			@ToolParam(required = false, description = "forEach로 도는 항목 목록") Object items,
			@ToolParam(required = false, description = "항목 id가 든 칸 이름(비우면 id)") String idField,
			@ToolParam(description = "이번 항목 id") String current,
			@ToolParam(description = "비슷한 항목으로 볼 때 같아야 하는 칸 이름") String sameField,
			@ToolParam(description = "같은 항목으로 볼 때 글자까지 같아야 하는 칸 이름 목록") List<String> compareFields,
			@ToolParam(required = false, description = "항목 순서대로의 앞 결과 목록") Object results,
			@ToolParam(required = false, description = "결과에서 끝냈는지를 뜻하는 칸 이름") String doneField,
			@ToolParam(required = false, description = "지난 회차 기록 파일") String filePath,
			@ToolParam(required = false, description = "비슷한 항목을 몇 개까지(기본 2)") Integer maxSimilar,
			ToolContext toolContext) {
		Map<String, Object> same = new LinkedHashMap<String, Object>();
		same.put("found", Boolean.FALSE);
		same.put("identical", Boolean.FALSE);
		List<Map<String, Object>> similar = new ArrayList<Map<String, Object>>();
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("sameItem", same);
		result.put("similar", similar);
		if (stepId == null || stepId.isBlank() || current == null || !(items instanceof List<?> list) || list.isEmpty()) {
			result.put("message", "참고할 것이 없습니다.");
			return result;
		}
		String step = stepId.trim();
		String id = idField == null || idField.isBlank() ? "id" : idField.trim();
		int index = -1;
		for (int i = 0; i < list.size(); i++) {
			if (list.get(i) instanceof Map<?, ?> map && current.trim().equals(text(map.get(id)))) {
				index = i;
				break;
			}
		}
		if (index < 0) {
			result.put("message", "항목 목록에서 " + current + "을 찾지 못했습니다.");
			return result;
		}
		Map<?, ?> item = (Map<?, ?>) list.get(index);
		if (filePath != null && !filePath.isBlank()) {
			this.sameItem(same, filePath, step, current.trim(), item, compareFields);
		}
		List<Map<String, Object>> records = this.service.records(TestServerService.keyOf(StepRef.from(toolContext), projectId), revision);
		List<?> done = results instanceof List<?> l ? l : Collections.emptyList();
		int limit = maxSimilar == null || maxSimilar.intValue() < 0 ? DEFAULT_MAX_SIMILAR : maxSimilar.intValue();
		int budget = this.maxChars();
		// 가까운 항목부터 거꾸로 봅니다.
		for (int i = index - 1; i >= 0 && similar.size() < limit && sameField != null; i--) {
			if (!(list.get(i) instanceof Map<?, ?> other) || !text(item.get(sameField)).equals(text(other.get(sameField)))) {
				continue;
			}
			if (doneField != null && i < done.size() && done.get(i) instanceof Map<?, ?> answer && Boolean.FALSE.equals(answer.get(doneField))) {
				continue;
			}
			List<Map<String, Object>> steps = stepsOf(records, step, text(other.get(id)));
			if (steps.isEmpty()) {
				continue;
			}
			Map<String, Object> one = new LinkedHashMap<String, Object>();
			one.put("id", text(other.get(id)));
			Map<String, Object> fields = new LinkedHashMap<String, Object>();
			for (String field : compareFields == null ? Collections.<String>emptyList() : compareFields) {
				fields.put(field, text(other.get(field)));
			}
			one.put("fields", fields);
			one.put("steps", steps);
			int length = length(one);
			if (length > budget) {
				continue;
			}
			budget -= length;
			similar.add(one);
		}
		result.put("message", Boolean.TRUE.equals(same.get("identical")) ? "지난 회차에 같은 내용의 항목을 해 본 기록이 있습니다."
			: similar.isEmpty() ? "참고할 조작이 없습니다." : "앞선 비슷한 항목의 조작이 있습니다. 이번 항목의 값으로 바꿔 씁니다.");
		return result;
	}

	/** 기록 파일에 같은 step·항목의 내용 줄과 조작이 있으면 found, 내용 칸이 모두 같으면 identical입니다. */
	private void sameItem(Map<String, Object> same, String filePath, String step, String current, Map<?, ?> item, List<String> compareFields) {
		String[] problem = new String[1];
		Map<?, ?> saved = null;
		int operations = 0;
		for (Object one : TestServerWritesTool.readRecord(filePath, problem)) {
			if (!(one instanceof Map<?, ?> map) || !step.equals(text(map.get("step"))) || !current.equals(text(map.get("item")))) {
				continue;
			}
			if (TestServerWritesTool.KIND_ITEM.equals(map.get("kind"))) {
				saved = map.get("fields") instanceof Map<?, ?> fields ? fields : null;
			} else if (!TestServerRegistry.KIND_DIALOG.equals(map.get("kind"))) {
				operations++;
			}
		}
		if (saved == null || operations == 0 || compareFields == null || compareFields.isEmpty()) {
			return;
		}
		same.put("found", Boolean.TRUE);
		boolean identical = true;
		for (String field : compareFields) {
			identical &= text(saved.get(field)).equals(text(item.get(field)));
		}
		same.put("identical", Boolean.valueOf(identical));
		same.put("stepCount", Integer.valueOf(operations));
	}

	/** 이번 회차 기록에서 그 항목의 조작(쓰기 제외)을 순서대로 뽑습니다. */
	private static List<Map<String, Object>> stepsOf(List<Map<String, Object>> records, String step, String item) {
		List<Map<String, Object>> steps = new ArrayList<Map<String, Object>>();
		for (Map<String, Object> record : records) {
			if (!step.equals(text(record.get("step"))) || !item.equals(text(record.get("item")))) {
				continue;
			}
			Object kind = record.get("kind");
			String key = TestServerRegistry.KIND_BROWSER.equals(kind) ? "code" : TestServerRegistry.KIND_READ.equals(kind) ? "sql"
				: TestServerRegistry.KIND_DIALOG.equals(kind) ? "accept" : null;
			if (key == null) {
				continue;
			}
			Map<String, Object> one = new LinkedHashMap<String, Object>();
			one.put("kind", kind);
			one.put(key, record.get(key));
			if (record.get("promptText") != null) {
				one.put("promptText", record.get("promptText"));
			}
			steps.add(one);
		}
		return steps;
	}

	private static String text(Object value) {
		return value == null ? "" : String.valueOf(value).trim();
	}

	private static int length(Map<String, Object> value) {
		try {
			return JSON.writeValueAsString(value).length();
		} catch (JsonProcessingException e) {
			return Integer.MAX_VALUE;
		}
	}

	private int maxChars() {
		Integer value = this.environment == null ? null : this.environment.getProperty(Constants.Tool.TestServer.PREFIX + ".recipe-max-chars", Integer.class);
		return value == null || value.intValue() < 1 ? DEFAULT_MAX_CHARS : value.intValue();
	}
}
