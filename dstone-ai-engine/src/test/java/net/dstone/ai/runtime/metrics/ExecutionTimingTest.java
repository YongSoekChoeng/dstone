package net.dstone.ai.runtime.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import net.dstone.ai.common.consts.StepType;
import net.dstone.ai.runtime.workflow.execution.StepHistoryEntry;

/** 시간 계산(ExecutionTiming)을 지어낸 이력으로 확인합니다: 겹치는 구간 합치기, 승인 대기, 바퀴, 지표 합계. */
public class ExecutionTimingTest {

	private static final Instant BASE = Instant.parse("2026-01-01T00:00:00Z");

	private static StepHistoryEntry entry(String stepId, StepType type, long startSec, long endSec) {
		return new StepHistoryEntry(stepId, type, null, true, (endSec - startSec) * 1000, null, null, BASE.plusSeconds(endSec), null, null);
	}

	@Test
	@SuppressWarnings("unchecked")
	void 겹치는_구간은_한_번만_세고_승인_앞의_빈_시간이_사람_대기다() {
		List<StepHistoryEntry> history = new ArrayList<StepHistoryEntry>();
		history.add(entry("step01", StepType.AGENT, 0, 10));
		history.add(entry("step02[0]", StepType.AGENT, 10, 30));
		history.add(entry("step02[1]", StepType.AGENT, 15, 25)); // 위와 겹침
		history.add(entry("step03", StepType.APPROVAL, 130, 130)); // 100초 대기
		history.add(entry("step01", StepType.AGENT, 140, 150));
		history.add(entry("step02[0]", StepType.AGENT, 150, 160));

		Map<String, Object> metric = new LinkedHashMap<String, Object>();
		metric.put("elapsedMs", Long.valueOf(40000));
		metric.put("discardedMs", Long.valueOf(5000));
		metric.put("maxRoundMs", Long.valueOf(7000));

		Map<String, Object> result = ExecutionTiming.of(history, List.of(metric), Map.of("step01", "첫 단계"));

		assertThat(result.get("elapsedMs")).isEqualTo(160000L);
		assertThat(result.get("machineMs")).isEqualTo(50000L);
		assertThat(result.get("humanWaitMs")).isEqualTo(100000L);
		assertThat(result.get("otherIdleMs")).isEqualTo(10000L);
		assertThat(result.get("llmMs")).isEqualTo(40000L);
		assertThat(result.get("discardedMs")).isEqualTo(5000L);
		assertThat(result.get("maxRoundMs")).isEqualTo(7000L);

		List<Map<String, Object>> loops = (List<Map<String, Object>>) result.get("loops");
		assertThat(loops).extracting("stepId").containsExactly("step01", "step02");
		assertThat(loops).extracting("rounds").containsExactly(2L, 2L);

		List<Map<String, Object>> top = (List<Map<String, Object>>) result.get("topSteps");
		assertThat(top.get(0).get("stepId")).isEqualTo("step02");
		assertThat(top.get(0).get("count")).isEqualTo(3L);
		assertThat(top.get(0).get("totalMs")).isEqualTo(40000L);
		assertThat(top.get(0).get("maxMs")).isEqualTo(20000L);
		assertThat(top.get(1).get("name")).isEqualTo("첫 단계");
	}

	@Test
	void 이력이_없으면_모두_0이다() {
		Map<String, Object> result = ExecutionTiming.of(new ArrayList<StepHistoryEntry>(), new ArrayList<Map<String, Object>>(), Map.of());
		assertThat(result.get("elapsedMs")).isEqualTo(0L);
		assertThat(result.get("machineMs")).isEqualTo(0L);
		assertThat(result.get("startedAt")).isNull();
	}

}
