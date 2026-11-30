package net.dstone.ai.runtime.replay;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 재현 사본의 경로 바꾸기: 사본 밖에는 쓸 수 없어야 합니다. */
class ReplaySandboxTest {

	@Test
	void 사본이_있는_곳만_쓸_수_있고_밖으로_나가는_경로는_거절한다(@TempDir Path temp) throws IOException {
		Path pristine = Files.createDirectories(temp.resolve("pristine"));
		Files.writeString(pristine.resolve("a.txt"), "a");
		Path outside = Files.createDirectories(temp.resolve("outside"));
		Files.createSymbolicLink(pristine.getParent().resolve("link"), outside);
		ReplaySandbox sandbox = new ReplaySandbox(temp.resolve("sandbox"));
		String work = temp.resolve("work").toString().replace('\\', '/');
		sandbox.add(work, pristine);

		String mapped = sandbox.mapWrite(work + "/sub/b.txt");
		assertThat(mapped).startsWith(sandbox.dir().toString().replace('\\', '/')).endsWith("/work/sub/b.txt");
		assertThat(Path.of(sandbox.mapWrite(work + "/a.txt"))).hasContent("a");
		assertThat(sandbox.restore("저장: " + mapped)).isEqualTo("저장: " + work + "/sub/b.txt");

		assertThat(sandbox.mapWrite(outside.toString())).isNull();
		assertThat(sandbox.mapWrite(work + "/../outside/x")).isNull();
		assertThat(sandbox.mapWrite("work/a.txt")).isNull();
		// 사본 안의 링크를 따라 밖으로 나가는 경로
		Files.createSymbolicLink(Path.of(sandbox.mapWrite(work)).resolve("escape"), outside);
		assertThat(sandbox.mapWrite(work + "/escape/x.txt")).isNull();
		// 읽기는 사본이 없으면 원래 경로 그대로
		assertThat(sandbox.mapRead(outside.toString())).isEqualTo(outside.toString());
	}

}
