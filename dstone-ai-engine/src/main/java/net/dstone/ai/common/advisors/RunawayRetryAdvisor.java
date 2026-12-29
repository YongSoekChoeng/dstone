package net.dstone.ai.common.advisors;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;

import net.dstone.ai.runtime.metrics.GuardCounter;
import net.dstone.ai.common.definition.agent.AgentDefinition;
import net.dstone.ai.common.llm.ChatStreamInterceptor;
import net.dstone.ai.common.llm.RepeatedText;
import net.dstone.common.utils.ConvertUtil;

/**
 * <pre>
 * 모델이 같은 생각을 되풀이하다 출력 한도에 걸려 아무것도 못 하고 끝난 라운드를, 그 자리에서 한 번 다시 부르는 Advisor입니다.
 *
 * 왜 필요한가:
 * 2026-11-22 실행 f2cf12b3에서 문제 해결 Agent가 원인 하나(세션 설정 누락)를 찾은 뒤 그 두 문장을 수백 번 되풀이했습니다.
 * 255초, 출력 60,000토큰을 쓰고 출력 한도(finishReason=LENGTH)에 걸려 답도 Tool 호출도 없이 끝났습니다.
 * 엔진은 그것을 step 실패로 처리했고, 찾은 내용과 그때까지 읽은 파일·DB 결과가 모두 버려졌습니다.
 * AgentExecutor.call()의 재시도는 대화를 처음부터 다시 시작하므로 같은 조사를 되풀이합니다.
 *
 * 무엇을 하는가:
 * Tool 고리(ToolCallingAdvisor) 안쪽에서 라운드마다 돕니다. 모델의 답이 "LENGTH + 답 글 없음 + Tool 호출 없음"이면
 * 그 답을 Tool 고리에 넘기지 않고 버린 뒤, 같은 대화(앞 라운드의 Tool 결과 그대로)에 엔진 안내 한 줄을 붙여 한 번 더 부릅니다.
 * 안내에는 버린 생각의 앞부분을 짧게 붙입니다. 거기에 이미 찾은 내용이 있는 경우가 많기 때문입니다.
 * 안내를 붙여 다시 부르는 것은 라운드마다 한 번, Agent 호출 한 번에 세 번까지입니다(이 Advisor는 호출마다 새로 만듭니다).
 * 다시 불러도 같으면 그 답을 그대로 넘기고, 지금처럼 AgentExecutor가 실패로 처리합니다.
 * 안내 줄은 다시 부르는 이번 요청에만 붙습니다. Tool 고리가 들고 있는 대화와 대화 기억(Redis)은 바꾸지 않습니다.
 *
 * 생각만 하고 빈 답으로 끝난 라운드(2026-12-11):
 * 모델이 추론 글에 "이제 최종 답을 쓰자"까지 적고는 답 글도 Tool 호출도 없이 정상 종료(STOP)하는 일이 있습니다.
 * 검증 Agent가 확인을 거의 다 하고 이렇게 끝나면 AgentExecutor가 처음부터 다시 불러, 20분 넘게 쓰고 확인 결과가 0건이었습니다
 * (2026-12-11 실행 c55b2e25). 그래서 같은 대화에 추론 글의 끝부분을 붙여 한 번 더 부릅니다. Tool을 수십 번 부르는 긴 작업에서는 이런 라운드가 여러 번 나올 수 있어
 * Agent 호출 한 번에 세 번까지이고(검증 Agent가 한 번 살아난 뒤 90초 만에 다시 빈 답을 냈습니다. 실행 361f91f5),
 * 추론 글이 없으면 하지 않습니다(이어 쓸 내용이 없으므로 지금처럼 AgentExecutor가 처리합니다).
 *
 * 빈 답도 조건을 바꿔 다시 부릅니다(2026-12-21):
 * 안내만 붙이고 같은 온도·같은 추론 세기로 다시 불렀더니 같은 고민으로 또 빈 답이 나왔습니다(하루 14번, 실행 2baef675).
 * 그래서 맴돎과 같은 방법을 씁니다. 첫 재시도는 온도를 1.0으로 올리고 추론 세기를 한 단계 낮추며, 그 Agent 호출의 남은 라운드도 온도 1.0으로 부릅니다.
 * 같은 호출의 두 번째부터는 추론을 끕니다(생각의 끝부분은 안내에 붙어 있어 결론은 남습니다). 앞에서 맴돈 적이 있으면 첫 재시도부터 끕니다.
 * 버린 빈 답·맴돈 라운드의 요청(메시지와 옵션)은 "-SILENT-request.json"·"-RUNAWAY-request.json"으로 같은 폴더에 남겨,
 * 실제 실행 없이 같은 요청을 다시 보내 비교할 수 있게 합니다. 머리말·키는 넣지 않습니다.
 *
 * 인자를 쓰다 잘린 Tool 호출은 실행하지 않습니다(2026-12-28):
 * 원래 상한에서도 Tool 호출을 쓰다 한도에 걸리면 마지막 호출의 인자가 중간에 끊겨 있습니다. 그대로 실행하면 깨진 인자로 실패하거나,
 * 끊긴 데까지만 파일에 쓰일 수 있습니다. 그래서 그 라운드를 버리고 "나눠서 부르라"는 안내를 붙여 다시 부르고(Agent 호출에 최대 2번),
 * 그래도 잘리면 Tool 호출을 뺀 응답을 넘겨 AgentExecutor가 출력 한도 실패로 끝내게 합니다.
 *
 * 작은 상한부터 써 보기(model.softMaxTokens, 2026-12-10):
 * Agent에 softMaxTokens가 있으면 라운드를 그 상한으로 부릅니다. 그 상한에 걸리면(LENGTH) 그 라운드는 버리고
 * 원래 상한(model.maxTokens, 없으면 provider 설정)으로 다시 부릅니다.
 * 다시 부를 때는 "생각은 짧게" 안내를 붙이지 않습니다. 작은 상한에서는 맴돈 것인지 깊게 생각하던 중인지 가릴 수 없어, 깊은 추론을
 * 얕게 만들 수 있기 때문입니다. 대신 버린 생각의 끝부분을 붙여 거기서 이어 가게 합니다(2026-12-21). 같은 요청만 다시 보내면 1~2만 토큰을
 * 들인 생각을 처음부터 다시 했습니다(실행 2baef675: 시나리오 쓰기 25라운드 가운데 7라운드가 이렇게 버려져 12분이 넘었습니다).
 * 원래 상한에서도 맴돌면 그때 위의
 * "안내 붙여 한 번 더"가 지금처럼 돕니다. 답이나 Tool 호출 인자를 쓰다 잘린 것도 잘린 답을 쓰지 않고 같은 방식으로 다시 부릅니다.
 * 정상 답은 늘 원래 상한 안에서, 지금과 같은 조건으로 받으므로 답의 품질은 그대로입니다. 판정·리뷰 Agent는 정상 라운드가 1.5만 토큰 안팎인데
 * 맴돌면 6만 토큰을 다 쓸 때까지 3분 넘게 기다렸습니다(2026-12-10 하루 6만 토큰 라운드 20번, 58분).
 *
 * 버린 라운드는 LLM 로그 폴더에 "-RUNAWAY.log"로 남깁니다(추론 글의 앞과 끝, 출력 토큰).
 * 되풀이가 눈에 보이면 똑같이 다시 보내지 않습니다(2026-12-18):
 * 작은 상한에 걸린 라운드의 추론 글 끝부분이 같은 문장의 반복이면(isRepetitive), 원래 상한으로 같은 요청을 보내는 대신
 * 안내와 "반복을 뺀 추론 글의 끝"을 붙여 부릅니다. 반복이 시작되기 전에 낸 결론이 거기에 있습니다. 2026-12-18 따라가 보기 Agent는
 * 결론을 앞에서 이미 내고도 되풀이했고, 똑같이 다시 보낸 라운드가 178초와 6만 토큰을 더 쓰고 버려졌습니다.
 * 이것은 위의 "안내 붙여 한 번 더"를 쓴 것으로 치지 않아, 뒤 라운드에서 또 맴돌면 그 한 번이 남아 있습니다.
 * 반복이 보이지 않으면 깊게 생각하던 중일 수 있으므로 생각의 끝만 붙여 이어 가게 합니다.
 *
 * 되풀이한 라운드는 조건도 바꿔 부릅니다(2026-12-20):
 * 안내만 붙이고 추론 세기와 상한을 그대로 두었더니 또 맴돌아 6만 토큰을 더 썼습니다(실행 bdc3c189, 137초씩 세 번).
 * 그래서 되풀이가 보이면 추론 세기를 한 단계 낮추고(high → medium → low), 작은 상한이 있으면 그 상한으로 한 번 더 부릅니다.
 * 거기서도 걸리면 원래 상한으로 올려 마지막으로 한 번 부릅니다. 낮추는 것은 다시 부르는 요청뿐이고 다음 라운드는 원래 세기입니다.
 * 추론 세기를 단계로 받는 openai 옵션에서만 낮춥니다. 반복이 보이지 않는 라운드는 깊게 생각하던 중일 수 있어 세기를 바꾸지 않습니다.
 *
 * 맴돎은 우연히 걸립니다(2026-12-21):
 * 맴돈 요청 넷을 그대로 세 번씩 다시 보냈더니 12번 중 9번이 정상으로 끝났고, 온도(temperature)를 1.0으로 올려 보낸 24번은 모두 정상이었습니다.
 * 그래서 맴돈 라운드를 다시 부를 때 온도를 1.0으로 올리고, 그 Agent 호출의 남은 라운드도 1.0으로 부릅니다. 다시 부른 라운드만 올렸더니
 * 다음 라운드가 낮은 온도로 돌아가 같은 고민에서 또 맴돌았습니다. 추론 세기는 다시 부르는 요청만 낮춥니다.
 * 맴돌지 않은 호출은 올리지 않습니다(생각이 길어져 전체 시간이 줄지 않았습니다).
 * 같은 호출에서 또 맴돌면 다시 부르는 요청은 추론을 끕니다(none). 조사와 생각은 앞에서 했고, 반복을 뺀 생각의 끝이 안내에 붙으므로
 * 남은 일은 그 결론으로 답을 쓰거나 Tool을 부르는 것입니다. 추론을 끄고 다시 보낸 12번은 맴돌지 않았습니다.
 * 처음부터 끄지는 않습니다(확인하지 않은 값으로 답을 채웠습니다).
 * 또 한 번 맴돌았다고 남은 라운드까지 원래 상한으로
 * 올리지 않습니다. 전에는 올린 뒤에 또 맴돌 때마다 6만 토큰(약 3분)을 다 썼고, 다시 부를 기회도 호출에 한 번뿐이라 두 번째에는 실패했습니다.
 * 뒤 라운드를 원래 상한으로 부르는 것은 작은 상한이 실제로 모자랐을 때뿐입니다. 곧, 답이나 Tool 인자를 쓰다 잘렸거나,
 * 원래 상한으로 다시 부른 라운드가 작은 상한보다 긴 출력으로 정상으로 끝났을 때입니다.
 *
 * 빈 답으로 끝나 버린 라운드는 "-SILENT.log"로 남기고, 추론 글 안에 Tool 호출 모양(<tool_call>, "name"/"arguments")이 몇 곳 있는지 적습니다.
 * 생각 칸에 Tool 호출을 적고 끝냈는지, 결론만 적고 끝냈는지 가리려는 것입니다(2026-12-14 영향도 분석에서 138초짜리 라운드를 버렸지만
 * 어느 쪽인지 알 수 없었습니다. 실행 f4945b4e).
 * LlmLoggerAdvisor는 Tool 고리 바깥에 있어서 버린 응답을 보지 못합니다. 남기지 않으면 맴돈 이유를 나중에 볼 길이 없습니다
 * (2026-12-03 실행 b48716d5: 아키텍처 설계가 네 번 맴돌았지만 무엇을 되풀이했는지 알 수 없었습니다).
 *
 * 되풀이는 답이 끝나기 전에 끊깁니다(2026-12-29):
 * common.llm.ChatStreamInterceptor가 답을 조각으로 받다가 되풀이를 보면 끊고, 출력 한도에 걸린 답과 같은 모양(LENGTH)으로 돌려줍니다.
 * 여기서는 전과 똑같이 버리고 다시 부릅니다. 되풀이인지 보는 방법도 같은 것(RepeatedText)을 함께 씁니다. 문장 단위로만 견주면
 * 글자 하나를 되풀이한 것을 놓칩니다. 안내에 붙이는 생각의 끝에서는 짧은 조각의 되풀이를 줄입니다. 그대로 붙이면 또 따라 씁니다.
 *
 * 어디서 도는가:
 * ReasoningStripAdvisor(-110)·ToolResultCompactionAdvisor(-100)보다 안쪽, AgentCallStatsAdvisor(-50)보다 바깥입니다.
 * 그래서 버린 라운드와 다시 부른 라운드가 회차 로그에 모두 남습니다.
 * 설정 dstone.ai.agent.runaway-retry가 false면 붙이지 않습니다(AgentExecutor).
 * Spring 빈으로 만들지 않는 이유는 ReasoningStripAdvisor와 같습니다.
 * </pre>
 */
public class RunawayRetryAdvisor implements CallAdvisor {

	private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(RunawayRetryAdvisor.class);

	/** Advisor 순서입니다(위 설명 참고). */
	public static final int ORDER = -60;

	/** 안내에 붙일 버린 생각의 최대 글자 수입니다. */
	static final int REASONING_HEAD_CHARS = 800;

	/** 기록 파일에 남길 추론 글의 앞부분 글자 수입니다. */
	static final int LOG_HEAD_CHARS = 3000;

	/** 기록 파일에 남길 추론 글의 끝부분 글자 수입니다. 맴돈 모양은 끝에서 잘 보입니다. */
	static final int LOG_TAIL_CHARS = 12000;

	/** 다시 부를 때 붙이는 엔진 안내입니다. */
	static final String NOTE = "[엔진 안내] 바로 앞 응답은 같은 생각을 되풀이하다가 출력 한도에 걸려 버려졌습니다. "
		+ "이미 내린 결론을 다시 쓰지 마십시오. 지금 필요한 Tool을 부르거나(파일 수정, 조회 등), 할 일이 끝났으면 답을 쓰십시오. "
		+ "생각은 짧게 하십시오.";

	/** 작은 상한에서 생각하던 중에 잘렸을 때 붙이는 엔진 안내입니다. 생각을 줄이라고 하지 않습니다. */
	static final String CONTINUE_NOTE = "[엔진 안내] 바로 앞 응답은 생각하던 중에 길이 제한으로 끊겼습니다. 아래는 그 생각의 끝부분입니다. "
		+ "처음부터 다시 하지 말고 거기서 이어서 마무리한 뒤, 필요한 Tool을 부르거나 답을 쓰십시오.";

	/** 반복을 뺀 추론 글을 안내에 붙일 때의 머리말입니다. */
	static final String LOOP_LABEL = "버린 생각에서 반복을 뺀 끝부분(참고)";

	/** 되풀이했는지 보는 추론 글 끝부분의 글자 수입니다. 맴돈 모양은 끝에서 보입니다. */
	static final int REPEAT_WINDOW_CHARS = 12000;

	/** 되풀이를 판정하려면 문장 글자가 이만큼은 있어야 합니다. */
	static final int REPEAT_MIN_CHARS = 4000;

	/** 이보다 짧은 조각은 우연히 겹칠 수 있어 세지 않습니다. */
	static final int REPEAT_MIN_UNIT_CHARS = 40;

	/** 문장이나 줄의 경계입니다. */
	private static final String UNIT_BOUNDARY = "\\n|(?<=[.!?])\\s+";

	/** 빈 답 안내에 붙일 생각의 끝부분 최대 글자 수입니다. 결론은 끝에 있습니다. */
	static final int REASONING_TAIL_CHARS = 4000;

	/** 빈 답 때문에 다시 부르는 최대 횟수(Agent 호출 한 번에) */
	static final int MAX_SILENT_RETRIES = 3;

	/** 맴돈 라운드에 안내를 붙여 다시 부르는 최대 횟수(Agent 호출 한 번에) */
	static final int MAX_RUNAWAY_RETRIES = 3;

	/** Tool 인자를 쓰다 잘린 라운드를 다시 부르는 최대 횟수(Agent 호출 한 번에) */
	static final int MAX_CUT_CALL_RETRIES = 2;

	/** Tool 인자를 쓰다 잘렸을 때 붙이는 엔진 안내입니다. */
	static final String CUT_CALL_NOTE = "[엔진 안내] 바로 앞 응답은 Tool 호출의 인자를 쓰다가 출력 한도에 걸려 끊겼고, 그 호출은 하나도 실행되지 않았습니다. "
		+ "한 번에 쓰는 양을 줄이십시오. 긴 내용은 여러 번의 호출로 나누고, 한 응답에서 부르는 Tool 수도 줄이십시오.";

	/** 되풀이한 라운드를 다시 부를 때의 온도입니다. */
	static final Double LOOP_BREAK_TEMPERATURE = Double.valueOf(1.0);

	/** 생각만 하고 빈 답으로 끝났을 때 붙이는 엔진 안내입니다. */
	static final String SILENT_NOTE = "[엔진 안내] 바로 앞 응답은 생각만 하고 답 글도 Tool 호출도 없이 끝났습니다. 생각에 적은 것은 전달되지 않습니다. "
		+ "더 해야 할 확인이 있으면 Tool을 실제로 부르고, 없으면 지금까지 확인한 것으로 요구한 형식의 답을 답 글에 쓰십시오. "
		+ "확인하지 못한 것은 확인하지 못했다고 적으십시오.";

	/** JSON으로 답해야 하는 호출의 사용자 메시지에 들어가는 머리 문장입니다(AgentExecutor가 붙입니다). */
	public static final String JSON_HEADER = "Your response must be a single JSON value only.";

	/** 객체를 달라고 했는데 글로만 끝났을 때 붙이는 엔진 안내입니다. */
	static final String PROSE_NOTE = "[엔진 안내] 바로 앞 응답은 요구한 JSON이 아니라 글이었습니다. 이미 한 일을 다시 하지 말고, 지금까지 한 일을 바탕으로 "
		+ "요구한 JSON Schema 모양의 JSON 하나만 답 글에 쓰십시오. 하지 않은 일을 했다고 적지 마십시오.";

	private final String agentId;

	/** 글로만 끝나 다시 부른 적이 있는가 */
	private boolean proseRetried;

	/** 빈 답 때문에 다시 부른 횟수 */
	private int silentRetries;

	/** 먼저 써 보는 작은 출력 토큰 상한입니다. null이면 처음부터 원래 상한입니다. */
	private final Integer softMaxTokens;

	/** 맴돈 라운드에 안내를 붙여 다시 부른 횟수 */
	private int runawayRetries;

	/** Tool 인자를 쓰다 잘려 다시 부른 횟수 */
	private int cutCallRetries;

	/** 이 Agent 호출에서 되풀이를 본 적이 있는가. 참이면 남은 라운드도 온도를 올려 부릅니다 */
	private boolean looped;

	/** 가장 최근에 체인으로 보낸 요청입니다. 버린 라운드의 요청을 남길 때 씁니다 */
	private ChatClientRequest lastSent;

	/** 작은 상한이 모자란 Agent 호출인가. 참이면 뒤 라운드는 작은 상한을 쓰지 않습니다 */
	private boolean raised;

	/** 버린 라운드를 세는 도구(없으면 null)와 가장 최근에 보낸 라운드에 걸린 시간 */
	private GuardCounter counter;
	private long lastElapsedMs;

	/**
	 * @param agentId 이 호출의 Agent id입니다(로그용).
	 */
	public RunawayRetryAdvisor(String agentId) {
		this(agentId, null);
	}

	/**
	 * @param agentId       이 호출의 Agent id입니다(로그용).
	 * @param softMaxTokens 먼저 써 보는 작은 출력 토큰 상한입니다(model.softMaxTokens). null이면 쓰지 않습니다.
	 */
	public RunawayRetryAdvisor(String agentId, Integer softMaxTokens) {
		this.agentId = agentId;
		this.softMaxTokens = softMaxTokens;
	}

	/**
	 * 버리고 다시 부른 라운드를 실행 지표에 센다고 알립니다(없으면 세지 않습니다).
	 *
	 * @param counter 세는 도구
	 * @return 자기 자신
	 */
	public RunawayRetryAdvisor counter(GuardCounter counter) {
		this.counter = counter;
		return this;
	}

	/** 방금 받은 라운드를 버렸다고 셉니다. */
	private void discard() {
		if (this.counter != null) {
			this.counter.discarded(this.lastElapsedMs);
		}
	}

	@Override
	public String getName() {
		return this.getClass().getSimpleName();
	}

	@Override
	public int getOrder() {
		return ORDER;
	}

	@Override
	public ChatClientResponse adviseCall(ChatClientRequest chatClientRequest, CallAdvisorChain callAdvisorChain) {
		ChatClientResponse response = this.callRound(chatClientRequest, callAdvisorChain);
		while (this.silentRetries < MAX_SILENT_RETRIES && isSilentStop(response == null ? null : response.chatResponse())) {
			this.silentRetries++;
			ChatClientRequest lastSent = this.lastSent;
			this.discard();
			LOGGER.info("dstone-ai-engine agent: agent[" + this.agentId + "] 생각만 하고 빈 답으로 끝난 라운드를 버리고 다시 부릅니다("
				+ this.silentRetries + "/" + MAX_SILENT_RETRIES + ")");
			LlmLoggerAdvisor.writeExtra("SILENT", discardedLog(this.agentId, response.chatResponse(), "STOP"));
			writeRequestFile("SILENT", lastSent);
			response = this.send(callAdvisorChain, this.silentRetryRequest(chatClientRequest, response.chatResponse()));
		}
		if (!this.proseRetried && isProseInsteadOfJson(chatClientRequest, response == null ? null : response.chatResponse())) {
			this.proseRetried = true;
			this.discard();
			LOGGER.info("dstone-ai-engine agent: agent[" + this.agentId + "] JSON 대신 글로 끝나 같은 대화로 한 번 다시 부릅니다");
			String text = response.chatResponse().getResult().getOutput().getText();
			String tail = text.length() <= REASONING_TAIL_CHARS ? text : "… " + text.substring(text.length() - REASONING_TAIL_CHARS);
			response = this.send(callAdvisorChain, withNote(chatClientRequest, PROSE_NOTE, "바로 앞 응답(참고)", tail));
		}
		return this.withoutCutCalls(chatClientRequest, callAdvisorChain, response);
	}

	/** 인자가 잘린 Tool 호출이 든 응답이면 버리고 다시 부릅니다. 끝내 잘리면 Tool 호출을 뺀 응답을 돌려줍니다. */
	private ChatClientResponse withoutCutCalls(ChatClientRequest request, CallAdvisorChain chain, ChatClientResponse received) {
		ChatClientResponse response = received;
		while (isCutToolCall(response == null ? null : response.chatResponse())) {
			this.discard();
			if (this.cutCallRetries >= MAX_CUT_CALL_RETRIES) {
				LOGGER.warn("dstone-ai-engine agent: agent[" + this.agentId + "] Tool 인자가 거듭 잘려 실행하지 않고 끝냅니다");
				ChatResponse cut = response.chatResponse();
				ChatResponse stripped = new ChatResponse(List.of(new Generation(AssistantMessage.builder().content("").build(), cut.getResult().getMetadata())), cut.getMetadata());
				return response.mutate().chatResponse(stripped).build();
			}
			this.cutCallRetries++;
			LOGGER.info("dstone-ai-engine agent: agent[" + this.agentId + "] Tool 인자를 쓰다 잘린 라운드를 버리고 다시 부릅니다("
				+ this.cutCallRetries + "/" + MAX_CUT_CALL_RETRIES + ")");
			response = this.send(chain, withNote(request, CUT_CALL_NOTE, null, null));
		}
		return response;
	}

	/** 출력 한도에 걸렸는데(LENGTH) Tool 호출이 들어 있는 응답인가. 마지막 호출의 인자가 끊겨 있습니다. */
	static boolean isCutToolCall(ChatResponse response) {
		return isLength(response) && response.getResult().getOutput() != null && response.getResult().getOutput().hasToolCalls();
	}

	/** 객체 모양의 JSON을 달라고 한 호출인데, 마지막 답이 중괄호 하나 없는 글인가 */
	static boolean isProseInsteadOfJson(ChatClientRequest request, ChatResponse response) {
		if (response == null || response.getResult() == null || response.getResult().getMetadata() == null || request == null || request.prompt() == null) {
			return false;
		}
		Generation result = response.getResult();
		AssistantMessage output = result.getOutput();
		if (output == null || !"STOP".equalsIgnoreCase(result.getMetadata().getFinishReason())
			|| (output.getToolCalls() != null && !output.getToolCalls().isEmpty())
			|| output.getText() == null || output.getText().isBlank() || output.getText().indexOf('{') >= 0) {
			return false;
		}
		for (Message message : request.prompt().getInstructions()) {
			String text = message instanceof UserMessage ? message.getText() : null;
			if (text != null && text.contains(JSON_HEADER) && text.substring(text.indexOf(JSON_HEADER)).contains("\"properties\"")) {
				return true;
			}
		}
		return false;
	}

	/** 한 라운드를 부릅니다. 출력 한도에 걸린 라운드는 여기에서 다시 부릅니다. */
	private ChatClientResponse callRound(ChatClientRequest received, CallAdvisorChain callAdvisorChain) {
		ChatClientRequest chatClientRequest = this.looped ? withLoopBreak(received, false) : received;
		ChatClientRequest softRequest = this.raised ? null : withMaxTokens(chatClientRequest, this.softMaxTokens);
		ChatClientRequest roundRequest = chatClientRequest;
		// 이 라운드에서 안내를 붙인 요청까지 맴돌았는가. 그러면 원래 상한으로 한 번만 더 부르고 끝낸다
		boolean notedAlready = false;
		if (softRequest != null) {
			ChatClientResponse soft = this.send(callAdvisorChain, softRequest);
			ChatResponse softResponse = soft == null ? null : soft.chatResponse();
			if (!isLength(softResponse)) {
				return soft;
			}
			this.discard();
			// 작은 상한에 걸렸다. 이 라운드는 버린다. 반복이 보이지 않으면 생각의 끝을 붙여 원래 상한으로 보낸다.
			// 깊게 생각하던 중이었을 수 있어 "생각은 짧게"는 붙이지 않는다.
			boolean runaway = isRunaway(softResponse);
			boolean looping = runaway && isRepetitive(reasoningOf(softResponse));
			LOGGER.info("dstone-ai-engine agent: agent[" + this.agentId + "] "
				+ (ChatStreamInterceptor.isLoopCut(softResponse) ? "되풀이해서 끊은" : "작은 상한(" + this.softMaxTokens + "토큰)에 걸린") + " 라운드를 버리고 다시 부릅니다"
				+ (looping ? "(같은 생각을 되풀이해 안내를 붙이고 온도를 올리고 추론을 줄임)" : runaway ? "(답도 Tool 호출도 없었음)" : "(답이나 Tool 인자가 잘림)"));
			if (runaway) {
				LlmLoggerAdvisor.writeExtra("RUNAWAY", discardedLog(this.agentId, softResponse));
				writeRequestFile("RUNAWAY", softRequest);
			}
			if (looping) {
				roundRequest = this.loopRetryRequest(chatClientRequest, reasoningOf(softResponse));
				ChatClientRequest calmRequest = withMaxTokens(roundRequest, this.softMaxTokens);
				ChatClientResponse calm = this.send(callAdvisorChain, calmRequest);
				ChatResponse calmResponse = calm == null ? null : calm.chatResponse();
				if (!isLength(calmResponse)) {
					return calm;
				}
				this.discard();
				LOGGER.info("dstone-ai-engine agent: agent[" + this.agentId + "] 다시 부른 라운드도 되풀이하거나 작은 상한에 걸려 원래 상한으로 올립니다");
				if (isRunaway(calmResponse)) {
					LlmLoggerAdvisor.writeExtra("RUNAWAY", discardedLog(this.agentId, calmResponse));
					writeRequestFile("RUNAWAY", calmRequest);
					notedAlready = true;
				}
			}
			if (runaway && !looping && !reasoningOf(softResponse).isEmpty()) {
				roundRequest = withNote(chatClientRequest, CONTINUE_NOTE, "끊긴 생각의 끝부분", reasoningTail(softResponse));
			}
			if (!runaway) {
				// 답이나 Tool 인자를 쓰다 잘렸다. 이 Agent의 답이 작은 상한보다 길다
				this.raised = true;
			}
		}
		ChatClientResponse response = this.send(callAdvisorChain, roundRequest);
		if (!isRunaway(response == null ? null : response.chatResponse())) {
			if (softRequest != null && isLongerThan(response, this.softMaxTokens.intValue())) {
				this.raised = true;
			}
			return response;
		}
		if (notedAlready || this.runawayRetries >= MAX_RUNAWAY_RETRIES) {
			return response;
		}
		this.runawayRetries++;
		this.discard();
		String reasoning = reasoningOf(response.chatResponse());
		boolean looping = isRepetitive(reasoning);
		String label = looping ? LOOP_LABEL : "버린 생각의 앞부분(참고)";
		String attached = looping ? distinctTail(reasoning) : reasoningHead(response.chatResponse());
		LOGGER.info("dstone-ai-engine agent: agent[" + this.agentId + "] "
			+ (ChatStreamInterceptor.isLoopCut(response.chatResponse()) ? "되풀이해서 끊은" : "출력 한도에 걸려 답도 Tool 호출도 없이 끝난") + " 라운드를 버리고 한 번 다시 부릅니다");
		LlmLoggerAdvisor.writeExtra("RUNAWAY", discardedLog(this.agentId, response.chatResponse()));
		writeRequestFile("RUNAWAY", roundRequest);
		ChatClientRequest again = withNote(chatClientRequest, NOTE, label, attached);
		return this.send(callAdvisorChain, looping ? this.loopRetryRequest(chatClientRequest, reasoning) : again);
	}

	/** 체인에 요청을 보내고, 보낸 요청을 적어 둡니다. */
	private ChatClientResponse send(CallAdvisorChain chain, ChatClientRequest request) {
		this.lastSent = request;
		long startedAt = System.currentTimeMillis();
		ChatClientResponse response = chain.copy(this).nextCall(request);
		this.lastElapsedMs = System.currentTimeMillis() - startedAt;
		return response;
	}

	/**
	 * <pre>
	 * 빈 답을 다시 부를 요청입니다(2026-12-21). 안내를 붙이고 온도를 1.0으로 올리며, 첫 재시도는 추론 세기를 한 단계 낮춥니다.
	 * 같은 호출의 두 번째 이후 재시도이거나 앞에서 이미 맴돈 적이 있으면 추론을 끕니다. 온도는 남은 라운드에도 이어집니다(looped).
	 * </pre>
	 */
	private ChatClientRequest silentRetryRequest(ChatClientRequest request, ChatResponse discarded) {
		ChatClientRequest noted = withNote(request, SILENT_NOTE, "버린 생각의 끝부분(참고)", reasoningTail(discarded));
		boolean off = this.looped || this.silentRetries >= 2;
		this.looped = true;
		return off ? withEffort(withLoopBreak(noted, false), AgentDefinition.REASONING_NONE) : withLoopBreak(noted, true);
	}

	/** 요청 기록 파일의 최대 크기(글자 수)입니다. 넘으면 남기지 않습니다. */
	static final int MAX_REQUEST_FILE_CHARS = 8 * 1024 * 1024;

	/** 버린 라운드의 요청을 "-{kind}-request.json"으로 남깁니다. 기록은 덤이라 실패하면 삼킵니다. */
	private static void writeRequestFile(String kind, ChatClientRequest request) {
		String json = requestJson(request);
		if (json != null) {
			LlmLoggerAdvisor.writeExtraJson(kind + "-request", json);
		}
	}

	/**
	 * <pre>
	 * 요청의 메시지 목록(역할, 글, Tool 호출·결과)과 옵션(모델, 온도, 추론 세기, max tokens)을 JSON 글로 만듭니다.
	 * HTTP 머리말과 키는 요청에 없으므로 담기지 않습니다. 직렬화에 실패하거나 너무 크면 null입니다.
	 * </pre>
	 */
	static String requestJson(ChatClientRequest request) {
		try {
			if (request == null || request.prompt() == null) {
				return null;
			}
			Map<String, Object> root = new LinkedHashMap<String, Object>();
			List<Object> messages = new ArrayList<Object>();
			for (Message message : request.prompt().getInstructions()) {
				Map<String, Object> item = new LinkedHashMap<String, Object>();
				item.put("role", String.valueOf(message.getMessageType()));
				item.put("text", message.getText());
				if (message instanceof AssistantMessage && ((AssistantMessage) message).hasToolCalls()) {
					List<Object> calls = new ArrayList<Object>();
					for (AssistantMessage.ToolCall call : ((AssistantMessage) message).getToolCalls()) {
						Map<String, Object> c = new LinkedHashMap<String, Object>();
						c.put("id", call.id());
						c.put("type", call.type());
						c.put("name", call.name());
						c.put("arguments", call.arguments());
						calls.add(c);
					}
					item.put("toolCalls", calls);
				}
				if (message instanceof ToolResponseMessage) {
					List<Object> results = new ArrayList<Object>();
					for (ToolResponseMessage.ToolResponse r : ((ToolResponseMessage) message).getResponses()) {
						Map<String, Object> c = new LinkedHashMap<String, Object>();
						c.put("id", r.id());
						c.put("name", r.name());
						c.put("responseData", r.responseData());
						results.add(c);
					}
					item.put("toolResponses", results);
				}
				messages.add(item);
			}
			root.put("messages", messages);
			Map<String, Object> options = new LinkedHashMap<String, Object>();
			ChatOptions chatOptions = request.prompt().getOptions();
			if (chatOptions != null) {
				options.put("model", chatOptions.getModel());
				options.put("temperature", chatOptions.getTemperature());
				options.put("maxTokens", chatOptions.getMaxTokens());
				if (chatOptions instanceof OpenAiChatOptions) {
					options.put("reasoningEffort", ((OpenAiChatOptions) chatOptions).getReasoningEffort());
				}
			}
			root.put("options", options);
			String json = ConvertUtil.convertToJson(root);
			return json == null || json.length() > MAX_REQUEST_FILE_CHARS ? null : json;
		} catch (RuntimeException e) {
			return null;
		}
	}

	/** 되풀이한 라운드를 다시 부를 요청입니다. 이 호출에서 처음이면 추론 세기를 한 단계 낮추고, 또 맴돈 것이면 추론을 끕니다. */
	private ChatClientRequest loopRetryRequest(ChatClientRequest request, String reasoning) {
		ChatClientRequest noted = withNote(request, NOTE, LOOP_LABEL, distinctTail(reasoning));
		boolean again = this.looped;
		this.looped = true;
		return again ? withEffort(withLoopBreak(noted, false), AgentDefinition.REASONING_NONE) : withLoopBreak(noted, true);
	}

	/** 추론 세기를 바꾼 요청 사본입니다. openai 옵션이 아니거나 세기를 적지 않은 요청이면 그대로입니다. */
	private static ChatClientRequest withEffort(ChatClientRequest request, String effort) {
		Prompt prompt = request.prompt();
		if (!(prompt.getOptions() instanceof OpenAiChatOptions) || ((OpenAiChatOptions) prompt.getOptions()).getReasoningEffort() == null) {
			return request;
		}
		OpenAiChatOptions options = (OpenAiChatOptions) prompt.getOptions();
		return request.mutate().prompt(new Prompt(prompt.getInstructions(), options.mutate().reasoningEffort(effort).build())).build();
	}

	/**
	 * <pre>
	 * 추론 글의 끝부분이 같은 문장을 되풀이하고 있는가. 앞에 나온 것과 똑같은 문장이 글자 수로 절반 이상이면 참입니다.
	 * 2026-12-04~18의 버린 라운드 로그에서 맴돈 것은 대개 0.6~0.99였습니다. 표현을 조금씩 바꾸며 맴도는 것은 잡지 못합니다.
	 * 문장으로 나뉘지 않는 되풀이(글자 하나, 긴 문단)는 압축해 보는 방법(RepeatedText)으로 압니다.
	 * </pre>
	 */
	static boolean isRepetitive(String reasoning) {
		if (RepeatedText.isRepeating(reasoning)) {
			return true;
		}
		String window = reasoning.length() <= REPEAT_WINDOW_CHARS ? reasoning : reasoning.substring(reasoning.length() - REPEAT_WINDOW_CHARS);
		Set<String> seen = new HashSet<String>();
		int total = 0;
		int repeated = 0;
		for (String part : window.split(UNIT_BOUNDARY)) {
			String unit = part.strip();
			if (unit.length() < REPEAT_MIN_UNIT_CHARS) {
				continue;
			}
			total += unit.length();
			if (!seen.add(unit)) {
				repeated += unit.length();
			}
		}
		return total >= REPEAT_MIN_CHARS && repeated * 2 >= total;
	}

	/** 응답의 출력 토큰이 tokens보다 많은가. 토큰 수를 모르면 거짓입니다 */
	private static boolean isLongerThan(ChatClientResponse response, int tokens) {
		ChatResponse chatResponse = response == null ? null : response.chatResponse();
		if (chatResponse == null || chatResponse.getMetadata() == null || chatResponse.getMetadata().getUsage() == null) {
			return false;
		}
		Integer completion = chatResponse.getMetadata().getUsage().getCompletionTokens();
		return completion != null && completion.intValue() > tokens;
	}

	/** 추론 글에서 되풀이된 문장은 처음 것만 남기고 짧은 조각의 되풀이는 줄인 뒤, 그 끝부분을 돌려줍니다. */
	static String distinctTail(String reasoning) {
		Set<String> units = new LinkedHashSet<String>();
		for (String part : RepeatedText.shorten(reasoning).split(UNIT_BOUNDARY)) {
			String unit = part.strip();
			if (!unit.isEmpty()) {
				units.add(unit);
			}
		}
		String text = String.join("\n", units);
		return text.length() <= REASONING_TAIL_CHARS ? text : "… " + text.substring(text.length() - REASONING_TAIL_CHARS);
	}

	/**
	 * 출력 한도에 걸렸고(LENGTH), 답 글도 Tool 호출도 없는 응답인가.
	 *
	 * @param response 모델 응답
	 */
	static boolean isRunaway(ChatResponse response) {
		if (response == null || response.getResult() == null) {
			return false;
		}
		Generation result = response.getResult();
		String finishReason = result.getMetadata() == null ? null : result.getMetadata().getFinishReason();
		if (!"LENGTH".equalsIgnoreCase(finishReason)) {
			return false;
		}
		AssistantMessage output = result.getOutput();
		if (output == null) {
			return true;
		}
		boolean noText = output.getText() == null || output.getText().isBlank();
		boolean noToolCalls = output.getToolCalls() == null || output.getToolCalls().isEmpty();
		return noText && noToolCalls;
	}

	/** 정상 종료(STOP)했는데 답 글도 Tool 호출도 없고 추론 글만 있는 응답인가 */
	static boolean isSilentStop(ChatResponse response) {
		if (response == null || response.getResult() == null || response.getResult().getMetadata() == null) {
			return false;
		}
		Generation result = response.getResult();
		AssistantMessage output = result.getOutput();
		if (output == null || !"STOP".equalsIgnoreCase(result.getMetadata().getFinishReason())) {
			return false;
		}
		boolean noText = output.getText() == null || output.getText().isBlank();
		boolean noToolCalls = output.getToolCalls() == null || output.getToolCalls().isEmpty();
		return noText && noToolCalls && !reasoningOf(response).isEmpty();
	}

	/** 출력 한도에 걸려 끝났는가(LENGTH). 답 글이나 Tool 호출이 있어도 잘린 것이므로 참입니다 */
	static boolean isLength(ChatResponse response) {
		if (response == null || response.getResult() == null || response.getResult().getMetadata() == null) {
			return false;
		}
		return "LENGTH".equalsIgnoreCase(response.getResult().getMetadata().getFinishReason());
	}

	/**
	 * <pre>
	 * 출력 토큰 상한만 바꾼 요청 사본입니다. 상한이 없거나 요청에 옵션이 없으면 null입니다.
	 * 옵션이 없을 때 새로 만들지 않는 까닭: 일반 ChatOptions를 넣으면 provider 옵션으로 바꾸지 못해 호출이 실패할 수 있습니다
	 * (ScriptedChatModel.getDefaultOptions 설명 참고). 그때는 작은 상한 없이 원래대로 부릅니다.
	 * </pre>
	 */
	static ChatClientRequest withMaxTokens(ChatClientRequest request, Integer maxTokens) {
		if (maxTokens == null || request == null || request.prompt() == null || request.prompt().getOptions() == null) {
			return null;
		}
		Prompt prompt = request.prompt();
		return request.mutate().prompt(new Prompt(prompt.getInstructions(), prompt.getOptions().mutate().maxTokens(maxTokens).build())).build();
	}

	/**
	 * <pre>
	 * 되풀이를 끊으려고 조건을 바꾼 요청 사본입니다. 온도를 1.0으로 올리고, lowerEffort면 추론 세기도 한 단계 낮춥니다.
	 * 세기를 적지 않았거나 더 낮출 수 없으면 온도만 올립니다. openai 옵션이 아니면 받은 요청 그대로입니다.
	 * </pre>
	 */
	static ChatClientRequest withLoopBreak(ChatClientRequest request, boolean lowerEffort) {
		Prompt prompt = request.prompt();
		if (!(prompt.getOptions() instanceof OpenAiChatOptions)) {
			return request;
		}
		OpenAiChatOptions options = (OpenAiChatOptions) prompt.getOptions();
		String lower = "high".equals(options.getReasoningEffort()) ? "medium" : "medium".equals(options.getReasoningEffort()) ? "low" : null;
		OpenAiChatOptions.Builder changed = options.mutate();
		changed.temperature(LOOP_BREAK_TEMPERATURE);
		if (lowerEffort && lower != null) {
			changed.reasoningEffort(lower);
		}
		return request.mutate().prompt(new Prompt(prompt.getInstructions(), changed.build())).build();
	}

	/** 응답의 추론 글입니다. 없으면 빈 글자입니다. */
	private static String reasoningOf(ChatResponse response) {
		if (response == null || response.getResult() == null || response.getResult().getOutput() == null
			|| response.getResult().getOutput().getMetadata() == null) {
			return "";
		}
		Object reasoning = response.getResult().getOutput().getMetadata().get(ReasoningStripAdvisor.REASONING_CONTENT);
		return reasoning == null ? "" : String.valueOf(reasoning).strip();
	}

	/** 버린 응답의 추론 글 앞부분입니다. 없으면 빈 글자입니다. */
	static String reasoningHead(ChatResponse response) {
		String text = reasoningOf(response);
		return text.length() <= REASONING_HEAD_CHARS ? text : text.substring(0, REASONING_HEAD_CHARS) + " …";
	}

	/** 버린 응답의 추론 글 끝부분입니다. 없으면 빈 글자입니다. */
	static String reasoningTail(ChatResponse response) {
		String text = reasoningOf(response);
		return text.length() <= REASONING_TAIL_CHARS ? text : "… " + text.substring(text.length() - REASONING_TAIL_CHARS);
	}

	/**
	 * <pre>
	 * 버린 라운드의 기록 글입니다. 추론 글의 앞부분과 끝부분, 출력 토큰 수를 담습니다.
	 * 추론 글이 짧으면 통째로 담습니다.
	 * </pre>
	 *
	 * @param agentId  Agent id
	 * @param response 버린 응답
	 */
	static String discardedLog(String agentId, ChatResponse response) {
		return discardedLog(agentId, response, "LENGTH");
	}

	/**
	 * <pre>
	 * 버린 라운드의 기록 글입니다. finishReason은 기록에 적을 끝난 까닭(LENGTH: 출력 한도, STOP: 빈 답)입니다.
	 * </pre>
	 */
	static String discardedLog(String agentId, ChatResponse response, String finishReason) {
		StringBuilder log = new StringBuilder();
		log.append("[버린 라운드] agent=").append(agentId).append(" finishReason=").append(finishReason).append(", 답 글과 Tool 호출 없음\n");
		if (response != null && response.getMetadata() != null && response.getMetadata().getUsage() != null) {
			log.append("출력 토큰=").append(response.getMetadata().getUsage().getCompletionTokens())
				.append(", 입력 토큰=").append(response.getMetadata().getUsage().getPromptTokens()).append("\n");
		}
		Object reasoning = null;
		if (response != null && response.getResult() != null && response.getResult().getOutput() != null
			&& response.getResult().getOutput().getMetadata() != null) {
			reasoning = response.getResult().getOutput().getMetadata().get(ReasoningStripAdvisor.REASONING_CONTENT);
		}
		String text = reasoning == null ? "" : String.valueOf(reasoning);
		log.append("추론 글 길이=").append(text.length()).append("자, 추론 글 안의 Tool 호출 모양=").append(toolCallMarks(text)).append("곳\n\n");
		if (text.length() <= LOG_HEAD_CHARS + LOG_TAIL_CHARS) {
			log.append(text);
		} else {
			log.append("----- 앞부분 -----\n").append(text, 0, LOG_HEAD_CHARS)
				.append("\n\n----- (가운데 ").append(text.length() - LOG_HEAD_CHARS - LOG_TAIL_CHARS).append("자 생략) -----\n\n")
				.append("----- 끝부분 -----\n").append(text.substring(text.length() - LOG_TAIL_CHARS));
		}
		return log.toString();
	}

	/**
	 * <pre>
	 * 추론 글 안에 Tool 호출처럼 생긴 곳이 몇 곳인지 셉니다. Qwen 계열은 Tool 호출을 <tool_call> 태그 안의 JSON으로 적고,
	 * 그 JSON에는 "name"과 "arguments"가 함께 있습니다. 둘 중 많은 쪽을 돌려줍니다.
	 * </pre>
	 */
	static int toolCallMarks(String text) {
		int tags = count(text, "<tool_call>");
		int calls = count(text.replace(" ", ""), "\"arguments\":");
		return Math.max(tags, calls);
	}

	private static int count(String text, String part) {
		int found = 0;
		int at = text.indexOf(part);
		while (at >= 0) {
			found++;
			at = text.indexOf(part, at + part.length());
		}
		return found;
	}

	/** 요청 대화 끝에 엔진 안내를 붙인 사본을 만듭니다. 받은 요청은 바꾸지 않습니다. */
	static ChatClientRequest withNote(ChatClientRequest request, String guide, String label, String reasoning) {
		Prompt prompt = request.prompt();
		List<Message> messages = new ArrayList<Message>(prompt.getInstructions());
		String note = reasoning == null || reasoning.isEmpty() ? guide : guide + "\n" + label + ":\n" + reasoning;
		messages.add(new UserMessage(note));
		return request.mutate().prompt(new Prompt(messages, prompt.getOptions())).build();
	}

}
