package net.dstone.ai.tools.file;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import net.dstone.ai.common.expression.DecisionText;
import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;

/**
 * <pre>
 * 문서의 '결정 필요 사항' 절을 항목 목록(JSON 파일)으로 관리합니다. 원본은 목록이고 절은 목록을 보고 다시 그립니다.
 *
 * - 절에 적힌 항목을 목록에 합칩니다. 같은 질문(같은 대상 + 같은 종류)은 한 항목이 됩니다.
 * - 승인 의견의 "- 항목 / ==>> 답"을 읽어 답을 적습니다. 나중 답이 앞선 답을 바꿉니다.
 * - 절의 항목 아래에 "  ==>> 답"이 적혀 있으면 문서를 고친 쪽이 앞 문서에서 답을 찾은 것으로 보고 확정합니다(사람의 답이 있으면 그것이 이깁니다).
 *   줄만 지운 항목은 왜 지웠는지 알 수 없어, 종류가 있는 질문이면 다시 그립니다(2026-12-20 실행 bdc3c189: 지운 질문이 되살아나고,
 *   '지웠다'는 수정 이력과 어긋난 문서를 받은 Agent가 출력 한도까지 맴돌았습니다).
 * - 답한 항목은 '확정한 결정' 절로 옮깁니다. Agent가 다시 질문으로 적어도 같은 항목이면 돌아오지 않습니다.
 * - 같은 대상에 사람이 직접 고른 답이 있으면, 다른 항목의 '기본안대로'는 확정하지 않고 열어 둡니다(서로 어긋날 수 있어서).
 * - 기본안이 없는 항목(고르는 질문)의 '기본안대로'는 확정하지 않습니다(hasDefault).
 *   기본안은 항목의 default 칸으로 봅니다. 원본 목록의 임시안(provisional)이나 topics의 default에서 채우고, 없으면 빈 글입니다.
 *   default 칸이 없는 항목(예전 목록, 문서의 절에서 읽은 항목)만 글에 '(임시안)'이나 '기본안'이 있는지로 봅니다.
 *
 * - '없음' 줄 아래에 적힌 글머리표는 확정한 내용의 기록이라 '확정' 절에 그대로 옮깁니다('(임시안)'과 '다른 안'을 함께 적은 줄만 항목. 화면 sm-run.js와 같은 규칙).
 *
 * 대상(about)과 종류(topic)를 글에서 어떻게 읽는지는 Workflow 정의가 정규식으로 넘깁니다. 이 Tool은 업무를 모릅니다.
 * 절에 표가 있으면 문서는 고치지 않습니다.
 *
 * items(원본 목록)를 넘기면 절 대신 그 목록을 합치고 문서는 읽지도 고치지도 않습니다(문서는 원본에서 따로 그립니다).
 * items의 values(정해지는 값들)는 항목에 함께 저장합니다. 열린 항목은 새 값을 따르고, 닫힌 항목의 값은 바꾸지 않습니다.
 * 사람이 직접 답하면 임시안의 값은 지우고, 그 뒤 임시안(provisional)이 아닌 항목이 적은 값을 받습니다.
 * allowClose가 false면 closedBy가 있어도 닫지 않고 그 글을 AI의 임시안으로 둡니다. 이미 닫힌 항목은 그대로입니다.
 * </pre>
 */
@AiTool(stepOnly = true)
public class DecisionSectionTool {

	private static final int MAX_CHARS = 2_000_000;
	private static final Pattern ID = Pattern.compile("^\\s*\\[(D-\\d+)\\]\\s*");
	private static final Pattern ITEM_START = Pattern.compile("^(?:[-*]|\\d+[.)])\\s+(.*)$");
	private static final Pattern ANSWER = Pattern.compile("^\\s*==>>\\s*(.*)$");
	private static final Pattern HEADING = Pattern.compile("^(#{1,6})\\s+(.*?)\\s*$");
	/** 문서에 적힌 답을 확정했을 때 답한 사람 자리에 적는 말입니다 */
	private static final String BY_DOCUMENT = "문서에 적힌 답";
	private static final String CONFLICT_NOTE = "  - 같은 대상에 직접 고른 답이 있어 기본안은 확정하지 않았습니다. 앞선 답과 맞는지 정해 주세요.";

	@Autowired
	private FileTool fileTool;

	@ReplaySafe(read = { "filePath", "ledgerPath" }, write = { "filePath", "ledgerPath" })
	@Tool(description = "마크다운 문서 filePath의 '결정 필요 사항' 절(heading)을 결정 목록 ledgerPath(JSON)와 맞춘다. 절의 항목을 목록에 합치고(같은 대상·종류는 하나), "
		+ "항목 아래 '==>> 답' 줄과 history(승인 결정 목록)의 답을 반영한 뒤, 열린 항목은 그 절에 답한 항목은 confirmedHeading 절에 다시 그린다. 목록의 항목을 글로 돌려준다(omitOtherOpen이 true면 topics에 들지 않는 열린 항목은 뺀다). 문서가 없으면 목록만 돌려준다. "
		+ "items를 주면 절 대신 items를 합치고 문서는 읽지도 고치지도 않는다(filePath의 파일 이름은 항목이 나온 문서 이름으로 적는다).")
	public String syncDecisions(
			@ToolParam(description = "마크다운 문서의 절대경로") String filePath,
			@ToolParam(description = "결정 목록 JSON 파일의 절대경로") String ledgerPath,
			@ToolParam(description = "열린 결정이 있는 절의 제목('#' 제외)") String heading,
			@ToolParam(description = "답한 결정을 모으는 절의 제목('#' 제외)") String confirmedHeading,
			@ToolParam(required = false, description = "승인 결정 목록 또는 그것을 푼 글(${decisions}). 각 결정의 의견(comment)에서 답을 읽는다. 아직 없으면 비운다") Object history,
			@ToolParam(required = false, description = "항목 글에서 대상을 읽는 정규식(첫 묶음이 대상)") String aboutPattern,
			@ToolParam(required = false, description = "{name, pattern, note} 목록. pattern이 맞으면 종류가 name이고 첫 묶음이 같은 질문을 가르는 값. default를 적으면 그 종류의 기본안이 되고 첫 줄 끝에 '기본안: …'으로 붙인다. note는 덧붙일 글") List<Map<String, Object>> topics,
			@ToolParam(required = false, description = "true면 돌려주는 글에서 topics에 들지 않는 열린 항목(문서를 쓴 쪽의 임시안 등 사람이 정하지 않은 것)을 뺀다") Boolean omitOtherOpen,
			@ToolParam(required = false, description = "원본 항목 목록 {text, key?, provisional?, values?, closedBy?}. 주면 문서의 절 대신 이것을 합친다(빈 글자는 빈 목록). key가 true면 개발 전에 고를 것으로 표시한다. values는 정해지는 값들, closedBy는 이미 답이 난 근거") Object items,
			@ToolParam(required = false, description = "false면 items의 closedBy로 항목을 닫지 않고 임시안으로 둔다(사람이 다음 승인에서 확인). 기본 true") Boolean allowClose) {
		List<Object> list = itemsOf(items);
		if (ledgerPath == null || ledgerPath.isBlank() || filePath == null || filePath.isBlank()) {
			return "실패: filePath와 ledgerPath가 필요합니다.";
		}
		ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
		List<Map<String, Object>> ledger = new ArrayList<Map<String, Object>>();
		if (new File(ledgerPath.trim()).isFile()) {
			String json = this.fileTool.readWholeFile(ledgerPath, MAX_CHARS);
			try {
				ledger = mapper.readValue(json, new TypeReference<List<Map<String, Object>>>() {
				});
			} catch (Exception e) {
				return "실패: 결정 목록을 읽지 못했습니다(" + e.getMessage() + "): " + ledgerPath;
			}
		}
		Keys keys = new Keys(aboutPattern, topics);
		String document = new File(filePath.trim()).getName();
		String contents = null;
		if (list == null && new File(filePath.trim()).isFile()) {
			contents = this.fileTool.readWholeFile(filePath, MAX_CHARS);
			if (contents.startsWith("실패")) {
				return contents;
			}
		}

		Section section = contents == null ? null : Section.find(contents, heading);
		if (section != null && !section.table) {
			List<String> present = new ArrayList<String>();
			for (String text : section.items) {
				present.add(merge(ledger, keys, text, document));
			}
			for (String text : section.records) {
				Map<String, Object> entry = byId(ledger, merge(ledger, keys, text, document));
				if ("열림".equals(entry.get("status"))) {
					entry.put("status", "기록");
				}
			}
			dropGone(ledger, document, present);
		}
		if (list != null) {
			dropGone(ledger, document, mergeItems(ledger, keys, list, document, !Boolean.FALSE.equals(allowClose)));
		}
		Map<Object, Object> answered = answersOf(ledger);
		// ${decisions}는 글로 풀려서 온다
		applyAnswers(ledger, keys, history instanceof List ? (List<?>) history : history instanceof String ? DecisionText.parse((String) history) : null);
		dropStaleValues(ledger, answered);

		try {
			String saved = this.fileTool.writeFile(ledgerPath, mapper.writeValueAsString(ledger));
			if (saved.startsWith("실패")) {
				return saved;
			}
		} catch (Exception e) {
			return "실패: 결정 목록을 저장하지 못했습니다(" + e.getMessage() + "): " + ledgerPath;
		}
		if (section != null && !section.table) {
			String drawn = draw(contents, section, ledger, document, heading, confirmedHeading);
			// 읽기 도구는 줄바꿈을 바꿔 줄 수 있어, 원본 파일의 줄바꿈은 파일에서 직접 본다
			if (crlf(filePath)) {
				drawn = drawn.replace("\n", "\r\n");
			}
			if (!drawn.equals(contents)) {
				String saved = this.fileTool.writeFile(filePath, drawn);
				if (saved.startsWith("실패")) {
					return saved;
				}
			}
		}
		return listing(ledger, Boolean.TRUE.equals(omitOtherOpen));
	}

	/** items 인자. 주지 않았으면 null(문서의 절을 읽는다), 목록이 아니면 빈 목록 */
	@SuppressWarnings("unchecked")
	private static List<Object> itemsOf(Object source) {
		if (source == null) {
			return null;
		}
		return source instanceof List ? (List<Object>) source : new ArrayList<Object>();
	}

	private static boolean crlf(String filePath) {
		try {
			// 줄바꿈 바이트는 글자셋과 상관없이 같다
			return new String(Files.readAllBytes(new File(filePath.trim()).toPath()), StandardCharsets.ISO_8859_1).contains("\r\n");
		} catch (IOException e) {
			return false;
		}
	}

	/** 절의 항목 하나를 목록에 합치고 그 항목의 id를 돌려준다 */
	private static String merge(List<Map<String, Object>> ledger, Keys keys, String text, String document) {
		String id = null;
		Matcher matcher = ID.matcher(text);
		if (matcher.find()) {
			id = matcher.group(1);
			text = text.substring(matcher.end());
		}
		text = text.replace("\n" + CONFLICT_NOTE, "");
		String answer = answerIn(text);
		if (answer != null) {
			text = text.substring(0, text.indexOf("==>>")).stripTrailing();
		}
		String key = keys.key(text);
		String note = keys.note(text);
		if (note != null && !text.contains(note)) {
			int end = text.indexOf('\n');
			text = end < 0 ? text + " " + note : text.substring(0, end) + " " + note + text.substring(end);
		}
		String standing = keys.standing(text);
		Map<String, Object> entry = byId(ledger, id);
		if (entry == null) {
			entry = byKey(ledger, key);
		}
		if (entry == null) {
			entry = new LinkedHashMap<String, Object>();
			entry.put("id", nextId(ledger));
			entry.put("key", key);
			entry.put("about", keys.about(text));
			entry.put("text", text);
			entry.put("status", "열림");
			entry.put("documents", new ArrayList<Object>());
			ledger.add(entry);
		} else if ("열림".equals(entry.get("status"))) {
			entry.put("text", text);   // 문서를 다시 쓴 Agent의 새 글을 따른다
		}
		if (standing != null && "열림".equals(entry.get("status"))) {
			entry.put("default", standing);
		}
		List<Object> documents = documentsOf(entry);
		if (!documents.contains(document)) {
			documents.add(document);
		}
		if (answer != null && "열림".equals(entry.get("status"))) {
			entry.put("status", "답함");
			entry.put("answer", answer);
			entry.put("by", BY_DOCUMENT);
			entry.remove("conflict");
		}
		return String.valueOf(entry.get("id"));
	}

	/** 원본 목록의 항목들을 목록에 합치고 그 id들을 돌려준다. 글(text)이 없는 항목은 건너뛴다 */
	private static List<String> mergeItems(List<Map<String, Object>> ledger, Keys keys, List<Object> items, String document, boolean allowClose) {
		List<String> present = new ArrayList<String>();
		for (Object one : items) {
			if (!(one instanceof Map)) {
				continue;
			}
			Map<?, ?> item = (Map<?, ?>) one;
			String text = textOf(item.get("text"));
			if (text.isEmpty()) {
				continue;
			}
			Object mark = item.get("provisional");
			boolean provisional = mark != null && !"".equals(textOf(mark)) && !"false".equalsIgnoreCase(textOf(mark));
			String closedBy = textOf(item.get("closedBy"));
			String basis = null;
			if (!allowClose && !closedBy.isEmpty()) {
				// 닫지 못하는 자리에서는 closedBy가 AI가 고른 안입니다. 임시안이 따로 있으면 근거로만 덧붙입니다.
				if (provisional && mark instanceof String && !"true".equalsIgnoreCase(textOf(mark))) {
					basis = closedBy;
				} else {
					mark = closedBy;
					provisional = true;
				}
				closedBy = "";
			}
			// 문서의 절에서 읽은 것과 같은 모양의 글로 만들어 같은 규칙(merge)으로 합친다
			if (provisional) {
				int end = text.indexOf('\n');
				String first = end < 0 ? text : text.substring(0, end);
				if (!first.contains("(임시안)")) {
					text = first + " (임시안)" + (end < 0 ? "" : text.substring(end));
				}
				if (mark instanceof String && !"true".equalsIgnoreCase(textOf(mark))) {
					text = text + "\n  - 임시안: " + textOf(mark);
				}
			}
			if (basis != null) {
				text = text + "\n  - AI가 적은 근거: " + basis;
			}
			if (!closedBy.isEmpty()) {
				text = text + "\n  ==>> " + closedBy;
			}
			String id = merge(ledger, keys, text, document);
			present.add(id);
			keepDefault(byId(ledger, id), keys, text, mark, provisional);
			keepValues(byId(ledger, id), item.get("values"), provisional);
			// 개발 전에 고를 것이라는 표시입니다. 화면이 맨 위에 보입니다. 원장의 key는 같은 질문을 가려내는 값이라 칸을 따로 씁니다
			if ("true".equalsIgnoreCase(textOf(item.get("key")))) {
				byId(ledger, id).put("first", Boolean.TRUE);
			}
		}
		return present;
	}

	/** 원본 목록에서 온 열린 항목의 기본안을 적는다. 임시안, 종류에 정한 기본안 순서이고 둘 다 없으면 빈 글(기본안 없음) */
	private static void keepDefault(Map<String, Object> entry, Keys keys, String text, Object mark, boolean provisional) {
		if (!"열림".equals(entry.get("status"))) {
			return;
		}
		String first = text.split("\n")[0];
		String standing = null;
		if (provisional && mark instanceof String && !"true".equalsIgnoreCase(textOf(mark))) {
			standing = textOf(mark);
		} else if (provisional || first.contains("(임시안)")) {
			standing = provisionalLine(text);
		}
		if (standing == null || standing.isEmpty()) {
			standing = keys.standing(text);
		}
		entry.put("default", standing == null ? "" : standing);
	}

	/** 글에 적힌 임시안. 둘째 줄부터 '임시안'이 든 줄을 찾고, 없으면 첫 줄 */
	private static String provisionalLine(String text) {
		String[] lines = text.split("\n");
		for (int i = 1; i < lines.length; i++) {
			if (lines[i].contains("임시안") && !ANSWER.matcher(lines[i]).matches()) {
				return lines[i].replaceFirst("^\\s*(?:[-*]\\s*)?(?:\\(임시안\\)|임시안\\s*:)?\\s*", "").strip();
			}
		}
		return lines[0].replace("(임시안)", "").strip();
	}

	/** 항목의 values를 저장한다. 열린 항목은 새 값을 따르고, 닫힌 항목은 값이 없을 때만 채운다(직접 답한 항목에는 임시안 값을 넣지 않는다) */
	private static void keepValues(Map<String, Object> entry, Object raw, boolean provisional) {
		List<String> values = new ArrayList<String>();
		List<?> list = raw instanceof List ? (List<?>) raw : raw == null ? new ArrayList<Object>() : List.of(raw);
		for (Object value : list) {
			if (!textOf(value).isEmpty()) {
				values.add(textOf(value));
			}
		}
		if ("열림".equals(entry.get("status"))) {
			if (values.isEmpty()) {
				entry.remove("values");
			} else {
				entry.put("values", values);
			}
		} else if (!values.isEmpty() && entry.get("values") == null && !("답함".equals(entry.get("status")) && provisional)) {
			entry.put("values", values);
		}
	}

	private static String textOf(Object value) {
		return value == null ? "" : String.valueOf(value).strip();
	}

	/** id → 지금 적힌 답 */
	private static Map<Object, Object> answersOf(List<Map<String, Object>> ledger) {
		Map<Object, Object> answers = new LinkedHashMap<Object, Object>();
		for (Map<String, Object> entry : ledger) {
			answers.put(entry.get("id"), entry.get("answer"));
		}
		return answers;
	}

	/** 이번에 직접 답한 항목의 값은 임시안의 것이라 지운다 */
	private static void dropStaleValues(List<Map<String, Object>> ledger, Map<Object, Object> before) {
		for (Map<String, Object> entry : ledger) {
			if ("답함".equals(entry.get("status")) && !String.valueOf(entry.get("answer")).equals(String.valueOf(before.get(entry.get("id"))))) {
				entry.remove("values");
			}
		}
	}

	/** 항목 글 아래에 적힌 "==>> 답"입니다. 여러 줄이면 한 줄로 잇습니다. 없거나 비었으면 null */
	private static String answerIn(String text) {
		StringBuilder answer = null;
		for (String line : text.split("\n")) {
			Matcher matcher = ANSWER.matcher(line);
			if (answer == null && matcher.matches()) {
				answer = new StringBuilder(matcher.group(1).trim());
			} else if (answer != null) {
				answer.append(' ').append(line.trim());
			}
		}
		return answer == null || answer.toString().isBlank() ? null : answer.toString().trim();
	}

	/** 대상·종류로 알아볼 수 없는 항목은 문서에서 사라지면 함께 지운다(다시 쓴 글은 같은 것인지 알 수 없어서) */
	private static void dropGone(List<Map<String, Object>> ledger, String document, List<String> present) {
		for (int i = ledger.size() - 1; i >= 0; i--) {
			Map<String, Object> entry = ledger.get(i);
			if ("열림".equals(entry.get("status")) && String.valueOf(entry.get("key")).startsWith("text|")
					&& documentsOf(entry).contains(document) && !present.contains(entry.get("id"))) {
				documentsOf(entry).remove(document);
				if (documentsOf(entry).isEmpty()) {
					ledger.remove(i);
				}
			}
		}
	}

	/** 승인 의견의 "- 항목 / ==>> 답"을 차례로 반영한다 */
	private static void applyAnswers(List<Map<String, Object>> ledger, Keys keys, List<?> history) {
		if (history == null) {
			return;
		}
		for (Object one : history) {
			if (!(one instanceof Map) || ((Map<?, ?>) one).get("comment") == null) {
				continue;
			}
			Map<?, ?> decision = (Map<?, ?>) one;
			List<String[]> pairs = answers(String.valueOf(decision.get("comment")));
			// 직접 고른 답을 먼저 반영해야, 같은 전송의 '기본안대로'가 그것과 어긋나는지 볼 수 있다
			for (int round = 0; round < 2; round++) {
				for (String[] pair : pairs) {
					boolean byDefault = pair[1].contains("기본안") && pair[1].contains("대로");
					if (byDefault != (round == 1) || pair[1].contains("정하지 않습니다")) {
						continue;
					}
					Map<String, Object> entry = find(ledger, keys, pair[0]);
					if (entry == null) {
						continue;
					}
					if (byDefault) {
						if ("답함".equals(entry.get("status"))) {
							continue;
						}
						if (!hasDefault(entry)) {
							// 기본안이 없는 항목(고르는 질문)은 '기본안대로'로 정할 수 없다. 앞서 그렇게 적혔어도 다시 연다
							if ("기본안".equals(entry.get("status"))) {
								entry.put("status", "열림");
								entry.remove("answer");
								entry.remove("by");
								entry.remove("at");
							}
							continue;
						}
						if (hasExplicit(ledger, entry)) {
							entry.put("status", "열림");
							entry.put("conflict", Boolean.TRUE);
							continue;
						}
					}
					entry.put("status", byDefault ? "기본안" : "답함");
					entry.put("answer", pair[1]);
					entry.put("by", decision.get("approver"));
					entry.put("at", decision.get("at"));
					entry.remove("conflict");
				}
			}
		}
	}

	/** 항목에 기본안이 있는지. default 칸이 있으면 그 값이 비었는지로, 칸이 없으면 글로 본다 */
	static boolean hasDefault(Map<String, Object> entry) {
		if (entry.containsKey("default")) {
			return !textOf(entry.get("default")).isEmpty();
		}
		return hasDefault(String.valueOf(entry.get("text")));
	}

	/**
	 * <pre>
	 * default 칸이 없는 항목의 글에 기본안이 있는지. 글에 '(임시안)'이나 '기본안'이 있어야 있다(화면 sm-run.js의 hasDefault와 같은 규칙).
	 * 고르기만 하는 질문("(a) … (b) …")은 기본안이 없어 답하지 않으면 열린 채 다음 단계가 정한다.
	 * </pre>
	 */
	static boolean hasDefault(String text) {
		return text != null && (text.contains("(임시안)") || text.contains("기본안"));
	}

	private static List<String[]> answers(String comment) {
		List<String[]> found = new ArrayList<String[]>();
		String title = null;
		String[] current = null;
		for (String line : comment.split("\r?\n")) {
			Matcher answer = ANSWER.matcher(line);
			if (answer.matches() && title != null) {
				current = new String[] { title, answer.group(1).trim() };
				found.add(current);
			} else if (line.startsWith("- ")) {
				title = line.substring(2).trim();
				current = null;
			} else if (line.trim().isEmpty() || line.trim().startsWith("[")) {
				title = null;
				current = null;
			} else if (current != null) {
				current[1] = current[1] + " " + line.trim();
			}
		}
		return found;
	}

	private static Map<String, Object> find(List<Map<String, Object>> ledger, Keys keys, String title) {
		String text = title;
		Matcher matcher = ID.matcher(text.replace("*", ""));
		if (matcher.find()) {
			Map<String, Object> entry = byId(ledger, matcher.group(1));
			if (entry != null) {
				return entry;
			}
			text = text.replace("[" + matcher.group(1) + "]", "").trim();
		}
		return byKey(ledger, keys.key(text));
	}

	private static boolean hasExplicit(List<Map<String, Object>> ledger, Map<String, Object> entry) {
		Object about = entry.get("about");
		for (Map<String, Object> other : ledger) {
			if (other != entry && about != null && about.equals(other.get("about")) && "답함".equals(other.get("status"))) {
				return true;
			}
		}
		return false;
	}

	private static Map<String, Object> byId(List<Map<String, Object>> ledger, String id) {
		for (Map<String, Object> entry : ledger) {
			if (id != null && id.equals(entry.get("id"))) {
				return entry;
			}
		}
		return null;
	}

	private static Map<String, Object> byKey(List<Map<String, Object>> ledger, String key) {
		for (Map<String, Object> entry : ledger) {
			if (key.equals(entry.get("key"))) {
				return entry;
			}
		}
		return null;
	}

	private static String nextId(List<Map<String, Object>> ledger) {
		int max = 0;
		for (Map<String, Object> entry : ledger) {
			max = Math.max(max, Integer.parseInt(String.valueOf(entry.get("id")).substring(2)));
		}
		return String.format("D-%02d", Integer.valueOf(max + 1));
	}

	@SuppressWarnings("unchecked")
	private static List<Object> documentsOf(Map<String, Object> entry) {
		return (List<Object>) entry.get("documents");
	}

	private static String draw(String contents, Section section, List<Map<String, Object>> ledger, String document, String heading,
			String confirmedHeading) {
		StringBuilder open = new StringBuilder();
		StringBuilder done = new StringBuilder();
		for (Map<String, Object> entry : ledger) {
			if (!documentsOf(entry).contains(document)) {
				continue;
			}
			String text = String.valueOf(entry.get("text"));
			if ("열림".equals(entry.get("status"))) {
				open.append("- [").append(entry.get("id")).append("] ").append(text).append('\n');
				if (Boolean.TRUE.equals(entry.get("conflict"))) {
					open.append(CONFLICT_NOTE).append('\n');
				}
			} else if ("기록".equals(entry.get("status"))) {
				done.append("- [").append(entry.get("id")).append("] ").append(text).append('\n');
			} else {
				done.append("- [").append(entry.get("id")).append("] ").append(text.split("\n")[0]).append('\n').append("  - ")
					.append("기본안".equals(entry.get("status")) ? "기본안대로" : "답: " + entry.get("answer"))
					.append(entry.get("by") == null ? "" : " (" + entry.get("by") + ")").append('\n');
			}
		}
		StringBuilder block = new StringBuilder(section.headingLine).append("\n\n");
		if (!section.preamble.isEmpty()) {
			block.append(section.preamble).append("\n\n");
		}
		block.append(open.length() == 0 ? "없음\n" : open.toString());
		if (done.length() > 0) {
			block.append('\n').append(section.headingLine.replace(heading, confirmedHeading)).append("\n\n").append(done);
		}
		// 앞서 그린 '확정' 절을 먼저 빼고, 남은 글에서 열린 절을 새 글로 바꾼다
		List<String> lines = new ArrayList<String>(section.lines);
		Section old = Section.find(contents, confirmedHeading);
		if (old != null) {
			lines.subList(old.start, old.end).clear();
		}
		Section shown = Section.find(String.join("\n", lines), heading);
		StringBuilder result = new StringBuilder();
		for (String line : lines.subList(0, shown.start)) {
			result.append(line).append('\n');
		}
		result.append(block);
		if (shown.end < lines.size()) {
			result.append('\n').append(String.join("\n", lines.subList(shown.end, lines.size())));
		}
		String text = result.toString().stripTrailing() + "\n";
		return text;
	}

	private static String listing(List<Map<String, Object>> ledger, boolean omitOtherOpen) {
		StringBuilder text = new StringBuilder();
		for (Map<String, Object> entry : ledger) {
			if (omitOtherOpen && "열림".equals(entry.get("status")) && String.valueOf(entry.get("key")).startsWith("text|")) {
				continue;
			}
			text.append("- [").append(entry.get("id")).append("] (").append(entry.get("status"));
			if (entry.get("answer") != null) {
				text.append(": ").append(entry.get("answer"));
			}
			text.append(") ").append(entry.get("text")).append('\n');
		}
		return text.toString().strip();
	}

	/** 항목 글에서 대상과 '같은 질문' 열쇠를 읽는다 */
	private static final class Keys {

		private final Pattern about;
		private final List<Map<String, Object>> topics;

		Keys(String aboutPattern, List<Map<String, Object>> topics) {
			this.about = aboutPattern == null || aboutPattern.isBlank() ? null : Pattern.compile(aboutPattern);
			this.topics = topics == null ? new ArrayList<Map<String, Object>>() : topics;
		}

		String about(String text) {
			if (this.about == null) {
				return null;
			}
			Matcher matcher = this.about.matcher(text.split("\n")[0]);
			return matcher.find() ? matcher.group(1) : null;
		}

		/** 항목의 종류에 정해 둔 덧붙일 글. default가 있으면 '기본안: …', 아니면 note. 없으면 null */
		String note(String text) {
			String standing = this.standing(text);
			if (standing != null) {
				return "기본안: " + standing;
			}
			Object note = this.topicValue(text, "note");
			return note == null ? null : String.valueOf(note);
		}

		/** 항목의 종류에 정해 둔 기본안. 없으면 null */
		String standing(String text) {
			Object standing = this.topicValue(text, "default");
			return standing == null || String.valueOf(standing).isBlank() ? null : String.valueOf(standing).strip();
		}

		private Object topicValue(String text, String name) {
			String first = text.split("\n")[0].replace("*", "").trim();
			for (Map<String, Object> topic : this.topics) {
				if (topic.get(name) != null && Pattern.compile(String.valueOf(topic.get("pattern"))).matcher(first).find()) {
					return topic.get(name);
				}
			}
			return null;
		}

		String key(String text) {
			String first = text.split("\n")[0].replace("*", "").trim();
			for (Map<String, Object> topic : this.topics) {
				Matcher matcher = Pattern.compile(String.valueOf(topic.get("pattern"))).matcher(first);
				if (matcher.find()) {
					return topic.get("name") + "|" + matcher.group(1).trim();
				}
			}
			return "text|" + first.replace("(임시안)", "").replaceAll("\\s+", "");
		}
	}

	/** 문서에서 제목 아래의 절 */
	private static final class Section {

		List<String> lines;
		int start;
		int end;
		String headingLine;
		String preamble;
		boolean table;
		final List<String> items = new ArrayList<String>();
		final List<String> records = new ArrayList<String>();

		static Section find(String contents, String heading) {
			List<String> lines = new ArrayList<String>(List.of(contents.split("\r?\n", -1)));
			boolean fenced = false;
			int start = -1;
			int level = 0;
			int end = lines.size();
			for (int i = 0; i < lines.size(); i++) {
				if (lines.get(i).startsWith("```")) {
					fenced = !fenced;
				}
				Matcher matcher = HEADING.matcher(lines.get(i));
				if (fenced || !matcher.matches()) {
					continue;
				}
				if (start < 0 && matcher.group(2).contains(heading)) {
					start = i;
					level = matcher.group(1).length();
				} else if (start >= 0 && matcher.group(1).length() <= level) {
					end = i;
					break;
				}
			}
			if (start < 0) {
				return null;
			}
			Section section = new Section();
			section.lines = lines;
			section.start = start;
			section.end = end;
			section.headingLine = lines.get(start);
			section.read(lines.subList(start + 1, end));
			return section;
		}

		private void read(List<String> body) {
			StringBuilder before = new StringBuilder();
			StringBuilder item = null;
			boolean none = false;
			for (String line : body) {
				if (line.trim().startsWith("|")) {
					this.table = true;
				}
				Matcher matcher = ITEM_START.matcher(line);
				if (matcher.matches()) {
					this.add(item, none);
					item = new StringBuilder(matcher.group(1).trim());
				} else if (item != null && (line.startsWith(" ") || line.startsWith("\t"))) {
					item.append('\n').append(line);
				} else {
					this.add(item, none);
					item = null;
					none = none || line.trim().startsWith("없음");
					if (!line.trim().isEmpty() && !line.trim().startsWith("없음")) {
						before.append(line).append('\n');
					}
				}
			}
			this.add(item, none);
			this.preamble = before.toString().strip();
		}

		private void add(StringBuilder item, boolean none) {
			if (item == null || item.toString().startsWith("없음")) {
				return;
			}
			String text = item.toString().stripTrailing();
			if (none && !(text.contains("(임시안)") && text.contains("다른 안"))) {
				this.records.add(text);
			} else {
				this.items.add(text);
			}
		}
	}
}
