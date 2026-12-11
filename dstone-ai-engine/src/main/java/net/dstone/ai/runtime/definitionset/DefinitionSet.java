package net.dstone.ai.runtime.definitionset;

import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

import net.dstone.ai.common.definition.agent.AgentDefinition;
import net.dstone.ai.common.definition.skill.SkillDefinition;
import net.dstone.ai.common.definition.workflow.WorkFlowDefinition;
import net.dstone.ai.common.registry.AgentRegistry;
import net.dstone.ai.common.registry.WorkFlowRegistry;

/**
 * <pre>
 * 정의 묶음: Workflow, Agent, Skill 정의 전체의 한 시점 사본입니다. 한 번 만들면 바뀌지 않습니다.
 * 내용이 같으면 id도 같습니다(id는 정렬한 (경로, 내용 해시) 목록의 SHA-256 앞 16자).
 *
 * 실행은 시작할 때의 묶음을 끝까지 씁니다. 그래서 승인을 기다리는 사이에 정의를 고쳐도 그 실행은 옛 정의로 돕니다.
 * 찾는 규칙(caller 허용 검사)은 WorkFlowRegistry, AgentRegistry와 같은 코드를 씁니다.
 * </pre>
 *
 * @param id        묶음 id(16자)
 * @param parentId  이 묶음을 만들기 직전의 현재 묶음 id(없으면 null)
 * @param source    만든 이유(BOOT, RELOAD, DESIGNER, LEARNING, CANDIDATE, ROLLBACK)
 * @param label     사람이 읽을 설명(없으면 null)
 * @param mcpHash   MCP 정의 파일들의 해시(MCP는 묶음에 넣지 않고 해시만 남깁니다)
 * @param files     정의 폴더 기준 경로 → 파일 내용(Skill 참고 파일 포함, 정렬됨)
 * @param workflows Workflow 맵(id → 검사를 마친 정의)
 * @param agents    Agent 맵(id → 검사를 마친 정의)
 * @param skills    Skill 맵(이름 → 검사를 마친 정의). Skill의 baseDir은 baseDir() 아래입니다
 * @param baseDir   이 묶음의 파일을 풀어 둔 폴더(Skill 참고 파일을 읽는 곳)
 */
public record DefinitionSet(String id, String parentId, String source, String label, String mcpHash
		, Map<String, String> files
		, Map<String, WorkFlowDefinition> workflows
		, Map<String, AgentDefinition> agents
		, Map<String, SkillDefinition> skills
		, String baseDir) {

	/** 바뀌지 않는 사본으로 굳힙니다. */
	public DefinitionSet {
		files = Collections.unmodifiableMap(new TreeMap<String, String>(files));
		workflows = Map.copyOf(workflows);
		agents = Map.copyOf(agents);
		skills = Map.copyOf(skills);
	}

	/**
	 * id로 Workflow를 찾습니다. 없거나 caller가 쓸 수 없으면 IllegalArgumentException입니다.
	 *
	 * @param workflowId Workflow id
	 * @param caller     호출한 앱/서비스를 나타내는 식별자(tenant)
	 */
	public WorkFlowDefinition resolveWorkflow(String workflowId, String caller) {
		return WorkFlowRegistry.resolveIn(this.workflows, workflowId, caller);
	}

	/**
	 * id로 Agent를 찾습니다. 없거나 caller가 쓸 수 없으면 IllegalArgumentException입니다.
	 *
	 * @param agentId Agent id
	 * @param caller  호출한 앱/서비스를 나타내는 식별자(tenant)
	 */
	public AgentDefinition resolveAgent(String agentId, String caller) {
		return AgentRegistry.resolveIn(this.agents, agentId, caller);
	}

	/**
	 * caller가 이 Agent를 쓸 수 있는지만 알려줍니다(없는 Agent면 false).
	 *
	 * @param agentId Agent id
	 * @param caller  호출한 앱/서비스를 나타내는 식별자(tenant)
	 */
	public boolean isAgentAllowed(String agentId, String caller) {
		return AgentRegistry.isAllowedIn(this.agents, agentId, caller);
	}

	/**
	 * 이름으로 Skill을 찾습니다. 없으면 null입니다.
	 *
	 * @param name Skill 이름
	 */
	public SkillDefinition findSkill(String name) {
		return this.skills.get(name);
	}

}
