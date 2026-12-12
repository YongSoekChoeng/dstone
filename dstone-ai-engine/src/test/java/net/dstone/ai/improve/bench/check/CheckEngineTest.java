package net.dstone.ai.improve.bench.check;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import net.dstone.ai.runtime.tool.SecretSource;

/**
 * 확인 항목 해석기(improve.bench.check)를 서버·DB 없이 시험합니다.
 * HTTP는 로컬 서버로 흉내 내고(JdkCheckHttp까지 함께 확인), SQL과 빌드는 가짜 통로를 끼웁니다.
 */
class CheckEngineTest {

	private HttpServer server;
	private String base;
	private final List<String> loginCookies = new ArrayList<String>();
	private final CheckEngine engine = new CheckEngine();
	private final SecretSource secrets = new SecretSource() {
		@Override
		public String secret(String reference) {
			return "app.testPassword".equals(reference) ? "pw-1234" : null;
		}
	};

	@BeforeEach
	void start() throws IOException {
		this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		this.server.createContext("/api/login", new HttpHandler() {
			@Override
			public void handle(HttpExchange ex) throws IOException {
				String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
				if (body.contains("pw-1234")) {
					ex.getResponseHeaders().add("Set-Cookie", "SID=abc; Path=/");
					CheckEngineTest.this.send(ex, 200, "{\"ok\":true}");
				} else {
					CheckEngineTest.this.send(ex, 401, "{\"ok\":false,\"echo\":\"" + body + "\"}");
				}
			}
		});
		this.server.createContext("/api/persons", new HttpHandler() {
			@Override
			public void handle(HttpExchange ex) throws IOException {
				String cookie = ex.getRequestHeaders().getFirst("Cookie");
				CheckEngineTest.this.loginCookies.add(cookie);
				if ("POST".equals(ex.getRequestMethod())) {
					CheckEngineTest.this.send(ex, 201, "{\"saved\":true}");
				} else {
					CheckEngineTest.this.send(ex, 200, "[{\"name\":\"다른사람\",\"id\":7,\"amt\":1.0},{\"name\":\"시험고객\",\"id\":42,\"amt\":100000.0}]");
				}
			}
		});
		this.server.createContext("/api/broken", new HttpHandler() {
			@Override
			public void handle(HttpExchange ex) throws IOException {
				CheckEngineTest.this.send(ex, 500, "{\"error\":\"boom\"}");
			}
		});
		this.server.start();
		this.base = "http://127.0.0.1:" + this.server.getAddress().getPort();
	}

	@AfterEach
	void stop() {
		this.server.stop(0);
	}

	private void send(HttpExchange ex, int status, String body) throws IOException {
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		ex.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
		ex.sendResponseHeaders(status, bytes.length);
		try (OutputStream out = ex.getResponseBody()) {
			out.write(bytes);
		}
	}

	private CheckContext ctx(CheckSql sql, CheckBuild build) {
		return new CheckContext(new JdkCheckHttp(this.base), sql, build, this.secrets);
	}

	private CheckItem item(int seq, String kind, String json) {
		return new CheckItem(seq, kind, "항목" + seq, json);
	}

	@Test
	void 로그인_뒤_값을_꺼내_다음_항목에서_쓰고_비밀값은_가린다() {
		List<CheckItem> items = Arrays.asList(
			this.item(1, "HTTP", "{\"method\":\"POST\",\"path\":\"/api/login\",\"body\":{\"pw\":\"${secret:app.testPassword}\"}}"),
			this.item(2, "HTTP", "{\"path\":\"/api/persons\",\"extract\":{\"person\":\"$[?(@.name=='시험고객')].id\"},"
				+ "\"expect\":[{\"path\":\"$[1].amt\",\"equals\":100000},{\"path\":\"$.length()\",\"equals\":2}]}"),
			this.item(3, "HTTP", "{\"path\":\"/api/persons?id=${person}\",\"expect\":[{\"path\":\"$[0].name\",\"contains\":\"다른\"}]}"));
		CheckContext ctx = this.ctx(null, null);
		List<CheckResult> results = this.engine.run(items, ctx);
		assertThat(results.get(0).result()).isEqualTo("PASS");
		assertThat(results.get(1).result()).as(results.get(1).message()).isEqualTo("PASS");
		assertThat(ctx.variables().get("person")).isEqualTo(42);
		assertThat(results.get(2).result()).as(results.get(2).message()).isEqualTo("PASS");
		// 로그인 뒤 쿠키가 따라간다
		assertThat(this.loginCookies.get(0)).contains("SID=abc");
	}

	@Test
	void 비밀값이_결과에_남지_않는다() {
		// 틀린 비밀번호가 서버 응답(echo)에 되돌아와도 결과에는 ****로 남는다
		SecretSource wrong = new SecretSource() {
			@Override
			public String secret(String reference) {
				return "wrong-pw";
			}
		};
		CheckContext ctx = new CheckContext(new JdkCheckHttp(this.base), null, null, wrong);
		List<CheckResult> results = this.engine.run(Arrays.asList(
			this.item(1, "HTTP", "{\"method\":\"POST\",\"path\":\"/api/login\",\"body\":{\"pw\":\"${secret:app.testPassword}\"}}")), ctx);
		assertThat(results.get(0).result()).isEqualTo("ERROR");
		assertThat(results.get(0).actual()).contains("****").doesNotContain("wrong-pw");
		assertThat(results.get(0).message()).doesNotContain("wrong-pw");
	}

	@Test
	void 값이_틀리면_FAIL이고_묶음은_계속_돈다() {
		List<CheckItem> items = Arrays.asList(
			this.item(1, "HTTP", "{\"path\":\"/api/persons\",\"expect\":[{\"path\":\"$[1].amt\",\"equals\":90000}]}"),
			this.item(2, "HTTP", "{\"path\":\"/api/persons\",\"expect\":[{\"path\":\"$[1].id\",\"equals\":42}]}"));
		List<CheckResult> results = this.engine.run(items, this.ctx(null, null));
		assertThat(results.get(0).result()).isEqualTo("FAIL");
		assertThat(results.get(0).message()).contains("기대 90000").contains("실제 100000.0");
		assertThat(results.get(1).result()).isEqualTo("PASS");
	}

	@Test
	void 호출이_예상과_다르게_실패하면_ERROR이고_남은_항목은_NOT_RUN() {
		List<CheckItem> items = Arrays.asList(
			this.item(1, "HTTP", "{\"path\":\"/api/broken\"}"),
			this.item(2, "HTTP", "{\"path\":\"/api/persons\"}"),
			this.item(3, "MANUAL", "{\"guide\":\"화면 확인\"}"));
		List<CheckResult> results = this.engine.run(items, this.ctx(null, null));
		assertThat(results.get(0).result()).isEqualTo("ERROR");
		assertThat(results.get(0).message()).contains("500");
		assertThat(results.get(1).result()).isEqualTo("NOT_RUN");
		assertThat(results.get(2).result()).isEqualTo("NOT_RUN");
	}

	@Test
	void 오류가_나야_통과하는_항목은_4xx_5xx를_기대한다() {
		List<CheckItem> items = Arrays.asList(
			this.item(1, "HTTP", "{\"path\":\"/api/broken\",\"expectStatus\":\"error\"}"),
			this.item(2, "HTTP", "{\"path\":\"/api/persons\",\"expectStatus\":\"error\"}"),
			this.item(3, "HTTP", "{\"path\":\"/api/broken\",\"expectStatus\":500}"),
			this.item(4, "HTTP", "{\"path\":\"/api/persons\",\"expectStatus\":\"5xx\"}"));
		List<CheckResult> results = this.engine.run(items, this.ctx(null, null));
		assertThat(results.get(0).result()).isEqualTo("PASS");
		assertThat(results.get(1).result()).isEqualTo("FAIL");
		assertThat(results.get(2).result()).isEqualTo("PASS");
		assertThat(results.get(3).result()).isEqualTo("FAIL");
	}

	@Test
	void 만든_뒤_다른_GET으로_읽어_확인한다() {
		List<CheckItem> items = Arrays.asList(
			this.item(1, "HTTP", "{\"method\":\"POST\",\"path\":\"/api/persons\",\"body\":{\"name\":\"x\"},\"then\":{\"get\":\"/api/persons\"},"
				+ "\"extract\":{\"id\":\"$[?(@.name=='시험고객')].id\"},\"expect\":[{\"path\":\"$[?(@.name=='시험고객')].amt\",\"equals\":[100000]}]}"));
		CheckContext ctx = this.ctx(null, null);
		List<CheckResult> results = this.engine.run(items, ctx);
		assertThat(results.get(0).result()).as(results.get(0).message()).isEqualTo("PASS");
		assertThat(ctx.variables().get("id")).isEqualTo(42);
	}

	@Test
	void 기대_경로_안에서도_꺼낸_값을_쓴다() {
		List<CheckItem> items = Arrays.asList(
			this.item(1, "HTTP", "{\"path\":\"/api/persons\",\"extract\":{\"person\":\"$[?(@.name=='시험고객')].id\"}}"),
			this.item(2, "HTTP", "{\"path\":\"/api/persons\",\"expect\":[{\"path\":\"$[?(@.id==${person})].amt\",\"equals\":[100000]}]}"),
			this.item(3, "HTTP", "{\"path\":\"/api/persons\",\"expect\":[{\"path\":\"$[?(@.id==${nothing})].amt\",\"equals\":[1]}]}"));
		List<CheckResult> results = this.engine.run(items, this.ctx(null, null));
		assertThat(results.get(1).result()).as(results.get(1).message()).isEqualTo("PASS");
		assertThat(results.get(2).result()).isEqualTo("ERROR");
	}

	@Test
	void 꺼낼_값이_없으면_ERROR() {
		List<CheckItem> items = Arrays.asList(
			this.item(1, "HTTP", "{\"path\":\"/api/persons\",\"extract\":{\"x\":\"$[?(@.name=='없는사람')].id\"}}"),
			this.item(2, "HTTP", "{\"path\":\"/api/persons?x=${x}\"}"));
		List<CheckResult> results = this.engine.run(items, this.ctx(null, null));
		assertThat(results.get(0).result()).isEqualTo("ERROR");
		assertThat(results.get(0).message()).contains("x ←");
		assertThat(results.get(1).result()).isEqualTo("NOT_RUN");
	}

	@Test
	void 앞에서_꺼내지_않은_변수를_쓰면_ERROR() {
		List<CheckResult> results = this.engine.run(Arrays.asList(
			this.item(1, "HTTP", "{\"path\":\"/api/persons?x=${nothing}\"}")), this.ctx(null, null));
		assertThat(results.get(0).result()).isEqualTo("ERROR");
		assertThat(results.get(0).message()).contains("${nothing}");
	}

	@Test
	void SQL은_행_배열로_읽고_읽기_전용만_받는다() {
		final List<String> asked = new ArrayList<String>();
		CheckSql sql = new CheckSql() {
			@Override
			public List<List<Object>> query(String db, String text) {
				asked.add(db + ":" + text);
				List<List<Object>> rows = new ArrayList<List<Object>>();
				rows.add(new ArrayList<Object>(Arrays.asList(1L, "A")));
				return rows;
			}
		};
		List<CheckItem> items = Arrays.asList(
			this.item(1, "HTTP", "{\"path\":\"/api/persons\",\"extract\":{\"pid\":\"$[1].id\"}}"),
			this.item(2, "SQL", "{\"db\":\"eval\",\"sql\":\"SELECT COUNT(*), 'A' FROM TB_X WHERE CUST_ID = '${pid}'\",\"expect\":[{\"path\":\"$[0][0]\",\"equals\":1},{\"path\":\"$[0][1]\",\"equals\":\"A\"}]}"),
			this.item(3, "SQL", "{\"sql\":\"DELETE FROM TB_X\"}"),
			this.item(4, "SQL", "{\"sql\":\"SELECT 1; DROP TABLE TB_X\"}"));
		List<CheckResult> results = this.engine.run(items, this.ctx(sql, null));
		assertThat(results.get(1).result()).as(results.get(1).message()).isEqualTo("PASS");
		assertThat(asked.get(0)).isEqualTo("eval:SELECT COUNT(*), 'A' FROM TB_X WHERE CUST_ID = '42'");
		assertThat(results.get(2).result()).isEqualTo("ERROR");
		assertThat(results.get(2).message()).contains("SELECT 또는 WITH");
		assertThat(results.get(3).result()).isEqualTo("NOT_RUN");
		assertThat(asked).hasSize(1);
	}

	@Test
	void 화면_빌드와_사람_확인() {
		List<CheckItem> items = Arrays.asList(
			this.item(1, "FRONTEND_BUILD", "{}"),
			this.item(2, "MANUAL", "{\"guide\":\"새로고침해도 404가 나지 않는다\"}"));
		CheckBuild ok = new CheckBuild() {
			@Override
			public Outcome build() {
				return new Outcome(true, "");
			}
		};
		CheckBuild bad = new CheckBuild() {
			@Override
			public Outcome build() {
				return new Outcome(false, "error TS2304");
			}
		};
		List<CheckResult> pass = this.engine.run(items, this.ctx(null, ok));
		assertThat(pass.get(0).result()).isEqualTo("PASS");
		assertThat(pass.get(1).result()).isEqualTo("MANUAL_PENDING");
		assertThat(pass.get(1).message()).contains("404");
		List<CheckResult> fail = this.engine.run(items, this.ctx(null, bad));
		assertThat(fail.get(0).result()).isEqualTo("FAIL");
		assertThat(fail.get(0).actual()).contains("TS2304");
		// 화면을 빌드할 통로가 없으면 ERROR
		assertThat(this.engine.run(items.subList(0, 1), this.ctx(null, null)).get(0).result()).isEqualTo("ERROR");
	}

	@Test
	void 비교_연산은_구조로_본다() {
		CheckContext ctx = this.ctx(null, null);
		List<CheckItem> items = Arrays.asList(
			this.item(1, "HTTP", "{\"path\":\"/api/persons\",\"expect\":["
				+ "{\"path\":\"$[*].id\",\"equals\":[42,7],\"anyOrder\":true},"
				+ "{\"path\":\"$[0]\",\"equals\":{\"id\":7,\"amt\":1,\"name\":\"다른사람\"}},"
				+ "{\"path\":\"$[0].zzz\",\"exists\":false},"
				+ "{\"path\":\"$[0].id\",\"notEquals\":8},"
				+ "{\"path\":\"$[*].id\",\"contains\":42}]}"),
			this.item(2, "HTTP", "{\"path\":\"/api/persons\",\"expect\":[{\"path\":\"$[*].id\",\"equals\":[42,7]}]}"),
			this.item(3, "HTTP", "{\"path\":\"/api/persons\",\"expect\":[{\"path\":\"$[0].zzz\",\"equals\":1}]}"),
			this.item(4, "HTTP", "{\"path\":\"/api/persons\",\"expect\":[{\"path\":\"$[0].id\"}]}"));
		List<CheckResult> results = this.engine.run(items, ctx);
		assertThat(results.get(0).result()).as(results.get(0).message()).isEqualTo("PASS");
		assertThat(results.get(1).result()).isEqualTo("FAIL");      // 순서가 다르면 anyOrder 없이는 다름
		assertThat(results.get(2).result()).isEqualTo("FAIL");
		assertThat(results.get(2).message()).contains("값이 없습니다");
		assertThat(results.get(3).result()).isEqualTo("ERROR");     // 비교 연산이 없으면 형식 오류
	}

	@Test
	void 잘못된_JSON_형식과_모르는_종류는_ERROR() {
		List<CheckResult> results = this.engine.run(Arrays.asList(this.item(1, "HTTP", "{not json")), this.ctx(null, null));
		assertThat(results.get(0).result()).isEqualTo("ERROR");
		results = this.engine.run(Arrays.asList(this.item(1, "PYTHON", "{}")), this.ctx(null, null));
		assertThat(results.get(0).message()).contains("알 수 없는 확인 종류");
		results = this.engine.run(Arrays.asList(this.item(1, "HTTP", "{}")), this.ctx(null, null));
		assertThat(results.get(0).message()).contains("path");
	}

	@Test
	void 서버가_없으면_통신_오류로_ERROR() {
		this.server.stop(0);
		List<CheckResult> results = this.engine.run(Arrays.asList(this.item(1, "HTTP", "{\"path\":\"/api/persons\"}")), this.ctx(null, null));
		assertThat(results.get(0).result()).isEqualTo("ERROR");
		assertThat(results.get(0).message()).contains("서버를 부르지 못했습니다");
	}

	@Test
	void 실제_값은_2000자까지만_남긴다() {
		StringBuilder big = new StringBuilder("[");
		for (int i = 0; i < 1000; i++) {
			big.append(i == 0 ? "" : ",").append("\"항목").append(i).append("\"");
		}
		big.append("]");
		CheckHttp fake = new CheckHttp() {
			@Override
			public Response call(String method, String path, Map<String, String> headers, String body) {
				return new Response(200, big.toString());
			}
		};
		List<CheckResult> results = this.engine.run(Arrays.asList(
			this.item(1, "HTTP", "{\"path\":\"/x\",\"expect\":[{\"path\":\"$\",\"contains\":\"없는값\"}]}")), new CheckContext(fake, null, null, null));
		assertThat(results.get(0).result()).isEqualTo("FAIL");
		assertThat(results.get(0).actual().length()).isLessThanOrEqualTo(2001);
	}

	@Test
	void 화면_빌드를_확인하지_못해도_남은_항목은_돈다() {
		CheckBuild broken = new CheckBuild() {
			@Override
			public Outcome build() {
				throw new CheckError("확인 불가");
			}
		};
		List<CheckResult> results = this.engine.run(Arrays.asList(this.item(1, "FRONTEND_BUILD", "{}"), this.item(2, "MANUAL", "{}")), this.ctx(null, broken));
		assertThat(results.get(0).result()).isEqualTo("ERROR");
		assertThat(results.get(1).result()).isEqualTo("MANUAL_PENDING");
	}

	@Test
	void SQL의_숫자_모양_값은_문자열_기대값과도_맞는다() {
		CheckSql sql = new CheckSql() {
			@Override
			public List<List<Object>> query(String db, String text) {
				return Arrays.asList(Arrays.<Object>asList(new java.math.BigDecimal("20261230")));
			}
		};
		List<CheckResult> results = this.engine.run(Arrays.asList(
			this.item(1, "SQL", "{\"sql\":\"SELECT 1\",\"expect\":[{\"path\":\"$[0][0]\",\"equals\":\"20261230\"}]}"),
			this.item(2, "SQL", "{\"sql\":\"SELECT 1\",\"expect\":[{\"path\":\"$[0][0]\",\"equals\":\"20261231\"}]}")), this.ctx(sql, null));
		assertThat(results.get(0).result()).isEqualTo("PASS");
		assertThat(results.get(1).result()).isEqualTo("FAIL");
	}

}
