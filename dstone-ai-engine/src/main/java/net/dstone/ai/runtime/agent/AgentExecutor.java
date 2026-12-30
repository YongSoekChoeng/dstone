package net.dstone.ai.runtime.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.springframework.ai.tool.execution.ToolExecutionException;
import org.springframework.ai.chat.model.ToolContext;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.content.Media;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.model.tool.ToolCallLimitExceededException;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.common.advisors.AgentCallStatsAdvisor;
import net.dstone.ai.common.advisors.RedundantToolCallAdvisor;
import net.dstone.ai.common.advisors.LlmCallGateAdvisor;
import net.dstone.ai.common.advisors.ReasoningStripAdvisor;
import net.dstone.ai.common.advisors.RunawayRetryAdvisor;
import net.dstone.ai.common.advisors.SnapshotTrimAdvisor;
import net.dstone.ai.common.advisors.ToolResultCompactionAdvisor;
import net.dstone.ai.common.config.ConfigProviders;
import net.dstone.ai.common.config.ConfigChatClient;
import net.dstone.ai.common.config.ConfigTool;
import net.dstone.ai.common.consts.Constants;
import net.dstone.ai.common.definition.agent.AgentDefinition;
import net.dstone.ai.common.definition.skill.SkillDefinition;
import net.dstone.ai.common.expression.ContextResolver;
import net.dstone.ai.common.expression.PromptText;
import net.dstone.ai.common.exception.AgentContractException;
import net.dstone.ai.common.exception.EmptyAnswerException;
import net.dstone.ai.common.exec.ExecContext;
import net.dstone.ai.common.registry.AgentRegistry;
import net.dstone.ai.common.registry.SkillRegistry;
import net.dstone.ai.common.schema.JsonSchemaUtil;
import net.dstone.ai.runtime.definitionset.DefinitionSet;
import net.dstone.ai.runtime.metrics.ExecutionMetrics;
import net.dstone.ai.runtime.metrics.GuardCounter;
import net.dstone.ai.runtime.definitionset.DefinitionSets;
import net.dstone.ai.runtime.prompt.EnginePrompt;
import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.runtime.workflow.snapshot.StepSnapshotRecorder;
import net.dstone.ai.runtime.replay.ReplayGate;
import net.dstone.ai.runtime.workflow.file.FileAccessRule;
import net.dstone.common.core.BaseObject;
import net.dstone.common.utils.StringUtil;
import jakarta.annotation.PreDestroy;
import reactor.core.publisher.Flux;
import reactor.core.publisher.SignalType;

/**
 * <pre>
 * Agent 하나를 실제로 호출하는 클래스입니다. 여기서 말하는 "Agent"란 "LLM에게 일을 맡기는 단위"를 뜻합니다.
 * AgentDefinition에 적힌 prompt(Agent 파일 본문)와 tools.allowed(쓸 Tool 목록), subAgents(일을 맡길 Agent 목록), model, execution을 읽어서 Spring AI의 ChatClient 요청을 실제로 조립하는 곳은 이 클래스 하나뿐입니다. 
 * 그래서 api.controller.ChatController (사용자가 채팅창에서 메시지를 한 번 보내는 경우)와 
 * runtime.step의 AgentStepExecutor/SupervisorStepExecutor/RouterStepExecutor(Workflow 안에서 AGENT/SUPERVISOR/ROUTER step을 실행하는 경우)
 * 모두 결국 이 클래스를 통해서 LLM을 호출합니다.
 *
 * ## 입출력 계약
 * Agent가 받는 값과 돌려주는 값의 모양은 Agent가 정합니다(AgentDefinition.inputSchema()/outputSchema()).
 * 이 클래스는 호출할 때마다 그 계약을 지킵니다.
 * - 넣는 값: Agent input 스키마로 검사한 뒤, 글자면 그대로, 그 밖의 값(맵 등)이면 JSON 글자로 바꿔 사용자 메시지로 보냅니다.
 * - 받는 값: output이 string이면 LLM 답 원문을 그대로, 그 밖의 타입이면 LLM이 그 모양의 JSON으로 답하게 하고
 *   답을 읽어서 검사한 값을 돌려줍니다(ask()).
 * - 어느 쪽이든 모양이 틀리면 AgentContractException을 던집니다.
 *
 * ## 프롬프트의 ${ } 자리
 * Agent prompt 안의 ${input.필드} 자리는 Agent가 받은 input으로, ${output.필드} 자리는 그 필드 이름으로 채웁니다
 * (common.expression.PromptText, 문법은 Workflow 표현식과 같음). 프롬프트가 보는 값은 전부 input에서 오므로,
 * Agent 파일은 자기 input/output 모양만 보고 prompt를 쓸 수 있습니다. 틀린 자리는 기동할 때 AgentRegistry가 막습니다.
 *
 *   input:                                            (Agent 파일 머리말)
 *     role: string
 *     message: string
 *   ---
 *   당신은 ${input.role} 역할을 맡은 상담원입니다.       (Agent 파일 본문)
 *
 * ## 시스템 프롬프트
 * 시스템 프롬프트는 항상 "엔진 규칙 + 업무 지시(Agent prompt)" 순서입니다(runtime.prompt.EnginePrompt).
 * 엔진 규칙에는 공통 규칙이 항상 들어가고, 부르는 쪽이 넘긴 규칙(engineRule)이 있으면 그 뒤에 붙습니다.
 * SUPERVISOR/ROUTER step과 Sub Agent 호출이 자기 규칙을 넘기고, AGENT step과 채팅 API는 넘기지 않습니다(null).
 *
 * ## Tool과 Sub Agent
 * - Tool: Agent의 tools에 적힌 이름 중 caller 화이트리스트도 통과한 것만 LLM에게 보입니다.
 * - Skill: Agent의 skills.allowed에 적힌 Skill이 Skill이라는 Tool 하나로 보입니다(SkillTool). LLM이 부르면 SKILL.md 본문을 받습니다.
 *   Tool과 같은 호출 횟수를 함께 씁니다.
 * - Sub Agent: Agent의 subAgents에 적힌 Agent가 Tool처럼 보입니다(SubAgentToolCallback). LLM이 골라 부르면
 *   그 Agent를 이 클래스의 call()로 한 번 더 부릅니다. 깊이는 한 단계뿐입니다(기동할 때 AgentRegistry가 검사합니다).
 *   subAgents.background가 true면 기다리지 않고 맡길 수도 있습니다. 맡긴 일은 부모 호출 한 번 동안만 살아 있고
 *   (SubAgentTasks), 스레드는 엔진 전체가 함께 쓰는 풀(dstone.ai.agent.sub-agent.background-threads)에서 빌립니다.
 *
 * ## Tool 호출이 길어질 때
 * Tool 결과는 대화에 쌓여서 그 뒤의 LLM 호출마다 다시 보내집니다. 그래서 두 가지를 엔진이 직접 챙깁니다.
 * - 횟수: Agent 호출 한 번에 Tool을 부를 수 있는 횟수를 세고, 다 쓰면 막습니다(ToolCallBudgetCallback).
 *   Agent의 execution.maxToolCalls가 있으면 그 값, 없으면 dstone.ai.agent.tool.max-calls(기본 100)입니다.
 * - 다시 읽기: 이번 호출에서 이미 읽은 파일 범위를 또 읽으면 Tool을 실행하지 않고 안내만 돌려줍니다(RereadGuardCallback).
 * - 분량: 쌓인 Tool 결과가 dstone.ai.agent.tool.keep-result-chars(기본 200,000자)를 넘으면 오래된 것부터
 *   앞부분만 남깁니다(ToolResultCompactionAdvisor). 평소의 호출은 이 기준에 닿지 않습니다.
 * - 낡은 화면: 새 스냅샷이 생기면 앞 Tool 결과의 스냅샷 구획을 짧은 표시로 바꿉니다(SnapshotTrimAdvisor, dstone.ai.agent.tool.snapshot.*).
 *
 * LLM을 부르는 방법은 세 가지입니다.
 * - call(): Agent의 output 계약대로 답을 받습니다. 채팅 API와 AGENT step이 씁니다.
 * - stream(): 답을 토큰 단위로 흘려보냅니다. output이 string인 Agent만 쓸 수 있습니다(채팅 화면 전용).
 * - callForSchema(): 엔진이 정한 모양으로 답을 받습니다. SUPERVISOR({pass, reason}), ROUTER({route, reason})가 씁니다.
 *
 * call()/stream() 메서드에는 extraTools/modelOverride라는 파라미터가 있습니다.
 * 이 값들을 null로 주면 AgentDefinition에 정의된 기본값을 그대로 쓰고(agent.model()도 null이면 provider 공통 기본 모델을 씁니다),
 * 값을 직접 주면 그 한 번의 호출에서만 그 값을 적용합니다.
 * extraTools는 Agent 정의의 Tool에 "이번에 더 붙일 Tool"입니다. Agent 정의의 Tool은 언제나 붙고, 요청으로 뺄 수 없습니다.
 * 더 붙일 수 있는 것은 caller 화이트리스트를 통과한 Tool 가운데 Agent에 없는 것(addableToolNames())뿐입니다. 그 밖의 이름은 넣어도 켜지지 않습니다.
 * 예를 들어 채팅 화면(/ai/chat)에서는 같은 Agent를 쓰면서도 사용자가 Tool을 더 붙이거나 모델을 바꿔볼 수 있게 하려고 api.controller.ChatController가 이 값들을 그대로 넘겨줍니다.
 * 반면 Workflow의 step은 이 두 값을 항상 null로 넘겨서(callForSchema()에는 아예 없습니다), Agent 정의에 적힌 값을 그대로 씁니다.
 * </pre>
 */
@Component
public class AgentExecutor extends BaseObject {

	/** 답 전체가 코드펜스 하나로 감싸여 있을 때 안쪽 내용만 꺼내는 정규식입니다. "마크다운 코드 블록(```)의 시작과 끝을 제외하고, 그 안에 적힌 순수한 텍스트 내용(알맹이)만 첫 번째 그룹으로 캡처하겠다" 는 의미. */
	private static final Pattern CODE_FENCE = Pattern.compile("^```[a-zA-Z]*\\s*\\n?([\\s\\S]*?)\\n?```$");

	/** 답 전체가 JSON 하나여야 합니다(JSON 뒤에 설명 글자가 더 붙으면 모양이 틀린 답으로 봅니다). */
	private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

	@Autowired
	private StepSnapshotRecorder snapshotRecorder;

	@Autowired
	private AnswerReuse answerReuse;

	@Autowired
	private ConfigProviders configProviders;
	@Autowired
	private LlmCallGate llmCallGate;
	@Autowired
	private ChatMemory chatMemory;
	@Autowired
	private ConfigTool configTool;
	@Autowired
	private ConfigChatClient configChatClient;
	@Autowired
	private AgentRegistry agentRegistry;
	@Autowired
	private DefinitionSets definitionSets;
	@Autowired
	private ExecutionMetrics executionMetrics;
	@Autowired
	private Environment environment;
	@Autowired
	private ReplayGate replayGate;

	/** 백그라운드로 맡긴 Sub Agent 일을 돌리는 스레드 풀입니다. 처음 쓸 때 만듭니다(백그라운드를 쓰는 Agent가 없으면 만들지 않습니다). */
	private ExecutorService backgroundPool;

	/**
	 * <pre>
	 * Agent를 한 번 부르고, Agent의 output 계약대로 답을 돌려줍니다. AGENT step과 채팅 API가 씁니다.
	 * 답은 output이 string이면 글자, object면 맵처럼 Agent output 모양 그대로입니다.
	 *
	 * Stream 방식이 아니라서, LLM이 답변을 다 만들 때까지 기다렸다가 완성된 결과를 한 번에 돌려줍니다.
	 *
	 * Agent에 execution.onInvalidOutput: RETRY를 적었으면, 답이 계약과 맞지 않을 때 maxAttempts번까지 다시 부릅니다.
	 * execution.requiredTools(꼭 성공해야 하는 Tool)를 하나라도 성공하지 못하고 끝난 것도 계약 위반입니다.
	 * </pre>
	 * @param agent         호출할 Agent의 정의(프롬프트, 입출력 계약, 쓸 Tool 등)
	 * @param conversationId 대화방 id. 이 대화방의 이전 대화를 기억해서 이어 갑니다. null이면 대화 기억 없이 부릅니다
	 * @param caller        이 호출을 보낸 앱/서비스의 식별자(tenant를 구분하는 값)
	 * @param input         Agent에게 넣을 값(Agent input 모양)
	 * @param extraTools    Agent 정의의 Tool에 이번 호출에서만 더 붙일 Tool 이름(addableToolNames() 가운데). null이나 빈 목록이면 Agent 정의 그대로
	 * @param modelOverride 이번 호출에서만 쓸 모델명을 강제로 지정하고 싶을 때 씀(null이면 Agent의 model을 쓰고, 그것도 없으면 provider 공통 기본 모델을 씀)
	 * @param engineRule    엔진 규칙에 덧붙일 문구(EnginePrompt.SUB_AGENT 등). 덧붙일 것이 없으면 null
	 * @param stepRef       이 호출을 보낸 Workflow 실행과 step. Tool 호출까지 따라가서 파일 기록에 쓰입니다. Workflow 밖이면 null
	 * @throws AgentContractException input이나 LLM의 답이 Agent 계약과 맞지 않을 때
	 */
	public Object call(AgentDefinition agent, String conversationId, String caller, Object input, List<String> extraTools, String modelOverride, String engineRule, StepRef stepRef) {
		return this.call(agent, conversationId, caller, input, extraTools, modelOverride, engineRule, stepRef, List.<Media>of(), null);
	}

	/**
	 * <pre>
	 * call()과 같되, Tool 호출 한도를 step이 정하고 한도를 다 썼는지 돌려받습니다(ToolBudget). AGENT step이 씁니다.
	 * </pre>
	 *
	 * @param agent          호출할 Agent의 정의
	 * @param conversationId 대화방 id. null이면 대화 기억 없이 부릅니다
	 * @param caller         이 호출을 보낸 앱/서비스의 식별자
	 * @param input          Agent에게 넣을 값(Agent input 모양)
	 * @param stepRef        이 호출을 보낸 Workflow 실행과 step
	 * @param budget         한도와 사용 결과를 담을 그릇. null이면 call()과 같습니다
	 */
	public Object call(AgentDefinition agent, String conversationId, String caller, Object input, StepRef stepRef, ToolBudget budget) {
		return this.call(agent, conversationId, caller, input, null, null, null, stepRef, List.<Media>of(), budget);
	}

	private Object call(AgentDefinition agent, String conversationId, String caller, Object input, List<String> extraTools, String modelOverride, String engineRule, StepRef stepRef, List<Media> media, ToolBudget budget) {
		String userMessage = this.toUserMessage(agent, input);
		// 답이 계약(output 모양 등)을 지키지 않았을 때만 다시 부릅니다(execution.onInvalidOutput: RETRY, maxAttempts).
		// 넣는 값이 틀린 것은 다시 불러도 같으므로 위에서 바로 실패하고, 외부 연결 오류 같은 예외는 잡지 않고 그대로 올려보냅니다.
		// 빈 답(EmptyAnswerException)은 모델이 가끔 내는 사고라서 Agent 설정과 상관없이 한 번은 더 부릅니다.
		int maxAttempts = agent.maxAttempts();
		boolean emptyRetried = false;
		AgentContractException last = null;
		// 같은 입력의 지난 답을 다시 쓸 수 있으면 LLM을 부르지 않습니다(AnswerReuse). 쓸 수 없으면 이번 답을 남길 자리(reuseSlot)를 받습니다.
		ReuseSlot reuseSlot = null;
		boolean reusable = this.answerReuse.eligible(agent, conversationId, media != null && !media.isEmpty(), extraTools, stepRef, this.availableToolNames(agent, caller));
		if (reusable) {
			ReuseCheck check = this.reuseCheck(conversationId, caller, agent, input, modelOverride, engineRule, stepRef, budget, userMessage);
			if (check.answer != null) {
				return check.answer;
			}
			reuseSlot = check.slot;
		}
		for (int attempt = 1; attempt <= maxAttempts; attempt++) {
			SubAgentTasks tasks = this.newTasks(agent);
			Set<String> succeededTools = ConcurrentHashMap.newKeySet();
			Set<String> writtenPaths = ConcurrentHashMap.newKeySet();
			ToolCallLog callLog = new ToolCallLog();
			StringBuilder preToolNotes = new StringBuilder();
			// 첫 시도만 남깁니다. 다시 부른 시도의 답에는 앞 시도의 사정이 섞여 있습니다
			AnswerReuse.Trace trace = reuseSlot != null && attempt == 1 ? new AnswerReuse.Trace(false) : null;
			try {
				ChatClient.ChatClientRequestSpec spec = this.buildSpec(conversationId, caller, agent, input, extraTools, modelOverride, engineRule, tasks, stepRef, succeededTools, writtenPaths, callLog, budget, preToolNotes, trace);
				// 다시 부를 때는 지난 시도가 왜 실패했고 무엇을 답했는지 함께 보냅니다. 지난 시도가 조사해 둔 내용을 처음부터 다시 조사하지 않게 하려는 것입니다.
				String message = (last == null ? userMessage : userMessage + this.retryNote(last)) + preToolNotes;
				this.snapshotRecorder.prompt(stepRef, agent.id(), "user", this.questionOf(message, agent.outputSchema()));
				Object answer = this.ask(spec, message, agent.outputSchema(), agent, modelOverride, media);
				this.checkRequiredTools(agent, succeededTools, answer);
				this.checkRequiredWrites(agent, input, writtenPaths, answer);
				if (trace != null && trace.safe() && reuseSlot.key.equals(this.reuseKeyOf(agent, modelOverride, trace, userMessage))) {
					this.answerReuse.save(agent.id(), reuseSlot.key, reuseSlot.occurrence, answer, trace.calls());
				}
				return answer;
			} catch (AgentContractException e) {
				last = e;
				Object salvaged = this.salvage(agent, input, modelOverride, engineRule, callLog, e, succeededTools, writtenPaths, stepRef);
				if (salvaged != null) {
					return salvaged;
				}
				if (e instanceof EmptyAnswerException && !emptyRetried && attempt == maxAttempts) {
					emptyRetried = true;
					maxAttempts++;
				}
				if (attempt < maxAttempts) {
					this.info("agent[" + agent.id() + "]의 답이 계약과 맞지 않아 다시 부릅니다(" + attempt + "/" + maxAttempts + "): " + e.getMessage());
				}
			} finally {
				if (tasks != null) {
					tasks.close();
				}
			}
		}
		if (maxAttempts > 1) {
			throw new AgentContractException(maxAttempts + "번 불렀지만 계약에 맞는 답을 받지 못했습니다. 마지막 사유: " + last.getMessage());
		}
		throw last;
	}

	/** 같은 입력의 답을 남길 자리(열쇠와 몇 번째 호출인지)입니다. */
	private static final class ReuseSlot {
		private final String key;
		private final int occurrence;

		private ReuseSlot(String key, int occurrence) {
			this.key = key;
			this.occurrence = occurrence;
		}
	}

	/** 다시 쓸 수 있는지 본 결과입니다. answer가 있으면 그 답을 쓰고, 없으면 slot에 이번 답을 남깁니다. */
	private static final class ReuseCheck {
		private Object answer;
		private ReuseSlot slot;
	}

	private String reuseKeyOf(AgentDefinition agent, String modelOverride, AnswerReuse.Trace trace, String userMessage) {
		String model = !StringUtil.isEmpty(modelOverride) ? modelOverride : this.agentRegistry.modelOf(agent);
		String provider = this.configProviders.resolve(agent.providerName());
		return AnswerReuse.keyOf(agent, provider + ":" + model, trace.systemPrompt, userMessage, trace.toolNames);
	}

	/**
	 * <pre>
	 * 같은 입력의 지난 답을 다시 쓸 수 있는지 봅니다(AnswerReuse).
	 * 실제와 같은 요청을 만들되(시스템 프롬프트, Tool 포장) LLM은 부르지 않고, 지난번에 부른 Tool을 같은 차례로 다시 실행합니다.
	 * 결과가 하나라도 다르면 쓰지 않습니다. 이때 다시 실행한 흔적(이미 읽은 범위, 호출 횟수)은 이 시험용 요청에만 남고,
	 * 실제로 LLM을 부를 때는 요청을 새로 만들므로 섞이지 않습니다.
	 * </pre>
	 */
	private ReuseCheck reuseCheck(String conversationId, String caller, AgentDefinition agent, Object input, String modelOverride, String engineRule, StepRef stepRef, ToolBudget budget, String userMessage) {
		ReuseCheck check = new ReuseCheck();
		AnswerReuse.Trace probe = new AnswerReuse.Trace(true);
		SubAgentTasks tasks = this.newTasks(agent);
		Set<String> succeededTools = ConcurrentHashMap.newKeySet();
		Set<String> writtenPaths = ConcurrentHashMap.newKeySet();
		try {
			this.buildSpec(conversationId, caller, agent, input, null, modelOverride, engineRule, tasks, stepRef, succeededTools, writtenPaths, null, budget, new StringBuilder(), probe);
			String key = this.reuseKeyOf(agent, modelOverride, probe, userMessage);
			int occurrence = this.answerReuse.nextOccurrence(stepRef, key);
			check.slot = new ReuseSlot(key, occurrence);
			AnswerReuse.Sample sample = this.answerReuse.load(agent.id(), key, occurrence);
			if (sample == null || sample.answer == null) {
				return check;
			}
			for (AnswerReuse.Call call : sample.calls) {
				ToolCallback callback = probe.callables.get(call.tool);
				if (callback == null) {
					return check;
				}
				String result;
				try {
					result = callback.call(call.args, probe.toolContext);
				} catch (RuntimeException e) {
					return check;
				}
				if (!AnswerReuse.sha256(result).equals(call.result)) {
					this.info("agent[" + agent.id() + "] 지난 답을 다시 쓰지 않습니다: " + call.tool + "의 결과가 지난번과 다릅니다.");
					return check;
				}
			}
			if (!probe.safe()) {
				return check;
			}
			this.checkRequiredTools(agent, succeededTools, sample.answer);
			this.checkRequiredWrites(agent, input, writtenPaths, sample.answer);
			this.info("agent[" + agent.id() + "] 입력과 Tool 결과(" + sample.calls.size() + "건)가 지난번(" + sample.at + ")과 같아 그 답을 다시 씁니다(LLM 부르지 않음).");
			this.snapshotRecorder.prompt(stepRef, agent.id(), "system", probe.systemPrompt);
			this.snapshotRecorder.prompt(stepRef, agent.id(), "reuse", "입력과 Tool 결과 " + sample.calls.size() + "건이 지난번(" + sample.at + ")과 같아 LLM을 부르지 않고 그 답을 다시 썼습니다.");
			check.answer = sample.answer;
			return check;
		} catch (AgentContractException e) {
			// 지난 답이 지금 계약에 맞지 않으면 새로 부른다
			return check;
		} finally {
			if (tasks != null) {
				tasks.close();
			}
		}
	}

	/**
	 * <pre>
	 * Agent를 한 번 부르되, 사용자 메시지에 이미지 같은 파일(media)을 함께 보냅니다. 대화 기억 없이 부릅니다.
	 * 이미지를 읽을 수 있는 모델이어야 합니다. 답과 재시도 규칙은 call()과 같습니다.
	 * </pre>
	 *
	 * @param agent  호출할 Agent의 정의
	 * @param caller 이 호출을 보낸 앱/서비스의 식별자
	 * @param input  Agent에게 넣을 값(Agent input 모양)
	 * @param media  함께 보낼 파일. null이나 빈 목록이면 글자만 보냅니다
	 */
	public Object callWithMedia(AgentDefinition agent, String caller, Object input, List<Media> media) {
		return this.call(agent, null, caller, input, null, null, null, null, media == null ? List.<Media>of() : media, null);
	}

	/** 다시 부를 때 붙이는 지난 답의 최대 글자 수입니다. 넘으면 앞부분만 붙입니다. */
	private static final int RETRY_ANSWER_MAX_CHARS = 20000;

	/**
	 * <pre>
	 * 다시 부를 때 사용자 메시지 끝에 붙일 안내를 만듭니다(엔진 규칙이라 Agent 파일에 적지 않습니다).
	 * 지난 시도가 실패한 이유와 지난 답을 함께 넘깁니다. 2026-11-20 실행 9294e45d: 설계 Agent가 첫 시도에서 조사를 마치고
	 * "확정한 반영 내용"까지 답에 적었는데, 두 번째 시도는 그 답을 모른 채 같은 조사를 처음부터 되풀이하다 또 한도를 다 썼습니다.
	 * </pre>
	 *
	 * @param failure 지난 시도의 실패
	 */
	private String retryNote(AgentContractException failure) {
		StringBuilder note = new StringBuilder();
		note.append("\n\n[지난 시도]\n");
		note.append("이 일은 한 번 시도했지만 다음 이유로 실패했습니다: ").append(failure.getMessage()).append("\n");
		String answer = failure.answer();
		if (!StringUtil.isEmpty(answer)) {
			if (answer.length() > RETRY_ANSWER_MAX_CHARS) {
				answer = answer.substring(0, RETRY_ANSWER_MAX_CHARS) + "\n...(뒷부분 생략)";
			}
			note.append("지난 시도의 마지막 답은 아래와 같습니다. 이미 조사하고 정한 내용은 다시 조사하지 말고, 이 내용을 바탕으로 남은 일(특히 결과 저장)부터 하십시오.\n");
			note.append("<<<지난 답\n").append(answer).append("\n지난 답>>>");
		}
		return note.toString();
	}

	/**
	 * <pre>
	 * Agent를 한 번 부르되, 답의 모양은 Agent가 아니라 엔진이 정한 스키마를 따르게 합니다.
	 * - SUPERVISOR step: {pass: boolean, reason: string}
	 * - ROUTER step: {route: string, reason: string}
	 * 넣는 값은 call()과 같이 Agent input 계약으로 검사합니다.
	 *
	 * extraTools/modelOverride 파라미터는 없습니다. Workflow의 step은 요청마다 값을 바꿔 부르는
	 * 기능(ChatController에서만 쓰는 기능입니다)을 쓰지 않기 때문입니다.
	 * </pre>
	 * @param agent     호출할 Agent의 정의
	 * @param conversationId 대화방 id. 이 대화방의 이전 대화를 기억해서 이어 갑니다. null이면 대화 기억 없이 부릅니다
	 * @param caller    이 호출을 보낸 앱/서비스의 식별자(tenant를 구분하는 값)
	 * @param input     Agent에게 넣을 값(Agent input 모양)
	 * @param schema    LLM의 답이 따라야 할 JSON Schema
	 * @param engineRule 엔진 규칙에 덧붙일 문구(EnginePrompt.SUPERVISOR / EnginePrompt.router()). 덧붙일 것이 없으면 null
	 * @param stepRef   이 호출을 보낸 Workflow 실행과 step(파일 기록용). Workflow 밖이면 null
	 * @throws AgentContractException input이나 LLM의 답이 계약과 맞지 않을 때
	 */
	public Object callForSchema(AgentDefinition agent, String conversationId, String caller, Object input, Map<String, Object> schema, String engineRule, StepRef stepRef) {
		String userMessage = this.toUserMessage(agent, input);
		SubAgentTasks tasks = this.newTasks(agent);
		Set<String> succeededTools = ConcurrentHashMap.newKeySet();
		Set<String> writtenPaths = ConcurrentHashMap.newKeySet();
		try {
			StringBuilder preToolNotes = new StringBuilder();
			ChatClient.ChatClientRequestSpec spec = this.buildSpec(conversationId, caller, agent, input, null, null, engineRule, tasks, stepRef, succeededTools, writtenPaths, null, null, preToolNotes);
			String message = userMessage + preToolNotes;
			this.snapshotRecorder.prompt(stepRef, agent.id(), "user", this.questionOf(message, schema));
			Object answer = this.ask(spec, message, schema, agent, null, List.<Media>of());
			this.checkRequiredTools(agent, succeededTools, answer);
			this.checkRequiredWrites(agent, input, writtenPaths, answer);
			return answer;
		} finally {
			if (tasks != null) {
				tasks.close();
			}
		}
	}

	/**
	 * <pre>
	 * 채팅 화면이 쓰는 스트리밍 방식의 LLM 호출 메서드입니다.
	 *
	 * 요청을 조립하는 과정은 call()과 완전히 같습니다. 차이는 응답을 받는 방식뿐인데, LLM이 답변을 다 만들
	 * 때까지 기다리지 않고 토큰(글자 조각)이 만들어지는 대로 바로바로 흘려보내 줍니다. 그래서 채팅
	 * 화면에서 답변이 타이핑되듯 실시간으로 나타나게 만들 때 이 메서드를 씁니다.
	 * 조각난 글자는 모양을 검사할 수 없으므로 output이 string인 Agent만 쓸 수 있습니다.
	 * </pre>
	 * @param agent         호출할 Agent의 정의
	 * @param conversationId 대화방 id. 이 대화방의 이전 대화를 기억해서 이어 갑니다. null이면 대화 기억 없이 부릅니다
	 * @param caller        이 호출을 보낸 앱/서비스의 식별자(tenant를 구분하는 값)
	 * @param input         Agent에게 넣을 값(Agent input 모양)
	 * @param extraTools    Agent 정의의 Tool에 이번 호출에서만 더 붙일 Tool 이름(addableToolNames() 가운데). null이나 빈 목록이면 Agent 정의 그대로
	 * @param modelOverride 이번 호출에서만 쓸 모델명을 강제로 지정하고 싶을 때 씀(null이면 Agent의 model을 쓰고, 그것도 없으면 provider 공통 기본 모델을 씀)
	 * @throws AgentContractException input이 Agent 계약과 맞지 않거나, Agent output이 string이 아닐 때
	 */
	public Flux<String> stream(AgentDefinition agent, String conversationId, String caller, Object input, List<String> extraTools, String modelOverride) {
		if (!JsonSchemaUtil.STRING.equals(JsonSchemaUtil.typeOf(agent.outputSchema()))) {
			throw new AgentContractException("agent[" + agent.id() + "]의 output이 string이 아니라서 스트리밍으로 부를 수 없습니다(POST /api/ai/chat을 쓰십시오).");
		}
		String userMessage = this.toUserMessage(agent, input);
		SubAgentTasks tasks = this.newTasks(agent);
		StringBuilder preToolNotes = new StringBuilder();
		ChatClient.ChatClientRequestSpec spec = this.buildSpec(conversationId, caller, agent, input, extraTools, modelOverride, null, tasks, null, null, null, null, null, preToolNotes);
		Flux<String> answer = spec.user(userMessage + preToolNotes).stream().content();
		if (tasks == null) {
			return answer;
		}
		// 스트림은 다 흘려보낸 뒤(또는 화면이 끊은 뒤)에 끝나므로, 그때 맡긴 일을 정리합니다.
		return answer.doFinally(new Consumer<SignalType>() {
			@Override
			public void accept(SignalType signal) {
				tasks.close();
			}
		});
	}

	/**
	 * <pre>
	 * 넣을 값을 Agent input 계약으로 검사하고, LLM에게 보낼 사용자 메시지(글자)로 바꿉니다.
	 * 글자는 그대로, 그 밖의 값(맵, 리스트 등)은 JSON 글자로 바꿉니다.
	 * </pre>
	 *
	 * @param agent 호출할 Agent의 정의
	 * @param input Agent에게 넣을 값
	 * @throws AgentContractException 값이 없거나 Agent input 모양이 아닐 때
	 */
	public String toUserMessage(AgentDefinition agent, Object input) {
		if (input == null || (input instanceof String text && StringUtil.isEmpty(text))) {
			throw new AgentContractException("agent[" + agent.id() + "]에 넣을 input이 비어 있습니다.");
		}
		List<String> problems = JsonSchemaUtil.validate(agent.inputSchema(), input);
		if (!problems.isEmpty()) {
			throw new AgentContractException("agent[" + agent.id() + "]의 input 모양이 맞지 않습니다: " + problems);
		}
		if (input instanceof Map<?, ?> map && !agent.hiddenInputs().isEmpty()) {
			Map<Object, Object> shown = new LinkedHashMap<Object, Object>(map);
			shown.keySet().removeAll(agent.hiddenInputs());
			return JsonSchemaUtil.toText(shown);
		}
		return JsonSchemaUtil.toText(input);
	}

	/**
	 * <pre>
	 * 조립된 요청으로 LLM을 부르고, 답을 스키마대로 읽어 돌려줍니다.
	 * - 스키마가 string이면: 답 원문을 그대로 씁니다(JSON으로 감싸지 않습니다. 긴 문서를 JSON 글자로 감싸면 이스케이프가 깨지기 쉽습니다).
	 * - 그 밖의 타입이면: 사용자 메시지 끝에 "이 스키마 모양의 JSON으로만 답하라"는 지시문을 붙이고, 답을 JSON으로 읽습니다.
	 * 어느 쪽이든 답이 스키마에 맞는지 검사합니다.
	 * </pre>
	 *
	 * @param spec        buildSpec()으로 조립한 요청입니다.
	 * @param userMessage LLM에게 보낼 사용자 메시지입니다.
	 * @param schema      답이 따라야 할 JSON Schema입니다.
	 * @throws AgentContractException 답이 스키마에 맞지 않을 때
	 */
	private Object ask(ChatClient.ChatClientRequestSpec spec, String userMessage, Map<String, Object> schema, AgentDefinition agent, String modelOverride, List<Media> media) {
		if (JsonSchemaUtil.STRING.equals(JsonSchemaUtil.typeOf(schema))) {
			String answer = this.textOf(this.withUser(spec, userMessage, media).call().chatResponse());
			if (answer == null) {
				throw new AgentContractException("LLM 응답이 비어 있습니다.");
			}
			List<String> problems = JsonSchemaUtil.validate(schema, answer);
			if (!problems.isEmpty()) {
				throw new AgentContractException("LLM 응답이 정해진 output 모양을 지키지 않았습니다: " + problems);
			}
			return answer;
		}
		
		String answer = "";
		String jsonSchema = JsonSchemaUtil.toPrettyJson(schema);
		
		ChatResponse response = this.withUser(spec, this.questionOf(userMessage, schema), media).call().chatResponse();
		answer = this.textOf(response);
		try {
			return this.convert(answer, schema);
		} catch (AgentContractException e) {
			if (StringUtil.isEmpty(answer) || this.isCutOff(response)) {
				throw e;
			}
			return this.reshape(agent, modelOverride, answer, schema, jsonSchema, e);
		}
	}

	/** 사용자 메시지를 붙입니다. 함께 보낼 파일이 있으면 메시지에 담습니다(글자는 틀 치환을 하지 않고 그대로 보냅니다). */
	private ChatClient.ChatClientRequestSpec withUser(ChatClient.ChatClientRequestSpec spec, String text, List<Media> media) {
		if (media.isEmpty()) {
			return spec.user(text);
		}
		return spec.messages(UserMessage.builder().text(text).media(media).build());
	}

	/**
	 * <pre>
	 * LLM에게 실제로 보내는 사용자 메시지입니다. 답이 글자가 아니면 뒤에 "이 스키마 모양의 JSON으로만 답하라"는 지시문이 붙습니다.
	 * 부를 때와 step 기록(trace)이 같은 글을 쓰도록 한곳에서 만듭니다.
	 * </pre>
	 *
	 * @param userMessage 처리할 데이터
	 * @param schema      답이 따라야 할 JSON Schema
	 */
	private String questionOf(String userMessage, Map<String, Object> schema) {
		if (JsonSchemaUtil.STRING.equals(JsonSchemaUtil.typeOf(schema))) {
			return userMessage;
		}
		StringBuilder question = new StringBuilder();
		question.append(userMessage).append("\n");
		question.append("-------------------------------------------------------------------------------").append("\n");
		question.append(RunawayRetryAdvisor.JSON_HEADER).append("\n");
		question.append("Do not include any explanations, markdown code blocks, or text outside the JSON.").append("\n");
		question.append("The JSON value must strictly follow this JSON Schema:").append("\n");
		question.append(JsonSchemaUtil.toPrettyJson(schema)).append("\n");
		return question.toString();
	}

	/** 출력 토큰 한도에 걸려 답이 중간에 끊겼는가. 끊긴 답을 옮기게 하면 나머지를 지어낼 수 있어서 구분합니다. */
	private boolean isCutOff(ChatResponse response) {
		if (response == null || response.getResult() == null || response.getResult().getMetadata() == null) {
			return false;
		}
		return "LENGTH".equalsIgnoreCase(response.getResult().getMetadata().getFinishReason());
	}

	/**
	 * <pre>
	 * 답에 계약에 맞는 JSON이 없을 때, 그 답을 JSON으로 옮기는 호출을 한 번 더 합니다.
	 *
	 * Agent를 다시 부르지 않고 답 글자만 넘깁니다. Tool을 붙이지 않으므로 앞서 고친 파일을 또 고치는 일이 없고,
	 * 판단도 다시 하지 않습니다. 답에 없는 내용은 만들지 말라고 하고, 옮긴 값도 계약 검사를 거칩니다.
	 * 그래도 안 되면 처음 실패 사유를 그대로 올립니다.
	 * </pre>
	 *
	 * @param agent         답을 낸 Agent입니다.
	 * @param modelOverride 이번 호출에서만 쓴 모델명입니다. 없으면 null입니다.
	 * @param answer        Agent의 답입니다.
	 * @param schema        답이 따라야 할 JSON Schema입니다.
	 * @param jsonSchema    schema를 글자로 적은 것입니다.
	 * @param failure       처음 실패 사유입니다.
	 * @return 계약에 맞는 값입니다.
	 * @throws AgentContractException 옮기지 못했을 때
	 */
	private Object reshape(AgentDefinition agent, String modelOverride, String answer, Map<String, Object> schema, String jsonSchema, AgentContractException failure) {
		this.info("agent[" + agent.id() + "]의 답에 계약에 맞는 JSON이 없어 형식 변환을 한 번 부릅니다: " + failure.getMessage());
		String model = !StringUtil.isEmpty(modelOverride) ? modelOverride : this.agentRegistry.modelOf(agent);
		String provider = this.configProviders.resolve(agent.providerName());
		ChatClient.ChatClientRequestSpec spec = this.configProviders.clientOf(provider).prompt().system(EnginePrompt.compose(EnginePrompt.RESHAPE, null));
		spec = this.gated(spec, provider, agent.id());
		ChatOptions.Builder<?> options = this.configChatClient.requestOptions(provider, model, "none", null, agent.timeoutSeconds());
		if (options != null) {
			spec = spec.options(options);
		}
		try {
			ChatClient.ChatClientRequestSpec request = spec.user("[JSON Schema]\n" + jsonSchema + "\n\n[답]\n" + answer);
			String reshaped = this.textOf(request.call().chatResponse());
			// JSON을 쓰다 만 채 정상 종료하는 일이 있어, 그때만 한 번 더 부릅니다(2026-12-11 실행 bf45cf01: 9토큰에서 끊김).
			if (isCutJson(reshaped)) {
				this.info("agent[" + agent.id() + "]의 형식 변환 결과가 JSON 중간에서 끊겨 한 번 더 부릅니다");
				reshaped = this.textOf(request.call().chatResponse());
			}
			return this.convert(reshaped, schema);
		} catch (RuntimeException e) {
			this.info("agent[" + agent.id() + "]의 답을 JSON으로 옮기지 못했습니다: " + e.getMessage());
			throw failure;
		}
	}

	/** 업무 지시(Agent 파일 본문에 input·output 값을 채운 것)에 항상 읽는 Skill을 붙인 글입니다. */
	private String taskPromptOf(AgentDefinition agent, Object input, StepRef stepRef) {
		return PromptText.render(agent.promptText(), input, agent.outputSchema()) + this.preloadedSkills(agent, input, stepRef);
	}

	/**
	 * <pre>
	 * Agent가 일을 마치지 못하고 실패했을 때(같은 호출 되풀이로 중단, 답이 JSON이 아님), 지금까지 부른 Tool 기록만으로 답을 만들어 봅니다.
	 *
	 * execution.salvage가 true인 Agent에만 합니다. Tool은 붙이지 않고 한 번만 부릅니다. 기록에 없는 것은 지어내지 말고 '확인 못 함'으로
	 * 답하게 합니다(EnginePrompt.SALVAGE). 만든 답도 계약 검사와 requiredTools 검사를 거칩니다.
	 * 만들지 못하면 null을 돌려주고, 부른 쪽은 원래 실패를 그대로 처리합니다.
	 * </pre>
	 *
	 * @param agent          실패한 Agent
	 * @param input          그 Agent에 넣은 값
	 * @param modelOverride  이번 호출에서만 쓴 모델명. 없으면 null
	 * @param engineRule     엔진 규칙에 덧붙일 문구. 없으면 null
	 * @param callLog        그 호출의 Tool 기록
	 * @param failure        실패 사유
	 * @param succeededTools 성공한 Tool 이름(requiredTools 검사용)
	 * @param writtenPaths   쓴 파일 경로(requiredWrites 검사용)
	 * @return 만든 답. 만들지 못했으면 null
	 */
	private Object salvage(AgentDefinition agent, Object input, String modelOverride, String engineRule, ToolCallLog callLog, AgentContractException failure, Set<String> succeededTools, Set<String> writtenPaths, StepRef stepRef) {
		if (!agent.salvage() || callLog == null || callLog.isEmpty()) {
			return null;
		}
		this.info("agent[" + agent.id() + "]가 중단돼 Tool 기록 " + callLog.size() + "건으로 답을 만들어 봅니다: " + failure.getMessage());
		try {
			String model = !StringUtil.isEmpty(modelOverride) ? modelOverride : this.agentRegistry.modelOf(agent);
			String provider = this.configProviders.resolve(agent.providerName());
			String system = EnginePrompt.compose(StringUtil.isEmpty(engineRule) ? EnginePrompt.SALVAGE : engineRule + "\n" + EnginePrompt.SALVAGE, this.taskPromptOf(agent, input, stepRef));
			ChatClient.ChatClientRequestSpec spec = this.configProviders.clientOf(provider).prompt().system(system);
			spec = this.gated(spec, provider, agent.id());
			ChatOptions.Builder<?> options = this.configChatClient.requestOptions(provider, model, agent.reasoningLevel(), agent.temperature(), agent.timeoutSeconds(), agent.maxTokens());
			if (options != null) {
				spec = spec.options(options);
			}
			String message = this.toUserMessage(agent, input) + "\n\n[중단된 이유]\n" + failure.getMessage() + "\n\n[Tool 호출 기록]\n" + callLog.digest();
			Object answer = this.ask(spec, message, agent.outputSchema(), agent, modelOverride, List.<Media>of());
			this.checkRequiredTools(agent, succeededTools, answer);
			this.checkRequiredWrites(agent, input, writtenPaths, answer);
			this.info("agent[" + agent.id() + "]의 중단된 답을 Tool 기록으로 만들었습니다");
			return answer;
		} catch (RuntimeException e) {
			this.info("agent[" + agent.id() + "]의 중단된 답을 Tool 기록으로 만들지 못했습니다: " + e.getMessage());
			return null;
		}
	}

	/** 중괄호로 시작했는데 닫히지 않고 끝난 글인가 */
	static boolean isCutJson(String text) {
		if (text == null) {
			return false;
		}
		String trimmed = text.strip();
		return trimmed.startsWith("{") && !trimmed.endsWith("}");
	}

	/**
	 * <pre>
	 * LLM 응답에서 답 글자를 꺼냅니다. 응답이 없으면 null입니다.
	 *
	 * 답이 비어 있는데 끝난 이유가 LENGTH(출력 토큰 한도)면, 그 사실을 알리는 예외를 던집니다.
	 * 추론(reasoning)을 하는 모델은 추론에 쓴 토큰도 max-tokens에 들어가서, 추론이 길어지면 답을 한 글자도 쓰지 못하고
	 * 끝납니다. 이때 그냥 넘어가면 "응답이 비어 있다 / JSON이 아니다"로만 보여서 원인을 알 수 없습니다.
	 *
	 * 끝난 이유가 toolCallLimitExceeded면 Spring AI가 Tool 호출 한도에서 되풀이를 끊은 것입니다. 이때 답 자리에는
	 * 모델의 답이 아니라 "Tool call limit exceeded ..."라는 안내 문구가 들어 있습니다. 그대로 돌려주면 그 문구가
	 * Agent의 답인 것처럼 다음 step으로 넘어가므로, 여기서 실패로 바꿉니다.
	 * </pre>
	 *
	 * @param response LLM 응답입니다.
	 * @throws AgentContractException 출력 토큰 한도에 걸려 답이 비었거나, Tool 호출 한도에 걸려 답을 받지 못했을 때
	 */
	private String textOf(ChatResponse response) {
		if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
			return null;
		}
		String text = response.getResult().getOutput().getText();
		String finishReason = response.getResult().getMetadata() == null ? null : response.getResult().getMetadata().getFinishReason();
		if (ToolCallLimitExceededException.FINISH_REASON.equals(finishReason)) {
			throw new AgentContractException("LLM이 답을 내지 않고 Tool만 계속 불러서 Tool 호출 한도(spring.ai.tools.limits)에 걸렸습니다: " + text
				+ " / 같은 조회를 되풀이하지 않도록 Agent의 prompt를 고치거나, 정말 많이 불러야 하는 일이면 한도를 올리십시오.");
		}
		if (StringUtil.isEmpty(text) && "LENGTH".equalsIgnoreCase(finishReason)) {
			String usedTokens = "";
			if (response.getMetadata() != null && response.getMetadata().getUsage() != null) {
				// 이 숫자는 Tool을 부르느라 오간 호출까지 모두 더한 값입니다(마지막 호출 하나의 값이 아닙니다).
				usedTokens = ", Tool 호출을 포함한 누적 출력 " + response.getMetadata().getUsage().getCompletionTokens() + "토큰";
			}
			throw new AgentContractException("LLM이 답을 쓰기 전에 출력 토큰 한도(max-tokens)를 다 썼습니다(finishReason=LENGTH" + usedTokens + "). "
				+ "추론이 길어져서 생기는 일입니다. max-tokens를 올리거나, Agent가 긴 계산(줄 세기 등)이나 긴 고민을 머릿속으로 하지 않도록 Tool과 prompt를 고치십시오.");
		}
		if (text != null && StringUtil.isEmpty(text.strip())) {
			// 답도 Tool 호출도 없이 끝났습니다. Tool 호출을 추론 글에 써 버린 경우가 많아서, 추론 글의 끝을 함께 남깁니다.
			throw new EmptyAnswerException("모델이 빈 답을 냈습니다(finishReason=" + finishReason + "). Tool 호출을 실제 호출 대신 추론 글에 쓰고 멈춘 경우가 많습니다."
				+ this.reasoningTail(response));
		}
		return text;
	}

	/** 빈 답 사유에 붙일 추론 글 끝부분의 최대 글자 수입니다. */
	private static final int REASONING_TAIL_CHARS = 300;

	/** 응답의 추론 글(reasoningContent) 끝부분을 " 추론 글 끝: …" 모양으로 돌려줍니다. 없으면 빈 글자입니다. */
	private String reasoningTail(ChatResponse response) {
		Object reasoning = response.getResult().getOutput().getMetadata() == null ? null : response.getResult().getOutput().getMetadata().get("reasoningContent");
		if (reasoning == null || StringUtil.isEmpty(reasoning.toString().strip())) {
			return "";
		}
		String value = reasoning.toString().strip();
		if (value.length() > REASONING_TAIL_CHARS) {
			value = "…" + value.substring(value.length() - REASONING_TAIL_CHARS);
		}
		return " 추론 글 끝: " + value;
	}

	/**
	 * 답을 JSON으로 읽고 계약을 검사합니다. 답 전체가 계약에 맞지 않으면 답 안에서 맞는 JSON을 찾습니다(JsonAnswer).
	 */
	private Object convert(String answer, Map<String, Object> schema) {
		String text = JsonAnswer.fixQuotes(answer);
		String json = text == null ? "" : text.strip();
		Matcher fence = CODE_FENCE.matcher(json);
		if (fence.matches()) {
			json = fence.group(1).strip();
		}
		Object value;
		try {
			value = OBJECT_MAPPER.readValue(json, Object.class);
		} catch (Exception e) {
			Object found = JsonAnswer.find(text, schema);
			if (found != null) {
				return found;
			}
			throw new AgentContractException("LLM 응답이 JSON이 아닙니다: " + answer);
		}
		List<String> problems = JsonSchemaUtil.validate(schema, value);
		if (!problems.isEmpty()) {
			throw new AgentContractException("LLM 응답이 정해진 output 모양을 지키지 않았습니다: " + problems + " / 응답=" + text);
		}
		return value;
	}

	/**
	 * <pre>
	 * 위의 call()/callForSchema()/stream() 메서드가 공통으로 쓰는, "LLM에게 보낼 요청을
	 * 하나씩 조립하는" 메서드입니다. 세션 유지 → 시스템 프롬프트 → Tool/Sub Agent → 모델 지정 → Advisor 순서로
	 * 차례차례 설정을 붙여서 최종 요청 스펙(ChatClientRequestSpec)을 만들어 돌려줍니다.
	 * </pre>
	 *
	 * @param conversationId 대화방 id. 이 대화방의 이전 대화를 기억해서 이어 갑니다. null이면 대화 기억 없이 부릅니다
	 * @param caller        이 호출을 보낸 앱/서비스의 식별자(tenant를 구분하는 값)
	 * @param agent         호출할 Agent의 정의
	 * @param input         Agent에게 넣을 값(프롬프트의 ${input…} 자리를 채웁니다)
	 * @param extraTools    Agent 정의의 Tool에 이번 호출에서만 더 붙일 Tool 이름(addableToolNames() 가운데). null이나 빈 목록이면 Agent 정의 그대로
	 * @param modelOverride 이번 호출에서만 쓸 모델명을 강제로 지정하고 싶을 때 씀(null이면 Agent의 model을 쓰고, 그것도 없으면 provider 공통 기본 모델을 씀)
	 * @param engineRule    엔진 규칙에 덧붙일 문구. 덧붙일 것이 없으면 null
	 * @param tasks         백그라운드로 맡긴 Sub Agent 일을 들고 있을 곳(newTasks()). 백그라운드를 쓰지 않는 Agent면 null
	 * @param stepRef       이 호출을 보낸 Workflow 실행과 step. ToolContext에 실어 Tool까지 넘깁니다. Workflow 밖이면 null
	 * @param succeededTools 성공한 Tool 이름을 적어 둘 곳(execution.requiredTools 확인용). 확인하지 않으면 null
	 * @param writtenPaths  성공한 Tool이 쓴 파일 경로를 적어 둘 곳(execution.requiredWrites 확인용). 확인하지 않으면 null
	 * @param callLog       부른 Tool과 결과를 적어 둘 곳(execution.salvage용). 남기지 않으면 null
	 * @param budget        step이 정한 Tool 호출 한도와 사용 결과를 담을 곳. 없으면 null(Agent 정의의 한도)
	 * @param preToolNotes  엔진이 미리 부른 Tool의 결과를 적어 줄 곳. 부른 쪽이 사용자 메시지 끝에 붙입니다
	 */
	private ChatClient.ChatClientRequestSpec buildSpec(String conversationId, String caller, AgentDefinition agent, Object input, List<String> extraTools, String modelOverride, String engineRule, SubAgentTasks tasks, StepRef stepRef, Set<String> succeededTools, Set<String> writtenPaths, ToolCallLog callLog, ToolBudget budget, StringBuilder preToolNotes) {
		return this.buildSpec(conversationId, caller, agent, input, extraTools, modelOverride, engineRule, tasks, stepRef, succeededTools, writtenPaths, callLog, budget, preToolNotes, null);
	}

	/**
	 * buildSpec()과 같되, 같은 입력의 답을 다시 쓰려고 Tool 호출을 trace에 적습니다(AnswerReuse). trace가 null이면 적지 않습니다.
	 * trace가 시험 삼아 만든 것(probe)이면 보낸 글과 호출 지표를 남기지 않습니다. 실제로 LLM을 부르지 않기 때문입니다.
	 */
	private ChatClient.ChatClientRequestSpec buildSpec(String conversationId, String caller, AgentDefinition agent, Object input, List<String> extraTools, String modelOverride, String engineRule, SubAgentTasks tasks, StepRef stepRef, Set<String> succeededTools, Set<String> writtenPaths, ToolCallLog callLog, ToolBudget budget, StringBuilder preToolNotes, AnswerReuse.Trace trace) {

		String model = !StringUtil.isEmpty(modelOverride) ? modelOverride : this.agentRegistry.modelOf(agent);
		
		ExecContext.getInstance().put("AgentDefinition", agent);
		/************************************************************************
		1. 요청 스펙을 만들기 시작합니다.
		************************************************************************/
		String provider = this.configProviders.resolve(agent.providerName());
		ChatClient.ChatClientRequestSpec spec = this.configProviders.clientOf(provider).prompt();

		/************************************************************************
		2. 대화방 id(conversationId)가 있으면, 그 대화방의 이전 대화를 기억하는 Advisor를 붙입니다.
			- 채팅 API는 항상 세션 id를 넘기므로 대화가 이어집니다.
			- Workflow step은 memory: true인 step만 sessionId:stepId를 넘기고, 나머지는 null을 넘깁니다.
			  그래서 기본적으로는 이전 대화를 보지 않고 input만 보고 답합니다(앞 step의 지시나 출력 형식이 섞이지 않게).
			- MessageChatMemoryAdvisor는 부르기 전에 Redis(RedisChatMemoryRepository)에서 그 대화방의 최근 대화를
			  꺼내 요청 앞에 붙이고, 부른 뒤에는 이번 질문과 답을 저장합니다.
			- 이 Advisor를 ChatClient 기본 Advisor(ConfigChatClient)에 두지 않는 이유: 기본 Advisor는 호출마다 뺄 수가 없고,
			  대화방 id 없이 부르면 "conversationId cannot be null"로 실패하기 때문입니다. 필요할 때만 여기서 붙입니다.
		************************************************************************/
		if (!StringUtil.isEmpty(conversationId)) {
			spec = spec.advisors(
				new Consumer<ChatClient.AdvisorSpec>(){
					@Override
					public void accept(ChatClient.AdvisorSpec a) {
						a.advisors(MessageChatMemoryAdvisor.builder(AgentExecutor.this.chatMemory).build());
						// MessageChatMemoryAdvisor가 findByConversationId(conversationId)를 호출할 때 쓸 값입니다.
						a.param(ChatMemory.CONVERSATION_ID, conversationId);
					}
				}
			);
		}

		/************************************************************************
		3. 시스템 프롬프트를 적용합니다.
			- 순서는 "엔진 규칙(공통 + engineRule) → 업무 지시(Agent prompt)"입니다(EnginePrompt.compose()).
			  엔진 규칙은 변수 치환을 거치지 않습니다. 변수는 Agent prompt에서만 채운 뒤 뒤에 이어 붙입니다.
			- AgentDefinition.promptText()(Agent 파일의 본문)가 업무 지시입니다. 그 안의 ${input.필드} 자리는
			  이 Agent가 받은 input 값으로, ${output.필드} 자리는 그 필드 이름으로 채웁니다(PromptText.render()).
			  없는 값은 빈 글자가 됩니다(${input.필드:기본값}이면 기본값).
			- 이번에 처리할 데이터(input)는 사용자 메시지로도 함께 들어갑니다.
		************************************************************************/
		//   시스템 프롬프트는 4번에서 Tool 호출 한도를 정한 뒤에 붙입니다. Tool이 붙으면 그 한도를 엔진 규칙에 한 줄로 알리기 때문입니다.
		String taskPrompt = this.taskPromptOf(agent, input, stepRef);

		/************************************************************************
		4. Tool, Skill, Sub Agent를 붙입니다.
			- Tool: Agent의 tools에 적힌 이름 중, caller 화이트리스트(dstone.ai.tool.allowed-by-caller)도 통과한 것만 붙습니다.
			  tools가 비어 있으면 붙지 않습니다. caller 화이트리스트 설정이 아예 없으면 그쪽은 전부 통과입니다.
			- Skill: Agent의 skills.allowed에 적힌 Skill을 Skill Tool 하나로 붙입니다(SkillTool).
			- Sub Agent: Agent의 subAgents에 적힌 Agent를 Tool처럼 붙입니다(subAgentCallbacks() 참고).
			- 채팅 요청이 Tool을 더 고르면(extraTools) Agent 정의의 Tool에 더해 붙습니다. Agent 정의의 Tool은 빠지지 않습니다.
			  더 붙는 것은 caller 화이트리스트를 통과했고 Agent에 없는 Tool뿐입니다(addableTools()).
			  Skill과 Sub Agent는 고르지 않습니다(둘 다 Agent 정의의 일부입니다).
			- 올린 문서(개발 가이드 등)를 찾는 것도 Tool입니다(KnowledgeDocTool의 knowledgeListDocs / knowledgeSearchDocs / knowledgeGetChunks).
			  엔진이 질문마다 미리 찾아 붙이지 않고, LLM이 필요할 때 범위(묶음, 문서)를 정해 부릅니다.
			- toolContext라는 값에 caller와, Workflow step에서 부른 것이면 실행 id·step id(StepRef)를 함께 실어 보냅니다.
			  실행 id·step id는 파일 Tool이 어떤 파일을 읽고 썼는지 step별로 기록하는 데 씁니다(WorkFlowFileRecorder).
			  caller는 caller(이 호출을 보낸 앱)를 알아야 하는 Tool이
			  ToolContext 파라미터로 그 값을 받아볼 수 있게 하기 위해서입니다(지금 그런 Tool은 없지만 길은 열어 둡니다).
			  caller 값이 없더라도(null이더라도) 이 toolContext 맵 자체에는 반드시 키가 하나 채워져 있어야 합니다
			  (값은 빈 문자열로 넣습니다) - Spring AI의 MethodToolCallback.validateToolContextSupport()가, @Tool 메서드에
			  ToolContext 파라미터가 선언되어 있는데 toolContext가 null이거나 완전히 빈 Map이면("ToolContext is
			  required by the method as an argument"라는) IllegalArgumentException을 던지기 때문입니다.
			  Map.of()처럼 엔트리가 0개인 Map도 "빈 Map"으로 취급되므로, caller가 null인 경우에도 엔트리를
			  최소 1개는 넣어 둡니다.
			- Tool과 Skill에는 호출 횟수 한도를 씌웁니다(budgeted() 참고). 둘이 횟수 하나를 함께 씁니다.
			- 이번 호출에서 이미 읽은 파일 범위를 또 읽으면 Tool을 실행하지 않고 안내만 돌려줍니다(RereadGuardCallback).
			  이미 받은 Skill을 또 불러도 본문 대신 안내만 돌려줍니다(SkillTool). 둘 다 dstone.ai.agent.tool.reread-guard가 false면 끕니다.
			- 같은 Tool을 같은 인자로 연달아 불러 결과까지 똑같으면, 3번째부터 결과 대신 안내를 주고 5번째에 이 호출을 "반복 호출"로
			  끝냅니다(RepeatCallGuardCallback. 횟수는 dstone.ai.agent.tool.repeat-guard.notice-at / fail-at).
			  기다리는 용도의 Tool(@RepeatableTool, MCP 정의의 repeatableTools)과 Sub Agent는 세지 않습니다.
			- Tool이나 Sub Agent가 하나라도 붙으면, 쌓인 Tool 결과가 너무 커졌을 때 오래된 것부터 줄이는 Advisor도 함께 붙입니다
			  (ToolResultCompactionAdvisor. dstone.ai.agent.tool.keep-result-chars가 0이면 붙이지 않습니다).
			- 앞 라운드 답에 붙은 추론 글(reasoning)은 다음 라운드에 다시 보내지 않습니다. 답 글 없이 Tool만 부른 긴 생각은 끝부분만 남깁니다
			  (ReasoningStripAdvisor. dstone.ai.agent.keep-reasoning이 true면 붙이지 않습니다).
			- 출력 한도에 걸려 답도 Tool 호출도 없이 끝난 라운드는 같은 대화로 한 번 다시 부릅니다
			  (RunawayRetryAdvisor. dstone.ai.agent.runaway-retry가 false면 붙이지 않습니다).
		************************************************************************/
		List<ToolCallback> tools = new ArrayList<>(this.availableTools(agent, caller));
		if (extraTools != null && !extraTools.isEmpty()) {
			for (ToolCallback callback : this.addableTools(agent, caller)) {
				if (extraTools.contains(callback.getToolDefinition().name())) {
					tools.add(callback);
				}
			}
		}
		// 이 호출에서 이미 읽은 파일 범위와 받은 Skill을 적어 둘 장부입니다.
		// 같은 범위를 또 읽으면 Tool을 실행하지 않고(RereadGuardCallback), 같은 Skill을 또 부르면 본문 대신 안내만 줍니다(SkillTool).
		ReadHistory readHistory = this.environment.getProperty(Constants.Agent.TOOL_REREAD_GUARD, Boolean.class, Boolean.TRUE).booleanValue() ? new ReadHistory() : null;
		ToolCallback skillTool = SkillTool.build(agent.id(), SkillRegistry.filter(this.skillsOf(agent, input, stepRef), false), readHistory);
		if (skillTool != null) {
			tools.add(this.configTool.limited(skillTool));
		}
		// 같은 Tool을 같은 인자로 연달아 불러 결과까지 같은지 세는 장부입니다(RepeatCallGuardCallback). Tool과 Sub Agent가 함께 씁니다.
		RepeatCallGuardCallback.Tracker repeatTracker = new RepeatCallGuardCallback.Tracker(callLog);
		// Tool 호출 횟수 장부입니다. 횟수를 세는 Tool들(ToolCallBudgetCallback)과, 한도를 다 쓴 뒤의 응답을 끝내는 RedundantToolCallAdvisor가 함께 봅니다.
		// step이 한도를 정했으면(AGENT step의 maxToolCalls) 그 값을 씁니다. 이번 시도의 장부는 ToolBudget에 적어 두어 한도를 다 썼는지 돌려줍니다.
		int maxCalls = budget != null && budget.limit() != null && budget.limit().intValue() > 0 ? budget.limit().intValue() : this.maxToolCalls(agent);
		AtomicInteger usedCalls = new AtomicInteger();
		if (budget != null) {
			budget.track(usedCalls, maxCalls);
		}
		GuardCounter guardCounter = new GuardCounter(this.executionMetrics, stepRef, agent.id());
		// 써도 되는 곳(execution.writeScope)을 이번 input으로 풉니다. 적지 않은 Agent는 null이라 막지 않습니다.
		WriteScope writeScope = WriteScope.of(agent.writeScope(), input);
		AtomicInteger scopeRefusals = new AtomicInteger();
		List<ToolCallback> budgetedTools = this.budgeted(agent, tools, succeededTools, writtenPaths, readHistory, repeatTracker, usedCalls, maxCalls, guardCounter, writeScope, scopeRefusals);
		Set<String> budgetedNames = new HashSet<String>();
		for (ToolCallback budgetedTool : budgetedTools) {
			budgetedNames.add(budgetedTool.getToolDefinition().name());
		}
		// LLM을 부르기 전에 엔진이 대신 부를 Tool(execution.preTools)을 여기서 부릅니다. Agent가 부른 것과 같은 포장(횟수, 순서 막음, 로그, 파일 기록)을 거칩니다.
		if (!agent.preTools().isEmpty()) {
			Map<String, ToolCallback> callable = new LinkedHashMap<String, ToolCallback>();
			for (ToolCallback budgetedTool : budgetedTools) {
				callable.put(budgetedTool.getToolDefinition().name(), budgetedTool);
			}
			for (AgentDefinition.PreTool preTool : agent.preTools()) {
				if (!preTool.shownToAgent() && !callable.containsKey(preTool.tool())) {
					List<ToolCallback> hidden = this.configTool.toolCallbacks(caller, List.of(preTool.tool()));
					for (ToolCallback wrapped : this.budgeted(agent, hidden, succeededTools, writtenPaths, readHistory, repeatTracker, usedCalls, maxCalls, guardCounter, writeScope, scopeRefusals)) {
						callable.put(wrapped.getToolDefinition().name(), wrapped);
					}
				}
			}
			preToolNotes.append(this.runPreTools(agent, input, callable, new ToolContext(StepRef.toolContextOf(caller, stepRef))));
		}
		if (trace != null) {
			// 가장 바깥에서 감싸 모델이 본 결과 그대로 적습니다. 다시 실행할 때도 이 포장을 거칩니다
			List<ToolCallback> recorded = new ArrayList<ToolCallback>();
			for (ToolCallback budgetedTool : budgetedTools) {
				String name = budgetedTool.getToolDefinition().name();
				ToolCallback wrapped = new AnswerReuse.RecordingCallback(budgetedTool, trace, this.answerReuse.readOnly(name));
				recorded.add(wrapped);
				trace.callables.put(name, wrapped);
				trace.toolNames.add(name);
			}
			budgetedTools = recorded;
			trace.toolContext = new ToolContext(StepRef.toolContextOf(caller, stepRef));
		}
		List<ToolCallback> callbacks = new ArrayList<>(budgetedTools);
		for (ToolCallback subAgentCallback : this.subAgentCallbacks(agent, caller, tasks, stepRef)) {
			// Sub Agent와 TaskOutput은 세지 않습니다. 다만 사이에 불렸으면 "연달아"가 끊기도록 셈을 처음부터 다시 하게 감쌉니다.
			callbacks.add(new RepeatCallGuardCallback(subAgentCallback, repeatTracker, agent.id(), true, 0, 0));
		}
		// 3번의 시스템 프롬프트를 여기서 붙입니다. 횟수를 세는 Tool이 하나라도 있으면 그 한도를 엔진 규칙에 알립니다(EnginePrompt.toolBudget()).
		String rule = budgetedTools.isEmpty() ? engineRule : EnginePrompt.join(engineRule, EnginePrompt.toolBudget(maxCalls));
		String systemPrompt = EnginePrompt.compose(rule, taskPrompt);
		if (trace != null) {
			trace.systemPrompt = systemPrompt;
		}
		if (trace == null || !trace.probe) {
			this.snapshotRecorder.prompt(stepRef, agent.id(), "system", systemPrompt);
		}
		spec = spec.system(systemPrompt);

		if (!callbacks.isEmpty()) {
			spec = spec.toolCallbacks(callbacks);
			spec = spec.toolContext(StepRef.toolContextOf(caller, stepRef));
			int keepChars = this.intProperty(Constants.Agent.TOOL_KEEP_RESULT_CHARS, Constants.Agent.DEFAULT_TOOL_KEEP_RESULT_CHARS);
			if (keepChars > 0) {
				spec = spec.advisors(new ToolResultCompactionAdvisor(agent.id(), keepChars, readHistory));
			}
			if (this.environment.getProperty(Constants.Agent.TOOL_SNAPSHOT_ENABLED, Boolean.class, Boolean.TRUE).booleanValue()) {
				spec = spec.advisors(new SnapshotTrimAdvisor(
					this.environment.getProperty(Constants.Agent.TOOL_SNAPSHOT_TOOLS, Constants.Agent.DEFAULT_TOOL_SNAPSHOT_TOOLS)
					, this.environment.getProperty(Constants.Agent.TOOL_SNAPSHOT_SECTION_START, Constants.Agent.DEFAULT_TOOL_SNAPSHOT_SECTION_START)
					, this.environment.getProperty(Constants.Agent.TOOL_SNAPSHOT_SECTION_END, Constants.Agent.DEFAULT_TOOL_SNAPSHOT_SECTION_END)
					, this.intProperty(Constants.Agent.TOOL_SNAPSHOT_KEEP, Constants.Agent.DEFAULT_TOOL_SNAPSHOT_KEEP)
					, this.intProperty(Constants.Agent.TOOL_SNAPSHOT_MIN_CHARS, Constants.Agent.DEFAULT_TOOL_SNAPSHOT_MIN_CHARS)));
			}
		}

		// 앞 라운드 답에 붙은 추론 글은 긴 것의 끝부분만 남기고 다음 라운드에 다시 보내지 않습니다(ReasoningStripAdvisor). 대화 기억에서 온 앞 답에도 적용됩니다.
		if (!this.environment.getProperty(Constants.Agent.KEEP_REASONING, Boolean.class, Boolean.FALSE).booleanValue()) {
			spec = spec.advisors(new ReasoningStripAdvisor(agent.id(), this.carryReasoningChars(agent)));
		}

		// 일을 마치고 최종 답을 본문에 쓰면서 또 불러도 달라질 것이 없는 Tool(이미 받은 Skill, 같은 결과가 이미 두 번 나온 같은 호출)을 덧붙인 응답은
		// 그 자리에서 끝냅니다(RedundantToolCallAdvisor). Tool 호출이 하나라도 있어야 의미가 있습니다.
		if (!callbacks.isEmpty()
			&& this.environment.getProperty(Constants.Agent.REDUNDANT_TOOL_END, Boolean.class, Boolean.TRUE).booleanValue()) {
			spec = spec.advisors(new RedundantToolCallAdvisor(agent.id(), readHistory, repeatTracker).counter(guardCounter).budget(usedCalls, maxCalls, budgetedNames));
		}

		// 같은 생각을 되풀이하다 출력 한도에 걸려 답도 Tool 호출도 없이 끝난 라운드는, 대화를 그대로 두고 한 번 다시 부릅니다(RunawayRetryAdvisor).
		if (this.environment.getProperty(Constants.Agent.RUNAWAY_RETRY, Boolean.class, Boolean.TRUE).booleanValue()) {
			spec = spec.advisors(new RunawayRetryAdvisor(agent.id(), this.softMaxTokens(agent, provider)).counter(guardCounter));
		}

		// LLM 호출 횟수, Tool별 호출 횟수, 토큰을 로그에 남깁니다(Tool이 없어도 붙입니다).
		// 지표에 적는 모델 이름입니다. Agent나 호출이 모델을 정하지 않았으면 provider의 기본 모델을 쓴다는 뜻으로 provider 이름을 적습니다.
		String metricModel = model != null ? model : provider + ":(기본)";
		if (trace == null || !trace.probe) {
			this.executionMetrics.call(stepRef, agent.id(), metricModel);
		}
		spec = spec.advisors(new AgentCallStatsAdvisor(agent.id(), this.executionMetrics, stepRef, metricModel));

		// LLM 요청 한 번마다 provider별 동시 요청 수를 묶고, 429를 받으면 쉬었다가 다시 보냅니다(LlmCallGate).
		spec = this.gated(spec, provider, agent.id());

		/************************************************************************
		5. 모델(model)을 원하는 것으로 지정합니다.
			- modelOverride가 있으면 그 값을, 없으면 Agent의 model.name(AgentRegistry.modelOf())을,
			  그것도 없으면 spring.ai.{provider}.chat.options.model에 설정된 공통 기본 모델을 그대로 씁니다.
			- 이 모델명은 이 Agent가 쓰는 provider(model.provider, 없으면 spring.ai.model.chat)의 것이어야 합니다.
			  다른 provider가 쓰는 모델명을 넣으면, 지금 이 호출 시점에 그 provider의 API가 오류를
			  돌려줍니다(앱이 시작될 때는 이 값이 맞는지 미리 검사해 주지 않습니다).
			- Agent에 model.reasoning(추론 세기), model.temperature, model.maxTokens, execution.timeoutSeconds가 적혀 있으면 그것도 여기서 함께 실립니다.
			  적혀 있지 않으면 모델과 provider 설정의 기본 동작 그대로입니다.
			- provider가 openai면 응답 대기 시간(spring.ai.openai.timeout)도 여기서 함께 실립니다.
			  설정만으로는 적용되지 않아서 호출마다 넣어야 합니다(ConfigChatClient.requestOptions() 설명 참고).
		************************************************************************/
		ChatOptions.Builder<?> requestOptions = this.configChatClient.requestOptions(provider, model, agent.reasoningLevel(), agent.temperature(), agent.timeoutSeconds(), agent.maxTokens());
		if (requestOptions != null) {
			spec = spec.options(requestOptions);
		}

		/************************************************************************
		6. 추가 Advisor를 붙일 자리입니다.
			- 앞서 세션 ID를 건 것과 같은 방식으로, caller 값을 Advisor가 읽을 수 있게 전달해 둔
			  자리입니다. 다만 지금은 이 값을 실제로 읽어서 쓰는 Advisor가 아직 없습니다.
		************************************************************************/
		if (caller != null) {
			spec = spec.advisors(
			    new Consumer<ChatClient.AdvisorSpec>() {
			        @Override
			        public void accept(ChatClient.AdvisorSpec a) {
			        	// 앞으로 caller 값을 활용하는 Advisor가 추가되면, 여기서 등록하고 caller 값을 넘겨주면 됩니다.
			            // a.advisors(new Advisor1(), new Advisor2(), ...);
			            // a.param(Constants.Security.Caller.ADVISOR_CONTEXT_KEY, caller);
			        }
			    }
			);
		}
		
		return spec;
	}

	/**
	 * <pre>
	 * execution.preTools를 적은 순서대로 부르고, 사용자 메시지 끝에 붙일 글을 만듭니다.
	 * Tool이 실패해도 Agent는 그대로 부릅니다. 실패한 결과가 글에 보이므로 Agent가 다시 부를 수 있습니다.
	 * </pre>
	 *
	 * @param agent    호출할 Agent의 정의
	 * @param input    이번 호출에 넣은 값(with의 ${input…}을 채웁니다)
	 * @param callable Tool 이름 → 부를 수 있게 포장한 Tool
	 * @param context  Agent의 Tool 호출에 싣는 것과 같은 ToolContext
	 */
	private String runPreTools(AgentDefinition agent, Object input, Map<String, ToolCallback> callable, ToolContext context) {
		int maxChars = this.intProperty(Constants.Agent.PRE_TOOLS_MAX_CHARS, Constants.Agent.DEFAULT_PRE_TOOLS_MAX_CHARS);
		Map<String, Object> values = new LinkedHashMap<String, Object>();
		values.put("input", input);
		StringBuilder note = new StringBuilder();
		note.append("\n-------------------------------------------------------------------------------\n");
		note.append("[엔진이 미리 부른 Tool]\n");
		note.append("아래 Tool은 엔진이 이미 불렀습니다. 성공했으면 다시 부르지 마십시오.\n");
		for (AgentDefinition.PreTool preTool : agent.preTools()) {
			long started = System.currentTimeMillis();
			String result = this.callPreTool(preTool, values, callable.get(preTool.tool()), context);
			this.info("agent[" + agent.id() + "] 미리 부른 Tool [" + preTool.tool() + "] " + (System.currentTimeMillis() - started) + "ms");
			if (maxChars > 0 && result.length() > maxChars) {
				result = result.substring(0, maxChars) + "\n(결과가 길어 " + maxChars + "자에서 잘랐습니다)";
			}
			note.append("### ").append(preTool.tool()).append("\n").append(result).append("\n");
		}
		return note.toString();
	}

	/** preTool 하나를 부릅니다. with에서 값이 없는 인자는 빼고 넘깁니다. */
	@SuppressWarnings("unchecked")
	private String callPreTool(AgentDefinition.PreTool preTool, Map<String, Object> values, ToolCallback callback, ToolContext context) {
		if (callback == null) {
			return "실패: " + preTool.tool() + " Tool을 쓸 수 없어 부르지 못했습니다.";
		}
		Map<String, Object> arguments = new LinkedHashMap<String, Object>();
		if (preTool.with() != null) {
			Map<String, Object> resolved = (Map<String, Object>) ContextResolver.resolve(preTool.with(), values, null);
			for (Map.Entry<String, Object> entry : resolved.entrySet()) {
				if (entry.getValue() != null) {
					arguments.put(entry.getKey(), entry.getValue());
				}
			}
		}
		try {
			return callback.call(OBJECT_MAPPER.writeValueAsString(arguments), context);
		} catch (ToolExecutionException e) {
			return "실패: " + e.getMessage();
		} catch (JsonProcessingException e) {
			return "실패: 인자를 만들지 못했습니다. " + e.getMessage();
		}
	}

	/**
	 * <pre>
	 * 요청에 LlmCallGateAdvisor를 붙입니다. dstone.ai.llm.gate.enabled가 false면 그대로 돌려줍니다.
	 * </pre>
	 *
	 * @param spec     요청 스펙
	 * @param provider 이번 호출이 쓰는 provider 이름
	 * @param agentId  로그에 남길 Agent id
	 */
	private ChatClient.ChatClientRequestSpec gated(ChatClient.ChatClientRequestSpec spec, String provider, String agentId) {
		if (!this.llmCallGate.enabled()) {
			return spec;
		}
		return spec.advisors(new LlmCallGateAdvisor(this.llmCallGate, provider, agentId));
	}

	/**
	 * <pre>
	 * 이 caller가 이 Agent를 부를 때 언제나 붙는 Tool의 이름입니다(tools.allowed와 caller 화이트리스트를 둘 다 통과한 것, "*"는 펼친 것).
	 * 채팅 화면은 이 Tool을 "Agent 기본"으로 보여 줍니다. 요청으로 뺄 수 없습니다.
	 * Skill Tool과 Sub Agent는 들어가지 않습니다(Agent 정의의 일부라 따로 붙습니다).
	 * </pre>
	 *
	 * @param agent  Agent의 정의
	 * @param caller 부르는 쪽(tenant). 없으면 null
	 */
	public List<String> availableToolNames(AgentDefinition agent, String caller) {
		List<String> names = new ArrayList<>();
		for (ToolCallback callback : this.availableTools(agent, caller)) {
			names.add(callback.getToolDefinition().name());
		}
		return names;
	}

	/**
	 * <pre>
	 * availableToolNames()와 같은 Tool을 ToolCallback 그대로 돌려줍니다.
	 * 채팅 화면에 이름과 함께 설명을 보여 줄 때 씁니다.
	 * </pre>
	 *
	 * @param agent  Agent의 정의
	 * @param caller 부르는 쪽(tenant). 없으면 null
	 */
	public List<ToolCallback> availableTools(AgentDefinition agent, String caller) {
		return this.configTool.toolCallbacks(caller, agent.toolNames());
	}

	/**
	 * <pre>
	 * 채팅 요청(extraTools)으로 이 Agent에 더 붙일 수 있는 Tool의 이름입니다.
	 * caller 화이트리스트를 통과한 Tool 가운데 Agent 정의에 이미 있는 것을 뺀 나머지입니다.
	 * Agent가 tools.allowed: ["*"]이면 이미 전부 붙어 있으니 빈 목록입니다.
	 * </pre>
	 *
	 * @param agent  Agent의 정의
	 * @param caller 부르는 쪽(tenant). 없으면 null
	 */
	public List<String> addableToolNames(AgentDefinition agent, String caller) {
		List<String> names = new ArrayList<>();
		for (ToolCallback callback : this.addableTools(agent, caller)) {
			names.add(callback.getToolDefinition().name());
		}
		return names;
	}

	/**
	 * <pre>
	 * addableToolNames()와 같은 Tool을 ToolCallback 그대로 돌려줍니다.
	 * 채팅 화면의 "Tool 찾기" 창에 이름과 함께 설명을 보여 줄 때 씁니다.
	 * </pre>
	 *
	 * @param agent  Agent의 정의
	 * @param caller 부르는 쪽(tenant). 없으면 null
	 */
	public List<ToolCallback> addableTools(AgentDefinition agent, String caller) {
		List<String> agentTools = this.availableToolNames(agent, caller);
		List<ToolCallback> result = new ArrayList<>();
		for (ToolCallback callback : this.configTool.toolCallbacks(caller, List.of(AgentDefinition.ALL_TOOLS))) {
			if (!agentTools.contains(callback.getToolDefinition().name())) {
				result.add(callback);
			}
		}
		return result;
	}

	/**
	 * <pre>
	 * execution.requiredTools(꼭 성공해야 하는 Tool)를 이번 호출에서 모두 성공했는지 확인합니다.
	 * 모델이 "이제 산출물을 작성합니다"라고 말만 하고 writeFile 없이 끝내도 답 자체는 멀쩡한 글자라서,
	 * 이 확인이 없으면 저장되지 않은 결과가 성공으로 넘어갑니다(sm-workflow step09에서 실제로 있었던 일입니다).
	 * 빠진 Tool이 있으면 계약 위반(AgentContractException)입니다. onInvalidOutput: RETRY면 call()이 다시 부릅니다.
	 * Agent 정의의 Tool은 채팅에서도 언제나 붙으므로 모두 확인합니다.
	 * </pre>
	 *
	 * @param agent          호출한 Agent의 정의
	 * @param succeededTools 이번 호출에서 성공한 Tool 이름
	 * @param answer         받은 답(오류 메시지에 앞부분을 보여 줍니다)
	 * @throws AgentContractException 꼭 성공해야 하는 Tool 중 성공하지 않은 것이 있을 때
	 */
	private void checkRequiredTools(AgentDefinition agent, Set<String> succeededTools, Object answer) {
		List<String> missing = new ArrayList<>();
		for (String entry : agent.requiredTools()) {
			// "writeFile|editFileTexts"처럼 |로 나눠 적은 항목은 그중 하나만 성공하면 된다.
			boolean done = false;
			for (String toolName : entry.split("\\|")) {
				if (succeededTools.contains(toolName.trim())) {
					done = true;
				}
			}
			if (!done) {
				missing.add(entry);
			}
		}
		if (missing.isEmpty()) {
			return;
		}
		String text = answer == null ? "" : JsonSchemaUtil.toText(answer).strip();
		if (text.length() > 200) {
			text = text.substring(0, 200) + "...";
		}
		throw new AgentContractException("agent[" + agent.id() + "]가 꼭 성공해야 하는 Tool " + missing + "를 성공하지 못한 채 답을 끝냈습니다"
			+ "(결과를 저장하지 않고 끝났을 수 있습니다. execution.requiredTools). 답 앞부분: " + text, answer == null ? null : JsonSchemaUtil.toText(answer));
	}

	/**
	 * <pre>
	 * execution.requiredWrites(꼭 써야 하는 파일)를 이번 호출에서 모두 썼는지 확인합니다.
	 * requiredTools는 "그 Tool을 한 번이라도 성공했나"만 봅니다. 그래서 고칠 문서가 여럿일 때 다른 문서만 고치고 끝내도 통과합니다
	 * (2026-11-20 평가: 문서 수정 Agent가 목록 문서만 고치고 앞 문서는 그대로 둔 채 "고쳤다"고 답했습니다).
	 * 항목은 입력 속 파일 경로를 가리키는 표현식이고(${input.documents[0]}), 값이 목록이면 목록의 파일을 모두 써야 합니다.
	 * 경로는 파일 기록과 같은 규칙(FileAccessRule.normalize, \ → /)으로 비교합니다. 빠진 것이 있으면 계약 위반이고,
	 * onInvalidOutput: RETRY면 call()이 [지난 시도]와 함께 다시 부릅니다.
	 * </pre>
	 *
	 * @param agent        호출한 Agent의 정의
	 * @param input        이번 호출에 넣은 값
	 * @param writtenPaths 이번 호출에서 성공한 Tool이 쓴 파일 경로
	 * @param answer       받은 답(다시 부를 때 넘깁니다)
	 * @throws AgentContractException 꼭 써야 하는 파일 중 쓰지 않은 것이 있을 때
	 */
	@SuppressWarnings("unchecked")
	private void checkRequiredWrites(AgentDefinition agent, Object input, Set<String> writtenPaths, Object answer) {
		if (agent.requiredWrites().isEmpty()) {
			return;
		}
		Map<String, Object> context = new LinkedHashMap<String, Object>();
		context.put("input", input);
		List<String> missing = new ArrayList<>();
		for (String entry : agent.requiredWrites()) {
			Object value = ContextResolver.resolve(entry, context, null);
			List<Object> paths = value instanceof List ? (List<Object>) value : Collections.singletonList(value);
			for (Object path : paths) {
				String normalized = path == null ? null : FileAccessRule.normalize(path.toString());
				if (normalized != null && !writtenPaths.contains(normalized)) {
					missing.add(normalized);
				}
			}
		}
		if (missing.isEmpty()) {
			return;
		}
		throw new AgentContractException("agent[" + agent.id() + "]가 꼭 고쳐야 하는 파일 " + missing + "을 이번 호출에서 쓰지 않았습니다"
			+ "(execution.requiredWrites). 다른 파일만 고쳤거나 고치기가 실패했을 수 있습니다. 쓴 파일 = " + writtenPaths,
			answer == null ? null : JsonSchemaUtil.toText(answer));
	}

	/**
	 * <pre>
	 * Tool들에 "이 Agent 호출에서 부를 수 있는 횟수"를 씌워 돌려줍니다(ToolCallBudgetCallback).
	 * 횟수는 Agent의 execution.maxToolCalls가 있으면 그 값, 없으면 dstone.ai.agent.tool.max-calls(기본 100)입니다.
	 * 여기 들어온 Tool들이 횟수 하나를 함께 씁니다(Tool마다 따로 세지 않습니다).
	 * </pre>
	 *
	 * @param agent          호출할 Agent의 정의
	 * @param callbacks      이 Agent에 붙일 Tool들
	 * @param succeededTools 성공한 Tool 이름을 적어 둘 곳. 필요 없으면 null
	 * @param writtenPaths   성공한 Tool이 쓴 파일 경로를 적어 둘 곳. 필요 없으면 null
	 * @param readHistory    이 호출에서 읽은 파일 범위 장부. 주면 같은 범위를 다시 읽지 못하게 막습니다(RereadGuardCallback). 끄면 null
	 * @param used           지금까지 부른 횟수. 여기서 감싼 Tool들과 RedundantToolCallAdvisor가 함께 봅니다
	 * @param maxCalls       부를 수 있는 횟수(maxToolCalls())
	 * @param counter        가드가 막을 때 실행 지표에 세는 도구
	 * @param writeScope     써도 되는 곳(execution.writeScope). 없으면 null이고 막지 않습니다
	 * @param scopeRefusals  범위 밖이라 막은 횟수. 이 호출의 Tool들이 함께 씁니다
	 */
	private List<ToolCallback> budgeted(AgentDefinition agent, List<ToolCallback> callbacks, Set<String> succeededTools, Set<String> writtenPaths, ReadHistory readHistory,
			RepeatCallGuardCallback.Tracker repeatTracker, AtomicInteger used, int maxCalls, GuardCounter counter, WriteScope writeScope, AtomicInteger scopeRefusals) {
		// 꼭 해야 하는 Tool(requiredTools)을 아직 못 했으면 마지막 몇 번은 그 Tool 몫으로 남겨 둡니다(ToolCallBudgetCallback).
		AtomicInteger reserveRefusals = new AtomicInteger();
		// 같은 Tool을 같은 인자로 다시 불러 또 실패할 호출을 막는 기억입니다(RepeatFailureGuardCallback). 이 호출의 Tool들이 함께 씁니다.
		Map<String, String> failures = new ConcurrentHashMap<String, String>();
		List<String> requiredTools = succeededTools == null ? null : agent.requiredTools();
		int repeatNoticeAt = this.intProperty(Constants.Agent.TOOL_REPEAT_NOTICE_AT, Constants.Agent.DEFAULT_TOOL_REPEAT_NOTICE_AT);
		int repeatFailAt = this.intProperty(Constants.Agent.TOOL_REPEAT_FAIL_AT, Constants.Agent.DEFAULT_TOOL_REPEAT_FAIL_AT);
		List<ToolCallback> result = new ArrayList<>(callbacks.size());
		for (ToolCallback callback : callbacks) {
			// 다시 읽기 막기는 횟수 세기보다 안쪽에 둡니다. 막은 호출도 한 번으로 셉니다.
			ToolCallback inner = readHistory == null ? callback : new RereadGuardCallback(callback, readHistory, agent.id()).counter(counter);
			// 써도 되는 곳 밖에 쓰는 호출은 실행하지 않습니다. 막은 호출도 바깥의 횟수 세기에서 한 번으로 셉니다.
			if (writeScope != null) {
				String toolName = callback.getToolDefinition().name();
				inner = new WriteScopeGuardCallback(inner, writeScope, this.replayGate.writeArgsOf(toolName), scopeRefusals, agent.id()).counter(counter);
			}
			// 같은 인자로 이미 실패한 호출은 실행하지 않습니다. 막은 호출도 바깥의 횟수 세기에서 한 번으로 셉니다.
			inner = new RepeatFailureGuardCallback(inner, failures, agent.id()).counter(counter);
			// 같은 호출·같은 결과가 연달아 나오면 안내하거나 중단합니다. 안쪽 포장지가 돌려준 같은 안내가 되풀이되는 것도 셉니다.
			// 횟수 세기(ToolCallBudgetCallback)보다 안쪽에 둬서, 거기서 붙이는 "남은 횟수" 안내 때문에 결과가 달라 보이지 않게 합니다.
			boolean repeatable = this.configTool.isRepeatable(callback.getToolDefinition().name());
			inner = new RepeatCallGuardCallback(inner, repeatTracker, agent.id(), repeatable, repeatNoticeAt, repeatFailAt).progress(succeededTools, writtenPaths).counter(counter);
			result.add(new ToolCallBudgetCallback(inner, agent.id(), used, maxCalls, succeededTools, requiredTools, reserveRefusals, writtenPaths)
				.prerequisites(agent.toolPrerequisites()).counter(counter));
		}
		return result;
	}

	/** 이 Agent 호출에서 Tool을 부를 수 있는 횟수입니다. execution.maxToolCalls가 있으면 그 값, 없으면 dstone.ai.agent.tool.max-calls입니다. */
	private int maxToolCalls(AgentDefinition agent) {
		int maxCalls = agent.maxToolCalls() != null ? agent.maxToolCalls().intValue() : this.intProperty(Constants.Agent.TOOL_MAX_CALLS, Constants.Agent.DEFAULT_TOOL_MAX_CALLS);
		return maxCalls <= 0 ? Constants.Agent.DEFAULT_TOOL_MAX_CALLS : maxCalls;
	}

	/** 앞 라운드 생각에서 다음 라운드에 남길 끝부분 글자 수입니다. Agent의 execution.carryReasoningChars가 있으면 그 값(0이면 남기지 않음), 없으면 dstone.ai.agent.carry-reasoning-chars입니다. */
	int carryReasoningChars(AgentDefinition agent) {
		if (agent.carryReasoningChars() != null && agent.carryReasoningChars().intValue() >= 0) {
			return agent.carryReasoningChars().intValue();
		}
		return this.intProperty(Constants.Agent.CARRY_REASONING_CHARS, Constants.Agent.DEFAULT_CARRY_REASONING_CHARS);
	}

	/** 숫자 설정값을 읽습니다. 설정이 없거나 음수면 기본값을 씁니다(0은 "끔"을 뜻할 수 있어서 그대로 돌려줍니다). */
	private int intProperty(String key, int defaultValue) {
		Integer value = this.environment.getProperty(key, Integer.class);
		return value == null || value.intValue() < 0 ? defaultValue : value.intValue();
	}

	/**
	 * <pre>
	 * Agent의 subAgents에 적힌 Agent들을 Tool처럼 쓸 수 있게 감싸서 돌려줍니다.
	 * - caller가 쓸 수 없는 Agent(allowedCallers)는 붙이지 않습니다. LLM이 볼 수 없으니 부를 수도 없습니다.
	 * - 부모 호출 한 번 안에서 Sub Agent를 부를 수 있는 횟수는 dstone.ai.agent.sub-agent.max-calls(기본 10)까지입니다.
	 *   횟수는 이 부모에 붙은 Sub Agent들이 함께 셉니다.
	 * - Sub Agent의 답도 부모 대화에 쌓이므로 다른 Tool과 같은 결과 크기 상한을 씌웁니다.
	 *
	 * - tasks가 있으면(subAgents.background: true) 각 Sub Agent에 run_in_background 인자를 열고, 결과를 받는 TaskOutput Tool을 함께 붙입니다.
	 *
	 * 깊이가 한 단계를 넘지 않는지는 여기서 검사하지 않습니다. 기동할 때 AgentRegistry가 "Sub Agent는 subAgents를
	 * 가질 수 없다"를 이미 검사했으므로, Sub Agent를 부를 때는 붙일 것이 없습니다.
	 * </pre>
	 *
	 * @param agent  부모 Agent의 정의
	 * @param caller 이 호출을 보낸 앱/서비스의 식별자(tenant를 구분하는 값)
	 * @param tasks  백그라운드로 맡긴 일을 들고 있을 곳. 백그라운드를 쓰지 않으면 null
	 * @param stepRef 부모를 부른 Workflow 실행과 step. 자식도 같은 값으로 부릅니다. Workflow 밖이면 null
	 */
	private List<ToolCallback> subAgentCallbacks(AgentDefinition agent, String caller, SubAgentTasks tasks, StepRef stepRef) {
		List<ToolCallback> callbacks = new ArrayList<>();
		if (agent.subAgentIds().isEmpty()) {
			return callbacks;
		}
		Integer configured = this.environment.getProperty(Constants.Agent.SUB_AGENT_MAX_CALLS, Integer.class);
		int maxCalls = configured == null || configured.intValue() <= 0 ? Constants.Agent.DEFAULT_SUB_AGENT_MAX_CALLS : configured.intValue();
		AtomicInteger callCount = new AtomicInteger();
		DefinitionSet set = this.definitionSets.forStep(stepRef);
		for (String subAgentId : agent.subAgentIds()) {
			if (!set.isAgentAllowed(subAgentId, caller)) {
				continue;
			}
			AgentDefinition subAgent = set.agents().get(subAgentId);
			callbacks.add(this.configTool.limited(new SubAgentToolCallback(this, agent.id(), subAgent, caller, callCount, maxCalls, tasks, stepRef)));
		}
		if (tasks != null && !callbacks.isEmpty()) {
			callbacks.add(this.configTool.limited(tasks.outputTool()));
		}
		return callbacks;
	}

	/**
	 * <pre>
	 * Agent의 skills.allowed에 적힌 Skill을 등록소에서 찾아 돌려줍니다.
	 * 다시 읽기 도중처럼 잠깐 없는 이름이 있으면 건너뜁니다(이름이 맞는지는 기동할 때와 다시 읽을 때 검사합니다).
	 * </pre>
	 *
	 * @param agent Agent의 정의
	 * @param input 이번 호출에서 Agent가 받은 값(skills.allowed의 ${input.…}을 채웁니다)
	 */
	private List<SkillDefinition> skillsOf(AgentDefinition agent, Object input, StepRef stepRef) {
		// ${input.…}을 이번 input으로 채운 뒤, 이름 하나씩 적은 것과 폴더 지정(projects/**)을 함께 풀어 줍니다.
		return SkillRegistry.select(SkillRegistry.resolveEntries(agent.skillNames(), input), this.definitionSets.forStep(stepRef).skills());
	}

	/**
	 * <pre>
	 * 처음부터 읽힐 Skill 본문을 업무 지시 뒤에 붙일 글로 만듭니다. 없으면 빈 글자입니다.
	 * Agent의 skills.preload에 적은 것과, skills.allowed의 후보 가운데 머리말이 preload: true인 것입니다(같은 Skill은 한 번만).
	 * 본문은 변수 치환을 하지 않습니다(Skill은 여러 Agent가 같이 쓰므로 특정 Agent의 input을 모릅니다).
	 *
	 *   [Skill: source-investigation]
	 *   (본문)
	 * </pre>
	 *
	 * @param agent Agent의 정의
	 * @param input 이번 호출에서 Agent가 받은 값(skills.allowed의 ${input.…}을 채웁니다)
	 */
	private String preloadedSkills(AgentDefinition agent, Object input, StepRef stepRef) {
		Map<String, SkillDefinition> skills = new LinkedHashMap<>();
		for (String name : agent.preloadSkillNames()) {
			SkillDefinition skill = this.definitionSets.forStep(stepRef).findSkill(name);
			if (skill != null) {
				skills.put(skill.name(), skill);
			}
		}
		for (SkillDefinition skill : SkillRegistry.filter(this.skillsOf(agent, input, stepRef), true)) {
			skills.putIfAbsent(skill.name(), skill);
		}
		StringBuilder text = new StringBuilder();
		for (SkillDefinition skill : skills.values()) {
			text.append("\n\n[Skill: ").append(skill.name()).append("]\n");
			if (skill.baseDir() != null && SkillTool.hasReferenceFiles(skill)) {
				text.append("(이 Skill의 참고 파일은 ").append(skill.baseDir()).append(" 폴더에 있습니다.)\n");
			}
			text.append(skill.content().strip());
		}
		return text.toString();
	}

	/**
	 * <pre>
	 * 부모 호출 한 번 동안 쓸 SubAgentTasks를 만듭니다. Agent가 subAgents.background: true가 아니면 null입니다.
	 * 만든 쪽(call()/callForSchema()/stream())이 호출이 끝날 때 반드시 close()합니다.
	 * </pre>
	 *
	 * @param agent 부모 Agent의 정의
	 */
	private SubAgentTasks newTasks(AgentDefinition agent) {
		if (!agent.subAgentBackground() || agent.subAgentIds().isEmpty()) {
			return null;
		}
		return new SubAgentTasks(agent.id(), this.backgroundPool());
	}

	/**
	 * <pre>
	 * 백그라운드 Sub Agent용 스레드 풀을 돌려줍니다. 처음 부를 때 만듭니다.
	 * 스레드 수는 dstone.ai.agent.sub-agent.background-threads(기본 4)이고, 다 차면 새 일은 줄을 섭니다.
	 * 앱이 내려갈 때 남은 일이 앱 종료를 붙잡지 않게 데몬 스레드로 만듭니다.
	 * </pre>
	 */
	private synchronized ExecutorService backgroundPool() {
		if (this.backgroundPool == null) {
			Integer configured = this.environment.getProperty(Constants.Agent.SUB_AGENT_BACKGROUND_THREADS, Integer.class);
			int threads = configured == null || configured.intValue() <= 0 ? Constants.Agent.DEFAULT_SUB_AGENT_BACKGROUND_THREADS : configured.intValue();
			AtomicInteger number = new AtomicInteger();
			this.backgroundPool = Executors.newFixedThreadPool(threads, new ThreadFactory() {
				@Override
				public Thread newThread(Runnable runnable) {
					Thread thread = new Thread(runnable, "sub-agent-" + number.incrementAndGet());
					thread.setDaemon(true);
					return thread;
				}
			});
			this.info("백그라운드 Sub Agent 스레드 풀을 만들었습니다(스레드 " + threads + "개).");
		}
		return this.backgroundPool;
	}

	/** 앱이 내려갈 때 백그라운드 Sub Agent 스레드를 정리합니다. */
	@PreDestroy
	public synchronized void shutdown() {
		if (this.backgroundPool != null) {
			this.backgroundPool.shutdownNow();
		}
	}


	/**
	 * <pre>
	 * 먼저 써 볼 작은 출력 토큰 상한(model.softMaxTokens)입니다. 원래 상한(model.maxTokens, 없으면 provider 설정 max-tokens)보다
	 * 작을 때만 돌려줍니다. 같거나 크면 써 볼 까닭이 없고, 크면 오히려 원래 상한을 넘겨 버리므로 null입니다.
	 * </pre>
	 */
	private Integer softMaxTokens(AgentDefinition agent, String provider) {
		Integer soft = agent.softMaxTokens();
		if (soft == null) {
			return null;
		}
		Integer full = agent.maxTokens();
		if (full == null && provider != null) {
			full = this.environment.getProperty("spring.ai." + provider + ".chat.options.max-tokens", Integer.class);
		}
		if (full != null && soft.intValue() >= full.intValue()) {
			this.warn("agent[" + agent.id() + "] model.softMaxTokens(" + soft + ")가 원래 상한(" + full + ")보다 작지 않아 쓰지 않습니다");
			return null;
		}
		return soft;
	}
}
