package net.dstone.ai.tools.remediation.format;

import java.io.File;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.tools.remediation.Finding;
import net.dstone.ai.tools.remediation.FindingLevel;

/**
 * <pre>
 * SARIF 2.1.0 파일을 읽습니다. 여러 점검 도구가 같이 쓰는 형식이라, 표준에 있는 칸만 보고 도구 이름으로 나누지 않습니다.
 * result 하나가 검출 한 건입니다.
 *
 * 라이브러리 검출로 보는 기준: 위치에 줄 번호가 없고, 가리키는 파일이 라이브러리 묶음(jar 등)이거나 패키지 목록 파일일 때.
 * </pre>
 */
public class SarifFormat implements FindingFormat {

	private static final ObjectMapper MAPPER = new ObjectMapper();

	private static final Pattern CWE = Pattern.compile("(?i)cwe[-/:_ ]?0*(\\d+)");

	/**
	 * 라이브러리 묶음 파일이나 패키지 목록 파일이 경로에 있는지 봅니다. 묶음 안의 파일(x.jar/META-INF/...)이나
	 * 목록 뒤에 붙는 ?표시도 있습니다. 묶음 1: 앞 경로까지, 묶음 2: 파일 이름, 묶음 3: ? 뒤
	 */
	private static final Pattern LIBRARY_FILE = Pattern.compile(
			"(?i)^(?:[^?]*/)??([^/?]+\\.(?:jar|war|ear|aar|dll|exe|nupkg|whl|egg|gem)|package(?:-lock)?\\.json|yarn\\.lock|pnpm-lock\\.yaml)(?=/|\\?|$)[^?]*(?:\\?(.*))?$");

	@Override
	public String name() {
		return "sarif";
	}

	@Override
	public boolean accepts(File file) {
		Map<String, JsonToken> fields = JsonShape.topFields(file);
		return fields.get("runs") == JsonToken.START_ARRAY && (fields.containsKey("version") || fields.containsKey("$schema"));
	}

	@Override
	public void read(File file, FindingSink sink) throws IOException {
		JsonNode root = MAPPER.readTree(file);
		for (JsonNode run : root.path("runs")) {
			readRun(run, sink);
		}
	}

	private void readRun(JsonNode run, FindingSink sink) throws IOException {
		JsonNode driver = run.path("tool").path("driver");
		String toolName = JsonShape.text(driver, "name");
		String toolVersion = JsonShape.text(driver, "semanticVersion");
		if (toolVersion == null) {
			toolVersion = JsonShape.text(driver, "version");
		}
		Map<String, JsonNode> rules = new HashMap<String, JsonNode>();
		for (JsonNode extension : run.path("tool").path("extensions")) {
			for (JsonNode rule : extension.path("rules")) {
				rules.put(rule.path("id").asText(), rule);
			}
		}
		for (JsonNode rule : driver.path("rules")) {
			rules.put(rule.path("id").asText(), rule);
		}
		for (JsonNode result : run.path("results")) {
			Finding.Builder b = new Finding.Builder();
			b.tool = toolName;
			b.toolVersion = toolVersion;
			b.rule = JsonShape.text(result, "ruleId");
			if (b.rule == null) {
				b.rule = JsonShape.text(result.path("rule"), "id");
			}
			JsonNode rule = ruleOf(run, result, b.rule, rules);
			if (b.rule == null) {
				b.rule = JsonShape.text(rule, "id");
			}
			fillRule(b, result, rule);
			fillLocation(b, run, result.path("locations").path(0));
			b.message = messageOf(result, rule);
			b.sourceKey = keyOf(result);
			if (result.path("suppressions").size() > 0) {
				b.raw.put("suppressed", Boolean.TRUE);
			}
			sink.accept(b.build());
		}
	}

	private static JsonNode ruleOf(JsonNode run, JsonNode result, String ruleId, Map<String, JsonNode> rules) {
		if (ruleId != null && rules.containsKey(ruleId)) {
			return rules.get(ruleId);
		}
		int index = result.path("ruleIndex").asInt(result.path("rule").path("index").asInt(-1));
		return index < 0 ? MAPPER.missingNode() : run.path("tool").path("driver").path("rules").path(index);
	}

	private void fillRule(Finding.Builder b, JsonNode result, JsonNode rule) {
		b.ruleName = JsonShape.text(rule, "name");
		if (b.ruleName == null) {
			b.ruleName = JsonShape.text(rule.path("shortDescription"), "text");
		}

		b.severity = JsonShape.text(result, "level");
		if (b.severity == null) {
			b.severity = JsonShape.text(rule.path("defaultConfiguration"), "level");
		}
		if (b.severity == null) {
			// 표준에서 level이 없으면 warning입니다.
			b.severity = "warning";
		}

		Set<String> tags = new LinkedHashSet<String>();
		for (JsonNode tag : rule.path("properties").path("tags")) {
			tags.add(tag.asText());
		}
		for (JsonNode tag : result.path("properties").path("tags")) {
			tags.add(tag.asText());
		}
		Set<String> cwes = new LinkedHashSet<String>();
		List<String> others = new ArrayList<String>();
		for (String tag : tags) {
			Matcher matcher = CWE.matcher(tag);
			if (matcher.find()) {
				cwes.add("CWE-" + matcher.group(1));
			} else {
				others.add(tag);
			}
		}
		for (JsonNode relationship : rule.path("relationships")) {
			addCwe(cwes, relationship.path("target"));
		}
		for (JsonNode taxon : result.path("taxa")) {
			addCwe(cwes, taxon);
		}
		b.category = JsonShape.text(rule.path("properties"), "category");
		if (b.category == null && !others.isEmpty()) {
			b.category = others.get(0);
		}

		if (!tags.isEmpty()) {
			b.raw.put("tags", new ArrayList<String>(tags));
		}
		if (!cwes.isEmpty()) {
			b.raw.put("cwe", new ArrayList<String>(cwes));
		}
		String helpUri = JsonShape.text(rule, "helpUri");
		if (helpUri != null) {
			b.raw.put("helpUri", helpUri);
		}

		// security-severity(0~10 점수)가 있으면 그것이 level 낱말보다 정확합니다.
		String score = JsonShape.text(result.path("properties"), "security-severity");
		if (score == null) {
			score = JsonShape.text(rule.path("properties"), "security-severity");
		}
		b.level = levelOf(b.severity, score);
		if (score != null) {
			b.raw.put("securitySeverity", score);
		}
	}

	private static void addCwe(Set<String> cwes, JsonNode reference) {
		String component = reference.path("toolComponent").path("name").asText("");
		String id = JsonShape.text(reference, "id");
		if (id != null && "CWE".equalsIgnoreCase(component)) {
			Matcher matcher = CWE.matcher(id);
			cwes.add(matcher.find() ? "CWE-" + matcher.group(1) : "CWE-" + id);
		}
	}

	private static FindingLevel levelOf(String severity, String score) {
		if (score != null) {
			try {
				return FindingLevel.fromScore(Double.parseDouble(score));
			} catch (NumberFormatException e) {
				// 숫자가 아니면 level 낱말로 정합니다.
			}
		}
		String word = severity.toLowerCase(Locale.ROOT);
		if ("error".equals(word)) {
			return FindingLevel.HIGH;
		}
		if ("warning".equals(word)) {
			return FindingLevel.MEDIUM;
		}
		return "note".equals(word) ? FindingLevel.LOW : FindingLevel.INFO;
	}

	private void fillLocation(Finding.Builder b, JsonNode run, JsonNode location) {
		JsonNode physical = location.path("physicalLocation");
		JsonNode artifact = physical.path("artifactLocation");
		String uri = JsonShape.text(artifact, "uri");
		if (uri == null) {
			uri = JsonShape.text(run.path("artifacts").path(artifact.path("index").asInt(-1)).path("location"), "uri");
		}
		b.file = uri == null ? null : pathOf(uri);
		b.line = JsonShape.number(physical.path("region"), "startLine");
		b.endLine = JsonShape.number(physical.path("region"), "endLine");

		JsonNode logical = location.path("logicalLocations").path(0);
		int index = logical.path("index").asInt(-1);
		if (index >= 0 && JsonShape.text(logical, "fullyQualifiedName") == null) {
			logical = run.path("logicalLocations").path(index);
		}
		fillLogical(b, logical);

		if (b.line == null && b.file != null) {
			Matcher library = LIBRARY_FILE.matcher(b.file);
			if (library.matches()) {
				b.targetKind = Finding.COMPONENT;
				// 목록 파일이면 ? 뒤의 마지막 것이 문제의 라이브러리이고, 아니면 묶음 파일 이름입니다.
				String entry = library.group(2);
				b.component = entry == null || entry.isEmpty() ? library.group(1) : entry.substring(entry.lastIndexOf('/') + 1);
				// 점검한 PC의 폴더 경로는 버리고 파일 이름만 남깁니다.
				b.file = library.group(1);
			}
		}
	}

	/**
	 * <pre>
	 * 논리 위치에서 클래스와 메소드 이름을 읽습니다. 메소드 이름은 매개변수를 뺀 이름이고 생성자는 &lt;init&gt;입니다.
	 * 지역 변수 위치("클래스.메소드(..)#이름")는 그 변수가 든 메소드를 적습니다.
	 * </pre>
	 */
	private static void fillLogical(Finding.Builder b, JsonNode logical) {
		String full = JsonShape.text(logical, "fullyQualifiedName");
		if (full == null) {
			full = JsonShape.text(logical, "name");
		}
		if (full == null) {
			return;
		}
		String kind = logical.path("kind").asText("");
		int local = full.indexOf('#');
		if (local >= 0) {
			full = full.substring(0, local);
		}
		if ("type".equals(kind) || "class".equals(kind)) {
			b.className = full;
		} else if ("function".equals(kind) || "method".equals(kind) || full.indexOf('(') >= 0) {
			boolean constructor = full.startsWith("new ");
			int parameters = full.indexOf('(');
			String head = parameters < 0 ? full : full.substring(0, parameters);
			if (constructor) {
				b.className = head.substring(4);
				b.methodName = "<init>";
				return;
			}
			int dot = head.lastIndexOf('.');
			b.methodName = head.substring(dot + 1);
			if (dot > 0) {
				b.className = head.substring(0, dot);
			}
		} else if ("member".equals(kind) && full.lastIndexOf('.') > 0) {
			b.className = full.substring(0, full.lastIndexOf('.'));
		}
	}

	/**
	 * <pre>
	 * file: 주소는 경로 부분만 남기고, 역슬래시는 /로, %20 같은 글자는 원래 글자로 바꿉니다.
	 * </pre>
	 */
	static String pathOf(String uri) {
		String text = uri.replace('\\', '/');
		if (text.startsWith("file:")) {
			text = text.substring(5);
			while (text.startsWith("//")) {
				text = text.substring(1);
			}
			// /C:/... 모양이면 앞 /를 뗍니다.
			if (text.length() > 2 && text.charAt(0) == '/' && text.charAt(2) == ':') {
				text = text.substring(1);
			}
		}
		if (text.indexOf('%') >= 0) {
			try {
				// URLDecoder는 +를 빈칸으로 바꾸므로 미리 막아 둡니다.
				text = URLDecoder.decode(text.replace("+", "%2B"), StandardCharsets.UTF_8);
			} catch (IllegalArgumentException e) {
				return text;
			}
		}
		return text;
	}

	/**
	 * <pre>
	 * 메시지를 만듭니다. 규칙에 틀(messageStrings)이 있고 채울 값(arguments)이 있으면 그것이 어디서 무엇이 문제인지 더 자세해서 먼저 씁니다.
	 * </pre>
	 */
	private static String messageOf(JsonNode result, JsonNode rule) {
		JsonNode message = result.path("message");
		String text = JsonShape.text(message, "text");
		String id = JsonShape.text(message, "id");
		if (id != null && (text == null || message.path("arguments").size() > 0)) {
			String template = JsonShape.text(rule.path("messageStrings").path(id), "text");
			text = template != null ? template : text;
		}
		if (text != null) {
			int i = 0;
			for (JsonNode argument : message.path("arguments")) {
				text = text.replace("{" + i + "}", argument.asText());
				i++;
			}
		}
		return text;
	}

	private static String keyOf(JsonNode result) {
		Map<String, String> prints = new LinkedHashMap<String, String>();
		JsonNode node = result.path("fingerprints").size() > 0 ? result.path("fingerprints") : result.path("partialFingerprints");
		Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
		while (fields.hasNext()) {
			Map.Entry<String, JsonNode> field = fields.next();
			prints.put(field.getKey(), field.getValue().asText());
		}
		if (!prints.isEmpty()) {
			return String.join("|", prints.values());
		}
		return JsonShape.text(result, "guid");
	}

}
