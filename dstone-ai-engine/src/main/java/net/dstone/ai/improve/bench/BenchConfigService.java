package net.dstone.ai.improve.bench;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.common.project.JdbcUrls;
import net.dstone.ai.common.project.ProjectStore;
import net.dstone.ai.runtime.definitionset.DefinitionSets;

/**
 * <pre>
 * 반복 평가 설정(프로젝트·과제·확인 묶음·승인 정책)을 저장하기 전에 검사하고 BenchStore에 넘깁니다.
 * 화면과 API가 틀린 값을 넣어도 DB에는 형식에 맞는 것만 들어가게 하는 자리입니다. 검사에 걸리면 IllegalArgumentException(화면에 보일 말)입니다.
 * 확인 항목의 로직은 검사하지 않습니다(형식과 필수 값만). 돌려 보는 일은 improve.bench.check.CheckEngine이 합니다.
 * </pre>
 */
@Service
public class BenchConfigService {

	private static final String ID_PATTERN = "[A-Za-z0-9_-]{1,50}";
	private static final List<String> CHECK_KINDS = List.of("HTTP", "SQL", "FRONTEND_BUILD", "MANUAL");
	private static final ObjectMapper MAPPER = new ObjectMapper();

	@Autowired
	private BenchStore store;
	@Autowired
	private ProjectStore projectStore;

	/** 엔진 자신의 DB 주소(평가 DB로 확인하지 못하게) */
	@org.springframework.beans.factory.annotation.Value("${spring.datasource.url:}")
	private String ownUrl;
	@Autowired
	private DefinitionSets definitionSets;

	/** 화면의 선택지: 프로젝트관리에 있는 프로젝트(리비전과 DB 이름 포함)와 등록된 Workflow id */
	public Map<String, Object> options() {
		List<Map<String, Object>> projects = new ArrayList<Map<String, Object>>();
		for (Map<String, Object> p : this.projectStore.list()) {
			String projectId = (String) p.get("projectId");
			Map<String, Object> detail = this.projectStore.find(projectId);
			Map<String, Object> row = new LinkedHashMap<String, Object>();
			row.put("projectId", projectId);
			row.put("projectName", p.get("projectName"));
			List<String> dbNames = new ArrayList<String>();
			if (detail != null && detail.get("dbs") instanceof List<?> dbs) {
				for (Object db : dbs) {
					dbNames.add(String.valueOf(((Map<?, ?>) db).get("dbName")));
				}
			}
			row.put("dbNames", dbNames);
			List<String> revisions = new ArrayList<String>();
			for (Map<String, Object> r : this.projectStore.revisions(projectId)) {
				if ("OK".equals(r.get("status"))) {
					revisions.add(String.valueOf(r.get("revision")));
				}
			}
			row.put("revisions", revisions);
			projects.add(row);
		}
		Map<String, Object> answer = new LinkedHashMap<String, Object>();
		answer.put("projects", projects);
		answer.put("workflows", new ArrayList<String>(new java.util.TreeSet<String>(this.definitionSets.current().workflows().keySet())));
		answer.put("checkKinds", CHECK_KINDS);
		return answer;
	}

	/**
	 * 평가 프로젝트를 저장합니다. 기준 리비전은 빌드에 성공한 것이어야 하고, 평가 DB는 프로젝트에 등록된 DB여야 합니다.
	 */
	public void saveProject(Map<String, Object> body, String by) {
		String projectId = this.required(body, "projectId", "프로젝트");
		Map<String, Object> detail = this.projectStore.find(projectId);
		if (detail == null) {
			throw new IllegalArgumentException("프로젝트관리에 없는 프로젝트입니다: " + projectId);
		}
		String revision = this.required(body, "baseRevision", "기준 리비전");
		Map<String, Object> rev = this.projectStore.revision(projectId, revision);
		if (rev == null || !"OK".equals(rev.get("status"))) {
			throw new IllegalArgumentException("기준 리비전은 빌드에 성공한 리비전이어야 합니다: " + revision);
		}
		String evalDb = this.required(body, "evalDbName", "평가 DB");
		boolean known = false;
		if (detail.get("dbs") instanceof List<?> dbs) {
			for (Object db : dbs) {
				known = known || evalDb.equals(String.valueOf(((Map<?, ?>) db).get("dbName")));
			}
		}
		if (!known) {
			throw new IllegalArgumentException("평가 DB는 프로젝트관리에 등록된 DB 이름이어야 합니다: " + evalDb);
		}
		Map<String, Object> param = new HashMap<String, Object>();
		param.put("projectId", projectId);
		param.put("baseRevision", revision);
		param.put("evalDbName", evalDb);
		param.put("resetScripts", this.required(body, "resetScripts", "초기화 스크립트"));
		param.put("overlayPattern", this.required(body, "overlayPattern", "결과 폴더 패턴"));
		param.put("deleteListPattern", this.optional(body, "deleteListPattern"));
		param.put("frontendDir", this.optional(body, "frontendDir"));
		param.put("memo", this.optional(body, "memo"));
		param.put("updatedBy", by);
		this.store.saveProject(param);
	}

	/** 평가 DB가 "평가 전용, 지워도 됨"임을 확인한 것으로 남깁니다. */
	public void confirmEvalDb(String projectId, String by) {
		Map<String, Object> project = this.store.project(projectId);
		if (project == null) {
			throw new IllegalArgumentException("평가에 등록한 프로젝트가 아닙니다: " + projectId);
		}
		String key = projectId + "." + project.get("evalDbName");
		Map<String, String> setting = this.projectStore.connections().get(key);
		if (setting == null) {
			throw new IllegalArgumentException("프로젝트관리에 등록된 DB가 아닙니다: " + key);
		}
		if (JdbcUrls.sameDatabase(setting.get("url"), this.ownUrl)) {
			throw new IllegalArgumentException("엔진 자신의 DB는 평가 DB로 쓸 수 없습니다: " + key);
		}
		// 지금 연결(주소·계정)을 함께 남긴다. 나중에 프로젝트관리에서 연결이 바뀌면 초기화가 거부된다
		this.store.confirmEvalDb(projectId, by, EvalDb.fingerprint(setting));
	}

	/** 과제를 저장합니다. Workflow는 지금 등록된 것이어야 합니다. */
	public void saveTask(Map<String, Object> body, String by) {
		String projectId = this.required(body, "projectId", "프로젝트");
		if (this.store.project(projectId) == null) {
			throw new IllegalArgumentException("평가에 등록한 프로젝트가 아닙니다: " + projectId);
		}
		String taskId = this.id(body, "taskId", "과제 ID");
		Map<String, Object> before = this.store.task(taskId);
		if (before != null && !projectId.equals(before.get("projectId"))) {
			throw new IllegalArgumentException("다른 프로젝트의 과제 ID입니다: " + taskId);
		}
		String workflowId = this.required(body, "workflowId", "Workflow");
		this.requireWorkflow(workflowId);
		Map<String, Object> param = new HashMap<String, Object>();
		param.put("taskId", taskId);
		param.put("projectId", projectId);
		param.put("workflowId", workflowId);
		param.put("title", this.required(body, "title", "제목"));
		param.put("kind", this.optional(body, "kind"));
		param.put("requestText", this.required(body, "requestText", "요청문"));
		param.put("useYn", "N".equals(body.get("useYn")) ? "N" : "Y");
		param.put("memo", this.optional(body, "memo"));
		param.put("sortOrder", this.number(body.get("sortOrder"), 0));
		param.put("updatedBy", by);
		this.store.saveTask(param);
	}

	/**
	 * 확인 묶음과 그 항목을 저장합니다(항목은 통째로 바꿉니다). 항목 형식은 종류별 필수 값만 검사합니다.
	 */
	@SuppressWarnings("unchecked")
	public void saveGroup(Map<String, Object> body) {
		String projectId = this.required(body, "projectId", "프로젝트");
		if (this.store.project(projectId) == null) {
			throw new IllegalArgumentException("평가에 등록한 프로젝트가 아닙니다: " + projectId);
		}
		String groupId = this.id(body, "groupId", "묶음 ID");
		String taskId = this.optional(body, "taskId");
		if (taskId != null) {
			Map<String, Object> task = this.store.task(taskId);
			if (task == null || !projectId.equals(task.get("projectId"))) {
				throw new IllegalArgumentException("이 프로젝트의 과제가 아닙니다: " + taskId);
			}
		}
		// 묶음 ID는 프로젝트를 넘어 하나뿐이라(키), 이미 다른 프로젝트가 쓰는 ID는 거절한다
		Map<String, Object> exists = this.groupOf(groupId);
		if (exists != null && !projectId.equals(exists.get("projectId"))) {
			throw new IllegalArgumentException("다른 프로젝트의 묶음 ID입니다: " + groupId);
		}
		List<Map<String, Object>> checks = new ArrayList<Map<String, Object>>();
		Object rawChecks = body.get("checks");
		if (rawChecks instanceof List<?> list) {
			int n = 0;
			for (Object raw : list) {
				n++;
				checks.add(this.validCheck((Map<String, Object>) raw, n));
			}
		}
		Map<String, Object> group = new HashMap<String, Object>();
		group.put("groupId", groupId);
		group.put("projectId", projectId);
		group.put("taskId", taskId);
		group.put("name", this.required(body, "name", "묶음 이름"));
		group.put("sortOrder", this.number(body.get("sortOrder"), 0));
		this.store.saveGroup(group);
		this.store.replaceChecks(groupId, checks);
	}

	/** 과제 하나가 쓰는 승인 정책 한 줄을 저장합니다. taskId가 *이면 Workflow 기본값입니다. */
	public void savePolicy(Map<String, Object> body) {
		String workflowId = this.required(body, "workflowId", "Workflow");
		this.requireWorkflow(workflowId);
		String taskId = body.get("taskId") == null || String.valueOf(body.get("taskId")).isBlank() ? "*" : String.valueOf(body.get("taskId"));
		if (!"*".equals(taskId)) {
			Map<String, Object> task = this.store.task(taskId);
			if (task == null || !workflowId.equals(task.get("workflowId"))) {
				throw new IllegalArgumentException("이 Workflow의 과제가 아닙니다: " + taskId);
			}
		}
		Map<String, Object> param = new HashMap<String, Object>();
		param.put("workflowId", workflowId);
		param.put("taskId", taskId);
		param.put("stepId", this.required(body, "stepId", "승인 step"));
		int visit = this.number(body.get("visit"), 1);
		if (visit < 0) {
			throw new IllegalArgumentException("몇 번째인지는 0(매번) 이상이어야 합니다.");
		}
		param.put("visit", Integer.valueOf(visit));
		param.put("route", this.required(body, "route", "누를 단추"));
		param.put("comment", this.optional(body, "comment"));
		param.put("actionJson", this.validAction(this.optional(body, "actionJson")));
		this.store.savePolicy(param);
	}

	/** Workflow의 엔진 자체 판정 위치를 저장합니다. 둘 다 비우면 쓰지 않는 것입니다. */
	public void saveWorkflowSetting(String workflowId, Map<String, Object> body) {
		this.requireWorkflow(workflowId);
		Map<String, Object> param = new HashMap<String, Object>();
		param.put("workflowId", workflowId);
		param.put("selfVerdictPath", this.optional(body, "selfVerdictPath"));
		param.put("selfVerdictField", this.optional(body, "selfVerdictField"));
		this.store.saveWorkflowSetting(param);
	}

	// ------------------------------------------------------------------ 검사 도우미

	private Map<String, Object> groupOf(String groupId) {
		for (Map<String, Object> p : this.store.projects()) {
			for (Map<String, Object> g : this.store.groups((String) p.get("projectId"))) {
				if (groupId.equals(g.get("groupId"))) {
					return g;
				}
			}
		}
		return null;
	}

	private Map<String, Object> validCheck(Map<String, Object> raw, int n) {
		String where = "항목 " + n + ": ";
		String kind = raw.get("kind") == null ? "" : String.valueOf(raw.get("kind"));
		if (!CHECK_KINDS.contains(kind)) {
			throw new IllegalArgumentException(where + "종류는 " + CHECK_KINDS + " 중 하나입니다.");
		}
		String name = raw.get("name") == null ? "" : String.valueOf(raw.get("name")).trim();
		if (name.isEmpty()) {
			throw new IllegalArgumentException(where + "이름을 넣으세요.");
		}
		String specJson = raw.get("specJson") == null ? "{}" : String.valueOf(raw.get("specJson"));
		JsonNode spec;
		try {
			spec = MAPPER.readTree(specJson);
		} catch (Exception e) {
			throw new IllegalArgumentException(where + "내용이 올바른 JSON이 아닙니다 - " + e.getMessage());
		}
		if (spec == null || !spec.isObject()) {
			throw new IllegalArgumentException(where + "내용은 JSON 객체여야 합니다.");
		}
		if ("HTTP".equals(kind) && !spec.hasNonNull("path")) {
			throw new IllegalArgumentException(where + "HTTP 항목에는 path가 필요합니다.");
		}
		if ("SQL".equals(kind) && !spec.hasNonNull("sql")) {
			throw new IllegalArgumentException(where + "SQL 항목에는 sql이 필요합니다.");
		}
		if ("MANUAL".equals(kind) && !spec.hasNonNull("guide")) {
			throw new IllegalArgumentException(where + "사람 확인 항목에는 guide(무엇을 확인하는지)가 필요합니다.");
		}
		Map<String, Object> check = new HashMap<String, Object>();
		check.put("kind", kind);
		check.put("name", name);
		check.put("specJson", specJson);
		return check;
	}

	/** 결정 전에 할 일(ACTION_JSON)이 있으면 형식을 검사합니다. 비었으면 null. */
	private String validAction(String actionJson) {
		if (actionJson == null) {
			return null;
		}
		JsonNode action;
		try {
			action = MAPPER.readTree(actionJson);
		} catch (Exception e) {
			throw new IllegalArgumentException("결정 전에 할 일이 올바른 JSON이 아닙니다 - " + e.getMessage());
		}
		if (action == null || !action.isObject() || !"APPLY_SQL_FROM_FILES".equals(action.path("type").asText())) {
			throw new IllegalArgumentException("결정 전에 할 일은 type이 APPLY_SQL_FROM_FILES인 JSON이어야 합니다.");
		}
		for (String key : new String[] { "files", "block", "db" }) {
			if (!action.hasNonNull(key)) {
				throw new IllegalArgumentException("결정 전에 할 일에 " + key + "이(가) 없습니다.");
			}
		}
		return actionJson;
	}

	private void requireWorkflow(String workflowId) {
		if (!this.definitionSets.current().workflows().containsKey(workflowId)) {
			throw new IllegalArgumentException("등록된 Workflow가 아닙니다: " + workflowId);
		}
	}

	private String id(Map<String, Object> body, String key, String label) {
		String value = this.required(body, key, label);
		if (!value.matches(ID_PATTERN)) {
			throw new IllegalArgumentException(label + "는 영문·숫자·_- 로 50자 이내입니다: " + value);
		}
		return value;
	}

	private String required(Map<String, Object> body, String key, String label) {
		String value = this.optional(body, key);
		if (value == null) {
			throw new IllegalArgumentException(label + "을(를) 넣으세요.");
		}
		return value;
	}

	private String optional(Map<String, Object> body, String key) {
		Object value = body.get(key);
		if (value == null) {
			return null;
		}
		String text = String.valueOf(value).trim();
		return text.isEmpty() ? null : text;
	}

	private Integer number(Object value, int fallback) {
		if (value instanceof Number n) {
			return Integer.valueOf(n.intValue());
		}
		try {
			return value == null || String.valueOf(value).isBlank() ? Integer.valueOf(fallback) : Integer.valueOf(String.valueOf(value).trim());
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException("숫자를 넣으세요: " + value);
		}
	}

}
