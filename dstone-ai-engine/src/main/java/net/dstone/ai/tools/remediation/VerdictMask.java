package net.dstone.ai.tools.remediation;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <pre>
 * 묶음에 속한 검출이 가리키는 소스 줄에서 값(따옴표 글자, 설정 파일의 '이름: 값')을 모아,
 * 판정 글에 옮겨 적힌 그 값을 ****로 가립니다. 비밀값이 질문이나 근거를 타고 문서에 남지 않게 하려는 것입니다.
 * 읽은 값은 어디에도 남기거나 로그로 찍지 않습니다.
 * </pre>
 */
final class VerdictMask {

	static final String MASK = "****";

	/** 묶음 하나에서 읽는 줄 수의 상한 */
	static final int MAX_LINES = 200;

	/** 이보다 짧은 값은 가리지 않습니다. */
	private static final int MIN_LENGTH = 4;

	private static final Pattern QUOTED = Pattern.compile("\"((?:\\\\.|[^\"\\\\])*)\"|'((?:\\\\.|[^'\\\\])*)'");

	private static final Pattern SETTING = Pattern.compile("^\\s*(?:-\\s+)?(?:export\\s+)?[\\w.\\-\\[\\]]+\\s*[:=]\\s*(.+?)\\s*$");

	/** ${이름:기본값}의 기본값 */
	private static final Pattern DEFAULT_VALUE = Pattern.compile("\\$\\{[^:{}]+:([^{}]+)\\}");

	private static final List<String> SETTING_FILES = Arrays.asList(".yml", ".yaml", ".properties", ".env", ".conf", ".ini");

	private final Map<String, Finding> findings = new HashMap<String, Finding>();
	private final File sourceRoot;

	VerdictMask(List<Finding> tagged, File sourceRoot) throws IOException {
		for (Finding finding : tagged) {
			findings.put(finding.id(), finding);
		}
		this.sourceRoot = sourceRoot.getCanonicalFile();
	}

	/** 그 묶음의 소스 줄에서 모은 값. 긴 것부터 담습니다. */
	List<String> literals(Map<String, Object> group) throws IOException {
		Map<String, Set<Integer>> lines = new LinkedHashMap<String, Set<Integer>>();
		int count = 0;
		Object ids = group.get("ids");
		if (ids instanceof List) {
			for (Object id : (List<?>) ids) {
				Finding finding = findings.get(String.valueOf(id));
				if (finding == null || finding.file() == null) {
					continue;
				}
				if (!lines.containsKey(finding.file())) {
					lines.put(finding.file(), new LinkedHashSet<Integer>());
				}
				Set<Integer> numbers = lines.get(finding.file());
				List<int[]> ranges = new ArrayList<int[]>();
				if (finding.line() != null) {
					ranges.add(new int[] { finding.line(), finding.endLine() == null ? finding.line() : finding.endLine() });
				}
				for (Map<String, Object> member : FindingMembers.of(finding)) {
					if (member.get("line") instanceof Number) {
						int line = ((Number) member.get("line")).intValue();
						ranges.add(new int[] { line, line });
					}
				}
				for (int[] range : ranges) {
					for (int line = Math.max(1, range[0]); line <= range[1] && count < MAX_LINES; line++) {
						if (numbers.add(line)) {
							count++;
						}
					}
				}
			}
		}
		Set<String> values = new LinkedHashSet<String>();
		for (Map.Entry<String, Set<Integer>> entry : lines.entrySet()) {
			collect(entry.getKey(), entry.getValue(), values);
		}
		List<String> sorted = new ArrayList<String>(values);
		Collections.sort(sorted, new Comparator<String>() {
			@Override
			public int compare(String left, String right) {
				return right.length() - left.length();
			}
		});
		return sorted;
	}

	private void collect(String file, Set<Integer> numbers, Set<String> values) throws IOException {
		File source;
		try {
			source = new File(sourceRoot, file).getCanonicalFile();
		} catch (IOException e) {
			// 라이브러리 검출의 file 칸('이름:버전' 등)처럼 경로가 될 수 없는 값은 Windows에서 예외가 납니다. 소스가 아니므로 건너뜁니다.
			return;
		}
		// 소스 루트 밖이나 없는 파일은 읽지 않습니다.
		if (numbers.isEmpty() || !source.toPath().startsWith(sourceRoot.toPath()) || !source.isFile()) {
			return;
		}
		boolean setting = false;
		for (String suffix : SETTING_FILES) {
			setting = setting || source.getName().endsWith(suffix);
		}
		int last = Collections.max(numbers);
		try (BufferedReader reader = new BufferedReader(
				new InputStreamReader(Files.newInputStream(source.toPath()), StandardCharsets.UTF_8))) {
			String text = reader.readLine();
			for (int number = 1; text != null && number <= last; number++, text = reader.readLine()) {
				if (!numbers.contains(number)) {
					continue;
				}
				Matcher quoted = QUOTED.matcher(text);
				while (quoted.find()) {
					add(values, quoted.group(1) != null ? quoted.group(1) : quoted.group(2));
				}
				Matcher pair = setting ? SETTING.matcher(text) : null;
				if (pair != null && pair.matches()) {
					setting(values, pair.group(1));
				}
			}
		}
	}

	private static void setting(Set<String> values, String raw) {
		if (raw.startsWith("#")) {
			return;
		}
		String value = raw;
		if (value.startsWith("\"") || value.startsWith("'")) {
			// 따옴표 값은 위에서 이미 모았습니다.
			return;
		}
		int comment = value.indexOf(" #");
		if (comment >= 0) {
			value = value.substring(0, comment).trim();
		}
		add(values, value);
		Matcher fallback = DEFAULT_VALUE.matcher(value);
		while (fallback.find()) {
			add(values, fallback.group(1));
		}
	}

	private static void add(Set<String> values, String value) {
		if (value != null && value.trim().length() >= MIN_LENGTH) {
			values.add(value);
		}
	}

	/**
	 * <pre>
	 * 값 안의 모든 글자 칸(목록·맵 안쪽까지)에서 literals를 가린 사본을 만듭니다. count[0]에 가린 횟수를 더합니다.
	 * 묶음을 잇는 id 칸은 그대로 둡니다.
	 * </pre>
	 */
	static Object mask(Object value, List<String> literals, int[] count) {
		if (value instanceof String) {
			String text = (String) value;
			for (String literal : literals) {
				for (int at = text.indexOf(literal); at >= 0; at = text.indexOf(literal, at + MASK.length())) {
					text = text.substring(0, at) + MASK + text.substring(at + literal.length());
					count[0]++;
				}
			}
			return text;
		}
		if (value instanceof List) {
			List<Object> copy = new ArrayList<Object>();
			for (Object item : (List<?>) value) {
				copy.add(mask(item, literals, count));
			}
			return copy;
		}
		if (value instanceof Map) {
			Map<String, Object> copy = new LinkedHashMap<String, Object>();
			for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
				String key = String.valueOf(entry.getKey());
				copy.put(key, "id".equals(key) ? entry.getValue() : mask(entry.getValue(), literals, count));
			}
			return copy;
		}
		return value;
	}

}
