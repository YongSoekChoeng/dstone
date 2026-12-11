package net.dstone.ai.runtime.agent;

import java.util.ArrayList;
import java.util.List;

/**
 * <pre>
 * Agent 호출 한 번 안에서 부른 Tool과 그 결과를 짧게 적어 두는 장부입니다.
 *
 * 왜 필요한가:
 * 검증 Agent는 Tool을 수십 번 쓰고 마지막에 JSON 답을 냅니다. 그 마지막 한 단계가 실패하면(같은 호출 되풀이로 중단, 답이 JSON이 아님)
 * 앞서 7분 동안 확인한 것이 모두 사라졌습니다(2026-12-12 testVueApp I3 2회차, 3회차).
 * 이 장부가 있으면 execution.salvage가 켜진 Agent는 Tool 없이 한 번 더 불러서, 여기까지 본 것만으로 답을 만들 수 있습니다.
 *
 * 크기를 묶어 둡니다. 한 줄마다 인자와 결과를 잘라 적고, 전체가 한도를 넘으면 오래된 줄부터 버립니다.
 * 이 클래스는 Spring 빈이 아닙니다. Agent를 부를 때마다 AgentExecutor가 새로 만듭니다.
 * </pre>
 */
public class ToolCallLog {

	/** 인자 한 줄의 최대 글자 수 */
	static final int ARGS_MAX = 300;
	/** 결과 한 줄의 최대 글자 수 */
	static final int RESULT_MAX = 500;
	/** 장부 전체의 최대 글자 수. 넘으면 오래된 줄부터 버립니다 */
	static final int TOTAL_MAX = 40000;

	private final List<String> lines = new ArrayList<String>();
	private int total;
	private int dropped;

	/**
	 * 호출 하나를 적습니다.
	 *
	 * @param toolName Tool 이름
	 * @param args     모델이 준 인자(JSON 글자)
	 * @param result   Tool이 돌려준 결과. 아직 모르면(중단된 호출) null
	 */
	public synchronized void add(String toolName, String args, String result) {
		StringBuilder line = new StringBuilder();
		line.append(this.lines.size() + this.dropped + 1).append(". ").append(toolName).append(" ").append(cut(args, ARGS_MAX));
		line.append("\n   → ").append(result == null ? "(결과 없음)" : cut(result, RESULT_MAX));
		String text = line.toString();
		this.lines.add(text);
		this.total += text.length();
		while (this.total > TOTAL_MAX && this.lines.size() > 1) {
			this.total -= this.lines.remove(0).length();
			this.dropped++;
		}
	}

	/** 적힌 호출이 하나라도 있는가 */
	public synchronized boolean isEmpty() {
		return this.lines.isEmpty();
	}

	/** 적힌 호출 수(버린 것 제외) */
	public synchronized int size() {
		return this.lines.size();
	}

	/** 프롬프트에 붙일 글입니다. 오래된 줄을 버렸으면 그 사실을 앞에 적습니다. */
	public synchronized String digest() {
		StringBuilder text = new StringBuilder();
		if (this.dropped > 0) {
			text.append("(앞의 ").append(this.dropped).append("건은 길어서 생략)\n");
		}
		for (String line : this.lines) {
			text.append(line).append("\n");
		}
		return text.toString();
	}

	private static String cut(String text, int max) {
		if (text == null) {
			return "";
		}
		String oneLine = text.replace("\r", " ").replace("\n", " ").trim();
		return oneLine.length() > max ? oneLine.substring(0, max) + "…" : oneLine;
	}
}
