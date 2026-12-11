package net.dstone.ai.runtime.replay;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

import net.dstone.ai.common.consts.StepType;
import net.dstone.ai.common.definition.agent.AgentDefinition;
import net.dstone.ai.common.definition.workflow.WorkFlowDefinition;
import net.dstone.ai.common.definition.workflow.step.AgentStepDefinition;
import net.dstone.ai.common.definition.workflow.step.ApprovalStepDefinition;
import net.dstone.ai.common.definition.workflow.step.RouterStepDefinition;
import net.dstone.ai.common.definition.workflow.step.StepDefinition;
import net.dstone.ai.common.definition.workflow.step.SupervisorStepDefinition;
import net.dstone.ai.common.definition.workflow.step.ToolStepDefinition;
import net.dstone.ai.runtime.definitionset.DefinitionSets;
import net.dstone.ai.runtime.step.AgentStepExecutor;
import net.dstone.ai.runtime.step.RouterStepExecutor;
import net.dstone.ai.runtime.step.StepOutcome;
import net.dstone.ai.runtime.step.SupervisorStepExecutor;
import net.dstone.ai.runtime.step.ToolStepExecutor;
import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.runtime.workflow.execution.StepHistoryEntry;
import net.dstone.ai.runtime.workflow.execution.WorkFlowContext;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecutionStore;
import net.dstone.ai.runtime.workflow.snapshot.FileChanges;
import net.dstone.ai.runtime.workflow.snapshot.StepSnapshotRecorder;
import net.dstone.common.core.BaseObject;
import net.dstone.common.utils.LogUtil;

/**
 * <pre>
 * step 재현 테스트입니다(실행 관리 > 진행 기록 > [재현테스트]).
 *
 *   detail()  진행 기록 한 줄의 당시 IN/OUT을 step 스냅숏에서 읽어 보여 주고, 재현할 수 있는지 알려 줍니다.
 *   start()   당시 입력으로 그 step 하나를 지금의 정의로 다시 돌립니다. 끝날 때까지 기다리지 않습니다.
 *
 * 원본을 바꾸지 않습니다.
 *   - 실행 상태, 진행 기록, 산출 문서 DB, step 스냅숏은 읽기만 합니다. 대화 기억도 쓰지 않습니다.
 *   - 파일은 당시 모양을 복사한 격리 사본에만 씁니다. 바깥을 바꿀 수 있는 Tool은 실행하지 않습니다(ReplayGate).
 *
 * 재현은 휘발성입니다.
 *   - 사본은 {APP_HOME}/LOGS/dstone-ai-engine/replay/{서버 포트}/ 아래에 만들고, 끝나면(성공·실패·중단) 바로 지웁니다.
 *     남은 것은 다음 기동 때 비웁니다.
 *   - 결과는 메모리에만 두고, 화면이 지우라고 하거나 result-ttl-minutes(기본 30분)가 지나면 버립니다.
 * </pre>
 */
@Service
public class ReplayService extends BaseObject {

	private static final String PREFIX = "dstone.ai.workflow.replay.";

	private static final String RUNNING = "RUNNING";
	private static final String DONE = "DONE";
	private static final String FAILED = "FAILED";

	@Autowired
	private Environment environment;
	@Autowired
	private WorkFlowExecutionStore executionStore;
	@Autowired
	/** 재현은 일부러 지금 등록된 정의(현재 묶음)로 돕니다. 정의를 고친 뒤 "고쳐졌나"를 보려는 기능이라, 실행이 시작할 때의 묶음으로 고정하지 않습니다. */
	private DefinitionSets definitionSets;
	@Autowired
	private StepSnapshotRecorder recorder;
	@Autowired
	private ReplayGate gate;
	@Autowired
	private AgentStepExecutor agentStepExecutor;
	@Autowired
	private SupervisorStepExecutor supervisorStepExecutor;
	@Autowired
	private RouterStepExecutor routerStepExecutor;
	@Autowired
	private ToolStepExecutor toolStepExecutor;

	/** 재현 id → 상태와 결과(메모리에만) */
	private final Map<String, Job> jobs = new ConcurrentHashMap<String, Job>();

	private ExecutorService executor;
	private ScheduledExecutorService sweeper;

	/** 재현 한 건입니다. */
	private static final class Job {
		private final String id;
		private volatile String status = RUNNING;
		private volatile Map<String, Object> result;
		private volatile boolean discarded;
		private volatile long finishedAt;
		private volatile Future<?> future;

		private Job(String id) {
			this.id = id;
		}
	}

	/** 진행 기록 한 줄과 거기에 딸린 것들입니다. */
	private static final class Target {
		private WorkFlowExecution execution;
		private StepHistoryEntry history;
		private String stepId;
		/** 스냅숏 폴더(없으면 null) */
		private Path snapshot;
		private Map<String, Object> manifest;
		/** 지금 정의의 step(없으면 null) */
		private StepDefinition step;
		/** 지금 정의의 Agent(Agent step이 아니면 null) */
		private AgentDefinition agent;
		private final List<String> reasons = new ArrayList<String>();
		private final List<String> warnings = new ArrayList<String>();
	}

	@PostConstruct
	public void init() {
		int threads = Integer.parseInt(this.environment.getProperty(PREFIX + "threads", "1"));
		final AtomicInteger seq = new AtomicInteger();
		ThreadFactory factory = new ThreadFactory() {
			@Override
			public Thread newThread(Runnable runnable) {
				Thread thread = new Thread(runnable, "dstone-ai-replay-" + seq.incrementAndGet());
				thread.setDaemon(true);
				return thread;
			}
		};
		this.executor = Executors.newFixedThreadPool(Math.max(1, threads), factory);
		this.sweeper = Executors.newSingleThreadScheduledExecutor(factory);
		this.sweeper.scheduleWithFixedDelay(new Runnable() {
			@Override
			public void run() {
				ReplayService.this.expire();
			}
		}, 1, 1, TimeUnit.MINUTES);
		// 지난 기동이 남긴 사본을 비웁니다.
		deleteQuietly(this.root());
	}

	@PreDestroy
	public void shutdown() {
		this.executor.shutdownNow();
		this.sweeper.shutdownNow();
		deleteQuietly(this.root());
	}

	public boolean enabled() {
		return Boolean.parseBoolean(this.environment.getProperty(PREFIX + "enabled", "true"));
	}

	/** 사본의 뿌리입니다. 같은 서버에 띄운 다른 포트의 엔진과 겹치지 않게 포트로 나눕니다. */
	Path root() {
		String root = this.environment.getProperty(PREFIX + "root");
		if (root == null || root.isBlank()) {
			root = System.getProperty("APP_HOME", ".") + "/LOGS/dstone-ai-engine/replay";
		}
		return Path.of(root, this.environment.getProperty("server.port", "0")).toAbsolutePath().normalize();
	}

	/* ---------------------------------------------------------------------------------------------
	 * 당시 IN/OUT
	 * ------------------------------------------------------------------------------------------- */

	/**
	 * @param executionId   실행 id
	 * @param historyStepId 진행 기록의 step id(forEach면 "id[0]")
	 * @param executedAt    진행 기록의 시각(ISO-8601)
	 * @return {history, definition, record, replay: {possible, reasons, warnings}}
	 */
	public Map<String, Object> detail(String executionId, String historyStepId, String executedAt) {
		Target target = this.target(executionId, historyStepId, executedAt);
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		Map<String, Object> history = new LinkedHashMap<String, Object>();
		history.put("stepId", target.history.stepId());
		history.put("stepType", target.history.stepType());
		history.put("ref", target.history.ref());
		history.put("success", Boolean.valueOf(target.history.success()));
		history.put("durationMs", Long.valueOf(target.history.durationMs()));
		history.put("output", target.history.outputSummary());
		history.put("failureReason", target.history.failureReason());
		history.put("executedAt", target.history.executedAt().toString());
		result.put("history", history);
		result.put("definition", this.definitionOf(target));
		Map<String, Object> record = null;
		if (target.snapshot != null) {
			try {
				record = new ReplayRecordView().read(target.snapshot, target.manifest);
			} catch (IOException e) {
				target.warnings.add("step 기록을 읽지 못했습니다: " + e.getMessage());
			}
		}
		result.put("record", record);
		Map<String, Object> replay = new LinkedHashMap<String, Object>();
		replay.put("possible", Boolean.valueOf(target.reasons.isEmpty()));
		replay.put("reasons", target.reasons);
		replay.put("warnings", target.warnings);
		result.put("replay", replay);
		return result;
	}

	private Map<String, Object> definitionOf(Target target) {
		if (target.step == null) {
			return null;
		}
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("name", target.step.name());
		result.put("type", target.step.type());
		result.put("ref", StepDefinition.refOf(target.step));
		if (target.agent != null) {
			result.put("description", target.agent.description());
			result.put("tools", target.agent.toolNames());
		}
		return result;
	}

	/** 진행 기록 한 줄, 그 스냅숏, 지금의 정의를 찾고 재현할 수 있는지 살핍니다. */
	@SuppressWarnings("unchecked")
	private Target target(String executionId, String historyStepId, String executedAt) {
		Target target = new Target();
		try {
			target.execution = this.executionStore.find(executionId);
		} catch (IllegalArgumentException e) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
		}
		long at;
		try {
			at = Instant.parse(executedAt).toEpochMilli();
		} catch (RuntimeException e) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "executedAt이 시각 모양이 아닙니다: " + executedAt);
		}
		Instant previous = null;
		for (StepHistoryEntry entry : this.executionStore.findHistory(executionId)) {
			if (!entry.stepId().equals(historyStepId)) {
				continue;
			}
			if (entry.executedAt().toEpochMilli() == at) {
				target.history = entry;
				break;
			}
			previous = entry.executedAt();
		}
		if (target.history == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "진행 기록에 없는 줄입니다: " + historyStepId + " " + executedAt);
		}
		target.stepId = historyStepId.replaceAll("\\[\\d+\\]$", "");

		// 이 줄의 스냅숏: 같은 step의 앞 줄보다 뒤에, 이 줄의 시각까지 끝난 것 가운데 마지막 것
		Instant upper = target.history.executedAt().plusSeconds(2);
		Instant best = null;
		for (Map<String, Object> manifest : this.recorder.list(target.execution.workflowId(), executionId)) {
			if (!"step".equals(manifest.get("kind")) || !historyStepId.equals(manifest.get("stepId")) || manifest.get("endedAt") == null) {
				continue;
			}
			Instant ended = Instant.parse(String.valueOf(manifest.get("endedAt")));
			if (ended.isAfter(upper) || (previous != null && !ended.isAfter(previous)) || (best != null && !ended.isAfter(best))) {
				continue;
			}
			best = ended;
			target.manifest = manifest;
			target.snapshot = this.recorder.find(target.execution.workflowId(), executionId, String.valueOf(manifest.get("name")));
		}

		try {
			WorkFlowDefinition workflow = this.definitionSets.current().resolveWorkflow(target.execution.workflowId(), target.execution.caller());
			for (StepDefinition step : workflow.steps()) {
				if (step.id().equals(target.stepId)) {
					target.step = step;
				}
			}
			String agentId = agentIdOf(target.step);
			if (agentId != null) {
				target.agent = this.definitionSets.current().resolveAgent(agentId, target.execution.caller());
			}
		} catch (RuntimeException e) {
			target.reasons.add("지금의 정의를 읽지 못했습니다: " + e.getMessage());
		}
		this.judge(target);
		return target;
	}

	/** 재현할 수 없는 이유(reasons)와 알아 둘 것(warnings)을 채웁니다. */
	@SuppressWarnings("unchecked")
	private void judge(Target target) {
		if (!this.enabled()) {
			target.reasons.add("재현 테스트가 꺼져 있습니다(" + PREFIX + "enabled).");
		}
		if (target.history.stepType() == StepType.APPROVAL) {
			target.reasons.add("승인 step은 사람의 결정이라 재현하지 않습니다.");
			return;
		}
		if (target.step == null) {
			target.reasons.add("지금의 Workflow 정의에 이 step이 없습니다.");
			return;
		}
		if (target.step.type() != target.history.stepType()) {
			target.reasons.add("당시와 지금의 step 종류가 다릅니다(" + target.history.stepType() + " → " + target.step.type() + ").");
			return;
		}
		if (!StepDefinition.refOf(target.step).equals(target.history.ref())) {
			target.warnings.add("당시에는 " + target.history.ref() + "였고 지금 정의는 " + StepDefinition.refOf(target.step) + "입니다. 지금 것으로 돌립니다.");
		}
		if (target.snapshot == null) {
			target.reasons.add("이 줄의 step 기록(스냅숏)이 없습니다. 기록 기능을 넣기 전의 실행이거나, 보관 기간이 지났거나, 기록이 꺼져 있었습니다.");
			return;
		}
		if (target.step instanceof ToolStepDefinition tool && !this.gate.allowed(tool.tool())) {
			target.reasons.add(tool.tool() + " Tool은 바깥을 바꿀 수 있어 재현하지 않습니다.");
		}
		// Sub Agent(그 아래의 Sub Agent 포함) 호출은 재현 때도 됩니다. 그 안의 Tool 호출이 따로 막힙니다.
		Set<String> subAgents = new LinkedHashSet<String>();
		this.collectSubAgents(target.agent, subAgents);
		Set<String> blocked = new LinkedHashSet<String>();
		try {
			Object tools = ReplayRecordView.json(target.snapshot.resolve(StepSnapshotRecorder.TOOLS_FILE));
			if (tools instanceof Map<?, ?> map && map.get("calls") instanceof List<?> calls) {
				for (Object item : calls) {
					Map<String, Object> call = (Map<String, Object>) item;
					String name = String.valueOf(call.get("name"));
					if (Boolean.TRUE.equals(call.get("ok")) && !this.gate.allowed(name) && !subAgents.contains(name)) {
						blocked.add(name);
					}
				}
			}
		} catch (IOException e) {
			target.warnings.add("당시 Tool 호출 목록을 읽지 못했습니다: " + e.getMessage());
		}
		if (!blocked.isEmpty() && !(target.step instanceof ToolStepDefinition)) {
			target.reasons.add("당시 이 step은 재현 때 막는 Tool을 썼습니다: " + String.join(", ", blocked));
		}
		if (target.agent != null) {
			for (String entry : target.agent.requiredTools()) {
				boolean possible = false;
				for (String name : entry.split("\\|")) {
					possible = possible || this.gate.allowed(name.strip()) || subAgents.contains(name.strip());
				}
				if (!possible) {
					target.reasons.add("Agent가 꼭 성공해야 하는 Tool " + entry + "은 재현 때 막습니다.");
				}
			}
		}
		Object inputs = target.manifest.get("inputs");
		if (inputs instanceof List<?> list) {
			for (Object item : list) {
				Map<String, Object> input = (Map<String, Object>) item;
				if (!Boolean.TRUE.equals(input.get("copied")) && "dir".equals(input.get("type")) && !String.valueOf(input.get("reason")).startsWith("같은 경로")) {
					target.warnings.add("폴더 " + input.get("path") + "는 당시 사본이 없어 지금 내용을 읽습니다. 여기에 쓰는 호출은 막힙니다.");
				}
			}
		}
		if (Boolean.TRUE.equals(target.manifest.get("truncated"))) {
			target.warnings.add("당시 기록이 용량 상한에 걸려 일부 파일이 빠져 있습니다.");
		}
		if (target.agent != null) {
			target.warnings.add("LLM은 같은 입력에도 답이 달라질 수 있습니다. 대화 기억(memory)은 쓰지 않습니다.");
		}
	}

	private void collectSubAgents(AgentDefinition agent, Set<String> result) {
		if (agent == null) {
			return;
		}
		for (String id : agent.subAgentIds()) {
			if (result.add(id)) {
				this.collectSubAgents(this.definitionSets.current().agents().get(id), result);
			}
		}
	}

	private static String agentIdOf(StepDefinition step) {
		if (step instanceof AgentStepDefinition agent) {
			return agent.agent();
		}
		if (step instanceof SupervisorStepDefinition supervisor) {
			return supervisor.agent();
		}
		if (step instanceof RouterStepDefinition router) {
			return router.agent();
		}
		return null;
	}

	/* ---------------------------------------------------------------------------------------------
	 * 재현 실행
	 * ------------------------------------------------------------------------------------------- */

	/**
	 * 재현을 시작합니다.
	 *
	 * @return {replayId, status}
	 */
	public Map<String, Object> start(String executionId, String historyStepId, String executedAt, String user) {
		final Target target = this.target(executionId, historyStepId, executedAt);
		if (!target.reasons.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, String.join(" ", target.reasons));
		}
		int maxJobs = Integer.parseInt(this.environment.getProperty(PREFIX + "max-jobs", "5"));
		int running = 0;
		for (Job job : this.jobs.values()) {
			running += RUNNING.equals(job.status) ? 1 : 0;
		}
		if (running >= maxJobs) {
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "돌고 있는 재현이 많습니다(" + running + "건). 끝난 뒤 다시 시도하십시오.");
		}
		final Job job = new Job(StepRef.REPLAY_PREFIX + UUID.randomUUID());
		this.jobs.put(job.id, job);
		LogUtil.sysout("dstone-ai-engine replay: [" + job.id + "] " + executionId + "/" + historyStepId + " 시작(" + user + ")");
		job.future = this.executor.submit(new Runnable() {
			@Override
			public void run() {
				ReplayService.this.runJob(job, target);
			}
		});
		return this.status(job.id);
	}

	/** @return {replayId, status, result} */
	public Map<String, Object> status(String replayId) {
		Job job = this.jobs.get(replayId);
		if (job == null || job.discarded) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "재현 결과가 없습니다. 지웠거나 보관 시간이 지났습니다.");
		}
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("replayId", job.id);
		result.put("status", job.status);
		result.put("result", job.result);
		return result;
	}

	/**
	 * 재현을 버립니다. 돌고 있으면 중단을 요청합니다(진행 중인 LLM 호출은 바로 끊기지 않을 수 있지만, 이후 Tool 호출은 모두 거절합니다).
	 * 사본은 스레드가 끝나면서 지웁니다. 없는 id는 그냥 지나갑니다.
	 */
	public void discard(String replayId) {
		Job job = this.jobs.get(replayId);
		if (job == null) {
			return;
		}
		job.discarded = true;
		this.gate.close(job.id);
		Future<?> future = job.future;
		if (future != null) {
			future.cancel(true);
		}
		this.jobs.remove(replayId);
	}

	private void runJob(Job job, Target target) {
		Path dir = this.root().resolve(job.id);
		long start = System.currentTimeMillis();
		StepRef stepRef = new StepRef(job.id, target.stepId);
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		try {
			if (job.discarded) {
				return;
			}
			Object input = ReplayRecordView.json(target.snapshot.resolve(StepSnapshotRecorder.INPUT_FILE));
			ReplaySandbox sandbox = sandboxOf(dir, target.snapshot, target.manifest);
			this.gate.open(job.id, sandbox);
			this.recorder.beginTrace(stepRef);
			StepOutcome outcome = null;
			String error = null;
			try {
				outcome = this.runStep(job.id, target, input);
				error = outcome.error();
			} catch (RuntimeException e) {
				error = e.getMessage() == null ? e.toString() : e.getMessage();
			} finally {
				// 여기서부터 늦게 오는 Tool 호출(백그라운드 Sub Agent)은 거절해서 사본이 더 바뀌지 않게 합니다.
				this.gate.close(job.id);
			}
			result.put("success", Boolean.valueOf(outcome != null && outcome.success()));
			result.put("output", outcome == null ? null : outcome.output());
			result.put("error", error);
			result.put("trace", this.recorder.endTrace(stepRef));
			result.put("changes", changesOf(sandbox));
			result.put("durationMs", Long.valueOf(System.currentTimeMillis() - start));
			job.result = result;
			job.status = DONE;
		} catch (IOException | RuntimeException e) {
			result.put("success", Boolean.FALSE);
			result.put("error", "재현을 준비하거나 정리하지 못했습니다: " + e.getMessage());
			job.result = result;
			job.status = FAILED;
		} finally {
			this.gate.close(job.id);
			this.recorder.endTrace(stepRef);
			// 중단 표시가 남아 있으면 지우기가 실패할 수 있어 먼저 거둡니다.
			Thread.interrupted();
			deleteQuietly(dir);
			job.finishedAt = System.currentTimeMillis();
			LogUtil.sysout("dstone-ai-engine replay: [" + job.id + "] " + job.status + " (" + (job.finishedAt - start) + "ms, 사본 삭제)");
		}
	}

	@SuppressWarnings("unchecked")
	private StepOutcome runStep(String replayId, Target target, Object input) {
		// sessionId가 null이라 대화 기억을 쓰지 않습니다. 이 실행은 저장하지 않습니다.
		WorkFlowExecution execution = WorkFlowExecution.start(replayId, target.execution.workflowId(), target.execution.caller(), null,
			WorkFlowContext.create(input, target.execution.workflowId(), null));
		switch (target.step) {
			case AgentStepDefinition agent:
				return this.agentStepExecutor.run(execution, agent, input);
			case SupervisorStepDefinition supervisor:
				return this.supervisorStepExecutor.run(execution, supervisor, input);
			case RouterStepDefinition router:
				return this.routerStepExecutor.run(execution, router, input);
			case ToolStepDefinition tool:
				return this.toolStepExecutor.run(execution, tool, (Map<String, Object>) input);
			case ApprovalStepDefinition approval:
				throw new IllegalStateException("승인 step은 재현하지 않습니다.");
		}
	}

	/**
	 * 스냅숏에서 격리 사본을 만듭니다. 순서: 통째로 복사해 둔 폴더(바깥 것 먼저) → 복사해 둔 입력 파일 → step을 시작할 때 없던 입력 경로
	 * → 파일 Tool이 건드린 파일의 처음 내용.
	 */
	@SuppressWarnings("unchecked")
	static ReplaySandbox sandboxOf(Path dir, Path snapshot, Map<String, Object> manifest) throws IOException {
		ReplaySandbox sandbox = new ReplaySandbox(dir);
		List<Map<String, Object>> inputs = new ArrayList<Map<String, Object>>();
		if (manifest.get("inputs") instanceof List<?> list) {
			inputs.addAll((List<Map<String, Object>>) list);
		}
		inputs.sort(new java.util.Comparator<Map<String, Object>>() {
			@Override
			public int compare(Map<String, Object> a, Map<String, Object> b) {
				return Integer.compare(String.valueOf(a.get("path")).length(), String.valueOf(b.get("path")).length());
			}
		});
		for (String type : new String[] { "dir", "file", "missing" }) {
			for (Map<String, Object> item : inputs) {
				if (!type.equals(item.get("type"))) {
					continue;
				}
				if ("missing".equals(type)) {
					sandbox.add(String.valueOf(item.get("path")), null);
				} else if (Boolean.TRUE.equals(item.get("copied"))) {
					sandbox.add(String.valueOf(item.get("path")), ReplayRecordView.stored(snapshot, item.get("stored")));
				}
			}
		}
		if (manifest.get("files") instanceof List<?> files) {
			for (Object value : files) {
				Map<String, Object> file = (Map<String, Object>) value;
				Path before = ReplayRecordView.stored(snapshot, file.get("before"));
				if (before != null && Files.isRegularFile(before)) {
					sandbox.add(String.valueOf(file.get("path")), before);
				} else if (Boolean.FALSE.equals(file.get("existed"))) {
					sandbox.add(String.valueOf(file.get("path")), null);
				}
			}
		}
		return sandbox;
	}

	/** 사본에서 바뀐 파일을 원래 경로로 알려 줍니다. */
	private static List<Map<String, Object>> changesOf(ReplaySandbox sandbox) throws IOException {
		ReplayRecordView view = new ReplayRecordView();
		List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
		for (ReplaySandbox.Mapping mapping : sandbox.mappings()) {
			String original = mapping.original().toString().replace('\\', '/');
			for (FileChanges.Change change : FileChanges.compare(mapping.pristine(), mapping.copy(), Set.<String>of())) {
				String path = change.relative().isEmpty() ? original : original + "/" + change.relative();
				result.add(view.change(path, change.status(), change.before(), change.after()));
			}
		}
		return result;
	}

	/** 보관 시간이 지난 결과를 버립니다. */
	private void expire() {
		long ttl = Long.parseLong(this.environment.getProperty(PREFIX + "result-ttl-minutes", "30")) * 60_000L;
		long now = System.currentTimeMillis();
		for (Job job : this.jobs.values()) {
			if (!RUNNING.equals(job.status) && now - job.finishedAt > ttl) {
				this.jobs.remove(job.id);
			}
		}
	}

	/** 폴더를 지웁니다. 링크는 따라가지 않습니다. */
	private static void deleteQuietly(Path dir) {
		if (!Files.exists(dir)) {
			return;
		}
		try {
			Files.walkFileTree(dir, new SimpleFileVisitor<Path>() {
				@Override
				public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
					Files.delete(file);
					return FileVisitResult.CONTINUE;
				}

				@Override
				public FileVisitResult postVisitDirectory(Path folder, IOException e) throws IOException {
					Files.delete(folder);
					return FileVisitResult.CONTINUE;
				}
			});
		} catch (IOException | RuntimeException e) {
			LogUtil.sysout("dstone-ai-engine replay: 사본을 지우지 못했습니다(" + dir + "): " + e.getMessage());
		}
	}

}
