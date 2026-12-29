package net.dstone.ai.common.llm;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.http.okhttp.OpenAiHttpClientBuilderCustomizer;
import org.springframework.ai.openai.http.okhttp.SpringAiOpenAiHttpClient;
import org.springframework.ai.openai.setup.OpenAiSetup;

import io.micrometer.observation.ObservationRegistry;

/**
 * <pre>
 * 답을 조각으로 받아도 한꺼번에 받을 때와 같은 결과가 나오는지, 되풀이하면 끊는지 봅니다.
 * 가짜 LLM 서버를 띄우고 Spring AI의 OpenAiChatModel로 실제처럼 부릅니다.
 * </pre>
 */
public class ChatStreamInterceptorTest {

	private static final ObjectMapper MAPPER = new ObjectMapper();
	private static final String USAGE = "{\"prompt_tokens\":100,\"completion_tokens\":30,\"total_tokens\":130,"
		+ "\"prompt_tokens_details\":{\"cached_tokens\":64},\"completion_tokens_details\":{\"reasoning_tokens\":12}}";

	private HttpServer server;
	private ExecutorService pool;
	/** 서버가 받은 요청 본문들 */
	private final List<JsonNode> requests = Collections.synchronizedList(new ArrayList<JsonNode>());
	/** stream 요청에 차례로 보낼 조각들 */
	private final List<String> events = new ArrayList<String>();
	/** 한꺼번에 달라는 요청에 줄 답 */
	private String whole = "{}";
	/** 참이면 stream 요청에도 whole을 JSON으로 준다 */
	private boolean ignoresStream;
	private int status = 200;
	/** 조각을 다 보낸 뒤 마지막 조각을 끝없이 되풀이해 보낼지 */
	private boolean endless;
	private volatile boolean clientGone;

	@BeforeEach
	void setUp() throws Exception {
		this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		this.pool = Executors.newCachedThreadPool();
		this.server.setExecutor(this.pool);
		this.server.createContext("/", new HttpHandler() {
			@Override
			public void handle(HttpExchange exchange) throws IOException {
				ChatStreamInterceptorTest.this.answer(exchange);
			}
		});
		this.server.start();
	}

	@AfterEach
	void tearDown() {
		this.server.stop(0);
		this.pool.shutdownNow();
	}

	private void answer(HttpExchange exchange) throws IOException {
		JsonNode request = MAPPER.readTree(exchange.getRequestBody().readAllBytes());
		this.requests.add(request);
		if (this.status != 200 || this.ignoresStream || !request.path("stream").asBoolean(false)) {
			byte[] body = this.whole.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(this.status, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
			return;
		}
		exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
		exchange.sendResponseHeaders(200, 0);
		OutputStream out = exchange.getResponseBody();
		try {
			out.write(": 연결 유지\n\n".getBytes(StandardCharsets.UTF_8));
			for (String event : this.events) {
				out.write(("data: " + event + "\n\n").getBytes(StandardCharsets.UTF_8));
				out.flush();
			}
			// 끝없이 보내도 시험이 멈추지 않게 상한을 둔다
			for (int i = 0; this.endless && i < 200000; i++) {
				out.write(("data: " + this.events.get(this.events.size() - 1) + "\n\n").getBytes(StandardCharsets.UTF_8));
				out.flush();
			}
			exchange.close();
		} catch (IOException e) {
			this.clientGone = true;
		}
	}

	private OpenAiChatModel model(final boolean streamed) {
		OpenAiHttpClientBuilderCustomizer customizer = new OpenAiHttpClientBuilderCustomizer() {
			@Override
			public void customize(SpringAiOpenAiHttpClient.Builder builder) {
				if (streamed) {
					builder.interceptor(new ChatStreamInterceptor());
				}
			}
		};
		String url = "http://127.0.0.1:" + this.server.getAddress().getPort() + "/v1";
		return OpenAiChatModel.builder()
			.openAiClient(OpenAiSetup.setupSyncClient(url, "test", null, null, null, null
				, false, false, "m", Duration.ofSeconds(20), 0, null, null, ObservationRegistry.NOOP, null, List.of(customizer)))
			.openAiClientAsync(OpenAiSetup.setupAsyncClient(url, "test", null, null, null, null
				, false, false, "m", Duration.ofSeconds(20), 0, null, null, ObservationRegistry.NOOP, null, List.of(customizer)))
			.options(OpenAiChatOptions.builder().model("m").temperature(0.2).maxTokens(500).build()).build();
	}

	private static String delta(String delta, String finish) {
		return "{\"id\":\"g1\",\"object\":\"chat.completion.chunk\",\"created\":1700000000,\"model\":\"m\",\"provider\":\"p\",\"choices\":[{\"index\":0,\"delta\":"
			+ delta + ",\"finish_reason\":" + (finish == null ? "null" : "\"" + finish + "\"") + "}]}";
	}

	private static String usageOnly() {
		return "{\"id\":\"g1\",\"object\":\"chat.completion.chunk\",\"created\":1700000000,\"model\":\"m\",\"choices\":[],\"usage\":" + USAGE + "}";
	}

	private static String whole(String message, String finish) {
		return "{\"id\":\"g1\",\"object\":\"chat.completion\",\"created\":1700000000,\"model\":\"m\",\"provider\":\"p\",\"choices\":[{\"index\":0,\"logprobs\":null,\"message\":"
			+ message + ",\"finish_reason\":\"" + finish + "\"}],\"usage\":" + USAGE + "}";
	}

	/** 불렀을 때 나는 예외입니다. 나지 않으면 null입니다. */
	private Throwable failure() {
		try {
			this.model(true).call(new Prompt("질문"));
			return null;
		} catch (RuntimeException e) {
			return e;
		}
	}

	/** 두 방식의 답이 같은지 봅니다. */
	private void assertSame() {
		ChatResponse before = this.model(false).call(new Prompt("질문"));
		ChatResponse after = this.model(true).call(new Prompt("질문"));
		AssistantMessage expected = before.getResult().getOutput();
		AssistantMessage actual = after.getResult().getOutput();
		assertThat(actual.getText()).isEqualTo(expected.getText());
		assertThat(actual.getToolCalls()).isEqualTo(expected.getToolCalls());
		assertThat(actual.getMetadata()).isEqualTo(expected.getMetadata());
		assertThat(after.getResult().getMetadata().getFinishReason()).isEqualTo(before.getResult().getMetadata().getFinishReason());
		assertThat(after.getMetadata().getId()).isEqualTo(before.getMetadata().getId());
		assertThat(after.getMetadata().getModel()).isEqualTo(before.getMetadata().getModel());
		assertThat(after.getMetadata().getUsage()).isEqualTo(before.getMetadata().getUsage());
		assertThat(ChatStreamInterceptor.isLoopCut(after)).isFalse();
		// 요청은 stream 두 칸만 다르다
		JsonNode sent = this.requests.get(1).deepCopy();
		assertThat(sent.path("stream").asBoolean()).isTrue();
		assertThat(sent.path("stream_options").path("include_usage").asBoolean()).isTrue();
		((com.fasterxml.jackson.databind.node.ObjectNode) sent).remove(List.of("stream", "stream_options"));
		assertThat(sent).isEqualTo(this.requests.get(0));
	}

	@Test
	void 글로_된_답은_한꺼번에_받을_때와_같다() {
		this.whole = whole("{\"role\":\"assistant\",\"content\":\"안녕하세요\",\"refusal\":null,\"reasoning\":\"생각 하나 둘\"}", "stop");
		this.events.add(delta("{\"role\":\"assistant\",\"content\":\"\",\"reasoning\":\"생각 \"}", null));
		this.events.add(delta("{\"content\":\"\",\"reasoning\":\"하나 둘\"}", null));
		this.events.add(delta("{\"content\":\"안녕\",\"reasoning\":null}", null));
		this.events.add(delta("{\"content\":\"하세요\"}", null));
		this.events.add(delta("{\"content\":\"\"}", "stop"));
		this.events.add(usageOnly());
		this.events.add("[DONE]");
		this.assertSame();
	}

	@Test
	void Tool_호출_여러_개가_섞여_와도_한꺼번에_받을_때와_같다() {
		this.whole = whole("{\"role\":\"assistant\",\"content\":null,\"refusal\":null,\"reasoning_content\":\"찾자\",\"tool_calls\":["
			+ "{\"id\":\"c1\",\"type\":\"function\",\"function\":{\"name\":\"find\",\"arguments\":\"{\\\"q\\\":\\\"가\\\"}\"}},"
			+ "{\"id\":\"c2\",\"type\":\"function\",\"function\":{\"name\":\"read\",\"arguments\":\"{}\"}}]}", "tool_calls");
		this.events.add(delta("{\"role\":\"assistant\",\"content\":null,\"reasoning_content\":\"찾자\"}", null));
		this.events.add(delta("{\"tool_calls\":[{\"index\":0,\"id\":\"c1\",\"type\":\"function\",\"function\":{\"name\":\"find\",\"arguments\":\"\"}}]}", null));
		this.events.add(delta("{\"tool_calls\":[{\"index\":0,\"id\":\"\",\"function\":{\"arguments\":\"{\\\"q\\\":\"}}]}", null));
		this.events.add(delta("{\"tool_calls\":[{\"index\":1,\"id\":\"c2\",\"type\":\"function\",\"function\":{\"name\":\"read\",\"arguments\":\"{}\"}}]}", null));
		this.events.add(delta("{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\"\\\"가\\\"}\"}}]}", null));
		this.events.add(delta("{}", "tool_calls"));
		this.events.add(usageOnly());
		this.events.add("[DONE]");
		this.assertSame();
	}

	@Test
	void 생각이_되풀이되면_끊고_출력_한도에_걸린_답과_같은_모양으로_준다() throws Exception {
		this.events.add(delta("{\"role\":\"assistant\",\"content\":\"\",\"reasoning\":\"먼저 결론은 이렇다. \"}", null));
		this.events.add(delta("{\"content\":\"\",\"reasoning\":\"" + "가".repeat(10) + "\"}", null));
		this.endless = true;
		ChatResponse response = this.model(true).call(new Prompt("질문"));
		assertThat(ChatStreamInterceptor.isLoopCut(response)).isTrue();
		assertThat(response.getResult().getMetadata().getFinishReason()).isEqualTo("LENGTH");
		assertThat(response.getResult().getOutput().getText()).isEmpty();
		assertThat(response.getResult().getOutput().hasToolCalls()).isFalse();
		String reasoning = String.valueOf(response.getResult().getOutput().getMetadata().get("reasoningContent"));
		assertThat(reasoning).startsWith("먼저 결론은 이렇다.").hasSizeLessThan(6000);
		assertThat(response.getMetadata().getUsage().getCompletionTokens()).isPositive();
		// 서버도 보내기를 그만둔다
		for (int i = 0; i < 100 && !this.clientGone; i++) {
			Thread.sleep(50);
		}
		assertThat(this.clientGone).isTrue();
	}

	@Test
	void 답_글이_되풀이되는_것은_끊지_않는다() {
		this.events.add(delta("{\"role\":\"assistant\",\"content\":\"표\"}", null));
		for (int i = 0; i < 20; i++) {
			this.events.add(delta("{\"content\":\"" + "가".repeat(500) + "\"}", null));
		}
		this.events.add(delta("{}", "stop"));
		this.events.add("[DONE]");
		ChatResponse response = this.model(true).call(new Prompt("질문"));
		assertThat(ChatStreamInterceptor.isLoopCut(response)).isFalse();
		assertThat(response.getResult().getOutput().getText()).hasSize(10001);
	}

	@Test
	void stream을_모르는_서버가_준_답과_오류는_그대로_넘긴다() {
		this.whole = whole("{\"role\":\"assistant\",\"content\":\"답\",\"refusal\":null}", "stop");
		this.ignoresStream = true;
		assertThat(this.model(true).call(new Prompt("질문")).getResult().getOutput().getText()).isEqualTo("답");
		this.status = 400;
		this.whole = "{\"error\":{\"message\":\"잘못된 요청\",\"code\":400}}";
		assertThat(this.failure()).hasMessageContaining("400");
	}

	@Test
	void 답이_끝나기_전에_끊기거나_도중에_오류가_오면_예외다() {
		this.events.add(delta("{\"role\":\"assistant\",\"content\":\"반쪽\"}", null));
		assertThat(this.failure()).hasRootCauseMessage("LLM의 답이 끝나기 전에 연결이 끊겼습니다");
		this.events.add("{\"error\":{\"message\":\"서버 과부하\",\"code\":502}}");
		assertThat(this.failure()).hasStackTraceContaining("서버 과부하");
	}

}
