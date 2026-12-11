package net.dstone.ai.improve.bench.check;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.dstone.ai.runtime.tool.SecretSource;

/**
 * <pre>
 * 확인 묶음 하나를 도는 동안의 상태입니다. 묶음이 끝나면 버립니다(묶음마다 새로 만듭니다).
 *  - 앞 항목이 꺼낸 값(${이름})
 *  - 쓴 비밀값(${secret:참조})과 가리기
 *  - 서버·DB·빌드로 가는 통로
 * </pre>
 */
public class CheckContext {

	/** 비밀값 자리표시자 ${secret:참조} */
	private static final Pattern SECRET = Pattern.compile("\\$\\{secret:([A-Za-z0-9_.-]+)\\}");

	/** 묶음 변수 자리표시자 ${이름} */
	private static final Pattern VARIABLE = Pattern.compile("\\$\\{([A-Za-z_][A-Za-z0-9_.-]*)\\}");

	private final CheckHttp http;
	private final CheckSql sql;
	private final CheckBuild build;
	private final SecretSource secrets;
	private final Map<String, Object> variables = new LinkedHashMap<String, Object>();
	private final List<String> usedSecrets = new ArrayList<String>();

	/**
	 * @param http    테스트 서버를 부르는 통로
	 * @param sql     평가 DB를 읽는 통로(쓰지 않으면 null)
	 * @param build   화면 빌드 통로(쓰지 않으면 null)
	 * @param secrets ${secret:참조}를 실제 값으로 바꾸는 곳(쓰지 않으면 null)
	 */
	public CheckContext(CheckHttp http, CheckSql sql, CheckBuild build, SecretSource secrets) {
		this.http = http;
		this.sql = sql;
		this.build = build;
		this.secrets = secrets;
	}

	public CheckHttp http() {
		if (this.http == null) {
			throw new CheckError("HTTP 확인을 할 수 없습니다(테스트 서버가 없습니다)");
		}
		return this.http;
	}

	public CheckSql sql() {
		if (this.sql == null) {
			throw new CheckError("SQL 확인을 할 수 없습니다(평가 DB가 없습니다)");
		}
		return this.sql;
	}

	public CheckBuild build() {
		if (this.build == null) {
			throw new CheckError("화면 빌드 확인을 할 수 없습니다(프로젝트 설정에 화면 빌드 폴더가 없습니다)");
		}
		return this.build;
	}

	/** 앞 항목이 꺼낸 값을 이름으로 저장합니다. */
	public void put(String name, Object value) {
		this.variables.put(name, value);
	}

	/** 지금까지 꺼낸 값의 이름들(시험과 화면용) */
	public Map<String, Object> variables() {
		return this.variables;
	}

	/**
	 * <pre>
	 * 글자 안의 ${secret:참조}와 ${이름}을 실제 값으로 바꿉니다.
	 * 글자 전체가 ${이름} 하나이면 꺼낸 값의 타입(숫자 등)을 그대로 돌려줍니다(JSON 본문에서 숫자를 숫자로 보내려는 것).
	 * 없는 이름은 CheckError입니다.
	 * </pre>
	 */
	public Object resolve(String text) {
		if (text == null) {
			return null;
		}
		Matcher whole = VARIABLE.matcher(text);
		if (whole.matches() && !this.variables.containsKey(whole.group(1))) {
			throw new CheckError("앞 항목이 꺼내지 않은 값입니다: ${" + whole.group(1) + "}");
		}
		if (whole.matches()) {
			return this.variables.get(whole.group(1));
		}
		String replaced = this.replaceSecrets(text);
		Matcher m = VARIABLE.matcher(replaced);
		StringBuilder out = new StringBuilder();
		int last = 0;
		while (m.find()) {
			if (!this.variables.containsKey(m.group(1))) {
				throw new CheckError("앞 항목이 꺼내지 않은 값입니다: ${" + m.group(1) + "}");
			}
			out.append(replaced, last, m.start()).append(this.asText(this.variables.get(m.group(1))));
			last = m.end();
		}
		out.append(replaced.substring(last));
		return out.toString();
	}

	/** 글자 하나를 바꿔 글자로 돌려줍니다. */
	public String resolveText(String text) {
		Object value = this.resolve(text);
		return value == null ? null : this.asText(value);
	}

	/** JSON으로 읽은 값(Map, List, 글자) 안의 모든 글자를 바꿉니다. */
	public Object resolveTree(Object node) {
		if (node instanceof String s) {
			return this.resolve(s);
		}
		if (node instanceof Map<?, ?> map) {
			Map<String, Object> copy = new LinkedHashMap<String, Object>();
			for (Map.Entry<?, ?> e : map.entrySet()) {
				copy.put(String.valueOf(e.getKey()), this.resolveTree(e.getValue()));
			}
			return copy;
		}
		if (node instanceof List<?> list) {
			List<Object> copy = new ArrayList<Object>();
			for (Object item : list) {
				copy.add(this.resolveTree(item));
			}
			return copy;
		}
		return node;
	}

	/** 글자 안의 비밀값을 ****로 가립니다. 결과·로그에 남기기 전에 늘 거칩니다. */
	public String mask(String text) {
		if (text == null) {
			return null;
		}
		String masked = text;
		for (String secret : this.usedSecrets) {
			masked = masked.replace(secret, "****");
		}
		return masked;
	}

	private String replaceSecrets(String text) {
		Matcher m = SECRET.matcher(text);
		StringBuilder out = new StringBuilder();
		int last = 0;
		while (m.find()) {
			String value = this.secrets == null ? null : this.secrets.secret(m.group(1));
			if (value == null) {
				throw new CheckError("비밀값을 찾을 수 없습니다: " + m.group(1));
			}
			if (!value.isEmpty() && !this.usedSecrets.contains(value)) {
				this.usedSecrets.add(value);
			}
			out.append(text, last, m.start()).append(value);
			last = m.end();
		}
		out.append(text.substring(last));
		return out.toString();
	}

	private String asText(Object value) {
		if (value == null) {
			return "";
		}
		if (value instanceof Map || value instanceof List) {
			return CheckEngine.toJson(value);
		}
		return String.valueOf(value);
	}

}
