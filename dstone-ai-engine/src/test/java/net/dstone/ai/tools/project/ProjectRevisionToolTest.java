package net.dstone.ai.tools.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import net.dstone.ai.common.project.ProjectBuildService;
import net.dstone.ai.common.project.ProjectStore;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecutionStore;

/**
 * 요청서가 리비전을 정한 경우(revision 인자)의 resolveProjectRevision을 시험합니다. 저장소와 빌드 서비스는 가짜입니다.
 */
class ProjectRevisionToolTest {

	private ProjectBuildService build;
	private ProjectRevisionTool tool;

	@BeforeEach
	void setUp() throws Exception {
		this.build = mock(ProjectBuildService.class);
		ProjectStore store = mock(ProjectStore.class);
		Map<String, Object> project = new HashMap<String, Object>();
		project.put("sourceDir", "/src");
		when(store.settings("app")).thenReturn(project);
		this.tool = new ProjectRevisionTool();
		ReflectionTestUtils.setField(this.tool, "projectStore", store);
		ReflectionTestUtils.setField(this.tool, "projectBuildService", this.build);
		ReflectionTestUtils.setField(this.tool, "executionStore", mock(WorkFlowExecutionStore.class));
		Map<String, Object> resolved = new HashMap<String, Object>();
		resolved.put("revision", "r1");
		resolved.put("kind", "WAR");
		resolved.put("sourceRoot", "/rev/r1/src");
		when(this.build.resolveAndPin(anyString(), eq("r1"), any())).thenReturn(resolved);
		when(this.build.resolveAndPin(anyString(), eq("ghost"), any())).thenReturn(null);
	}

	@Test
	void 요청서가_정한_리비전은_새로_받지_않고_그것을_쓴다() throws Exception {
		Map<String, Object> result = this.tool.resolveProjectRevision("app", Boolean.TRUE, " r1 ", null);
		assertThat(result.get("success")).isEqualTo(Boolean.TRUE);
		assertThat(result.get("route")).isEqualTo("ok");
		assertThat(result.get("revision")).isEqualTo("r1");
		assertThat((String) result.get("message")).contains("요청서가 정한 리비전 r1");
		verify(this.build, never()).refresh(anyString(), anyString());
	}

	@Test
	void 요청서의_리비전을_쓸_수_없으면_다른_리비전으로_넘어가지_않고_실패한다() throws Exception {
		Map<String, Object> result = this.tool.resolveProjectRevision("app", Boolean.TRUE, "ghost", null);
		assertThat(result.get("success")).isEqualTo(Boolean.FALSE);
		assertThat((String) result.get("message")).contains("ghost").contains("빌드에 성공한");
		verify(this.build, never()).refresh(anyString(), anyString());
	}

	@Test
	void 리비전이_비어_있으면_지금까지처럼_현재_리비전을_쓴다() throws Exception {
		Map<String, Object> current = new HashMap<String, Object>();
		current.put("revision", "cur");
		current.put("kind", "WAR");
		when(this.build.resolveAndPin("app", null, null)).thenReturn(current);
		Map<String, Object> result = this.tool.resolveProjectRevision("app", Boolean.FALSE, "  ", null);
		assertThat(result.get("route")).isEqualTo("ok");
		assertThat(result.get("revision")).isEqualTo("cur");
	}

}
