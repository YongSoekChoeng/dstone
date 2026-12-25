package net.dstone.ai.tools.remediation;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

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
	@Tool(description = "결정 파일(decisionsFile)에서 suppress가 true인 묶음의 검출을 formats의 예외 설정 파일로 outputDir에 쓴다. 형식: findbugs-filter, dependency-check-xml, sonar-properties, sarif. 결정마다 reason이 있어야 한다. 함께 걸리는 건(collateral)과 못 적은 건(uncovered)을 돌려준다.")
	public Map<String, Object> writeSuppressions(
			@ToolParam(description = "묶음 파일(groupFindings의 결과) 절대경로") String groupFile,
			@ToolParam(description = "결정 파일 절대경로: {decisions:[{groupId, disposition, suppress, reason}]}") String decisionsFile,
			@ToolParam(description = "묶음을 만든 검출 목록의 절대경로") String findingsFile,
			@ToolParam(description = "예외 파일을 쓸 폴더 절대경로") String outputDir,
			@ToolParam(description = "예외 형식 이름 목록") List<String> formats) {
		for (String path : new String[] { groupFile, decisionsFile, findingsFile }) {
			if (path == null || !new File(path).isFile()) {
				throw new IllegalArgumentException("파일이 없습니다: " + path);
			}
		}
		if (outputDir == null || outputDir.isBlank()) {
			throw new IllegalArgumentException("outputDir이 비었습니다.");
		}
		try {
			return SuppressionWriter.write(new File(groupFile), new File(decisionsFile),
					FindingFile.readAll(new File(findingsFile)), new File(outputDir), formats);
		} catch (IOException e) {
			throw new UncheckedIOException("예외 파일을 쓰지 못했습니다: " + e.getMessage(), e);
		}
	}

}
