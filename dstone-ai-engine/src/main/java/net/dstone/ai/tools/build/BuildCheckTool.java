package net.dstone.ai.tools.build;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.runtime.tool.ToolOutcome;

/**
 * <pre>
 * 개발 결과를 Java 컴파일 → JSP 컴파일 → 화면 빌드 순서로 확인하는 범용 Tool입니다(checkBuild).
 *
 * Workflow에서 세 Tool(compileJava, compileJsp, buildFrontend)을 step 셋으로 잇던 것을 step 하나로 부르려는 것입니다.
 * 각 확인은 그 Tool을 그대로 부릅니다. 그래서 무엇을 보고 언제 건너뛰는지는 세 Tool의 설명과 같습니다.
 *   - 앞의 확인이 실패하면 뒤의 확인은 하지 않고 그 실패로 답합니다(Java가 깨졌는데 JSP를 보는 것은 의미가 없어서).
 *   - JSP 컴파일은 Java 컴파일 결과 클래스 폴더(outputDir/classes)를 함께 참조합니다. 바뀐 Java를 JSP가 쓸 수 있어서입니다.
 *   - 실패 메시지는 실패한 Tool의 메시지 그대로입니다(step의 saveError로 받아 개발 Agent에 넘깁니다).
 * 돌려주는 값: {success, message, java, jsp, front}. java·jsp·front는 각 확인의 메시지이고, 하지 않은 확인은 빈 글자입니다.
 *
 * 화면 빌드가 프로세스를 실행하므로 @ReplaySafe를 붙이지 않습니다. LLM에게는 보이지 않습니다(stepOnly).
 * 개발 Agent는 지금처럼 세 Tool을 따로 부릅니다.
 *
 * YAML 예:
 *   tool: checkBuild
 *   with:
 *     sourceRoot: ${state.projectRevision.sourceRoot}
 *     overlayDir: ${input}/${state.now}/dev-resources
 *     outputDir: ${input}/${state.now}/compile-check
 *     deleteList: ${input}/${state.now}/dev-resources/_delete-files.txt
 *   save: buildResult
 *   saveError: compileError
 * </pre>
 */
@AiTool(stepOnly = true)
public class BuildCheckTool {

	@Autowired
	private JavaCompileTool javaCompileTool;
	@Autowired
	private JspCompileTool jspCompileTool;
	@Autowired
	private FrontendBuildTool frontendBuildTool;

	@Tool(description = "개발 결과를 Java 컴파일 → JSP 컴파일 → 화면 빌드 순서로 확인한다(compileJava, compileJsp, buildFrontend를 차례로 부름). "
		+ "앞의 확인이 실패하면 거기서 멈추고 그 메시지로 실패한다. {success, message, java, jsp, front}를 돌려준다.")
	public Map<String, Object> checkBuild(
			@ToolParam(description = "원본 소스 루트의 절대경로") String sourceRoot,
			@ToolParam(description = "바뀐 파일·새 파일이 원본 루트 기준 같은 경로로 들어 있는 폴더의 절대경로") String overlayDir,
			@ToolParam(description = "컴파일·빌드 결과를 둘 폴더의 절대경로(원본 밖)") String outputDir,
			@ToolParam(required = false, description = "삭제 목록 파일의 절대경로. 원본 루트 기준 상대경로가 한 줄에 하나") String deleteList) {
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("success", Boolean.TRUE);
		result.put("java", "");
		result.put("jsp", "");
		result.put("front", "");

		// 1) Java 컴파일
		ToolOutcome java = this.javaCompileTool.compileJava(sourceRoot, overlayDir, outputDir, deleteList, null, null, null, null, null);
		result.put("java", messageOf(java));
		if (!passed(java)) {
			return failed(result, java);
		}

		// 2) JSP 컴파일(바뀐 Java의 컴파일 결과도 참조)
		List<String> classesDirs = outputDir == null ? null : List.of(new File(outputDir.trim(), "classes").getPath());
		ToolOutcome jsp = this.jspCompileTool.compileJsp(sourceRoot, overlayDir, outputDir, deleteList, null, classesDirs, null, null);
		result.put("jsp", messageOf(jsp));
		if (!passed(jsp)) {
			return failed(result, jsp);
		}

		// 3) 화면 빌드(설정이 없는 프로젝트는 건너뛴다는 안내로 통과)
		ToolOutcome front = this.frontendBuildTool.buildFrontend(sourceRoot, overlayDir, outputDir, deleteList);
		result.put("front", messageOf(front));
		if (!passed(front)) {
			return failed(result, front);
		}

		result.put("message", "Java: " + messageOf(java) + "\nJSP: " + messageOf(jsp) + "\n화면 빌드: " + messageOf(front));
		return result;
	}

	/** 확인이 통과했는지 돌려줍니다. */
	private static boolean passed(ToolOutcome outcome) {
		return outcome != null && Boolean.TRUE.equals(outcome.success());
	}

	/** 확인의 메시지를 돌려줍니다. 없으면 빈 글자입니다. */
	private static String messageOf(ToolOutcome outcome) {
		return outcome == null || outcome.message() == null ? "" : outcome.message();
	}

	/** 실패한 확인의 메시지로 결과를 실패로 바꿔 돌려줍니다(TOOL step은 success가 false면 message를 실패 사유로 씁니다). */
	private static Map<String, Object> failed(Map<String, Object> result, ToolOutcome outcome) {
		result.put("success", Boolean.FALSE);
		result.put("message", messageOf(outcome));
		return result;
	}

}
