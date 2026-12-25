package net.dstone.ai.tools.remediation;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <pre>
 * 새로 쓴 변환 규칙이 쓸 만한지 시험합니다(순수 클래스). 정해진 형식이 아닌 파일만 봅니다.
 * 문제로 보는 것: 규칙 파일을 읽지 못함, 맞는 규칙이 없는 파일, 검출 0건, rule·message·위치(파일+줄 또는 라이브러리)가 빠진 건,
 * 소스 검출의 경로를 하나도 맞추지 못함.
 * </pre>
 */
public final class FindingMappingCheck {

	private static final int MAX_SAMPLE_TEXT = 200;

	private FindingMappingCheck() {
	}

	public static Map<String, Object> check(File scanDir, Object mappingFiles, File sourceRoot, File outputFile, int sampleSize)
			throws IOException {
		Map<String, Object> detected = FindingConvert.detect(scanDir);
		List<String> unknown = new ArrayList<String>();
		for (Object entry : (List<?>) detected.get("files")) {
			Map<?, ?> file = (Map<?, ?>) entry;
			if ("unknown".equals(file.get("format"))) {
				unknown.add(String.valueOf(file.get("path")));
			}
		}
		List<String> problems = new ArrayList<String>();
		List<String> ruleFiles = new ArrayList<String>();
		for (File file : FindingConvert.mappingRuleFiles(mappingFiles, new ArrayList<String>())) {
			ruleFiles.add(file.getAbsolutePath().replace('\\', '/'));
		}
		if (ruleFiles.isEmpty()) {
			problems.add("변환 규칙 파일이 없습니다.");
		}
		Map<String, Object> converted = FindingConvert.convert(scanDir, outputFile, sourceRoot, mappingFiles);
		for (Object warning : (List<?>) converted.get("warnings")) {
			// 정해진 형식의 경고는 이 시험과 상관없어서 변환 규칙에 관한 것만 봅니다.
			String text = String.valueOf(warning);
			if (text.startsWith("변환 규칙") || text.contains("severity 표") || text.contains("items[")) {
				problems.add(text);
			}
		}
		Map<String, Map<?, ?>> byPath = new LinkedHashMap<String, Map<?, ?>>();
		for (Object entry : (List<?>) converted.get("files")) {
			byPath.put(String.valueOf(((Map<?, ?>) entry).get("path")), (Map<?, ?>) entry);
		}

		SourceIndex index = new SourceIndex(sourceRoot);
		List<Map<String, Object>> files = new ArrayList<Map<String, Object>>();
		List<Map<String, Object>> samples = new ArrayList<Map<String, Object>>();
		try (FindingFile.Reader reader = FindingFile.reader(outputFile)) {
			// 변환 결과는 파일 순서대로 쌓이므로 파일별 건수만큼 이어 읽으면 그 파일의 검출입니다.
			for (Map<?, ?> entry : byPath.values()) {
				String path = String.valueOf(entry.get("path"));
				int count = (Integer) entry.get("count");
				boolean wanted = unknown.contains(path);
				int noRule = 0;
				int noMessage = 0;
				int noLocation = 0;
				int sources = 0;
				int matched = 0;
				int sampled = 0;
				for (int i = 0; i < count; i++) {
					Finding finding = reader.next();
					if (!wanted) {
						continue;
					}
					noRule += finding.rule() == null ? 1 : 0;
					noMessage += finding.message() == null ? 1 : 0;
					boolean located = finding.component() != null || (finding.file() != null && finding.line() != null);
					noLocation += located ? 0 : 1;
					if (Finding.SOURCE.equals(finding.targetKind())) {
						sources++;
						matched += finding.file() != null && index.resolve(finding.file()) != null ? 1 : 0;
					}
					if (sampled < sampleSize) {
						samples.add(sample(path, finding));
						sampled++;
					}
				}
				if (!wanted) {
					continue;
				}
				Map<String, Object> file = new LinkedHashMap<String, Object>();
				file.put("path", path);
				file.put("format", entry.get("format"));
				file.put("count", count);
				file.put("missingRule", noRule);
				file.put("missingMessage", noMessage);
				file.put("missingLocation", noLocation);
				file.put("sourceCount", sources);
				file.put("matchedPaths", matched);
				files.add(file);
				if (count == 0) {
					problems.add(path + ": 검출이 한 건도 없습니다(items 경로를 확인하세요).");
				}
				if (noRule + noMessage + noLocation > 0) {
					problems.add(path + ": 필수 칸이 빠진 건이 있습니다(rule " + noRule + ", message " + noMessage + ", 위치 " + noLocation + ").");
				}
				if (sources > 0 && matched == 0) {
					problems.add(path + ": 파일 경로를 소스에서 하나도 찾지 못했습니다.");
				}
			}
		}
		for (String path : unknown) {
			if (!byPath.containsKey(path)) {
				problems.add(path + ": 맞는 변환 규칙이 없습니다(accepts를 확인하세요).");
			}
		}

		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("files", files);
		result.put("samples", samples);
		result.put("ruleFiles", ruleFiles);
		result.put("problems", problems);
		result.put("feedback", String.join("\n", problems));
		result.put("route", problems.isEmpty() ? "ok" : "problem");
		return result;
	}

	private static Map<String, Object> sample(String path, Finding finding) {
		Map<String, Object> sample = new LinkedHashMap<String, Object>();
		sample.put("source", path);
		sample.put("rule", finding.rule());
		sample.put("level", finding.level());
		sample.put("severity", finding.severity());
		sample.put("file", finding.file());
		sample.put("line", finding.line());
		sample.put("component", finding.component());
		String message = finding.message();
		sample.put("message", message != null && message.length() > MAX_SAMPLE_TEXT ? message.substring(0, MAX_SAMPLE_TEXT) : message);
		return sample;
	}

}
