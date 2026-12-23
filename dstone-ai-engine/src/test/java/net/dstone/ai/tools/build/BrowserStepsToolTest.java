package net.dstone.ai.tools.build;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.test.util.ReflectionTestUtils;

import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.common.config.ConfigTool;
import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.runtime.tool.ToolExecutor;
import net.dstone.ai.tools.build.testserver.TestServerRegistry;

/**
 * <pre>
 * 조작 여러 개를 한 번에 실행하는 browserRunSteps를 가짜 브라우저 Tool로 봅니다.
 * </pre>
 */
public class BrowserStepsToolTest {

	private static final String URL = "http://localhost:46627/";
	private static final ObjectMapper JSON = new ObjectMapper();

	private final StepRef step = new StepRef("run", "step01", 0, "item1");
	private final TestServerRegistry registry = new TestServerRegistry();
	private final List<String> codeInputs = new ArrayList<String>();
	private final List<String> calledTools = new ArrayList<String>();
	private final List<String> codeAnswers = new ArrayList<String>();
	private TestServerService service;
	private BrowserStepsTool tool;
	private String alias;
	private ToolContext context;

	/** 이름을 받아 부른 기록을 남기고 준비해 둔 답을 돌려주는 가짜 브라우저 Tool */
	private final class FakeBrowserTool implements ToolCallback {
		private final String name;

		private FakeBrowserTool(String name) {
			this.name = name;
		}

		@Override
		public ToolDefinition getToolDefinition() {
			return ToolDefinition.builder().name(this.name).description("fake").inputSchema("{}").build();
		}

		@Override
		public String call(String toolInput) {
			return this.call(toolInput, null);
		}

		@Override
		public String call(String toolInput, ToolContext toolContext) {
			calledTools.add(this.name);
			if ("browser_snapshot".equals(this.name)) {
				return "[{\"type\":\"text\",\"text\":\"### Snapshot\\n- heading \\\"목록\\\"\"}]";
			}
			codeInputs.add(toolInput);
			String answer = codeAnswers.isEmpty() ? "### Ran Playwright code\n```js\nok\n```" : codeAnswers.remove(0);
			if (answer.startsWith("THROW")) {
				throw new IllegalStateException(answer);
			}
			try {
				return "[{\"type\":\"text\",\"text\":" + JSON.writeValueAsString(answer) + "}]";
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
		}
	}

	@BeforeEach
	void setUp() {
		Map<String, String> setting = new LinkedHashMap<String, String>();
		setting.put("url", "jdbc:x");
		this.alias = this.registry.register("main", setting);
		Map<String, Map<String, String>> connections = new LinkedHashMap<String, Map<String, String>>();
		connections.put(this.alias, setting);
		this.registry.opened(this.step, URL, connections);

		this.service = mock(TestServerService.class);
		Map<String, Object> endpoint = new LinkedHashMap<String, Object>();
		endpoint.put("url", URL);
		endpoint.put("aliases", List.of(this.alias));
		when(this.service.endpoint(anyString(), any())).thenReturn(endpoint);

		ConfigTool configTool = mock(ConfigTool.class);
		when(configTool.findByName(any(), anyString())).thenAnswer(new org.mockito.stubbing.Answer<ToolCallback>() {
			@Override
			public ToolCallback answer(org.mockito.invocation.InvocationOnMock invocation) {
				return new FakeBrowserTool(invocation.getArgument(1));
			}
		});
		ToolExecutor executor = new ToolExecutor();
		ReflectionTestUtils.setField(executor, "configTool", configTool);

		this.tool = new BrowserStepsTool();
		ReflectionTestUtils.setField(this.tool, "service", this.service);
		ReflectionTestUtils.setField(this.tool, "registry", this.registry);
		ReflectionTestUtils.setField(this.tool, "toolExecutor", executor);
		this.context = new ToolContext(StepRef.toolContextOf("", this.step));
	}

	private static BrowserStepsTool.Step one(String code) {
		return new BrowserStepsTool.Step(code, null, null);
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> stepsOf(Map<String, Object> result) {
		return (List<Map<String, Object>>) result.get("steps");
	}

	private Map<String, Object> run(BrowserStepsTool.Step... steps) {
		return this.tool.browserRunSteps("P", null, java.util.Arrays.asList(steps), this.context);
	}

	private static final String GOTO = "await page.goto('{{testServer}}/home');";
	private static final String CLICK = "await page.getByRole('button', { name: 'a' }).click();";

	@Test
	void 차례로_실행하고_브라우저_기록을_남기며_화면을_돌려준다() {
		this.codeAnswers.add("### Result\n{\"value\":null,\"url\":\"" + URL + "home\",\"dialogs\":[],\"consoleErrors\":[]}\n### Ran Playwright code");
		this.codeAnswers.add("### Result\n{\"value\":\"3\",\"dialogs\":[{\"type\":\"confirm\",\"message\":\"ok?\",\"answered\":true,\"accept\":true}]}");
		Map<String, Object> result = this.run(one(GOTO), new BrowserStepsTool.Step("await page.getByLabel('n').fill('3');", "accept", null));
		assertThat(result.get("ok")).isEqualTo(true);
		assertThat(stepsOf(result).get(0)).containsEntry("url", URL + "home");
		assertThat(stepsOf(result).get(1)).containsEntry("value", "3").containsEntry("dialogs", List.of("confirm: ok?"));
		assertThat((String) result.get("snapshot")).contains("목록");
		List<Map<String, Object>> records = this.registry.records(List.of(this.alias));
		assertThat(records).extracting("kind").containsExactly("browser", "browser", "dialog");
		assertThat((String) records.get(0).get("code")).contains(TestServerRegistry.SERVER_TOKEN);
		assertThat(records.get(0)).containsEntry("step", "step01").containsEntry("item", "item1");
	}

	@Test
	void 첫_실패에서_멈추고_실패한_조작은_기록하지_않는다() {
		this.codeAnswers.add("### Result\n{}");
		this.codeAnswers.add("### Error\nTimeoutError: locator.click: Timeout 5000ms exceeded.");
		Map<String, Object> result = this.run(one(GOTO), one(CLICK), one(CLICK));
		assertThat(result.get("ok")).isEqualTo(false);
		assertThat(result.get("failedAt")).isEqualTo(2);
		assertThat(stepsOf(result)).hasSize(2);
		assertThat((String) stepsOf(result).get(1).get("error")).contains("Timeout");
		assertThat(this.registry.records(List.of(this.alias))).hasSize(1);
	}

	@Test
	void 허용하지_않는_코드는_실행하지_않는다() {
		Map<String, Object> result = this.run(one("await page.evaluate('1');"));
		assertThat(result.get("failedAt")).isEqualTo(1);
		assertThat(this.calledTools).isEmpty();
	}

	@Test
	void 화면을_열기_전에는_주소_이동부터_한다() {
		Map<String, Object> result = this.run(one(CLICK));
		assertThat((String) stepsOf(result).get(0).get("error")).contains("page.goto");
		assertThat(this.calledTools).isEmpty();
	}

	@Test
	void 서버를_받지_않은_step은_거부한다() {
		this.context = new ToolContext(StepRef.toolContextOf("", new StepRef("run", "other", 0, "1")));
		Map<String, Object> result = this.run(one(GOTO));
		assertThat((String) result.get("message")).contains("startTestServer");
	}

	@Test
	void 확인_창에_응답을_주지_않으면_실패로_알린다() {
		this.codeAnswers.add("### Result\n{}");
		this.codeAnswers.add("### Result\n{\"dialogs\":[{\"type\":\"confirm\",\"message\":\"ok?\",\"answered\":false,\"accept\":false}]}");
		Map<String, Object> result = this.run(one(GOTO), one(CLICK));
		assertThat(result.get("failedAt")).isEqualTo(2);
		assertThat((String) stepsOf(result).get(1).get("error")).contains("dialog");
	}
}
