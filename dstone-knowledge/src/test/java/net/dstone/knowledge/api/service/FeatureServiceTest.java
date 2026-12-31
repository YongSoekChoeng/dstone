package net.dstone.knowledge.api.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import net.dstone.knowledge.api.dao.FeatureDao;
import net.dstone.knowledge.api.dao.RevisionDao;

/**
 * <pre>
 * 기능 한 묶음(FeatureService)이 화면마다 서버를 부를 때 거치는 스크립트를 빠뜨리지 않는지 DB 없이 봅니다.
 * </pre>
 */
public class FeatureServiceTest {

	private static Map<String, Object> request(String via, String script) {
		Map<String, Object> row = new LinkedHashMap<String, Object>();
		row.put("from", "F1");
		row.put("to", "M-" + via + "-" + script);
		row.put("via", via);
		row.put("script", script);
		return row;
	}

	@Test
	@SuppressWarnings("unchecked")
	void 화면이_거치는_스크립트는_넣은_방식과_상관없이_담고_공통_스크립트만_뺀다() {
		Map<String, Object> file = new LinkedHashMap<String, Object>();
		file.put("fileId", Long.valueOf(1));
		file.put("id", "F1");
		file.put("path", "web/List.vue");

		List<Map<String, Object>> requests = new ArrayList<Map<String, Object>>();
		requests.add(request("IMPORT", "web/api/order.js"));
		requests.add(request("IMPORT", "web/api/order.js"));
		requests.add(request("SCRIPT_SRC", "web/js/list.js"));
		requests.add(request("SCRIPT_SRC", "web/js/common.js"));
		requests.add(request("URL_RULE", null));

		FeatureDao featureDao = Mockito.mock(FeatureDao.class);
		Mockito.when(featureDao.selectSharedScripts(anyLong(), anyInt())).thenReturn(Arrays.asList("web/js/common.js"));
		Mockito.when(featureDao.selectFilesByPath(anyLong(), anyString())).thenReturn(Arrays.asList(file));
		Mockito.when(featureDao.selectFiles(anyLong(), any())).thenReturn(Arrays.asList(file));
		Mockito.when(featureDao.selectScreenRequests(anyLong(), any())).thenReturn(requests);
		RevisionDao revisionDao = Mockito.mock(RevisionDao.class);
		Mockito.when(revisionDao.selectRevision(anyLong())).thenReturn(new LinkedHashMap<String, Object>());

		FeatureService service = new FeatureService();
		ReflectionTestUtils.setField(service, "featureDao", featureDao);
		ReflectionTestUtils.setField(service, "revisionDao", revisionDao);

		Map<String, Object> feature = service.getFeature(1, Arrays.asList("web/List.vue"));
		List<Map<String, Object>> screens = (List<Map<String, Object>>) feature.get("screens");
		assertEquals(1, screens.size());
		assertEquals(Arrays.asList("web/api/order.js", "web/js/list.js"), screens.get(0).get("scripts"));
	}

	private static Map<String, Object> method(String signature, int lines, boolean callsOther) {
		Map<String, Object> info = new LinkedHashMap<String, Object>();
		info.put("signature", signature);
		info.put("lineStart", Integer.valueOf(10));
		info.put("lineEnd", Integer.valueOf(9 + lines));
		info.put("callsOther", Boolean.valueOf(callsOther));
		return info;
	}

	@Test
	void 짧은_get도_다른_것을_부르면_따라간다() {
		assertTrue(FeatureService.isAccessor(method("getName()", 3, false)));
		assertTrue(FeatureService.isAccessor(method("setName(String)", 1, false)));
		// 조회를 SQL로 넘겨주기만 하는 서비스 메소드
		assertFalse(FeatureService.isAccessor(method("getOrders(String)", 3, true)));
		assertFalse(FeatureService.isAccessor(method("getOrders(String)", 4, false)));
		assertFalse(FeatureService.isAccessor(method("findOrders(String)", 3, false)));
	}

}
