package net.dstone.ai.tools.file;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** overlayDiff: 겹쳐 쓸 폴더가 원본의 무엇을 바꾸는지 */
class FileSetToolOverlayDiffTest {

	@TempDir
	Path dir;

	private final FileSetTool tool = new FileSetTool();

	private void write(String path, String content) throws Exception {
		Path file = this.dir.resolve(path);
		Files.createDirectories(file.getParent());
		Files.writeString(file, content, StandardCharsets.UTF_8);
	}

	private Map<String, Object> diff() {
		return this.diff(null);
	}

	private Map<String, Object> diff(List<String> only) {
		return this.tool.overlayDiff(this.dir.resolve("base").toString(), this.dir.resolve("over").toString(), this.dir.resolve("over/_delete-files.txt").toString(), only);
	}

	@Test
	void 고친_파일은_diff로_새_파일은_목록으로() throws Exception {
		write("base/a/Tax.java", "if (taxable) {\n  tax();\n}\n");
		write("over/a/Tax.java", "if (corp) {\n  corpTax();\n} else if (taxable) {\n  tax();\n}\n");
		write("over/a/New.java", "class New {}\n");
		Map<String, Object> result = diff();
		assertEquals("changed", result.get("route"));
		assertEquals(List.of("a/Tax.java"), result.get("changed"));
		assertEquals(List.of("a/New.java"), result.get("added"));
		String text = String.valueOf(result.get("diff"));
		assertTrue(text.contains("+} else if (taxable) {"));
		assertTrue(!text.contains("class New"));
	}

	@Test
	void 새_파일만_있거나_내용이_같으면_unchanged() throws Exception {
		write("base/a/Same.java", "same\n");
		write("over/a/Same.java", "same\r\n");
		write("over/a/New.java", "class New {}\n");
		assertEquals("unchanged", diff().get("route"));
	}

	@Test
	void 지우는_파일도_바뀐_것이고_폴더_밖_경로는_무시() throws Exception {
		write("base/a/Old.java", "old\n");
		write("over/_delete-files.txt", "a/Old.java\n../outside.txt\n");
		write("outside.txt", "x\n");
		Map<String, Object> result = diff();
		assertEquals("changed", result.get("route"));
		assertEquals(List.of("a/Old.java"), result.get("deleted"));
		assertEquals(List.of(), result.get("added"));
	}

	@Test
	void 고른_파일만_보고_비우면_모두_본다() throws Exception {
		write("base/a/One.java", "one\n");
		write("base/a/Two.java", "two\n");
		write("base/a/Old.java", "old\n");
		write("over/a/One.java", "one!\n");
		write("over/a/Two.java", "two!\n");
		write("over/a/New.java", "class New {}\n");
		write("over/_delete-files.txt", "a/Old.java\n");
		Map<String, Object> one = diff(List.of("a/One.java"));
		assertEquals(List.of("a/One.java"), one.get("changed"));
		assertEquals(List.of(), one.get("added"));
		assertEquals(List.of(), one.get("deleted"));
		assertTrue(!String.valueOf(one.get("diff")).contains("two!"));
		assertEquals(List.of("a/One.java", "a/Two.java"), diff(List.of()).get("changed"));
	}

	@Test
	void 폴더가_없으면_실패() {
		assertEquals(Boolean.FALSE, diff().get("success"));
	}
}
