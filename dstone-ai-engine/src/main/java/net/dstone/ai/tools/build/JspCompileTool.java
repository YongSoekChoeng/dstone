package net.dstone.ai.tools.build;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;
import net.dstone.ai.runtime.tool.ToolOutcome;
import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * 바뀐 JSP 파일만 서블릿으로 바꿔 컴파일해 보는 범용 Tool입니다(compileJsp).
 *
 * compileJava는 JSP를 보지 않습니다. 그래서 스크립틀릿에서 선언하지 않은 변수를 쓰거나 태그를 잘못 닫아도 "컴파일 통과"로 나오고,
 * 사람이 화면을 열어야 JasperException을 만나게 됩니다. 이 Tool이 그 빈틈을 메웁니다.
 *
 * 어떻게 확인하는가
 *   1) 원본의 웹 루트에서 JSP·태그·TLD·web.xml 같은 글자 파일만 작업 폴더로 복사하고, 그 위에 변경 폴더의 파일을 덮습니다.
 *      (그림·스크립트·jar는 복사하지 않아 시스템이 커도 오래 걸리지 않습니다. 삭제 목록의 파일은 뺍니다.)
 *   2) 서버가 제공하는 jar 폴더(프로젝트 관리의 "서버 제공 jar 폴더"가 build-layout.properties에 담긴 것, 또는 libs로 준 것)에서
 *      Tomcat의 Jasper(JspC)를 찾아, 바뀐 .jsp만 서블릿으로 바꾸고 컴파일합니다. 서버에 올리지 않고, 파일도 원본에 쓰지 않습니다.
 *   3) 오류는 Jasper가 알려 주는 그대로 JSP 파일과 줄 번호로 돌려줍니다.
 *
 * 한계
 *   - 바뀐 .jsp만 컴파일합니다. 그 JSP가 include하는 조각(.jspf)이나 태그 파일이 바뀐 경우, 그것을 쓰는 JSP는 따로 확인하지 않습니다.
 *   - EL, JSTL 같은 실행할 때 값이 정해지는 오류와 JavaScript 오류는 알 수 없습니다(화면을 열어야 압니다).
 *   - 스크립틀릿이 부르는 앱 클래스가 필요하므로 원본의 클래스와 jar를 참조합니다. 바뀐 Java도 함께 보려면 compileJava의 결과 클래스 폴더를 classesDirs로 줍니다.
 *   - Jasper가 든 jar를 찾지 못하면 확인하지 못했다고 실패로 답합니다(통과로 답하지 않습니다).
 * </pre>
 */
@AiTool
public class JspCompileTool extends BaseObject {

	/** 웹 루트를 찾을 때 보는 폴더(원본 루트 기준) */
	private static final String[] WEB_ROOT_CANDIDATES = { "src/main/webapp", "WebContent", "WebRoot", "webapp", "web" };
	/** 작업 폴더로 복사하는 글자 파일 */
	private static final Set<String> TEXT_EXTENSIONS = Set.of("jsp", "jspf", "jspx", "tag", "tagx", "tld", "xml", "properties");
	/** 복사하지 않는 폴더 */
	private static final Set<String> SKIP_DIRS = Set.of(".git", ".svn", "node_modules", ".idea", ".settings");
	/** 결과에 보여 줄 오류 줄 수 */
	private static final int MAX_ERROR_LINES = 60;
	/** JspC는 정적 상태를 쓰므로 한 번에 하나만 돌린다 */
	private static final Object LOCK = new Object();

	@ReplaySafe(read = { "sourceRoot", "overlayDir", "deleteList", "webRoot", "classesDirs", "libs" }, write = { "outputDir" })
	@Tool(description = "바뀐 JSP 파일만 서블릿으로 바꿔 컴파일해 본다(서버에 올리지 않는다). 스크립틀릿의 선언하지 않은 변수, 잘못 닫은 태그, 없는 클래스 같은 JSP 컴파일 오류를 JSP 파일과 줄 번호로 알려 준다. "
		+ "overlayDir에는 원본 루트 기준 같은 경로로 바뀐 파일이 있다. 원본은 읽기만 하고 작업 결과는 outputDir에 둔다. "
		+ "Tomcat의 Jasper가 든 jar는 프로젝트 관리의 '서버 제공 jar 폴더'(build-layout.properties)나 libs에서 찾는다. 실행할 때 정해지는 EL·JavaScript 오류는 알 수 없다.")
	public ToolOutcome compileJsp(
			@ToolParam(description = "원본 소스 루트의 절대경로") String sourceRoot,
			@ToolParam(description = "바뀐 파일·새 파일이 원본 루트 기준 같은 경로로 들어 있는 폴더의 절대경로") String overlayDir,
			@ToolParam(description = "작업 결과를 둘 폴더의 절대경로(원본 밖)") String outputDir,
			@ToolParam(required = false, description = "삭제 목록 파일의 절대경로. 원본 루트 기준 상대경로가 한 줄에 하나") String deleteList,
			@ToolParam(required = false, description = "웹 루트(WEB-INF가 있는 폴더). 원본 루트 기준 상대경로 또는 절대경로. 비우면 src/main/webapp, WebContent 등에서 찾는다") String webRoot,
			@ToolParam(required = false, description = "앱 클래스 폴더들. 찾은 것에 더한다(바뀐 Java의 컴파일 결과 classes 폴더 등)") List<String> classesDirs,
			@ToolParam(required = false, description = "jar 파일이나 jar가 든 폴더들(서버의 lib 폴더 포함). 찾은 것에 더한다") List<String> libs,
			@ToolParam(required = false, description = "Java 버전(예: 8, 17). 비우면 8") Integer release) {
		try {
			synchronized (LOCK) {
				return this.compile(sourceRoot, overlayDir, outputDir, deleteList, webRoot, classesDirs, libs, release);
			}
		} catch (Exception e) {
			return ToolOutcome.fail("JSP 컴파일 확인 중 오류가 났습니다(" + e.getClass().getSimpleName() + "): " + e.getMessage());
		}
	}

	private ToolOutcome compile(String sourceRootText, String overlayText, String outputText, String deleteListText, String webRootText,
			List<String> classesDirsArg, List<String> libsArg, Integer releaseArg) throws IOException {
		if (JavaCompileTool.isBlank(sourceRootText) || JavaCompileTool.isBlank(overlayText) || JavaCompileTool.isBlank(outputText)) {
			return ToolOutcome.fail("sourceRoot, overlayDir, outputDir는 꼭 있어야 합니다.");
		}
		File root = new File(sourceRootText.trim());
		File overlay = new File(overlayText.trim());
		File output = new File(outputText.trim());
		if (!root.isDirectory()) {
			return ToolOutcome.fail("원본 폴더가 없습니다: " + root);
		}
		if (!overlay.isDirectory()) {
			return ToolOutcome.fail("변경 폴더가 없습니다: " + overlay);
		}

		// 1) 바뀐 JSP가 하나도 없으면 웹 루트나 서버 jar를 찾지 않고 바로 통과한다(웹 프로젝트가 아니어도 이 step이 막히지 않게)
		Set<String> deleted = JavaCompileTool.readDeleteList(deleteListText);
		List<File> changedFiles = new ArrayList<File>();
		listFiles(overlay, changedFiles);
		boolean anyJsp = false;
		for (File file : changedFiles) {
			String lower = file.getName().toLowerCase(Locale.ROOT);
			if ((lower.endsWith(".jsp") || lower.endsWith(".jspx")) && !deleted.contains(JavaCompileTool.relative(overlay, file))) {
				anyJsp = true;
				break;
			}
		}
		if (!anyJsp) {
			return ToolOutcome.pass("컴파일할 JSP가 없습니다(변경 폴더에 바뀐 .jsp가 없음).");
		}

		// 2) 웹 루트와, 컴파일할 JSP(변경 폴더에서 바뀐 .jsp, .jspx)를 정한다
		File web = this.findWebRoot(root, webRootText);
		if (web == null) {
			return ToolOutcome.fail("웹 루트(WEB-INF가 있는 폴더)를 찾지 못했습니다. webRoot로 주십시오: " + root);
		}
		String webPrefix = JavaCompileTool.relative(root, web);
		List<String> targets = new ArrayList<String>(); // 웹 루트 기준 주소(/WEB-INF/views/a.jsp)
		boolean fragmentChanged = false;
		for (File file : changedFiles) {
			String rel = JavaCompileTool.relative(overlay, file);
			String lower = rel.toLowerCase(Locale.ROOT);
			if (deleted.contains(rel) || !(lower.startsWith(webPrefix.toLowerCase(Locale.ROOT) + "/"))) {
				continue;
			}
			String uri = "/" + rel.substring(webPrefix.length() + 1);
			if (lower.endsWith(".jsp") || lower.endsWith(".jspx")) {
				targets.add(uri);
			} else if (lower.endsWith(".jspf") || lower.endsWith(".tag") || lower.endsWith(".tagx")) {
				fragmentChanged = true;
			}
		}
		if (targets.isEmpty()) {
			return ToolOutcome.pass("컴파일할 JSP가 없습니다(변경 폴더의 웹 루트 '" + webPrefix + "'에 바뀐 .jsp가 없음)"
				+ (fragmentChanged ? ". 바뀐 .jspf나 태그 파일을 쓰는 JSP는 따로 확인하지 않았습니다." : "."));
		}

		// 3) 앱 클래스와 jar, 서버 jar를 모은다
		JavaCompileTool.Layout layout = new JavaCompileTool.Layout();
		new JavaCompileTool().detect(root, layout);
		List<String> notes = new ArrayList<String>();
		if (!layout.missingServerLibs.isEmpty()) {
			notes.add("프로젝트 관리의 '서버 제공 jar 폴더' 가운데 이 서버에 없는 곳: " + layout.missingServerLibs);
		}
		Set<File> jars = new LinkedHashSet<File>(layout.jars);
		List<File> classes = new ArrayList<File>(layout.classesDirs);
		File webClasses = new File(web, "WEB-INF/classes");
		if (webClasses.isDirectory() && !classes.contains(webClasses)) {
			classes.add(webClasses);
		}
		JavaCompileTool.addJars(new File(web, "WEB-INF/lib"), jars);
		if (classesDirsArg != null) {
			for (String dir : classesDirsArg) {
				File file = JavaCompileTool.resolve(root, dir);
				if (file.isDirectory() && !classes.contains(file)) {
					classes.add(file);
				}
			}
		}
		if (libsArg != null) {
			for (String lib : libsArg) {
				JavaCompileTool.addJars(JavaCompileTool.resolve(root, lib), jars);
			}
		}
		boolean hasJasper = false;
		for (File jar : jars) {
			if (jar.getName().toLowerCase(Locale.ROOT).startsWith("jasper") && !jar.getName().toLowerCase(Locale.ROOT).startsWith("jasper-el")) {
				hasJasper = true;
				break;
			}
		}
		if (!hasJasper) {
			return ToolOutcome.fail("Jasper(jasper.jar)를 찾지 못해 JSP를 확인하지 못했습니다. 프로젝트 관리의 '서버 제공 jar 폴더'에 Tomcat의 lib 폴더를 적거나 libs로 주십시오"
				+ (notes.isEmpty() ? "." : ". " + String.join(" ", notes)));
		}

		// 4) 작업 폴더에 글자 파일만 모아 원본 위에 변경 파일을 덮는다
		File work = new File(output, "jsp-check");
		JavaCompileTool.deleteRecursively(work.toPath());
		File merged = new File(work, "webroot");
		File generated = new File(work, "generated");
		Files.createDirectories(merged.toPath());
		Files.createDirectories(generated.toPath());
		copyTextFiles(web, merged);
		for (File file : changedFiles) {
			String rel = JavaCompileTool.relative(overlay, file);
			if (deleted.contains(rel) || !rel.toLowerCase(Locale.ROOT).startsWith(webPrefix.toLowerCase(Locale.ROOT) + "/")) {
				continue;
			}
			File target = new File(merged, rel.substring(webPrefix.length() + 1));
			target.getParentFile().mkdirs();
			Files.copy(file.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
		}
		for (String rel : deleted) {
			if (rel.toLowerCase(Locale.ROOT).startsWith(webPrefix.toLowerCase(Locale.ROOT) + "/")) {
				Files.deleteIfExists(new File(merged, rel.substring(webPrefix.length() + 1)).toPath());
			}
		}

		// 5) Jasper(JspC)를 서버 jar만 보는 따로 만든 클래스로더에서 돌린다(엔진의 라이브러리와 섞이지 않게)
		List<String> classpath = new ArrayList<String>();
		for (File dir : classes) {
			classpath.add(dir.getAbsolutePath());
		}
		for (File jar : jars) {
			classpath.add(jar.getAbsolutePath());
		}
		String version = String.valueOf(releaseArg != null && releaseArg.intValue() > 0 ? releaseArg.intValue() : 8);
		if ("8".equals(version)) {
			version = "1.8";
		}
		String error = this.runJasper(classpath, merged, generated, targets, version);
		if (error == null) {
			return ToolOutcome.pass("JSP 컴파일 통과: " + targets.size() + "개(" + shortList(targets) + ")"
				+ (fragmentChanged ? ". 바뀐 .jspf나 태그 파일을 쓰는 JSP는 따로 확인하지 않았습니다" : "")
				+ (notes.isEmpty() ? "" : "\n" + String.join("\n", notes)));
		}
		return ToolOutcome.fail("JSP 컴파일 오류(웹 루트 '" + webPrefix + "' 기준 주소):\n" + error
			+ (notes.isEmpty() ? "" : "\n" + String.join("\n", notes)));
	}

	/** JspC를 돌려 오류 글을 돌려준다. 오류가 없으면 null */
	private String runJasper(List<String> classpath, File webRoot, File generated, List<String> targets, String version) throws IOException {
		List<URL> urls = new ArrayList<URL>();
		for (String entry : classpath) {
			File file = new File(entry);
			urls.add(file.isDirectory() ? new URL(file.toURI().toURL().toString().replaceAll("/*$", "/")) : file.toURI().toURL());
		}
		ClassLoader previous = Thread.currentThread().getContextClassLoader();
		URLClassLoader loader = new JasperClassLoader(urls.toArray(new URL[0]), JspCompileTool.class.getClassLoader());
		try {
			Thread.currentThread().setContextClassLoader(loader);
			Class<?> jspcClass;
			try {
				jspcClass = loader.loadClass("org.apache.jasper.JspC");
			} catch (ClassNotFoundException e) {
				return "서버 jar에서 org.apache.jasper.JspC를 불러오지 못했습니다. Jasper가 든 jar(jasper.jar)가 맞는지 확인해 주십시오.";
			}
			Object jspc = jspcClass.getDeclaredConstructor().newInstance();
			jspcClass.getMethod("setUriroot", String.class).invoke(jspc, webRoot.getAbsolutePath());
			jspcClass.getMethod("setOutputDir", String.class).invoke(jspc, generated.getAbsolutePath());
			jspcClass.getMethod("setCompile", boolean.class).invoke(jspc, Boolean.TRUE);
			jspcClass.getMethod("setFailOnError", boolean.class).invoke(jspc, Boolean.TRUE);
			jspcClass.getMethod("setJavaEncoding", String.class).invoke(jspc, "UTF-8");
			jspcClass.getMethod("setCompilerSourceVM", String.class).invoke(jspc, version);
			jspcClass.getMethod("setCompilerTargetVM", String.class).invoke(jspc, version);
			jspcClass.getMethod("setClassPath", String.class).invoke(jspc, String.join(File.pathSeparator, classpath));
			// JspC는 /로 시작하는 경로를 절대경로로 보므로 웹 루트 기준 상대경로로 준다
			List<String> relatives = new ArrayList<String>();
			for (String target : targets) {
				relatives.add(target.startsWith("/") ? target.substring(1) : target);
			}
			jspcClass.getMethod("setJspFiles", String.class).invoke(jspc, String.join(",", relatives));
			// 줄 번호가 든 오류 내용은 Jasper가 예외가 아니라 로그로 알린다. 도는 동안 그 로그를 모아 결과에 담는다
			final List<String> logged = new ArrayList<String>();
			Handler collector = new Handler() {
				@Override
				public void publish(LogRecord record) {
					if (record.getLevel().intValue() < Level.WARNING.intValue()) {
						return;
					}
					String message = record.getMessage();
					if (message != null && !message.isBlank()) {
						logged.add(message.trim());
					}
					if (record.getThrown() != null) {
						logged.add(describe(record.getThrown()).trim());
					}
				}

				@Override
				public void flush() {
				}

				@Override
				public void close() {
				}
			};
			Logger jasperLog = Logger.getLogger("org.apache.jasper");
			boolean useParent = jasperLog.getUseParentHandlers();
			jasperLog.addHandler(collector);
			jasperLog.setUseParentHandlers(false);
			try {
				jspcClass.getMethod("execute").invoke(jspc);
			} catch (InvocationTargetException e) {
				Throwable cause = e.getCause() == null ? e : e.getCause();
				logged.add(describe(cause).trim());
			} finally {
				jasperLog.removeHandler(collector);
				jasperLog.setUseParentHandlers(useParent);
			}
			if (logged.isEmpty()) {
				// 오류가 없다고 곧 통과는 아니다. 컴파일한 클래스가 JSP마다 하나씩 만들어졌는지 확인한다(조용히 건너뛴 것을 통과로 알리지 않으려는 것)
				int made = countClassFiles(generated);
				if (made < targets.size()) {
					return "JSP " + targets.size() + "개 가운데 " + made + "개만 컴파일된 것으로 보여 확인을 마치지 못했습니다(Jasper가 오류 없이 건너뜀).";
				}
				return null;
			}
			return trimError(String.join("\n\n", dedupe(logged)));
		} catch (ReflectiveOperationException e) {
			return "Jasper를 부르지 못했습니다(" + e.getClass().getSimpleName() + "): " + e.getMessage();
		} finally {
			Thread.currentThread().setContextClassLoader(previous);
			loader.close();
		}
	}

	/** 예외와 그 원인들의 글을 이어 붙인다(Jasper는 줄 번호를 원인 쪽에 둘 때가 있다) */
	private static String describe(Throwable error) {
		StringBuilder text = new StringBuilder();
		Set<String> seen = new LinkedHashSet<String>();
		Throwable now = error;
		int depth = 0;
		while (now != null && depth < 6) {
			String message = now.getMessage();
			if (message != null && !message.isBlank() && seen.add(message)) {
				text.append(message.trim()).append('\n');
			}
			now = now.getCause();
			depth++;
		}
		if (text.length() == 0) {
			StringWriter writer = new StringWriter();
			error.printStackTrace(new PrintWriter(writer));
			text.append(writer.toString());
		}
		return text.toString();
	}

	/** Jasper는 같은 오류를 요약, 본문, Stacktrace 줄로 여러 번 알린다. Stacktrace 줄 아래는 빼고, 다른 글에 통째로 들어 있는 글도 뺀다 */
	private static List<String> dedupe(List<String> logged) {
		List<String> cleaned = new ArrayList<String>();
		for (String text : logged) {
			int cut = text.indexOf("Stacktrace:");
			String body = (cut >= 0 ? text.substring(0, cut) : text).trim();
			if (!body.isEmpty() && !cleaned.contains(body)) {
				cleaned.add(body);
			}
		}
		List<String> result = new ArrayList<String>();
		for (String text : cleaned) {
			boolean inside = false;
			for (String other : cleaned) {
				if (other != text && other.length() > text.length() && other.contains(text)) {
					inside = true;
					break;
				}
			}
			if (!inside) {
				result.add(text);
			}
		}
		return result;
	}

	private static int countClassFiles(File dir) {
		int count = 0;
		File[] files = dir.listFiles();
		if (files == null) {
			return 0;
		}
		for (File file : files) {
			if (file.isDirectory()) {
				count += countClassFiles(file);
			} else if (file.getName().endsWith(".class")) {
				count++;
			}
		}
		return count;
	}

	private static String trimError(String text) {
		String[] lines = text.split("\\R");
		StringBuilder out = new StringBuilder();
		int count = 0;
		for (String line : lines) {
			if (line.isBlank() && out.length() == 0) {
				continue;
			}
			if (count >= MAX_ERROR_LINES) {
				out.append("... (이하 ").append(lines.length - count).append("줄 생략)");
				break;
			}
			out.append(line).append('\n');
			count++;
		}
		return out.toString().trim();
	}

	private File findWebRoot(File root, String webRootText) {
		if (!JavaCompileTool.isBlank(webRootText)) {
			File file = JavaCompileTool.resolve(root, webRootText);
			return file.isDirectory() ? file : null;
		}
		for (String candidate : WEB_ROOT_CANDIDATES) {
			File dir = new File(root, candidate);
			if (new File(dir, "WEB-INF").isDirectory()) {
				return dir;
			}
		}
		return new File(root, "WEB-INF").isDirectory() ? root : null;
	}

	private static String shortList(List<String> targets) {
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < targets.size() && i < 5; i++) {
			if (i > 0) {
				text.append(", ");
			}
			String uri = targets.get(i);
			text.append(uri.substring(uri.lastIndexOf('/') + 1));
		}
		if (targets.size() > 5) {
			text.append(" 외 ").append(targets.size() - 5).append("개");
		}
		return text.toString();
	}

	private static void listFiles(File dir, final List<File> result) throws IOException {
		Files.walkFileTree(dir.toPath(), new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult preVisitDirectory(Path path, BasicFileAttributes attrs) {
				return SKIP_DIRS.contains(path.getFileName().toString()) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path path, BasicFileAttributes attrs) {
				if (!path.getFileName().toString().startsWith("_")) {
					result.add(path.toFile());
				}
				return FileVisitResult.CONTINUE;
			}
		});
	}

	/** 웹 루트에서 JSP·태그·TLD·설정 같은 글자 파일만 옮긴다(WEB-INF/lib, classes와 그림·스크립트는 옮기지 않는다) */
	private static void copyTextFiles(final File from, final File to) throws IOException {
		final Path base = from.toPath();
		Files.walkFileTree(base, new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
				String rel = base.relativize(dir).toString().replace('\\', '/');
				if (SKIP_DIRS.contains(dir.getFileName().toString()) || rel.equals("WEB-INF/lib") || rel.equals("WEB-INF/classes")) {
					return FileVisitResult.SKIP_SUBTREE;
				}
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
				String name = file.getFileName().toString();
				int dot = name.lastIndexOf('.');
				if (dot > 0 && TEXT_EXTENSIONS.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT))) {
					File target = new File(to, base.relativize(file).toString());
					target.getParentFile().mkdirs();
					Files.copy(file, target.toPath(), StandardCopyOption.REPLACE_EXISTING);
				}
				return FileVisitResult.CONTINUE;
			}
		});
	}

	/**
	 * <pre>
	 * Jasper를 돌리는 클래스로더입니다. 서버 jar와 앱 jar는 여기서 먼저 찾고(엔진의 라이브러리와 섞이지 않게),
	 * Tomcat lib 폴더에 없는 두 가지만 엔진에서 가져옵니다. JspC가 상속하는 Ant 클래스(org.apache.tools.ant.*)와,
	 * Tomcat의 bin 폴더(tomcat-juli.jar)에 있는 로깅 클래스(org.apache.juli.*)입니다. 엔진이 하나로 묶인 jar일 때도 찾으려는 것입니다.
	 * </pre>
	 */
	private static final class JasperClassLoader extends URLClassLoader {

		private final ClassLoader engine;

		JasperClassLoader(URL[] urls, ClassLoader engine) {
			super(urls, ClassLoader.getPlatformClassLoader());
			this.engine = engine;
		}

		@Override
		protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
			if (name.startsWith("org.apache.tools.ant.") || name.startsWith("org.apache.juli.")) {
				return this.engine.loadClass(name);
			}
			return super.loadClass(name, resolve);
		}
	}
}
