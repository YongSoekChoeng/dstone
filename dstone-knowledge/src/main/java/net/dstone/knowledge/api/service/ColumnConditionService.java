package net.dstone.knowledge.api.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import net.dstone.common.core.BaseObject;
import net.dstone.knowledge.analysis.common.SqlColumnCondition;
import net.dstone.knowledge.common.util.TableName;
import net.dstone.knowledge.api.dao.ResourceDao;
import net.dstone.knowledge.common.exception.ApiException;

/**
 * <pre>
 * 컬럼 하나의 값에 따라 동작이 갈리는 곳을 모읍니다. 코드값이 새로 생길 때 "이 값은 여기서 빠진다"를 알려 주려는 것입니다.
 *
 *   sql   그 컬럼을 고정값과 견주는 SQL 줄(include 조각 안의 것도 그 statement 의 것으로 준다)
 *   java  그 컬럼의 값을 읽는 메소드와 그 줄. getter(CPRT_STUS_CD → getCprtStusCd)를 부르거나, 그 이름을 글자로 주고 꺼내는 곳(get("CPRT_STUS_CD"))
 *         같은 줄에서 무엇과 견주면 compares = true
 *
 * 못 하는 것: getter 이름은 컬럼 이름에서 계산한다. 이름을 다르게 지은 프로퍼티, 변수에 담았다가 다른 줄에서 견주는 곳(읽는 줄은 나온다),
 * 화면 스크립트와 프로시저 안의 조건은 나오지 않는다. 이름이 같은 다른 클래스의 getter도 함께 나오므로 받는 쪽이 호출 관계로 거른다.
 * </pre>
 */
@Service
public class ColumnConditionService extends BaseObject {

	/** 종류마다 돌려주는 최대 행 수 */
	private static final int MAX_ROWS = 1000;

	/** 조각 안의 조각을 따라가는 최대 단계 */
	private static final int MAX_INCLUDE_DEPTH = 6;

	private static final Pattern INCLUDE = Pattern.compile("@@include\\(([^)]*)\\)@@");

	private static final Pattern COMPARES = Pattern.compile("\\bequals(?:IgnoreCase)?\\s*\\(|==|!=|\\bswitch\\s*\\(|\\bcompareTo\\s*\\(|\\bcontains\\s*\\(|\\bmatches\\s*\\(|\\bstartsWith\\s*\\(");

	@Autowired
	private ResourceDao resourceDao;

	@Autowired
	private SourceService sourceService;

	/**
	 * @param target 테이블.컬럼
	 */
	public Map<String, Object> getConditions(long revisionId, String target) {
		String name = target == null ? "" : target.trim();
		int dot = name.lastIndexOf('.');
		if (dot <= 0 || dot == name.length() - 1) {
			throw ApiException.badRequest("컬럼은 테이블.컬럼 으로 적습니다: " + target);
		}
		String table = TableName.bare(name.substring(0, dot));
		String column = name.substring(dot + 1).trim().toUpperCase(Locale.ROOT);

		Map<String, String[]> sources = new HashMap<String, String[]>();
		List<Map<String, Object>> statements = resourceDao.selectColumnStatements(revisionId, table, column, MAX_ROWS + 1);
		boolean truncated = statements.size() > MAX_ROWS;
		List<Map<String, Object>> sql = new ArrayList<Map<String, Object>>();
		Map<String, Map<String, Object>> fragments = null;
		for (int i = 0; i < statements.size() && i < MAX_ROWS; i++) {
			Map<String, Object> statement = statements.get(i);
			if (fragments == null && INCLUDE.matcher(text(statement.get("sqlBody"))).find()) {
				fragments = this.fragmentsOf(revisionId);
			}
			this.collect(revisionId, statement, statement, column, fragments, new HashSet<String>(), 0, sources, sql);
		}

		String property = camel(column);
		List<String> getters = new ArrayList<String>();
		getters.add("get" + upperFirst(property));
		getters.add("is" + upperFirst(property));
		List<String> keys = new ArrayList<String>();
		keys.add("\"" + column + "\"");
		keys.add("\"" + column.toLowerCase(Locale.ROOT) + "\"");
		keys.add("\"" + property + "\"");
		List<Map<String, Object>> readers = resourceDao.selectColumnReaders(revisionId, getters, keys, MAX_ROWS + 1);
		truncated = truncated || readers.size() > MAX_ROWS;
		List<Map<String, Object>> java = new ArrayList<Map<String, Object>>();
		for (int i = 0; i < readers.size() && i < MAX_ROWS; i++) {
			Map<String, Object> row = new LinkedHashMap<String, Object>(readers.get(i));
			String line = this.lineOf(revisionId, text(row.get("path")), ((Number) row.get("line")).intValue(), sources);
			row.put("text", line == null ? "" : line.trim());
			row.put("compares", Boolean.valueOf(line != null && COMPARES.matcher(line).find()));
			java.add(row);
		}

		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("revisionId", revisionId);
		result.put("column", table + "." + column);
		result.put("sql", sql);
		result.put("java", java);
		result.put("truncated", Boolean.valueOf(truncated));
		return result;
	}

	/** SQL 글 하나(statement 자신이나 그것이 끼워 넣는 조각)에서 조건 줄을 찾아 statement 의 것으로 넣습니다 */
	private void collect(long revisionId, Map<String, Object> statement, Map<String, Object> body, String column, Map<String, Map<String, Object>> fragments
			, Set<String> seen, int depth, Map<String, String[]> sources, List<Map<String, Object>> found) {
		String sqlBody = text(body.get("sqlBody"));
		List<String> lines = SqlColumnCondition.find(sqlBody, column);
		for (int i = 0; i < lines.size(); i++) {
			Map<String, Object> row = new LinkedHashMap<String, Object>();
			row.put("statement", statement.get("statement"));
			row.put("methodIds", statement.get("methodIds") == null ? new ArrayList<String>() : java.util.Arrays.asList(text(statement.get("methodIds")).split(",")));
			row.put("path", body.get("path"));
			row.put("line", Integer.valueOf(this.locate(revisionId, text(body.get("path")), ((Number) body.get("lineStart")).intValue(), lines.get(i), column, sources)));
			row.put("text", lines.get(i));
			found.add(row);
		}
		if (fragments == null || depth >= MAX_INCLUDE_DEPTH) {
			return;
		}
		Matcher include = INCLUDE.matcher(sqlBody);
		while (include.find()) {
			String refid = include.group(1).trim();
			// 적힌 그대로 → 같은 네임스페이스(MapperLinker 와 같은 차례)
			String key = fragments.containsKey(refid) ? refid : text(body.get("namespace")) + "." + refid;
			if (fragments.containsKey(key) && seen.add(key)) {
				this.collect(revisionId, statement, fragments.get(key), column, fragments, seen, depth + 1, sources, found);
			}
		}
	}

	private Map<String, Map<String, Object>> fragmentsOf(long revisionId) {
		Map<String, Map<String, Object>> result = new HashMap<String, Map<String, Object>>();
		List<Map<String, Object>> rows = resourceDao.selectSqlFragments(revisionId);
		for (int i = 0; i < rows.size(); i++) {
			result.put(text(rows.get(i).get("statement")), rows.get(i));
		}
		return result;
	}

	/** 조건 줄이 파일의 몇 째 줄인지. SQL이 시작하는 줄부터 찾고, 못 찾으면 시작 줄을 줍니다 */
	private int locate(long revisionId, String path, int lineStart, String condition, String column, Map<String, String[]> sources) {
		String[] lines = this.linesOf(revisionId, path, sources);
		String wanted = squeeze(condition);
		for (int i = Math.max(0, lineStart - 1); i < lines.length; i++) {
			String line = squeeze(lines[i].replace("&lt;", "<").replace("&gt;", ">"));
			// 여러 줄을 이은 조건은 첫 줄로 찾는다
			if (line.toUpperCase(Locale.ROOT).contains(column) && (line.contains(wanted) || wanted.startsWith(line))) {
				return i + 1;
			}
		}
		return lineStart;
	}

	private String lineOf(long revisionId, String path, int line, Map<String, String[]> sources) {
		String[] lines = this.linesOf(revisionId, path, sources);
		return line >= 1 && line <= lines.length ? lines[line - 1] : null;
	}

	/** 파일의 줄들. 읽지 못하면 빈 배열(분석한 폴더가 없어진 경우 등) */
	private String[] linesOf(long revisionId, String path, Map<String, String[]> sources) {
		String[] lines = sources.get(path);
		if (lines == null) {
			StringBuilder text = new StringBuilder();
			int from = 1;
			while (true) {
				Map<String, Object> source = sourceService.getSource(revisionId, path, from, 0);
				if (!Boolean.TRUE.equals(source.get("available"))) {
					break;
				}
				text.append(source.get("text"));
				if (!Boolean.TRUE.equals(source.get("cut"))) {
					break;
				}
				from = ((Number) source.get("to")).intValue() + 1;
			}
			lines = text.length() == 0 ? new String[0] : text.toString().split("\\n", -1);
			sources.put(path, lines);
		}
		return lines;
	}

	private static String squeeze(String value) {
		return value.trim().replaceAll("\\s+", " ");
	}

	/** CPRT_STUS_CD → cprtStusCd */
	private static String camel(String column) {
		String[] words = column.toLowerCase(Locale.ROOT).split("_");
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < words.length; i++) {
			sb.append(sb.length() == 0 ? words[i] : upperFirst(words[i]));
		}
		return sb.toString();
	}

	private static String upperFirst(String value) {
		return value.length() == 0 ? value : value.substring(0, 1).toUpperCase(Locale.ROOT) + value.substring(1);
	}

	private static String text(Object value) {
		return value == null ? "" : String.valueOf(value);
	}

}
