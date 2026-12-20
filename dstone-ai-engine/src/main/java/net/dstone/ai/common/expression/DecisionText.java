package net.dstone.ai.common.expression;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.Matcher;
import java.util.LinkedHashMap;
import java.util.ArrayList;

import net.dstone.common.utils.StringUtil;

/**
 * <pre>
 * 실행 중에 내려진 결정(APPROVAL의 승인, SUPERVISOR의 판정)을 Agent가 읽을 글로 바꿉니다.
 * ${arrival}과 ${decisions}를 값 전체로 읽을 때 이 글이 들어갑니다(ContextResolver).
 *
 * 결정 하나의 모양(WorkFlowContext.recordDecision()이 만듭니다):
 *   { step, name, kind, decision, approver, comment, to, at }
 *
 * 글 모양:
 *   설계 승인(step11)의 결정: 재설계 (승인자 local)
 *   의견:
 *   1. 메뉴 URL ...
 * </pre>
 */
public final class DecisionText {

	/** 결정 목록 글에서 결정 하나가 시작하는 줄. 예) [2] 영향도 분석 승인(step09)의 결정: 승인 (승인자 local) */
	private static final Pattern HEAD = Pattern.compile("^\\[\\d+\\] .*\\(\\S+\\)의 (?:결정|판정): (.*?)(?: \\(승인자 (.*)\\))?$");

	private DecisionText() {
	}

	/**
	 * 결정 하나를 글로 바꿉니다. 값이 없으면 null입니다.
	 *
	 * @param decision 결정 기록 하나
	 */
	public static String of(Map<?, ?> decision) {
		if (decision == null) {
			return null;
		}
		StringBuilder text = new StringBuilder();
		Object name = decision.get("name");
		Object step = decision.get("step");
		text.append(StringUtil.isEmpty(name == null ? null : name.toString()) ? step : name + "(" + step + ")");
		boolean verdict = "SUPERVISOR".equals(String.valueOf(decision.get("kind")));
		text.append(verdict ? "의 판정: " : "의 결정: ").append(decision.get("decision"));
		Object approver = decision.get("approver");
		if (approver != null && !StringUtil.isEmpty(approver.toString())) {
			text.append(" (승인자 ").append(approver).append(")");
		}
		Object comment = decision.get("comment");
		if (comment != null && !StringUtil.isEmpty(comment.toString().strip())) {
			text.append("\n").append(verdict ? "사유:" : "의견:").append("\n").append(comment.toString().strip());
		}
		return text.toString();
	}

	/**
	 * 결정 목록을 오래된 것부터 번호를 붙여 글로 바꿉니다. 목록이 비었으면 null입니다.
	 *
	 * @param decisions 결정 기록 목록
	 */
	public static String of(List<?> decisions) {
		if (decisions == null || decisions.isEmpty()) {
			return null;
		}
		StringBuilder text = new StringBuilder();
		int no = 1;
		for (Object decision : decisions) {
			if (!(decision instanceof Map<?, ?> record)) {
				continue;
			}
			if (text.length() > 0) {
				text.append("\n\n");
			}
			text.append("[").append(no++).append("] ").append(of(record));
		}
		return text.length() == 0 ? null : text.toString();
	}

	/**
	 * <pre>
	 * of(List)가 만든 글을 다시 결정 목록으로 바꿉니다. 각 항목은 {decision, approver, comment}이고, 글에 없는 값은 넣지 않습니다.
	 * ${decisions}는 글로 풀려서 Tool에 가므로, 결정에서 답을 찾아야 하는 Tool이 씁니다.
	 * </pre>
	 *
	 * @param text ${decisions}를 푼 글
	 */
	public static List<Map<String, Object>> parse(String text) {
		List<Map<String, Object>> decisions = new ArrayList<Map<String, Object>>();
		Map<String, Object> current = null;
		StringBuilder comment = null;
		for (String line : text == null ? new String[0] : text.split("\r?\n")) {
			Matcher head = HEAD.matcher(line);
			if (head.matches()) {
				close(current, comment);
				current = new LinkedHashMap<String, Object>();
				current.put("decision", head.group(1));
				if (head.group(2) != null) {
					current.put("approver", head.group(2));
				}
				decisions.add(current);
				comment = null;
			} else if (current != null && comment == null) {
				if ("의견:".equals(line) || "사유:".equals(line)) {
					comment = new StringBuilder();
				}
			} else if (comment != null) {
				comment.append(line).append('\n');
			}
		}
		close(current, comment);
		return decisions;
	}

	private static void close(Map<String, Object> decision, StringBuilder comment) {
		if (decision != null && comment != null) {
			decision.put("comment", comment.toString().strip());
		}
	}

}
