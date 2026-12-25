package net.dstone.ai.tools.remediation.recipe;

import java.util.List;
import java.util.Map;

/**
 * <pre>
 * 예외 설정에 적을 검출 하나입니다. 합친 건은 원래 건마다 하나씩 만듭니다. related는 같은 검출로 묶여 나온 다른 파일(file, purl)입니다.
 * </pre>
 */
public record Suppression(String tool, String rule, String file, Integer line, String className, String methodName, String component,
		String purl, String message, String reason, List<Map<?, ?>> related) {

	public Suppression withReason(String text) {
		return new Suppression(tool, rule, file, line, className, methodName, component, purl, message, text, related);
	}

}
