package net.dstone.ai.runtime.metrics;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Repository;

import net.dstone.ai.common.biz.BaseDao;

/**
 * <pre>
 * AI_WORKFLOW_EXECUTION_METRIC(실행 지표)의 저장과 조회를 맡는 Dao입니다.
 * SQL은 resources/sqlmap/metrics/ExecutionMetricDao.xml에 있습니다.
 *
 * ## 테이블정의
 *  <b>(AI_WORKFLOW_EXECUTION_METRIC - step·Agent별 지표)</b>
 *     EXECUTION_ID, STEP_ID, AGENT_ID(KEY)
 *     MODEL, CALLS, ROUNDS, PROMPT_TOKENS, COMPLETION_TOKENS, TOOL_CALLS, GUARD_HITS, ELAPSED_MS,
 *     MAX_ROUND_MS, SINGLE_TOOL_ROUNDS, REASONING_TOKENS, DISCARDED_ROUNDS, DISCARDED_MS
 * </pre>
 */
@Repository
public class ExecutionMetricStore extends BaseDao {

	private static final String NS = "net.dstone.ai.runtime.metrics.ExecutionMetricStore.";

	/**
	 * 한 칸의 값을 저장합니다. 이미 있는 칸이면 숫자를 더합니다.
	 *
	 * @param cell 더할 값
	 */
	public void add(ExecutionMetrics.Cell cell) {
		Map<String, Object> param = new HashMap<String, Object>();
		param.put("executionId", cell.executionId);
		param.put("stepId", cell.stepId);
		param.put("agentId", cell.agentId);
		param.put("model", cell.model);
		param.put("calls", Integer.valueOf(cell.calls));
		param.put("rounds", Integer.valueOf(cell.rounds));
		param.put("promptTokens", Long.valueOf(cell.promptTokens));
		param.put("completionTokens", Long.valueOf(cell.completionTokens));
		param.put("toolCalls", Integer.valueOf(cell.toolCalls));
		param.put("guardHits", Integer.valueOf(cell.guardHits));
		param.put("elapsedMs", Long.valueOf(cell.elapsedMs));
		param.put("maxRoundMs", Long.valueOf(cell.maxRoundMs));
		param.put("singleToolRounds", Integer.valueOf(cell.singleToolRounds));
		param.put("reasoningTokens", Long.valueOf(cell.reasoningTokens));
		param.put("discardedRounds", Integer.valueOf(cell.discardedRounds));
		param.put("discardedMs", Long.valueOf(cell.discardedMs));
		this.sqlSessionCommon.insert(NS + "upsertMetric", param);
	}

	/**
	 * 실행 한 건의 지표를 step, Agent 순으로 읽습니다.
	 *
	 * @param executionId 실행 id
	 */
	public List<Map<String, Object>> findByExecution(String executionId) {
		return this.sqlSessionCommon.selectList(NS + "selectByExecution", executionId);
	}

	/**
	 * 실행 여러 건의 토큰 합계를 읽습니다(실행 id, promptTokens, completionTokens). 지표가 없는 실행은 빠집니다.
	 *
	 * @param executionIds 실행 id들
	 */
	public List<Map<String, Object>> totalsOf(List<String> executionIds) {
		if (executionIds == null || executionIds.isEmpty()) {
			return new java.util.ArrayList<Map<String, Object>>();
		}
		Map<String, Object> param = new HashMap<String, Object>();
		param.put("ids", executionIds);
		return this.sqlSessionCommon.selectList(NS + "selectTotals", param);
	}

}
