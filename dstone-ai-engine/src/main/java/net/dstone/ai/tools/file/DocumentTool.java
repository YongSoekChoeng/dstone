package net.dstone.ai.tools.file;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;
import net.dstone.ai.tools.data.DataLogic;

/**
 * <pre>
 * Agent가 칸(JSON)으로 낸 결과를 파일로 두고, 사람이 읽을 문서로 그려 내는 Tool입니다. 어느 Workflow에서나 TOOL step으로 부릅니다.
 *
 *   writeJson       값을 JSON 파일로 저장한다(원본으로 남길 때)
 *   readJson        JSON 파일을 읽어 값으로 돌려준다(사람이나 다른 Agent가 고친 원본을 다시 state로 가져올 때)
 *   renderTemplate  템플릿에 값을 채워 글을 만들고, outputFile을 적으면 그 파일로도 저장한다(문서 그리기)
 *   readMarkdownTable  Markdown 문서의 제목 하나 아래 첫 표를 행 목록으로 읽는다(Agent나 사람이 문서 안 표로 적은 값을 state로 가져올 때). 칸은 머리줄 이름으로 찾는다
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

	/** 읽지 못한 sources의 이름이 담기는 data의 칸입니다(없으면 칸 자체가 없습니다). */
	private static final String UNREAD = "unread";

	/**
	 * <pre>
	 * 템플릿(MarkdownTemplate 문법)에 data를 채운 글을 돌려줍니다. outputFile을 적으면 그 파일에도 저장합니다.
	 * 템플릿이 틀렸거나 저장하지 못하면 "실패: ..."입니다.
	 *
	 * 그리기 전에 값을 더할 수 있는 선택 인자가 있습니다. 파일에서 바로 그리는 일을 step 하나로 끝내려는 것입니다.
	 * 순서는 sources → filters → relative → slices → labels → diffs → counts이고, 모두 data(맵)의 사본에 더합니다.
	 *   sources  {이름: JSON 파일 경로}. 읽은 값을 data.이름에 둡니다. 읽지 못한 이름은 빈 값이 되고 data.unread 목록에 남습니다.
	 *   labels   {list, field, from, idField?, nameField?, outField} 목록. list의 항목마다 field의 ID에 from 목록의 이름을 붙입니다(labelIds와 같음).
 *            {list, textFields, from, idField?, nameField?, suffix?}로 적으면 그 글 칸들에 나온 ID를 from의 번호(nameField, 기본 line)로 바꿉니다(numberRefs와 같음).
	 *   counts   {list, field, values?, outField} 목록. list의 항목을 field 값별로 세어 data.outField에 둡니다(countBy와 같음).
	 * list, from, outField는 data 안의 경로(a.b)입니다.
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
	@ReplaySafe(read = { "sources", "slices" }, write = { "outputFile" })
	@Tool(description = "template에 data를 채운 글을 돌려준다. {{이름}} 값(표 칸에 맞게 줄바꿈과 |를 바꿈), {{{이름}}} 값 그대로, "
		+ "{{#이름}}…{{/이름}} 목록이면 항목마다·값이 있으면 한 번, {{^이름}}…{{/이름}} 비었을 때만. outputFile을 적으면 그 파일에도 저장한다. "
		+ "sources({이름: JSON 파일 경로})는 읽어서 data.이름에 두고(못 읽은 이름은 data.unread), labels({list, field, from, idField, nameField, outField})는 ID에 이름을 붙이고({list, textFields, from, nameField, suffix}면 글 속의 ID를 from의 번호로 바꾼다), "
		+ "counts({list, field, values, outField})는 값별 수를 센다. "
		+ "filters({list, where, whereNot, contains, outField})는 조건에 맞는 항목만 골라 두고, relative({list, field, root, outField})는 절대경로를 root 기준 상대경로로, diffs({list, beforeField, afterField, outField})는 두 글의 unified diff를 붙인다. "
		+ "slices({list, pathField, rangeField, root, outField, context, maxLines})는 항목이 가리키는 파일의 줄 범위를 원문 그대로 붙인다. "
		+ "removeIfEmpty(data의 경로)를 적으면 그 값이 비었을 때는 파일을 쓰지 않고 있던 outputFile을 지운다(그 값을 읽은 원본이 없으면 그대로 둔다).")
	public String renderTemplate(
			@ToolParam(description = "템플릿") String template,
			@ToolParam(required = false, description = "채울 값(보통 맵)") Object data,
			@ToolParam(required = false, description = "저장할 파일의 절대경로. 비우면 저장하지 않고 글만 돌려준다") String outputFile,
			@ToolParam(required = false, description = "이름 → 읽을 JSON 파일의 절대경로") Map<String, String> sources,
			@ToolParam(required = false, description = "ID에 이름 붙이기. {list, field, from, idField, nameField, outField} 목록") List<Map<String, Object>> labels,
			@ToolParam(required = false, description = "값별 수 세기. {list, field, values, outField} 목록") List<Map<String, Object>> counts,
			@ToolParam(required = false, description = "항목 거르기. {list, where, whereNot, contains, outField} 목록. contains는 필드의 글이나 목록에 값이 든 항목만") List<Map<String, Object>> filters,
			@ToolParam(required = false, description = "상대경로 만들기. {list, field, root, outField} 목록") List<Map<String, Object>> relative,
			@ToolParam(required = false, description = "글 차이 붙이기. {list, beforeField, afterField, outField, context} 목록") List<Map<String, Object>> diffs,
			@ToolParam(required = false, description = "이 경로(data의 a.b)의 값이 비면 outputFile을 지우고 쓰지 않는다") String removeIfEmpty,
			@ToolParam(required = false, description = "파일의 줄 범위 붙이기. {list, pathField, rangeField, root, outField, context, maxLines} 목록(sliceLines와 같음)") List<Map<String, Object>> slices) {
		Object view = data;
		boolean removing = removeIfEmpty != null && !removeIfEmpty.isBlank();
		if (sources != null || labels != null || counts != null || filters != null || relative != null || diffs != null || slices != null || removing) {
			if (data != null && !(data instanceof Map)) {
				return "실패: sources, labels, counts를 쓰려면 data는 맵이어야 합니다.";
			}
			view = prepare((Map<?, ?>) data, sources, filters, relative, slices, labels, diffs, counts);
		}
		if (removing && outputFile != null && !outputFile.isBlank()) {
			Map<String, Object> map = asMap(view);
			String path = removeIfEmpty.strip();
			String root = path.indexOf('.') < 0 ? path : path.substring(0, path.indexOf('.'));
			Object unread = map.get(UNREAD);
			if (MarkdownTemplate.isEmpty(lookup(map, path))) {
				if (unread instanceof List && ((List<?>) unread).contains(root)) {
					return "건너뜀: " + root + " 원본을 읽지 못해 " + outputFile + "을 그대로 둡니다.";
				}
				File old = new File(outputFile.trim());
				if (old.isFile() && !old.delete()) {
					return "실패: 내용이 없는 문서를 지우지 못했습니다: " + outputFile;
				}
				return "건너뜀: " + path + "에 내용이 없어 " + outputFile + "을 만들지 않았습니다.";
			}
		}
		String text;
		try {
			text = MarkdownTemplate.render(template, view);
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

	/** data만 채워 그리는 길입니다. Tool로는 내놓지 않습니다. */
	public String renderTemplate(String template, Object data, String outputFile) {
		return this.renderTemplate(template, data, outputFile, null, null, null);
	}

	/** slices 없이 부르는 길입니다. Tool로는 내놓지 않습니다. */
	public String renderTemplate(String template, Object data, String outputFile, Map<String, String> sources, List<Map<String, Object>> labels, List<Map<String, Object>> counts,
			List<Map<String, Object>> filters, List<Map<String, Object>> relative, List<Map<String, Object>> diffs, String removeIfEmpty) {
		return this.renderTemplate(template, data, outputFile, sources, labels, counts, filters, relative, diffs, removeIfEmpty, null);
	}

	/** filters, relative, diffs 없이 그리는 길입니다. Tool로는 내놓지 않습니다. */
	public String renderTemplate(String template, Object data, String outputFile, Map<String, String> sources, List<Map<String, Object>> labels, List<Map<String, Object>> counts) {
		return this.renderTemplate(template, data, outputFile, sources, labels, counts, null, null, null, null);
	}

	/** data의 사본에 sources, filters, relative, slices, labels, diffs, counts의 값을 차례로 더합니다. 받은 data는 바꾸지 않습니다. */
	private static Map<String, Object> prepare(Map<?, ?> data, Map<String, String> sources, List<Map<String, Object>> filters, List<Map<String, Object>> relative,
			List<Map<String, Object>> slices, List<Map<String, Object>> labels, List<Map<String, Object>> diffs, List<Map<String, Object>> counts) {
		Map<String, Object> view = new LinkedHashMap<String, Object>();
		if (data != null) {
			for (Map.Entry<?, ?> entry : data.entrySet()) {
				view.put(String.valueOf(entry.getKey()), entry.getValue());
			}
		}
		if (sources != null) {
			List<String> unread = new ArrayList<String>();
			for (Map.Entry<String, String> source : sources.entrySet()) {
				Object value = readSource(source.getValue());
				if (value == null) {
					unread.add(source.getKey());
				}
				view.put(source.getKey(), value);
			}
			if (!unread.isEmpty()) {
				view.put(UNREAD, unread);
			}
		}
		if (filters != null) {
			for (Map<String, Object> filter : filters) {
				Object items = lookup(view, textOf(filter.get("list")));
				put(view, textOf(filter.get("outField")), filtered(items, filter));
			}
		}
		if (relative != null) {
			for (Map<String, Object> rule : relative) {
				String listPath = textOf(rule.get("list"));
				Object items = lookup(view, listPath);
				if (items instanceof List<?>) {
					put(view, listPath, new ItemViewTool().relativePaths(asList(items), textOf(rule.get("field")), textOf(rule.get("root")), textOf(rule.get("outField"))));
				}
			}
		}
		if (slices != null) {
			for (Map<String, Object> slice : slices) {
				String listPath = textOf(slice.get("list"));
				Object items = lookup(view, listPath);
				if (items instanceof List<?>) {
					put(view, listPath, new ItemViewTool().sliceLines(asList(items), textOf(slice.get("pathField")), textOf(slice.get("rangeField")),
						textOf(slice.get("root")), textOf(slice.get("outField")), integer(slice.get("context")), integer(slice.get("maxLines"))));
				}
			}
		}
		if (labels != null) {
			for (Map<String, Object> label : labels) {
				String listPath = textOf(label.get("list"));
				Object items = lookup(view, listPath);
				if (!(items instanceof List<?>)) {
					continue;
				}
				Object dictionary = lookup(view, textOf(label.get("from")));
				if (label.get("textFields") instanceof List<?>) {
					put(view, listPath, ItemViewTool.refs((List<?>) items, (List<?>) label.get("textFields"), dictionary instanceof List<?> ? (List<?>) dictionary : null,
						textOf(label.get("idField")), textOf(label.get("nameField")), textOf(label.get("suffix"))));
					continue;
				}
				put(view, listPath, ItemViewTool.label((List<?>) items, textOf(label.get("field")), dictionary instanceof List<?> ? (List<?>) dictionary : null,
					textOf(label.get("idField")), textOf(label.get("nameField")), textOf(label.get("outField"))));
			}
		}
		if (diffs != null) {
			for (Map<String, Object> diff : diffs) {
				String listPath = textOf(diff.get("list"));
				Object items = lookup(view, listPath);
				if (items instanceof List<?>) {
					Integer context = diff.get("context") instanceof Number ? Integer.valueOf(((Number) diff.get("context")).intValue()) : null;
					put(view, listPath, new ItemViewTool().diffPairs(asList(items), textOf(diff.get("beforeField")), textOf(diff.get("afterField")),
						textOf(diff.get("outField")), context));
				}
			}
		}
		if (counts != null) {
			for (Map<String, Object> count : counts) {
				Object items = lookup(view, textOf(count.get("list")));
				List<String> values = new ArrayList<String>();
				if (count.get("values") instanceof List<?>) {
					for (Object value : (List<?>) count.get("values")) {
						values.add(String.valueOf(value));
					}
				}
				put(view, textOf(count.get("outField")),
					DataLogic.countBy(items instanceof List<?> ? new ArrayList<Object>((List<?>) items) : null, textOf(count.get("field")), values));
			}
		}
		return view;
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> asMap(Object value) {
		return value instanceof Map ? (Map<String, Object>) value : new LinkedHashMap<String, Object>();
	}

	private static List<Object> asList(Object value) {
		return value instanceof List<?> ? new ArrayList<Object>((List<?>) value) : new ArrayList<Object>();
	}

	/** where, whereNot(DataLogic.filter)에 contains(필드의 글이나 목록에 값이 든 항목만)를 더해 고릅니다 */
	private static List<Object> filtered(Object items, Map<String, Object> rule) {
		Map<String, Object> where = rule.get("where") == null ? null : asMap(rule.get("where"));
		Map<String, Object> whereNot = rule.get("whereNot") == null ? null : asMap(rule.get("whereNot"));
		List<Object> result = new ArrayList<Object>();
		for (Object one : DataLogic.filter(asList(items), where, null, null, null, null, whereNot)) {
			boolean keep = true;
			for (Map.Entry<String, Object> entry : asMap(rule.get("contains")).entrySet()) {
				Object value = asMap(one).get(entry.getKey());
				keep = keep && (value instanceof List<?> ? ((List<?>) value).contains(entry.getValue()) : textOf(value).contains(textOf(entry.getValue())));
			}
			if (keep) {
				result.add(one);
			}
		}
		return result;
	}

	/** JSON 파일의 값. 파일이 없거나 JSON이 아니면 null */
	private static Object readSource(String filePath) {
		String text = filePath == null ? null : FileTool.readText(new File(filePath.trim()));
		if (text == null) {
			return null;
		}
		try {
			return MAPPER.readValue(text.startsWith("\uFEFF") ? text.substring(1) : text, Object.class);
		} catch (Exception e) {
			return null;
		}
	}

	private static Integer integer(Object value) {
		return value instanceof Number ? Integer.valueOf(((Number) value).intValue()) : null;
	}

	private static String textOf(Object value) {
		return value == null ? "" : String.valueOf(value);
	}

	/** data 안의 a.b 경로의 값. 없으면 null */
	private static Object lookup(Map<String, Object> data, String path) {
		Object current = data;
		for (String name : path.split("\\.")) {
			if (!(current instanceof Map<?, ?>)) {
				return null;
			}
			current = ((Map<?, ?>) current).get(name);
		}
		return current;
	}

	/** data 안의 a.b 경로에 값을 둡니다. 길에 있는 맵은 사본을 만들어 고치므로 받은 값은 그대로입니다. */
	private static void put(Map<String, Object> data, String path, Object value) {
		int dot = path.indexOf('.');
		if (dot < 0) {
			if (!path.isEmpty()) {
				data.put(path, value);
			}
			return;
		}
		String head = path.substring(0, dot);
		Map<String, Object> child = new LinkedHashMap<String, Object>();
		if (data.get(head) instanceof Map<?, ?>) {
			for (Map.Entry<?, ?> entry : ((Map<?, ?>) data.get(head)).entrySet()) {
				child.put(String.valueOf(entry.getKey()), entry.getValue());
			}
		}
		put(child, path.substring(dot + 1), value);
		data.put(head, child);
	}

	/**
	 * <pre>
	 * Markdown 문서에서 제목(heading) 아래의 첫 표를 읽어, 줄마다 맵 하나인 목록으로 돌려줍니다.
	 *
	 * 왜 두나: Agent가 문서 안의 표로 적은 값(예: 영향도분석서의 '변경 대상' 표)을 다음 TOOL step이 값으로 써야 할 때가 있습니다.
	 *   값을 따로 JSON 파일로 두면, 문서를 고치는 Agent(document-revise-agent)가 문서만 고치고 JSON은 옛날 것으로 남거나,
	 *   JSON 끝에 수정 이력을 덧붙여 깨뜨립니다. 표가 문서 안에 있으면 사람과 Agent가 고친 그대로를 읽습니다.
	 *
	 * 모델이 바뀌어도 읽은 값이 어긋나지 않게 하려는 규칙:
	 * - 칸은 순서가 아니라 머리줄 이름으로 찾습니다. columns에 "키: 머리줄 이름"을 적으면 그 키로 담습니다.
	 *   머리줄 이름은 꾸밈(**, `, 끝의 괄호 설명)과 공백, 대소문자를 가리지 않고 견줍니다. 칸 순서가 바뀌거나 칸이 늘어도 값은 제 키로 갑니다.
	 * - columns에 적은 칸이 머리줄에 없으면 실패입니다(어느 칸이 없는지, 표에 있는 칸이 무엇인지 알려 줍니다).
	 *   예전처럼 칸 순서로 담으면, 모델이 칸 하나를 더하거나 순서를 바꿀 때 값이 엉뚱한 키에 들어가도 아무도 모릅니다.
	 * - columns를 비우면 머리줄의 글자가 키입니다.
	 * - 제목은 FileTool.readMarkdownSection과 같은 방법으로 찾습니다(번호·강조·끝 괄호를 붙인 제목도 찾음).
	 * - optionalColumns에 적은 키는 그 칸이 표에 없어도 실패하지 않고 빈 글자입니다(칸을 나중에 더해 옛 문서에는 없는 경우).
	 * - 칸 안의 \|는 | 로 읽고, 칸 전체를 감싼 `백틱`과 **강조**는 뗍니다. 모든 칸이 비었거나 '-'인 줄은 건너뜁니다.
	 * - 제목이나 표가 없으면 실패입니다. optional이 true면 빈 목록입니다(파일을 못 읽는 것과 칸이 없는 것은 그대로 실패).
	 *   반드시 있어야 하는 표는 optional을 두지 말고, 실패를 받아 Agent에게 고치게 하거나 사람에게 보이세요.
	 * </pre>
	 */
	@ReplaySafe(read = { "fileFullPath" })
	@Tool(description = "Markdown 문서에서 제목 heading('#' 제외) 아래의 첫 표를 줄마다 맵 하나인 목록으로 돌려준다. columns에 {키: 머리줄 이름}을 주면 머리줄 이름으로 칸을 찾아 그 키로 담고, "
		+ "그 칸이 표에 없으면 실패한다(optionalColumns에 적은 키는 빈 글자). 비우면 머리줄 글자를 키로 쓴다. optional이 true면 제목이나 표가 없어도 빈 목록을 돌려준다.")
	public Object readMarkdownTable(
			@ToolParam(description = "Markdown 파일의 절대경로") String fileFullPath,
			@ToolParam(description = "표가 있는 절의 제목. '#'는 빼고 적는다") String heading,
			@ToolParam(required = false, description = "키 → 머리줄 이름. 예: {id: ID, kind: 종류}. 비우면 머리줄 글자를 키로 쓴다") Map<String, String> columns,
			@ToolParam(required = false, description = "제목이나 표가 없어도 되면 true") Boolean optional,
			@ToolParam(required = false, description = "columns의 키 가운데 표에 그 칸이 없어도 되는 것(빈 글자가 된다)") List<String> optionalColumns) {
		String section = this.fileTool.readMarkdownSection(fileFullPath, heading, Boolean.TRUE);
		if (section.startsWith("실패")) {
			return failure(section.substring(section.indexOf(':') + 1).trim());
		}
		List<String> header = new ArrayList<String>();
		List<List<String>> body = parseTable(section, header);
		if (body == null) {
			if (Boolean.TRUE.equals(optional)) {
				return new ArrayList<Map<String, Object>>();
			}
			return failure("'" + heading + "' 제목 아래에 표가 없습니다: " + fileFullPath);
		}
		// 키마다 머리줄에서 몇 번째 칸인지 찾는다
		Map<String, Integer> index = new LinkedHashMap<String, Integer>();
		if (columns == null || columns.isEmpty()) {
			for (int c = 0; c < header.size(); c++) {
				if (header.get(c).length() > 0 && !index.containsKey(header.get(c))) {
					index.put(header.get(c), Integer.valueOf(c));
				}
			}
		} else {
			List<String> absent = new ArrayList<String>();
			List<String> missing = new ArrayList<String>();
			for (Map.Entry<String, String> column : columns.entrySet()) {
				int found = findColumn(header, column.getValue());
				if (found < 0 && optionalColumns != null && optionalColumns.contains(column.getKey())) {
					absent.add(column.getKey());
				} else if (found < 0) {
					missing.add(column.getValue());
				} else {
					index.put(column.getKey(), Integer.valueOf(found));
				}
			}
			if (!missing.isEmpty()) {
				return failure("'" + heading + "' 표에 " + missing + " 칸이 없습니다. 표의 머리줄: " + header + " (" + fileFullPath + ")");
			}
			// 없어도 되는 칸은 -1로 두면 빈 글자로 담긴다
			for (String key : absent) {
				index.put(key, Integer.valueOf(-1));
			}
		}
		List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
		for (int r = 0; r < body.size(); r++) {
			List<String> cells = body.get(r);
			Map<String, Object> row = new LinkedHashMap<String, Object>();
			for (Map.Entry<String, Integer> entry : index.entrySet()) {
				int c = entry.getValue().intValue();
				row.put(entry.getKey(), c >= 0 && c < cells.size() ? cells.get(c) : "");
			}
			rows.add(row);
		}
		return rows;
	}

	/** 머리줄에서 이름이 같은 칸의 위치. 꾸밈·공백·대소문자는 가리지 않습니다. 없으면 -1 */
	private static int findColumn(List<String> header, String name) {
		String wanted = plainColumn(name);
		for (int c = 0; c < header.size(); c++) {
			if (wanted.length() > 0 && wanted.equalsIgnoreCase(plainColumn(header.get(c)))) {
				return c;
			}
		}
		return -1;
	}

	private static String plainColumn(String name) {
		return FileTool.plainHeading(name).replaceAll("\\s+", "");
	}

	/**
	 * <pre>
	 * 글에서 첫 Markdown 표를 읽습니다. 머리줄은 header에 담고, 줄마다 칸 목록을 돌려줍니다.
	 * 표가 없으면 null입니다(머리줄만 있고 줄이 없으면 빈 목록).
	 * </pre>
	 *
	 * @param text   표가 든 글
	 * @param header 머리줄 칸을 담을 목록
	 */
	static List<List<String>> parseTable(String text, List<String> header) {
		String[] lines = text == null ? new String[0] : text.split("\r?\n");
		boolean headerSeen = false;
		boolean separatorSeen = false;
		List<List<String>> rows = new ArrayList<List<String>>();
		for (int i = 0; i < lines.length; i++) {
			String line = lines[i].trim();
			if (!line.startsWith("|")) {
				if (headerSeen) {
					// 표가 끝났다
					break;
				}
				continue;
			}
			List<String> cells = splitCells(line);
			if (!headerSeen) {
				headerSeen = true;
				header.addAll(cells);
				continue;
			}
			if (!separatorSeen) {
				separatorSeen = true;
				if (isSeparator(cells)) {
					continue;
				}
			}
			if (isBlankRow(cells)) {
				continue;
			}
			rows.add(cells);
		}
		return headerSeen ? rows : null;
	}

	/** "| a | b \| c |" → [a, b | c]. 칸 전체를 감싼 백틱은 뗍니다 */
	private static List<String> splitCells(String line) {
		List<String> cells = new ArrayList<String>();
		String body = line;
		if (body.startsWith("|")) {
			body = body.substring(1);
		}
		if (body.endsWith("|") && !body.endsWith("\\|")) {
			body = body.substring(0, body.length() - 1);
		}
		StringBuilder cell = new StringBuilder();
		for (int i = 0; i < body.length(); i++) {
			char ch = body.charAt(i);
			if (ch == '\\' && i + 1 < body.length() && body.charAt(i + 1) == '|') {
				cell.append('|');
				i++;
			} else if (ch == '|') {
				cells.add(unquote(cell.toString()));
				cell.setLength(0);
			} else {
				cell.append(ch);
			}
		}
		cells.add(unquote(cell.toString()));
		return cells;
	}

	private static String unquote(String cell) {
		String value = cell.trim();
		if (value.length() >= 4 && value.startsWith("**") && value.endsWith("**") && value.indexOf("**", 2) == value.length() - 2) {
			value = value.substring(2, value.length() - 2).trim();
		}
		if (value.length() >= 2 && value.startsWith("`") && value.endsWith("`") && value.indexOf('`', 1) == value.length() - 1) {
			value = value.substring(1, value.length() - 1).trim();
		}
		return value;
	}

	private static boolean isSeparator(List<String> cells) {
		for (int i = 0; i < cells.size(); i++) {
			if (!cells.get(i).matches(":?-{1,}:?")) {
				return false;
			}
		}
		return true;
	}

	private static boolean isBlankRow(List<String> cells) {
		for (int i = 0; i < cells.size(); i++) {
			String cell = cells.get(i);
			if (cell.length() > 0 && !"-".equals(cell)) {
				return false;
			}
		}
		return true;
	}

	/** ToolOutcome 모양의 실패입니다(TOOL step이 실패로 판정합니다). */
	/**
	 * <pre>
	 * recordItem으로 적어 둔 목록을 읽고 파일을 지웁니다. 다음 회차에 지난 기록이 섞이지 않게 가져가면서 비웁니다.
	 * 파일이 없으면 빈 목록입니다(적은 것이 없는 것도 정상). JSON 목록이 아니면 실패이고 파일은 남겨 둡니다.
	 * </pre>
	 */
	@ReplaySafe(read = { "filePath" }, write = { "filePath" })
	@Tool(description = "filePath의 기록 목록(JSON)을 돌려주고 파일을 지운다. 파일이 없으면 빈 목록이다.")
	public Object takeRecords(@ToolParam(description = "기록 파일의 절대경로") String filePath) {
		File file = new File(filePath == null ? "" : filePath.trim());
		if (!file.isFile()) {
			return new ArrayList<Object>();
		}
		Object records = this.readJson(file.getPath());
		if (!(records instanceof List)) {
			return records;
		}
		if (!file.delete()) {
			return failure("기록 파일을 지우지 못했습니다: " + filePath);
		}
		return records;
	}

	private static Map<String, Object> failure(String message) {
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("success", false);
		result.put("message", "실패: " + message);
		return result;
	}

}
