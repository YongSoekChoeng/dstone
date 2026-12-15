package net.dstone.ai.common.definition.workflow.step;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * <pre>
 * TOOL step의 fix입니다. 검사 Tool이 문제를 찾으면 Agent에게 고치게 하고 다시 검사합니다.
 * "검사 step → 고치기 step → 다시 검사 step"으로 세 군데에 나눠 적던 고리를 검사 step 하나에 적으려는 것입니다.
 *
 *   - id: step104
 *     type: TOOL
 *     tool: knowledgeCheckTargets          # 검사
 *     with: {...}
 *     save: impactTargetCheck
 *     next: step99
 *     fix:
 *       name: 28-변경 대상 고치기          # 실행 이력에 보일 이름
 *       when: [problem]                   # 고칠 때: Tool이 돌려준 값(route)이 problem이면. failure는 Tool이 실패했을 때
 *       agent: document-revise-agent
 *       with: {...}                       # ${state.impactTargetCheck.feedback}처럼 방금 검사한 결과를 읽을 수 있습니다
 *       max: 1                            # 고치기를 몇 번까지(scope 안에서)
 *       scope: ${decisions:}              # 이 값이 바뀌면 처음부터 셉니다(limit.scope와 같음)
 *       save: revision
 *       saveError: impactFixError
 *       recheck: step98                   # 고친 뒤 갈 step. 비우면 이 검사를 그 자리에서 다시 합니다
 *
 * 흐름
 *   검사 → 문제 없음 → 원래대로(next / routes / onFailure)
 *        → 문제 있음 → 고치기(max 안이면) → 성공 → recheck가 있으면 그 step으로, 없으면 다시 검사
 *                                            → 실패 → 고치기 전 검사 결과로 원래대로 갑니다(saveError에 사유)
 *                     → max를 다 썼으면 고치지 않고 원래대로
 * 고치기는 검사 step의 일부라 따로 step id가 없습니다. 실행 이력과 step 기록에는 "검사 step id.fix"로 남습니다.
 * </pre>
 *
 * @param name      (옵셔널)실행 이력에 보일 이름입니다.
 * @param when      (옵셔널)고칠 때입니다. failure(Tool이 실패함) 또는 Tool이 돌려준 값(맵이면 route 값)입니다. 비우면 [problem]입니다.
 * @param agent     (필수)고칠 Agent의 id입니다.
 * @param input     (필수)Agent에게 넣을 값입니다. YAML 키는 with입니다.
 * @param max       (옵셔널)scope 안에서 고치기를 몇 번까지 할지입니다. 비우면 1입니다.
 * @param scope     (옵셔널)이 값이 바뀌면 처음부터 셉니다. 비우면 실행 전체에서 셉니다.
 * @param save      (옵셔널)고치기 Agent의 답을 저장할 state 이름입니다.
 * @param saveError (옵셔널)고치기가 실패한 사유를 저장할 state 이름입니다(성공이면 null).
 * @param recheck   (옵셔널)고친 뒤 갈 step의 id입니다. 비우면 이 step을 그 자리에서 다시 실행합니다.
 */
public record StepFix(
	String name
	, List<String> when
	, String agent
	, @JsonProperty("with") Object input
	, Integer max
	, String scope
	, String save
	, String saveError
	, String recheck
	) {

	/** Tool이 실패했을 때 고친다는 뜻의 when 값입니다. */
	public static final String WHEN_FAILURE = "failure";

	/** when을 비웠을 때의 값입니다. 검사 Tool(checkData, knowledgeCheckTargets …)이 문제를 찾으면 돌려주는 route입니다. */
	public static final String WHEN_PROBLEM = "problem";

	/** 실행 이력과 step 기록에서 고치기를 가리키는 id의 끝말입니다(step104.fix). */
	public static final String ID_SUFFIX = ".fix";

	/** when을 비웠으면 [problem]입니다. */
	public List<String> whenValues() {
		return this.when == null || this.when.isEmpty() ? List.of(WHEN_PROBLEM) : this.when;
	}

	/** max를 비웠으면 1입니다. */
	public int maxValue() {
		return this.max == null ? 1 : this.max.intValue();
	}

}
