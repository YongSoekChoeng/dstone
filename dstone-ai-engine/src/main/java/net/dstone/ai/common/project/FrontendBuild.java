package net.dstone.ai.common.project;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * <pre>
 * 화면을 따로 빌드하는 프로젝트(React·Vue 등)의 화면 빌드입니다. 설계: docs/temp/dstone-ai-화면빌드/01.설계.md.
 *
 * - [Build] 때: 리비전 소스의 화면 폴더에 의존성을 설치하고 빌드합니다({@link #install}, {@link #runScript}).
 * - 개발 결과 확인·테스트 서버: 작업 폴더에 리비전의 화면 소스를 복사하고 개발 결과를 덮어 빌드합니다({@link #buildOverlay}).
 *
 * 개발 결과는 Agent가 쓴 것이라 빌드할 때 실행되는 것은 원본 것만 씁니다.
 *   - package.json은 dependencies·devDependencies만 받습니다. 나머지(scripts 등)를 바꿨으면 빌드하지 않습니다.
 *   - 설정 파일(*.config.*, .npmrc, tsconfig*.json 등)을 바꿨으면 빌드하지 않습니다.
 *   - 라이브러리를 새로 넣으면 설치 스크립트를 끄고 설치합니다.
 *   - 빌드 프로세스에는 {@link #KEEP_ENV} 밖의 환경변수를 넘기지 않습니다.
 * </pre>
 */
public final class FrontendBuild {

	public static final List<String> TOOLS = Arrays.asList("NPM", "YARN", "PNPM");

	/** 빌드 결과 */
	public static final class Outcome {
		/** OK(빌드 통과) | FAILED(개발 결과 탓) | UNCHECKED(확인하지 못함) | SKIPPED(해당 없음) */
		public String status;
		public String message;
		/** 빌드 산출물 폴더(OK일 때) */
		public File outputDir;
		/** 새로 넣었거나 버전을 바꾼 라이브러리("이름@버전") */
		public List<String> libraries = new ArrayList<String>();

		static Outcome of(String status, String message) {
			Outcome outcome = new Outcome();
			outcome.status = status;
			outcome.message = message;
			return outcome;
		}
	}

	public static final String OK = "OK";
	public static final String FAILED = "FAILED";
	public static final String UNCHECKED = "UNCHECKED";
	public static final String SKIPPED = "SKIPPED";

	/** 화면 빌드 설정. 리비전 폴더의 build-layout.properties에 남깁니다 */
	public static final class Settings {
		public String dir;
		public String tool;
		public String script;
		public String output;

		public static Settings of(String dir, String tool, String script, String output) {
			if (dir == null || dir.trim().length() == 0) {
				return null;
			}
			Settings settings = new Settings();
			settings.dir = dir.trim().replace('\\', '/').replaceAll("/+$", "");
			settings.tool = tool == null || tool.trim().length() == 0 ? "NPM" : tool.trim();
			settings.script = script == null || script.trim().length() == 0 ? "build" : script.trim();
			settings.output = output == null || output.trim().length() == 0 ? "dist" : output.trim();
			return settings;
		}
	}

	/** 빌드 프로세스에 넘기는 환경변수 */
	private static final Set<String> KEEP_ENV = Set.of("PATH", "HOME", "TEMP", "TMP", "TMPDIR", "LANG", "LC_ALL", "SYSTEMROOT", "COMSPEC", "PATHEXT",
		"APPDATA", "LOCALAPPDATA", "USERPROFILE", "PROGRAMFILES", "NODE_HOME", "NODE_EXTRA_CA_CERTS", "HTTP_PROXY", "HTTPS_PROXY", "NO_PROXY");

	private static final Pattern PACKAGE_NAME = Pattern.compile("(@[a-z0-9][a-z0-9._-]*/)?[a-z0-9][a-z0-9._-]*");
	/** 저장소(registry)에서 받는 버전 표기만. 파일·git·URL 지정은 받지 않습니다 */
	private static final Pattern VERSION = Pattern.compile("[\\^~]?\\d+(\\.\\d+){0,2}(-[0-9A-Za-z.-]+)?");

	private static final String[] DEPENDENCY_KEYS = { "dependencies", "devDependencies" };

	private static final int MESSAGE_TAIL_LINES = 60;

	private static final ObjectMapper MAPPER = new ObjectMapper();

	private FrontendBuild() {
	}

	/** 리비전 폴더(sourceRoot의 부모)에 남긴 설정입니다. 화면 빌드를 쓰지 않으면 null. */
	public static Settings settingsOf(File revDir) throws IOException {
		File layout = new File(revDir, ProjectBuildService.LAYOUT_FILE);
		if (!layout.isFile()) {
			return null;
		}
		Properties props = new Properties();
		try (java.io.Reader reader = Files.newBufferedReader(layout.toPath(), StandardCharsets.UTF_8)) {
			props.load(reader);
		}
		return Settings.of(props.getProperty("frontDir"), props.getProperty("frontTool"), props.getProperty("frontScript"), props.getProperty("frontOutput"));
	}

	/** 잠금 파일 그대로 의존성을 설치합니다([Build]). 실패면 이유, 성공이면 null. */
	public static String install(File front, Settings settings, File log, long timeoutSeconds) throws IOException, InterruptedException {
		List<String> command = new ArrayList<String>();
		if ("YARN".equals(settings.tool)) {
			command.addAll(Arrays.asList("yarn", "install", "--frozen-lockfile"));
		} else if ("PNPM".equals(settings.tool)) {
			command.addAll(Arrays.asList("pnpm", "install", "--frozen-lockfile"));
		} else {
			command.add("npm");
			command.add(new File(front, "package-lock.json").isFile() ? "ci" : "install");
		}
		return execute(command, front, log, timeoutSeconds);
	}

	/** 빌드 스크립트를 실행합니다. 실패면 이유, 성공이면 null. */
	public static String runScript(File front, Settings settings, File log, long timeoutSeconds) throws IOException, InterruptedException {
		return execute(new ArrayList<String>(Arrays.asList(settings.tool.toLowerCase(Locale.ROOT), "run", settings.script)), front, log, timeoutSeconds);
	}

	/**
	 * <pre>
	 * 리비전의 화면 소스에 개발 결과를 덮어 빌드합니다. 리비전과 개발 결과 폴더는 읽기만 합니다.
	 * 라이브러리를 새로 넣어 빌드에 성공하면 갱신한 잠금 파일만 개발 결과 폴더에 씁니다.
	 * @param revSrc  리비전 소스 루트
	 * @param overlay 개발 결과 폴더(없으면 null)
	 * @param deleted 삭제 목록(소스 루트 기준 상대경로)
	 * @param workDir 작업 폴더. 있던 내용은 지웁니다
	 * </pre>
	 */
	public static Outcome buildOverlay(File revSrc, Settings settings, File overlay, Set<String> deleted, File workDir, long timeoutSeconds)
		throws IOException, InterruptedException {
		String prefix = settings.dir + "/";
		List<String> changed = new ArrayList<String>();
		if (overlay != null && new File(overlay, settings.dir).isDirectory()) {
			for (String rel : files(new File(overlay, settings.dir))) {
				changed.add(rel);
			}
		}
		List<String> removed = new ArrayList<String>();
		for (String rel : deleted) {
			if (rel.startsWith(prefix)) {
				removed.add(rel.substring(prefix.length()));
			}
		}
		if (changed.isEmpty() && removed.isEmpty()) {
			return Outcome.of(SKIPPED, "화면 폴더(" + settings.dir + ")에서 바뀐 파일이 없어 화면 빌드를 건너뜁니다.");
		}
		File original = new File(revSrc, settings.dir);
		File modules = new File(original, "node_modules");
		if (!modules.isDirectory()) {
			return Outcome.of(UNCHECKED, "화면 빌드를 확인하지 못했습니다: 리비전에 설치한 의존성이 없습니다. 프로젝트관리에서 [Build]를 다시 하세요.");
		}
		List<String> refused = refusedFiles(original, overlay == null ? null : new File(overlay, settings.dir), changed, removed);
		if (!refused.isEmpty()) {
			return Outcome.of(UNCHECKED, "화면 빌드를 확인하지 못했습니다: 빌드할 때 실행되는 설정을 바꿨습니다(" + String.join(", ", refused)
				+ "). 사람이 확인한 뒤 직접 빌드해야 합니다.");
		}
		unlink(new File(workDir, "node_modules"));
		deleteTree(workDir);
		Files.createDirectories(workDir.toPath());
		copyTree(original, workDir, Set.of("node_modules", settings.output));
		List<String> libraries = new ArrayList<String>();
		for (String rel : changed) {
			// 잠금 파일은 원본에서 시작해 설치 도구가 갱신한다
			if (isLockFile(rel)) {
				continue;
			}
			File from = new File(new File(overlay, settings.dir), rel);
			if ("package.json".equals(rel)) {
				String problem = mergePackage(new File(original, rel), from, new File(workDir, rel), libraries);
				if (problem != null) {
					return Outcome.of(UNCHECKED, "화면 빌드를 확인하지 못했습니다: " + problem);
				}
				continue;
			}
			File to = new File(workDir, rel);
			Files.createDirectories(to.getParentFile().toPath());
			Files.copy(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
		}
		for (String rel : removed) {
			Files.deleteIfExists(new File(workDir, rel).toPath());
		}
		File log = new File(workDir.getParentFile(), workDir.getName() + ".log");
		Files.deleteIfExists(log.toPath());
		File link = new File(workDir, "node_modules");
		try {
			if (libraries.isEmpty()) {
				link(link, modules);
			} else {
				List<String> command = new ArrayList<String>(Arrays.asList(settings.tool.toLowerCase(Locale.ROOT), "install", "--ignore-scripts"));
				if ("PNPM".equals(settings.tool)) {
					command.add("--no-frozen-lockfile");
				}
				String problem = execute(command, workDir, log, timeoutSeconds);
				if (problem != null) {
					return Outcome.of(UNCHECKED, "화면 빌드를 확인하지 못했습니다: 새 라이브러리(" + String.join(", ", libraries) + ")를 설치하지 못했습니다.\n" + tail(log));
				}
			}
			String problem = runScript(workDir, settings, log, timeoutSeconds);
			if (problem != null) {
				return Outcome.of(FAILED, "화면 빌드에 실패했습니다(" + settings.dir + ", " + problem + "):\n" + tail(log));
			}
		} finally {
			unlink(link);
		}
		File output = new File(workDir, settings.output);
		if (!output.isDirectory()) {
			return Outcome.of(UNCHECKED, "화면 빌드를 확인하지 못했습니다: 산출물 폴더가 없습니다(" + settings.output + "). 프로젝트관리의 산출물 폴더를 확인하세요.");
		}
		String message = "화면 빌드를 통과했습니다(바뀐 파일 " + (changed.size() + removed.size()) + "개).";
		if (!libraries.isEmpty()) {
			for (String name : new String[] { "package-lock.json", "yarn.lock", "pnpm-lock.yaml" }) {
				File lock = new File(workDir, name);
				if (lock.isFile()) {
					Files.copy(lock.toPath(), new File(new File(overlay, settings.dir), name).toPath(), StandardCopyOption.REPLACE_EXISTING);
				}
			}
			message += " 새로 넣은 라이브러리(라이선스와 이름을 확인하세요): " + String.join(", ", libraries);
		}
		Outcome outcome = Outcome.of(OK, message);
		outcome.outputDir = output;
		outcome.libraries = libraries;
		return outcome;
	}

	/** 빌드할 때 실행되거나 검사를 바꾸는 파일 가운데 원본과 달라진 것 */
	static List<String> refusedFiles(File original, File changedDir, List<String> changed, List<String> removed) throws IOException {
		List<String> result = new ArrayList<String>();
		for (String rel : changed) {
			if (rel.contains("node_modules/")) {
				result.add(rel);
				continue;
			}
			if (!isBuildSetting(rel)) {
				continue;
			}
			File before = new File(original, rel);
			if (!before.isFile() || !Arrays.equals(Files.readAllBytes(before.toPath()), Files.readAllBytes(new File(changedDir, rel).toPath()))) {
				result.add(rel);
			}
		}
		for (String rel : removed) {
			if (isBuildSetting(rel) || "package.json".equals(rel)) {
				result.add(rel + "(삭제)");
			}
		}
		return result;
	}

	private static boolean isBuildSetting(String rel) {
		String name = rel.substring(rel.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
		return name.contains(".config.") || name.startsWith(".npmrc") || name.startsWith(".yarnrc") || name.startsWith(".pnpmfile") || name.startsWith(".babelrc")
			|| name.startsWith(".postcssrc") || (name.startsWith("tsconfig") && name.endsWith(".json"))
			|| (rel.contains("/") && "package.json".equals(name));
	}

	private static boolean isLockFile(String rel) {
		return "package-lock.json".equals(rel) || "yarn.lock".equals(rel) || "pnpm-lock.yaml".equals(rel);
	}

	/** 원본 package.json에 개발 결과의 의존성만 옮깁니다. 받을 수 없으면 이유, 아니면 null. */
	static String mergePackage(File original, File changed, File target, List<String> libraries) throws IOException {
		JsonNode before = MAPPER.readTree(original);
		JsonNode after;
		try {
			after = MAPPER.readTree(changed);
		} catch (IOException e) {
			return "package.json이 올바른 JSON이 아닙니다.";
		}
		if (!(before instanceof ObjectNode) || !(after instanceof ObjectNode)) {
			return "package.json의 모양이 올바르지 않습니다.";
		}
		Set<String> keys = new LinkedHashSet<String>();
		for (Iterator<String> it = before.fieldNames(); it.hasNext();) {
			keys.add(it.next());
		}
		for (Iterator<String> it = after.fieldNames(); it.hasNext();) {
			keys.add(it.next());
		}
		keys.removeAll(Arrays.asList(DEPENDENCY_KEYS));
		List<String> others = new ArrayList<String>();
		for (String key : keys) {
			if (before.get(key) == null || !before.get(key).equals(after.get(key))) {
				others.add(key);
			}
		}
		if (!others.isEmpty()) {
			return "package.json에서 의존성이 아닌 항목을 바꿨습니다(" + String.join(", ", others) + "). 사람이 확인한 뒤 직접 빌드해야 합니다.";
		}
		ObjectNode merged = ((ObjectNode) before).deepCopy();
		for (String key : DEPENDENCY_KEYS) {
			JsonNode wanted = after.get(key);
			if (wanted == null) {
				merged.remove(key);
				continue;
			}
			for (Iterator<Map.Entry<String, JsonNode>> it = wanted.fields(); it.hasNext();) {
				Map.Entry<String, JsonNode> entry = it.next();
				JsonNode old = before.get(key) == null ? null : before.get(key).get(entry.getKey());
				if (entry.getValue().equals(old)) {
					continue;
				}
				String version = entry.getValue().asText();
				if (!PACKAGE_NAME.matcher(entry.getKey()).matches() || !VERSION.matcher(version).matches()) {
					return "라이브러리 '" + entry.getKey() + "@" + version + "'는 받지 않습니다. 저장소의 버전 번호(예: ^1.2.3)로 적어야 합니다.";
				}
				libraries.add(entry.getKey() + "@" + version);
			}
			merged.set(key, wanted);
		}
		MAPPER.writerWithDefaultPrettyPrinter().writeValue(target, merged);
		return null;
	}

	/* ---------------------------------------------------------------- 파일·프로세스 */

	private static String execute(List<String> command, File dir, File log, long timeoutSeconds) throws IOException, InterruptedException {
		if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows")) {
			command.add(0, "/c");
			command.add(0, "cmd.exe");
		}
		Files.createDirectories(log.getParentFile().toPath());
		Files.writeString(log.toPath(), "명령: " + String.join(" ", command) + "\n", StandardCharsets.UTF_8,
			java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
		ProcessBuilder builder = new ProcessBuilder(command).directory(dir).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(log));
		Map<String, String> keep = new LinkedHashMap<String, String>();
		for (Map.Entry<String, String> entry : builder.environment().entrySet()) {
			if (KEEP_ENV.contains(entry.getKey().toUpperCase(Locale.ROOT))) {
				keep.put(entry.getKey(), entry.getValue());
			}
		}
		keep.put("CI", "true");
		builder.environment().clear();
		builder.environment().putAll(keep);
		Process process;
		try {
			process = builder.start();
		} catch (IOException e) {
			return "명령을 실행하지 못했습니다(" + command.get(0) + "): " + e.getMessage();
		}
		process.getOutputStream().close();
		if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
			for (Iterator<ProcessHandle> it = process.descendants().iterator(); it.hasNext();) {
				it.next().destroyForcibly();
			}
			process.destroyForcibly();
			return "시간(" + timeoutSeconds + "초)이 넘었습니다";
		}
		return process.exitValue() == 0 ? null : "종료 코드 " + process.exitValue();
	}

	/** 원본의 node_modules를 작업 폴더에 잇습니다. Windows에서 심볼릭 링크 권한이 없으면 junction을 씁니다. */
	private static void link(File link, File target) throws IOException, InterruptedException {
		try {
			Files.createSymbolicLink(link.toPath(), target.toPath().toAbsolutePath());
		} catch (IOException e) {
			Process process = new ProcessBuilder("cmd.exe", "/c", "mklink", "/J", link.getAbsolutePath(), target.getAbsolutePath()).start();
			if (!process.waitFor(30, TimeUnit.SECONDS) || process.exitValue() != 0) {
				throw e;
			}
		}
	}

	/** 링크만 지웁니다. 링크를 따라가 원본을 지우지 않도록 작업 폴더를 지우기 전에 반드시 먼저 부릅니다. */
	private static void unlink(File link) throws IOException {
		Path path = link.toPath();
		if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
			return;
		}
		BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
		// junction은 isOther로 보인다
		if (attrs.isSymbolicLink() || attrs.isOther()) {
			Files.delete(path);
		}
	}

	private static List<String> files(final File root) throws IOException {
		final List<String> result = new ArrayList<String>();
		Files.walkFileTree(root.toPath(), new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
				result.add(root.toPath().relativize(file).toString().replace('\\', '/'));
				return FileVisitResult.CONTINUE;
			}
		});
		return result;
	}

	private static void copyTree(final File from, final File to, final Set<String> skipAtRoot) throws IOException {
		final Path root = from.toPath();
		Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
				if (root.equals(dir.getParent()) && skipAtRoot.contains(dir.getFileName().toString())) {
					return FileVisitResult.SKIP_SUBTREE;
				}
				Files.createDirectories(to.toPath().resolve(root.relativize(dir).toString()));
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
				Files.copy(file, to.toPath().resolve(root.relativize(file).toString()), StandardCopyOption.REPLACE_EXISTING);
				return FileVisitResult.CONTINUE;
			}
		});
	}

	private static void deleteTree(File dir) throws IOException {
		if (!dir.exists()) {
			return;
		}
		Files.walkFileTree(dir.toPath(), new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
				Files.delete(file);
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult postVisitDirectory(Path path, IOException e) throws IOException {
				Files.delete(path);
				return FileVisitResult.CONTINUE;
			}
		});
	}

	private static String tail(File log) throws IOException {
		if (!log.isFile()) {
			return "";
		}
		List<String> lines = Arrays.asList(new String(Files.readAllBytes(log.toPath()), StandardCharsets.UTF_8).split("\n"));
		return String.join("\n", lines.subList(Math.max(0, lines.size() - MESSAGE_TAIL_LINES), lines.size()));
	}
}
