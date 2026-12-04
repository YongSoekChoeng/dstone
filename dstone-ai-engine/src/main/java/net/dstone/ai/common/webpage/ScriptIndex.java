package net.dstone.ai.common.webpage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <pre>
 * 화면 스크립트를 실행하지 않고 글자로만 읽어 함수 정의와 이벤트 연결을 모아 둡니다.
 * 그다음 "이 코드가 하는 일"(부르는 함수, 서버 주소, 화면 이동, 확인·알림 문구, 폼 제출)을 따라가 정리합니다.
 *
 * 찾는 함수 정의
 *   function fnSave(...) { }            obj.fnSave = function (...) { }
 *   var fnSave = function (...) { }     const fnSave = (...) => { }
 *   fnSave: function (...) { }          객체 안의 함수
 * 찾는 이벤트 연결
 *   $('#btnSave').on('click', fnSave)          $('#btnSave').click(function () { ... })
 *   document.getElementById('btnSave').addEventListener('click', ...)
 *   $(document).on('click', '#btnSave', ...)   var btn = $('#btnSave'); btn.on('click', ...)
 *   $(function () { ... }), window.onload = ...  → 화면을 열 때(LOAD)
 *
 * 이름과 주소는 따옴표 안에 적힌 것만 씁니다. '/order/' + type 처럼 조립한 주소는 버립니다(짐작하지 않는다).
 * 주석 안의 것은 보지 않습니다.
 * </pre>
 */
public class ScriptIndex {

	/** 화면을 열 때 실행되는 연결은 selector 자리에 이 값을 둡니다 */
	public static final String LOAD = "(load)";

	/** 함수를 따라 들어가는 최대 깊이 */
	private static final int MAX_DEPTH = 4;
	/** 한 가지 결과(주소, 문구 …)에 담는 최대 개수 */
	private static final int MAX_FACTS = 8;

	private static final String NAME = "[A-Za-z_$][A-Za-z0-9_$]*";
	private static final String CHAIN = NAME + "(?:\\." + NAME + ")*";
	private static final String NOT_AFTER_NAME = "(?<![A-Za-z0-9_$.])";

	/** obj.fnSave = function (  /  var fnSave = function name( */
	private static final Pattern ASSIGNED = Pattern.compile(NOT_AFTER_NAME + "(" + CHAIN + ")\\s*=\\s*(?:async\\s+)?function\\b\\s*(?:" + NAME + ")?\\s*\\(");
	/** function fnSave( */
	private static final Pattern DECLARED = Pattern.compile(NOT_AFTER_NAME + "(?:async\\s+)?function\\s+(" + NAME + ")\\s*\\(");
	/** fnSave: function ( (객체 안의 함수) */
	private static final Pattern MEMBER = Pattern.compile(NOT_AFTER_NAME + "(" + NAME + ")\\s*:\\s*(?:async\\s+)?function\\b\\s*(?:" + NAME + ")?\\s*\\(");
	/** const fnSave = (a) => / fnSave = a => */
	private static final Pattern ARROW = Pattern.compile(NOT_AFTER_NAME + "(" + CHAIN + ")\\s*=\\s*(?:async\\s+)?(?:\\([^()]*\\)|" + NAME + ")\\s*=>");

	/** 점으로 이은 이름 하나 */
	private static final Pattern CHAIN_NAME = Pattern.compile(CHAIN);

	/** 이름( 처럼 부르는 곳 */
	private static final Pattern CALL = Pattern.compile(NOT_AFTER_NAME + "(" + CHAIN + ")\\s*\\(");

	/** 요소를 고르는 식. 그룹: 2=jQuery selector, 4=id, 6=querySelector, 7=$(document|window) */
	private static final String TARGET = "(?:\\$|jQuery)\\(\\s*(['\"])(.+?)\\1\\s*\\)"
			+ "|document\\.getElementById\\(\\s*(['\"])([^'\"]+)\\3\\s*\\)"
			+ "|document\\.querySelector(?:All)?\\(\\s*(['\"])([^'\"]+)\\5\\s*\\)"
			+ "|(?:\\$|jQuery)\\(\\s*(document|window)\\s*\\)";

	/** var btn = $('#btnSave'); 처럼 요소를 담아 둔 변수 */
	private static final Pattern ALIAS = Pattern.compile("(?:var|let|const)\\s+(" + NAME + ")\\s*=\\s*(?:" + TARGET + ")\\s*[;\\n]");

	/**
	 * <pre>
	 * 요소에 이벤트를 다는 곳. 그룹:
	 *   1~7  TARGET    8  담아 둔 변수, document, window
	 *   10   addEventListener('click'   12, 14  on('click', '#위임 대상'
	 *   15   .click(                    16  .onclick =
	 * </pre>
	 */
	private static final Pattern BIND = Pattern.compile("(?:" + TARGET + "|" + NOT_AFTER_NAME + "(" + NAME + "))"
			+ "(?:\\s*\\.\\s*(?:off|unbind)\\([^()]*\\))?\\s*\\.\\s*"
			+ "(?:addEventListener\\(\\s*(['\"])(\\w+)\\9\\s*,"
			+ "|(?:on|bind|one)\\(\\s*(['\"])([\\w\\s.]+)\\11\\s*,(?:\\s*(['\"])([^'\"]+)\\13\\s*,)?"
			+ "|(click|dblclick|change|submit|keyup|keydown|keypress|blur|focus|input|ready)\\("
			+ "|on(\\w+)\\s*=(?!=))");

	/** $(function () { ... }) — 화면을 열 때 */
	private static final Pattern LOAD_CALL = Pattern.compile(NOT_AFTER_NAME + "(?:\\$|jQuery)\\(\\s*(?=function\\b|async\\b|\\([^()]*\\)\\s*=>)");

	/** 폼을 보내는 곳. 그룹: 1=id, 2=jQuery selector, 3=forms['이름'], 4=document.이름, 5=변수 */
	private static final Pattern SUBMIT = Pattern.compile("(?:document\\.getElementById\\(\\s*['\"]([\\w\\-]+)['\"]\\s*\\)"
			+ "|(?:\\$|jQuery)\\(\\s*['\"]([^'\"]+)['\"]\\s*\\)"
			+ "|document\\.forms\\[\\s*['\"]?(\\w+)['\"]?\\s*\\]"
			+ "|document\\.(\\w+)"
			+ "|" + NOT_AFTER_NAME + "(\\w+))\\s*\\.\\s*submit\\s*\\(\\s*\\)");

	/** 서버 주소로 보는 글자 */
	private static final Pattern ROOTED = Pattern.compile("/[\\w\\-.~%]+(?:/[\\w\\-.~%]*)*(?:\\?\\S*)?");
	private static final Pattern RELATIVE = Pattern.compile("[\\w\\-.~%/]+\\.(?:do|action|json|jsp|html?|php|aspx?|ajax|xml|ws|svc)(?:\\?\\S*)?",
			Pattern.CASE_INSENSITIVE);
	private static final Pattern ABSOLUTE = Pattern.compile("(?:https?:)?//[\\w\\-.]+(?::\\d+)?(?:/\\S*)?", Pattern.CASE_INSENSITIVE);
	/** 기능이 아닌 자원(스타일, 스크립트, 그림, 글꼴) */
	private static final Pattern RESOURCE = Pattern.compile("\\.(?:css|js|mjs|png|jpe?g|gif|svg|ico|bmp|webp|woff2?|ttf|eot|map)$",
			Pattern.CASE_INSENSITIVE);

	private static final Set<String> BUILT_IN = new HashSet<String>(Arrays.asList("if", "for", "while", "switch", "catch", "return",
			"function", "typeof", "new", "void", "delete", "in", "of", "await", "async", "super", "this", "self", "top", "parent", "opener", "window",
			"document", "location", "history", "navigator", "console", "event", "$", "jQuery", "alert", "confirm", "prompt", "setTimeout",
			"setInterval", "clearTimeout", "clearInterval", "parseInt", "parseFloat", "isNaN", "isFinite", "encodeURIComponent",
			"decodeURIComponent", "encodeURI", "decodeURI", "escape", "unescape", "eval", "fetch", "require", "define", "Math", "JSON", "Object",
			"Array", "String", "Number", "Boolean", "Date", "RegExp", "Error", "Promise", "Map", "Set", "FormData", "XMLHttpRequest",
			"URLSearchParams", "localStorage", "sessionStorage", "Intl", "Symbol"));

	/** 따옴표 글자 안에서 화면 문구를 나누는 곳, 한글, 문구가 아니라 코드 조각이라는 표시 */
	private static final Pattern TEXT_BREAK = Pattern.compile("<[^<>]*>|\\$\\{|\\\\n|[{}\"'`<>\\n]");
	private static final Pattern HANGUL = Pattern.compile("[가-힣]");
	private static final Pattern CODE_MARK = Pattern.compile("=>|===|&&|\\|\\||;|\\(\\)|=\\s*$|^[?:]|\\.map\\(");

	/** 정규식 글자(/ab+c/)가 시작될 수 있는 바로 앞 글자. 그 밖의 / 는 나눗셈이다 */
	private static final String REGEX_BEFORE = "(,=:[!&|?{};+-*%<>~^";

	private final List<Source> sources = new ArrayList<Source>();
	private final List<Function> functions = new ArrayList<Function>();
	private final List<Binding> bindings = new ArrayList<Binding>();
	private final Map<String, List<Function>> byName = new HashMap<String, List<Function>>();
	private final Map<String, List<Function>> byLastName = new HashMap<String, List<Function>>();

	/** 스크립트 한 덩어리(파일, 화면 안의 &lt;script&gt;) */
	static final class Source {
		final String name;
		final String text;
		/** 결과에 파일 이름을 붙일지(화면 안의 스크립트는 붙이지 않는다) */
		final boolean showName;
		final BitSet nonCode;
		/** 따옴표 글자의 자리 [시작(따옴표), 끝(닫는 따옴표 다음)] */
		final List<int[]> literals = new ArrayList<int[]>();

		Source(String name, String text, boolean showName) {
			this.name = name;
			this.text = text;
			this.showName = showName;
			this.nonCode = nonCode(text, this.literals);
		}
	}

	/** 함수 정의 하나 */
	static final class Function {
		final String name;
		final Source source;
		final int start;
		final int end;

		Function(String name, Source source, int start, int end) {
			this.name = name;
			this.source = source;
			this.start = start;
			this.end = end;
		}

		String label() {
			return this.name + "()" + (this.source.showName ? " [" + this.source.name + "]" : "");
		}
	}

	/** 요소에 단 이벤트 하나 */
	public static final class Binding {
		private final String selector;
		private final String event;
		private final String handlerName;
		private final Source source;
		private final int start;
		private final int end;

		Binding(String selector, String event, String handlerName, Source source, int start, int end) {
			this.selector = selector;
			this.event = event;
			this.handlerName = handlerName;
			this.source = source;
			this.start = start;
			this.end = end;
		}

		/** 요소를 고르는 CSS selector. 화면을 열 때 실행되면 LOAD */
		public String getSelector() {
			return this.selector;
		}

		/** 이벤트 이름(click, change …) */
		public String getEvent() {
			return this.event;
		}
	}

	/** 코드를 따라가며 찾은 것 */
	public static final class Trace {
		/** 처음 부르는 함수 */
		public final Set<String> direct = new LinkedHashSet<String>();
		/** 그 함수가 다시 부르는 함수 */
		public final Set<String> deeper = new LinkedHashSet<String>();
		/** 서버 주소 */
		public final Set<String> urls = new LinkedHashSet<String>();
		/** 옮겨 가거나 띄우는 화면 */
		public final Set<String> pages = new LinkedHashSet<String>();
		/** 폼 이름(id, name) */
		public final Set<String> submits = new LinkedHashSet<String>();
		/** confirm 문구 */
		public final Set<String> confirms = new LinkedHashSet<String>();
		/** alert 문구 */
		public final Set<String> alerts = new LinkedHashSet<String>();
		/** 부르지만 정의를 찾지 못한 함수 */
		public final Set<String> missing = new LinkedHashSet<String>();

		public boolean isEmpty() {
			return this.direct.isEmpty() && this.deeper.isEmpty() && this.urls.isEmpty() && this.pages.isEmpty() && this.submits.isEmpty()
					&& this.confirms.isEmpty() && this.alerts.isEmpty() && this.missing.isEmpty();
		}

		static void add(Set<String> set, String value) {
			if (set.size() < MAX_FACTS) {
				set.add(value);
			}
		}
	}

	/**
	 * 스크립트 한 덩어리를 더합니다.
	 *
	 * @param name     파일 경로(화면 안의 스크립트면 화면 경로)
	 * @param text     스크립트 글자
	 * @param showName 결과의 함수 이름 옆에 파일 이름을 붙일지
	 */
	public void add(String name, String text, boolean showName) {
		if (text == null || text.isBlank()) {
			return;
		}
		Source source = new Source(name, text, showName);
		this.sources.add(source);
		this.findFunctions(source);
		this.findBindings(source);
	}

	public List<Binding> getBindings() {
		return this.bindings;
	}

	/**
	 * <pre>
	 * 스크립트의 따옴표 글자에 있는 한글 문구를 나온 순서대로 모읍니다(같은 것은 한 번).
	 * 화면을 스크립트로 그리면 칸 이름과 버튼 글자가 HTML에는 없고 여기에만 있습니다.
	 * </pre>
	 */
	public Set<String> texts() {
		Set<String> texts = new LinkedHashSet<String>();
		for (Source source : this.sources) {
			for (int[] literal : source.literals) {
				if (literal[1] - literal[0] < 3) {
					continue;
				}
				// 태그, ${…}, 따옴표에서 잘라 글만 남긴다
				for (String piece : TEXT_BREAK.split(source.text.substring(literal[0] + 1, literal[1] - 1))) {
					String text = piece.trim();
					if (text.length() >= 2 && text.length() <= 60 && HANGUL.matcher(text).find() && !CODE_MARK.matcher(text).find()) {
						texts.add(text);
					}
				}
			}
		}
		return texts;
	}

	public boolean hasFunctions() {
		return !this.functions.isEmpty();
	}

	/** 화면 요소의 속성(onclick="fnSave('A')")처럼 짧은 코드가 하는 일 */
	public Trace traceCode(String code) {
		Trace trace = new Trace();
		if (code != null && !code.isBlank()) {
			Source source = new Source("(화면 속성)", code, false);
			this.collect(source, 0, code.length(), 0, trace, new HashSet<Function>());
		}
		return trace;
	}

	/** 이벤트 하나가 하는 일 */
	public Trace traceBinding(Binding binding) {
		if (binding.handlerName != null) {
			return this.traceCall(binding.handlerName);
		}
		Trace trace = new Trace();
		this.collect(binding.source, binding.start, binding.end, 0, trace, new HashSet<Function>());
		return trace;
	}

	/** 이름으로 부른 함수 하나가 하는 일 */
	public Trace traceCall(String name) {
		Trace trace = new Trace();
		Function function = this.lookup(name);
		if (function == null) {
			Trace.add(trace.missing, name + "()");
			return trace;
		}
		Set<Function> visited = new HashSet<Function>();
		visited.add(function);
		Trace.add(trace.direct, function.label());
		this.collect(function.source, function.start, function.end, 1, trace, visited);
		return trace;
	}

	/** 서버 주소나 화면 경로처럼 생긴 글자인지(자원 파일은 아니다) */
	public static boolean isAddress(String value) {
		if (value == null || value.length() < 2 || value.length() > 300) {
			return false;
		}
		String path = value;
		int query = path.indexOf('?');
		if (query >= 0) {
			path = path.substring(0, query);
		}
		if (RESOURCE.matcher(path).find()) {
			return false;
		}
		if (value.startsWith("//") || value.regionMatches(true, 0, "http", 0, 4)) {
			return ABSOLUTE.matcher(value).matches();
		}
		if (value.startsWith("/")) {
			return ROOTED.matcher(value).matches();
		}
		return RELATIVE.matcher(value).matches();
	}

	/** 화면 파일(HTML)로 보이는 주소인지 */
	public static boolean isPage(String value) {
		String path = value;
		int query = path.indexOf('?');
		if (query >= 0) {
			path = path.substring(0, query);
		}
		String lower = path.toLowerCase(Locale.ROOT);
		return lower.endsWith(".html") || lower.endsWith(".htm");
	}

	// ------------------------------------------------------------------ 정의 찾기

	private void findFunctions(Source source) {
		Pattern[] withParams = new Pattern[] { ASSIGNED, DECLARED, MEMBER };
		for (Pattern pattern : withParams) {
			Matcher m = pattern.matcher(source.text);
			while (m.find()) {
				if (source.nonCode.get(m.start(1))) {
					continue;
				}
				int close = closeOf(source, m.end() - 1, '(', ')');
				int[] body = close < 0 ? null : this.bodyAt(source, close, true);
				if (body != null) {
					this.addFunction(new Function(m.group(1), source, body[0], body[1]));
				}
			}
		}
		Matcher m = ARROW.matcher(source.text);
		while (m.find()) {
			if (source.nonCode.get(m.start(1))) {
				continue;
			}
			int[] body = this.bodyAt(source, m.end(), false);
			if (body != null) {
				this.addFunction(new Function(m.group(1), source, body[0], body[1]));
			}
		}
	}

	private void addFunction(Function function) {
		this.functions.add(function);
		addTo(this.byName, function.name, function);
		int dot = function.name.lastIndexOf('.');
		addTo(this.byLastName, dot < 0 ? function.name : function.name.substring(dot + 1), function);
	}

	private static void addTo(Map<String, List<Function>> map, String key, Function function) {
		List<Function> list = map.get(key);
		if (list == null) {
			list = new ArrayList<Function>();
			map.put(key, list);
		}
		list.add(function);
	}

	/**
	 * <pre>
	 * 적힌 호출 이름으로 함수를 찾습니다.
	 *   1) 이름이 같은 정의
	 *   2) 점이 있으면 뒤쪽이 같은 정의 (window.comLib.gfnX → comLib.gfnX)
	 *   3) 점이 있고 마지막 마디가 같은 정의가 하나뿐이면 그것 (this.fnSave → fnSave: function)
	 * 점 없는 호출(fnSave())은 1)만 봅니다. 다른 객체의 함수와 잇지 않습니다.
	 * </pre>
	 */
	private Function lookup(String written) {
		List<Function> exact = this.byName.get(written);
		if (exact != null) {
			return exact.get(0);
		}
		int dot = written.indexOf('.');
		if (dot < 0) {
			return null;
		}
		while (dot >= 0) {
			List<Function> tail = this.byName.get(written.substring(dot + 1));
			if (tail != null) {
				return tail.get(0);
			}
			dot = written.indexOf('.', dot + 1);
		}
		List<Function> last = this.byLastName.get(written.substring(written.lastIndexOf('.') + 1));
		return last != null && last.size() == 1 ? last.get(0) : null;
	}

	private void findBindings(Source source) {
		Map<String, String> aliases = new HashMap<String, String>();
		Matcher a = ALIAS.matcher(source.text);
		while (a.find()) {
			if (!source.nonCode.get(a.start())) {
				String selector = selectorOf(a.group(3), a.group(5), a.group(7), a.group(8));
				if (selector != null) {
					aliases.put(a.group(1), selector);
				}
			}
		}

		Matcher m = BIND.matcher(source.text);
		while (m.find()) {
			if (source.nonCode.get(m.start())) {
				continue;
			}
			String selector = selectorOf(m.group(2), m.group(4), m.group(6), m.group(7));
			if (selector == null && m.group(8) != null) {
				String variable = m.group(8);
				selector = "document".equals(variable) || "window".equals(variable) ? variable : aliases.get(variable);
			}
			if (selector == null) {
				continue;
			}
			if (m.group(14) != null) {
				// $(document).on('click', '#btnSave', ...) — 실제로 받는 요소는 위임 대상
				selector = m.group(14);
			}
			String events = first(m.group(10), m.group(12), m.group(15), m.group(16));
			Handler handler = this.handlerAt(source, m.end());
			if (handler == null) {
				continue;
			}
			for (String one : events.trim().split("\\s+")) {
				String event = one.contains(".") ? one.substring(0, one.indexOf('.')) : one;
				String target = selector;
				if ("document".equals(selector) || "window".equals(selector)) {
					if (!isLoadEvent(event)) {
						continue;
					}
					target = LOAD;
				} else if ("ready".equals(event) || event.isEmpty()) {
					continue;
				}
				this.bindings.add(new Binding(target, event.toLowerCase(Locale.ROOT), handler.name, source, handler.start, handler.end));
			}
		}

		Matcher load = LOAD_CALL.matcher(source.text);
		while (load.find()) {
			if (source.nonCode.get(load.start())) {
				continue;
			}
			Handler handler = this.handlerAt(source, load.end());
			if (handler != null) {
				this.bindings.add(new Binding(LOAD, "load", handler.name, source, handler.start, handler.end));
			}
		}
	}

	private static boolean isLoadEvent(String event) {
		return "ready".equals(event) || "load".equalsIgnoreCase(event) || "DOMContentLoaded".equals(event);
	}

	/** 그룹 값으로 CSS selector를 만듭니다. 고를 수 없으면 null */
	private static String selectorOf(String jquery, String id, String query, String documentOrWindow) {
		if (jquery != null) {
			return jquery.trim();
		}
		if (id != null) {
			return id.matches("[A-Za-z_][\\w\\-]*") ? "#" + id : "[id=\"" + id.replace("\"", "") + "\"]";
		}
		if (query != null) {
			return query.trim();
		}
		return documentOrWindow;
	}

	private static String first(String... values) {
		for (String value : values) {
			if (value != null) {
				return value;
			}
		}
		return "";
	}

	/** 이벤트 처리기: 함수 이름이거나 본문 자리 */
	private static final class Handler {
		final String name;
		final int start;
		final int end;

		Handler(String name, int start, int end) {
			this.name = name;
			this.start = start;
			this.end = end;
		}
	}

	/** from 자리에 적힌 처리기(함수 이름, function () {...}, () => ...)를 읽습니다. 처리기가 아니면 null */
	private Handler handlerAt(Source source, int from) {
		String text = source.text;
		int i = skipSpace(text, from);
		if (startsWithWord(text, i, "async")) {
			i = skipSpace(text, i + 5);
		}
		if (startsWithWord(text, i, "function")) {
			int open = codeIndexOf(source, '(', i);
			int close = open < 0 ? -1 : closeOf(source, open, '(', ')');
			int[] body = close < 0 ? null : this.bodyAt(source, close, true);
			return body == null ? null : new Handler(null, body[0], body[1]);
		}
		if (i < text.length() && text.charAt(i) == '(') {
			int close = closeOf(source, i, '(', ')');
			int arrow = close < 0 ? -1 : skipSpace(text, close);
			if (arrow >= 0 && text.startsWith("=>", arrow)) {
				int[] body = this.bodyAt(source, arrow + 2, false);
				return body == null ? null : new Handler(null, body[0], body[1]);
			}
			return null;
		}
		Matcher name = CHAIN_NAME.matcher(text);
		name.region(i, text.length());
		if (!name.lookingAt()) {
			return null;
		}
		int after = skipSpace(text, name.end());
		if (text.startsWith("=>", after)) {
			int[] body = this.bodyAt(source, after + 2, false);
			return body == null ? null : new Handler(null, body[0], body[1]);
		}
		if (after < text.length() && text.charAt(after) == '(') {
			// .on('click', makeHandler()) — 부른 결과가 처리기다. 따라가지 않는다
			return null;
		}
		return new Handler(name.group(), -1, -1);
	}

	/**
	 * <pre>
	 * from 다음에 오는 함수 본문의 자리 [시작, 끝]을 찾습니다.
	 * { 로 시작하면 짝이 맞는 } 까지, 아니면(화살표 함수의 식 하나) 괄호 깊이 0에서 , ) ; 줄바꿈이 나올 때까지입니다.
	 * braceOnly 면 { 가 바로 와야 합니다.
	 * </pre>
	 */
	private int[] bodyAt(Source source, int from, boolean braceOnly) {
		String text = source.text;
		int i = skipSpace(text, from);
		if (i >= text.length()) {
			return null;
		}
		if (text.charAt(i) == '{') {
			int close = closeOf(source, i, '{', '}');
			return close < 0 ? null : new int[] { i, close };
		}
		if (braceOnly) {
			return null;
		}
		int depth = 0;
		int j = i;
		for (; j < text.length(); j++) {
			if (source.nonCode.get(j)) {
				continue;
			}
			char c = text.charAt(j);
			if (c == '(' || c == '[' || c == '{') {
				depth++;
			} else if (c == ')' || c == ']' || c == '}') {
				if (depth == 0) {
					break;
				}
				depth--;
			} else if (depth == 0 && (c == ',' || c == ';' || c == '\n')) {
				break;
			}
		}
		return new int[] { i, j };
	}

	// ------------------------------------------------------------------ 따라가기

	/** [start, end) 의 코드가 하는 일을 trace 에 모읍니다. 안에 든 다른 이벤트 처리기 본문은 보지 않습니다. */
	private void collect(Source source, int start, int end, int depth, Trace trace, Set<Function> visited) {
		List<int[]> masks = new ArrayList<int[]>();
		for (Binding binding : this.bindings) {
			if (binding.source == source && binding.start > start && binding.end <= end) {
				masks.add(new int[] { binding.start, binding.end });
			}
		}
		String text = source.text;

		Matcher call = CALL.matcher(text);
		call.region(start, end);
		call.useTransparentBounds(true);
		while (call.find()) {
			int at = call.start();
			if (source.nonCode.get(at) || masked(masks, at) || isDeclaration(text, at)) {
				continue;
			}
			Function function = this.lookup(call.group(1));
			if (function == null && depth == 0 && !isBuiltIn(call.group(1)) && !isCallOnLocal(source, call.group(1))) {
				// 이 화면에서 처음 부르는데 정의가 없는 함수(같이 올리지 않은 스크립트의 함수일 수 있다)
				Trace.add(trace.missing, call.group(1) + "()");
				continue;
			}
			if (function == null || (function.source == source && function.start <= at && at < function.end) || !visited.add(function)) {
				continue;
			}
			Trace.add(depth == 0 ? trace.direct : trace.deeper, function.label());
			if (depth < MAX_DEPTH) {
				this.collect(function.source, function.start, function.end, depth + 1, trace, visited);
			}
		}

		for (int[] literal : source.literals) {
			if (literal[0] < start || literal[1] > end || masked(masks, literal[0]) || literal[1] - literal[0] < 2) {
				continue;
			}
			this.readLiteral(source, literal, start, trace);
		}

		Matcher submit = SUBMIT.matcher(text);
		submit.region(start, end);
		submit.useTransparentBounds(true);
		while (submit.find()) {
			if (source.nonCode.get(submit.start()) || masked(masks, submit.start())) {
				continue;
			}
			String form = first(submit.group(1), submit.group(2), submit.group(3), submit.group(4), submit.group(5));
			if (form.startsWith("#")) {
				form = form.substring(1);
			} else if (form.startsWith("form#")) {
				form = form.substring(5);
			}
			if (!"this".equals(form)) {
				Trace.add(trace.submits, form);
			}
		}
	}

	/** 따옴표 글자 하나를 문구나 주소로 가려 담습니다. 조립에 쓰인 글자('/a/' + b)는 버립니다. */
	private void readLiteral(Source source, int[] literal, int start, Trace trace) {
		String text = source.text;
		String value = text.substring(literal[0] + 1, literal[1] - 1);
		if (value.isEmpty() || value.contains("${")) {
			return;
		}
		int before = previousCode(source, literal[0] - 1, start);
		int after = nextCode(source, literal[1]);
		boolean joined = (before >= 0 && text.charAt(before) == '+') || (after >= 0 && text.charAt(after) == '+');
		if (joined) {
			return;
		}
		String lead = text.substring(Math.max(start, literal[0] - 40), literal[0]).replaceAll("\\s+", "");
		if (lead.endsWith("confirm(")) {
			Trace.add(trace.confirms, "\"" + cut(value.replace("\\n", " "), 80) + "\"");
			return;
		}
		if (lead.endsWith("alert(")) {
			Trace.add(trace.alerts, "\"" + cut(value.replace("\\n", " "), 80) + "\"");
			return;
		}
		if (!isAddress(value)) {
			return;
		}
		if (isPage(value) || lead.endsWith("location=") || lead.endsWith("href=") || lead.endsWith("replace(") || lead.endsWith("assign(")
				|| lead.endsWith("open(") || lead.endsWith("showModalDialog(")) {
			Trace.add(trace.pages, value);
		} else {
			Trace.add(trace.urls, value);
		}
	}

	/** 브라우저·jQuery 가 가진 함수와 문법 단어. 정의를 찾지 못했다고 적지 않는다 */
	private static boolean isBuiltIn(String name) {
		int dot = name.indexOf('.');
		String head = dot < 0 ? name : name.substring(0, dot);
		return BUILT_IN.contains(head);
	}

	/** e.preventDefault() 처럼 변수나 인자에 붙은 호출인지. 그 객체의 함수라 정의를 찾을 대상이 아닙니다. */
	private static boolean isCallOnLocal(Source source, String written) {
		int dot = written.indexOf('.');
		if (dot < 0) {
			return false;
		}
		String root = Pattern.quote(written.substring(0, dot));
		Pattern declared = Pattern.compile("(?:\\b(?:var|let|const)\\s+" + root + "(?![A-Za-z0-9_$]))"
				+ "|(?:" + NOT_AFTER_NAME + root + "\\s*=>)"
				+ "|(?:\\(\\s*(?:" + NAME + "\\s*,\\s*)*" + root + "\\s*(?:,[^()]*)?\\)\\s*(?:=>|\\{))");
		return declared.matcher(source.text).find();
	}

	private static boolean masked(List<int[]> masks, int at) {
		for (int[] mask : masks) {
			if (mask[0] <= at && at < mask[1]) {
				return true;
			}
		}
		return false;
	}

	/** 호출이 아니라 함수를 만드는 곳인지. 예: function fnSave(a) { */
	private static boolean isDeclaration(String text, int index) {
		int from = Math.max(0, index - 12);
		return text.substring(from, index).trim().endsWith("function");
	}

	static String cut(String value, int max) {
		String one = value.replaceAll("\\s+", " ").trim();
		return one.length() > max ? one.substring(0, max) + "…" : one;
	}

	// ------------------------------------------------------------------ 글자 다루기

	private static int skipSpace(String text, int from) {
		int i = from;
		while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
			i++;
		}
		return i;
	}

	private static boolean startsWithWord(String text, int at, String word) {
		int end = at + word.length();
		return text.startsWith(word, at) && (end >= text.length() || !Character.isJavaIdentifierPart(text.charAt(end)));
	}

	/** from 부터 거꾸로 찾은 첫 코드 글자(공백이 아닌)의 자리. limit 앞까지 없으면 -1 */
	private static int previousCode(Source source, int from, int limit) {
		for (int i = from; i >= limit && i >= 0; i--) {
			if (!source.nonCode.get(i) && !Character.isWhitespace(source.text.charAt(i))) {
				return i;
			}
		}
		return -1;
	}

	private static int nextCode(Source source, int from) {
		for (int i = from; i < source.text.length(); i++) {
			if (!source.nonCode.get(i) && !Character.isWhitespace(source.text.charAt(i))) {
				return i;
			}
		}
		return -1;
	}

	private static int codeIndexOf(Source source, char c, int from) {
		for (int i = from; i < source.text.length(); i++) {
			if (!source.nonCode.get(i) && source.text.charAt(i) == c) {
				return i;
			}
		}
		return -1;
	}

	/** open 자리의 여는 괄호를 닫는 괄호의 바로 다음 자리. 닫히지 않으면 -1 */
	private static int closeOf(Source source, int open, char opening, char closing) {
		int depth = 0;
		for (int i = open; i < source.text.length(); i++) {
			if (source.nonCode.get(i)) {
				continue;
			}
			char c = source.text.charAt(i);
			if (c == opening) {
				depth++;
			} else if (c == closing) {
				depth--;
				if (depth == 0) {
					return i + 1;
				}
			}
		}
		return -1;
	}

	/**
	 * <pre>
	 * 코드가 아닌 글자 자리(주석, 문자열, 정규식 글자)를 표시해 돌려줍니다. 앞에서부터 한 번만 훑습니다.
	 * 문자열 자리는 literals 에도 담습니다(주소·문구는 따옴표 글자에서만 찾는다).
	 * 정규식 글자는 / 바로 앞의 코드 글자로 가립니다(그 앞이 ( , = 같은 것이면 정규식, 이름이나 ) 면 나눗셈).
	 * 문자열과 정규식은 줄이 바뀌면 끝난 것으로 봅니다(닫히지 않은 따옴표 하나가 파일 끝까지 먹지 않게).
	 * dstone-knowledge 의 ScriptFunctions 와 같은 방식입니다.
	 * </pre>
	 */
	static BitSet nonCode(String text, List<int[]> literals) {
		BitSet mask = new BitSet(text.length());
		int length = text.length();
		char previous = 0;
		int pos = 0;
		while (pos < length) {
			char c = text.charAt(pos);
			int end = -1;
			boolean comment = false;
			if (c == '/' && pos + 1 < length && text.charAt(pos + 1) == '/') {
				end = text.indexOf('\n', pos);
				end = end < 0 ? length : end;
				comment = true;
			} else if (c == '/' && pos + 1 < length && text.charAt(pos + 1) == '*') {
				int found = text.indexOf("*/", pos + 2);
				end = found < 0 ? length : found + 2;
				comment = true;
			} else if (c == '<' && text.startsWith("<!--", pos)) {
				// 옛 화면에서 스크립트를 감싸던 HTML 주석 표시. 그 줄만 건너뛴다
				end = text.indexOf('\n', pos);
				end = end < 0 ? length : end;
				comment = true;
			} else if (c == '"' || c == '\'' || c == '`') {
				end = c == '`' ? endOfTemplate(text, pos) : endOfQuoted(text, pos, c, true);
				// 닫힌 따옴표 글자만 담는다
				if (end > pos + 1 && text.charAt(end - 1) == c) {
					literals.add(new int[] { pos, end });
				}
			} else if (c == '/' && (previous == 0 || REGEX_BEFORE.indexOf(previous) >= 0)) {
				end = endOfRegex(text, pos);
			}
			if (end < 0) {
				if (!Character.isWhitespace(c)) {
					previous = c;
				}
				pos++;
				continue;
			}
			mask.set(pos, end);
			if (!comment) {
				previous = 'a';
			}
			pos = end;
		}
		return mask;
	}

	private static int endOfQuoted(String text, int start, char quote, boolean stopAtNewline) {
		for (int i = start + 1; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '\\') {
				i++;
			} else if (c == quote) {
				return i + 1;
			} else if (c == '\n' && stopAtNewline) {
				return i;
			}
		}
		return text.length();
	}

	/** 템플릿 문자열(`…`)이 끝난 바로 다음 자리. ${…} 안에는 따옴표와 템플릿이 또 있을 수 있어 건너뛰며 읽습니다. */
	private static int endOfTemplate(String text, int start) {
		for (int i = start + 1; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '\\') {
				i++;
			} else if (c == '`') {
				return i + 1;
			} else if (c == '$' && i + 1 < text.length() && text.charAt(i + 1) == '{') {
				i = endOfInterpolation(text, i + 2) - 1;
			}
		}
		return text.length();
	}

	/** ${ 다음 자리에서 시작해, 짝이 되는 } 의 바로 다음 자리 */
	private static int endOfInterpolation(String text, int from) {
		int depth = 1;
		char previous = '{';
		int i = from;
		while (i < text.length()) {
			char c = text.charAt(i);
			int end = -1;
			if (c == '`') {
				end = endOfTemplate(text, i);
			} else if (c == '"' || c == '\'') {
				end = endOfQuoted(text, i, c, true);
			} else if (c == '/' && i + 1 < text.length() && text.charAt(i + 1) == '*') {
				int found = text.indexOf("*/", i + 2);
				end = found < 0 ? text.length() : found + 2;
			} else if (c == '/' && REGEX_BEFORE.indexOf(previous) >= 0) {
				end = endOfRegex(text, i);
			} else if (c == '{') {
				depth++;
			} else if (c == '}') {
				depth--;
				if (depth == 0) {
					return i + 1;
				}
			}
			if (end < 0) {
				if (!Character.isWhitespace(c)) {
					previous = c;
				}
				i++;
			} else {
				previous = 'a';
				i = end;
			}
		}
		return text.length();
	}

	private static int endOfRegex(String text, int start) {
		boolean inClass = false;
		for (int i = start + 1; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '\\') {
				i++;
			} else if (c == '[') {
				inClass = true;
			} else if (c == ']') {
				inClass = false;
			} else if (c == '/' && !inClass) {
				return i + 1;
			} else if (c == '\n') {
				return i;
			}
		}
		return text.length();
	}
}
