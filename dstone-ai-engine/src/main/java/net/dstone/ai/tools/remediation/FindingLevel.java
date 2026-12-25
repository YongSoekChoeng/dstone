package net.dstone.ai.tools.remediation;

import java.util.Locale;

/**
 * <pre>
 * 점검 도구마다 다른 심각도를 네 단계(high, medium, low, info)로 맞춘 값입니다.
 * 도구가 어떤 낱말을 쓰는지는 형식 부품(format)이 알고, 여기에는 어느 형식에나 통하는 것만 둡니다.
 * </pre>
 */
public enum FindingLevel {

	HIGH, MEDIUM, LOW, INFO;

	/**
	 * <pre>
	 * 고정 형식에 적는 글자(소문자)입니다.
	 * </pre>
	 */
	public String value() {
		return name().toLowerCase(Locale.ROOT);
	}

	/**
	 * <pre>
	 * 고정 형식의 글자를 단계로 바꿉니다. 비었거나 모르는 글자면 info입니다.
	 * </pre>
	 */
	public static FindingLevel of(String value) {
		for (FindingLevel level : values()) {
			if (level.value().equals(value)) {
				return level;
			}
		}
		return INFO;
	}

	/**
	 * <pre>
	 * 0~10 점수(CVSS 방식)를 단계로 바꿉니다. 7 이상 high, 4 이상 medium, 0보다 크면 low, 그 밖은 info입니다.
	 * </pre>
	 */
	public static FindingLevel fromScore(double score) {
		if (score >= 7.0) {
			return HIGH;
		}
		if (score >= 4.0) {
			return MEDIUM;
		}
		return score > 0 ? LOW : INFO;
	}

}
