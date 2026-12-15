package net.dstone.ai.runtime.agent;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * <pre>
 * Agent를 한 번 부를 때 Tool 호출 한도를 step에서 정하고, 한도를 다 썼는지 돌려받는 그릇입니다.
 * AGENT step의 maxToolCalls(숫자나 ${item.budget} 같은 표현식)를 AgentExecutor에 넘기고,
 * 호출이 끝나면 "한도를 다 쓰고 마무리했다"를 step 결과의 알림(notice)으로 남기는 데 씁니다.
 *
 * 왜 필요한가:
 * 같은 Agent라도 맡은 일의 크기(후보 메소드 수, 읽을 화면 수)에 따라 필요한 조회 수가 다릅니다. Agent 정의의 한도 하나로는
 * 큰 일에서 증거가 모자라고, 모자란 채로 낸 판정이 결과에 드러나지 않았습니다(2026-12-15 논의).
 * 그래서 한도는 step이 일의 크기로 정할 수 있게 하고, 한도에 닿았으면 그 사실을 결과 옆에 남깁니다.
 * </pre>
 */
public class ToolBudget {

	/** step이 정한 한도입니다. null이면 Agent 정의(execution.maxToolCalls)나 엔진 기본값을 씁니다. */
	private final Integer limit;

	/** 마지막 시도의 사용 횟수와 한도입니다. AgentExecutor가 시도마다 새로 적습니다. */
	private volatile AtomicInteger used;
	private volatile int max;

	/**
	 * @param limit step이 정한 한도(1 이상). null이면 Agent 정의를 따릅니다
	 */
	public ToolBudget(Integer limit) {
		this.limit = limit;
	}

	/** step이 정한 한도입니다. 정하지 않았으면 null입니다. */
	public Integer limit() {
		return this.limit;
	}

	/**
	 * 이번 시도의 사용 횟수 장부와 한도를 적어 둡니다(AgentExecutor.buildSpec이 부릅니다).
	 *
	 * @param used 이번 시도에서 Tool을 부른 횟수
	 * @param max  이번 시도의 한도
	 */
	void track(AtomicInteger used, int max) {
		this.used = used;
		this.max = max;
	}

	/** 마지막 시도가 한도를 다 썼는지 봅니다. 아직 부르지 않았으면 false입니다. */
	public boolean usedUp() {
		AtomicInteger counter = this.used;
		return counter != null && this.max > 0 && counter.get() >= this.max;
	}

	/** 한도를 다 썼으면 알림 글을, 아니면 null을 돌려줍니다. */
	public String notice() {
		if (!this.usedUp()) {
			return null;
		}
		return "Tool 호출 한도(" + this.max + "번)를 다 쓰고 마무리했습니다. 확인하지 못한 것이 있을 수 있습니다.";
	}

}
