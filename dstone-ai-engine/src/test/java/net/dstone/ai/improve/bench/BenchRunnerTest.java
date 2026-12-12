package net.dstone.ai.improve.bench;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import net.dstone.ai.api.dto.PendingApproval;
import net.dstone.ai.api.service.WorkFlowExecutionService;
import net.dstone.ai.common.consts.WorkFlowExecutionStatus;
import net.dstone.ai.common.project.ProjectBuildService;
import net.dstone.ai.runtime.definitionset.DefinitionSet;
import net.dstone.ai.runtime.definitionset.DefinitionSets;
import net.dstone.ai.runtime.metrics.ExecutionMetricStore;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.runtime.workflow.file.WorkFlowFileEntry;
import net.dstone.ai.runtime.workflow.file.WorkFlowFileStore;

/** 반복 평가 실행기(BenchRunner)를 목으로 시험합니다: 도우미 함수와 한 평가의 흐름. */
class BenchRunnerTest {

	@TempDir
	Path dir;

	private BenchRunner runner;
	private BenchStore store;
	private BenchRunStore runStore;
	private BenchScorer scorer;
	private EvalDb evalDb;
	private WorkFlowExecutionService service;
	private WorkFlowFileStore fileStore;
	private Map<String, Object> project;

	private static WorkFlowExecution execution(WorkFlowExecutionStatus status) {
		return new WorkFlowExecution("E1", "wf", "c", "s", status, 0, new HashMap<String, Object>(), null, null, Instant.now(), Instant.now().plusSeconds(5), null, "set1");
	}

	private static Map<String, Object> row(String taskId, int round, String status) {
		Map<String, Object> row = new HashMap<String, Object>();
		row.put("runId", "R1");
		row.put("taskId", taskId);
		row.put("round", Integer.valueOf(round));
		row.put("status", status);
		return row;
	}

	private static Map<String, Object> policy(String step, int visit, String route, String action) {
		Map<String, Object> p = new HashMap<String, Object>();
		p.put("taskId", "*");
		p.put("stepId", step);
		p.put("visit", Integer.valueOf(visit));
		p.put("route", route);
		p.put("actionJson", action);
		return p;
	}

	private PendingApproval pending(String step, String... routes) {
		PendingApproval pending = mock(PendingApproval.class);
		when(pending.stepId()).thenReturn(step);
		when(pending.routes()).thenReturn(Arrays.asList(routes));
		return pending;
	}

	@BeforeEach
	void setUp() {
		this.runner = new BenchRunner();
		this.store = mock(BenchStore.class);
		this.runStore = mock(BenchRunStore.class);
		this.scorer = mock(BenchScorer.class);
		this.evalDb = mock(EvalDb.class);
		this.service = mock(WorkFlowExecutionService.class);
		this.fileStore = mock(WorkFlowFileStore.class);
		ProjectBuildService build = mock(ProjectBuildService.class);
		when(build.workRoot()).thenReturn(this.dir.toFile());
		ReflectionTestUtils.setField(this.runner, "store", this.store);
		ReflectionTestUtils.setField(this.runner, "runStore", this.runStore);
		ReflectionTestUtils.setField(this.runner, "scorer", this.scorer);
		ReflectionTestUtils.setField(this.runner, "evalDb", this.evalDb);
		ReflectionTestUtils.setField(this.runner, "executionService", this.service);
		ReflectionTestUtils.setField(this.runner, "fileStore", this.fileStore);
		ReflectionTestUtils.setField(this.runner, "metricStore", mock(ExecutionMetricStore.class));
		ReflectionTestUtils.setField(this.runner, "projectBuildService", build);
		ReflectionTestUtils.setField(this.runner, "definitionSets", mock(DefinitionSets.class));
		ReflectionTestUtils.setField(this.runner, "pollMillisOverride", Long.valueOf(1L));
		ReflectionTestUtils.setField(this.runner, "roundTimeoutMinutes", Integer.valueOf(240));

		this.project = new HashMap<String, Object>();
		this.project.put("projectId", "app");
		this.project.put("baseRevision", "r1");
		this.project.put("evalDbConfirmedBy", "admin");
		this.project.put("overlayPattern", "*/dev-resources");
		Map<String, Object> run = new HashMap<String, Object>();
		run.put("runId", "R1");
		run.put("purpose", "BASELINE");
		run.put("definitionSetId", "set1");
		when(this.runStore.run("R1")).thenReturn(run);
		when(this.runStore.transition("R1", "QUEUED", "RUNNING", null)).thenReturn(true);
		Map<String, Object> task = new HashMap<String, Object>();
		task.put("taskId", "T1");
		task.put("projectId", "app");
		task.put("workflowId", "wf");
		task.put("requestText", "목록을 만들어 주세요");
		when(this.store.task("T1")).thenReturn(task);
		when(this.store.task("T2")).thenReturn(task);
		when(this.store.project("app")).thenReturn(this.project);
		when(this.service.submitAsync(eq("set1"), eq("wf"), anyString(), anyString(), any(), eq("engine-bench"))).thenReturn("E1");
		when(this.scorer.score(any(), anyString(), anyString(), org.mockito.ArgumentMatchers.anyInt(), any(), any(), any(), any())).thenReturn(new BenchScorer.Summary());
	}

	private List<Map<String, Object>> rows(Map<String, Object>... rows) {
		return new ArrayList<Map<String, Object>>(Arrays.asList(rows));
	}

	@Test
	@SuppressWarnings("unchecked")
	void 승인_정책대로_결정하고_채점해_끝낸다() throws Exception {
		when(this.runStore.runTasks("R1")).thenReturn(this.rows(row("T1", 1, "WAITING")));
		when(this.service.find("E1")).thenReturn(execution(WorkFlowExecutionStatus.WAITING_APPROVAL), execution(WorkFlowExecutionStatus.DONE));
		PendingApproval pending = this.pending("step05", "APPROVED", "REJECTED");
		when(this.service.pendingApproval(any())).thenReturn(pending);
		List<Map<String, Object>> policies = new ArrayList<Map<String, Object>>();
		policies.add(policy("step05", 1, "APPROVED", null));
		when(this.store.policies("wf")).thenReturn(policies);

		this.runner.execute("R1");

		verify(this.evalDb).reset(this.project);
		verify(this.service).decide(eq("E1"), eq("APPROVED"), any(), eq("engine-bench"), any());
		verify(this.scorer).score(eq(this.project), eq("R1"), eq("T1"), eq(1), any(), any(), any(), any());
		verify(this.runStore).transition("R1", "RUNNING", "DONE", null);
		ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
		verify(this.runStore, org.mockito.Mockito.atLeastOnce()).updateRunTask(eq("R1"), eq("T1"), eq(1), captor.capture());
		List<Map<String, Object>> all = captor.getAllValues();
		assertThat(all.get(all.size() - 1).get("status")).isEqualTo("DONE");
		boolean scoring = false;
		for (Map<String, Object> change : all) {
			scoring = scoring || "SCORING".equals(change.get("status"));
		}
		assertThat(scoring).isTrue();
		File request = new File(this.dir.toFile(), "bench/R1/T1/1/00.request.md");
		String text = Files.readString(request.toPath());
		assertThat(text).startsWith("목록을 만들어 주세요").contains("## 프로젝트ID\napp").contains("## 프로젝트리비전\nr1");
	}

	@Test
	void 정책이_없으면_POLICY_MISS로_멈추고_결정하지_않는다() {
		when(this.runStore.runTasks("R1")).thenReturn(this.rows(row("T1", 1, "WAITING")));
		when(this.service.find("E1")).thenReturn(execution(WorkFlowExecutionStatus.WAITING_APPROVAL));
		PendingApproval pending = this.pending("step05", "APPROVED");
		when(this.service.pendingApproval(any())).thenReturn(pending);
		when(this.store.policies("wf")).thenReturn(new ArrayList<Map<String, Object>>());

		this.runner.execute("R1");

		verify(this.service, never()).decide(any(), any(), any(), any(), any());
		verify(this.scorer, never()).score(any(), any(), any(), org.mockito.ArgumentMatchers.anyInt(), any(), any(), any(), any());
		ArgumentCaptor<Map<String, Object>> captor = mapCaptor();
		verify(this.runStore, org.mockito.Mockito.atLeastOnce()).updateRunTask(eq("R1"), eq("T1"), eq(1), captor.capture());
		Map<String, Object> last = captor.getAllValues().get(captor.getAllValues().size() - 1);
		assertThat(last.get("status")).isEqualTo("POLICY_MISS");
		assertThat((String) last.get("message")).contains("step05");
		verify(this.runStore).transition("R1", "RUNNING", "DONE", null);
	}

	@Test
	void 정책의_결정이_고를_수_없는_이름이면_멈춘다() {
		when(this.runStore.runTasks("R1")).thenReturn(this.rows(row("T1", 1, "WAITING")));
		when(this.service.find("E1")).thenReturn(execution(WorkFlowExecutionStatus.WAITING_APPROVAL));
		PendingApproval pending = this.pending("step05", "APPROVED");
		when(this.service.pendingApproval(any())).thenReturn(pending);
		List<Map<String, Object>> policies = new ArrayList<Map<String, Object>>();
		policies.add(policy("step05", 0, "엉뚱한이름", null));
		when(this.store.policies("wf")).thenReturn(policies);

		this.runner.execute("R1");

		verify(this.service, never()).decide(any(), any(), any(), any(), any());
		ArgumentCaptor<Map<String, Object>> captor = mapCaptor();
		verify(this.runStore, org.mockito.Mockito.atLeastOnce()).updateRunTask(eq("R1"), eq("T1"), eq(1), captor.capture());
		assertThat((String) captor.getAllValues().get(captor.getAllValues().size() - 1).get("message")).contains("엉뚱한이름");
	}

	@Test
	void 결정_전에_실행이_쓴_문서의_SQL을_평가_DB에_반영하고_채점에_넘긴다() throws Exception {
		Path doc = this.dir.resolve("03-3-ddl.md");
		Files.writeString(doc, "설계\n```sql\nCREATE TABLE T_NEW (ID INT);\n```\n");
		Instant now = Instant.now();
		List<WorkFlowFileEntry> files = new ArrayList<WorkFlowFileEntry>();
		files.add(new WorkFlowFileEntry("s2", doc.toString(), "WRITE", 1, now, now, true));
		when(this.fileStore.list("E1")).thenReturn(files);
		when(this.runStore.runTasks("R1")).thenReturn(this.rows(row("T1", 1, "WAITING")));
		when(this.service.find("E1")).thenReturn(execution(WorkFlowExecutionStatus.WAITING_APPROVAL), execution(WorkFlowExecutionStatus.DONE));
		PendingApproval pending = this.pending("step05", "APPROVED");
		when(this.service.pendingApproval(any())).thenReturn(pending);
		List<Map<String, Object>> policies = new ArrayList<Map<String, Object>>();
		policies.add(policy("step05", 1, "APPROVED", "{\"type\":\"APPLY_SQL_FROM_FILES\",\"files\":\"**/03-3*.md\",\"block\":\"sql\",\"db\":\"eval\"}"));
		when(this.store.policies("wf")).thenReturn(policies);

		this.runner.execute("R1");

		verify(this.evalDb).applyScript(this.project, "CREATE TABLE T_NEW (ID INT);");
		verify(this.service).decide(eq("E1"), eq("APPROVED"), any(), eq("engine-bench"), any());
		verify(this.scorer).score(eq(this.project), eq("R1"), eq("T1"), eq(1), any(), any(), eq("CREATE TABLE T_NEW (ID INT);"), any());
	}

	@Test
	void 승인_없이_끝난_회차는_DDL_문서의_SQL을_채점_때_반영한다() throws Exception {
		Path doc = Files.createDirectories(this.dir.resolve("docs")).resolve("03-3.ddl.md");
		Files.write(doc, "```sql\nUPDATE T SET A = 1;\n```\n".getBytes(StandardCharsets.UTF_8));
		Instant now = Instant.now();
		List<WorkFlowFileEntry> files = new ArrayList<WorkFlowFileEntry>();
		files.add(new WorkFlowFileEntry("s2", doc.toString(), "WRITE", 1, now, now, true));
		when(this.fileStore.list("E1")).thenReturn(files);
		when(this.runStore.runTasks("R1")).thenReturn(this.rows(row("T1", 1, "WAITING")));
		when(this.service.find("E1")).thenReturn(execution(WorkFlowExecutionStatus.DONE));
		List<Map<String, Object>> policies = new ArrayList<Map<String, Object>>();
		policies.add(policy("step05", 1, "APPROVED", "{\"type\":\"APPLY_SQL_FROM_FILES\",\"files\":\"**/03-3*.md\",\"block\":\"sql\",\"db\":\"eval\"}"));
		when(this.store.policies("wf")).thenReturn(policies);

		this.runner.execute("R1");

		verify(this.scorer).score(eq(this.project), eq("R1"), eq("T1"), eq(1), any(), any(), eq("UPDATE T SET A = 1;"), any());
	}

	@Test
	void 할_일에_실패하면_결정하지_않고_멈춘다() {
		when(this.fileStore.list("E1")).thenReturn(new ArrayList<WorkFlowFileEntry>());
		when(this.runStore.runTasks("R1")).thenReturn(this.rows(row("T1", 1, "WAITING")));
		when(this.service.find("E1")).thenReturn(execution(WorkFlowExecutionStatus.WAITING_APPROVAL));
		PendingApproval pending = this.pending("step05", "APPROVED");
		when(this.service.pendingApproval(any())).thenReturn(pending);
		List<Map<String, Object>> policies = new ArrayList<Map<String, Object>>();
		policies.add(policy("step05", 1, "APPROVED", "{\"type\":\"APPLY_SQL_FROM_FILES\",\"files\":\"**/03-3*.md\",\"block\":\"sql\",\"db\":\"eval\"}"));
		when(this.store.policies("wf")).thenReturn(policies);

		this.runner.execute("R1");

		verify(this.service, never()).decide(any(), any(), any(), any(), any());
		ArgumentCaptor<Map<String, Object>> captor = mapCaptor();
		verify(this.runStore, org.mockito.Mockito.atLeastOnce()).updateRunTask(eq("R1"), eq("T1"), eq(1), captor.capture());
		Map<String, Object> last = captor.getAllValues().get(captor.getAllValues().size() - 1);
		assertThat(last.get("status")).isEqualTo("POLICY_MISS");
		assertThat((String) last.get("message")).contains("할 일에 실패");
	}

	@Test
	void 토큰_상한을_넘으면_남은_회차를_건너뛰고_멈춘다() {
		Map<String, Object> run = this.runStore.run("R1");
		run.put("tokenLimit", Long.valueOf(100L));
		when(this.runStore.runTasks("R1")).thenReturn(this.rows(row("T1", 1, "WAITING"), row("T1", 2, "WAITING"), row("T2", 1, "DONE")));
		when(this.service.find("E1")).thenReturn(execution(WorkFlowExecutionStatus.DONE));
		when(this.runStore.tokenTotal("R1")).thenReturn(500L);

		this.runner.execute("R1");

		verify(this.runStore).putRunTask(eq("R1"), eq("T1"), eq(2), eq("SKIPPED"), anyString());
		verify(this.runStore, never()).putRunTask(eq("R1"), eq("T2"), eq(1), eq("SKIPPED"), anyString());
		verify(this.runStore).transition(eq("R1"), eq("RUNNING"), eq("STOPPED"), org.mockito.ArgumentMatchers.contains("토큰 상한"));
		verify(this.service, times(1)).submitAsync(anyString(), anyString(), anyString(), anyString(), any(), anyString());
	}

	@Test
	void 다시_채점은_DONE_회차만_제출_없이_채점하고_원래_상태로_돌린다() {
		when(this.runStore.runTasks("R1")).thenReturn(this.rows(row("T1", 1, "DONE"), row("T1", 2, "ERROR"), row("T1", 3, "WAITING")));
		this.runStore.run("R1").put("purpose", "SCORE_ONLY");

		this.runner.executeRescore("R1", "STOPPED", "사용자 중지");

		verify(this.service, never()).submitAsync(anyString(), anyString(), anyString(), anyString(), any(), anyString());
		verify(this.scorer, times(1)).score(any(), eq("R1"), eq("T1"), eq(1), any(), any(), any(), any());
		verify(this.scorer, times(1)).score(any(), anyString(), anyString(), org.mockito.ArgumentMatchers.anyInt(), any(), any(), any(), any());
		verify(this.runStore).transition("R1", "RUNNING", "STOPPED", "사용자 중지");
	}

	@Test
	void 이미_끝난_회차는_건너뛰고_채점만_하는_평가는_제출하지_않는다() {
		when(this.runStore.runTasks("R1")).thenReturn(this.rows(row("T1", 1, "DONE"), row("T1", 2, "WAITING")));
		this.runStore.run("R1").put("purpose", "SCORE_ONLY");

		this.runner.execute("R1");

		verify(this.service, never()).submitAsync(anyString(), anyString(), anyString(), anyString(), any(), anyString());
		verify(this.evalDb, never()).reset(any());
		verify(this.scorer, times(1)).score(any(), eq("R1"), eq("T1"), eq(2), any(), any(), any(), any());
	}

	@Test
	void 맡은_엔진이_끊긴_평가만_멈춤으로_바꾸고_내가_맡은_것은_두다() {
		Map<String, Object> stale = new HashMap<String, Object>();
		stale.put("runId", "R9");
		stale.put("status", "RUNNING");
		Map<String, Object> mine = new HashMap<String, Object>();
		mine.put("runId", "R8");
		mine.put("status", "QUEUED");
		when(this.runStore.staleRuns(BenchRunner.STALE_MINUTES)).thenReturn(this.rows(stale, mine));
		when(this.runStore.transition("R9", "RUNNING", "STOPPED", "엔진 재기동")).thenReturn(true);
		@SuppressWarnings("unchecked")
		java.util.Set<String> owned = (java.util.Set<String>) ReflectionTestUtils.getField(this.runner, "owned");
		owned.add("R8");

		this.runner.tick();

		verify(this.runStore).touch(owned);
		verify(this.runStore).interruptRunTasks("R9");
		verify(this.runStore).transition("R9", "RUNNING", "STOPPED", "엔진 재기동");
		verify(this.runStore, never()).transition("R9", "STOPPED", "QUEUED", null);
		verify(this.runStore, never()).interruptRunTasks("R8");
	}

	@Test
	void 결정이_충돌이_아닌_이유로_거절되면_반복하지_않고_멈춘다() {
		when(this.runStore.runTasks("R1")).thenReturn(this.rows(row("T1", 1, "WAITING")));
		when(this.service.find("E1")).thenReturn(execution(WorkFlowExecutionStatus.WAITING_APPROVAL));
		PendingApproval pending = this.pending("step05", "REJECTED");
		when(this.service.pendingApproval(any())).thenReturn(pending);
		List<Map<String, Object>> policies = new ArrayList<Map<String, Object>>();
		policies.add(policy("step05", 1, "REJECTED", null));
		when(this.store.policies("wf")).thenReturn(policies);
		when(this.service.decide(any(), any(), any(), any(), any())).thenThrow(new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "코멘트가 필요합니다"));

		this.runner.execute("R1");

		verify(this.service, times(1)).decide(any(), any(), any(), any(), any());
		ArgumentCaptor<Map<String, Object>> captor = mapCaptor();
		verify(this.runStore, org.mockito.Mockito.atLeastOnce()).updateRunTask(eq("R1"), eq("T1"), eq(1), captor.capture());
		Map<String, Object> last = captor.getAllValues().get(captor.getAllValues().size() - 1);
		assertThat(last.get("status")).isEqualTo("POLICY_MISS");
		assertThat((String) last.get("message")).contains("코멘트가 필요합니다");
	}

	@Test
	void 회차_시간이_넘으면_오류로_끝내고_다음으로_간다() {
		ReflectionTestUtils.setField(this.runner, "roundTimeoutMinutes", Integer.valueOf(0));
		when(this.runStore.runTasks("R1")).thenReturn(this.rows(row("T1", 1, "WAITING")));
		when(this.service.find("E1")).thenReturn(execution(WorkFlowExecutionStatus.RUNNING));
		ReflectionTestUtils.setField(this.runner, "pollMillisOverride", Long.valueOf(5L));

		this.runner.execute("R1");

		ArgumentCaptor<Map<String, Object>> captor = mapCaptor();
		verify(this.runStore, org.mockito.Mockito.atLeastOnce()).updateRunTask(eq("R1"), eq("T1"), eq(1), captor.capture());
		Map<String, Object> last = captor.getAllValues().get(captor.getAllValues().size() - 1);
		assertThat(last.get("status")).isEqualTo("ERROR");
		assertThat((String) last.get("message")).contains("시간 초과");
		verify(this.runStore).transition("R1", "RUNNING", "DONE", null);
	}

	@Test
	void 다른_회차_폴더를_읽었으면_결과에_경고를_붙인다() {
		when(this.runStore.runTasks("R1")).thenReturn(this.rows(row("T1", 2, "WAITING")));
		when(this.service.find("E1")).thenReturn(execution(WorkFlowExecutionStatus.DONE));
		Instant now = Instant.now();
		List<WorkFlowFileEntry> files = new ArrayList<WorkFlowFileEntry>();
		files.add(new WorkFlowFileEntry("s1", this.dir.resolve("bench/R1/T1/2/00.request.md").toString(), "READ", 1, now, now, false));
		files.add(new WorkFlowFileEntry("s2", this.dir.resolve("bench/R1/T1/1/dev-resources/A.java").toString(), "READ", 1, now, now, false));
		when(this.fileStore.list("E1")).thenReturn(files);

		this.runner.execute("R1");

		ArgumentCaptor<Map<String, Object>> captor = mapCaptor();
		verify(this.runStore, org.mockito.Mockito.atLeastOnce()).updateRunTask(eq("R1"), eq("T1"), eq(2), captor.capture());
		Map<String, Object> last = captor.getAllValues().get(captor.getAllValues().size() - 1);
		assertThat(last.get("status")).isEqualTo("DONE");
		assertThat((String) last.get("message")).startsWith("주의: 다른 회차 폴더를 읽음(1개").contains("/1/dev-resources/A.java");
	}

	@Test
	void 마지막_회차에서_멈추기를_눌러도_끝남이_아니라_멈춤이_된다() {
		when(this.runStore.runTasks("R1")).thenReturn(this.rows(row("T1", 1, "WAITING")));
		when(this.service.find("E1")).thenReturn(execution(WorkFlowExecutionStatus.RUNNING));
		when(this.runStore.transition("R1", "QUEUED", "STOPPED", "사용자 중지")).thenReturn(false);
		ReflectionTestUtils.setField(this.runner, "pollMillisOverride", Long.valueOf(20L));
		Thread stopper = new Thread(new Runnable() {
			@Override
			public void run() {
				try {
					Thread.sleep(150L);
				} catch (InterruptedException e) {
					return;
				}
				BenchRunnerTest.this.runner.requestStop("R1");
			}
		});
		stopper.start();

		this.runner.execute("R1");

		verify(this.runStore).transition("R1", "RUNNING", "STOPPED", "사용자 중지");
		verify(this.runStore, never()).transition("R1", "RUNNING", "DONE", null);
	}

	@Test
	void 확인되지_않은_평가_DB로는_평가를_시작하지_않는다() {
		this.project.put("evalDbConfirmedBy", null);
		try {
			this.runner.start("BASELINE", "x", "app", null, 1, null, null, "admin");
			throw new AssertionError("거부돼야 합니다");
		} catch (IllegalArgumentException e) {
			assertThat(e.getMessage()).contains("확인되지 않았습니다");
		}
		verify(this.runStore, never()).insertRun(anyMap());
	}

	@SuppressWarnings("unchecked")
	private static ArgumentCaptor<Map<String, Object>> mapCaptor() {
		return ArgumentCaptor.forClass(Map.class);
	}

	// ------------------------------------------------------------------ 순수 도우미

	@Test
	void 마크다운에서_코드_블록을_모은다() {
		String text = "설명\n```sql\nCREATE TABLE A (ID INT);\n```\n중간\n```java\nint x;\n```\n```sql\nINSERT INTO A VALUES (1);\n```\n";
		assertThat(BenchRunner.extractBlocks(text, "sql")).containsExactly("CREATE TABLE A (ID INT);", "INSERT INTO A VALUES (1);");
		assertThat(BenchRunner.extractBlocks(text, "xml")).isEmpty();
	}

	@Test
	void 쓴_파일_가운데_패턴에_맞는_가장_최근_것을_고른다() {
		Instant t0 = Instant.parse("2026-12-12T00:00:00Z");
		List<WorkFlowFileEntry> written = new ArrayList<WorkFlowFileEntry>();
		written.add(new WorkFlowFileEntry("s1", "/w/req/03-3-old.md", "WRITE", 1, t0, t0, true));
		written.add(new WorkFlowFileEntry("s2", "/w/req/03-3-new.md", "WRITE", 1, t0.plusSeconds(60), t0.plusSeconds(60), true));
		written.add(new WorkFlowFileEntry("s3", "/w/req/04-other.md", "WRITE", 1, t0.plusSeconds(90), t0.plusSeconds(90), true));
		assertThat(BenchRunner.latestWritten(written, "**/03-3*.md")).isEqualTo("/w/req/03-3-new.md");
		assertThat(BenchRunner.latestWritten(written, "**/99-*.md")).isNull();
	}

	@Test
	void 요청_폴더에서_결과_폴더와_삭제_목록을_찾는다() throws Exception {
		Path req = Files.createDirectories(this.dir.resolve("req"));
		Path older = Files.createDirectories(req.resolve("a/dev-resources"));
		Files.setLastModifiedTime(older, java.nio.file.attribute.FileTime.fromMillis(1000L));
		Path newer = Files.createDirectories(req.resolve("b/dev-resources"));
		Files.setLastModifiedTime(newer, java.nio.file.attribute.FileTime.fromMillis(9000L));
		Files.writeString(Files.createDirectories(req.resolve("b")).resolve("delete.txt"), "x");
		assertThat(BenchRunner.latestMatch(req.toFile(), "*/dev-resources", true)).isEqualTo(newer.toFile());
		assertThat(BenchRunner.latestMatch(req.toFile(), "*/delete.txt", false)).isEqualTo(req.resolve("b/delete.txt").toFile());
		assertThat(BenchRunner.latestMatch(req.toFile(), "*/none", true)).isNull();
		assertThat(BenchRunner.latestMatch(req.toFile(), null, true)).isNull();
		assertThat(BenchRunner.latestMatch(new File(this.dir.toFile(), "missing"), "*", true)).isNull();
	}

	@Test
	void 자체_판정_수를_센다() {
		Map<String, Object> context = new HashMap<String, Object>();
		Map<String, Object> state = new HashMap<String, Object>();
		Map<String, Object> verify = new HashMap<String, Object>();
		List<Object> items = new ArrayList<Object>();
		items.add(Map.of("result", "PASS"));
		items.add(Map.of("result", "pass"));
		items.add(Map.of("result", "FAIL"));
		items.add(Map.of("result", "BLOCKED"));
		items.add(Map.of("result", "???"));
		verify.put("items", items);
		state.put("verify", verify);
		context.put("state", state);
		assertThat(BenchRunner.countVerdicts(context, "state.verify.items", "result")).containsExactly(2, 1, 1);
		assertThat(BenchRunner.countVerdicts(context, "state.nothing.items", "result")).containsExactly(0, 0, 0);
		assertThat(BenchRunner.countVerdicts(context, "state.verify", "result")).containsExactly(0, 0, 0);
	}

	@Test
	void 요약_글에_회귀_인수_사람확인을_담는다() {
		BenchScorer.Summary summary = new BenchScorer.Summary();
		summary.regressionPass = 3;
		summary.regressionTotal = 4;
		summary.acceptancePass = 1;
		summary.acceptanceTotal = 2;
		summary.manualPending = 2;
		assertThat(BenchRunner.summaryText(summary)).isEqualTo("회귀 3/4, 인수 1/2, 사람 확인 2건 대기");
		assertThat(DefinitionSet.class).isNotNull();
	}

}
