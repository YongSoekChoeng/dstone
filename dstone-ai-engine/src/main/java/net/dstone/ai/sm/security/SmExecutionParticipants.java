package net.dstone.ai.sm.security;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import net.dstone.ai.common.security.ExecutionParticipant;
import net.dstone.ai.common.security.ExecutionParticipants;
import net.dstone.ai.sm.common.SmStore;

/**
 * <pre>
 * 업무 요청에 딸린 실행의 관련자입니다. 요청의 현업, 전산 담당자, 설계자, 개발자가 모두 관련자입니다.
 * 실행을 시작한 사람은 엔진이 따로 보여 주므로 여기서는 뺍니다. 실행이 딸린 요청 번호(REQ-…)도 알려 주고, 그 번호로도 찾을 수 있습니다.
 * </pre>
 */
@Component
public class SmExecutionParticipants implements ExecutionParticipants {

	@Autowired
	private SmStore store;

	@Override
	public Set<String> executionIdsOf(String keyword) {
		Set<String> ids = new LinkedHashSet<String>();
		List<Map<String, Object>> rows = this.store.list("selectRunIdsByParticipant", SmStore.params("keyword", keyword));
		for (Map<String, Object> row : rows) {
			ids.add(String.valueOf(row.get("executionId")));
		}
		return ids;
	}

	@Override
	public Map<String, List<ExecutionParticipant>> participantsOf(Collection<String> executionIds) {
		Map<String, List<ExecutionParticipant>> result = new HashMap<String, List<ExecutionParticipant>>();
		if (executionIds.isEmpty()) {
			return result;
		}
		List<Map<String, Object>> rows = this.store.list("selectRunParticipants", SmStore.params("executionIds", new ArrayList<String>(executionIds)));
		for (Map<String, Object> row : rows) {
			List<ExecutionParticipant> list = new ArrayList<ExecutionParticipant>();
			this.add(list, "현업", row.get("requesterId"), row.get("requesterName"));
			this.add(list, "전산", row.get("opsId"), row.get("opsName"));
			this.add(list, "설계", row.get("architectId"), row.get("architectName"));
			this.add(list, "개발", row.get("developerId"), row.get("developerName"));
			result.put(String.valueOf(row.get("executionId")), list);
		}
		return result;
	}

	@Override
	public Map<String, String> referencesOf(Collection<String> executionIds) {
		Map<String, String> result = new HashMap<String, String>();
		if (executionIds.isEmpty()) {
			return result;
		}
		List<Map<String, Object>> rows = this.store.list("selectRunReferences", SmStore.params("executionIds", new ArrayList<String>(executionIds)));
		for (Map<String, Object> row : rows) {
			result.put(String.valueOf(row.get("executionId")), String.valueOf(row.get("requestId")));
		}
		return result;
	}

	private void add(List<ExecutionParticipant> list, String role, Object id, Object name) {
		if (id != null && !String.valueOf(id).isEmpty()) {
			list.add(new ExecutionParticipant(role, String.valueOf(id), name == null ? null : String.valueOf(name)));
		}
	}

}
