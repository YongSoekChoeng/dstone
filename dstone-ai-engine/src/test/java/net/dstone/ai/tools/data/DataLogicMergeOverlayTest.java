package net.dstone.ai.tools.data;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * mergeByKey의 overlay: 같은 key의 항목을 통째로 바꾸지 않고 이번 항목에 적힌 필드만 덮어쓰는지 확인합니다.
 * </pre>
 */
class DataLogicMergeOverlayTest {

	@Test
	void overlay면_이번_항목에_적힌_필드만_덮어쓰고_나머지는_남긴다() {
		List<Object> previous = List.of(Map.of("id", "A", "task", "일", "result", "PASS", "evidence", "봄"), Map.of("id", "B", "result", "PASS"));
		List<Object> current = List.of(Map.of("id", "A", "result", "BLOCKED", "blockedReason", "이유"), Map.of("id", "C", "result", "BLOCKED"));

		List<Object> merged = DataLogic.mergeByKey(previous, current, "id", "carried", true);

		assertThat(merged).hasSize(3);
		Map<?, ?> first = (Map<?, ?>) merged.get(0);
		assertThat(first.get("task")).isEqualTo("일");
		assertThat(first.get("evidence")).isEqualTo("봄");
		assertThat(first.get("result")).isEqualTo("BLOCKED");
		assertThat(first.get("blockedReason")).isEqualTo("이유");
		assertThat(first.get("carried")).isEqualTo(false);
		assertThat(((Map<?, ?>) merged.get(1)).get("carried")).isEqualTo(true);
		assertThat(((Map<?, ?>) merged.get(2)).get("id")).isEqualTo("C");
	}

	@Test
	void overlay가_없으면_전처럼_통째로_바꾼다() {
		List<Object> previous = List.of(Map.of("id", "A", "task", "일", "result", "PASS"));
		List<Object> current = List.of(Map.of("id", "A", "result", "BLOCKED"));

		List<Object> merged = DataLogic.mergeByKey(previous, current, "id", null);

		assertThat(merged).hasSize(1);
		assertThat(((Map<?, ?>) merged.get(0)).containsKey("task")).isFalse();
	}

	@Test
	void 지난_회차에서_넘어온_항목만_whereNot으로_뺄_수_있다() {
		List<Object> previous = List.of(Map.of("id", "A", "result", "PASS"), Map.of("id", "B", "result", "PASS"));
		List<Object> current = List.of(Map.of("id", "B", "result", "PASS"));
		List<Object> merged = DataLogic.mergeByKey(previous, current, "id", "carried", false);

		List<Object> picked = new DataTool().filterList(merged, Map.of("result", "PASS"), null, null, null, null, Map.of("carried", true), null, null, null);

		assertThat(picked).hasSize(1);
		assertThat(((Map<?, ?>) picked.get(0)).get("id")).isEqualTo("B");
	}

}
