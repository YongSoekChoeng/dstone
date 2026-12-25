package net.dstone.ai.tools.remediation;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <pre>
 * mvn dependency:tree의 결과 파일(글자 나무 모양, -DoutputFile 또는 화면 출력)을 읽어 라이브러리 좌표를 알려 줍니다.
 * Tool이 mvn을 직접 돌리지 않습니다. 빌드는 대상 앱의 저장소·프록시·플러그인에 기대고 바깥을 바꾸므로, 결과 파일을 받습니다.
 *
 *   mvn dependency:tree -DoutputFile=tree.txt -DappendOutput=true
 * </pre>
 */
public final class DependencyTree {

	/** 나무의 가지 뒤(또는 줄 머리)의 group:artifact:type[:classifier]:version[:scope] */
	private static final Pattern LINE = Pattern.compile(
			"^(?:\\[INFO\\]\\s*)?[|+\\\\\\- ]*([A-Za-z0-9_.\\-]+):([A-Za-z0-9_.\\-]+):([A-Za-z0-9_.\\-]+)((?::[A-Za-z0-9_.+\\-]+){1,3})(?:\\s.*)?$");

	private static final Set<String> SCOPES = new HashSet<String>(Arrays.asList("compile", "provided", "runtime", "test",
			"system", "import"));

	/** jar 파일 이름 → group:artifact */
	private final Map<String, String> byJar = new HashMap<String, String>();
	/** artifact → group들 */
	private final Map<String, Set<String>> groups = new HashMap<String, Set<String>>();

	/** group:버전 → 그 버전으로 함께 쓰는 artifact들 */
	private final Map<String, Set<String>> families = new HashMap<String, Set<String>>();

	/** group:artifact → 배포물에서의 범위(runtime, provided, test) */
	private final Map<String, String> scopes = new HashMap<String, String>();

	/** 여러 파일에 다른 범위로 있으면 배포물에 가장 가까운 것을 남깁니다. */
	private static final List<String> SCOPE_ORDER = Arrays.asList("runtime", "provided", "test");

	public static DependencyTree read(List<File> files) throws IOException {
		DependencyTree tree = new DependencyTree();
		if (files != null) {
			for (File file : files) {
				for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
					tree.add(line);
				}
			}
		}
		return tree;
	}

	private void add(String line) {
		Matcher matcher = LINE.matcher(line);
		if (!matcher.matches()) {
			return;
		}
		String[] rest = matcher.group(4).substring(1).split(":");
		int last = rest.length - 1;
		if (rest.length > 1 && SCOPES.contains(rest[last])) {
			scope(matcher.group(1) + ":" + matcher.group(2), rest[last]);
			last--;
		}
		String version = rest[last];
		String classifier = last > 0 ? "-" + rest[0] : "";
		String group = matcher.group(1);
		String artifact = matcher.group(2);
		byJar.put(artifact + "-" + version + classifier + ".jar", group + ":" + artifact);
		if (!groups.containsKey(artifact)) {
			groups.put(artifact, new HashSet<String>());
		}
		groups.get(artifact).add(group);
		if (!families.containsKey(group + ":" + version)) {
			families.put(group + ":" + version, new TreeSet<String>());
		}
		families.get(group + ":" + version).add(artifact);
	}

	private void scope(String coordinates, String token) {
		String scope = "compile".equals(token) || "runtime".equals(token) ? "runtime"
				: "test".equals(token) || "provided".equals(token) ? token : null;
		String before = scopes.get(coordinates);
		if (scope != null && (before == null || SCOPE_ORDER.indexOf(scope) < SCOPE_ORDER.indexOf(before))) {
			scopes.put(coordinates, scope);
		}
	}

	/** group:artifact의 범위(runtime, provided, test). 모르면 null입니다. */
	public String scopeOf(String coordinates) {
		return coordinates == null ? null : scopes.get(coordinates);
	}

	/** 그 jar 파일의 group:artifact. 모르면 null입니다. */
	public String coordinatesOf(String jarName) {
		return jarName == null ? null : byJar.get(jarName);
	}

	/** 같은 group이 같은 버전으로 함께 쓰는 artifact들. 한 배포로 나온 것들이라 같이 올려야 버전이 섞이지 않습니다. */
	public Set<String> family(String group, String version) {
		Set<String> found = families.get(group + ":" + version);
		return found == null ? Collections.<String> emptySet() : found;
	}

	/** 그 artifact의 group이 하나뿐이면 group:artifact. 없거나 여럿이면 null입니다. */
	public String coordinatesByArtifact(String artifact) {
		Set<String> found = artifact == null ? null : groups.get(artifact);
		return found != null && found.size() == 1 ? found.iterator().next() + ":" + artifact : null;
	}

}
