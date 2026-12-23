package net.dstone.ai.tools.db;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * 없는 테이블·열 안내의 재료(오류 분류, FROM 테이블 읽기, 비슷한 이름 고르기)를 확인합니다. 이름과 오류 글은 지어낸 것입니다.
 * </pre>
 */
class DbSuggestTest {

	@Test
	void DB_종류별_오류_글을_가려낸다() {
		DbDialect.Missing mysqlTable = DbDialect.of("MySQL").missing("Table 'db.item_hist' doesn't exist");
		assertThat(mysqlTable.table).isTrue();
		assertThat(mysqlTable.name).isEqualTo("db.item_hist");
		assertThat(DbDialect.of("MySQL").missing("Unknown column 'a.item_nm' in 'field list'").name).isEqualTo("a.item_nm");
		assertThat(DbDialect.of("PostgreSQL").missing("ERROR: relation \"item_hist\" does not exist").name).isEqualTo("item_hist");
		assertThat(DbDialect.of("PostgreSQL").missing("ERROR: column a.item_nm does not exist").name).isEqualTo("a.item_nm");
		assertThat(DbDialect.of("PostgreSQL").missing("ERROR: column \"item_nm\" does not exist").name).isEqualTo("item_nm");
		assertThat(DbDialect.of("Oracle").missing("ORA-00942: table or view does not exist").name).isNull();
		assertThat(DbDialect.of("Oracle").missing("ORA-00904: \"A\".\"ITEM_NM\": invalid identifier").name).isEqualTo("ITEM_NM");
		assertThat(DbDialect.of("MySQL").missing("You have an error in your SQL syntax")).isNull();
		assertThat(DbDialect.of("H2").missing("Table 'x' doesn't exist")).isNull();
	}

	@Test
	void FROM과_JOIN의_테이블과_별칭을_읽는다() {
		assertThat(DbSuggest.tablesOf("SELECT * FROM shop.item_base a LEFT JOIN item_hist AS h ON a.id = h.id WHERE a.id = 1"))
			.containsEntry("a", "shop.item_base").containsEntry("h", "item_hist").hasSize(2);
		assertThat(DbSuggest.tablesOf("select id from item_base where id = 1")).containsEntry("item_base", "item_base").hasSize(1);
	}

	@Test
	void 낱말이_많이_겹치는_이름이_먼저다() {
		List<String> names = List.of("log_main", "item_history", "item_base", "zzz");
		assertThat(DbSuggest.similar("item_hist", names, 2)).containsExactly("item_history", "item_base");
		assertThat(DbSuggest.similar("qqqqqq", names, 8)).isEmpty();
	}
}
