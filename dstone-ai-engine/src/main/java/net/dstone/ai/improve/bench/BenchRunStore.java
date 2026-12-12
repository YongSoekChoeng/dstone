package net.dstone.ai.improve.bench;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Repository;

import net.dstone.ai.common.biz.BaseDao;

/**
 * <pre>
 * 반복 평가 실행 기록(평가 실행 한 번, 과제 x 회차 한 건)을 읽고 쓰는 Dao입니다.
 * SQL은 resources/sqlmap/improve/BenchRunDao.xml에 있습니다. 상태 전이는 조건부 UPDATE로만 합니다(다른 곳이 먼저 바꿨으면 false).
 *
 * ## 테이블정의
 *  <b>(AI_BENCH_RUN - 평가 실행)</b>            RUN_ID(KEY), PURPOSE, DEFINITION_SET_ID, REPEAT_COUNT, TOKEN_LIMIT, STATUS ...
 *  <b>(AI_BENCH_RUN_TASK - 과제 x 회차)</b>      RUN_ID+TASK_ID+ROUND(KEY), EXECUTION_ID, STATUS, MESSAGE, 토큰·시간, APPLIED_SQL ...
 * </pre>
 */
@Repository
public class BenchRunStore extends BaseDao {

	private static final String NS = "net.dstone.ai.improve.bench.BenchRunStore.";

	/**
	 * 평가 실행을 하나 만듭니다.
	 *
	 * @param run runId, purpose, label, definitionSetId, engineBuild, repeatCount, tokenLimit, candidateId, learningItemId, status, createdBy
	 */
	public void insertRun(Map<String, Object> run) {
		this.sqlSessionCommon.insert(NS + "insertRun", run);
	}

	public Map<String, Object> run(String runId) {
		return this.sqlSessionCommon.selectOne(NS + "selectRun", runId);
	}

	/** 최근 평가 실행들(새 것부터) */
	public List<Map<String, Object>> runs(int limit) {
		return this.sqlSessionCommon.selectList(NS + "selectRuns", Integer.valueOf(limit));
	}

	public List<Map<String, Object>> runsByStatus(String status) {
		return this.sqlSessionCommon.selectList(NS + "selectRunsByStatus", status);
	}

	/**
	 * 평가 실행의 상태를 from에서 to로 바꿉니다.
	 *
	 * @return 바뀌었으면 true, 지금 상태가 from이 아니라서 바꾸지 못했으면 false
	 */
	public boolean transition(String runId, String from, String to, String reason) {
		Map<String, Object> param = new HashMap<String, Object>();
		param.put("runId", runId);
		param.put("from", from);
		param.put("to", to);
		param.put("reason", reason);
		return this.sqlSessionCommon.update(NS + "updateRunStatus", param) > 0;
	}

	/** 이 엔진이 맡은 평가들에 살아 있다고 남깁니다(30초마다). */
	public void touch(java.util.Collection<String> runIds) {
		if (runIds == null || runIds.isEmpty()) {
			return;
		}
		Map<String, Object> param = new HashMap<String, Object>();
		param.put("runIds", new java.util.ArrayList<String>(runIds));
		this.sqlSessionCommon.update(NS + "touchRuns", param);
	}

	/** 맡은 엔진이 minutes분 넘게 소식이 없는 대기·도는 평가 */
	public List<Map<String, Object>> staleRuns(int minutes) {
		return this.sqlSessionCommon.selectList(NS + "selectStaleRuns", Integer.valueOf(minutes));
	}

	/** 과제 x 회차 칸을 만들거나 상태를 덮어씁니다. */
	public void putRunTask(String runId, String taskId, int round, String status, String message) {
		Map<String, Object> param = new HashMap<String, Object>();
		param.put("runId", runId);
		param.put("taskId", taskId);
		param.put("round", Integer.valueOf(round));
		param.put("status", status);
		param.put("message", message);
		this.sqlSessionCommon.insert(NS + "upsertRunTask", param);
	}

	/**
	 * 회차 기록을 고칩니다. changes에 넣은 키만 바뀝니다(status, message, executionId, workflowStatus, selfPass, selfFail, selfBlocked,
	 * promptTokens, completionTokens, elapsedMs, appliedSql).
	 */
	public void updateRunTask(String runId, String taskId, int round, Map<String, Object> changes) {
		Map<String, Object> param = new HashMap<String, Object>(changes);
		param.put("runId", runId);
		param.put("taskId", taskId);
		param.put("round", Integer.valueOf(round));
		this.sqlSessionCommon.update(NS + "updateRunTask", param);
	}

	public List<Map<String, Object>> runTasks(String runId) {
		return this.sqlSessionCommon.selectList(NS + "selectRunTasks", runId);
	}

	/** 이 평가에서 지금까지 쓴 토큰(입력 + 출력) 합계 */
	public long tokenTotal(String runId) {
		Long total = this.sqlSessionCommon.selectOne(NS + "selectTokenTotal", runId);
		return total == null ? 0L : total.longValue();
	}

	/** 엔진이 다시 뜰 때 돌던 회차를 중단(ERROR)으로 바꿉니다. */
	public void interruptRunTasks(String runId) {
		this.sqlSessionCommon.update(NS + "interruptRunTasks", runId);
	}

}
