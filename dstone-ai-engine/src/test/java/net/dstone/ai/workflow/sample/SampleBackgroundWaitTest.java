package net.dstone.ai.workflow.sample;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

import net.dstone.ai.common.consts.WorkFlowExecutionStatus;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * sample-background-wait: side·sideAfter를 뒤에서 돌리고, 결과를 읽는 collect 직전에 기다립니다. LLM을 부르지 않습니다.
 * 뒤에서 돈 step의 이력은 결과를 합칠 때(collect 앞) 남으므로 main보다 뒤에 옵니다.
 * </pre>
 */
public class SampleBackgroundWaitTest extends WorkflowTestBase {

	private static final String WORKFLOW_ID = "sample-background-wait";

	@Test
	@SuppressWarnings("unchecked")
	void 뒤에서_돈_결과를_기다렸다가_쓴다() {
		WorkFlowExecution execution = this.run(WORKFLOW_ID, "SELECT 1 FROM dual");

		assertThat(execution.status()).isEqualTo(WorkFlowExecutionStatus.DONE);
		assertThat(this.stepIds(execution)).containsExactly("main", "side", "sideAfter", "collect");
		Map<String, Object> output = (Map<String, Object>) execution.output();
		assertThat((Map<String, Object>) output.get("side")).containsEntry("success", Boolean.TRUE);
		assertThat(output.get("sideTime")).isNotNull();
		assertThat(execution.context()).doesNotContainKey("background");
	}

	@Test
	@SuppressWarnings("unchecked")
	void 뒤에서_실패해도_사유만_남기고_끝까지_간다() {
		WorkFlowExecution execution = this.run(WORKFLOW_ID, "SELEC 1 FROM dual");

		assertThat(execution.status()).isEqualTo(WorkFlowExecutionStatus.DONE);
		assertThat(this.stepIds(execution)).containsExactly("main", "side", "collect");
		Map<String, Object> output = (Map<String, Object>) execution.output();
		assertThat(String.valueOf(output.get("sideError"))).contains("문법 오류");
	}

}
