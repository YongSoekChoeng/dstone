package net.dstone.ai.tools.build;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * <pre>
 * 브라우저 조작 코드를 browser_run_code_unsafe에 넘길 (page) 함수로 감싸고, 돌아온 글에서 결과를 읽습니다(replayChecks, browserRunSteps).
 *
 * 대화 상자는 페이지 안의 window.alert·confirm·prompt를 잠시 바꿔 받습니다. 브라우저의 진짜 대화 상자가 뜨면 Playwright MCP가
 * 코드의 결과를 버리고 '대화 상자 상태'로 돌아와 다음 호출까지 막히기 때문입니다. 받은 문구는 sessionStorage에 모아 화면이 바뀌어도 남깁니다.
 * 바꾼 것은 조작과 뒤따르는 요청이 끝난 뒤 되돌립니다. 조작 중에 화면이 통째로 바뀐 뒤 뜨는 대화 상자는 받지 못합니다.
 * </pre>
 */
final class BrowserCode {

	private static final ObjectMapper JSON = new ObjectMapper();

	/** 코드가 돌려준 값이 실리는 곳의 머리 */
	private static final String RESULT_MARKER = "### Result";
	/** 진짜 대화 상자가 떠서 조작이 끝나지 않았을 때 MCP가 붙이는 머리 */
	static final String MODAL_MARKER = "### Modal state";

	private static final String INSTALL = "const __install = (answers) => {\n"
		+ "  sessionStorage.setItem('__dstoneAnswers', JSON.stringify(answers));\n"
		+ "  sessionStorage.setItem('__dstoneDialogs', '[]');\n"
		+ "  if (window.__dstoneOrig) return;\n"
		+ "  window.__dstoneOrig = [window.alert, window.confirm, window.prompt];\n"
		+ "  const take = (type, message) => {\n"
		+ "    const waiting = JSON.parse(sessionStorage.getItem('__dstoneAnswers') || '[]');\n"
		+ "    const seen = JSON.parse(sessionStorage.getItem('__dstoneDialogs') || '[]');\n"
		+ "    const answer = waiting.shift();\n"
		+ "    sessionStorage.setItem('__dstoneAnswers', JSON.stringify(waiting));\n"
		+ "    seen.push({type: type, message: String(message), answered: !!answer, accept: !!(answer && answer.accept)});\n"
		+ "    sessionStorage.setItem('__dstoneDialogs', JSON.stringify(seen));\n"
		+ "    return answer;\n"
		+ "  };\n"
		+ "  window.alert = (m) => { take('alert', m); };\n"
		+ "  window.confirm = (m) => { const a = take('confirm', m); return !!(a && a.accept); };\n"
		+ "  window.prompt = (m, v) => { const a = take('prompt', m); return a && a.accept ? (a.text !== undefined ? a.text : (v || '')) : null; };\n"
		+ "};\n"
		+ "const __restore = () => {\n"
		+ "  if (!window.__dstoneOrig) return;\n"
		+ "  [window.alert, window.confirm, window.prompt] = window.__dstoneOrig;\n"
		+ "  delete window.__dstoneOrig;\n"
		+ "};\n";

	/** 코드를 실행해 읽은 것 */
	static final class Outcome {
		String value;
		String url;
		List<Map<String, Object>> dialogs = new ArrayList<Map<String, Object>>();
		List<String> consoleErrors = new ArrayList<String>();
	}

	private BrowserCode() {
	}

	/**
	 * <pre>
	 * 조작 코드를 (page) 함수로 감쌉니다. 요소를 기다리는 시간을 짧게 걸어 선택자가 안 맞으면 빨리 실패하게 하고, 끝나면 되돌립니다.
	 * </pre>
	 *
	 * @param body       실행할 문장(호출하는 쪽이 검사한 것)
	 * @param answers    대화 상자에 차례로 할 응답({accept, text}). 없으면 빈 목록
	 * @param timeoutMs  요소를 기다리는 시간
	 * @param restoreMs  끝난 뒤 되돌릴 시간
	 * @param valueOf    조작한 칸의 지금 값을 읽을 locator 식(page로 시작). 없으면 null
	 */
	static String wrap(String body, List<Map<String, Object>> answers, int timeoutMs, int restoreMs, String valueOf) throws JsonProcessingException {
		StringBuilder code = new StringBuilder("async (page) => {\n");
		code.append("page.setDefaultTimeout(").append(timeoutMs).append(");\n");
		code.append("const __answers = ").append(JSON.writeValueAsString(answers)).append(";\n");
		code.append(INSTALL);
		code.append("let __pending = 0;\n");
		code.append("const __errors = [];\n");
		code.append("const __up = () => { __pending++; };\n");
		code.append("const __down = () => { __pending--; };\n");
		code.append("const __console = (m) => { if (m.type() === 'error') __errors.push(m.text().slice(0, 200)); };\n");
		code.append("page.on('request', __up); page.on('requestfinished', __down); page.on('requestfailed', __down); page.on('console', __console);\n");
		code.append("try {\n");
		code.append("for (const f of page.frames()) await f.evaluate(__install, __answers).catch(() => {});\n");
		code.append(body).append("\n");
		code.append("await page.waitForTimeout(100);\n");
		code.append("for (let i = 0; i < 50 && __pending > 0; i++) await page.waitForTimeout(100);\n");
		code.append("await page.waitForTimeout(200);\n");
		code.append("let __value = null;\n");
		if (valueOf != null) {
			code.append("try { __value = await ").append(valueOf)
				.append(".evaluate((e) => e.options ? (e.options[e.selectedIndex] || {}).text : (e.value !== undefined ? e.value : e.textContent), undefined, {timeout: 1000}); } catch (e) {}\n");
		}
		code.append("const __dialogs = await page.evaluate(() => JSON.parse(sessionStorage.getItem('__dstoneDialogs') || '[]')).catch(() => []);\n");
		code.append("return {value: __value, url: page.url(), dialogs: __dialogs, consoleErrors: __errors};\n");
		code.append("} finally {\n");
		code.append("for (const f of page.frames()) await f.evaluate(__restore).catch(() => {});\n");
		code.append("page.off('request', __up); page.off('requestfinished', __down); page.off('requestfailed', __down); page.off('console', __console);\n");
		code.append("page.setDefaultTimeout(").append(restoreMs).append(");\n");
		code.append("}\n}");
		return code.toString();
	}

	/** 대화 상자 응답 하나 */
	static Map<String, Object> answer(boolean accept, String text) {
		Map<String, Object> answer = new LinkedHashMap<String, Object>();
		answer.put("accept", Boolean.valueOf(accept));
		if (text != null) {
			answer.put("text", text);
		}
		return answer;
	}

	/**
	 * 결과 글의 "### Result" 아래 JSON을 읽습니다. 없거나 읽을 수 없으면 빈 결과입니다.
	 *
	 * @param body Tool 결과의 글
	 */
	@SuppressWarnings("unchecked")
	static Outcome read(String body) {
		Outcome outcome = new Outcome();
		int marker = body == null ? -1 : body.indexOf(RESULT_MARKER);
		if (marker < 0) {
			return outcome;
		}
		int end = body.indexOf("\n###", marker + RESULT_MARKER.length());
		String json = body.substring(marker + RESULT_MARKER.length(), end < 0 ? body.length() : end).trim();
		try {
			Map<String, Object> value = JSON.readValue(json, Map.class);
			outcome.value = value.get("value") == null ? null : String.valueOf(value.get("value"));
			outcome.url = value.get("url") == null ? null : String.valueOf(value.get("url"));
			if (value.get("dialogs") instanceof List<?> dialogs) {
				for (Object one : dialogs) {
					if (one instanceof Map<?, ?> dialog) {
						outcome.dialogs.add((Map<String, Object>) dialog);
					}
				}
			}
			if (value.get("consoleErrors") instanceof List<?> errors) {
				for (Object one : errors) {
					outcome.consoleErrors.add(String.valueOf(one));
				}
			}
		} catch (JsonProcessingException e) {
			// 모양이 다르면 읽은 것이 없는 것으로 봅니다.
		}
		return outcome;
	}
}
