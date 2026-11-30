package net.dstone.ai.workflow.replay;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;

import net.dstone.ai.runtime.replay.ReplayService;
import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.runtime.tool.ToolExecutor;
import net.dstone.ai.runtime.workflow.execution.StepHistoryEntry;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * step 재현 테스트: 당시 IN/OUT을 읽을 수 있고, 재현해도 원본 파일과 실행 기록이 바뀌지 않는지 확인합니다.
 * </pre>
 */
class StepReplayTest extends WorkflowTestBase {

	@Autowired
	private ReplayService replayService;

	@Autowired
	private ToolExecutor toolExecutor;

	@Test
	void 파일을_고치는_step은_당시_내용의_사본에서만_다시_돈다(@TempDir Path dir) throws IOException {
		Path source = Files.writeString(dir.resolve("a.txt"), "hello\n", StandardCharsets.UTF_8);
		Path report = dir.resolve("report.md");
		WorkFlowExecution execution = this.run("sample-tool-edit-report", this.json("{\"reportPath\": \"" + slash(report) + "\", \"changes\": "
			+ "[{\"path\": \"" + slash(source) + "\", \"edits\": [{\"before\": \"hello\", \"after\": \"bye\"}]}]}"));
		assertThat(Files.readString(source)).isEqualTo("bye\n");
		// 뒤에 사람이 또 고쳤다고 칩니다. 재현은 이 내용을 건드리면 안 됩니다.
		Files.writeString(source, "later\n", StandardCharsets.UTF_8);
		Files.writeString(report, "later report", StandardCharsets.UTF_8);
		int historySize = this.history(execution).size();

		// forEach 반복 한 번
		StepHistoryEntry apply = this.entry(execution, "apply[0]");
		Map<String, Object> detail = this.replayService.detail(execution.executionId(), apply.stepId(), apply.executedAt().toString());
		Map<String, Object> record = map(detail.get("record"));
		assertThat(map(record.get("input")).get("filePath")).isEqualTo(slash(source));
		Map<String, Object> change = list(record.get("changes")).get(0);
		assertThat(change.get("before")).isEqualTo("hello\n");
		assertThat(change.get("after")).isEqualTo("bye\n");
		assertThat(list(record.get("trace")).get(0).get("name")).isEqualTo("editFileTexts");
		assertThat(map(detail.get("replay")).get("possible")).isEqualTo(Boolean.TRUE);

		Map<String, Object> result = this.replay(execution, apply);
		assertThat(result.get("success")).isEqualTo(Boolean.TRUE);
		Map<String, Object> replayed = list(result.get("changes")).get(0);
		assertThat(replayed.get("path")).isEqualTo(slash(source));
		assertThat(replayed.get("before")).isEqualTo("hello\n");
		assertThat(replayed.get("after")).isEqualTo("bye\n");
		assertThat(String.valueOf(result.get("output"))).contains(slash(source)).doesNotContain("/replay-");

		// 당시에 없던 파일을 만드는 step
		StepHistoryEntry write = this.entry(execution, "report");
		result = this.replay(execution, write);
		replayed = list(result.get("changes")).get(0);
		assertThat(replayed.get("status")).isEqualTo("created");
		assertThat(replayed.get("path")).isEqualTo(slash(report));

		assertThat(Files.readString(source)).isEqualTo("later\n");
		assertThat(Files.readString(report)).isEqualTo("later report");
		assertThat(this.history(execution)).hasSize(historySize);
	}

	@Test
	void Agent_step은_프롬프트와_Tool_호출이_남고_다시_돌릴_수_있다() {
		this.chatModel.answerToolCalls("getCurrentDateTime", "{}");
		this.chatModel.answer("처음 답");
		WorkFlowExecution execution = this.run("sample-agent-tool-calling", "지금 몇 시야?");
		if (this.chatModel.isLlmCall()) {
			return;
		}
		StepHistoryEntry ask = this.entry(execution, "ask");
		Map<String, Object> record = map(this.replayService.detail(execution.executionId(), ask.stepId(), ask.executedAt().toString()).get("record"));
		assertThat(list(record.get("trace"))).extracting("kind").containsExactly("prompt", "prompt", "tool");

		this.chatModel.answer("다시 답");
		Map<String, Object> result = this.replay(execution, ask);
		assertThat(result.get("output")).isEqualTo("다시 답");
		assertThat(list(result.get("trace"))).extracting("kind").containsExactly("prompt", "prompt");
		assertThat(this.history(execution)).hasSize(1);
	}

	@Test
	void Sub_Agent를_쓰는_step도_다시_돌_수_있고_JSON_답_지시문이_기록에_남는다() {
		if (this.chatModel.isLlmCall()) {
			return;
		}
		this.scriptDelegation();
		WorkFlowExecution execution = this.run("sample-agent-subagent-delegate", "이 SQL 좀 봐 줘: SELECT 1 FROM dual");
		StepHistoryEntry ask = this.entry(execution, "ask");

		this.scriptDelegation();
		Map<String, Object> result = this.replay(execution, ask);
		assertThat(result.get("success")).isEqualTo(Boolean.TRUE);
		List<Map<String, Object>> trace = list(result.get("trace"));
		Map<String, Object> delegated = trace.stream().filter(item -> "sample-structured-extract-agent".equals(item.get("name"))).findFirst().orElseThrow();
		assertThat(delegated.get("ok")).isEqualTo(Boolean.TRUE);
		assertThat(trace).anySatisfy(item -> {
			assertThat(item.get("agent")).isEqualTo("sample-structured-extract-agent");
			assertThat(item.get("role")).isEqualTo("user");
			assertThat(String.valueOf(item.get("text"))).contains("strictly follow this JSON Schema");
		});
	}

	/** 부모가 Sub Agent에게 한 번 맡기고, 그 답을 받아 마무리하는 LLM 답을 넣습니다. */
	private void scriptDelegation() {
		this.chatModel.answerToolCalls("sample-structured-extract-agent", "{\"input\": \"SELECT 1 FROM dual\"}");
		this.chatModel.answer("{\"sql\": \"SELECT 1 FROM dual\"}", "끝");
	}

	@Test
	void 재현이_열려_있지_않으면_어떤_Tool도_실행하지_않는다(@TempDir Path dir) {
		Path target = dir.resolve("x.txt");
		String answer = this.toolExecutor.call(null, new StepRef(StepRef.REPLAY_PREFIX + "none", "s"), "writeFile",
			"{\"filePath\": \"" + slash(target) + "\", \"fileContents\": \"x\"}");
		assertThat(answer).startsWith("실패");
		assertThat(target).doesNotExist();
	}

	private Map<String, Object> replay(WorkFlowExecution execution, StepHistoryEntry entry) {
		String id = String.valueOf(this.replayService.start(execution.executionId(), entry.stepId(), entry.executedAt().toString(), "tester").get("replayId"));
		for (int i = 0; i < 300; i++) {
			Map<String, Object> status = this.replayService.status(id);
			if (!"RUNNING".equals(status.get("status"))) {
				assertThat(status.get("status")).isEqualTo("DONE");
				this.replayService.discard(id);
				return map(status.get("result"));
			}
			try {
				Thread.sleep(100L);
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
		}
		throw new AssertionError("재현이 끝나지 않았습니다");
	}

	private StepHistoryEntry entry(WorkFlowExecution execution, String stepId) {
		for (StepHistoryEntry entry : this.history(execution)) {
			if (entry.stepId().equals(stepId)) {
				return entry;
			}
		}
		throw new AssertionError("진행 기록에 없습니다: " + stepId + " " + this.stepIds(execution));
	}

	private static String slash(Path path) {
		return path.toString().replace('\\', '/');
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> map(Object value) {
		return (Map<String, Object>) value;
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> list(Object value) {
		return (List<Map<String, Object>>) value;
	}

}
