package net.dstone.ai.runtime.definitionset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import net.dstone.ai.common.definition.agent.AgentDefinition;
import net.dstone.ai.common.definition.skill.SkillDefinition;
import net.dstone.ai.common.registry.AgentRegistry;
import net.dstone.ai.common.registry.SkillRegistry;
import net.dstone.ai.common.registry.WorkFlowRegistry;
import net.dstone.ai.support.InMemoryDefinitionSetStore;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * 정의 묶음(DefinitionSets) 시험입니다. 설계 4.3의 1~4번 중 묶음 자체에 대한 부분(저장, 다시 만들기, 같은 내용 = 같은 id, 풀어 둔 폴더)을 봅니다.
 * 정의 파일은 main의 conf/definitions를 그대로 쓰고, 바꾸는 내용은 build()의 changes로만 만듭니다(파일은 건드리지 않습니다).
 * </pre>
 */
public class DefinitionSetsTest extends WorkflowTestBase {

	@Autowired
	private DefinitionSets definitionSets;
	@Autowired
	private DefinitionSetStore store;
	@Autowired
	private AgentRegistry agentRegistry;
	@Autowired
	private SkillRegistry skillRegistry;
	@Autowired
	private WorkFlowRegistry workFlowRegistry;

	/** 아무 Agent 파일 하나의 경로와 내용에 주석 한 줄을 붙인 changes를 만듭니다(프롬프트 끝에 붙는 글자라 검사는 그대로 통과합니다). */
	private Map<String, String> agentChange(String mark) {
		DefinitionSet current = this.definitionSets.current();
		String path = null;
		for (String candidate : current.files().keySet()) {
			if (candidate.startsWith("agents/") && candidate.endsWith(".md")) {
				path = candidate;
				break;
			}
		}
		assertThat(path).isNotNull();
		Map<String, String> changes = new HashMap<String, String>();
		changes.put(path, current.files().get(path) + "\n" + mark + "\n");
		return changes;
	}

	@Test
	void 기동하면_현재_묶음이_저장소에_들어_있다() {
		DefinitionSet current = this.definitionSets.current();
		assertThat(current.id()).hasSize(16);
		assertThat(current.source()).isEqualTo("BOOT");
		assertThat(this.store.exists(current.id())).isTrue();
		assertThat(this.store.countFiles(current.id())).isEqualTo(current.files().size());
		// 등록된 정의와 같은 개수
		assertThat(current.agents()).hasSameSizeAs(this.agentRegistry.all());
		assertThat(current.skills()).hasSameSizeAs(this.skillRegistry.all());
		assertThat(current.workflows()).hasSameSizeAs(this.workFlowRegistry.all());
	}

	@Test
	void 같은_내용은_같은_id이고_행이_늘지_않는다() {
		InMemoryDefinitionSetStore memory = (InMemoryDefinitionSetStore) this.store;
		int before = memory.setCount();
		DefinitionSet same = this.definitionSets.build(new HashMap<String, String>(), "RELOAD", "같은 내용");
		assertThat(same.id()).isEqualTo(this.definitionSets.current().id());
		assertThat(memory.setCount()).isEqualTo(before);
		assertThat(DefinitionSets.computeId(same.files())).isEqualTo(same.id());
	}

	@Test
	void 바꾼_내용은_다른_id이고_현재_묶음은_그대로다() {
		String currentId = this.definitionSets.current().id();
		DefinitionSet built = this.definitionSets.build(this.agentChange("<!-- build-test-1 -->"), "CANDIDATE", "시험 후보");
		assertThat(built.id()).isNotEqualTo(currentId);
		assertThat(built.parentId()).isEqualTo(currentId);
		assertThat(built.source()).isEqualTo("CANDIDATE");
		assertThat(this.definitionSets.current().id()).isEqualTo(currentId);
		assertThat(this.store.exists(built.id())).isTrue();
		// 내용이 같은 변경을 또 만들면 같은 id
		DefinitionSet again = this.definitionSets.build(this.agentChange("<!-- build-test-1 -->"), "CANDIDATE", "시험 후보");
		assertThat(again.id()).isEqualTo(built.id());
	}

	@Test
	void 캐시를_비워도_저장소의_글자로_같은_묶음을_다시_만든다() {
		DefinitionSet built = this.definitionSets.build(this.agentChange("<!-- rebuild-test -->"), "CANDIDATE", "다시 만들기 시험");
		this.definitionSets.clearCache();
		DefinitionSet restored = this.definitionSets.get(built.id());
		assertThat(restored).isNotSameAs(built);
		assertThat(restored.id()).isEqualTo(built.id());
		assertThat(restored.files()).isEqualTo(built.files());
		assertThat(restored.agents().keySet()).isEqualTo(built.agents().keySet());
		assertThat(restored.workflows().keySet()).isEqualTo(built.workflows().keySet());
		assertThat(restored.skills().keySet()).isEqualTo(built.skills().keySet());
		assertThat(restored.source()).isEqualTo("CANDIDATE");
		assertThat(restored.label()).isEqualTo("다시 만들기 시험");
		// 바꾼 프롬프트가 그대로 들어 있다
		boolean found = false;
		for (AgentDefinition agent : restored.agents().values()) {
			if (agent.promptText() != null && agent.promptText().contains("<!-- rebuild-test -->")) {
				found = true;
			}
		}
		assertThat(found).isTrue();
	}

	@Test
	void 없는_묶음은_오류다() {
		assertThatThrownBy(new org.assertj.core.api.ThrowableAssert.ThrowingCallable() {
			@Override
			public void call() {
				DefinitionSetsTest.this.definitionSets.get("0123456789abcdef");
			}
		}).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void 틀린_정의는_저장하지_않고_오류다() {
		InMemoryDefinitionSetStore memory = (InMemoryDefinitionSetStore) this.store;
		int before = memory.setCount();
		Map<String, String> changes = new HashMap<String, String>();
		changes.put("agents/common/broken-test-agent.md", "머리말이 없는 파일");
		assertThatThrownBy(new org.assertj.core.api.ThrowableAssert.ThrowingCallable() {
			@Override
			public void call() {
				DefinitionSetsTest.this.definitionSets.build(changes, "CANDIDATE", "틀린 것");
			}
		}).isInstanceOf(IllegalStateException.class);
		assertThat(memory.setCount()).isEqualTo(before);
	}

	@Test
	void 풀어_둔_폴더에서_Skill_파일을_읽는다() {
		DefinitionSet built = this.definitionSets.build(this.agentChange("<!-- extract-test -->"), "CANDIDATE", "폴더 시험");
		this.definitionSets.clearCache();
		DefinitionSet restored = this.definitionSets.get(built.id());
		assertThat(new File(restored.baseDir(), ".extracted")).exists();
		assertThat(restored.skills()).isNotEmpty();
		for (SkillDefinition skill : restored.skills().values()) {
			assertThat(skill.baseDir()).startsWith(restored.baseDir());
			assertThat(new File(skill.baseDir(), "SKILL.md")).exists();
		}
		// 참고 파일(SKILL.md 말고 같은 폴더의 다른 파일)도 묶음에 들어 있다
		for (String path : restored.files().keySet()) {
			if (path.startsWith("skills/")) {
				assertThat(new File(restored.baseDir(), path)).exists();
			}
		}
	}

	@Test
	void 묶음_폴더가_지워져도_다시_쓸_때_다시_푼다() throws Exception {
		DefinitionSet built = this.definitionSets.build(this.agentChange("<!-- folder-recover-test -->"), "CANDIDATE", "폴더 복구 시험");
		org.springframework.util.FileSystemUtils.deleteRecursively(new File(built.baseDir()).toPath());
		assertThat(new File(built.baseDir())).doesNotExist();
		DefinitionSet again = this.definitionSets.get(built.id());
		assertThat(new File(again.baseDir(), ".extracted")).exists();
		for (SkillDefinition skill : again.skills().values()) {
			assertThat(new File(skill.baseDir(), "SKILL.md")).exists();
		}
	}

	@Test
	void 찾는_규칙은_레지스트리와_같다() {
		DefinitionSet current = this.definitionSets.current();
		for (String agentId : current.agents().keySet()) {
			assertThat(current.isAgentAllowed(agentId, "anyone")).isEqualTo(AgentRegistry.isAllowedIn(this.agentRegistry.all(), agentId, "anyone"));
		}
		assertThat(current.isAgentAllowed("no-such-agent", null)).isFalse();
		assertThatThrownBy(new org.assertj.core.api.ThrowableAssert.ThrowingCallable() {
			@Override
			public void call() {
				DefinitionSetsTest.this.definitionSets.current().resolveWorkflow("no-such-workflow", null);
			}
		}).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void publish하면_현재_묶음이_바뀐다() {
		DefinitionSet before = this.definitionSets.current();
		try {
			DefinitionSet built = this.definitionSets.build(this.agentChange("<!-- publish-test -->"), "DESIGNER", "publish 시험");
			this.definitionSets.publish(built);
			assertThat(this.definitionSets.current().id()).isEqualTo(built.id());
			assertThat(this.definitionSets.get(null).id()).isEqualTo(built.id());
			assertThat(this.definitionSets.get(before.id()).id()).isEqualTo(before.id());
		} finally {
			this.definitionSets.publish(before);
		}
	}

}
