package net.dstone.ai.tools.remediation;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;
import net.dstone.ai.tools.remediation.recipe.SuppressionWriter;

/**
 * <pre>
 * 승인된 걸러내기 판정을 점검 도구의 예외 설정 파일로 쓰는 Tool입니다. 일은 SuppressionWriter가 합니다.
 * </pre>
 */
@AiTool(stepOnly = true)
public class SuppressionTool {

	/**
	 * <pre>
	 * YAML 예:
	 *   tool: writeSuppressions
	 *   with: { groupFile: "${input}/remediation/groups.json", decisionsFile: "${input}/remediation/decisions.json",
	 *           findingsFile: "${input}/remediation/merged.jsonl", outputDir: "${input}/dev-resources/suppressions",
	 *           formats: [ findbugs-filter, dependency-check-xml, sonar-properties ] }
	 * </pre>
	 */
	@ReplaySafe(read = { "groupFile", "decisionsFile", "findingsFile" }, write = { "outputDir" })
	@Tool(description = "걸러낼 묶음의 검출을 formats의 예외 설정 파일로 outputDir에 쓴다. 걸러낼 묶음은 where(묶음의 조건, 사유는 묶음의 reason) 또는 결정 파일(decisionsFile, suppress가 true인 것)로 정한다. 형식: findbugs-filter, dependency-check-xml, sonar-properties, sarif. 함께 걸리는 건(collateral)과 못 적은 건(uncovered)을 돌려준다.")
	public Map<String, Object> writeSuppressions(
			@ToolParam(description = "묶음 파일(groupFindings나 applyJudgements의 결과) 절대경로") String groupFile,
			@ToolParam(required = false, description = "결정 파일 절대경로: {decisions:[{groupId, disposition, suppress, reason}]}") String decisionsFile,
			@ToolParam(description = "묶음을 만든 검출 목록의 절대경로") String findingsFile,
			@ToolParam(description = "예외 파일을 쓸 폴더 절대경로") String outputDir,
			@ToolParam(description = "예외 형식 이름 목록") List<String> formats,
			@ToolParam(required = false, description = "걸러낼 묶음의 조건. decisionsFile 대신 쓴다") Map<String, Object> where) {
		try {
			boolean selecting = where != null && !where.isEmpty();
			for (String path : new String[] { groupFile, selecting ? groupFile : decisionsFile, findingsFile }) {
				if (path == null || !new File(path).isFile()) {
					throw new IllegalArgumentException("파일이 없습니다: " + path);
				}
			}
			if (outputDir == null || outputDir.isBlank()) {
				throw new IllegalArgumentException("outputDir이 비었습니다.");
			}
			List<Finding> findings = FindingFile.readAll(new File(findingsFile));
			if (!selecting) {
				return SuppressionWriter.write(new File(groupFile), new File(decisionsFile), findings, new File(outputDir), formats);
			}
			return SuppressionWriter.write(new File(groupFile), decisions(new File(groupFile), where), findings,
					new File(outputDir), formats);
		} catch (IllegalArgumentException e) {
			return failure(e.getMessage());
		} catch (IOException e) {
			return failure("예외 파일을 쓰지 못했습니다: " + e.getMessage());
		}
	}

	private static JsonNode decisions(File groupFile, Map<String, Object> where) throws IOException {
		List<Map<String, Object>> decisions = new ArrayList<Map<String, Object>>();
		for (Map<String, Object> group : GroupDocument.select(GroupDocument.groups(GroupDocument.read(groupFile)), where)) {
			Map<String, Object> decision = new LinkedHashMap<String, Object>();
			decision.put("groupId", group.get("id"));
			decision.put("suppress", Boolean.TRUE);
			decision.put("reason", group.get("reason") == null ? "" : String.valueOf(group.get("reason")));
			decisions.add(decision);
		}
		Map<String, Object> document = new LinkedHashMap<String, Object>();
		document.put("decisions", decisions);
		return new ObjectMapper().valueToTree(document);
	}

	private static Map<String, Object> failure(String message) {
		Map<String, Object> failure = new LinkedHashMap<String, Object>();
		failure.put("success", Boolean.FALSE);
		failure.put("message", message);
		return failure;
	}

}
