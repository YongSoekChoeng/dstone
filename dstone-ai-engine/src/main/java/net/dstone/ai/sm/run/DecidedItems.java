package net.dstone.ai.sm.run;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <pre>
 * 승인에서 보낸 의견 글을 화면에 한 줄씩 보일 목록으로 나눕니다. 글을 고치거나 뜻을 가리지 않습니다.
 *
 * 글의 모양은 실행 화면(sm-run.js의 composeComment())이 만듭니다.
 *   [결정 필요 사항에 대한 답 - 문서]   질문마다 "- 질문" 줄과 "==>> 답" 줄
 *   [의견]                            사람이 적은 글. 답한 것이 없으면 이 머리말 없이 의견만 있습니다
 *
 * 줄마다 {question, text}입니다. question은 답일 때만 있습니다.
 * </pre>
 */
final class DecidedItems {

	private static final Pattern HEAD = Pattern.compile("^\\[(.+)\\]$");
	private static final String OPINION = "의견";
	private static final String ANSWERS = "결정 필요 사항에 대한 답";
	private static final String ANSWER = "==>>";
	private static final Pattern BULLET = Pattern.compile("^(?:[-*]|\\d+[.)])\\s+(.*)$");

	private DecidedItems() {
	}

	static List<Map<String, String>> of(String comment) {
		List<Map<String, String>> items = new ArrayList<Map<String, String>>();
		boolean answers = false;
		boolean skip = false;
		Map<String, String> current = null;
		for (String line : comment == null ? new String[0] : comment.split("\r?\n")) {
			Matcher head = HEAD.matcher(line.trim());
			if (head.matches() && line.equals(line.trim())) {
				String name = head.group(1);
				boolean opinion = OPINION.equals(name);
				answers = name.startsWith(ANSWERS);
				// 그 밖의 머리말("…읽고 확인함" 같은 표시)은 정한 내용이 아닙니다
				skip = !opinion && !answers;
				current = null;
				continue;
			}
			if (skip) {
				continue;
			}
			if (line.trim().isEmpty()) {
				// 빈 줄은 글머리표 없이 적은 문단을 나눕니다
				current = null;
				continue;
			}
			Matcher bullet = BULLET.matcher(line);
			if (answers) {
				if (bullet.matches()) {
					current = new LinkedHashMap<String, String>();
					current.put("question", bullet.group(1).trim());
					current.put("text", "");
					items.add(current);
				} else if (current != null) {
					String text = line.trim();
					add(current, text.startsWith(ANSWER) ? text.substring(ANSWER.length()).trim() : text);
				}
			} else if (bullet.matches() || current == null) {
				current = new LinkedHashMap<String, String>();
				current.put("text", bullet.matches() ? bullet.group(1).trim() : line.trim());
				items.add(current);
			} else {
				add(current, line.trim());
			}
		}
		return items;
	}

	private static void add(Map<String, String> item, String line) {
		String before = item.get("text");
		item.put("text", before.isEmpty() ? line : before + "\n" + line);
	}

}
