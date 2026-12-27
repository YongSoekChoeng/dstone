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
import net.dstone.ai.common.definition.workflow.step.AgentStepDefinition;
import net.dstone.ai.common.definition.workflow.step.ApprovalStepDefinition;
import net.dstone.ai.common.definition.workflow.step.StepDefinition;
import net.dstone.ai.common.exception.KnowledgeCallException;
import net.dstone.ai.common.knowledge.KnowledgeClient;
import net.dstone.ai.runtime.workflow.execution.WorkFlowContext;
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
 * - [~ 수정]을 고르면 문서 수정 Agent가 그 의견을 지시로 받는다.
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
		Files.writeString(folder.resolve("02.impact.md"), "# 영향도", StandardCharsets.UTF_8);
		String design = folder.resolve("03-1.design.json").toString().replace("\\", "/");
		when(this.knowledgeClient.get(anyString(), any())).thenReturn(this.objectMapper.createObjectNode());
		this.chatModel.answerToolCalls("knowledgeTableUsage", "{\"projectId\": \"myApp\", \"table\": \"TB_BOARD\"}",
			"setFields", "{\"filePath\": \"" + design + "\", \"fields\": {\"title\": \"설계\"}}",
			"recordItem", "{\"filePath\": \"" + folder.resolve("03-2.taskitems.json").toString().replace("\\", "/")
				+ "\", \"item\": {\"id\": \"TASK-ITEM-01\"}, \"list\": \"items\"}");
		this.chatModel.answer(design);

		WorkflowStepper flow = this.atStep("step09");
		flow.step("step09");
		assertThat(flow.status()).isEqualTo(WorkFlowExecutionStatus.WAITING_APPROVAL);

		PendingApproval pending = this.pendingApproval(flow.execution());
		// 설계서가 있고 앞 문서가 그대로이며 의견도 없으면 맞추지 않으므로, 형식 고치기나 설계 승인이 받을 수도 있다(step117)
		// 이름 앞 순번은 디자이너에서 저장할 때마다 다시 매겨지므로 숫자는 보지 않는다
		assertThat(pending.receivers().get("승인(설계진행)")).containsPattern("step37 \\d+(-\\d+)*-기존 설계서 맞춤 · document-revise-agent").containsPattern("step12 \\d+(-\\d+)*-아키텍처 설계 · sm-architect-agent");
		assertThat(pending.receivers().get("영향도 수정")).matches("step26 \\d+(-\\d+)*-영향도분석서 수정 · document-revise-agent");
		assertThat(pending.receivers().get("중지")).isEqualTo("종료(STOP)");

		flow.decide("승인(설계진행)", "공통 코드 테이블도 같이 봐 주세요");
		flow.step("step228"); // 도우미가 고쳤을 수 있는 영향도 원본을 다시 읽는다
		flow.step("step160"); // 승인 때 답한 결정을 결정 목록에 반영한다
		flow.step("step229");
		flow.step("step10");
		flow.step("step46"); // 영향도분석서에 '참고 기능' 절이 없으면 본뜰 기능의 코드 없이 설계로 간다
		flow.step("step11"); // 설계서가 아직 없으므로 새로 쓰는 길로 간다
		flow.step("step195"); // 옛 태스크아이템 원본을 지운다
		flow.step("step200"); // 옛 설계 원본을 지운다
		flow.step("step12");

		assertThat(flow.status()).isNotEqualTo(WorkFlowExecutionStatus.FAILED);
		String prompt = ScriptedChatModel.textOf(this.chatModel.prompts().get(0));
		assertThat(prompt).contains("영향도 분석 승인(step09)의 결정: 승인(설계진행) (승인자 tester)").contains("공통 코드 테이블도 같이 봐 주세요");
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
		Files.writeString(folder.resolve("02.impact.md"), "# 영향도", StandardCharsets.UTF_8);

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

		WorkflowStepper flow = this.atStep("step06");
		flow.put("spec", this.json(SPEC));
		flow.step("step06");
		flow.decide("요구사항분석서 수정", "B-01 확인 기준을 10건씩으로 고쳐 주세요");
		assertThat(flow.currentStepId()).isEqualTo("step39");
		flow.step("step39");

		assertThat(flow.status()).isNotEqualTo(WorkFlowExecutionStatus.FAILED);
		assertThat(flow.currentStepId()).isEqualTo("step88");
		String prompt = ScriptedChatModel.textOf(this.chatModel.prompts().get(0));
		assertThat(prompt).contains("리뷰 불통과 처리 결정(step06)의 결정: 요구사항분석서 수정").contains("B-01 확인 기준을 10건씩으로")
			.contains("목록이 보인다").contains("[Skill: spec-checklist]");

		// 원본 JSON을 저장하고, ID 연결을 검사하고(문제 없음), 사람이 읽을 문서를 그린다.
		for (String stepId : List.of("step88", "step89", "step125", "step92", "step93", "step94")) {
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

		WorkflowStepper flow = this.atStep("step06");
		flow.put("spec", this.json(SPEC));
		flow.step("step06");
		flow.decide("요구사항분석서 수정", "- Q-01 (B-02) 빈 줄 클릭을 막을까요?\n  ==>> 해당 없음(B-02): 이 경우는 이 시스템에서 일어나지 않습니다. B-02을(를) 요구 명세에서 빼 주세요. 이유: 목록에 빈 줄이 없음");
		flow.step("step39");
		flow.step("step88");
		flow.step("step89");

		// 연결 검사가 남은 B-02를 잡아 같은 step 안의 fix가 한 번 고친다
		assertThat(flow.currentStepId()).isEqualTo("step88");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(1))).contains("사람이 해당 없음으로 답한 행동이 아직 behaviors에 있습니다").contains("notApplicable에 옮기세요: B-02");
		for (String stepId : List.of("step88", "step89", "step125", "step92")) {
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
		for (String stepId : List.of("step88", "step89")) {
			flow.step(stepId);
		}
		assertThat(flow.currentStepId()).isEqualTo("step88");
		String prompt = ScriptedChatModel.textOf(this.chatModel.prompts().get(0));
		assertThat(prompt).contains("행동의 req가 요청 항목에 없습니다: R-09");
		// 고친 답도 그대로 끊겨 있으면, 같은 결정 안에서는 다시 부르지 않고 문서를 그리러 간다.
		for (String stepId : List.of("step88", "step89")) {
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
		flow.step("step89");
		// step89의 fix가 걸린 것을 받아 한 번 고치고, 저장(step88)부터 다시 본다
		assertThat(flow.currentStepId()).isEqualTo("step88");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0)))
			.contains("예시(examples)가 없는 규칙 행동입니다").contains("B-03")
			.contains("인용(quote)이 요청서와 사람의 결정에 그대로 없습니다").contains("B-01 \\\"사진 게시판\\\"");
		flow.step("step88");
		flow.step("step89");
		assertThat(flow.currentStepId()).isEqualTo("step125");
		flow.step("step125");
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
		flow.step("step89");
		assertThat(flow.currentStepId()).isEqualTo("step88");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("기본안을 따르는 행동이 없는 질문입니다").contains("Q-01");
		flow.step("step88");
		flow.step("step89");
		assertThat(flow.currentStepId()).isEqualTo("step125");
		flow.step("step125");
		flow.step("step92");
		assertThat(Files.readString(folder.resolve("01.customer_requirement.md"), StandardCharsets.UTF_8)).contains("B-02(함축): 등록 기능 — 질문 Q-01의 기본안");
	}

	@Test
	void 재개발을_고르면_설계서와_목록을_다시_읽고_개발로_간다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		// 지난 재개발이 설계서와 목록을 고쳐 둔 상태입니다. state에는 고치기 전 내용이 남아 있습니다.
		Path folder = this.folder();
		Files.writeString(folder.resolve("03-1.design.json"), "{\"title\": \"설계 (재개발 반영)\"}", StandardCharsets.UTF_8);
		Files.writeString(folder.resolve("03-2.taskitems.json"), "{\"items\": [], \"history\": [\"목록 (재개발 반영)\"]}", StandardCharsets.UTF_8);
		Files.createDirectories(folder.resolve("dev-resources"));
		Files.writeString(folder.resolve("dev-resources/A.java"), "class A {}", StandardCharsets.UTF_8);

		WorkflowStepper flow = this.atStep("step19");
		flow.put("docs", Map.of("design", "# 설계 (옛 내용)", "taskitems", "# 목록 (옛 내용)"));
		flow.put("serverCheck", Map.of("success", Boolean.TRUE, "url", "http://localhost:18080"));
		flow.put("develop", Map.of("unresolved", List.of("삭제 버튼 → 원인 추정 → 눌러서 확인")));
		flow.step("step19");
		assertThat(flow.status()).isEqualTo(WorkFlowExecutionStatus.WAITING_APPROVAL);
		PendingApproval pending = this.pendingApproval(flow.execution());
		assertThat(pending.receivers().get("재개발(서버 검증)")).matches("step17 \\d+(-\\d+)*-개발 · sm-developer-agent");
		assertThat(pending.links()).containsEntry("테스트 서버(마지막으로 반영한 코드)", "http://localhost:18080");
		assertThat(pending.notes()).containsEntry("개발할 때 확인하지 못한 것(뒤의 검증 전에 적은 글)", List.of("삭제 버튼 → 원인 추정 → 눌러서 확인"));

		flow.decide("재개발(서버 검증)", "업로드한 파일이 저장되지 않음");
		assertThat(flow.currentStepId()).isEqualTo("step65");
		flow.step("step65"); // 개발에 넘길 검증 결과(PASS 제외)
		flow.step("step70"); // 개발 전 개발 폴더 상태

		assertThat(flow.status()).isNotEqualTo(WorkFlowExecutionStatus.FAILED);
		assertThat(flow.currentStepId()).isEqualTo("step17");
		assertThat(this.chatModel.prompts()).isEmpty();
		// 재개발은 개발 폴더를 비우지 않습니다(비우는 step16는 설계 승인 뒤에만 지납니다).
		assertThat(folder.resolve("dev-resources/A.java")).exists();

		// 개발 step은 실행 직전에 설계서와 목록을 다시 읽어(read: docs) 고친 내용을 Agent에 넘긴다
		flow.put("projectId", "myApp").put("projectRevision", Map.of("sourceRoot", "/app/myApp"));
		flow.step("step17");
		assertThat(this.chatModel.prompts()).as("실행 오류: " + flow.errorMessage()).isNotEmpty();
		assertThat(flow.stateMap("docs").get("design")).isEqualTo("{\"title\": \"설계 (재개발 반영)\"}");
		assertThat(flow.stateMap("docs").get("taskitems")).isEqualTo("{\"items\": [], \"history\": [\"목록 (재개발 반영)\"]}");
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("설계 (재개발 반영)").contains("목록 (재개발 반영)");
	}

	@Test
	void 앞선_실행의_문서가_있으면_이어받아_새로_쓰지_않고_맞춘다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		Path carry = Files.createDirectories(this.workDir.resolve("carry-over"));
		Files.writeString(carry.resolve("01.customer_requirement.json"), SPEC.replace("이미지 게시판", "대고객용 회원가입"), StandardCharsets.UTF_8);
		Files.writeString(carry.resolve("02.impact.json"), SmImpactSample.json(SmImpactSample.empty()), StandardCharsets.UTF_8);
		// 영향도분석서의 기준 사본은 같은 실행의 것을 함께 이어받는다
		Files.createDirectories(carry.resolve("02.impact.basis"));
		Files.writeString(carry.resolve("02.impact.basis/01.customer_requirement.md"), "# 요구사항 BASIS", StandardCharsets.UTF_8);
		Path folder = this.workDir.resolve(NOW);
		this.chatModel.answer(SPEC.replace("이미지 게시판", "대고객용 회원가입").replace("\"changes\": []", "\"changes\": [\"이어받기: 반영 - 없음\"]"));

		WorkflowStepper flow = this.atStep("step80");
		flow.put("projectId", "myApp");
		for (String stepId : List.of("step80", "step85", "step95", "step84")) {
			assertThat(flow.currentStepId()).isEqualTo(stepId);
			flow.step(stepId);
		}

		assertThat(flow.status()).isNotEqualTo(WorkFlowExecutionStatus.FAILED);
		assertThat(flow.currentStepId()).isEqualTo("step88");
		// 이어받은 명세를 previous로 넘긴다.
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("대고객용 회원가입").contains("앞선 실행에서 검토하며 바로잡은 요구 명세");
		flow.step("step88");
		assertThat(Files.readString(folder.resolve("01.customer_requirement.json"), StandardCharsets.UTF_8)).contains("이어받기: 반영 - 없음");
		assertThat(folder.resolve("02.impact.json")).exists();
		assertThat(Files.readString(folder.resolve("02.impact.basis/01.customer_requirement.md"), StandardCharsets.UTF_8)).isEqualTo("# 요구사항 BASIS");
	}

	@Test
	void 리뷰_Agent는_사람의_결정을_근거로_받는다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		this.folder();
		// 인용(quote)은 요청서의 말이어야 기계 검사를 지나므로 그대로 둔다
		this.chatModel.answer(SPEC.replace("이미지 게시판", "외부 고객 회원가입").replace("\"quote\": \"외부 고객 회원가입\"", "\"quote\": \"이미지 게시판\""));
		this.chatModel.answer(DATA_SCOPE);
		this.chatModel.answer("{\"pass\": true, \"reason\": \"문제 없음\"}");

		WorkflowStepper flow = this.atStep("step06");
		flow.put("spec", this.json(SPEC));
		flow.step("step06");
		flow.decide("요구사항분석서 수정", "회원은 외부 고객입니다");
		for (String stepId : List.of("step39", "step88", "step89", "step125", "step92", "step93", "step94", "step04", "step05")) {
			assertThat(flow.currentStepId()).isEqualTo(stepId);
			flow.step(stepId);
		}

		assertThat(flow.currentStepId()).isEqualTo("step07");
		String prompt = ScriptedChatModel.textOf(this.chatModel.prompts().get(this.chatModel.prompts().size() - 1));
		assertThat(prompt).contains("[판정의 근거]").contains("회원은 외부 고객입니다").contains("외부 고객 회원가입");
	}

	@Test
	void 이어받을_문서가_없으면_처음부터_분석한다() {
		WorkflowStepper flow = this.atStep("step80");
		flow.step("step80");
		flow.step("step85");
		assertThat(flow.currentStepId()).isEqualTo("step03");
	}

	@Test
	void Agent_step은_모두_결정_기록을_읽는다() {
		Map<String, Object> context = WorkFlowContext.create(this.workDir.toString(), WORKFLOW_ID, "test");
		for (String stepId : List.of("step03", "step08", "step12", "step17", "step25", "step26", "step27", "step39", "step84", "step89.fix")) {
			String with = String.valueOf(this.withOf(stepId));
			assertThat(with).as(stepId).contains("${arrival").contains("history=${decisions");
		}
		assertThat(context).doesNotContainKey(Constants.WorkFlow.Context.DECISIONS);
	}

	@Test
	void 재개발에서_파일이_안_바뀌면_한_번_더_시키고_그래도_없으면_승인에서_멈춘다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		Path folder = this.folder();
		Files.createDirectories(folder.resolve("dev-resources"));
		Files.writeString(folder.resolve("dev-resources/A.java"), "class A {}", StandardCharsets.UTF_8);

		WorkflowStepper flow = this.atStep("step65");
		flow.put("verificationAll", List.of(Map.of("id", "T1", "result", "PASS"), Map.of("id", "T2", "result", "FAIL"), Map.of("id", "T3", "result", "BLOCKED")));
		flow.step("step65");
		assertThat(String.valueOf(flow.state("verificationOpen"))).contains("T2").contains("T3").doesNotContain("T1");
		flow.step("step70");
		// 개발이 아무것도 바꾸지 않고 끝난 것처럼 바로 비교합니다.
		flow.jumpTo("step66");
		flow.step("step66");
		assertThat(flow.currentStepId()).isEqualTo("step68");

		// 두 번째에도 안 바뀌면 한도를 다 써서 다시 부르지 않고 승인으로 갑니다.
		flow.put("docs", Map.of("design", "# 설계", "taskitems", "# 목록")).put("projectId", "myApp").put("projectRevision", Map.of("sourceRoot", "/app/myApp"));
		this.chatModel.answer("{\"completed\":1,\"pending\":0,\"pendingReasons\":[],\"unfinished\":0,\"notApplied\":[],\"reportedFixes\":[],\"unresolved\":[],\"taskitemsRecorded\":true,\"designSynced\":false}");
		flow.step("step68");
		flow.step("step66");
		assertThat(flow.currentStepId()).isEqualTo("step68");
		flow.step("step68");
		assertThat(flow.currentStepId()).isEqualTo("step69");
		assertThat(this.chatModel.prompts()).hasSize(1);
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("파일을 하나도 바꾸지 않고 끝났다");
		flow.step("step69");
		assertThat(flow.status()).isEqualTo(WorkFlowExecutionStatus.WAITING_APPROVAL);
		flow.decide("그대로 검증", "");
		assertThat(flow.currentStepId()).isEqualTo("step54");
	}

	@Test
	void 개발이_파일을_바꾸면_지금_흐름으로_간다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		Path folder = this.folder();
		Files.createDirectories(folder.resolve("dev-resources"));
		Files.writeString(folder.resolve("dev-resources/A.java"), "class A {}", StandardCharsets.UTF_8);

		WorkflowStepper flow = this.atStep("step70");
		flow.step("step70");
		Files.writeString(folder.resolve("dev-resources/A.java"), "class A { int x; }", StandardCharsets.UTF_8);
		flow.jumpTo("step66");
		flow.step("step66");

		assertThat(flow.currentStepId()).isEqualTo("step54");
	}

	@Test
	void 검증한_적이_없어도_재개발_준비는_그대로_넘어간다() throws IOException {
		this.folder();
		WorkflowStepper flow = this.atStep("step65");
		flow.step("step65"); // 지난 검토 의견과 보완 결과도 이 step의 clear가 비운다
		flow.step("step70"); // 개발 폴더가 없으면 실패 갈래로 개발에 간다

		assertThat(flow.status()).isNotEqualTo(WorkFlowExecutionStatus.FAILED);
		assertThat(flow.currentStepId()).isEqualTo("step17");
	}

	@Test
	void 설계와_개발완료_승인에서도_요구_명세부터_고칠_수_있다() throws IOException {
		this.folder();
		for (String stepId : List.of("step13", "step19")) {
			WorkflowStepper flow = this.atStep(stepId);
			flow.step(stepId);
			assertThat(this.pendingApproval(flow.execution()).receivers().get("요구사항 수정")).as(stepId).matches("step27 \\d+(-\\d+)*-요구 명세 수정 · sm-requirement-analyze-agent");
			flow.decide("요구사항 수정", "해지관리도 페이징을 넣어 주세요");
			assertThat(flow.currentStepId()).as(stepId).isEqualTo("step27");
		}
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
				if (route.endsWith("수정") || route.endsWith("재분석") || route.endsWith("다시 작성") || route.startsWith("재개발")) {
					assertThat(fixes).as(step.id() + " " + route).containsKey(route);
				}
			}
		}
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
