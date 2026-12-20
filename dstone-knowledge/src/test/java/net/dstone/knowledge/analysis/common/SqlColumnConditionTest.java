package net.dstone.knowledge.analysis.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;

import org.junit.jupiter.api.Test;

/** 컬럼을 고정값과 견주는 SQL 줄 찾기 */
public class SqlColumnConditionTest {

	@Test
	void 고정값과_견주는_줄만_찾는다() {
		String sql = "SELECT D.STATUS, NVL(D.STATUS, '0') AS S\nFROM T D\nWHERE D.ID = #{id}\nAND D.STATUS = '30'\nAND D.OLD_STATUS = '10'\n"
			+ "AND D.STATUS = #{status}\nAND D.STATUS = E.STATUS\nAND '40' <> D.STATUS\nAND NVL(D.STATUS, '0') NOT IN ('1', '2')";
		assertEquals(Arrays.asList("AND D.STATUS = '30'", "AND '40' <> D.STATUS", "AND NVL(D.STATUS, '0') NOT IN ('1', '2')"), SqlColumnCondition.find(sql, "STATUS"));
	}

	@Test
	void 다음_줄로_이어지는_목록과_갈래도_찾는다() {
		assertEquals(Arrays.asList("AND A.STATUS IN ( '10', '20' )".replace(" )", "")), SqlColumnCondition.find("SELECT 1 FROM T A WHERE 1=1\nAND A.STATUS IN (\n'10', '20'\n)", "status"));
		assertEquals(1, SqlColumnCondition.find("SELECT CASE A.STATUS\nWHEN '30' THEN 1 ELSE 0 END FROM T A", "STATUS").size());
		assertEquals(1, SqlColumnCondition.find("SELECT DECODE(A.STATUS, '30', 1, 0) FROM T A", "STATUS").size());
		assertEquals(1, SqlColumnCondition.find("SELECT CASE WHEN A.STATUS = '30' THEN 1 END FROM T A", "STATUS").size());
	}

	@Test
	void 고치는_문장의_SET은_조건이_아니다() {
		assertTrue(SqlColumnCondition.find("UPDATE T\nSET STATUS = '40'\nWHERE ID = #{id}", "STATUS").isEmpty());
		assertEquals(Arrays.asList("WHERE ID = #{id} AND STATUS = '30'"), SqlColumnCondition.find("/* m */ UPDATE T SET STATUS = '40'\nWHERE ID = #{id} AND STATUS = '30'", "STATUS"));
	}

}
