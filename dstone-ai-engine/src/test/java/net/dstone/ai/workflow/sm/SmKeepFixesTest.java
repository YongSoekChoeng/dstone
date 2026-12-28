package net.dstone.ai.workflow.sm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import net.dstone.ai.common.consts.WorkFlowExecutionStatus;
import net.dstone.ai.runtime.workflow.execution.StepHistoryEntry;
import net.dstone.ai.support.ScriptedChatModel;
import net.dstone.ai.support.WorkflowStepper;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * sm-workflow가 앞에서 고친 것과 지적한 것을 잃어버리지 않는지 확인합니다(LLM 없음).
 * - 설계서가 있으면 영향도를 다시 승인해도 새로 쓰지 않고, 앞 문서에서 바뀐 줄만 받아 고친다.
 * - 영향도분석서가 있으면 요구사항을 고쳐도 새로 쓰지 않고, 바뀐 줄만 받아 고친다.
 * - 앞 문서가 기준 사본과 같으면 맞추는 Agent를 부르지 않는다. 사본이 없으면 맞추지 않고 승인 화면에 알린다.
 * - 개발 폴더를 비우면 옛 컴파일 오류도 비운다.
 * - 리뷰어의 지적은 사람의 결정과 함께 요구사항 수정 Agent에게 간다.
 * - 문서가 상한보다 크면 잘린 채로 넘기지 않고 멈춘다.
 * </pre>
 */
public class SmKeepFixesTest extends WorkflowTestBase {

	private static final String WORKFLOW_ID = "sm-workflow";

	private static final String NOW = "20261122-2300";

	/** 테스트 시나리오 Agent(sm-scenario-write-agent)의 답 예입니다. */
	private static final String SCENARIO = "{\"rows\": [{\"id\": \"S01\", \"behavior\": \"B-01\", \"kind\": \"확인\", \"screen\": \"목록\","
		+ " \"task\": \"메뉴로 들어간다\", \"expect\": \"목록이 보인다\", \"needs\": \"없음\", \"basis\": \"추측\", \"dbCheck\": \"없음\"}]}";

	@TempDir
	Path workDir;

	@Test
	void 설계서가_있으면_영향도_승인_뒤에_새로_쓰지_않고_고친다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		this.write("01.customer_requirement.md", "# 요구사항\n");
		this.write("02.impact.md", "# 영향도 NEW_IMPACT\n");
		// step113(copyFiles)은 지금 문서를 기준 사본 폴더로 복사한다(sm-workflow 3.9.0)
		this.write("03-1.design.basis/01.customer_requirement.md", "# 요구사항\n");
		this.write("03-1.design.basis/02.impact.md", "# 영향도 OLD_IMPACT\n");
		Path design = this.write("03-1.design.json", SmDesignSample.of("FIX_FROM_REDEVELOP"));
		// 테스트 시나리오 쓰기(step149)는 설계서와 함께 태스크아이템 목록도 읽는다
		this.write("03-2.taskitems.json", "{\"items\": [{\"id\": \"TASK-ITEM-01\", \"behaviors\": [\"B-01\"], \"purpose\": \"목록\","
			+ " \"files\": [], \"change\": \"추가\", \"doneWhen\": \"보인다\", \"status\": \"대기\"}]}");
		this.chatModel.answerToolCalls("recordItem", this.historyArguments(design));
		this.chatModel.answer("고친 파일: 03-1.design.json");
		this.chatModel.answer(SCENARIO);

		WorkflowStepper flow = this.atStep("step09");
		// 테스트 시나리오 쓰기(step149)의 입력에 필요한, 앞 step이 저장했을 값
		flow.put("projectId", "myApp").put("projectRevision", Map.of("sourceRoot", "/app/myApp"));
		flow.put("spec", Map.of("behaviors", List.of(Map.of("id", "B-01", "when", "목록"))));
		this.write("01.customer_requirement.json", "{\"behaviors\": [{\"id\": \"B-01\", \"when\": \"목록을 연다\"}]}");
		flow.step("step09");
		flow.decide("승인(설계진행)", "APPROVAL_COMMENT");
		flow.step("step228");
		flow.step("step160");
		flow.step("step229");
		flow.step("step10");
		flow.step("step46"); // '참고 기능' 절이 없으면 본뜰 기능의 코드 없이 간다
		flow.step("step11");
		flow.step("step115");
		assertThat(flow.currentStepId()).isEqualTo("step37");
		flow.step("step37");
		flow.step("step113");
		assertThat(flow.currentStepId()).isEqualTo("step201");
		// 설계 승인 앞에서 테스트 시나리오를 쓰고 결정 목록을 맞춘다
		for (String stepId : List.of("step201", "step202", "step203", "step204", "step205", "step230", "step231", "step50", "step237", "step196", "step206", "step197", "step148", "step232", "step149", "step233", "step248", "step150", "step236", "step234", "step264", "step235", "step151",
			"step207", "step159", "step208")) {
			assertThat(flow.currentStepId()).as("시나리오 쓰기 오류: " + flow.state("scenarioError")).isEqualTo(stepId);
			flow.step(stepId);
		}

		assertThat(flow.currentStepId()).isEqualTo("step13");
		assertThat(Files.readString(design, StandardCharsets.UTF_8)).contains("FIX_FROM_REDEVELOP");
		// 두 문서 전체가 아니라 바뀐 줄(그때 줄, 지금 줄)을 받는다
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("지난 줄(없어짐): # 영향도 OLD_IMPACT", "지금 줄: # 영향도 NEW_IMPACT", "APPROVAL_COMMENT");
		// 맞춘 뒤에는 지금 앞 문서가 새 기준 사본이 된다
		assertThat(Files.readString(this.workDir.resolve(NOW).resolve("03-1.design.basis/02.impact.md"), StandardCharsets.UTF_8)).contains("NEW_IMPACT");
	}

	@Test
	void 설계서를_쓴_뒤_앞_문서가_그대로면_맞추지_않는다() throws IOException {
		this.write("01.customer_requirement.md", "# 요구사항\n\n## 수정 이력\n- 처음\n- 요청서 대조: 고칠 것 없음\n");
		this.write("02.impact.md", "# 영향도\n");
		this.write("03-1.design.basis/01.customer_requirement.md", "# 요구사항\n\n## 수정 이력\n- 처음\n");
		this.write("03-1.design.basis/02.impact.md", "# 영향도\n");
		this.write("03-1.design.json", SmDesignSample.of("설계"));
		WorkflowStepper flow = this.atStep("step11");
		flow.step("step11");
		flow.step("step115");
		flow.step("step117"); // 전할 승인 의견도 없다

		assertThat(flow.currentStepId()).isEqualTo("step201");
		assertThat(this.chatModel.prompts()).isEmpty();
	}

	@Test
	void 앞_문서가_그대로여도_승인_의견이_있으면_설계서를_맞춘다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		this.write("01.customer_requirement.md", "# 요구사항\n");
		this.write("02.impact.md", "# 영향도\n");
		this.write("03-1.design.basis/01.customer_requirement.md", "# 요구사항\n");
		this.write("03-1.design.basis/02.impact.md", "# 영향도\n");
		Path design = this.write("03-1.design.json", SmDesignSample.of("설계"));
		this.chatModel.answerToolCalls("recordItem", this.historyArguments(design));
		this.chatModel.answer("고친 파일: 03-1.design.json");

		WorkflowStepper flow = this.atStep("step09");
		flow.step("step09");
		flow.decide("승인(설계진행)", "COMMON_CODE_TOO");
		for (String stepId : List.of("step228", "step160", "step229", "step10", "step46", "step11", "step115", "step117")) {
			assertThat(flow.currentStepId()).isEqualTo(stepId);
			flow.step(stepId);
		}

		assertThat(flow.currentStepId()).isEqualTo("step37");
		flow.step("step37");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("COMMON_CODE_TOO");
	}

	@Test
	void 의견_없이_승인하면_빈_의견으로_본다() throws IOException {
		this.write("01.customer_requirement.md", "# 요구사항\n");
		this.write("02.impact.md", "# 영향도\n");
		this.write("03-1.design.basis/01.customer_requirement.md", "# 요구사항\n");
		this.write("03-1.design.basis/02.impact.md", "# 영향도\n");
		this.write("03-1.design.json", SmDesignSample.of("설계"));

		WorkflowStepper flow = this.atStep("step09");
		flow.step("step09");
		flow.decide("승인(설계진행)", null);
		for (String stepId : List.of("step228", "step160", "step229", "step10", "step46", "step11", "step115", "step117")) {
			flow.step(stepId);
		}

		assertThat(flow.currentStepId()).isEqualTo("step201");
	}

	@Test
	void 설계서가_없으면_처음부터_쓴다() throws IOException {
		this.write("02.impact.md", "# 영향도");
		WorkflowStepper flow = this.atStep("step10");
		flow.step("step10");
		flow.step("step46");
		assertThat(String.valueOf(flow.state("referenceError"))).contains("참고 기능");
		flow.step("step11");

		assertThat(flow.status()).isNotEqualTo(WorkFlowExecutionStatus.FAILED);
		assertThat(flow.currentStepId()).isEqualTo("step195");
		// 없는 것도 정상 결과라서 실패로 남지 않는다(isFileExist + routes)
		assertThat(this.lastHistory(flow).success()).isTrue();
		assertThat(this.lastHistory(flow).outputSummary()).contains("false");
	}

	@Test
	void 설계서가_상한보다_커도_있는_것으로_본다() throws IOException {
		this.write("03-1.design.json", SmDesignSample.of("x".repeat(70000)));
		WorkflowStepper flow = this.atStep("step11");
		flow.step("step11");

		assertThat(flow.currentStepId()).isEqualTo("step115");
	}

	@Test
	void 설계를_처음부터_다시_쓰는_길은_사람이_고른다() {
		WorkflowStepper flow = this.atStep("step13");
		flow.step("step13");
		flow.decide("설계 다시 작성", "구조를 바꿔 주세요");

		// 옛 태스크아이템 원본을 지우고 설계를 새로 씁니다
		assertThat(flow.currentStepId()).isEqualTo("step195");
		flow.step("step195");
		flow.step("step200");
		assertThat(flow.currentStepId()).isEqualTo("step12");
	}

	@Test
	void 본뜰_기능이_없으면_승인_전_수집은_실패로_남지_않는다() throws IOException {
		this.write("02.impact.md", "# 영향도\n참고 기능 없음");
		WorkflowStepper flow = this.atStep("step78");
		flow.put("projectId", "myApp").put("projectRevision", Map.of("sourceRoot", "/app/myApp"));
		flow.step("step78");
		assertThat(this.lastHistory(flow).success()).isTrue();
		flow.step("step79");
		assertThat(this.lastHistory(flow).success()).isTrue();

		// 다음은 영향 후보 구간(step222)이고, 그 뒤에 영향도 승인(step09)으로 간다
		assertThat(flow.currentStepId()).isEqualTo("step222");
		assertThat(this.workDir.resolve(NOW).resolve("02-1.reference-code.md")).doesNotExist();
	}

	@Test
	void 영향도분석서가_있으면_리뷰_뒤에_새로_쓰지_않고_고친다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		Path impact = this.write("02.impact.json", SmImpactSample.json(SmImpactSample.empty()));
		this.write("01.customer_requirement.md", "# 요구사항 NEW_REQUIREMENT\n");
		this.write("02.impact.basis/01.customer_requirement.md", "# 요구사항 OLD_REQUIREMENT\n");
		this.chatModel.answerToolCalls("recordItem", this.historyArguments(impact));
		this.chatModel.answer("고친 파일: 02.impact.json");

		WorkflowStepper flow = this.atStep("step06");
		flow.put("requirement", "# 요구사항 NEW_REQUIREMENT\n");
		flow.step("step06");
		flow.decide("그대로 진행", "진행");
		flow.step("step07");
		flow.step("step111");
		assertThat(flow.currentStepId()).isEqualTo("step38");
		flow.step("step38");
		flow.step("step108");

		// 고친 원본은 모양 검사(step219)부터 다시 거쳐 문서로 그린다
		assertThat(flow.currentStepId()).isEqualTo("step219");
		assertThat(Files.readString(impact, StandardCharsets.UTF_8)).contains("HIS-01");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("지난 줄(없어짐): # 요구사항 OLD_REQUIREMENT", "지금 줄: # 요구사항 NEW_REQUIREMENT");
		assertThat(Files.readString(this.workDir.resolve(NOW).resolve("02.impact.basis/01.customer_requirement.md"), StandardCharsets.UTF_8))
			.contains("NEW_REQUIREMENT");
	}

	@Test
	void 요구_명세가_그대로면_영향도분석서를_맞추지_않는다() throws IOException {
		// 2026-12-10 실행 cded406c: 이어받은 명세가 수정 이력 한 줄 말고는 같았는데도 전체 대조를 시켜 네 번 맴돌았다
		this.write("02.impact.json", SmImpactSample.json(SmImpactSample.empty()));
		this.write("01.customer_requirement.md", "# 요구사항\n| B-01 | 저장 |\n\n## 수정 이력\n- 요청서 대조: 고칠 것 없음\n");
		this.write("02.impact.basis/01.customer_requirement.md", "# 요구사항\n| B-01 | 저장 |\n\n## 수정 이력\n");
		WorkflowStepper flow = this.atStep("step07");
		flow.step("step07");
		flow.step("step111");

		assertThat(flow.currentStepId()).isEqualTo("step219");
		assertThat(this.chatModel.prompts()).isEmpty();
	}

	@Test
	void 기준_사본이_없으면_맞추지_않고_승인_화면에_알린다() throws IOException {
		this.write("02.impact.json", SmImpactSample.json(SmImpactSample.empty()));
		this.write("01.customer_requirement.md", "# 요구사항\n");
		WorkflowStepper flow = this.atStep("step07");
		flow.step("step07");
		flow.step("step111");

		assertThat(flow.currentStepId()).isEqualTo("step219");
		assertThat(this.chatModel.prompts()).isEmpty();
		assertThat(String.valueOf(((Map<?, ?>) flow.state("impactSpecDiff")).get("warning"))).contains("02.impact.basis");
	}

	@Test
	void 영향도분석서를_새로_쓰면_그때의_명세를_기준_사본으로_남긴다() throws IOException {
		WorkflowStepper flow = this.atStep("step108");
		flow.put("requirement", "# 요구사항 BASIS_NOW\n");
		flow.step("step108");

		assertThat(flow.currentStepId()).isEqualTo("step219");
		assertThat(Files.readString(this.workDir.resolve(NOW).resolve("02.impact.basis/01.customer_requirement.md"), StandardCharsets.UTF_8))
			.isEqualTo("# 요구사항 BASIS_NOW\n");
	}

	@Test
	void 영향도분석서가_없으면_처음부터_쓴다() {
		WorkflowStepper flow = this.atStep("step07");
		flow.step("step07");

		assertThat(flow.status()).isNotEqualTo(WorkFlowExecutionStatus.FAILED);
		assertThat(flow.currentStepId()).isEqualTo("step218");
		assertThat(this.lastHistory(flow).success()).isTrue();
		assertThat(this.lastHistory(flow).outputSummary()).contains("false");
		flow.step("step218");
		assertThat(flow.currentStepId()).isEqualTo("step08");
	}

	@Test
	void 개발_폴더를_비우면_옛_컴파일_오류도_비운다() throws IOException {
		this.write("dev-resources/A.java", "class A {}");
		WorkflowStepper flow = this.atStep("step16");
		flow.put("compileError", "A.java:1 OLD_ERROR");
		this.write("03-2.taskitems.json", "{\"items\": [{\"id\": \"TASK-ITEM-01\", \"status\": \"완료\", \"note\": \"지난 개발\", \"files\": [\"A.java\"]}]}");
		flow.step("step16");
		assertThat(flow.currentStepId()).isEqualTo("step244");
		assertThat(flow.state("compileError")).isNull();

		// 폴더를 비웠으니 지난 개발의 '완료'도 지운다(4.40.0). 남으면 개발 Agent가 이미 한 일로 읽고 건너뛴다
		flow.step("step244");
		assertThat(flow.currentStepId()).isEqualTo("step65");
		String taskitems = Files.readString(this.workDir.resolve(NOW).resolve("03-2.taskitems.json"), StandardCharsets.UTF_8);
		assertThat(taskitems).contains("TASK-ITEM-01").contains("A.java").doesNotContain("완료").doesNotContain("지난 개발");
	}

	@Test
	void 리뷰어의_지적은_사람의_결정과_함께_수정_Agent에_간다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		// 요구 명세는 sm-requirement-analyze-agent가 지난 명세(previous)를 받아 JSON으로 다시 낸다(sm-workflow 3.0.0).
		this.chatModel.answer("{\"projectId\": \"myApp\", \"summary\": \"s\", \"requests\": [], \"screens\": [], \"behaviors\": [], \"doneConditions\": [], \"questions\": []}");

		Map<String, Object> review = new LinkedHashMap<String, Object>();
		review.put("pass", Boolean.FALSE);
		review.put("reason", "REVIEWER_REASON");
		WorkflowStepper flow = this.atStep("step06");
		flow.put("review", review);
		flow.put("spec", new LinkedHashMap<String, Object>(Map.of("projectId", "myApp")));
		flow.step("step06");
		flow.decide("요구사항분석서 수정", "HUMAN_COMMENT");
		flow.step("step39");

		assertThat(flow.currentStepId()).isEqualTo("step88");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("REVIEWER_REASON", "HUMAN_COMMENT");
	}

	@Test
	void 상한보다_큰_설계서는_잘린_채로_넘기지_않는다() throws IOException {
		this.write("03-1.design.json", "x".repeat(100001));
		WorkflowStepper flow = this.atStep("step14");
		flow.step("step14");

		// 승인 뒤에 실행을 끝내지 않고 설계 승인으로 돌려보낸다. 잘린 문서 대신 실패 이유가 남는다
		assertThat(flow.status()).isNotEqualTo(WorkFlowExecutionStatus.FAILED);
		assertThat(flow.currentStepId()).isEqualTo("step13");
		assertThat(String.valueOf(flow.state("docs"))).contains("100001").doesNotContain("xxxxxxxxxx");
	}

	@Test
	void 되감아도_새로_쓰는_Agent가_승인_의견을_돌려받는다() {
		WorkflowStepper flow = this.atStep("step09");
		flow.step("step09");
		flow.decide("승인(설계진행)", "REWIND_COMMENT");
		// step10는 문서가 없어 실패하지만, 되감기는 그 앞의 결정 기록만 본다
		flow.step("step228");
		flow.step("step160");
		flow.step("step229");
		flow.step("step10"); // 결정이 어디로 갔는지 기록된 뒤의 실행

		for (String stepId : List.of("step12", "step37")) {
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


	/** 방금 실행한 step의 이력 한 줄입니다. */
	private StepHistoryEntry lastHistory(WorkflowStepper flow) {
		List<StepHistoryEntry> history = flow.history();
		return history.get(history.size() - 1);
	}

}
