package net.dstone.ai.workflow.execution;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;

import net.dstone.ai.api.dto.RewindPoint;
import net.dstone.ai.common.consts.Constants;
import net.dstone.ai.common.consts.WorkFlowExecutionStatus;
import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.runtime.workflow.file.WorkFlowFileBackups;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * 되감기 때 step이 쓴 파일을 쓰기 전 내용으로 되돌리는지 확인합니다(WorkFlowFileBackups).
 * Tool을 직접 부르지 않고, before/after 사이에서 시험이 파일을 고쳐 Tool이 한 일을 흉내 냅니다.
 * </pre>
 */
public class WorkFlowRewindRestoreTest extends WorkflowTestBase {

	@Autowired
	private WorkFlowFileBackups backups;

	@TempDir
	Path workDir;

	private final String executionId = "restore-" + UUID.randomUUID();

	@Test
	void 같은_step이_여러_번_써도_처음_내용으로_되돌리고_없던_파일은_지운다() throws Exception {
		File doc = this.write("doc.md", "처음");
		File ledger = this.workDir.resolve("list.json").toFile();

		this.call("writeFile", "{\"filePath\":\"" + path(doc) + "\"}", doc, "둘째");
		this.call("writeFile", "{\"filePath\":\"" + path(doc) + "\"}", doc, "셋째");
		// FileAccessRule 표에 없는 Tool도 @ReplaySafe(write) 선언으로 잡는다(인자가 두 개)
		WorkFlowFileBackups.Capture capture = this.before("syncDecisions", "{\"filePath\":\"" + path(doc) + "\",\"ledgerPath\":\"" + path(ledger) + "\"}");
		Files.writeString(ledger.toPath(), "[1]");
		this.backups.after(capture);

		WorkFlowFileBackups.Plan plan = this.backups.plan(this.executionId, 0);
		assertThat(plan.restore().keySet()).containsExactly(path(doc));
		assertThat(plan.delete()).containsExactly(path(ledger));
		assertThat(plan.problems()).isEmpty();

		assertThat(this.backups.restore(this.executionId, plan)).containsExactly(path(doc));
		assertThat(Files.readString(doc.toPath())).isEqualTo("처음");
	}

	@Test
	void 지운_파일은_다시_만들고_구간_밖에서_쓴_파일은_그대로_둔다() throws Exception {
		File gone = this.write("sub/gone.txt", "남아야 함");
		WorkFlowFileBackups.Capture capture = this.before("deleteFile", "{\"fileFullPath\":\"" + path(gone) + "\"}");
		Files.delete(gone.toPath());
		Files.delete(gone.getParentFile().toPath());
		this.backups.after(capture);

		// 구간이 1번째 줄부터면, 0번째 줄에서 쓴 것은 구간 밖이다
		assertThat(this.backups.plan(this.executionId, 1).restore()).isEmpty();

		this.backups.restore(this.executionId, this.backups.plan(this.executionId, 0));
		assertThat(Files.readString(gone.toPath())).isEqualTo("남아야 함");
	}

	@Test
	void 크기_상한을_넘는_파일과_쓴_뒤_다른_곳에서_바뀐_파일은_되돌리지_않고_이유를_알린다() throws Exception {
		File big = this.write("big.txt", "x".repeat(1048577));
		File edited = this.write("edited.txt", "처음");
		this.call("writeFile", "{\"filePath\":\"" + path(big) + "\"}", big, "작게");
		this.call("writeFile", "{\"filePath\":\"" + path(edited) + "\"}", edited, "step이 씀");
		Files.writeString(edited.toPath(), "사람이 다시 고침");

		WorkFlowFileBackups.Plan plan = this.backups.plan(this.executionId, 0);

		assertThat(plan.restore()).isEmpty();
		assertThat(plan.problems().get(path(big))).contains("파일이 커서");
		assertThat(plan.problems().get(path(edited))).contains("다른 곳에서 바뀌었습니다");
	}

	@Test
	void 폴더를_쓰는_Tool은_달라진_파일만_되돌리고_범위를_말하는_폴더는_통째로_담지_않는다() throws Exception {
		File changed = this.write("to/changed.txt", "처음");
		File same = this.write("to/same.txt", "그대로");
		File added = this.workDir.resolve("to/new/added.txt").toFile();
		WorkFlowFileBackups.Capture capture = this.before("copyFiles", "{\"fromDir\":\"/none\",\"toDir\":\"" + path(this.workDir.resolve("to").toFile()) + "\"}");
		Files.writeString(changed.toPath(), "바뀜");
		added.getParentFile().mkdirs();
		Files.writeString(added.toPath(), "새 파일");
		this.backups.after(capture);

		WorkFlowFileBackups.Plan plan = this.backups.plan(this.executionId, 0);
		assertThat(plan.restore().keySet()).containsExactly(path(changed));
		assertThat(plan.delete()).containsExactly(path(added));
		assertThat(plan.unchanged()).doesNotContain(path(same));

		// deleteWorkFile은 baseDir도 쓰기 인자지만, 지울 파일만 담는다
		capture = this.before("deleteWorkFile", "{\"baseDir\":\"" + path(this.workDir.toFile()) + "\",\"fileFullPath\":\"" + path(same) + "\"}");
		Files.writeString(changed.toPath(), "이 호출과 상관없는 변화");
		Files.delete(same.toPath());
		this.backups.after(capture);
		assertThat(this.backups.plan(this.executionId, 0).restore().keySet()).contains(path(same));
		assertThat(this.backups.plan(this.executionId, 0).problems().keySet()).containsExactly(path(changed));
	}

	@Test
	void 재현_실행과_Workflow_밖의_호출은_담지_않는다() throws Exception {
		File doc = this.write("doc.md", "처음");
		String input = "{\"filePath\":\"" + path(doc) + "\"}";
		assertThat(this.backups.before(null, "writeFile", input)).isNull();
		assertThat(this.backups.before(new StepRef(StepRef.REPLAY_PREFIX + "1", "s"), "writeFile", input)).isNull();
		assertThat(this.backups.before(new StepRef(this.executionId, "s"), "readFile", "{\"fileFullPath\":\"" + path(doc) + "\"}")).isNull();
	}

	@Test
	void 되감으면_고친_원본이_되돌아가고_미리보기에_보인다() throws Exception {
		File source = this.write("a.txt", "hello world\n");
		File other = this.write("b.txt", "hello world\n");
		File report = this.workDir.resolve("run1/report.md").toFile();
		File report2 = this.workDir.resolve("run2/report.md").toFile();
		WorkFlowExecution done = this.run("sample-tool-edit-report", this.json(editReportInput(source, report)));
		assertThat(done.status()).isEqualTo(WorkFlowExecutionStatus.DONE);
		assertThat(Files.readString(source.toPath())).isNotEqualTo("hello world\n");

		RewindPoint point = this.workFlowExecutionService.rewindPoint(done, "apply");
		assertThat(point.restoredFiles()).containsExactly(path(source));
		assertThat(point.deleteFiles()).containsExactly(path(report));
		assertThat(point.keptFiles()).isEmpty();

		// 다시 돌 때는 다른 파일을 고치게 해서, 되돌린 원본이 다시 바뀌지 않게 합니다.
		WorkFlowExecution stored = this.workFlowExecutionStore.find(done.executionId());
		stored.context().put(Constants.WorkFlow.Context.INPUT, this.json(editReportInput(other, report2)));
		this.workFlowExecutionStore.update(stored);
		this.workFlowExecutionService.rewind(done.executionId(), "apply", false);
		WorkFlowExecution again = this.awaitFinished(done.executionId());

		assertThat(again.status()).isEqualTo(WorkFlowExecutionStatus.DONE);
		assertThat(Files.readString(source.toPath())).isEqualTo("hello world\n");
		assertThat(report).doesNotExist();
		assertThat(report2).isFile();
		// 되돌린 것의 기록은 지워져, 같은 자리로 다시 되감아도 예전 것을 보지 않습니다.
		assertThat(this.workFlowExecutionService.rewindPoint(again, "apply").restoredFiles()).doesNotContain(path(source));
	}

	private static String editReportInput(File source, File report) {
		return "{\"reportPath\": \"" + path(report) + "\", \"changes\": [{\"path\": \"" + path(source)
			+ "\", \"edits\": [{\"append\": true, \"after\": \"끝\"}]}]}";
	}

	private WorkFlowFileBackups.Capture before(String tool, String input) {
		return this.backups.before(new StepRef(this.executionId, "step01"), tool, input);
	}

	private void call(String tool, String input, File file, String content) throws Exception {
		WorkFlowFileBackups.Capture capture = this.before(tool, input);
		Files.writeString(file.toPath(), content);
		this.backups.after(capture);
	}

	private File write(String name, String content) throws Exception {
		File file = this.workDir.resolve(name).toFile();
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
		return file;
	}

	private static String path(File file) {
		return file.getPath().replace('\\', '/');
	}

}
