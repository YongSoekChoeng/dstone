package net.dstone.ai.workflow.sm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.dstone.ai.common.consts.WorkFlowExecutionStatus;
import net.dstone.ai.support.ScriptedChatModel;
import net.dstone.ai.support.WorkflowStepper;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * sm-workflow의 영향 후보 구간(step222, 98~104, 133, 140~145, 99~103, 165~168, 226, 158, 227)을 LLM 없이 확인합니다.
 * - 영향도 원본의 변경 대상을 행 목록으로 읽는다(step222, 98).
 * - 후보마다 판정 Agent를 부르고, 판정을 끝내지 못한 후보는 '판정 못 함'으로 문서와 승인 요약에 남긴다(step100~103).
 * - 후보를 모으지 못했으면 지난 판정이 남지 않는다.
 * - 시나리오를 관점마다 따라가 보고, 사람이 정할 것은 결정 필요 사항에 한 번만 올리고, 계획에 빠진 행동은 fix로 더한다(step133, 223, 146, 147, 140~145).
 * - 계획은 변경 대상 표와 구분 표의 신규·재사용·연결 줄 둘이다. 새로 만들기로 한 행동은 '그대로 되나'로 보내지 않는다(step146, 147).
 * step99(knowledgeImpactAll)는 dstone-knowledge를 불러야 해서 여기서는 그 결과를 state에 직접 넣습니다(Tool 자체는 KnowledgeImpactToolTest).
 * </pre>
 */
public class SmImpactJudgeTest extends WorkflowTestBase {

	private static final String WORKFLOW_ID = "sm-workflow";

	private static final String NOW = "20261209-1000";

	@TempDir
	Path workDir;

	private static Map<String, Object> candidate(String id, String title, String confidence) {
		Map<String, Object> map = new LinkedHashMap<String, Object>();
		map.put("id", id);
		map.put("title", title);
		map.put("confidence", confidence);
		map.put("brief", "### " + id + " " + title + "\n- 닿은 길: T-01 TABLE TB_ORDER\n");
		return map;
	}

	/** 후보마다 세 번 판정하므로 같은 답을 세 번 넣는다 */
	private void answerThrice(String mark, String answer) {
		this.chatModel.answerWhen(mark, answer, answer, answer);
	}

	private WorkflowStepper flow() {
		Map<String, Object> revision = new LinkedHashMap<String, Object>();
		revision.put("sourceRoot", this.workDir.resolve("source").toString().replace("\\", "/"));
		WorkflowStepper flow = this.stepper(WORKFLOW_ID, this.workDir.toString().replace("\\", "/"));
		flow.put("now", NOW).put("projectId", "myApp").put("projectRevision", revision);
		return flow;
	}

	@Test
	void 변경_대상_표를_읽고_후보마다_판정해_문서와_승인_요약을_만든다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		Path folder = this.workDir.resolve(NOW);
		Files.createDirectories(folder);
		Map<String, Object> impact = SmImpactSample.empty();
		impact.put("targets", List.of(SmImpactSample.target("T-01", "TABLE", "TB_ORDER", "", "금액을 두 칸으로 나눈다", "B-01"),
			SmImpactSample.target("T-02", "METHOD", "a.OrderService#save", "a/OrderService.java", "증액도 나눈다", "B-02", "B-03")));
		Files.writeString(folder.resolve("02.impact.json"), SmImpactSample.json(impact), StandardCharsets.UTF_8);

		WorkflowStepper flow = this.flow();
		flow.put("impactData", impact);
		flow.jumpTo("step222");
		flow.step("step222").step("step98");
		List<?> targets = (List<?>) flow.state("impactTargets");
		assertThat(targets).hasSize(2);
		assertThat(targets.get(0)).isEqualTo(Map.of("id", "T-01", "kind", "TABLE", "target", "TB_ORDER", "file", "", "behavior", "B-01", "change", "금액을 두 칸으로 나눈다"));
		assertThat(((Map<?, ?>) targets.get(1)).get("behavior")).isEqualTo("B-02, B-03");

		// step99의 결과를 대신 넣는다
		List<Object> candidates = new ArrayList<Object>();
		candidates.add(candidate("C-01", "SettleController", "HIGH"));
		candidates.add(candidate("C-02", "OrderController", "MEDIUM"));
		candidates.add(candidate("C-03", "NightBatch", "LOW"));
		Map<String, Object> collected = new LinkedHashMap<String, Object>();
		collected.put("success", Boolean.TRUE);
		collected.put("candidates", candidates);
		collected.put("changeText", "- T-01 TABLE TB_ORDER: 금액을 두 칸으로 나눈다");
		collected.put("summary", "영향 후보 3묶음: 판정 3, 미판정 0, 이미 변경 대상 0, 분석이 잇지 못했을 수 있는 곳 0건");
		flow.put("impactCandidates", collected);
		this.answerThrice("### C-01 SettleController", "{\"id\":\"C-01\",\"verdict\":\"수정 필요\",\"linkConfirmed\":\"확인 안 함\","
			+ "\"reason\":\"금액 합계를 한 칸으로 읽는다\",\"evidence\":\"src/b/SettleDao.java:5\",\"detail\":\"SettleDao#selectOrders가 금액 칸을 읽는다\",\"change\":\"SettleDao#selectOrders 합계를 두 칸의 합으로\"}");
		this.answerThrice("### C-02 OrderController", "{\"id\":\"C-02\",\"verdict\":\"회귀만\",\"linkConfirmed\":\"확인 안 함\","
			+ "\"reason\":\"결과를 넘기기만 한다\",\"evidence\":\"src/a/OrderController.java:9\"}");
		// C-03은 세 번의 판정이 저마다 두 번 모두 스키마에 맞지 않는 답이라 판정을 끝내지 못한다
		this.chatModel.answerWhen("### C-03 NightBatch", "모르겠습니다", "모르겠습니다", "모르겠습니다", "모르겠습니다", "모르겠습니다", "모르겠습니다");

		flow.jumpTo("step165");
		flow.step("step165").step("step100").step("step166").step("step101").step("step167").step("step168").step("step226").step("step158").step("step227").step("step102").step("step103");

		assertThat(flow.currentStepId()).isEqualTo("step09");
		List<?> mustChange = (List<?>) flow.state("impactMustChange");
		assertThat(mustChange).hasSize(1);
		assertThat(((Map<?, ?>) ((Map<?, ?>) mustChange.get(0)).get("item")).get("id")).isEqualTo("C-01");
		String doc = Files.readString(folder.resolve("02-4.impact-judgement.md"), StandardCharsets.UTF_8);
		assertThat(doc).contains("| C-01 | SettleController | HIGH | 수정 필요 | 금액 합계를 한 칸으로 읽는다 | SettleDao#selectOrders 합계를 두 칸의 합으로 | src/b/SettleDao.java:5 |")
			.contains("| C-02 | OrderController | MEDIUM | 회귀만 |")
			.contains("| C-03 | NightBatch | LOW | 판정 못 함 |")
			.contains("- T-01 TABLE TB_ORDER: 금액을 두 칸으로 나눈다")
			.contains("판정 결과: 수정 필요 1건, 사람이 정함 0건, 회귀만 1건, 무관 0건, 판정 못 함 1건");
		// 상세 칸이 있는 후보만 표 아래 '판정 상세'에 그린다(없는 옛 답도 표는 그대로 그려진다)
		String detail = doc.substring(doc.indexOf("## 판정 상세"));
		assertThat(detail).contains("- C-01 SettleController: SettleDao#selectOrders가 금액 칸을 읽는다").doesNotContain("C-02").doesNotContain("C-03");
		assertThat(flow.state("impactJudgementText")).isEqualTo(doc);
		String digest = (String) flow.state("impactDigest");
		assertThat(digest).contains("영향 후보 3묶음").contains("C-01 SettleController 수정 필요: SettleDao#selectOrders 합계를 두 칸의 합으로")
			.contains("C-03 NightBatch 판정 못 함").doesNotContain("C-02");

		flow.step("step09");
		assertThat(flow.status()).isEqualTo(WorkFlowExecutionStatus.WAITING_APPROVAL);
	}

	/** 후보마다 세 번 판정해 앞선 판정 하나로 모으고, 낸 질문은 같은 곳마다 한 항목으로 결정 필요 사항에 올린다. 답한 질문은 다시 열지 않는다 */
	@Test
	void 세_번_판정한_결과를_모으고_사람이_정할_것은_결정_필요_사항에_한_번만_올린다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		Path folder = this.workDir.resolve(NOW);
		Files.createDirectories(folder);
		Path impact = folder.resolve("02.impact.md");
		Path original = folder.resolve("02.impact.json");
		Files.writeString(original, SmImpactSample.json(SmImpactSample.empty()), StandardCharsets.UTF_8);
		String regression = "{\"id\":\"C-01\",\"verdict\":\"회귀만\",\"linkConfirmed\":\"확인 안 함\",\"reason\":\"그대로다\",\"evidence\":\"a.java:1\"}";
		String human = "{\"id\":\"C-01\",\"verdict\":\"사람이 정함\",\"linkConfirmed\":\"확인 안 함\",\"reason\":\"새 값이 빠진다\",\"evidence\":\"a.java:1\","
			+ "\"questions\":[{\"at\":\"Order.java:61\",\"question\":\"보류 주문도 취소할 수 있나요? (a) 예 (b) 아니요\"}]}";
		String humanTwo = "{\"id\":\"C-01\",\"verdict\":\"사람이 정함\",\"linkConfirmed\":\"확인 안 함\",\"reason\":\"새 값이 빠진다\",\"evidence\":\"a.java:1\","
			+ "\"questions\":[{\"at\":\"Order.java:61\",\"question\":\"보류 중인 주문을 취소하게 할까요?\"},{\"at\":\"Order.xml:9\",\"question\":\"보류 주문도 건수에 넣나요?\"}]}";
		Map<String, Object> collected = new LinkedHashMap<String, Object>();
		collected.put("success", Boolean.TRUE);
		collected.put("candidates", List.of(candidate("C-01", "OrderController", "MEDIUM")));
		collected.put("changeText", "- T-01 COLUMN TB_ORDER.STATUS: 보류 추가");
		collected.put("summary", "영향 후보 1묶음");

		WorkflowStepper flow = this.flow();
		flow.put("impactCandidates", collected);
		this.chatModel.answerWhen("### C-01 OrderController", regression, human, humanTwo);
		flow.jumpTo("step165");
		flow.step("step165").step("step100").step("step166").step("step101").step("step167").step("step168").step("step226").step("step158").step("step227").step("step102").step("step103");

		assertThat(((List<?>) flow.state("impactJudgeVotes"))).hasSize(3);
		assertThat(((List<?>) flow.state("impactJudgeRecords"))).hasSize(1);
		assertThat((String) flow.state("impactJudgementText")).contains("| C-01 | OrderController | MEDIUM | 사람이 정함 |");
		String text = Files.readString(impact, StandardCharsets.UTF_8);
		assertThat(text.split("영향 후보 확인 — Order.java:61", -1)).hasSize(2);
		assertThat(text).contains("영향 후보 확인 — Order.xml:9 — 보류 주문도 건수에 넣나요?");

		// 사람이 답한 뒤 다시 돌아도 같은 곳의 질문은 새로 열리지 않는다
		Map<String, Object> data = flow.stateMap("impactData");
		for (Object one : (List<?>) data.get("decisions")) {
			Map<String, Object> decision = asMap(one);
			if (String.valueOf(decision.get("text")).contains("Order.java:61")) {
				decision.put("closedBy", "(b) 아니요");
			}
		}
		Files.writeString(original, SmImpactSample.json(data), StandardCharsets.UTF_8);
		this.chatModel.answerWhen("### C-01 OrderController", human, human, human);
		flow.jumpTo("step165");
		flow.step("step165").step("step100").step("step166").step("step101").step("step167").step("step168").step("step226").step("step158").step("step227");
		String again = Files.readString(impact, StandardCharsets.UTF_8);
		String open = again.substring(again.indexOf("## 결정 필요 사항")).split("\n## ", -1)[0];
		assertThat(open).doesNotContain("Order.java:61").contains("Order.xml:9");
		assertThat(again).contains("(b) 아니요");
	}

	@Test
	void 후보를_모으지_못하면_지난_판정이_남지_않는다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		Files.createDirectories(this.workDir.resolve(NOW));
		WorkflowStepper flow = this.flow();
		// 지난 바퀴의 판정 기록이 남아 있는 상태에서, 이번에는 후보를 모으지 못했다
		Map<String, Object> stale = new LinkedHashMap<String, Object>();
		stale.put("item", candidate("C-09", "Old", "HIGH"));
		stale.put("result", Map.of("id", "C-09", "verdict", "수정 필요", "change", "지난 것"));
		stale.put("success", Boolean.TRUE);
		flow.put("impactJudgeRecords", List.of(stale));
		flow.put("impactCandidates", Map.of("success", Boolean.FALSE, "message", "실패: 분석이 끝난 리비전이 없는 프로젝트입니다: myApp"));
		flow.put("impactCandidatesError", "실패: 분석이 끝난 리비전이 없는 프로젝트입니다: myApp");

		flow.jumpTo("step165");
		flow.step("step165").step("step100").step("step166").step("step101").step("step167").step("step168").step("step226").step("step158").step("step227").step("step102").step("step103");

		assertThat(flow.currentStepId()).isEqualTo("step09");
		assertThat((List<?>) flow.state("impactMustChange")).isEmpty();
		String doc = (String) flow.state("impactJudgementText");
		assertThat(doc).contains("영향 후보를 모으지 못했습니다: 실패: 분석이 끝난 리비전이 없는 프로젝트입니다").contains("판정한 후보 없음").doesNotContain("C-09");
		assertThat((String) flow.state("impactDigest")).doesNotContain("C-09");
	}

	@Test
	void 원본의_모양이_틀리면_이유를_붙여_한_번_고치게_한다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		Path folder = this.workDir.resolve(NOW);
		Files.createDirectories(folder);
		Path original = folder.resolve("02.impact.json");
		Map<String, Object> impact = SmImpactSample.empty();
		impact.put("targets", List.of(SmImpactSample.map("id", "T-01", "kind", "COLUMN", "file", "", "behaviors", List.of("B-01"), "change", "다시 계산한다")));
		Files.writeString(original, SmImpactSample.json(impact), StandardCharsets.UTF_8);
		this.chatModel.answerToolCalls("recordItem", "{\"filePath\": \"" + original.toString().replace("\\", "/")
			+ "\", \"list\": \"targets\", \"merge\": true, \"item\": {\"id\": \"T-01\", \"target\": \"TB_ORDER.ORDER_AMT\"}}");
		this.chatModel.answer("target 칸을 채웠습니다.");

		WorkflowStepper flow = this.flow();
		flow.jumpTo("step219");
		flow.step("step219");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("/targets/0").contains("target");
		assertThat(flow.currentStepId()).isEqualTo("step220");
		assertThat(flow.stateMap("impactCheck").get("route")).isEqualTo("ok");
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> asMap(Object value) {
		return (Map<String, Object>) value;
	}

	private static Map<String, Object> behavior(String id, String kind, String then) {
		Map<String, Object> map = new LinkedHashMap<String, Object>();
		map.put("id", id);
		map.put("kind", kind);
		map.put("then", then);
		return map;
	}

	/** 관점 하나를 걷는 Agent의 답 하나(results 한 줄)를 만듭니다. */
	private static String walked(String lens, String target, String verdict, String line) {
		return "{\"lens\":\"" + lens + "\",\"target\":\"" + target + "\",\"verdict\":\"" + verdict + "\",\"evidence\":\"A.java:1\",\"line\":\"" + line + "\"}";
	}

	/** 프롬프트에서 관점 id와 행동으로 호출을 가려 냅니다. */
	private static String call(String lens, String behaviorId) {
		return "\"lens\":\"" + lens + "\"" + (behaviorId == null ? "" : ",\"behavior\":{\"id\":\"" + behaviorId + "\"");
	}

	/** 완료 조건 하나입니다. id가 앞에 와야 asked()로 찾을 수 있습니다. */
	private static Map<String, Object> condition(String id, String text) {
		Map<String, Object> condition = new java.util.LinkedHashMap<String, Object>();
		condition.put("id", id);
		condition.put("text", text);
		return condition;
	}

	private static String asked(String conditionId) {
		return "\"condition\":{\"id\":\"" + conditionId + "\"";
	}

	@Test
	void 완료_조건이_없는_명세는_연결_검사에서_걸린다() {
		assumeFalse(this.chatModel.isLlmCall());
		WorkflowStepper flow = this.flow();
		flow.put("spec", Map.of("projectId", "p1", "behaviors", List.<Object>of(), "requests", List.<Object>of(), "screens", List.<Object>of()))
			.put("request", "## 현업요청");
		flow.jumpTo("step89");
		flow.step("step89");
		assertThat(String.valueOf(flow.stateMap("specCheck").get("problems"))).contains("완료 조건(doneConditions)이 없습니다");
	}

	@Test
	void 시나리오를_관점마다_따라가고_사람이_정할_것만_결정_필요_사항에_한_번_올린다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		Path folder = this.workDir.resolve(NOW);
		Files.createDirectories(folder);
		Path impact = folder.resolve("02.impact.md");
		Files.writeString(impact, "# 영향도분석서\n\n## 결정 필요 사항\n\n1. 코드값을 정한다\n\n## 수정 이력\n- 없음\n", StandardCharsets.UTF_8);
		WorkflowStepper flow = this.flow();
		flow.put("spec", Map.of("behaviors", List.<Object>of(behavior("B-01", "동작", "보류를 등록한다"),
			behavior("B-02", "규칙", "보류 중인 주문은 출고하지 않는다"), behavior("B-03", "규칙", "보류 중인 주문은 취소하지 않는다")),
			"doneConditions", List.<Object>of(condition("D-01", "보류 중에는 출고되지 않는다"), condition("D-02", "보류를 풀면 출고된다"),
				condition("D-03", "출고 내역이 보인다"))));
		flow.put("request", "완료 확인 방법: 보류 중에는 출고되지 않는다. 보류를 풀면 출고된다.");
		flow.put("impactTargets", List.of(Map.of("id", "T-01", "kind", "METHOD", "target", "a.Ship#run", "behavior", "B-01, B-02", "change", "보류면 막는다")));
		Path original = folder.resolve("02.impact.json");
		Map<String, Object> data = SmImpactSample.empty();
		data.put("decisions", List.of(SmImpactSample.map("id", "DEC-01", "text", "코드값을 정한다")));
		Files.writeString(original, SmImpactSample.json(data), StandardCharsets.UTF_8);
		flow.put("impactData", data);

		flow.jumpTo("step133");
		flow.step("step133").step("step223").step("step146").step("step157").step("step147").step("step140");
		List<?> scenarios = (List<?>) flow.state("scenarios");
		assertThat(scenarios).hasSize(6);
		assertThat(((Map<?, ?>) scenarios.get(0)).get("lens")).isEqualTo("unchanged");
		assertThat(((Map<?, ?>) ((Map<?, ?>) scenarios.get(0)).get("behavior")).get("id")).isEqualTo("B-03");
		assertThat(((Map<?, ?>) scenarios.get(1)).get("lens")).isEqualTo("batch");
		assertThat(((Map<?, ?>) scenarios.get(3)).get("lens")).isEqualTo("done");
		assertThat(((Map<?, ?>) scenarios.get(3)).get("budget")).isEqualTo(16);
		assertThat(((Map<?, ?>) ((Map<?, ?>) scenarios.get(5)).get("condition")).get("id")).isEqualTo("D-03");

		this.chatModel.answerWhen(call("unchanged", "B-03"), "{\"results\":[" + walked("그대로 되나", "B-03", "됨", "B-03 됨") + "]}");
		this.chatModel.answerWhen(call("batch", "B-02"), "{\"results\":[" + walked("옆의 건", "B-02", "안 됨",
			"**(B-02) 한 건이 막힐 때 나머지를 어떻게 할지**: 출고는 하루치를 한 번에 처리합니다. (a) 전체를 멈춘다 (b) 막힌 건만 뺀다") + "]}");
		this.chatModel.answerWhen(call("batch", "B-03"), "{\"results\":[" + walked("옆의 건", "B-03", "됨", "취소는 한 건씩 처리한다") + "]}");
		this.chatModel.answerWhen(asked("D-01"), "{\"results\":[" + walked("요청한 결과", "보류 중에는 출고되지 않는다", "됨", "막힌다") + "]}");
		this.chatModel.answerWhen(asked("D-02"), "{\"results\":["
			+ walked("요청한 결과", "보류를 풀면 출고된다", "안 됨", "**완료 조건 확인 — 보류를 풀면 출고된다**: 그날 출고가 이미 마감됩니다.") + "]}");
		this.chatModel.answerWhen(asked("D-03"), "{\"results\":[" + walked("요청한 결과", "출고 내역이 보인다", "확인 못 함", "출고 내역 화면을 찾지 못함") + "]}");
		flow.step("step141").step("step142");
		assertThat((List<?>) flow.state("walkResults")).hasSize(6);
		flow.step("step143");
		assertThat((List<?>) flow.state("walkFindings")).hasSize(2);
		flow.step("step144").step("step145");

		// 그대로 되나에 안 됨이 없으니 고치지 않고 후보 모으기로 간다. 확인 못 한 것은 승인 화면에 보인다
		assertThat(flow.currentStepId()).isEqualTo("step99");
		assertThat(String.valueOf(flow.stateMap("walkCheck").get("notices"))).contains("따라가 보았지만 확인하지 못한 것: 출고 내역 화면을 찾지 못함");
		String doc = Files.readString(original, StandardCharsets.UTF_8);
		assertThat(doc).contains("**(B-02) 한 건이 막힐 때 나머지를 어떻게 할지**: 출고는 하루치를 한 번에 처리합니다.")
			.contains("**완료 조건 확인 — 보류를 풀면 출고된다**: 그날 출고가 이미 마감됩니다.")
			.contains("코드값을 정한다").contains("DEC-03").doesNotContain("취소는 한 건씩").doesNotContain("막힌다");

		// 다시 지나갈 때: 질문이 문서에 있는 행동은 옆의 건을 다시 보지 않고, 같은 완료 조건은 다시 올리지 않는다
		flow.put("impactData", SmImpactSample.parse(doc));
		flow.jumpTo("step133");
		flow.step("step133").step("step223").step("step146").step("step157").step("step147").step("step140");
		assertThat((List<?>) flow.state("scenarios")).hasSize(5);
		this.chatModel.answerWhen(call("unchanged", "B-03"), "{\"results\":[" + walked("그대로 되나", "B-03", "됨", "B-03 됨") + "]}");
		this.chatModel.answerWhen(call("batch", "B-03"), "{\"results\":[" + walked("옆의 건", "B-03", "됨", "취소는 한 건씩 처리한다") + "]}");
		for (String id : List.of("D-01", "D-02", "D-03")) {
			this.chatModel.answerWhen(asked(id), "{\"results\":["
				+ walked("요청한 결과", "보류를 풀면 출고된다", "안 됨", "**완료 조건 확인 — 보류를 풀면 출고된다**: 그날 출고가 이미 마감됩니다.") + "]}");
		}
		flow.step("step141").step("step142").step("step143");
		assertThat((List<?>) flow.state("walkFindings")).isEmpty();
	}

	@Test
	@SuppressWarnings("unchecked")
	void 구분_표에서_새로_만들기로_한_행동은_그대로_되나로_보내지_않고_계획으로_넘긴다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		WorkflowStepper flow = this.claimFlow();
		// B-01은 변경 대상에, B-02는 구분의 신규 항목에 있다. 변경 대상에는 새로 만드는 것을 적지 않는다(2026-12-17 REQ-20261217-001)
		Map<String, Object> data = SmImpactSample.empty();
		data.put("classification", List.of(SmImpactSample.classification("CL-01", "R-01", "변경", "B-01"),
			SmImpactSample.classification("CL-02", "R-01", "신규", "B-02")));
		flow.put("impactData", data);
		flow.step("step133").step("step223").step("step146");
		List<Map<String, Object>> kinds = (List<Map<String, Object>>) flow.state("impactKinds");
		assertThat(kinds).hasSize(2);
		assertThat(kinds.get(1)).isEqualTo(Map.of("request", "R-01", "behavior", "B-02", "kind", "신규"));
		flow.step("step157").step("step147");
		assertThat((List<Object>) flow.state("plannedBehaviors")).containsExactly("B-01", "B-02");
		flow.step("step140");
		// 그대로 되나는 없고 요청한 결과 하나만 남는다
		List<Map<String, Object>> scenarios = (List<Map<String, Object>>) flow.state("scenarios");
		assertThat(scenarios).hasSize(1);
		assertThat(scenarios.get(0).get("lens")).isEqualTo("done");
		// 따라가 보는 Agent는 두 계획을 함께 받는다
		this.chatModel.answerWhen(asked("D-01"), "{\"results\":[" + walked("요청한 결과", "금액이 나뉜다", "됨", "나뉜다") + "]}");
		flow.step("step141");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("kinds").contains("신규")
			// 관점의 Tool 한도는 Skill 글이 아니라 엔진이 알린다(step140의 budget → step141 maxToolCalls)
			.contains("이번 일에서 Tool은 모두 16번까지 부를 수 있습니다").doesNotContain("이 관점의 Tool 호출은");
	}

	/** 그대로 되나를 시작할 장면입니다. 변경 대상 표에는 B-01만 있습니다. */
	private WorkflowStepper claimFlow() throws IOException {
		Files.createDirectories(this.workDir.resolve(NOW));
		WorkflowStepper flow = this.flow();
		Map<String, Object> b2 = behavior("B-02", "동작", "새 주기로 계산");
		b2.put("when", "주기가 바뀜");
		flow.put("spec", Map.of("behaviors", List.<Object>of(behavior("B-01", "동작", "금액을 나눈다"), b2),
			"doneConditions", List.<Object>of(condition("D-01", "금액이 나뉜다")))).put("request", "## 현업요청");
		flow.put("impactTargets", List.of(Map.of("id", "T-01", "kind", "TABLE", "target", "TB_ORDER", "behavior", "B-01", "change", "나눈다")));
		return flow.jumpTo("step133");
	}

	@Test
	void 기존_코드로_되지_않는_행동은_변경_대상_표에_더하게_하고_표부터_다시_읽는다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		WorkflowStepper flow = this.claimFlow();
		Path original = this.workDir.resolve(NOW).resolve("02.impact.json");
		Map<String, Object> data = SmImpactSample.empty();
		data.put("targets", List.of(SmImpactSample.target("T-01", "TABLE", "TB_ORDER", "", "나눈다", "B-01")));
		Files.writeString(original, SmImpactSample.json(data), StandardCharsets.UTF_8);
		flow.put("impactData", data);
		flow.step("step133").step("step223").step("step146").step("step157").step("step147").step("step140");
		assertThat((List<?>) flow.state("scenarios")).hasSize(2);
		this.chatModel.answerWhen(call("unchanged", "B-02"), "{\"results\":[" + walked("그대로 되나", "B-02", "안 됨", "B-02 안 됨 - 현재 주기로만 계산, Calc.java 10줄") + "]}");
		this.chatModel.answerWhen(asked("D-01"), "{\"results\":[" + walked("요청한 결과", "금액이 나뉜다", "됨", "나뉜다") + "]}");
		flow.step("step141");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("새 주기로 계산");
		flow.step("step142").step("step143").step("step144");

		// 문서 수정 Agent가 원본에 항목을 더한다
		this.chatModel.answerToolCalls("recordItem", "{\"filePath\": \"" + original.toString().replace("\\", "/")
			+ "\", \"list\": \"targets\", \"item\": {\"id\": \"T-02\", \"kind\": \"METHOD\", \"target\": \"a.Calc#run\", \"file\": \"a/Calc.java\","
			+ " \"behaviors\": [\"B-02\"], \"change\": \"주기 이력으로 나눠 계산\"}}");
		this.chatModel.answer("T-02를 더했습니다.");
		flow.step("step145");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(2))).contains("계획(변경 대상 표, 구분 표의 신규·재사용·연결)에 없는데 기존 코드로 되지 않는 행동: B-02 안 됨 - 현재 주기로만 계산");
		assertThat(flow.currentStepId()).isEqualTo("step219");
		assertThat(Files.readString(original, StandardCharsets.UTF_8)).contains("a.Calc#run");
	}
}
