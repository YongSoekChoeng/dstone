package net.dstone.ai.common.definition.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonCreator;

import net.dstone.ai.common.definition.SchemaDefinition;

/**
 * <pre>
 * Agent 하나의 정의입니다.
 * Agent는 "LLM에게 어떤 역할과 규칙으로 일을 시킬지"를 적어 둔 설정 묶음입니다.
 *
 * ■ 어디서 오나
 *   conf/definitions/agents/**.md 파일 하나 = Agent 하나입니다.
 *   common.loader.YamlDefinitionLoader가 파일을 읽어 이 record를 채웁니다.
 *
 * ■ 누가 부르나
 *   1. 채팅 API(api.controller.ChatController) - 요청의 agent 값으로 지정
 *   2. Workflow의 step - AGENT / SUPERVISOR / ROUTER step의 agent 값으로 지정
 *   어느 쪽이든 "이 caller가 써도 되는 Agent인가"는 allowedCallers로 똑같이 검사합니다.
 *
 * ■ 파일 모양
 *   맨 위 --- 와 --- 사이(머리말)가 설정이고, 그 아래(본문)가 시스템 프롬프트입니다.
 *   본문은 LLM에게 그대로 가므로, 사람이 읽을 설명은 머리말에 # 주석으로 적습니다.
 *
 *   ---
 *   # 요구사항을 분석하는 Agent입니다.          ← 사람이 읽는 설명
 *   id: my-analyzer-agent                       ← (필수)
 *   version: 1.0.0                              ← (필수)
 *   description: 요구사항을 정리한다.
 *   model:
 *     reasoning: none
 *   input:
 *     request: string, 요청서 내용
 *   output:
 *     summary: string, 요약
 *   tools:
 *     allowed: [searchInFiles, readFileLines]
 *   ---
 *   너는 요구사항 분석가다. {request}를 읽고 ...   ← 시스템 프롬프트(본문)
 *
 *   step 타입별 전체 샘플: agents/sample/steptype/sample-steptype-{agent,supervisor,router}-agent.md
 *
 * ■ 머리말 항목 한눈에 보기
 *   id, version      (필수) 이름과 버전. 프롬프트나 계약을 바꾸면 version을 올립니다.
 *   role             사람이 읽는 역할 이름. 동작에는 영향이 없습니다.
 *   description      무엇을 하는 Agent인지. Sub Agent로 쓰이면 필수입니다(부모 LLM이 이걸 보고 고릅니다).
 *   model            provider / name / temperature / reasoning / maxTokens / softMaxTokens. 비우면 provider 기본값을 씁니다.
 *   input, output    무엇을 받고 무엇을 돌려주는지(Picoschema). 비우면 둘 다 글자입니다.
 *   tools.allowed    LLM에게 보여 줄 Tool 이름. 비우면 Tool을 쓰지 않습니다.
 *   skills.allowed   필요할 때 꺼내 읽을 Skill 이름. 비우면 Skill을 쓰지 않습니다.
 *   skills.preload   언제나 필요해서 시스템 프롬프트에 미리 넣어 둘 Skill 이름.
 *   subAgents        일을 맡길 수 있는 다른 Agent의 id. 동시에 맡기려면 {agents: [...], background: true}.
 *   allowedCallers   호출을 허락할 caller(tenant). 비우면 누구나 부를 수 있습니다.
 *   execution        다시 부르기, 대기 시간, Tool 호출 한도.
 *   (본문)           시스템 프롬프트. 머리말에 prompt 키로 적지 않습니다.
 *
 * ■ input / output - 계약은 Agent가 정합니다
 *   부르는 쪽(step, 채팅 API)은 이 계약에 맞춰 값을 넣고, 돌려받은 값을 그대로 씁니다.
 *   - input을 비우면 글자 하나를 받습니다.
 *     필드를 적으면 맵으로 받고, 엔진이 스키마로 검사한 뒤 JSON 글자로 바꿔 user 메시지로 보냅니다.
 *     프롬프트의 {필드이름}은 이 input의 필드 값으로 채워집니다.
 *   - output을 비우면(또는 output: string) LLM 답 원문이 결과입니다.
 *     필드를 적으면 엔진이 "이 모양의 JSON으로 답하라"고 지시하고 답을 검사합니다. 모양이 틀리면 실패입니다.
 *
 * ■ step 타입마다 다른 점
 *   AGENT       제약 없음. output을 적으면 그 모양으로, 안 적으면 글자로 돌려받습니다.
 *   SUPERVISOR  답 모양을 엔진이 {pass, reason}으로 정합니다 → output, subAgents를 적으면 기동 실패.
 *               "판정만 하라" 같은 규칙은 엔진이 넣으므로(runtime.prompt.EnginePrompt), 본문에는 판정 기준만 적습니다.
 *   ROUTER      답 모양을 엔진이 {route, reason}으로 정합니다 → output, subAgents를 적으면 기동 실패.
 *               route는 step의 routes 이름 중 하나여야 하니, 본문에 각 이름의 뜻을 적어 둡니다.
 *   onInvalidOutput: RETRY는 AGENT step과 채팅에서만 쓰입니다. SUPERVISOR/ROUTER에는 적용되지 않습니다.
 *
 * ■ model
 *   - provider: 이 Agent만 다른 provider를 쓸 때 적습니다(anthropic / openai / ollama). 비우면 spring.ai.model.chat입니다.
 *     접속 정보와 기본 모델은 application.yml의 spring.ai.{provider}에서 읽습니다.
 *   - name: 이 Agent만 다른 모델을 쓸 때 적습니다. 이 Agent가 쓰는 provider의 모델 이름이어야 합니다.
 *   - temperature: 답의 무작위 정도(0~2).
 *   - reasoning: 답하기 전에 속으로 따져 보는 정도(none / low / medium / high).
 *     뽑아내기, 분류처럼 단순한 일은 none으로 끄면 빨라집니다.
 *     끄는 값이 off가 아니라 none인 이유: YAML은 off를 false로 읽습니다.
 *     provider마다 실제로 보내는 값은 common.config.ConfigChatClient.requestOptions()를 보세요.
 *   - maxTokens: 응답 한 번에 쓸 수 있는 출력 토큰 상한. 비우면 provider 설정(spring.ai.{provider}.chat.options.max-tokens)입니다.
 *   - softMaxTokens: 먼저 써 보는 작은 상한. 라운드를 이 상한으로 부르다가 한 번이라도 여기에 걸리면, 그 라운드를 버리고
 *     maxTokens(없으면 provider 설정)로 다시 부르고, 그 뒤로는 계속 maxTokens를 씁니다(common.advisors.RunawayRetryAdvisor).
 *     정상 답은 늘 maxTokens 안에서 받으므로 답의 품질은 그대로이고, 같은 생각을 되풀이하다 버려지는 라운드만 짧아집니다.
 *     그 Agent의 정상 라운드 출력 토큰보다 넉넉히(최댓값의 두 배쯤) 크게 잡습니다. dstone.ai.agent.runaway-retry가 false면 쓰지 않습니다.
 *     추론 글도 이 상한을 함께 씁니다. 판정처럼 답이 짧은 Agent에 낮게 두면, 생각이 맴돌 때 버리는 시간이 줄어듭니다.
 *     너무 낮으면 긴 문서를 쓰는 라운드가 끊깁니다. 이 Agent의 평소 라운드 출력(AgentCallStatsAdvisor 로그)보다 넉넉하게 잡습니다.
 *
 * ■ tools.allowed
 *   tools: { allowed: [searchInFiles, readFile] }   ← 이 두 개만
 *   tools: { allowed: ["*"] }                       ← 등록된 Tool 전부(다른 이름과 섞을 수 없음)
 *   (안 적음)                                       ← Tool 없음
 *   실제로 붙는 Tool은 이 목록과 caller 화이트리스트(dstone.ai.tool.allowed-by-caller)를 둘 다 통과한 것입니다.
 *   올린 문서(개발 가이드 등)를 참고하게 하려면 knowledgeListDocs / knowledgeSearchDocs / knowledgeGetChunks를 넣습니다.
 *   엔진이 미리 찾아 붙이지 않고 LLM이 필요할 때 찾습니다. 반드시 찾게 하려면 execution.requiredTools에도 적습니다.
 *
 * ■ skills.allowed
 *   skills: { allowed: [sql-review] }   ← conf/definitions/skills 아래 SKILL.md의 name
 *   LLM에게는 Skill이라는 Tool 하나가 보이고, 그 설명에 고른 Skill의 이름과 설명이 들어갑니다.
 *   LLM이 Skill을 부르면 SKILL.md 본문을 Tool 결과로 받아 그대로 따릅니다(runtime.agent.SkillTool).
 *   Skill 폴더의 참고 파일까지 읽게 하려면 tools.allowed에 readFile도 적어야 합니다.
 *
 * ■ skills.preload
 *   skills: { preload: [source-investigation] }
 *   이 Agent가 일할 때마다 필요한 Skill은 미리 넣어 둡니다. 본문이 시스템 프롬프트의 업무 지시 뒤에 붙습니다(AgentExecutor).
 *   Tool 호출을 쓰지 않고, LLM이 부르지 않아 빠지는 일도 없습니다. 여러 Agent가 같은 Skill을 미리 넣어 한 파일로 같이 씁니다.
 *   경우에 따라서만 필요한 Skill(기술별 지식 등)은 allowed에 둡니다. 둘 다 적어도 됩니다.
 *
 * ■ subAgents
 *   여기 적은 Agent는 LLM에게 Tool 하나로 보입니다(이름 = id, 설명 = description, 인자 = input 스키마).
 *   - 맡은 Agent는 빈 대화에서 시작합니다. 부모의 프롬프트와 대화는 못 보고, 넘겨받은 인자만 봅니다.
 *   - 깊이는 한 단계뿐입니다. 맡은 Agent는 자기 subAgents를 가질 수 없습니다.
 *   두 가지로 적을 수 있습니다.
 *     subAgents: [a-agent, b-agent]                              ← 맡기면 끝날 때까지 기다립니다
 *     subAgents: { agents: [a-agent, b-agent], background: true } ← 기다리지 않고 맡길 수도 있습니다
 *   background: true면 Sub Agent Tool에 run_in_background 인자가 생기고 TaskOutput Tool이 함께 붙습니다.
 *   LLM은 여러 일을 한꺼번에 맡겨 놓고(task_id를 받음) 나중에 TaskOutput으로 결과를 모읍니다.
 *   자세한 동작은 runtime.agent.SubAgentToolCallback과 runtime.agent.SubAgentTasks를 보세요.
 *
 * ■ execution
 *   - onInvalidOutput / maxAttempts: 답이 output 모양을 어겼을 때.
 *     RETRY면 maxAttempts번까지 다시 부르고, FAIL(기본)이면 바로 실패입니다. 연결 오류는 다시 부르지 않습니다.
 *   - timeoutSeconds: LLM 호출 한 번의 대기 시간. 비우면 provider 설정값입니다.
 *   - maxToolCalls: 한 번 부르는 동안 Tool을 부를 수 있는 횟수. 비우면 dstone.ai.agent.tool.max-calls입니다.
 *     프롬프트에 "25번 이내"라고 적어도 모델이 안 지킬 때가 있어서 엔진이 직접 셉니다(runtime.agent.ToolCallBudgetCallback).
 *   - requiredTools: 한 번 부르는 동안 꼭 성공해야 하는 Tool 이름. 예: [writeFile]
 *     하나라도 부르지 않고(또는 "실패: ..."만 받고) 답을 끝내면 계약 위반이라서, RETRY면 다시 부르고 아니면 실패입니다.
 *     "이제 산출물을 작성합니다"라고 말만 하고 저장 없이 끝나는 경우를 잡으려고 둡니다. tools.allowed에 있는 이름만 적을 수 있습니다.
 *   - preTools: LLM을 부르기 전에 엔진이 대신 부르는 Tool(tool, with, visible)
 *   - carryReasoningChars: 답 글 없이 Tool만 부른 라운드의 긴 생각에서 다음 라운드에 남길 끝부분 글자 수. 비우면 dstone.ai.agent.carry-reasoning-chars, 0은 남기지 않음.
 *     짧은 대화형 Agent에서 남긴 끝부분이 결론 전 망설임이면 그 고민을 다시 하다 빈 답으로 끝나는 일이 잦았다(2026-12-22).
 * </pre>
 *
 * @param id             (필수) Agent 이름입니다. 중복될 수 없습니다.
 * @param version        (필수) 정의의 버전입니다(예: "1.0.0").
 * @param role           사람이 읽는 역할 이름입니다. 동작에는 영향이 없습니다.
 * @param description    무엇을 하는 Agent인지 적은 설명입니다. Sub Agent로 쓰이면 부모 LLM이 이 설명을 봅니다.
 * @param model          모델 이름과 파라미터입니다.
 * @param prompt         (필수) 시스템 프롬프트입니다. 로더가 파일 본문을 넣습니다.
 * @param input          받는 값의 모양입니다. 비우면 글자(string)입니다.
 * @param output         돌려주는 값의 모양입니다. 비우면 글자(string)입니다.
 * @param tools          쓸 수 있는 Tool입니다. 비우면 Tool을 쓰지 않습니다.
 * @param skills         필요할 때 꺼내 읽을 Skill입니다. 비우면 Skill을 쓰지 않습니다.
 * @param subAgents      일을 맡길 수 있는 다른 Agent와 맡기는 방식입니다.
 * @param allowedCallers 호출을 허락할 caller(tenant) 목록입니다. 비우면 누구나 부를 수 있습니다.
 * @param execution      다시 부르기, 대기 시간, Tool 호출 한도입니다.
 */
public record AgentDefinition(
	String id
	, String version
	, String role
	, String description
	, Model model
	, String prompt
	, SchemaDefinition input
	, SchemaDefinition output
	, Tools tools
	, Skills skills
	, SubAgents subAgents
	, List<String> allowedCallers
	, Execution execution
	) {

	/** tools.allowed에 적어서 "등록된 Tool 전부"를 뜻하는 표시입니다. */
	public static final String ALL_TOOLS = "*";

	/** model.reasoning에 적어서 "추론하지 않음"을 뜻하는 값입니다. */
	public static final String REASONING_NONE = "none";

	/** model.reasoning에 적을 수 있는 값입니다. */
	public static final List<String> REASONING_LEVELS = List.of("none", "low", "medium", "high");

	/** execution.onInvalidOutput에 적을 수 있는 값입니다. */
	public static final String ON_INVALID_RETRY = "RETRY";
	public static final String ON_INVALID_FAIL = "FAIL";
	public static final List<String> ON_INVALID_OUTPUTS = List.of(ON_INVALID_RETRY, ON_INVALID_FAIL);

	/**
	 * agent.model 입니다.
	 *
	 * @param provider    이 Agent만 다른 provider를 쓸 때 적습니다(anthropic / openai / ollama). 없으면 spring.ai.model.chat을 씁니다.
	 * @param name        이 Agent만 다른 모델을 쓸 때 적는 모델 이름입니다. 없으면 provider 공통 기본 모델을 씁니다.
	 * @param temperature 답의 무작위 정도입니다.
	 * @param reasoning   추론 세기입니다(none / low / medium / high).
	 * @param maxTokens   응답 한 번의 출력 토큰 상한입니다(추론 글 포함). 없으면 provider 설정값입니다.
	 * @param softMaxTokens 먼저 써 보는 작은 출력 토큰 상한입니다. 걸리면 maxTokens로 다시 부릅니다. 없으면 처음부터 maxTokens입니다.
	 */
	public record Model(String provider, String name, Double temperature, String reasoning, Integer maxTokens, Integer softMaxTokens) {
	}

	/**
	 * agent.tools 입니다.
	 *
	 * @param allowed 이 Agent가 쓸 수 있는 Tool 이름 목록입니다. ["*"]는 전부 허용입니다.
	 */
	public record Tools(List<String> allowed) {
	}

	/**
	 * agent.skills 입니다.
	 *
	 * @param allowed 이 Agent가 꺼내 읽을 수 있는 Skill 이름 목록입니다(필요할 때 Skill Tool로 부름).
	 * @param preload 시스템 프롬프트에 미리 넣어 둘 Skill 이름 목록입니다(언제나 필요한 것).
	 */
	public record Skills(List<String> allowed, List<String> preload) {
	}

	/**
	 * <pre>
	 * agent.subAgents 입니다. YAML에는 두 가지 모양으로 적을 수 있습니다.
	 *   subAgents: [a-agent, b-agent]                               ← 목록만(background는 false)
	 *   subAgents: { agents: [a-agent, b-agent], background: true }  ← 맵
	 * </pre>
	 *
	 * @param agents     일을 맡길 수 있는 Agent id 목록입니다.
	 * @param background true면 LLM이 기다리지 않고 맡길 수 있습니다(run_in_background + TaskOutput).
	 */
	public record SubAgents(List<String> agents, Boolean background) {

		/** 맵 모양에서 쓸 수 있는 키입니다. */
		private static final List<String> KEYS = List.of("agents", "background");

		/**
		 * YAML에 적은 값(목록 또는 맵)을 읽을 때 쓰입니다.
		 *
		 * @param raw YAML에 적힌 subAgents 값입니다.
		 */
		@JsonCreator(mode = JsonCreator.Mode.DELEGATING)
		public static SubAgents of(Object raw) {
			if (raw == null) {
				return null;
			}
			if (raw instanceof List<?> list) {
				return new SubAgents(toIds(list), Boolean.FALSE);
			}
			if (raw instanceof Map<?, ?> map) {
				for (Object key : map.keySet()) {
					if (!KEYS.contains(String.valueOf(key))) {
						throw new IllegalArgumentException("subAgents에 '" + key + "'는 쓸 수 없는 키입니다(쓸 수 있는 키 = " + KEYS + "). 예: subAgents: {agents: [a-agent], background: true}");
					}
				}
				Object agents = map.get("agents");
				if (agents != null && !(agents instanceof List)) {
					throw new IllegalArgumentException("subAgents.agents는 Agent id 목록이어야 합니다. 예: agents: [a-agent, b-agent]");
				}
				Object background = map.get("background");
				if (background != null && !(background instanceof Boolean)) {
					throw new IllegalArgumentException("subAgents.background는 true 또는 false여야 합니다: " + background);
				}
				return new SubAgents(agents == null ? List.of() : toIds((List<?>) agents), Boolean.TRUE.equals(background));
			}
			throw new IllegalArgumentException("subAgents는 Agent id 목록이나 {agents: [...], background: true} 모양이어야 합니다: " + raw);
		}

		private static List<String> toIds(List<?> list) {
			List<String> ids = new ArrayList<>();
			for (Object item : list) {
				if (item == null) {
					throw new IllegalArgumentException("subAgents에 빈 id가 있습니다.");
				}
				ids.add(String.valueOf(item));
			}
			return ids;
		}
	}

	/**
	 * agent.execution 입니다.
	 *
	 * @param maxAttempts     답이 output 모양을 지키지 않았을 때 모두 몇 번까지 부를지입니다(onInvalidOutput: RETRY일 때만 씁니다). 비워두면 1입니다.
	 * @param timeoutSeconds  LLM 호출 한 번이 답을 기다리는 시간(초)입니다. 비워두면 provider 설정값을 씁니다.
	 * @param onInvalidOutput 답이 output 모양을 지키지 않았을 때의 동작입니다(RETRY / FAIL). 비워두면 FAIL입니다.
	 * @param maxToolCalls    이 Agent를 한 번 부르는 동안 Tool을 부를 수 있는 최대 횟수입니다. 비워두면 엔진 공통값을 씁니다.
	 * @param requiredTools   이 Agent를 한 번 부르는 동안 꼭 한 번 이상 성공해야 하는 Tool 이름입니다. 비워두면 검사하지 않습니다.
	 * @param requiredWrites  이 Agent를 한 번 부르는 동안 꼭 써야(고쳐야) 하는 파일입니다. 입력 속 파일 경로를 가리키는 표현식으로 적습니다
	 *                        (예: ${input.documents[0]}, ${input.base_dir}/01.md). 값이 목록이면 목록의 파일을 모두 써야 합니다. 비워두면 검사하지 않습니다.
	 * @param toolPrerequisites 먼저 성공해야 하는 Tool → 그 전에는 실행하지 않을 Tool들입니다(끝의 *는 앞부분 일치).
	 *                          예: {startSandboxServer: [dbQuery, "browser_*"]}. 비워두면 순서를 보지 않습니다.
	 * @param salvage           true면 Tool을 쓰다가 같은 호출 되풀이로 중단되거나 마지막 답이 JSON이 아니어서 실패했을 때, Tool 없이 한 번 더 불러
	 *                          그때까지 부른 Tool 기록만으로 답을 만들게 합니다. 읽고 확인만 하는 Agent(검증)에만 켭니다.
	 *                          파일을 고치는 Agent에 켜면 하지 않은 일을 했다고 답할 수 있습니다. 비워두면 false입니다.
	 * @param carryReasoningChars 답 글 없이 Tool만 부른 라운드의 긴 생각에서 다음 라운드에 남길 끝부분 글자 수입니다. 0은 남기지 않습니다. 비워두면 엔진 공통값을 씁니다.
	 * @param hiddenInputs    LLM에게 보내는 글에서 뺄 input 칸 이름입니다. 엔진이 미리 부르는 Tool에만 필요한 큰 값에 씁니다.
	 * @param preTools        LLM을 처음 부르기 전에 엔진이 대신 부르는 Tool들입니다. 적은 순서대로 부르고 결과를 사용자 메시지에 붙입니다. 비워두면 부르지 않습니다.
	 * @param writeScope      이 Agent가 파일을 써도 되는 곳입니다(WriteScopeEntry). 적으면 그 밖에 쓰는 Tool 호출은 실행하지 않습니다. 비워두면 막지 않습니다.
	 */
	public record Execution(Integer maxAttempts, Integer timeoutSeconds, String onInvalidOutput, Integer maxToolCalls, List<String> requiredTools,
		List<String> requiredWrites, Map<String, List<String>> toolPrerequisites, Boolean salvage,
		Integer carryReasoningChars, List<PreTool> preTools, List<String> hiddenInputs, List<WriteScopeEntry> writeScope) {
	}

	/**
	 * <pre>
	 * execution.writeScope의 한 항목입니다. 맡은 범위 밖의 파일을 고치며 상한까지 도는 일을 엔진이 막으려고 둡니다(runtime.agent.WriteScope).
	 * </pre>
	 *
	 * @param path  파일이나 폴더의 경로. 이 호출의 input만 읽는 표현식으로 적습니다(예: ${input.base_dir}/out/). /로 끝나면 폴더입니다.
	 * @param files 폴더일 때만: 그 폴더 아래에서 써도 되는 상대경로 목록을 가리키는 표현식(예: ${input.files}). 목록 안의 목록은 펼칩니다.
	 *              비우면 폴더 아래 전부를 허용합니다.
	 */
	public record WriteScopeEntry(String path, String files) {
	}

	/** 파일을 써도 되는 곳입니다(execution.writeScope). 적지 않았으면 빈 목록이고, 그때는 막지 않습니다. */
	public List<WriteScopeEntry> writeScope() {
		return this.execution == null || this.execution.writeScope() == null ? List.of() : this.execution.writeScope();
	}

	/**
	 * <pre>
	 * execution.preTools의 한 항목입니다.
	 * </pre>
	 *
	 * @param tool    부를 Tool 이름
	 * @param with    Tool 인자. 값의 표현식은 이 호출의 input만 읽습니다(예: ${input.base_dir}/files, ${input.revision:}).
	 * @param visible false면 이 Tool을 Agent에게 주지 않고 엔진만 부릅니다(tools.allowed에 없어도 됩니다). 비워두면 true이고 tools.allowed에 있어야 합니다.
	 */
	public record PreTool(String tool, Map<String, Object> with, Boolean visible) {

		/** Agent도 이 Tool을 부를 수 있는지입니다. 적지 않았으면 true입니다. */
		public boolean shownToAgent() {
			return this.visible == null || this.visible.booleanValue();
		}
	}

	/** LLM에게 보내는 글에서 뺄 input 칸 이름입니다(execution.hiddenInputs). 적지 않았으면 빈 목록입니다. */
	public List<String> hiddenInputs() {
		return this.execution == null || this.execution.hiddenInputs() == null ? List.of() : this.execution.hiddenInputs();
	}

	/** LLM을 처음 부르기 전에 엔진이 대신 부르는 Tool들입니다(execution.preTools). 적지 않았으면 빈 목록입니다. */
	public List<PreTool> preTools() {
		return this.execution == null || this.execution.preTools() == null ? List.of() : this.execution.preTools();
	}

	/** 실패했을 때 지금까지 부른 Tool 기록으로 답을 다시 만드는지입니다(execution.salvage). 적지 않았으면 false입니다. */
	public boolean salvage() {
		return this.execution != null && Boolean.TRUE.equals(this.execution.salvage());
	}

	/** 시스템 프롬프트 원문입니다(파일의 본문). */
	public String promptText() {
		return this.prompt;
	}

	/** model.provider 값을 소문자로 다듬어 돌려줍니다. 적지 않았으면 null입니다. */
	public String providerName() {
		return this.model == null || this.model.provider() == null || this.model.provider().isBlank() ? null : this.model.provider().trim().toLowerCase();
	}

	/** model.name 값입니다. 적지 않았으면 null입니다. */
	public String modelName() {
		return this.model == null || this.model.name() == null || this.model.name().isBlank() ? null : this.model.name().trim();
	}

	/** model.temperature 값입니다. 적지 않았으면 null입니다. */
	public Double temperature() {
		return this.model == null ? null : this.model.temperature();
	}

	/** model.maxTokens 값입니다. 적지 않았으면 null입니다. */
	public Integer maxTokens() {
		return this.model == null ? null : this.model.maxTokens();
	}

	/** model.softMaxTokens 값입니다. 적지 않았으면 null입니다. */
	public Integer softMaxTokens() {
		return this.model == null ? null : this.model.softMaxTokens();
	}

	/** model.reasoning 값을 소문자로 다듬어 돌려줍니다. 적지 않았으면 null입니다. */
	public String reasoningLevel() {
		if (this.model == null || this.model.reasoning() == null || this.model.reasoning().isBlank()) {
			return null;
		}
		return this.model.reasoning().trim().toLowerCase();
	}

	/** 이 Agent가 쓸 수 있는 Tool 이름 목록입니다. 비워뒀으면 빈 목록입니다. */
	public List<String> toolNames() {
		return this.tools == null || this.tools.allowed() == null ? List.of() : this.tools.allowed();
	}

	/** tools.allowed에 "*"를 적어 등록된 Tool을 전부 쓰겠다고 했는지 봅니다. */
	public boolean allowsAllTools() {
		return this.toolNames().contains(ALL_TOOLS);
	}

	/** 이 Agent가 꺼내 읽을 수 있는 Skill 이름 목록입니다. 비워뒀으면 빈 목록입니다. */
	public List<String> skillNames() {
		return this.skills == null || this.skills.allowed() == null ? List.of() : this.skills.allowed();
	}

	/** 시스템 프롬프트에 미리 넣어 둘 Skill 이름 목록입니다. 비워뒀으면 빈 목록입니다. */
	public List<String> preloadSkillNames() {
		return this.skills == null || this.skills.preload() == null ? List.of() : this.skills.preload();
	}

	/** 이 Agent가 일을 맡길 수 있는 Agent id 목록입니다. 비워뒀으면 빈 목록입니다. */
	public List<String> subAgentIds() {
		return this.subAgents == null || this.subAgents.agents() == null ? List.of() : this.subAgents.agents();
	}

	/** Sub Agent에게 기다리지 않고 일을 맡길 수 있는지(subAgents.background: true) 봅니다. */
	public boolean subAgentBackground() {
		return this.subAgents != null && Boolean.TRUE.equals(this.subAgents.background());
	}

	/** 이 Agent를 한 번 부르는 동안 Tool을 부를 수 있는 최대 횟수입니다. 적지 않았으면 null입니다. */
	public Integer maxToolCalls() {
		return this.execution == null ? null : this.execution.maxToolCalls();
	}

	/** 앞 라운드 생각에서 다음 라운드에 남길 끝부분의 글자 수입니다(execution.carryReasoningChars). 적지 않았으면 null입니다. */
	public Integer carryReasoningChars() {
		return this.execution == null ? null : this.execution.carryReasoningChars();
	}

	/** 한 번 부르는 동안 꼭 써야 하는 파일을 가리키는 표현식입니다(execution.requiredWrites). 적지 않았으면 빈 목록입니다. */
	public List<String> requiredWrites() {
		return this.execution == null || this.execution.requiredWrites() == null ? List.of() : this.execution.requiredWrites();
	}

	/** 먼저 성공해야 하는 Tool → 그 전에는 막을 Tool들입니다(execution.toolPrerequisites). 적지 않았으면 빈 맵입니다. */
	public Map<String, List<String>> toolPrerequisites() {
		return this.execution == null || this.execution.toolPrerequisites() == null ? Map.of() : this.execution.toolPrerequisites();
	}

	/** 한 번 부르는 동안 꼭 성공해야 하는 Tool 이름입니다(execution.requiredTools). 적지 않았으면 빈 목록입니다. */
	public List<String> requiredTools() {
		return this.execution == null || this.execution.requiredTools() == null ? List.of() : this.execution.requiredTools();
	}

	/** LLM 호출 한 번이 답을 기다리는 시간(초)입니다. 적지 않았으면 null입니다. */
	public Integer timeoutSeconds() {
		return this.execution == null ? null : this.execution.timeoutSeconds();
	}

	/**
	 * 답이 output 모양을 지키지 않았을 때 모두 몇 번까지 부를지입니다.
	 * onInvalidOutput이 RETRY가 아니면 항상 1입니다(다시 부르지 않습니다).
	 */
	public int maxAttempts() {
		if (this.execution == null || !ON_INVALID_RETRY.equalsIgnoreCase(this.execution.onInvalidOutput())) {
			return 1;
		}
		return this.execution.maxAttempts() == null ? 1 : Math.max(1, this.execution.maxAttempts().intValue());
	}

	/** 이 Agent가 output을 선언했는지 봅니다. SUPERVISOR/ROUTER step이 부르는 Agent는 선언하지 않아야 합니다. */
	public boolean declaresOutput() {
		return this.output != null;
	}

	/** 이 Agent가 받는 값의 JSON Schema입니다. input을 비워뒀으면 {type: string}입니다. */
	public Map<String, Object> inputSchema() {
		return (this.input == null ? SchemaDefinition.string() : this.input).schema();
	}

	/** 이 Agent가 돌려주는 값의 JSON Schema입니다. output을 비워뒀으면 {type: string}입니다. */
	public Map<String, Object> outputSchema() {
		return (this.output == null ? SchemaDefinition.string() : this.output).schema();
	}

}
