package net.dstone.ai.improve.analysis;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.consts.Constants;
import net.dstone.ai.improve.bench.BenchRunStore;
import net.dstone.ai.improve.bench.BenchStore;
import net.dstone.ai.improve.bench.check.CheckItem;
import net.dstone.ai.runtime.workflow.execution.StepHistoryEntry;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.api.service.WorkFlowExecutionService;
import net.dstone.ai.runtime.workflow.file.WorkFlowFileEntry;
import net.dstone.ai.runtime.workflow.file.WorkFlowFileStore;
import net.dstone.ai.runtime.workflow.snapshot.StepSnapshotRecorder;
import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * 실패 분석 Workflow의 TOOL step이 쓰는 Tool입니다(LLM에게는 보이지 않음). 평가 회차 하나의 실패 근거를 모으고(collectFailure),
 * Agent의 분석을 저장합니다(saveFailure). 설계: .claude/docs/ai-engine-improve.md 6.1절.
 * </pre>
 */
@AiTool(stepOnly = true)
public class FailureTool extends BaseObject {

	/** 실패 항목·step 요약에 남기는 글자 수 */
	private static final int TEXT_MAX = 1000;
	private static final int STEP_TEXT_MAX = 300;
	/** 분석에 넘기는 실패 항목 수 */
	private static final int MAX_FAILED_CHECKS = 15;

	private final ObjectMapper json = new ObjectMapper();

	@Autowired
	private BenchStore benchStore;
	@Autowired
	private BenchRunStore runStore;
	@Autowired
	private FailureStore failureStore;
	@Autowired
	private WorkFlowFileStore fileStore;
	@Autowired
	private StepSnapshotRecorder snapshots;
	// 실행 서비스는 Tool 목록을 만든 뒤에 생기므로 늦게 받는다
	@Autowired
	@Lazy
	private WorkFlowExecutionService executionService;

	@Tool(description = "평가 회차 하나의 실패 근거를 모은다. {route: failed | none, failure}")
	public Map<String, Object> collectFailure(@ToolParam(description = "평가 실행 ID") String runId,
		@ToolParam(description = "과제 ID") String taskId, @ToolParam(description = "회차") int round) {
		Map<String, Object> row = this.runTask(runId, taskId, round);
		String executionId = (String) row.get("executionId");
		if (executionId == null) {
			throw new IllegalStateException("이 회차는 실행이 없습니다: " + taskId + " " + round);
		}
		Map<String, Object> task = this.benchStore.task(taskId);
		List<Map<String, Object>> failed = this.failedChecks(runId, taskId, round);
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		if (failed.isEmpty()) {
			result.put("route", "none");
			return result;
		}
		WorkFlowExecution execution = this.executionService.find(executionId);
		Map<String, Object> failure = new LinkedHashMap<String, Object>();
		failure.put("runId", runId);
		failure.put("taskId", taskId);
		failure.put("round", Integer.valueOf(round));
		failure.put("executionId", executionId);
		failure.put("projectId", task.get("projectId"));
		failure.put("definitionSetId", execution.definitionSetId());
		failure.put("request", task.get("requestText"));
		failure.put("failedChecks", failed);
		failure.put("steps", this.steps(executionId));
		failure.put("decisions", execution.context().get(Constants.WorkFlow.Context.DECISIONS));
		failure.put("writtenFiles", this.writtenFiles(executionId));
		File folder = this.snapshots.executionDir(execution.workflowId(), executionId).toFile();
		failure.put("snapshotDir", folder.isDirectory() ? folder.getAbsolutePath() : "");
		failure.put("sourceRoot", sourceRootOf(execution.context()));
		failure.put("categories", this.failureStore.categories());
		result.put("route", "failed");
		result.put("failure", failure);
		return result;
	}

	@Tool(description = "실패 분석 한 건을 저장한다. {failureId, categoryCd, confidence}")
	public Map<String, Object> saveFailure(@ToolParam(description = "collectFailure의 failure") Map<String, Object> failure,
		@ToolParam(description = "분석 Agent의 답") Map<String, Object> analysis,
		@ToolParam(description = "checkEvidence의 결과") Map<String, Object> evidence,
		@ToolParam(description = "분석한 Agent") String analyzedBy) {
		String categoryCd = text(analysis.get("categoryCd"));
		Map<String, Object> category = null;
		for (Map<String, Object> each : this.failureStore.categories()) {
			if (each.get("categoryCd").equals(categoryCd)) {
				category = each;
			}
		}
		if (category == null) {
			throw new IllegalArgumentException("없는 분류 코드입니다: " + categoryCd);
		}
		Map<String, Object> saved = new LinkedHashMap<String, Object>();
		saved.put("failureId", UUID.randomUUID().toString());
		for (String key : new String[] { "runId", "taskId", "round", "executionId", "projectId", "definitionSetId" }) {
			saved.put(key, failure.get(key));
		}
		for (String key : new String[] { "stageStepId", "directCause", "rootCause", "contributing", "fixProposal" }) {
			saved.put(key, text(analysis.get(key)));
		}
		saved.put("categoryCd", categoryCd);
		saved.put("symptom", text(analysis.get("symptom")) == null ? "(없음)" : text(analysis.get("symptom")));
		saved.put("preventable", Boolean.FALSE.equals(analysis.get("preventable")) ? "N" : "Y");
		saved.put("confidence", text(evidence.get("confidence")) == null ? "LOW" : text(evidence.get("confidence")));
		saved.put("fixKind", category.get("fixKind"));
		saved.put("analyzedBy", analyzedBy);
		try {
			saved.put("evidenceJson", this.json.writeValueAsString(evidence.get("evidence") == null ? new ArrayList<Object>() : evidence.get("evidence")));
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("증거를 저장할 수 없습니다: " + e.getMessage(), e);
		}
		this.failureStore.save(saved);
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("failureId", saved.get("failureId"));
		result.put("categoryCd", categoryCd);
		result.put("confidence", saved.get("confidence"));
		return result;
	}

	private Map<String, Object> runTask(String runId, String taskId, int round) {
		for (Map<String, Object> row : this.runStore.runTasks(runId)) {
			if (taskId.equals(row.get("taskId")) && ((Number) row.get("round")).intValue() == round) {
				return row;
			}
		}
		throw new IllegalArgumentException("없는 평가 회차입니다: " + runId + " " + taskId + " " + round);
	}

	/** 그 회차에서 통과하지 못한 확인 항목(기대값이 든 항목 정의 포함). 앞 항목 때문에 못 돈 것(NOT_RUN)은 뺍니다. */
	private List<Map<String, Object>> failedChecks(String runId, String taskId, int round) {
		List<Map<String, Object>> failed = new ArrayList<Map<String, Object>>();
		for (Map<String, Object> result : this.benchStore.results(runId, taskId)) {
			String state = (String) result.get("result");
			if (((Number) result.get("round")).intValue() != round || !("FAIL".equals(state) || "ERROR".equals(state) || "MANUAL_FAIL".equals(state))) {
				continue;
			}
			Map<String, Object> each = new LinkedHashMap<String, Object>();
			each.put("group", result.get("groupId"));
			int seq = ((Number) result.get("seq")).intValue();
			for (CheckItem item : this.benchStore.checkItems((String) result.get("groupId"))) {
				if (item.seq() == seq) {
					each.put("name", item.name());
					each.put("kind", item.kind());
					each.put("spec", cut(item.specJson(), TEXT_MAX));
				}
			}
			each.put("result", state);
			each.put("message", cut((String) result.get("message"), TEXT_MAX));
			each.put("actual", cut((String) result.get("actual"), TEXT_MAX));
			failed.add(each);
			if (failed.size() >= MAX_FAILED_CHECKS) {
				break;
			}
		}
		return failed;
	}

	private List<Map<String, Object>> steps(String executionId) {
		List<Map<String, Object>> steps = new ArrayList<Map<String, Object>>();
		for (StepHistoryEntry entry : this.executionService.history(executionId)) {
			Map<String, Object> step = new LinkedHashMap<String, Object>();
			step.put("stepId", entry.stepId());
			step.put("type", String.valueOf(entry.stepType()));
			step.put("ref", entry.ref());
			step.put("success", Boolean.valueOf(entry.success()));
			step.put("summary", cut(entry.success() ? entry.outputSummary() : entry.failureReason(), STEP_TEXT_MAX));
			steps.add(step);
		}
		return steps;
	}

	private List<String> writtenFiles(String executionId) {
		List<String> files = new ArrayList<String>();
		for (WorkFlowFileEntry entry : this.fileStore.list(executionId)) {
			if ("WRITE".equals(entry.action()) && !files.contains(entry.path())) {
				files.add(entry.path());
			}
		}
		return files;
	}

	private static String sourceRootOf(Map<String, Object> context) {
		Object state = context.get("state");
		Object revision = state instanceof Map<?, ?> map ? map.get("projectRevision") : null;
		Object root = revision instanceof Map<?, ?> found ? found.get("sourceRoot") : null;
		return root == null ? "" : String.valueOf(root);
	}

	private static String text(Object value) {
		return value == null || String.valueOf(value).isBlank() ? null : String.valueOf(value);
	}

	private static String cut(String value, int max) {
		return value == null || value.length() <= max ? value : value.substring(0, max) + "…";
	}

}
