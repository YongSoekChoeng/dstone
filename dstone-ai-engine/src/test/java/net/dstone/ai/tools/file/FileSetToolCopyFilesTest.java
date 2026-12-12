package net.dstone.ai.tools.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * <pre>
 * copyFiles가 "있으면 가져오기"(문서 이어받기)와 "지금 문서를 사본으로 남기기"(기준 사본)를 step 하나로 해 주는지 봅니다.
 * </pre>
 */
public class FileSetToolCopyFilesTest {

	@TempDir
	Path dir;

	private final FileSetTool tool = new FileSetTool();

	@Test
	void optional이면_있는_것만_같은_상대경로로_복사한다() throws IOException {
		Path from = Files.createDirectories(this.dir.resolve("carry-over/02.impact.basis"));
		Files.writeString(this.dir.resolve("carry-over/02.impact.md"), "# 영향도", StandardCharsets.UTF_8);
		Files.writeString(from.resolve("01.customer_requirement.md"), "# 기준", StandardCharsets.UTF_8);
		Path to = this.dir.resolve("20261212-1200");

		Map<String, Object> result = this.tool.copyFiles(this.dir.resolve("carry-over").toString(), to.toString(),
			List.of("01.customer_requirement.json", "02.impact.md", "02.impact.basis/01.customer_requirement.md"), Boolean.TRUE);

		assertThat(result).doesNotContainKey("success");
		assertThat(result.get("copied")).isEqualTo(List.of("02.impact.md", "02.impact.basis/01.customer_requirement.md"));
		assertThat(result.get("missing")).isEqualTo(List.of("01.customer_requirement.json"));
		assertThat(Files.readString(to.resolve("02.impact.basis/01.customer_requirement.md"), StandardCharsets.UTF_8)).isEqualTo("# 기준");
		assertThat(to.resolve("01.customer_requirement.json")).doesNotExist();
	}

	@Test
	void 대상이_있으면_덮어쓴다() throws IOException {
		Files.writeString(this.dir.resolve("02.impact.md"), "NEW", StandardCharsets.UTF_8);
		Path basis = Files.createDirectories(this.dir.resolve("basis"));
		Files.writeString(basis.resolve("02.impact.md"), "OLD", StandardCharsets.UTF_8);

		Map<String, Object> result = this.tool.copyFiles(this.dir.toString(), basis.toString(), List.of("02.impact.md"), null);

		assertThat(result.get("copied")).isEqualTo(List.of("02.impact.md"));
		assertThat(Files.readString(basis.resolve("02.impact.md"), StandardCharsets.UTF_8)).isEqualTo("NEW");
	}

	@Test
	void optional이_아니면_하나라도_없을_때_아무것도_복사하지_않고_실패한다() throws IOException {
		Files.writeString(this.dir.resolve("a.md"), "A", StandardCharsets.UTF_8);
		Path to = this.dir.resolve("to");

		Map<String, Object> result = this.tool.copyFiles(this.dir.toString(), to.toString(), List.of("a.md", "none.md"), Boolean.FALSE);

		assertThat(result.get("success")).isEqualTo(Boolean.FALSE);
		assertThat((String) result.get("message")).contains("none.md");
		assertThat(to.resolve("a.md")).doesNotExist();
	}

	@Test
	void 폴더_밖을_가리키는_경로는_받지_않는다() {
		for (String bad : List.of("../x.md", "/etc/passwd", "a/../../x.md")) {
			Map<String, Object> result = this.tool.copyFiles(this.dir.resolve("from").toString(), this.dir.resolve("to").toString(), List.of(bad), Boolean.TRUE);
			assertThat(result.get("success")).as(bad).isEqualTo(Boolean.FALSE);
		}
	}

}
