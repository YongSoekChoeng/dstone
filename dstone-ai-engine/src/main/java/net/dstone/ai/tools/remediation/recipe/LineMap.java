package net.dstone.ai.tools.remediation.recipe;

import java.util.ArrayList;
import java.util.List;

/**
 * <pre>
 * 원본의 줄 번호를 고친 내용의 줄 번호로 옮깁니다. 검출의 줄은 원본 기준이라,
 * 앞서 고친 파일(import가 늘었거나 줄이 합쳐진 파일) 위에 다시 적용할 때 필요합니다.
 * 두 내용에서 그대로 남은 줄을 찾고(Myers 비교), 바뀐 줄은 앞뒤 남은 줄 사이의 구간으로 옮깁니다.
 * </pre>
 */
final class LineMap {

	/** 원본 줄(0부터) → 새 줄(0부터). 바뀐 줄은 -1 */
	private final int[] same;

	private final int size;

	private LineMap(int[] same, int size) {
		this.same = same;
		this.size = size;
	}

	static LineMap of(String before, String after) {
		String[] a = before.split("\r\n|\r|\n", -1);
		String[] b = after.split("\r\n|\r|\n", -1);
		int[] same = new int[a.length];
		for (int i = 0; i < same.length; i++) {
			same[i] = -1;
		}
		int max = a.length + b.length;
		int[] v = new int[2 * max + 2];
		List<int[]> trace = new ArrayList<int[]>();
		int found = -1;
		for (int d = 0; d <= max && found < 0; d++) {
			// 되짚어 갈 때 쓰려고 이번 회차 전의 값(가운데 -d..d)만 남깁니다.
			int[] kept = new int[2 * d + 1];
			for (int i = -d; i <= d; i++) {
				kept[i + d] = v[max + i];
			}
			trace.add(kept);
			for (int k = -d; k <= d; k += 2) {
				int x = k == -d || (k != d && v[max + k - 1] < v[max + k + 1]) ? v[max + k + 1] : v[max + k - 1] + 1;
				int y = x - k;
				while (x < a.length && y < b.length && a[x].equals(b[y])) {
					x++;
					y++;
				}
				v[max + k] = x;
				if (x >= a.length && y >= b.length) {
					found = d;
					break;
				}
			}
		}
		int x = a.length;
		int y = b.length;
		for (int d = found; d > 0; d--) {
			int[] kept = trace.get(d);
			int k = x - y;
			boolean down = k == -d || (k != d && kept[k - 1 + d] < kept[k + 1 + d]);
			int previousK = down ? k + 1 : k - 1;
			int previousX = kept[previousK + d];
			int previousY = previousX - previousK;
			while (x > previousX && y > previousY && a[x - 1].equals(b[y - 1])) {
				same[--x] = --y;
			}
			x = previousX;
			y = previousY;
		}
		while (x > 0 && y > 0) {
			same[--x] = --y;
		}
		return new LineMap(same, b.length);
	}

	/** 원본의 line~endLine(1부터)에 해당하는 새 내용의 구간 {시작, 끝}입니다. */
	int[] range(int line, int endLine) {
		return new int[] { map(line, true), Math.max(map(line, true), map(endLine, false)) };
	}

	private int map(int line, boolean start) {
		int index = Math.max(0, Math.min(line - 1, same.length - 1));
		if (same[index] >= 0) {
			return same[index] + 1;
		}
		int step = start ? -1 : 1;
		int i = index;
		while (i >= 0 && i < same.length && same[i] < 0) {
			i += step;
		}
		if (start) {
			return i < 0 ? 1 : Math.min(same[i] + 2, size);
		}
		return i >= same.length ? size : Math.max(same[i], 1);
	}

}
