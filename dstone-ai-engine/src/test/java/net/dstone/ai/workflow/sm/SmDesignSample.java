package net.dstone.ai.workflow.sm;

/** <pre>sm-workflow 설계 단계 시험에서 쓰는 설계 원본(03-1.design.json)의 가장 작은 모양입니다. 모양 검사(step202)를 통과합니다.</pre> */
final class SmDesignSample {

	private SmDesignSample() {
	}

	/** 요약 한 줄이 summary인 설계 원본 */
	static String of(String summary) {
		return "{\"title\": \"목록\", \"projectId\": \"myApp\", \"sourceRoot\": \"/app/myApp\", \"summary\": [{\"id\": \"SUM-01\", \"text\": \"" + summary
			+ "\"}], \"changes\": [], \"rules\": [], \"targets\": [], \"checks\": [], \"decisions\": [], \"history\": []}";
	}

}
