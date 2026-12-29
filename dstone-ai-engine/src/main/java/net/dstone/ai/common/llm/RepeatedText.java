package net.dstone.ai.common.llm;

import java.nio.charset.StandardCharsets;
import java.util.zip.Deflater;

/**
 * <pre>
 * 같은 내용이 되풀이되는 글을 알아보고, 줄여 주는 도구입니다.
 *
 * 알아보는 방법(isRepeating):
 * 글의 끝부분을 압축해 봅니다. 같은 말이 되풀이되면 압축한 크기가 아주 작아집니다.
 * 글자 하나, 문장, 문단 가운데 무엇이 되풀이되든, 어떤 언어로 썼든 같은 방법으로 알 수 있습니다.
 * 2026-12-18~29의 LLM 기록에서 정상으로 끝난 긴 생각 339건은 끝 4000자의 압축률이 가장 낮은 것도 0.20이었고,
 * 맴돈 라운드는 대개 0.0~0.1이었습니다. 그래서 그 사이인 0.15를 기준으로 삼습니다.
 * 번호만 바꾸며 차례로 적는 글("1번 확인, 2번 확인 …")도 압축은 잘 됩니다. 그래서 맨 끝 80자가 앞에 똑같이 나온 적이 있는지도 봅니다.
 * 표현을 계속 바꾸며 맴도는 것은 압축이 잘 안 되므로 잡지 못합니다.
 * </pre>
 */
public final class RepeatedText {

	/** 되풀이하는지 볼 끝부분의 글자 수입니다. */
	static final int WINDOW_CHARS = 4000;

	/** 압축한 크기가 원래의 이 비율보다 작으면 되풀이로 봅니다. */
	static final double REPEATING_RATIO = 0.15;

	/** 맨 끝의 이만큼이 앞에 똑같이 나온 적이 있어야 되풀이로 봅니다. */
	static final int TAIL_CHARS = 80;

	/** 줄일 때 찾는 되풀이 조각의 최대 글자 수입니다. */
	static final int MAX_UNIT_CHARS = 20;

	/** 되풀이된 부분이 이 글자 수보다 짧으면 줄이지 않습니다. */
	static final int MIN_RUN_CHARS = 40;

	/** 이 횟수보다 적게 되풀이되면 줄이지 않습니다. */
	static final int MIN_RUN_COUNT = 5;

	private RepeatedText() {
	}

	/**
	 * 글의 끝부분이 같은 내용을 되풀이하고 있는가. 글이 짧으면(4000자 미만) 거짓입니다.
	 *
	 * @param text 살펴볼 글
	 */
	public static boolean isRepeating(CharSequence text) {
		if (text == null || text.length() < WINDOW_CHARS) {
			return false;
		}
		String window = text.subSequence(text.length() - WINDOW_CHARS, text.length()).toString();
		if (window.indexOf(window.substring(WINDOW_CHARS - TAIL_CHARS)) == WINDOW_CHARS - TAIL_CHARS) {
			return false;
		}
		byte[] bytes = window.getBytes(StandardCharsets.UTF_8);
		return compressedSize(bytes) < bytes.length * REPEATING_RATIO;
	}

	private static int compressedSize(byte[] bytes) {
		Deflater deflater = new Deflater();
		try {
			deflater.setInput(bytes);
			deflater.finish();
			byte[] buffer = new byte[4096];
			int size = 0;
			while (!deflater.finished()) {
				size += deflater.deflate(buffer);
			}
			return size;
		} finally {
			deflater.end();
		}
	}

	/**
	 * <pre>
	 * 짧은 조각(20자까지)이 바로 이어서 되풀이된 곳을, 조각 하나와 횟수로 줄입니다.
	 *   예) "a"가 500번 이어진 글 -> a…("a" 500번 되풀이)
	 * 긴 되풀이를 그대로 LLM에게 보여 주면 따라 쓰다가 멈추지 못하는 일이 있어서 줄입니다(2026-12-29).
	 * 짧은 되풀이(40자 미만)와 빈칸만 이어진 곳은 그대로 둡니다.
	 * </pre>
	 *
	 * @param text 줄일 글(null이면 null)
	 */
	public static String shorten(String text) {
		if (text == null || text.length() < MIN_RUN_CHARS) {
			return text;
		}
		StringBuilder sb = new StringBuilder();
		int at = 0;
		while (at < text.length()) {
			int unit = unitAt(text, at);
			if (unit == 0) {
				sb.append(text.charAt(at));
				at++;
				continue;
			}
			int count = runLength(text, at, unit) / unit;
			String piece = text.substring(at, at + unit);
			sb.append(piece).append("…(\"").append(piece).append("\" ").append(count).append("번 되풀이)");
			at += count * unit;
		}
		return sb.toString();
	}

	/** at에서 시작하는 되풀이의 조각 글자 수입니다. 줄일 만한 되풀이가 없으면 0입니다. */
	private static int unitAt(String text, int at) {
		for (int unit = 1; unit <= MAX_UNIT_CHARS && at + unit < text.length(); unit++) {
			// 첫 글자가 다르면 되풀이가 아니므로 바로 넘어갑니다(긴 글에서 대부분 여기서 끝납니다)
			if (text.charAt(at) != text.charAt(at + unit)) {
				continue;
			}
			int run = runLength(text, at, unit);
			if (run >= MIN_RUN_CHARS && run / unit >= MIN_RUN_COUNT && !text.substring(at, at + unit).isBlank()) {
				return unit;
			}
		}
		return 0;
	}

	/** at에서 unit 글자씩 똑같이 이어지는 길이입니다. */
	private static int runLength(String text, int at, int unit) {
		int end = at + unit;
		while (end < text.length() && text.charAt(end) == text.charAt(end - unit)) {
			end++;
		}
		return end - at;
	}

}
