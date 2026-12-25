package net.dstone.ai.common.advisors;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * <pre>
 * 낡은 스냅샷 줄이기(SnapshotTrimAdvisor): 최근 keep개만 남기고, 구획 밖의 글과 대상이 아닌 Tool은 그대로인지 확인합니다.
 * </pre>
 */
class SnapshotTrimAdvisorTest {

	private final SnapshotTrimAdvisor advisor = new SnapshotTrimAdvisor("browser_*", "### Snapshot", "### ", 1, 100);

	@Test
	void 마지막_스냅샷만_남기고_앞의_것은_구획만_바꾼다() throws Exception {
		List<Message> messages = messages(result("browser_click", page("첫화면", 300)), result("browser_click", page("둘째화면", 300)));

		List<Message> trimmed = this.advisor.trim(messages);

		String first = data(trimmed, 1);
		assertThat(first).contains("- Page URL: 첫화면").contains(SnapshotTrimAdvisor.OMITTED).contains("### Events").doesNotContain("xxxxxxxxxx");
		new ObjectMapper().readTree(first);
		assertThat(data(trimmed, 2)).isEqualTo(data(messages, 2));
		// 받은 목록은 바꾸지 않습니다.
		assertThat(data(messages, 1)).contains("xxxxxxxxxx");
		// 다시 돌려도 같은 모양입니다(앞 라운드에 보낸 것이 그대로여야 합니다).
		assertThat(data(this.advisor.trim(messages), 1)).isEqualTo(first);
	}

	@Test
	void 작은_구획과_스냅샷_없는_결과와_대상이_아닌_Tool은_건드리지_않는다() {
		List<Message> messages = messages(result("browser_click", page("첫화면", 300)), result("browser_snapshot", page("요소하나", 20)),
			result("browser_console_messages", "[{\"text\":\"### Result\\nnone\"}]"), result("dbQuery", page("조회", 300)));

		assertThat(this.advisor.trim(messages)).isSameAs(messages);
	}

	@Test
	void JSON이_아닌_글도_구획을_찾고_keep만큼_남긴다() {
		SnapshotTrimAdvisor two = new SnapshotTrimAdvisor("browser_*", "### Snapshot", "### ", 2, 10);
		String text = "### Snapshot\n" + "y".repeat(50);
		List<Message> messages = messages(result("browser_click", text), result("browser_click", text), result("browser_click", text));

		List<Message> trimmed = two.trim(messages);

		assertThat(data(trimmed, 1)).isEqualTo("### Snapshot\n" + SnapshotTrimAdvisor.OMITTED);
		assertThat(data(trimmed, 2)).isEqualTo(text);
		assertThat(data(trimmed, 3)).isEqualTo(text);
	}

	private static String page(String url, int size) {
		try {
			String text = "### Page\n- Page URL: " + url + "\n### Snapshot\n- \n```\n" + "x".repeat(size) + "\n```\n### Events\n- log";
			return new ObjectMapper().writeValueAsString(List.of(java.util.Map.of("text", text)));
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	private static ToolResponseMessage result(String name, String data) {
		return ToolResponseMessage.builder().responses(List.of(new ToolResponseMessage.ToolResponse("id", name, data))).build();
	}

	private static List<Message> messages(Message... results) {
		List<Message> messages = new ArrayList<Message>();
		messages.add(new UserMessage("질문"));
		for (Message message : results) {
			messages.add(message);
		}
		return messages;
	}

	private static String data(List<Message> messages, int index) {
		return ((ToolResponseMessage) messages.get(index)).getResponses().get(0).responseData();
	}

}
