package net.dstone.ai.workflow.sm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.dstone.ai.support.ScriptedChatModel;
import net.dstone.ai.support.WorkflowStepper;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * sm-workflow가 사람에게 보내기 전에 기계로 잡을 수 있는 것을 먼저 잡는지 봅니다(LLM 없음, 2.8.0).
 * - 설계 문서의 형식 오류(닫히지 않은 코드 블록 등)는 문서 수정 Agent가 한 번 고친 뒤 설계 승인으로 간다(step50의 fix, 3.11.0).
 * - 개발 Agent가 손대지 못한 보류를 남기면 한 번 더 부른다(사람이 할 보류만 남으면 부르지 않는다).
 * - 개발 결과의 형식 오류(XML 등)는 개발 Agent가 한 번 고친 뒤 컴파일부터 다시 본다(step53의 fix, 3.11.0).
 * - 한도를 다 쓰면 멈추지 않고 다음으로 간다.
 * - 본뜰 기능의 코드는 '참고 기능' 절과 프로젝트ID가 있을 때만 모으고, 모으지 못해도 설계로 간다.
 * </pre>
 */
public class SmStaticCheckTest extends WorkflowTestBase {

	private static final String WORKFLOW_ID = "sm-workflow";

	private static final String NOW = "20261125-1200";

	/** 모양이 맞는 태스크아이템 원본 */
	private static final String TASKS = "{\"items\": [{\"id\": \"TASK-ITEM-01\", \"behaviors\": [\"B-01\"], \"purpose\": \"목록 조회\","
		+ " \"files\": [\"a/List.java\"], \"change\": \"조회 추가\", \"dependsOn\": [], \"doneWhen\": \"목록이 보인다\", \"status\": \"대기\"}]}";

	@TempDir
	Path workDir;

	@Test
	void 설계_문서의_형식_오류는_한_번_고치고_사람에게_간다() throws IOException {
		this.write("03-3.ddl(데이터베이스).md", "# DDL\n\n```sql\nCREATE TABLE t (id INT);\n");
		this.write("03-1.design.json", SmDesignSample.of("설계"));
		this.write("03-2.taskitems.json", TASKS);
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		WorkflowStepper flow = this.atStep("step50");
		// 앞 step이 저장했을 값(뒤의 테스트 시나리오 쓰기 step149의 입력)
		flow.put("projectId", "myApp").put("projectRevision", java.util.Map.of("sourceRoot", "/app/myApp"));
		// 걸리면 step50 안의 fix(문서 수정 Agent)가 고친다. 문서를 고치지 않는 답(계약 위반)만 넣어 고치기가 실패하게 하고,
		// 실패해도 설계 승인으로 가는지 본다
		this.answerWithoutFix();
		flow.step("step50");
		// 설계 문서 검사 다음은 초기 데이터의 필수 칸 확인(step237), 태스크아이템 원본 검사와 그리기(step196, 197), 테스트 시나리오 쓰기(step148~151)를 지나 설계 승인이다
		assertThat(flow.currentStepId()).isEqualTo("step237");
		assertThat(String.valueOf(flow.stateMap("docCheck").get("message"))).contains("03-3.ddl(데이터베이스).md:3").contains("닫히지 않음");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("03-3.ddl(데이터베이스).md:3");
		assertThat((String) flow.state("designFixError")).isNotBlank();

		// 같은 결정 안에서 다시 걸리면 한도(fix.max 1번)를 다 써서 고치지 않고 설계 승인으로 간다
		int asked = this.chatModel.prompts().size();
		flow.jumpTo("step50");
		flow.step("step50");
		assertThat(flow.currentStepId()).isEqualTo("step237");
		assertThat(this.chatModel.prompts()).hasSize(asked);
		// 이 프로젝트에는 볼 DB가 없어 필수 칸 확인은 건너뛴다(none)
		flow.step("step237");
		assertThat(this.chatModel.prompts()).hasSize(asked);
		flow.step("step196");
		flow.step("step206");
		flow.step("step197");

		// 테스트 시나리오를 쓰고 나면 설계 승인이다. 고치기에 넣고 남은 답이 섞이지 않게 비우고 시나리오 답을 넣는다
		this.chatModel.reset();
		this.write("01.customer_requirement.json", "{\"behaviors\": [{\"id\": \"B-01\", \"when\": \"목록을 연다\"}]}");
		this.chatModel.answer("{\"rows\": [{\"id\": \"S01\", \"behavior\": \"B-01\", \"kind\": \"확인\", \"screen\": \"목록\","
			+ " \"task\": \"메뉴로 들어간다\", \"expect\": \"목록이 보인다\", \"needs\": \"없음\", \"basis\": \"추측\", \"dbCheck\": \"없음\"}]}");
		for (String stepId : java.util.List.of("step148", "step232", "step149", "step233", "step248", "step150", "step236", "step234", "step264", "step235", "step151", "step207", "step159",
			"step208")) {
			assertThat(flow.currentStepId()).as("시나리오 쓰기 오류: " + flow.state("scenarioError")).isEqualTo(stepId);
			flow.step(stepId);
		}
		assertThat(flow.currentStepId()).isEqualTo("step13");
	}

	@Test
	void 형식이_맞는_설계_문서는_테스트_시나리오_쓰기로_간다() throws IOException {
		this.write("03-1.design.json", SmDesignSample.of("설계"));
		this.write("03-3.ddl(데이터베이스).md", "# DDL\n\n```sql\nCREATE TABLE t (id INT);\n```\n");
		WorkflowStepper flow = this.atStep("step50");
		flow.step("step50");
		assertThat(flow.currentStepId()).isEqualTo("step237");
		flow.step("step237");
		assertThat(flow.currentStepId()).isEqualTo("step196");
	}

	@Test
	void 태스크아이템_문서는_원본에서_행동_이름과_상태_수를_붙여_그린다() throws IOException {
		this.write("03-2.taskitems.json", TASKS);
		this.write("01.customer_requirement.json", "{\"behaviors\": [{\"id\": \"B-01\", \"when\": \"목록을 연다\"}]}");
		WorkflowStepper flow = this.atStep("step196");
		flow.step("step196");
		assertThat(flow.stateMap("taskCheck")).containsEntry("route", "ok");
		assertThat(flow.currentStepId()).isEqualTo("step206");
		flow.jumpTo("step197");
		flow.step("step197");
		assertThat(flow.currentStepId()).isEqualTo("step148");
		assertThat(this.chatModel.prompts()).isEmpty();
		assertThat(Files.readString(this.workDir.resolve(NOW).resolve("03-2.taskitems.md"), StandardCharsets.UTF_8))
			.contains("항목 1개: 대기 1, 진행 0, 완료 0, 보류 0", "## TASK-ITEM-01 목록 조회", "- 행동: B-01(목록을 연다)", "  - `a/List.java`",
				"- 먼저 할 항목: 없음")
			.doesNotContain("읽지 못");
	}

	@Test
	void 태스크아이템_원본의_모양이_틀리면_한_번_고치고_그대로_그린다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		this.write("03-2.taskitems.json", TASKS.replace("\"status\": \"대기\"", "\"status\": \"모름\""));
		WorkflowStepper flow = this.atStep("step196");
		flow.put("projectId", "myApp");
		this.answerWithoutFix();
		flow.step("step196");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("items/0/status");
		assertThat((String) flow.state("taskFixError")).isNotBlank();
		assertThat(flow.currentStepId()).isEqualTo("step206");
		flow.jumpTo("step197");
		flow.step("step197");
		assertThat(Files.readString(this.workDir.resolve(NOW).resolve("03-2.taskitems.md"), StandardCharsets.UTF_8))
			.contains("- 상태: 모름", "요구 명세를 읽지 못해");
	}

	@Test
	void 개발_뒤의_모든_길에서_태스크아이템_문서를_다시_그린다() throws IOException {
		this.write("03-2.taskitems.json", TASKS.replace("\"status\": \"대기\"", "\"status\": \"완료\", \"note\": \"추가함\""));
		for (String[] route : new String[][] { { "step198", "step211", "step212", "step126" }, { "step199", "step213", "step214", "step131" } }) {
			WorkflowStepper flow = this.atStep(route[0]);
			// 태스크아이템 다음에 설계서와 DDL 문서도 다시 그린다
			for (int i = 0; i < 3; i++) {
				flow.step(route[i]);
				assertThat(flow.currentStepId()).isEqualTo(route[i + 1]);
			}
			assertThat(Files.readString(this.workDir.resolve(NOW).resolve("03-2.taskitems.md"), StandardCharsets.UTF_8)).contains("- 상태: 완료 — 추가함");
		}
	}

	@Test
	void 설계_원본이_상한보다_크면_원본을_줄이고_그_원본에서_다시_그린다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		String history = "[{\"id\": \"H-01\", \"text\": \"KEEP-" + "a".repeat(60000) + "\"},"
			+ " {\"id\": \"H-02\", \"text\": \"DROP-" + "b".repeat(60000) + "\"}]";
		this.write("03-1.design.json", SmDesignSample.of("설계").replace("\"history\": []", "\"history\": " + history));
		this.write("03-2.taskitems.json", TASKS);
		WorkflowStepper flow = this.atStep("step86");
		flow.put("projectId", "myApp").put("projectRevision", Map.of("sourceRoot", "/app/myApp"));
		String source = this.workDir.resolve(NOW).resolve("03-1.design.json").toString().replace("\\", "/");
		this.chatModel.answerToolCalls("removeItem", "{\"filePath\": \"" + source + "\", \"keyValue\": \"H-02\", \"list\": \"history\"}");
		this.chatModel.answer("- 고친 파일: " + source);

		flow.step("step86");
		// 처음 검사에서 크기 초과를 잡아 원본을 고치기 Agent에 넘기고, 고친 뒤 그 자리에서 다시 검사해 통과한다
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("03-1.design.json", "100000");
		assertThat(flow.stateMap("docCheck")).containsEntry("route", "ok");
		assertThat(Files.readString(Path.of(source), StandardCharsets.UTF_8)).contains("KEEP-").doesNotContain("DROP-");
		for (String stepId : java.util.List.of("step198", "step211")) {
			assertThat(flow.currentStepId()).isEqualTo(stepId);
			flow.step(stepId);
		}
		assertThat(Files.readString(this.workDir.resolve(NOW).resolve("03-1.design.md"), StandardCharsets.UTF_8)).contains("KEEP-").doesNotContain("DROP-");
	}

	@Test
	void 손대지_못한_보류가_남으면_한_번_더_개발한다() {
		WorkflowStepper flow = this.atStep("step54");
		flow.put("develop", this.develop(2, 1));
		flow.step("step54");
		assertThat(flow.currentStepId()).isEqualTo("step57");

		// 두 번째도 남으면 한도(step57의 limit 1번)를 다 써서 컴파일 확인으로 간다
		this.countOnce(flow, "step57");
		flow.jumpTo("step57");
		flow.step("step57");
		assertThat(flow.currentStepId()).isEqualTo("step18");
	}

	@Test
	void 사람이_할_보류만_남으면_다시_부르지_않고_컴파일_확인으로_간다() {
		WorkflowStepper flow = this.atStep("step54");
		flow.put("develop", this.develop(1, 0));
		flow.step("step54");
		assertThat(flow.currentStepId()).isEqualTo("step18");
	}

	@Test
	void 답에_unfinished가_없으면_다시_부르지_않는다() {
		WorkflowStepper flow = this.atStep("step54");
		Map<String, Object> develop = this.develop(1, 0);
		develop.remove("unfinished");
		flow.put("develop", develop);
		flow.step("step54");
		assertThat(flow.currentStepId()).isEqualTo("step18");
	}

	@Test
	void 개발_결과의_형식_오류는_개발_Agent가_한_번_고친다() throws IOException {
		this.write("dev-resources/src/main/resources/sqlmap/a-mapper.xml", "<mapper namespace=\"A\">\n<select id=\"x\">SELECT 1 WHERE a < 2</select>\n</mapper>\n");
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		WorkflowStepper flow = this.atStep("step53");
		flow.put("projectId", "myApp").put("projectRevision", Map.of("sourceRoot", this.workDir.toString().replace("\\", "/")))
			.put("docs", Map.of("design", "# 설계", "taskitems", "# 목록"));
		// 걸리면 step53 안의 fix(개발 Agent)가 고친다. 계약에 맞지 않는 답만 넣어 고치기가 실패하면 recheck 없이 설계서 크기 확인으로 간다
		this.answerWithoutFix();
		flow.step("step53");
		assertThat(flow.currentStepId()).isEqualTo("step86");
		assertThat(String.valueOf(flow.stateMap("sourceCheck").get("message"))).contains("a-mapper.xml:2").contains("XML 형식 오류");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("a-mapper.xml:2");
		assertThat((String) flow.state("devFixError")).isNotBlank();

		// 같은 결정 안에서 다시 걸리면 고치지 않고 넘어간다
		int asked = this.chatModel.prompts().size();
		flow.jumpTo("step53");
		flow.step("step53");
		assertThat(flow.currentStepId()).isEqualTo("step86");
		assertThat(this.chatModel.prompts()).hasSize(asked);
	}

	@Test
	void 프로젝트ID가_없으면_본뜰_기능의_코드_없이_설계로_간다() throws IOException {
		this.write("02.impact.md", "# 영향도\n\n## 참고 기능\n- WEB-INF/views/board/list.jsp\n\n## 결정 필요 사항\n없음\n");
		Files.writeString(this.workDir.resolve("00.request.md"), "## 현업요청\n이미지 게시판\n## 소스경로\n/app/myApp\n", StandardCharsets.UTF_8);
		WorkflowStepper flow = this.atStep("step46");
		flow.step("step46");
		assertThat(String.valueOf(flow.state("referenceEntries"))).contains("WEB-INF/views/board/list.jsp");
		assertThat(flow.state("referenceError")).isNull();
		// 요청서의 프로젝트ID는 step02가 필수로 읽으므로, 그 값이 없으면 코드 모으기가 실패하고 설계로 간다
		flow.step("step48");
		assertThat(flow.currentStepId()).isEqualTo("step11");
		assertThat(String.valueOf(flow.state("referenceError"))).contains("projectId");
	}

	/** 고치기 Agent가 아무것도 고치지 않고 글로만 답하게 합니다(계약 위반이라 다시 해 보다가 실패합니다). */
	private void answerWithoutFix() {
		for (int i = 0; i < 10; i++) {
			this.chatModel.answer("고칠 수 있는 곳이 없습니다.");
		}
	}

	/**
	 * Agent step을 LLM 없이 한 번 실행한 것처럼, 그 step의 횟수 한도를 지금 결정 기록 범위에서 1번 센 상태로 둡니다.
	 * 한도 판정은 엔진이 step 실행 전에 하므로 Agent를 부르지 않고도 "두 번째에는 건너뛴다"를 볼 수 있습니다.
	 */
	private void countOnce(WorkflowStepper flow, String stepId) {
		Map<String, Object> context = flow.execution().context();
		Object scope = net.dstone.ai.common.expression.ContextResolver.resolve("${decisions:}", context, null);
		net.dstone.ai.runtime.workflow.execution.WorkFlowContext.setLimitCount(context, stepId,
			net.dstone.ai.tools.data.DataLogic.countUp(null, Integer.valueOf(1), net.dstone.ai.common.schema.JsonSchemaUtil.toText(scope)));
		this.workFlowExecutionStore.update(flow.execution());
	}

	private Map<String, Object> develop(int pending, int unfinished) {
		Map<String, Object> develop = new LinkedHashMap<String, Object>();
		develop.put("completed", Integer.valueOf(3));
		develop.put("pending", Integer.valueOf(pending));
		develop.put("unfinished", Integer.valueOf(unfinished));
		develop.put("pendingReasons", pending == 0 ? new java.util.ArrayList<String>() : java.util.Arrays.asList("TASK-ITEM-05: 파일 아직 생성되지 않음"));
		return develop;
	}

	private Path write(String name, String text) throws IOException {
		Path file = this.workDir.resolve(NOW).resolve(name);
		Files.createDirectories(file.getParent());
		Files.writeString(file, text, StandardCharsets.UTF_8);
		return file;
	}

	private WorkflowStepper atStep(String stepId) {
		WorkflowStepper flow = this.stepper(WORKFLOW_ID, this.workDir.toString().replace("\\", "/"));
		flow.put("now", NOW).put("request", "## 현업요청\n이미지 게시판").put("requirement", "# 요구사항").put("sourceDir", "/app/myApp");
		return flow.jumpTo(stepId);
	}

}
