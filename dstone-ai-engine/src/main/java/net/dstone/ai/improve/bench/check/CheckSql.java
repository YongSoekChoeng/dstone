package net.dstone.ai.improve.bench.check;

import java.util.List;

/**
 * <pre>
 * 확인 항목이 평가 DB에 읽기 SQL을 던지는 통로입니다. 시험에서는 가짜로 바꿔 끼웁니다.
 * </pre>
 */
public interface CheckSql {

	/**
	 * @param db  항목에 적은 DB 이름(예: eval)
	 * @param sql 읽기 SQL(SELECT, WITH만 들어옵니다)
	 * @return 행 목록(각 행은 열 값 목록)
	 * @throws CheckError 실행에 실패했을 때
	 */
	List<List<Object>> query(String db, String sql);

}
