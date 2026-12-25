package net.dstone.ai.tools.remediation.recipe;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiFunction;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.tools.remediation.Finding;
import net.dstone.ai.tools.remediation.FindingMembers;

/**
 * <pre>
 * 승인된 묶음 판정 가운데 "걸러낸다"는 것을 도구별 예외 파일로 씁니다.
 *
 * 결정 파일(JSON):
 * { "decisions": [
 *     { "groupId": "G0001",           묶음 파일의 id (groupKey로 적어도 됨)
 *       "disposition": "accept",      처리 결과(값은 자유. 여기서는 보지 않음)
 *       "suppress": true,             true인 것만 예외 파일에 적음
 *       "reason": "왜 거르는지" } ] }  suppress면 꼭 있어야 함
 * 승인된 것만 적어 넘깁니다.
 * </pre>
 */
public final class SuppressionWriter {

	private static final ObjectMapper MAPPER = new ObjectMapper();

	private SuppressionWriter() {
	}

	public static Map<String, Object> write(File groupFile, File decisionsFile, List<Finding> findings, File outputDir,
			List<String> formats) throws IOException {
		return write(groupFile, MAPPER.readTree(decisionsFile), findings, outputDir, formats);
	}

	/** 결정을 파일 대신 값({decisions: [...]})으로 받습니다. */
	public static Map<String, Object> write(File groupFile, JsonNode decisions, List<Finding> findings, File outputDir,
			List<String> formats) throws IOException {
		if (formats == null || formats.isEmpty()) {
			throw new IllegalArgumentException("formats가 비었습니다.");
		}
		List<SuppressionFormat> parts = new ArrayList<SuppressionFormat>();
		for (String name : formats) {
			parts.add(SuppressionFormats.of(name));
		}
		Map<String, String> reasons = reasons(MAPPER.readTree(groupFile), decisions);

		List<Suppression> chosen = new ArrayList<Suppression>();
		List<Suppression> others = new ArrayList<Suppression>();
		Set<String> found = new LinkedHashSet<String>();
		for (Finding finding : findings) {
			String reason = reasons.get(finding.id());
			if (reason != null) {
				found.add(finding.id());
			}
			for (Map<String, Object> member : FindingMembers.of(finding)) {
				Object line = member.get("line");
				Suppression item = new Suppression(String.valueOf(member.get("tool")), String.valueOf(member.get("rule")),
						finding.file(), line instanceof Number ? ((Number) line).intValue() : null, finding.className(),
						finding.methodName(), finding.component(), finding.purl(), finding.message(), reason, related(finding));
				(reason == null ? others : chosen).add(item);
			}
		}
		if (found.size() != reasons.size()) {
			throw new IllegalArgumentException("묶음 파일의 검출 가운데 검출 목록에 없는 것이 " + (reasons.size() - found.size())
					+ "건 있습니다. 묶음을 만든 검출 목록을 넘기세요.");
		}

		Files.createDirectories(outputDir.toPath());
		List<Map<String, Object>> files = new ArrayList<Map<String, Object>>();
		Set<Suppression> covered = new LinkedHashSet<Suppression>();
		for (SuppressionFormat part : parts) {
			files.add(write(part, chosen, others, outputDir, covered));
		}
		Map<String, Integer> uncovered = new TreeMap<String, Integer>();
		for (Suppression item : chosen) {
			if (!covered.contains(item)) {
				uncovered.merge(item.tool(), 1, SUM);
			}
		}
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("suppressedFindings", found.size());
		result.put("suppressedRecords", chosen.size());
		result.put("files", files);
		// 고른 형식이 다루지 못했거나 적을 칸(클래스, 파일)이 없어 예외 파일에 못 적은 건
		result.put("uncovered", uncovered);
		return result;
	}

	private static Map<String, Object> write(SuppressionFormat part, List<Suppression> chosen, List<Suppression> others,
			File outputDir, Set<Suppression> covered) throws IOException {
		Map<String, Suppression> entries = new LinkedHashMap<String, Suppression>();
		Map<String, Set<String>> texts = new HashMap<String, Set<String>>();
		int records = 0;
		for (Suppression item : chosen) {
			String scope = part.handles(item.tool()) ? part.scope(item) : null;
			if (scope == null) {
				continue;
			}
			records++;
			covered.add(item);
			if (!entries.containsKey(scope)) {
				entries.put(scope, item);
				texts.put(scope, new LinkedHashSet<String>());
			}
			texts.get(scope).add(item.reason());
		}
		List<Suppression> items = new ArrayList<Suppression>();
		for (Map.Entry<String, Suppression> entry : entries.entrySet()) {
			items.add(entry.getValue().withReason(String.join(" / ", texts.get(entry.getKey()))));
		}
		int collateral = 0;
		for (Suppression item : others) {
			if (part.handles(item.tool())) {
				for (String scope : part.scopesMatching(item)) {
					if (entries.containsKey(scope)) {
						collateral++;
						break;
					}
				}
			}
		}
		File file = new File(outputDir, part.fileName());
		Files.writeString(file.toPath(), part.write(items), StandardCharsets.UTF_8);
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("format", part.name());
		result.put("file", file.getAbsolutePath());
		result.put("entries", items.size());
		result.put("records", records);
		// 거르기로 하지 않았는데 같은 설정에 함께 걸리는 건
		result.put("collateral", collateral);
		return result;
	}

	private static List<Map<?, ?>> related(Finding finding) {
		List<Map<?, ?>> related = new ArrayList<Map<?, ?>>();
		Object value = finding.raw() == null ? null : finding.raw().get("related");
		if (value instanceof List) {
			for (Object item : (List<?>) value) {
				related.add((Map<?, ?>) item);
			}
		}
		return related;
	}

	/** 검출 id → 사유 */
	private static Map<String, String> reasons(JsonNode groups, JsonNode decisions) {
		Map<String, JsonNode> byId = new LinkedHashMap<String, JsonNode>();
		for (JsonNode group : groups.path("groups")) {
			byId.put(group.path("id").asText(), group);
			byId.put(group.path("groupKey").asText(), group);
		}
		if (!decisions.path("decisions").isArray()) {
			throw new IllegalArgumentException("결정 파일 맨 위에 decisions 목록이 있어야 합니다.");
		}
		Map<String, String> reasons = new LinkedHashMap<String, String>();
		for (JsonNode decision : decisions.path("decisions")) {
			if (!decision.path("suppress").asBoolean()) {
				continue;
			}
			String key = decision.hasNonNull("groupId") ? decision.path("groupId").asText() : decision.path("groupKey").asText();
			JsonNode group = byId.get(key);
			if (group == null) {
				throw new IllegalArgumentException("묶음 파일에 없는 묶음입니다: " + key);
			}
			String reason = decision.path("reason").asText("").trim();
			if (reason.isEmpty()) {
				throw new IllegalArgumentException("거르는 결정에는 reason이 있어야 합니다: " + key);
			}
			for (JsonNode id : group.path("ids")) {
				reasons.put(id.asText(), reason);
			}
		}
		return reasons;
	}

	private static final BiFunction<Integer, Integer, Integer> SUM = new BiFunction<Integer, Integer, Integer>() {
		@Override
		public Integer apply(Integer left, Integer right) {
			return left + right;
		}
	};

}
