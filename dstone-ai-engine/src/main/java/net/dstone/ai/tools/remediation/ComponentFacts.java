package net.dstone.ai.tools.remediation;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <pre>
 * 라이브러리 검출에 빈 이름·버전, 해결 버전, 조치 경로를 채웁니다. 소스 검출은 그대로 둡니다.
 *
 * 덧붙이는 facts:
 *   fixVersion, fixAbove, majorChange      이 취약점 하나를 벗어나는 가장 낮은 버전(above면 그보다 뒤)
 *   componentFixVersion, componentFixAbove, componentMajorChange
 *                                          그 라이브러리의 (계산할 수 있는) 모든 취약점을 벗어나는 가장 낮은 버전
 *   componentFixPartial                    true면 계산하지 못한 취약점이 있어 위 버전으로 올려도 그것은 남을 수 있음
 *   fixUnknown                             fixVersion을 계산하지 못한 이유:
 *                                          noCurrentVersion(지금 버전을 모름), noRange(영향 범위가 없음), noFixedVersion(고쳐진 버전이 범위에 없음)
 *   noFixVersion                           true면 올릴 버전을 정하지 못함(빌드 파일을 고칠 때 건너뛰는 조건과 같음)
 *   fixRoute                               버전을 바꿀 곳(BuildFiles)
 *   dependencyScope                        배포물에 들어가는지: runtime, dev(npm), test, provided(maven). 모르면 적지 않음
 *   lockedVersion, lockedVersions          (npm) lock 파일이 실제로 설치하는 버전. 여럿이면 lockedVersion은 가장 낮은 것이고 전체는 lockedVersions
 *   lockedFixed                            (npm) true면 설치되는 버전이 모두 componentFixVersion 이상(above면 뒤)이고 영향 범위 밖.
 *                                          componentFixPartial이면 true로 보지 않음. lock 파일이 없으면 적지 않음
 *   publishedFixVersion                    저장소를 확인했을 때 실제로 올리게 될 버전(빌드 파일을 고칠 때와 같은 규칙)
 *   noPublishedFix, publishedHighest       같은 major에 해결 버전 이상으로 배포된 것이 없음, 그 major에서 배포된 가장 높은 버전
 *
 * group을 모르는 라이브러리는 의존성 트리 파일(DependencyTree)에 있으면 group:artifact로 채웁니다.
 * </pre>
 */
public final class ComponentFacts {

	private static final List<String> NAMES = Arrays.asList("fixVersion", "fixAbove", "majorChange", "componentFixVersion",
			"componentFixAbove", "componentMajorChange", "componentFixPartial", "fixUnknown", "noFixVersion", "fixRoute", "publishedFixVersion",
			"publishedHighest", "noPublishedFix", "dependencyScope",
			"lockedVersion", "lockedVersions", "lockedFixed");

	private static final Pattern VERSIONED = Pattern.compile("(.+?)-\\d+\\..*\\.jar");

	private ComponentFacts() {
	}

	/**
	 * <pre>
	 * libDirs 아래에서 파일 이름이 같은 jar를 찾아 빈 이름·버전을 읽습니다.
	 * 결과의 summary는 건수(components, computed, majorChange, unknown별, routes별, fromJar)입니다. 라이브러리 단위 수는 libraries 이름이 붙습니다.
	 * </pre>
	 */
	public static Result enrich(List<Finding> findings, File sourceRoot, List<File> libDirs) throws IOException {
		return enrich(findings, sourceRoot, libDirs, DependencyTree.read(null));
	}

	public static Result enrich(List<Finding> findings, File sourceRoot, List<File> libDirs, DependencyTree tree) throws IOException {
		Map<String, File> jars = new LinkedHashMap<String, File>();
		for (File folder : libDirs) {
			collectJars(folder, jars);
		}
		BuildFiles buildFiles = sourceRoot == null ? null : new BuildFiles(sourceRoot);

		List<Finding> named = new ArrayList<Finding>();
		Map<String, List<Map<?, ?>>> rangesByLibrary = new LinkedHashMap<String, List<Map<?, ?>>>();
		Set<String> partial = new HashSet<String>();
		Map<String, ComponentVersions.Coordinates> read = new LinkedHashMap<String, ComponentVersions.Coordinates>();
		int fromJar = 0;
		int fromTree = 0;
		for (Finding finding : findings) {
			if (!Finding.COMPONENT.equals(finding.targetKind())) {
				named.add(finding);
				continue;
			}
			Finding filled = finding;
			if (finding.componentVersion() == null && finding.file() != null && jars.containsKey(finding.file())) {
				filled = fill(finding, jars.get(finding.file()), read);
				if (filled.componentVersion() != null) {
					fromJar++;
				}
			}
			Finding located = locate(filled, tree);
			if (located != filled) {
				filled = located;
				fromTree++;
			}
			named.add(filled);
			List<Map<?, ?>> ranges = rangesByLibrary.get(library(filled));
			if (ranges == null) {
				ranges = new ArrayList<Map<?, ?>>();
				rangesByLibrary.put(library(filled), ranges);
			}
			// 이 취약점의 해결 버전을 계산할 수 있는 것만 라이브러리 전체 계산에 넣습니다.
			if (ComponentVersions.readable(filled.componentVersion())
					&& ComponentVersions.fix(filled.componentVersion(), affected(filled)) != null) {
				ranges.addAll(affected(filled));
			} else {
				partial.add(library(filled));
			}
		}

		Map<String, Integer> unknown = new TreeMap<String, Integer>();
		Map<String, Integer> routes = new TreeMap<String, Integer>();
		Map<String, Boolean> libraryMajor = new LinkedHashMap<String, Boolean>();
		List<Finding> result = new ArrayList<Finding>();
		int components = 0;
		int computed = 0;
		int major = 0;
		for (Finding finding : named) {
			if (!Finding.COMPONENT.equals(finding.targetKind())) {
				result.add(finding);
				continue;
			}
			components++;
			Finding.Builder b = finding.toBuilder();
			b.facts.keySet().removeAll(NAMES);
			String current = finding.componentVersion();
			if (!ComponentVersions.readable(current)) {
				fail(b, "noCurrentVersion", unknown);
			} else {
				List<Map<?, ?>> own = affected(finding);
				ComponentVersions.Fix fix = ComponentVersions.fix(current, own);
				if (fix == null) {
					fail(b, own.isEmpty() ? "noRange" : "noFixedVersion", unknown);
				} else {
					computed++;
					major += fix.majorChange() ? 1 : 0;
					put(b, "fixVersion", "fixAbove", "majorChange", fix);
				}
				ComponentVersions.Fix whole = ComponentVersions.fix(current, rangesByLibrary.get(library(finding)));
				if (whole != null) {
					put(b, "componentFixVersion", "componentFixAbove", "componentMajorChange", whole);
					b.facts.put("componentFixPartial", partial.contains(library(finding)));
					libraryMajor.put(library(finding), whole.majorChange());
				}
			}
			if (UpdatePlan.hasNoFixVersion(b.facts)) {
				b.facts.put("noFixVersion", Boolean.TRUE);
			}
			if (buildFiles != null) {
				String route = buildFiles.route(finding.component(), finding.purl(), finding.file());
				b.facts.put("fixRoute", route);
				routes.merge(route, 1, SUM);
			}
			if (buildFiles != null && finding.purl() != null && finding.purl().startsWith("pkg:npm/")) {
				locked(b, buildFiles.npmLocked(finding.component()), rangesByLibrary.get(library(finding)),
						ComponentVersions.readable(current) ? ComponentVersions.fix(current, rangesByLibrary.get(library(finding))) : null,
						partial.contains(library(finding)));
			}
			String scope = scope(finding, buildFiles, tree);
			if (scope != null) {
				b.facts.put("dependencyScope", scope);
			}
			result.add(b.build());
		}

		int libraryMajorCount = 0;
		for (Boolean value : libraryMajor.values()) {
			libraryMajorCount += value.booleanValue() ? 1 : 0;
		}
		Map<String, Object> summary = new LinkedHashMap<String, Object>();
		summary.put("components", components);
		summary.put("computed", computed);
		summary.put("majorChange", major);
		summary.put("unknown", unknown);
		summary.put("libraries", rangesByLibrary.size());
		summary.put("librariesComputed", libraryMajor.size());
		summary.put("librariesMajorChange", libraryMajorCount);
		summary.put("fromJar", fromJar);
		summary.put("fromDependencyTree", fromTree);
		summary.put("routes", routes);
		return new Result(result, summary);
	}

	/**
	 * <pre>
	 * enrich를 거친 목록에 저장소에서 실제로 고를 버전을 덧붙입니다. major 올림은 하지 않는 기본 규칙으로 고릅니다.
	 * 배포 목록을 확인하지 못한 라이브러리에는 아무것도 적지 않습니다.
	 * </pre>
	 */
	public static List<Finding> published(List<Finding> findings, File sourceRoot, DependencyTree tree, RepositoryVersions repositories)
			throws IOException {
		Map<String, BuildFileEdit.Update> updates = new LinkedHashMap<String, BuildFileEdit.Update>();
		Map<String, String> skipped = new LinkedHashMap<String, String>();
		for (Finding finding : findings) {
			if (Finding.COMPONENT.equals(finding.targetKind())) {
				UpdatePlan.collect(finding, false, updates, skipped);
			}
		}
		Map<String, String> families = UpdatePlan.addFamily(updates, tree);
		Set<String> unknown = new HashSet<String>();
		List<Map<String, Object>> unpublished = new ArrayList<Map<String, Object>>();
		Map<String, String> chosen = new LinkedHashMap<String, String>();
		for (BuildFileEdit.Update update : UpdatePlan.published(new ArrayList<BuildFileEdit.Update>(updates.values()), families,
				repositories, new BuildFiles(sourceRoot), false, unknown, unpublished)) {
			chosen.put(update.component(), update.target());
		}
		Map<Object, Map<String, Object>> missing = new LinkedHashMap<Object, Map<String, Object>>();
		for (Map<String, Object> item : unpublished) {
			missing.put(item.get("component"), item);
		}
		List<Finding> result = new ArrayList<Finding>();
		for (Finding finding : findings) {
			String component = finding.component();
			// 올릴 대상에서 빠진 검출(해결 버전 모름, major 올림)에는 적지 않습니다.
			Map<String, String> own = new LinkedHashMap<String, String>();
			Map<String, BuildFileEdit.Update> mine = new LinkedHashMap<String, BuildFileEdit.Update>();
			if (Finding.COMPONENT.equals(finding.targetKind())) {
				UpdatePlan.collect(finding, false, mine, own);
			}
			if (mine.isEmpty() || unknown.contains(component)) {
				result.add(finding);
				continue;
			}
			Finding.Builder b = finding.toBuilder();
			if (chosen.containsKey(component)) {
				b.facts.put("publishedFixVersion", chosen.get(component));
			} else if (missing.containsKey(component)) {
				b.facts.put("noPublishedFix", Boolean.TRUE);
				if (missing.get(component).get("highestPublished") != null) {
					b.facts.put("publishedHighest", missing.get(component).get("highestPublished"));
				}
			}
			result.add(b.build());
		}
		return result;
	}

	/** 채운 목록과 요약 */
	public record Result(List<Finding> findings, Map<String, Object> summary) {
	}

	private static final BiFunction<Integer, Integer, Integer> SUM = new BiFunction<Integer, Integer, Integer>() {
		@Override
		public Integer apply(Integer left, Integer right) {
			return left + right;
		}
	};

	private static void fail(Finding.Builder b, String reason, Map<String, Integer> unknown) {
		b.facts.put("fixUnknown", reason);
		unknown.merge(reason, 1, SUM);
	}

	private static void put(Finding.Builder b, String version, String above, String major, ComponentVersions.Fix fix) {
		b.facts.put(version, fix.version());
		b.facts.put(above, fix.above());
		b.facts.put(major, fix.majorChange());
	}

	private static String library(Finding finding) {
		return finding.component() + "@" + finding.componentVersion();
	}

	private static List<Map<?, ?>> affected(Finding finding) {
		List<Map<?, ?>> ranges = new ArrayList<Map<?, ?>>();
		Object value = finding.raw() == null ? null : finding.raw().get("affected");
		if (value instanceof List) {
			for (Object item : (List<?>) value) {
				ranges.add((Map<?, ?>) item);
			}
		}
		return ranges;
	}

	/** <pre>lock의 설치 버전과, 그것이 이미 해결판인지를 적습니다. lock에 없으면 아무것도 적지 않습니다.</pre> */
	private static void locked(Finding.Builder b, List<String> versions, List<Map<?, ?>> ranges, ComponentVersions.Fix fix,
			boolean partial) {
		if (versions.isEmpty()) {
			return;
		}
		versions.sort(new Comparator<String>() {
			@Override
			public int compare(String left, String right) {
				return ComponentVersions.compare(left, right);
			}
		});
		b.facts.put("lockedVersion", versions.get(0));
		if (versions.size() > 1) {
			b.facts.put("lockedVersions", versions);
		}
		if (fix == null) {
			return;
		}
		boolean fixed = !partial;
		for (String version : versions) {
			fixed = fixed && ComponentVersions.fixedBy(version, fix, ranges);
		}
		b.facts.put("lockedFixed", fixed);
	}

	/** npm은 빌드 파일과 lock에서, maven은 의존성 트리에서 범위를 읽습니다. */
	private static String scope(Finding finding, BuildFiles buildFiles, DependencyTree tree) {
		if (finding.purl() != null && finding.purl().startsWith("pkg:npm/")) {
			return buildFiles == null ? null : buildFiles.npmScope(finding.component());
		}
		if (finding.purl() == null || finding.purl().startsWith("pkg:maven/")) {
			return tree.scopeOf(finding.component());
		}
		return null;
	}

	/** group이 없는 maven 라이브러리에 의존성 트리의 group:artifact를 붙입니다. 붙일 것이 없으면 그대로 돌려줍니다. */
	private static Finding locate(Finding finding, DependencyTree tree) {
		String component = finding.component();
		if (component == null || component.indexOf(':') >= 0 || (finding.purl() != null && !finding.purl().startsWith("pkg:maven/"))) {
			return finding;
		}
		String found = tree.coordinatesOf(finding.file());
		if (found == null) {
			found = tree.coordinatesByArtifact(component);
		}
		if (found == null) {
			return finding;
		}
		Finding.Builder b = finding.toBuilder();
		b.component = found;
		return b.build();
	}

	private static Finding fill(Finding finding, File jar, Map<String, ComponentVersions.Coordinates> read) {
		if (!read.containsKey(jar.getPath())) {
			try {
				read.put(jar.getPath(), ComponentVersions.read(jar));
			} catch (IOException e) {
				// 열 수 없는 jar는 이름·버전을 못 읽은 것으로 봅니다.
				read.put(jar.getPath(), null);
			}
		}
		ComponentVersions.Coordinates coordinates = read.get(jar.getPath());
		if (coordinates == null || coordinates.version() == null) {
			return finding;
		}
		Finding.Builder b = finding.toBuilder();
		b.componentVersion = coordinates.version();
		if (coordinates.group() != null && coordinates.name() != null) {
			b.component = coordinates.group() + ":" + coordinates.name();
			b.purl = b.purl != null ? b.purl : "pkg:maven/" + coordinates.group() + "/" + coordinates.name() + "@" + coordinates.version();
		} else if (finding.purl() == null) {
			// MANIFEST의 모듈 이름은 빌드 파일의 artifactId와 다를 때가 많아, 파일 이름에서 버전을 뗀 것이 있으면 그것을 씁니다.
			String stem = stem(jar.getName(), coordinates.version());
			if (stem != null) {
				b.component = stem;
			} else if (coordinates.name() != null) {
				b.component = coordinates.name();
			}
		}
		return b.build();
	}

	/** "이름-버전.jar"의 이름. 읽은 버전과 꼭 같지 않으면(1.38과 1.38.0) 첫 "-숫자." 앞까지입니다. 그 모양이 아니면 null입니다. */
	private static String stem(String fileName, String version) {
		String suffix = "-" + version + ".jar";
		if (fileName.endsWith(suffix)) {
			return fileName.substring(0, fileName.length() - suffix.length());
		}
		Matcher matcher = VERSIONED.matcher(fileName);
		return matcher.matches() ? matcher.group(1) : null;
	}

	private static void collectJars(File folder, Map<String, File> jars) {
		File[] children = folder.listFiles();
		if (children == null) {
			return;
		}
		Arrays.sort(children);
		for (File child : children) {
			if (child.isDirectory()) {
				if (!".git".equals(child.getName()) && !"node_modules".equals(child.getName())) {
					collectJars(child, jars);
				}
			} else if (child.getName().endsWith(".jar") && !jars.containsKey(child.getName())) {
				jars.put(child.getName(), child);
			}
		}
	}

}
