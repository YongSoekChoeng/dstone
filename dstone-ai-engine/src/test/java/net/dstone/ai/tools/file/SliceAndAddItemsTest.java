package net.dstone.ai.tools.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.runtime.workflow.file.FileAccessRule;

/** <pre>sliceLines(renderTemplate의 slices 포함)와 addItems를 서버 없이 확인합니다.</pre> */
class SliceAndAddItemsTest {

	@TempDir
	Path dir;

	private final ItemViewTool view = new ItemViewTool();

	@Test
	void 범위마다_원문을_줄_번호_없이_읽는다() throws IOException {
		Files.writeString(this.dir.resolve("a.txt"), "1\r\n\t2\r\n3\r\n4\r\n5\r\n", StandardCharsets.UTF_8);

		Map<?, ?> item = this.slice("a.txt", "2, 4-5", null, null);

		assertThat(item.get("code")).isEqualTo(List.of(Map.of("range", "2-2", "text", "\t2"), Map.of("range", "4-5", "text", "4\n5")));
		assertThat(item.containsKey("codeError")).isFalse();
	}

	@Test
	void 앞뒤_줄을_더하고_상한에서_자른다() throws IOException {
		Files.writeString(this.dir.resolve("a.txt"), "1\n2\n3\n4\n5\n6\n", StandardCharsets.UTF_8);

		assertThat(this.slice("a.txt", "3", Integer.valueOf(1), null).get("code")).isEqualTo(List.of(Map.of("range", "2-4", "text", "2\n3\n4")));
		assertThat(this.slice("a.txt", "1~6", null, Integer.valueOf(2)).get("code")).isEqualTo(List.of(Map.of("range", "1-2", "text", "1\n2", "omitted", Long.valueOf(4))));
	}

	@Test
	void 없는_줄과_기준_폴더_밖은_읽지_않고_이유를_남긴다() throws IOException {
		Path root = Files.createDirectories(this.dir.resolve("root"));
		Files.writeString(root.resolve("a.txt"), "1\n", StandardCharsets.UTF_8);
		Files.writeString(this.dir.resolve("secret.txt"), "비밀\n", StandardCharsets.UTF_8);

		for (String[] one : new String[][] { { "a.txt", "9" }, { "../secret.txt", "1" }, { this.dir.resolve("secret.txt").toString(), "1" }, { "none.txt", "1" } }) {
			Map<?, ?> item = (Map<?, ?>) this.view.sliceLines(List.<Object>of(Map.of("f", one[0], "l", one[1])), "f", "l", root.toString(), "code", null, null).get(0);
			assertThat((List<?>) item.get("code")).as(one[0]).isEmpty();
			assertThat(String.valueOf(item.get("codeError"))).isNotBlank();
		}
	}

	@Test
	void 템플릿의_slices로_원문을_붙여_그린다() throws IOException {
		Files.writeString(this.dir.resolve("a.txt"), "x\ny\n", StandardCharsets.UTF_8);
		DocumentTool documentTool = new DocumentTool();

		String text = documentTool.renderTemplate("{{#d.items}}{{#code}}{{file}} {{range}}: {{{text}}}{{/code}}{{/d.items}}",
			Map.of("d", Map.of("items", List.of(Map.of("file", "a.txt", "location", "2")))), null, null, null, null, null, null, null, null,
			List.of(Map.<String, Object>of("list", "d.items", "pathField", "file", "rangeField", "location", "root", this.dir.toString(), "outField", "code")));

		assertThat(text).isEqualTo("a.txt 2-2: y");
	}

	@Test
	void 번호를_이어_매기고_같은_글은_더하지_않는다() throws IOException {
		FileTool fileTool = new FileTool();
		ReflectionTestUtils.setField(fileTool, "environment", new MockEnvironment());
		Path file = this.dir.resolve("a.json");
		Files.writeString(file, "{\"title\": \"t\", \"notes\": [{\"id\": \"N-07\", \"text\": \"있음\"}]}", StandardCharsets.UTF_8);
		List<Object> items = new ArrayList<Object>();
		items.add("있음");
		items.add("새 글");
		items.add("새 글");

		assertThat(fileTool.addItems(file.toString(), "notes", items, "N", null, null)).contains("1건");
		assertThat(fileTool.addItems(file.toString(), "notes", List.<Object>of(Map.of("at", "a:1", "question", "왜?"), Map.of("other", "x")),
			"N", null, "확인 — {at} — {question}")).contains("1건");
		assertThat(fileTool.addItems(file.toString(), "notes", null, "N", null, null)).contains("없습니다");

		Map<?, ?> saved = new ObjectMapper().readValue(Files.readString(file, StandardCharsets.UTF_8), LinkedHashMap.class);
		assertThat(saved.get("notes")).isEqualTo(List.of(Map.of("id", "N-07", "text", "있음"), Map.of("id", "N-08", "text", "새 글"),
			Map.of("id", "N-09", "text", "확인 — a:1 — 왜?")));
		assertThat(saved.get("title")).isEqualTo("t");
		assertThat(FileAccessRule.of("addItems", "{\"filePath\": \"/a.json\"}")).containsExactly(new FileAccessRule.FileAccess("/a.json", FileAccessRule.WRITE));
	}

	private Map<?, ?> slice(String file, String range, Integer context, Integer maxLines) {
		return (Map<?, ?>) this.view.sliceLines(List.<Object>of(Map.of("f", file, "l", range)), "f", "l", this.dir.toString(), "code", context, maxLines).get(0);
	}

}
