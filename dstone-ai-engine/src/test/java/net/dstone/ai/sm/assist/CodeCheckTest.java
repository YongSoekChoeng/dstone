package net.dstone.ai.sm.assist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;

import net.dstone.ai.sm.common.SmSettings;
import net.dstone.ai.support.ScriptedChatModel;
import net.dstone.ai.support.WorkflowStepper;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * 개발 결과의 [점검 요청]이 마지막 검토 뒤에 고친 것을 모두 모아 코드 검토 Agent에게 보이는지,
 * 찾은 것을 빠뜨리지 않고 개발자의 말로 옮기는지 확인합니다.
 * </pre>
 */
class CodeCheckTest extends WorkflowTestBase {

	private static final String NOW = "20270102-0900";

	@TempDir
	Path workDir;
	@Autowired
	private CodeCheck codeCheck;
	@Autowired
	private SmSettings settings;

	@Test
	void showsEveryFileFixedSinceTheLastReviewAndLeavesTheRunAlone() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		Path source = this.workDir.resolve("source");
		this.write(source.resolve("web/a.js"), "var a = 1;\n");
		this.write(source.resolve("web/b.js"), "var b = 1;\n");
		Path folder = this.workDir.resolve(NOW);
		this.write(folder.resolve("dev-resources/web/a.js"), "var a = 2;\n");
		this.write(folder.resolve("dev-resources/web/b.js"), "var b = 2;\n");
		this.write(folder.resolve("03-1.design.json"), "{\"changes\": [{\"id\": \"C1\", \"file\": \"web/a.js\", \"behaviors\": [\"B-01\"]}, {\"id\": \"C2\", \"file\": \"web/b.js\", \"behaviors\": [\"B-02\"]}]}");
		this.write(folder.resolve("03-2.taskitems.json"), "{\"items\": [{\"id\": \"T-01\", \"behaviors\": [\"B-01\"], \"doneWhen\": \"DONE_ONE\", \"status\": \"완료\"},"
			+ "{\"id\": \"T-02\", \"behaviors\": [\"B-02\"], \"doneWhen\": \"DONE_TWO\"}]}");
		List<String> steps = this.settings.codeCheckSteps("develop");
		WorkflowStepper flow = this.stepper("sm-workflow", this.workDir.toString().replace("\\", "/"));
		flow.put("now", NOW).put("projectId", "noSuchProject").put("projectRevision", Map.of("sourceRoot", source.toString().replace("\\", "/")));
		assertThat(this.codeCheck.ready(flow.execution(), steps)).isFalse();

		// 앞 회차에 a를, 이번 회차에 b를 고쳤다
		Map<String, Object> marked = Map.of("route", "marked", "changed", List.of("web/a.js", "web/b.js"), "howToCheck", List.of(Map.of("id", "T-02-1", "item", "T-02", "text", "LINE")));
		flow.put("devBatch", Map.of("items", List.of(Map.of("id", "T-02", "doneWhen", "DONE_TWO")), "ids", List.of("T-02"), "files", List.of("web/b.js")))
			.put("devChanges", Map.of("changed", List.of("web/b.js"))).put("changeReview", marked);
		assertThat(this.codeCheck.ready(flow.execution(), steps)).isTrue();
		assertThat(this.codeCheck.ready(flow.execution(), List.of("step277", "noSuchStep"))).isFalse();
		this.chatModel.answer("{\"guards\": [], \"shifts\": [], \"report\": [\"맞지 않음 / 첫째 / web/a.js:1 / 값이 다르다\"], \"howToCheck\": [], \"notFixed\": 1}");
		CodeCheck.Found found = this.codeCheck.run(flow.execution(), steps);
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("DONE_ONE", "DONE_TWO", "+var a = 2;", "+var b = 2;");
		assertThat(found.items).containsExactly(Map.of("title", "첫째 → 값이 다르다", "fix", "첫째 → 값이 다르다 (web/a.js:1)", "why", "web/a.js:1"));
		assertThat(flow.state("changeReview")).isEqualTo(marked);
		assertThat(flow.state("itemDiff")).isNull();
	}

	@Test
	void keepsWhatIsBrokenOrChangedUnasked() {
		CodeCheck.Found found = CodeCheck.foundOf(Map.of(
			"report", List.of("맞음 / 가 / x:1 / 됨", "알 수 없음 / 나 / x:2 / 데이터에 달림", "맞지 않음 / 다 / x:3 / 끊김 / 뒤", "맞지 않음"),
			"shifts", List.of(Map.of("today", "지금", "later", "뒤", "said", "", "ask", "이래도 되나요?"), Map.of("today", "지금", "later", "뒤", "said", "B-01", "ask", ""))),
			List.of(Map.of("id", "나", "purpose", "글을 고친다")));
		assertThat(found.looked).isEqualTo(4);
		assertThat(found.unknown).containsExactly("글을 고친다 → 데이터에 달림");
		assertThat(found.items).extracting("title").containsExactly("다 → 끊김 / 뒤", "맞지 않음", "이래도 되나요?");
		assertThat(found.items.get(2)).containsEntry("fix", "전처럼 되게 고쳐 주세요: 지금");
		assertThat(SmAssistService.codeReply(found, true)).contains("**3가지**", "- 글을 고친다", "실행해 본 것은 아닙니다");
		assertThat(SmAssistService.codeReply(found, false)).startsWith("점검하는 동안 결정을 보내셔서");
		// 본 것이 없는 답을 "문제없다"로 보이지 않는다
		try {
			CodeCheck.foundOf(Map.of("report", List.of()), null);
			fail("빈 답을 받아들였습니다.");
		} catch (IllegalStateException e) {
			assertThat(e).hasMessageContaining("코드 검토");
		}
	}

	private void write(Path file, String text) throws IOException {
		Files.createDirectories(file.getParent());
		Files.writeString(file, text, StandardCharsets.UTF_8);
	}
}
