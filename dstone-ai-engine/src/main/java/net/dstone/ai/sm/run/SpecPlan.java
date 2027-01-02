package net.dstone.ai.sm.run;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.dstone.ai.sm.request.SmContent;

/**
 * <pre>
 * 요구 명세 원본에서 '이렇게 만듭니다'를 뽑습니다. 현업요청 검토자와 현업이 확정하기 전에 같은 것을 봅니다.
 * 명세 문서는 길고 행동 번호로 적혀 있어, 부탁한 말과 만들 화면이 맞는지 한눈에 알 수 없었습니다.
 * - screens: 화면마다 {name, said(부탁한 말), views(화면에 보이는 모습 {text, buttons}), does(할 때와 하는 일 {when, then})}
 * - assumed: 요청서에 없어 정한 것 {text}. 질문의 기본안도 여기에 넣습니다
 * </pre>
 */
final class SpecPlan {

	/** 요청서에 그 말이 있다는 근거 */
	private static final String SAID = "명시";

	private SpecPlan() {
	}

	static Map<String, Object> of(Map<?, ?> spec) {
		Map<String, Map<String, Object>> screens = new LinkedHashMap<String, Map<String, Object>>();
		Map<String, List<String>> buttons = new LinkedHashMap<String, List<String>>();
		List<Map<String, Object>> assumed = new ArrayList<Map<String, Object>>();
		for (Map<?, ?> one : rows(spec.get("questions"))) {
			String fallback = text(one, "default");
			assume(assumed, text(one, "text") + (fallback.isEmpty() ? "" : "\n→ " + fallback));
		}
		for (Map<?, ?> screen : rows(spec.get("screens"))) {
			String id = text(screen, "id");
			String name = text(screen, "name");
			screens.put(id, screen(name));
			List<String> labels = new ArrayList<String>();
			for (Map<?, ?> control : rows(screen.get("controls"))) {
				String label = text(control, "label");
				if (text(control, "kind").contains("버튼")) {
					labels.add(label);
				}
				if (isAssumed(control) && !text(control, "rule").isEmpty()) {
					assume(assumed, name + "의 " + label + ": " + text(control, "rule"));
				}
			}
			buttons.put(id, labels);
		}
		for (Map<?, ?> behavior : rows(spec.get("behaviors"))) {
			String id = text(behavior, "screen");
			if (!screens.containsKey(id)) {
				screens.put(id, screen("화면 밖에서 하는 일"));
			}
			add(screens.get(id), behavior, buttons.get(id));
			// 질문의 기본안을 따른 것은 위에서 질문으로 넣었습니다
			if (isAssumed(behavior) && !(behavior.get("fromQuestions") instanceof List<?> from && !from.isEmpty())) {
				assume(assumed, text(behavior, "when") + "\n→ " + text(behavior, "then"));
			}
		}
		List<Map<String, Object>> shown = new ArrayList<Map<String, Object>>();
		for (Map<String, Object> screen : screens.values()) {
			if (!((List<?>) screen.get("does")).isEmpty()) {
				shown.add(screen);
			}
		}
		Map<String, Object> plan = new LinkedHashMap<String, Object>();
		plan.put("screens", shown);
		plan.put("assumed", assumed);
		return plan;
	}

	private static Map<String, Object> screen(String name) {
		Map<String, Object> screen = new LinkedHashMap<String, Object>();
		screen.put("name", name);
		screen.put("said", new ArrayList<Object>());
		screen.put("views", new ArrayList<Object>());
		screen.put("does", new ArrayList<Object>());
		return screen;
	}

	@SuppressWarnings("unchecked")
	private static void add(Map<String, Object> screen, Map<?, ?> behavior, List<String> buttons) {
		List<Object> said = (List<Object>) screen.get("said");
		String quote = text(behavior, "quote");
		if (!quote.isEmpty() && !said.contains(quote)) {
			said.add(quote);
		}
		// 들여쓴 그림이 많아 앞 빈칸을 지우지 않습니다
		String view = SmContent.text(behavior.get("view"));
		if (!view.isBlank()) {
			Map<String, Object> one = new LinkedHashMap<String, Object>();
			one.put("text", view);
			one.put("buttons", buttons == null ? List.of() : buttons);
			((List<Object>) screen.get("views")).add(one);
		}
		Map<String, Object> work = new LinkedHashMap<String, Object>();
		work.put("when", text(behavior, "when"));
		work.put("then", text(behavior, "then"));
		((List<Object>) screen.get("does")).add(work);
	}

	private static boolean isAssumed(Map<?, ?> row) {
		String basis = text(row, "basis");
		return !basis.isEmpty() && !SAID.equals(basis);
	}

	private static void assume(List<Map<String, Object>> assumed, String text) {
		Map<String, Object> row = new LinkedHashMap<String, Object>();
		row.put("text", text);
		assumed.add(row);
	}

	private static List<Map<?, ?>> rows(Object value) {
		List<Map<?, ?>> rows = new ArrayList<Map<?, ?>>();
		if (value instanceof List<?> list) {
			for (Object one : list) {
				if (one instanceof Map<?, ?> row) {
					rows.add(row);
				}
			}
		}
		return rows;
	}

	private static String text(Map<?, ?> row, String key) {
		return SmContent.text(row.get(key)).trim();
	}
}
