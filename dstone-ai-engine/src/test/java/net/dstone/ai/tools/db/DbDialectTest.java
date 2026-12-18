package net.dstone.ai.tools.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * DB 종류별 조회 문장과 통계 해석을 DB 없이 확인합니다.
 * 핵심은 "읽는 양을 안쪽에서 막는가"입니다. LIMIT/ROWNUM이 GROUP BY 바깥이 아니라 안쪽 문장에 있어야 합니다.
 * </pre>
 */
class DbDialectTest {

	private static final String TABLE = "\"APP\".\"CUSTOMER\"";
	private static final String COLUMN = "\"STATUS_CD\"";

	@Test
	void DB_종류를_제품_이름으로_알아낸다() {
		assertThat(DbDialect.of("MySQL").kind).isEqualTo(DbDialect.Kind.MYSQL);
		assertThat(DbDialect.of("PostgreSQL").kind).isEqualTo(DbDialect.Kind.POSTGRESQL);
		assertThat(DbDialect.of("Oracle").kind).isEqualTo(DbDialect.Kind.ORACLE);
		assertThat(DbDialect.of("MariaDB").kind).isEqualTo(DbDialect.Kind.LIMIT_OTHER);
		assertThat(DbDialect.of("H2").kind).isEqualTo(DbDialect.Kind.LIMIT_OTHER);
		// 모르는 DB는 읽는 양을 막을 방법이 없으니 null
		assertThat(DbDialect.of("Microsoft SQL Server")).isNull();
		assertThat(DbDialect.of(null)).isNull();
	}

	@Test
	void 표본_분포는_LIMIT을_안쪽_문장에_건다() {
		String mysql = DbDialect.of("MySQL").sampleDistribution(TABLE, COLUMN, 10000);
		assertThat(mysql).isEqualTo("SELECT COL_VALUE, COUNT(*) AS ROW_COUNT FROM (SELECT \"STATUS_CD\" AS COL_VALUE FROM \"APP\".\"CUSTOMER\" LIMIT 10000) s GROUP BY COL_VALUE ORDER BY COUNT(*) DESC");
		assertThat(DbDialect.of("PostgreSQL").sampleDistribution(TABLE, COLUMN, 500)).contains("FROM \"APP\".\"CUSTOMER\" LIMIT 500) s GROUP BY");
		// 바깥(GROUP BY 뒤)에는 LIMIT이 없다. 있으면 DB가 다 읽은 뒤에 자르는 것이다
		assertThat(mysql).doesNotEndWith("LIMIT 10000");
	}

	@Test
	void Oracle은_ROWNUM을_안쪽_문장에_건다() {
		String oracle = DbDialect.of("Oracle").sampleDistribution(TABLE, COLUMN, 10000);
		assertThat(oracle).isEqualTo("SELECT COL_VALUE, COUNT(*) AS ROW_COUNT FROM (SELECT \"STATUS_CD\" AS COL_VALUE FROM \"APP\".\"CUSTOMER\" WHERE ROWNUM <= 10000) s GROUP BY COL_VALUE ORDER BY COUNT(*) DESC");
		assertThat(oracle).doesNotContain("LIMIT");
	}

	@Test
	void 값_하나를_찾는_문장은_한_건만_찾고_멈춘다() {
		DbDialect mysql = DbDialect.of("MySQL");
		assertThat(mysql.probeAll(TABLE, COLUMN, "90")).isEqualTo("SELECT 1 AS FOUND FROM \"APP\".\"CUSTOMER\" WHERE \"STATUS_CD\" = '90' LIMIT 1");
		assertThat(mysql.probeAll(TABLE, COLUMN, null)).isEqualTo("SELECT 1 AS FOUND FROM \"APP\".\"CUSTOMER\" WHERE \"STATUS_CD\" IS NULL LIMIT 1");
		assertThat(mysql.probeSample(TABLE, COLUMN, "90", 100))
			.isEqualTo("SELECT 1 AS FOUND FROM (SELECT \"STATUS_CD\" AS COL_VALUE FROM \"APP\".\"CUSTOMER\" LIMIT 100) s WHERE s.COL_VALUE = '90' LIMIT 1");

		DbDialect oracle = DbDialect.of("Oracle");
		assertThat(oracle.probeAll(TABLE, COLUMN, "90")).isEqualTo("SELECT 1 AS FOUND FROM \"APP\".\"CUSTOMER\" WHERE \"STATUS_CD\" = '90' AND ROWNUM <= 1");
		assertThat(oracle.probeSample(TABLE, COLUMN, null, 100))
			.isEqualTo("SELECT 1 AS FOUND FROM (SELECT \"STATUS_CD\" AS COL_VALUE FROM \"APP\".\"CUSTOMER\" WHERE ROWNUM <= 100) s WHERE s.COL_VALUE IS NULL AND ROWNUM <= 1");
	}

	@Test
	void 값에_따옴표_역슬래시_제어문자가_있으면_받지_않는다() {
		assertThat(DbDialect.literal("90")).isEqualTo("'90'");
		assertThat(DbDialect.literal("정상")).isEqualTo("'정상'");
		assertLiteralRejected("a'b");
		assertLiteralRejected("a\\b");
		assertLiteralRejected("a\nb");
	}

	@Test
	void 통계_조회는_이름을_따옴표로_감싼_글자로만_넣는다() {
		try {
			DbDialect.of("PostgreSQL").statsHeadSql("public", "t'; DROP TABLE x; --", "c");
			fail("따옴표가 든 이름은 거부해야 합니다");
		} catch (IllegalArgumentException expected) {
			// 거부됨
		}
		assertThat(DbDialect.of("PostgreSQL").statsHeadSql("public", "customer", "status_cd")).contains("s.attname = 'status_cd'").contains("pg_stats");
		assertThat(DbDialect.of("MySQL").statsHeadSql("app", "customer", "status_cd")).contains("COLUMN_STATISTICS");
		assertThat(DbDialect.of("Oracle").statsHeadSql("APP", "CUSTOMER", "STATUS_CD")).contains("ALL_TAB_COL_STATISTICS");
		assertThat(DbDialect.of("H2").hasStatistics()).isFalse();
	}

	@Test
	void 값_목록을_줄_수_있는_통계만_쓴다() {
		assertThat(DbDialect.of("PostgreSQL").usableStat("MOST_COMMON")).isTrue();
		assertThat(DbDialect.of("MySQL").usableStat("singleton")).isTrue();
		assertThat(DbDialect.of("MySQL").usableStat("equi-height")).isFalse();
		assertThat(DbDialect.of("Oracle").usableStat("FREQUENCY")).isTrue();
		assertThat(DbDialect.of("Oracle").usableStat("TOP-FREQUENCY")).isTrue();
		assertThat(DbDialect.of("Oracle").usableStat("NONE")).isFalse();
		assertThat(DbDialect.of("Oracle").usableStat("HEIGHT BALANCED")).isFalse();
		assertThat(DbDialect.of("Oracle").usableStat(null)).isFalse();
	}

	@Test
	void PostgreSQL_통계는_비율이_그대로_값의_비율이다() {
		List<DbDialect.StatValue> values = DbDialect.of("PostgreSQL").statValues(rows(row("10", null, "0.87"), row("90", null, "0.10"), row("20", null, "0.0001")), 0.002, false);
		assertThat(values).hasSize(3);
		assertThat(values.get(0).label).isEqualTo("10");
		assertThat(values.get(0).ratio).isEqualTo(0.87);
		assertThat(values.get(2).label).isEqualTo("20");
	}

	@Test
	void MySQL_통계는_누적_비율의_차이를_값의_비율로_바꾸고_문자열은_되돌린다() {
		// 값 "정상"(6자리 base64), 코드 20 숫자, 누적 0.7 -> 0.9 -> 0.98
		String encoded = "base64:type254:" + java.util.Base64.getEncoder().encodeToString("정상".getBytes(java.nio.charset.StandardCharsets.UTF_8));
		List<DbDialect.StatValue> values = DbDialect.of("MySQL").statValues(rows(row(encoded, null, "0.7"), row("20", null, "0.9"), row("90", null, "0.98")), 0.02, false);
		assertThat(values).hasSize(3);
		assertThat(values.get(0).label).isEqualTo("정상");
		assertThat(values.get(0).ratio).isEqualTo(0.7);
		// 비율이 큰 값부터 정렬된다: 정상 0.7, 20이 0.9-0.7=0.2, 90이 0.98-0.9=0.08
		assertThat(values.get(1).label).isEqualTo("20");
		assertThat(values.get(1).ratio).isBetween(0.1999, 0.2001);
		assertThat(values.get(2).label).isEqualTo("90");
		assertThat(values.get(2).ratio).isBetween(0.0799, 0.0801);
		assertThat(DbDialect.decodeMysql("30")).isEqualTo("30");
		assertThat(DbDialect.decodeMysql("base64:type254:@@@")).isEqualTo("base64:type254:@@@");
	}

	@Test
	void Oracle_통계는_누적_건수의_차이를_전체_행_중_비율로_바꾼다() {
		// 빈 값 비율 10%, 값이 있는 행 중 누적 건수 800 -> 900 -> 1000
		List<DbDialect.StatValue> values = DbDialect.of("Oracle").statValues(rows(row("10", null, "800"), row("20", null, "900"), row("90", null, "1000")), 0.1, false);
		assertThat(values).hasSize(3);
		assertThat(values.get(0).label).isEqualTo("10");
		// 800/1000 * (1 - 0.1) = 0.72
		assertThat(values.get(0).ratio).isBetween(0.7199, 0.7201);
	}

	@Test
	void Oracle_글자_컬럼의_값이_글자로_없으면_통계를_쓰지_않는다() {
		// ENDPOINT_ACTUAL_VALUE가 없으면 ENDPOINT_VALUE는 글자를 숫자로 바꾼 값이라 뜻이 없다
		List<String[]> encodedOnly = rows(row(null, "3.4E+35", "500"), row(null, "3.5E+35", "1000"));
		assertThat(DbDialect.of("Oracle").statValues(encodedOnly, 0, false)).isNull();
		// 숫자 컬럼이면 ENDPOINT_VALUE가 곧 값이다
		List<DbDialect.StatValue> numeric = DbDialect.of("Oracle").statValues(encodedOnly, 0, true);
		assertThat(numeric).hasSize(2);
		assertThat(numeric.get(0).label).isEqualTo("3.4E+35");
	}

	@Test
	void 읽을_수_없는_통계는_null() {
		assertThat(DbDialect.of("PostgreSQL").statValues(null, 0, false)).isNull();
		assertThat(DbDialect.of("PostgreSQL").statValues(new ArrayList<String[]>(), 0, false)).isNull();
		assertThat(DbDialect.of("PostgreSQL").statValues(rows(row("10", null, "abc")), 0, false)).isNull();
		assertThat(DbDialect.of("Oracle").statValues(rows(row("10", null, "0")), 0, false)).isNull();
	}

	private static void assertLiteralRejected(String value) {
		try {
			DbDialect.literal(value);
			fail("쓸 수 없는 글자가 든 값은 거부해야 합니다: " + value);
		} catch (IllegalArgumentException expected) {
			// 거부됨
		}
	}

	private static String[] row(String value, String alt, String weight) {
		return new String[] { value, alt, weight };
	}

	private static List<String[]> rows(String[]... rows) {
		List<String[]> list = new ArrayList<String[]>();
		for (String[] row : rows) {
			list.add(row);
		}
		return list;
	}
}
