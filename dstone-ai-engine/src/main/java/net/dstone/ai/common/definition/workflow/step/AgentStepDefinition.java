package net.dstone.ai.common.definition.workflow.step;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

import net.dstone.ai.common.consts.StepType;

/**
 * <pre>
 * workflows/**.yml 의 type: AGENT step입니다. LLM에게 일을 한 번 시킵니다. agent에 적은 Agent를 한 번 부르고,
 * 그 답을 save에 적은 state 이름으로 저장합니다(runtime.step.AgentStepExecutor).
 *
 * 무엇을 받고 무엇을 돌려주는지는 Agent가 정합니다(agents/**.md 의 input/output). step은 "무엇을 넣고(with), 답을 어디에 둘지(save)"만 적습니다.
 * - Agent input이 string이면 with를 값 하나로 적습니다(표현식 또는 글자).
 * - Agent input이 object면 with를 맵으로 적습니다(필드마다 표현식 또는 리터럴). 엔진이 계산한 맵을 Agent input 스키마로 검사합니다.
 * - 답이 Agent output 모양이 아니면(또는 input이 Agent input 모양이 아니면) 이 step은 실패입니다.
 *
 *   - id: step01
 *     name: 요구사항 분석
 *     type: AGENT
 *     agent: sm-requirement-analyze-agent
 *     with:
 *       requirement: ${input.requirement}
 *     save: requirementAnalysis
 *     next: step02
 * </pre>
 *
 * @param id           (필수)이 step의 이름입니다.
 * @param name         (옵셔널)사람이 읽는 step 이름입니다(예: 요구사항 분석). 디자이너 화면에 id와 함께 보이고, 실행에는 쓰이지 않습니다.
 * @param agent        (필수)부를 Agent의 id입니다.
 * @param input        (필수)Agent에게 넣을 값입니다. YAML 키는 with입니다(Agent input 모양. 표현식/리터럴, 또는 그것들의 맵).
 * @param save         (옵셔널)이 step이 돌려준 값을 저장할 state 이름입니다(예: analysis → ${state.analysis}).
 * @param saveError    (옵셔널)실패 사유를 저장할 state 이름입니다(성공이면 null이 저장됩니다).
 * @param saveInput    (옵셔널)이 step이 실제로 받은 입력을 저장할 state 이름입니다.
 * @param saveEach     (옵셔널)forEach step만: 반복마다 {item, input, result, error, success} 한 건씩 담은 목록을 저장할 state 이름입니다.
 * @param next         (옵셔널)성공했을 때 갈 step의 id(또는 "END")입니다. 비워두면 목록의 다음 step입니다.
 * @param onFailure    (옵셔널)실패했을 때 갈 step의 id(또는 "FAIL")입니다. 비워두면 Workflow가 실패로 끝납니다.
 * @param forEach      (옵셔널)이 step을 항목마다 동시에 실행할 리스트의 표현식입니다(예: ${state.files}).
 * @param itemVariable (옵셔널)forEach 반복 중 항목을 담을 변수 이름입니다. 비워두면 "item"이고 표현식에서 ${item}으로 씁니다.
 * @param dependsOn    (옵셔널)sequential: true인 forEach에서, 기댄 앞 항목이 어긋났으면 건너뜁니다(ForEachDependsOn).
 * @param idField      (옵셔널)forEach 항목이 맵이고 id가 없을 때 항목 id로 쓸 칸 이름. 적지 않으면 id입니다.
 * @param sequential   (옵셔널)true면 forEach를 동시에 돌리지 않고 목록 순서대로 하나씩 돌립니다. 앞 반복이 실패하면 거기서 멈추고 나머지는 실행하지 않습니다. 이번 반복 앞에서 끝난 반복들의 결과는 ${previous}로 읽습니다.
 * @param previousFields (옵셔널)sequential인 step이 ${previous}에서 남길 칸 목록(rows.id처럼 점으로 안쪽을 가리킴). 적지 않으면 앞 결과를 통째로 넘깁니다.
 * @param memory       (옵셔널)true면 이 step이 자기 대화방에서 이전에 나눈 대화를 기억합니다(재작성 루프 등).
 * @param limit        (옵셔널)이 step을 몇 번까지 실행할지(StepLimit). 넘으면 실행하지 않고 limit.over로 갑니다.
 * @param read         (옵셔널)이 step 직전에 새로 읽을 문서 묶음의 이름입니다(Workflow files:의 이름. 읽은 값은 같은 이름의 state에 둡니다).
 * @param clear        (옵셔널)이 step 직전에 비울 state 이름들입니다(지난 회차의 결과를 지울 때).
 * @param maxToolCalls (옵셔널)이 step에서 Agent가 Tool을 부를 수 있는 횟수입니다. 숫자나 표현식(${item.budget})이고, 비우면 Agent의 execution.maxToolCalls입니다.
 * @param saveNotice   (옵셔널)Agent가 Tool 호출 한도를 다 쓰고 마무리했을 때의 알림을 저장할 state 이름입니다(아니면 null).
 */
public record AgentStepDefinition(
	String id
	, String name
	, String agent
	, @JsonProperty("with") Object input
	, String save
	, String saveError
	, String saveInput
	, String saveEach
	, String next
	, String onFailure
	, String forEach
	, String itemVariable
	, Boolean sequential
	, ForEachDependsOn dependsOn
	, Boolean memory
	, StepLimit limit
	, String read
	, List<String> clear
	, Object maxToolCalls
	, String saveNotice
	, String idField
	, List<String> previousFields
	) implements StepDefinition {

	@Override
	public StepType type() {
		return StepType.AGENT;
	}

}
