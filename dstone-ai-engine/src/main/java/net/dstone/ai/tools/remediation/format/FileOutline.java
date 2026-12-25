package net.dstone.ai.tools.remediation.format;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * <pre>
 * 모르는 결과 파일의 뼈대(경로마다 예시 값 하나)를 만듭니다. 변환 규칙을 쓸 때 파일 전체를 읽지 않으려고 둡니다.
 *   json·jsonl  { kind, paths: { "items[].code": "A1" } }   ([]는 배열)
 *   csv         { kind, header: [...], firstRow: [...] }
 *   xml         { kind, paths: { "report.entry.@code": "A1" } }
 *   그 밖       { kind: text, head: [첫 줄들] }
 * </pre>
 */
public final class FileOutline {

	private static final ObjectMapper MAPPER = new ObjectMapper();

	private static final int MAX_PATHS = 60;
	private static final int MAX_VALUE = 80;
	private static final int MAX_LINES = 10;

	private FileOutline() {
	}

	public static Map<String, Object> of(File file) {
		Map<String, Object> outline = new LinkedHashMap<String, Object>();
		try {
			char first = MappedFormat.firstChar(file);
			String name = file.getName().toLowerCase(java.util.Locale.ROOT);
			if (first == '<') {
				return xml(file);
			}
			if (first == '{' || first == '[') {
				if (name.endsWith(".jsonl")) {
					return jsonl(file);
				}
				try {
					Map<String, String> paths = new LinkedHashMap<String, String>();
					walk(MAPPER.readTree(file), "", paths);
					outline.put("kind", "json");
					outline.put("paths", paths);
					return outline;
				} catch (IOException e) {
					return jsonl(file);
				}
			}
			if (name.endsWith(".csv")) {
				try (BufferedReader in = MappedFormat.reader(file)) {
					outline.put("kind", "csv");
					outline.put("header", shortened(MappedFormat.csvRecord(in)));
					outline.put("firstRow", shortened(MappedFormat.csvRecord(in)));
					return outline;
				}
			}
			return head(file);
		} catch (IOException e) {
			outline.put("kind", "unreadable");
			outline.put("message", String.valueOf(e.getMessage()));
			return outline;
		}
	}

	private static Map<String, Object> jsonl(File file) throws IOException {
		try (BufferedReader in = MappedFormat.reader(file)) {
			String line = in.readLine();
			while (line != null && line.isBlank()) {
				line = in.readLine();
			}
			Map<String, String> paths = new LinkedHashMap<String, String>();
			walk(MAPPER.readTree(line == null ? "{}" : line), "", paths);
			Map<String, Object> outline = new LinkedHashMap<String, Object>();
			outline.put("kind", "jsonl");
			outline.put("paths", paths);
			return outline;
		} catch (com.fasterxml.jackson.core.JsonProcessingException e) {
			return head(file);
		}
	}

	private static void walk(JsonNode node, String path, Map<String, String> paths) {
		if (paths.size() >= MAX_PATHS) {
			return;
		}
		if (node.isObject()) {
			for (Iterator<Map.Entry<String, JsonNode>> it = node.fields(); it.hasNext();) {
				Map.Entry<String, JsonNode> field = it.next();
				walk(field.getValue(), path.isEmpty() ? field.getKey() : path + "." + field.getKey(), paths);
			}
		} else if (node.isArray()) {
			// 앞의 몇 개만 봅니다. 항목마다 칸이 조금씩 다를 수 있어서입니다.
			for (int i = 0; i < node.size() && i < 3; i++) {
				walk(node.get(i), path + "[]", paths);
			}
		} else if (!paths.containsKey(path)) {
			paths.put(path, shorten(node.asText()));
		}
	}

	private static Map<String, Object> xml(File file) throws IOException {
		Map<String, String> paths = new LinkedHashMap<String, String>();
		try (InputStream in = Files.newInputStream(file.toPath())) {
			XMLStreamReader xml = MappedFormat.xmlStream(in);
			List<String> open = new ArrayList<String>();
			while (xml.hasNext() && paths.size() < MAX_PATHS) {
				int event = xml.next();
				if (event == XMLStreamConstants.START_ELEMENT) {
					open.add(xml.getLocalName());
					String path = String.join(".", open);
					put(paths, path, "");
					for (int i = 0; i < xml.getAttributeCount(); i++) {
						put(paths, path + ".@" + xml.getAttributeLocalName(i), shorten(xml.getAttributeValue(i)));
					}
				} else if (event == XMLStreamConstants.CHARACTERS && !xml.isWhiteSpace() && !open.isEmpty()) {
					String path = String.join(".", open);
					if ("".equals(paths.get(path))) {
						paths.put(path, shorten(xml.getText().trim()));
					}
				} else if (event == XMLStreamConstants.END_ELEMENT) {
					open.remove(open.size() - 1);
				}
			}
		} catch (XMLStreamException e) {
			if (paths.isEmpty()) {
				return head(file);
			}
		}
		Map<String, Object> outline = new LinkedHashMap<String, Object>();
		outline.put("kind", "xml");
		outline.put("paths", paths);
		return outline;
	}

	private static void put(Map<String, String> paths, String path, String value) {
		if (!paths.containsKey(path) && paths.size() < MAX_PATHS) {
			paths.put(path, value);
		}
	}

	private static Map<String, Object> head(File file) throws IOException {
		List<String> lines = new ArrayList<String>();
		try (BufferedReader in = new BufferedReader(new java.io.InputStreamReader(Files.newInputStream(file.toPath()),
				java.nio.charset.StandardCharsets.UTF_8))) {
			for (String line = in.readLine(); line != null && lines.size() < MAX_LINES; line = in.readLine()) {
				lines.add(shorten(line));
			}
		}
		Map<String, Object> outline = new LinkedHashMap<String, Object>();
		outline.put("kind", "text");
		outline.put("head", lines);
		return outline;
	}

	private static List<String> shortened(List<String> cells) {
		List<String> result = new ArrayList<String>();
		if (cells != null) {
			for (int i = 0; i < cells.size() && i < MAX_PATHS; i++) {
				result.add(shorten(cells.get(i)));
			}
		}
		return result;
	}

	private static String shorten(String text) {
		return text.length() > MAX_VALUE ? text.substring(0, MAX_VALUE) + "…" : text;
	}

}
