package net.dstone.ai.tools.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 덮어쓸 파일이 그대로면 다시 반영하지 않는 판단(지문)을 확인합니다. */
class TestServerFingerprintTest {

	@TempDir
	Path dir;

	@Test
	void 파일이_바뀌거나_늘면_지문이_달라진다() throws Exception {
		Path file = Files.writeString(Files.createDirectories(this.dir.resolve("a/b")).resolve("x.txt"), "1");
		String first = TestServerService.fingerprint(this.dir.toFile(), null);
		assertThat(TestServerService.fingerprint(this.dir.toFile(), null)).isEqualTo(first);

		Files.writeString(file, "22");
		String second = TestServerService.fingerprint(this.dir.toFile(), null);
		assertThat(second).isNotEqualTo(first);
		Files.writeString(this.dir.resolve("a/y.txt"), "1");
		assertThat(TestServerService.fingerprint(this.dir.toFile(), null)).isNotEqualTo(second);
	}

}
