package net.dstone.ai.tools.remediation;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;

/**
 * <pre>
 * 점검 도구의 결과 파일을 알아보고 고정 형식(검출 한 건 = JSON 한 줄)으로 옮기는 Tool입니다. 일은 FindingConvert가 합니다.
 * stepOnly = true라서 TOOL step에서만 부릅니다. 검출 목록은 파일에 쓰고 결과에는 요약만 담습니다.
 * </pre>
 */
@AiTool(stepOnly = true)
public class FindingConvertTool {

	/**
	 * <pre>
	 * YAML 예:
	 *   tool: detectFindingFormat
	 *   with: { scanDir: "${input}/scan" }
	 *   routes: { known: 변환step, unknown: 그밖step }
	 * </pre>
	 */
	@ReplaySafe(read = { "scanDir" })
	@Tool(description = "scanDir 아래 점검 결과 파일마다 형식을 알아본다. files(path, format)와 route(known - 모두 아는 형식, unknown - 모르는 파일이 있거나 파일이 없음)를 돌려준다.")
	public Map<String, Object> detectFindingFormat(@ToolParam(description = "점검 결과 파일이 있는 폴더의 절대경로") String scanDir) {
		return FindingConvert.detect(folder(scanDir, "scanDir"));
	}

	/**
	 * <pre>
	 * YAML 예:
	 *   tool: convertFindings
	 *   with: { scanDir: "${input}/scan", outputFile: "${input}/remediation/findings.jsonl", sourceRoot: "${state.sourceRoot}" }
	 *
	 * mappingFile은 처음 보는 형식의 변환 규칙을 받을 자리이고 지금은 쓰지 않습니다.
	 * </pre>
	 */
	@ReplaySafe(read = { "scanDir", "sourceRoot", "mappingFile" }, write = { "outputFile" })
	@Tool(description = "scanDir의 점검 결과를 고정 형식 JSON Lines 파일 outputFile로 변환한다. 파일 경로는 sourceRoot 기준 상대경로로 바꾼다. 건수(count, byTool, byLevel, files), 건너뛴 파일, 경고만 돌려준다.")
	public Map<String, Object> convertFindings(
			@ToolParam(description = "점검 결과 파일이 있는 폴더의 절대경로") String scanDir,
			@ToolParam(description = "변환 결과를 쓸 파일의 절대경로") String outputFile,
			@ToolParam(description = "대상 앱 소스 루트의 절대경로") String sourceRoot,
			@ToolParam(required = false, description = "변환 규칙 파일(아직 쓰지 않음)") String mappingFile) {
		if (outputFile == null || outputFile.isBlank()) {
			throw new IllegalArgumentException("outputFile이 비었습니다.");
		}
		try {
			return FindingConvert.convert(folder(scanDir, "scanDir"), new File(outputFile), folder(sourceRoot, "sourceRoot"));
		} catch (IOException e) {
			throw new UncheckedIOException("변환하지 못했습니다: " + e.getMessage(), e);
		}
	}

	private static File folder(String path, String name) {
		if (path == null || path.isBlank() || !new File(path).isDirectory()) {
			throw new IllegalArgumentException(name + " 폴더가 없습니다: " + path);
		}
		return new File(path);
	}

}
