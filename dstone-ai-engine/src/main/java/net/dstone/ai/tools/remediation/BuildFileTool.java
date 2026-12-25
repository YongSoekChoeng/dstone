package net.dstone.ai.tools.remediation;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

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
	 *           sourceRoot: "${state.sourceRoot}", overlayDir: "${input}/dev-resources" }
	 * </pre>
	 */
	@ReplaySafe(read = { "groupFile", "findingsFile", "sourceRoot", "dependencyFiles" }, write = { "overlayDir" })
	@Tool(description = "묶음 파일(groupFile)에 든 라이브러리 검출의 해결 버전(facts.componentFixVersion)으로 빌드 파일(pom.xml, build.gradle, package.json)을 고쳐 바뀐 파일만 overlayDir에 쓴다. 원본은 두고, major 올림은 allowMajor가 아니면 건너뛴다. 올린 것·jar를 바꿔야 하는 것·건너뛴 것(이유)을 돌려준다.")
	public Map<String, Object> updateBuildVersions(
			@ToolParam(description = "올릴 묶음들이 든 묶음 파일 절대경로") String groupFile,
			@ToolParam(description = "enrichFindings를 거친 검출 목록 절대경로") String findingsFile,
			@ToolParam(description = "대상 앱 소스 루트의 절대경로") String sourceRoot,
			@ToolParam(description = "바뀐 파일을 쓸 폴더 절대경로(원본과 달라야 함)") String overlayDir,
			@ToolParam(required = false, description = "true면 major 버전이 바뀌는 올림도 한다(기본 false)") Boolean allowMajor,
			@ToolParam(required = false, description = "의존성 트리 파일(mvn dependency:tree의 결과) 목록. 있으면 같은 group·같은 버전으로 함께 쓰는 라이브러리도 같이 올린다") List<String> dependencyFiles) {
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
			Set<String> ids = new LinkedHashSet<String>();
			for (JsonNode group : new ObjectMapper().readTree(new File(groupFile)).path("groups")) {
				for (JsonNode id : group.path("ids")) {
					ids.add(id.asText());
				}
			}
			Map<String, BuildFileEdit.Update> updates = new LinkedHashMap<String, BuildFileEdit.Update>();
			Map<String, String> skipped = new LinkedHashMap<String, String>();
			for (Finding finding : FindingFile.readAll(new File(findingsFile))) {
				if (Finding.COMPONENT.equals(finding.targetKind()) && ids.contains(finding.id())) {
					collect(finding, allowMajor != null && allowMajor, updates, skipped);
				}
			}
			List<File> trees = new ArrayList<File>();
			if (dependencyFiles != null) {
				for (String path : dependencyFiles) {
					trees.add(new File(path));
				}
			}
			addFamily(updates, DependencyTree.read(trees));
			BuildFileEdit edit = new BuildFileEdit(new File(sourceRoot), new File(overlayDir));
			List<Map<String, Object>> updated = new ArrayList<Map<String, Object>>();
			List<Map<String, Object>> jars = new ArrayList<Map<String, Object>>();
			List<Map<String, Object>> others = new ArrayList<Map<String, Object>>();
			for (BuildFileEdit.Done done : edit.apply(new ArrayList<BuildFileEdit.Update>(updates.values()))) {
				Map<String, Object> entry = new LinkedHashMap<String, Object>();
				entry.put("component", done.component());
				entry.put("from", done.current());
				entry.put("to", done.target());
				entry.put("route", done.route());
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
			return result;
		} catch (IOException e) {
			throw new UncheckedIOException("빌드 파일을 고치지 못했습니다: " + e.getMessage(), e);
		}
	}

	/**
	 * <pre>
	 * 올리는 라이브러리와 같은 group·같은 버전인 것을 같은 버전으로 올릴 목록에 더합니다. 하나만 올리면 버전이 섞이고,
	 * 점검 도구가 남은 파일에 같은 취약점을 다시 냅니다.
	 * </pre>
	 */
	private static void addFamily(Map<String, BuildFileEdit.Update> updates, DependencyTree tree) {
		for (BuildFileEdit.Update update : new ArrayList<BuildFileEdit.Update>(updates.values())) {
			int colon = update.component().indexOf(':');
			if (colon < 0 || update.current() == null) {
				continue;
			}
			String group = update.component().substring(0, colon);
			for (String artifact : tree.family(group, update.current())) {
				String component = group + ":" + artifact;
				BuildFileEdit.Update old = updates.get(component);
				if (old == null || ComponentVersions.compare(old.target(), update.target()) < 0) {
					updates.put(component, new BuildFileEdit.Update(component, null, update.current(), update.target(), null));
				}
			}
		}
	}

	/** 라이브러리마다 가장 높은 해결 버전 하나로 모읍니다. */
	private static void collect(Finding finding, boolean allowMajor, Map<String, BuildFileEdit.Update> updates,
			Map<String, String> skipped) {
		Map<String, Object> facts = finding.facts();
		Object target = facts == null ? null : facts.get("componentFixVersion");
		String reason = null;
		if (target == null) {
			reason = "noFixVersion";
		} else if (Boolean.TRUE.equals(facts.get("componentFixAbove"))) {
			reason = "noExactVersion";
		} else if (Boolean.TRUE.equals(facts.get("componentMajorChange")) && !allowMajor) {
			reason = "majorChange";
		}
		if (reason != null) {
			skipped.put(finding.component(), reason);
			return;
		}
		BuildFileEdit.Update old = updates.get(finding.component());
		if (old == null || ComponentVersions.compare(old.target(), target.toString()) < 0) {
			updates.put(finding.component(), new BuildFileEdit.Update(finding.component(), finding.purl(), finding.componentVersion(),
					target.toString(), finding.file()));
		}
	}

}
