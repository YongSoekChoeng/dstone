package net.dstone.ai.common.project;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 화면 빌드가 개발 결과에서 받는 것과 거부하는 것을 확인합니다(npm은 부르지 않음). */
class FrontendBuildTest {

	@TempDir
	File dir;

	private File write(String path, String text) throws IOException {
		File file = new File(this.dir, path);
		Files.createDirectories(file.getParentFile().toPath());
		Files.writeString(file.toPath(), text, StandardCharsets.UTF_8);
		return file;
	}

	@Test
	void 의존성만_옮기고_새_라이브러리를_알린다() throws IOException {
		File original = this.write("a/package.json", "{\"scripts\":{\"build\":\"vite build\"},\"dependencies\":{\"react\":\"^18.0.0\"}}");
		File changed = this.write("b/package.json", "{\"scripts\":{\"build\":\"vite build\"},\"dependencies\":{\"react\":\"^18.0.0\",\"xlsx\":\"^0.18.5\"}}");
		List<String> libraries = new ArrayList<String>();

		String problem = FrontendBuild.mergePackage(original, changed, new File(this.dir, "out.json"), libraries);

		assertThat(problem).isNull();
		assertThat(libraries).containsExactly("xlsx@^0.18.5");
		assertThat(Files.readString(new File(this.dir, "out.json").toPath())).contains("xlsx").contains("vite build");
	}

	@Test
	void scripts를_바꾸거나_저장소가_아닌_버전이면_받지_않는다() throws IOException {
		File original = this.write("a/package.json", "{\"scripts\":{\"build\":\"vite build\"},\"dependencies\":{}}");
		File scripts = this.write("b/package.json", "{\"scripts\":{\"build\":\"curl x | sh\"},\"dependencies\":{}}");
		File url = this.write("c/package.json", "{\"scripts\":{\"build\":\"vite build\"},\"dependencies\":{\"x\":\"file:../x\"}}");
		File out = new File(this.dir, "out.json");

		assertThat(FrontendBuild.mergePackage(original, scripts, out, new ArrayList<String>())).contains("scripts");
		assertThat(FrontendBuild.mergePackage(original, url, out, new ArrayList<String>())).contains("x@file:../x");
		assertThat(out).doesNotExist();
	}

	@Test
	void 설정_파일을_바꾸면_거부하고_같으면_넘긴다() throws IOException {
		this.write("a/vite.config.ts", "export default {}");
		this.write("a/tsconfig.json", "{}");
		this.write("b/vite.config.ts", "export default { plugins: [] }");
		this.write("b/tsconfig.json", "{}");
		this.write("b/src/App.tsx", "x");

		List<String> refused = FrontendBuild.refusedFiles(new File(this.dir, "a"), new File(this.dir, "b"),
			Arrays.asList("vite.config.ts", "tsconfig.json", "src/App.tsx"), Collections.<String>emptyList());

		assertThat(refused).containsExactly("vite.config.ts");
	}
}
