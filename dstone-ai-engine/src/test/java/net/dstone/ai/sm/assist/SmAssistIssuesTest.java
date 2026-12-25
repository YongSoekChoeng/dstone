package net.dstone.ai.sm.assist;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import net.dstone.ai.sm.common.SmSettings;

/**
 * <pre>
 * 점검 결과의 '고칠 것'(issues)이 가리키는 제안 번호를 확인합니다.
 * 고칠 수 없는 문서의 제안은 저장하기 전에 빠지므로, 번호를 그대로 두면 [고치기]가 다른 제안을 반영하게 됩니다.
 * </pre>
 */
class SmAssistIssuesTest {

	@Test
	void proposalNumbersFollowTheKeptProposals() throws Exception {
		Object scene = scene();
		List<Map<String, Object>> proposals = List.of(proposal("locked.md"), proposal("design.md"), proposal("design.md"));
		List<Map<String, Object>> raw = List.of(issue("둘째 제안", List.of(Integer.valueOf(1))),
			issue("셋째 제안", List.of(Integer.valueOf(2))),
			issue("빠진 제안이 섞임", List.of(Integer.valueOf(0), Integer.valueOf(1))),
			issue("없는 번호", List.of(Integer.valueOf(9))),
			issue("재작업", List.of()),
			issue(" ", List.of()));
		Method method = SmAssistService.class.getDeclaredMethod("issuesOf", scene.getClass(), List.class, Object.class);
		method.setAccessible(true);
		List<?> issues = (List<?>) method.invoke(new SmAssistService(), scene, raw, proposals);
		assertEquals(5, issues.size());
		assertEquals(List.of(Integer.valueOf(0)), proposalsOf(issues, 0));
		assertEquals(List.of(Integer.valueOf(1)), proposalsOf(issues, 1));
		assertEquals(List.of(), proposalsOf(issues, 2));
		assertEquals(List.of(), proposalsOf(issues, 3));
		assertEquals(List.of(), proposalsOf(issues, 4));
	}

	private static Object proposalsOf(List<?> issues, int at) {
		return ((Map<?, ?>) issues.get(at)).get("proposals");
	}

	private static Map<String, Object> proposal(String document) {
		return Map.<String, Object>of("document", document, "list", "items", "item", Map.of("id", "a"));
	}

	private static Map<String, Object> issue(String title, List<Integer> proposals) {
		return Map.of("title", title, "fix", "고친다", "proposals", proposals);
	}

	@SuppressWarnings("unchecked")
	private static Object scene() throws Exception {
		Object scene = create("Scene");
		List<Object> docs = (List<Object>) field(scene, "docs").get(scene);
		docs.add(doc("design.md", true));
		docs.add(doc("locked.md", false));
		return scene;
	}

	private static Object doc(String name, boolean editable) throws Exception {
		Object doc = create("Doc");
		field(doc, "name").set(doc, name);
		field(doc, "editable").set(doc, Boolean.valueOf(editable));
		field(doc, "original").set(doc, new SmSettings.AssistOriginal(name, name, "step01", null, null, null));
		return doc;
	}

	private static Object create(String simpleName) throws Exception {
		Constructor<?> constructor = Class.forName(SmAssistService.class.getName() + "$" + simpleName).getDeclaredConstructor();
		constructor.setAccessible(true);
		return constructor.newInstance();
	}

	private static Field field(Object target, String name) throws Exception {
		Field field = target.getClass().getDeclaredField(name);
		field.setAccessible(true);
		return field;
	}
}
