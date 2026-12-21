package net.dstone.ai.runtime.tool;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.ai.chat.model.ToolContext;

import net.dstone.ai.common.consts.Constants;

/**
 * <pre>
 * "어느 Workflow 실행의 어느 step이 부른 것인지"를 담는 값입니다.
 *
 * step 실행기가 Agent나 Tool을 부를 때 함께 넘기면, 이 값이 ToolContext에 실려 Tool 호출까지 따라갑니다.
 * Sub Agent의 Tool 호출도 부모와 같은 값을 씁니다. 그래서 파일 Tool이 어떤 파일을 읽고 썼는지
 * step별로 기록할 수 있습니다(runtime.workflow.file.WorkFlowFileRecorder).
 *
 * 채팅 API처럼 Workflow 밖에서 부를 때는 null을 넘깁니다. 그때는 기록하지 않습니다.
 * </pre>
 *
 * @param executionId Workflow 실행 id(재현 실행이면 "replay-"로 시작)
 * @param stepId      step id
 * @param iteration   forEach 반복 순번(forEach가 아니면 null)
 * @param itemId      forEach 항목이 맵이고 id 필드가 있을 때 그 값(없으면 null). 어느 항목을 맡은 호출인지 기록에 남기려는 값이라
 *                    같은 step인지 가리는 equals·hashCode에는 넣지 않습니다
 */
public record StepRef(String executionId, String stepId, Integer iteration, String itemId) {

	/** 재현 실행(runtime.replay)의 실행 id 앞에 붙는 말입니다. 이 호출은 격리 사본에서만 파일을 씁니다. */
	public static final String REPLAY_PREFIX = "replay-";

	/** forEach 반복을 도는 스레드가 지금 몇 번째인지 */
	private static final ThreadLocal<Integer> ITERATION = new ThreadLocal<Integer>();

	/** forEach 반복을 도는 스레드가 맡은 항목의 id(항목에 id가 없으면 비어 있음) */
	private static final ThreadLocal<String> ITEM_ID = new ThreadLocal<String>();

	public StepRef(String executionId, String stepId, Integer iteration) {
		this(executionId, stepId, iteration, null);
	}

	public StepRef(String executionId, String stepId) {
		this(executionId, stepId, null, null);
	}

	/** 같은 실행·step·반복이면 같은 StepRef입니다(itemId는 덧붙인 정보라 견주지 않음). */
	@Override
	public boolean equals(Object other) {
		return other instanceof StepRef that && java.util.Objects.equals(this.executionId, that.executionId)
			&& java.util.Objects.equals(this.stepId, that.stepId) && java.util.Objects.equals(this.iteration, that.iteration);
	}

	@Override
	public int hashCode() {
		return java.util.Objects.hash(this.executionId, this.stepId, this.iteration);
	}

	/** 지금 스레드의 forEach 순번을 담은 StepRef입니다. step 실행기가 씁니다. */
	public static StepRef of(String executionId, String stepId) {
		return new StepRef(executionId, stepId, ITERATION.get(), ITEM_ID.get());
	}

	/** 이 스레드가 forEach의 몇 번째 반복을 도는지 둡니다. null이면 지웁니다. */
	public static void iterationOfThread(Integer iteration) {
		iterationOfThread(iteration, null);
	}

	/** 순번과 함께 이번 항목의 id도 둡니다(항목에 id가 없으면 null). 순번이 null이면 둘 다 지웁니다. */
	public static void iterationOfThread(Integer iteration, String itemId) {
		if (iteration == null) {
			ITERATION.remove();
			ITEM_ID.remove();
			return;
		}
		ITERATION.set(iteration);
		if (itemId == null || itemId.isBlank()) {
			ITEM_ID.remove();
		} else {
			ITEM_ID.set(itemId);
		}
	}

	/** 실행 기록에 남는 step id입니다(forEach 반복이면 "id[0]"). */
	public String recordId() {
		return this.iteration == null ? this.stepId : this.stepId + "[" + this.iteration + "]";
	}

	/** 재현 실행의 호출인지 봅니다. */
	public boolean replay() {
		return this.executionId.startsWith(REPLAY_PREFIX);
	}

	/**
	 * <pre>
	 * Tool에 넘길 ToolContext 값을 만듭니다.
	 * caller 키는 값이 없어도 늘 넣습니다. Spring AI는 ToolContext를 받는 @Tool 메서드에 빈 맵을 넘기면 오류를 내기 때문입니다.
	 * </pre>
	 *
	 * @param caller  이 호출을 보낸 앱/서비스의 식별자. 없으면 빈 글자로 넣습니다
	 * @param stepRef 부른 step. Workflow 밖이면 null
	 */
	public static Map<String, Object> toolContextOf(String caller, StepRef stepRef) {
		Map<String, Object> context = new LinkedHashMap<String, Object>();
		context.put(Constants.Security.Caller.ADVISOR_CONTEXT_KEY, caller == null ? "" : caller);
		if (stepRef != null) {
			context.put(Constants.Tool.CONTEXT_EXECUTION_ID, stepRef.executionId());
			context.put(Constants.Tool.CONTEXT_STEP_ID, stepRef.stepId());
			if (stepRef.iteration() != null) {
				context.put(Constants.Tool.CONTEXT_ITERATION, stepRef.iteration());
			}
			if (stepRef.itemId() != null) {
				context.put(Constants.Tool.CONTEXT_ITEM_ID, stepRef.itemId());
			}
		}
		return context;
	}

	/**
	 * ToolContext에 실린 값을 다시 꺼냅니다. Workflow 밖에서 부른 호출이면 null입니다.
	 *
	 * @param toolContext Tool이 받은 ToolContext
	 */
	public static StepRef from(ToolContext toolContext) {
		if (toolContext == null || toolContext.getContext() == null) {
			return null;
		}
		Object executionId = toolContext.getContext().get(Constants.Tool.CONTEXT_EXECUTION_ID);
		Object stepId = toolContext.getContext().get(Constants.Tool.CONTEXT_STEP_ID);
		if (executionId == null || stepId == null) {
			return null;
		}
		Object iteration = toolContext.getContext().get(Constants.Tool.CONTEXT_ITERATION);
		Object itemId = toolContext.getContext().get(Constants.Tool.CONTEXT_ITEM_ID);
		return new StepRef(executionId.toString(), stepId.toString(), iteration instanceof Integer number ? number : null, itemId == null ? null : itemId.toString());
	}

}
