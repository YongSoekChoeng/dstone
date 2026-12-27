package net.dstone.ai.runtime.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import net.dstone.ai.common.definition.agent.AgentDefinition;
import net.dstone.ai.common.exception.AgentContractException;

/**
 * <pre>
 * 써도 되는 곳(execution.writeScope) 밖에 쓰는 Tool 호출을 막는지 확인합니다(WriteScope, WriteScopeGuardCallback, 서버 없음).
 * 2026-12-28: 고치는 Agent가 맡은 파일이 아닌 공통 코드를 고치며 97라운드를 돌았습니다.
 * </pre>
 */
class WriteScopeGuardTest {

	private static final String BASE = "/w/req/run";

	/** 설계 파일 하나, 개발 폴더 아래 맡은 두 파일, 컴파일 폴더 전체를 허용하는 범위 */
	private WriteScope scope() {
		Map<String, Object> input = new LinkedHashMap<String, Object>();
		input.put("base_dir", BASE);
		// 목록 안의 목록(항목마다 파일 목록)도 펼쳐서 본다
		input.put("files", List.of(List.of("src/a/Service.java"), List.of("web/src/board.js", "src/a/Mapper.xml")));
		return WriteScope.of(List.of(
			new AgentDefinition.WriteScopeEntry("${input.base_dir}/design.json", null),
			new AgentDefinition.WriteScopeEntry("${input.base_dir}/dev/", "${input.files}"),
			new AgentDefinition.WriteScopeEntry("${input.base_dir}/compile/", null)), input);
	}

	@Test
	void 맡은_파일과_허용한_폴더_아래는_쓸_수_있다() {
		WriteScope scope = this.scope();

		assertThat(scope.allows(BASE + "/design.json")).isTrue();
		assertThat(scope.allows(BASE + "/dev/src/a/Service.java")).isTrue();
		assertThat(scope.allows(BASE + "\\dev\\web\\src\\board.js")).isTrue();
		assertThat(scope.allows(BASE + "/compile/classes/x/A.class")).isTrue();
		// 폴더를 경계로 받는 인자(이 폴더 아래만 지운다)
		assertThat(scope.allows(BASE + "/dev")).isTrue();
	}

	@Test
	void 맡지_않은_파일과_범위_밖은_쓸_수_없다() {
		WriteScope scope = this.scope();

		assertThat(scope.allows(BASE + "/dev/src/common/LoginInterceptor.java")).isFalse();
		assertThat(scope.allows(BASE + "/dev/src/a/../common/Web.java")).isFalse();
		assertThat(scope.allows(BASE + "/other.json")).isFalse();
		assertThat(scope.allows("/w/source/src/a/Service.java")).isFalse();
	}

	@Test
	void 목록이_비면_그_폴더_아래는_아무것도_쓸_수_없다() {
		Map<String, Object> input = new LinkedHashMap<String, Object>();
		input.put("base_dir", BASE);
		WriteScope scope = WriteScope.of(List.of(new AgentDefinition.WriteScopeEntry("${input.base_dir}/dev/", "${input.files:}")), input);

		assertThat(scope.allows(BASE + "/dev/src/a/Service.java")).isFalse();
	}

	@Test
	void 적지_않으면_막지_않는다() {
		assertThat(WriteScope.of(List.of(), Map.of())).isNull();
	}

	@Test
	void 범위_밖_쓰기는_실행하지_않고_안내한다() {
		FakeTool write = new FakeTool("writeFile");
		ToolCallback guarded = new WriteScopeGuardCallback(write, this.scope(), new String[] { "filePath" }, new AtomicInteger(), "test-agent");

		String inside = guarded.call("{\"filePath\": \"" + BASE + "/dev/src/a/Service.java\", \"fileContents\": \"x\"}");
		String outside = guarded.call("{\"filePath\": \"" + BASE + "/dev/src/common/Login.java\", \"fileContents\": \"x\"}");

		assertThat(write.calls).isEqualTo(1);
		assertThat(inside).isEqualTo("ok");
		assertThat(outside).startsWith("실패: ").contains("Login.java").contains("사람에게 넘기십시오");
	}

	@Test
	void 쓰기_인자를_적지_않은_Tool은_FileAccessRule로_가려낸다() {
		FakeTool edit = new FakeTool("editFileTexts");
		ToolCallback guarded = new WriteScopeGuardCallback(edit, this.scope(), new String[0], new AtomicInteger(), "test-agent");

		guarded.call("{\"filePath\": \"" + BASE + "/dev/src/common/Login.java\", \"edits\": []}");
		// 미리 보기(dryRun)는 쓰지 않으므로 막지 않는다
		guarded.call("{\"filePath\": \"" + BASE + "/dev/src/common/Login.java\", \"edits\": [], \"dryRun\": true}");

		assertThat(edit.calls).isEqualTo(1);
	}

	@Test
	void 범위_밖_시도가_한도를_넘으면_호출을_끝낸다() {
		FakeTool write = new FakeTool("writeFile");
		AtomicInteger refusals = new AtomicInteger();
		ToolCallback guarded = new WriteScopeGuardCallback(write, this.scope(), new String[] { "filePath" }, refusals, "test-agent");

		for (int i = 0; i < WriteScopeGuardCallback.MAX_REFUSALS; i++) {
			guarded.call("{\"filePath\": \"" + BASE + "/dev/src/common/F" + i + ".java\"}");
		}

		assertThatThrownBy(new org.assertj.core.api.ThrowableAssert.ThrowingCallable() {
			@Override
			public void call() {
				guarded.call("{\"filePath\": \"" + BASE + "/dev/src/common/Last.java\"}");
			}
		}).isInstanceOf(AgentContractException.class).hasMessageContaining("writeScope");
		assertThat(write.calls).isZero();
	}

	/** 불린 횟수를 세고 ok를 돌려주는 가짜 Tool입니다. */
	private static class FakeTool implements ToolCallback {

		private final ToolDefinition definition;
		int calls;

		FakeTool(String name) {
			this.definition = ToolDefinition.builder().name(name).description(name).inputSchema("{}").build();
		}

		@Override
		public ToolDefinition getToolDefinition() {
			return this.definition;
		}

		@Override
		public String call(String toolInput) {
			this.calls++;
			return "ok";
		}
	}

}
