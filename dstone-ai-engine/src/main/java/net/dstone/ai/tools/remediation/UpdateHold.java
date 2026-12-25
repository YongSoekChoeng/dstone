package net.dstone.ai.tools.remediation;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * <pre>
 * 사람의 확인이 필요해 올리지 않고 미뤄 둘 묶음을 고릅니다.
 *
 *   openDecision   결정 목록에 그 묶음의 답하지 않은 항목(열림)이 있음
 *   holdWhere의 필드 이름
 *                  묶음이 holdWhere 조건에 맞고, 그 묶음에 확정한 항목(답함, 기본안, 기록)이 없음
 * </pre>
 */
final class UpdateHold {

	static final String OPEN_DECISION = "openDecision";

	private static final String OPEN = "열림";

	private UpdateHold() {
	}

	/** 미뤄 둘 묶음의 id → 이유. decisionsFile이 없으면 결정이 하나도 없는 것으로 봅니다. */
	static Map<String, String> reasons(List<Map<String, Object>> groups, Map<String, Object> holdWhere, File decisionsFile)
			throws IOException {
		List<Map<String, Object>> decisions = new ArrayList<Map<String, Object>>();
		if (decisionsFile != null && decisionsFile.isFile()) {
			decisions = new ObjectMapper().readValue(decisionsFile, new TypeReference<List<Map<String, Object>>>() {
			});
		}
		List<Map<String, Object>> marked = holdWhere == null || holdWhere.isEmpty() ? new ArrayList<Map<String, Object>>()
				: GroupDocument.select(groups, holdWhere);
		Map<String, String> reasons = new LinkedHashMap<String, String>();
		for (Map<String, Object> group : groups) {
			String id = String.valueOf(group.get("id"));
			boolean open = false;
			boolean confirmed = false;
			for (Map<String, Object> decision : decisions) {
				if (id.equals(decision.get("about"))) {
					if (OPEN.equals(decision.get("status"))) {
						open = true;
					} else {
						confirmed = true;
					}
				}
			}
			if (open) {
				reasons.put(id, OPEN_DECISION);
			} else if (!confirmed && marked.contains(group)) {
				reasons.put(id, String.join(",", holdWhere.keySet()));
			}
		}
		return reasons;
	}

}
