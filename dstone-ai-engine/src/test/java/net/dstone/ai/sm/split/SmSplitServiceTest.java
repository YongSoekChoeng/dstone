package net.dstone.ai.sm.split;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * [작업 나누기] 초안의 기계 검사를 확인합니다(Spring 컨텍스트 없음).
 * </pre>
 */
class SmSplitServiceTest {

	private static Map<String, Object> feature(String id) {
		return Map.of("id", id, "name", "기능 " + id);
	}

	@Test
	void 빠짐없이_한_번씩_배정되면_문제가_없다() {
		Map<String, Object> draft = Map.of(
			"features", List.of(feature("F-01"), feature("F-02")),
			"stages", List.of(Map.of("step", 1, "featureIds", List.of("F-02"), "after", List.of())),
			"excluded", List.of(Map.of("featureId", "F-01", "reason", "이미 있음")));

		assertThat(SmSplitService.problems(draft)).isEmpty();
	}

	@Test
	void 배정과_크기와_순서와_제외를_짚는다() {
		Map<String, Object> draft = Map.of(
			"features", List.of(feature("F-01"), feature("F-02"), feature("F-03")),
			"stages", List.of(Map.of("step", 1, "featureIds", List.of("F-01", "F-01", "F-09", "F-01", "F-01", "F-01", "F-01", "F-01", "F-01"), "after", List.of(2))),
			"excluded", List.of(Map.of("featureId", "F-02", "reason", "필요 없어 보임")));

		assertThat(SmSplitService.problems(draft)).containsExactly(
			"1단계의 기능이 9개입니다(상한 8개). 나누는 것이 좋습니다.",
			"1단계가 뒤나 자기 자신인 2단계를 먼저 끝나야 한다고 적었습니다.",
			"현업 확인이 필요한 제외: 기능 F-02 — 필요 없어 보임",
			"어느 단계에도 없는 기능: 기능 F-03",
			"두 곳에 들어간 기능: 기능 F-01",
			"기능 목록에 없는 id가 단계에 있습니다: F-09");
	}

}
