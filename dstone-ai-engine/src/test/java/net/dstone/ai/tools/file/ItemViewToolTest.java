package net.dstone.ai.tools.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** <pre>문서를 그리기 전에 표시용 값을 만드는 Tool을 서버 없이 확인합니다.</pre> */
class ItemViewToolTest {

	private final ItemViewTool tool = new ItemViewTool();

	@SuppressWarnings("unchecked")
	private static Object value(List<Object> items, int at, String field) {
		return ((Map<String, Object>) items.get(at)).get(field);
	}

	@Test
	void ID에_이름을_붙이고_사전에_없으면_ID만_적는다() {
		Map<String, Object> first = Map.of("ref", List.of("x", "y"));
		List<Object> items = List.of(first, Map.of("ref", "x"), Map.of("other", "1"));

		List<Object> result = this.tool.labelIds(items, "ref", List.of(Map.of("id", "x", "name", "a")), null, null, "label");

		assertThat(value(result, 0, "label")).isEqualTo("x(a), y");
		assertThat(value(result, 1, "label")).isEqualTo("x(a)");
		assertThat(value(result, 2, "label")).isEqualTo("");
		assertThat(first).doesNotContainKey("label");
		List<Object> named = this.tool.labelIds(items, "ref", List.of(Map.of("no", "y", "title", "b")), "no", "title", "label");
		assertThat(value(named, 0, "label")).isEqualTo("x, y(b)");
	}

	@Test
	void 전후_글의_diff를_만든다() {
		List<Object> items = List.of(Map.of("a", "1\n2\n3", "b", "1\nx\n3"), Map.of("a", "1", "b", "1"), Map.of("b", "n"));

		List<Object> result = this.tool.diffPairs(items, "a", "b", "diff", null);

		assertThat(value(result, 0, "diff")).isEqualTo("@@ -1,3 +1,3 @@\n 1\n-2\n+x\n 3");
		assertThat(value(result, 1, "diff")).isEqualTo("");
		assertThat((String) value(result, 2, "diff")).contains("+n");
		assertThat(value(this.tool.diffPairs(items, "a", "b", "diff", 0), 0, "diff")).isEqualTo("@@ -2,1 +2,1 @@\n-2\n+x");
	}

	@Test
	void 상대경로로_바꾸고_밖의_경로는_그대로_둔다() {
		List<Object> items = List.of(Map.of("path", "/r/a/b.txt"), Map.of("path", List.of("/r/c", "/rr/c", "/r/../c", "c/d")));

		List<Object> result = this.tool.relativePaths(items, "path", "/r/", null);

		assertThat(value(result, 0, "path")).isEqualTo("a/b.txt");
		assertThat(value(result, 1, "path")).isEqualTo(List.of("c", "/rr/c", "/r/../c", "c/d"));
		assertThat(value(this.tool.relativePaths(items, "path", "/R", "short"), 0, "short")).isEqualTo("/r/a/b.txt");
	}

	@Test
	void 윈도_경로는_구분자와_대소문자를_가리지_않는다() {
		List<Object> items = List.of(Map.of("path", "c:\\R\\a\\B.txt"), Map.of("path", "D:\\r\\a"));

		List<Object> result = this.tool.relativePaths(items, "path", "C:/r", "short");

		assertThat(value(result, 0, "short")).isEqualTo("a/B.txt");
		assertThat(value(result, 0, "path")).isEqualTo("c:\\R\\a\\B.txt");
		assertThat(value(result, 1, "short")).isEqualTo("D:\\r\\a");
	}

}
