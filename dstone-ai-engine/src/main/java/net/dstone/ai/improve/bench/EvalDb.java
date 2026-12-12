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

import net.dstone.ai.common.project.JdbcUrls;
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
			limitLockWait(connection);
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
	 * <pre>
	 * Agent가 쓴 SQL(승인 정책의 할 일, 채점 때 다시 반영)을 평가 DB에 실행합니다. 평가 전용 확인이 없으면 거부합니다.
	 * Agent가 쓴 글이라 믿지 않습니다. 실행 전에 문장을 모두 검사해 하나라도 걸리면 아무것도 실행하지 않습니다.
	 *   - 테이블·뷰·인덱스·시퀀스 만들기/바꾸기/지우기, INSERT/UPDATE/DELETE/TRUNCATE, COMMENT ON만 받습니다.
	 *     (USE, GRANT, CREATE DATABASE, SET, CALL, COPY, LOAD DATA 같은 것은 거부)
	 *   - 대상 이름에 다른 DB·스키마를 붙였으면(other.T) 거부합니다. 평가 DB 계정이 다른 DB에 권한이 있어도 건드리지 못하게 하려는 것입니다.
	 *   - 파일을 읽고 쓰는 함수(INTO OUTFILE, LOAD_FILE, pg_read_file 등)가 보이면 거부합니다.
	 * </pre>
	 *
	 * @param project AI_BENCH_PROJECT 한 행
	 * @param sql     실행할 SQL 글
	 * @return 실행한 문장 수 안내
	 */
	public String applyScript(Map<String, Object> project, String sql) {
		String confirmedBy = (String) project.get("evalDbConfirmedBy");
		if (confirmedBy == null || confirmedBy.isBlank()) {
			throw new IllegalStateException("평가 DB가 '평가 전용'으로 확인되지 않아 SQL을 반영하지 않습니다.");
		}
		List<String> statements = new ArrayList<String>();
		for (String statement : splitStatements(sql)) {
			// 문서의 '확인용 SELECT'는 바꾸는 것이 없으니 실행하지 않고 넘어간다
			if (!statement.trim().toUpperCase().startsWith("SELECT")) {
				statements.add(statement);
			}
		}
		try (Connection connection = this.open(project)) {
			List<String> own = new ArrayList<String>();
			if (connection.getCatalog() != null) {
				own.add(connection.getCatalog().toLowerCase());
			}
			if (connection.getSchema() != null) {
				own.add(connection.getSchema().toLowerCase());
			}
			for (String statement : statements) {
				String problem = refuseReason(statement, own);
				if (problem != null) {
					throw new IllegalStateException("Agent가 쓴 SQL을 반영하지 않았습니다(" + problem + "): " + abbreviate(statement));
				}
			}
			limitLockWait(connection);
			try (Statement st = connection.createStatement()) {
				for (String statement : statements) {
					try {
						st.execute(statement);
					} catch (SQLException e) {
						throw new IllegalStateException("평가 DB에 SQL을 반영하지 못했습니다 - " + e.getMessage() + ": " + abbreviate(statement), e);
					}
				}
			}
			return "SQL " + statements.size() + "문장을 반영했습니다.";
		} catch (SQLException e) {
			throw new IllegalStateException("평가 DB에 SQL을 반영하지 못했습니다 - " + e.getMessage(), e);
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
		if (JdbcUrls.sameDatabase(setting.get("url"), this.ownUrl)) {
			throw new IllegalStateException("평가 DB가 엔진 자신의 DB와 같아 쓰지 않습니다: " + key);
		}
		String confirmed = (String) project.get("evalDbConfirmedUrl");
		if (confirmed != null && !confirmed.equals(fingerprint(setting))) {
			throw new IllegalStateException("평가 전용으로 확인한 뒤 프로젝트관리에서 이 DB의 연결(주소·계정)이 바뀌었습니다. 평가 과제 화면에서 다시 확인하세요: " + key);
		}
		Connection connection = DriverManager.getConnection(JdbcUrls.plain(setting.get("url")), setting.get("username"), setting.get("password"));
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

	/** 확인할 때 남기는 연결 지문(다듬은 주소 + 계정). 연결이 바뀌었는지 볼 때 씁니다 */
	public static String fingerprint(Map<String, String> setting) {
		return JdbcUrls.normalize(setting.get("url")) + "|" + (setting.get("username") == null ? "" : setting.get("username"));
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
		// 비어 있으면 JDBC가 모든 DB·스키마의 테이블을 돌려주므로 거부한다
		if (mysql && (catalog == null || catalog.isBlank())) {
			throw new IllegalStateException("연결 주소에 DB 이름이 없어 초기화하지 않습니다(jdbc:mysql://호스트:포트/DB이름).");
		}
		if (!mysql && (schema == null || schema.isBlank())) {
			throw new IllegalStateException("연결의 기본 스키마를 알 수 없어 초기화하지 않습니다.");
		}
		// 스키마 이름은 LIKE 패턴으로 쓰이므로 _ % 를 이스케이프한다(test_a 가 testXa 와 맞지 않게)
		String schemaPattern = schema == null ? null : escapePattern(schema, meta.getSearchStringEscape());
		List<String> tables = namesOf(meta, catalog, schemaPattern, "TABLE");
		List<String> views = namesOf(meta, catalog, schemaPattern, "VIEW");
		try (Statement statement = connection.createStatement()) {
			if (mysql) {
				statement.execute("SET FOREIGN_KEY_CHECKS = 0");
			}
			// 이름 앞에 DB·스키마를 붙여 그 DB·스키마의 것만 지운다
			String owner = quote(connection, mysql ? catalog : schema) + ".";
			for (String view : views) {
				statement.execute("DROP VIEW IF EXISTS " + owner + quote(connection, view) + (mysql ? "" : " CASCADE"));
			}
			for (String table : tables) {
				statement.execute("DROP TABLE IF EXISTS " + owner + quote(connection, table) + (mysql ? "" : " CASCADE"));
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

	/**
	 * 잠금을 오래 기다리지 않게 합니다. 다른 실행의 테스트 서버가 커밋하지 않은 연결을 쥐고 있으면 DROP이 끝없이 기다릴 수 있어서,
	 * 30초 안에 못 얻으면 실패하게 합니다(MySQL lock_wait_timeout 기본값은 1년).
	 */
	static void limitLockWait(Connection connection) throws SQLException {
		String product = connection.getMetaData().getDatabaseProductName().toLowerCase();
		try (Statement statement = connection.createStatement()) {
			if (product.contains("mysql") || product.contains("mariadb")) {
				statement.execute("SET SESSION lock_wait_timeout = 30");
				statement.execute("SET SESSION innodb_lock_wait_timeout = 30");
			} else if (product.contains("postgres")) {
				statement.execute("SET lock_timeout = '30s'");
			}
		}
	}

	static String escapePattern(String name, String escape) {
		if (escape == null || escape.isEmpty()) {
			return name;
		}
		return name.replace(escape, escape + escape).replace("_", escape + "_").replace("%", escape + "%");
	}

	/** SQL 글을 ; 로 문장마다 나눕니다(따옴표·주석 안의 ; 는 나누지 않음, 주석은 뺌, 빈 문장은 버림) */
	static List<String> splitStatements(String sql) {
		List<String> statements = new ArrayList<String>();
		if (sql == null) {
			return statements;
		}
		StringBuilder current = new StringBuilder();
		char quote = 0;
		int i = 0;
		int n = sql.length();
		while (i < n) {
			char c = sql.charAt(i);
			if (quote != 0) {
				current.append(c);
				if (c == quote) {
					if (i + 1 < n && sql.charAt(i + 1) == quote) {
						current.append(quote);
						i++;
					} else {
						quote = 0;
					}
				}
				i++;
				continue;
			}
			if (c == '\'' || c == '"' || c == '`') {
				quote = c;
				current.append(c);
				i++;
			} else if (c == '-' && i + 1 < n && sql.charAt(i + 1) == '-') {
				while (i < n && sql.charAt(i) != '\n') {
					i++;
				}
			} else if (c == '#' && current.toString().isBlank()) {
				while (i < n && sql.charAt(i) != '\n') {
					i++;
				}
			} else if (c == '/' && i + 1 < n && sql.charAt(i + 1) == '*') {
				int end = sql.indexOf("*/", i + 2);
				i = end < 0 ? n : end + 2;
				current.append(' ');
			} else if (c == ';') {
				if (!current.toString().isBlank()) {
					statements.add(current.toString().trim());
				}
				current.setLength(0);
				i++;
			} else {
				current.append(c);
				i++;
			}
		}
		if (!current.toString().isBlank()) {
			statements.add(current.toString().trim());
		}
		return statements;
	}

	/** 받는 문장의 앞부분과, 그 뒤에 오는 대상 이름 */
	private static final java.util.regex.Pattern ALLOWED = java.util.regex.Pattern.compile(
		"^(CREATE\\s+(?:UNIQUE\\s+)?INDEX\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?\\S+\\s+ON|CREATE\\s+(?:OR\\s+REPLACE\\s+)?VIEW(?:\\s+IF\\s+NOT\\s+EXISTS)?"
			+ "|CREATE\\s+(?:TABLE|SEQUENCE)(?:\\s+IF\\s+NOT\\s+EXISTS)?|ALTER\\s+(?:TABLE|SEQUENCE|VIEW)(?:\\s+IF\\s+EXISTS)?"
			+ "|DROP\\s+(?:TABLE|VIEW|SEQUENCE|INDEX)(?:\\s+IF\\s+EXISTS)?|INSERT\\s+INTO|UPDATE|DELETE\\s+FROM|TRUNCATE(?:\\s+TABLE)?"
			+ "|COMMENT\\s+ON\\s+(?:TABLE|COLUMN|VIEW|INDEX|SEQUENCE))\\s+([^\\s(,]+(?:\\s*,\\s*[^\\s(,]+)*)",
		java.util.regex.Pattern.CASE_INSENSITIVE);

	/** 어디에 있든 거부하는 것(파일 읽기·쓰기, 서버 명령) */
	private static final java.util.regex.Pattern FORBIDDEN_ANYWHERE = java.util.regex.Pattern.compile(
		"\\bINTO\\s+(?:OUTFILE|DUMPFILE)\\b|\\bLOAD_FILE\\s*\\(|\\bpg_(?:read|ls|stat)_\\w*\\s*\\(|\\blo_(?:import|export)\\s*\\(|\\bdblink\\w*\\s*\\(|\\bFROM\\s+PROGRAM\\b|\\bRENAME\\s+(?:TO|AS)\\s+[^\\s.]+\\s*\\.",
		java.util.regex.Pattern.CASE_INSENSITIVE);

	/**
	 * Agent가 쓴 문장 하나를 받을 수 없는 이유. 받을 수 있으면 null.
	 *
	 * @param own 평가 DB의 이름들(소문자, 카탈로그·스키마). 대상 이름에 이것이 아닌 것이 붙었으면 거부
	 */
	static String refuseReason(String statement, List<String> own) {
		String text = statement.trim().replaceAll("\\s+", " ");
		if (FORBIDDEN_ANYWHERE.matcher(text).find()) {
			return "파일·서버를 건드리는 구문";
		}
		java.util.regex.Matcher m = ALLOWED.matcher(text);
		if (!m.find()) {
			return "받지 않는 종류의 문장";
		}
		// COMMENT ON COLUMN 은 표.열 이 기본이라 점이 두 개일 때만 앞이 DB·스키마다
		boolean column = text.toUpperCase().startsWith("COMMENT ON COLUMN");
		for (String name : m.group(2).split(",")) {
			String target = name.trim();
			int dot = indexOfUnquotedDot(target);
			if (column && (dot < 0 || indexOfUnquotedDot(target.substring(dot + 1)) < 0)) {
				dot = -1;
			}
			if (dot >= 0) {
				String owner = target.substring(0, dot).replace("`", "").replace("\"", "").trim().toLowerCase();
				if (!own.contains(owner)) {
					return "다른 DB·스키마(" + owner + ")의 대상";
				}
			}
		}
		return null;
	}

	private static int indexOfUnquotedDot(String name) {
		char quote = 0;
		for (int i = 0; i < name.length(); i++) {
			char c = name.charAt(i);
			if (quote != 0) {
				if (c == quote) {
					quote = 0;
				}
			} else if (c == '`' || c == '"') {
				quote = c;
			} else if (c == '.') {
				return i;
			}
		}
		return -1;
	}

	private static String abbreviate(String statement) {
		String one = statement.replaceAll("\\s+", " ").trim();
		return one.length() > 120 ? one.substring(0, 120) + "…" : one;
	}

	private static String rootMessage(Throwable e) {
		Throwable t = e;
		while (t.getCause() != null && t.getCause() != t) {
			t = t.getCause();
		}
		return t.getMessage();
	}

}
