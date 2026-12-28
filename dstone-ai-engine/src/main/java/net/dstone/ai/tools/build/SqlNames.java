package net.dstone.ai.tools.build;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <pre>
 * SQL 글 하나에서 어느 테이블의 어느 칸을 쓰는지 읽어 냅니다(checkSqlNames가 씁니다).
 *
 * 문법을 다 풀지 않고 이름이 나오는 자리만 봅니다. 매퍼의 동적 SQL은 갈래를 모두 이어 붙인 글이라 문법으로는 읽히지 않을 때가 많습니다.
 * 확실한 것만 담고, 어느 테이블의 칸인지 알 수 없는 것(별칭 없는 칸, 하위 질의의 별칭)은 담지 않습니다.
 * 틀린 이름을 놓치는 것보다, 맞는 이름을 틀렸다고 하는 것이 더 나쁘기 때문입니다.
 *   테이블  FROM·JOIN·INTO·UPDATE·MERGE의 USING 뒤에 오는 이름
 *   칸      INSERT의 칸 목록, UPDATE의 SET 왼쪽, 별칭이나 테이블 이름을 앞에 붙인 칸(T.COL)
 * </pre>
 */
final class SqlNames {

	/** 실행할 때 정해지는 글자(${...})를 대신하는 표시입니다. 이 표시가 든 이름은 알 수 없는 이름입니다. */
	static final char UNKNOWN = '\u0001';

	private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{N}_$#`\"\\[\\]" + UNKNOWN + "]+(?:\\s*\\.\\s*[\\p{L}\\p{N}_$#`\"\\[\\]*" + UNKNOWN + "]+)*|[(),=;@]|\\S");
	/** 문자열과 주석. 한 번에 훑어야 문자열 안의 --나 주석 안의 따옴표에 속지 않습니다 */
	private static final Pattern NOISE = Pattern.compile("(?s)'[^']*'|/\\*.*?\\*/|--[^\\n]*");
	private static final Pattern CTE = Pattern.compile("(?i)([\\p{L}\\p{N}_$#`\"]+)\\s*(?:\\([^()]*\\))?\\s+AS\\s*(?:(?:NOT\\s+)?MATERIALIZED\\s*)?\\(\\s*(?:SELECT|WITH|VALUES|INSERT|UPDATE|DELETE)\\b");

	/** 테이블 이름 뒤에 와도 별칭이 아닌 낱말 */
	private static final Set<String> NOT_ALIAS = Set.of("WHERE", "SET", "ON", "JOIN", "INNER", "LEFT", "RIGHT", "FULL", "CROSS", "OUTER", "NATURAL", "GROUP", "ORDER", "HAVING",
		"LIMIT", "UNION", "MINUS", "EXCEPT", "INTERSECT", "USING", "WHEN", "VALUES", "SELECT", "FOR", "CONNECT", "START", "OFFSET", "FETCH", "PARTITION", "FORCE", "USE", "IGNORE",
		"WITH", "RETURNING", "WINDOW", "STRAIGHT_JOIN", "AND", "OR", "FROM", "DEFAULT", "INSERT", "UPDATE", "DELETE", "TABLESAMPLE", "PIVOT", "UNPIVOT");
	/** 테이블 이름이 올 자리에 와도 이름이 아닌 낱말. 뒤에 진짜 이름이 옵니다 */
	private static final Set<String> BEFORE_TABLE = Set.of("ONLY", "LATERAL", "LOW_PRIORITY", "IGNORE", "QUICK", "DELAYED", "HIGH_PRIORITY");

	/** 테이블 이름(적힌 그대로) → 그 테이블의 것이 확실한 칸 */
	final Map<String, Set<String>> tables = new LinkedHashMap<String, Set<String>>();
	/** 실행할 때 정해지거나 다른 곳을 가리켜 대조할 수 없는 이름의 수 */
	int unknown;

	/** 괄호 하나 안의 상태 */
	private static final class Frame {
		boolean query;
		boolean insert;
		boolean merge;
		boolean inFrom;
		boolean inSet;
		boolean derived;
		String updateTable;
	}

	/** 별칭(대문자) → 테이블 이름들. 빈 목록이면 하위 질의의 별칭입니다 */
	private final Map<String, Set<String>> aliases = new LinkedHashMap<String, Set<String>>();
	private final Set<String> derived = new LinkedHashSet<String>();

	static SqlNames of(String sql) {
		SqlNames names = new SqlNames();
		names.read(plain(sql));
		return names;
	}

	/** 주석과 문자열을 지우고, 바인딩 변수(#{…})는 ?로, 실행할 때 정해지는 글자(${…})는 표시로 바꿉니다. */
	static String plain(String sql) {
		Matcher noise = NOISE.matcher(sql);
		StringBuilder kept = new StringBuilder();
		int from = 0;
		while (noise.find()) {
			kept.append(sql, from, noise.start()).append(noise.group().startsWith("'") ? "''" : " ");
			from = noise.end();
		}
		String text = kept.append(sql, from, sql.length()).toString();
		text = text.replaceAll("(?s)#\\{.*?\\}", " ? ").replaceAll("(?s)\\$\\{.*?\\}", String.valueOf(UNKNOWN));
		return text.replaceAll("#[A-Za-z_][\\w.\\[\\]:]*#", " ? ").replaceAll("\\$[A-Za-z_][\\w.\\[\\]]*\\$", String.valueOf(UNKNOWN));
	}

	private void read(String sql) {
		Matcher cte = CTE.matcher(sql);
		while (cte.find()) {
			this.derived.add(key(cte.group(1)));
		}
		List<String> tokens = new ArrayList<String>();
		Matcher matcher = TOKEN.matcher(sql);
		while (matcher.find()) {
			tokens.add(matcher.group().replaceAll("\\s+", ""));
		}
		List<String> qualified = new ArrayList<String>();
		Deque<Frame> stack = new ArrayDeque<Frame>();
		Frame frame = new Frame();
		boolean expectTable = false;
		for (int i = 0; i < tokens.size(); i++) {
			String token = tokens.get(i);
			String word = token.toUpperCase(Locale.ROOT);
			String next = i + 1 < tokens.size() ? tokens.get(i + 1) : "";
			if ("(".equals(token)) {
				Frame inner = new Frame();
				inner.derived = expectTable;
				stack.push(frame);
				frame = inner;
				expectTable = false;
				continue;
			}
			if (")".equals(token)) {
				boolean wasDerived = frame.derived;
				frame = stack.isEmpty() ? new Frame() : stack.pop();
				expectTable = false;
				if (wasDerived) {
					i = this.derivedAlias(tokens, i);
				}
				continue;
			}
			if (expectTable) {
				if (BEFORE_TABLE.contains(word) || "INTO".equals(word)) {
					continue;
				}
				expectTable = false;
				if (isName(token) && !NOT_ALIAS.contains(word)) {
					i = this.table(tokens, i, frame);
					if (i + 1 < tokens.size() && "(".equals(tokens.get(i + 1)) && frame.insert && !frame.query) {
						i = this.insertColumns(tokens, i + 1, token);
					}
					continue;
				}
			}
			switch (word) {
				case "SELECT":
				case "DELETE":
					frame.query = true;
					frame.inFrom = false;
					frame.inSet = false;
					break;
				case "INSERT":
				case "REPLACE":
					// REPLACE(…)는 글자 바꾸기 함수입니다
					frame.insert = frame.insert || !"(".equals(next);
					break;
				case "MERGE":
					frame.merge = true;
					break;
				case "INTO":
					expectTable = (frame.insert || frame.merge) && !frame.query;
					break;
				case "FROM":
					// EXTRACT(YEAR FROM X)처럼 함수 안의 FROM은 테이블을 가리키지 않습니다
					expectTable = frame.query || frame.updateTable != null;
					frame.inFrom = expectTable;
					frame.inSet = false;
					break;
				case "JOIN":
				case "STRAIGHT_JOIN":
					expectTable = true;
					break;
				case "USING":
					expectTable = frame.merge || frame.query && !"(".equals(next);
					break;
				case "UPDATE":
					// FOR UPDATE, ON DUPLICATE KEY UPDATE, DO UPDATE, MERGE의 THEN UPDATE는 테이블이 뒤에 오지 않습니다
					String before = i == 0 ? "" : tokens.get(i - 1).toUpperCase(Locale.ROOT);
					if (!frame.query && !frame.insert && !frame.merge && !Set.of("FOR", "KEY", "DO", "THEN").contains(before)) {
						expectTable = true;
						frame.updateTable = "";
					}
					break;
				case "SET":
					frame.inSet = frame.updateTable != null && !frame.updateTable.isEmpty();
					break;
				case "WHERE":
				case "GROUP":
				case "ORDER":
				case "HAVING":
				case "UNION":
				case "MINUS":
				case "EXCEPT":
				case "INTERSECT":
				case "ON":
				case "CONNECT":
				case "LIMIT":
					frame.inFrom = "ON".equals(word) && frame.inFrom;
					frame.inSet = false;
					break;
				case ",":
					// FROM A, B. 단 JOIN 조건 안의 쉼표는 괄호 안에만 있어 여기 오지 않습니다
					expectTable = frame.inFrom;
					break;
				default:
					if (!isName(token)) {
						break;
					}
					if (token.indexOf('.') > 0) {
						if (!"(".equals(next)) {
							qualified.add(token);
						}
					} else if (frame.inSet && "=".equals(next) && (",".equals(tokens.get(i - 1)) || "SET".equalsIgnoreCase(tokens.get(i - 1)))) {
						this.column(frame.updateTable, token);
					}
					break;
			}
		}
		for (String token : qualified) {
			this.qualifiedColumn(token);
		}
	}

	/** 테이블 이름 하나와 그 별칭을 담습니다. 마지막으로 읽은 토큰의 자리를 돌려줍니다. */
	private int table(List<String> tokens, int at, Frame frame) {
		String name = tokens.get(at);
		String next = at + 1 < tokens.size() ? tokens.get(at + 1) : "";
		boolean function = "(".equals(next) && !(frame.insert && !frame.query);
		boolean elsewhere = "@".equals(next) || function || name.indexOf(UNKNOWN) >= 0;
		int last = at;
		if ("@".equals(next)) {
			last = Math.min(at + 2, tokens.size() - 1);
		}
		if (function) {
			this.unknown++;
			return last;
		}
		String shown = clean(name);
		boolean known = !elsewhere && !this.derived.contains(key(name)) && !"DUAL".equalsIgnoreCase(shown);
		if (elsewhere) {
			this.unknown++;
		}
		if (known && !this.tables.containsKey(shown)) {
			this.tables.put(shown, new LinkedHashSet<String>());
		}
		String target = known ? shown : null;
		this.alias(key(shown.substring(shown.lastIndexOf('.') + 1)), target);
		if (frame.updateTable != null && frame.updateTable.isEmpty()) {
			frame.updateTable = known ? shown : null;
		}
		int alias = last + 1;
		if (alias < tokens.size() && "AS".equalsIgnoreCase(tokens.get(alias))) {
			alias++;
		}
		if (alias < tokens.size() && isName(tokens.get(alias)) && tokens.get(alias).indexOf('.') < 0 && !NOT_ALIAS.contains(tokens.get(alias).toUpperCase(Locale.ROOT))) {
			this.alias(key(tokens.get(alias)), target);
			last = alias;
		}
		return last;
	}

	/** 하위 질의의 별칭을 적어 둡니다. 그 별칭의 칸은 대조하지 않습니다. */
	private int derivedAlias(List<String> tokens, int at) {
		int alias = at + 1;
		if (alias < tokens.size() && "AS".equalsIgnoreCase(tokens.get(alias))) {
			alias++;
		}
		if (alias < tokens.size() && isName(tokens.get(alias)) && !NOT_ALIAS.contains(tokens.get(alias).toUpperCase(Locale.ROOT))) {
			this.alias(key(tokens.get(alias)), null);
			return alias;
		}
		return at;
	}

	/** target이 null이면 어느 테이블인지 모르는 별칭입니다. 한 번이라도 모르는 것이 섞이면 그 별칭은 보지 않습니다. */
	private void alias(String alias, String target) {
		if (target == null) {
			this.derived.add(alias);
			return;
		}
		if (!this.aliases.containsKey(alias)) {
			this.aliases.put(alias, new LinkedHashSet<String>());
		}
		this.aliases.get(alias).add(target);
	}

	/** INSERT INTO T (A, B, …)의 칸 목록을 담습니다. 괄호 안이 SELECT면 칸 목록이 아닙니다. */
	private int insertColumns(List<String> tokens, int open, String table) {
		List<String> columns = new ArrayList<String>();
		int at = open + 1;
		while (at < tokens.size() && !")".equals(tokens.get(at))) {
			String token = tokens.get(at);
			if ("(".equals(token) || "SELECT".equalsIgnoreCase(token) || "WITH".equalsIgnoreCase(token)) {
				return open - 1;
			}
			if (isName(token)) {
				columns.add(token);
			}
			at++;
		}
		for (String column : columns) {
			this.column(clean(table), column);
		}
		return Math.min(at, tokens.size() - 1);
	}

	private void qualifiedColumn(String token) {
		String text = clean(token);
		int dot = text.lastIndexOf('.');
		String owner = text.substring(0, dot);
		String column = text.substring(dot + 1);
		Set<String> targets = this.aliases.get(key(owner.substring(owner.lastIndexOf('.') + 1)));
		if (targets == null || targets.size() != 1 || this.derived.contains(key(owner.substring(owner.lastIndexOf('.') + 1)))) {
			// 같은 별칭을 여러 테이블에 쓰면 어느 것의 칸인지 알 수 없습니다
			return;
		}
		this.column(targets.iterator().next(), column);
	}

	private void column(String table, String column) {
		String name = clean(column);
		name = name.substring(name.lastIndexOf('.') + 1);
		if (table == null || !this.tables.containsKey(table) || "*".equals(name) || name.isEmpty()) {
			return;
		}
		if (name.indexOf(UNKNOWN) >= 0) {
			this.unknown++;
			return;
		}
		this.tables.get(table).add(name);
	}

	/** 이름으로 볼 수 있는 토큰인가. 숫자로 시작하는 것은 값입니다. */
	private static boolean isName(String token) {
		char first = token.charAt(0);
		return Character.isLetter(first) || first == '_' || first == '`' || first == '"' || first == '[' || first == UNKNOWN;
	}

	private static String clean(String name) {
		return name.replaceAll("[`\"\\[\\]]", "");
	}

	private static String key(String name) {
		return clean(name).toUpperCase(Locale.ROOT);
	}

}
