package net.dstone.ai.improve.bench.check;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import com.jayway.jsonpath.PathNotFoundException;

/**
 * <pre>
 * 확인 묶음 하나를 차례로 돌려 항목마다 결과를 냅니다(설계 5.3).
 *
 * 판정은 Java가 합니다. HTTP 응답, SQL 결과, 빌드 성공 여부만 보고, LLM은 판정에 끼지 않습니다.
 * 항목 형식에는 로직이 없습니다. 값을 읽는 경로(JSONPath)와 비교(equals, notEquals, exists, contains)만 있습니다.
 *
 *  - HTTP: method, path, headers, body, expectStatus(기본 2xx, "error", 숫자, "4xx"), extract, then.get, expect
 *  - SQL: db, sql(SELECT·WITH 한 문장만), expect. 결과는 행 배열의 배열이라 $[0][0]으로 읽습니다.
 *  - FRONTEND_BUILD: 화면을 빌드해 성공이면 통과
 *  - MANUAL: 사람이 판정합니다(MANUAL_PENDING으로 남김)
 *
 * 항목이 확인할 수 없는 상태가 되면(CheckError) 그 항목은 ERROR, 같은 묶음의 남은 항목은 NOT_RUN입니다(FRONTEND_BUILD의 ERROR는 묶음을 멈추지 않습니다).
 * 값이 기대와 다른 것(FAIL)은 묶음을 멈추지 않습니다. 다른 묶음은 영향이 없습니다.
 * </pre>
 */
public class CheckEngine {

	private static final ObjectMapper MAPPER = new ObjectMapper();

	/** 결과 화면에 남기는 실제 값의 최대 글자 수 */
	private static final int ACTUAL_MAX = 2000;

	private static final Pattern STATUS_CLASS = Pattern.compile("^([1-5])xx$");

	/**
	 * 묶음 하나를 돕니다.
	 *
	 * @param items 묶음의 항목들(순서대로)
	 * @param ctx   묶음의 상태(묶음마다 새로 만들어 줍니다)
	 * @return 항목마다 결과(items와 같은 순서)
	 */
	public List<CheckResult> run(List<CheckItem> items, CheckContext ctx) {
		List<CheckResult> results = new ArrayList<CheckResult>();
		boolean stopped = false;
		for (CheckItem item : items) {
			if (stopped) {
				results.add(new CheckResult(item.seq(), item.name(), CheckResult.NOT_RUN, null, "앞 항목을 확인하지 못해 돌지 않았습니다"));
				continue;
			}
			CheckResult result = this.runOne(item, ctx);
			results.add(result);
			// 화면 빌드는 뒤 항목에 넘기는 값이 없으므로 확인하지 못해도 묶음을 이어 간다
			if (CheckResult.ERROR.equals(result.result()) && !"FRONTEND_BUILD".equals(item.kind())) {
				stopped = true;
			}
		}
		return results;
	}

	private CheckResult runOne(CheckItem item, CheckContext ctx) {
		try {
			Map<String, Object> spec = this.parseSpec(item.specJson());
			String kind = item.kind() == null ? "" : item.kind();
			if ("HTTP".equals(kind)) {
				return this.http(item, spec, ctx);
			} else if ("SQL".equals(kind)) {
				return this.sql(item, spec, ctx);
			} else if ("FRONTEND_BUILD".equals(kind)) {
				return this.frontendBuild(item, ctx);
			} else if ("MANUAL".equals(kind)) {
				Object guide = spec.get("guide");
				return new CheckResult(item.seq(), item.name(), CheckResult.MANUAL_PENDING, null, guide == null ? null : ctx.mask(String.valueOf(guide)));
			}
			throw new CheckError("알 수 없는 확인 종류입니다: " + kind);
		} catch (CheckError e) {
			return new CheckResult(item.seq(), item.name(), CheckResult.ERROR, this.cut(ctx.mask(e.actual())), ctx.mask(e.getMessage()));
		} catch (RuntimeException e) {
			return new CheckResult(item.seq(), item.name(), CheckResult.ERROR, null, ctx.mask("항목 형식이 잘못됐습니다 - " + e.getClass().getSimpleName() + ": " + e.getMessage()));
		}
	}

	// ------------------------------------------------------------------ HTTP

	@SuppressWarnings("unchecked")
	private CheckResult http(CheckItem item, Map<String, Object> spec, CheckContext ctx) {
		String method = String.valueOf(spec.getOrDefault("method", "GET")).toUpperCase();
		String path = ctx.resolveText(this.required(spec, "path"));
		Map<String, String> headers = new LinkedHashMap<String, String>();
		Object rawHeaders = spec.get("headers");
		if (rawHeaders instanceof Map<?, ?> map) {
			for (Map.Entry<?, ?> e : map.entrySet()) {
				headers.put(String.valueOf(e.getKey()), ctx.resolveText(String.valueOf(e.getValue())));
			}
		}
		String body = null;
		if (spec.get("body") != null) {
			Object resolved = ctx.resolveTree(spec.get("body"));
			body = resolved instanceof String s ? s : toJson(resolved);
		}
		CheckHttp.Response response = ctx.http().call(method, path, headers, body);
		String statusFailure = this.checkStatus(spec.get("expectStatus"), response.status());
		boolean expectsSuccess = spec.get("expectStatus") == null || "2xx".equalsIgnoreCase(String.valueOf(spec.get("expectStatus")));
		if (statusFailure != null) {
			if (expectsSuccess) {
				throw new CheckError(statusFailure, this.cut(response.body()));
			}
			return new CheckResult(item.seq(), item.name(), CheckResult.FAIL, this.cut(ctx.mask(this.statusLine(response))), ctx.mask(statusFailure));
		}
		CheckHttp.Response read = response;
		Object then = spec.get("then");
		if (then instanceof Map<?, ?> thenMap && thenMap.get("get") != null) {
			String thenPath = ctx.resolveText(String.valueOf(thenMap.get("get")));
			read = ctx.http().call("GET", thenPath, new LinkedHashMap<String, String>(), null);
			if (read.status() < 200 || read.status() > 299) {
				throw new CheckError("이어서 읽은 " + thenPath + " 응답 상태가 " + read.status() + "입니다", this.cut(read.body()));
			}
		}
		List<?> expects = spec.get("expect") instanceof List<?> l ? l : new ArrayList<Object>();
		Map<String, Object> extract = spec.get("extract") instanceof Map<?, ?> ? (Map<String, Object>) spec.get("extract") : null;
		DocumentContext json = null;
		if (!expects.isEmpty() || (extract != null && !extract.isEmpty())) {
			json = this.parseBody(read.body());
		}
		if (extract != null) {
			for (Map.Entry<String, Object> e : extract.entrySet()) {
				ctx.put(e.getKey(), this.extractOne(json, e.getKey(), String.valueOf(e.getValue())));
			}
		}
		return this.judge(item, ctx, json, expects, this.statusLine(read));
	}

	/** 상태가 기대와 맞으면 null, 아니면 이유 */
	private String checkStatus(Object expect, int status) {
		String want = expect == null ? "2xx" : String.valueOf(expect).trim();
		boolean ok;
		if ("error".equalsIgnoreCase(want)) {
			ok = status >= 400;
		} else {
			Matcher m = STATUS_CLASS.matcher(want.toLowerCase());
			if (m.matches()) {
				ok = status / 100 == Integer.parseInt(m.group(1));
			} else {
				ok = String.valueOf(status).equals(want);
			}
		}
		return ok ? null : "응답 상태가 " + status + "입니다(기대 " + want + ")";
	}

	private String statusLine(CheckHttp.Response response) {
		return "HTTP " + response.status();
	}

	private DocumentContext parseBody(String body) {
		try {
			return JsonPath.parse(body == null || body.isBlank() ? "null" : body);
		} catch (RuntimeException e) {
			throw new CheckError("응답이 JSON이 아닙니다 - " + e.getMessage(), this.cut(body));
		}
	}

	/** 경로로 값을 꺼냅니다. 목록이면 첫 값, 없으면 CheckError. */
	private Object extractOne(DocumentContext json, String name, String path) {
		Object value;
		try {
			value = json.read(path);
		} catch (PathNotFoundException e) {
			throw new CheckError("값을 꺼내지 못했습니다: " + name + " ← " + path + " (경로에 값이 없습니다)");
		}
		if (value instanceof List<?> list) {
			if (list.isEmpty()) {
				throw new CheckError("값을 꺼내지 못했습니다: " + name + " ← " + path + " (결과가 비었습니다)");
			}
			value = list.get(0);
		}
		if (value == null) {
			throw new CheckError("값을 꺼내지 못했습니다: " + name + " ← " + path + " (값이 null입니다)");
		}
		return value;
	}

	// ------------------------------------------------------------------ SQL

	private CheckResult sql(CheckItem item, Map<String, Object> spec, CheckContext ctx) {
		String db = String.valueOf(spec.getOrDefault("db", "eval"));
		String sql = ctx.resolveText(this.required(spec, "sql")).trim();
		this.requireReadOnly(sql);
		List<List<Object>> rows = ctx.sql().query(db, sql);
		List<List<Object>> plain = new ArrayList<List<Object>>();
		for (List<Object> row : rows) {
			List<Object> cells = new ArrayList<Object>();
			for (Object cell : row) {
				cells.add(cell == null || cell instanceof Number || cell instanceof Boolean || cell instanceof String ? cell : String.valueOf(cell));
			}
			plain.add(cells);
		}
		DocumentContext json = JsonPath.parse(toJson(plain));
		List<?> expects = spec.get("expect") instanceof List<?> l ? l : new ArrayList<Object>();
		// DB 값은 테스트 서버에서 글자로 와서 숫자로 바꾼 것이라, 날짜·코드처럼 문자열을 기대하면 글자로 비교한다
		return this.judge(item, ctx, json, asText(expects, json), rows.size() + "행");
	}

	/** 기대값이 문자열인데 읽은 값이 숫자인 비교(equals·notEquals)는 기대값을 숫자로 바꿔 둡니다. */
	private static List<?> asText(List<?> expects, DocumentContext json) {
		List<Object> result = new ArrayList<Object>();
		for (Object raw : expects) {
			if (!(raw instanceof Map<?, ?> expect)) {
				result.add(raw);
				continue;
			}
			Map<Object, Object> copy = new LinkedHashMap<Object, Object>(expect);
			for (String key : new String[] { "equals", "notEquals" }) {
				if (copy.get(key) instanceof String text) {
					Object found;
					try {
						found = json.read(String.valueOf(copy.getOrDefault("path", "$")));
					} catch (PathNotFoundException e) {
						continue;
					}
					if (found instanceof Number number && number.toString().equals(text)) {
						copy.put(key, number);
					}
				}
			}
			result.add(copy);
		}
		return result;
	}

	/** SELECT 또는 WITH로 시작하는 한 문장만 받습니다(평가 DB라도 확인 항목이 데이터를 바꾸지 못하게). */
	private void requireReadOnly(String sql) {
		String lower = sql.toLowerCase();
		String body = lower.endsWith(";") ? lower.substring(0, lower.length() - 1) : lower;
		if (!(body.startsWith("select") || body.startsWith("with")) || body.contains(";")) {
			throw new CheckError("SQL 확인은 SELECT 또는 WITH로 시작하는 한 문장만 쓸 수 있습니다");
		}
	}

	// ------------------------------------------------------------------ FRONTEND_BUILD

	private CheckResult frontendBuild(CheckItem item, CheckContext ctx) {
		CheckBuild.Outcome outcome = ctx.build().build();
		if (outcome.success()) {
			return new CheckResult(item.seq(), item.name(), CheckResult.PASS, null, "화면 빌드가 성공했습니다");
		}
		return new CheckResult(item.seq(), item.name(), CheckResult.FAIL, this.cut(ctx.mask(outcome.output())), "화면 빌드가 실패했습니다");
	}

	// ------------------------------------------------------------------ 비교

	/** expect 목록을 모두 비교해 PASS/FAIL을 냅니다. 실제 값은 "경로=값"으로 이어 붙여 남깁니다. */
	private CheckResult judge(CheckItem item, CheckContext ctx, DocumentContext json, List<?> expects, String summary) {
		if (expects.isEmpty()) {
			return new CheckResult(item.seq(), item.name(), CheckResult.PASS, summary, null);
		}
		List<String> actuals = new ArrayList<String>();
		List<String> failures = new ArrayList<String>();
		for (Object raw : expects) {
			if (!(raw instanceof Map<?, ?> expect)) {
				throw new CheckError("expect 항목은 객체여야 합니다: " + raw);
			}
			// 경로 안의 ${이름}은 앞 항목이 꺼낸 값으로 바꾼다(예: $[?(@.ctrId=='${loan}')].realPayAmt)
			String path = expect.get("path") == null ? "$" : ctx.resolveText(String.valueOf(expect.get("path")));
			Object found;
			boolean present = true;
			try {
				found = json.read(path);
			} catch (PathNotFoundException e) {
				found = null;
				present = false;
			}
			JsonNode actual = present ? MAPPER.valueToTree(found) : null;
			actuals.add(path + "=" + (present ? actual.toString() : "(없음)"));
			String failure = this.compare(expect, path, present, actual, ctx);
			if (failure != null) {
				failures.add(failure);
			}
		}
		String actualText = this.cut(ctx.mask(String.join("; ", actuals)));
		if (failures.isEmpty()) {
			return new CheckResult(item.seq(), item.name(), CheckResult.PASS, actualText, null);
		}
		return new CheckResult(item.seq(), item.name(), CheckResult.FAIL, actualText, ctx.mask(String.join(" / ", failures)));
	}

	/** 비교 하나. 맞으면 null, 틀리면 이유 */
	private String compare(Map<?, ?> expect, String path, boolean present, JsonNode actual, CheckContext ctx) {
		boolean anyOrder = Boolean.TRUE.equals(expect.get("anyOrder"));
		if (expect.containsKey("exists")) {
			boolean want = Boolean.TRUE.equals(expect.get("exists"));
			boolean has = present && actual != null && !actual.isNull();
			return has == want ? null : path + " 값이 " + (want ? "있어야 하는데 없습니다" : "없어야 하는데 있습니다");
		}
		if (!present) {
			return path + " 경로에 값이 없습니다";
		}
		if (expect.containsKey("equals")) {
			JsonNode want = MAPPER.valueToTree(ctx.resolveTree(expect.get("equals")));
			return same(want, actual, anyOrder) ? null : path + " 기대 " + want + ", 실제 " + actual;
		}
		if (expect.containsKey("notEquals")) {
			JsonNode want = MAPPER.valueToTree(ctx.resolveTree(expect.get("notEquals")));
			return same(want, actual, anyOrder) ? path + " 값이 " + want + "이면 안 됩니다" : null;
		}
		if (expect.containsKey("contains")) {
			JsonNode want = MAPPER.valueToTree(ctx.resolveTree(expect.get("contains")));
			return this.contains(actual, want) ? null : path + " 에 " + want + "이(가) 들어 있어야 합니다. 실제 " + actual;
		}
		throw new CheckError("expect 항목에 equals, notEquals, exists, contains 중 하나가 필요합니다: path=" + path);
	}

	private boolean contains(JsonNode actual, JsonNode want) {
		if (actual.isTextual()) {
			return want.isTextual() ? actual.asText().contains(want.asText()) : actual.asText().contains(want.toString());
		}
		if (actual.isArray()) {
			for (JsonNode element : actual) {
				if (same(want, element, false)) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * <pre>
	 * JSON을 구조로 비교합니다. 숫자는 값으로 비교하고(100000과 100000.0은 같음), 객체는 키 순서를 보지 않습니다.
	 * anyOrder면 배열의 순서를 무시합니다(안쪽 배열까지).
	 * </pre>
	 */
	static boolean same(JsonNode a, JsonNode b, boolean anyOrder) {
		if (a.isNumber() && b.isNumber()) {
			return new BigDecimal(a.asText()).compareTo(new BigDecimal(b.asText())) == 0;
		}
		if (a.isArray() && b.isArray()) {
			if (a.size() != b.size()) {
				return false;
			}
			if (!anyOrder) {
				for (int i = 0; i < a.size(); i++) {
					if (!same(a.get(i), b.get(i), false)) {
						return false;
					}
				}
				return true;
			}
			List<JsonNode> rest = new ArrayList<JsonNode>();
			for (JsonNode n : b) {
				rest.add(n);
			}
			for (JsonNode n : a) {
				int found = -1;
				for (int i = 0; i < rest.size(); i++) {
					if (same(n, rest.get(i), true)) {
						found = i;
						break;
					}
				}
				if (found < 0) {
					return false;
				}
				rest.remove(found);
			}
			return true;
		}
		if (a.isObject() && b.isObject()) {
			if (a.size() != b.size()) {
				return false;
			}
			java.util.Iterator<String> names = a.fieldNames();
			while (names.hasNext()) {
				String name = names.next();
				if (!b.has(name) || !same(a.get(name), b.get(name), anyOrder)) {
					return false;
				}
			}
			return true;
		}
		return a.equals(b);
	}

	// ------------------------------------------------------------------ 도우미

	@SuppressWarnings("unchecked")
	private Map<String, Object> parseSpec(String specJson) {
		try {
			Object parsed = MAPPER.readValue(specJson, Object.class);
			if (parsed instanceof Map<?, ?>) {
				return (Map<String, Object>) parsed;
			}
		} catch (Exception e) {
			throw new CheckError("확인 내용(JSON)을 읽지 못했습니다 - " + e.getMessage());
		}
		throw new CheckError("확인 내용(JSON)은 객체여야 합니다");
	}

	private String required(Map<String, Object> spec, String key) {
		Object value = spec.get(key);
		if (value == null || String.valueOf(value).isBlank()) {
			throw new CheckError("확인 내용에 " + key + "이(가) 없습니다");
		}
		return String.valueOf(value);
	}

	private String cut(String text) {
		if (text == null) {
			return null;
		}
		return text.length() <= ACTUAL_MAX ? text : text.substring(0, ACTUAL_MAX) + "…";
	}

	/** 값을 JSON 글자로 만듭니다. */
	static String toJson(Object value) {
		try {
			return MAPPER.writeValueAsString(value);
		} catch (Exception e) {
			return String.valueOf(value);
		}
	}

}
