package net.dstone.ai.runtime.tool;

/**
 * <pre>
 * Tool이 실행을 마친 바로 뒤에 "무엇을 불러 무엇이 돌아왔는가"를 받아 보는 bean입니다(ToolCallGate가 부릅니다).
 *
 * 결과를 바꾸거나 막지 못하고 읽기만 합니다. 예: 테스트 서버 안에서 성공한 조작을 차례대로 적어 둡니다(tools.build.testserver.TestServerRegistry).
 * 받는 결과는 비밀값을 자리표시자로 되돌려 가린 뒤의 글이고, 인자는 LLM이 보낸 그대로(자리표시자 포함)입니다. 그래서 여기서 적어 둔 글에는 실제 비밀값이 없습니다.
 * 여기서 일어난 예외는 Tool 호출에 영향을 주지 않습니다.
 * </pre>
 */
public interface ToolCallObserver {

	/**
	 * @param toolName  실행한 Tool 이름
	 * @param toolInput Tool 인자 JSON(비밀값 자리표시자는 바꾸기 전 그대로)
	 * @param result    Tool 결과(비밀값은 가려짐). 실패면 "실패: ..."로 시작할 수 있음
	 * @param stepRef   부른 Workflow 실행과 step. Workflow 밖이면 null
	 */
	void after(String toolName, String toolInput, String result, StepRef stepRef);

}
