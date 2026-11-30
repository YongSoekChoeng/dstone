package net.dstone.ai.sm.common;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Repository;

import net.dstone.ai.common.biz.BaseDao;

/**
 * <pre>
 * SM 업무 요청 테이블(AI_SM_*)의 저장과 조회를 맡습니다. SQL은 resources/sqlmap/sm/SmDao.xml에 있습니다.
 * </pre>
 */
@Repository
public class SmStore extends BaseDao {

	private static final String NS = "net.dstone.ai.sm.common.SmStore.";

	/** 값 이름과 값을 번갈아 받아 SQL에 넘길 맵을 만듭니다. */
	public static Map<String, Object> params(Object... pairs) {
		Map<String, Object> param = new HashMap<String, Object>();
		for (int i = 0; i < pairs.length; i += 2) {
			param.put((String) pairs[i], pairs[i + 1]);
		}
		return param;
	}

	public Map<String, Object> one(String id, Map<String, Object> param) {
		return this.sqlSessionCommon.selectOne(NS + id, param);
	}

	public List<Map<String, Object>> list(String id, Map<String, Object> param) {
		return this.sqlSessionCommon.selectList(NS + id, param);
	}

	public String text(String id, Map<String, Object> param) {
		return this.sqlSessionCommon.selectOne(NS + id, param);
	}

	/** insert, update, delete를 실행하고 바뀐 행 수를 돌려줍니다. */
	public int write(String id, Map<String, Object> param) {
		return this.sqlSessionCommon.update(NS + id, param);
	}

}
