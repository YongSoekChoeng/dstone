package net.dstone.ai.sm.request;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** 보내기 전에 채워야 하는 칸을 바르게 고르는지 봅니다. */
class SmContentRemainingTest {

	private final Map<String, Object> content = SmContent.create(SmContent.TALK);

	@Test
	void 비워_두어도_되는_칸은_세지_않는다() {
		assertThat(this.remaining()).containsExactly("대상 화면·업무", "바뀌어야 할 모습", "업무 규칙과 예외", "완료 확인 방법");
		for (String field : List.of("target", "desired", "rules", "done")) {
			this.set(field, SmContent.CONFIRMED);
		}
		assertThat(this.remaining()).isEmpty();
	}

	@Test
	void 비워_두어도_되는_칸도_짐작한_내용이_있으면_확인받는다() {
		this.set("current", SmContent.ASSUMED);
		assertThat(this.remaining()).contains("현재 상태");
	}

	private List<String> remaining() {
		return SmContent.remaining(SmContent.items(this.content).get(0));
	}

	private void set(String field, String status) {
		Map<String, Object> change = new LinkedHashMap<String, Object>();
		change.put("op", "add");
		change.put("itemId", "R-01");
		change.put("field", field);
		change.put("value", "내용");
		change.put("status", status);
		SmContent.apply(this.content, List.<Object>of(change));
	}

}
