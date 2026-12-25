package net.dstone.ai.tools.remediation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * <pre>
 * 여러 도구·여러 규칙이 같은 곳의 같은 문제를 짚은 것을 한 건으로 합칩니다.
 *
 * 키 칸(keys)이 모두 같으면 한 건입니다. 기본은 [location, shape]입니다.
 *   location  소스: 같은 파일 + 같은 메소드. 메소드를 모르는 건은 시작 줄이 같아야 합니다(줄이 없으면 줄 없는 것끼리).
 *             라이브러리: 같은 구성요소와 버전.
 *   shape     고칠 모양(FindingShape.forMerge)
 * 그 밖에 rule, tool, category, file, method, line, component, className을 적을 수 있습니다.
 *
 * 합친 건은 가장 심한 것(같으면 메소드를 아는 것, 앞 줄, 도구·규칙 이름 순)의 칸을 쓰고, facts.mergedFrom에 원래 건을 모두 남깁니다.
 * </pre>
 */
public final class FindingMerge {

	public static final List<String> DEFAULT_KEYS = Arrays.asList("location", "shape");

	private static final String LOCATION = "location";

	private FindingMerge() {
	}

	/**
	 * <pre>
	 * shapeByRule은 규칙 → 모양 이름 표입니다(없으면 빈 맵). 결과 순서는 묶음의 첫 건이 나온 순서입니다.
	 * </pre>
	 */
	public static List<Finding> merge(List<Finding> findings, List<String> keys, Map<String, String> shapeByRule) {
		List<String> columns = keys == null || keys.isEmpty() ? DEFAULT_KEYS : keys;
		List<Finding> shaped = new ArrayList<Finding>();
		Map<String, List<Integer>> buckets = new LinkedHashMap<String, List<Integer>>();
		for (Finding finding : findings) {
			Finding marked = FindingShape.apply(finding, shapeByRule);
			StringBuilder bucket = new StringBuilder();
			for (String column : columns) {
				bucket.append(value(marked, column)).append('\u0001');
			}
			if (!buckets.containsKey(bucket.toString())) {
				buckets.put(bucket.toString(), new ArrayList<Integer>());
			}
			buckets.get(bucket.toString()).add(shaped.size());
			shaped.add(marked);
		}

		// 첫 건의 자리 → 그 묶음의 건들
		Map<Integer, List<Finding>> clusters = new TreeMap<Integer, List<Finding>>();
		for (List<Integer> bucket : buckets.values()) {
			if (columns.contains(LOCATION)) {
				splitByPlace(shaped, bucket, clusters);
			} else {
				List<Finding> cluster = new ArrayList<Finding>();
				for (Integer i : bucket) {
					cluster.add(shaped.get(i));
				}
				clusters.put(bucket.get(0), cluster);
			}
		}
		List<Finding> result = new ArrayList<Finding>();
		for (List<Finding> cluster : clusters.values()) {
			result.add(combine(cluster));
		}
		return result;
	}

	/** 같은 파일(구성요소) 안에서 메소드 단위, 메소드를 모르면 시작 줄 단위로 나눕니다. */
	private static void splitByPlace(List<Finding> all, List<Integer> bucket, Map<Integer, List<Finding>> clusters) {
		if (Finding.COMPONENT.equals(all.get(bucket.get(0)).targetKind())) {
			List<Finding> cluster = new ArrayList<Finding>();
			for (Integer i : bucket) {
				cluster.add(all.get(i));
			}
			clusters.put(bucket.get(0), cluster);
			return;
		}
		Map<String, List<Integer>> byMethod = new LinkedHashMap<String, List<Integer>>();
		Map<Integer, List<Finding>> byLine = new LinkedHashMap<Integer, List<Finding>>();
		// 메소드를 아는 건을 먼저 나눕니다. 그래야 메소드를 모르는 건이 서로 다른 메소드를 이어 붙이지 않습니다.
		for (Integer i : bucket) {
			Finding finding = all.get(i);
			String method = methodOf(finding);
			if (method == null) {
				continue;
			}
			if (!byMethod.containsKey(method)) {
				byMethod.put(method, new ArrayList<Integer>());
			}
			List<Finding> cluster = null;
			for (Integer first : byMethod.get(method)) {
				String className = typeOf(clusters.get(first).get(0));
				if (className == null || typeOf(finding) == null || className.equals(typeOf(finding))) {
					cluster = clusters.get(first);
					break;
				}
			}
			if (cluster == null) {
				cluster = new ArrayList<Finding>();
				clusters.put(i, cluster);
				byMethod.get(method).add(i);
			}
			cluster.add(finding);
			if (finding.line() != null && !byLine.containsKey(finding.line())) {
				byLine.put(finding.line(), cluster);
			}
		}
		for (Integer i : bucket) {
			Finding finding = all.get(i);
			if (methodOf(finding) != null) {
				continue;
			}
			List<Finding> cluster = byLine.get(finding.line());
			if (cluster == null) {
				cluster = new ArrayList<Finding>();
				clusters.put(i, cluster);
				byLine.put(finding.line(), cluster);
			}
			cluster.add(finding);
		}
	}

	/** 감싸는 메소드: 분석 사실(facts.methodName)이 먼저이고, 없으면 도구가 준 값 */
	private static String methodOf(Finding finding) {
		Object fact = finding.facts() == null ? null : finding.facts().get("methodName");
		return fact != null ? String.valueOf(fact) : finding.methodName();
	}

	/** 감싸는 클래스. 도구마다 안쪽 클래스를 $나 .로 달리 적어 .로 맞춥니다. */
	private static String typeOf(Finding finding) {
		Object fact = finding.facts() == null ? null : finding.facts().get("typeName");
		String type = fact != null ? String.valueOf(fact) : finding.className();
		return type == null ? null : type.replace('$', '.');
	}

	private static Finding combine(List<Finding> cluster) {
		if (cluster.size() == 1) {
			return cluster.get(0);
		}
		Finding chosen = cluster.get(0);
		for (Finding finding : cluster) {
			if (before(finding, chosen)) {
				chosen = finding;
			}
		}
		Finding.Builder b = chosen.toBuilder();
		List<Map<String, Object>> members = new ArrayList<Map<String, Object>>();
		for (Finding finding : cluster) {
			members.addAll(FindingMembers.of(finding));
			if (b.methodName == null && finding.methodName() != null) {
				b.methodName = finding.methodName();
				b.className = finding.className();
			}
			// 대표가 분석 사실이 없는 건이면 다른 건의 것을 가져옵니다.
			if (finding.facts() != null) {
				for (Map.Entry<String, Object> fact : finding.facts().entrySet()) {
					if (!b.facts.containsKey(fact.getKey())) {
						b.facts.put(fact.getKey(), fact.getValue());
					}
				}
			}
		}
		b.facts.put(FindingMembers.KEY, members);
		return b.build();
	}

	/** 대표로 삼는 순서: 심한 것, 메소드를 아는 것, 앞 줄, 도구·규칙·id 순 */
	private static boolean before(Finding left, Finding right) {
		int order = FindingLevel.of(left.level()).compareTo(FindingLevel.of(right.level()));
		if (order == 0) {
			order = Boolean.compare(methodOf(left) == null, methodOf(right) == null);
		}
		if (order == 0) {
			order = Integer.compare(left.line() == null ? Integer.MAX_VALUE : left.line(),
					right.line() == null ? Integer.MAX_VALUE : right.line());
		}
		if (order == 0) {
			order = (left.tool() + "|" + left.rule() + "|" + left.id()).compareTo(right.tool() + "|" + right.rule() + "|" + right.id());
		}
		return order < 0;
	}

	private static String value(Finding finding, String column) {
		boolean component = Finding.COMPONENT.equals(finding.targetKind());
		if (LOCATION.equals(column)) {
			return component ? "component|" + finding.component() + "|" + finding.componentVersion() : "source|" + finding.file();
		}
		if (FindingShape.KEY.equals(column)) {
			return FindingShape.forMerge(finding);
		}
		if ("rule".equals(column)) {
			return finding.rule();
		}
		if ("tool".equals(column)) {
			return finding.tool();
		}
		if ("category".equals(column)) {
			return finding.category();
		}
		if ("file".equals(column)) {
			return finding.file();
		}
		if ("method".equals(column)) {
			return Objects.toString(typeOf(finding), "") + "." + methodOf(finding);
		}
		if ("line".equals(column)) {
			return String.valueOf(finding.line());
		}
		if ("component".equals(column)) {
			return finding.component();
		}
		if ("className".equals(column)) {
			return finding.className();
		}
		throw new IllegalArgumentException("합치기 키로 쓸 수 없는 칸입니다: " + column);
	}

}
