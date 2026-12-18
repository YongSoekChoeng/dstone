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

import net.dstone.ai.common.consts.WorkFlowExecutionStatus;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.support.WorkflowTestBase;
import net.dstone.ai.tools.file.MarkdownTemplate;

/**
 * <pre>
 * sm-scenario-run: 테스트 시나리오 문서(03-4.testscenario.md)의 표를 읽고 모양을 확인한 뒤 줄 하나씩 실행하는 Workflow입니다.
 * 줄을 실제로 누르는 일은 테스트 서버와 LLM이 필요해서 여기서 하지 않습니다. 문서에서 줄을 읽고 모양을 거르는 앞부분과,
 * 그 줄들이 목록 순서대로 첫 줄부터 시작하는지(줄 Agent가 불리는 순서)를 봅니다.
 * </pre>
 */
public class SmScenarioRunTest extends WorkflowTestBase {

	private static final String WORKFLOW_ID = "sm-scenario-run";

	@TempDir
	Path dir;

	private String input() {
		return "{\"base_dir\": \"" + this.dir.toString().replace("\\", "/") + "\", \"project_id\": \"p1\"}";
	}

	private void writeScenario(String table) throws IOException {
		String text = "# 테스트 시나리오\n\n- 설명\n\n## 확인 순서표\n\n"
			+ "| 줄 | 행동 | 화면 | 할 일 | 확인할 것 | 앞 줄 | 근거 |\n|---|---|---|---|---|---|---|\n" + table;
		Files.write(this.dir.resolve("03-4.testscenario.md"), text.getBytes(StandardCharsets.UTF_8));
	}

	@Test
	void 줄_번호가_끊긴_표는_줄을_실행하기_전에_멈춘다() throws IOException {
		this.writeScenario("| 1 | B-01 | 수익금산출 | [산출] | 내역이 보임 | 없음 | 근거 |\n| 3 | B-01 | 수익금산출 | [확정] | Y | 1 | 근거 |\n");

		WorkFlowExecution execution = this.run(WORKFLOW_ID, this.json(this.input()));

		assertThat(execution.status()).isEqualTo(WorkFlowExecutionStatus.FAILED);
		List<String> ids = this.stepIds(execution);
		assertThat(ids).containsExactly("step01", "step02");
	}

	@Test
	void 맞는_표는_읽고_확인한_뒤_첫_줄부터_줄_Agent를_부른다() throws IOException {
		this.writeScenario("| 1 | B-01 | 수익금산출 | [산출] | 내역이 보임 | 없음 | 근거 |\n| 2 | B-01 | 수익금산출 | [확정] | Y | 1 | 근거 |\n");

		WorkFlowExecution execution = this.run(WORKFLOW_ID, this.json(this.input()));

		// 줄 Agent는 테스트 서버와 LLM이 있어야 하므로 여기서는 실패로 끝난다. 앞부분이 통과해 첫 줄까지 간 것만 본다.
		List<String> ids = this.stepIds(execution);
		assertThat(ids).startsWith("step01", "step02", "step03[0]");
		assertThat(ids).doesNotContain("step03[1]");
	}

	@Test
	void 표가_없으면_첫_step에서_멈춘다() throws IOException {
		Files.write(this.dir.resolve("03-4.testscenario.md"), "# 테스트 시나리오\n\n표 없음\n".getBytes(StandardCharsets.UTF_8));

		WorkFlowExecution execution = this.run(WORKFLOW_ID, this.json(this.input()));

		assertThat(execution.status()).isEqualTo(WorkFlowExecutionStatus.FAILED);
		assertThat(this.stepIds(execution)).containsExactly("step01");
	}


	/** sm-workflow의 '테스트 시나리오 문서 그리기'(step151) 템플릿과 같은 표 모양입니다. 바꾸면 둘을 같이 맞춥니다. */
	private static final String RENDER_TEMPLATE = "## 확인 순서표\n\n| 줄 | 행동 | 화면 | 할 일 | 확인할 것 | 앞 줄 | 근거 |\n|---|---|---|---|---|---|---|\n"
		+ "{{#rows}}\n| {{line}} | {{behavior}} | {{screen}} | {{task}} | {{expect}} | {{needs}} | {{basis}} |\n{{/rows}}\n";

	@Test
	void 템플릿으로_그린_문서를_다시_읽어_줄이_그대로_나온다() throws IOException {
		List<Object> rows = new ArrayList<Object>();
		for (int i = 1; i <= 3; i++) {
			Map<String, Object> row = new LinkedHashMap<String, Object>();
			row.put("line", Integer.valueOf(i));
			row.put("behavior", "B-0" + i);
			row.put("screen", "화면" + i);
			row.put("task", "[버튼 | 값] " + i);
			row.put("expect", "확인 " + i);
			row.put("needs", i == 1 ? "없음" : String.valueOf(i - 1));
			row.put("basis", "근거 " + i);
			rows.add(row);
		}
		Map<String, Object> data = new LinkedHashMap<String, Object>();
		data.put("rows", rows);
		String text = "# 테스트 시나리오\n\n" + MarkdownTemplate.render(RENDER_TEMPLATE, data);
		Files.write(this.dir.resolve("03-4.testscenario.md"), text.getBytes(StandardCharsets.UTF_8));

		WorkFlowExecution execution = this.run(WORKFLOW_ID, this.json(this.input()));

		assertThat(this.state(execution).get("rows")).isInstanceOf(List.class);
		assertThat((List<?>) this.state(execution).get("rows")).hasSize(3);
		assertThat(this.stepIds(execution)).startsWith("step01", "step02", "step03[0]");
	}

}
