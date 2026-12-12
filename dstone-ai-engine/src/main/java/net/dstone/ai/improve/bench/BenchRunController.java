package net.dstone.ai.improve.bench;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import net.dstone.ai.common.security.RequesterContext;
import net.dstone.ai.improve.analysis.FailureStore;

/**
 * <pre>
 * 반복 평가 실행 API입니다. 경로가 /console/management/improve/** 인 까닭은 BenchConfigController와 같습니다(관리자 세션만, 답 격리).
 *
 *   POST   runs                        평가 시작 {purpose, label, projectId, taskIds, repeat, tokenLimit, definitionSetId}
 *   POST   projects/{id}/base-check    기준 리비전에서 돌려 보기(LLM 없이 채점만) {taskIds}
 *   GET    runs?limit=                 최근 평가 목록
 *   GET    runs/{id}                   평가 한 건(회차 기록 + 확인 결과 + 변별력 표시)
 *   POST   runs/{id}/resume            멈춘 평가 이어서 돌리기
 *   POST   runs/{id}/stop              도는 평가 멈추기
 *   POST   runs/{id}/judge             사람이 보는 항목의 판정 {taskId, round, groupId, seq, result(PASS|FAIL), message}
 * </pre>
 */
@RestController
@RequestMapping("/console/management/improve")
public class BenchRunController {

	@Autowired
	private BenchRunner runner;
	@Autowired
	private BenchRunStore runStore;
	@Autowired
	private BenchStore store;
	@Autowired
	private FailureStore failureStore;

	@PostMapping("/runs")
	@SuppressWarnings("unchecked")
	public ResponseEntity<Object> start(@RequestBody Map<String, Object> body, HttpServletRequest request) {
		try {
			Object repeat = body.get("repeat");
			Object limit = body.get("tokenLimit");
			String id = this.runner.start(text(body.get("purpose"), "BASELINE"), text(body.get("label"), null), text(body.get("projectId"), null),
				(List<String>) body.get("taskIds"), repeat instanceof Number ? ((Number) repeat).intValue() : 3,
				limit instanceof Number ? Long.valueOf(((Number) limit).longValue()) : null, text(body.get("definitionSetId"), null), RequesterContext.userOf(request));
			return this.started(id);
		} catch (IllegalArgumentException e) {
			return this.bad(e);
		}
	}

	@PostMapping("/projects/{projectId}/base-check")
	@SuppressWarnings("unchecked")
	public ResponseEntity<Object> baseCheck(@PathVariable String projectId, @RequestBody(required = false) Map<String, Object> body, HttpServletRequest request) {
		try {
			List<String> taskIds = body == null ? null : (List<String>) body.get("taskIds");
			return this.started(this.runner.startBaseRevisionCheck(projectId, taskIds, RequesterContext.userOf(request)));
		} catch (IllegalArgumentException e) {
			return this.bad(e);
		}
	}

	@GetMapping("/runs")
	public List<Map<String, Object>> runs(@RequestParam(defaultValue = "30") int limit) {
		return this.runStore.runs(Math.max(1, Math.min(limit, 200)));
	}

	@GetMapping("/runs/{runId}")
	public ResponseEntity<Object> run(@PathVariable String runId) {
		Map<String, Object> run = this.runStore.run(runId);
		if (run == null || run.isEmpty()) {
			return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
		}
		Map<String, Object> detail = new LinkedHashMap<String, Object>(run);
		detail.put("running", Boolean.valueOf(runId.equals(this.runner.currentRunId())));
		detail.put("tasks", this.runStore.runTasks(runId));
		detail.put("results", this.markIndistinct(run, this.store.results(runId, null)));
		detail.put("projectId", this.projectOf(runId));
		return ResponseEntity.ok((Object) detail);
	}

	@PostMapping("/runs/{runId}/resume")
	public ResponseEntity<Object> resume(@PathVariable String runId) {
		try {
			this.runner.resume(runId);
			return this.ok();
		} catch (IllegalArgumentException e) {
			return this.bad(e);
		}
	}

	@PostMapping("/runs/{runId}/rescore")
	public ResponseEntity<Object> rescore(@PathVariable String runId) {
		try {
			this.runner.rescore(runId);
			return this.ok();
		} catch (IllegalArgumentException e) {
			return this.bad(e);
		}
	}

	@PostMapping("/runs/{runId}/stop")
	public ResponseEntity<Object> stop(@PathVariable String runId) {
		this.runner.requestStop(runId);
		return this.ok();
	}

	/** 실패한 회차 하나를 실패 분석 Workflow로 분석합니다(body: {taskId, round}). 결과는 AI_IMPROVE_FAILURE에 남습니다. */
	@PostMapping("/runs/{runId}/analyze")
	public ResponseEntity<Object> analyze(@PathVariable String runId, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		try {
			Map<String, Object> answer = new LinkedHashMap<String, Object>();
			answer.put("ok", Boolean.TRUE);
			answer.put("executionId", this.runner.analyzeFailure(runId, text(body.get("taskId"), null), Integer.parseInt(String.valueOf(body.get("round"))),
				RequesterContext.userOf(request)));
			return ResponseEntity.ok((Object) answer);
		} catch (IllegalArgumentException e) {
			return this.bad(e);
		}
	}

	/** 실패 분석 기록 */
	@GetMapping("/failures")
	public ResponseEntity<Object> failures(@RequestParam(required = false) String runId) {
		return ResponseEntity.ok(this.failureStore.failures(runId, 200));
	}

	@PostMapping("/runs/{runId}/judge")
	public ResponseEntity<Object> judge(@PathVariable String runId, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		String result = text(body.get("result"), "");
		if (!"PASS".equals(result) && !"FAIL".equals(result)) {
			return this.bad(new IllegalArgumentException("판정은 PASS 또는 FAIL이어야 합니다."));
		}
		Object round = body.get("round");
		Object seq = body.get("seq");
		if (!(round instanceof Number) || !(seq instanceof Number) || text(body.get("taskId"), null) == null || text(body.get("groupId"), null) == null) {
			return this.bad(new IllegalArgumentException("taskId, round, groupId, seq가 필요합니다."));
		}
		boolean changed = this.store.judgeResult(runId, text(body.get("taskId"), null), ((Number) round).intValue(), text(body.get("groupId"), null), ((Number) seq).intValue(),
			result, RequesterContext.userOf(request), text(body.get("message"), null));
		if (!changed) {
			return this.bad(new IllegalArgumentException("사람이 확인할 항목이 아니라서 판정을 바꾸지 않았습니다."));
		}
		return this.ok();
	}

	// ------------------------------------------------------------------ 도우미

	/**
	 * 기준 리비전 확인(개발 결과 없이 채점)에서 과제 묶음의 항목이 통과했으면 indistinct=true로 표시합니다
	 * (개발하기 전에도 통과하므로 그 항목은 개발 성과를 가르지 못합니다). 회귀 묶음은 표시하지 않습니다.
	 */
	static List<Map<String, Object>> markIndistinct(Map<String, Object> run, List<Map<String, Object>> results, Set<String> regressionGroupIds) {
		boolean baseCheck = "SCORE_ONLY".equals(run.get("purpose"));
		List<Map<String, Object>> marked = new ArrayList<Map<String, Object>>();
		for (Map<String, Object> result : results) {
			Map<String, Object> copy = new LinkedHashMap<String, Object>(result);
			boolean indistinct = baseCheck && "PASS".equals(result.get("result")) && !regressionGroupIds.contains(result.get("groupId"));
			copy.put("indistinct", Boolean.valueOf(indistinct));
			copy.put("regression", Boolean.valueOf(regressionGroupIds.contains(result.get("groupId"))));
			marked.add(copy);
		}
		return marked;
	}

	private List<Map<String, Object>> markIndistinct(Map<String, Object> run, List<Map<String, Object>> results) {
		Set<String> regression = new HashSet<String>();
		Set<String> projects = new HashSet<String>();
		for (Map<String, Object> task : this.runStore.runTasks((String) run.get("runId"))) {
			Map<String, Object> def = this.store.task((String) task.get("taskId"));
			if (def != null && def.get("projectId") != null) {
				projects.add((String) def.get("projectId"));
			}
		}
		for (String projectId : projects) {
			for (Map<String, Object> group : this.store.groups(projectId)) {
				if (group.get("taskId") == null) {
					regression.add((String) group.get("groupId"));
				}
			}
		}
		return markIndistinct(run, results, regression);
	}

	/** 평가의 첫 과제가 속한 프로젝트(화면이 과제·묶음 이름을 읽을 때 쓴다) */
	private String projectOf(String runId) {
		for (Map<String, Object> task : this.runStore.runTasks(runId)) {
			Map<String, Object> def = this.store.task((String) task.get("taskId"));
			if (def != null && def.get("projectId") != null) {
				return (String) def.get("projectId");
			}
		}
		return null;
	}

	private static String text(Object value, String fallback) {
		return value == null || String.valueOf(value).isBlank() ? fallback : String.valueOf(value);
	}

	private ResponseEntity<Object> started(String runId) {
		Map<String, Object> answer = new LinkedHashMap<String, Object>();
		answer.put("ok", Boolean.TRUE);
		answer.put("runId", runId);
		return ResponseEntity.ok((Object) answer);
	}

	private ResponseEntity<Object> ok() {
		Map<String, Object> answer = new LinkedHashMap<String, Object>();
		answer.put("ok", Boolean.TRUE);
		return ResponseEntity.ok((Object) answer);
	}

	private ResponseEntity<Object> bad(IllegalArgumentException e) {
		Map<String, Object> body = new LinkedHashMap<String, Object>();
		body.put("status", Integer.valueOf(HttpStatus.BAD_REQUEST.value()));
		body.put("message", e.getMessage());
		return ResponseEntity.status(HttpStatus.BAD_REQUEST).body((Object) body);
	}

}
