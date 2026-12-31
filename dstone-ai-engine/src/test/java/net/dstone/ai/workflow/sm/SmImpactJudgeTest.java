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
 * sm-workflow의 영향 후보 판정 구간을 확인합니다(LLM 없음).
 * - 설계의 바뀌는 대상(targets)을 읽어 후보마다 세 번 판정하고, 하나로 모아 문서로 그린다.
 * - '수정 필요'는 설계에 넣을 글로, '사람이 정함'의 질문은 결정 필요 사항으로 간다.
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

	private static Map<String, Object> target(String id, String kind, String target, String file, String change, String... behaviors) {
		return Map.of("id", id, "kind", kind, "target", target, "file", file, "behaviors", List.of(behaviors), "change", change);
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
		Map<String, Object> design = Map.of("targets", List.of(target("T-01", "TABLE", "TB_ORDER", "", "금액을 두 칸으로 나눈다", "B-01"),
			target("T-02", "METHOD", "a.OrderService#save", "a/OrderService.java", "증액도 나눈다", "B-02", "B-03")));

		WorkflowStepper flow = this.flow();
		flow.put("designData", design);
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
		flow.step("step165").step("step100").step("step166").step("step101").step("step167").step("step168").step("step102");

		assertThat(flow.currentStepId()).isEqualTo("step314");
		List<?> mustChange = (List<?>) flow.state("impactMustChange");
		assertThat(mustChange).hasSize(1);
		assertThat(((Map<?, ?>) ((Map<?, ?>) mustChange.get(0)).get("item")).get("id")).isEqualTo("C-01");
		String doc = Files.readString(folder.resolve("03-5.impact-judgement.md"), StandardCharsets.UTF_8);
		assertThat(doc).contains("| C-01 | SettleController | HIGH | 수정 필요 | 금액 합계를 한 칸으로 읽는다 | SettleDao#selectOrders 합계를 두 칸의 합으로 | src/b/SettleDao.java:5 |")
			.contains("| C-02 | OrderController | MEDIUM | 회귀만 |")
			.contains("| C-03 | NightBatch | LOW | 판정 못 함 |")
			.contains("- T-01 TABLE TB_ORDER: 금액을 두 칸으로 나눈다")
			.contains("판정 결과: 수정 필요 1건, 사람이 정함 0건, 회귀만 1건, 무관 0건, 판정 못 함 1건");
		// 상세 칸이 있는 후보만 표 아래 '판정 상세'에 그린다(없는 옛 답도 표는 그대로 그려진다)
		String detail = doc.substring(doc.indexOf("## 판정 상세"));
		assertThat(detail).contains("- C-01 SettleController: SettleDao#selectOrders가 금액 칸을 읽는다").doesNotContain("C-02").doesNotContain("C-03");
		// 함께 고쳐야 하는 것은 설계에 넣을 글로 간다
		flow.jumpTo("step314");
		flow.step("step314");
		assertThat((String) flow.state("madeDigest")).contains("함께 고쳐야 하는 기존 기능 SettleController: 금액 합계를 한 칸으로 읽는다 → SettleDao#selectOrders 합계를 두 칸의 합으로").doesNotContain("OrderController");
	}

	/** 후보마다 세 번 판정해 앞선 판정 하나로 모으고, 낸 질문은 같은 곳마다 한 항목으로 결정 필요 사항에 올린다. 답한 질문은 다시 열지 않는다 */
	@Test
	void 세_번_판정한_결과를_모으고_사람이_정할_것은_결정_필요_사항에_한_번만_올린다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		Path folder = this.workDir.resolve(NOW);
		Files.createDirectories(folder);
		Path original = folder.resolve("03-1.design.json");
		Files.writeString(original, SmDesignSample.of("설계"), StandardCharsets.UTF_8);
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
		flow.step("step165").step("step100").step("step166").step("step101").step("step167").step("step168").step("step102");

		assertThat(((List<?>) flow.state("impactJudgeVotes"))).hasSize(3);
		assertThat(((List<?>) flow.state("impactJudgeRecords"))).hasSize(1);
		assertThat(Files.readString(folder.resolve("03-5.impact-judgement.md"), StandardCharsets.UTF_8)).contains("| C-01 | OrderController | MEDIUM | 사람이 정함 |");
		String text = this.drawDesign(flow, folder);
		assertThat(text.split("영향 후보 확인 — Order.java:61", -1)).hasSize(2);
		assertThat(text).contains("영향 후보 확인 — Order.xml:9 — 보류 주문도 건수에 넣나요?");

		// 판정을 다시 돌려도 같은 곳의 질문은 늘어나지 않는다
		this.chatModel.answerWhen("### C-01 OrderController", human, human, human);
		flow.jumpTo("step165");
		flow.step("step165").step("step100").step("step166").step("step101").step("step167").step("step168");
		assertThat(this.drawDesign(flow, folder).split("영향 후보 확인 — Order.java:61", -1)).hasSize(2);
	}

	/** 설계 승인 앞에서 결정 목록을 맞추고 설계서를 그린다 */
	private String drawDesign(WorkflowStepper flow, Path folder) throws IOException {
		flow.jumpTo("step317");
		flow.step("step317").step("step278").step("step159").step("step208");
		assertThat(flow.currentStepId()).isEqualTo("step13");
		return Files.readString(folder.resolve("03-1.design.md"), StandardCharsets.UTF_8);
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
		flow.step("step165").step("step100").step("step166").step("step101").step("step167").step("step168").step("step102");

		assertThat(flow.currentStepId()).isEqualTo("step314");
		assertThat((List<?>) flow.state("impactMustChange")).isEmpty();
		String doc = Files.readString(this.workDir.resolve(NOW).resolve("03-5.impact-judgement.md"), StandardCharsets.UTF_8);
		assertThat(doc).contains("영향 후보를 모으지 못했습니다: 실패: 분석이 끝난 리비전이 없는 프로젝트입니다").contains("판정한 후보 없음").doesNotContain("C-09");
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

}
