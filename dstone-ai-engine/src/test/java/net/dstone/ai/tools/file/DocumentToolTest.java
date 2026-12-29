package net.dstone.ai.tools.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * <pre>
 * JSON 원본 저장·읽기와 템플릿 그리기(DocumentTool, MarkdownTemplate)를 서버 없이 확인합니다.
 * sm-workflow가 요구 명세(JSON)를 01.customer_requirement.json으로 두고 사람이 읽을 문서를 그리는 데 씁니다.
 * </pre>
 */
class DocumentToolTest {

	@TempDir
	Path dir;

	private DocumentTool tool() {
		FileTool fileTool = new FileTool();
		ReflectionTestUtils.setField(fileTool, "environment", new MockEnvironment());
		DocumentTool tool = new DocumentTool();
		ReflectionTestUtils.setField(tool, "fileTool", fileTool);
		return tool;
	}

	@Test
	void 확인할_때마다_적은_기록은_같은_id면_바뀌고_가져가면_비워진다() throws Exception {
		FileTool fileTool = new FileTool();
		String path = this.dir.resolve("run/records.json").toString();
		fileTool.recordItem(path, Map.of("id", "B-01", "result", "FAIL"), null, null);
		fileTool.recordItem(path, Map.of("id", "B-02", "result", "PASS"), null, null);
		fileTool.recordItem(path, Map.of("id", "B-01", "result", "PASS"), null, null);

		assertThat(this.tool().takeRecords(path)).isEqualTo(List.of(Map.of("id", "B-01", "result", "PASS"), Map.of("id", "B-02", "result", "PASS")));
		assertThat(Path.of(path)).doesNotExist();
		assertThat(this.tool().takeRecords(path)).isEqualTo(List.of());
		assertThat(fileTool.recordItem(path, Map.of("result", "PASS"), null, null)).startsWith("실패");
	}

	/** 화면에 보일 모습을 그린 글은 줄바꿈과 들여쓰기가 뜻이므로 문서에도 그대로 남아야 합니다(sm-workflow의 요구 명세 문서) */
	@Test
	void 여러_줄로_그린_모습은_그대로_남고_없는_항목은_그리지_않는다() {
		Map<String, Object> data = Map.of("behaviors", List.of(Map.of("id", "B-01", "view", "가\n  가-1 | 나중\n나"), Map.of("id", "B-02", "view", ""), Map.of("id", "B-03")));
		String text = String.valueOf(this.tool().renderTemplate("{{#behaviors}}\n{{#view}}\n### {{id}} 모습\n{{{view}}}\n{{/view}}\n{{/behaviors}}\n끝",
			data, null));
		assertThat(text).contains("### B-01 모습\n가\n  가-1 | 나중\n나").doesNotContain("B-02").doesNotContain("B-03");
	}

	private static Map<String, Object> spec() {
		Map<String, Object> b1 = new LinkedHashMap<String, Object>();
		b1.put("id", "B-01");
		b1.put("then", "목록을 보인다");
		b1.put("basis", "명시");
		Map<String, Object> b2 = new LinkedHashMap<String, Object>();
		b2.put("id", "B-02");
		b2.put("then", "줄바꿈이\n있고 | 가 있다");
		b2.put("basis", "함축");
		Map<String, Object> spec = new LinkedHashMap<String, Object>();
		spec.put("projectId", "myApp");
		spec.put("behaviors", List.of(b1, b2));
		spec.put("questions", List.of());
		spec.put("tags", List.of("가", "나"));
		return spec;
	}

	@Test
	void 표_줄은_항목마다_되풀이하고_섹션_표시_줄은_남지_않는다() {
		String template = String.join("\n"
			, "# {{projectId}}"
			, "| ID | 하는 일 |"
			, "|---|---|"
			, "{{#behaviors}}"
			, "| {{id}} | {{then}} |"
			, "{{/behaviors}}"
			, "## 질문"
			, "{{#questions}}"
			, "- {{id}}"
			, "{{/questions}}"
			, "{{^questions}}"
			, "없음"
			, "{{/questions}}"
			, "꼬리표: {{tags}}");

		String text = MarkdownTemplate.render(template, spec());

		assertThat(text).isEqualTo(String.join("\n"
			, "# myApp"
			, "| ID | 하는 일 |"
			, "|---|---|"
			, "| B-01 | 목록을 보인다 |"
			, "| B-02 | 줄바꿈이<br>있고 \\| 가 있다 |"
			, "## 질문"
			, "없음"
			, "꼬리표: 가, 나"));
	}

	@Test
	void 세_겹_괄호는_그대로_넣고_목록_안에서_바깥_값도_읽는다() {
		String text = MarkdownTemplate.render("{{#behaviors}}{{projectId}}/{{id}}: {{{then}}};{{/behaviors}}{{#tags}}[{{.}}]{{/tags}}", spec());

		assertThat(text).isEqualTo("myApp/B-01: 목록을 보인다;myApp/B-02: 줄바꿈이\n있고 | 가 있다;[가][나]");
	}

	@Test
	void 닫히지_않은_섹션은_틀린_템플릿이다() {
		assertThatThrownBy(new org.assertj.core.api.ThrowableAssert.ThrowingCallable() {
			@Override
			public void call() {
				MarkdownTemplate.render("{{#behaviors}}{{id}}", spec());
			}
		}).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("닫히지 않은 섹션");
		assertThat(this.tool().renderTemplate("{{#a}}{{/b}}", spec(), null)).startsWith("실패: 템플릿이 틀렸습니다");
	}

	@Test
	void JSON으로_저장한_것을_그대로_읽고_그린_문서는_파일로도_남는다() throws Exception {
		DocumentTool tool = this.tool();
		Path json = this.dir.resolve("out/spec.json");
		Path doc = this.dir.resolve("out/spec.md");

		assertThat(tool.writeJson(json.toString(), spec())).startsWith("저장했습니다");
		Object read = tool.readJson(json.toString());
		assertThat(read).isEqualTo(spec());

		String text = tool.renderTemplate("{{projectId}}", read, doc.toString());
		assertThat(text).isEqualTo("myApp");
		assertThat(Files.readString(doc, StandardCharsets.UTF_8)).isEqualTo("myApp");
	}

	@Test
	void 없거나_깨진_JSON은_실패다() throws Exception {
		DocumentTool tool = this.tool();
		Path broken = this.dir.resolve("broken.json");
		Files.writeString(broken, "{\"a\": ", StandardCharsets.UTF_8);

		assertThat(tool.readJson(broken.toString())).asString().contains("success=false").contains("JSON 모양이 아닙니다");
		assertThat(tool.readJson(this.dir.resolve("none.json").toString())).asString().contains("success=false").contains("읽을 수 없습니다");
	}


	@Test
	void 제목_아래_첫_표를_행_목록으로_읽는다() throws Exception {
		Path doc = this.dir.resolve("02.impact.md");
		Files.writeString(doc, "# 영향도\n\n## 변경 대상\n설명 한 줄\n\n| ID | 종류 | 대상 | 바뀌는 것 |\n|---|---|---|---|\n"
			+ "| T-01 | TABLE | `JI_ED_AMT_DUE` | 컬럼 추가 \\| 금액 나눔 |\n| - | - | - | - |\n| T-02 | METHOD | a.B#save | 증액 반영 |\n\n| 다른 | 표 |\n|---|---|\n| x | y |\n"
			+ "\n## 결정 필요 사항\n없음\n", StandardCharsets.UTF_8);
		DocumentTool tool = this.tool();

		Map<String, String> columns = new LinkedHashMap<String, String>();
		columns.put("id", "ID");
		columns.put("kind", "종류");
		columns.put("target", "대상");
		columns.put("change", "바뀌는 것");
		Object rows = tool.readMarkdownTable(doc.toString(), "변경 대상", columns, null, null);
		assertThat(rows).isInstanceOf(List.class);
		List<?> list = (List<?>) rows;
		assertThat(list).hasSize(2);
		assertThat(list.get(0)).isEqualTo(Map.of("id", "T-01", "kind", "TABLE", "target", "JI_ED_AMT_DUE", "change", "컬럼 추가 | 금액 나눔"));
		assertThat(((Map<?, ?>) list.get(1)).get("target")).isEqualTo("a.B#save");

		// columns를 비우면 머리줄 글자가 키다
		Object byHeader = tool.readMarkdownTable(doc.toString(), "변경 대상", null, null, null);
		assertThat(((Map<?, ?>) ((List<?>) byHeader).get(0)).get("종류")).isEqualTo("TABLE");

		// 표가 없는 절: optional이면 빈 목록, 아니면 실패
		assertThat(tool.readMarkdownTable(doc.toString(), "결정 필요 사항", null, Boolean.TRUE, null)).isEqualTo(List.of());
		assertThat(((Map<?, ?>) tool.readMarkdownTable(doc.toString(), "결정 필요 사항", null, null, null)).get("success")).isEqualTo(false);
		assertThat(tool.readMarkdownTable(doc.toString(), "없는 절", null, Boolean.TRUE, null)).isEqualTo(List.of());
	}

	@Test
	void 표의_칸은_순서가_아니라_머리줄_이름으로_찾고_없으면_실패한다() throws Exception {
		Path doc = this.dir.resolve("02.impact.md");
		Files.writeString(doc, "## 변경 대상\n| 종류 | **ID** | 설명(참고) | 바뀌는 것 |\n|---|---|---|---|\n| **METHOD** | T-01 | x | 증액 반영 |\n", StandardCharsets.UTF_8);
		DocumentTool tool = this.tool();
		Map<String, String> columns = new LinkedHashMap<String, String>();
		columns.put("id", "ID");
		columns.put("kind", "종류");
		columns.put("change", "바뀌는것");

		Object rows = tool.readMarkdownTable(doc.toString(), "변경 대상", columns, null, null);
		assertThat(((List<?>) rows).get(0)).isEqualTo(Map.of("id", "T-01", "kind", "METHOD", "change", "증액 반영"));

		// 칸이 없으면 optional이어도 실패이고, 어느 칸이 없는지와 표의 머리줄을 알려 준다
		columns.put("target", "대상");
		Map<?, ?> failed = (Map<?, ?>) tool.readMarkdownTable(doc.toString(), "변경 대상", columns, Boolean.TRUE, null);
		assertThat(failed.get("success")).isEqualTo(false);
		assertThat(String.valueOf(failed.get("message"))).contains("[대상] 칸이 없습니다").contains("종류, ID, 설명(참고)");
	}

	@Test
	void 없어도_되는_칸은_표에_없으면_빈_글자다() throws Exception {
		Path doc = Files.createTempFile("table", ".md");
		Files.writeString(doc, "## 순서\n\n| 순번 | 할 일 |\n|---|---|\n| 1 | 연다 |\n");
		DocumentTool tool = this.tool();
		Map<String, String> columns = Map.of("line", "순번", "kind", "구분");
		Object rows = tool.readMarkdownTable(doc.toString(), "순서", columns, null, List.of("kind"));
		assertThat(((Map<?, ?>) ((List<?>) rows).get(0)).get("kind")).isEqualTo("");
		assertThat(((Map<?, ?>) tool.readMarkdownTable(doc.toString(), "순서", columns, null, null)).get("success")).isEqualTo(false);
		Files.delete(doc);
	}

	@Test
	void sources로_읽고_labels로_이름을_붙이고_counts로_세어_그린다() throws Exception {
		Path plan = this.dir.resolve("plan.json");
		Path spec = this.dir.resolve("spec.json");
		Files.writeString(plan, "{\"items\": [{\"refs\": [\"a\", \"z\"], \"state\": \"x\"}, {\"refs\": [], \"state\": \"x\"}]}", StandardCharsets.UTF_8);
		Files.writeString(spec, "{\"words\": [{\"id\": \"a\", \"name\": \"가\"}]}", StandardCharsets.UTF_8);
		Map<String, String> sources = new LinkedHashMap<String, String>();
		sources.put("plan", plan.toString());
		sources.put("spec", spec.toString());
		sources.put("gone", this.dir.resolve("none.json").toString());
		List<Map<String, Object>> labels = List.of(Map.of("list", "plan.items", "field", "refs", "from", "spec.words", "nameField", "name", "outField", "named"));
		List<Map<String, Object>> counts = List.of(Map.of("list", "plan.items", "field", "state", "values", List.of("x", "y"), "outField", "stats"));
		Map<String, Object> data = new LinkedHashMap<String, Object>();
		data.put("title", "t");

		String drawn = this.tool().renderTemplate("{{title}} {{stats.total}}/{{stats.by.x}}/{{stats.by.y}}\n{{#plan.items}}\n[{{named}}]\n{{/plan.items}}\n"
			+ "{{#unread}}\n못 읽음 {{.}}\n{{/unread}}", data, null, sources, labels, counts);

		assertThat(drawn).contains("t 2/2/0", "[a(가), z]", "못 읽음 gone");
		// 받은 data는 바꾸지 않습니다
		assertThat(data).containsOnlyKeys("title");
		assertThat(this.tool().renderTemplate("x", List.of(), null, sources, null, null)).startsWith("실패");
		assertThat(this.tool().renderTemplate("{{title}}", data, null)).contains("t");
	}

}
