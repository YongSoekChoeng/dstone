package net.dstone.ai.workflow.sample;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import net.dstone.ai.common.consts.WorkFlowExecutionStatus;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * sample-foreach-sequential: forEach에 sequential: true를 준 TOOL step입니다. LLM을 부르지 않습니다.
 * 항목이 목록 순서대로 하나씩 도는지, 실패한 항목에서 멈추고 뒤 항목은 실행하지 않는지 봅니다.
 * </pre>
 */
public class SampleForeachSequentialTest extends WorkflowTestBase {

	private static final String WORKFLOW_ID = "sample-foreach-sequential";

	@Test
	void 모두_올바르면_목록_순서대로_하나씩_돈다() {
		WorkFlowExecution execution = this.run(WORKFLOW_ID,
			this.json("{\"sqlList\": [\"SELECT 1 FROM dual\", \"SELECT 2 FROM dual\", \"SELECT 3 FROM dual\"]}"));

		assertThat(execution.status()).isEqualTo(WorkFlowExecutionStatus.DONE);
		assertThat((List<?>) execution.output()).hasSize(3);
		assertThat(this.stepIds(execution)).containsExactly("validateEach[0]", "validateEach[1]", "validateEach[2]");
	}

	@Test
	void 앞_항목이_실패하면_거기서_멈추고_뒤_항목은_실행하지_않는다() {
		WorkFlowExecution execution = this.run(WORKFLOW_ID,
			this.json("{\"sqlList\": [\"SELECT 1 FROM dual\", \"SELEC 1 FROM dual\", \"SELECT 3 FROM dual\"]}"));

		assertThat(execution.status()).isEqualTo(WorkFlowExecutionStatus.FAILED);
		assertThat(execution.errorMessage()).contains("SELEC");
		// 실행 이력에는 돈 항목만 남는다(셋째는 실행하지 않았다).
		assertThat(this.stepIds(execution)).containsExactly("validateEach[0]", "validateEach[1]");
	}

	@Test
	@SuppressWarnings("unchecked")
	void 실행하지_않은_항목은_기록에_실행하지_않았다고_남는다() {
		WorkFlowExecution execution = this.run(WORKFLOW_ID,
			this.json("{\"sqlList\": [\"SELEC 1 FROM dual\", \"SELECT 2 FROM dual\"]}"));

		Object rows = this.state(execution).get("rows");
		assertThat(rows).isInstanceOf(List.class);
		List<Map<String, Object>> list = (List<Map<String, Object>>) rows;
		assertThat(list).hasSize(2);
		assertThat(list.get(0).get("success")).isEqualTo(Boolean.FALSE);
		assertThat(list.get(1).get("success")).isEqualTo(Boolean.FALSE);
		assertThat(String.valueOf(list.get(1).get("error"))).contains("실행하지 않았습니다");
	}

}
