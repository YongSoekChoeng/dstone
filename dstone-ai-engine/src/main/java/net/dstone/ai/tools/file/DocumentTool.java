package net.dstone.ai.tools.file;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;

/**
 * <pre>
 * Agent가 칸(JSON)으로 낸 결과를 파일로 두고, 사람이 읽을 문서로 그려 내는 Tool입니다. 어느 Workflow에서나 TOOL step으로 부릅니다.
 *
 *   writeJson       값을 JSON 파일로 저장한다(원본으로 남길 때)
 *   readJson        JSON 파일을 읽어 값으로 돌려준다(사람이나 다른 Agent가 고친 원본을 다시 state로 가져올 때)
 *   renderTemplate  템플릿에 값을 채워 글을 만들고, outputFile을 적으면 그 파일로도 저장한다(문서 그리기)
 *
 * 왜 두는가:
 * 모델은 정해진 칸을 채우는 일은 잘하지만, 긴 문서를 자유롭게 쓰다 보면 빠뜨리거나 출력 한도에서 맴돕니다.
 * 그래서 Agent에게는 output 스키마(JSON)를 채우게 하고, 사람이 읽을 문서는 이 Tool이 템플릿으로 그립니다.
 * 템플릿 문법은 MarkdownTemplate에 있습니다. 거르기나 조건은 없으므로, 고를 것은 앞 step(filterList 등)이 고릅니다.
 *
 * stepOnly = true라서 LLM에게는 보이지 않습니다. 파일 쓰기는 FileTool.writeFile과 같은 방법(같은 글자셋)으로 합니다.
 * </pre>
 */
@AiTool(stepOnly = true)
public class DocumentTool {

	private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

	@Autowired
	private FileTool fileTool;

	/**
	 * <pre>
	 * 값을 들여쓴 JSON으로 저장합니다. 폴더가 없으면 만들고, 파일이 있으면 덮어씁니다.
	 * 저장하지 못하면 "실패: ..."로 답합니다.
	 *
	 * YAML 예:
	 *   tool: writeJson
	 *   with: { filePath: "${input}/out/spec.json", data: "${state.spec}" }
	 * </pre>
	 */
	@ReplaySafe(write = { "filePath" })
	@Tool(description = "data를 들여쓴 JSON으로 filePath에 저장한다. 폴더가 없으면 만들고 파일이 있으면 덮어쓴다.")
	public String writeJson(
			@ToolParam(description = "저장할 파일의 절대경로(파일명 포함)") String filePath,
			@ToolParam(required = false, description = "저장할 값(맵이나 목록)") Object data) {
		try {
			return this.fileTool.writeFile(filePath, MAPPER.writeValueAsString(data));
		} catch (Exception e) {
			return "실패: JSON으로 바꾸지 못했습니다(" + e.getClass().getSimpleName() + ": " + e.getMessage() + "): " + filePath;
		}
	}

	/**
	 * <pre>
	 * JSON 파일을 읽어 값(맵이나 목록)으로 돌려줍니다. 맵 안의 순서는 파일 순서 그대로입니다.
	 * 파일이 없거나 JSON이 아니면 실패({success: false, message})입니다. 사람이나 Agent가 고치다 JSON을 깨뜨린 것을 여기서 잡습니다.
	 * </pre>
	 */
	@ReplaySafe(read = { "filePath" })
	@Tool(description = "filePath의 JSON 파일을 읽어 값으로 돌려준다. 없거나 JSON이 아니면 실패다.")
	public Object readJson(@ToolParam(description = "읽을 JSON 파일의 절대경로") String filePath) {
		String text = filePath == null ? null : FileTool.readText(new File(filePath.trim()));
		if (text == null) {
			return failure("JSON 파일을 읽을 수 없습니다(없거나 읽기 권한이 없음): " + filePath);
		}
		try {
			return MAPPER.readValue(text.startsWith("﻿") ? text.substring(1) : text, Object.class);
		} catch (Exception e) {
			return failure("JSON 모양이 아닙니다(" + e.getMessage().split("\n")[0] + "): " + filePath);
		}
	}

	/**
	 * <pre>
	 * 템플릿(MarkdownTemplate 문법)에 data를 채운 글을 돌려줍니다. outputFile을 적으면 그 파일에도 저장합니다.
	 * 템플릿이 틀렸거나 저장하지 못하면 "실패: ..."입니다.
	 *
	 * YAML 예:
	 *   tool: renderTemplate
	 *   with:
	 *     data: ${state.spec}
	 *     outputFile: ${input}/out/spec.md
	 *     template: |
	 *       # 요구 명세
	 *       | ID | 내용 |
	 *       |---|---|
	 *       {{#items}}
	 *       | {{id}} | {{text}} |
	 *       {{/items}}
	 *       {{^items}}
	 *       (항목 없음)
	 *       {{/items}}
	 * </pre>
	 */
	@ReplaySafe(write = { "outputFile" })
	@Tool(description = "template에 data를 채운 글을 돌려준다. {{이름}} 값(표 칸에 맞게 줄바꿈과 |를 바꿈), {{{이름}}} 값 그대로, "
		+ "{{#이름}}…{{/이름}} 목록이면 항목마다·값이 있으면 한 번, {{^이름}}…{{/이름}} 비었을 때만. outputFile을 적으면 그 파일에도 저장한다.")
	public String renderTemplate(
			@ToolParam(description = "템플릿") String template,
			@ToolParam(required = false, description = "채울 값(보통 맵)") Object data,
			@ToolParam(required = false, description = "저장할 파일의 절대경로. 비우면 저장하지 않고 글만 돌려준다") String outputFile) {
		String text;
		try {
			text = MarkdownTemplate.render(template, data);
		} catch (IllegalArgumentException e) {
			return "실패: 템플릿이 틀렸습니다: " + e.getMessage();
		}
		if (outputFile != null && !outputFile.isBlank()) {
			String saved = this.fileTool.writeFile(outputFile, text);
			if (saved.startsWith("실패")) {
				return saved;
			}
		}
		return text;
	}

	/** ToolOutcome 모양의 실패입니다(TOOL step이 실패로 판정합니다). */
	private static Map<String, Object> failure(String message) {
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("success", false);
		result.put("message", "실패: " + message);
		return result;
	}

}
