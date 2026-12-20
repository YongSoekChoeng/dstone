package net.dstone.ai.tools.file;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;

/**
 * <pre>
 * 문서끼리, 문서와 소스가 맞는지 확인하는 Tool입니다. 읽기만 합니다.
 *
 * - compareIdsInFiles: 같은 ID(B-01, TASK-ITEM-03 …)가 여러 문서에 빠짐없이 있는지
 * - checkTextsInFiles: 문서에 옮겨 적은 코드가 실제 파일에 그대로 있는지
 * - diffFiles: 문서가 기준으로 삼았던 사본과 지금 문서가 어디서 달라졌는지(뒤 문서를 앞 문서에 맞출 때 바뀐 곳만 넘기려고)
 *
 * 둘 다 LLM이 눈으로 하면 자주 놓치는 일입니다. 문서 세 개를 번갈아 보며 ID를 맞추다 하나를 빠뜨리거나,
 * 공백 하나 다른 코드를 "같다"고 보기 쉽습니다. 결과는 매번 같아야 하므로 코드로 셉니다.
 * 어떤 문서인지, 어떤 ID 모양인지는 모릅니다. 부르는 쪽이 경로와 모양을 넘깁니다.
 * </pre>
 */
@AiTool
public class DocumentCheckTool {

	/** 한 번에 볼 수 있는 파일 수 */
	private static final int MAX_FILES = 20;
	/** 한 번에 확인할 수 있는 글 조각 수 */
	private static final int MAX_CHECKS = 50;
	/** 이보다 큰 파일은 읽지 않습니다(10MB) */
	private static final long MAX_FILE_BYTES = 10L * 1024 * 1024;
	/** 글 조각 하나의 글자 수 상한 */
	private static final int MAX_TEXT_CHARS = 20000;
	/** 한 ID의 위치를 파일마다 이만큼만 적습니다 */
	private static final int MAX_LINES_PER_ID = 3;
	/** 문제없는 ID는 이름만 이만큼 적습니다 */
	private static final int MAX_OK_IDS_LISTED = 200;

	@ReplaySafe(read = { "files" })
	@Tool(description = "같은 ID가 여러 문서에 빠짐없이 있는지 본다. pattern(정규식, 예: B-\\d+)에 맞는 ID를 파일마다 찾아, 어느 파일에 빠졌는지와 처음 나온 줄을 돌려준다. "
		+ "첫 번째 파일이 기준이다: 기준에 없는데 다른 파일에만 있는 ID도 따로 알린다(지어낸 ID일 수 있다). 요구 명세 → 영향도 → 설계 → 태스크아이템처럼 ID를 이어받는 문서를 맞춰 볼 때 쓴다.")
	public String compareIdsInFiles(
			@ToolParam(description = "볼 파일의 절대경로 목록. 첫 번째가 기준 문서") List<String> files,
			@ToolParam(description = "ID 모양의 정규식. 예: B-\\d+ , TASK-ITEM-\\d+") String pattern) {
		Pattern idPattern;
		try {
			idPattern = Pattern.compile(pattern == null ? "" : pattern);
		} catch (PatternSyntaxException e) {
			return "실패: pattern이 정규식이 아닙니다 - " + e.getDescription();
		}
		if (pattern == null || pattern.isBlank()) {
			return "실패: pattern이 비었습니다.";
		}
		if (files == null || files.isEmpty()) {
			return "실패: files가 비었습니다.";
		}
		if (files.size() > MAX_FILES) {
			return "실패: 파일은 한 번에 " + MAX_FILES + "개까지 볼 수 있습니다.";
		}

		// 파일마다 ID → 나온 줄 번호들
		List<String> names = new ArrayList<String>();
		List<Map<String, List<Integer>>> found = new ArrayList<Map<String, List<Integer>>>();
		StringBuilder unreadable = new StringBuilder();
		Set<String> allIds = new LinkedHashSet<String>();
		for (String path : files) {
			String text = readText(path);
			names.add(nameOf(path));
			Map<String, List<Integer>> ids = new LinkedHashMap<String, List<Integer>>();
			if (text == null) {
				unreadable.append("- ").append(path).append(": 읽을 수 없습니다(없거나 너무 큽니다)\n");
				found.add(null);
				continue;
			}
			String[] lines = text.split("\r?\n", -1);
			for (int i = 0; i < lines.length; i++) {
				Matcher matcher = idPattern.matcher(lines[i]);
				while (matcher.find()) {
					String id = matcher.group();
					if (id.isEmpty()) {
						continue;
					}
					List<Integer> at = ids.get(id);
					if (at == null) {
						at = new ArrayList<Integer>();
						ids.put(id, at);
					}
					if (at.isEmpty() || at.get(at.size() - 1).intValue() != i + 1) {
						at.add(Integer.valueOf(i + 1));
					}
					allIds.add(id);
				}
			}
			found.add(ids);
		}

		Map<String, List<Integer>> base = found.get(0);
		StringBuilder missing = new StringBuilder();
		StringBuilder extra = new StringBuilder();
		List<String> complete = new ArrayList<String>();
		for (String id : allIds) {
			boolean inBase = base != null && base.containsKey(id);
			StringBuilder absent = new StringBuilder();
			StringBuilder present = new StringBuilder();
			for (int f = 0; f < found.size(); f++) {
				Map<String, List<Integer>> ids = found.get(f);
				if (ids == null) {
					continue;
				}
				List<Integer> at = ids.get(id);
				if (at == null) {
					absent.append(absent.length() == 0 ? "" : ", ").append(names.get(f));
				} else {
					present.append(present.length() == 0 ? "" : ", ").append(names.get(f)).append(":").append(linesOf(at));
				}
			}
			if (!inBase) {
				extra.append("- ").append(id).append(": ").append(present).append("\n");
			} else if (absent.length() > 0) {
				missing.append("- ").append(id).append(": ").append(absent).append("에 없음 (있는 곳: ").append(present).append(")\n");
			} else {
				complete.add(id);
			}
		}

		StringBuilder answer = new StringBuilder();
		answer.append("ID ").append(allIds.size()).append("개, 파일 ").append(files.size()).append("개 (기준: ").append(names.get(0)).append(")\n");
		if (unreadable.length() > 0) {
			answer.append("\n[읽지 못한 파일]\n").append(unreadable);
		}
		answer.append("\n[기준에는 있는데 다른 파일에 빠진 ID]\n").append(missing.length() == 0 ? "없음\n" : missing);
		answer.append("\n[기준에 없는데 다른 파일에만 있는 ID]\n").append(extra.length() == 0 ? "없음\n" : extra);
		answer.append("\n[모든 파일에 있는 ID] ").append(complete.size()).append("개");
		if (!complete.isEmpty()) {
			List<String> shown = complete.size() > MAX_OK_IDS_LISTED ? complete.subList(0, MAX_OK_IDS_LISTED) : complete;
			answer.append(": ").append(String.join(", ", shown)).append(complete.size() > shown.size() ? " …" : "");
		}
		return answer.append("\n").toString();
	}

	@ReplaySafe(read = { "checks" })
	@Tool(description = "글 조각이 파일에 그대로 있는지 센다. 항목마다 {path, text}를 주면 정확히 몇 곳에 있는지와 그 줄 번호를 돌려준다. "
		+ "정확히 같은 곳이 없으면 공백·들여쓰기만 다른 곳이 있는지도 본다. 문서에 옮겨 적은 '변경 전'이나 '현재 코드'가 실제 소스에 있는지, "
		+ "한 곳으로 정해지는지(두 곳 이상이면 고칠 곳을 특정하지 못한다) 확인할 때 쓴다. 줄바꿈 모양(CRLF/LF)과 앞뒤 빈 줄은 따지지 않는다.")
	public String checkTextsInFiles(
			@ToolParam(description = "확인할 항목 목록. 항목마다 {path: 파일 절대경로, text: 찾을 글(여러 줄 가능)}") List<Object> checks) {
		if (checks == null || checks.isEmpty()) {
			return "실패: checks가 비었습니다.";
		}
		if (checks.size() > MAX_CHECKS) {
			return "실패: 한 번에 " + MAX_CHECKS + "개까지 확인할 수 있습니다.";
		}
		StringBuilder answer = new StringBuilder();
		int exactOne = 0;
		int problems = 0;
		for (int i = 0; i < checks.size(); i++) {
			String path = null;
			String text = null;
			if (checks.get(i) instanceof Map<?, ?> item) {
				path = item.get("path") == null ? null : String.valueOf(item.get("path"));
				text = item.get("text") == null ? null : String.valueOf(item.get("text"));
			}
			answer.append(i + 1).append(") ").append(path == null ? "(경로 없음)" : path).append(": ");
			String result = this.checkOne(path, text);
			if (result.startsWith("정확히 1곳")) {
				exactOne++;
			} else {
				problems++;
			}
			answer.append(result).append("\n");
		}
		return "확인 " + checks.size() + "건: 한 곳에 그대로 있음 " + exactOne + "건, 문제 " + problems + "건\n" + answer;
	}

	/** diffFiles 결과의 route 값입니다. */
	public static final String DIFF_SAME = "same";
	public static final String DIFF_CHANGED = "changed";
	public static final String DIFF_UNKNOWN = "unknown";

	/** diffFiles가 돌려줄 diff 글의 최대 글자 수입니다. 넘으면 자르고 그렇다고 적습니다. */
	static final int MAX_DIFF_CHARS = 30000;

	/**
	 * <pre>
	 * 짝마다 before(기준으로 삼았던 사본)와 after(지금 문서)를 줄 단위로 비교해 {route, changed, missing, text, message, warning}을 돌려줍니다.
	 *   route: same(모두 같음) | changed(하나라도 다름) | unknown(before나 after를 읽지 못해 판단할 수 없음)
	 *   text: 바뀐 짝마다 "===== 이름" 머리와 unified diff(-지난 줄, +지금 줄)
	 *   items: 같은 차이를 고칠 항목 목록으로 적은 글(RowChanges). 표의 줄은 첫 칸(ID)으로 짝지어 바뀐 칸만 "전 → 후"로 적습니다.
	 *     LLM에게 맞추라고 넘길 때는 이것을 씁니다. diff를 주면 어느 칸이 바뀌었는지부터 다시 따지느라 생각이 길어집니다.
	 *   warning: route가 unknown일 때만 message와 같고 나머지는 빈 글자(승인 화면 안내처럼 문제가 있을 때만 보일 곳에 쓴다)
	 *
	 * 왜 필요한가:
	 * 앞 문서가 바뀐 뒤 뒤 문서를 맞추는 일을 "두 문서 전체를 대조해 어긋난 곳을 찾아라"로 LLM에 맡기면 끝이 없습니다.
	 * 하나를 고쳐도 "더 있나?"를 다시 봐야 해서, 2026-12-10 실행 cded406c에서는 추론만 6만 토큰을 쓰고 맴돌다 네 번 모두 실패했습니다.
	 * 바뀐 곳은 계산하면 하나로 정해지므로 이 Tool이 구하고, LLM은 그 목록에 걸린 곳만 고칩니다.
	 *
	 * ignoreSections에 적은 제목의 절(그 제목 줄부터 같은 수준 이상의 다음 제목 전까지)은 비교에서 뺍니다.
	 * 수정 이력처럼 내용은 그대로인데 줄만 늘어나는 절 때문에 "바뀜"으로 보지 않게 하려는 것입니다.
	 * 제목은 '#'과 꾸밈(**, `)과 공백을 떼고 견줍니다.
	 * 다르거나 읽지 못해도 Tool은 성공입니다. 그 결과로 어디로 갈지는 Workflow가 route로 정합니다.
	 *
	 * YAML 예:
	 *   tool: diffFiles
	 *   with:
	 *     pairs:
	 *       - { label: 요구 명세, before: "${input}/basis/01.md", after: "${input}/01.md" }
	 *     ignoreSections: [ 수정 이력 ]
	 *   save: specDiff        # 다음 step에서 ${state.specDiff.route}로 길을 나눈다
	 * </pre>
	 */
	@ReplaySafe(read = { "pairs" })
	@Tool(description = "짝마다 before(기준 사본)와 after(지금 문서)를 줄 단위로 비교해 {route(same|changed|unknown), changed(바뀐 짝 이름), missing(읽지 못한 경로), text(unified diff), items(바뀐 항목 목록. 표는 바뀐 칸만), message, warning(unknown일 때만 채움)}을 돌려준다. "
		+ "ignoreSections에 적은 제목의 절은 비교에서 뺀다. 뒤 문서를 앞 문서에 맞출 때 앞 문서에서 바뀐 곳만 알아내려고 쓴다.")
	public Map<String, Object> diffFiles(
			@ToolParam(description = "비교할 짝 목록. 항목마다 {before: 기준 사본의 절대경로, after: 지금 문서의 절대경로, label: 결과에 보일 이름(없으면 after 파일 이름)}") List<Object> pairs,
			@ToolParam(required = false, description = "비교에서 뺄 절의 제목들. 예: 수정 이력") List<String> ignoreSections) {
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		List<String> changed = new ArrayList<String>();
		List<String> missing = new ArrayList<String>();
		StringBuilder text = new StringBuilder();
		StringBuilder items = new StringBuilder();
		if (pairs == null || pairs.isEmpty()) {
			missing.add("(pairs가 비었습니다)");
		} else {
			for (Object pair : pairs) {
				String before = null;
				String after = null;
				String label = null;
				if (pair instanceof Map<?, ?> item) {
					before = item.get("before") == null ? null : String.valueOf(item.get("before"));
					after = item.get("after") == null ? null : String.valueOf(item.get("after"));
					label = item.get("label") == null ? null : String.valueOf(item.get("label"));
				}
				if (label == null || label.isBlank()) {
					label = nameOf(after);
				}
				String beforeText = readText(before);
				String afterText = readText(after);
				if (beforeText == null) {
					missing.add(before == null ? "(" + label + "의 before 없음)" : before.trim());
				}
				if (afterText == null) {
					missing.add(after == null ? "(" + label + "의 after 없음)" : after.trim());
				}
				if (beforeText == null || afterText == null) {
					continue;
				}
				String beforeKept = withoutSections(beforeText, ignoreSections);
				String afterKept = withoutSections(afterText, ignoreSections);
				String diff = LineDiff.diff(beforeKept, afterKept);
				if (!diff.isEmpty()) {
					changed.add(label);
					text.append("===== ").append(label).append('\n').append(diff);
					String rows = RowChanges.list(beforeKept, afterKept);
					items.append("===== ").append(label).append('\n').append(rows.isEmpty() ? diff : rows);
				}
			}
		}
		cut(text);
		cut(items);
		String route;
		String message;
		if (!missing.isEmpty()) {
			route = DIFF_UNKNOWN;
			message = "기준 사본이나 지금 문서를 읽지 못해 무엇이 바뀌었는지 알 수 없습니다: " + String.join(", ", missing);
		} else if (!changed.isEmpty()) {
			route = DIFF_CHANGED;
			message = "바뀐 문서: " + String.join(", ", changed);
		} else {
			route = DIFF_SAME;
			message = "기준 사본과 지금 문서가 같습니다.";
		}
		result.put("route", route);
		result.put("changed", changed);
		result.put("missing", missing);
		result.put("text", text.toString());
		result.put("items", items.toString());
		result.put("message", message);
		result.put("warning", DIFF_UNKNOWN.equals(route) ? message : "");
		return result;
	}

	private static void cut(StringBuilder text) {
		if (text.length() > MAX_DIFF_CHARS) {
			text.setLength(MAX_DIFF_CHARS);
			text.append("\n...(바뀐 곳이 많아 ").append(MAX_DIFF_CHARS).append("자에서 잘랐습니다. 나머지는 파일을 직접 읽어 보십시오)\n");
		}
	}

	/** ignoreSections에 적은 제목의 절을 뺀 글입니다. 제목은 '#'과 꾸밈과 공백을 떼고 견줍니다. */
	static String withoutSections(String text, List<String> ignoreSections) {
		if (ignoreSections == null || ignoreSections.isEmpty()) {
			return text;
		}
		Set<String> ignored = new LinkedHashSet<String>();
		for (String section : ignoreSections) {
			if (section != null && !plainHeading(section).isEmpty()) {
				ignored.add(plainHeading(section));
			}
		}
		StringBuilder kept = new StringBuilder();
		int skipLevel = 0;
		for (String line : text.split("\r?\n", -1)) {
			int level = headingLevel(line);
			if (skipLevel > 0 && level > 0 && level <= skipLevel) {
				skipLevel = 0;
			}
			if (skipLevel == 0 && level > 0 && ignored.contains(plainHeading(line))) {
				skipLevel = level;
			}
			if (skipLevel == 0) {
				kept.append(line).append('\n');
			}
		}
		return kept.toString();
	}

	/** 마크다운 제목 줄이면 '#'의 개수, 아니면 0입니다. */
	private static int headingLevel(String line) {
		int level = 0;
		while (level < line.length() && line.charAt(level) == '#') {
			level++;
		}
		if (level == 0 || level > 6 || level >= line.length() || line.charAt(level) != ' ') {
			return 0;
		}
		return level;
	}

	/** 제목에서 '#', 꾸밈(**, `), 공백을 뗀 글입니다. */
	private static String plainHeading(String heading) {
		String value = heading.trim();
		int start = 0;
		while (start < value.length() && value.charAt(start) == '#') {
			start++;
		}
		return value.substring(start).replace("**", "").replace("`", "").replaceAll("\\s+", "");
	}

	private String checkOne(String path, String text) {
		if (path == null || path.isBlank()) {
			return "경로(path)가 없습니다.";
		}
		if (text == null || text.isBlank()) {
			return "찾을 글(text)이 없습니다.";
		}
		if (text.length() > MAX_TEXT_CHARS) {
			return "찾을 글이 너무 깁니다(" + MAX_TEXT_CHARS + "자까지). 바꿀 곳 앞뒤만 넘기십시오.";
		}
		String content = readText(path);
		if (content == null) {
			return "파일이 없거나 너무 커서 읽지 못했습니다.";
		}
		String body = content.replace("\r\n", "\n");
		String wanted = trimBlankLines(text.replace("\r\n", "\n"));
		List<Integer> exact = new ArrayList<Integer>();
		int from = 0;
		while (true) {
			int at = body.indexOf(wanted, from);
			if (at < 0) {
				break;
			}
			exact.add(Integer.valueOf(lineAt(body, at)));
			from = at + 1;
		}
		if (exact.size() == 1) {
			return "정확히 1곳 (" + exact.get(0) + "줄)";
		}
		if (exact.size() > 1) {
			return exact.size() + "곳에 있음 (" + linesOf(exact) + "줄) - 한 곳으로 정해지지 않습니다. 앞뒤 줄을 더 넣어야 합니다.";
		}
		List<Integer> loose = this.looseMatches(body, wanted);
		if (!loose.isEmpty()) {
			return "그대로는 없음. 공백·들여쓰기만 다른 곳 " + loose.size() + "곳 (" + linesOf(loose) + "줄)";
		}
		String first = firstNonBlankLine(wanted);
		List<Integer> firstLine = this.looseMatches(body, first);
		if (!firstLine.isEmpty() && !first.equals(wanted)) {
			return "없음. 첫 줄만 맞는 곳 " + firstLine.size() + "곳 (" + linesOf(firstLine) + "줄) - 그 아래 내용이 다릅니다.";
		}
		return "없음.";
	}

	/** 줄마다 앞뒤 공백을 지우고 연속 공백을 하나로 모아 비교했을 때 맞는 곳의 시작 줄 번호들 */
	private List<Integer> looseMatches(String body, String wanted) {
		List<Integer> result = new ArrayList<Integer>();
		String[] lines = body.split("\n", -1);
		List<String> target = new ArrayList<String>();
		for (String line : wanted.split("\n", -1)) {
			target.add(squeeze(line));
		}
		if (target.isEmpty()) {
			return result;
		}
		for (int i = 0; i + target.size() <= lines.length; i++) {
			boolean same = true;
			for (int j = 0; j < target.size(); j++) {
				if (!squeeze(lines[i + j]).equals(target.get(j))) {
					same = false;
					break;
				}
			}
			if (same) {
				result.add(Integer.valueOf(i + 1));
			}
		}
		return result;
	}

	private static String squeeze(String line) {
		return line.trim().replaceAll("\\s+", " ");
	}

	private static String trimBlankLines(String text) {
		String[] lines = text.split("\n", -1);
		int start = 0;
		int end = lines.length - 1;
		while (start <= end && lines[start].trim().isEmpty()) {
			start++;
		}
		while (end >= start && lines[end].trim().isEmpty()) {
			end--;
		}
		StringBuilder result = new StringBuilder();
		for (int i = start; i <= end; i++) {
			result.append(i == start ? "" : "\n").append(lines[i]);
		}
		return result.toString();
	}

	private static String firstNonBlankLine(String text) {
		for (String line : text.split("\n", -1)) {
			if (!line.trim().isEmpty()) {
				return line;
			}
		}
		return text;
	}

	/** 글자 위치가 몇 번째 줄인지(1부터) */
	private static int lineAt(String body, int index) {
		int line = 1;
		for (int i = 0; i < index; i++) {
			if (body.charAt(i) == '\n') {
				line++;
			}
		}
		return line;
	}

	private static String linesOf(List<Integer> lines) {
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < lines.size() && i < MAX_LINES_PER_ID; i++) {
			text.append(i == 0 ? "" : ",").append(lines.get(i));
		}
		if (lines.size() > MAX_LINES_PER_ID) {
			text.append(" 외 ").append(lines.size() - MAX_LINES_PER_ID).append("곳");
		}
		return text.toString();
	}

	private static String nameOf(String path) {
		if (path == null) {
			return "(경로 없음)";
		}
		return new File(path.trim()).getName();
	}

	/** 파일 내용. 없거나 너무 크거나 읽지 못하면 null */
	private static String readText(String path) {
		if (path == null || path.isBlank()) {
			return null;
		}
		File file = new File(path.trim());
		if (!file.isFile() || file.length() > MAX_FILE_BYTES) {
			return null;
		}
		try {
			byte[] bytes = Files.readAllBytes(file.toPath());
			return new String(bytes, FileTool.charsetOf(bytes));
		} catch (IOException e) {
			return null;
		}
	}

}
