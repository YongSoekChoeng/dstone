package net.dstone.ai.tools.remediation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BaselineCheckTest {

	@TempDir
	Path temp;

	private File write(String path, String text, long time) throws IOException {
		File file = this.temp.resolve(path).toFile();
		file.getParentFile().mkdirs();
		Files.writeString(file.toPath(), text, StandardCharsets.UTF_8);
		file.setLastModified(time);
		return file;
	}

	@Test
	void freshnessAndMissingClasses() throws IOException {
		write("app/src/sample/One.java", "package sample;\nclass One {}\n", 2_000_000_000L);
		write("app/src/sample/Two.java", "package sample;\nclass Two {}\n", 2_000_000_000L);
		write("app/out/sample/One.class", "x", 3_000_000_000L);
		File root = this.temp.resolve("app").toFile();
		List<File> artifacts = Arrays.asList(new File(root, "out"));
		List<File> sources = BaselineCheck.sources(root, null, artifacts);
		BaselineCheck.Outputs outputs = BaselineCheck.outputs(artifacts);

		assertEquals(2, sources.size());
		assertEquals(BaselineCheck.FRESH, BaselineCheck.freshness(BaselineCheck.latest(sources), outputs.latest()));
		assertEquals(Arrays.asList("src/sample/Two.java"), BaselineCheck.missingClasses(root, sources, outputs.classes()));

		sources.get(0).setLastModified(4_000_000_000L);
		assertEquals(BaselineCheck.STALE, BaselineCheck.freshness(BaselineCheck.latest(sources), outputs.latest()));
		assertEquals(BaselineCheck.UNKNOWN, BaselineCheck.freshness(BaselineCheck.latest(sources), 0));
	}

	@Test
	void classesInsideArchive() throws IOException {
		File archive = this.temp.resolve("app.war").toFile();
		try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive.toPath()))) {
			zip.putNextEntry(new ZipEntry("any/folder/sample/One.class"));
			zip.closeEntry();
		}
		write("app/src/sample/One.java", "package sample;\n", 1_000L);
		File root = this.temp.resolve("app").toFile();
		List<File> sources = BaselineCheck.sources(root, null, null);
		assertEquals(0, BaselineCheck.missingClasses(root, sources, BaselineCheck.outputs(Arrays.asList(archive)).classes()).size());
	}

	@Test
	void errorFilesFromBuildOutput() throws IOException {
		write("app/src/a/One.java", "", 1_000L);
		write("app/src/b/One.java", "", 1_000L);
		write("app/src/a/Two.java", "", 1_000L);
		File root = this.temp.resolve("app").toFile();
		File log = write("build.log", "[ERROR] " + root.getPath() + "/src/b/One.java:[12,5] cannot find symbol\n"
				+ "src/a/Two.java:3: error: ';' expected\n"
				+ "src/a/One.java:9: warning: deprecated\n"
				+ "\tat a.One.run(One.java:9)\n", 1_000L);
		assertEquals(Arrays.asList("src/b/One.java", "src/a/Two.java"),
				BaselineCheck.errorFiles(log, root, BaselineCheck.sources(root, null, null)));
	}

}
