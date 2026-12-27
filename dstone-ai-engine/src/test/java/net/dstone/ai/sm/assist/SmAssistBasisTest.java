package net.dstone.ai.sm.assist;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * 결정 카드의 [해당 없음]이 바로 뺄 수 있는 항목인지 가리려고, 원본 목록에서 id → 근거를 읽는지 봅니다(SmAssistService.basisOf, 서버 없음).
 * </pre>
 */
class SmAssistBasisTest {

	@Test
	void 항목마다_id와_근거를_읽고_빈_것은_뺀다() {
		Object list = List.of(Map.of("id", "B-01", "basis", "명시"), Map.of("id", "B-08", "basis", "추정"),
			Map.of("id", "", "basis", "추정"), Map.of("id", "B-09"));

		assertThat(SmAssistService.basisOf(list)).containsExactly(Map.entry("B-01", "명시"), Map.entry("B-08", "추정"));
	}

	@Test
	void 목록이_아니면_빈_맵이다() {
		assertThat(SmAssistService.basisOf(null)).isEmpty();
		assertThat(SmAssistService.basisOf("글")).isEmpty();
	}

}
