package net.dstone.ai.tools.remediation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * <pre>
 * 합치기, 정책 적용, 묶기, 전후 비교와 그것을 파일로 잇는 Tool을 확인합니다.
 * </pre>
 */
class FindingSetTest {

	@TempDir
	Path work;

	private static final Map<String, String> NO_SHAPE = Collections.emptyMap();

	@Test
	void 같은_메소드의_같은_모양은_도구가_달라도_합친다() {
		Finding first = Samples.source("1", "a", "R1", "p/A.java", "run", 10);
		Finding second = Samples.source("2", "b", "R2", "p/A.java", "run", 14);
		Finding other = Samples.source("3", "b", "R2", "p/A.java", "stop", 30);

		assertThat(FindingMerge.merge(Arrays.asList(first, second, other), null, NO_SHAPE)).hasSize(3);

		Map<String, String> shapes = Map.of("R1", "one", "R2", "one");
		List<Finding> merged = FindingMerge.merge(Arrays.asList(first, second, other), null, shapes);

		assertThat(merged).hasSize(2);
		assertThat(merged.get(0).id()).isEqualTo("1");
		assertThat(FindingMembers.of(merged.get(0))).hasSize(2);
		assertThat(FindingMembers.of(merged.get(1))).hasSize(1);
	}

	@Test
	void 약점_분류가_같으면_모양이_같고_메소드를_모르면_줄로_맞춘다() {
		Finding.Builder a = Samples.builder("1", "a", "R1", "p/A.java", 10);
		a.methodName = "run";
		a.raw.put("cwe", Arrays.asList("CWE-1"));
		Finding.Builder b = Samples.builder("2", "b", "R2", "p/A.java", 10);
		b.raw.put("cwe", Arrays.asList("CWE-1"));
		Finding.Builder c = Samples.builder("3", "b", "R2", "p/A.java", 11);
		c.raw.put("cwe", Arrays.asList("CWE-1"));

		List<Finding> merged = FindingMerge.merge(Arrays.asList(a.build(), b.build(), c.build()), null, NO_SHAPE);

		assertThat(merged).hasSize(2);
		assertThat(merged.get(0).methodName()).isEqualTo("run");
		// 다시 합쳐도 원래 건 목록이 유지됩니다.
		assertThat(FindingMembers.of(FindingMerge.merge(merged, null, NO_SHAPE).get(0))).hasSize(2);
	}

	@Test
	void 라이브러리는_취약점_번호가_다르면_합치지_않는다() {
		Finding.Builder a = Samples.builder("1", "a", "ID-1", "x.jar", null);
		a.targetKind = Finding.COMPONENT;
		a.component = "g:x";
		a.raw.put("cwe", Arrays.asList("CWE-1"));
		Finding.Builder b = a.build().toBuilder();
		b.id = "2";
		b.rule = "ID-2";

		assertThat(FindingMerge.merge(Arrays.asList(a.build(), b.build()), null, NO_SHAPE)).hasSize(2);
	}

	@Test
	void 정책은_처음_맞는_것을_적고_파일의_줄을_남긴다() throws IOException, URISyntaxException {
		FindingPolicy policy = FindingPolicy.load(Arrays.asList(resource("policy.yml")));

		Finding generated = policy.apply(Samples.source("1", "a", "lang:R1", "src/generated/A.java", null, 1));
		assertThat(generated.disposition()).isEqualTo("ignore");
		assertThat(generated.facts().get("policy").toString()).contains("policy.yml:2", "generated code");

		Finding.Builder data = Samples.builder("2", "a", "lang:R1", "src/A.java", 1);
		data.level = FindingLevel.LOW;
		assertThat(policy.apply(data.build()).disposition()).isNull();
		data.facts.put("layer", "data");
		assertThat(policy.apply(data.build()).disposition()).isEqualTo("accept");

		Finding.Builder judged = Samples.builder("3", "a", "R9", "src/A.java", 1);
		judged.sourceKey = "old-key";
		assertThat(policy.apply(judged.build()).disposition()).isEqualTo("falsePositive");
		assertThat(policy.apply(policy.apply(judged.build())).disposition()).isEqualTo("falsePositive");
	}

	@Test
	void 합친_건은_원래_건이_모두_맞아야_거른다() throws IOException, URISyntaxException {
		FindingPolicy policy = FindingPolicy.load(Arrays.asList(resource("policy.yml")));
		Finding first = Samples.source("1", "a", "lang:R1", "src/generated/A.java", "run", 1);
		Finding second = Samples.source("2", "b", "other", "src/generated/A.java", "run", 2);
		Finding merged = FindingMerge.merge(Arrays.asList(first, second), Arrays.asList("location"), NO_SHAPE).get(0);

		assertThat(policy.apply(merged).disposition()).isNull();
	}

	@Test
	void 조건이나_사유가_없는_정책은_읽지_않는다() throws IOException {
		File file = work.resolve("bad.yml").toFile();
		Files.writeString(file.toPath(), "policies:\n  - disposition: x\n    reason: y\n");
		try {
			FindingPolicy.load(Arrays.asList(file));
			fail("예외가 나야 합니다");
		} catch (IllegalArgumentException e) {
			assertThat(e.getMessage()).contains("bad.yml:2");
		}
	}

	@Test
	void 묶음은_건수순이고_표본은_여러_파일에서_뽑는다() {
		List<Finding> findings = new ArrayList<Finding>();
		for (int i = 0; i < 10; i++) {
			findings.add(Samples.source("a" + i, "t", "R1", "p/F" + i + ".java", "m", i));
		}
		findings.add(Samples.source("b", "t", "R2", "p/A.java", "m", 1));
		findings.add(Samples.source("c", "t", "R2", "p/A.java", "m", 2));

		FindingGroups.Result result = FindingGroups.group(findings, null, 3);

		assertThat(result.groups()).hasSize(2);
		Map<String, Object> first = result.groups().get(0);
		assertThat(first.get("count")).isEqualTo(10);
		assertThat(first.get("fileCount")).isEqualTo(10);
		assertThat(first.get("samples").toString()).contains("p/F0.java", "p/F3.java", "p/F6.java");
		assertThat((List<?>) result.groups().get(1).get("samples")).hasSize(2);
		assertThat(result.keyOfFinding()).hasSize(12);
		assertThat(FindingGroups.group(findings, null, 3).groups()).isEqualTo(result.groups());
	}

	@Test
	void 비교는_원본_키가_먼저이고_없으면_규칙_파일_메소드로_한다() {
		Finding.Builder keyed = Samples.builder("1", "a", "R1", "p/A.java", 10);
		keyed.sourceKey = "k1";
		keyed.message = "first";
		Finding.Builder moved = keyed.build().toBuilder();
		moved.line = 20;
		moved.message = "changed";
		Finding fixed = Samples.source("2", "b", "R2", "p/A.java", "run", 30);
		Finding shifted = Samples.source("3", "b", "R3", "p/A.java", "run", 40);
		Finding shiftedAfter = Samples.source("4", "b", "R3", "p/A.java", "run", 44);
		Finding fresh = Samples.source("5", "b", "R4", "p/A.java", "run", 50);

		FindingCompare.Result result = FindingCompare.compare(Arrays.asList(keyed.build(), fixed, shifted),
				Arrays.asList(moved.build(), shiftedAfter, fresh));

		assertThat(result.gone()).isEqualTo(1);
		assertThat(result.remain()).isEqualTo(2);
		assertThat(result.added()).isEqualTo(1);
		assertThat(result.records()).hasSize(4);
	}

	@Test
	void 같은_키는_수만큼만_짝짓고_합친_건은_원래_건으로_센다() {
		Finding one = Samples.source("1", "a", "R1", "p/A.java", "run", 10);
		Finding two = Samples.source("2", "a", "R1", "p/A.java", "run", 10);
		Finding merged = FindingMerge.merge(Arrays.asList(one, two), null, NO_SHAPE).get(0);

		FindingCompare.Result result = FindingCompare.compare(Arrays.asList(merged), Arrays.asList(one));

		assertThat(result.remain()).isEqualTo(1);
		assertThat(result.gone()).isEqualTo(1);
		assertThat(result.added()).isZero();
	}

	@Test
	void Tool은_파일로_주고받고_요약만_돌려준다() throws IOException, URISyntaxException {
		File input = work.resolve("in.jsonl").toFile();
		FindingFile.writeAll(input, Arrays.asList(Samples.source("1", "a", "R1", "p/A.java", "run", 10),
				Samples.source("2", "b", "R2", "p/A.java", "run", 12)));
		File shapes = work.resolve("shapes.yml").toFile();
		Files.writeString(shapes.toPath(), "one: [ R1, R2 ]\n");
		FindingSetTool tool = new FindingSetTool();
		String merged = work.resolve("merged.jsonl").toString();

		assertThat(tool.mergeFindings(input.getPath(), merged, null, shapes.getPath()).get("after")).isEqualTo(1);
		assertThat(tool.applyFindingPolicy(merged, merged, Arrays.asList(resource("policy.yml").getPath()), null).get("applied")).isEqualTo(0);
		Map<String, Object> grouped = tool.groupFindings(merged, work.resolve("groups.json").toString(), null, null,
				work.resolve("tagged.jsonl").toString(), null);
		assertThat(grouped.get("groupCount")).isEqualTo(1);
		assertThat(grouped.get("groups").toString()).doesNotContain("ids=");
		assertThat(FindingFile.readAll(work.resolve("tagged.jsonl").toFile()).get(0).groupKey()).isEqualTo(" | one");
		assertThat(tool.compareFindings(input.getPath(), merged, work.resolve("compare.jsonl").toString()).get("remain"))
				.isEqualTo(2);
	}

	@Test
	@SuppressWarnings("unchecked")
	void 판정을_묶음에_붙이고_검사한_뒤_정책으로_저장한다() throws Exception {
		File groups = work.resolve("groups.json").toFile();
		Files.writeString(groups.toPath(), "{\"groups\":["
				+ "{\"id\":\"G1\",\"key\":{\"kind\":\"a\"},\"samples\":[{\"id\":\"s1\"}],\"ids\":[\"s1\"]},"
				+ "{\"id\":\"G2\",\"key\":{\"kind\":\"a\"},\"samples\":[{\"id\":\"s2\"}],\"ids\":[\"s2\"]},"
				+ "{\"id\":\"G3\",\"key\":{\"done\":\"yes\"},\"samples\":[],\"ids\":[\"s3\"]}]}");
		String judged = work.resolve("judged.json").toString();
		Map<String, Object> first = map("id", "G1", "branch", "drop", "sample", "s9", "match", map("rule", Arrays.asList("R1")));
		Map<String, Object> record = map("success", Boolean.TRUE, "result", map("verdicts", Arrays.asList(first)));
		List<Map<String, Object>> requiredWhen = Arrays.asList(map("where", map("branch", "drop"), "fields", Arrays.asList("reason")));
		FindingSetTool tool = new FindingSetTool();

		Map<String, Object> result = tool.applyJudgements(groups.getPath(), Arrays.<Object>asList(Arrays.asList(record), ""), judged,
				"key.done", map("branch", "drop"), Arrays.asList("sample"), requiredWhen, "sample", "branch",
				map("dropped", map("branch", "drop")), "asks", null, null, null, null);

		assertThat(result.get("route")).isEqualTo("problem");
		assertThat((List<Object>) result.get("missing")).containsExactly("G2");
		assertThat(String.valueOf(result.get("feedback"))).contains("G1: reason", "s9");

		// 다시 답한 판정이 앞의 것을 이긴다
		Map<String, Object> again = map("id", "G1", "branch", "drop", "sample", "s1", "reason", "because",
				"match", map("rule", Arrays.asList("R1")), "asks", Arrays.asList(map("text", "q")));
		Map<String, Object> other = map("id", "G2", "branch", "keep", "sample", "s2");
		result = tool.applyJudgements(groups.getPath(), Arrays.<Object>asList(Arrays.asList(record), Arrays.asList(again, other)),
				judged, "key.done", map("branch", "drop"), Arrays.asList("sample"), requiredWhen, "sample", "branch",
				map("dropped", map("branch", "drop")), "asks", null, null, null, null);

		assertThat(result.get("route")).isEqualTo("ok");
		assertThat((Map<String, Object>) result.get("counts")).containsEntry("drop", 1).containsEntry("keep", 1);
		assertThat((List<Object>) ((Map<String, Object>) result.get("lists")).get("dropped")).hasSize(1);
		assertThat((List<Object>) result.get("collected")).hasSize(1);
		assertThat(Files.readString(Path.of(judged))).contains("\"preset\" : true");

		File store = work.resolve("store").toFile();
		Map<String, Object> saved = tool.saveFindingPolicy(judged, store.getPath(), map("branch", "drop"), "drop", null, null, null);
		assertThat(saved).containsEntry("savedPolicies", 1);
		// 다시 저장해도 같은 규칙은 한 항목이다
		tool.saveFindingPolicy(judged, store.getPath(), map("branch", "drop"), "drop", null, null, null);
		assertThat(Files.readString(store.toPath().resolve("finding-policy.json"))).containsOnlyOnce("because");
		assertThat(tool.saveFindingPolicy(judged, "", map("branch", "drop"), "drop", null, null, null)).containsEntry("skipped",
				Boolean.TRUE);
	}

	@Test
	@SuppressWarnings("unchecked")
	void 건수가_적은_묶음은_판정을_바꿔_적는다() throws Exception {
		File groups = work.resolve("groups.json").toFile();
		Files.writeString(groups.toPath(), "{\"groups\":["
				+ "{\"id\":\"G1\",\"count\":2,\"samples\":[],\"ids\":[\"s1\",\"s2\"]},"
				+ "{\"id\":\"G2\",\"count\":3,\"samples\":[],\"ids\":[\"s3\",\"s4\",\"s5\"]}]}");
		String judged = work.resolve("judged.json").toString();
		List<Object> verdicts = Arrays.<Object>asList(map("id", "G1", "branch", "recipe", "needsRecipe", Boolean.TRUE),
				map("id", "G2", "branch", "recipe", "needsRecipe", Boolean.TRUE));
		List<Map<String, Object>> rewrite = Arrays.asList(map("where", map("branch", "recipe"), "countBelow", 3, "set",
				map("branch", "each", "needsRecipe", Boolean.FALSE)));

		Map<String, Object> result = new FindingSetTool().applyJudgements(groups.getPath(), verdicts, judged, null, null, null, null,
				null, "branch", map("recipe", map("branch", "recipe", "needsRecipe", Boolean.TRUE), "each", map("branch", "each")),
				null, null, null, null, rewrite);

		Map<String, Object> lists = (Map<String, Object>) result.get("lists");
		assertThat((List<Map<String, Object>>) lists.get("each")).extracting("id").containsExactly("G1");
		assertThat((List<Map<String, Object>>) lists.get("recipe")).extracting("id").containsExactly("G2");
		assertThat((Map<String, Object>) result.get("counts")).containsEntry("each", 1).containsEntry("recipe", 1);
		assertThat((List<Object>) result.get("rewritten")).containsExactly(map("id", "G1", "from",
				map("branch", "recipe", "needsRecipe", Boolean.TRUE), "to", map("branch", "each", "needsRecipe", Boolean.FALSE)));
		assertThat(Files.readString(Path.of(judged))).containsOnlyOnce("rewrittenFrom");
	}

	@Test
	void 저장해_둔_판정을_다음_실행에서_적용한다() throws IOException {
		File judged = work.resolve("judged.json").toFile();
		Files.writeString(judged.toPath(), "{\"groups\":[{\"id\":\"G1\",\"branch\":\"drop\",\"reason\":\"because\","
				+ "\"match\":{\"rule\":[\"R1\"]}}]}");
		File input = work.resolve("in.jsonl").toFile();
		FindingFile.writeAll(input, Arrays.asList(Samples.source("1", "a", "R1", "p/A.java", "run", 10),
				Samples.source("2", "a", "R2", "p/A.java", "stop", 30)));
		File output = work.resolve("out.jsonl").toFile();
		File store = work.resolve("store").toFile();
		FindingSetTool tool = new FindingSetTool();

		// 저장 폴더가 아직 없어도, 비어 있어도 아무것도 적용하지 않는다
		for (int i = 0; i < 2; i++) {
			Map<String, Object> first = tool.applyFindingPolicy(input.getPath(), output.getPath(), null, store.getPath());
			assertThat(first).containsEntry("applied", 0).containsEntry("storedPolicyFile", null);
			Files.createDirectories(store.toPath());
		}

		tool.saveFindingPolicy(judged.getPath(), store.getPath(), map("branch", "drop"), "drop", null, null, null);
		Map<String, Object> next = tool.applyFindingPolicy(input.getPath(), output.getPath(), Collections.<String>emptyList(),
				store.getPath());

		assertThat(next).containsEntry("applied", 1)
				.containsEntry("storedPolicyFile", new File(store, "finding-policy.json").getPath());
		List<Finding> findings = FindingFile.readAll(output);
		assertThat(findings.get(0).disposition()).isEqualTo("drop");
		assertThat(findings.get(1).disposition()).isNull();

		// 요청의 정책 파일이 저장해 둔 판정보다 먼저다
		File request = work.resolve("request.yml").toFile();
		Files.writeString(request.toPath(), "policies:\n  - match: { rule: R1 }\n    disposition: keep\n    reason: y\n");
		tool.applyFindingPolicy(input.getPath(), output.getPath(), Arrays.asList(request.getPath()), store.getPath());
		assertThat(FindingFile.readAll(output).get(0).disposition()).isEqualTo("keep");
	}

	private static Map<String, Object> map(Object... pairs) {
		Map<String, Object> map = new LinkedHashMap<String, Object>();
		for (int i = 0; i < pairs.length; i += 2) {
			map.put((String) pairs[i], pairs[i + 1]);
		}
		return map;
	}

	private File resource(String name) throws URISyntaxException {
		return new File(getClass().getResource("/remediation/" + name).toURI());
	}

}
