package net.dstone.knowledge.analysis.common;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <pre>
 * SQL 글에서 어떤 컬럼을 고정값과 견주는 줄을 찾습니다.
 *   D.STATUS = '30'   A.STATUS IN ('10', '20')   '30' = D.STATUS   DECODE(STATUS, '30', ...)   CASE STATUS WHEN '30'
 * 코드값이 새로 생겼을 때 그 값이 말없이 빠지거나 들어가는 자리입니다.
 *
 * 넣지 않는 것: 파라미터(#{...})나 다른 컬럼과 견주는 조건(새 값도 그대로 통한다), UPDATE 의 SET(거르는 것이 아니라 쓰는 것이다).
 * 글로만 찾으므로 같은 이름의 컬럼이 한 SQL에 둘 있으면 둘 다 나옵니다.
 * </pre>
 */
public final class SqlColumnCondition {

	private static final String OPERATOR = "(?:=|<>|!=|\\^=|<=|>=|<|>|(?:NOT\\s+)?IN\\b|(?:NOT\\s+)?LIKE\\b|(?:NOT\\s+)?BETWEEN\\b)";

	/** IN ( 나 CASE 가 다음 줄로 이어질 때 이어 볼 줄 수 */
	private static final int MAX_JOIN = 5;

	private SqlColumnCondition() {
	}

	/** 그 컬럼을 고정값과 견주는 줄들(앞뒤 공백을 뗀 것, 나온 차례대로) */
	public static List<String> find(String sql, String column) {
		List<String> found = new ArrayList<String>();
		if (sql == null || column == null || column.trim().length() == 0) {
			return found;
		}
		String name = "(?<![\\w$])" + Pattern.quote(column.trim()) + "(?![\\w$])";
		// 컬럼 뒤에 닫는 괄호나 NVL 의 기본값(, 'x')이 올 수 있다
		Pattern after = Pattern.compile(name + "\\s*(?:,\\s*(?:'[^']*'|\\d+)\\s*)?\\)*\\s*" + OPERATOR + "\\s*(?:'|\\d|\\(\\s*(?:'|\\d))", Pattern.CASE_INSENSITIVE);
		Pattern before = Pattern.compile("(?:'|\\b\\d+)\\s*(?:=|<>|!=|\\^=|<=|>=|<|>)\\s*(?:\\w+\\s*\\(\\s*)?(?:[\\w$]+\\.)*" + name, Pattern.CASE_INSENSITIVE);
		Pattern branch = Pattern.compile("(?:\\bDECODE\\s*\\(|\\bCASE\\s)\\s*(?:\\w+\\s*\\(\\s*)?(?:[\\w$]+\\.)*" + name + "[^;]*?(?:'|\\d)", Pattern.CASE_INSENSITIVE);
		Pattern open = Pattern.compile(name + "\\s*\\)*\\s*(?:NOT\\s+)?IN\\s*\\(?\\s*$|(?:\\bDECODE\\s*\\(|\\bCASE\\s)\\s*(?:[\\w$]+\\.)*" + name + "\\s*,?\\s*$", Pattern.CASE_INSENSITIVE);
		Pattern mentions = Pattern.compile(name, Pattern.CASE_INSENSITIVE);

		String[] lines = withoutSet(sql).split("\\r?\\n", -1);
		for (int i = 0; i < lines.length; i++) {
			String line = lines[i].trim();
			if (!mentions.matcher(line).find()) {
				continue;
			}
			if (open.matcher(line).find()) {
				StringBuilder joined = new StringBuilder(line);
				for (int k = 1; k <= MAX_JOIN && i + k < lines.length && joined.indexOf("'") < 0; k++) {
					joined.append(' ').append(lines[i + k].trim());
				}
				line = joined.toString();
			}
			if ((after.matcher(line).find() || before.matcher(line).find() || branch.matcher(line).find()) && !found.contains(line)) {
				found.add(line);
			}
		}
		return found;
	}

	/** UPDATE 문이면 SET 부분을 지웁니다. 줄 수는 그대로 둡니다 */
	private static String withoutSet(String sql) {
		Matcher update = Pattern.compile("^\\s*(?:/\\*.*?\\*/\\s*)*UPDATE\\b", Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(sql);
		if (!update.find()) {
			return sql;
		}
		Matcher set = Pattern.compile("\\bSET\\b", Pattern.CASE_INSENSITIVE).matcher(sql);
		if (!set.find(update.end())) {
			return sql;
		}
		Matcher where = Pattern.compile("\\bWHERE\\b", Pattern.CASE_INSENSITIVE).matcher(sql);
		int end = where.find(set.end()) ? where.start() : sql.length();
		return sql.substring(0, set.start()) + sql.substring(set.start(), end).replaceAll("[^\\n]", " ") + sql.substring(end);
	}

}
