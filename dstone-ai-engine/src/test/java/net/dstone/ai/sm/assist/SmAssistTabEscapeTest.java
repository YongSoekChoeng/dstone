package net.dstone.ai.sm.assist;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * 수정 제안의 before에 탭이 \t 두 글자로 적혀 와도, 실제 탭이 있는 문서에서 정확히 한 곳에 맞을 때만 받아 주는지 확인합니다.
 * 서버 없이 돌아갑니다.
 * </pre>
 */
class SmAssistTabEscapeTest {

	/** 코드를 옮긴 문서 한 줄(들여쓰기는 실제 탭) */
	private static final String DOC = "| A.java | 1-2줄 | `\t\treturn a;`<br>`\t}` |\n";

	@Test
	void 두_글자_탭을_실제_탭으로_바꾼_꼴이_한_곳이면_before와_after를_함께_바꾼다() {
		String[] converted = SmAssistService.withTabEscapes(DOC, "`\\t\\treturn a;`", "`\\t\\treturn b;`");
		assertArrayEquals(new String[] { "`\t\treturn a;`", "`\t\treturn b;`" }, converted);
	}

	@Test
	void 바꾼_꼴이_문서에_없으면_받지_않는다() {
		assertNull(SmAssistService.withTabEscapes(DOC, "`\\t\\treturn z;`", "x"));
	}

	@Test
	void 바꾼_꼴이_여러_곳이면_받지_않는다() {
		assertNull(SmAssistService.withTabEscapes(DOC + DOC, "`\\t\\treturn a;`", "x"));
	}

	@Test
	void 두_글자_탭이_없으면_손대지_않는다() {
		assertNull(SmAssistService.withTabEscapes(DOC, "return a;", "x"));
	}
}
