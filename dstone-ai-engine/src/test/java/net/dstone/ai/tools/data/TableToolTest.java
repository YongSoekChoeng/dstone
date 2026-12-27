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

	private static Map<String, Object> line(int no, String kind, String target, String refs) {
		Map<String, Object> row = new LinkedHashMap<String, Object>();
		row.put("line", Integer.valueOf(no));
		row.put("kind", kind);
		row.put("target", target);
		row.put("refs", refs);
		return row;
	}

	@Test
	void 빈_칸은_그_줄을_앞_줄로_삼는_뒤_줄들의_값으로_채운다() {
		List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
		rows.add(line(1, "준비", "", "없음"));
		rows.add(line(2, "준비", "", "1"));
		rows.add(line(3, "확인", "A-01", "2"));
		rows.add(line(4, "준비", "", "없음"));
		rows.add(line(5, "확인", "A-02, A-01", "2, 4"));
		rows.add(line(6, "준비", "", "없음"));
		rows.add(line(7, "확인", "", "6"));

		List<Map<String, Object>> filled = this.tool.fillFromDependents(rows, "line", "refs", "target", "kind", "준비");

		// 뒤 줄이 비었으면(2번) 그 뒤 줄(3·5번)까지 따라가고, 값은 겹치지 않게 처음 나온 차례로 잇는다
		assertThat(filled.get(0).get("target")).isEqualTo("A-01, A-02");
		assertThat(filled.get(1).get("target")).isEqualTo("A-01, A-02");
		assertThat(filled.get(3).get("target")).isEqualTo("A-02, A-01");
		// 따라간 뒤 줄도 모두 비었으면 그대로 둔다(모양 확인이 잡는다)
		assertThat(filled.get(5).get("target")).isEqualTo("");
		// whereField에 맞지 않는 줄은 채우지 않고, 원래 목록은 바꾸지 않는다
		assertThat(filled.get(6).get("target")).isEqualTo("");
		assertThat(rows.get(0).get("target")).isEqualTo("");
	}
}
