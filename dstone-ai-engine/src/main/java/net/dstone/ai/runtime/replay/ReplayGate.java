package net.dstone.ai.runtime.replay;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.aop.support.AopUtils;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;
import net.dstone.ai.runtime.agent.SkillTool;
import net.dstone.ai.runtime.agent.SubAgentTasks;
import net.dstone.ai.runtime.agent.SubAgentToolCallback;
import net.dstone.ai.runtime.tool.StepRef;

/**
 * <pre>
 * 재현 실행의 Tool 호출을 지키는 곳입니다. ToolCallGate가 재현 호출(StepRef.replay())이면 Tool을 실행하기 전에 여기에 묻습니다.
 * 막는 것이 기본입니다.
 *   - @ReplaySafe가 없는 Tool(MCP Tool 포함)은 실행하지 않습니다.
 *   - 경로 인자는 격리 사본(ReplaySandbox)으로 바꾸고, 사본 밖에 쓰는 호출은 실행하지 않습니다.
 *   - 재현이 끝났거나 중단된 뒤에 온 호출(백그라운드 Sub Agent 등)은 실행하지 않습니다.
 * Skill Tool, TaskOutput, Sub Agent 호출은 그 자체로는 아무것도 쓰지 않으므로 그대로 둡니다.
 * Sub Agent가 부르는 Tool은 같은 재현의 호출이라 하나하나 여기를 다시 거칩니다.
 * </pre>
 */
@Component
public class ReplayGate {

	private static final ObjectMapper JSON = new ObjectMapper();

	@Autowired
	private ApplicationContext applicationContext;

	/** 지금 도는 재현. 키 = 재현 실행 id */
	private final Map<String, ReplaySandbox> sandboxes = new ConcurrentHashMap<String, ReplaySandbox>();

	/** Tool 이름 → 선언. 처음 물을 때 모읍니다. */
	private volatile Map<String, ReplaySafe> policies;

	/**
	 * 확인 결과입니다.
	 *
	 * @param problem   실행하면 안 되는 이유(실행해도 되면 null)
	 * @param toolInput Tool에 넘길 인자(경로를 사본으로 바꾼 것)
	 * @param sandbox   결과의 경로를 되돌릴 사본
	 */
	public record Decision(String problem, String toolInput, ReplaySandbox sandbox) {
		static Decision refuse(String problem) {
			return new Decision(problem, null, null);
		}
	}

	public void open(String replayId, ReplaySandbox sandbox) {
		this.sandboxes.put(replayId, sandbox);
	}

	/** 이 재현의 Tool 호출을 이제부터 모두 거절합니다. */
	public void close(String replayId) {
		this.sandboxes.remove(replayId);
	}

	/** 재현 때 불러도 되는 Tool인지 봅니다. */
	public boolean allowed(String toolName) {
		return SkillTool.NAME.equals(toolName) || SubAgentTasks.OUTPUT_TOOL_NAME.equals(toolName) || this.policies().containsKey(toolName);
	}

	/** 그 Tool이 @ReplaySafe(write = ...)로 선언한 쓰기 경로 인자 이름입니다. 선언이 없으면 빈 배열입니다. */
	public String[] writeArgsOf(String toolName) {
		ReplaySafe policy = this.policies().get(toolName);
		return policy == null ? new String[0] : policy.write();
	}

	/**
	 * @param stepRef   재현 호출의 StepRef
	 * @param toolName  Tool 이름
	 * @param toolInput Tool 인자(JSON 글자)
	 * @param delegate  실제로 부를 ToolCallback. Sub Agent인지 이름이 아니라 종류로 가립니다(같은 이름의 MCP Tool이 통과하지 않게)
	 */
	@SuppressWarnings("unchecked")
	public Decision check(StepRef stepRef, String toolName, String toolInput, ToolCallback delegate) {
		ReplaySandbox sandbox = this.sandboxes.get(stepRef.executionId());
		if (sandbox == null) {
			return Decision.refuse("재현이 이미 끝났거나 중단되어 Tool을 실행하지 않습니다.");
		}
		if (delegate instanceof SubAgentToolCallback) {
			return new Decision(null, toolInput, sandbox);
		}
		if (!this.allowed(toolName)) {
			return Decision.refuse("재현 테스트에서는 " + toolName + " Tool을 실행하지 않습니다(바깥을 바꿀 수 있어 막음). 이 Tool 없이 가능한 데까지 하십시오.");
		}
		ReplaySafe policy = this.policies().get(toolName);
		if (policy == null || (policy.read().length == 0 && policy.write().length == 0)) {
			return new Decision(null, toolInput, sandbox);
		}
		Map<String, Object> args;
		try {
			args = toolInput == null || toolInput.isBlank() ? new LinkedHashMap<String, Object>() : JSON.readValue(toolInput, LinkedHashMap.class);
		} catch (JsonProcessingException e) {
			return Decision.refuse("Tool 인자를 읽지 못해 재현 테스트에서 실행하지 않습니다.");
		}
		for (String name : policy.write()) {
			Object value = args.get(name);
			if (value == null || (value instanceof String text && text.isBlank())) {
				continue;
			}
			String mapped = value instanceof String text ? sandbox.mapWrite(text) : null;
			if (mapped == null) {
				return Decision.refuse("재현 테스트는 격리 사본에만 씁니다. 사본이 없는 경로라 실행하지 않았습니다: " + value);
			}
			args.put(name, mapped);
		}
		for (String name : policy.read()) {
			if (args.get(name) != null) {
				args.put(name, sandbox.mapRead(args.get(name)));
			}
		}
		try {
			return new Decision(null, JSON.writeValueAsString(args), sandbox);
		} catch (JsonProcessingException e) {
			return Decision.refuse("Tool 인자를 만들지 못해 재현 테스트에서 실행하지 않습니다.");
		}
	}

	/**
	 * <pre>
	 * 다시 실행해도 바깥을 바꾸지 않는 Tool인가(@ReplaySafe가 있고 write 인자가 없음). 같은 입력의 답을 다시 쓸지 정할 때 씁니다(AnswerReuse).
	 * MCP Tool처럼 @ReplaySafe를 붙일 수 없는 Tool은 false입니다.
	 * </pre>
	 *
	 * @param toolName Tool 이름
	 */
	public boolean readOnly(String toolName) {
		ReplaySafe policy = toolName == null ? null : this.policies().get(toolName);
		return policy != null && policy.write().length == 0;
	}

	private Map<String, ReplaySafe> policies() {
		Map<String, ReplaySafe> result = this.policies;
		if (result != null) {
			return result;
		}
		result = new ConcurrentHashMap<String, ReplaySafe>();
		for (Object bean : this.applicationContext.getBeansWithAnnotation(AiTool.class).values()) {
			for (Method method : AopUtils.getTargetClass(bean).getMethods()) {
				Tool tool = AnnotationUtils.findAnnotation(method, Tool.class);
				ReplaySafe safe = AnnotationUtils.findAnnotation(method, ReplaySafe.class);
				if (tool != null && safe != null) {
					result.put(tool.name() == null || tool.name().isEmpty() ? method.getName() : tool.name(), safe);
				}
			}
		}
		this.policies = result;
		return result;
	}

}
