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
import java.util.regex.Pattern;
import java.util.regex.Matcher;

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
 *   SHARED  두 개 이상의 진입점·화면 묶음이 거치는 메소드(공통 메소드)의 클래스 하나
 *   CLASS   진입점까지 닿지 않은 메소드의 클래스 하나(배치, 공통 모듈 등)
 *
 * 공통 메소드는 공통 메소드 묶음으로 옮기고, 진입점 묶음에는 "공통 메소드는 C-xx에서 판정"만 남깁니다.
 * 겹친 채로 두었더니 판정 Agent가 같은 공통 메소드를 진입점마다 따로 읽었고, 그 결론이 회마다 다른 묶음에 붙었습니다.
 * 정작 그 클래스의 묶음엔 진입점이 없는 다른 메소드만 남아 '회귀만'이 나왔습니다(HI-Japan GAP-05 측정, 2026-12-09).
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

	/** 메소드 한 줄: 클래스#메소드(인자) (경로:줄) */
	private static final Pattern METHOD_TEXT = Pattern.compile("^([^#]+)#(.+) \\((.+):(\\d+)\\)$");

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
		/** 변경 대상을 직접 쓰는 메소드와 그 까닭(finish에서 채움) */
		final Set<String> directs = new LinkedHashSet<String>();
		/** 바뀌는 칸의 값에 따라 동작이 갈리는 줄과, 값을 읽기만 하는 줄(finish에서 채움) */
		final Set<String> conditions = new LinkedHashSet<String>();
		final Set<String> valueReads = new LinkedHashSet<String>();
		/** 이 묶음에 든 메소드 ID. methods·files는 finish에서 이것으로 채웁니다 */
		final Set<String> methodIds = new LinkedHashSet<String>();
		/** 화면 파일 */
		final Set<String> screenFiles = new LinkedHashSet<String>();
		/** 이 묶음이 거치는 공통 메소드 묶음의 key */
		final Set<String> sharedKeys = new LinkedHashSet<String>();
		/** 공통 메소드 묶음일 때, 그 메소드를 거치는 묶음의 key */
		final Set<String> usedBy = new LinkedHashSet<String>();
		/** sharedKeys·usedBy를 "C-03 이름"으로 바꾼 것(finish에서 채움) */
		final List<String> sharedRefs = new ArrayList<String>();
		final List<String> usedByRefs = new ArrayList<String>();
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
			this.methodIds.addAll(other.methodIds);
			this.screenFiles.addAll(other.screenFiles);
			this.sharedKeys.addAll(other.sharedKeys);
			this.usedBy.addAll(other.usedBy);
			this.owners.addAll(other.owners);
			if (other.chain != null && other.chainDepth < this.chainDepth) {
				this.chain = other.chain;
				this.chainDepth = other.chainDepth;
			}
		}
	}

	private final Map<String, Group> groups = new LinkedHashMap<String, Group>();

	/** 메소드 ID → 문서에 적을 글, 파일, 클래스, 가장 짧은 거리, 가장 높은 신뢰도 */
	private final Map<String, String> methodText = new HashMap<String, String>();
	private final Map<String, String> methodPath = new HashMap<String, String>();
	private final Map<String, String> methodOwner = new HashMap<String, String>();
	private final Map<String, Integer> methodDepth = new HashMap<String, Integer>();
	private final Map<String, Integer> methodConf = new HashMap<String, Integer>();

	/** 판정 Agent가 이 이름으로 찾아 하나씩 답한다(sm-impact-judge-agent의 conditions) */
	static final String CONDITION_TITLE = "바뀌는 칸의 값에 따라 동작이 갈리는 곳";

	/** 메소드 ID → 어느 변경 대상을 어떻게 직접 쓰는지. 예) T-02 COLUMN T.STATUS: a.Dao.find 실행 · 테이블 읽기 */
	private final Map<String, Set<String>> directUses = new HashMap<String, Set<String>>();

	/** 메소드 ID → 바뀌는 칸의 값에 따라 동작이 갈리는 줄. 예) PersonMapper.xml:13 `AND D.STATUS = '30'` ← T-02 COLUMN T.STATUS */
	private final Map<String, Set<String>> conditions = new HashMap<String, Set<String>>();

	/** 메소드 ID → 바뀌는 칸의 값을 읽는 줄(그 줄에서 견주지는 않는다) */
	private final Map<String, Set<String>> valueReads = new HashMap<String, Set<String>>();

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
			String startVia = row.path("startVia").asText("");
			if (row.path("depth").asInt(-1) == 0 && startVia.length() > 0) {
				Set<String> uses = this.directUses.get(row.path("methodId").asText());
				if (uses == null) {
					uses = new LinkedHashSet<String>();
					this.directUses.put(row.path("methodId").asText(), uses);
				}
				uses.add(viaText + ": " + startVia);
			}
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
				this.addMethod(group, id, methodRows, names, depth, conf);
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
			int conf = rank(row.path("confidence").asText());
			this.touch(group, targetId, viaText, depth, conf);
			String screenName = row.path("screenName").asText("");
			group.screens.add(path + (screenName.length() > 0 && !"null".equals(screenName) ? " (" + screenName + ")" : ""));
			group.screenFiles.add(path);
			for (int c = 0; c < chain.size(); c++) {
				String id = chain.get(c).path("id").asText();
				onChain.add(id);
				this.addMethod(group, id, methodRows, names, depth, conf);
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
			int conf = rank(row.path("confidence").asText());
			this.touch(group, targetId, viaText, depth, conf);
			this.addMethod(group, id, methodRows, names, depth, conf);
		}
	}

	/**
	 * <pre>
	 * 바뀌는 칸의 값에 따라 동작이 갈리는 곳(GET /api/revisions/{리비전}/column-conditions 의 답)을 더합니다.
	 * 이름이 같은 다른 클래스의 값을 읽는 곳이 섞여 오므로, 같은 칸의 영향도에 나온 메소드의 것만 받습니다.
	 * </pre>
	 *
	 * @param impact 같은 칸의 영향도 결과
	 */
	void addConditions(String viaText, JsonNode impact, JsonNode found) {
		Set<String> reached = new LinkedHashSet<String>();
		JsonNode methods = impact.path("methods");
		for (int i = 0; i < methods.size(); i++) {
			reached.add(methods.get(i).path("methodId").asText());
		}
		JsonNode sql = found.path("sql");
		for (int i = 0; i < sql.size(); i++) {
			JsonNode ids = sql.get(i).path("methodIds");
			for (int k = 0; k < ids.size(); k++) {
				keepLine(this.conditions, reached, ids.get(k).asText(), sql.get(i), viaText);
			}
		}
		JsonNode java = found.path("java");
		for (int i = 0; i < java.size(); i++) {
			JsonNode row = java.get(i);
			keepLine(row.path("compares").asBoolean() ? this.conditions : this.valueReads, reached, row.path("methodId").asText(), row, viaText);
		}
	}

	private static void keepLine(Map<String, Set<String>> map, Set<String> reached, String methodId, JsonNode row, String viaText) {
		if (!reached.contains(methodId)) {
			return;
		}
		Set<String> lines = map.get(methodId);
		if (lines == null) {
			lines = new LinkedHashSet<String>();
			map.put(methodId, lines);
		}
		String path = row.path("path").asText("");
		lines.add(path.substring(path.lastIndexOf('/') + 1) + ":" + row.path("line").asText() + " `" + row.path("text").asText("") + "` (" + path + ") ← " + viaText);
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
		this.extractShared();
		this.mergeClasses();
		this.fillMethods();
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
		// 공통 메소드 묶음과 그것을 거치는 묶음이 서로를 ID로 가리키게 한다
		for (int i = 0; i < sorted.size(); i++) {
			Group group = sorted.get(i);
			for (String key : group.sharedKeys) {
				group.sharedRefs.add(this.refOf(key));
			}
			for (String key : group.usedBy) {
				group.usedByRefs.add(this.refOf(key));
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
		// 분석이 이미 아는 사실이다. 메소드 목록에만 섞어 두었더니 판정 Agent가 진입점만 읽고 끝냈다(2026-12-20)
		appendList(sb, CONDITION_TITLE, group.conditions);
		appendList(sb, "바뀌는 칸의 값을 읽는 줄(그 줄에서 견주지는 않음)", group.valueReads);
		appendList(sb, "변경 대상을 직접 쓰는 메소드", group.directs);
		appendList(sb, "진입점", group.endpoints);
		appendList(sb, "화면", group.screens);
		appendList(sb, "메소드(클래스마다 한 줄, 변경 대상에 가까운 것부터. 이름 뒤 숫자는 줄)", byOwner(group.methods));
		if (!group.sharedRefs.isEmpty()) {
			sb.append("- 거치는 공통 메소드(따로 판정하는 묶음): ").append(String.join(", ", group.sharedRefs)).append('\n');
		}
		if (!group.usedByRefs.isEmpty()) {
			sb.append("- 이 공통 메소드를 거치는 묶음: ").append(String.join(", ", group.usedByRefs)).append('\n');
		}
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
			// 같은 클래스의 공통 메소드 묶음이 있으면 거기에 합친다(그 클래스를 한 번에 본다)
			Group shared = this.groups.get("SHARED:" + owner);
			if (shared != null) {
				shared.absorb(group);
				this.groups.remove(group.key);
				continue;
			}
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

	/**
	 * <pre>
	 * 두 개 이상의 진입점·화면 묶음이 거치는 메소드를 클래스별 공통 메소드 묶음으로 옮깁니다.
	 * 옮긴 메소드는 원래 묶음에서 빼고, 원래 묶음에는 공통 메소드 묶음의 key만 남깁니다.
	 * 공통 메소드 묶음은 거치는 묶음들의 출발(변경 대상)과 가장 가까운 근거 길을 물려받습니다.
	 * </pre>
	 */
	private void extractShared() {
		// 메소드 ID → 그 메소드가 든 진입점·화면 묶음
		Map<String, List<Group>> usersOf = new LinkedHashMap<String, List<Group>>();
		for (Group group : this.groups.values()) {
			if (!"ENTRY".equals(group.kind) && !"SCREEN".equals(group.kind)) {
				continue;
			}
			for (String id : group.methodIds) {
				List<Group> users = usersOf.get(id);
				if (users == null) {
					users = new ArrayList<Group>();
					usersOf.put(id, users);
				}
				users.add(group);
			}
		}
		Set<Group> changed = new LinkedHashSet<Group>();
		for (Map.Entry<String, List<Group>> entry : usersOf.entrySet()) {
			String id = entry.getKey();
			List<Group> users = entry.getValue();
			String owner = this.methodOwner.containsKey(id) ? this.methodOwner.get(id) : "";
			if (users.size() < 2 || owner.length() == 0) {
				continue;
			}
			Group shared = this.group("SHARED:" + owner, "SHARED", simpleName(owner));
			shared.methodIds.add(id);
			shared.owners.add(owner);
			shared.reach(this.methodDepth.get(id).intValue(), this.methodConf.get(id).intValue());
			for (int i = 0; i < users.size(); i++) {
				Group user = users.get(i);
				user.methodIds.remove(id);
				user.sharedKeys.add(shared.key);
				shared.usedBy.add(user.key);
				shared.targets.addAll(user.targets);
				shared.via.addAll(user.via);
				this.keepChain(shared, user.chainDepth, user.chain);
				changed.add(user);
			}
		}
		// 메소드를 뺀 묶음은 클래스 목록을 다시 만든다(mergeClasses가 이것으로 합칠 곳을 찾는다)
		for (Group group : changed) {
			group.owners.clear();
			for (String id : group.methodIds) {
				String owner = this.methodOwner.get(id);
				if (owner != null && owner.length() > 0) {
					group.owners.add(owner);
				}
			}
		}
	}

	/** methodIds로 문서에 적을 메소드와 파일을 채웁니다 */
	private void fillMethods() {
		for (Group group : this.groups.values()) {
			group.methods.clear();
			group.files.clear();
			group.directs.clear();
			group.conditions.clear();
			group.valueReads.clear();
			group.files.addAll(group.screenFiles);
			for (String id : this.nearestFirst(group.methodIds)) {
				group.methods.add(this.methodText.get(id));
				if (this.directUses.containsKey(id)) {
					group.directs.add(this.methodText.get(id) + " ← " + String.join(" / ", this.directUses.get(id)));
				}
				if (this.conditions.containsKey(id)) {
					group.conditions.addAll(this.conditions.get(id));
				}
				if (this.valueReads.containsKey(id)) {
					group.valueReads.addAll(this.valueReads.get(id));
				}
				String path = this.methodPath.get(id);
				if (path != null && path.length() > 0) {
					group.files.add(path);
				}
			}
		}
	}

	/** 변경 대상에 가까운 메소드부터. 거리가 같으면 들어온 차례 그대로입니다 */
	private List<String> nearestFirst(Set<String> methodIds) {
		final Map<String, Integer> depths = this.methodDepth;
		List<String> sorted = new ArrayList<String>(methodIds);
		Collections.sort(sorted, new Comparator<String>() {
			@Override
			public int compare(String a, String b) {
				return depths.get(a).compareTo(depths.get(b));
			}
		});
		return sorted;
	}

	/** 묶음 key → "C-03 이름" */
	private String refOf(String key) {
		Group group = this.groups.get(key);
		return group == null ? key : group.id + " " + group.title;
	}

	/**
	 * <pre>
	 * 메소드를 클래스(파일)마다 한 줄로 모읍니다. 하나도 빼지 않습니다.
	 * 앞쪽 12개만 적고 "외 n개"로 줄였더니, 새 상태값을 거르는 SQL이 잘린 쪽에 있어 판정 Agent가 보지 못했습니다(2026-12-20).
	 * 경로를 한 번만 적어 전부 적어도 글이 크게 길어지지 않습니다.
	 *
	 * "a.B#run(String) (src/a/B.java:12)" 둘 → "a.B (src/a/B.java): run(String):12, stop():30"
	 * </pre>
	 */
	private static Set<String> byOwner(Set<String> methods) {
		Map<String, StringBuilder> lines = new LinkedHashMap<String, StringBuilder>();
		for (String method : methods) {
			Matcher matcher = METHOD_TEXT.matcher(method);
			String head = matcher.matches() ? matcher.group(1) + " (" + matcher.group(3) + ")" : method;
			StringBuilder line = lines.get(head);
			if (line == null) {
				line = new StringBuilder(head);
				lines.put(head, line);
				if (matcher.matches()) {
					line.append(": ");
				}
			} else {
				line.append(", ");
			}
			if (matcher.matches()) {
				line.append(matcher.group(2)).append(':').append(matcher.group(4));
			}
		}
		Set<String> result = new LinkedHashSet<String>();
		for (StringBuilder line : lines.values()) {
			result.add(line.toString());
		}
		return result;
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

	/**
	 * <pre>
	 * 메소드 하나를 묶음에 적습니다. 파일 노드(F…)와 변경 대상 메소드는 적지 않습니다.
	 * 메소드 정보(글, 파일, 거리, 신뢰도)는 한 곳에 모아 둡니다. 영향도 결과의 methods에 없는 메소드는
	 * 그 메소드가 든 길의 거리·신뢰도를 씁니다.
	 * </pre>
	 */
	private void addMethod(Group group, String id, Map<String, JsonNode> methodRows, Map<String, String> names, int depth, int conf) {
		if (id == null || id.startsWith("F") || this.targetMethodIds.contains(id)) {
			return;
		}
		JsonNode row = methodRows.get(id);
		if (row != null) {
			String path = row.path("path").asText("");
			this.methodText.put(id, row.path("method").asText("") + " (" + path + ":" + row.path("lineStart").asInt(0) + ")");
			this.methodPath.put(id, path);
			this.methodOwner.put(id, ownerOf(row.path("method").asText("")));
			depth = row.path("depth").asInt(depth);
			conf = rank(row.path("confidence").asText(confName(conf)));
		} else if (!this.methodText.containsKey(id)) {
			String name = names.get(id);
			if (name == null || name.length() == 0) {
				return;
			}
			this.methodText.put(id, name);
			this.methodOwner.put(id, ownerOf(name));
		}
		Integer known = this.methodDepth.get(id);
		this.methodDepth.put(id, Integer.valueOf(known == null ? depth : Math.min(known.intValue(), depth)));
		Integer knownConf = this.methodConf.get(id);
		this.methodConf.put(id, Integer.valueOf(knownConf == null ? conf : Math.max(knownConf.intValue(), conf)));
		group.methodIds.add(id);
		String owner = this.methodOwner.get(id);
		if (owner.length() > 0) {
			group.owners.add(owner);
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
		return "ENTRY".equals(kind) ? "진입점 묶음" : "SCREEN".equals(kind) ? "화면" : "SHARED".equals(kind) ? "공통 메소드 묶음" : "클래스";
	}

	private static void appendList(StringBuilder sb, String label, Set<String> values) {
		if (values.isEmpty()) {
			return;
		}
		sb.append("- ").append(label).append(":\n");
		for (String value : values) {
			sb.append("  - ").append(value).append('\n');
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
