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

	@Test
	void 같은_키에서_순서가_앞선_값_하나만_남긴다() {
		List<Object> votes = List.of(
			Map.of("item", Map.of("id", "C-01"), "error", "실패"),
			Map.of("item", Map.of("id", "C-02"), "result", Map.of("verdict", "낮음", "no", 1)),
			Map.of("item", Map.of("id", "C-01"), "result", Map.of("verdict", "낮음")),
			Map.of("item", Map.of("id", "C-02"), "result", Map.of("verdict", "높음", "no", 2)),
			Map.of("item", Map.of("id", "C-02"), "result", Map.of("verdict", "높음", "no", 3)),
			Map.of("item", Map.of("id", "C-03"), "error", "실패"));

		List<Object> picked = DataLogic.pickByKey(votes, "item.id", "result.verdict", List.of("높음", "낮음"));

		assertThat(picked).containsExactly(votes.get(2), votes.get(3), votes.get(5));
		assertThat(DataLogic.pickByKey(null, "id", "v", List.of())).isEmpty();
	}

	@Test
	void 항목을_필요한_필드만_가진_새_맵으로_바꾸고_앞붙이기와_값을_붙인다() {
		List<Object> records = List.of(
			Map.of("item", Map.of("id", "C-01", "title", "가"), "result", Map.of("verdict", "회귀만", "reason", "그대로다")),
			Map.of("item", Map.of("id", "C-02", "title", "나"), "result", Map.of("verdict", "무관", "reason", "상관없다")),
			Map.of("item", Map.of("id", "C-03", "title", "다"), "result", Map.of("verdict", "회귀만")));
		Map<String, Object> fields = new LinkedHashMap<>();
		fields.put("id", "item.id");
		fields.put("check", "result.reason");
		fields.put("candidate", "item.id");
		List<Map<String, Object>> parts = List.of(part("list", records, "where", Map.of("result.verdict", "회귀만"), "fields", fields,
			"prefix", Map.of("id", "회귀-"), "add", Map.of("kind", "회귀")));

		List<Object> joined = DataLogic.joinLists(parts);

		assertThat(joined).hasSize(2);
		assertThat(joined.get(0)).isEqualTo(Map.of("id", "회귀-C-01", "check", "그대로다", "candidate", "C-01", "kind", "회귀"));
		// 값이 없는 필드는 적지 않고, 앞붙이기는 값이 있을 때만 한다
		assertThat(joined.get(1)).isEqualTo(Map.of("id", "회귀-C-03", "candidate", "C-03", "kind", "회귀"));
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
