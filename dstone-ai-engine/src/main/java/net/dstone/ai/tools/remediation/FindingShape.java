package net.dstone.ai.tools.remediation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * <pre>
 * 검출의 "고칠 모양"을 정합니다. 합치기와 묶기가 같은 기준을 씁니다.
 * 모양 표(규칙 → 모양 이름)가 채워 준 facts.shape이 있으면 그것이 먼저입니다. 표는 데이터라 코드에 규칙 이름이 없습니다.
 * </pre>
 */
final class FindingShape {

	/** facts 안에서 모양 이름을 두는 이름 */
	static final String KEY = "shape";

	private FindingShape() {
	}

	/** 모양 표로 정한 이름. 없으면 null입니다. */
	static String named(Finding finding) {
		Object shape = finding.facts() == null ? null : finding.facts().get(KEY);
		return shape == null ? null : String.valueOf(shape);
	}

	/**
	 * <pre>
	 * 합칠 때의 모양입니다. 소스 검출은 모양 이름 → CWE(약점 분류 번호) → 규칙 순서로 정합니다.
	 * 라이브러리 검출은 규칙(취약점 번호)입니다. 약점 분류로 보면 서로 다른 취약점이 하나로 합쳐집니다.
	 * </pre>
	 */
	static String forMerge(Finding finding) {
		String named = named(finding);
		if (named != null) {
			return named;
		}
		if (Finding.SOURCE.equals(finding.targetKind()) && finding.raw() != null && finding.raw().get("cwe") instanceof List) {
			List<String> cwes = new ArrayList<String>();
			for (Object cwe : (List<?>) finding.raw().get("cwe")) {
				cwes.add(String.valueOf(cwe));
			}
			if (!cwes.isEmpty()) {
				cwes.sort(String.CASE_INSENSITIVE_ORDER);
				return String.join(",", cwes);
			}
		}
		return String.valueOf(finding.rule());
	}

	/** 묶을 때의 모양입니다. 고치는 법이 규칙마다 다를 수 있어 CWE로는 넓히지 않습니다. */
	static String forGroup(Finding finding) {
		String named = named(finding);
		return named != null ? named : String.valueOf(finding.rule());
	}

	/** 규칙 → 모양 표를 facts.shape에 적은 새 검출을 돌려줍니다. 표에 없으면 그대로입니다. */
	static Finding apply(Finding finding, Map<String, String> shapeByRule) {
		String shape = shapeByRule.get(finding.rule());
		if (shape == null) {
			return finding;
		}
		Finding.Builder b = finding.toBuilder();
		b.facts.put(KEY, shape);
		return b.build();
	}

}
