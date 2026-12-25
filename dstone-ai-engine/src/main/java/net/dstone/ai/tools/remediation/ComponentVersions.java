package net.dstone.ai.tools.remediation;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <pre>
 * 라이브러리 버전 비교, 영향 범위에서 안전한 버전 찾기, jar에서 이름·버전 읽기입니다. LLM 없이 계산합니다.
 *
 * 버전은 숫자 조각과 글자 조각으로 나눠 견줍니다.
 *   alpha, beta, milestone(m), rc, cr, snapshot, preview, pre, dev   정식판보다 앞
 *   release, final, ga, 그 밖의 글자(jre 같은 종류 표시)              정식판과 같음
 *   sp                                                                정식판보다 뒤
 * </pre>
 */
public final class ComponentVersions {

	private static final Pattern PART = Pattern.compile("\\d+|[A-Za-z]+");

	private static final List<String> EARLY = Arrays.asList("dev", "snapshot", "alpha", "beta", "preview", "pre",
			"milestone", "m", "rc", "cr");

	private ComponentVersions() {
	}

	/** 숫자가 하나도 없으면 버전으로 보지 않습니다. */
	public static boolean readable(String version) {
		return version != null && version.matches(".*\\d.*");
	}

	public static int compare(String left, String right) {
		List<String> a = parts(left);
		List<String> b = parts(right);
		for (int i = 0; i < Math.max(a.size(), b.size()); i++) {
			int order = compareParts(i < a.size() ? a.get(i) : null, i < b.size() ? b.get(i) : null);
			if (order != 0) {
				return order;
			}
		}
		return 0;
	}

	private static List<String> parts(String version) {
		List<String> parts = new ArrayList<String>();
		Matcher matcher = PART.matcher(version);
		while (matcher.find()) {
			String part = matcher.group().toLowerCase(Locale.ROOT);
			// 맨 앞의 v(v1.2.3)는 뜻이 없습니다.
			if (!(parts.isEmpty() && "v".equals(part))) {
				parts.add(part);
			}
		}
		return parts;
	}

	private static int compareParts(String left, String right) {
		boolean leftNumber = number(left);
		boolean rightNumber = number(right);
		if (leftNumber && rightNumber) {
			return new BigInteger(left).compareTo(new BigInteger(right));
		}
		if (leftNumber) {
			// 1.2, 1.2.0, 1.2.0.RELEASE는 같고, 1.2.1은 1.2나 1.2.0-rc보다 뒤입니다.
			int word = rank(right);
			return word == 0 ? new BigInteger(left).signum() : -word;
		}
		if (rightNumber) {
			return -compareParts(right, left);
		}
		int order = Integer.compare(rank(left), rank(right));
		if (order != 0 || rank(left) == 0) {
			return order;
		}
		return Integer.compare(EARLY.indexOf(left), EARLY.indexOf(right));
	}

	private static boolean number(String part) {
		return part != null && Character.isDigit(part.charAt(0));
	}

	/** 음수: 정식판보다 앞, 0: 정식판과 같음, 양수: 뒤 */
	private static int rank(String part) {
		if (part == null) {
			return 0;
		}
		if (EARLY.contains(part)) {
			return -1;
		}
		return "sp".equals(part) ? 1 : 0;
	}

	/** 정식판보다 앞선 시험판(alpha, beta, m, rc, snapshot 따위)인지 */
	public static boolean preRelease(String version) {
		for (String part : parts(version)) {
			if (EARLY.contains(part)) {
				return true;
			}
		}
		return false;
	}

	/** 앞의 숫자(major). 숫자가 없으면 빈 글자입니다. */
	public static String major(String version) {
		List<String> parts = parts(version);
		return parts.isEmpty() ? "" : parts.get(0);
	}

	/**
	 * <pre>
	 * 안전한 버전. above가 true면 "version보다 뒤의 버전"이라는 뜻입니다(영향 범위가 '이 버전까지'로만 적혀 있어 다음 버전 번호를 모를 때).
	 * </pre>
	 */
	public record Fix(String version, boolean above, boolean majorChange) {
	}

	/** <pre>installed가 해결 버전 이상(above면 그보다 뒤)이고 어느 영향 범위에도 들지 않는지</pre> */
	static boolean fixedBy(String installed, Fix fix, List<? extends Map<?, ?>> ranges) {
		if (!readable(installed) || compare(installed, fix.version()) < (fix.above() ? 1 : 0)) {
			return false;
		}
		for (Map<?, ?> range : ranges) {
			if (affected(range, installed, false)) {
				return false;
			}
		}
		return true;
	}

	/** version(above면 그 바로 뒤)이 범위 안이면 true. 범위는 versionStart/End + Including/Excluding 칸입니다. */
	private static boolean affected(Map<?, ?> range, String version, boolean above) {
		return afterStart(range.get("versionStartIncluding"), version, above, true)
				&& afterStart(range.get("versionStartExcluding"), version, above, false)
				&& beforeEnd(range.get("versionEndIncluding"), version, above, true)
				&& beforeEnd(range.get("versionEndExcluding"), version, above, false);
	}

	private static boolean afterStart(Object bound, String version, boolean above, boolean including) {
		if (bound == null) {
			return true;
		}
		int order = point(version, above, String.valueOf(bound));
		return including ? order >= 0 : order > 0;
	}

	private static boolean beforeEnd(Object bound, String version, boolean above, boolean including) {
		if (bound == null) {
			return true;
		}
		int order = point(version, above, String.valueOf(bound));
		return including ? order <= 0 : order < 0;
	}

	private static int point(String version, boolean above, String bound) {
		int order = compare(version, bound);
		return order == 0 && above ? 1 : order;
	}

	/**
	 * <pre>
	 * current 이후이면서 ranges의 어느 범위에도 들지 않는 가장 낮은 버전을 찾습니다. 같은 major 안의 것을 먼저 고르고,
	 * 없으면 가장 낮은 것을 고르며 majorChange를 적습니다.
	 * 후보는 범위의 끝 버전들입니다. 그런 후보가 없으면(끝이 없는 범위 등) null입니다.
	 * </pre>
	 */
	public static Fix fix(String current, List<? extends Map<?, ?>> ranges) {
		List<Fix> candidates = new ArrayList<Fix>();
		for (Map<?, ?> range : ranges) {
			addCandidate(candidates, range.get("versionEndExcluding"), false, current);
			addCandidate(candidates, range.get("versionEndIncluding"), true, current);
		}
		candidates.sort(new Comparator<Fix>() {
			@Override
			public int compare(Fix left, Fix right) {
				int order = ComponentVersions.compare(left.version(), right.version());
				return order != 0 ? order : Boolean.compare(left.above(), right.above());
			}
		});
		Fix first = null;
		for (Fix candidate : candidates) {
			boolean safe = true;
			for (Map<?, ?> range : ranges) {
				if (affected(range, candidate.version(), candidate.above())) {
					safe = false;
					break;
				}
			}
			if (!safe) {
				continue;
			}
			if (major(candidate.version()).equals(major(current))) {
				return candidate;
			}
			if (first == null) {
				first = new Fix(candidate.version(), candidate.above(), true);
			}
		}
		return first;
	}

	private static void addCandidate(List<Fix> candidates, Object bound, boolean above, String current) {
		if (bound != null && readable(String.valueOf(bound)) && point(String.valueOf(bound), above, current) > 0) {
			candidates.add(new Fix(String.valueOf(bound), above, false));
		}
	}

	/** jar에서 읽은 이름과 버전. 없는 것은 null입니다. */
	public record Coordinates(String group, String name, String version) {
	}

	/**
	 * <pre>
	 * jar의 META-INF/maven/**&#47;pom.properties를 먼저 보고, 없으면 MANIFEST.MF를 봅니다.
	 * 여러 라이브러리를 한 jar에 담은 경우에는 파일 이름이 artifactId로 시작하는 것만 고릅니다. 고를 수 없으면 null입니다.
	 * </pre>
	 */
	public static Coordinates read(File jar) throws IOException {
		try (JarFile file = new JarFile(jar)) {
			List<Coordinates> found = new ArrayList<Coordinates>();
			Enumeration<JarEntry> entries = file.entries();
			while (entries.hasMoreElements()) {
				JarEntry entry = entries.nextElement();
				if (entry.getName().startsWith("META-INF/maven/") && entry.getName().endsWith("/pom.properties")) {
					Properties properties = new Properties();
					try (InputStream in = file.getInputStream(entry)) {
						properties.load(in);
					}
					found.add(new Coordinates(properties.getProperty("groupId"), properties.getProperty("artifactId"),
							properties.getProperty("version")));
				}
			}
			if (found.size() == 1) {
				return found.get(0);
			}
			Coordinates named = null;
			for (Coordinates coordinates : found) {
				// 파일 이름과 맞는 것이 여럿이면 이름이 가장 긴 것(가장 구체적인 것)을 고릅니다.
				if (coordinates.name() != null && jar.getName().startsWith(coordinates.name() + "-")
						&& (named == null || coordinates.name().length() > named.name().length())) {
					named = coordinates;
				}
			}
			if (named != null) {
				return named;
			}
			Manifest manifest = file.getManifest();
			if (manifest == null) {
				return null;
			}
			Attributes main = manifest.getMainAttributes();
			String version = first(main, "Bundle-Version", "Implementation-Version");
			String name = first(main, "Bundle-SymbolicName", "Automatic-Module-Name", "Implementation-Title");
			if (name != null && name.indexOf(';') >= 0) {
				name = name.substring(0, name.indexOf(';'));
			}
			return version == null && name == null ? null : new Coordinates(null, name, version);
		}
	}

	private static String first(Attributes attributes, String... names) {
		for (String name : names) {
			String value = attributes.getValue(name);
			if (value != null && !value.isBlank()) {
				return value.trim();
			}
		}
		return null;
	}

}
