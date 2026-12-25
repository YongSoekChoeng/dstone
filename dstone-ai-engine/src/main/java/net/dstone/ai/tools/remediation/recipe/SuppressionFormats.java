package net.dstone.ai.tools.remediation.recipe;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * <pre>
 * 예외 설정 형식 부품 목록입니다. 형식이 늘면 ALL에 한 줄 더합니다. 형식을 아는 것은 여기뿐입니다.
 *
 *   findbugs-filter        SpotBugs 제외 필터 XML. 규칙 + 클래스(+ 메소드)
 *   dependency-check-xml   Dependency-Check suppression XML. 라이브러리(purl, 없으면 파일 이름) + 취약점
 *   sonar-properties       SonarQube sonar.issue.ignore.multicriteria. 규칙 + 파일
 *   sarif                  SARIF의 suppressions. 어느 도구든 적을 수 있음
 * </pre>
 */
public final class SuppressionFormats {

	public static final List<SuppressionFormat> ALL = Collections.unmodifiableList(Arrays.<SuppressionFormat> asList(
			new FindBugsFilter(), new DependencyCheckXml(), new SonarProperties(), new Sarif()));

	private SuppressionFormats() {
	}

	/** 이름으로 고릅니다. 모르는 이름이면 예외입니다. */
	public static SuppressionFormat of(String name) {
		List<String> names = new ArrayList<String>();
		for (SuppressionFormat format : ALL) {
			if (format.name().equals(name)) {
				return format;
			}
			names.add(format.name());
		}
		throw new IllegalArgumentException("모르는 예외 형식입니다: " + name + " (있는 것: " + String.join(", ", names) + ")");
	}

	private static String lower(String tool) {
		return tool == null ? "" : tool.toLowerCase(Locale.ROOT);
	}

	private static String xml(String text) {
		StringBuilder out = new StringBuilder();
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '&') {
				out.append("&amp;");
			} else if (c == '<') {
				out.append("&lt;");
			} else if (c == '>') {
				out.append("&gt;");
			} else if (c == '"') {
				out.append("&quot;");
			} else if (c >= 0x20 || c == '\n' || c == '\t') {
				out.append(c);
			}
		}
		return out.toString();
	}

	/** 주석 안에는 '--'를 쓸 수 없습니다. */
	private static String comment(String text) {
		return "<!-- " + text.replace("--", "- -").replace('\r', ' ').replace('\n', ' ') + " -->";
	}

	private static final class FindBugsFilter implements SuppressionFormat {

		@Override
		public String name() {
			return "findbugs-filter";
		}

		@Override
		public String fileName() {
			return "spotbugs-exclude.xml";
		}

		@Override
		public boolean handles(String tool) {
			return lower(tool).contains("spotbugs") || lower(tool).contains("findbugs");
		}

		@Override
		public String scope(Suppression item) {
			if (item.className() == null) {
				return null;
			}
			return item.rule() + "|" + item.className() + "|" + (item.methodName() == null ? "*" : item.methodName());
		}

		@Override
		public List<String> scopesMatching(Suppression item) {
			return Arrays.asList(item.rule() + "|" + item.className() + "|*",
					item.rule() + "|" + item.className() + "|" + item.methodName());
		}

		@Override
		public String write(List<Suppression> items) {
			StringBuilder out = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<FindBugsFilter>\n");
			for (Suppression item : items) {
				out.append("  ").append(comment(item.reason())).append('\n');
				out.append("  <Match>\n    <Bug pattern=\"").append(xml(item.rule())).append("\"/>\n");
				out.append("    <Class name=\"").append(xml(item.className())).append("\"/>\n");
				if (item.methodName() != null) {
					out.append("    <Method name=\"").append(xml(item.methodName())).append("\"/>\n");
				}
				out.append("  </Match>\n");
			}
			return out.append("</FindBugsFilter>\n").toString();
		}

	}

	private static final class DependencyCheckXml implements SuppressionFormat {

		@Override
		public String name() {
			return "dependency-check-xml";
		}

		@Override
		public String fileName() {
			return "dependency-check-suppression.xml";
		}

		@Override
		public boolean handles(String tool) {
			return lower(tool).replace(" ", "-").contains("dependency-check");
		}

		@Override
		public String scope(Suppression item) {
			if (item.purl() == null && item.file() == null) {
				return null;
			}
			return (item.purl() != null ? "purl|" + item.purl() : "file|" + item.file()) + "|" + item.rule();
		}

		@Override
		public List<String> scopesMatching(Suppression item) {
			return Arrays.asList("purl|" + item.purl() + "|" + item.rule(), "file|" + item.file() + "|" + item.rule());
		}

		/** 라이브러리(또는 함께 묶여 나온 파일) 하나에 suppress 하나, 그 안에 취약점을 모두 적습니다. */
		@Override
		public String write(List<Suppression> items) {
			Map<String, List<Suppression>> targets = new LinkedHashMap<String, List<Suppression>>();
			for (Suppression item : items) {
				add(targets, item.purl(), item.file(), item);
				for (Map<?, ?> other : item.related()) {
					add(targets, (String) other.get("purl"), (String) other.get("file"), item);
				}
			}
			StringBuilder out = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
					+ "<suppressions xmlns=\"https://jeremylong.github.io/DependencyCheck/dependency-suppression.1.3.xsd\">\n");
			for (Map.Entry<String, List<Suppression>> target : targets.entrySet()) {
				Set<String> notes = new LinkedHashSet<String>();
				Set<String> rules = new LinkedHashSet<String>();
				for (Suppression item : target.getValue()) {
					notes.add(item.reason());
					rules.add(item.rule());
				}
				out.append("  <suppress>\n    <notes>").append(xml(String.join(" / ", notes))).append("</notes>\n");
				String value = target.getKey().substring(target.getKey().indexOf('|') + 1);
				if (target.getKey().startsWith("purl|")) {
					out.append("    <packageUrl>").append(xml(value)).append("</packageUrl>\n");
				} else {
					out.append("    <filePath regex=\"true\">").append(xml(".*[/\\\\]" + Pattern.quote(value))).append("</filePath>\n");
				}
				for (String rule : rules) {
					out.append("    <vulnerabilityName>").append(xml(rule)).append("</vulnerabilityName>\n");
				}
				out.append("  </suppress>\n");
			}
			return out.append("</suppressions>\n").toString();
		}

		private static void add(Map<String, List<Suppression>> targets, String purl, String file, Suppression item) {
			if (purl == null && file == null) {
				return;
			}
			String target = purl != null ? "purl|" + purl : "file|" + file;
			if (!targets.containsKey(target)) {
				targets.put(target, new ArrayList<Suppression>());
			}
			targets.get(target).add(item);
		}

	}

	private static final class SonarProperties implements SuppressionFormat {

		@Override
		public String name() {
			return "sonar-properties";
		}

		@Override
		public String fileName() {
			return "sonar-exclusions.properties";
		}

		@Override
		public boolean handles(String tool) {
			return lower(tool).contains("sonar");
		}

		@Override
		public String scope(Suppression item) {
			return item.file() == null ? null : item.rule() + "|" + item.file();
		}

		@Override
		public List<String> scopesMatching(Suppression item) {
			return Collections.singletonList(item.rule() + "|" + item.file());
		}

		@Override
		public String write(List<Suppression> items) {
			StringBuilder keys = new StringBuilder();
			StringBuilder body = new StringBuilder();
			for (int i = 0; i < items.size(); i++) {
				Suppression item = items.get(i);
				String key = "e" + (i + 1);
				keys.append(i == 0 ? "" : ",").append(key);
				body.append("# ").append(item.reason().replace('\r', ' ').replace('\n', ' ')).append('\n');
				body.append("sonar.issue.ignore.multicriteria.").append(key).append(".ruleKey=").append(item.rule()).append('\n');
				body.append("sonar.issue.ignore.multicriteria.").append(key).append(".resourceKey=**/")
						.append(item.file().replace("\\", "/")).append('\n');
			}
			return "sonar.issue.ignore.multicriteria=" + keys + "\n" + body;
		}

	}

	private static final class Sarif implements SuppressionFormat {

		@Override
		public String name() {
			return "sarif";
		}

		@Override
		public String fileName() {
			return "suppressions.sarif";
		}

		@Override
		public boolean handles(String tool) {
			return true;
		}

		@Override
		public String scope(Suppression item) {
			return item.tool() + "|" + item.rule() + "|" + item.file() + "|" + item.line();
		}

		@Override
		public List<String> scopesMatching(Suppression item) {
			return Collections.singletonList(scope(item));
		}

		@Override
		public String write(List<Suppression> items) {
			Map<String, List<Object>> byTool = new LinkedHashMap<String, List<Object>>();
			for (Suppression item : items) {
				if (!byTool.containsKey(item.tool())) {
					byTool.put(item.tool(), new ArrayList<Object>());
				}
				Map<String, Object> physical = new LinkedHashMap<String, Object>();
				if (item.file() != null) {
					physical.put("artifactLocation", map("uri", item.file()));
				}
				if (item.line() != null) {
					physical.put("region", map("startLine", item.line()));
				}
				Map<String, Object> suppression = new LinkedHashMap<String, Object>();
				suppression.put("kind", "external");
				suppression.put("status", "accepted");
				suppression.put("justification", item.reason());
				Map<String, Object> result = new LinkedHashMap<String, Object>();
				result.put("ruleId", item.rule());
				result.put("message", map("text", item.message() == null ? item.rule() : item.message()));
				if (!physical.isEmpty()) {
					result.put("locations", Collections.singletonList(map("physicalLocation", physical)));
				}
				result.put("suppressions", Collections.singletonList(suppression));
				byTool.get(item.tool()).add(result);
			}
			List<Object> runs = new ArrayList<Object>();
			for (Map.Entry<String, List<Object>> entry : byTool.entrySet()) {
				Map<String, Object> run = new LinkedHashMap<String, Object>();
				run.put("tool", map("driver", map("name", entry.getKey())));
				run.put("results", entry.getValue());
				runs.add(run);
			}
			Map<String, Object> document = new LinkedHashMap<String, Object>();
			document.put("$schema", "https://json.schemastore.org/sarif-2.1.0.json");
			document.put("version", "2.1.0");
			document.put("runs", runs);
			try {
				return new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(document);
			} catch (JsonProcessingException e) {
				throw new IllegalStateException(e);
			}
		}

		private static Map<String, Object> map(String key, Object value) {
			return Collections.singletonMap(key, value);
		}

	}

}
