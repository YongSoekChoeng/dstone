package net.dstone.ai.tools.data;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import net.dstone.common.config.ConfigProperty;

/**
 * <pre>
 * readSettings: 설정값을 이름을 붙여 읽고, 없으면 default를 쓰며, 허용 접두사 밖이거나 비밀값 이름이면 읽지 않습니다.
 * </pre>
 */
public class SettingsToolTest {

	private SettingsTool tool() {
		SettingsTool tool = new SettingsTool();
		ConfigProperty property = new ConfigProperty() {
			@Override
			public String getProperty(String key) {
				if ("dstone.ai.tool.sample.enabled".equals(key)) {
					return " false ";
				}
				return null;
			}
		};
		ReflectionTestUtils.setField(tool, "configProperty", property);
		return tool;
	}

	private Map<String, Object> item(String name, String key, String def) {
		return def == null ? Map.<String, Object>of("name", name, "key", key) : Map.<String, Object>of("name", name, "key", key, "default", def);
	}

	@Test
	void 값을_이름으로_돌려주고_없으면_default를_쓴다() {
		Map<String, Object> result = this.tool().readSettings(List.<Object>of(
			this.item("sample", "dstone.ai.tool.sample.enabled", "true"),
			this.item("missing", "dstone.ai.tool.none.enabled", "true"),
			this.item("blank", "dstone.ai.tool.none.other", null)));
		assertThat(result).containsEntry("sample", "false").containsEntry("missing", "true").containsEntry("blank", "");
	}

	@Test
	void 허용_접두사_밖이나_비밀값_이름은_실패한다() {
		assertThat(this.tool().readSettings(List.<Object>of(this.item("a", "spring.datasource.url", null)))).containsEntry("success", Boolean.FALSE);
		assertThat(this.tool().readSettings(List.<Object>of(this.item("b", "dstone.ai.tool.db.password", null)))).containsEntry("success", Boolean.FALSE);
		assertThat(this.tool().readSettings(List.<Object>of(this.item("c", "dstone.ai.security.auth.api-key", null)))).containsEntry("success", Boolean.FALSE);
	}

	@Test
	void 이름이_겹치거나_모양이_틀리면_실패한다() {
		assertThat(this.tool().readSettings(List.<Object>of(this.item("x", "dstone.ai.a", null), this.item("x", "dstone.ai.b", null)))).containsEntry("success", Boolean.FALSE);
		assertThat(this.tool().readSettings(List.<Object>of("dstone.ai.a"))).containsEntry("success", Boolean.FALSE);
	}
}
