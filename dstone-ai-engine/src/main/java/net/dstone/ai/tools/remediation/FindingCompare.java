package net.dstone.ai.tools.remediation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * <pre>
 * 고치기 전과 뒤의 검출을 견줘 사라짐(gone), 남음(remain), 새로 생김(added)을 가립니다.
 *
 * 먼저 원본 키(sourceKey)가 같은 것끼리 짝짓고, 남은 것은 규칙 + 파일 + 메소드 + 숫자를 뺀 메시지로 짝짓습니다.
 * 원본 키가 없는 도구도 있고, 다시 점검하면 키가 바뀌는 도구도 있어 두 번 봅니다. 줄 번호는 고치면 밀리므로 보지 않습니다.
 * 같은 키가 여러 건이면 수만큼만 짝짓습니다. 합친 건은 원래 건 하나하나를 세고, 하나라도 남으면 그 건은 남음입니다.
 * </pre>
 */
public final class FindingCompare {

	/** facts 안에서 비교 결과를 두는 이름 */
	static final String FACT = "compare";

	private FindingCompare() {
	}

	/**
	 * <pre>
	 * 원본 키가 없어도 같은 건을 알아보는 키입니다. 라이브러리는 파일 이름에 버전이 들어 있어 구성요소 이름을 씁니다.
	 * </pre>
	 */
	public static String keyOf(Finding finding) {
		if (Finding.COMPONENT.equals(finding.targetKind())) {
			return finding.rule() + "|" + finding.component();
		}
		String message = finding.message() == null ? "" : finding.message().toLowerCase(Locale.ROOT)
				.replaceAll("\\d+", "").replaceAll("\\s+", " ").trim();
		return finding.rule() + "|" + finding.file() + "|" + finding.className() + "|" + finding.methodName() + "|" + message;
	}

	/** 원래 건 하나 */
	private static final class Item {
		private Map<String, Object> member;
		private int record;
		private boolean matched;
	}

	/**
	 * <pre>
	 * 결과: records(앞 목록의 건은 gone/remain, 뒤 목록의 새 건은 added), gone·remain·added(원래 건 수).
	 * records의 facts.compare는 { state, count(그 건의 원래 건 수) }입니다.
	 * </pre>
	 */
	public static Result compare(List<Finding> before, List<Finding> after) {
		List<Item> left = items(before);
		List<Item> right = items(after);
		match(left, right, true);
		match(left, right, false);

		List<Finding> records = new ArrayList<Finding>();
		int gone = 0;
		int remain = 0;
		int added = 0;
		boolean[] survived = new boolean[before.size()];
		for (Item item : left) {
			if (item.matched) {
				survived[item.record] = true;
				remain++;
			} else {
				gone++;
			}
		}
		for (int i = 0; i < before.size(); i++) {
			records.add(marked(before.get(i), survived[i] ? "remain" : "gone", FindingMembers.of(before.get(i)).size()));
		}
		int[] fresh = new int[after.size()];
		for (Item item : right) {
			if (!item.matched) {
				fresh[item.record]++;
				added++;
			}
		}
		for (int i = 0; i < after.size(); i++) {
			if (fresh[i] > 0) {
				records.add(marked(after.get(i), "added", fresh[i]));
			}
		}
		return new Result(records, gone, remain, added);
	}

	/** 비교 결과 */
	public record Result(List<Finding> records, int gone, int remain, int added) {
	}

	private static Finding marked(Finding finding, String state, int count) {
		Finding.Builder b = finding.toBuilder();
		Map<String, Object> fact = new LinkedHashMap<String, Object>();
		fact.put("state", state);
		fact.put("count", count);
		b.facts.put(FACT, fact);
		return b.build();
	}

	private static List<Item> items(List<Finding> findings) {
		List<Item> items = new ArrayList<Item>();
		for (int i = 0; i < findings.size(); i++) {
			for (Map<String, Object> member : FindingMembers.of(findings.get(i))) {
				Item item = new Item();
				item.member = member;
				item.record = i;
				items.add(item);
			}
		}
		return items;
	}

	private static void match(List<Item> left, List<Item> right, boolean bySourceKey) {
		Map<String, LinkedList<Item>> waiting = new LinkedHashMap<String, LinkedList<Item>>();
		for (Item item : right) {
			String key = keyOf(item, bySourceKey);
			if (!item.matched && key != null) {
				if (!waiting.containsKey(key)) {
					waiting.put(key, new LinkedList<Item>());
				}
				waiting.get(key).add(item);
			}
		}
		for (Item item : left) {
			String key = keyOf(item, bySourceKey);
			if (item.matched || key == null) {
				continue;
			}
			LinkedList<Item> candidates = waiting.get(key);
			if (candidates != null && !candidates.isEmpty()) {
				candidates.removeFirst().matched = true;
				item.matched = true;
			}
		}
	}

	private static String keyOf(Item item, boolean bySourceKey) {
		if (!bySourceKey) {
			return String.valueOf(item.member.get("compareKey"));
		}
		Object sourceKey = item.member.get("sourceKey");
		return sourceKey == null ? null : item.member.get("tool") + "|" + item.member.get("rule") + "|" + sourceKey;
	}

}
