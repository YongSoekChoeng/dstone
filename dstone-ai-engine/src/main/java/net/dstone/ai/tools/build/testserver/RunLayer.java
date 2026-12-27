package net.dstone.ai.tools.build.testserver;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.dstone.ai.common.project.FrontendBuild;
import net.dstone.ai.runtime.tool.ToolOutcome;
import net.dstone.ai.tools.build.JavaCompileTool;
import net.dstone.ai.tools.build.sandbox.SandboxPaths;

/**
 * <pre>
 * 테스트 서버의 실행 층(runs/{실행ID}의 webapp, classes)을 만듭니다.
 *
 * 1. 합친 변경(overlay): 리비전 소스 가운데 바꿔야 하는 파일 + 개발 결과(dev-resources). 바꾸는 것은 셋입니다.
 *    - 원본 소스 디렉토리의 절대경로 → runs/{실행ID}/data (테스트 중 업로드·삭제가 원본 폴더에서 일어나지 않게)
 *    - 프로젝트 DB의 JDBC URL → jdbc:dstonetest:{원래 URL}, 알려진 드라이버 클래스 → 테스트 드라이버 (개발 DB를 원복하려고)
 *    - JNDI 이름(프로젝트 DB의 JNDI 이름)을 java:comp/env 없이 찾는 리터럴 → java:comp/env/… (Tomcat은 그 아래에 둠)
 *    리비전 안에서 바꿀 후보 파일은 리비전마다 한 번만 찾아 둡니다(scan-*.txt).
 * 2. classes에 리비전의 클래스·리소스를 모두 깔고, 그 위에 합친 변경을 놓습니다. 웹 쪽 파일 → webapp, 리소스·소스 폴더의 Java 밖 파일 → classes, .java → compileJava로 컴파일해 classes.
 *    바뀐 것만 두면 classpath:sqlmap/&#42;&#42;처럼 '처음 찾은 폴더 하나'만 훑는 앱이 리비전의 파일을 놓칩니다. 그래서 리비전의 클래스 폴더는 따로 읽지 않습니다.
 * 3. 삭제 목록 가운데 웹 쪽 파일은 RewriteValve 규칙(WEB-INF/rewrite.config)으로 막습니다(410).
 * 결과는 stage 폴더에 만들고, 테스트 서버가 떠 있는 층과 비교해 바뀐 것만 옮깁니다(sync).
 * </pre>
 */
public final class RunLayer {

	/** 만들 재료 */
	public static final class Spec {
		public File revDir;
		public File revSrc;
		/** 리비전의 웹 루트(Boot면 null) */
		public File webRoot;
		public File classesDir;
		public File libDir;
		/** 원본 소스 디렉토리(프로젝트 관리 값). 이 경로를 data로 바꿉니다 */
		public String originalSource;
		public File dataDir;
		/** 개발 결과 폴더(없으면 null) */
		public File overlayDir;
		/** 삭제 목록 파일(없으면 null) */
		public File deleteList;
		/** 만들 곳(webapp, classes, overlay, compile이 생김) */
		public File stageDir;
		/** 프로젝트 DB의 JDBC URL들 */
		public List<String> dbUrls = new ArrayList<String>();
		/** 프로젝트 DB의 JNDI 이름들(java:comp/env 뺀 것) */
		public List<String> jndiNames = new ArrayList<String>();
		/** 소스 폴더(리비전 소스 기준). 비우면 흔한 이름에서 찾음 */
		public List<String> sourceDirs = new ArrayList<String>();
		public int release;
		public boolean boot;
	}

	/** 만든 결과 */
	public static final class Result {
		/** 개발 결과 탓의 실패(컴파일 오류). 없으면 null */
		public String codeProblem;
		public List<String> notes = new ArrayList<String>();
		/** URL을 바꿔 넣은 프로젝트 DB URL들 */
		public Set<String> urlsFound = new LinkedHashSet<String>();
		/** 경로를 바꾼 파일 수 */
		public int pathFiles;
		/** Spring Boot 설정 파일의 datasource URL을 바꿨는가 */
		public boolean bootDatasource;
		/** 테스트 드라이버로 바꿔 넣은 원래 드라이버 클래스 이름들 */
		public Set<String> driversFound = new LinkedHashSet<String>();
	}

	private static final Set<String> SKIP = Set.of(".git", ".svn", "node_modules", ".gradle", ".idea", "target", "build", "bin", "out");

	private static final List<String> DRIVER_CLASSES = Arrays.asList("com.mysql.cj.jdbc.Driver", "com.mysql.jdbc.Driver", "org.mariadb.jdbc.Driver",
		"org.postgresql.Driver", "oracle.jdbc.OracleDriver", "oracle.jdbc.driver.OracleDriver", "net.sf.log4jdbc.sql.jdbcapi.DriverSpy", "net.sf.log4jdbc.DriverSpy");

	/** 웹 쪽 파일이 있는 흔한 폴더(리비전 소스 기준) */
	private static final String[] WEB_SOURCES = { "src/main/webapp", "WebContent", "WebRoot", "web", "webapp" };

	/** Java 밖 파일을 classes로 보내는 흔한 폴더 */
	private static final String[] RESOURCE_SOURCES = { "src/main/resources", "src/main/java", "src", "JavaSource", "resources" };

	private RunLayer() {
	}

	/** 실행 층을 stage 폴더에 만듭니다. */
	public static Result build(Spec spec, JavaCompileTool compiler) throws IOException {
		Result result = new Result();
		File overlay = new File(spec.stageDir, "overlay");
		File webapp = new File(spec.stageDir, "webapp");
		File classes = new File(spec.stageDir, "classes");
		for (File dir : new File[] { overlay, webapp, classes }) {
			deleteTree(dir.toPath());
			Files.createDirectories(dir.toPath());
		}
		Transformer transformer = new Transformer(spec);

		// 1) 리비전에서 바꿔야 하는 파일
		for (String rel : candidates(spec, transformer)) {
			File file = new File(spec.revSrc, rel);
			String raw = new String(Files.readAllBytes(file.toPath()), StandardCharsets.ISO_8859_1);
			String changed = transformer.apply(rel, raw, result);
			if (!changed.equals(raw)) {
				write(new File(overlay, rel), changed);
			}
		}
		// 2) 개발 결과(바꾸기도 함께)
		Set<String> devFiles = new LinkedHashSet<String>();
		if (spec.overlayDir != null && spec.overlayDir.isDirectory()) {
			devFiles.addAll(listFiles(spec.overlayDir));
			for (String rel : devFiles) {
				File from = new File(spec.overlayDir, rel);
				File to = new File(overlay, rel);
				if (isText(rel)) {
					String raw = new String(Files.readAllBytes(from.toPath()), StandardCharsets.ISO_8859_1);
					write(to, transformer.apply(rel, raw, result));
				} else {
					Files.createDirectories(to.getParentFile().toPath());
					Files.copy(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
				}
			}
		}
		Set<String> deleted = readDeleteList(spec.deleteList);
		FrontendBuild.Settings front = FrontendBuild.settingsOf(spec.revDir);

		// 3) 자리에 놓기. 리비전의 클래스·리소스를 먼저 깔고 바뀐 것으로 덮는다
		if (spec.webRoot != null) {
			copyIfDirectory(new File(spec.webRoot, "WEB-INF/classes"), classes);
		}
		copyIfDirectory(spec.classesDir, classes);
		// 빌드가 다른 폴더(conf 등)의 설정을 classpath에 담는 프로젝트는 소스 후보를 바꿔도 앱이 원본을 읽는다. 깔아 둔 사본도 바꾼다
		rewriteInPlace(classes, transformer, result);
		String webSource = webSourceOf(spec);
		List<String> resourceSources = resourceSourcesOf(spec);
		boolean hasJava = false;
		List<String> ignored = new ArrayList<String>();
		// 개발 결과 가운데 서버에 놓은 파일 수(안내용). 서버가 원래 리비전 코드로 돈다고 오해하지 않게 알립니다
		int devJava = 0;
		int devResources = 0;
		int devWeb = 0;
		for (String rel : listFiles(overlay)) {
			if (deleted.contains(rel) || (front != null && rel.startsWith(front.dir + "/"))) {
				continue;
			}
			boolean dev = devFiles.contains(rel);
			if (rel.endsWith(".java")) {
				hasJava = true;
				if (dev) {
					devJava++;
				}
				continue;
			}
			File from = new File(overlay, rel);
			if (webSource != null && rel.startsWith(webSource + "/")) {
				copy(from, new File(webapp, rel.substring(webSource.length() + 1)));
				if (dev) {
					devWeb++;
				}
				continue;
			}
			String resourceRoot = prefixOf(rel, resourceSources);
			if (resourceRoot != null) {
				copy(from, new File(classes, rel.substring(resourceRoot.length() + 1)));
				if (dev) {
					devResources++;
				}
				continue;
			}
			ignored.add(rel);
		}
		if (!ignored.isEmpty()) {
			result.notes.add("테스트 서버에 놓을 자리를 모르는 파일은 반영하지 않았습니다(빌드 설정이면 다시 [Build]가 필요): "
				+ String.join(", ", ignored.subList(0, Math.min(10, ignored.size()))) + (ignored.size() > 10 ? " 외 " + (ignored.size() - 10) + "개" : ""));
		}
		if (hasJava) {
			File compileOut = new File(spec.stageDir, "compile");
			List<String> classesDirs = new ArrayList<String>();
			classesDirs.add(spec.classesDir.getAbsolutePath());
			List<String> libs = new ArrayList<String>();
			if (spec.libDir != null && spec.libDir.isDirectory()) {
				libs.add(spec.libDir.getAbsolutePath());
			}
			ToolOutcome outcome = compiler.compileJava(spec.revSrc.getAbsolutePath(), overlay.getAbsolutePath(), compileOut.getAbsolutePath(),
				spec.deleteList == null ? null : spec.deleteList.getAbsolutePath(), spec.sourceDirs.isEmpty() ? null : spec.sourceDirs, classesDirs, libs,
				spec.release > 0 ? Integer.valueOf(spec.release) : null, null);
			if (!Boolean.TRUE.equals(outcome.success())) {
				result.codeProblem = outcome.message();
				return result;
			}
			File compiled = new File(compileOut, "classes");
			if (compiled.isDirectory()) {
				copyTree(compiled.toPath(), classes.toPath());
			}
		}
		String applied = appliedNote(devJava, devResources, devWeb);
		if (applied != null) {
			result.notes.add(applied);
		}
		if (front != null) {
			buildFront(spec, front, deleted, webapp, classes, result);
			if (result.codeProblem != null) {
				return result;
			}
		}
		// 4) 삭제 목록(웹 쪽 파일은 410으로 막고, 나머지는 알린다)
		List<String> rules = new ArrayList<String>();
		List<String> notHidden = new ArrayList<String>();
		for (String rel : deleted) {
			if (webSource != null && rel.startsWith(webSource + "/") && !rel.startsWith(webSource + "/WEB-INF/")) {
				rules.add("RewriteRule ^/" + rel.substring(webSource.length() + 1).replaceAll("([.\\[\\]{}()*+?^$|\\\\])", "\\\\$1") + "$ - [G]");
			} else if (!rel.endsWith(".java")) {
				notHidden.add(rel);
			}
		}
		if (!rules.isEmpty() && !spec.boot) {
			write(new File(webapp, "WEB-INF/rewrite.config"), new String((String.join("\n", rules) + "\n").getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1));
		}
		if (!notHidden.isEmpty()) {
			result.notes.add("삭제 목록 가운데 테스트 서버에서 감출 수 없어 리비전의 것이 그대로 남은 파일: " + String.join(", ", notHidden));
		}
		if (!deleted.isEmpty()) {
			result.notes.add("삭제 목록의 Java 클래스는 리비전의 클래스 파일이 남아 있습니다(사용처는 컴파일 확인이 잡음).");
		}
		return result;
	}

	/**
	 * <pre>
	 * stage에 만든 층을 떠 있는 층(live)으로 옮깁니다. 바뀐 파일만 복사하고, 없어진 파일은 지웁니다.
	 * 돌려주는 값: 바뀐 파일의 live 기준 상대경로들
	 * </pre>
	 */
	public static List<String> sync(File stage, File live) throws IOException {
		List<String> changed = new ArrayList<String>();
		Files.createDirectories(live.toPath());
		Set<String> stageFiles = new LinkedHashSet<String>(listFiles(stage));
		for (String rel : stageFiles) {
			File from = new File(stage, rel);
			File to = new File(live, rel);
			if (!to.isFile() || to.length() != from.length() || !Arrays.equals(digest(from), digest(to))) {
				copy(from, to);
				changed.add(rel);
			}
		}
		for (String rel : listFiles(live)) {
			if (!stageFiles.contains(rel)) {
				Files.deleteIfExists(new File(live, rel).toPath());
				changed.add(rel);
			}
		}
		return changed;
	}

	/* ---------------------------------------------------------------- 바꾸기 */

	/** 폴더의 글 파일에 바꾸기 규칙을 적용해 그 자리에 다시 씁니다. */
	private static void rewriteInPlace(File root, Transformer transformer, Result result) throws IOException {
		for (String rel : listFiles(root)) {
			File file = new File(root, rel);
			if (!isText(rel) || file.length() > 5L * 1024 * 1024) {
				continue;
			}
			String raw = new String(Files.readAllBytes(file.toPath()), StandardCharsets.ISO_8859_1);
			String changed = transformer.apply(rel, raw, result);
			if (!changed.equals(raw)) {
				write(file, changed);
			}
		}
	}

	/** 파일 하나의 글을 바꾸는 규칙들 */
	static final class Transformer {
		private final SandboxPaths paths;
		private final List<Pattern> urlPatterns = new ArrayList<Pattern>();
		private final List<String> urls = new ArrayList<String>();
		private final List<String> cores = new ArrayList<String>();
		private final List<String> jndiNames;
		private final List<String> needles = new ArrayList<String>();

		Transformer(Spec spec) {
			this.paths = spec.originalSource == null || spec.originalSource.isBlank() ? null : new SandboxPaths(spec.originalSource, spec.dataDir.getAbsolutePath());
			if (this.paths != null) {
				this.needles.addAll(this.paths.needles());
			}
			for (String url : spec.dbUrls) {
				String core = coreOf(url);
				if (core == null) {
					continue;
				}
				this.urls.add(url);
				this.urlPatterns.add(Pattern.compile("(?<!dstonetest:)jdbc:((?:log4jdbc:)?" + Pattern.quote(core) + ")(?![A-Za-z0-9_])"));
				this.needles.add(core);
				this.cores.add(core);
			}
			if (!this.cores.isEmpty()) {
				// 주소가 변수(${DB_HOST:…})로 쓰인 파일은 위 핵심 문자열이 없으므로 "jdbc:"로도 찾습니다.
				this.needles.add("jdbc:");
			}
			this.jndiNames = spec.jndiNames;
			this.needles.addAll(spec.jndiNames);
			this.needles.addAll(DRIVER_CLASSES);
		}

		List<String> needles() {
			return this.needles;
		}

		/** raw는 ISO-8859-1로 읽은 바이트 그대로의 글입니다. */
		String apply(String rel, String raw, Result result) {
			String text = raw;
			if (this.paths != null) {
				String shifted = this.paths.shiftRaw(text);
				if (!shifted.equals(text)) {
					result.pathFiles++;
					text = shifted;
				}
			}
			boolean urlChanged = false;
			for (int i = 0; i < this.urlPatterns.size(); i++) {
				Matcher m = this.urlPatterns.get(i).matcher(text);
				if (m.find()) {
					text = m.replaceAll(Matcher.quoteReplacement(TestDriverJar.URL_PREFIX) + "jdbc:$1");
					result.urlsFound.add(this.urls.get(i));
					urlChanged = true;
				}
			}
			String resolved = this.applyResolved(text, result);
			if (!resolved.equals(text)) {
				text = resolved;
				urlChanged = true;
			}
			String lower = rel.toLowerCase(Locale.ROOT);
			if (urlChanged && (lower.matches(".*/application[^/]*\\.(yml|yaml|properties)$") || lower.matches("application[^/]*\\.(yml|yaml|properties)$"))) {
				result.bootDatasource = true;
			}
			boolean java = lower.endsWith(".java");
			for (String driver : DRIVER_CLASSES) {
				String quoted = Pattern.quote(driver);
				String replaced = java ? text.replaceAll("\"" + quoted + "\"", Matcher.quoteReplacement("\"" + TestDriverJar.DRIVER_CLASS + "\""))
					: text.replaceAll("(?<![A-Za-z0-9_.])" + quoted + "(?![A-Za-z0-9_.])", Matcher.quoteReplacement(TestDriverJar.DRIVER_CLASS));
				if (!replaced.equals(text)) {
					result.driversFound.add(driver);
					text = replaced;
				}
			}
			boolean descriptor = lower.endsWith("web.xml") || lower.endsWith("context.xml");
			if (!descriptor) {
				for (String name : this.jndiNames) {
					text = text.replaceAll("([\"'>])" + Pattern.quote(name) + "([\"'<])", "$1" + Matcher.quoteReplacement("java:comp/env/" + name) + "$2");
				}
			}
			return text;
		}

		/**
		 * <pre>
		 * 등록한 URL과 글자가 달라도 같은 DB인 주소를 바꿉니다.
		 *    - ${DB_HOST:127.0.0.1}처럼 변수로 쓴 주소: 기본값을 넣어 보고 맞춥니다. 기본값 없는 변수는 알 수 없어 그대로 둡니다.
		 *    - localhost, 127.0.0.1, [::1]은 같은 주소로 봅니다.
		 * 바꾼 주소의 DB 부분은 등록한 URL의 것을 써서, 테스트 서버가 허용한 곳으로만 접속하게 합니다.
		 * </pre>
		 */
		private String applyResolved(String text, Result result) {
			Matcher m = APP_URL.matcher(text);
			StringBuilder out = new StringBuilder();
			while (m.find()) {
				String url = resolveDefaults(m.group());
				String core = coreOf(url);
				int found = -1;
				for (int i = 0; core != null && i < this.cores.size(); i++) {
					if (sameLoopback(this.cores.get(i)).equals(sameLoopback(core))) {
						found = i;
						break;
					}
				}
				String replacement = m.group();
				if (found >= 0) {
					String head = url.startsWith("jdbc:log4jdbc:") ? "jdbc:log4jdbc:" : "jdbc:";
					replacement = TestDriverJar.URL_PREFIX + head + this.cores.get(found) + url.substring(head.length() + core.length());
					result.urlsFound.add(this.urls.get(found));
				}
				m.appendReplacement(out, Matcher.quoteReplacement(replacement));
			}
			m.appendTail(out);
			return out.toString();
		}
	}

	/** 설정에 적힌 JDBC 주소 하나. ${…} 자리표시(한 번 겹친 것까지)를 포함해 읽습니다. */
	private static final Pattern APP_URL = Pattern.compile("(?<!dstonetest:)jdbc:(?:[^\\s\"'<>${}]|\\$\\{(?:[^{}]|\\{[^{}]*\\})*\\})+");

	private static final Pattern DEFAULTED = Pattern.compile("\\$\\{[^{}:$]+:([^{}$]*)\\}");

	/** ${이름:기본값}을 기본값으로 바꿉니다. 겹쳐 쓴 것은 안쪽부터 풉니다. */
	static String resolveDefaults(String text) {
		String current = text;
		while (true) {
			String next = DEFAULTED.matcher(current).replaceAll("$1");
			if (next.equals(current)) {
				return current;
			}
			current = next;
		}
	}

	private static String sameLoopback(String core) {
		return core.replaceFirst("(//|@)(?:127\\.0\\.0\\.1|\\[::1\\])(?=[:/]|$)", "$1localhost");
	}

	/** JDBC URL에서 "jdbc:"와 뒤의 옵션(?·;)을 뗀 핵심 부분입니다. 예: mysql://localhost:3306/app */
	static String coreOf(String url) {
		if (url == null || !url.startsWith("jdbc:")) {
			return null;
		}
		String core = url.substring(5);
		if (core.startsWith("log4jdbc:")) {
			core = core.substring(9);
		}
		int cut = core.length();
		for (char c : new char[] { '?', ';' }) {
			int at = core.indexOf(c);
			if (at > 0 && at < cut) {
				cut = at;
			}
		}
		return core.substring(0, cut);
	}

	/** 리비전에서 바꿀 후보 파일(리비전 소스 기준 상대경로). 리비전마다 한 번만 찾아 둡니다. */
	private static List<String> candidates(Spec spec, Transformer transformer) throws IOException {
		String key = String.join("\n", transformer.needles());
		File cache = new File(spec.revDir, "scan-" + hex(sha(key.getBytes(StandardCharsets.UTF_8))).substring(0, 12) + ".txt");
		if (cache.isFile()) {
			List<String> lines = Files.readAllLines(cache.toPath(), StandardCharsets.UTF_8);
			List<String> result = new ArrayList<String>();
			for (String line : lines) {
				if (!line.isBlank()) {
					result.add(line);
				}
			}
			return result;
		}
		List<String> raws = new ArrayList<String>();
		for (String needle : transformer.needles()) {
			raws.add(new String(needle.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1));
		}
		List<String> result = new ArrayList<String>();
		for (String rel : listSource(spec.revSrc)) {
			if (!isText(rel)) {
				continue;
			}
			File file = new File(spec.revSrc, rel);
			if (file.length() > 5L * 1024 * 1024) {
				continue;
			}
			String raw = new String(Files.readAllBytes(file.toPath()), StandardCharsets.ISO_8859_1);
			for (String needle : raws) {
				if (raw.contains(needle) || (needle.length() > 2 && needle.matches("^[A-Za-z]:.*") && raw.toLowerCase(Locale.ROOT).contains(needle.toLowerCase(Locale.ROOT)))) {
					result.add(rel);
					break;
				}
			}
		}
		Files.writeString(cache.toPath(), String.join("\n", result) + "\n", StandardCharsets.UTF_8);
		return result;
	}

	/** 웹 쪽 파일이 있는 폴더(리비전 소스 기준). 리비전의 웹 루트가 소스 안이면 그것, 아니면 흔한 이름. 없으면 null */
	static String webSourceOf(Spec spec) {
		if (spec.boot) {
			return null;
		}
		if (spec.webRoot != null) {
			String rel = relativeOrNull(spec.revSrc, spec.webRoot);
			if (rel != null && !rel.startsWith("target/") && !rel.startsWith("build/") && !rel.startsWith("dist/")) {
				return rel;
			}
		}
		for (String candidate : WEB_SOURCES) {
			if (new File(spec.revSrc, candidate).isDirectory()) {
				return candidate;
			}
		}
		return null;
	}

	private static List<String> resourceSourcesOf(Spec spec) {
		List<String> result = new ArrayList<String>();
		for (String dir : spec.sourceDirs) {
			result.add(dir.replace('\\', '/').replaceAll("/+$", ""));
		}
		for (String candidate : RESOURCE_SOURCES) {
			if (new File(spec.revSrc, candidate).isDirectory() && !result.contains(candidate)) {
				result.add(candidate);
			}
		}
		// 긴 것부터(src/main/resources가 src보다 먼저)
		result.sort(new java.util.Comparator<String>() {
			@Override
			public int compare(String a, String b) {
				return b.length() - a.length();
			}
		});
		return result;
	}

	private static String prefixOf(String rel, List<String> prefixes) {
		for (String prefix : prefixes) {
			if (rel.startsWith(prefix + "/")) {
				return prefix;
			}
		}
		return null;
	}

	private static Set<String> readDeleteList(File file) throws IOException {
		Set<String> result = new LinkedHashSet<String>();
		if (file != null && file.isFile()) {
			for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
				String rel = line.trim().replace('\\', '/');
				while (rel.startsWith("/")) {
					rel = rel.substring(1);
				}
				if (!rel.isEmpty() && !rel.startsWith("#") && !rel.contains("..")) {
					result.add(rel);
				}
			}
		}
		return result;
	}

	static boolean isText(String rel) {
		int dot = rel.lastIndexOf('.');
		return dot >= 0 && SandboxPaths.TEXT_EXTENSIONS.contains(rel.substring(dot + 1).toLowerCase(Locale.ROOT));
	}

	/* ---------------------------------------------------------------- 파일 도우미 */

	/** 폴더 아래 모든 파일의 상대경로들(형상관리 폴더만 제외) */
	static List<String> listFiles(File root) throws IOException {
		return list(root, false);
	}

	/** 소스 폴더 아래 파일의 상대경로들(루트의 빌드 결과 폴더와 형상관리 폴더 제외) */
	static List<String> listSource(File root) throws IOException {
		return list(root, true);
	}

	private static List<String> list(final File root, final boolean skipBuildOutputs) throws IOException {
		final List<String> result = new ArrayList<String>();
		if (!root.isDirectory()) {
			return result;
		}
		final Path base = root.toPath();
		Files.walkFileTree(base, new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
				String name = dir.getFileName() == null ? "" : dir.getFileName().toString();
				return skipBuildOutputs && !dir.equals(base) && SKIP.contains(name) && base.relativize(dir).getNameCount() == 1 ? FileVisitResult.SKIP_SUBTREE
					: (name.equals(".git") || name.equals(".svn")) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
				result.add(base.relativize(file).toString().replace('\\', '/'));
				return FileVisitResult.CONTINUE;
			}
		});
		return result;
	}

	private static void write(File file, String raw) throws IOException {
		Files.createDirectories(file.getParentFile().toPath());
		Files.write(file.toPath(), raw.getBytes(StandardCharsets.ISO_8859_1));
	}

	private static void copy(File from, File to) throws IOException {
		Files.createDirectories(to.getParentFile().toPath());
		Files.copy(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
	}

	private static void copyIfDirectory(File from, File to) throws IOException {
		if (from != null && from.isDirectory()) {
			copyTree(from.toPath(), to.toPath());
		}
	}

	public static void copyTree(final Path from, final Path to) throws IOException {
		Files.walkFileTree(from, new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
				Files.createDirectories(to.resolve(from.relativize(dir).toString()));
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
				Files.copy(file, to.resolve(from.relativize(file).toString()), StandardCopyOption.REPLACE_EXISTING);
				return FileVisitResult.CONTINUE;
			}
		});
	}

	public static void deleteTree(Path root) throws IOException {
		if (!Files.exists(root)) {
			return;
		}
		if (!Files.isDirectory(root)) {
			Files.delete(root);
			return;
		}
		Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
				Files.delete(file);
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException {
				Files.delete(dir);
				return FileVisitResult.CONTINUE;
			}
		});
	}

	/** 지우되 실패해도 넘어갑니다(파일이든 폴더든). */
	public static void deleteTreeQuietly(File file) {
		try {
			if (file != null) {
				deleteTree(file.toPath());
			}
		} catch (IOException e) {
			// 남아도 다음에 다시 지운다
		}
	}

	private static String relativeOrNull(File base, File file) {
		Path b = base.toPath().toAbsolutePath().normalize();
		Path f = file.toPath().toAbsolutePath().normalize();
		return f.startsWith(b) ? b.relativize(f).toString().replace('\\', '/') : null;
	}

	private static byte[] digest(File file) throws IOException {
		return sha(Files.readAllBytes(file.toPath()));
	}

	private static byte[] sha(byte[] bytes) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(bytes);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	private static String hex(byte[] bytes) {
		StringBuilder out = new StringBuilder();
		for (byte b : bytes) {
			out.append(String.format("%02x", Integer.valueOf(b & 0xff)));
		}
		return out.toString();
	}

	/**
	 * <pre>
	 * 개발 결과를 서버에 얹었다는 안내입니다. 얹은 것이 없으면 null입니다.
	 * 안내에 리비전만 있고 이 말이 없자, 검증 Agent가 "서버가 원래 리비전 코드로 돈다"고 판단한 일이 있었습니다(2026-12-27).
	 * </pre>
	 */
	static String appliedNote(int java, int resources, int web) {
		if (java + resources + web == 0) {
			return null;
		}
		List<String> parts = new ArrayList<String>();
		if (java > 0) {
			parts.add("Java 소스 " + java + "개를 컴파일해 덮음");
		}
		if (resources > 0) {
			parts.add("설정·SQL 등 리소스 " + resources + "개");
		}
		if (web > 0) {
			parts.add("웹 파일 " + web + "개");
		}
		return "개발 결과를 리비전 위에 덮어 띄웠습니다(" + String.join(", ", parts)
			+ "). 서버는 개발 결과 코드로 돕니다. 소스를 읽을 때는 개발 결과 폴더의 파일이 리비전의 같은 파일보다 우선입니다.";
	}

	/** 결과 맵(테스트용) */
	static Map<String, Object> describe(Result result) {
		Map<String, Object> map = new LinkedHashMap<String, Object>();
		map.put("codeProblem", result.codeProblem);
		map.put("urlsFound", result.urlsFound);
		map.put("pathFiles", Integer.valueOf(result.pathFiles));
		map.put("notes", result.notes);
		return map;
	}


	/** 화면 파일을 바꿨으면 빌드해 얹습니다. Boot는 classes/static, WAR는 웹 루트입니다. */
	private static void buildFront(Spec spec, FrontendBuild.Settings front, Set<String> deleted, File webapp, File classes, Result result) throws IOException {
		FrontendBuild.Outcome outcome;
		try {
			// 개발 결과를 그대로 빌드한다(1)에서 바꾼 사본이 아니라). 갱신한 잠금 파일도 개발 결과에 남는다
			outcome = FrontendBuild.buildOverlay(spec.revSrc, front, spec.overlayDir, deleted, new File(spec.stageDir, "front"), 600L);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("화면 빌드가 중단되었습니다.", e);
		}
		if (FrontendBuild.FAILED.equals(outcome.status)) {
			result.codeProblem = outcome.message;
		} else if (FrontendBuild.UNCHECKED.equals(outcome.status)) {
			result.notes.add(outcome.message + " 테스트 서버의 화면은 예전 것입니다.");
		} else if (FrontendBuild.OK.equals(outcome.status)) {
			copyTree(outcome.outputDir.toPath(), (spec.boot ? new File(classes, "static") : webapp).toPath());
			result.notes.add("바뀐 화면을 빌드해 올렸습니다.");
		}
	}
}
