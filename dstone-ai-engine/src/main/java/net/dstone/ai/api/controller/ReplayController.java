package net.dstone.ai.api.controller;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import jakarta.servlet.http.HttpServletRequest;

import net.dstone.ai.api.service.WorkFlowExecutionService;
import net.dstone.ai.common.security.ExecutionAccess;
import net.dstone.ai.common.security.RequesterContext;
import net.dstone.ai.runtime.replay.ReplayService;
import net.dstone.common.biz.BaseController;

/**
 * <pre>
 * step 재현 테스트 API입니다(실행 관리 > 진행 기록 > [재현테스트]). 규칙은 runtime.replay.ReplayService를 보십시오.
 * 거절하면 {status, message}를 돌려줍니다.
 * </pre>
 */
@RestController
@RequestMapping("/api/ai/replay")
public class ReplayController extends BaseController {

	@Autowired
	private ReplayService replayService;

	@Autowired
	private ExecutionAccess executionAccess;

	@Autowired
	private WorkFlowExecutionService workFlowExecutionService;

	/** 진행 기록 한 줄의 당시 IN/OUT과, 재현할 수 있는지입니다. */
	@GetMapping("/executions/{executionId}")
	public ResponseEntity<Object> detail(@PathVariable String executionId, @RequestParam String stepId, @RequestParam String executedAt, HttpServletRequest request) {
		try {
			this.executionAccess.checkRead(request, this.workFlowExecutionService.find(executionId));
			return ResponseEntity.ok((Object) this.replayService.detail(executionId, stepId, executedAt));
		} catch (ResponseStatusException e) {
			return this.rejected(e);
		}
	}

	/** 재현을 시작합니다. 본문: {stepId, executedAt} */
	@PostMapping("/executions/{executionId}")
	public ResponseEntity<Object> start(@PathVariable String executionId, @RequestBody Map<String, String> body, HttpServletRequest request) {
		try {
			this.executionAccess.checkRead(request, this.workFlowExecutionService.find(executionId));
			return ResponseEntity.ok((Object) this.replayService.start(executionId, String.valueOf(body.get("stepId")), String.valueOf(body.get("executedAt")), RequesterContext.userOf(request)));
		} catch (ResponseStatusException e) {
			return this.rejected(e);
		}
	}

	/** 재현의 상태와 결과입니다. */
	@GetMapping("/jobs/{replayId}")
	public ResponseEntity<Object> status(@PathVariable String replayId) {
		try {
			return ResponseEntity.ok((Object) this.replayService.status(replayId));
		} catch (ResponseStatusException e) {
			return this.rejected(e);
		}
	}

	/** 재현을 버립니다(돌고 있으면 중단). */
	@DeleteMapping("/jobs/{replayId}")
	public ResponseEntity<Object> discard(@PathVariable String replayId) {
		this.replayService.discard(replayId);
		return ResponseEntity.noContent().build();
	}

	private ResponseEntity<Object> rejected(ResponseStatusException e) {
		Map<String, Object> body = new LinkedHashMap<String, Object>();
		body.put("status", Integer.valueOf(e.getStatusCode().value()));
		body.put("message", e.getReason());
		return ResponseEntity.status(e.getStatusCode()).body((Object) body);
	}

}
