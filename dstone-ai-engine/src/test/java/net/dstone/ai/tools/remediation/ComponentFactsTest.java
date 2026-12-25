package net.dstone.ai.tools.remediation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * <pre>
 * 버전 비교, 해결 버전 계산, jar에서 이름·버전 읽기, 조치 경로 판별을 확인합니다.
 * </pre>
 */
class ComponentFactsTest {

	@TempDir
	Path work;

	@Test
	void 버전_비교() {
		assertThat(ComponentVersions.compare("1.10", "1.9")).isPositive();
		assertThat(ComponentVersions.compare("1.2", "1.2.0.RELEASE")).isZero();
		assertThat(ComponentVersions.compare("1.2.0", "1.2.0.RELEASE")).isZero();
		assertThat(ComponentVersions.compare("8.0.3.Final", "8.0.3")).isZero();
		assertThat(ComponentVersions.compare("2.0.0-rc1", "2.0.0")).isNegative();
		assertThat(ComponentVersions.compare("2.0.0-M1", "2.0.0-RC1")).isNegative();
		assertThat(ComponentVersions.compare("2.0.0-rc1", "2.0.0-rc2")).isNegative();
		assertThat(ComponentVersions.compare("2.0.0.SP1", "2.0.0")).isPositive();
		assertThat(ComponentVersions.compare("31.1-jre", "32.0.0")).isNegative();
		assertThat(ComponentVersions.compare("v1.2.3", "1.2.3")).isZero();
	}

	@Test
	void 모든_범위를_벗어나는_가장_낮은_버전을_같은_major에서_먼저_고른다() {
		List<Map<String, String>> ranges = Arrays.asList(range("versionStartIncluding", "1.2.0", "versionEndExcluding", "1.2.5"),
				range("versionStartIncluding", "1.2.5", "versionEndExcluding", "1.2.8"),
				range("versionStartIncluding", "2.0.0", "versionEndExcluding", "2.0.3"));

		ComponentVersions.Fix fix = ComponentVersions.fix("1.2.1", ranges);

		assertThat(fix).isEqualTo(new ComponentVersions.Fix("1.2.8", false, false));
		assertThat(ComponentVersions.fix("1.2.1", Arrays.asList(range("versionEndExcluding", "3.0"))))
				.isEqualTo(new ComponentVersions.Fix("3.0", false, true));
		assertThat(ComponentVersions.fix("1.0", Arrays.asList(range("versionEndIncluding", "1.4"))))
				.isEqualTo(new ComponentVersions.Fix("1.4", true, false));
		assertThat(ComponentVersions.fix("1.0", Arrays.asList(range("versionStartIncluding", "0.1")))).isNull();
		assertThat(ComponentVersions.fix("1.0", new ArrayList<Map<String, String>>())).isNull();
	}

	@Test
	void jar에서_이름과_버전을_읽는다() throws IOException {
		File shaded = jar("sample-lib-1.0.jar", "META-INF/maven/org.other/other/pom.properties",
				"groupId=org.other\nartifactId=other\nversion=9\n", "META-INF/maven/org.sample/sample-lib/pom.properties",
				"groupId=org.sample\nartifactId=sample-lib\nversion=1.0\n");
		assertThat(ComponentVersions.read(shaded)).isEqualTo(new ComponentVersions.Coordinates("org.sample", "sample-lib", "1.0"));

		File manifest = jar("old.jar", "META-INF/MANIFEST.MF",
				"Manifest-Version: 1.0\nBundle-SymbolicName: org.old;singleton:=true\nBundle-Version: 2.1\n");
		assertThat(ComponentVersions.read(manifest)).isEqualTo(new ComponentVersions.Coordinates(null, "org.old", "2.1"));
	}

	@Test
	void group을_모르면_파일_이름에서_버전을_뗀_것을_이름으로_쓴다() throws IOException {
		jar("sample-lib-1.0.jar", "META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nAutomatic-Module-Name: sample.lib\nImplementation-Version: 1.0\n");

		Finding filled = ComponentFacts.enrich(Arrays.asList(library("1", "ID-1", null, null)), null, Arrays.asList(work.toFile()))
				.findings().get(0);

		assertThat(filled.component()).isEqualTo("sample-lib");
		assertThat(filled.componentVersion()).isEqualTo("1.0");
	}

	@Test
	void 조치_경로를_빌드_파일로_가린다() throws IOException {
		Files.writeString(work.resolve("pom.xml"), "<project><properties><lib.version>1</lib.version></properties>"
				+ "<dependencyManagement><dependencies>"
				+ "<dependency><groupId>g</groupId><artifactId>managed</artifactId><version>1</version></dependency>"
				+ "</dependencies></dependencyManagement><dependencies>"
				+ "<dependency><groupId>g</groupId><artifactId>plain</artifactId><version>1</version></dependency>"
				+ "<dependency><groupId>g</groupId><artifactId>prop</artifactId><version>${lib.version}</version></dependency>"
				+ "<dependency><groupId>g</groupId><artifactId>inherited</artifactId></dependency>"
				+ "<dependency><groupId>g</groupId><artifactId>managed</artifactId></dependency>"
				+ "</dependencies></project>");
		Files.writeString(work.resolve("package.json"), "{\"dependencies\":{\"widget\":\"1\"}}");
		BuildFiles files = new BuildFiles(work.toFile());

		assertThat(files.route("g:plain", null)).isEqualTo("direct");
		assertThat(files.route("g:prop", null)).isEqualTo("versionProperty");
		assertThat(files.route("g:inherited", null)).isEqualTo("parentOrBom");
		assertThat(files.route("g:managed", null)).isEqualTo("direct");
		assertThat(files.route("g:absent", null)).isEqualTo("managementPin");
		assertThat(files.route("lib.jar", null)).isEqualTo("unknown");
		// group을 몰라도 같은 artifactId 선언이 있으면 그 경로입니다.
		assertThat(files.route("plain", null)).isEqualTo("direct");
		assertThat(files.route("widget", "pkg:npm/widget@1")).isEqualTo("direct");
		assertThat(files.route("deep", "pkg:npm/deep@1")).isEqualTo("npmOverrides");

		Path empty = Files.createDirectory(work.resolve("empty"));
		assertThat(new BuildFiles(empty.toFile()).route("g:plain", null)).isEqualTo("jarReplace");
	}

	@Test
	void 라이브러리_검출에_해결_버전과_이유를_적는다() throws IOException {
		jar("sample-lib-1.0.jar", "META-INF/maven/org.sample/sample-lib/pom.properties",
				"groupId=org.sample\nartifactId=sample-lib\nversion=1.0\n");
		Finding first = library("1", "ID-1", null, range("versionEndExcluding", "1.4"));
		Finding second = library("2", "ID-2", null, range("versionStartIncluding", "1.3", "versionEndExcluding", "1.6"));
		Finding third = library("3", "ID-3", null, null);
		Finding source = Samples.source("4", "t", "R", "p/A.java", "m", 1);

		ComponentFacts.Result result = ComponentFacts.enrich(Arrays.asList(first, second, third, source), null,
				Arrays.asList(work.toFile()));

		Finding filled = result.findings().get(0);
		assertThat(filled.component()).isEqualTo("org.sample:sample-lib");
		assertThat(filled.componentVersion()).isEqualTo("1.0");
		assertThat(filled.facts()).containsEntry("fixVersion", "1.4").containsEntry("componentFixVersion", "1.6")
				.containsEntry("componentFixPartial", true);
		assertThat(result.findings().get(2).facts()).containsEntry("fixUnknown", "noRange");
		assertThat(result.findings().get(3)).isEqualTo(source);
		assertThat(filled.facts()).doesNotContainKey("noFixVersion");
		assertThat(result.summary()).containsEntry("computed", 2).containsEntry("fromJar", 3);

		ComponentFacts.Result none = ComponentFacts.enrich(Arrays.asList(first), null, Collections.<File> emptyList());
		assertThat(none.findings().get(0).facts()).containsEntry("fixUnknown", "noCurrentVersion")
				.containsEntry("noFixVersion", true);

		// 검출 자료에 해결 버전이 전혀 없는 라이브러리
		ComponentFacts.Result noData = ComponentFacts.enrich(Arrays.asList(third), null, Arrays.asList(work.toFile()));
		assertThat(noData.findings().get(0).facts()).containsEntry("noFixVersion", true)
				.doesNotContainKey("componentFixVersion");
	}

	@Test
	void lock의_설치_버전이_해결판인지_적는다() throws IOException {
		lock("node_modules/lib-a", "1.2.9", "node_modules/lib-b", "1.2.9", "node_modules/x/node_modules/lib-b", "1.2.1",
				"node_modules/lib-c", "1.2.5", "node_modules/x/node_modules/lib-c", "1.3.0");
		List<Finding> findings = ComponentFacts.enrich(Arrays.asList(npm("1", "lib-a", "versionEndExcluding", "1.2.5"),
				npm("2", "lib-b", "versionEndExcluding", "1.2.5"), npm("3", "lib-c", "versionEndExcluding", "1.2.5"),
				npm("4", "lib-d", "versionEndExcluding", "1.2.5"), npm("5", "lib-a", "versionEndIncluding", "1.2.9")),
				work.toFile(), new ArrayList<File>()).findings();

		// lib-a의 두 번째 검출(1.2.9까지 영향)이 있어 설치 버전 1.2.9는 아직 해결판이 아닙니다.
		assertThat(findings.get(0).facts()).containsEntry("lockedVersion", "1.2.9").containsEntry("lockedFixed", false)
				.doesNotContainKey("lockedVersions");
		assertThat(findings.get(4).facts()).containsEntry("lockedFixed", false);
		assertThat(findings.get(1).facts()).containsEntry("lockedVersion", "1.2.1").containsEntry("lockedFixed", false)
				.containsEntry("lockedVersions", Arrays.asList("1.2.1", "1.2.9"));
		assertThat(findings.get(2).facts()).containsEntry("lockedVersion", "1.2.5").containsEntry("lockedFixed", true);
		assertThat(findings.get(3).facts()).doesNotContainKeys("lockedVersion", "lockedFixed");
	}

	@Test
	void 설치되는_버전이_해결판이면_올리지_않는다() throws IOException {
		lock("node_modules/lib-a", "1.2.9", "node_modules/lib-b", "1.2.1");
		Files.writeString(work.resolve("package.json"), "{\"dependencies\":{\"lib-a\":\"^1.2.0\",\"lib-b\":\"^1.2.0\"}}");
		List<Finding> findings = ComponentFacts.enrich(Arrays.asList(npm("1", "lib-a", "versionEndExcluding", "1.2.5"),
				npm("2", "lib-b", "versionEndExcluding", "1.2.5")), work.toFile(), new ArrayList<File>()).findings();
		FindingFile.writeAll(work.resolve("findings.jsonl").toFile(), findings);
		Files.writeString(work.resolve("groups.json"), "{\"groups\":[{\"id\":\"G0001\",\"ids\":[\"1\",\"2\"]}]}");

		Map<String, Object> result = new BuildFileTool().updateBuildVersions(work.resolve("groups.json").toString(),
				work.resolve("findings.jsonl").toString(), work.toString(), work.resolve("overlay").toString(), false, null, null,
				null, null, null);

		assertThat((List<?>) result.get("skipped")).hasSize(1);
		assertThat(String.valueOf(result.get("skipped"))).contains("lib-a", "alreadyFixed");
		assertThat(Files.readString(work.resolve("overlay/package.json"))).contains("\"lib-a\":\"^1.2.0\"", "1.2.5");
	}

	private void lock(String... entries) throws IOException {
		StringBuilder json = new StringBuilder("{\"lockfileVersion\":3,\"packages\":{");
		for (int i = 0; i < entries.length; i += 2) {
			json.append(i == 0 ? "" : ",").append('"').append(entries[i]).append("\":{\"version\":\"").append(entries[i + 1])
					.append("\"}");
		}
		Files.writeString(work.resolve("package-lock.json"), json.append("}}").toString());
	}

	private static Finding npm(String id, String name, String bound, String version) {
		Finding.Builder b = Samples.builder(id, "t", "R" + id, "package.json", null);
		b.targetKind = Finding.COMPONENT;
		b.component = name;
		b.componentVersion = "1.2.0";
		b.purl = "pkg:npm/" + name + "@1.2.0";
		b.raw.put("affected", Arrays.asList(range(bound, version)));
		return b.build();
	}

	private static Finding library(String id, String rule, String version, Map<String, String> range) {
		Finding.Builder b = Samples.builder(id, "t", rule, "sample-lib-1.0.jar", null);
		b.targetKind = Finding.COMPONENT;
		b.component = "sample-lib-1.0.jar";
		b.componentVersion = version;
		if (range != null) {
			b.raw.put("affected", Arrays.asList(range));
		}
		return b.build();
	}

	private static Map<String, String> range(String... pairs) {
		Map<String, String> range = new LinkedHashMap<String, String>();
		for (int i = 0; i < pairs.length; i += 2) {
			range.put(pairs[i], pairs[i + 1]);
		}
		return range;
	}

	private File jar(String name, String... entries) throws IOException {
		File file = work.resolve(name).toFile();
		try (JarOutputStream out = new JarOutputStream(new FileOutputStream(file))) {
			for (int i = 0; i < entries.length; i += 2) {
				out.putNextEntry(new JarEntry(entries[i]));
				out.write(entries[i + 1].getBytes(StandardCharsets.UTF_8));
				out.closeEntry();
			}
		}
		return file;
	}

}
