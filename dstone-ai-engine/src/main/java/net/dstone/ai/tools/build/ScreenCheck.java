package net.dstone.ai.tools.build;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import net.dstone.ai.common.consts.Constants;
import net.dstone.ai.tools.file.FileTool;

/**
 * <pre>
 * 개발 결과의 화면 파일이 프로젝트의 화면 관례를 지키는지 봅니다(StaticCheckTool.checkSources가 부릅니다).
 * 무엇을 볼지는 프로젝트 Skill 폴더의 screen-check.yml이 정합니다. 이 클래스는 앱을 모릅니다.
 *
 *   css          CSS에 정의되지 않은 클래스를 쓰는지(class="…", className = '…', classList.add('…')의 따옴표 안 글자만)
 *   external     외부 주소(http, https, //)의 스크립트·스타일·이미지를 읽는지
 *   inlineStyle  style="…"로 직접 꾸미는지
 *   forbid       파일 묶음마다 정한 금지 패턴(예: 화면 문구를 다국어 파일 밖에 적는 것)
 *
 * 원본에 이미 있던 줄은 지적하지 않습니다. 개발 결과 파일과 같은 경로의 원본 파일에 글자가 같은 줄이 있으면 건너뜁니다.
 * 원본 코드를 그대로 옮겨 온 줄까지 지적하면 고칠 수 없는 잡음이 되기 때문입니다.
 *
 * 이름은 계산하지 않습니다. ${…}, <% %>로 만든 클래스 이름은 보지 않습니다.
 * 수준은 error(problems, Workflow가 고치는 쪽으로 보냄), warn(warnings, 흐름은 막지 않음), off입니다.
 * </pre>
 */
final class ScreenCheck {

	/** Skill 폴더에서 찾는 규칙 파일 이름 */
	static final String RULE_FILE = Constants.Definition.SCREEN_CHECK_FILE;

	/** 너무 큰 파일(번들 등)은 보지 않는다 */
	private static final long MAX_FILE_BYTES = 2L * 1024 * 1024;

	/** 파일 하나에서 알리는 최대 건수 */
	private static final int MAX_PER_FILE = 10;

	private static final Pattern IDENT = Pattern.compile("-?[A-Za-z_][A-Za-z0-9_-]*");
	/** CSS의 클래스 선택자 */
	private static final Pattern CSS_CLASS = Pattern.compile("\\.(-?[A-Za-z_][A-Za-z0-9_-]*)");
	/** 스크립트 문자열 안의 클래스 선택자('.on', '#box .row' 모양) */
	private static final Pattern HOOK_CLASS = Pattern.compile("(?:^|[\\s,>+~(\\[])\\.(-?[A-Za-z_][A-Za-z0-9_-]*)");
	/** 한 줄 안의 따옴표 문자열. 긴 문자열에서 스택이 넘치지 않게 되풀이를 소유 수량자로 쓴다 */
	private static final Pattern STRING_LITERAL = Pattern.compile("'[^'\\\\\\n]*+(?:\\\\.[^'\\\\\\n]*+)*+'|\"[^\"\\\\\\n]*+(?:\\\\.[^\"\\\\\\n]*+)*+\"|`[^`]*+`");
	/** class= 또는 className= 이 시작하는 곳. 1번 묶음은 값을 여는 따옴표(JavaScript 문자열 안이면 \" 모양) */
	private static final Pattern CLASS_ATTR = Pattern.compile("(?<![\\w$.-])(?:class|className)\\s*=\\s*(\\\\?[\"'])");
	/** el.className = '…' */
	private static final Pattern CLASS_NAME_ASSIGN = Pattern.compile("\\.className\\s*=\\s*(['\"])");
	/** classList.add('a', 'b') 같은 호출. 1번 묶음은 메서드 이름, 2번은 괄호 안 */
	private static final Pattern CLASS_LIST = Pattern.compile("\\.classList\\.(add|remove|toggle|contains|replace)\\s*\\(([^)]*)\\)");
	/** 인자 하나가 통째로 따옴표 글자인 것 */
	private static final Pattern QUOTED_ARG = Pattern.compile("\\s*(['\"])([^'\"\\\\]*)\\1\\s*");
	/** 외부 주소에서 읽는 태그(<a href>는 링크라서 보지 않는다) */
	private static final Pattern EXTERNAL_TAG = Pattern.compile("(?is)<(?:script|link|img|iframe|source|video|audio)\\b[^>]*?\\b(?:src|href)\\s*=\\s*\\\\?[\"']\\s*(?:https?:)?//[^\"'\\s>]*");
	/** CSS의 외부 주소(@import, url()) */
	private static final Pattern EXTERNAL_CSS = Pattern.compile("(?i)(?:@import\\s+(?:url\\()?|url\\()\\s*[\"']?\\s*(?:https?:)?//[^\"')\\s]*");
	/** style 속성(el.style은 아니다) */
	private static final Pattern STYLE_ATTR = Pattern.compile("(?i)(?<![\\w$.-])style\\s*=\\s*\\\\?[\"']");
	private static final Pattern STYLE_BLOCK = Pattern.compile("(?is)<style\\b[^>]*>(.*?)</style>");

	private ScreenCheck() {
	}

	/* ============================== 규칙 ============================== */

	/** 규칙 파일 하나 */
	static class Rules {
		String origin;
		String cssLevel = "off";
		final List<String> cssDirs = new ArrayList<String>();
		final List<String> hookDirs = new ArrayList<String>();
		final List<Pattern> ignore = new ArrayList<Pattern>();
		String externalLevel = "off";
		String inlineStyleLevel = "off";
		final List<Forbid> forbids = new ArrayList<Forbid>();
	}

	/** forbid 항목 하나 */
	static class Forbid {
		Pattern files;
		final List<Pattern> except = new ArrayList<Pattern>();
		Pattern pattern;
		boolean skipComments;
		String level = "warn";
		String message;
	}

	/**
	 * <pre>
	 * screen-check.yml 글을 읽습니다. 모르는 키나 잘못된 값은 오타일 수 있어서 IllegalArgumentException으로 알립니다.
	 * </pre>
	 *
	 * @param text   규칙 파일 내용
	 * @param origin 알릴 때 쓸 규칙 파일 이름
	 */
	@SuppressWarnings("unchecked")
	static Rules parse(String text, String origin) {
		Object loaded = new Yaml(new SafeConstructor(new LoaderOptions())).load(text);
		Rules rules = new Rules();
		rules.origin = origin;
		if (loaded == null) {
			return rules;
		}
		if (!(loaded instanceof Map)) {
			throw new IllegalArgumentException("맨 위는 키: 값 모양이어야 합니다");
		}
		Map<String, Object> root = (Map<String, Object>) loaded;
		for (Map.Entry<String, Object> entry : root.entrySet()) {
			String key = entry.getKey();
			Object value = entry.getValue();
			if ("css".equals(key)) {
				Map<String, Object> css = asMap(value, "css");
				for (Map.Entry<String, Object> item : css.entrySet()) {
					if ("dirs".equals(item.getKey())) {
						rules.cssDirs.addAll(asStrings(item.getValue(), "css.dirs"));
					} else if ("hooks".equals(item.getKey())) {
						rules.hookDirs.addAll(asStrings(item.getValue(), "css.hooks"));
					} else if ("ignore".equals(item.getKey())) {
						List<String> globs = asStrings(item.getValue(), "css.ignore");
						for (int i = 0; i < globs.size(); i++) {
							rules.ignore.add(glob(globs.get(i)));
						}
					} else if ("level".equals(item.getKey())) {
						rules.cssLevel = level(item.getValue(), "css.level");
					} else {
						throw new IllegalArgumentException("모르는 키 css." + item.getKey());
					}
				}
				if (rules.cssDirs.isEmpty()) {
					throw new IllegalArgumentException("css.dirs가 비어 있습니다");
				}
				if (!css.containsKey("level")) {
					rules.cssLevel = "warn";
				}
			} else if ("external".equals(key)) {
				rules.externalLevel = level(value, "external");
			} else if ("inlineStyle".equals(key)) {
				rules.inlineStyleLevel = level(value, "inlineStyle");
			} else if ("forbid".equals(key)) {
				if (!(value instanceof List)) {
					throw new IllegalArgumentException("forbid는 목록이어야 합니다");
				}
				List<Object> items = (List<Object>) value;
				for (int i = 0; i < items.size(); i++) {
					rules.forbids.add(forbid(asMap(items.get(i), "forbid[" + i + "]"), "forbid[" + i + "]"));
				}
			} else {
				throw new IllegalArgumentException("모르는 키 " + key);
			}
		}
		return rules;
	}

	private static Forbid forbid(Map<String, Object> map, String where) {
		Forbid forbid = new Forbid();
		for (Map.Entry<String, Object> item : map.entrySet()) {
			String key = item.getKey();
			if ("files".equals(key)) {
				forbid.files = glob(asString(item.getValue(), where + ".files"));
			} else if ("except".equals(key)) {
				List<String> globs = asStrings(item.getValue(), where + ".except");
				for (int i = 0; i < globs.size(); i++) {
					forbid.except.add(glob(globs.get(i)));
				}
			} else if ("pattern".equals(key)) {
				try {
					forbid.pattern = Pattern.compile(asString(item.getValue(), where + ".pattern"));
				} catch (PatternSyntaxException e) {
					throw new IllegalArgumentException(where + ".pattern 정규식 오류: " + e.getDescription());
				}
			} else if ("skipComments".equals(key)) {
				forbid.skipComments = Boolean.TRUE.equals(item.getValue());
			} else if ("level".equals(key)) {
				forbid.level = level(item.getValue(), where + ".level");
			} else if ("message".equals(key)) {
				forbid.message = asString(item.getValue(), where + ".message");
			} else {
				throw new IllegalArgumentException("모르는 키 " + where + "." + key);
			}
		}
		if (forbid.files == null || forbid.pattern == null || forbid.message == null) {
			throw new IllegalArgumentException(where + "에는 files, pattern, message가 있어야 합니다");
		}
		return forbid;
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> asMap(Object value, String where) {
		if (!(value instanceof Map)) {
			throw new IllegalArgumentException(where + "는 키: 값 모양이어야 합니다");
		}
		return (Map<String, Object>) value;
	}

	private static String asString(Object value, String where) {
		if (value == null || value instanceof Map || value instanceof List) {
			throw new IllegalArgumentException(where + "는 글자여야 합니다");
		}
		return String.valueOf(value);
	}

	private static List<String> asStrings(Object value, String where) {
		List<String> result = new ArrayList<String>();
		if (value instanceof List) {
			List<?> list = (List<?>) value;
			for (int i = 0; i < list.size(); i++) {
				result.add(asString(list.get(i), where));
			}
		} else {
			result.add(asString(value, where));
		}
		return result;
	}

	private static String level(Object value, String where) {
		String level = asString(value, where).trim().toLowerCase(Locale.ROOT);
		if (!"error".equals(level) && !"warn".equals(level) && !"off".equals(level)) {
			throw new IllegalArgumentException(where + "는 error, warn, off 가운데 하나여야 합니다: " + value);
		}
		return level;
	}

	/** 경로 glob(** 는 폴더를 건너뜀, * 는 한 폴더 안)을 정규식으로 바꾼다. 경로가 아닌 이름에도 쓴다 */
	static Pattern glob(String glob) {
		StringBuilder sb = new StringBuilder();
		String g = glob.trim().replace('\\', '/');
		for (int i = 0; i < g.length(); i++) {
			char c = g.charAt(i);
			if (c == '*') {
				if (i + 1 < g.length() && g.charAt(i + 1) == '*') {
					sb.append(".*");
					i++;
					if (i + 1 < g.length() && g.charAt(i + 1) == '/') {
						i++;
					}
				} else {
					sb.append("[^/]*");
				}
			} else if (c == '?') {
				sb.append("[^/]");
			} else {
				sb.append(Pattern.quote(String.valueOf(c)));
			}
		}
		return Pattern.compile(sb.toString());
	}

	/* ============================== 검사 ============================== */

	/**
	 * <pre>
	 * 규칙 파일 하나로 개발 결과 폴더의 화면 파일을 봅니다.
	 * </pre>
	 *
	 * @param rules   규칙
	 * @param overlay 개발 결과 폴더(원본 루트 기준 같은 경로)
	 * @param source  원본 소스 루트. null이면 CSS 정의와 원본 줄 비교를 개발 결과 폴더에서만 한다
	 * @param files   개발 결과 폴더의 파일 전체
	 * @param report  결과를 쌓을 곳
	 */
	static void run(Rules rules, File overlay, File source, List<File> files, StaticCheckTool.Report report) {
		Set<String> defined = null;
		if (!"off".equals(rules.cssLevel)) {
			if (source == null) {
				report.skipped.add("CSS 클래스 확인(" + rules.origin + "): 원본 소스 경로가 없음");
			} else {
				defined = definedClasses(rules, overlay, source, files);
			}
		}
		for (int i = 0; i < files.size(); i++) {
			File file = files.get(i);
			String lower = file.getName().toLowerCase(Locale.ROOT);
			boolean markup = lower.endsWith(".jsp") || lower.endsWith(".jspf") || lower.endsWith(".tag") || lower.endsWith(".html") || lower.endsWith(".htm");
			boolean script = lower.endsWith(".js");
			boolean css = lower.endsWith(".css");
			if (!markup && !script && !css) {
				continue;
			}
			if (file.length() > MAX_FILE_BYTES) {
				report.skipped.add(StaticCheckTool.relativePath(overlay, file) + "의 화면 관례(파일이 큼)");
				continue;
			}
			String text = FileTool.readText(file);
			if (text == null) {
				continue;
			}
			text = text.replace("\r\n", "\n");
			String name = StaticCheckTool.relativePath(overlay, file);
			FileFindings findings = new FileFindings(name, text, originalLines(source, name));
			if (!css) {
				String code = markup ? blankMarkupComments(text) : blankScriptComments(text);
				if (defined != null) {
					checkClasses(rules, code, defined, findings);
				}
				if (!"off".equals(rules.externalLevel)) {
					findAll(EXTERNAL_TAG, code, rules.externalLevel, "외부 주소의 자원을 읽음(폐쇄망에서는 열리지 않는다. 파일로 두고 읽는다)", findings);
				}
				if (!"off".equals(rules.inlineStyleLevel)) {
					findAll(STYLE_ATTR, code, rules.inlineStyleLevel, "style 속성으로 직접 꾸밈(공통 CSS의 클래스를 쓰거나 CSS 파일에 클래스를 더한다)", findings);
				}
			}
			if (!"off".equals(rules.externalLevel) && (css || markup)) {
				String code = css ? blankCssComments(text) : blankMarkupComments(text);
				findAll(EXTERNAL_CSS, code, rules.externalLevel, "CSS가 외부 주소를 읽음(폐쇄망에서는 열리지 않는다)", findings);
			}
			for (int f = 0; f < rules.forbids.size(); f++) {
				Forbid forbid = rules.forbids.get(f);
				if (!applies(forbid, name)) {
					continue;
				}
				String code = text;
				if (forbid.skipComments) {
					code = css ? blankCssComments(text) : markup ? blankMarkupComments(text) : blankScriptComments(text);
				}
				findAll(forbid.pattern, code, forbid.level, forbid.message, findings);
			}
			findings.flush(report);
		}
	}

	private static boolean applies(Forbid forbid, String name) {
		if (!forbid.files.matcher(name).matches()) {
			return false;
		}
		for (int i = 0; i < forbid.except.size(); i++) {
			if (forbid.except.get(i).matcher(name).matches()) {
				return false;
			}
		}
		return true;
	}

	/** 패턴이 걸린 줄마다 한 건씩 */
	private static void findAll(Pattern pattern, String code, String level, String message, FileFindings findings) {
		Matcher m = pattern.matcher(code);
		while (m.find()) {
			String hit = m.group().trim();
			if (hit.length() > 60) {
				hit = hit.substring(0, 60) + "…";
			}
			findings.add(m.start(), level, message, hit.isEmpty() ? "" : ": " + hit.replace('\n', ' '));
			if (m.end() == m.start()) {
				if (m.end() >= code.length()) {
					break;
				}
				m.region(m.end() + 1, code.length());
			}
		}
	}

	/** 화면 파일에서 쓴 클래스 가운데 정의되지 않은 것을 줄마다 모아 알린다 */
	private static void checkClasses(Rules rules, String code, Set<String> defined, FileFindings findings) {
		Set<String> local = new HashSet<String>(defined);
		Matcher style = STYLE_BLOCK.matcher(code);
		while (style.find()) {
			addCssClasses(style.group(1), local);
		}
		Map<Integer, Set<String>> missing = new LinkedHashMap<Integer, Set<String>>();
		// class="…", className="…"
		Matcher attr = CLASS_ATTR.matcher(code);
		while (attr.find()) {
			String quote = attr.group(1);
			int start = attr.end();
			int end = valueEnd(code, start, quote);
			if (end < 0) {
				continue;
			}
			collectMissing(blankTemplates(code.substring(start, end)), start, rules, local, missing);
		}
		Matcher assign = CLASS_NAME_ASSIGN.matcher(code);
		while (assign.find()) {
			int start = assign.end();
			int end = code.indexOf(assign.group(1), start);
			if (end > start) {
				collectMissing(code.substring(start, end), start, rules, local, missing);
			}
		}
		// classList.add('a', 'b'). toggle과 contains는 첫 인자만 클래스다(둘째는 조건)
		Matcher list = CLASS_LIST.matcher(code);
		while (list.find()) {
			boolean firstOnly = "toggle".equals(list.group(1)) || "contains".equals(list.group(1));
			String[] args = list.group(2).split(",");
			for (int a = 0; a < args.length && (a == 0 || !firstOnly); a++) {
				Matcher q = QUOTED_ARG.matcher(args[a]);
				if (q.matches()) {
					collectMissing(q.group(2), list.start(2), rules, local, missing);
				}
			}
		}
		for (Map.Entry<Integer, Set<String>> entry : missing.entrySet()) {
			findings.add(entry.getKey().intValue(), rules.cssLevel, "CSS에 정의되지 않은 클래스: " + String.join(", ", entry.getValue())
				+ " (정의를 찾은 곳: " + String.join(", ", rules.cssDirs) + ")", "");
		}
	}

	/** 값을 빈칸으로 나눠, 이름 모양인 것 가운데 정의되지 않은 것을 모은다. 같은 줄의 것은 한 건으로 묶으려고 줄 첫 위치를 키로 쓴다 */
	private static void collectMissing(String value, int at, Rules rules, Set<String> defined, Map<Integer, Set<String>> missing) {
		String[] tokens = value.trim().split("\\s+");
		for (int i = 0; i < tokens.length; i++) {
			String token = tokens[i];
			if (token.isEmpty() || !IDENT.matcher(token).matches() || defined.contains(token) || ignored(rules, token)) {
				continue;
			}
			Integer key = Integer.valueOf(at);
			Set<String> set = missing.get(key);
			if (set == null) {
				set = new TreeSet<String>();
				missing.put(key, set);
			}
			set.add(token);
		}
	}

	private static boolean ignored(Rules rules, String name) {
		for (int i = 0; i < rules.ignore.size(); i++) {
			if (rules.ignore.get(i).matcher(name).matches()) {
				return true;
			}
		}
		return false;
	}

	/**
	 * <pre>
	 * 속성 값이 끝나는 따옴표 위치. ${…}와 <% %> 안의 따옴표는 건너뜁니다.
	 * quote가 \" 모양이면(JavaScript 문자열 안의 마크업) \"를 찾습니다.
	 * </pre>
	 */
	private static int valueEnd(String code, int from, String quote) {
		int i = from;
		while (i < code.length()) {
			char c = code.charAt(i);
			if (c == '\n') {
				return -1;
			}
			if (c == '$' && i + 1 < code.length() && code.charAt(i + 1) == '{') {
				i = closeBrace(code, i + 1);
				if (i < 0) {
					return -1;
				}
				continue;
			}
			if (c == '<' && i + 1 < code.length() && code.charAt(i + 1) == '%') {
				int close = code.indexOf("%>", i + 2);
				if (close < 0) {
					return -1;
				}
				i = close + 2;
				continue;
			}
			if (code.startsWith(quote, i)) {
				return i;
			}
			i++;
		}
		return -1;
	}

	/** { 위치에서 짝이 맞는 } 다음 위치 */
	private static int closeBrace(String code, int open) {
		int depth = 0;
		for (int i = open; i < code.length(); i++) {
			char c = code.charAt(i);
			if (c == '{') {
				depth++;
			} else if (c == '}') {
				depth--;
				if (depth == 0) {
					return i + 1;
				}
			}
		}
		return -1;
	}

	/** ${…}, <% %>, #{…}를 빈칸으로(계산으로 만든 이름은 보지 않는다) */
	private static String blankTemplates(String value) {
		StringBuilder sb = new StringBuilder(value);
		int i = 0;
		while (i < sb.length()) {
			char c = sb.charAt(i);
			int end = -1;
			if ((c == '$' || c == '#') && i + 1 < sb.length() && sb.charAt(i + 1) == '{') {
				end = closeBrace(sb.toString(), i + 1);
			} else if (c == '<' && i + 1 < sb.length() && sb.charAt(i + 1) == '%') {
				int close = sb.indexOf("%>", i + 2);
				end = close < 0 ? -1 : close + 2;
			}
			if (end > i) {
				for (int k = i; k < end; k++) {
					sb.setCharAt(k, ' ');
				}
				i = end;
			} else {
				i++;
			}
		}
		return sb.toString();
	}

	/* ============================== 정의된 클래스 ============================== */

	/**
	 * <pre>
	 * 정의된 것으로 보는 클래스 이름:
	 *   css.dirs 아래 .css 파일(원본과 개발 결과)의 클래스 선택자
	 *   css.hooks 아래 .js 파일(원본과 개발 결과)과 개발 결과의 화면 파일이 문자열 안에서 선택자로 찾는 클래스('.on', '#box .row')
	 *     스크립트가 요소를 찾으려고 붙이는 이름은 CSS에 없어도 된다
	 * </pre>
	 */
	static Set<String> definedClasses(Rules rules, File overlay, File source, List<File> files) {
		Set<String> defined = new HashSet<String>();
		List<File> cssFiles = new ArrayList<File>();
		List<File> hookFiles = new ArrayList<File>();
		for (int i = 0; i < rules.cssDirs.size(); i++) {
			collectByExtension(new File(source, rules.cssDirs.get(i)), ".css", cssFiles);
			collectByExtension(new File(overlay, rules.cssDirs.get(i)), ".css", cssFiles);
		}
		for (int i = 0; i < rules.hookDirs.size(); i++) {
			collectByExtension(new File(source, rules.hookDirs.get(i)), ".js", hookFiles);
			collectByExtension(new File(overlay, rules.hookDirs.get(i)), ".js", hookFiles);
		}
		for (int i = 0; i < files.size(); i++) {
			String lower = files.get(i).getName().toLowerCase(Locale.ROOT);
			if (lower.endsWith(".js") || lower.endsWith(".jsp") || lower.endsWith(".jspf") || lower.endsWith(".tag") || lower.endsWith(".html") || lower.endsWith(".htm")) {
				hookFiles.add(files.get(i));
			}
		}
		for (int i = 0; i < cssFiles.size(); i++) {
			String text = FileTool.readText(cssFiles.get(i));
			if (text != null) {
				addCssClasses(text, defined);
			}
		}
		for (int i = 0; i < hookFiles.size(); i++) {
			if (hookFiles.get(i).length() > MAX_FILE_BYTES) {
				continue;
			}
			String text = FileTool.readText(hookFiles.get(i));
			if (text != null) {
				addHookClasses(text, defined);
			}
		}
		return defined;
	}

	/** CSS 글의 클래스 선택자. 주석, url(…), 따옴표 안은 뺀다 */
	static void addCssClasses(String css, Set<String> into) {
		String code = blankCssComments(css).replaceAll("(?i)url\\([^)]*\\)", " ").replaceAll("\"[^\"\\n]*\"|'[^'\\n]*'", " ");
		Matcher m = CSS_CLASS.matcher(code);
		while (m.find()) {
			into.add(m.group(1));
		}
	}

	/** 스크립트 문자열 안의 클래스 선택자 */
	static void addHookClasses(String text, Set<String> into) {
		Matcher literal = STRING_LITERAL.matcher(text);
		while (literal.find()) {
			String value = literal.group();
			value = value.substring(1, value.length() - 1);
			Matcher m = HOOK_CLASS.matcher(value);
			while (m.find()) {
				into.add(m.group(1));
			}
		}
	}

	private static void collectByExtension(File dir, String extension, List<File> into) {
		File[] children = dir.listFiles();
		if (children == null) {
			return;
		}
		for (int i = 0; i < children.length; i++) {
			if (children[i].isDirectory()) {
				collectByExtension(children[i], extension, into);
			} else if (children[i].getName().toLowerCase(Locale.ROOT).endsWith(extension)) {
				into.add(children[i]);
			}
		}
	}

	/* ============================== 원본 줄 ============================== */

	/** 같은 경로의 원본 파일에 있는 줄(앞뒤 빈칸을 뺀 글자). 원본이 없으면 빈 집합 */
	private static Set<String> originalLines(File source, String name) {
		if (source == null) {
			return Collections.emptySet();
		}
		File original = new File(source, name);
		if (!original.isFile() || original.length() > MAX_FILE_BYTES) {
			return Collections.emptySet();
		}
		String text = FileTool.readText(original);
		if (text == null) {
			return Collections.emptySet();
		}
		Set<String> lines = new HashSet<String>();
		String[] split = text.replace("\r\n", "\n").split("\n");
		for (int i = 0; i < split.length; i++) {
			String line = split[i].trim();
			if (!line.isEmpty()) {
				lines.add(line);
			}
		}
		return lines;
	}

	/** 지적 하나 */
	private static class Finding {
		final int line;
		final String level;
		final String message;

		Finding(int line, String level, String message) {
			this.line = line;
			this.level = level;
			this.message = message;
		}
	}

	/** 파일 하나의 지적. 같은 줄·같은 종류는 처음 것 한 번만, 원본에 있던 줄은 빼고, 줄 순서로, 파일마다 상한까지 */
	private static class FileFindings {
		private final String name;
		private final String text;
		private final int[] lineStarts;
		private final Set<String> original;
		private final Map<String, Finding> items = new LinkedHashMap<String, Finding>();

		FileFindings(String name, String text, Set<String> original) {
			this.name = name;
			this.text = text;
			this.original = original;
			List<Integer> starts = new ArrayList<Integer>();
			starts.add(Integer.valueOf(0));
			for (int i = 0; i < text.length(); i++) {
				if (text.charAt(i) == '\n') {
					starts.add(Integer.valueOf(i + 1));
				}
			}
			this.lineStarts = new int[starts.size()];
			for (int i = 0; i < starts.size(); i++) {
				this.lineStarts[i] = starts.get(i).intValue();
			}
		}

		/**
		 * @param index   걸린 위치
		 * @param level   error 또는 warn
		 * @param kind    지적의 종류(같은 줄에서 같은 종류는 한 번만 알린다)
		 * @param detail  처음 걸린 것의 글자(종류 뒤에 붙인다)
		 */
		void add(int index, String level, String kind, String detail) {
			int line = this.lineAt(index);
			if (this.original.contains(this.lineText(line).trim())) {
				return;
			}
			String key = line + "|" + kind;
			if (!this.items.containsKey(key)) {
				this.items.put(key, new Finding(line, level, kind + detail));
			}
		}

		void flush(StaticCheckTool.Report report) {
			List<Finding> sorted = new ArrayList<Finding>(this.items.values());
			sorted.sort(new Comparator<Finding>() {
				@Override
				public int compare(Finding a, Finding b) {
					return Integer.compare(a.line, b.line);
				}
			});
			for (int i = 0; i < sorted.size(); i++) {
				if (i >= MAX_PER_FILE) {
					report.skipped.add(this.name + "의 화면 관례 지적 " + (sorted.size() - MAX_PER_FILE) + "건(파일마다 " + MAX_PER_FILE + "건까지 알림)");
					break;
				}
				Finding finding = sorted.get(i);
				if ("error".equals(finding.level)) {
					report.add(this.name, finding.line, finding.message);
				} else {
					report.warn(this.name, finding.line, finding.message);
				}
			}
		}

		private int lineAt(int index) {
			int low = 0;
			int high = this.lineStarts.length - 1;
			while (low < high) {
				int mid = (low + high + 1) / 2;
				if (this.lineStarts[mid] <= index) {
					low = mid;
				} else {
					high = mid - 1;
				}
			}
			return low + 1;
		}

		private String lineText(int line) {
			int start = this.lineStarts[line - 1];
			int end = line < this.lineStarts.length ? this.lineStarts[line] - 1 : this.text.length();
			return this.text.substring(start, Math.max(start, end));
		}
	}

	/* ============================== 주석 지우기 ============================== */

	/** 같은 길이의 빈칸으로 바꾼다(줄바꿈은 남겨 줄 번호를 지킨다) */
	private static void blankRange(StringBuilder sb, int start, int end) {
		for (int i = start; i < end && i < sb.length(); i++) {
			if (sb.charAt(i) != '\n') {
				sb.setCharAt(i, ' ');
			}
		}
	}

	private static String blankBetween(String text, String open, String close) {
		StringBuilder sb = new StringBuilder(text);
		int from = 0;
		while (true) {
			int start = sb.indexOf(open, from);
			if (start < 0) {
				break;
			}
			int end = sb.indexOf(close, start + open.length());
			int stop = end < 0 ? sb.length() : end + close.length();
			blankRange(sb, start, stop);
			from = stop;
		}
		return sb.toString();
	}

	/** HTML·JSP 주석(<!-- -->, <%-- --%>) */
	static String blankMarkupComments(String text) {
		return blankBetween(blankBetween(text, "<%--", "--%>"), "<!--", "-->");
	}

	static String blankCssComments(String text) {
		return blankBetween(text, "/*", "*/");
	}

	/**
	 * <pre>
	 * JavaScript 주석(/* *\/, //). 따옴표 안의 // 는 주석이 아닙니다.
	 * 정규식 리터럴은 구별하지 않습니다(그 안의 // 는 드물고, 이 결과는 패턴 찾기에만 쓴다).
	 * </pre>
	 */
	static String blankScriptComments(String text) {
		StringBuilder sb = new StringBuilder(text);
		char quote = 0;
		int i = 0;
		while (i < sb.length()) {
			char c = sb.charAt(i);
			if (quote != 0) {
				if (c == '\\') {
					i += 2;
					continue;
				}
				if (c == quote || (c == '\n' && quote != '`')) {
					quote = 0;
				}
				i++;
				continue;
			}
			if (c == '\'' || c == '"' || c == '`') {
				quote = c;
				i++;
				continue;
			}
			if (c == '/' && i + 1 < sb.length() && sb.charAt(i + 1) == '*') {
				int end = sb.indexOf("*/", i + 2);
				int stop = end < 0 ? sb.length() : end + 2;
				blankRange(sb, i, stop);
				i = stop;
				continue;
			}
			if (c == '/' && i + 1 < sb.length() && sb.charAt(i + 1) == '/') {
				int end = sb.indexOf("\n", i);
				int stop = end < 0 ? sb.length() : end;
				blankRange(sb, i, stop);
				i = stop;
				continue;
			}
			i++;
		}
		return sb.toString();
	}
}
