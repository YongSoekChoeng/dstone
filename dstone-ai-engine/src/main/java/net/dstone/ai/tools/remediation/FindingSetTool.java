package net.dstone.ai.tools.remediation;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;

/**
 * <pre>
 * 검출 목록 전체를 다루는 Tool입니다: 합치기, 정책 적용, 묶기, 전후 비교. 일은 순수 클래스(FindingMerge 등)가 합니다.
 * 목록은 파일로 주고받고 결과에는 요약만 담습니다.
 * </pre>
 */
@AiTool(stepOnly = true)
public class FindingSetTool {

	private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

	@ReplaySafe(read = { "inputFile", "shapeFile" }, write = { "outputFile" })
	@Tool(description = "검출 목록 inputFile에서 같은 곳의 같은 고칠 모양을 한 건으로 합쳐 outputFile에 쓴다. keys를 비우면 [location, shape]. 합친 건은 facts.mergedFrom에 원래 건을 남긴다. 합치기 전후 건수를 돌려준다.")
	public Map<String, Object> mergeFindings(
			@ToolParam(description = "검출 목록(JSON Lines)의 절대경로") String inputFile,
			@ToolParam(description = "결과를 쓸 파일의 절대경로") String outputFile,
			@ToolParam(required = false, description = "합치는 키 칸: location, shape, rule, tool, category, file, method, line, component, className") List<String> keys,
			@ToolParam(required = false, description = "고칠 모양 표(YAML, 모양 이름: [규칙, ...])의 절대경로") String shapeFile) {
		try {
			List<Finding> input = FindingFile.readAll(existing(inputFile));
			List<Finding> merged = FindingMerge.merge(input, keys, shapes(shapeFile));
			FindingFile.writeAll(required(outputFile), merged);
			Map<String, Object> result = new LinkedHashMap<String, Object>();
			result.put("before", input.size());
			result.put("after", merged.size());
			result.put("outputFile", outputFile);
			return result;
		} catch (IOException e) {
			throw new UncheckedIOException("합치지 못했습니다: " + e.getMessage(), e);
		}
	}

	@ReplaySafe(read = { "inputFile", "policyFiles", "storeDir" }, write = { "outputFile" })
	@Tool(description = "정책 파일(policyFiles, 앞이 우선. storeDir에 저장해 둔 판정이 있으면 그 뒤)에 맞는 검출에 disposition을 적어 outputFile에 쓴다. disposition별 건수를 돌려준다.")
	public Map<String, Object> applyFindingPolicy(
			@ToolParam(description = "검출 목록의 절대경로") String inputFile,
			@ToolParam(description = "결과를 쓸 파일의 절대경로") String outputFile,
			@ToolParam(required = false, description = "정책 파일 절대경로 목록. 비면 아무것도 적용하지 않는다") List<String> policyFiles,
			@ToolParam(required = false, description = "판정 저장 폴더 절대경로. 그 안의 finding-policy.json이 있으면 policyFiles 뒤에 읽는다") String storeDir) {
		try {
			List<File> files = new ArrayList<File>();
			if (policyFiles != null) {
				for (String path : policyFiles) {
					files.add(existing(path));
				}
			}
			// 처음 실행처럼 저장해 둔 판정이 없으면 건너뜁니다.
			File stored = storeDir == null || storeDir.isBlank() ? null : new File(storeDir.trim(), PolicyStore.FILE_NAME);
			if (stored != null && stored.isFile()) {
				files.add(stored);
			} else {
				stored = null;
			}
			FindingPolicy policy = FindingPolicy.load(files);
			List<Finding> output = new ArrayList<Finding>();
			Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
			int applied = 0;
			for (Finding finding : FindingFile.readAll(existing(inputFile))) {
				Finding result = policy.apply(finding);
				output.add(result);
				if (result.disposition() != null) {
					applied++;
					Integer count = counts.get(result.disposition());
					counts.put(result.disposition(), count == null ? 1 : count + 1);
				}
			}
			FindingFile.writeAll(required(outputFile), output);
			Map<String, Object> result = new LinkedHashMap<String, Object>();
			result.put("count", output.size());
			result.put("applied", applied);
			result.put("byDisposition", counts);
			result.put("storedPolicyFile", stored == null ? null : stored.getPath());
			result.put("outputFile", outputFile);
			return result;
		} catch (IOException e) {
			throw new UncheckedIOException("정책을 적용하지 못했습니다: " + e.getMessage(), e);
		}
	}

	@ReplaySafe(read = { "inputFile" }, write = { "outputFile", "taggedFile" })
	@Tool(description = "검출을 키 칸이 같은 것끼리 묶어 묶음 파일(JSON) outputFile에 쓴다. keys를 비우면 [disposition, fixUnit]. 묶음 수와 묶음마다 키·건수·파일 수·표본을 돌려준다.")
	public Map<String, Object> groupFindings(
			@ToolParam(description = "검출 목록의 절대경로") String inputFile,
			@ToolParam(description = "묶음 파일을 쓸 절대경로") String outputFile,
			@ToolParam(required = false, description = "묶는 키 칸: disposition, fixUnit, targetKind, rule, tool, category, level, component, componentVersion, file, facts.이름") List<String> keys,
			@ToolParam(required = false, description = "묶음마다 표본 수(기본 3)") Integer sampleSize,
			@ToolParam(required = false, description = "groupKey를 적은 검출 목록도 쓸 때 그 절대경로") String taggedFile,
			@ToolParam(required = false, description = "true면 결과에 groups는 빼고 judgeGroups(처리를 아직 정하지 않은 묶음)와 policyGroups만 담는다") Boolean splitOnly) {
		try {
			List<Finding> input = FindingFile.readAll(existing(inputFile));
			FindingGroups.Result grouped = FindingGroups.group(input, keys, sampleSize == null || sampleSize < 1 ? 3 : sampleSize);
			Map<String, Object> document = new LinkedHashMap<String, Object>();
			document.put("keys", grouped.keys());
			document.put("findingCount", input.size());
			document.put("groups", grouped.groups());
			File output = required(outputFile);
			Files.createDirectories(output.getAbsoluteFile().getParentFile().toPath());
			Files.writeString(output.toPath(), MAPPER.writeValueAsString(document), StandardCharsets.UTF_8);
			if (taggedFile != null && !taggedFile.isBlank()) {
				List<Finding> tagged = new ArrayList<Finding>();
				for (int i = 0; i < input.size(); i++) {
					Finding.Builder b = input.get(i).toBuilder();
					b.groupKey = grouped.keyOfFinding().get(i);
					tagged.add(b.build());
				}
				FindingFile.writeAll(new File(taggedFile), tagged);
			}

			List<Map<String, Object>> summary = new ArrayList<Map<String, Object>>();
			for (Map<String, Object> group : grouped.groups()) {
				Map<String, Object> brief = new LinkedHashMap<String, Object>();
				for (String name : new String[] { "id", "key", "count", "originalCount", "fileCount", "samples" }) {
					brief.put(name, group.get(name));
				}
				summary.add(brief);
			}
			Map<String, Object> result = new LinkedHashMap<String, Object>();
			result.put("findingCount", input.size());
			result.put("groupCount", summary.size());
			if (splitOnly == null || !splitOnly) {
				result.put("groups", summary);
			}
			List<Object> judge = new ArrayList<Object>();
			List<Object> preset = new ArrayList<Object>();
			for (Map<String, Object> group : summary) {
				Object disposition = GroupDocument.get(group, "key.disposition");
				(GroupDocument.isEmpty(disposition) ? judge : preset).add(group);
			}
			result.put("judgeGroups", judge);
			result.put("policyGroups", preset);
			result.put("outputFile", outputFile);
			return result;
		} catch (IOException e) {
			throw new UncheckedIOException("묶지 못했습니다: " + e.getMessage(), e);
		}
	}

	/**
	 * <pre>
	 * YAML 예:
	 *   tool: applyJudgements
	 *   with: { groupFile: "${input}/remediation/groups.json", verdicts: [ "${state.judgements:}" ],
	 *           outputFile: "${input}/remediation/judged.json", presetField: key.disposition, required: [ evidence ],
	 *           lists: { fix: { branch: 고치기 } },
	 *           rewrite: [ { where: { branch: 고치기 }, countBelow: 3, set: { branch: 하나씩 } } ],
 *           maskWhere: { branch: 사람 조치 }, sourceRoot: "${state.sourceRoot}", findingsFile: "${input}/remediation/tagged.jsonl" }
	 *   routes 대신 fix: { when: [ problem ], ... } 로 다시 답하게 할 수 있습니다.
	 * </pre>
	 */
	@ReplaySafe(read = { "groupFile", "sourceRoot", "findingsFile" }, write = { "outputFile" })
	@Tool(description = "묶음 파일(groupFile)에 판정 목록(verdicts)을 id로 붙여 outputFile에 쓰고 검사한다. 같은 id는 뒤의 것이 이긴다. route(ok, problem), problems, feedback, missing(판정 없는 묶음 id), verdicts, counts, lists(이름별로 고른 묶음), collected를 돌려준다. rewrite를 주면 건수가 적은 묶음의 판정을 바꿔 적고(rewrittenFrom에 원래 값) rewritten을 돌려준다. maskWhere에 맞는 묶음은 그 검출이 가리키는 소스 줄의 값(따옴표 글자, 설정 값)을 판정 글에서 ****로 가리고 masked(묶음 id별 횟수)를 돌려준다.")
	public Map<String, Object> applyJudgements(
			@ToolParam(description = "묶음 파일(groupFindings의 결과) 절대경로") String groupFile,
			@ToolParam(description = "판정 목록. 판정({id, ...}) 목록, forEach 기록, 그런 목록의 목록이 올 수 있다") List<Object> verdicts,
			@ToolParam(description = "판정을 붙인 묶음 파일을 쓸 절대경로") String outputFile,
			@ToolParam(required = false, description = "이 필드가 비지 않은 묶음은 판정하지 않는 묶음이다") String presetField,
			@ToolParam(required = false, description = "판정하지 않는 묶음에 적을 값") Map<String, Object> preset,
			@ToolParam(required = false, description = "판정마다 비면 안 되는 필드") List<String> required,
			@ToolParam(required = false, description = "조건별로 비면 안 되는 필드: [{where: {..}, fields: [..]}]") List<Map<String, Object>> requiredWhen,
			@ToolParam(required = false, description = "그 묶음의 표본 id여야 하는 판정 필드") String sampleField,
			@ToolParam(required = false, description = "판정한 묶음의 수를 값별로 셀 필드") String countBy,
			@ToolParam(required = false, description = "결과에 담을 목록: 이름 → 조건(where)") Map<String, Object> lists,
			@ToolParam(required = false, description = "판정의 이 필드(목록)를 모두 모아 collected에 담는다") String collect,
			@ToolParam(required = false, description = "판정 글에서 소스의 값을 가릴 묶음의 조건(where). 주면 sourceRoot와 findingsFile이 필요하다") Map<String, Object> maskWhere,
			@ToolParam(required = false, description = "대상 앱 소스 루트의 절대경로") String sourceRoot,
			@ToolParam(required = false, description = "groupFindings에 넘긴 검출 목록(taggedFile)의 절대경로") String findingsFile,
			@ToolParam(required = false, description = "판정을 바꿔 적는 규칙: [{where: {..}, countBelow: N, set: {..}}]. where에 맞고 건수(count)가 N보다 작은 묶음에 set을 적는다. 처음 맞는 규칙만 쓴다") List<Map<String, Object>> rewrite) {
		GroupJudgement.Options options = new GroupJudgement.Options();
		options.presetField = presetField;
		options.preset = preset;
		options.required = required;
		options.requiredWhen = requiredWhen;
		options.sampleField = sampleField;
		options.countBy = countBy;
		options.lists = lists;
		options.collect = collect;
		options.rewrite = rewrite;
		try {
			if (maskWhere != null && !maskWhere.isEmpty()) {
				// 가릴 수 없는데 그대로 쓰면 값이 새어 나가므로 실패로 돌려줍니다.
				if (sourceRoot == null || !new File(sourceRoot).isDirectory()) {
					return failure("sourceRoot 폴더가 없습니다: " + sourceRoot);
				}
				options.maskWhere = maskWhere;
				options.mask = new VerdictMask(FindingFile.readAll(existing(findingsFile)), new File(sourceRoot));
			}
			return GroupJudgement.apply(existing(groupFile), verdicts, required(outputFile), options);
		} catch (IllegalArgumentException e) {
			return failure(e.getMessage());
		} catch (IOException e) {
			return failure("판정을 붙이지 못했습니다: " + e.getMessage());
		}
	}

	@ReplaySafe(read = { "judgedFile", "recipeDir" }, write = { "storeDir" })
	@Tool(description = "judgedFile에서 where에 맞는 묶음의 판정(match, reason)을 storeDir의 finding-policy.json에 합쳐 쓰고, recipeDir의 레시피를 storeDir/recipes 아래에 복사한다. storeDir이 비면 아무것도 하지 않는다.")
	public Map<String, Object> saveFindingPolicy(
			@ToolParam(description = "판정이 붙은 묶음 파일 절대경로") String judgedFile,
			@ToolParam(required = false, description = "저장 폴더 절대경로") String storeDir,
			@ToolParam(description = "저장할 묶음의 조건") Map<String, Object> where,
			@ToolParam(description = "정책에 적을 disposition") String disposition,
			@ToolParam(required = false, description = "같은 정책으로 보는 match의 칸(기본 rule)") String matchKey,
			@ToolParam(required = false, description = "함께 저장할 레시피 폴더") String recipeDir,
			@ToolParam(required = false, description = "storeDir/recipes 아래 폴더 이름") String recipeSubfolder) {
		if (storeDir == null || storeDir.isBlank()) {
			Map<String, Object> result = new LinkedHashMap<String, Object>();
			result.put("skipped", Boolean.TRUE);
			result.put("savedPolicies", 0);
			result.put("savedRecipes", 0);
			return result;
		}
		try {
			return PolicyStore.save(existing(judgedFile), new File(storeDir.trim()), where, disposition,
					matchKey == null || matchKey.isBlank() ? "rule" : matchKey,
					recipeDir == null || recipeDir.isBlank() ? null : new File(recipeDir), recipeSubfolder);
		} catch (IllegalArgumentException | YAMLException e) {
			return failure(e.getMessage());
		} catch (IOException e) {
			return failure("정책을 저장하지 못했습니다: " + e.getMessage());
		}
	}

	private static Map<String, Object> failure(String message) {
		Map<String, Object> failure = new LinkedHashMap<String, Object>();
		failure.put("success", Boolean.FALSE);
		failure.put("message", message);
		return failure;
	}

	@ReplaySafe(read = { "beforeFile", "afterFile" }, write = { "outputFile" })
	@Tool(description = "고치기 전(beforeFile)과 뒤(afterFile)의 검출을 견줘 사라짐·남음·새로 생김을 outputFile에 쓰고 건수를 돌려준다.")
	public Map<String, Object> compareFindings(
			@ToolParam(description = "전 검출 목록의 절대경로") String beforeFile,
			@ToolParam(description = "뒤 검출 목록의 절대경로") String afterFile,
			@ToolParam(description = "결과를 쓸 파일의 절대경로") String outputFile) {
		try {
			FindingCompare.Result compared = FindingCompare.compare(FindingFile.readAll(existing(beforeFile)),
					FindingFile.readAll(existing(afterFile)));
			FindingFile.writeAll(required(outputFile), compared.records());
			Map<String, Object> result = new LinkedHashMap<String, Object>();
			result.put("gone", compared.gone());
			result.put("remain", compared.remain());
			result.put("added", compared.added());
			result.put("outputFile", outputFile);
			return result;
		} catch (IOException e) {
			throw new UncheckedIOException("비교하지 못했습니다: " + e.getMessage(), e);
		}
	}

	/** 모양 표(모양 이름: [규칙, ...])를 규칙 → 모양으로 읽습니다. */
	static Map<String, String> shapes(String shapeFile) throws IOException {
		Map<String, String> shapes = new LinkedHashMap<String, String>();
		if (shapeFile == null || shapeFile.isBlank()) {
			return shapes;
		}
		Object loaded = new Yaml(new SafeConstructor(new LoaderOptions()))
				.load(Files.readString(existing(shapeFile).toPath(), StandardCharsets.UTF_8));
		if (!(loaded instanceof Map)) {
			throw new IllegalArgumentException("모양 표는 '모양 이름: [규칙, ...]' 모양이어야 합니다: " + shapeFile);
		}
		for (Map.Entry<?, ?> entry : ((Map<?, ?>) loaded).entrySet()) {
			if (!(entry.getValue() instanceof List)) {
				throw new IllegalArgumentException("모양의 값은 규칙 목록이어야 합니다: " + entry.getKey());
			}
			for (Object rule : (List<?>) entry.getValue()) {
				shapes.put(String.valueOf(rule), String.valueOf(entry.getKey()));
			}
		}
		return shapes;
	}

	private static File existing(String path) {
		if (path == null || path.isBlank() || !new File(path).isFile()) {
			throw new IllegalArgumentException("파일이 없습니다: " + path);
		}
		return new File(path);
	}

	private static File required(String path) {
		if (path == null || path.isBlank()) {
			throw new IllegalArgumentException("결과 파일 경로가 비었습니다.");
		}
		return new File(path);
	}

}
