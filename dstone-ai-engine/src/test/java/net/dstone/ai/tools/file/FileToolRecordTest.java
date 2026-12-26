package net.dstone.ai.tools.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;

/** <pre>JSON 원본에 항목과 칸을 적고 빼는 Tool(recordItem, removeItem, setFields)을 서버 없이 확인합니다.</pre> */
class FileToolRecordTest {

	@TempDir
	Path dir;

	private final FileTool tool = new FileTool();

	private Object read(String path) throws Exception {
		return new ObjectMapper().readValue(Files.readString(Path.of(path), StandardCharsets.UTF_8), Object.class);
	}

	@Test
	void list를_비우면_파일_전체가_목록이다() throws Exception {
		String path = this.dir.resolve("a.json").toString();
		this.tool.recordItem(path, Map.of("id", "a", "x", "1"), null, null);
		this.tool.recordItem(path, Map.of("id", "a", "x", "2"), null, "  ");

		assertThat(this.read(path)).isEqualTo(List.of(Map.of("id", "a", "x", "2")));

		Files.writeString(Path.of(path), "{\"x\": 1}", StandardCharsets.UTF_8);
		assertThat(this.tool.recordItem(path, Map.of("id", "a"), null, null)).startsWith("실패");
		assertThat(this.read(path)).isEqualTo(Map.of("x", 1));
	}

	@Test
	void list를_적으면_객체의_그_목록에_적고_다른_칸은_남긴다() throws Exception {
		String path = this.dir.resolve("b/a.json").toString();
		assertThat(this.tool.recordItem(path, Map.of("no", "a", "x", "1"), "no", "rows")).contains("1건");
		assertThat(this.read(path)).isEqualTo(Map.of("rows", List.of(Map.of("no", "a", "x", "1"))));

		this.tool.setFields(path, Map.of("title", "b"));
		this.tool.recordItem(path, Map.of("no", "b"), "no", "rows");
		this.tool.recordItem(path, Map.of("no", "a", "x", "2"), "no", "rows");

		assertThat(this.read(path)).isEqualTo(Map.of("title", "b", "rows", List.of(Map.of("no", "a", "x", "2"), Map.of("no", "b"))));
		assertThat(this.tool.recordItem(path, Map.of("no", "c"), "no", "title")).startsWith("실패");
		Files.writeString(Path.of(path), "[]", StandardCharsets.UTF_8);
		assertThat(this.tool.recordItem(path, Map.of("id", "a"), null, "rows")).startsWith("실패");
	}

	@Test
	void merge면_같은_항목의_준_칸만_바꾸고_없으면_더한다() throws Exception {
		String path = this.dir.resolve("m.json").toString();
		this.tool.recordItem(path, Map.of("id", "a", "x", "1", "y", "1"), null, "rows", null);
		this.tool.recordItem(path, Map.of("id", "a", "y", "2"), null, "rows", Boolean.TRUE);
		this.tool.recordItem(path, Map.of("id", "b", "y", "3"), null, "rows", Boolean.TRUE);
		assertThat(this.read(path)).isEqualTo(Map.of("rows", List.of(Map.of("id", "a", "x", "1", "y", "2"), Map.of("id", "b", "y", "3"))));

		this.tool.recordItem(path, Map.of("id", "a", "y", "4"), null, "rows", Boolean.FALSE);
		assertThat(this.read(path)).isEqualTo(Map.of("rows", List.of(Map.of("id", "a", "y", "4"), Map.of("id", "b", "y", "3"))));
	}

	@Test
	void 여러_스레드가_같은_파일에_적어도_항목이_빠지지_않는다() throws Exception {
		final String path = this.dir.resolve("t.json").toString();
		final FileTool shared = this.tool;
		List<Thread> threads = new ArrayList<Thread>();
		for (int i = 0; i < 24; i++) {
			final String id = "item-" + i;
			threads.add(new Thread(new Runnable() {
				@Override
				public void run() {
					shared.recordItem(path, Map.of("id", id), null, "rows", null);
				}
			}));
		}
		for (Thread thread : threads) {
			thread.start();
		}
		for (Thread thread : threads) {
			thread.join();
		}
		assertThat((List<?>) ((Map<?, ?>) this.read(path)).get("rows")).hasSize(24);
	}

	@Test
	void 항목을_빼고_없으면_없음으로_알린다() throws Exception {
		String path = this.dir.resolve("c.json").toString();
		assertThat(this.tool.removeItem(path, "a", null, null)).startsWith("없음");
		this.tool.recordItem(path, Map.of("id", "a"), null, "rows");
		this.tool.recordItem(path, Map.of("id", "b"), null, "rows");

		assertThat(this.tool.removeItem(path, "z", null, "rows")).startsWith("없음");
		assertThat(this.tool.removeItem(path, "a", null, "other")).startsWith("없음");
		assertThat(this.tool.removeItem(path, "a", null, null)).startsWith("실패");
		assertThat(this.tool.removeItem(path, "a", null, "rows")).contains("남은 1건");
		assertThat(this.read(path)).isEqualTo(Map.of("rows", List.of(Map.of("id", "b"))));

		String flat = this.dir.resolve("d.json").toString();
		this.tool.recordItem(flat, Map.of("id", 1), null, null);
		assertThat(this.tool.removeItem(flat, "1", null, null)).contains("남은 0건");
		assertThat(this.read(flat)).isEqualTo(List.of());
	}

	@Test
	void 칸을_쓰되_항목_목록은_덮지_않는다() throws Exception {
		String path = this.dir.resolve("e.json").toString();
		assertThat(this.tool.setFields(path, Map.of("x", "1", "words", List.of("a", "b")))).doesNotStartWith("실패");
		this.tool.recordItem(path, Map.of("id", "a"), null, "rows");
		this.tool.setFields(path, Map.of("x", "2", "words", List.of("c")));
		Object saved = Map.of("x", "2", "words", List.of("c"), "rows", List.of(Map.of("id", "a")));
		assertThat(this.read(path)).isEqualTo(saved);

		assertThat(this.tool.setFields(path, Map.of("x", "3", "rows", "b"))).startsWith("실패");
		assertThat(this.read(path)).isEqualTo(saved);

		// 비었거나 없는 칸에는 항목 목록을 한 번에 처음 적을 수 있고, 항목이 생긴 뒤에는 덮지 않는다
		assertThat(this.tool.setFields(path, Map.of("more", List.of(Map.of("id", "a"))))).doesNotStartWith("실패");
		assertThat(this.tool.setFields(path, Map.of("more", List.of(Map.of("id", "b"))))).startsWith("실패");

		String flat = this.dir.resolve("f.json").toString();
		this.tool.recordItem(flat, Map.of("id", "a"), null, null);
		assertThat(this.tool.setFields(flat, Map.of("x", "1"))).startsWith("실패");
	}


	@Test
	void clearItemFields는_목록_항목의_그_칸만_지운다() throws Exception {
		String path = this.dir.resolve("t.json").toString();
		Files.writeString(Path.of(path), "{\"title\": \"t\", \"items\": [{\"id\": \"A\", \"status\": \"완료\", \"note\": \"n\", \"files\": [\"x\"]}, {\"id\": \"B\"}]}",
			StandardCharsets.UTF_8);

		assertThat(this.tool.clearItemFields(path, "items", List.of("status", "note"))).contains("항목 1개");
		assertThat(this.read(path)).isEqualTo(Map.of("title", "t", "items", List.of(Map.of("id", "A", "files", List.of("x")), Map.of("id", "B"))));

		assertThat(this.tool.clearItemFields(path, "rows", List.of("status"))).startsWith("실패");
		assertThat(this.tool.clearItemFields(this.dir.resolve("none.json").toString(), "items", List.of("status"))).startsWith("지울 것이 없습니다");
	}

}
