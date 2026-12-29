package net.dstone.ai.common.llm;

import java.io.IOException;
import java.util.Iterator;
import java.util.Map;
import java.util.TreeMap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * <pre>
 * 조각조각 온 LLM 답(OpenAI 호환 스트리밍)을 모아, 한꺼번에 받은 답과 같은 모양의 JSON으로 만듭니다.
 * 답 하나에 하나씩 만들어 씁니다.
 *
 * 모으면서 생각 글이 같은 내용을 되풀이하는지도 봅니다(RepeatedText). 답 글이나 Tool 호출을 쓰기 시작한 뒤에는 보지 않습니다.
 * 답과 코드에는 비슷한 줄이 많은 것이 정상이기 때문입니다.
 *
 * 되풀이라서 끊은 답은 finish_reason을 length로 적고, 맨 바깥에 loop_cut: true를 붙입니다. 출력 한도에 걸린 답과 모양이 같아서,
 * 버리고 다시 부르는 일은 RunawayRetryAdvisor가 하던 대로 합니다.
 * </pre>
 */
class ChatStreamMerger {

	/** 되풀이라서 끊은 답에 붙이는 표시입니다. Spring AI가 응답 metadata에 같은 이름으로 담아 줍니다. */
	static final String LOOP_CUT = "loop_cut";

	/** 생각 글이 이만큼 늘 때마다 되풀이하는지 봅니다. */
	static final int CHECK_EVERY_CHARS = 1000;

	/** 끊은 답의 출력 토큰을 어림할 때 쓰는, 토큰 하나의 글자 수입니다(2026-12-29에 잰 생각 글은 토큰 하나에 2~3자). */
	static final int CHARS_PER_TOKEN = 3;

	private static final ObjectMapper MAPPER = new ObjectMapper();

	/** 생각 글이 담겨 오는 이름입니다. 서버마다 다릅니다. */
	private static final String[] REASONING_KEYS = { "reasoning_content", "reasoning" };

	/** 답 하나(choice)를 모으는 곳입니다. */
	private static final class ChoiceParts {
		String role;
		StringBuilder content;
		StringBuilder refusal;
		final StringBuilder[] reasoning = new StringBuilder[REASONING_KEYS.length];
		final Map<Integer, ObjectNode> toolCalls = new TreeMap<Integer, ObjectNode>();
		String finishReason;
		int checkedChars;
	}

	/** id, model처럼 답 전체에 하나뿐인 값입니다. */
	private final ObjectNode root = MAPPER.createObjectNode();
	private final Map<Integer, ChoiceParts> choices = new TreeMap<Integer, ChoiceParts>();
	private JsonNode usage;
	private boolean looping;

	/**
	 * 조각 하나를 더합니다.
	 *
	 * @param json 조각의 JSON 글
	 * @throws IOException JSON이 아니거나, 서버가 도중에 오류를 알려 왔을 때
	 */
	void add(String json) throws IOException {
		JsonNode chunk = MAPPER.readTree(json);
		if (chunk.hasNonNull("error")) {
			JsonNode error = chunk.get("error");
			throw new IOException("LLM 서버가 답을 보내다가 오류를 알려 왔습니다: " + error.path("code").asText("") + " " + error.path("message").asText(error.toString()));
		}
		Iterator<Map.Entry<String, JsonNode>> fields = chunk.fields();
		while (fields.hasNext()) {
			Map.Entry<String, JsonNode> field = fields.next();
			String name = field.getKey();
			if (!"choices".equals(name) && !"usage".equals(name) && !field.getValue().isNull() && !this.root.has(name)) {
				this.root.set(name, field.getValue());
			}
		}
		if (chunk.hasNonNull("usage")) {
			this.usage = chunk.get("usage");
		}
		for (JsonNode choice : chunk.path("choices")) {
			this.addChoice(choice);
		}
	}

	private void addChoice(JsonNode choice) {
		Integer index = Integer.valueOf(choice.path("index").asInt(0));
		ChoiceParts parts = this.choices.get(index);
		if (parts == null) {
			parts = new ChoiceParts();
			this.choices.put(index, parts);
		}
		if (choice.hasNonNull("finish_reason")) {
			parts.finishReason = choice.get("finish_reason").asText();
		}
		JsonNode delta = choice.path("delta");
		if (delta.hasNonNull("role") && parts.role == null) {
			parts.role = delta.get("role").asText();
		}
		parts.content = append(parts.content, delta, "content");
		parts.refusal = append(parts.refusal, delta, "refusal");
		for (int i = 0; i < REASONING_KEYS.length; i++) {
			parts.reasoning[i] = append(parts.reasoning[i], delta, REASONING_KEYS[i]);
		}
		for (JsonNode call : delta.path("tool_calls")) {
			addToolCall(parts, call);
		}
		this.watch(parts);
	}

	private static StringBuilder append(StringBuilder sb, JsonNode delta, String name) {
		if (!delta.hasNonNull(name)) {
			return sb;
		}
		StringBuilder target = sb == null ? new StringBuilder() : sb;
		return target.append(delta.get(name).asText());
	}

	/** Tool 호출 조각을 더합니다. 이름은 처음 온 것을 쓰고, 인자는 이어 붙입니다. */
	private static void addToolCall(ChoiceParts parts, JsonNode call) {
		Integer index = Integer.valueOf(call.hasNonNull("index") ? call.get("index").asInt() : toolIndexOf(parts, call));
		ObjectNode merged = parts.toolCalls.get(index);
		if (merged == null) {
			merged = MAPPER.createObjectNode();
			merged.put("type", "function");
			merged.putObject("function").put("name", "").put("arguments", "");
			parts.toolCalls.put(index, merged);
		}
		Iterator<Map.Entry<String, JsonNode>> fields = call.fields();
		while (fields.hasNext()) {
			Map.Entry<String, JsonNode> field = fields.next();
			String name = field.getKey();
			if ("index".equals(name) || "function".equals(name) || "type".equals(name) || field.getValue().isNull()) {
				continue;
			}
			// 뒤 조각에 빈 id를 보내는 서버가 있어, 비어 있지 않은 첫 값을 남깁니다
			if (merged.path(name).asText("").isEmpty()) {
				merged.set(name, field.getValue());
			}
		}
		ObjectNode function = (ObjectNode) merged.get("function");
		JsonNode part = call.path("function");
		if (function.get("name").asText().isEmpty() && part.hasNonNull("name")) {
			function.put("name", part.get("name").asText());
		}
		if (part.hasNonNull("arguments")) {
			function.put("arguments", function.get("arguments").asText() + part.get("arguments").asText());
		}
	}

	/** 순번 없이 온 Tool 호출의 자리입니다. id가 새로 왔으면 새 호출, 아니면 마지막 호출에 잇습니다. */
	private static int toolIndexOf(ChoiceParts parts, JsonNode call) {
		int size = parts.toolCalls.size();
		return size == 0 || !call.path("id").asText("").isEmpty() ? size : size - 1;
	}

	/** 생각 글이 되풀이되는지 봅니다. */
	private void watch(ChoiceParts parts) {
		if (this.looping || !parts.toolCalls.isEmpty() || (parts.content != null && !parts.content.toString().isBlank())) {
			return;
		}
		for (StringBuilder reasoning : parts.reasoning) {
			if (reasoning != null && reasoning.length() - parts.checkedChars >= CHECK_EVERY_CHARS) {
				parts.checkedChars = reasoning.length();
				this.looping = RepeatedText.isRepeating(reasoning);
				return;
			}
		}
	}

	/** 생각 글이 같은 내용을 되풀이하고 있는가. 참이면 더 받지 말고 끊습니다. */
	boolean isLooping() {
		return this.looping;
	}

	/** 답이 끝까지 왔는가(finish_reason을 받았는가). */
	boolean isFinished() {
		if (this.choices.isEmpty()) {
			return false;
		}
		for (ChoiceParts parts : this.choices.values()) {
			if (parts.finishReason == null) {
				return false;
			}
		}
		return true;
	}

	/** 지금까지 받은 생각 글의 글자 수입니다(기록용). */
	int reasoningChars() {
		int chars = 0;
		for (ChoiceParts parts : this.choices.values()) {
			for (StringBuilder reasoning : parts.reasoning) {
				chars = Math.max(chars, reasoning == null ? 0 : reasoning.length());
			}
		}
		return chars;
	}

	/** 모은 답을 한꺼번에 받은 답과 같은 모양의 JSON 글로 만듭니다. */
	String toJson() throws IOException {
		ObjectNode result = this.root.deepCopy();
		result.put("object", "chat.completion");
		ArrayNode list = result.putArray("choices");
		for (Map.Entry<Integer, ChoiceParts> entry : this.choices.entrySet()) {
			ChoiceParts parts = entry.getValue();
			ObjectNode choice = list.addObject();
			choice.put("index", entry.getKey());
			choice.put("finish_reason", this.looping ? "length" : parts.finishReason == null ? "stop" : parts.finishReason);
			choice.putNull("logprobs");
			ObjectNode message = choice.putObject("message");
			message.put("role", parts.role == null ? "assistant" : parts.role);
			message.put("content", parts.content == null ? null : parts.content.toString());
			message.put("refusal", parts.refusal == null ? null : parts.refusal.toString());
			for (int i = 0; i < REASONING_KEYS.length; i++) {
				if (parts.reasoning[i] != null) {
					message.put(REASONING_KEYS[i], parts.reasoning[i].toString());
				}
			}
			if (!parts.toolCalls.isEmpty()) {
				ArrayNode calls = message.putArray("tool_calls");
				for (ObjectNode call : parts.toolCalls.values()) {
					calls.add(call);
				}
			}
		}
		if (this.usage != null) {
			result.set("usage", this.usage);
		} else if (this.looping) {
			// 토큰 수는 답이 끝날 때 오므로, 끊은 답에는 없습니다. 생각 글의 길이로 출력 토큰을 어림합니다(입력은 알 수 없어 0)
			int tokens = this.reasoningChars() / CHARS_PER_TOKEN;
			result.putObject("usage").put("prompt_tokens", 0).put("completion_tokens", tokens).put("total_tokens", tokens);
		}
		if (this.looping) {
			result.put(LOOP_CUT, true);
		}
		return MAPPER.writeValueAsString(result);
	}

}
