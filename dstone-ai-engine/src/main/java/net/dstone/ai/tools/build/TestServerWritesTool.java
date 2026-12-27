package net.dstone.ai.tools.build;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;
import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.tools.file.FileTool;
import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * 이 실행의 테스트 서버 DB에 지금 남아 있는 재료(dbWrite가 성공한 문장)를 읽는 Tool입니다(TOOL step 전용).
 *
 * 판정이 근거로 삼은 값이 시험 데이터를 만들 때 손으로 적은 값인지 따져 보려고 판정을 다시 보는 step에 넘길 때 씁니다.
 * 쌓기와 비우기는 TestServerRegistry가 합니다. dbWrite가 성공할 때마다 쌓고, 드라이버 되돌리기가 성공하거나 서버를 내리면 비웁니다.
 * 읽기만 하며 서버가 없거나 리비전이 다르거나 쓴 것이 없으면 빈 목록을 돌려줍니다(실패가 아닙니다).
 * 결과: [{alias, sql, rows(바뀐 행 수), at(시각)}] 쓴 순서대로. 그 문장을 부른 step id가 있으면 step, forEach 항목에 id가 있으면 item도 들어 있습니다.
 *
 * 지난 회차에 만든 재료를 파일로 남겨 다음 회차가 다시 쓰게 하는 두 동작도 있습니다.
 *   testServerWritesWithRecord  지난 기록 파일(prepared)과 지금 적용된 재료(applied, 쓰기만)를 한 번에 돌려준다
 *   saveTestServerWrites        이번 회차 기록 가운데 지정한 step에서 나온 것만 지난 기록과 합쳐 파일로 저장한다
 * 파일(과 prepared)에는 재료 SQL(kind write)뿐 아니라 그 회차에 성공한 조회(read), 브라우저 조작(browser), 대화 상자 응답(dialog)도 차례대로 들어 있습니다.
 * 같은 step의 같은 항목(step, item)의 기록은 한 벌로 바뀝니다. 이 기록을 다시 실행하는 것은 ReplayChecksTool(replayChecks)입니다.
 * 파일 경로, 고를 step id, 프로젝트·리비전은 모두 인자입니다. 어느 Workflow가 쓰는지는 이 Tool이 모릅니다.
 * </pre>
 */
@AiTool(stepOnly = true)
public class TestServerWritesTool extends BaseObject {

	private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

	/** 기록이 아니라 "그 항목이 무엇이었는지"를 남긴 줄의 kind. 다음 회차에 같은 항목인지 글자로 가리는 데 씁니다. */
	static final String KIND_ITEM = "item";

	@Autowired
	private TestServerService service;

	@Autowired
	private FileTool fileTool;

	@ReplaySafe
	@Tool(description = "이 실행의 테스트 서버 DB에 지금 남아 있는 재료 문장(dbWrite가 성공한 것) 목록을 돌려준다: [{alias, sql, rows, at}] 쓴 순서대로. "
		+ "테스트 서버가 없거나 쓴 것이 없거나 되돌린 뒤면 빈 목록이다. 읽기만 한다.")
	public List<Map<String, Object>> testServerWrites(
			@ToolParam(description = "프로젝트ID") String projectId,
			@ToolParam(required = false, description = "테스트 서버를 띄운 리비전. 주면 그 리비전의 서버만 본다") String revision,
			ToolContext toolContext) {
		StepRef stepRef = StepRef.from(toolContext);
		return this.service.writes(TestServerService.keyOf(stepRef, projectId), revision);
	}

	/**
	 * <pre>
	 * 지난 회차의 재료 기록 파일과 지금 테스트 서버에 적용된 재료를 한 번에 돌려줍니다.
	 * 파일이 없으면(처음 도는 회차) 정상으로 보고 prepared는 빈 목록입니다. 파일이 깨졌거나 목록이 아니면 prepared는 빈 목록이고
	 * recordProblem에 이유를 적습니다(숨기지 않습니다). 서버가 없거나 쓴 것이 없으면 applied도 빈 목록입니다.
	 * 결과: {prepared: [...], applied: [...], recordProblem: 이유 또는 빈 글}
	 * </pre>
	 */
	@ReplaySafe(read = { "filePath" })
	@Tool(description = "지난 회차 재료 기록 파일(filePath, JSON 목록)을 읽어 prepared로, 지금 테스트 서버 DB에 적용된 재료를 applied로 한 번에 돌려준다: {prepared, applied, recordProblem}. "
		+ "파일이 없으면 prepared는 빈 목록(정상)이고, 깨졌으면 빈 목록에 recordProblem에 이유를 적는다. 읽기만 한다.")
	public Map<String, Object> testServerWritesWithRecord(
			@ToolParam(description = "지난 회차 기록 파일의 절대경로") String filePath,
			@ToolParam(description = "프로젝트ID") String projectId,
			@ToolParam(required = false, description = "테스트 서버를 띄운 리비전. 주면 그 리비전의 서버만 본다") String revision,
			@ToolParam(required = false, description = "prepared에 담을 기록을 남긴 step id 목록. 생략하면 전부") List<String> stepIds,
			ToolContext toolContext) {
		String[] problem = new String[] { "" };
		List<Object> prepared = readRecord(filePath, problem);
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		List<Object> operations = new ArrayList<Object>();
		for (Object one : prepared) {
			if (one instanceof Map<?, ?> map && (KIND_ITEM.equals(map.get("kind"))
				|| (stepIds != null && !stepIds.isEmpty() && map.get("step") != null && !stepIds.contains(String.valueOf(map.get("step")))))) {
				continue;
			}
			operations.add(one);
		}
		result.put("prepared", operations);
		result.put("applied", this.service.writes(TestServerService.keyOf(StepRef.from(toolContext), projectId), revision));
		result.put("recordProblem", problem[0]);
		return result;
	}

	/**
	 * <pre>
	 * 이번 회차의 기록(쓰기, 조회, 브라우저 조작, 대화 상자) 가운데 stepIds에 든 step에서 나온 것만 골라, 파일에 있던 지난 기록과 합쳐 파일로 저장합니다.
	 * 지난 기록 가운데 이번에 다시 만든 항목(item 값이 같은 것)은 빠지고 이번 것으로 바뀌며, 다시 만들지 않은 항목은 그대로 남습니다.
	 * 파일이 없으면 이번 것만 저장합니다. 파일이 깨졌으면 지난 기록 없이 이번 것으로 덮어쓰고 그 사실을 답에 적습니다.
	 * 테스트 서버가 되돌아가면 재료 기록이 사라지므로 그 전에 불러야 합니다.
	 * historyDir를 주면 이번 회차 기록 전부(모든 step, 합치기 전)를 그 폴더에 저장 시각 이름의 파일로 따로 남깁니다.
	 * 위 파일은 항목마다 마지막 회차 것만 남으므로, 회차끼리 견줄 때 씁니다. 따로 남기지 못해도 본 저장은 그대로 하고 답에 적습니다.
	 * 저장하지 못하면 "실패: ..."로 답합니다.
	 * </pre>
	 */
	@ReplaySafe(write = { "filePath", "historyDir" })
	@Tool(description = "이번 회차 테스트 서버 재료 가운데 stepIds에 든 step에서 나온 것만 골라, filePath의 지난 기록 가운데 이번에 다시 만들지 않은 항목(step과 item 기준)과 합쳐 JSON 목록 파일로 저장한다. "
		+ "items를 주면 itemsStep이 돈 항목마다 그 내용(itemFields)도 함께 남긴다. historyDir를 주면 이번 회차 기록 전부를 그 폴더에 시각 이름 파일로 따로 남긴다. "
		+ "저장 결과 안내 문구를 돌려주고, 못 하면 '실패: ...'이다.")
	public String saveTestServerWrites(
			@ToolParam(description = "저장할 기록 파일의 절대경로") String filePath,
			@ToolParam(description = "프로젝트ID") String projectId,
			@ToolParam(required = false, description = "테스트 서버를 띄운 리비전. 주면 그 리비전의 서버만 본다") String revision,
			@ToolParam(description = "이번 재료 가운데 남길 문장을 부른 step id 목록") List<String> stepIds,
			@ToolParam(required = false, description = "forEach로 돈 항목 목록. 주면 항목 내용도 남긴다") Object items,
			@ToolParam(required = false, description = "items를 돈 step id") String itemsStep,
			@ToolParam(required = false, description = "항목 id가 든 칸 이름(비우면 id)") String idField,
			@ToolParam(required = false, description = "남길 칸 이름 목록") List<String> itemFields,
			@ToolParam(required = false, description = "이번 회차 기록 전부를 따로 남길 폴더의 절대경로") String historyDir,
			ToolContext toolContext) {
		if (filePath == null || filePath.isBlank()) {
			return "실패: filePath가 비어 있습니다.";
		}
		if (stepIds == null || stepIds.isEmpty()) {
			return "실패: stepIds가 비어 있습니다.";
		}
		String[] problem = new String[] { "" };
		List<Object> prior = readRecord(filePath, problem);
		List<Map<String, Object>> round = this.service.records(TestServerService.keyOf(StepRef.from(toolContext), projectId), revision);
		List<Map<String, Object>> made = new ArrayList<Map<String, Object>>();
		if (round != null) {
			made.addAll(round);
		}
		// 앞 step이 돌지 않아 값이 비면 빈 글자가 올 수 있어 목록일 때만 씁니다.
		made.addAll(itemRecords(made, items instanceof List<?> list ? new ArrayList<Object>(list) : null, itemsStep, idField, itemFields));
		List<Object> merged = withoutSequence(merge(prior, made, stepIds));
		String saved;
		try {
			saved = this.fileTool.writeFile(filePath, MAPPER.writeValueAsString(merged));
		} catch (Exception e) {
			return "실패: 기록을 JSON으로 바꾸지 못했습니다(" + e.getClass().getSimpleName() + ": " + e.getMessage() + "): " + filePath;
		}
		if (saved.startsWith("실패")) {
			return saved;
		}
		String history = this.saveHistory(historyDir, made);
		if (!history.isEmpty()) {
			saved = saved + " (" + history + ")";
		}
		return problem[0].isEmpty() ? saved : saved + " (지난 기록 파일이 깨져 이번 것만 저장함: " + problem[0] + ")";
	}

	/**
	 * <pre>
	 * 이번 회차 기록을 historyDir 아래 '저장시각.json'으로 남깁니다. 같은 초에 두 번 불리면 뒤에 -2, -3을 붙입니다.
	 * historyDir가 비면 아무것도 하지 않고 빈 글을 돌려줍니다. 결과 안내 문구(실패면 "회차 기록 실패: ...")를 돌려줍니다.
	 * </pre>
	 */
	private String saveHistory(String historyDir, List<Map<String, Object>> made) {
		if (historyDir == null || historyDir.isBlank()) {
			return "";
		}
		String stamp = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss").format(new java.util.Date());
		File target = new File(historyDir.trim(), stamp + ".json");
		int n = 2;
		while (target.exists()) {
			target = new File(historyDir.trim(), stamp + "-" + n + ".json");
			n++;
		}
		String written;
		try {
			written = this.fileTool.writeFile(target.getAbsolutePath(), MAPPER.writeValueAsString(withoutSequence(new ArrayList<Object>(made))));
		} catch (Exception e) {
			return "회차 기록 실패: " + e.getClass().getSimpleName() + ": " + e.getMessage();
		}
		return written.startsWith("실패") ? "회차 기록 " + written : "회차 기록: " + target.getAbsolutePath();
	}

	/**
	 * <pre>
	 * 이번 기록에 조작이 있는 항목마다 {kind: item, step, item, fields}를 만듭니다. 조작이 없는 항목(건너뛴 항목)은 만들지 않습니다.
	 * 그래야 지난 조작이 남아 있는 항목에 이번 내용이 붙어 '같은 항목'으로 잘못 보이지 않습니다.
	 * </pre>
	 */
	static List<Map<String, Object>> itemRecords(List<Map<String, Object>> round, List<Object> items, String itemsStep, String idField, List<String> itemFields) {
		List<Map<String, Object>> records = new ArrayList<Map<String, Object>>();
		if (items == null || itemsStep == null || itemsStep.isBlank() || itemFields == null) {
			return records;
		}
		String step = itemsStep.trim();
		String idName = idField == null || idField.isBlank() ? "id" : idField.trim();
		Set<String> operated = new HashSet<String>();
		for (Map<String, Object> one : round) {
			if (step.equals(String.valueOf(one.get("step"))) && one.get("item") != null) {
				operated.add(String.valueOf(one.get("item")).trim());
			}
		}
		for (Object item : items) {
			if (!(item instanceof Map<?, ?> map) || map.get(idName) == null || !operated.contains(String.valueOf(map.get(idName)).trim())) {
				continue;
			}
			Map<String, Object> fields = new LinkedHashMap<String, Object>();
			for (String field : itemFields) {
				fields.put(field, map.get(field) == null ? "" : String.valueOf(map.get(field)));
			}
			Map<String, Object> record = new LinkedHashMap<String, Object>();
			record.put("kind", KIND_ITEM);
			record.put("step", step);
			record.put("item", String.valueOf(map.get(idName)).trim());
			record.put("fields", fields);
			records.add(record);
		}
		return records;
	}

	/** 저장할 기록에서 엔진 안의 정렬용 차례(seq)를 뺍니다. 파일의 차례는 목록 순서입니다. */
	private static List<Object> withoutSequence(List<Object> merged) {
		List<Object> clean = new ArrayList<Object>();
		for (Object one : merged) {
			if (one instanceof Map) {
				Map<Object, Object> copy = new LinkedHashMap<Object, Object>((Map<?, ?>) one);
				copy.remove("seq");
				clean.add(copy);
			} else {
				clean.add(one);
			}
		}
		return clean;
	}

	/**
	 * <pre>
	 * 지난 기록과 이번 재료를 합칩니다. 이번 재료는 stepIds에 든 step에서 나온 것만 씁니다.
	 * 지난 기록 가운데 step과 item이 이번 재료와 같은 것(step이 없는 옛 기록은 item만)은 빼고(이번에 다시 만든 항목), 나머지는 순서대로 남긴 뒤 이번 재료를 뒤에 붙입니다.
	 * item이 없는 지난 기록은 비교할 수 없으므로 남깁니다.
	 * </pre>
	 *
	 * @param prior   지난 기록
	 * @param round   이번 회차 재료
	 * @param stepIds 남길 step id들
	 */
	public static List<Object> merge(List<Object> prior, List<Map<String, Object>> round, List<String> stepIds) {
		Set<String> wanted = new HashSet<String>();
		for (String id : stepIds) {
			if (id != null && !id.isBlank()) {
				wanted.add(id.trim());
			}
		}
		List<Object> picked = new ArrayList<Object>();
		Set<String> madeItems = new HashSet<String>();
		Set<String> anyStepItems = new HashSet<String>();
		if (round != null) {
			for (Map<String, Object> one : round) {
				Object step = one.get("step");
				if (step != null && wanted.contains(String.valueOf(step).trim())) {
					picked.add(one);
					Object item = one.get("item");
					if (item != null && !String.valueOf(item).isBlank()) {
						madeItems.add(String.valueOf(step).trim() + "\n" + String.valueOf(item).trim());
						anyStepItems.add(String.valueOf(item).trim());
					}
				}
			}
		}
		List<Object> merged = new ArrayList<Object>();
		if (prior != null) {
			for (Object old : prior) {
				Object item = old instanceof Map ? ((Map<?, ?>) old).get("item") : null;
				Object step = old instanceof Map ? ((Map<?, ?>) old).get("step") : null;
				if (item != null && (step == null ? anyStepItems.contains(String.valueOf(item).trim())
					: madeItems.contains(String.valueOf(step).trim() + "\n" + String.valueOf(item).trim()))) {
					continue;
				}
				merged.add(old);
			}
		}
		merged.addAll(picked);
		return merged;
	}

	/**
	 * <pre>
	 * 기록 파일을 목록으로 읽습니다. 파일이 없으면 빈 목록(정상)입니다.
	 * 읽을 수 없거나 JSON 목록이 아니면 빈 목록을 돌려주고 problem[0]에 이유를 적습니다.
	 * </pre>
	 */
	static List<Object> readRecord(String filePath, String[] problem) {
		List<Object> empty = new ArrayList<Object>();
		if (filePath == null || filePath.isBlank()) {
			problem[0] = "filePath가 비어 있습니다.";
			return empty;
		}
		File file = new File(filePath.trim());
		if (!file.exists()) {
			return empty;
		}
		String text = FileTool.readText(file);
		if (text == null) {
			problem[0] = "기록 파일을 읽을 수 없습니다: " + filePath;
			return empty;
		}
		try {
			Object value = MAPPER.readValue(text.startsWith("\uFEFF") ? text.substring(1) : text, Object.class);
			if (value instanceof List) {
				return new ArrayList<Object>((List<?>) value);
			}
			problem[0] = "기록 파일이 JSON 목록이 아닙니다: " + filePath;
		} catch (Exception e) {
			problem[0] = "기록 파일이 JSON 모양이 아닙니다(" + String.valueOf(e.getMessage()).split("\n")[0] + "): " + filePath;
		}
		return empty;
	}

}
