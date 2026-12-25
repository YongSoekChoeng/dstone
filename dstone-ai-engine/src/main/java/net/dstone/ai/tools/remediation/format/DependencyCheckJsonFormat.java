package net.dstone.ai.tools.remediation.format;

import java.io.File;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.tools.remediation.Finding;
import net.dstone.ai.tools.remediation.FindingLevel;

/**
 * <pre>
 * OWASP Dependency-Check의 JSON 보고서를 읽습니다.
 * 같은 도구의 SARIF 출력에는 취약한 버전 범위, CWE, 라이브러리 버전이 없어서 해결 버전을 계산할 수 없습니다. 그래서 따로 둡니다.
 * </pre>
 */
public class DependencyCheckJsonFormat implements FindingFormat {

	private static final ObjectMapper MAPPER = new ObjectMapper();

	private static final String[] RANGE_FIELDS = { "versionStartIncluding", "versionStartExcluding", "versionEndIncluding",
			"versionEndExcluding" };

	@Override
	public String name() {
		return "dependency-check-json";
	}

	@Override
	public boolean accepts(File file) {
		Map<String, JsonToken> fields = JsonShape.topFields(file);
		return fields.containsKey("reportSchema") && fields.get("dependencies") == JsonToken.START_ARRAY;
	}

	@Override
	public void read(File file, FindingSink sink) throws IOException {
		JsonNode root = MAPPER.readTree(file);
		String version = JsonShape.text(root.path("scanInfo"), "engineVersion");
		for (JsonNode dependency : root.path("dependencies")) {
			for (JsonNode vulnerability : dependency.path("vulnerabilities")) {
				sink.accept(toFinding(dependency, vulnerability, version));
			}
		}
	}

	private Finding toFinding(JsonNode dependency, JsonNode vulnerability, String version) {
		Finding.Builder b = new Finding.Builder();
		b.tool = "dependency-check";
		b.toolVersion = version;
		b.targetKind = Finding.COMPONENT;
		b.rule = JsonShape.text(vulnerability, "name");
		b.category = "vulnerable-component";
		b.severity = JsonShape.text(vulnerability, "severity");
		b.level = levelOf(vulnerability);
		b.file = JsonShape.text(dependency, "fileName");
		b.component = b.file;
		b.purl = JsonShape.text(dependency.path("packages").path(0), "id");
		setNameAndVersion(b);
		b.message = JsonShape.text(vulnerability, "description");
		b.sourceKey = b.file + "|" + b.rule;

		List<String> cwes = new ArrayList<String>();
		for (JsonNode cwe : vulnerability.path("cwes")) {
			cwes.add(cwe.asText());
		}
		if (!cwes.isEmpty()) {
			b.raw.put("cwe", cwes);
		}
		List<Map<String, String>> affected = affectedRanges(vulnerability);
		if (!affected.isEmpty()) {
			b.raw.put("affected", affected);
		}
		String url = JsonShape.text(vulnerability.path("references").path(0), "url");
		if (url != null) {
			b.raw.put("helpUri", url);
		}
		// 이 항목 아래로 묶여 나온 다른 파일. 예외 설정은 이것들도 함께 적어야 합니다(안 그러면 그 파일에 다시 나옵니다).
		List<Map<String, String>> related = new ArrayList<Map<String, String>>();
		for (JsonNode item : dependency.path("relatedDependencies")) {
			Map<String, String> other = new LinkedHashMap<String, String>();
			if (JsonShape.text(item, "fileName") != null) {
				other.put("file", JsonShape.text(item, "fileName"));
			}
			String purl = JsonShape.text(item.path("packageIds").path(0), "id");
			if (purl != null) {
				other.put("purl", purl);
			}
			if (!other.isEmpty()) {
				related.add(other);
			}
		}
		if (!related.isEmpty()) {
			b.raw.put("related", related);
		}
		return b.build();
	}

	/**
	 * <pre>
	 * 이 라이브러리에 걸린 제품(vulnerabilityIdMatched인 항목의 vendor:product)의 버전 범위를 담습니다.
	 * 걸린 범위 하나만 남기면, 다른 가지의 버전(예: 다음 minor)이 취약한지 알 수 없어 해결 버전을 잘못 고를 수 있습니다.
	 * </pre>
	 */
	private static List<Map<String, String>> affectedRanges(JsonNode vulnerability) {
		Set<String> products = new HashSet<String>();
		for (JsonNode item : vulnerability.path("vulnerableSoftware")) {
			JsonNode software = item.path("software");
			if ("true".equals(JsonShape.text(software, "vulnerabilityIdMatched"))) {
				products.add(productOf(JsonShape.text(software, "id")));
			}
		}
		List<Map<String, String>> ranges = new ArrayList<Map<String, String>>();
		for (JsonNode item : vulnerability.path("vulnerableSoftware")) {
			JsonNode software = item.path("software");
			String id = JsonShape.text(software, "id");
			if (!products.contains(productOf(id))) {
				continue;
			}
			Map<String, String> range = new LinkedHashMap<String, String>();
			for (String field : RANGE_FIELDS) {
				String value = JsonShape.text(software, field);
				if (value != null) {
					range.put(field, value);
				}
			}
			if (!range.isEmpty()) {
				range.put("id", id);
				ranges.add(range);
			}
		}
		return ranges;
	}

	/** cpe:2.3:a:vendor:product:... 에서 vendor:product만. 그 모양이 아니면 전체 글자입니다. */
	private static String productOf(String cpe) {
		String[] parts = String.valueOf(cpe).split(":");
		return parts.length > 4 && "cpe".equals(parts[0]) ? parts[3] + ":" + parts[4] : String.valueOf(cpe);
	}

	/**
	 * <pre>
	 * purl(pkg:종류/묶음/이름@버전)이 있으면 라이브러리 이름과 버전을 거기서 읽습니다. 없으면 파일 이름만 남습니다.
	 * </pre>
	 */
	private static void setNameAndVersion(Finding.Builder b) {
		if (b.purl == null || !b.purl.startsWith("pkg:")) {
			return;
		}
		String text = b.purl.substring(4);
		int extra = text.indexOf('?');
		if (extra >= 0) {
			text = text.substring(0, extra);
		}
		int at = text.lastIndexOf('@');
		if (at >= 0) {
			b.componentVersion = URLDecoder.decode(text.substring(at + 1), StandardCharsets.UTF_8);
			text = text.substring(0, at);
		}
		int slash = text.indexOf('/');
		if (slash < 0) {
			return;
		}
		String type = text.substring(0, slash);
		String name = URLDecoder.decode(text.substring(slash + 1), StandardCharsets.UTF_8);
		b.component = "maven".equals(type) ? name.replace('/', ':') : name;
	}

	private static FindingLevel levelOf(JsonNode vulnerability) {
		String severity = JsonShape.text(vulnerability, "severity");
		String word = severity == null ? "" : severity.toUpperCase(Locale.ROOT);
		if ("CRITICAL".equals(word) || "HIGH".equals(word)) {
			return FindingLevel.HIGH;
		}
		if ("MEDIUM".equals(word) || "MODERATE".equals(word)) {
			return FindingLevel.MEDIUM;
		}
		if ("LOW".equals(word)) {
			return FindingLevel.LOW;
		}
		double score = vulnerability.path("cvssv3").path("baseScore").asDouble(vulnerability.path("cvssv2").path("score").asDouble(0));
		return FindingLevel.fromScore(score);
	}

}
