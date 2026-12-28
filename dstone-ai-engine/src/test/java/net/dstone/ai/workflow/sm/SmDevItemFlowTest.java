package net.dstone.ai.workflow.sm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.dstone.ai.common.consts.WorkFlowExecutionStatus;
import net.dstone.ai.support.ScriptedChatModel;
import net.dstone.ai.support.WorkflowStepper;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * sm-workflow의 개발 아이템 반복을 LLM 없이 처음부터 끝까지 따라가 봅니다.
 * - 아이템을 하나씩 개발하고, 하나마다 개발자 확인에서 멈춘다. '한 번에'를 고르면 남은 것을 모두 담는다.
 * - 개발 Agent는 맡은 아이템과 끝난 아이템의 파일만 쓸 수 있다.
 * - 기계 확인과 코드 따라가 보기에서 나온 것은 한 번만 고치고, 남으면 개발자에게 간다.
 * - 개발 Agent가 끝내지 못해도 실행은 끝나지 않고 개발자에게 간다.
 * - 설계 수정을 거치면 달라진 아이템만 다시 연다.
 * </pre>
 */
public class SmDevItemFlowTest extends WorkflowTestBase {

	private static final String NOW = "20261228-1500";

	private static final String EACH = "승인(개발진행, 아이템별 확인)";
	private static final String ALL = "승인(개발진행, 한 번에)";

	private static final String REVIEW_OK = "{\"report\": [\"맞음 / REVIEW_LINE\"], \"howToCheck\": [\"CHECK_LINE\"], \"notFixed\": 0}";
	private static final String REVIEW_BAD = "{\"report\": [\"맞지 않음 / BAD_LINE\"], \"howToCheck\": [\"CHECK_LINE\"], \"notFixed\": 1}";

	@TempDir
	Path workDir;

	private Path source;

	@BeforeEach
	void setUp() throws IOException {
		this.source = this.workDir.resolve("source");
		this.write(this.source.resolve("web/a.js"), "var a = 1;\n");
		this.write(this.source.resolve("web/b.js"), "var b = 1;\n");
		this.write(this.folder().resolve("03-1.design.json"), this.design("AFTER_ONE"));
		this.write(this.folder().resolve("03-2.taskitems.json"), "{\"items\": ["
			+ "{\"id\": \"T-01\", \"behaviors\": [\"B-01\"], \"purpose\": \"첫째\", \"files\": [\"web/a.js\"], \"changeRefs\": [\"CH-01\"], \"doneWhen\": \"DONE_ONE\", \"status\": \"대기\"},"
			+ "{\"id\": \"T-02\", \"behaviors\": [\"B-02\"], \"purpose\": \"둘째\", \"files\": [\"web/b.js\"], \"changeRefs\": [\"CH-02\"], \"dependsOn\": [\"T-01\"], \"doneWhen\": \"DONE_TWO\", \"status\": \"대기\"}]}");
	}

	@Test
	void 아이템을_하나씩_개발하고_확인하면_다음으로_가고_다_끝나면_전체_점검을_거쳐_개발완료_승인에_선다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		WorkflowStepper flow = this.atStep("step265", EACH);

		// 첫 아이템: 맡지 않은 파일(web/b.js)에 쓰려는 호출은 막힌다
		this.develops("web/b.js", "TOO_EARLY");
		this.develops("web/a.js", "var a = 2;");
		this.chatModel.answer(this.developed("T-01"));
		this.chatModel.answer(REVIEW_OK);
		this.walk(flow, "step265", "step70", "step17", "step66", "step18", "step53", "step266", "step277", "step73", "step74", "step75", "step269");
		assertThat(flow.status()).as(flow.errorMessage()).isEqualTo(WorkFlowExecutionStatus.WAITING_APPROVAL);
		String first = ScriptedChatModel.textOf(this.chatModel.prompts().get(0));
		assertThat(first).contains("DONE_ONE", "AFTER_ONE").doesNotContain("DONE_TWO", "AFTER_TWO");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(1))).contains("쓸 수 있는 곳 밖");
		assertThat(this.dev("web/b.js")).doesNotExist();
		assertThat(this.dev("web/a.js")).hasContent("var a = 2;");
		// 검토 Agent는 개발 Agent의 설명 없이 바뀐 줄을 받는다
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(3))).contains("+var a = 2;", "DONE_ONE").doesNotContain("FIX_EXPLAIN");
		Map<String, List<String>> notes = this.notes(flow);
		assertThat(notes).containsEntry("이번 아이템", List.of("T-01 첫째")).containsEntry("진행", List.of("전체 2개 가운데 0개 끝남, 이번에 1개"))
			.containsEntry("직접 확인할 순서", List.of("CHECK_LINE")).doesNotContainKey("컴파일 오류(고치지 못하고 남음)");

		flow.decide("확인됨, 다음으로", "");
		this.develops("web/b.js", "var b = 2;");
		this.chatModel.answer(this.developed("T-02"));
		this.chatModel.answer(REVIEW_OK);
		this.walk(flow, "step270", "step198", "step265", "step70", "step17", "step66", "step18", "step53", "step266", "step277", "step73", "step74", "step75", "step269");
		assertThat(this.notes(flow)).containsEntry("이번 아이템", List.of("T-02 둘째"));
		assertThat(Files.readString(this.folder().resolve("03-2.taskitems.md"), StandardCharsets.UTF_8)).contains("완료 1");
		assertThat(Files.readString(this.folder().resolve("03-2.taskitems.json"), StandardCharsets.UTF_8)).contains("DEVIATION_NOTE");

		flow.decide("확인됨, 다음으로", "");
		this.walk(flow, "step270", "step198", "step265", "step272", "step126");
		assertThat(flow.currentStepId()).isEqualTo("step127");
		flow.jumpTo("step273");
		this.walk(flow, "step273", "step19");
		assertThat(flow.status()).as(flow.errorMessage()).isEqualTo(WorkFlowExecutionStatus.WAITING_APPROVAL);
		assertThat(flow.stateMap("unlistedFiles")).containsEntry("route", "ok");
		flow.decide("승인(완료)", "");
		assertThat(flow.status()).isEqualTo(WorkFlowExecutionStatus.DONE);
	}

	@Test
	void 한_번에를_고르면_남은_아이템을_모두_담는다() {
		WorkflowStepper flow = this.atStep("step265", ALL);
		flow.step("step265");
		assertThat(flow.stateMap("devBatch")).containsEntry("ids", List.of("T-01", "T-02")).containsEntry("last", Boolean.TRUE);
	}

	@Test
	void 코드_따라가_보기에서_맞지_않으면_한_번만_고치고_남으면_개발자에게_간다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		WorkflowStepper flow = this.afterDevelop("var a = 2;");
		this.chatModel.answer(REVIEW_BAD);
		this.develops("web/a.js", "var a = 3;");
		this.chatModel.answer(this.developed("T-01"));
		this.chatModel.answer(REVIEW_BAD);
		this.walk(flow, "step18", "step53", "step266", "step277", "step73", "step74", "step75");
		assertThat(flow.currentStepId()).as("" + flow.state("devFixError")).isEqualTo("step66");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(1))).contains("BAD_LINE");
		this.walk(flow, "step66", "step18", "step53", "step266", "step277", "step73", "step74", "step75", "step269");
		// 검토 둘과 고치기(Tool 호출과 답) 하나뿐이다
		assertThat(this.chatModel.prompts()).hasSize(4);
		assertThat(this.notes(flow)).containsEntry("코드를 따라가 본 결과(실행해 본 것은 아닙니다)", List.of("맞지 않음 / BAD_LINE"));
	}

	@Test
	void 컴파일이_깨지면_한_번_고치고_다시_컴파일한다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		this.write(this.source.resolve("pom.xml"), "<project xmlns=\"http://maven.apache.org/POM/4.0.0\"><modelVersion>4.0.0</modelVersion>"
			+ "<groupId>demo</groupId><artifactId>demo</artifactId><version>1</version></project>");
		Path keep = this.source.resolve("src/main/java/demo/Keep.java");
		this.write(keep, "package demo; public class Keep { }");
		Files.createDirectories(this.source.resolve("target/classes"));
		javax.tools.ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "8", "-nowarn", "-d", this.source.resolve("target/classes").toString(), keep.toString());
		this.write(this.dev("src/main/java/demo/A.java"), "package demo; public class A { Missing m; }");
		WorkflowStepper flow = this.atStep("step18", EACH);
		flow.put("devBatch", this.batch("src/main/java/demo/A.java"));
		this.develops("src/main/java/demo/A.java", "package demo; public class A { }");
		this.chatModel.answer(this.developed("T-01"));
		flow.step("step18");

		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("Missing");
		// 고친 파일까지 이번에 바뀐 것으로 잡도록 바뀐 파일 확인부터 다시 간다
		this.walk(flow, "step66", "step18");
		assertThat(flow.state("compileError")).as("" + flow.state("devFixError")).isNull();
		assertThat(flow.currentStepId()).isEqualTo("step53");
	}

	@Test
	void 개발_Agent가_끝내지_못하면_실행을_끝내지_않고_개발자에게_사유를_보인다() {
		assumeFalse(this.chatModel.isLlmCall());
		WorkflowStepper flow = this.atStep("step265", EACH);
		flow.put("changeReview", Map.of("report", List.of("OLD_REPORT"), "howToCheck", List.of("OLD_CHECK"), "notFixed", 0));
		for (int i = 0; i < 10; i++) {
			this.chatModel.answer("끝내지 못했습니다.");
		}
		this.walk(flow, "step265", "step70", "step17", "step269");

		assertThat(flow.status()).as(flow.errorMessage()).isEqualTo(WorkFlowExecutionStatus.WAITING_APPROVAL);
		Map<String, List<String>> notes = this.notes(flow);
		assertThat(notes.keySet().iterator().next()).startsWith("개발 Agent가 이번 아이템을 끝내지 못했습니다");
		assertThat(String.valueOf(notes)).doesNotContain("OLD_");
	}

	@Test
	void 안_된_것을_적으면_같은_아이템을_고치고_검토도_그_말을_받는다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		WorkflowStepper flow = this.waitingItem();
		flow.decide("안 된 것 고치기", "SYMPTOM_TEXT");
		this.develops("web/a.js", "var a = 9;");
		this.chatModel.answer(this.developed("T-01"));
		this.chatModel.answer(REVIEW_OK);
		this.walk(flow, "step70", "step17", "step66", "step18", "step53", "step266", "step277", "step73", "step74", "step75", "step269");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("SYMPTOM_TEXT", "DONE_ONE");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(2))).contains("SYMPTOM_TEXT", "+var a = 9;");
	}

	@Test
	void 직접_고쳤으면_개발하지_않고_기계_확인부터_다시_한다() throws IOException {
		WorkflowStepper flow = this.waitingItem();
		flow.decide("직접 고쳤음, 다시 확인", "");
		assertThat(flow.currentStepId()).isEqualTo("step66");
	}

	@Test
	void 뒤_아이템이_앞_아이템의_파일을_고치면_검토가_앞_아이템도_보고_다시_볼_것을_알린다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		WorkflowStepper flow = this.waitingItem();
		flow.decide("확인됨, 다음으로", "");
		this.walk(flow, "step270", "step198", "step265", "step70");
		// 둘째 아이템이 첫째의 파일까지 고친다
		this.develops("web/a.js", "var a = 7;");
		this.develops("web/b.js", "var b = 7;");
		this.chatModel.answer(this.developed("T-02"));
		this.chatModel.answer("{\"report\": [], \"howToCheck\": [\"CHECK_LINE\"], \"recheck\": [\"AGAIN_LINE\"], \"notFixed\": 0}");
		int before = this.chatModel.prompts().size();
		this.walk(flow, "step17", "step66", "step18", "step53", "step266", "step277", "step73", "step74", "step75", "step269");
		assertThat(flow.stateMap("earlierItems")).containsEntry("ids", List.of("T-01")).containsEntry("files", List.of("web/b.js", "web/a.js"));
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(before + 3))).contains("DONE_ONE", "DONE_TWO", "+var a = 7;", "+var b = 7;");
		assertThat(this.notes(flow)).containsEntry("앞에서 확인한 것 가운데 다시 볼 것", List.of("AGAIN_LINE"));
		// 앞 아이템은 끝난 그대로다
		flow.decide("확인됨, 다음으로", "");
		this.walk(flow, "step270", "step198", "step265");
		assertThat(flow.stateMap("devBatch")).containsEntry("route", "none");
	}

	@Test
	void 아이템_하나에_일이_몰리면_나누게_하고_남으면_설계_승인에_이유와_아이템_목록을_보인다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		StringBuilder ids = new StringBuilder();
		for (int i = 1; i <= 9; i++) {
			ids.append(i == 1 ? "" : ", ").append("\"B-0").append(i).append("\"");
		}
		this.write(this.folder().resolve("03-2.taskitems.json"), "{\"items\": [{\"id\": \"T-01\", \"behaviors\": [" + ids + "], \"purpose\": \"몰린 것\","
			+ " \"files\": [\"web/a.js\", \"web/b.js\"], \"changeRefs\": [\"CH-01\", \"CH-02\"], \"doneWhen\": \"DONE_ONE\", \"status\": \"대기\"}]}");
		WorkflowStepper flow = this.atStep("step206", EACH);
		for (int i = 0; i < 10; i++) {
			this.chatModel.answer("고치지 못했습니다.");
		}
		flow.step("step206");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("태스크아이템 하나에 행동이 너무 많음", "T-01: 9개(8개까지)");

		flow.jumpTo("step278");
		flow.step("step278");
		assertThat(String.valueOf(flow.stateMap("taskPlan"))).contains("몰린 것");
		flow.jumpTo("step13");
		flow.step("step13");
		assertThat(String.valueOf(this.notes(flow))).contains("태스크아이템 하나에 행동이 너무 많음 · T-01: 9개(8개까지)").doesNotContain("rule=");
	}

	@Test
	void 설계를_고치면_달라진_아이템만_다시_연다() throws IOException {
		WorkflowStepper flow = this.waitingItem();
		flow.decide("확인됨, 다음으로", "");
		this.walk(flow, "step270", "step198", "step265");
		flow.jumpTo("step269");
		flow.step("step269");
		flow.decide("설계 수정 요청", "DESIGN_REASON");
		flow.step("step271");
		assertThat(String.valueOf(this.notes(flow).get("개발자의 요청"))).contains("DESIGN_REASON");
		flow.decide("설계 수정", "");
		assertThat(flow.currentStepId()).isEqualTo("step25");

		// 설계 원본의 첫 변경이 바뀐 뒤 다시 승인한 것처럼 이어 간다
		this.write(this.folder().resolve("03-1.design.json"), this.design("AFTER_CHANGED"));
		flow.jumpTo("step265");
		flow.step("step265");
		assertThat(flow.stateMap("devBatch")).containsEntry("reopened", List.of("T-01")).containsEntry("ids", List.of("T-01"));
		// 개발한 파일은 지우지 않는다
		assertThat(this.dev("web/a.js")).exists();
	}

	@Test
	void 지금_설계대로_계속하면_설계자의_말이_개발에_간다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		WorkflowStepper flow = this.waitingItem();
		flow.decide("설계 수정 요청", "DESIGN_REASON");
		flow.step("step271");
		flow.decide("지금 설계대로 계속", "ARCHITECT_WORD");
		this.develops("web/a.js", "var a = 5;");
		this.chatModel.answer(this.developed("T-01"));
		this.walk(flow, "step265", "step70", "step17");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("ARCHITECT_WORD");
	}

	@Test
	void 재개발은_끝난_아이템까지_모두_담아_같은_반복을_탄다() throws IOException {
		WorkflowStepper flow = this.waitingItem();
		flow.decide("확인됨, 다음으로", "");
		flow.step("step270");
		flow.jumpTo("step19");
		flow.step("step19");
		flow.decide("재개발", "REDEVELOP_TEXT");
		this.walk(flow, "step65", "step276", "step70");
		assertThat(flow.stateMap("devBatch")).containsEntry("ids", List.of("T-01", "T-02"));
		assertThat(flow.currentStepId()).isEqualTo("step17");
	}

	@Test
	void 태스크아이템에_없는_파일은_개발완료_승인에_보인다() throws IOException {
		this.write(this.dev("web/a.js"), "var a = 2;\n");
		this.write(this.dev("web/stray.js"), "var s = 1;\n");
		WorkflowStepper flow = this.atStep("step126", EACH);
		flow.step("step126");
		flow.jumpTo("step273");
		this.walk(flow, "step273", "step19");
		assertThat(String.valueOf(this.notes(flow))).contains("web/stray.js").doesNotContain("web/a.js");
	}

	/** 적은 차례대로 실행합니다. 차례가 다르면 어느 step에서 갈렸는지 알립니다. */
	private void walk(WorkflowStepper flow, String... stepIds) {
		for (String stepId : stepIds) {
			assertThat(flow.currentStepId()).as("오류: " + flow.errorMessage() + ", 컴파일: " + flow.state("compileError") + ", 검토: " + flow.state("reviewError")
				+ ", 개발: " + flow.state("developError")).isEqualTo(stepId);
			flow.step(stepId);
		}
	}

	/** 첫 아이템을 개발한 직후(컴파일 확인 앞)입니다. */
	private WorkflowStepper afterDevelop(String text) throws IOException {
		WorkflowStepper flow = this.atStep("step265", EACH);
		flow.step("step265");
		this.write(this.dev("web/a.js"), text);
		return flow.jumpTo("step18");
	}

	/** 첫 아이템의 확인을 기다리는 상태입니다. */
	private WorkflowStepper waitingItem() throws IOException {
		WorkflowStepper flow = this.afterDevelop("var a = 2;");
		flow.jumpTo("step269");
		flow.step("step269");
		return flow;
	}

	private void develops(String path, String text) {
		this.chatModel.answerToolCalls("writeFile", "{\"filePath\": \"" + this.dev(path).toString().replace("\\", "/") + "\", \"fileContents\": \"" + text + "\"}");
	}

	private String developed(String item) {
		return "{\"implemented\": [\"" + item + "\"], \"deviations\": [{\"item\": \"" + item + "\", \"text\": \"DEVIATION_NOTE\"}], \"designRequests\": [],"
			+ " \"reportedFixes\": [\"FIX_EXPLAIN\"], \"notApplied\": [], \"unresolved\": []}";
	}

	private Map<String, Object> batch(String file) {
		return Map.of("route", "items", "items", List.of(Map.of("id", "T-01")), "refs", List.of(), "ids", List.of("T-01"), "files", List.of(file), "writable", List.of(file));
	}

	private String design(String afterOne) {
		return "{\"title\": \"t\", \"changes\": [{\"id\": \"CH-01\", \"file\": \"web/a.js\", \"kind\": \"변경\", \"before\": \"var a = 1;\", \"after\": \"" + afterOne + "\", \"behaviors\": [\"B-01\"]},"
			+ " {\"id\": \"CH-02\", \"file\": \"web/b.js\", \"kind\": \"변경\", \"before\": \"var b = 1;\", \"after\": \"AFTER_TWO\", \"behaviors\": [\"B-02\"]}]}";
	}

	private Map<String, List<String>> notes(WorkflowStepper flow) {
		return this.pendingApproval(flow.execution()).notes();
	}

	private Path folder() {
		return this.workDir.resolve(NOW);
	}

	private Path dev(String path) {
		return this.folder().resolve("dev-resources").resolve(path);
	}

	private void write(Path file, String text) throws IOException {
		Files.createDirectories(file.getParent());
		Files.writeString(file, text, StandardCharsets.UTF_8);
	}

	private WorkflowStepper atStep(String stepId, String decision) {
		WorkflowStepper flow = this.stepper("sm-workflow", this.workDir.toString().replace("\\", "/"));
		flow.put("now", NOW).put("request", "## 현업요청").put("projectId", "noSuchProject")
			.put("projectRevision", Map.of("sourceRoot", this.source.toString().replace("\\", "/"), "revision", "r1"))
			.put("spec", Map.of("behaviors", List.of(Map.of("id", "B-01", "when", "첫째 조작"), Map.of("id", "B-02", "when", "둘째 조작"))))
			.put("designApproval", Map.of("decision", decision));
		return flow.jumpTo(stepId);
	}

}
