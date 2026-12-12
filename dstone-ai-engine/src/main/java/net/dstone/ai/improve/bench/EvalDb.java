package net.dstone.ai.improve.bench;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Service;

import net.dstone.ai.common.project.ProjectBuildService;
import net.dstone.ai.common.project.ProjectStore;
import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * 반복 평가가 쓰는 "평가 전용 DB"를 다룹니다(프로젝트관리에 등록된 DB 가운데 AI_BENCH_PROJECT.EVAL_DB_NAME).
 *
 *  - reset: 테이블과 뷰를 모두 지우고, 기준 리비전 소스의 초기화 스크립트를 차례로 실행합니다.
 *  - applyScript: 승인 정책이 DDL을 반영할 때와, 채점 때 다시 반영할 때 씁니다.
 *  - query: 평가 DB를 직접 읽습니다(테스트 서버가 떠 있지 않을 때).
 *
 * 지우는 일이라 안전장치가 셋 있습니다.
 *   1. 관리자가 "평가 전용, 지워도 됨"을 확인하지 않았으면(EVAL_DB_CONFIRMED_BY가 비어 있으면) 거부합니다.
 *   2. 엔진 자신의 DB(spring.datasource.url)와 같은 연결이면 거부합니다.
 *   3. MySQL·MariaDB·PostgreSQL·H2만 지웁니다(그 밖의 DB는 지우는 방법을 몰라서 거부).
 * 스크립트 경로는 기준 리비전 소스 폴더 밖으로 나갈 수 없습니다.
 * </pre>
 */
@Service
public class EvalDb extends BaseObject {

	@Autowired
	private ProjectStore projectStore;

	@Autowired
	private ProjectBuildService projectBuildService;

	/** 엔진 자신의 DB 주소(평가 DB로 잘못 등록돼도 지우지 않게 하려고) */
	@Value("${spring.datasource.url:}")
	private String ownUrl;

	/**
	 * 평가 DB를 기준 리비전 상태로 되돌립니다.
	 *
	 * @param project AI_BENCH_PROJECT 한 행(BenchStore.project가 돌려준 Map)
	 * @return 한 일의 요약
	 * @throws IllegalStateException 안전장치에 걸렸거나 스크립트가 실패했을 때
	 */
	public String reset(Map<String, Object> project) {
		String projectId = (String) project.get("projectId");
		String confirmedBy = (String) project.get("evalDbConfirmedBy");
		if (confirmedBy == null || confirmedBy.isBlank()) {
			throw new IllegalStateException("평가 DB가 '평가 전용, 지워도 됨'으로 확인되지 않아 초기화하지 않습니다(평가 과제 화면에서 확인하세요): " + projectId);
		}
		File sourceRoot = this.sourceRootOf(project);
		List<String> scripts = scriptsOf((String) project.get("resetScripts"));
		try (Connection connection = this.open(project)) {
			int[] dropped = dropAll(connection);
			int run = 0;
			for (String path : scripts) {
				File file = new File(sourceRoot, path).getCanonicalFile();
				if (!file.getPath().startsWith(sourceRoot.getCanonicalPath() + File.separator) || !file.isFile()) {
					throw new IllegalStateException("초기화 스크립트를 기준 리비전 소스 안에서 찾지 못했습니다: " + path);
				}
				try {
					ScriptUtils.executeSqlScript(connection, new EncodedResource(new ByteArrayResource(Files.readAllBytes(file.toPath())), StandardCharsets.UTF_8));
				} catch (RuntimeException e) {
					throw new IllegalStateException("초기화 스크립트 " + path + " 실행에 실패했습니다 - " + rootMessage(e), e);
				}
				run++;
			}
			return "테이블 " + dropped[0] + "개, 뷰 " + dropped[1] + "개를 지우고 스크립트 " + run + "개를 실행했습니다.";
		} catch (java.io.IOException | SQLException e) {
			throw new IllegalStateException("평가 DB를 초기화하지 못했습니다 - " + e.getMessage(), e);
		}
	}

	/**
	 * 평가 DB에 SQL 글을 실행합니다(문장은 ;로 나눕니다). 평가 전용 확인이 없으면 거부합니다.
	 *
	 * @param project AI_BENCH_PROJECT 한 행
	 * @param sql     실행할 SQL 글
	 * @return 실행한 글 수는 알 수 없어 "반영했습니다" 안내
	 */
	public String applyScript(Map<String, Object> project, String sql) {
		String confirmedBy = (String) project.get("evalDbConfirmedBy");
		if (confirmedBy == null || confirmedBy.isBlank()) {
			throw new IllegalStateException("평가 DB가 '평가 전용'으로 확인되지 않아 SQL을 반영하지 않습니다.");
		}
		try (Connection connection = this.open(project)) {
			ScriptUtils.executeSqlScript(connection, new EncodedResource(new ByteArrayResource(sql.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8));
			return "SQL을 반영했습니다.";
		} catch (SQLException e) {
			throw new IllegalStateException("평가 DB에 SQL을 반영하지 못했습니다 - " + e.getMessage(), e);
		} catch (RuntimeException e) {
			throw new IllegalStateException("평가 DB에 SQL을 반영하지 못했습니다 - " + rootMessage(e), e);
		}
	}

	/**
	 * 평가 DB를 직접 읽습니다(읽기 전용 연결, 최대 maxRows행, 30초). 값은 JDBC 타입 그대로입니다.
	 */
	public List<List<Object>> query(Map<String, Object> project, String sql, int maxRows) {
		try (Connection connection = this.open(project)) {
			connection.setReadOnly(true);
			try (Statement statement = connection.createStatement()) {
				statement.setMaxRows(maxRows);
				statement.setQueryTimeout(30);
				try (ResultSet rs = statement.executeQuery(sql)) {
					int columns = rs.getMetaData().getColumnCount();
					List<List<Object>> rows = new ArrayList<List<Object>>();
					while (rs.next()) {
						List<Object> row = new ArrayList<Object>();
						for (int c = 1; c <= columns; c++) {
							row.add(rs.getObject(c));
						}
						rows.add(row);
					}
					return rows;
				}
			}
		} catch (SQLException e) {
			throw new IllegalStateException("평가 DB를 조회하지 못했습니다 - " + e.getMessage(), e);
		}
	}

	// ------------------------------------------------------------------ 연결과 안전장치

	/** 평가 DB 연결을 엽니다(자동 커밋). 엔진 자신의 DB이면 거부합니다. */
	Connection open(Map<String, Object> project) throws SQLException {
		String key = project.get("projectId") + "." + project.get("evalDbName");
		Map<String, String> setting = this.projectStore.connections().get(key);
		if (setting == null) {
			throw new IllegalStateException("프로젝트관리에 등록된 DB가 아닙니다: " + key);
		}
		if (sameDatabase(setting.get("url"), this.ownUrl)) {
			throw new IllegalStateException("평가 DB가 엔진 자신의 DB와 같아 쓰지 않습니다: " + key);
		}
		Connection connection = DriverManager.getConnection(plainUrl(setting.get("url")), setting.get("username"), setting.get("password"));
		connection.setAutoCommit(true);
		return connection;
	}

	private File sourceRootOf(Map<String, Object> project) {
		Map<String, Object> resolved = this.projectBuildService.resolve((String) project.get("projectId"), (String) project.get("baseRevision"));
		if (resolved == null) {
			throw new IllegalStateException("기준 리비전을 쓸 수 없습니다(빌드에 성공한 리비전이어야 합니다): " + project.get("baseRevision"));
		}
		return new File(String.valueOf(resolved.get("sourceRoot")));
	}

	// ------------------------------------------------------------------ 순수 도우미(시험 대상)

	/** log4jdbc 같은 감싸기를 벗긴 JDBC 주소 */
	static String plainUrl(String url) {
		return url == null ? "" : url.replace("jdbc:log4jdbc:", "jdbc:");
	}

	/** 두 JDBC 주소가 같은 데이터베이스를 가리키는지(감싸기·질의 문자열·localhost 표기를 무시) */
	static boolean sameDatabase(String a, String b) {
		if (a == null || b == null || a.isBlank() || b.isBlank()) {
			return false;
		}
		return normalize(a).equals(normalize(b));
	}

	private static String normalize(String url) {
		String text = plainUrl(url).toLowerCase();
		// ?옵션(MySQL·PostgreSQL)과 ;옵션(H2·SQL Server)을 떼고 주소만 비교한다
		for (char mark : new char[] { '?', ';' }) {
			int at = text.indexOf(mark);
			if (at >= 0) {
				text = text.substring(0, at);
			}
		}
		return text.replace("127.0.0.1", "localhost");
	}

	/** 초기화 스크립트 목록(한 줄에 하나, 빈 줄과 # 줄은 뺀다) */
	static List<String> scriptsOf(String text) {
		List<String> scripts = new ArrayList<String>();
		if (text != null) {
			for (String line : text.split("\\r?\\n")) {
				String path = line.trim();
				if (!path.isEmpty() && !path.startsWith("#")) {
					scripts.add(path);
				}
			}
		}
		return scripts;
	}

	/**
	 * 연결한 DB의 뷰와 테이블을 모두 지웁니다.
	 *
	 * @return {지운 테이블 수, 지운 뷰 수}
	 */
	static int[] dropAll(Connection connection) throws SQLException {
		DatabaseMetaData meta = connection.getMetaData();
		String product = meta.getDatabaseProductName().toLowerCase();
		boolean mysql = product.contains("mysql") || product.contains("mariadb");
		boolean postgres = product.contains("postgres");
		boolean h2 = product.equals("h2");
		if (!mysql && !postgres && !h2) {
			throw new IllegalStateException("이 DB(" + meta.getDatabaseProductName() + ")는 비우는 방법을 몰라 초기화하지 않습니다.");
		}
		String catalog = mysql ? connection.getCatalog() : null;
		String schema = mysql ? null : (postgres ? connection.getSchema() : "PUBLIC");
		List<String> tables = namesOf(meta, catalog, schema, "TABLE");
		List<String> views = namesOf(meta, catalog, schema, "VIEW");
		try (Statement statement = connection.createStatement()) {
			if (mysql) {
				statement.execute("SET FOREIGN_KEY_CHECKS = 0");
			}
			for (String view : views) {
				statement.execute("DROP VIEW " + quote(connection, view));
			}
			for (String table : tables) {
				statement.execute("DROP TABLE " + quote(connection, table) + (mysql ? "" : " CASCADE"));
			}
			if (mysql) {
				statement.execute("SET FOREIGN_KEY_CHECKS = 1");
			}
		}
		return new int[] { tables.size(), views.size() };
	}

	private static List<String> namesOf(DatabaseMetaData meta, String catalog, String schema, String type) throws SQLException {
		List<String> names = new ArrayList<String>();
		try (ResultSet rs = meta.getTables(catalog, schema, "%", new String[] { type })) {
			while (rs.next()) {
				names.add(rs.getString("TABLE_NAME"));
			}
		}
		return names;
	}

	private static String quote(Connection connection, String name) throws SQLException {
		String q = connection.getMetaData().getIdentifierQuoteString();
		String quote = q == null || q.isBlank() ? "" : q.trim();
		return quote + name.replace(quote, quote + quote) + quote;
	}

	private static String rootMessage(Throwable e) {
		Throwable t = e;
		while (t.getCause() != null && t.getCause() != t) {
			t = t.getCause();
		}
		return t.getMessage();
	}

}
