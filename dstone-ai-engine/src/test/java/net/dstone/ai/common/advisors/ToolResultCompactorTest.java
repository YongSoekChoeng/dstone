package net.dstone.ai.common.advisors;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;

/**
 * <pre>
 * 쌓인 Tool 결과 줄이기(ToolResultCompactionAdvisor.ToolResultCompactor)의 규칙을 확인합니다.
 * 라운드마다 대화 앞부분이 바뀌지 않는지가 핵심입니다. 바뀌면 LLM 서버가 앞에서 읽어 둔 부분을 다시 쓰지 못합니다.
 * </pre>
 */
class ToolResultCompactorTest {

	private static final int KEEP = 10000;

	@Test
	void 한도_안이면_그대로_돌려준다() {
		List<Message> messages = conversation(3, 2000);
		Set<String> shortened = new HashSet<String>();

		assertThat(ToolResultCompactionAdvisor.ToolResultCompactor.compact(messages, KEEP, shortened)).isSameAs(messages);
		assertThat(shortened).isEmpty();
	}

	@Test
	void 한도를_넘으면_한도보다_넉넉히_아래까지_줄인다() {
		List<Message> messages = conversation(6, 2000);
		Set<String> shortened = new HashSet<String>();

		List<Message> result = ToolResultCompactionAdvisor.ToolResultCompactor.compact(messages, KEEP, shortened);

		assertThat(ToolResultCompactionAdvisor.ToolResultCompactor.toolResultChars(result))
			.isLessThanOrEqualTo((long) (KEEP * ToolResultCompactionAdvisor.ToolResultCompactor.TARGET_RATIO));
		assertThat(shortened).isNotEmpty();
	}

	@Test
	void 다음_라운드에도_줄인_것은_그대로_줄이고_더_줄이지_않는다() {
		List<Message> messages = conversation(6, 2000);
		Set<String> shortened = new HashSet<String>();
		List<Message> first = ToolResultCompactionAdvisor.ToolResultCompactor.compact(messages, KEEP, shortened);
		Set<String> afterFirst = new HashSet<String>(shortened);

		// 다음 라운드: 결과가 하나 더 쌓였다
		List<Message> next = new ArrayList<Message>(messages);
		next.add(AssistantMessage.builder().content("다음").build());
		next.add(toolResult("t-new", 2000));
		List<Message> second = ToolResultCompactionAdvisor.ToolResultCompactor.compact(next, KEEP, shortened);

		// 새로 줄인 것이 없고, 앞 라운드에 보낸 메시지들이 글자 하나 다르지 않다
		assertThat(shortened).isEqualTo(afterFirst);
		for (int i = 0; i < first.size(); i++) {
			assertThat(textOf(second.get(i))).isEqualTo(textOf(first.get(i)));
		}
	}

	@Test
	void 다시_한도를_넘으면_그때_더_줄인다() {
		List<Message> messages = conversation(6, 2000);
		Set<String> shortened = new HashSet<String>();
		ToolResultCompactionAdvisor.ToolResultCompactor.compact(messages, KEEP, shortened);
		int firstCount = shortened.size();

		List<Message> next = new ArrayList<Message>(messages);
		for (int k = 0; k < 4; k++) {
			next.add(AssistantMessage.builder().content("다음 " + k).build());
			next.add(toolResult("t-more-" + k, 2000));
		}
		List<Message> result = ToolResultCompactionAdvisor.ToolResultCompactor.compact(next, KEEP, shortened);

		assertThat(shortened.size()).isGreaterThan(firstCount);
		assertThat(ToolResultCompactionAdvisor.ToolResultCompactor.toolResultChars(result)).isLessThanOrEqualTo(KEEP);
	}

	@Test
	void 방금_받은_결과는_줄이지_않는다() {
		List<Message> messages = conversation(6, 2000);
		List<Message> result = ToolResultCompactionAdvisor.ToolResultCompactor.compact(messages, KEEP, new HashSet<String>());

		assertThat(textOf(result.get(result.size() - 1))).isEqualTo(textOf(messages.get(messages.size() - 1)));
	}

	/** 사용자 질문 하나 뒤에 (답, Tool 결과)가 count번 이어진 대화입니다. */
	private static List<Message> conversation(int count, int chars) {
		List<Message> messages = new ArrayList<Message>();
		messages.add(new UserMessage("확인해 주세요"));
		for (int k = 0; k < count; k++) {
			messages.add(AssistantMessage.builder().content("조회 " + k).build());
			messages.add(toolResult("t-" + k, chars));
		}
		return messages;
	}

	private static ToolResponseMessage toolResult(String id, int chars) {
		StringBuilder data = new StringBuilder();
		while (data.length() < chars) {
			data.append(id).append(" 결과 줄 ");
		}
		List<ToolResponseMessage.ToolResponse> responses = new ArrayList<ToolResponseMessage.ToolResponse>();
		responses.add(new ToolResponseMessage.ToolResponse(id, "dbQuery", data.substring(0, chars)));
		return ToolResponseMessage.builder().responses(responses).build();
	}

	private static String textOf(Message message) {
		if (message instanceof ToolResponseMessage toolResponseMessage) {
			StringBuilder text = new StringBuilder();
			for (ToolResponseMessage.ToolResponse response : toolResponseMessage.getResponses()) {
				text.append(response.responseData()).append('|');
			}
			return text.toString();
		}
		return message.getText();
	}

}
