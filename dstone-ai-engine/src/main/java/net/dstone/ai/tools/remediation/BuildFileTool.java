package net.dstone.ai.tools.remediation;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;

/**
 * <pre>
 * 묶음 파일에 든 라이브러리 검출의 해결 버전으로 빌드 파일을 고치는 Tool입니다. 일은 BuildFileEdit가 합니다.
 * </pre>
 */
@AiTool(stepOnly = true)
public class BuildFileTool {

	/**
	 * <pre>
	 * YAML 예:
	 *   tool: updateBuildVersions
	 *   with: { groupFile: "${input}/remediation/approved.json", findingsFile: "${input}/remediation/merged.jsonl",
	 *           sourceRoot: "${state.sourceRoot}", overlayDir: "${input}/dev-resources",
	 *           repositories: [ "https://호스트/maven", "npm:https://호스트/npm" ] }
	 * </pre>
	 */
	@ReplaySafe(read = { "groupFile", "findingsFile", "sourceRoot", "dependencyFiles",
			"repositories", "decisionsFile" }, write = { "overlayDir" })
	@Tool(description = "묶음 파일(groupFile)에 든 라이브러리 검출의 해결 버전(facts.componentFixVersion)으로 빌드 파일(pom.xml, build.gradle, package.json)을 고쳐 바뀐 파일만 overlayDir에 쓴다. 원본은 두고, major 올림은 allowMajor가 아니면 건너뛴다. repositories를 주면 그 저장소에 배포된 버전 가운데 해결 버전 이상인 가장 낮은 정식판으로 올리고, 없으면 건너뛴다(noPublishedFix). 올린 것·jar를 바꿔야 하는 것·건너뛴 것(이유)을 돌려준다. decisionsFile이나 holdWhere를 주면 사람 확인이 필요한 묶음은 올리지 않고 held(묶음 id, 라이브러리, 이유)와 heldCount로 돌려준다.")
	public Map<String, Object> updateBuildVersions(
			@ToolParam(description = "올릴 묶음들이 든 묶음 파일 절대경로") String groupFile,
			@ToolParam(description = "enrichFindings를 거친 검출 목록 절대경로") String findingsFile,
			@ToolParam(description = "대상 앱 소스 루트의 절대경로") String sourceRoot,
			@ToolParam(description = "바뀐 파일을 쓸 폴더 절대경로(원본과 달라야 함)") String overlayDir,
			@ToolParam(required = false, description = "true면 major 버전이 바뀌는 올림도 한다(기본 false)") Boolean allowMajor,
			@ToolParam(required = false, description = "의존성 트리 파일(mvn dependency:tree의 결과) 목록. 있으면 같은 group·같은 버전으로 함께 쓰는 라이브러리도 같이 올린다") List<String> dependencyFiles,
			@ToolParam(required = false, description = "배포된 버전을 확인할 저장소 목록. 앞말이 없거나 maven:이면 maven 저장소(http/https/file: 주소 또는 로컬 저장소 폴더), npm:이면 npm 저장소 주소(예: npm:https://호스트). 없으면 확인하지 않는다") List<String> repositories,
			@ToolParam(required = false, description = "groupFile에서 올릴 묶음의 조건. 비우면 파일의 모든 묶음") Map<String, Object> where,
			@ToolParam(required = false, description = "올릴 묶음이 이 조건(where와 같은 방식)에 맞고 결정 목록에 그 묶음의 확정한 항목이 없으면 올리지 않는다(이유는 필드 이름)") Map<String, Object> holdWhere,
			@ToolParam(required = false, description = "결정 목록(JSON) 절대경로. 답하지 않은 항목이 있는 묶음은 올리지 않는다(이유 openDecision). 파일이 없으면 결정이 없는 것으로 본다") String decisionsFile) {
		try {
			return this.update(groupFile, findingsFile, sourceRoot, overlayDir, allowMajor, dependencyFiles, repositories, where, holdWhere,
					decisionsFile);
		} catch (IllegalArgumentException e) {
			return failure(e.getMessage());
		}
	}

	private Map<String, Object> update(String groupFile, String findingsFile, String sourceRoot, String overlayDir, Boolean allowMajor,
			List<String> dependencyFiles, List<String> repositories, Map<String, Object> where, Map<String, Object> holdWhere,
			String decisionsFile) {
		for (String path : new String[] { groupFile, findingsFile }) {
			if (path == null || !new File(path).isFile()) {
				throw new IllegalArgumentException("파일이 없습니다: " + path);
			}
		}
		if (sourceRoot == null || !new File(sourceRoot).isDirectory()) {
			throw new IllegalArgumentException("sourceRoot 폴더가 없습니다: " + sourceRoot);
		}
		if (overlayDir == null || overlayDir.isBlank()
				|| new File(overlayDir).getAbsoluteFile().toPath().normalize().equals(new File(sourceRoot).getAbsoluteFile().toPath().normalize())) {
			throw new IllegalArgumentException("overlayDir은 sourceRoot와 다른 폴더여야 합니다.");
		}
		try {
			boolean holding = (holdWhere != null && !holdWhere.isEmpty()) || (decisionsFile != null && !decisionsFile.isBlank());
			List<Map<String, Object>> groups = GroupDocument.select(GroupDocument.groups(GroupDocument.read(new File(groupFile))), where);
			Map<String, String> reasons = holding ? UpdateHold.reasons(groups, holdWhere,
					decisionsFile == null || decisionsFile.isBlank() ? null : new File(decisionsFile)) : new LinkedHashMap<String, String>();
			// 검출 id → 묶음 id
			Map<String, String> ids = new LinkedHashMap<String, String>();
			for (Map<String, Object> group : groups) {
				Object members = group.get("ids");
				if (members instanceof List) {
					for (Object id : (List<?>) members) {
						ids.put(String.valueOf(id), String.valueOf(group.get("id")));
					}
				}
			}
			Map<String, BuildFileEdit.Update> updates = new LinkedHashMap<String, BuildFileEdit.Update>();
			Map<String, String> skipped = new LinkedHashMap<String, String>();
			// 라이브러리 → 그것이 든 묶음, 미루는 묶음 id → 라이브러리들
			Map<String, String> owners = new LinkedHashMap<String, String>();
			Map<String, Set<String>> held = new LinkedHashMap<String, Set<String>>();
			for (Finding finding : FindingFile.readAll(new File(findingsFile))) {
				if (!Finding.COMPONENT.equals(finding.targetKind()) || !ids.containsKey(finding.id())) {
					continue;
				}
				String groupId = ids.get(finding.id());
				if (reasons.containsKey(groupId)) {
					hold(held, groupId, finding.component());
				} else {
					owners.put(finding.component(), groupId);
					UpdatePlan.collect(finding, allowMajor != null && allowMajor, updates, skipped);
				}
			}
			List<File> trees = new ArrayList<File>();
			if (dependencyFiles != null) {
				for (String path : dependencyFiles) {
					trees.add(new File(path));
				}
			}
			Map<String, String> families = UpdatePlan.addFamily(updates, DependencyTree.read(trees));
			holdRelated(updates, skipped, families, owners, reasons, held);
			Set<String> unknown = new LinkedHashSet<String>();
			List<Map<String, Object>> unpublished = new ArrayList<Map<String, Object>>();
			List<BuildFileEdit.Update> planned = new ArrayList<BuildFileEdit.Update>(updates.values());
			if (repositories != null && !repositories.isEmpty()) {
				planned = UpdatePlan.published(planned, families, new RepositoryVersions(repositories), new BuildFiles(new File(sourceRoot)),
						allowMajor != null && allowMajor, unknown, unpublished);
			}
			BuildFileEdit edit = new BuildFileEdit(new File(sourceRoot), new File(overlayDir));
			List<Map<String, Object>> updated = new ArrayList<Map<String, Object>>();
			List<Map<String, Object>> jars = new ArrayList<Map<String, Object>>();
			List<Map<String, Object>> others = new ArrayList<Map<String, Object>>();
			for (BuildFileEdit.Done done : edit.apply(planned)) {
				Map<String, Object> entry = new LinkedHashMap<String, Object>();
				entry.put("component", done.component());
				entry.put("from", done.current());
				entry.put("to", done.target());
				entry.put("route", done.route());
				if (unknown.contains(done.component())) {
					entry.put("availabilityUnknown", true);
				}
				if ("jarReplace".equals(done.skipped())) {
					jars.add(entry);
				} else if (done.skipped() != null) {
					entry.put("reason", done.skipped());
					others.add(entry);
				} else {
					entry.put("files", done.files());
					if (!done.sharedWith().isEmpty()) {
						entry.put("sharedWith", new ArrayList<String>(done.sharedWith()));
					}
					updated.add(entry);
				}
			}
			others.addAll(unpublished);
			for (Map.Entry<String, String> entry : skipped.entrySet()) {
				if (!updates.containsKey(entry.getKey())) {
					Map<String, Object> item = new LinkedHashMap<String, Object>();
					item.put("component", entry.getKey());
					item.put("reason", entry.getValue());
					others.add(item);
				}
			}
			Map<String, Object> result = new LinkedHashMap<String, Object>();
			result.put("changedFiles", edit.save());
			result.put("updated", updated);
			result.put("jarReplace", jars);
			result.put("skipped", others);
			result.put("overlayDir", overlayDir);
			if (holding) {
				List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
				for (Map.Entry<String, Set<String>> entry : held.entrySet()) {
					Map<String, Object> item = new LinkedHashMap<String, Object>();
					item.put("id", entry.getKey());
					item.put("component", String.join(", ", entry.getValue()));
					item.put("reason", reasons.get(entry.getKey()));
					items.add(item);
				}
				result.put("held", items);
				result.put("heldCount", items.size());
			}
			return result;
		} catch (IOException e) {
			return failure("빌드 파일을 고치지 못했습니다: " + e.getMessage());
		}
	}

	private static Map<String, Object> failure(String message) {
		Map<String, Object> failure = new LinkedHashMap<String, Object>();
		failure.put("success", Boolean.FALSE);
		failure.put("message", message);
		return failure;
	}

	private static void hold(Map<String, Set<String>> held, String groupId, String component) {
		if (!held.containsKey(groupId)) {
			held.put(groupId, new LinkedHashSet<String>());
		}
		held.get(groupId).add(component);
	}

	/**
	 * <pre>
	 * 미루는 라이브러리와 함께 올라가는 가족이나 같은 라이브러리가 든 묶음도 같이 미룹니다.
	 * 일부만 올리면 버전이 섞이고, 함께 올리면 미룬 것이 올라가기 때문입니다.
	 * </pre>
	 */
	private static void holdRelated(Map<String, BuildFileEdit.Update> updates, Map<String, String> skipped, Map<String, String> families,
			Map<String, String> owners, Map<String, String> reasons, Map<String, Set<String>> held) {
		// 미루는 라이브러리(또는 그 가족 이름) → 이유
		Map<String, String> blocked = new LinkedHashMap<String, String>();
		for (Map.Entry<String, Set<String>> entry : held.entrySet()) {
			for (String component : entry.getValue()) {
				String family = families.get(component);
				blocked.put(family == null ? component : family, reasons.get(entry.getKey()));
			}
		}
		Set<String> components = new LinkedHashSet<String>(updates.keySet());
		components.addAll(skipped.keySet());
		for (String component : components) {
			String family = families.get(component);
			String reason = blocked.get(family == null ? component : family);
			if (reason == null) {
				continue;
			}
			updates.remove(component);
			skipped.remove(component);
			String groupId = owners.get(component);
			if (groupId != null) {
				if (!reasons.containsKey(groupId)) {
					reasons.put(groupId, reason);
				}
				hold(held, groupId, component);
			}
		}
	}

}
