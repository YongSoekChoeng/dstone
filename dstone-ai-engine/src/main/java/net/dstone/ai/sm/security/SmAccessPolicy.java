package net.dstone.ai.sm.security;

import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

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

	@Override
	public boolean covers(WorkFlowExecution execution) {
		return this.ownerOf(execution) != null;
	}

	@Override
	public String denyOperate(WorkFlowExecution execution, String userId) {
		Map<String, Object> owner = this.ownerOf(execution);
		if (SmRunService.REVIEW.equals(owner.get("runType"))) {
			return userId.equals(owner.get("opsId")) ? null : "이 요청의 전산 담당자만 할 수 있습니다.";
		}
		return userId.equals(owner.get("architectId")) || userId.equals(owner.get("developerId")) ? null : "이 요청의 설계자나 개발자만 할 수 있습니다.";
	}

	@Override
	public String denyDecide(WorkFlowExecution execution, String userId, String approverRole, String decision) {
		Map<String, Object> owner = this.ownerOf(execution);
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
