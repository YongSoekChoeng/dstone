package net.dstone.ai.tools.file;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;

/**
 * <pre>
 * 문서를 그리기 전에 항목 목록의 표시용 값을 만드는 Tool입니다. 템플릿(MarkdownTemplate)에는 조건도 계산도 없어서
 * 앞 TOOL step이 값을 만들어 둡니다. 값을 받아 새 목록을 돌려주며 파일은 쓰지 않습니다. 넘겨받은 목록은 바꾸지 않습니다.
 *
 *   labelIds       ID 칸을 "ID(이름)" 글로 만든다
 *   diffPairs      변경 전·후 칸으로 unified diff 글을 만든다
 *   relativePaths  절대경로를 기준 폴더의 상대경로로 바꾼다
 *   sliceLines     항목이 가리키는 파일의 줄 범위를 원문 그대로 붙인다(이 Tool만 파일을 읽습니다)
 * </pre>
 */
@AiTool(stepOnly = true)
public class ItemViewTool {

	/** diff 앞뒤로 보여 주는 줄 수의 기본값과 상한 */
	private static final int DEFAULT_CONTEXT = 2;
	private static final int MAX_CONTEXT = 1000;
	/** 범위 하나에서 읽는 줄 수의 기본값과 상한, 항목 하나에서 읽는 범위 수의 상한 */
	private static final int DEFAULT_SLICE_LINES = 40;
	private static final int MAX_SLICE_LINES = 200;
	private static final int MAX_SLICE_RANGES = 10;
	/** "12", "12-20", "12~20" 모양의 줄 범위 하나 */
	private static final Pattern LINE_RANGE = Pattern.compile("(\\d+)(?:\\s*[-~]\\s*(\\d+))?");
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

	@ReplaySafe(read = { "items", "root" })
	@Tool(description = "항목마다 pathField의 파일(root 기준 상대경로나 root 아래의 절대경로)에서 rangeField의 줄 범위('9-10, 60-62'나 '87')를 읽어, 줄 번호 없는 원문을 outField에 [{range, text}]로 넣은 새 목록을 돌려준다. "
		+ "context는 범위 앞뒤로 더 읽을 줄 수(기본 0), maxLines는 범위 하나의 줄 수 상한(기본 40)이고, 상한에 걸려 잘린 범위는 못 보여 준 줄 수를 omitted에 적는다. 읽지 못하면 outField는 빈 목록이고 outField+'Error'에 이유를 적는다. root 밖의 파일은 읽지 않는다.")
	public List<Object> sliceLines(
			@ToolParam(required = false, description = "항목 목록") List<Object> items,
			@ToolParam(description = "파일 경로가 든 칸") String pathField,
			@ToolParam(description = "줄 범위 글이 든 칸") String rangeField,
			@ToolParam(description = "기준 폴더의 절대경로. 이 아래의 파일만 읽는다") String root,
			@ToolParam(description = "원문을 넣을 칸") String outField,
			@ToolParam(required = false, description = "범위 앞뒤로 더 읽을 줄 수") Integer context,
			@ToolParam(required = false, description = "범위 하나의 줄 수 상한") Integer maxLines) {
		int around = context == null ? 0 : Math.max(0, Math.min(MAX_SLICE_LINES, context.intValue()));
		int limit = maxLines == null || maxLines.intValue() <= 0 ? DEFAULT_SLICE_LINES : Math.min(MAX_SLICE_LINES, maxLines.intValue());
		List<Object> result = new ArrayList<Object>();
		for (Object one : items == null ? new ArrayList<Object>() : items) {
			if (!(one instanceof Map)) {
				result.add(one);
				continue;
			}
			Map<Object, Object> item = new LinkedHashMap<Object, Object>((Map<?, ?>) one);
			List<Object> blocks = new ArrayList<Object>();
			String error = slice(item.get(pathField), item.get(rangeField), root, around, limit, blocks);
			item.put(outField, blocks);
			if (error != null) {
				item.put(outField + "Error", error);
			}
			result.add(item);
		}
		return result;
	}

	/** 파일 하나의 줄 범위들을 blocks에 담는다. 읽지 못하면 이유, 읽을 것이 없는 항목(파일이나 범위가 빔)이면 null */
	private static String slice(Object path, Object ranges, String root, int around, int limit, List<Object> blocks) {
		String name = path == null ? "" : String.valueOf(path).strip();
		String wanted = ranges == null ? "" : String.valueOf(ranges).strip();
		if (name.isEmpty() || wanted.isEmpty()) {
			return null;
		}
		File file = inside(root, name);
		if (file == null) {
			return "기준 폴더 밖의 파일은 읽지 않습니다";
		}
		String contents = FileTool.readText(file);
		if (contents == null) {
			return "파일을 읽지 못했습니다";
		}
		String[] lines = contents.split("\r?\n", -1);
		int total = lines.length > 0 && lines[lines.length - 1].isEmpty() ? lines.length - 1 : lines.length;
		Matcher matcher = LINE_RANGE.matcher(wanted);
		while (blocks.size() < MAX_SLICE_RANGES && matcher.find()) {
			long from = number(matcher.group(1));
			long to = matcher.group(2) == null ? from : number(matcher.group(2));
			if (from < 1 || from > total || to < from) {
				continue;
			}
			int start = (int) Math.max(1, from - around);
			int end = (int) Math.min(total, Math.min(to + around, start + (long) limit - 1));
			StringBuilder text = new StringBuilder();
			for (int i = start; i <= end; i++) {
				text.append(lines[i - 1]).append(i < end ? "\n" : "");
			}
			Map<String, Object> block = new LinkedHashMap<String, Object>();
			block.put("range", start + "-" + end);
			block.put("text", text.toString());
			// 상한에 걸려 잘렸으면 못 보여 준 줄 수를 남긴다(문서가 일부만 보였다고 알릴 수 있게)
			long wantedEnd = Math.min(total, to + around);
			if (wantedEnd > end) {
				block.put("omitted", Long.valueOf(wantedEnd - end));
			}
			blocks.add(block);
		}
		return blocks.isEmpty() ? "줄 범위가 파일(" + total + "줄)과 맞지 않습니다: " + wanted : null;
	}

	/** 너무 긴 숫자는 파일에 없는 줄로 본다 */
	private static long number(String digits) {
		return digits.length() > 9 ? Integer.MAX_VALUE : Long.parseLong(digits);
	}

	/** root 아래의 파일. ".."이나 링크로 밖을 가리키면 null */
	private static File inside(String root, String path) {
		if (root == null || root.isBlank()) {
			return null;
		}
		try {
			File base = new File(root.strip()).getCanonicalFile();
			File given = new File(path.replace('\\', '/'));
			File file = (given.isAbsolute() ? given : new File(base, given.getPath())).getCanonicalFile();
			return file.toPath().startsWith(base.toPath()) ? file : null;
		} catch (IOException e) {
			return null;
		}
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
