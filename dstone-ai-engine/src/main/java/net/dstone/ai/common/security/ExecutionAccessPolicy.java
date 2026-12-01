package net.dstone.ai.common.security;

import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;

/**
 * <pre>
 * 특정 실행을 누가 보고 조작하고 승인할 수 있는지 업무 쪽에서 정하고 싶을 때 구현하는 규칙입니다.
 * 구현한 bean이 covers()로 "내가 맡은 실행"이라고 하면, 기본 규칙(시작한 사람) 대신 이 규칙을 씁니다.
 * 관리자는 규칙과 상관없이 통과합니다(ExecutionAccess).
 * </pre>
 */
public interface ExecutionAccessPolicy {

	/** 이 규칙이 맡는 실행인가 */
	boolean covers(WorkFlowExecution execution);

	/** 실행의 내용(상태, 진행 기록, 문서)을 보는 것을 막는 사유. 봐도 되면 null */
	String denyRead(WorkFlowExecution execution, String userId);

	/** 결과 파일(바뀐 소스와 문서) 받기를 막는 사유. 받아도 되면 null */
	String denyDownload(WorkFlowExecution execution, String userId);

	/** 일시정지, 재개, 되감기, 문서 저장을 막는 사유. 해도 되면 null */
	String denyOperate(WorkFlowExecution execution, String userId);

	/**
	 * 승인 결정을 막는 사유. 해도 되면 null
	 *
	 * @param approverRole 기다리는 승인 step의 approverRole(없으면 null)
	 * @param decision     고른 결정
	 */
	String denyDecide(WorkFlowExecution execution, String userId, String approverRole, String decision);

	/** 결정이 받아들여진 뒤에 불립니다. */
	void decided(WorkFlowExecution execution, String userId, String approverRole, String decision);

}
