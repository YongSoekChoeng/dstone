package net.dstone.ai.workflow.sm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;

import net.dstone.ai.runtime.agent.AnswerReuse;
import net.dstone.ai.support.WorkflowStepper;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * 같은 입력이면 지난 답을 다시 쓰는지 봅니다(runtime.agent.AnswerReuse).
 * 영향 후보 판정(step165, step100)을 씁니다. 같은 후보를 세 번 따로 판정하므로, 다시 쓸 때도 세 판정이 하나로 같아지면 안 됩니다.
 * - 다른 실행에서 입력과 Tool 결과가 같으면 LLM을 부르지 않고, 첫째·둘째·셋째 판정을 지난번 그 차례의 답으로 쓴다.
 * - 지난번에 읽은 파일이 바뀌면 그 판정만 새로 부른다.
 * - 입력이 바뀌면 모두 새로 부른다.
 * 시험 전체에서는 꺼 두므로(WorkflowTestBase) 여기서만 켭니다.
 * </pre>
 */
public class AnswerReuseTest extends WorkflowTestBase {

	private static final String WORKFLOW_ID = "sm-workflow";

	private static final String NOW = "20261226-1000";

	@TempDir
	Path workDir;

	@TempDir
	Path reuseDir;

	@Autowired
	private AnswerReuse answerReuse;

	@BeforeEach
	void enableReuse() {
		ReflectionTestUtils.setField(this.answerReuse, "enabled", Boolean.TRUE);
		ReflectionTestUtils.setField(this.answerReuse, "dir", this.reuseDir.toString());
	}

	@AfterEach
	void disableReuse() {
		ReflectionTestUtils.setField(this.answerReuse, "enabled", Boolean.FALSE);
		ReflectionTestUtils.setField(this.answerReuse, "dir", "");
	}

	@Test
	void 입력과_Tool_결과가_같으면_다른_실행에서도_차례대로_지난_답을_쓴다() throws Exception {
		assumeFalse(this.chatModel.isLlmCall());
		Path source = this.source("class A { int pay; }");
		this.answerFirstRun(source);
		List<Object> first = this.verdictReasons(this.judge("- T-01 COLUMN TB_ORDER.PAY: 둘로 나눈다"));
		int prompts = this.chatModel.prompts().size();
		// step100은 forEach를 함께 돌리므로 답이 꺼내지는 순서는 정해져 있지 않다
		assertThat(first).containsExactlyInAnyOrder("R1", "R2", "R3");

		// 새 실행, 같은 입력: 답을 넣지 않아도 세 판정이 지난 세 답으로 나온다(하나로 같아지지 않는다)
		List<Object> second = this.verdictReasons(this.judge("- T-01 COLUMN TB_ORDER.PAY: 둘로 나눈다"));
		assertThat(second).containsExactlyInAnyOrder("R1", "R2", "R3");
		assertThat(this.chatModel.prompts()).hasSize(prompts);
	}

	@Test
	void 지난번에_읽은_파일이_바뀌면_그_판정만_새로_부른다() throws Exception {
		assumeFalse(this.chatModel.isLlmCall());
		Path source = this.source("class A { int pay; }");
		this.answerFirstRun(source);
		this.judge("- T-01 COLUMN TB_ORDER.PAY: 둘로 나눈다");
		int prompts = this.chatModel.prompts().size();

		Files.writeString(source, "class A { int pay; int fee; }", StandardCharsets.UTF_8);
		this.chatModel.answerToolCallsWhen("### C-01", "readFileLines", "{\"fileFullPath\":\"" + this.slash(source) + "\"}");
		this.chatModel.answerWhen("### C-01", verdict("R1-새로"));
		List<Object> again = this.verdictReasons(this.judge("- T-01 COLUMN TB_ORDER.PAY: 둘로 나눈다"));

		// 파일을 읽은 판정 하나만 새로 불렀고, 파일을 읽지 않은 나머지 둘은 지난 답 그대로다
		assertThat(again).hasSize(3).contains("R1-새로");
		List<Object> kept = new ArrayList<Object>(again);
		kept.remove("R1-새로");
		assertThat(kept).doesNotHaveDuplicates().isSubsetOf("R1", "R2", "R3");
		assertThat(this.chatModel.prompts().size()).isGreaterThan(prompts);
	}

	@Test
	void 입력이_바뀌면_모두_새로_부른다() throws Exception {
		assumeFalse(this.chatModel.isLlmCall());
		Path source = this.source("class A { int pay; }");
		this.answerFirstRun(source);
		this.judge("- T-01 COLUMN TB_ORDER.PAY: 둘로 나눈다");

		this.chatModel.answerWhen("### C-01", verdict("S1"), verdict("S2"), verdict("S3"));
		List<Object> changed = this.verdictReasons(this.judge("- T-01 COLUMN TB_ORDER.PAY: 셋으로 나눈다"));
		assertThat(changed).containsExactlyInAnyOrder("S1", "S2", "S3");
	}

	/** 첫 실행의 답: 판정 하나는 파일을 한 번 읽고 답하고, 나머지 둘은 바로 답한다 */
	private void answerFirstRun(Path source) {
		this.chatModel.answerToolCallsWhen("### C-01", "readFileLines", "{\"fileFullPath\":\"" + this.slash(source) + "\"}");
		this.chatModel.answerWhen("### C-01", verdict("R1"), verdict("R2"), verdict("R3"));
	}

	private static String verdict(String reason) {
		return "{\"id\":\"C-01\",\"verdict\":\"회귀만\",\"linkConfirmed\":\"확인 안 함\",\"reason\":\"" + reason + "\",\"evidence\":\"A.java:1\"}";
	}

	private Path source(String text) throws Exception {
		Path dir = Files.createDirectories(this.workDir.resolve("source"));
		Path file = dir.resolve("A.java");
		Files.writeString(file, text, StandardCharsets.UTF_8);
		return file;
	}

	private String slash(Path path) {
		return path.toString().replace("\\", "/");
	}

	/** 새 실행 하나로 후보 C-01을 세 번 판정하고, 판정 결과(saveEach)를 돌려줍니다. */
	private List<?> judge(String changeText) throws Exception {
		Files.createDirectories(this.workDir.resolve(NOW));
		Map<String, Object> revision = new LinkedHashMap<String, Object>();
		revision.put("sourceRoot", this.slash(this.workDir.resolve("source")));
		WorkflowStepper flow = this.stepper(WORKFLOW_ID, this.slash(this.workDir));
		flow.put("now", NOW).put("projectId", "myApp").put("projectRevision", revision);
		Map<String, Object> candidate = new LinkedHashMap<String, Object>();
		candidate.put("id", "C-01");
		candidate.put("title", "OrderController");
		candidate.put("confidence", "MEDIUM");
		candidate.put("brief", "### C-01 OrderController\n- 닿은 길: T-01 TABLE TB_ORDER\n");
		Map<String, Object> collected = new LinkedHashMap<String, Object>();
		collected.put("success", Boolean.TRUE);
		collected.put("candidates", List.of(candidate));
		collected.put("changeText", changeText);
		flow.put("impactCandidates", collected);
		flow.jumpTo("step165");
		flow.step("step165").step("step100");
		assertThat(flow.currentStepId()).as("step100 " + flow.errorMessage()).isEqualTo("step166");
		return (List<?>) flow.state("impactJudgeVotes");
	}

	private List<Object> verdictReasons(List<?> votes) {
		List<Object> reasons = new ArrayList<Object>();
		for (Object vote : votes) {
			Object result = ((Map<?, ?>) vote).get("result");
			reasons.add(result instanceof Map ? ((Map<?, ?>) result).get("reason") : result);
		}
		return reasons;
	}

}
