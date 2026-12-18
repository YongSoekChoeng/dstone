package net.dstone.ai.tools.data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;

/**
 * <pre>
 * 마크다운 문서의 표를 줄 목록으로 읽고, "앞 줄의 결과를 뒤 줄이 쓰는 순서표"의 모양을 검사하는 Tool입니다.
 *
 * - readMarkdownTable: 문서의 표를 {머리글: 값} 줄 목록으로 읽는다
 * - checkSequenceRows: 줄 번호가 1부터 이어지는지, 앞 줄 참조가 정말 앞 줄인지, 꼭 있어야 하는 칸이 찼는지 본다
 *
 * 어떤 문서의 표인지, 칸 이름이 무엇인지는 모릅니다. 부르는 Workflow가 경로와 칸 이름을 넘깁니다.
 * 줄 목록은 forEach(sequential)로 한 줄씩 돌릴 때 그대로 쓸 수 있고, 사람이 문서를 고친 뒤에도 같은 검사를 다시 할 수 있습니다.
 * TOOL step에서만 부르므로 LLM에는 보이지 않습니다.
 * </pre>
 */
@AiTool(stepOnly = true)
public class TableTool {

	/** 앞 줄이 없다는 뜻으로 쓰는 말들 */
	private static final String[] NO_REF = { "", "없음", "-", "—", "해당 없음", "없다" };

	@ReplaySafe
	@Tool(description = "순서가 있는 표(rows)의 모양을 본다. {ok, route(ok|problem), problems, text, feedback}를 돌려준다. "
		+ "numberField의 값이 1부터 빠짐없이 차례로 이어지는지, refField(앞 줄 번호들을 쉼표로 적은 칸. 없음·빈칸은 앞 줄 없음)가 자기보다 앞 줄만 가리키는지, "
		+ "requiredFields가 줄마다 비어 있지 않은지 본다. 표가 비었으면 문제로 알린다.")
	public Map<String, Object> checkSequenceRows(
			@ToolParam(required = false, description = "{칸 이름: 값} 줄 목록") List<Map<String, Object>> rows,
			@ToolParam(description = "줄 번호가 든 칸 이름") String numberField,
			@ToolParam(required = false, description = "앞 줄 번호들이 든 칸 이름. 비우면 앞 줄 참조는 보지 않는다") String refField,
			@ToolParam(required = false, description = "줄마다 비어 있으면 안 되는 칸 이름들") List<String> requiredFields) {
		List<String> problems = new ArrayList<String>();
		if (rows == null || rows.isEmpty()) {
			problems.add("표에 줄이 하나도 없습니다.");
			return DataLogic.checkResult(problems);
		}
		for (int i = 0; i < rows.size(); i++) {
			Map<String, Object> row = rows.get(i);
			int expected = i + 1;
			String label = (i + 1) + "번째 줄";
			Integer number = toInt(row == null ? null : row.get(numberField));
			if (number == null) {
				problems.add(label + ": " + numberField + " 칸이 숫자가 아닙니다(" + text(row, numberField) + ").");
			} else if (number.intValue() != expected) {
				problems.add(label + ": " + numberField + " 칸은 " + expected + "이어야 하는데 " + number + "입니다(1부터 빠짐없이 이어야 합니다).");
			}
			if (refField != null && !refField.isBlank()) {
				checkRefs(problems, label, text(row, refField), refField, expected);
			}
			if (requiredFields != null) {
				for (String field : requiredFields) {
					if (text(row, field).isBlank()) {
						problems.add(label + ": " + field + " 칸이 비었습니다.");
					}
				}
			}
		}
		return DataLogic.checkResult(problems);
	}

	/** 앞 줄 참조 칸 하나를 봅니다. 쉼표나 공백으로 나눈 값이 모두 자기보다 앞선 줄 번호여야 합니다. */
	private static void checkRefs(List<String> problems, String label, String value, String refField, int own) {
		String trimmed = value.trim();
		for (String none : NO_REF) {
			if (none.equals(trimmed)) {
				return;
			}
		}
		for (String token : trimmed.split("[,\\s、]+")) {
			if (token.isEmpty()) {
				continue;
			}
			Integer ref = toInt(token);
			if (ref == null) {
				problems.add(label + ": " + refField + " 칸의 '" + token + "'이 줄 번호가 아닙니다.");
			} else if (ref.intValue() >= own || ref.intValue() < 1) {
				problems.add(label + ": " + refField + " 칸의 " + ref + "번은 앞 줄이 아닙니다(자기보다 앞선 줄만 가리킬 수 있습니다).");
			}
		}
	}

	private static String text(Map<String, Object> row, String field) {
		Object value = row == null ? null : row.get(field);
		return value == null ? "" : String.valueOf(value).trim();
	}

	private static Integer toInt(Object value) {
		if (value == null) {
			return null;
		}
		try {
			return Integer.valueOf(String.valueOf(value).trim());
		} catch (NumberFormatException e) {
			return null;
		}
	}

}
