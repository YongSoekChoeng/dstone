package net.dstone.ai.tools.data;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * joinLists: 부분마다 거른 뒤 이어 붙이고, 감싸고(wrap), 값을 붙이고(add), 목록 안의 목록을 펼치는지(spread) 확인합니다.
 * </pre>
 */
class DataLogicJoinListsTest {

	@Test
	void 부분마다_거르고_감싸고_값을_붙여_잇는다() {
		List<Object> behaviors = List.of(behavior("B-01", "동작"), behavior("B-02", "규칙"), behavior("B-03", "규칙"));
		List<Object> targets = List.of(Map.of("id", "T-01", "behavior", "B-01, B-02"));
		List<Map<String, Object>> parts = new ArrayList<>();
		parts.add(part("list", behaviors, "notIn", Map.of("id", targets), "notInField", "behavior", "wrap", "behavior", "add", Map.of("lens", "그대로 되나")));
		parts.add(part("list", behaviors, "where", Map.of("kind", "규칙"), "notInText", Map.of("text", "(B-03) 한 건이 막힐 때", "field", "id", "as", "({value}) 한 건이 막힐 때"),
			"wrap", "behavior", "add", Map.of("lens", "옆의 건")));
		parts.add(part("list", List.of(Map.of()), "add", Map.of("lens", "요청한 결과")));
		parts.add(part("list", null));

		List<Object> joined = DataLogic.joinLists(parts);

		assertThat(joined).hasSize(3);
		assertThat(DataLogic.get(joined.get(0), "behavior.id")).isEqualTo("B-03");
		assertThat(DataLogic.get(joined.get(0), "lens")).isEqualTo("그대로 되나");
		assertThat(DataLogic.get(joined.get(1), "behavior.id")).isEqualTo("B-02");
		assertThat(DataLogic.get(joined.get(1), "lens")).isEqualTo("옆의 건");
		assertThat(joined.get(2)).isEqualTo(Map.of("lens", "요청한 결과"));
	}

	@Test
	void 목록_안의_목록을_펼친다() {
		List<Object> checks = List.of(
			Map.of("success", true, "result", Map.of("results", List.of(Map.of("verdict", "안 됨"), Map.of("verdict", "됨")))),
			Map.of("success", false, "error", "실패"),
			Map.of("success", true, "result", Map.of("results", List.of(Map.of("verdict", "됨")))));
		List<Map<String, Object>> parts = List.of(part("list", checks, "where", Map.of("success", true), "pick", "result.results", "spread", true));

		assertThat(DataLogic.joinLists(parts)).hasSize(3);
	}

	private static Map<String, Object> behavior(String id, String kind) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", id);
		map.put("kind", kind);
		return map;
	}

	private static Map<String, Object> part(Object... pairs) {
		Map<String, Object> map = new LinkedHashMap<>();
		for (int i = 0; i < pairs.length; i += 2) {
			map.put((String) pairs[i], pairs[i + 1]);
		}
		return map;
	}

}
