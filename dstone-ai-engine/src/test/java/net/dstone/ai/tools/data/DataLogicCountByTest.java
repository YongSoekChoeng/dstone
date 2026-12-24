package net.dstone.ai.tools.data;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class DataLogicCountByTest {

	@Test
	void 값별로_세고_없는_값은_0이다() {
		List<Object> list = List.of(Map.of("r", "a"), Map.of("r", "b"), Map.of("r", "a"), Map.of("other", "x"));

		Map<String, Object> result = DataLogic.countBy(list, "r", List.of("a", "c"));

		assertThat(result).containsEntry("total", 4).containsEntry("by", Map.of("a", 2, "b", 1, "c", 0));
	}

	@Test
	void 목록이_없으면_0이다() {
		assertThat(DataLogic.countBy(null, "r", null)).containsEntry("total", 0).containsEntry("by", Map.of());
	}

}
