package net.dstone.ai.workflow.sm;

import static org.assertj.core.api.Assertions.assertThat;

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

import net.dstone.ai.support.WorkflowStepper;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * sm-workflow가 설계 승인 앞에서 테스트 시나리오(03-4.testscenario.md)를 쓰는 길을 봅니다(LLM 없음).
 * - 지난 시나리오 문서가 없어도 멈추지 않고 쓰기로 간다(step148).
 * - 줄 번호와 앞 줄이 맞는 표는 문서로 그리고(step151), 그린 문서는 sm-scenario-run이 읽는 모양이다.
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
		row.put("screen", "화면" + line);
		row.put("task", "[버튼] " + line);
		row.put("expect", "확인 " + line);
		row.put("needs", needs);
		row.put("basis", "근거");
		return row;
	}

	@Test
	void 지난_시나리오_문서가_없어도_쓰기로_간다() {
		WorkflowStepper flow = this.atStep("step148");
		flow.step("step148");
		assertThat(flow.currentStepId()).isEqualTo("step149");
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
		assertThat(flow.currentStepId()).isEqualTo("step13");
		Path doc = this.workDir.resolve(NOW).resolve("03-4.testscenario.md");
		assertThat(Files.exists(doc)).isTrue();
		String text = Files.readString(doc, StandardCharsets.UTF_8);
		assertThat(text).contains("## 확인 순서표");
		assertThat(text).contains("| 1 | B-01 | 화면1 | [버튼] 1 | 확인 1 | 없음 | 근거 |");
		assertThat(text).contains("| 2 | B-01 | 화면2 | [버튼] 2 | 확인 2 | 1 | 근거 |");
	}

}
