package net.dstone.ai.tools.http;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

/** HTTP Tool이 엔진 자신(같은 컴퓨터의 server.port)을 부르지 못하는지 봅니다(엔진개선 설계 5.7). */
class HttpCallToolSelfTest {

	@Test
	void 화이트리스트에_있어도_엔진_자신은_거부한다() {
		HttpCallTool tool = new HttpCallTool();
		MockEnvironment env = new MockEnvironment();
		env.setProperty("server.port", "8081");
		env.setProperty("dstone.ai.tool.http.allowed-hosts[0]", "localhost");
		ReflectionTestUtils.setField(tool, "environment", env);

		assertThat(tool.isEngineItself(URI.create("http://localhost:8081/console/management/improve/projects"))).isTrue();
		assertThat(tool.isEngineItself(URI.create("http://127.0.0.1:8081/api/ai/workflow/executions"))).isTrue();
		assertThat(tool.isEngineItself(URI.create("http://localhost:9090/app"))).as("테스트 서버 등 다른 포트는 괜찮다").isFalse();
		assertThat(tool.isEngineItself(URI.create("http://example.com:8081/"))).isFalse();
		assertThat(tool.httpGet("http://localhost:8081/api/ai/workflow/executions")).startsWith("실패: 이 엔진 자신의 주소는");
	}

}
