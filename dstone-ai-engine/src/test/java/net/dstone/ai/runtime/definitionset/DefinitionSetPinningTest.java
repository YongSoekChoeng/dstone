package net.dstone.ai.runtime.definitionset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;

import net.dstone.ai.common.consts.WorkFlowExecutionStatus;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.support.ScriptedChatModel;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * 실행이 시작할 때의 정의 묶음을 끝까지 쓰는지 봅니다(설계 4.3의 1~4번).
 *   1. 승인을 기다리는 사이 정의를 바꿔 등록해도, 승인한 뒤의 흐름은 옛 정의를 따른다.
 *   2. 엔진을 다시 띄운 것처럼 메모리 캐시를 비워도(DB의 글자로 묶음을 다시 만들어도) 같다.
 *   3. 지정한 묶음으로 돌린 실행의 Agent와 Sub Agent(다른 스레드에서 도는 것 포함)가 그 묶음의 프롬프트를 쓴다.
 * 정의 파일은 main의 conf/definitions를 그대로 쓰고, 바꾸는 내용은 build()로만 만듭니다(파일은 건드리지 않습니다).
 * </pre>
 */
public class DefinitionSetPinningTest extends WorkflowTestBase {

	private static final String APPROVAL_WORKFLOW = "sample-approval-pause-resume";
	private static final String APPROVAL_PATH = "workflows/sample/sample-approval-pause-resume.yml";

	@Autowired
	private DefinitionSets definitionSets;

	/** 승인(APPROVED)이 실패로, 반려(REJECTED)가 정상 종료로 이어지게 뒤집은 Workflow 파일을 담은 changes */
	private Map<String, String> swappedRoutes() {
		String text = this.definitionSets.current().files().get(APPROVAL_PATH);
		String swapped = text.replace("APPROVED: END", "APPROVED: @@").replace("REJECTED: FAIL", "REJECTED: END").replace("APPROVED: @@", "APPROVED: FAIL");
		assertThat(swapped).isNotEqualTo(text);
		Map<String, String> changes = new HashMap<String, String>();
		changes.put(APPROVAL_PATH, swapped);
		return changes;
	}

	@Test
	void 승인을_기다리는_사이_정의를_바꿔도_그_실행은_옛_정의로_끝난다() {
		DefinitionSet before = this.definitionSets.current();
		try {
			WorkFlowExecution waiting = this.run(APPROVAL_WORKFLOW, "승인 테스트");
			assertThat(waiting.status()).isEqualTo(WorkFlowExecutionStatus.WAITING_APPROVAL);
			assertThat(waiting.definitionSetId()).isEqualTo(before.id());

			DefinitionSet changed = this.definitionSets.build(this.swappedRoutes(), "DESIGNER", "승인 길 뒤집기");
			this.definitionSets.publish(changed);

			// 새 정의였다면 APPROVED는 FAIL로 갔을 것이다. 옛 정의를 따르므로 DONE이다.
			WorkFlowExecution done = this.decide(waiting, "APPROVED", null);
			assertThat(done.status()).isEqualTo(WorkFlowExecutionStatus.DONE);
			assertThat(done.definitionSetId()).isEqualTo(before.id());

			// 지금 시작하는 실행은 새 정의를 따른다
			WorkFlowExecution fresh = this.run(APPROVAL_WORKFLOW, "승인 테스트");
			assertThat(fresh.definitionSetId()).isEqualTo(changed.id());
			assertThat(this.decide(fresh, "APPROVED", null).status()).isEqualTo(WorkFlowExecutionStatus.FAILED);
		} finally {
			this.definitionSets.publish(before);
		}
	}

	@Test
	void 캐시를_비워도_옛_정의로_끝난다() {
		DefinitionSet before = this.definitionSets.current();
		try {
			WorkFlowExecution waiting = this.run(APPROVAL_WORKFLOW, "승인 테스트");
			this.definitionSets.publish(this.definitionSets.build(this.swappedRoutes(), "DESIGNER", "승인 길 뒤집기"));
			this.definitionSets.clearCache(); // 엔진을 다시 띄운 것처럼: 옛 묶음은 DB의 글자에서 다시 만들어야 한다

			WorkFlowExecution done = this.decide(waiting, "APPROVED", null);
			assertThat(done.status()).isEqualTo(WorkFlowExecutionStatus.DONE);
		} finally {
			this.definitionSets.publish(before);
		}
	}

	@Test
	void 지정한_묶음으로_돌린_실행은_그_묶음의_Agent_프롬프트를_쓴다() {
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		String path = "agents/sample/sample-basic-echo-agent.md";
		Map<String, String> changes = new HashMap<String, String>();
		changes.put(path, this.definitionSets.current().files().get(path) + "\nPIN-MARK-AGENT\n");
		DefinitionSet marked = this.definitionSets.build(changes, "CANDIDATE", "Agent 프롬프트 표시");

		this.chatModel.answer("지정 묶음의 답");
		String id = this.workFlowExecutionService.submitAsync(marked.id(), "sample-agent-basic-echo", "test-pin-agent", null, "안녕", null);
		WorkFlowExecution done = this.awaitFinished(id);
		assertThat(done.status()).isEqualTo(WorkFlowExecutionStatus.DONE);
		assertThat(done.definitionSetId()).isEqualTo(marked.id());
		assertThat(this.promptsWith("PIN-MARK-AGENT")).hasSize(1);

		// 같은 Workflow를 지정 없이 돌리면 현재 묶음이라 표시가 없다
		this.chatModel.answer("현재 묶음의 답");
		WorkFlowExecution plain = this.run("sample-agent-basic-echo", "안녕");
		assertThat(plain.definitionSetId()).isEqualTo(this.definitionSets.current().id());
		assertThat(this.promptsWith("PIN-MARK-AGENT")).hasSize(1);
	}

	@Test
	void 다른_스레드에서_도는_Sub_Agent도_실행의_묶음을_쓴다() {
		assumeFalse(this.chatModel.isLlmCall(), "미리 넣은 답으로 Tool 흐름을 확인하는 테스트라 실제 LLM을 부를 때는 건너뜁니다.");
		String path = "agents/sample/sample-skill-agent.md";
		Map<String, String> changes = new HashMap<String, String>();
		changes.put(path, this.definitionSets.current().files().get(path) + "\nPIN-MARK-CHILD\n");
		DefinitionSet marked = this.definitionSets.build(changes, "CANDIDATE", "Sub Agent 프롬프트 표시");

		String parent = "조율 담당";
		String child = "SQL 문을 검토하는 AI 어시스턴트";
		this.chatModel.answerToolCallsWhen(parent, "sample-skill-agent", "{\"input\": \"SELECT 1\", \"run_in_background\": true}");
		this.chatModel.answerToolCallsWhen(parent, "TaskOutput", "{\"task_id\": \"task-1\"}");
		this.chatModel.answerWhen(parent, "1) 통과");
		this.chatModel.answerWhen(child, "결과: 통과");

		String id = this.workFlowExecutionService.submitAsync(marked.id(), "sample-agent-subagent-background", "test-pin-child", null, "SELECT 1 검토", null);
		WorkFlowExecution done = this.awaitFinished(id);
		assertThat(done.status()).isEqualTo(WorkFlowExecutionStatus.DONE);
		List<String> childPrompts = this.promptsWith(child);
		assertThat(childPrompts).hasSize(1);
		assertThat(childPrompts.get(0)).contains("PIN-MARK-CHILD");
	}

	private List<String> promptsWith(String marker) {
		List<String> result = new ArrayList<String>();
		for (Prompt prompt : this.chatModel.prompts()) {
			String text = ScriptedChatModel.textOf(prompt);
			if (text.contains(marker)) {
				result.add(text);
			}
		}
		return result;
	}

}
