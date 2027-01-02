package net.dstone.ai.sm.run;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * 이어받을 문서의 기준 사본 폴더 이름을 확인합니다. sm-workflow가 쓰는 폴더 이름(02.impact.basis/)과 같아야 합니다.
 * </pre>
 */
class SmRunServiceBasisTest {

	@Test
	void 확장자를_떼고_basis를_붙인다() {
		assertThat(SmRunService.basisFolderName("02.impact.md")).isEqualTo("02.impact.basis");
		assertThat(SmRunService.basisFolderName("01.customer_requirement.json")).isEqualTo("01.customer_requirement.basis");
		assertThat(SmRunService.basisFolderName("README")).isEqualTo("README.basis");
	}

	@Test
	void 사람이_문서를_고치며_정한_것만_시각과_함께_모은다() {
		String text = SmRunService.decidedText(java.util.List.of(java.util.Map.of("decision", "통과", "comment", "리뷰의 말"),
			java.util.Map.of("at", "2026-12-30T16:00:16.819+09:00", "name", "분석 승인", "step", "step09", "approver", "pm1", "decision", "고치기", "comment", " 이렇게 한다 "),
			java.util.Map.of("decision", "고치기", "comment", "")), java.util.Set.of("고치기"));
		org.junit.jupiter.api.Assertions.assertEquals("\n[2026-12-30 16:00] 분석 승인(step09)의 결정: 고치기 (승인자 pm1)\n의견:\n이렇게 한다\n", text);
		org.junit.jupiter.api.Assertions.assertEquals("", SmRunService.decidedText(null, java.util.Set.of("고치기")));
	}

	@Test
	void 도우미가_마지막으로_설계에_넘긴_것을_고른다() throws java.io.IOException {
		java.util.List<java.util.Map<String, Object>> messages = java.util.List.of(
			java.util.Map.of("detailJson", "{\"forDesign\": [{\"problem\": \"옛것\"}]}"),
			java.util.Map.of("detailJson", "{\"forDesign\": [{\"problem\": \"새것\"}]}"),
			java.util.Map.of("detailJson", "{\"evidence\": []}"), java.util.Map.of("role", "user"));
		assertThat(new SmRunService().checkNotes(messages).toString()).isEqualTo("[{problem=새것}]");
		assertThat(new SmRunService().checkNotes(java.util.List.of())).isEmpty();
	}
}
