package net.dstone.ai.workflow.sm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import net.dstone.ai.api.dto.PendingApproval;
import net.dstone.ai.common.consts.Constants;
import net.dstone.ai.common.consts.WorkFlowExecutionStatus;
import net.dstone.ai.common.definition.workflow.WorkFlowDefinition;
import net.dstone.ai.common.definition.workflow.step.AgentStepDefinition;
import net.dstone.ai.common.definition.workflow.step.ApprovalStepDefinition;
import net.dstone.ai.common.definition.workflow.step.StepDefinition;
import net.dstone.ai.common.exception.KnowledgeCallException;
import net.dstone.ai.common.knowledge.KnowledgeClient;
import net.dstone.ai.runtime.workflow.execution.WorkFlowContext;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.sm.common.SmSettings;
import net.dstone.ai.support.ScriptedChatModel;
import net.dstone.ai.support.WorkflowStepper;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * sm-workflow에서 사람의 승인 의견이 다음 Agent step으로 가는지 확인합니다(LLM 없음, sm-workflow 2.0.0).
 * 의견은 Workflow가 손으로 잇지 않고 엔진이 결정 기록으로 넘깁니다(${arrival}, ${decisions}).
 * - 승인하고 앞으로 진행하면(step09 → TOOL step10 → step12) TOOL step을 건너뛰어 다음 Agent가 받는다.
 * - 승인 화면은 결정마다 그 의견을 받을 step(Agent)을 보여 준다.
 * - [~ 수정]을 고르면 그 문서를 고치는 Agent가 그 의견을 지시로 받는다.
 * - 새로 쓴 명세는 승인 앞에서 한 번 점검하고, 찾은 것을 한 번 반영한다.
 * - [재개발]을 고르면 개발 폴더는 그대로 둔 채 개발로 가고, 개발 step이 설계서와 목록을 실행 직전에 다시 읽는다(read: docs, sm-workflow 3.11.0).
 * </pre>
 */
public class SmDecisionFlowTest extends WorkflowTestBase {

	private static final String WORKFLOW_ID = "sm-workflow";

	private static final String NOW = "20261120-0951";

	/** 요구 명세 Agent(sm-requirement-analyze-agent)의 답 예입니다. */
	/** 데이터 범위 Agent(step125)의 답: 컬럼 하나와 모르는 값의 질문 하나 */
	private static final String DATA_SCOPE = "{\"columns\": [{\"behavior\": \"B-01\", \"column\": \"TB_BOARD.BOARD_TYPE\", \"values\": \"01 이미지(120) 대상, 빈 값(3) 모름\"}],"
		+ " \"questions\": [{\"id\": \"Q-D1\", \"about\": \"B-01 TB_BOARD.BOARD_TYPE\", \"text\": \"유형이 빈 글 3건도 보일까요?\", \"default\": \"보이지 않는다\"}]}";

	private static final String SPEC = "{\"projectId\": \"myApp\", \"summary\": \"이미지 게시판\","
		+ " \"requests\": [{\"id\": \"R-01\", \"title\": \"게시판\", \"text\": \"이미지 게시판\", \"types\": [\"목록·등록형\"]}],"
		+ " \"screens\": [{\"id\": \"S-01\", \"name\": \"목록\", \"entries\": [\"메뉴 게시판\"],"
		+ " \"controls\": [{\"id\": \"S-01-C01\", \"label\": \"제목\", \"kind\": \"글\", \"rule\": \"필수\", \"basis\": \"명시\"}]}],"
		+ " \"behaviors\": [{\"id\": \"B-01\", \"req\": \"R-01\", \"screen\": \"S-01\", \"kind\": \"동작\", \"when\": \"메뉴로 들어옴\","
		+ " \"then\": \"목록을 조회한다\", \"message\": \"\", \"basis\": \"명시\", \"why\": \"이미지 게시판\", \"quote\": \"이미지 게시판\", \"check\": \"목록이 보인다\"},"
		+ " {\"id\": \"B-02\", \"req\": \"R-01\", \"screen\": \"S-01\", \"kind\": \"동작\", \"when\": \"빈 줄 클릭\","
		+ " \"then\": \"등록 팝업을 연다\", \"message\": \"\", \"basis\": \"함축\", \"why\": \"등록 기능\", \"check\": \"팝업이 열린다\", \"fromQuestions\": [\"Q-01\"]}],"
		+ " \"questions\": [{\"id\": \"Q-01\", \"about\": \"B-02\", \"text\": \"빈 줄 클릭을 막을까요?\", \"default\": \"막지 않는다\"}],"
		// 완료 조건의 text는 요청서에 그대로 있어야 해서, 테스트가 바꿔 넣는 말("이미지 게시판")과 겹치지 않는 "게시판"을 씁니다
		+ " \"doneConditions\": [{\"id\": \"D-01\", \"req\": \"R-01\", \"text\": \"게시판\"}],"
		+ " \"outOfScope\": [], \"changes\": [], \"notApplied\": []}";

	/**
	 * dstone-knowledge 대역입니다. 아키텍처 설계 Agent는 knowledgeTableUsage가 성공해야 writeFile을 부를 수 있어서(3.5.0),
	 * 바깥 서버 없이 성공하는 답(사용처 없음)을 돌려줍니다.
	 */
	@MockitoBean
	private KnowledgeClient knowledgeClient;

	@TempDir
	Path workDir;

	@Autowired
	private SmSettings smSettings;

	@Test
	void 승인하고_진행하면_TOOL_step을_건너뛰어_다음_Agent가_의견을_받는다() throws IOException, KnowledgeCallException {
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		Path folder = this.folder();
		String design = folder.resolve("03-1.design.json").toString().replace("\\", "/");
		Files.writeString(folder.resolve("01-1.spec-check.json"), "{\"asked\": \"\", \"usual\": {\"usual\": [{\"open\": \"NO_ANSWER\", \"fix\": \"\"}, {\"open\": \"SPEC_ONLY\", \"fix\": \"f\"}], \"forDesign\": [{\"problem\": \"CHECK_NOTE\", \"where\": \"w\"}]}}", StandardCharsets.UTF_8);
		Path carry = Files.createDirectories(folder.getParent().resolve("carry-over"));
		Files.writeString(carry.resolve("check-notes.json"), "{\"forDesign\": [{\"problem\": \"HELPER_NOTE\", \"where\": \"w\"}]}", StandardCharsets.UTF_8);
		when(this.knowledgeClient.get(anyString(), any())).thenReturn(this.objectMapper.createObjectNode());
		this.chatModel.answer("{\"items\": [{\"id\": \"TASK-ITEM-01\", \"purpose\": \"PLAN_PURPOSE\", \"behaviors\": [\"B-01\"], \"dependsOn\": [], \"doneWhen\": \"확인\"}]}");
		this.chatModel.answerToolCalls("knowledgeTableUsage", "{\"projectId\": \"myApp\", \"table\": \"TB_BOARD\"}",
			"setFields", "{\"filePath\": \"" + design + "\", \"fields\": {\"title\": \"설계\"}}");
		this.chatModel.answer(design);

		WorkflowStepper flow = this.atStep("step09");
		flow.step("step09");
		assertThat(flow.status()).isEqualTo(WorkFlowExecutionStatus.WAITING_APPROVAL);

		PendingApproval pending = this.pendingApproval(flow.execution());
		// 이름 앞 순번은 디자이너에서 저장할 때마다 다시 매겨지므로 숫자는 보지 않는다
		assertThat(pending.receivers().get("승인(설계진행)")).containsPattern("step279 \\d+(-\\d+)*-확인할 순서 나누기 · sm-item-plan-agent");
		assertThat(pending.receivers().get("요구사항 수정")).matches("step27 \\d+(-\\d+)*-요구 명세 수정 · sm-requirement-analyze-agent");
		assertThat(pending.receivers().get("중지")).isEqualTo("종료(STOP)");

		flow.decide("승인(설계진행)", "공통 코드 테이블도 같이 봐 주세요");
		flow.step("step49"); // 승인 전에 모은 참고 코드가 없으면 그것 없이 설계로 간다
		flow.step("step324"); // 점검이 설계로 넘긴 것을 모은다
		flow.step("step16"); // 옛 설계와 개발 결과를 지운다
		flow.step("step279"); // 행동만 놓고 확인할 순서를 먼저 나눈다
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("공통 코드 테이블도 같이 봐 주세요");
		int planned = this.chatModel.prompts().size();
		flow.step("step280"); // 나눈 것을 파일로 남긴다
		assertThat(Files.readString(folder.resolve("03-2.taskitems.json"), StandardCharsets.UTF_8)).contains("PLAN_PURPOSE");
		flow.step("step12");

		assertThat(flow.status()).isNotEqualTo(WorkFlowExecutionStatus.FAILED);
		// 아이템 나누기가 결정을 먼저 받아 비웠어도 설계는 같은 결정과 나눈 아이템을 받는다
		String prompt = ScriptedChatModel.textOf(this.chatModel.prompts().get(planned));
		assertThat(prompt).contains("PLAN_PURPOSE").contains("CHECK_NOTE", "HELPER_NOTE", "NO_ANSWER").doesNotContain("SPEC_ONLY");
		assertThat(prompt).contains("요구 명세 승인(step09)의 결정: 승인(설계진행) (승인자 tester)").contains("공통 코드 테이블도 같이 봐 주세요");
		// 늘 필요한 Skill은 시스템 프롬프트에 미리 들어간다(skills.preload).
		assertThat(prompt).contains("[Skill: handling-instructions]").contains("[Skill: source-investigation]").contains("[Skill: document-writing]");
		// Agent step이 성공하면 받아 쓴 결정은 비우고, 기록은 남긴다.
		assertThat(flow.execution().context().get(Constants.WorkFlow.Context.ARRIVAL)).isNull();
		assertThat(WorkFlowContext.decisions(flow.execution().context())).hasSize(1);
	}

	@Test
	void 중지를_고르면_실패가_아니라_종료로_끝나고_그_자리부터_다시_실행할_수_있다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		Path folder = this.folder();

		WorkflowStepper flow = this.atStep("step09");
		flow.step("step09");
		flow.decide("중지", "그만둠");

		assertThat(flow.status()).isEqualTo(WorkFlowExecutionStatus.CANCELLED);
		assertThat(flow.errorMessage()).contains("'중지'에 따라 Workflow를 종료했습니다").contains("그만둠");
		assertThat(this.workFlowExecutionService.resumePoint(flow.execution()).stepId()).isEqualTo("step09");
	}

	@Test
	void 요구사항_수정을_고르면_명세_Agent가_지난_명세와_의견을_받아_다시_그린다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		Path folder = this.folder();
		this.chatModel.answer(SPEC.replace("목록이 보인다", "목록에 10건씩 보인다"));
		this.chatModel.answer(DATA_SCOPE);

		WorkflowStepper flow = this.atStep("step09");
		flow.put("spec", this.json(SPEC));
		flow.step("step09");
		flow.decide("요구사항 수정", "B-01 확인 기준을 10건씩으로 고쳐 주세요");
		assertThat(flow.currentStepId()).isEqualTo("step27");
		flow.step("step27");

		assertThat(flow.status()).isNotEqualTo(WorkFlowExecutionStatus.FAILED);
		assertThat(flow.currentStepId()).isEqualTo("step88");
		String prompt = ScriptedChatModel.textOf(this.chatModel.prompts().get(0));
		assertThat(prompt).contains("요구 명세 승인(step09)의 결정: 요구사항 수정").contains("B-01 확인 기준을 10건씩으로")
			.contains("목록이 보인다").contains("[Skill: spec-checklist]");

		// 원본 JSON을 저장하고, ID 연결을 검사하고(문제 없음), 사람이 읽을 문서를 그린다.
		for (String stepId : List.of("step88", "step289", "step89", "step125", "step302", "step92", "step93", "step94")) {
			assertThat(flow.currentStepId()).isEqualTo(stepId);
			flow.step(stepId);
		}
		assertThat(flow.currentStepId()).isEqualTo("step04");
		// 데이터 범위 Agent는 규칙 행동과 결정을 받는다
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(1))).contains("B-01").contains("B-01 확인 기준을 10건씩으로");
		assertThat(Files.readString(folder.resolve("01.customer_requirement.json"), StandardCharsets.UTF_8)).contains("목록에 10건씩 보인다");
		String doc = Files.readString(folder.resolve("01.customer_requirement.md"), StandardCharsets.UTF_8);
		assertThat(doc).contains("- 프로젝트ID: myApp").contains("| B-01 | R-01 | S-01 | 동작 | 메뉴로 들어옴 | 목록을 조회한다 |  | 명시 | 목록에 10건씩 보인다 |")
			.contains("| B-02 | R-01 | S-01 | 동작 | 빈 줄 클릭 |").contains("| Q-01 | B-02 | 빈 줄 클릭을 막을까요? | 막지 않는다 |")
			.contains("| B-01 | TB_BOARD.BOARD_TYPE | 01 이미지(120) 대상, 빈 값(3) 모름 |")
			.contains("| Q-D1 | B-01 TB_BOARD.BOARD_TYPE | 유형이 빈 글 3건도 보일까요? | 보이지 않는다 |");
		// 승인 화면에는 요청서에 없던 행동(함축·추정)과 질문만 간다.
		String digest = String.valueOf(flow.state("specDigest"));
		assertThat(digest).contains("B-02(함축) 빈 줄 클릭 → 등록 팝업을 연다").contains("질문 Q-01").contains("질문 Q-D1: 유형이 빈 글 3건도 보일까요? → 답이 없으면 보이지 않는다")
			.doesNotContain("B-01");
	}

	@Test
	@SuppressWarnings("unchecked")
	void 해당_없음으로_답한_행동이_명세에_남으면_한_번_고치게_하고_뺀_행동은_문서에_보인다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		Path folder = this.folder();
		// 처음 고친 답은 B-02를 그대로 두고, 연결 검사가 잡은 뒤 고친 답은 B-02와 그 질문을 빼고 notApplicable에 옮긴다
		Map<String, Object> fixed = (Map<String, Object>) this.json(SPEC);
		List<Object> behaviors = new java.util.ArrayList<Object>((List<Object>) fixed.get("behaviors"));
		behaviors.remove(1);
		fixed.put("behaviors", behaviors);
		fixed.put("questions", List.of());
		fixed.put("notApplicable", List.of(Map.of("id", "B-02", "what", "빈 줄 클릭 → 등록 팝업을 연다", "reason", "목록에 빈 줄이 없음")));
		this.chatModel.answer(SPEC);
		this.chatModel.answer(this.objectMapper.writeValueAsString(fixed));
		this.chatModel.answer(DATA_SCOPE);

		WorkflowStepper flow = this.atStep("step09");
		flow.put("spec", this.json(SPEC));
		flow.step("step09");
		flow.decide("요구사항 수정", "- Q-01 (B-02) 빈 줄 클릭을 막을까요?\n  ==>> 해당 없음(B-02): 이 경우는 이 시스템에서 일어나지 않습니다. B-02을(를) 요구 명세에서 빼 주세요. 이유: 목록에 빈 줄이 없음");
		flow.step("step27");
		flow.step("step88");
		flow.step("step289");
		flow.step("step89");

		// 연결 검사가 남은 B-02를 잡아 같은 step 안의 fix가 한 번 고친다
		assertThat(flow.currentStepId()).isEqualTo("step88");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(1))).contains("사람이 해당 없음으로 답한 행동이 아직 behaviors에 있습니다").contains("notApplicable에 옮기세요: B-02");
		for (String stepId : List.of("step88", "step289", "step89", "step125", "step302", "step92")) {
			assertThat(flow.currentStepId()).isEqualTo(stepId);
			flow.step(stepId);
		}
		assertThat(String.valueOf(flow.stateMap("specCheck").get("problems"))).doesNotContain("해당 없음");
		String doc = Files.readString(folder.resolve("01.customer_requirement.md"), StandardCharsets.UTF_8);
		assertThat(doc).contains("## 해당 없음으로 뺀 행동").contains("- B-02: 빈 줄 클릭 → 등록 팝업을 연다 — 목록에 빈 줄이 없음")
			.doesNotContain("| B-02 | R-01");
	}

	@Test
	void 요구_명세의_ID가_끊기면_한_번_고치게_하고_그래도_남으면_그대로_간다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		this.folder();
		String broken = SPEC.replace("\"req\": \"R-01\", \"screen\": \"S-01\", \"kind\": \"동작\", \"when\": \"빈 줄", "\"req\": \"R-09\", \"screen\": \"S-01\", \"kind\": \"동작\", \"when\": \"빈 줄");
		this.chatModel.answer(broken);

		WorkflowStepper flow = this.atStep("step88");
		flow.put("spec", this.json(broken));
		// step89가 끊긴 것을 찾으면 같은 step 안의 fix가 한 번 고치고, recheck(step88)로 돌아가 다시 본다(sm-workflow 3.11.0)
		for (String stepId : List.of("step88", "step289", "step89")) {
			flow.step(stepId);
		}
		assertThat(flow.currentStepId()).isEqualTo("step88");
		String prompt = ScriptedChatModel.textOf(this.chatModel.prompts().get(0));
		assertThat(prompt).contains("행동의 req가 요청 항목에 없습니다: R-09");
		// 고친 답도 그대로 끊겨 있으면, 같은 결정 안에서는 다시 부르지 않고 문서를 그리러 간다.
		for (String stepId : List.of("step88", "step289", "step89")) {
			assertThat(flow.currentStepId()).isEqualTo(stepId);
			flow.step(stepId);
		}
		assertThat(flow.currentStepId()).isEqualTo("step125");
		assertThat(this.chatModel.prompts()).hasSize(1);
	}

	@Test
	void 규칙_행동의_예시와_명시_행동의_인용을_기계로_보고_한_번_고치게_한다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		Path folder = this.folder();
		String rule = ", {\"id\": \"B-03\", \"req\": \"R-01\", \"screen\": \"S-01\", \"kind\": \"규칙\", \"when\": \"제목이 비었을 때\","
			+ " \"then\": \"저장을 막는다\", \"message\": \"제목을 넣으세요\", \"basis\": \"함축\", \"why\": \"등록 기능\", \"check\": \"문구가 보인다\"EXAMPLES}],";
		String examples = ", \"examples\": [{\"id\": \"B-03-예1\", \"case\": \"경계\", \"given\": \"제목 한 글자\", \"when\": \"저장\", \"expect\": \"저장된다\"}]";
		// 규칙 행동에 예시가 없고, 명시 행동의 인용이 요청서에 없는 말이다
		String broken = SPEC.replace("[\"Q-01\"]}],", "[\"Q-01\"]}" + rule.replace("EXAMPLES", ""))
			.replace("\"quote\": \"이미지 게시판\"", "\"quote\": \"사진 게시판\"");
		String fixed = SPEC.replace("[\"Q-01\"]}],", "[\"Q-01\"]}" + rule.replace("EXAMPLES", examples));
		this.chatModel.answer(fixed);
		this.chatModel.answer("{\"columns\": [], \"questions\": [], \"note\": \"등록된 개발 DB가 없음\"}");

		WorkflowStepper flow = this.atStep("step88");
		flow.put("spec", this.json(broken));
		flow.step("step88");
		flow.step("step289");
		flow.step("step89");
		// step89의 fix가 걸린 것을 받아 한 번 고치고, 저장(step88)부터 다시 본다
		assertThat(flow.currentStepId()).isEqualTo("step88");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0)))
			.contains("예시(examples)가 없는 규칙 행동입니다").contains("B-03")
			.contains("인용(quote)이 요청서와 사람의 결정에 그대로 없습니다").contains("B-01 \\\"사진 게시판\\\"");
		flow.step("step88");
		flow.step("step289");
		flow.step("step89");
		assertThat(flow.currentStepId()).isEqualTo("step125");
		flow.step("step125");
		flow.step("step302");
		flow.step("step92");
		String doc = Files.readString(folder.resolve("01.customer_requirement.md"), StandardCharsets.UTF_8);
		assertThat(doc).contains("| B-03-예1 | 경계 | 제목 한 글자 | 저장 | 저장된다 |").contains("B-01(명시): 이미지 게시판 — 인용: \"이미지 게시판\"")
			.contains("| - | - | 없음 등록된 개발 DB가 없음 |");
	}

	/**
	 * <pre>
	 * 질문의 기본안을 따르는 행동이 없으면 명세 검사(step89)가 걸고, 같은 step의 고치기가 명세 Agent에게 한 번 고치게 합니다.
	 * 사람이 질문에 답하지 않고 승인하면 기본안대로 만드는데, 행동이 없으면 아무도 만들지 않기 때문입니다(2026-12-15 교차 확인).
	 * </pre>
	 */
	@Test
	void 기본안을_따르는_행동이_없는_질문은_한_번_고치게_한다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		Path folder = this.folder();
		String broken = SPEC.replace(", \"fromQuestions\": [\"Q-01\"]", "");
		this.chatModel.answer(SPEC);
		this.chatModel.answer(DATA_SCOPE);

		WorkflowStepper flow = this.atStep("step88");
		flow.put("spec", this.json(broken));
		flow.step("step88");
		flow.step("step289");
		flow.step("step89");
		assertThat(flow.currentStepId()).isEqualTo("step88");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("기본안을 따르는 행동이 없는 질문입니다").contains("Q-01");
		flow.step("step88");
		flow.step("step289");
		flow.step("step89");
		assertThat(flow.currentStepId()).isEqualTo("step125");
		flow.step("step125");
		flow.step("step302");
		flow.step("step92");
		assertThat(Files.readString(folder.resolve("01.customer_requirement.md"), StandardCharsets.UTF_8)).contains("B-02(함축): 등록 기능 — 질문 Q-01의 기본안");
	}

	@Test
	void 앞선_실행의_문서가_있으면_이어받아_새로_쓰지_않고_맞춘다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		Path carry = Files.createDirectories(this.workDir.resolve("carry-over"));
		Files.writeString(carry.resolve("01.customer_requirement.json"), SPEC.replace("이미지 게시판", "대고객용 회원가입"), StandardCharsets.UTF_8);
		Files.writeString(carry.resolve("earlier-decisions.md"), "[2026-12-30 16:00 고치기]\n나중에 정한 것", StandardCharsets.UTF_8);
		Files.writeString(carry.resolve("01-1.spec-check.json"), "{}", StandardCharsets.UTF_8);
		Path folder = this.workDir.resolve(NOW);
		// 시작 화면을 찾지 못해도(지금 코드가 없어도) 명세는 맞춘다
		this.chatModel.answer("{\"entries\": [], \"references\": [], \"note\": \"새로 만드는 요청\"}");
		this.chatModel.answer(SPEC.replace("이미지 게시판", "대고객용 회원가입").replace("\"changes\": []", "\"changes\": [\"이어받기: 반영 - 없음\"]"));

		WorkflowStepper flow = this.atStep("step80");
		flow.put("projectId", "myApp");
		for (String stepId : List.of("step80", "step85", "step95", "step287", "step288", "step291", "step290", "step293", "step294", "step295", "step296", "step298", "step79", "step299", "step84")) {
			assertThat(flow.currentStepId()).isEqualTo(stepId);
			flow.step(stepId);
		}

		assertThat(flow.status()).isNotEqualTo(WorkFlowExecutionStatus.FAILED);
		assertThat(flow.currentStepId()).isEqualTo("step88");
		// 이어받은 명세를 previous로 넘긴다.
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(1))).contains("대고객용 회원가입").contains("앞선 실행에서 검토하며 바로잡은 요구 명세")
			.contains("[2026-12-30 16:00 고치기]");
		flow.step("step88");
		assertThat(Files.readString(folder.resolve("01.customer_requirement.json"), StandardCharsets.UTF_8)).contains("이어받기: 반영 - 없음");
		// 요청서가 바뀌었으니 지난 점검은 버리고 다시 점검한다
		assertThat(folder.resolve("01-1.spec-check.json")).doesNotExist();
	}

	@Test
	void 요청서가_그대로면_검토한_명세를_다시_맞추지_않는다() throws IOException {
		Path carry = Files.createDirectories(this.workDir.resolve("carry-over/01.customer_requirement.basis")).getParent();
		Files.writeString(carry.resolve("01.customer_requirement.json"), SPEC, StandardCharsets.UTF_8);
		Files.writeString(carry.resolve("01.customer_requirement.md"), "# 검토한 명세", StandardCharsets.UTF_8);
		Files.writeString(carry.resolve("01-1.spec-check.json"), "{}", StandardCharsets.UTF_8);
		Files.writeString(carry.resolve("01-3.data-scope.json"), "{\"columns\": [], \"questions\": [{\"id\": \"Q-91\", \"about\": \"B-01\", \"text\": \"SCOPE_QUESTION\", \"default\": \"그대로\"}]}", StandardCharsets.UTF_8);
		Files.writeString(carry.resolve("01-2.features.json"), "{\"entries\": [], \"references\": []}", StandardCharsets.UTF_8);
		Files.writeString(carry.resolve("earlier-decisions.md"), "[2026-12-30 16:00 고치기]\n나중에 정한 것", StandardCharsets.UTF_8);
		Path request = this.workDir.resolve("00.request.md");
		Files.writeString(request, "- **질문**: 차례는?\n- **답**: 네\n", StandardCharsets.UTF_8);
		Files.copy(request, carry.resolve("01.customer_requirement.basis/00.request.md"));

		WorkflowStepper flow = this.atStep("step80");
		flow.put("projectId", "myApp");
		// AI를 한 번도 부르지 않고 설계자의 요구 명세 승인에 선다
		for (String stepId : List.of("step80", "step85", "step95", "step287", "step288", "step292", "step294", "step295", "step296", "step298", "step79", "step299", "step300", "step93", "step94", "step04", "step303", "step09")) {
			assertThat(flow.currentStepId()).as(flow.errorMessage()).isEqualTo(stepId);
			flow.step(stepId);
		}
		assertThat(flow.status()).as(flow.errorMessage()).isEqualTo(WorkFlowExecutionStatus.WAITING_APPROVAL);
		// 승인 화면은 이어받은 데이터 범위의 질문도 보인다
		assertThat(String.valueOf(flow.state("specDigest"))).contains("SCOPE_QUESTION");
		flow.decide("승인(설계진행)", "");
		assertThat(flow.currentStepId()).isEqualTo("step49");
		assertThat(flow.state("requirement")).isEqualTo("# 검토한 명세");
		assertThat(this.chatModel.prompts()).isEmpty();
		assertThat(Files.readString(this.workDir.resolve(NOW).resolve("01.customer_requirement.json"), StandardCharsets.UTF_8)).isEqualTo(SPEC);

		// 달라졌으면 맞추러 가고, 무엇이 달라졌는지 함께 넘긴다. 달라지지 않은 예전 답은 넘기지 않는다
		Files.writeString(request, "- **질문**: 차례는?\n- **답**: 네\n- 제목은 30자까지\n", StandardCharsets.UTF_8);
		flow = this.atStep("step288");
		flow.step("step288");
		assertThat(flow.currentStepId()).isEqualTo("step291");
		assertThat(flow.execution().context().toString()).contains("제목은 30자까지");
	}

	@Test
	void 이어받을_문서가_없으면_처음부터_분석한다() {
		WorkflowStepper flow = this.atStep("step80");
		flow.step("step80");
		flow.step("step85");
		assertThat(flow.currentStepId()).isEqualTo("step290");
		flow.jumpTo("step299");
		flow.step("step299");
		assertThat(flow.currentStepId()).isEqualTo("step03");
	}

	@Test
	void Agent_step은_모두_결정_기록을_읽는다() {
		Map<String, Object> context = WorkFlowContext.create(this.workDir.toString(), WORKFLOW_ID, "test");
		for (String stepId : List.of("step03", "step12", "step17", "step25", "step27", "step84", "step89.fix")) {
			String with = String.valueOf(this.withOf(stepId));
			assertThat(with).as(stepId).contains("${arrival").contains("history=").contains("${decisions");
		}
		assertThat(context).doesNotContainKey(Constants.WorkFlow.Context.DECISIONS);
	}

	/** 새로 쓴 명세는 한 번 점검하고, 찾은 것을 반영한 뒤에는 다시 점검하지 않고 승인으로 간다 */
	@Test
	void 점검이_찾은_것은_명세에_한_번_반영하고_승인에_보인다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		this.folder();
		this.chatModel.answer("{\"work\": \"w\", \"usual\": [], \"clashes\": [], \"findings\": [{\"problem\": \"ASKED_PROBLEM\", \"why\": \"w\", \"fix\": \"ASKED_FIX\"}]}");
		this.chatModel.answer("{\"work\": \"w\", \"usual\": [{\"did\": \"지운다\", \"then\": \"t\", \"open\": \"USUAL_OPEN\", \"fix\": \"USUAL_FIX\"}, {\"did\": \"찾는다\", \"then\": \"NO_PROBLEM\", \"open\": \"NO_ANSWER\", \"fix\": \"\"}],"
			+ " \"clashes\": [{\"behavior\": \"b\", \"system\": \"CLASH_SYSTEM\", \"asked\": \"\", \"reading\": \"CLASH_READING\"}], \"findings\": []}");
		this.chatModel.answer(SPEC);
		WorkflowStepper flow = this.atStep("step303");
		flow.put("spec", this.json(SPEC)).put("currentCode", "CURRENT_CODE");
		for (String stepId : List.of("step303", "step304", "step305", "step306", "step307", "step308", "step309")) {
			assertThat(flow.currentStepId()).as(flow.errorMessage()).isEqualTo(stepId);
			flow.step(stepId);
		}
		assertThat(flow.currentStepId()).isEqualTo("step88");
		assertThat(flow.state("specCheckError")).isNull();
		assertThat(String.valueOf(flow.state("specFindings")).trim()).isEqualTo("- ASKED_PROBLEM → ASKED_FIX\n- USUAL_OPEN → USUAL_FIX\n- 지금 시스템이 막는 것: CLASH_SYSTEM → CLASH_READING");
		// 뒤 점검은 앞 점검이 고치기로 한 것과 지금 코드를 받고, 반영은 찾은 것을 모두 받는다
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(1))).contains("ASKED_FIX", "CURRENT_CODE");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(2))).contains("USUAL_OPEN → USUAL_FIX", "CLASH_READING", "CURRENT_CODE");
		flow.jumpTo("step303");
		flow.step("step303");
		assertThat(flow.currentStepId()).isEqualTo("step09");
		flow.step("step09");
		assertThat(String.valueOf(this.pendingApproval(flow.execution()).notes())).contains("USUAL_FIX");
	}

	@Test
	void 점검이_찾은_것이_없으면_바로_승인으로_간다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		this.folder();
		String nothing = "{\"work\": \"w\", \"usual\": [{\"did\": \"찾는다\", \"then\": \"t\", \"open\": \"\", \"fix\": \"\"}], \"clashes\": [], \"findings\": []}";
		this.chatModel.answer(nothing, nothing);
		WorkflowStepper flow = this.atStep("step304");
		flow.put("spec", this.json(SPEC));
		for (String stepId : List.of("step304", "step305", "step306", "step307", "step308")) {
			assertThat(flow.currentStepId()).as(flow.errorMessage()).isEqualTo(stepId);
			flow.step(stepId);
		}
		assertThat(flow.state("specCheckError")).isNull();
		assertThat(flow.currentStepId()).isEqualTo("step09");
	}

	@Test
	@SuppressWarnings("unchecked")
	void 문서를_고치러_가는_결정은_모두_화면의_고치기_안내에_있다() {
		Map<String, Object> fixes = (Map<String, Object>) this.smSettings.fixGuide().get("decisions");
		for (StepDefinition step : this.workFlowRegistry.resolve(WORKFLOW_ID, null).steps()) {
			if (!(step instanceof ApprovalStepDefinition approval)) {
				continue;
			}
			for (String route : approval.decisionRoutes().keySet()) {
				if (route.endsWith("수정") || route.endsWith("재분석") || route.endsWith("다시 작성") || route.contains("고치기")) {
					assertThat(fixes).as(step.id() + " " + route).containsKey(route);
				}
			}
		}
	}

	/** 설정에 적은 step과 state가 정의와 맞지 않으면 화면이 단추를 조용히 감추므로 여기서 확인한다 */
	@Test
	void 다시_돌리는_경고의_설정은_실제_단계와_승인_안내를_가리킨다() {
		WorkFlowDefinition workflow = this.workFlowRegistry.resolve(WORKFLOW_ID, null);
		assertThat(this.smSettings.rerunNotices()).isNotEmpty();
		for (SmSettings.RerunNotice notice : this.smSettings.rerunNotices()) {
			StepDefinition step = workflow.stepOf(notice.step());
			assertThat(step).as(notice.step()).isNotNull();
			assertThat(step.output().values()).contains(notice.state());
			assertThat(notice.button()).isNotBlank();
			assertThat(notice.guide()).isNotBlank();
			boolean shown = false;
			for (StepDefinition one : workflow.steps()) {
				shown = shown || one instanceof ApprovalStepDefinition approval && approval.notes().toString().contains("${state." + notice.state() + ":}");
			}
			assertThat(shown).as(notice.state()).isTrue();
		}
	}

	/** 분석 서버가 꺼져 판정이 빠진 채 승인에 서면 사유가 보이고, 그 단계로 되감으면 이미 한 점검은 다시 하지 않고 승인으로 돌아온다 */
	@Test
	void 영향_판정이_빠진_설계_승인에서_판정부터_다시_돌린다() throws Exception {
		assumeFalse(this.chatModel.isLlmCall());
		when(this.knowledgeClient.latestRevision(anyString())).thenThrow(new KnowledgeCallException("SERVER_OFF"));
		Files.writeString(this.folder().resolve("03-1.design.json"), SmDesignSample.of("설계"));
		WorkflowStepper flow = this.atStep("step104");
		flow.put("projectId", "myApp").put("projectRevision", Map.of("sourceRoot", "/app/myApp")).put("madeCheck", Map.of("work", "w"))
			.put("impactTargets", List.of(Map.of("id", "CT-01", "kind", "TABLE", "target", "TB_BOARD", "change", "칸을 더한다")));
		while (flow.status() == WorkFlowExecutionStatus.RUNNING) {
			flow.step(flow.currentStepId());
		}
		assertThat(flow.currentStepId()).as(flow.errorMessage()).isEqualTo("step13");
		assertThat(String.valueOf(flow.state("impactCandidatesError"))).contains("SERVER_OFF");
		PendingApproval pending = this.workFlowExecutionService.pendingApproval(flow.execution());
		assertThat(pending.notes().toString()).contains("영향 판정을 하지 못했습니다", "SERVER_OFF");

		String executionId = flow.execution().executionId();
		int before = flow.stepIds().size();
		this.workFlowExecutionService.rewind(executionId, "step104", false);
		WorkFlowExecution again = this.awaitFinished(executionId);
		assertThat(again.status()).as(again.errorMessage()).isEqualTo(WorkFlowExecutionStatus.WAITING_APPROVAL);
		assertThat(this.stepIds(again).subList(before, this.stepIds(again).size())).startsWith("step104", "step311", "step99").doesNotContain("step312");
		assertThat(this.chatModel.prompts()).isEmpty();
	}

	/** 작업 폴더(입력 폴더/실행 시각)를 만듭니다. */
	private Path folder() throws IOException {
		Path folder = this.workDir.resolve(NOW);
		Files.createDirectories(folder);
		return folder;
	}

	/** 앞 step이 저장했을 값을 넣고 stepId부터 시작하는 실행을 만듭니다. */
	private WorkflowStepper atStep(String stepId) {
		WorkflowStepper flow = this.stepper(WORKFLOW_ID, this.workDir.toString().replace("\\", "/"));
		flow.put("now", NOW).put("request", "## 현업요청\n이미지 게시판\n## 소스경로\n/app/myApp").put("requirement", "# 요구사항").put("sourceDir", "/app/myApp");
		return flow.jumpTo(stepId);
	}

	/** step 정의의 with를 돌려줍니다(계산하지 않은 원래 글자). 검사 step의 fix는 "검사 step id.fix"로 찾습니다. */
	private Object withOf(String stepId) {
		StepDefinition step = this.workFlowRegistry.resolve(WORKFLOW_ID, null).stepOf(stepId);
		if (step instanceof AgentStepDefinition agent) {
			return agent.input();
		}
		throw new AssertionError("Agent step이 아닙니다: " + stepId);
	}

}
