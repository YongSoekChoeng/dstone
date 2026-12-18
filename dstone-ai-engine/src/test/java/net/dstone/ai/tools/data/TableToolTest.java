package net.dstone.ai.tools.data;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * TableTool: 순서표 모양 검사입니다. 값 몇 개만 쓰고 서버는 필요 없습니다.
 * </pre>
 */
public class TableToolTest {

	private final TableTool tool = new TableTool();

	private static Map<String, Object> row(String no, String ref, String task) {
		Map<String, Object> row = new LinkedHashMap<String, Object>();
		row.put("줄", no);
		row.put("앞 줄", ref);
		row.put("할 일", task);
		return row;
	}

	@Test
	void 줄_번호와_앞_줄이_맞으면_문제가_없다() {
		List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
		rows.add(row("1", "없음", "산출"));
		rows.add(row("2", "1", "확정"));
		rows.add(row("3", "1, 2", "등록"));

		Map<String, Object> result = this.tool.checkSequenceRows(rows, "줄", "앞 줄", Arrays.asList("할 일"));

		assertThat(result.get("ok")).isEqualTo(Boolean.TRUE);
		assertThat(result.get("route")).isEqualTo("ok");
	}

	@Test
	@SuppressWarnings("unchecked")
	void 번호가_끊기거나_앞_줄이_뒤를_가리키거나_칸이_비면_문제로_알린다() {
		List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
		rows.add(row("1", "없음", "산출"));
		rows.add(row("3", "4", ""));

		Map<String, Object> result = this.tool.checkSequenceRows(rows, "줄", "앞 줄", Arrays.asList("할 일"));

		assertThat(result.get("ok")).isEqualTo(Boolean.FALSE);
		assertThat(result.get("route")).isEqualTo("problem");
		String all = String.join("\n", (List<String>) result.get("problems"));
		assertThat(all).contains("2이어야 하는데 3");
		assertThat(all).contains("4번은 앞 줄이 아닙니다");
		assertThat(all).contains("할 일 칸이 비었습니다");
	}

	@Test
	void 표가_비었으면_문제로_알린다() {
		Map<String, Object> result = this.tool.checkSequenceRows(new ArrayList<Map<String, Object>>(), "줄", "앞 줄", null);

		assertThat(result.get("ok")).isEqualTo(Boolean.FALSE);
		assertThat(String.valueOf(result.get("feedback"))).contains("줄이 하나도 없습니다");
	}

}
