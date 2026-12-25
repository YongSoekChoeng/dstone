package net.dstone.ai.tools.remediation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import net.dstone.ai.tools.build.BuildCheckTool;

class RemediationCheckTest {

	private static final String ONE = "package sample;\nclass One {}\n";

	@TempDir
	Path temp;

	private File root;
	private File overlay;
	private File output;
	private File beforeFile;
	private File after;
	private final RemediationCheckTool tool = new RemediationCheckTool();

	@BeforeEach
	void prepare() throws Exception {
		assumeFalse(System.getProperty("os.name").startsWith("Windows"), "셸 명령을 쓰는 시험");
		this.root = this.temp.resolve("app").toFile();
		this.overlay = this.temp.resolve("overlay").toFile();
		this.output = this.temp.resolve("verify").toFile();
		write(new File(this.root, "src/sample/One.java"), ONE);
		write(new File(this.root, "src/sample/Two.java"), "package sample;\nclass Two {}\n");
		write(new File(this.overlay, "src/sample/One.java"), ONE + "// changed\n");
		File resources = new File("src/test/resources/remediation/check").getAbsoluteFile();
		File scan = this.temp.resolve("first").toFile();
		scan.mkdirs();
		Files.copy(new File(resources, "before.sarif").toPath(), new File(scan, "before.sarif").toPath());
		this.beforeFile = this.temp.resolve("before.jsonl").toFile();
		FindingConvert.convert(scan, this.beforeFile, this.root);
		this.after = new File(resources, "after.sarif");
	}

	private static void write(File file, String text) throws IOException {
		file.getParentFile().mkdirs();
		Files.writeString(file.toPath(), text, StandardCharsets.UTF_8);
	}

	private Map<String, Object> verify(String build, String scan, List<String> files) {
		return this.tool.verifyChanges(this.root.getPath(), this.overlay.getPath(), this.output.getPath(), this.beforeFile.getPath(),
				build, scan, null, files, 60, null, null);
	}

	@Test
	void countsGoneRemainAndAdded() throws IOException {
		Map<String, Object> result = verify("grep -q changed {workDir}/src/sample/One.java", "cp " + this.after + " ${scanDir}/", null);

		assertEquals(true, result.get("buildPassed"));
		assertEquals(1, result.get("gone"));
		assertEquals(1, result.get("remain"));
		assertEquals(1, result.get("added"));
		assertEquals("problem", result.get("route"));
		assertEquals("RULE_C", ((Map<?, ?>) ((List<?>) result.get("addedTop")).get(0)).get("rule"));
		assertEquals(ONE, Files.readString(new File(this.root, "src/sample/One.java").toPath()), "원본은 그대로");
	}

	@Test
	void onlyChosenFilesAreCompared() {
		Map<String, Object> result = verify("true", "cp " + this.after + " {scanDir}/", Arrays.asList("src/sample/Two.java"));

		assertEquals(0, result.get("gone"));
		assertEquals(1, result.get("remain"));
		assertEquals(0, result.get("added"));
		assertEquals("ok", result.get("route"));
	}

	@Test
	void failedBuildOrScanIsProblem() {
		Map<String, Object> failed = verify("echo 'error here'; false", "cp " + this.after + " {scanDir}/", null);
		assertEquals("problem", failed.get("route"));
		assertEquals(false, failed.get("compared"));
		assertTrue(String.valueOf(failed.get("buildErrors")).contains("error here"));

		// 점검 결과가 하나도 없으면 모두 사라진 것으로 세지 않습니다
		Map<String, Object> empty = verify("true", "true", null);
		assertEquals("problem", empty.get("route"));
		assertEquals(0, empty.get("gone"));
	}

	@Test
	void withoutBuildCommandUsesBuildCheck() {
		ReflectionTestUtils.setField(this.tool, "buildCheckTool", new BuildCheckTool() {
			@Override
			public Map<String, Object> checkBuild(String sourceRoot, String overlayDir, String outputDir, String deleteList) {
				Map<String, Object> checked = new LinkedHashMap<String, Object>();
				checked.put("success", Boolean.TRUE);
				checked.put("message", "ok");
				return checked;
			}
		});
		Map<String, Object> result = verify(null, null, null);

		assertEquals("ok", result.get("route"));
		assertEquals(false, result.get("compared"));
		assertEquals(1, result.get("changedFiles"));
	}

	@Test
	void outputInsideSourceIsRejected() {
		assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
			@Override
			public void execute() {
				RemediationCheckTest.this.tool.compileBaseline(RemediationCheckTest.this.root.getPath(),
						new File(RemediationCheckTest.this.root, "out").getPath(), null, null, null, null, null);
			}
		});
	}

	@Test
	void baselineRoutes() throws IOException {
		Map<String, Object> built = baseline("mkdir -p out/sample && touch out/sample/One.class out/sample/Two.class", null);
		assertEquals(true, built.get("fresh"));
		assertEquals(0.0, built.get("errorRatio"));
		assertEquals("ok", built.get("route"));
		assertTrue(!new File(this.root, "out").exists(), "원본에서 빌드하지 않음");

		Map<String, Object> broken = baseline("echo 'src/sample/One.java:1: error: broken'; false", 0.4);
		assertEquals(0.5, broken.get("errorRatio"));
		assertEquals("lowTrust", broken.get("route"));
		assertEquals("ok", baseline("echo 'src/sample/One.java:1: error: broken'; false", 0.6).get("route"));
		assertEquals("lowTrust", baseline("false", null).get("route"));

		File old = new File(this.root, "out/sample/One.class");
		write(old, "x");
		old.setLastModified(1_000L);
		Map<String, Object> stale = baseline(null, null);
		assertEquals("stale", stale.get("freshness"));
		assertEquals("lowTrust", stale.get("route"));
	}

	private Map<String, Object> baseline(String build, Double ratio) {
		return this.tool.compileBaseline(this.root.getPath(), this.output.getPath(), build, Arrays.asList("out"), ratio, null, 60);
	}

	@Test
	void runsCheckCommandInWorkCopy() throws IOException {
		File log = this.temp.resolve("check.log").toFile();
		Map<String, Object> ok = this.tool.runCheckCommand(this.root.getPath(), "test -f {workDir}/src/sample/One.java && echo done",
				log.getPath(), 60, null);
		assertEquals("ok", ok.get("route"));
		assertEquals(true, ok.get("passed"));
		assertEquals("done", ok.get("log"));

		Map<String, Object> problem = this.tool.runCheckCommand(this.root.getPath(), "echo broken; exit 3", log.getPath(), 60, null);
		assertEquals("problem", problem.get("route"));
		assertEquals(3, problem.get("exitCode"));
		assertEquals("broken", problem.get("log"));

		Map<String, Object> skipped = this.tool.runCheckCommand("", "  ", log.getPath(), 60, null);
		assertEquals("skipped", skipped.get("route"));
		assertEquals(false, skipped.get("ran"));

		assertEquals("problem", this.tool.runCheckCommand("", "true", log.getPath(), 60, null).get("route"));
	}

}
