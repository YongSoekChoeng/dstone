package net.dstone.ai.tools.build;

import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;
import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.tools.build.testserver.TestServerRegistry;
import net.dstone.ai.tools.db.DbQueryTool;
import net.dstone.ai.tools.file.FileTool;
import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * 확인 명세로 지난 PASS를 엔진이 다시 확인하는 Tool입니다(TOOL step 전용).
 *
 * 확인 명세(recheck)는 검증하는 쪽이 기준을 PASS로 적을 때 함께 남기는 "기계로 견줄 확인할 것"입니다.
 *   [{alias, sql, expect}]  다시 실행한 뒤 이 조회 결과가 expect와 같아야 한다. expect는 행 목록([{칸: 값}], 적은 칸만 견줌)이나 {count: n}
 *   [{screen: "글"}]        다시 실행이 끝난 마지막 화면에 이 글이 있어야 한다
 *
 * 두 동작이 있습니다.
 *   recheckBySpec      다시 확인할 항목마다, 기준이 모두 지난 PASS이고 명세가 있으면 지난 확인 절차(replayChecks와 같은 길)를 다시 실행하고 명세를 견준다.
 *                      모두 맞으면 그 기준들을 이번 PASS로 내고 항목을 목록에서 뺀다. 일부만 맞으면 맞은 것을 항목의 이미 판정한 목록(lineField)에 붙여 남긴다.
 *                      다시 실행이 깨지거나 명세가 안 맞으면 아무것도 내지 않고 항목을 그대로 둔다. FAIL은 내지 않는다(안 맞으면 판정은 원래 확인하는 쪽이 한다).
 *   checkRecheckSpecs  이번 회차에 PASS로 적힌 기록의 SQL 명세를 지금 DB에서 한 번 돌려 보고, 맞지 않는 명세는 기록에서 뺀다(잘못 쓴 조회가 다음 회차로 가지 않게).
 *
 * 항목·기준 id를 읽는 칸, 지난 결과·판정 칸 이름, 기록 파일 경로는 모두 인자입니다. 어느 Workflow가 쓰는지는 이 Tool이 모릅니다.
 * recheckBySpec은 DB·브라우저를 바꾸므로 @ReplaySafe를 붙이지 않습니다. checkRecheckSpecs는 조회만 하고 기록 파일만 고칩니다.
 * </pre>
 */
@AiTool(stepOnly = true)
public class RecheckSpecTool extends BaseObject {

	private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

	/** 엔진이 낸 PASS의 근거 머리말. 승인 화면에서 따로 셀 수 있게 늘 같은 글로 시작합니다. */
	static final String EVIDENCE_HEAD = "엔진 다시 확인";

	/** 명세를 버린 이유를 적는 칸 */
	static final String PROBLEM_FIELD = "recheckProblem";

	@Autowired
	private ReplayChecksTool replayChecksTool;

	@Autowired
	private DbQueryTool dbQueryTool;

	@Autowired
	private TestServerService service;

	@Autowired
	private FileTool fileTool;

	/**
	 * <pre>
	 * 다시 확인할 항목 가운데 확인 명세로 끝낼 수 있는 것을 엔진이 확인합니다.
	 * 결과: {items: 원래 확인하는 쪽에 넘길 항목, results: 엔진이 낸 PASS 목록, summary: [{item, outcome, note}]}
	 *   outcome: passed(모두 맞아 뺌) | partial(일부만 맞음) | replayFailed | specMismatch | skipped(명세로 끝낼 수 없는 항목)
	 * 테스트 서버가 없으면 항목을 그대로 돌려줍니다.
	 * </pre>
	 */
	@Tool(description = "다시 확인할 항목(items)마다 기준이 모두 지난 PASS이고 확인 명세(specField)가 있으면, 기록 파일(replayFile)의 지난 확인 절차를 다시 실행하고 명세를 견준다. "
		+ "모두 맞으면 그 기준을 이번 PASS로 results에 내고 항목을 items에서 뺀다. 일부만 맞으면 맞은 것을 항목의 lineField 목록에 붙인다. 깨지거나 안 맞으면 항목을 그대로 둔다. "
		+ "결과: {items, results, summary}")
	@SuppressWarnings("unchecked")
	public Map<String, Object> recheckBySpec(
			@ToolParam(required = false, description = "다시 확인할 항목 목록") Object items,
			@ToolParam(required = false, description = "항목 id가 든 칸(비우면 id). 기록 파일의 item과 견준다") String idField,
			@ToolParam(description = "항목에서 기준 id를 읽을 칸 목록(a.b처럼 안쪽도 되고, 중간이 목록이면 항목마다 읽음)") List<String> criteriaFields,
			@ToolParam(required = false, description = "항목의 지난 결과 목록 칸(비우면 previous)") String previousField,
			@ToolParam(required = false, description = "항목의 이번에 이미 판정한 목록 칸(비우면 line_results)") String lineField,
			@ToolParam(description = "지난 확인 절차 기록 파일의 절대경로") String replayFile,
			@ToolParam(required = false, description = "기록 가운데 이 step이 남긴 것만 다시 실행한다") String recordStep,
			@ToolParam(description = "프로젝트ID") String projectId,
			@ToolParam(required = false, description = "테스트 서버를 띄운 리비전") String revision,
			@ToolParam(required = false, description = "결과 칸(비우면 result)") String resultField,
			@ToolParam(required = false, description = "통과로 볼 값(비우면 PASS)") List<String> passed,
			@ToolParam(required = false, description = "확인 명세 칸(비우면 recheck)") String specField,
			@ToolParam(required = false, description = "엔진이 낸 결과에 붙일 표시 칸(비우면 checkedBy)") String markField,
			@ToolParam(required = false, description = "표시 칸의 값(비우면 engine)") String markValue,
			ToolContext toolContext) {
		String idName = nameOr(idField, "id");
		String previousName = nameOr(previousField, "previous");
		String lineName = nameOr(lineField, "line_results");
		String resultName = nameOr(resultField, "result");
		String specName = nameOr(specField, "recheck");
		String markName = nameOr(markField, "checkedBy");
		String mark = nameOr(markValue, "engine");
		Set<String> passValues = passValues(passed);

		List<Object> input = items instanceof List ? new ArrayList<Object>((List<Object>) items) : new ArrayList<Object>();
		List<Object> remaining = new ArrayList<Object>();
		List<Object> results = new ArrayList<Object>();
		List<Object> summary = new ArrayList<Object>();
		Map<String, Object> answer = new LinkedHashMap<String, Object>();
		answer.put("items", remaining);
		answer.put("results", results);
		answer.put("summary", summary);

		Map<String, Object> endpoint = null;
		boolean endpointRead = false;
		for (Object one : input) {
			if (!(one instanceof Map)) {
				remaining.add(one);
				continue;
			}
			Map<String, Object> item = (Map<String, Object>) one;
			String key = text(item.get(idName));
			List<String> criteria = new ArrayList<String>();
			for (String field : criteriaFields == null ? new ArrayList<String>() : criteriaFields) {
				for (Object id : collect(item, field)) {
					if (!text(id).isEmpty() && !criteria.contains(text(id))) {
						criteria.add(text(id));
					}
				}
			}
			String reason = this.notByEngine(item, criteria, previousName, lineName, resultName, specName, passValues);
			if (key.isEmpty() || reason != null) {
				remaining.add(item);
				summary.add(note(key, "skipped", key.isEmpty() ? "항목 id가 없음" : reason));
				continue;
			}
			if (!endpointRead) {
				endpoint = this.service.endpoint(TestServerService.keyOf(StepRef.from(toolContext), projectId), revision);
				endpointRead = true;
			}
			if (endpoint == null) {
				remaining.add(item);
				summary.add(note(key, "skipped", "떠 있는 테스트 서버가 없음"));
				continue;
			}
			List<String> aliases = stringList(endpoint.get("aliases"));
			Map<String, Object> replay = this.replayChecksTool.replayChecks(replayFile, key, projectId, revision, recordStep, toolContext);
			if (!Boolean.TRUE.equals(replay.get("found")) || !Boolean.TRUE.equals(replay.get("ok"))) {
				remaining.add(item);
				summary.add(note(key, "replayFailed", "다시 실행이 끝나지 않음(failedAt " + replay.get("failedAt") + "): " + text(replay.get("message"))));
				continue;
			}
			int stepCount = replay.get("steps") instanceof List ? ((List<Object>) replay.get("steps")).size() : 0;
			String snapshot = replay.get("snapshot") == null ? null : String.valueOf(replay.get("snapshot"));
			Map<String, Map<String, Object>> previous = byId(item.get(previousName));
			Map<String, Map<String, Object>> lines = byId(item.get(lineName));
			List<Object> made = new ArrayList<Object>();
			List<String> problems = new ArrayList<String>();
			for (String criterion : criteria) {
				if (lines.containsKey(criterion)) {
					continue;
				}
				Map<String, Object> before = previous.get(criterion);
				List<Object> specs = specList(before.get(specName));
				String problem = null;
				for (Object spec : specs) {
					problem = this.specProblem(spec, aliases, snapshot);
					if (problem != null) {
						break;
					}
				}
				if (problem != null) {
					problems.add(criterion + ": " + problem);
					continue;
				}
				made.add(passed(before, stepCount, specs.size(), markName, mark));
			}
			results.addAll(made);
			if (problems.isEmpty()) {
				summary.add(note(key, "passed", "기준 " + made.size() + "건, 절차 " + stepCount + "단계"));
				continue;
			}
			if (made.isEmpty()) {
				remaining.add(item);
				summary.add(note(key, "specMismatch", String.join(" / ", problems)));
				continue;
			}
			Map<String, Object> kept = new LinkedHashMap<String, Object>(item);
			List<Object> judged = item.get(lineName) instanceof List ? new ArrayList<Object>((List<Object>) item.get(lineName)) : new ArrayList<Object>();
			judged.addAll(made);
			kept.put(lineName, judged);
			remaining.add(kept);
			summary.add(note(key, "partial", "맞음 " + made.size() + "건, 안 맞음: " + String.join(" / ", problems)));
		}
		this.logSummary(summary);
		return answer;
	}

	/**
	 * <pre>
	 * 이번 회차 기록 파일(recordsFile)에서 통과로 적힌 기록의 SQL 명세를 지금 DB에서 돌려 봅니다.
	 * 맞지 않는 명세가 하나라도 있으면 그 기록의 명세 칸을 지우고 이유를 recheckProblem에 적습니다. 통과가 아닌 기록의 명세도 지웁니다.
	 * 화면 명세는 지금 화면이 그 기준의 마지막 화면이 아니라서 견주지 않고 둡니다.
	 * 결과: {checked, kept, dropped, problems:[{id, problem}], message}. 테스트 서버가 없으면 파일을 고치지 않습니다.
	 * </pre>
	 */
	@ReplaySafe(read = { "recordsFile" }, write = { "recordsFile" })
	@Tool(description = "기록 파일(recordsFile, JSON 목록)에서 통과로 적힌 기록의 확인 명세 SQL을 지금 테스트 서버 DB에서 한 번 돌려 보고, 맞지 않는 명세는 기록에서 지우고 이유를 recheckProblem에 적는다. "
		+ "결과: {checked, kept, dropped, problems, message}")
	@SuppressWarnings("unchecked")
	public Map<String, Object> checkRecheckSpecs(
			@ToolParam(description = "기록 파일의 절대경로") String recordsFile,
			@ToolParam(description = "프로젝트ID") String projectId,
			@ToolParam(required = false, description = "테스트 서버를 띄운 리비전") String revision,
			@ToolParam(required = false, description = "기록의 id 칸(비우면 id)") String idField,
			@ToolParam(required = false, description = "결과 칸(비우면 result)") String resultField,
			@ToolParam(required = false, description = "통과로 볼 값(비우면 PASS)") List<String> passed,
			@ToolParam(required = false, description = "확인 명세 칸(비우면 recheck)") String specField,
			ToolContext toolContext) {
		String idName = nameOr(idField, "id");
		String resultName = nameOr(resultField, "result");
		String specName = nameOr(specField, "recheck");
		Set<String> passValues = passValues(passed);
		Map<String, Object> answer = new LinkedHashMap<String, Object>();
		List<Object> problems = new ArrayList<Object>();
		answer.put("checked", Integer.valueOf(0));
		answer.put("kept", Integer.valueOf(0));
		answer.put("dropped", Integer.valueOf(0));
		answer.put("problems", problems);
		String[] readProblem = new String[] { "" };
		List<Object> records = TestServerWritesTool.readRecord(recordsFile, readProblem);
		if (!readProblem[0].isEmpty()) {
			answer.put("message", readProblem[0]);
			return answer;
		}
		Map<String, Object> endpoint = this.service.endpoint(TestServerService.keyOf(StepRef.from(toolContext), projectId), revision);
		if (endpoint == null) {
			answer.put("message", "떠 있는 테스트 서버가 없어 명세를 견주지 않았습니다.");
			return answer;
		}
		List<String> aliases = stringList(endpoint.get("aliases"));
		int checked = 0;
		int kept = 0;
		int dropped = 0;
		boolean changed = false;
		for (Object one : records) {
			if (!(one instanceof Map) || !((Map<String, Object>) one).containsKey(specName)) {
				continue;
			}
			Map<String, Object> record = (Map<String, Object>) one;
			List<Object> specs = specList(record.get(specName));
			if (!passValues.contains(text(record.get(resultName))) || specs.isEmpty()) {
				record.remove(specName);
				changed = true;
				continue;
			}
			checked++;
			String problem = null;
			for (Object spec : specs) {
				if (spec instanceof Map && ((Map<String, Object>) spec).containsKey("screen")) {
					continue;
				}
				problem = this.specProblem(spec, aliases, null);
				if (problem != null) {
					break;
				}
			}
			if (problem == null) {
				kept++;
				continue;
			}
			dropped++;
			record.remove(specName);
			record.put(PROBLEM_FIELD, problem);
			changed = true;
			Map<String, Object> line = new LinkedHashMap<String, Object>();
			line.put("id", text(record.get(idName)));
			line.put("problem", problem);
			problems.add(line);
		}
		answer.put("checked", Integer.valueOf(checked));
		answer.put("kept", Integer.valueOf(kept));
		answer.put("dropped", Integer.valueOf(dropped));
		if (changed) {
			String saved;
			try {
				saved = this.fileTool.writeFile(new File(recordsFile.trim()).getAbsolutePath(), MAPPER.writeValueAsString(records));
			} catch (Exception e) {
				saved = "실패: " + e.getMessage();
			}
			answer.put("message", saved.startsWith("실패") ? "명세를 고친 기록을 저장하지 못했습니다: " + saved : "명세 " + checked + "건 가운데 " + dropped + "건을 뺐습니다.");
		} else {
			answer.put("message", "명세 " + checked + "건이 모두 맞습니다.");
		}
		this.info("dstone-ai-engine tool: checkRecheckSpecs checked=" + checked + " kept=" + kept + " dropped=" + dropped + " " + problems);
		return answer;
	}

	/**
	 * <pre>
	 * 이 항목을 엔진이 끝낼 수 없는 이유를 돌려줍니다. 끝낼 수 있으면 null입니다.
	 * 기준마다: 이번에 이미 판정됐으면(lineField) 통과여야 하고, 아니면 지난 결과가 통과이며 명세가 있어야 합니다.
	 * 기준 밖의 지난 결과(기준 밖에서 찾은 잘못 등)가 통과가 아니면 원래 확인하는 쪽이 다시 봐야 합니다.
	 * 이미 판정된 것만으로 기준이 다 찼으면 엔진이 할 일이 없습니다.
	 * </pre>
	 */
	private String notByEngine(Map<String, Object> item, List<String> criteria, String previousName, String lineName, String resultName, String specName, Set<String> passValues) {
		if (criteria.isEmpty()) {
			return "기준 id를 읽지 못함";
		}
		Map<String, Map<String, Object>> previous = byId(item.get(previousName));
		Map<String, Map<String, Object>> lines = byId(item.get(lineName));
		int open = 0;
		for (String criterion : criteria) {
			Map<String, Object> line = lines.get(criterion);
			if (line != null) {
				if (!passValues.contains(text(line.get(resultName)))) {
					return criterion + "가 이번에 통과가 아님";
				}
				continue;
			}
			Map<String, Object> before = previous.get(criterion);
			if (before == null) {
				return criterion + "의 지난 결과가 없음";
			}
			if (!passValues.contains(text(before.get(resultName)))) {
				return criterion + "가 지난번 통과가 아님";
			}
			if (specList(before.get(specName)).isEmpty()) {
				return criterion + "에 확인 명세가 없음";
			}
			open++;
		}
		for (Map.Entry<String, Map<String, Object>> entry : previous.entrySet()) {
			if (!criteria.contains(entry.getKey()) && !passValues.contains(text(entry.getValue().get(resultName)))) {
				return "기준 밖의 지난 결과 " + entry.getKey() + "가 통과가 아님";
			}
		}
		return open == 0 ? "이미 모두 판정됨" : null;
	}

	/**
	 * <pre>
	 * 명세 하나를 견줍니다. 맞으면 null, 안 맞거나 견줄 수 없으면 이유입니다.
	 * snapshot이 null이면 화면 명세는 견줄 수 없다고 봅니다.
	 * </pre>
	 */
	@SuppressWarnings("unchecked")
	String specProblem(Object spec, List<String> aliases, String snapshot) {
		if (!(spec instanceof Map)) {
			return "명세 모양을 모름: " + spec;
		}
		Map<String, Object> one = (Map<String, Object>) spec;
		if (one.containsKey("screen")) {
			String want = squeeze(text(one.get("screen")));
			if (want.isEmpty()) {
				return "화면 명세의 글이 비었음";
			}
			if (snapshot == null) {
				return "마지막 화면이 없음";
			}
			return squeeze(snapshot).contains(want) ? null : "마지막 화면에 '" + cut(want, 80) + "'이 없음";
		}
		String sql = text(one.get("sql"));
		if (sql.isEmpty()) {
			return "명세에 sql도 screen도 없음";
		}
		String alias = text(one.get("alias"));
		if (!aliases.contains(alias)) {
			if (aliases.size() != 1) {
				return "조회할 테스트 DB 별칭을 정할 수 없음(명세 " + alias + ", 지금 " + aliases + ")";
			}
			alias = aliases.get(0);
		}
		String result = this.dbQueryTool.dbQuery(alias, sql, null);
		if (result == null || TestServerRegistry.isFailure(result)) {
			return "조회 실패: " + cut(String.valueOf(result), 200);
		}
		return compare(parseRows(result), one.get("expect"));
	}

	/** 조회 결과 글을 {columns, rows, more, problem}으로 풉니다(DbQueryTool의 "열: a | b" / "1) x | y" 모양). */
	static Map<String, Object> parseRows(String text) {
		Map<String, Object> parsed = new LinkedHashMap<String, Object>();
		List<String> columns = new ArrayList<String>();
		List<List<String>> rows = new ArrayList<List<String>>();
		boolean more = false;
		String problem = null;
		for (String line : text.split("\n")) {
			if (line.startsWith("열: ")) {
				for (String column : line.substring("열: ".length()).split(" \\| ", -1)) {
					columns.add(column.trim());
				}
			} else if (line.matches("^\\d+\\) .*") || line.matches("^\\d+\\)$")) {
				String body = line.substring(line.indexOf(')') + 1);
				body = body.startsWith(" ") ? body.substring(1) : body;
				List<String> cells = new ArrayList<String>();
				for (String cell : body.split(" \\| ", -1)) {
					cells.add(cell.trim());
				}
				if (cells.size() != columns.size()) {
					problem = "결과 행을 칸으로 나누지 못함(값에 구분 글자가 있음)";
				}
				rows.add(cells);
			} else if (line.contains("행까지만 보였습니다")) {
				more = true;
			}
		}
		if (columns.isEmpty()) {
			problem = "결과 모양을 모름";
		}
		parsed.put("columns", columns);
		parsed.put("rows", rows);
		parsed.put("more", Boolean.valueOf(more));
		parsed.put("problem", problem);
		return parsed;
	}

	/** 푼 결과를 expect와 견줍니다. 맞으면 null, 아니면 이유입니다. */
	@SuppressWarnings("unchecked")
	static String compare(Map<String, Object> parsed, Object expect) {
		if (parsed.get("problem") != null) {
			return String.valueOf(parsed.get("problem"));
		}
		if (Boolean.TRUE.equals(parsed.get("more"))) {
			return "결과가 행 상한을 넘음";
		}
		List<String> columns = (List<String>) parsed.get("columns");
		List<List<String>> rows = (List<List<String>>) parsed.get("rows");
		if (expect instanceof Map && ((Map<String, Object>) expect).containsKey("count")) {
			Object count = ((Map<String, Object>) expect).get("count");
			BigDecimal want = number(text(count));
			if (want == null) {
				return "expect의 count가 숫자가 아님: " + count;
			}
			return want.compareTo(new BigDecimal(rows.size())) == 0 ? null : "행 수가 다름(기대 " + text(count) + ", 지금 " + rows.size() + ")";
		}
		if (!(expect instanceof List)) {
			return "expect 모양을 모름(행 목록이나 {count}): " + expect;
		}
		List<Object> wanted = (List<Object>) expect;
		if (wanted.size() != rows.size()) {
			return "행 수가 다름(기대 " + wanted.size() + ", 지금 " + rows.size() + ")";
		}
		boolean[] used = new boolean[rows.size()];
		for (Object want : wanted) {
			if (!(want instanceof Map)) {
				return "expect의 행이 칸: 값 모양이 아님: " + want;
			}
			int found = -1;
			for (int r = 0; r < rows.size() && found < 0; r++) {
				if (!used[r] && rowMatches(columns, rows.get(r), (Map<String, Object>) want)) {
					found = r;
				}
			}
			if (found < 0) {
				return "기대한 행이 없음: " + want + " (지금 " + rows + ")";
			}
			used[found] = true;
		}
		return null;
	}

	private static boolean rowMatches(List<String> columns, List<String> row, Map<String, Object> want) {
		for (Map.Entry<String, Object> cell : want.entrySet()) {
			int at = -1;
			for (int c = 0; c < columns.size(); c++) {
				if (columns.get(c).equalsIgnoreCase(cell.getKey().trim())) {
					at = c;
				}
			}
			if (at < 0 || at >= row.size() || !sameValue(cell.getValue(), row.get(at))) {
				return false;
			}
		}
		return true;
	}

	/** 기대 값과 조회한 칸이 같은지 봅니다. 둘 다 숫자면 숫자로(52와 52.00은 같음), null은 NULL과 같습니다. */
	static boolean sameValue(Object expected, String actual) {
		String want = expected == null ? "NULL" : String.valueOf(expected).trim();
		String got = actual == null ? "NULL" : actual.trim();
		if (want.equals(got)) {
			return true;
		}
		BigDecimal left = number(want);
		BigDecimal right = number(got);
		return left != null && right != null && left.compareTo(right) == 0;
	}

	private static BigDecimal number(String text) {
		try {
			return text == null || text.isBlank() ? null : new BigDecimal(text.trim());
		} catch (NumberFormatException e) {
			return null;
		}
	}

	/** 지난 PASS를 이번 PASS로 옮겨 적습니다. 근거 머리에 엔진 다시 확인을 달고, 지난 근거는 뒤에 남깁니다. */
	private static Map<String, Object> passed(Map<String, Object> before, int stepCount, int specCount, String markName, String mark) {
		Map<String, Object> made = new LinkedHashMap<String, Object>(before);
		made.remove("carried");
		String old = text(before.get("evidence"));
		made.put("evidence", EVIDENCE_HEAD + ": 지난 확인 절차 " + stepCount + "단계를 다시 실행했고 확인 명세 " + specCount + "건이 같았습니다."
			+ (old.isEmpty() ? "" : " 지난 근거: " + old));
		made.put(markName, mark);
		return made;
	}

	/** 항목의 path에서 값을 모읍니다. 중간 값이 목록이면 항목마다 읽고, 끝 값이 목록이면 펼칩니다. */
	@SuppressWarnings("unchecked")
	static List<Object> collect(Object root, String path) {
		List<Object> current = new ArrayList<Object>();
		current.add(root);
		if (path == null || path.isBlank()) {
			return new ArrayList<Object>();
		}
		for (String part : path.trim().split("\\.")) {
			List<Object> next = new ArrayList<Object>();
			for (Object value : current) {
				if (value instanceof List) {
					for (Object element : (List<Object>) value) {
						if (element instanceof Map && ((Map<String, Object>) element).get(part) != null) {
							next.add(((Map<String, Object>) element).get(part));
						}
					}
				} else if (value instanceof Map && ((Map<String, Object>) value).get(part) != null) {
					next.add(((Map<String, Object>) value).get(part));
				}
			}
			current = next;
		}
		List<Object> flat = new ArrayList<Object>();
		for (Object value : current) {
			if (value instanceof List) {
				flat.addAll((List<Object>) value);
			} else {
				flat.add(value);
			}
		}
		return flat;
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Map<String, Object>> byId(Object list) {
		Map<String, Map<String, Object>> map = new LinkedHashMap<String, Map<String, Object>>();
		if (list instanceof List) {
			for (Object one : (List<Object>) list) {
				if (one instanceof Map && !text(((Map<String, Object>) one).get("id")).isEmpty()) {
					map.put(text(((Map<String, Object>) one).get("id")), (Map<String, Object>) one);
				}
			}
		}
		return map;
	}

	@SuppressWarnings("unchecked")
	private static List<Object> specList(Object value) {
		return value instanceof List ? new ArrayList<Object>((List<Object>) value) : new ArrayList<Object>();
	}

	private static Set<String> passValues(List<String> passed) {
		Set<String> values = new LinkedHashSet<String>();
		for (String one : passed == null ? new ArrayList<String>() : passed) {
			if (one != null && !one.isBlank()) {
				values.add(one.trim());
			}
		}
		if (values.isEmpty()) {
			values.add("PASS");
		}
		return values;
	}

	private static Map<String, Object> note(String item, String outcome, String text) {
		Map<String, Object> one = new LinkedHashMap<String, Object>();
		one.put("item", item);
		one.put("outcome", outcome);
		one.put("note", text);
		return one;
	}

	private void logSummary(List<Object> summary) {
		StringBuilder line = new StringBuilder("dstone-ai-engine tool: recheckBySpec");
		for (Object one : summary) {
			Map<?, ?> map = (Map<?, ?>) one;
			line.append(" | ").append(map.get("item")).append(" ").append(map.get("outcome")).append(" ").append(cut(String.valueOf(map.get("note")), 200));
		}
		this.info(line.toString().replace('\n', ' '));
	}

	private static List<String> stringList(Object value) {
		List<String> list = new ArrayList<String>();
		if (value instanceof List<?> items) {
			for (Object one : items) {
				list.add(String.valueOf(one));
			}
		}
		return list;
	}

	private static String nameOr(String value, String fallback) {
		return value == null || value.isBlank() ? fallback : value.trim();
	}

	private static String text(Object value) {
		return value == null ? "" : String.valueOf(value).trim();
	}

	/** 빈칸·줄바꿈을 한 칸으로 줄입니다(화면 글을 견줄 때). */
	private static String squeeze(String text) {
		return text == null ? "" : text.replaceAll("\\s+", " ").trim();
	}

	private static String cut(String text, int max) {
		return text.length() <= max ? text : text.substring(0, max) + "…";
	}

}
