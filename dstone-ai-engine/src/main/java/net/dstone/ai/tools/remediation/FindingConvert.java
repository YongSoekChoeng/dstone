package net.dstone.ai.tools.remediation;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiFunction;

import net.dstone.ai.tools.remediation.format.DependencyCheckJsonFormat;
import net.dstone.ai.tools.remediation.format.FileOutline;
import net.dstone.ai.tools.remediation.format.FindingFormat;
import net.dstone.ai.tools.remediation.format.FindingSink;
import net.dstone.ai.tools.remediation.format.MappedFormat;
import net.dstone.ai.tools.remediation.format.SarifFormat;
import net.dstone.ai.tools.remediation.format.SonarIssuesFormat;

/**
 * <pre>
 * 점검 결과 폴더를 살펴 형식을 알아보고, 고정 형식 파일 하나로 옮겨 적습니다. Spring을 모르는 순수 클래스입니다.
 * </pre>
 */
public final class FindingConvert {

	/** 읽을 수 있는 형식. 형식이 늘면 여기에 한 줄 더합니다. */
	private static final List<FindingFormat> FORMATS = Arrays.asList(new SarifFormat(), new SonarIssuesFormat(),
			new DependencyCheckJsonFormat());

	private static final String UNKNOWN = "unknown";

	private FindingConvert() {
	}

	/**
	 * <pre>
	 * 폴더 안(하위 폴더 포함)의 파일마다 형식을 알아봅니다.
	 * 결과: { files: [{path, format}], route: known | unknown }. 모르는 파일이 하나라도 있거나 파일이 없으면 unknown입니다.
	 * 모르는 파일에는 outline(뼈대)을 붙입니다.
	 * </pre>
	 */
	public static Map<String, Object> detect(File scanDir) {
		return detect(scanDir, null);
	}

	/**
	 * <pre>
	 * 변환 규칙(파일이나 폴더 목록)까지 써서 형식을 알아봅니다. 읽지 못한 규칙은 mappingErrors에 적고 쓰지 않습니다.
	 * </pre>
	 */
	public static Map<String, Object> detect(File scanDir, Object mappingFiles) {
		List<String> mappingErrors = new ArrayList<String>();
		List<FindingFormat> formats = formats(mappingFiles, mappingErrors);
		List<Map<String, Object>> files = new ArrayList<Map<String, Object>>();
		String route = "known";
		for (File file : filesUnder(scanDir)) {
			FindingFormat format = formatOf(formats, file);
			if (format == null) {
				route = UNKNOWN;
			}
			Map<String, Object> entry = new LinkedHashMap<String, Object>();
			entry.put("path", relative(scanDir, file));
			entry.put("format", format == null ? UNKNOWN : format.name());
			if (format == null) {
				entry.put("fullPath", file.getAbsolutePath().replace('\\', '/'));
				entry.put("outline", FileOutline.of(file));
			}
			files.add(entry);
		}
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("files", files);
		result.put("route", files.isEmpty() ? "empty" : route);
		if (!mappingErrors.isEmpty()) {
			result.put("mappingErrors", mappingErrors);
		}
		return result;
	}

	/**
	 * <pre>
	 * 아는 형식의 파일을 모두 읽어 outputFile(JSON Lines)에 씁니다. 모르는 파일은 건너뛰고 결과의 skipped에 적습니다.
	 * 결과에는 요약(건수, 도구별·단계별 건수, 파일별 건수, 경고)만 담습니다.
	 * sourceRoot가 null이면 도구가 적은 경로를 그대로 둡니다.
	 * </pre>
	 */
	public static Map<String, Object> convert(File scanDir, File outputFile, File sourceRoot) throws IOException {
		return convert(scanDir, outputFile, sourceRoot, null);
	}

	/**
	 * <pre>
	 * 변환 규칙(파일이나 폴더 목록)까지 써서 옮깁니다. 규칙은 정해진 형식 뒤에 시험합니다.
	 * </pre>
	 */
	public static Map<String, Object> convert(File scanDir, File outputFile, File sourceRoot, Object mappingFiles) throws IOException {
		List<String> mappingErrors = new ArrayList<String>();
		List<FindingFormat> formats = formats(mappingFiles, mappingErrors);
		List<File> inputs = filesUnder(scanDir);
		File output = outputFile.getCanonicalFile();
		File temporary = new File(output.getPath() + ".tmp");
		SourceIndex index = sourceRoot == null ? null : new SourceIndex(sourceRoot);

		List<Map<String, Object>> files = new ArrayList<Map<String, Object>>();
		List<String> skipped = new ArrayList<String>();
		Collector collector;
		try (FindingFile.Writer writer = FindingFile.writer(temporary)) {
			collector = new Collector(writer, index);
			for (File file : inputs) {
				File canonical = file.getCanonicalFile();
				if (canonical.equals(output) || canonical.equals(temporary)) {
					continue;
				}
				FindingFormat format = formatOf(formats, file);
				if (format == null) {
					skipped.add(relative(scanDir, file));
					continue;
				}
				int before = collector.count;
				collector.format = format.name();
				format.read(file, collector);
				Map<String, Object> entry = new LinkedHashMap<String, Object>();
				entry.put("path", relative(scanDir, file));
				entry.put("format", format.name());
				entry.put("count", collector.count - before);
				files.add(entry);
			}
		}
		Files.move(temporary.toPath(), output.toPath(), StandardCopyOption.REPLACE_EXISTING);

		for (Map.Entry<String, Set<String>> tool : collector.formatsByTool.entrySet()) {
			if (tool.getValue().size() > 1) {
				collector.warnings.add(tool.getKey() + " 결과가 " + String.join(", ", tool.getValue())
						+ " 두 형식으로 들어 있어 같은 건을 두 번 셌을 수 있습니다. 한 형식만 남기세요.");
			}
		}
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("count", collector.count);
		result.put("byTool", collector.byTool);
		result.put("byLevel", collector.byLevel);
		result.put("files", files);
		result.put("skipped", skipped);
		result.put("unresolvedPaths", collector.unresolved);
		collector.warnings.addAll(mappingErrors);
		result.put("warnings", collector.warnings);
		result.put("outputFile", output.getPath());
		return result;
	}

	/** 형식 부품이 넘긴 검출에 경로와 id를 채워 파일에 쓰고 건수를 셉니다. */
	private static final class Collector implements FindingSink {
		private final FindingFile.Writer writer;
		private final SourceIndex index;
		private final Set<String> ids = new LinkedHashSet<String>();
		private final Map<String, String> resolved = new HashMap<String, String>();
		private final Map<String, Integer> byTool = new TreeMap<String, Integer>();
		private final Map<String, Integer> byLevel = new TreeMap<String, Integer>();
		private final Map<String, Set<String>> formatsByTool = new TreeMap<String, Set<String>>();
		private final List<String> warnings = new ArrayList<String>();
		private String format;
		private int count;
		private int unresolved;

		private Collector(FindingFile.Writer writer, SourceIndex index) {
			this.writer = writer;
			this.index = index;
		}

		@Override
		public void accept(Finding finding) throws IOException {
			String file = finding.file();
			if (index != null && file != null && Finding.SOURCE.equals(finding.targetKind())) {
				if (!resolved.containsKey(file)) {
					resolved.put(file, index.resolve(file));
				}
				String found = resolved.get(file);
				if (found == null) {
					unresolved++;
				} else {
					file = found;
				}
			}
			Finding moved = finding.withFileAndId(file, null);
			String hash = moved.hashId();
			String id = hash;
			// 칸이 모두 같은 건이 두 번 나와도 id는 하나씩이어야 합니다.
			for (int n = 2; !ids.add(id); n++) {
				id = hash + "-" + n;
			}
			writer.write(moved.withFileAndId(file, id));
			count++;
			String tool = String.valueOf(finding.tool());
			byTool.merge(tool, 1, SUM);
			byLevel.merge(finding.level(), 1, SUM);
			String key = tool.toLowerCase(Locale.ROOT);
			if (!formatsByTool.containsKey(key)) {
				formatsByTool.put(key, new LinkedHashSet<String>());
			}
			formatsByTool.get(key).add(format);
		}

		@Override
		public void warn(String message) {
			warnings.add(message);
		}
	}

	private static final BiFunction<Integer, Integer, Integer> SUM = new BiFunction<Integer, Integer, Integer>() {
		@Override
		public Integer apply(Integer left, Integer right) {
			return left + right;
		}
	};

	/** 정해진 형식 뒤에 변환 규칙으로 만든 형식을 붙입니다. */
	private static List<FindingFormat> formats(Object mappingFiles, List<String> errors) {
		List<FindingFormat> formats = new ArrayList<FindingFormat>(FORMATS);
		for (File file : mappingRuleFiles(mappingFiles, errors)) {
			try {
				formats.add(MappedFormat.load(file));
			} catch (IllegalArgumentException e) {
				errors.add(e.getMessage());
			}
		}
		return formats;
	}

	/**
	 * <pre>
	 * 글자나 (겹쳐 있어도 되는) 목록으로 받은 경로를 규칙 파일 목록으로 바꿉니다. 폴더는 그 안의 *.yml 전부입니다.
	 * 없는 폴더는 건너뛰고, 없는 .yml 파일은 errors에 적습니다.
	 * </pre>
	 */
	static List<File> mappingRuleFiles(Object mappingFiles, List<String> errors) {
		List<File> files = new ArrayList<File>();
		if (mappingFiles instanceof List) {
			for (Object item : (List<?>) mappingFiles) {
				files.addAll(mappingRuleFiles(item, errors));
			}
			return files;
		}
		if (mappingFiles == null || String.valueOf(mappingFiles).isBlank()) {
			return files;
		}
		File path = new File(String.valueOf(mappingFiles).trim());
		if (path.isDirectory()) {
			File[] children = path.listFiles();
			Arrays.sort(children);
			for (File child : children) {
				if (child.isFile() && child.getName().endsWith(".yml")) {
					files.add(child);
				}
			}
		} else if (path.isFile()) {
			files.add(path);
		} else if (path.getName().endsWith(".yml")) {
			errors.add("변환 규칙 파일이 없습니다: " + path);
		}
		return files;
	}

	private static FindingFormat formatOf(List<FindingFormat> formats, File file) {
		for (FindingFormat format : formats) {
			if (format.accepts(file)) {
				return format;
			}
		}
		return null;
	}

	/** 폴더 안의 모든 파일(이름 순). 점(.)으로 시작하는 것은 뺍니다. */
	static List<File> filesUnder(File folder) {
		File[] children = folder.listFiles();
		if (children == null) {
			throw new IllegalArgumentException("결과 폴더를 읽을 수 없습니다: " + folder);
		}
		Arrays.sort(children);
		List<File> files = new ArrayList<File>();
		for (File child : children) {
			if (child.getName().startsWith(".")) {
				continue;
			}
			if (child.isDirectory()) {
				files.addAll(filesUnder(child));
			} else {
				files.add(child);
			}
		}
		return files;
	}

	static String relative(File folder, File file) {
		return folder.toPath().relativize(file.toPath()).toString().replace('\\', '/');
	}

}
