package net.dstone.ai.tools.build;

import java.util.List;
import java.util.Map;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;
import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * 이 실행의 테스트 서버 DB에 지금 남아 있는 재료(dbWrite가 성공한 문장)를 읽는 Tool입니다(TOOL step 전용).
 *
 * 판정이 근거로 삼은 값이 시험 데이터를 만들 때 손으로 적은 값인지 따져 보려고 판정을 다시 보는 step에 넘길 때 씁니다.
 * 쌓기와 비우기는 TestServerRegistry가 합니다. dbWrite가 성공할 때마다 쌓고, 드라이버 되돌리기가 성공하거나 서버를 내리면 비웁니다.
 * 읽기만 하며 서버가 없거나 리비전이 다르거나 쓴 것이 없으면 빈 목록을 돌려줍니다(실패가 아닙니다).
 * 결과: [{alias, sql, rows(바뀐 행 수), at(시각)}] 쓴 순서대로.
 * </pre>
 */
@AiTool(stepOnly = true)
public class TestServerWritesTool extends BaseObject {

	@Autowired
	private TestServerService service;

	@ReplaySafe
	@Tool(description = "이 실행의 테스트 서버 DB에 지금 남아 있는 재료 문장(dbWrite가 성공한 것) 목록을 돌려준다: [{alias, sql, rows, at}] 쓴 순서대로. "
		+ "테스트 서버가 없거나 쓴 것이 없거나 되돌린 뒤면 빈 목록이다. 읽기만 한다.")
	public List<Map<String, Object>> testServerWrites(
			@ToolParam(description = "프로젝트ID") String projectId,
			@ToolParam(required = false, description = "테스트 서버를 띄운 리비전. 주면 그 리비전의 서버만 본다") String revision,
			ToolContext toolContext) {
		StepRef stepRef = StepRef.from(toolContext);
		return this.service.writes(TestServerService.keyOf(stepRef, projectId), revision);
	}

}
