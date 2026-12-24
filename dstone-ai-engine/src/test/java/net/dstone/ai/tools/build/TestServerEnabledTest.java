package net.dstone.ai.tools.build;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import net.dstone.common.config.ConfigProperty;

/**
 * <pre>
 * dstone.ai.tool.test-server.enabled 설정을 봅니다. false면 서버를 띄우지 않고 환경 탓 실패로 돌려주고,
 * 적지 않았거나 true면 켜진 것으로 봅니다.
 * </pre>
 */
public class TestServerEnabledTest {

	private TestServerService serviceWith(final String value) {
		TestServerService service = new TestServerService();
		ConfigProperty property = new ConfigProperty() {
			@Override
			public String getProperty(String key) {
				return "dstone.ai.tool.test-server.enabled".equals(key) ? value : null;
			}
		};
		ReflectionTestUtils.setField(service, "configProperty", property);
		return service;
	}

	@Test
	void 설정을_적지_않았거나_true면_켜진_것이다() {
		assertThat(this.serviceWith(null).isEnabled()).isTrue();
		assertThat(this.serviceWith("true").isEnabled()).isTrue();
	}

	@Test
	void false면_서버를_띄우지_않고_환경_탓_실패로_돌려준다() {
		TestServerService service = this.serviceWith("false");
		assertThat(service.isEnabled()).isFalse();
		TestServerService.Result result = service.startServer("k", "p", null, null, null, null);
		assertThat(result.success).isFalse();
		assertThat(result.cause).isEqualTo("environment");
		assertThat(result.message).contains("test-server.enabled=false");
	}
}
