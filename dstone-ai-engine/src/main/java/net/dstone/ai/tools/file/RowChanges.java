package net.dstone.ai.tools.file;

import java.util.ArrayList;
import java.util.List;

/**
 * <pre>
 * 마크다운 문서 두 개의 차이를 "고칠 항목 목록"으로 적습니다.
 *   - 표의 줄: 같은 절에서 첫 칸(ID)이 같은 줄끼리 짝지어 바뀐 칸만 '칸 이름: 전 → 후'로 적습니다. 짝이 없으면 '새로 생김'이나 '없어짐'입니다.
 *   - 그 밖의 줄: '지난 줄'과 '지금 줄'로 적습니다.
 * 내용이 같고 자리만 바뀐 줄은 적지 않습니다.
 *
 * 왜 필요한가: unified diff는 긴 표 줄을 통째로 두 번 보여 주고 바뀌지 않은 앞뒤 줄도 섞습니다.
 * 받은 LLM이 무엇이 바뀌었는지부터 다시 따지다 출력 한도까지 맴돌았습니다(2026-12-20 실행 bdc3c189).
 * </pre>
 */
final class RowChanges {

	/** 문서의 줄 하나입니다. 표의 줄이면 cells와 header가 있습니다. */
	private static final class Line {
		String section = "";
		String text;
		List<String> cells;
		List<String> header;
	}

	private RowChanges() {
	}

	/**
	 * 바뀐 항목 목록입니다. 적을 것이 없으면(자리만 바뀜) 빈 글자입니다.
	 *
	 * @param before 지난 내용
	 * @param after  지금 내용
	 */
	static String list(String before, String after) {
		List<Line> gone = read(before);
		List<Line> added = read(after);
		// 똑같은 줄부터 서로 지운다. 같은 ID의 줄이 여럿이어도 바뀐 줄끼리만 짝이 된다
		for (int i = gone.size() - 1; i >= 0; i--) {
			int same = indexOf(added, gone.get(i), false);
			if (same >= 0) {
				gone.remove(i);
				added.remove(same);
			}
		}
		StringBuilder out = new StringBuilder();
		for (Line line : added) {
			int pair = line.cells == null ? -1 : indexOf(gone, line, true);
			if (pair >= 0) {
				changed(out, gone.remove(pair), line);
			} else {
				one(out, line, line.cells == null ? "지금 줄" : "새로 생김");
			}
		}
		for (Line line : gone) {
			one(out, line, line.cells == null ? "지난 줄(없어짐)" : "없어짐");
		}
		return out.toString();
	}

	/** 같은 절에서 byId면 첫 칸이 같은 표의 줄, 아니면 글이 똑같은 줄의 자리입니다. 없으면 -1입니다. */
	private static int indexOf(List<Line> lines, Line wanted, boolean byId) {
		for (int i = 0; i < lines.size(); i++) {
			Line line = lines.get(i);
			if (!line.section.equals(wanted.section)) {
				continue;
			}
			if (byId ? line.cells != null && line.header.equals(wanted.header) && line.cells.get(0).equals(wanted.cells.get(0))
					: line.text.equals(wanted.text)) {
				return i;
			}
		}
		return -1;
	}

	private static void changed(StringBuilder out, Line before, Line after) {
		out.append("- [").append(after.section).append("] ").append(after.cells.get(0)).append('\n');
		for (int i = 1; i < Math.max(before.cells.size(), after.cells.size()); i++) {
			String was = i < before.cells.size() ? before.cells.get(i) : "";
			String now = i < after.cells.size() ? after.cells.get(i) : "";
			if (!was.equals(now)) {
				String name = i < after.header.size() ? after.header.get(i) : (i + 1) + "번째 칸";
				out.append("  - ").append(name).append(": ").append(was.isEmpty() ? "(빈칸)" : was)
					.append(" → ").append(now.isEmpty() ? "(빈칸)" : now).append('\n');
			}
		}
	}

	private static void one(StringBuilder out, Line line, String what) {
		out.append("- [").append(line.section).append("] ").append(what).append(": ").append(line.text).append('\n');
	}

	/** 빈 줄과 표의 구분 줄(|---|)은 뺍니다. 표의 머리줄은 보통 줄로 둡니다(칸이 늘거나 이름이 바뀐 것도 보이게). */
	private static List<Line> read(String text) {
		List<Line> lines = new ArrayList<Line>();
		String section = "";
		List<String> header = null;
		for (String raw : text.split("\r?\n", -1)) {
			String trimmed = raw.trim();
			boolean row = trimmed.startsWith("|");
			if (!row) {
				header = null;
			}
			if (trimmed.isEmpty() || trimmed.matches("\\|[\\s:|-]+")) {
				continue;
			}
			Line line = new Line();
			if (trimmed.matches("#{1,6} .*")) {
				section = trimmed.replaceFirst("^#+\\s*", "");
			} else if (row && header == null) {
				header = cells(trimmed);
			} else if (row) {
				line.cells = cells(trimmed);
				line.header = header;
			}
			line.section = section;
			line.text = raw.stripTrailing();
			lines.add(line);
		}
		return lines;
	}

	private static List<String> cells(String row) {
		String body = row.substring(1);
		if (body.endsWith("|") && !body.endsWith("\\|")) {
			body = body.substring(0, body.length() - 1);
		}
		List<String> cells = new ArrayList<String>();
		for (String cell : body.split("(?<!\\\\)\\|", -1)) {
			cells.add(cell.trim());
		}
		return cells;
	}

}
