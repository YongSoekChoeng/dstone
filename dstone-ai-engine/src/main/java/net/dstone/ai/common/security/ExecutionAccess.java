package net.dstone.ai.common.security;

import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import jakarta.servlet.http.HttpServletRequest;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.common.utils.StringUtil;

/**
 * <pre>
 * 실행 조회, 조작, 승인 결정의 권한을 확인합니다.
 * - 업무 규칙(ExecutionAccessPolicy)이 맡은 실행: 관리자이거나 규칙이 허락해야 합니다. 사용자를 모르는 요청(로그인도 API 키도 없음)은 막습니다.
 * - 그 밖의 실행: 조작과 결과 받기는 시작한 사람이나 관리자(RequesterContext.checkOwner), 조회와 승인은 누구나.
 * </pre>
 */
@Component
public class ExecutionAccess {

	@Autowired(required = false)
	private List<ExecutionAccessPolicy> policies = new ArrayList<ExecutionAccessPolicy>();

	/** 실행의 내용을 봐도 되는지 확인합니다. 아니면 403 */
	public void checkRead(HttpServletRequest request, WorkFlowExecution execution) {
		ExecutionAccessPolicy policy = this.policyOf(execution);
		if (policy == null || this.isFree(request)) {
			return;
		}
		deny(policy.denyRead(execution, RequesterContext.userOf(request)));
	}

	/** 목록에 담아도 되는 실행인가 */
	public boolean canRead(HttpServletRequest request, WorkFlowExecution execution) {
		try {
			this.checkRead(request, execution);
			return true;
		} catch (ResponseStatusException e) {
			return false;
		}
	}

	/** 결과 파일을 받아도 되는지 확인합니다. 아니면 403 */
	public void checkDownload(HttpServletRequest request, WorkFlowExecution execution) {
		ExecutionAccessPolicy policy = this.policyOf(execution);
		if (policy == null) {
			RequesterContext.checkOwner(request, execution);
			return;
		}
		if (this.isFree(request)) {
			return;
		}
		deny(policy.denyDownload(execution, RequesterContext.userOf(request)));
	}

	/** 조작할 수 없으면 그 이유, 할 수 있으면 null */
	public String operateDenial(HttpServletRequest request, WorkFlowExecution execution) {
		try {
			this.checkOperate(request, execution);
			return null;
		} catch (ResponseStatusException e) {
			return e.getReason();
		}
	}

	/** 일시정지, 재개, 되감기, 문서 저장을 해도 되는지 확인합니다. 아니면 403 */
	public void checkOperate(HttpServletRequest request, WorkFlowExecution execution) {
		ExecutionAccessPolicy policy = this.policyOf(execution);
		if (policy == null) {
			RequesterContext.checkOwner(request, execution);
			return;
		}
		if (this.isFree(request)) {
			return;
		}
		deny(policy.denyOperate(execution, RequesterContext.userOf(request)));
	}

	/** 승인 결정을 해도 되는지 확인합니다. 아니면 403 */
	public void checkDecide(HttpServletRequest request, WorkFlowExecution execution, String approverRole, String decision) {
		ExecutionAccessPolicy policy = this.policyOf(execution);
		if (policy == null || this.isFree(request)) {
			return;
		}
		deny(policy.denyDecide(execution, RequesterContext.userOf(request), approverRole, decision));
	}

	/** 결정이 받아들여진 것을 업무 규칙에 알립니다. */
	public void decided(HttpServletRequest request, WorkFlowExecution execution, String approverRole, String decision) {
		ExecutionAccessPolicy policy = this.policyOf(execution);
		if (policy != null) {
			policy.decided(execution, RequesterContext.userOf(request), approverRole, decision);
		}
	}

	/** 관리자이거나, API 키로 인증한 앱이 사용자 없이 부른 것 */
	private boolean isFree(HttpServletRequest request) {
		if (RequesterContext.isAdmin(request)) {
			return true;
		}
		if (RequesterContext.userOf(request) != null) {
			return false;
		}
		if (StringUtil.isEmpty(CallerContext.get(request))) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "로그인한 담당자만 할 수 있습니다.");
		}
		return true;
	}

	private ExecutionAccessPolicy policyOf(WorkFlowExecution execution) {
		for (ExecutionAccessPolicy policy : this.policies) {
			if (policy.covers(execution)) {
				return policy;
			}
		}
		return null;
	}

	private static void deny(String reason) {
		if (reason != null) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, reason);
		}
	}

}
