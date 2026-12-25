package net.dstone.ai.tools.remediation;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * <pre>
 * 점검을 믿을 수 있는 상태인지 따져 보는 순수 클래스입니다(Spring을 모릅니다).
 *   - 빌드 결과(class 폴더, 묶음 파일)가 소스보다 새것인지
 *   - 빌드 출력에서 오류가 난 소스 파일이 전체의 얼마인지
 *   - 소스에 있는데 class가 없는 것은 무엇인지
 * 빌드 결과가 어디 있는지는 받아서만 압니다. 흔한 폴더를 짐작해 찾지 않습니다.
 * </pre>
 */
public final class BaselineCheck {

	/** 확장자를 주지 않았을 때 보는 소스 파일. class 파일을 만드는 언어들입니다. */
	public static final List<String> DEFAULT_EXTENSIONS = Collections.unmodifiableList(Arrays.asList("java", "kt", "groovy", "scala"));

	public static final String FRESH = "fresh";
	public static final String STALE = "stale";
	public static final String UNKNOWN = "unknown";

	private static final Set<String> SKIP_DIRS = new LinkedHashSet<String>(Arrays.asList(".git", ".svn", "node_modules"));
	private static final List<String> ARCHIVES = Arrays.asList(".jar", ".war", ".ear");
	private static final Pattern PACKAGE = Pattern.compile("^\\s*package\\s+([\\w.]+)", Pattern.MULTILINE);

	private BaselineCheck() {
	}

	/** 빌드 결과에서 읽은 것: 가장 새 시각(없으면 0)과 class 이름들(a/b/C.class) */
	public record Outputs(long latest, List<String> classes) {
	}

	/**
	 * <pre>
	 * sourceRoot 아래 소스 파일을 찾습니다. excluded(빌드 결과 폴더) 아래는 보지 않습니다. 결과는 이름 순입니다.
	 * </pre>
	 */
	public static List<File> sources(File sourceRoot, List<String> extensions, List<File> excluded) throws IOException {
		final Set<String> wanted = new LinkedHashSet<String>();
		for (String extension : extensions == null || extensions.isEmpty() ? DEFAULT_EXTENSIONS : extensions) {
			wanted.add(extension.trim().toLowerCase(Locale.ROOT).replaceFirst("^\\*?\\.", ""));
		}
		final Set<Path> skipped = new LinkedHashSet<Path>();
		if (excluded != null) {
			for (File folder : excluded) {
				skipped.add(folder.toPath().toAbsolutePath().normalize());
			}
		}
		final Path root = sourceRoot.toPath().toAbsolutePath().normalize();
		final List<File> found = new ArrayList<File>();
		Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
				if (!dir.equals(root) && (SKIP_DIRS.contains(String.valueOf(dir.getFileName())) || skipped.contains(dir))) {
					return FileVisitResult.SKIP_SUBTREE;
				}
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
				String name = String.valueOf(file.getFileName());
				int dot = name.lastIndexOf('.');
				if (dot >= 0 && wanted.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT))) {
					found.add(file.toFile());
				}
				return FileVisitResult.CONTINUE;
			}
		});
		Collections.sort(found);
		return found;
	}

	/**
	 * <pre>
	 * 빌드 결과를 읽습니다. 항목마다 class 폴더, 묶음 파일(jar·war·ear), 또는 그런 것이 든 폴더입니다.
	 * 없는 항목은 그냥 넘어갑니다.
	 * </pre>
	 */
	public static Outputs outputs(List<File> paths) throws IOException {
		final long[] latest = new long[1];
		final List<String> classes = new ArrayList<String>();
		for (File path : paths) {
			if (!path.exists()) {
				continue;
			}
			final Path base = path.toPath();
			Files.walkFileTree(base, new SimpleFileVisitor<Path>() {
				@Override
				public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
					String name = String.valueOf(file.getFileName()).toLowerCase(Locale.ROOT);
					boolean archive = isArchive(name);
					if (!archive && !name.endsWith(".class")) {
						return FileVisitResult.CONTINUE;
					}
					latest[0] = Math.max(latest[0], file.toFile().lastModified());
					if (archive) {
						readEntries(file.toFile(), classes);
					} else {
						classes.add((file.equals(base) ? file.getFileName() : base.relativize(file)).toString().replace('\\', '/'));
					}
					return FileVisitResult.CONTINUE;
				}
			});
		}
		return new Outputs(latest[0], classes);
	}

	/** 소스 가운데 가장 새 수정 시각. 소스가 없으면 0입니다. */
	public static long latest(List<File> files) {
		long latest = 0;
		for (File file : files) {
			latest = Math.max(latest, file.lastModified());
		}
		return latest;
	}

	/** 빌드 결과가 소스보다 오래됐으면 stale, 견줄 것이 없으면 unknown입니다. */
	public static String freshness(long sourceLatest, long outputLatest) {
		if (sourceLatest <= 0 || outputLatest <= 0) {
			return UNKNOWN;
		}
		return outputLatest < sourceLatest ? STALE : FRESH;
	}

	/**
	 * <pre>
	 * .java 소스 가운데 class가 없는 것(sourceRoot 기준 상대경로)을 돌려줍니다.
	 * 소스에 적힌 package와 파일 이름으로 class 이름을 만들고, 빌드 결과의 이름 끝이 같은지 봅니다(앞에 붙는 폴더는 묶는 방식마다 달라서).
	 * </pre>
	 */
	public static List<String> missingClasses(File sourceRoot, List<File> sources, List<String> classes) throws IOException {
		Set<String> suffixes = new LinkedHashSet<String>();
		for (String name : classes) {
			String rest = name;
			suffixes.add(rest);
			for (int slash = rest.indexOf('/'); slash >= 0; slash = rest.indexOf('/')) {
				rest = rest.substring(slash + 1);
				suffixes.add(rest);
			}
		}
		List<String> missing = new ArrayList<String>();
		for (File source : sources) {
			String name = source.getName();
			if (!name.endsWith(".java") || "package-info.java".equals(name) || "module-info.java".equals(name)) {
				continue;
			}
			// 인코딩이 UTF-8이 아닌 소스도 package 줄은 읽을 수 있게 바이트를 그대로 옮깁니다
			Matcher matcher = PACKAGE.matcher(new String(Files.readAllBytes(source.toPath()), StandardCharsets.ISO_8859_1));
			String folder = matcher.find() ? matcher.group(1).replace('.', '/') + "/" : "";
			if (!suffixes.contains(folder + name.substring(0, name.length() - ".java".length()) + ".class")) {
				missing.add(relative(sourceRoot, source));
			}
		}
		return missing;
	}

	/**
	 * <pre>
	 * 빌드 출력(log)에서 오류가 난 소스 파일을 찾습니다. "경로.확장자:줄", "경로.확장자:[줄,칸]", "경로.확장자(줄" 모양을 봅니다.
	 * 경고 줄과 실행 중 호출 기록(at ...) 줄은 뺍니다. 받은 소스 목록에 있는 파일만 셉니다.
	 * 실패한 빌드에만 쓰세요. 성공한 빌드의 출력에는 오류가 아닌 위치도 섞여 있습니다.
	 * </pre>
	 */
	public static List<String> errorFiles(File log, File sourceRoot, List<File> sources) throws IOException {
		Set<String> extensions = new LinkedHashSet<String>();
		Map<String, List<String>> byName = new HashMap<String, List<String>>();
		for (File source : sources) {
			String name = source.getName();
			extensions.add(Pattern.quote(name.substring(name.lastIndexOf('.') + 1)));
			if (!byName.containsKey(name)) {
				byName.put(name, new ArrayList<String>());
			}
			byName.get(name).add(relative(sourceRoot, source));
		}
		if (extensions.isEmpty()) {
			return new ArrayList<String>();
		}
		Pattern position = Pattern.compile("([^\\s\"'\\[\\]()<>:]+\\.(?:" + String.join("|", extensions) + "))(?::\\[?\\d|\\(\\d)");
		Set<String> found = new LinkedHashSet<String>();
		try (BufferedReader reader = reader(log)) {
			String line;
			while ((line = reader.readLine()) != null) {
				if (!isErrorLine(line)) {
					continue;
				}
				Matcher matcher = position.matcher(line);
				while (matcher.find()) {
					String path = matcher.group(1).replace('\\', '/');
					List<String> candidates = byName.get(path.substring(path.lastIndexOf('/') + 1));
					if (candidates == null) {
						continue;
					}
					String match = candidates.get(0);
					for (String candidate : candidates) {
						if (path.equals(candidate) || path.endsWith("/" + candidate) || candidate.endsWith("/" + path)) {
							match = candidate;
							break;
						}
					}
					found.add(match);
				}
			}
		}
		return new ArrayList<String>(found);
	}

	/** 경고 줄과 호출 기록 줄은 오류 줄이 아닙니다. */
	static boolean isErrorLine(String line) {
		String text = line.trim();
		String lower = text.toLowerCase(Locale.ROOT);
		return !text.startsWith("at ") && !lower.contains("warning") && !lower.startsWith("[warn");
	}

	/** 빌드 출력을 읽습니다. 글자 인코딩이 섞여 있어도 끊기지 않게 못 읽는 글자는 바꿔 읽습니다. */
	static BufferedReader reader(File log) throws IOException {
		return new BufferedReader(new InputStreamReader(Files.newInputStream(log.toPath()), StandardCharsets.UTF_8.newDecoder()
				.onMalformedInput(CodingErrorAction.REPLACE).onUnmappableCharacter(CodingErrorAction.REPLACE)));
	}

	private static boolean isArchive(String lowerName) {
		for (String extension : ARCHIVES) {
			if (lowerName.endsWith(extension)) {
				return true;
			}
		}
		return false;
	}

	private static void readEntries(File archive, List<String> classes) throws IOException {
		try (ZipFile zip = new ZipFile(archive)) {
			Enumeration<? extends ZipEntry> entries = zip.entries();
			while (entries.hasMoreElements()) {
				String name = entries.nextElement().getName();
				if (name.endsWith(".class")) {
					classes.add(name);
				}
			}
		}
	}

	private static String relative(File root, File file) {
		return root.toPath().toAbsolutePath().normalize().relativize(file.toPath().toAbsolutePath().normalize()).toString().replace('\\', '/');
	}

}
