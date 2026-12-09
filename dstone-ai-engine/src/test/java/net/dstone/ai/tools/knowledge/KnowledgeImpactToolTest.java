package net.dstone.ai.tools.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.common.exception.KnowledgeCallException;
import net.dstone.ai.common.knowledge.KnowledgeClient;
import net.dstone.ai.tools.file.FileTool;

/**
 * <pre>
 * 변경 대상마다 영향도를 모아 후보 묶음으로 만드는 knowledgeImpactAll을 dstone-knowledge 없이 봅니다.
 * 서버 응답은 GET /api/revisions/{리비전}/impact 모양을 줄여 손으로 적었습니다.
 * </pre>
 */
public class KnowledgeImpactToolTest {

	@TempDir
	Path dir;

	private static final ObjectMapper MAPPER = new ObjectMapper();

	/** 메소드 save(대상)를 진입점 /order/save.do 가 부르고, save는 TB_ORDER에 쓴다 */
	private static final String METHOD_IMPACT = "{"
		+ "\"summary\":{\"endpoints\":1,\"screens\":1,\"methods\":2},"
		+ "\"endpoints\":[{\"endpointType\":\"HTTP\",\"httpMethod\":\"POST\",\"path\":\"/order/save.do\",\"handler\":\"a.OrderController#save(Vo)\","
		+ "\"methodId\":\"m1\",\"depth\":1,\"confidence\":\"HIGH\",\"chain\":[{\"id\":\"m1\",\"evidence\":{\"path\":\"src/a/OrderController.java\",\"line\":10}},{\"id\":\"t1\"}]}],"
		+ "\"screens\":[{\"path\":\"web/order.jsp\",\"screenName\":\"주문\",\"depth\":2,\"confidence\":\"HIGH\",\"chain\":[{\"id\":\"F1\",\"evidence\":{\"path\":\"web/order.jsp\",\"line\":5}},{\"id\":\"m1\"},{\"id\":\"t1\"}]}],"
		+ "\"methods\":[{\"methodId\":\"t1\",\"method\":\"a.OrderService#save(Vo)\",\"path\":\"src/a/OrderService.java\",\"lineStart\":20,\"depth\":0,\"confidence\":\"HIGH\"},"
		+ "{\"methodId\":\"m1\",\"method\":\"a.OrderController#save(Vo)\",\"path\":\"src/a/OrderController.java\",\"lineStart\":9,\"depth\":1,\"confidence\":\"HIGH\"}],"
		+ "\"touches\":[{\"table\":\"TB_ORDER\",\"reads\":[],\"writes\":[\"Order.insert\"],\"unsure\":[]}],"
		+ "\"gaps\":{\"missedCallers\":{\"count\":1,\"samples\":[{\"path\":\"src/a/Reflect.java\",\"line\":3,\"name\":\"save\"}]}},"
		+ "\"nodes\":{\"m1\":{\"kind\":\"METHOD\",\"name\":\"a.OrderController#save(Vo)\"},\"t1\":{\"kind\":\"METHOD\",\"name\":\"a.OrderService#save(Vo)\"}}}";

	/** TB_ORDER를 읽는 곳: 정산 진입점(HIGH), 그 DAO의 다른 메소드, 배치 클래스(LOW) */
	private static final String TABLE_IMPACT = "{"
		+ "\"summary\":{\"endpoints\":1,\"screens\":0,\"methods\":4},"
		+ "\"endpoints\":[{\"endpointType\":\"HTTP\",\"httpMethod\":\"GET\",\"path\":\"/settle/list.do\",\"handler\":\"b.SettleController#list()\","
		+ "\"methodId\":\"s1\",\"depth\":2,\"confidence\":\"HIGH\",\"chain\":[{\"id\":\"s1\"},{\"id\":\"s2\"}]}],"
		+ "\"screens\":[],"
		+ "\"methods\":[{\"methodId\":\"s2\",\"method\":\"b.SettleDao#selectOrders()\",\"path\":\"src/b/SettleDao.java\",\"lineStart\":5,\"depth\":0,\"confidence\":\"HIGH\"},"
		+ "{\"methodId\":\"s3\",\"method\":\"b.SettleDao#countOrders()\",\"path\":\"src/b/SettleDao.java\",\"lineStart\":9,\"depth\":0,\"confidence\":\"HIGH\"},"
		+ "{\"methodId\":\"s1\",\"method\":\"b.SettleController#list()\",\"path\":\"src/b/SettleController.java\",\"lineStart\":3,\"depth\":2,\"confidence\":\"HIGH\"},"
		+ "{\"methodId\":\"x1\",\"method\":\"c.NightBatch#run()\",\"path\":\"src/c/NightBatch.java\",\"lineStart\":7,\"depth\":1,\"confidence\":\"LOW\"}],"
		+ "\"touches\":[],\"gaps\":{},\"nodes\":{}}";

	/** 정해 둔 답을 돌려주는 가짜 클라이언트. 부른 주소를 적어 둔다 */
	static class FakeClient extends KnowledgeClient {
		final List<String> calls = new ArrayList<String>();

		@Override
		public long latestRevision(String projectId) {
			return 7L;
		}

		@Override
		public JsonNode get(String path, Map<String, String> params) throws KnowledgeCallException {
			this.calls.add(path + " " + params);
			try {
				if (path.endsWith("/methods")) {
					return MAPPER.readTree("{\"methods\":[{\"methodId\":\"t1\",\"ownerFqn\":\"a.OrderService\"},{\"methodId\":\"zz\",\"ownerFqn\":\"other.OrderService2\"}]}");
				}
				if (params.containsKey("methodId")) {
					return MAPPER.readTree(METHOD_IMPACT);
				}
				if ("TB_ORDER".equals(params.get("table"))) {
					return MAPPER.readTree(TABLE_IMPACT);
				}
			} catch (Exception e) {
				throw new KnowledgeCallException("실패: " + e.getMessage());
			}
			throw new KnowledgeCallException("실패: 분석 결과에 없습니다");
		}
	}

	private KnowledgeImpactTool tool(FakeClient client) {
		FileTool fileTool = new FileTool();
		ReflectionTestUtils.setField(fileTool, "environment", new MockEnvironment());
		KnowledgeImpactTool tool = new KnowledgeImpactTool();
		ReflectionTestUtils.setField(tool, "knowledgeClient", client);
		ReflectionTestUtils.setField(tool, "fileTool", fileTool);
		return tool;
	}

	private static Map<String, Object> target(String id, String kind, String target, String file, String change) {
		Map<String, Object> map = new LinkedHashMap<String, Object>();
		map.put("id", id);
		map.put("kind", kind);
		map.put("target", target);
		map.put("file", file);
		map.put("change", change);
		return map;
	}

	@Test
	@SuppressWarnings("unchecked")
	void 메소드_위와_쓰는_테이블을_읽는_곳까지_모아_묶는다() throws Exception {
		FakeClient client = new FakeClient();
		List<Map<String, Object>> targets = new ArrayList<Map<String, Object>>();
		targets.add(target("T-01", "METHOD", "a.OrderService#save", "/src/app/src/a/OrderService.java", "증액도 남은 회차에 반영"));
		targets.add(target("T-02", "FILE", "", "/src/app/web/new.jsp", "새 화면"));
		Path out = this.dir.resolve("02-3.impact-candidates.md");

		Map<String, Object> result = this.tool(client).knowledgeImpactAll("myApp", targets, out.toString(), null, null, null, null);

		assertThat(result.get("success")).isEqualTo(Boolean.TRUE);
		// 메소드는 클래스#이름으로 찾되, 이름 끝만 같은 다른 클래스는 빼고, 그 메소드가 쓰는 테이블을 READ로 따라간다
		assertThat(client.calls.toString()).contains("{owner=a.OrderService, name=save, size=200}").contains("{methodId=t1}")
			.contains("{table=TB_ORDER, access=READ}").doesNotContain("methodId=zz");
		List<Map<String, Object>> candidates = (List<Map<String, Object>>) result.get("candidates");
		List<String> titles = new ArrayList<String>();
		for (int i = 0; i < candidates.size(); i++) {
			titles.add(candidates.get(i).get("id") + " " + candidates.get(i).get("title"));
		}
		// 정산 DAO(거리 0)는 정산 진입점 묶음에 합쳐져 그 묶음이 맨 앞. 그다음 주문 진입점(1, HIGH) → 배치(1, LOW)
		assertThat(titles).containsExactly("C-01 SettleController", "C-02 OrderController", "C-03 NightBatch");
		String settle = (String) candidates.get(0).get("brief");
		assertThat(settle).contains("b.SettleDao#countOrders() (src/b/SettleDao.java:9)").contains("T-01이 쓰는 테이블 TB_ORDER을 읽는 곳");
		String order = (String) candidates.get(1).get("brief");
		assertThat(order).contains("POST /order/save.do ← a.OrderController#save(Vo)").contains("web/order.jsp (주문)")
			.doesNotContain("a.OrderService#save(Vo) (");
		assertThat(result.get("gaps")).isEqualTo(Integer.valueOf(1));
		assertThat((String) result.get("changeText")).contains("- T-01 METHOD a.OrderService#save: 증액도 남은 회차에 반영 (/src/app/src/a/OrderService.java)");

		String md = Files.readString(out, StandardCharsets.UTF_8);
		assertThat(md).contains("## 판정할 후보").contains("### C-01 SettleController").contains("src/a/Reflect.java:3 save")
			.contains("| T-02 | FILE |  | 고칠 파일(영향도는 보지 않음) |");
	}

	@Test
	@SuppressWarnings("unchecked")
	void 상한을_넘은_묶음과_이미_고칠_파일만_있는_묶음은_판정하지_않는다() {
		FakeClient client = new FakeClient();
		List<Map<String, Object>> targets = new ArrayList<Map<String, Object>>();
		targets.add(target("T-01", "TABLE", "TB_ORDER", "", ""));
		// 정산 진입점의 파일을 모두 이미 고친다고 적었다
		targets.add(target("T-02", "FILE", "", "D:\\app\\src\\b\\SettleController.java", ""));
		targets.add(target("T-03", "FILE", "", "/app/src/b/SettleDao.java", ""));

		Map<String, Object> result = this.tool(client).knowledgeImpactAll("myApp", targets, this.dir.resolve("c.md").toString(), Boolean.FALSE, Integer.valueOf(5), Integer.valueOf(0), null);

		List<Map<String, Object>> candidates = (List<Map<String, Object>>) result.get("candidates");
		// LOW 상한 0이라 배치는 미판정, 정산은 이미 변경 대상
		assertThat(candidates).isEmpty();
		assertThat(result.get("alreadyChanging")).isEqualTo(Integer.valueOf(1));
		assertThat(result.get("unjudged")).isEqualTo(Integer.valueOf(1));
		assertThat(result.get("unjudgedLow")).isEqualTo(Integer.valueOf(1));
		assertThat((String) result.get("summary")).contains("판정 0, 미판정 1(LOW 1), 이미 변경 대상 1");
	}

	@Test
	void 공통_클래스는_여러_진입점_묶음에_합치지_않는다() throws Exception {
		ImpactCandidates candidates = new ImpactCandidates();
		String impact = "{\"endpoints\":["
			+ "{\"path\":\"/a\",\"handler\":\"x.A#a()\",\"methodId\":\"a\",\"depth\":1,\"confidence\":\"HIGH\",\"chain\":[{\"id\":\"a\"},{\"id\":\"d1\"}]},"
			+ "{\"path\":\"/b\",\"handler\":\"x.B#b()\",\"methodId\":\"b\",\"depth\":1,\"confidence\":\"HIGH\",\"chain\":[{\"id\":\"b\"},{\"id\":\"d1\"}]}],"
			+ "\"screens\":[],\"methods\":["
			+ "{\"methodId\":\"d1\",\"method\":\"x.Dao#one()\",\"path\":\"Dao.java\",\"lineStart\":1,\"depth\":0,\"confidence\":\"HIGH\"},"
			+ "{\"methodId\":\"d2\",\"method\":\"x.Dao#two()\",\"path\":\"Dao.java\",\"lineStart\":2,\"depth\":0,\"confidence\":\"HIGH\"}],\"nodes\":{}}";
		candidates.add("T-01", "T-01 TABLE T", MAPPER.readTree(impact));
		Set<String> none = new LinkedHashSet<String>();
		List<ImpactCandidates.Group> groups = candidates.finish(none, 10, 10);
		List<String> keys = new ArrayList<String>();
		for (int i = 0; i < groups.size(); i++) {
			keys.add(groups.get(i).key);
		}
		assertThat(keys).containsExactly("CLASS:x.Dao", "ENTRY:x.A", "ENTRY:x.B");
	}
}
