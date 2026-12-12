package net.dstone.ai.improve.bench;

import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import net.dstone.ai.improve.bench.check.CheckError;
import net.dstone.ai.improve.bench.check.CheckSql;
import net.dstone.ai.tools.build.testserver.TestDriverClient;
import net.dstone.ai.tools.build.testserver.TestServerRegistry;

/**
 * <pre>
 * 확인 항목의 SQL을 평가 DB에 던지는 CheckSql입니다. 항목의 db는 "eval"(평가 DB) 하나만 씁니다.
 *
 * 테스트 서버가 떠 있고 앱이 그 DB에 연결해 있으면, 서버 안의 같은 연결로 읽습니다. 테스트 서버는 커밋하지 않고 쥐고 있어서
 * 서버 밖에서 읽으면 방금 등록한 데이터가 보이지 않기 때문입니다. 앱이 아직 연결하지 않았으면 평가 DB를 직접 읽습니다(바뀐 데이터가 없음).
 * 서버 안 연결은 값을 글자로 돌려주므로, 앞에 0이 없는 숫자 모양 글자는 숫자로 바꿔 줍니다(equals 1이 "1"과 맞게).
 * </pre>
 */
public class BenchCheckSql implements CheckSql {

	/** 평가가 읽을 수 있는 최대 행 수 */
	private static final int MAX_ROWS = 1000;

	private static final Pattern NUMBER = Pattern.compile("^-?(0|[1-9]\\d*)(\\.\\d+)?$");

	private final EvalDb evalDb;
	private final Map<String, Object> project;
	private final TestServerRegistry registry;
	private final List<String> aliases;

	/**
	 * @param evalDb   평가 DB
	 * @param project  AI_BENCH_PROJECT 한 행
	 * @param registry 테스트 서버 연결 정보(서버가 없으면 null)
	 * @param aliases  띄운 테스트 서버의 테스트 DB 별칭들(서버가 없으면 빈 목록)
	 */
	public BenchCheckSql(EvalDb evalDb, Map<String, Object> project, TestServerRegistry registry, List<String> aliases) {
		this.evalDb = evalDb;
		this.project = project;
		this.registry = registry;
		this.aliases = aliases == null ? new ArrayList<String>() : aliases;
	}

	@Override
	public List<List<Object>> query(String db, String sql) {
		if (!"eval".equals(db)) {
			throw new CheckError("SQL 확인의 db는 eval(평가 DB)만 쓸 수 있습니다: " + db);
		}
		List<List<Object>> viaServer = this.queryTestServer(sql);
		if (viaServer != null) {
			return viaServer;
		}
		try {
			return this.evalDb.query(this.project, sql, MAX_ROWS);
		} catch (IllegalStateException e) {
			throw new CheckError(e.getMessage());
		}
	}

	/** 테스트 서버 안의 같은 연결로 읽습니다. 쓸 수 없으면 null. */
	private List<List<Object>> queryTestServer(String sql) {
		if (this.registry == null) {
			return null;
		}
		String wanted = TestServerRegistry.ALIAS_PREFIX + this.project.get("evalDbName");
		for (String alias : this.aliases) {
			if (!alias.equals(wanted) && !alias.startsWith(wanted + "-")) {
				continue;
			}
			Map<String, String> setting = this.registry.connections().get(alias);
			if (setting == null || setting.get("control") == null) {
				return null;
			}
			TestDriverClient.QueryResult result = new TestDriverClient(new File(setting.get("control"))).query(setting.get("url"), setting.get("username"), sql, MAX_ROWS);
			if ("NOCONN".equals(result.status)) {
				return null;
			}
			if (!"OK".equals(result.status)) {
				throw new CheckError("테스트 서버에서 조회하지 못했습니다 - " + result.message);
			}
			List<List<Object>> rows = new ArrayList<List<Object>>();
			for (String[] row : result.rows) {
				List<Object> cells = new ArrayList<Object>();
				for (String cell : row) {
					cells.add(numeric(cell));
				}
				rows.add(cells);
			}
			return rows;
		}
		return null;
	}

	/** 앞에 0이 없는 숫자 모양 글자는 숫자로, 나머지는 그대로 */
	static Object numeric(String cell) {
		if (cell != null && NUMBER.matcher(cell).matches()) {
			return new BigDecimal(cell);
		}
		return cell;
	}

}
