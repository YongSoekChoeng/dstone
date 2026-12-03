package net.dstone.ai.common.webpage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.jsoup.nodes.Attribute;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

/**
 * <pre>
 * 화면(HTML) 한 장을 읽어 사람이 요청서에 옮길 만한 모양으로 요약합니다.
 * 스크립트는 실행하지 않습니다. 함수와 이벤트 연결은 ScriptIndex 가 글자로 읽은 것을 씁니다.
 *
 * 요약에 담는 것
 *   제목       &lt;title&gt;, h1~h3
 *   화면을 열 때  body onload, $(function(){…}), window.onload 가 하는 일
 *   입력       입력 칸의 이름표(label, 앞 칸의 th), name, 종류, 필수, 선택지
 *   숨은 값     hidden 칸에 글자로 적힌 값
 *   동작       버튼·링크·입력 칸에 단 이벤트 → 부르는 함수 → 서버 주소, 이동 화면, 확인·알림 문구, 폼 제출
 *   폼, 표 머리글, 링크
 * </pre>
 */
public class HtmlScreenReader {

	private static final int MAX_INPUTS = 40;
	private static final int MAX_ACTIONS = 40;
	private static final int MAX_TABLES = 5;
	private static final int MAX_COLUMNS = 15;
	private static final int MAX_LINKS = 15;
	private static final int MAX_HIDDEN = 10;
	private static final int MAX_OPTIONS = 8;
	/** 한 selector 가 이보다 많은 요소를 고르면 요소마다 쓰지 않고 한 줄로 씁니다 */
	private static final int MANY_ELEMENTS = 5;
	/** 입력 목록에서 라디오·체크박스 묶음의 자리를 표시하는 앞글자 */
	private static final String GROUP_MARK = "\u0000";

	/**
	 * 화면 한 장의 요약
	 *
	 * @param path    화면 경로(묶음 안의 경로나 파일 이름)
	 * @param doc     jsoup 으로 읽은 화면
	 * @param scripts 이 화면이 쓰는 스크립트(화면 안의 것 + 불러오는 파일)
	 * @param notes   스크립트를 읽은 결과처럼 제목 아래 덧붙일 줄
	 */
	public String summarize(String path, Document doc, ScriptIndex scripts, List<String> notes) {
		List<String> lines = new ArrayList<String>();
		lines.add(this.headline(path, doc));
		for (String note : notes) {
			lines.add(note);
		}
		Map<String, String> forms = this.forms(doc);

		this.loadLine(doc, scripts, forms, lines);
		this.inputLines(doc, lines);
		this.hiddenLine(doc, lines);
		Set<Element> acting = this.actionLines(doc, scripts, forms, lines);
		this.formLines(doc, lines);
		this.tableLines(doc, lines);
		this.linkLine(doc, acting, lines);
		return String.join("\n", lines);
	}

	// ------------------------------------------------------------------ 줄 만들기

	private String headline(String path, Document doc) {
		Set<String> titles = new LinkedHashSet<String>();
		String title = clean(doc.title(), 60);
		if (!title.isEmpty()) {
			titles.add(title);
		}
		for (Element heading : doc.select("h1, h2, h3")) {
			String text = clean(heading.text(), 60);
			if (!text.isEmpty() && titles.size() < 4) {
				titles.add(text);
			}
		}
		return "[" + path + "]" + (titles.isEmpty() ? "" : " " + String.join(" / ", titles));
	}

	private void loadLine(Document doc, ScriptIndex scripts, Map<String, String> forms, List<String> lines) {
		List<String> parts = new ArrayList<String>();
		Element body = doc.body();
		if (body != null && body.hasAttr("onload")) {
			parts.add(describe(scripts.traceCode(body.attr("onload")), forms));
		}
		for (ScriptIndex.Binding binding : scripts.getBindings()) {
			if (ScriptIndex.LOAD.equals(binding.getSelector())) {
				ScriptIndex.Trace trace = scripts.traceBinding(binding);
				if (!trace.isEmpty()) {
					parts.add(describe(trace, forms));
				}
			}
		}
		if (!parts.isEmpty()) {
			lines.add("화면을 열 때: " + String.join(" / ", parts));
		}
	}

	private void inputLines(Document doc, List<String> lines) {
		List<String> inputs = new ArrayList<String>();
		Map<String, List<String>> groups = new LinkedHashMap<String, List<String>>();
		Map<String, Element> groupFirst = new LinkedHashMap<String, Element>();
		for (Element e : doc.select("input, select, textarea")) {
			String type = typeOf(e);
			if (isButton(e) || "hidden".equals(type)) {
				continue;
			}
			String name = e.hasAttr("name") ? e.attr("name") : e.id();
			if (("radio".equals(type) || "checkbox".equals(type)) && !name.isEmpty()) {
				// 같은 이름의 라디오·체크박스는 한 칸으로 묶는다
				List<String> options = groups.get(name);
				if (options == null) {
					options = new ArrayList<String>();
					groups.put(name, options);
					groupFirst.put(name, e);
					// 자리만 잡아 두고, 선택지를 다 모은 뒤 글을 만든다
					inputs.add(GROUP_MARK + name);
				}
				String option = clean(ownLabel(e), 20);
				if (!option.isEmpty() && options.size() < MAX_OPTIONS) {
					options.add(option);
				}
				continue;
			}
			inputs.add(this.inputText(e, type, name, null));
		}
		if (inputs.isEmpty()) {
			return;
		}
		lines.add("입력:");
		int shown = 0;
		for (String input : inputs) {
			if (shown >= MAX_INPUTS) {
				lines.add("- …입력 칸 " + (inputs.size() - shown) + "개 더");
				break;
			}
			if (input.startsWith(GROUP_MARK)) {
				String name = input.substring(1);
				Element e = groupFirst.get(name);
				input = this.inputText(e, typeOf(e), name, groups.get(name));
			}
			lines.add(input);
			shown++;
		}
	}

	private String inputText(Element e, String type, String name, List<String> options) {
		String label = clean(groupLabel(e, options != null), 40);
		List<String> facts = new ArrayList<String>();
		if (!name.isEmpty()) {
			facts.add(name);
		}
		facts.add(koreanType(e, type));
		if (e.hasAttr("required")) {
			facts.add("필수");
		}
		if (e.hasAttr("readonly") || e.hasAttr("disabled")) {
			facts.add("바꿀 수 없음");
		}
		if (e.hasAttr("maxlength")) {
			facts.add("최대 " + clean(e.attr("maxlength"), 6) + "자");
		}
		List<String> choices = options;
		if ("select".equals(e.normalName())) {
			choices = new ArrayList<String>();
			Elements all = e.select("option");
			for (Element option : all) {
				String text = clean(option.text(), 20);
				if (!text.isEmpty() && choices.size() < MAX_OPTIONS) {
					choices.add(text);
				}
			}
			if (all.size() > MAX_OPTIONS) {
				choices.add("…");
			}
		}
		if (choices != null && !choices.isEmpty()) {
			facts.add("선택: " + String.join("/", choices));
		}
		String head = label.isEmpty() ? (name.isEmpty() ? "(이름 없는 칸)" : name) : label;
		if (head.equals(name)) {
			facts.remove(name);
		}
		return "- " + head + " (" + String.join(", ", facts) + ")";
	}

	private void hiddenLine(Document doc, List<String> lines) {
		List<String> values = new ArrayList<String>();
		for (Element e : doc.select("input[type=hidden]")) {
			String name = e.hasAttr("name") ? e.attr("name") : e.id();
			String value = e.attr("value");
			if (name.isEmpty() || value.isEmpty() || value.contains("${") || value.contains("<%") || values.size() >= MAX_HIDDEN) {
				continue;
			}
			values.add(name + "=" + clean(value, 40));
		}
		if (!values.isEmpty()) {
			lines.add("숨은 값: " + String.join(", ", values));
		}
	}

	/** 동작 줄을 씁니다. 동작을 단 요소를 돌려줍니다(링크 줄에서 뺀다). */
	private Set<Element> actionLines(Document doc, ScriptIndex scripts, Map<String, String> forms, List<String> lines) {
		// 스크립트의 이벤트 연결을 요소에 나눠 단다
		Map<Element, List<ScriptIndex.Binding>> bound = new IdentityHashMap<Element, List<ScriptIndex.Binding>>();
		List<ScriptIndex.Binding> loose = new ArrayList<ScriptIndex.Binding>();
		for (ScriptIndex.Binding binding : scripts.getBindings()) {
			if (ScriptIndex.LOAD.equals(binding.getSelector())) {
				continue;
			}
			Elements found = select(doc, binding.getSelector());
			if (found.isEmpty() || found.size() > MANY_ELEMENTS) {
				loose.add(binding);
				continue;
			}
			for (Element e : found) {
				List<ScriptIndex.Binding> list = bound.get(e);
				if (list == null) {
					list = new ArrayList<ScriptIndex.Binding>();
					bound.put(e, list);
				}
				list.add(binding);
			}
		}

		List<String> actions = new ArrayList<String>();
		Set<Element> acting = Collections.newSetFromMap(new IdentityHashMap<Element, Boolean>());
		for (Element e : doc.body() == null ? doc.getAllElements() : doc.body().getAllElements()) {
			boolean any = false;
			for (Attribute attribute : e.attributes()) {
				String key = attribute.getKey().toLowerCase(Locale.ROOT);
				if (key.length() > 2 && key.startsWith("on") && !"onload".equals(key)) {
					actions.add("- " + this.target(e) + " " + koreanEvent(key.substring(2)) + " " + describe(scripts.traceCode(attribute.getValue()), forms));
					any = true;
				}
			}
			String href = e.attr("href").trim();
			if ("a".equals(e.normalName()) && href.regionMatches(true, 0, "javascript:", 0, 11)) {
				String code = href.substring(11);
				if (!code.isBlank() && !code.trim().startsWith("void")) {
					actions.add("- " + this.target(e) + " 클릭 " + describe(scripts.traceCode(code), forms));
					any = true;
				}
			}
			List<ScriptIndex.Binding> list = bound.get(e);
			if (list != null) {
				for (ScriptIndex.Binding binding : list) {
					actions.add("- " + this.target(e) + " " + koreanEvent(binding.getEvent()) + " " + describe(scripts.traceBinding(binding), forms));
				}
				any = true;
			}
			if (!any && isButton(e)) {
				Element form = e.closest("form");
				String type = typeOf(e);
				if (form != null && ("submit".equals(type) || ("button".equals(e.normalName()) && !e.hasAttr("type")))) {
					String name = formName(form);
					actions.add("- " + this.target(e) + " 클릭 → 폼 제출 " + name + formAction(forms, name));
				} else {
					actions.add("- " + this.target(e) + " (연결된 동작을 찾지 못함)");
				}
				any = true;
			}
			if (any) {
				acting.add(e);
			}
		}
		for (ScriptIndex.Binding binding : loose) {
			actions.add("- " + binding.getSelector() + " " + koreanEvent(binding.getEvent()) + " " + describe(scripts.traceBinding(binding), forms));
		}

		if (!actions.isEmpty()) {
			lines.add("동작:");
			for (int i = 0; i < actions.size(); i++) {
				if (i >= MAX_ACTIONS) {
					lines.add("- …동작 " + (actions.size() - i) + "개 더");
					break;
				}
				lines.add(actions.get(i));
			}
		}
		return acting;
	}

	private void formLines(Document doc, List<String> lines) {
		List<String> forms = new ArrayList<String>();
		for (Element form : doc.select("form")) {
			String name = formName(form);
			String action = cleanAction(form.attr("action"));
			if (name.isEmpty() && action.isEmpty()) {
				continue;
			}
			String method = form.hasAttr("method") ? form.attr("method").toUpperCase(Locale.ROOT) : "GET";
			forms.add("- " + (name.isEmpty() ? "(이름 없는 폼)" : name) + (action.isEmpty() ? "" : " → " + method + " " + action));
		}
		if (!forms.isEmpty()) {
			lines.add("폼:");
			lines.addAll(forms);
		}
	}

	private void tableLines(Document doc, List<String> lines) {
		List<String> tables = new ArrayList<String>();
		for (Element table : doc.select("table")) {
			if (tables.size() >= MAX_TABLES) {
				break;
			}
			Elements heads = table.select("> thead th, > thead td");
			if (heads.isEmpty()) {
				Element firstRow = table.selectFirst("tr");
				// 첫 줄이 모두 th 이고 입력 칸이 없는 표만 목록 표로 본다(th 를 이름표로 쓰는 입력 폼은 뺀다)
				if (firstRow != null && firstRow.select("> td").isEmpty() && firstRow.select("> th").size() >= 2 && table.select("input, select, textarea").isEmpty()) {
					heads = firstRow.select("> th");
				}
			}
			List<String> names = new ArrayList<String>();
			for (Element head : heads) {
				String text = clean(head.text(), 20);
				if (!text.isEmpty() && names.size() < MAX_COLUMNS) {
					names.add(text);
				}
			}
			if (names.size() >= 2) {
				String caption = table.selectFirst("caption") == null ? "" : clean(table.selectFirst("caption").text(), 30) + ": ";
				tables.add("- " + caption + String.join(" | ", names) + (heads.size() > MAX_COLUMNS ? " | …" : ""));
			}
		}
		if (!tables.isEmpty()) {
			lines.add("표:");
			lines.addAll(tables);
		}
	}

	private void linkLine(Document doc, Set<Element> acting, List<String> lines) {
		List<String> links = new ArrayList<String>();
		for (Element a : doc.select("a[href]")) {
			if (acting.contains(a)) {
				continue;
			}
			String href = a.attr("href").trim();
			if (!ScriptIndex.isAddress(href) || links.size() >= MAX_LINKS) {
				continue;
			}
			String text = clean(a.text(), 20);
			links.add((text.isEmpty() ? "" : text + " → ") + href);
		}
		if (!links.isEmpty()) {
			lines.add("링크: " + String.join(", ", links));
		}
	}

	// ------------------------------------------------------------------ 설명 글

	/** trace 를 한 줄 설명으로 씁니다 */
	static String describe(ScriptIndex.Trace trace, Map<String, String> forms) {
		if (trace.isEmpty()) {
			return "(하는 일을 찾지 못함)";
		}
		List<String> parts = new ArrayList<String>();
		if (!trace.direct.isEmpty()) {
			parts.add("→ " + String.join(", ", trace.direct));
		}
		if (!trace.deeper.isEmpty()) {
			parts.add("부름 " + String.join(", ", trace.deeper));
		}
		if (!trace.urls.isEmpty()) {
			parts.add("주소 " + String.join(", ", trace.urls));
		}
		if (!trace.pages.isEmpty()) {
			parts.add("화면 이동 " + String.join(", ", trace.pages));
		}
		if (!trace.submits.isEmpty()) {
			List<String> submits = new ArrayList<String>();
			for (String name : trace.submits) {
				submits.add(name + formAction(forms, name));
			}
			parts.add("폼 제출 " + String.join(", ", submits));
		}
		if (!trace.confirms.isEmpty()) {
			parts.add("확인 " + String.join(", ", trace.confirms));
		}
		if (!trace.alerts.isEmpty()) {
			parts.add("알림 " + String.join(", ", trace.alerts));
		}
		if (!trace.missing.isEmpty()) {
			parts.add("정의를 찾지 못한 함수 " + String.join(", ", trace.missing));
		}
		String text = String.join(" · ", parts);
		return trace.direct.isEmpty() ? "→ " + text : text;
	}

	private static String formAction(Map<String, String> forms, String name) {
		String action = forms.get(name);
		return action == null || action.isEmpty() ? "" : "(" + action + ")";
	}

	/** 폼 이름(id 나 name) → "POST /주소" */
	private Map<String, String> forms(Document doc) {
		Map<String, String> forms = new LinkedHashMap<String, String>();
		for (Element form : doc.select("form")) {
			String action = cleanAction(form.attr("action"));
			String method = form.hasAttr("method") ? form.attr("method").toUpperCase(Locale.ROOT) : "GET";
			String value = action.isEmpty() ? "" : method + " " + action;
			if (!form.id().isEmpty()) {
				forms.put(form.id(), value);
			}
			if (form.hasAttr("name")) {
				forms.put(form.attr("name"), value);
			}
		}
		return forms;
	}

	private static String formName(Element form) {
		return form.id().isEmpty() ? form.attr("name") : form.id();
	}

	/** 글자로 적힌 action 만 씁니다(서버 식으로 만든 것은 버린다) */
	private static String cleanAction(String action) {
		String value = action.trim();
		return value.contains("${") || value.contains("<%") || value.contains("{{") ? "" : clean(value, 120);
	}

	/** 동작을 단 요소를 부르는 말. 예: [저장] 버튼, 거래처 칸 */
	private String target(Element e) {
		String tag = e.normalName();
		String id = e.id();
		if ("input".equals(tag) || "select".equals(tag) || "textarea".equals(tag)) {
			if (!isButton(e)) {
				String label = clean(groupLabel(e, false), 30);
				String name = e.hasAttr("name") ? e.attr("name") : id;
				return (label.isEmpty() ? name : label) + " 칸" + (!label.isEmpty() && !name.isEmpty() ? "(" + name + ")" : "");
			}
		}
		String text = clean(e.text(), 30);
		if (text.isEmpty()) {
			text = clean(first(e.attr("value"), e.attr("title"), e.attr("aria-label"), e.selectFirst("img") == null ? "" : e.selectFirst("img").attr("alt"),
					e.attr("alt")), 30);
		}
		String kind = isButton(e) ? "버튼" : "a".equals(tag) ? "링크" : "img".equals(tag) ? "그림" : tag;
		String head = text.isEmpty() ? (id.isEmpty() ? "(이름 없음)" : "#" + id) : "[" + text + "]";
		return head + " " + kind + (!text.isEmpty() && !id.isEmpty() ? "(#" + id + ")" : "");
	}

	private static boolean isButton(Element e) {
		String tag = e.normalName();
		if ("button".equals(tag) || "button".equals(e.attr("role"))) {
			return true;
		}
		if ("input".equals(tag)) {
			String type = typeOf(e);
			return "button".equals(type) || "submit".equals(type) || "reset".equals(type) || "image".equals(type);
		}
		return false;
	}

	private static String typeOf(Element e) {
		if ("input".equals(e.normalName())) {
			return e.hasAttr("type") ? e.attr("type").toLowerCase(Locale.ROOT) : "text";
		}
		return e.normalName();
	}

	private static String koreanType(Element e, String type) {
		if ("select".equals(e.normalName())) {
			return e.hasAttr("multiple") ? "여러 개 고름" : "고름";
		}
		if ("textarea".equals(e.normalName())) {
			return "여러 줄 글";
		}
		switch (type) {
		case "text":
			return "글";
		case "password":
			return "비밀번호";
		case "number":
			return "숫자";
		case "date":
			return "날짜";
		case "checkbox":
			return "체크";
		case "radio":
			return "하나 고름";
		case "file":
			return "파일";
		case "email":
			return "이메일";
		case "tel":
			return "전화번호";
		default:
			return type;
		}
	}

	private static String koreanEvent(String event) {
		switch (event.toLowerCase(Locale.ROOT)) {
		case "click":
			return "클릭";
		case "dblclick":
			return "두 번 클릭";
		case "change":
			return "값 바꿈";
		case "submit":
			return "제출";
		case "keyup":
		case "keydown":
		case "keypress":
		case "input":
			return "입력할 때";
		case "blur":
			return "칸을 벗어날 때";
		case "focus":
			return "칸에 들어올 때";
		default:
			return event;
		}
	}

	/**
	 * <pre>
	 * 입력 칸의 이름표. 찾는 순서:
	 *   label[for=id] → 감싼 label → 같은 줄의 앞 th(th 이름표 + td 입력 칸 모양) → dt → placeholder, title, aria-label
	 * 라디오·체크박스 묶음(group)이면 선택지 글(label)이 아니라 묶음의 이름표(th 등)를 찾습니다.
	 * </pre>
	 */
	private static String groupLabel(Element e, boolean group) {
		if (!group) {
			String own = ownLabel(e);
			if (!own.isEmpty()) {
				return own;
			}
		}
		Element cell = e.closest("td");
		if (cell != null) {
			Element previous = cell.previousElementSibling();
			if (previous != null && "th".equals(previous.normalName())) {
				return previous.text();
			}
		}
		Element dd = e.closest("dd");
		if (dd != null && dd.previousElementSibling() != null && "dt".equals(dd.previousElementSibling().normalName())) {
			return dd.previousElementSibling().text();
		}
		return first(e.attr("placeholder"), e.attr("title"), e.attr("aria-label"));
	}

	/** 그 칸만의 label(label[for], 감싼 label, 바로 뒤 글자) */
	private static String ownLabel(Element e) {
		Document doc = e.ownerDocument();
		if (doc != null && !e.id().isEmpty() && !e.id().contains("\"")) {
			Element label = doc.selectFirst("label[for=\"" + e.id() + "\"]");
			if (label != null && !label.text().isBlank()) {
				return label.text();
			}
		}
		Element wrap = e.closest("label");
		if (wrap != null && !wrap.text().isBlank()) {
			return wrap.text();
		}
		String type = typeOf(e);
		if (("radio".equals(type) || "checkbox".equals(type)) && e.nextSibling() != null) {
			String after = e.nextSibling().toString().replaceAll("<[^>]*>", "").trim();
			if (!after.isEmpty()) {
				return after;
			}
		}
		return "";
	}

	private static Elements select(Document doc, String selector) {
		try {
			return doc.select(selector);
		} catch (RuntimeException e) {
			// jQuery 만 아는 selector(:visible 등)는 화면에서 고르지 못한다
			return new Elements();
		}
	}

	private static String first(String... values) {
		for (String value : values) {
			if (value != null && !value.isBlank()) {
				return value;
			}
		}
		return "";
	}

	static String clean(String text, int max) {
		return text == null ? "" : ScriptIndex.cut(text, max);
	}
}
