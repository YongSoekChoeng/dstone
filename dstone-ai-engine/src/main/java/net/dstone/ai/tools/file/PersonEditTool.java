package net.dstone.ai.tools.file;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;

/**
 * <pre>
 * 사람이 직접 고친 줄을 알아내고, 그 뒤에 그 줄이 없어지거나 지운 줄이 다시 생겼는지 봅니다.
 * AI가 이어서 고치는 파일에 사람이 손댄 곳이 있을 때, AI에게 미리 알려 주고 바뀐 것은 사람에게 보이려는 것입니다.
 *
 * 기록 폴더의 모양 (승인 화면의 [로컬에서 고친 것 올리기]가 만든다. 승인 step의 approval.deliverable.uploads)
 *   0001/before/상대경로   올리기 전 내용. 새로 만든 파일이면 없다
 *   0001/after/상대경로    올린 내용
 *   0002/...               다음에 올린 것
 * </pre>
 */
@AiTool(stepOnly = true)
public class PersonEditTool {

	public static final String BEFORE = "before";
	public static final String AFTER = "after";

	/** diff 글 전체의 상한(글자 수)입니다. */
	private static final int MAX_DIFF_CHARS = 30000;
	/** 바뀐 줄을 이 개수까지만 적습니다. */
	private static final int MAX_LISTED = 30;

	/** 한 파일에서 사람이 넣은 줄과 지운 줄, 마지막으로 올린 내용입니다. */
	private static final class Edits {
		Set<String> added = new LinkedHashSet<String>();
		Set<String> removed = new LinkedHashSet<String>();
		Map<String, Integer> last;
		int lastRecord;
	}

	/** 다음 기록을 담을 폴더를 만들어 돌려줍니다. */
	public static Path nextRecord(Path recordDir) throws IOException {
		Files.createDirectories(recordDir);
		int next = 1;
		for (Path one : records(recordDir)) {
			next = Math.max(next, Integer.parseInt(one.getFileName().toString()) + 1);
		}
		return Files.createDirectory(recordDir.resolve(String.format("%04d", Integer.valueOf(next))));
	}

	/**
	 * <pre>
	 * {route: none|kept|changed, count, files, diff, lost}를 돌려줍니다.
	 *   count  지금까지 올린 횟수
	 *   files  사람이 고친 파일(상대경로)
	 *   diff   사람이 고친 줄. 올린 차례대로다
	 *   lost   그 뒤에 달라진 줄. "파일: 직접 넣은 줄이 없어짐 - 줄" 또는 "파일: 직접 지운 줄이 다시 생김 - 줄"
	 * lost는 previousDir(이번 작업을 시작할 때의 사본)과 지금을 견줍니다. 그래서 이미 알린 것을 회차마다 되풀이하지 않습니다.
	 * 사본을 만든 뒤에 올린 파일(기록 번호가 seen보다 큰 것)은 올린 내용과 견줍니다.
	 * 줄은 앞뒤 빈칸을 떼고 견주고, 글자나 숫자가 없는 줄(괄호만 있는 줄 등)은 보지 않습니다.
	 *
	 * YAML 예
	 *   tool: personEdits
	 *   with: { recordDir: "${input}/uploads", currentDir: "${input}/work", previousDir: "${input}/work-before", seen: "${state.personBefore.count:0}" }
	 *   save: personEdits
	 * </pre>
	 */
	@ReplaySafe(read = { "recordDir", "currentDir", "previousDir" })
	@Tool(description = "사람이 올린 기록(recordDir)에서 사람이 고친 줄을 모으고, 지금 폴더(currentDir)에서 그 줄이 달라졌는지 본다. {route: none|kept|changed, count, files, diff, lost}를 돌려준다.")
	public Map<String, Object> personEdits(
			@ToolParam(description = "사람이 올린 기록 폴더의 절대경로. 없어도 된다") String recordDir,
			@ToolParam(description = "지금 결과 폴더의 절대경로") String currentDir,
			@ToolParam(required = false, description = "이번 작업을 시작할 때의 사본 폴더. 비우면 lost를 보지 않는다") String previousDir,
			@ToolParam(required = false, description = "사본을 만들 때까지 올린 횟수(그때의 count)") Integer seen) {
		if (recordDir == null || recordDir.isBlank() || currentDir == null || currentDir.isBlank()) {
			return failure("recordDir와 currentDir가 필요합니다.");
		}
		try {
			Map<String, Edits> all = new TreeMap<String, Edits>();
			StringBuilder diff = new StringBuilder();
			int count = 0;
			for (Path record : records(Path.of(recordDir.strip()))) {
				count = Integer.parseInt(record.getFileName().toString());
				this.read(record, count, all, diff);
			}
			List<String> lost = new ArrayList<String>();
			if (previousDir != null && !previousDir.isBlank()) {
				for (Map.Entry<String, Edits> entry : all.entrySet()) {
					boolean newer = entry.getValue().lastRecord > (seen == null ? 0 : seen.intValue());
					Map<String, Integer> before = newer ? entry.getValue().last : countsOf(Path.of(previousDir.strip()).resolve(entry.getKey()));
					compare(entry.getKey(), entry.getValue(), before, countsOf(Path.of(currentDir.strip()).resolve(entry.getKey())), lost);
				}
			}
			if (lost.size() > MAX_LISTED) {
				int more = lost.size() - MAX_LISTED;
				lost = new ArrayList<String>(lost.subList(0, MAX_LISTED));
				lost.add("그 밖에 " + more + "줄");
			}
			if (diff.length() > MAX_DIFF_CHARS) {
				diff.setLength(MAX_DIFF_CHARS);
				diff.append("\n...(길어서 ").append(MAX_DIFF_CHARS).append("자에서 잘랐습니다. 나머지는 기록 폴더를 직접 읽어 보십시오)\n");
			}
			Map<String, Object> result = new LinkedHashMap<String, Object>();
			result.put("route", all.isEmpty() ? "none" : lost.isEmpty() ? "kept" : "changed");
			result.put("count", Integer.valueOf(count));
			result.put("files", new ArrayList<String>(all.keySet()));
			result.put("diff", diff.toString());
			result.put("lost", lost);
			return result;
		} catch (IOException e) {
			return failure("사람이 고친 기록을 읽지 못했습니다: " + e.getMessage());
		}
	}

	/** 기록 하나를 읽어 파일마다 사람이 넣고 지운 줄을 더합니다. */
	private void read(Path record, int number, Map<String, Edits> all, StringBuilder diff) throws IOException {
		Path after = record.resolve(AFTER);
		if (!Files.isDirectory(after)) {
			return;
		}
		List<Path> files;
		try (Stream<Path> walk = Files.walk(after)) {
			files = new ArrayList<Path>(walk.sorted().toList());
		}
		for (Path file : files) {
			if (!Files.isRegularFile(file)) {
				continue;
			}
			String path = after.relativize(file).toString().replace('\\', '/');
			String now = textOf(file);
			String old = textOf(record.resolve(BEFORE).resolve(path));
			Edits edits = all.get(path);
			if (edits == null) {
				edits = new Edits();
				all.put(path, edits);
			}
			Map<String, Integer> oldCounts = counts(old);
			edits.last = counts(now);
			edits.lastRecord = number;
			Set<String> lines = new LinkedHashSet<String>(oldCounts.keySet());
			lines.addAll(edits.last.keySet());
			for (String line : lines) {
				int change = countOf(edits.last, line) - countOf(oldCounts, line);
				// 나중에 올린 것이 이긴다. 넣었던 줄을 사람이 다시 지웠으면 지운 줄이다
				if (change > 0) {
					edits.added.add(line);
					edits.removed.remove(line);
				} else if (change < 0) {
					edits.removed.add(line);
					edits.added.remove(line);
				}
			}
			if (diff.length() <= MAX_DIFF_CHARS) {
				diff.append("===== ").append(path).append('\n').append(LineDiff.diff(old, now));
			}
		}
	}

	private static void compare(String path, Edits edits, Map<String, Integer> before, Map<String, Integer> now, List<String> lost) {
		if (before == null) {
			return; // 견줄 사본이 없다(너무 크거나 글 파일이 아님)
		}
		Map<String, Integer> current = now == null ? new LinkedHashMap<String, Integer>() : now;
		for (String line : edits.added) {
			if (countOf(current, line) < countOf(before, line)) {
				lost.add(path + ": 직접 넣은 줄이 없어짐 - " + line);
			}
		}
		for (String line : edits.removed) {
			if (countOf(current, line) > countOf(before, line)) {
				lost.add(path + ": 직접 지운 줄이 다시 생김 - " + line);
			}
		}
	}

	/** 번호로 된 기록 폴더를 차례대로 줍니다. */
	private static List<Path> records(Path recordDir) throws IOException {
		Map<Integer, Path> found = new TreeMap<Integer, Path>();
		if (Files.isDirectory(recordDir)) {
			try (Stream<Path> children = Files.list(recordDir)) {
				for (Path child : children.toList()) {
					if (Files.isDirectory(child) && child.getFileName().toString().matches("\\d{1,9}")) {
						found.put(Integer.valueOf(child.getFileName().toString()), child);
					}
				}
			}
		}
		return new ArrayList<Path>(found.values());
	}

	private static String textOf(Path file) throws IOException {
		String text = Files.isRegularFile(file) ? new String(Files.readAllBytes(file), StandardCharsets.UTF_8) : "";
		// 그림 같은 파일은 줄로 견줄 수 없다
		return text.indexOf('\0') >= 0 ? "" : text;
	}

	private static Map<String, Integer> countsOf(Path file) throws IOException {
		return Files.isRegularFile(file) ? counts(textOf(file)) : null;
	}

	/** 앞뒤 빈칸을 뗀 줄마다 몇 번 나오는지 셉니다. */
	private static Map<String, Integer> counts(String text) {
		Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
		for (String raw : text.split("\\R")) {
			String line = raw.strip();
			if (hasWord(line)) {
				counts.put(line, Integer.valueOf(countOf(counts, line) + 1));
			}
		}
		return counts;
	}

	private static boolean hasWord(String line) {
		for (int i = 0; i < line.length(); i++) {
			if (Character.isLetterOrDigit(line.charAt(i))) {
				return true;
			}
		}
		return false;
	}

	private static int countOf(Map<String, Integer> counts, String line) {
		Integer count = counts.get(line);
		return count == null ? 0 : count.intValue();
	}

	private static Map<String, Object> failure(String message) {
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("success", Boolean.FALSE);
		result.put("message", message);
		return result;
	}

}
