package net.dstone.ai.improve.bench;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import net.dstone.ai.common.project.JdbcUrls;
import net.dstone.ai.common.project.ProjectBuildService;
import net.dstone.ai.common.project.ProjectStore;

/**
 * 평가 DB 초기화(EvalDb)를 H2 메모리 DB로 시험합니다. 실제 개발 DB(testReact 등)는 건드리지 않습니다.
 * 안전장치(확인 없음, 엔진 자신의 DB, 소스 밖 경로)와 지우기·스크립트 실행·읽기를 봅니다.
 */
class EvalDbTest {

	private static final String URL = "jdbc:h2:mem:evaldbtest;DB_CLOSE_DELAY=-1";

	@TempDir
	Path source;

	private EvalDb evalDb;
	private Map<String, Object> project;

	private static String text(Object o) {
		return String.valueOf(o);
	}

	private Connection direct() throws Exception {
		return DriverManager.getConnection(URL, "sa", "");
	}

	private void run(String... sqls) throws Exception {
		try (Connection c = this.direct(); Statement s = c.createStatement()) {
			for (String sql : sqls) {
				s.execute(sql);
			}
		}
	}

	private int count(String sql) throws Exception {
		try (Connection c = this.direct(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getInt(1);
		}
	}

	@BeforeEach
	void setUp() throws Exception {
		this.evalDb = new EvalDb();
		ProjectStore projectStore = mock(ProjectStore.class);
		Map<String, Map<String, String>> connections = new LinkedHashMap<String, Map<String, String>>();
		Map<String, String> setting = new HashMap<String, String>();
		setting.put("url", "jdbc:log4jdbc:" + URL.substring("jdbc:".length()));
		setting.put("username", "sa");
		setting.put("password", "");
		connections.put("app.evalDb", setting);
		when(projectStore.connections()).thenReturn(connections);
		ProjectBuildService build = mock(ProjectBuildService.class);
		Map<String, Object> resolved = new HashMap<String, Object>();
		resolved.put("sourceRoot", this.source.toString());
		when(build.resolve("app", "r1")).thenReturn(resolved);
		ReflectionTestUtils.setField(this.evalDb, "projectStore", projectStore);
		ReflectionTestUtils.setField(this.evalDb, "projectBuildService", build);
		ReflectionTestUtils.setField(this.evalDb, "ownUrl", "jdbc:log4jdbc:postgresql://localhost:5432/dstone_ai");

		this.project = new HashMap<String, Object>();
		this.project.put("projectId", "app");
		this.project.put("baseRevision", "r1");
		this.project.put("evalDbName", "evalDb");
		this.project.put("evalDbConfirmedBy", "admin");
		this.project.put("resetScripts", "db/01-schema.sql\n\n# 주석 줄\ndb/02-data.sql");
		Files.createDirectories(this.source.resolve("db"));
		Files.writeString(this.source.resolve("db/01-schema.sql"), "-- 새 스키마\nCREATE TABLE FRESH (ID INT PRIMARY KEY, NAME VARCHAR(20));\nCREATE VIEW FRESH_V AS SELECT ID FROM FRESH;\n", StandardCharsets.UTF_8);
		Files.writeString(this.source.resolve("db/02-data.sql"), "INSERT INTO FRESH VALUES (1, '기준');\nINSERT INTO FRESH VALUES (2, 'a;b');\n", StandardCharsets.UTF_8);
		// 이전 평가가 남긴 흔적: 외래키로 얽힌 테이블과 뷰
		this.run("DROP ALL OBJECTS", "CREATE TABLE OLD_PARENT (ID INT PRIMARY KEY)", "CREATE TABLE OLD_CHILD (ID INT PRIMARY KEY, PID INT REFERENCES OLD_PARENT(ID))",
			"CREATE VIEW OLD_V AS SELECT ID FROM OLD_PARENT", "INSERT INTO OLD_PARENT VALUES (1)", "INSERT INTO OLD_CHILD VALUES (1, 1)");
	}

	@Test
	void 지우고_기준_스크립트로_다시_만든다() throws Exception {
		String message = this.evalDb.reset(this.project);
		assertThat(message).contains("테이블 2개").contains("뷰 1개").contains("스크립트 2개");
		assertThat(this.count("SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = 'PUBLIC' AND TABLE_NAME LIKE 'OLD%'")).isZero();
		assertThat(this.count("SELECT COUNT(*) FROM FRESH")).isEqualTo(2);
		assertThat(this.count("SELECT COUNT(*) FROM FRESH_V")).isEqualTo(2);
		// 다시 해도 같은 상태(멱등)
		this.evalDb.reset(this.project);
		assertThat(this.count("SELECT COUNT(*) FROM FRESH")).isEqualTo(2);
	}

	@Test
	void 평가_전용_확인이_없으면_아무것도_지우지_않는다() throws Exception {
		this.project.put("evalDbConfirmedBy", null);
		try {
			this.evalDb.reset(this.project);
			throw new AssertionError("거부돼야 합니다");
		} catch (IllegalStateException e) {
			assertThat(e.getMessage()).contains("확인되지 않아");
		}
		assertThat(this.count("SELECT COUNT(*) FROM OLD_PARENT")).isEqualTo(1);
		this.project.put("evalDbConfirmedBy", "  ");
		try {
			this.evalDb.applyScript(this.project, "DROP TABLE OLD_CHILD");
			throw new AssertionError("거부돼야 합니다");
		} catch (IllegalStateException e) {
			assertThat(e.getMessage()).contains("평가 전용");
		}
		assertThat(this.count("SELECT COUNT(*) FROM OLD_CHILD")).isEqualTo(1);
	}

	@Test
	void 엔진_자신의_DB와_같으면_거부한다() throws Exception {
		ReflectionTestUtils.setField(this.evalDb, "ownUrl", "jdbc:h2:mem:evaldbtest;MODE=MySQL");
		try {
			this.evalDb.reset(this.project);
			throw new AssertionError("거부돼야 합니다");
		} catch (IllegalStateException e) {
			assertThat(e.getMessage()).contains("엔진 자신의 DB");
		}
		assertThat(this.count("SELECT COUNT(*) FROM OLD_PARENT")).isEqualTo(1);
	}

	@Test
	void 등록되지_않은_DB와_소스_밖_스크립트는_거부한다() throws Exception {
		Map<String, Object> other = new HashMap<String, Object>(this.project);
		other.put("evalDbName", "nothing");
		try {
			this.evalDb.reset(other);
			throw new AssertionError("거부돼야 합니다");
		} catch (IllegalStateException e) {
			assertThat(e.getMessage()).contains("등록된 DB가 아닙니다");
		}
		Path outside = this.source.getParent().resolve("outside.sql");
		Files.writeString(outside, "CREATE TABLE EVIL (ID INT);", StandardCharsets.UTF_8);
		this.project.put("resetScripts", "../" + outside.getFileName());
		try {
			this.evalDb.reset(this.project);
			throw new AssertionError("거부돼야 합니다");
		} catch (IllegalStateException e) {
			assertThat(e.getMessage()).contains("소스 안에서 찾지 못했습니다");
		}
		assertThat(this.count("SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_NAME = 'EVIL'")).isZero();
	}

	@Test
	void 스크립트가_틀리면_어느_파일인지_알려_준다() throws Exception {
		Files.writeString(this.source.resolve("db/02-data.sql"), "INSERT INTO NO_SUCH_TABLE VALUES (1);", StandardCharsets.UTF_8);
		try {
			this.evalDb.reset(this.project);
			throw new AssertionError("실패해야 합니다");
		} catch (IllegalStateException e) {
			assertThat(e.getMessage()).contains("db/02-data.sql");
		}
	}

	@Test
	void SQL을_반영하고_읽는다() throws Exception {
		this.evalDb.reset(this.project);
		this.evalDb.applyScript(this.project, "ALTER TABLE FRESH ADD COLUMN EXTRA INT;\nUPDATE FRESH SET EXTRA = 7 WHERE ID = 1;\n-- 확인\nSELECT * FROM FRESH;");
		List<List<Object>> rows = this.evalDb.query(this.project, "SELECT EXTRA, NAME FROM FRESH ORDER BY ID", 10);
		assertThat(rows).hasSize(2);
		assertThat(rows.get(0).get(0)).isEqualTo(7);
		assertThat(rows.get(0).get(1)).isEqualTo("기준");
		assertThat(this.evalDb.query(this.project, "SELECT ID FROM FRESH", 1)).hasSize(1);
	}

	@Test
	void 확인한_뒤_연결이_바뀌었으면_아무것도_지우지_않는다() throws Exception {
		this.project.put("evalDbConfirmedUrl", "jdbc:h2:mem:다른db|sa");
		try {
			this.evalDb.reset(this.project);
			throw new AssertionError("거부돼야 합니다");
		} catch (IllegalStateException e) {
			assertThat(e.getMessage()).contains("연결(주소·계정)이 바뀌었습니다");
		}
		assertThat(this.count("SELECT COUNT(*) FROM OLD_PARENT")).isEqualTo(1);
		Map<String, String> setting = new HashMap<String, String>();
		setting.put("url", "jdbc:log4jdbc:" + URL.substring("jdbc:".length()));
		setting.put("username", "sa");
		this.project.put("evalDbConfirmedUrl", EvalDb.fingerprint(setting));
		this.evalDb.reset(this.project);
		assertThat(this.count("SELECT COUNT(*) FROM FRESH")).isEqualTo(2);
	}

	@Test
	void Agent가_쓴_SQL은_검사에_하나라도_걸리면_아무것도_실행하지_않는다() throws Exception {
		this.evalDb.reset(this.project);
		try {
			this.evalDb.applyScript(this.project, "ALTER TABLE FRESH ADD COLUMN C1 INT;\nCREATE SCHEMA OTHER;");
			throw new AssertionError("거부돼야 합니다");
		} catch (IllegalStateException e) {
			assertThat(e.getMessage()).contains("받지 않는 종류의 문장").contains("CREATE SCHEMA");
		}
		assertThat(this.count("SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'FRESH' AND COLUMN_NAME = 'C1'")).as("앞 문장도 실행되지 않음").isZero();
		assertThat(this.evalDb.applyScript(this.project, "-- 주석; 안의 세미콜론\nALTER TABLE PUBLIC.FRESH ADD COLUMN C1 INT;\nINSERT INTO FRESH (ID, NAME) VALUES (3, 'x;y');"))
			.contains("2문장");
		assertThat(this.count("SELECT COUNT(*) FROM FRESH WHERE NAME = 'x;y'")).isEqualTo(1);
	}

	@Test
	void 문장_나누기와_거부_규칙() {
		assertThat(EvalDb.splitStatements("A 'x;y' ; /* c; */ B \"q;\" ;\n-- z;\n# 샵 주석;\nC;;")).containsExactly("A 'x;y'", "B \"q;\"", "C");
		List<String> own = java.util.Arrays.asList("testreact");
		assertThat(EvalDb.refuseReason("CREATE TABLE T (ID INT)", own)).isNull();
		assertThat(EvalDb.refuseReason("create table if not exists `testReact`.`T` (ID INT)", own)).isNull();
		assertThat(EvalDb.refuseReason("CREATE UNIQUE INDEX IX ON T (ID)", own)).isNull();
		assertThat(EvalDb.refuseReason("CREATE INDEX IX ON other.T (ID)", own)).contains("other");
		assertThat(EvalDb.refuseReason("INSERT INTO T(ID) SELECT 1", own)).isNull();
		assertThat(EvalDb.refuseReason("UPDATE prod.T SET A = 1", own)).contains("prod");
		assertThat(EvalDb.refuseReason("DROP TABLE IF EXISTS T, prod.U", own)).contains("prod");
		assertThat(EvalDb.refuseReason("COMMENT ON COLUMN T.ID IS 'x'", own)).isNull();
		assertThat(EvalDb.refuseReason("COMMENT ON COLUMN prod.T.ID IS 'x'", own)).contains("prod");
		assertThat(EvalDb.refuseReason("USE prod", own)).contains("받지 않는");
		assertThat(EvalDb.refuseReason("GRANT ALL ON *.* TO x", own)).contains("받지 않는");
		assertThat(EvalDb.refuseReason("DROP DATABASE prod", own)).contains("받지 않는");
		assertThat(EvalDb.refuseReason("SET GLOBAL x = 1", own)).contains("받지 않는");
		assertThat(EvalDb.refuseReason("INSERT INTO T SELECT LOAD_FILE('/etc/passwd')", own)).contains("파일");
		assertThat(EvalDb.refuseReason("UPDATE T SET A = 1 INTO OUTFILE '/tmp/x'", own)).contains("파일");
		assertThat(EvalDb.refuseReason("ALTER TABLE T RENAME TO prod.T", own)).contains("파일");
		assertThat(EvalDb.escapePattern("test_a%", "\\")).isEqualTo("test\\_a\\%");
	}

	@Test
	void 주소_비교와_스크립트_목록_도우미() {
		assertThat(JdbcUrls.sameDatabase("jdbc:log4jdbc:postgresql://localhost:5432/dstone_ai", "jdbc:postgresql://127.0.0.1:5432/dstone_ai?x=1")).isTrue();
		assertThat(JdbcUrls.sameDatabase("jdbc:mysql://localhost:3306/testReact?a=b", "jdbc:log4jdbc:postgresql://localhost:5432/dstone_ai")).isFalse();
		assertThat(JdbcUrls.sameDatabase("jdbc:mysql://localhost:3306/a", "")).isFalse();
		assertThat(EvalDb.scriptsOf(" a.sql\r\n\r\n#x\n b.sql ")).containsExactly("a.sql", "b.sql");
		assertThat(EvalDb.scriptsOf(null)).isEmpty();
		assertThat(new File("x")).isNotNull();
	}

}
