package net.dstone.ai.tools.project;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.project.ProjectBuildService;
import net.dstone.ai.common.project.ProjectStore;
import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecutionStore;
import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * Workflow가 시작할 때 프로젝트의 현재 리비전(프로젝트 관리의 [Build] 결과)을 정하는 Tool입니다(TOOL step 전용).
 * 실행은 여기서 받은 리비전을 state에 두고 끝까지 그것만 씁니다. 그 사이에 새 리비전이 생겨도 영향이 없고,
 * 받아 간 리비전은 실행이 끝나기 전에는 지워지지 않습니다.
 *
 * revision을 주면(요청서가 "이 리비전 기준으로"라고 한 경우) 새로 받지 않고 그 리비전을 씁니다. 빌드에 성공한 리비전이 아니면 실패합니다.
 *
 * refresh=true면 먼저 형상관리에서 새 소스를 받아 빌드하고(프로젝트 관리의 [Build]와 같음) 그 리비전을 씁니다.
 * 형상관리가 없거나 빌드 설정이 없는 프로젝트는 갱신하지 않습니다. 갱신이나 빌드에 실패하면 지난 리비전으로 넘어가지 않습니다.
 *
 * 결과: {success, route: ok | none, projectId, revision, sourceRoot, revisionDir, kind, webRoot, classesDir, libDir, mainClass, message}
 *   route=none  빌드한 리비전이 없다. Workflow는 멈추지 않고, 서버 기동 테스트만 하지 못한다.
 *   success=false  프로젝트ID가 없거나 등록되지 않았다. refresh=true인데 갱신이나 빌드에 실패했다.
 * </pre>
 */
@AiTool(stepOnly = true)
public class ProjectRevisionTool extends BaseObject {

	@Autowired
	private ProjectStore projectStore;

	@Autowired
	private ProjectBuildService projectBuildService;

	@Autowired
	private WorkFlowExecutionStore executionStore;

	@Tool(description = "프로젝트 관리에 등록된 프로젝트의 현재 리비전(빌드된 소스와 산출물 위치)을 돌려준다. refresh=true면 형상관리에서 새 소스를 받아 빌드한 뒤 돌려준다. "
		+ "{success, route: ok | none, projectId, revision, sourceRoot, kind, webRoot, classesDir, libDir, referenceProjects, message}. 빌드한 리비전이 없으면 route=none.")
	public Map<String, Object> resolveProjectRevision(@ToolParam(description = "프로젝트ID(요청서의 프로젝트ID)") String projectId,
			@ToolParam(required = false, description = "true면 형상관리에서 새 소스를 받아 빌드한 뒤 그 리비전을 쓴다. 기본 false") Boolean refresh,
			@ToolParam(required = false, description = "쓸 리비전 이름. 주면 refresh와 상관없이 새로 받지 않고 이 리비전(빌드에 성공한 것)을 쓴다. 비우면 현재 리비전") String revision,
			ToolContext toolContext) {
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		String id = projectId == null ? "" : projectId.trim();
		if (id.isEmpty()) {
			result.put("success", Boolean.FALSE);
			result.put("message", "요청서에 프로젝트ID가 없습니다. '## 프로젝트ID' 절에 프로젝트 관리에 등록한 ID를 적으십시오.");
			return result;
		}
		if (this.projectStore.settings(id) == null) {
			result.put("success", Boolean.FALSE);
			result.put("message", "프로젝트 관리에 없는 프로젝트ID입니다: " + id);
			return result;
		}
		StepRef stepRef = StepRef.from(toolContext);
		String executionId = stepRef == null ? null : stepRef.executionId();
		String chosen = revision == null || revision.isBlank() ? null : revision.trim();
		String refreshed = "";
		Map<String, Object> resolved;
		try {
			if (chosen != null) {
				refreshed = "요청서가 정한 리비전 " + chosen + "을 씁니다(새로 받지 않음). ";
			} else if (Boolean.TRUE.equals(refresh)) {
				ProjectBuildService.BuildOutcome outcome = this.projectBuildService.refresh(id, this.requesterOf(executionId));
				if (outcome == null) {
					refreshed = "형상관리나 빌드 설정이 없는 프로젝트라 갱신하지 않았습니다. ";
				} else if (!outcome.ok()) {
					return fail(result, "리비전 갱신에 실패했습니다. " + outcome.message());
				} else {
					chosen = outcome.revision();
					refreshed = outcome.message() + ". ";
				}
			}
			resolved = this.projectBuildService.resolveAndPin(id, chosen, executionId);
			if (resolved == null && revision != null && !revision.isBlank()) {
				return fail(result, "요청서에 적은 리비전을 쓸 수 없습니다(프로젝트 관리에서 빌드에 성공한 리비전이어야 합니다): " + revision.trim());
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return fail(result, "리비전 갱신이 중단됐습니다.");
		} catch (IOException e) {
			return fail(result, "리비전을 준비하지 못했습니다: " + e.getMessage());
		} catch (IllegalArgumentException e) {
			return fail(result, "리비전을 준비하지 못했습니다: " + e.getMessage());
		}
		result.put("success", Boolean.TRUE);
		// 설계 Agent가 본뜰 기능을 찾을 때 함께 볼 다른 프로젝트('프로젝트ID: 용도' 한 줄에 하나). 없으면 빈 글
		Object references = this.projectStore.settings(id).get("referenceProjects");
		result.put("referenceProjects", references == null ? "" : String.valueOf(references));
		if (resolved == null) {
			result.put("route", "none");
			result.put("projectId", id);
			// 분석·컴파일 확인은 소스 디렉토리로 계속한다(그 폴더의 클래스가 최신이어야 컴파일 확인이 맞다)
			Object sourceDir = this.projectStore.settings(id).get("sourceDir");
			result.put("sourceRoot", sourceDir == null ? "" : String.valueOf(sourceDir));
			result.put("message", refreshed + "빌드된 리비전이 없습니다. 프로젝트 관리에서 [Build]를 누르면 서버 기동 테스트를 할 수 있습니다. 이번 실행은 서버 기동 테스트 없이 진행합니다.");
			return result;
		}
		result.put("route", "ok");
		result.putAll(resolved);
		result.put("message", refreshed + "리비전 " + resolved.get("revision") + "(" + resolved.get("kind") + ")를 씁니다. 소스: " + resolved.get("sourceRoot"));
		return result;
	}

	/** 빌드 기록에 남길 요청자(실행을 시작한 사람). 알 수 없으면 workflow. */
	private String requesterOf(String executionId) {
		if (executionId == null) {
			return "workflow";
		}
		try {
			String user = this.executionStore.find(executionId).requestedBy();
			return user == null || user.isEmpty() ? "workflow" : user;
		} catch (IllegalArgumentException e) {
			return "workflow";
		}
	}

	private static Map<String, Object> fail(Map<String, Object> result, String message) {
		result.put("success", Boolean.FALSE);
		result.put("message", message);
		return result;
	}

}
