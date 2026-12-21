package net.dstone.ai.tools.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.tools.build.testserver.TestServerRegistry;

/**
 * <pre>
 * 테스트 서버에서 성공한 조회·브라우저 조작·대화 상자 응답을 차례대로 적는 것을 서버 없이 봅니다.
 * </pre>
 */
public class TestServerRecordsTest {

	private static final String URL = "http://localhost:46627/";
	private static final String ALIAS_SQL = "SELECT 1 FROM t";

	private final TestServerRegistry registry = new TestServerRegistry();
	private final StepRef step = new StepRef("run", "step35", 0, "B-07");
	private String alias;

	private void open(boolean browserOpened) {
		Map<String, String> setting = new LinkedHashMap<String, String>();
		setting.put("url", "jdbc:x");
		this.alias = this.registry.register("main", setting);
		Map<String, Map<String, String>> connections = new LinkedHashMap<String, Map<String, String>>();
		connections.put(this.alias, setting);
		this.registry.opened(this.step, URL, connections);
		if (browserOpened) {
			this.registry.markOpened(this.step);
		}
	}

	/** 브라우저 MCP가 돌려주는 모양: [{"type":"text","text":"..."}] */
	private static String mcp(String text) {
		return "[{\"type\":\"text\",\"text\":" + quote(text) + "}]";
	}

	private static String quote(String text) {
		try {
			return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(text);
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	private static List<Object> kinds(List<Map<String, Object>> records) {
		List<Object> kinds = new java.util.ArrayList<Object>();
		for (Map<String, Object> one : records) {
			kinds.add(one.get("kind"));
		}
		return kinds;
	}

	@Test
	void 코드_블록은_결과의_Playwright_코드만_꺼낸다() {
		String text = "### Ran Playwright code\n```js\nawait page.getByRole('button', { name: '로그인' }).click();\n```\n### Page\n- Page URL: " + URL + "login\n```\n나머지\n```";
		assertThat(TestServerRegistry.codeOf(text)).isEqualTo("await page.getByRole('button', { name: '로그인' }).click();");
		assertThat(TestServerRegistry.codeOf("### Snapshot\n- generic")).isNull();
		assertThat(TestServerRegistry.resultText(mcp("a\nb"))).isEqualTo("a\nb");
		assertThat(TestServerRegistry.resultText("그냥 글")).isEqualTo("그냥 글");
	}

	@Test
	void 브라우저_조작은_코드와_서버_주소_자리로_적고_쓰기와_따로_센다() {
		this.open(true);
		this.registry.recordWrite(this.alias, "UPDATE t SET c = 1 WHERE id = 1", "1", this.step);
		this.registry.after("browser_navigate", "{\"url\":\"" + URL + "\"}", mcp("### Ran Playwright code\n```js\nawait page.goto('" + URL + "');\n```\n### Page\n- x"), this.step);
		this.registry.after("browser_click", "{}", mcp("### Ran Playwright code\n```js\nawait page.getByRole('button', { name: '저장' }).click();\n```"), this.step);
		this.registry.after("dbQuery", "{\"alias\":\"" + this.alias + "\",\"sql\":\"" + ALIAS_SQL + "\",\"maxRows\":5}", "ROWS 1", this.step);
		this.registry.after("browser_handle_dialog", "{\"accept\":true,\"promptText\":\"yes\"}", mcp("### Ran Playwright code\n```js\n// dialog\n```"), this.step);
		List<Map<String, Object>> all = this.registry.records(List.of(this.alias));
		assertThat(kinds(all)).containsExactly("write", "browser", "browser", "read", "dialog");
		assertThat(all.get(1)).containsEntry("code", "await page.goto('" + TestServerRegistry.SERVER_TOKEN + "/');").containsEntry("step", "step35").containsEntry("item", "B-07");
		assertThat(all.get(3)).containsEntry("sql", ALIAS_SQL).containsEntry("maxRows", 5);
		assertThat(all.get(4)).containsEntry("accept", true).containsEntry("promptText", "yes");
		assertThat(this.registry.writes(List.of(this.alias))).hasSize(1);
	}

	@Test
	void 실패_결과_글은_JSON_문자열로_감싸져_있어도_조회_쓰기_브라우저_모두_적지_않는다() {
		this.open(true);
		String query = "{\"alias\":\"" + this.alias + "\",\"sql\":\"SELECT * FROM 없는테이블\"}";
		this.registry.after("dbQuery", query, quote("실패: 테스트 서버에서 조회하지 못했습니다 - Table 'x' doesn't exist"), this.step);
		this.registry.after("dbQuery", query, "  실패: 쿼리 실행 오류", this.step);
		this.registry.after("dbWrite", query, quote("실패: 쓰기는 테스트 서버 별칭에만 합니다."), this.step);
		this.registry.after("browser_click", "{}", mcp("### Error\nTimeout\n### Ran Playwright code\n```js\nawait page.click('x');\n```"), this.step);
		this.registry.after("browser_handle_dialog", "{\"accept\":true}", mcp("### Error\nno dialog"), this.step);
		assertThat(this.registry.records(List.of(this.alias))).isEmpty();
		assertThat(TestServerRegistry.isFailure(quote("실패: x"))).isTrue();
		assertThat(TestServerRegistry.isFailure(mcp("### Error\nx"))).isTrue();
		assertThat(TestServerRegistry.isFailure(quote("STATUS\nDONE"))).isFalse();
		assertThat(TestServerRegistry.isFailure(null)).isFalse();
	}

	@Test
	void 실패한_조작과_코드_없는_결과와_열기_전_조작은_적지_않는다() {
		this.open(false);
		this.registry.after("browser_click", "{}", mcp("### Ran Playwright code\n```js\nawait page.click('x');\n```"), this.step);
		this.registry.markOpened(this.step);
		this.registry.after("browser_click", "{}", mcp("### Error\nTimeout\n### Ran Playwright code\n```js\nawait page.click('x');\n```"), this.step);
		this.registry.after("browser_snapshot", "{}", mcp("### Snapshot\n- generic"), this.step);
		this.registry.after("dbQuery", "{\"alias\":\"" + this.alias + "\",\"sql\":\"SELECT 1\"}", "실패: 막힘", this.step);
		this.registry.after("dbQuery", "{\"alias\":\"other\",\"sql\":\"SELECT 1\"}", "ROWS", this.step);
		this.registry.after("browser_click", "{}", mcp("### Ran Playwright code\n```js\nawait page.click('x');\n```"), new StepRef("run", "step99"));
		assertThat(this.registry.records(List.of(this.alias))).isEmpty();
	}

	@Test
	void 비밀값이_코드에_자리표시자로_남지_않으면_재생_불가로_표시하고_코드를_적지_않는다() {
		this.open(true);
		String secretInput = "{\"text\":\"${secret:demo.testPassword}\"}";
		this.registry.after("browser_type", secretInput, mcp("### Ran Playwright code\n```js\nawait page.getByRole('textbox').fill('${secret:demo.testPassword}');\n```"), this.step);
		this.registry.after("browser_type", secretInput, mcp("### Ran Playwright code\n```js\nawait page.getByRole('textbox').fill('pw\\'1234');\n```"), this.step);
		List<Map<String, Object>> all = this.registry.records(List.of(this.alias));
		assertThat(all.get(0)).containsEntry("code", "await page.getByRole('textbox').fill('${secret:demo.testPassword}');").doesNotContainKey("replayable");
		assertThat(all.get(1)).containsEntry("replayable", false).doesNotContainKey("code");
		assertThat(all.get(1).toString()).doesNotContain("1234");
	}

	@Test
	void 항목_기록만_떼어_내고_차례는_유지한다() {
		this.open(true);
		StepRef other = new StepRef("run", "step35", 1, "B-08");
		this.registry.recordWrite(this.alias, "UPDATE a SET c = 1 WHERE id = 1", "1", this.step);
		this.registry.recordWrite(this.alias, "UPDATE b SET c = 1 WHERE id = 1", "1", other);
		this.registry.recordRead(this.alias, "SELECT 2", null, this.step);
		List<Map<String, Object>> removed = this.registry.detachItem(List.of(this.alias), "step35", "B-07");
		assertThat(kinds(removed)).containsExactly("write", "read");
		assertThat(this.registry.records(List.of(this.alias))).hasSize(1);
	}

	@Test
	void 코드_블록이_없거나_브라우저_코드_실행_Tool_호출은_적지_않는다() {
		this.open(true);
		this.registry.after("browser_run_code_unsafe", "{}", mcp("### Ran Playwright code\n```js\nawait (async (page) => {})(page);\n```"), this.step);
		assertThat(this.registry.records(List.of(this.alias))).isEmpty();
	}

}
