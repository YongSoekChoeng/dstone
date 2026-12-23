package net.dstone.ai.runtime.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import net.dstone.ai.common.consts.WorkFlowExecutionStatus;
import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.support.ScriptedChatModel;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * 실행 지표(설계 4.3의 5번)를 봅니다. LLM 회차 3번, Tool 2번인 각본으로 Workflow를 돌려 실행 지표 행의 값이 맞는지,
 * 가드가 막은 횟수와 재현 실행·step 없는 호출의 처리가 맞는지 확인합니다.
 * </pre>
 */
public class ExecutionMetricsTest extends WorkflowTestBase {

	@Autowired
	private ExecutionMetrics metrics;
	@Autowired
	private ExecutionMetricStore store;

	@Test
	void 회차_3번_Tool_2번이면_지표_행에_그_값이_남는다() {
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 Tool 흐름을 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		this.chatModel.answerToolCalls("getCurrentDateTime", "{}");
		this.chatModel.answerToolCalls("validateSqlSyntax", "{\"sql\": \"SELECT 1\"}");
		this.chatModel.answer("끝났습니다");

		WorkFlowExecution execution = this.run("sample-agent-tool-calling", "시간과 SQL을 확인해 줘");
		assertThat(execution.status()).isEqualTo(WorkFlowExecutionStatus.DONE);

		List<Map<String, Object>> rows = this.store.findByExecution(execution.executionId());
		assertThat(rows).hasSize(1);
		Map<String, Object> row = rows.get(0);
		assertThat(row.get("agentId")).isEqualTo("sample-tool-demo-agent");
		assertThat(((Number) row.get("calls")).intValue()).isEqualTo(1);
		assertThat(((Number) row.get("rounds")).intValue()).isEqualTo(3);
		assertThat(((Number) row.get("toolCalls")).intValue()).isEqualTo(2);
		assertThat(((Number) row.get("promptTokens")).longValue()).isEqualTo(3L * ScriptedChatModel.PROMPT_TOKENS_PER_ROUND);
		assertThat(((Number) row.get("completionTokens")).longValue()).isEqualTo(3L * ScriptedChatModel.COMPLETION_TOKENS_PER_ROUND);
		assertThat(((Number) row.get("guardHits")).intValue()).isZero();
		assertThat(this.store.totalsOf(List.of(execution.executionId()))).hasSize(1);
	}

	@Test
	void step이_끝나면_칸을_비우고_같은_칸은_더한다() {
		StepRef step = new StepRef("metrics-unit-1", "step01");
		this.metrics.call(step, "agent-a", "model-x");
		this.metrics.round(step, "agent-a", "model-x", 10, 5, 1, 30);
		this.metrics.guardHit(step, "agent-a");
		this.metrics.stepEnded("metrics-unit-1", "step01");
		// 같은 step을 또 돌면 새 칸이 DB에서 더해진다
		this.metrics.call(step, "agent-a", "model-x");
		this.metrics.round(step, "agent-a", "model-x", 20, 5, 2, 40);
		this.metrics.executionLeft("metrics-unit-1");

		List<Map<String, Object>> rows = this.store.findByExecution("metrics-unit-1");
		assertThat(rows).hasSize(1);
		Map<String, Object> row = rows.get(0);
		assertThat(((Number) row.get("calls")).intValue()).isEqualTo(2);
		assertThat(((Number) row.get("rounds")).intValue()).isEqualTo(2);
		assertThat(((Number) row.get("promptTokens")).longValue()).isEqualTo(30L);
		assertThat(((Number) row.get("toolCalls")).intValue()).isEqualTo(3);
		assertThat(((Number) row.get("guardHits")).intValue()).isEqualTo(1);
		assertThat(((Number) row.get("elapsedMs")).longValue()).isEqualTo(70L);
		assertThat(row.get("model")).isEqualTo("model-x");
	}

	@Test
	void 버린_라운드와_Tool_하나_라운드와_생각_토큰을_센다() {
		StepRef step = new StepRef("metrics-unit-3", "step01");
		this.metrics.round(step, "agent-a", "model-x", 10, 5, 3, 1, 30);
		this.metrics.round(step, "agent-a", "model-x", 10, 5, 4, 2, 90);
		new GuardCounter(this.metrics, step, "agent-a").discarded(90);
		this.metrics.executionLeft("metrics-unit-3");

		Map<String, Object> row = this.store.findByExecution("metrics-unit-3").get(0);
		assertThat(((Number) row.get("singleToolRounds")).intValue()).isEqualTo(1);
		assertThat(((Number) row.get("reasoningTokens")).longValue()).isEqualTo(7L);
		assertThat(((Number) row.get("maxRoundMs")).longValue()).isEqualTo(90L);
		assertThat(((Number) row.get("discardedRounds")).intValue()).isEqualTo(1);
		assertThat(((Number) row.get("discardedMs")).longValue()).isEqualTo(90L);
	}

	@Test
	void Sub_Agent는_따로_한_행이고_가드_도구가_횟수를_센다() {
		StepRef step = new StepRef("metrics-unit-2", "step02");
		this.metrics.round(step, "parent", null, 1, 1, 1, 1);
		this.metrics.round(step, "child", null, 2, 2, 0, 1);
		GuardCounter counter = new GuardCounter(this.metrics, step, "child");
		counter.hit();
		GuardCounter.hit(counter);
		GuardCounter.hit(null); // 도구가 없어도 안전하다
		this.metrics.stepEnded("metrics-unit-2", "step02");

		List<Map<String, Object>> rows = this.store.findByExecution("metrics-unit-2");
		assertThat(rows).hasSize(2);
		for (Map<String, Object> row : rows) {
			int hits = ((Number) row.get("guardHits")).intValue();
			assertThat(hits).isEqualTo("child".equals(row.get("agentId")) ? 2 : 0);
		}
	}

	@Test
	void 재현_실행과_step_없는_호출은_모으지_않는다() {
		this.metrics.round(new StepRef(StepRef.REPLAY_PREFIX + "x", "step01"), "agent-a", null, 1, 1, 0, 1);
		this.metrics.round(null, "agent-a", null, 1, 1, 0, 1);
		this.metrics.executionLeft(StepRef.REPLAY_PREFIX + "x");
		assertThat(this.store.findByExecution(StepRef.REPLAY_PREFIX + "x")).isEmpty();
	}

}
