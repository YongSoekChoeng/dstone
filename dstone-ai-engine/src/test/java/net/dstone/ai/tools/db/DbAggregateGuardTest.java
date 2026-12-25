package net.dstone.ai.tools.db;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** 집계는 행 수를 막은 안쪽 조회 위에서만 통과한다 */
public class DbAggregateGuardTest {

	private static void rejected(String sql) {
		assertThat(DbAggregateGuard.aggregatesUnbounded(sql, 1000)).as(sql).isTrue();
	}

	private static void allowed(String sql) {
		assertThat(DbAggregateGuard.aggregatesUnbounded(sql, 1000)).as(sql).isFalse();
	}

	@Test
	void 테이블을_바로_집계하면_거절한다() {
		rejected("SELECT COUNT(*) FROM T");
		rejected("SELECT COUNT(*) FROM T WHERE A = 'x'");
		rejected("SELECT A, COUNT(*) FROM T WHERE B = 1 GROUP BY A HAVING COUNT(*) >= 2 ORDER BY 2 DESC LIMIT 5");
		rejected("SELECT DISTINCT A FROM T LIMIT 5");
		rejected("SELECT MAX(A) FROM T");
		rejected("SELECT COALESCE(SUM(A), 0) FROM T");
		rejected("SELECT A, COUNT(*) OVER () FROM T LIMIT 5");
		rejected("SELECT A, (SELECT COUNT(*) FROM U WHERE U.K = T.K) FROM T LIMIT 5");
		rejected("SELECT A FROM T WHERE A = (SELECT MAX(A) FROM T)");
		rejected("SELECT COUNT(*) FROM (SELECT K FROM T WHERE A = 1) s");
		rejected("SELECT COUNT(*) FROM (SELECT K FROM T LIMIT 100000) s");
		rejected("SELECT COUNT(*) FROM (SELECT K FROM T LIMIT 1000) s JOIN U ON U.K = s.K");
		rejected("SELECT K FROM T UNION SELECT COUNT(*) FROM U");
		rejected("WITH c AS (SELECT A FROM T) SELECT COUNT(*) FROM c");
		rejected("SELECT COUNT(*) FROM (SELECT DISTINCT A FROM T LIMIT 10) s");
	}

	@Test
	void 행_수를_막은_입력의_집계는_통과한다() {
		allowed("SELECT COUNT(*) FROM (SELECT 1 FROM T WHERE A = 'x' LIMIT 1000) s");
		allowed("SELECT A, COUNT(*) FROM (SELECT A FROM T LIMIT 500) s GROUP BY A ORDER BY COUNT(*) DESC");
		allowed("SELECT SUM(A) FROM (SELECT A FROM T WHERE ROWNUM <= 1000) s");
		allowed("SELECT COUNT(*) FROM T WHERE A = 1 AND ROWNUM <= 1000");
		allowed("SELECT COUNT(*) FROM (SELECT A FROM T FETCH FIRST 100 ROWS ONLY) s");
		allowed("WITH c AS (SELECT A FROM T LIMIT 10) SELECT COUNT(*) FROM c");
		allowed("SELECT COUNT(*) FROM DUAL");
	}

	@Test
	void 집계가_없는_조회와_글자_속의_낱말은_건드리지_않는다() {
		allowed("SELECT * FROM T WHERE A = 'x' ORDER BY B LIMIT 5");
		allowed("SELECT A FROM T WHERE MEMO = 'COUNT(*) GROUP BY' -- DISTINCT\n LIMIT 1");
		allowed("SELECT EXTRACT(YEAR FROM D) FROM T WHERE A IS DISTINCT FROM B LIMIT 1");
		allowed("SELECT A FROM T WHERE EXISTS (SELECT 1 FROM U WHERE U.K = T.K) LIMIT 1");
		allowed("SELECT COUNT, MAX FROM T LIMIT 1");
	}
}
