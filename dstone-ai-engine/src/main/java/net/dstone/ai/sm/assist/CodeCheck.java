package net.dstone.ai.sm.assist;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import net.dstone.ai.common.definition.workflow.step.AgentStepDefinition;
import net.dstone.ai.common.definition.workflow.step.StepDefinition;
import net.dstone.ai.common.definition.workflow.step.ToolStepDefinition;
import net.dstone.ai.common.expression.ContextResolver;
import net.dstone.ai.runtime.agent.AgentExecutor;
import net.dstone.ai.runtime.definitionset.DefinitionSets;
import net.dstone.ai.runtime.step.StepOutcome;
import net.dstone.ai.runtime.step.ToolStepExecutor;
import net.dstone.ai.runtime.workflow.execution.WorkFlowContext;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.sm.request.SmContent;
import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * 개발 결과의 [점검 요청]에서, 바뀐 코드를 코드 검토 Agent에게 따라가 보게 합니다.
 *
 * 고친 뒤에는 Workflow가 AI 검토를 다시 하지 않습니다(기다리는 시간이 고치는 시간보다 깁니다).
 * 대신 개발자가 자기 PC에서 확인하는 동안 여기서 점검해, 고치다가 깨뜨린 동작을 찾습니다.
 * 도우미는 바뀐 줄을 따로 받지 않고 찾은 것을 좋게 넘긴 적이 있어 맡기지 않습니다.
 *
 * 무엇을 모아 어느 Agent에게 줄지는 그 실행의 정의에 있는 검토 step들을 그대로 씁니다(설정 code-check-steps-{단계}).
 * 마지막이 Agent step이고 앞의 것은 입력을 모으는 TOOL step입니다. 결과는 복사한 값에만 담아, 실행의 state는 바뀌지 않습니다.
 * </pre>
 */
@Component
public class CodeCheck extends BaseObject {

	/** 검토 Agent가 한 줄에 적는 모양: 판정 / 항목 / 근거 / 이유 */
	private static final String SEPARATOR = " / ";
	private static final String WRONG = "맞지 않음";
	private static final String UNKNOWN = "알 수 없음";
	/** 검토할 항목이 든 입력 칸. 비어 있으면 볼 것이 없는 것입니다 */
	private static final String ITEMS = "items";

	@Autowired
	private DefinitionSets definitionSets;
	@Autowired
	private ToolStepExecutor toolStepExecutor;
	@Autowired
	private AgentExecutor agentExecutor;

	/** 점검이 찾은 것 */
	static class Found {
		/** 깨진 것으로 보이는 곳과, 말하지 않았는데 달라진 동작. {title, fix, why} */
		final List<Map<String, String>> items = new ArrayList<Map<String, String>>();
		/** 코드만으로는 알 수 없어 화면에서 봐야 하는 것 */
		final List<String> unknown = new ArrayList<String>();
		/** 따라가 본 항목의 수 */
		int looked;
	}

	/** 이 실행에서 코드 점검을 할 수 있는지. 정의에 그 step이 없거나 검토할 항목이 없으면 false이고, 그때는 도우미가 점검합니다. */
	boolean ready(WorkFlowExecution execution, List<String> stepIds) {
		List<StepDefinition> steps = this.stepsOf(execution, stepIds);
		if (steps.isEmpty()) {
			return false;
		}
		Object items = mapOf(ContextResolver.resolve(((AgentStepDefinition) steps.get(steps.size() - 1)).input(), execution.context(), null)).get(ITEMS);
		return items instanceof List<?> list && !list.isEmpty();
	}

	/**
	 * <pre>
	 * 앞의 TOOL step으로 입력을 모으고 마지막 Agent step을 부릅니다.
	 * 바뀐 줄을 모으지 못하면 예외를 올립니다. 빈 입력으로 부르면 "문제없다"는 답이 나오기 때문입니다.
	 * </pre>
	 */
	Found run(WorkFlowExecution execution, List<String> stepIds) {
		List<StepDefinition> steps = this.stepsOf(execution, stepIds);
		Map<String, Object> context = new LinkedHashMap<String, Object>(execution.context());
		context.put("state", new LinkedHashMap<String, Object>(WorkFlowContext.state(execution.context())));
		for (StepDefinition step : steps.subList(0, steps.size() - 1)) {
			ToolStepDefinition tool = (ToolStepDefinition) step;
			Map<String, Object> input = mapOf(ContextResolver.resolve(tool.input(), context, null));
			StepOutcome outcome = this.toolStepExecutor.run(execution, tool, input);
			if (!outcome.success()) {
				throw new IllegalStateException("점검할 코드를 모으지 못했습니다: " + outcome.error());
			}
			WorkFlowContext.saveOutput(context, tool.output(), input, outcome.output(), null, null);
		}
		AgentStepDefinition review = (AgentStepDefinition) steps.get(steps.size() - 1);
		Object input = ContextResolver.resolve(review.input(), context, null);
		return foundOf(this.agentExecutor.callWithMedia(this.definitionSets.of(execution).resolveAgent(review.agent(), execution.caller()),
			execution.caller(), input, null), mapOf(input).get(ITEMS));
	}

	/** 설정에 적힌 step을 적힌 차례로 찾습니다. 하나라도 없거나 모양이 다르면 빈 목록입니다. */
	private List<StepDefinition> stepsOf(WorkFlowExecution execution, List<String> stepIds) {
		List<StepDefinition> steps = new ArrayList<StepDefinition>();
		if (execution == null || stepIds.isEmpty()) {
			return steps;
		}
		List<StepDefinition> all = this.definitionSets.of(execution).resolveWorkflow(execution.workflowId(), execution.caller()).steps();
		for (String id : stepIds) {
			boolean last = steps.size() == stepIds.size() - 1;
			for (StepDefinition step : all) {
				if (step.id().equals(id) && (last ? step instanceof AgentStepDefinition : step instanceof ToolStepDefinition)) {
					steps.add(step);
				}
			}
		}
		return steps.size() == stepIds.size() ? steps : new ArrayList<StepDefinition>();
	}

	/** 검토 Agent의 답에서 개발자에게 보일 것만 고릅니다. 항목을 ID로만 적었으면 items에서 그 목적(purpose)을 찾아 바꿔 보입니다. */
	static Found foundOf(Object answer, Object items) {
		Map<String, Object> map = mapOf(answer);
		if (!(map.get("report") instanceof List<?> report) || report.isEmpty()) {
			throw new IllegalStateException("코드 검토가 본 것을 답에 적지 않았습니다.");
		}
		Found found = new Found();
		for (Object one : report) {
			String line = SmContent.text(one).trim();
			String[] parts = line.split(SEPARATOR, 4);
			String verdict = parts[0].trim();
			String name = parts.length < 2 ? line : nameOf(parts[1].trim(), items);
			String reason = parts.length > 3 ? parts[3].trim() : "";
			String title = name + (reason.isEmpty() ? "" : " → " + reason);
			found.looked++;
			if (verdict.startsWith(WRONG)) {
				add(found, title, title + (parts.length > 2 ? " (" + parts[2].trim() + ")" : ""), parts.length > 2 ? parts[2].trim() : "");
			} else if (verdict.startsWith(UNKNOWN)) {
				found.unknown.add(title);
			}
		}
		if (map.get("shifts") instanceof List<?> shifts) {
			for (Object one : shifts) {
				Map<String, Object> shift = mapOf(one);
				String ask = SmContent.text(shift.get("ask")).trim();
				if (ask.isEmpty() || !SmContent.text(shift.get("said")).trim().isEmpty()) {
					continue;
				}
				add(found, ask, "전처럼 되게 고쳐 주세요: " + SmContent.text(shift.get("today")).trim(), SmContent.text(shift.get("later")).trim());
			}
		}
		return found;
	}

	private static String nameOf(String text, Object items) {
		if (items instanceof List<?> list) {
			for (Object one : list) {
				Map<String, Object> item = mapOf(one);
				String purpose = SmContent.text(item.get("purpose")).trim();
				if (text.equals(SmContent.text(item.get("id")).trim()) && !purpose.isEmpty()) {
					return purpose;
				}
			}
		}
		return text;
	}

	private static void add(Found found, String title, String fix, String why) {
		Map<String, String> item = new LinkedHashMap<String, String>();
		item.put("title", title);
		item.put("fix", fix);
		item.put("why", why);
		found.items.add(item);
	}

	private static Map<String, Object> mapOf(Object value) {
		Map<String, Object> map = new LinkedHashMap<String, Object>();
		if (value instanceof Map<?, ?> from) {
			for (Map.Entry<?, ?> entry : from.entrySet()) {
				map.put(String.valueOf(entry.getKey()), entry.getValue());
			}
		}
		return map;
	}
}
