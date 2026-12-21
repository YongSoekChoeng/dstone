package net.dstone.ai.tools.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * addMissing: 기대 목록에만 있는 key마다 기본 항목을 더하고, 대상 항목은 건드리지 않는지 확인합니다.
 * </pre>
 */
class DataLogicAddMissingTest {

	@Test
	void 빠진_key마다_기본_항목을_뒤에_더한다() {
		List<Object> list = List.of(map("id", "A-1", "result", "PASS"));
		List<Object> expected = List.of(map("id", "A-1", "text", "첫째"), map("id", "A-2", "text", "둘째"), map("id", "A-3", "text", "셋째"));

		List<Object> result = DataLogic.addMissing(list, expected, "id", null, Map.of("result", "BLOCKED"), Map.of("task", "text"));

		assertThat(result).hasSize(3);
		assertThat(result.get(0)).isEqualTo(map("id", "A-1", "result", "PASS"));
		assertThat(result.get(1)).isEqualTo(map("id", "A-2", "result", "BLOCKED", "task", "둘째"));
		assertThat(DataLogic.get(result.get(2), "task")).isEqualTo("셋째");
	}

	@Test
	void 기대_key_필드_이름이_달라도_된다() {
		List<Object> expected = List.of(map("no", "B-1", "text", "글"));

		List<Object> result = DataLogic.addMissing(List.of(), expected, "id", "no", null, Map.of("task", "text"));

		assertThat(result).containsExactly(map("id", "B-1", "task", "글"));
	}

	@Test
	void 빈칸_차이는_같은_key로_보고_빈_key와_겹치는_key는_더하지_않는다() {
		List<Object> list = List.of(map("id", "B 1"));
		List<Object> expected = List.of(map("id", "B1"), map("id", ""), map("id", "C-1"), map("id", "C-1"));

		List<Object> result = DataLogic.addMissing(list, expected, "id", null, null, null);

		assertThat(result).hasSize(2);
		assertThat(DataLogic.get(result.get(1), "id")).isEqualTo("C-1");
	}

	@Test
	void 기대_항목에_없는_복사_필드는_적지_않고_목록이_비어도_된다() {
		List<Object> result = DataLogic.addMissing("", List.of(map("id", "D-1")), "id", null, null, Map.of("task", "text"));

		assertThat(result).containsExactly(map("id", "D-1"));
		assertThat(DataLogic.addMissing(null, "", "id", null, null, null)).isEmpty();
	}

	@Test
	void key를_안_적으면_틀린_호출이다() {
		assertThatThrownBy(new org.assertj.core.api.ThrowableAssert.ThrowingCallable() {
			@Override
			public void call() {
				DataLogic.addMissing(List.of(), List.of(), " ", null, null, null);
			}
		}).isInstanceOf(IllegalArgumentException.class);
	}

	private static Map<String, Object> map(Object... pairs) {
		Map<String, Object> map = new LinkedHashMap<>();
		for (int i = 0; i < pairs.length; i += 2) {
			map.put((String) pairs[i], pairs[i + 1]);
		}
		return map;
	}

}
