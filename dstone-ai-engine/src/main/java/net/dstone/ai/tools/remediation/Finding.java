package net.dstone.ai.tools.remediation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * <pre>
 * 검출 한 건의 고정 형식입니다. 점검 도구가 무엇이든 변환한 뒤에는 모두 이 모양이고, 파일에는 한 건이 JSON 한 줄로 남습니다.
 *
 *   id                 회차 안에서 하나뿐인 값(도구·원본 키·위치로 만든 해시)
 *   tool, toolVersion  점검 도구 이름과 버전. 값으로만 들고 있고, 이 값으로 처리를 나누지 않습니다
 *   rule, ruleName, category, severity   도구가 준 규칙과 분류, 심각도(원래 값)
 *   level              심각도를 네 단계로 맞춘 값(FindingLevel)
 *   targetKind         source(소스 위치) 또는 component(라이브러리)
 *   file, line, endLine   소스 루트 기준 상대경로와 줄
 *   className, methodName  원본에 있을 때만
 *   component, componentVersion, purl   라이브러리 이름·버전
 *   message            도구가 적은 설명
 *   sourceKey          원본 안에서 같은 건을 가리키는 키
 *   raw                원본 속성 가운데 뒤에서 쓸 것(도움말 링크, CWE, 영향 범위)
 *   facts              뒤 단계가 덧붙이는 사실
 *   groupKey, disposition   뒤 단계의 묶음 키와 처리 결과
 * </pre>
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@JsonIgnoreProperties(ignoreUnknown = true)
public record Finding(String id, String tool, String toolVersion, String rule, String ruleName, String category, String severity,
		String level, String targetKind, String file, Integer line, Integer endLine, String className, String methodName,
		String component, String componentVersion, String purl, String message, String sourceKey, Map<String, Object> raw,
		Map<String, Object> facts, String groupKey, String disposition) {

	/** 소스의 한 위치를 가리키는 검출 */
	public static final String SOURCE = "source";

	/** 라이브러리(구성요소)를 가리키는 검출 */
	public static final String COMPONENT = "component";

	/**
	 * <pre>
	 * 변환할 때 칸을 하나씩 채워 Finding을 만드는 도우미입니다. 칸이 많아 생성자를 직접 부르면 순서를 헷갈리기 쉬워서 둡니다.
	 * </pre>
	 */
	public static final class Builder {
		public String id;
		public String tool;
		public String toolVersion;
		public String rule;
		public String ruleName;
		public String category;
		public String severity;
		public FindingLevel level = FindingLevel.INFO;
		public String targetKind = SOURCE;
		public String file;
		public Integer line;
		public Integer endLine;
		public String className;
		public String methodName;
		public String component;
		public String componentVersion;
		public String purl;
		public String message;
		public String sourceKey;
		public final Map<String, Object> raw = new LinkedHashMap<String, Object>();
		public final Map<String, Object> facts = new LinkedHashMap<String, Object>();
		public String groupKey;
		public String disposition;

		/**
		 * <pre>
		 * 채운 값으로 Finding을 만듭니다.
		 * </pre>
		 */
		public Finding build() {
			return new Finding(id, tool, toolVersion, rule, ruleName, category, severity, level.value(), targetKind, file, line,
					endLine, className, methodName, component, componentVersion, purl, message, sourceKey, raw, facts, groupKey, disposition);
		}
	}

	/**
	 * <pre>
	 * 지금 값을 그대로 담은 Builder를 돌려줍니다. 몇 칸만 바꾼 새 Finding을 만들 때 씁니다.
	 * </pre>
	 */
	public Builder toBuilder() {
		Builder b = new Builder();
		b.id = id;
		b.tool = tool;
		b.toolVersion = toolVersion;
		b.rule = rule;
		b.ruleName = ruleName;
		b.category = category;
		b.severity = severity;
		b.level = FindingLevel.of(level);
		b.targetKind = targetKind;
		b.file = file;
		b.line = line;
		b.endLine = endLine;
		b.className = className;
		b.methodName = methodName;
		b.component = component;
		b.componentVersion = componentVersion;
		b.purl = purl;
		b.message = message;
		b.sourceKey = sourceKey;
		if (raw != null) {
			b.raw.putAll(raw);
		}
		if (facts != null) {
			b.facts.putAll(facts);
		}
		b.groupKey = groupKey;
		b.disposition = disposition;
		return b;
	}

	/**
	 * <pre>
	 * 파일 경로와 id를 바꿔 끼운 새 Finding을 돌려줍니다. 변환의 마지막에 씁니다.
	 * </pre>
	 */
	public Finding withFileAndId(String newFile, String newId) {
		return new Finding(newId, tool, toolVersion, rule, ruleName, category, severity, level, targetKind, newFile, line, endLine,
				className, methodName, component, componentVersion, purl, message, sourceKey, raw, facts, groupKey, disposition);
	}

	/**
	 * <pre>
	 * 같은 건이면 다시 변환해도 같아지는 id를 만듭니다.
	 * 원본 키가 같은데 위치가 다른 건이 있을 수 있어, 도구·규칙·원본 키·위치를 모두 넣어 해시합니다.
	 * </pre>
	 */
	public String hashId() {
		String text = String.join("\u0001", String.valueOf(tool), String.valueOf(rule), String.valueOf(sourceKey),
				String.valueOf(file), String.valueOf(line), String.valueOf(component), String.valueOf(componentVersion),
				String.valueOf(className), String.valueOf(methodName), String.valueOf(message));
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest, 0, 8);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

}
