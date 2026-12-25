package net.dstone.ai.common.config;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.annotation.PostConstruct;
import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.RepeatableTool;
import net.dstone.ai.common.annotation.ToolCategory;
import net.dstone.ai.common.consts.Constants;
import net.dstone.ai.common.definition.agent.AgentDefinition;
import net.dstone.ai.runtime.tool.ToolCallGate;
import net.dstone.ai.runtime.workflow.file.WorkFlowFileBackups;
import net.dstone.ai.runtime.workflow.file.WorkFlowFileRecorder;
import net.dstone.common.config.ConfigProperty;
import net.dstone.common.core.BaseObject;
import net.dstone.common.utils.LogUtil;

/**
 * <pre>
 * 앱이 기동될 때 @AiTool이 붙은 빈들을 모두 찾아서, ConfigMcp가 MCP 서버에서 가져온 Tool까지 한데 합쳐 하나의 Spring AI ToolCallbackProvider로 만들어 주는 클래스.
 * 이렇게 합쳐지고 나면 로컬에서 만든 Tool인지 MCP 서버에서 가져온 Tool인지 더는 구분하지 않고 똑같이 다룹니다.
 *
 * 이 Tool들이 실제로 쓰이는 방식은 두 가지
 * - type이 AGENT인 step
 *   어떤 Tool을 언제 호출할지를 Spring AI의 ChatClient가 LLM과 대화를 주고받으면서 알아서 판단하고 호출합니다.
 * - type이 TOOL인 step
 *   runtime.tool.ToolExecutor가 이름으로 Tool을 직접 찾아서 LLM을 거치지 않고 바로 호출합니다.
 *
 * 이 엔진은 여러 앱이 함께 쓰는 공유 서버이기 때문에, caller(호출 주체)별로 Tool 화이트리스트를 둘 수 있습니다. 
 * 이렇게 하면 한 앱에게만 허용된 Tool을 다른 앱이 가져다 쓰는 일을 막을 수 있습니다.
 * 특정 caller에 대한 화이트리스트 설정이 아예 없으면, 그 caller는 화이트리스트 제한이 없는 것으로 보고 등록된 Tool을 전부 허용합니다.
 *
 * 그리고 모든 Tool에 "결과 크기 상한"을 한 번에 씌웁니다(LimitedToolCallback).
 * Tool 실행은 runtime.tool.ToolCallGate를 거치므로, 호출 로그는 ConfigCallLog가 그 bean에 AOP로 남깁니다.
 * Workflow step에서 부른 파일 Tool이면 어떤 파일을 읽고 썼는지도 여기서 기록합니다(WorkFlowFileRecorder).
 * Tool 결과는 대화 이력에 쌓여 다음 LLM 호출마다 다시 보내지기 때문에, 어떤 Tool이든 결과가 크면 모델의 컨텍스트 한도를 넘거나 응답 대기 시간을 넘겨 버립니다. 
 * Tool마다 따로 막으면 새 Tool이나 MCP Tool에서 빠뜨리기 쉬우므로, 여기서 모든 Tool에 마지막 안전망을 하나 둡니다.
 * </pre>
 */
@Component
public class ConfigTool extends BaseObject {

	@Autowired
	private ApplicationContext applicationContext;
	@Autowired
	private ConfigProperty configProperty;
	@Autowired
	private ConfigMcp configMcp;
	@Autowired
	private Environment environment;
	@Autowired
	private WorkFlowFileRecorder fileRecorder;
	@Autowired
	private ToolCallGate toolCallGate;

	/** 설정이 없을 때 쓰는 Tool (한건당)호출 결과 글자 수 상한입니다(대략 2만 토큰 안팎). */
	public static final int DEFAULT_MAX_RESULT_CHARS = 60000;

	private ToolCallbackProvider toolCallbackProvider;

	/** Workflow의 TOOL step에서만 부를 수 있는 Tool(@AiTool(stepOnly = true))의 이름들입니다. */
	private Set<String> stepOnlyToolNames = Set.of();

	/** 같은 인자로 연달아 불러도 "반복 호출"로 세지 않는 Tool(@RepeatableTool, MCP 정의의 repeatableTools)의 이름들입니다. */
	private Set<String> repeatableToolNames = Set.of();

	/** Tool 이름 → 종류(@AiTool의 category, MCP Tool은 MCP)입니다. 화면의 "Tool 찾기" 창이 종류별로 묶는 데 씁니다. */
	private Map<String, ToolCategory> toolCategories = Map.of();

	/**
	 * <pre>
	 * 로컬 @AiTool 빈들과 ConfigMcp가 미리 접속해 둔 MCP 서버 Tool들을 모아서 하나의
	 * ToolCallbackProvider로 합칩니다. 합쳐지고 나면 어느 쪽에서 왔는지 구분하지 않고, caller
	 * 화이트리스트(allowedToolNames)도 똑같은 기준으로 적용됩니다.
	 * </pre>
	 */
	@PostConstruct
	public void discover() {
		Map<String, Object> toolBeans = applicationContext.getBeansWithAnnotation(AiTool.class);

		List<ToolCallback> merged = new ArrayList<>();	// TOOL 중 stepOnly 를 제외한 일반 Tool + MCP Tool.
		List<Object> normalBeans = new ArrayList<>();	// TOOL 중 stepOnly 를 제외한 일반 Tool.
		List<Object> stepOnlyBeans = new ArrayList<>(); // TOOL 중 stepOnly(step 전용). TOOL스텝이 수행하는 Tool.
		Map<String, ToolCategory> categories = new HashMap<>();
		Set<String> repeatableNames = new HashSet<>();
		
		for (Object bean : toolBeans.values()) {
			repeatableNames.addAll(repeatableToolNamesOf(bean));
			AiTool annotation = AnnotationUtils.findAnnotation(bean.getClass(), AiTool.class);
			if (annotation != null && annotation.stepOnly()) {
				stepOnlyBeans.add(bean);
			} else {
				normalBeans.add(bean);
			}
			// 종류는 클래스에 붙은 @AiTool(category)를 그 클래스의 Tool마다 적어 둔다.
			ToolCategory category = annotation == null ? ToolCategory.GENERAL : annotation.category();
			for (ToolCallback callback : MethodToolCallbackProvider.builder().toolObjects(bean).build().getToolCallbacks()) {
				categories.put(callback.getToolDefinition().name(), category);
			}
		}
		if (!normalBeans.isEmpty()) {
			merged.addAll(List.of(MethodToolCallbackProvider.builder().toolObjects(normalBeans.toArray()).build().getToolCallbacks()));
		}
		for (ToolCallback callback : this.configMcp.toolCallbacks()) {
			merged.add(callback);
			categories.put(callback.getToolDefinition().name(), ToolCategory.MCP);
		}
		this.toolCategories = categories;
		repeatableNames.addAll(this.configMcp.repeatableToolNames());
		this.repeatableToolNames = repeatableNames;

		// 로컬 Tool이든 MCP Tool이든 똑같이 결과 크기 상한을 씌웁니다.
		int maxResultChars = this.maxResultChars();
		List<ToolCallback> limited = new ArrayList<>(merged.size());
		for (ToolCallback callback : merged) {
			limited.add(new LimitedToolCallback(callback, maxResultChars, this.fileRecorder, this.toolCallGate));
		}
		// TOOL step 전용 Tool은 상한 없이 등록합니다(호출 로그는 똑같이 남깁니다).
		Set<String> stepOnlyNames = new HashSet<>();
		if (!stepOnlyBeans.isEmpty()) {
			for (ToolCallback callback : MethodToolCallbackProvider.builder().toolObjects(stepOnlyBeans.toArray()).build().getToolCallbacks()) {
				merged.add(callback);
				limited.add(new LimitedToolCallback(callback, Integer.MAX_VALUE, this.fileRecorder, this.toolCallGate));
				stepOnlyNames.add(callback.getToolDefinition().name());
			}
		}
		// 엔진 안에서만 부르는 MCP Tool(정의의 engineOnlyTools)도 같이 숨깁니다. 이미 위 목록(limited)에 들어 있으므로 이름만 더합니다.
		stepOnlyNames.addAll(this.configMcp.engineOnlyToolNames());
		this.stepOnlyToolNames = stepOnlyNames;

		this.toolCallbackProvider = ToolCallbackProvider.from(limited.toArray(new ToolCallback[0]));
		if (merged.isEmpty()) {
			LogUtil.sysout("dstone-ai-engine tool: 등록된 Tool 없음 (@AiTool 빈도, MCP Tool도 없음)");
		} else {
			LogUtil.sysout("dstone-ai-engine tool: 등록된 Tool = " + String.join(", ", toolNames()));
		}
	}

	/** 등록된 Tool 전체를 담은 ToolCallbackProvider를 그대로 돌려줍니다(caller 화이트리스트를 거치지 않은 원본입니다). */
	public ToolCallbackProvider toolCallbackProvider() {
		return this.toolCallbackProvider;
	}

	/**
	 * <pre>
	 * 이 caller의 Tool 화이트리스트를 통과한 Tool만 골라서 담은 새 ToolCallbackProvider를 만들어 돌려줍니다. 
	 * 화이트리스트 설정(dstone.ai.tool.allowed-by-caller)이 아예 없는 caller라면 걸러내지 않고 전체를 그대로 돌려줍니다.
	 * </pre>
	 *
	 * @param caller Tool 화이트리스트를 조회할 호출 주체(tenant)
	 */
	public ToolCallbackProvider toolCallbackProvider(String caller) {
		List<String> allowedToolNames = this.allowedToolNames(caller);
		if (allowedToolNames == null) {
			return this.toolCallbackProvider;
		}
		List<ToolCallback> filteredList = new ArrayList<>();
		for (ToolCallback callback : this.toolCallbackProvider.getToolCallbacks()) {
			if (allowedToolNames.contains(callback.getToolDefinition().name())) {
				filteredList.add(callback);
			}
		}
		ToolCallback[] filtered = filteredList.toArray(new ToolCallback[0]);
		return ToolCallbackProvider.from(filtered);
	}

	/**
	 * <pre>
	 * Agent 하나에 붙일 Tool을 골라 돌려줍니다. 두 목록을 모두 통과한 Tool만 남습니다.
	 * - caller 화이트리스트(dstone.ai.tool.allowed-by-caller): 이 앱이 쓸 수 있는 Tool
	 * - Agent의 tools.allowed(agents/**.md): 이 Agent가 쓰겠다고 적은 Tool
	 * Agent의 tools가 비어 있으면 아무 Tool도 붙지 않습니다. "*" 하나만 적혀 있으면 caller 화이트리스트를 통과한 Tool이 전부 붙습니다.
	 * </pre>
	 *
	 * @param caller    Tool 화이트리스트를 조회할 호출 주체(tenant)
	 * @param toolNames Agent가 쓰겠다고 적은 Tool 이름 목록(AgentDefinition.toolNames())
	 */
	public List<ToolCallback> toolCallbacks(String caller, List<String> toolNames) {
		List<ToolCallback> result = new ArrayList<>();
		if (toolNames == null || toolNames.isEmpty()) {
			return result;
		}
		boolean all = toolNames.contains(AgentDefinition.ALL_TOOLS);
		for (ToolCallback callback : this.toolCallbackProvider(caller).getToolCallbacks()) {
			// TOOL step 전용 Tool은 LLM에게 보여 주지 않습니다("*"에도 들어가지 않습니다).
			if (this.isStepOnly(callback.getToolDefinition().name())) {
				continue;
			}
			if (all || toolNames.contains(callback.getToolDefinition().name())) {
				result.add(callback);
			}
		}
		return result;
	}

	/**
	 * 이 이름의 Tool이 Workflow의 TOOL step에서만 부를 수 있는 Tool(@AiTool(stepOnly = true))인지 봅니다.
	 *
	 * @param toolName Tool 이름
	 */
	public boolean isStepOnly(String toolName) {
		return this.stepOnlyToolNames.contains(toolName);
	}

	/**
	 * <pre>
	 * 이 이름의 Tool이 같은 인자로 연달아 불러 같은 결과가 나와도 정상인 Tool(기다리는 용도)인지 봅니다.
	 * 로컬 Tool은 @RepeatableTool, MCP Tool은 정의 파일의 repeatableTools로 정합니다(runtime.agent.RepeatCallGuardCallback).
	 * </pre>
	 *
	 * @param toolName Tool 이름
	 */
	public boolean isRepeatable(String toolName) {
		return this.repeatableToolNames.contains(toolName);
	}

	/** Tool 빈에서 @RepeatableTool이 붙은 @Tool 메서드의 Tool 이름을 모읍니다. 이름은 @Tool(name)이 있으면 그 값, 없으면 메서드 이름입니다. */
	private static Set<String> repeatableToolNamesOf(Object bean) {
		Set<String> names = new HashSet<>();
		for (Method method : AopUtils.getTargetClass(bean).getMethods()) {
			Tool tool = AnnotationUtils.findAnnotation(method, Tool.class);
			if (tool == null || AnnotationUtils.findAnnotation(method, RepeatableTool.class) == null) {
				continue;
			}
			names.add(tool.name() == null || tool.name().isEmpty() ? method.getName() : tool.name());
		}
		return names;
	}

	/**
	 * <pre>
	 * 이 이름의 Tool이 어느 종류인지 돌려줍니다(소스 RAG, 문서 RAG, MCP, 일반).
	 * 화면의 "Tool 찾기" 창이 종류별로 묶어 보여 주는 데만 씁니다. 모르는 이름이면 GENERAL입니다.
	 * </pre>
	 *
	 * @param toolName Tool 이름
	 */
	public ToolCategory categoryOf(String toolName) {
		ToolCategory category = this.toolCategories.get(toolName);
		return category == null ? ToolCategory.GENERAL : category;
	}

	/**
	 * <pre>
	 * 엔진이 직접 만든 ToolCallback에도 "결과 크기 상한"을 씌워 돌려줍니다.
	 * Sub Agent(runtime.agent.SubAgentToolCallback)의 답도 부모의 대화에 쌓이므로, 다른 Tool과 같은 상한을 씁니다.
	 * </pre>
	 *
	 * @param callback 상한을 씌울 ToolCallback
	 */
	public ToolCallback limited(ToolCallback callback) {
		return new LimitedToolCallback(callback, this.maxResultChars(), this.fileRecorder, this.toolCallGate);
	}

	/**
	 * <pre>
	 * 이름으로 Tool 하나를 직접 찾아줍니다. 
	 * runtime.tool.ToolExecutor가 TOOL step을 처리할 때, LLM을 거치지 않고 곧바로 원하는 Tool을 찾기 위해 이 메소드를 씁니다. 
	 * 찾는 이름의 Tool이 없으면(또는 caller의 화이트리스트에 없으면) null을 돌려줍니다.
	 * </pre>
	 *
	 * @param caller   Tool 화이트리스트를 조회할 호출 주체(tenant)
	 * @param toolName 찾으려는 Tool의 이름
	 */
	public ToolCallback findByName(String caller, String toolName) {
		for (ToolCallback candidate : this.toolCallbackProvider(caller).getToolCallbacks()) {
			if (candidate.getToolDefinition().name().equals(toolName)) {
				return candidate;
			}
		}
		return null;
	}

	/**
	 * <pre>
	 * 이 caller에게 설정된 Tool 화이트리스트를 찾아서 돌려줍니다. 
	 * caller가 null이거나, 설정 목록 안에 이 caller가 아예 없으면 null을 돌려주는데, 이 null은 "화이트리스트가 없으니 전체 허용"이라는 뜻으로 쓰입니다.
	 * </pre>
	 *
	 * @param caller 화이트리스트를 조회할 호출 주체(tenant)
	 */
	@SuppressWarnings("rawtypes")
	private List<String> allowedToolNames(String caller) {
		if (caller == null) {
			return null;
		}
		List policyList = this.configProperty.getListProperty(Constants.Tool.POLICY_PREFIX + ".allowed-by-caller");
		for (Object entry : policyList) {
			Map policyMap = (Map) entry;
			if (caller.equals(String.valueOf(policyMap.get("caller")))) {
				return this.parseTools(policyMap.get("tools"));
			}
		}
		return null;
	}

	/**
	 * <pre>
	 * 설정 파일의 "tools" 값은 YAML List로 쓸 수도 있고, 콤마로 구분한 문자열로 쓸 수도 있습니다.
	 * 이 메소드는 둘 중 어느 형식으로 오든 똑같이 List<String>으로 바꿔 줍니다.
	 *
	 * 한 가지 주의할 점이 있습니다. 
	 * caller에 화이트리스트 자체는 있는데 agent 설정파일의 tools 값이 비어 있으면(YAML의 []), 이건 허용된 Tool이 없음을 의미합니다.
	 * 그래서 빈 문자열이 들어와도 빈 리스트로 처리합니다. 만약 이걸 그냥 무시해 버리면, 화이트리스트가 있는지조차 모르는 caller와 똑같이 "전체 허용"으로 취급되어 버려서 화이트리스트를 설정한 의미가 없어집니다.
	 * </pre>
	 *
	 * @param toolsValue 파싱할 tools 설정값(List 또는 콤마로 구분한 문자열)
	 */
	private List<String> parseTools(Object toolsValue) {
		if (toolsValue instanceof List<?> toolsList) {
			List<String> result = new ArrayList<>(toolsList.size());
			for (Object item : toolsList) {
				result.add(String.valueOf(item));
			}
			return result;
		}
		if (toolsValue instanceof String toolsString) {
			if (toolsString.isBlank()) {
				return List.of();
			}
			String[] parts = toolsString.split(",");
			List<String> result = new ArrayList<>(parts.length);
			for (String part : parts) {
				result.add(part.trim());
			}
			return result;
		}
		return List.of();
	}

	/** Tool 결과 한 건의 최대 글자 수입니다(dstone.ai.tool.max-result-chars, 없거나 0 이하면 기본값). */
	private int maxResultChars() {
		Integer value = this.environment.getProperty(Constants.Tool.POLICY_PREFIX + ".max-result-chars", Integer.class);
		if (value == null || value.intValue() <= 0) {
			return DEFAULT_MAX_RESULT_CHARS;
		}
		return value.intValue();
	}

	/**
	 * <pre>
	 * Tool 결과가 너무 크면 앞부분만 남기고, 잘랐다는 안내를 붙여 돌려주는 포장지입니다.
	 *
	 * 안내를 붙이는 이유: 말없이 자르면 모델은 그게 전부인 줄 알고 틀린 결론을 냅니다.
	 * "잘렸으니 범위를 좁혀 다시 호출하라"고 알려 주면 모델이 스스로 조회 범위를 줄입니다.
	 *
	 * 주의: JSON을 돌려주는 Tool의 결과가 잘리면 더 이상 올바른 JSON이 아닙니다. TOOL step에서는
	 * 그 결과가 글자 그대로(text) step의 result가 됩니다. 이런 일이 없도록 큰 결과를
	 * 낼 수 있는 Tool은 Tool 안에서 먼저 개수를 제한하는 것이 좋습니다(tools.file.FileTool 참고).
	 * </pre>
	 */
	private static final class LimitedToolCallback implements ToolCallback {

		/** Tool 인자(JSON)가 온전한지 읽어 보는 용도입니다. */
		private static final ObjectMapper ARGUMENT_READER = new ObjectMapper();
		/** 인자가 끊겨서 왔을 때 LLM에게 돌려주는 안내입니다. */
		private static final String CUT_OFF_ARGUMENT_MESSAGE = "실패: Tool 인자가 중간에 끊겨서 도착했습니다. 한 번에 쓸 수 있는 분량(출력 토큰 한도)을 넘었습니다. "
			+ "이 Tool은 실행되지 않았습니다. 같은 길이로 다시 보내지 마세요. 긴 파일 내용은 나눠서 저장하세요: "
			+ "writeFile로 앞부분(5,000자 이내)을 저장한 뒤 appendFile로 나머지를 5,000자 이내씩 이어 붙입니다.";

		private final ToolCallback delegate;
		private final int maxResultChars;
		private final WorkFlowFileRecorder fileRecorder;
		private final ToolCallGate toolCallGate;

		/**
		 * @param delegate       실제 Tool 호출을 맡는 원래 ToolCallback입니다.
		 * @param maxResultChars 결과로 돌려줄 최대 글자 수입니다.
		 * @param fileRecorder   Workflow step이 읽고 쓴 파일을 기록하는 곳입니다.
		 * @param toolCallGate   Tool을 실제로 실행하는 bean입니다. 호출 로그가 여기에 걸립니다.
		 */
		private LimitedToolCallback(ToolCallback delegate, int maxResultChars, WorkFlowFileRecorder fileRecorder, ToolCallGate toolCallGate) {
			this.delegate = delegate;
			this.maxResultChars = maxResultChars;
			this.fileRecorder = fileRecorder;
			this.toolCallGate = toolCallGate;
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
			if (this.isCutOff(toolInput)) {
				return CUT_OFF_ARGUMENT_MESSAGE;
			}
			return this.limit(this.toolCallGate.invoke(this.delegate.getToolDefinition().name(), toolInput, null, this.delegate));
		}

		@Override
		public String call(String toolInput, ToolContext toolContext) {
			if (this.isCutOff(toolInput)) {
				return CUT_OFF_ARGUMENT_MESSAGE;
			}
			// 쓰는 Tool이면 부르기 전에 없던 파일을 봐 둡니다. 재실행 때 이 실행이 새로 만든 파일만 지우기 위해서입니다.
			List<String> missingBefore = this.fileRecorder.missingBefore(this.delegate.getToolDefinition().name(), toolInput, toolContext);
			// 쓸 파일의 지금 내용을 담아 둡니다(되감기가 되돌릴 때 씁니다). Tool이 도중에 실패해도 바뀐 것은 남겨야 해서 finally로 마무리합니다.
			WorkFlowFileBackups.Capture capture = this.fileRecorder.backupBefore(this.delegate.getToolDefinition().name(), toolInput, toolContext);
			String result;
			try {
				result = this.toolCallGate.invoke(this.delegate.getToolDefinition().name(), toolInput, toolContext, this.delegate);
			} finally {
				this.fileRecorder.backupAfter(capture);
			}
			// Workflow step에서 부른 파일 Tool이면 어떤 파일을 읽고 썼는지 남깁니다(자르기 전의 답으로 성공 여부를 봅니다).
			this.fileRecorder.record(this.delegate.getToolDefinition().name(), toolInput, result, toolContext, missingBefore);
			return this.limit(result);
		}

		/**
		 * <pre>
		 * LLM이 보낸 Tool 인자가 중간에 끊긴 JSON인지 봅니다. 끊겼으면 Tool을 부르지 않고 안내 문구를 돌려줍니다.
		 *
		 * 긴 문서를 writeFile의 인자로 한 번에 쓰다가 출력 토큰 한도(max-tokens)에 걸리면, 인자 JSON이 닫히지 않은 채로 옵니다.
		 * 그대로 두면 Spring AI가 "Conversion from JSON failed"라는 긴 오류 로그만 남기고, LLM은 왜 실패했는지 모른 채
		 * 같은 길이로 다시 쓰기 쉽습니다. 이유와 해결 방법을 알려 주면 나눠서 저장합니다.
		 * 인자가 비어 있는 것은 인자 없는 Tool의 정상 호출이므로 끊긴 것으로 보지 않습니다.
		 * </pre>
		 */
		private boolean isCutOff(String toolInput) {
			if (toolInput == null || toolInput.isBlank()) {
				return false;
			}
			try {
				ARGUMENT_READER.readTree(toolInput);
				return false;
			} catch (Exception e) {
				LogUtil.sysout("dstone-ai-engine tool: [" + this.delegate.getToolDefinition().name() + "] 인자 JSON이 끊겨서 도착했습니다(출력 토큰 한도 초과로 보임) - " + toolInput.length() + "자, " + e.getClass().getSimpleName());
				return true;
			}
		}

		/** 결과가 상한을 넘으면 앞부분만 남기고 안내를 붙입니다. */
		private String limit(String result) {
			if (result == null || result.length() <= this.maxResultChars) {
				return result;
			}
			LogUtil.sysout("dstone-ai-engine tool: [" + this.delegate.getToolDefinition().name() + "] 결과가 커서 잘랐습니다 - 전체 " + result.length() + "자 중 앞 " + this.maxResultChars + "자만 반환");
			return result.substring(0, this.maxResultChars) + "\n\n...(Tool 결과가 너무 커서 전체 " + result.length() + "자 중 앞 " + this.maxResultChars + "자만 반환했습니다. 조회 범위를 좁혀서 다시 호출하세요.)";
		}
	}

	/** 등록된 Tool들의 이름만 뽑아서 목록으로 돌려줍니다(로그 출력용). */
	public List<String> toolNames() {
		List<String> names = new ArrayList<>();
		for (ToolCallback toolCallback : this.toolCallbackProvider.getToolCallbacks()) {
			names.add(toolCallback.getToolDefinition().name());
		}
		return names;
	}

}
