package net.dstone.ai.tools.remediation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * <pre>
 * 검출을 키 칸이 같은 것끼리 묶습니다. 사람이 승인하고 Agent가 판정하는 단위가 이 묶음입니다.
 *
 * 기본 키는 [disposition, fixUnit]입니다.
 *   disposition  정책으로 이미 정한 처리(정하지 않은 것은 빈 값). 정한 것과 남은 것이 섞이지 않게 합니다
 *   fixUnit      고치는 단위. 라이브러리 검출은 구성요소(라이브러리), 소스 검출은 고칠 모양(FindingShape.forGroup)
 * 그 밖에 targetKind, rule, tool, category, level, component, componentVersion, file, facts.이름을 적을 수 있습니다.
 *
 * 묶음은 건수가 많은 순서(같으면 키 글자 순)이고, 표본은 여러 파일에서 고르게 뽑습니다. 무작위가 없어 같은 입력이면 늘 같습니다.
 * </pre>
 */
public final class FindingGroups {

	public static final List<String> DEFAULT_KEYS = Arrays.asList("disposition", "fixUnit");

	private static final int MESSAGE_LENGTH = 200;

	private FindingGroups() {
	}

	/**
	 * <pre>
	 * 묶음 목록과, 입력 순서 그대로의 검출마다 붙일 묶음 키를 돌려줍니다.
	 * </pre>
	 */
	public static Result group(List<Finding> findings, List<String> keys, int sampleSize) {
		List<String> columns = keys == null || keys.isEmpty() ? DEFAULT_KEYS : keys;
		Map<String, List<Finding>> members = new TreeMap<String, List<Finding>>();
		Map<String, Map<String, Object>> values = new LinkedHashMap<String, Map<String, Object>>();
		List<String> keyOfFinding = new ArrayList<String>();
		for (Finding finding : findings) {
			Map<String, Object> key = new LinkedHashMap<String, Object>();
			StringBuilder text = new StringBuilder();
			for (String column : columns) {
				String value = value(finding, column);
				key.put(column, value);
				// 첫 값이 빈 글자여도 구분자가 빠지지 않게 칸 수로 봅니다.
				if (key.size() > 1) {
					text.append(" | ");
				}
				text.append(value);
			}
			String groupKey = text.toString();
			if (!members.containsKey(groupKey)) {
				members.put(groupKey, new ArrayList<Finding>());
				values.put(groupKey, key);
			}
			members.get(groupKey).add(finding);
			keyOfFinding.add(groupKey);
		}

		List<Map.Entry<String, List<Finding>>> ordered = new ArrayList<Map.Entry<String, List<Finding>>>(members.entrySet());
		// TreeMap이라 이미 키 순서입니다. 정렬은 순서를 지키므로 건수만 견줍니다.
		ordered.sort(new Comparator<Map.Entry<String, List<Finding>>>() {
			@Override
			public int compare(Map.Entry<String, List<Finding>> left, Map.Entry<String, List<Finding>> right) {
				return Integer.compare(right.getValue().size(), left.getValue().size());
			}
		});

		List<Map<String, Object>> groups = new ArrayList<Map<String, Object>>();
		for (Map.Entry<String, List<Finding>> entry : ordered) {
			groups.add(describe(String.format("G%04d", groups.size() + 1), entry.getKey(), values.get(entry.getKey()),
					entry.getValue(), sampleSize));
		}
		return new Result(columns, groups, keyOfFinding);
	}

	/** 묶은 결과 */
	public record Result(List<String> keys, List<Map<String, Object>> groups, List<String> keyOfFinding) {
	}

	private static Map<String, Object> describe(String id, String groupKey, Map<String, Object> key, List<Finding> findings,
			int sampleSize) {
		Map<String, List<Finding>> byFile = new TreeMap<String, List<Finding>>();
		Set<String> rules = new LinkedHashSet<String>();
		Set<String> tools = new LinkedHashSet<String>();
		List<String> ids = new ArrayList<String>();
		int originals = 0;
		for (Finding finding : findings) {
			String file = String.valueOf(finding.file());
			if (!byFile.containsKey(file)) {
				byFile.put(file, new ArrayList<Finding>());
			}
			byFile.get(file).add(finding);
			ids.add(finding.id());
			for (Map<String, Object> member : FindingMembers.of(finding)) {
				originals++;
				rules.add(String.valueOf(member.get("rule")));
				tools.add(String.valueOf(member.get("tool")));
			}
		}
		Map<String, Object> group = new LinkedHashMap<String, Object>();
		group.put("id", id);
		group.put("groupKey", groupKey);
		group.put("key", key);
		group.put("count", findings.size());
		group.put("originalCount", originals);
		group.put("fileCount", byFile.size());
		group.put("rules", new ArrayList<String>(rules));
		group.put("tools", new ArrayList<String>(tools));
		group.put("samples", samples(new ArrayList<List<Finding>>(byFile.values()), sampleSize));
		group.put("ids", ids);
		return group;
	}

	/**
	 * <pre>
	 * 파일별 목록에서 size개를 고르게 뽑습니다. 파일이 size보다 많으면 파일 목록에서 같은 간격으로, 적으면 파일마다 돌아가며 뽑습니다.
	 * 무작위가 없어 같은 입력이면 늘 같습니다.
	 * </pre>
	 */
	public static <T> List<T> spread(List<List<T>> files, int size) {
		List<T> picked = new ArrayList<T>();
		if (files.size() >= size) {
			for (int i = 0; i < size; i++) {
				picked.add(files.get((int) ((long) i * files.size() / size)).get(0));
			}
		} else {
			boolean more = true;
			for (int round = 0; more && picked.size() < size; round++) {
				more = false;
				for (List<T> file : files) {
					if (round < file.size() && picked.size() < size) {
						picked.add(file.get(round));
						more = true;
					}
				}
			}
		}
		return picked;
	}

	private static List<Map<String, Object>> samples(List<List<Finding>> files, int size) {
		List<Finding> picked = spread(files, size);
		List<Map<String, Object>> samples = new ArrayList<Map<String, Object>>();
		for (Finding finding : picked) {
			Map<String, Object> sample = new LinkedHashMap<String, Object>();
			sample.put("id", finding.id());
			sample.put("rule", finding.rule());
			sample.put("file", finding.file());
			sample.put("line", finding.line());
			sample.put("methodName", finding.methodName());
			String message = finding.message();
			sample.put("message", message == null || message.length() <= MESSAGE_LENGTH ? message
					: message.substring(0, MESSAGE_LENGTH));
			samples.add(sample);
		}
		return samples;
	}

	private static String value(Finding finding, String column) {
		if ("disposition".equals(column)) {
			return finding.disposition() == null ? "" : finding.disposition();
		}
		if ("fixUnit".equals(column)) {
			return Finding.COMPONENT.equals(finding.targetKind()) ? String.valueOf(finding.component())
					: FindingShape.forGroup(finding);
		}
		if (column.startsWith("facts.")) {
			Object value = finding.facts() == null ? null : finding.facts().get(column.substring(6));
			return value == null ? "" : String.valueOf(value);
		}
		Object value;
		if ("targetKind".equals(column)) {
			value = finding.targetKind();
		} else if ("rule".equals(column)) {
			value = finding.rule();
		} else if ("tool".equals(column)) {
			value = finding.tool();
		} else if ("category".equals(column)) {
			value = finding.category();
		} else if ("level".equals(column)) {
			value = finding.level();
		} else if ("component".equals(column)) {
			value = finding.component();
		} else if ("componentVersion".equals(column)) {
			value = finding.componentVersion();
		} else if ("file".equals(column)) {
			value = finding.file();
		} else {
			throw new IllegalArgumentException("묶음 키로 쓸 수 없는 칸입니다: " + column);
		}
		return value == null ? "" : String.valueOf(value);
	}

}
