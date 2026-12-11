package net.dstone.ai.tools.build;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashSet;
import java.util.Set;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.project.FrontendBuild;
import net.dstone.ai.runtime.tool.ToolOutcome;
import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * 화면을 따로 빌드하는 프로젝트(React·Vue 등)에서 개발 결과가 빌드되는지 확인합니다. 빌드할 때 형식 오류(TypeScript 등)도 걸립니다.
 * 설정은 리비전의 build-layout.properties에서 읽으므로 인자는 compileJava와 같습니다. 화면 빌드를 쓰지 않는 프로젝트는 건너뜁니다.
 * 프로세스를 실행하므로 @ReplaySafe를 붙이지 않습니다.
 * </pre>
 */
@AiTool
public class FrontendBuildTool extends BaseObject {

	/** 화면 빌드 한 번의 최대 초 */
	private static final long TIMEOUT_SECONDS = 600L;

	@Tool(description = "개발 결과의 화면 소스(React·Vue 등)가 빌드되는지 확인한다. 화면 폴더의 파일을 바꿨을 때 부르고, 실패하면 오류를 고친다. "
		+ "화면 빌드를 쓰지 않는 프로젝트는 '건너뜁니다'로 통과한다. '확인하지 못했습니다'는 코드를 고쳐서 풀 것이 아니라 사람에게 알릴 일이다.")
	public ToolOutcome buildFrontend(
		@ToolParam(description = "리비전 소스 루트의 절대경로(원본 소스 폴더)") String sourceRoot,
		@ToolParam(description = "개발 결과 폴더의 절대경로") String overlayDir,
		@ToolParam(description = "빌드에 쓸 작업 폴더의 절대경로(compileJava의 outputDir과 같은 값)") String outputDir,
		@ToolParam(required = false, description = "삭제 목록 파일의 절대경로. 없으면 비운다") String deleteList) {
		try {
			if (sourceRoot == null || sourceRoot.trim().length() == 0 || overlayDir == null || outputDir == null) {
				return ToolOutcome.pass("화면 빌드를 확인할 소스 정보가 없어 건너뜁니다.");
			}
			File source = new File(sourceRoot.trim());
			FrontendBuild.Settings settings = FrontendBuild.settingsOf(source.getParentFile());
			if (settings == null) {
				return ToolOutcome.pass("화면 빌드 설정이 없는 프로젝트라 건너뜁니다.");
			}
			File overlay = new File(overlayDir.trim());
			FrontendBuild.Outcome outcome = FrontendBuild.buildOverlay(source, settings, overlay, deleted(deleteList), new File(outputDir.trim(), "front"),
				TIMEOUT_SECONDS);
			return FrontendBuild.FAILED.equals(outcome.status) ? ToolOutcome.fail(outcome.message) : ToolOutcome.pass(outcome.message);
		} catch (IOException e) {
			return ToolOutcome.pass("화면 빌드를 확인하지 못했습니다: " + e.getMessage());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return ToolOutcome.fail("화면 빌드가 중단되었습니다.");
		}
	}

	private static Set<String> deleted(String deleteList) throws IOException {
		Set<String> result = new LinkedHashSet<String>();
		if (deleteList == null || deleteList.trim().length() == 0 || !new File(deleteList.trim()).isFile()) {
			return result;
		}
		for (String line : Files.readAllLines(new File(deleteList.trim()).toPath(), StandardCharsets.UTF_8)) {
			String rel = line.trim().replace('\\', '/');
			if (rel.length() > 0 && !rel.startsWith("#")) {
				result.add(rel);
			}
		}
		return result;
	}
}
