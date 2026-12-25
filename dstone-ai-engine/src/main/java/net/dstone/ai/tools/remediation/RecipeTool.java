package net.dstone.ai.tools.remediation;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.yaml.snakeyaml.error.YAMLException;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;
import net.dstone.ai.tools.remediation.recipe.RecipeEngine;

/**
 * <pre>
 * 레시피(고치기 전 모양과 고친 뒤 모양)를 묶음의 검출 위치에 적용하는 Tool입니다. 일은 RecipeEngine이 합니다.
 * </pre>
 */
@AiTool(stepOnly = true)
public class RecipeTool {

	/**
	 * <pre>
	 * YAML 예:
	 *   tool: applyRecipe
	 *   with: { recipeFile: "${input}/remediation/recipes/R-01.yml", findingsFile: "${input}/remediation/merged.jsonl",
	 *           sourceRoot: "${state.sourceRoot}", overlayDir: "${input}/dev-resources", mode: sample,
	 *           outputFile: "${input}/remediation/recipes/R-01.sample.json", groupFile: "${input}/remediation/groups.json" }
	 * </pre>
	 */
	@ReplaySafe(read = { "recipeFile", "findingsFile", "sourceRoot", "libDirs", "groupFile", "baseOverlayDir" }, write = { "overlayDir", "outputFile" })
	@Tool(description = "레시피 파일(recipeFile)의 모양대로 묶음의 검출 위치를 고쳐 바뀐 파일만 overlayDir에 쓴다. 원본은 두고, overlayDir에 이미 있는 파일은 그 위에 고친다. mode는 sample(고르게 몇 곳) 또는 all. 위치별 결과는 outputFile에 쓰고, 고침·건너뜀·못 고침 건수와 이유, 바뀐 파일, 레시피의 mark를 돌려준다.")
	public Map<String, Object> applyRecipe(
			@ToolParam(description = "레시피 파일(YAML) 절대경로") String recipeFile,
			@ToolParam(description = "검출 목록(JSON Lines) 절대경로") String findingsFile,
			@ToolParam(description = "대상 앱 소스 루트의 절대경로") String sourceRoot,
			@ToolParam(description = "바뀐 파일을 쓸 폴더 절대경로(원본과 달라야 함)") String overlayDir,
			@ToolParam(description = "sample 또는 all") String mode,
			@ToolParam(required = false, description = "sample 모드의 위치 수(기본 3)") Integer sampleSize,
			@ToolParam(description = "위치별 결과를 쓸 파일 절대경로") String outputFile,
			@ToolParam(required = false, description = "타입 해석에 쓸 라이브러리 jar 폴더 목록") List<String> libDirs,
			@ToolParam(required = false, description = "묶음 파일 절대경로. 비우면 검출의 groupKey가 레시피 bundle인 것") String groupFile,
			@ToolParam(required = false, description = "overlayDir에 아직 없는 파일은 이 폴더의 것 위에 고친다(이 폴더는 읽기만)") String baseOverlayDir,
			@ToolParam(required = false, description = "레시피의 mark가 이 중 하나면 적용하지 않는다(건너뜀 이유는 그 mark)") List<String> holdMarks,
			@ToolParam(required = false, description = "groupFile의 묶음이 이 조건(필드: 값) 가운데 하나라도 맞으면 적용하지 않는다(건너뜀 이유는 필드 이름)") Map<String, Object> holdWhere) {
		try {
			return this.apply(recipeFile, findingsFile, sourceRoot, overlayDir, mode, sampleSize, outputFile, libDirs, groupFile,
					baseOverlayDir, holdMarks, holdWhere);
		} catch (IllegalArgumentException | YAMLException e) {
			// 레시피는 Agent가 쓴 파일이라 틀릴 수 있습니다. step을 실패시키면 차례로 도는 forEach의 다음 묶음까지 멈추므로,
			// 결과에 recipeFailed로 표시해 돌려주고 고치기는 뒤의 확인 step이 맡습니다.
			Map<String, Object> failure = new LinkedHashMap<String, Object>();
			failure.put("recipeFailed", Boolean.TRUE);
			failure.put("noRecipe", Boolean.FALSE);
			failure.put("fixed", Integer.valueOf(0));
			failure.put("skipped", Integer.valueOf(0));
			failure.put("failed", Integer.valueOf(0));
			failure.put("message", String.valueOf(e.getMessage()));
			return failure;
		}
	}

	private Map<String, Object> apply(String recipeFile, String findingsFile, String sourceRoot, String overlayDir, String mode,
			Integer sampleSize, String outputFile, List<String> libDirs, String groupFile, String baseOverlayDir, List<String> holdMarks,
			Map<String, Object> holdWhere) {
		File recipe = file(recipeFile);
		File findings = file(findingsFile);
		File groups = groupFile == null || groupFile.isBlank() ? null : file(groupFile);
		if (sourceRoot == null || !new File(sourceRoot).isDirectory()) {
			throw new IllegalArgumentException("sourceRoot 폴더가 없습니다: " + sourceRoot);
		}
		if (overlayDir == null || overlayDir.isBlank() || outputFile == null || outputFile.isBlank()) {
			throw new IllegalArgumentException("overlayDir과 outputFile이 있어야 합니다.");
		}
		List<File> folders = new ArrayList<File>();
		if (libDirs != null) {
			for (String dir : libDirs) {
				folders.add(new File(dir));
			}
		}
		try {
			return RecipeEngine.run(new RecipeEngine.Request(recipe, findings, groups, new File(sourceRoot), new File(overlayDir), mode,
					sampleSize == null || sampleSize < 1 ? 3 : sampleSize, new File(outputFile), folders,
					baseOverlayDir == null || baseOverlayDir.isBlank() ? null : new File(baseOverlayDir), holdMarks, holdWhere));
		} catch (IOException e) {
			throw new UncheckedIOException("레시피를 적용하지 못했습니다: " + e.getMessage(), e);
		}
	}

	private static File file(String path) {
		if (path == null || !new File(path).isFile()) {
			throw new IllegalArgumentException("파일이 없습니다: " + path);
		}
		return new File(path);
	}

}
