package net.dstone.ai.sm.security;

import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import net.dstone.ai.api.service.WorkFlowExecutionService;
import net.dstone.ai.api.dto.PendingApproval;
import net.dstone.ai.common.security.ExecutionAccessPolicy;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.sm.common.SmSettings;
import net.dstone.ai.sm.common.SmStore;
import net.dstone.ai.sm.request.SmRequestService;
import net.dstone.ai.sm.request.SmStatus;
import net.dstone.ai.sm.run.SmRunService;

/**
 * <pre>
 * 업무 요청에 딸린 실행의 권한입니다.
 * - 본 실행: 설계자와 개발자가 조작하고, 승인은 그 step의 approverRole에 맞는 담당자만 합니다.
 * - 검토용 실행: 전산 담당자가 조작합니다. 승인해 설계로 넘기지 않고, 중지만 할 수 있습니다.
 * - 관리자 전용 결정(admin-only-decisions)은 담당자가 보낼 수 없습니다. 관리자는 이 정책을 거치지 않습니다.
 * </pre>
 */
@Component
public class SmAccessPolicy implements ExecutionAccessPolicy {

	@Autowired
	private SmStore store;
	@Autowired
	private SmSettings settings;
	@Autowired
	private SmRequestService requestService;
	@Autowired
	private WorkFlowExecutionService executionService;

	@Override
	public boolean covers(WorkFlowExecution execution) {
		return this.ownerOf(execution) != null;
	}

	@Override
	public String denyRead(WorkFlowExecution execution, String userId) {
		Map<String, Object> owner = this.ownerOf(execution);
		return userId.equals(owner.get("opsId")) || userId.equals(owner.get("architectId")) || userId.equals(owner.get("developerId"))
			? null : "이 요청의 담당자만 볼 수 있습니다.";
	}

	@Override
	public String denyDownload(WorkFlowExecution execution, String userId) {
		Map<String, Object> owner = this.ownerOf(execution);
		return userId.equals(owner.get("architectId")) || userId.equals(owner.get("developerId")) ? null : "이 요청의 설계자나 개발자만 받을 수 있습니다.";
	}

	/** 검토용 실행은 전산 담당자가(현업의 답이나 확정을 기다리는 동안은 아무도 못 함), 본 실행은 지금 단계의 담당자(설계는 설계자, 개발은 개발자)가 조작합니다. */
	@Override
	public String denyOperate(WorkFlowExecution execution, String userId) {
		Map<String, Object> owner = this.ownerOf(execution);
		if (SmRunService.REVIEW.equals(owner.get("runType"))) {
			return userId.equals(owner.get("opsId")) ? SmStatus.lockReason(owner.get("status")) : "이 요청의 전산 담당자만 할 수 있습니다.";
		}
		if (this.isDeveloperStage(execution, owner)) {
			return userId.equals(owner.get("developerId")) ? null : "개발 단계입니다. 개발자(" + owner.get("developerId") + ")만 할 수 있습니다.";
		}
		return userId.equals(owner.get("architectId")) ? null : "설계 단계입니다. 설계자(" + owner.get("architectId") + ")만 할 수 있습니다.";
	}

	/** 승인을 기다리면 그 승인의 담당 쪽, 아니면 요청 상태로 지금 단계를 정합니다. */
	private boolean isDeveloperStage(WorkFlowExecution execution, Map<String, Object> owner) {
		PendingApproval pending = this.executionService.pendingApproval(execution);
		if (pending != null && this.settings.developerRole().equals(pending.approverRole())) {
			return true;
		}
		if (pending != null && this.settings.architectRole().equals(pending.approverRole())) {
			return false;
		}
		Object status = owner.get("status");
		return SmStatus.DEVELOP.equals(status) || SmStatus.DONE.equals(status);
	}

	@Override
	public String denyDecide(WorkFlowExecution execution, String userId, String approverRole, String decision) {
		Map<String, Object> owner = this.ownerOf(execution);
		PendingApproval pending = this.executionService.pendingApproval(execution);
		if (pending != null && this.settings.adminOnly(pending.stepId(), decision)) {
			return "'" + decision + "'은(는) 관리자만 보낼 수 있습니다.";
		}
		if (SmRunService.REVIEW.equals(owner.get("runType"))) {
			if (!this.settings.stopDecision().equals(decision) && !this.settings.reviewReviseDecisions().contains(decision)
				&& !this.settings.reviewProceedDecisions().contains(decision)) {
				return "검토용 실행은 승인하지 않습니다. 분석 문서를 고치거나 다시 확인하거나 끝낼 수만 있습니다. 요청이 확정되면 '현업요청 검토'에서 설계를 시작하십시오.";
			}
			return this.denyOperate(execution, userId);
		}
		if (this.settings.architectRole().equals(approverRole)) {
			return userId.equals(owner.get("architectId")) ? null : "이 단계는 설계자(" + owner.get("architectId") + ")가 결정합니다.";
		}
		if (this.settings.developerRole().equals(approverRole)) {
			return userId.equals(owner.get("developerId")) ? null : "이 단계는 개발자(" + owner.get("developerId") + ")가 결정합니다.";
		}
		return this.denyOperate(execution, userId);
	}

	/** 설계자가 개발로 넘기면 요청 상태를 바로 개발로 바꿉니다. */
	@Override
	public void decided(WorkFlowExecution execution, String userId, String approverRole, String decision) {
		Map<String, Object> owner = this.ownerOf(execution);
		if (!SmRunService.MAIN.equals(owner.get("runType")) || !this.settings.architectRole().equals(approverRole)
			|| !decision.startsWith(this.settings.developDecisionPrefix())) {
			return;
		}
		Map<String, Object> request = this.store.one("selectRequest", SmStore.params("requestId", owner.get("requestId")));
		if (SmStatus.DESIGN.equals(request.get("status"))) {
			this.requestService.move(request, SmStatus.DEVELOP, "설계를 승인해 개발을 시작함", userId, null);
		}
	}

	private Map<String, Object> ownerOf(WorkFlowExecution execution) {
		return this.store.one("selectRunOwner", SmStore.params("executionId", execution.executionId()));
	}

}
