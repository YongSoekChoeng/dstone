package net.dstone.ai.api.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import net.dstone.ai.common.definition.workflow.step.ApprovalStepDefinition;

/**
 * <pre>
 * 승인 결정에 거는 설정(approval.requires)이 고를 수 있는 결정을 가르는지 봅니다.
 * 설정이 꺼진 결정만 빠지고, 설정이 없거나 켜진 결정, 조건이 없는 결정은 그대로 남아야 합니다.
 * </pre>
 */
class ApprovalRequiresTest {

	private static final String KEY = "sample.feature.enabled";

	private ApprovalStepDefinition approval() {
		Map<String, String> routes = new LinkedHashMap<String, String>();
		routes.put("옵션 길", "step02");
		routes.put("기본 길", "step03");
		routes.put("중지", "STOP");
		Map<String, String> requires = new LinkedHashMap<String, String>();
		requires.put("옵션 길", KEY);
		ApprovalStepDefinition.Approval body = new ApprovalStepDefinition.Approval(null, null, null, null, null, null, null, null, requires);
		return new ApprovalStepDefinition("step01", null, body, "answer", routes);
	}

	@SuppressWarnings("unchecked")
	private Map<String, String> routesWith(MockEnvironment environment) {
		WorkFlowExecutionService service = new WorkFlowExecutionService();
		ReflectionTestUtils.setField(service, "environment", environment);
		return (Map<String, String>) ReflectionTestUtils.invokeMethod(service, "availableRoutes", this.approval());
	}

	@Test
	void 설정이_없으면_켜진_것으로_보고_모든_결정이_남는다() {
		Map<String, String> routes = this.routesWith(new MockEnvironment());
		assertEquals(3, routes.size());
		assertTrue(routes.containsKey("옵션 길"));
	}

	@Test
	void 설정이_true면_모든_결정이_남는다() {
		Map<String, String> routes = this.routesWith(new MockEnvironment().withProperty(KEY, "true"));
		assertTrue(routes.containsKey("옵션 길"));
	}

	@Test
	void 설정이_false면_그_결정만_빠지고_순서는_지킨다() {
		Map<String, String> routes = this.routesWith(new MockEnvironment().withProperty(KEY, "false"));
		assertFalse(routes.containsKey("옵션 길"));
		assertEquals("[기본 길, 중지]", routes.keySet().toString());
	}
}
