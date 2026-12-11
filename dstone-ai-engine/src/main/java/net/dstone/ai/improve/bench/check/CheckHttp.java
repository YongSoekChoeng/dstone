package net.dstone.ai.improve.bench.check;

import java.util.Map;

/**
 * <pre>
 * 확인 항목이 테스트 서버를 부르는 통로입니다. 묶음마다 하나를 만들어(쿠키 저장소를 따로 갖게) 씁니다.
 * 시험에서는 가짜로 바꿔 끼웁니다.
 * </pre>
 */
public interface CheckHttp {

	/**
	 * @param method  GET, POST, PUT, DELETE ...
	 * @param path    서버 주소 뒤의 경로(예: /api/cst/persons)
	 * @param headers 추가 헤더(없으면 빈 맵)
	 * @param body    보낼 글자(없으면 null). JSON이면 Content-Type을 application/json으로 보냅니다.
	 * @return 응답
	 * @throws CheckError 통신에 실패했을 때
	 */
	Response call(String method, String path, Map<String, String> headers, String body);

	/**
	 * @param status 응답 상태 코드
	 * @param body   응답 본문(글자)
	 */
	record Response(int status, String body) {
	}

}
