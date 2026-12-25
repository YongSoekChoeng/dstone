package net.dstone.ai.tools.db;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <pre>
 * DB 종류(MySQL, PostgreSQL, Oracle)마다 달라지는 조회 문장을 만듭니다. DB에 접속하지 않는 순수 클래스입니다.
 *
 * 하는 일은 세 가지입니다.
 *   1. 표본 조회: 앞쪽 N건만 읽는 문장. MySQL/PostgreSQL은 LIMIT, Oracle은 ROWNUM
 *   2. 하나만 찾고 멈추는 확인 문장: 어떤 값이 있는지 볼 때. 같은 방식으로 한 건만 찾고 끝낸다
 *   3. DB가 이미 모아 둔 통계를 읽는 문장과, 그 결과를 "값, 비율"로 바꾸는 일
 *
 * 왜 따로 두나: 대용량 테이블에서 GROUP BY나 COUNT(*)를 그대로 보내면 DB가 테이블 전체를 읽습니다.
 * 결과를 몇 줄로 자르는 것(JDBC setMaxRows)은 다 읽은 뒤의 일이라 읽는 양을 줄이지 못합니다.
 * 그래서 읽는 쪽에서 먼저 N건으로 막고, 그 위에서 묶습니다.
 *
 * 테이블·컬럼 이름은 호출하는 쪽이 DB 메타데이터에서 찾은 것(따옴표로 감싼 것)만 넘깁니다. LLM이 쓴 글자를 그대로 넣지 않습니다.
 * 값은 literal()로 한 번 더 걸러서 넣습니다.
 * </pre>
 */
final class DbDialect {

	/** 지원하는 DB 종류. LIMIT_OTHER는 LIMIT 문법만 같은 DB(H2, MariaDB)로, 통계는 읽지 않는다 */
	enum Kind {
		MYSQL, POSTGRESQL, ORACLE, LIMIT_OTHER
	}

	/** 통계에서 읽은 값 하나와, 전체 행 중 그 값의 비율(0~1) */
	static final class StatValue {
		final String label;
		final double ratio;

		StatValue(String label, double ratio) {
			this.label = label;
			this.ratio = ratio;
		}
	}

	/** 조회 오류에서 읽은 "없는 테이블·열"입니다. 오류 글에 이름이 없으면 name이 null입니다. */
	static final class Missing {
		final boolean table;
		final String name;

		Missing(boolean table, String name) {
			this.table = table;
			this.name = name;
		}
	}

	private static final Pattern MYSQL_NO_TABLE = Pattern.compile("Table '([^']+)' doesn't exist");
	private static final Pattern MYSQL_NO_COLUMN = Pattern.compile("Unknown column '([^']+)'");
	private static final Pattern POSTGRESQL_NO_TABLE = Pattern.compile("relation \"([^\"]+)\" does not exist");
	private static final Pattern POSTGRESQL_NO_COLUMN = Pattern.compile("column \"?([\\w$.]+)\"? does not exist");
	private static final Pattern ORACLE_NO_TABLE = Pattern.compile("ORA-00942");
	private static final Pattern ORACLE_NO_COLUMN = Pattern.compile("ORA-00904: (?:\"[^\"]*\"\\.)*\"([^\"]+)\"");

	/**
	 * 조회 오류 글이 "없는 테이블"이나 "없는 열"인지 봅니다. 아니거나 모르는 DB 종류면 null입니다.
	 *
	 * @param message 드라이버의 오류 글
	 */
	Missing missing(String message) {
		if (message == null) {
			return null;
		}
		Pattern table;
		Pattern column;
		if (this.kind == Kind.MYSQL) {
			table = MYSQL_NO_TABLE;
			column = MYSQL_NO_COLUMN;
		} else if (this.kind == Kind.POSTGRESQL) {
			table = POSTGRESQL_NO_TABLE;
			column = POSTGRESQL_NO_COLUMN;
		} else if (this.kind == Kind.ORACLE) {
			table = ORACLE_NO_TABLE;
			column = ORACLE_NO_COLUMN;
		} else {
			return null;
		}
		Matcher matcher = column.matcher(message);
		if (matcher.find()) {
			return new Missing(false, matcher.group(1));
		}
		matcher = table.matcher(message);
		if (matcher.find()) {
			return new Missing(true, matcher.groupCount() > 0 ? matcher.group(1) : null);
		}
		return null;
	}

	/** MySQL 히스토그램은 문자열 값을 "base64:type254:내용" 모양으로 적어 둔다 */
	private static final Pattern MYSQL_ENCODED = Pattern.compile("^base64:type\\d+:(.*)$", Pattern.DOTALL);

	final Kind kind;

	private DbDialect(Kind kind) {
		this.kind = kind;
	}

	/**
	 * JDBC가 알려 주는 DB 제품 이름으로 종류를 정한다.
	 *
	 * @param productName DatabaseMetaData.getDatabaseProductName()
	 * @return 지원하지 않는 DB면 null. 이때는 읽는 양을 막을 방법이 없으므로 분포 조회를 하지 않는다
	 */
	static DbDialect of(String productName) {
		if (productName == null) {
			return null;
		}
		String name = productName.toLowerCase(Locale.ROOT);
		// MariaDB는 제품 이름에 mysql이 안 들어가지만, 먼저 걸러 둔다
		if (name.contains("mariadb") || name.equals("h2")) {
			return new DbDialect(Kind.LIMIT_OTHER);
		}
		if (name.contains("mysql")) {
			return new DbDialect(Kind.MYSQL);
		}
		if (name.contains("postgres")) {
			return new DbDialect(Kind.POSTGRESQL);
		}
		if (name.contains("oracle")) {
			return new DbDialect(Kind.ORACLE);
		}
		return null;
	}

	/** DB가 모아 둔 통계를 읽을 수 있는 종류인가 */
	boolean hasStatistics() {
		return this.kind != Kind.LIMIT_OTHER;
	}

	/* ============================== 표본 조회 ============================== */

	/** 집계 조회를 거절할 때 알려 주는, 행 수를 막고 다시 쓰는 방법 */
	static String boundedHint(int rows) {
		return "행 수를 막은 안쪽 조회 위에서 집계하세요. 예: SELECT COUNT(*) FROM (SELECT 1 FROM 테이블 WHERE 조건 LIMIT " + rows + ") s "
			+ "(Oracle은 LIMIT 대신 안쪽 WHERE에 AND ROWNUM <= " + rows + "). "
			+ "결과가 " + rows + "이면 더 있을 수 있습니다. 값이 있는지만 알면 되면 한 건만 찾으세요.";
	}

	/** 앞쪽 n건의 컬럼 값만 읽는 문장. 다른 문장의 안쪽에 넣어 쓴다 */
	String sample(String table, String column, int n) {
		if (this.kind == Kind.ORACLE) {
			return "SELECT " + column + " AS COL_VALUE FROM " + table + " WHERE ROWNUM <= " + n;
		}
		return "SELECT " + column + " AS COL_VALUE FROM " + table + " LIMIT " + n;
	}

	/** 표본의 행 수와 값이 있는 행 수 */
	String sampleCounts(String table, String column, int n) {
		return "SELECT COUNT(*) AS SAMPLE_ROWS, COUNT(COL_VALUE) AS NON_NULL_ROWS FROM (" + this.sample(table, column, n) + ") s";
	}

	/** 표본 안에서 값별 건수(많은 것부터) */
	String sampleDistribution(String table, String column, int n) {
		return "SELECT COL_VALUE, COUNT(*) AS ROW_COUNT FROM (" + this.sample(table, column, n) + ") s GROUP BY COL_VALUE ORDER BY COUNT(*) DESC";
	}

	/** 테이블 전체에서 그 값이 있는 행을 하나만 찾는 문장. 색인이 있는 컬럼에 쓴다 */
	String probeAll(String table, String column, String value) {
		return "SELECT 1 AS FOUND FROM " + table + " WHERE " + condition(column, value) + this.limitOne();
	}

	/** 앞쪽 n건 안에서만 그 값이 있는 행을 하나 찾는 문장. 색인이 없는 컬럼에 쓴다 */
	String probeSample(String table, String column, String value, int n) {
		return "SELECT 1 AS FOUND FROM (" + this.sample(table, column, n) + ") s WHERE " + condition("s.COL_VALUE", value) + this.limitOne();
	}

	/** 문장 끝에서 한 건만 받게 하는 부분. WHERE가 이미 있는 문장 뒤에 붙인다 */
	private String limitOne() {
		return this.kind == Kind.ORACLE ? " AND ROWNUM <= 1" : " LIMIT 1";
	}

	/** 비교 조건. value가 null이면 빈 값(NULL)을 찾는다 */
	static String condition(String column, String value) {
		return value == null ? column + " IS NULL" : column + " = " + literal(value);
	}

	/**
	 * <pre>
	 * 값을 따옴표로 감싼 글자로 만듭니다. 코드값·구분값이면 충분하므로 따옴표, 역슬래시, 제어문자가 든 값은 받지 않습니다.
	 * (MySQL은 역슬래시를 문자 이스케이프로 읽어서, 값 안의 역슬래시가 문장을 바꿀 수 있습니다)
	 * </pre>
	 *
	 * @throws IllegalArgumentException 쓸 수 없는 글자가 있을 때
	 */
	static String literal(String value) {
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			if (c == '\'' || c == '\\' || c < 0x20 || c == 0x7f) {
				throw new IllegalArgumentException("값에 따옴표, 역슬래시, 제어문자는 쓸 수 없습니다");
			}
		}
		return "'" + value + "'";
	}

	/* ============================== 통계 조회 ============================== */

	/** 테이블 전체 행 수의 추정치(한 행, ROW_ESTIMATE). 통계가 없으면 비어 있거나 0 이하 */
	String rowEstimateSql(String owner, String table) {
		switch (this.kind) {
			case POSTGRESQL:
				return "SELECT c.reltuples AS ROW_ESTIMATE FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = " + literal(owner)
					+ " AND c.relname = " + literal(table);
			case MYSQL:
				return "SELECT TABLE_ROWS AS ROW_ESTIMATE FROM information_schema.TABLES WHERE TABLE_SCHEMA = " + literal(owner) + " AND TABLE_NAME = " + literal(table);
			case ORACLE:
				return "SELECT NUM_ROWS AS ROW_ESTIMATE FROM ALL_TABLES WHERE OWNER = " + literal(owner) + " AND TABLE_NAME = " + literal(table);
			default:
				throw new IllegalStateException("통계를 읽을 수 없는 DB 종류입니다: " + this.kind);
		}
	}

	/**
	 * <pre>
	 * 컬럼 통계의 머리말(한 행). 열은 STAT_TYPE, NULL_RATIO(빈 값 비율 0~1), DISTINCT_COUNT, COLLECTED_AT(수집 시각)입니다.
	 * 통계가 없는 컬럼이면 한 행도 나오지 않습니다.
	 * </pre>
	 */
	String statsHeadSql(String owner, String table, String column) {
		switch (this.kind) {
			case POSTGRESQL:
				return "SELECT 'MOST_COMMON' AS STAT_TYPE, s.null_frac AS NULL_RATIO, s.n_distinct AS DISTINCT_COUNT, "
					+ "(SELECT MAX(GREATEST(t.last_analyze, t.last_autoanalyze)) FROM pg_stat_all_tables t WHERE t.schemaname = s.schemaname AND t.relname = s.tablename) AS COLLECTED_AT "
					+ "FROM pg_stats s WHERE s.schemaname = " + literal(owner) + " AND s.tablename = " + literal(table) + " AND s.attname = " + literal(column)
					+ " ORDER BY s.inherited DESC";
			case MYSQL:
				return "SELECT JSON_UNQUOTE(JSON_EXTRACT(cs.HISTOGRAM, '$.\"histogram-type\"')) AS STAT_TYPE, JSON_EXTRACT(cs.HISTOGRAM, '$.\"null-values\"') AS NULL_RATIO, "
					+ "JSON_LENGTH(JSON_EXTRACT(cs.HISTOGRAM, '$.buckets')) AS DISTINCT_COUNT, JSON_UNQUOTE(JSON_EXTRACT(cs.HISTOGRAM, '$.\"last-updated\"')) AS COLLECTED_AT "
					+ "FROM information_schema.COLUMN_STATISTICS cs WHERE cs.SCHEMA_NAME = " + literal(owner) + " AND cs.TABLE_NAME = " + literal(table)
					+ " AND cs.COLUMN_NAME = " + literal(column);
			case ORACLE:
				return "SELECT c.HISTOGRAM AS STAT_TYPE, c.NUM_NULLS / NULLIF((SELECT t.NUM_ROWS FROM ALL_TABLES t WHERE t.OWNER = c.OWNER AND t.TABLE_NAME = c.TABLE_NAME), 0) AS NULL_RATIO, "
					+ "c.NUM_DISTINCT AS DISTINCT_COUNT, TO_CHAR(c.LAST_ANALYZED, 'YYYY-MM-DD HH24:MI') AS COLLECTED_AT "
					+ "FROM ALL_TAB_COL_STATISTICS c WHERE c.OWNER = " + literal(owner) + " AND c.TABLE_NAME = " + literal(table) + " AND c.COLUMN_NAME = " + literal(column);
			default:
				throw new IllegalStateException("통계를 읽을 수 없는 DB 종류입니다: " + this.kind);
		}
	}

	/** 머리말의 STAT_TYPE으로 보아 값 목록을 읽을 수 있는 통계인가 */
	boolean usableStat(String statType) {
		if (statType == null) {
			return false;
		}
		switch (this.kind) {
			case POSTGRESQL:
				return true;
			case MYSQL:
				// 값마다 한 칸인 히스토그램만 값 목록이 된다(구간으로 나눈 것은 값이 아니다)
				return "singleton".equals(statType);
			case ORACLE:
				return "FREQUENCY".equals(statType) || "TOP-FREQUENCY".equals(statType);
			default:
				return false;
		}
	}

	/**
	 * <pre>
	 * 값 목록. 열은 VAL, VAL_ALT, WEIGHT입니다.
	 *   PostgreSQL  VAL = 많이 나오는 값, WEIGHT = 그 값의 비율
	 *   MySQL       VAL = 히스토그램 값, WEIGHT = 누적 비율
	 *   Oracle      VAL = 값(글자 컬럼), VAL_ALT = 값(숫자 컬럼), WEIGHT = 누적 건수
	 * </pre>
	 */
	String statsValuesSql(String owner, String table, String column) {
		switch (this.kind) {
			case POSTGRESQL:
				return "SELECT v.val AS VAL, NULL AS VAL_ALT, f.freq AS WEIGHT FROM pg_stats s "
					+ "CROSS JOIN LATERAL unnest(s.most_common_vals::text::text[]) WITH ORDINALITY AS v(val, i) "
					+ "JOIN LATERAL unnest(s.most_common_freqs) WITH ORDINALITY AS f(freq, j) ON f.j = v.i "
					+ "WHERE s.schemaname = " + literal(owner) + " AND s.tablename = " + literal(table) + " AND s.attname = " + literal(column)
					+ " AND s.inherited = (SELECT bool_or(x.inherited) FROM pg_stats x WHERE x.schemaname = s.schemaname AND x.tablename = s.tablename AND x.attname = s.attname)"
					+ " ORDER BY f.freq DESC";
			case MYSQL:
				return "SELECT j.val AS VAL, NULL AS VAL_ALT, j.cum AS WEIGHT FROM information_schema.COLUMN_STATISTICS cs, "
					+ "JSON_TABLE(JSON_EXTRACT(cs.HISTOGRAM, '$.buckets'), '$[*]' COLUMNS (val VARCHAR(255) PATH '$[0]', cum DOUBLE PATH '$[1]')) AS j "
					+ "WHERE cs.SCHEMA_NAME = " + literal(owner) + " AND cs.TABLE_NAME = " + literal(table) + " AND cs.COLUMN_NAME = " + literal(column) + " ORDER BY j.cum";
			case ORACLE:
				return "SELECT h.ENDPOINT_ACTUAL_VALUE AS VAL, TO_CHAR(h.ENDPOINT_VALUE) AS VAL_ALT, h.ENDPOINT_NUMBER AS WEIGHT FROM ALL_TAB_HISTOGRAMS h "
					+ "WHERE h.OWNER = " + literal(owner) + " AND h.TABLE_NAME = " + literal(table) + " AND h.COLUMN_NAME = " + literal(column) + " ORDER BY h.ENDPOINT_NUMBER";
			default:
				throw new IllegalStateException("통계를 읽을 수 없는 DB 종류입니다: " + this.kind);
		}
	}

	/**
	 * <pre>
	 * statsValuesSql의 결과 행을 "값, 전체 행 중 비율"로 바꿉니다. 비율이 큰 값부터 돌려줍니다.
	 *
	 * 읽을 수 없으면 null입니다(행이 없음, 숫자가 아닌 칸, Oracle에서 글자 컬럼의 값이 통계에 글자로 없음).
	 * Oracle은 글자 컬럼의 히스토그램 값을 숫자로 바꿔 저장하므로, 원래 글자(ENDPOINT_ACTUAL_VALUE)가 없으면
	 * 값을 알 수 없어 쓰지 않습니다. 모르는 값을 지어내는 것보다 표본을 읽는 쪽이 낫습니다.
	 * </pre>
	 *
	 * @param rows          VAL, VAL_ALT, WEIGHT 순서의 행
	 * @param nullRatio     빈 값 비율(0~1). 모르면 0
	 * @param numericColumn 숫자 컬럼인가(Oracle에서 VAL_ALT를 값으로 쓸 수 있는지)
	 */
	List<StatValue> statValues(List<String[]> rows, double nullRatio, boolean numericColumn) {
		if (rows == null || rows.isEmpty()) {
			return null;
		}
		List<StatValue> result = new ArrayList<StatValue>();
		try {
			double previous = 0;
			double total = 0;
			if (this.kind == Kind.ORACLE) {
				total = Double.parseDouble(rows.get(rows.size() - 1)[2]);
				if (total <= 0) {
					return null;
				}
			}
			for (String[] row : rows) {
				double weight = Double.parseDouble(row[2]);
				String label = row[0];
				double ratio;
				if (this.kind == Kind.POSTGRESQL) {
					ratio = weight;
				} else if (this.kind == Kind.MYSQL) {
					ratio = weight - previous;
					previous = weight;
					label = decodeMysql(label);
				} else {
					if (label == null) {
						if (!numericColumn || row[1] == null) {
							return null;
						}
						label = row[1];
					}
					// 누적 건수의 차이가 그 값의 건수. 빈 값을 뺀 행 중 비율이므로 전체 행 중 비율로 바꾼다
					ratio = (weight - previous) / total * (1 - nullRatio);
					previous = weight;
				}
				result.add(new StatValue(label == null ? "" : label, ratio));
			}
		} catch (NumberFormatException e) {
			return null;
		} catch (ArrayIndexOutOfBoundsException e) {
			return null;
		}
		Collections.sort(result, new Comparator<StatValue>() {
			@Override
			public int compare(StatValue a, StatValue b) {
				return Double.compare(b.ratio, a.ratio);
			}
		});
		return result;
	}

	/**
	 * <pre>
	 * MySQL 히스토그램의 "base64:type254:내용"을 원래 글자로 되돌린다. 그 모양이 아니면(숫자 등) 그대로 둔다.
	 * 히스토그램 JSON을 그대로 보면 문자열 값이 이 모양이지만, JSON_TABLE이 꺼내 주는 값은 이미 풀려 있다(MySQL 8.4에서 확인).
	 * 버전에 따라 풀리지 않고 오는 경우를 대비한 안전장치다.
	 * </pre>
	 */
	static String decodeMysql(String value) {
		if (value == null) {
			return null;
		}
		Matcher m = MYSQL_ENCODED.matcher(value);
		if (!m.matches()) {
			return value;
		}
		try {
			return new String(Base64.getDecoder().decode(m.group(1)), StandardCharsets.UTF_8);
		} catch (IllegalArgumentException e) {
			return value;
		}
	}
}
