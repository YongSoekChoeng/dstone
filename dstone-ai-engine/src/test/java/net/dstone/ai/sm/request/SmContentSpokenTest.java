package net.dstone.ai.sm.request;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** AI의 답에 섞인 칸의 내부 이름을 화면 이름으로 바꾸는지 봅니다. */
class SmContentSpokenTest {

	@Test
	void 칸의_내부_이름은_화면에_보이는_이름으로_바뀐다() {
		assertThat(SmContent.spoken("기능이 없다는 것을 current에 반영했습니다.\ndone에 반영했습니다."))
			.isEqualTo("기능이 없다는 것을 '현재 상태' 칸에 반영했습니다.\n'완료 확인 방법' 칸에 반영했습니다.");
		assertThat(SmContent.spoken("`rules`를 채우고 desired 칸은 비워 두었습니다.")).isEqualTo("'업무 규칙과 예외' 칸을 채우고 '바뀌어야 할 모습' 칸은 비워 두었습니다.");
	}

	@Test
	void 사용자_업무의_영어는_그대로_둔다() {
		String text = "current_price와 /target에서, done.html, target 화면, Current를 보았습니다.";
		assertThat(SmContent.spoken(text)).isEqualTo(text);
		assertThat(SmContent.spoken(null)).isEmpty();
	}
}
