package net.dstone.ai.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** MCP 결과의 파일 링크를 내용으로 바꾸는 것을 서버 없이 확인합니다. */
class McpFileLinksTest {

	@TempDir
	Path dir;

	@Test
	void 작업_폴더의_링크만_내용으로_바꾼다() throws Exception {
		Path work = Files.createDirectories(this.dir.resolve("out"));
		Files.writeString(work.resolve("page-1.yml"), "- button \"저장\" [ref=e1]");
		Files.writeString(this.dir.resolve("secret.yml"), "비밀");
		String folder = work.toString();

		assertThat(McpFileLinks.inline("[{\"text\":\"### Snapshot\\n- [Snapshot](./page-1.yml)\"}]", List.of("Snapshot"), folder))
			.contains("button \\\"저장\\\" [ref=e1]").doesNotContain("page-1.yml");
		String outside = "[{\"text\":\"- [Snapshot](../secret.yml)\"}]";
		assertThat(McpFileLinks.inline(outside, List.of("Snapshot"), folder)).isEqualTo(outside);
		assertThat(McpFileLinks.inline("그냥 글", List.of("Snapshot"), folder)).isEqualTo("그냥 글");
	}

}
