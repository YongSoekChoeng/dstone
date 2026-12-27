package net.dstone.ai.workflow.sm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import net.dstone.ai.support.ScriptedChatModel;
import net.dstone.ai.support.WorkflowStepper;
import net.dstone.ai.support.WorkflowTestBase;
import net.dstone.ai.tools.build.ReplayChecksTool;
import net.dstone.ai.tools.build.TestServerService;

/**
 * <pre>
 * 다시 검증하는 회차에서 확인 명세로 지난 PASS를 엔진이 먼저 확인하는 흐름(sm-workflow 4.43.0, step245)을 LLM 없이 봅니다.
 * 테스트 서버와 지난 절차 다시 실행은 가짜로 바꿉니다(서버 주소만 돌려주고, 다시 실행은 항목마다 정한 결과).
 * - 명세가 모두 맞은 항목은 동작 검증 Agent를 부르지 않고, 엔진이 낸 PASS가 답 잇기와 결과 누적에 들어간다.
 * - 일부만 맞은 항목은 맞은 기준을 line_results에 붙여 Agent를 부른다.
 * - 다시 실행이 깨진 항목은 지금처럼 Agent가 확인한다.
 * - 엔진이 낸 PASS는 PASS 판정 다시 보기 대상에서 빠진다.
 * </pre>
 */
public class SmEngineRecheckTest extends WorkflowTestBase {

	private static final String WORKFLOW_ID = "sm-workflow";

	@TempDir
	Path workDir;

	@MockitoSpyBean
	private TestServerService testServerService;

	@MockitoSpyBean
	private ReplayChecksTool replayChecksTool;

	private static Map<String, Object> replay(boolean ok) {
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("found", Boolean.TRUE);
		result.put("ok", Boolean.valueOf(ok));
		result.put("steps", List.of(Map.of("n", 1), Map.of("n", 2)));
		result.put("failedAt", ok ? null : Integer.valueOf(2));
		result.put("snapshot", "- heading \"처리 완료\"");
		result.put("message", ok ? "모두 다시 실행" : "2번째 단계에서 멈춤");
		return result;
	}

	private static Map<String, Object> pass(String id, String screen) {
		Map<String, Object> one = new LinkedHashMap<String, Object>();
		one.put("id", id);
		one.put("task", id + " 확인");
		one.put("result", "PASS");
		one.put("steps", "눌렀다");
		one.put("evidence", "MARK_OLD_" + id);
		one.put("observed", "화면");
		one.put("recheck", List.of(Map.of("screen", screen)));
		return one;
	}

	private static Map<String, Object> behavior(String id) {
		Map<String, Object> one = new LinkedHashMap<String, Object>();
		one.put("id", id);
		one.put("check", id + " 확인");
		one.put("examples", List.of(Map.of("id", id + "-예1", "expect", "끝남")));
		return one;
	}

	@Test
	@SuppressWarnings("unchecked")
	void 명세가_맞은_항목은_Agent를_부르지_않고_일부만_맞으면_맞은_기준을_붙여_부른다() throws Exception {
		assumeFalse(this.chatModel.isLlmCall());
		Map<String, Object> endpoint = new LinkedHashMap<String, Object>();
		endpoint.put("url", "http://localhost:46627/");
		endpoint.put("aliases", List.of("test-main"));
		doReturn(endpoint).when(this.testServerService).endpoint(anyString(), any());
		doReturn(replay(true)).when(this.replayChecksTool).replayChecks(anyString(), eq("B-01"), anyString(), any(), any(), any());
		doReturn(replay(true)).when(this.replayChecksTool).replayChecks(anyString(), eq("B-02"), anyString(), any(), any(), any());
		doReturn(replay(false)).when(this.replayChecksTool).replayChecks(anyString(), eq("B-03"), anyString(), any(), any(), any());

		Path runDir = Files.createDirectories(this.workDir.resolve("20261122-2300"));
		Files.writeString(runDir.resolve("03-1.design.json"), "{\"changes\":[]}", StandardCharsets.UTF_8);
		WorkflowStepper flow = this.stepper(WORKFLOW_ID, this.workDir.toString().replace("\\", "/"));
		flow.put("now", "20261122-2300").put("request", "## 현업요청").put("sourceDir", "/app/myApp");
		flow.put("projectId", "myApp").put("projectRevision", Map.of("sourceRoot", "/app/myApp", "revision", "r1"));
		flow.put("spec", Map.of("behaviors", List.of(behavior("B-01"), behavior("B-02"), behavior("B-03"))));
		List<Object> all = new ArrayList<Object>();
		all.add(pass("B-01", "처리 완료"));
		all.add(pass("B-01-예1", "처리 완료"));
		all.add(pass("B-02", "처리 완료"));
		all.add(pass("B-02-예1", "다른 글"));
		all.add(pass("B-03", "처리 완료"));
		all.add(pass("B-03-예1", "처리 완료"));
		flow.put("verificationAll", all);
		flow.jumpTo("step185");
		flow.step("step185").step("step186").step("step239").step("step242").step("step243");
		assertThat((List<?>) flow.state("verifyItems")).as("실행 오류: " + flow.errorMessage()).hasSize(3);

		flow.step("step245");
		Map<String, Object> recheck = (Map<String, Object>) flow.state("engineRecheck");
		List<Map<String, Object>> items = (List<Map<String, Object>>) recheck.get("items");
		List<Map<String, Object>> results = (List<Map<String, Object>>) recheck.get("results");
		assertThat(items).extracting("id").containsExactly("B-02", "B-03");
		assertThat(results).extracting("id").containsExactly("B-01", "B-01-예1", "B-02");
		assertThat(flow.currentStepId()).isEqualTo("step35");

		this.chatModel.answer(
			"{\"scenarios\":[{\"id\":\"B-02-예1\",\"task\":\"T\",\"observed\":\"화면\",\"result\":\"PASS\",\"steps\":\"다시 눌렀다\"}]}",
			"{\"scenarios\":[{\"id\":\"B-03\",\"task\":\"T\",\"observed\":\"화면\",\"result\":\"PASS\",\"steps\":\"눌렀다\"},{\"id\":\"B-03-예1\",\"task\":\"T\",\"observed\":\"화면\",\"result\":\"PASS\",\"steps\":\"눌렀다\"}]}",
			"{\"environmentProblem\":\"\",\"scenarios\":[]}");
		flow.step("step35");
		// B-01은 엔진이 끝내서 Agent는 B-02, B-03 두 번만 불린다
		assertThat(this.chatModel.prompts()).as("실행 오류: " + flow.errorMessage()).hasSize(2);
		String first = ScriptedChatModel.textOf(this.chatModel.prompts().get(0));
		assertThat(first).contains("B-02").contains("engine").contains("엔진 다시 확인");
		String second = ScriptedChatModel.textOf(this.chatModel.prompts().get(1));
		assertThat(second).contains("B-03").doesNotContain("엔진 다시 확인");

		flow.step("step174").step("step175");
		List<Map<String, Object>> joined = (List<Map<String, Object>>) flow.state("verifyScenarios");
		assertThat(joined).extracting("id").containsExactly("B-01", "B-01-예1", "B-02", "B-02-예1", "B-03", "B-03-예1");
		assertThat(flow.currentStepId()).isEqualTo("step246");
		flow.step("step246").step("step178").step("step62");

		List<Map<String, Object>> merged = (List<Map<String, Object>>) flow.state("verificationAll");
		Map<String, Object> engine = null;
		for (Map<String, Object> one : merged) {
			if ("B-01".equals(one.get("id"))) {
				engine = one;
			}
		}
		assertThat(engine).containsEntry("checkedBy", "engine").containsEntry("carried", Boolean.FALSE).containsKey("recheck");
		assertThat((String) engine.get("evidence")).startsWith("엔진 다시 확인").contains("MARK_OLD_B-01");

		// 엔진이 낸 PASS는 PASS 판정 다시 보기에 보내지 않는다(Agent가 새로 낸 PASS만 본다)
		flow.jumpTo("step169");
		flow.step("step169");
		List<Map<String, Object>> review = (List<Map<String, Object>>) flow.state("reviewTargets");
		assertThat(review).extracting("id").containsExactly("B-02-예1", "B-03", "B-03-예1");
	}

	@Test
	@SuppressWarnings("unchecked")
	void 테스트_서버가_없으면_고른_항목을_모두_Agent가_확인한다() throws Exception {
		assumeFalse(this.chatModel.isLlmCall());
		doReturn(null).when(this.testServerService).endpoint(anyString(), any());
		WorkflowStepper flow = this.stepper(WORKFLOW_ID, this.workDir.toString().replace("\\", "/"));
		flow.put("now", "20261122-2300").put("projectId", "myApp").put("projectRevision", Map.of("sourceRoot", "/app/myApp"));
		Map<String, Object> item = new LinkedHashMap<String, Object>();
		item.put("id", "B-01");
		item.put("target", behavior("B-01"));
		item.put("previous", List.of(pass("B-01", "처리 완료"), pass("B-01-예1", "처리 완료")));
		item.put("line_results", List.of());
		flow.put("verifyItems", List.of(item));
		flow.jumpTo("step245");
		flow.step("step245");

		Map<String, Object> recheck = (Map<String, Object>) flow.state("engineRecheck");
		assertThat((List<?>) recheck.get("items")).hasSize(1);
		assertThat((List<?>) recheck.get("results")).isEmpty();
		assertThat(flow.currentStepId()).isEqualTo("step35");
	}

}
