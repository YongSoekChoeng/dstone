package net.dstone.ai.runtime.agent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.common.exception.AgentContractException;
import net.dstone.ai.runtime.metrics.GuardCounter;
import net.dstone.ai.runtime.workflow.file.FileAccessRule;
import net.dstone.common.utils.LogUtil;

/**
 * <pre>
 * 써도 되는 곳(execution.writeScope) 밖에 쓰려는 Tool 호출을 실행하지 않는 포장지입니다.
 *
 * 왜 필요한가:
 * 2026-12-28 고치는 Agent가 받은 실패 하나를 맞추려고 맡은 파일이 아닌 공통 코드(로그인 검사, 설정)를 고치며
 * 97라운드, 18분을 돌았습니다. 목표 자체가 이 시스템에서 이룰 수 없는 것이라, 성실하게 일할수록 범위 밖으로 번졌습니다.
 * 막아도 다른 범위 밖 파일을 차례로 시도하면 고리가 그대로 남으므로, 한 호출에서 MAX_REFUSALS번을 넘게 범위 밖을 시도하면
 * 그 호출을 끝냅니다. 끝난 뒤의 길(사람에게 넘기기)은 그 step의 onFailure가 정합니다.
 *
 * 무엇을 쓰기로 보나: 그 Tool이 @ReplaySafe(write = …)로 적은 인자와, FileAccessRule이 WRITE로 아는 인자(MCP 파일 Tool 포함).
 * 쓰기 경로를 적지 않은 Tool은 막지 않습니다.
 * 막은 호출도 Tool 호출 횟수(ToolCallBudgetCallback)에 한 번으로 셉니다.
 *
 * 이 클래스는 Spring 빈이 아닙니다. Agent를 부를 때마다 AgentExecutor가 새로 만들고, 같은 호출의 Tool들이 refusals 하나를 함께 씁니다.
 * </pre>
 */
public class WriteScopeGuardCallback implements ToolCallback {

	/** 한 호출에서 범위 밖 시도를 이만큼까지는 안내만 하고, 넘으면 호출을 끝냅니다. */
	static final int MAX_REFUSALS = 3;

	private static final ObjectMapper JSON = new ObjectMapper();

	private final ToolCallback delegate;
	private final WriteScope scope;
	private final String[] writeArgs;
	private final AtomicInteger refusals;
	private final String agentId;
	/** 가드가 막을 때 세는 도구(없으면 세지 않습니다) */
	private GuardCounter counter;

	/**
	 * @param delegate  실제 Tool 호출을 맡는 ToolCallback입니다.
	 * @param scope     써도 되는 곳
	 * @param writeArgs 이 Tool이 @ReplaySafe(write)로 적은 쓰기 경로 인자 이름(없으면 빈 배열)
	 * @param refusals  이 호출에서 범위 밖이라 막은 횟수. 같은 Agent 호출에 붙는 Tool들이 함께 씁니다
	 * @param agentId   이 Tool을 쓰는 Agent의 id입니다(로그용).
	 */
	public WriteScopeGuardCallback(ToolCallback delegate, WriteScope scope, String[] writeArgs, AtomicInteger refusals, String agentId) {
		this.delegate = delegate;
		this.scope = scope;
		this.writeArgs = writeArgs == null ? new String[0] : writeArgs;
		this.refusals = refusals;
		this.agentId = agentId;
	}

	/**
	 * 막을 때마다 실행 지표에 센다고 알립니다(없으면 세지 않습니다).
	 *
	 * @param counter 세는 도구
	 * @return 자기 자신
	 */
	public WriteScopeGuardCallback counter(GuardCounter counter) {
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
		String refused = this.refusedIfOutside(toolInput);
		return refused != null ? refused : this.delegate.call(toolInput);
	}

	@Override
	public String call(String toolInput, ToolContext toolContext) {
		String refused = this.refusedIfOutside(toolInput);
		return refused != null ? refused : this.delegate.call(toolInput, toolContext);
	}

	/**
	 * 쓰려는 경로 가운데 범위 밖이 있으면 안내를, 모두 안이면 null을 돌려줍니다.
	 *
	 * @throws AgentContractException 범위 밖 시도가 MAX_REFUSALS번을 넘었을 때
	 */
	private String refusedIfOutside(String toolInput) {
		List<String> outside = new ArrayList<String>();
		for (String path : writePaths(this.delegate.getToolDefinition().name(), toolInput, this.writeArgs)) {
			if (!this.scope.allows(path)) {
				outside.add(path);
			}
		}
		if (outside.isEmpty()) {
			return null;
		}
		GuardCounter.hit(this.counter);
		int count = this.refusals.incrementAndGet();
		String name = this.delegate.getToolDefinition().name();
		LogUtil.sysout("dstone-ai-engine tool: agent[" + this.agentId + "]가 써도 되는 곳 밖에 쓰려 해서 [" + name + "]를 실행하지 않았습니다(" + count + "번째): " + outside);
		if (count > MAX_REFUSALS) {
			throw new AgentContractException("agent[" + this.agentId + "]가 써도 되는 곳(execution.writeScope) 밖에 " + count + "번 쓰려 해서 이 호출을 끝냈습니다. "
				+ "맡은 범위 안에서는 풀리지 않는 문제로 보입니다. 마지막으로 시도한 곳: " + outside);
		}
		return "실패: " + outside + "은(는) 이번 일에서 쓸 수 있는 곳 밖이라 " + name + "을(를) 실행하지 않았습니다. 쓸 수 있는 곳: " + this.scope.describe() + ". "
			+ "이 파일을 고쳐야만 풀리는 문제라면 고치지 말고, 왜 그곳을 고쳐야 하는지 답에 적어 사람에게 넘기십시오. "
			+ "범위 밖 시도가 " + MAX_REFUSALS + "번을 넘으면 이 작업은 끝납니다(지금 " + count + "번).";
	}

	/**
	 * <pre>
	 * 이 호출이 쓰려는 경로들입니다. @ReplaySafe(write)의 인자와 FileAccessRule의 WRITE를 합칩니다.
	 * 인자를 읽을 수 없으면 빈 목록입니다(Tool이 인자 오류로 실패합니다).
	 * </pre>
	 */
	@SuppressWarnings("unchecked")
	static List<String> writePaths(String toolName, String toolInput, String[] writeArgs) {
		List<String> paths = new ArrayList<String>();
		if (writeArgs.length > 0 && toolInput != null && !toolInput.isBlank()) {
			Map<String, Object> args;
			try {
				args = JSON.readValue(toolInput, LinkedHashMap.class);
			} catch (JsonProcessingException e) {
				args = null;
			}
			if (args != null) {
				for (String name : writeArgs) {
					Object value = args.get(name);
					if (value instanceof String text && !text.isBlank()) {
						paths.add(text);
					}
				}
			}
		}
		for (FileAccessRule.FileAccess access : FileAccessRule.of(toolName, toolInput)) {
			if (FileAccessRule.WRITE.equals(access.action()) && access.path() != null && !paths.contains(access.path())) {
				paths.add(access.path());
			}
		}
		return paths;
	}

}
