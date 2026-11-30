package net.dstone.ai.common.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * <pre>
 * 이 @Tool 메서드는 step 재현 실행(runtime.replay)에서 불러도 됩니다. 붙이지 않은 Tool(MCP Tool 포함)은 재현 때 실행하지 않습니다.
 *
 * 붙이기 전에 확인할 것: 아래에 적은 쓰기 경로 말고는 바깥의 무엇도 바꾸지 않아야 합니다
 * (DB 쓰기, 프로세스 실행, 외부 서버 호출 같은 것이 있으면 붙이지 않습니다).
 * 파일 경로를 받는 인자는 빠짐없이 read나 write에 적습니다. 적지 않은 경로 인자는 원래 경로 그대로 Tool에 갑니다.
 * </pre>
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface ReplaySafe {

	/** 읽기만 하는 경로가 든 인자 이름. 목록·맵 안의 글자까지 사본 경로로 바꿔 줍니다. */
	String[] read() default {};

	/** 파일이나 폴더를 만들고 고치고 지우는 경로 인자 이름. 사본 밖을 가리키면 Tool을 실행하지 않습니다. */
	String[] write() default {};

}
