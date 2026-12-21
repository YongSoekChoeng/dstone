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

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.runtime.tool.ToolCallCheck;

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
 * - 테스트 서버를 띄운(또는 다시 받은) step은 그 step이 끝날 때까지 테스트 DB와 테스트 서버 화면만 보게 막습니다.
 *   원래 개발 DB에는 이번 테스트의 결과가 없고, 다른 서버 화면에서 누르면 원복되지 않기 때문입니다.
 * </pre>
 */
@Component
public class TestServerRegistry implements ToolCallCheck {

	/** 테스트 DB 별칭의 앞부분 */
	public static final String ALIAS_PREFIX = "test-";

	private static final Set<String> DB_TOOLS = Set.of("dbQuery", "dbListTables", "dbDescribeTable", "dbProfileColumns", "dbValueExists");
	private static final String BROWSER = "browser_";
	private static final String NAVIGATE = "browser_navigate";
	private static final ObjectMapper JSON = new ObjectMapper();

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
		Map<String, Object> entry = new LinkedHashMap<String, Object>();
		entry.put("alias", alias);
		entry.put("sql", sql);
		entry.put("rows", rows);
		entry.put("at", OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString());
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

	/** 별칭들에 남아 있는 재료 문장을 쓴 순서대로 돌려줍니다(없으면 빈 목록). */
	public List<Map<String, Object>> writes(Collection<String> aliases) {
		List<Map<String, Object>> all = new ArrayList<Map<String, Object>>();
		for (String alias : aliases) {
			List<Map<String, Object>> one = this.writes.get(alias);
			if (one != null) {
				all.addAll(one);
			}
		}
		all.sort(new java.util.Comparator<Map<String, Object>>() {
			@Override
			public int compare(Map<String, Object> left, Map<String, Object> right) {
				return String.valueOf(left.get("at")).compareTo(String.valueOf(right.get("at")));
			}
		});
		return all;
	}

	/** 되돌리기가 성공했거나 서버를 내렸을 때 그 별칭들의 재료 기록을 비웁니다. */
	public void clearWrites(Collection<String> aliases) {
		for (String alias : aliases) {
			this.writes.remove(alias);
		}
	}

	/** step이 끝났을 때 막던 것을 풉니다. */
	public void stepEnded(StepRef stepRef) {
		this.views.remove(stepRef);
	}

	/** 지금 쓸 수 있는 테스트 DB들 */
	public Map<String, Map<String, String>> connections() {
		return new LinkedHashMap<String, Map<String, String>>(this.connections);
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
