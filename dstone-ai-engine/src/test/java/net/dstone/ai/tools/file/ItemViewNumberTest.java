package net.dstone.ai.tools.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.dstone.ai.runtime.workflow.file.FileAccessRule;

/**
 * <pre>
 * numberItems가 목록의 차례대로 번호를 매기고 ID 참조를 번호로 옮기는지, 문제가 있으면 strict에서 파일을 두는지 확인합니다.
 * </pre>
 */
class ItemViewNumberTest {

	@TempDir
	Path dir;

	private final ItemViewTool tool = new ItemViewTool();

	private static Object item(String id, String needs) {
		Map<String, Object> item = new LinkedHashMap<String, Object>();
		item.put("id", id);
		item.put("needs", needs);
		return item;
	}

	private static List<Object> items(Object... values) {
		return new ArrayList<Object>(List.of(values));
	}

	private Object number(List<Object> items, Boolean strict, List<String> required) {
		return this.tool.numberItems(items, null, null, null, "needs", null, "needsLines", required, strict);
	}

	@Test
	void 차례대로_번호를_매기고_참조를_번호로_옮긴다() {
		List<?> result = (List<?>) this.number(items(item("a", "없음"), item("b", null), item("c", "a, b")), Boolean.TRUE, null);

		assertThat(result).extracting("line").containsExactly(1, 2, 3);
		assertThat(result).extracting("needsLines").containsExactly("없음", "없음", "1, 2");
		assertThat(result).extracting("needs").containsExactly("없음", null, "a, b");
	}

	@Test
	void 중간에_끼우면_뒤_번호와_참조가_따라_바뀐다() {
		List<?> result = (List<?>) this.number(items(item("a", "없음"), item("x", "a"), item("b", "a"), item("c", "b")), Boolean.TRUE, null);

		assertThat(result).extracting("needsLines").containsExactly("없음", "1", "1", "3");
	}

	@Test
	void strict가_아니면_못_푼_참조를_그대로_둔다() {
		List<?> result = (List<?>) this.number(items(item("a", "b"), item("b", "zz")), null, null);

		assertThat(result).extracting("needsLines").containsExactly("2", "zz");
	}

	@Test
	void strict면_없는_참조와_뒤_참조와_겹친_ID와_빈_칸에서_실패한다() {
		assertThat((String) this.number(items(item("a", "zz")), Boolean.TRUE, null)).startsWith("실패").contains("zz");
		assertThat((String) this.number(items(item("a", "b"), item("b", "없음")), Boolean.TRUE, null)).startsWith("실패").contains("앞 항목이 아닙니다");
		assertThat((String) this.number(items(item("a", "없음"), item("a", "없음")), Boolean.TRUE, null)).startsWith("실패").contains("두 번");
		assertThat((String) this.number(items(item("a", "없음")), Boolean.TRUE, List.of("screen"))).startsWith("실패").contains("screen");
	}

	@Test
	void 파일의_목록을_고쳐_쓰고_strict_실패면_파일을_두며_다른_칸은_남긴다() throws Exception {
		Path file = this.dir.resolve("a.json");
		Files.writeString(file, "{\"note\": \"n\", \"rows\": [{\"id\": \"a\", \"needs\": \"없음\"}, {\"id\": \"b\", \"needs\": \"a\"}]}", StandardCharsets.UTF_8);

		Object answer = this.tool.numberItems(null, file.toString(), "rows", null, "needs", null, "needsLines", null, Boolean.TRUE);
		assertThat((String) answer).doesNotStartWith("실패");
		String written = Files.readString(file, StandardCharsets.UTF_8);
		assertThat(written).contains("\"note\" : \"n\"", "\"needsLines\" : \"1\"", "\"line\" : 2");

		Files.writeString(file, "{\"rows\": [{\"id\": \"b\", \"needs\": \"a\"}]}", StandardCharsets.UTF_8);
		assertThat((String) this.tool.numberItems(null, file.toString(), "rows", null, "needs", null, null, null, Boolean.TRUE)).startsWith("실패");
		assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo("{\"rows\": [{\"id\": \"b\", \"needs\": \"a\"}]}");
	}

	@Test
	void filePath를_주면_쓴_파일로_기록한다() {
		assertThat(FileAccessRule.of("numberItems", "{\"filePath\": \"/w/a.json\"}"))
			.containsExactly(new FileAccessRule.FileAccess("/w/a.json", FileAccessRule.WRITE));
		assertThat(FileAccessRule.of("numberItems", "{\"items\": []}")).isEmpty();
	}
}
