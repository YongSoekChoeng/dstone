package net.dstone.ai.tools.data;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.UUID;

import net.dstone.ai.common.schema.JsonSchemaUtil;

/**
 * <pre>
 * 목록을 거르고(filter) 값을 서로 맞춰 보는(check) 규칙을 모아 둔 곳입니다. DataTool이 씁니다.
 * 파일을 읽지 않고 값만 받아 값만 돌려주므로 단위 테스트로 그대로 확인할 수 있습니다.
 *
 * 필드 이름은 점으로 안쪽을 가리킬 수 있습니다(예: item.path).
 * "비어 있다"는 없음(null), 빈 글자(공백뿐인 글자 포함), 빈 목록, 빈 맵을 말합니다.
 * </pre>
 */
public final class DataLogic {

	/** 검증에 걸린 것이 없을 때의 글자입니다. */
	public static final String NO_PROBLEM = "문제 없음";

	/** 검사 결과의 route: 걸린 것이 없습니다. */
	public static final String ROUTE_OK = "ok";

	/** 검사 결과의 route: 걸린 것이 있습니다. */
	public static final String ROUTE_PROBLEM = "problem";

	/** countUp의 route: 아직 한도 안이라 한 번 더 해도 됩니다. */
	public static final String COUNT_WITHIN = "within";

	/** countUp의 route: 한도를 다 써서 더 되풀이하지 않습니다. */
	public static final String COUNT_OVER = "over";

	/** 파일이 있는지 알려 주는 것입니다(검증 규칙 filesExist / filesAbsent가 씁니다. 테스트에서는 가짜로 바꿉니다). */
	public interface FileCheck {
		boolean exists(String path);
	}

	private DataLogic() {
	}

	// =====================================================================================
	// 거르기
	// =====================================================================================

	/**
	 * <pre>
	 * 목록에서 조건에 맞는 항목만 골라 돌려줍니다. 조건을 여러 개 적으면 모두 맞아야 합니다. 빈 자리(null)는 항상 빠집니다.
	 * </pre>
	 *
	 * @param list        거를 목록
	 * @param where       필드 → 값. 그 필드의 값이 적은 값과 같아야 합니다.
	 * @param notEmpty    이 필드들이 모두 비어 있지 않아야 합니다.
	 * @param empty       이 필드들이 모두 비어 있어야 합니다.
	 * @param anyNotEmpty 이 필드들 가운데 하나라도 비어 있지 않아야 합니다.
	 * @param pick        적으면, 고른 항목 자체가 아니라 항목의 이 필드 값을 돌려줍니다.
	 * @param whereNot    필드 → 값. 그 필드의 값이 적은 값과 같은 항목은 뺍니다(필드가 없는 항목은 남습니다).
	 */
	public static List<Object> filter(List<Object> list, Map<String, Object> where, List<String> notEmpty, List<String> empty, List<String> anyNotEmpty, String pick,
		Map<String, Object> whereNot) {
		return filter(list, where, notEmpty, empty, anyNotEmpty, pick, whereNot, null, null);
	}

	/**
	 * <pre>
	 * filter에 notIn을 더한 것입니다. notIn은 필드 → 다른 목록이고, 항목의 그 필드 값이 다른 목록에 있으면 뺍니다.
	 * 다른 목록의 항목이 맵이면 notInField 필드의 값을 씁니다. 값이 "B-01, B-02"처럼 쉼표로 이어져 있으면 나눠서 봅니다.
	 * 예: 목록 A의 항목 가운데 목록 B의 어느 항목(쉼표로 이은 ID 칸)에도 나오지 않은 것만 고를 때.
	 * </pre>
	 *
	 * @param notIn      필드 → 다른 목록
	 * @param notInField 다른 목록의 항목이 맵일 때 볼 필드(a.b처럼 안쪽도 됨)
	 */
	public static List<Object> filter(List<Object> list, Map<String, Object> where, List<String> notEmpty, List<String> empty, List<String> anyNotEmpty, String pick,
		Map<String, Object> whereNot, Map<String, Object> notIn, String notInField) {
		Map<String, Set<String>> excluded = excludedValues(notIn, notInField);
		List<Object> result = new ArrayList<>();
		for (Object item : list == null ? List.of() : list) {
			if (item == null || !matches(item, where, notEmpty, empty, anyNotEmpty) || sameAsAny(item, whereNot) || inExcluded(item, excluded)) {
				continue;
			}
			result.add(pick == null || pick.isBlank() ? item : get(item, pick));
		}
		return result;
	}

	/**
	 * <pre>
	 * 글에 이미 적힌 항목을 뺍니다. 항목의 field 값을 as의 {value} 자리에 넣은 글이 text 안에 있으면 그 항목을 뺍니다.
	 * 예: {text: 문서 내용, field: id, as: "({value}) 확인함"}이면 문서에 "(A-02) 확인함"이 있는 A-02 항목이 빠집니다.
	 * 글이 없거나 조건이 없으면 목록을 그대로 돌려줍니다.
	 * </pre>
	 *
	 * @param list      거를 목록
	 * @param condition text(찾아볼 글), field(항목에서 볼 필드), as(찾을 글의 모양. 비우면 값 그대로)
	 */
	public static List<Object> withoutMentioned(List<Object> list, Map<String, Object> condition) {
		if (list == null || condition == null || isEmpty(condition.get("text")) || isEmpty(condition.get("field"))) {
			return list;
		}
		String body = text(condition.get("text"));
		String field = text(condition.get("field"));
		String shape = isEmpty(condition.get("as")) ? "{value}" : text(condition.get("as"));
		List<Object> result = new ArrayList<>();
		for (Object item : list) {
			Object value = item == null ? null : get(item, field);
			if (!isEmpty(value) && body.contains(shape.replace("{value}", text(value)))) {
				continue;
			}
			result.add(item);
		}
		return result;
	}

	/** 목록의 항목을 field 값별로 셉니다(DataTool.countBy). */
	public static Map<String, Object> countBy(List<Object> list, String field, List<String> values) {
		Map<String, Object> by = new LinkedHashMap<>();
		for (String value : values == null ? List.<String>of() : values) {
			by.put(value, 0);
		}
		for (Object item : list == null ? List.of() : list) {
			Object value = get(item, field);
			if (!isEmpty(value)) {
				String key = text(value);
				Object count = by.get(key);
				by.put(key, count == null ? 1 : (Integer) count + 1);
			}
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("total", list == null ? 0 : list.size());
		result.put("by", by);
		return result;
	}

	/**
	 * <pre>
	 * 목록 여러 개를 하나로 잇습니다. 부분(part)마다 filterList와 같은 조건으로 거른 뒤 이어 붙입니다.
	 * 부분에 적을 수 있는 것:
	 *   list                                   이을 목록(비었으면 그 부분은 없음)
	 *   where, whereNot, notIn, notInField, notInText, pick   filterList와 같음
	 *   spread   true면 pick으로 고른 값이 목록일 때 그 항목들을 펼쳐 잇습니다(목록 안의 목록을 한 줄로)
	 *   fields   항목을 이 필드들만 가진 새 맵으로 바꿉니다(새 필드 → 원래 항목의 필드 경로, a.b처럼 안쪽도 됨). 값이 없는 필드는 적지 않습니다
	 *   prefix   맵 항목의 필드 값 앞에 글을 붙입니다(필드 → 앞붙일 글). 값이 비었으면 붙이지 않습니다. fields 다음에 합니다
	 *   wrap     항목을 이 이름의 필드에 넣은 맵을 만듭니다(예: behavior → {behavior: 항목})
	 *   add      항목마다 붙일 값(필드 → 값). 항목이 맵이거나 wrap을 적었을 때 붙습니다
	 *   적용 순서: 거르기 → 펼치기 → fields → prefix → wrap → add
	 * 예: 행동 목록에서 두 갈래로 골라 관점 이름을 붙여 한 목록으로 만든다
	 *   parts:
	 *     - { list: 행동들, notIn: {id: 변경 대상}, notInField: behavior, wrap: behavior, add: {lens: 그대로 되나} }
	 *     - { list: 행동들, where: {kind: 규칙}, wrap: behavior, add: {lens: 옆의 건} }
	 * </pre>
	 *
	 * @param parts 이을 부분들. 순서대로 잇습니다
	 */
	@SuppressWarnings("unchecked")
	public static List<Object> joinLists(List<Map<String, Object>> parts) {
		List<Object> result = new ArrayList<>();
		for (Map<String, Object> part : parts == null ? List.<Map<String, Object>>of() : parts) {
			if (part == null || !(part.get("list") instanceof List)) {
				continue;
			}
			List<Object> list = withoutMentioned((List<Object>) part.get("list"), (Map<String, Object>) part.get("notInText"));
			List<Object> picked = filter(list, (Map<String, Object>) part.get("where"), null, null, null, (String) part.get("pick"),
				(Map<String, Object>) part.get("whereNot"), (Map<String, Object>) part.get("notIn"), (String) part.get("notInField"));
			List<Object> items = new ArrayList<>();
			for (Object item : picked) {
				if (Boolean.TRUE.equals(part.get("spread")) && item instanceof List) {
					items.addAll((List<Object>) item);
				} else if (item != null) {
					items.add(item);
				}
			}
			String wrap = (String) part.get("wrap");
			Map<String, Object> add = (Map<String, Object>) part.get("add");
			Map<String, Object> fields = (Map<String, Object>) part.get("fields");
			Map<String, Object> prefix = (Map<String, Object>) part.get("prefix");
			for (Object item : items) {
				Object made = item;
				if (fields != null && !fields.isEmpty()) {
					Map<String, Object> shaped = new LinkedHashMap<>();
					for (Map.Entry<String, Object> entry : fields.entrySet()) {
						Object value = get(item, String.valueOf(entry.getValue()));
						if (value != null) {
							shaped.put(entry.getKey(), value);
						}
					}
					made = shaped;
				}
				if (prefix != null && !prefix.isEmpty() && made instanceof Map) {
					Map<String, Object> prefixed = new LinkedHashMap<>((Map<String, Object>) made);
					for (Map.Entry<String, Object> entry : prefix.entrySet()) {
						Object value = prefixed.get(entry.getKey());
						if (!isEmpty(value)) {
							prefixed.put(entry.getKey(), String.valueOf(entry.getValue()) + text(value));
						}
					}
					made = prefixed;
				}
				if (wrap != null && !wrap.isBlank()) {
					Map<String, Object> wrapped = new LinkedHashMap<>();
					wrapped.put(wrap, item);
					made = wrapped;
				}
				if (add != null && made instanceof Map) {
					Map<String, Object> copy = new LinkedHashMap<>((Map<String, Object>) made);
					copy.putAll(add);
					made = copy;
				}
				result.add(made);
			}
		}
		return result;
	}

	/**
	 * <pre>
	 * 목록의 항목마다 "그 항목의 것"만 다른 목록에서 골라 붙입니다(DataTool.attachByKey).
	 * 항목 하나를 맡겨 반복해 돌릴 때, 반복마다 전체 자료를 통째로 넘기지 않으려는 것입니다.
	 *
	 * 돌려주는 항목은 {idField: 항목의 id, wrap: 원래 항목, 붙인 이름마다: 고른 목록} 모양입니다.
	 * 맞는 것이 하나도 없어도 빈 목록을 붙입니다. "안 넘김"과 "해당 없음"이 섞이지 않게 하려는 것입니다.
	 * </pre>
	 *
	 * @param items   자료를 붙일 항목 목록
	 * @param idField 항목에서 id를 읽을 칸(비우면 id)
	 * @param wrap    원래 항목을 담을 이름(비우면 item)
	 * @param attach  붙일 것 목록. {as: 이름, list: 고를 목록, field: 견줄 칸, patterns: [{key}와 *를 쓰는 모양. 비우면 {key}]}
	 */
	@SuppressWarnings("unchecked")
	public static List<Object> attachByKey(List<Object> items, String idField, String wrap, List<Map<String, Object>> attach) {
		String keyField = idField == null || idField.isBlank() ? "id" : idField.strip();
		String wrapName = wrap == null || wrap.isBlank() ? "item" : wrap.strip();
		List<Object> result = new ArrayList<>();
		for (Object item : items == null ? List.<Object>of() : items) {
			String key = text(get(item, keyField)).strip();
			Map<String, Object> made = new LinkedHashMap<>();
			made.put(keyField, key);
			made.put(wrapName, item);
			for (Map<String, Object> one : attach == null ? List.<Map<String, Object>>of() : attach) {
				String as = text(one.get("as")).strip();
				String field = text(one.get("field")).strip();
				if (as.isEmpty() || field.isEmpty()) {
					throw new IllegalArgumentException("attach의 항목에는 as와 field를 적어야 합니다: " + one);
				}
				if (as.equals(wrapName) || as.equals(keyField)) {
					throw new IllegalArgumentException("attach의 as는 " + keyField + ", " + wrapName + "과 겹칠 수 없습니다: " + as);
				}
				List<Pattern> patterns = keyPatterns((List<Object>) one.get("patterns"), key);
				List<Object> matched = new ArrayList<>();
				if (!key.isEmpty() && one.get("list") instanceof List) {
					for (Object other : (List<Object>) one.get("list")) {
						if (matchesAny(patterns, text(get(other, field)).strip())) {
							matched.add(other);
						}
					}
				}
				made.put(as, matched);
			}
			result.add(made);
		}
		return result;
	}

	/**
	 * <pre>
	 * 바뀐 파일에 걸린 항목만 고릅니다(DataTool.pickTouched). 다시 확인할 것만 골라 돌리고, 고르지 않은 항목은 지난 결과를 이어 쓰려는 것입니다.
	 *
	 * 항목을 고르는 경우(하나라도 맞으면):
	 *   1. links: 파일과 항목 id를 이은 목록에서, 바뀐 파일의 줄이 그 항목 id를 가리킨다
	 *   2. mentionFields: 항목의 그 칸 글에 바뀐 파일의 이름이 들어 있다
	 *   3. recheck: 항목의 지난 결과가 없거나, 통과(passed)가 아닌 것이 하나라도 있다
	 * 모두 고르는 경우(안전한 쪽):
	 *   - changed가 비었다(바뀐 것을 모름, 처음 확인)
	 *   - 바뀐 파일 가운데 links에도, 어느 항목의 mentionFields에도 걸리지 않는 것이 있다(어디에 닿는지 모르는 변경)
	 * 파일 경로는 \를 /로 바꾸고 stripPrefix를 떼고 견줍니다. 한쪽이 다른 쪽의 끝(/ 경계)과 같으면 같은 파일로 봅니다.
	 * </pre>
	 *
	 * @param items        고를 항목 목록
	 * @param idField      항목에서 id를 읽을 칸(비우면 id)
	 * @param changed      바뀐 파일 경로 목록
	 * @param stripPrefix  바뀐 파일 경로 앞에서 뗄 글(먼저 맞는 하나)
	 * @param links        파일과 id를 이은 목록들. {list: 목록, path: 파일 경로 칸, keys: id 칸(목록이거나 하나)}
	 * @param mentionFields 바뀐 파일 이름을 찾을 항목의 칸
	 * @param recheck      {field: 항목의 지난 결과 목록 칸, result: 결과 칸, passed: [통과로 볼 값]}
	 */
	@SuppressWarnings("unchecked")
	public static List<Object> pickTouched(List<Object> items, String idField, List<Object> changed, List<Object> stripPrefix, List<Map<String, Object>> links, List<Object> mentionFields, Map<String, Object> recheck) {
		List<Object> all = items == null ? new ArrayList<Object>() : new ArrayList<Object>(items);
		List<String> paths = new ArrayList<>();
		for (Object one : changed == null ? List.<Object>of() : changed) {
			String path = normalizedPath(text(one), stripPrefix);
			if (!path.isEmpty()) {
				paths.add(path);
			}
		}
		if (paths.isEmpty()) {
			return all;
		}
		String keyField = idField == null || idField.isBlank() ? "id" : idField.strip();
		// 바뀐 파일마다 links가 가리키는 id
		Set<String> linkedIds = new LinkedHashSet<>();
		Set<String> knownPaths = new LinkedHashSet<>();
		for (Map<String, Object> link : links == null ? List.<Map<String, Object>>of() : links) {
			String pathField = text(link.get("path")).strip();
			String keysField = text(link.get("keys")).strip();
			if (pathField.isEmpty() || keysField.isEmpty()) {
				throw new IllegalArgumentException("links의 항목에는 path와 keys를 적어야 합니다: " + link);
			}
			if (!(link.get("list") instanceof List)) {
				continue;
			}
			for (Object row : (List<Object>) link.get("list")) {
				String rowPath = normalizedPath(text(get(row, pathField)), null);
				if (rowPath.isEmpty()) {
					continue;
				}
				for (String path : paths) {
					if (samePath(path, rowPath)) {
						knownPaths.add(path);
						Object keys = get(row, keysField);
						for (Object key : keys instanceof List ? (List<Object>) keys : java.util.Collections.singletonList(keys)) {
							if (!isEmpty(key)) {
								linkedIds.add(text(key).strip());
							}
						}
					}
				}
			}
		}
		List<Object> picked = new ArrayList<>();
		for (Object item : all) {
			boolean touched = linkedIds.contains(text(get(item, keyField)).strip());
			for (Object field : mentionFields == null ? List.<Object>of() : mentionFields) {
				String said = text(get(item, text(field).strip()));
				for (String path : paths) {
					if (!said.isEmpty() && said.contains(fileName(path))) {
						knownPaths.add(path);
						touched = true;
					}
				}
			}
			if (touched || needsRecheck(item, recheck)) {
				picked.add(item);
			}
		}
		if (knownPaths.size() < paths.size()) {
			return all;
		}
		return picked;
	}

	/** 지난 결과가 없거나 통과가 아닌 것이 하나라도 있으면 true입니다. recheck를 적지 않았으면 false입니다. */
	@SuppressWarnings("unchecked")
	private static boolean needsRecheck(Object item, Map<String, Object> recheck) {
		if (recheck == null || recheck.isEmpty()) {
			return false;
		}
		String field = text(recheck.get("field")).strip();
		String resultField = text(recheck.get("result")).strip();
		if (field.isEmpty() || resultField.isEmpty()) {
			throw new IllegalArgumentException("recheck에는 field와 result를 적어야 합니다: " + recheck);
		}
		Set<String> passed = new LinkedHashSet<>();
		Object values = recheck.get("passed");
		for (Object one : values instanceof List ? (List<Object>) values : java.util.Collections.singletonList(values)) {
			if (!isEmpty(one)) {
				passed.add(text(one).strip());
			}
		}
		Object previous = get(item, field);
		if (!(previous instanceof List) || ((List<Object>) previous).isEmpty()) {
			return true;
		}
		for (Object one : (List<Object>) previous) {
			if (!passed.contains(text(get(one, resultField)).strip())) {
				return true;
			}
		}
		return false;
	}

	private static String normalizedPath(String path, List<Object> stripPrefix) {
		String made = path == null ? "" : path.strip().replace('\\', '/');
		for (Object prefix : stripPrefix == null ? List.<Object>of() : stripPrefix) {
			String one = text(prefix).strip().replace('\\', '/');
			if (!one.isEmpty() && made.startsWith(one)) {
				made = made.substring(one.length());
				break;
			}
		}
		while (made.startsWith("/") || made.startsWith("./")) {
			made = made.startsWith("/") ? made.substring(1) : made.substring(2);
		}
		return made;
	}

	private static boolean samePath(String a, String b) {
		return a.equals(b) || a.endsWith("/" + b) || b.endsWith("/" + a);
	}

	private static String fileName(String path) {
		int slash = path.lastIndexOf('/');
		return slash < 0 ? path : path.substring(slash + 1);
	}

	/** {key}와 *를 쓴 모양들을 정규식으로 바꿉니다. 그 밖의 글자는 그대로 견줍니다. */
	private static List<Pattern> keyPatterns(List<Object> patterns, String key) {
		List<Object> source = patterns == null || patterns.isEmpty() ? List.<Object>of("{key}") : patterns;
		List<Pattern> made = new ArrayList<>();
		for (Object pattern : source) {
			StringBuilder regex = new StringBuilder();
			String[] parts = String.valueOf(pattern).split("\\*", -1);
			for (int i = 0; i < parts.length; i++) {
				if (i > 0) {
					regex.append(".*");
				}
				regex.append(Pattern.quote(parts[i].replace("{key}", key)));
			}
			made.add(Pattern.compile(regex.toString(), Pattern.DOTALL));
		}
		return made;
	}

	private static boolean matchesAny(List<Pattern> patterns, String value) {
		for (Pattern pattern : patterns) {
			if (pattern.matcher(value).matches()) {
				return true;
			}
		}
		return false;
	}

	/** notIn의 다른 목록들을 "필드 → 뺄 값들"로 펼칩니다. 쉼표로 이은 값은 나누고 앞뒤 빈칸을 뺍니다. */
	@SuppressWarnings("unchecked")
	private static Map<String, Set<String>> excludedValues(Map<String, Object> notIn, String notInField) {
		Map<String, Set<String>> excluded = new LinkedHashMap<>();
		if (notIn == null) {
			return excluded;
		}
		for (Map.Entry<String, Object> entry : notIn.entrySet()) {
			Set<String> values = new LinkedHashSet<>();
			Object others = entry.getValue();
			for (Object other : others instanceof List ? (List<Object>) others : java.util.Collections.singletonList(others)) {
				Object value = other instanceof Map && notInField != null && !notInField.isBlank() ? get(other, notInField) : other;
				for (Object one : value instanceof List ? (List<Object>) value : java.util.Collections.singletonList(value)) {
					if (isEmpty(one)) {
						continue;
					}
					for (String part : text(one).split(",")) {
						if (!part.isBlank()) {
							values.add(part.strip());
						}
					}
				}
			}
			excluded.put(entry.getKey(), values);
		}
		return excluded;
	}

	/** 항목의 필드 값이 뺄 값에 있는지 봅니다. */
	private static boolean inExcluded(Object item, Map<String, Set<String>> excluded) {
		for (Map.Entry<String, Set<String>> entry : excluded.entrySet()) {
			Object value = get(item, entry.getKey());
			if (value != null && entry.getValue().contains(text(value).strip())) {
				return true;
			}
		}
		return false;
	}

	/** 항목의 필드 값이 적은 값과 같은 것이 하나라도 있는지 봅니다. */
	private static boolean sameAsAny(Object item, Map<String, Object> values) {
		if (values != null) {
			for (Map.Entry<String, Object> entry : values.entrySet()) {
				Object value = get(item, entry.getKey());
				if (value != null && text(value).equals(text(entry.getValue()))) {
					return true;
				}
			}
		}
		return false;
	}

	/** 항목 하나가 조건에 모두 맞는지 봅니다. */
	static boolean matches(Object item, Map<String, Object> where, List<String> notEmpty, List<String> empty, List<String> anyNotEmpty) {
		if (where != null) {
			for (Map.Entry<String, Object> entry : where.entrySet()) {
				Object value = get(item, entry.getKey());
				if (value == null ? entry.getValue() != null : !text(value).equals(text(entry.getValue()))) {
					return false;
				}
			}
		}
		for (String field : notEmpty == null ? List.<String>of() : notEmpty) {
			if (isEmpty(get(item, field))) {
				return false;
			}
		}
		for (String field : empty == null ? List.<String>of() : empty) {
			if (!isEmpty(get(item, field))) {
				return false;
			}
		}
		if (anyNotEmpty != null && !anyNotEmpty.isEmpty()) {
			boolean any = false;
			for (String field : anyNotEmpty) {
				if (!isEmpty(get(item, field))) {
					any = true;
				}
			}
			return any;
		}
		return true;
	}

	// =====================================================================================
	// 맞춰 보기
	// =====================================================================================

	/**
	 * <pre>
	 * 규칙들을 차례로 확인해서 걸린 문장을 problems에, notice: true인 규칙에 걸린 문장은 notices에 따로 담습니다. 문장은 "규칙의 message: 걸린 값" 모양입니다.
	 *
	 * 규칙 하나에 적는 것
	 *   rule      unique       값이 서로 달라야 한다(두 번 나오는 값이 걸립니다)
	 *             allIn        값이 모두 inList의 값 안에 있어야 한다(없는 값이 걸립니다)
	 *             filesExist   값(파일 경로)마다 파일이 있어야 한다
	 *             filesAbsent  값(파일 경로)마다 파일이 없어야 한다
	 *             notEmpty     목록의 항목마다 field가 비어 있지 않아야 한다(빈 항목이 걸립니다)
	 *             containedIn  항목마다 field 값이 inText 글 안에 그대로 들어 있어야 한다(빈칸은 빼고 견줍니다. 빈 값은 보지 않습니다)
	 *             notContainedIn  containedIn의 반대. 항목의 field 값을 as의 {value} 자리에 넣은 글이 inText 안에 있으면 걸립니다
	 *                          (예: as "제외({value})"면 글에 "제외(A-02)"가 있는 A-02 항목). 사람이 빼라고 한 항목이 남았는지 볼 때 씁니다
	 *             none         목록에 (where에 맞는) 항목이 하나도 없어야 한다(있는 항목마다 걸립니다)
	 *   list      볼 목록
	 *   where     목록에서 이 조건(필드 → 값)에 맞는 항목만 봅니다(없어도 됩니다)
	 *   field     항목의 어느 필드를 값으로 볼지. 그 필드가 목록이면 안의 값을 하나씩 봅니다. 빼면 항목 자체가 값입니다.
	 *   inList / inField   allIn에서 견줄 쪽의 목록과 필드
	 *   inText    containedIn·notContainedIn에서 찾을 글. 글 하나나 글 목록(목록이면 이어 붙여 봅니다)
	 *   as        notContainedIn에서 찾을 글의 모양. {value} 자리에 값이 들어갑니다. 빼면 값 그대로
	 *   label     notEmpty·containedIn·notContainedIn에서 걸린 항목을 무엇으로 보일지(필드 이름, 예: id). 빼면 몇 번째 항목인지
	 *   message   걸렸을 때 보여 줄 말
	 *   notice    true면 이 규칙에 걸린 것은 문제로 치지 않고 알림으로만 둡니다(checkAll의 notices. route를 problem으로 만들지 않음)
	 * 비어 있는 값은 보지 않습니다(예: 본뜰 파일이 없는 항목의 빈 경로).
	 * 모르는 rule이면 IllegalArgumentException을 던집니다.
	 * </pre>
	 *
	 * @param rules     규칙 목록
	 * @param fileCheck 파일이 있는지 알려 주는 것
	 * @param problems  문제로 걸린 문장을 담을 곳
	 * @param notices   알림으로만 둘 문장을 담을 곳
	 */
	public static void checkAll(List<Map<String, Object>> rules, FileCheck fileCheck, List<String> problems, List<String> notices) {
		for (Map<String, Object> rule : rules == null ? List.<Map<String, Object>>of() : rules) {
			String name = text(rule.get("rule"));
			String message = isEmpty(rule.get("message")) ? name : text(rule.get("message"));
			List<String> values = values(rule.get("list"), rule.get("where"), rule.get("field"));
			List<String> caught = new ArrayList<>();
			if ("unique".equals(name)) {
				Set<String> seen = new LinkedHashSet<>();
				for (String value : values) {
					if (!seen.add(value) && !caught.contains(value)) {
						caught.add(value);
					}
				}
			} else if ("allIn".equals(name)) {
				List<String> allowed = values(rule.get("inList"), null, rule.get("inField"));
				for (String value : values) {
					if (!allowed.contains(value) && !caught.contains(value)) {
						caught.add(value);
					}
				}
			} else if ("filesExist".equals(name) || "filesAbsent".equals(name)) {
				boolean mustExist = "filesExist".equals(name);
				for (String value : values) {
					if (fileCheck.exists(value) != mustExist && !caught.contains(value)) {
						caught.add(value);
					}
				}
			} else if ("notEmpty".equals(name)) {
				if (isEmpty(rule.get("field"))) {
					throw new IllegalArgumentException("notEmpty 규칙에는 field를 적습니다.");
				}
				List<Object> items = items(rule.get("list"), rule.get("where"));
				for (int i = 0; i < items.size(); i++) {
					if (isEmpty(get(items.get(i), text(rule.get("field"))))) {
						caught.add(labelOf(items.get(i), rule.get("label"), i));
					}
				}
			} else if ("containedIn".equals(name)) {
				if (isEmpty(rule.get("field"))) {
					throw new IllegalArgumentException("containedIn 규칙에는 field를 적습니다.");
				}
				String text = squeeze(joinText(rule.get("inText")));
				List<Object> items = items(rule.get("list"), rule.get("where"));
				for (int i = 0; i < items.size(); i++) {
					Object value = get(items.get(i), text(rule.get("field")));
					if (!isEmpty(value) && !text.contains(squeeze(text(value)))) {
						caught.add(labelOf(items.get(i), rule.get("label"), i) + " \"" + text(value) + "\"");
					}
				}
			} else if ("notContainedIn".equals(name)) {
				if (isEmpty(rule.get("field"))) {
					throw new IllegalArgumentException("notContainedIn 규칙에는 field를 적습니다.");
				}
				String text = squeeze(joinText(rule.get("inText")));
				String shape = isEmpty(rule.get("as")) ? "{value}" : text(rule.get("as"));
				List<Object> items = items(rule.get("list"), rule.get("where"));
				for (int i = 0; i < items.size(); i++) {
					Object value = get(items.get(i), text(rule.get("field")));
					if (!isEmpty(value) && text.contains(squeeze(shape.replace("{value}", text(value))))) {
						caught.add(labelOf(items.get(i), rule.get("label"), i));
					}
				}
			} else if ("none".equals(name)) {
				List<Object> items = items(rule.get("list"), rule.get("where"));
				for (int i = 0; i < items.size(); i++) {
					caught.add(labelOf(items.get(i), rule.get("label"), i));
				}
			} else {
				throw new IllegalArgumentException("모르는 rule입니다: " + name + " (unique, allIn, filesExist, filesAbsent, notEmpty, containedIn, notContainedIn, none 중에서 적습니다)");
			}
			boolean notice = "true".equals(text(rule.get("notice")).strip());
			for (String value : caught) {
				(notice ? notices : problems).add(message + ": " + value);
			}
		}
	}

	/**
	 * <pre>
	 * 값(목록이면 항목마다)에 expected와 같은 것이 있는지 봅니다. 글자로 견줍니다.
	 * 없는 것도 정상 결과라서 실패로 돌려주지 않고 true/false로 답합니다.
	 * </pre>
	 *
	 * @param value    볼 값이나 목록
	 * @param expected 찾을 값
	 * @param field    항목에서 볼 필드. 비우면 항목 자체
	 */
	public static boolean containsValue(Object value, String expected, String field) {
		List<?> items = value instanceof List<?> list ? list : (value == null ? List.of() : List.of(value));
		for (Object item : items) {
			Object current = item;
			if (field != null && !field.isBlank()) {
				for (String name : field.trim().split("\\.")) {
					current = current instanceof Map<?, ?> map ? map.get(name) : null;
				}
			}
			if (current != null && String.valueOf(current).equals(expected)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * <pre>
	 * 되풀이 횟수를 하나 올립니다. scope는 길 수 있어(결정 기록 전체) 해시로만 남깁니다.
	 * 한도를 다 쓴 것도 정상 결과라서 실패로 돌려주지 않습니다. route가 within(한도 안) 또는 over(한도를 다 씀)이고,
	 * TOOL step은 이 값을 routes로 받아 갈 곳을 나눕니다.
	 * </pre>
	 *
	 * @param previous 지난 결과
	 * @param max      최대 횟수
	 * @param scope    바뀌면 처음부터 세는 값
	 */
	public static Map<String, Object> countUp(Object previous, Integer max, String scope) {
		String key = UUID.nameUUIDFromBytes((scope == null ? "" : scope).getBytes(StandardCharsets.UTF_8)).toString();
		int count = 0;
		if (previous instanceof Map<?, ?> map && key.equals(map.get("scope")) && map.get("count") instanceof Number number) {
			count = number.intValue();
		}
		int limit = max == null ? 0 : max.intValue();
		boolean within = count < limit;
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("route", within ? COUNT_WITHIN : COUNT_OVER);
		result.put("count", within ? count + 1 : count);
		result.put("scope", key);
		result.put("message", within ? (count + 1) + "/" + limit + "번째" : "최대 " + limit + "번을 다 써서 더 되풀이하지 않습니다.");
		return result;
	}

	/**
	 * <pre>
	 * 지난 목록에 이번 목록을 key 필드 값으로 겹쳐 하나로 만듭니다. 여러 번에 나눠 만든 결과를 쌓을 때 씁니다.
	 *   - 같은 key가 있으면 지난 자리에 이번 항목이 들어갑니다.
	 *   - 이번에 없는 key는 지난 항목이 그대로 남습니다.
	 *   - 처음 보는 key는 뒤에 붙습니다.
	 * key 값은 빈칸을 빼고 견줍니다("A 1"과 "A1"은 같음). key가 비어 있는 항목은 서로 겹치지 않고 모두 남습니다.
	 * 이번 목록 안에 같은 key가 여럿이면 버리지 않고 모두 남깁니다.
	 * </pre>
	 *
	 * @param previous 지난 목록. 목록이 아니면(처음이라 비었으면) 빈 목록으로 봅니다.
	 * @param current  이번 목록
	 * @param key      같은 항목인지 가리는 필드(a.b처럼 안쪽도 됨)
	 * @param mark     적으면, 항목(맵)에 이 이름으로 "이번에 없어서 지난 것을 남겼는지"를 true/false로 적습니다.
	 */
	public static List<Object> mergeByKey(Object previous, List<Object> current, String key, String mark) {
		return mergeByKey(previous, current, key, mark, false);
	}

	/**
	 * <pre>
	 * mergeByKey에 overlay를 더한 것입니다. overlay가 true면 같은 key의 지난 항목(맵)을 통째로 바꾸지 않고,
	 * 이번 항목에 적힌 필드만 그 위에 덮어씁니다(이번 항목에 없는 필드는 지난 값이 남음). 항목 일부(예: 판정만)를 고칠 때 씁니다.
	 * 지난 항목이나 이번 항목이 맵이 아니면 이번 항목으로 바꿉니다.
	 * </pre>
	 *
	 * @param overlay true면 필드 단위로 덮어씁니다.
	 */
	public static List<Object> mergeByKey(Object previous, List<Object> current, String key, String mark, boolean overlay) {
		Map<String, List<Object>> fresh = new LinkedHashMap<>();
		List<Object> keyless = new ArrayList<>();
		for (Object item : current == null ? List.of() : current) {
			if (item == null) {
				continue;
			}
			String id = keyOf(item, key);
			if (id.isEmpty()) {
				keyless.add(item);
				continue;
			}
			if (!fresh.containsKey(id)) {
				fresh.put(id, new ArrayList<>());
			}
			fresh.get(id).add(item);
		}
		List<Object> result = new ArrayList<>();
		Set<String> replaced = new LinkedHashSet<>();
		for (Object item : previous instanceof List<?> list ? list : List.of()) {
			if (item == null) {
				continue;
			}
			String id = keyOf(item, key);
			if (!id.isEmpty() && fresh.containsKey(id)) {
				// 지난 목록에 같은 key가 두 번 있어도 이번 항목은 한 번만 넣습니다.
				if (replaced.add(id)) {
					for (Object one : fresh.get(id)) {
						result.add(marked(overlay ? overlaid(item, one) : one, mark, false));
					}
				}
			} else {
				result.add(marked(item, mark, true));
			}
		}
		for (Map.Entry<String, List<Object>> entry : fresh.entrySet()) {
			if (!replaced.contains(entry.getKey())) {
				for (Object one : entry.getValue()) {
					result.add(marked(one, mark, false));
				}
			}
		}
		for (Object one : keyless) {
			result.add(marked(one, mark, false));
		}
		return result;
	}

	/**
	 * <pre>
	 * key 값이 같은 항목 가운데 하나만 남깁니다. 같은 것을 여러 번 판정한 결과를 하나로 모을 때 씁니다.
	 *   - field 값이 order에서 앞선 항목을 고릅니다. 순서가 같으면 먼저 나온 항목입니다.
	 *   - order에 없는 값(비었거나 모르는 값)은 맨 뒤로 봅니다. 그런 항목뿐이면 그 가운데 첫 항목이 남습니다.
	 *   - 결과는 key가 처음 나온 순서입니다. key가 비어 있는 항목은 모두 남습니다.
	 * </pre>
	 *
	 * @param list  항목 목록
	 * @param key   같은 항목인지 가리는 필드(a.b처럼 안쪽도 됨)
	 * @param field 견줄 값이 있는 필드(a.b처럼 안쪽도 됨)
	 * @param order 먼저 고를 값부터 적은 순서
	 */
	public static List<Object> pickByKey(List<Object> list, String key, String field, List<String> order) {
		Map<String, Integer> places = new LinkedHashMap<>();
		List<Object> result = new ArrayList<>();
		for (Object item : list == null ? List.of() : list) {
			if (item == null) {
				continue;
			}
			String id = keyOf(item, key);
			Integer place = id.isEmpty() ? null : places.get(id);
			if (place == null) {
				if (!id.isEmpty()) {
					places.put(id, result.size());
				}
				result.add(item);
			} else if (rankOf(item, field, order) < rankOf(result.get(place), field, order)) {
				result.set(place, item);
			}
		}
		return result;
	}

	/** 항목의 field 값이 order에서 몇 번째인지. 없으면 맨 뒤 */
	private static int rankOf(Object item, String field, List<String> order) {
		Object value = get(item, field);
		int rank = isEmpty(value) ? -1 : order.indexOf(text(value));
		return rank < 0 ? order.size() : rank;
	}

	/**
	 * <pre>
	 * 순서대로 실행한 줄 기록(forEach의 saveEach: {item, result, error, success})을 key 값마다 판정 하나로 모읍니다.
	 * 줄의 답은 {done, matched, observed, dbObserved, problem}입니다.
	 * 화면에서 본 것(observed)은 evidence에, DB에서 본 것(dbObserved)은 dbEvidence에 줄 번호를 붙여 잇습니다. dbObserved가 하나도 없으면 dbEvidence를 넣지 않습니다.
	 *   FAIL     끝까지 한 줄 가운데 확인할 것과 다른 줄이 있음
	 *   PASS     모든 줄을 끝까지 했고 모두 맞음
	 *   BLOCKED  그 밖(하지 못한 줄이 있음)
	 * </pre>
	 *
	 * @param lines       줄 기록
	 * @param key         같은 항목인지 가리는 필드(예: item.behavior). 값이 쉼표로 이은 글이면 항목마다 셉니다
	 * @param omitBlocked true면 BLOCKED 항목은 빼고 돌려줍니다(다른 확인 수단에 맡길 때)
	 */
	public static List<Object> judgeLines(List<?> lines, String key, boolean omitBlocked) {
		return judgeLines(lines, key, omitBlocked, null, null);
	}

	/**
	 * <pre>
	 * judgeLines()와 같고, 준비 줄을 가릴 수 있습니다. prepareField 값이 prepareValue인 줄은 재료를 만들거나 있는지 보는 줄이라,
	 * 어긋나면(했는데 다르게 나왔으면) FAIL이 아니라 못 한 줄(BLOCKED)입니다. 확인 줄이 어긋날 때만 FAIL입니다.
	 * 인자가 없거나 줄에 그 칸이 없으면 확인 줄입니다. 확인 줄이 하나도 없는 항목은 PASS가 될 수 없습니다.
	 * expected는 확인 줄의 item.expect를 줄 번호와 함께 이은 글입니다.
	 * </pre>
	 */
	public static List<Object> judgeLines(List<?> lines, String key, boolean omitBlocked, String prepareField, String prepareValue) {
		return judgeLines(lines, key, omitBlocked, prepareField, prepareValue, false);
	}

	/**
	 * <pre>
	 * judgeLines()와 같고, quotesOnScreen이 true면 확인 줄의 item.expect에 따옴표('…', "…", ‘…’, “…”)로 적힌 문구를
	 * 그 줄의 화면 관측(result.observed)에서 찾습니다. 하나라도 없으면 matched가 true여도 그 줄은 확인하지 못한 줄(BLOCKED)입니다.
	 * 화면 밖에서 본 것(콘솔, 응답, 로그: result.otherObserved)에만 있는 문구는 화면에 표시된 것이 아니기 때문입니다.
	 * 빈칸은 견주지 않고, 문구 끝의 마침표·느낌표는 떼고 찾습니다.
	 * FAIL로 하지 않는 까닭: 문구를 다르게 옮겨 적었을 수도 있어서, 고칠 일인지는 다른 확인 수단(동작 검증)이 다시 보고 정합니다.
	 * </pre>
	 */
	public static List<Object> judgeLines(List<?> lines, String key, boolean omitBlocked, String prepareField, String prepareValue, boolean quotesOnScreen) {
		boolean prepares = prepareField != null && !prepareField.isBlank() && prepareValue != null && !prepareValue.isBlank();
		Map<String, List<Object>> groups = new LinkedHashMap<>();
		for (Object line : lines == null ? List.of() : lines) {
			String ids = line == null ? "" : keyOf(line, key);
			// 한 줄이 여러 항목을 확인하면 key에 쉼표로 적습니다. 그 줄은 항목마다 한 번씩 셉니다
			for (String one : ids.split(",")) {
				String id = one.strip();
				if (id.isEmpty()) {
					continue;
				}
				if (!groups.containsKey(id)) {
					groups.put(id, new ArrayList<>());
				}
				groups.get(id).add(line);
			}
		}
		List<Object> result = new ArrayList<>();
		for (Map.Entry<String, List<Object>> group : groups.entrySet()) {
			boolean mismatch = false;
			boolean notDone = false;
			List<String> steps = new ArrayList<>();
			List<String> evidence = new ArrayList<>();
			List<String> dbEvidence = new ArrayList<>();
			List<String> blocked = new ArrayList<>();
			List<String> expected = new ArrayList<>();
			boolean checked = false;
			for (Object line : group.getValue()) {
				String number = text(get(line, "item.line"));
				boolean done = "true".equals(text(get(line, "result.done")));
				boolean matched = "true".equals(text(get(line, "result.matched")));
				String observed = text(get(line, "result.observed"));
				String problem = text(get(line, "result.problem"));
				if (problem.isEmpty()) {
					problem = text(get(line, "error"));
				}
				String other = text(get(line, "result.otherObserved"));
				steps.add(number + "번 줄: " + text(get(line, "item.task")));
				evidence.add(number + "번 줄: " + observed + (other.isEmpty() ? "" : " [화면 밖: " + other + "]") + (problem.isEmpty() ? "" : " (" + problem + ")"));
				String dbObserved = text(get(line, "result.dbObserved"));
				if (!dbObserved.isEmpty()) {
					dbEvidence.add(number + "번 줄: " + dbObserved);
				}
				boolean preparing = prepares && text(get(line, prepareField)).strip().equals(prepareValue.strip());
				if (!preparing) {
					checked = true;
					String expect = text(get(line, "item.expect"));
					if (!expect.isEmpty()) {
						expected.add(number + "번 줄: " + expect);
					}
				}
				if (!done) {
					notDone = true;
					blocked.add(number + "번 줄: " + problem);
				} else if (!matched && preparing) {
					notDone = true;
					blocked.add(number + "번 줄: 준비가 되지 않았습니다" + (problem.isEmpty() ? (observed.isEmpty() ? "" : " - " + observed) : " - " + problem));
				} else if (!matched) {
					mismatch = true;
				} else if (quotesOnScreen && !preparing) {
					List<String> missing = quotesMissing(text(get(line, "item.expect")), observed);
					if (!missing.isEmpty()) {
						notDone = true;
						blocked.add(number + "번 줄: 확인할 문구가 화면에서 본 것에 없습니다 - " + String.join(", ", missing));
					}
				}
			}
			if (!checked) {
				notDone = true;
				blocked.add("확인하는 줄이 없어 통과라고 할 수 없습니다.");
			}
			String verdict = mismatch ? "FAIL" : (notDone ? "BLOCKED" : "PASS");
			if (omitBlocked && "BLOCKED".equals(verdict)) {
				continue;
			}
			Map<String, Object> record = new LinkedHashMap<>();
			record.put("id", group.getKey());
			record.put("task", group.getKey() + " 테스트 시나리오");
			record.put("result", verdict);
			record.put("steps", String.join("\n", steps));
			record.put("evidence", String.join("\n", evidence));
			if (!dbEvidence.isEmpty()) {
				record.put("dbEvidence", String.join("\n", dbEvidence));
			}
			record.put("expected", String.join("\n", expected));
			if ("BLOCKED".equals(verdict)) {
				record.put("blockedReason", String.join("\n", blocked));
			}
			result.add(record);
		}
		return result;
	}

	/** 따옴표로 묶은 문구(두 글자 이상)를 찾는 모양입니다. */
	private static final Pattern QUOTED = Pattern.compile("'([^'\\n]{2,}?)'|\"([^\"\\n]{2,}?)\"|\u2018([^\u2019\\n]{2,}?)\u2019|\u201C([^\u201D\\n]{2,}?)\u201D");

	/** expect의 따옴표 문구 가운데 observed에 없는 것을 돌려줍니다(빈칸은 보지 않고, 끝의 마침표·느낌표는 뗌). */
	static List<String> quotesMissing(String expect, String observed) {
		List<String> missing = new ArrayList<>();
		String seen = squeeze(observed);
		java.util.regex.Matcher matcher = QUOTED.matcher(expect == null ? "" : expect);
		while (matcher.find()) {
			String quote = null;
			for (int i = 1; i <= matcher.groupCount() && quote == null; i++) {
				quote = matcher.group(i);
			}
			String wanted = squeeze(quote).replaceAll("[.!。]+$", "");
			if (!wanted.isEmpty() && !seen.contains(wanted)) {
				missing.add(quote.strip());
			}
		}
		return missing;
	}

	/**
	 * <pre>
	 * 기대 목록(expected)의 항목 가운데 대상 목록(list)에 같은 key가 없는 것마다 기본 항목을 더해 돌려줍니다.
	 *   - 대상 목록의 항목은 그대로 앞에 두고, 빠진 항목은 기대 목록의 순서대로 뒤에 붙입니다.
	 *   - 기본 항목은 key 필드(대상 목록의 key 이름, 값은 기대 항목의 값), template(고정 필드 → 값), copy(대상필드 → 기대필드)로 만듭니다.
	 *     기대 항목에 그 필드가 없으면 copy 필드는 적지 않습니다. template과 copy가 같은 필드를 적으면 copy가 앞섭니다.
	 *   - key 값은 빈칸을 빼고 견줍니다(mergeByKey와 같음). 기대 항목의 key가 비었거나 기대 목록에 같은 key가 또 나오면 더하지 않습니다.
	 * </pre>
	 *
	 * @param list        대상 목록. 목록이 아니면 빈 목록으로 봅니다
	 * @param expected    기대 목록. 목록이 아니면 빈 목록으로 봅니다
	 * @param key         대상 항목에서 같은 항목인지 가리는 필드(a.b처럼 안쪽도 됨). 더하는 항목에는 이 이름 그대로(점 포함) 적습니다
	 * @param expectedKey 기대 항목에서 key에 해당하는 필드. 비었으면 key와 같습니다
	 * @param template    더하는 항목에 적을 고정 필드(필드 → 값). 없어도 됩니다
	 * @param copy        기대 항목에서 옮겨 올 필드(대상필드 → 기대필드). 없어도 됩니다
	 */
	public static List<Object> addMissing(Object list, Object expected, String key, String expectedKey, Map<String, Object> template, Map<String, Object> copy) {
		if (key == null || key.isBlank()) {
			throw new IllegalArgumentException("key를 적어야 합니다");
		}
		String expectedField = expectedKey == null || expectedKey.isBlank() ? key : expectedKey;
		List<Object> result = new ArrayList<>();
		Set<String> have = new LinkedHashSet<>();
		for (Object item : list instanceof List<?> items ? items : List.of()) {
			if (item == null) {
				continue;
			}
			result.add(item);
			String id = keyOf(item, key);
			if (!id.isEmpty()) {
				have.add(id);
			}
		}
		for (Object wanted : expected instanceof List<?> items ? items : List.of()) {
			String id = keyOf(wanted, expectedField);
			if (wanted == null || id.isEmpty() || !have.add(id)) {
				continue;
			}
			Map<String, Object> made = new LinkedHashMap<>();
			made.put(key, get(wanted, expectedField));
			if (template != null) {
				made.putAll(template);
			}
			if (copy != null) {
				for (Map.Entry<String, Object> entry : copy.entrySet()) {
					Object value = get(wanted, String.valueOf(entry.getValue()));
					if (value != null) {
						made.put(entry.getKey(), value);
					}
				}
			}
			made.put(key, get(wanted, expectedField));
			result.add(made);
		}
		return result;
	}

	/** 항목의 key 값을 빈칸 없이 돌려줍니다. 없으면 빈 글자입니다. */
	private static String keyOf(Object item, String key) {
		return text(get(item, key)).replaceAll("\\s+", "");
	}

	/** mark 이름이 있고 항목이 맵이면, 원래 것은 두고 표시를 더한 사본을 돌려줍니다. */
	/** 지난 항목 위에 이번 항목의 필드를 덮어쓴 사본. 둘 중 하나가 맵이 아니면 이번 항목. */
	private static Object overlaid(Object previous, Object current) {
		if (!(previous instanceof Map<?, ?> before) || !(current instanceof Map<?, ?> after)) {
			return current;
		}
		Map<Object, Object> copy = new LinkedHashMap<>(before);
		copy.putAll(after);
		return copy;
	}

	private static Object marked(Object item, String mark, boolean carried) {
		if (mark == null || mark.isBlank() || !(item instanceof Map<?, ?> map)) {
			return item;
		}
		Map<Object, Object> copy = new LinkedHashMap<>(map);
		copy.put(mark.strip(), carried);
		return copy;
	}

	/**
	 * <pre>
	 * 걸린 문장 목록을 Workflow가 쓸 값으로 만듭니다.
	 *   ok        걸린 것이 없으면 true
	 *   route     걸린 것이 없으면 ok, 있으면 problem(TOOL step이 routes로 바로 길을 나눌 때. checkDocuments·checkSources와 같은 이름)
	 *   problems  걸린 문장 목록
	 *   text      문서에 넣을 글자("문제 없음" 또는 "- 문장" 줄들)
	 *   feedback  Agent에게 다시 시킬 때 넘길 글자(걸린 것이 없으면 빈 글자. "문제 없음"을 지적 사항으로 넘기지 않으려고 따로 둡니다)
	 *   notices   알림으로만 둔 문장 목록(notice: true인 규칙. 없으면 빈 목록)
	 * </pre>
	 *
	 * @param problems 걸린 문장 목록
	 * @param notices  알림으로만 둔 문장 목록(null이면 빈 목록)
	 */
	public static Map<String, Object> checkResult(List<String> problems, List<String> notices) {
		Map<String, Object> result = checkResult(problems);
		result.put("notices", notices == null ? new ArrayList<String>() : notices);
		return result;
	}

	/**
	 * 걸린 문장 목록을 Workflow가 쓸 값으로 만듭니다(알림 없음). 모양은 checkResult(problems, notices)와 같습니다.
	 *
	 * @param problems 걸린 문장 목록
	 */
	public static Map<String, Object> checkResult(List<String> problems) {
		List<String> lines = new ArrayList<>();
		for (String problem : problems) {
			lines.add("- " + problem);
		}
		String text = problems.isEmpty() ? NO_PROBLEM : String.join("\n", lines);
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("ok", problems.isEmpty());
		result.put("route", problems.isEmpty() ? ROUTE_OK : ROUTE_PROBLEM);
		result.put("problems", problems);
		result.put("text", text);
		result.put("feedback", problems.isEmpty() ? "" : text);
		return result;
	}

	/** 목록에서 (조건에 맞는 항목의) 필드 값을 글자로 모읍니다. 필드가 목록이면 펼치고, 비어 있는 값은 뺍니다. */
	@SuppressWarnings("unchecked")
	static List<String> values(Object list, Object where, Object field) {
		List<String> result = new ArrayList<>();
		Map<String, Object> condition = where instanceof Map ? (Map<String, Object>) where : null;
		for (Object item : list instanceof List ? (List<Object>) list : List.of()) {
			if (item == null || !matches(item, condition, null, null, null)) {
				continue;
			}
			Object value = isEmpty(field) ? item : get(item, text(field));
			for (Object one : value instanceof List ? (List<Object>) value : java.util.Collections.singletonList(value)) {
				if (!isEmpty(one)) {
					result.add(text(one));
				}
			}
		}
		return result;
	}

	/** 목록에서 where에 맞는 항목만 돌려줍니다(null 항목은 뺍니다). */
	@SuppressWarnings("unchecked")
	static List<Object> items(Object list, Object where) {
		List<Object> result = new ArrayList<>();
		Map<String, Object> condition = where instanceof Map ? (Map<String, Object>) where : null;
		for (Object item : list instanceof List ? (List<Object>) list : List.of()) {
			if (item != null && matches(item, condition, null, null, null)) {
				result.add(item);
			}
		}
		return result;
	}

	/** 걸린 항목을 보일 이름입니다. label 필드 값이 있으면 그것, 없으면 "몇 번째 항목"입니다. */
	private static String labelOf(Object item, Object label, int index) {
		Object value = isEmpty(label) ? null : get(item, text(label));
		return isEmpty(value) ? (index + 1) + "번째 항목" : text(value);
	}

	/** 글 하나나 글 목록을 줄바꿈으로 이어 붙입니다. 빈 값은 빈 글자입니다. */
	private static String joinText(Object value) {
		if (value instanceof List<?> list) {
			StringBuilder joined = new StringBuilder();
			for (Object one : list) {
				if (!isEmpty(one)) {
					joined.append(text(one)).append('\n');
				}
			}
			return joined.toString();
		}
		return isEmpty(value) ? "" : text(value);
	}

	/** 빈칸(띄어쓰기, 줄바꿈)을 모두 뺍니다. 옮겨 적을 때 줄이 바뀌거나 띄어쓰기가 달라져도 같은 말로 보려는 것입니다. */
	private static String squeeze(String value) {
		return value == null ? "" : value.replaceAll("\\s+", "");
	}

	// =====================================================================================
	// 작은 도우미들
	// =====================================================================================

	/** 항목에서 필드 값을 꺼냅니다. 점으로 안쪽을 가리킬 수 있습니다(a.b). 중간이 맵이 아니면 null입니다. */
	static Object get(Object item, String field) {
		Object current = item;
		for (String name : field.strip().split("\\.")) {
			if (!(current instanceof Map)) {
				return null;
			}
			current = ((Map<?, ?>) current).get(name);
		}
		return current;
	}

	/** 값이 비어 있는지 봅니다(null, 공백뿐인 글자, 빈 목록, 빈 맵). */
	static boolean isEmpty(Object value) {
		if (value == null) {
			return true;
		}
		if (value instanceof String) {
			return ((String) value).isBlank();
		}
		if (value instanceof List) {
			return ((List<?>) value).isEmpty();
		}
		return value instanceof Map && ((Map<?, ?>) value).isEmpty();
	}

	/** 값을 글자로 바꿉니다. 글자는 그대로, 그 밖(숫자, true/false, 맵, 리스트)은 JSON 글자입니다. */
	static String text(Object value) {
		return value == null ? "" : (value instanceof String ? (String) value : JsonSchemaUtil.toText(value));
	}

}
