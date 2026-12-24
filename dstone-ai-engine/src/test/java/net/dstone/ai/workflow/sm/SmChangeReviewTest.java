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

import net.dstone.ai.api.dto.PendingApproval;
import net.dstone.ai.support.ScriptedChatModel;
import net.dstone.ai.support.WorkflowStepper;
import net.dstone.ai.support.WorkflowTestBase;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * <pre>
 * sm-workflow의 재개발(기본 검증)에 붙은 변경 검토를 LLM 없이 확인합니다(2.23.0).
 * - 바뀐 줄을 검토 Agent에 넘기고, '안 고쳐짐'이 없으면 개발 승인으로 간다.
 * - '안 고쳐짐'이 있으면 한 번 보완하고 컴파일한 뒤 개발 승인으로 간다(서버 검증으로 새지 않는다).
 * - 바뀐 파일이 없으면 검토하지 않는다.
 * - 지난 검토 의견은 다음 개발 전에 비워 승인 화면에 남지 않는다.
 * </pre>
 */
public class SmChangeReviewTest extends WorkflowTestBase {

	private static final String WORKFLOW_ID = "sm-workflow";

	private static final String NOW = "20261130-0900";

	@TempDir
	Path workDir;

	@Test
	void 바뀐_줄을_검토하고_안_고쳐진_것이_없으면_사람에게_간다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		this.chatModel.answer(this.reviewAnswer("해결로 보임 / REVIEW_LINE", 0));
		WorkflowStepper flow = this.afterRedevelop("NEW_LINE");

		flow.step("step73");
		assertThat(flow.currentStepId()).isEqualTo("step74");
		flow.step("step74");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("NEW_LINE", "SYMPTOM_COMMENT");
		flow.step("step75");

		assertThat(flow.currentStepId()).isEqualTo("step19");
		flow.step("step19");
		assertThat(this.notes(flow).get("변경 검토 의견(실행 확인 아님, 보완 전 결과 기준)")).containsExactly("해결로 보임 / REVIEW_LINE");
		assertThat(this.notes(flow)).doesNotContainKey("검토 뒤 보완한 것");
	}

	@Test
	void 안_고쳐진_항목이_있으면_보완_개발로_간다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		this.chatModel.answer(this.reviewAnswer("안 고쳐짐 / REVIEW_LINE", 1));
		WorkflowStepper flow = this.afterRedevelop("NEW_LINE");
		flow.step("step73");
		flow.step("step74");
		flow.step("step75");

		assertThat(flow.currentStepId()).isEqualTo("step76");
	}

	@Test
	void 보완_뒤_컴파일이_실패하면_지난_경고를_지우고_사람에게_간다() {
		WorkflowStepper flow = this.atStep("step77");
		flow.put("projectRevision", Map.of("sourceRoot", this.workDir.resolve("no-source").toString()));
		flow.put("sideEffectScope", List.of("OLD_SCOPE")).put("sideEffectContent", List.of("OLD_CONTENT"));
		flow.step("step77");
		assertThat(flow.currentStepId()).isEqualTo("step199");
		flow.step("step199");
		flow.step("step213");
		flow.step("step214");
		assertThat(flow.currentStepId()).isEqualTo("step131");
		flow.step("step131");

		assertThat(flow.currentStepId()).isEqualTo("step19");
		assertThat(flow.state("sideEffectScope")).isNull();
		assertThat(flow.state("sideEffectContent")).isNull();
		assertThat(String.valueOf(flow.state("sideEffectError"))).contains("확인하지 않았습니다");
	}

	@Test
	void 보완에서_온_동작_변화_확인은_서버_검증을_거치지_않는다() {
		WorkflowStepper flow = this.atStep("step130");
		flow.put("reviewChanges", Map.of("route", "changed"));
		flow.step("step130");

		// step28로 가면 step43의 한도를 이미 써서 서버 검증으로 새게 된다
		assertThat(flow.currentStepId()).isEqualTo("step19");
	}

	@Test
	void 개발이나_자동_수정에서_온_동작_변화_확인은_검증으로_이어진다() {
		WorkflowStepper flow = this.atStep("step130");
		flow.step("step130");

		assertThat(flow.currentStepId()).isEqualTo("step28");
	}

	@Test
	void 바뀐_파일이_없으면_검토하지_않는다() throws IOException {
		WorkflowStepper flow = this.afterRedevelop(null);
		flow.step("step73");

		assertThat(flow.currentStepId()).isEqualTo("step19");
	}

	@Test
	void 지난_검토_의견은_다음_개발_전에_비운다() {
		WorkflowStepper flow = this.atStep("step65");
		flow.put("verificationAll", List.of());
		flow.put("changeReview", Map.of("report", List.of("OLD"), "howToCheck", List.of("OLD"), "notFixed", 1));
		flow.put("reviewFix", Map.of("reportedFixes", List.of("OLD"), "unresolved", List.of("OLD")));
		flow.put("reviewChanges", Map.of("route", "changed"));
		// step65의 clear가 실행 전에 지난 검토와 보완 결과를 비운다(sm-workflow 3.11.0)
		flow.step("step65");
		assertThat(flow.currentStepId()).isEqualTo("step70");
		assertThat(flow.state("changeReview")).isNull();
		assertThat(flow.state("reviewFix")).isNull();
		assertThat(flow.state("reviewChanges")).isNull();

		flow.jumpTo("step19");
		flow.step("step19");
		assertThat(this.notes(flow)).isEmpty();
	}

	/** 개발 전 상태를 남긴(step70) 뒤 파일을 고친 장면을 만듭니다. added가 null이면 고치지 않습니다. */
	private WorkflowStepper afterRedevelop(String added) throws IOException {
		Path file = this.workDir.resolve(NOW).resolve("dev-resources/A.js");
		Files.createDirectories(file.getParent());
		Files.writeString(file, "var a = 1;\n", StandardCharsets.UTF_8);
		WorkflowStepper flow = this.atStep("step70");
		flow.put("developApproval", Map.of("decision", "재개발(기본 검증)", "comment", "SYMPTOM_COMMENT"));
		flow.put("projectId", "myApp").put("projectRevision", Map.of("sourceRoot", "/app/myApp"));
		flow.step("step70");
		if (added != null) {
			Files.writeString(file, "var a = 1;\nvar " + added + " = 2;\n", StandardCharsets.UTF_8);
		}
		return flow.jumpTo("step73");
	}

	private String reviewAnswer(String line, int notFixed) {
		return "{\"report\": [\"" + line + "\"], \"howToCheck\": [\"HOW_TO_CHECK\"], \"notFixed\": " + notFixed + "}";
	}

	/** 개발 승인 화면에 보일 안내(approval.notes)입니다. */
	private Map<String, List<String>> notes(WorkflowStepper flow) {
		PendingApproval pending = ReflectionTestUtils.invokeMethod(this.workFlowExecutionService, "pendingApproval", flow.execution());
		return pending.notes();
	}

	private WorkflowStepper atStep(String stepId) {
		WorkflowStepper flow = this.stepper(WORKFLOW_ID, this.workDir.toString().replace("\\", "/"));
		flow.put("now", NOW).put("request", "## 현업요청").put("docs", Map.of("design", "# 설계", "taskitems", "# 목록"));
		return flow.jumpTo(stepId);
	}

}
