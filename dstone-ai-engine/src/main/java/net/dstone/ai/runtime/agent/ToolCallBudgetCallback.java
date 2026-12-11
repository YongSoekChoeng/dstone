package net.dstone.ai.runtime.agent;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;

import net.dstone.ai.runtime.metrics.GuardCounter;
import net.dstone.ai.common.exception.AgentContractException;
import net.dstone.ai.runtime.workflow.file.FileAccessRule;
import net.dstone.common.utils.LogUtil;

/**
 * <pre>
 * Agent 호출 한 번 안에서 Tool을 부를 수 있는 횟수를 세고, 다 쓰면 막는 포장지입니다.
 *
 * 왜 엔진이 세는가:
 * prompt에 "조회는 25번 이내로 끝내라"고 적어도 모델이 지키지 않을 때가 있습니다.
 * Tool 결과는 대화에 쌓여서 그 뒤의 LLM 호출마다 다시 보내지므로, 횟수가 늘면 시간과 비용이 함께 늡니다.
 *
 * 동작:
 *   남은 횟수가 넉넉할 때     Tool을 그대로 부릅니다.
 *   남은 횟수가 얼마 없을 때   Tool을 부르고, 결과 끝에 "앞으로 N번 남았다"는 안내를 붙입니다.
 *   횟수를 다 썼을 때         Tool을 부르지 않고 "실패: ..." 안내를 돌려줍니다.
 *   그래도 계속 부를 때        안내를 3번 돌려준 뒤에는 예외(AgentContractException)를 던져 그 Agent 호출을 실패로 끝냅니다.
 *
 * 안내를 미리 붙이는 이유: 한도에서 갑자기 막으면 모델이 결과 파일을 저장(writeFile)하지 못하고 끝납니다.
 * 몇 번 남았는지 알려 주면 조사를 멈추고 저장부터 합니다.
 *
 * 끝내 예외를 던지는 이유: 안내만 돌려주면 말을 듣지 않는 모델은 실행되지도 않는 Tool을 끝없이 부릅니다.
 * 부를 때마다 LLM 호출이 한 번씩 나가므로 시간만 씁니다. Workflow에서는 step 실패가 되어 onFailure로 갑니다.
 * Spring AI에도 자체 한도(spring.ai.tools.limits)가 있지만 Agent마다 다르게 줄 수 없어서, 그쪽은 넉넉히 두고 여기서 먼저 막습니다.
 *
 * 꼭 해야 하는 Tool(execution.requiredTools, 예: 결과 저장)을 아직 성공하지 못했으면 마지막 몇 번은 그 Tool 몫으로 남겨 둡니다(reserveFor()).
 * 그 구간에서 다른 Tool을 부르면 실행하지 않고(횟수도 쓰지 않고) "지금 저장하라"고 돌려줍니다. 안내만으로는 조사를 멈추지 않는 모델이 있어서
 * (2026-11-20 실행 9294e45d: 설계 Agent가 남은 횟수 안내를 받고도 50번을 모두 조사에 쓰고 저장하지 못했습니다) 엔진이 막습니다.
 * 꼭 해야 하는 Tool을 한 번 성공하면 남겨 둔 몫도 풀립니다.
 *
 * 이 클래스는 Spring 빈이 아닙니다. Agent를 부를 때마다 AgentExecutor가 새로 만듭니다(횟수가 호출마다 따로이기 때문입니다).
 * 같은 Agent 호출에 붙는 Tool들은 used 하나를 함께 씁니다. Sub Agent 호출은 세지 않습니다(그쪽은 자기 한도가 따로 있습니다).
 *
 * 성공한 Tool 이름도 함께 적어 둡니다(succeeded). Agent의 execution.requiredTools(꼭 성공해야 하는 Tool)를
 * 답을 받은 뒤에 AgentExecutor가 이 기록으로 확인합니다. 결과가 "실패:"로 시작하면 성공으로 치지 않습니다.
 * </pre>
 */
public class ToolCallBudgetCallback implements ToolCallback {

	/** 한도를 넘긴 호출에 "실패" 안내를 돌려주는 횟수입니다. 이만큼 알려 줘도 계속 부르면 예외를 던집니다. */
	static final int MAX_REFUSALS = 3;

	private final ToolCallback delegate;
	/** 결과 객체의 맨 앞쪽 success가 false인 모양 */
	private static final Pattern NOT_SUCCEEDED = Pattern.compile("^\\s*\\{\\s*\"success\"\\s*:\\s*false\\b");

	private final String agentId;
	private final AtomicInteger used;
	private final int maxCalls;
	private final Set<String> succeeded;
	private final List<String> requiredTools;
	private final AtomicInteger reserveRefusals;
	private final Set<String> writtenPaths;
	/** 가드가 막을 때 세는 도구(없으면 세지 않습니다) */
	private GuardCounter counter;
	private Map<String, List<String>> prerequisites = Map.of();

	/**
	 * @param delegate 실제 Tool 호출을 맡는 원래 ToolCallback입니다.
	 * @param agentId  이 Tool을 쓰는 Agent의 id입니다(로그용).
	 * @param used     지금까지 부른 횟수입니다. 같은 Agent 호출에 붙는 Tool들이 함께 씁니다.
	 * @param maxCalls 부를 수 있는 최대 횟수입니다.
	 */
	public ToolCallBudgetCallback(ToolCallback delegate, String agentId, AtomicInteger used, int maxCalls) {
		this(delegate, agentId, used, maxCalls, null);
	}

	/**
	 * @param delegate  실제 Tool 호출을 맡는 원래 ToolCallback입니다.
	 * @param agentId   이 Tool을 쓰는 Agent의 id입니다(로그용).
	 * @param used      지금까지 부른 횟수입니다. 같은 Agent 호출에 붙는 Tool들이 함께 씁니다.
	 * @param maxCalls  부를 수 있는 최대 횟수입니다.
	 * @param succeeded 성공한 Tool 이름을 적어 둘 곳입니다. 같은 Agent 호출에 붙는 Tool들이 함께 씁니다. 필요 없으면 null
	 */
	public ToolCallBudgetCallback(ToolCallback delegate, String agentId, AtomicInteger used, int maxCalls, Set<String> succeeded) {
		this(delegate, agentId, used, maxCalls, succeeded, null, null, null);
	}

	/**
	 * @param delegate        실제 Tool 호출을 맡는 원래 ToolCallback입니다.
	 * @param agentId         이 Tool을 쓰는 Agent의 id입니다(로그용).
	 * @param used            지금까지 부른 횟수입니다. 같은 Agent 호출에 붙는 Tool들이 함께 씁니다.
	 * @param maxCalls        부를 수 있는 최대 횟수입니다.
	 * @param succeeded       성공한 Tool 이름을 적어 둘 곳입니다. requiredTools를 주면 꼭 있어야 합니다.
	 * @param requiredTools   꼭 해야 하는 Tool(execution.requiredTools. "writeFile|editFileTexts"처럼 |로 나눈 항목은 하나만 성공하면 됨). 없으면 null
	 * @param reserveRefusals 남겨 둔 몫 때문에 거절한 횟수입니다. 같은 Agent 호출에 붙는 Tool들이 함께 씁니다. requiredTools가 없으면 null
	 * @param writtenPaths    성공한 Tool이 쓴 파일 경로를 적어 둘 곳입니다(execution.requiredWrites 확인용, FileAccessRule로 가려냄). 필요 없으면 null
	 */
	public ToolCallBudgetCallback(ToolCallback delegate, String agentId, AtomicInteger used, int maxCalls, Set<String> succeeded, List<String> requiredTools,
			AtomicInteger reserveRefusals, Set<String> writtenPaths) {
		this.delegate = delegate;
		this.agentId = agentId;
		this.used = used;
		this.maxCalls = maxCalls;
		this.succeeded = succeeded;
		this.requiredTools = requiredTools == null || succeeded == null ? List.of() : requiredTools;
		this.reserveRefusals = reserveRefusals == null ? new AtomicInteger() : reserveRefusals;
		this.writtenPaths = writtenPaths;
	}

	/**
	 * <pre>
	 * Tool을 부르는 순서를 강제합니다(execution.toolPrerequisites). 프롬프트의 "먼저 부른다"만으로는 지켜지지 않기 때문입니다.
	 * 성공 기록(succeeded)이 있어야 동작합니다.
	 * </pre>
	 *
	 * @param prerequisites 먼저 성공해야 하는 Tool → 그 전에는 실행하지 않을 Tool들
	 * @return 자기 자신
	 */
	ToolCallBudgetCallback prerequisites(Map<String, List<String>> prerequisites) {
		this.prerequisites = prerequisites == null || this.succeeded == null ? Map.of() : prerequisites;
		return this;
	}

	/**
	 * 막을 때마다 실행 지표에 센다고 알립니다(없으면 세지 않습니다).
	 *
	 * @param counter 세는 도구
	 * @return 자기 자신
	 */
	public ToolCallBudgetCallback counter(GuardCounter counter) {
		this.counter = counter;
		return this;
	}

	@Override
	public ToolDefinition getToolDefinition() {
		return this.delegate.getToolDefinition();
	}

	@Override
	public ToolMetadata getToolMetadata() {
		return this.delegate.getToolMetadata();
	}

	@Override
	public String call(String toolInput) {
		if (this.mustSaveFirst()) {
			return this.saveFirst();
		}
		int count = this.used.incrementAndGet();
		if (count > this.maxCalls) {
			return this.refused(count);
		}
		String early = this.tooEarly();
		if (early != null) {
			GuardCounter.hit(this.counter);
			return this.withNotice(early, count);
		}
		return this.withNotice(this.recorded(this.delegate.call(toolInput), toolInput), count);
	}

	@Override
	public String call(String toolInput, ToolContext toolContext) {
		if (this.mustSaveFirst()) {
			return this.saveFirst();
		}
		int count = this.used.incrementAndGet();
		if (count > this.maxCalls) {
			return this.refused(count);
		}
		String early = this.tooEarly();
		if (early != null) {
			GuardCounter.hit(this.counter);
			return this.withNotice(early, count);
		}
		return this.withNotice(this.recorded(this.delegate.call(toolInput, toolContext), toolInput), count);
	}

	/** 먼저 성공해야 하는 Tool이 남아 있으면 실행하지 않았다는 안내를, 없으면 null을 돌려줍니다. */
	private String tooEarly() {
		String name = this.delegate.getToolDefinition().name();
		for (Map.Entry<String, List<String>> entry : this.prerequisites.entrySet()) {
			if (this.succeeded.contains(entry.getKey())) {
				continue;
			}
			for (String held : entry.getValue()) {
				boolean prefix = held.endsWith("*") && name.startsWith(held.substring(0, held.length() - 1));
				if (prefix || held.equals(name)) {
					return "실패: " + name + "는 " + entry.getKey() + "가 성공한 뒤에만 부를 수 있습니다. 실행하지 않았습니다. "
						+ entry.getKey() + "가 계속 실패하면 이 Tool 없이 마무리하고, 확인하지 못한 것은 확인하지 못했다고 적으십시오.";
				}
			}
		}
		return null;
	}

	/**
	 * 횟수를 다 쓴 뒤의 호출에 돌려주는 안내입니다. Tool은 부르지 않습니다.
	 *
	 * @throws AgentContractException 안내를 MAX_REFUSALS번 돌려준 뒤에도 또 불렀을 때
	 */
	private String refused(int count) {
		GuardCounter.hit(this.counter);
		if (count > this.maxCalls + MAX_REFUSALS) {
			throw new AgentContractException("agent[" + this.agentId + "]가 Tool 호출 한도(" + this.maxCalls + "번)를 다 쓴 뒤에도 Tool을 계속 불러서 중단했습니다. "
				+ "같은 조회를 되풀이하지 않도록 prompt를 고치거나, 정말 많이 불러야 하는 일이면 Agent의 maxToolCalls를 올리십시오.");
		}
		LogUtil.sysout("dstone-ai-engine tool: agent[" + this.agentId + "]가 Tool 호출 한도(" + this.maxCalls + "번)를 넘겨 ["
			+ this.delegate.getToolDefinition().name() + "]를 실행하지 않았습니다(" + count + "번째 호출).");
		return "실패: 이번 작업에서 쓸 수 있는 Tool 호출 횟수(" + this.maxCalls + "번)를 다 썼습니다. 이 Tool은 실행되지 않았습니다. "
			+ "Tool을 더 부르지 마십시오. 지금까지 알아낸 것으로 답을 마무리하고, 확인하지 못한 것은 확인하지 못했다고 적으십시오.";
	}

	/**
	 * 남은 횟수가 꼭 해야 하는 Tool 몫만 남았는데, 그 Tool을 아직 성공하지 못했고, 이 Tool이 그 Tool이 아니면 true입니다.
	 */
	private boolean mustSaveFirst() {
		int reserve = reserveFor(this.maxCalls, this.requiredTools);
		if (reserve == 0 || this.requiredDone() || this.isRequired(this.delegate.getToolDefinition().name())) {
			return false;
		}
		return this.maxCalls - this.used.get() <= reserve;
	}

	/**
	 * 남겨 둔 몫 때문에 이 Tool을 실행하지 않았다는 안내입니다. 횟수는 쓰지 않습니다.
	 *
	 * @throws AgentContractException 안내를 MAX_REFUSALS번 돌려준 뒤에도 또 다른 Tool을 불렀을 때
	 */
	private String saveFirst() {
		GuardCounter.hit(this.counter);
		int refusals = this.reserveRefusals.incrementAndGet();
		String names = String.join(", ", this.requiredTools);
		if (refusals > MAX_REFUSALS) {
			throw new AgentContractException("agent[" + this.agentId + "]가 남은 Tool 호출을 꼭 해야 하는 Tool(" + names + ")에 쓰지 않고 다른 Tool을 계속 불러서 중단했습니다.");
		}
		LogUtil.sysout("dstone-ai-engine tool: agent[" + this.agentId + "]의 남은 Tool 호출은 [" + names + "] 몫이라 [" + this.delegate.getToolDefinition().name() + "]를 실행하지 않았습니다.");
		return "실패: 남은 Tool 호출 " + (this.maxCalls - this.used.get()) + "번은 꼭 해야 하는 Tool(" + names + ") 몫입니다. 이 Tool은 실행되지 않았습니다. "
			+ "조사를 멈추고 지금까지 알아낸 것으로 결과를 " + names + "로 저장하십시오. 확인하지 못한 것은 확인하지 못했다고 결과에 적으십시오.";
	}

	/** 꼭 해야 하는 Tool 항목을 모두 성공했는가. */
	private boolean requiredDone() {
		for (String entry : this.requiredTools) {
			boolean done = false;
			for (String name : entry.split("\\|")) {
				if (this.succeeded.contains(name.trim())) {
					done = true;
				}
			}
			if (!done) {
				return false;
			}
		}
		return true;
	}

	/** 이 이름이 꼭 해야 하는 Tool 가운데 하나인가. */
	private boolean isRequired(String toolName) {
		for (String entry : this.requiredTools) {
			for (String name : entry.split("\\|")) {
				if (name.trim().equals(toolName)) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * 꼭 해야 하는 Tool 몫으로 남겨 둘 횟수입니다. 꼭 해야 하는 Tool이 없으면 0, 있으면 항목 수의 2배와 한도의 10분의 1 가운데 큰 값(적어도 3번)입니다.
	 * 저장은 보통 writeFile 한 번과 appendFile 몇 번이라서 이 정도면 충분합니다.
	 *
	 * @param maxCalls      한도
	 * @param requiredTools 꼭 해야 하는 Tool 항목
	 */
	static int reserveFor(int maxCalls, List<String> requiredTools) {
		if (requiredTools == null || requiredTools.isEmpty()) {
			return 0;
		}
		return Math.min(maxCalls - 1, Math.max(3, Math.max(requiredTools.size() * 2, maxCalls / 10)));
	}

	/**
	 * 결과가 "실패:"로 시작하지 않으면 이 Tool을 성공한 것으로 적어 둡니다. 쓴 파일이 있으면 그 경로도 적어 둡니다(requiredWrites 확인용).
	 * 결과는 그대로 돌려줍니다.
	 */
	private String recorded(String result, String toolInput) {
		// 글자를 돌려주는 Tool의 답은 JSON 글자("실패: ...")로 감싸여 오므로 따옴표까지 보는 FileAccessRule.isFailure()로 가린다.
		boolean ok = !FileAccessRule.isFailure(result);
		String name = this.delegate.getToolDefinition().name();
		// {"success":false}는 Tool이 돌기는 했지만 성공한 것이 아니다.
		// isFailure()에 합치지 않는다. 합치면 컴파일 실패 → 수정 → 같은 인자로 재컴파일까지 '반복 실패'로 막힌다.
		if (this.succeeded != null && ok && (result == null || !NOT_SUCCEEDED.matcher(result).find())) {
			this.succeeded.add(name);
		}
		if (this.writtenPaths != null && ok) {
			for (FileAccessRule.FileAccess access : FileAccessRule.of(name, toolInput)) {
				if (FileAccessRule.WRITE.equals(access.action()) && access.path() != null) {
					this.writtenPaths.add(access.path());
				}
			}
		}
		return result;
	}

	/** 남은 횟수가 얼마 없으면 결과 끝에 안내를 붙입니다. */
	private String withNotice(String result, int count) {
		int remaining = this.maxCalls - count;
		if (remaining > noticeFrom(this.maxCalls)) {
			return result;
		}
		String notice;
		if (remaining == 0) {
			notice = "(안내: Tool 호출 횟수 " + this.maxCalls + "번을 모두 썼습니다. 이제 Tool을 부를 수 없습니다. 지금까지 알아낸 것으로 답을 마무리하십시오.)";
		} else {
			notice = "(안내: Tool을 앞으로 " + remaining + "번만 더 부를 수 있습니다(한도 " + this.maxCalls + "번). 조사를 멈추고, 저장할 결과가 있으면 지금 저장하십시오.";
			int reserve = reserveFor(this.maxCalls, this.requiredTools);
			if (reserve > 0 && !this.requiredDone()) {
				notice += " 마지막 " + reserve + "번은 꼭 해야 하는 Tool(" + String.join(", ", this.requiredTools) + ")에만 쓸 수 있습니다.";
			}
			notice += ")";
		}
		return (result == null ? "" : result) + "\n\n" + notice;
	}

	/**
	 * 남은 횟수가 이 값 이하가 되면 안내를 붙이기 시작합니다. 한도의 5분의 1이고, 적어도 2번입니다.
	 * (한도 40번이면 8번 남았을 때부터, 한도 5번이면 2번 남았을 때부터)
	 */
	static int noticeFrom(int maxCalls) {
		return Math.max(2, maxCalls / 5);
	}

}
