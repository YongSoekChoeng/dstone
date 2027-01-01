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
 * sm-workflow의 개발과 확인을 LLM 없이 처음부터 끝까지 따라가 봅니다.
 * - '한 번에'를 고르면 모두 개발한 뒤 확인하고 완료에 선다. '아이템별 확인'을 고르면 하나마다 개발자 확인에서 멈춘다.
 * - 안 된 것을 적으면 고치고, 직접 고쳤으면 개발 없이 확인만 다시 한다. 이때는 AI 검토 없이 지난 확인 목록에 다시 볼 줄을 표시한다.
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

	private static final String CHECK = "{\"id\": \"T-01-1\", \"item\": \"T-01\", \"text\": \"CHECK_LINE\", \"tricky\": true, \"again\": true}";
	private static final String REVIEW_OK = "{\"guards\": [], \"shifts\": [], \"report\": [\"맞음 / REVIEW_LINE\"], \"howToCheck\": [" + CHECK + "], \"notFixed\": 0}";
	private static final String REVIEW_BAD = "{\"guards\": [], \"shifts\": [], \"report\": [\"맞지 않음 / BAD_LINE\"], \"howToCheck\": [" + CHECK + "], \"notFixed\": 1}";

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
			+ "{\"id\": \"T-01\", \"behaviors\": [\"B-01\"], \"purpose\": \"첫째\", \"dependsOn\": [], \"doneWhen\": \"DONE_ONE\"},"
			+ "{\"id\": \"T-02\", \"behaviors\": [\"B-02\"], \"purpose\": \"둘째\", \"dependsOn\": [\"T-01\"], \"doneWhen\": \"DONE_TWO\"}]}");
	}

	@Test
	void 아이템을_하나씩_개발하고_확인하면_다음으로_가고_다_끝나면_확인하고_완료에_선다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		WorkflowStepper flow = this.atStep("step265", EACH);

		// 첫 아이템: 맡지 않은 파일(web/b.js)에 쓰려는 호출은 막힌다
		this.develops("web/b.js", "TOO_EARLY");
		this.develops("web/a.js", "var a = 2;");
		this.chatModel.answer(this.developed("T-01"));
		this.chatModel.answer(REVIEW_OK);
		this.walk(flow, "step265", "step70", "step284", "step17", "step66", "step285", "step18", "step53", "step266", "step322", "step323", "step277", "step73", "step74", "step75", "step128", "step281", "step269");
		assertThat(flow.status()).as(flow.errorMessage()).isEqualTo(WorkFlowExecutionStatus.WAITING_APPROVAL);
		String first = ScriptedChatModel.textOf(this.chatModel.prompts().get(0));
		assertThat(first).contains("DONE_ONE", "AFTER_ONE", "DDL_FOR_ALL").doesNotContain("AFTER_TWO");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(1))).contains("쓸 수 있는 곳 밖");
		assertThat(this.dev("web/b.js")).doesNotExist();
		assertThat(this.dev("web/a.js")).hasContent("var a = 2;");
		// 검토 Agent는 개발 Agent의 설명 없이 바뀐 줄을 받는다
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(3))).contains("+var a = 2;", "DONE_ONE").doesNotContain("FIX_EXPLAIN");
		Map<String, List<String>> notes = this.notes(flow);
		assertThat(notes).containsEntry("이번 아이템", List.of("T-01 첫째")).containsEntry("진행", List.of("전체 2개 가운데 0개 끝남, 이번에 1개"))
			.doesNotContainKey("컴파일 오류(고치지 못하고 남음)");

		flow.decide("확인됨, 다음으로", "");
		this.develops("web/b.js", "var b = 2;");
		this.chatModel.answer(this.developed("T-02"));
		this.chatModel.answer(REVIEW_OK);
		this.walk(flow, "step270", "step265", "step70", "step284", "step17", "step66", "step285", "step18", "step53", "step266", "step322", "step323", "step277", "step73", "step74", "step75", "step128", "step281", "step269");
		assertThat(this.notes(flow)).containsEntry("이번 아이템", List.of("T-02 둘째"));
		assertThat(Files.readString(this.folder().resolve("03-2.taskitems.json"), StandardCharsets.UTF_8)).contains("DEVIATION_NOTE");

		flow.decide("확인됨, 다음으로", "");
		this.walk(flow, "step270", "step265", "step19");
		assertThat(flow.status()).as(flow.errorMessage()).isEqualTo(WorkFlowExecutionStatus.WAITING_APPROVAL);
		flow.decide("승인(완료)", "");
		assertThat(flow.status()).isEqualTo(WorkFlowExecutionStatus.DONE);
	}

	@Test
	void 한_번에를_고르면_모두_개발한_뒤_확인하고_완료에_서고_안_된_것만_고쳐_다시_본다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		WorkflowStepper flow = this.atStep("step265", ALL);
		this.develops("web/a.js", "var a = 2;");
		this.develops("web/b.js", "var b = 2;");
		// 요청이 말하지 않은 변화는 고치지 않고 사람에게 보인다
		this.chatModel.answer(this.developed("T-01"), REVIEW_OK.replace(CHECK, CHECK + ", " + CHECK.replace("T-01", "T-02")).replace("\"shifts\": []", "\"shifts\": [" + this.shift("", "CHANGED_LINE") + ", " + this.shift("B-01", "") + "]"));
		this.walk(flow, "step265", "step70", "step284", "step17", "step66", "step285", "step18", "step53", "step266", "step322", "step323", "step277", "step73", "step74", "step75", "step128", "step281", "step19");
		assertThat(flow.status()).as(flow.errorMessage()).isEqualTo(WorkFlowExecutionStatus.WAITING_APPROVAL);
		assertThat(flow.stateMap("devBatch")).containsEntry("ids", List.of("T-01", "T-02")).containsEntry("all", Boolean.TRUE).containsEntry("later", List.of());
		assertThat(this.notes(flow)).containsEntry("함께 달라진 동작", List.of("CHANGED_LINE"));
		assertThat((List<?>) flow.stateMap("devChanges").get("changed")).as("첫 개발에서도 바뀐 파일이 보인다").isNotEmpty();

		flow.decide("안 된 것 고치기", "[직접 확인해 안 된 것]\n- SYMPTOM_TEXT");
		int before = this.chatModel.prompts().size();
		this.develops("web/a.js", "var a = 3;");
		this.chatModel.answer(this.developed("T-01"));
		this.walk(flow, "step276", "step70", "step284", "step17", "step66", "step285", "step18", "step53", "step266", "step322", "step323", "step281", "step19");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(before))).contains("SYMPTOM_TEXT");
		// 검토를 부르지 않고(쓰기와 답, 둘뿐), 바뀐 파일을 쓰는 아이템의 줄만 다시 볼 것으로 표시한다
		assertThat(this.chatModel.prompts()).hasSize(before + 2);
		assertThat(this.touched(flow)).isEqualTo(Map.of("T-01-1", Boolean.TRUE, "T-02-1", Boolean.FALSE));
		// 지난 검토의 결과가 이번 것처럼 보이지 않는다
		assertThat(String.valueOf(this.notes(flow))).doesNotContain("REVIEW_LINE", "CHANGED_LINE");

		// 확인 화면에서 b.js를 직접 고쳐 올렸다. 앞 회차에 AI가 고친 a.js는 이번에 바뀐 것이 아니다
		this.write(this.dev("web/b.js"), "var b = 3;");
		flow.decide("직접 고쳤음, 다시 확인", "");
		this.walk(flow, "step282", "step66", "step285", "step18", "step53", "step266", "step322", "step323", "step281", "step19");
		assertThat(flow.stateMap("devBatch")).containsEntry("all", Boolean.TRUE);
		assertThat(this.chatModel.prompts()).hasSize(before + 2);
		assertThat(this.touched(flow)).isEqualTo(Map.of("T-01-1", Boolean.FALSE, "T-02-1", Boolean.TRUE));
	}

	@Test
	void 코드_따라가_보기에서_맞지_않으면_한_번만_고치고_남으면_개발자에게_간다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		WorkflowStepper flow = this.afterDevelop("var a = 2;");
		this.chatModel.answer(REVIEW_BAD);
		this.develops("web/a.js", "var a = 3;");
		this.chatModel.answer(this.developed("T-01"));
		this.chatModel.answer(REVIEW_BAD);
		this.walk(flow, "step18", "step53", "step266", "step322", "step323", "step277", "step73", "step74", "step75");
		assertThat(flow.currentStepId()).as("" + flow.state("devFixError")).isEqualTo("step66");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(1))).contains("BAD_LINE");
		this.walk(flow, "step66", "step285", "step18", "step53", "step266", "step322", "step323", "step277", "step73", "step74", "step75", "step128", "step281", "step269");
		// 검토 둘, 고치기(Tool 호출과 답) 하나뿐이다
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
		this.walk(flow, "step66", "step285", "step18");
		assertThat(flow.state("compileError")).as("" + flow.state("devFixError")).isNull();
		assertThat(flow.currentStepId()).isEqualTo("step53");
	}

	@Test
	void 개발_Agent가_끝내지_못하면_실행을_끝내지_않고_개발자에게_사유를_보인다() {
		assumeFalse(this.chatModel.isLlmCall());
		WorkflowStepper flow = this.atStep("step265", EACH);
		flow.put("changeReview", Map.of("report", List.of("OLD_REPORT"), "howToCheck", List.of(), "notFixed", 0));
		for (int i = 0; i < 10; i++) {
			this.chatModel.answer("끝내지 못했습니다.");
		}
		this.walk(flow, "step265", "step70", "step284", "step17", "step281", "step269");

		assertThat(flow.status()).as(flow.errorMessage()).isEqualTo(WorkFlowExecutionStatus.WAITING_APPROVAL);
		Map<String, List<String>> notes = this.notes(flow);
		assertThat(notes.keySet().iterator().next()).startsWith("개발 Agent가 이번 아이템을 끝내지 못했습니다");
		assertThat(String.valueOf(notes)).doesNotContain("OLD_");
	}

	@Test
	void 안_된_것을_적으면_같은_아이템을_고치고_검토_없이_돌아온다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		WorkflowStepper flow = this.waitingItem();
		flow.put("changeReview", Map.of("report", List.of("OLD_REPORT"), "howToCheck", List.of(Map.of("id", "T-01-1", "item", "T-01", "text", "CHECK_LINE")),
			"recheck", List.of("AGAIN_LINE"), "notFixed", 1));
		flow.decide("안 된 것 고치기", "SYMPTOM_TEXT");
		this.develops("web/a.js", "var a = 9;");
		this.chatModel.answer(this.developed("T-01"));
		this.walk(flow, "step70", "step284", "step17", "step66", "step285", "step18", "step53", "step266", "step322", "step323", "step281", "step269");
		assertThat(this.chatModel.prompts()).hasSize(2);
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("SYMPTOM_TEXT", "DONE_ONE");
		assertThat(this.notes(flow)).containsEntry("앞에서 확인한 것 가운데 다시 볼 것", List.of("AGAIN_LINE"));
		assertThat(String.valueOf(this.notes(flow))).doesNotContain("OLD_REPORT");
	}

	@Test
	void 검토한_적이_없으면_안_된_것을_고친_뒤에도_검토한다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		WorkflowStepper flow = this.waitingItem();
		flow.decide("안 된 것 고치기", "SYMPTOM_TEXT");
		this.develops("web/a.js", "var a = 9;");
		this.chatModel.answer(this.developed("T-01"));
		this.chatModel.answer(REVIEW_OK);
		this.walk(flow, "step70", "step284", "step17", "step66", "step285", "step18", "step53", "step266", "step322", "step323", "step277", "step73", "step74", "step75", "step128", "step281", "step269");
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
		this.walk(flow, "step270", "step265", "step70", "step284");
		// 둘째 아이템이 첫째의 파일까지 고친다
		this.develops("web/a.js", "var a = 7;");
		this.develops("web/b.js", "var b = 7;");
		this.chatModel.answer(this.developed("T-02"));
		this.chatModel.answer("{\"guards\": [], \"shifts\": [], \"report\": [], \"howToCheck\": [], \"recheck\": [\"AGAIN_LINE\"], \"notFixed\": 0}");
		int before = this.chatModel.prompts().size();
		this.walk(flow, "step17", "step66", "step285", "step18", "step53", "step266", "step322", "step323", "step277", "step73", "step74", "step75", "step128", "step281", "step269");
		assertThat(flow.stateMap("earlierItems")).containsEntry("ids", List.of("T-01")).containsEntry("files", List.of("web/b.js", "web/a.js"));
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(before + 3))).contains("DONE_ONE", "DONE_TWO", "+var a = 7;", "+var b = 7;");
		assertThat(this.notes(flow)).containsEntry("앞에서 확인한 것 가운데 다시 볼 것", List.of("AGAIN_LINE"));
		// 앞 아이템은 끝난 그대로다
		flow.decide("확인됨, 다음으로", "");
		this.walk(flow, "step270", "step265");
		assertThat(flow.stateMap("devBatch")).containsEntry("route", "none");
	}

	@Test
	void 설계와_확인할_순서에_빠진_행동과_나뉜_파일은_고치게_하고_남으면_설계_승인에_보인다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		this.write(this.folder().resolve("03-1.design.json"), this.design("AFTER_ONE").replace("web/b.js", "web/a.js").replace("\"B-02\"", "\"B-01\""));
		this.write(this.folder().resolve("03-2.taskitems.json"), "{\"items\": [{\"id\": \"T-01\", \"behaviors\": [\"B-01\"], \"purpose\": \"첫째\", \"doneWhen\": \"DONE_ONE\"}]}");
		WorkflowStepper flow = this.atStep("step206", EACH);
		for (int i = 0; i < 10; i++) {
			this.chatModel.answer("고치지 못했습니다.");
		}
		flow.step("step206");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("어느 설계 변경에도 없는 행동", "확인할 순서에 없는 행동", "한 파일의 변경이 여러 항목으로 나뉘어 있음", "B-02");

		this.walk(flow, "step207");
		flow.jumpTo("step278");
		flow.step("step278");
		assertThat(String.valueOf(flow.stateMap("taskPlan"))).contains("첫째");
		flow.jumpTo("step13");
		flow.step("step13");
		assertThat(String.valueOf(this.notes(flow))).contains("어느 설계 변경에도 없는 행동").doesNotContain("rule=");
	}

	@Test
	void 지금도_이미_되는_행동은_설계의_할_일에_없어도_된다() throws IOException {
		this.write(this.folder().resolve("03-1.design.json"), this.design("AFTER_ONE").replace("\"B-02\"", "\"B-01\"")
			.replace("\"title\": \"t\", \"changes\"", "\"alreadyDone\": [{\"id\": \"B-02\", \"evidence\": \"web/b.js:1\"}], \"changes\""));
		WorkflowStepper flow = this.atStep("step206", EACH);
		flow.step("step206");
		assertThat(flow.stateMap("designLinkCheck")).containsEntry("route", "ok");
	}

	@Test
	void 설계를_고치면_달라진_아이템만_다시_연다() throws IOException {
		WorkflowStepper flow = this.waitingItem();
		flow.decide("확인됨, 다음으로", "");
		this.walk(flow, "step270", "step265");
		flow.jumpTo("step269");
		flow.step("step269");
		flow.decide("설계 수정 요청", "DESIGN_REASON");
		this.walk(flow, "step286", "step271");
		assertThat(String.valueOf(this.notes(flow).get("개발자의 요청"))).contains("DESIGN_REASON");
		flow.decide("설계 수정", "");
		assertThat(flow.currentStepId()).isEqualTo("step283");

		// 설계 원본의 첫 변경이 바뀐 뒤 다시 승인한 것처럼 이어 간다
		this.write(this.folder().resolve("03-1.design.json"), this.design("AFTER_CHANGED"));
		flow.jumpTo("step265");
		flow.step("step265");
		assertThat(flow.stateMap("devBatch")).containsEntry("reopened", List.of("T-01")).containsEntry("ids", List.of("T-01"));
		// 개발한 파일은 지우지 않는다
		assertThat(this.dev("web/a.js")).exists();
	}

	@Test
	void 개발한_뒤_설계를_고칠_때_개발자의_말과_개발이_적은_요청이_함께_간다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		WorkflowStepper flow = this.waitingItem();
		// 개발의 답에서 designRequests는 목록이다. 비어 있어도, 들어 있어도 설계 수정이 받아야 한다
		for (List<String> requests : List.of(List.<String>of(), List.of("DESIGN_REQUEST_TEXT"))) {
			this.chatModel.reset();
			flow.put("develop", Map.of("designRequests", requests));
			flow.jumpTo("step269");
			flow.step("step269");
			flow.decide("설계 수정 요청", "DESIGN_REASON");
			this.walk(flow, "step286", "step271");
			flow.decide("설계 수정", "");
			String design = this.folder().resolve("03-1.design.json").toString().replace("\\", "/");
			this.chatModel.answerToolCalls("editFileTexts", "{\"filePath\": \"" + design + "\", \"edits\": [{\"before\": \"AFTER_ONE\", \"after\": \"AFTER_ONE\"}]}");
			this.chatModel.answer("고쳤습니다.");
			this.walk(flow, "step283", "step25");
			assertThat(flow.errorMessage()).isNull();
			assertThat(flow.currentStepId()).isEqualTo("step318");
			String said = ScriptedChatModel.textOf(this.chatModel.prompts().get(0));
			assertThat(said).contains("DESIGN_REASON");
			for (String request : requests) {
				assertThat(said).contains(request);
			}
		}
	}

	@Test
	void 지금_설계대로_계속하면_설계자의_말이_개발에_간다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		WorkflowStepper flow = this.waitingItem();
		flow.decide("설계 수정 요청", "DESIGN_REASON");
		this.walk(flow, "step286", "step271");
		flow.decide("지금 설계대로 계속", "ARCHITECT_WORD");
		this.develops("web/a.js", "var a = 5;");
		this.chatModel.answer(this.developed("T-01"));
		this.walk(flow, "step265", "step70", "step284", "step17");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("ARCHITECT_WORD");
	}

	@Test
	void 아이템별로_끝낸_뒤_안_된_것을_적으면_끝난_아이템까지_모두_담아_고친다() throws IOException {
		WorkflowStepper flow = this.waitingItem();
		flow.decide("확인됨, 다음으로", "");
		flow.step("step270");
		flow.jumpTo("step19");
		flow.step("step19");
		flow.decide("안 된 것 고치기", "SYMPTOM_TEXT");
		this.walk(flow, "step276", "step70", "step284");
		assertThat(flow.stateMap("devBatch")).containsEntry("ids", List.of("T-01", "T-02"));
		assertThat(flow.currentStepId()).isEqualTo("step17");
	}

	@Test
	void 설계를_고치고_돌아와도_직접_고친_줄과_확인한_것이_개발과_검토에_간다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		WorkflowStepper flow = this.atStep("step265", ALL);
		this.develops("web/a.js", "var a = 2;");
		this.develops("web/b.js", "var b = 2;");
		this.chatModel.answer(this.developed("T-01"), REVIEW_OK);
		this.walk(flow, "step265", "step70", "step284", "step17", "step66", "step285", "step18", "step53", "step266", "step322", "step323", "step277", "step73", "step74", "step75", "step128", "step281", "step19");
		// 개발자가 a.js를 직접 고쳐 올린 것과 같은 기록
		this.write(this.folder().resolve("dev-person/0001/before/web/a.js"), "var a = 2;");
		this.write(this.folder().resolve("dev-person/0001/after/web/a.js"), "var a = 2;\nvar mine = 1;");
		this.write(this.dev("web/a.js"), "var a = 2;\nvar mine = 1;");
		flow.decide("설계 수정 요청", "DESIGN_REASON\n[확인] 직접 해 보니 된 것 - 그대로 둘 것\n- CHECK_LINE");
		this.walk(flow, "step286", "step271");
		flow.decide("설계 수정", "");
		// 고친 설계를 승인하면 이 step이 지난 판정을 비운다. 사람이 확인한 것은 남아야 한다
		flow.jumpTo("step161");
		flow.step("step161");
		flow.jumpTo("step265");
		int before = this.chatModel.prompts().size();
		this.develops("web/a.js", "var a = 5;");
		this.chatModel.answer(this.developed("T-01"), REVIEW_OK);
		this.walk(flow, "step265", "step70", "step284", "step17", "step66", "step285", "step18", "step53", "step266", "step322", "step323", "step277", "step73", "step74", "step75", "step128", "step281", "step19");

		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(before))).contains("+var mine = 1;");
		// 검토는 지난 확인 목록과 사람이 확인한 것, 이번 회차에만 바뀐 줄을 받는다
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(before + 2))).contains("CHECK_LINE", "[확인] 직접 해 보니 된 것", "-var mine = 1;");
		assertThat(String.valueOf(this.notes(flow))).contains("web/a.js: 직접 넣은 줄이 없어짐 - var mine = 1;");
	}

	@Test
	void 규칙마다_무엇을_보고_정하는지_빠지면_고치게_한다() {
		assumeFalse(this.chatModel.isLlmCall());
		WorkflowStepper flow = this.atStep("step206", ALL);
		flow.put("spec", Map.of("behaviors", List.of(Map.of("id", "B-01", "when", "첫째", "kind", "규칙"), Map.of("id", "B-02", "when", "둘째", "kind", "동작"))));
		for (int i = 0; i < 10; i++) {
			this.chatModel.answer("고치지 못했습니다.");
		}
		flow.step("step206");
		assertThat(String.valueOf(flow.stateMap("designLinkCheck").get("problems"))).contains("무엇을 보고 정하는지 적지 않은 규칙 행동", "B-01").doesNotContain("B-02");
	}

	@Test
	void 설계가_바뀌면_앞_승인에서_보인_규칙_근거를_남긴다() throws IOException {
		WorkflowStepper flow = this.atStep("step283", ALL);
		flow.put("designData", Map.of("rules", List.of(Map.of("id", "B-01", "basis", "OLD_BASIS"))));
		flow.put("checkFix", "점검이 고친 것");
		this.walk(flow, "step283");
		assertThat(String.valueOf(flow.state("rulesBefore"))).contains("OLD_BASIS");
		assertThat(flow.state("checkFix")).isNull();
	}

	/** 확인할 줄의 ID마다, 이번에 바뀐 파일을 쓰는지 */
	private Map<String, Object> touched(WorkflowStepper flow) {
		Map<String, Object> touched = new java.util.LinkedHashMap<String, Object>();
		for (Object line : (List<?>) flow.stateMap("changeReview").get("howToCheck")) {
			touched.put(String.valueOf(((Map<?, ?>) line).get("id")), ((Map<?, ?>) line).get("touched"));
		}
		return touched;
	}

	private String shift(String said, String ask) {
		return "{\"today\": \"b\", \"later\": \"a\", \"said\": \"" + said + "\", \"ask\": \"" + ask + "\"}";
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
		return "{\"title\": \"t\", \"changes\": [{\"id\": \"CH-01\", \"file\": \"web/a.js\", \"kind\": \"수정\", \"what\": \"" + afterOne + "\", \"behaviors\": [\"B-01\"]},"
			+ " {\"id\": \"CH-02\", \"file\": \"web/b.js\", \"kind\": \"수정\", \"what\": \"AFTER_TWO\", \"behaviors\": [\"B-02\"]}],"
			+ " \"ddl\": [{\"id\": \"DDL-01\", \"title\": \"t\", \"sql\": \"DDL_FOR_ALL\"}]}";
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
