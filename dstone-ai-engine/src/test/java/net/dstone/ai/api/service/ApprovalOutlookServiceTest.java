package net.dstone.ai.api.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import net.dstone.ai.api.dto.ApprovalGate;
import net.dstone.ai.api.dto.RouteOutcome;
import net.dstone.ai.common.definition.workflow.WorkFlowDefinition;
import net.dstone.ai.common.definition.workflow.step.ApprovalStepDefinition;
import net.dstone.ai.common.definition.workflow.step.StepDefinition;
import net.dstone.ai.runtime.workflow.execution.StepHistoryEntry;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * 승인 화면의 "이 결정을 고르면 어떻게 되는지"(routeOutcomes)와 승인 지도(approvalMap)를 확인합니다.
 * 정의는 main의 conf/definitions를 그대로 쓰므로, step id 대신 정의를 읽어 기대값을 만듭니다(정의가 바뀌어도 규칙만 봅니다).
 * 테스트 저장소는 지난 실행 기록이 없으므로 보통 걸리는 시간은 늘 null입니다.
 * </pre>
 */
public class ApprovalOutlookServiceTest extends WorkflowTestBase {

	@Autowired
	private ApprovalOutlookService outlook;

	@Test
	void 모든_결정에_흐름이_있고_끝과_실패는_그대로_보인다() {
		for (WorkFlowDefinition workflow : this.workFlowRegistry.list(null)) {
			for (StepDefinition step : workflow.steps()) {
				if (!(step instanceof ApprovalStepDefinition approval)) {
					continue;
				}
				Map<String, RouteOutcome> outcomes = this.outlook.routeOutcomes(workflow, approval);
				assertThat(outcomes.keySet()).containsExactlyElementsOf(approval.decisionRoutes().keySet());
				for (Map.Entry<String, String> route : approval.decisionRoutes().entrySet()) {
					RouteOutcome outcome = outcomes.get(route.getKey());
					assertThat(outcome.target()).isEqualTo(route.getValue());
					assertThat(outcome.typicalMinutes()).isNull();
					if ("END".equals(route.getValue())) {
						assertThat(outcome.kind()).isEqualTo("END");
					} else if ("FAIL".equals(route.getValue())) {
						assertThat(outcome.kind()).isEqualTo("FAIL");
					} else if ("STOP".equals(route.getValue())) {
						assertThat(outcome.kind()).isEqualTo("STOP");
					} else if (approval.id().equals(outcome.nextApproval())) {
						assertThat(outcome.kind()).isEqualTo("LOOP");
					} else {
						assertThat(outcome.kind()).isIn("FORWARD", "BACK");
					}
				}
			}
		}
	}

	@Test
	void 다시_작업시키는_결정은_지금_승인으로_돌아온다() {
		// 결정이 가리키는 곳이 지금 승인보다 앞이고, 거기서 지금 승인에 다시 닿으면 LOOP여야 합니다.
		int loops = 0;
		for (WorkFlowDefinition workflow : this.workFlowRegistry.list(null)) {
			for (StepDefinition step : workflow.steps()) {
				if (!(step instanceof ApprovalStepDefinition approval)) {
					continue;
				}
				for (RouteOutcome outcome : this.outlook.routeOutcomes(workflow, approval).values()) {
					if ("LOOP".equals(outcome.kind())) {
						loops++;
						assertThat(outcome.nextApproval()).isEqualTo(approval.id());
					}
				}
			}
		}
		assertThat(loops).as("다시 작업시키는 결정이 하나는 있어야 합니다").isPositive();
	}

	@Test
	void 승인_지도는_정의_순서대로_승인_step만_담고_결정_횟수를_센다() {
		WorkFlowDefinition workflow = null;
		for (WorkFlowDefinition one : this.workFlowRegistry.list(null)) {
			int approvals = 0;
			for (StepDefinition step : one.steps()) {
				approvals += step instanceof ApprovalStepDefinition ? 1 : 0;
			}
			if (approvals >= 2) {
				workflow = one;
				break;
			}
		}
		assertThat(workflow).as("승인 step이 둘 이상인 Workflow").isNotNull();
		List<String> ids = new ArrayList<String>();
		for (StepDefinition step : workflow.steps()) {
			if (step instanceof ApprovalStepDefinition) {
				ids.add(step.id());
			}
		}
		String first = ids.get(0);
		List<StepHistoryEntry> history = new ArrayList<StepHistoryEntry>();
		history.add(new StepHistoryEntry(first, net.dstone.ai.common.consts.StepType.APPROVAL, null, true, 0L, null, null, java.time.Instant.now(), null, null));
		history.add(new StepHistoryEntry(first, net.dstone.ai.common.consts.StepType.APPROVAL, null, true, 0L, null, null, java.time.Instant.now(), null, null));
		List<ApprovalGate> gates = this.outlook.approvalMap(workflow, history, ids.get(1));
		List<String> gateIds = new ArrayList<String>();
		for (ApprovalGate gate : gates) {
			gateIds.add(gate.stepId());
		}
		assertThat(gateIds).containsExactlyElementsOf(ids);
		assertThat(gates.get(0).rounds()).isEqualTo(2);
		assertThat(gates.get(1).current()).isTrue();
		assertThat(gates.get(0).current()).isFalse();
	}
}
