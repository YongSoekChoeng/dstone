package net.dstone.ai.tools.remediation;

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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * <pre>
 * 원본을 건드리지 않고 빌드·재점검해 보려고 쓰는 작업 사본과, 그 안에서 명령을 돌리는 도우미입니다(순수 클래스).
 *
 * 명령은 셸(Linux는 /bin/sh -c, Windows는 cmd.exe /c)에 그대로 넘깁니다. 명령은 사람이 요청서에 적은 것이어야 합니다.
 * 고친 파일이 섞인 사본을 빌드하므로, 이름이 비밀값처럼 보이는 환경 변수는 명령에 넘기지 않습니다.
 * </pre>
 */
public final class WorkCopy {

	private static final Set<String> SKIP_DIRS = new LinkedHashSet<String>(Arrays.asList(".git", ".svn"));
	private static final List<String> SECRET_NAMES = Arrays.asList("KEY", "SECRET", "TOKEN", "PASSWORD", "PASSWD", "CREDENTIAL");

	private WorkCopy() {
	}

	/** 명령 결과. exitCode는 시간 초과면 -1입니다. */
	public record Run(int exitCode, boolean timedOut, File log) {

		/** 시간 안에 끝났고 종료 코드가 0인지 */
		public boolean passed() {
			return !this.timedOut && this.exitCode == 0;
		}
	}

	/**
	 * <pre>
	 * sourceRoot를 work에 새로 복사합니다(.git, .svn 제외). work가 있으면 지우고 시작합니다.
	 * 수정 시각은 그대로 옮깁니다. 원본 안을 가리키는 링크는 사본 안을 가리키게 바꿉니다.
	 * </pre>
	 */
	public static void copy(File sourceRoot, File work) throws IOException {
		final Path from = sourceRoot.toPath().toRealPath();
		delete(work);
		Files.createDirectories(work.toPath());
		final Path to = work.toPath().toRealPath();
		if (to.startsWith(from) || from.startsWith(to)) {
			throw new IllegalArgumentException("작업 사본 폴더는 원본과 겹치면 안 됩니다: " + work);
		}
		Files.walkFileTree(from, new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
				if (!dir.equals(from) && SKIP_DIRS.contains(String.valueOf(dir.getFileName()))) {
					return FileVisitResult.SKIP_SUBTREE;
				}
				Files.createDirectories(to.resolve(from.relativize(dir)));
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
				Path target = to.resolve(from.relativize(file));
				if (attrs.isSymbolicLink()) {
					Path link = Files.readSymbolicLink(file);
					Path pointed = (link.isAbsolute() ? link : file.getParent().resolve(link)).normalize();
					if (link.isAbsolute() && pointed.startsWith(from)) {
						link = to.resolve(from.relativize(pointed));
					}
					Files.createSymbolicLink(target, link);
				} else {
					Files.copy(file, target, StandardCopyOption.COPY_ATTRIBUTES, LinkOption.NOFOLLOW_LINKS);
				}
				return FileVisitResult.CONTINUE;
			}
		});
	}

	/**
	 * <pre>
	 * overlay의 파일을 work의 같은 자리에 덮어씁니다. 덮어쓴 파일의 수정 시각은 지금이라서 빌드가 다시 컴파일합니다.
	 * overlay가 없으면 바꾼 것이 없는 것입니다. 링크를 타고 work 밖에 쓰게 되면 멈춥니다.
	 * </pre>
	 *
	 * @return 덮어쓴 파일(work 기준 상대경로)
	 */
	public static List<String> overlay(File overlay, File work) throws IOException {
		final List<String> written = new ArrayList<String>();
		if (!overlay.isDirectory()) {
			return written;
		}
		final Path from = overlay.toPath();
		final Path to = work.toPath().toRealPath();
		Files.walkFileTree(from, new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
				Path relative = from.relativize(file);
				Path target = to.resolve(relative);
				Path existing = target.getParent();
				while (!Files.exists(existing)) {
					existing = existing.getParent();
				}
				if (!existing.toRealPath().startsWith(to)) {
					throw new IOException("작업 사본 밖에 쓰게 됩니다: " + relative);
				}
				Files.createDirectories(target.getParent());
				Files.deleteIfExists(target);
				Files.copy(file, target);
				target.toFile().setLastModified(System.currentTimeMillis());
				written.add(relative.toString().replace('\\', '/'));
				return FileVisitResult.CONTINUE;
			}
		});
		return written;
	}

	/** 폴더를 통째로 지웁니다. 링크는 링크만 지우고 따라가지 않습니다. */
	public static void delete(File folder) throws IOException {
		if (!Files.exists(folder.toPath(), LinkOption.NOFOLLOW_LINKS)) {
			return;
		}
		Files.walkFileTree(folder.toPath(), new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
				Files.delete(file);
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult postVisitDirectory(Path dir, IOException failure) throws IOException {
				Files.delete(dir);
				return FileVisitResult.CONTINUE;
			}
		});
	}

	/**
	 * <pre>
	 * dir에서 명령을 돌리고 출력(표준 출력 + 오류)을 log에 씁니다. 시간이 넘으면 딸린 프로세스까지 끝냅니다.
	 * </pre>
	 */
	public static Run run(String command, File dir, File log, long timeoutSeconds) throws IOException, InterruptedException {
		List<String> shell = new ArrayList<String>();
		if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows")) {
			shell.add("cmd.exe");
			shell.add("/c");
		} else {
			shell.add("/bin/sh");
			shell.add("-c");
		}
		shell.add(command);
		Files.createDirectories(log.getAbsoluteFile().getParentFile().toPath());
		ProcessBuilder builder = new ProcessBuilder(shell).directory(dir).redirectErrorStream(true).redirectOutput(log);
		for (Iterator<Map.Entry<String, String>> it = builder.environment().entrySet().iterator(); it.hasNext();) {
			if (isSecretName(it.next().getKey())) {
				it.remove();
			}
		}
		Process process = builder.start();
		process.getOutputStream().close();
		boolean finished = false;
		try {
			finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
		} finally {
			// 시간이 넘었거나 실행이 취소된 경우
			if (!finished) {
				for (Iterator<ProcessHandle> it = process.descendants().iterator(); it.hasNext();) {
					it.next().destroyForcibly();
				}
				process.destroyForcibly();
				Files.writeString(log.toPath(), "\n시간(" + timeoutSeconds + "초)이 넘어 끝냈습니다.\n", StandardCharsets.UTF_8,
						java.nio.file.StandardOpenOption.APPEND);
			}
		}
		return new Run(finished ? process.exitValue() : -1, !finished, log);
	}

	private static boolean isSecretName(String name) {
		String upper = name.toUpperCase(Locale.ROOT);
		for (String word : SECRET_NAMES) {
			if (upper.contains(word)) {
				return true;
			}
		}
		return false;
	}

}
