package net.dstone.ai.runtime.metrics;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.dstone.ai.common.consts.StepType;
import net.dstone.ai.runtime.workflow.execution.StepHistoryEntry;

/**
 * <pre>
 * 실행 한 건의 "시간이 어디에 들었나"를 step 실행 이력과 실행 지표(metric)로 계산합니다. 저장하는 것은 없고 부를 때마다 다시 계산합니다.
 *
 * - 각 이력의 구간은 [executedAt - durationMs, executedAt]입니다.
 *   forEach를 동시에 돌린 항목은 순서대로 기록되어 끝 시각이 조금 뒤로 밀릴 수 있습니다.
 * - 기계가 일한 시간(machineMs): 모든 구간을 겹치지 않게 합친 길이
 * - 사람을 기다린 시간(humanWaitMs): APPROVAL 이력이 시작하기 전의 빈 시간. 아직 결정을 기다리는 중인 승인은 이력이 없어 들어가지 않습니다.
 * - 그 밖에 빈 시간(otherIdleMs): 전체에서 위 둘을 뺀 나머지(일시정지, 대기열 등)
 * - LLM 시간(llmMs)은 metric의 ELAPSED_MS 합입니다. Tool 실행 시간은 metric에 따로 없습니다.
 * </pre>
 */
public final class ExecutionTiming {

	private static final int TOP_STEPS = 10;

	private ExecutionTiming() {
	}

	/**
	 * @param history   step 실행 이력
	 * @param metrics   실행 지표 행(ExecutionMetricStore.findByExecution)
	 * @param stepNames step id → 이름(없으면 id만 씀)
	 */
	public static Map<String, Object> of(List<StepHistoryEntry> history, List<Map<String, Object>> metrics, Map<String, String> stepNames) {
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		List<StepHistoryEntry> ordered = new ArrayList<StepHistoryEntry>(history);
		Collections.sort(ordered, new Comparator<StepHistoryEntry>() {
			@Override
			public int compare(StepHistoryEntry left, StepHistoryEntry right) {
				return left.executedAt().compareTo(right.executedAt());
			}
		});

		long machine = 0;
		long humanWait = 0;
		long first = Long.MAX_VALUE;
		long last = Long.MIN_VALUE;
		List<long[]> intervals = new ArrayList<long[]>();
		Map<String, long[]> byStep = new LinkedHashMap<String, long[]>(); // 횟수, 합, 최대, 바퀴
		for (StepHistoryEntry entry : ordered) {
			long end = entry.executedAt().toEpochMilli();
			long start = end - entry.durationMs();
			if (entry.stepType() == StepType.APPROVAL && last != Long.MIN_VALUE && start > last) {
				humanWait += start - last;
			}
			first = Math.min(first, start);
			last = Math.max(last, end);
			intervals.add(new long[] { start, end });

			String stepId = baseId(entry.stepId());
			long[] sum = byStep.get(stepId);
			if (sum == null) {
				sum = new long[4];
				byStep.put(stepId, sum);
			}
			sum[0]++;
			sum[1] += entry.durationMs();
			sum[2] = Math.max(sum[2], entry.durationMs());
			// forEach는 항목마다 이력이 남으므로 첫 항목([0])이 나올 때 한 바퀴로 셉니다.
			if (entry.stepId().equals(stepId) || entry.stepId().equals(stepId + "[0]")) {
				sum[3]++;
			}
		}
		machine = unionLength(intervals);

		long elapsed = first == Long.MAX_VALUE ? 0 : last - first;
		result.put("elapsedMs", Long.valueOf(elapsed));
		result.put("machineMs", Long.valueOf(machine));
		result.put("humanWaitMs", Long.valueOf(humanWait));
		result.put("otherIdleMs", Long.valueOf(Math.max(elapsed - machine - humanWait, 0)));
		result.put("startedAt", first == Long.MAX_VALUE ? null : Instant.ofEpochMilli(first).toString());

		result.put("llmMs", Long.valueOf(total(metrics, "elapsedMs")));
		result.put("discardedMs", Long.valueOf(total(metrics, "discardedMs")));
		result.put("discardedRounds", Long.valueOf(total(metrics, "discardedRounds")));
		result.put("rounds", Long.valueOf(total(metrics, "rounds")));
		result.put("singleToolRounds", Long.valueOf(total(metrics, "singleToolRounds")));
		result.put("toolCalls", Long.valueOf(total(metrics, "toolCalls")));
		result.put("promptTokens", Long.valueOf(total(metrics, "promptTokens")));
		result.put("completionTokens", Long.valueOf(total(metrics, "completionTokens")));
		result.put("reasoningTokens", Long.valueOf(total(metrics, "reasoningTokens")));
		long maxRound = 0;
		for (Map<String, Object> row : metrics) {
			maxRound = Math.max(maxRound, number(row.get("maxRoundMs")));
		}
		result.put("maxRoundMs", Long.valueOf(maxRound));

		result.put("topSteps", topSteps(byStep, stepNames));
		List<Map<String, Object>> loops = new ArrayList<Map<String, Object>>();
		for (Map.Entry<String, long[]> entry : byStep.entrySet()) {
			if (entry.getValue()[3] > 1) {
				Map<String, Object> loop = new LinkedHashMap<String, Object>();
				loop.put("stepId", entry.getKey());
				loop.put("name", stepNames.get(entry.getKey()));
				loop.put("rounds", Long.valueOf(entry.getValue()[3]));
				loops.add(loop);
			}
		}
		result.put("loops", loops);
		return result;
	}

	private static List<Map<String, Object>> topSteps(Map<String, long[]> byStep, Map<String, String> stepNames) {
		List<Map.Entry<String, long[]>> entries = new ArrayList<Map.Entry<String, long[]>>(byStep.entrySet());
		Collections.sort(entries, new Comparator<Map.Entry<String, long[]>>() {
			@Override
			public int compare(Map.Entry<String, long[]> left, Map.Entry<String, long[]> right) {
				return Long.compare(right.getValue()[1], left.getValue()[1]);
			}
		});
		List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
		for (int i = 0; i < entries.size() && i < TOP_STEPS; i++) {
			Map<String, Object> step = new LinkedHashMap<String, Object>();
			step.put("stepId", entries.get(i).getKey());
			step.put("name", stepNames.get(entries.get(i).getKey()));
			step.put("count", Long.valueOf(entries.get(i).getValue()[0]));
			step.put("totalMs", Long.valueOf(entries.get(i).getValue()[1]));
			step.put("maxMs", Long.valueOf(entries.get(i).getValue()[2]));
			result.add(step);
		}
		return result;
	}

	/** forEach 항목의 "step01[3]"은 "step01"로 봅니다. */
	private static String baseId(String stepId) {
		int bracket = stepId.indexOf('[');
		return bracket < 0 ? stepId : stepId.substring(0, bracket);
	}

	/** 겹치는 구간을 합쳐 전체 길이를 잽니다. */
	private static long unionLength(List<long[]> intervals) {
		List<long[]> sorted = new ArrayList<long[]>(intervals);
		Collections.sort(sorted, new Comparator<long[]>() {
			@Override
			public int compare(long[] left, long[] right) {
				return Long.compare(left[0], right[0]);
			}
		});
		long total = 0;
		long start = 0;
		long end = Long.MIN_VALUE;
		for (long[] interval : sorted) {
			if (interval[0] > end) {
				total += end == Long.MIN_VALUE ? 0 : end - start;
				start = interval[0];
				end = interval[1];
			} else {
				end = Math.max(end, interval[1]);
			}
		}
		return total + (end == Long.MIN_VALUE ? 0 : end - start);
	}

	private static long total(List<Map<String, Object>> rows, String name) {
		long sum = 0;
		for (Map<String, Object> row : rows) {
			sum += number(row.get(name));
		}
		return sum;
	}

	private static long number(Object value) {
		return value instanceof Number n ? n.longValue() : 0;
	}

}
