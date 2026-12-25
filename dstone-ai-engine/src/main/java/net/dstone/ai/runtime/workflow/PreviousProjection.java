package net.dstone.ai.runtime.workflow;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <pre>
 * forEach(sequential) 반복이 ${previous}로 읽는 앞 결과에서, 적어 준 칸만 남깁니다(step의 previousFields).
 * 앞 결과를 통째로 넘기면 반복이 뒤로 갈수록 입력이 길어져서, 뒤 반복이 정말 쓰는 것만 남기려는 것입니다.
 *
 * 칸은 점으로 안쪽을 가리킵니다(rows.id). 중간이 목록이면 항목마다 같은 규칙을 적용합니다. 없는 칸은 만들지 않습니다.
 * </pre>
 */
final class PreviousProjection {

	private PreviousProjection() {
	}

	/**
	 * @param outputs 앞 반복들의 결과
	 * @param fields  남길 칸. 비었으면 결과를 그대로 돌려줍니다
	 */
	static List<Object> keep(List<Object> outputs, List<String> fields) {
		List<Object> result = new ArrayList<Object>();
		if (fields == null || fields.isEmpty()) {
			result.addAll(outputs);
			return result;
		}
		List<String[]> paths = new ArrayList<String[]>();
		for (String field : fields) {
			paths.add(field.strip().split("\\."));
		}
		for (Object output : outputs) {
			result.add(project(output, paths, 0));
		}
		return result;
	}

	private static Object project(Object value, List<String[]> paths, int depth) {
		if (value instanceof List<?> list) {
			List<Object> items = new ArrayList<Object>();
			for (Object item : list) {
				items.add(project(item, paths, depth));
			}
			return items;
		}
		if (!(value instanceof Map<?, ?> map)) {
			return value;
		}
		Map<String, Object> kept = new LinkedHashMap<String, Object>();
		for (Map.Entry<?, ?> entry : map.entrySet()) {
			String name = String.valueOf(entry.getKey());
			List<String[]> deeper = new ArrayList<String[]>();
			boolean whole = false;
			for (String[] path : paths) {
				if (path.length <= depth || !path[depth].equals(name)) {
					continue;
				}
				if (path.length == depth + 1) {
					whole = true;
				} else {
					deeper.add(path);
				}
			}
			if (whole) {
				kept.put(name, entry.getValue());
			} else if (!deeper.isEmpty()) {
				kept.put(name, project(entry.getValue(), deeper, depth + 1));
			}
		}
		return kept;
	}

}
