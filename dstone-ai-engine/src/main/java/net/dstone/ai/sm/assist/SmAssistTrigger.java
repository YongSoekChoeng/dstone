package net.dstone.ai.sm.assist;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import net.dstone.ai.runtime.workflow.StepEndListener;
import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * 실행이 승인 대기로 멈추면 설계 도우미에게 알려 첫 말을 준비하게 합니다.
 * 도우미가 붙는 승인인지, SM 요청의 실행인지는 SmAssistService가 봅니다.
 *
 * SmAssistService를 @Lazy로 받는 이유: 엔진(WorkFlowExecutor)이 이 bean을 받고, 도우미는 실행 조회(WorkFlowExecutionService)를 통해
 * 다시 엔진을 받아 bean이 서로를 기다리게 됩니다. 처음 부를 때 찾게 해서 그 고리를 끊습니다.
 * </pre>
 */
@Component
public class SmAssistTrigger extends BaseObject implements StepEndListener {

	@Autowired
	@Lazy
	private SmAssistService assistService;

	@Override
	public void stepEnded(String executionId, String stepId) {
		// step마다 할 일은 없습니다. 멈춘 뒤(executionLeft)에만 봅니다.
	}

	@Override
	public void executionLeft(String executionId, boolean resumable) {
		if (!resumable) {
			return;
		}
		try {
			this.assistService.arrived(executionId);
		} catch (RuntimeException e) {
			// 도우미 때문에 실행 정리가 멈추면 안 됩니다
			this.info("설계 도우미에게 알리지 못했습니다(executionId=" + executionId + "): " + e.getMessage());
		}
	}

}
