package net.dstone.ai.sm.assist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * 도우미의 답이 누르라고 한 단추에 넣을 내용이 답에 정말 있는지 가리는 것을 확인합니다.
 * 없으면 사람이 화면에 없는 단추를 찾게 되고, 정한 내용도 문서에 남지 않습니다.
 * </pre>
 */
class SmAssistDraftTest {

	@Test
	void applyWithoutProposalIsWrong() {
		assertTrue(SmAssistService.missingDraft(Map.of("reply", "이 방향으로 [반영]을 누르시면 됩니다.", "proposals", List.of()), false).contains("proposals"));
		assertEquals("", SmAssistService.missingDraft(Map.of("reply", "[반영]을 눌러 주세요.", "proposals", List.of(Map.of("document", "a"))), false));
	}

	@Test
	void applyMayMeanAnEarlierProposal() {
		assertEquals("", SmAssistService.missingDraft(Map.of("reply", "앞서 낸 제안의 [반영]을 눌러 주세요."), true));
	}

	@Test
	void opinionButtonNeedsADraft() {
		assertTrue(SmAssistService.missingDraft(Map.of("reply", "[의견에 넣기]로 알려 주세요."), true).contains("opinion"));
		assertTrue(SmAssistService.missingDraft(Map.of("reply", "[의견에 넣기]로 알려 주세요.", "opinion", Map.of("text", " ")), true).contains("opinion"));
		assertEquals("", SmAssistService.missingDraft(Map.of("reply", "[의견에 넣기]를 눌러 주세요.", "opinion", Map.of("text", "고친다")), false));
		assertEquals("", SmAssistService.missingDraft(Map.of("reply", "[의견에 넣기]", "clashes", List.of(Map.of("behavior", "가"))), false));
	}

	@Test
	void plainAnswerIsFine() {
		assertEquals("", SmAssistService.missingDraft(Map.of("reply", "그대로 승인하셔도 됩니다."), false));
	}

	/** 화면이 어떻게 되는지 물은 답은 보이는 모습부터 보인다. 점검처럼 모습이 없는 답은 그대로 둔다 */
	@Test
	void showsWhatTheScreenLooksLikeFirst() {
		org.assertj.core.api.Assertions.assertThat(SmAssistService.replyOf(java.util.Map.of("seen", " 첫 줄 ", "reply", "까닭"))).isEqualTo("**화면에는 이렇게 보입니다**\n\n첫 줄\n\n까닭");
		org.assertj.core.api.Assertions.assertThat(SmAssistService.replyOf(java.util.Map.of("seen", "", "reply", "까닭"))).isEqualTo("까닭");
	}
}
