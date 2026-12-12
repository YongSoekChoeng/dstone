package net.dstone.ai.tools.build;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.runtime.tool.ToolOutcome;
import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * Agent가 테스트 서버를 띄우고 내리는 Tool입니다. 실제 일은 TestServerService가 합니다(설명은 그쪽에 있습니다).
 * 서버는 실행(execution)마다 하나이고, 실행이 끝나거나 멈추면 TestServerService가 내리고 개발 DB를 원복합니다.
 * </pre>
 */
@AiTool
public class TestServerTool extends BaseObject {

	@Autowired
	private TestServerService service;

	@Tool(description = "테스트 서버를 띄운다. 프로젝트의 현재 리비전(프로젝트 관리 [Build] 결과)에 개발 결과를 얹어 띄우고, 고객사 개발 DB를 쓰되 실행이 멈추거나 끝나면 원복한다. "
		+ "이미 이 실행의 서버가 떠 있으면 바뀐 파일만 반영한다(JSP·정적 파일은 바로, Java·XML·설정은 context reload. reload하면 세션이 끊기니 다시 로그인한다). "
		+ "결과: {success, cause(code: 개발 결과 탓 | environment: 환경 탓), message, url, serverLog, dbAliases(test-…: 테스트 서버와 같은 연결로 조회, 커밋 안 한 데이터가 보임)}. "
		+ "테스트 중 DDL은 실행되지 않는다(DDL은 사람이 개발 DB에 반영). 다 써도 따로 내리지 않아도 된다. 엔진이 내린다.")
	public Map<String, Object> startTestServer(
			@ToolParam(description = "프로젝트ID") String projectId,
			@ToolParam(required = false, description = "쓸 리비전(Workflow가 시작할 때 받은 값). 비우면 프로젝트의 현재 리비전") String revision,
			@ToolParam(required = false, description = "개발 결과 폴더(원본 소스 루트 기준 같은 경로로 바뀐 파일·새 파일)의 절대경로. 없으면 비운다") String overlayDir,
			@ToolParam(required = false, description = "삭제 목록 파일의 절대경로. 원본 루트 기준 상대경로가 한 줄에 하나") String deleteList,
			ToolContext toolContext) {
		StepRef stepRef = StepRef.from(toolContext);
		String trimmed = projectId == null ? null : projectId.trim();
		TestServerService.Result r = this.service.startServer(TestServerService.keyOf(stepRef, trimmed), projectId, revision, overlayDir, deleteList, stepRef);
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("success", Boolean.valueOf(r.success));
		result.put("cause", r.cause);
		result.put("message", r.message);
		if (r.success && r.url != null) {
			result.put("url", r.url);
			result.put("serverLog", r.serverLog);
			result.put("dbAliases", r.dbAliases);
			result.put("revision", r.revision);
		}
		result.put("timings", r.timings);
		return result;
	}

	@Tool(description = "이 실행의 테스트 서버를 내리고 개발 DB의 테스트 데이터를 원복한다.")
	public ToolOutcome stopTestServer(@ToolParam(description = "startTestServer에 준 프로젝트ID") String projectId, ToolContext toolContext) {
		StepRef stepRef = StepRef.from(toolContext);
		String key = TestServerService.keyOf(stepRef, projectId);
		if (!this.service.isRunning(key)) {
			return ToolOutcome.pass("떠 있는 테스트 서버가 없습니다.");
		}
		String problem = this.service.stopServer(key);
		return ToolOutcome.pass("테스트 서버를 내렸습니다." + (problem == null ? " 개발 DB의 테스트 데이터를 원복했습니다." : " 원복 확인 필요: " + problem));
	}

	@Tool(description = "프로젝트 관리에 등록된 테스트계정(화면 로그인용)을 알려 준다. 비밀번호는 알려 주지 않고, 비밀번호 칸에 글자 그대로 넣을 자리표시자를 준다.")
	public ToolOutcome getTestAccount(@ToolParam(description = "프로젝트ID(요청서의 프로젝트ID)") String projectId) {
		return ToolOutcome.pass(this.service.testAccountLine(projectId));
	}

}
