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
 * sm-workflow의 영향 후보 구간(step98~106)을 LLM 없이 확인합니다.
 * - 영향도분석서의 '## 변경 대상' 표를 행 목록으로 읽는다(step98).
 * - 후보마다 판정 Agent를 부르고, 판정을 끝내지 못한 후보는 '판정 못 함'으로 문서와 승인 요약에 남긴다(step100~103).
 * - 후보를 모으지 못했으면 지난 판정이 남지 않는다.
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
		Files.writeString(folder.resolve("02.impact.md"), "# 영향도분석서\n\n## 구분\n| 요청 항목 | 구분 |\n|---|---|\n| R-01 | 변경 |\n\n"
			+ "## 변경 대상\n| ID | 종류 | 대상 | 고칠 파일 | 행동 ID | 바뀌는 것 |\n|---|---|---|---|---|---|\n"
			+ "| T-01 | TABLE | `TB_ORDER` |  | B-01 | 금액을 두 칸으로 나눈다 |\n| T-02 | METHOD | a.OrderService#save | /src/a/OrderService.java | B-02 | 증액도 나눈다 |\n\n"
			+ "## 결정 필요 사항\n없음\n", StandardCharsets.UTF_8);

		WorkflowStepper flow = this.flow();
		flow.jumpTo("step98");
		flow.step("step98");
		List<?> targets = (List<?>) flow.state("impactTargets");
		assertThat(targets).hasSize(2);
		assertThat(targets.get(0)).isEqualTo(Map.of("id", "T-01", "kind", "TABLE", "target", "TB_ORDER", "file", "", "behavior", "B-01", "change", "금액을 두 칸으로 나눈다"));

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
		this.chatModel.answerWhen("### C-01 SettleController", "{\"id\":\"C-01\",\"verdict\":\"수정 필요\",\"linkConfirmed\":\"확인 안 함\","
			+ "\"reason\":\"금액 합계를 한 칸으로 읽는다\",\"evidence\":\"src/b/SettleDao.java:5\",\"change\":\"SettleDao#selectOrders 합계를 두 칸의 합으로\"}");
		this.chatModel.answerWhen("### C-02 OrderController", "{\"id\":\"C-02\",\"verdict\":\"회귀만\",\"linkConfirmed\":\"확인 안 함\","
			+ "\"reason\":\"결과를 넘기기만 한다\",\"evidence\":\"src/a/OrderController.java:9\"}");
		// C-03은 두 번 모두 스키마에 맞지 않는 답이라 판정을 끝내지 못한다
		this.chatModel.answerWhen("### C-03 NightBatch", "판정을 못 하겠습니다", "역시 모르겠습니다");

		flow.jumpTo("step100");
		flow.step("step100").step("step101").step("step102").step("step103");

		assertThat(flow.currentStepId()).isEqualTo("step09");
		List<?> mustChange = (List<?>) flow.state("impactMustChange");
		assertThat(mustChange).hasSize(1);
		assertThat(((Map<?, ?>) ((Map<?, ?>) mustChange.get(0)).get("item")).get("id")).isEqualTo("C-01");
		String doc = Files.readString(folder.resolve("02-4.impact-judgement.md"), StandardCharsets.UTF_8);
		assertThat(doc).contains("| C-01 | SettleController | HIGH | 수정 필요 | 금액 합계를 한 칸으로 읽는다 | SettleDao#selectOrders 합계를 두 칸의 합으로 | src/b/SettleDao.java:5 |")
			.contains("| C-02 | OrderController | MEDIUM | 회귀만 |")
			.contains("| C-03 | NightBatch | LOW | 판정 못 함 |")
			.contains("- T-01 TABLE TB_ORDER: 금액을 두 칸으로 나눈다");
		assertThat(flow.state("impactJudgementText")).isEqualTo(doc);
		String digest = (String) flow.state("impactDigest");
		assertThat(digest).contains("영향 후보 3묶음").contains("C-01 SettleController 수정 필요: SettleDao#selectOrders 합계를 두 칸의 합으로")
			.contains("C-03 NightBatch 판정 못 함").doesNotContain("C-02");

		// 영향도 승인에서 멈춘다
		flow.step("step09");
		assertThat(flow.status()).isEqualTo(WorkFlowExecutionStatus.WAITING_APPROVAL);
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

		flow.jumpTo("step100");
		flow.step("step100").step("step101").step("step102").step("step103");

		assertThat(flow.currentStepId()).isEqualTo("step09");
		assertThat((List<?>) flow.state("impactMustChange")).isEmpty();
		String doc = (String) flow.state("impactJudgementText");
		assertThat(doc).contains("영향 후보를 모으지 못했습니다: 실패: 분석이 끝난 리비전이 없는 프로젝트입니다").contains("판정한 후보 없음").doesNotContain("C-09");
		assertThat((String) flow.state("impactDigest")).doesNotContain("C-09");
	}

	@Test
	void 변경_대상_검사에_걸리면_표를_한_번_고치고_다시_읽는다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		Path folder = this.workDir.resolve(NOW);
		Files.createDirectories(folder);
		Path impact = folder.resolve("02.impact.md");
		Files.writeString(impact, "# 영향도분석서\n\n## 변경 대상\n| ID | 종류 | 대상 | 고칠 파일 | 행동 ID | 바뀌는 것 |\n|---|---|---|---|---|---|\n"
			+ "| T-01 | TABLE | TB_ORDER |  | B-01 | ORDER_AMT를 다시 계산한다 |\n", StandardCharsets.UTF_8);
		String feedback = "'## 변경 대상' 표에서 다시 볼 것(맞다고 보면 그대로 두어도 됩니다):\n- T-01 TABLE TB_ORDER: COLUMN TB_ORDER.ORDER_AMT로 적으세요.";
		Map<String, Object> check = new LinkedHashMap<String, Object>();
		check.put("success", Boolean.TRUE);
		check.put("ok", Boolean.FALSE);
		check.put("route", "problem");
		check.put("feedback", feedback);

		// 검사 결과는 dstone-knowledge가 있어야 해서 state에 직접 넣는다(Tool 자체는 KnowledgeImpactToolTest)
		WorkflowStepper flow = this.flow();
		flow.put("impactTargetCheck", check);
		// 걸리면(route problem) step104의 routes가 step106으로 보낸다(sm-workflow 3.9.0). 검사는 건너뛰고 고치기부터 본다
		flow.jumpTo("step106");

		this.chatModel.answerToolCalls("editFileTexts", "{\"filePath\": \"" + impact.toString().replace("\\", "/")
			+ "\", \"edits\": [{\"before\": \"| T-01 | TABLE | TB_ORDER |\", \"after\": \"| T-01 | COLUMN | TB_ORDER.ORDER_AMT |\"}]}");
		this.chatModel.answer("T-01을 COLUMN으로 고쳤습니다.");
		flow.step("step106");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("COLUMN TB_ORDER.ORDER_AMT로 적으세요");
		// 고친 뒤 표를 다시 읽는다
		assertThat(flow.currentStepId()).isEqualTo("step98");
		flow.step("step98");
		assertThat(((Map<?, ?>) ((List<?>) flow.state("impactTargets")).get(0)).get("target")).isEqualTo("TB_ORDER.ORDER_AMT");

		// 다시 걸려도 같은 결정 안에서는 또 고치지 않고 후보를 모으러 간다
		flow.put("impactTargetCheck", check);
		// 걸리면(route problem) step104의 routes가 step106으로 보낸다(sm-workflow 3.9.0). 검사는 건너뛰고 고치기부터 본다
		flow.jumpTo("step106");
		flow.step("step106");
		assertThat(flow.currentStepId()).isEqualTo("step99");
		// 처음 고칠 때 부른 두 번(Tool 호출, 마무리 답)뿐이다
		assertThat(this.chatModel.prompts()).hasSize(2);
	}

	@Test
	void 변경_대상_표를_고치는_Agent가_실패하면_고치기_전_표로_후보를_모은다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		Map<String, Object> check = new LinkedHashMap<String, Object>();
		check.put("success", Boolean.TRUE);
		check.put("ok", Boolean.FALSE);
		check.put("route", "problem");
		check.put("feedback", "'## 변경 대상' 표에서 고칠 것:\n- T-01 COLUMN TB_ORDER.NO_COL: 분석 결과의 SQL에 칸 NO_COL이 나오지 않습니다.");
		WorkflowStepper flow = this.flow();
		flow.put("impactTargetCheck", check);
		// 걸리면(route problem) step104의 routes가 step106으로 보낸다(sm-workflow 3.9.0). 검사는 건너뛰고 고치기부터 본다
		flow.jumpTo("step106");

		// 문서를 고치지 않고 답만 하면 계약(requiredWrites) 위반이다. 폭주로 한도를 다 쓴 것과 같은 '계약에 맞는 답을 받지 못함' 실패다.
		// 실행을 끝내지 않고 고치기 전 표로 후보를 모으러 간다
		for (int i = 0; i < 6; i++) {
			this.chatModel.answer("고칠 수 있는 곳이 없습니다.");
		}
		flow.step("step106");   // 안에서 maxAttempts(2)만큼 다시 해 본다
		assertThat(flow.currentStepId()).isEqualTo("step99");
		assertThat((String) flow.state("impactFixError")).isNotBlank();
	}

	@Test
	void 변경_대상_표를_못_읽으면_이유를_붙여_한_번_다시_쓰게_한다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		Path folder = this.workDir.resolve(NOW);
		Files.createDirectories(folder);
		Path impact = folder.resolve("02.impact.md");
		WorkflowStepper flow = this.flow();

		// 모델마다 다른 꾸밈: 제목 번호·강조, 칸 순서 바뀜, 칸 하나 더함. 그래도 값은 제 키로 간다
		Files.writeString(impact, "# 영향도분석서\n\n## 4. **변경 대상** (T-ID)\n| 종류 | ID | **대상** | 비고 | 고칠 파일 | 행동 ID | 바뀌는 것 |\n|---|---|---|---|---|---|---|\n"
			+ "| **COLUMN** | T-01 | `TB_ORDER.ORDER_AMT` | 금액 | /src/Order.java | B-01 | 다시 계산한다 |\n", StandardCharsets.UTF_8);
		flow.jumpTo("step98");
		flow.step("step98");
		assertThat(flow.currentStepId()).isEqualTo("step104");
		assertThat(((List<?>) flow.state("impactTargets")).get(0)).isEqualTo(Map.of("id", "T-01", "kind", "COLUMN", "target", "TB_ORDER.ORDER_AMT",
			"file", "/src/Order.java", "behavior", "B-01", "change", "다시 계산한다"));

		// 계약한 칸('대상')이 없으면 빈 목록으로 넘기지 않고, 이유를 붙여 다시 쓰게 한다
		Files.writeString(impact, "# 영향도분석서\n\n## 변경 대상\n| ID | 종류 | 이름 | 고칠 파일 | 행동 ID | 바뀌는 것 |\n|---|---|---|---|---|---|\n"
			+ "| T-01 | COLUMN | TB_ORDER.ORDER_AMT |  | B-01 | 다시 계산한다 |\n", StandardCharsets.UTF_8);
		flow.jumpTo("step98");
		flow.step("step98");
		assertThat(flow.currentStepId()).isEqualTo("step107");
		assertThat((String) flow.state("impactCandidatesError")).contains("[대상] 칸이 없습니다").contains("이름");

		this.chatModel.answerToolCalls("editFileTexts", "{\"filePath\": \"" + impact.toString().replace("\\", "/")
			+ "\", \"edits\": [{\"before\": \"| ID | 종류 | 이름 |\", \"after\": \"| ID | 종류 | 대상 |\"}]}");
		this.chatModel.answer("머리줄의 '이름'을 '대상'으로 고쳤습니다.");
		flow.step("step107");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("[대상] 칸이 없습니다").contains("| ID | 종류 | 대상 | 고칠 파일 | 행동 ID | 바뀌는 것 |");
		assertThat(flow.currentStepId()).isEqualTo("step98");
		flow.step("step98");
		assertThat(flow.currentStepId()).isEqualTo("step104");
		assertThat(((Map<?, ?>) ((List<?>) flow.state("impactTargets")).get(0)).get("target")).isEqualTo("TB_ORDER.ORDER_AMT");

		// 같은 결정 안에서 또 못 읽으면 다시 쓰지 않고 승인으로 가서 이유를 보인다
		Files.writeString(impact, "# 영향도분석서\n\n## 구분\n없음\n", StandardCharsets.UTF_8);
		flow.jumpTo("step98");
		flow.step("step98");
		assertThat(flow.currentStepId()).isEqualTo("step107");
		flow.step("step107");
		assertThat(flow.currentStepId()).isEqualTo("step09");
		assertThat((String) flow.state("impactCandidatesError")).contains("변경 대상");
		assertThat(this.chatModel.prompts()).hasSize(2);
	}
}
