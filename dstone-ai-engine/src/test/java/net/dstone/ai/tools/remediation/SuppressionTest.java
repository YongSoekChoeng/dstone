package net.dstone.ai.tools.remediation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * <pre>
 * 결정 파일로 도구별 예외 파일을 만드는 것을 확인합니다.
 * </pre>
 */
class SuppressionTest {

	@TempDir
	Path work;

	@Test
	void 거르기로_한_묶음만_도구별_예외_파일에_적는다() throws Exception {
		Finding.Builder code = Samples.builder("c1", "SpotBugs", "EI_EXPOSE_REP", "p/A.java", 10);
		code.className = "p.A";
		code.methodName = "get";
		Finding.Builder sameMethod = Samples.builder("c2", "SpotBugs", "EI_EXPOSE_REP", "p/A.java", 12);
		sameMethod.className = "p.A";
		sameMethod.methodName = "get";
		Finding.Builder web = Samples.builder("s1", "sonarqube", "java:S1", "p/B.java", 3);
		Finding.Builder library = Samples.builder("d1", "dependency-check", "CVE-1", "lib-1.0.jar", null);
		library.targetKind = Finding.COMPONENT;
		library.purl = "pkg:maven/g/lib@1.0";
		Finding.Builder jarOnly = Samples.builder("d2", "dependency-check", "CVE-2", "other-1.0.jar", null);
		jarOnly.targetKind = Finding.COMPONENT;
		jarOnly.raw.put("related", Arrays.asList(Map.of("file", "other-ws-1.0.jar")));

		Path findings = work.resolve("findings.jsonl");
		FindingFile.writeAll(findings.toFile(),
				Arrays.asList(code.build(), sameMethod.build(), web.build(), library.build(), jarOnly.build()));
		Path groups = work.resolve("groups.json");
		Files.writeString(groups, "{\"groups\":[{\"id\":\"G1\",\"ids\":[\"c1\",\"s1\",\"d1\",\"d2\"]},{\"id\":\"G2\",\"ids\":[\"c2\"]}]}");
		Path decisions = work.resolve("decisions.json");
		Files.writeString(decisions, "{\"decisions\":[{\"groupId\":\"G1\",\"suppress\":true,\"reason\":\"a<b -- ok\"},"
				+ "{\"groupId\":\"G2\",\"suppress\":false}]}");

		Map<String, Object> result = new SuppressionTool().writeSuppressions(groups.toString(), decisions.toString(),
				findings.toString(), work.resolve("out").toString(),
				Arrays.asList("findbugs-filter", "dependency-check-xml", "sonar-properties", "sarif"));

		assertThat(result).containsEntry("suppressedFindings", 4);
		assertThat((Map<?, ?>) result.get("uncovered")).isEmpty();
		@SuppressWarnings("unchecked")
		List<Map<String, Object>> files = (List<Map<String, Object>>) result.get("files");
		assertThat(files.get(0)).containsEntry("entries", 1).containsEntry("collateral", 1);
		for (int i = 0; i < 2; i++) {
			DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(files.get(i).get("file").toString());
		}
		assertThat(Files.readString(work.resolve("out/spotbugs-exclude.xml"))).contains("<Class name=\"p.A\"/>",
				"<Method name=\"get\"/>");
		assertThat(Files.readString(work.resolve("out/dependency-check-suppression.xml"))).contains(
				"<packageUrl>pkg:maven/g/lib@1.0</packageUrl>", "<vulnerabilityName>CVE-1</vulnerabilityName>",
				"\\Qother-1.0.jar\\E", "\\Qother-ws-1.0.jar\\E", "a&lt;b");
		assertThat(Files.readString(work.resolve("out/sonar-exclusions.properties"))).contains(
				"sonar.issue.ignore.multicriteria=e1", "e1.ruleKey=java:S1", "e1.resourceKey=**/p/B.java");
		assertThat(Files.readString(work.resolve("out/suppressions.sarif"))).contains("\"justification\" : \"a<b -- ok\"");
	}

	@Test
	void 사유가_없는_거르기와_없는_묶음은_실패한다() throws Exception {
		Path findings = work.resolve("findings.jsonl");
		FindingFile.writeAll(findings.toFile(), Arrays.asList(Samples.builder("c1", "a", "R", "p/A.java", 1).build()));
		Path groups = work.resolve("groups.json");
		Files.writeString(groups, "{\"groups\":[{\"id\":\"G1\",\"ids\":[\"c1\"]}]}");
		for (String decision : new String[] { "{\"groupId\":\"G1\",\"suppress\":true}",
				"{\"groupId\":\"G9\",\"suppress\":true,\"reason\":\"r\"}" }) {
			Path decisions = work.resolve("decisions.json");
			Files.writeString(decisions, "{\"decisions\":[" + decision + "]}");
			try {
				new SuppressionTool().writeSuppressions(groups.toString(), decisions.toString(), findings.toString(),
						work.resolve("out").toString(), Arrays.asList("sarif"));
				fail("실패해야 합니다: " + decision);
			} catch (IllegalArgumentException e) {
				assertThat(e.getMessage()).isNotBlank();
			}
		}
	}

}
