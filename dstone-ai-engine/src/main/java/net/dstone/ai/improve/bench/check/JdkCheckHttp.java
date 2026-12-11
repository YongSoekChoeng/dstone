package net.dstone.ai.improve.bench.check;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/**
 * <pre>
 * JDK HttpClient로 테스트 서버를 부르는 CheckHttp입니다.
 * 쿠키 저장소를 하나 갖습니다. 묶음마다 새로 만들면 로그인 세션이 묶음 안에서만 이어집니다.
 * 응답 본문은 1MB까지만 읽습니다.
 * </pre>
 */
public class JdkCheckHttp implements CheckHttp {

	private static final int BODY_MAX = 1024 * 1024;

	private final String baseUrl;
	private final HttpClient client;

	/**
	 * @param baseUrl 테스트 서버 주소(예: http://localhost:18081). 끝의 /는 있어도 없어도 됩니다.
	 */
	public JdkCheckHttp(String baseUrl) {
		this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
		this.client = HttpClient.newBuilder()
			.cookieHandler(new CookieManager())
			.connectTimeout(Duration.ofSeconds(10))
			.followRedirects(HttpClient.Redirect.NEVER)
			.build();
	}

	@Override
	public Response call(String method, String path, Map<String, String> headers, String body) {
		String target = path.startsWith("/") ? path : "/" + path;
		try {
			HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(this.baseUrl + target)).timeout(Duration.ofSeconds(60));
			boolean hasType = false;
			for (Map.Entry<String, String> h : headers.entrySet()) {
				request.header(h.getKey(), h.getValue());
				hasType = hasType || "content-type".equalsIgnoreCase(h.getKey());
			}
			if (body != null && !hasType) {
				request.header("Content-Type", "application/json; charset=UTF-8");
			}
			request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
			HttpResponse<byte[]> response = this.client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
			byte[] bytes = response.body();
			int length = Math.min(bytes.length, BODY_MAX);
			return new Response(response.statusCode(), new String(bytes, 0, length, StandardCharsets.UTF_8));
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new CheckError("서버 호출이 중단됐습니다: " + method + " " + target);
		} catch (Exception e) {
			throw new CheckError("서버를 부르지 못했습니다: " + method + " " + target + " - " + e.getClass().getSimpleName() + ": " + e.getMessage());
		}
	}

}
