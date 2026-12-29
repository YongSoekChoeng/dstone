package net.dstone.ai.tools.file;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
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
 *                kind가 unique면 같은 값이 두 번 나오지 않는지, limit면 항목마다 목록이 너무 길지 않은지 본다(다른 쪽 to가 없는 규칙)
 *                kind가 file이면 from의 값이 rootDir 아래에 실제로 있는 파일의 상대경로인지 본다. 비슷한 자리에 있으면 그 경로를 함께 알려 준다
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

	@ReplaySafe(read = { "sources", "rootDir" })
	@Tool(description = "원본끼리의 참조를 검사해 {route: ok|problem, problems: [{rule, value, where}]}를 돌려준다. sources는 {이름: JSON 파일 절대경로 또는 값(맵/목록)}. "
		+ "rules는 {from, to, kind, message} 목록이고 from·to는 '이름.목록[].칸'처럼 점과 []만 쓰는 경로다. to는 경로 목록도 된다(값을 합쳐 본다). kind가 exists면 from의 값마다 to의 값 가운데 있어야 하고, "
		+ "contains면 from의 값마다 to가 가리킨 글들 안에 글자 그대로 들어 있어야 하고, absent면 from의 값이 to의 값 가운데 없어야 하고, present면 from이 값을 하나라도 고를 때 to도 값을 하나라도 골라야 한다. "
		+ "to가 없는 규칙도 있다. unique면 from의 값이 두 번 나오지 않아야 하고, limit면 from이 가리킨 항목마다 count 칸의 목록이 max개를 넘지 않아야 하고, filled면 항목마다 field 칸이 비어 있지 않아야 하고, file이면 from의 값이 rootDir 아래에 있는 파일의 상대경로여야 한다(rootDir가 비었거나 없는 폴더면 file 규칙은 보지 않는다). where {칸: 값}를 적으면 from에서 그 값을 가진 항목만 본다. "
		+ "split이 true면 from과 to의 글을 쉼표로 나눠 본다. required가 true면 from이 값을 하나도 고르지 못하는 것도 문제다.")
	public Map<String, Object> checkLinks(
			@ToolParam(description = "이름 → JSON 파일 절대경로 또는 값") Map<String, Object> sources,
			@ToolParam(description = "검사 규칙 목록. {from, to, kind: exists|contains|absent|present|unique|limit|filled|file, split, message, required, count, max, field, where}") List<Map<String, Object>> rules,
			@ToolParam(required = false, description = "file 규칙이 볼 폴더의 절대경로") String rootDir) {
		if (sources == null || sources.isEmpty() || rules == null || rules.isEmpty()) {
			return failure("sources와 rules가 필요합니다.");
		}
		// 규칙을 먼저 다 확인한다
		for (Map<String, Object> rule : rules) {
			String kind = String.valueOf(rule.get("kind"));
			if (!KINDS.contains(kind)) {
				return failure("kind는 " + String.join(", ", KINDS) + " 가운데 하나입니다: " + kind);
			}
			if (KIND_LIMIT.equals(kind) && (rule.get("count") == null || !(rule.get("max") instanceof Number))) {
				return failure("limit 규칙에는 count(셀 목록의 칸 이름)와 max(숫자)가 필요합니다: " + rule);
			}
			if (KIND_FILLED.equals(kind) && rule.get("field") == null) {
				return failure("filled 규칙에는 field(비어 있으면 안 되는 칸 이름)가 필요합니다: " + rule);
			}
			for (String end : ALONE.contains(kind) ? new String[] { "from" } : new String[] { "from", "to" }) {
				List<String> paths = pathsOf(rule.get(end));
				if (paths.isEmpty() || ("from".equals(end) && paths.size() != 1)) {
					return failure(end + "에 경로를 적어야 합니다(from은 하나): " + rule.get(end));
				}
				for (String path : paths) {
					if (!sources.containsKey(rootOf(path))) {
						return failure(end + "는 sources의 이름으로 시작해야 합니다: " + path);
					}
				}
			}
		}
		File root = rootDir == null || rootDir.isBlank() ? null : new File(rootDir.trim());
		// 폴더가 없으면 모든 파일이 없다고 나오므로 file 규칙만 건너뛰고, 보지 않았다고 결과에 남긴다
		String notice = root == null || root.isDirectory() ? null : "폴더가 없어 파일이 있는지는 보지 않았습니다: " + rootDir;
		if (notice != null) {
			root = null;
		}
		List<Map<String, Object>> problems = new ArrayList<Map<String, Object>>();
		Map<String, Object> values = new LinkedHashMap<String, Object>();
		for (Map.Entry<String, Object> source : sources.entrySet()) {
			Object value = source.getValue();
			// 빈 글은 값이 없는 것으로 본다(아직 저장되지 않은 state를 넘긴 때)
			if (value instanceof String && ((String) value).isBlank()) {
				value = null;
			}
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
			if (!KIND_FILE.equals(rule.get("kind"))) {
				check(rule, values, problems);
			} else if (root != null) {
				checkFile(rule, values, root, problems);
			}
		}
		Map<String, Object> result = result(problems);
		if (notice != null) {
			result.put("notice", notice);
		}
		return result;
	}

	private static final String KIND_UNIQUE = "unique";
	private static final String KIND_LIMIT = "limit";
	private static final String KIND_FILLED = "filled";
	private static final String KIND_FILE = "file";
	private static final List<String> KINDS = List.of("exists", "contains", "absent", "present", KIND_UNIQUE, KIND_LIMIT, KIND_FILLED, KIND_FILE);
	/** 견줄 다른 쪽(to)이 없는 규칙 */
	private static final List<String> ALONE = List.of(KIND_UNIQUE, KIND_LIMIT, KIND_FILLED, KIND_FILE);

	/** 경로 칸의 값. 글 하나 또는 글 목록 */
	private static List<String> pathsOf(Object value) {
		List<String> paths = new ArrayList<String>();
		for (Object one : value instanceof List ? (List<?>) value : value == null ? new ArrayList<Object>() : List.of(value)) {
			if (one != null && !String.valueOf(one).isBlank()) {
				paths.add(String.valueOf(one).strip());
			}
		}
		return paths;
	}

	/** split이면 값을 쉼표로 나눕니다(위치는 그대로) */
	private static List<String[]> split(List<String[]> values) {
		List<String[]> result = new ArrayList<String[]>();
		for (String[] one : values) {
			for (String part : one[0].split(",")) {
				result.add(new String[] { part.strip(), one[1] });
			}
		}
		return result;
	}

	private static void check(Map<String, Object> rule, Map<String, Object> values, List<Map<String, Object>> problems) {
		String from = String.valueOf(rule.get("from"));
		String kind = String.valueOf(rule.get("kind"));
		if (KIND_LIMIT.equals(kind)) {
			checkLimit(rule, values, problems);
			return;
		}
		if (KIND_FILLED.equals(kind)) {
			checkFilled(rule, values, problems);
			return;
		}
		boolean contains = "contains".equals(kind);
		boolean splitting = Boolean.parseBoolean(String.valueOf(rule.get("split")));
		Object message = rule.get("message") == null ? from + " → " + rule.get("to") : rule.get("message");

		List<String[]> targets = new ArrayList<String[]>();
		for (String to : pathsOf(rule.get("to"))) {
			for (Object[] found : select(values, to)) {
				flatten(found[0], (String) found[1], contains, targets);
			}
		}
		if (splitting && !contains) {
			targets = split(targets);
		}
		List<String> known = new ArrayList<String>();
		for (String[] target : targets) {
			known.add(contains ? target[0] : target[0].strip());
		}
		String text = String.join("\n", known);

		List<String[]> wanted = new ArrayList<String[]>();
		for (Object[] found : selectWhere(values, from, rule.get("where"))) {
			flatten(found[0], (String) found[1], false, wanted);
		}
		if (splitting) {
			wanted = split(wanted);
		}
		// from이 아무것도 고르지 못하면 따질 값이 없어 ok가 됩니다. 꼭 있어야 하는 규칙은 여기서 잡습니다.
		boolean selected = false;
		for (String[] one : wanted) {
			selected = selected || !one[0].isBlank();
		}
		if (Boolean.parseBoolean(String.valueOf(rule.get("required"))) && !selected) {
			problems.add(linkProblem(message, "", from));
		}
		if ("present".equals(kind)) {
			boolean filled = false;
			for (String one : known) {
				filled = filled || !one.isBlank();
			}
			if (selected && !filled) {
				problems.add(linkProblem(message, "", String.valueOf(rule.get("to"))));
			}
			return;
		}
		if (KIND_UNIQUE.equals(kind)) {
			checkUnique(wanted, message, problems);
			return;
		}
		for (String[] one : wanted) {
			String value = one[0].strip();
			boolean found = !value.isEmpty() && (contains ? text.contains(value) : known.contains(value));
			if (value.isEmpty() || found != "absent".equals(kind)) {
				continue;
			}
			problems.add(linkProblem(message, value, one[1]));
		}
	}

	/** 두 번 넘게 나온 값마다 문제 하나. 어디어디에 나왔는지 함께 적습니다 */
	private static void checkUnique(List<String[]> found, Object message, List<Map<String, Object>> problems) {
		Map<String, List<String>> places = new LinkedHashMap<String, List<String>>();
		for (String[] one : found) {
			String value = one[0].strip();
			if (value.isEmpty()) {
				continue;
			}
			if (!places.containsKey(value)) {
				places.put(value, new ArrayList<String>());
			}
			places.get(value).add(one[1]);
		}
		for (Map.Entry<String, List<String>> place : places.entrySet()) {
			if (place.getValue().size() > 1) {
				problems.add(linkProblem(message, place.getKey(), String.join(", ", place.getValue())));
			}
		}
	}

	/** from이 가리킨 항목마다 count 칸의 목록을 셉니다. 항목에 id가 있으면 사람이 알아보게 값 앞에 적습니다 */
	private static void checkLimit(Map<String, Object> rule, Map<String, Object> values, List<Map<String, Object>> problems) {
		String count = String.valueOf(rule.get("count"));
		int max = ((Number) rule.get("max")).intValue();
		for (Object[] found : select(values, String.valueOf(rule.get("from")))) {
			if (!(found[0] instanceof Map)) {
				continue;
			}
			Map<?, ?> item = (Map<?, ?>) found[0];
			int size = item.get(count) instanceof List ? ((List<?>) item.get(count)).size() : 0;
			if (size <= max || !matches(item, rule.get("where"))) {
				continue;
			}
			Object message = rule.get("message") == null ? count + "이(가) 너무 많음" : rule.get("message");
			String name = item.get("id") == null ? "" : item.get("id") + ": ";
			problems.add(linkProblem(message, name + size + "개(" + max + "개까지)", found[1] + "." + count));
		}
	}

	/** from이 가리킨 항목마다 field 칸이 채워져 있는지 봅니다 */
	private static void checkFilled(Map<String, Object> rule, Map<String, Object> values, List<Map<String, Object>> problems) {
		String field = String.valueOf(rule.get("field"));
		for (Object[] found : select(values, String.valueOf(rule.get("from")))) {
			if (!(found[0] instanceof Map) || !matches((Map<?, ?>) found[0], rule.get("where"))) {
				continue;
			}
			Map<?, ?> item = (Map<?, ?>) found[0];
			if (item.get(field) == null || String.valueOf(item.get(field)).isBlank()) {
				Object message = rule.get("message") == null ? field + "이(가) 비어 있음" : rule.get("message");
				problems.add(linkProblem(message, item.get("id") == null ? "" : item.get("id"), found[1] + "." + field));
			}
		}
	}

	/** from의 값마다 root 아래에 그 파일이 있는지 봅니다. 같은 값이 여러 곳에 있으면 한 번만 적습니다 */
	private static void checkFile(Map<String, Object> rule, Map<String, Object> values, File root, List<Map<String, Object>> problems) {
		List<String[]> wanted = new ArrayList<String[]>();
		for (Object[] found : selectWhere(values, String.valueOf(rule.get("from")), rule.get("where"))) {
			flatten(found[0], (String) found[1], false, wanted);
		}
		Map<String, List<String>> places = new LinkedHashMap<String, List<String>>();
		for (String[] one : wanted) {
			String path = one[0].strip();
			if (path.isEmpty() || isFileUnder(root, path)) {
				continue;
			}
			if (!places.containsKey(path)) {
				places.put(path, new ArrayList<String>());
			}
			places.get(path).add(one[1]);
		}
		for (Map.Entry<String, List<String>> place : places.entrySet()) {
			Object message = rule.get("message") == null ? "없는 파일" : rule.get("message");
			String near = nearPath(root, place.getKey());
			problems.add(linkProblem(near == null ? message : message + " (실제로 있는 경로: " + near + ")", place.getKey(), String.join(", ", place.getValue())));
		}
	}

	/** root 밖으로 나가는 경로(절대경로, ..)는 있는 파일로 치지 않습니다 */
	private static boolean isFileUnder(File root, String path) {
		try {
			Path base = root.toPath().toAbsolutePath().normalize();
			Path file = base.resolve(path.replace('\\', '/')).normalize();
			return !new File(path).isAbsolute() && file.startsWith(base) && Files.isRegularFile(file);
		} catch (InvalidPathException e) {
			return false;
		}
	}

	/** 앞 폴더를 더 적었거나 덜 적은 것이면 맞는 경로를 찾습니다. 폴더를 훑지 않고 바로 아래 폴더까지만 봅니다. 없으면 null */
	private static String nearPath(File root, String path) {
		String rest = path.replace('\\', '/');
		while (rest.indexOf('/') > 0) {
			rest = rest.substring(rest.indexOf('/') + 1);
			if (rest.indexOf('/') > 0 && isFileUnder(root, rest)) {
				return rest;
			}
		}
		File[] children = root.listFiles();
		if (children != null) {
			for (File child : children) {
				String longer = child.getName() + "/" + path.replace('\\', '/');
				if (child.isDirectory() && isFileUnder(root, longer)) {
					return longer;
				}
			}
		}
		return null;
	}

	/** where가 있으면 마지막 칸을 가진 항목 가운데 where에 맞는 것의 값만 고릅니다 */
	private static List<Object[]> selectWhere(Map<String, Object> values, String path, Object where) {
		int dot = path.lastIndexOf('.');
		if (!(where instanceof Map) || dot < 0) {
			return select(values, path);
		}
		List<Object[]> result = new ArrayList<Object[]>();
		for (Object[] parent : select(values, path.substring(0, dot))) {
			if (parent[0] instanceof Map && matches((Map<?, ?>) parent[0], where)) {
				Map<String, Object> one = new LinkedHashMap<String, Object>();
				one.put("item", parent[0]);
				for (Object[] found : select(one, "item" + path.substring(dot))) {
					result.add(new Object[] { found[0], parent[1] + ((String) found[1]).substring("item".length()) });
				}
			}
		}
		return result;
	}

	/** where의 칸이 모두 같은 값인지. where가 없으면 모두 맞는 것으로 봅니다 */
	private static boolean matches(Map<?, ?> item, Object where) {
		if (where instanceof Map) {
			for (Map.Entry<?, ?> entry : ((Map<?, ?>) where).entrySet()) {
				if (!String.valueOf(entry.getValue()).equals(String.valueOf(item.get(entry.getKey())))) {
					return false;
				}
			}
		}
		return true;
	}

	private static Map<String, Object> linkProblem(Object message, Object value, String where) {
		Map<String, Object> problem = new LinkedHashMap<String, Object>();
		problem.put("rule", message);
		problem.put("value", value);
		problem.put("where", where);
		return problem;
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
