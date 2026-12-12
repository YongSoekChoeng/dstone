package net.dstone.ai.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import net.dstone.ai.common.config.ConfigMcp;
import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.runtime.tool.ToolExecutor;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * isolation: execution인 MCP 서버(브라우저)가 실행마다 따로 도는지 봅니다. 브라우저 MCP를 설치하지 않은 환경에서는 건너뜁니다.
 * </pre>
 */
class McpExecutionIsolationTest extends WorkflowTestBase {

	@Autowired
	private ToolExecutor toolExecutor;

	@Autowired
	private ConfigMcp configMcp;

	@Test
	void eachExecutionSeesItsOwnBrowser() throws Exception {
		Assumptions.assumeTrue(this.hasTool("browser_navigate"), "브라우저 MCP 서버가 없습니다");

		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", new HttpHandler() {
			@Override
			public void handle(HttpExchange exchange) throws IOException {
				byte[] body = ("<html><body><h1>page-" + exchange.getRequestURI().getPath().substring(1) + "</h1></body></html>")
					.getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
				exchange.sendResponseHeaders(200, body.length);
				OutputStream out = exchange.getResponseBody();
				out.write(body);
				out.close();
			}
		});
		server.start();
		StepRef first = new StepRef("isolation-a", "step01");
		StepRef second = new StepRef("isolation-b", "step01");
		try {
			String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
			this.call(first, "browser_navigate", "{\"url\":\"" + base + "alpha\"}");
			this.call(second, "browser_navigate", "{\"url\":\"" + base + "beta\"}");

			// 두 번째 실행이 화면을 옮겨도 첫 번째 실행의 화면은 그대로입니다.
			assertThat(this.call(first, "browser_snapshot", "{}")).contains("page-alpha").doesNotContain("page-beta");
			assertThat(this.call(second, "browser_snapshot", "{}")).contains("page-beta").doesNotContain("page-alpha");

			// 파일 이름만 주고 저장하면 엔진의 작업 폴더가 아니라 MCP output 폴더에 남습니다(browser.yml의 workingDir).
			String name = "workdir-test-" + System.nanoTime() + ".yml";
			this.call(first, "browser_snapshot", "{\"filename\":\"" + name + "\"}");
			Path saved = Paths.get(System.getProperty("PLAYWRIGHT_MCP_HOME"), "output", name);
			assertThat(saved).exists();
			assertThat(Paths.get(name)).doesNotExist();
			Files.delete(saved);

			// 한 실행이 끝나도 다른 실행의 브라우저는 남고, 끝난 실행이 다시 부르면 새 브라우저입니다.
			this.configMcp.executionLeft(first.executionId());
			assertThat(this.call(second, "browser_snapshot", "{}")).contains("page-beta");
			assertThat(this.call(first, "browser_snapshot", "{}")).doesNotContain("page-alpha");
		} finally {
			this.configMcp.executionLeft(first.executionId());
			this.configMcp.executionLeft(second.executionId());
			server.stop(0);
		}
	}

	private String call(StepRef stepRef, String toolName, String arguments) {
		return this.toolExecutor.call("", stepRef, toolName, arguments);
	}

}
