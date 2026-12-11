package net.dstone.ai.runtime.agent;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import net.dstone.ai.common.exception.AgentContractException;

/**
 * <pre>
 * Agent가 중단돼도 지금까지 부른 Tool 기록이 남는지 서버 없이 확인합니다(ToolCallLog, execution.salvage의 재료).
 * </pre>
 */
class ToolCallLogTest {

	@Test
	void 인자와_결과는_길면_자른다() {
		ToolCallLog log = new ToolCallLog();
		log.add("dbQuery", "x".repeat(1000), "y".repeat(2000));

		String digest = log.digest();
		assertThat(digest).contains("1. dbQuery").contains("…");
		assertThat(digest.length()).isLessThan(ToolCallLog.ARGS_MAX + ToolCallLog.RESULT_MAX + 100);
	}

	@Test
	void 한도를_넘으면_오래된_줄부터_버리고_그_사실을_적는다() {
		ToolCallLog log = new ToolCallLog();
		for (int i = 0; i < 200; i++) {
			log.add("browser_click", "{\"n\":" + i + "}", "r".repeat(ToolCallLog.RESULT_MAX));
		}
		String digest = log.digest();
		assertThat(digest.length()).isLessThanOrEqualTo(ToolCallLog.TOTAL_MAX + 200);
		assertThat(digest).contains("생략").contains("{\"n\":199}").doesNotContain("{\"n\":0}");
	}

	@Test
	void 반복_호출로_중단돼도_중단된_호출까지_남는다() {
		ToolCallLog log = new ToolCallLog();
		RepeatCallGuardCallback.Tracker tracker = new RepeatCallGuardCallback.Tracker(log);
		final ToolCallback guarded = new RepeatCallGuardCallback(new Fake("browser_navigate"), tracker, "sm-verifier-agent", false, 3, 5);

		AgentContractException thrown = null;
		for (int i = 0; i < 5; i++) {
			try {
				guarded.call("{\"url\":\"http://x\"}");
			} catch (AgentContractException e) {
				thrown = e;
			}
		}
		assertThat(thrown).isNotNull();
		assertThat(log.size()).isEqualTo(5);
		assertThat(log.digest()).contains("5. browser_navigate");
	}

	@Test
	void 세지_않는_Tool도_기록한다() {
		ToolCallLog log = new ToolCallLog();
		RepeatCallGuardCallback.Tracker tracker = new RepeatCallGuardCallback.Tracker(log);
		ToolCallback waiting = new RepeatCallGuardCallback(new Fake("browser_wait_for"), tracker, "a", true, 3, 5);
		waiting.call("{}");
		assertThat(log.digest()).contains("browser_wait_for");
	}

	@Test
	void 기록을_안_쓰는_장부는_그대로_동작한다() {
		RepeatCallGuardCallback.Tracker tracker = new RepeatCallGuardCallback.Tracker();
		ToolCallback guarded = new RepeatCallGuardCallback(new Fake("t"), tracker, "a", false, 3, 5);
		assertThat(guarded.call("{}")).isEqualTo("결과");
	}

	private static class Fake implements ToolCallback {
		private final String name;

		Fake(String name) {
			this.name = name;
		}

		@Override
		public ToolDefinition getToolDefinition() {
			return ToolDefinition.builder().name(this.name).description("d").inputSchema("{}").build();
		}

		@Override
		public String call(String toolInput) {
			return "결과";
		}
	}
}
