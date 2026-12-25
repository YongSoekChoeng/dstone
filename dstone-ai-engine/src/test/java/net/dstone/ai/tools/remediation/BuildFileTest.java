package net.dstone.ai.tools.remediation;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * <pre>
 * 조치 경로마다 빌드 파일이 바뀌는 모양과, 고친 곳 밖의 글자가 그대로인지 확인합니다.
 * </pre>
 */
class BuildFileTest {

	@TempDir
	Path source;

	@TempDir
	Path overlay;

	private static final String POM = """
			<?xml version="1.0" encoding="UTF-8"?>
			<project>
			  <artifactId>app</artifactId>
			  <properties>
			    <p.version>1.0</p.version>  <!-- keep -->
			  </properties>
			  <dependencies>
			    <dependency>
			      <groupId>g</groupId>
			      <artifactId>plain</artifactId>
			      <version>1.0</version>
			    </dependency>
			    <dependency><groupId>g</groupId><artifactId>prop</artifactId><version>${p.version}</version></dependency>
			    <dependency><groupId>g</groupId><artifactId>twin</artifactId><version>${p.version}</version></dependency>
			    <dependency>
			      <groupId>g</groupId>
			      <artifactId>inherited</artifactId>
			    </dependency>
			    <dependency><groupId>g</groupId><artifactId>outer</artifactId><version>${outer.version}</version></dependency>
			  </dependencies>
			</project>
			""";

	@Test
	void pom의_네_경로를_고치고_나머지_글자는_그대로_둔다() throws Exception {
		Files.writeString(source.resolve("pom.xml"), POM);
		Files.createDirectories(source.resolve("web/WEB-INF/lib"));
		Files.writeString(source.resolve("web/WEB-INF/lib/held-1.0.jar"), "x");

		List<BuildFileEdit.Done> done = run(update("g:plain", "2.0"), update("g:prop", "1.5"), update("g:inherited", "3.0"),
				update("g:outer", "4.0"), update("g:deep", "5.0"),
				new BuildFileEdit.Update("g:held", null, "1.0", "2.0", "held-1.0.jar"), update("g:plain", "0.5"));

		assertThat(done).extracting("route").containsExactly("direct", "versionProperty", "parentOrBom",
				"parentOrBom", "managementPin", "jarReplace", "direct");
		assertThat(done.get(1).sharedWith()).containsExactly("g:twin");
		assertThat(done.get(6).skipped()).isEqualTo("alreadyAtLeast");

		String pom = Files.readString(overlay.resolve("pom.xml"));
		DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(overlay.resolve("pom.xml").toFile());
		assertThat(pom).contains("<version>2.0</version>", "<p.version>1.5</p.version>  <!-- keep -->",
				"<artifactId>inherited</artifactId>\n      <version>3.0</version>", "    <outer.version>4.0</outer.version>\n  </properties>",
				"<dependencyManagement>\n    <dependencies>\n      <dependency>\n        <groupId>g</groupId>\n        <artifactId>deep</artifactId>");
		assertThat(Files.readString(source.resolve("pom.xml"))).isEqualTo(POM);
	}

	@Test
	void gradle과_package_json을_고친다() throws Exception {
		Files.writeString(source.resolve("build.gradle"),
				"ext {\n    p = '1.0'\n}\ndependencies {\n    implementation 'g:plain:1.0' // keep\n    implementation \"g:prop:$p\"\n    implementation 'g:inherited'\n}\n");
		Files.writeString(source.resolve("package.json"),
				"{\r\n  \"name\": \"a\",\r\n  \"dependencies\": {\r\n    \"widget\": \"^1.0.0\"\r\n  }\r\n}\r\n");

		run(update("g:plain", "2.0"), update("g:prop", "2.1"), update("g:inherited", "2.2"), update("g:deep", "2.3"),
				new BuildFileEdit.Update("widget", "pkg:npm/widget@1.0.0", "1.0.0", "1.2.0", null),
				new BuildFileEdit.Update("low", "pkg:npm/low@1.0.0", "1.0.0", "1.0.9", null));

		assertThat(Files.readString(overlay.resolve("build.gradle"))).contains("p = '2.1'", "'g:plain:2.0' // keep",
				"'g:inherited:2.2'", "constraints {\n        implementation(\"g:deep:2.3\")");
		assertThat(Files.readString(overlay.resolve("package.json"))).isEqualTo(
				"{\r\n  \"name\": \"a\",\r\n  \"dependencies\": {\r\n    \"widget\": \"^1.2.0\"\r\n  },\r\n  \"overrides\": {\r\n    \"low\": \"1.0.9\"\r\n  }\r\n}\r\n");
	}

	private static BuildFileEdit.Update update(String component, String target) {
		return new BuildFileEdit.Update(component, null, "1.0", target, null);
	}

	private List<BuildFileEdit.Done> run(BuildFileEdit.Update... updates) throws Exception {
		BuildFileEdit edit = new BuildFileEdit(source.toFile(), overlay.toFile());
		List<BuildFileEdit.Done> done = edit.apply(new ArrayList<BuildFileEdit.Update>(Arrays.asList(updates)));
		edit.save();
		return done;
	}

}
