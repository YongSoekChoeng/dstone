package net.dstone.ai.workflow.sm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import net.dstone.ai.common.consts.WorkFlowExecutionStatus;
import net.dstone.ai.support.ScriptedChatModel;
import net.dstone.ai.support.WorkflowStepper;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * sm-workflow의 설계 구간이 사람의 의견을 잃지 않고, 점검을 되풀이하지 않는지 확인합니다(LLM 없음).
 * - [설계 수정]은 요구 명세와 설계를 함께 고치고 영향 판정을 다시 거쳐 설계 승인으로 돌아온다.
 * - 처음 쓴 설계만 점검하고, 찾은 것은 한 번 반영한 뒤 승인으로 간다.
 * - [설계 다시 작성]은 옛 설계와 개발 결과를 지운다.
 * - 되감아도 승인의 의견을 돌려받는다.
 * </pre>
 */
public class SmKeepFixesTest extends WorkflowTestBase {

	private static final String WORKFLOW_ID = "sm-workflow";

	private static final String NOW = "20261122-2300";

	@TempDir
	Path workDir;

	@Test
	void 설계를_처음부터_다시_쓰는_길은_사람이_고른다() throws IOException {
		Path design = this.write("03-1.design.json", SmDesignSample.of("설계"));
		Path items = this.write("03-2.taskitems.json", "{\"items\": []}");
		Path developed = this.write("dev-resources/web/a.js", "var a = 1;");
		Path kept = this.write("01.customer_requirement.json", "{}");
		WorkflowStepper flow = this.atStep("step13");
		flow.step("step13");
		flow.decide("설계 다시 작성", "구조를 바꿔 주세요");

		// 옛 설계와 확인할 순서를 지우고, 설계를 버렸으니 지난 개발 결과도 버린다
		assertThat(flow.currentStepId()).isEqualTo("step16");
		flow.step("step16");
		for (Path old : List.of(design, items, developed)) {
			assertThat(old).doesNotExist();
		}
		assertThat(kept).exists();
		assertThat(flow.currentStepId()).isEqualTo("step279");
	}

	/** 설계 승인의 의견 하나로 요구 명세와 설계가 함께 맞춰지고, 그 뒤 영향 판정까지 다시 거쳐 같은 승인으로 돌아온다 */
	@Test
	void 설계_수정은_요구_명세까지_함께_고치고_설계_승인으로_돌아온다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		Path design = this.write("03-1.design.json", SmDesignSample.of("설계"));
		Path spec = this.write("01.customer_requirement.json", "{\"projectId\": \"myApp\", \"behaviors\": [{\"id\": \"B-01\", \"when\": \"목록\", \"then\": \"OLD_THEN\"}]}");
		this.write("03-2.taskitems.json", "{\"items\": [{\"id\": \"T-01\", \"behaviors\": [\"B-01\"], \"purpose\": \"목록\", \"doneWhen\": \"보인다\"}]}");
		this.chatModel.answerToolCalls("recordItem", this.historyArguments(design), "recordItem", "{\"filePath\": \"" + spec.toString().replace("\\", "/")
			+ "\", \"list\": \"behaviors\", \"item\": {\"id\": \"B-01\", \"then\": \"NEW_THEN\"}}");
		this.chatModel.answer("고친 파일: 03-1.design.json, 01.customer_requirement.json");

		WorkflowStepper flow = this.atStep("step13");
		flow.put("projectId", "myApp").put("projectRevision", Map.of("sourceRoot", "/app/myApp")).put("checkFix", "앞에서 고친 것").put("madeCheck", Map.of("work", "점검함", "usual", List.of()));
		flow.step("step13");
		flow.decide("설계 수정", "SPEC_COMMENT");
		for (String stepId : List.of("step283", "step25", "step318", "step319")) {
			assertThat(flow.currentStepId()).as(flow.errorMessage()).isEqualTo(stepId);
			flow.step(stepId);
		}
		assertThat(flow.currentStepId()).isEqualTo("step201");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("SPEC_COMMENT");
		assertThat(String.valueOf(flow.stateMap("spec"))).contains("NEW_THEN");
		assertThat((String) flow.state("requirement")).contains("NEW_THEN").doesNotContain("OLD_THEN");
		// 사람이 고친 설계는 영향 판정과 예시 점검을 모두 다시 받는다
		assertThat(flow.state("madeCheck")).isNull();
		flow.jumpTo("step310");
		flow.step("step310");
		assertThat(flow.currentStepId()).isEqualTo("step222");
		flow.jumpTo("step311");
		flow.step("step311");
		assertThat(flow.currentStepId()).isEqualTo("step320");
	}

	/** 점검은 설계가 고치는 파일의 지금 내용을 본다. 설계 전에 모은 코드에만 있는 것으로는 새로 고른 파일을 알 수 없다 */
	@Test
	void 설계_점검은_설계가_고치는_파일의_지금_내용을_받는다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		Path listed = this.write("One.txt", "LISTED_SOURCE");
		this.chatModel.answer("{\"work\": \"w\", \"usual\": [], \"clashes\": [], \"findings\": []}");
		WorkflowStepper flow = this.atStep("step311");
		flow.put("projectId", "myApp").put("projectRevision", Map.of("sourceRoot", listed.getParent().toString())).put("currentCode", "OLD_CODE")
			.put("designData", Map.of("changes", List.of(Map.of("id", "CH-01", "file", "One.txt"), Map.of("id", "CH-02", "file", "New.txt"))));
		for (String stepId : List.of("step311", "step320", "step321", "step312")) {
			assertThat(flow.currentStepId()).as(flow.errorMessage()).isEqualTo(stepId);
			flow.step(stepId);
		}
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("LISTED_SOURCE").doesNotContain("OLD_CODE");
	}

	/** 처음 쓴 설계는 한 번 점검하고, 찾은 것이 있으면 한 번만 고쳐 바로 승인으로 간다 */
	@Test
	void 설계_점검이_찾은_것은_한_번_반영하고_바로_승인으로_간다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		Path design = this.write("03-1.design.json", SmDesignSample.of("설계"));
		this.write("03-2.taskitems.json", "{\"items\": []}");
		this.chatModel.answer("{\"work\": \"w\", \"usual\": [], \"clashes\": [], \"findings\": [{\"problem\": \"MADE_PROBLEM\", \"why\": \"예1\", \"fix\": \"MADE_FIX\"}]}");
		this.chatModel.answerToolCalls("recordItem", this.historyArguments(design));
		this.chatModel.answer("고친 파일: 03-1.design.json");
		WorkflowStepper flow = this.atStep("step311");
		flow.put("projectId", "myApp").put("projectRevision", Map.of("sourceRoot", "/app/myApp")).put("designData", Map.of("title", "DESIGN_TITLE"))
			.put("itemPlan", Map.of("items", List.of(Map.of("id", "T-01", "doneWhen", "DONE_WHEN"))))
			.put("impactMustChange", List.of(Map.of("item", Map.of("title", "MUST_TITLE"), "result", Map.of("reason", "까닭", "change", "MUST_CHANGE"))));
		for (String stepId : List.of("step311", "step320", "step321", "step312", "step313")) {
			assertThat(flow.currentStepId()).as(flow.errorMessage()).isEqualTo(stepId);
			flow.step(stepId);
		}
		assertThat(flow.currentStepId()).isEqualTo("step99");
		flow.jumpTo("step314");
		for (String stepId : List.of("step314", "step315", "step316")) {
			assertThat(flow.currentStepId()).as(flow.errorMessage()).isEqualTo(stepId);
			flow.step(stepId);
		}
		assertThat(flow.currentStepId()).isEqualTo("step201");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("DESIGN_TITLE", "DONE_WHEN");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(1))).contains("MADE_PROBLEM → MADE_FIX", "MUST_TITLE: 까닭 → MUST_CHANGE");
		flow.jumpTo("step310");
		for (String stepId : List.of("step310", "step317", "step278", "step159", "step208")) {
			assertThat(flow.currentStepId()).isEqualTo(stepId);
			flow.step(stepId);
		}
		assertThat(flow.currentStepId()).isEqualTo("step13");
	}

	@Test
	void 점검이_찾은_것도_함께_고칠_것도_없으면_설계를_다시_고치지_않는다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		this.chatModel.answer("{\"work\": \"w\", \"usual\": [], \"clashes\": [], \"findings\": []}");
		WorkflowStepper flow = this.atStep("step311");
		flow.put("projectId", "myApp").put("projectRevision", Map.of("sourceRoot", "/app/myApp")).put("designData", Map.of("title", "t"));
		for (String stepId : List.of("step311", "step320", "step321", "step312", "step313")) {
			assertThat(flow.currentStepId()).as(flow.errorMessage()).isEqualTo(stepId);
			flow.step(stepId);
		}
		assertThat(flow.currentStepId()).isEqualTo("step99");
		flow.jumpTo("step314");
		for (String stepId : List.of("step314", "step315")) {
			assertThat(flow.currentStepId()).as(flow.errorMessage()).isEqualTo(stepId);
			flow.step(stepId);
		}
		assertThat(flow.state("madeCheckError")).isNull();
		assertThat(flow.currentStepId()).isEqualTo("step317");
	}

	@Test
	void 되감아도_새로_쓰는_Agent가_승인_의견을_돌려받는다() {
		WorkflowStepper flow = this.atStep("step09");
		flow.step("step09");
		flow.decide("승인(설계진행)", "REWIND_COMMENT");
		flow.step("step49"); // 결정이 어디로 갔는지 기록된 뒤의 실행

		for (String stepId : List.of("step279")) {
			Object restored = ReflectionTestUtils.invokeMethod(this.workFlowExecutionService, "arrivalFor",
				this.workFlowRegistry.resolve(WORKFLOW_ID, null), flow.execution().context(), stepId);
			assertThat(String.valueOf(restored)).as(stepId).contains("REWIND_COMMENT");
		}
	}

	/** 작업 폴더에 파일을 만듭니다. */
	private Path write(String name, String text) throws IOException {
		Path file = this.workDir.resolve(NOW).resolve(name);
		Files.createDirectories(file.getParent());
		Files.writeString(file, text, StandardCharsets.UTF_8);
		return file;
	}

	private String historyArguments(Path design) {
		return "{\"filePath\": \"" + design.toString().replace("\\", "/") + "\", \"list\": \"history\", \"item\": {\"id\": \"HIS-01\", \"text\": \"고침\"}}";
	}

	/** 앞 step이 저장했을 값을 넣고 stepId부터 시작합니다. */
	private WorkflowStepper atStep(String stepId) {
		WorkflowStepper flow = this.stepper(WORKFLOW_ID, this.workDir.toString().replace("\\", "/"));
		flow.put("now", NOW).put("request", "## 현업요청\n이미지 게시판").put("requirement", "# 요구사항").put("sourceDir", "/app/myApp");
		return flow.jumpTo(stepId);
	}


}
