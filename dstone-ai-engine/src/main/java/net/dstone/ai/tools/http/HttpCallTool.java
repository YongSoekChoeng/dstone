package net.dstone.ai.tools.http;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.function.Function;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;

import reactor.core.publisher.Mono;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.RepeatableTool;
import net.dstone.ai.common.consts.Constants;
import net.dstone.common.config.ConfigProperty;
import net.dstone.common.core.BaseObject;
import net.dstone.common.utils.LogUtil;
import net.dstone.common.utils.StringUtil;
import net.dstone.common.utils.WcUtil;

/**
 * 미리 허용해 둔 호스트에만 HTTP GET 요청을 보낼 수 있는 Tool입니다. 이 Tool은 따로 켜고 끄는
 * on/off 설정이 없습니다 - allowed-hosts에 아무 호스트도 등록하지 않으면(기본값) 어떤 URL을
 * 줘도 화이트리스트에서 찾지 못해 항상 실패로 끝나기 때문에, 설정을 비워두는 것 자체가 곧
 * "이 Tool을 끈 상태"가 됩니다.
 */
@AiTool
public class HttpCallTool extends BaseObject {

	@Autowired
	private ConfigProperty configProperty;
	@Autowired
	private Environment environment;

	/**
	 * @param url 요청할 전체 URL입니다(http 또는 https). 이 URL의 호스트가 화이트리스트에 등록되어 있어야 합니다.
	 */
	// 서버가 뜰 때까지 같은 주소를 다시 찔러 보는 일이 정상이라 "반복 호출"로 세지 않습니다.
	@RepeatableTool
	@Tool(description = "사전에 허용된 호스트에 한해 HTTP GET 요청을 보내고 응답 본문을 반환한다.  url의 호스트가 화이트리스트에 없으면 거부된다.")
	public String httpGet(@ToolParam(description = "요청할 전체 URL(http 또는 https)") String url) {
		URI uri;
		try {
			uri = URI.create(url);
		} catch (IllegalArgumentException e) {
			return "실패: URL 형식이 올바르지 않습니다 - " + e.getMessage();
		}
		if (!this.isAllowedHost(uri.getHost())) {
			return "실패: 화이트리스트에 없는 호스트입니다: " + uri.getHost();
		}
		if (this.isEngineItself(uri)) {
			return "실패: 이 엔진 자신의 주소는 부를 수 없습니다: " + uri.getHost() + ":" + uri.getPort();
		}

		WebClient webClient = WcUtil.getInstance().getWebClient((int) this.timeout().toSeconds());
		try {
			HttpOutcome outcome = webClient.get()
				.uri(uri)
				.exchangeToMono(new Function<ClientResponse, Mono<HttpOutcome>>() {
					@Override
					public Mono<HttpOutcome> apply(final ClientResponse response) {
						return response.bodyToMono(String.class)
							.defaultIfEmpty("")
							.map(new Function<String, HttpOutcome>() {
								@Override
								public HttpOutcome apply(String body) {
									return HttpCallTool.this.toOutcome(response.statusCode().value(), response.statusCode().is2xxSuccessful(), body);
								}
							});
					}
				})
				.block();
			LogUtil.sysout("dstone-ai-engine tool-audit: http url=" + url + " -> HTTP " + outcome.statusCode());
			return outcome.result();
		} catch (Exception e) {
			LogUtil.sysout("dstone-ai-engine tool-audit: http url=" + url + " -> 실패 " + e.getMessage());
			return "실패: 호출 실패 - " + e.getMessage();
		}
	}

	/**
	 * <pre>
	 * WebClient가 돌려준 응답(상태 코드, 본문)을, 이 Tool이 항상 쓰는 "통과: .../실패: ..."로
	 * 시작하는 응답 문자열 형식으로 바꿔줍니다.
	 * </pre>
	 *
	 * @param statusCode HTTP 상태 코드입니다.
	 * @param success    상태 코드가 2xx(성공)인지 여부입니다.
	 * @param body       응답 본문입니다(없으면 빈 문자열).
	 */
	private HttpOutcome toOutcome(int statusCode, boolean success, String body) {
		String truncated = body.length() > this.maxResponseChars() ? body.substring(0, this.maxResponseChars()) + "...(생략)" : body;
		String result = (success ? "통과: HTTP " : "실패: HTTP ") + statusCode + "\n" + truncated;
		return new HttpOutcome(statusCode, result);
	}

	/** exchangeToMono() 콜백 안에서 벗어난 뒤에도 상태 코드(로그용)와 최종 응답 문자열을 함께 꺼내 쓰기 위한 작은 보관용 클래스입니다. */
	private record HttpOutcome(int statusCode, String result) {
	}

	/**
	 * @param host 화이트리스트에 들어있는지 확인할 호스트명입니다.
	 */
	private boolean isAllowedHost(String host) {
		if (StringUtil.isEmpty(host)) {
			return false;
		}
		List<String> allowedHosts = Binder.get(this.environment).bind(Constants.Tool.Http.PREFIX + ".allowed-hosts", Bindable.listOf(String.class)).orElse(List.of());
		return allowedHosts.contains(host);
	}

	/**
	 * <pre>
	 * 이 엔진 자신(같은 컴퓨터의 server.port)을 부르는지 봅니다. 화이트리스트에 있어도 거부합니다.
	 * 엔진에는 실행 기록과 평가 정보가 있어 Agent가 읽으면 안 됩니다(엔진개선 설계 5.7).
	 * </pre>
	 */
	boolean isEngineItself(URI uri) {
		int port = uri.getPort();
		if (port < 0) {
			port = "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
		}
		String own = this.environment.getProperty("server.port", "8080");
		if (!String.valueOf(port).equals(own.trim())) {
			return false;
		}
		String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase();
		if (host.equals("localhost") || host.equals("127.0.0.1") || host.equals("::1") || host.equals("[::1]") || host.equals("0.0.0.0")) {
			return true;
		}
		try {
			java.net.InetAddress local = java.net.InetAddress.getLocalHost();
			return host.equalsIgnoreCase(local.getHostName()) || host.equals(local.getHostAddress());
		} catch (java.io.IOException e) {
			return false;
		}
	}

	private Duration timeout() {
		String seconds = this.configProperty.getProperty(Constants.Tool.Http.PREFIX + ".timeout-seconds");
		return Duration.ofSeconds(StringUtil.isEmpty(seconds) ? 10 : Long.parseLong(seconds));
	}

	private int maxResponseChars() {
		String chars = this.configProperty.getProperty(Constants.Tool.Http.PREFIX + ".max-response-chars");
		return StringUtil.isEmpty(chars) ? 4000 : Integer.parseInt(chars);
	}

}
