package net.dstone.ai.runtime.tool;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** TOOL step의 인자에 빈 기본값이 와도 Tool이 값 없음으로 받는지 봅니다. */
class ToolExecutorBlankTest {

	private static final String SCHEMA = "{\"properties\": {\"list\": {\"type\": \"array\"}, \"map\": {\"type\": \"object\"}, \"flag\": {\"type\": \"boolean\"},"
		+ " \"name\": {\"type\": \"string\"}, \"any\": {}}}";

	private String withoutBlanks(String input) {
		return ReflectionTestUtils.invokeMethod(new ToolExecutor(), "withoutBlanks", SCHEMA, input);
	}

	@Test
	void 목록_객체_참거짓_인자의_빈_글자는_빼고_글자와_형태_없는_인자는_둔다() {
		assertThat(this.withoutBlanks("{\"list\":\"\",\"map\":\"\",\"flag\":\"\",\"name\":\"\",\"any\":\"\"}")).isEqualTo("{\"name\":\"\",\"any\":\"\"}");
	}

	@Test
	void 값이_있으면_그대로_넘긴다() {
		String input = "{\"list\":[1],\"flag\":true,\"name\":\"a\"}";
		assertThat(this.withoutBlanks(input)).isEqualTo(input);
	}

	private String unwrap(String raw) {
		return ReflectionTestUtils.invokeMethod(new ToolExecutor(), "unwrap", raw);
	}

	@Test
	void MCP의_글_항목만_글로_풀고_text_칸이_있는_자료_목록은_그대로_둔다() {
		assertThat(this.unwrap("[{\"type\":\"text\",\"text\":\"a\"},{\"type\":\"text\",\"text\":\"b\",\"annotations\":null}]")).isEqualTo("a\nb");
		String rows = "[{\"id\":\"D-01\",\"text\":\"a\"}]";
		assertThat(this.unwrap(rows)).isEqualTo(rows);
	}
}
