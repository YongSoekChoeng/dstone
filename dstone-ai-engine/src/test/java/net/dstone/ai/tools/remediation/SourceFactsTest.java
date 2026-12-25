package net.dstone.ai.tools.remediation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * <pre>
 * 분석 결과를 흉내 낸 응답으로 소스 사실 채우기를 확인합니다.
 * </pre>
 */
class SourceFactsTest {

	@TempDir
	Path work;

	@Test
	void 감싸는_메소드와_레이어와_진입점을_채우고_모르는_것은_이유를_남긴다() throws Exception {
		Files.createDirectories(work.resolve("p"));
		Files.writeString(work.resolve("p/A.java"), "class A {}\n");
		Files.writeString(work.resolve("p/Old.java"), "changed\n");
		String sum = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(work.resolve("p/A.java"))));

		Map<String, String> replies = new HashMap<String, String>();
		replies.put("/api/projects/x/revisions", "[{'revisionId':1,'status':'READY','createdAt':'t1'},{'revisionId':2,'status':'RUNNING'}]");
		replies.put("/api/revisions/1/files", "{'total':2,'files':[{'path':'p/A.java','checksum':'" + sum
				+ "'},{'path':'p/Old.java','checksum':'other'}]}");
		replies.put("/api/revisions/1/symbols", "{'total':2,'types':["
				+ "{'symbolId':'T1','fqn':'p.A','simpleName':'A','layer':'CONTROLLER','layerConfidence':'HIGH','path':'p/A.java','lineStart':1,'lineEnd':50},"
				+ "{'symbolId':'T2','fqn':'p.A.In','simpleName':'In','outerSymbolId':'T1','path':'p/A.java','lineStart':30,'lineEnd':40}]}");
		replies.put("/api/revisions/1/methods", "{'total':2,'methods':["
				+ "{'methodId':'M0','signature':'<init>()','isSynthetic':true,'path':'p/A.java','lineStart':1,'lineEnd':1},"
				+ "{'methodId':'M1','signature':'run(String)','path':'p/A.java','lineStart':10,'lineEnd':20}]}");
		replies.put("/api/revisions/1/mappers", "{'total':1,'statements':[{'namespace':'n','statementId':'s','parameterType':'A',"
				+ "'file':'m.xml','lineStart':3}]}");
		replies.put("/api/revisions/1/programs", "{'total':1,'rows':[{'methodId':'M1','endpointType':'HTTP','httpMethod':'ALL',"
				+ "'path':'/a','screens':['s.vue']}]}");
		replies.put("/api/revisions/1/graph", "{'nodes':[{'id':'T1','kind':'TYPE'},{'id':'Q1','kind':'MAPPER','path':'m.xml'}],"
				+ "'edges':[{'from':'T8','to':'T1','type':'CALLS'},{'from':'T9','to':'T1','type':'CALLS'},"
				+ "{'from':'T1','to':'Q1','type':'EXECUTES_SQL'}]}");
		replies.put("/api/revisions/1/impact", "{'screens':[{'chain':[{'evidence':{'verb':'POST'}},{}]}]}");

		List<Finding> findings = Arrays.asList(Samples.builder("1", "t", "R", "p/A.java", 12).build(),
				Samples.builder("2", "t", "R", "p/A.java", 35).build(), Samples.builder("3", "t", "R", "p/Old.java", 1).build(),
				Samples.builder("4", "t", "R", "none.java", 1).build());

		SourceFacts.Result result = SourceFacts.enrich(findings, fake(replies), "x", work.toFile(), 2);

		Map<String, Object> first = result.findings().get(0).facts();
		assertThat(first).containsEntry("typeName", "p.A").containsEntry("methodName", "run").containsEntry("methodStart", 10)
				.containsEntry("layer", "CONTROLLER").containsEntry("callerTypes", 2).containsEntry("commonComponent", true)
				.containsEntry("httpMethod", "ALL").containsEntry("callerHttpMethod", "POST");
		assertThat(first.get("sqlMappers")).isEqualTo(Arrays.asList("m.xml"));
		assertThat(first.get("mapperStatements")).isEqualTo(Arrays.asList("n.s"));
		assertThat(result.findings().get(0).methodName()).isNull();

		Map<String, Object> inner = result.findings().get(1).facts();
		assertThat(inner).containsEntry("typeName", "p.A.In").doesNotContainKeys("methodName", "layer", "commonComponent");
		assertThat(inner.get("knowledgeUnknown")).isEqualTo(Arrays.asList("noLayer", "notInGraph"));
		assertThat(result.findings().get(2).facts().get("knowledgeUnknown")).isEqualTo(Arrays.asList("sourceChanged"));
		assertThat(result.findings().get(3).facts().get("knowledgeUnknown")).isEqualTo(Arrays.asList("notAnalyzed"));
		assertThat(result.summary()).containsEntry("revisionId", 1L).containsEntry("methodFilled", 1).containsEntry("changedFiles", 1);
	}

	@Test
	void 분석_사실의_메소드로_도구가_다른_검출을_합친다() {
		Finding.Builder a = Samples.builder("1", "a", "R1", "p/A.java", 10);
		a.methodName = "run";
		a.className = "p.A";
		Finding.Builder b = Samples.builder("2", "b", "R2", "p/A.java", 14);
		b.facts.put("methodName", "run");
		b.facts.put("typeName", "p.A");

		List<Finding> merged = FindingMerge.merge(Arrays.asList(a.build(), b.build()), Arrays.asList("location"),
				Collections.<String, String> emptyMap());

		assertThat(merged).hasSize(1);
		assertThat(merged.get(0).facts()).containsEntry("typeName", "p.A");
	}

	private static KnowledgeSource fake(final Map<String, String> replies) {
		return new KnowledgeSource() {
			@Override
			public JsonNode get(String path, Map<String, String> params) throws IOException {
				return new ObjectMapper().readTree(replies.get(path).replace('\'', '"'));
			}
		};
	}

}
