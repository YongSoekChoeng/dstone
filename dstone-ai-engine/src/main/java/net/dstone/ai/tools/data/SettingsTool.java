package net.dstone.ai.tools.data;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;
import net.dstone.common.config.ConfigProperty;
import net.dstone.common.utils.StringUtil;

/**
 * <pre>
 * application.yml 설정값을 읽는 Tool입니다. 어느 Workflow에서나 TOOL step으로 부릅니다.
 *
 * Workflow가 "이 환경에서 어떤 기능이 켜져 있는지"를 Agent에게 알려 줘야 할 때 씁니다(예: 서버 없이 검증만 하는 환경).
 * 값은 ConfigProperty로 읽으므로 env.properties와 yml, ENC(...) 복호화가 똑같이 적용됩니다.
 *
 * 안전을 위해 dstone.ai. 로 시작하는 설정만 읽고, 비밀번호·키·토큰처럼 보이는 이름은 읽지 않습니다.
 * stepOnly = true라서 LLM에게는 보이지 않습니다.
 * </pre>
 */
@AiTool(stepOnly = true)
public class SettingsTool {

	/** 읽을 수 있는 설정의 접두사입니다. */
	private static final String ALLOWED_PREFIX = "dstone.ai.";

	/** 이 낱말이 든 설정 이름은 비밀값일 수 있어 읽지 않습니다. */
	private static final Pattern SECRET_NAME = Pattern.compile("(?i)(password|passwd|secret|token|api-?key|credential|private|jdbc-url|username)");

	@Autowired
	private ConfigProperty configProperty;

	/**
	 * <pre>
	 * 설정값을 이름을 붙여 돌려줍니다. 돌려주는 값: {이름: 값(글자)}. 설정이 없거나 비었으면 default, default도 없으면 빈 글자입니다.
	 * 항목은 {name, key, default} 입니다. 읽을 수 없는 key(허용 접두사가 아니거나 비밀값처럼 보임)가 있으면 실패입니다.
	 * YAML 예:
	 *   tool: readSettings
	 *   with:
	 *     settings:
	 *       - { name: testServer, key: dstone.ai.tool.test-server.enabled, default: "true" }
	 *   save: settings        → ${state.settings.testServer}
	 * </pre>
	 *
	 * @param settings 읽을 설정들. {name, key, default}가 든 항목의 목록입니다.
	 */
	@ReplaySafe
	@Tool(description = "application.yml 설정값을 읽어 {이름: 값}으로 돌려준다. 항목은 {name, key, default}. dstone.ai. 로 시작하는 설정만, 비밀번호·키·토큰처럼 보이는 이름은 읽지 않는다.")
	public Map<String, Object> readSettings(@ToolParam(description = "읽을 설정 목록. 항목은 {name, key, default}") List<Object> settings) {
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		for (Object item : settings == null ? List.of() : settings) {
			if (!(item instanceof Map<?, ?> options)) {
				return this.fail("readSettings의 항목은 {name, key, default}여야 합니다: " + item);
			}
			String name = this.text(options.get("name"));
			String key = this.text(options.get("key"));
			if (StringUtil.isEmpty(name) || StringUtil.isEmpty(key)) {
				return this.fail("readSettings의 항목에는 name과 key가 있어야 합니다: " + item);
			}
			if (!key.startsWith(ALLOWED_PREFIX) || SECRET_NAME.matcher(key).find()) {
				return this.fail("읽을 수 없는 설정입니다(" + ALLOWED_PREFIX + " 로 시작해야 하고 비밀값 이름이면 안 됩니다): " + key);
			}
			if (result.containsKey(name)) {
				return this.fail("readSettings의 name이 겹칩니다: " + name);
			}
			String value = this.configProperty.getProperty(key);
			String defaultValue = this.text(options.get("default"));
			result.put(name, StringUtil.isEmpty(value) ? (defaultValue == null ? "" : defaultValue) : value.trim());
		}
		return result;
	}

	private String text(Object value) {
		return value == null ? null : String.valueOf(value).trim();
	}

	private Map<String, Object> fail(String message) {
		Map<String, Object> failed = new LinkedHashMap<String, Object>();
		failed.put("success", Boolean.FALSE);
		failed.put("message", message);
		return failed;
	}
}
