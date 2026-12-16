package net.dstone.knowledge.scm;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * <pre>
 * git / svn 명령으로 소스 폴더를 최신으로 만듭니다.
 *
 * - 폴더가 없거나 비었으면 받고(clone, checkout), 있으면 갱신합니다(pull --ff-only, update).
 * - 로컬 변경을 버리거나 브랜치를 바꾸는 명령은 쓰지 않습니다. 그래야 풀리는 상황이면 실패로 알리고 사람에게 맡깁니다.
 * - 비밀번호는 명령줄에 싣지 않습니다(git 은 GIT_ASKPASS 스크립트가 환경변수에서 읽고, svn 은 표준 입력).
 * </pre>
 */
public class ScmClient {

	/** 오류 메시지에 붙이는 명령 출력의 최대 글자 수 */
	private static final int OUTPUT_TAIL = 600;

	private final long timeoutSeconds;

	public ScmClient(long timeoutSeconds) {
		this.timeoutSeconds = timeoutSeconds;
	}

	/**
	 * <pre>
	 * 갱신하면 파일이 바뀌는 범위(작업 폴더의 맨 위)입니다. 소스 폴더가 저장소의 하위 폴더일 수 있어서 따로 구합니다.
	 * 아직 받기 전이거나 알 수 없으면 소스 폴더 자신입니다.
	 * </pre>
	 */
	public File workRoot(String type, File source) throws InterruptedException {
		if (isEmpty(source)) {
			return source;
		}
		Result result = ScmSettings.GIT.equals(type)
				? run(Arrays.asList("git", "rev-parse", "--show-toplevel"), source, env(), null)
				: run(Arrays.asList("svn", "info", "--show-item", "wc-root"), source, env(), null);
		File root = new File(result.output.trim());
		return result.code == 0 && root.isDirectory() ? root : source;
	}

	/**
	 * <pre>
	 * 소스 폴더를 최신으로 만들고, 이 폴더의 내용을 마지막으로 바꾼 커밋을 돌려줍니다(git: 해시 앞 12자, svn: r번호).
	 * 저장소의 하위 폴더를 분석하는 프로젝트라면 다른 폴더만 바뀐 커밋은 세지 않습니다.
	 * </pre>
	 *
	 * @param url      폴더가 비었을 때 받을 저장소 주소(없으면 null)
	 * @param branch   git 브랜치(없으면 null)
	 * @param username 계정(없으면 null: 서버의 SSH 키나 인증 캐시를 씀)
	 * @param password 비밀번호나 토큰(없으면 null)
	 * @throws ScmException 받지 못했을 때. 메시지는 화면에 그대로 보여 줄 수 있습니다.
	 */
	public String update(String type, File source, String url, String branch, String username, String password) throws ScmException, InterruptedException {
		boolean empty = isEmpty(source);
		if (empty) {
			if (url == null) {
				throw new ScmException("소스 폴더가 비어 있는데 저장소 주소가 없습니다.");
			}
			File parent = source.getAbsoluteFile().getParentFile();
			if (!parent.isDirectory() && !parent.mkdirs()) {
				throw new ScmException("소스 폴더를 만들 수 없습니다: " + source);
			}
		}
		return ScmSettings.GIT.equals(type) ? git(source, empty, url, branch, username, password) : svn(source, empty, url, username, password);
	}

	private String git(File source, boolean empty, String url, String branch, String username, String password) throws ScmException, InterruptedException {
		Map<String, String> env = env();
		env.put("GIT_TERMINAL_PROMPT", "0");
		env.put("GIT_ALLOW_PROTOCOL", "http:https:ssh:git:file");
		File askPass = null;
		try {
			if (username != null) {
				askPass = writeAskPass();
				env.put("GIT_ASKPASS", askPass.getAbsolutePath());
				env.put("DSTONE_SCM_USER", username);
				env.put("DSTONE_SCM_PASS", password == null ? "" : password);
			}
			if (empty) {
				List<String> clone = new ArrayList<String>(Arrays.asList("git", "clone"));
				if (branch != null) {
					clone.add("--branch");
					clone.add(branch);
				}
				clone.add("--");
				clone.add(url);
				clone.add(source.getAbsolutePath());
				check(run(clone, source.getAbsoluteFile().getParentFile(), env, null), "git clone 이 실패했습니다.", password);
			} else {
				if (run(Arrays.asList("git", "rev-parse", "--is-inside-work-tree"), source, env, null).code != 0) {
					throw new ScmException("소스 폴더가 git 작업 폴더가 아닙니다: " + source);
				}
				if (branch != null) {
					Result current = run(Arrays.asList("git", "rev-parse", "--abbrev-ref", "HEAD"), source, env, null);
					check(current, "현재 브랜치를 읽지 못했습니다.", password);
					if (!branch.equals(current.output.trim())) {
						throw new ScmException("소스 폴더의 브랜치(" + current.output.trim() + ")가 설정한 브랜치(" + branch + ")와 다릅니다. 폴더에서 브랜치를 바꾼 뒤 다시 받으세요.");
					}
				}
				check(run(Arrays.asList("git", "pull", "--ff-only"), source, env, null), "git pull 이 실패했습니다. 계정, 로컬 변경, 원격과 갈라진 커밋이 없는지 확인하세요.", password);
			}
			Result commit = run(Arrays.asList("git", "log", "-1", "--format=%H", "--", "."), source, env, null);
			check(commit, "커밋을 읽지 못했습니다.", password);
			String hash = commit.output.trim();
			if (hash.length() < 12) {
				throw new ScmException("소스 폴더에 커밋된 파일이 없습니다: " + source);
			}
			return hash.substring(0, 12);
		} catch (IOException e) {
			throw new ScmException("git 인증 준비에 실패했습니다: " + e.getMessage());
		} finally {
			if (askPass != null) {
				askPass.delete();
			}
		}
	}

	private String svn(File source, boolean empty, String url, String username, String password) throws ScmException, InterruptedException {
		List<String> command = new ArrayList<String>();
		command.add("svn");
		command.add(empty ? "checkout" : "update");
		command.add("--non-interactive");
		String stdin = null;
		if (username != null) {
			command.add("--username");
			command.add(username);
			command.add("--password-from-stdin");
			command.add("--no-auth-cache");
			stdin = (password == null ? "" : password) + "\n";
		}
		if (empty) {
			command.add("--");
			command.add(url);
		} else {
			command.add("--accept");
			command.add("postpone");
		}
		command.add(source.getAbsolutePath());
		check(run(command, source.getAbsoluteFile().getParentFile(), env(), stdin), "svn " + command.get(1) + " 이 실패했습니다. 계정과 주소를 확인하세요(svn 1.10 이상 필요).", password);
		Result info = run(Arrays.asList("svn", "info", "--show-item", "last-changed-revision", source.getAbsolutePath()), source, env(), null);
		check(info, "svn 리비전을 읽지 못했습니다.", password);
		return "r" + info.output.trim();
	}

	private static boolean isEmpty(File dir) {
		String[] names = dir.list();
		return !dir.exists() || (names != null && names.length == 0);
	}

	/** 오류 메시지를 판단할 수 있게 명령 출력을 영어로 고정합니다. */
	private static Map<String, String> env() {
		Map<String, String> env = new HashMap<String, String>();
		env.put("LC_MESSAGES", "C");
		return env;
	}

	private void check(Result result, String message, String password) throws ScmException {
		if (result.code == 0) {
			return;
		}
		if (result.timedOut) {
			throw new ScmException(message + " (" + (timeoutSeconds / 60) + "분 안에 끝나지 않았습니다)");
		}
		String output = result.output.trim();
		if (password != null && password.length() > 0) {
			output = output.replace(password, "****");
		}
		if (output.length() > OUTPUT_TAIL) {
			output = output.substring(output.length() - OUTPUT_TAIL);
		}
		throw new ScmException(output.length() == 0 ? message : message + "\n" + output);
	}

	/** 명령을 실행합니다. 명령 자체를 띄우지 못해도 예외 대신 code -1 로 돌려줍니다. */
	private Result run(List<String> command, File dir, Map<String, String> env, String stdin) throws InterruptedException {
		Result result = new Result();
		File out = null;
		Process process = null;
		try {
			out = File.createTempFile("dstone-scm", ".out");
			ProcessBuilder builder = new ProcessBuilder(command).directory(dir).redirectErrorStream(true).redirectOutput(out);
			builder.environment().putAll(env);
			process = builder.start();
			OutputStream in = process.getOutputStream();
			if (stdin != null) {
				in.write(stdin.getBytes(StandardCharsets.UTF_8));
			}
			in.close();
			if (process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
				result.code = process.exitValue();
			} else {
				result.timedOut = true;
			}
			result.output = new String(Files.readAllBytes(out.toPath()), StandardCharsets.UTF_8);
		} catch (IOException e) {
			result.output = command.get(0).toLowerCase(Locale.ROOT) + " 명령을 실행하지 못했습니다: " + e.getMessage();
		} finally {
			if (process != null && process.isAlive()) {
				Iterator<ProcessHandle> children = process.descendants().iterator();
				while (children.hasNext()) {
					children.next().destroyForcibly();
				}
				process.destroyForcibly();
			}
			if (out != null) {
				out.delete();
			}
		}
		return result;
	}

	/** GIT_ASKPASS 로 쓸 스크립트. 값은 환경변수에서 읽으므로 파일에 비밀번호가 남지 않습니다. */
	private static File writeAskPass() throws IOException {
		boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
		File file = File.createTempFile("dstone-askpass", windows ? ".bat" : ".sh");
		String script = windows
				? "@echo off\r\necho %~1| findstr /b /c:\"Username\" >nul && (echo %DSTONE_SCM_USER%) || (echo %DSTONE_SCM_PASS%)\r\n"
				: "#!/bin/sh\ncase \"$1\" in\n  Username*) printf '%s\\n' \"$DSTONE_SCM_USER\" ;;\n  *) printf '%s\\n' \"$DSTONE_SCM_PASS\" ;;\nesac\n";
		Files.write(file.toPath(), script.getBytes(StandardCharsets.US_ASCII));
		file.setExecutable(true, true);
		return file;
	}

	/** 명령 실행 결과 */
	private static final class Result {
		int code = -1;
		boolean timedOut;
		String output = "";
	}
}
