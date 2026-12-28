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

import net.dstone.ai.support.ScriptedChatModel;
import net.dstone.ai.support.WorkflowStepper;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * 순서표 줄 실행이 '앞 단계 빠짐'으로 막힌 줄을 냈을 때의 길을 봅니다(sm-workflow 4.46.0, LLM 없음).
 * - 막힌 줄과 까닭을 모아 쓰기 Agent에 넘겨 순서표를 고친다(step249~252).
 * - 테스트 서버를 내려 시험 데이터를 되돌린다(step259).
 * - 고친 순서표는 처음 쓸 때와 같은 확인을 거쳐 원본과 문서로 저장되고, 다시 읽어 처음부터 다시 돈다(step233~151 → step152).
 * - 고치기는 결정마다 한 번이라, 다시 막혀도 행동별 판정으로 넘어간다(step252의 limit).
 * - 막힌 줄이 없으면 바로 행동별 판정으로 간다.
 * </pre>
 */
public class SmScenarioLineFixTest extends WorkflowTestBase {

	private static final String WORKFLOW_ID = "sm-workflow";

	private static final String NOW = "20261228-1200";

	@TempDir
	Path workDir;

	private static final String ORIGINAL = "{\"rows\": ["
		+ "{\"id\": \"S01\", \"behavior\": \"B-01\", \"kind\": \"확인\", \"screen\": \"화면A\", \"task\": \"계산\", \"expect\": \"e1\", \"dbCheck\": \"없음\", \"needs\": \"없음\"},"
		+ "{\"id\": \"S02\", \"behavior\": \"B-01-예1\", \"kind\": \"확인\", \"screen\": \"화면B\", \"task\": \"승인\", \"expect\": \"e2\", \"dbCheck\": \"없음\", \"needs\": \"S01\"}"
		+ "], \"testData\": []}";

	/** 고친 순서표: S01과 S02 사이에 빠졌던 조작 S03을 넣었다. */
	private static final String FIXED = "{\"rows\": ["
		+ "{\"id\": \"S01\", \"behavior\": \"B-01\", \"kind\": \"확인\", \"screen\": \"화면A\", \"task\": \"계산\", \"expect\": \"e1\", \"dbCheck\": \"없음\", \"needs\": \"없음\", \"basis\": \"b\"},"
		+ "{\"id\": \"S03\", \"behavior\": \"\", \"kind\": \"준비\", \"screen\": \"화면A\", \"task\": \"MISSING_STEP\", \"expect\": \"e3\", \"dbCheck\": \"없음\", \"needs\": \"S01\", \"basis\": \"b\"},"
		+ "{\"id\": \"S02\", \"behavior\": \"B-01-예1\", \"kind\": \"확인\", \"screen\": \"화면B\", \"task\": \"승인\", \"expect\": \"e2\", \"dbCheck\": \"없음\", \"needs\": \"S03\", \"basis\": \"b\"}"
		+ "], \"testData\": []}";

	private static final String DONE = "{\"done\":true,\"matched\":true,\"observed\":\"ok\",\"blockedBy\":\"없음\"}";

	private static final String BLOCKED = "{\"done\":false,\"matched\":false,\"observed\":\"자료가 없습니다\",\"problem\":\"PROBLEM_MARK 앞 단계가 없음\",\"blockedBy\":\"앞 단계 빠짐\"}";

	private Path file(String name) {
		return this.workDir.resolve(NOW).resolve(name);
	}

	/** 순서표 원본과 요구 명세를 두고 순서표 읽기(step152)부터 줄 실행 앞(step154)까지 갑니다. */
	private WorkflowStepper toLines() throws IOException {
		Path folder = Files.createDirectories(this.workDir.resolve(NOW));
		Files.writeString(folder.resolve("01.customer_requirement.json"),
			"{\"behaviors\": [{\"id\": \"B-01\", \"examples\": [{\"id\": \"B-01-예1\"}]}]}", StandardCharsets.UTF_8);
		Files.writeString(folder.resolve("03-4.testscenario.json"), ORIGINAL, StandardCharsets.UTF_8);
		// 순서표를 고치는 step은 직전에 설계 원본과 태스크아이템 원본을 읽는다
		Files.writeString(folder.resolve("03-1.design.json"), "{}", StandardCharsets.UTF_8);
		Files.writeString(folder.resolve("03-2.taskitems.json"), "{}", StandardCharsets.UTF_8);
		WorkflowStepper flow = this.stepper(WORKFLOW_ID, this.workDir.toString().replace("\\", "/"));
		flow.put("now", NOW).put("request", "## 현업요청\n요청").put("requirement", "# 요구사항").put("projectId", "noSuchProject")
			.put("projectRevision", Map.of("sourceRoot", "/app/myApp")).put("docs", Map.of("design", "{}"));
		// 번호는 실제 실행처럼 원본 번호 맞추기(step235)가 매긴다
		flow.jumpTo("step235");
		flow.step("step235");
		flow.jumpTo("step152");
		flow.step("step152");
		flow.step("step153");
		flow.step("step238");
		// 테스트 서버 기동(step29)은 이 시험이 보지 않는다
		assertThat(flow.currentStepId()).isEqualTo("step29");
		return flow.jumpTo("step154");
	}

	@Test
	void 앞_단계가_빠져_막히면_순서표를_한_번_고쳐_되돌린_뒤_처음부터_다시_돈다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		WorkflowStepper flow = this.toLines();
		this.chatModel.answer(DONE);
		this.chatModel.answer(BLOCKED);
		flow.step("step154");
		assertThat(flow.currentStepId()).as("" + flow.errorMessage()).isEqualTo("step249");

		flow.step("step249");
		assertThat(flow.currentStepId()).isEqualTo("step250");
		flow.step("step250");
		flow.step("step251");
		assertThat(flow.state("scenarioBlockedRows").toString()).contains("승인");
		assertThat(flow.state("scenarioBlockedProblems").toString()).contains("PROBLEM_MARK");

		int before = this.chatModel.prompts().size();
		this.chatModel.answer(FIXED);
		flow.step("step252");
		assertThat(flow.currentStepId()).as("" + flow.errorMessage() + flow.state("scenarioFixError")).isEqualTo("step259");
		String fixPrompt = ScriptedChatModel.textOf(this.chatModel.prompts().get(before));
		assertThat(fixPrompt).contains("앞 단계 빠짐", "PROBLEM_MARK", "승인");

		for (String stepId : List.of("step259", "step233", "step248", "step150", "step236", "step234", "step235", "step151", "step152")) {
			assertThat(flow.currentStepId()).as(stepId + " " + flow.errorMessage() + flow.state("scenarioCheck") + flow.state("scenarioLinkCheck")).isEqualTo(stepId);
			flow.step(stepId);
		}
		String saved = Files.readString(this.file("03-4.testscenario.json"), StandardCharsets.UTF_8);
		assertThat(saved).contains("MISSING_STEP");
		assertThat(Files.readString(this.file("03-4.testscenario.md"), StandardCharsets.UTF_8)).contains("MISSING_STEP");
		// 다시 읽은 원본으로 모양 확인부터 다시 돈다. 준비 줄의 빈 행동 ID는 뒤 줄에서 채워졌다
		assertThat(flow.currentStepId()).isEqualTo("step153");
		assertThat(flow.state("scenarioFile").toString()).contains("MISSING_STEP", "B-01-예1");
		flow.step("step153");
		flow.step("step238");
		assertThat(flow.currentStepId()).isEqualTo("step29");
		flow.jumpTo("step154");

		// 다시 돌아도 막히면 이번에는 고치지 않고 행동별 판정으로 간다
		this.chatModel.answer(DONE);
		this.chatModel.answer(DONE);
		this.chatModel.answer(BLOCKED);
		flow.step("step154");
		assertThat(((List<?>) flow.state("scenarioLines"))).hasSize(3);
		flow.step("step249");
		flow.step("step250");
		flow.step("step251");
		int calls = this.chatModel.prompts().size();
		flow.step("step252");
		assertThat(this.chatModel.prompts()).hasSize(calls);
		assertThat(flow.currentStepId()).isEqualTo("step155");
	}

	@Test
	void 막힌_줄이_없으면_바로_행동별_판정으로_간다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		WorkflowStepper flow = this.toLines();
		this.chatModel.answer(DONE);
		this.chatModel.answer("{\"done\":false,\"matched\":false,\"observed\":\"x\",\"blockedBy\":\"재료 없음\"}");
		flow.step("step154");
		flow.step("step249");
		assertThat(flow.currentStepId()).isEqualTo("step155");
	}
}
