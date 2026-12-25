package net.dstone.ai.tools.remediation;

import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;

/**
 * <pre>
 * 이미 정해 둔 처리(프로젝트 정책, 지난 판정)를 검출에 적용합니다. 정책 파일은 YAML입니다.
 *
 * policies:
 *   - match:
 *       rule: [ "A*", "B1" ]        # 규칙. * 쓸 수 있음
 *       tool: "x*"                  # 도구 이름(대소문자 안 따짐)
 *       path: "**&#47;model&#47;**"  # 파일 경로 무늬
 *       level: [ low, info ]
 *       facts: { layer: dto }       # facts 값. a.b처럼 안쪽도 됨
 *       id: [ "0123abcd" ]          # 지난 판정의 검출 id나 원본 키
 *     disposition: accept           # 처리 결과(값은 자유)
 *     reason: "왜 그렇게 정했는지"
 *
 * match의 조건은 적은 것이 모두 맞아야 하고, 값이 목록이면 그중 하나면 됩니다.
 * 파일은 앞의 것이, 한 파일 안에서는 위의 것이 먼저이고, 처음 맞는 하나만 적용합니다.
 * 합친 건은 원래 건이 모두 rule·tool·level·id 조건에 맞아야 합니다. 하나만 맞아서 다른 문제까지 걸러지면 안 되기 때문입니다.
 * 결과는 disposition에, 사유와 정책 파일의 줄은 facts.policy에 남깁니다.
 * </pre>
 */
public final class FindingPolicy {

	private static final List<String> CONDITIONS = Arrays.asList("rule", "tool", "path", "level", "facts", "id");

	private static final String FACT = "policy";

	private final List<Entry> entries = new ArrayList<Entry>();

	private static final class Entry {
		private Map<?, ?> match;
		private String disposition;
		private String reason;
		private String ruleAt;
	}

	private FindingPolicy() {
	}

	public static FindingPolicy load(List<File> files) throws IOException {
		FindingPolicy policy = new FindingPolicy();
		for (File file : files) {
			policy.read(file);
		}
		return policy;
	}

	private void read(File file) throws IOException {
		String text = Files.readString(file.toPath(), StandardCharsets.UTF_8);
		Yaml yaml = new Yaml(new SafeConstructor(new LoaderOptions()));
		Object loaded = yaml.load(text);
		if (loaded == null) {
			return;
		}
		if (!(loaded instanceof Map) || !(((Map<?, ?>) loaded).get("policies") instanceof List)) {
			throw new IllegalArgumentException(file.getName() + ": 맨 위에 policies 목록이 있어야 합니다.");
		}
		List<?> items = (List<?>) ((Map<?, ?>) loaded).get("policies");
		List<Integer> lines = lines(yaml.compose(new StringReader(text)));
		for (int i = 0; i < items.size(); i++) {
			String at = file.getName() + ":" + (i < lines.size() ? lines.get(i) : 0);
			Map<?, ?> item = items.get(i) instanceof Map ? (Map<?, ?>) items.get(i) : new LinkedHashMap<Object, Object>();
			Entry entry = new Entry();
			entry.ruleAt = at;
			entry.disposition = item.get("disposition") == null ? "" : String.valueOf(item.get("disposition"));
			entry.reason = item.get("reason") == null ? "" : String.valueOf(item.get("reason"));
			if (!(item.get("match") instanceof Map) || ((Map<?, ?>) item.get("match")).isEmpty()
					|| entry.disposition.isBlank() || entry.reason.isBlank()) {
				throw new IllegalArgumentException(at + ": match(조건 하나 이상), disposition, reason이 모두 있어야 합니다.");
			}
			entry.match = (Map<?, ?>) item.get("match");
			for (Object condition : entry.match.keySet()) {
				if (!CONDITIONS.contains(String.valueOf(condition))) {
					throw new IllegalArgumentException(at + ": 모르는 조건입니다: " + condition);
				}
			}
			entries.add(entry);
		}
	}

	/** policies 목록의 항목마다 시작 줄 번호 */
	private static List<Integer> lines(Node root) {
		List<Integer> lines = new ArrayList<Integer>();
		for (NodeTuple tuple : ((MappingNode) root).getValue()) {
			if (tuple.getKeyNode() instanceof ScalarNode && "policies".equals(((ScalarNode) tuple.getKeyNode()).getValue())
					&& tuple.getValueNode() instanceof SequenceNode) {
				for (Node item : ((SequenceNode) tuple.getValueNode()).getValue()) {
					lines.add(item.getStartMark().getLine() + 1);
				}
			}
		}
		return lines;
	}

	/**
	 * <pre>
	 * 맞는 정책이 있으면 disposition을 적은 새 검출을, 없으면 정책 흔적을 지운 검출을 돌려줍니다(다시 돌려도 결과가 같습니다).
	 * </pre>
	 */
	public Finding apply(Finding finding) {
		Finding.Builder b = finding.toBuilder();
		if (b.facts.remove(FACT) != null) {
			b.disposition = null;
		}
		for (Entry entry : entries) {
			if (matches(entry.match, finding)) {
				b.disposition = entry.disposition;
				Map<String, Object> fact = new LinkedHashMap<String, Object>();
				fact.put("reason", entry.reason);
				fact.put("ruleAt", entry.ruleAt);
				b.facts.put(FACT, fact);
				break;
			}
		}
		return b.build();
	}

	private static boolean matches(Map<?, ?> match, Finding finding) {
		List<Map<String, Object>> members = FindingMembers.of(finding);
		for (Map.Entry<?, ?> condition : match.entrySet()) {
			String name = String.valueOf(condition.getKey());
			Object wanted = condition.getValue();
			if ("path".equals(name)) {
				if (finding.file() == null || !anyGlob(wanted, finding.file(), false, false)) {
					return false;
				}
			} else if ("facts".equals(name)) {
				if (!factsMatch((Map<?, ?>) wanted, finding.facts())) {
					return false;
				}
			} else {
				for (Map<String, Object> member : members) {
					if (!memberMatches(name, wanted, member)) {
						return false;
					}
				}
			}
		}
		return true;
	}

	private static boolean memberMatches(String name, Object wanted, Map<String, Object> member) {
		if ("id".equals(name)) {
			return anyEqual(wanted, member.get("id")) || anyEqual(wanted, member.get("sourceKey"));
		}
		Object value = member.get(name);
		return value != null && anyGlob(wanted, String.valueOf(value), true, !"rule".equals(name));
	}

	private static boolean factsMatch(Map<?, ?> wanted, Map<String, Object> facts) {
		for (Map.Entry<?, ?> entry : wanted.entrySet()) {
			Object value = facts;
			for (String part : String.valueOf(entry.getKey()).split("\\.")) {
				value = value instanceof Map ? ((Map<?, ?>) value).get(part) : null;
			}
			boolean found = false;
			if (value instanceof List) {
				for (Object item : (List<?>) value) {
					found = found || anyEqual(entry.getValue(), item);
				}
			} else {
				found = anyEqual(entry.getValue(), value);
			}
			if (!found) {
				return false;
			}
		}
		return true;
	}

	private static List<?> listOf(Object value) {
		return value instanceof List ? (List<?>) value : Arrays.asList(value);
	}

	private static boolean anyEqual(Object wanted, Object value) {
		if (value == null) {
			return false;
		}
		for (Object item : listOf(wanted)) {
			if (String.valueOf(item).equals(String.valueOf(value))) {
				return true;
			}
		}
		return false;
	}

	private static boolean anyGlob(Object wanted, String value, boolean crossFolders, boolean ignoreCase) {
		for (Object item : listOf(wanted)) {
			Pattern pattern = Glob.of(String.valueOf(item), crossFolders, ignoreCase);
			if (pattern.matcher(value).matches()) {
				return true;
			}
		}
		return false;
	}

}
