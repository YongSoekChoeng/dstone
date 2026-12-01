package net.dstone.ai.sm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import net.dstone.ai.api.service.WorkFlowExecutionService;
import net.dstone.ai.common.consts.StepType;
import net.dstone.ai.runtime.workflow.execution.StepHistoryEntry;
import net.dstone.ai.sm.common.SmSettings;
import net.dstone.ai.sm.common.SmStore;
import net.dstone.ai.sm.run.SmRunService;

/**
 * <pre>
 * 확정 요청 전에 보는 검토용 분석 상태를 확인합니다(Spring 컨텍스트 없음).
 * </pre>
 */
public class SmAnalysisStateTest {

	private final SmStore store = mock(SmStore.class);
	private final WorkFlowExecutionService executionService = mock(WorkFlowExecutionService.class);
	private final SmRunService service = new SmRunService();
	private final Map<String, Object> request = new HashMap<String, Object>();
	private final List<Map<String, Object>> feedback = new ArrayList<Map<String, Object>>();

	@BeforeEach
	void setUp() {
		SmSettings settings = new SmSettings();
		ReflectionTestUtils.setField(settings, "environment", new MockEnvironment());
		ReflectionTestUtils.setField(this.service, "store", this.store);
		ReflectionTestUtils.setField(this.service, "settings", settings);
		ReflectionTestUtils.setField(this.service, "executionService", this.executionService);
		this.request.put("requestId", "REQ-1");
		this.request.put("revision", Integer.valueOf(3));
		when(this.store.list(eq("selectFeedbackList"), any())).thenReturn(this.feedback);
		when(this.store.list(eq("selectAttachmentList"), any())).thenReturn(new ArrayList<Map<String, Object>>());
	}

	@Test
	void 실행이_없거나_영향도_승인에_못_간_실행은_분석하지_않은_것이다() {
		assertThat(this.state()).isEqualTo(SmRunService.ANALYSIS_NONE);
		assertThat(this.state(this.run("WAITING_APPROVAL", "step06", 3))).isEqualTo(SmRunService.ANALYSIS_NONE);
		assertThat(this.state(this.run("FAILED", null, 3))).isEqualTo(SmRunService.ANALYSIS_NONE);
		assertThat(this.state(this.run("RUNNING", null, 3))).isEqualTo(SmRunService.ANALYSIS_NONE);
	}

	@Test
	void 영향도_승인을_기다리거나_지나간_실행은_분석한_것이다() {
		assertThat(this.state(this.run("WAITING_APPROVAL", "step09", 3))).isEqualTo(SmRunService.ANALYSIS_CURRENT);
		Map<String, Object> stopped = this.run("FAILED", null, 3);
		when(this.executionService.history("run")).thenReturn(List.of(
			new StepHistoryEntry("step09", StepType.APPROVAL, null, true, 0L, null, null, null, null, null)));
		assertThat(this.state(stopped)).isEqualTo(SmRunService.ANALYSIS_CURRENT);
	}

	@Test
	void 분석_뒤에_내용이나_답변이_바뀌면_낡은_것이다() {
		assertThat(this.state(this.run("WAITING_APPROVAL", "step09", 2))).isEqualTo(SmRunService.ANALYSIS_STALE);
		assertThat(this.state(this.run("WAITING_APPROVAL", "step09", null))).isEqualTo(SmRunService.ANALYSIS_STALE);
		Map<String, Object> answered = new HashMap<String, Object>();
		answered.put("answeredAt", new Date(2000L));
		this.feedback.add(answered);
		assertThat(this.state(this.run("WAITING_APPROVAL", "step09", 3))).isEqualTo(SmRunService.ANALYSIS_STALE);
	}

	private Map<String, Object> run(String status, String pendingStepId, Integer revision) {
		Map<String, Object> run = new HashMap<String, Object>();
		run.put("executionId", "run");
		run.put("runType", SmRunService.REVIEW);
		run.put("status", status);
		run.put("pendingStepId", pendingStepId);
		run.put("requestRevision", revision);
		run.put("createdAt", new Date(1000L));
		return run;
	}

	@SafeVarargs
	private final String state(Map<String, Object>... runs) {
		return this.service.analysisState(this.request, List.of(runs));
	}

}
