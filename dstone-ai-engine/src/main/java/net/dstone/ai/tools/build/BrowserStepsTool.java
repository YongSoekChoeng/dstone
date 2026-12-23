package net.dstone.ai.tools.build;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.Environment;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.consts.Constants;
import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.runtime.tool.ToolExecutor;
import net.dstone.ai.tools.build.testserver.TestServerRegistry;
import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * 브라우저 조작 여러 개를 한 번의 호출로 차례대로 실행합니다. 조작마다 LLM을 한 번씩 부르지 않아도 되게 하려는 것입니다.
 * 코드는 PlaywrightStepCheck가 허용한 모양만 받고, 테스트 서버 화면에서만 실행합니다. 첫 실패에서 멈춥니다.
 * 성공한 조작은 브라우저 Tool과 같은 기록으로 남깁니다(다음 호출·다음 회차가 다시 씁니다).
 * 바깥(화면·DB)을 바꾸므로 @ReplaySafe를 붙이지 않습니다.
 * </pre>
 */
@AiTool
public class BrowserStepsTool extends BaseObject {

	private static final ObjectMapper JSON = new ObjectMapper();
	private static final String RUN_CODE = "browser_run_code_unsafe";
	private static final String NAME = "browserRunSteps";
	private static final int MAX_STEPS = 30;
	private static final int MAX_SNAPSHOT_CHARS = 12000;
	private static final int MAX_ERROR_CHARS = 400;
	/** dialog를 준 단계에서 뜨는 대화 상자가 여러 개일 때를 위해 같은 응답을 넣어 두는 수 */
	private static final int DIALOG_ANSWERS = 5;

	@Autowired
	private TestServerService service;

	@Autowired
	private TestServerRegistry registry;

	@Autowired
	private Environment environment;

	/** ConfigTool을 거쳐 이 Tool이 든 목록으로 되돌아오므로(순환), 처음 쓸 때 가져옵니다. */
	@Lazy
	@Autowired
	private ToolExecutor toolExecutor;

	/** 조작 하나 */
	public record Step(
		String code,
		@JsonProperty(required = false) String dialog,
		@JsonProperty(required = false) String promptText) {
	}

	@Tool(description = "테스트 서버 화면에서 조작 여러 개를 한 번에 차례대로 실행한다. 첫 실패에서 멈춘다. "
		+ "code는 조작 하나의 Playwright 문장: await page.goto('테스트 서버 주소'); 또는 await page.getByRole('button', { name: '…' }).click(); 처럼 "
		+ "getByRole/getByText/getByLabel/getByPlaceholder/getByTestId/locator/filter/nth/first/last로 찾아 click/dblclick/fill/selectOption/check/uncheck/press/hover 하나를 한다. "
		+ "{{testServer}}는 테스트 서버 주소로 바뀐다. 확인 창이 뜰 조작에는 dialog에 accept 나 dismiss를 준다. "
		+ "이번 호출의 할 일 안의 조작만 준다. 화면이 바뀐 뒤에야 보이는 요소는 결과를 보고 다음 호출로 한다. "
		+ "결과: {ok, failedAt, steps:[{n, ok, value(채운 칸의 지금 값), dialogs(뜬 문구), url, error}], snapshot(마지막 화면), message}")
	public Map<String, Object> browserRunSteps(
			@ToolParam(description = "프로젝트ID") String projectId,
			@ToolParam(required = false, description = "테스트 서버를 띄운 리비전") String revision,
			@ToolParam(description = "차례대로 실행할 조작") List<Step> steps,
			ToolContext toolContext) {
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		List<Map<String, Object>> done = new ArrayList<Map<String, Object>>();
		result.put("ok", Boolean.FALSE);
		result.put("failedAt", null);
		result.put("steps", done);
		if (steps == null || steps.isEmpty() || steps.size() > MAX_STEPS) {
			result.put("message", "steps에 조작을 1개에서 " + MAX_STEPS + "개까지 줍니다.");
			return result;
		}
		StepRef stepRef = StepRef.from(toolContext);
		Map<String, Object> endpoint = this.service.endpoint(TestServerService.keyOf(stepRef, projectId), revision);
		if (endpoint == null || !this.registry.isBound(stepRef)) {
			result.put("message", "실패: 이 작업에서 startTestServer를 먼저 부른 뒤 다시 부르세요.");
			return result;
		}
		String origin = TestServerRegistry.originOf(String.valueOf(endpoint.get("url")));
		List<String> aliases = new ArrayList<String>();
		for (Object alias : (List<?>) endpoint.get("aliases")) {
			aliases.add(String.valueOf(alias));
		}
		if (origin == null || aliases.isEmpty()) {
			result.put("message", "실패: 테스트 서버 주소나 테스트 DB 별칭을 알 수 없습니다.");
			return result;
		}
		String home = new TreeSet<String>(aliases).first();
		String caller = this.callerOf(toolContext);
		int failedAt = 0;
		boolean ran = false;
		List<String> consoleErrors = new ArrayList<String>();
		for (int index = 0; index < steps.size() && failedAt == 0; index++) {
			Map<String, Object> one = new LinkedHashMap<String, Object>();
			one.put("n", Integer.valueOf(index + 1));
			done.add(one);
			String error = this.runStep(steps.get(index), one, origin, home, caller, stepRef, consoleErrors);
			one.put("ok", Boolean.valueOf(error == null));
			if (error == null) {
				ran = true;
			} else {
				one.put("error", error);
				failedAt = index + 1;
			}
		}
		result.put("ok", Boolean.valueOf(failedAt == 0));
		result.put("failedAt", failedAt == 0 ? null : Integer.valueOf(failedAt));
		if (!consoleErrors.isEmpty()) {
			result.put("consoleErrors", consoleErrors.size() > 10 ? consoleErrors.subList(0, 10) : consoleErrors);
		}
		if (ran || this.registry.isOpened(stepRef)) {
			result.put("snapshot", this.snapshot(caller, stepRef));
		}
		result.put("message", failedAt == 0 ? "모두 실행했습니다. 단계별 value·dialogs와 마지막 화면으로 확인하세요."
			: failedAt + "번째에서 멈췄습니다. 앞 조작은 실행됐으니 다시 하지 말고 마지막 화면을 보고 이어 가세요.");
		return result;
	}

	/** 조작 하나를 실행합니다. 성공하면 null, 실패하면 이유입니다. */
	private String runStep(Step step, Map<String, Object> one, String origin, String home, String caller, StepRef stepRef, List<String> consoleErrors) {
		if (step == null || step.code() == null) {
			return "code가 없습니다.";
		}
		String code = step.code().trim().replace(TestServerRegistry.SERVER_TOKEN, origin);
		one.put("code", step.code().trim());
		PlaywrightStepCheck.Checked checked = PlaywrightStepCheck.check(code, origin);
		if (checked.problem != null) {
			return checked.problem;
		}
		if (checked.gotoUrl == null && !this.registry.isOpened(stepRef)) {
			return "먼저 await page.goto('" + TestServerRegistry.SERVER_TOKEN + "/…'); 로 테스트 서버 화면을 엽니다.";
		}
		String dialog = step.dialog() == null ? "" : step.dialog().trim();
		if (!dialog.isEmpty() && !"accept".equals(dialog) && !"dismiss".equals(dialog)) {
			return "dialog는 accept 나 dismiss입니다.";
		}
		List<Map<String, Object>> answers = new ArrayList<Map<String, Object>>();
		for (int n = 0; !dialog.isEmpty() && n < DIALOG_ANSWERS; n++) {
			answers.add(BrowserCode.answer("accept".equals(dialog), step.promptText()));
		}
		boolean withSecret = code.contains("${secret:");
		String text;
		try {
			Map<String, Object> args = new LinkedHashMap<String, Object>();
			args.put("code", BrowserCode.wrap(code.endsWith(";") ? code : code + ";", answers,
				this.intProperty("replay-timeout-ms", ReplayChecksTool.DEFAULT_REPLAY_TIMEOUT_MS),
				this.intProperty("replay-timeout-restore-ms", ReplayChecksTool.DEFAULT_REPLAY_TIMEOUT_RESTORE_MS), checked.valueOf));
			text = this.toolExecutor.call(caller, stepRef, RUN_CODE, JSON.writeValueAsString(args));
		} catch (JsonProcessingException e) {
			return "코드를 만들지 못했습니다: " + e.getOriginalMessage();
		} catch (RuntimeException e) {
			return withSecret ? "비밀값을 넣는 조작이 실패했습니다." : this.shorten("브라우저 코드 실행 실패: " + e.getMessage());
		}
		String body = TestServerRegistry.resultText(text);
		if (TestServerRegistry.isFailure(text)) {
			return withSecret ? "비밀값을 넣는 조작이 실패했습니다(요소를 찾지 못했을 수 있습니다)." : this.shorten(ReplayChecksTool.errorLines(body));
		}
		if (body.contains(BrowserCode.MODAL_MARKER)) {
			return "화면이 바뀐 뒤 대화 상자가 떴습니다. browser_handle_dialog로 응답한 뒤 이어 가세요.";
		}
		this.registry.markOpened(stepRef);
		BrowserCode.Outcome outcome = BrowserCode.read(body);
		if (outcome.value != null && !withSecret) {
			one.put("value", outcome.value);
		}
		if (outcome.url != null) {
			one.put("url", outcome.url);
		}
		consoleErrors.addAll(outcome.consoleErrors);
		this.registry.recordBrowser(home, NAME, code.replace(origin, TestServerRegistry.SERVER_TOKEN), null, stepRef);
		List<String> messages = new ArrayList<String>();
		boolean unanswered = false;
		for (Map<String, Object> seen : outcome.dialogs) {
			messages.add(seen.get("type") + ": " + seen.get("message"));
			unanswered |= !"alert".equals(seen.get("type")) && !Boolean.TRUE.equals(seen.get("answered"));
			this.registry.recordDialog(home, "alert".equals(seen.get("type")) || Boolean.TRUE.equals(seen.get("accept")),
				"prompt".equals(seen.get("type")) ? step.promptText() : null, stepRef);
		}
		if (!messages.isEmpty()) {
			one.put("dialogs", messages);
		}
		if (unanswered) {
			return "확인 창이 떴는데 dialog를 주지 않아 취소로 답했습니다. 조작은 눌렸지만 진행되지 않았습니다. 문구를 보고 dialog를 주어 다시 누르세요.";
		}
		return null;
	}

	private String snapshot(String caller, StepRef stepRef) {
		try {
			String text = TestServerRegistry.resultText(this.toolExecutor.call(caller, stepRef, "browser_snapshot", "{}"));
			return text.length() <= MAX_SNAPSHOT_CHARS ? text : text.substring(0, MAX_SNAPSHOT_CHARS);
		} catch (RuntimeException e) {
			return "화면을 가져오지 못했습니다: " + this.shorten(String.valueOf(e.getMessage()));
		}
	}

	private String shorten(String text) {
		return text.length() <= MAX_ERROR_CHARS ? text : text.substring(0, MAX_ERROR_CHARS);
	}

	private int intProperty(String name, int defaultValue) {
		Integer value = this.environment == null ? null : this.environment.getProperty(Constants.Tool.TestServer.PREFIX + "." + name, Integer.class);
		return value == null || value.intValue() < 1 ? defaultValue : value.intValue();
	}

	private String callerOf(ToolContext toolContext) {
		if (toolContext == null || toolContext.getContext() == null) {
			return "";
		}
		Object caller = toolContext.getContext().get(Constants.Security.Caller.ADVISOR_CONTEXT_KEY);
		return caller == null ? "" : caller.toString();
	}
}
