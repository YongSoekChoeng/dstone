package net.dstone.ai.runtime.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;

import net.dstone.ai.common.definition.agent.AgentDefinition;
import net.dstone.ai.common.registry.AgentRegistry;
import net.dstone.ai.support.ScriptedChatModel;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * execution.preTools(LLM을 부르기 전에 엔진이 대신 부르는 Tool)를 확인합니다.
 * </pre>
 */
public class PreToolsTest extends WorkflowTestBase {

	@Autowired
	private AgentExecutor agentExecutor;

	@Autowired
	private AgentRegistry agentRegistry;

	private String file;

	@BeforeEach
	void writeFile() throws Exception {
		File target = new File(MODULE_DIR, "target/pre-tools-test.txt");
		Files.write(target.toPath(), "pre-tools-marker".getBytes(StandardCharsets.UTF_8));
		this.file = target.getAbsolutePath();
	}

	/** input(글자)을 파일 경로로 넘겨 readFileTail을 미리 부르는 Agent입니다. readFileTail이 성공해야 readFile을 부를 수 있습니다. */
	private AgentDefinition agent(List<String> allowed, Boolean visible, Map<String, List<String>> prerequisites, Map<String, Object> with) {
		AgentDefinition base = this.agentRegistry.find("sample-basic-echo-agent");
		AgentDefinition.PreTool preTool = new AgentDefinition.PreTool("readFileTail", with, visible);
		AgentDefinition.Execution execution = new AgentDefinition.Execution(null, null, null, null, null, null, prerequisites, null, null, List.of(preTool), null, null);
		return new AgentDefinition(base.id(), base.version(), base.role(), base.description(), base.model(), base.prompt(), base.input(), base.output(),
			new AgentDefinition.Tools(allowed), base.skills(), base.subAgents(), base.allowedCallers(), execution);
	}

	private Map<String, Object> pathArgument() {
		return Map.of("fileFullPath", "${input}");
	}

	@Test
	void 결과가_첫_요청에_붙고_선행_조건이_풀린다() {
		if (this.chatModel.isLlmCall()) {
			return;
		}
		this.chatModel.answerToolCalls("readFile", "{\"filePath\": \"" + this.file.replace("\\", "/") + "\"}");
		this.chatModel.answer("done");
		Object answer = this.agentExecutor.call(this.agent(List.of("readFileTail", "readFile"), null, Map.of("readFileTail", List.of("readFile")), this.pathArgument()),
			null, null, this.file, null, null, null, null);

		assertThat(answer).isEqualTo("done");
		List<Prompt> prompts = this.chatModel.prompts();
		assertThat(ScriptedChatModel.textOf(prompts.get(0))).contains("[엔진이 미리 부른 Tool]").contains("### readFileTail").contains("pre-tools-marker");
		assertThat(ScriptedChatModel.textOf(prompts.get(1))).doesNotContain("뒤에만 부를 수 있습니다");
	}

	@Test
	void 숨긴_Tool은_Agent에게_주지_않고_부른다() {
		if (this.chatModel.isLlmCall()) {
			return;
		}
		this.chatModel.answer("done");
		this.agentExecutor.call(this.agent(List.of("readFile"), Boolean.FALSE, null, this.pathArgument()), null, null, this.file, null, null, null, null);

		Prompt prompt = this.chatModel.prompts().get(0);
		assertThat(ScriptedChatModel.textOf(prompt)).contains("pre-tools-marker");
		assertThat(prompt.getOptions().toString()).doesNotContain("readFileTail");
	}

	@Test
	void 정의_검사() throws Exception {
		this.check(this.agent(List.of("readFileTail"), null, null, this.pathArgument()));
		this.check(this.agent(List.of("readFile"), Boolean.FALSE, null, this.pathArgument()));
		assertThat(this.failureOf(this.agent(List.of("readFile"), null, null, this.pathArgument()))).contains("tools.allowed에 없습니다");
		assertThat(this.failureOf(this.agent(List.of("readFileTail"), null, null, Map.of("fileFullPath", "${state.path}")))).contains("input만 읽을 수 있습니다");
	}

	private void check(AgentDefinition definition) throws Exception {
		Method check = AgentRegistry.class.getDeclaredMethod("checkPreTools", AgentDefinition.class, List.class);
		check.setAccessible(true);
		check.invoke(this.agentRegistry, definition, this.configTool.toolNames());
	}

	private String failureOf(AgentDefinition definition) throws Exception {
		try {
			this.check(definition);
		} catch (InvocationTargetException e) {
			return e.getCause().getMessage();
		}
		return "";
	}
}
