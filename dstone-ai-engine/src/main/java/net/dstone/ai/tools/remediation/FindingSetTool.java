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

	@ReplaySafe(read = { "inputFile", "policyFiles" }, write = { "outputFile" })
	@Tool(description = "정책 파일(policyFiles, 앞이 우선)에 맞는 검출에 disposition을 적어 outputFile에 쓴다. disposition별 건수를 돌려준다.")
	public Map<String, Object> applyFindingPolicy(
			@ToolParam(description = "검출 목록의 절대경로") String inputFile,
			@ToolParam(description = "결과를 쓸 파일의 절대경로") String outputFile,
			@ToolParam(required = false, description = "정책 파일 절대경로 목록. 비면 아무것도 적용하지 않는다") List<String> policyFiles) {
		try {
			List<File> files = new ArrayList<File>();
			if (policyFiles != null) {
				for (String path : policyFiles) {
					files.add(existing(path));
				}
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
			@ToolParam(required = false, description = "groupKey를 적은 검출 목록도 쓸 때 그 절대경로") String taggedFile) {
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
			result.put("groups", summary);
			result.put("outputFile", outputFile);
			return result;
		} catch (IOException e) {
			throw new UncheckedIOException("묶지 못했습니다: " + e.getMessage(), e);
		}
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
