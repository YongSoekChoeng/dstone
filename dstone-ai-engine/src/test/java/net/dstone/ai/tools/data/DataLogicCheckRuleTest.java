package net.dstone.ai.tools.data;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * checkData의 notEmpty·containedIn 규칙을 봅니다(2026-12-15).
 * - notEmpty: 조건에 맞는 항목마다 필드가 비어 있으면 걸린다. 걸린 항목은 label 필드로 보인다.
 * - containedIn: 항목의 값이 주어진 글 안에 그대로 있어야 한다. 빈칸·줄바꿈 차이는 같은 말로 본다.
 * </pre>
 */
public class DataLogicCheckRuleTest {

	private static final DataLogic.FileCheck NO_FILES = new DataLogic.FileCheck() {
		@Override
		public boolean exists(String path) {
			return false;
		}
	};

	private static Map<String, Object> behavior(String id, String kind, Object examples, String basis, String quote) {
		Map<String, Object> map = new LinkedHashMap<String, Object>();
		map.put("id", id);
		map.put("kind", kind);
		map.put("examples", examples);
		map.put("basis", basis);
		map.put("quote", quote);
		return map;
	}

	/** 규칙 하나를 checkAll로 돌리고, checkResult가 만든 problems를 돌려줍니다(알림은 비어 있어야 합니다). */
	@SuppressWarnings("unchecked")
	private static List<String> problemsOf(Map<String, Object> rule) {
		List<String> problems = new java.util.ArrayList<String>();
		List<String> notices = new java.util.ArrayList<String>();
		DataLogic.checkAll(List.of(rule), NO_FILES, problems, notices);
		assertThat(notices).isEmpty();
		return (List<String>) DataLogic.checkResult(problems, notices).get("problems");
	}

	@Test
	void notEmpty는_조건에_맞는_항목의_빈_필드를_잡는다() {
		List<Object> behaviors = List.<Object>of(
			behavior("B-01", "규칙", List.of(Map.of("case", "경계")), "명시", "q"),
			behavior("B-02", "규칙", List.of(), "명시", "q"),
			behavior("B-03", "동작", null, "명시", "q"));
		Map<String, Object> rule = new LinkedHashMap<String, Object>();
		rule.put("rule", "notEmpty");
		rule.put("list", behaviors);
		rule.put("where", Map.of("kind", "규칙"));
		rule.put("field", "examples");
		rule.put("label", "id");
		rule.put("message", "예시가 없는 규칙 행동입니다");

		assertThat(problemsOf(rule)).containsExactly("예시가 없는 규칙 행동입니다: B-02");
	}

	@Test
	void containedIn은_글에_없는_인용을_잡고_빈칸_차이는_넘어간다() {
		List<Object> behaviors = List.<Object>of(
			behavior("B-01", "동작", null, "명시", "월 납입 주기가\n바뀌면"),
			behavior("B-02", "동작", null, "명시", "요청서에 없는 말"),
			behavior("B-03", "동작", null, "추정", "역시 없는 말"),
			behavior("B-04", "동작", null, "명시", ""));
		Map<String, Object> rule = new LinkedHashMap<String, Object>();
		rule.put("rule", "containedIn");
		rule.put("list", behaviors);
		rule.put("where", Map.of("basis", "명시"));
		rule.put("field", "quote");
		rule.put("inText", List.of("## 요청\n월 납입 주기가 바뀌면 다시 계산한다", "결정: 없음"));
		rule.put("label", "id");
		rule.put("message", "요청서와 결정에 없는 인용입니다");

		assertThat(problemsOf(rule)).containsExactly("요청서와 결정에 없는 인용입니다: B-02 \"요청서에 없는 말\"");
	}

	@Test
	void notContainedIn은_빼라고_적힌_항목이_남았으면_잡는다() {
		List<Object> behaviors = List.<Object>of(
			behavior("B-01", "동작", null, "명시", "q"),
			behavior("B-1", "동작", null, "추정", ""),
			behavior("B-08", "규칙", null, "추정", ""));
		Map<String, Object> rule = new LinkedHashMap<String, Object>();
		rule.put("rule", "notContainedIn");
		rule.put("list", behaviors);
		rule.put("field", "id");
		rule.put("inText", List.of("- Q-04 (B-08) 질문\n  ==>> 해당 없음( B-08 ): 이 경우는 일어나지 않습니다", "B-01은 그대로"));
		rule.put("as", "해당 없음({value})");
		rule.put("label", "id");
		rule.put("message", "해당 없음으로 답한 행동이 남았습니다");

		// 모양에 괄호까지 들어가 B-1이 B-08에 잘못 걸리지 않고, 모양 밖에서 이름만 나온 B-01도 걸리지 않는다
		assertThat(problemsOf(rule)).containsExactly("해당 없음으로 답한 행동이 남았습니다: B-08");
	}

	@Test
	void label이_없으면_몇_번째_항목인지_보인다() {
		Map<String, Object> rule = new LinkedHashMap<String, Object>();
		rule.put("rule", "notEmpty");
		rule.put("list", List.of(Map.of("a", "1"), Map.of("a", "")));
		rule.put("field", "a");

		assertThat(problemsOf(rule)).containsExactly("notEmpty: 2번째 항목");
	}

	@Test
	void none은_조건에_맞는_항목이_있으면_걸리고_notice면_알림으로만_둔다() {
		List<Object> checks = List.<Object>of(Map.of("id", "B-01", "verdict", "안 됨", "line", "B-01 안 됨: 주기 칸을 읽지 않음"),
			Map.of("id", "B-02", "verdict", "확인 못 함", "line", "B-02 확인 못 함: 코드를 찾지 못함"),
			Map.of("id", "B-03", "verdict", "기존 코드로 됨", "line", "B-03 됨"));
		Map<String, Object> broken = new LinkedHashMap<String, Object>();
		broken.put("rule", "none");
		broken.put("list", checks);
		broken.put("where", Map.of("verdict", "안 됨"));
		broken.put("label", "line");
		broken.put("message", "기존 코드로 되지 않음");
		Map<String, Object> unknown = new LinkedHashMap<String, Object>(broken);
		unknown.put("where", Map.of("verdict", "확인 못 함"));
		unknown.put("message", "확인하지 못함");
		unknown.put("notice", Boolean.TRUE);

		java.util.ArrayList<String> problems = new java.util.ArrayList<String>();
		java.util.ArrayList<String> notices = new java.util.ArrayList<String>();
		DataLogic.checkAll(List.of(broken, unknown), NO_FILES, problems, notices);
		assertThat(problems).containsExactly("기존 코드로 되지 않음: B-01 안 됨: 주기 칸을 읽지 않음");
		assertThat(notices).containsExactly("확인하지 못함: B-02 확인 못 함: 코드를 찾지 못함");

		// 알림만 걸리면 route는 ok다
		Map<String, Object> result = DataLogic.checkResult(List.of(), notices);
		assertThat(result.get("route")).isEqualTo("ok");
		assertThat(result.get("notices")).isEqualTo(notices);
	}

	@Test
	void filterList의_notIn은_다른_목록의_필드에_나온_값을_쉼표로_나눠_뺀다() {
		List<Object> behaviors = List.<Object>of(Map.of("id", "B-01"), Map.of("id", "B-02"), Map.of("id", "B-03"), Map.of("id", "B-04"));
		List<Object> targets = List.<Object>of(Map.of("id", "T-01", "behavior", "B-01, B-03"), Map.of("id", "T-02", "behavior", " B-04 "), Map.of("id", "T-03"));
		Map<String, Object> notIn = new LinkedHashMap<String, Object>();
		notIn.put("id", targets);

		List<Object> left = DataLogic.filter(behaviors, null, null, null, null, "id", null, notIn, "behavior");
		assertThat(left).containsExactly("B-02");
		// 다른 목록이 비었으면 아무것도 빼지 않는다
		notIn.put("id", null);
		assertThat(DataLogic.filter(behaviors, null, null, null, null, "id", null, notIn, "behavior")).hasSize(4);
	}

}
