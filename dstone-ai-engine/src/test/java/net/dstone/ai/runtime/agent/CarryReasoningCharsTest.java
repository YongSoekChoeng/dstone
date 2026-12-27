package net.dstone.ai.runtime.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;

import net.dstone.ai.common.consts.Constants;
import net.dstone.ai.common.definition.agent.AgentDefinition;
import net.dstone.ai.common.registry.AgentRegistry;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * Agent별 execution.carryReasoningChars가 공통 설정(dstone.ai.agent.carry-reasoning-chars)보다 먼저 쓰이는지 봅니다.
 * - Agent 값이 있으면 그 값(0 포함)
 * - 없으면 공통 설정값
 * - 음수는 기동 검사(AgentRegistry)가 막습니다.
 * </pre>
 */
public class CarryReasoningCharsTest extends WorkflowTestBase {

	@Autowired
	private AgentExecutor agentExecutor;

	@Autowired
	private AgentRegistry agentRegistry;

	@Autowired
	private Environment environment;

	/** 정의 하나를 만들되 execution의 carryReasoningChars만 정합니다. */
	private AgentDefinition agentWith(Integer carry) {
		AgentDefinition base = this.agentRegistry.find("sample-basic-echo-agent");
		AgentDefinition.Execution execution = new AgentDefinition.Execution(null, null, null, null, null, null, null, null, carry, null, null, null);
		return new AgentDefinition(base.id(), base.version(), base.role(), base.description(), base.model(), base.prompt(), base.input(), base.output(),
			base.tools(), base.skills(), base.subAgents(), base.allowedCallers(), execution);
	}

	@Test
	void Agent_값이_있으면_그_값을_쓴다() {
		assertThat(this.agentExecutor.carryReasoningChars(this.agentWith(Integer.valueOf(0)))).isEqualTo(0);
		assertThat(this.agentExecutor.carryReasoningChars(this.agentWith(Integer.valueOf(321)))).isEqualTo(321);
	}

	@Test
	void Agent_값이_없으면_공통_설정을_쓴다() {
		Integer global = this.environment.getProperty(Constants.Agent.CARRY_REASONING_CHARS, Integer.class);
		int expected = global == null ? Constants.Agent.DEFAULT_CARRY_REASONING_CHARS : global.intValue();
		assertThat(this.agentExecutor.carryReasoningChars(this.agentWith(null))).isEqualTo(expected);
		AgentDefinition noExecution = this.agentRegistry.find("sample-basic-echo-agent");
		assertThat(noExecution.carryReasoningChars() == null).isEqualTo(noExecution.execution() == null || noExecution.execution().carryReasoningChars() == null);
	}

	@Test
	void 음수는_기동_검사가_막는다() throws Exception {
		Method check = AgentRegistry.class.getDeclaredMethod("checkCallOptions", AgentDefinition.class);
		check.setAccessible(true);
		String message = null;
		try {
			check.invoke(this.agentRegistry, this.agentWith(Integer.valueOf(-1)));
		} catch (java.lang.reflect.InvocationTargetException e) {
			message = e.getCause().getMessage();
		}
		assertThat(message).contains("execution.carryReasoningChars는 0 이상");
		// 0과 양수는 통과한다
		check.invoke(this.agentRegistry, this.agentWith(Integer.valueOf(0)));
		check.invoke(this.agentRegistry, this.agentWith(Integer.valueOf(500)));
	}
}
