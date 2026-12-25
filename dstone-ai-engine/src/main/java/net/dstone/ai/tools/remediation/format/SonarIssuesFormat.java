package net.dstone.ai.tools.remediation.format;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.tools.remediation.Finding;
import net.dstone.ai.tools.remediation.FindingLevel;

/**
 * <pre>
 * SonarQube의 issues 조회 응답(/api/issues/search) JSON을 읽습니다.
 * 한 번에 받을 수 있는 건수에 한계가 있어 여러 파일로 나눠 받을 수 있습니다. 파일마다 그대로 읽으면 됩니다.
 * </pre>
 */
public class SonarIssuesFormat implements FindingFormat {

	private static final ObjectMapper MAPPER = new ObjectMapper();

	@Override
	public String name() {
		return "sonar-issues";
	}

	@Override
	public boolean accepts(File file) {
		Map<String, JsonToken> fields = JsonShape.topFields(file);
		return fields.get("issues") == JsonToken.START_ARRAY && (fields.containsKey("total") || fields.containsKey("paging"));
	}

	@Override
	public void read(File file, FindingSink sink) throws IOException {
		JsonNode root = MAPPER.readTree(file);
		Map<String, String> ruleNames = new HashMap<String, String>();
		for (JsonNode rule : root.path("rules")) {
			ruleNames.put(rule.path("key").asText(), JsonShape.text(rule, "name"));
		}
		JsonNode issues = root.path("issues");
		int total = root.path("total").asInt(root.path("paging").path("total").asInt(0));
		if (total > issues.size()) {
			sink.warn(file.getName() + ": 전체 " + total + "건 가운데 " + issues.size() + "건만 들어 있습니다. 나머지 쪽도 받았는지 확인하세요.");
		}
		for (JsonNode issue : issues) {
			sink.accept(toFinding(issue, ruleNames));
		}
	}

	private Finding toFinding(JsonNode issue, Map<String, String> ruleNames) {
		Finding.Builder b = new Finding.Builder();
		b.tool = "sonarqube";
		b.rule = JsonShape.text(issue, "rule");
		b.ruleName = ruleNames.get(b.rule);
		b.category = JsonShape.text(issue, "type");
		b.severity = JsonShape.text(issue, "severity");
		b.level = levelOf(b.severity);
		// component는 "프로젝트키:상대경로" 모양입니다. 콜론이 없으면 파일이 아니라 프로젝트 전체에 대한 것입니다.
		String component = JsonShape.text(issue, "component");
		if (component != null && component.indexOf(':') >= 0) {
			b.file = component.substring(component.lastIndexOf(':') + 1);
		}
		b.line = JsonShape.number(issue, "line");
		b.endLine = JsonShape.number(issue.path("textRange"), "endLine");
		b.message = JsonShape.text(issue, "message");
		b.sourceKey = JsonShape.text(issue, "key");
		List<String> tags = new ArrayList<String>();
		for (JsonNode tag : issue.path("tags")) {
			tags.add(tag.asText());
		}
		if (!tags.isEmpty()) {
			b.raw.put("tags", tags);
		}
		String status = JsonShape.text(issue, "status");
		if (status != null) {
			b.raw.put("status", status);
		}
		return b.build();
	}

	private static FindingLevel levelOf(String severity) {
		if ("BLOCKER".equals(severity) || "CRITICAL".equals(severity)) {
			return FindingLevel.HIGH;
		}
		if ("MAJOR".equals(severity)) {
			return FindingLevel.MEDIUM;
		}
		return "MINOR".equals(severity) ? FindingLevel.LOW : FindingLevel.INFO;
	}

}
