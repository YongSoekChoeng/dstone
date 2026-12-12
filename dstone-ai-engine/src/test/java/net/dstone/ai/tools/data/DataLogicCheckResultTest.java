package net.dstone.ai.tools.data;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * checkData의 결과에 route(ok|problem)가 들어 있어, step이 routes로 바로 길을 나눌 수 있는지 봅니다.
 * 예전에는 결과의 ok를 routeValue step 하나 더 두고 나눴습니다(sm-workflow 3.8.0까지).
 * </pre>
 */
public class DataLogicCheckResultTest {

	@Test
	void 걸린_것이_없으면_route는_ok다() {
		Map<String, Object> result = DataLogic.checkResult(List.<String>of());
		assertThat(result.get("ok")).isEqualTo(Boolean.TRUE);
		assertThat(result.get("route")).isEqualTo("ok");
		assertThat(result.get("feedback")).isEqualTo("");
	}

	@Test
	void 걸린_것이_있으면_route는_problem이다() {
		Map<String, Object> result = DataLogic.checkResult(List.of("행동 ID가 겹칩니다: B-01"));
		assertThat(result.get("ok")).isEqualTo(Boolean.FALSE);
		assertThat(result.get("route")).isEqualTo("problem");
		assertThat((String) result.get("feedback")).isEqualTo("- 행동 ID가 겹칩니다: B-01");
	}

}
