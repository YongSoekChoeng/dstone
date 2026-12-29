package net.dstone.ai.common.llm;

import java.io.IOException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.springframework.ai.chat.model.ChatResponse;

import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;
import okio.BufferedSource;

/**
 * <pre>
 * LLM의 답을 조각으로 받으면서, 생각이 같은 내용을 되풀이하기 시작하면 그 자리에서 연결을 끊습니다.
 *
 * 왜 필요한가:
 * 한꺼번에 받으면 답이 다 끝나야 맴돈 것을 압니다. 2026-12-29에는 같은 글자만 되풀이하는 답을 출력 한도(6만 토큰)까지
 * 4분 9초 동안 받은 뒤에야 버렸습니다.
 *
 * 어떻게 하는가:
 * 요청의 stream을 켜서 보내고, 온 조각을 ChatStreamMerger가 모아 한꺼번에 받은 답과 같은 모양의 JSON으로 돌려줍니다.
 * 그래서 이 위의 코드(Spring AI, Advisor, 로그)는 예전과 똑같은 답을 받습니다. Spring AI의 stream()을 쓰지 않은 까닭은,
 * 조각을 합치는 방식이 call()과 달라 Tool 호출과 토큰 수가 달라질 수 있어서입니다.
 * 되풀이라서 끊은 답은 출력 한도에 걸린 답과 같은 모양이라, RunawayRetryAdvisor가 조건을 바꿔 다시 부릅니다.
 *
 * 손대지 않는 것: 채팅 답이 아닌 요청(임베딩 등), 이미 stream으로 보내는 요청(채팅 화면), stream을 모르고 JSON으로 답한 서버의 답, 오류 답.
 * 답이 끝나기 전에 연결이 끊기면 예외를 던집니다. 그러면 LLM 클라이언트가 설정(max-retries)대로 다시 부릅니다.
 *
 * openai 방식(OpenRouter, vLLM 등)으로 부를 때만 쓰입니다. 설정 dstone.ai.agent.loop-cut이 false면 끼우지 않습니다(ConfigChatClient).
 * </pre>
 */
public class ChatStreamInterceptor implements Interceptor {

	private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(ChatStreamInterceptor.class);

	private static final ObjectMapper MAPPER = new ObjectMapper();
	private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

	/**
	 * 되풀이라서 끊은 답인가.
	 *
	 * @param response 모델 응답
	 */
	public static boolean isLoopCut(ChatResponse response) {
		return response != null && response.getMetadata() != null && Boolean.TRUE.equals(response.getMetadata().get(ChatStreamMerger.LOOP_CUT));
	}

	@Override
	public Response intercept(Chain chain) throws IOException {
		Request request = chain.request();
		if (request.body() == null || !request.url().encodedPath().endsWith("/chat/completions")) {
			return chain.proceed(request);
		}
		Buffer buffer = new Buffer();
		request.body().writeTo(buffer);
		byte[] original = buffer.readByteArray();
		byte[] streamed = withStream(original);
		if (streamed == null) {
			return chain.proceed(request.newBuilder().method(request.method(), RequestBody.create(original, request.body().contentType())).build());
		}
		Response response = chain.proceed(request.newBuilder()
			.method(request.method(), RequestBody.create(streamed, request.body().contentType())).build());
		MediaType type = response.body() == null ? null : response.body().contentType();
		if (!response.isSuccessful() || type == null || !"event-stream".equals(type.subtype())) {
			return response;
		}
		String json;
		try {
			json = read(response.body().source());
		} finally {
			// 끊을 때도 여기로 옵니다. 닫으면 서버도 답을 그만 만듭니다
			response.close();
		}
		return response.newBuilder().removeHeader("Content-Length").removeHeader("Transfer-Encoding")
			.header("Content-Type", JSON.toString()).body(ResponseBody.create(json, JSON)).build();
	}

	/** stream을 켠 요청 본문입니다. 이미 켜져 있거나 JSON 객체가 아니면 null입니다. */
	private static byte[] withStream(byte[] body) throws IOException {
		JsonNode root;
		try {
			root = MAPPER.readTree(body);
		} catch (JsonProcessingException e) {
			return null;
		}
		if (!(root instanceof ObjectNode) || root.path("stream").asBoolean(false)) {
			return null;
		}
		ObjectNode changed = (ObjectNode) root;
		changed.put("stream", true);
		// 토큰 수는 따로 달라고 해야 마지막 조각에 담겨 옵니다
		changed.putObject("stream_options").put("include_usage", true);
		return MAPPER.writeValueAsBytes(changed);
	}

	/** 조각을 끝까지 읽어 모읍니다. 되풀이가 보이면 더 읽지 않습니다. */
	private static String read(BufferedSource source) throws IOException {
		ChatStreamMerger merger = new ChatStreamMerger();
		boolean done = false;
		String line = source.readUtf8Line();
		while (line != null) {
			// "data:"로 시작하지 않는 줄은 빈 줄이거나 연결을 붙들어 두는 말이라 넘깁니다
			if (line.startsWith("data:")) {
				String data = line.substring("data:".length()).trim();
				if ("[DONE]".equals(data)) {
					done = true;
					break;
				}
				if (!data.isEmpty()) {
					merger.add(data);
				}
				if (merger.isLooping()) {
					LOGGER.info("dstone-ai-engine llm: 생각이 같은 내용을 되풀이해 " + merger.reasoningChars() + "자에서 끊었습니다");
					return merger.toJson();
				}
			}
			line = source.readUtf8Line();
		}
		if (!done && !merger.isFinished()) {
			throw new IOException("LLM의 답이 끝나기 전에 연결이 끊겼습니다");
		}
		return merger.toJson();
	}

}
