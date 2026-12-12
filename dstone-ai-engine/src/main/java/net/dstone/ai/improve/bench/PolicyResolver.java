package net.dstone.ai.improve.bench;

import java.util.List;
import java.util.Map;

/**
 * <pre>
 * 평가 실행이 승인 대기에 섰을 때 어느 승인 정책을 쓸지 고릅니다(순수 계산, DB를 읽지 않습니다).
 *
 * 같은 승인 step의 정책 가운데 아래 순서로 처음 맞는 것을 씁니다.
 *   1. 이 과제 전용 + 이번 차례(visit)가 같은 것
 *   2. 이 과제 전용 + 매번(visit 0)
 *   3. Workflow 기본값(*) + 이번 차례가 같은 것
 *   4. Workflow 기본값(*) + 매번
 * 과제 전용이 기본값을 덮어쓰고, 같은 단계에서는 정확한 차례가 "매번"보다 앞섭니다. 없으면 null(정책 없음 = POLICY_MISS).
 * </pre>
 */
public final class PolicyResolver {

	private PolicyResolver() {
	}

	/**
	 * @param policies 그 Workflow의 승인 정책들(BenchStore.policies가 돌려준 Map: taskId, stepId, visit ...)
	 * @param taskId   지금 도는 과제
	 * @param stepId   승인 대기에 선 step
	 * @param visit    그 step에 지금이 몇 번째로 선 것인지(1부터)
	 * @return 쓸 정책, 없으면 null
	 */
	public static Map<String, Object> find(List<Map<String, Object>> policies, String taskId, String stepId, int visit) {
		String[] owners = { taskId, "*" };
		for (String owner : owners) {
			Map<String, Object> every = null;
			for (Map<String, Object> policy : policies) {
				if (!owner.equals(policy.get("taskId")) || !stepId.equals(policy.get("stepId"))) {
					continue;
				}
				int at = ((Number) policy.get("visit")).intValue();
				if (at == visit) {
					return policy;
				}
				if (at == 0) {
					every = policy;
				}
			}
			if (every != null) {
				return every;
			}
		}
		return null;
	}

}
