package net.dstone.ai.sm.assist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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

		assertThat(settings.assistOriginals()).containsExactly(new SmSettings.AssistOriginal("a.md", "a.json", "step01", null, null, null));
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
	void afterKey로_항목을_끼우고_옮긴다() throws Exception {
		SmAssistService service = this.service(StepOutcome.success("ok"));
		Path source = this.source();

		Map<String, Object> inserted = proposal("item", Map.of("id", "c", "x", "3"), null);
		inserted.put("afterKey", "a");
		this.apply(service, source, inserted);
		assertThat(ids(source)).containsExactly("a", "c", "b");
		Map<String, Object> moved = proposal("item", Map.of("id", "b"), null);
		moved.put("afterKey", FileTool.FIRST_PLACE);
		this.apply(service, source, moved);
		assertThat(ids(source)).containsExactly("b", "a", "c");

		Map<String, Object> unknown = proposal("item", Map.of("id", "d"), null);
		unknown.put("afterKey", "z");
		String before = Files.readString(source, StandardCharsets.UTF_8);
		assertThatThrownBy(applying(service, source, unknown)).hasMessageContaining("afterKey");
		assertThat(Files.readString(source, StandardCharsets.UTF_8)).isEqualTo(before);
	}

	private static List<String> ids(Path source) throws Exception {
		Map<?, ?> document = new ObjectMapper().readValue(Files.readString(source, StandardCharsets.UTF_8), Map.class);
		List<String> ids = new ArrayList<String>();
		for (Object item : (List<?>) document.get("items")) {
			ids.add(String.valueOf(((Map<?, ?>) item).get("id")));
		}
		return ids;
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
	void 글을_바꾸던_옛_제안은_거절한다() throws Exception {
		SmAssistService service = this.service(StepOutcome.success("ok"));
		Path source = this.source();
		Map<String, Object> proposal = new LinkedHashMap<String, Object>();
		proposal.put("document", "a.md");
		proposal.put("before", "1");
		proposal.put("after", "2");

		assertThatThrownBy(applying(service, source, proposal)).isInstanceOf(ResponseStatusException.class)
			.hasMessageContaining("옛 형식이라 반영할 수 없습니다");
		assertThat(Files.readString(source, StandardCharsets.UTF_8)).isEqualTo(SOURCE);
	}

	@Test
	void 잠근_목록은_도우미가_고치지_못한다() throws Exception {
		SmAssistService service = this.service(StepOutcome.success("ok"));
		Path source = this.source();
		Map<String, Object> proposal = proposal(null, null, "a");
		proposal.put("list", "locked");

		assertThatThrownBy(applying(service, source, proposal)).isInstanceOf(ResponseStatusException.class).hasMessageContaining("고칠 수 없습니다");
		assertThat(Files.readString(source, StandardCharsets.UTF_8)).isEqualTo(SOURCE);
	}

	@Test
	void 감추는_파일과_잠근_목록은_설정에서_읽는다() {
		MockEnvironment environment = new MockEnvironment();
		environment.setProperty("dstone.ai.sm.hidden-documents", "a.md, b.md");
		environment.setProperty("dstone.ai.sm.assist-originals[0].document", "a.md");
		environment.setProperty("dstone.ai.sm.assist-originals[0].locked-lists[0]", "decisions");
		SmSettings settings = new SmSettings();
		ReflectionTestUtils.setField(settings, "environment", environment);

		assertThat(settings.hiddenDocuments()).containsExactly("a.md", "b.md");
		assertThat(settings.assistOriginals().get(0).locked("decisions")).isTrue();
		assertThat(settings.assistOriginals().get(0).locked("items")).isFalse();
	}

	@Test
	void 없는_항목을_빼라는_제안은_거절한다() throws Exception {
		SmAssistService service = this.service(StepOutcome.success("ok"));
		Path source = this.source();

		assertThatThrownBy(applying(service, source, proposal(null, null, "z"))).hasMessageContaining("원본을 고치지 못했습니다");
		assertThat(Files.readString(source, StandardCharsets.UTF_8)).isEqualTo(SOURCE);
	}

	@Test
	void 그리는_step이_여럿이면_하나라도_실패할_때_원본을_되돌리고_모두_다시_그린다() throws Exception {
		MockEnvironment environment = new MockEnvironment();
		environment.setProperty("dstone.ai.sm.assist-originals[0].document", "a.md");
		environment.setProperty("dstone.ai.sm.assist-originals[0].source", "a.json");
		environment.setProperty("dstone.ai.sm.assist-originals[0].render-steps[0]", "step01");
		environment.setProperty("dstone.ai.sm.assist-originals[0].render-steps[1]", "step02");
		SmSettings settings = new SmSettings();
		ReflectionTestUtils.setField(settings, "environment", environment);
		assertThat(settings.assistOriginals().get(0).steps()).containsExactly("step01", "step02");

		SmAssistService service = this.service(StepOutcome.success("ok"));
		ToolStepExecutor executor = (ToolStepExecutor) ReflectionTestUtils.getField(service, "toolStepExecutor");
		when(executor.run(any(), any(), any())).thenReturn(StepOutcome.success("ok"), StepOutcome.failure(null, "SECOND"),
			StepOutcome.success("ok"), StepOutcome.success("ok"));
		Path source = this.source();

		assertThatThrownBy(applying(service, source, proposal(null, null, "a"), "step01", "step02")).hasMessageContaining("SECOND");
		assertThat(Files.readString(source, StandardCharsets.UTF_8)).isEqualTo(SOURCE);
		verify(executor, times(4)).run(any(), any(), any());
	}

	@Test
	void 뒤_항목이_가리키는_줄은_지금_번호로_알리고_빼지_않는다() throws Exception {
		SmAssistService service = this.service(StepOutcome.success("ok"));
		Path source = this.dir.resolve("a.json");
		String rows = "{\"rows\": [{\"id\": \"S01\", \"line\": 1, \"needs\": \"없음\"}, {\"id\": \"S02\", \"line\": 2, \"needs\": \"S01\"},"
			+ " {\"id\": \"S03\", \"line\": 3, \"needs\": \"S01, S02\"}]}";
		Files.writeString(source, rows, StandardCharsets.UTF_8);
		Map<String, Object> proposal = proposal(null, null, "S01");
		proposal.put("list", "rows");

		assertThatThrownBy(applying(service, source, proposal)).isInstanceOf(ResponseStatusException.class)
			.hasMessageContaining("1번 줄은 2번, 3번 줄이 앞 줄로 쓰고 있어 뺄 수 없습니다.");
		assertThat(Files.readString(source, StandardCharsets.UTF_8)).isEqualTo(rows);
	}

	@Test
	void 화면에는_항목_id_대신_지금_번호를_보인다() {
		List<Map<String, Object>> current = List.of(row("S01", 1), row("S02", 2), row("S05", 3));
		Map<String, Object> insert = proposal("item", Map.of("id", "S32", "needs", "S02"), null);
		insert.put("list", "rows");
		insert.put("afterKey", "S02");
		insert.put("before", "(새 항목)");
		insert.put("after", "id: S32\nneeds: S02\nneedsLines: 9\n(자리: S02 뒤)");
		Map<String, Object> remove = proposal(null, null, "S05");
		remove.put("list", "rows");
		remove.put("before", "id: S05\nline: 3\ntask: t");
		remove.put("after", "(삭제)");
		remove.put("reason", "S05를 뺌");
		Map<String, Object> detail = new LinkedHashMap<String, Object>();
		detail.put("proposals", List.of(insert, remove));
		detail.put("followups", List.of("S02의 needs를 새 줄(S32)로", "S-01 화면"));
		Map<String, Object> message = new LinkedHashMap<String, Object>();
		message.put("role", "assistant");
		message.put("body", "2번 줄(S02) 뒤, S05와 S050");
		message.put("detail", detail);

		AssistNumbers.show(List.of(message), "a.json", new SmSettings.ItemNumber("rows", "line", "needs", List.of("needsLines")), current);

		assertThat(message.get("body")).isEqualTo("2번 줄 뒤, 3번 줄과 S050");
		assertThat(detail.get("followups")).isEqualTo(List.of("2번 줄의 needs를 새 줄로", "S-01 화면"));
		assertThat(insert.get("after")).isEqualTo("2번 줄 뒤에 새 줄\nneeds: 2번 줄");
		assertThat(insert.get("afterKey")).isEqualTo("S02");
		assertThat(remove.get("before")).isEqualTo("3번 줄\ntask: t");
		assertThat(remove.get("after")).isEqualTo("3번 줄 빼기");
		assertThat(remove.get("remove")).isEqualTo("S05");
		assertThat(remove.get("reason")).isEqualTo("3번 줄을 뺌");
	}

	private static Map<String, Object> row(String id, int line) {
		Map<String, Object> row = new LinkedHashMap<String, Object>();
		row.put("id", id);
		row.put("line", Integer.valueOf(line));
		return row;
	}

	private ThrowingCallable applying(final SmAssistService service, final Path source, final Map<String, Object> proposal, final String... steps) {
		return new ThrowingCallable() {
			@Override
			public void call() throws Throwable {
				SmAssistOriginalTest.this.apply(service, source, proposal, steps);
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
		ToolStepDefinition second = mock(ToolStepDefinition.class);
		when(second.id()).thenReturn("step02");
		when(second.input()).thenReturn(new LinkedHashMap<String, Object>());
		WorkFlowDefinition workflow = mock(WorkFlowDefinition.class);
		when(workflow.steps()).thenReturn(List.of(render, second));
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
	private void apply(SmAssistService service, Path source, Map<String, Object> proposal, String... steps) throws Exception {
		Object scene = create("Scene");
		WorkFlowExecution execution = mock(WorkFlowExecution.class);
		when(execution.context()).thenReturn(new LinkedHashMap<String, Object>());
		set(scene, "execution", execution);
		set(scene, "executionId", "e");
		Object doc = create("Doc");
		set(doc, "name", "a.json");
		set(doc, "file", new File(source.toString()));
		set(doc, "editable", Boolean.TRUE);
		set(doc, "original", new SmSettings.AssistOriginal("a.md", "a.json", "step01", steps.length == 0 ? null : List.of(steps), List.of("locked"),
			List.of(new SmSettings.ItemNumber("rows", "line", "needs", List.of("needsLines")))));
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
