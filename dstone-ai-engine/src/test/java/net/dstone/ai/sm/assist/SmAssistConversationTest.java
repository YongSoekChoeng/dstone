package net.dstone.ai.sm.assist;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * 현업요청 검토 화면과 실행 화면의 도우미가 서로의 대화를 보지 않는지 확인합니다.
 * 섞이면 의견 칸이 없는 화면의 도우미가 앞서 본 말을 따라 [의견에 넣기]를 안내합니다.
 * </pre>
 */
class SmAssistConversationTest {

	private final List<Map<String, Object>> all = List.of(message("request"), message("spec"), message("request"), message("impact"), message("design"));

	@Test
	void requestScreenSeesOnlyRequestMessages() {
		assertEquals(List.of(message("request"), message("request")), SmAssistService.conversationOf(this.all, true));
	}

	@Test
	void runScreensShareOneConversation() {
		assertEquals(List.of(message("spec"), message("impact"), message("design")), SmAssistService.conversationOf(this.all, false));
	}

	private static Map<String, Object> message(String stage) {
		return Map.<String, Object>of("stage", stage);
	}
}
