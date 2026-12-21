package net.dstone.ai.tools.db;

import java.util.List;
import java.util.regex.Pattern;

import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.delete.Delete;
import net.sf.jsqlparser.statement.insert.Insert;
import net.sf.jsqlparser.statement.update.Update;
import net.sf.jsqlparser.statement.Statements;
import net.sf.jsqlparser.statement.select.ParenthesedSelect;
import net.sf.jsqlparser.statement.select.PlainSelect;
import net.sf.jsqlparser.statement.select.Select;
import net.sf.jsqlparser.statement.select.SetOperationList;
import net.sf.jsqlparser.statement.select.WithItem;

/**
 * <pre>
 * LLM이 만든 SQL이 "조회만 하는 문장 하나"인지 실행 전에 확인합니다.
 *
 * 이것이 유일한 방어선은 아닙니다. DbQueryTool은 읽기 전용 연결로 실행하고, 끝나면 항상 롤백합니다.
 * 그래도 실행 전에 막으면 DB에 닿지도 않고, LLM이 왜 막혔는지 바로 알 수 있습니다.
 *
 * 막는 것:
 *   - 문장이 둘 이상(세미콜론으로 이은 것)
 *   - SELECT / WITH ... SELECT 가 아닌 문장(INSERT, UPDATE, DELETE, MERGE, DDL, CALL ...)
 *   - SELECT ... INTO (테이블을 만들거나 변수에 넣는다), INTO OUTFILE / DUMPFILE (서버에 파일을 쓴다)
 *   - SELECT ... FOR UPDATE (행에 잠금을 건다)
 * </pre>
 */
public class DbSqlGuard {

	/** MySQL이 서버에 파일을 쓰는 구문. 파서가 놓칠 수 있어 글자로도 한 번 더 본다 */
	private static final Pattern INTO_FILE = Pattern.compile("(?i)\\bINTO\\s+(OUTFILE|DUMPFILE)\\b");

	private DbSqlGuard() {
	}

	/**
	 * @param sql 검사할 SQL
	 * @return 문제가 없으면 null, 있으면 그 까닭
	 */
	public static String check(String sql) {
		if (sql == null || sql.trim().length() == 0) {
			return "SQL이 비어 있습니다.";
		}
		if (INTO_FILE.matcher(sql).find()) {
			return "INTO OUTFILE / DUMPFILE은 쓸 수 없습니다(조회만 합니다).";
		}
		Statements statements;
		try {
			statements = CCJSqlParserUtil.parseStatements(sql);
		} catch (Exception e) {
			return "SQL을 해석하지 못했습니다(조회 문장인지 확인할 수 없어 실행하지 않습니다) - " + firstLine(e.getMessage());
		}
		if (statements == null || statements.size() != 1) {
			return "한 번에 SQL 문장 하나만 실행합니다. 문장 수=" + (statements == null ? 0 : statements.size());
		}
		Statement statement = statements.get(0);
		if (!(statement instanceof Select)) {
			return "조회(SELECT) 문장만 실행합니다: " + statement.getClass().getSimpleName();
		}
		return checkSelect((Select) statement);
	}

	/**
	 * <pre>
	 * 테스트 서버에 재료를 만드는 쓰기(dbWrite)의 문장을 검사합니다.
	 * INSERT, UPDATE, DELETE 한 문장만 받고, WHERE 없는 UPDATE와 DELETE는 받지 않습니다(테이블 전체가 바뀌지 않게).
	 * INSERT는 기존 행을 복사하는 INSERT ... SELECT ... FROM 테이블만 받습니다(checkCopyInsert).
	 * DDL, 여러 문장, 프로시저 호출, 서버에 파일을 쓰는 구문도 받지 않습니다.
	 * </pre>
	 *
	 * @param sql 검사할 SQL
	 * @return 문제가 없으면 null, 있으면 그 까닭
	 */
	public static String checkWrite(String sql) {
		if (sql == null || sql.trim().length() == 0) {
			return "SQL이 비어 있습니다.";
		}
		if (INTO_FILE.matcher(sql).find()) {
			return "INTO OUTFILE / DUMPFILE은 쓸 수 없습니다.";
		}
		Statements statements;
		try {
			statements = CCJSqlParserUtil.parseStatements(sql);
		} catch (Exception e) {
			return "SQL을 해석하지 못했습니다(어떤 문장인지 확인할 수 없어 실행하지 않습니다) - " + firstLine(e.getMessage());
		}
		if (statements == null || statements.size() != 1) {
			return "한 번에 SQL 문장 하나만 실행합니다. 문장 수=" + (statements == null ? 0 : statements.size());
		}
		Statement statement = statements.get(0);
		if (statement instanceof Insert) {
			return checkCopyInsert((Insert) statement);
		}
		if (statement instanceof Update) {
			return ((Update) statement).getWhere() == null ? "WHERE 없는 UPDATE는 실행하지 않습니다(바꿀 행을 조건으로 좁힙니다)." : null;
		}
		if (statement instanceof Delete) {
			return ((Delete) statement).getWhere() == null ? "WHERE 없는 DELETE는 실행하지 않습니다(지울 행을 조건으로 좁힙니다)." : null;
		}
		return "INSERT, UPDATE, DELETE 문장만 실행합니다: " + statement.getClass().getSimpleName();
	}

	/**
	 * <pre>
	 * 재료 쓰기의 INSERT는 기존 테이블의 행을 복사하는 INSERT ... SELECT ... FROM 테이블만 받습니다.
	 * VALUES로 값을 직접 적거나 FROM DUAL처럼 바탕 행 없이 넣으면, 앱이 계산해 남기는 칸(건수, 합계, 상태)을
	 * 손으로 지어 앱이 만든 데이터와 어긋난 재료가 됩니다(그 위에서 낸 판정을 믿을 수 없음).
	 * 복사할 행이 없으면 그 재료는 화면 조작으로 만듭니다.
	 * </pre>
	 */
	private static String checkCopyInsert(Insert insert) {
		String rule = "INSERT는 기존 행을 복사하는 INSERT ... SELECT ... FROM 테이블 WHERE ... 만 실행합니다. "
			+ "VALUES나 FROM 없는 SELECT로 값을 직접 지어 넣지 않습니다. 복사할 행이 없으면 그 재료는 화면 조작으로 만드세요.";
		Select select = insert.getSelect();
		while (select instanceof ParenthesedSelect) {
			select = ((ParenthesedSelect) select).getSelect();
		}
		if (!(select instanceof PlainSelect)) {
			return rule;
		}
		PlainSelect plain = (PlainSelect) select;
		if (!(plain.getFromItem() instanceof net.sf.jsqlparser.schema.Table)) {
			return rule;
		}
		String table = ((net.sf.jsqlparser.schema.Table) plain.getFromItem()).getName();
		if (table == null || "DUAL".equalsIgnoreCase(table.trim())) {
			return rule;
		}
		return null;
	}

	/** SELECT 안을 따라가며 INTO / FOR UPDATE를 찾는다 */
	private static String checkSelect(Select select) {
		List<WithItem> withItems = select.getWithItemsList();
		if (withItems != null) {
			for (int i = 0; i < withItems.size(); i++) {
				String problem = checkSelect(withItems.get(i));
				if (problem != null) {
					return problem;
				}
			}
		}
		if (select instanceof PlainSelect) {
			PlainSelect plain = (PlainSelect) select;
			if (plain.getIntoTables() != null && !plain.getIntoTables().isEmpty()) {
				return "SELECT ... INTO는 쓸 수 없습니다(조회만 합니다).";
			}
			if (plain.isForUpdate()) {
				return "SELECT ... FOR UPDATE는 쓸 수 없습니다(행에 잠금을 겁니다).";
			}
		} else if (select instanceof SetOperationList) {
			List<Select> selects = ((SetOperationList) select).getSelects();
			for (int i = 0; i < selects.size(); i++) {
				String problem = checkSelect(selects.get(i));
				if (problem != null) {
					return problem;
				}
			}
		} else if (select instanceof ParenthesedSelect) {
			Select inner = ((ParenthesedSelect) select).getSelect();
			if (inner != null) {
				return checkSelect(inner);
			}
		}
		return null;
	}

	private static String firstLine(String message) {
		if (message == null) {
			return "";
		}
		int newline = message.indexOf('\n');
		return newline < 0 ? message : message.substring(0, newline);
	}

}
