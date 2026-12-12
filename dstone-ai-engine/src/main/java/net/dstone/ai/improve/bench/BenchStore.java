package net.dstone.ai.improve.bench;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Repository;

import net.dstone.ai.common.biz.BaseDao;
import net.dstone.ai.improve.bench.check.CheckItem;
import net.dstone.ai.improve.bench.check.CheckResult;

/**
 * <pre>
 * 반복 평가의 설정(프로젝트·과제·확인 묶음·승인 정책)과 확인 결과를 읽고 쓰는 Dao입니다.
 * SQL은 resources/sqlmap/improve/BenchDao.xml에 있습니다. 평가 실행 기록(AI_BENCH_RUN*)은 BenchRunner를 만들 때 더합니다.
 *
 * ## 테이블정의
 *  <b>(AI_BENCH_PROJECT - 평가 프로젝트 설정)</b>      PROJECT_ID(KEY), BASE_REVISION, EVAL_DB_NAME, EVAL_DB_CONFIRMED_BY/AT, RESET_SCRIPTS, OVERLAY_PATTERN ...
 *  <b>(AI_BENCH_TASK - 과제)</b>                       TASK_ID(KEY), PROJECT_ID, WORKFLOW_ID, TITLE, REQUEST_TEXT ...
 *  <b>(AI_BENCH_CHECK_GROUP / AI_BENCH_CHECK)</b>      GROUP_ID(KEY), TASK_ID(없으면 회귀 묶음) / GROUP_ID+SEQ(KEY), KIND, SPEC_JSON
 *  <b>(AI_BENCH_POLICY - 승인 정책)</b>                WORKFLOW_ID+TASK_ID+STEP_ID+VISIT(KEY), ROUTE, ACTION_JSON
 *  <b>(AI_BENCH_WORKFLOW - Workflow별 평가 설정)</b>   WORKFLOW_ID(KEY), SELF_VERDICT_PATH, SELF_VERDICT_FIELD
 *  <b>(AI_BENCH_CHECK_RESULT - 확인 결과)</b>          RUN_ID+TASK_ID+ROUND+GROUP_ID+SEQ(KEY), RESULT, ACTUAL
 * </pre>
 */
@Repository
public class BenchStore extends BaseDao {

	private static final String NS = "net.dstone.ai.improve.bench.BenchStore.";

	// ------------------------------------------------------------------ 프로젝트

	/** 평가에 등록한 프로젝트들 */
	public List<Map<String, Object>> projects() {
		return this.sqlSessionCommon.selectList(NS + "selectProjects");
	}

	/** 평가 프로젝트 하나(없으면 null) */
	public Map<String, Object> project(String projectId) {
		return this.sqlSessionCommon.selectOne(NS + "selectProject", projectId);
	}

	/**
	 * <pre>
	 * 평가 프로젝트를 저장합니다. 이미 있으면 고칩니다.
	 * 평가 DB 이름을 바꾸면 "평가 전용" 확인이 지워집니다. 다른 DB를 지우기 전에 다시 확인받으려는 것입니다.
	 * </pre>
	 */
	public void saveProject(Map<String, Object> project) {
		this.sqlSessionCommon.insert(NS + "upsertProject", project);
	}

	/**
	 * 평가 DB가 "평가 전용, 지워도 됨"임을 관리자가 확인했다고 남깁니다.
	 *
	 * @param projectId   프로젝트 ID
	 * @param confirmedBy 확인한 관리자
	 * @param confirmedUrl 확인할 때의 연결 지문(EvalDb.fingerprint). 연결이 바뀌면 초기화를 거부할 때 씁니다
	 */
	public void confirmEvalDb(String projectId, String confirmedBy, String confirmedUrl) {
		Map<String, Object> param = new HashMap<String, Object>();
		param.put("projectId", projectId);
		param.put("confirmedBy", confirmedBy);
		param.put("confirmedUrl", confirmedUrl);
		this.sqlSessionCommon.update(NS + "confirmEvalDb", param);
	}

	/** 평가 프로젝트를 지웁니다(과제·묶음·항목도 함께 지워집니다). */
	public void deleteProject(String projectId) {
		this.sqlSessionCommon.delete(NS + "deleteProject", projectId);
	}

	// ------------------------------------------------------------------ 과제

	public List<Map<String, Object>> tasks(String projectId) {
		return this.sqlSessionCommon.selectList(NS + "selectTasks", projectId);
	}

	public Map<String, Object> task(String taskId) {
		return this.sqlSessionCommon.selectOne(NS + "selectTask", taskId);
	}

	public void saveTask(Map<String, Object> task) {
		this.sqlSessionCommon.insert(NS + "upsertTask", task);
	}

	public void deleteTask(String taskId) {
		this.sqlSessionCommon.delete(NS + "deleteTask", taskId);
	}

	// ------------------------------------------------------------------ 확인 묶음·항목

	/** 프로젝트의 모든 묶음(회귀 묶음이 먼저) */
	public List<Map<String, Object>> groups(String projectId) {
		return this.sqlSessionCommon.selectList(NS + "selectGroups", projectId);
	}

	/**
	 * 한 과제를 채점할 때 돌 묶음들입니다. 프로젝트의 회귀 묶음이 먼저, 그다음 이 과제의 묶음입니다.
	 *
	 * @param projectId 프로젝트 ID
	 * @param taskId    과제 ID
	 */
	public List<Map<String, Object>> groupsFor(String projectId, String taskId) {
		Map<String, Object> param = new HashMap<String, Object>();
		param.put("projectId", projectId);
		param.put("taskId", taskId);
		return this.sqlSessionCommon.selectList(NS + "selectGroupsFor", param);
	}

	public void saveGroup(Map<String, Object> group) {
		this.sqlSessionCommon.insert(NS + "upsertGroup", group);
	}

	/** 묶음을 지웁니다(항목도 함께 지워집니다). */
	public void deleteGroup(String groupId) {
		this.sqlSessionCommon.delete(NS + "deleteGroup", groupId);
	}

	/** 묶음의 항목들(순서대로, 화면 편집용 Map) */
	public List<Map<String, Object>> checks(String groupId) {
		return this.sqlSessionCommon.selectList(NS + "selectChecks", groupId);
	}

	/** 묶음의 항목들(순서대로, 해석기가 바로 돌릴 수 있는 형태) */
	public List<CheckItem> checkItems(String groupId) {
		List<CheckItem> items = new ArrayList<CheckItem>();
		for (Map<String, Object> row : this.checks(groupId)) {
			items.add(new CheckItem(((Number) row.get("seq")).intValue(), (String) row.get("kind"), (String) row.get("name"), (String) row.get("specJson")));
		}
		return items;
	}

	/**
	 * 묶음의 항목을 통째로 바꿉니다(지우고 순서대로 다시 넣습니다). 순번은 1부터 다시 매깁니다.
	 *
	 * @param groupId 묶음 ID
	 * @param checks  새 항목들. 각 항목은 kind, name, specJson을 가진 Map
	 */
	public void replaceChecks(String groupId, List<Map<String, Object>> checks) {
		this.sqlSessionCommon.delete(NS + "deleteChecks", groupId);
		int seq = 1;
		for (Map<String, Object> check : checks) {
			Map<String, Object> param = new HashMap<String, Object>(check);
			param.put("groupId", groupId);
			param.put("seq", Integer.valueOf(seq++));
			this.sqlSessionCommon.insert(NS + "insertCheck", param);
		}
	}

	// ------------------------------------------------------------------ 승인 정책·Workflow 설정

	/** Workflow의 승인 정책 전부(기본값 '*'와 과제별 덮어쓰기) */
	public List<Map<String, Object>> policies(String workflowId) {
		return this.sqlSessionCommon.selectList(NS + "selectPolicies", workflowId);
	}

	public void savePolicy(Map<String, Object> policy) {
		this.sqlSessionCommon.insert(NS + "upsertPolicy", policy);
	}

	public void deletePolicy(String workflowId, String taskId, String stepId, int visit) {
		Map<String, Object> param = new HashMap<String, Object>();
		param.put("workflowId", workflowId);
		param.put("taskId", taskId);
		param.put("stepId", stepId);
		param.put("visit", Integer.valueOf(visit));
		this.sqlSessionCommon.delete(NS + "deletePolicy", param);
	}

	public Map<String, Object> workflowSetting(String workflowId) {
		return this.sqlSessionCommon.selectOne(NS + "selectWorkflowSetting", workflowId);
	}

	public void saveWorkflowSetting(Map<String, Object> setting) {
		this.sqlSessionCommon.insert(NS + "upsertWorkflowSetting", setting);
	}

	// ------------------------------------------------------------------ 확인 결과

	/**
	 * 한 묶음의 결과를 저장합니다. 같은 자리의 옛 결과는 덮어씁니다.
	 *
	 * @param runId   평가 실행 ID
	 * @param taskId  과제 ID
	 * @param round   회차
	 * @param groupId 묶음 ID
	 * @param results 해석기가 낸 결과들
	 */
	public void saveResults(String runId, String taskId, int round, String groupId, List<CheckResult> results) {
		for (CheckResult r : results) {
			Map<String, Object> param = new HashMap<String, Object>();
			param.put("runId", runId);
			param.put("taskId", taskId);
			param.put("round", Integer.valueOf(round));
			param.put("groupId", groupId);
			param.put("seq", Integer.valueOf(r.seq()));
			param.put("result", r.result());
			param.put("actual", r.actual());
			param.put("message", r.message());
			this.sqlSessionCommon.insert(NS + "upsertCheckResult", param);
		}
	}

	/**
	 * 사람이 확인한 항목의 결과를 PASS 또는 FAIL로 정합니다. 사람이 보는 항목(MANUAL_PENDING)이거나 이미 사람이 판정한 항목만 바뀝니다.
	 *
	 * @return 바뀌었으면 true
	 */
	public boolean judgeResult(String runId, String taskId, int round, String groupId, int seq, String result, String judgedBy, String message) {
		Map<String, Object> param = new HashMap<String, Object>();
		param.put("runId", runId);
		param.put("taskId", taskId);
		param.put("round", Integer.valueOf(round));
		param.put("groupId", groupId);
		param.put("seq", Integer.valueOf(seq));
		param.put("result", result);
		param.put("judgedBy", judgedBy);
		param.put("message", message);
		return this.sqlSessionCommon.update(NS + "judgeCheckResult", param) > 0;
	}

	/**
	 * 평가 한 번의 확인 결과를 읽습니다.
	 *
	 * @param runId  평가 실행 ID
	 * @param taskId 과제 ID(null이면 전부)
	 */
	public List<Map<String, Object>> results(String runId, String taskId) {
		Map<String, Object> param = new HashMap<String, Object>();
		param.put("runId", runId);
		param.put("taskId", taskId);
		return this.sqlSessionCommon.selectList(NS + "selectCheckResults", param);
	}

	/** 한 회차의 확인 결과를 지웁니다(다시 채점하기 전에). */
	public void clearResults(String runId, String taskId, int round) {
		Map<String, Object> param = new HashMap<String, Object>();
		param.put("runId", runId);
		param.put("taskId", taskId);
		param.put("round", Integer.valueOf(round));
		this.sqlSessionCommon.delete(NS + "deleteCheckResults", param);
	}

}
