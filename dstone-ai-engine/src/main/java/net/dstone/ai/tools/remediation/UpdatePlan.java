package net.dstone.ai.tools.remediation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * <pre>
 * 검출에서 올릴 라이브러리와 버전을 정합니다. 빌드 파일을 고칠 때와 사실을 덧붙일 때가 같은 규칙을 씁니다.
 * </pre>
 */
final class UpdatePlan {

	private UpdatePlan() {
	}

	/**
	 * <pre>
	 * 올리는 라이브러리와 같은 group·같은 버전인 것을 같은 버전으로 올릴 목록에 더합니다. 하나만 올리면 버전이 섞이고,
	 * 점검 도구가 남은 파일에 같은 취약점을 다시 냅니다.
	 * 돌려주는 값은 라이브러리 → 가족 이름(group:지금 버전)입니다. 가족이 아니면 없습니다.
	 * </pre>
	 */
	static Map<String, String> addFamily(Map<String, BuildFileEdit.Update> updates, DependencyTree tree) {
		Map<String, String> families = new LinkedHashMap<String, String>();
		for (BuildFileEdit.Update update : new ArrayList<BuildFileEdit.Update>(updates.values())) {
			int colon = update.component().indexOf(':');
			if (colon < 0 || update.current() == null) {
				continue;
			}
			String group = update.component().substring(0, colon);
			for (String artifact : tree.family(group, update.current())) {
				String component = group + ":" + artifact;
				families.put(component, group + ":" + update.current());
				families.put(update.component(), group + ":" + update.current());
				BuildFileEdit.Update old = updates.get(component);
				if (old == null || ComponentVersions.compare(old.target(), update.target()) < 0) {
					updates.put(component, new BuildFileEdit.Update(component, null, update.current(), update.target(), null));
				}
			}
		}
		return families;
	}

	/**
	 * <pre>
	 * 올릴 버전을 저장소에 배포된 것으로 바꿉니다. 가족은 모두에게 배포된 같은 버전으로 맞춥니다.
	 * 해결 버전 이상으로 배포된 것이 없으면 목록에서 빼고 unpublished에 적습니다. 확인하지 못한 라이브러리는 unknown에 적습니다.
	 * </pre>
	 */
	static List<BuildFileEdit.Update> published(List<BuildFileEdit.Update> updates, Map<String, String> families,
			RepositoryVersions repositories, BuildFiles buildFiles, boolean allowMajor, Set<String> unknown,
			List<Map<String, Object>> unpublished) {
		Map<String, List<BuildFileEdit.Update>> groups = new LinkedHashMap<String, List<BuildFileEdit.Update>>();
		for (BuildFileEdit.Update update : updates) {
			String family = families.get(update.component());
			String key = family == null ? update.component() : family;
			if (!groups.containsKey(key)) {
				groups.put(key, new ArrayList<BuildFileEdit.Update>());
			}
			groups.get(key).add(update);
		}
		Map<String, BuildFileEdit.Update> chosen = new LinkedHashMap<String, BuildFileEdit.Update>();
		for (List<BuildFileEdit.Update> members : groups.values()) {
			boolean npm = members.get(0).purl() != null && members.get(0).purl().startsWith("pkg:npm/");
			String target = members.get(0).target();
			// 저장소에서 찾을 이름 → 빌드 파일에서 쓰는 이름
			Map<String, String> names = new LinkedHashMap<String, String>();
			for (BuildFileEdit.Update member : members) {
				if (ComponentVersions.compare(member.target(), target) > 0) {
					target = member.target();
				}
				String name = member.component();
				if (!npm && name.indexOf(':') < 0 && buildFiles.groupOf(name) != null) {
					name = buildFiles.groupOf(name) + ":" + name;
				}
				names.put(name, member.component());
			}
			RepositoryVersions.Choice choice = repositories.choose(new ArrayList<String>(names.keySet()), npm, members.get(0).current(),
					target, allowMajor);
			for (String name : choice.unknown()) {
				unknown.add(names.get(name));
			}
			for (BuildFileEdit.Update member : members) {
				if (choice.version() != null) {
					chosen.put(member.component(), new BuildFileEdit.Update(member.component(), member.purl(), member.current(),
							choice.version(), member.fileName()));
					continue;
				}
				Map<String, Object> item = new LinkedHashMap<String, Object>();
				item.put("component", member.component());
				item.put("from", member.current());
				item.put("to", target);
				item.put("reason", "noPublishedFix");
				if (choice.highest() != null) {
					item.put("highestPublished", choice.highest());
				}
				unpublished.add(item);
			}
		}
		// 빌드 파일을 고치는 순서는 처음 목록을 따릅니다.
		List<BuildFileEdit.Update> result = new ArrayList<BuildFileEdit.Update>();
		for (BuildFileEdit.Update update : updates) {
			if (chosen.containsKey(update.component())) {
				result.add(chosen.get(update.component()));
			}
		}
		return result;
	}

	/** 모든 출처를 봐도 올릴 버전을 정하지 못한 라이브러리 검출입니다. */
	static boolean hasNoFixVersion(Map<String, Object> facts) {
		return facts == null || facts.get("componentFixVersion") == null;
	}

	/** 라이브러리마다 가장 높은 해결 버전 하나로 모읍니다. */
	static void collect(Finding finding, boolean allowMajor, Map<String, BuildFileEdit.Update> updates,
			Map<String, String> skipped) {
		Map<String, Object> facts = finding.facts();
		// 이미 해결판이 설치되는 검출은 올릴 까닭이 없습니다. 같은 라이브러리의 다른 검출이 올려야 하면 그쪽을 따릅니다.
		if (facts != null && Boolean.TRUE.equals(facts.get("lockedFixed"))) {
			if (!updates.containsKey(finding.component()) && !skipped.containsKey(finding.component())) {
				skipped.put(finding.component(), "alreadyFixed");
			}
			return;
		}
		Object target = facts == null ? null : facts.get("componentFixVersion");
		String reason = null;
		if (hasNoFixVersion(facts)) {
			reason = "noFixVersion";
		} else if (Boolean.TRUE.equals(facts.get("componentFixAbove"))) {
			reason = "noExactVersion";
		} else if (Boolean.TRUE.equals(facts.get("componentMajorChange")) && !allowMajor) {
			reason = "majorChange";
		}
		if (reason != null) {
			skipped.put(finding.component(), reason);
			return;
		}
		skipped.remove(finding.component(), "alreadyFixed");
		BuildFileEdit.Update old = updates.get(finding.component());
		if (old == null || ComponentVersions.compare(old.target(), target.toString()) < 0) {
			updates.put(finding.component(), new BuildFileEdit.Update(finding.component(), finding.purl(), finding.componentVersion(),
					target.toString(), finding.file()));
		}
	}

}
