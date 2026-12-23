package net.dstone.ai.tools.db;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <pre>
 * 조회가 "없는 테이블·열"로 실패했을 때 길을 알려 줄 재료를 고릅니다(DbQueryTool). DB에 접속하지 않는 계산만 합니다.
 * </pre>
 */
final class DbSuggest {

	/** FROM·JOIN 뒤의 테이블 이름과 별칭입니다. FROM a, b 처럼 쉼표로 잇는 것은 첫 테이블만 읽습니다. */
	private static final Pattern FROM_TABLE = Pattern.compile("(?i)\\b(?:from|join)\\s+([A-Za-z_][\\w$.`\"]*)(?:\\s+(?:as\\s+)?([A-Za-z_]\\w*))?");

	/** 별칭 자리에 올 수 없는 낱말 */
	private static final List<String> NOT_ALIAS = List.of("where", "join", "left", "right", "inner", "outer", "full", "cross", "on", "using", "group",
		"order", "having", "limit", "union", "natural", "fetch", "offset", "for", "window", "minus", "intersect", "except", "connect", "start");

	private DbSuggest() {
	}

	/**
	 * SQL의 FROM·JOIN에 적힌 테이블입니다. 키는 별칭(별칭이 없으면 테이블 이름)의 소문자, 값은 테이블 이름입니다.
	 *
	 * @param sql 조회 문장
	 */
	static Map<String, String> tablesOf(String sql) {
		Map<String, String> tables = new LinkedHashMap<String, String>();
		Matcher matcher = FROM_TABLE.matcher(sql == null ? "" : sql);
		while (matcher.find()) {
			String table = matcher.group(1).replace("`", "").replace("\"", "");
			String alias = matcher.group(2);
			if (alias == null || NOT_ALIAS.contains(alias.toLowerCase(Locale.ROOT))) {
				alias = table.substring(table.lastIndexOf('.') + 1);
			}
			tables.put(alias.toLowerCase(Locale.ROOT), table);
		}
		return tables;
	}

	/**
	 * <pre>
	 * 틀린 이름과 비슷한 이름을 고릅니다. 틀린 이름을 _로 나눈 낱말이 많이 들어 있는 것이 먼저이고, 같으면 고친 글자 수(편집 거리)가 적은 것이 먼저입니다.
	 * 낱말이 하나도 겹치지 않으면 편집 거리가 이름 길이의 절반 이하인 것만 고릅니다.
	 * </pre>
	 *
	 * @param wrong      없다고 나온 이름
	 * @param candidates 있는 이름들
	 * @param max        고를 최대 개수
	 */
	static List<String> similar(String wrong, List<String> candidates, int max) {
		final String target = wrong.toLowerCase(Locale.ROOT);
		final Map<String, int[]> scores = new LinkedHashMap<String, int[]>();
		for (String candidate : candidates) {
			String name = candidate.toLowerCase(Locale.ROOT);
			int hits = 0;
			for (String word : target.split("_")) {
				if (word.length() >= 2 && name.contains(word)) {
					hits++;
				}
			}
			int distance = distance(target, name);
			if (hits > 0 || distance <= target.length() / 2) {
				scores.put(candidate, new int[] { hits, distance });
			}
		}
		List<String> picked = new ArrayList<String>(scores.keySet());
		Collections.sort(picked, new Comparator<String>() {
			@Override
			public int compare(String a, String b) {
				int byHits = Integer.compare(scores.get(b)[0], scores.get(a)[0]);
				return byHits != 0 ? byHits : Integer.compare(scores.get(a)[1], scores.get(b)[1]);
			}
		});
		return picked.size() > max ? picked.subList(0, max) : picked;
	}

	/** 한 글자 넣기·빼기·바꾸기를 몇 번 해야 같아지는지 */
	private static int distance(String a, String b) {
		int[] previous = new int[b.length() + 1];
		int[] current = new int[b.length() + 1];
		for (int j = 0; j <= b.length(); j++) {
			previous[j] = j;
		}
		for (int i = 1; i <= a.length(); i++) {
			current[0] = i;
			for (int j = 1; j <= b.length(); j++) {
				int replace = previous[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1);
				current[j] = Math.min(replace, Math.min(previous[j] + 1, current[j - 1] + 1));
			}
			int[] swap = previous;
			previous = current;
			current = swap;
		}
		return previous[b.length()];
	}
}
