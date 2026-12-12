package net.dstone.ai.improve.bench;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import net.dstone.ai.common.security.RequesterContext;
import net.dstone.common.biz.BaseController;

/**
 * <pre>
 * 반복 평가 설정 API입니다. 화면은 관리자 > 엔진개선 > 평가 과제(/ai/admin/improve/task.html).
 *
 * 경로가 /api/**가 아니라 /console/management/improve/** 인 까닭: dstone-common의 ConsoleLoginFilter가
 * /console/management/** 를 관리자 로그인 세션에만 열어 줍니다. 평가 과제의 확인 항목과 기대값은 정답이라
 * 로그인 세션이 없는 브라우저(Agent가 쓰는 브라우저 Tool 포함)가 읽지 못해야 합니다(설계 5.7).
 *
 *   GET    options                          선택지(프로젝트·리비전·DB 이름, Workflow id)
 *   GET    projects                         평가 프로젝트 목록
 *   POST   projects                         프로젝트 저장(평가 DB 이름이 바뀌면 확인이 지워짐)
 *   POST   projects/{id}/confirm-db         평가 DB가 "평가 전용, 지워도 됨"임을 확인
 *   DELETE projects/{id}                    프로젝트 지우기(과제·묶음도 함께)
 *   GET    projects/{id}/tasks              과제 목록
 *   POST   tasks                            과제 저장
 *   DELETE tasks/{id}                       과제 지우기
 *   GET    projects/{id}/groups             확인 묶음 목록(항목 포함)
 *   POST   groups                           묶음 저장(항목은 통째로 바꿈)
 *   DELETE groups/{id}                      묶음 지우기
 *   GET    policies?workflowId=             승인 정책과 Workflow 평가 설정
 *   POST   policies                         승인 정책 한 줄 저장
 *   DELETE policies                         승인 정책 한 줄 지우기(workflowId, taskId, stepId, visit)
 *   POST   workflow-settings/{workflowId}   엔진 자체 판정 위치 저장
 * </pre>
 */
@RestController
@RequestMapping("/console/management/improve")
public class BenchConfigController extends BaseController {

	@Autowired
	private BenchStore store;
	@Autowired
	private BenchConfigService service;

	@GetMapping("/options")
	public Map<String, Object> options() {
		return this.service.options();
	}

	@GetMapping("/projects")
	public List<Map<String, Object>> projects() {
		return this.store.projects();
	}

	@PostMapping("/projects")
	public ResponseEntity<Object> saveProject(@RequestBody Map<String, Object> body, HttpServletRequest request) {
		try {
			this.service.saveProject(body, RequesterContext.userOf(request));
			return this.ok();
		} catch (IllegalArgumentException e) {
			return this.bad(e);
		}
	}

	@PostMapping("/projects/{projectId}/confirm-db")
	public ResponseEntity<Object> confirm(@PathVariable String projectId, HttpServletRequest request) {
		try {
			this.service.confirmEvalDb(projectId, RequesterContext.userOf(request));
			return this.ok();
		} catch (IllegalArgumentException e) {
			return this.bad(e);
		}
	}

	@DeleteMapping("/projects/{projectId}")
	public ResponseEntity<Object> deleteProject(@PathVariable String projectId) {
		try {
			this.store.deleteProject(projectId);
			return this.ok();
		} catch (IllegalArgumentException e) {
			return this.bad(e);
		}
	}

	@GetMapping("/projects/{projectId}/tasks")
	public List<Map<String, Object>> tasks(@PathVariable String projectId) {
		return this.store.tasks(projectId);
	}

	@PostMapping("/tasks")
	public ResponseEntity<Object> saveTask(@RequestBody Map<String, Object> body, HttpServletRequest request) {
		try {
			this.service.saveTask(body, RequesterContext.userOf(request));
			return this.ok();
		} catch (IllegalArgumentException e) {
			return this.bad(e);
		}
	}

	@DeleteMapping("/tasks/{taskId}")
	public ResponseEntity<Object> deleteTask(@PathVariable String taskId) {
		try {
			this.store.deleteTask(taskId);
			return this.ok();
		} catch (IllegalArgumentException e) {
			return this.bad(e);
		}
	}

	@GetMapping("/projects/{projectId}/groups")
	public List<Map<String, Object>> groups(@PathVariable String projectId) {
		List<Map<String, Object>> answer = new ArrayList<Map<String, Object>>();
		for (Map<String, Object> group : this.store.groups(projectId)) {
			Map<String, Object> row = new LinkedHashMap<String, Object>(group);
			row.put("checks", this.store.checks((String) group.get("groupId")));
			answer.add(row);
		}
		return answer;
	}

	@PostMapping("/groups")
	public ResponseEntity<Object> saveGroup(@RequestBody Map<String, Object> body) {
		try {
			this.service.saveGroup(body);
			return this.ok();
		} catch (IllegalArgumentException e) {
			return this.bad(e);
		}
	}

	@DeleteMapping("/groups/{groupId}")
	public ResponseEntity<Object> deleteGroup(@PathVariable String groupId) {
		try {
			this.store.deleteGroup(groupId);
			return this.ok();
		} catch (IllegalArgumentException e) {
			return this.bad(e);
		}
	}

	@GetMapping("/policies")
	public Map<String, Object> policies(@RequestParam String workflowId) {
		Map<String, Object> answer = new LinkedHashMap<String, Object>();
		answer.put("policies", this.store.policies(workflowId));
		answer.put("setting", this.store.workflowSetting(workflowId));
		return answer;
	}

	@PostMapping("/policies")
	public ResponseEntity<Object> savePolicy(@RequestBody Map<String, Object> body) {
		try {
			this.service.savePolicy(body);
			return this.ok();
		} catch (IllegalArgumentException e) {
			return this.bad(e);
		}
	}

	@DeleteMapping("/policies")
	public ResponseEntity<Object> deletePolicy(@RequestParam String workflowId, @RequestParam String taskId, @RequestParam String stepId, @RequestParam int visit) {
		try {
			this.store.deletePolicy(workflowId, taskId, stepId, visit);
			return this.ok();
		} catch (IllegalArgumentException e) {
			return this.bad(e);
		}
	}

	@PostMapping("/workflow-settings/{workflowId}")
	public ResponseEntity<Object> saveSetting(@PathVariable String workflowId, @RequestBody Map<String, Object> body) {
		try {
			this.service.saveWorkflowSetting(workflowId, body);
			return this.ok();
		} catch (IllegalArgumentException e) {
			return this.bad(e);
		}
	}

	// ------------------------------------------------------------------ 도우미

	private ResponseEntity<Object> ok() {
		Map<String, Object> answer = new LinkedHashMap<String, Object>();
		answer.put("ok", Boolean.TRUE);
		return ResponseEntity.ok((Object) answer);
	}

	/** 검사에 걸린 것은 400과 이유로 돌려줍니다(화면에 그대로 보입니다). */
	private ResponseEntity<Object> bad(IllegalArgumentException e) {
		Map<String, Object> body = new LinkedHashMap<String, Object>();
		body.put("status", Integer.valueOf(HttpStatus.BAD_REQUEST.value()));
		body.put("message", e.getMessage());
		return ResponseEntity.status(HttpStatus.BAD_REQUEST).body((Object) body);
	}

}
