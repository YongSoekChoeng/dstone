package net.dstone.ai.tools.remediation;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * <pre>
 * 실제 점검 결과로 변환 → 합치기 → 묶기 → 구성요소 사실을 이어 돌려 건수를 확인합니다. 평소에는 건너뜁니다.
 *   -Dremediation.scans=폴더   그 아래 폴더 하나가 결과 폴더 하나입니다
 *   -Dremediation.sources=폴더 (선택) 같은 이름의 하위 폴더를 소스 루트로 씁니다
 *   -Dremediation.libs=폴더    (선택) 같은 이름의 하위 폴더에서 jar를 찾습니다
 *   -Dremediation.out=폴더     (선택) 결과 파일을 남길 곳
 *   -Dremediation.knowledge=URL, -Dremediation.projects=폴더이름=프로젝트ID,...  (선택) 분석 사실도 채웁니다
 * </pre>
 */
@EnabledIfSystemProperty(named = "remediation.scans", matches = ".+")
class FindingConvertDataTest {

	@TempDir
	Path work;

	@Test
	void 결과_폴더를_처리해_요약을_찍는다() throws Exception {
		File[] scans = new File(System.getProperty("remediation.scans")).listFiles();
		Arrays.sort(scans);
		File out = System.getProperty("remediation.out") == null ? work.toFile() : new File(System.getProperty("remediation.out"));
		for (File scan : scans) {
			File source = folder("remediation.sources", scan.getName());
			File libs = folder("remediation.libs", scan.getName());
			File converted = new File(out, scan.getName() + ".jsonl");
			Map<String, Object> summary = FindingConvert.convert(scan, converted, source);
			print(scan.getName(), "CONVERT", "count=" + summary.get("count") + " unresolved=" + summary.get("unresolvedPaths"));

			List<Finding> findings = FindingFile.readAll(converted);
			String project = project(scan.getName());
			if (project != null) {
				long started = System.currentTimeMillis();
				SourceFacts.Result sourceFacts = SourceFacts.enrich(findings, http(System.getProperty("remediation.knowledge")),
						project, source, 5);
				findings = sourceFacts.findings();
				print(scan.getName(), "SOURCE", sourceFacts.summary() + " ms=" + (System.currentTimeMillis() - started));
			}
			ComponentFacts.Result facts = ComponentFacts.enrich(findings, source,
					libs == null ? Collections.<File> emptyList() : Arrays.asList(libs));
			print(scan.getName(), "FACTS", facts.summary().toString());

			List<Finding> merged = FindingMerge.merge(facts.findings(), null, Collections.<String, String> emptyMap());
			List<Finding> byPlace = FindingMerge.merge(facts.findings(), Arrays.asList("location"),
					Collections.<String, String> emptyMap());
			print(scan.getName(), "MERGE", findings.size() + " -> " + merged.size() + " (location only: " + byPlace.size()
					+ ") crossTool=" + crossTool(merged) + " locationCrossTool=" + crossTool(byPlace));
			FindingFile.writeAll(new File(out, scan.getName() + ".merged.jsonl"), merged);

			FindingGroups.Result groups = FindingGroups.group(merged, null, 3);
			List<String> top = new ArrayList<String>();
			for (Map<String, Object> group : groups.groups().subList(0, Math.min(10, groups.groups().size()))) {
				top.add(group.get("groupKey") + " = " + group.get("count"));
			}
			print(scan.getName(), "GROUPS", groups.groups().size() + " " + top);
		}
	}

	private static String project(String name) {
		for (String pair : System.getProperty("remediation.projects", "").split(",")) {
			if (pair.startsWith(name + "=")) {
				return pair.substring(name.length() + 1);
			}
		}
		return null;
	}

	private static KnowledgeSource http(final String base) {
		final HttpClient client = HttpClient.newHttpClient();
		return new KnowledgeSource() {
			@Override
			public JsonNode get(String path, Map<String, String> params) throws IOException {
				StringBuilder url = new StringBuilder(base).append(path);
				if (params != null) {
					char separator = '?';
					for (Map.Entry<String, String> param : params.entrySet()) {
						url.append(separator).append(param.getKey()).append('=')
								.append(URLEncoder.encode(param.getValue(), StandardCharsets.UTF_8));
						separator = '&';
					}
				}
				try {
					HttpResponse<byte[]> response = client.send(HttpRequest.newBuilder(URI.create(url.toString())).build(),
							HttpResponse.BodyHandlers.ofByteArray());
					if (response.statusCode() != 200) {
						throw new IOException("HTTP " + response.statusCode() + " " + url);
					}
					return new ObjectMapper().readTree(response.body());
				} catch (InterruptedException e) {
					throw new IOException(e);
				}
			}
		};
	}

	private static int crossTool(List<Finding> findings) {
		int count = 0;
		for (Finding finding : findings) {
			Map<Object, Object> tools = new LinkedHashMap<Object, Object>();
			for (Map<String, Object> member : FindingMembers.of(finding)) {
				tools.put(member.get("tool"), member.get("tool"));
			}
			count += tools.size() > 1 ? 1 : 0;
		}
		return count;
	}

	private static void print(String name, String step, String text) {
		System.out.println("SUMMARY " + name + " " + step + " " + text);
	}

	private static File folder(String property, String name) {
		String parent = System.getProperty(property);
		File folder = parent == null ? null : new File(parent, name);
		return folder != null && folder.isDirectory() ? folder : null;
	}

}
