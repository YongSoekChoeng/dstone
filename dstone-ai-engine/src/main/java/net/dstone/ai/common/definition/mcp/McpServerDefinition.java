package net.dstone.ai.common.definition.mcp;

import java.util.List;

import net.dstone.ai.common.consts.McpIsolation;
import net.dstone.ai.common.consts.McpTransport;

/**
 * <pre>
 * 외부 MCP(Model Context Protocol) 서버 하나를 어떻게 연결할지 정의하는 클래스입니다. conf/definitions/mcp/**.yml
 * 파일 하나가 이 클래스의 값으로 채워집니다.
 *
 * 엔진이 기동할 때 common.config.ConfigMcp가 이 정의를 보고 실제로 MCP 서버에 접속하고, 그 서버가 제공하는
 * Tool들을 가져와서 common.config.ConfigTool이 관리하는 Tool 목록(ToolCallbackProvider)에 합쳐 넣습니다.
 * 한 번 합쳐지고 나면, 이 서버에서 온 Tool인지 우리 코드에서 직접 만든(@AiTool) Tool인지는 구분되지 않고
 * 똑같은 방식으로 쓸 수 있습니다 - AGENT step에서 LLM이 스스로 골라 부르거나, TOOL step에서 이름으로
 * 직접 지정해서 부를 수 있습니다.
 *
 * caller(호출 주체, tenant)별로 이 서버의 Tool을 쓸 수 있는지 없는지를 정하는 규칙은 이 클래스에는
 * 없습니다. 다른 모든 Tool과 완전히 똑같은 방식으로, common.config.ConfigTool의 설정값
 * dstone.ai.tool.allowed-by-caller(Tool 이름을 기준으로 한 화이트리스트)로 정해집니다. Workflow나
 * Agent는 "id로 찾을 때마다 caller를 검사"하는 방식이지만, MCP 서버는 "엔진이 켜질 때 한 번 접속해서
 * Tool 목록에 합류시켜 두는" 방식이라, 서버마다 별도의 caller 규칙을 두지 않고 화이트리스트 하나로
 * 통일해서 관리합니다.
 * </pre>
 *
 * @param id           이 MCP 서버를 가리키는 이름입니다(로그에 남기거나 구분할 때 씁니다)
 * @param transport    이 서버에 어떤 방식으로 접속할지를 정합니다(STDIO 또는 SSE)
 * @param command      transport가 STDIO일 때, 그 서버를 실행할 명령어입니다
 * @param args         transport가 STDIO일 때, command에 함께 넘길 인자 목록입니다
 * @param url          transport가 SSE일 때, 접속할 서버의 URL입니다
 * @param allowedTools 이 서버가 제공하는 여러 Tool 중에서 실제로 가져다 쓸 Tool의 이름 목록입니다.
 *                     비워두면 이 서버가 제공하는 Tool을 전부 가져옵니다
 * @param repeatableTools 같은 인자로 연달아 불러 같은 결과가 나와도 정상인 Tool(기다리는 용도)의 이름 목록입니다.
 *                     "반복 호출" 감지(runtime.agent.RepeatCallGuardCallback)에서 빠집니다. 비워두면 모든 Tool을 셉니다
 * @param isolation       접속을 누가 함께 쓰는지입니다. 비우면 SHARED(엔진 전체가 하나). EXECUTION이면 Workflow 실행마다 따로 접속하고,
 *                     실행이 루프를 벗어나면(끝남, 실패, 승인 대기, 일시정지) 닫습니다. Workflow 밖(채팅)의 호출은 함께 쓰는 접속으로 갑니다
 * @param requestTimeoutSeconds 이 서버에 요청 하나를 보내고 답을 기다리는 시간(초)입니다. 비워두면 MCP 라이브러리 기본값(20초)이고,
 *                     화면을 기다리는 브라우저처럼 오래 걸리는 Tool이 있는 서버는 늘려 둡니다
 * @param workingDir      transport가 STDIO일 때 서버 프로세스를 띄울 작업 폴더입니다(없으면 만듭니다). 비워두면 엔진의 작업 폴더를 물려받습니다.
 *                     상대 경로로 파일을 저장하는 서버가 엔진 폴더에 파일을 남기지 않게 할 때 씁니다
 * @param inlineFileLinks Tool 결과의 [이름](파일) 링크 가운데 파일 내용으로 바꿔 넣을 이름들입니다. 작업 폴더 안의 파일만 읽습니다
 * @param engineOnlyTools 엔진 안에서만 부르는 Tool의 이름 목록입니다. 등록은 되지만 step 전용 Tool처럼 Agent·LLM에게는 보이지 않습니다(allowedTools에 적지 않아도 등록됩니다).
 *                     임의 코드를 실행하는 Tool처럼 엔진이 정해진 글만 넣어 부를 때 씁니다
 */
public record McpServerDefinition(
	String id
	, McpTransport transport
	, String command
	, List<String> args
	, String url
	, List<String> allowedTools
	, List<String> repeatableTools
	, Integer requestTimeoutSeconds
	, McpIsolation isolation
	, String workingDir
	, List<String> inlineFileLinks
	, List<String> engineOnlyTools
	) {
}
