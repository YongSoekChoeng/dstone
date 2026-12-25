package net.dstone.ai.tools.remediation.recipe;

import java.util.ArrayList;
import java.util.List;

/**
 * <pre>
 * C와 닮은 스크립트 코드를 낱말(토큰)로 자릅니다. 공백과 주석은 낱말이 아니고, 주석은 위치만 따로 적어 둡니다.
 * 문자열과 백틱 문자열(안의 ${…}까지)은 통째로 낱말 하나입니다.
 *
 * 알아 둘 한계
 *   - 정규식 글자는 알아보지 않습니다. '/'는 그냥 연산자입니다.
 *   - 따옴표가 같은 줄에서 닫히지 않으면 문자열로 보지 않고 글자 하나로 둡니다(화면 마크업 속 아포스트로피 때문).
 *   - 닫히지 않은 백틱 문자열이나 여러 줄 주석은 읽지 못한 것으로 봅니다.
 * </pre>
 */
final class ScriptTokens {

	enum Kind {
		NAME, NUMBER, STRING, PUNCT
	}

	/** 낱말 하나. start~end는 글자 위치(end는 다음 칸), line~endLine은 1부터 셉니다. */
	record Token(Kind kind, String text, int start, int end, int line, int endLine) {

		boolean is(String value) {
			return kind == Kind.PUNCT && text.equals(value);
		}
	}

	/** 긴 것부터 맞춰 봅니다. */
	private static final String[] PUNCTUATION = { ">>>=", "...", "===", "!==", "**=", "<<=", ">>=", ">>>", "&&=", "||=", "??=",
			"=>", "==", "!=", "<=", ">=", "&&", "||", "??", "?.", "++", "--", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=",
			"**", "<<", ">>" };

	private final String text;

	private final List<Token> tokens = new ArrayList<Token>();

	/** 주석마다 {시작, 끝} */
	private final List<int[]> comments = new ArrayList<int[]>();

	private boolean failed;

	private int at;

	private int line = 1;

	private ScriptTokens(String text) {
		this.text = text;
	}

	static ScriptTokens of(String text) {
		ScriptTokens result = new ScriptTokens(text);
		result.scan();
		return result;
	}

	List<Token> tokens() {
		return tokens;
	}

	List<int[]> comments() {
		return comments;
	}

	boolean failed() {
		return failed;
	}

	/** (), [], {} 각각 '연 수 - 닫은 수'입니다. */
	int[] balance() {
		int[] balance = new int[3];
		for (Token token : tokens) {
			if (token.kind() != Kind.PUNCT || token.text().length() != 1) {
				continue;
			}
			int open = "([{".indexOf(token.text());
			int close = ")]}".indexOf(token.text());
			if (open >= 0) {
				balance[open]++;
			} else if (close >= 0) {
				balance[close]--;
			}
		}
		return balance;
	}

	private void scan() {
		while (at < text.length() && !failed) {
			char c = text.charAt(at);
			if (Character.isWhitespace(c) || c == '\uFEFF') {
				move(at + 1);
			} else if (text.startsWith("//", at)) {
				int end = lineEnd(at);
				comments.add(new int[] { at, end });
				move(end);
			} else if (text.startsWith("/*", at)) {
				int close = text.indexOf("*/", at + 2);
				if (close < 0) {
					failed = true;
					return;
				}
				comments.add(new int[] { at, close + 2 });
				move(close + 2);
			} else if (c == '\'' || c == '"') {
				int end = quoteEnd(at);
				if (end < 0) {
					add(Kind.PUNCT, at + 1);
				} else {
					add(Kind.STRING, end);
				}
			} else if (c == '`') {
				int end = templateEnd(at);
				if (end < 0) {
					failed = true;
					return;
				}
				add(Kind.STRING, end);
			} else if (isDigit(c) || (c == '.' && at + 1 < text.length() && isDigit(text.charAt(at + 1)))) {
				add(Kind.NUMBER, numberEnd(at));
			} else if (isNameStart(c)) {
				int end = at + 1;
				while (end < text.length() && isNamePart(text.charAt(end))) {
					end++;
				}
				add(Kind.NAME, end);
			} else {
				add(Kind.PUNCT, at + punctuationLength());
			}
		}
	}

	private int punctuationLength() {
		for (String each : PUNCTUATION) {
			if (!text.startsWith(each, at)) {
				continue;
			}
			// 'a?.5:1'은 '?'와 숫자입니다.
			if ("?.".equals(each) && at + 2 < text.length() && isDigit(text.charAt(at + 2))) {
				continue;
			}
			return each.length();
		}
		return 1;
	}

	private void add(Kind kind, int end) {
		int start = at;
		int startLine = line;
		move(end);
		tokens.add(new Token(kind, text.substring(start, end), start, end, startLine, line));
	}

	/** end까지 가면서 줄 수를 셉니다. */
	private void move(int end) {
		while (at < end) {
			char c = text.charAt(at);
			if (c == '\n' || (c == '\r' && (at + 1 >= text.length() || text.charAt(at + 1) != '\n'))) {
				line++;
			}
			at++;
		}
	}

	private int lineEnd(int from) {
		int end = from;
		while (end < text.length() && text.charAt(end) != '\n' && text.charAt(end) != '\r') {
			end++;
		}
		return end;
	}

	/** 따옴표 문자열의 끝. 같은 줄에서 닫히지 않으면 -1 */
	private int quoteEnd(int from) {
		char quote = text.charAt(from);
		for (int i = from + 1; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '\\') {
				i++;
			} else if (c == quote) {
				return i + 1;
			} else if (c == '\n' || c == '\r') {
				return -1;
			}
		}
		return -1;
	}

	private int templateEnd(int from) {
		for (int i = from + 1; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '\\') {
				i++;
			} else if (c == '`') {
				return i + 1;
			} else if (c == '$' && i + 1 < text.length() && text.charAt(i + 1) == '{') {
				int end = expressionEnd(i + 2);
				if (end < 0) {
					return -1;
				}
				i = end - 1;
			}
		}
		return -1;
	}

	/** ${ 다음부터 짝이 되는 } 다음 칸까지. 안의 문자열과 주석 속 괄호는 세지 않습니다. */
	private int expressionEnd(int from) {
		int depth = 1;
		for (int i = from; i < text.length(); i++) {
			char c = text.charAt(i);
			int end = i + 1;
			if (c == '{') {
				depth++;
			} else if (c == '}') {
				depth--;
				if (depth == 0) {
					return i + 1;
				}
			} else if (c == '\'' || c == '"') {
				end = Math.max(quoteEnd(i), i + 1);
			} else if (c == '`') {
				end = templateEnd(i);
			} else if (text.startsWith("//", i)) {
				end = lineEnd(i);
			} else if (text.startsWith("/*", i)) {
				int close = text.indexOf("*/", i + 2);
				end = close < 0 ? -1 : close + 2;
			}
			if (end < 0) {
				return -1;
			}
			i = end - 1;
		}
		return -1;
	}

	private int numberEnd(int from) {
		boolean prefixed = text.startsWith("0x", from) || text.startsWith("0X", from);
		int end = from + 1;
		while (end < text.length()) {
			char c = text.charAt(end);
			boolean sign = !prefixed && (c == '+' || c == '-') && (text.charAt(end - 1) == 'e' || text.charAt(end - 1) == 'E');
			if (!sign && c != '.' && c != '_' && !Character.isLetterOrDigit(c)) {
				break;
			}
			end++;
		}
		return end;
	}

	private static boolean isDigit(char c) {
		return c >= '0' && c <= '9';
	}

	private static boolean isNameStart(char c) {
		return Character.isLetter(c) || c == '_' || c == '$' || c == '#';
	}

	private static boolean isNamePart(char c) {
		return Character.isLetterOrDigit(c) || c == '_' || c == '$' || c == '\u200C' || c == '\u200D';
	}

}
