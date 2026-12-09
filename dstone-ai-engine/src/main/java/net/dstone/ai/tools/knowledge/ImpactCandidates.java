package net.dstone.ai.tools.knowledge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * <pre>
 * dstone-knowledge 영향도 결과 여러 개를 모아 "판정할 후보 묶음"으로 바꿉니다. KnowledgeImpactTool이 씁니다.
 * 서버를 부르지 않는 순수 계산이라 따로 시험할 수 있습니다.
 *
 * 묶는 단위:
 *   ENTRY   진입점(주소·거래)을 처리하는 클래스 하나. 그 클래스의 진입점, 그 진입점을 부르는 화면,
 *           진입점에서 대상까지 내려가는 길의 메소드가 한 묶음입니다. 사람이 "기능 하나"로 보는 단위와 가깝습니다.
 *   SCREEN  진입점을 거치지 않고 닿은 화면 하나(화면 코드가 직접 부르는 경우 등)
 *   CLASS   진입점까지 닿지 않은 메소드의 클래스 하나(배치, 공통 모듈 등)
 * 아래쪽 공통 메소드는 여러 진입점 묶음에 겹쳐 들어갈 수 있습니다. 판정은 묶음마다 하므로 겹쳐도 됩니다.
 *
 * 묶음마다 남기는 것: 가장 짧은 거리, 가장 높은 신뢰도, 어느 변경 대상(T-ID)에서 왔는지, 진입점·화면·메소드·파일, 근거 길 하나.
 * 변경 대상인 메소드 자신은 후보에서 뺍니다. 파일이 모두 이미 고칠 파일이면 "이미 변경 대상"으로 두고 판정하지 않습니다.
 *
 * 판정 순서: 거리가 가까운 것 → 신뢰도가 높은 것 → 이름 순. 실제로 고쳐야 하는 곳은 대개 대상을 직접 쓰는 곳(거리 0~1)이기 때문입니다.
 * 상한(maxGroups)을 넘거나, LOW 묶음이 LOW 상한(maxLowGroups)을 넘으면 판정하지 않고 "미판정"으로 남깁니다. 숨기지 않습니다.
 * </pre>
 */
final class ImpactCandidates {

	static final int HIGH = 3;
	static final int MEDIUM = 2;
	static final int LOW = 1;

	/** 묶음 하나에 적는 메소드 수. 넘으면 "외 n개"로 줄입니다 */
	private static final int MAX_METHODS_IN_BRIEF = 12;

	/** 후보 묶음 하나 */
	static final class Group {
		final String key;
		final String kind;
		final String title;
		int depth = Integer.MAX_VALUE;
		int conf = 0;
		final Set<String> targets = new LinkedHashSet<String>();
		final Set<String> via = new LinkedHashSet<String>();
		final Set<String> endpoints = new LinkedHashSet<String>();
		final Set<String> screens = new LinkedHashSet<String>();
		final Set<String> methods = new LinkedHashSet<String>();
		final Set<String> files = new LinkedHashSet<String>();
		/** 이 묶음에 든 메소드의 클래스 */
		final Set<String> owners = new LinkedHashSet<String>();
		/** 근거 길(가장 짧은 거리에서 처음 본 것) */
		String chain;
		int chainDepth = Integer.MAX_VALUE;
		String id;
		boolean judge;
		/** 판정하지 않는 이유(이미 변경 대상, 상한). 판정하면 null */
		String skip;

		Group(String key, String kind, String title) {
			this.key = key;
			this.kind = kind;
			this.title = title;
		}

		void reach(int depth, int conf) {
			this.depth = Math.min(this.depth, depth);
			this.conf = Math.max(this.conf, conf);
		}

		/** 다른 묶음의 내용을 이 묶음에 합칩니다 */
		void absorb(Group other) {
			this.reach(other.depth, other.conf);
			this.targets.addAll(other.targets);
			this.via.addAll(other.via);
			this.endpoints.addAll(other.endpoints);
			this.screens.addAll(other.screens);
			this.methods.addAll(other.methods);
			this.files.addAll(other.files);
			this.owners.addAll(other.owners);
			if (other.chain != null && other.chainDepth < this.chainDepth) {
				this.chain = other.chain;
				this.chainDepth = other.chainDepth;
			}
		}
	}

	private final Map<String, Group> groups = new LinkedHashMap<String, Group>();

	/** 변경 대상인 메소드 ID. 후보에서 뺍니다 */
	private final Set<String> targetMethodIds = new LinkedHashSet<String>();

	/** 변경 대상인 메소드 ID를 알립니다(METHOD 대상을 풀어 얻은 것) */
	void excludeMethod(String methodId) {
		if (methodId != null) {
			this.targetMethodIds.add(methodId);
		}
	}

	/**
	 * <pre>
	 * 영향도 결과 하나(GET /api/revisions/{리비전}/impact 의 답)를 묶음에 더합니다.
	 * </pre>
	 *
	 * @param targetId 이 결과를 만든 변경 대상 ID(T-01)
	 * @param viaText  사람이 읽을 출발 설명(예: "T-01 TABLE JI_ED_AMT_DUE 읽는 곳")
	 * @param impact   영향도 결과
	 */
	void add(String targetId, String viaText, JsonNode impact) {
		// 노드 이름: 근거 길의 id를 사람이 읽을 이름으로 바꿀 때 씁니다
		Map<String, String> names = new HashMap<String, String>();
		JsonNode nodes = impact.path("nodes");
		Iterator<String> it = nodes.fieldNames();
		while (it.hasNext()) {
			String id = it.next();
			names.put(id, nodes.path(id).path("name").asText(""));
		}
		// 메소드 ID → 이름·파일·줄
		Map<String, JsonNode> methodRows = new HashMap<String, JsonNode>();
		JsonNode methods = impact.path("methods");
		for (int i = 0; i < methods.size(); i++) {
			JsonNode row = methods.get(i);
			methodRows.put(row.path("methodId").asText(), row);
			if (!names.containsKey(row.path("methodId").asText())) {
				names.put(row.path("methodId").asText(), row.path("method").asText(""));
			}
		}

		// 1) 진입점: 처리하는 클래스로 묶는다
		Map<String, String> handlerOwner = new HashMap<String, String>();
		Set<String> onChain = new LinkedHashSet<String>();
		JsonNode endpoints = impact.path("endpoints");
		for (int i = 0; i < endpoints.size(); i++) {
			JsonNode row = endpoints.get(i);
			String handler = row.path("handler").asText("");
			String owner = ownerOf(handler);
			if (owner.length() == 0) {
				continue;
			}
			handlerOwner.put(row.path("methodId").asText(), owner);
			Group group = this.group("ENTRY:" + owner, "ENTRY", simpleName(owner));
			int depth = row.path("depth").asInt(0);
			int conf = rank(row.path("confidence").asText());
			this.touch(group, targetId, viaText, depth, conf);
			String type = row.path("endpointType").asText("");
			String method = row.path("httpMethod").asText("");
			group.endpoints.add((type + " " + (method.length() > 0 && !"null".equals(method) ? method + " " : "") + row.path("path").asText("")).trim() + " ← " + handler);
			JsonNode chain = row.path("chain");
			for (int c = 0; c < chain.size(); c++) {
				String id = chain.get(c).path("id").asText();
				onChain.add(id);
				this.addMethod(group, id, methodRows, names);
			}
			this.keepChain(group, depth, chainText(chain, names));
		}

		// 2) 화면: 그 화면이 부르는 진입점의 묶음에 붙인다. 진입점을 거치지 않았으면 화면 하나가 묶음이다
		JsonNode screens = impact.path("screens");
		for (int i = 0; i < screens.size(); i++) {
			JsonNode row = screens.get(i);
			String path = row.path("path").asText("");
			if (path.length() == 0) {
				continue;
			}
			String owner = null;
			JsonNode chain = row.path("chain");
			for (int c = 0; c < chain.size() && owner == null; c++) {
				owner = handlerOwner.get(chain.get(c).path("id").asText());
			}
			Group group = owner != null ? this.group("ENTRY:" + owner, "ENTRY", simpleName(owner))
				: this.group("SCREEN:" + path, "SCREEN", path);
			int depth = row.path("depth").asInt(0);
			this.touch(group, targetId, viaText, depth, rank(row.path("confidence").asText()));
			String screenName = row.path("screenName").asText("");
			group.screens.add(path + (screenName.length() > 0 && !"null".equals(screenName) ? " (" + screenName + ")" : ""));
			group.files.add(path);
			for (int c = 0; c < chain.size(); c++) {
				String id = chain.get(c).path("id").asText();
				onChain.add(id);
				this.addMethod(group, id, methodRows, names);
			}
			this.keepChain(group, depth, chainText(chain, names));
		}

		// 3) 진입점까지 닿지 않은 메소드: 클래스로 묶는다(진입점 묶음과 같은 클래스면 그 묶음에)
		for (int i = 0; i < methods.size(); i++) {
			JsonNode row = methods.get(i);
			String id = row.path("methodId").asText();
			if (onChain.contains(id) || this.targetMethodIds.contains(id)) {
				continue;
			}
			String owner = ownerOf(row.path("method").asText(""));
			if (owner.length() == 0) {
				continue;
			}
			Group group = this.groups.containsKey("ENTRY:" + owner) ? this.groups.get("ENTRY:" + owner)
				: this.group("CLASS:" + owner, "CLASS", simpleName(owner));
			int depth = row.path("depth").asInt(0);
			this.touch(group, targetId, viaText, depth, rank(row.path("confidence").asText()));
			this.addMethod(group, id, methodRows, names);
		}
	}

	/**
	 * <pre>
	 * 묶음에 ID를 매기고 판정할 것을 고릅니다.
	 * </pre>
	 *
	 * @param changingFiles 이미 고칠 파일(절대경로나 상대경로). 묶음의 파일이 모두 여기 있으면 판정하지 않습니다
	 * @param maxGroups     판정할 묶음 수 상한
	 * @param maxLowGroups  그 가운데 LOW 묶음 수 상한
	 * @return 정렬한 묶음 전체(판정 여부는 judge, 안 하는 이유는 skip)
	 */
	List<Group> finish(Set<String> changingFiles, int maxGroups, int maxLowGroups) {
		this.mergeClasses();
		List<Group> sorted = new ArrayList<Group>(this.groups.values());
		Collections.sort(sorted, new Comparator<Group>() {
			@Override
			public int compare(Group a, Group b) {
				if (a.depth != b.depth) {
					return a.depth < b.depth ? -1 : 1;
				}
				if (a.conf != b.conf) {
					return a.conf > b.conf ? -1 : 1;
				}
				return a.key.compareTo(b.key);
			}
		});
		int judged = 0;
		int lowJudged = 0;
		for (int i = 0; i < sorted.size(); i++) {
			Group group = sorted.get(i);
			group.id = "C-" + (i + 1 < 10 ? "0" : "") + (i + 1);
			if (allChanging(group.files, changingFiles)) {
				group.skip = "이미 변경 대상";
			} else if (judged >= maxGroups) {
				group.skip = "판정 상한(" + maxGroups + "묶음)을 넘음";
			} else if (group.conf <= LOW && lowJudged >= maxLowGroups) {
				group.skip = "LOW 판정 상한(" + maxLowGroups + "묶음)을 넘음";
			} else {
				group.judge = true;
				judged++;
				if (group.conf <= LOW) {
					lowJudged++;
				}
			}
		}
		return sorted;
	}

	/** 판정 Agent와 문서가 읽을 묶음 설명(Markdown 몇 줄) */
	static String brief(Group group) {
		StringBuilder sb = new StringBuilder();
		sb.append("### ").append(group.id).append(' ').append(group.title).append(" (").append(kindName(group.kind)).append(", 거리 ")
			.append(group.depth).append(", 신뢰도 ").append(confName(group.conf)).append(")\n");
		sb.append("- 닿은 길: ").append(String.join(" / ", group.via)).append('\n');
		appendList(sb, "진입점", group.endpoints, MAX_METHODS_IN_BRIEF);
		appendList(sb, "화면", group.screens, MAX_METHODS_IN_BRIEF);
		appendList(sb, "메소드", group.methods, MAX_METHODS_IN_BRIEF);
		if (group.chain != null) {
			sb.append("- 근거 길(가장 가까운 것): ").append(group.chain).append('\n');
		}
		return sb.toString();
	}

	static String confName(int conf) {
		return conf >= HIGH ? "HIGH" : conf == MEDIUM ? "MEDIUM" : "LOW";
	}

	static int rank(String confidence) {
		if ("HIGH".equalsIgnoreCase(confidence)) {
			return HIGH;
		}
		if ("MEDIUM".equalsIgnoreCase(confidence)) {
			return MEDIUM;
		}
		return LOW;
	}

	/** 묶음의 파일이 모두 고칠 파일에 들어 있나. 경로 모양(절대/상대, \ /)이 달라도 끝이 맞으면 같은 파일로 봅니다 */
	static boolean allChanging(Set<String> files, Set<String> changingFiles) {
		if (files.isEmpty() || changingFiles == null || changingFiles.isEmpty()) {
			return false;
		}
		for (String file : files) {
			boolean found = false;
			String rel = normalize(file);
			for (String changing : changingFiles) {
				String abs = normalize(changing);
				if (abs.equals(rel) || abs.endsWith("/" + rel) || rel.endsWith("/" + abs)) {
					found = true;
					break;
				}
			}
			if (!found) {
				return false;
			}
		}
		return true;
	}

	/**
	 * <pre>
	 * 클래스 묶음을 그 클래스를 쓰는 진입점 묶음에 합칩니다.
	 * 근거 길은 진입점마다 하나뿐이라, 같은 DAO의 다른 메소드가 클래스 묶음으로 따로 남습니다(HI-Japan에서 JABA1110D와 JABA1110M이 갈림).
	 * 그 클래스가 정확히 한 진입점 묶음의 길에 나오면 그 기능의 일부로 보고 합칩니다.
	 * 여러 진입점 묶음에 나오는 공통 클래스는 합치지 않습니다. 하나에 합치면 다른 기능의 판정에서 가려지기 때문입니다.
	 * </pre>
	 */
	private void mergeClasses() {
		List<String> keys = new ArrayList<String>(this.groups.keySet());
		for (int i = 0; i < keys.size(); i++) {
			Group group = this.groups.get(keys.get(i));
			if (group == null || !"CLASS".equals(group.kind)) {
				continue;
			}
			String owner = group.key.substring("CLASS:".length());
			Group home = null;
			int count = 0;
			for (Group entry : this.groups.values()) {
				if ("ENTRY".equals(entry.kind) && entry.owners.contains(owner)) {
					home = entry;
					count++;
				}
			}
			if (count == 1) {
				home.absorb(group);
				this.groups.remove(group.key);
			}
		}
	}

	/* ---------------- 안쪽 도우미 ---------------- */

	private Group group(String key, String kind, String title) {
		Group group = this.groups.get(key);
		if (group == null) {
			group = new Group(key, kind, title);
			this.groups.put(key, group);
		}
		return group;
	}

	private void touch(Group group, String targetId, String viaText, int depth, int conf) {
		group.reach(depth, conf);
		group.targets.add(targetId);
		group.via.add(viaText);
	}

	private void keepChain(Group group, int depth, String chain) {
		if (chain != null && chain.length() > 0 && depth < group.chainDepth) {
			group.chainDepth = depth;
			group.chain = chain;
		}
	}

	/** 메소드 하나를 묶음에 적습니다. 파일 노드(F…)와 변경 대상 메소드는 적지 않습니다 */
	private void addMethod(Group group, String id, Map<String, JsonNode> methodRows, Map<String, String> names) {
		if (id == null || id.startsWith("F") || this.targetMethodIds.contains(id)) {
			return;
		}
		JsonNode row = methodRows.get(id);
		String owner = ownerOf(row != null ? row.path("method").asText("") : names.get(id));
		if (owner.length() > 0) {
			group.owners.add(owner);
		}
		if (row != null) {
			String path = row.path("path").asText("");
			group.methods.add(row.path("method").asText("") + " (" + path + ":" + row.path("lineStart").asInt(0) + ")");
			if (path.length() > 0) {
				group.files.add(path);
			}
		} else if (names.containsKey(id) && names.get(id).length() > 0) {
			group.methods.add(names.get(id));
		}
	}

	/** 근거 길을 "화면 → 메소드 → … (파일:줄)" 한 줄로 */
	static String chainText(JsonNode chain, Map<String, String> names) {
		List<String> parts = new ArrayList<String>();
		for (int c = 0; c < chain.size(); c++) {
			JsonNode node = chain.get(c);
			String id = node.path("id").asText();
			JsonNode evidence = node.path("evidence");
			String name = names.containsKey(id) && names.get(id).length() > 0 ? names.get(id)
				: evidence.path("path").asText(id);
			String at = evidence.isMissingNode() || evidence.isNull() ? "" : " (" + evidence.path("path").asText("") + ":" + evidence.path("line").asInt(0) + ")";
			parts.add(name + at);
		}
		return String.join(" → ", parts);
	}

	static String ownerOf(String method) {
		int hash = method == null ? -1 : method.indexOf('#');
		return hash > 0 ? method.substring(0, hash) : "";
	}

	static String simpleName(String fqn) {
		int dot = fqn.lastIndexOf('.');
		return dot >= 0 ? fqn.substring(dot + 1) : fqn;
	}

	private static String kindName(String kind) {
		return "ENTRY".equals(kind) ? "진입점 묶음" : "SCREEN".equals(kind) ? "화면" : "클래스";
	}

	private static void appendList(StringBuilder sb, String label, Set<String> values, int max) {
		if (values.isEmpty()) {
			return;
		}
		sb.append("- ").append(label).append(":\n");
		int i = 0;
		for (String value : values) {
			if (i == max) {
				sb.append("  - 외 ").append(values.size() - max).append("개\n");
				break;
			}
			sb.append("  - ").append(value).append('\n');
			i++;
		}
	}

	private static String normalize(String path) {
		String p = path == null ? "" : path.trim().replace('\\', '/');
		while (p.startsWith("./")) {
			p = p.substring(2);
		}
		return p;
	}
}
