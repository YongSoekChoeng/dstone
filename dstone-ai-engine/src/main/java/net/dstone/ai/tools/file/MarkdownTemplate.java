package net.dstone.ai.tools.file;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import net.dstone.ai.common.schema.JsonSchemaUtil;

/**
 * <pre>
 * JSON 값(맵·목록)을 사람이 읽을 문서로 바꾸는 작은 템플릿입니다. DocumentTool.renderTemplate이 씁니다.
 * 파일을 읽고 쓰지 않고 글자만 받아 글자만 돌려주므로 단위 테스트로 그대로 확인할 수 있습니다.
 *
 * 쓸 수 있는 표시는 넷뿐입니다(Mustache의 일부와 같은 모양).
 *   {{이름}}               값을 넣습니다. 표 칸이 깨지지 않게 줄바꿈은 &lt;br&gt;, | 는 \| 로 바꿉니다.
 *   {{{이름}}}             값을 그대로 넣습니다(줄바꿈·| 를 바꾸지 않음).
 *   {{#이름}} … {{/이름}}  값이 목록이면 항목마다 되풀이하고, 그 안에서는 항목이 기준이 됩니다.
 *                          값이 맵이면 한 번, 그 맵을 기준으로 씁니다. 비어 있지 않은 글자·숫자·true면 한 번 씁니다.
 *                          비어 있으면(없음, 빈 글자, 빈 목록, false) 건너뜁니다.
 *   {{^이름}} … {{/이름}}  값이 비어 있을 때만 씁니다("없음" 안내에 씁니다).
 * 이름은 점으로 안쪽을 가리킵니다(a.b). {{.}}은 지금 기준 값 자체입니다(글자 목록을 되풀이할 때).
 * 지금 기준에 그 이름이 없으면 바깥 기준에서 찾습니다(목록 안에서 바깥의 값을 쓸 때).
 * 목록 값을 {{이름}}으로 넣으면 ", "로 잇고, 맵은 JSON 글자로 넣습니다.
 *
 * 조건식, 거르기, 계산은 없습니다. 고를 것이 있으면 앞 TOOL step(filterList 등)이 골라서 넘깁니다.
 * 섹션 표시만 있는 줄은 줄째로 빠집니다. 그래서 표 줄 사이에 섹션 표시를 한 줄씩 두어도 빈 줄이 생기지 않습니다.
 * 닫히지 않은 섹션처럼 틀린 템플릿은 IllegalArgumentException입니다.
 * </pre>
 */
public final class MarkdownTemplate {

	private MarkdownTemplate() {
	}

	/** 템플릿을 나눈 조각 하나입니다. kind: text / value / raw / section / inverted */
	private static final class Node {
		final String kind;
		final String text;
		final List<Node> children = new ArrayList<Node>();

		Node(String kind, String text) {
			this.kind = kind;
			this.text = text;
		}
	}

	/**
	 * 템플릿에 값을 채웁니다.
	 *
	 * @param template 템플릿
	 * @param data     채울 값(보통 맵)
	 * @return 채운 글자
	 */
	public static String render(String template, Object data) {
		List<Node> nodes = parse(dropStandaloneLines(template == null ? "" : template));
		StringBuilder out = new StringBuilder();
		List<Object> stack = new ArrayList<Object>();
		stack.add(data);
		write(nodes, stack, out);
		return out.toString();
	}

	/** 섹션 표시({{#…}} {{^…}} {{/…}})만 있는 줄은 그 줄의 앞 공백과 줄바꿈까지 지웁니다. */
	static String dropStandaloneLines(String template) {
		String[] lines = template.split("\n", -1);
		StringBuilder out = new StringBuilder();
		for (int i = 0; i < lines.length; i++) {
			String line = lines[i];
			String trimmed = line.replace("\r", "").strip();
			boolean last = i == lines.length - 1;
			if (isStandaloneTag(trimmed)) {
				out.append(trimmed);
				continue;
			}
			out.append(line);
			if (!last) {
				out.append("\n");
			}
		}
		return out.toString();
	}

	/** 한 줄이 섹션 표시 하나뿐인지 봅니다. */
	private static boolean isStandaloneTag(String trimmed) {
		if (!trimmed.startsWith("{{") || !trimmed.endsWith("}}") || trimmed.length() < 5) {
			return false;
		}
		char kind = trimmed.charAt(2);
		if (kind != '#' && kind != '^' && kind != '/') {
			return false;
		}
		// 표시가 하나만 있어야 합니다.
		return trimmed.indexOf("{{", 2) < 0;
	}

	/** 템플릿을 조각 나무로 나눕니다. */
	private static List<Node> parse(String template) {
		List<Node> root = new ArrayList<Node>();
		List<Node> openSections = new ArrayList<Node>();
		List<Node> current = root;
		int position = 0;
		while (position < template.length()) {
			int start = template.indexOf("{{", position);
			if (start < 0) {
				current.add(new Node("text", template.substring(position)));
				break;
			}
			if (start > position) {
				current.add(new Node("text", template.substring(position, start)));
			}
			boolean raw = template.startsWith("{{{", start);
			int end = template.indexOf(raw ? "}}}" : "}}", start);
			if (end < 0) {
				throw new IllegalArgumentException("닫히지 않은 표시가 있습니다: " + snippet(template, start));
			}
			String tag = template.substring(start + (raw ? 3 : 2), end).strip();
			position = end + (raw ? 3 : 2);
			if (raw) {
				current.add(new Node("raw", tag));
			} else if (tag.startsWith("#") || tag.startsWith("^")) {
				Node section = new Node(tag.startsWith("#") ? "section" : "inverted", tag.substring(1).strip());
				current.add(section);
				openSections.add(section);
				current = section.children;
			} else if (tag.startsWith("/")) {
				String name = tag.substring(1).strip();
				if (openSections.isEmpty() || !openSections.get(openSections.size() - 1).text.equals(name)) {
					throw new IllegalArgumentException("{{/" + name + "}}에 맞는 여는 표시가 없습니다(열린 것: "
						+ (openSections.isEmpty() ? "없음" : openSections.get(openSections.size() - 1).text) + ")");
				}
				openSections.remove(openSections.size() - 1);
				current = openSections.isEmpty() ? root : openSections.get(openSections.size() - 1).children;
			} else {
				current.add(new Node("value", tag));
			}
		}
		if (!openSections.isEmpty()) {
			throw new IllegalArgumentException("닫히지 않은 섹션이 있습니다: {{#" + openSections.get(openSections.size() - 1).text + "}}");
		}
		return root;
	}

	/** 조각들을 차례로 씁니다. stack은 안쪽 기준이 뒤에 오는 기준 값 목록입니다. */
	private static void write(List<Node> nodes, List<Object> stack, StringBuilder out) {
		for (Node node : nodes) {
			if ("text".equals(node.kind)) {
				out.append(node.text);
			} else if ("value".equals(node.kind)) {
				out.append(cell(text(lookup(stack, node.text))));
			} else if ("raw".equals(node.kind)) {
				out.append(text(lookup(stack, node.text)));
			} else if ("section".equals(node.kind)) {
				Object value = lookup(stack, node.text);
				if (isEmpty(value)) {
					continue;
				}
				if (value instanceof List) {
					for (Object item : (List<?>) value) {
						stack.add(item);
						write(node.children, stack, out);
						stack.remove(stack.size() - 1);
					}
				} else if (value instanceof Map) {
					stack.add(value);
					write(node.children, stack, out);
					stack.remove(stack.size() - 1);
				} else {
					write(node.children, stack, out);
				}
			} else if ("inverted".equals(node.kind)) {
				if (isEmpty(lookup(stack, node.text))) {
					write(node.children, stack, out);
				}
			}
		}
	}

	/** 이름의 값을 안쪽 기준부터 찾습니다. 첫 이름이 있는 기준에서 나머지 점 경로를 따라갑니다. */
	private static Object lookup(List<Object> stack, String name) {
		if (".".equals(name)) {
			return stack.get(stack.size() - 1);
		}
		String[] parts = name.split("\\.");
		for (int i = stack.size() - 1; i >= 0; i--) {
			Object context = stack.get(i);
			if (context instanceof Map && ((Map<?, ?>) context).containsKey(parts[0])) {
				Object value = ((Map<?, ?>) context).get(parts[0]);
				for (int p = 1; p < parts.length; p++) {
					value = value instanceof Map ? ((Map<?, ?>) value).get(parts[p]) : null;
				}
				return value;
			}
		}
		return null;
	}

	/** 비어 있는 값인지 봅니다(없음, 공백뿐인 글자, 빈 목록, 빈 맵, false). */
	static boolean isEmpty(Object value) {
		if (value == null) {
			return true;
		}
		if (value instanceof Boolean) {
			return !((Boolean) value).booleanValue();
		}
		if (value instanceof String) {
			return ((String) value).isBlank();
		}
		if (value instanceof List) {
			return ((List<?>) value).isEmpty();
		}
		return value instanceof Map && ((Map<?, ?>) value).isEmpty();
	}

	/** 값을 글자로 바꿉니다. 목록은 ", "로 잇고, 맵은 JSON 글자입니다. */
	private static String text(Object value) {
		if (value == null) {
			return "";
		}
		if (value instanceof String) {
			return (String) value;
		}
		if (value instanceof List) {
			List<String> parts = new ArrayList<String>();
			for (Object one : (List<?>) value) {
				parts.add(text(one));
			}
			return String.join(", ", parts);
		}
		if (value instanceof Map) {
			return JsonSchemaUtil.toText(value);
		}
		return String.valueOf(value);
	}

	/** 표 칸이 깨지지 않게 줄바꿈과 | 를 바꿉니다. */
	private static String cell(String text) {
		return text.replace("\r\n", "\n").replace("\n", "<br>").replace("|", "\\|");
	}

	/** 오류 안내에 붙일 템플릿의 앞부분입니다. */
	private static String snippet(String template, int start) {
		return template.substring(start, Math.min(template.length(), start + 40));
	}

}
