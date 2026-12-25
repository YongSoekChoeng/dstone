package net.dstone.ai.tools.remediation;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * <pre>
 * 앱의 빌드 파일(pom.xml, build.gradle, package.json)을 읽어, 라이브러리 버전을 어디서 바꿔야 하는지(조치 경로)를 가립니다.
 * 여기서는 읽기만 합니다.
 *
 *   direct           빌드 파일에 버전이 그대로 적혀 있음
 *   versionProperty  버전이 ${속성}이고 그 속성이 빌드 파일에 있음
 *   parentOrBom      선언은 있는데 버전이 없거나 속성이 밖에 있음(부모 pom이나 BOM이 정함)
 *   managementPin    선언이 없음(하위 의존성). dependencyManagement나 constraint로 고정
 *   npmOverrides     package.json에 직접 선언이 없음
 *   jarReplace       그 종류의 빌드 파일이 없거나, 소스에 넣어 둔 jar인데 어느 빌드 파일도 선언하지 않음. jar 파일을 바꿔 넣음
 *   unknown          빌드 파일은 있는데 라이브러리 좌표(group:artifact)를 몰라 가릴 수 없음.
 *                    group을 모르면 빌드 파일에서 같은 artifactId를 선언한 곳을 찾고, 거기에도 없으면 unknown입니다
 * </pre>
 */
public class BuildFiles {

	private static final Set<String> SKIPPED = new HashSet<String>(Arrays.asList(".git", "node_modules", "target", "build"));

	/** 읽은 빌드 파일들(고칠 때 씁니다) */
	private final List<File> found = new ArrayList<File>();
	private final List<Element> poms = new ArrayList<Element>();
	private final List<String> gradles = new ArrayList<String>();
	private final List<JsonNode> packages = new ArrayList<JsonNode>();

	/** package-lock.json들(읽기만 하고 고치지 않습니다) */
	private final List<JsonNode> locks = new ArrayList<JsonNode>();

	/** 소스 트리에 넣어 둔 jar 파일 이름(빌드 산출물 폴더 제외) */
	private final Set<String> committedJars = new HashSet<String>();

	public BuildFiles(File sourceRoot) throws IOException {
		read(sourceRoot, 0);
	}

	private void read(File folder, int depth) throws IOException {
		File[] children = folder.listFiles();
		// 빌드로 만든 배포물(풀어 놓은 war·jar)은 소스가 아닙니다. 그 안의 jar를 넣어 둔 것으로 보면 안 됩니다.
		if (children == null || new File(folder, "META-INF/maven").isDirectory()) {
			return;
		}
		Arrays.sort(children);
		for (File child : children) {
			String name = child.getName();
			if (child.isDirectory()) {
				if (!SKIPPED.contains(name) && depth < 8) {
					read(child, depth + 1);
				}
			} else if (name.endsWith(".jar")) {
				committedJars.add(name);
			} else if ("pom.xml".equals(name)) {
				found.add(child);
				Element pom = parse(child);
				if (pom != null) {
					poms.add(pom);
				}
			} else if ("build.gradle".equals(name) || "build.gradle.kts".equals(name)) {
				found.add(child);
				gradles.add(new String(Files.readAllBytes(child.toPath()), StandardCharsets.UTF_8));
			} else if ("gradle.properties".equals(name)) {
				found.add(child);
			} else if ("package.json".equals(name)) {
				found.add(child);
				try {
					packages.add(new ObjectMapper().readTree(child));
				} catch (IOException e) {
					// 읽지 못하는 package.json은 없는 것으로 봅니다.
				}
			} else if ("package-lock.json".equals(name)) {
				try {
					locks.add(new ObjectMapper().readTree(child));
				} catch (IOException e) {
					// 읽지 못하는 lock 파일은 없는 것으로 봅니다.
				}
			}
		}
	}

	List<File> files() {
		return found;
	}

	/** DOCTYPE을 받지 않아 밖의 것을 가져오지 않습니다. 읽지 못하면 null입니다. */
	private static Element parse(File file) throws IOException {
		try {
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
			factory.setXIncludeAware(false);
			factory.setExpandEntityReferences(false);
			Document document = factory.newDocumentBuilder().parse(file);
			return document.getDocumentElement();
		} catch (ParserConfigurationException | SAXException e) {
			return null;
		}
	}

	/**
	 * <pre>
	 * component는 maven 라이브러리면 group:artifact, npm이면 패키지 이름입니다. purl은 종류를 가리는 데 씁니다.
	 * </pre>
	 */
	public String route(String component, String purl, String fileName) {
		String route = route(component, purl);
		// 소스에 넣어 둔 jar를 빌드 파일이 선언하지 않으면, 선언을 더해도 그 jar는 그대로 남습니다.
		if (fileName != null && committedJars.contains(fileName) && ("managementPin".equals(route) || "unknown".equals(route))) {
			return "jarReplace";
		}
		return route;
	}

	String route(String component, String purl) {
		if (purl != null && purl.startsWith("pkg:npm/")) {
			return npmRoute(component);
		}
		if (poms.isEmpty() && gradles.isEmpty()) {
			return "jarReplace";
		}
		int colon = component == null ? -1 : component.indexOf(':');
		if (colon < 0) {
			String group = component == null ? null : groupOf(component);
			return group == null ? "unknown" : route(group + ":" + component, purl);
		}
		String group = component.substring(0, colon);
		String artifact = component.substring(colon + 1);
		String managed = null;
		for (Element pom : poms) {
			for (Element dependency : dependencies(pom)) {
				if (!artifact.equals(text(dependency, "artifactId")) || !group.equals(text(dependency, "groupId"))) {
					continue;
				}
				String version = text(dependency, "version");
				String route;
				if (version == null) {
					route = null;
				} else if (version.startsWith("${")) {
					route = defines(version.substring(2, Math.max(2, version.length() - 1))) ? "versionProperty" : "parentOrBom";
				} else {
					route = "direct";
				}
				boolean inManagement = "dependencyManagement".equals(dependency.getParentNode().getParentNode().getNodeName());
				if (inManagement) {
					managed = route;
				} else if (route != null) {
					return route;
				} else if (managed == null) {
					managed = "parentOrBom";
				}
			}
		}
		Pattern declared = Pattern.compile(Pattern.quote(group + ":" + artifact) + "(:([^'\"\\s)]*))?['\"]");
		for (String gradle : gradles) {
			Matcher matcher = declared.matcher(gradle);
			if (matcher.find()) {
				String version = matcher.group(2);
				if (version == null) {
					return "parentOrBom";
				}
				return version.startsWith("$") ? "versionProperty" : "direct";
			}
		}
		return managed != null ? managed : "managementPin";
	}

	/** 그 artifactId로 선언한 group이 하나뿐이면 그 group. 없거나 여럿이면 null입니다. */
	String groupOf(String artifact) {
		Set<String> groups = new HashSet<String>();
		for (Element pom : poms) {
			for (Element dependency : dependencies(pom)) {
				if (artifact.equals(text(dependency, "artifactId")) && text(dependency, "groupId") != null) {
					groups.add(text(dependency, "groupId"));
				}
			}
		}
		Pattern declared = Pattern.compile("['\"]([A-Za-z0-9_.\\-]+):" + Pattern.quote(artifact) + "[:'\"]");
		for (String gradle : gradles) {
			Matcher matcher = declared.matcher(gradle);
			while (matcher.find()) {
				groups.add(matcher.group(1));
			}
		}
		return groups.size() == 1 ? groups.iterator().next() : null;
	}

	private String npmRoute(String component) {
		if (packages.isEmpty()) {
			return "jarReplace";
		}
		for (JsonNode node : packages) {
			if (node.path("dependencies").has(component) || node.path("devDependencies").has(component)) {
				return "direct";
			}
		}
		return "npmOverrides";
	}

	/**
	 * <pre>
	 * npm 패키지가 배포물에 들어가는지 가립니다: runtime, dev, 모르면 null.
	 * lock 파일(packages)의 dev·devOptional 표시를 먼저 보고, 거기에 없으면 package.json의 직접 선언을 봅니다.
	 * </pre>
	 */
	String npmScope(String component) {
		boolean dev = false;
		for (JsonNode entry : lockEntries(component)) {
			if (!entry.path("dev").asBoolean() && !entry.path("devOptional").asBoolean()) {
				return "runtime";
			}
			dev = true;
		}
		if (dev) {
			return "dev";
		}
		for (JsonNode node : packages) {
			if (node.path("dependencies").has(component)) {
				return "runtime";
			}
			dev = dev || node.path("devDependencies").has(component);
		}
		return dev ? "dev" : null;
	}

	/** <pre>lock 파일이 실제로 설치한다고 적은 그 패키지의 버전들입니다. 중첩 설치까지 모으며, 없으면 빈 목록입니다.</pre> */
	List<String> npmLocked(String component) {
		List<String> versions = new ArrayList<String>();
		for (JsonNode entry : lockEntries(component)) {
			String version = entry.path("version").asText(null);
			if (version != null && !versions.contains(version)) {
				versions.add(version);
			}
		}
		return versions;
	}

	/** <pre>lock 파일(packages)에서 그 패키지가 설치되는 자리들입니다.</pre> */
	private List<JsonNode> lockEntries(String component) {
		List<JsonNode> found = new ArrayList<JsonNode>();
		for (JsonNode lock : locks) {
			Iterator<Map.Entry<String, JsonNode>> entries = lock.path("packages").fields();
			while (entries.hasNext()) {
				Map.Entry<String, JsonNode> entry = entries.next();
				String key = entry.getKey();
				if (key.equals("node_modules/" + component) || key.endsWith("/node_modules/" + component)) {
					found.add(entry.getValue());
				}
			}
		}
		return found;
	}

	private boolean defines(String property) {
		for (Element pom : poms) {
			for (Element properties : children(pom, "properties")) {
				if (!children(properties, property).isEmpty()) {
					return true;
				}
			}
		}
		return false;
	}

	/** project/dependencies와 project/dependencyManagement/dependencies의 dependency (profile 안 포함) */
	private static List<Element> dependencies(Element pom) {
		List<Element> found = new ArrayList<Element>();
		List<Element> scopes = new ArrayList<Element>();
		scopes.add(pom);
		for (Element profiles : children(pom, "profiles")) {
			scopes.addAll(children(profiles, "profile"));
		}
		for (Element scope : scopes) {
			// 관리 선언을 먼저 봐야, 버전 없는 직접 선언이 그 경로를 따라갈 수 있습니다.
			for (Element management : children(scope, "dependencyManagement")) {
				for (Element list : children(management, "dependencies")) {
					found.addAll(children(list, "dependency"));
				}
			}
			for (Element list : children(scope, "dependencies")) {
				found.addAll(children(list, "dependency"));
			}
		}
		return found;
	}

	private static List<Element> children(Element parent, String name) {
		List<Element> found = new ArrayList<Element>();
		for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
			if (node instanceof Element && name.equals(node.getNodeName())) {
				found.add((Element) node);
			}
		}
		return found;
	}

	private static String text(Element parent, String name) {
		List<Element> found = children(parent, name);
		return found.isEmpty() ? null : found.get(0).getTextContent().trim();
	}

}
