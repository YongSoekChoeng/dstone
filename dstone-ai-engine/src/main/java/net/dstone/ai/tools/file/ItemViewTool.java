package net.dstone.ai.tools.file;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;

/**
 * <pre>
 * 문서를 그리기 전에 항목 목록의 표시용 값을 만드는 Tool입니다. 템플릿(MarkdownTemplate)에는 조건도 계산도 없어서
 * 앞 TOOL step이 값을 만들어 둡니다. 값을 받아 새 목록을 돌려주며 넘겨받은 목록은 바꾸지 않습니다. 파일을 쓰는 것은 numberItems에 filePath를 준 때뿐입니다.
 *
 *   labelIds       ID 칸을 "ID(이름)" 글로 만든다
 *   numberRefs     글 속의 항목 ID를 그 항목의 번호("3번 줄")로 바꾼다
 *   diffPairs      변경 전·후 칸으로 unified diff 글을 만든다
 *   relativePaths  절대경로를 기준 폴더의 상대경로로 바꾼다
 *   sliceLines     항목이 가리키는 파일의 줄 범위를 원문 그대로 붙인다
 *   numberItems    목록의 차례대로 번호를 매기고 ID로 적은 참조를 번호로 옮긴다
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
	/** numberItems가 파일을 읽고 씁니다 */
	private static final ObjectMapper JSON = new ObjectMapper();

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

	/** 참조 칸에 앞 항목이 없다는 뜻으로 쓰는 말들 */
	private static final String[] NO_REFS = { "", "없음", "-", "—", "해당 없음", "없다" };

	/**
	 * <pre>
	 * 목록의 차례가 곧 순서인 항목에 번호를 매깁니다. 항목을 가리키는 것은 바뀌지 않는 ID로 하고, 번호는 그때그때 만듭니다.
	 * 그래서 중간에 항목을 끼우거나 빼도 다른 항목의 참조를 손으로 맞추지 않습니다.
	 *
	 * items를 주면 번호를 매긴 새 목록을 돌려줍니다. filePath를 주면 그 JSON 파일(list를 적으면 객체 파일의 그 목록)을 고쳐 씁니다.
	 * 못 푼 참조(없는 ID)는 적힌 그대로 남겨 뒤의 검사가 잡게 합니다. strict면 그 자리에서 실패하고 파일을 고치지 않습니다.
	 *
	 * YAML 예:
	 *   tool: numberItems
	 *   with: { filePath: "${input}/out/note.json", list: rows, refField: needs, refNumberField: needsNumbers, strict: true }
	 * </pre>
	 */
	@ReplaySafe
	@Tool(description = "항목마다 fields의 글에 적힌 항목 ID를 그 항목의 번호와 suffix를 이은 글로 바꾼 새 목록을 돌려준다. ID와 번호는 dictionary(비우면 items)에서 찾는다. 사전에 없는 글자는 그대로다.")
	public List<Object> numberRefs(
			@ToolParam(required = false, description = "항목 목록") List<Object> items,
			@ToolParam(description = "글을 바꿀 칸 이름들") List<String> fields,
			@ToolParam(required = false, description = "ID와 번호가 든 항목 목록. 비우면 items") List<Object> dictionary,
			@ToolParam(required = false, description = "사전의 ID 칸. 비우면 id") String idField,
			@ToolParam(required = false, description = "사전의 번호 칸. 비우면 line") String numberField,
			@ToolParam(required = false, description = "번호 뒤에 붙일 글") String suffix) {
		return refs(items, fields, dictionary == null ? items : dictionary, idField, numberField, suffix);
	}

	/** numberRefs의 본체입니다. 같은 패키지의 문서 그리기(DocumentTool)도 씁니다. */
	static List<Object> refs(List<?> items, List<?> fields, List<?> dictionary, String idField, String numberField, String suffix) {
		String id = idField == null || idField.isBlank() ? "id" : idField.trim();
		String number = numberField == null || numberField.isBlank() ? "line" : numberField.trim();
		Map<String, String> numbers = new LinkedHashMap<String, String>();
		if (dictionary != null) {
			for (Object one : dictionary) {
				if (one instanceof Map && !textOf(((Map<?, ?>) one).get(id)).isEmpty() && !textOf(((Map<?, ?>) one).get(number)).isEmpty()) {
					numbers.put(textOf(((Map<?, ?>) one).get(id)), textOf(((Map<?, ?>) one).get(number)) + (suffix == null ? "" : suffix));
				}
			}
		}
		StringBuilder any = new StringBuilder();
		for (String key : numbers.keySet()) {
			any.append(any.length() == 0 ? "" : "|").append(Pattern.quote(key));
		}
		// ID 앞뒤에 영문자, 숫자, _, -가 붙어 있으면 다른 글자의 일부입니다
		Pattern pattern = any.length() == 0 ? null : Pattern.compile("(?<![A-Za-z0-9_-])(" + any + ")(?![A-Za-z0-9_-])");
		List<Object> result = new ArrayList<Object>();
		for (Object one : items == null ? new ArrayList<Object>() : items) {
			if (pattern == null || !(one instanceof Map)) {
				result.add(one);
				continue;
			}
			Map<Object, Object> item = new LinkedHashMap<Object, Object>((Map<?, ?>) one);
			for (Object field : fields == null ? new ArrayList<Object>() : fields) {
				Object value = item.get(field);
				if (!(value instanceof String)) {
					continue;
				}
				Matcher matcher = pattern.matcher((String) value);
				StringBuilder text = new StringBuilder();
				while (matcher.find()) {
					matcher.appendReplacement(text, Matcher.quoteReplacement(numbers.get(matcher.group(1))));
				}
				matcher.appendTail(text);
				item.put(field, text.toString());
			}
			result.add(item);
		}
		return result;
	}

	@ReplaySafe(write = { "filePath" })
	@Tool(description = "목록의 차례대로 numberField(기본 line)에 1부터 번호를 매긴다. refField(앞 항목의 ID를 쉼표로 적은 칸. 없음·빈칸은 없음)를 적으면 번호로 옮겨 refNumberField에 넣는다. "
		+ "items를 주면 새 목록을 돌려주고, filePath를 주면 그 JSON 파일(list를 적으면 객체의 그 목록)을 고쳐 쓰고 안내 문구를 돌려준다. "
		+ "strict가 true면 ID가 비었거나 겹침, 없는 ID나 자기와 뒤 항목을 가리키는 참조, 빈 requiredFields가 있을 때 '실패: ...'로 알리고 파일을 고치지 않는다.")
	public Object numberItems(
			@ToolParam(required = false, description = "항목 목록. filePath를 주면 쓰지 않는다") List<Object> items,
			@ToolParam(required = false, description = "고쳐 쓸 JSON 파일의 절대경로") String filePath,
			@ToolParam(required = false, description = "객체 파일 안의 목록 이름. 비우면 파일 전체가 목록") String list,
			@ToolParam(required = false, description = "항목의 ID 칸. 비우면 id") String idField,
			@ToolParam(required = false, description = "앞 항목의 ID를 적은 칸") String refField,
			@ToolParam(required = false, description = "번호를 넣을 칸. 비우면 line") String numberField,
			@ToolParam(required = false, description = "번호로 옮긴 참조를 넣을 칸. 비우면 refField+Numbers") String refNumberField,
			@ToolParam(required = false, description = "strict일 때 비어 있으면 안 되는 칸 이름들") List<String> requiredFields,
			@ToolParam(required = false, description = "true면 참조나 칸에 문제가 있을 때 실패한다") Boolean strict) {
		boolean checked = Boolean.TRUE.equals(strict);
		if (filePath == null || filePath.isBlank()) {
			List<String> problems = new ArrayList<String>();
			List<Object> numbered = number(items, idField, refField, numberField, refNumberField, requiredFields, problems);
			return checked && !problems.isEmpty() ? "실패: " + String.join(" ", problems) : numbered;
		}
		File file = new File(filePath.trim());
		synchronized (FileTool.EDIT_LOCK) {
			try {
				Object document = JSON.readValue(Files.readString(file.toPath(), StandardCharsets.UTF_8), Object.class);
				String name = list == null || list.isBlank() ? null : list.trim();
				Object current = name == null ? document : document instanceof Map ? ((Map<?, ?>) document).get(name) : null;
				if (!(current instanceof List)) {
					return "실패: 번호를 매길 목록이 없습니다: " + (name == null ? "" : name + " / ") + filePath;
				}
				List<String> problems = new ArrayList<String>();
				List<Object> numbered = number((List<?>) current, idField, refField, numberField, refNumberField, requiredFields, problems);
				if (checked && !problems.isEmpty()) {
					return "실패: " + String.join(" ", problems);
				}
				Object changed = numbered;
				if (name != null) {
					Map<Object, Object> object = new LinkedHashMap<Object, Object>((Map<?, ?>) document);
					object.put(name, numbered);
					changed = object;
				}
				Files.writeString(file.toPath(), JSON.writerWithDefaultPrettyPrinter().writeValueAsString(changed), StandardCharsets.UTF_8);
				return "번호를 매겼습니다(모두 " + numbered.size() + "건): " + filePath;
			} catch (IOException e) {
				return "실패: 번호를 매기지 못했습니다(" + e.getClass().getSimpleName() + ": " + e.getMessage() + "): " + filePath;
			}
		}
	}

	/** numberItems의 본체입니다. 걸린 것은 problems에 담습니다. */
	private static List<Object> number(List<?> items, String idField, String refField, String numberField, String refNumberField,
			List<String> requiredFields, List<String> problems) {
		String id = idField == null || idField.isBlank() ? "id" : idField.trim();
		String number = numberField == null || numberField.isBlank() ? "line" : numberField.trim();
		String ref = refField == null || refField.isBlank() ? null : refField.trim();
		String refNumber = refNumberField == null || refNumberField.isBlank() ? ref + "Numbers" : refNumberField.trim();
		List<?> source = items == null ? new ArrayList<Object>() : items;
		// 뒤를 가리키는 참조도 알아보려고 ID의 번호를 먼저 모두 모읍니다
		Map<String, Integer> numbers = new LinkedHashMap<String, Integer>();
		for (int i = 0; i < source.size(); i++) {
			String own = source.get(i) instanceof Map ? textOf(((Map<?, ?>) source.get(i)).get(id)) : "";
			if (own.isEmpty()) {
				problems.add((i + 1) + "번째 항목에 " + id + "가 없습니다.");
			} else if (numbers.put(own, Integer.valueOf(i + 1)) != null) {
				problems.add(id + " '" + own + "'이 두 번 있습니다.");
			}
		}
		List<Object> result = new ArrayList<Object>();
		for (int i = 0; i < source.size(); i++) {
			if (!(source.get(i) instanceof Map)) {
				result.add(source.get(i));
				continue;
			}
			Map<Object, Object> item = new LinkedHashMap<Object, Object>((Map<?, ?>) source.get(i));
			int own = i + 1;
			item.put(number, Integer.valueOf(own));
			if (ref != null) {
				List<String> turned = new ArrayList<String>();
				for (String token : refTokens(item.get(ref))) {
					Integer found = numbers.get(token);
					if (found == null) {
						problems.add(own + "번: " + ref + "의 '" + token + "'에 해당하는 항목이 없습니다.");
					} else if (found.intValue() >= own) {
						problems.add(own + "번: " + ref + "의 '" + token + "'은 앞 항목이 아닙니다.");
					}
					turned.add(found == null ? token : String.valueOf(found));
				}
				item.put(refNumber, turned.isEmpty() ? "없음" : String.join(", ", turned));
			}
			for (String field : requiredFields == null ? new ArrayList<String>() : requiredFields) {
				if (textOf(item.get(field)).isEmpty()) {
					problems.add(own + "번: " + field + " 칸이 비었습니다.");
				}
			}
			result.add(item);
		}
		return result;
	}

	/** 참조 칸의 글("a, b")이나 목록을 ID 하나씩으로 나눕니다. */
	private static List<String> refTokens(Object value) {
		List<String> tokens = new ArrayList<String>();
		if (value instanceof List) {
			for (Object one : (List<?>) value) {
				tokens.addAll(refTokens(one));
			}
			return tokens;
		}
		String text = textOf(value);
		for (String none : NO_REFS) {
			if (none.equals(text)) {
				return tokens;
			}
		}
		for (String token : text.split("[,\\s、]+")) {
			if (!token.isEmpty()) {
				tokens.add(token);
			}
		}
		return tokens;
	}

	private static String textOf(Object value) {
		return value == null ? "" : String.valueOf(value).strip();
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
