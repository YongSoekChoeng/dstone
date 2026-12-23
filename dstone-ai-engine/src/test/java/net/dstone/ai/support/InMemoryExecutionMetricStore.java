package net.dstone.ai.support;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import net.dstone.ai.runtime.metrics.ExecutionMetricStore;
import net.dstone.ai.runtime.metrics.ExecutionMetrics;

/**
 * <pre>
 * 테스트에서 DB 대신 쓰는 실행 지표 저장소입니다. 운영 SQL(ON CONFLICT ... 더하기)과 같게, 같은 칸이면 숫자를 더합니다.
 * </pre>
 */
public class InMemoryExecutionMetricStore extends ExecutionMetricStore {

	private final Map<String, Map<String, Object>> rows = new TreeMap<String, Map<String, Object>>();

	@Override
	public synchronized void add(ExecutionMetrics.Cell cell) {
		String key = cell.executionId + "\u0000" + cell.stepId + "\u0000" + cell.agentId;
		Map<String, Object> row = this.rows.get(key);
		if (row == null) {
			row = new LinkedHashMap<String, Object>();
			row.put("executionId", cell.executionId);
			row.put("stepId", cell.stepId);
			row.put("agentId", cell.agentId);
			row.put("model", null);
			for (String name : new String[] { "calls", "rounds", "promptTokens", "completionTokens", "toolCalls", "guardHits", "elapsedMs", "maxRoundMs", "singleToolRounds",
				"reasoningTokens", "discardedRounds", "discardedMs" }) {
				row.put(name, Long.valueOf(0));
			}
			this.rows.put(key, row);
		}
		if (cell.model != null) {
			row.put("model", cell.model);
		}
		this.plus(row, "calls", cell.calls);
		this.plus(row, "rounds", cell.rounds);
		this.plus(row, "promptTokens", cell.promptTokens);
		this.plus(row, "completionTokens", cell.completionTokens);
		this.plus(row, "toolCalls", cell.toolCalls);
		this.plus(row, "guardHits", cell.guardHits);
		this.plus(row, "elapsedMs", cell.elapsedMs);
		row.put("maxRoundMs", Long.valueOf(Math.max(((Long) row.get("maxRoundMs")).longValue(), cell.maxRoundMs)));
		this.plus(row, "singleToolRounds", cell.singleToolRounds);
		this.plus(row, "reasoningTokens", cell.reasoningTokens);
		this.plus(row, "discardedRounds", cell.discardedRounds);
		this.plus(row, "discardedMs", cell.discardedMs);
	}

	private void plus(Map<String, Object> row, String name, long value) {
		row.put(name, Long.valueOf(((Long) row.get(name)).longValue() + value));
	}

	@Override
	public synchronized List<Map<String, Object>> findByExecution(String executionId) {
		List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
		for (Map<String, Object> row : this.rows.values()) {
			if (executionId.equals(row.get("executionId"))) {
				result.add(new LinkedHashMap<String, Object>(row));
			}
		}
		return result;
	}

	@Override
	public synchronized List<Map<String, Object>> totalsOf(List<String> executionIds) {
		Map<String, Map<String, Object>> totals = new HashMap<String, Map<String, Object>>();
		for (Map<String, Object> row : this.rows.values()) {
			String id = (String) row.get("executionId");
			if (!executionIds.contains(id)) {
				continue;
			}
			Map<String, Object> total = totals.get(id);
			if (total == null) {
				total = new LinkedHashMap<String, Object>();
				total.put("executionId", id);
				total.put("promptTokens", Long.valueOf(0));
				total.put("completionTokens", Long.valueOf(0));
				total.put("guardHits", Long.valueOf(0));
				totals.put(id, total);
			}
			for (String name : new String[] { "promptTokens", "completionTokens", "guardHits" }) {
				total.put(name, Long.valueOf(((Long) total.get(name)).longValue() + ((Long) row.get(name)).longValue()));
			}
		}
		return new ArrayList<Map<String, Object>>(totals.values());
	}

}
