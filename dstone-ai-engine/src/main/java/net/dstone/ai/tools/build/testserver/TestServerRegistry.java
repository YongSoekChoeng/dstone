package net.dstone.ai.tools.build.testserver;

import java.io.IOException;
import java.net.URI;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.runtime.tool.ToolCallCheck;
import net.dstone.ai.runtime.tool.ToolCallObserver;

/**
 * <pre>
 * 지금 떠 있는 테스트 서버의 명부입니다.
 *
 * - DB Tool에 테스트 DB 별칭(test-…)을 알려 줍니다. 그 별칭의 dbQuery는 테스트 서버 안의 같은 연결로 조회합니다(커밋하지 않은 테스트 데이터가 보임).
 *   값: {url, username, password, schema, description, control(테스트 드라이버 제어 파일)}
 *   별칭은 서버마다 다릅니다. 같은 이름의 DB를 다른 실행의 서버가 이미 쓰면 test-이름-2처럼 번호를 붙입니다.
 *   이름을 함께 쓰면 한 실행의 조회가 다른 실행의 서버로 갑니다.
 * - 테스트 DB에 dbWrite가 만든 재료(성공한 문장, 바뀐 행 수, 시각, 부른 step id와 forEach 항목 id)를 별칭마다 쌓아 둡니다. 되돌리기(rollback)가 성공하면 비우므로
 *   목록은 지금 DB에 남아 있는 재료입니다. 판정이 손으로 넣은 값 위에서 났는지 보는 쪽(testServerWrites)이 읽습니다.
 * - 같은 기록 목록에 쓰기 말고도 이 서버에서 성공한 조회(dbQuery), 브라우저 조작(결과의 Playwright 실행 코드), 대화 상자 응답을 차례대로 적습니다.
 *   기록 하나는 kind(write, read, browser, dialog), step id, forEach 항목 id(item)를 갖습니다. 다음 회차에 같은 조작을 한 번에 다시 해 보려는 것입니다(ReplayChecksTool).
 *   writes()는 쓰기만(지금 DB에 남은 재료), records()는 모든 종류를 돌려줍니다. 브라우저 코드는 테스트 서버 주소를 {{testServer}}로 바꿔 적어 서버가 다시 떠도 쓸 수 있게 합니다.
 *   비밀값은 결과에서 이미 자리표시자(${secret:참조})로 되돌려진 글을 적습니다. 입력에 자리표시자가 있었는데 코드에 남아 있지 않으면(가려지지 않았을 수 있으므로) 코드를 적지 않고 '재생 불가'로 표시합니다.
 * - 테스트 서버를 띄운(또는 다시 받은) step은 그 step이 끝날 때까지 테스트 DB와 테스트 서버 화면만 보게 막습니다.
 *   원래 개발 DB에는 이번 테스트의 결과가 없고, 다른 서버 화면에서 누르면 원복되지 않기 때문입니다.
 * </pre>
 */
@Component
public class TestServerRegistry implements ToolCallCheck, ToolCallObserver {

	/** 테스트 DB 별칭의 앞부분 */
	public static final String ALIAS_PREFIX = "test-";

	private static final Set<String> DB_TOOLS = Set.of("dbQuery", "dbListTables", "dbDescribeTable", "dbProfileColumns", "dbValueExists");
	private static final String BROWSER = "browser_";
	private static final String NAVIGATE = "browser_navigate";
	private static final ObjectMapper JSON = new ObjectMapper();

	/** 기록 종류 */
	public static final String KIND_WRITE = "write";
	public static final String KIND_READ = "read";
	public static final String KIND_BROWSER = "browser";
	public static final String KIND_DIALOG = "dialog";

	/** 기록한 브라우저 코드 안의 테스트 서버 주소(스킴://호스트:포트) 자리. 다시 쓸 때 지금 서버 주소로 바꿉니다. */
	public static final String SERVER_TOKEN = "{{testServer}}";

	private static final String CODE_MARKER = "### Ran Playwright code";
	private static final String RUN_CODE = "browser_run_code_unsafe";
	private static final String HANDLE_DIALOG = "browser_handle_dialog";

	/**
	 * step 하나가 보는 테스트 환경입니다.
	 *
	 * @param url     테스트 서버 주소
	 * @param aliases 테스트 DB 별칭들
	 * @param opened  테스트 서버 화면을 열었는가
	 */
	private record View(String url, Set<String> aliases, AtomicBoolean opened) {
	}

	private final Map<StepRef, View> views = new ConcurrentHashMap<StepRef, View>();
	private final Map<String, Map<String, String>> connections = new ConcurrentHashMap<String, Map<String, String>>();

	/** 기록의 차례(시각은 초 단위라 같은 초 안의 순서를 가리지 못함) */
	private final AtomicLong sequence = new AtomicLong();

	/** 별칭 → 그 테스트 DB에 남아 있는 재료 문장 */
	private final Map<String, List<Map<String, Object>>> writes = new ConcurrentHashMap<String, List<Map<String, Object>>>();

	/**
	 * <pre>
	 * 새로 띄운 서버의 DB에 아무도 쓰지 않는 별칭을 붙여 올립니다. 비어 있으면 test-DB이름, 쓰는 중이면 test-DB이름-2, -3…입니다.
	 * </pre>
	 *
	 * @param dbName     프로젝트 DB 이름
	 * @param connection 접속 정보
	 * @return 붙인 별칭
	 */
	public String register(String dbName, Map<String, String> connection) {
		String alias = ALIAS_PREFIX + dbName;
		for (int number = 2; this.connections.putIfAbsent(alias, connection) != null; number++) {
			alias = ALIAS_PREFIX + dbName + "-" + number;
		}
		return alias;
	}

	/**
	 * 테스트 서버를 step에 넘길 때 올립니다.
	 *
	 * @param stepRef     부른 실행과 step. Workflow 밖이면 null(막지는 않음)
	 * @param url         테스트 서버 주소
	 * @param connections 테스트 DB 별칭 → 접속 정보
	 */
	public void opened(StepRef stepRef, String url, Map<String, Map<String, String>> connections) {
		this.connections.putAll(connections);
		if (stepRef != null) {
			this.views.put(stepRef, new View(url, Set.copyOf(connections.keySet()), new AtomicBoolean()));
		}
	}

	/** 테스트 서버를 내렸을 때 별칭을 뺍니다. 그 사이 다른 서버가 같은 별칭을 받았으면 그대로 둡니다. */
	public void closed(Map<String, Map<String, String>> connections) {
		this.clearWrites(connections.keySet());
		for (Map.Entry<String, Map<String, String>> entry : connections.entrySet()) {
			this.connections.remove(entry.getKey(), entry.getValue());
		}
	}

	/**
	 * 성공한 쓰기 문장 하나를 적어 둡니다.
	 *
	 * @param alias 테스트 DB 별칭
	 * @param sql   실행한 문장
	 * @param rows  바뀐 행 수(드라이버가 알려 준 글자 그대로)
	 */
	public void recordWrite(String alias, String sql, String rows) {
		this.recordWrite(alias, sql, rows, null);
	}

	/**
	 * <pre>
	 * 성공한 쓰기 문장 하나를 그것을 부른 step과 함께 적어 둡니다.
	 * step(step id)과, forEach 항목이 맵이고 id가 있으면 item(그 id)을 함께 남깁니다. 다음 회차가 같은 항목의 문장을 찾아 쓰게 하려는 것입니다.
	 * </pre>
	 *
	 * @param stepRef 부른 step. Workflow 밖이면 null(step·item 없이 적음)
	 */
	public void recordWrite(String alias, String sql, String rows, StepRef stepRef) {
		Map<String, Object> fields = new LinkedHashMap<String, Object>();
		fields.put("sql", sql);
		fields.put("rows", rows);
		this.record(alias, KIND_WRITE, fields, stepRef);
	}

	/**
	 * <pre>
	 * 성공한 조회 문장 하나를 적어 둡니다(다음 회차에 같은 조회로 관측하려는 것).
	 * </pre>
	 *
	 * @param maxRows dbQuery에 준 최대 행 수. 주지 않았으면 null
	 */
	public void recordRead(String alias, String sql, Integer maxRows, StepRef stepRef) {
		Map<String, Object> fields = new LinkedHashMap<String, Object>();
		fields.put("sql", sql);
		if (maxRows != null) {
			fields.put("maxRows", maxRows);
		}
		this.record(alias, KIND_READ, fields, stepRef);
	}

	/**
	 * <pre>
	 * 브라우저 조작 하나(그 Tool 결과의 Playwright 코드)를 적어 둡니다. code가 null이면 재생할 수 없는 단계로 표시합니다.
	 * </pre>
	 *
	 * @param tool   브라우저 Tool 이름
	 * @param code   서버 주소를 SERVER_TOKEN으로 바꾼 코드. 적을 수 없으면 null
	 * @param reason code가 null일 때 이유
	 */
	public void recordBrowser(String alias, String tool, String code, String reason, StepRef stepRef) {
		Map<String, Object> fields = new LinkedHashMap<String, Object>();
		fields.put("tool", tool);
		if (code == null) {
			fields.put("replayable", Boolean.FALSE);
			fields.put("reason", reason);
		} else {
			fields.put("code", code);
		}
		this.record(alias, KIND_BROWSER, fields, stepRef);
	}

	/** 대화 상자 응답(browser_handle_dialog) 하나를 적어 둡니다. */
	public void recordDialog(String alias, boolean accept, String promptText, StepRef stepRef) {
		Map<String, Object> fields = new LinkedHashMap<String, Object>();
		fields.put("accept", Boolean.valueOf(accept));
		if (promptText != null) {
			fields.put("promptText", promptText);
		}
		this.record(alias, KIND_DIALOG, fields, stepRef);
	}

	/** 기록 하나를 별칭 목록 끝에 더합니다. kind, 시각, 차례, step, item을 함께 붙입니다. */
	private void record(String alias, String kind, Map<String, Object> fields, StepRef stepRef) {
		Map<String, Object> entry = new LinkedHashMap<String, Object>();
		entry.put("kind", kind);
		entry.put("alias", alias);
		entry.putAll(fields);
		entry.put("at", OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString());
		entry.put("seq", Long.valueOf(this.sequence.incrementAndGet()));
		if (stepRef != null) {
			entry.put("step", stepRef.stepId());
			if (stepRef.itemId() != null) {
				entry.put("item", stepRef.itemId());
			}
		}
		this.writes.computeIfAbsent(alias, new java.util.function.Function<String, List<Map<String, Object>>>() {
			@Override
			public List<Map<String, Object>> apply(String key) {
				return new CopyOnWriteArrayList<Map<String, Object>>();
			}
		}).add(entry);
	}

	/**
	 * <pre>
	 * 한 step의 한 항목이 남긴 기록을 모두 떼어 냅니다(다시 재생하면서 그 항목의 기록을 새로 적기 위해서입니다).
	 * </pre>
	 *
	 * @param aliases 테스트 DB 별칭들
	 * @param stepId  기록한 step id
	 * @param item    forEach 항목 id
	 * @return 떼어 낸 기록(차례대로)
	 */
	public synchronized List<Map<String, Object>> detachItem(Collection<String> aliases, String stepId, String item) {
		List<Map<String, Object>> removed = new ArrayList<Map<String, Object>>();
		for (String alias : aliases) {
			List<Map<String, Object>> list = this.writes.get(alias);
			if (list == null) {
				continue;
			}
			for (Map<String, Object> entry : new ArrayList<Map<String, Object>>(list)) {
				if (stepId != null && stepId.equals(String.valueOf(entry.get("step"))) && item != null && item.equals(String.valueOf(entry.get("item")))) {
					list.remove(entry);
					removed.add(entry);
				}
			}
		}
		sortBySequence(removed);
		return removed;
	}

	/** 별칭들에 남아 있는 재료 문장(쓰기만)을 쓴 순서대로 돌려줍니다(없으면 빈 목록). */
	public List<Map<String, Object>> writes(Collection<String> aliases) {
		List<Map<String, Object>> only = new ArrayList<Map<String, Object>>();
		for (Map<String, Object> entry : this.records(aliases)) {
			Object kind = entry.get("kind");
			if (kind == null || KIND_WRITE.equals(kind)) {
				only.add(entry);
			}
		}
		return only;
	}

	/** 별칭들에 남아 있는 모든 종류의 기록(쓰기, 조회, 브라우저 조작, 대화 상자)을 일어난 순서대로 돌려줍니다(없으면 빈 목록). */
	public List<Map<String, Object>> records(Collection<String> aliases) {
		List<Map<String, Object>> all = new ArrayList<Map<String, Object>>();
		for (String alias : aliases) {
			List<Map<String, Object>> one = this.writes.get(alias);
			if (one != null) {
				all.addAll(one);
			}
		}
		sortBySequence(all);
		return all;
	}

	private static void sortBySequence(List<Map<String, Object>> list) {
		list.sort(new java.util.Comparator<Map<String, Object>>() {
			@Override
			public int compare(Map<String, Object> left, Map<String, Object> right) {
				int bySeq = Long.compare(sequenceOf(left), sequenceOf(right));
				return bySeq != 0 ? bySeq : String.valueOf(left.get("at")).compareTo(String.valueOf(right.get("at")));
			}
		});
	}

	private static long sequenceOf(Map<String, Object> entry) {
		Object value = entry.get("seq");
		return value instanceof Number number ? number.longValue() : 0L;
	}

	/** 되돌리기가 성공했거나 서버를 내렸을 때 그 별칭들의 재료 기록을 비웁니다. */
	public void clearWrites(Collection<String> aliases) {
		for (String alias : aliases) {
			this.writes.remove(alias);
		}
	}

	/**
	 * <pre>
	 * 이 step이 테스트 서버 화면을 열었다고 표시합니다. 재생 Tool이 기록한 브라우저 조작을 다시 해 화면이 이미 열려 있을 때 부릅니다
	 * (그러지 않으면 이어서 누르려는 Agent가 주소 이동부터 다시 하라는 안내를 받습니다). step이 서버에 묶이지 않았으면 아무 일도 하지 않습니다.
	 * </pre>
	 */
	public void markOpened(StepRef stepRef) {
		View view = stepRef == null ? null : this.views.get(stepRef);
		if (view != null) {
			view.opened().set(true);
		}
	}

	/** 이 step이 테스트 서버를 받았는가(startTestServer가 성공해 DB·화면이 묶였는가). */
	public boolean isBound(StepRef stepRef) {
		return stepRef != null && this.views.containsKey(stepRef);
	}

	/** 이 step이 테스트 서버 화면을 열었는가. */
	public boolean isOpened(StepRef stepRef) {
		View view = stepRef == null ? null : this.views.get(stepRef);
		return view != null && view.opened().get();
	}

	/** step이 끝났을 때 막던 것을 풉니다. */
	public void stepEnded(StepRef stepRef) {
		this.views.remove(stepRef);
	}

	/** 지금 쓸 수 있는 테스트 DB들 */
	public Map<String, Map<String, String>> connections() {
		return new LinkedHashMap<String, Map<String, String>>(this.connections);
	}

	/**
	 * <pre>
	 * 테스트 서버에 묶인 step에서 성공한 조회, 브라우저 조작, 대화 상자 응답을 적어 둡니다. 쓰기(dbWrite)는 Tool이 직접 적습니다.
	 * 브라우저를 열기 전(주소 이동 전)이거나 이 step이 서버에 묶이지 않았으면 적지 않습니다.
	 * </pre>
	 */
	@Override
	public void after(String toolName, String toolInput, String result, StepRef stepRef) {
		if (stepRef == null || result == null || isFailure(result) || RUN_CODE.equals(toolName)) {
			return;
		}
		View view = this.views.get(stepRef);
		if (view == null || view.aliases().isEmpty()) {
			return;
		}
		String home = new java.util.TreeSet<String>(view.aliases()).first();
		if ("dbQuery".equals(toolName)) {
			JsonNode args = readArgs(toolInput);
			String alias = args == null ? "" : args.path("alias").asText("").trim();
			String sql = args == null ? "" : args.path("sql").asText("").trim();
			if (view.aliases().contains(alias) && !sql.isEmpty()) {
				Integer maxRows = args.hasNonNull("maxRows") && args.get("maxRows").canConvertToInt() ? Integer.valueOf(args.get("maxRows").asInt()) : null;
				this.recordRead(alias, sql, maxRows, stepRef);
			}
			return;
		}
		if (!toolName.startsWith(BROWSER) || !view.opened().get()) {
			return;
		}
		String text = resultText(result);
		if (HANDLE_DIALOG.equals(toolName)) {
			JsonNode args = readArgs(toolInput);
			if (args != null && args.has("accept")) {
				this.recordDialog(home, args.path("accept").asBoolean(false), args.hasNonNull("promptText") ? args.get("promptText").asText() : null, stepRef);
			}
			return;
		}
		String code = codeOf(text);
		if (code == null) {
			return;
		}
		String origin = originOf(view.url());
		String stored = origin == null ? code : code.replace(origin, SERVER_TOKEN);
		if (toolInput != null && toolInput.contains("${secret:") && !stored.contains("${secret:")) {
			this.recordBrowser(home, toolName, null, "비밀값을 넣은 조작인데 실행 코드에 자리표시자가 남아 있지 않아(가려지지 않았을 수 있어) 적지 않았습니다", stepRef);
			return;
		}
		this.recordBrowser(home, toolName, stored, null, stepRef);
	}

	/**
	 * <pre>
	 * Tool 결과가 실패를 뜻하는지 봅니다. 기록할지 말지(after)와 다시 실행한 결과 판정이 같은 기준을 쓰도록 여기 한 곳에 모았습니다.
	 * - 결과 글(JSON 문자열이나 MCP 글 묶음으로 감싸져 있어도 풀어서 봄)이 "실패"로 시작하면 실패입니다(dbQuery, dbWrite 등이 실패 때 돌려주는 글).
	 * - 결과 글에 Playwright MCP의 오류 표시 "### Error"가 있으면 실패입니다.
	 * </pre>
	 */
	public static boolean isFailure(String result) {
		if (result == null) {
			return false;
		}
		String text = resultText(result).stripLeading();
		return text.startsWith("실패") || text.contains("### Error");
	}

	/** 인자 JSON을 읽습니다. 읽을 수 없으면 null입니다. */
	private static JsonNode readArgs(String toolInput) {
		try {
			return JSON.readTree(toolInput == null || toolInput.isBlank() ? "{}" : toolInput);
		} catch (IOException e) {
			return null;
		}
	}

	/** MCP 결과([{"type":"text","text":"..."}])의 글을 이어 돌려줍니다. 그 모양이 아니면 받은 글 그대로입니다. */
	public static String resultText(String result) {
		if (result == null) {
			return "";
		}
		try {
			JsonNode node = JSON.readTree(result);
			if (node != null && node.isArray() && node.size() > 0) {
				StringBuilder joined = new StringBuilder();
				for (JsonNode item : node) {
					if (!item.hasNonNull("text")) {
						return result;
					}
					if (joined.length() > 0) {
						joined.append("\n");
					}
					joined.append(item.get("text").asText());
				}
				return joined.toString();
			}
			if (node != null && node.isTextual()) {
				return node.asText();
			}
		} catch (IOException e) {
			// JSON이 아니면 그대로 씁니다.
		}
		return result;
	}

	/** 결과 글의 "### Ran Playwright code" 아래 ```js 블록의 코드를 돌려줍니다. 없으면 null입니다. */
	public static String codeOf(String text) {
		int marker = text.indexOf(CODE_MARKER);
		if (marker < 0) {
			return null;
		}
		int open = text.indexOf("```", marker);
		if (open < 0) {
			return null;
		}
		int start = text.indexOf('\n', open);
		if (start < 0) {
			return null;
		}
		int close = text.indexOf("```", start);
		if (close < 0) {
			return null;
		}
		String code = text.substring(start + 1, close).trim();
		return code.isEmpty() ? null : code;
	}

	/** 주소의 스킴://호스트[:포트] 부분입니다. 읽을 수 없으면 null입니다. */
	public static String originOf(String url) {
		try {
			URI uri = URI.create(url);
			if (uri.getScheme() == null || uri.getHost() == null) {
				return null;
			}
			return uri.getScheme() + "://" + uri.getHost() + (uri.getPort() >= 0 ? ":" + uri.getPort() : "");
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	@Override
	public String check(String toolName, String toolInput, StepRef stepRef) {
		if (stepRef == null || (!toolName.startsWith(BROWSER) && !DB_TOOLS.contains(toolName))) {
			return null;
		}
		View view = this.views.get(stepRef);
		if (view == null) {
			return null;
		}
		if (RUN_CODE.equals(toolName)) {
			// 엔진 안에서만 부르는 Tool입니다(재생 Tool이 코드의 주소를 미리 검사하고, 열었다는 표시도 스스로 합니다).
			return null;
		}
		if (toolName.startsWith(BROWSER) && !NAVIGATE.equals(toolName)) {
			return view.opened().get() ? null : "먼저 browser_navigate로 테스트 서버(" + view.url() + ")를 엽니다. 지금 열려 있는 화면은 다른 서버일 수 있습니다.";
		}
		JsonNode args;
		try {
			args = JSON.readTree(toolInput == null ? "{}" : toolInput);
		} catch (IOException e) {
			return "인자를 읽을 수 없어 테스트 중에는 실행하지 않습니다.";
		}
		if (NAVIGATE.equals(toolName)) {
			String url = args.path("url").asText("").trim();
			if ("about:blank".equals(url)) {
				return null;
			}
			if (sameOrigin(view.url(), url)) {
				view.opened().set(true);
				return null;
			}
			return "테스트 중에는 테스트 서버(" + view.url() + ")의 화면만 엽니다. 다른 서버에서 바꾼 데이터는 원복되지 않습니다.";
		}
		if (view.aliases().contains(args.path("alias").asText("").trim())) {
			return null;
		}
		return "테스트 중에는 테스트 DB만 봅니다. alias는 " + view.aliases() + " 가운데 하나입니다. 다른 별칭에는 이번 테스트의 결과(커밋하지 않은 데이터)가 보이지 않습니다.";
	}

	private static boolean sameOrigin(String expected, String actual) {
		try {
			URI left = URI.create(expected);
			URI right = URI.create(actual);
			return left.getHost() != null && left.getHost().equalsIgnoreCase(right.getHost()) && left.getPort() == right.getPort()
				&& left.getScheme().equalsIgnoreCase(right.getScheme());
		} catch (IllegalArgumentException e) {
			return false;
		}
	}

}
