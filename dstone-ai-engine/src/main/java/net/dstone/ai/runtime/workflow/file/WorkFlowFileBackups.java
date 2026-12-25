package net.dstone.ai.runtime.workflow.file;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.runtime.replay.ReplayGate;
import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecutionStore;

/**
 * <pre>
 * step이 파일을 쓰기 직전의 내용을 담아 두었다가, 되감을 때 되돌려 놓습니다.
 *
 * ## 무엇을 담나
 * Tool 이름을 여기에 적어 두지 않고, 이미 있는 두 선언을 합쳐 씁니다.
 *   - 그 Tool의 @ReplaySafe(write = ...) 인자: 이 엔진의 Tool 가운데 파일을 쓰는 것은 모두 여기에 적혀 있습니다.
 *     Tool이 안에서 다른 파일 Tool을 Java로 불러도, 바깥 Tool의 인자만 보면 되므로 빠지지 않습니다.
 *   - FileAccessRule의 WRITE: @ReplaySafe를 붙일 수 없는 MCP 파일 Tool까지 잡습니다.
 * 쓰기 인자가 폴더면 부르기 전 폴더 안의 내용을 잠깐 메모리에 두고, 부른 뒤 달라진 파일만 저장합니다.
 * 다른 쓰기 경로를 품고 있는 폴더 인자는 "이 안에서만 지운다"처럼 범위를 말하는 것이라 건너뜁니다.
 *
 * ## 되돌리지 않는 것
 * 크기 상한을 넘거나 설정에서 뺀 경로, 그리고 step이 마지막으로 쓴 뒤에 다른 곳(사람, 다른 실행, 편집기)에서
 * 바뀐 파일입니다. 남이 고친 것을 덮지 않으려는 것입니다. 모두 되감기 미리보기의 warnings에 이유를 남깁니다.
 *
 * 담다가 실패해도 Tool 호출은 그대로 성공합니다. 경고 로그만 남깁니다(WorkFlowFileRecorder와 같은 원칙).
 * </pre>
 */
@Component
public class WorkFlowFileBackups {

	private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(WorkFlowFileBackups.class);

	private static final String PREFIX = "dstone.ai.workflow.file.restore.";

	private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

	@Autowired
	private WorkFlowFileBackupStore store;

	@Autowired
	private WorkFlowExecutionStore executionStore;

	@Autowired
	private ReplayGate replayGate;

	@Autowired
	private Environment environment;

	/** Tool 호출 하나를 부르기 전에 봐 둔 것입니다. 부른 뒤에 after()에 그대로 넘깁니다. */
	public static final class Capture {
		private final StepRef stepRef;
		private final int historyIndex;
		/** 부르기 전에 없던 경로 */
		private final List<String> absent = new ArrayList<String>();
		/** 부르기 전에 담아 둔 파일 → 이 호출 직전의 해시 */
		private final Map<String, String> files = new LinkedHashMap<String, String>();
		/** 쓰기 인자가 폴더인 것: 폴더 → 안의 파일들의 처음 모습 */
		private final Map<String, Map<String, Snapshot>> folders = new LinkedHashMap<String, Map<String, Snapshot>>();

		private Capture(StepRef stepRef, int historyIndex) {
			this.stepRef = stepRef;
			this.historyIndex = historyIndex;
		}
	}

	/** 파일 하나의 모습입니다. content는 담을 수 있을 때만 있습니다. */
	private record Snapshot(String hash, byte[] content, String skipReason) {
	}

	/**
	 * <pre>
	 * 되감으면 파일이 어떻게 되는지입니다.
	 * </pre>
	 *
	 * @param restore   쓰기 전 내용으로 되돌릴 것(경로 → 구간에서 가장 먼저 담은 기록)
	 * @param delete    구간 앞에는 없던 파일이라 지울 것
	 * @param unchanged 이미 쓰기 전과 같은 것
	 * @param problems  되돌리지 못하는 것(경로 → 이유)
	 */
	public record Plan(Map<String, WorkFlowFileBackup> restore, List<String> delete, List<String> unchanged, Map<String, String> problems) {
	}

	/**
	 * <pre>
	 * Tool을 부르기 직전에 불립니다. 쓸 파일의 지금 내용을 담습니다.
	 * Workflow 밖의 호출, 재현 실행, 파일을 쓰지 않는 Tool이면 null입니다.
	 * </pre>
	 *
	 * @param stepRef   부른 step(Workflow 밖이면 null)
	 * @param toolName  Tool 이름
	 * @param toolInput Tool 인자(JSON 글자)
	 */
	public Capture before(StepRef stepRef, String toolName, String toolInput) {
		if (stepRef == null || stepRef.replay() || !this.environment.getProperty(PREFIX + "enabled", Boolean.class, Boolean.TRUE).booleanValue()) {
			return null;
		}
		try {
			List<String> paths = this.writePaths(toolName, toolInput);
			if (paths.isEmpty()) {
				return null;
			}
			Capture capture = new Capture(stepRef, this.executionStore.countHistory(stepRef.executionId()));
			for (String path : paths) {
				File file = new File(path);
				if (this.excluded(path)) {
					this.save(capture, path, new Snapshot(null, null, "설정에서 되돌리지 않기로 한 경로입니다"));
				} else if (file.isFile()) {
					Snapshot snapshot = this.snapshot(file, true);
					this.save(capture, path, snapshot);
					capture.files.put(path, snapshot.hash());
				} else if (file.isDirectory()) {
					Map<String, Snapshot> inside = this.folder(path, true);
					if (inside == null) {
						this.save(capture, path, new Snapshot(null, null, "폴더가 커서 내용을 담지 않았습니다"));
					} else {
						capture.folders.put(path, inside);
					}
				} else {
					capture.absent.add(path);
				}
			}
			return capture;
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("dstone-ai-engine file: [" + stepRef.executionId() + "/" + stepRef.stepId() + "] 쓰기 전 내용을 담지 못했습니다(" + toolName + ") - " + e.getMessage());
			return null;
		}
	}

	/** Tool을 부른 뒤(실패했어도) 불립니다. 쓴 뒤의 해시를 적고, 새로 생긴 파일과 폴더에서 달라진 파일을 담습니다. */
	public void after(Capture capture) {
		if (capture == null) {
			return;
		}
		try {
			for (Map.Entry<String, String> file : capture.files.entrySet()) {
				// 바꾸지 않은 호출(실패, 미리 보기)은 적지 않는다. 그사이 사람이 고친 것을 "이 실행이 쓴 것"으로 잘못 알지 않으려는 것
				if (!this.currentHash(file.getKey()).equals(file.getValue())) {
					this.updateAfter(capture, file.getKey());
				}
			}
			for (String path : capture.absent) {
				File file = new File(path);
				if (file.isFile()) {
					this.save(capture, path, new Snapshot(WorkFlowFileBackup.ABSENT, null, null));
					this.updateAfter(capture, path);
				} else if (file.isDirectory()) {
					this.saveChanges(capture, path, new LinkedHashMap<String, Snapshot>());
				}
			}
			for (Map.Entry<String, Map<String, Snapshot>> folder : capture.folders.entrySet()) {
				this.saveChanges(capture, folder.getKey(), folder.getValue());
			}
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("dstone-ai-engine file: [" + capture.stepRef.executionId() + "/" + capture.stepRef.stepId() + "] 쓴 뒤 상태를 남기지 못했습니다 - " + e.getMessage());
		}
	}

	/**
	 * <pre>
	 * 실행 기록의 fromIndex번째 줄부터 되감으면 파일이 어떻게 되는지 알아봅니다. 바꾸지는 않습니다.
	 * 파일마다 구간에서 가장 먼저 담은 내용으로 돌립니다.
	 * </pre>
	 */
	public Plan plan(String executionId, int fromIndex) {
		Map<String, WorkFlowFileBackup> first = new LinkedHashMap<String, WorkFlowFileBackup>();
		Map<String, WorkFlowFileBackup> last = new LinkedHashMap<String, WorkFlowFileBackup>();
		for (WorkFlowFileBackup backup : this.store.list(executionId)) {
			WorkFlowFileBackup latest = last.get(backup.path());
			if (backup.afterHash() != null && (latest == null || !backup.updatedAt().isBefore(latest.updatedAt()))) {
				last.put(backup.path(), backup);
			}
			if (backup.historyIndex() < fromIndex) {
				continue;
			}
			WorkFlowFileBackup earliest = first.get(backup.path());
			if (earliest == null || backup.historyIndex() < earliest.historyIndex()
					|| (backup.historyIndex() == earliest.historyIndex() && backup.createdAt().isBefore(earliest.createdAt()))) {
				first.put(backup.path(), backup);
			}
		}
		Plan plan = new Plan(new LinkedHashMap<String, WorkFlowFileBackup>(), new ArrayList<String>(), new ArrayList<String>(), new LinkedHashMap<String, String>());
		for (Map.Entry<String, WorkFlowFileBackup> entry : first.entrySet()) {
			String path = entry.getKey();
			WorkFlowFileBackup backup = entry.getValue();
			if (backup.skipReason() != null) {
				plan.problems().put(path, backup.skipReason());
				continue;
			}
			String current;
			try {
				current = this.currentHash(path);
			} catch (IOException e) {
				plan.problems().put(path, "지금 파일을 읽지 못했습니다(" + e.getClass().getSimpleName() + ")");
				continue;
			}
			WorkFlowFileBackup latest = last.get(path);
			if (current.equals(backup.beforeHash())) {
				plan.unchanged().add(path);
			} else if (latest != null && !current.equals(latest.afterHash())) {
				plan.problems().put(path, "step이 마지막으로 쓴 뒤에 다른 곳에서 바뀌었습니다");
			} else if (WorkFlowFileBackup.ABSENT.equals(backup.beforeHash())) {
				plan.delete().add(path);
			} else {
				plan.restore().put(path, backup);
			}
		}
		return plan;
	}

	/**
	 * <pre>
	 * 계획의 restore 파일을 쓰기 전 내용으로 돌립니다(지우기는 부른 쪽이 합니다). 하나가 실패해도 나머지는 계속합니다.
	 * </pre>
	 *
	 * @return 되돌린 파일 경로
	 */
	public List<String> restore(String executionId, Plan plan) {
		List<String> restored = new ArrayList<String>();
		for (Map.Entry<String, WorkFlowFileBackup> entry : plan.restore().entrySet()) {
			try {
				byte[] content = this.store.content(executionId, entry.getValue());
				if (content == null) {
					LOGGER.warn("dstone-ai-engine file: [" + executionId + "] 담아 둔 내용이 없어 되돌리지 못했습니다 - " + entry.getKey());
					continue;
				}
				File file = new File(entry.getKey());
				if (file.getParentFile() != null) {
					Files.createDirectories(file.getParentFile().toPath());
				}
				Files.write(file.toPath(), content);
				restored.add(entry.getKey());
			} catch (IOException | RuntimeException e) {
				LOGGER.warn("dstone-ai-engine file: [" + executionId + "] 파일을 되돌리지 못했습니다 - " + entry.getKey() + " - " + e.getMessage());
			}
		}
		return restored;
	}

	/** 되돌리기가 끝난 파일의 구간 기록을 지웁니다. */
	public void forget(String executionId, int fromIndex, List<String> paths) {
		this.store.delete(executionId, fromIndex, paths);
	}

	/** Tool 인자에서 이 호출이 쓰는 경로를 모읍니다. 다른 경로를 품은 폴더는 뺍니다. */
	private List<String> writePaths(String toolName, String toolInput) throws IOException {
		List<String> paths = new ArrayList<String>();
		for (FileAccessRule.FileAccess access : FileAccessRule.of(toolName, toolInput)) {
			if (FileAccessRule.WRITE.equals(access.action())) {
				add(paths, access.path());
			}
		}
		String[] names = this.replayGate.writeArgsOf(toolName);
		if (names.length > 0 && toolInput != null && !toolInput.isBlank()) {
			Object args = OBJECT_MAPPER.readValue(toolInput, Object.class);
			if (args instanceof Map<?, ?>) {
				for (String name : names) {
					Object value = ((Map<?, ?>) args).get(name);
					if (value instanceof String) {
						add(paths, FileAccessRule.normalize((String) value));
					}
				}
			}
		}
		List<String> result = new ArrayList<String>();
		for (String path : paths) {
			boolean holdsAnother = false;
			for (String other : paths) {
				holdsAnother = holdsAnother || other.startsWith(path.endsWith("/") ? path : path + "/");
			}
			if (!holdsAnother) {
				result.add(path);
			}
		}
		return result;
	}

	private static void add(List<String> paths, String path) {
		if (path != null && !paths.contains(path)) {
			paths.add(path);
		}
	}

	/** 설정(exclude-paths)에 적은 경로이거나 그 아래인지 봅니다. */
	private boolean excluded(String path) {
		String excluded = this.environment.getProperty(PREFIX + "exclude-paths", "");
		for (String item : excluded.split(",")) {
			String prefix = FileAccessRule.normalize(item);
			if (prefix == null) {
				continue;
			}
			while (prefix.endsWith("/")) {
				prefix = prefix.substring(0, prefix.length() - 1);
			}
			if (path.equals(prefix) || path.startsWith(prefix + "/")) {
				return true;
			}
		}
		return false;
	}

	/** 파일의 지금 모습을 만듭니다. keepContent면 상한 안의 내용도 담습니다. */
	private Snapshot snapshot(File file, boolean keepContent) throws IOException {
		long max = this.environment.getProperty(PREFIX + "max-file-bytes", Long.class, Long.valueOf(1048576L)).longValue();
		if (file.length() > max) {
			return new Snapshot(hash(file), null, "파일이 커서(" + file.length() + "바이트, 상한 " + max + ") 내용을 담지 않았습니다");
		}
		if (!keepContent) {
			return new Snapshot(hash(file), null, null);
		}
		byte[] content = Files.readAllBytes(file.toPath());
		return new Snapshot(hash(content), content, null);
	}

	/**
	 * 폴더 안 파일들의 모습입니다(링크는 따라가지 않음). 파일 수나 크기 합이 상한을 넘으면 null입니다.
	 */
	private Map<String, Snapshot> folder(final String root, final boolean keepContent) throws IOException {
		final int maxFiles = this.environment.getProperty(PREFIX + "max-dir-files", Integer.class, Integer.valueOf(2000)).intValue();
		final long maxBytes = this.environment.getProperty(PREFIX + "max-dir-bytes", Long.class, Long.valueOf(20971520L)).longValue();
		final Map<String, Snapshot> result = new LinkedHashMap<String, Snapshot>();
		final long[] bytes = new long[1];
		final boolean[] over = new boolean[1];
		final Path base = new File(root).toPath();
		Files.walkFileTree(base, new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
				if (!attributes.isRegularFile()) {
					return FileVisitResult.CONTINUE;
				}
				bytes[0] += attributes.size();
				if (result.size() >= maxFiles || bytes[0] > maxBytes) {
					over[0] = true;
					return FileVisitResult.TERMINATE;
				}
				String relative = base.relativize(file).toString().replace('\\', '/');
				result.put((root.endsWith("/") ? root : root + "/") + relative, WorkFlowFileBackups.this.snapshot(file.toFile(), keepContent));
				return FileVisitResult.CONTINUE;
			}
		});
		return over[0] ? null : result;
	}

	/** 폴더에서 새로 생기거나 바뀌거나 지워진 파일을 담습니다. */
	private void saveChanges(Capture capture, String root, Map<String, Snapshot> before) throws IOException {
		Map<String, Snapshot> now = new File(root).isDirectory() ? this.folder(root, false) : new LinkedHashMap<String, Snapshot>();
		if (now == null) {
			this.save(capture, root, new Snapshot(null, null, "폴더가 커서 바뀐 파일을 가리지 못했습니다"));
			return;
		}
		for (Map.Entry<String, Snapshot> entry : before.entrySet()) {
			Snapshot after = now.get(entry.getKey());
			if (after == null || !after.hash().equals(entry.getValue().hash())) {
				this.save(capture, entry.getKey(), entry.getValue());
				this.updateAfter(capture, entry.getKey());
			}
		}
		for (String path : now.keySet()) {
			if (!before.containsKey(path)) {
				this.save(capture, path, new Snapshot(WorkFlowFileBackup.ABSENT, null, null));
				this.updateAfter(capture, path);
			}
		}
	}

	private void save(Capture capture, String path, Snapshot snapshot) {
		String beforeHash = snapshot.skipReason() == null ? snapshot.hash() : null;
		this.store.save(capture.stepRef.executionId(),
			new WorkFlowFileBackup(capture.stepRef.stepId(), capture.historyIndex, path, beforeHash, snapshot.skipReason(), null, null, null), snapshot.content());
	}

	private void updateAfter(Capture capture, String path) throws IOException {
		this.store.updateAfter(capture.stepRef.executionId(), capture.stepRef.stepId(), capture.historyIndex, path, this.currentHash(path));
	}

	/** 지금 파일의 해시입니다. 없으면 ABSENT, 파일이 아니면(폴더 등) 오류입니다. */
	private String currentHash(String path) throws IOException {
		File file = new File(path);
		if (!Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
			return WorkFlowFileBackup.ABSENT;
		}
		return hash(file);
	}

	private static String hash(byte[] content) {
		return HexFormat.of().formatHex(digest().digest(content));
	}

	/** 큰 파일도 메모리에 다 올리지 않고 해시를 냅니다. */
	private static String hash(File file) throws IOException {
		MessageDigest digest = digest();
		try (InputStream in = Files.newInputStream(file.toPath())) {
			byte[] buffer = new byte[65536];
			int read;
			while ((read = in.read(buffer)) >= 0) {
				digest.update(buffer, 0, read);
			}
		}
		return HexFormat.of().formatHex(digest.digest());
	}

	private static MessageDigest digest() {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

}
