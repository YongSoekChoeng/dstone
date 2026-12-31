package net.dstone.ai.tools.knowledge;

import static org.junit.jupiter.api.Assertions.assertTrue;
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
				if (path.endsWith("/tables/TB_ORDER")) {
					return MAPPER.readTree("{\"table\":\"TB_ORDER\",\"count\":2,\"usage\":[]}");
				}
				if (path.contains("/tables/")) {
					return MAPPER.readTree("{\"count\":0,\"usage\":[]}");
				}
				if (path.endsWith("/graph/node")) {
					return MAPPER.readTree("{\"columns\":[{\"column\":\"ORDER_NO\"},{\"column\":\"ORDER_AMT\"},{\"column\":\"AMT\"}]}");
				}
				if (path.endsWith("/mappers")) {
					return MAPPER.readTree("{\"statements\":[{\"namespace\":\"Order\",\"statementId\":\"updateAmtList\"},{\"namespace\":\"Order\",\"statementId\":\"updateAmt\"}]}");
				}
				if (path.endsWith("/methods")) {
					return MAPPER.readTree("{\"methods\":[{\"methodId\":\"t1\",\"ownerFqn\":\"a.OrderService\"},{\"methodId\":\"zz\",\"ownerFqn\":\"other.OrderService2\"}]}");
				}
				if (path.endsWith("/column-conditions")) {
					return MAPPER.readTree("{\"sql\":[{\"statement\":\"Settle.selectOrders\",\"methodIds\":[\"s2\"],\"path\":\"sql/Settle.xml\",\"line\":12,\"text\":\"AND O.STATUS = '30'\"}],"
						+ "\"java\":[{\"methodId\":\"s1\",\"path\":\"src/b/SettleController.java\",\"line\":4,\"text\":\"String s = o.getStatus();\",\"compares\":false},"
						+ "{\"methodId\":\"other\",\"path\":\"src/z/Other.java\",\"line\":9,\"text\":\"if (x.getStatus() == null)\",\"compares\":true}],\"truncated\":false}");
				}
				if ("TB_ORDER.STATUS".equals(params.get("column"))) {
					return MAPPER.readTree(TABLE_IMPACT);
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
		assertThat(settle).contains("b.SettleDao (src/b/SettleDao.java): selectOrders():5, countOrders():9").contains("T-01이 쓰는 테이블 TB_ORDER을 읽는 곳");
		String order = (String) candidates.get(1).get("brief");
		assertThat(order).contains("POST /order/save.do ← a.OrderController#save(Vo)").contains("web/order.jsp (주문)")
			.doesNotContain("a.OrderService (");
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
	void 메소드가_많아도_줄이지_않고_가까운_것부터_클래스마다_한_줄로_적는다() throws Exception {
		ImpactCandidates candidates = new ImpactCandidates();
		StringBuilder methods = new StringBuilder("{\"methodId\":\"a\",\"method\":\"x.A#a()\",\"path\":\"A.java\",\"lineStart\":1,\"depth\":2,\"confidence\":\"HIGH\"}");
		StringBuilder chain = new StringBuilder("{\"id\":\"a\"}");
		for (int i = 1; i <= 30; i++) {
			methods.append(",{\"methodId\":\"s").append(i).append("\",\"method\":\"x.Service#run").append(i).append("(String)\",\"path\":\"Service.java\",\"lineStart\":")
				.append(i).append(",\"depth\":1,\"confidence\":\"HIGH\"}");
			chain.append(",{\"id\":\"s").append(i).append("\"}");
		}
		methods.append(",{\"methodId\":\"d\",\"method\":\"x.Dao#find()\",\"path\":\"Dao.java\",\"lineStart\":7,\"depth\":0,\"confidence\":\"HIGH\"}");
		String impact = "{\"endpoints\":[{\"path\":\"/a\",\"handler\":\"x.A#a()\",\"methodId\":\"a\",\"depth\":2,\"confidence\":\"HIGH\",\"chain\":[" + chain
			+ ",{\"id\":\"d\"}]}],\"screens\":[],\"methods\":[" + methods + "],\"nodes\":{}}";
		candidates.add("T-01", "T-01 TABLE T", MAPPER.readTree(impact));
		List<ImpactCandidates.Group> groups = candidates.finish(new LinkedHashSet<String>(), 10, 10);
		assertThat(groups).hasSize(1);
		String brief = ImpactCandidates.brief(groups.get(0));
		for (int i = 1; i <= 30; i++) {
			assertThat(brief).contains("run" + i + "(String):" + i);
		}
		assertThat(brief).doesNotContain(" 외 ");
		assertThat(brief.indexOf("x.Dao (Dao.java): find():7")).isPositive().isLessThan(brief.indexOf("x.Service (Service.java): run1(String):1, run2(String):2"));
		assertThat(brief.indexOf("x.Service (Service.java)")).isLessThan(brief.indexOf("x.A (A.java): a():1"));
	}

	@Test
	void 여러_묶음이_거치는_메소드는_공통_메소드_묶음으로_한_번만_판정한다() throws Exception {
		ImpactCandidates candidates = new ImpactCandidates();
		// 진입점 A, B가 모두 x.Service#share를 거쳐 x.Dao#one에 닿는다. x.Dao#two는 진입점 없이 닿았다
		String impact = "{\"endpoints\":["
			+ "{\"path\":\"/a\",\"handler\":\"x.A#a()\",\"methodId\":\"a\",\"depth\":2,\"confidence\":\"HIGH\",\"chain\":[{\"id\":\"a\"},{\"id\":\"s1\"},{\"id\":\"d1\"}]},"
			+ "{\"path\":\"/b\",\"handler\":\"x.B#b()\",\"methodId\":\"b\",\"depth\":2,\"confidence\":\"HIGH\",\"chain\":[{\"id\":\"b\"},{\"id\":\"s1\"},{\"id\":\"d1\"}]}],"
			+ "\"screens\":[],\"methods\":["
			+ "{\"methodId\":\"a\",\"method\":\"x.A#a()\",\"path\":\"A.java\",\"lineStart\":1,\"depth\":2,\"confidence\":\"HIGH\"},"
			+ "{\"methodId\":\"s1\",\"method\":\"x.Service#share()\",\"path\":\"Service.java\",\"lineStart\":5,\"depth\":1,\"confidence\":\"HIGH\"},"
			+ "{\"methodId\":\"d1\",\"method\":\"x.Dao#one()\",\"path\":\"Dao.java\",\"lineStart\":1,\"depth\":0,\"confidence\":\"HIGH\"},"
			+ "{\"methodId\":\"d2\",\"method\":\"x.Dao#two()\",\"path\":\"Dao.java\",\"lineStart\":2,\"depth\":0,\"confidence\":\"HIGH\"},"
			+ "{\"methodId\":\"s2\",\"method\":\"x.Service#other()\",\"path\":\"Service.java\",\"lineStart\":9,\"depth\":1,\"confidence\":\"MEDIUM\"}],\"nodes\":{}}";
		candidates.add("T-01", "T-01 TABLE T", MAPPER.readTree(impact));
		Set<String> none = new LinkedHashSet<String>();
		List<ImpactCandidates.Group> groups = candidates.finish(none, 10, 10);
		Map<String, ImpactCandidates.Group> byKey = new LinkedHashMap<String, ImpactCandidates.Group>();
		for (int i = 0; i < groups.size(); i++) {
			byKey.put(groups.get(i).key, groups.get(i));
		}
		// 공통 메소드는 클래스별 묶음이 되고, 같은 클래스의 진입점 없는 메소드(two, other)도 거기에 합쳐진다
		assertThat(byKey.keySet()).containsExactly("SHARED:x.Dao", "SHARED:x.Service", "ENTRY:x.A", "ENTRY:x.B");
		ImpactCandidates.Group dao = byKey.get("SHARED:x.Dao");
		assertThat(dao.methods).containsExactly("x.Dao#one() (Dao.java:1)", "x.Dao#two() (Dao.java:2)");
		assertThat(byKey.get("SHARED:x.Service").methods).containsExactly("x.Service#share() (Service.java:5)", "x.Service#other() (Service.java:9)");
		String daoBrief = ImpactCandidates.brief(dao);
		assertThat(daoBrief).contains("(공통 메소드 묶음, 거리 0, 신뢰도 HIGH)").contains("- 이 공통 메소드를 거치는 묶음: C-03 A, C-04 B")
			.contains("- 근거 길(가장 가까운 것): x.A#a()");
		// 진입점 묶음엔 자기 메소드만 남고, 공통 메소드 묶음을 가리킨다
		ImpactCandidates.Group a = byKey.get("ENTRY:x.A");
		assertThat(a.methods).containsExactly("x.A#a() (A.java:1)");
		assertThat(a.files).containsExactly("A.java");
		assertThat(ImpactCandidates.brief(a)).contains("- 거치는 공통 메소드(따로 판정하는 묶음): C-02 Service, C-01 Dao");
	}

	@Test
	@SuppressWarnings("unchecked")
	void 변경_대상을_분석_결과에_비추어_검사하고_고칠_글만_낸다() {
		FakeClient client = new FakeClient();
		List<Map<String, Object>> targets = new ArrayList<Map<String, Object>>();
		// 칸 이름이 든 TABLE(알림), 있는 COLUMN, 새로 만드는 칸(테이블이 함께 있음), 있는 SQL, 없는 SQL, 없는 테이블, 있는 메소드·타입, FILE(보지 않음)
		targets.add(target("T-01", "TABLE", "tb_order", "", "미납 회차의 ORDER_AMT를 다시 계산한다(ORDER_AMT_X는 칸 이름이 아님)"));
		targets.add(target("T-02", "COLUMN", "TB_ORDER.ORDER_AMT", "", ""));
		targets.add(target("T-03", "COLUMN", "TB_ORDER.NO_COL", "", ""));
		targets.add(target("T-04", "STATEMENT", "Order.updateAmt", "", ""));
		targets.add(target("T-05", "STATEMENT", "Order.updateAm", "", ""));
		targets.add(target("T-06", "TABLE", "TB_NONE", "", ""));
		targets.add(target("T-07", "METHOD", "a.OrderService#save", "", ""));
		targets.add(target("T-08", "TYPE", "a.OrderService", "", ""));
		targets.add(target("T-09", "FILE", "", "/src/new.jsp", ""));

		Map<String, Object> result = this.tool(client).knowledgeCheckTargets("myApp", targets, Integer.valueOf(7));

		assertThat(result.get("success")).isEqualTo(Boolean.TRUE);
		assertThat(result.get("ok")).isEqualTo(Boolean.FALSE);
		// step의 routes로 바로 길을 나눌 수 있게 route도 준다(sm-workflow 3.9.0)
		assertThat(result.get("route")).isEqualTo("problem");
		assertThat(result.get("rows")).isEqualTo(Integer.valueOf(8));
		List<String> problems = (List<String>) result.get("problems");
		// 줄 수 초과는 고칠 목록에 넣지 않고 사람에게 보일 notice에만 적는다(어느 줄을 뺄지는 기계가 정할 수 없다)
		assertThat(problems).hasSize(2);
		assertThat(problems.get(0)).startsWith("T-05 STATEMENT Order.updateAm: 분석 결과에 이 SQL이 없습니다");
		assertThat(problems.get(1)).startsWith("T-06 TABLE TB_NONE: 분석 결과에 이 테이블을 쓰는 SQL이 없습니다");
		assertThat(result.get("overLimit")).isEqualTo(Boolean.TRUE);
		assertThat((String) result.get("notice")).startsWith("변경 대상이 8줄입니다(FILE 제외, 상한 7줄).");
		// 낱말로 들어 있는 칸만 알린다(ORDER_AMT_X 안의 ORDER_AMT, AMT는 낱말이 아님)
		List<String> hints = (List<String>) result.get("hints");
		assertThat(hints).containsExactly("T-01 TABLE tb_order: '바뀌는 것'에 칸 이름(ORDER_AMT)이 있습니다. 새 칸이 생기거나 칸이 없어지는 것이 아니면 COLUMN TB_ORDER.ORDER_AMT(칸마다 한 줄)으로 적으세요.");
		assertThat((String) result.get("feedback")).startsWith("'## 변경 대상' 표에서 고칠 것:\n- T-05").doesNotContain("상한")
			.contains("'## 변경 대상' 표에서 다시 볼 것(맞다고 보면 그대로 두어도 됩니다):\n- T-01");
	}

	@Test
	void 새로_만드는_칸은_그_테이블이_함께_적혀_있으면_문제로_세지_않는다() {
		List<Map<String, Object>> targets = new ArrayList<Map<String, Object>>();
		targets.add(target("T-01", "TABLE", "tb_order", "", "새 칸이 생긴다"));
		targets.add(target("T-02", "COLUMN", "TB_ORDER.NO_COL", "", "새 칸"));
		Map<String, Object> result = this.tool(new FakeClient()).knowledgeCheckTargets("myApp", targets, null);
		assertThat(result.get("route")).isEqualTo("ok");
		// 테이블이 함께 적혀 있지 않으면 이름을 잘못 적은 것일 수 있다
		result = this.tool(new FakeClient()).knowledgeCheckTargets("myApp", targets.subList(1, 2), null);
		assertThat(result.get("problems").toString()).contains("T-02 COLUMN TB_ORDER.NO_COL: 분석 결과의 SQL에 칸 NO_COL이 나오지 않습니다");
	}

	@Test
	@SuppressWarnings("unchecked")
	void 같은_대상이_두_줄이면_합치라고_고칠_것에_적는다() {
		// 실제로 있었던 모양(2026-12-17): 같은 SQL에 '제외'(T-02)와 '포함'(T-04) 두 줄. FILE은 고칠 파일로 가린다(경로 구분자·대소문자 무시)
		List<Map<String, Object>> targets = new ArrayList<Map<String, Object>>();
		targets.add(target("T-01", "COLUMN", "TB_ORDER.AMT", "", "금액을 다시 계산"));
		targets.add(target("T-02", "STATEMENT", "Order.updateAmt", "", "정지 계약을 뺀다"));
		targets.add(target("T-03", "FILE", "", "src/web/order.jsp", "표시 칸을 더한다"));
		targets.add(target("T-04", "STATEMENT", "Order.updateAmt", "", "정지 계약도 넣는다"));
		targets.add(target("T-05", "FILE", "-", "src\\web\\order.jsp", "버튼을 더한다"));
		Map<String, Object> result = this.tool(new FakeClient()).knowledgeCheckTargets("myApp", targets, null);
		assertThat(result.get("ok")).isEqualTo(Boolean.FALSE);
		List<String> problems = (List<String>) result.get("problems");
		assertThat(problems).hasSize(2);
		assertThat(problems.get(0)).startsWith("T-02, T-04 STATEMENT Order.updateAmt: 같은 대상이 2줄에 있습니다. 한 줄로 합치고");
		assertThat(problems.get(1)).startsWith("T-03, T-05 FILE src/web/order.jsp: 같은 대상이 2줄에 있습니다.");
		assertThat((String) result.get("feedback")).contains("어느 쪽인지 정할 수 없으면 임시안을 적고 '결정 필요 사항'에 올리세요");
	}

	@Test
	@SuppressWarnings("unchecked")
	void 없는_테이블과_메소드는_새로_만드는_것이면_어떻게_적을지_알린다() {
		// 영향도 Agent의 규칙과 같은 말: 새 테이블은 이 표에 적지 않고, 기존 파일에 더하는 새 메소드는 그 파일을 FILE로 적는다
		List<Map<String, Object>> targets = new ArrayList<Map<String, Object>>();
		targets.add(target("T-01", "TABLE", "TB_NEW", "", ""));
		targets.add(target("T-02", "METHOD", "z.PaymentService#release", "", ""));
		Map<String, Object> result = this.tool(new FakeClient()).knowledgeCheckTargets("myApp", targets, null);
		List<String> problems = (List<String>) result.get("problems");
		assertThat(problems).hasSize(2);
		assertThat(problems.get(0)).endsWith("새로 만드는 테이블이면 이 표에서 빼세요(새로 만드는 것은 '## 구분' 표의 신규로 다룹니다).");
		assertThat(problems.get(1)).endsWith("기존 파일에 새로 만드는 메소드면 그 파일을 FILE로 적으세요.");
	}

	@Test
	void 걸린_것이_없으면_ok이고_고칠_글은_비어_있다() {
		List<Map<String, Object>> targets = new ArrayList<Map<String, Object>>();
		targets.add(target("T-01", "COLUMN", "TB_ORDER.AMT", "", "금액을 다시 계산"));
		targets.add(target("T-02", "TABLE", "TB_ORDER", "", "새 칸을 더한다"));
		Map<String, Object> result = this.tool(new FakeClient()).knowledgeCheckTargets("myApp", targets, null);
		assertThat(result.get("ok")).isEqualTo(Boolean.TRUE);
		assertThat(result.get("route")).isEqualTo("ok");
		assertThat(result.get("feedback")).isEqualTo("");
		assertThat(result.get("notice")).isEqualTo("");
	}

	@Test
	void 줄_수만_넘으면_고칠_것은_없고_사람에게_알린다() {
		List<Map<String, Object>> targets = new ArrayList<Map<String, Object>>();
		targets.add(target("T-01", "COLUMN", "TB_ORDER.AMT", "", "금액을 다시 계산"));
		targets.add(target("T-02", "TABLE", "TB_ORDER", "", "새 칸을 더한다"));
		Map<String, Object> result = this.tool(new FakeClient()).knowledgeCheckTargets("myApp", targets, Integer.valueOf(1));
		assertThat(result.get("ok")).isEqualTo(Boolean.TRUE);
		assertThat(result.get("feedback")).isEqualTo("");
		assertThat(result.get("overLimit")).isEqualTo(Boolean.TRUE);
		assertThat((String) result.get("notice")).startsWith("변경 대상이 2줄입니다(FILE 제외, 상한 1줄).");
	}

	@Test
	@SuppressWarnings("unchecked")
	void 바뀌는_칸을_고정값과_견주는_줄을_후보에_적는다() throws Exception {
		List<Map<String, Object>> targets = new ArrayList<Map<String, Object>>();
		targets.add(target("T-01", "COLUMN", "TB_ORDER.STATUS", "", "새 코드값 '40' 추가"));
		Map<String, Object> result = this.tool(new FakeClient()).knowledgeImpactAll("app", targets, this.dir.resolve("c.md").toString(), null, null, null, null);
		StringBuilder all = new StringBuilder();
		List<Map<String, Object>> candidates = (List<Map<String, Object>>) result.get("candidates");
		for (int i = 0; i < candidates.size(); i++) {
			all.append(candidates.get(i).get("brief"));
		}
		assertTrue(all.indexOf("- 바뀌는 칸의 값에 따라 동작이 갈리는 곳:\n  - Settle.xml:12 `AND O.STATUS = '30'` (sql/Settle.xml) ← T-01 COLUMN TB_ORDER.STATUS") > 0, all.toString());
		assertTrue(all.indexOf("SettleController.java:4 `String s = o.getStatus();`") > 0, all.toString());
		// 영향도에 나오지 않은 메소드의 줄은 이름만 같은 다른 값이다
		assertTrue(all.indexOf("Other.java") < 0, all.toString());
	}

}
