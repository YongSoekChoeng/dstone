package net.dstone.ai.workflow.sample;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.dstone.ai.common.consts.WorkFlowExecutionStatus;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.support.ScriptedChatModel;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * sample-step-fix: 검사 step 안의 고치기(fix), 문서 묶음(files·read), clear, maxToolCalls·saveNotice를 확인합니다.
 *
 *   validate(틀리면 fix가 한 번 고치고 그 자리에서 다시 검사) → ask(clear, read: note, Tool 1번까지)
 *
 * - 고친 SQL로 다시 검사해 통과하면 다음 step으로 간다. 고치기는 이력에 "validate.fix"로 남는다.
 * - 고쳐도 틀리면 max(1번)를 넘겨 더 고치지 않고 onFailure로 간다.
 * - ask는 실행 전에 지난 검사 오류를 비우고, 메모를 다시 읽어 Agent에 넘긴다.
 * - Tool 호출 한도를 다 쓰면 알림이 saveNotice 이름으로 남는다.
 * - 읽을 문서가 없으면 Agent를 부르지 않고 그 step이 실패한다.
 * </pre>
 */
public class SampleStepFixTest extends WorkflowTestBase {

	private static final String WORKFLOW_ID = "sample-step-fix";

	@TempDir
	Path workDir;

	private Map<String, Object> input(String sql) {
		Map<String, Object> input = new LinkedHashMap<String, Object>();
		input.put("sql", sql);
		input.put("folder", this.workDir.toString().replace("\\", "/"));
		return input;
	}

	@Test
	void 틀린_SQL은_같은_step_안에서_고치고_다시_검사한다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		Files.writeString(this.workDir.resolve("note.md"), "메모: 지금 몇 시인지 알려 주세요", StandardCharsets.UTF_8);
		this.chatModel.answer("{\"sql\": \"SELECT * FROM member WHERE id = 1\"}");
		this.chatModel.answer("지금은 오후입니다.");

		WorkFlowExecution execution = this.run(WORKFLOW_ID, this.input("SELECT * FORM member WHERE id = 1"));

		assertThat(execution.status()).isEqualTo(WorkFlowExecutionStatus.DONE);
		assertThat(this.stepIds(execution)).contains("validate.fix").endsWith("ask");
		assertThat(((Map<?, ?>) this.state(execution).get("fixed")).get("sql")).isEqualTo("SELECT * FROM member WHERE id = 1");
		assertThat(((Map<?, ?>) execution.output()).get("sql")).isEqualTo("SELECT * FROM member WHERE id = 1");
		// ask 앞에서 clear가 첫 검사의 오류를 비운다
		assertThat(this.state(execution)).doesNotContainKey("validateError");
		// ask는 실행 직전에 읽은 메모를 받는다
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(1))).contains("메모: 지금 몇 시인지 알려 주세요");
	}

	@Test
	void 고쳐도_틀리면_한_번만_고치고_넘어간다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		Files.writeString(this.workDir.resolve("note.md"), "메모", StandardCharsets.UTF_8);
		this.chatModel.answer("{\"sql\": \"SELECT * FORM member\"}");
		this.chatModel.answer("확인했습니다.");

		WorkFlowExecution execution = this.run(WORKFLOW_ID, this.input("SELECT * FORM member WHERE id = 1"));

		assertThat(execution.status()).isEqualTo(WorkFlowExecutionStatus.DONE);
		// 고치기 1번 + ask 1번
		assertThat(this.chatModel.prompts()).hasSize(2);
		assertThat(((Map<?, ?>) execution.output()).get("sql")).isEqualTo("SELECT * FORM member");
	}

	@Test
	void Tool_호출_한도를_다_쓰면_알림이_남는다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		Files.writeString(this.workDir.resolve("note.md"), "지금 몇 시야?", StandardCharsets.UTF_8);
		this.chatModel.answerToolCalls("getCurrentDateTime", "{}");
		this.chatModel.answerToolCalls("getCurrentDateTime", "{}");
		this.chatModel.answer("지금 시각을 확인했습니다.");

		WorkFlowExecution execution = this.run(WORKFLOW_ID, this.input("SELECT 1 FROM dual"));

		assertThat(execution.status()).isEqualTo(WorkFlowExecutionStatus.DONE);
		assertThat(String.valueOf(((Map<?, ?>) execution.output()).get("notice"))).contains("Tool 호출 한도(1번)");
	}

	@Test
	void 읽을_문서가_없으면_Agent를_부르지_않고_실패한다() {
		WorkFlowExecution execution = this.run(WORKFLOW_ID, this.input("SELECT 1 FROM dual"));

		assertThat(execution.status()).isEqualTo(WorkFlowExecutionStatus.FAILED);
		assertThat(this.chatModel.prompts()).isEmpty();
		assertThat(execution.errorMessage()).contains("note");
	}

}
