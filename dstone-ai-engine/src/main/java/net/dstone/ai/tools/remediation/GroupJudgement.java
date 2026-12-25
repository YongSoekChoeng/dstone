package net.dstone.ai.tools.remediation;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * <pre>
 * 묶음 판정 목록을 묶음 파일에 붙여 쓰고, 판정이 제대로 되었는지 검사합니다.
 * 어떤 칸에 어떤 값이 와야 하는지는 부르는 쪽이 인자로 정합니다.
 * </pre>
 */
final class GroupJudgement {

	/** 부르는 쪽이 정하는 것 */
	static final class Options {
		String presetField;
		Map<String, Object> preset;
		List<String> required;
		List<Map<String, Object>> requiredWhen;
		String sampleField;
		String countBy;
		Map<String, Object> lists;
		String collect;
		/** 이 조건에 맞는 묶음은 판정 글에서 소스의 값을 가립니다. mask와 함께 씁니다. */
		Map<String, Object> maskWhere;
		VerdictMask mask;
		/** 판정을 바꿔 적는 규칙. 항목은 {where, countBelow, set}이고 처음 맞는 하나만 씁니다. */
		List<Map<String, Object>> rewrite;
	}

	private GroupJudgement() {
	}

	@SuppressWarnings("unchecked")
	static Map<String, Object> apply(File groupFile, Object answers, File outputFile, Options options) throws IOException {
		Map<String, Object> document = GroupDocument.read(groupFile);
		// 같은 id의 판정이 여럿이면 뒤의 것(다시 답한 것)을 씁니다.
		Map<String, Map<String, Object>> verdicts = new LinkedHashMap<String, Map<String, Object>>();
		flatten(answers, verdicts);

		List<String> problems = new ArrayList<String>();
		List<String> missing = new ArrayList<String>();
		List<Map<String, Object>> judged = new ArrayList<Map<String, Object>>();
		List<Map<String, Object>> all = new ArrayList<Map<String, Object>>();
		List<String> ids = new ArrayList<String>();
		Map<String, Integer> masked = new LinkedHashMap<String, Integer>();
		List<Map<String, Object>> rewritten = new ArrayList<Map<String, Object>>();
		checkRewrite(options.rewrite);
		for (Map<String, Object> group : GroupDocument.groups(document)) {
			Map<String, Object> merged = new LinkedHashMap<String, Object>(group);
			String id = String.valueOf(group.get("id"));
			all.add(merged);
			if (options.presetField != null && !GroupDocument.isEmpty(GroupDocument.get(group, options.presetField))) {
				if (options.preset != null) {
					merged.putAll(options.preset);
				}
				merged.put("preset", Boolean.TRUE);
				continue;
			}
			ids.add(id);
			Map<String, Object> verdict = verdicts.get(id);
			if (verdict == null) {
				missing.add(id);
				continue;
			}
			check(group, verdict, options, problems);
			for (Map.Entry<String, Object> entry : verdict.entrySet()) {
				if (!"id".equals(entry.getKey())) {
					merged.put(entry.getKey(), entry.getValue());
				}
			}
			rewrite(merged, id, options, rewritten);
			mask(merged, verdict, id, verdicts, options, masked);
			judged.add(merged);
		}
		if (!missing.isEmpty()) {
			problems.add(0, "판정이 없는 묶음이 있습니다: " + String.join(", ", missing));
		}
		for (String id : verdicts.keySet()) {
			if (!ids.contains(id)) {
				problems.add("판정할 묶음에 없는 id입니다: " + id);
			}
		}
		document.put("groups", all);
		GroupDocument.write(outputFile, document);

		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("route", problems.isEmpty() ? "ok" : "problem");
		result.put("problems", problems);
		result.put("feedback", String.join("\n", problems));
		result.put("missing", missing);
		result.put("outputFile", outputFile.getPath());
		result.put("verdicts", new ArrayList<Object>(verdicts.values()));
		if (options.countBy != null) {
			Map<String, Integer> counts = new TreeMap<String, Integer>();
			for (Map<String, Object> group : judged) {
				String value = String.valueOf(GroupDocument.get(group, options.countBy));
				Integer count = counts.get(value);
				counts.put(value, count == null ? 1 : count + 1);
			}
			result.put("counts", counts);
		}
		Map<String, Object> lists = new LinkedHashMap<String, Object>();
		if (options.lists != null) {
			for (Map.Entry<String, Object> entry : options.lists.entrySet()) {
				List<Object> items = new ArrayList<Object>();
				for (Map<String, Object> group : GroupDocument.select(judged, (Map<String, Object>) entry.getValue())) {
					items.add(GroupDocument.brief(group));
				}
				lists.put(entry.getKey(), items);
			}
		}
		result.put("lists", lists);
		if (options.rewrite != null) {
			result.put("rewritten", rewritten);
		}
		if (options.mask != null) {
			result.put("masked", masked);
		}
		List<Object> collected = new ArrayList<Object>();
		if (options.collect != null) {
			for (Map<String, Object> group : judged) {
				Object value = group.get(options.collect);
				if (value instanceof List) {
					collected.addAll((List<Object>) value);
				}
			}
		}
		result.put("collected", collected);
		return result;
	}

	private static void checkRewrite(List<Map<String, Object>> rules) {
		if (rules == null) {
			return;
		}
		for (Map<String, Object> rule : rules) {
			if (!(rule.get("where") instanceof Map) || !(rule.get("countBelow") instanceof Number) || !(rule.get("set") instanceof Map)) {
				throw new IllegalArgumentException("rewrite 항목은 {where, countBelow, set} 모양이어야 합니다: " + rule);
			}
		}
	}

	/**
	 * <pre>
	 * 건수가 적은 묶음처럼 부르는 쪽이 정한 조건에 맞으면 판정 칸을 바꿔 적습니다. 원래 값은 rewrittenFrom에 남깁니다.
	 * </pre>
	 */
	@SuppressWarnings("unchecked")
	private static void rewrite(Map<String, Object> merged, String id, Options options, List<Map<String, Object>> rewritten) {
		if (options.rewrite == null) {
			return;
		}
		List<Map<String, Object>> one = new ArrayList<Map<String, Object>>();
		one.add(merged);
		for (Map<String, Object> rule : options.rewrite) {
			Object count = merged.get("count");
			if (!(count instanceof Number)
					|| ((Number) count).intValue() >= ((Number) rule.get("countBelow")).intValue()
					|| GroupDocument.select(one, (Map<String, Object>) rule.get("where")).isEmpty()) {
				continue;
			}
			Map<String, Object> from = new LinkedHashMap<String, Object>();
			Map<String, Object> to = new LinkedHashMap<String, Object>();
			for (Map.Entry<String, Object> entry : ((Map<String, Object>) rule.get("set")).entrySet()) {
				Object old = merged.get(entry.getKey());
				if (!Objects.equals(old, entry.getValue())) {
					from.put(entry.getKey(), old);
					to.put(entry.getKey(), entry.getValue());
					merged.put(entry.getKey(), entry.getValue());
				}
			}
			if (!from.isEmpty()) {
				merged.put("rewrittenFrom", from);
				Map<String, Object> item = new LinkedHashMap<String, Object>();
				item.put("id", id);
				item.put("from", from);
				item.put("to", to);
				rewritten.add(item);
			}
			return;
		}
	}

	/** maskWhere에 맞는 묶음이면 판정 칸에서 소스의 값을 가립니다. 결과의 verdicts도 가린 것으로 바꿉니다. */
	@SuppressWarnings("unchecked")
	private static void mask(Map<String, Object> merged, Map<String, Object> verdict, String id,
			Map<String, Map<String, Object>> verdicts, Options options, Map<String, Integer> masked) throws IOException {
		if (options.mask == null) {
			return;
		}
		List<Map<String, Object>> one = new ArrayList<Map<String, Object>>();
		one.add(merged);
		if (GroupDocument.select(one, options.maskWhere).isEmpty()) {
			return;
		}
		int[] count = new int[1];
		Map<String, Object> clean = (Map<String, Object>) VerdictMask.mask(verdict, options.mask.literals(merged), count);
		Map<?, ?> changed = (Map<?, ?>) merged.get("rewrittenFrom");
		for (Map.Entry<String, Object> entry : clean.entrySet()) {
			// 바꿔 적은 칸은 원래 판정 값으로 되돌리지 않습니다.
			if (!"id".equals(entry.getKey()) && (changed == null || !changed.containsKey(entry.getKey()))) {
				merged.put(entry.getKey(), entry.getValue());
			}
		}
		verdicts.put(id, clean);
		masked.put(id, count[0]);
	}

	/** 판정 목록, forEach 기록({success, result}), Agent 답({verdicts})이 섞여 와도 판정만 모읍니다. */
	@SuppressWarnings("unchecked")
	private static void flatten(Object value, Map<String, Map<String, Object>> verdicts) {
		if (value instanceof List) {
			for (Object item : (List<?>) value) {
				flatten(item, verdicts);
			}
		} else if (value instanceof Map) {
			Map<String, Object> map = (Map<String, Object>) value;
			if (map.containsKey("success")) {
				if (Boolean.TRUE.equals(map.get("success"))) {
					flatten(map.get("result"), verdicts);
				}
			} else if (map.containsKey("verdicts")) {
				flatten(map.get("verdicts"), verdicts);
			} else if (map.get("id") != null) {
				verdicts.put(String.valueOf(map.get("id")), map);
			}
		}
	}

	@SuppressWarnings("unchecked")
	private static void check(Map<String, Object> group, Map<String, Object> verdict, Options options, List<String> problems) {
		Object id = group.get("id");
		if (options.required != null) {
			for (String field : options.required) {
				if (GroupDocument.isEmpty(GroupDocument.get(verdict, field))) {
					problems.add(id + ": " + field + " 칸이 비었습니다");
				}
			}
		}
		if (options.requiredWhen != null) {
			for (Map<String, Object> rule : options.requiredWhen) {
				List<Map<String, Object>> one = new ArrayList<Map<String, Object>>();
				one.add(verdict);
				if (GroupDocument.select(one, (Map<String, Object>) rule.get("where")).isEmpty()) {
					continue;
				}
				for (Object field : (List<?>) rule.get("fields")) {
					if (GroupDocument.isEmpty(GroupDocument.get(verdict, String.valueOf(field)))) {
						problems.add(id + ": " + field + " 칸이 비었습니다");
					}
				}
			}
		}
		Object sample = options.sampleField == null ? null : GroupDocument.get(verdict, options.sampleField);
		if (!GroupDocument.isEmpty(sample)) {
			List<String> samples = new ArrayList<String>();
			Object list = group.get("samples");
			if (list instanceof List) {
				for (Object item : (List<?>) list) {
					samples.add(String.valueOf(GroupDocument.get(item, "id")));
				}
			}
			if (!samples.contains(String.valueOf(sample))) {
				problems.add(id + ": " + options.sampleField + " 값이 이 묶음의 표본에 없습니다: " + sample);
			}
		}
	}

}
