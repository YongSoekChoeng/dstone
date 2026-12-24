package net.dstone.ai.tools.file;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;
import net.dstone.ai.common.schema.JsonSchemaUtil;
import net.dstone.ai.common.schema.Picoschema;

/**
 * <pre>
 * JSON 원본 파일을 검사하는 Tool입니다. 어느 Workflow에서나 TOOL step으로 부릅니다.
 *
 *   checkJson    파일의 모양을 Picoschema(Agent의 output에 쓰는 것과 같은 표기)로 검사한다
 *   checkLinks   원본끼리의 참조(한쪽의 값이 다른 쪽에 있는가)를 검사한다
 *                규칙에 required: true를 적으면 from 경로가 값을 하나도 고르지 못할 때도 문제다(경로를 잘못 적은 것이 ok로 지나가지 않게)
 *
 * 결과는 {route: ok|problem, problems: [...]}입니다. 어떤 모양이어야 하고 무엇이 맞물려야 하는지는 Workflow 정의가 정합니다.
 * 파일이 없거나 JSON이 아닌 것은 고칠 수 있는 문제라 problem이고, 스키마·규칙을 잘못 적은 것은 실패({success: false})입니다.
 * </pre>
 */
@AiTool(stepOnly = true)
public class JsonCheckTool {

	public static final String ROUTE_OK = "ok";
	public static final String ROUTE_PROBLEM = "problem";

	private static final ObjectMapper MAPPER = new ObjectMapper();
	/** 문제는 이만큼만 적습니다 */
	private static final int MAX_PROBLEMS = 100;

	@ReplaySafe(read = { "filePath" })
	@Tool(description = "filePath의 JSON 파일이 schema(Picoschema - Agent의 output과 같은 표기)에 맞는지 검사해 {route: ok|problem, problems: [{path, message}]}를 돌려준다. "
		+ "파일이 없거나 JSON이 아니면 problem이다.")
	public Map<String, Object> checkJson(
			@ToolParam(description = "검사할 JSON 파일의 절대경로") String filePath,
			@ToolParam(description = "기대하는 모양(Picoschema: 글자 또는 필드 맵)") Object schema) {
		Map<String, Object> compiled;
		try {
			compiled = Picoschema.compile(schema);
		} catch (IllegalArgumentException e) {
			return failure("schema가 틀렸습니다: " + e.getMessage());
		}
		List<Map<String, Object>> problems = new ArrayList<Map<String, Object>>();
		Object value;
		try {
			value = read(filePath);
		} catch (IllegalArgumentException e) {
			problems.add(problem("$", e.getMessage()));
			return result(problems);
		}
		for (String message : JsonSchemaUtil.validate(compiled, value)) {
			// 검사기의 문장은 "위치: 이유" 모양이다
			int colon = message.indexOf(": ");
			problems.add(colon < 0 ? problem("$", message) : problem(message.substring(0, colon), message.substring(colon + 2)));
		}
		return result(problems);
	}

	@ReplaySafe(read = { "sources" })
	@Tool(description = "원본끼리의 참조를 검사해 {route: ok|problem, problems: [{rule, value, where}]}를 돌려준다. sources는 {이름: JSON 파일 절대경로 또는 값(맵/목록)}. "
		+ "rules는 {from, to, kind, message} 목록이고 from·to는 '이름.목록[].칸'처럼 점과 []만 쓰는 경로다. kind가 exists면 from의 값마다 to의 값 가운데 있어야 하고, "
		+ "contains면 from의 값마다 to가 가리킨 글들 안에 글자 그대로 들어 있어야 한다. required가 true면 from이 값을 하나도 고르지 못하는 것도 문제다.")
	public Map<String, Object> checkLinks(
			@ToolParam(description = "이름 → JSON 파일 절대경로 또는 값") Map<String, Object> sources,
			@ToolParam(description = "검사 규칙 목록. {from, to, kind: exists|contains, message, required}") List<Map<String, Object>> rules) {
		if (sources == null || sources.isEmpty() || rules == null || rules.isEmpty()) {
			return failure("sources와 rules가 필요합니다.");
		}
		// 규칙을 먼저 다 확인한다
		for (Map<String, Object> rule : rules) {
			String kind = String.valueOf(rule.get("kind"));
			if (!"exists".equals(kind) && !"contains".equals(kind)) {
				return failure("kind는 exists, contains 가운데 하나입니다: " + kind);
			}
			for (String end : new String[] { "from", "to" }) {
				Object path = rule.get(end);
				if (path == null || !sources.containsKey(rootOf(String.valueOf(path)))) {
					return failure(end + "는 sources의 이름으로 시작해야 합니다: " + path);
				}
			}
		}
		List<Map<String, Object>> problems = new ArrayList<Map<String, Object>>();
		Map<String, Object> values = new LinkedHashMap<String, Object>();
		for (Map.Entry<String, Object> source : sources.entrySet()) {
			Object value = source.getValue();
			if (value instanceof String) {
				try {
					value = read((String) value);
				} catch (IllegalArgumentException e) {
					Map<String, Object> problem = new LinkedHashMap<String, Object>();
					problem.put("rule", e.getMessage());
					problem.put("value", source.getValue());
					problem.put("where", source.getKey());
					problems.add(problem);
					continue;
				}
			}
			values.put(source.getKey(), value);
		}
		// 원본을 못 읽었으면 참조 문제는 따지지 않는다(모두 없다고 나오므로)
		if (!problems.isEmpty()) {
			return result(problems);
		}
		for (Map<String, Object> rule : rules) {
			check(rule, values, problems);
		}
		return result(problems);
	}

	private static void check(Map<String, Object> rule, Map<String, Object> values, List<Map<String, Object>> problems) {
		String from = String.valueOf(rule.get("from"));
		String to = String.valueOf(rule.get("to"));
		boolean contains = "contains".equals(rule.get("kind"));
		Object message = rule.get("message") == null ? from + " → " + to : rule.get("message");

		List<String[]> targets = new ArrayList<String[]>();
		for (Object[] found : select(values, to)) {
			flatten(found[0], (String) found[1], contains, targets);
		}
		List<String> known = new ArrayList<String>();
		for (String[] target : targets) {
			known.add(contains ? target[0] : target[0].strip());
		}
		String text = String.join("\n", known);

		List<String[]> wanted = new ArrayList<String[]>();
		for (Object[] found : select(values, from)) {
			flatten(found[0], (String) found[1], false, wanted);
		}
		// from이 아무것도 고르지 못하면 따질 값이 없어 ok가 됩니다. 꼭 있어야 하는 규칙은 여기서 잡습니다.
		if (Boolean.parseBoolean(String.valueOf(rule.get("required")))) {
			boolean selected = false;
			for (String[] one : wanted) {
				selected = selected || !one[0].isBlank();
			}
			if (!selected) {
				Map<String, Object> problem = new LinkedHashMap<String, Object>();
				problem.put("rule", message);
				problem.put("value", "");
				problem.put("where", from);
				problems.add(problem);
			}
		}
		for (String[] one : wanted) {
			String value = one[0].strip();
			if (value.isEmpty() || (contains ? text.contains(value) : known.contains(value))) {
				continue;
			}
			Map<String, Object> problem = new LinkedHashMap<String, Object>();
			problem.put("rule", message);
			problem.put("value", value);
			problem.put("where", one[1]);
			problems.add(problem);
		}
	}

	private static String rootOf(String path) {
		int dot = path.indexOf('.');
		String first = dot < 0 ? path : path.substring(0, dot);
		return first.endsWith("[]") ? first.substring(0, first.length() - 2) : first;
	}

	/** 경로가 가리키는 값들을 {값, 위치}로 돌려준다. 없는 칸은 건너뛴다 */
	private static List<Object[]> select(Map<String, Object> values, String path) {
		List<Object[]> current = new ArrayList<Object[]>();
		current.add(new Object[] { values, "" });
		String[] segments = path.split("\\.");
		for (String segment : segments) {
			boolean each = segment.endsWith("[]");
			String name = each ? segment.substring(0, segment.length() - 2) : segment;
			List<Object[]> next = new ArrayList<Object[]>();
			for (Object[] one : current) {
				if (!(one[0] instanceof Map) || ((Map<?, ?>) one[0]).get(name) == null) {
					continue;
				}
				Object value = ((Map<?, ?>) one[0]).get(name);
				String where = ((String) one[1]).isEmpty() ? name : one[1] + "." + name;
				if (each && value instanceof List) {
					List<?> list = (List<?>) value;
					for (int i = 0; i < list.size(); i++) {
						next.add(new Object[] { list.get(i), where + "[" + i + "]" });
					}
				} else {
					next.add(new Object[] { value, where });
				}
			}
			current = next;
		}
		return current;
	}

	/** 목록은 펼쳐 글자로 모은다. deep이면 객체 안의 글자까지 모은다 */
	private static void flatten(Object value, String where, boolean deep, List<String[]> out) {
		if (value instanceof List) {
			List<?> list = (List<?>) value;
			for (int i = 0; i < list.size(); i++) {
				flatten(list.get(i), where + "[" + i + "]", deep, out);
			}
		} else if (value instanceof Map) {
			if (deep) {
				for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
					flatten(entry.getValue(), where + "." + entry.getKey(), deep, out);
				}
			}
		} else if (value != null) {
			out.add(new String[] { String.valueOf(value).replace("\r\n", "\n"), where });
		}
	}

	/** JSON 파일을 읽는다. 읽지 못하면 이유를 담은 IllegalArgumentException */
	private static Object read(String filePath) {
		String text = filePath == null ? null : FileTool.readText(new File(filePath.trim()));
		if (text == null) {
			throw new IllegalArgumentException("JSON 파일을 읽을 수 없습니다(없거나 읽기 권한이 없음): " + filePath);
		}
		try {
			return MAPPER.readValue(text.startsWith("\uFEFF") ? text.substring(1) : text, Object.class);
		} catch (Exception e) {
			throw new IllegalArgumentException("JSON 모양이 아닙니다(" + e.getMessage().split("\n")[0] + "): " + filePath);
		}
	}

	private static Map<String, Object> problem(String path, String message) {
		Map<String, Object> problem = new LinkedHashMap<String, Object>();
		problem.put("path", path);
		problem.put("message", message);
		return problem;
	}

	private static Map<String, Object> result(List<Map<String, Object>> problems) {
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("route", problems.isEmpty() ? ROUTE_OK : ROUTE_PROBLEM);
		result.put("problems", problems.size() > MAX_PROBLEMS ? new ArrayList<Map<String, Object>>(problems.subList(0, MAX_PROBLEMS)) : problems);
		return result;
	}

	/** TOOL step이 실패로 판정하는 모양입니다. */
	private static Map<String, Object> failure(String message) {
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("success", false);
		result.put("message", "실패: " + message);
		return result;
	}

}
