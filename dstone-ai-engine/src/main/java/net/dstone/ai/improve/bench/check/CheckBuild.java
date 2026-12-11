package net.dstone.ai.improve.bench.check;

/**
 * <pre>
 * FRONTEND_BUILD 항목이 화면을 빌드하는 통로입니다(프로젝트 설정의 FRONTEND_DIR). 시험에서는 가짜로 바꿔 끼웁니다.
 * </pre>
 */
public interface CheckBuild {

	/**
	 * 화면을 빌드합니다.
	 *
	 * @return 빌드 결과
	 * @throws CheckError 빌드할 수 없는 상태일 때(폴더가 없음 등)
	 */
	Outcome build();

	/**
	 * @param success 성공 여부
	 * @param output  빌드 출력의 끝부분(실패 이유를 보려는 것)
	 */
	record Outcome(boolean success, String output) {
	}

}
