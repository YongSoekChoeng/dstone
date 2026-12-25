package net.dstone.ai.tools.remediation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * <pre>
 * 사람 확인이 필요한 묶음을 미루는지, 사실에 적는 버전이 실제로 올리는 버전과 같은지 확인합니다. 저장소는 가짜 폴더입니다.
 * </pre>
 */
class UpdateHoldTest {

	private static final String REPOSITORY = new File("src/test/resources/remediation/repo-folder").getAbsolutePath();

	@TempDir
	Path temp;

	@Test
	void 답하지_않은_결정이_있는_묶음은_올리지_않는다() throws Exception {
		Map<String, Object> result = update("lib-a", false, ledger("열림"), behaviorHold());

		assertHeld(result, "openDecision");
	}

	@Test
	void 동작이_달라지는데_확정한_결정이_없으면_올리지_않는다() throws Exception {
		assertHeld(update("lib-a", true, temp.resolve("none.json").toString(), behaviorHold()), "behaviorChange");
	}

	@Test
	void 답한_묶음은_올린다() throws Exception {
		for (String status : new String[] { "답함", "기본안", "기록" }) {
			Map<String, Object> result = update("lib-a", true, ledger(status), behaviorHold());

			assertThat((List<?>) result.get("updated")).hasSize(1);
			assertThat(result.get("heldCount")).isEqualTo(0);
		}
	}

	@Test
	void 인자를_주지_않으면_전과_같다() throws Exception {
		ledger("열림");
		Map<String, Object> result = update("lib-a", true, null, null);

		assertThat((List<?>) result.get("updated")).hasSize(1);
		assertThat(result).doesNotContainKeys("held", "heldCount");
	}

	@Test
	void 미룬_라이브러리의_가족이_든_묶음도_미룬다() throws Exception {
		Map<String, Object> result = update("fam-one", false, ledger("열림"), behaviorHold());

		assertThat((List<?>) result.get("updated")).isEmpty();
		assertThat((List<?>) result.get("held")).extracting("id").containsExactly("G0001", "G0002");
	}

	@Test
	void 사실에_실제로_올릴_버전을_적는다() throws Exception {
		Path source = Files.createDirectories(temp.resolve("app"));
		List<Finding> findings = new ArrayList<Finding>(Arrays.asList(library("1", "lib-a", "1.0.2"), library("2", "lib-b", "1.0.2")));
		Path input = temp.resolve("input.jsonl");
		Path output = temp.resolve("output.jsonl");
		FindingFile.writeAll(input.toFile(), findings);

		new FindingFactTool().enrichFindings(input.toString(), output.toString(), null, source.toString(), null, null, null,
				Arrays.asList(REPOSITORY));
		List<Finding> result = FindingFile.readAll(output.toFile());

		assertThat(result.get(0).facts()).containsEntry("componentFixVersion", "1.0.2").containsEntry("publishedFixVersion", "1.0.3")
				.doesNotContainKey("noPublishedFix");
		assertThat(result.get(1).facts()).containsEntry("noPublishedFix", true).containsEntry("publishedHighest", "1.0.1")
				.doesNotContainKey("publishedFixVersion");

		new FindingFactTool().enrichFindings(input.toString(), output.toString(), null, source.toString(), null, null, null, null);
		assertThat(FindingFile.readAll(output.toFile()).get(0).facts()).containsKey("componentFixVersion")
				.doesNotContainKey("publishedFixVersion");
	}

	private static Map<String, Object> behaviorHold() {
		Map<String, Object> hold = new LinkedHashMap<String, Object>();
		hold.put("behaviorChange", Boolean.TRUE);
		return hold;
	}

	private static Finding library(String id, String artifact, String fixed) {
		Finding.Builder b = new Finding.Builder();
		b.id = id;
		b.targetKind = Finding.COMPONENT;
		b.component = "com.example:" + artifact;
		b.componentVersion = "1.0.0";
		Map<String, Object> range = new LinkedHashMap<String, Object>();
		range.put("versionEndExcluding", fixed);
		b.raw.put("affected", Arrays.asList(range));
		return b.build();
	}

	private String ledger(String status) throws Exception {
		Path file = temp.resolve("decisions.json");
		Files.writeString(file, "[{\"id\":\"D-01\",\"about\":\"G0001\",\"status\":\"" + status + "\"}]");
		return file.toString();
	}

	private static void assertHeld(Map<String, Object> result, String reason) {
		assertThat((List<?>) result.get("updated")).isEmpty();
		assertThat((List<?>) result.get("skipped")).isEmpty();
		assertThat((List<?>) result.get("held")).extracting("id", "reason")
				.containsExactly(org.assertj.core.api.Assertions.tuple("G0001", reason));
		assertThat(result.get("heldCount")).isEqualTo(1);
	}

	/** 묶음 G0001에 artifact 하나. fam 이름이면 fam-two가 든 묶음 G0002를 더하고 둘을 가족으로 둡니다. */
	private Map<String, Object> update(String artifact, boolean behaviorChange, String decisionsFile, Map<String, Object> holdWhere)
			throws Exception {
		Path source = Files.createDirectories(temp.resolve("source"));
		// 앞서 고친 것이 남아 있으면 이미 올라간 것으로 보므로 지웁니다.
		Files.deleteIfExists(temp.resolve("overlay/pom.xml"));
		boolean family = artifact.startsWith("fam-");
		StringBuilder pom = new StringBuilder("<project>\n  <artifactId>app</artifactId>\n  <dependencies>\n");
		for (String name : new String[] { "lib-a", "fam-one", "fam-two" }) {
			pom.append("    <dependency><groupId>com.example</groupId><artifactId>").append(name)
					.append("</artifactId><version>1.0.0</version></dependency>\n");
		}
		Files.writeString(source.resolve("pom.xml"), pom.append("  </dependencies>\n</project>\n").toString());
		Files.writeString(temp.resolve("tree.txt"), family
				? "+- com.example:fam-one:jar:1.0.0:compile\n+- com.example:fam-two:jar:1.0.0:compile\n" : "");
		List<Finding> findings = new ArrayList<Finding>();
		findings.add(withFix(library("1", artifact, "1.0.2")));
		String groups = "{\"id\":\"G0001\",\"behaviorChange\":" + behaviorChange + ",\"ids\":[\"1\"]}";
		if (family) {
			findings.add(withFix(library("2", "fam-two", "1.0.2")));
			groups += ",{\"id\":\"G0002\",\"behaviorChange\":false,\"ids\":[\"2\"]}";
		}
		FindingFile.writeAll(temp.resolve("findings.jsonl").toFile(), findings);
		Files.writeString(temp.resolve("groups.json"), "{\"groups\":[" + groups + "]}");
		return new BuildFileTool().updateBuildVersions(temp.resolve("groups.json").toString(),
				temp.resolve("findings.jsonl").toString(), source.toString(), temp.resolve("overlay").toString(), false,
				Arrays.asList(temp.resolve("tree.txt").toString()), Arrays.asList(REPOSITORY), null, holdWhere, decisionsFile);
	}

	private static Finding withFix(Finding finding) {
		Finding.Builder b = finding.toBuilder();
		b.facts.put("componentFixVersion", "1.0.2");
		return b.build();
	}

}
