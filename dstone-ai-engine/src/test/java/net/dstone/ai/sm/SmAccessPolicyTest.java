package net.dstone.ai.sm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import net.dstone.ai.api.dto.PendingApproval;
import net.dstone.ai.api.service.WorkFlowExecutionService;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.sm.common.SmSettings;
import net.dstone.ai.sm.common.SmStore;
import net.dstone.ai.sm.security.SmAccessPolicy;

/**
 * <pre>
 * SM 실행을 누가 보고 조작할 수 있는지 확인합니다(Spring 컨텍스트 없음).
 * 본 실행의 조작은 지금 단계의 담당자만, 조회는 그 요청의 담당자만 할 수 있습니다.
 * </pre>
 */
public class SmAccessPolicyTest {

	private final SmStore store = mock(SmStore.class);
	private final WorkFlowExecutionService executionService = mock(WorkFlowExecutionService.class);
	private final WorkFlowExecution execution = mock(WorkFlowExecution.class);
	private final SmAccessPolicy policy = new SmAccessPolicy();
	private final Map<String, Object> owner = new HashMap<String, Object>();

	@BeforeEach
	void setUp() {
		SmSettings settings = new SmSettings();
		Environment environment = new MockEnvironment();
		((MockEnvironment) environment).setProperty("dstone.ai.sm.admin-only-decisions", "step19: 재개발(서버 검증)");
		ReflectionTestUtils.setField(settings, "environment", environment);
		ReflectionTestUtils.setField(this.policy, "store", this.store);
		ReflectionTestUtils.setField(this.policy, "settings", settings);
		ReflectionTestUtils.setField(this.policy, "executionService", this.executionService);
		this.owner.put("runType", "MAIN");
		this.owner.put("status", "DESIGN");
		this.owner.put("opsId", "ops");
		this.owner.put("architectId", "arch");
		this.owner.put("developerId", "dev");
		when(this.store.one(anyString(), any())).thenReturn(this.owner);
	}

	@Test
	void 설계_승인_대기에서는_설계자만_조작하고_결정한다() {
		this.pending("ARCHITECT");
		assertThat(this.policy.denyOperate(this.execution, "arch")).isNull();
		assertThat(this.policy.denyOperate(this.execution, "dev")).contains("설계자");
		assertThat(this.policy.denyDecide(this.execution, "dev", "ARCHITECT", "중지")).isNotNull();
	}

	@Test
	void 개발_단계에서는_개발자만_조작한다() {
		this.pending("DEVELOPER");
		assertThat(this.policy.denyOperate(this.execution, "dev")).isNull();
		assertThat(this.policy.denyOperate(this.execution, "arch")).contains("개발자");
	}

	@Test
	void 승인_대기가_아니면_요청_상태로_단계를_정한다() {
		assertThat(this.policy.denyOperate(this.execution, "arch")).isNull();
		this.owner.put("status", "DEVELOP");
		assertThat(this.policy.denyOperate(this.execution, "arch")).isNotNull();
		assertThat(this.policy.denyOperate(this.execution, "dev")).isNull();
	}

	@Test
	void 조회는_요청의_담당자만_하고_받기는_설계자와_개발자만_한다() {
		for (String userId : new String[] { "ops", "arch", "dev" }) {
			assertThat(this.policy.denyRead(this.execution, userId)).isNull();
		}
		assertThat(this.policy.denyRead(this.execution, "other")).isNotNull();
		assertThat(this.policy.denyDownload(this.execution, "ops")).isNotNull();
		assertThat(this.policy.denyDownload(this.execution, "arch")).isNull();
	}

	@Test
	void 검토용_실행은_전산_담당자만_조작한다() {
		this.owner.put("runType", "REVIEW");
		assertThat(this.policy.denyOperate(this.execution, "ops")).isNull();
		assertThat(this.policy.denyOperate(this.execution, "arch")).isNotNull();
	}

	@Test
	void 현업의_답이나_확정을_기다리면_전산_담당자도_검토용_실행을_조작하지_못한다() {
		this.owner.put("runType", "REVIEW");
		for (String status : new String[] { "FEEDBACK", "CONFIRM_WAIT" }) {
			this.owner.put("status", status);
			assertThat(this.policy.denyOperate(this.execution, "ops")).contains("기다리고");
		}
		this.owner.put("status", "REVIEW");
		assertThat(this.policy.denyOperate(this.execution, "ops")).isNull();
	}

	@Test
	void 관리자_전용_결정은_담당_개발자도_보내지_못한다() {
		PendingApproval approval = this.pending("DEVELOPER");
		when(approval.stepId()).thenReturn("step19");
		assertThat(this.policy.denyDecide(this.execution, "dev", "DEVELOPER", "재개발(서버 검증)")).contains("관리자만");
		assertThat(this.policy.denyDecide(this.execution, "dev", "DEVELOPER", "재개발(기본 검증)")).isNull();
		when(approval.stepId()).thenReturn("step69");
		assertThat(this.policy.denyDecide(this.execution, "dev", "DEVELOPER", "재개발(서버 검증)")).isNull();
	}

	private PendingApproval pending(String role) {
		PendingApproval approval = mock(PendingApproval.class);
		when(approval.approverRole()).thenReturn(role);
		when(this.executionService.pendingApproval(this.execution)).thenReturn(approval);
		return approval;
	}

}
