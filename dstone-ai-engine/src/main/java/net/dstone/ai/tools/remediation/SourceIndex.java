package net.dstone.ai.tools.remediation;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * <pre>
 * 점검 도구가 적은 경로를 소스 루트 기준 상대경로로 바꿉니다.
 * 도구마다 기준이 달라서(소스 루트, 패키지 폴더, 점검 PC의 절대경로, 폴더를 다시 짠 점검용 사본) 경로의 뒷부분으로 소스 파일을 찾습니다.
 *
 *   1. 상대경로가 똑같은 파일
 *   2. 적힌 경로 전체가 뒷부분인 파일
 *   3. 끝에서부터 같은 경로 조각이 가장 많은 파일(파일 이름과 바로 위 폴더까지는 같아야 함)
 *
 * 2와 3에서 후보가 여럿이면 target 폴더의 복사본을 빼고, 그래도 하나로 정해지지 않으면 고르지 않습니다.
 * </pre>
 */
public class SourceIndex {

	private final String root;

	/** 파일 이름 → 그 이름을 가진 파일들의 상대경로 */
	private final Map<String, List<String>> byName = new HashMap<String, List<String>>();

	public SourceIndex(File sourceRoot) {
		this.root = sourceRoot.getAbsoluteFile().toPath().normalize().toString().replace('\\', '/');
		add(sourceRoot, "");
	}

	private void add(File folder, String prefix) {
		File[] children = folder.listFiles();
		if (children == null) {
			return;
		}
		for (File child : children) {
			String name = child.getName();
			if (child.isDirectory()) {
				// 내려받은 라이브러리와 형상관리 폴더는 앱의 소스가 아니고 양이 많아 뺍니다.
				if (!".git".equals(name) && !"node_modules".equals(name)) {
					add(child, prefix + name + "/");
				}
			} else {
				List<String> paths = byName.get(name);
				if (paths == null) {
					paths = new ArrayList<String>();
					byName.put(name, paths);
				}
				paths.add(prefix + name);
			}
		}
	}

	/**
	 * <pre>
	 * 소스 루트 기준 상대경로를 돌려줍니다. 하나로 정해지지 않으면 null입니다.
	 * </pre>
	 */
	public String resolve(String path) {
		String wanted = path.replace('\\', '/');
		if (wanted.startsWith(root + "/")) {
			wanted = wanted.substring(root.length() + 1);
		}
		// 점검한 PC의 절대경로는 앞의 /를 떼고 뒷부분만 봅니다.
		while (wanted.startsWith("./") || wanted.startsWith("/")) {
			wanted = wanted.substring(wanted.indexOf('/') + 1);
		}
		List<String> paths = byName.get(wanted.substring(wanted.lastIndexOf('/') + 1));
		if (paths == null) {
			return null;
		}
		List<String> matched = new ArrayList<String>();
		for (String candidate : paths) {
			if (candidate.equals(wanted)) {
				return candidate;
			}
			if (candidate.endsWith("/" + wanted)) {
				matched.add(candidate);
			}
		}
		if (matched.isEmpty()) {
			matched = closest(wanted, paths);
		}
		return single(matched);
	}

	/** 끝에서부터 같은 조각이 가장 많은 후보들. 같은 조각이 2개(폴더 + 파일 이름) 미만이면 없습니다. */
	private static List<String> closest(String wanted, List<String> paths) {
		String[] target = wanted.split("/");
		List<String> found = new ArrayList<String>();
		int best = 2;
		for (String candidate : paths) {
			String[] parts = candidate.split("/");
			int same = 0;
			while (same < parts.length && same < target.length
					&& parts[parts.length - 1 - same].equals(target[target.length - 1 - same])) {
				same++;
			}
			if (same > best) {
				best = same;
				found.clear();
			}
			if (same == best) {
				found.add(candidate);
			}
		}
		return found;
	}

	/** 후보가 하나면 그것. 여럿이면 빌드 산출물 폴더(target)의 복사본을 빼고 하나가 남을 때만 고릅니다. */
	private static String single(List<String> candidates) {
		if (candidates.size() == 1) {
			return candidates.get(0);
		}
		String found = null;
		int count = 0;
		for (String candidate : candidates) {
			if (!("/" + candidate).contains("/target/")) {
				found = candidate;
				count++;
			}
		}
		return count == 1 ? found : null;
	}

}
