package net.dstone.ai.tools.build.sandbox;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <pre>
 * 사본과 복제 데이터에 박혀 있는 원본 폴더 경로를 사본 폴더 경로로 바꿉니다.
 *
 * DB만 복제하면 부족합니다. 앱이 업로드 폴더를 절대경로로 갖고 있거나 테이블에 파일 절대경로가 들어 있으면,
 * 시험 중에 누른 [삭제]가 원본 파일을 지우기 때문입니다.
 *
 * 글자셋을 모르는 파일도 깨지 않게 바이트 그대로(ISO-8859-1로 읽어) 바꿉니다.
 * 원본 폴더 밖을 가리키는 절대경로는 바꾸지 못합니다.
 * </pre>
 */
public final class SandboxPaths {

	public static final Set<String> TEXT_EXTENSIONS = Set.of("java", "kt", "groovy", "xml", "properties", "yml", "yaml", "json", "jsp", "jspf", "js", "conf", "cfg", "ini", "sql", "txt", "md");

	private final List<Pattern> from = new ArrayList<Pattern>();
	private final List<String> to = new ArrayList<String>();
	private final List<String> needles = new ArrayList<String>();

	/**
	 * @param sourceRoot 원본 폴더
	 * @param copyRoot   사본 폴더
	 */
	public SandboxPaths(String sourceRoot, String copyRoot) {
		String source = trimSlash(sourceRoot.replace('\\', '/'));
		String copy = trimSlash(copyRoot.replace('\\', '/'));
		boolean drive = source.matches("^[A-Za-z]:.*");
		if (drive) {
			// 긴 모양부터: D:\\App(문자열 안에서 이스케이프된 것) → D:\App
			this.add(source.replace("/", "\\\\"), copy.replace("/", "\\\\"), true);
			this.add(source.replace('/', '\\'), copy.replace('/', '\\'), true);
		}
		this.add(source, copy, drive);
	}

	private void add(String source, String copy, boolean ignoreCase) {
		// 파일은 바이트 그대로 읽으므로 찾을 글자도 UTF-8 바이트 모양으로 맞춘다
		String raw = new String(source.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
		// /app/myApp이 /app/myApp2나 /other/app/myApp 안에서 걸리지 않게 앞뒤를 본다
		this.from.add(Pattern.compile("(?<![A-Za-z0-9_.-])" + Pattern.quote(raw) + "(?![A-Za-z0-9_-]|\\.[A-Za-z0-9])", ignoreCase ? Pattern.CASE_INSENSITIVE : 0));
		this.needles.add(source);
		this.to.add(Matcher.quoteReplacement(new String(copy.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1)));
	}

	/** 바꿀 경로의 글자들. DB에서 고칠 행을 먼저 찾을 때 씁니다. */
	public List<String> needles() {
		return this.needles;
	}

	/** 바이트 그대로 읽은 글자(ISO-8859-1)에서 경로를 바꿉니다. */
	public String shiftRaw(String raw) {
		String result = raw;
		for (int i = 0; i < this.from.size(); i++) {
			result = this.from.get(i).matcher(result).replaceAll(this.to.get(i));
		}
		return result;
	}

	/** 보통 글자에서 경로를 바꿉니다. */
	public String shift(String text) {
		String raw = new String(text.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
		return new String(this.shiftRaw(raw).getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8);
	}

	private static String trimSlash(String path) {
		String result = path.trim();
		while (result.length() > 1 && result.endsWith("/")) {
			result = result.substring(0, result.length() - 1);
		}
		return result;
	}

}
