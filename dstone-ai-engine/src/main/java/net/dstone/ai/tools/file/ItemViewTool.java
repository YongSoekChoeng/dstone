package net.dstone.ai.tools.file;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;

/**
 * <pre>
 * 문서를 그리기 전에 항목 목록의 표시용 값을 만드는 Tool입니다. 템플릿(MarkdownTemplate)에는 조건도 계산도 없어서
 * 앞 TOOL step이 값을 만들어 둡니다. 값을 받아 새 목록을 돌려주며 파일은 읽지도 쓰지도 않습니다. 넘겨받은 목록은 바꾸지 않습니다.
 *
 *   labelIds       ID 칸을 "ID(이름)" 글로 만든다
 *   diffPairs      변경 전·후 칸으로 unified diff 글을 만든다
 *   relativePaths  절대경로를 기준 폴더의 상대경로로 바꾼다
 * </pre>
 */
@AiTool(stepOnly = true)
public class ItemViewTool {

	/** diff 앞뒤로 보여 주는 줄 수의 기본값과 상한 */
	private static final int DEFAULT_CONTEXT = 2;
	private static final int MAX_CONTEXT = 1000;
	/** 드라이브 글자(C:/)나 네트워크 경로(//)로 시작하면 대소문자를 가리지 않는 윈도 경로로 본다 */
	private static final Pattern WINDOWS_PATH = Pattern.compile("^([A-Za-z]:|//).*");

	@ReplaySafe
	@Tool(description = "항목마다 field의 ID(글자 하나나 목록)를 dictionary에서 이름을 찾아 'ID(이름)' 글(여럿이면 ', '로 이음)로 outField에 넣은 새 목록을 돌려준다. 사전에 없는 ID는 ID만 적는다.")
	public List<Object> labelIds(
			@ToolParam(required = false, description = "항목 목록") List<Object> items,
			@ToolParam(description = "ID가 든 칸") String field,
			@ToolParam(required = false, description = "ID와 이름이 든 항목 목록") List<Object> dictionary,
			@ToolParam(required = false, description = "사전의 ID 칸. 비우면 id") String idField,
			@ToolParam(required = false, description = "사전의 이름 칸. 비우면 name") String nameField,
			@ToolParam(description = "만든 글을 넣을 칸") String outField) {
		return label(items, field, dictionary, idField, nameField, outField);
	}

	/** labelIds의 본체입니다. 같은 패키지의 문서 그리기(DocumentTool)도 씁니다. */
	static List<Object> label(List<?> items, String field, List<?> dictionary, String idField, String nameField, String outField) {
		String id = idField == null || idField.isBlank() ? "id" : idField.trim();
		String name = nameField == null || nameField.isBlank() ? "name" : nameField.trim();
		Map<String, String> names = new LinkedHashMap<String, String>();
		if (dictionary != null) {
			for (Object one : dictionary) {
				if (one instanceof Map && ((Map<?, ?>) one).get(id) != null && ((Map<?, ?>) one).get(name) != null) {
					names.put(String.valueOf(((Map<?, ?>) one).get(id)), String.valueOf(((Map<?, ?>) one).get(name)));
				}
			}
		}
		List<Object> result = new ArrayList<Object>();
		for (Object one : items == null ? new ArrayList<Object>() : items) {
			if (!(one instanceof Map)) {
				result.add(one);
				continue;
			}
			Map<Object, Object> item = new LinkedHashMap<Object, Object>((Map<?, ?>) one);
			Object value = item.get(field);
			List<?> ids = value instanceof List ? (List<?>) value : value == null ? new ArrayList<Object>() : List.of(value);
			List<String> labels = new ArrayList<String>();
			for (Object each : ids) {
				String key = each == null ? "" : String.valueOf(each).strip();
				if (key.isEmpty()) {
					continue;
				}
				String found = names.get(key);
				labels.add(found == null || found.isBlank() ? key : key + "(" + found + ")");
			}
			item.put(outField, String.join(", ", labels));
			result.add(item);
		}
		return result;
	}

	@ReplaySafe
	@Tool(description = "항목마다 beforeField와 afterField의 글을 견준 unified diff 글(@@, -, +)을 outField에 넣은 새 목록을 돌려준다. 같으면 빈 글자다. context는 앞뒤로 보여 줄 줄 수(기본 2).")
	public List<Object> diffPairs(
			@ToolParam(required = false, description = "항목 목록") List<Object> items,
			@ToolParam(description = "변경 전 글이 든 칸") String beforeField,
			@ToolParam(description = "변경 후 글이 든 칸") String afterField,
			@ToolParam(description = "diff 글을 넣을 칸") String outField,
			@ToolParam(required = false, description = "바뀐 줄 앞뒤로 보여 줄 줄 수") Integer context) {
		int lines = context == null ? DEFAULT_CONTEXT : Math.max(0, Math.min(MAX_CONTEXT, context.intValue()));
		List<Object> result = new ArrayList<Object>();
		for (Object one : items == null ? new ArrayList<Object>() : items) {
			if (!(one instanceof Map)) {
				result.add(one);
				continue;
			}
			Map<Object, Object> item = new LinkedHashMap<Object, Object>((Map<?, ?>) one);
			Object before = item.get(beforeField);
			Object after = item.get(afterField);
			item.put(outField, LineDiff.diff(before == null ? "" : String.valueOf(before), after == null ? "" : String.valueOf(after), lines).stripTrailing());
			result.add(item);
		}
		return result;
	}

	@ReplaySafe(read = { "items", "root" })
	@Tool(description = "항목마다 field의 절대경로(글자 하나나 목록)를 root 기준 상대경로(/ 구분)로 바꿔 outField(비우면 field)에 넣은 새 목록을 돌려준다. root 밖의 경로는 그대로다.")
	public List<Object> relativePaths(
			@ToolParam(required = false, description = "항목 목록") List<Object> items,
			@ToolParam(description = "경로가 든 칸") String field,
			@ToolParam(description = "기준 폴더의 절대경로") String root,
			@ToolParam(required = false, description = "상대경로를 넣을 칸. 비우면 field를 바꾼다") String outField) {
		String target = outField == null || outField.isBlank() ? field : outField.trim();
		List<Object> result = new ArrayList<Object>();
		for (Object one : items == null ? new ArrayList<Object>() : items) {
			if (!(one instanceof Map) || ((Map<?, ?>) one).get(field) == null) {
				result.add(one);
				continue;
			}
			Map<Object, Object> item = new LinkedHashMap<Object, Object>((Map<?, ?>) one);
			Object value = item.get(field);
			if (value instanceof List) {
				List<Object> paths = new ArrayList<Object>();
				for (Object path : (List<?>) value) {
					paths.add(relative(path, root));
				}
				item.put(target, paths);
			} else {
				item.put(target, relative(value, root));
			}
			result.add(item);
		}
		return result;
	}

	/** root 아래의 경로면 상대경로를, 아니면 받은 값을 그대로 돌려준다 */
	private static Object relative(Object value, String root) {
		if (!(value instanceof String) || root == null || root.isBlank()) {
			return value;
		}
		String path = normalize((String) value);
		String base = normalize(root);
		boolean ignoreCase = WINDOWS_PATH.matcher(base).matches();
		if (ignoreCase ? path.equalsIgnoreCase(base) : path.equals(base)) {
			return ".";
		}
		String prefix = base.endsWith("/") ? base : base + "/";
		return path.regionMatches(ignoreCase, 0, prefix, 0, prefix.length()) ? path.substring(prefix.length()) : value;
	}

	/** \를 /로 바꾸고 '.', '..', 겹친 /와 끝의 /를 정리한다 */
	private static String normalize(String path) {
		String slashed = path.strip().replace('\\', '/');
		String head = slashed.startsWith("//") ? "//" : slashed.startsWith("/") ? "/" : "";
		List<String> parts = new ArrayList<String>();
		for (String part : slashed.split("/")) {
			if (part.isEmpty() || ".".equals(part)) {
				continue;
			}
			if ("..".equals(part) && !parts.isEmpty() && !"..".equals(parts.get(parts.size() - 1))) {
				parts.remove(parts.size() - 1);
			} else {
				parts.add(part);
			}
		}
		return head + String.join("/", parts);
	}

}
