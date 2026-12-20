package net.dstone.ai.common.advisors;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;

import net.dstone.ai.runtime.agent.LlmCallGate;

/**
 * <pre>
 * LLM에 요청을 한 번 보낼 때마다 LlmCallGate(provider별 동시 요청 수 제한과 429 재시도)를 거치게 하는 Advisor입니다.
 *
 * 어디서 도는가:
 * ORDER가 0이라 다른 dstone Advisor(-110 ~ -50)와 ToolCallingAdvisor보다 안쪽, 실제 모델 호출 바로 앞에서 돕니다.
 * ToolCallingAdvisor는 라운드마다 자기 뒤의 Advisor 사슬을 새로 이어 부르므로, 이 Advisor는 "LLM 요청 한 번"마다 한 번 돕니다.
 * 그래서 429로 다시 보내는 것은 그 요청 하나뿐이고, 앞 라운드에서 이미 실행한 Tool은 다시 돌지 않습니다.
 * 응답을 기다리다 시간 초과로 끊긴 요청도 같은 식으로 한 번 더 보냅니다(쉬지 않음, 횟수는 LlmCallGate.readTimeoutRetries()).
 * 이때는 기다리는 시간을 늘려 보냅니다(LlmCallGate.readTimeoutRetryFactor()). 끊긴 까닭이 멈춘 연결이면 새로 보내는 것으로 풀리지만,
 * provider가 느린 때에 긴 답을 쓰던 중이면 같은 시간으로는 또 끊깁니다(설계 Agent가 5분에 두 번 걸려 실행이 실패했습니다, 2026-12-20).
 *
 * 재시도할 때는 쉬는 동안 차례(permit)를 내려놓습니다. 그래야 쉬는 요청이 다른 요청의 자리를 막지 않습니다.
 * 같은 사슬로 다시 부를 수 없어서(사슬은 한 번 쓰면 비어 버립니다) 재시도마다 chain.copy(this)로 이 뒤의 사슬을 새로 만듭니다.
 *
 * Spring 빈으로 만들지 않고 AgentExecutor.buildSpec()에서 호출마다 붙입니다(ToolResultCompactionAdvisor와 같은 이유).
 * </pre>
 */
public class LlmCallGateAdvisor implements CallAdvisor {

	private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(LlmCallGateAdvisor.class);

	/** 실제 모델 호출 바로 앞입니다(다른 dstone Advisor와 ToolCallingAdvisor보다 안쪽). */
	public static final int ORDER = 0;

	private final LlmCallGate gate;

	private final String provider;

	private final String agentId;

	/**
	 * @param gate     provider별 동시 요청 수를 묶는 문지기
	 * @param provider 이번 호출이 쓰는 provider 이름
	 * @param agentId  로그에 남길 Agent id
	 */
	public LlmCallGateAdvisor(LlmCallGate gate, String provider, String agentId) {
		this.gate = gate;
		this.provider = provider;
		this.agentId = agentId;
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
		int retries = this.gate.rateLimitRetries();
		int timeoutRetries = this.gate.readTimeoutRetries();
		int attempt = 0;
		int timeoutAttempt = 0;
		ChatClientRequest request = chatClientRequest;
		while (true) {
			RuntimeException failure;
			this.gate.acquire(this.provider);
			try {
				// 첫 시도는 받은 사슬 그대로, 재시도는 이 뒤의 사슬을 새로 만들어 부릅니다.
				CallAdvisorChain chain = attempt == 0 ? callAdvisorChain : callAdvisorChain.copy(this);
				return chain.nextCall(request);
			} catch (RuntimeException e) {
				failure = e;
			} finally {
				// 성공이든 실패든 차례는 바로 내려놓습니다. 쉬는 동안 다른 요청이 들어갈 수 있게 하려는 것입니다.
				this.gate.release(this.provider);
			}
			// 응답을 기다리다 끊긴 것은 쉬지 않고 바로 한 번 더 보냅니다(LlmCallGate.readTimeoutRetries 설명 참고).
			if (!LlmCallGate.isRateLimited(failure) && LlmCallGate.isReadTimeout(failure) && timeoutAttempt < timeoutRetries) {
				timeoutAttempt++;
				attempt++;
				request = withLongerTimeout(request, this.gate.readTimeoutRetryFactor());
				LOGGER.warn("dstone-ai-engine agent: agent[" + this.agentId + "] provider[" + this.provider + "]의 응답을 기다리다 시간 초과로 끊겼습니다. "
					+ "이 요청만 다시 보냅니다(" + timeoutAttempt + "/" + timeoutRetries + "): " + failure.getMessage());
				continue;
			}
			if (attempt - timeoutAttempt >= retries || !LlmCallGate.isRateLimited(failure)) {
				throw failure;
			}
			attempt++;
			long wait = this.gate.backoffMillis(attempt - timeoutAttempt);
			LOGGER.warn("dstone-ai-engine agent: agent[" + this.agentId + "] provider[" + this.provider + "]가 요청 한도 초과(429)를 돌려줬습니다. "
				+ wait + "ms 쉬고 다시 보냅니다(" + (attempt - timeoutAttempt) + "/" + retries + "): " + failure.getMessage());
			this.sleep(wait);
		}
	}

	/**
	 * <pre>
	 * 기다리는 시간을 factor배로 늘린 요청을 만듭니다.
	 * 요청마다 대기 시간을 싣는 provider는 openai뿐이라(ConfigChatClient.requestOptions), 그 밖의 옵션이면 받은 요청을 그대로 돌려줍니다.
	 * </pre>
	 */
	public static ChatClientRequest withLongerTimeout(ChatClientRequest request, int factor) {
		ChatOptions options = request == null ? null : request.prompt().getOptions();
		if (factor <= 1 || !(options instanceof OpenAiChatOptions) || ((OpenAiChatOptions) options).getTimeout() == null) {
			return request;
		}
		OpenAiChatOptions openAi = (OpenAiChatOptions) options;
		ChatOptions longer = openAi.mutate().timeout(openAi.getTimeout().multipliedBy(factor)).build();
		return request.mutate().prompt(new Prompt(request.prompt().getInstructions(), longer)).build();
	}

	private void sleep(long millis) {
		try {
			Thread.sleep(millis);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("LLM 재시도를 기다리다 중단되었습니다.", e);
		}
	}

}
