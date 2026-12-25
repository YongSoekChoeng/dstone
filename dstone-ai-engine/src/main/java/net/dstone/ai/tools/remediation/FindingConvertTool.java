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
	 *   with: { scanDir: "${input}/scan", mappingFiles: [ "${input}/remediation/formats" ] }
	 *   routes: { known: 변환step, unknown: 그밖step, empty: FAIL }
	 * </pre>
	 */
	@ReplaySafe(read = { "scanDir", "mappingFiles" })
	@Tool(description = "scanDir 아래 점검 결과 파일마다 형식을 알아본다. files(path, format, 모르는 파일은 fullPath와 outline)와 route(known - 모두 아는 형식, unknown - 모르는 파일이 있음, empty - 결과 파일이 없음)를 돌려준다.")
	public Map<String, Object> detectFindingFormat(@ToolParam(description = "점검 결과 파일이 있는 폴더의 절대경로") String scanDir,
			@ToolParam(required = false, description = "변환 규칙 파일이나 폴더(안의 *.yml) 목록") List<Object> mappingFiles) {
		return FindingConvert.detect(folder(scanDir, "scanDir"), mappingFiles);
	}

	/**
	 * <pre>
	 * YAML 예:
	 *   tool: convertFindings
	 *   with: { scanDir: "${input}/scan", outputFile: "${input}/remediation/findings.jsonl", sourceRoot: "${state.sourceRoot}" }
	 *
	 * mappingFiles를 주면 정해진 형식이 아닌 파일을 그 규칙으로 읽습니다.
	 * </pre>
	 */
	@ReplaySafe(read = { "scanDir", "sourceRoot", "mappingFiles" }, write = { "outputFile" })
	@Tool(description = "scanDir의 점검 결과를 고정 형식 JSON Lines 파일 outputFile로 변환한다. 파일 경로는 sourceRoot 기준 상대경로로 바꾼다. 건수(count, byTool, byLevel, files), 건너뛴 파일, 경고만 돌려준다.")
	public Map<String, Object> convertFindings(
			@ToolParam(description = "점검 결과 파일이 있는 폴더의 절대경로") String scanDir,
			@ToolParam(description = "변환 결과를 쓸 파일의 절대경로") String outputFile,
			@ToolParam(description = "대상 앱 소스 루트의 절대경로") String sourceRoot,
			@ToolParam(required = false, description = "변환 규칙 파일이나 폴더(안의 *.yml) 목록") List<Object> mappingFiles) {
		if (outputFile == null || outputFile.isBlank()) {
			throw new IllegalArgumentException("outputFile이 비었습니다.");
		}
		try {
			return FindingConvert.convert(folder(scanDir, "scanDir"), new File(outputFile), folder(sourceRoot, "sourceRoot"), mappingFiles);
		} catch (IOException e) {
			throw new UncheckedIOException("변환하지 못했습니다: " + e.getMessage(), e);
		}
	}

	/**
	 * <pre>
	 * YAML 예:
	 *   tool: checkFindingMapping
	 *   with: { scanDir: "${input}/scan", mappingFiles: [ "${input}/remediation/formats" ],
	 *           sourceRoot: "${state.sourceRoot}", outputFile: "${input}/remediation/formats-preview.jsonl" }
	 *   routes: { ok: 다음step, problem: 다음step }
	 * </pre>
	 */
	@ReplaySafe(read = { "scanDir", "sourceRoot", "mappingFiles" }, write = { "outputFile" })
	@Tool(description = "변환 규칙을 정해진 형식이 아닌 파일에 시험 적용해 outputFile에 쓴다. 파일별 건수, 필수 칸(rule, message, 위치) 빠진 건수, 경로를 맞춘 비율, 표본, problems, feedback, route(ok, problem)를 돌려준다.")
	public Map<String, Object> checkFindingMapping(
			@ToolParam(description = "점검 결과 파일이 있는 폴더의 절대경로") String scanDir,
			@ToolParam(description = "시험할 변환 규칙 파일이나 폴더 목록") List<Object> mappingFiles,
			@ToolParam(description = "대상 앱 소스 루트의 절대경로") String sourceRoot,
			@ToolParam(description = "시험 변환 결과를 쓸 파일의 절대경로") String outputFile,
			@ToolParam(required = false, description = "파일마다 결과에 담는 표본 수(기본 2)") Integer sampleSize) {
		if (outputFile == null || outputFile.isBlank()) {
			throw new IllegalArgumentException("outputFile이 비었습니다.");
		}
		try {
			return FindingMappingCheck.check(folder(scanDir, "scanDir"), mappingFiles, folder(sourceRoot, "sourceRoot"),
					new File(outputFile), sampleSize == null ? 2 : sampleSize);
		} catch (IOException e) {
			throw new UncheckedIOException("변환 규칙을 시험하지 못했습니다: " + e.getMessage(), e);
		}
	}

	private static File folder(String path, String name) {
		if (path == null || path.isBlank() || !new File(path).isDirectory()) {
			throw new IllegalArgumentException(name + " 폴더가 없습니다: " + path);
		}
		return new File(path);
	}

}
