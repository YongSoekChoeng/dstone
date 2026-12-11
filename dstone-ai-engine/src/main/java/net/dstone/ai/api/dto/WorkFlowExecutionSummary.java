package net.dstone.ai.api.dto;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import net.dstone.ai.common.security.ExecutionParticipant;
import net.dstone.ai.runtime.workflow.execution.WorkFlowContext;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;

/**
 * GET /api/ai/workflow/executions(실행 목록 조회) 응답에 담기는 항목 하나입니다.
 *
 * 상세 화면으로 들어가기 전에 "지금 무엇이 승인 대기 중인지, 무엇이 실패했는지"를 목록에서 한눈에
 * 훑어보는 용도라서, 스텝별 이력(history)까지는 담지 않습니다. 이력이 필요하면 executionId로
 * 상세 조회(WorkFlowExecutionDetail)를 따로 호출하면 됩니다.
 *
 * @param executionId      이 실행을 가리키는 식별자입니다.
 * @param workflowId       실행된 Workflow의 id입니다.
 * @param caller           이 Workflow를 호출한 앱이나 서비스를 가리키는 식별자(tenant)입니다.
 * @param status           지금 이 실행이 어떤 상태인지를 나타냅니다.
 * @param currentStepIndex 지금 실행 중이거나 방금 끝난 스텝이 몇 번째 순서인지를 나타냅니다.
 * @param currentStepId    그 스텝의 id입니다. 이 기록이 생기기 전에 시작한 실행이면 null입니다.
 * @param createdAt        이 실행이 처음 생성된 시각입니다.
 * @param updatedAt        상태가 마지막으로 바뀐 시각입니다.
 * @param requestedBy      이 실행을 시작한 사용자(dstone-boot 로그인 id)입니다. API로 직접 시작했으면 null입니다.
 * @param participants     이 실행의 관련자 전부입니다(시작한 사람이 맨 앞, 그 뒤는 업무 쪽이 알려 준 사람들).
 * @param reference        이 실행이 딸린 업무 쪽 번호(예: 요청 번호)입니다. 업무에 딸리지 않은 실행이면 null입니다.
 * @param promptTokens     이 실행이 쓴 입력 토큰 합계입니다. 지표가 없으면(옛 실행) null입니다.
 * @param completionTokens 이 실행이 쓴 출력 토큰 합계입니다. 지표가 없으면 null입니다.
 * @param definitionSetId  이 실행이 쓴 정의 묶음 id입니다. 옛 실행이면 null입니다.
 */
public record WorkFlowExecutionSummary(String executionId, String workflowId, String caller, String status, int currentStepIndex, String currentStepId, Instant createdAt, Instant updatedAt, String requestedBy, List<ExecutionParticipant> participants, String reference, Long promptTokens, Long completionTokens, String definitionSetId) {

	/**
	 * WorkFlowExecution(실행 상태)을 받아, 목록에 보여줄 요약 항목 하나로 바꿔줍니다.
	 *
	 * @param execution 요약으로 바꿔줄 실행 상태입니다.
	 */
	public static WorkFlowExecutionSummary from(WorkFlowExecution execution) {
		return new WorkFlowExecutionSummary(execution.executionId(), execution.workflowId(), execution.caller(), execution.status().name(), execution.currentStepIndex(), WorkFlowContext.currentStep(execution.context()), execution.createdAt(), execution.updatedAt(), execution.requestedBy(), new ArrayList<ExecutionParticipant>(), null, null, null, execution.definitionSetId());
	}

	/** 관련자 목록을 채운 사본을 돌려줍니다. */
	public WorkFlowExecutionSummary withParticipants(List<ExecutionParticipant> list) {
		return new WorkFlowExecutionSummary(this.executionId, this.workflowId, this.caller, this.status, this.currentStepIndex, this.currentStepId, this.createdAt, this.updatedAt, this.requestedBy, list, this.reference, this.promptTokens, this.completionTokens, this.definitionSetId);
	}

	/** 업무 쪽 번호를 채운 사본을 돌려줍니다. */
	public WorkFlowExecutionSummary withReference(String value) {
		return new WorkFlowExecutionSummary(this.executionId, this.workflowId, this.caller, this.status, this.currentStepIndex, this.currentStepId, this.createdAt, this.updatedAt, this.requestedBy, this.participants, value, this.promptTokens, this.completionTokens, this.definitionSetId);
	}

	/** 토큰 합계를 채운 사본을 돌려줍니다. */
	public WorkFlowExecutionSummary withTokens(Long prompt, Long completion) {
		return new WorkFlowExecutionSummary(this.executionId, this.workflowId, this.caller, this.status, this.currentStepIndex, this.currentStepId, this.createdAt, this.updatedAt, this.requestedBy, this.participants, this.reference, prompt, completion, this.definitionSetId);
	}

}
