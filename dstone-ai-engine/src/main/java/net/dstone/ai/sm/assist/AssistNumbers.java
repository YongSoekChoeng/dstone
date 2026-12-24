package net.dstone.ai.sm.assist;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.dstone.ai.sm.common.SmSettings;
import net.dstone.ai.tools.file.FileTool;

/**
 * <pre>
 * 문서에 번호로 보이는 목록(설정 item-numbers)을 사람에게 보이는 말로 바꿉니다.
 * 저장과 반영은 항목 id로 하고, 화면으로 보내는 글에서만 id를 '지금 문서의 N번 줄'로 바꿉니다.
 * 글자가 하나도 없는 id(1, 2 …)는 본문의 다른 숫자와 구별할 수 없어 바꾸지 않습니다.
 * </pre>
 */
final class AssistNumbers {

	/** 거절 안내에 번호를 하나씩 적는 최대 수 */
	private static final int LISTED = 3;
	/** 제안에서 반영할 때 쓰는 칸. 글을 바꾸면 안 됩니다 */
	private static final Set<String> STORED = Set.of("document", "list", "key", "item", "remove", "afterKey", "state");
	/** 바꿔 넣는 말은 모두 '줄'로 끝나므로 뒤에 붙은 조사를 받침에 맞춥니다 */
	private static final Map<String, String> PARTICLES = Map.of("를", "을", "는", "은", "가", "이", "와", "과");
	private static final Pattern LETTER = Pattern.compile("\\p{L}");

	private AssistNumbers() {
	}

	/** remove 항목을 다른 항목이 ref 칸으로 가리키면 지금 번호로 적은 거절 안내, 아니면 null */
	static String blockedRemove(List<Map<String, Object>> items, String key, SmSettings.ItemNumber number, String remove) {
		if (number.ref() == null || number.ref().isEmpty()) {
			return null;
		}
		String target = null;
		List<String> users = new ArrayList<String>();
		for (Map<String, Object> item : items) {
			if (remove.equals(String.valueOf(item.get(key)))) {
				target = String.valueOf(item.get(number.field()));
			} else if (Arrays.asList(String.valueOf(item.get(number.ref())).replace("[", "").replace("]", "").split("[,\\s]+")).contains(remove)) {
				users.add(item.get(number.field()) + "번");
			}
		}
		if (target == null || users.isEmpty()) {
			return null;
		}
		String who = users.size() <= LISTED ? String.join(", ", users) + " 줄"
			: String.join(", ", users.subList(0, LISTED)) + " 등 " + users.size() + "개 줄";
		return target + "번 줄은 " + who + "이 앞 줄로 쓰고 있어 뺄 수 없습니다. 그 줄들을 먼저 고쳐 달라고 해 주세요.";
	}

	/** document 원본의 number 목록에 대한 대화와 제안을 지금 목록(items)의 번호로 바꿔 놓습니다. */
	static void show(List<Map<String, Object>> messages, String document, SmSettings.ItemNumber number, List<Map<String, Object>> items) {
		Map<String, String> labels = new LinkedHashMap<String, String>();
		for (Map<String, Object> item : items) {
			labels.put(String.valueOf(item.get("id")), item.get(number.field()) + "번 줄");
		}
		// 아직 문서에 없는 id: 새로 넣자는 항목이거나 이미 뺀 항목입니다
		for (Map<String, Object> proposal : proposals(messages, document, number)) {
			String remove = text(proposal.get("remove"));
			if (!remove.isEmpty()) {
				labels.putIfAbsent(remove, "뺀 줄");
			} else if (proposal.get("item") instanceof Map<?, ?> item) {
				labels.putIfAbsent(text(item.get(key(proposal))), "새 줄");
			}
		}
		Set<String> ids = new LinkedHashSet<String>();
		for (String id : labels.keySet()) {
			if (LETTER.matcher(id).find()) {
				ids.add(Pattern.quote(id));
			}
		}
		if (ids.isEmpty()) {
			return;
		}
		String any = "(" + String.join("|", ids) + ")";
		// "2번 줄(S02)"처럼 번호에 덧붙인 id는 지우고, 나머지 id는 번호로 바꿉니다
		Pattern repeated = Pattern.compile("(?<=줄)\\s*\\(" + any + "\\)");
		Pattern single = Pattern.compile("(?<![A-Za-z0-9_-])" + any + "(?![A-Za-z0-9_-])(를|는|가|와)?");
		for (Map<String, Object> proposal : proposals(messages, document, number)) {
			card(proposal, number, labels);
		}
		for (Map<String, Object> message : messages) {
			if (!"assistant".equals(message.get("role"))) {
				continue;
			}
			message.put("body", replace(message.get("body"), repeated, single, labels));
			message.put("detail", replace(message.get("detail"), repeated, single, labels));
		}
	}

	/** 제안 카드의 '지금'과 '바꾼 뒤'. id와 번호 칸은 빼고, 어느 줄을 어떻게 하는지 첫 줄에 적습니다. */
	private static void card(Map<String, Object> proposal, SmSettings.ItemNumber number, Map<String, String> labels) {
		String remove = text(proposal.get("remove"));
		Set<String> hidden = new LinkedHashSet<String>();
		hidden.add(key(proposal));
		hidden.add(number.field());
		if (number.hidden() != null) {
			hidden.addAll(number.hidden());
		}
		String before = text(proposal.get("before"));
		if (!remove.isEmpty()) {
			String label = labels.getOrDefault(remove, remove);
			proposal.put("before", label + "\n" + without(before, hidden));
			proposal.put("after", label + " 빼기");
			return;
		}
		if (!(proposal.get("item") instanceof Map<?, ?> item)) {
			return;
		}
		String label = labels.getOrDefault(text(item.get(key(proposal))), "새 줄");
		String afterKey = text(proposal.get("afterKey"));
		String place = afterKey.isEmpty() ? "" : FileTool.FIRST_PLACE.equals(afterKey) ? "맨 앞" : labels.getOrDefault(afterKey, afterKey) + " 뒤";
		boolean added = "(새 항목)".equals(before);
		String head = added ? (place.isEmpty() ? "맨 뒤" : place) + "에 새 줄" : place.isEmpty() ? label : label + "을 " + place + "로 옮김";
		if (!added) {
			proposal.put("before", label + "\n" + without(before, hidden));
		}
		// 자리 안내는 첫 줄에 적었으므로 끝의 것은 뺍니다
		String after = text(proposal.get("after")).replaceAll("\\n\\(자리: [^\\n]*\\)$", "");
		proposal.put("after", head + "\n" + without(after, hidden));
	}

	private static String without(String lines, Set<String> fields) {
		List<String> kept = new ArrayList<String>();
		for (String line : lines.split("\n")) {
			int colon = line.indexOf(": ");
			if (colon < 0 || !fields.contains(line.substring(0, colon))) {
				kept.add(line);
			}
		}
		return String.join("\n", kept);
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> proposals(List<Map<String, Object>> messages, String document, SmSettings.ItemNumber number) {
		List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
		for (Map<String, Object> message : messages) {
			if (message.get("detail") instanceof Map<?, ?> detail && detail.get("proposals") instanceof List<?> list) {
				for (Object one : list) {
					if (one instanceof Map<?, ?> proposal && document.equals(proposal.get("document")) && number.list().equals(proposal.get("list"))) {
						result.add((Map<String, Object>) proposal);
					}
				}
			}
		}
		return result;
	}

	/** 글은 id를 바꾸고, 목록과 묶음은 안쪽까지 바꿉니다. 반영에 쓰는 칸은 그대로 둡니다. */
	private static Object replace(Object value, Pattern repeated, Pattern single, Map<String, String> labels) {
		if (value instanceof String string) {
			Matcher matcher = single.matcher(repeated.matcher(string).replaceAll(""));
			StringBuilder result = new StringBuilder();
			while (matcher.find()) {
				String particle = matcher.group(2) == null ? "" : PARTICLES.get(matcher.group(2));
				matcher.appendReplacement(result, Matcher.quoteReplacement(labels.get(matcher.group(1)) + particle));
			}
			matcher.appendTail(result);
			return result.toString();
		}
		if (value instanceof List<?> list) {
			List<Object> result = new ArrayList<Object>();
			for (Object one : list) {
				result.add(replace(one, repeated, single, labels));
			}
			return result;
		}
		if (value instanceof Map<?, ?> map) {
			@SuppressWarnings("unchecked")
			Map<String, Object> target = (Map<String, Object>) map;
			for (Map.Entry<String, Object> entry : target.entrySet()) {
				if (!STORED.contains(entry.getKey())) {
					entry.setValue(replace(entry.getValue(), repeated, single, labels));
				}
			}
		}
		return value;
	}

	private static String key(Map<String, Object> proposal) {
		String key = text(proposal.get("key"));
		return key.isEmpty() ? "id" : key;
	}

	private static String text(Object value) {
		return value == null ? "" : String.valueOf(value).trim();
	}

}
