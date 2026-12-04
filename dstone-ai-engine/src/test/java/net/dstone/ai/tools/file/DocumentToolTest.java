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

}
