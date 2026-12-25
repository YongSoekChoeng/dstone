package net.dstone.ai.workflow.remediation;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import net.dstone.ai.common.consts.WorkFlowExecutionStatus;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * 검출 목록 일괄 조치 Workflow를 실제 LLM과 실제 분석 서버로 한 번 돌립니다.
 * 작업 폴더를 속성으로 줄 때만 돕니다(값을 안 주면 건너뜀).
 *   mvn test -DskipTests=false -Dtest=FindingRemediationRealRunTest \
 *       -Ddstone.ai.test.llmcall=true -Dremediation.workDir=/작업/폴더
 * 승인은 차례대로 자동으로 고릅니다: 신뢰도 낮음은 '계속', 묶음 승인은 '조치 진행', 최종은 '승인'.
 * 승인마다 그때까지의 state 요약을 출력해, 실행이 끝난 뒤 작업 폴더의 문서와 함께 봅니다.
 * </pre>
 */
public class FindingRemediationRealRunTest extends WorkflowTestBase {

	private static final String WORKFLOW_ID = "finding-remediation-workflow";

	@Test
	void 실제_작업_폴더로_한_번_돌린다() {
		String work = System.getProperty("remediation.workDir");
		assumeTrue(work != null && new File(work).isDirectory(), "remediation.workDir 속성이 없어 건너뜁니다");
		assumeTrue(this.chatModel.isLlmCall(), "실제 LLM 스위치가 꺼져 있어 건너뜁니다");

		WorkFlowExecution execution = this.run(WORKFLOW_ID, work);
		// 승인 단계는 많아야 세 번이라 넉넉히 돕니다
		for (int i = 0; i < 6 && execution.status() == WorkFlowExecutionStatus.WAITING_APPROVAL; i++) {
			String stepId = this.pendingApproval(execution).stepId();
			System.out.println("[realRun] 승인 대기 " + stepId + " / 지나간 step " + this.stepIds(execution));
			WorkFlowExecution queued = this.workFlowExecutionService.decide(execution.executionId(), decision(stepId), null, "tester", null);
			execution = this.awaitLong(queued.executionId());
		}
		System.out.println("[realRun] 끝 상태 " + execution.status() + " / 오류 " + execution.errorMessage());
		System.out.println("[realRun] 지나간 step " + this.stepIds(execution));
		Map<String, Object> state = this.state(execution);
		for (String name : new String[] { "converted", "grouped", "judged", "suppression", "componentUpdate", "sampleApply", "sampleVerify", "fullApply",
				"fullVerify", "review", "judgeError", "commonError", "recipeError", "reviewError" }) {
			Object value = state.get(name);
			if (value != null) {
				String text = String.valueOf(value instanceof List ? ((List<?>) value).size() + "건: " + value : value);
				System.out.println("[realRun] " + name + " = " + (text.length() > 1500 ? text.substring(0, 1500) + "…" : text));
			}
		}
	}

	/**
	 * <pre>
	 * 승인 뒤의 실제 LLM 구간은 길어서 30초 기다림(awaitFinished)으로는 모자랍니다. 한 시간까지 기다립니다.
	 * </pre>
	 */
	private WorkFlowExecution awaitLong(String executionId) {
		for (int i = 0; i < 3600; i++) {
			WorkFlowExecution execution = this.workFlowExecutionStore.find(executionId);
			if (execution.status() != WorkFlowExecutionStatus.RUNNING && execution.status() != WorkFlowExecutionStatus.QUEUED) {
				return execution;
			}
			try {
				Thread.sleep(1000L);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new AssertionError("기다리다 중단되었습니다: " + executionId);
			}
		}
		throw new AssertionError("실행이 한 시간 안에 끝나지 않았습니다: " + executionId);
	}

	/** 승인 step마다 고를 결정입니다. */
	private static String decision(String stepId) {
		if ("step04".equals(stepId)) {
			return "계속";
		}
		if ("step17".equals(stepId)) {
			return "조치 진행";
		}
		return "승인";
	}
}
