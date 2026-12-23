package net.dstone.ai.runtime.metrics;

import net.dstone.ai.runtime.tool.StepRef;

/**
 * <pre>
 * 가드(반복 호출, Tool 횟수 한도, 다시 읽기 막기 등)가 호출을 막거나 안내로 바꿀 때마다 센다고 알리는 작은 도구입니다.
 * 가드들은 이 클래스만 알면 되고, 어느 실행의 어느 step인지는 여기에 담겨 있습니다.
 * </pre>
 */
public class GuardCounter {

	private final ExecutionMetrics metrics;
	private final StepRef stepRef;
	private final String agentId;

	/**
	 * @param metrics 지표를 모으는 곳
	 * @param stepRef 지금 도는 step(없으면 아무것도 세지 않습니다)
	 * @param agentId 가드가 지키는 Agent id
	 */
	public GuardCounter(ExecutionMetrics metrics, StepRef stepRef, String agentId) {
		this.metrics = metrics;
		this.stepRef = stepRef;
		this.agentId = agentId;
	}

	/** 가드가 한 번 막았다고 셉니다. */
	public void hit() {
		if (this.metrics != null) {
			this.metrics.guardHit(this.stepRef, this.agentId);
		}
	}

	/**
	 * 버리고 다시 부른 라운드 하나를 셉니다.
	 *
	 * @param elapsedMs 버린 라운드에 걸린 시간
	 */
	public void discarded(long elapsedMs) {
		if (this.metrics != null) {
			this.metrics.discarded(this.stepRef, this.agentId, elapsedMs);
		}
	}

	/**
	 * 센 도구가 있으면 한 번 셉니다. 가드가 도구를 받지 않았을 때(null)도 안전하게 부르려고 둔 정적 도우미입니다.
	 *
	 * @param counter 세는 도구(null 가능)
	 */
	public static void hit(GuardCounter counter) {
		if (counter != null) {
			counter.hit();
		}
	}

}
