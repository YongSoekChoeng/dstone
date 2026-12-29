package net.dstone.ai.common.consts;

/**
 * <pre>
 * dstone-ai-engine 전체에서 함께 쓰는 상수 값들을 한 곳에 모아둔 클래스입니다. 
 * 설정 키 이름이나 특수한 예약어처럼, 여러 클래스가 똑같은 값을 정확히 맞춰 써야 하는 것들을 여기 모아두면, 
 * 값이 하나라도 바뀔 때 이 파일 하나만 고치면 되어서 실수를 줄일 수 있습니다.
 * </pre>
 */
public final class Constants {

	private Constants() {
	}

	/** 인증, 요청 횟수 제한, caller(호출 주체) 정보 전달과 관련된 상수들입니다(common.security 패키지가 사용합니다). */
	public static final class Security {
		/** API Key로 요청을 인증하는 필터(common.security.ApiKeyAuthFilter)가 사용하는 상수입니다. */
		public static final class Auth {
			public final static String PREFIX = "dstone.ai.security.auth";
			public final static String DEFAULT_HEADER_NAME = "X-API-Key";
		}

		/** 같은 caller가 짧은 시간 안에 너무 많이 요청하지 못하게 막는 필터(common.security.RateLimitFilter)가 사용하는 상수입니다. */
		public static final class RateLimit {
			public final static String PREFIX = "dstone.ai.security.ratelimit";
			public final static long DEFAULT_WINDOW_SECONDS = 60L;
			public final static int DEFAULT_LIMIT = 60;
		}

		/** 지금 요청을 보낸 caller가 누구인지 코드 어디서든 꺼내 쓸 수 있게 해주는 common.security.CallerContext가 사용하는 상수입니다. */
		public static final class Caller {
			public final static String REQUEST_ATTRIBUTE = "net.dstone.ai.security.caller";
			/** ChatClient의 Advisor 체인 안에서 caller 값을 읽을 때 쓰는 키입니다. 값을 저장하는 위치만 REQUEST_ATTRIBUTE와 다를 뿐, 담고 있는 값은 똑같습니다. */
			public final static String ADVISOR_CONTEXT_KEY = REQUEST_ATTRIBUTE;
		}

		/** API 키로 인증된 앱이 화면을 쓰는 사람(사용자)을 알려 줄 때 쓰는 헤더입니다(common.security.RequesterContext가 읽습니다). */
		public static final class Requester {
			/** 로그인 사용자 id(URL 인코딩). */
			public final static String USER_HEADER = "X-Dstone-User";
			/** 그 사용자가 관리자면 "true". 관리자는 다른 사람의 실행도 조작할 수 있습니다. */
			public final static String ADMIN_HEADER = "X-Dstone-User-Admin";
		}
	}

	/** 대화 이력을 Redis에 저장할 때 쓰는 키 이름과 관련된 상수입니다(common.session.RedisChatMemoryRepository이 사용합니다). */
	public static final class Session {
		public final static String KEY_PREFIX = "dstone:ai:session:";
		public final static String INDEX_KEY = KEY_PREFIX + "index";
	}

	/** Agent 호출(runtime.agent.AgentExecutor)이 쓰는 설정 키들입니다. */
	public static final class Agent {

		/** 부모 Agent 호출 한 번 안에서 Sub Agent를 부를 수 있는 최대 횟수 설정 키입니다(dstone.ai.agent.sub-agent.max-calls). */
		public final static String SUB_AGENT_MAX_CALLS = "dstone.ai.agent.sub-agent.max-calls";

		/** 위 설정이 없을 때 쓰는 값입니다. */
		public final static int DEFAULT_SUB_AGENT_MAX_CALLS = 10;

		/**
		 * Sub Agent를 백그라운드로 돌릴 때(subAgents.background: true) 쓰는 스레드 수 설정 키입니다(dstone.ai.agent.sub-agent.background-threads).
		 * 엔진 전체가 이 스레드들을 함께 씁니다. 다 차 있으면 새로 맡긴 일은 빈 스레드가 생길 때까지 줄을 서서 기다립니다.
		 */
		public final static String SUB_AGENT_BACKGROUND_THREADS = "dstone.ai.agent.sub-agent.background-threads";

		/** 위 설정이 없을 때 쓰는 값입니다. */
		public final static int DEFAULT_SUB_AGENT_BACKGROUND_THREADS = 4;

		/** Agent 호출 한 번 안에서 Tool을 부를 수 있는 최대 횟수 설정 키입니다(dstone.ai.agent.tool.max-calls). Agent의 execution.maxToolCalls가 있으면 그 값이 이깁니다. */
		public final static String TOOL_MAX_CALLS = "dstone.ai.agent.tool.max-calls";

		/** 위 설정이 없을 때 쓰는 값입니다. */
		public final static int DEFAULT_TOOL_MAX_CALLS = 100;

		/**
		 * Agent 호출 한 번 안에서 온전히 들고 다닐 Tool 결과의 글자 수 설정 키입니다(dstone.ai.agent.tool.keep-result-chars).
		 * 넘으면 오래된 결과부터 앞부분만 남깁니다. 0이면 줄이지 않습니다.
		 */
		public final static String TOOL_KEEP_RESULT_CHARS = "dstone.ai.agent.tool.keep-result-chars";

		/** 위 설정이 없을 때 쓰는 값입니다. */
		public final static int DEFAULT_TOOL_KEEP_RESULT_CHARS = 200000;

		/**
		 * 낡은 스냅샷 줄이기(common.advisors.SnapshotTrimAdvisor)의 설정 키입니다(dstone.ai.agent.tool.snapshot.*).
		 * enabled=false면 끕니다. tools는 대상 Tool 이름(쉼표, *), section-start/section-end는 스냅샷 구획의 시작 줄과 다음 구획 줄의 앞 글자,
		 * keep은 원문으로 둘 최근 스냅샷 수, min-chars보다 작은 구획은 스냅샷으로 치지 않습니다.
		 */
		public final static String TOOL_SNAPSHOT_ENABLED = "dstone.ai.agent.tool.snapshot.enabled";
		public final static String TOOL_SNAPSHOT_TOOLS = "dstone.ai.agent.tool.snapshot.tools";
		public final static String TOOL_SNAPSHOT_SECTION_START = "dstone.ai.agent.tool.snapshot.section-start";
		public final static String TOOL_SNAPSHOT_SECTION_END = "dstone.ai.agent.tool.snapshot.section-end";
		public final static String TOOL_SNAPSHOT_KEEP = "dstone.ai.agent.tool.snapshot.keep";
		public final static String TOOL_SNAPSHOT_MIN_CHARS = "dstone.ai.agent.tool.snapshot.min-chars";
		/** 위 설정이 없을 때 쓰는 값입니다(지금 쓰는 브라우저 MCP의 결과 모양). */
		public final static String DEFAULT_TOOL_SNAPSHOT_TOOLS = "browser_*";
		public final static String DEFAULT_TOOL_SNAPSHOT_SECTION_START = "### Snapshot";
		public final static String DEFAULT_TOOL_SNAPSHOT_SECTION_END = "### ";
		public final static int DEFAULT_TOOL_SNAPSHOT_KEEP = 1;
		public final static int DEFAULT_TOOL_SNAPSHOT_MIN_CHARS = 500;

		/**
		 * Agent 호출 한 번 안에서 이미 읽은 파일 범위를 다시 읽지 못하게 막을지 정하는 설정 키입니다(dstone.ai.agent.tool.reread-guard, 기본 true).
		 * 막으면 Tool을 실행하지 않고 "앞의 결과를 보라"는 안내를 돌려줍니다(runtime.agent.RereadGuardCallback).
		 * 이미 받은 Skill을 또 부르는 것도 같은 설정으로 막습니다(runtime.agent.SkillTool).
		 */
		public final static String TOOL_REREAD_GUARD = "dstone.ai.agent.tool.reread-guard";

		/**
		 * 같은 Tool을 같은 인자로 연달아 불러 결과까지 똑같을 때, 몇 번째부터 결과 대신 안내를 줄지 정하는 설정 키입니다
		 * (dstone.ai.agent.tool.repeat-guard.notice-at). 0이면 안내하지 않습니다(runtime.agent.RepeatCallGuardCallback).
		 */
		public final static String TOOL_REPEAT_NOTICE_AT = "dstone.ai.agent.tool.repeat-guard.notice-at";

		/** 위 설정이 없을 때 쓰는 값입니다. */
		public final static int DEFAULT_TOOL_REPEAT_NOTICE_AT = 3;

		/**
		 * 같은 Tool을 같은 인자로 연달아 불러 결과까지 똑같을 때, 몇 번째에 그 Agent 호출을 "반복 호출"로 중단할지 정하는 설정 키입니다
		 * (dstone.ai.agent.tool.repeat-guard.fail-at). 0이면 중단하지 않습니다(runtime.agent.RepeatCallGuardCallback).
		 */
		public final static String TOOL_REPEAT_FAIL_AT = "dstone.ai.agent.tool.repeat-guard.fail-at";

		/** 위 설정이 없을 때 쓰는 값입니다. */
		public final static int DEFAULT_TOOL_REPEAT_FAIL_AT = 5;

		/**
		 * 앞 라운드 답에 붙은 추론 글(reasoning)을 다음 LLM 호출에 다시 보낼지 정하는 설정 키입니다(dstone.ai.agent.keep-reasoning, 기본 false).
		 * false면 보내기 직전에 뺍니다(common.advisors.ReasoningStripAdvisor).
		 */
		public final static String KEEP_REASONING = "dstone.ai.agent.keep-reasoning";
		/** 엔진이 미리 부른 Tool(execution.preTools) 하나의 결과를 사용자 메시지에 붙일 때의 글자 수 상한 설정 키입니다. */
		public static final String PRE_TOOLS_MAX_CHARS = "dstone.ai.agent.pre-tools.max-chars";
		public static final int DEFAULT_PRE_TOOLS_MAX_CHARS = 8000;
		/** 추론 글을 뺄 때, 긴 생각에서 다음 라운드에 남길 끝부분의 글자 수를 정하는 설정 키입니다(dstone.ai.agent.carry-reasoning-chars, 0은 끔). */
		public final static String CARRY_REASONING_CHARS = "dstone.ai.agent.carry-reasoning-chars";
		/** carry-reasoning-chars를 적지 않았을 때의 값입니다. */
		public final static int DEFAULT_CARRY_REASONING_CHARS = 1500;
		/** 출력 한도에 걸려 답도 Tool 호출도 없이 끝난 라운드를 한 번 다시 부를지(기본 true, common.advisors.RunawayRetryAdvisor)입니다. */
		public final static String RUNAWAY_RETRY = "dstone.ai.agent.runaway-retry";
		/** 생각이 같은 내용을 되풀이하면 답이 끝나기 전에 끊을지(기본 true, common.llm.ChatStreamInterceptor)입니다. runaway-retry가 false면 이것도 쓰지 않습니다. */
		public final static String LOOP_CUT = "dstone.ai.agent.loop-cut";
		/** 본문과 함께 또 불러도 달라질 것이 없는 Tool 호출만 덧붙인 응답을 그 자리에서 끝낼지(기본 true, common.advisors.RedundantToolCallAdvisor)입니다. */
		public final static String REDUNDANT_TOOL_END = "dstone.ai.agent.redundant-tool-end";
	}

	/** Tool을 caller별로 허용/차단하는 설정 키의 접두사(prefix)들입니다(common.config.ConfigTool과 tools 패키지 아래의 각 Tool이 사용합니다). */
	public static final class Tool {

		/** caller별로 어떤 Tool을 쓸 수 있는지 정하는 화이트리스트 설정 키입니다(dstone.ai.tool.allowed-by-caller, common.config.ConfigTool이 사용합니다). */
		public final static String POLICY_PREFIX = "dstone.ai.tool";

		/**
		 * <pre>
		 * Tool에 넘기는 ToolContext에 "어느 Workflow 실행의 어느 step이 부른 것인지"를 싣는 키입니다(runtime.tool.StepRef).
		 * 파일 Tool이 어떤 파일을 읽고 썼는지 step별로 기록할 때 씁니다(runtime.workflow.file.WorkFlowFileRecorder).
		 * 채팅 API처럼 Workflow 밖에서 부르면 이 키가 없습니다.
		 * </pre>
		 */
		public final static String CONTEXT_EXECUTION_ID = "net.dstone.ai.workflow.executionId";
		/** 위와 같은 용도로 step id를 싣는 키입니다. */
		public final static String CONTEXT_STEP_ID = "net.dstone.ai.workflow.stepId";
		/** TOOL step이 Tool을 직접 부른 호출임을 싣는 키입니다(LLM이 고른 호출에는 없습니다). */
		public final static String CONTEXT_DIRECT_CALL = "net.dstone.ai.tool.directCall";
		/** ToolContext에 실리는 forEach 반복 순번(forEach 반복에서만) */
		public final static String CONTEXT_ITERATION = "net.dstone.ai.workflow.iteration";
		/** forEach 항목의 id(항목이 맵이고 id 필드가 있을 때) */
		public final static String CONTEXT_ITEM_ID = "net.dstone.ai.workflow.itemId";

		/** 셸 스크립트를 실행하는 Tool(tools.shell.ShellExecTool)의 설정 키 접두사입니다. */
		public static final class Shell {
			public final static String PREFIX = "dstone.ai.tool.shell";
		}

		/** 파이썬 스크립트를 실행하는 Tool(tools.python.PythonExecTool)의 설정 키 접두사입니다. */
		public static final class Python {
			public final static String PREFIX = "dstone.ai.tool.python";
		}

		/** 외부 HTTP 주소를 호출하는 Tool(tools.http.HttpCallTool)의 설정 키 접두사입니다. */
		public static final class Http {
			public final static String PREFIX = "dstone.ai.tool.http";
		}

		/** Jenkins Job을 REST API로 원격 기동하는 Tool(tools.jenkins.JenkinsTriggerBuildTool)의 설정 키 접두사입니다. */
		public static final class Jenkins {
			public final static String PREFIX = "dstone.ai.tool.jenkins";
		}

		/** 파일을 읽고 쓰는 Tool(tools.file.FileTool)의 설정 키 접두사입니다. */
		public static final class File {
			public final static String PREFIX = "dstone.ai.tool.file";
		}

		/** 비밀값 자리표시자 ${secret:...}를 쓸 수 있는 Tool 목록(쉼표로 구분, runtime.tool.ToolCallGate)의 설정 키입니다. */
		public static final class Secret {
			public final static String ALLOWED_TOOLS = "dstone.ai.tool.secret.allowed-tools";
		}

		/** 원본 + 개발 결과로 임시 시험 서버를 띄우고 내리는 서비스(tools.build.TestServerService)의 설정 키 접두사입니다. */
		public static final class TestServer {
			public final static String PREFIX = "dstone.ai.tool.test-server";
		}

		/** 서버를 띄우지 않고 형식 오류를 찾는 Tool(tools.build.StaticCheckTool)의 설정 키 접두사입니다. */
		public static final class StaticCheck {
			public final static String PREFIX = "dstone.ai.tool.static-check";
		}

		/** 등록해 둔 DB를 조회하는 Tool(tools.db.DbQueryTool)의 설정 키 접두사입니다. */
		public static final class Db {
			public final static String PREFIX = "dstone.ai.tool.db";
		}

		/** dstone-knowledge(Java 분석 결과/문서 검색 서버)에 물어보는 Tool(tools.knowledge.KnowledgeTool, KnowledgeDocTool)의 설정 키 접두사입니다. */
		public static final class Knowledge {
			public final static String PREFIX = "dstone.ai.tool.knowledge";
		}
	}

	/** Workflow를 실행하는 엔진(runtime.workflow.WorkFlowExecutor, api.service.WorkFlowExecutionService)이 사용하는 상수들입니다. */
	public static final class WorkFlow {
		/** 디폴트 Max Step 실행 횟수 */
		public final static int DEFAULT_MAX_ITERATIONS = 10;
		/** step의 next/onFailure/routes에 적어서 "여기서 Workflow를 성공으로 끝낸다"를 뜻하는 예약어입니다. */
		public final static String END_SENTINEL = "END";
		/** step의 next/onFailure/routes에 적어서 "여기서 Workflow를 실패로 끝낸다"를 뜻하는 예약어입니다. */
		public final static String FAIL_SENTINEL = "FAIL";
		/** step의 next/onFailure/routes에 적어서 "여기서 Workflow를 종료한다(실패가 아니라 사람이나 흐름이 그만두기로 한 것)"를 뜻하는 예약어입니다. 실행 상태는 CANCELLED(화면에서는 '종료')가 됩니다. */
		public final static String STOP_SENTINEL = "STOP";
		/** step의 forEach로 반복 실행할 때(StepDefinition.itemKeyOf 참고), itemVariable을 따로 지정하지 않았다면 각 반복의 항목을 담는 기본 변수 이름입니다(${item}). */
		public final static String DEFAULT_ITEM_VARIABLE_KEY = "item";
		/** sequential: true인 forEach에서, 이번 반복 앞에서 끝난 반복들의 결과(리스트)를 담는 변수 이름입니다(${previous}). */
		public final static String PREVIOUS_VARIABLE_KEY = "previous";
		/** workflow.settings.onError에 적을 수 있는 값입니다. 지금은 "그 자리에서 실패로 끝낸다" 하나뿐입니다. */
		public final static String ON_ERROR_STOP = "STOP";

		/**
		 * <pre>
		 * Workflow 실행 컨텍스트(runtime.workflow.execution.WorkFlowContext)의 모양을 정하는 이름들입니다.
		 * 컨텍스트는 아래 모양의 트리 하나이고, YAML의 "${ ... }" 표현식은 이 트리에서 input과 state를 읽습니다.
		 *
		 * input:      요청의 input 값 그대로(workflow.input 모양)         ← "${input}", "${input.필드}"
		 * state:      step이 save로 저장한 값들({ 이름: 값 })          ← "${state.이름}", "${state.이름.필드}"
		 * approvals:  { stepId: { decision, approver, comment } }        ← 엔진 내부용 승인 결정 수신함(표현식에는 보이지 않음)
		 * definition: { id, version }                                    ← 이 실행을 시작한 Workflow 정의의 버전(표현식에는 보이지 않음)
		 * </pre>
		 */
		public static final class Context {
			/** 사용자가 Workflow를 실행할 때 넘긴 값이 들어가는 루트입니다(${input}). YAML의 workflow.input과 같은 이름입니다. */
			public final static String INPUT = "input";
			/** step들이 save로 저장한 값이 이름별로 쌓이는 루트입니다(${state.이름}). */
			public final static String STATE = "state";
			/** APPROVAL step별로 사람이 내린 결정을 담아두는 루트입니다. 표현식에서는 보이지 않습니다. */
			public final static String APPROVALS = "approvals";
			/** 이 실행을 시작한 Workflow 정의의 id와 version을 담아두는 루트입니다. 표현식에서는 보이지 않습니다. */
			public final static String DEFINITION = "definition";
			/** 지금 차례인 step의 id입니다(엔진 내부용). 재개할 자리를 찾을 때 씁니다. */
			public final static String CURRENT_STEP = "currentStep";
			/** 실행 중에 내려진 결정(APPROVAL의 승인, SUPERVISOR의 판정)이 오래된 것부터 쌓이는 루트입니다(${decisions}). */
			public final static String DECISIONS = "decisions";
			/** 지금 step으로 오게 만든 마지막 결정입니다(${arrival}). LLM을 부르는 step이 성공하면 비웁니다. */
			public final static String ARRIVAL = "arrival";
			/** 띄웠지만 아직 결과를 합치지 못한 뒤에서 도는 묶음의 첫 step id 목록 */
			public final static String BACKGROUND = "background";
			/** 지금 step에 어느 step에서 어떤 길로 왔는지입니다({step, via}, 엔진 내부용). 실행 이력의 ARRIVED_FROM·ARRIVED_VIA로 남깁니다. */
			public final static String ARRIVED_FROM = "arrivedFrom";
			/** step의 횟수 한도(limit)를 센 값입니다({stepId: {route, count, scope, message}}, 엔진 내부용). */
			public final static String LIMITS = "limits";
		}

		/**
		 * <pre>
		 * step이 저장하는 "무엇"의 이름들입니다. StepDefinition.output()이 이 이름 → state 이름 맵을 만듭니다.
		 *
		 *   YAML 키                이름     저장되는 값
		 *   save: analysis         result   이 step이 돌려준 값 전체
		 *   saveInput: sentInput   input    이 step이 실제로 받은 입력(with 표현식을 계산한 뒤의 값)
		 *   saveError: lastError   error    실패 사유(성공이면 null)
		 *   saveEach: copied       items    forEach step만: 반복마다 {item, input, result, error, success} 한 건씩
		 * </pre>
		 */
		public static final class Output {
			/** 이 step이 돌려준 값입니다. 모양은 부른 대상(Agent output, Tool 응답)이나 step 종류가 정합니다. */
			public final static String RESULT = "result";
			/** 이 step이 실제로 받은 입력입니다. */
			public final static String INPUT = "input";
			/** 실패했을 때의 사유입니다(성공이면 null). */
			public final static String ERROR = "error";
			/**
			 * forEach step에서만 씁니다. 반복마다 한 건씩, 무엇으로 돌았고 어떻게 됐는지를 묶은 목록입니다:
			 * [{item: forEach 목록의 그 항목, input: 실제로 받은 입력, result: 돌려준 값, error: 실패 사유, success: 성공 여부}]
			 */
			public final static String ITEMS = "items";
			/** Agent가 Tool 호출 한도를 다 쓰고 마무리했을 때의 알림입니다(아니면 null). AGENT step의 saveNotice로 저장합니다. */
			public final static String NOTICE = "notice";
		}
	}

	/**
	 * <pre>
	 * TOOL step(runtime.step.ToolStepExecutor)이 Tool의 성공/실패를 판정할 때 쓰는 문자열 규칙입니다.
	 * Tool이 runtime.tool.ToolOutcome(성공 여부를 명확히 담은 값)을 돌려주지 않고 평범한 문자열을
	 * 돌려준 경우에만 이 규칙이 쓰입니다: 그 문자열이 "실패: ..."로 시작하면 실패로, 아니면 성공으로
	 * 봅니다. Tool의 동작이 자바 코드로 정해져 있는 경우(SqlSyntaxTool 등)에는 이 방식도 비교적
	 * 안전하지만, 컴파일 시점에 강제되는 규칙이 아니라 사람이 접두사를 정확히 맞춰 써야 하는 방식이므로,
	 * 새로 Tool을 만들 때는 ToolOutcome을 쓰는 쪽을 권장합니다. SUPERVISOR step은 이 문자열 방식을
	 * 아예 쓰지 않습니다 - LLM이 자유롭게 쓴 글에 문자열 비교를 적용하는 건 안전하지 않기 때문에,
	 * 처음부터 {pass, reason} 모양의 JSON 응답(runtime.step.SupervisorStepExecutor)만 사용합니다.
	 * </pre>
	 */
	public static final class Outcome {
		public final static String FAIL_PREFIX = "실패";
	}

	/** common.config.ConfigMcp가 MCP 서버(STDIO)를 실제로 띄울 때 쓰는 상수입니다. */
	public static final class Mcp {
		/**
		 * <pre>
		 * STDIO MCP 서버를 실행하는 커맨드 앞에 덧붙일 접두사를, System 프로퍼티(conf/env.properties
		 * 관례 - DstoneAiEngineApplication.setSysProperties() 참고) 이름으로 지정해 둔 키입니다.
		 * Linux/WSL/k8s에서는 이 값을 아예 안 정해도(System.getProperty가 null) npx 같은 스크립트를
		 * ProcessBuilder가 바로 실행할 수 있어서 문제가 없습니다. 반면 Windows에서는 npx가 실제로는
		 * npx.cmd(배치 스크립트)라서, cmd.exe 없이 ProcessBuilder가 곧바로 실행시키려 하면 "지정된
		 * 파일을 찾을 수 없습니다"(CreateProcess error=2)로 항상 실패합니다 - .cmd/.bat 파일은
		 * 원래 cmd.exe가 해석해 줘야 실행되는 것이지, 그 자체로 독립 실행 파일이 아니기 때문입니다.
		 * 그래서 Windows용 conf/env.properties에는 이 값을 "cmd.exe /c"로 채워 둔다 - ConfigMcp가
		 * 이 값을 공백으로 쪼개서 실제 커맨드/인자 맨 앞에 그대로 이어 붙입니다.
		 * </pre>
		 */
		public final static String STDIO_COMMAND_PREFIX_PROPERTY = "MCP_STDIO_COMMAND_PREFIX";
	}

	/**
	 * <pre>
	 * common.loader.YamlDefinitionLoader가 Workflow/Agent/McpServer 정의 파일들을 찾을 때 쓰는 위치입니다.
	 * 정의 파일은 모두 정의 폴더(설정 dstone.ai.definition.location, 기본값은 conf/definitions) 아래에 두고, 종류는 폴더로 구분합니다.
	 *   workflows/**\/*.yml            Workflow 하나에 파일 하나
	 *   agents/**\/*.md                Agent 하나에 파일 하나(머리말 = 설정, 본문 = 시스템 프롬프트)
	 *   mcp/**\/*.yml                  MCP 서버 하나에 파일 하나
	 * 패턴 안의 "**"는 하위 디렉토리를 몇 단계든 자유롭게 포함한다는 뜻입니다. 그래서 workflows/agents/mcp 폴더
	 * 바로 아래에 파일을 두어도 되고, workflows/billing/*.yml 처럼 원하는 이름의 서브 디렉토리를 만들어서 관리해도 똑같이 인식됩니다.
	 * 정의 폴더가 jar 밖에 있어서 화면(Workflow 디자이너, static/ai/designer)에서 고쳐 저장할 수 있고, 엔진을 다시 띄우지 않고 다시 읽을 수 있습니다.
	 * 아래 경로는 모두 정의 폴더 기준의 상대 경로입니다.
	 * </pre>
	 */
	public static final class Definition {
		/** 정의 폴더 위치를 담는 설정 키입니다. 예: file:${APP_CONF_DIR}/definitions */
		public final static String LOCATION_PROPERTY = "dstone.ai.definition.location";
		/** 화면에서 정의 파일을 고쳐 저장할 수 있는지 정하는 설정 키입니다(기본값 false). 끄면 조회와 다시 읽기만 됩니다. */
		public final static String EDIT_ENABLED_PROPERTY = "dstone.ai.definition.edit-enabled";
		public final static String WORKFLOW_DIR = "workflows";
		public final static String WORKFLOW_SUFFIX = ".yml";
		public final static String AGENT_DIR = "agents";
		public final static String AGENT_SUFFIX = ".md";
		public final static String MCP_DIR = "mcp";
		public final static String MCP_SUFFIX = ".yml";
		/** Skill 하나는 skills/<폴더>/<Skill 이름>/SKILL.md 파일 하나입니다. 같은 폴더의 다른 파일은 Agent가 readFile로 읽는 참고 자료입니다. */
		public final static String SKILL_DIR = "skills";
		public final static String SKILL_FILE = "SKILL.md";
		/** Skill 폴더에 두는 화면 점검 규칙 파일입니다. Agent가 아니라 checkSources(tools.build.ScreenCheck)가 읽으므로 참고 자료로 치지 않습니다. */
		public final static String SCREEN_CHECK_FILE = "screen-check.yml";
		/** Workflow 파일 옆에 두는, 화면의 노드 위치를 담은 파일의 꼬리입니다(예: sample-chain.yml → sample-chain.layout.json). 엔진은 읽지 않습니다. */
		public final static String LAYOUT_SUFFIX = ".layout.json";
	}

}
