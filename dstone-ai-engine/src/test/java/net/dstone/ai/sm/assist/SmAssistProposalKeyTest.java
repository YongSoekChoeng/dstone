package net.dstone.ai.sm.assist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import net.dstone.ai.sm.common.SmSettings;

/**
 * <pre>
 * 도우미 제안의 key(항목을 가리는 칸 이름)를 확인합니다.
 * Agent가 칸 이름 대신 항목의 값을 key에 적어도, 뜻이 분명하면 제안을 버리지 않아야 합니다.
 * 제안을 뺐을 때는 까닭을 바르게 알리고, 남은 것이 없으면 [반영]할 것이 없다고 알려야 합니다.
 * </pre>
 */
class SmAssistProposalKeyTest {

	private static final String ORIGINAL = "{\"targets\":[{\"id\":\"T-01\",\"file\":\"a/old.xml\"}],"
		+ "\"testData\":[{\"name\":\"first\",\"value\":\"1\"}]}";

	@Test
	void keyHoldingTheItemValueIsReadAsThatField() throws Exception {
		assertEquals("id", keyOf(Map.of("key", "T-01", "item", Map.of("id", "T-01", "file", "a/new.xml"))));
		assertEquals("name", keyOf(Map.of("key", "first", "item", Map.of("name", "first", "value", "2"))));
		assertEquals("id", keyOf(Map.of("key", "T-01", "remove", "T-01")));
	}

	@Test
	void rightKeysStayAsTheyAre() throws Exception {
		assertEquals("id", keyOf(Map.of("item", Map.of("id", "T-01"))));
		assertEquals("name", keyOf(Map.of("key", "name", "item", Map.of("name", "first"))));
		assertEquals("code", keyOf(Map.of("key", "code", "item", Map.of("id", "T-01"))));
	}

	@Test
	void proposalWithValueAsKeyIsKept() throws Exception {
		StringBuilder reply = new StringBuilder("답");
		List<?> kept = proposalsOf(List.of(Map.of("document", "impact.json", "list", "targets", "key", "T-01",
			"item", Map.of("id", "T-01", "file", "a/new.xml"), "reason", "경로")), reply);
		assertEquals(1, kept.size());
		assertEquals("id", ((Map<?, ?>) kept.get(0)).get("key"));
		assertEquals("답", reply.toString());
	}

	@Test
	void droppedProposalsSayWhyAndWhetherAnythingIsLeft() throws Exception {
		StringBuilder reply = new StringBuilder();
		List<?> kept = proposalsOf(List.of(Map.of("document", "impact.json", "list", "targets", "key", "nothing",
			"item", Map.of("file", "a/new.xml"), "reason", "경로"),
			Map.of("document", "locked.md", "list", "targets", "item", Map.of("id", "T-01"), "reason", "잠김")), reply);
		assertEquals(0, kept.size());
		String text = reply.toString();
		assertTrue(text.contains("고칠 수 없는 문서에 대한 제안 1건"), text);
		assertTrue(text.contains("고칠 항목을 가리키지 못한 제안 1건"), text);
		assertTrue(text.contains("[반영]할 제안이 없습니다"), text);
	}

	@Test
	void noticeIsEmptyWhenNothingDropped() {
		assertEquals("", SmAssistService.droppedNotice(0, 0, 0, 2));
		assertTrue(SmAssistService.droppedNotice(0, 1, 0, 2).contains("남은 제안 2건만"));
		assertTrue(SmAssistService.droppedNotice(0, 0, 1, 0).contains("기존 조건을 푸는 제안 1건"));
	}

	private static String keyOf(Map<String, Object> item) throws Exception {
		Method method = SmAssistService.class.getDeclaredMethod("keyOf", Map.class);
		method.setAccessible(true);
		return (String) method.invoke(null, item);
	}

	private static List<?> proposalsOf(List<Map<String, Object>> raw, StringBuilder reply) throws Exception {
		Object scene = scene();
		Method method = SmAssistService.class.getDeclaredMethod("proposalsOf", scene.getClass(), Object.class, StringBuilder.class);
		method.setAccessible(true);
		return (List<?>) method.invoke(new SmAssistService(), scene, raw, reply);
	}

	@SuppressWarnings("unchecked")
	private static Object scene() throws Exception {
		Object scene = create("Scene");
		List<Object> docs = (List<Object>) field(scene, "docs").get(scene);
		docs.add(doc("impact.json", true));
		docs.add(doc("locked.md", false));
		return scene;
	}

	private static Object doc(String name, boolean editable) throws Exception {
		Object doc = create("Doc");
		field(doc, "name").set(doc, name);
		field(doc, "editable").set(doc, Boolean.valueOf(editable));
		field(doc, "text").set(doc, ORIGINAL);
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
