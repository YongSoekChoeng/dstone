package net.dstone.ai.sm.assist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.api.service.WorkFlowFileService;
import net.dstone.ai.common.definition.workflow.WorkFlowDefinition;
import net.dstone.ai.common.definition.workflow.step.ToolStepDefinition;
import net.dstone.ai.runtime.definitionset.DefinitionSets;
import net.dstone.ai.runtime.step.StepOutcome;
import net.dstone.ai.runtime.step.ToolStepExecutor;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.sm.common.SmSettings;
import net.dstone.ai.tools.file.FileTool;

/**
 * <pre>
 * 도우미의 제안을 원본(JSON)에 반영하고 문서를 다시 그리는 길을 서버 없이 확인합니다.
 * </pre>
 */
class SmAssistOriginalTest {

	private static final String SOURCE = "{\"items\": [{\"id\": \"a\", \"x\": \"1\", \"y\": \"1\"}, {\"id\": \"b\", \"x\": \"2\"}]}";

	@TempDir
	Path dir;

	@Test
	void 설정은_목록으로_읽는다() {
		MockEnvironment environment = new MockEnvironment();
		environment.setProperty("dstone.ai.sm.assist-originals[0].document", "a.md");
		environment.setProperty("dstone.ai.sm.assist-originals[0].source", "a.json");
		environment.setProperty("dstone.ai.sm.assist-originals[0].render-step", "step01");
		SmSettings settings = new SmSettings();
		ReflectionTestUtils.setField(settings, "environment", environment);

		assertThat(settings.assistOriginals()).containsExactly(new SmSettings.AssistOriginal("a.md", "a.json", "step01"));
	}

	@Test
	void 항목의_준_칸만_바꾸고_더하고_뺀다() throws Exception {
		SmAssistService service = this.service(StepOutcome.success("ok"));
		Path source = this.source();

		this.apply(service, source, proposal("item", Map.of("id", "a", "y", "2"), null));
		this.apply(service, source, proposal("item", Map.of("id", "c", "x", "3"), null));
		this.apply(service, source, proposal(null, null, "b"));

		assertThat(new ObjectMapper().readValue(Files.readString(source, StandardCharsets.UTF_8), Object.class))
			.isEqualTo(Map.of("items", List.of(Map.of("id", "a", "x", "1", "y", "2"), Map.of("id", "c", "x", "3"))));
	}

	@Test
	void 그리기가_실패하면_원본을_되돌린다() throws Exception {
		SmAssistService service = this.service(StepOutcome.failure(null, "REASON"));
		Path source = this.source();

		assertThatThrownBy(applying(service, source, proposal(null, null, "a")))
			.isInstanceOf(ResponseStatusException.class).hasMessageContaining("REASON");
		assertThat(Files.readString(source, StandardCharsets.UTF_8)).isEqualTo(SOURCE);
	}

	@Test
	void 없는_항목을_빼라는_제안은_거절한다() throws Exception {
		SmAssistService service = this.service(StepOutcome.success("ok"));
		Path source = this.source();

		assertThatThrownBy(applying(service, source, proposal(null, null, "z"))).hasMessageContaining("원본을 고치지 못했습니다");
		assertThat(Files.readString(source, StandardCharsets.UTF_8)).isEqualTo(SOURCE);
	}

	private ThrowingCallable applying(final SmAssistService service, final Path source, final Map<String, Object> proposal) {
		return new ThrowingCallable() {
			@Override
			public void call() throws Throwable {
				SmAssistOriginalTest.this.apply(service, source, proposal);
			}
		};
	}

	private Path source() throws Exception {
		Path source = this.dir.resolve("a.json");
		Files.writeString(source, SOURCE, StandardCharsets.UTF_8);
		return source;
	}

	private static Map<String, Object> proposal(String itemKey, Map<String, Object> item, String remove) {
		Map<String, Object> proposal = new LinkedHashMap<String, Object>();
		proposal.put("document", "a.json");
		proposal.put("list", "items");
		proposal.put("key", "id");
		if (itemKey != null) {
			proposal.put(itemKey, item);
		}
		if (remove != null) {
			proposal.put("remove", remove);
		}
		return proposal;
	}

	private SmAssistService service(StepOutcome drawn) {
		FileTool fileTool = new FileTool();
		ReflectionTestUtils.setField(fileTool, "environment", new MockEnvironment());
		ToolStepDefinition render = mock(ToolStepDefinition.class);
		when(render.id()).thenReturn("step01");
		when(render.input()).thenReturn(new LinkedHashMap<String, Object>());
		WorkFlowDefinition workflow = mock(WorkFlowDefinition.class);
		when(workflow.steps()).thenReturn(List.of(render));
		DefinitionSets definitionSets = mock(DefinitionSets.class, org.mockito.Answers.RETURNS_DEEP_STUBS);
		when(definitionSets.of(any()).resolveWorkflow(any(), any())).thenReturn(workflow);
		ToolStepExecutor executor = mock(ToolStepExecutor.class);
		when(executor.run(any(), any(), any())).thenReturn(drawn);

		SmAssistService service = new SmAssistService();
		ReflectionTestUtils.setField(service, "fileTool", fileTool);
		ReflectionTestUtils.setField(service, "fileService", mock(WorkFlowFileService.class));
		ReflectionTestUtils.setField(service, "definitionSets", definitionSets);
		ReflectionTestUtils.setField(service, "toolStepExecutor", executor);
		return service;
	}

	/** 원본 문서 하나만 있는 장면에서 제안을 반영합니다. */
	private void apply(SmAssistService service, Path source, Map<String, Object> proposal) throws Exception {
		Object scene = create("Scene");
		WorkFlowExecution execution = mock(WorkFlowExecution.class);
		when(execution.context()).thenReturn(new LinkedHashMap<String, Object>());
		set(scene, "execution", execution);
		set(scene, "executionId", "e");
		Object doc = create("Doc");
		set(doc, "name", "a.json");
		set(doc, "file", new File(source.toString()));
		set(doc, "editable", Boolean.TRUE);
		set(doc, "original", new SmSettings.AssistOriginal("a.md", "a.json", "step01"));
		@SuppressWarnings("unchecked")
		List<Object> docs = (List<Object>) ReflectionTestUtils.getField(scene, "docs");
		docs.add(doc);
		ReflectionTestUtils.invokeMethod(service, "applyProposal", scene, proposal);
	}

	private static Object create(String simpleName) throws Exception {
		Constructor<?> constructor = Class.forName(SmAssistService.class.getName() + "$" + simpleName).getDeclaredConstructor();
		constructor.setAccessible(true);
		return constructor.newInstance();
	}

	private static void set(Object target, String name, Object value) throws Exception {
		Field field = target.getClass().getDeclaredField(name);
		field.setAccessible(true);
		field.set(target, value);
	}

}
