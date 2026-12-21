package net.dstone.ai.tools.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import net.dstone.ai.tools.build.testserver.TestServerRegistry;

/**
 * <pre>
 * 테스트 서버 DB에 만든 재료 기록을 서버 없이 봅니다: 쌓기, 비우기, 없는 서버.
 * </pre>
 */
public class TestServerWritesTest {

	private static Map<String, String> connection() {
		Map<String, String> setting = new LinkedHashMap<String, String>();
		setting.put("url", "jdbc:x");
		return setting;
	}

	@Test
	void 쓴_문장은_별칭마다_쓴_순서로_쌓인다() {
		TestServerRegistry registry = new TestServerRegistry();
		String a = registry.register("main", connection());
		String b = registry.register("sub", connection());
		registry.recordWrite(a, "UPDATE t SET c = 1 WHERE id = 1", "1");
		registry.recordWrite(b, "INSERT INTO u SELECT * FROM v", "3");
		registry.recordWrite(a, "DELETE FROM t WHERE id = 2", "1");
		List<Map<String, Object>> all = registry.writes(List.of(a, b));
		assertThat(all).hasSize(3);
		assertThat(all.get(0)).containsEntry("alias", a).containsEntry("sql", "UPDATE t SET c = 1 WHERE id = 1").containsEntry("rows", "1");
		assertThat(all.get(0).get("at")).isNotNull();
		assertThat(registry.writes(List.of(b))).hasSize(1);
	}

	@Test
	void 쓴_문장에_부른_step과_forEach_항목_id가_함께_남는다() {
		TestServerRegistry registry = new TestServerRegistry();
		String a = registry.register("main", connection());
		registry.recordWrite(a, "UPDATE t SET c = 1 WHERE id = 1", "1", new net.dstone.ai.runtime.tool.StepRef("run", "step35", 2, "B-02"));
		registry.recordWrite(a, "UPDATE t SET c = 2 WHERE id = 1", "1", new net.dstone.ai.runtime.tool.StepRef("run", "step35", 3, null));
		registry.recordWrite(a, "UPDATE t SET c = 3 WHERE id = 1", "1", null);
		List<Map<String, Object>> all = registry.writes(List.of(a));
		assertThat(all.get(0)).containsEntry("step", "step35").containsEntry("item", "B-02");
		assertThat(all.get(1)).containsEntry("step", "step35").doesNotContainKey("item");
		assertThat(all.get(2)).doesNotContainKeys("step", "item");
	}

	@Test
	void 항목_id는_ToolContext로_전해지고_StepRef_비교에는_쓰지_않는다() {
		net.dstone.ai.runtime.tool.StepRef ref = new net.dstone.ai.runtime.tool.StepRef("run", "step35", 1, "B-07");
		org.springframework.ai.chat.model.ToolContext context = new org.springframework.ai.chat.model.ToolContext(net.dstone.ai.runtime.tool.StepRef.toolContextOf("", ref));
		net.dstone.ai.runtime.tool.StepRef back = net.dstone.ai.runtime.tool.StepRef.from(context);
		assertThat(back.itemId()).isEqualTo("B-07");
		assertThat(back).isEqualTo(new net.dstone.ai.runtime.tool.StepRef("run", "step35", 1));
	}

	@Test
	void 되돌리기가_성공하면_비우고_다른_별칭은_그대로_둔다() {
		TestServerRegistry registry = new TestServerRegistry();
		String a = registry.register("main", connection());
		String b = registry.register("other", connection());
		registry.recordWrite(a, "UPDATE t SET c = 1 WHERE id = 1", "1");
		registry.recordWrite(b, "UPDATE t SET c = 2 WHERE id = 1", "1");
		registry.clearWrites(List.of(a));
		assertThat(registry.writes(List.of(a))).isEmpty();
		assertThat(registry.writes(List.of(b))).hasSize(1);
	}

	@Test
	void 서버를_내리면_그_서버의_기록도_사라진다() {
		TestServerRegistry registry = new TestServerRegistry();
		Map<String, String> setting = connection();
		String a = registry.register("main", setting);
		registry.recordWrite(a, "UPDATE t SET c = 1 WHERE id = 1", "1");
		Map<String, Map<String, String>> aliases = new LinkedHashMap<String, Map<String, String>>();
		aliases.put(a, setting);
		registry.closed(aliases);
		assertThat(registry.writes(List.of(a))).isEmpty();
	}

	@Test
	void 떠_있는_서버가_없으면_빈_목록이다() {
		TestServerService service = new TestServerService();
		ReflectionTestUtils.setField(service, "registry", new TestServerRegistry());
		assertThat(service.writes("exec-none", null)).isEmpty();
		assertThat(service.writes("exec-none", "r1")).isEmpty();
		TestServerWritesTool tool = new TestServerWritesTool();
		ReflectionTestUtils.setField(tool, "service", service);
		assertThat(tool.testServerWrites("P", null, null)).isEmpty();
	}

}
