package net.dstone.ai.tools.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import net.dstone.ai.common.project.ProjectStore;

/**
 * <pre>
 * SQL 이름 대조 Tool을 메모리 DB(H2)로 서버 없이 확인합니다.
 * 틀린 이름을 찾는 것만큼, 맞는 SQL을 틀렸다고 하지 않는지를 여러 모양으로 봅니다.
 * </pre>
 */
class SqlNameCheckToolTest {

	private static final String URL = "jdbc:h2:mem:sqlnametest;DB_CLOSE_DELAY=-1";

	private final SqlNameCheckTool tool = new SqlNameCheckTool();
	private final Map<String, Map<String, String>> connections = new LinkedHashMap<String, Map<String, String>>();
	private Connection keeper;

	@TempDir
	Path dir;

	@BeforeEach
	void setUp() throws Exception {
		this.keeper = DriverManager.getConnection(URL, "sa", "");
		try (Statement st = this.keeper.createStatement()) {
			st.execute("DROP ALL OBJECTS");
			st.execute("CREATE TABLE TB_A (A_ID INT PRIMARY KEY, A_NM VARCHAR(50), REG_DT TIMESTAMP)");
			st.execute("CREATE TABLE TB_B (B_ID INT PRIMARY KEY, A_ID INT, QTY INT)");
			// '_'가 아무 글자와 맞아 섞여 올 수 있는 비슷한 이름
			st.execute("CREATE TABLE TBXA (OTHER INT)");
		}
		Map<String, String> db = new LinkedHashMap<String, String>();
		db.put("url", URL);
		db.put("username", "sa");
		db.put("password", "");
		this.connections.put("app.main", db);
		ProjectStore projectStore = Mockito.mock(ProjectStore.class);
		Mockito.when(projectStore.connections()).thenReturn(this.connections);
		ReflectionTestUtils.setField(this.tool, "projectStore", projectStore);
	}

	@AfterEach
	void tearDown() throws Exception {
		this.keeper.close();
	}

	private void mapper(String root, String body) throws Exception {
		Path file = this.dir.resolve(root).resolve("sql/a.xml");
		Files.createDirectories(file.getParent());
		Files.writeString(file, "<?xml version=\"1.0\"?>\n<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n"
			+ "<mapper namespace=\"n\">" + body + "</mapper>", StandardCharsets.UTF_8);
	}

	private Map<String, Object> check() {
		return this.tool.checkSqlNames("app", this.dir.resolve("out").toString(), this.dir.resolve("src").toString(), this.dir.resolve("ddl.md").toString());
	}

	private Map<String, Object> checkSql(String sql) throws Exception {
		this.mapper("out", "<select id=\"s\">" + sql + "</select>");
		return this.check();
	}

	@Test
	@SuppressWarnings("unchecked")
	void 없는_테이블과_칸을_문장과_함께_알린다() throws Exception {
		Map<String, Object> result = this.checkSql("SELECT A.A_ID, A.A_NAME FROM TB_A A JOIN TB_C C ON C.A_ID = A.A_ID");
		assertThat(result).containsEntry("route", "problem");
		assertThat((List<String>) result.get("problems")).containsExactlyInAnyOrder("sql/a.xml s: 칸 TB_A.A_NAME이(가) DB에 없습니다.", "sql/a.xml s: 테이블 TB_C이(가) DB에 없습니다.");
	}

	@Test
	@SuppressWarnings("unchecked")
	void INSERT의_칸_목록과_UPDATE의_SET도_본다() throws Exception {
		this.mapper("out", "<insert id=\"i\">INSERT INTO TB_B (B_ID, AMT) VALUES (#{id}, #{amt, jdbcType=INTEGER})</insert>"
			+ "<update id=\"u\">UPDATE TB_A <set><if test=\"x != null\">A_NM = #{x},</if> UPD_DT = NOW()</set> WHERE A_ID = #{id}</update>");
		assertThat((List<String>) this.check().get("problems")).containsExactlyInAnyOrder("sql/a.xml i: 칸 TB_B.AMT이(가) DB에 없습니다.", "sql/a.xml u: 칸 TB_A.UPD_DT이(가) DB에 없습니다.");
	}

	@Test
	void 맞는_SQL은_여러_모양이어도_문제로_치지_않는다() throws Exception {
		List<String> sqls = List.of(
			"SELECT X.CNT, A.a_nm FROM (SELECT A_ID, COUNT(*) CNT FROM TB_B GROUP BY A_ID) X, TB_A A WHERE X.A_ID = A.A_ID",
			"WITH T AS (SELECT A_ID AS K FROM TB_A), U (K2) AS (SELECT 1) SELECT T.K, U.K2 FROM T LEFT OUTER JOIN U ON U.K2 = T.K",
			"SELECT EXTRACT(YEAR FROM A.REG_DT), TRIM(BOTH ' ' FROM A.A_NM) FROM TB_A A ORDER BY A.REG_DT DESC",
			"SELECT 'FROM TB_X -- ' AS T, A_NM /* FROM TB_Y 'z */ FROM TB_A -- FROM TB_Z\n WHERE A_NM LIKE '%a%'",
			"SELECT 1 FROM DUAL",
			"SELECT A.A_ID FROM TB_A A WHERE EXISTS (SELECT 1 FROM TB_B A WHERE A.QTY > 0)",
			"SELECT * FROM TB_A WHERE A_ID = #{id} FOR UPDATE",
			"SELECT B.QTY FROM TB_A INNER JOIN TB_B B USING (A_ID)",
			"SELECT Z.V FROM TB_A A, TABLE(F(A.A_ID)) Z",
			"SELECT TB_A.A_ID FROM TB_A <where><if test=\"n != null\">AND TB_A.A_NM = #{n}</if></where>");
		for (String sql : sqls) {
			assertThat(this.checkSql(sql)).as(sql).containsEntry("route", "ok");
		}
		this.mapper("out", "<insert id=\"m\">MERGE INTO TB_A T USING (SELECT 1 AS K FROM DUAL) S ON (T.A_ID = S.K) WHEN MATCHED THEN UPDATE SET T.A_NM = 'a' "
			+ "WHEN NOT MATCHED THEN INSERT (A_ID, A_NM) VALUES (S.K, 'b')</insert>"
			+ "<insert id=\"d\">INSERT INTO TB_A (A_ID, A_NM) SELECT B_ID, 'x' FROM TB_B ON DUPLICATE KEY UPDATE A_NM = 'y'</insert>"
			+ "<delete id=\"e\">DELETE FROM TB_B WHERE B_ID IN <foreach collection=\"l\" item=\"i\" open=\"(\" separator=\",\" close=\")\">#{i}</foreach></delete>");
		assertThat(this.check()).containsEntry("route", "ok");
	}

	@Test
	void 실행할_때_정해지는_이름과_다른_스키마는_대조하지_못한_것으로_센다() throws Exception {
		assertThat(this.checkSql("SELECT A.A_ID FROM ${table} A JOIN OTHER.TB_Z Z ON Z.K = A.X JOIN TB_R@LNK R ON R.K = A.X")).containsEntry("route", "ok").containsEntry("unknown", 3);
	}

	@Test
	void 원본과_같은_문장은_보지_않고_조각이_바뀐_문장은_본다() throws Exception {
		String old = "<select id=\"o\">SELECT * FROM TB_OLD</select>";
		this.mapper("src", old + "<sql id=\"f\">TB_A</sql><select id=\"s\">SELECT * FROM <include refid=\"f\"/></select>");
		this.mapper("out", old + "<sql id=\"f\">TB_A</sql><select id=\"s\">SELECT * FROM <include refid=\"f\"/></select>");
		assertThat(this.check()).containsEntry("route", "none");
		this.mapper("out", old + "<sql id=\"f\">TB_NO</sql><select id=\"s\">SELECT * FROM <include refid=\"f\"/></select>");
		assertThat(this.check().get("problems")).isEqualTo(List.of("sql/a.xml s: 테이블 TB_NO이(가) DB에 없습니다."));
	}

	@Test
	void DDL_문서에_있는_이름은_아직_반영_전으로_알린다() throws Exception {
		Files.writeString(this.dir.resolve("ddl.md"), "CREATE TABLE TB_NEW (N_ID INT); ALTER TABLE TB_A ADD MEMO VARCHAR(10);");
		Map<String, Object> result = this.checkSql("SELECT A.MEMO, N.N_ID FROM TB_A A JOIN TB_NEW N ON N.N_ID = A.A_ID");
		assertThat(result).containsEntry("route", "ok");
		assertThat(result.get("pending")).isEqualTo(List.of("TB_A.MEMO", "TB_NEW"));
	}

	@Test
	void DB가_없거나_접속하지_못하면_막지_않는다() throws Exception {
		this.connections.get("app.main").put("url", "jdbc:h2:tcp://localhost:1/none");
		assertThat(this.checkSql("SELECT * FROM TB_NO")).containsEntry("route", "none");
		this.connections.clear();
		assertThat(this.check()).containsEntry("route", "none");
	}

}
