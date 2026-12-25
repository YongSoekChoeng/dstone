package net.dstone.ai.tools.remediation;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;

import com.fasterxml.jackson.databind.JsonNode;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;
import net.dstone.ai.common.exception.KnowledgeCallException;
import net.dstone.ai.common.knowledge.KnowledgeClient;

/**
 * <pre>
 * 검출에 사실을 덧붙이는 Tool입니다. 소스 검출에는 분석 결과(dstone-knowledge)의 사실을(SourceFacts),
 * 라이브러리 검출에는 이름·버전, 해결 버전, 조치 경로를(ComponentFacts) 채웁니다. 분석 결과는 읽기만 합니다.
 * </pre>
 */
@AiTool(stepOnly = true)
public class FindingFactTool {

	/** 공통 부품으로 보는 '부르는 클래스 수'의 기본 아래 한계 */
	private static final int DEFAULT_COMMON_CALLERS = 5;

	@Autowired
	private KnowledgeClient knowledgeClient;

	/**
	 * <pre>
	 * YAML 예:
	 *   tool: enrichFindings
	 *   with: { inputFile: "${input}/remediation/findings.jsonl", outputFile: "${input}/remediation/facts.jsonl",
	 *           projectId: "${state.projectId}", sourceRoot: "${state.sourceRoot}", repositories: [ "https://호스트/maven" ] }
	 * projectId를 비우면 분석 결과는 읽지 않습니다. libDirs를 비우면 sourceRoot에서 jar를 찾습니다.
	 * </pre>
	 */
	@ReplaySafe(read = { "inputFile", "sourceRoot", "libDirs", "dependencyFiles", "repositories" }, write = { "outputFile" })
	@Tool(description = "검출 목록에 사실을 채워 outputFile에 쓴다. projectId가 있으면 소스 검출에 감싸는 클래스·메소드, 레이어, 공통 부품 여부, HTTP 진입점과 부르는 화면의 HTTP 메소드, SQL 연결을 dstone-knowledge에서 읽어 facts에 적고, 모르는 것은 facts.knowledgeUnknown에 이유를 적는다. 라이브러리 검출에는 버전, 해결 버전(facts.fixVersion), 조치 경로(facts.fixRoute)를 채운다. repositories를 주면 실제로 올리게 될 배포 버전(facts.publishedFixVersion)이나 배포된 해결판이 없다는 표시(facts.noPublishedFix)도 채운다. 요약만 돌려준다.")
	public Map<String, Object> enrichFindings(
			@ToolParam(description = "검출 목록의 절대경로") String inputFile,
			@ToolParam(description = "결과를 쓸 파일의 절대경로") String outputFile,
			@ToolParam(required = false, description = "dstone-knowledge 프로젝트 ID. 비우면 소스 사실을 채우지 않는다") String projectId,
			@ToolParam(description = "대상 앱 소스 루트의 절대경로") String sourceRoot,
			@ToolParam(required = false, description = "라이브러리 jar가 있는 폴더 목록. 비우면 sourceRoot") List<String> libDirs,
			@ToolParam(required = false, description = "의존성 트리 파일(mvn dependency:tree의 결과) 목록. jar 이름·purl만으로 group을 모를 때 쓴다") List<String> dependencyFiles,
			@ToolParam(required = false, description = "이 수 이상의 다른 클래스가 부르면 공통 부품(기본 5)") Integer commonCallers,
			@ToolParam(required = false, description = "배포된 버전을 확인할 저장소 목록. 앞말이 없거나 maven:이면 maven 저장소(http/https/file: 주소 또는 로컬 저장소 폴더), npm:이면 npm 저장소 주소(예: npm:https://호스트). 없으면 확인하지 않는다") List<String> repositories) {
		if (inputFile == null || !new File(inputFile).isFile()) {
			throw new IllegalArgumentException("파일이 없습니다: " + inputFile);
		}
		if (outputFile == null || outputFile.isBlank()) {
			throw new IllegalArgumentException("결과 파일 경로가 비었습니다.");
		}
		if (sourceRoot == null || !new File(sourceRoot).isDirectory()) {
			throw new IllegalArgumentException("sourceRoot 폴더가 없습니다: " + sourceRoot);
		}
		List<File> folders = files(libDirs);
		if (folders.isEmpty()) {
			folders.add(new File(sourceRoot));
		}
		try {
			List<Finding> findings = FindingFile.readAll(new File(inputFile));
			Map<String, Object> result = new LinkedHashMap<String, Object>();
			if (projectId != null && !projectId.isBlank()) {
				SourceFacts.Result source = SourceFacts.enrich(findings, knowledge(), projectId.trim(), new File(sourceRoot),
						commonCallers == null ? DEFAULT_COMMON_CALLERS : commonCallers);
				findings = source.findings();
				result.put("source", source.summary());
			}
			DependencyTree tree = DependencyTree.read(files(dependencyFiles));
			ComponentFacts.Result enriched = ComponentFacts.enrich(findings, new File(sourceRoot), folders, tree);
			findings = enriched.findings();
			if (repositories != null && !repositories.isEmpty()) {
				findings = ComponentFacts.published(findings, new File(sourceRoot), tree, new RepositoryVersions(repositories));
			}
			FindingFile.writeAll(new File(outputFile), findings);
			result.put("component", enriched.summary());
			result.put("outputFile", outputFile);
			return result;
		} catch (IOException e) {
			throw new UncheckedIOException("사실을 덧붙이지 못했습니다: " + e.getMessage(), e);
		}
	}

	private KnowledgeSource knowledge() {
		return new KnowledgeSource() {
			@Override
			public JsonNode get(String path, Map<String, String> params) throws IOException {
				try {
					return knowledgeClient.get(path, params);
				} catch (KnowledgeCallException e) {
					throw new IOException(e.getMessage(), e);
				}
			}
		};
	}

	private static List<File> files(List<String> paths) {
		List<File> files = new ArrayList<File>();
		if (paths != null) {
			for (String path : paths) {
				files.add(new File(path));
			}
		}
		return files;
	}

}
