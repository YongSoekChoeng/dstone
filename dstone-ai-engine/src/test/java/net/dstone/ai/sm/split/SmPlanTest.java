package net.dstone.ai.sm.split;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

/**
 * <pre>
 * 작업 나누기 단계표의 다듬기와 검사를 확인합니다(Spring 컨텍스트 없음).
 * </pre>
 */
class SmPlanTest {

	private static Map<String, Object> feature(String id) {
		return Map.of("id", id, "name", "기능 " + id);
	}

	@Test
	void 빠짐없이_한_번씩_배정되면_문제가_없다() {
		Map<String, Object> draft = Map.of(
			"features", List.of(feature("F-01"), feature("F-02")),
			"stages", List.of(Map.of("step", 1, "featureIds", List.of("F-02"), "after", List.of())),
			"excluded", List.of(Map.of("featureId", "F-01", "reason", "이미 있음")));

		assertThat(SmPlan.problems(draft)).isEmpty();
	}

	@Test
	void 배정과_크기와_순서와_제외를_짚는다() {
		Map<String, Object> draft = Map.of(
			"features", List.of(feature("F-01"), feature("F-02"), feature("F-03")),
			"stages", List.of(Map.of("step", 1, "featureIds", List.of("F-01", "F-01", "F-09", "F-01", "F-01", "F-01", "F-01", "F-01", "F-01"), "after", List.of(2))),
			"excluded", List.of(Map.of("featureId", "F-02", "reason", "필요 없어 보임")));

		assertThat(SmPlan.problems(draft)).containsExactly(
			"1단계의 기능이 9개입니다(상한 8개). 나누는 것이 좋습니다.",
			"순서 확인: 1단계는 2단계가 먼저 끝나야 하는데 그보다 앞이거나 같습니다.",
			"현업 확인이 필요한 제외: 기능 F-02 — 필요 없어 보임",
			"어느 단계에도 없는 기능: 기능 F-03",
			"두 곳에 들어간 기능: 기능 F-01",
			"기능 목록에 없는 번호가 단계에 있습니다: F-09");
	}

	/** 화면에서 2번 단계를 앞으로 옮기면 번호를 다시 매기고, 번호를 가리키는 값도 따라 바뀐다 */
	@Test
	void 순서를_바꾸면_번호를_다시_매기고_답한_사람을_남긴다() {
		Map<String, Object> input = Map.of(
			"features", List.of(feature("F-01"), feature("F-02")),
			"stages", List.of(
				Map.of("step", 2, "featureIds", List.of("F-02", "F-99"), "after", List.of(1, 7)),
				Map.of("step", 1, "featureIds", List.of("F-01"), "after", List.of())),
			"common", List.of(Map.of("name", "통화", "firstStage", 2)),
			"businessQuestions", List.of(Map.of("id", "Q-01", "text", "누가?", "stage", 1, "answer", "담당자", "answeredBy", "누군가"),
				Map.of("text", "언제?", "stage", 9)));

		Map<String, Object> saved = SmPlan.normalize(input, Map.of(), "ops1", "T1");

		assertThat(saved.get("stages").toString()).contains("step=1, title=, featureIds=[F-02], check=, after=[2]", "step=2, title=, featureIds=[F-01]");
		assertThat(saved.get("common").toString()).contains("firstStage=1");
		assertThat(saved.get("businessQuestions").toString()).contains("id=Q-01, text=누가?, stage=2, default=, answer=담당자, answeredBy=ops1, answeredAt=T1",
			"id=Q-02, text=언제?, stage=0");
		assertThat(SmPlan.problems(saved)).containsExactly("순서 확인: 1단계는 2단계가 먼저 끝나야 하는데 그보다 앞이거나 같습니다.");

		// 답이 그대로면 처음 답한 사람과 시각이 남는다
		assertThat(SmPlan.normalize(saved, saved, "ops2", "T2").get("businessQuestions").toString()).contains("answeredBy=ops1, answeredAt=T1");
	}

	@Test
	void 이름_없는_기능은_저장하지_않는다() {
		assertThatThrownBy(new ThrowingCallable() {
			@Override
			public void call() {
				SmPlan.normalize(Map.of("features", List.of(Map.of("id", "F-01"))), Map.of(), "ops1", "T1");
			}
		}).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("이름이 빈 기능");
	}

}
