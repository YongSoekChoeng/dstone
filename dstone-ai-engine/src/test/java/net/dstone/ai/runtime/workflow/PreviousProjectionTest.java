package net.dstone.ai.runtime.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * previousFields: 앞 반복의 결과에서 적어 준 칸만 남기는지 확인합니다.
 * </pre>
 */
class PreviousProjectionTest {

	@Test
	void 적은_칸만_남기고_목록은_항목마다_적용한다() {
		List<Object> outputs = new ArrayList<Object>();
		outputs.add(Map.of("rows", List.of(Map.of("id", "1", "note", "긴 글")), "problem", "p", "other", "o"));
		outputs.add(null);

		List<Object> kept = PreviousProjection.keep(outputs, List.of("rows.id", "problem"));

		assertThat(kept).containsExactly(Map.of("rows", List.of(Map.of("id", "1")), "problem", "p"), null);
	}

	@Test
	void 칸을_적지_않으면_그대로다() {
		List<Object> outputs = new ArrayList<Object>();
		outputs.add(Map.of("a", "b"));

		assertThat(PreviousProjection.keep(outputs, null)).isEqualTo(outputs).isNotSameAs(outputs);
	}

}
