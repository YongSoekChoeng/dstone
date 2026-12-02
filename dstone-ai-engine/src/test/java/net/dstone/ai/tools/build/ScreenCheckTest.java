package net.dstone.ai.tools.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * <pre>
 * 화면 관례 검사(ScreenCheck, checkSources의 ruleSkills)를 봅니다.
 * 원본에 있던 줄과 계산으로 만든 이름은 지적하지 않아야 해서, 걸리지 않아야 하는 것도 함께 봅니다.
 * </pre>
 */
public class ScreenCheckTest {

	@TempDir
	Path dir;

	private static final String RULES = "css:\n"
		+ "  dirs: [static/css]\n"
		+ "  hooks: [static/js]\n"
		+ "  ignore: [\"js-*\"]\n"
		+ "external: error\n"
		+ "inlineStyle: warn\n"
		+ "forbid:\n"
		+ "  - files: \"static/js/**/*.js\"\n"
		+ "    except: [static/js/data.js]\n"
		+ "    pattern: \"[가-힣]\"\n"
		+ "    skipComments: true\n"
		+ "    message: 화면 문구는 data.js에 둔다\n";

	private void write(String relative, String text) throws IOException {
		File file = this.dir.resolve(relative).toFile();
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	private Map<String, Object> check(String rules) {
		List<Object> list = new ArrayList<Object>();
		list.add(ScreenCheck.parse(rules, "test/screen-check.yml"));
		return new StaticCheckTool().checkSources(this.dir.resolve("dev").toString(), this.dir.resolve("src").toString(), list);
	}

	@SuppressWarnings("unchecked")
	private static List<String> list(Map<String, Object> result, String key) {
		return (List<String>) result.get(key);
	}

	@Test
	void 정의되지_않은_클래스는_경고하고_정의된_것과_계산한_이름은_넘어간다() throws IOException {
		this.write("src/static/css/site.css", "/* .commented */\n.btn{x:1}\n.btn.ghost:hover{}\n.panel h2{background:url(\"a.png\")}\n@media (max-width:9px){.st.wait{}}\n");
		this.write("src/static/js/common.js", "document.querySelectorAll('.cartCount');\n");
		this.write("dev/static/js/list.js", "box.innerHTML = `<div class=\"panel\"><button class=\"btn ghost fancy\">x</button>\n"
			+ "<span class=\"st ${o.status} ${i<=idx?'on':''}\">s</span><b class=\"cartCount js-row\"></b>`;\n"
			+ "el.classList.add('btn', 'glow'); el.classList.toggle('panel', id === 'notAClass');\n"
			+ "el.className = 'panel nope';\n");
		Map<String, Object> result = this.check(RULES);
		assertThat(result.get("route")).isEqualTo("ok");
		List<String> warnings = list(result, "warnings");
		assertThat(warnings).hasSize(3);
		assertThat(warnings.get(0)).startsWith("static/js/list.js:1 ").contains("fancy").doesNotContain("ghost");
		assertThat(warnings.get(1)).startsWith("static/js/list.js:3 ").contains("glow");
		assertThat(warnings.get(2)).startsWith("static/js/list.js:4 ").contains("nope");
		assertThat(result.get("message").toString()).contains("확인할 것 3건");
	}

	@Test
	void 외부_주소의_자원은_오류이고_링크는_아니다() throws IOException {
		this.write("src/static/css/site.css", ".a{}\n");
		this.write("dev/WEB-INF/views/a.jsp", "<%@ page contentType=\"text/html\" %>\n"
			+ "<link rel=\"stylesheet\" href=\"https://fonts.googleapis.com/css2?family=X\">\n"
			+ "<a href=\"https://example.com\">home</a>\n"
			+ "<!-- <script src=\"//cdn.example.com/x.js\"></script> -->\n"
			+ "<style>@import url(\"https://x.example/y.css\");</style>\n");
		Map<String, Object> result = this.check(RULES);
		assertThat(result.get("route")).isEqualTo("problem");
		List<String> problems = list(result, "problems");
		assertThat(problems).hasSize(2);
		assertThat(problems.get(0)).startsWith("WEB-INF/views/a.jsp:2 ").contains("외부 주소");
		assertThat(problems.get(1)).startsWith("WEB-INF/views/a.jsp:5 ").contains("CSS가 외부 주소");
	}

	@Test
	void 원본에_있던_줄은_지적하지_않는다() throws IOException {
		this.write("src/static/css/site.css", ".a{}\n");
		String old = "var x = '<td style=\"padding:4px\">준비 중</td>';\n";
		this.write("src/static/js/main.js", old);
		this.write("dev/static/js/main.js", old + "var y = '<td style=\"color:red\">새 문구</td>';\n// 주석의 한글은 넘어간다\n");
		this.write("dev/static/js/data.js", "const T = {ko: {a: '한글'}};\n");
		Map<String, Object> result = this.check(RULES);
		List<String> warnings = list(result, "warnings");
		assertThat(warnings).hasSize(2);
		assertThat(warnings.get(0)).startsWith("static/js/main.js:2 ").contains("style 속성");
		assertThat(warnings.get(1)).startsWith("static/js/main.js:2 ").contains("data.js에 둔다");
	}

	@Test
	void 아주_긴_문자열도_읽는다() throws IOException {
		StringBuilder big = new StringBuilder("var a = '");
		for (int i = 0; i < 50000; i++) {
			big.append("ab\\'");
		}
		big.append("';\n");
		this.write("src/static/css/site.css", ".a{}\n");
		this.write("src/static/js/big.js", big.toString());
		this.write("dev/static/js/x.js", big.toString());
		assertThat(this.check(RULES).get("route")).isEqualTo("ok");
	}

	@Test
	void 규칙_파일의_오타는_읽을_때_알린다() {
		String message = null;
		try {
			ScreenCheck.parse("css:\n  dir: [x]\n", "t");
		} catch (IllegalArgumentException e) {
			message = e.getMessage();
		}
		assertThat(message).contains("css.dir");
		try {
			ScreenCheck.parse("external: strict\n", "t");
		} catch (IllegalArgumentException e) {
			message = e.getMessage();
		}
		assertThat(message).contains("error, warn, off");
	}

	@Test
	void 규칙이_없으면_화면_관례는_보지_않는다() throws IOException {
		this.write("dev/a.html", "<div class=\"nothing\" style=\"x\"><script src=\"https://cdn/x.js\"></script></div>\n");
		Map<String, Object> result = new StaticCheckTool().checkSources(this.dir.resolve("dev").toString(), null, (String) null);
		assertThat(list(result, "problems")).isEmpty();
		assertThat(list(result, "warnings")).isEmpty();
	}
}
