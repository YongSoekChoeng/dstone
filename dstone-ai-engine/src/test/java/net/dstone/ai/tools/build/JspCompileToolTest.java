package net.dstone.ai.tools.build;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.dstone.ai.runtime.tool.ToolOutcome;

/**
 * <pre>
 * compileJsp가 JSP 컴파일 오류(스크립틀릿의 선언하지 않은 변수 등)를 JSP 파일과 줄 번호로 잡는지 확인합니다.
 * Tomcat의 lib 폴더(jasper.jar가 든 곳)가 필요해서, 이 PC에 없으면 건너뜁니다.
 * 찾는 곳: 시스템 속성 dstone.ai.test.tomcatlib, 없으면 /opt/tomcat9/lib 와 C:/DEV/WAS/Tomcat/9.0/lib
 * </pre>
 */
class JspCompileToolTest {

	@TempDir
	Path dir;

	private final JspCompileTool tool = new JspCompileTool();

	private Path root;
	private Path overlay;
	private Path output;
	private String tomcatLib;

	@BeforeEach
	void setUp() throws IOException {
		this.tomcatLib = findTomcatLib();
		assumeTrue(this.tomcatLib != null, "Tomcat lib 폴더(jasper.jar)가 없어 건너뜁니다.");
		this.root = this.dir.resolve("app");
		this.overlay = this.dir.resolve("work/dev");
		this.output = this.dir.resolve("work/check");
		// 원본: 웹 루트 src/main/webapp, 다른 JSP가 include하는 조각이 있다
		write(this.root.resolve("src/main/webapp/WEB-INF/web.xml"), "<web-app xmlns=\"http://xmlns.jcp.org/xml/ns/javaee\" version=\"4.0\"></web-app>\n");
		write(this.root.resolve("src/main/webapp/WEB-INF/views/common/head.jspf"), "<%@ page contentType=\"text/html; charset=UTF-8\" %>\n<meta charset=\"UTF-8\">\n");
	}

	@Test
	void 올바른_JSP는_통과한다() throws IOException {
		write(this.overlay.resolve("src/main/webapp/WEB-INF/views/board/list.jsp"),
			"<%@ page contentType=\"text/html; charset=UTF-8\" %>\n<html><head><%@ include file=\"/WEB-INF/views/common/head.jspf\" %></head>\n"
			+ "<body><% String title = request.getParameter(\"t\"); %>제목 <%= title %></body></html>\n");

		ToolOutcome outcome = this.compile();

		assertThat(outcome.success()).as(outcome.message()).isTrue();
		assertThat(outcome.message()).contains("JSP 컴파일 통과").contains("list.jsp");
	}

	/** 스크립틀릿이 요청 속성 result를 Java 변수처럼 쓰는 실수(실제 실행에서 compileJava가 못 잡았던 오류) */
	@Test
	void 선언하지_않은_변수를_쓰면_줄_번호와_함께_실패한다() throws IOException {
		write(this.overlay.resolve("src/main/webapp/WEB-INF/views/board/view.jsp"),
			"<%@ page contentType=\"text/html; charset=UTF-8\" %>\n<html><head>\n<%\nif (result != null) {\n\tout.print(result.toString());\n}\n%>\n</head><body></body></html>\n");

		ToolOutcome outcome = this.compile();

		assertThat(outcome.success()).isFalse();
		assertThat(outcome.message()).contains("JSP 컴파일 오류").contains("view.jsp").contains("result");
		// 같은 오류를 요약·본문·Stacktrace로 여러 번 알리는 Jasper의 글에서 중복을 걷어 낸다
		assertThat(outcome.message()).doesNotContain("Stacktrace:");
	}

	@Test
	void 바뀐_JSP가_없으면_통과로_알린다() throws IOException {
		write(this.overlay.resolve("src/main/webapp/WEB-INF/views/board/notes.txt"), "메모\n");

		ToolOutcome outcome = this.compile();

		assertThat(outcome.success()).isTrue();
		assertThat(outcome.message()).contains("컴파일할 JSP가 없습니다");
	}

	@Test
	void 웹_프로젝트가_아니어도_바뀐_JSP가_없으면_통과한다() throws IOException {
		Path plain = this.dir.resolve("plain");
		write(plain.resolve("src/main/java/demo/A.java"), "package demo;\npublic class A {}\n");
		write(this.overlay.resolve("src/main/java/demo/B.java"), "package demo;\npublic class B {}\n");

		ToolOutcome outcome = this.tool.compileJsp(plain.toString(), this.overlay.toString(), this.output.toString(), null, null, null, null, null);

		assertThat(outcome.success()).isTrue();
		assertThat(outcome.message()).contains("컴파일할 JSP가 없습니다");
	}

	@Test
	void Jasper가_든_jar가_없으면_통과가_아니라_실패로_알린다() throws IOException {
		write(this.overlay.resolve("src/main/webapp/WEB-INF/views/board/list.jsp"), "<html></html>\n");

		ToolOutcome outcome = this.tool.compileJsp(this.root.toString(), this.overlay.toString(), this.output.toString(), null, null, null, null, null);

		assertThat(outcome.success()).isFalse();
		assertThat(outcome.message()).contains("Jasper").contains("서버 제공 jar 폴더");
	}

	private ToolOutcome compile() {
		return this.tool.compileJsp(this.root.toString(), this.overlay.toString(), this.output.toString(), null, null, null, List.of(this.tomcatLib), null);
	}

	private static String findTomcatLib() {
		String[] candidates = { System.getProperty("dstone.ai.test.tomcatlib"), "/opt/tomcat9/lib", "C:/DEV/WAS/Tomcat/9.0/lib" };
		for (String candidate : candidates) {
			if (candidate != null && new File(candidate, "jasper.jar").isFile()) {
				return candidate;
			}
		}
		return null;
	}

	private static void write(Path file, String text) throws IOException {
		Files.createDirectories(file.getParent());
		Files.write(file, text.getBytes(StandardCharsets.UTF_8));
	}
}
