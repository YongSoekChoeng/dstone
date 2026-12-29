package net.dstone.ai.tools.db;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * <pre>
 * DB 조회 Tool을 메모리 DB(H2)로 서버 없이 확인합니다.
 * 조회만 되는지, 쓰기가 막히는지, 결과가 줄어들고 가려지는지를 봅니다.
 * </pre>
 */
class DbQueryToolTest {

	private static final String URL = "jdbc:h2:mem:dbtooltest;DB_CLOSE_DELAY=-1";

	private final DbQueryTool tool = new DbQueryTool();

	/** 테스트 동안 메모리 DB가 사라지지 않게 잡아 두는 연결 */
	private Connection keeper;

	@BeforeEach
	void setUp() throws Exception {
		this.keeper = DriverManager.getConnection(URL, "sa", "");
		Statement st = this.keeper.createStatement();
		st.execute("DROP TABLE IF EXISTS TB_USER");
		st.execute("CREATE TABLE TB_USER (USER_ID INT PRIMARY KEY, USER_NM VARCHAR(50) NOT NULL, PASSWORD VARCHAR(100), MEMO CLOB)");
		st.execute("COMMENT ON TABLE TB_USER IS '사용자'");
		st.execute("COMMENT ON COLUMN TB_USER.USER_NM IS '사용자명'");
		for (int i = 1; i <= 5; i++) {
			st.execute("INSERT INTO TB_USER VALUES (" + i + ", 'user" + i + "', 'secret" + i + "', 'line1\nline2')");
		}
		st.close();

		MockEnvironment env = new MockEnvironment();
		env.setProperty("dstone.ai.tool.db.max-rows", "3");
		env.setProperty("dstone.ai.tool.db.connections.test-db.url", URL);
		env.setProperty("dstone.ai.tool.db.connections.test-db.username", "sa");
		env.setProperty("dstone.ai.tool.db.connections.test-db.password", "");
		env.setProperty("dstone.ai.tool.db.connections.test-db.description", "테스트 DB");
		ReflectionTestUtils.setField(this.tool, "environment", env);
	}

	@AfterEach
	void tearDown() throws Exception {
		this.keeper.createStatement().execute("DROP TABLE IF EXISTS TB_PRD");
		this.tool.destroy();
		this.keeper.close();
	}

	@Test
	void 등록된_별칭을_보여_준다() {
		assertThat(this.tool.dbListConnections()).contains("test-db").contains(URL).contains("테스트 DB");
	}

	@Test
	void 앞_글자가_같은_별칭만_목록으로_준다() {
		assertThat(this.tool.dbFindConnections("test-")).containsExactly("test-db");
		assertThat(this.tool.dbFindConnections(null)).containsExactly("test-db");
		assertThat(this.tool.dbFindConnections("other.")).isEmpty();
	}

	@Test
	void 엔진_자신의_DB는_설정에_있어도_열지_않는다() {
		MockEnvironment env = (MockEnvironment) ReflectionTestUtils.getField(this.tool, "environment");
		env.setProperty("spring.datasource.url", "jdbc:log4jdbc:" + URL.substring("jdbc:".length()) + ";MODE=PostgreSQL");
		assertThat(this.tool.dbListConnections()).doesNotContain("test-db");
		assertThat(this.tool.dbQuery("test-db", "SELECT 1", null)).startsWith("실패:").doesNotContain("USER");
	}

	@Test
	void 등록되지_않은_별칭은_실패한다() {
		assertThat(this.tool.dbQuery("none", "SELECT 1", null)).startsWith("실패: 등록되지 않은 DB 별칭").contains("test-db");
	}

	@Test
	void 테이블_목록과_구조를_읽는다() {
		assertThat(this.tool.dbListTables("test-db", "user", null)).contains("TB_USER").contains("사용자");
		String described = this.tool.dbDescribeTable("test-db", "tb_user", null);
		assertThat(described).contains("PK: USER_ID").contains("USER_NM").contains("NOT NULL").contains("사용자명");
	}

	@Test
	void 조회는_상한까지만_주고_비밀번호_컬럼은_가린다() {
		String result = this.tool.dbQuery("test-db", "SELECT USER_ID, USER_NM, PASSWORD, MEMO FROM TB_USER ORDER BY USER_ID;", null);
		assertThat(result).contains("열: USER_ID | USER_NM | PASSWORD | MEMO");
		assertThat(result).contains("1) 1 | user1 | **** | line1 line2");
		assertThat(result).doesNotContain("secret1").doesNotContain("4) ");
		assertThat(result).contains("3행까지만 보였습니다");
	}

	@Test
	void 쓰기_문장은_실행하지_않는다() throws Exception {
		assertThat(this.tool.dbQuery("test-db", "DELETE FROM TB_USER", null)).startsWith("실패: 조회(SELECT) 문장만");
		assertThat(this.tool.dbQuery("test-db", "SELECT 1; DELETE FROM TB_USER", null)).startsWith("실패: 한 번에 SQL 문장 하나만");
		assertThat(this.tool.dbQuery("test-db", "SELECT * FROM TB_USER FOR UPDATE", null)).startsWith("실패: SELECT ... FOR UPDATE");

		Statement st = this.keeper.createStatement();
		java.sql.ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM TB_USER");
		rs.next();
		assertThat(rs.getInt(1)).isEqualTo(5);
		rs.close();
		st.close();
	}

	@Test
	void 재료_쓰기는_떠_있는_테스트_서버_별칭에만_한다() throws Exception {
		// 등록된 일반 별칭이면 이름이 test-로 시작해도 쓰지 않는다(떠 있는 테스트 서버가 없다)
		assertThat(this.tool.dbWrite("test-db", "DELETE FROM TB_USER WHERE USER_ID = 1", null)).startsWith("실패: 쓰기는 테스트 서버 별칭");
		assertThat(this.tool.dbWrite("other", "DELETE FROM TB_USER WHERE USER_ID = 1", null)).startsWith("실패: 쓰기는 테스트 서버 별칭");

		Statement st = this.keeper.createStatement();
		java.sql.ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM TB_USER");
		rs.next();
		assertThat(rs.getInt(1)).isEqualTo(5);
		rs.close();
		st.close();
	}

	@Test
	void 행_수를_막지_않은_집계는_방법을_알려_주며_거절한다() {
		assertThat(this.tool.dbQuery("test-db", "SELECT COUNT(*) FROM TB_USER", null)).startsWith("실패:").contains("LIMIT", "ROWNUM");
		assertThat(this.tool.dbQuery("test-db", "SELECT COUNT(*) AS CNT FROM (SELECT 1 FROM TB_USER LIMIT 100) s", null)).contains("CNT", "5");
	}

	@Test
	void SQL_오류는_실패_문구로_돌려준다() {
		assertThat(this.tool.dbQuery("test-db", "SELECT NO_SUCH_COLUMN FROM TB_USER", null)).startsWith("실패: 쿼리 실행 오류");
	}

	@Test
	void 컬럼마다_값_분포를_주고_비밀번호_컬럼은_건수만_준다() throws Exception {
		Statement st = this.keeper.createStatement();
		st.execute("DROP TABLE IF EXISTS TB_CTR");
		st.execute("CREATE TABLE TB_CTR (CTR_NO INT PRIMARY KEY, PAY_CYCLE VARCHAR(2), STATUS VARCHAR(2) NOT NULL)");
		st.execute("COMMENT ON COLUMN TB_CTR.PAY_CYCLE IS '납입주기'");
		st.execute("DROP TABLE IF EXISTS TB_PRD");
		st.execute("CREATE TABLE TB_PRD (PRD_NO INT PRIMARY KEY, STATUS VARCHAR(2))");
		st.execute("COMMENT ON COLUMN TB_PRD.STATUS IS '상태 30 정상, 90 해지'");
		st.execute("INSERT INTO TB_CTR VALUES (1, '01', '30'), (2, '01', '30'), (3, '12', '30'), (4, NULL, '90'), (5, '00', '30')");
		st.close();

		String result = this.tool.dbProfileColumns("test-db", "tb_ctr", "pay_cycle, STATUS, NO_SUCH", null, null);
		// 어느 방식으로 얻은 값인지, 표본이면 몇 건까지 읽었는지 적힌다(H2는 통계를 읽지 않아 표본이다)
		assertThat(result).contains("앞쪽 최대 10000건만 읽은 표본").contains("SAMPLE_ROWS").contains("NON_NULL_ROWS");
		assertThat(result).contains("컬럼 PAY_CYCLE (CHARACTER VARYING(2), NULL 허용, 납입주기)");
		assertThat(result).contains("1) 5 | 4");
		assertThat(result).contains("1) 01 | 2");
		assertThat(result).contains("컬럼 STATUS").contains("1) 30 | 4").contains("2) 90 | 1");
		// 코멘트가 없는 컬럼은 같은 이름 컬럼의 코멘트를 함께 준다
		assertThat(result).contains("코멘트 없음. 같은 이름 컬럼의 코멘트: TB_PRD \"상태 30 정상, 90 해지\"");
		assertThat(result).doesNotContain("TB_PRD \"납입주기");
		assertThat(result).contains("컬럼 NO_SUCH: 없음");
		// 값 수는 dbQuery 상한(3)을 넘지 않는다
		assertThat(result).contains("3행까지만 보였습니다");

		String masked = this.tool.dbProfileColumns("test-db", "TB_USER", "PASSWORD", null, null);
		assertThat(masked).contains("1) 5 | 5").contains("가리는 컬럼이라").doesNotContain("secret");

		// 이름은 메타데이터에서 찾은 것만 쓴다
		assertThat(this.tool.dbProfileColumns("test-db", "TB_USER; DROP TABLE TB_USER", "USER_ID", null, null)).startsWith("실패: 테이블이 없습니다");
		assertThat(this.tool.dbProfileColumns("test-db", "TB_USER", "a,b,c,d,e,f,g,h,i,j,k", null, null)).startsWith("실패: 컬럼은 한 번에 10개까지");
	}

	@Test
	void 표본_크기는_설정으로_정하고_그_건수만_읽는다() {
		MockEnvironment env = (MockEnvironment) ReflectionTestUtils.getField(this.tool, "environment");
		env.setProperty("dstone.ai.tool.db.profile-sample-rows", "2");
		String result = this.tool.dbProfileColumns("test-db", "TB_USER", "USER_NM", null, null);
		assertThat(result).contains("앞쪽 최대 2건만 읽은 표본");
		// 5행짜리 테이블이지만 표본은 2행이다
		assertThat(result).contains("1) 2 | 2");
		assertThat(result).doesNotContain("1) 5 | 5");
	}

	@Test
	void 값이_있는지_하나씩_확인한다_색인이_없으면_앞쪽_표본_안에서만_찾는다() throws Exception {
		Statement st = this.keeper.createStatement();
		st.execute("DROP TABLE IF EXISTS TB_CTR");
		st.execute("CREATE TABLE TB_CTR (CTR_NO INT PRIMARY KEY, PAY_CYCLE VARCHAR(2), STATUS VARCHAR(2) NOT NULL)");
		st.execute("INSERT INTO TB_CTR VALUES (1, '01', '30'), (2, '01', '30'), (3, '12', '30'), (4, NULL, '90'), (5, '00', '30')");
		st.close();

		// 색인이 없는 컬럼
		String plain = this.tool.dbValueExists("test-db", "tb_ctr", "pay_cycle", "12, 99, NULL", null);
		assertThat(plain).contains("색인이 없어 앞쪽 10000건 안에서만 찾았습니다");
		assertThat(plain).contains("값 12: 있음").contains("값 99: 앞쪽 10000건에는 없음(그 밖은 모름)").contains("값 NULL(빈 값): 있음");

		// 기본키(색인)가 있는 컬럼은 테이블 전체에서 찾는다
		String indexed = this.tool.dbValueExists("test-db", "TB_CTR", "CTR_NO", "3,77", null);
		assertThat(indexed).contains("색인이 있어 테이블 전체에서 찾았습니다").contains("값 3: 있음").contains("값 77: 없음\n");

		// 표본을 2건으로 줄이면 3번째 행의 값은 표본 밖이라 없음으로 나온다(그 밖은 모른다고 적힌다)
		MockEnvironment env = (MockEnvironment) ReflectionTestUtils.getField(this.tool, "environment");
		env.setProperty("dstone.ai.tool.db.profile-sample-rows", "2");
		assertThat(this.tool.dbValueExists("test-db", "TB_CTR", "PAY_CYCLE", "12", null)).contains("값 12: 앞쪽 2건에는 없음(그 밖은 모름)");
	}

	@Test
	void 값_확인은_이름이_틀리거나_쓸_수_없는_값이면_실행하지_않는다() {
		assertThat(this.tool.dbValueExists("none", "TB_USER", "USER_ID", "1", null)).startsWith("실패: 등록되지 않은 DB 별칭");
		assertThat(this.tool.dbValueExists("test-db", "TB_USER", "USER_ID", "", null)).startsWith("실패: table, column, values를 적으세요");
		assertThat(this.tool.dbValueExists("test-db", "NO_TABLE", "USER_ID", "1", null)).startsWith("실패: 테이블이 없습니다");
		assertThat(this.tool.dbValueExists("test-db", "TB_USER", "NO_COLUMN", "1", null)).startsWith("실패: 컬럼이 없습니다");
		assertThat(this.tool.dbValueExists("test-db", "TB_USER", "PASSWORD", "secret1", null)).startsWith("실패: 가리는 컬럼");
		assertThat(this.tool.dbValueExists("test-db", "TB_USER", "USER_NM", "a,b,c,d,e,f,g,h,i,j,k", null)).startsWith("실패: 값은 한 번에 10개까지");
		// 따옴표가 든 값은 SQL에 넣지 않는다
		assertThat(this.tool.dbValueExists("test-db", "TB_USER", "USER_NM", "x' OR '1'='1", null)).contains("확인 못 함").doesNotContain("있음");
	}

	@Test
	void 같은_글자가_길게_이어진_값은_줄여서_보여_준다() throws Exception {
		java.sql.Statement st = this.keeper.createStatement();
		st.execute("CREATE TABLE TB_PRD (NOTE VARCHAR(1000), BODY CLOB)");
		st.execute("INSERT INTO TB_PRD VALUES (REPEAT('가', 500), REPEAT('가', 500))");
		st.close();
		String result = this.tool.dbQuery("test-db", "SELECT NOTE, BODY FROM TB_PRD", null);
		assertThat(result).contains("가…(\"가\" 500번 되풀이)").contains("자 넘음)").doesNotContain("가가");
	}

}
