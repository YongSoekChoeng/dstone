package net.dstone.ai.workflow.sm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.dstone.ai.runtime.workflow.execution.StepHistoryEntry;
import net.dstone.ai.support.ScriptedChatModel;
import net.dstone.ai.support.WorkflowStepper;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * sm-workflow의 [테스트 서버로 확인] 가운데 동작 검증과 판정 정리를 LLM 없이 확인합니다.
 * - 확인할 수 없으면 통과로 치지 않고 이유와 함께 사람에게 간다.
 * - 행동마다 한 번씩 확인하고, 빠진 기준은 BLOCKED로 채운다.
 * - 찾은 문제는 고치지 않고 개발완료 승인 화면에 보인다.
 * </pre>
 */
public class SmVerifyLoopTest extends WorkflowTestBase {

	private static final String WORKFLOW_ID = "sm-workflow";

	@TempDir
	Path workDir;

	@Test
	void 테스트_서버를_띄울_수_없으면_통과로_치지_않고_이유를_남긴다() {
		WorkflowStepper flow = this.atStep("step29");
		flow.put("projectId", "noSuchProject").put("projectRevision", Map.of("route", "ok", "revision", "r1"));
		flow.step("step29");

		// 고치러 가지 않고 개발완료 승인에 사유를 보인다
		assertThat(flow.currentStepId()).isEqualTo("step19");
		assertThat(String.valueOf(flow.state("serverCheck"))).contains("cause=environment");
		assertThat(flow.state("serverError")).isNotNull();
	}

	/**
	 * <pre>
	 * 동작 검증은 행동마다 한 번, 이어 나머지 한 번, 그리고 두 답을 잇는 step으로 도는지 봅니다(4.14.0).
	 * 설계서는 내용이 아니라 파일 경로로 넘기고, 뒤 호출은 앞 호출들의 답(earlier)을 받고, 잇은 목록이 결과 누적(step62)으로 들어갑니다.
	 * </pre>
	 */
	@Test
	void 동작_검증은_행동마다_부르고_나머지를_한_번_불러_답을_잇는다() throws Exception {
		assumeFalse(this.chatModel.isLlmCall());
		Path runDir = Files.createDirectories(this.workDir.resolve("20261122-2300"));
		Files.writeString(runDir.resolve("03-1.design.json"), "# 설계서\nDESIGN_BODY_MARKER", StandardCharsets.UTF_8);
		// 영향도 판정 기록이 없는 경로(영향도 단계를 거치지 않음)도 회귀 대상 없이 행동만 그대로 돈다
		WorkflowStepper flow = this.atStep("step185");
		flow.put("now", "20261122-2300").put("input", this.workDir.toString());
		flow.put("projectId", "myApp").put("projectRevision", Map.of("sourceRoot", "/app/myApp"));
		flow.put("spec", Map.of("behaviors", List.of(Map.of("id", "B-01", "check", "첫째 확인"), Map.of("id", "B-02", "check", "둘째 확인"))));
		this.chatModel.answer(
			"{\"scenarios\":[{\"id\":\"B-01\",\"task\":\"B-01 첫째\",\"result\":\"PASS\",\"steps\":\"눌렀다\",\"evidence\":\"보였다\",\"observed\":\"화면\"}]}",
			"{\"scenarios\":[{\"id\":\"B-02\",\"task\":\"B-02 둘째\",\"result\":\"FAIL\",\"steps\":\"눌렀다\",\"evidence\":\"안 보였다\",\"observed\":\"화면\"}]}",
			"{\"environmentProblem\":\"\",\"scenarios\":[]}");

		flow.step("step185").step("step186");
		assertThat((List<?>) flow.state("regressionTargets")).isEmpty();
		assertThat((List<?>) flow.state("verifyTargets")).hasSize(2);
		flow.step("step239");
		assertThat((List<?>) flow.state("verifyItems")).hasSize(2);
		// 지난 결과가 없으니 엔진이 끝낼 항목이 없어 모두 그대로 넘어간다
		flow.step("step245");
		assertThat((List<?>) ((Map<?, ?>) flow.state("engineRecheck")).get("items")).hasSize(2);
		flow.step("step35");
		assertThat(this.chatModel.prompts()).as("실행 오류: " + flow.errorMessage()).hasSize(2);
		assertThat(flow.currentStepId()).isEqualTo("step174");
		String first = ScriptedChatModel.textOf(this.chatModel.prompts().get(0));
		assertThat(first).contains("03-1.design.json").contains("B-01").doesNotContain("DESIGN_BODY_MARKER").doesNotContain("둘째 확인");
		// 둘째 호출은 앞 호출의 답을 받는다
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(1))).contains("B-02").contains("눌렀다");

		flow.step("step174");
		assertThat(this.chatModel.prompts()).hasSize(3);
		assertThat(flow.currentStepId()).isEqualTo("step175");
		flow.step("step175");
		assertThat(flow.currentStepId()).isEqualTo("step246");
		flow.step("step246");
		assertThat(flow.currentStepId()).isEqualTo("step178");
		List<?> scenarios = (List<?>) flow.state("verifyScenarios");
		assertThat(scenarios).hasSize(2);
		assertThat(((Map<?, ?>) scenarios.get(0)).get("id")).isEqualTo("B-01");
		assertThat(((Map<?, ?>) scenarios.get(1)).get("result")).isEqualTo("FAIL");
		// 테스트 서버가 없으면 재료 기록은 빈 목록이고, 그래도 결과 누적으로 이어진다
		flow.step("step178");
		assertThat(flow.currentStepId()).isEqualTo("step62");
		flow.step("step62");
		assertThat(((List<?>) flow.state("verificationAll"))).hasSize(2);
	}

	/**
	 * <pre>
	 * 행동별 호출은 지난 결과·순서표 판정·지난 회차 재료를 자기 것만 받고, 앞 호출의 답은 뒤 호출이 쓰는 칸만 받는지 봅니다(4.34.0).
	 * </pre>
	 */
	@Test
	void 행동별_호출은_자기_자료만_받는다() throws Exception {
		assumeFalse(this.chatModel.isLlmCall());
		Path runDir = Files.createDirectories(this.workDir.resolve("20261122-2300"));
		Files.writeString(runDir.resolve("03-1.design.json"), "# 설계서\n", StandardCharsets.UTF_8);
		WorkflowStepper flow = this.atStep("step185");
		flow.put("now", "20261122-2300").put("input", this.workDir.toString());
		flow.put("projectId", "myApp").put("projectRevision", Map.of("sourceRoot", "/app/myApp"));
		flow.put("spec", Map.of("behaviors", List.of(Map.of("id", "B-1", "check", "첫째 확인"), Map.of("id", "B-10", "check", "열째 확인"))));
		flow.put("verificationAll", List.of(
			Map.of("id", "B-1", "result", "FAIL", "evidence", "MARK_PREV_ONE"),
			Map.of("id", "B-1-예2", "result", "PASS", "evidence", "MARK_PREV_EXAMPLE"),
			Map.of("id", "발견-B-1-1", "result", "FAIL", "evidence", "MARK_PREV_FOUND"),
			Map.of("id", "B-10", "result", "PASS", "evidence", "MARK_PREV_TEN")));
		flow.put("scenarioRecords", List.of(Map.of("id", "B-10", "result", "PASS", "evidence", "MARK_LINE_TEN")));
		flow.put("testWritesBefore", Map.of("prepared", List.of(
			Map.of("item", "B-1", "kind", "read", "sql", "MARK_PREPARED_ONE"),
			Map.of("item", "B-10", "kind", "read", "sql", "MARK_PREPARED_TEN")), "applied", List.of()));
		this.chatModel.answer(
			"{\"scenarios\":[{\"id\":\"B-1\",\"task\":\"B-1\",\"result\":\"PASS\",\"steps\":\"MARK_STEPS\",\"evidence\":\"MARK_EVIDENCE\",\"observed\":\"화면\"}]}",
			"{\"scenarios\":[]}");

		flow.step("step185").step("step186").step("step239").step("step245").step("step35");

		assertThat(this.chatModel.prompts()).as("실행 오류: " + flow.errorMessage()).hasSize(2);
		String first = ScriptedChatModel.textOf(this.chatModel.prompts().get(0));
		assertThat(first).contains("MARK_PREV_ONE", "MARK_PREV_EXAMPLE", "MARK_PREV_FOUND", "MARK_PREPARED_ONE")
			.doesNotContain("MARK_PREV_TEN", "MARK_LINE_TEN", "MARK_PREPARED_TEN");
		String second = ScriptedChatModel.textOf(this.chatModel.prompts().get(1));
		assertThat(second).contains("MARK_PREV_TEN", "MARK_LINE_TEN", "MARK_PREPARED_TEN", "MARK_STEPS")
			.doesNotContain("MARK_PREV_ONE", "MARK_PREPARED_ONE", "MARK_EVIDENCE");
	}

	/** 영향도 판정 기록(step166의 모양) 하나입니다. */
	private static Map<String, Object> judged(String id, String title, String verdict, String reason) {
		Map<String, Object> record = new java.util.LinkedHashMap<String, Object>();
		record.put("item", Map.of("id", id, "title", title, "confidence", "HIGH", "brief", "### " + id + " " + title + "\n- 닿은 길: T-01"));
		record.put("result", Map.of("id", id, "verdict", verdict, "reason", reason, "evidence", "a.java:1"));
		record.put("success", Boolean.TRUE);
		return record;
	}

	/**
	 * <pre>
	 * 영향도 판정이 '회귀만'으로 낸 후보가 행동 뒤에 이어져 step35가 행동 수 + 회귀 수만큼 돈다(4.18.0).
	 * 회귀 대상의 기준 id는 후보 ID에서 정해지고(회귀-C-01), 나머지 호출은 그 목록을 입력(regression_targets)으로 받는다.
	 * 다른 판정(수정 필요, 무관)은 대상에 들지 않는다.
	 * </pre>
	 */
	@Test
	void 회귀만_후보는_행동처럼_한_건씩_돌고_나머지_호출은_그_목록을_받는다() throws Exception {
		assumeFalse(this.chatModel.isLlmCall());
		Path runDir = Files.createDirectories(this.workDir.resolve("20261122-2300"));
		Files.writeString(runDir.resolve("03-1.design.json"), "# 설계서\n", StandardCharsets.UTF_8);
		WorkflowStepper flow = this.atStep("step185");
		flow.put("now", "20261122-2300").put("input", this.workDir.toString());
		flow.put("projectId", "myApp").put("projectRevision", Map.of("sourceRoot", "/app/myApp"));
		flow.put("spec", Map.of("behaviors", List.of(Map.of("id", "B-01", "check", "첫째 확인"))));
		flow.put("impactJudgeRecords", List.of(
			judged("C-01", "OrderController", "회귀만", "금액을 합쳐 읽을 뿐 값은 그대로다"),
			judged("C-02", "SettleDao", "수정 필요", "합계를 다시 계산해야 한다"),
			judged("C-03", "NightBatch", "회귀만", "값을 옮기기만 한다"),
			judged("C-04", "Report", "무관", "상관없다")));
		this.chatModel.answer(
			"{\"scenarios\":[{\"id\":\"B-01\",\"task\":\"B-01\",\"result\":\"PASS\",\"steps\":\"눌렀다\",\"evidence\":\"보였다\",\"observed\":\"화면\"}]}",
			"{\"scenarios\":[{\"id\":\"회귀-C-01\",\"task\":\"회귀 C-01\",\"result\":\"PASS\",\"steps\":\"눌렀다\",\"evidence\":\"같다\",\"observed\":\"화면\"}]}",
			"{\"scenarios\":[{\"id\":\"회귀-C-03\",\"task\":\"회귀 C-03\",\"result\":\"PASS\",\"steps\":\"눌렀다\",\"evidence\":\"같다\",\"observed\":\"화면\"}]}",
			"{\"environmentProblem\":\"\",\"scenarios\":[]}");

		flow.step("step185");
		List<?> regression = (List<?>) flow.state("regressionTargets");
		assertThat(regression).hasSize(2);
		Map<?, ?> first = (Map<?, ?>) regression.get(0);
		assertThat(first.get("id")).isEqualTo("회귀-C-01");
		assertThat(first.get("kind")).isEqualTo("회귀");
		assertThat(first.get("candidate")).isEqualTo("C-01");
		assertThat(first.get("title")).isEqualTo("OrderController");
		assertThat((String) first.get("check")).contains("값은 그대로다");
		assertThat(((Map<?, ?>) regression.get(1)).get("id")).isEqualTo("회귀-C-03");
		flow.step("step186");
		assertThat((List<?>) flow.state("verifyTargets")).hasSize(3);

		flow.step("step239").step("step245").step("step35");
		assertThat(this.chatModel.prompts()).as("실행 오류: " + flow.errorMessage()).hasSize(3);
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(1))).contains("회귀-C-01").contains("OrderController");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(2))).contains("회귀-C-03");
		flow.step("step174");
		String rest = ScriptedChatModel.textOf(this.chatModel.prompts().get(3));
		assertThat(rest).contains("회귀-C-01").contains("회귀-C-03").doesNotContain("회귀-C-02");
		flow.step("step175");
		assertThat((List<?>) flow.state("verifyScenarios")).hasSize(3);
	}

	/** Agent가 회귀 대상 하나를 빼먹어도 판정 없는 기준 채우기가 BLOCKED로 채우고, 행동과 판정이 있는 회귀 대상은 건드리지 않는다. */
	@Test
	void 판정이_없는_회귀_대상은_BLOCKED로_채운다() {
		WorkflowStepper flow = this.atStep("step185");
		flow.put("spec", Map.of("behaviors", List.of(Map.of("id", "B-01", "check", "첫째 확인"))));
		flow.put("impactJudgeRecords", List.of(
			judged("C-01", "OrderController", "회귀만", "값은 그대로다"),
			judged("C-03", "NightBatch", "회귀만", "값을 옮기기만 한다")));
		flow.put("verificationAll", List.of(Map.of("id", "B-01", "result", "PASS"), Map.of("id", "회귀-C-01", "result", "PASS")));
		flow.step("step185");
		flow.jumpTo("step184");
		flow.put("expectedExamples", List.of());
		flow.step("step184");
		assertThat(flow.currentStepId()).isEqualTo("step187");
		flow.step("step187");

		assertThat(flow.currentStepId()).isEqualTo("step169");
		List<?> all = (List<?>) flow.state("verificationAll");
		assertThat(all).hasSize(3);
		assertThat(all.get(1)).isEqualTo(Map.of("id", "회귀-C-01", "result", "PASS"));
		Map<?, ?> filled = (Map<?, ?>) all.get(2);
		assertThat(filled.get("id")).isEqualTo("회귀-C-03");
		assertThat(filled.get("result")).isEqualTo("BLOCKED");
		assertThat(filled.get("blockedReason")).isNotNull();
		assertThat((String) filled.get("task")).contains("값을 옮기기만 한다");
	}

	/** 영향도 판정 기록이 없으면(영향도 단계를 거치지 않은 경로) 회귀 대상 채우기는 아무것도 더하지 않는다. */
	@Test
	void 영향도_기록이_없으면_회귀_대상_채우기는_그대로_지나간다() {
		WorkflowStepper flow = this.atStep("step185");
		flow.put("spec", Map.of("behaviors", List.of(Map.of("id", "B-01", "check", "첫째 확인"))));
		flow.put("verificationAll", List.of(Map.of("id", "B-01", "result", "PASS")));
		flow.step("step185");
		flow.jumpTo("step187");
		flow.step("step187");
		assertThat(flow.currentStepId()).isEqualTo("step169");
		assertThat((List<?>) flow.state("verificationAll")).hasSize(1);
	}

	/**
	 * <pre>
	 * 지난 기록 파일을 읽어 prepared로 두고, 이번 회차에 만든 재료가 없으면(테스트 서버가 없음) 저장해도 지난 기록이 그대로 남는지 봅니다(4.16.0).
	 * 합치기 규칙 자체는 TestServerWritesToolTest가 봅니다.
	 * </pre>
	 */
	@Test
	void 지난_재료_기록은_읽어_넘기고_이번_재료가_없으면_저장해도_그대로_남는다() throws Exception {
		Path dir = Files.createDirectories(this.workDir.resolve("20261122-2300"));
		Files.writeString(dir.resolve("test-writes.json"),
			"[{\"alias\":\"test-a\",\"sql\":\"INSERT INTO t SELECT * FROM u WHERE id = 5\",\"step\":\"step35\",\"item\":\"B-01\"},"
			+ "{\"alias\":\"test-a\",\"sql\":\"UPDATE t SET c = 1 WHERE id = 1\",\"step\":\"step35\",\"item\":\"B-02\"}]", StandardCharsets.UTF_8);
		WorkflowStepper flow = this.atStep("step176");
		flow.put("now", "20261122-2300").put("input", this.workDir.toString()).put("projectId", "myApp");
		flow.step("step176");
		assertThat(flow.currentStepId()).isEqualTo("step185");
		Map<?, ?> before = (Map<?, ?>) flow.state("testWritesBefore");
		assertThat((List<?>) before.get("prepared")).hasSize(2);
		assertThat((List<?>) before.get("applied")).isEmpty();

		WorkflowStepper save = this.atStep("step178");
		save.put("now", "20261122-2300").put("input", this.workDir.toString()).put("projectId", "myApp");
		save.step("step178");
		assertThat(save.currentStepId()).isEqualTo("step62");
		String saved = Files.readString(dir.resolve("test-writes.json"), StandardCharsets.UTF_8);
		assertThat(saved).contains("INSERT INTO t SELECT * FROM u WHERE id = 5").contains("UPDATE t SET c = 1 WHERE id = 1");
	}

	/** 지난 기록 파일이 없으면(처음) 지난 재료 없이 이어 갑니다. */
	@Test
	void 지난_재료_기록_파일이_없으면_빈_값으로_이어_간다() {
		WorkflowStepper flow = this.atStep("step176");
		flow.put("now", "20261122-2300").put("input", this.workDir.toString()).put("projectId", "myApp");
		flow.step("step176");
		assertThat(flow.currentStepId()).isEqualTo("step185");
		Map<?, ?> before = (Map<?, ?>) flow.state("testWritesBefore");
		assertThat((List<?>) before.get("prepared")).isEmpty();
		assertThat(before.get("recordProblem")).isEqualTo("");
	}

	/**
	 * <pre>
	 * 판정이 한 번도 오르지 않은 행동과 예시 기준을 BLOCKED로 채우고, 판정이 있는 기준은 건드리지 않는지 봅니다(4.15.0).
	 * 예시가 있는 행동의 행동 자체의 기준이 빠진 경우(4.14.0 측정에서 3건)가 여기에 든다.
	 * </pre>
	 */
	@Test
	void 판정이_없는_행동과_예시_기준은_BLOCKED로_채운다() {
		WorkflowStepper flow = this.atStep("step182");
		flow.put("spec", Map.of("behaviors", List.of(
			Map.of("id", "B-01", "check", "첫째 확인"),
			Map.of("id", "B-02", "check", "둘째 확인", "examples", List.of(Map.of("id", "B-02-예1", "expect", "예시 기대"), Map.of("id", "B-02-예2", "expect", "둘째 예시"))))));
		flow.put("verificationAll", List.of(Map.of("id", "B-01", "result", "PASS"), Map.of("id", "B-02-예1", "result", "PASS")));
		flow.step("step182");
		flow.step("step183");
		flow.step("step184");

		assertThat(flow.currentStepId()).isEqualTo("step187");
		List<?> all = (List<?>) flow.state("verificationAll");
		assertThat(all).hasSize(4);
		assertThat(all.get(0)).isEqualTo(Map.of("id", "B-01", "result", "PASS"));
		Map<?, ?> behavior = (Map<?, ?>) all.get(2);
		assertThat(behavior.get("id")).isEqualTo("B-02");
		assertThat(behavior.get("result")).isEqualTo("BLOCKED");
		assertThat(behavior.get("task")).isEqualTo("둘째 확인");
		assertThat(behavior.get("blockedReason")).isNotNull();
		Map<?, ?> example = (Map<?, ?>) all.get(3);
		assertThat(example.get("id")).isEqualTo("B-02-예2");
		assertThat(example.get("task")).isEqualTo("둘째 예시");
	}

	/**
	 * <pre>
	 * 설계 원본을 바꿔야 기준을 맞출 수 있는 FAIL(designChange 필요)은 개발완료 승인 화면에 보입니다(4.36.0, 4.38.0).
	 * 코드를 고쳐서 풀 일이 아니라 사람이 설계를 정할 일이기 때문입니다.
	 * </pre>
	 */
	@Test
	void 설계를_바꿔야_풀리는_FAIL은_승인_화면에_보인다() {
		WorkflowStepper flow = this.atStep("step241");
		flow.put("verificationAll", List.of(Map.of("id", "B-01", "result", "FAIL", "designChange", "필요", "designRef", "CH-01"),
			Map.of("id", "B-02", "result", "PASS")));
		flow.step("step241");

		assertThat(flow.currentStepId()).isEqualTo("step19");
		flow.step("step19");
		Map<String, List<String>> notes = this.pendingApproval(flow.execution()).notes();
		String first = notes.keySet().iterator().next();
		assertThat(first).startsWith("요구 명세에서 해당 없음으로 뺀 행동, 설계나 요구를 바꿔야 풀리는 실패");
		assertThat(notes.get(first)).containsExactly("설계 원본을 바꿔야 기준을 맞출 수 있음: B-01");
	}

	/**
	 * <pre>
	 * 검증 Agent가 일부 기준만 답해도 지난 결과가 남는지 봅니다(2.14.0).
	 * 남은 항목은 carried로 표시하고, 설계 승인을 다시 거치면(step209의 clear) 비웁니다.
	 * </pre>
	 */
	@Test
	void 이번에_답하지_않은_기준은_지난_결과가_남는다() {
		WorkflowStepper flow = this.atStep("step62");
		flow.put("verificationAll", List.of(Map.of("id", "TASK-01 ①", "result", "PASS"), Map.of("id", "TASK-02 ①", "result", "FAIL")));
		flow.put("verifyScenarios", List.of(Map.of("id", "TASK-02①", "result", "PASS")));
		flow.step("step62");

		assertThat(flow.currentStepId()).isEqualTo("step163");
		assertThat(flow.state("verificationAll")).isEqualTo(List.of(Map.of("id", "TASK-01 ①", "result", "PASS", "carried", true),
			Map.of("id", "TASK-02①", "result", "PASS", "carried", false)));
		// 검증 중 적어 둔 기록과 순서표 판정이 없으면 겹치기 step들은 검증 결과를 그대로 둔다
		flow.put("now", "20261122-2300").put("input", this.workDir.toString());
		flow.step("step163");
		flow.step("step156");
		flow.step("step164");
		// PASS 판정 다시 보기(step169~173)는 sm-verdict-review 시험이 맡는다
		flow.jumpTo("step124");
		flow.step("step124");
		assertThat(String.valueOf(flow.state("verifyGaps"))).contains("이번에는 다시 보지 않음");

		// 설계 승인을 다시 거치면 지난 판정은 맞지 않으므로 비운다
		flow.jumpTo("step209");
		flow.step("step209");
		assertThat(flow.state("verificationAll")).isNull();
	}

	/** PASS를 다시 볼 때는 화면에서 본 것과 DB에서 본 것을 둘 다 넘깁니다(4.27.0). DB 값을 보고 낸 PASS가 근거 없음으로 내려가지 않게 합니다. */
	@Test
	void PASS_다시_보기는_DB_근거도_받는다() {
		assumeFalse(this.chatModel.isLlmCall());
		WorkflowStepper flow = this.atStep("step171");
		flow.put("requirement", "# 요구사항").put("reviewWrites", List.of());
		flow.put("reviewTargets", List.of(Map.of("id", "B-01", "result", "PASS", "evidence", "SCREEN_MARK", "dbEvidence", "DB_MARK")));
		this.chatModel.answer("{\"id\":\"B-01\",\"verdict\":\"keep\"}");
		flow.step("step171");
		assertThat(flow.currentStepId()).as("step171 " + flow.errorMessage()).isEqualTo("step172");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("SCREEN_MARK").contains("DB_MARK");
	}

	/** 검증 결과는 요청 폴더에 원본(JSON)과 사람이 읽는 문서로 남습니다(4.22.0). */
	@Test
	void 검증_결과는_원본과_문서로_남는다() throws Exception {
		Path folder = Files.createDirectories(this.workDir.resolve("20261122-2300"));
		WorkflowStepper flow = this.atStep("step188");
		flow.put("now", "20261122-2300").put("input", this.workDir.toString());
		flow.put("spec", Map.of("behaviors", List.of(Map.of("id", "B-01", "when", "저장할 때", "examples", List.of(Map.of("id", "B-01-예1", "case", "경계"))))));
		flow.put("regressionTargets", List.of(Map.of("id", "회귀-C-01", "title", "SomeController")));
		flow.put("verificationAll", List.of(Map.of("id", "B-01", "result", "PASS", "observed", "화면", "expected", "저장된다",
				"evidence", "저장 안내가 보임", "dbEvidence", "행 1건 확인"),
			Map.of("id", "B-01-예1", "result", "PASS", "observed", "코드만", "expected", "막힌다"),
			Map.of("id", "회귀-C-01", "result", "BLOCKED", "task", "회귀 확인", "blockedReason", "데이터 없음")));
		for (String step : List.of("step188", "step189", "step190", "step191", "step192", "step193", "step194")) {
			flow.step(step);
		}

		assertThat(flow.currentStepId()).isEqualTo("step241");
		assertThat(Files.readString(folder.resolve("05.verification.json"), StandardCharsets.UTF_8)).contains("회귀-C-01");
		String document = Files.readString(folder.resolve("05.verification.md"), StandardCharsets.UTF_8);
		assertThat(document).contains("| 3 | 2 | 0 | 1 |", "FAIL로 판정한 기준은 없습니다.",
			"- B-01-예1(경계): PASS (코드만)", "- 회귀-C-01(SomeController): BLOCKED - 데이터 없음",
			"### B-01(저장할 때): PASS (화면)", "- 확인한 것: 회귀 확인");
		assertThat(document).contains("- 본 것: 저장 안내가 보임", "- DB·서버 확인: 행 1건 확인");
		// DB 확인이 없는 기준에는 그 줄이 없다
		assertThat(document.split("- DB·서버 확인:", -1)).hasSize(2);
		assertThat(document).doesNotContain("{{");
	}

	/** 마지막 답에서 빠진 기준도 확인할 때 적어 둔 기록이 있으면 남고, 기록 파일은 가져가면서 비웁니다(4.6.0). */
	@Test
	void 검증_중_적어_둔_결과는_마지막_답에서_빠져도_남는다() throws Exception {
		Path records = Files.createDirectories(this.workDir.resolve("20261122-2300")).resolve("verification-records.json");
		Files.writeString(records, "[{\"id\":\"B-02\",\"result\":\"PASS\"}]", StandardCharsets.UTF_8);
		WorkflowStepper flow = this.atStep("step163");
		flow.put("now", "20261122-2300").put("input", this.workDir.toString());
		flow.put("verificationAll", List.of(Map.of("id", "B-01", "result", "PASS"), Map.of("id", "B-02", "result", "FAIL")));
		flow.step("step163");
		flow.step("step156");
		flow.step("step164");

		assertThat(flow.state("verificationAll")).isEqualTo(List.of(Map.of("id", "B-01", "result", "PASS"), Map.of("id", "B-02", "result", "PASS")));
		assertThat(records).doesNotExist();
	}

	/**
	 * <pre>
	 * 순서표에서 FAIL이 난 기준을 검증 Agent가 맞는 데이터로 다시 확인해 적었으면 그 판정이 남는지 봅니다(4.10.0).
	 * 다시 확인하지 않은 기준은 순서표 판정이 그대로 남고, 쓴 기록은 다음 회차에 섞이지 않게 비웁니다.
	 * </pre>
	 */
	@Test
	void 검증_Agent가_다시_확인해_적은_것은_순서표_판정을_대신한다() throws Exception {
		Path records = Files.createDirectories(this.workDir.resolve("20261122-2300")).resolve("verification-records.json");
		Files.writeString(records, "[{\"id\":\"B-05\",\"result\":\"PASS\"}]", StandardCharsets.UTF_8);
		WorkflowStepper flow = this.atStep("step163");
		flow.put("now", "20261122-2300").put("input", this.workDir.toString());
		flow.put("verificationAll", List.of(Map.of("id", "B-03", "result", "PASS")));
		flow.put("scenarioRecords", List.of(Map.of("id", "B-03", "result", "FAIL"), Map.of("id", "B-05", "result", "FAIL")));
		flow.step("step163");
		flow.step("step156");
		flow.step("step164");

		assertThat(flow.state("verificationAll")).isEqualTo(List.of(Map.of("id", "B-03", "result", "FAIL"), Map.of("id", "B-05", "result", "PASS")));
		flow.jumpTo("step124");
		flow.step("step124");
		assertThat(flow.state("scenarioRecords")).isNull();
		assertThat(flow.state("verificationRecords")).isNull();
	}

	/**
	 * <pre>
	 * 적어 둔 기록에 근거 칸이 빠져도 이번 답의 근거가 남는지 봅니다(4.44.0).
	 * 기록의 판정·명세는 이기고, 기록에 없는 칸만 이번 답에서 채웁니다. 이번 답에 없는 지난 항목은 그대로 둡니다.
	 * </pre>
	 */
	@Test
	@SuppressWarnings("unchecked")
	void 적어_둔_기록에_빠진_칸은_이번_답에서_채운다() throws Exception {
		Path records = Files.createDirectories(this.workDir.resolve("20261122-2300")).resolve("verification-records.json");
		Files.writeString(records, "[{\"id\":\"B-02\",\"result\":\"PASS\",\"steps\":\"REC_STEPS\",\"recheck\":[{\"screen\":\"저장\"}]}]", StandardCharsets.UTF_8);
		WorkflowStepper flow = this.atStep("step62");
		flow.put("now", "20261122-2300").put("input", this.workDir.toString());
		flow.put("verificationAll", List.of(Map.of("id", "B-01", "result", "PASS", "evidence", "OLD_EVIDENCE")));
		flow.put("verifyScenarios", List.of(Map.of("id", "B-02", "result", "FAIL", "steps", "ANSWER_STEPS", "evidence", "ANSWER_EVIDENCE",
			"dbEvidence", "ANSWER_DB")));
		for (String step : List.of("step62", "step163", "step156", "step164", "step247")) {
			flow.step(step);
		}

		assertThat(flow.currentStepId()).isEqualTo("step182");
		List<Map<String, Object>> all = (List<Map<String, Object>>) flow.state("verificationAll");
		Map<String, Object> filled = null;
		Map<String, Object> kept = null;
		for (Map<String, Object> one : all) {
			if ("B-02".equals(one.get("id"))) {
				filled = one;
			}
			if ("B-01".equals(one.get("id"))) {
				kept = one;
			}
		}
		assertThat(all).hasSize(2);
		assertThat(filled).containsEntry("result", "PASS").containsEntry("steps", "REC_STEPS")
			.containsEntry("evidence", "ANSWER_EVIDENCE").containsEntry("dbEvidence", "ANSWER_DB").containsKey("recheck");
		assertThat(kept).containsEntry("evidence", "OLD_EVIDENCE").containsEntry("carried", true);
	}

	/**
	 * <pre>
	 * 코드만 읽고 낸 PASS와 BLOCKED 기준을 개발완료 승인 화면 맨 위에 모으는지 봅니다(방법 4, 2026-12-15).
	 * 검증 Agent는 기준마다 observed(화면 / 응답·DB 조회 / 코드만)를 적고, step124(checkData의 notice 규칙)가 모읍니다.
	 * </pre>
	 */
	@Test
	void 코드만_보고_낸_PASS와_BLOCKED는_승인_화면_맨_위에_보인다() {
		WorkflowStepper flow = this.atStep("step124");
		flow.put("verificationAll", List.of(Map.of("id", "B-01", "result", "PASS", "observed", "화면"),
			Map.of("id", "B-02", "result", "PASS", "observed", "코드만"),
			Map.of("id", "B-03", "result", "BLOCKED", "observed", "화면")));
		flow.step("step124");
		assertThat(flow.currentStepId()).isEqualTo("step188");
		assertThat(this.lastHistory(flow, "step124").success()).isTrue();
		// 문서를 만드는 step188~194는 검증_결과는_원본과_문서로_남는다 시험이 본다
		flow.jumpTo("step19");
		flow.step("step19");

		Map<String, List<String>> notes = this.pendingApproval(flow.execution()).notes();
		String first = notes.keySet().iterator().next();
		assertThat(first).startsWith("테스트 서버에서 실패했거나 확인하지 못한 기준");
		assertThat(notes.get(first)).containsExactly("코드만 읽고 PASS로 낸 기준(실행해서 보지 않음): B-02", "확인하지 못한 기준(BLOCKED, 이유는 검증 결과에): B-03");
	}

	/**
	 * <pre>
	 * 요구가 지금 시스템과 맞지 않는 FAIL(designChange 요구확인)은 개발완료 승인 화면에 보입니다(4.47.0, sm-verifier-agent 4.12.0).
	 * 기준이 가정한 상황을 시스템이 만들지 않으면, 코드로 그 길을 여는 것은 요구를 바꾸는 일이라 사람이 정합니다.
	 * </pre>
	 */
	@Test
	void 요구가_시스템과_맞지_않는_FAIL은_승인_화면에_보인다() {
		WorkflowStepper flow = this.atStep("step241");
		flow.put("verificationAll", List.of(Map.of("id", "B-08", "result", "FAIL", "designChange", "요구확인"),
			Map.of("id", "B-02", "result", "PASS")));
		flow.step("step241");

		assertThat(flow.currentStepId()).isEqualTo("step19");
		flow.step("step19");
		Map<String, List<String>> notes = this.pendingApproval(flow.execution()).notes();
		String first = notes.keySet().iterator().next();
		assertThat(notes.get(first)).hasSize(1);
		assertThat(notes.get(first).get(0)).startsWith("요구가 지금 시스템과 맞지 않음").endsWith(": B-08");
	}

	@Test
	void 환경_때문에_확인하지_못한_것은_개발_승인_화면에_보인다() throws Exception {
		WorkflowStepper flow = this.atStep("step19");
		flow.put("verificationAll", List.of(Map.of("id", "B-01", "result", "BLOCKED")));
		flow.put("verification", Map.of("environmentProblem", "로그인 화면이 500", "scenarios", List.of()));
		flow.step("step19");

		assertThat(this.pendingApproval(flow.execution()).notes()).containsEntry("환경 때문에 확인하지 못함(마지막 서버 확인)", List.of("로그인 화면이 500"));
	}

	/** 그 step의 마지막 실행 이력입니다. */
	private StepHistoryEntry lastHistory(WorkflowStepper flow, String stepId) {
		StepHistoryEntry found = null;
		for (StepHistoryEntry entry : flow.history()) {
			if (stepId.equals(entry.stepId())) {
				found = entry;
			}
		}
		assertThat(found).as(stepId + " 이력").isNotNull();
		return found;
	}

	/** stepId부터 시작합니다. */
	private WorkflowStepper atStep(String stepId) {
		WorkflowStepper flow = this.stepper(WORKFLOW_ID, this.workDir.toString().replace("\\", "/"));
		flow.put("now", "20261122-2300").put("request", "## 현업요청").put("sourceDir", "/app/myApp");
		return flow.jumpTo(stepId);
	}

}
