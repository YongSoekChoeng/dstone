package net.dstone.ai.workflow.sm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.dstone.ai.support.ScriptedChatModel;
import net.dstone.ai.support.WorkflowStepper;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * sm-workflow가 설계 승인 앞에서 테스트 시나리오(03-4.testscenario.md)를 쓰는 길을 봅니다(LLM 없음).
 * - 지난 시나리오 문서가 없어도 멈추지 않고 쓰기로 간다(step148).
 * - 쓰기 전에 볼 수 있는 DB 별칭을 확인해 쓰기 Agent에 넘긴다(step232).
 * - 줄 번호와 앞 줄이 맞는 표는 문서로 그리고(step151), 그린 문서는 동작 검증이 한 줄씩 읽는 모양이다.
 * 쓰기 Agent의 조사와 도우미의 고치기는 실제 LLM이 필요해서 여기서 다루지 않습니다.
 * </pre>
 */
public class SmScenarioDesignTest extends WorkflowTestBase {

	private static final String WORKFLOW_ID = "sm-workflow";

	private static final String NOW = "20261218-1200";

	@TempDir
	Path workDir;

	private WorkflowStepper atStep(String stepId) {
		WorkflowStepper flow = this.stepper(WORKFLOW_ID, this.workDir.toString().replace("\\", "/"));
		flow.put("now", NOW).put("request", "## 현업요청\n해제 시 지급").put("requirement", "# 요구사항").put("sourceDir", "/app/myApp");
		return flow.jumpTo(stepId);
	}

	private static Map<String, Object> row(int line, String needs) {
		Map<String, Object> row = new LinkedHashMap<String, Object>();
		row.put("line", Integer.valueOf(line));
		row.put("behavior", "B-01");
		row.put("kind", "확인");
		row.put("screen", "화면" + line);
		row.put("task", "[버튼] " + line);
		row.put("expect", "확인 " + line);
		row.put("dbCheck", line == 1 ? "DB 확인 1" : null);
		row.put("needs", needs);
		row.put("basis", "근거");
		return row;
	}

	@Test
	void 지난_시나리오_문서가_없어도_쓰기로_간다() {
		WorkflowStepper flow = this.atStep("step148");
		flow.step("step148");
		assertThat(flow.currentStepId()).isEqualTo("step232");
	}

	@Test
	void 볼_수_있는_DB가_없으면_빈_목록으로_쓰기에_간다() {
		WorkflowStepper flow = this.atStep("step232");
		flow.put("projectId", "noSuchProject").put("dbAliases", List.of("old.db"));
		flow.step("step232");
		assertThat(flow.currentStepId()).isEqualTo("step149");
		assertThat((List<?>) flow.state("dbAliases")).isEmpty();
	}

	@Test
	void 확인한_DB_별칭은_쓰기_Agent_입력으로_간다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		// 쓰기 step은 설계 원본과 태스크아이템 원본이 있어야 실행한다
		Path folder = Files.createDirectories(this.workDir.resolve(NOW));
		Files.writeString(folder.resolve("03-1.design.json"), "{}", StandardCharsets.UTF_8);
		Files.writeString(folder.resolve("03-2.taskitems.json"), "{}", StandardCharsets.UTF_8);
		WorkflowStepper flow = this.atStep("step149");
		flow.put("projectId", "myApp").put("projectRevision", Map.of("sourceRoot", "/app/myApp")).put("dbAliases", List.of("myApp.ALIAS_MARK"));
		this.chatModel.answer("{\"rows\":[]}");
		flow.step("step149");
		assertThat(this.chatModel.prompts()).as("실행 오류: " + flow.state("scenarioError")).isNotEmpty();
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("myApp.ALIAS_MARK");
	}

	@Test
	void 줄이_맞는_표는_문서로_그린다() throws IOException {
		Map<String, Object> scenario = new LinkedHashMap<String, Object>();
		List<Object> rows = new ArrayList<Object>();
		rows.add(row(1, "없음"));
		rows.add(row(2, "1"));
		scenario.put("rows", rows);
		WorkflowStepper flow = this.atStep("step150");
		flow.put("scenario", scenario).put("projectId", "myApp");
		flow.step("step150");
		assertThat(flow.currentStepId()).isEqualTo("step151");

		flow.step("step151");
		assertThat(flow.currentStepId()).isEqualTo("step207");
		flow.step("step207"); // 설계 원본이 없으면 결정 목록을 건너뛰고 그리기로 간다
		flow.step("step208");
		assertThat(flow.currentStepId()).isEqualTo("step13");
		Path doc = this.workDir.resolve(NOW).resolve("03-4.testscenario.md");
		assertThat(Files.exists(doc)).isTrue();
		String text = Files.readString(doc, StandardCharsets.UTF_8);
		assertThat(text).contains("## 확인 순서표");
		assertThat(text).contains("| 1 | B-01 | 확인 | 화면1 | [버튼] 1 | 확인 1 | DB 확인 1 | 없음 | 근거 |");
		assertThat(text).contains("| 2 | B-01 | 확인 | 화면2 | [버튼] 2 | 확인 2 |  | 1 | 근거 |");

		flow.jumpTo("step152");
		flow.step("step152");
		List<?> read = (List<?>) flow.state("scenarioRows");
		assertThat(((Map<?, ?>) read.get(0)).get("dbCheck")).isEqualTo("DB 확인 1");
		assertThat(((Map<?, ?>) read.get(0)).get("expect")).isEqualTo("확인 1");
	}

	@Test
	void DB_확인_칸이_없는_옛_문서도_읽는다() throws IOException {
		Path folder = Files.createDirectories(this.workDir.resolve(NOW));
		Files.writeString(folder.resolve("03-4.testscenario.md"), "## 확인 순서표\n\n| 줄 | 행동 | 구분 | 화면 | 할 일 | 확인할 것 | 앞 줄 | 근거 |\n"
			+ "|---|---|---|---|---|---|---|---|\n| 1 | B-01 | 확인 | 화면1 | 누름 | 보임 | 없음 | 근거 |\n", StandardCharsets.UTF_8);
		WorkflowStepper flow = this.atStep("step152");
		flow.step("step152");
		assertThat(flow.currentStepId()).isEqualTo("step153");
		List<?> read = (List<?>) flow.state("scenarioRows");
		assertThat(((Map<?, ?>) read.get(0)).get("expect")).isEqualTo("보임");
	}

	private static Map<String, Object> line(int no, String behavior, boolean done, boolean matched) {
		Map<String, Object> item = new LinkedHashMap<String, Object>();
		item.put("line", Integer.valueOf(no));
		item.put("behavior", behavior);
		item.put("task", "[버튼] " + no);
		Map<String, Object> answer = new LinkedHashMap<String, Object>();
		answer.put("done", Boolean.valueOf(done));
		answer.put("matched", Boolean.valueOf(matched));
		answer.put("observed", "본 것 " + no);
		Map<String, Object> record = new LinkedHashMap<String, Object>();
		record.put("item", item);
		record.put("result", answer);
		record.put("success", Boolean.TRUE);
		return record;
	}

	@Test
	void 순서표_결과는_행동별_판정으로_모아_검증_결과보다_앞세운다() {
		List<Object> lines = new ArrayList<Object>();
		lines.add(line(1, "B-01", true, true));
		lines.add(line(2, "B-02", true, false));
		lines.add(line(3, "B-03", false, false));
		Map<String, Object> old = new LinkedHashMap<String, Object>();
		old.put("id", "B-02");
		old.put("result", "PASS");
		List<Object> verification = new ArrayList<Object>();
		verification.add(old);
		WorkflowStepper flow = this.atStep("step155");
		flow.put("scenarioLines", lines).put("verificationAll", verification);

		flow.step("step155");
		assertThat(flow.currentStepId()).isEqualTo("step176");
		flow.jumpTo("step156");
		flow.step("step156");
		assertThat(flow.currentStepId()).isEqualTo("step164");

		List<?> all = (List<?>) flow.state("verificationAll");
		assertThat(all).hasSize(2);
		assertThat(((Map<?, ?>) all.get(0)).get("result")).isEqualTo("FAIL");
		assertThat(((Map<?, ?>) all.get(1)).get("id")).isEqualTo("B-01");
		assertThat(((Map<?, ?>) all.get(1)).get("result")).isEqualTo("PASS");
	}

	@Test
	void 순서표가_없으면_바로_동작_검증으로_간다() {
		WorkflowStepper flow = this.atStep("step152");
		flow.step("step152");
		assertThat(flow.currentStepId()).isEqualTo("step176");
	}

}
