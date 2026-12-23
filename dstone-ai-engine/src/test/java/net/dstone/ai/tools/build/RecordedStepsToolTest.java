package net.dstone.ai.tools.build;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.test.util.ReflectionTestUtils;

import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.runtime.tool.StepRef;

/** <pre>recordedSteps가 같은 항목과 비슷한 항목의 조작을 고르는지 봅니다.</pre> */
public class RecordedStepsToolTest {

	@TempDir
	Path dir;

	private static Map<String, Object> map(Object... pairs) {
		Map<String, Object> map = new LinkedHashMap<String, Object>();
		for (int i = 0; i < pairs.length; i += 2) {
			map.put(String.valueOf(pairs[i]), pairs[i + 1]);
		}
		return map;
	}

	private static final List<Object> ITEMS = List.of(map("n", 1, "page", "a", "task", "t1"), map("n", 2, "page", "b", "task", "t2"),
		map("n", 3, "page", "a", "task", "t3"), map("n", 4, "page", "a", "task", "t4"));

	@SuppressWarnings("unchecked")
	private Map<String, Object> run(String current, String filePath, Object results) {
		List<Map<String, Object>> records = new ArrayList<Map<String, Object>>();
		for (String item : new String[] { "1", "2", "3" }) {
			records.add(map("kind", "browser", "step", "s", "item", item, "code", "c" + item));
			records.add(map("kind", "write", "step", "s", "item", item, "sql", "w" + item));
		}
		TestServerService service = mock(TestServerService.class);
		when(service.records(anyString(), any())).thenReturn(records);
		RecordedStepsTool tool = new RecordedStepsTool();
		ReflectionTestUtils.setField(tool, "service", service);
		return tool.recordedSteps("P", null, "s", ITEMS, "n", current, "page", List.of("page", "task"), results, "done", filePath, null,
			new ToolContext(StepRef.toolContextOf("", new StepRef("run", "s", 0, current))));
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> similar(Map<String, Object> result) {
		return (List<Map<String, Object>>) result.get("similar");
	}

	@Test
	void 같은_칸_값의_앞선_항목을_가까운_것부터_쓰기_없이_돌려준다() {
		Map<String, Object> result = this.run("4", null, null);
		assertThat(similar(result)).hasSize(2);
		assertThat(similar(result).get(0)).containsEntry("id", "3");
		assertThat(similar(result).get(1)).containsEntry("id", "1");
	}

	@Test
	void 끝내지_못한_항목은_뺀다() {
		Map<String, Object> result = this.run("4", null, List.of(map("done", true), map("done", true), map("done", false)));
		assertThat(similar(result)).hasSize(1);
		assertThat(similar(result).get(0)).containsEntry("id", "1");
		assertThat(similar(result).get(0).get("steps")).isEqualTo(List.of(map("kind", "browser", "code", "c1")));
	}

	@Test
	void 기록_파일의_내용이_글자까지_같아야_identical이다() throws Exception {
		Path file = this.dir.resolve("r.json");
		Files.writeString(file, new ObjectMapper().writeValueAsString(List.of(
			map("kind", "browser", "step", "s", "item", "3", "code", "x"),
			map("kind", "item", "step", "s", "item", "3", "fields", map("page", "a", "task", "t3")),
			map("kind", "browser", "step", "s", "item", "4", "code", "x"),
			map("kind", "item", "step", "s", "item", "4", "fields", map("page", "a", "task", "old")))), StandardCharsets.UTF_8);
		assertThat(this.run("3", file.toString(), null).get("sameItem")).isEqualTo(map("found", true, "identical", true, "stepCount", 1));
		assertThat(this.run("4", file.toString(), null).get("sameItem")).isEqualTo(map("found", true, "identical", false, "stepCount", 1));
		assertThat(this.run("2", file.toString(), null).get("sameItem")).isEqualTo(map("found", false, "identical", false));
	}
}
