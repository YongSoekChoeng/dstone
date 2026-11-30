package net.dstone.ai.runtime.workflow.snapshot;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * <pre>
 * 폴더(또는 파일) 둘을 견주어 바뀐 파일을 알려 줍니다.
 * step 스냅숏은 "시작 때 사본 ↔ 끝난 뒤 원본"을, 재현 실행은 "시작 때 사본 ↔ 격리 사본"을 견줍니다.
 * </pre>
 */
public final class FileChanges {

	public static final String CREATED = "created";
	public static final String MODIFIED = "modified";
	public static final String DELETED = "deleted";

	private FileChanges() {
	}

	/**
	 * 바뀐 파일 하나입니다.
	 *
	 * @param relative 견준 폴더 기준 상대 경로(파일끼리 견주었으면 빈 글자)
	 * @param status   created, modified, deleted
	 * @param before   바뀌기 전 파일(새 파일이면 null)
	 * @param after    바뀐 뒤 파일(없어졌으면 null)
	 */
	public record Change(String relative, String status, Path before, Path after) {
	}

	/**
	 * @param before   처음 모양(폴더 또는 파일). 없었으면 null
	 * @param after    지금 모양(폴더 또는 파일). 없으면 null이거나 없는 경로
	 * @param excluded 보지 않을 폴더 이름
	 * @return 상대 경로 순의 바뀐 파일
	 */
	public static List<Change> compare(Path before, Path after, Set<String> excluded) throws IOException {
		Map<String, Path> old = filesOf(before, excluded);
		Map<String, Path> now = filesOf(after, excluded);
		Map<String, Change> result = new TreeMap<String, Change>();
		for (Map.Entry<String, Path> entry : now.entrySet()) {
			Path previous = old.get(entry.getKey());
			if (previous == null) {
				result.put(entry.getKey(), new Change(entry.getKey(), CREATED, null, entry.getValue()));
			} else if (Files.mismatch(previous, entry.getValue()) >= 0) {
				result.put(entry.getKey(), new Change(entry.getKey(), MODIFIED, previous, entry.getValue()));
			}
		}
		for (Map.Entry<String, Path> entry : old.entrySet()) {
			if (!now.containsKey(entry.getKey())) {
				result.put(entry.getKey(), new Change(entry.getKey(), DELETED, entry.getValue(), null));
			}
		}
		return new ArrayList<Change>(result.values());
	}

	private static Map<String, Path> filesOf(final Path root, final Set<String> excluded) throws IOException {
		final Map<String, Path> result = new TreeMap<String, Path>();
		if (root == null || !Files.exists(root)) {
			return result;
		}
		if (Files.isRegularFile(root)) {
			result.put("", root);
			return result;
		}
		Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
				return !dir.equals(root) && excluded.contains(dir.getFileName().toString()) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
				if (attrs.isRegularFile()) {
					result.put(root.relativize(file).toString().replace('\\', '/'), file);
				}
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFileFailed(Path file, IOException e) {
				return FileVisitResult.CONTINUE;
			}
		});
		return result;
	}

}
