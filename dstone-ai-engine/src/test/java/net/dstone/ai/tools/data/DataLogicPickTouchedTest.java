package net.dstone.ai.tools.data;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * pickTouched: 바뀐 파일에 걸린 항목만 고르고, 모르는 변경이면 모두 돌려주는지 확인합니다.
 * </pre>
 */
class DataLogicPickTouchedTest {

	private static final List<Object> ITEMS = List.of(
		Map.of("id", "A-1", "target", Map.of("note", "")),
		Map.of("id", "A-2", "target", Map.of("note", "")),
		Map.of("id", "R-1", "target", Map.of("note", "닿은 곳: web/view/Page.vue")),
		Map.of("id", "A-3", "target", Map.of("note", ""), "previous", List.of(Map.of("result", "FAIL"))));

	private static final List<Map<String, Object>> LINKS = List.of(Map.<String, Object>of("list", List.of(
		Map.of("file", "src/One.java", "keys", List.of("A-1")),
		Map.of("file", "src/Two.java", "keys", "A-2")), "path", "file", "keys", "keys"));

	private static List<Object> ids(List<Object> picked) {
		List<Object> ids = new ArrayList<Object>();
		for (Object one : picked) {
			ids.add(((Map<?, ?>) one).get("id"));
		}
		return ids;
	}

	@Test
	void 바뀐_파일에_이어진_항목과_이름이_적힌_항목만_고른다() {
		List<Object> picked = DataLogic.pickTouched(ITEMS, null, List.of("work\\src\\One.java", "work/web/view/Page.vue"), List.of("work/"), LINKS,
			List.of("target.note"), null);
		assertThat(ids(picked)).containsExactly("A-1", "R-1");
	}

	@Test
	void 지난_결과가_없거나_통과가_아니면_늘_고른다() {
		List<Object> picked = DataLogic.pickTouched(ITEMS, null, List.of("src/Two.java"), null, LINKS, null,
			Map.of("field", "previous", "result", "result", "passed", List.of("PASS")));
		// A-1·R-1은 지난 결과가 없고, A-3은 FAIL, A-2는 바뀐 파일에 걸림
		assertThat(ids(picked)).containsExactly("A-1", "A-2", "R-1", "A-3");
		List<Object> passed = List.of(Map.of("id", "A-1", "previous", List.of(Map.of("result", "PASS"))),
			Map.of("id", "A-2", "previous", List.of(Map.of("result", "PASS"), Map.of("result", "BLOCKED"))));
		assertThat(ids(DataLogic.pickTouched(passed, null, List.of("src/Zero.java"), null,
			List.of(Map.<String, Object>of("list", List.of(Map.of("file", "src/Zero.java", "keys", "Z")), "path", "file", "keys", "keys")), null,
			Map.of("field", "previous", "result", "result", "passed", List.of("PASS"))))).containsExactly("A-2");
	}

	@Test
	void 바뀐_것을_모르거나_어디에도_걸리지_않는_파일이_바뀌면_모두_돌려준다() {
		assertThat(DataLogic.pickTouched(ITEMS, null, null, null, LINKS, null, null)).hasSize(4);
		assertThat(DataLogic.pickTouched(ITEMS, null, List.of(), null, LINKS, null, null)).hasSize(4);
		assertThat(DataLogic.pickTouched(ITEMS, null, List.of("src/One.java", "db/unknown.sql"), null, LINKS, List.of("target.note"), null)).hasSize(4);
	}

	@Test
	void 경로는_끝이_같으면_같은_파일로_본다() {
		List<Object> picked = DataLogic.pickTouched(ITEMS, null, List.of("/root/app/src/Two.java"), null, LINKS, null, null);
		assertThat(ids(picked)).containsExactly("A-2");
	}

}
