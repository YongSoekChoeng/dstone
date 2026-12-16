package net.dstone.knowledge.scm;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;

/**
 * <pre>
 * 소스 폴더 두 개가 서로 겹치는지 봅니다. 한쪽을 pull 하면 다른 쪽 파일도 바뀌는지 판단하는 데 씁니다.
 * </pre>
 */
public final class SourcePaths {

	private SourcePaths() {
	}

	/** 심볼릭 링크와 .. 를 푼 절대 경로 */
	public static Path of(String path) {
		File file = new File(path);
		try {
			return file.getCanonicalFile().toPath();
		} catch (IOException e) {
			return file.getAbsoluteFile().toPath().normalize();
		}
	}

	/** 같은 폴더이거나 한쪽이 다른 쪽 안에 있으면 true */
	public static boolean overlaps(Path a, Path b) {
		return a.startsWith(b) || b.startsWith(a);
	}
}
