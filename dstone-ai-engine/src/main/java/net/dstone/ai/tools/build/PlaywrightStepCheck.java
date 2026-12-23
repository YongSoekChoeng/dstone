package net.dstone.ai.tools.build;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <pre>
 * Agent가 browserRunSteps에 준 조작 한 문장이 허용하는 모양인지 봅니다. 브라우저에서 임의의 코드를 돌리지 못하게 하려는 것입니다.
 *
 * 허용: await page.(찾기 여러 번).동작(인자);  또는  await page.goto('테스트 서버 주소');  또는  await page.keyboard.press('키');
 * 인자는 따옴표 글자, 숫자, true/false, 그것들로 된 객체와 배열뿐입니다. 함수, 백틱, 정규식, 다른 이름은 허용하지 않습니다.
 * ${ 는 비밀값 자리표시자 ${secret:…}만 허용합니다.
 * </pre>
 */
final class PlaywrightStepCheck {

	/** 요소를 찾는 메소드 */
	private static final Set<String> LOCATORS = Set.of("getByRole", "getByText", "getByLabel", "getByPlaceholder", "getByTestId", "getByTitle", "getByAltText",
		"locator", "filter", "nth", "first", "last", "frameLocator", "contentFrame");
	/** 문장의 마지막에 하나만 올 수 있는 동작 */
	private static final Set<String> ACTIONS = Set.of("click", "dblclick", "fill", "selectOption", "check", "uncheck", "press", "hover");
	/** 동작 뒤에 그 칸의 값을 읽어 올 수 있는 동작 */
	private static final Set<String> VALUE_ACTIONS = Set.of("fill", "selectOption");

	private static final Pattern NUMBER = Pattern.compile("-?\\d+(\\.\\d+)?");
	private static final Pattern NAME = Pattern.compile("[A-Za-z_]\\w*");
	private static final Pattern SECRET = Pattern.compile("\\$\\{secret:[A-Za-z0-9_.-]+\\}");

	/** 검사 결과. problem이 null이면 허용입니다. */
	static final class Checked {
		String problem;
		/** goto의 주소. goto가 아니면 null */
		String gotoUrl;
		/** 조작한 칸의 값을 읽을 locator 식. 읽지 않으면 null */
		String valueOf;
	}

	private final String code;
	private int at;

	private PlaywrightStepCheck(String code) {
		this.code = code;
	}

	/**
	 * @param code   조작 한 문장
	 * @param origin 테스트 서버 주소(스킴://호스트:포트)
	 */
	static Checked check(String code, String origin) {
		Checked checked = new Checked();
		if (code == null || code.isBlank()) {
			checked.problem = "code가 비어 있습니다.";
			return checked;
		}
		try {
			new PlaywrightStepCheck(code.trim()).statement(checked, origin);
		} catch (IllegalArgumentException e) {
			checked.problem = e.getMessage();
		}
		return checked;
	}

	private void statement(Checked checked, String origin) {
		this.expect("await ");
		this.expect("page");
		int calls = 0;
		String action = null;
		int actionAt = 0;
		while (this.peek() == '.') {
			if (action != null) {
				throw this.refuse("동작은 문장의 마지막에 하나만 둡니다.");
			}
			int dot = this.at;
			this.at++;
			String name = this.name();
			if (calls == 0 && "keyboard".equals(name)) {
				this.expect(".press");
				List<String> key = this.arguments();
				if (key.size() != 1) {
					throw this.refuse("keyboard.press에는 키 하나만 줍니다.");
				}
				calls++;
				action = "press";
				continue;
			}
			List<String> args = this.arguments();
			calls++;
			if ("goto".equals(name)) {
				if (calls != 1 || args.size() != 1) {
					throw this.refuse("goto는 page.goto('주소') 모양만 됩니다.");
				}
				String url = args.get(0);
				if (url == null || !(url.equals(origin) || url.startsWith(origin + "/") || url.startsWith(origin + "?") || url.startsWith(origin + "#"))) {
					throw this.refuse("goto는 테스트 서버(" + origin + ") 주소만 됩니다.");
				}
				checked.gotoUrl = url;
				action = name;
			} else if (ACTIONS.contains(name)) {
				action = name;
				actionAt = dot;
			} else if (!LOCATORS.contains(name)) {
				throw this.refuse("허용하지 않는 메소드입니다: " + name);
			}
		}
		if (action == null) {
			throw this.refuse("동작(click, fill 등)이나 goto가 없습니다.");
		}
		if (this.peek() == ';') {
			this.at++;
		}
		if (this.at != this.code.length()) {
			throw this.refuse("문장 하나만 줍니다.");
		}
		if (VALUE_ACTIONS.contains(action)) {
			checked.valueOf = this.code.substring("await ".length(), actionAt);
		}
	}

	/** 괄호 안의 인자를 읽습니다. 글자 인자는 그 글자를, 그 밖의 값은 null을 담습니다. */
	private List<String> arguments() {
		this.expect("(");
		List<String> args = new ArrayList<String>();
		this.space();
		while (this.peek() != ')') {
			args.add(this.value());
			this.space();
			if (this.peek() == ',') {
				this.at++;
				this.space();
			} else if (this.peek() != ')') {
				throw this.refuse("인자를 읽을 수 없습니다.");
			}
		}
		this.at++;
		return args;
	}

	private String value() {
		char c = this.peek();
		if (c == '\'' || c == '"') {
			return this.string(c);
		}
		if (c == '{' || c == '[') {
			char close = c == '{' ? '}' : ']';
			this.at++;
			this.space();
			while (this.peek() != close) {
				if (c == '{') {
					if (this.peek() == '\'' || this.peek() == '"') {
						this.string(this.peek());
					} else {
						this.name();
					}
					this.space();
					this.expect(":");
					this.space();
				}
				this.value();
				this.space();
				if (this.peek() == ',') {
					this.at++;
					this.space();
				} else if (this.peek() != close) {
					throw this.refuse("객체나 배열을 읽을 수 없습니다.");
				}
			}
			this.at++;
			return null;
		}
		for (String word : new String[] { "true", "false" }) {
			if (this.code.startsWith(word, this.at)) {
				this.at += word.length();
				return null;
			}
		}
		Matcher number = NUMBER.matcher(this.code).region(this.at, this.code.length());
		if (number.lookingAt()) {
			this.at = number.end();
			return null;
		}
		throw this.refuse("글자, 숫자, true/false, 객체, 배열만 인자로 줍니다.");
	}

	private String string(char quote) {
		this.at++;
		StringBuilder text = new StringBuilder();
		while (this.at < this.code.length()) {
			char c = this.code.charAt(this.at);
			if (c == '\n' || c == '\r') {
				break;
			}
			if (c == '\\' && this.at + 1 < this.code.length()) {
				text.append(this.code.charAt(this.at + 1));
				this.at += 2;
				continue;
			}
			if (c == quote) {
				this.at++;
				if (SECRET.matcher(text).replaceAll("").contains("${")) {
					throw this.refuse("${ 는 비밀값 자리표시자에만 씁니다.");
				}
				return text.toString();
			}
			text.append(c);
			this.at++;
		}
		throw this.refuse("따옴표가 닫히지 않았습니다.");
	}

	private String name() {
		Matcher matcher = NAME.matcher(this.code).region(this.at, this.code.length());
		if (!matcher.lookingAt()) {
			throw this.refuse("이름이 와야 합니다.");
		}
		this.at = matcher.end();
		return matcher.group();
	}

	private char peek() {
		return this.at < this.code.length() ? this.code.charAt(this.at) : 0;
	}

	private void space() {
		while (this.peek() == ' ') {
			this.at++;
		}
	}

	private void expect(String text) {
		if (!this.code.startsWith(text, this.at)) {
			throw this.refuse("await page.…; 모양의 문장 하나만 줍니다.");
		}
		this.at += text.length();
	}

	private IllegalArgumentException refuse(String reason) {
		return new IllegalArgumentException(reason);
	}
}
