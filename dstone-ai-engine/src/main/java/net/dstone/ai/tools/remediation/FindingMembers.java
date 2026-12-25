package net.dstone.ai.tools.remediation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <pre>
 * 합친 검출이 들고 있는 원래 건 목록(facts.mergedFrom)을 읽고 만듭니다.
 * 합치지 않은 검출은 자기 자신 하나가 원래 건입니다. 정책·비교·묶기가 합친 건을 원래 건 단위로 세려고 같이 씁니다.
 * </pre>
 */
public final class FindingMembers {

	/** facts 안에서 원래 건 목록을 두는 이름 */
	static final String KEY = "mergedFrom";

	private FindingMembers() {
	}

	/** 원래 건 목록. 항목: id, tool, rule, level, line, sourceKey, compareKey */
	public static List<Map<String, Object>> of(Finding finding) {
		List<Map<String, Object>> members = new ArrayList<Map<String, Object>>();
		Object merged = finding.facts() == null ? null : finding.facts().get(KEY);
		if (merged instanceof List) {
			for (Object item : (List<?>) merged) {
				Map<String, Object> member = new LinkedHashMap<String, Object>();
				for (Map.Entry<?, ?> entry : ((Map<?, ?>) item).entrySet()) {
					member.put(String.valueOf(entry.getKey()), entry.getValue());
				}
				members.add(member);
			}
			return members;
		}
		Map<String, Object> self = new LinkedHashMap<String, Object>();
		put(self, "id", finding.id());
		put(self, "tool", finding.tool());
		put(self, "rule", finding.rule());
		put(self, "level", finding.level());
		put(self, "line", finding.line());
		put(self, "sourceKey", finding.sourceKey());
		put(self, "compareKey", FindingCompare.keyOf(finding));
		members.add(self);
		return members;
	}

	private static void put(Map<String, Object> map, String key, Object value) {
		if (value != null) {
			map.put(key, value);
		}
	}

}
