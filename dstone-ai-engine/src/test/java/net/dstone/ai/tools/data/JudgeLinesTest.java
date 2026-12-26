package net.dstone.ai.tools.data;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * DataLogic.judgeLines의 준비 줄 판정을 봅니다. 값은 모두 지어낸 것입니다.
 * </pre>
 */
public class JudgeLinesTest {

	private static Map<String, Object> line(int number, String group, String kind, boolean done, boolean matched) {
		Map<String, Object> item = new LinkedHashMap<String, Object>();
		item.put("line", number);
		item.put("group", group);
		item.put("task", "할 일 " + number);
		item.put("expect", "기대 " + number);
		if (kind != null) {
			item.put("kind", kind);
		}
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("done", done);
		result.put("matched", matched);
		result.put("observed", "본 것 " + number);
		Map<String, Object> record = new LinkedHashMap<String, Object>();
		record.put("item", item);
		record.put("result", result);
		return record;
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> judge(Map<String, Object>... lines) {
		List<Object> list = new ArrayList<Object>();
		for (Map<String, Object> line : lines) {
			list.add(line);
		}
		return (Map<String, Object>) DataLogic.judgeLines(list, "item.group", false, "item.kind", "준비").get(0);
	}

	@Test
	@SuppressWarnings("unchecked")
	void DB에서_본_것은_따로_모으고_없으면_칸을_두지_않는다() {
		Map<String, Object> first = line(1, "A", "확인", true, true);
		((Map<String, Object>) first.get("result")).put("dbObserved", "DB에서 본 것 1");
		Map<String, Object> judged = judge(first, line(2, "A", "확인", true, true));
		assertThat(judged.get("evidence")).isEqualTo("1번 줄: 본 것 1\n2번 줄: 본 것 2");
		assertThat(judged.get("dbEvidence")).isEqualTo("1번 줄: DB에서 본 것 1");
		assertThat(judge(line(1, "A", "확인", true, true))).doesNotContainKey("dbEvidence");
	}

	@Test
	@SuppressWarnings("unchecked")
	void 준비_줄이_어긋나면_FAIL이_아니라_BLOCKED다() {
		Map<String, Object> judged = judge(line(1, "A", "준비", true, false), line(2, "A", "확인", true, true));
		assertThat(judged.get("result")).isEqualTo("BLOCKED");
		assertThat(String.valueOf(judged.get("blockedReason"))).contains("1번 줄").contains("준비가 되지 않았습니다");
		assertThat(judged.get("expected")).isEqualTo("2번 줄: 기대 2");
	}

	@Test
	@SuppressWarnings("unchecked")
	void 확인_줄이_어긋나면_FAIL이다() {
		assertThat(judge(line(1, "A", "준비", true, true), line(2, "A", "확인", true, false)).get("result")).isEqualTo("FAIL");
		assertThat(judge(line(1, "A", null, true, false)).get("result")).isEqualTo("FAIL");
	}

	@Test
	@SuppressWarnings("unchecked")
	void 확인_줄이_없는_항목은_PASS가_될_수_없다() {
		Map<String, Object> judged = judge(line(1, "A", "준비", true, true));
		assertThat(judged.get("result")).isEqualTo("BLOCKED");
		assertThat(String.valueOf(judged.get("blockedReason"))).contains("확인하는 줄이 없어");
	}


	@SuppressWarnings("unchecked")
	private static Map<String, Object> judgeQuotes(String expect, String observed, String other) {
		Map<String, Object> line = line(1, "A-1", null, true, true);
		((Map<String, Object>) line.get("item")).put("expect", expect);
		((Map<String, Object>) line.get("result")).put("observed", observed);
		if (other != null) {
			((Map<String, Object>) line.get("result")).put("otherObserved", other);
		}
		List<Object> list = new ArrayList<Object>();
		list.add(line);
		return (Map<String, Object>) DataLogic.judgeLines(list, "item.group", false, "item.kind", "준비", true).get(0);
	}

	@Test
	void 따옴표_문구가_화면_밖에만_있으면_PASS가_아니다() {
		Map<String, Object> judged = judgeQuotes("'바꿀 수 없습니다.' 문구가 표시되고 처리되지 않는다", "저장을 눌렀다. 이력 표는 비어 있다",
			"콘솔: Error: 바꿀 수 없습니다.");
		assertThat(judged.get("result")).isEqualTo("BLOCKED");
		assertThat(String.valueOf(judged.get("blockedReason"))).contains("확인할 문구가 화면에서 본 것에 없습니다").contains("바꿀 수 없습니다.");
		assertThat(String.valueOf(judged.get("evidence"))).contains("[화면 밖: 콘솔: Error: 바꿀 수 없습니다.]");
	}

	@Test
	void 따옴표_문구가_화면에_있으면_빈칸과_끝_마침표는_보지_않고_PASS다() {
		assertThat(judgeQuotes("\u201C바꿀 수 없습니다.\u201D 알림과 '저장' 단추", "알림: 바꿀  수 없습니다  / 저장 단추가 보인다", null).get("result")).isEqualTo("PASS");
		assertThat(judgeQuotes("따옴표 없는 기대", "아무것", null).get("result")).isEqualTo("PASS");
	}

	@Test
	@SuppressWarnings("unchecked")
	void 따옴표_확인을_켜지_않으면_예전과_같다() {
		Map<String, Object> line = line(1, "A-1", null, true, true);
		List<Object> list = new ArrayList<Object>();
		list.add(line);
		((Map<String, Object>) line.get("item")).put("expect", "'없는 문구' 표시");
		assertThat(((Map<?, ?>) DataLogic.judgeLines(list, "item.group", false, "item.kind", "준비").get(0)).get("result")).isEqualTo("PASS");
	}

}
