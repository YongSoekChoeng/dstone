package net.dstone.ai.tools.remediation;

import java.util.ArrayList;
import java.util.List;

/**
 * <pre>
 * XML 글자에서 요소의 자리(글자 위치)를 찾는 작은 도구입니다. 고친 곳 말고는 들여쓰기와 주석이 그대로 남도록,
 * XML을 다시 쓰지 않고 글자를 갈아 끼우는 데 씁니다. 밖의 것을 읽는 일(DTD, 개체)은 하지 않습니다.
 * </pre>
 */
final class XmlText {

	/** 요소 하나의 자리. openStart는 '&lt;', openEnd는 여는 태그 '&gt;' 다음, closeStart는 닫는 태그 '&lt;' 위치입니다. */
	static final class Node {
		final String name;
		final int openStart;
		int openEnd;
		int closeStart;
		int end;
		final List<Node> children = new ArrayList<Node>();

		private Node(String name, int openStart) {
			this.name = name;
			this.openStart = openStart;
		}

		List<Node> children(String childName) {
			List<Node> found = new ArrayList<Node>();
			for (Node child : children) {
				if (child.name.equals(childName)) {
					found.add(child);
				}
			}
			return found;
		}

		Node first(String childName) {
			List<Node> found = children(childName);
			return found.isEmpty() ? null : found.get(0);
		}

		/** 요소 안의 글자(앞뒤 공백 제외). 자식 요소가 없는 요소에 씁니다. */
		String text(String xml) {
			return xml.substring(openEnd, closeStart).trim();
		}

		boolean selfClosed() {
			return closeStart == openStart;
		}
	}

	private XmlText() {
	}

	/** 최상위 요소. 모양이 이상하면 IllegalArgumentException입니다. */
	static Node parse(String xml) {
		List<Node> stack = new ArrayList<Node>();
		Node root = null;
		int at = 0;
		while ((at = xml.indexOf('<', at)) >= 0) {
			if (xml.startsWith("<!--", at)) {
				at = after(xml, "-->", at);
			} else if (xml.startsWith("<![CDATA[", at)) {
				at = after(xml, "]]>", at);
			} else if (xml.startsWith("<?", at)) {
				at = after(xml, "?>", at);
			} else if (xml.startsWith("<!", at)) {
				at = after(xml, ">", at);
			} else {
				int end = tagEnd(xml, at);
				if (xml.charAt(at + 1) == '/') {
					if (stack.isEmpty()) {
						throw new IllegalArgumentException("닫는 태그가 남습니다.");
					}
					Node node = stack.remove(stack.size() - 1);
					node.closeStart = at;
					node.end = end;
				} else {
					int name = at + 1;
					while (name < end - 1 && !Character.isWhitespace(xml.charAt(name)) && xml.charAt(name) != '/') {
						name++;
					}
					Node node = new Node(xml.substring(at + 1, name), at);
					node.openEnd = end;
					if (stack.isEmpty()) {
						root = node;
					} else {
						stack.get(stack.size() - 1).children.add(node);
					}
					if (xml.charAt(end - 2) == '/') {
						node.closeStart = at;
						node.end = end;
					} else {
						stack.add(node);
					}
				}
				at = end;
			}
		}
		if (root == null || !stack.isEmpty()) {
			throw new IllegalArgumentException("XML 모양이 아닙니다.");
		}
		return root;
	}

	private static int after(String xml, String mark, int from) {
		int found = xml.indexOf(mark, from);
		if (found < 0) {
			throw new IllegalArgumentException("닫히지 않은 구문이 있습니다.");
		}
		return found + mark.length();
	}

	/** 따옴표 안의 '&gt;'는 건너뜁니다. */
	private static int tagEnd(String xml, int from) {
		char quote = 0;
		for (int i = from + 1; i < xml.length(); i++) {
			char c = xml.charAt(i);
			if (quote != 0) {
				quote = c == quote ? 0 : quote;
			} else if (c == '"' || c == '\'') {
				quote = c;
			} else if (c == '>') {
				return i + 1;
			}
		}
		throw new IllegalArgumentException("닫히지 않은 태그가 있습니다.");
	}

}
