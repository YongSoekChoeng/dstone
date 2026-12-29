package net.dstone.ai.tools.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** <pre>파일과 폴더를 한꺼번에 지우는 Tool을 확인합니다: 없는 것은 건너뛰고, 위험한 경로가 섞이면 아무것도 지우지 않는다.</pre> */
class FileSetToolDeletePathsTest {

	private final FileSetTool tool = new FileSetTool();

	@TempDir
	Path dir;

	@Test
	void 파일과_폴더를_지우고_없는_것은_건너뛴다() throws Exception {
		Path file = Files.writeString(this.dir.resolve("a.txt"), "a");
		Files.createDirectories(this.dir.resolve("sub/deep"));
		Files.writeString(this.dir.resolve("sub/deep/b.txt"), "b");
		Path outside = Files.createDirectories(this.dir.resolve("outside"));
		Files.writeString(outside.resolve("keep.txt"), "k");
		Files.createSymbolicLink(this.dir.resolve("sub/link"), outside);
		Map<String, Object> result = this.tool.deletePaths(List.of(file.toString(), this.dir.resolve("sub").toString(), this.dir.resolve("none").toString()));
		assertThat((List<?>) result.get("deleted")).hasSize(2);
		assertThat(file).doesNotExist();
		assertThat(this.dir.resolve("sub")).doesNotExist();
		// 링크가 가리키던 곳은 그대로다
		assertThat(outside.resolve("keep.txt")).exists();
	}

	@Test
	void 지울_수_없는_경로가_섞이면_아무것도_지우지_않는다() throws Exception {
		Path file = Files.writeString(this.dir.resolve("a.txt"), "a");
		for (String bad : List.of("", "a.txt", "/", "/tmp", "/tmp/../tmp/..")) {
			assertThat(this.tool.deletePaths(List.of(file.toString(), bad))).as(bad).containsEntry("success", false);
		}
		assertThat(file).exists();
	}

}
