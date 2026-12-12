package net.dstone.ai.improve.bench;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import net.dstone.ai.api.dto.PendingApproval;
import net.dstone.ai.api.service.WorkFlowExecutionService;
import net.dstone.ai.common.consts.WorkFlowExecutionStatus;
import net.dstone.ai.common.project.ProjectBuildService;
import net.dstone.ai.common.security.ApiKeyAuthFilter;
import net.dstone.ai.runtime.definitionset.DefinitionSets;
import net.dstone.ai.runtime.metrics.ExecutionMetricStore;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.runtime.workflow.file.WorkFlowFileEntry;
import net.dstone.ai.runtime.workflow.file.WorkFlowFileStore;
import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * 반복 평가를 돌립니다(설계 5.5). 평가 실행은 한 번에 하나씩, 단일 스레드에서 차례로 돕니다(평가 DB가 하나라서).
 *
 * 과제 x 회차마다
 *   1. 평가 DB 초기화  2. 요청 폴더(00.request.md) 쓰기  3. 지정한 정의 묶음으로 제출
 *   4. 끝날 때까지 폴링하며 승인 대기에 서면 정책으로 결정(없으면 POLICY_MISS로 멈추고 실행은 대기 그대로 둠)
 *   5. 끝난 실행이면 채점(BenchScorer)  6. 토큰·시간·자체 판정 기록  7. 토큰 상한 검사
 *
 * 엔진이 내려가면 도는 평가는 다시 뜰 때 STOPPED("엔진 재기동")가 되고, [이어서 돌리기]는 DONE인 회차를 건너뜁니다.
 * 요청 폴더에는 정답·확인 항목을 쓰지 않습니다(Agent가 읽을 수 있는 곳이라서).
 * </pre>
 */
@Service
public class BenchRunner extends BaseObject {

	/** 평가가 제출할 때 쓰는 요청자 */
	public static final String REQUESTER = "engine-bench";

	@Autowired
	private BenchStore store;
	@Autowired
	private BenchRunStore runStore;
	@Autowired
	private BenchScorer scorer;
	@Autowired
	private EvalDb evalDb;
	@Autowired
	private WorkFlowExecutionService executionService;
	@Autowired
	private WorkFlowFileStore fileStore;
	@Autowired
	private ExecutionMetricStore metricStore;
	@Autowired
	private ProjectBuildService projectBuildService;
	@Autowired
	private DefinitionSets definitionSets;

	/** 상태를 보는 간격(초) */
	@Value("${dstone.ai.bench.poll-seconds:20}")
	private int pollSeconds;

	/** 한 회차(제출부터 실행이 끝날 때까지)의 최대 분. 넘으면 그 회차는 ERROR, 실행은 그대로 둔다 */
	@Value("${dstone.ai.bench.round-timeout-minutes:240}")
	private int roundTimeoutMinutes;

	/** 맡은 엔진이 이 분 넘게 소식이 없으면 그 평가를 "엔진 재기동"으로 멈춘다 */
	static final int STALE_MINUTES = 3;

	/** 엔진이 뜰 때 "엔진 재기동"으로 멈춘 평가를 자동으로 이어 갈지 */
	@Value("${dstone.ai.bench.resume-on-boot:false}")
	private boolean resumeOnBoot;

	private final ObjectMapper json = new ObjectMapper();
	private ExecutorService executor;
	/** heartbeat와 끊긴 평가 정리를 30초마다 */
	private java.util.concurrent.ScheduledExecutorService ticker;
	/** 이 엔진이 맡은(대기열에 넣었거나 도는) 평가 */
	private static final String ANALYSIS_WORKFLOW = "improve-failure-analysis";

	private final java.util.Set<String> owned = java.util.concurrent.ConcurrentHashMap.newKeySet();
	private volatile String currentRunId;
	private volatile boolean stopRequested;
	/** 시험에서 폴링을 빠르게 하려고 밀리초로도 정할 수 있다(0 이상이면 pollSeconds보다 우선) */
	private long pollMillisOverride = -1L;

	@PostConstruct
	void init() {
		this.executor = Executors.newSingleThreadExecutor(new ThreadFactory() {
			@Override
			public Thread newThread(Runnable runnable) {
				Thread thread = new Thread(runnable, "dstone-ai-bench");
				thread.setDaemon(true);
				return thread;
			}
		});
		this.ticker = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
			@Override
			public Thread newThread(Runnable runnable) {
				Thread thread = new Thread(runnable, "dstone-ai-bench-heartbeat");
				thread.setDaemon(true);
				return thread;
			}
		});
		this.ticker.scheduleWithFixedDelay(new Runnable() {
			@Override
			public void run() {
				BenchRunner.this.tick();
			}
		}, 0L, 30L, java.util.concurrent.TimeUnit.SECONDS);
	}

	/** 30초마다: 맡은 평가에 살아 있다고 남기고, 다른 엔진이 맡았다가 끊긴 평가를 정리한다 */
	void tick() {
		try {
			this.runStore.touch(this.owned);
			this.recoverAfterRestart();
		} catch (RuntimeException e) {
			this.error("평가 heartbeat·정리에 실패했습니다: " + e.getMessage());
		}
	}

	@PreDestroy
	void shutdown() {
		this.stopRequested = true;
		if (this.ticker != null) {
			this.ticker.shutdownNow();
		}
		if (this.executor != null) {
			this.executor.shutdownNow();
		}
	}

	// ------------------------------------------------------------------ 시작·중지·이어서

	/**
	 * 평가를 만들어 대기열에 넣습니다.
	 *
	 * @param purpose   BASELINE / CANDIDATE / LEARNING / SCORE_ONLY
	 * @param projectId 평가할 프로젝트
	 * @param taskIds   돌릴 과제들(null이거나 비면 그 프로젝트의 사용 중인 과제 전부)
	 * @param repeat    과제마다 몇 회
	 * @param tokenLimit 토큰 상한(null이면 없음)
	 * @param setId     정의 묶음(null이면 지금 묶음)
	 * @return 평가 실행 ID
	 * @throws IllegalArgumentException 평가를 시작할 수 없을 때(확인 안 된 DB, 과제 없음 등)
	 */
	public String start(String purpose, String label, String projectId, List<String> taskIds, int repeat, Long tokenLimit, String setId, String by) {
		Map<String, Object> project = this.store.project(projectId);
		if (project == null || project.isEmpty()) {
			throw new IllegalArgumentException("평가 설정이 없는 프로젝트입니다: " + projectId);
		}
		String confirmed = (String) project.get("evalDbConfirmedBy");
		if (confirmed == null || confirmed.isBlank()) {
			throw new IllegalArgumentException("평가 DB가 '평가 전용, 지워도 됨'으로 확인되지 않았습니다. 평가 과제 화면에서 먼저 확인하세요.");
		}
		if (repeat < 1) {
			throw new IllegalArgumentException("회수는 1 이상이어야 합니다.");
		}
		List<Map<String, Object>> tasks = new ArrayList<Map<String, Object>>();
		for (Map<String, Object> task : this.store.tasks(projectId)) {
			boolean wanted = taskIds == null || taskIds.isEmpty() ? "Y".equals(task.get("useYn")) : taskIds.contains(task.get("taskId"));
			if (wanted) {
				tasks.add(task);
			}
		}
		if (tasks.isEmpty()) {
			throw new IllegalArgumentException("돌릴 과제가 없습니다.");
		}
		String runId = UUID.randomUUID().toString();
		Map<String, Object> run = new HashMap<String, Object>();
		run.put("runId", runId);
		run.put("purpose", purpose);
		run.put("label", label);
		run.put("definitionSetId", setId == null || setId.isBlank() ? this.definitionSets.current().id() : setId);
		run.put("repeatCount", Integer.valueOf(repeat));
		run.put("tokenLimit", tokenLimit);
		run.put("status", "QUEUED");
		run.put("createdBy", by);
		this.runStore.insertRun(run);
		for (Map<String, Object> task : tasks) {
			for (int round = 1; round <= repeat; round++) {
				this.runStore.putRunTask(runId, (String) task.get("taskId"), round, "WAITING", null);
			}
		}
		this.enqueue(runId);
		return runId;
	}

	/**
	 * 기준 리비전 그대로(개발 결과 없이) 채점만 합니다. LLM을 쓰지 않습니다. 회귀 묶음은 모두 통과해야 하고,
	 * 과제 묶음에서 통과하는 항목은 "개발 전에도 통과함 - 변별력 없음"입니다.
	 */
	public String startBaseRevisionCheck(String projectId, List<String> taskIds, String by) {
		return this.start("SCORE_ONLY", "기준 리비전 확인", projectId, taskIds, 1, null, null, by);
	}

	/**
	 * 멈춘 평가를 이어서 돌립니다(DONE인 회차는 건너뜁니다).
	 *
	 * @throws IllegalArgumentException 이어 갈 수 없는 상태일 때
	 */
	public void resume(String runId) {
		Map<String, Object> run = this.runStore.run(runId);
		if (run == null || run.isEmpty()) {
			throw new IllegalArgumentException("없는 평가입니다: " + runId);
		}
		if (!this.runStore.transition(runId, "STOPPED", "QUEUED", null)) {
			throw new IllegalArgumentException("멈춘 평가만 이어서 돌릴 수 있습니다(지금 상태: " + run.get("status") + ")");
		}
		this.enqueue(runId);
	}

	/**
	 * 평가 회차 하나의 실패를 실패 분석 Workflow(improve-failure-analysis)로 분석합니다. 바로 돌아오고 분석은 뒤에서 돕니다.
	 *
	 * @return 분석 실행 ID
	 * @throws IllegalArgumentException 없는 회차이거나 분석할 실행이 없을 때
	 */
	public String analyzeFailure(String runId, String taskId, int round, String by) {
		boolean found = false;
		for (Map<String, Object> row : this.runStore.runTasks(runId)) {
			found = found || (row.get("taskId").equals(taskId) && ((Number) row.get("round")).intValue() == round && row.get("executionId") != null);
		}
		if (!found) {
			throw new IllegalArgumentException("분석할 실행이 없는 회차입니다: " + taskId + " " + round);
		}
		Map<String, Object> input = new HashMap<String, Object>();
		input.put("runId", runId);
		input.put("taskId", taskId);
		input.put("round", Integer.valueOf(round));
		return this.executionService.submitAsync(this.definitionSets.current().id(), ANALYSIS_WORKFLOW, "improve-" + runId + "-" + taskId + "-" + round,
			ApiKeyAuthFilter.CONSOLE_CALLER, input, by);
	}

	/** 도는 평가를 멈추도록 요청합니다(지금 회차에서 멈춤). 대기 중인 평가는 바로 멈춥니다. */
	public void requestStop(String runId) {
		if (this.runStore.transition(runId, "QUEUED", "STOPPED", "사용자 중지")) {
			return;
		}
		if (runId.equals(this.currentRunId)) {
			this.stopRequested = true;
		}
	}

	/**
	 * <pre>
	 * 끝났거나 멈춘 평가의 DONE 회차를 지금의 확인 항목·채점기로 다시 채점합니다. LLM을 쓰지 않고, 남은 회차는 돌리지 않습니다.
	 * 평가 상태는 채점이 끝나면 원래대로 돌아갑니다. 사람이 판정한 항목은 그대로 둡니다.
	 * </pre>
	 *
	 * @throws IllegalArgumentException 다시 채점할 수 없는 상태일 때
	 */
	public void rescore(final String runId) {
		Map<String, Object> run = this.runStore.run(runId);
		if (run == null || run.isEmpty()) {
			throw new IllegalArgumentException("없는 평가입니다: " + runId);
		}
		final String previous = (String) run.get("status");
		final String reason = (String) run.get("stopReason");
		if (!("DONE".equals(previous) || "STOPPED".equals(previous)) || !this.runStore.transition(runId, previous, "QUEUED", null)) {
			throw new IllegalArgumentException("끝났거나 멈춘 평가만 다시 채점할 수 있습니다(지금 상태: " + previous + ")");
		}
		this.enqueue(runId, new Runnable() {
			@Override
			public void run() {
				BenchRunner.this.executeRescore(runId, previous, reason);
			}
		});
	}

	/** 다시 채점 한 번(실행기 스레드에서 부릅니다). */
	void executeRescore(String runId, String previous, String reason) {
		if (!this.runStore.transition(runId, "QUEUED", "RUNNING", null)) {
			return;
		}
		this.currentRunId = runId;
		this.stopRequested = false;
		try {
			Map<String, Object> run = this.runStore.run(runId);
			boolean scoreOnly = "SCORE_ONLY".equals(run.get("purpose"));
			for (Map<String, Object> row : this.runStore.runTasks(runId)) {
				if (this.stopRequested) {
					break;
				}
				if ("DONE".equals(row.get("status"))) {
					this.runRound(run, (String) row.get("taskId"), ((Number) row.get("round")).intValue(), row, scoreOnly);
				}
			}
			this.runStore.transition(runId, "RUNNING", previous, reason);
		} finally {
			this.currentRunId = null;
		}
	}

	private void enqueue(final String runId) {
		this.enqueue(runId, new Runnable() {
			@Override
			public void run() {
				BenchRunner.this.execute(runId);
			}
		});
	}

	private void enqueue(final String runId, final Runnable job) {
		this.owned.add(runId);
		this.runStore.touch(java.util.Collections.singleton(runId));
		this.executor.submit(new Runnable() {
			@Override
			public void run() {
				try {
					job.run();
				} catch (RuntimeException e) {
					BenchRunner.this.error("평가 " + runId + " 실행 중 오류: " + e.getMessage());
					BenchRunner.this.runStore.transition(runId, "RUNNING", "FAILED", e.getMessage());
				} finally {
					BenchRunner.this.owned.remove(runId);
				}
			}
		});
	}

	/**
	 * <pre>
	 * 맡은 엔진이 내려간 평가를 정리합니다: 돌던 평가는 STOPPED("엔진 재기동"), 하던 회차는 ERROR로 바꾸고 설정에 따라 자동으로 잇습니다.
	 * 기동할 때만이 아니라 30초마다 봅니다. 같은 DB에 시험 사본 엔진을 띄워도, 살아 있는 엔진이 30초마다 heartbeat를 남기므로
	 * 그 평가는 건드리지 않습니다(3분 넘게 소식이 없는 것만 정리).
	 * </pre>
	 */
	void recoverAfterRestart() {
		for (Map<String, Object> run : this.runStore.staleRuns(STALE_MINUTES)) {
			String runId = (String) run.get("runId");
			if (this.owned.contains(runId)) {
				continue;
			}
			this.runStore.interruptRunTasks(runId);
			if (!this.runStore.transition(runId, (String) run.get("status"), "STOPPED", "엔진 재기동")) {
				continue;
			}
			if (this.resumeOnBoot) {
				this.resume(runId);
			}
		}
	}

	// ------------------------------------------------------------------ 평가 한 번

	/** 평가 실행 한 건을 끝까지 돌립니다(실행기 스레드에서 부릅니다). */
	void execute(String runId) {
		if (!this.runStore.transition(runId, "QUEUED", "RUNNING", null)) {
			return;
		}
		this.currentRunId = runId;
		this.stopRequested = false;
		try {
			Map<String, Object> run = this.runStore.run(runId);
			boolean scoreOnly = "SCORE_ONLY".equals(run.get("purpose"));
			Long limit = run.get("tokenLimit") == null ? null : Long.valueOf(((Number) run.get("tokenLimit")).longValue());
			List<Map<String, Object>> rows = this.runStore.runTasks(runId);
			for (int i = 0; i < rows.size(); i++) {
				Map<String, Object> row = rows.get(i);
				String status = (String) row.get("status");
				if ("DONE".equals(status) || "SKIPPED".equals(status)) {
					continue;
				}
				if (this.stopRequested) {
					this.runStore.transition(runId, "RUNNING", "STOPPED", "사용자 중지");
					return;
				}
				this.runRound(run, (String) row.get("taskId"), ((Number) row.get("round")).intValue(), row, scoreOnly);
				if (limit != null && this.runStore.tokenTotal(runId) > limit.longValue()) {
					for (int j = i + 1; j < rows.size(); j++) {
						if (!"DONE".equals(rows.get(j).get("status"))) {
							this.runStore.putRunTask(runId, (String) rows.get(j).get("taskId"), ((Number) rows.get(j).get("round")).intValue(), "SKIPPED", "토큰 상한을 넘어 건너뜀");
						}
					}
					this.runStore.transition(runId, "RUNNING", "STOPPED", "토큰 상한 " + limit + " 초과");
					return;
				}
			}
			if (this.stopRequested) {
				this.runStore.transition(runId, "RUNNING", "STOPPED", "사용자 중지");
				return;
			}
			this.runStore.transition(runId, "RUNNING", "DONE", null);
		} finally {
			this.currentRunId = null;
		}
	}

	private void runRound(Map<String, Object> run, String taskId, int round, Map<String, Object> row, boolean scoreOnly) {
		String runId = (String) run.get("runId");
		Map<String, Object> task = this.store.task(taskId);
		Map<String, Object> project = this.store.project((String) task.get("projectId"));
		this.update(runId, taskId, round, "status", "RUNNING", "message", null);
		try {
			File requestDir = this.requestDir(runId, taskId, round);
			String executionId = null;
			String warning = null;
			String appliedSql = null;
			File overlay = null;
			File deleteList = null;
			// 실행이 이미 끝난 회차(채점만 다시 하거나, 채점 중에 끊긴 회차)는 LLM을 다시 돌리지 않는다
			boolean finished = row.get("executionId") != null
				&& (scoreOnly || this.executionService.find((String) row.get("executionId")).status() == WorkFlowExecutionStatus.DONE);
			if (!scoreOnly && !finished) {
				this.evalDb.reset(project);
				this.writeRequest(requestDir, task, project);
				executionId = this.executionService.submitAsync((String) run.get("definitionSetId"), (String) task.get("workflowId"), "bench-" + runId + "-" + taskId + "-" + round,
					ApiKeyAuthFilter.CONSOLE_CALLER, requestDir.getAbsolutePath(), REQUESTER);
				this.update(runId, taskId, round, "executionId", executionId);
				Outcome outcome = this.follow(runId, taskId, round, executionId, (String) task.get("workflowId"), project);
				appliedSql = outcome.appliedSql;
				if (!outcome.done) {
					this.update(runId, taskId, round, "status", outcome.status, "message", outcome.message);
					return;
				}
				overlay = latestMatch(requestDir, (String) project.get("overlayPattern"), true);
				deleteList = latestMatch(requestDir, (String) project.get("deleteListPattern"), false);
				this.recordExecution(runId, taskId, round, executionId, (String) task.get("workflowId"));
				warning = this.otherRoundReads(executionId, requestDir);
			} else if (finished) {
				// 이미 끝난 실행을 새 확인 항목으로 다시 채점하는 경우: 개발 결과는 그 실행이 받은 요청 폴더(실행 입력)에 있다
				File executed = this.inputFolderOf((String) row.get("executionId"));
				overlay = latestMatch(executed, (String) project.get("overlayPattern"), true);
				deleteList = latestMatch(executed, (String) project.get("deleteListPattern"), false);
				appliedSql = (String) row.get("appliedSql");
				if (!scoreOnly) {
					this.recordExecution(runId, taskId, round, (String) row.get("executionId"), (String) task.get("workflowId"));
				}
			}
			// 승인에서 반영하지 않은 SQL(예: UPDATE만 있는 DDL 문서는 승인 없이 지나간다)은 배포하는 사람이 하듯 채점 전에 반영한다
			if (!scoreOnly && appliedSql == null) {
				String ranId = executionId != null ? executionId : (String) row.get("executionId");
				appliedSql = this.unapprovedSql(ranId, (String) task.get("workflowId"));
				if (appliedSql != null) {
					warning = (warning == null ? "" : warning + " | ") + "승인 없이 끝나 DDL 문서의 SQL을 채점 때 반영";
				}
			}
			this.update(runId, taskId, round, "status", "SCORING");
			File workDir = new File(this.projectBuildService.workRoot(), "bench-work/" + runId + "/" + taskId + "/" + round);
			BenchScorer.Summary summary = this.scorer.score(project, runId, taskId, round, overlay, deleteList, appliedSql, workDir);
			if (summary.error != null) {
				this.update(runId, taskId, round, "status", "ERROR", "message", "채점하지 못했습니다: " + summary.error);
				return;
			}
			this.update(runId, taskId, round, "status", "DONE", "message", (warning == null ? "" : warning + " | ") + summaryText(summary));
		} catch (RuntimeException e) {
			this.update(runId, taskId, round, "status", "ERROR", "message", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
		}
	}

	/**
	 * <pre>
	 * 이 실행이 다른 평가·회차의 요청 폴더 파일을 읽었는지 봅니다. 읽었으면 회차끼리 독립이 아니므로 결과에 경고를 붙입니다.
	 * 읽기 Tool(readFile 등)의 기록만 보므로 검색 Tool로 훑은 것은 잡지 못합니다.
	 * </pre>
	 */
	private String otherRoundReads(String executionId, File requestDir) {
		String benchRoot = new File(this.projectBuildService.workRoot(), "bench").getAbsolutePath().replace('\\', '/') + "/";
		String own = requestDir.getAbsolutePath().replace('\\', '/') + "/";
		java.util.Set<String> others = new java.util.TreeSet<String>();
		for (WorkFlowFileEntry entry : this.fileStore.list(executionId)) {
			String path = entry.path() == null ? "" : entry.path().replace('\\', '/');
			if ("READ".equals(entry.action()) && path.startsWith(benchRoot) && !path.startsWith(own)) {
				others.add(path);
			}
		}
		if (others.isEmpty()) {
			return null;
		}
		return "주의: 다른 회차 폴더를 읽음(" + others.size() + "개, 예: " + others.iterator().next() + ")";
	}

	/** 실행이 입력으로 받은 폴더(요청 폴더 경로를 입력으로 받는 Workflow). 글자가 아니면 오류 */
	private File inputFolderOf(String executionId) {
		Object input = this.executionService.find(executionId).context().get(net.dstone.ai.common.consts.Constants.WorkFlow.Context.INPUT);
		if (!(input instanceof String) || !new File((String) input).isDirectory()) {
			throw new IllegalStateException("실행 " + executionId + "의 입력이 요청 폴더 경로가 아니라 다시 채점할 수 없습니다.");
		}
		return new File((String) input);
	}

	/** 한 줄 요약(회귀 통과/전체, 인수 통과/전체, 사람 확인 대기) */
	static String summaryText(BenchScorer.Summary summary) {
		StringBuilder sb = new StringBuilder();
		sb.append("회귀 ").append(summary.regressionPass).append('/').append(summary.regressionTotal);
		sb.append(", 인수 ").append(summary.acceptancePass).append('/').append(summary.acceptanceTotal);
		if (summary.manualPending > 0) {
			sb.append(", 사람 확인 ").append(summary.manualPending).append("건 대기");
		}
		if (summary.serverMessage != null) {
			sb.append(" | ").append(summary.serverMessage);
		}
		return sb.toString();
	}

	// ------------------------------------------------------------------ 실행 따라가기

	/** 한 실행을 따라간 결과 */
	static final class Outcome {
		boolean done;
		/** 끝나지 못했을 때 회차 상태(POLICY_MISS, ERROR) */
		String status;
		String message;
		String appliedSql;
	}

	private Outcome follow(String runId, String taskId, int round, String executionId, String workflowId, Map<String, Object> project) {
		Outcome outcome = new Outcome();
		Map<String, Integer> visits = new HashMap<String, Integer>();
		StringBuilder applied = new StringBuilder();
		long deadline = System.currentTimeMillis() + this.roundTimeoutMinutes * 60_000L;
		while (true) {
			if (System.currentTimeMillis() > deadline) {
				outcome.status = "ERROR";
				outcome.message = "시간 초과(" + this.roundTimeoutMinutes + "분). 실행은 그대로 두었습니다.";
				outcome.appliedSql = applied.length() == 0 ? null : applied.toString();
				return outcome;
			}
			if (this.stopRequested || Thread.currentThread().isInterrupted()) {
				outcome.status = "ERROR";
				outcome.message = "중단됨(사용자 중지)";
				return outcome;
			}
			WorkFlowExecution execution = this.executionService.find(executionId);
			WorkFlowExecutionStatus status = execution.status();
			if (status == WorkFlowExecutionStatus.DONE) {
				outcome.done = true;
				outcome.appliedSql = applied.length() == 0 ? null : applied.toString();
				return outcome;
			}
			if (status == WorkFlowExecutionStatus.FAILED || status == WorkFlowExecutionStatus.CANCELLED) {
				this.recordExecution(runId, taskId, round, executionId, workflowId);
				outcome.status = "ERROR";
				outcome.message = "실행이 " + status + "로 끝났습니다" + (execution.errorMessage() == null ? "" : ": " + execution.errorMessage());
				return outcome;
			}
			if (status == WorkFlowExecutionStatus.WAITING_APPROVAL) {
				String stuck = this.decide(execution, workflowId, taskId, visits, applied, project);
				if (stuck != null) {
					outcome.status = "POLICY_MISS";
					outcome.message = stuck;
					outcome.appliedSql = applied.length() == 0 ? null : applied.toString();
					this.update(runId, taskId, round, "appliedSql", outcome.appliedSql);
					return outcome;
				}
				this.update(runId, taskId, round, "appliedSql", applied.length() == 0 ? null : applied.toString());
			}
			this.sleep();
		}
	}

	/**
	 * 승인 대기에 선 실행을 정책대로 결정합니다.
	 *
	 * @return 정책대로 하지 못했으면 그 이유(실행은 승인 대기 그대로 둡니다), 결정했으면 null
	 */
	private String decide(WorkFlowExecution execution, String workflowId, String taskId, Map<String, Integer> visits, StringBuilder applied, Map<String, Object> project) {
		PendingApproval pending = this.executionService.pendingApproval(execution);
		if (pending == null) {
			return null;
		}
		String stepId = pending.stepId();
		int visit = visits.containsKey(stepId) ? visits.get(stepId).intValue() + 1 : 1;
		Map<String, Object> policy = PolicyResolver.find(this.store.policies(workflowId), taskId, stepId, visit);
		if (policy == null) {
			return "승인 step " + stepId + "의 " + visit + "번째 대기에 맞는 정책이 없습니다. 정책을 더한 뒤 화면에서 직접 결정하세요.";
		}
		String route = (String) policy.get("route");
		if (!pending.routes().contains(route)) {
			return "정책의 결정 '" + route + "'은 승인 step " + stepId + "에서 고를 수 없습니다(고를 수 있는 결정: " + pending.routes() + ").";
		}
		String action = (String) policy.get("actionJson");
		if (action != null && !action.isBlank()) {
			String problem = this.runAction(execution.executionId(), action, applied, project);
			if (problem != null) {
				return "승인 정책의 할 일에 실패했습니다: " + problem;
			}
		}
		try {
			this.executionService.decide(execution.executionId(), route, null, REQUESTER, (String) policy.get("comment"));
		} catch (org.springframework.web.server.ResponseStatusException e) {
			if (e.getStatusCode().value() == 409) {
				// 다른 곳이 먼저 결정했거나 아직 상태가 안 바뀐 경우: 이번 차례로 세지 않고 다음 폴링에서 다시 본다
				return null;
			}
			// 그 밖(코멘트가 꼭 필요한데 정책에 없음 등)은 다시 해도 같으므로 멈춘다
			return "승인 step " + stepId + "에 정책대로 결정하지 못했습니다: " + e.getReason();
		}
		visits.put(stepId, Integer.valueOf(visit));
		return null;
	}

	/** 승인 정책의 SQL 반영 대상(파일 패턴)에 맞는, 이 실행이 쓴 파일의 SQL. 없으면 null */
	private String unapprovedSql(String executionId, String workflowId) {
		for (Map<String, Object> policy : this.store.policies(workflowId)) {
			String action = (String) policy.get("actionJson");
			if (action == null || action.isBlank()) {
				continue;
			}
			try {
				JsonNode node = this.json.readTree(action);
				if (!"APPLY_SQL_FROM_FILES".equals(node.path("type").asText(""))) {
					continue;
				}
				List<WorkFlowFileEntry> written = new ArrayList<WorkFlowFileEntry>();
				for (WorkFlowFileEntry entry : this.fileStore.list(executionId)) {
					if ("WRITE".equals(entry.action())) {
						written.add(entry);
					}
				}
				String path = latestWritten(written, node.path("files").asText(""));
				if (path == null) {
					continue;
				}
				String text = new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
				String sql = String.join("\n", extractBlocks(text, node.path("block").asText("sql")));
				if (!sql.isBlank()) {
					return sql;
				}
			} catch (IOException e) {
				throw new IllegalStateException("DDL 문서의 SQL을 읽지 못했습니다: " + e.getMessage(), e);
			}
		}
		return null;
	}

	/**
	 * 승인 정책의 "결정 전에 할 일"을 합니다. 지금은 APPLY_SQL_FROM_FILES 하나입니다(설계 5.4).
	 *
	 * @return 실패 이유, 성공이면 null
	 */
	private String runAction(String executionId, String actionJson, StringBuilder applied, Map<String, Object> project) {
		try {
			JsonNode node = this.json.readTree(actionJson);
			String type = node.path("type").asText("");
			if (!"APPLY_SQL_FROM_FILES".equals(type)) {
				return "알 수 없는 할 일 종류입니다: " + type;
			}
			if (!"eval".equals(node.path("db").asText("eval"))) {
				return "할 일의 db는 eval만 쓸 수 있습니다.";
			}
			String pattern = node.path("files").asText("");
			String block = node.path("block").asText("sql");
			List<WorkFlowFileEntry> written = new ArrayList<WorkFlowFileEntry>();
			for (WorkFlowFileEntry entry : this.fileStore.list(executionId)) {
				if ("WRITE".equals(entry.action())) {
					written.add(entry);
				}
			}
			String path = latestWritten(written, pattern);
			if (path == null) {
				return "패턴 " + pattern + "에 맞는, 이 실행이 쓴 파일이 없습니다.";
			}
			String sql = String.join("\n", extractBlocks(new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8), block));
			if (sql.isBlank()) {
				return path + "에 ```" + block + " 블록이 없습니다.";
			}
			this.evalDb.applyScript(project, sql);
			if (applied.length() > 0) {
				applied.append('\n');
			}
			applied.append(sql);
			return null;
		} catch (IllegalStateException | IOException e) {
			return e.getMessage();
		}
	}

	// ------------------------------------------------------------------ 기록

	/** 끝난(또는 실패한) 실행의 토큰·시간·자체 판정을 회차 기록에 남긴다. */
	private void recordExecution(String runId, String taskId, int round, String executionId, String workflowId) {
		WorkFlowExecution execution = this.executionService.find(executionId);
		Map<String, Object> changes = new HashMap<String, Object>();
		changes.put("workflowStatus", execution.status().name());
		changes.put("elapsedMs", Long.valueOf(Duration.between(execution.createdAt(), execution.updatedAt()).toMillis()));
		List<String> ids = new ArrayList<String>();
		ids.add(executionId);
		for (Map<String, Object> total : this.metricStore.totalsOf(ids)) {
			changes.put("promptTokens", total.get("promptTokens"));
			changes.put("completionTokens", total.get("completionTokens"));
		}
		Map<String, Object> setting = this.store.workflowSetting(workflowId);
		if (setting != null && setting.get("selfVerdictPath") != null) {
			int[] counts = countVerdicts(execution.context(), (String) setting.get("selfVerdictPath"), (String) setting.get("selfVerdictField"));
			changes.put("selfPass", Integer.valueOf(counts[0]));
			changes.put("selfFail", Integer.valueOf(counts[1]));
			changes.put("selfBlocked", Integer.valueOf(counts[2]));
		}
		this.runStore.updateRunTask(runId, taskId, round, changes);
	}

	private void update(String runId, String taskId, int round, Object... keyValues) {
		Map<String, Object> changes = new HashMap<String, Object>();
		for (int i = 0; i + 1 < keyValues.length; i += 2) {
			changes.put((String) keyValues[i], keyValues[i + 1]);
		}
		this.runStore.updateRunTask(runId, taskId, round, changes);
	}

	private File requestDir(String runId, String taskId, int round) {
		return new File(this.projectBuildService.workRoot(), "bench/" + runId + "/" + taskId + "/" + round);
	}

	/** 요청서를 씁니다. 정답·확인 항목은 쓰지 않습니다. */
	private void writeRequest(File dir, Map<String, Object> task, Map<String, Object> project) {
		try {
			Files.createDirectories(dir.toPath());
			String text = requestText((String) task.get("requestText"), (String) project.get("projectId"), (String) project.get("baseRevision"));
			Files.write(new File(dir, "00.request.md").toPath(), text.getBytes(StandardCharsets.UTF_8));
		} catch (IOException e) {
			throw new IllegalStateException("요청 폴더를 만들지 못했습니다: " + e.getMessage(), e);
		}
	}

	private void sleep() {
		long millis = this.pollMillisOverride >= 0 ? this.pollMillisOverride : this.pollSeconds * 1000L;
		try {
			Thread.sleep(millis);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	/** 지금 평가가 도는 중인지(평가 화면이 쓴다) */
	public String currentRunId() {
		return this.currentRunId;
	}

	// ------------------------------------------------------------------ 순수 도우미(시험 대상)

	/** 요청서 글: 과제 요청문 + 엔진이 붙이는 프로젝트ID·프로젝트리비전 절 */
	static String requestText(String request, String projectId, String revision) {
		String text = request == null ? "" : request.stripTrailing();
		return text + "\n\n## 프로젝트ID\n" + projectId + "\n\n## 프로젝트리비전\n" + revision + "\n";
	}

	/** 글에서 ```언어 코드 블록 안의 내용을 차례로 모은다. */
	static List<String> extractBlocks(String text, String language) {
		List<String> blocks = new ArrayList<String>();
		Matcher m = Pattern.compile("```" + Pattern.quote(language) + "[ \\t]*\\r?\\n(.*?)```", Pattern.DOTALL).matcher(text);
		while (m.find()) {
			String body = m.group(1).strip();
			if (!body.isEmpty()) {
				blocks.add(body);
			}
		}
		return blocks;
	}

	/** 이 실행이 쓴 파일 중 패턴(glob)에 맞는 가장 최근(마지막에 쓴) 것의 경로. 없으면 null */
	static String latestWritten(List<WorkFlowFileEntry> written, String pattern) {
		PathMatcher matcher = FileSystems.getDefault().getPathMatcher("glob:" + pattern);
		WorkFlowFileEntry best = null;
		for (WorkFlowFileEntry entry : written) {
			if (matcher.matches(new File(entry.path()).toPath()) && (best == null || entry.lastAt().isAfter(best.lastAt()))) {
				best = entry;
			}
		}
		return best == null ? null : best.path();
	}

	/**
	 * 요청 폴더 안에서 패턴(요청 폴더 기준 상대경로 glob)에 맞는 가장 최근 것을 찾는다.
	 *
	 * @param directory true면 폴더, false면 파일을 찾는다
	 * @return 없으면 null
	 */
	static File latestMatch(File base, String pattern, boolean directory) {
		if (pattern == null || pattern.isBlank() || !base.isDirectory()) {
			return null;
		}
		PathMatcher matcher = FileSystems.getDefault().getPathMatcher("glob:" + pattern);
		File best = null;
		try (Stream<Path> walk = Files.walk(base.toPath(), 6)) {
			Iterator<Path> paths = walk.iterator();
			while (paths.hasNext()) {
				Path path = paths.next();
				if (path.equals(base.toPath()) || Files.isDirectory(path) != directory) {
					continue;
				}
				if (matcher.matches(base.toPath().relativize(path)) && (best == null || path.toFile().lastModified() >= best.lastModified())) {
					best = path.toFile();
				}
			}
		} catch (IOException e) {
			return null;
		}
		return best;
	}

	/**
	 * 실행 컨텍스트에서 자체 판정 수를 센다. path는 컨텍스트 루트에서 점(.)으로 내려가는 경로이고 목록을 가리킨다.
	 * 목록 항목마다 field 값이 PASS / FAIL / BLOCKED인 것을 센다.
	 *
	 * @return {PASS 수, FAIL 수, BLOCKED 수}
	 */
	@SuppressWarnings("unchecked")
	static int[] countVerdicts(Map<String, Object> context, String path, String field) {
		int[] counts = new int[3];
		Object node = context;
		for (String key : path.split("\\.")) {
			if (!(node instanceof Map)) {
				return counts;
			}
			node = ((Map<String, Object>) node).get(key);
		}
		if (!(node instanceof List)) {
			return counts;
		}
		String name = field == null || field.isBlank() ? "result" : field;
		for (Object item : (List<Object>) node) {
			Object value = item instanceof Map ? ((Map<String, Object>) item).get(name) : item;
			String verdict = value == null ? "" : String.valueOf(value).trim().toUpperCase();
			if ("PASS".equals(verdict)) {
				counts[0]++;
			} else if ("FAIL".equals(verdict)) {
				counts[1]++;
			} else if ("BLOCKED".equals(verdict)) {
				counts[2]++;
			}
		}
		return counts;
	}

}
