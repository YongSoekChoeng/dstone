package net.dstone.ai.sm.assist;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * 도우미에게 넘기는 문서 글에 줄 번호가 붙는지 확인합니다.
 * 번호는 readFileLines와 같은 모양("12: 내용")이어야 도우미가 근거에 그대로 적을 수 있습니다.
 * </pre>
 */
class SmAssistNumberLinesTest {

	@Test
	void everyLineGetsItsNumber() {
		assertEquals("1: {\n2:   \"id\": \"B-01\"\n3: }", SmAssistService.numberLines("{\n  \"id\": \"B-01\"\n}"));
	}

	@Test
	void trailingNewLineIsNotALine() {
		assertEquals("1: a\n2: b", SmAssistService.numberLines("a\nb\n"));
	}

	@Test
	void emptyLinesInsideKeepTheirNumbers() {
		assertEquals("1: a\n2: \n3: b", SmAssistService.numberLines("a\n\nb"));
		assertEquals("1: ", SmAssistService.numberLines(""));
	}
}
