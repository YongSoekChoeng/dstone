package net.dstone.ai.sm.assist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** 요구와 지금 시스템이 부딪칠 때, 요청한 사람이 말하지 않았으면 요구를 고치는 쪽으로만 권하는지 확인합니다. */
class AssistClashesTest {

	private static final String SAID = "- 앞으로는 승인 없이도 저장되게 해 주세요.\n- 목록에 칸을 하나 더 보여 주세요.";

	private static Map<String, Object> clash(String asked) {
		return Map.of("behavior", "B-03(승인 전에도 저장된다)", "system", "승인된 것만 저장한다", "asked", asked, "reading", "승인된 뒤에 저장된다");
	}

	@Test
	void 요청한_사람이_말하지_않았으면_요구를_고치게_한다() {
		AssistClashes clashes = new AssistClashes(List.of(clash("")), SAID);
		assertFalse(clashes.isEmpty());
		assertFalse(clashes.needsChoice());
		Map<String, Object> issue = clashes.issues("요구 고치기").get(0);
		assertEquals("요구 고치기", issue.get("decision"));
		assertTrue(String.valueOf(issue.get("title")).contains("B-03"));
		assertTrue(String.valueOf(issue.get("fix")).contains("승인된 뒤에 저장된다"));
		assertTrue(clashes.opinionText().contains("승인된 뒤에 저장된다"));
	}

	@Test
	void 근거로_볼_글이_있으면_그_글과_두_길을_보이고_권하지_않는다() {
		AssistClashes said = new AssistClashes(List.of(clash("승인없이도 저장되게 해주세요")), SAID);
		assertTrue(said.needsChoice());
		Map<String, Object> issue = said.issues("요구 고치기").get(0);
		assertEquals("", issue.get("decision"));
		String fix = String.valueOf(issue.get("fix"));
		assertTrue(fix.contains("승인없이도 저장되게 해주세요") && fix.contains("[요구 고치기]") && fix.contains("(2) 시스템의 조건을 바꿉니다"));
		// 지어낸 글과, 어디에나 있을 만큼 짧은 글은 근거가 아니다
		assertFalse(new AssistClashes(List.of(clash("승인 절차를 없애 주세요")), SAID).needsChoice());
		assertFalse(new AssistClashes(List.of(clash("저장")), SAID).needsChoice());
	}

	@Test
	void 조건을_푸는_제안과_짝을_이루는_제안도_함께_뺀다() {
		Map<String, Object> loosens = Map.of("loosens", "승인 확인", "document", "a");
		Map<String, Object> pair = Map.of("loosens", "", "document", "b");
		Map<String, Object> other = Map.of("loosens", "", "document", "c");
		List<Object> found = SmAssistService.looseningOf(List.of(loosens, pair, other),
			List.of(Map.of("proposals", List.of(Integer.valueOf(0), Integer.valueOf(1))), Map.of("proposals", List.of(Integer.valueOf(2)))));
		assertTrue(found.contains(loosens) && found.contains(pair) && !found.contains(other));
	}

	@Test
	void 부딪침이_없거나_모양이_틀리면_아무것도_하지_않는다() {
		assertTrue(new AssistClashes(null, SAID).isEmpty());
		assertTrue(new AssistClashes(List.of("글"), null).isEmpty());
		assertFalse(new AssistClashes(List.of(), SAID).needsChoice());
	}
}
