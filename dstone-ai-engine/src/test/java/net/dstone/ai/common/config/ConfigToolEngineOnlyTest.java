package net.dstone.ai.common.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.context.ApplicationContext;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * <pre>
 * MCP 정의의 engineOnlyTools(엔진 안에서만 부르는 Tool)가 Agent에게 보이지 않고 엔진의 이름 찾기로만 찾아지는지 봅니다.
 * </pre>
 */
class ConfigToolEngineOnlyTest {

	private static ToolCallback tool(final String name) {
		return new ToolCallback() {
			@Override
			public ToolDefinition getToolDefinition() {
				return ToolDefinition.builder().name(name).description("fake").inputSchema("{}").build();
			}

			@Override
			public String call(String toolInput) {
				return "ok";
			}

			@Override
			public String call(String toolInput, ToolContext toolContext) {
				return "ok";
			}
		};
	}

	@Test
	void 엔진_전용_MCP_Tool은_Agent_목록에서_빠지고_이름으로만_찾는다() {
		ConfigMcp mcp = mock(ConfigMcp.class);
		when(mcp.toolCallbacks()).thenReturn(List.of(tool("browser_click"), tool("browser_run_code_unsafe")));
		when(mcp.repeatableToolNames()).thenReturn(Set.of());
		when(mcp.engineOnlyToolNames()).thenReturn(Set.of("browser_run_code_unsafe"));
		ApplicationContext context = mock(ApplicationContext.class);
		when(context.getBeansWithAnnotation(net.dstone.ai.common.annotation.AiTool.class)).thenReturn(new HashMap<String, Object>());

		ConfigTool configTool = new ConfigTool();
		ReflectionTestUtils.setField(configTool, "applicationContext", context);
		ReflectionTestUtils.setField(configTool, "configMcp", mcp);
		ReflectionTestUtils.setField(configTool, "environment", new MockEnvironment());
		configTool.discover();

		assertThat(configTool.isStepOnly("browser_run_code_unsafe")).isTrue();
		assertThat(configTool.isStepOnly("browser_click")).isFalse();
		List<String> names = new java.util.ArrayList<String>();
		for (ToolCallback callback : configTool.toolCallbacks(null, List.of("*"))) {
			names.add(callback.getToolDefinition().name());
		}
		assertThat(names).containsExactly("browser_click");
		assertThat(configTool.findByName(null, "browser_run_code_unsafe")).isNotNull();
	}

}
