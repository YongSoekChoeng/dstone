package net.dstone.ai.common.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * extra-body 설정의 번호 묶음이 목록으로 되돌아가는지 확인합니다.
 * </pre>
 */
public class ConfigChatClientExtraBodyTest {

	@Test
	@SuppressWarnings("unchecked")
	public void 번호_묶음은_목록으로_나머지는_그대로() {
		Map<String, Object> order = new LinkedHashMap<String, Object>();
		order.put("0", "a");
		order.put("1", "b");
		Map<String, Object> quant = new LinkedHashMap<String, Object>();
		quant.put("0", "fp8");
		Map<String, Object> provider = new LinkedHashMap<String, Object>();
		provider.put("order", order);
		provider.put("quantizations", quant);
		provider.put("allow_fallbacks", Boolean.TRUE);
		Map<String, Object> skip = new LinkedHashMap<String, Object>();
		skip.put("1", "x");
		provider.put("notList", skip);
		Map<String, Object> body = new LinkedHashMap<String, Object>();
		body.put("provider", provider);

		Map<String, Object> restored = (Map<String, Object>) ConfigChatClient.restoreLists(body);
		Map<String, Object> p = (Map<String, Object>) restored.get("provider");
		assertEquals(Arrays.asList("a", "b"), p.get("order"));
		assertEquals(Arrays.asList("fp8"), p.get("quantizations"));
		assertEquals(Boolean.TRUE, p.get("allow_fallbacks"));
		assertTrue(p.get("notList") instanceof Map);
		assertTrue(!(p.get("order") instanceof Map) && p.get("order") instanceof List);
	}
}
