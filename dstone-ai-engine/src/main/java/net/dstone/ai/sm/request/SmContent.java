package net.dstone.ai.sm.request;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.dstone.common.utils.StringUtil;

/**
 * <pre>
 * 요청 내용(CONTENT_JSON)의 모양을 다루는 곳입니다.
 *
 * {
 *   seq: 지금까지 만든 항목 번호,
 *   items: [ { id: "R-01", name, mode: "talk"|"free", free: "자유 작성 원문",
 *              fields: { purpose: {text, status: "confirmed"|"assumed", source: "user"|"ai", suggestion} },
 *              extra: [ {label, text} ],
 *              screens: [그림의 바탕으로 삼은 지금 화면의 경로], news: [그림에 있고 그 화면에는 없는 이름] } ]
 * }
 *
 * 화면에서 온 값은 normalize()를 거쳐 이 모양만 남깁니다. screens와 news는 서버만 적고 화면이 보낸 값은 쓰지 않습니다.
 * </pre>
 */
public final class SmContent {

	/** 정해진 칸의 이름과 문서·화면에 쓰는 말. 순서가 곧 문서의 순서입니다. */
	public static final Map<String, String> FIELDS = new LinkedHashMap<String, String>();
	static {
		FIELDS.put("purpose", "필요한 이유");
		FIELDS.put("target", "대상 화면·업무");
		FIELDS.put("current", "현재 상태");
		FIELDS.put("desired", "바뀌어야 할 모습");
		FIELDS.put("rules", "업무 규칙과 예외");
		FIELDS.put("done", "완료 확인 방법");
	}

	/** 비워 두고 보내도 되는 칸. 지금 모습은 분석이 소스에서 읽으므로 현업에게 요구하지 않습니다. */
	public static final List<String> OPTIONAL = List.of("purpose", "current");

	public static final String TALK = "talk";
	public static final String FREE = "free";
	public static final String CONFIRMED = "confirmed";
	public static final String ASSUMED = "assumed";
	public static final String BY_USER = "user";
	public static final String BY_AI = "ai";

	private static final String SCREENS = "screens";
	private static final String NEWS = "news";

	private static final int MAX_ITEMS = 30;
	private static final int MAX_EXTRA = 20;
	private static final int MAX_TEXT = 20000;

	/** 글 속의 칸 이름(영어)과 바로 뒤의 조사. 조사나 '칸'이 붙은 것만 봅니다. 사용자 업무의 영어 낱말은 건드리지 않으려는 것입니다 */
	private static final Pattern FIELD_WORD = Pattern.compile(
		"(?<![A-Za-z0-9_./-])[`'\"\\[]?(" + String.join("|", FIELDS.keySet()) + ")[`'\"\\]]?(?:\\s*(칸|항목|필드))?(에서|에는|에도|에|으로|로|을|를|은|는|이|가|과|와|도|의)(?![가-힣])");

	/** 화면 이름이나 단추만 있는 줄("[목록 화면]", "<목록 화면>", "[등록]"). 이런 줄이 있으면 화면 모습을 그린 글이다 */
	private static final Pattern SCREEN_LINE = Pattern.compile("(?m)^[ \\t]*(?:\\[[^\\[\\]\\r\\n]{2,60}\\]|<[^<>\\r\\n]{2,60}>)[ \\t]*$");

	/** 빈 줄. 바뀌는 점을 적은 문장과 그 아래 그림을 가른다 */
	private static final Pattern BLANK_LINE = Pattern.compile("\\r?\\n[ \\t]*\\r?\\n");

	private SmContent() {
	}

	/**
	 * <pre>
	 * 글 속의 화면 모습. 그림이 없으면 빈 글입니다.
	 * 칸에는 바뀌는 점 한두 문장, 빈 줄, 그림의 차례로 적으므로 첫 빈 줄 다음부터 끝까지입니다.
	 * 괄호만 있는 줄에서 시작하면 안 됩니다. 단추("[등록]")도 같은 모양이라 그 위의 화면이 잘립니다.
	 * 빈 줄보다 화면 이름이 먼저 나오면 화면 이름부터입니다.
	 * </pre>
	 */
	static String drawing(String text) {
		Matcher screen = SCREEN_LINE.matcher(text);
		if (!screen.find()) {
			return "";
		}
		int start = screen.start();
		Matcher blank = BLANK_LINE.matcher(text);
		if (blank.find() && blank.end() < start) {
			start = blank.end();
		}
		return text.substring(start).stripTrailing();
	}

	/**
	 * <pre>
	 * 이번 답에서 새로 그렸거나 고쳐 그린 화면 모습을 도우미의 말 뒤에 붙입니다.
	 * AI에게 같은 그림을 말과 칸에 두 번 쓰게 하면 한쪽을 빠뜨려, 칸에만 쓰게 하고 여기서 보여 줍니다.
	 * 변경분을 반영하기 전에 불러야 합니다. 이미 있는 그림과 같으면 붙이지 않습니다.
	 * </pre>
	 */
	public static String withDrawing(String reply, Map<String, Object> content, Object changes) {
		if (!(changes instanceof List<?> list) || !drawing(reply).isEmpty()) {
			return reply;
		}
		StringBuilder shown = new StringBuilder(reply);
		for (Object one : list) {
			if (!(one instanceof Map<?, ?> change) || !"desired".equals(change.get("field"))) {
				continue;
			}
			Map<String, Object> item = find(content, text(change.get("itemId")));
			String drawing = drawing(text(change.get("value")));
			if (item == null || drawing.isEmpty()) {
				continue;
			}
			Map<String, Object> old = field(item, "desired");
			if (old == null || !same(drawing, drawing(text(old.get("text"))))) {
				shown.append("\n\n").append(drawing);
			}
		}
		return shown.toString().strip();
	}

	/** 그림의 바탕으로 삼은 지금 화면의 경로 */
	public static List<String> screens(Map<String, Object> item) {
		List<String> paths = new ArrayList<String>();
		if (item.get(SCREENS) instanceof List<?> list) {
			for (Object one : list) {
				paths.add(text(one));
			}
		}
		return paths;
	}

	/**
	 * <pre>
	 * 새로 그린 항목에, 바탕으로 삼은 화면과 그 화면에 없던 이름을 적어 둡니다.
	 * 다음 말에도 같은 화면을 보고, 그림에서 새로 생긴 것을 표시하는 데 씁니다.
	 * 무엇이 새것인지는 AI에게 묻지 않고 소스에 그 이름이 있는지로 가립니다.
	 * </pre>
	 *
	 * @param changes AI가 답한 변경분. 그림을 새로 쓴 항목만 고칩니다. 맞다고 확인만 한 것까지 고치면 표시가 지워집니다
	 * @param basis   AI가 바탕으로 삼았다고 답한 화면의 경로
	 * @param found   AI에게 넘긴 화면 {path, content}
	 */
	public static void rememberScreens(Map<String, Object> content, Object changes, Object basis, List<Map<String, Object>> found) {
		List<String> paths = new ArrayList<String>();
		StringBuilder source = new StringBuilder();
		for (Map<String, Object> screen : found) {
			if (basis instanceof List<?> list && list.contains(screen.get("path"))) {
				paths.add(text(screen.get("path")));
				source.append(text(screen.get("content"))).append('\n');
			}
		}
		for (Object one : changes instanceof List<?> list ? list : List.of()) {
			if (!(one instanceof Map<?, ?> change) || !"desired".equals(change.get("field")) || "confirm".equals(change.get("op"))) {
				continue;
			}
			Map<String, Object> item = find(content, text(change.get("itemId")));
			if (item == null) {
				continue;
			}
			String drawing = drawing(text(change.get("value")));
			if (drawing.isEmpty() || paths.isEmpty()) {
				item.remove(SCREENS);
				item.remove(NEWS);
				continue;
			}
			item.put(SCREENS, paths);
			item.put(NEWS, missingNames(drawing, source.toString()));
		}
	}

	/** 그림의 칸과 단추 가운데 소스에 없는 이름. 예시 값도 섞이지만 화면은 칸과 단추의 이름에만 견줍니다. */
	private static List<String> missingNames(String drawing, String source) {
		List<String> names = new ArrayList<String>();
		for (String part : drawing.split("[\\[\\]|\\r\\n]|\\s/\\s|\\s{2,}")) {
			String name = part.trim().replaceAll("\\s*:$", "");
			if (name.isEmpty() || name.length() > 40 || names.contains(name)) {
				continue;
			}
			// '취소'가 '취소일자' 안에 있다고 있는 이름으로 보지 않습니다
			if (!Pattern.compile("(?<![가-힣A-Za-z0-9])" + Pattern.quote(name) + "(?![가-힣A-Za-z0-9])").matcher(source).find()) {
				names.add(name);
			}
		}
		return names;
	}

	/** 빈칸과 줄바꿈만 다르면 같은 글로 봅니다. */
	private static boolean same(String one, String other) {
		return one.replaceAll("\\s+", "").equals(other.replaceAll("\\s+", ""));
	}

	/**
	 * <pre>
	 * AI의 답에 칸의 내부 이름이 섞였으면 화면에 보이는 이름으로 바꿉니다("current에" → "'현재 상태' 칸에").
	 * </pre>
	 */
	public static String spoken(String text) {
		if (StringUtil.isEmpty(text)) {
			return "";
		}
		Matcher found = FIELD_WORD.matcher(text);
		StringBuilder spoken = new StringBuilder();
		while (found.find()) {
			// '칸'은 받침이 있으므로 조사를 맞춘다
			String particle = found.group(3);
			if ("로".equals(particle)) {
				particle = "으로";
			} else if ("를".equals(particle)) {
				particle = "을";
			} else if ("는".equals(particle)) {
				particle = "은";
			} else if ("가".equals(particle)) {
				particle = "이";
			} else if ("와".equals(particle)) {
				particle = "과";
			}
			found.appendReplacement(spoken, Matcher.quoteReplacement("'" + FIELDS.get(found.group(1)) + "' 칸" + particle));
		}
		return found.appendTail(spoken).toString();
	}

	/** 빈 항목 하나를 가진 새 내용 */
	public static Map<String, Object> create(String mode) {
		Map<String, Object> content = new LinkedHashMap<String, Object>();
		content.put("seq", Integer.valueOf(0));
		content.put("items", new ArrayList<Map<String, Object>>());
		addItem(content, "", mode);
		return content;
	}

	/** 항목을 하나 더하고 돌려줍니다. 항목이 너무 많으면 null입니다. */
	public static Map<String, Object> addItem(Map<String, Object> content, String name, String mode) {
		List<Map<String, Object>> items = items(content);
		if (items.size() >= MAX_ITEMS) {
			return null;
		}
		int seq = number(content.get("seq")) + 1;
		content.put("seq", Integer.valueOf(seq));
		Map<String, Object> item = new LinkedHashMap<String, Object>();
		item.put("id", String.format("R-%02d", Integer.valueOf(seq)));
		item.put("name", cut(name, 200));
		item.put("mode", FREE.equals(mode) ? FREE : TALK);
		item.put("free", "");
		item.put("fields", new LinkedHashMap<String, Object>());
		item.put("extra", new ArrayList<Object>());
		items.add(item);
		return item;
	}

	@SuppressWarnings("unchecked")
	public static List<Map<String, Object>> items(Map<String, Object> content) {
		Object items = content.get("items");
		if (!(items instanceof List)) {
			items = new ArrayList<Map<String, Object>>();
			content.put("items", items);
		}
		return (List<Map<String, Object>>) items;
	}

	public static Map<String, Object> find(Map<String, Object> content, String itemId) {
		for (Map<String, Object> item : items(content)) {
			if (item.get("id").equals(itemId)) {
				return item;
			}
		}
		return null;
	}

	@SuppressWarnings("unchecked")
	public static Map<String, Object> fields(Map<String, Object> item) {
		return (Map<String, Object>) item.get("fields");
	}

	/** 칸 하나({text, status, source, suggestion}). 없으면 null */
	@SuppressWarnings("unchecked")
	public static Map<String, Object> field(Map<String, Object> item, String key) {
		return (Map<String, Object>) fields(item).get(key);
	}

	@SuppressWarnings("unchecked")
	public static List<Map<String, Object>> extra(Map<String, Object> item) {
		return (List<Map<String, Object>>) item.get("extra");
	}

	/** 아무것도 쓰지 않은 항목인가 */
	public static boolean isBlank(Map<String, Object> item) {
		return StringUtil.isEmpty(text(item.get("free")).trim()) && fields(item).isEmpty() && extra(item).isEmpty();
	}

	/** 항목별 작성에서 채워야 하는데 비어 있거나, 짐작한 내용을 확인하지 않은 칸의 이름. 자유 작성은 늘 비어 있습니다. */
	public static List<String> remaining(Map<String, Object> item) {
		List<String> result = new ArrayList<String>();
		if (FREE.equals(item.get("mode"))) {
			return result;
		}
		for (Map.Entry<String, String> field : FIELDS.entrySet()) {
			Map<String, Object> value = field(item, field.getKey());
			if (value == null ? !OPTIONAL.contains(field.getKey()) : ASSUMED.equals(value.get("status"))) {
				result.add(field.getValue());
			}
		}
		return result;
	}

	/**
	 * <pre>
	 * 화면이 보낸 내용을 정해진 모양으로 다시 만듭니다. 모르는 키는 버리고 길이를 자릅니다.
	 * 항목 번호(seq)는 지금 값보다 작아지지 않게 해, 지운 항목의 번호를 다시 쓰지 않습니다.
	 * </pre>
	 *
	 * @param input   화면이 보낸 내용
	 * @param current 지금 저장된 내용
	 * @throws IllegalArgumentException 항목이 없거나 번호가 겹칠 때
	 */
	public static Map<String, Object> normalize(Map<?, ?> input, Map<String, Object> current) {
		Map<String, Object> content = new LinkedHashMap<String, Object>();
		int seq = number(current.get("seq"));
		List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
		Object rawItems = input == null ? null : input.get("items");
		if (!(rawItems instanceof List<?> list) || list.isEmpty() || list.size() > MAX_ITEMS) {
			throw new IllegalArgumentException("요청 항목은 1개 이상 " + MAX_ITEMS + "개 이하여야 합니다.");
		}
		List<String> ids = new ArrayList<String>();
		for (Object raw : (List<?>) rawItems) {
			Map<?, ?> source = raw instanceof Map<?, ?> map ? map : new LinkedHashMap<Object, Object>();
			String id = text(source.get("id"));
			if (!id.matches("R-\\d{2,3}") || ids.contains(id)) {
				throw new IllegalArgumentException("항목 번호가 올바르지 않습니다: " + id);
			}
			ids.add(id);
			seq = Math.max(seq, Integer.parseInt(id.substring(2)));
			Map<String, Object> item = new LinkedHashMap<String, Object>();
			item.put("id", id);
			item.put("name", cut(text(source.get("name")), 200));
			item.put("mode", FREE.equals(source.get("mode")) ? FREE : TALK);
			item.put("free", cut(text(source.get("free")), MAX_TEXT));
			Map<String, Object> fields = new LinkedHashMap<String, Object>();
			Map<?, ?> rawFields = source.get("fields") instanceof Map<?, ?> map ? map : new LinkedHashMap<Object, Object>();
			for (String key : FIELDS.keySet()) {
				if (!(rawFields.get(key) instanceof Map<?, ?> value) || StringUtil.isEmpty(text(value.get("text")).trim())) {
					continue;
				}
				Map<String, Object> field = value(cut(text(value.get("text")).trim(), MAX_TEXT), ASSUMED.equals(value.get("status")) ? ASSUMED : CONFIRMED,
					BY_AI.equals(value.get("source")) ? BY_AI : BY_USER);
				if (!StringUtil.isEmpty(text(value.get("suggestion")))) {
					field.put("suggestion", cut(text(value.get("suggestion")), MAX_TEXT));
				}
				fields.put(key, field);
			}
			item.put("fields", fields);
			List<Map<String, Object>> extra = new ArrayList<Map<String, Object>>();
			if (source.get("extra") instanceof List<?> rawExtra) {
				for (Object one : rawExtra) {
					if (extra.size() < MAX_EXTRA && one instanceof Map<?, ?> value && !StringUtil.isEmpty(text(value.get("label")).trim())) {
						Map<String, Object> entry = new LinkedHashMap<String, Object>();
						entry.put("label", cut(text(value.get("label")).trim(), 100));
						entry.put("text", cut(text(value.get("text")), MAX_TEXT));
						extra.add(entry);
					}
				}
			}
			item.put("extra", extra);
			Map<String, Object> saved = find(current, id);
			for (String key : List.of(SCREENS, NEWS)) {
				if (saved != null && saved.get(key) != null) {
					item.put(key, saved.get(key));
				}
			}
			items.add(item);
		}
		content.put("seq", Integer.valueOf(seq));
		content.put("items", items);
		return content;
	}

	/**
	 * <pre>
	 * 대화 Agent가 답한 변경분을 내용에 반영합니다.
	 * - 없는 항목이나 모르는 칸은 무시합니다.
	 * - 사용자가 직접 쓴 칸은 덮어쓰지 않고 제안(suggestion)으로만 남깁니다.
	 * - 자유 작성 항목의 칸은 늘 추정으로 넣어, 사용자가 확인해야 문서에 들어갑니다.
	 * - 새로 그렸거나 고쳐 그린 화면 모습은 사용자가 아직 보지 못한 것이라 늘 추정으로 넣습니다.
	 * - op가 confirm이면 값은 그대로 두고 확인한 것으로만 바꿉니다.
	 * </pre>
	 *
	 * @param content 지금 내용(직접 고칩니다)
	 * @param changes Agent 답의 changes
	 * @return 바뀐 칸("R-01.purpose")
	 */
	public static List<String> apply(Map<String, Object> content, Object changes) {
		List<String> changed = new ArrayList<String>();
		if (!(changes instanceof List<?> list)) {
			return changed;
		}
		for (Object one : list) {
			if (!(one instanceof Map<?, ?> change)) {
				continue;
			}
			Map<String, Object> item = find(content, text(change.get("itemId")));
			String key = text(change.get("field"));
			if (item == null) {
				continue;
			}
			String value = cut(text(change.get("value")).trim(), MAX_TEXT);
			if ("title".equals(key)) {
				if (!StringUtil.isEmpty(value) && StringUtil.isEmpty(text(item.get("name")))) {
					item.put("name", cut(value, 200));
					changed.add(item.get("id") + ".title");
				}
				continue;
			}
			if (!FIELDS.containsKey(key)) {
				continue;
			}
			Map<String, Object> old = field(item, key);
			boolean byUser = old != null && BY_USER.equals(old.get("source"));
			if ("confirm".equals(change.get("op"))) {
				if (old != null && ASSUMED.equals(old.get("status"))) {
					old.put("status", CONFIRMED);
					changed.add(item.get("id") + "." + key);
				}
				continue;
			}
			if ("remove".equals(change.get("op")) || StringUtil.isEmpty(value)) {
				if (old != null && !byUser) {
					fields(item).remove(key);
					changed.add(item.get("id") + "." + key);
				}
				continue;
			}
			if (byUser) {
				if (!value.equals(old.get("text"))) {
					old.put("suggestion", value);
					changed.add(item.get("id") + "." + key);
				}
				continue;
			}
			String drawing = drawing(value);
			boolean unseen = !drawing.isEmpty() && (old == null || !same(drawing, drawing(text(old.get("text")))));
			boolean sure = CONFIRMED.equals(change.get("status")) && TALK.equals(item.get("mode")) && !unseen;
			fields(item).put(key, value(value, sure ? CONFIRMED : ASSUMED, BY_AI));
			changed.add(item.get("id") + "." + key);
		}
		return changed;
	}

	private static Map<String, Object> value(String text, String status, String source) {
		Map<String, Object> field = new LinkedHashMap<String, Object>();
		field.put("text", text);
		field.put("status", status);
		field.put("source", source);
		return field;
	}

	public static String text(Object value) {
		return value == null ? "" : String.valueOf(value);
	}

	public static String cut(String value, int max) {
		if (value == null) {
			return "";
		}
		return value.length() > max ? value.substring(0, max) : value;
	}

	private static int number(Object value) {
		return value instanceof Number number ? number.intValue() : 0;
	}

}
