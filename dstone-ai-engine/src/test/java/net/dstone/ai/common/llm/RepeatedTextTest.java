package net.dstone.ai.common.llm;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** 같은 내용이 되풀이되는 글을 알아보고 줄이는지 봅니다. */
public class RepeatedTextTest {

	/** 번호마다 내용이 달라지는 글입니다. */
	private static String varied(int lines) {
		StringBuilder sb = new StringBuilder();
		java.util.Random random = new java.util.Random(7);
		for (int i = 0; i < lines; i++) {
			sb.append("파일 ").append(random.nextInt(100000)).append("의 메소드 ").append(Long.toString(random.nextLong(), 36)).append("를 확인했다.\n");
		}
		return sb.toString();
	}

	@Test
	void 글자_문장_문단의_되풀이를_모두_알아본다() {
		assertThat(RepeatedText.isRepeating("a".repeat(5000))).isTrue();
		assertThat(RepeatedText.isRepeating("가".repeat(5000))).isTrue();
		assertThat(RepeatedText.isRepeating("The same sentence is repeated again and again. ".repeat(200))).isTrue();
		assertThat(RepeatedText.isRepeating(varied(8).repeat(20))).isTrue();
		// 앞이 정상이어도 끝이 되풀이면 되풀이다
		assertThat(RepeatedText.isRepeating(varied(300) + "가".repeat(5000))).isTrue();
	}

	@Test
	void 내용이_달라지는_글과_짧은_글은_되풀이가_아니다() {
		assertThat(RepeatedText.isRepeating(varied(300))).isFalse();
		assertThat(RepeatedText.isRepeating("가".repeat(500))).isFalse();
		assertThat(RepeatedText.isRepeating(varied(300) + "가".repeat(500))).isFalse();
		assertThat(RepeatedText.isRepeating(null)).isFalse();
	}

	@Test
	void 번호만_바꾸며_차례로_적는_글은_되풀이가_아니다() {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < 300; i++) {
			sb.append(i).append("번 항목을 열어 조건을 확인했고 문제가 없었다.\n");
		}
		assertThat(RepeatedText.isRepeating(sb)).isFalse();
	}

	@Test
	void 길게_이어진_조각은_하나와_횟수로_줄인다() {
		assertThat(RepeatedText.shorten("가".repeat(500))).isEqualTo("가…(\"가\" 500번 되풀이)");
		assertThat(RepeatedText.shorten("앞 " + "ab".repeat(100) + " 뒤")).isEqualTo("앞 ab…(\"ab\" 100번 되풀이) 뒤");
	}

	@Test
	void 짧은_되풀이와_빈칸과_보통_글은_그대로_둔다() {
		String plain = varied(20);
		assertThat(RepeatedText.shorten(plain)).isEqualTo(plain);
		String line = "-".repeat(30) + " 제목";
		assertThat(RepeatedText.shorten(line)).isEqualTo(line);
		String padded = "코드" + " ".repeat(100);
		assertThat(RepeatedText.shorten(padded)).isEqualTo(padded);
		assertThat(RepeatedText.shorten(null)).isNull();
	}

}
