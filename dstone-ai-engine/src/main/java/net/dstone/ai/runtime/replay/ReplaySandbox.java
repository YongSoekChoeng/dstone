package net.dstone.ai.runtime.replay;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <pre>
 * 재현 실행 한 건의 격리 사본입니다. "원래 경로 → 사본 경로" 표를 들고, Tool 인자의 경로를 사본으로 바꾸고 결과의 경로를 되돌립니다.
 * LLM과 step 정의가 보는 경로는 언제나 원래 경로입니다.
 *
 * - 읽기 경로: 사본이 있으면 사본, 없으면 원래 경로(읽기만 하므로 원본이 바뀌지 않습니다).
 * - 쓰기 경로: 사본이 있는 곳만 됩니다. 바꾼 뒤의 실제 위치(.. 와 링크를 푼 것)가 사본 폴더 밖이면 거절합니다.
 * </pre>
 */
public class ReplaySandbox {

	/**
	 * 사본 하나입니다.
	 *
	 * @param original 원래 경로
	 * @param copy     사본 경로(step이 시작할 때 없던 것이면 아직 없습니다)
	 * @param pristine 처음 모양(step 스냅숏 안). 없던 것이면 null
	 */
	public record Mapping(Path original, Path copy, Path pristine) {
	}

	private final Path dir;
	private final List<Mapping> mappings = new ArrayList<Mapping>();

	/** @param dir 이 재현의 사본을 둘 새 폴더 */
	public ReplaySandbox(Path dir) throws IOException {
		Files.createDirectories(dir);
		this.dir = dir.toRealPath();
	}

	public Path dir() {
		return this.dir;
	}

	public List<Mapping> mappings() {
		return this.mappings;
	}

	/**
	 * 원래 경로 하나의 사본을 만듭니다. 이미 사본이 있는 폴더 안의 경로면 아무것도 하지 않습니다(그 폴더의 사본이 곧 이것의 사본입니다).
	 * 그래서 바깥 폴더를 먼저 넣어야 합니다.
	 *
	 * @param original 원래 절대경로
	 * @param pristine 처음 모양(폴더 또는 파일). step이 시작할 때 없었으면 null
	 */
	public void add(String original, Path pristine) throws IOException {
		Path source = normalize(original);
		if (source == null || this.mappingOf(source) != null) {
			return;
		}
		Path name = source.getFileName();
		Path copy = this.dir.resolve("m" + this.mappings.size()).resolve(name == null ? "root" : name.toString());
		Files.createDirectories(copy.getParent());
		if (pristine != null && Files.isDirectory(pristine)) {
			copyTree(pristine, copy);
		} else if (pristine != null && Files.isRegularFile(pristine)) {
			Files.copy(pristine, copy);
		}
		this.mappings.add(new Mapping(source, copy, pristine));
	}

	/**
	 * 읽기 인자의 값을 사본 경로로 바꿉니다. 글자, 목록, 맵을 안쪽까지 봅니다. 사본이 없는 경로와 경로가 아닌 글자는 그대로입니다.
	 */
	public Object mapRead(Object value) {
		if (value instanceof String text) {
			String mapped = this.mapped(text);
			return mapped == null ? text : mapped;
		}
		if (value instanceof List<?> list) {
			List<Object> result = new ArrayList<Object>();
			for (Object item : list) {
				result.add(this.mapRead(item));
			}
			return result;
		}
		if (value instanceof Map<?, ?> map) {
			Map<String, Object> result = new LinkedHashMap<String, Object>();
			for (Map.Entry<?, ?> entry : map.entrySet()) {
				result.put(String.valueOf(entry.getKey()), this.mapRead(entry.getValue()));
			}
			return result;
		}
		return value;
	}

	/**
	 * 쓰기 경로를 사본 경로로 바꿉니다.
	 *
	 * @return 사본 경로. 사본이 없는 곳이거나 사본 밖으로 나가면 null
	 */
	public String mapWrite(String original) {
		String mapped = this.mapped(original);
		if (mapped == null) {
			return null;
		}
		// 링크를 따라 밖으로 나가지 않는지, 있는 윗폴더의 실제 위치로 확인합니다.
		Path existing = Path.of(mapped);
		while (existing != null && !Files.exists(existing)) {
			existing = existing.getParent();
		}
		try {
			return existing != null && existing.toRealPath().startsWith(this.dir) ? mapped : null;
		} catch (IOException e) {
			return null;
		}
	}

	/** Tool 결과 글에 든 사본 경로를 원래 경로로 되돌립니다. */
	public String restore(String text) {
		if (text == null) {
			return null;
		}
		String result = text;
		for (int i = this.mappings.size() - 1; i >= 0; i--) {
			Mapping mapping = this.mappings.get(i);
			String copy = mapping.copy().toString();
			String original = slash(mapping.original());
			result = result.replace(copy.replace('\\', '/'), original);
			if (copy.indexOf('\\') >= 0) {
				// JSON 글자 안의 역슬래시는 두 개로 적힙니다.
				result = result.replace(copy.replace("\\", "\\\\"), original).replace(copy, original);
			}
		}
		return result;
	}

	/** path가 사본이 있는 곳이면 사본 경로, 아니면 null입니다. */
	private String mapped(String path) {
		Path source = normalize(path);
		if (source == null) {
			return null;
		}
		Mapping mapping = this.mappingOf(source);
		if (mapping == null) {
			return null;
		}
		Path result = source.equals(mapping.original()) ? mapping.copy() : mapping.copy().resolve(mapping.original().relativize(source).toString());
		return slash(result.normalize());
	}

	private Mapping mappingOf(Path path) {
		Mapping found = null;
		for (Mapping mapping : this.mappings) {
			if (path.startsWith(mapping.original()) && (found == null || mapping.original().getNameCount() > found.original().getNameCount())) {
				found = mapping;
			}
		}
		return found;
	}

	/** 절대경로면 정리(.. 제거)한 경로, 아니면 null입니다. */
	private static Path normalize(String path) {
		if (path == null || path.isBlank() || path.indexOf('\n') >= 0 || path.length() > 1000) {
			return null;
		}
		try {
			Path result = Path.of(path.strip());
			return result.isAbsolute() ? result.normalize() : null;
		} catch (RuntimeException e) {
			return null;
		}
	}

	private static String slash(Path path) {
		return path.toString().replace('\\', '/');
	}

	private static void copyTree(final Path from, final Path to) throws IOException {
		Files.walkFileTree(from, new java.nio.file.SimpleFileVisitor<Path>() {
			@Override
			public java.nio.file.FileVisitResult preVisitDirectory(Path folder, java.nio.file.attribute.BasicFileAttributes attrs) throws IOException {
				Files.createDirectories(to.resolve(from.relativize(folder).toString()));
				return java.nio.file.FileVisitResult.CONTINUE;
			}

			@Override
			public java.nio.file.FileVisitResult visitFile(Path file, java.nio.file.attribute.BasicFileAttributes attrs) throws IOException {
				if (attrs.isRegularFile()) {
					Files.copy(file, to.resolve(from.relativize(file).toString()));
				}
				return java.nio.file.FileVisitResult.CONTINUE;
			}
		});
	}

}
