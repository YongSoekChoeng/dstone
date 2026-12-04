package net.dstone.ai.sm.split;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.dstone.ai.sm.request.SmContent;

/**
 * <pre>
 * 작업 나누기 단계표의 모양을 다듬고 검사합니다(Spring과 DB를 모르는 순수 코드).
 *
 * {current, common[{name, detail, firstStage}], features[{id, screen, name, state}],
 *  stages[{step, title, featureIds[], check, after[], why}], excluded[{featureId, reason}],
 *  businessQuestions[{id, text, stage, default, answer, answeredBy, answeredAt}], itNotes[]}
 *
 * 화면은 단계를 옮길 때 step 번호를 바꾸지 않고 목록 순서만 바꿉니다.
 * 저장할 때 여기서 순서대로 1부터 다시 매기고, 단계 번호를 가리키는 값(after, firstStage, stage)도 함께 바꿉니다.
 * </pre>
 */
final class SmPlan {

	/** 단계 하나에 넣는 기능 수의 상한. Agent 지시와 같아야 합니다 */
	static final int MAX_STAGE_FEATURES = 8;
	private static final int MAX_FEATURES = 300;
	private static final int MAX_STAGES = 50;
	private static final int MAX_LIST = 100;
	private static final int NAME = 300;
	private static final int TEXT = 2000;
	private static final String ALREADY = "이미 있";

	private SmPlan() {
	}

	/**
	 * <pre>
	 * 화면이 보낸 단계표를 저장할 모양으로 만듭니다. 모르는 키와, 없는 기능·단계를 가리키는 값은 버립니다.
	 * 질문의 답은 달라졌을 때만 답한 사람과 시각을 새로 적고, 화면이 보낸 사람·시각은 믿지 않습니다.
	 * </pre>
	 *
	 * @param previous 저장돼 있던 단계표. 처음이면 빈 맵
	 * @throws IllegalArgumentException 저장할 수 없는 모양. 메시지는 화면에 그대로 보입니다
	 */
	static Map<String, Object> normalize(Map<?, ?> input, Map<?, ?> previous, String userId, String now) {
		List<Map<String, Object>> features = new ArrayList<Map<String, Object>>();
		Set<String> featureIds = new HashSet<String>();
		for (Map<?, ?> one : limited(input.get("features"), MAX_FEATURES, "기능")) {
			String id = text(one.get("id"), 20);
			String name = text(one.get("name"), NAME);
			if (name.isEmpty()) {
				throw new IllegalArgumentException("이름이 빈 기능이 있습니다. 이름을 적거나 삭제해 주십시오.");
			}
			if (id.isEmpty() || !featureIds.add(id)) {
				throw new IllegalArgumentException("기능 번호가 비었거나 겹칩니다: " + name);
			}
			features.add(map("id", id, "screen", text(one.get("screen"), NAME), "name", name, "state", text(one.get("state"), 10)));
		}

		List<Map<?, ?>> inputStages = limited(input.get("stages"), MAX_STAGES, "단계");
		Map<Integer, Integer> renumber = new HashMap<Integer, Integer>();
		for (int i = 0; i < inputStages.size(); i++) {
			if (renumber.put(Integer.valueOf(number(inputStages.get(i).get("step"))), Integer.valueOf(i + 1)) != null) {
				throw new IllegalArgumentException("단계 번호가 겹칩니다. 화면을 새로 읽어 주십시오.");
			}
		}
		List<Map<String, Object>> stages = new ArrayList<Map<String, Object>>();
		for (int i = 0; i < inputStages.size(); i++) {
			Map<?, ?> one = inputStages.get(i);
			List<String> ids = new ArrayList<String>();
			for (Object id : list(one.get("featureIds"))) {
				if (featureIds.contains(String.valueOf(id))) {
					ids.add(String.valueOf(id));
				}
			}
			List<Integer> after = new ArrayList<Integer>();
			for (Object earlier : list(one.get("after"))) {
				int renumbered = renumbered(earlier, renumber);
				if (renumbered > 0 && renumbered != i + 1 && !after.contains(Integer.valueOf(renumbered))) {
					after.add(Integer.valueOf(renumbered));
				}
			}
			Collections.sort(after);
			stages.add(map("step", Integer.valueOf(i + 1), "title", text(one.get("title"), NAME), "featureIds", ids,
				"check", text(one.get("check"), TEXT), "after", after, "why", text(one.get("why"), TEXT)));
		}

		List<Map<String, Object>> excluded = new ArrayList<Map<String, Object>>();
		for (Map<?, ?> one : limited(input.get("excluded"), MAX_FEATURES, "제외")) {
			String id = text(one.get("featureId"), 20);
			if (featureIds.contains(id)) {
				excluded.add(map("featureId", id, "reason", text(one.get("reason"), TEXT)));
			}
		}

		List<Map<String, Object>> common = new ArrayList<Map<String, Object>>();
		for (Map<?, ?> one : limited(input.get("common"), MAX_LIST, "공통 사항")) {
			String name = text(one.get("name"), NAME);
			String detail = text(one.get("detail"), TEXT);
			if (!name.isEmpty() || !detail.isEmpty()) {
				common.add(map("name", name, "detail", detail, "firstStage", Integer.valueOf(renumbered(one.get("firstStage"), renumber))));
			}
		}

		List<String> notes = new ArrayList<String>();
		for (Object one : list(input.get("itNotes"))) {
			String note = text(one, TEXT);
			if (!note.isEmpty() && notes.size() < MAX_LIST) {
				notes.add(note);
			}
		}

		return map("current", text(input.get("current"), 4000), "common", common, "features", features, "stages", stages,
			"excluded", excluded, "businessQuestions", questions(input, previous, renumber, userId, now), "itNotes", notes);
	}

	private static List<Map<String, Object>> questions(Map<?, ?> input, Map<?, ?> previous, Map<Integer, Integer> renumber, String userId, String now) {
		Map<String, Map<?, ?>> before = new HashMap<String, Map<?, ?>>();
		for (Map<?, ?> one : maps(previous.get("businessQuestions"))) {
			before.put(text(one.get("id"), 20), one);
		}
		List<Map<?, ?>> inputs = limited(input.get("businessQuestions"), MAX_LIST, "질문");
		int last = 0;
		for (Map<?, ?> one : inputs) {
			String id = text(one.get("id"), 20);
			if (id.matches("Q-\\d{1,6}")) {
				last = Math.max(last, Integer.parseInt(id.substring(2)));
			}
		}
		Set<String> used = new HashSet<String>();
		List<Map<String, Object>> questions = new ArrayList<Map<String, Object>>();
		for (Map<?, ?> one : inputs) {
			String question = text(one.get("text"), TEXT);
			if (question.isEmpty()) {
				continue;
			}
			String id = text(one.get("id"), 20);
			if (id.isEmpty() || !used.add(id)) {
				last++;
				id = String.format("Q-%02d", Integer.valueOf(last));
				used.add(id);
			}
			Map<String, Object> saved = map("id", id, "text", question, "stage", Integer.valueOf(renumbered(one.get("stage"), renumber)),
				"default", text(one.get("default"), TEXT));
			String answer = text(one.get("answer"), TEXT);
			if (!answer.isEmpty()) {
				Map<?, ?> old = before.get(id);
				boolean same = old != null && answer.equals(text(old.get("answer"), TEXT));
				saved.put("answer", answer);
				saved.put("answeredBy", same ? old.get("answeredBy") : userId);
				saved.put("answeredAt", same ? old.get("answeredAt") : now);
			}
			questions.add(saved);
		}
		return questions;
	}

	/**
	 * <pre>
	 * 단계표에서 기계로 알 수 있는 문제를 사람이 읽을 글로 돌려줍니다.
	 * 배정(빠짐, 겹침, 없는 번호), 빈 단계, 단계 크기, 순서, 현업 확인 없이 뺀 기능을 봅니다.
	 * 처음부터 기능 목록에 없는 것은 알 수 없습니다.
	 * </pre>
	 */
	static List<String> problems(Map<?, ?> plan) {
		List<String> problems = new ArrayList<String>();
		Map<String, String> names = new LinkedHashMap<String, String>();
		for (Map<?, ?> feature : maps(plan.get("features"))) {
			String id = String.valueOf(feature.get("id"));
			if (names.put(id, String.valueOf(feature.get("name"))) != null) {
				problems.add("기능 번호가 겹칩니다: " + id);
			}
		}
		Set<String> assigned = new HashSet<String>();
		Set<String> twice = new LinkedHashSet<String>();
		Set<String> unknown = new LinkedHashSet<String>();
		for (Map<?, ?> stage : maps(plan.get("stages"))) {
			int step = number(stage.get("step"));
			List<?> ids = list(stage.get("featureIds"));
			for (Object id : ids) {
				assign(String.valueOf(id), names, assigned, twice, unknown);
			}
			if (ids.isEmpty()) {
				problems.add(step + "단계에 기능이 없습니다.");
			} else if (ids.size() > MAX_STAGE_FEATURES) {
				problems.add(step + "단계의 기능이 " + ids.size() + "개입니다(상한 " + MAX_STAGE_FEATURES + "개). 나누는 것이 좋습니다.");
			}
			for (Object earlier : list(stage.get("after"))) {
				if (number(earlier) >= step) {
					problems.add("순서 확인: " + step + "단계는 " + number(earlier) + "단계가 먼저 끝나야 하는데 그보다 앞이거나 같습니다.");
				}
			}
		}
		for (Map<?, ?> excluded : maps(plan.get("excluded"))) {
			String id = String.valueOf(excluded.get("featureId"));
			assign(id, names, assigned, twice, unknown);
			if (!String.valueOf(excluded.get("reason")).contains(ALREADY) && names.containsKey(id)) {
				problems.add("현업 확인이 필요한 제외: " + names.get(id) + " — " + excluded.get("reason"));
			}
		}
		for (Map.Entry<String, String> feature : names.entrySet()) {
			if (!assigned.contains(feature.getKey())) {
				problems.add("어느 단계에도 없는 기능: " + feature.getValue());
			}
		}
		for (String id : twice) {
			problems.add("두 곳에 들어간 기능: " + names.get(id));
		}
		if (!unknown.isEmpty()) {
			problems.add("기능 목록에 없는 번호가 단계에 있습니다: " + String.join(", ", unknown));
		}
		return problems;
	}

	private static void assign(String id, Map<String, String> names, Set<String> assigned, Set<String> twice, Set<String> unknown) {
		if (!names.containsKey(id)) {
			unknown.add(id);
		} else if (!assigned.add(id)) {
			twice.add(id);
		}
	}

	/** 단계 번호를 새 번호로. 없는 단계면 0(정해지지 않음) */
	private static int renumbered(Object step, Map<Integer, Integer> renumber) {
		Integer found = renumber.get(Integer.valueOf(number(step)));
		return found == null ? 0 : found.intValue();
	}

	private static Map<String, Object> map(Object... pairs) {
		Map<String, Object> map = new LinkedHashMap<String, Object>();
		for (int i = 0; i < pairs.length; i += 2) {
			map.put((String) pairs[i], pairs[i + 1]);
		}
		return map;
	}

	private static String text(Object value, int max) {
		return value == null ? "" : SmContent.cut(String.valueOf(value).trim(), max);
	}

	private static List<?> list(Object value) {
		return value instanceof List<?> list ? list : Collections.emptyList();
	}

	private static List<Map<?, ?>> maps(Object value) {
		List<Map<?, ?>> maps = new ArrayList<Map<?, ?>>();
		for (Object one : list(value)) {
			if (one instanceof Map<?, ?> map) {
				maps.add(map);
			}
		}
		return maps;
	}

	private static List<Map<?, ?>> limited(Object value, int max, String what) {
		List<Map<?, ?>> maps = maps(value);
		if (maps.size() > max) {
			throw new IllegalArgumentException(what + "이(가) 너무 많습니다(상한 " + max + "개).");
		}
		return maps;
	}

	private static int number(Object value) {
		return value instanceof Number number ? number.intValue() : 0;
	}

}
