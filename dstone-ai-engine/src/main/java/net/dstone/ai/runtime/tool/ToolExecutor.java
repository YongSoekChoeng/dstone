package net.dstone.ai.runtime.tool;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import net.dstone.ai.common.config.ConfigTool;
import net.dstone.ai.common.consts.Constants;
import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * TOOL step이 LLM을 거치지 않고 Tool 하나를 이름만으로 직접 호출할 때 지나가는 통로입니다.
 * caller 화이트리스트를 검사하고, ToolContext에 caller·실행 id·step id를 실어 부른 뒤, 결과 JSON을 풀어 돌려줍니다.
 *
 * TOOL step 전용입니다. AGENT step에서 LLM이 고른 Tool은 이 클래스를 거치지 않습니다.
 * 두 경로 모두의 Tool 실행이 지나가는 곳은 runtime.tool.ToolCallGate입니다. 호출 로그와 감사·제한 기능은 그쪽에 둡니다.
 * </pre>
 */
@Component
public class ToolExecutor extends BaseObject {

	/** MCP의 글 항목(TextContent)이 가질 수 있는 칸 */
	private static final Set<String> MCP_TEXT_FIELDS = Set.of("type", "text", "annotations", "_meta", "meta");

	@Autowired
	private ConfigTool configTool;

	private final ObjectMapper objectMapper = new ObjectMapper();

	/**
	 * Tool 하나를 이름으로 찾아서 직접 호출하고, 그 결과를 문자열로 돌려줍니다.
	 *
	 * @param caller    이 호출을 요청한 주체(tenant)를 식별하는 값입니다.
	 * @param stepRef   이 호출을 보낸 Workflow 실행과 step입니다(파일 기록용). Workflow 밖이면 null입니다.
	 * @param toolName  호출할 Tool의 이름입니다.
	 * @param jsonInput Tool에 넘길 인자를 담은 JSON 문자열입니다.
	 */
	public String call(String caller, StepRef stepRef, String toolName, String jsonInput) {
		// caller 별 ToolCallback 을 구한다.
		ToolCallback callback = this.configTool.findByName(caller, toolName);
		if (callback == null) {
			throw new IllegalStateException("caller[" + caller + "]가 쓸 수 있는 Tool 중 '" + toolName + "'가 없습니다(화이트리스트 또는 이름을 확인하십시오).");
		}
		// caller와 실행 id·step id를 ToolContext에 싣는다.
		// LLM이 고른 호출이 아니라는 표시도 함께 싣는다(ToolCallGate의 비밀값 자리표시자 처리가 본다).
		Map<String, Object> context = StepRef.toolContextOf(caller, stepRef);
		context.put(Constants.Tool.CONTEXT_DIRECT_CALL, Boolean.TRUE);
		ToolContext toolContext = new ToolContext(context);
		String rawResult = callback.call(this.withoutBlanks(callback.getToolDefinition().inputSchema(), jsonInput), toolContext);
		return this.unwrap(rawResult);
	}

	/**
	 * <pre>
	 * 목록·객체·숫자·참거짓을 받는 인자에 빈 글자가 오면 그 인자를 뺍니다(값이 없는 것과 같게).
	 * step의 with에 "${state.이름:}"처럼 빈 기본값을 적으면 값이 없을 때 빈 글자가 옵니다. 그대로 넘기면 목록으로 바꾸다
	 * 예외가 나고, 예외는 onFailure로 가지 않고 실행 전체를 끝내 버립니다.
	 * 글자를 받는 인자와 형태를 정하지 않은 인자는 빈 글자도 값이므로 그대로 둡니다.
	 * </pre>
	 *
	 * @param schema    Tool 인자의 JSON Schema입니다.
	 * @param jsonInput Tool에 넘길 인자(JSON 객체)입니다.
	 */
	private String withoutBlanks(String schema, String jsonInput) {
		try {
			JsonNode input = this.objectMapper.readTree(jsonInput);
			JsonNode types = this.objectMapper.readTree(schema == null ? "{}" : schema).path("properties");
			if (!input.isObject()) {
				return jsonInput;
			}
			List<String> blanks = new ArrayList<String>();
			Iterator<String> names = input.fieldNames();
			while (names.hasNext()) {
				String name = names.next();
				String type = types.path(name).path("type").asText("");
				if (input.get(name).isTextual() && input.get(name).asText().isBlank() && !type.isEmpty() && !"string".equals(type)) {
					blanks.add(name);
				}
			}
			return blanks.isEmpty() ? jsonInput : this.objectMapper.writeValueAsString(((ObjectNode) input).without(blanks));
		} catch (JsonProcessingException e) {
			// 읽지 못하는 인자는 손대지 않는다. 무엇이 잘못됐는지는 Tool 호출이 알린다
			return jsonInput;
		}
	}

	/**
	 * Spring AI가 JSON 문자열 리터럴로 한 번 감싸서 돌려준 Tool의 응답을, 감싸기 전의 원래 문자열로
	 * 풀어줍니다. 로컬 @AiTool이 String을 돌려주는 경우는 이 규칙 하나로 충분합니다.
	 *
	 * MCP Tool은 이 규칙을 따르지 않습니다 - Spring AI의 SyncMcpToolCallback(spring-ai-mcp 2.0.1
	 * 기준, io.modelcontextprotocol.spec.McpSchema.CallToolResult.content()를 그대로 JSON 배열로
	 * 직렬화해서 돌려줍니다, 예: [{"type":"text","text":"..."}]) - CallToolResult가 원래 갖고 있는
	 * structuredContent 필드(도구가 출력 스키마를 선언했을 때만 채워지는 진짜 구조화된 JSON)는 이
	 * 버전에서는 아예 쓰이지 않고 버려집니다. 그래서 String으로 풀어내는 시도가 실패하면, 이 MCP
	 * content 배열 모양인지 한 번 더 확인해서 사람이 읽는 순수 텍스트로 바꿔줍니다(unwrapMcpContent
	 * 참고). 그 모양도 아니면(로컬 Tool이 String이 아닌 다른 POJO를 돌려준 경우 등) 더 손대지 않고
	 * 원본 값을 그대로 씁니다.
	 *
	 * @param rawResult Tool을 호출하고 받은 원본 응답입니다(Spring AI가 JSON으로 감싼 값입니다).
	 */
	private String unwrap(String rawResult) {
		try {
			return this.objectMapper.readValue(rawResult, String.class);
		} catch (JsonProcessingException e) {
			String mcpText = this.unwrapMcpContent(rawResult);
			return mcpText != null ? mcpText : rawResult;
		}
	}

	/**
	 * rawResult가 MCP의 content 배열(각 항목이 "text"와 MCP가 정한 칸만 가진 객체들의 JSON 배열)
	 * 모양인지 확인해서, 맞으면 각 항목의 text 값을 순서대로 줄바꿈으로 이어붙인 텍스트를
	 * 돌려줍니다. 이 모양이 아니면(배열이 아니거나, 항목 중 하나라도 text 필드가 없거나 다른 칸이 있으면) null을
	 * 돌려줘서 호출한 쪽이 원본 rawResult를 그대로 쓰게 합니다 - "이 값이 MCP content 배열이
	 * 맞는지 확신할 수 없다면 손대지 않는다"는 원칙입니다(runtime.step.ToolStepExecutor의
	 * parse()가 JSON으로 읽히지 않는 응답을 글자 그대로 두는 것과 같은 이유입니다).
	 *
	 * @param rawResult String으로 풀어내는 데 실패한 원본 응답입니다.
	 */
	@SuppressWarnings("unchecked")
	private String unwrapMcpContent(String rawResult) {
		List<Object> items;
		try {
			items = this.objectMapper.readValue(rawResult, List.class);
		} catch (JsonProcessingException e) {
			return null;
		}
		// 빈 배열은 MCP content로 보지 않습니다. 로컬 Tool이 돌려준 빈 목록([])이 빈 글자로 바뀌면, 그 값으로 forEach를 도는 step이 "리스트가 아니다"로 실패합니다.
		if (items.isEmpty()) {
			return null;
		}
		StringBuilder joined = new StringBuilder();
		for (Object item : items) {
			// id처럼 MCP에 없는 칸이 있으면 로컬 Tool이 돌려준 자료 목록이다. 글로 바꾸면 다음 step이 목록으로 쓰지 못한다
			if (!(item instanceof Map) || !MCP_TEXT_FIELDS.containsAll(((Map<String, Object>) item).keySet())) {
				return null;
			}
			Object text = ((Map<String, Object>) item).get("text");
			if (text == null) {
				return null;
			}
			if (joined.length() > 0) {
				joined.append("\n");
			}
			joined.append(text);
		}
		return joined.toString();
	}

}
