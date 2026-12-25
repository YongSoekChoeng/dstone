package net.dstone.ai.tools.remediation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * <pre>
 * 점검 결과 세 형식을 고정 형식으로 옮기는지 확인합니다. 입력은 src/test/resources/remediation의 작은 파일입니다.
 * </pre>
 */
class FindingConvertTest {

	@TempDir
	Path work;

	private File scan;
	private File source;
	private File output;

	@BeforeEach
	void prepare() throws IOException {
		scan = work.resolve("scan").toFile();
		source = work.resolve("source").toFile();
		output = work.resolve("remediation/findings.jsonl").toFile();
		Files.createDirectories(scan.toPath());
		Path service = source.toPath().resolve("src/main/java/sample/Service.java");
		Files.createDirectories(service.getParent());
		Files.writeString(service, "class Service {}");
	}

	@Test
	void 형식을_알아보고_모르는_파일이_있으면_unknown() throws IOException {
		copy("sample.sarif");
		copy("issues.json");
		copy("dependency.json");

		Map<String, Object> known = FindingConvert.detect(scan);
		assertThat(known.get("route")).isEqualTo("known");
		assertThat(known.get("files").toString()).contains("sarif", "sonar-issues", "dependency-check-json");

		Files.writeString(scan.toPath().resolve("report.html"), "<html></html>");
		assertThat(FindingConvert.detect(scan).get("route")).isEqualTo("unknown");
	}

	@Test
	void 빈_폴더는_unknown이고_없는_폴더는_오류() {
		assertThat(FindingConvert.detect(scan).get("route")).isEqualTo("unknown");
		try {
			FindingConvert.detect(work.resolve("none").toFile());
			fail("예외가 나야 합니다");
		} catch (IllegalArgumentException e) {
			assertThat(e.getMessage()).contains("결과 폴더");
		}
	}

	@Test
	void SARIF의_위치와_규칙_정보를_옮긴다() throws IOException {
		copy("sample.sarif");

		Map<String, Object> summary = FindingConvert.convert(scan, output, source);
		List<Finding> findings = read();

		assertThat(summary.get("count")).isEqualTo(3);
		assertThat(summary.get("unresolvedPaths")).isEqualTo(0);

		Finding first = findings.get(0);
		assertThat(first.tool()).isEqualTo("scanner-a");
		assertThat(first.toolVersion()).isEqualTo("1.2.0");
		assertThat(first.ruleName()).isEqualTo("Rule A");
		assertThat(first.category()).isEqualTo("STYLE");
		assertThat(first.level()).isEqualTo("low");
		assertThat(first.file()).isEqualTo("src/main/java/sample/Service.java");
		assertThat(first.line()).isEqualTo(10);
		assertThat(first.endLine()).isEqualTo(12);
		assertThat(first.className()).isEqualTo("sample.Service");
		assertThat(first.methodName()).isEqualTo("run");
		assertThat(first.message()).isEqualTo("Problem in sample.Service");
		assertThat(first.raw().get("cwe").toString()).isEqualTo("[CWE-404]");

		Finding second = findings.get(1);
		assertThat(second.severity()).isEqualTo("warning");
		assertThat(second.level()).isEqualTo("high");
		assertThat(second.file()).isEqualTo("src/main/java/sample/Service.java");
		assertThat(second.methodName()).isEqualTo("<init>");
		assertThat(second.sourceKey()).isEqualTo("abc");
		assertThat(second.raw().get("cwe").toString()).isEqualTo("[CWE-89]");

		Finding library = findings.get(2);
		assertThat(library.targetKind()).isEqualTo(Finding.COMPONENT);
		assertThat(library.component()).isEqualTo("sample-lib-1.0.jar");
		assertThat(library.file()).isEqualTo("sample-lib-1.0.jar");
	}

	@Test
	void 묶음_안의_파일과_패키지_목록_항목도_라이브러리로_본다() throws IOException {
		Files.writeString(scan.toPath().resolve("lib.sarif"), "{\"version\":\"2.1.0\",\"runs\":[{\"tool\":{\"driver\":{\"name\":\"t\"}},\"results\":["
				+ result("file://C:\\\\work\\\\lib\\\\sample-lib-1.0.jar\\\\META-INF/pom.xml") + ","
				+ result("file://C:\\\\work\\\\package-lock.json?outer:1.0\\\\widget:^2.0") + "]}]}");

		FindingConvert.convert(scan, output, source);
		List<Finding> findings = read();

		assertThat(findings.get(0).targetKind()).isEqualTo(Finding.COMPONENT);
		assertThat(findings.get(0).component()).isEqualTo("sample-lib-1.0.jar");
		assertThat(findings.get(1).component()).isEqualTo("widget:^2.0");
		assertThat(findings.get(1).file()).isEqualTo("package-lock.json");
	}

	private static String result(String uri) {
		return "{\"ruleId\":\"ID-1\",\"message\":{\"text\":\"x\"},\"locations\":[{\"physicalLocation\":{\"artifactLocation\":{\"uri\":\"" + uri + "\"}}}]}";
	}

	@Test
	void issues_JSON을_옮기고_잘린_응답은_경고한다() throws IOException {
		copy("issues.json");

		Map<String, Object> summary = FindingConvert.convert(scan, output, source);
		List<Finding> findings = read();

		assertThat(findings).hasSize(2);
		assertThat(summary.get("warnings").toString()).contains("5건 가운데 2건");
		assertThat(findings.get(0).file()).isEqualTo("src/main/java/sample/Service.java");
		assertThat(findings.get(0).level()).isEqualTo("high");
		assertThat(findings.get(0).endLine()).isEqualTo(31);
		assertThat(findings.get(1).file()).isNull();
		assertThat(findings.get(1).level()).isEqualTo("info");
	}

	@Test
	void 라이브러리_보고서의_버전과_영향_범위를_옮긴다() throws IOException {
		copy("dependency.json");

		FindingConvert.convert(scan, output, source);
		List<Finding> findings = read();

		assertThat(findings).hasSize(2);
		Finding first = findings.get(0);
		assertThat(first.component()).isEqualTo("org.sample:sample-lib");
		assertThat(first.componentVersion()).isEqualTo("1.0");
		assertThat(first.level()).isEqualTo("medium");
		assertThat(first.raw().get("affected").toString()).contains("versionEndExcluding=1.4").doesNotContain("9.9");
		assertThat(findings.get(1).component()).isEqualTo("@scope/widget");
		assertThat(findings.get(1).level()).isEqualTo("high");
	}

	@Test
	void id는_하나씩이고_다시_변환해도_같다() throws IOException {
		copy("sample.sarif");
		Files.copy(scan.toPath().resolve("sample.sarif"), scan.toPath().resolve("sample-copy.sarif"));

		FindingConvert.convert(scan, output, source);
		List<String> first = ids();
		FindingConvert.convert(scan, output, source);

		assertThat(first).hasSize(6).doesNotHaveDuplicates();
		assertThat(ids()).isEqualTo(first);
	}

	@Test
	void 모르는_파일은_건너뛰고_목록에_적는다() throws IOException {
		copy("issues.json");
		Files.writeString(scan.toPath().resolve("run.log"), "DONE");

		Map<String, Object> summary = FindingConvert.convert(scan, output, source);

		assertThat(summary.get("skipped").toString()).isEqualTo("[run.log]");
		assertThat(summary.get("byTool").toString()).isEqualTo("{sonarqube=2}");
	}

	@Test
	void 같은_도구가_두_형식이면_경고한다() throws IOException {
		copy("dependency.json");
		Files.writeString(scan.toPath().resolve("same.sarif"),
				"{\"version\":\"2.1.0\",\"runs\":[{\"tool\":{\"driver\":{\"name\":\"Dependency-Check\"}},\"results\":[{\"ruleId\":\"ID-1\",\"message\":{\"text\":\"x\"}}]}]}");

		Map<String, Object> summary = FindingConvert.convert(scan, output, source);

		assertThat(summary.get("warnings").toString()).contains("두 형식");
	}

	@Test
	void 같은_뒷부분의_파일이_여럿이면_원래_경로를_둔다() throws IOException {
		Path other = source.toPath().resolve("other/sample/Service.java");
		Files.createDirectories(other.getParent());
		Files.writeString(other, "class Service {}");
		SourceIndex index = new SourceIndex(source);

		assertThat(index.resolve("sample/Service.java")).isNull();
		assertThat(index.resolve("other/sample/Service.java")).isEqualTo("other/sample/Service.java");
		assertThat(index.resolve(source.getAbsolutePath() + "/src/main/java/sample/Service.java"))
				.isEqualTo("src/main/java/sample/Service.java");
	}

	@Test
	void 빌드_산출물에_복사된_소스는_고르지_않는다() throws IOException {
		Path copied = source.toPath().resolve("target/classes-src/sample/Service.java");
		Files.createDirectories(copied.getParent());
		Files.writeString(copied, "class Service {}");

		assertThat(new SourceIndex(source).resolve("sample/Service.java")).isEqualTo("src/main/java/sample/Service.java");
	}

	@Test
	void 앞쪽_폴더만_다른_점검용_사본의_경로를_뒷부분으로_맞춘다() throws IOException {
		SourceIndex index = new SourceIndex(source);

		assertThat(index.resolve("src/java/sample/Service.java")).isEqualTo("src/main/java/sample/Service.java");
		assertThat(index.resolve("C:/scan/copy/java/sample/Service.java")).isEqualTo("src/main/java/sample/Service.java");
		// 파일 이름만 같은 것은 고르지 않습니다.
		assertThat(index.resolve("elsewhere/Service.java")).isNull();

		Path other = source.toPath().resolve("other/java/sample/Service.java");
		Files.createDirectories(other.getParent());
		Files.writeString(other, "class Service {}");
		assertThat(new SourceIndex(source).resolve("src/java/sample/Service.java")).isNull();
		assertThat(new SourceIndex(source).resolve("x/main/java/sample/Service.java")).isEqualTo("src/main/java/sample/Service.java");
	}

	private void copy(String name) throws IOException {
		try (InputStream in = getClass().getResourceAsStream("/remediation/" + name)) {
			Files.write(scan.toPath().resolve(name), in.readAllBytes());
		}
	}

	private List<Finding> read() throws IOException {
		List<Finding> findings = new ArrayList<Finding>();
		try (FindingFile.Reader reader = FindingFile.reader(output)) {
			for (Finding finding = reader.next(); finding != null; finding = reader.next()) {
				findings.add(finding);
			}
		}
		return findings;
	}

	private List<String> ids() throws IOException {
		List<String> ids = new ArrayList<String>();
		for (Finding finding : read()) {
			ids.add(finding.id());
		}
		return ids;
	}

}
