package net.dstone.ai.workflow.sm;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/** <pre>sm-workflow 시험에서 쓰는 영향도 원본(02.impact.json)의 모양입니다. 비워 둔 원본은 모양 검사(step219)를 통과합니다.</pre> */
final class SmImpactSample {

	private SmImpactSample() {
	}

	/** 목록이 모두 빈 영향도 원본. 필요한 목록은 받은 맵에 채워 씁니다. */
	static Map<String, Object> empty() {
		Map<String, Object> impact = new LinkedHashMap<String, Object>();
		impact.put("title", "목록");
		for (String list : List.of("classification", "targets", "changes", "decisions")) {
			impact.put(list, new ArrayList<Object>());
		}
		return impact;
	}

	static Map<String, Object> classification(String id, String request, String kind, String... behaviors) {
		return map("id", id, "request", request, "behaviors", List.of(behaviors), "kind", kind, "reason", "근거");
	}

	static Map<String, Object> target(String id, String kind, String target, String file, String change, String... behaviors) {
		return map("id", id, "kind", kind, "target", target, "file", file, "behaviors", List.of(behaviors), "change", change);
	}

	static Map<String, Object> map(Object... pairs) {
		Map<String, Object> map = new LinkedHashMap<String, Object>();
		for (int i = 0; i + 1 < pairs.length; i += 2) {
			map.put(String.valueOf(pairs[i]), pairs[i + 1]);
		}
		return map;
	}

	@SuppressWarnings("unchecked")
	static Map<String, Object> parse(String text) {
		try {
			return new ObjectMapper().readValue(text, Map.class);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException(e);
		}
	}

	static String json(Object impact) {
		try {
			return new ObjectMapper().writeValueAsString(impact);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException(e);
		}
	}

}
