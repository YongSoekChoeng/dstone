package net.dstone.ai.runtime.step;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * <pre>
 * TOOL step이 Tool의 답을 값으로 바꾸는 규칙을 봅니다.
 * 숫자처럼 보이는 글자(git 리비전, 버전)가 숫자로 바뀌어 뜻이 달라지지 않아야 합니다.
 * </pre>
 */
class ToolStepExecutorParseTest {

	private Object parse(String text) {
		ToolStepExecutor executor = new ToolStepExecutor();
		ReflectionTestUtils.setField(executor, "objectMapper", new ObjectMapper());
		return ReflectionTestUtils.invokeMethod(executor, "parse", text);
	}

	@Test
	void 숫자로_되돌아오지_않는_글자는_그대로_둔다() {
		assertThat(this.parse("3813184e7834")).isEqualTo("3813184e7834");
		assertThat(this.parse("3.10")).isEqualTo("3.10");
		assertThat(this.parse("1e3")).isEqualTo("1e3");
	}

	@Test
	void 그대로_되돌아오는_숫자와_JSON은_값으로_읽는다() {
		assertThat(this.parse("5")).isEqualTo(Integer.valueOf(5));
		assertThat(this.parse("2.5")).isEqualTo(Double.valueOf(2.5));
		assertThat(this.parse("{\"a\": 1}")).isEqualTo(Map.of("a", 1));
		assertThat(this.parse("true")).isEqualTo(Boolean.TRUE);
		assertThat(this.parse("글자")).isEqualTo("글자");
	}
}
