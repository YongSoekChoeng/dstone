package net.dstone.ai.runtime.workflow;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import net.dstone.ai.common.consts.Constants;
import net.dstone.ai.common.definition.workflow.WorkFlowDefinition;
import net.dstone.ai.common.definition.workflow.step.AgentStepDefinition;
import net.dstone.ai.common.definition.workflow.step.ForEachDependsOn;
import net.dstone.ai.common.definition.workflow.step.ApprovalStepDefinition;
import net.dstone.ai.common.definition.workflow.step.RouterStepDefinition;
import net.dstone.ai.common.definition.workflow.step.StepDefinition;
import net.dstone.ai.tools.data.DataLogic;
import net.dstone.ai.common.definition.workflow.step.StepFix;
import net.dstone.ai.common.definition.workflow.step.StepLimit;
import net.dstone.ai.common.definition.workflow.step.SupervisorStepDefinition;
import net.dstone.ai.common.definition.workflow.step.ToolStepDefinition;
import net.dstone.ai.common.exception.ExpressionException;
import net.dstone.ai.common.exception.ProviderErrorMessage;
import net.dstone.ai.common.exec.ExecContext;
import net.dstone.ai.common.expression.ContextResolver;
import net.dstone.ai.common.schema.JsonSchemaUtil;
import net.dstone.ai.runtime.definitionset.DefinitionSets;
import net.dstone.ai.runtime.step.AgentStepExecutor;
import net.dstone.ai.runtime.step.ApprovalStepExecutor;
import net.dstone.ai.runtime.step.RouterStepExecutor;
import net.dstone.ai.runtime.step.StepOutcome;
import net.dstone.ai.runtime.step.SupervisorStepExecutor;
import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.runtime.workflow.snapshot.StepSnapshotRecorder;
import net.dstone.ai.runtime.step.ToolStepExecutor;
import net.dstone.ai.runtime.workflow.execution.StepHistoryEntry;
import net.dstone.ai.runtime.workflow.execution.WorkFlowContext;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.common.consts.WorkFlowExecutionStatus;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecutionStore;
import net.dstone.common.core.BaseObject;
import net.dstone.common.utils.StringUtil;

/**
 * Workflow를 실제로 진행시키는 핵심 클래스입니다. 
 * WorkFlowDefinition에 정의된 내용을 
 *  1. 순차 실행,
 *  2. 분기(둘 중 하나를 고르는 next/onFailure, 여러 개 중 하나를 고르는 ROUTER와 APPROVAL의 routes), 
 *  3. 병렬 실행 (forEach - 같은 step 하나를 리스트 항목 개수만큼 동시에 실행), 
 *  4. 루프(재시도) 
 * 패턴으로 실행합니다.
 * "어느 step 다음에 어느 step으로 갈지, 언제 멈출지" 같은 Workflow의 큰 흐름은 이 클래스가 직접 통제하고,
 * step 하나하나에서 필요한 똑똑한 판단은 각 StepExecutor를 거쳐 결국 LLM에게 맡깁니다. 
 * "지금 몇 번째 step인가 → 다음엔 몇 번째 step으로 가는가"를 계속 따라가는 단순한 상태 기계로 구현했습니다.
 *
 * ## step 사이에 데이터가 오가는 방법
 * 모든 데이터는 실행 컨텍스트(WorkFlowContext)의 state를 거쳐서 오갑니다.
 * 1) step을 실행하기 직전에, 그 step의 with에 적힌 "${ ... }" 표현식을 컨텍스트에서 읽어 와 채웁니다. (resolveInput())
 *    이 일은 step 종류와 상관없이 항상 이 클래스가 하므로, 모든 step이 같은 표현식 규칙을 씁니다. (common.expression.ContextResolver)
 * 2) 채워진 입력을 step 종류에 맞는 StepExecutor에게 넘기고(runStep()), 결과(StepOutcome)를 돌려받습니다.
 * 3) 그 결과를 step의 save에 적힌 이름으로 state에 저장합니다(예: save: analysis).
 * 그래서 다음 step들은 "${state.analysis.키}"처럼 어떤 값인지 이름으로 콕 집어서 가져다 씁니다(숨은 "직전 결과"는 없습니다).
 * save에 적지 않은 결과는 저장되지 않으므로 뒤의 step이 읽을 수 없습니다.
 * 표현식은 값을 읽어 오기만 합니다. 계산이나 조건이 필요한 일은 TOOL step이 부르는 자바 Tool이 합니다.
 *
 * ## 병렬 실행
 * 병렬 실행은 forEach 한 가지 방식으로만 표현합니다. "같은 step을 데이터만 바꿔가며 동시에 반복한다"는 한 가지 모델만 있으므로, 
 * YAML을 읽는 사람은 병렬에 대해 forEach 하나만 알면 됩니다.
 *
 * 서로 기대지 않는 step 묶음만은 settings.background에 적어 본 흐름과 함께 돌릴 수 있습니다(launch(), join()). 묶음은 state의 사본에서 돌고,
 * 결과는 waitBefore의 step, 승인, 일시정지, 끝 직전에 본 흐름의 스레드가 합칩니다. step 하나씩 실행할 때(테스트, 재현)는 차례로 돕니다.
 *
 * ## 상태 저장과 다음 step
 * step 하나를 처리할 때마다 WorkFlowExecutionStore로 상태를 바로 저장해 둡니다.
 * 그래서 APPROVAL step이나 일시정지로 멈추더라도, 혹은 실패하거나 서버가 재시작되어도 멈춘 step부터 이어서 진행할 수 있습니다.
 * 일시정지는 step 사이에서만 걸립니다. 이미 돌고 있는 step은 끝까지 기다립니다.
 * 다음 step은 nextStepId()가 next/onFailure(또는 ROUTER와 APPROVAL의 routes)를 보고 정합니다. 
 * 앞쪽 step을 가리키면 되돌아가는 재시도 루프가 되고, 무한 루프는 maxIterations가 막습니다.
 * "END", "FAIL", "STOP" 예약어를 만나면 그 자리에서 Workflow 전체를 끝냅니다.
 */
@Component
public class WorkFlowExecutor extends BaseObject {

	@Autowired
	private DefinitionSets definitionSets;
	@Autowired
	private AgentStepExecutor agentStepExecutor;
	@Autowired
	private SupervisorStepExecutor supervisorStepExecutor;
	@Autowired
	private RouterStepExecutor routerStepExecutor;
	@Autowired
	private ToolStepExecutor toolStepExecutor;
	@Autowired
	private ApprovalStepExecutor approvalStepExecutor;
	@Autowired
	private WorkFlowThreadPools threadPools;
	@Autowired
	private WorkFlowExecutionStore executionStore;
	/** step이 끝날 때마다 부를 bean들입니다(예: 임시 시험 서버를 내리는 tools.build.TestServerService). */
	@Autowired
	private List<StepEndListener> stepEndListeners;
	/** Agent step이 마주한 입력·파일·답을 남깁니다(재현테스트용). */
	@Autowired
	private StepSnapshotRecorder snapshotRecorder;

	/**
	 * <pre>
	 * Workflow 하나를 실제로 실행합니다.
	 *
	 * execution.currentStepIndex()가 가리키는 스텝부터 이어서 실행합니다.
	 * 처음 시작하는 실행이면 0번(첫 스텝)부터, 승인 대기 상태에서 다시 이어가는 실행이면 멈췄던 바로 그 스텝부터 다시 실행됩니다.
	 * 실행 도중 END, FAIL, WAITING_APPROVAL 중 하나에 도달하면 그 상태로 저장하고 결과를 돌려줍니다.
	 *
	 * 이 메서드가 호출되는 경우는 두 가지입니다.
	 * - 새로 실행할 때
	 *     사용자가 POST /api/ai/workflow/{id}/execute(동기 방식) 또는 /submit(비동기 방식)을 호출하면,
	 * 	   currentStepIndex가 0이고 status가 RUNNING인 새 실행이 만들어지고,
	 * - 승인(APPROVAL)이 끝나서 이어갈 때
	 *     사람이 승인 또는 반려 결정을 내리면, 그 결정이 먼저 컨텍스트의 approvals.{stepId}에 기록되고,
	 *     같은 실행(같은 executionId, 같은 currentStepIndex)을 가지고 run()이 다시 호출됩니다.
	 * </pre>
	 *
	 * @param workflow  실행할 Workflow의 정의입니다(steps 목록, settings, return 등).
	 * @param execution 지금 진행 중인 실행 1건입니다. WorkFlowExecution은 상태가 바뀔 때마다 새 인스턴스를
	 *                  만드는 불변 객체지만, context 맵만은 같은 Map 인스턴스를 계속 공유해서 여러 스텝의
	 *                  결과가 한곳에 누적됩니다.
	 */
	public WorkFlowExecution run(WorkFlowDefinition workflow, WorkFlowExecution execution) {
		return this.run(workflow, execution, 0);
	}

	/**
	 * <pre>
	 * run()과 같지만, step을 stepLimit개까지만 실행하고 멈춥니다(0 이하면 제한 없음 = run()과 같음).
	 *
	 * 멈출 때는 다음에 실행할 step을 가리키는 RUNNING 상태로 저장하고 돌려줍니다. 그 실행을 다시 이 메서드에 넘기면
	 * 멈춘 자리에서 이어서 돕니다. 그 전에 END, FAIL, 승인 대기가 나오면 run()처럼 그 상태로 끝납니다.
	 * 실행 흐름(표현식 계산, state 저장, 다음 step 정하기)은 run()과 똑같은 루프를 탑니다.
	 *
	 * 테스트가 Workflow를 step 하나씩 끊어서 확인할 때 씁니다(src/test의 WorkflowStepper). API는 쓰지 않습니다.
	 * maxIterations는 run()처럼 이 호출 안에서 실행한 step 수로 셉니다.
	 * </pre>
	 *
	 * @param workflow  실행할 Workflow의 정의입니다.
	 * @param execution 지금 진행 중인 실행 1건입니다.
	 * @param stepLimit 이번 호출에서 실행할 step의 최대 개수입니다(forEach step은 반복 수와 상관없이 1개로 셉니다).
	 */
	public WorkFlowExecution run(WorkFlowDefinition workflow, WorkFlowExecution execution, int stepLimit) {
		return this.run(workflow, execution, stepLimit, NO_INPUT);
	}

	/**
	 * <pre>
	 * 지금 차례인 step 하나를, with를 계산하지 않고 받은 input으로 실행하고 멈춥니다.
	 * input은 with를 계산한 결과와 같은 모양이어야 합니다(TOOL은 인자 맵, AGENT류는 Agent input 모양의 값).
	 * 결과 저장(save...)과 다음 step 정하기는 run()과 같습니다.
	 *
	 * 테스트가 step 하나만 따로 떼어, 앞 step 없이 원하는 입력으로 확인할 때 씁니다(src/test의 WorkflowStepper). API는 쓰지 않습니다.
	 * forEach step은 반복마다 입력이 달라서 이 방법으로 실행할 수 없습니다(IllegalArgumentException).
	 * </pre>
	 *
	 * @param workflow  실행할 Workflow의 정의입니다.
	 * @param execution 지금 진행 중인 실행 1건입니다(currentStepIndex가 실행할 step을 가리킴).
	 * @param input     그 step에 넣을 값입니다(with 대신).
	 */
	public WorkFlowExecution runStepWith(WorkFlowDefinition workflow, WorkFlowExecution execution, Object input) {
		StepDefinition step = workflow.steps().get(execution.currentStepIndex());
		if (StepDefinition.forEachOf(step) != null) {
			throw new IllegalArgumentException("step[" + step.id() + "]은 forEach step이라 입력을 직접 넣어 실행할 수 없습니다.");
		}
		return this.run(workflow, execution, 1, input);
	}

	/** 입력을 따로 받지 않았다는 표시입니다(null도 입력 값이 될 수 있어서 따로 둡니다). */
	private static final Object NO_INPUT = new Object();

	/**
	 * run()의 본체입니다.
	 *
	 * @param firstInput 첫 step에 with 대신 넣을 값입니다. NO_INPUT이면 with를 계산합니다.
	 */
	private WorkFlowExecution run(WorkFlowDefinition workflow, WorkFlowExecution execution, int stepLimit, Object firstInput) {
		Object inputOverride = firstInput;
		int maxIterations = workflow.maxIterations() == null ? Constants.WorkFlow.DEFAULT_MAX_ITERATIONS : workflow.maxIterations();
		int currentIndex = execution.currentStepIndex();
		WorkFlowExecution currentExecution = execution;
		int executed = 0;
		// 뒤에서 돌고 있는 묶음(첫 step id -> 일). step 수를 정해 실행하거나(테스트) 입력을 바꿔 한 step만 돌릴 때는 뒤에서 돌리지 않고 차례로 합니다.
		boolean useBackground = stepLimit <= 0 && firstInput == NO_INPUT;
		Map<String, BackgroundRun> running = new LinkedHashMap<String, BackgroundRun>();

		try {
			// 이 실행이 쓸 정의 묶음을 실행 id에 이어 둡니다(Sub Agent 같은 다른 스레드도 같은 묶음을 찾도록). finally에서 풉니다.
			this.definitionSets.bind(currentExecution.executionId(), this.definitionSets.of(currentExecution));
			ExecContext.getInstance().put("WorkFlowExecution", currentExecution);

			// 처음 시작하는 실행이면 Workflow input을 남겨 둡니다. 이미 있으면 그대로 둡니다.
			// settings.startTime이 있으면 시작 시각을 state에 넣습니다. 이미 있으면(재개, 되감기) 그대로 둡니다.
			String startTimeState = workflow.startTimeState();
			if (startTimeState != null && !WorkFlowContext.state(currentExecution.context()).containsKey(startTimeState.trim())) {
				WorkFlowContext.state(currentExecution.context()).put(startTimeState.trim(),
					java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern(workflow.settings().startTime().format())));
			}
			if (currentIndex == 0) {
				this.snapshotRecorder.beginExecution(workflow.id(), currentExecution.executionId(), currentExecution.context().get(Constants.WorkFlow.Context.INPUT));
			}

			// 실행을 시작한 뒤에 정의 파일이 바뀌어 배포됐으면(버전이 다르면) 알려 둡니다. 실행은 지금 등록된 정의로 이어 갑니다.
			String startedVersion = WorkFlowContext.definitionVersion(currentExecution.context());
			if (startedVersion != null && !startedVersion.equals(workflow.version())) {
				this.warn("workflow[" + workflow.id() + "] 실행[" + currentExecution.executionId() + "]은 version " + startedVersion + "으로 시작했는데, 지금 등록된 정의는 version "
					+ workflow.version() + "입니다. 지금 정의로 이어서 실행합니다.");
			}

			// 결과를 합치지 못한 채 다시 시작하는 실행이면 묶음을 다시 띄웁니다.
			if (useBackground) {
				for (WorkFlowDefinition.Background background : workflow.backgrounds()) {
					if (WorkFlowContext.background(currentExecution.context()).contains(background.steps().get(0))) {
						running.put(background.steps().get(0), this.launch(workflow, background, currentExecution));
					}
				}
			}

			while (true) {

				// step 수 제한이 있으면(테스트의 한 step씩 실행), 다 채웠을 때 다음 step을 가리키는 상태로 멈춥니다.
				if (stepLimit > 0 && executed >= stepLimit) {
					return currentExecution;
				}

				/****************************************************************************************
				0) 사람이 일시정지를 요청했으면, 다음 step을 시작하지 않고 여기서 멈춥니다.
				   요청은 전용 컬럼에 있어서 step을 저장할 때 지워지지 않습니다.
				****************************************************************************************/
				WorkFlowContext.setCurrentStep(currentExecution.context(), workflow.steps().get(currentIndex).id());
				if (this.executionStore.isPauseRequested(currentExecution.executionId())) {
					this.joinAll(currentExecution, running);
					currentExecution = currentExecution.paused(currentIndex);
					this.executionStore.update(currentExecution);
					return currentExecution;
				}

				/****************************************************************************************
				1) 실행 횟수를 확인합니다. maxIterations를 넘어서면 무한 루프로 보고 FAILED로 끝냅니다.
				****************************************************************************************/
				if (++executed > maxIterations) {
					this.joinAll(currentExecution, running);
					return this.persistFailed(currentExecution, "최대 실행 횟수(settings.maxIterations = " + maxIterations + ")를 초과했습니다(루프 정지) - onFailure나 routes로 되돌아가는 step 구성을 다시 확인하십시오.");
				}

				/****************************************************************************************
				2) 지금 몇 번째 step인지(currentIndex)로 그 StepDefinition을 꺼내옵니다.
				****************************************************************************************/
				StepDefinition step = workflow.steps().get(currentIndex);

				/****************************************************************************************
				2-1) 횟수 한도(limit)가 있는 step이면 먼저 셉니다. 한도를 넘었으면 이 step을 실행하지 않고 limit.over로 갑니다.
				     실행 이력에는 "한도로 건너뜀" 한 줄을 남기고, 다음 step에는 via=limit으로 왔다고 적습니다.
				****************************************************************************************/
				// 이 step이 결과를 기다려야 하는 묶음을 먼저 합칩니다.
				for (BackgroundRun run : new ArrayList<BackgroundRun>(running.values())) {
					if (run.background.waitBefore().contains(step.id())) {
						this.join(currentExecution, running, run);
					}
				}

				StepOutcome outcome = null;
				String nextId;
				WorkFlowDefinition.Background background = useBackground ? this.backgroundOf(workflow, step.id()) : null;
				String overLimit = background == null ? this.countLimit(currentExecution, step) : null;
				if (background != null) {
					// 같은 묶음이 아직 돌고 있으면 끝내고 새로 띄웁니다. 본 흐름은 묶음 다음 step으로 바로 갑니다.
					if (running.containsKey(step.id())) {
						this.join(currentExecution, running, running.get(step.id()));
					}
					BackgroundRun run = this.launch(workflow, background, currentExecution);
					running.put(step.id(), run);
					nextId = run.exit;
					WorkFlowContext.setArrivedFrom(currentExecution.context(), step.id(), "background");
				} else if (overLimit != null) {
					inputOverride = NO_INPUT;
					nextId = StepDefinition.limitOf(step).over();
					this.appendLimitHistory(currentExecution, step, overLimit);
					WorkFlowContext.setArrivedFrom(currentExecution.context(), step.id(), "limit");
				} else {
					/****************************************************************************************
					3) 실제로 이 step을 실행합니다. forEach가 없으면 한 번만 실행하는 runOne()을,
					   있으면 여러 번 동시에 실행하는 runForEach()를 씁니다.
					****************************************************************************************/
					String recheck = null;
					try {
						// 3-0) step 직전에 비울 state(clear)를 지우고, 새로 읽을 문서 묶음(read)을 읽습니다. 읽지 못하면 step을 실행하지 않고 실패로 봅니다.
						WorkFlowContext.removeState(currentExecution.context(), StepDefinition.clearOf(step));
						outcome = this.readFileSet(workflow, currentExecution, step);
						if (outcome == null) {
							if (StepDefinition.forEachOf(step) != null) {
								outcome = this.runForEach(step, currentExecution);
							} else {
								outcome = this.runOne(step, currentExecution, inputOverride);
							}
							// 3-1) 검사 TOOL step에 fix가 있으면, 문제를 찾았을 때 Agent에게 고치게 하고 다시 검사합니다.
							if (!outcome.pending() && step instanceof ToolStepDefinition tool && tool.fix() != null) {
								Object[] fixed = this.fixIfNeeded(currentExecution, tool, outcome);
								outcome = (StepOutcome) fixed[0];
								recheck = (String) fixed[1];
							}
						}
						inputOverride = NO_INPUT; // 받은 입력은 첫 step에만 씁니다.
					} catch (Exception e) {
						// StepExecutor가 던진 예외(시스템 오류: 외부 연결 실패 등)는 onFailure로 보내지 않고 그 자리에서
						// 바로 FAILED로 끝냅니다. 재작성 루프 같은 onFailure 흐름은 "값이 틀렸다"는 비즈니스 실패를
						// 고치려는 것이지, 시스템 오류를 되풀이하려는 것이 아니기 때문입니다.
						// 스택은 로그 파일에 남깁니다. 실행 상태에는 한 줄 메시지만 들어가서, 그것만으로는 원인을 찾기 어렵습니다.
						this.error("step[" + step.id() + "] 실행 중 예외가 발생했습니다(executionId=" + currentExecution.executionId() + ")\n" + ProviderErrorMessage.stackTraceOf(e));
						this.joinAll(currentExecution, running);
						return this.persistFailed(currentExecution, "step[" + step.id() + "] 실행 중 예외가 발생했습니다 - " + ProviderErrorMessage.of(e));
					} finally {
						// step 안에서 Tool이 띄운 것을 정리할 기회를 줍니다(성공·실패·예외 모두).
						this.notifyStepEnded(currentExecution.executionId(), step.id());
					}

					/****************************************************************************************
					4) 결과가 대기(APPROVAL이 사람의 결정을 기다리는 중)면, 실행을 여기서 멈춥니다.
					****************************************************************************************/
					if (outcome.pending()) {
						this.joinAll(currentExecution, running);
						currentExecution = currentExecution.waitingApproval(currentIndex);
						this.executionStore.update(currentExecution);
						return currentExecution;
					}

					/****************************************************************************************
					5) 이번 step의 결과를 그 step의 save에 적힌 이름으로 state에 저장해서,
					   다음 step들이 "${state.이름}"으로 가져다 쓸 수 있게 합니다(성공이든 실패든 저장합니다).
					****************************************************************************************/
					WorkFlowContext.saveOutput(currentExecution.context(), step.output(), outcome.input(), outcome.output(), outcome.error(), outcome.items(), outcome.notice());

					/****************************************************************************************
					6) nextStepId()로 다음에 갈 곳을 정합니다(step id, 또는 END/FAIL/STOP 예약어).
					   ROUTER가 routes에 없는 경로를 고르면 예외를 던지는데, 여기서 잡아서 FAILED로 남깁니다.
					****************************************************************************************/
					try {
						// 고친 뒤 다른 step에서 다시 검사하는 fix(recheck)면 그리로 갑니다.
						nextId = recheck != null ? recheck : this.nextStepId(workflow, step, outcome);
					} catch (Exception e) {
						this.joinAll(currentExecution, running);
						return this.persistFailed(currentExecution, "step[" + step.id() + "]의 다음 step을 정하는 중 예외가 발생했습니다 - " + e.getMessage());
					}

					/****************************************************************************************
					6-1) 사람의 승인과 감독의 판정을 결정 기록에 남깁니다(${decisions}, ${arrival}).
					     LLM을 부르는 step이 성공했으면, 그 step이 받아 쓴 결정(arrival)을 비웁니다.
					****************************************************************************************/
					this.noteDecision(currentExecution, step, outcome, nextId);

					/****************************************************************************************
					6-2) 다음 step에 "어디서 어떤 길로 왔는지"를 적어 둡니다. 다음 step의 실행 이력에 함께 남습니다.
					****************************************************************************************/
					WorkFlowContext.setArrivedFrom(currentExecution.context(), step.id(), recheck != null ? "fix" : this.viaOf(step, outcome));
				}

				/****************************************************************************************
				7) 다음 곳으로 갑니다.
				   - END    : Workflow 전체를 성공으로 끝냅니다. workflow의 return을 계산한 값을 최종 결과로 남깁니다
				              (return을 적지 않았으면 state 전체).
				   - FAIL   : Workflow 전체를 실패로 끝냅니다.
				   - STOP   : Workflow 전체를 종료합니다(실패가 아니라 그만두기로 한 것, 상태는 CANCELLED).
				   - step id: 그 step으로 이동해서 while 루프를 계속 돕니다(앞쪽 step이면 재시도 루프).
				****************************************************************************************/
				if (Constants.WorkFlow.END_SENTINEL.equals(nextId) || Constants.WorkFlow.FAIL_SENTINEL.equals(nextId) || Constants.WorkFlow.STOP_SENTINEL.equals(nextId)) {
					this.joinAll(currentExecution, running);
				}
				if (Constants.WorkFlow.END_SENTINEL.equals(nextId)) {
					Object result;
					try {
						result = workflow.returnValue() == null
							? new LinkedHashMap<String, Object>(WorkFlowContext.state(currentExecution.context()))
							: ContextResolver.resolve(workflow.returnValue(), currentExecution.context(), null);
					} catch (ExpressionException e) {
						return this.persistFailed(currentExecution, "Workflow의 return을 만들지 못했습니다 - " + e.getMessage());
					}
					currentExecution = currentExecution.done(result);
					this.executionStore.update(currentExecution);
					return currentExecution;
				}
				if (Constants.WorkFlow.FAIL_SENTINEL.equals(nextId)) {
					return this.persistFailed(currentExecution, outcome == null ? "step[" + step.id() + "]이 " + overLimit + " limit.over가 FAIL이라 Workflow를 끝냈습니다." : this.failMessage(step, outcome));
				}
				if (Constants.WorkFlow.STOP_SENTINEL.equals(nextId)) {
					String reason = outcome == null ? "step[" + step.id() + "]이 " + overLimit + " limit.over가 STOP이라 Workflow를 종료했습니다." : this.stopMessage(step, outcome);
					currentExecution = currentExecution.cancelled(reason);
					this.executionStore.update(currentExecution);
					return currentExecution;
				}
				int nextIndex = this.indexOf(workflow.steps(), nextId);
				if (nextIndex < 0) {
					this.joinAll(currentExecution, running);
					return this.persistFailed(currentExecution, "workflow[" + workflow.id() + "]에 없는 step id로 이동하려 했습니다: " + nextId);
				}
				currentIndex = nextIndex;
				// 다음 step을 시작하기 전에 서버가 죽어도 재개할 자리를 찾도록 함께 저장합니다.
				WorkFlowContext.setCurrentStep(currentExecution.context(), nextId);
				currentExecution = currentExecution.advanceTo(currentIndex);
				this.executionStore.update(currentExecution);
			}
			
		} catch (Exception e) {
			throw e;
		} finally {
			// 실행이 어떤 이유로든 루프를 벗어나면, 다음 step을 위해 남겨 둔 것(임시 시험 서버 등)을 모두 정리합니다.
			this.notifyExecutionLeft(currentExecution.executionId(), currentExecution.status() == WorkFlowExecutionStatus.WAITING_APPROVAL
				|| currentExecution.status() == WorkFlowExecutionStatus.PAUSED);
			ExecContext.getInstance().removeCurrentContext();
			this.definitionSets.unbind(currentExecution.executionId());
		}
		
	}

	/**
	 * <pre>
	 * 실행이 루프를 벗어났다고 StepEndListener들에게 알립니다.
	 * 리스너 하나가 실패해도 다른 리스너는 부릅니다. 로그만 남깁니다.
	 * </pre>
	 *
	 * @param executionId 실행 id
	 * @param resumable   승인 대기나 일시정지라 다시 이어질 수 있는가
	 */
	private void notifyExecutionLeft(String executionId, boolean resumable) {
		for (StepEndListener listener : this.stepEndListeners) {
			try {
				listener.executionLeft(executionId, resumable);
			} catch (RuntimeException e) {
				this.error("실행 종료 정리(" + listener.getClass().getSimpleName() + ")에 실패했습니다(executionId=" + executionId + ") - " + e.getMessage());
			}
		}
	}

	/**
	 * <pre>
	 * step이 끝났다고 StepEndListener들에게 알립니다.
	 * 리스너 하나가 실패해도 Workflow 진행은 막지 않습니다. 로그만 남깁니다.
	 * </pre>
	 *
	 * @param executionId 실행 id
	 * @param stepId      끝난 step id
	 */
	private void notifyStepEnded(String executionId, String stepId) {
		for (StepEndListener listener : this.stepEndListeners) {
			try {
				listener.stepEnded(executionId, stepId);
			} catch (RuntimeException e) {
				this.error("step[" + stepId + "] 종료 처리(" + listener.getClass().getSimpleName() + ")에 실패했습니다(executionId=" + executionId + ") - " + e.getMessage());
			}
		}
	}

	/**
	 * 실행을 FAILED 상태로 저장하고 그 상태를 돌려줍니다.
	 *
	 * @param execution    실패로 끝낼 실행입니다.
	 * @param errorMessage 실패 사유입니다.
	 */
	private WorkFlowExecution persistFailed(WorkFlowExecution execution, String errorMessage) {
		WorkFlowExecution failed = execution.failed(errorMessage);
		this.executionStore.update(failed);
		return failed;
	}

	/** 뒤에서 돌린 step 하나의 결과. 본 흐름의 state에는 나중에 합칩니다. */
	private record BackgroundStep(StepDefinition step, StepOutcome outcome, Map<String, Object> from, Instant finishedAt) {
	}

	/** 뒤에서 도는 묶음 하나 */
	private static final class BackgroundRun {
		private WorkFlowDefinition.Background background;
		/** 묶음이 끝나면 본 흐름이 가는 step */
		private String exit;
		private Future<List<BackgroundStep>> future;
	}

	private WorkFlowDefinition.Background backgroundOf(WorkFlowDefinition workflow, String stepId) {
		for (WorkFlowDefinition.Background background : workflow.backgrounds()) {
			if (background.steps().get(0).equals(stepId)) {
				return background;
			}
		}
		return null;
	}

	/**
	 * <pre>
	 * 묶음을 state의 사본에서 돌리기 시작합니다. 본 흐름의 context는 다른 스레드가 고치지 않습니다.
	 * 결과와 실행 이력은 join()이 본 흐름의 스레드에서 합칩니다.
	 * </pre>
	 */
	private BackgroundRun launch(final WorkFlowDefinition workflow, final WorkFlowDefinition.Background background, WorkFlowExecution execution) {
		Map<String, Object> context = new LinkedHashMap<String, Object>(execution.context());
		context.put(Constants.WorkFlow.Context.STATE, new LinkedHashMap<String, Object>(WorkFlowContext.state(execution.context())));
		final WorkFlowExecution copy = new WorkFlowExecution(execution.executionId(), execution.workflowId(), execution.caller(), execution.sessionId(),
			execution.status(), execution.currentStepIndex(), context, execution.output(), execution.errorMessage(), execution.createdAt(), execution.updatedAt(),
			execution.requestedBy(), execution.definitionSetId());
		BackgroundRun run = new BackgroundRun();
		run.background = background;
		run.exit = this.exitOf(workflow, background);
		WorkFlowContext.markBackground(execution.context(), background.steps().get(0), true);
		// 사람의 결정(arrival)은 묶음의 Agent가 받아 갔으므로 본 흐름에서는 비웁니다.
		for (String id : background.steps()) {
			if (workflow.steps().get(this.indexOf(workflow.steps(), id)) instanceof AgentStepDefinition) {
				WorkFlowContext.clearArrival(execution.context());
			}
		}
		run.future = this.threadPools.backgroundExecutor().submit(new Callable<List<BackgroundStep>>() {
			@Override
			public List<BackgroundStep> call() {
				return WorkFlowExecutor.this.runBackground(workflow, background, copy);
			}
		});
		return run;
	}

	/** 묶음에서 밖으로 나가는 step id입니다. 기동 검사가 하나뿐임을 확인합니다. */
	private String exitOf(WorkFlowDefinition workflow, WorkFlowDefinition.Background background) {
		StepDefinition last = workflow.steps().get(this.indexOf(workflow.steps(), background.steps().get(background.steps().size() - 1)));
		String next = StepDefinition.nextOf(last);
		return next != null ? next : this.nextSequentialId(workflow.steps(), last.id());
	}

	private List<BackgroundStep> runBackground(WorkFlowDefinition workflow, WorkFlowDefinition.Background background, WorkFlowExecution copy) {
		List<BackgroundStep> done = new ArrayList<BackgroundStep>();
		ExecContext.getInstance().put("WorkFlowExecution", copy);
		try {
			String id = background.steps().get(0);
			while (background.steps().contains(id)) {
				StepDefinition step = workflow.steps().get(this.indexOf(workflow.steps(), id));
				Map<String, Object> from = WorkFlowContext.arrivedFrom(copy.context());
				StepOutcome outcome;
				try {
					WorkFlowContext.removeState(copy.context(), StepDefinition.clearOf(step));
					outcome = this.call(step, copy, null, NO_INPUT);
				} catch (RuntimeException e) {
					// 본 흐름을 멈추지 않고 이 step의 실패로 남깁니다(saveError, onFailure).
					this.error("뒤에서 돌던 step[" + id + "] 실행 중 예외가 발생했습니다(executionId=" + copy.executionId() + ")\n" + ProviderErrorMessage.stackTraceOf(e));
					outcome = StepOutcome.failure(null, ProviderErrorMessage.of(e));
				} finally {
					this.notifyStepEnded(copy.executionId(), id);
				}
				done.add(new BackgroundStep(step, outcome, from, Instant.now()));
				WorkFlowContext.saveOutput(copy.context(), step.output(), outcome.input(), outcome.output(), outcome.error(), outcome.items(), outcome.notice());
				WorkFlowContext.setArrivedFrom(copy.context(), id, this.viaOf(step, outcome));
				id = this.nextStepId(workflow, step, outcome);
			}
			return done;
		} finally {
			ExecContext.getInstance().removeCurrentContext();
		}
	}

	private void joinAll(WorkFlowExecution execution, Map<String, BackgroundRun> running) {
		for (BackgroundRun run : new ArrayList<BackgroundRun>(running.values())) {
			this.join(execution, running, run);
		}
	}

	/** 묶음이 끝나기를 기다려 결과를 state와 실행 이력에 넣습니다. */
	private void join(WorkFlowExecution execution, Map<String, BackgroundRun> running, BackgroundRun run) {
		String head = run.background.steps().get(0);
		List<BackgroundStep> done;
		try {
			done = run.future.get();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("뒤에서 도는 step[" + head + "]을 기다리다 중단됐습니다.", e);
		} catch (ExecutionException e) {
			throw new IllegalStateException("뒤에서 도는 step[" + head + "] 실행에 실패했습니다 - " + e.getCause().getMessage(), e.getCause());
		}
		for (BackgroundStep one : done) {
			WorkFlowContext.removeState(execution.context(), StepDefinition.clearOf(one.step()));
			WorkFlowContext.saveOutput(execution.context(), one.step().output(), one.outcome().input(), one.outcome().output(), one.outcome().error(),
				one.outcome().items(), one.outcome().notice());
			this.appendHistory(execution, one.step(), one.step().id(), one.outcome(), one.from(), one.finishedAt());
		}
		WorkFlowContext.markBackground(execution.context(), head, false);
		running.remove(head);
	}

	/**
	 * forEach가 없는 step을 한 번 실행합니다. 대기 중이 아니면 실행 이력을 한 줄 남깁니다.
	 *
	 * @param step      실행할 step의 정의입니다.
	 * @param execution 지금 진행 중인 실행입니다.
	 */
	private StepOutcome runOne(StepDefinition step, WorkFlowExecution execution, Object inputOverride) {
		StepOutcome outcome = this.call(step, execution, null, inputOverride);
		if (!outcome.pending()) {
			this.appendHistory(execution, step, step.id(), outcome);
		}
		return outcome;
	}

	/**
	 * <pre>
	 * forEach가 있는 step을 리스트 항목 개수만큼 동시에 실행합니다.
	 * dependsOn을 적었으면, 기댄 앞 항목이 어긋난 항목은 LLM 없이 건너뜁니다(require 칸이 false인 결과, record의 skipped: true).
	 * sequential: true이면 동시에 돌리지 않고 목록 순서대로 하나씩 돌립니다. 앞 반복이 실패하면 거기서 멈추고 나머지는 실행하지 않으며(기록에는 실패로 남깁니다),
	 * 각 반복은 앞 반복들의 결과를 ${previous}로 읽습니다.
	 *
	 * forEach 표현식이 가리키는 리스트의 항목마다, 그 항목을 변수(${item} 또는 itemVariable에 적은 이름)로 넣고 with를 채워 실행합니다.
	 * 모든 반복이 끝나면 반복 순서대로 실행 이력을 남기고, 반복별 input과 output을 각각 순서대로 리스트로 모읍니다
	 * (step의 saveInput / save로 저장하는 값이 리스트가 됩니다).
	 * 반복이 하나라도 실패하면 이 step 전체가 실패입니다. 반복할 항목이 하나도 없으면 빈 결과로 성공 처리합니다.
	 *
	 * forEach 표현식을 계산하지 못하거나 그 값이 리스트가 아니면, 이 step은 실패로 처리됩니다(onFailure를 따릅니다).
	 * 반복 하나가 StepExecutor 예외(시스템 오류)를 던지면, 그 반복의 실행 이력을 남긴 뒤 예외를 그대로 올려보내서 실행 전체를 FAILED로 끝냅니다(run()의 3번 설명 참고).
	 * </pre>
	 *
	 * @param step      실행할 step의 정의입니다(forEach가 설정되어 있습니다).
	 * @param execution 지금 진행 중인 실행입니다.
	 */
	private StepOutcome runForEach(StepDefinition step, WorkFlowExecution execution) {
		long start = System.nanoTime();
		String forEach = StepDefinition.forEachOf(step);
		Object rawList;
		try {
			// forEach 자체에는 반복 변수가 없습니다(변수는 각 반복의 with를 채울 때만 씁니다). 그래서 variables는 null입니다.
			rawList = ContextResolver.resolve(forEach, execution.context(), null);
		} catch (ExpressionException e) {
			return this.failedBeforeRun(execution, step, "forEach - " + e.getMessage());
		}
		if (!(rawList instanceof List<?> items)) {
			return this.failedBeforeRun(execution, step, "forEach[" + forEach + "]의 값이 리스트가 아닙니다(현재 값=" + rawList + ").");
		}

		String itemKey = StepDefinition.itemKeyOf(step);
		boolean sequential = StepDefinition.sequentialOf(step);
		// 동시 실행이면 반복을 모두 먼저 띄웁니다. 차례로 도는 step(sequential)은 앞 반복이 끝난 뒤에 다음 반복을 띄웁니다.
		List<CompletableFuture<StepOutcome>> futures = new ArrayList<>(items.size());
		if (!sequential) {
			for (int index = 0; index < items.size(); index++) {
				Map<String, Object> variables = new HashMap<>();
				variables.put(itemKey, items.get(index));
				futures.add(this.startIteration(step, execution, variables, index));
			}
		}

		boolean allSuccess = true;
		ForEachDependsOn dependsOn = StepDefinition.dependsOnOf(step);
		// 어긋난 항목의 순번(1부터) -> 처음 어긋난 항목의 순번. 건너뛴 항목도 담아 뒤 항목이 원인을 바로 알게 합니다.
		Map<Integer, Integer> broken = new HashMap<>();
		List<Object> inputs = new ArrayList<>();
		List<Object> outputs = new ArrayList<>();
		List<String> errors = new ArrayList<>();
		// 반복마다 "무엇으로 돌았고 어떻게 됐는지"를 한 건으로 묶어 둡니다(step의 saveEach로 저장할 수 있습니다).
		List<Object> records = new ArrayList<>();
		for (int i = 0; i < items.size(); i++) {
			String historyId = step.id() + "[" + i + "]";
			if (sequential && !allSuccess) {
				// 앞 반복이 실패했으면 뒤 반복은 실행하지 않습니다(뒤 반복이 앞 반복의 결과를 쓰기 때문입니다). 실행 이력에는 남기지 않고 기록 한 건만 둡니다.
				inputs.add(null);
				outputs.add(null);
				Map<String, Object> skipped = new LinkedHashMap<>();
				skipped.put("item", items.get(i));
				skipped.put("input", null);
				skipped.put("result", null);
				skipped.put("error", "앞 반복이 실패해 실행하지 않았습니다.");
				skipped.put("success", Boolean.FALSE);
				records.add(skipped);
				continue;
			}
			Integer brokenBy = dependsOn == null ? null : brokenNeed(items.get(i), dependsOn, broken);
			if (brokenBy != null) {
				// 기댄 앞 항목이 어긋났습니다. LLM도 실행 이력도 없이 require 칸이 모두 false인 결과만 남깁니다.
				Map<String, Object> result = new LinkedHashMap<>();
				for (String name : dependsOn.require()) {
					result.put(name, Boolean.FALSE);
				}
				broken.put(Integer.valueOf(i + 1), brokenBy);
				inputs.add(null);
				outputs.add(result);
				Map<String, Object> skipped = new LinkedHashMap<>();
				skipped.put("item", items.get(i));
				skipped.put("input", null);
				skipped.put("result", result);
				skipped.put("error", "앞 " + brokenBy + "번째 항목이 어긋나 실행하지 않았습니다.");
				skipped.put("success", Boolean.TRUE);
				skipped.put("skipped", Boolean.TRUE);
				records.add(skipped);
				continue;
			}
			CompletableFuture<StepOutcome> future;
			if (sequential) {
				Map<String, Object> variables = new HashMap<>();
				variables.put(itemKey, items.get(i));
				// 앞 반복들의 결과를 복사해 넘깁니다(이번 반복이 도는 동안 목록이 바뀌지 않게).
				variables.put(Constants.WorkFlow.PREVIOUS_VARIABLE_KEY, PreviousProjection.keep(outputs, StepDefinition.previousFieldsOf(step)));
				future = this.startIteration(step, execution, variables, i);
			} else {
				future = futures.get(i);
			}
			StepOutcome outcome;
			try {
				outcome = future.join();
			} catch (CompletionException e) {
				Throwable cause = e.getCause() == null ? e : e.getCause();
				this.appendHistory(execution, step, historyId, StepOutcome.failure(null, ProviderErrorMessage.of(cause)));
				throw new IllegalStateException(historyId + " - " + cause.getMessage(), cause);
			}
			this.appendHistory(execution, step, historyId, outcome);
			if (!outcome.success()) {
				allSuccess = false;
				errors.add(historyId + ": " + outcome.error());
			}
			if (dependsOn != null && !(outcome.success() && allTrue(outcome.output(), dependsOn.require()))) {
				broken.put(Integer.valueOf(i + 1), Integer.valueOf(i + 1));
			}
			inputs.add(outcome.input());
			outputs.add(outcome.output());
			Map<String, Object> record = new LinkedHashMap<>();
			record.put("item", items.get(i));
			record.put("input", outcome.input());
			record.put("result", outcome.output());
			record.put("error", outcome.error());
			record.put("success", outcome.success());
			records.add(record);
		}
		String error = errors.isEmpty() ? null : String.join("\n", errors);
		return StepOutcome.forEach(allSuccess, inputs, outputs, error, (System.nanoTime() - start) / 1_000_000, records);
	}

	/**
	 * <pre>
	 * item이 기대는 앞 항목 가운데 어긋난 것이 있으면, 처음 어긋난 항목의 순번(1부터)을 돌려줍니다. 없으면 null입니다.
	 * 순번 칸이 없거나 빈칸이거나 숫자로 읽지 못하면 기대는 것이 없는 것으로 봅니다(건너뛰지 않고 실행합니다).
	 * </pre>
	 */
	private static Integer brokenNeed(Object item, ForEachDependsOn dependsOn, Map<Integer, Integer> broken) {
		Object value = item instanceof Map<?, ?> map ? map.get(dependsOn.field()) : null;
		if (value == null) {
			return null;
		}
		Integer first = null;
		for (String token : String.valueOf(value).split(",")) {
			String number = token.strip();
			if (!number.matches("[0-9]{1,9}")) {
				return null;
			}
			Integer cause = broken.get(Integer.valueOf(number));
			if (cause != null && (first == null || cause.intValue() < first.intValue())) {
				first = cause;
			}
		}
		return first;
	}

	/** 결과 맵의 names 칸이 모두 true인지 봅니다. */
	private static boolean allTrue(Object output, List<String> names) {
		if (!(output instanceof Map<?, ?> map)) {
			return false;
		}
		for (String name : names) {
			if (!"true".equals(String.valueOf(map.get(name)))) {
				return false;
			}
		}
		return true;
	}

	/**
	 * forEach 반복 하나를 forEach 전용 풀에서 실행하기 시작합니다.
	 * 반복마다 이번 항목을 변수로 넣습니다. 순번은 step 스냅숏과 Tool 호출이 반복을 가르는 데 씁니다.
	 *
	 * @param step      실행할 step의 정의입니다.
	 * @param execution 지금 진행 중인 실행입니다.
	 * @param variables 표현식에 넣을 변수입니다({item: 이번 항목} 등).
	 * @param index     이번 반복의 순번입니다(0부터).
	 */
	private CompletableFuture<StepOutcome> startIteration(StepDefinition step, WorkFlowExecution execution, Map<String, Object> variables, int index) {
		final Integer iteration = Integer.valueOf(index);
		// 항목 id: idField를 적었으면 그 칸, 아니면 id 칸입니다. Tool이 남기는 기록을 항목별로 가를 때 씁니다.
		String idField = StepDefinition.idFieldOf(step);
		final String itemId = variables != null && variables.get(StepDefinition.itemKeyOf(step)) instanceof Map<?, ?> item && item.get(idField == null ? "id" : idField) != null
			? String.valueOf(item.get(idField == null ? "id" : idField)) : null;
		return CompletableFuture.supplyAsync(new Supplier<StepOutcome>() {
			@Override
			public StepOutcome get() {
				StepRef.iterationOfThread(iteration, itemId);
				// 이 실행의 LLM 기록 폴더를 반복 스레드도 알도록 넣습니다.
				ExecContext.getInstance().put("WorkFlowExecution", execution);
				try {
					return WorkFlowExecutor.this.call(step, execution, variables, NO_INPUT);
				} finally {
					ExecContext.getInstance().removeCurrentContext();
					StepRef.iterationOfThread(null);
				}
			}
		}, this.threadPools.forEachExecutor()); // 공용 풀이 아니라 forEach 전용 풀에서 돕니다(WorkFlowThreadPools).
	}

	/**
	 * StepExecutor를 부르기 전에 이미 실패한 경우(forEach 리스트를 찾지 못한 경우 등)의 결과를 만듭니다.
	 * 실행 이력도 한 줄 남깁니다.
	 *
	 * @param execution 지금 진행 중인 실행입니다.
	 * @param step      실패한 step의 정의입니다.
	 * @param reason    실패 사유입니다.
	 */
	private StepOutcome failedBeforeRun(WorkFlowExecution execution, StepDefinition step, String reason) {
		StepOutcome outcome = StepOutcome.failure(null, reason);
		this.appendHistory(execution, step, step.id(), outcome);
		return outcome;
	}

	/**
	 * <pre>
	 * step을 실제로 한 번 실행합니다.
	 * - with 표현식을 계산하고
	 * - step 종류에 맞는 StepExecutor를 부르고
	 * - 실제로 넘긴 입력과 걸린 시간을 결과에 채웁니다.
	 * 표현식을 계산하지 못하면 StepExecutor를 부르지 않고 실패 결과를 돌려줍니다(onFailure를 따릅니다).
	 * StepExecutor가 던진 예외(시스템 오류)는 잡지 않고 그대로 올려보내서, run()이 onFailure를 거치지 않고 실행 전체를 FAILED로 끝내게 합니다.
	 * forEach의 반복들이 동시에 부를 수 있도록, 이 메서드는 실행 이력을 직접 남기지 않습니다.
	 * </pre>
	 *
	 * @param step      실행할 step의 정의입니다.
	 * @param execution 지금 진행 중인 실행입니다.
	 * @param variables with 표현식에 넣을 변수입니다(forEach 반복이면 {item: 이번 항목}, 아니면 null).
	 * @param inputOverride with 대신 넣을 값입니다(runStepWith()). NO_INPUT이면 with를 계산합니다.
	 */
	private StepOutcome call(StepDefinition step, WorkFlowExecution execution, Map<String, Object> variables, Object inputOverride) {
		long start = System.nanoTime();
		Object resolvedInput = null;
		StepOutcome outcome;
		try {
			resolvedInput = inputOverride != NO_INPUT ? inputOverride : this.resolveInput(step, execution.context(), variables);
			outcome = this.runSnapshotted(execution, step, resolvedInput, this.toolLimitOf(step, execution.context(), variables));
		} catch (ExpressionException e) {
			outcome = StepOutcome.failure(null, "input을 채우지 못했습니다 - " + e.getMessage());
		}
		return outcome.withCall(resolvedInput, (System.nanoTime() - start) / 1_000_000);
	}

	/**
	 * <pre>
	 * step을 실행하면서 그 장면을 스냅숏으로 남깁니다(StepSnapshotRecorder). APPROVAL step은 남기지 않습니다.
	 * StepExecutor가 예외를 던져도 스냅숏은 실패로 닫고 예외는 그대로 올려보냅니다.
	 * </pre>
	 */
	private StepOutcome runSnapshotted(WorkFlowExecution execution, StepDefinition step, Object resolvedInput, Integer toolLimit) {
		if (step instanceof ApprovalStepDefinition) {
			return this.runStep(execution, step, resolvedInput, toolLimit);
		}
		StepRef stepRef = StepRef.of(execution.executionId(), step.id());
		this.snapshotRecorder.beginStep(stepRef, execution.workflowId(), step.type().name(), StepDefinition.refOf(step), resolvedInput);
		StepOutcome outcome = null;
		String thrown = null;
		try {
			outcome = this.runStep(execution, step, resolvedInput, toolLimit);
			return outcome;
		} catch (RuntimeException e) {
			thrown = ProviderErrorMessage.of(e);
			throw e;
		} finally {
			if (outcome != null) {
				this.snapshotRecorder.endStep(stepRef, outcome.success(), outcome.output(), outcome.error());
			} else {
				this.snapshotRecorder.endStep(stepRef, false, null, thrown);
			}
		}
	}

	/**
	 * <pre>
	 * step의 with(record 필드 이름은 input)를 컨텍스트로 채웁니다(표현식은 값을 읽어 와 채우고, 리터럴은 그대로 둡니다).
	 * - AGENT/SUPERVISOR/ROUTER: with(Agent input 모양에 따라 값 하나 또는 맵)을 계산해서 돌려줍니다.
	 *   with는 필수라서 엔진이 켜질 때 이미 검사되어 있습니다.
	 * - TOOL: with(맵)를 계산해서 맵으로 돌려줍니다. with가 없으면 빈 맵입니다.
	 * - APPROVAL: with가 없는 step이라 null입니다.
	 * </pre>
	 *
	 * @param step      with를 계산할 step의 정의입니다.
	 * @param context   실행 컨텍스트입니다.
	 * @param variables 표현식에 넣을 변수입니다(forEach 반복이 아니면 null).
	 */
	private Object resolveInput(StepDefinition step, Map<String, Object> context, Map<String, Object> variables) {
		switch (step) {
			case AgentStepDefinition agent:
				return ContextResolver.resolve(agent.input(), context, variables);
			case SupervisorStepDefinition supervisor:
				return ContextResolver.resolve(supervisor.input(), context, variables);
			case RouterStepDefinition router:
				return ContextResolver.resolve(router.input(), context, variables);
			case ToolStepDefinition tool:
				return tool.input() == null ? Map.of() : ContextResolver.resolve(tool.input(), context, variables);
			case ApprovalStepDefinition approval:
				return null;
		}
	}

	/**
	 * <pre>
	 * step 종류에 맞는 StepExecutor에게 채워진 입력을 넘겨 실행합니다. step 정의와 StepExecutor는 1:1입니다.
	 * StepDefinition이 sealed interface라서, 새 step 종류를 추가하고 여기를 빠뜨리면 컴파일 오류로 알려줍니다.
	 * </pre>
	 *
	 * @param execution     지금 진행 중인 실행입니다.
	 * @param step          실행할 step의 정의입니다.
	 * @param resolvedInput resolveInput()이 계산한 입력입니다(TOOL은 맵, AGENT류는 Agent input 모양, APPROVAL은 null).
	 * @param toolLimit     AGENT step의 maxToolCalls를 계산한 값입니다. 없으면 null(Agent 정의를 따름)
	 */
	@SuppressWarnings("unchecked")
	private StepOutcome runStep(WorkFlowExecution execution, StepDefinition step, Object resolvedInput, Integer toolLimit) {

		ExecContext.getInstance().put("StepDefinition", step);

		switch (step) {
			case AgentStepDefinition agent:
				return this.agentStepExecutor.run(execution, agent, resolvedInput, toolLimit);
			case SupervisorStepDefinition supervisor:
				return this.supervisorStepExecutor.run(execution, supervisor, resolvedInput);
			case RouterStepDefinition router:
				return this.routerStepExecutor.run(execution, router, resolvedInput);
			case ToolStepDefinition tool:
				return this.toolStepExecutor.run(execution, tool, (Map<String, Object>) resolvedInput);
			case ApprovalStepDefinition approval:
				return this.approvalStepExecutor.run(execution, approval);
		}
	}

	/**
	 * step 실행 이력을 한 줄 남깁니다.
	 *
	 * @param execution 지금 진행 중인 실행입니다.
	 * @param step      실행한 step의 정의입니다.
	 * @param historyId 이력에 남길 step id입니다(forEach 반복이면 "id[0]"처럼 순번이 붙습니다).
	 * @param outcome   실행 결과입니다.
	 */
	private void appendHistory(WorkFlowExecution execution, StepDefinition step, String historyId, StepOutcome outcome) {
		this.appendHistory(execution, step, historyId, outcome, WorkFlowContext.arrivedFrom(execution.context()), Instant.now());
	}

	/** 어디서 왔는지와 끝난 시각을 지정해 이력을 남깁니다(뒤에서 돈 step은 나중에 적으므로). */
	private void appendHistory(WorkFlowExecution execution, StepDefinition step, String historyId, StepOutcome outcome, Map<String, Object> from, Instant finishedAt) {
		StepHistoryEntry stepHistoryEntry = new StepHistoryEntry(
			historyId, step.type()
			, StepDefinition.refOf(step)
			, outcome.success()
			, outcome.durationMs()
			, (outcome.success() ? JsonSchemaUtil.toText(outcome.output()) : null)
			, outcome.error()
			, finishedAt
			, from == null ? null : textOf(from.get("step"))
			, from == null ? null : textOf(from.get("via"))
		);
		this.executionStore.appendHistory(
			execution.executionId(),
			stepHistoryEntry
		);
	}

	/**
	 * <pre>
	 * step 하나가 끝난 뒤 결정 기록을 정리합니다.
	 * - LLM을 부르는 step(AGENT, SUPERVISOR, ROUTER)이 성공했으면 arrival을 비웁니다. 그 step이 ${arrival}로 받아 썼기 때문입니다.
	 *   실패했으면 그대로 둡니다. 같은 step을 되감아 다시 돌릴 때도 같은 지시를 받아야 하기 때문입니다.
	 * - APPROVAL은 사람이 고른 결정과 의견을, SUPERVISOR는 통과/불통과와 사유를 기록하고 arrival로 둡니다.
	 *   TOOL step은 arrival을 건드리지 않으므로, 문서를 읽는 TOOL step을 거쳐도 다음 Agent step이 결정을 받습니다.
	 * </pre>
	 *
	 * @param execution 지금 진행 중인 실행입니다.
	 * @param step    방금 끝난 step의 정의입니다.
	 * @param outcome 그 step의 결과입니다.
	 * @param nextId  다음에 갈 곳입니다(step id, END, FAIL).
	 */
	@SuppressWarnings("unchecked")
	private void noteDecision(WorkFlowExecution execution, StepDefinition step, StepOutcome outcome, String nextId) {
		Map<String, Object> context = execution.context();
		boolean callsLlm = step instanceof AgentStepDefinition || step instanceof SupervisorStepDefinition || step instanceof RouterStepDefinition;
		if (callsLlm && outcome.success()) {
			WorkFlowContext.clearArrival(context);
		}
		if (!(outcome.output() instanceof Map)) {
			return;
		}
		Map<String, Object> output = (Map<String, Object>) outcome.output();
		if (step instanceof ApprovalStepDefinition) {
			WorkFlowContext.recordDecision(context, step.id(), step.name(), step.type().name(), textOf(output.get("decision")), textOf(output.get("approver")), textOf(output.get("comment")), nextId,
				// 승인의 이력 줄은 방금 적었으므로 마지막 줄입니다.
				Integer.valueOf(this.executionStore.findHistory(execution.executionId()).size() - 1));
		} else if (step instanceof SupervisorStepDefinition) {
			String verdict = Boolean.TRUE.equals(output.get("pass")) ? "통과" : "불통과";
			WorkFlowContext.recordDecision(context, step.id(), step.name(), step.type().name(), verdict, null, textOf(output.get("reason")), nextId);
		}
	}

	/**
	 * <pre>
	 * step의 read:에 적은 문서 묶음을 새로 읽어 같은 이름의 state에 둡니다(Workflow files:, 범용 Tool readFiles).
	 * 읽기는 "step id.read"라는 TOOL step처럼 실행되어 실행 이력과 step 기록에 남습니다.
	 * 읽지 못했으면 step을 실행하지 않고 그 사유로 실패한 결과를 돌려줍니다(step의 onFailure를 따릅니다). read가 없거나 읽었으면 null입니다.
	 * </pre>
	 *
	 * @param workflow  실행 중인 Workflow의 정의입니다.
	 * @param execution 지금 진행 중인 실행입니다.
	 * @param step      read:를 적었을 수 있는 step입니다.
	 */
	private StepOutcome readFileSet(WorkFlowDefinition workflow, WorkFlowExecution execution, StepDefinition step) {
		String set = StepDefinition.readOf(step);
		if (set == null) {
			return null;
		}
		ToolStepDefinition readStep = workflow.readStep(step.id(), set);
		StepOutcome read = this.runOne(readStep, execution, NO_INPUT);
		WorkFlowContext.saveOutput(execution.context(), readStep.output(), read.input(), read.output(), read.error(), read.items());
		if (read.success()) {
			return null;
		}
		return StepOutcome.failure(null, "문서 묶음 '" + set + "'을 읽지 못해 실행하지 않았습니다 - " + read.error());
	}

	/**
	 * <pre>
	 * 검사 TOOL step의 fix를 처리합니다(StepFix).
	 * 검사 결과가 fix.when에 들면 결과를 먼저 저장하고(고치기 Agent가 ${state.…}로 읽도록) 고치기 Agent를 부릅니다.
	 * 고치기가 성공하면 recheck가 있으면 그 step으로 가고, 없으면 그 자리에서 다시 검사합니다. 다시 검사한 결과도 when에 들면 되풀이합니다.
	 * fix.max(scope 안에서)를 다 썼거나 고치기가 실패하면 고치지 않고, 마지막 검사 결과로 원래 흐름(next/routes/onFailure)을 따릅니다.
	 * 고치기는 "step id.fix"라는 AGENT step처럼 실행되어 실행 이력과 step 기록에 남습니다.
	 * </pre>
	 *
	 * @param execution 지금 진행 중인 실행입니다.
	 * @param step      fix가 있는 TOOL step입니다.
	 * @param first     첫 검사 결과입니다.
	 * @return [마지막 검사 결과(StepOutcome), 고친 뒤 갈 step id(없으면 null)]
	 */
	private Object[] fixIfNeeded(WorkFlowExecution execution, ToolStepDefinition step, StepOutcome first) {
		StepFix fix = step.fix();
		AgentStepDefinition fixStep = step.fixStep();
		StepOutcome outcome = first;
		while (this.needsFix(fix, outcome)) {
			String over = this.countUp(execution, step.id(), fixStep.id(), fix.maxValue(), fix.scope());
			if (over != null) {
				this.info("step[" + step.id() + "]의 fix 횟수(max " + fix.maxValue() + "번)를 다 써서 고치지 않고 이어 갑니다.");
				break;
			}
			WorkFlowContext.saveOutput(execution.context(), step.output(), outcome.input(), outcome.output(), outcome.error(), outcome.items());
			StepOutcome fixed = this.runOne(fixStep, execution, NO_INPUT);
			WorkFlowContext.saveOutput(execution.context(), fixStep.output(), fixed.input(), fixed.output(), fixed.error(), fixed.items(), fixed.notice());
			if (!fixed.success()) {
				break;
			}
			if (!StringUtil.isEmpty(fix.recheck())) {
				return new Object[] { outcome, fix.recheck().strip() };
			}
			outcome = this.runOne(step, execution, NO_INPUT);
		}
		return new Object[] { outcome, null };
	}

	/**
	 * <pre>
	 * 검사 결과가 fix.when에 드는지 봅니다. failure는 Tool이 실패했을 때이고, 그 밖의 값은 Tool이 돌려준 값
	 * (맵이면 route 값, 글자·숫자·true/false면 그 값)과 같을 때입니다.
	 * </pre>
	 *
	 * @param fix     검사 step의 fix
	 * @param outcome 검사 결과
	 */
	@SuppressWarnings("unchecked")
	private boolean needsFix(StepFix fix, StepOutcome outcome) {
		List<String> when = fix.whenValues();
		if (!outcome.success()) {
			return when.contains(StepFix.WHEN_FAILURE);
		}
		Object value = outcome.output() instanceof Map ? ((Map<String, Object>) outcome.output()).get("route") : outcome.output();
		if (!(value instanceof String || value instanceof Number || value instanceof Boolean)) {
			return false;
		}
		String text = value.toString().strip();
		return !StepFix.WHEN_FAILURE.equals(text) && when.contains(text);
	}

	/**
	 * <pre>
	 * AGENT step의 maxToolCalls를 계산합니다. 숫자면 그대로, 표현식(${item.budget})이면 계산한 값을 숫자로 바꿉니다.
	 * 적지 않았거나 숫자가 아니거나 1보다 작으면 null이라 Agent 정의의 한도를 씁니다(값이 이상해도 step을 멈추지 않습니다).
	 * </pre>
	 *
	 * @param step      실행할 step
	 * @param context   실행 컨텍스트
	 * @param variables forEach 변수(아니면 null)
	 */
	private Integer toolLimitOf(StepDefinition step, Map<String, Object> context, Map<String, Object> variables) {
		if (!(step instanceof AgentStepDefinition agent) || agent.maxToolCalls() == null) {
			return null;
		}
		Object value;
		try {
			value = ContextResolver.resolve(agent.maxToolCalls(), context, variables);
		} catch (ExpressionException e) {
			this.warn("step[" + step.id() + "]의 maxToolCalls를 계산하지 못해 Agent 정의의 한도를 씁니다 - " + e.getMessage());
			return null;
		}
		Integer limit = null;
		if (value instanceof Number number) {
			limit = Integer.valueOf(number.intValue());
		} else if (value != null) {
			try {
				limit = Integer.valueOf(Integer.parseInt(value.toString().strip()));
			} catch (NumberFormatException e) {
				limit = null;
			}
		}
		if (limit == null || limit.intValue() < 1) {
			this.warn("step[" + step.id() + "]의 maxToolCalls 값(" + value + ")이 1 이상의 숫자가 아니라 Agent 정의의 한도를 씁니다.");
			return null;
		}
		return limit;
	}

	/**
	 * <pre>
	 * 횟수 한도(limit)가 있는 step이면 이번 실행을 셉니다. 세는 규칙은 DataLogic.countUp과 같습니다
	 * (같은 scope 안에서 max번까지, scope 값이 바뀌면 처음부터). 센 값은 컨텍스트의 limits에 둡니다.
	 * scope 표현식을 계산하지 못하면 비운 것으로 봅니다(실행 전체에서 셈). 한도 때문에 흐름이 멈추지 않게 하려는 것입니다.
	 * </pre>
	 *
	 * @param execution 지금 진행 중인 실행입니다.
	 * @param step      실행하려는 step입니다.
	 * @return 한도를 넘었으면 그 안내 글, 한도가 없거나 안이면 null
	 */
	private String countLimit(WorkFlowExecution execution, StepDefinition step) {
		StepLimit limit = StepDefinition.limitOf(step);
		if (limit == null) {
			return null;
		}
		String over = this.countUp(execution, step.id(), step.id(), limit.max().intValue(), limit.scope());
		return over == null ? null : "횟수 한도(limit.max " + limit.max() + "번)를 다 써서 실행하지 않고 " + limit.over() + "(으)로 갑니다.";
	}

	/**
	 * <pre>
	 * 횟수를 하나 올립니다(limit, fix가 함께 씁니다). 세는 규칙은 DataLogic.countUp과 같고, 센 값은 컨텍스트의 limits에 key로 둡니다.
	 * scope 표현식을 계산하지 못하면 비운 것으로 봅니다(실행 전체에서 셈).
	 * </pre>
	 *
	 * @param execution 지금 진행 중인 실행
	 * @param stepId    로그에 쓸 step id
	 * @param key       센 값을 둘 이름(limit은 step id, fix는 "step id.fix")
	 * @param max       최대 횟수
	 * @param scopeExpr scope 표현식(없으면 null)
	 * @return 한도를 넘었으면 "over", 안이면 null
	 */
	private String countUp(WorkFlowExecution execution, String stepId, String key, int max, String scopeExpr) {
		String scope = null;
		if (scopeExpr != null) {
			try {
				scope = JsonSchemaUtil.toText(ContextResolver.resolve(scopeExpr, execution.context(), null));
			} catch (ExpressionException e) {
				this.warn("step[" + stepId + "]의 scope를 계산하지 못해 실행 전체에서 셉니다 - " + e.getMessage());
			}
		}
		Map<String, Object> count = DataLogic.countUp(WorkFlowContext.limitCount(execution.context(), key), Integer.valueOf(max), scope);
		WorkFlowContext.setLimitCount(execution.context(), key, count);
		return DataLogic.COUNT_OVER.equals(count.get("route")) ? DataLogic.COUNT_OVER : null;
	}

	/** 횟수 한도로 건너뛴 step을 실행 이력에 한 줄 남깁니다(성공, 0ms, 사유는 결과 요약). 진행 기록에서 왜 건너뛰었는지 보이게 하려는 것입니다. */
	private void appendLimitHistory(WorkFlowExecution execution, StepDefinition step, String message) {
		Map<String, Object> from = WorkFlowContext.arrivedFrom(execution.context());
		this.executionStore.appendHistory(execution.executionId(), new StepHistoryEntry(
			step.id(), step.type(), StepDefinition.refOf(step), true, 0L, message, null, Instant.now()
			, from == null ? null : textOf(from.get("step"))
			, from == null ? null : textOf(from.get("via"))));
	}

	/**
	 * <pre>
	 * 방금 끝난 step에서 다음 step으로 어떤 길로 가는지 돌려줍니다.
	 * - 실패: "onFailure"
	 * - routes로 갈림: 고른 route 이름(APPROVAL 결정, ROUTER 경로, Tool이 돌려준 값)
	 * - next(또는 목록상 다음): null
	 * </pre>
	 *
	 * @param step    방금 끝난 step의 정의입니다.
	 * @param outcome 그 step의 결과입니다.
	 */
	private String viaOf(StepDefinition step, StepOutcome outcome) {
		if (!outcome.success()) {
			return "onFailure";
		}
		return StepDefinition.routesOf(step) == null ? null : outcome.route();
	}

	/** 값을 글자로 바꿉니다. null은 null입니다. */
	private static String textOf(Object value) {
		return value == null ? null : value.toString();
	}

	/**
	 * <pre>
	 * step 하나가 끝난 뒤 다음에 갈 곳을 정합니다. step id를 돌려주거나, Workflow를 끝낼 때는 "END"/"FAIL"/"STOP" 예약어를 돌려줍니다.
	 * - 성공한 ROUTER와 APPROVAL, routes를 적은 TOOL: 고른 route(ROUTER는 LLM이, APPROVAL은 사람이 고르고, TOOL은 Tool이 돌려준 값)를 routes에서 찾습니다.
	 *   routes에 없는 이름이면 예외를 던집니다.
	 * - 그 밖의 성공: next에 적은 곳. 비어 있으면 목록상 다음 step, 마지막 step이면 END입니다.
	 * - 실패: onFailure에 적은 곳. 비어 있으면 FAIL입니다.
	 * </pre>
	 *
	 * @param workflow 실행 중인 Workflow의 정의입니다.
	 * @param step     방금 끝난 step의 정의입니다.
	 * @param outcome  그 step의 결과입니다.
	 */
	private String nextStepId(WorkFlowDefinition workflow, StepDefinition step, StepOutcome outcome) {
		if (!outcome.success()) {
			return step.onFailure() == null ? Constants.WorkFlow.FAIL_SENTINEL : step.onFailure();
		}
		Map<String, String> routes = StepDefinition.routesOf(step);
		if (routes != null) {
			String target = routes.get(outcome.route());
			if (target == null) {
				throw new IllegalStateException("route['" + outcome.route() + "']가 routes에 정의되어 있지 않습니다(정의된 route=" + routes.keySet() + ").");
			}
			return target;
		}
		String next = StepDefinition.nextOf(step);
		if (next != null) {
			return next;
		}
		String sequentialNextId = this.nextSequentialId(workflow.steps(), step.id());
		return sequentialNextId == null ? Constants.WorkFlow.END_SENTINEL : sequentialNextId;
	}

	/**
	 * Workflow를 FAIL로 끝낼 때 남길 메시지를 만듭니다. 고른 route(ROUTER, APPROVAL)가 FAIL이거나
	 * 성공했는데 next가 FAIL이면 그 step의 결과를 글자로 바꾼 값을,
	 * 실패했는데 onFailure가 없으면 그 사실을 덧붙인 실패 사유를, 그 밖에는 실패 사유를 씁니다.
	 *
	 * @param step    방금 끝난 step의 정의입니다.
	 * @param outcome 그 step의 결과입니다.
	 */
	private String failMessage(StepDefinition step, StepOutcome outcome) {
		if (outcome.success() && outcome.route() != null) {
			return "step[" + step.id() + "]에서 고른 route '" + outcome.route() + "'가 FAIL이라 Workflow를 끝냈습니다: " + JsonSchemaUtil.toText(outcome.output());
		}
		if (outcome.success()) {
			return "step[" + step.id() + "]가 next: FAIL로 Workflow를 끝냈습니다: " + JsonSchemaUtil.toText(outcome.output());
		}
		if (step.onFailure() == null) {
			return "step[" + step.id() + "]가 실패했고 onFailure가 지정되지 않았습니다: " + outcome.error();
		}
		return outcome.error();
	}

	/** STOP에 닿아 종료할 때 남기는 설명입니다. */
	private String stopMessage(StepDefinition step, StepOutcome outcome) {
		if (outcome.success() && outcome.route() != null) {
			return "step[" + step.id() + "]에서 고른 route '" + outcome.route() + "'에 따라 Workflow를 종료했습니다: " + JsonSchemaUtil.toText(outcome.output());
		}
		if (outcome.success()) {
			return "step[" + step.id() + "]가 next: STOP으로 Workflow를 종료했습니다: " + JsonSchemaUtil.toText(outcome.output());
		}
		return "step[" + step.id() + "]가 실패해 onFailure: STOP으로 Workflow를 종료했습니다: " + outcome.error();
	}

	/**
	 * 목록에서 지금 step 바로 다음 step의 id를 돌려줍니다. 마지막 step이면 null입니다.
	 *
	 * @param steps     Workflow의 step 목록입니다.
	 * @param currentId 지금 step의 id입니다.
	 */
	private String nextSequentialId(List<StepDefinition> steps, String currentId) {
		for (int i = 0; i < steps.size(); i++) {
			if (steps.get(i).id().equals(currentId) && i + 1 < steps.size()) {
				return steps.get(i + 1).id();
			}
		}
		return null;
	}

	/**
	 * step id가 목록의 몇 번째인지 돌려줍니다. 없으면 -1입니다.
	 *
	 * @param steps Workflow의 step 목록입니다.
	 * @param id    찾을 step의 id입니다.
	 */
	private int indexOf(List<StepDefinition> steps, String id) {
		for (int i = 0; i < steps.size(); i++) {
			if (steps.get(i).id().equals(id)) {
				return i;
			}
		}
		return -1;
	}

}
