package net.dstone.ai.sm.request;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import net.dstone.common.utils.StringUtil;

/**
 * <pre>
 * 요청 내용으로 00.request.md를 만듭니다. 문서의 모양을 LLM이 아니라 여기서 정해, 누가 어떻게 써도 같은 형식이 나옵니다.
 *
 * - "## 프로젝트ID"와 "## 현업요청"은 sm-workflow가 읽는 절이라 이름을 바꾸지 않습니다.
 * - 확인하지 않은 추정 칸은 넣지 않습니다.
 * - 사용자가 쓴 글의 "#" 제목이 문서의 절과 섞이지 않게 막습니다.
 * </pre>
 */
public final class SmDocumentWriter {

	/** 첨부 하나에서 문서에 옮기는 글자 수 상한 */
	private static final int ATTACHMENT_CHARS = 3000;

	private SmDocumentWriter() {
	}

	/**
	 * @param projectId   프로젝트ID
	 * @param title       요청 제목
	 * @param content     요청 내용(SmContent 모양)
	 * @param attachments 첨부(itemId, fileName, contentText)
	 * @param feedback    전산 담당자의 질문과 답(itemId, question, answer)
	 */
	public static String write(String projectId, String title, Map<String, Object> content, List<Map<String, Object>> attachments, List<Map<String, Object>> feedback) {
		StringBuilder doc = new StringBuilder();
		doc.append("## 프로젝트ID\n").append(projectId).append("\n\n");
		doc.append("## 현업요청\n\n");
		doc.append("### 요청 제목\n").append(oneLine(title)).append("\n");
		List<String> unknown = new ArrayList<String>();
		for (Map<String, Object> item : SmContent.items(content)) {
			if (SmContent.isBlank(item)) {
				continue;
			}
			String id = SmContent.text(item.get("id"));
			String name = oneLine(SmContent.text(item.get("name")));
			doc.append("\n### ").append(id).append(StringUtil.isEmpty(name) ? "" : " " + name).append("\n");
			String free = SmContent.text(item.get("free")).trim();
			if (!StringUtil.isEmpty(free)) {
				doc.append("\n작성자 원문\n\n").append(quote(free));
			}
			for (Map.Entry<String, String> field : SmContent.FIELDS.entrySet()) {
				Map<String, Object> value = SmContent.field(item, field.getKey());
				if (value == null || SmContent.ASSUMED.equals(value.get("status"))) {
					continue;
				}
				String text = SmContent.text(value.get("text"));
				line(doc, field.getValue(), text);
				if (text.startsWith("미정")) {
					unknown.add(id + " " + field.getValue());
				}
			}
			for (Map<String, Object> extra : SmContent.extra(item)) {
				if (!StringUtil.isEmpty(SmContent.text(extra.get("text")).trim())) {
					line(doc, oneLine(SmContent.text(extra.get("label"))), SmContent.text(extra.get("text")));
				}
			}
			for (Map<String, Object> one : feedback) {
				if (id.equals(one.get("itemId")) && one.get("answer") != null) {
					line(doc, "추가 확인", "질문: " + one.get("question") + "\n답: " + one.get("answer"));
				}
			}
		}
		for (Map<String, Object> one : feedback) {
			if (SmContent.find(content, SmContent.text(one.get("itemId"))) == null && one.get("answer") != null) {
				doc.append("\n### 추가 확인\n");
				line(doc, "질문", SmContent.text(one.get("question")));
				line(doc, "답", SmContent.text(one.get("answer")));
			}
			if (one.get("answer") == null) {
				unknown.add("답변 대기: " + oneLine(SmContent.text(one.get("question"))));
			}
		}
		if (!unknown.isEmpty()) {
			doc.append("\n### 미확인 사항\n");
			for (String one : unknown) {
				doc.append("- ").append(one).append("\n");
			}
		}
		if (!attachments.isEmpty()) {
			doc.append("\n### 첨부 내용\n");
			for (Map<String, Object> attachment : attachments) {
				String itemId = SmContent.text(attachment.get("itemId"));
				doc.append("\n").append(StringUtil.isEmpty(itemId) ? "" : itemId + " · ").append(oneLine(SmContent.text(attachment.get("fileName"))));
				String text = SmContent.text(attachment.get("contentText")).trim();
				if (StringUtil.isEmpty(text)) {
					doc.append(" (읽은 내용 없음)\n");
					continue;
				}
				boolean image = SmContent.text(attachment.get("mediaType")).startsWith("image/");
				doc.append(image ? " (AI가 이미지에서 읽은 내용)" : "").append("\n\n");
				doc.append(quote(text.length() > ATTACHMENT_CHARS ? text.substring(0, ATTACHMENT_CHARS) + "\n…(뒷부분 생략)" : text));
			}
		}
		return doc.toString();
	}

	/** "- **이름**: 값". 여러 줄이면 둘째 줄부터 들여 씁니다. */
	private static void line(StringBuilder doc, String label, String text) {
		String[] lines = text.trim().split("\r?\n");
		doc.append("- **").append(label).append("**: ").append(escape(lines[0])).append("\n");
		for (int i = 1; i < lines.length; i++) {
			doc.append("  ").append(escape(lines[i])).append("\n");
		}
	}

	private static String quote(String text) {
		StringBuilder quoted = new StringBuilder();
		for (String line : text.split("\r?\n")) {
			quoted.append("> ").append(line).append("\n");
		}
		return quoted.toString();
	}

	/** 제목(#)이나 밑줄 제목(===, ---)으로 읽히지 않게 앞에 \를 붙입니다. */
	private static String escape(String line) {
		String head = line.stripLeading();
		return head.startsWith("#") || head.startsWith("===") || head.startsWith("---") ? "\\" + head : line;
	}

	private static String oneLine(String text) {
		return escape(text.replaceAll("[\r\n]+", " ").trim());
	}

}
