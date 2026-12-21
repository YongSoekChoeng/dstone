package net.dstone.ai.common.advisors;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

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

import net.dstone.ai.runtime.agent.ReadHistory;
import net.dstone.common.utils.LogUtil;
import reactor.core.publisher.Flux;


/**
 * <pre>
 * LLM을 부르기 직전에, 대화에 쌓인 오래된 Tool 결과를 줄여 주는 Advisor입니다. 줄이는 규칙은 ToolResultCompactor에 있습니다.
 *
 * 어디서 도는가:
 * Spring AI(2.0.1)는 Tool 호출을 Advisor(ToolCallingAdvisor)가 되풀이합니다. "LLM 호출 → Tool 실행 → 결과를 붙여 다시 LLM 호출"을
 * Tool 요청이 없어질 때까지 돕니다. 이 Advisor는 그보다 안쪽(순서 값이 더 큼)에 있어서, 되풀이할 때마다 LLM에게 가기 직전에 한 번씩 돕니다.
 *
 * 줄이는 것은 "이번에 LLM에게 보내는 사본"뿐입니다. ToolCallingAdvisor가 들고 있는 원래 대화와 대화 기억(Redis)에는
 * 원래 결과가 그대로 남습니다. 그래서 Tool 호출 횟수를 세는 일이나 대화 저장에는 영향을 주지 않습니다.
 *
 * 한 번 줄인 결과는 그 호출이 끝날 때까지 줄인 채로 둡니다(shortened). 그리고 한도를 넘으면 한도보다 넉넉히 아래(TARGET_RATIO)까지
 * 한 번에 줄입니다. 대화 앞부분이 라운드마다 달라지면 LLM 서버가 앞 라운드에서 읽어 둔 부분을 다시 쓰지 못하고 처음부터 다시 읽기 때문입니다.
 * 예전에는 한도를 넘은 뒤로 라운드마다 하나씩 더 줄여, 출력이 몇백 토큰인 라운드 하나가 2초에서 12~15초가 됐습니다(2026-12-21 실측).
 *
 * 이 클래스는 Spring 빈으로 만들지 않습니다. Advisor 빈이 하나라도 생기면 ConfigChatClient의 defaultAdvisors 목록 대신
 * 그 빈들만 주입되어, 거기서 넣은 LLM 로그 Advisor가 빠지기 때문입니다. AgentExecutor가 Tool을 붙일 때 함께 붙입니다.
 * </pre>
 */
public class ToolResultCompactionAdvisor  implements CallAdvisor, StreamAdvisor {

	/**
	 * Advisor 순서입니다. ToolCallingAdvisor(가장 앞 + 300)보다 뒤여야 되풀이 안쪽에서 돌고,
	 * LLM 로그 Advisor(0)보다 앞이어야 로그에 "실제로 보낸 내용"이 남습니다.
	 */
	public static final int ORDER = -100;

	private final String agentId;
	private final int keepChars;
	private final ReadHistory readHistory;

	/** 이 호출에서 이미 줄인 Tool 결과의 자리입니다. 다음 라운드에도 똑같이 줄여 대화 앞부분이 바뀌지 않게 합니다. */
	private final Set<String> shortened = new HashSet<String>();

	/**
	 * @param agentId   이 호출의 Agent id입니다(로그용).
	 * @param keepChars 온전히 남겨 둘 Tool 결과의 글자 수 합입니다(dstone.ai.agent.tool.keep-result-chars).
	 */
	public ToolResultCompactionAdvisor(String agentId, int keepChars) {
		this(agentId, keepChars, null);
	}

	/**
	 * @param agentId     이 호출의 Agent id입니다(로그용).
	 * @param keepChars   온전히 남겨 둘 Tool 결과의 글자 수 합입니다(dstone.ai.agent.tool.keep-result-chars).
	 * @param readHistory 이 호출에서 읽은 파일 범위 장부입니다. 결과를 줄이면 비웁니다(줄인 내용은 다시 읽게 해야 하므로). 없으면 null
	 */
	public ToolResultCompactionAdvisor(String agentId, int keepChars, ReadHistory readHistory) {
		this.agentId = agentId;
		this.keepChars = keepChars;
		this.readHistory = readHistory;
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
		return callAdvisorChain.nextCall(this.compacted(chatClientRequest));
	}

	@Override
	public Flux<ChatClientResponse> adviseStream(ChatClientRequest chatClientRequest, StreamAdvisorChain streamAdvisorChain) {
		return streamAdvisorChain.nextStream(this.compacted(chatClientRequest));
	}

	/** 오래된 Tool 결과를 줄인 요청을 돌려줍니다. 줄일 것이 없으면 받은 요청 그대로입니다. */
	private synchronized ChatClientRequest compacted(ChatClientRequest chatClientRequest) {
		Prompt prompt = chatClientRequest.prompt();
		List<Message> messages = prompt.getInstructions();
		int before = this.shortened.size();
		List<Message> compacted = ToolResultCompactor.compact(messages, this.keepChars, this.shortened);
		if (compacted == messages) {
			return chatClientRequest;
		}
		// 이번에 새로 줄였을 때만 알립니다. 앞에서 줄인 것을 똑같이 다시 줄인 것은 새 일이 아닙니다.
		if (this.shortened.size() > before) {
			// 앞에서 읽은 파일 내용이 잘려 나갔을 수 있으니, 이제부터는 같은 범위도 다시 읽게 합니다.
			if (this.readHistory != null) {
				this.readHistory.clear();
			}
			LogUtil.sysout("dstone-ai-engine tool: agent[" + this.agentId + "]의 대화에 쌓인 Tool 결과가 " + ToolResultCompactor.toolResultChars(messages)
				+ "자라서 오래된 것부터 줄였습니다 - 줄인 뒤 " + ToolResultCompactor.toolResultChars(compacted) + "자(기준 " + this.keepChars + "자)");
		}
		return chatClientRequest.mutate().prompt(new Prompt(compacted, prompt.getOptions())).build();
	}
	
	class ToolResultCompactor {
	
		/** 줄인 결과에 남기는 앞부분 글자 수입니다. */
		static final int HEAD_CHARS = 300;
	
		/** 이 글자 수 이하인 결과는 줄이지 않습니다. */
		static final int MIN_CHARS_TO_COMPACT = 600;
	
		/**
		 * <pre>
		 * 한도를 넘었을 때 한 번에 줄여 내려가는 높이입니다(한도에 곱하는 비율).
		 * 한도 바로 아래까지만 줄이면 다음 라운드에 또 넘어서 또 줄이게 되고, 그때마다 대화 앞부분이 바뀝니다.
		 * 0.6이면 한도가 20만 자일 때 12만 자까지 줄이고, 한 번에 6천 자쯤 쌓이는 Tool이면 열 번 넘게 더 불러야 다시 줄입니다.
		 * </pre>
		 */
		static final double TARGET_RATIO = 0.6;

		private ToolResultCompactor() {
		}
	
		/**
		 * <pre>
		 * 대화에서 오래된 Tool 결과를 줄인 새 목록을 돌려줍니다. 줄일 것이 없으면 받은 목록을 그대로 돌려줍니다.
		 * 한 번 부르고 끝나는 경우용입니다. 라운드마다 부를 때는 shortened를 넘기는 쪽을 씁니다.
		 * </pre>
		 *
		 * @param messages  LLM에게 보낼 대화입니다. 이 목록은 바꾸지 않습니다.
		 * @param keepChars 온전히 남겨 둘 Tool 결과의 글자 수 합입니다. 0 이하면 줄이지 않습니다.
		 */
		public static List<Message> compact(List<Message> messages, int keepChars) {
			return compact(messages, keepChars, new HashSet<String>());
		}

		/**
		 * <pre>
		 * 대화에서 오래된 Tool 결과를 줄인 새 목록을 돌려줍니다. 줄일 것이 없으면 받은 목록을 그대로 돌려줍니다.
		 *
		 * 1. shortened에 적힌 결과는 늘 줄입니다(앞 라운드와 같은 모양을 유지).
		 * 2. 그러고도 합이 keepChars를 넘으면, 오래된 것부터 keepChars × TARGET_RATIO 아래가 될 때까지 더 줄이고 shortened에 적습니다.
		 * 마지막 Tool 결과(방금 받은 것)는 줄이지 않습니다.
		 * </pre>
		 *
		 * @param messages  LLM에게 보낼 대화입니다. 이 목록은 바꾸지 않습니다.
		 * @param keepChars 온전히 남겨 둘 Tool 결과의 글자 수 합입니다. 0 이하면 줄이지 않습니다.
		 * @param shortened 이미 줄인 결과의 자리입니다. 새로 줄인 자리가 여기에 더해집니다.
		 */
		public static List<Message> compact(List<Message> messages, int keepChars, Set<String> shortened) {
			if (messages == null || keepChars <= 0) {
				return messages;
			}
			int turnStart = turnStart(messages);
			int lastToolResponse = -1;
			long total = 0;
			for (int i = turnStart; i < messages.size(); i++) {
				if (messages.get(i) instanceof ToolResponseMessage toolResponseMessage) {
					lastToolResponse = i;
					total += charsOf(toolResponseMessage);
				}
			}
			// 앞에서 줄인 것을 다시 줄였을 때의 합을 먼저 셉니다. 그래도 넘을 때만 더 줄입니다.
			for (int i = turnStart; i < lastToolResponse; i++) {
				if (!(messages.get(i) instanceof ToolResponseMessage toolResponseMessage)) {
					continue;
				}
				List<ToolResponseMessage.ToolResponse> responses = toolResponseMessage.getResponses();
				for (int j = 0; j < responses.size(); j++) {
					String data = responses.get(j).responseData();
					if (data != null && shortened.contains(key(i, j, data))) {
						total -= data.length() - shorten(data).length();
					}
				}
			}
			boolean needMore = total > keepChars;
			if (shortened.isEmpty() && !needMore) {
				return messages;
			}
			long target = (long) (keepChars * TARGET_RATIO);

			List<Message> result = new ArrayList<>(messages);
			boolean changed = false;
			for (int i = turnStart; i < lastToolResponse; i++) {
				if (!(messages.get(i) instanceof ToolResponseMessage toolResponseMessage)) {
					continue;
				}
				List<ToolResponseMessage.ToolResponse> responses = new ArrayList<>();
				boolean messageChanged = false;
				List<ToolResponseMessage.ToolResponse> originals = toolResponseMessage.getResponses();
				for (int j = 0; j < originals.size(); j++) {
					ToolResponseMessage.ToolResponse response = originals.get(j);
					String data = response.responseData();
					String key = data == null ? null : key(i, j, data);
					if (key != null && shortened.contains(key)) {
						responses.add(new ToolResponseMessage.ToolResponse(response.id(), response.name(), shorten(data)));
						messageChanged = true;
					} else if (needMore && total > target && data != null && data.length() > MIN_CHARS_TO_COMPACT) {
						String shortText = shorten(data);
						total -= data.length() - shortText.length();
						shortened.add(key);
						responses.add(new ToolResponseMessage.ToolResponse(response.id(), response.name(), shortText));
						messageChanged = true;
					} else {
						responses.add(response);
					}
				}
				if (messageChanged) {
					result.set(i, ToolResponseMessage.builder().responses(responses).metadata(toolResponseMessage.getMetadata()).build());
					changed = true;
				}
			}
			return changed ? result : messages;
		}

		/**
		 * <pre>
		 * 줄인 결과의 자리 이름입니다. 한 호출 안에서 대화는 뒤로만 늘어나므로 몇 번째 메시지의 몇 번째 결과인지로 가릅니다.
		 * 같은 자리에 다른 결과가 오는 일을 막으려고 글자 수도 붙입니다.
		 * </pre>
		 */
		private static String key(int messageIndex, int responseIndex, String data) {
			return messageIndex + ":" + responseIndex + ":" + data.length();
		}
	
		/** 대화에 들어 있는 Tool 결과의 글자 수 합입니다(이번 질문 뒤의 것만). 로그에 남길 때 씁니다. */
		public static long toolResultChars(List<Message> messages) {
			if (messages == null) {
				return 0;
			}
			long total = 0;
			for (int i = turnStart(messages); i < messages.size(); i++) {
				if (messages.get(i) instanceof ToolResponseMessage toolResponseMessage) {
					total += charsOf(toolResponseMessage);
				}
			}
			return total;
		}
	
		/** 이번 질문이 시작되는 자리(마지막 사용자 메시지)입니다. 사용자 메시지가 없으면 맨 앞입니다. */
		private static int turnStart(List<Message> messages) {
			for (int i = messages.size() - 1; i >= 0; i--) {
				if (messages.get(i) instanceof UserMessage) {
					return i;
				}
			}
			return 0;
		}
	
		private static long charsOf(ToolResponseMessage toolResponseMessage) {
			long chars = 0;
			for (ToolResponseMessage.ToolResponse response : toolResponseMessage.getResponses()) {
				chars += response.responseData() == null ? 0 : response.responseData().length();
			}
			return chars;
		}
	
		/** 결과의 앞부분만 남기고, 줄였다는 안내를 붙입니다. */
		private static String shorten(String data) {
			return data.substring(0, HEAD_CHARS)
				+ "\n\n...(대화가 길어져서 오래된 Tool 결과를 줄였습니다. 전체 " + data.length() + "자 중 앞 " + HEAD_CHARS
				+ "자만 남겼습니다. 이 내용이 다시 필요하면 같은 Tool을 다시 부르십시오.)";
		}
	
	}

}
