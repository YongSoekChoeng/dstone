package net.dstone.ai.tools.remediation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * <pre>
 * 저장소에 배포된 버전만 고르는지 확인합니다. 저장소는 src/test/resources/remediation 아래의 가짜 폴더이고 네트워크는 쓰지 않습니다.
 * </pre>
 */
class RepositoryVersionsTest {

	private static final File ROOT = new File("src/test/resources/remediation").getAbsoluteFile();
	private static final String FOLDER = new File(ROOT, "repo-folder").getPath();
	private static final String METADATA = new File(ROOT, "repo-meta").toURI().toString();
	private static final String NPM = "npm:" + new File(ROOT, "repo-npm").toURI().toString();

	@TempDir
	Path temp;

	@Test
	void 건너뛴_번호는_다음_배포_버전을_고른다() {
		for (String repository : new String[] { FOLDER, METADATA, "maven:" + METADATA }) {
			RepositoryVersions.Choice choice = choose(repository, "com.example:lib-a", "1.0.2");
			assertThat(choice.version()).isEqualTo("1.0.3");
			assertThat(choice.unknown()).isEmpty();
		}
	}

	@Test
	void 같은_major에_해결판이_없으면_고르지_않는다() {
		RepositoryVersions.Choice choice = choose(FOLDER, "com.example:lib-b", "1.0.2");

		assertThat(choice.version()).isNull();
		assertThat(choice.highest()).isEqualTo("1.0.1");
		assertThat(new RepositoryVersions(Arrays.asList(FOLDER))
				.choose(Arrays.asList("com.example:lib-b"), false, "1.0.0", "1.0.2", true).version()).isEqualTo("2.0.0");
	}

	@Test
	void 시험판은_고르지_않는다() {
		assertThat(choose(FOLDER, "com.example:lib-c", "1.0.2").version()).isEqualTo("1.0.3");
		assertThat(choose(METADATA, "com.example:lib-c", "1.0.2").version()).isEqualTo("1.0.3");
		assertThat(new RepositoryVersions(Arrays.asList(NPM)).choose(Arrays.asList("widget"), true, "^1.0.0", "1.0.1", false)
				.version()).isEqualTo("1.0.3");
	}

	@Test
	void 저장소를_못_읽으면_해결_버전을_그대로_두고_알린다() {
		for (String repository : new String[] { new File(ROOT, "none").getPath(), "unknown-scheme://x", NPM }) {
			RepositoryVersions.Choice choice = choose(repository, "com.example:lib-a", "1.0.2");
			assertThat(choice.version()).isEqualTo("1.0.2");
			assertThat(choice.unknown()).containsExactly("com.example:lib-a");
		}
		// 한 저장소를 못 읽었으면, 나머지에 해결판이 없어도 '없다'고 하지 않습니다.
		RepositoryVersions.Choice choice = new RepositoryVersions(Arrays.asList(FOLDER, new File(ROOT, "none").getPath()))
				.choose(Arrays.asList("com.example:lib-b"), false, "1.0.0", "1.0.2", false);
		assertThat(choice.version()).isEqualTo("1.0.2");
		assertThat(choice.unknown()).containsExactly("com.example:lib-b");
	}

	@Test
	void Tool은_가족을_모두에게_배포된_같은_버전으로_맞춘다() throws Exception {
		Map<String, Object> result = update(Arrays.asList(FOLDER), "fam-one", "1.0.1");

		// fam-two에는 1.0.2가 있고 fam-one에도 있으므로 둘 다 1.0.2
		assertThat((List<?>) result.get("updated")).extracting("to").containsExactly("1.0.2", "1.0.2");
		assertThat(Files.readString(temp.resolve("overlay/pom.xml"))).contains("lib-a</artifactId><version>1.0.0<", "fam-one</artifactId><version>1.0.2<",
				"fam-two</artifactId><version>1.0.2<");

		Map<String, Object> next = update(Arrays.asList(FOLDER), "fam-one", "1.0.3");
		assertThat((List<?>) next.get("updated")).extracting("to").containsExactly("1.0.4", "1.0.4");

		Map<String, Object> none = update(Arrays.asList(FOLDER), "fam-one", "1.0.5");
		assertThat((List<?>) none.get("updated")).isEmpty();
		assertThat((List<?>) none.get("skipped")).extracting("reason").containsExactly("noPublishedFix", "noPublishedFix");
		assertThat((List<?>) none.get("skipped")).extracting("highestPublished").containsExactly("1.0.4", "1.0.4");
		assertThat((List<?>) none.get("changedFiles")).isEmpty();
	}

	@Test
	void Tool은_확인하지_못하면_표시하고_저장소를_안_주면_그대로_한다() throws Exception {
		Map<String, Object> unknown = update(Arrays.asList(new File(ROOT, "none").getPath()), "lib-a", "1.0.2");
		assertThat((List<?>) unknown.get("updated")).extracting("to").containsExactly("1.0.2");
		assertThat((List<?>) unknown.get("updated")).extracting("availabilityUnknown").containsExactly(true);

		Map<String, Object> plain = update(null, "lib-a", "1.0.2");
		assertThat((List<?>) plain.get("updated")).extracting("to").containsExactly("1.0.2");
		assertThat(((List<?>) plain.get("updated")).get(0).toString()).doesNotContain("availabilityUnknown");
	}

	private static RepositoryVersions.Choice choose(String repository, String component, String target) {
		return new RepositoryVersions(Arrays.asList(repository)).choose(Arrays.asList(component), false, "1.0.0", target, false);
	}

	/** artifact 하나에 검출이 있는 앱을 만들어 Tool을 돌립니다. fam 이름이면 fam-one과 fam-two가 한 가족인 의존성 트리를 함께 줍니다. */
	private Map<String, Object> update(List<String> repositories, String artifact, String target) throws Exception {
		Path source = Files.createDirectories(temp.resolve("source"));
		Path overlay = temp.resolve("overlay");
		Files.deleteIfExists(overlay.resolve("pom.xml"));
		StringBuilder pom = new StringBuilder("<project>\n  <artifactId>app</artifactId>\n  <dependencies>\n");
		for (String name : new String[] { "lib-a", "fam-one", "fam-two" }) {
			pom.append("    <dependency><groupId>com.example</groupId><artifactId>").append(name)
					.append("</artifactId><version>1.0.0</version></dependency>\n");
		}
		Files.writeString(source.resolve("pom.xml"), pom.append("  </dependencies>\n</project>\n").toString());
		Files.writeString(temp.resolve("tree.txt"), artifact.startsWith("fam-")
				? "+- com.example:fam-one:jar:1.0.0:compile\n+- com.example:fam-two:jar:1.0.0:compile\n" : "");
		Finding.Builder b = new Finding.Builder();
		b.id = "1";
		b.targetKind = Finding.COMPONENT;
		b.component = "com.example:" + artifact;
		b.componentVersion = "1.0.0";
		b.facts.put("componentFixVersion", target);
		FindingFile.writeAll(temp.resolve("findings.jsonl").toFile(), new ArrayList<Finding>(Arrays.asList(b.build())));
		Files.writeString(temp.resolve("groups.json"), "{\"groups\":[{\"ids\":[\"1\"]}]}");
		return new BuildFileTool().updateBuildVersions(temp.resolve("groups.json").toString(),
				temp.resolve("findings.jsonl").toString(), source.toString(), overlay.toString(), false,
				Arrays.asList(temp.resolve("tree.txt").toString()), repositories, null, null, null);
	}

}
