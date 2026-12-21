package net.dstone.ai.tools.build;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.Environment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.consts.Constants;
import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.runtime.tool.ToolExecutor;
import net.dstone.ai.tools.build.testserver.TestServerRegistry;
import net.dstone.ai.tools.db.DbQueryTool;
import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * 지난 회차에 한 확인 절차(테스트 서버에서 성공한 쓰기·조회·브라우저 조작·대화 상자 응답의 기록)를 한 번에 다시 해 봅니다.
 *
 * 기록은 TestServerWritesTool.saveTestServerWrites가 남긴 파일(filePath)에 있고, 한 행동(item)의 것만 차례대로 실행합니다.
 * - 쓰기(write): dbWrite와 같은 검사·상한으로 실행합니다. 지금 DB에 같은 문장이 이미 적용돼 있으면 건너뜁니다(중복 방지).
 * - 조회(read): dbQuery와 같은 길로 실행합니다(결과 행 상한 그대로). 결과는 Agent가 관측으로 씁니다.
 * - 브라우저(browser): 브라우저 MCP가 그 조작 결과에 적어 준 Playwright 코드를 같은 실행의 브라우저 접속에서 다시 실행합니다.
 *   코드는 browser_run_code_unsafe로 부르는데, 이 Tool은 Agent에게 주지 않고(MCP 정의의 engineOnlyTools) 이 Tool 안에서만 부릅니다.
 *   실행하기 전에 코드를 검사합니다: 테스트 서버 말고 다른 주소(goto, URL 글자)가 있거나 모듈·프로세스를 부르는 글이 있으면 그 단계는 실패입니다.
 *   기록에 있던 테스트 서버 주소 자리({{testServer}})는 지금 서버 주소로 바꿉니다. 비밀값 자리표시자(${secret:...})는 엔진이 부를 때 바꿉니다.
 * - 대화 상자(dialog): 그 앞의 조작이 대화 상자를 띄운 것이므로 앞 조작을 실행할 때 같은 코드 안에 응답 처리를 미리 걸어 둡니다.
 *   (기록은 조작 → 대화 상자 응답 순서인데, 응답은 조작이 끝나기 전에 걸려 있어야 합니다.)
 * 첫 실패에서 멈추고, 실행한 단계는 이번 회차의 기록으로 다시 적습니다(다음 회차 기록이 한 벌로 이어지도록. 이 항목의 이전 기록은 바뀝니다).
 * 서버가 없거나 기록이 없으면 그렇다고 돌려줍니다. 바깥(DB·브라우저)을 바꾸므로 @ReplaySafe를 붙이지 않습니다.
 *
 * 결과: {found, ok, steps:[{n, kind, ok, skipped?, error?, rows?}], failedAt, snapshot(마지막 화면, 길이 상한), message}
 * </pre>
 */
@AiTool
public class ReplayChecksTool extends BaseObject {

	private static final ObjectMapper JSON = new ObjectMapper();

	/** 단계 하나의 조회 결과 글자 수 상한 */
	private static final int MAX_ROWS_CHARS = 5000;
	/** 마지막 화면 글자 수 상한 */
	private static final int MAX_SNAPSHOT_CHARS = 12000;
	private static final int MAX_ERROR_CHARS = 400;

	private static final String RUN_CODE = "browser_run_code_unsafe";

	/** 설정(test-server.replay-timeout-ms)이 없을 때, 재생하는 동안 요소를 기다리는 시간(ms) */
	static final int DEFAULT_REPLAY_TIMEOUT_MS = 5000;
	/** 설정(test-server.replay-timeout-restore-ms)이 없을 때, 재생이 끝나면 되돌릴 기본 대기 시간(ms). Playwright 기본값 */
	static final int DEFAULT_REPLAY_TIMEOUT_RESTORE_MS = 30000;

	private static final Pattern URL_TEXT = Pattern.compile("(?i)(?:https?|file|ftp|wss?)://[^\\s'\"`)\\\\<>]+");
	private static final Pattern GOTO_CALL = Pattern.compile("\\.goto\\s*\\(\\s*([^)]*)\\)");
	private static final Pattern GOTO_LITERAL = Pattern.compile("^\\s*(['\"`])([^'\"`]*)\\1\\s*(?:,.*)?$", Pattern.DOTALL);
	private static final Pattern FORBIDDEN = Pattern.compile(
		"\\brequire\\s*\\(|\\bimport\\s*\\(|\\bprocess\\s*\\.|\\bchild_process\\b|\\beval\\s*\\(|\\bnew\\s+Function\\b|\\bglobalThis\\b|\\.constructor\\b");

	@Autowired
	private TestServerService service;

	@Autowired
	private TestServerRegistry registry;

	@Autowired
	private DbQueryTool dbQueryTool;

	@Autowired
	private Environment environment;

	/** TOOL step용 Tool 실행기는 ConfigTool을 거쳐 이 Tool이 든 목록으로 되돌아오므로(순환), 처음 쓸 때 가져옵니다. */
	@Lazy
	@Autowired
	private ToolExecutor toolExecutor;

	@Tool(description = "지난 회차에 한 확인 절차(재료 만들기 SQL, 조회, 브라우저 조작, 대화 상자 응답)의 기록 파일에서 이 행동(item)의 것을 차례대로 한 번에 다시 실행한다. "
		+ "단계마다 성공 여부, 첫 실패 지점, 조회 결과, 마지막 화면(snapshot)을 돌려준다. 이미 DB에 적용된 재료 SQL은 건너뛴다. "
		+ "테스트 서버를 먼저 띄운 뒤(startTestServer) 부른다. 돌려받은 결과를 이번 회차의 관측으로 판정하고, 실패했거나 관측이 모자라면 실패 지점부터 평소대로 이어서 확인한다.")
	public Map<String, Object> replayChecks(
			@ToolParam(description = "지난 회차 기록 파일의 절대경로") String filePath,
			@ToolParam(description = "다시 실행할 행동의 id(기록의 item)") String item,
			@ToolParam(description = "프로젝트ID") String projectId,
			@ToolParam(required = false, description = "테스트 서버를 띄운 리비전. 주면 그 리비전의 서버만 쓴다") String revision,
			ToolContext toolContext) {
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		List<Map<String, Object>> steps = new ArrayList<Map<String, Object>>();
		result.put("found", Boolean.FALSE);
		result.put("ok", Boolean.FALSE);
		result.put("steps", steps);
		result.put("failedAt", null);
		if (item == null || item.isBlank() || filePath == null || filePath.isBlank()) {
			result.put("message", "filePath와 item을 모두 줘야 합니다.");
			return result;
		}
		StepRef stepRef = StepRef.from(toolContext);
		String key = TestServerService.keyOf(stepRef, projectId);
		Map<String, Object> endpoint = this.service.endpoint(key, revision);
		if (endpoint == null) {
			result.put("message", "떠 있는 테스트 서버가 없습니다. startTestServer를 먼저 부른 뒤 다시 부르세요.");
			return result;
		}
		String url = String.valueOf(endpoint.get("url"));
		String origin = TestServerRegistry.originOf(url);
		List<String> aliases = this.stringList(endpoint.get("aliases"));
		if (origin == null || aliases.isEmpty()) {
			result.put("message", "테스트 서버 주소나 테스트 DB 별칭을 알 수 없습니다.");
			return result;
		}
		String[] problem = new String[] { "" };
		List<Map<String, Object>> records = this.recordsOf(TestServerWritesTool.readRecord(filePath, problem), item.trim());
		if (records.isEmpty()) {
			result.put("message", problem[0].isEmpty() ? "이 행동(" + item.trim() + ")의 기록이 없습니다. 평소대로 확인하세요." : problem[0]);
			return result;
		}
		result.put("found", Boolean.TRUE);

		List<String> appliedSql = new ArrayList<String>();
		for (Map<String, Object> done : this.service.writes(key, revision)) {
			appliedSql.add(String.valueOf(done.get("sql")).trim());
		}
		String home = new TreeSet<String>(aliases).first();
		String caller = this.callerOf(toolContext);
		// 이 항목의 이전 기록은 이번 재생의 기록으로 바꿉니다(실행한 단계가 차례대로 다시 적힘).
		if (stepRef != null) {
			this.registry.detachItem(aliases, stepRef.stepId(), item.trim());
		}

		boolean browserRan = false;
		int failedAt = 0;
		int readFailures = 0;
		int consumedUntil = -1;
		List<Map<String, Object>> pendingDialogs = new ArrayList<Map<String, Object>>();
		for (int index = 0; index < records.size() && failedAt == 0; index++) {
			Map<String, Object> record = records.get(index);
			int number = index + 1;
			String kind = String.valueOf(record.get("kind"));
			Map<String, Object> step = new LinkedHashMap<String, Object>();
			step.put("n", Integer.valueOf(number));
			step.put("kind", kind);
			steps.add(step);
			String error = null;
			if (TestServerRegistry.KIND_DIALOG.equals(kind)) {
				if (index > consumedUntil) {
					pendingDialogs.add(record);
					step.put("note", "다음 브라우저 조작과 함께 처리");
				} else {
					step.put("note", "앞 조작에 묶어 처리");
				}
				step.put("ok", Boolean.TRUE);
				continue;
			}
			if (TestServerRegistry.KIND_BROWSER.equals(kind)) {
				List<Map<String, Object>> dialogs = new ArrayList<Map<String, Object>>(pendingDialogs);
				pendingDialogs.clear();
				int next = index + 1;
				while (next < records.size() && TestServerRegistry.KIND_DIALOG.equals(String.valueOf(records.get(next).get("kind")))) {
					dialogs.add(records.get(next));
					next++;
				}
				consumedUntil = next - 1;
				error = this.replayBrowser(record, dialogs, origin, caller, stepRef, home);
				if (error == null) {
					browserRan = true;
					this.registry.markOpened(stepRef);
				}
			} else if (TestServerRegistry.KIND_READ.equals(kind)) {
				error = this.replayRead(record, aliases, stepRef, step);
			} else if (TestServerRegistry.KIND_WRITE.equals(kind)) {
				step.put("kind", TestServerRegistry.KIND_WRITE);
				error = this.replayWrite(record, aliases, appliedSql, stepRef, toolContext, step);
			} else {
				error = "알 수 없는 기록 종류: " + kind;
			}
			if (error == null) {
				step.put("ok", Boolean.TRUE);
			} else if (TestServerRegistry.KIND_READ.equals(kind)) {
				// 읽기는 상태를 바꾸지 않으므로 실패해도 그 단계만 실패로 적고 다음 단계로 갑니다.
				step.put("ok", Boolean.FALSE);
				step.put("error", error);
				readFailures++;
			} else {
				step.put("ok", Boolean.FALSE);
				step.put("error", error);
				failedAt = number;
			}
		}
		result.put("ok", Boolean.valueOf(failedAt == 0 && readFailures == 0));
		int firstFailure = failedAt;
		if (firstFailure == 0 && readFailures > 0) {
			for (Map<String, Object> done : steps) {
				if (Boolean.FALSE.equals(done.get("ok"))) {
					firstFailure = ((Integer) done.get("n")).intValue();
					break;
				}
			}
		}
		result.put("failedAt", firstFailure == 0 ? null : Integer.valueOf(firstFailure));
		if (browserRan) {
			result.put("snapshot", this.snapshot(caller, stepRef));
		}
		result.put("message", failedAt == 0 && readFailures > 0
			? "기록 " + records.size() + "단계를 끝까지 다시 실행했지만 조회 " + readFailures + "건이 실패했습니다(steps의 ok:false). 읽기는 상태를 바꾸지 않아 멈추지 않고 이어 갔습니다. 성공한 단계의 결과는 이번 관측으로 쓰고, 실패한 조회만 평소대로 다시 확인하세요."
			: failedAt == 0
			? "기록 " + records.size() + "단계를 모두 다시 실행했습니다. 조회 결과와 마지막 화면(snapshot)을 이번 관측으로 판정하세요. 기준을 판정하기에 모자라면 그 부분만 평소대로 확인하세요."
			: failedAt + "번째 단계에서 멈췄습니다. 앞 단계는 실행됐으니 거기까지는 다시 하지 말고 이 지점부터 평소대로 이어서 확인하세요(화면은 마지막 상태 그대로입니다).");
		this.logSummary(item.trim(), records, steps, Boolean.TRUE.equals(result.get("ok")), result.get("failedAt"));
		return result;
	}

	/**
	 * <pre>
	 * 재실행 결과를 INFO 로그 한 줄로 남깁니다.
	 * 오류 글은 결과(steps)에 이미 가림 처리·길이 제한을 거쳐 담긴 값만 씁니다.
	 * 브라우저 코드는 기록 그대로(비밀값은 ${secret:...} 자리표시자) 앞부분만 적습니다.
	 * </pre>
	 */
	private void logSummary(String item, List<Map<String, Object>> records, List<Map<String, Object>> steps, boolean ok, Object failedAt) {
		StringBuilder line = new StringBuilder();
		line.append("dstone-ai-engine tool: replayChecks item=").append(item)
			.append(" steps=").append(records.size())
			.append(" ok=").append(ok)
			.append(" failedAt=").append(failedAt);
		for (Map<String, Object> done : steps) {
			if (!Boolean.FALSE.equals(done.get("ok"))) {
				continue;
			}
			int number = ((Integer) done.get("n")).intValue();
			String kind = String.valueOf(done.get("kind"));
			line.append(" | ").append(number).append("번 ").append(kind).append(" ")
				.append(this.oneLine(this.cut(String.valueOf(done.get("error")), 200)));
			if (TestServerRegistry.KIND_BROWSER.equals(kind) && number - 1 < records.size()) {
				Object code = records.get(number - 1).get("code");
				if (code != null) {
					line.append(" code=").append(this.oneLine(this.cut(String.valueOf(code), 150)));
				}
			}
		}
		this.info(line.toString());
	}

	private String cut(String text, int max) {
		return text.length() <= max ? text : text.substring(0, max);
	}

	private String oneLine(String text) {
		return text.replace('\r', ' ').replace('\n', ' ');
	}

	/** 쓰기 하나를 다시 합니다. 성공하면 null, 실패하면 이유입니다. */
	private String replayWrite(Map<String, Object> record, List<String> aliases, List<String> appliedSql, StepRef stepRef, ToolContext toolContext, Map<String, Object> step) {
		String alias = this.aliasFor(record, aliases);
		String sql = String.valueOf(record.get("sql")).trim();
		if (alias == null) {
			return "이 문장을 실행할 테스트 DB 별칭을 정할 수 없습니다(기록의 별칭 " + record.get("alias") + ", 지금 별칭 " + aliases + ").";
		}
		if (appliedSql.contains(sql)) {
			step.put("skipped", "이미 적용된 문장");
			this.registry.recordWrite(alias, sql, String.valueOf(record.get("rows")), stepRef);
			return null;
		}
		String answer = this.dbQueryTool.dbWrite(alias, sql, toolContext);
		if (answer == null || TestServerRegistry.isFailure(answer)) {
			return this.shorten(answer == null ? "쓰기 실패" : answer, MAX_ERROR_CHARS);
		}
		appliedSql.add(sql);
		step.put("rows", this.shorten(answer, 120));
		return null;
	}

	/** 조회 하나를 다시 합니다. 성공하면 null, 실패하면 이유입니다. */
	private String replayRead(Map<String, Object> record, List<String> aliases, StepRef stepRef, Map<String, Object> step) {
		String alias = this.aliasFor(record, aliases);
		String sql = String.valueOf(record.get("sql")).trim();
		if (alias == null) {
			return "이 조회를 실행할 테스트 DB 별칭을 정할 수 없습니다(기록의 별칭 " + record.get("alias") + ", 지금 별칭 " + aliases + ").";
		}
		Integer maxRows = record.get("maxRows") instanceof Number number ? Integer.valueOf(number.intValue()) : null;
		String answer = this.dbQueryTool.dbQuery(alias, sql, maxRows);
		if (answer == null || TestServerRegistry.isFailure(answer)) {
			return this.shorten(answer == null ? "조회 실패" : answer, MAX_ERROR_CHARS);
		}
		step.put("rows", this.shorten(answer, MAX_ROWS_CHARS));
		this.registry.recordRead(alias, sql, maxRows, stepRef);
		return null;
	}

	/**
	 * 브라우저 조작 하나(와 그 뒤 대화 상자 응답)를 다시 합니다. 성공하면 null, 실패하면 이유입니다.
	 *
	 * @param dialogs 이 조작이 띄우는 대화 상자의 응답 기록(순서대로)
	 */
	private String replayBrowser(Map<String, Object> record, List<Map<String, Object>> dialogs, String origin, String caller, StepRef stepRef, String home) {
		if (Boolean.FALSE.equals(record.get("replayable")) || record.get("code") == null) {
			return "다시 실행할 수 없는 단계입니다: " + (record.get("reason") == null ? "실행 코드가 기록에 없습니다" : record.get("reason"));
		}
		String stored = String.valueOf(record.get("code"));
		String code = stored.replace(TestServerRegistry.SERVER_TOKEN, origin);
		String refusal = codeProblem(code, origin);
		if (refusal != null) {
			return refusal;
		}
		String wrapped;
		try {
			wrapped = this.wrapWithTimeout(dialogPrelude(dialogs) + code);
		} catch (JsonProcessingException e) {
			return "대화 상자 응답을 코드로 만들지 못했습니다: " + e.getOriginalMessage();
		}
		boolean withSecret = code.contains("${secret:");
		String text;
		try {
			Map<String, Object> args = new LinkedHashMap<String, Object>();
			args.put("code", wrapped);
			text = this.toolExecutor.call(caller, stepRef, RUN_CODE, JSON.writeValueAsString(args));
		} catch (Exception e) {
			return withSecret ? "비밀값을 넣는 단계가 실패했습니다(오류 글에 비밀값이 섞일 수 있어 적지 않습니다)."
				: this.shorten("브라우저 코드 실행 실패: " + String.valueOf(e.getMessage()), MAX_ERROR_CHARS);
		}
		String body = TestServerRegistry.resultText(text);
		if (TestServerRegistry.isFailure(text)) {
			return withSecret ? "비밀값을 넣는 단계가 실패했습니다(오류 글에 비밀값이 섞일 수 있어 적지 않습니다)."
				: this.shorten(this.firstErrorLines(body), MAX_ERROR_CHARS);
		}
		this.registry.recordBrowser(home, String.valueOf(record.get("tool")), stored, null, stepRef);
		for (Map<String, Object> dialog : dialogs) {
			this.registry.recordDialog(home, Boolean.TRUE.equals(dialog.get("accept")), dialog.get("promptText") == null ? null : String.valueOf(dialog.get("promptText")), stepRef);
		}
		return null;
	}

	/**
	 * <pre>
	 * 기록 코드(앞에 대화 상자 응답이 붙을 수 있음)를 (page) 함수로 감쌉니다.
	 * 맨 앞에 기본 대기 시간을 짧게 거는 줄을 붙여, 선택자가 안 맞을 때 기본 30초를 다 기다리지 않고 빨리 실패하게 합니다.
	 * 끝(실패 때도)에는 다른 브라우저 Tool이 같은 page를 쓰므로 대기 시간을 되돌립니다.
	 * Playwright에는 지금 기본값을 읽는 방법이 없어서, 되돌릴 값은 설정으로 받습니다.
	 * 붙이는 줄은 이 클래스가 만든 것이라 codeProblem 검사에는 걸리지 않습니다(검사는 기록 코드에만 합니다).
	 * </pre>
	 */
	String wrapWithTimeout(String body) {
		return "async (page) => {\n"
			+ "page.setDefaultTimeout(" + this.intProperty("replay-timeout-ms", DEFAULT_REPLAY_TIMEOUT_MS) + ");\n"
			+ "try {\n" + body + "\n} finally {\n"
			+ "page.setDefaultTimeout(" + this.intProperty("replay-timeout-restore-ms", DEFAULT_REPLAY_TIMEOUT_RESTORE_MS) + ");\n"
			+ "}\n}";
	}

	private int intProperty(String name, int defaultValue) {
		Integer value = this.environment == null ? null : this.environment.getProperty(Constants.Tool.TestServer.PREFIX + "." + name, Integer.class);
		return value == null || value.intValue() < 1 ? defaultValue : value.intValue();
	}

	/**
	 * <pre>
	 * 실행할 코드를 미리 검사합니다. 문제가 없으면 null, 있으면 이유입니다.
	 * 테스트 서버(origin) 말고 다른 주소를 열거나 부르는 글, 모듈·프로세스를 부르는 글을 막습니다. 다른 서버에서 바꾼 데이터는 원복되지 않기 때문입니다.
	 * </pre>
	 */
	static String codeProblem(String code, String origin) {
		if (FORBIDDEN.matcher(code).find()) {
			return "다시 실행하지 않는 코드입니다(모듈·프로세스·동적 실행을 부르는 글이 있음).";
		}
		Matcher urls = URL_TEXT.matcher(code);
		while (urls.find()) {
			if (!startsWithOrigin(urls.group(), origin)) {
				return "테스트 서버(" + origin + ")가 아닌 주소가 코드에 있어 다시 실행하지 않습니다: " + urls.group();
			}
		}
		Matcher gotos = GOTO_CALL.matcher(code);
		while (gotos.find()) {
			Matcher literal = GOTO_LITERAL.matcher(gotos.group(1));
			if (!literal.matches() || !startsWithOrigin(literal.group(2), origin)) {
				return "주소 이동(goto)이 테스트 서버(" + origin + ") 주소의 글자가 아니어서 다시 실행하지 않습니다.";
			}
		}
		return null;
	}

	/** 글이 이 테스트 서버 주소(origin)로 시작하는지 봅니다. 포트·호스트가 더 긴 다른 주소(localhost:46627 대 localhost:4662, localhost.other)는 다른 서버입니다. */
	private static boolean startsWithOrigin(String text, String origin) {
		if (!text.regionMatches(true, 0, origin, 0, origin.length())) {
			return false;
		}
		return text.length() == origin.length() || "/?#".indexOf(text.charAt(origin.length())) >= 0;
	}

	/** 대화 상자 응답을 미리 걸어 두는 코드를 만듭니다. 응답이 없으면 빈 글입니다. */
	private static String dialogPrelude(List<Map<String, Object>> dialogs) throws JsonProcessingException {
		if (dialogs.isEmpty()) {
			return "";
		}
		List<Map<String, Object>> queue = new ArrayList<Map<String, Object>>();
		for (Map<String, Object> dialog : dialogs) {
			Map<String, Object> answer = new LinkedHashMap<String, Object>();
			answer.put("accept", Boolean.valueOf(Boolean.TRUE.equals(dialog.get("accept"))));
			if (dialog.get("promptText") != null) {
				answer.put("text", String.valueOf(dialog.get("promptText")));
			}
			queue.add(answer);
		}
		return "const __answers = " + JSON.writeValueAsString(queue) + ";\n"
			+ "const __onDialog = async (dialog) => {\n"
			+ "  const answer = __answers.shift();\n"
			+ "  if (answer && answer.accept) { await dialog.accept(answer.text); } else { await dialog.dismiss(); }\n"
			+ "  if (__answers.length === 0) { page.off('dialog', __onDialog); }\n"
			+ "};\n"
			+ "page.on('dialog', __onDialog);\n";
	}

	/** 마지막 화면의 접근성 스냅샷을 가져옵니다. 못 가져오면 이유를 글로 돌려줍니다. */
	private String snapshot(String caller, StepRef stepRef) {
		try {
			String text = TestServerRegistry.resultText(this.toolExecutor.call(caller, stepRef, "browser_snapshot", "{}"));
			return this.shorten(text, MAX_SNAPSHOT_CHARS);
		} catch (Exception e) {
			return "(마지막 화면을 가져오지 못했습니다: " + this.shorten(String.valueOf(e.getMessage()), 200) + " browser_snapshot을 직접 부르세요.)";
		}
	}

	/** 기록 파일 내용 가운데 이 항목의 기록(Map)만 차례대로 고릅니다. */
	private List<Map<String, Object>> recordsOf(List<Object> all, String item) {
		List<Map<String, Object>> picked = new ArrayList<Map<String, Object>>();
		for (Object one : all) {
			if (one instanceof Map<?, ?> map && item.equals(String.valueOf(map.get("item")).trim())) {
				Map<String, Object> copy = new LinkedHashMap<String, Object>();
				for (Map.Entry<?, ?> entry : map.entrySet()) {
					copy.put(String.valueOf(entry.getKey()), entry.getValue());
				}
				copy.putIfAbsent("kind", TestServerRegistry.KIND_WRITE);
				picked.add(copy);
			}
		}
		return picked;
	}

	/** 기록의 별칭이 지금 별칭에 있으면 그것, 없고 지금 별칭이 하나뿐이면 그것, 아니면 null입니다. */
	private String aliasFor(Map<String, Object> record, List<String> aliases) {
		String recorded = String.valueOf(record.get("alias"));
		if (aliases.contains(recorded)) {
			return recorded;
		}
		return aliases.size() == 1 ? aliases.get(0) : null;
	}

	private String callerOf(ToolContext toolContext) {
		if (toolContext == null || toolContext.getContext() == null) {
			return "";
		}
		Object caller = toolContext.getContext().get(Constants.Security.Caller.ADVISOR_CONTEXT_KEY);
		return caller == null ? "" : caller.toString();
	}

	private List<String> stringList(Object value) {
		List<String> list = new ArrayList<String>();
		if (value instanceof List<?> items) {
			for (Object one : items) {
				list.add(String.valueOf(one));
			}
		}
		return list;
	}

	/** 오류 글에서 "### Error" 아래 몇 줄만 뽑습니다. */
	private String firstErrorLines(String body) {
		int at = body.indexOf("### Error");
		String from = at >= 0 ? body.substring(at + "### Error".length()).trim() : body;
		int next = from.indexOf("###");
		return (next > 0 ? from.substring(0, next) : from).trim();
	}

	private String shorten(String text, int max) {
		if (text == null) {
			return "";
		}
		return text.length() <= max ? text : text.substring(0, max) + "…(생략)";
	}

}
