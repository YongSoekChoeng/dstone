package net.dstone.ai.tools.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * attachByKey: 항목마다 그 항목의 자료만 골라 붙이고, 없으면 빈 목록을 붙이는지 확인합니다.
 * </pre>
 */
class DataLogicAttachByKeyTest {

	@Test
	@SuppressWarnings("unchecked")
	void 항목마다_모양에_맞는_것만_붙이고_없으면_빈_목록이다() {
		List<Object> items = List.of(Map.of("id", "A-1"), Map.of("id", "A-10"));
		List<Object> others = List.of(
			Map.of("id", "A-1"), Map.of("id", "A-1-x"), Map.of("id", "found-A-1-2"), Map.of("id", "A-10-x"), Map.of("id", "A-2"));

		List<Object> result = DataLogic.attachByKey(items, null, "target",
			List.of(Map.of("as", "history", "list", others, "field", "id", "patterns", List.of("{key}", "{key}-*", "found-{key}-*")),
				Map.of("as", "none", "list", "", "field", "id")));

		Map<String, Object> first = (Map<String, Object>) result.get(0);
		assertThat(first.get("id")).isEqualTo("A-1");
		assertThat(first.get("target")).isEqualTo(Map.of("id", "A-1"));
		assertThat((List<Object>) first.get("history")).containsExactly(others.get(0), others.get(1), others.get(2));
		assertThat((List<Object>) first.get("none")).isEmpty();
		assertThat((List<Object>) ((Map<String, Object>) result.get(1)).get("history")).containsExactly(others.get(3));
	}

	@Test
	@SuppressWarnings("unchecked")
	void 모양을_비우면_id가_같은_것만이고_정규식_글자는_그대로_견준다() {
		List<Object> others = List.of(Map.of("owner", "a.b"), Map.of("owner", "aXb"));

		List<Object> result = DataLogic.attachByKey(List.of(Map.of("no", "a.b")), "no", null,
			List.of(Map.of("as", "mine", "list", others, "field", "owner")));

		Map<String, Object> made = (Map<String, Object>) result.get(0);
		assertThat((List<Object>) made.get("mine")).containsExactly(others.get(0));
		assertThat(made.get("item")).isEqualTo(Map.of("no", "a.b"));
	}

	@Test
	void id가_없는_항목에는_아무것도_붙이지_않고_as가_겹치면_실패한다() {
		List<Object> result = DataLogic.attachByKey(List.of(Map.of("name", "x")), null, null,
			List.of(Map.of("as", "mine", "list", List.of(Map.of("id", "")), "field", "id")));

		assertThat(((Map<?, ?>) result.get(0)).get("mine")).isEqualTo(List.of());
		assertThatThrownBy(new org.assertj.core.api.ThrowableAssert.ThrowingCallable() {
			@Override
			public void call() {
				DataLogic.attachByKey(List.of(Map.of("id", "1")), null, null, List.of(Map.of("as", "item", "list", List.of(), "field", "id")));
			}
		}).isInstanceOf(IllegalArgumentException.class);
	}

}
