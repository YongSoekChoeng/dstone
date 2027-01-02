package net.dstone.ai.sm.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** 승인에서 보낸 의견을 한 줄씩 나누는 것을 확인합니다. 글의 모양은 sm-run.js의 composeComment()와 같아야 합니다. */
class DecidedItemsTest {

	@Test
	void 답과_의견을_나누고_확인_표시는_뺀다() {
		List<Map<String, String>> items = DecidedItems.of("[결정 필요 사항에 대한 답 - 01.a.md]\n- Q-01 · 질문: 가? · 기본안: 나\n  ==>> 다로 한다\n\n"
			+ "[규칙마다 무엇을 보고 정하는지 3건을 읽고 확인함]\n\n[의견]\n- [저장] 뒤에 닫는다\n- 둘째 줄\n  이렇게 바꿔 주세요: 셋째");
		assertEquals(3, items.size());
		assertEquals("Q-01 · 질문: 가? · 기본안: 나", items.get(0).get("question"));
		assertEquals("다로 한다", items.get(0).get("text"));
		assertEquals("[저장] 뒤에 닫는다", items.get(1).get("text"));
		assertFalse(items.get(1).containsKey("question"));
		assertEquals("둘째 줄\n이렇게 바꿔 주세요: 셋째", items.get(2).get("text"));
	}

	@Test
	void 머리말_없이_적은_의견도_읽는다() {
		assertEquals(List.of(Map.of("text", "첫 문단\n이어지는 줄"), Map.of("text", "둘째 문단")), DecidedItems.of("첫 문단\n이어지는 줄\n\n둘째 문단"));
		assertEquals(List.of(), DecidedItems.of(null));
	}

	@Test
	void 문서를_고친_결정만_누가_언제_정했는지와_함께_낸다() {
		List<Map<String, Object>> items = SmRunService.decidedItems(List.of(Map.of("decision", "승인", "comment", "좋다"),
			Map.of("decision", "고치기", "comment", "- 이렇게", "approver", "a1", "at", "2027-01-02T10:20:34+09:00")), Set.of("고치기"));
		assertEquals(List.of(Map.of("text", "이렇게", "approver", "a1", "at", "2027-01-02T10:20:34+09:00")), items);
		assertEquals(List.of(), SmRunService.decidedItems(null, Set.of("고치기")));
	}
}
