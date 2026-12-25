package net.dstone.ai.tools.remediation;

import java.util.regex.Pattern;

/**
 * <pre>
 * 정책 파일의 무늬 글자를 정규식으로 바꿉니다. *는 / 말고 아무 글자나, ?는 한 글자, **는 /까지 포함해 아무 글자나입니다.
 * "**&#47;"는 폴더가 없어도 맞습니다. crossFolders가 true면 *도 /를 넘습니다(경로가 아닌 값에 씁니다).
 * </pre>
 */
public final class Glob {

	private Glob() {
	}

	public static Pattern of(String glob, boolean crossFolders, boolean ignoreCase) {
		StringBuilder regex = new StringBuilder();
		for (int i = 0; i < glob.length(); i++) {
			char c = glob.charAt(i);
			if (c == '*' && i + 1 < glob.length() && glob.charAt(i + 1) == '*') {
				i++;
				if (i + 1 < glob.length() && glob.charAt(i + 1) == '/') {
					i++;
					regex.append("(?:.*/)?");
				} else {
					regex.append(".*");
				}
			} else if (c == '*') {
				regex.append(crossFolders ? ".*" : "[^/]*");
			} else if (c == '?') {
				regex.append(crossFolders ? "." : "[^/]");
			} else {
				regex.append(Pattern.quote(String.valueOf(c)));
			}
		}
		return Pattern.compile(regex.toString(), ignoreCase ? Pattern.CASE_INSENSITIVE : 0);
	}

}
