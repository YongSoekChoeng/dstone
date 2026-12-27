package net.dstone.ai.tools.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import net.dstone.ai.tools.build.testserver.TestServerRegistry;
import net.dstone.ai.tools.file.FileTool;

/**
 * <pre>
 * 재료 기록 파일을 읽고 합쳐 저장하는 두 동작을 서버 없이 봅니다: 파일 없음, 깨진 파일, 합치기, step 거르기.
 * </pre>
 */
public class TestServerWritesToolTest {

	@TempDir
	Path dir;

	private static Map<String, Object> write(String sql, String step, String item) {
		Map<String, Object> one = new LinkedHashMap<String, Object>();
		one.put("alias", "a");
		one.put("sql", sql);
		if (step != null) {
			one.put("step", step);
		}
		if (item != null) {
			one.put("item", item);
		}
		return one;
	}

	private TestServerWritesTool tool() {
		TestServerService service = new TestServerService();
		ReflectionTestUtils.setField(service, "registry", new TestServerRegistry());
		TestServerWritesTool tool = new TestServerWritesTool();
		ReflectionTestUtils.setField(tool, "service", service);
		ReflectionTestUtils.setField(tool, "fileTool", new FileTool());
		return tool;
	}

	@Test
	void 파일이_없으면_prepared는_빈_목록이고_문제는_없다() {
		Map<String, Object> result = tool().testServerWritesWithRecord(dir.resolve("none.json").toString(), "P", null, null, null);
		assertThat((List<?>) result.get("prepared")).isEmpty();
		assertThat((List<?>) result.get("applied")).isEmpty();
		assertThat(result.get("recordProblem")).isEqualTo("");
	}

	@Test
	void 깨진_파일은_빈_목록과_이유를_돌려준다() throws Exception {
		Path file = dir.resolve("broken.json");
		Files.writeString(file, "{ 깨짐", StandardCharsets.UTF_8);
		Map<String, Object> result = tool().testServerWritesWithRecord(file.toString(), "P", null, null, null);
		assertThat((List<?>) result.get("prepared")).isEmpty();
		assertThat(String.valueOf(result.get("recordProblem"))).contains("JSON");
		Files.writeString(file, "{\"a\":1}", StandardCharsets.UTF_8);
		assertThat(String.valueOf(tool().testServerWritesWithRecord(file.toString(), "P", null, null, null).get("recordProblem"))).contains("목록이 아닙니다");
	}

	@Test
	void 파일의_기록은_prepared로_읽힌다() throws Exception {
		Path file = dir.resolve("ok.json");
		Files.writeString(file, "[{\"sql\":\"S1\",\"item\":\"B-01\"}]", StandardCharsets.UTF_8);
		Map<String, Object> result = tool().testServerWritesWithRecord(file.toString(), "P", null, null, null);
		assertThat((List<?>) result.get("prepared")).hasSize(1);
	}

	@Test
	void 합칠_때_다시_만든_항목은_이번_것으로_바뀌고_안_만든_항목은_지난_것이_남는다() {
		List<Object> prior = new java.util.ArrayList<Object>(List.of(write("OLD-B01", "step35", "B-01"), write("OLD-B02", "step35", "B-02"), write("OLD-NOITEM", "step35", null)));
		List<Map<String, Object>> round = List.of(write("NEW-B02", "step35", "B-02"), write("NEW-B03", "step35", "B-03"));
		List<Object> merged = TestServerWritesTool.merge(prior, round, List.of("step35"));
		assertThat(merged).hasSize(4);
		assertThat(String.valueOf(merged)).contains("OLD-B01", "OLD-NOITEM", "NEW-B02", "NEW-B03").doesNotContain("OLD-B02");
		assertThat(((Map<?, ?>) merged.get(0)).get("sql")).isEqualTo("OLD-B01");
		assertThat(((Map<?, ?>) merged.get(3)).get("sql")).isEqualTo("NEW-B03");
	}

	@Test
	void 지정한_step에서_나온_재료만_고른다() {
		List<Map<String, Object>> round = List.of(write("A", "step35", "B-01"), write("B", "step154", "B-01"), write("C", null, null));
		List<Object> merged = TestServerWritesTool.merge(null, round, List.of("step35"));
		assertThat(merged).hasSize(1);
		assertThat(((Map<?, ?>) merged.get(0)).get("sql")).isEqualTo("A");
		// 이번에 고른 것이 없으면 지난 기록은 그대로다
		List<Object> prior = new java.util.ArrayList<Object>(List.of(write("OLD", "step35", "B-01")));
		assertThat(TestServerWritesTool.merge(prior, round, List.of("step999"))).hasSize(1);
	}

	@Test
	void 저장은_이번_재료가_없으면_지난_기록을_그대로_다시_쓰고_인자가_틀리면_실패한다() throws Exception {
		Path file = dir.resolve("save.json");
		Files.writeString(file, "[{\"sql\":\"KEEP\",\"step\":\"step35\",\"item\":\"B-01\"}]", StandardCharsets.UTF_8);
		String result = tool().saveTestServerWrites(file.toString(), "P", null, List.of("step35"), null, null, null, null, null, null);
		assertThat(result).doesNotStartWith("실패");
		assertThat(Files.readString(file, StandardCharsets.UTF_8)).contains("KEEP");
		assertThat(tool().saveTestServerWrites(file.toString(), "P", null, List.of(), null, null, null, null, null, null)).startsWith("실패");
		assertThat(tool().saveTestServerWrites(" ", "P", null, List.of("step35"), null, null, null, null, null, null)).startsWith("실패");
		// 깨진 파일은 이번 것으로 덮어쓰고 그 사실을 답에 적는다
		Files.writeString(file, "깨짐", StandardCharsets.UTF_8);
		String broken = tool().saveTestServerWrites(file.toString(), "P", null, List.of("step35"), null, null, null, null, null, null);
		assertThat(broken).contains("깨져");
		assertThat(Files.readString(file, StandardCharsets.UTF_8).trim()).isEqualTo("[ ]");
	}

	@Test
	void historyDir를_주면_이번_회차_기록을_따로_남기고_주지_않으면_남기지_않는다() throws Exception {
		Path file = dir.resolve("save.json");
		Path history = dir.resolve("rounds");
		String result = tool().saveTestServerWrites(file.toString(), "P", null, List.of("step35"), null, null, null, null, history.toString(), null);
		assertThat(result).doesNotStartWith("실패").contains("회차 기록:");
		String again = tool().saveTestServerWrites(file.toString(), "P", null, List.of("step35"), null, null, null, null, history.toString(), null);
		assertThat(again).contains("회차 기록:");
		// 같은 초에 두 번 불러도 서로 덮어쓰지 않는다
		assertThat(Files.list(history).count()).isEqualTo(2);
		assertThat(Files.readString(Files.list(history).findFirst().get(), StandardCharsets.UTF_8).trim()).isEqualTo("[ ]");
		Path other = dir.resolve("save2.json");
		assertThat(tool().saveTestServerWrites(other.toString(), "P", null, List.of("step35"), null, null, null, null, null, null)).doesNotContain("회차 기록");
	}

	@Test
	void 조작이_있는_항목의_내용만_남기고_같은_step_항목_기록을_바꾼다() {
		java.util.Map<String, Object> op = java.util.Map.of("kind", "browser", "step", "s2", "item", "1", "code", "new");
		java.util.List<Object> items = java.util.List.of(java.util.Map.of("line", 1, "task", "t1"), java.util.Map.of("line", 2, "task", "t2"));
		java.util.List<java.util.Map<String, Object>> made = new java.util.ArrayList<java.util.Map<String, Object>>();
		made.add(op);
		made.addAll(TestServerWritesTool.itemRecords(made, items, "s2", "line", java.util.List.of("task")));
		assertThat(made).hasSize(2);
		assertThat(made.get(1)).containsEntry("kind", "item").containsEntry("item", "1").containsEntry("fields", java.util.Map.of("task", "t1"));
		java.util.List<Object> prior = java.util.List.of(
			java.util.Map.of("kind", "browser", "step", "s1", "item", "1", "code", "other-step"),
			java.util.Map.of("kind", "browser", "step", "s2", "item", "1", "code", "old"));
		java.util.List<Object> merged = TestServerWritesTool.merge(prior, made, java.util.List.of("s1", "s2"));
		assertThat(merged).hasSize(3);
		assertThat(merged.toString()).contains("other-step").contains("new").doesNotContain("old");
	}
}
