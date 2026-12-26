package net.dstone.ai.tools.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * 테스트 서버(대상 앱)가 엔진의 Spring 환경 변수를 물려받지 않는지 봅니다.
 * 엔진을 띄운 스크립트가 SPRING_PROFILES_ACTIVE에 명령줄 옵션 글을 넣어 대상 앱이 뜨지 못한 일이 있었습니다(2026-12-26).
 * </pre>
 */
class TestServerEnvTest {

	@Test
	void SPRING으로_시작하는_환경_변수만_뺀다() {
		Map<String, String> env = new HashMap<String, String>();
		env.put("SPRING_PROFILES_ACTIVE", "-Dspring.profiles.active=local");
		env.put("spring_config_location", "x");
		env.put("JAVA_HOME", "/jdk");
		env.put("MY_SPRING_FLAG", "keep");
		TestServerService.withoutSpringEnv(env);
		assertThat(env).containsOnlyKeys("JAVA_HOME", "MY_SPRING_FLAG");
	}

}
