package net.dstone.ai.common.config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.SimpleLoggerAdvisor;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.ChatMemoryRepository;
import org.springframework.ai.chat.memory.InMemoryChatMemoryRepository;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.http.okhttp.OpenAiHttpClientBuilderCustomizer;
import org.springframework.ai.openai.http.okhttp.SpringAiOpenAiHttpClient;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.openai.autoconfigure.OpenAiChatProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

import net.dstone.ai.common.consts.Constants;
import net.dstone.ai.common.definition.agent.AgentDefinition;
import net.dstone.ai.common.llm.ChatStreamInterceptor;
import net.dstone.ai.common.session.RedisChatMemoryRepository;
import net.dstone.ai.runtime.agent.UnknownToolGuard;
import net.dstone.common.config.ConfigProperty;
import net.dstone.common.utils.StringUtil;

/**
 * <pre>
 * spring.ai.model.chat의 provider로 LLM을 부르는 공용 ChatClient를 만들어주는 설정 클래스.
 * Agent가 model.provider로 다른 provider를 고르면 ChatProviders가 그쪽 ChatClient를 만듭니다.
 * </pre>
 */
@Configuration
public class ConfigChatClient {
	
	@Autowired
	ConfigProperty configProperty;
	

	/**
	 * <pre>
	 * 대화 내용을 어디에 저장할지 결정하는 저장소(ChatMemoryRepository)를 준비해 줍니다.
	 *
	 * - spring.data.redis.enabled가 true면 common.session.RedisChatMemoryRepository 빈이 만들어지고, 그것을 씁니다.
	 * - false면(Redis를 쓰지 않는 환경) InMemoryChatMemoryRepository(자바 메모리에만 저장하는 간단한 저장소)를 새로 만들어 씁니다.
	 *   이 경우 서버를 재시작하면 대화 내용이 사라지고, 서버가 여러 대면 서로 대화 내용을 나누지 못합니다.
	 *
	 * Redis 저장소는 ChatMemoryRepository가 아니라 RedisChatMemoryRepository 타입으로 찾습니다.
	 * ChatMemoryRepository로 찾으면 Redis 빈이 없을 때 지금 만들고 있는 이 빈 자신이 걸려서 순환 참조로 기동에 실패합니다.
	 * </pre>
	 *
	 * @param redisRepository Redis 저장소(spring.data.redis.enabled가 false면 없음)
	 */
    @Bean
    ChatMemoryRepository chatMemoryRepository(ObjectProvider<RedisChatMemoryRepository> redisRepository) {
        RedisChatMemoryRepository existingRepository = redisRepository.getIfAvailable();
        if (existingRepository != null) {
            return existingRepository;
        } else {
            return new InMemoryChatMemoryRepository();
        }
    }

	/**
	 * <pre>
	 * 대화가 아무리 길어져도 최근 메시지 일부만 기억하도록 관리해 주는 대화 메모리를 만듭니다.
	 *
	 * dstone.ai.session.max-messages 설정값(기본값 20)만큼 가장 최근 메시지만 남기고, 그보다 오래된 메시지는 잊어버립니다. 
	 * 이렇게 하면 대화가 계속 이어져도 프롬프트가 끝없이 길어지지 않습니다.
	 * </pre>
	 *
	 * @param chatMemoryRepository 실제로 대화 내용을 저장할 저장소(위 chatMemoryRepository() 메소드가 만든 것)
	 * @param configProperty       dstone.ai.session.max-messages 같은 설정값을 읽어오는 데 쓰는 객체
	 */
	@Bean
	ChatMemory chatMemory(ChatMemoryRepository chatMemoryRepository) {
		String maxMessages = configProperty.getProperty("dstone.ai.session.max-messages");
		int intMaxMessages = Integer.parseInt(StringUtil.ifEmpty(maxMessages, "20"));
		ChatMemory chatMemory = MessageWindowChatMemory.builder().chatMemoryRepository(chatMemoryRepository).maxMessages(intMaxMessages).build();
		return chatMemory;
	}

	/**
	 * <pre>
	 * 시스템 디폴트 Advisor를 등록하는 메소드.
	 * net.dstone.ai.common.config.ConfigChatClient.chatClient(Builder, List<Advisor>) 가 호출될 때 자동으로 생성.
	 *
	 * 대화 기억 Advisor(MessageChatMemoryAdvisor)는 여기 두지 않습니다. 대화를 기억할지는 호출마다 다르기 때문에 (채팅 API는 기억, Workflow step은 memory: true일 때만) 
	 * runtime.agent.AgentExecutor가 필요할 때만 붙입니다.
	 * </pre>
	 *
	 * @param advisor    목록(현재는 비어 있음). 스프링에서 List<T> 타입은 단일 Bean과 다르게 빈 List로 주입 하므로 문제 없음.
	 */
	@Bean
	List<Advisor> defaultAdvisors(List<Advisor> advisors) {
		List<Advisor> advisorList = new ArrayList<>(advisors);
		
		// 1. LLM 로깅하는 Advisor.
		if(net.dstone.ai.common.config.ConfigCallLog.IS_LLM_LOGGING_YN) {
			advisorList.add(new net.dstone.ai.common.advisors.LlmLoggerAdvisor(configProperty, Ordered.HIGHEST_PRECEDENCE));
		}
		
		return advisorList;
	}

	/**
	 * <pre>
	 * ChatClient 생성 메소드.
	 * 
	 * - Spring AI에서 ChatClient는 기본 생성자가 없고 단독 @Autowired로 직접 주입받을 수 없다. 자동설정이 등록해주는 ChatClient.Builder를 주입받아 조립하는 게 공식 표준방식.
	 * - org.springframework.ai.chat.client.advisor.api.BaseAdvisor 를 구현하는 모든 Advisor들을 Spring이 자동으로 모아서 넘겨준다.
	 * - advisor 체인 순서(advisor1, advisor2, advisor3, ...): 가장 바깥쪽(리스트 마지막)이 먼저 동작하고 순차적으로 안쪽으로 진행한다.
	 * </pre>
	 * 
	 * @param builder    ChatClient를 조립할 빌더
	 */
	@Bean
	ChatClient chatClient(ChatClient.Builder builder, List<Advisor> defaultAdvisors) {
		return builder.defaultAdvisors(defaultAdvisors.toArray(new Advisor[0])).build();
	}

	/**
	 * <pre>
	 * openai 방식의 LLM 호출에 ChatStreamInterceptor를 끼웁니다. 생각이 같은 내용을 되풀이하면 답이 끝나기 전에 끊습니다.
	 * 기본 ChatClient와 ConfigProviders가 만드는 openai ChatClient에 함께 적용됩니다.
	 * 끊은 라운드를 다시 부르는 것은 RunawayRetryAdvisor라서, 둘 가운데 하나라도 꺼져 있으면(loop-cut, runaway-retry) 끼우지 않습니다.
	 * </pre>
	 */
	@Bean
	OpenAiHttpClientBuilderCustomizer loopCutCustomizer() {
		final boolean enabled = !"false".equalsIgnoreCase(this.configProperty.getProperty(Constants.Agent.LOOP_CUT))
			&& !"false".equalsIgnoreCase(this.configProperty.getProperty(Constants.Agent.RUNAWAY_RETRY));
		return new OpenAiHttpClientBuilderCustomizer() {
			@Override
			public void customize(SpringAiOpenAiHttpClient.Builder builder) {
				if (enabled) {
					builder.interceptor(new ChatStreamInterceptor());
				}
			}
		};
	}

	/**
	 * <pre>
	 * Spring AI 자동 설정이 만든 ToolCallingManager 빈을 UnknownToolGuard로 감쌉니다.
	 * LLM이 받지 않은 Tool 이름으로 부르면 예외로 실행 전체가 죽는 대신 "그런 Tool은 없다"는 답이 돌아갑니다.
	 *
	 * 자동 설정의 빈을 새로 만들지 않고 감싸기만 하므로 spring.ai.tools.limits 같은 설정은 그대로 적용됩니다.
	 * 기본 ChatClient와 ChatProviders가 만드는 다른 provider의 ChatClient 모두 이 빈을 쓰므로 함께 적용됩니다.
	 * BeanPostProcessor는 다른 빈보다 먼저 만들어져야 해서 static 메소드로 둡니다.
	 * </pre>
	 */
	@Bean
	static BeanPostProcessor unknownToolGuardPostProcessor() {
		return new BeanPostProcessor() {
			@Override
			public Object postProcessAfterInitialization(Object bean, String beanName) {
				if (bean instanceof ToolCallingManager && !(bean instanceof UnknownToolGuard)) {
					return new UnknownToolGuard((ToolCallingManager) bean);
				}
				return bean;
			}
		};
	}

	/**
	 * <pre>
	 * spring.ai.openai.chat.options.extra-body에 적은 목록을 목록 그대로 보내게 고칩니다.
	 *
	 * extra-body는 Map으로 묶이는데, Spring은 그 안의 목록(예: order: [ a, b ])을 목록이 아니라
	 * {"0": a, "1": b} 같은 번호 묶음으로 읽어 들입니다. 그대로 보내면 받는 쪽이
	 * "목록이 와야 하는데 객체가 왔다"며 요청을 거절합니다(OpenRouter의 provider.order 등).
	 * 그래서 설정을 읽어 들인 직후에 열쇠가 0, 1, 2 … 차례로만 된 묶음을 목록으로 되돌립니다.
	 * BeanPostProcessor는 다른 빈보다 먼저 만들어져야 해서 static 메소드로 둡니다.
	 * </pre>
	 */
	@Bean
	static BeanPostProcessor openAiExtraBodyListPostProcessor() {
		return new BeanPostProcessor() {
			@Override
			public Object postProcessAfterInitialization(Object bean, String beanName) {
				if (bean instanceof OpenAiChatProperties) {
					OpenAiChatProperties.Options options = ((OpenAiChatProperties) bean).getOptions();
					if (options != null && options.getExtraBody() != null && !options.getExtraBody().isEmpty()) {
						@SuppressWarnings("unchecked")
						Map<String, Object> restored = (Map<String, Object>) restoreLists(options.getExtraBody());
						options.setExtraBody(restored);
					}
				}
				return bean;
			}
		};
	}

	/**
	 * <pre>
	 * 값 안의 번호 묶음({"0": a, "1": b})을 목록([a, b])으로 되돌립니다. 안쪽까지 모두 살핍니다.
	 * 열쇠가 0부터 빠짐없이 이어진 숫자일 때만 목록으로 봅니다. 그 밖의 묶음과 값은 그대로 둡니다.
	 * </pre>
	 *
	 * @param value 살펴볼 값
	 * @return 번호 묶음을 목록으로 바꾼 값
	 */
	static Object restoreLists(Object value) {
		if (!(value instanceof Map)) {
			if (value instanceof List) {
				List<Object> items = new ArrayList<Object>();
				for (Object item : (List<?>) value) {
					items.add(restoreLists(item));
				}
				return items;
			}
			return value;
		}
		Map<?, ?> map = (Map<?, ?>) value;
		boolean indexed = !map.isEmpty();
		for (int i = 0; indexed && i < map.size(); i++) {
			if (!map.containsKey(String.valueOf(i))) {
				indexed = false;
			}
		}
		if (indexed) {
			List<Object> items = new ArrayList<Object>();
			for (int i = 0; i < map.size(); i++) {
				items.add(restoreLists(map.get(String.valueOf(i))));
			}
			return items;
		}
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		for (Map.Entry<?, ?> entry : map.entrySet()) {
			result.put(String.valueOf(entry.getKey()), restoreLists(entry.getValue()));
		}
		return result;
	}

	/**
	 * <pre>
	 * LLM 호출 한 번에 실어 보낼 옵션을 만들어 줍니다. 실어 보낼 것이 없으면 null입니다.
	 * runtime.agent.AgentExecutor가 호출마다 이 메소드로 옵션을 받아 붙입니다.
	 *
	 * provider가 openai일 때는 응답 대기 시간(spring.ai.openai.timeout)을 여기서 직접 넣어 줍니다.
	 * 이유: Spring AI(2.0.1)의 OpenAiChatModel은 호출할 때마다 "요청 옵션의 timeout"을 꺼내 그 요청의 대기 시간으로 씁니다.
	 * 그런데 이 값은 설정 파일로 바꿀 길이 없고 기본 60초로 굳어 있습니다. spring.ai.openai.timeout은 HTTP 클라이언트의
	 * 기본값으로만 들어가고, 요청마다 60초가 그 위를 덮어씁니다. 그래서 설정에 5m을 적어도 60초에 끊깁니다.
	 * 이렇게 끊기면 오류는 이런 모양으로 남습니다
	 * ("Error reading response (원인: InterruptedIOException: timeout <- StreamResetException: stream was reset: CANCEL)").
	 *
	 * ChatClient의 기본 옵션(defaultOptions)에 넣지 않는 이유: 호출할 때 옵션을 따로 주면(Agent의 model 지정)
	 * 기본 옵션이 통째로 바뀌어서 timeout이 사라집니다. 그래서 호출마다 넣습니다.
	 * 여기서 넣지 않은 값(기본 모델, max-tokens, temperature 등)은 설정 파일의 값이 그대로 쓰입니다.
	 *
	 * 추론 세기(Agent의 reasoning)도 여기서 넣습니다. 보내는 방법이 provider마다 달라서 provider별로 옵션을 만듭니다.
	 *
	 *   reasoning   openai(OpenRouter 포함)      ollama            anthropic
	 *   none        reasoning_effort=none       think=false       thinking 끔
	 *   low         reasoning_effort=low        think=true        thinking 예산 1024 토큰
	 *   medium      reasoning_effort=medium     think=true        thinking 예산 2048 토큰
	 *   high        reasoning_effort=high       think=true        thinking 예산 4096 토큰
	 *
	 * - ollama는 모델 대부분이 켜기/끄기만 받아서 low/medium/high를 모두 "켜기"로 보냅니다.
	 * - anthropic의 thinking 예산은 max-tokens보다 작아야 합니다. max-tokens를 4096 이하로 쓰면 high는 오류가 납니다.
	 * - reasoning을 적지 않은 Agent에는 아무것도 넣지 않습니다(provider와 모델의 기본 동작을 씁니다).
	 * </pre>
	 *
	 * @param provider  이번 호출이 가는 provider입니다(ConfigProviders.resolve()). 옵션은 그 provider에 맞는 종류로 만듭니다.
	 * @param model     이번 호출에서 쓸 모델명입니다. 비어 있으면 provider 공통 기본 모델을 씁니다.
	 * @param reasoning 이번 호출의 추론 세기입니다(none/low/medium/high). 비어 있으면 provider와 모델의 기본 동작을 씁니다.
	 * @param temperature 이번 호출의 temperature입니다. 비어 있으면 provider 설정값을 씁니다.
	 * @param timeoutSeconds 이번 호출이 답을 기다리는 시간(초)입니다. 비어 있으면 provider 설정값을 씁니다. 지금은 provider가 openai일 때만 적용됩니다.
	 */
	public ChatOptions.Builder<?> requestOptions(String provider, String model, String reasoning, Double temperature, Integer timeoutSeconds) {
		return this.requestOptions(provider, model, reasoning, temperature, timeoutSeconds, null);
	}

	/**
	 * <pre>
	 * 위와 같고, 응답 한 번의 출력 토큰 상한(Agent의 model.maxTokens)도 넣습니다.
	 * 상한은 provider와 상관없이 같은 값(max_tokens)으로 갑니다. 추론 글도 이 상한을 함께 씁니다.
	 * anthropic은 thinking 예산이 이 값보다 작아야 합니다(reasoning high면 4096보다 크게).
	 * </pre>
	 *
	 * @param maxTokens 이번 호출의 출력 토큰 상한입니다. 비어 있으면 provider 설정값을 씁니다.
	 */
	public ChatOptions.Builder<?> requestOptions(String provider, String model, String reasoning, Double temperature, Integer timeoutSeconds, Integer maxTokens) {
		ChatOptions.Builder<?> options = null;
		if ("openai".equals(provider)) {
			options = this.openAiOptions(reasoning, timeoutSeconds);
		} else if ("ollama".equals(provider)) {
			options = this.ollamaOptions(reasoning);
		} else if ("anthropic".equals(provider)) {
			options = this.anthropicOptions(reasoning);
		}
		if (!StringUtil.isEmpty(model)) {
			if (options == null) {
				options = ChatOptions.builder();
			}
			options = options.model(model);
		}
		if (temperature != null) {
			if (options == null) {
				options = ChatOptions.builder();
			}
			options = options.temperature(temperature);
		}
		if (maxTokens != null) {
			if (options == null) {
				options = ChatOptions.builder();
			}
			options = options.maxTokens(maxTokens);
		}
		return options;
	}

	/**
	 * openai용 옵션입니다. 응답 대기 시간과 추론 세기를 넣습니다. 넣을 것이 없으면 null입니다.
	 * 응답 대기 시간은 Agent가 적은 값(execution.timeoutSeconds)이 있으면 그 값을, 없으면 spring.ai.openai.timeout을 씁니다.
	 */
	private ChatOptions.Builder<?> openAiOptions(String reasoning, Integer timeoutSeconds) {
		String timeout = configProperty.getProperty("spring.ai.openai.timeout");
		if (StringUtil.isEmpty(timeout) && timeoutSeconds == null && StringUtil.isEmpty(reasoning)) {
			return null;
		}
		OpenAiChatOptions.Builder options = OpenAiChatOptions.builder();
		if (timeoutSeconds != null) {
			options.timeout(Duration.ofSeconds(timeoutSeconds.longValue()));
		} else if (!StringUtil.isEmpty(timeout)) {
			options.timeout(DurationStyle.detectAndParse(timeout.trim()));
		}
		if (!StringUtil.isEmpty(reasoning)) {
			options.reasoningEffort(reasoning);
		}
		return options;
	}

	/** ollama용 옵션입니다. 추론을 켜거나 끕니다. reasoning이 비어 있으면 null입니다. */
	private ChatOptions.Builder<?> ollamaOptions(String reasoning) {
		if (StringUtil.isEmpty(reasoning)) {
			return null;
		}
		OllamaChatOptions.Builder options = OllamaChatOptions.builder();
		if (AgentDefinition.REASONING_NONE.equals(reasoning)) {
			options.disableThinking();
		} else {
			options.enableThinking();
		}
		return options;
	}

	/** anthropic용 옵션입니다. thinking을 끄거나, 세기에 맞는 예산으로 켭니다. reasoning이 비어 있으면 null입니다. */
	private ChatOptions.Builder<?> anthropicOptions(String reasoning) {
		if (StringUtil.isEmpty(reasoning)) {
			return null;
		}
		AnthropicChatOptions.Builder options = AnthropicChatOptions.builder();
		if (AgentDefinition.REASONING_NONE.equals(reasoning)) {
			options.thinkingDisabled();
		} else if ("low".equals(reasoning)) {
			options.thinkingEnabled(1024L);
		} else if ("medium".equals(reasoning)) {
			options.thinkingEnabled(2048L);
		} else {
			options.thinkingEnabled(4096L);
		}
		return options;
	}

}
