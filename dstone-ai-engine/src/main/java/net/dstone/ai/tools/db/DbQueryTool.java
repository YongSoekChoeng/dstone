package net.dstone.ai.tools.db;

import java.io.Reader;
import java.sql.Types;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.consts.Constants;
import net.dstone.ai.common.llm.RepeatedText;
import net.dstone.ai.common.project.JdbcUrls;
import net.dstone.ai.common.project.ProjectStore;
import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.tools.build.testserver.TestDriverClient;
import net.dstone.ai.tools.build.testserver.TestServerRegistry;
import net.dstone.common.core.BaseObject;
import net.dstone.common.utils.LogUtil;
import net.dstone.common.utils.StringUtil;
import net.dstone.ai.common.annotation.ReplaySafe;

/**
 * <pre>
 * 미리 등록해 둔 DB에서 테이블 구조를 보고 조회 쿼리를 실행하는 Tool입니다.
 *
 *   dbListConnections   등록된 DB 별칭 목록(주소, 계정, 설명)
 *   dbFindConnections   이름이 정해 준 글자로 시작하는 DB 별칭만 목록으로(TOOL step이 "볼 수 있는 DB가 있나"를 가릴 때)
 *   dbListTables        테이블 / 뷰 목록
 *   dbDescribeTable     테이블 하나의 컬럼, 타입, PK, 코멘트
 *   dbQuery             조회(SELECT) 문장 하나 실행
 *   dbProfileColumns    컬럼마다 값 분포(값별 비율·건수 상위 몇 개, 빈 값). 규칙이 어느 데이터에 걸리는지 볼 때
 *                       DB가 모아 둔 통계를 먼저 읽고, 쓸 수 없으면 앞쪽 N건 표본으로 센다(테이블 전체를 훑지 않는다)
 *   dbValueExists       값 몇 개가 테이블에 있는지(빈 값 포함) 하나씩 확인. 색인이 있으면 전체에서, 없으면 앞쪽 N건 안에서 한 건만 찾고 멈춘다
 *
 * 테스트 서버가 떠 있는 동안에는 테스트 DB도 별칭 "test-…"로 조회합니다(tools.build.testserver.TestServerRegistry).
 * 그 별칭의 dbQuery는 테스트 서버 안의 같은 연결에서 실행해 커밋하지 않은 테스트 데이터가 보입니다. 테이블·구조 조회는 개발 DB로 합니다.
 *
 * 접속 정보는 LLM에게서 받지 않습니다. 프로젝트관리에 등록한 DB(별칭 "프로젝트ID.DB이름")와 설정(dstone.ai.tool.db.connections.{별칭})에 적어 둔 DB만,
 * 별칭으로만 부를 수 있습니다. 등록된 DB가 없으면(기본값) 모든 호출이 실패 문구로 끝나므로,
 * 별칭을 등록하는 것이 곧 "이 Tool을 켠 상태"입니다.
 *
 * 어떤 DB를 등록해야 하는지는 KnowledgeTool.knowledgeDatasources(분석한 애플리케이션의 데이터소스 설정)로 찾습니다.
 * 분석 결과에는 비밀번호가 없으므로(****) 사람이 여기에 ENC(...)로 등록해야 접속할 수 있습니다.
 *
 * 대상 DB는 대용량이라고 보고, 행 수를 막지 않은 입력의 집계는 dbQuery가 거절합니다(DbAggregateGuard).
 *
 * 쓰기를 막는 장치는 세 겹입니다.
 *   1. DbSqlGuard: 실행 전에 조회 문장 하나인지 확인
 *   2. 읽기 전용 연결(Connection.setReadOnly)
 *   3. 자동 커밋을 끄고, 끝나면 항상 롤백
 * 그래도 DB 계정은 읽기 권한만 있는 것으로 등록하기를 권합니다(함수 호출의 부작용까지는 막지 못합니다).
 *
 * 결과는 대화에 쌓여 뒤의 LLM 호출마다 다시 실리므로 짧게 줄입니다(행 수, 칸 하나의 글자 수 상한).
 * 비밀번호처럼 보이는 이름의 컬럼은 값 대신 ****를 돌려줍니다.
 * </pre>
 */
@AiTool
public class DbQueryTool extends BaseObject implements DisposableBean {

	/** 설정(max-rows)이 없을 때 dbQuery가 돌려주는 최대 행 수 */
	private static final int DEFAULT_MAX_ROWS = 100;

	/** 설정(max-cell-chars)이 없을 때 칸 하나의 최대 글자 수 */
	private static final int DEFAULT_MAX_CELL_CHARS = 200;

	/** 설정(query-timeout-seconds)이 없을 때 쿼리 대기 시간(초) */
	private static final int DEFAULT_QUERY_TIMEOUT_SECONDS = 30;
	/** 없는 테이블·열 안내에 붙일 개수(설정 dstone.ai.tool.db.suggest.max-tables, max-columns) */
	private static final int DEFAULT_SUGGEST_TABLES = 8;
	private static final int DEFAULT_SUGGEST_COLUMNS = 60;

	/** 설정(mask-columns)이 없을 때 값을 가리는 컬럼 이름 */
	private static final String DEFAULT_MASK_COLUMNS = "(?i)(password|passwd|pwd|secret|token|api_?key|ssn|jumin|resident_?no|card_?no)";

	/** 설정(test-write.max-rows)이 없을 때 dbWrite 한 문장이 바꿀 수 있는 최대 행 수 */
	private static final int DEFAULT_TEST_WRITE_MAX_ROWS = 50;

	/** dbProfileColumns가 한 번에 보는 최대 컬럼 수 */
	private static final int MAX_PROFILE_COLUMNS = 10;

	/** dbProfileColumns가 컬럼마다 돌려주는 값 수(기본, 상한) */
	private static final int DEFAULT_PROFILE_VALUES = 20;
	private static final int MAX_PROFILE_VALUES = 50;

	/** 설정(profile-sample-rows)이 없을 때, 값 분포를 표본으로 셀 때 앞에서부터 읽는 행 수 */
	private static final int DEFAULT_PROFILE_SAMPLE_ROWS = 10000;

	/** dbValueExists가 한 번에 확인하는 최대 값 수 */
	private static final int MAX_VALUE_CHECKS = 10;

	/** 테이블 목록 / 컬럼 목록에서 돌려주는 최대 줄 수 */
	private static final int MAX_LINES = 200;

	@Autowired
	private Environment environment;

	/** 프로젝트 관리의 DB 목록. 단위 테스트처럼 직접 만든 Tool에서는 null이다 */
	@Autowired
	private ProjectStore projectStore;

	/** 떠 있는 격리 시험 DB 목록. 직접 만든 Tool에서는 null이다 */
	@Autowired
	private TestServerRegistry sandboxRegistry;

	/** 별칭마다 하나씩 만든 커넥션 풀. 처음 부를 때 만든다 */
	private final Map<String, Pool> pools = new ConcurrentHashMap<String, Pool>();

	/** 커넥션 풀과, 그 풀을 만들 때의 설정 */
	private static class Pool {
		final String signature;
		final HikariDataSource dataSource;

		Pool(String signature, HikariDataSource dataSource) {
			this.signature = signature;
			this.dataSource = dataSource;
		}
	}

	@ReplaySafe
	@Tool(description = "조회할 수 있도록 등록된 DB의 별칭 목록을 돌려준다(JDBC 주소, 계정, 설명). 다른 db Tool에 넘길 alias를 모를 때 먼저 부른다. "
		+ "knowledgeDatasources로 찾은 애플리케이션의 JDBC 주소와 같은 주소의 별칭을 고르면 그 애플리케이션의 DB다.")
	public String dbListConnections() {
		Map<String, DbConnectionSetting> connections = this.connections();
		if (connections.isEmpty()) {
			return "실패: 등록된 DB가 없습니다. 관리자가 프로젝트관리에서 프로젝트 DB를 등록해야 합니다.";
		}
		StringBuilder sb = new StringBuilder();
		Iterator<Map.Entry<String, DbConnectionSetting>> it = connections.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<String, DbConnectionSetting> entry = it.next();
			DbConnectionSetting setting = entry.getValue();
			sb.append(entry.getKey()).append("  ").append(maskUrl(setting.getUrl())).append("  user=").append(nvl(setting.getUsername()));
			if (!StringUtil.isEmpty(setting.getSchema())) {
				sb.append("  schema=").append(setting.getSchema());
			}
			if (!StringUtil.isEmpty(setting.getDescription())) {
				sb.append("  - ").append(setting.getDescription());
			}
			sb.append('\n');
		}
		return sb.toString();
	}

	/**
	 * <pre>
	 * 별칭이 prefix로 시작하는 DB만 골라 별칭 목록을 돌려줍니다. 하나도 없으면 빈 목록입니다(실패가 아닙니다).
	 * TOOL step이 먼저 불러 "볼 수 있는 DB가 있는지"를 Agent 입력으로 넘길 때 씁니다.
	 * 등록 여부만 보고 접속은 해 보지 않습니다.
	 * </pre>
	 */
	@ReplaySafe
	@Tool(description = "등록된 DB 가운데 별칭이 주어진 글자로 시작하는 것의 별칭 목록을 돌려준다. 없으면 빈 목록. 접속은 해 보지 않는다.")
	public List<String> dbFindConnections(@ToolParam(description = "별칭의 앞 글자. 생략하면 전부", required = false) String prefix) {
		String head = nvl(prefix).trim();
		List<String> aliases = new ArrayList<String>();
		for (String alias : this.connections().keySet()) {
			if (alias.startsWith(head)) {
				aliases.add(alias);
			}
		}
		return aliases;
	}

	@ReplaySafe
	@Tool(description = "등록된 DB의 테이블과 뷰 목록을 돌려준다(종류, 스키마.이름, 코멘트). 이름 일부로 좁힐 수 있다.")
	public String dbListTables(@ToolParam(description = "DB 별칭(dbListConnections 결과)") String alias,
		@ToolParam(description = "테이블 이름에 들어 있는 글자. 생략하면 전부", required = false) String nameContains,
		@ToolParam(description = "스키마(MySQL은 데이터베이스 이름). 생략하면 등록한 기본 스키마", required = false) String schema) {
		DbConnectionSetting setting = this.connections().get(nvl(alias).trim());
		if (setting == null) {
			return this.unknownAlias(alias);
		}
		Connection connection = null;
		try {
			connection = this.open(alias.trim(), setting);
			DatabaseMetaData meta = connection.getMetaData();
			Scope scope = this.scope(connection, meta, StringUtil.isEmpty(schema) ? setting.getSchema() : schema);
			List<String> lines = new ArrayList<String>();
			int total = 0;
			List<String> patterns = casesOf(StringUtil.isEmpty(nameContains) ? null : nameContains.trim());
			for (int p = 0; p < patterns.size() && total == 0; p++) {
				String pattern = patterns.get(p) == null ? "%" : "%" + patterns.get(p) + "%";
				ResultSet rs = meta.getTables(scope.catalog, scope.schema, pattern, new String[] { "TABLE", "VIEW" });
				try {
					while (rs.next()) {
						total++;
						if (lines.size() < MAX_LINES) {
							String owner = nvl(rs.getString("TABLE_SCHEM")).length() > 0 ? rs.getString("TABLE_SCHEM") : nvl(rs.getString("TABLE_CAT"));
							String remarks = oneLine(rs.getString("REMARKS"));
							lines.add(rs.getString("TABLE_TYPE") + "  " + (owner.length() > 0 ? owner + "." : "") + rs.getString("TABLE_NAME")
								+ (remarks.length() > 0 ? "  - " + remarks : ""));
						}
					}
				} finally {
					rs.close();
				}
			}
			this.audit(alias, "listTables " + nvl(nameContains), total + "건");
			if (total == 0) {
				return "테이블이 없습니다(스키마=" + scope.label() + (StringUtil.isEmpty(nameContains) ? "" : ", 이름에 '" + nameContains + "' 포함") + ").";
			}
			StringBuilder sb = new StringBuilder();
			sb.append("스키마: ").append(scope.label()).append('\n');
			for (int i = 0; i < lines.size(); i++) {
				sb.append(lines.get(i)).append('\n');
			}
			appendMore(sb, total, lines.size());
			return sb.toString();
		} catch (Exception e) {
			this.audit(alias, "listTables " + nvl(nameContains), "실패 " + e.getMessage());
			return "실패: 테이블 목록을 읽지 못했습니다 - " + oneLine(e.getMessage());
		} finally {
			this.close(connection);
		}
	}

	@ReplaySafe
	@Tool(description = "테이블 하나의 컬럼(순서, 이름, 타입, NULL 허용, PK, 코멘트)을 돌려준다. 쿼리를 쓰기 전에 컬럼 이름을 확인할 때 쓴다.")
	public String dbDescribeTable(@ToolParam(description = "DB 별칭(dbListConnections 결과)") String alias,
		@ToolParam(description = "테이블 이름(정확히). 대소문자는 DB에 맞춰 찾아 본다") String table,
		@ToolParam(description = "스키마(MySQL은 데이터베이스 이름). 생략하면 등록한 기본 스키마", required = false) String schema) {
		DbConnectionSetting setting = this.connections().get(nvl(alias).trim());
		if (setting == null) {
			return this.unknownAlias(alias);
		}
		if (StringUtil.isEmpty(table)) {
			return "실패: table이 비어 있습니다.";
		}
		String tableName = table.trim();
		// SCHEMA.TABLE 로 주면 나눈다
		String schemaName = StringUtil.isEmpty(schema) ? setting.getSchema() : schema;
		int dot = tableName.lastIndexOf('.');
		if (dot > 0) {
			schemaName = tableName.substring(0, dot);
			tableName = tableName.substring(dot + 1);
		}
		Connection connection = null;
		try {
			connection = this.open(alias.trim(), setting);
			DatabaseMetaData meta = connection.getMetaData();
			Scope scope = this.scope(connection, meta, schemaName);
			List<String> names = casesOf(tableName);
			for (int n = 0; n < names.size(); n++) {
				String name = names.get(n);
				String described = this.describe(meta, scope, name);
				if (described != null) {
					this.audit(alias, "describeTable " + name, "성공");
					return described;
				}
			}
			this.audit(alias, "describeTable " + tableName, "없음");
			return "실패: 테이블이 없습니다: " + tableName + " (스키마=" + scope.label() + "). dbListTables로 이름을 확인하세요.";
		} catch (Exception e) {
			this.audit(alias, "describeTable " + tableName, "실패 " + e.getMessage());
			return "실패: 테이블 구조를 읽지 못했습니다 - " + oneLine(e.getMessage());
		} finally {
			this.close(connection);
		}
	}

	@ReplaySafe
	@Tool(description = "등록된 DB에서 조회(SELECT) 문장 하나를 실행하고 결과를 돌려준다. INSERT/UPDATE/DELETE/DDL과 여러 문장은 실행하지 않는다. "
		+ "결과는 정해진 행 수까지만 오므로, 필요한 컬럼과 조건(WHERE)을 좁혀서 쓴다. 컬럼 이름을 모르면 dbDescribeTable을 먼저 부른다. "
		+ "집계(COUNT, GROUP BY, DISTINCT 등)는 행 수를 막은 안쪽 조회(서브쿼리) 위에서만 실행한다.")
	public String dbQuery(@ToolParam(description = "DB 별칭(dbListConnections 결과)") String alias,
		@ToolParam(description = "실행할 SELECT 문장 하나. 세미콜론으로 여러 문장을 잇지 않는다") String sql,
		@ToolParam(description = "돌려받을 최대 행 수. 생략하거나 상한보다 크면 상한까지", required = false) Integer maxRows) {
		DbConnectionSetting setting = this.connections().get(nvl(alias).trim());
		if (setting == null) {
			return this.unknownAlias(alias);
		}
		String trimmed = trimSql(sql);
		String problem = DbSqlGuard.check(trimmed);
		if (problem != null) {
			this.audit(alias, trimmed, "거부 " + problem);
			return "실패: " + problem;
		}
		int scanRows = this.profileSampleRows();
		if (DbAggregateGuard.aggregatesUnbounded(trimmed, scanRows)) {
			this.audit(alias, trimmed, "거부 행 수를 막지 않은 집계");
			return "실패: 테이블 전체를 읽을 수 있는 집계(COUNT·SUM·MIN·MAX·AVG·GROUP BY·DISTINCT)는 실행하지 않습니다. " + DbDialect.boundedHint(scanRows);
		}
		int limit = this.maxRows();
		if (maxRows != null && maxRows.intValue() > 0 && maxRows.intValue() < limit) {
			limit = maxRows.intValue();
		}
		String viaTestServer = this.queryTestServer(alias.trim(), trimmed, limit);
		if (viaTestServer != null) {
			return viaTestServer;
		}
		Connection connection = null;
		Statement statement = null;
		try {
			connection = this.open(alias.trim(), setting);
			statement = connection.createStatement();
			// 한 행 더 읽어서 "더 있다"를 알린다
			statement.setMaxRows(limit + 1);
			statement.setFetchSize(limit + 1);
			statement.setQueryTimeout(this.queryTimeoutSeconds());
			ResultSet rs = statement.executeQuery(trimmed);
			String result;
			int rows;
			try {
				StringBuilder sb = new StringBuilder();
				rows = this.writeRows(rs, limit, sb);
				result = sb.toString();
			} finally {
				rs.close();
			}
			this.audit(alias, trimmed, rows + "행");
			return result;
		} catch (Exception e) {
			this.audit(alias, trimmed, "실패 " + e.getMessage());
			return "실패: 쿼리 실행 오류 - " + oneLine(e.getMessage()) + this.hint(alias.trim(), setting, trimmed, e.getMessage());
		} finally {
			if (statement != null) {
				try {
					statement.close();
				} catch (Exception ignore) {
					// 닫다가 난 오류는 결과와 상관없다
				}
			}
			this.close(connection);
		}
	}

	/**
	 * <pre>
	 * 테스트 서버의 DB에 확인용 재료(시험 데이터)를 만듭니다. INSERT, UPDATE, DELETE 한 문장을 앱과 같은 연결에서 실행합니다.
	 *
	 * 쓰는 곳은 테스트 서버 별칭(test-…) 하나뿐입니다. 테스트 드라이버가 앱의 연결을 커밋하지 않는 트랜잭션 하나로 묶고 있어서,
	 * 여기서 바꾼 것은 앱이 바로 보고 시험이 끝나면 엔진의 되돌리기(TestDriverClient.rollback)가 함께 되돌립니다.
	 * 등록된 일반 별칭에는 쓰기 연결을 열지 않습니다. 테스트 서버가 아직 그 DB에 연결하지 않았으면 쓰지 않습니다
	 * (그때 개발 DB로 바로 쓰면 되돌릴 수 없기 때문입니다).
	 *
	 * 막는 것: 문장 둘 이상, DDL, 프로시저 호출, WHERE 없는 UPDATE·DELETE(DbSqlGuard.checkWrite와 드라이버가 두 번 봄),
	 * 기존 행을 복사하지 않는 INSERT(VALUES, FROM 없는 SELECT, FROM DUAL. 앱이 계산해 남기는 칸을 손으로 짓지 않게),
	 * 한 문장에 바뀌는 행이 상한(test-write.max-rows, 기본 50)을 넘는 것(드라이버가 그 문장만 되돌림).
	 * 실행한 문장과 바뀐 행 수는 감사 로그(tool-audit)에 남고, 테스트 서버 명부(TestServerRegistry)에도 쌓입니다.
 * 명부의 기록은 부른 step id와 forEach 항목 id를 함께 담고, 되돌리기가 성공하면 비워지며 testServerWrites Tool이 읽습니다.
	 * 바깥(DB)을 바꾸므로 @ReplaySafe를 붙이지 않습니다.
	 * </pre>
	 */
	@Tool(description = "테스트 서버의 DB에 확인에 필요한 재료(시험 데이터)를 만든다. INSERT, UPDATE, DELETE 한 문장을 앱과 같은 연결에서 실행하고 바뀐 행 수를 돌려준다. "
		+ "테스트 서버 별칭(test-…)에만 쓸 수 있고, 커밋하지 않으므로 시험이 끝나면 모두 되돌려진다. "
		+ "INSERT는 기존 행을 복사하는 INSERT ... SELECT ... FROM 테이블만 받는다(VALUES로 값을 지어 넣지 않는다). "
		+ "WHERE 없는 UPDATE·DELETE, 여러 문장, DDL은 실행하지 않고, 한 문장에 바뀌는 행이 상한을 넘으면 그 문장을 되돌린다. "
		+ "확인할 조작 자체(버튼을 눌러 상태가 바뀌는 것 등)는 이것으로 만들지 말고 화면에서 한다.")
	public String dbWrite(@ToolParam(description = "테스트 서버 DB 별칭(startTestServer 결과의 test-…)") String alias,
		@ToolParam(description = "실행할 INSERT, UPDATE, DELETE 문장 하나. 기존 행을 복사할 때는 INSERT ... SELECT를 쓴다") String sql, ToolContext toolContext) {
		String name = nvl(alias).trim();
		String trimmed = trimSql(sql);
		if (this.sandboxRegistry == null || !name.startsWith(TestServerRegistry.ALIAS_PREFIX)) {
			this.audit(name, nvl(trimmed), "쓰기 거부 테스트 서버 별칭이 아님");
			return "실패: 쓰기는 테스트 서버 별칭(" + TestServerRegistry.ALIAS_PREFIX + "…)에만 합니다. startTestServer 결과의 테스트 DB 별칭을 쓰세요.";
		}
		Map<String, String> setting = this.sandboxRegistry.connections().get(name);
		if (setting == null || setting.get("control") == null) {
			this.audit(name, nvl(trimmed), "쓰기 거부 떠 있는 테스트 서버 없음");
			return "실패: 떠 있는 테스트 서버의 별칭이 아닙니다: " + name + ". startTestServer를 먼저 부르세요.";
		}
		String problem = DbSqlGuard.checkWrite(trimmed);
		if (problem != null) {
			this.audit(name, nvl(trimmed), "쓰기 거부 " + problem);
			return "실패: " + problem;
		}
		int limit = this.intProperty("test-write.max-rows", DEFAULT_TEST_WRITE_MAX_ROWS);
		TestDriverClient.QueryResult result = new TestDriverClient(new java.io.File(setting.get("control"))).write(setting.get("url"), setting.get("username"), trimmed, limit);
		if ("NOCONN".equals(result.status)) {
			this.audit(name, trimmed, "쓰기 거부 앱이 아직 DB에 연결하지 않음");
			return "실패: 테스트 서버의 앱이 아직 이 DB에 연결하지 않았습니다. 화면을 한 번 열어 앱이 DB를 쓰게 한 뒤 다시 실행하세요.";
		}
		if (!"OK".equals(result.status)) {
			this.audit(name, trimmed, "쓰기 실패 " + result.message);
			return "실패: " + oneLine(result.message);
		}
		this.audit(name, trimmed, "쓰기 " + result.message + "행(테스트 서버 연결, 커밋 안 함)");
		this.sandboxRegistry.recordWrite(name, trimmed, result.message, StepRef.from(toolContext));
		return result.message + "행을 바꿨습니다(테스트 서버 연결, 시험이 끝나면 되돌림). 조건대로 됐는지 dbQuery로 확인하세요.";
	}

	/**
	 * <pre>
	 * 컬럼마다 값 분포를 돌려줍니다. 규칙(코드값, 구분, 상태)이 실제 데이터의 어느 값에 걸리는지 볼 때 씁니다.
	 * 예: 상태 코드 컬럼에 규칙이 다루지 않는 값이나 빈 값이 있는지 보고 대상 밖 사례를 놓치지 않는다.
	 *
	 * 테이블 전체를 훑지 않는 것이 원칙입니다. 컬럼마다 아래 순서로 값 분포를 얻습니다.
	 *   1. DB가 이미 모아 둔 통계를 읽는다(PostgreSQL pg_stats, MySQL 히스토그램, Oracle 히스토그램). 테이블을 읽지 않으므로 크기와 상관없이 가볍다.
	 *      값 목록을 줄 수 없는 통계(히스토그램이 없는 컬럼 등)이거나 읽다가 실패하면 다음으로 간다.
	 *   2. 앞쪽 N건(설정 profile-sample-rows, 기본 1만)만 읽어 값별로 센다. MySQL/PostgreSQL은 LIMIT, Oracle은 ROWNUM을 안쪽 문장에 건다.
	 *      GROUP BY 바깥에 LIMIT을 걸면 DB가 다 읽은 뒤에 자르므로, 읽는 양은 반드시 안쪽에서 막는다.
	 * 지원하는 DB 종류(MySQL, PostgreSQL, Oracle, 시험용 H2, MariaDB)가 아니면 읽는 양을 막을 방법이 없으므로 값을 보지 않는다.
	 *
	 * 어느 방식으로 얻은 값인지 결과에 적습니다. 통계와 표본은 모두 일부만 본 것이라 드문 값이 빠질 수 있으니,
	 * 안 보인 값을 "없다"로 읽으면 안 됩니다. 있는지 꼭 알아야 하는 값은 dbValueExists로 하나씩 확인합니다.
	 *
	 * 통계 조회와 건수 조회는 읽기 전용 연결에서 Tool이 직접 만든 문장입니다(이름은 DB 메타데이터에 있는 것만 씁니다).
	 * 표본 조회는 dbQuery를 거치므로 조회 문장 확인, 테스트 DB 별칭이 같게 적용됩니다. 테스트 DB 별칭은 통계를 건너뛰고 표본만 봅니다.
	 * 비밀번호처럼 가리는 이름의 컬럼은 값을 보이지 않고 건수만 돌려줍니다.
	 * 큰 테이블에서도 읽는 양은 N건 이하이지만, DB가 느리면 쿼리 대기 시간(query-timeout-seconds)에 걸릴 수 있습니다.
	 * 그때는 실패 문구가 그 컬럼 자리에 들어갑니다.
	 * </pre>
	 */
	@ReplaySafe
	@Tool(description = "테이블의 컬럼마다 값 분포(값별 비율이나 건수 상위 몇 개, 빈 값)와 타입·NULL 허용·코멘트를 돌려준다. "
		+ "규칙이 걸리는 코드값·구분·상태 컬럼에 어떤 값이 있는지(대상 밖 값, 빈 값 포함) 볼 때 쓴다. "
		+ "대용량 테이블을 훑지 않도록 DB 통계나 앞쪽 일부 행(표본)만 보며, 결과에 어느 쪽인지 적힌다. 안 보인 값이 없다는 뜻은 아니다. 한 번에 컬럼 10개까지.")
	public String dbProfileColumns(@ToolParam(description = "DB 별칭(dbListConnections 결과)") String alias,
		@ToolParam(description = "테이블 이름(정확히). SCHEMA.TABLE로 써도 된다") String table,
		@ToolParam(description = "컬럼 이름들, 쉼표로 구분(최대 10개)") String columns,
		@ToolParam(description = "스키마(MySQL은 데이터베이스 이름). 생략하면 등록한 기본 스키마", required = false) String schema,
		@ToolParam(description = "컬럼마다 돌려받을 값 수. 생략하면 20, 최대 50", required = false) Integer topValues) {
		DbConnectionSetting setting = this.connections().get(nvl(alias).trim());
		if (setting == null) {
			return this.unknownAlias(alias);
		}
		if (StringUtil.isEmpty(table) || StringUtil.isEmpty(columns)) {
			return "실패: table과 columns를 적으세요.";
		}
		List<String> wanted = new ArrayList<String>();
		for (String one : columns.split(",")) {
			if (!one.isBlank() && !wanted.contains(one.trim())) {
				wanted.add(one.trim());
			}
		}
		if (wanted.size() > MAX_PROFILE_COLUMNS) {
			return "실패: 컬럼은 한 번에 " + MAX_PROFILE_COLUMNS + "개까지입니다. 나눠서 부르세요.";
		}
		int top = DEFAULT_PROFILE_VALUES;
		if (topValues != null && topValues.intValue() > 0) {
			top = Math.min(topValues.intValue(), MAX_PROFILE_VALUES);
		}
		// 1. 메타데이터에서 테이블과 컬럼의 실제 이름을 찾는다
		ProfileTarget target;
		try {
			target = this.findTarget(alias, setting, table, schema);
		} catch (Exception e) {
			this.audit(alias, "profileColumns " + table.trim(), "실패 " + e.getMessage());
			return "실패: 테이블 구조를 읽지 못했습니다 - " + oneLine(e.getMessage());
		}
		if (target == null) {
			this.audit(alias, "profileColumns " + table.trim(), "없음");
			return "실패: 테이블이 없습니다: " + table.trim() + ". dbListTables로 이름을 확인하세요.";
		}
		// 2. 컬럼마다 값 분포를 얻는다. 통계가 먼저, 안 되면 앞쪽 N건 표본
		Pattern mask = this.maskPattern();
		boolean testAlias = alias.trim().startsWith(TestServerRegistry.ALIAS_PREFIX);
		boolean statsAllowed = !testAlias && target.dialect != null && target.dialect.hasStatistics();
		Double rowEstimate = statsAllowed ? this.estimateRows(alias, setting, target) : null;
		StringBuilder sb = new StringBuilder();
		sb.append("테이블: ").append(target.label).append('\n');
		for (int i = 0; i < wanted.size(); i++) {
			String column = target.columnOf(wanted.get(i));
			sb.append('\n');
			if (column == null) {
				sb.append("컬럼 ").append(wanted.get(i)).append(": 없음(dbDescribeTable로 이름을 확인하세요)\n");
				continue;
			}
			sb.append("컬럼 ").append(column).append(" (").append(target.info.get(column)).append(")\n");
			if (!target.commented.contains(column)) {
				sb.append(this.sameNameComments(alias, setting, target.owner, target.label, column));
			}
			boolean masked = mask.matcher(column).find();
			if (!masked && statsAllowed) {
				String fromStats = this.statsText(alias, setting, target, column, top, rowEstimate);
				if (fromStats != null) {
					sb.append(fromStats);
					continue;
				}
			}
			sb.append(this.sampleText(alias, target, column, top, masked, rowEstimate));
		}
		return sb.toString();
	}

	/**
	 * <pre>
	 * 값 몇 개가 테이블에 있는지 하나씩 확인합니다. dbProfileColumns로 본 분포에 안 나온 값이 정말 없는지, 빈 값(NULL)이 있는지 볼 때 씁니다.
	 *
	 * 값마다 "있는지"만 알면 되므로 한 건만 찾고 멈춥니다. MySQL/PostgreSQL은 LIMIT 1, Oracle은 ROWNUM &lt;= 1입니다.
	 *   컬럼에 색인이 있다(색인의 첫 컬럼) -> 테이블 전체에서 찾는다. 색인으로 바로 찾으므로 없어도 가볍다.
	 *   색인이 없다 -> 앞쪽 N건 안에서만 찾는다. 없는 값을 찾느라 테이블 전체를 읽지 않게 하려는 것이다.
	 *                  그때 "없음"은 앞쪽 N건에 없다는 뜻이고, 그 밖은 모른다고 결과에 적는다.
	 * 지원하는 DB 종류가 아니면 읽는 양을 막을 방법이 없으므로 확인하지 않습니다.
	 * 값은 코드값처럼 짧은 글자만 받습니다(따옴표, 역슬래시, 제어문자가 든 값은 받지 않습니다).
	 * </pre>
	 */
	@ReplaySafe
	@Tool(description = "컬럼에 어떤 값이 있는지 하나씩 확인한다. 값마다 '있음'과 '없음'만 알려 주며, 건수는 세지 않는다. 빈 값(NULL)이 있는지는 값에 NULL이라고 적는다. "
		+ "dbProfileColumns로 본 분포에 안 나온 코드값이나 빈 값이 정말 없는지 볼 때 쓴다. 색인이 없는 컬럼은 앞쪽 일부 행 안에서만 찾고, 결과에 그렇게 적힌다.")
	public String dbValueExists(@ToolParam(description = "DB 별칭(dbListConnections 결과)") String alias,
		@ToolParam(description = "테이블 이름(정확히). SCHEMA.TABLE로 써도 된다") String table,
		@ToolParam(description = "컬럼 이름 하나") String column,
		@ToolParam(description = "확인할 값들, 쉼표로 구분(최대 10개). 빈 값(NULL)은 NULL이라고 적는다") String values,
		@ToolParam(description = "스키마(MySQL은 데이터베이스 이름). 생략하면 등록한 기본 스키마", required = false) String schema) {
		DbConnectionSetting setting = this.connections().get(nvl(alias).trim());
		if (setting == null) {
			return this.unknownAlias(alias);
		}
		if (StringUtil.isEmpty(table) || StringUtil.isEmpty(column) || StringUtil.isEmpty(values)) {
			return "실패: table, column, values를 적으세요.";
		}
		List<String> wanted = new ArrayList<String>();
		for (String one : values.split(",")) {
			String value = one.trim();
			if (value.length() > 0 && !wanted.contains(value)) {
				wanted.add(value);
			}
		}
		if (wanted.isEmpty()) {
			return "실패: 확인할 값을 적으세요.";
		}
		if (wanted.size() > MAX_VALUE_CHECKS) {
			return "실패: 값은 한 번에 " + MAX_VALUE_CHECKS + "개까지입니다. 나눠서 부르세요.";
		}
		ProfileTarget target;
		try {
			target = this.findTarget(alias, setting, table, schema);
		} catch (Exception e) {
			this.audit(alias, "valueExists " + table.trim(), "실패 " + e.getMessage());
			return "실패: 테이블 구조를 읽지 못했습니다 - " + oneLine(e.getMessage());
		}
		if (target == null) {
			return "실패: 테이블이 없습니다: " + table.trim() + ". dbListTables로 이름을 확인하세요.";
		}
		String real = target.columnOf(column.trim());
		if (real == null) {
			return "실패: 컬럼이 없습니다: " + column.trim() + "(dbDescribeTable로 이름을 확인하세요)";
		}
		if (this.maskPattern().matcher(real).find()) {
			return "실패: 가리는 컬럼이라 값을 확인하지 않습니다: " + real;
		}
		if (target.dialect == null) {
			return "실패: 이 DB 종류(" + target.productName + ")는 읽는 양을 막는 방법을 몰라 확인하지 않습니다(MySQL, PostgreSQL, Oracle만 지원합니다).";
		}
		int sampleRows = this.profileSampleRows();
		boolean indexed = target.indexed.contains(real);
		String quoted = target.quote(real);
		StringBuilder sb = new StringBuilder();
		sb.append("테이블: ").append(target.label).append(", 컬럼: ").append(real).append('\n');
		sb.append(indexed ? "색인이 있어 테이블 전체에서 찾았습니다.\n" : "색인이 없어 앞쪽 " + sampleRows + "건 안에서만 찾았습니다(그 밖의 행은 모릅니다).\n");
		for (String value : wanted) {
			String wantedValue = "NULL".equalsIgnoreCase(value) ? null : value;
			String sql;
			try {
				sql = indexed ? target.dialect.probeAll(target.qualified, quoted, wantedValue) : target.dialect.probeSample(target.qualified, quoted, wantedValue, sampleRows);
			} catch (IllegalArgumentException e) {
				sb.append("값 ").append(value).append(": 확인 못 함(").append(e.getMessage()).append(")\n");
				continue;
			}
			String result = this.dbQuery(alias, sql, Integer.valueOf(1));
			sb.append("값 ").append(wantedValue == null ? "NULL(빈 값)" : value).append(": ");
			if (result.startsWith("실패")) {
				sb.append("확인 못 함 - ").append(oneLine(result)).append('\n');
			} else if (result.contains("(결과 없음)")) {
				sb.append(indexed ? "없음\n" : "앞쪽 " + sampleRows + "건에는 없음(그 밖은 모름)\n");
			} else {
				sb.append("있음\n");
			}
		}
		return sb.toString();
	}

	/**
	 * <pre>
	 * 테이블과 컬럼의 실제 이름, 색인, DB 종류를 메타데이터에서 찾습니다. 이름은 이렇게 찾은 것만 SQL에 쓰므로 LLM이 준 글자가 그대로 들어가지 않습니다.
	 * 그 이름의 테이블이 없으면 null입니다.
	 * </pre>
	 */
	private ProfileTarget findTarget(String alias, DbConnectionSetting setting, String tableArg, String schema) throws Exception {
		String tableName = tableArg.trim();
		String schemaName = StringUtil.isEmpty(schema) ? setting.getSchema() : schema;
		int dot = tableName.lastIndexOf('.');
		if (dot > 0) {
			schemaName = tableName.substring(0, dot);
			tableName = tableName.substring(dot + 1);
		}
		Connection connection = null;
		try {
			connection = this.open(alias.trim(), setting);
			DatabaseMetaData meta = connection.getMetaData();
			Scope scope = this.scope(connection, meta, schemaName);
			ProfileTarget target = null;
			List<String> names = casesOf(tableName);
			for (int n = 0; n < names.size() && target == null; n++) {
				target = this.profileTarget(meta, scope, names.get(n));
			}
			return target;
		} finally {
			this.close(connection);
		}
	}

	/** 표본 조회에서 앞에서부터 읽는 행 수 */
	private int profileSampleRows() {
		return this.intProperty("profile-sample-rows", DEFAULT_PROFILE_SAMPLE_ROWS);
	}

	/** 그 테이블 전체 행 수의 추정치. 통계가 없거나 읽지 못하면 null */
	private Double estimateRows(String alias, DbConnectionSetting setting, ProfileTarget target) {
		try {
			List<String[]> rows = this.catalogRows(alias, setting, target.dialect.rowEstimateSql(target.owner, target.table), 1);
			if (rows == null || rows.isEmpty() || rows.get(0)[0] == null) {
				return null;
			}
			double estimate = Double.parseDouble(rows.get(0)[0]);
			return estimate > 0 ? Double.valueOf(estimate) : null;
		} catch (Exception e) {
			return null;
		}
	}

	/**
	 * <pre>
	 * DB 통계로 만든 값 분포 글입니다. 쓸 수 없으면 null이고, 부른 쪽이 표본으로 넘어갑니다.
	 * 값 목록을 못 읽는 통계, 통계 조회 실패, 이 DB 종류에 맞지 않는 SQL 오류가 모두 여기에 듭니다.
	 * </pre>
	 */
	private String statsText(String alias, DbConnectionSetting setting, ProfileTarget target, String column, int top, Double rowEstimate) {
		try {
			List<String[]> head = this.catalogRows(alias, setting, target.dialect.statsHeadSql(target.owner, target.table, column), 1);
			if (head == null || head.isEmpty() || !target.dialect.usableStat(head.get(0)[0])) {
				return null;
			}
			double nullRatio = head.get(0)[1] == null ? 0 : Double.parseDouble(head.get(0)[1]);
			List<String[]> valueRows = this.catalogRows(alias, setting, target.dialect.statsValuesSql(target.owner, target.table, column), 1000);
			List<DbDialect.StatValue> values = target.dialect.statValues(valueRows, nullRatio, target.numeric.contains(column));
			if (values == null || values.isEmpty()) {
				return null;
			}
			int maxCell = this.maxCellChars();
			StringBuilder sb = new StringBuilder();
			sb.append("값 분포는 DB 통계를 읽었습니다(테이블을 읽지 않음). 수집 시각 ").append(nvl(head.get(0)[3]).length() > 0 ? head.get(0)[3] : "모름")
				.append(". 지금과 다를 수 있고, 드문 값은 통계에 없을 수 있습니다.\n");
			if (rowEstimate != null) {
				sb.append("전체 행 수(추정): 약 ").append(String.format(Locale.US, "%,d", Long.valueOf(Math.round(rowEstimate.doubleValue())))).append("건\n");
			}
			sb.append("빈 값(NULL) 비율: ").append(percent(nullRatio)).append('\n');
			sb.append("값별 비율(많은 것부터):\n");
			double covered = 0;
			int shown = 0;
			for (DbDialect.StatValue value : values) {
				covered += value.ratio;
				if (shown >= top) {
					continue;
				}
				shown++;
				String label = RepeatedText.shorten(oneLine(value.label));
				if (label.length() > maxCell) {
					label = label.substring(0, maxCell) + "...";
				}
				sb.append(shown).append(") ").append(label).append(" | ").append(percent(value.ratio));
				if (rowEstimate != null) {
					sb.append(" | 약 ").append(String.format(Locale.US, "%,d", Long.valueOf(Math.round(value.ratio * rowEstimate.doubleValue())))).append("건");
				}
				sb.append('\n');
			}
			if (values.size() > shown) {
				sb.append("... 외 ").append(values.size() - shown).append("개 값\n");
			}
			double rest = 1 - nullRatio - covered;
			if (rest > 0.005) {
				sb.append("통계에 값이 나온 비율의 합 ").append(percent(covered)).append(" -> 나머지 약 ").append(percent(rest)).append("는 통계에 값이 없는 드문 값입니다.\n");
			}
			return sb.toString();
		} catch (Exception e) {
			this.audit(alias, "profileColumns 통계 " + column, "건너뜀 " + e.getMessage());
			return null;
		}
	}

	/**
	 * <pre>
	 * 앞쪽 N건 표본으로 만든 값 분포 글입니다. 표본의 행 수와 값이 있는 행 수, 값별 건수를 보입니다.
	 * 둘 다 dbQuery를 거칩니다. 이 DB 종류에 맞는 표본 문장을 모르면 값을 보지 않고 이유를 적습니다.
	 * </pre>
	 */
	private String sampleText(String alias, ProfileTarget target, String column, int top, boolean masked, Double rowEstimate) {
		if (target.dialect == null) {
			return "값: 이 DB 종류(" + target.productName + ")는 읽는 양을 막는 방법을 몰라 값을 보지 않습니다(MySQL, PostgreSQL, Oracle만 지원합니다).\n";
		}
		int sampleRows = this.profileSampleRows();
		String quoted = target.quote(column);
		StringBuilder sb = new StringBuilder();
		sb.append("값 분포는 앞쪽 최대 ").append(sampleRows).append("건만 읽은 표본입니다");
		if (rowEstimate != null) {
			sb.append("(전체 약 ").append(String.format(Locale.US, "%,d", Long.valueOf(Math.round(rowEstimate.doubleValue())))).append("건 추정)");
		}
		sb.append(". 앞쪽 행에 치우칠 수 있고 드문 값은 빠질 수 있습니다. SAMPLE_ROWS가 ").append(sampleRows).append("보다 작으면 테이블 전체입니다.\n");
		sb.append("표본 행 수(SAMPLE_ROWS)와 값이 있는 행 수(NON_NULL_ROWS):\n");
		sb.append(this.dbQuery(alias, target.dialect.sampleCounts(target.qualified, quoted, sampleRows), Integer.valueOf(1)));
		if (masked) {
			sb.append("값: 가리는 컬럼이라 보이지 않습니다\n");
			return sb.toString();
		}
		sb.append("값별 건수(표본 안, 많은 것부터, NULL은 빈 값):\n");
		sb.append(this.dbQuery(alias, target.dialect.sampleDistribution(target.qualified, quoted, sampleRows), Integer.valueOf(top)));
		return sb.toString();
	}

	/**
	 * <pre>
	 * Tool이 직접 만든 통계·메타 조회 문장을 실행해 행을 글자 배열로 돌려줍니다. 실패하면 null입니다.
	 * 이름은 DB 메타데이터에서 찾은 것과 DbDialect.literal()을 거친 값만 들어 있으므로 DbSqlGuard 검사는 하지 않지만,
	 * 읽기 전용 연결과 쿼리 대기 시간, 항상 롤백은 dbQuery와 같습니다.
	 * </pre>
	 */
	private List<String[]> catalogRows(String alias, DbConnectionSetting setting, String sql, int max) {
		Connection connection = null;
		Statement statement = null;
		try {
			connection = this.open(alias.trim(), setting);
			statement = connection.createStatement();
			statement.setMaxRows(max);
			statement.setQueryTimeout(this.queryTimeoutSeconds());
			ResultSet rs = statement.executeQuery(sql);
			try {
				int count = rs.getMetaData().getColumnCount();
				List<String[]> rows = new ArrayList<String[]>();
				while (rs.next()) {
					String[] row = new String[count];
					for (int c = 0; c < count; c++) {
						row[c] = rs.getString(c + 1);
					}
					rows.add(row);
				}
				this.audit(alias, sql, rows.size() + "행(통계)");
				return rows;
			} finally {
				rs.close();
			}
		} catch (Exception e) {
			this.audit(alias, sql, "실패 " + e.getMessage());
			return null;
		} finally {
			if (statement != null) {
				try {
					statement.close();
				} catch (Exception ignore) {
					// 닫다가 난 오류는 결과와 상관없다
				}
			}
			this.close(connection);
		}
	}

	/** 0~1 비율을 "12.34%"로 */
	private static String percent(double ratio) {
		return String.format(Locale.US, "%.2f%%", Double.valueOf(ratio * 100));
	}

	/** dbProfileColumns, dbValueExists가 조회할 테이블: 따옴표로 감싼 전체 이름과, 실제 컬럼 이름 → 설명 */
	private static class ProfileTarget {
		String label;
		String qualified;
		String quoteMark;
		/** 메타데이터에 있는 실제 스키마(MySQL은 데이터베이스) 이름과 테이블 이름. 통계 조회의 조건에 쓴다 */
		String owner;
		String table;
		/** DB 제품 이름과, 그 종류에 맞는 문장 만들기. 지원하지 않는 DB면 dialect가 null */
		String productName;
		DbDialect dialect;
		final Map<String, String> info = new LinkedHashMap<String, String>();
		/** 코멘트가 있는 컬럼 */
		final Set<String> commented = new LinkedHashSet<String>();
		/** 색인의 첫 컬럼인 컬럼. 이 컬럼은 값을 바로 찾을 수 있다 */
		final Set<String> indexed = new LinkedHashSet<String>();
		/** 숫자 타입인 컬럼 */
		final Set<String> numeric = new LinkedHashSet<String>();

		/** 적은 이름과 대소문자만 다른 실제 컬럼 이름. 없으면 null */
		String columnOf(String name) {
			for (String real : this.info.keySet()) {
				if (real.equalsIgnoreCase(name)) {
					return real;
				}
			}
			return null;
		}

		String quote(String name) {
			return this.quoteMark + name.replace(this.quoteMark, "") + this.quoteMark;
		}
	}

	/**
	 * <pre>
	 * 코멘트가 없는 컬럼이면, 같은 이름의 컬럼이 있는 다른 테이블의 코멘트를 세 개까지 한 줄로 돌려줍니다.
	 * 코드값의 뜻이 거래 테이블에는 없고 마스터·코드 테이블의 같은 이름 컬럼에만 적혀 있는 일이 흔해서입니다.
	 * 찾지 못하면 빈 글자입니다.
	 * </pre>
	 */
	private String sameNameComments(String alias, DbConnectionSetting setting, String schemaName, String self, String column) {
		Connection connection = null;
		try {
			connection = this.open(alias.trim(), setting);
			DatabaseMetaData meta = connection.getMetaData();
			Scope scope = this.scope(connection, meta, schemaName);
			List<String> found = new ArrayList<String>();
			ResultSet columns = meta.getColumns(scope.catalog, scope.schema, "%", column);
			try {
				while (columns.next() && found.size() < 3) {
					String remarks = oneLine(columns.getString("REMARKS"));
					String table = columns.getString("TABLE_NAME");
					if (remarks.length() > 0 && !self.substring(self.lastIndexOf('.') + 1).equals(table)) {
						found.add(table + " \"" + remarks + "\"");
					}
				}
			} finally {
				columns.close();
			}
			return found.isEmpty() ? "" : "코멘트 없음. 같은 이름 컬럼의 코멘트: " + String.join(", ", found) + "\n";
		} catch (Exception e) {
			return "";
		} finally {
			this.close(connection);
		}
	}

	/** 그 이름의 테이블이 있으면 ProfileTarget을, 없으면 null을 돌려준다 */
	private ProfileTarget profileTarget(DatabaseMetaData meta, Scope scope, String table) throws Exception {
		ProfileTarget target = null;
		ResultSet tables = meta.getTables(scope.catalog, scope.schema, table, null);
		try {
			if (tables.next()) {
				target = new ProfileTarget();
				String mark = nvl(meta.getIdentifierQuoteString()).trim();
				target.quoteMark = mark;
				String owner = nvl(tables.getString("TABLE_SCHEM")).length() > 0 ? tables.getString("TABLE_SCHEM") : nvl(tables.getString("TABLE_CAT"));
				String realTable = tables.getString("TABLE_NAME");
				target.label = (owner.length() > 0 ? owner + "." : "") + realTable;
				target.qualified = (owner.length() > 0 ? target.quote(owner) + "." : "") + target.quote(realTable);
				target.owner = owner;
				target.table = realTable;
				target.productName = meta.getDatabaseProductName();
				target.dialect = DbDialect.of(target.productName);
			}
		} finally {
			tables.close();
		}
		if (target == null) {
			return null;
		}
		ResultSet columns = meta.getColumns(scope.catalog, scope.schema, table, "%");
		try {
			while (columns.next()) {
				String remarks = oneLine(columns.getString("REMARKS"));
				String info = columns.getString("TYPE_NAME") + typeSize(columns.getInt("DATA_TYPE"), columns.getInt("COLUMN_SIZE"), 0)
					+ ", " + ("NO".equals(columns.getString("IS_NULLABLE")) ? "NOT NULL" : "NULL 허용") + (remarks.length() > 0 ? ", " + remarks : "");
				target.info.put(columns.getString("COLUMN_NAME"), info);
				if (remarks.length() > 0) {
					target.commented.add(columns.getString("COLUMN_NAME"));
				}
				if (isNumeric(columns.getInt("DATA_TYPE"))) {
					target.numeric.add(columns.getString("COLUMN_NAME"));
				}
			}
		} finally {
			columns.close();
		}
		this.readIndexedColumns(meta, scope, target);
		return target;
	}

	/**
	 * <pre>
	 * 색인의 첫 컬럼을 target.indexed에 담습니다. 첫 컬럼이어야 그 컬럼 하나로 색인을 탈 수 있습니다.
	 * getIndexInfo의 approximate를 true로 줍니다. false로 주면 Oracle 드라이버가 통계를 새로 모으려고 해서 느리고 쓰기가 필요합니다.
	 * 읽지 못하면 색인이 없는 것으로 봅니다(그러면 앞쪽 N건 안에서만 찾으니 안전한 쪽입니다).
	 * </pre>
	 */
	private void readIndexedColumns(DatabaseMetaData meta, Scope scope, ProfileTarget target) {
		ResultSet indexes = null;
		try {
			indexes = meta.getIndexInfo(scope.catalog, scope.schema, target.table, false, true);
			while (indexes.next()) {
				if (indexes.getShort("TYPE") == DatabaseMetaData.tableIndexStatistic) {
					continue;
				}
				String column = indexes.getString("COLUMN_NAME");
				if (indexes.getInt("ORDINAL_POSITION") == 1 && column != null) {
					target.indexed.add(column);
				}
			}
		} catch (Exception e) {
			target.indexed.clear();
		} finally {
			if (indexes != null) {
				try {
					indexes.close();
				} catch (Exception ignore) {
					// 닫다가 난 오류는 결과와 상관없다
				}
			}
		}
	}

	/** 숫자 타입인가(JDBC 타입 번호) */
	private static boolean isNumeric(int dataType) {
		switch (dataType) {
			case Types.TINYINT:
			case Types.SMALLINT:
			case Types.INTEGER:
			case Types.BIGINT:
			case Types.NUMERIC:
			case Types.DECIMAL:
			case Types.FLOAT:
			case Types.REAL:
			case Types.DOUBLE:
				return true;
			default:
				return false;
		}
	}

	/* ============================== 결과 만들기 ============================== */

	/** 테이블 하나의 설명. 그 이름의 테이블이 없으면 null */
	private String describe(DatabaseMetaData meta, Scope scope, String table) throws Exception {
		String tableRemarks = null;
		String owner = null;
		boolean found = false;
		ResultSet tables = meta.getTables(scope.catalog, scope.schema, table, null);
		try {
			if (tables.next()) {
				found = true;
				tableRemarks = oneLine(tables.getString("REMARKS"));
				owner = nvl(tables.getString("TABLE_SCHEM")).length() > 0 ? tables.getString("TABLE_SCHEM") : tables.getString("TABLE_CAT");
			}
		} finally {
			tables.close();
		}
		if (!found) {
			return null;
		}
		Set<String> primaryKeys = new LinkedHashSet<String>();
		ResultSet pk = meta.getPrimaryKeys(scope.catalog, scope.schema, table);
		try {
			Map<Integer, String> ordered = new TreeMap<Integer, String>();
			while (pk.next()) {
				ordered.put(Integer.valueOf(pk.getInt("KEY_SEQ")), pk.getString("COLUMN_NAME"));
			}
			primaryKeys.addAll(ordered.values());
		} finally {
			pk.close();
		}
		StringBuilder sb = new StringBuilder();
		sb.append("테이블: ").append(nvl(owner).length() > 0 ? owner + "." : "").append(table);
		if (!StringUtil.isEmpty(tableRemarks)) {
			sb.append(" (").append(tableRemarks).append(')');
		}
		sb.append('\n');
		if (!primaryKeys.isEmpty()) {
			sb.append("PK: ").append(String.join(", ", primaryKeys)).append('\n');
		}
		sb.append("(순서, 컬럼, 타입, NULL, 코멘트)\n");
		ResultSet columns = meta.getColumns(scope.catalog, scope.schema, table, "%");
		int total = 0;
		int shown = 0;
		try {
			while (columns.next()) {
				total++;
				if (shown >= MAX_LINES) {
					continue;
				}
				shown++;
				String name = columns.getString("COLUMN_NAME");
				String type = columns.getString("TYPE_NAME");
				int size = columns.getInt("COLUMN_SIZE");
				int scale = columns.getInt("DECIMAL_DIGITS");
				boolean scaleNull = columns.wasNull();
				String remarks = oneLine(columns.getString("REMARKS"));
				sb.append(columns.getInt("ORDINAL_POSITION")).append("  ").append(name).append(primaryKeys.contains(name) ? "(PK)" : "").append("  ").append(type);
				sb.append(typeSize(columns.getInt("DATA_TYPE"), size, scaleNull ? 0 : scale));
				sb.append("  ").append("NO".equals(columns.getString("IS_NULLABLE")) ? "NOT NULL" : "NULL");
				if (remarks.length() > 0) {
					sb.append("  ").append(remarks);
				}
				sb.append('\n');
			}
		} finally {
			columns.close();
		}
		appendMore(sb, total, shown);
		return sb.toString();
	}

	/**
	 * <pre>
	 * 컬럼 타입 뒤에 붙일 크기입니다. DDL에 그대로 옮겨 적을 수 있는 것만 붙입니다.
	 * 날짜·시각의 COLUMN_SIZE는 글자로 보일 때의 길이(DATETIME이면 19)라서 붙이면 'DATETIME(19)' 같은 잘못된 DDL이 됩니다.
	 * </pre>
	 */
	static String typeSize(int dataType, int size, int scale) {
		switch (dataType) {
			case Types.CHAR:
			case Types.VARCHAR:
			case Types.NCHAR:
			case Types.NVARCHAR:
			case Types.BINARY:
			case Types.VARBINARY:
				return size > 0 ? "(" + size + ")" : "";
			case Types.DECIMAL:
			case Types.NUMERIC:
				return size > 0 ? "(" + size + (scale > 0 ? "," + scale : "") + ")" : "";
			default:
				return "";
		}
	}

	/** 결과 행을 "열1 | 열2" 모양으로 쓴다. 쓴 행 수를 돌려준다 */
	private int writeRows(ResultSet rs, int limit, StringBuilder sb) throws Exception {
		ResultSetMetaData meta = rs.getMetaData();
		int count = meta.getColumnCount();
		Pattern mask = this.maskPattern();
		boolean[] masked = new boolean[count + 1];
		sb.append("열: ");
		for (int c = 1; c <= count; c++) {
			String label = meta.getColumnLabel(c);
			masked[c] = mask.matcher(nvl(label)).find();
			sb.append(c > 1 ? " | " : "").append(label);
		}
		sb.append('\n');
		int maxCell = this.maxCellChars();
		int rows = 0;
		boolean more = false;
		while (rs.next()) {
			if (rows >= limit) {
				more = true;
				break;
			}
			rows++;
			sb.append(rows).append(") ");
			for (int c = 1; c <= count; c++) {
				sb.append(c > 1 ? " | " : "").append(masked[c] ? "****" : cell(rs, c, maxCell));
			}
			sb.append('\n');
		}
		if (rows == 0) {
			sb.append("(결과 없음)\n");
		} else if (more) {
			sb.append(rows).append("행까지만 보였습니다. 더 있습니다(조건을 좁히거나 집계 쿼리로 다시 조회하세요).\n");
		} else {
			sb.append(rows).append("행\n");
		}
		return rows;
	}

	/** 칸 하나의 값을 짧은 한 줄 글로 바꾼다 */
	private static String cell(ResultSet rs, int column, int maxChars) throws Exception {
		Object value = rs.getObject(column);
		if (value == null) {
			return "NULL";
		}
		String text;
		if (value instanceof byte[]) {
			return "(이진값 " + ((byte[]) value).length + "바이트)";
		} else if (value instanceof Clob) {
			// 뒤는 읽지 않으므로 전체 길이를 모릅니다
			text = oneLine(readClob((Clob) value, maxChars + 1));
			return text.length() > maxChars ? RepeatedText.shorten(text.substring(0, maxChars)) + "...(" + maxChars + "자 넘음)" : RepeatedText.shorten(text);
		} else if (value instanceof java.sql.Blob) {
			return "(이진값 " + ((java.sql.Blob) value).length() + "바이트)";
		} else {
			text = String.valueOf(value);
		}
		text = oneLine(text);
		// 같은 글자가 길게 이어진 값을 그대로 보여 주면 모델이 따라 쓰다가 멈추지 못하는 일이 있어 줄입니다(2026-12-29)
		String shown = RepeatedText.shorten(text);
		return shown.length() > maxChars ? shown.substring(0, maxChars) + "...(" + text.length() + "자)" : shown;
	}

	private static String readClob(Clob clob, int maxChars) throws Exception {
		Reader reader = clob.getCharacterStream();
		try {
			char[] buffer = new char[maxChars];
			int read = 0;
			while (read < maxChars) {
				int n = reader.read(buffer, read, maxChars - read);
				if (n < 0) {
					break;
				}
				read += n;
			}
			return new String(buffer, 0, read);
		} finally {
			reader.close();
		}
	}

	/* ============================== 접속 ============================== */

	/** 어느 카탈로그 / 스키마에서 찾을지. MySQL은 데이터베이스가 카탈로그다 */
	private static class Scope {
		String catalog;
		String schema;

		String label() {
			return schema != null ? schema : catalog != null ? catalog : "(기본)";
		}
	}

	private Scope scope(Connection connection, DatabaseMetaData meta, String schema) throws Exception {
		Scope scope = new Scope();
		// MySQL처럼 스키마 대신 카탈로그(데이터베이스)로 나누는 DB가 있다
		boolean useCatalog = !meta.supportsSchemasInTableDefinitions() && meta.supportsCatalogsInTableDefinitions();
		String name = StringUtil.isEmpty(schema) ? null : schema.trim();
		if (useCatalog) {
			scope.catalog = name != null ? name : connection.getCatalog();
		} else {
			scope.schema = name != null ? name : connection.getSchema();
			// 스키마 이름도 DB마다 대소문자가 다르다(Oracle은 대문자, PostgreSQL은 소문자)
			if (scope.schema != null && name != null) {
				if (meta.storesUpperCaseIdentifiers()) {
					scope.schema = scope.schema.toUpperCase(Locale.ROOT);
				} else if (meta.storesLowerCaseIdentifiers()) {
					scope.schema = scope.schema.toLowerCase(Locale.ROOT);
				}
			}
		}
		return scope;
	}

	/** 별칭의 커넥션 풀에서 연결 하나를 빌린다. 읽기 전용, 자동 커밋 꺼짐 */
	private Connection open(String alias, DbConnectionSetting setting) throws Exception {
		if (StringUtil.isEmpty(setting.getUrl())) {
			throw new IllegalStateException("별칭 [" + alias + "]의 url이 비어 있습니다.");
		}
		Pool pool = this.pools.get(alias);
		if (pool == null || !pool.signature.equals(setting.signature())) {
			synchronized (this.pools) {
				pool = this.pools.get(alias);
				if (pool == null || !pool.signature.equals(setting.signature())) {
					if (pool != null) {
						pool.dataSource.close();
					}
					pool = new Pool(setting.signature(), createDataSource(alias, setting));
					this.pools.put(alias, pool);
				}
			}
		}
		Connection connection = pool.dataSource.getConnection();
		connection.setReadOnly(true);
		connection.setAutoCommit(false);
		return connection;
	}

	/** 조회용 작은 풀. 쓰지 않으면 연결을 모두 놓는다 */
	static HikariDataSource createDataSource(String alias, DbConnectionSetting setting) {
		HikariConfig config = new HikariConfig();
		config.setPoolName("dstone-ai-db-" + alias);
		config.setJdbcUrl(setting.getUrl());
		config.setUsername(setting.getUsername());
		config.setPassword(setting.getPassword());
		config.setReadOnly(true);
		config.setAutoCommit(false);
		config.setMaximumPoolSize(2);
		config.setMinimumIdle(0);
		config.setIdleTimeout(60000L);
		config.setConnectionTimeout(10000L);
		// 기동할 때 DB가 죽어 있어도 풀은 만들고, 부를 때 실패하게 한다
		config.setInitializationFailTimeout(-1L);
		return new HikariDataSource(config);
	}

	/** 쓰기가 섞였어도 남지 않게 항상 롤백하고 돌려준다 */
	private void close(Connection connection) {
		if (connection == null) {
			return;
		}
		try {
			connection.rollback();
		} catch (Exception ignore) {
			// 롤백할 것이 없거나 연결이 끊긴 경우
		}
		try {
			connection.close();
		} catch (Exception ignore) {
			// 이미 닫힌 경우
		}
	}

	@Override
	public void destroy() {
		Iterator<Pool> it = this.pools.values().iterator();
		while (it.hasNext()) {
			it.next().dataSource.close();
		}
		this.pools.clear();
	}

	/* ============================== 설정 ============================== */

	/**
	 * <pre>
	 * 등록된 DB들입니다. 두 곳에서 모읍니다.
	 *   1. 프로젝트 관리의 DB(관리자 > 프로젝트관리, ai_management_project_db). 별칭은 "프로젝트ID.DB이름"
	 *   2. 설정 dstone.ai.tool.db.connections.{별칭}(선택. 프로젝트에 묶이지 않는 DB를 따로 둘 때)
	 * 프로젝트 DB를 읽지 못하면(DB 연결 오류 등) 로그만 남기고 설정의 DB만 씁니다.
	 * </pre>
	 */
	Map<String, DbConnectionSetting> connections() {
		Map<String, DbConnectionSetting> result = new LinkedHashMap<String, DbConnectionSetting>();
		if (this.projectStore != null) {
			try {
				for (Map.Entry<String, Map<String, String>> entry : this.projectStore.connections().entrySet()) {
					Map<String, String> value = entry.getValue();
					DbConnectionSetting setting = new DbConnectionSetting();
					setting.setUrl(value.get("url"));
					setting.setUsername(value.get("username"));
					setting.setPassword(value.get("password"));
					setting.setSchema(value.get("schema"));
					setting.setDescription(value.get("description"));
					result.put(entry.getKey(), setting);
				}
			} catch (RuntimeException e) {
				LogUtil.sysout("dstone-ai-engine tool: 프로젝트 DB 목록을 읽지 못했습니다(설정의 DB만 씁니다): " + e.getMessage());
			}
		}
		Map<String, DbConnectionSetting> configured = Binder.get(this.environment)
			.bind(Constants.Tool.Db.PREFIX + ".connections", Bindable.mapOf(String.class, DbConnectionSetting.class)).orElse(new LinkedHashMap<String, DbConnectionSetting>());
		for (Map.Entry<String, DbConnectionSetting> entry : configured.entrySet()) {
			result.putIfAbsent(entry.getKey(), entry.getValue());
		}
		// 엔진 자신의 DB(실행 기록)는 프로젝트나 설정에 잘못 등록돼 있어도 열지 않는다
		String own = this.environment.getProperty("spring.datasource.url");
		Iterator<Map.Entry<String, DbConnectionSetting>> owned = result.entrySet().iterator();
		while (owned.hasNext()) {
			Map.Entry<String, DbConnectionSetting> entry = owned.next();
			if (JdbcUrls.sameDatabase(entry.getValue().getUrl(), own)) {
				LogUtil.sysout("dstone-ai-engine tool: DB 별칭 " + entry.getKey() + "은 엔진 자신의 DB라서 조회 목록에서 뺍니다.");
				owned.remove();
			}
		}
		if (this.sandboxRegistry != null) {
			Map<String, Map<String, String>> sandboxes = this.sandboxRegistry.connections();
			for (Map.Entry<String, Map<String, String>> entry : sandboxes.entrySet()) {
				DbConnectionSetting setting = new DbConnectionSetting();
				setting.setUrl(entry.getValue().get("url"));
				setting.setUsername(entry.getValue().get("username"));
				setting.setPassword(entry.getValue().get("password"));
				setting.setDescription(entry.getValue().get("description"));
				// MySQL은 DB가 카탈로그라 스키마로 쓰고, 다른 DB는 접속한 기본 스키마를 쓴다
				if (setting.getUrl().startsWith("jdbc:mysql:")) {
					setting.setSchema(entry.getValue().get("schema"));
				}
				result.put(entry.getKey(), setting);
			}
			// 내려간 시험 DB의 커넥션 풀은 닫는다
			for (Map.Entry<String, Pool> pool : this.pools.entrySet()) {
				if (pool.getKey().startsWith(TestServerRegistry.ALIAS_PREFIX) && !sandboxes.containsKey(pool.getKey()) && this.pools.remove(pool.getKey(), pool.getValue())) {
					pool.getValue().dataSource.close();
				}
			}
		}
		return result;
	}

	/**
	 * <pre>
	 * 테스트 DB 별칭이면 테스트 서버 안의 같은 연결에서 조회합니다(커밋하지 않은 테스트 데이터가 보임).
	 * 앱이 아직 그 DB에 연결하지 않았으면 null을 돌려 개발 DB로 바로 조회하게 합니다(그때는 바뀐 데이터가 없음).
	 * 테스트 DB 별칭이 아니면 null입니다.
	 * </pre>
	 */
	private String queryTestServer(String alias, String sql, int limit) {
		if (this.sandboxRegistry == null || !alias.startsWith(TestServerRegistry.ALIAS_PREFIX)) {
			return null;
		}
		Map<String, String> setting = this.sandboxRegistry.connections().get(alias);
		if (setting == null || setting.get("control") == null) {
			return null;
		}
		TestDriverClient.QueryResult result = new TestDriverClient(new java.io.File(setting.get("control"))).query(setting.get("url"), setting.get("username"), sql, limit);
		if ("NOCONN".equals(result.status)) {
			return null;
		}
		if (!"OK".equals(result.status)) {
			this.audit(alias, sql, "실패 " + result.message);
			return "실패: 테스트 서버에서 조회하지 못했습니다 - " + oneLine(result.message) + this.hint(alias, this.connections().get(alias), sql, result.message);
		}
		Pattern mask = this.maskPattern();
		int maxCell = this.maxCellChars();
		StringBuilder sb = new StringBuilder("열: ");
		boolean[] masked = new boolean[result.columns.size()];
		for (int c = 0; c < result.columns.size(); c++) {
			masked[c] = mask.matcher(nvl(result.columns.get(c))).find();
			sb.append(c > 0 ? " | " : "").append(result.columns.get(c));
		}
		sb.append('\n');
		int rows = 0;
		for (String[] row : result.rows) {
			rows++;
			sb.append(rows).append(") ");
			for (int c = 0; c < row.length; c++) {
				String value = row[c] == null ? "NULL" : RepeatedText.shorten(row[c].replace("\r", " ").replace("\n", " "));
				if (value.length() > maxCell) {
					value = value.substring(0, maxCell) + "…";
				}
				sb.append(c > 0 ? " | " : "").append(masked.length > c && masked[c] ? "****" : value);
			}
			sb.append('\n');
		}
		if (rows == 0) {
			sb.append("(결과 없음)\n");
		} else if (result.more) {
			sb.append(rows).append("행까지만 보였습니다. 더 있습니다(조건을 좁히거나 집계 쿼리로 다시 조회하세요).\n");
		} else {
			sb.append(rows).append("행\n");
		}
		this.audit(alias, sql, rows + "행(테스트 서버 연결)");
		return sb.toString();
	}

	/**
	 * <pre>
	 * 조회가 없는 테이블·열 때문에 실패했으면, 실패 글 뒤에 붙일 안내를 만듭니다. 그 밖의 실패거나 안내할 것이 없으면 빈 글자입니다.
	 * 없는 테이블: 이름이 비슷한 테이블 몇 개. 없는 열: 그 열이 붙은 테이블을 SQL에서 알 수 있을 때 그 테이블의 열 목록.
	 * 메타데이터만 읽습니다. 안내를 만들다 실패해도 원래 실패는 그대로 돌려줍니다.
	 * </pre>
	 */
	private String hint(String alias, DbConnectionSetting setting, String sql, String message) {
		if (setting == null) {
			return "";
		}
		Connection connection = null;
		try {
			connection = this.open(alias, setting);
			DatabaseMetaData meta = connection.getMetaData();
			DbDialect.Missing missing = DbDialect.of(meta.getDatabaseProductName()).missing(message);
			if (missing == null) {
				return "";
			}
			Map<String, String> from = DbSuggest.tablesOf(sql);
			return missing.table ? this.similarTables(meta, connection, setting, missing.name, from) : this.columnsFor(meta, connection, setting, missing.name, from);
		} catch (Exception e) {
			LogUtil.sysout("dstone-ai-engine tool: db 안내를 만들지 못했습니다 - " + oneLine(e.getMessage()));
			return "";
		} finally {
			this.close(connection);
		}
	}

	/** 없는 테이블과 이름이 비슷한 테이블을 "이름 - 설명"으로 적습니다. 오류에 이름이 없으면 FROM의 테이블 가운데 목록에 없는 것을 씁니다. */
	private String similarTables(DatabaseMetaData meta, Connection connection, DbConnectionSetting setting, String missingName, Map<String, String> from) throws Exception {
		Scope scope = this.scope(connection, meta, setting.getSchema());
		Map<String, String> remarks = new LinkedHashMap<String, String>();
		ResultSet rs = meta.getTables(scope.catalog, scope.schema, "%", new String[] { "TABLE", "VIEW" });
		try {
			while (rs.next()) {
				remarks.put(rs.getString("TABLE_NAME"), oneLine(rs.getString("REMARKS")));
			}
		} finally {
			rs.close();
		}
		Set<String> existing = new LinkedHashSet<String>();
		for (String name : remarks.keySet()) {
			existing.add(name.toLowerCase(Locale.ROOT));
		}
		List<String> wrong = new ArrayList<String>();
		if (missingName != null) {
			wrong.add(missingName);
		} else {
			wrong.addAll(from.values());
		}
		for (String name : wrong) {
			String simple = name.substring(name.lastIndexOf('.') + 1);
			if (existing.contains(simple.toLowerCase(Locale.ROOT))) {
				continue;
			}
			List<String> similar = DbSuggest.similar(simple, new ArrayList<String>(remarks.keySet()), this.intProperty("suggest.max-tables", DEFAULT_SUGGEST_TABLES));
			if (similar.isEmpty()) {
				return "";
			}
			StringBuilder sb = new StringBuilder("\n참고: 이름이 비슷한 테이블");
			for (String table : similar) {
				sb.append('\n').append(table).append(remarks.get(table).length() > 0 ? " - " + shortened(remarks.get(table)) : "");
			}
			return sb.toString();
		}
		return "";
	}

	/** 없는 열이 붙은 테이블을 알 수 있으면(별칭.열, 또는 FROM의 테이블 하나) 그 테이블의 열을 적습니다. */
	private String columnsFor(DatabaseMetaData meta, Connection connection, DbConnectionSetting setting, String column, Map<String, String> from) throws Exception {
		String table = null;
		int dot = column.lastIndexOf('.');
		if (dot > 0) {
			String qualifier = column.substring(0, dot);
			table = from.get(qualifier.substring(qualifier.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT));
		} else if (from.size() == 1) {
			table = from.values().iterator().next();
		}
		if (table == null) {
			return "";
		}
		int schemaDot = table.lastIndexOf('.');
		Scope scope = this.scope(connection, meta, schemaDot > 0 ? table.substring(0, schemaDot) : setting.getSchema());
		int max = this.intProperty("suggest.max-columns", DEFAULT_SUGGEST_COLUMNS);
		for (String name : casesOf(table.substring(schemaDot + 1))) {
			StringBuilder sb = new StringBuilder("\n참고: ").append(name).append("의 열");
			int total = 0;
			ResultSet rs = meta.getColumns(scope.catalog, scope.schema, name, "%");
			try {
				while (rs.next()) {
					total++;
					if (total <= max) {
						String remarks = oneLine(rs.getString("REMARKS"));
						sb.append('\n').append(rs.getString("COLUMN_NAME")).append(remarks.length() > 0 ? " - " + shortened(remarks) : "");
					}
				}
			} finally {
				rs.close();
			}
			if (total > 0) {
				if (total > max) {
					sb.append("\n(열 ").append(total).append("개 중 ").append(max).append("개)");
				}
				return sb.toString();
			}
		}
		return "";
	}

	/** 안내에 붙이는 설명은 앞부분만 씁니다. */
	private static String shortened(String text) {
		return text.length() > 80 ? text.substring(0, 80) + "…" : text;
	}

	private int maxRows() {
		return this.intProperty("max-rows", DEFAULT_MAX_ROWS);
	}

	private int maxCellChars() {
		return this.intProperty("max-cell-chars", DEFAULT_MAX_CELL_CHARS);
	}

	private int queryTimeoutSeconds() {
		return this.intProperty("query-timeout-seconds", DEFAULT_QUERY_TIMEOUT_SECONDS);
	}

	private Pattern maskPattern() {
		String value = this.environment.getProperty(Constants.Tool.Db.PREFIX + ".mask-columns");
		return Pattern.compile(StringUtil.isEmpty(value) ? DEFAULT_MASK_COLUMNS : value);
	}

	/** 설정이 없거나 1보다 작으면 기본값 */
	private int intProperty(String name, int defaultValue) {
		Integer value = this.environment.getProperty(Constants.Tool.Db.PREFIX + "." + name, Integer.class);
		return value == null || value.intValue() < 1 ? defaultValue : value.intValue();
	}

	/* ============================== 도구 ============================== */

	private String unknownAlias(String alias) {
		Map<String, DbConnectionSetting> connections = this.connections();
		if (connections.isEmpty()) {
			return "실패: 등록된 DB가 없습니다. 관리자가 프로젝트관리에서 프로젝트 DB를 등록해야 합니다.";
		}
		return "실패: 등록되지 않은 DB 별칭입니다: " + alias + ". 쓸 수 있는 별칭: " + String.join(", ", connections.keySet());
	}

	/** 누가 무엇을 조회했는지 남긴다 */
	private void audit(String alias, String what, String result) {
		LogUtil.sysout("dstone-ai-engine tool-audit: db alias=" + alias + " " + oneLine(what) + " -> " + oneLine(result));
	}

	/** 주어진 이름, 대문자, 소문자 순서로(같은 것은 한 번만). null이면 [null] */
	static List<String> casesOf(String name) {
		List<String> names = new ArrayList<String>();
		if (name == null) {
			names.add(null);
			return names;
		}
		Set<String> unique = new LinkedHashSet<String>();
		unique.add(name);
		unique.add(name.toUpperCase(Locale.ROOT));
		unique.add(name.toLowerCase(Locale.ROOT));
		names.addAll(unique);
		return names;
	}

	/** 끝의 세미콜론과 공백을 뗀다. LLM이 습관처럼 붙이는 경우가 많다 */
	static String trimSql(String sql) {
		if (sql == null) {
			return null;
		}
		String text = sql.trim();
		while (text.endsWith(";")) {
			text = text.substring(0, text.length() - 1).trim();
		}
		return text;
	}

	/** JDBC 주소에 password=... 가 들어 있으면 가린다 */
	static String maskUrl(String url) {
		if (url == null) {
			return "";
		}
		return url.replaceAll("(?i)(password|pwd)=([^&;]*)", "$1=****");
	}

	private static void appendMore(StringBuilder sb, int total, int shown) {
		if (total > shown) {
			sb.append("... 외 ").append(total - shown).append("건 (조건을 좁혀 다시 조회하세요)\n");
		}
	}

	private static String oneLine(String text) {
		return text == null ? "" : text.replace("\r", " ").replace("\n", " ").trim();
	}

	private static String nvl(String text) {
		return text == null ? "" : text;
	}

}
