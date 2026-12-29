package net.dstone.ai.sm.assist;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.dstone.ai.sm.request.SmContent;

/**
 * <pre>
 * 도우미가 찾은 '요구와 지금 시스템이 부딪치는 곳'(clashes)을 다룹니다.
 *
 * 시스템이 지금 막거나 요구하는 것은 까닭이 있어 둔 것이라, 도우미는 그것을 푸는 쪽을 권하지 않습니다. 어느 쪽을 고칠지는 사람이 정합니다.
 * - 요청한 사람이 조건을 바꾸라고 한 근거가 없으면: 요구를 고치는 결정을 권합니다.
 * - 근거로 볼 만한 글이 요청서에 있으면: 그 글과 두 길을 나란히 보이고 어느 쪽도 권하지 않습니다.
 *   넓게 쓴 말("모두", "언제나")이 기존 조건까지 풀라는 뜻인지는 글자만으로 알 수 없습니다. 실제 AI는 그런 말을 근거로 조건을 풀자고 했습니다(2026-12-29).
 * 도우미가 옮겨 적은 글이 요청서나 담당자의 말에 정말 있는지는 여기서 찾아봅니다.
 * </pre>
 */
final class AssistClashes {

	/** 옮겨 적은 글이 이보다 짧으면(글자와 숫자만 셈) 어디에나 있을 수 있어 근거로 보지 않습니다. */
	private static final int MIN_QUOTE_CHARS = 6;

	/** 부딪치는 곳(behavior, system, reading, asked). asked는 요청서나 담당자의 말에서 실제로 찾은 글이고, 없으면 빈 글입니다. */
	private final List<Map<String, String>> open = new ArrayList<Map<String, String>>();

	/**
	 * @param raw  Agent 답의 clashes. 목록이 아니면 부딪침이 없는 것으로 봅니다
	 * @param said 요청서와 담당자가 한 말
	 */
	AssistClashes(Object raw, String said) {
		if (!(raw instanceof List<?> list)) {
			return;
		}
		String all = lettersOf(said);
		for (Object one : list) {
			if (!(one instanceof Map<?, ?> item) || SmContent.text(item.get("reading")).trim().isEmpty()) {
				continue;
			}
			String asked = SmContent.text(item.get("asked")).trim();
			String quote = lettersOf(asked);
			Map<String, String> clash = new LinkedHashMap<String, String>();
			clash.put("behavior", SmContent.text(item.get("behavior")).trim());
			clash.put("system", SmContent.text(item.get("system")).trim());
			clash.put("reading", SmContent.text(item.get("reading")).trim());
			clash.put("asked", quote.length() >= MIN_QUOTE_CHARS && all.contains(quote) ? asked : "");
			this.open.add(clash);
		}
	}

	boolean isEmpty() {
		return this.open.isEmpty();
	}

	/** 사람이 두 길 가운데 하나를 골라야 하는 것이 있는지. 있으면 의견 초안을 미리 채우지 않습니다 */
	boolean needsChoice() {
		for (Map<String, String> clash : this.open) {
			if (!clash.get("asked").isEmpty()) {
				return true;
			}
		}
		return false;
	}

	/** 화면의 '승인하기 전에 고치거나 정할 것'에 보일 항목입니다. decision은 요구 명세를 고치는 결정(없으면 빈 글)입니다. */
	List<Map<String, Object>> issues(String decision) {
		List<Map<String, Object>> issues = new ArrayList<Map<String, Object>>();
		for (Map<String, String> clash : this.open) {
			Map<String, Object> issue = new LinkedHashMap<String, Object>();
			issue.put("title", "요구와 지금 시스템이 어긋납니다: " + clash.get("behavior") + (clash.get("system").isEmpty() ? "" : " / 지금 시스템: " + clash.get("system")));
			boolean choice = !clash.get("asked").isEmpty();
			String button = decision.isEmpty() ? "" : " [" + decision + "]";
			issue.put("fix", choice
				? "요청에는 \"" + clash.get("asked") + "\"라고 적혀 있습니다. 지금 시스템의 조건까지 바꾸라는 뜻인지 확인하고 둘 가운데 하나로 정해 주세요."
					+ " (1) 시스템은 그대로 두고 요구를 고칩니다" + button + ": " + clash.get("reading")
					+ " (2) 시스템의 조건을 바꿉니다: 무엇을 어디까지 바꿀지 의견에 적어 보냅니다."
				: "요구를 이렇게 고칩니다: " + clash.get("reading"));
			issue.put("decision", choice ? "" : decision);
			issue.put("proposals", new ArrayList<Integer>());
			issues.add(issue);
		}
		return issues;
	}

	/** 요구 명세를 고치는 결정과 함께 보낼 의견 초안입니다. */
	String opinionText() {
		StringBuilder text = new StringBuilder("요구가 지금 시스템과 어긋나는 곳을 고쳐 주세요. 시스템의 기존 조건은 그대로 둡니다.");
		for (Map<String, String> clash : this.open) {
			text.append("\n- ").append(clash.get("behavior")).append("\n  → ").append(clash.get("reading"));
		}
		return text.toString();
	}

	/** 띄어쓰기와 문장부호가 달라도 같은 글로 보려고 글자와 숫자만 남깁니다. */
	private static String lettersOf(String text) {
		StringBuilder letters = new StringBuilder();
		for (int i = 0; text != null && i < text.length(); i++) {
			char c = text.charAt(i);
			if (Character.isLetterOrDigit(c)) {
				letters.append(Character.toLowerCase(c));
			}
		}
		return letters.toString();
	}
}
