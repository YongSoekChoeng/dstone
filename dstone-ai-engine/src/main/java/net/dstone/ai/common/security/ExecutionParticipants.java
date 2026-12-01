package net.dstone.ai.common.security;

import java.util.Collection;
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

}
