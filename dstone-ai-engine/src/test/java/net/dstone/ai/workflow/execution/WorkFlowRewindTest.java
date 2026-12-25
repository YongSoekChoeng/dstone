package net.dstone.ai.workflow.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.server.ResponseStatusException;

import net.dstone.ai.api.dto.RewindPoint;
import net.dstone.ai.common.consts.Constants;
import net.dstone.ai.common.consts.WorkFlowExecutionStatus;
import net.dstone.ai.runtime.definitionset.DefinitionSet;
import net.dstone.ai.runtime.definitionset.DefinitionSets;
import net.dstone.ai.runtime.workflow.execution.WorkFlowContext;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.runtime.workflow.file.WorkFlowFileEntry;
import net.dstone.ai.runtime.workflow.file.WorkFlowFileStore;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * 실행을 지난 step으로 되돌려 다시 돌리는 기능(rewind)을 확인합니다.
 * LLM 없이 도는 sample-tool-chain-basic(validate → now)을 씁니다.
 * </pre>
 */
public class WorkFlowRewindTest extends WorkflowTestBase {

	private static final String TOOL_WORKFLOW = "sample-tool-chain-basic";
	/** 원래 있던 파일을 고치고(apply) 보고서를 새로 만드는(report) Workflow입니다. */
	private static final String EDIT_REPORT = "sample-tool-edit-report";

	@Autowired
	private WorkFlowFileStore workFlowFileStore;

	@Autowired
	private DefinitionSets definitionSets;

	@TempDir
	Path workDir;

	/** 비동기로 다시 돈 실행이 QUEUED/RUNNING을 벗어날 때까지 기다립니다. */
	private WorkFlowExecution await(String executionId) throws InterruptedException {
		return this.awaitFinished(executionId);
	}

	/** 저장된 실행의 input을 바꿔 둡니다. 다시 돌 때 경로가 달라지게 하려고 씁니다. */
	private void changeInput(WorkFlowExecution execution, Object input) {
		WorkFlowExecution stored = this.workFlowExecutionStore.find(execution.executionId());
		stored.context().put(Constants.WorkFlow.Context.INPUT, input);
		this.workFlowExecutionStore.update(stored);
	}

	@Test
	void 끝난_실행도_지난_step부터_다시_돌린다() throws Exception {
		WorkFlowExecution done = this.run(TOOL_WORKFLOW, "SELECT 1 FROM dual");
		assertThat(done.status()).isEqualTo(WorkFlowExecutionStatus.DONE);

		RewindPoint point = this.workFlowExecutionService.rewindPoint(done, "validate");
		assertThat(point.rewindable()).isTrue();
		assertThat(point.steps()).containsExactly("validate", "now");
		assertThat(point.savedNames()).containsExactly("validation", "checkedAt");
		assertThat(point.warnings()).anyMatch(new java.util.function.Predicate<String>() {
			@Override
			public boolean test(String warning) {
				return warning.contains("validation, checkedAt");
			}
		});
		assertThat(this.workFlowExecutionService.rewindPoint(done, "now").savedNames()).containsExactly("checkedAt");

		WorkFlowExecution rewound = this.workFlowExecutionService.rewind(done.executionId(), "now", false);
		assertThat(rewound.status()).isEqualTo(WorkFlowExecutionStatus.QUEUED);
		assertThat(rewound.output()).isNull();
		WorkFlowExecution again = this.await(done.executionId());

		assertThat(again.status()).isEqualTo(WorkFlowExecutionStatus.DONE);
		assertThat(this.stepIds(again)).containsExactly("validate", "now", "now");
		// 되감기로 다시 돈 step은 앞 step이 아니라 되감기에서 왔다고 남는다
		assertThat(this.history(again).get(2).arrivedVia()).isEqualTo("rewind");
		assertThat(this.history(again).get(2).arrivedFrom()).isNull();
		assertThat(again.output()).isNotNull();
	}

	@Test
	void clearState면_그_구간에서_저장한_값을_지우고_시작한다() throws Exception {
		WorkFlowExecution done = this.run(TOOL_WORKFLOW, "SELECT 1 FROM dual");
		// 이번에는 validate에서 실패해 now까지 가지 않게 합니다.
		this.changeInput(done, "SELEC 1 FROM dual");

		this.workFlowExecutionService.rewind(done.executionId(), "validate", true);
		WorkFlowExecution failed = this.await(done.executionId());

		assertThat(failed.status()).isEqualTo(WorkFlowExecutionStatus.FAILED);
		assertThat(WorkFlowContext.state(failed.context())).containsKey("validation").doesNotContainKey("checkedAt");
	}

	@Test
	void clearState가_아니면_예전_값이_남는다() throws Exception {
		WorkFlowExecution done = this.run(TOOL_WORKFLOW, "SELECT 1 FROM dual");
		this.changeInput(done, "SELEC 1 FROM dual");

		this.workFlowExecutionService.rewind(done.executionId(), "validate", false);
		WorkFlowExecution failed = this.await(done.executionId());

		assertThat(failed.status()).isEqualTo(WorkFlowExecutionStatus.FAILED);
		assertThat(WorkFlowContext.state(failed.context())).containsKey("checkedAt");
	}

	@Test
	void 기록에_없는_step이나_없는_step으로는_되돌리지_않는다() {
		WorkFlowExecution failed = this.run(TOOL_WORKFLOW, "SELEC 1 FROM dual");

		RewindPoint notRun = this.workFlowExecutionService.rewindPoint(failed, "now");
		assertThat(notRun.rewindable()).isFalse();
		assertThat(notRun.problem()).contains("기록에 없습니다");
		assertThatThrownBy(new org.assertj.core.api.ThrowableAssert.ThrowingCallable() {
			@Override
			public void call() {
				WorkFlowRewindTest.this.workFlowExecutionService.rewind(failed.executionId(), "now", true);
			}
		}).isInstanceOf(ResponseStatusException.class);
		assertThat(this.workFlowExecutionStore.find(failed.executionId()).status()).isEqualTo(WorkFlowExecutionStatus.FAILED);
	}

	@Test
	void 돌고_있는_실행은_되돌리지_않는다() {
		WorkFlowExecution first = this.workFlowExecutor.run(this.workFlowRegistry.resolve(TOOL_WORKFLOW, null), this.startOnly(), 1);
		assertThat(first.status()).isEqualTo(WorkFlowExecutionStatus.RUNNING);

		assertThat(this.workFlowExecutionService.rewindPoint(first, "validate").problem()).contains("돌고 있는");
	}

	@Test
	void 되돌리면_구간의_step이_새로_만든_파일과_빈_폴더를_지우고_고친_파일은_되돌린다() throws Exception {
		File source = this.workDir.resolve("a.txt").toFile();
		Files.write(source.toPath(), "hello world\n".getBytes(StandardCharsets.UTF_8));
		File reportDir = this.workDir.resolve("run1/out").toFile();
		File report = new File(reportDir, "report.md");
		File report2 = this.workDir.resolve("run2/report.md").toFile();

		WorkFlowExecution done = this.run(EDIT_REPORT, this.json(this.editReportInput(source, report)));
		assertThat(done.status()).isEqualTo(WorkFlowExecutionStatus.DONE);
		assertThat(report).isFile();

		RewindPoint point = this.workFlowExecutionService.rewindPoint(done, "apply");
		assertThat(point.deleteFiles()).containsExactly(path(report));
		// 고친 원본은 쓰기 전 내용으로 되돌립니다(WorkFlowRewindRestoreTest).
		assertThat(point.restoredFiles()).containsExactly(path(source));
		assertThat(point.keptFiles()).isEmpty();

		// 다시 돌 때는 다른 곳에 보고서를 쓰게 해서, 지운 파일이 다시 생기지 않게 합니다.
		this.changeInput(done, this.json(this.editReportInput(source, report2)));
		this.workFlowExecutionService.rewind(done.executionId(), "apply", false);
		WorkFlowExecution again = this.await(done.executionId());

		assertThat(again.status()).isEqualTo(WorkFlowExecutionStatus.DONE);
		assertThat(report).doesNotExist();
		assertThat(this.workDir.resolve("run1").toFile()).doesNotExist();
		assertThat(source).isFile();
		assertThat(report2).isFile();
		// 되돌린 구간의 예전 기록은 지워지고, 다시 돈 step의 기록만 남습니다.
		List<String> paths = new ArrayList<>();
		for (WorkFlowFileEntry entry : this.workFlowFileStore.list(done.executionId())) {
			paths.add(entry.path());
		}
		assertThat(paths).contains(path(report2)).doesNotContain(path(report));
	}

	@Test
	void 지금_기다리는_승인으로_되돌리면_그_승인만_구간이고_앞서_돈_step의_파일_기록은_남는다() throws Exception {
		// stamp -> choose(대기) -> "다시" -> stamp -> choose(대기). 기록은 stamp, choose, stamp 순이고 지금 choose에서 기다립니다.
		WorkFlowExecution first = this.run("sample-approval-routes-loop", "되감기");
		assertThat(first.status()).isEqualTo(WorkFlowExecutionStatus.WAITING_APPROVAL);
		WorkFlowExecution waiting = this.decide(first, "다시", null);
		assertThat(waiting.status()).isEqualTo(WorkFlowExecutionStatus.WAITING_APPROVAL);
		assertThat(this.stepIds(waiting)).containsExactly("stamp", "choose", "stamp");

		// 두 번째 stamp(답한 뒤에 돈 step)가 쓴 문서의 기록
		String doc = path(this.workDir.resolve("doc.md").toFile());
		this.workFlowFileStore.record(waiting.executionId(), "stamp", doc, "WRITE", true);

		RewindPoint point = this.workFlowExecutionService.rewindPoint(waiting, "choose");
		assertThat(point.rewindable()).isTrue();
		assertThat(point.steps()).containsExactly("choose");

		this.workFlowExecutionService.rewind(waiting.executionId(), "choose", false);
		WorkFlowExecution again = this.await(waiting.executionId());
		assertThat(again.status()).isEqualTo(WorkFlowExecutionStatus.WAITING_APPROVAL);
		List<String> paths = new ArrayList<>();
		for (WorkFlowFileEntry entry : this.workFlowFileStore.list(waiting.executionId())) {
			paths.add(entry.path());
		}
		assertThat(paths).contains(doc);
	}

	@Test
	void clearState여도_앞_step이_저장한_이름은_지우지_않는다() throws Exception {
		// 기록은 stamp, choose, stamp 순입니다. 두 번째 stamp부터 되돌려도 stampedAt, choice는 앞 회차에서 이미 있던 값입니다.
		WorkFlowExecution first = this.run("sample-approval-routes-loop", "되감기");
		WorkFlowExecution waiting = this.decide(first, "다시", null);
		assertThat(this.stepIds(waiting)).containsExactly("stamp", "choose", "stamp");

		RewindPoint point = this.workFlowExecutionService.rewindPoint(waiting, "stamp");
		assertThat(point.savedNames()).isEmpty();
		assertThat(point.warnings()).anyMatch(containing("앞 step도 저장한 값은 지우지 않습니다"));

		this.workFlowExecutionService.rewind(waiting.executionId(), "stamp", true);
		WorkFlowExecution again = this.await(waiting.executionId());
		assertThat(WorkFlowContext.state(again.context())).containsKeys("stampedAt", "choice");
	}

	@Test
	void 되감으면_구간_안의_승인_의견은_빠지고_구간_앞의_것은_남는다() throws Exception {
		// stamp -> choose("다시", 첫 의견) -> stamp -> choose("다시", 둘째 의견) -> stamp -> choose(대기)
		WorkFlowExecution first = this.run("sample-approval-routes-loop", "되감기");
		WorkFlowExecution second = this.decide(first, "다시", "첫 의견");
		WorkFlowExecution third = this.decide(second, "다시", "둘째 의견");
		assertThat(this.stepIds(third)).containsExactly("stamp", "choose", "stamp", "choose", "stamp");

		RewindPoint point = this.workFlowExecutionService.rewindPoint(third, "choose");
		assertThat(point.droppedDecisions()).isEmpty();
		point = this.workFlowExecutionService.rewindPoint(third, "stamp");
		assertThat(point.droppedDecisions()).isEmpty();

		// 두 번째 stamp부터 되감으려면 실행을 끝낸 뒤 봅니다. 대기 중인 choose가 아닌 답한 choose 구간입니다.
		WorkFlowExecution done = this.decide(third, "완료", "끝");
		point = this.workFlowExecutionService.rewindPoint(done, "stamp");
		assertThat(point.droppedDecisions()).hasSize(1);
		assertThat(point.droppedDecisions().get(0)).contains("완료");
		assertThat(point.warnings()).anyMatch(containing("승인 결정 1건"));

		this.workFlowExecutionService.rewind(done.executionId(), "stamp", false);
		WorkFlowExecution again = this.await(done.executionId());
		List<Map<String, Object>> decisions = WorkFlowContext.decisions(again.context());
		assertThat(decisions).extracting("comment").containsExactly("첫 의견", "둘째 의견");
		assertThat(decisions.get(0).get("historyIndex")).isEqualTo(Integer.valueOf(1));
	}

	@Test
	void 구간_앞의_반복이_만든_파일은_같은_step이_썼어도_지우지_않는다() throws Exception {
		WorkFlowExecution done = this.run(TOOL_WORKFLOW, "SELECT 1 FROM dual");
		String id = done.executionId();
		// validate가 끝난 때가 "now" 되감기 구간의 시작입니다.
		Instant since = this.history(done).get(0).executedAt();
		File early = this.touch("early.txt");     // 구간 앞 반복이 만든 뒤, 구간 안에서 다시 고친 파일
		File earlyOnly = this.touch("early-only.txt");   // 구간 앞 반복이 만들고 구간 안에서는 건드리지 않은 파일
		File inRange = this.touch("in-range.txt"); // 구간 안에서 처음 만든 파일
		this.workFlowFileStore.record(id, "now", path(early), "WRITE", true, since.minusSeconds(3600));
		this.workFlowFileStore.record(id, "now", path(early), "WRITE", false, since.plusSeconds(1));
		this.workFlowFileStore.record(id, "now", path(earlyOnly), "WRITE", true, since.minusSeconds(7200));
		this.workFlowFileStore.record(id, "now", path(inRange), "WRITE", true, since.plusSeconds(2));

		RewindPoint point = this.workFlowExecutionService.rewindPoint(done, "now");
		assertThat(point.since()).isEqualTo(since);
		assertThat(point.deleteFiles()).containsExactly(path(inRange));
		assertThat(point.keptFiles()).containsExactly(path(early));

		this.workFlowExecutionService.rewind(id, "now", false);
		this.await(id);

		assertThat(inRange).doesNotExist();
		assertThat(early).isFile();
		assertThat(earlyOnly).isFile();
		// 구간 안에서 처음 만든 파일의 기록만 지우고, 구간 앞에서 만든 파일의 기록은 다음 되감기를 위해 남깁니다.
		List<String> paths = new ArrayList<>();
		for (WorkFlowFileEntry entry : this.workFlowFileStore.list(id)) {
			paths.add(entry.path());
		}
		assertThat(paths).contains(path(early), path(earlyOnly)).doesNotContain(path(inRange));
	}

	@Test
	void clearState가_아니어도_구간_step의_횟수_한도는_처음부터_다시_센다() throws Exception {
		WorkFlowExecution done = this.run(TOOL_WORKFLOW, "SELECT 1 FROM dual");
		WorkFlowExecution stored = this.workFlowExecutionStore.find(done.executionId());
		java.util.Map<String, Object> limits = new java.util.LinkedHashMap<String, Object>();
		limits.put("now", java.util.Map.of("count", 1));
		limits.put("validate", java.util.Map.of("count", 1));
		stored.context().put(Constants.WorkFlow.Context.LIMITS, limits);
		this.workFlowExecutionStore.update(stored);

		this.workFlowExecutionService.rewind(done.executionId(), "now", false);
		WorkFlowExecution again = this.await(done.executionId());

		Object after = again.context().get(Constants.WorkFlow.Context.LIMITS);
		assertThat(after).isInstanceOf(java.util.Map.class);
		java.util.Set<?> keys = ((java.util.Map<?, ?>) after).keySet();
		assertThat(keys.contains("validate")).isTrue();
		assertThat(keys.contains("now")).isFalse();
	}

	@Test
	void 지금_정의가_바뀌어도_기본_되감기와_재개는_시작할_때의_묶음이다() throws Exception {
		DefinitionSet before = this.definitionSets.current();
		WorkFlowExecution done = this.run(TOOL_WORKFLOW, "SELECT 1 FROM dual");
		WorkFlowExecution failed = this.run(TOOL_WORKFLOW, "SELEC 1 FROM dual");
		try {
			this.definitionSets.publish(this.changedToolChain(addedStep()));

			assertThat(this.workFlowExecutionService.rewindPoint(done, "now").warnings()).contains("이 실행은 시작할 때의 정의(1.0.0)로 돕니다. 지금 정의는 1.1.0입니다.");
			this.workFlowExecutionService.rewind(done.executionId(), "now", false);
			WorkFlowExecution again = this.await(done.executionId());
			assertThat(again.definitionSetId()).isEqualTo(before.id());
			assertThat(this.stepIds(again)).containsExactly("validate", "now", "now");

			this.workFlowExecutionService.resume(failed.executionId());
			assertThat(this.await(failed.executionId()).definitionSetId()).isEqualTo(before.id());
		} finally {
			this.definitionSets.publish(before);
		}
	}

	@Test
	void 지금_정의로_다시_시작하면_묶음과_버전이_바뀌고_새_step이_돈다() throws Exception {
		DefinitionSet before = this.definitionSets.current();
		WorkFlowExecution done = this.run(TOOL_WORKFLOW, "SELECT 1 FROM dual");
		try {
			DefinitionSet changed = this.changedToolChain(addedStep());
			this.definitionSets.publish(changed);
			assertThat(this.workFlowExecutionService.definitionState(done).definitionLatest()).isFalse();

			RewindPoint point = this.workFlowExecutionService.rewindPoint(done, "now", true);
			assertThat(point.rewindable()).isTrue();
			assertThat(point.warnings()).anyMatch(containing("checkedAgain"));

			this.workFlowExecutionService.rewind(done.executionId(), "now", false, true);
			WorkFlowExecution again = this.await(done.executionId());

			assertThat(again.status()).isEqualTo(WorkFlowExecutionStatus.DONE);
			assertThat(again.definitionSetId()).isEqualTo(changed.id());
			assertThat(WorkFlowContext.definitionVersion(again.context())).isEqualTo("1.1.0");
			assertThat(this.stepIds(again)).containsExactly("validate", "now", "now", "again");
			assertThat(this.workFlowExecutionService.definitionState(again).definitionLatest()).isTrue();
		} finally {
			this.definitionSets.publish(before);
		}
	}

	@Test
	void 지금_정의에_없는_step으로는_다시_시작하지_않는다() {
		DefinitionSet before = this.definitionSets.current();
		WorkFlowExecution done = this.run(TOOL_WORKFLOW, "SELECT 1 FROM dual");
		try {
			Map<String, String> renamed = new HashMap<String, String>();
			renamed.put("next: now", "next: later");
			renamed.put("  - id: now", "  - id: later");
			this.definitionSets.publish(this.changedToolChain(renamed));

			assertThat(this.workFlowExecutionService.rewindPoint(done, "now", true).problem()).contains("지금 정의에 없어");
			assertThatThrownBy(new org.assertj.core.api.ThrowableAssert.ThrowingCallable() {
				@Override
				public void call() {
					WorkFlowRewindTest.this.workFlowExecutionService.rewind(done.executionId(), "now", true, true);
				}
			}).isInstanceOf(ResponseStatusException.class);
			WorkFlowExecution stored = this.workFlowExecutionStore.find(done.executionId());
			assertThat(stored.status()).isEqualTo(WorkFlowExecutionStatus.DONE);
			assertThat(stored.definitionSetId()).isEqualTo(before.id());
			assertThat(WorkFlowContext.state(stored.context())).containsKeys("validation", "checkedAt");
		} finally {
			this.definitionSets.publish(before);
		}
	}

	/** now 뒤에 step 하나(again)를 더하고 버전을 올리는 고침입니다. */
	private static Map<String, String> addedStep() {
		Map<String, String> edits = new LinkedHashMap<String, String>();
		edits.put("    save: checkedAt\n    next: END", "    save: checkedAt\n    next: again");
		edits.put("  checkedAt:  now step의 결과", "  checkedAt:  now step의 결과\n  checkedAgain: again step의 결과");
		edits.put("steps:\n", "steps:\n\n  - id: again\n    type: TOOL\n    tool: getCurrentDateTime\n    save: checkedAgain\n    next: END\n    onFailure: FAIL\n");
		return edits;
	}

	/** sample-tool-chain-basic을 고쳐 버전 1.1.0인 묶음을 만듭니다(파일은 건드리지 않습니다). */
	private DefinitionSet changedToolChain(Map<String, String> edits) {
		String path = "workflows/sample/sample-tool-chain-basic.yml";
		String text = this.definitionSets.current().files().get(path).replace("\r\n", "\n").replace("version: 1.0.0", "version: 1.1.0");
		for (Map.Entry<String, String> edit : edits.entrySet()) {
			assertThat(text).contains(edit.getKey());
			text = text.replace(edit.getKey(), edit.getValue());
		}
		Map<String, String> changes = new HashMap<String, String>();
		changes.put(path, text);
		return this.definitionSets.build(changes, "DESIGNER", "되감기 시험");
	}

	private static java.util.function.Predicate<String> containing(final String part) {
		return new java.util.function.Predicate<String>() {
			@Override
			public boolean test(String text) {
				return text.contains(part);
			}
		};
	}

	private File touch(String name) throws Exception {
		File file = this.workDir.resolve(name).toFile();
		Files.write(file.toPath(), "x".getBytes(StandardCharsets.UTF_8));
		return file;
	}

	private String editReportInput(File source, File report) {
		return "{\"reportPath\": \"" + path(report) + "\", \"changes\": [{\"path\": \"" + path(source)
			+ "\", \"edits\": [{\"append\": true, \"after\": \"끝\"}]}]}";
	}

	private static String path(File file) {
		return file.getAbsolutePath().replace('\\', '/');
	}

	/** 새 실행을 저장만 하고 돌리지는 않습니다. */
	private WorkFlowExecution startOnly() {
		String version = this.workFlowRegistry.resolve(TOOL_WORKFLOW, null).version();
		WorkFlowExecution execution = WorkFlowExecution.start(java.util.UUID.randomUUID().toString(), TOOL_WORKFLOW, null, "test-rewind",
			WorkFlowContext.create("SELECT 1 FROM dual", TOOL_WORKFLOW, version));
		this.workFlowExecutionStore.insert(execution);
		return execution;
	}

}
