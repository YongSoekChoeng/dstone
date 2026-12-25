package net.dstone.ai.common.advisors;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;

import com.fasterxml.jackson.databind.ObjectMapper;

import reactor.core.publisher.Flux;

/**
 * <pre>
 * LLM을 부르기 직전에, 새 스냅샷이 생겨 낡은 것이 된 지난 Tool 결과의 스냅샷 구획을 짧은 표시로 바꾸는 Advisor입니다.
 *
 * 화면을 다루는 Tool은 조작할 때마다 지금 화면 전체를 결과에 붙여 돌려줍니다. 지난 화면은 다시 볼 일이 거의 없는데도
 * 대화에 쌓여 뒤의 LLM 호출마다 다시 보내집니다. 그래서 최근 keep개만 원문으로 두고 앞의 것은 구획만 뺍니다.
 *
 * - 대상: 이름이 toolNames(*를 쓸 수 있음)에 맞는 Tool의 결과 가운데, sectionStart로 시작하는 줄이 있는 것.
 * - 구획: 그 줄부터 다음에 sectionEnd로 시작하는 줄 앞까지(없으면 끝까지). 시작 줄은 남기고 안쪽만 표시로 바꿉니다.
 * - 구획이 minChars보다 작으면(요소 하나만 본 것 등) 새 스냅샷으로 치지 않고, 빼지도 않습니다.
 * - 결과가 [{"text": ...}] 모양의 JSON이면 text 안에서 찾고, 아니면 글 전체에서 찾습니다.
 *
 * 바꾸는 것은 이번에 LLM에게 보내는 사본뿐입니다(ToolResultCompactionAdvisor와 같음). 한 번 낡은 결과는 계속 낡은 것이라,
 * 라운드마다 달라지는 곳은 직전 스냅샷 하나뿐입니다. 결과 압축보다 먼저 돕니다(ORDER).
 * Spring 빈으로 만들지 않고 AgentExecutor가 Tool을 붙일 때 함께 붙입니다.
 * </pre>
 */
public class SnapshotTrimAdvisor implements CallAdvisor, StreamAdvisor {

	/** 결과 압축(ToolResultCompactionAdvisor, -100)보다 앞에서 돕니다. 낡은 스냅샷을 먼저 빼야 압축 기준에 덜 닿습니다. */
	public static final int ORDER = -101;

	/** 뺀 자리에 남기는 표시입니다. */
	static final String OMITTED = "[앞 스냅샷 생략: 새 스냅샷이 아래에 있음]";

	private static final ObjectMapper MAPPER = new ObjectMapper();

	private final List<Pattern> toolNames = new ArrayList<Pattern>();
	private final String sectionStart;
	private final String sectionEnd;
	private final int keep;
	private final int minChars;

	/**
	 * @param toolNames    대상 Tool 이름(쉼표로 여러 개, *는 아무 글자)
	 * @param sectionStart 스냅샷 구획이 시작하는 줄의 앞 글자
	 * @param sectionEnd   다음 구획이 시작하는 줄의 앞 글자
	 * @param keep         원문으로 둘 최근 스냅샷 수(1 이상)
	 * @param minChars     이 글자 수보다 작은 구획은 스냅샷으로 치지 않음
	 */
	public SnapshotTrimAdvisor(String toolNames, String sectionStart, String sectionEnd, int keep, int minChars) {
		for (String name : toolNames.split(",")) {
			if (!name.isBlank()) {
				String[] parts = name.strip().split("\\*", -1);
				StringBuilder regex = new StringBuilder();
				for (int i = 0; i < parts.length; i++) {
					if (i > 0) {
						regex.append(".*");
					}
					regex.append(Pattern.quote(parts[i]));
				}
				this.toolNames.add(Pattern.compile(regex.toString()));
			}
		}
		this.sectionStart = sectionStart;
		this.sectionEnd = sectionEnd;
		this.keep = Math.max(1, keep);
		this.minChars = minChars;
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
		return callAdvisorChain.nextCall(this.trimmed(chatClientRequest));
	}

	@Override
	public Flux<ChatClientResponse> adviseStream(ChatClientRequest chatClientRequest, StreamAdvisorChain streamAdvisorChain) {
		return streamAdvisorChain.nextStream(this.trimmed(chatClientRequest));
	}

	private ChatClientRequest trimmed(ChatClientRequest chatClientRequest) {
		Prompt prompt = chatClientRequest.prompt();
		List<Message> messages = prompt.getInstructions();
		List<Message> trimmed = this.trim(messages);
		if (trimmed == messages) {
			return chatClientRequest;
		}
		return chatClientRequest.mutate().prompt(new Prompt(trimmed, prompt.getOptions())).build();
	}

	/**
	 * <pre>
	 * 낡은 스냅샷을 뺀 새 목록을 돌려줍니다. 뺄 것이 없으면 받은 목록 그대로입니다. 받은 목록은 바꾸지 않습니다.
	 * 이번 질문(마지막 사용자 메시지) 뒤의 결과만 봅니다. 뒤에서부터 세어 최근 keep개는 그대로 둡니다.
	 * </pre>
	 */
	List<Message> trim(List<Message> messages) {
		int turnStart = 0;
		for (int i = messages.size() - 1; i >= 0; i--) {
			if (messages.get(i) instanceof UserMessage) {
				turnStart = i;
				break;
			}
		}
		List<Message> result = new ArrayList<Message>(messages);
		boolean changed = false;
		int seen = 0;
		for (int i = messages.size() - 1; i >= turnStart; i--) {
			if (!(messages.get(i) instanceof ToolResponseMessage)) {
				continue;
			}
			ToolResponseMessage message = (ToolResponseMessage) messages.get(i);
			List<ToolResponseMessage.ToolResponse> responses = new ArrayList<ToolResponseMessage.ToolResponse>(message.getResponses());
			boolean messageChanged = false;
			for (int j = responses.size() - 1; j >= 0; j--) {
				ToolResponseMessage.ToolResponse response = responses.get(j);
				if (!this.isTarget(response.name()) || response.responseData() == null) {
					continue;
				}
				String without = this.withoutSnapshot(response.responseData());
				if (without == null) {
					continue;
				}
				seen++;
				if (seen > this.keep) {
					responses.set(j, new ToolResponseMessage.ToolResponse(response.id(), response.name(), without));
					messageChanged = true;
				}
			}
			if (messageChanged) {
				result.set(i, ToolResponseMessage.builder().responses(responses).metadata(message.getMetadata()).build());
				changed = true;
			}
		}
		return changed ? result : messages;
	}

	private boolean isTarget(String name) {
		for (Pattern pattern : this.toolNames) {
			if (name != null && pattern.matcher(name).matches()) {
				return true;
			}
		}
		return false;
	}

	/** 스냅샷 구획을 뺀 결과를 돌려줍니다. 뺄 만한 크기의 구획이 없으면 null입니다. */
	private String withoutSnapshot(String data) {
		if (data.length() < this.minChars) {
			return null;
		}
		try {
			Object parsed = MAPPER.readValue(data, Object.class);
			if (parsed instanceof List) {
				boolean changed = false;
				for (Object content : (List<?>) parsed) {
					if (content instanceof Map && ((Map<?, ?>) content).get("text") instanceof String) {
						@SuppressWarnings("unchecked")
						Map<String, Object> map = (Map<String, Object>) content;
						String text = this.cut((String) map.get("text"));
						if (text != null) {
							map.put("text", text);
							changed = true;
						}
					}
				}
				return changed ? MAPPER.writeValueAsString(parsed) : null;
			}
		} catch (Exception e) {
			// JSON이 아니면 글 전체에서 찾습니다.
		}
		return this.cut(data);
	}

	private String cut(String text) {
		int start = text.startsWith(this.sectionStart) ? 0 : text.indexOf("\n" + this.sectionStart);
		if (start < 0) {
			return null;
		}
		if (start > 0) {
			start++;
		}
		int bodyStart = text.indexOf('\n', start);
		if (bodyStart < 0) {
			return null;
		}
		int end = this.sectionEnd.isEmpty() ? -1 : text.indexOf("\n" + this.sectionEnd, bodyStart);
		if (end < 0) {
			end = text.length();
		}
		if (end - bodyStart < this.minChars) {
			return null;
		}
		return text.substring(0, bodyStart + 1) + OMITTED + text.substring(end);
	}

}
