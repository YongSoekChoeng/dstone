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
		return this.tool.overlayDiff(this.dir.resolve("base").toString(), this.dir.resolve("over").toString(), this.dir.resolve("over/_delete-files.txt").toString(), only, null, null);
	}

	private String wide(int contextLines) {
		return String.valueOf(this.tool.overlayDiff(this.dir.resolve("base").toString(), this.dir.resolve("over").toString(), null, null,
			Integer.valueOf(contextLines), Boolean.TRUE).get("diff"));
	}

	private static String numbered(int count, int changedLine) {
		StringBuilder text = new StringBuilder();
		for (int i = 1; i <= count; i++) {
			text.append("line ").append(i).append(i == changedLine ? " changed" : "").append('\n');
		}
		return text.toString();
	}

	@Test
	void 앞뒤_줄을_넓게_달라고_하면_둘레와_새_파일까지_담는다() throws Exception {
		write("base/a/Long.java", numbered(200, 0));
		write("over/a/Long.java", numbered(200, 100));
		write("over/a/New.java", "class New {\n}\n");
		String text = this.wide(40);
		assertTrue(text.contains(" line 60\n") && text.contains(" line 140\n"));
		assertTrue(!text.contains(" line 59\n") && !text.contains(" line 141\n"));
		assertTrue(text.contains("===== a/New.java (새 파일)\n@@ -0,0 +1,2 @@\n+class New {\n+}\n"));
		assertTrue(!String.valueOf(diff().get("diff")).contains(" line 97\n"));
	}

	@Test
	void 원래_있던_끝줄을_새로_넣은_줄로_보이지_않는다() throws Exception {
		String one = "delete one\n where key\n and used\nend\n\n";
		write("base/a/Map.xml", "head\n" + one + "tail\n");
		write("over/a/Map.xml", "head!\n" + one + "delete two\n where key\n and used\nend\n\ntail\n");
		String text = String.valueOf(diff().get("diff"));
		assertTrue(text.contains("  and used\n end\n \n+delete two\n+ where key\n+ and used\n+end\n+\n tail\n"), text);
		assertTrue(text.contains("@@ -1,7 +1,12 @@"), text);
	}

	@Test
	void 길면_둘레를_줄이고_바뀐_줄은_모두_남긴다() throws Exception {
		String pad = "x".repeat(300) + "\n";
		for (int file = 1; file <= 5; file++) {
			String around = pad.repeat(60);
			write("base/a/F" + file + ".java", around + "old " + file + "\n" + around);
			write("over/a/F" + file + ".java", around + "new " + file + "\n" + around);
		}
		write("over/a/Big.java", pad.repeat(400));
		String text = this.wide(60);
		for (int file = 1; file <= 5; file++) {
			assertTrue(text.contains("+new " + file));
		}
		assertTrue(!text.contains("에서 잘랐습니다"));
		assertTrue(text.contains("===== a/Big.java (새 파일)\n(길거나"));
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
