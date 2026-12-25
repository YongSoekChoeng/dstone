package net.dstone.ai.tools.db;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * <pre>
 * 조회 문장의 집계(COUNT, SUM, MIN, MAX, AVG, GROUP BY, DISTINCT, 창 함수)가 행 수를 막은 입력 위에서만 돌게 합니다.
 *
 * 결과를 몇 줄로 자르는 것(setMaxRows, 바깥의 LIMIT)은 DB가 다 읽은 뒤의 일입니다. 대용량 테이블에서는 집계가 읽는 양을
 * 조건(WHERE)만으로 가늠할 수 없어서, 집계하는 SELECT의 FROM은 모두 행 수를 막은 안쪽 조회여야 합니다.
 * 행 수를 막았다고 보는 것: 안쪽 조회의 LIMIT / FETCH FIRST / TOP, 또는 WHERE의 ROWNUM 조건이며 그 수가 상한 이하일 때입니다.
 *
 * 문장 문법은 DbSqlGuard가 먼저 확인합니다. 여기서는 괄호 묶음만 따라가며 SELECT 블록마다 판단합니다.
 * </pre>
 */
final class DbAggregateGuard {

	private static final Set<String> FUNCTIONS = Set.of("COUNT", "SUM", "MIN", "MAX", "AVG", "GROUP_CONCAT", "STRING_AGG", "LISTAGG",
		"ARRAY_AGG", "STDDEV", "VARIANCE", "MEDIAN", "JSON_ARRAYAGG", "JSON_OBJECTAGG", "BOOL_AND", "BOOL_OR");

	/** FROM 절이 끝나는 낱말 */
	private static final Set<String> FROM_END = Set.of("WHERE", "GROUP", "ORDER", "HAVING", "LIMIT", "FETCH", "OFFSET", "WINDOW", "CONNECT", "START");

	private static final Set<String> SET_WORDS = Set.of("UNION", "INTERSECT", "EXCEPT", "MINUS");

	private DbAggregateGuard() {
	}

	/**
	 * @param sql     DbSqlGuard를 지난 조회 문장 하나
	 * @param maxRows 안쪽 조회가 읽어도 되는 최대 행 수
	 * @return 행 수를 막지 않은 입력을 집계하면 true
	 */
	static boolean aggregatesUnbounded(String sql, int maxRows) {
		Checker checker = new Checker(maxRows);
		checker.query(parse(tokens(sql)), new ArrayList<String>());
		return checker.found;
	}

	/** 낱말과 괄호, 쉼표로 나눕니다. 글자 상수와 주석은 버립니다. 따옴표로 감싼 이름은 낱말 하나입니다 */
	private static List<String> tokens(String sql) {
		List<String> result = new ArrayList<String>();
		int i = 0;
		int length = sql.length();
		while (i < length) {
			char c = sql.charAt(i);
			if (c == '\'') {
				i = closing(sql, i, '\'');
				result.add("''");
			} else if (c == '"' || c == '`') {
				int end = closing(sql, i, c);
				result.add(sql.substring(i, end));
				i = end;
			} else if (sql.startsWith("--", i) || c == '#') {
				int end = sql.indexOf('\n', i);
				i = end < 0 ? length : end + 1;
			} else if (sql.startsWith("/*", i)) {
				int end = sql.indexOf("*/", i + 2);
				i = end < 0 ? length : end + 2;
			} else if (Character.isLetterOrDigit(c) || c == '_' || c == '$') {
				int end = i;
				while (end < length && (Character.isLetterOrDigit(sql.charAt(end)) || "_$.".indexOf(sql.charAt(end)) >= 0)) {
					end++;
				}
				result.add(sql.substring(i, end).toUpperCase(Locale.ROOT));
				i = end;
			} else {
				if (!Character.isWhitespace(c)) {
					result.add(String.valueOf(c));
				}
				i++;
			}
		}
		return result;
	}

	/** 따옴표가 닫힌 다음 자리. 따옴표 두 개는 글자 하나로 봅니다 */
	private static int closing(String sql, int start, char quote) {
		int i = start + 1;
		while (i < sql.length()) {
			if (sql.charAt(i) == quote) {
				if (i + 1 < sql.length() && sql.charAt(i + 1) == quote) {
					i += 2;
					continue;
				}
				return i + 1;
			}
			i++;
		}
		return sql.length();
	}

	/** 괄호를 묶음(List)으로 바꿉니다 */
	private static List<Object> parse(List<String> tokens) {
		List<List<Object>> stack = new ArrayList<List<Object>>();
		stack.add(new ArrayList<Object>());
		for (String token : tokens) {
			if ("(".equals(token)) {
				List<Object> group = new ArrayList<Object>();
				stack.get(stack.size() - 1).add(group);
				stack.add(group);
			} else if (")".equals(token)) {
				if (stack.size() > 1) {
					stack.remove(stack.size() - 1);
				}
			} else {
				stack.get(stack.size() - 1).add(token);
			}
		}
		return stack.get(0);
	}

	/** 괄호 묶음이 하위 조회인가. ((SELECT ...) UNION (SELECT ...))처럼 겹친 것도 봅니다 */
	private static boolean isQuery(Object node) {
		if (!(node instanceof List<?>) || ((List<?>) node).isEmpty()) {
			return false;
		}
		Object first = ((List<?>) node).get(0);
		return "SELECT".equals(first) || "WITH".equals(first) || isQuery(first);
	}

	private static final class Checker {
		private final int maxRows;
		private boolean found;

		Checker(int maxRows) {
			this.maxRows = maxRows;
		}

		/**
		 * 조회 하나를 보고, 이 조회를 FROM에 쓰면 읽는 양이 막히는지 돌려줍니다.
		 *
		 * @param bounded 행 수가 막힌 WITH 이름들
		 */
		boolean query(List<?> nodes, List<String> bounded) {
			List<String> names = new ArrayList<String>(bounded);
			int start = 0;
			if (!nodes.isEmpty() && "WITH".equals(nodes.get(0))) {
				int i = 1;
				String name = null;
				while (i < nodes.size() && !"SELECT".equals(nodes.get(i))) {
					Object node = nodes.get(i);
					if (node instanceof String && !"AS".equals(node) && !",".equals(node) && !"RECURSIVE".equals(node)) {
						name = (String) node;
					} else if (isQuery(node) && this.query((List<?>) node, names)) {
						names.add(name);
					}
					i++;
				}
				start = i;
			}
			boolean result = true;
			List<Object> block = new ArrayList<Object>();
			for (int i = start; i <= nodes.size(); i++) {
				if (i == nodes.size() || SET_WORDS.contains(nodes.get(i))) {
					if (!block.isEmpty()) {
						result = this.block(block, names) && result;
					}
					block = new ArrayList<Object>();
				} else if (!"ALL".equals(nodes.get(i)) || !block.isEmpty()) {
					block.add(nodes.get(i));
				}
			}
			return result;
		}

		/** SELECT 블록 하나(또는 괄호로 감싼 조회) */
		private boolean block(List<Object> nodes, List<String> names) {
			if (nodes.size() > 0 && isQuery(nodes.get(0))) {
				// (SELECT ...) ORDER BY ... 모양
				return this.query((List<?>) nodes.get(0), names);
			}
			boolean aggregate = false;
			boolean rownum = false;
			boolean limited = false;
			boolean sourcesBounded = true;
			boolean inFrom = false;
			boolean expectSource = false;
			for (int i = 0; i < nodes.size(); i++) {
				Object node = nodes.get(i);
				Object next = i + 1 < nodes.size() ? nodes.get(i + 1) : null;
				if (node instanceof List<?>) {
					if (expectSource) {
						sourcesBounded = this.source((List<?>) node, names) && sourcesBounded;
						expectSource = false;
					} else {
						aggregate = this.expression((List<?>) node, names) || aggregate;
					}
					continue;
				}
				String word = (String) node;
				if ("FROM".equals(word) && !"DISTINCT".equals(i > 0 ? nodes.get(i - 1) : null)) {
					inFrom = true;
					expectSource = true;
					continue;
				}
				if (inFrom && ("JOIN".equals(word) || ",".equals(word))) {
					expectSource = true;
					continue;
				}
				if (FROM_END.contains(word)) {
					inFrom = false;
					expectSource = false;
				}
				if (expectSource) {
					if (!"LATERAL".equals(word)) {
						sourcesBounded = ("DUAL".equals(word) || names.contains(word)) && sourcesBounded;
						expectSource = false;
					}
					continue;
				}
				if (("GROUP".equals(word) && "BY".equals(next)) || "DISTINCT".equals(word) && !"FROM".equals(next)) {
					aggregate = true;
				} else if (("OVER".equals(word) || FUNCTIONS.contains(word)) && next instanceof List<?>) {
					aggregate = true;
				} else if ("ROWNUM".equals(word)) {
					rownum = this.within(nodes, i + 1, "<") || rownum;
				} else if ("LIMIT".equals(word) || "TOP".equals(word) || ("FETCH".equals(word) && ("FIRST".equals(next) || "NEXT".equals(next)))) {
					limited = this.limit(nodes, i + 1) || limited;
				}
			}
			// ROWNUM 조건은 같은 블록의 집계보다 먼저 걸립니다. LIMIT은 집계한 결과를 자를 뿐입니다
			if (aggregate && !sourcesBounded && !rownum) {
				this.found = true;
			}
			return sourcesBounded || rownum || limited;
		}

		/** FROM 자리의 괄호: 하위 조회이거나 괄호로 묶은 조인 */
		private boolean source(List<?> nodes, List<String> names) {
			if (isQuery(nodes)) {
				return this.query(nodes, names);
			}
			List<Object> joined = new ArrayList<Object>();
			joined.add("FROM");
			joined.addAll(nodes);
			return this.block(joined, names);
		}

		/** 식 안의 괄호: 하위 조회는 따로 보고, 그 밖은 안의 집계 함수를 찾습니다 */
		private boolean expression(List<?> nodes, List<String> names) {
			if (isQuery(nodes)) {
				this.query(nodes, names);
				return false;
			}
			boolean aggregate = false;
			for (int i = 0; i < nodes.size(); i++) {
				Object node = nodes.get(i);
				if (node instanceof List<?>) {
					aggregate = this.expression((List<?>) node, names) || aggregate;
				} else if ("DISTINCT".equals(node) || FUNCTIONS.contains(node) && i + 1 < nodes.size() && nodes.get(i + 1) instanceof List<?>) {
					aggregate = true;
				}
			}
			return aggregate;
		}

		/** ROWNUM < n, ROWNUM <= n */
		private boolean within(List<Object> nodes, int from, String operator) {
			if (from >= nodes.size() || !operator.equals(nodes.get(from))) {
				return false;
			}
			int at = from + 1;
			if (at < nodes.size() && "=".equals(nodes.get(at))) {
				at++;
			}
			return at < nodes.size() && this.number(nodes.get(at)) <= this.maxRows;
		}

		/** LIMIT n / LIMIT m, n / LIMIT n OFFSET m / TOP n / FETCH FIRST n. 건너뛰는 행도 읽으므로 더합니다 */
		private boolean limit(List<Object> nodes, int from) {
			int at = from;
			if (at < nodes.size() && ("FIRST".equals(nodes.get(at)) || "NEXT".equals(nodes.get(at)))) {
				at++;
			}
			if (at >= nodes.size()) {
				return false;
			}
			long total = this.number(nodes.get(at));
			if (at + 2 < nodes.size() && (",".equals(nodes.get(at + 1)) || "OFFSET".equals(nodes.get(at + 1)))) {
				total += this.number(nodes.get(at + 2));
			}
			return total <= this.maxRows;
		}

		/** 숫자가 아니면(바인드 변수 등) 상한보다 큰 것으로 봅니다 */
		private long number(Object node) {
			if (node instanceof String && ((String) node).matches("\\d{1,12}")) {
				return Long.parseLong((String) node);
			}
			return Integer.MAX_VALUE + 1L;
		}
	}
}
