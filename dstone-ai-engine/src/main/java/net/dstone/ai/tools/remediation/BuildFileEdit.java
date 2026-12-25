package net.dstone.ai.tools.remediation;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;

/**
 * <pre>
 * 라이브러리 버전을 빌드 파일(pom.xml, build.gradle, package.json)에서 올립니다. 원본은 두고, 바뀐 파일만 overlayDir의 같은 상대 경로에 씁니다.
 * 고친 곳 말고는 글자(들여쓰기, 주석, 줄 끝)를 그대로 둡니다.
 *
 *   direct           적힌 버전을 바꿈
 *   versionProperty  그 속성의 값을 바꿈(같은 속성을 쓰는 다른 라이브러리도 함께 올라가 sharedWith로 알림)
 *   parentOrBom      선언에 버전을 적거나(버전이 없을 때), 밖에서 온 속성을 그 파일에 다시 정함
 *   managementPin    맨 위 pom의 dependencyManagement, gradle의 constraints에 고정
 *   npmOverrides     package.json의 overrides에 고정
 *   jarReplace       바꾸지 않고 목록만 냄
 *
 * 이미 같거나 높은 버전이면 건드리지 않습니다. 잠금 파일(package-lock.json 따위)은 고치지 않아 다시 설치해야 합니다.
 * </pre>
 */
public final class BuildFileEdit {

	private final File sourceRoot;
	private final File overlayDir;
	private final BuildFiles buildFiles;

	/** 상대 경로 → 고치는 중인 글자 */
	private final Map<String, String> texts = new LinkedHashMap<String, String>();
	private final Map<String, Charset> charsets = new LinkedHashMap<String, Charset>();
	private final Set<String> changed = new LinkedHashSet<String>();

	/** 올릴 라이브러리 하나 */
	public record Update(String component, String purl, String current, String target, String fileName) {
	}

	/** 올린 결과. files는 바뀐 파일, skipped면 이유를 담습니다. */
	public record Done(String component, String current, String target, String route, List<String> files, String skipped,
			Set<String> sharedWith) {
	}

	public BuildFileEdit(File sourceRoot, File overlayDir) throws IOException {
		this.sourceRoot = sourceRoot;
		this.overlayDir = overlayDir;
		this.buildFiles = new BuildFiles(sourceRoot);
		for (File file : buildFiles.files()) {
			String path = sourceRoot.toPath().relativize(file.toPath()).toString().replace(File.separatorChar, '/');
			File overlaid = new File(overlayDir, path);
			// 앞 step이 이미 고친 것이 있으면 그것을 이어서 고칩니다.
			byte[] bytes = Files.readAllBytes((overlaid.isFile() ? overlaid : file).toPath());
			Charset charset = charsetOf(path, bytes);
			texts.put(path, new String(bytes, charset));
			charsets.put(path, charset);
		}
	}

	private static Charset charsetOf(String path, byte[] bytes) {
		if (path.endsWith(".xml")) {
			String head = new String(bytes, 0, Math.min(bytes.length, 200), StandardCharsets.ISO_8859_1);
			Matcher matcher = Pattern.compile("<\\?xml[^>]*encoding=[\"']([A-Za-z0-9_\\-]+)[\"']").matcher(head);
			if (matcher.find() && Charset.isSupported(matcher.group(1))) {
				return Charset.forName(matcher.group(1));
			}
		}
		return StandardCharsets.UTF_8;
	}

	public List<Done> apply(List<Update> updates) {
		List<Done> done = new ArrayList<Done>();
		for (Update update : updates) {
			done.add(apply(update));
		}
		return done;
	}

	/** 바뀐 파일을 overlayDir에 씁니다. 쓴 상대 경로를 돌려줍니다. */
	public List<String> save() throws IOException {
		for (String path : changed) {
			File file = new File(overlayDir, path);
			Files.createDirectories(file.getAbsoluteFile().getParentFile().toPath());
			Files.write(file.toPath(), texts.get(path).getBytes(charsets.get(path)));
		}
		return new ArrayList<String>(changed);
	}

	private Done apply(Update update) {
		String route = buildFiles.route(update.component(), update.purl(), update.fileName());
		Set<String> files = new LinkedHashSet<String>();
		Set<String> shared = new LinkedHashSet<String>();
		String skipped = null;
		if ("jarReplace".equals(route) || "unknown".equals(route)) {
			skipped = route;
		} else if (update.purl() != null && update.purl().startsWith("pkg:npm/")) {
			skipped = npm(update, route, files);
		} else {
			String component = update.component();
			int colon = component.indexOf(':');
			String group = colon < 0 ? buildFiles.groupOf(component) : component.substring(0, colon);
			String artifact = component.substring(colon + 1);
			skipped = maven(group, artifact, update.target(), route, files, shared);
		}
		changed.addAll(files);
		return new Done(update.component(), update.current(), update.target(), route, new ArrayList<String>(files), skipped, shared);
	}

	private String maven(String group, String artifact, String target, String route, Set<String> files, Set<String> shared) {
		boolean atLeast = false;
		for (String path : texts.keySet()) {
			if (path.endsWith("pom.xml")) {
				atLeast |= pom(path, group, artifact, target, route, files, shared);
			} else if (path.endsWith(".gradle") || path.endsWith(".kts")) {
				atLeast |= gradle(path, group, artifact, target, route, files);
			}
		}
		if ("managementPin".equals(route)) {
			for (String path : topBuildFiles()) {
				if (path.endsWith("pom.xml")) {
					pinPom(path, group, artifact, target, files);
				} else {
					pinGradle(path, group, artifact, target, files);
				}
			}
		}
		if (!files.isEmpty()) {
			return null;
		}
		return atLeast ? "alreadyAtLeast" : "noPlaceToEdit";
	}

	/** 다른 pom을 부모로 삼지 않는 pom, 그런 pom이 없으면 가장 얕은 build.gradle */
	private List<String> topBuildFiles() {
		Set<String> ids = new LinkedHashSet<String>();
		Map<String, XmlText.Node> poms = new LinkedHashMap<String, XmlText.Node>();
		for (Map.Entry<String, String> entry : texts.entrySet()) {
			if (entry.getKey().endsWith("pom.xml")) {
				XmlText.Node root = XmlText.parse(entry.getValue());
				poms.put(entry.getKey(), root);
				ids.add(childText(entry.getValue(), root, "artifactId"));
			}
		}
		List<String> top = new ArrayList<String>();
		for (Map.Entry<String, XmlText.Node> entry : poms.entrySet()) {
			XmlText.Node parent = entry.getValue().first("parent");
			if (parent == null || !ids.contains(childText(texts.get(entry.getKey()), parent, "artifactId"))) {
				top.add(entry.getKey());
			}
		}
		if (top.isEmpty()) {
			String shallowest = null;
			for (String path : texts.keySet()) {
				if ((path.endsWith(".gradle") || path.endsWith(".kts"))
						&& (shallowest == null || path.split("/").length < shallowest.split("/").length)) {
					shallowest = path;
				}
			}
			if (shallowest != null) {
				top.add(shallowest);
			}
		}
		return top;
	}

	private static String childText(String xml, XmlText.Node parent, String name) {
		XmlText.Node child = parent.first(name);
		return child == null || child.selfClosed() ? null : child.text(xml);
	}

	/** 선언한 곳을 고칩니다. 이미 높아 건드리지 않은 선언이 있으면 true입니다. */
	private boolean pom(String path, String group, String artifact, String target, String route, Set<String> files,
			Set<String> shared) {
		boolean atLeast = false;
		// 하나 고치면 글자 위치가 바뀌어, 고칠 것이 남지 않을 때까지 다시 읽습니다.
		boolean edited = true;
		while (edited) {
			edited = false;
			String xml = texts.get(path);
			XmlText.Node root = XmlText.parse(xml);
			for (XmlText.Node dependency : dependencies(root)) {
				if (!artifact.equals(childText(xml, dependency, "artifactId")) || !group.equals(childText(xml, dependency, "groupId"))) {
					continue;
				}
				XmlText.Node version = dependency.first("version");
				String text = childText(xml, dependency, "version");
				boolean managed = isManaged(root, dependency);
				if (version == null) {
					if ("parentOrBom".equals(route) && !managed) {
						insertAfter(path, dependency.first("artifactId"), "<version>" + target + "</version>");
						files.add(path);
						edited = true;
					}
				} else if (text != null && text.startsWith("${") && text.endsWith("}")) {
					String property = text.substring(2, text.length() - 1);
					XmlText.Node defined = property(root, property);
					if (defined != null) {
						String old = childText(xml, root.first("properties"), property);
						old = old == null ? defined.text(xml) : old;
						if (ComponentVersions.readable(old) && ComponentVersions.compare(old, target) >= 0) {
							atLeast = true;
						} else {
							replace(path, defined, target);
							files.add(path);
							shared.addAll(sharing(property, group + ":" + artifact));
							edited = true;
						}
					} else if (!defines(property)) {
						// 속성이 빌드 파일 어디에도 없으면(부모·BOM에서 옴) 이 파일에 다시 정합니다.
						addProperty(path, property, target);
						files.add(path);
						shared.addAll(sharing(property, group + ":" + artifact));
						edited = true;
					}
				} else if (text != null) {
					if (ComponentVersions.readable(text) && ComponentVersions.compare(text, target) >= 0) {
						atLeast = true;
					} else if (ComponentVersions.readable(text)) {
						replace(path, version, target);
						files.add(path);
						edited = true;
					}
				}
				if (edited) {
					break;
				}
			}
		}
		// 속성만 있고 선언은 다른 pom에 있는 경우
		if ("versionProperty".equals(route)) {
			atLeast |= propertyOnly(path, group, artifact, target, files, shared);
		}
		return atLeast;
	}

	private boolean propertyOnly(String path, String group, String artifact, String target, Set<String> files, Set<String> shared) {
		for (String other : texts.keySet()) {
			if (!other.endsWith("pom.xml") || other.equals(path)) {
				continue;
			}
			String xml = texts.get(other);
			for (XmlText.Node dependency : dependencies(XmlText.parse(xml))) {
				String text = childText(xml, dependency, "version");
				if (!artifact.equals(childText(xml, dependency, "artifactId")) || !group.equals(childText(xml, dependency, "groupId"))
						|| text == null || !text.startsWith("${") || !text.endsWith("}")) {
					continue;
				}
				String property = text.substring(2, text.length() - 1);
				XmlText.Node defined = property(XmlText.parse(texts.get(path)), property);
				if (defined == null) {
					continue;
				}
				String old = defined.text(texts.get(path));
				if (ComponentVersions.readable(old) && ComponentVersions.compare(old, target) >= 0) {
					return true;
				}
				replace(path, defined, target);
				files.add(path);
				shared.addAll(sharing(property, group + ":" + artifact));
				return false;
			}
		}
		return false;
	}

	private static XmlText.Node property(XmlText.Node root, String name) {
		XmlText.Node properties = root.first("properties");
		XmlText.Node found = properties == null ? null : properties.first(name);
		if (found != null) {
			return found;
		}
		XmlText.Node profiles = root.first("profiles");
		if (profiles != null) {
			for (XmlText.Node profile : profiles.children("profile")) {
				XmlText.Node inner = profile.first("properties");
				if (inner != null && inner.first(name) != null) {
					return inner.first(name);
				}
			}
		}
		return null;
	}

	private boolean defines(String name) {
		for (Map.Entry<String, String> entry : texts.entrySet()) {
			if (entry.getKey().endsWith("pom.xml") && property(XmlText.parse(entry.getValue()), name) != null) {
				return true;
			}
		}
		return false;
	}

	/** 같은 속성을 버전으로 쓰는 다른 라이브러리들 */
	private Set<String> sharing(String property, String self) {
		Set<String> found = new LinkedHashSet<String>();
		for (Map.Entry<String, String> entry : texts.entrySet()) {
			if (!entry.getKey().endsWith("pom.xml")) {
				continue;
			}
			for (XmlText.Node dependency : dependencies(XmlText.parse(entry.getValue()))) {
				String version = childText(entry.getValue(), dependency, "version");
				String name = childText(entry.getValue(), dependency, "groupId") + ":"
						+ childText(entry.getValue(), dependency, "artifactId");
				if (("${" + property + "}").equals(version) && !self.equals(name)) {
					found.add(name);
				}
			}
		}
		return found;
	}

	private static boolean isManaged(XmlText.Node root, XmlText.Node dependency) {
		for (XmlText.Node scope : scopes(root)) {
			for (XmlText.Node management : scope.children("dependencyManagement")) {
				for (XmlText.Node list : management.children("dependencies")) {
					if (list.children.contains(dependency)) {
						return true;
					}
				}
			}
		}
		return false;
	}

	private static List<XmlText.Node> scopes(XmlText.Node root) {
		List<XmlText.Node> scopes = new ArrayList<XmlText.Node>();
		scopes.add(root);
		for (XmlText.Node profiles : root.children("profiles")) {
			scopes.addAll(profiles.children("profile"));
		}
		return scopes;
	}

	private static List<XmlText.Node> dependencies(XmlText.Node root) {
		List<XmlText.Node> found = new ArrayList<XmlText.Node>();
		for (XmlText.Node scope : scopes(root)) {
			for (XmlText.Node management : scope.children("dependencyManagement")) {
				for (XmlText.Node list : management.children("dependencies")) {
					found.addAll(list.children("dependency"));
				}
			}
			for (XmlText.Node list : scope.children("dependencies")) {
				found.addAll(list.children("dependency"));
			}
		}
		return found;
	}

	private void replace(String path, XmlText.Node element, String value) {
		String xml = texts.get(path);
		texts.put(path, xml.substring(0, element.openEnd) + value + xml.substring(element.closeStart));
	}

	private void insertAfter(String path, XmlText.Node sibling, String element) {
		String xml = texts.get(path);
		texts.put(path, xml.substring(0, sibling.end) + newline(xml) + indentOf(xml, sibling.openStart) + element
				+ xml.substring(sibling.end));
	}

	/** 부모 요소의 마지막 자식 뒤에 여러 줄을 넣습니다. lines의 앞 탭 하나는 한 단계 들여쓰기입니다. */
	private void append(String path, XmlText.Node parent, List<String> lines) {
		String xml = texts.get(path);
		String parentIndent = indentOf(xml, parent.openStart);
		String unit = unitOf(xml);
		String indent = parent.children.isEmpty() ? parentIndent + unit : indentOf(xml, parent.children.get(0).openStart);
		StringBuilder block = new StringBuilder();
		for (String line : lines) {
			int depth = 0;
			while (depth < line.length() && line.charAt(depth) == '\t') {
				depth++;
			}
			block.append(indent).append(unit.repeat(depth)).append(line.substring(depth)).append(newline(xml));
		}
		// 닫는 태그가 있는 줄의 처음 앞에 넣습니다.
		int at = xml.lastIndexOf('\n', parent.closeStart) + 1;
		if (xml.substring(at, parent.closeStart).trim().isEmpty()) {
			texts.put(path, xml.substring(0, at) + block + xml.substring(at));
		} else {
			texts.put(path, xml.substring(0, parent.closeStart) + newline(xml) + block + parentIndent + xml.substring(parent.closeStart));
		}
	}

	private void addProperty(String path, String name, String value) {
		XmlText.Node root = XmlText.parse(texts.get(path));
		XmlText.Node properties = root.first("properties");
		String line = "<" + name + ">" + value + "</" + name + ">";
		if (properties != null && !properties.selfClosed()) {
			append(path, properties, List.of(line));
		} else {
			append(path, root, List.of("<properties>", "\t" + line, "</properties>"));
		}
	}

	private void pinPom(String path, String group, String artifact, String target, Set<String> files) {
		String xml = texts.get(path);
		XmlText.Node root = XmlText.parse(xml);
		List<String> dependency = List.of("<dependency>", "\t<groupId>" + group + "</groupId>",
				"\t<artifactId>" + artifact + "</artifactId>", "\t<version>" + target + "</version>", "</dependency>");
		for (XmlText.Node existing : dependencies(root)) {
			if (artifact.equals(childText(xml, existing, "artifactId")) && group.equals(childText(xml, existing, "groupId"))) {
				return;
			}
		}
		XmlText.Node management = root.first("dependencyManagement");
		XmlText.Node list = management == null ? null : management.first("dependencies");
		if (list != null && !list.selfClosed()) {
			append(path, list, dependency);
		} else {
			List<String> lines = new ArrayList<String>();
			if (management == null) {
				lines.add("<dependencyManagement>");
			}
			String prefix = management == null ? "\t" : "";
			lines.add(prefix + "<dependencies>");
			for (String line : dependency) {
				lines.add(prefix + "\t" + line);
			}
			lines.add(prefix + "</dependencies>");
			if (management == null) {
				lines.add("</dependencyManagement>");
			}
			append(path, management == null ? root : management, lines);
		}
		files.add(path);
	}

	private boolean gradle(String path, String group, String artifact, String target, String route, Set<String> files) {
		String text = texts.get(path);
		Pattern declared = Pattern.compile("(['\"])" + Pattern.quote(group + ":" + artifact) + "(?::([^'\"\\s:@]*))?(?=[:@'\"])");
		Matcher matcher = declared.matcher(text);
		StringBuilder out = new StringBuilder();
		int copied = 0;
		boolean atLeast = false;
		while (matcher.find()) {
			String version = matcher.group(2);
			if (version == null) {
				if (!"parentOrBom".equals(route)) {
					continue;
				}
				out.append(text, copied, matcher.end()).append(':').append(target);
				copied = matcher.end();
				files.add(path);
			} else if (version.startsWith("$")) {
				gradleProperty(version.replaceAll("[${}]", ""), target, files);
			} else if (ComponentVersions.readable(version) && ComponentVersions.compare(version, target) >= 0) {
				atLeast = true;
			} else {
				out.append(text, copied, matcher.start(2)).append(target);
				copied = matcher.end(2);
				files.add(path);
			}
		}
		if (copied > 0) {
			texts.put(path, out.append(text.substring(copied)).toString());
		}
		return atLeast;
	}

	/** gradle의 $이름 버전: "이름 = '값'"(ext) 또는 gradle.properties의 "이름=값" */
	private void gradleProperty(String name, String target, Set<String> files) {
		Pattern assigned = Pattern.compile("(?m)^(\\s*(?:(?:def|val|var|ext\\.)\\s*)?" + Pattern.quote(name) + "\\s*=\\s*['\"]?)([0-9][^'\"\\s]*)");
		for (String path : texts.keySet()) {
			if (path.endsWith("pom.xml") || path.endsWith(".json")) {
				continue;
			}
			Matcher matcher = assigned.matcher(texts.get(path));
			if (matcher.find() && ComponentVersions.compare(matcher.group(2), target) < 0) {
				String text = texts.get(path);
				texts.put(path, text.substring(0, matcher.start(2)) + target + text.substring(matcher.end(2)));
				files.add(path);
				return;
			}
		}
	}

	private void pinGradle(String path, String group, String artifact, String target, Set<String> files) {
		String text = texts.get(path);
		if (text.contains("'" + group + ":" + artifact + ":") || text.contains("\"" + group + ":" + artifact + ":")) {
			return;
		}
		String newline = newline(text);
		texts.put(path, text + (text.endsWith("\n") ? "" : newline) + newline + "dependencies {" + newline + "    constraints {"
				+ newline + "        implementation(\"" + group + ":" + artifact + ":" + target + "\")" + newline + "    }" + newline
				+ "}" + newline);
		files.add(path);
	}

	/** package.json 글자 안의 자리 */
	private record Span(int start, int end) {
	}

	private String npm(Update update, String route, Set<String> files) {
		boolean atLeast = false;
		for (String path : texts.keySet()) {
			if (!path.endsWith("package.json")) {
				continue;
			}
			if ("direct".equals(route)) {
				for (String section : new String[] { "dependencies", "devDependencies" }) {
					Span span = find(texts.get(path), section, update.component());
					if (span == null) {
						continue;
					}
					String text = texts.get(path);
					String declared = text.substring(span.start() + 1, span.end() - 1);
					Matcher matcher = Pattern.compile("^([\\^~]?)(\\d[\\w.\\-]*)$").matcher(declared);
					if (!matcher.matches()) {
						continue;
					}
					if (ComponentVersions.compare(matcher.group(2), update.target()) >= 0) {
						atLeast = true;
						continue;
					}
					texts.put(path, text.substring(0, span.start()) + "\"" + matcher.group(1) + update.target() + "\""
							+ text.substring(span.end()));
					files.add(path);
				}
			} else if (locks(path, update.component())) {
				override(path, update.component(), update.target());
				files.add(path);
			}
		}
		if (!files.isEmpty()) {
			return null;
		}
		return atLeast ? "alreadyAtLeast" : "noPlaceToEdit";
	}

	/** 그 package.json의 잠금 파일에 이 패키지가 있는지. 잠금 파일이 없으면 있다고 봅니다. */
	private boolean locks(String path, String name) {
		File lock = new File(new File(sourceRoot, path).getParentFile(), "package-lock.json");
		if (!lock.isFile()) {
			return true;
		}
		try {
			return Files.readString(lock.toPath(), StandardCharsets.UTF_8).contains("node_modules/" + name + "\"");
		} catch (IOException e) {
			return true;
		}
	}

	private void override(String path, String name, String target) {
		String text = texts.get(path);
		Span existing = find(text, "overrides", name);
		if (existing != null) {
			texts.put(path, text.substring(0, existing.start()) + "\"" + target + "\"" + text.substring(existing.end()));
			return;
		}
		String newline = newline(text);
		String unit = unitOf(text);
		String member = "\"" + name + "\": \"" + target + "\"";
		Span overrides = find(text, "overrides", null);
		if (overrides != null) {
			String inside = text.substring(overrides.start() + 1, overrides.end() - 1).trim();
			texts.put(path, text.substring(0, overrides.start() + 1) + newline + unit + unit + member + (inside.isEmpty() ? newline + unit : ",")
					+ text.substring(overrides.start() + 1));
			return;
		}
		int close = text.lastIndexOf('}');
		int last = close - 1;
		while (last > 0 && Character.isWhitespace(text.charAt(last))) {
			last--;
		}
		String comma = text.charAt(last) == '{' ? "" : ",";
		texts.put(path, text.substring(0, last + 1) + comma + newline + unit + "\"overrides\": {" + newline + unit + unit + member
				+ newline + unit + "}" + text.substring(last + 1));
	}

	/**
	 * <pre>
	 * 맨 위 객체의 section(객체) 안 name 값의 자리. name이 null이면 section 객체 전체의 자리입니다. 없으면 null입니다.
	 * </pre>
	 */
	private static Span find(String json, String section, String name) {
		try (JsonParser parser = new JsonFactory().createParser(json)) {
			if (parser.nextToken() != JsonToken.START_OBJECT) {
				return null;
			}
			while (parser.nextToken() == JsonToken.FIELD_NAME) {
				boolean wanted = section.equals(parser.currentName());
				JsonToken value = parser.nextToken();
				if (!wanted || value != JsonToken.START_OBJECT) {
					parser.skipChildren();
					continue;
				}
				int start = (int) parser.currentTokenLocation().getCharOffset();
				if (name == null) {
					parser.skipChildren();
					return new Span(start, (int) parser.currentTokenLocation().getCharOffset() + 1);
				}
				while (parser.nextToken() == JsonToken.FIELD_NAME) {
					boolean found = name.equals(parser.currentName());
					JsonToken inner = parser.nextToken();
					if (found && inner == JsonToken.VALUE_STRING) {
						int from = (int) parser.currentTokenLocation().getCharOffset();
						int to = from + 1;
						while (to < json.length() && json.charAt(to) != '"') {
							to += json.charAt(to) == '\\' ? 2 : 1;
						}
						return new Span(from, to + 1);
					}
					parser.skipChildren();
				}
				return null;
			}
			return null;
		} catch (IOException e) {
			return null;
		}
	}

	private static String newline(String text) {
		return text.contains("\r\n") ? "\r\n" : "\n";
	}

	private static String indentOf(String text, int at) {
		int start = text.lastIndexOf('\n', at) + 1;
		int end = start;
		while (end < text.length() && (text.charAt(end) == ' ' || text.charAt(end) == '\t')) {
			end++;
		}
		return text.substring(start, end);
	}

	/** 그 파일의 들여쓰기 한 단계: 처음 들여쓴 줄의 앞 공백 */
	private static String unitOf(String text) {
		Matcher matcher = Pattern.compile("(?m)^([ \\t]+)[<\"]").matcher(text);
		return matcher.find() ? matcher.group(1) : "\t";
	}

}
