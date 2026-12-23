package net.dstone.ai.tools.build;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.test.util.ReflectionTestUtils;

import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.common.config.ConfigTool;
import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.runtime.tool.ToolExecutor;
import net.dstone.ai.tools.build.testserver.TestServerRegistry;
import net.dstone.ai.tools.db.DbQueryTool;

/**
 * <pre>
 * 지난 확인 절차 재생(replayChecks)을 서버·브라우저 없이 봅니다. 브라우저 코드 실행 Tool은 가짜 ToolCallback으로 바꿉니다.
 * 성공, 중간 실패에서 멈춤, 이미 적용된 재료 건너뛰기, 다른 주소 거부, 기록 없음, 서버 없음, 대화 상자.
 * </pre>
 */
public class ReplayChecksToolTest {

	private static final String URL = "http://localhost:46627/";
	private static final ObjectMapper JSON = new ObjectMapper();

	@TempDir
	Path dir;

	private final StepRef step = new StepRef("run", "step35", 0, "B-07");
	private final TestServerRegistry registry = new TestServerRegistry();
	private final List<String> codeInputs = new ArrayList<String>();
	private final List<String> calledTools = new ArrayList<String>();
	private final List<String> codeAnswers = new ArrayList<String>();
	private DbQueryTool db;
	private TestServerService service;
	private ReplayChecksTool tool;
	private String alias;
	private ToolContext context;

	/** 이름을 받아 부른 기록을 남기고 준비해 둔 답을 돌려주는 가짜 브라우저 Tool */
	private final class FakeBrowserTool implements ToolCallback {
		private final String name;

		private FakeBrowserTool(String name) {
			this.name = name;
		}

		@Override
		public ToolDefinition getToolDefinition() {
			return ToolDefinition.builder().name(this.name).description("fake").inputSchema("{}").build();
		}

		@Override
		public String call(String toolInput) {
			return this.call(toolInput, null);
		}

		@Override
		public String call(String toolInput, ToolContext toolContext) {
			calledTools.add(this.name);
			if ("browser_snapshot".equals(this.name)) {
				return "[{\"type\":\"text\",\"text\":\"### Snapshot\\n- heading \\\"목록\\\"\"}]";
			}
			codeInputs.add(toolInput);
			String answer = codeAnswers.isEmpty() ? "### Ran Playwright code\n```js\nok\n```" : codeAnswers.remove(0);
			if (answer.startsWith("THROW")) {
				throw new IllegalStateException(answer);
			}
			try {
				return "[{\"type\":\"text\",\"text\":" + JSON.writeValueAsString(answer) + "}]";
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
		}
	}

	@BeforeEach
	void setUp() {
		Map<String, String> setting = new LinkedHashMap<String, String>();
		setting.put("url", "jdbc:x");
		this.alias = this.registry.register("main", setting);
		Map<String, Map<String, String>> connections = new LinkedHashMap<String, Map<String, String>>();
		connections.put(this.alias, setting);
		this.registry.opened(this.step, URL, connections);

		this.service = mock(TestServerService.class);
		Map<String, Object> endpoint = new LinkedHashMap<String, Object>();
		endpoint.put("url", URL);
		endpoint.put("aliases", List.of(this.alias));
		when(this.service.endpoint(anyString(), any())).thenReturn(endpoint);
		when(this.service.writes(anyString(), any())).thenReturn(new ArrayList<Map<String, Object>>());

		this.db = mock(DbQueryTool.class);
		when(this.db.dbWrite(anyString(), anyString(), any())).thenReturn("1행을 바꿨습니다");
		when(this.db.dbQuery(anyString(), anyString(), any())).thenReturn("STATUS\nDONE");

		ConfigTool configTool = mock(ConfigTool.class);
		when(configTool.findByName(any(), anyString())).thenAnswer(new org.mockito.stubbing.Answer<ToolCallback>() {
			@Override
			public ToolCallback answer(org.mockito.invocation.InvocationOnMock invocation) {
				return new FakeBrowserTool(invocation.getArgument(1));
			}
		});
		ToolExecutor executor = new ToolExecutor();
		ReflectionTestUtils.setField(executor, "configTool", configTool);

		this.tool = new ReplayChecksTool();
		ReflectionTestUtils.setField(this.tool, "service", this.service);
		ReflectionTestUtils.setField(this.tool, "registry", this.registry);
		ReflectionTestUtils.setField(this.tool, "dbQueryTool", this.db);
		ReflectionTestUtils.setField(this.tool, "toolExecutor", executor);
		this.context = new ToolContext(StepRef.toolContextOf("", this.step));
	}

	private static Map<String, Object> entry(String kind, String item, Object... pairs) {
		Map<String, Object> one = new LinkedHashMap<String, Object>();
		one.put("kind", kind);
		one.put("alias", "test-main");
		for (int i = 0; i < pairs.length; i += 2) {
			one.put(String.valueOf(pairs[i]), pairs[i + 1]);
		}
		one.put("step", "step35");
		one.put("item", item);
		return one;
	}

	private String file(List<Map<String, Object>> records) throws Exception {
		Path path = this.dir.resolve("test-writes.json");
		Files.writeString(path, JSON.writeValueAsString(records), StandardCharsets.UTF_8);
		return path.toString();
	}

	private static List<Map<String, Object>> fullRecord() {
		List<Map<String, Object>> records = new ArrayList<Map<String, Object>>();
		records.add(entry("write", "B-07", "sql", "UPDATE t SET c = 1 WHERE id = 1", "rows", "1"));
		records.add(entry("browser", "B-07", "tool", "browser_navigate", "code", "await page.goto('" + TestServerRegistry.SERVER_TOKEN + "/home');"));
		records.add(entry("browser", "B-07", "tool", "browser_click", "code", "await page.getByRole('button', { name: '삭제' }).click();"));
		records.add(entry("dialog", "B-07", "accept", true));
		records.add(entry("read", "B-07", "sql", "SELECT status FROM t WHERE id = 1", "maxRows", 3));
		records.add(entry("write", "B-08", "sql", "UPDATE other SET c = 1 WHERE id = 1", "rows", "1"));
		return records;
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> stepsOf(Map<String, Object> result) {
		return (List<Map<String, Object>>) result.get("steps");
	}

	private static List<Object> kinds(List<Map<String, Object>> records) {
		List<Object> kinds = new ArrayList<Object>();
		for (Map<String, Object> one : records) {
			kinds.add(one.get("kind"));
		}
		return kinds;
	}

	@Test
	void 기본_대기_시간을_거는_코드가_기록_코드_앞에_붙고_끝에_되돌린다() throws Exception {
		this.tool.replayChecks(this.file(fullRecord()), "B-07", "P", null, null, this.context);
		String code = this.codeInputs.get(1);
		int set = code.indexOf("page.setDefaultTimeout(5000)");
		assertThat(set).isGreaterThanOrEqualTo(0);
		assertThat(set).isLessThan(code.indexOf("const __answers"));
		assertThat(set).isLessThan(code.indexOf("click()"));
		assertThat(code).contains("finally").contains("page.setDefaultTimeout(30000)");
		assertThat(code.lastIndexOf("page.setDefaultTimeout(30000)")).isGreaterThan(code.indexOf("click()"));
	}

	@Test
	void 기록을_차례로_모두_다시_실행하고_마지막_화면을_돌려준다() throws Exception {
		Map<String, Object> result = this.tool.replayChecks(this.file(fullRecord()), "B-07", "P", null, null, this.context);
		assertThat(result.get("found")).isEqualTo(true);
		assertThat(result.get("ok")).isEqualTo(true);
		assertThat(result.get("failedAt")).isNull();
		assertThat(stepsOf(result)).hasSize(5);
		assertThat(stepsOf(result).get(4)).containsEntry("kind", "read").containsEntry("rows", "STATUS\nDONE");
		assertThat((String) result.get("snapshot")).contains("목록");
		// 다른 행동의 기록은 실행하지 않는다
		verify(this.db).dbWrite(this.alias, "UPDATE t SET c = 1 WHERE id = 1", this.context);
		verify(this.db, never()).dbWrite(anyString(), org.mockito.ArgumentMatchers.eq("UPDATE other SET c = 1 WHERE id = 1"), any());
		// 서버 주소 자리는 지금 주소로 바뀌고, 코드는 (page) 함수로 감싸 부른다
		assertThat(this.calledTools).containsExactly("browser_run_code_unsafe", "browser_run_code_unsafe", "browser_snapshot");
		assertThat(this.codeInputs.get(0)).contains("async (page) =>").contains("http://localhost:46627/home").doesNotContain("{{testServer}}");
		// 대화 상자 응답은 그 앞 조작의 코드 안에 먼저 걸린다
		assertThat(this.codeInputs.get(1)).contains("window.confirm").contains("\\\"accept\\\":true");
		assertThat(this.codeInputs.get(1).indexOf("const __answers")).isLessThan(this.codeInputs.get(1).indexOf("click()"));
		assertThat(stepsOf(result).get(3)).containsEntry("kind", "dialog").containsEntry("ok", true);
		// 이번 재생이 이 항목의 기록으로 다시 적힌다(쓰기는 dbWrite가 적으므로 이 시험에서는 mock이라 없음)
		assertThat(kinds(this.registry.records(List.of(this.alias)))).containsExactly("browser", "browser", "dialog", "read");
	}

	@Test
	void 중간에_실패하면_거기서_멈추고_뒤_단계는_실행하지_않는다() throws Exception {
		this.codeAnswers.add("### Ran Playwright code\n```js\nok\n```");
		this.codeAnswers.add("### Error\nlocator.click: Timeout 5000ms exceeded.\n### Ran Playwright code\n```js\nx\n```");
		Map<String, Object> result = this.tool.replayChecks(this.file(fullRecord()), "B-07", "P", null, null, this.context);
		assertThat(result.get("ok")).isEqualTo(false);
		assertThat(result.get("failedAt")).isEqualTo(3);
		assertThat(stepsOf(result)).hasSize(3);
		assertThat((String) stepsOf(result).get(2).get("error")).contains("Timeout");
		verify(this.db, never()).dbQuery(anyString(), anyString(), any());
		// 앞에서 성공한 화면이 있으므로 마지막 화면도 함께 준다
		assertThat(result.get("snapshot")).isNotNull();
	}

	@Test
	void 읽기가_실패해도_멈추지_않고_다음_단계로_간다() throws Exception {
		when(this.db.dbQuery(anyString(), anyString(), any())).thenReturn("\"실패: 테스트 서버에서 조회하지 못했습니다 - Table 'x' doesn't exist\"");
		List<Map<String, Object>> records = new ArrayList<Map<String, Object>>();
		records.add(entry("read", "B-07", "sql", "SELECT * FROM 없는테이블", "maxRows", 3));
		records.add(entry("write", "B-07", "sql", "UPDATE t SET c = 1 WHERE id = 1", "rows", "1"));
		records.add(entry("browser", "B-07", "tool", "browser_navigate", "code", "await page.goto('" + TestServerRegistry.SERVER_TOKEN + "/home');"));
		Map<String, Object> result = this.tool.replayChecks(this.file(records), "B-07", "P", null, null, this.context);
		assertThat(result.get("ok")).isEqualTo(false);
		List<Map<String, Object>> steps = stepsOf(result);
		assertThat(steps).hasSize(3);
		assertThat(steps.get(0)).containsEntry("kind", "read").containsEntry("ok", false);
		assertThat(steps.get(1)).containsEntry("ok", true);
		assertThat(steps.get(2)).containsEntry("ok", true);
		assertThat(result.get("failedAt")).isEqualTo(1);
		assertThat((String) result.get("message")).contains("멈추지 않고");
		verify(this.db).dbWrite(this.alias, "UPDATE t SET c = 1 WHERE id = 1", this.context);
	}

	@Test
	void 이미_적용된_재료_문장은_건너뛴다() throws Exception {
		Map<String, Object> done = new LinkedHashMap<String, Object>();
		done.put("sql", "UPDATE t SET c = 1 WHERE id = 1");
		List<Map<String, Object>> applied = new ArrayList<Map<String, Object>>();
		applied.add(done);
		when(this.service.writes(anyString(), any())).thenReturn(applied);
		Map<String, Object> result = this.tool.replayChecks(this.file(fullRecord()), "B-07", "P", null, null, this.context);
		assertThat(result.get("ok")).isEqualTo(true);
		assertThat(stepsOf(result).get(0)).containsKey("skipped");
		verify(this.db, never()).dbWrite(anyString(), anyString(), any());
		assertThat(kinds(this.registry.records(List.of(this.alias)))).containsExactly("write", "browser", "browser", "dialog", "read");
	}

	@Test
	void 다른_서버_주소가_든_코드는_실행하지_않고_실패로_돌려준다() throws Exception {
		List<Map<String, Object>> records = new ArrayList<Map<String, Object>>();
		records.add(entry("browser", "B-07", "tool", "browser_navigate", "code", "await page.goto('http://dev.example.com:8080/home');"));
		records.add(entry("browser", "B-07", "tool", "browser_navigate", "code", "await page.goto(someUrl);"));
		Map<String, Object> result = this.tool.replayChecks(this.file(records), "B-07", "P", null, null, this.context);
		assertThat(result.get("failedAt")).isEqualTo(1);
		assertThat((String) stepsOf(result).get(0).get("error")).contains("테스트 서버").contains("dev.example.com");
		assertThat(this.codeInputs).isEmpty();
		assertThat(ReplayChecksTool.codeProblem("await page.goto('http://localhost:466270/x');", "http://localhost:46627")).isNotNull();
		assertThat(ReplayChecksTool.codeProblem("await fetch('http://localhost.evil.test/')", "http://localhost")).isNotNull();
		assertThat(ReplayChecksTool.codeProblem("await page.goto('http://localhost:46627/a?b=1');", "http://localhost:46627")).isNull();
		assertThat(ReplayChecksTool.codeProblem("const m = require('fs');", "http://localhost:46627")).isNotNull();
		assertThat(ReplayChecksTool.codeProblem("await page.getByRole('button', { name: '저장' }).click();", "http://localhost:46627")).isNull();
	}

	@Test
	void 재생할_수_없다고_표시된_단계에서_멈춘다() throws Exception {
		List<Map<String, Object>> records = new ArrayList<Map<String, Object>>();
		records.add(entry("browser", "B-07", "tool", "browser_type", "replayable", false, "reason", "비밀값"));
		Map<String, Object> result = this.tool.replayChecks(this.file(records), "B-07", "P", null, null, this.context);
		assertThat(result.get("failedAt")).isEqualTo(1);
		assertThat((String) stepsOf(result).get(0).get("error")).contains("다시 실행할 수 없는");
	}

	@Test
	void 비밀값이_든_단계가_예외로_실패해도_오류_글을_돌려주지_않는다() throws Exception {
		this.codeAnswers.add("THROW secret=pw1234");
		List<Map<String, Object>> records = new ArrayList<Map<String, Object>>();
		records.add(entry("browser", "B-07", "tool", "browser_type", "code", "await page.getByRole('textbox').fill('${secret:demo.testPassword}');"));
		Map<String, Object> result = this.tool.replayChecks(this.file(records), "B-07", "P", null, null, this.context);
		assertThat(result.get("failedAt")).isEqualTo(1);
		assertThat(result.toString()).doesNotContain("pw1234");
	}

	@Test
	void 기록이_없거나_서버가_없으면_그렇다고_돌려준다() throws Exception {
		Map<String, Object> noRecord = this.tool.replayChecks(this.file(fullRecord()), "B-99", "P", null, null, this.context);
		assertThat(noRecord.get("found")).isEqualTo(false);
		assertThat((String) noRecord.get("message")).contains("기록이 없습니다");
		Map<String, Object> noFile = this.tool.replayChecks(this.dir.resolve("none.json").toString(), "B-07", "P", null, null, this.context);
		assertThat(noFile.get("found")).isEqualTo(false);
		when(this.service.endpoint(anyString(), any())).thenReturn(null);
		Map<String, Object> noServer = this.tool.replayChecks(this.file(fullRecord()), "B-07", "P", null, null, this.context);
		assertThat(noServer.get("found")).isEqualTo(false);
		assertThat((String) noServer.get("message")).contains("테스트 서버가 없습니다");
	}

}
