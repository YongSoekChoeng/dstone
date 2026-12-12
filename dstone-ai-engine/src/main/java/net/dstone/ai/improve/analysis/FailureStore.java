package net.dstone.ai.improve.analysis;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Repository;

import net.dstone.ai.common.biz.BaseDao;

/**
 * <pre>
 * 실패 분석 기록을 읽고 쓰는 Dao입니다. SQL은 resources/sqlmap/improve/FailureDao.xml에 있습니다.
 *
 * ## 테이블정의
 *  <b>(AI_IMPROVE_CATEGORY - 분류 코드)</b>  CATEGORY_CD(KEY), NAME, FIX_KIND, DESCRIPTION
 *  <b>(AI_IMPROVE_FAILURE - 실패 분석)</b>   FAILURE_ID(KEY), RUN_ID, TASK_ID, ROUND, EXECUTION_ID, CATEGORY_CD, EVIDENCE_JSON ...
 * </pre>
 */
@Repository
public class FailureStore extends BaseDao {

	private static final String NS = "net.dstone.ai.improve.analysis.FailureStore.";

	/** 분류 코드 전부 */
	public List<Map<String, Object>> categories() {
		return this.sqlSessionCommon.selectList(NS + "selectCategories");
	}

	/** 분석 한 건을 저장합니다. 같은 평가 회차의 사람이 손대지 않은 지난 분석은 바꿉니다. */
	public void save(Map<String, Object> failure) {
		if (failure.get("runId") != null) {
			this.sqlSessionCommon.delete(NS + "deleteUnreviewed", failure);
		}
		this.sqlSessionCommon.insert(NS + "insertFailure", failure);
	}

	/** 분석 기록(새 것부터). runId가 null이면 전부 */
	public List<Map<String, Object>> failures(String runId, int limit) {
		Map<String, Object> param = new HashMap<String, Object>();
		param.put("runId", runId);
		param.put("limit", Integer.valueOf(limit));
		return this.sqlSessionCommon.selectList(NS + "selectFailures", param);
	}

}
