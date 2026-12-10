package net.dstone.ai.common.security;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * <pre>
 * 업무 쪽이 "이 실행에 누가 관련돼 있는지"를 알려 주고 싶을 때 구현하는 규칙입니다.
 * 실행 목록의 "관련자" 검색과 표시에 쓰이며, 엔진은 시작한 사람만 직접 압니다.
 * 구현한 bean이 여러 개여도 모두 합쳐서 씁니다.
 * </pre>
 */
public interface ExecutionParticipants {

	/** id나 이름에 keyword(대소문자 무시)가 들어 있는 관련자가 있는 실행 id들 */
	Set<String> executionIdsOf(String keyword);

	/** 주어진 실행들의 관련자(실행 id별, 시작한 사람은 빼고) */
	Map<String, List<ExecutionParticipant>> participantsOf(Collection<String> executionIds);

	/**
	 * 주어진 실행들이 딸린 업무 쪽 번호(실행 id별, 예: 업무 요청 번호). 실행 목록에 함께 보여 주며, 없는 실행은 빼고 돌려준다.
	 * 이 번호도 "관련자" 검색(executionIdsOf)에서 찾을 수 있게 하면 번호로 실행을 바로 찾는다.
	 */
	default Map<String, String> referencesOf(Collection<String> executionIds) {
		return new HashMap<String, String>();
	}

}
