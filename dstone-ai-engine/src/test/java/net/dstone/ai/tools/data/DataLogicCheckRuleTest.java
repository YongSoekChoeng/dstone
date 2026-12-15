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

		assertThat(DataLogic.check(List.of(rule), NO_FILES)).containsExactly("예시가 없는 규칙 행동입니다: B-02");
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

		assertThat(DataLogic.check(List.of(rule), NO_FILES)).containsExactly("요청서와 결정에 없는 인용입니다: B-02 \"요청서에 없는 말\"");
	}

	@Test
	void label이_없으면_몇_번째_항목인지_보인다() {
		Map<String, Object> rule = new LinkedHashMap<String, Object>();
		rule.put("rule", "notEmpty");
		rule.put("list", List.of(Map.of("a", "1"), Map.of("a", "")));
		rule.put("field", "a");

		assertThat(DataLogic.check(List.of(rule), NO_FILES)).containsExactly("notEmpty: 2번째 항목");
	}

}
