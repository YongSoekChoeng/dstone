package net.dstone.ai.tools.remediation.format;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.tools.remediation.Finding;
import net.dstone.ai.tools.remediation.FindingLevel;
import net.dstone.ai.tools.remediation.Glob;

/**
 * <pre>
 * 변환 규칙 파일(YAML) 하나로 만드는 형식 부품입니다. 처음 보는 형식의 결과를 코드 수정 없이 읽으려고 둡니다.
 * 규칙에는 자료만 적습니다(경로, "=상수", 값 표). 계산식은 없습니다.
 *
 *   name: 형식이름
 *   tool: 도구 이름                 # 없으면 name
 *   kind: json | jsonl | csv | xml
 *   accepts: { fileGlob: "*.json", hasPath: "items" }   # 적은 조건을 모두 만족해야 읽습니다
 *   items: "items"                  # json: 배열까지의 점 경로("" = 맨 바깥 배열), xml: 요소 경로, jsonl·csv: 쓰지 않음
 *   fields: { rule: "code", file: "where.path", line: "where.line", targetKind: "=source" }
 *   severity: { A: high, B: medium }   # 원본 값 → high | medium | low | info
 *   severity: { "1-4": high, "5-9": medium }   # 정수 값은 범위(양 끝 포함)로도 적습니다. 값과 꼭 같은 칸이 있으면 그것이 먼저입니다
 *
 * 경로는 항목 하나를 기준으로 합니다. json은 점 경로(배열은 번호), xml은 "요소.요소.@속성"("."은 요소의 글자),
 * csv는 머리줄의 이름입니다.
 * </pre>
 */
public class MappedFormat implements FindingFormat {

	private static final ObjectMapper MAPPER = new ObjectMapper();

	private static final List<String> KINDS = Arrays.asList("json", "jsonl", "csv", "xml");
	private static final List<String> KEYS = Arrays.asList("name", "tool", "kind", "accepts", "items", "fields", "severity");
	private static final List<String> FIELDS = Arrays.asList("rule", "ruleName", "category", "severity", "message", "file", "line",
			"endLine", "className", "methodName", "component", "componentVersion", "purl", "sourceKey", "targetKind", "cwe",
			"helpUri", "toolVersion");
	private static final List<String> LEVELS = Arrays.asList("high", "medium", "low", "info");

	private String name;
	private String tool;
	private String kind;
	private String fileGlob;
	private String hasPath;
	private String items;
	private final Map<String, String> fields = new LinkedHashMap<String, String>();
	private final Map<String, FindingLevel> severity = new LinkedHashMap<String, FindingLevel>();

	private static final Pattern RANGE = Pattern.compile("\\s*(\\d{1,9})\\s*-\\s*(\\d{1,9})\\s*");
	/** 숫자나 -로 시작하면서 -가 든 칸 이름은 범위를 적으려던 것으로 봅니다. */
	private static final Pattern RANGE_LIKE = Pattern.compile("\\s*(\\d.*-.*|-.*\\d.*)");

	private final List<Range> ranges = new ArrayList<Range>();

	/** 양 끝을 포함하는 정수 범위와 그 단계 */
	private record Range(int from, int to, FindingLevel level) {
	}

	/** 항목 하나에서 경로의 값을 읽는 방법 */
	private interface Item {
		String get(String path);
	}

	private MappedFormat() {
	}

	@Override
	public String name() {
		return name;
	}

	/**
	 * <pre>
	 * 규칙 파일을 읽습니다. 틀린 규칙은 무엇이 틀렸는지 담아 IllegalArgumentException을 던집니다.
	 * </pre>
	 */
	public static MappedFormat load(File file) {
		Object loaded;
		try {
			loaded = new Yaml(new SafeConstructor(new LoaderOptions()))
					.load(Files.readString(file.toPath(), StandardCharsets.UTF_8));
		} catch (IOException e) {
			throw bad(file, "읽지 못했습니다: " + e.getMessage());
		} catch (RuntimeException e) {
			throw bad(file, "YAML이 아닙니다: " + e.getMessage());
		}
		if (!(loaded instanceof Map)) {
			throw bad(file, "칸: 값 모양이 아닙니다");
		}
		Map<?, ?> rule = (Map<?, ?>) loaded;
		for (Object key : rule.keySet()) {
			if (!KEYS.contains(String.valueOf(key))) {
				throw bad(file, "모르는 칸: " + key);
			}
		}
		MappedFormat format = new MappedFormat();
		format.name = text(rule.get("name"));
		format.tool = text(rule.get("tool"));
		format.kind = text(rule.get("kind"));
		format.items = rule.get("items") == null ? "" : String.valueOf(rule.get("items"));
		if (format.name == null) {
			throw bad(file, "name이 없습니다");
		}
		if (format.tool == null) {
			format.tool = format.name;
		}
		if (!KINDS.contains(format.kind)) {
			throw bad(file, "kind는 json, jsonl, csv, xml 가운데 하나입니다");
		}
		if ("xml".equals(format.kind) && format.items.isEmpty()) {
			throw bad(file, "xml은 items(요소 경로)가 있어야 합니다");
		}
		if (!(rule.get("accepts") instanceof Map)) {
			throw bad(file, "accepts가 없습니다");
		}
		for (Map.Entry<?, ?> entry : ((Map<?, ?>) rule.get("accepts")).entrySet()) {
			String key = String.valueOf(entry.getKey());
			if ("fileGlob".equals(key)) {
				format.fileGlob = text(entry.getValue());
			} else if ("hasPath".equals(key)) {
				format.hasPath = text(entry.getValue());
			} else {
				throw bad(file, "accepts의 모르는 칸: " + key);
			}
		}
		if (format.fileGlob == null && format.hasPath == null) {
			throw bad(file, "accepts에는 fileGlob이나 hasPath가 있어야 합니다");
		}
		if (!(rule.get("fields") instanceof Map)) {
			throw bad(file, "fields가 없습니다");
		}
		for (Map.Entry<?, ?> entry : ((Map<?, ?>) rule.get("fields")).entrySet()) {
			String key = String.valueOf(entry.getKey());
			if (!FIELDS.contains(key)) {
				throw bad(file, "fields의 모르는 칸: " + key);
			}
			if (entry.getValue() != null) {
				format.fields.put(key, String.valueOf(entry.getValue()));
			}
		}
		if (rule.get("severity") != null) {
			if (!(rule.get("severity") instanceof Map)) {
				throw bad(file, "severity는 원본 값: 단계 모양입니다");
			}
			for (Map.Entry<?, ?> entry : ((Map<?, ?>) rule.get("severity")).entrySet()) {
				String level = String.valueOf(entry.getValue()).toLowerCase(Locale.ROOT);
				if (!LEVELS.contains(level)) {
					throw bad(file, "severity의 단계는 high, medium, low, info 가운데 하나입니다: " + entry.getValue());
				}
				String key = String.valueOf(entry.getKey());
				Matcher range = RANGE.matcher(key);
				if (range.matches()) {
					int from = Integer.parseInt(range.group(1));
					int to = Integer.parseInt(range.group(2));
					if (from > to) {
						throw bad(file, "severity의 범위는 작은 값-큰 값이어야 합니다: " + key);
					}
					format.ranges.add(new Range(from, to, FindingLevel.of(level)));
				} else if (RANGE_LIKE.matcher(key).matches()) {
					throw bad(file, "severity의 범위를 읽지 못했습니다(\"1-4\" 모양): " + key);
				} else {
					format.severity.put(key.toLowerCase(Locale.ROOT), FindingLevel.of(level));
				}
			}
		}
		return format;
	}

	private static IllegalArgumentException bad(File file, String why) {
		return new IllegalArgumentException("변환 규칙 " + file.getName() + ": " + why);
	}

	private static String text(Object value) {
		return value == null || String.valueOf(value).isBlank() ? null : String.valueOf(value).trim();
	}

	@Override
	public boolean accepts(File file) {
		if (fileGlob != null && !Glob.of(fileGlob, false, true).matcher(file.getName()).matches()) {
			return false;
		}
		try {
			if ("json".equals(kind) || "jsonl".equals(kind)) {
				char first = firstChar(file);
				if (first != '{' && ("jsonl".equals(kind) || first != '[')) {
					return false;
				}
				if (hasPath == null) {
					return true;
				}
				if ("jsonl".equals(kind)) {
					JsonNode line = firstLine(file);
					return line != null && !at(line, hasPath).isMissingNode();
				}
				return jsonHas(file, hasPath.split("\\."));
			}
			if ("xml".equals(kind)) {
				return firstChar(file) == '<' && (hasPath == null || xmlHas(file, hasPath));
			}
			if (hasPath == null) {
				return true;
			}
			try (Reader in = reader(file)) {
				List<String> header = csvRecord(in);
				return header != null && header.contains(hasPath);
			}
		} catch (IOException e) {
			return false;
		} catch (XMLStreamException e) {
			return false;
		}
	}

	@Override
	public void read(File file, FindingSink sink) throws IOException {
		List<String> unmapped = new ArrayList<String>();
		if ("csv".equals(kind)) {
			readCsv(file, sink, unmapped);
		} else if ("jsonl".equals(kind)) {
			try (BufferedReader in = reader(file)) {
				String line = in.readLine();
				while (line != null) {
					if (!line.isBlank()) {
						emit(jsonItem(MAPPER.readTree(line)), sink, unmapped);
					}
					line = in.readLine();
				}
			}
		} else if ("json".equals(kind)) {
			JsonNode root = MAPPER.readTree(file);
			JsonNode array = items.isEmpty() ? root : at(root, items);
			if (!array.isArray()) {
				sink.warn(file.getName() + ": items[" + items + "] 자리에 배열이 없습니다.");
				return;
			}
			for (JsonNode node : array) {
				emit(jsonItem(node), sink, unmapped);
			}
		} else {
			for (Element element : xmlElements(file)) {
				emit(xmlItem(element), sink, unmapped);
			}
		}
		if (!unmapped.isEmpty()) {
			sink.warn(file.getName() + ": severity 표에 없는 값이 있어 info로 두었습니다: " + String.join(", ", unmapped));
		}
	}

	private void emit(Item item, FindingSink sink, List<String> unmapped) throws IOException {
		Finding.Builder b = new Finding.Builder();
		b.tool = tool;
		b.toolVersion = value(item, "toolVersion");
		b.rule = value(item, "rule");
		b.ruleName = value(item, "ruleName");
		b.category = value(item, "category");
		b.severity = value(item, "severity");
		b.message = value(item, "message");
		b.file = value(item, "file");
		if (b.file != null && b.file.startsWith("file:")) {
			b.file = b.file.substring("file:".length());
		}
		b.line = number(value(item, "line"));
		b.endLine = number(value(item, "endLine"));
		b.className = value(item, "className");
		b.methodName = value(item, "methodName");
		b.component = value(item, "component");
		b.componentVersion = value(item, "componentVersion");
		b.purl = value(item, "purl");
		b.sourceKey = value(item, "sourceKey");
		String target = value(item, "targetKind");
		if (Finding.SOURCE.equals(target) || Finding.COMPONENT.equals(target)) {
			b.targetKind = target;
		} else {
			b.targetKind = b.component != null && b.file == null ? Finding.COMPONENT : Finding.SOURCE;
		}
		String cwe = value(item, "cwe");
		if (cwe != null) {
			List<String> cwes = new ArrayList<String>();
			cwes.add(cwe.toUpperCase(Locale.ROOT).startsWith("CWE-") ? cwe.toUpperCase(Locale.ROOT) : "CWE-" + cwe);
			b.raw.put("cwe", cwes);
		}
		String helpUri = value(item, "helpUri");
		if (helpUri != null) {
			b.raw.put("helpUri", helpUri);
		}
		if (b.severity != null) {
			FindingLevel level = level(b.severity);
			if (level != null) {
				b.level = level;
			} else if (!unmapped.contains(b.severity) && unmapped.size() < 10) {
				unmapped.add(b.severity);
			}
		}
		sink.accept(b.build());
	}

	/** 원본 값의 단계. 꼭 같은 칸이 먼저이고 그다음 범위입니다. 표에 없으면 null입니다. */
	private FindingLevel level(String value) {
		FindingLevel found = severity.get(value.toLowerCase(Locale.ROOT));
		Integer number = number(value);
		if (found != null || number == null) {
			return found;
		}
		for (Range range : ranges) {
			if (number >= range.from() && number <= range.to()) {
				return range.level();
			}
		}
		return null;
	}

	/** 칸의 값. "=글자"는 상수이고 그 밖은 항목 안의 경로입니다. 없거나 비었으면 null입니다. */
	private String value(Item item, String field) {
		String path = fields.get(field);
		if (path == null) {
			return null;
		}
		String found = path.startsWith("=") ? path.substring(1) : item.get(path);
		return found == null || found.isBlank() ? null : found.trim();
	}

	private static Integer number(String text) {
		if (text == null) {
			return null;
		}
		try {
			return Integer.valueOf(text);
		} catch (NumberFormatException e) {
			return null;
		}
	}

	// ----- json -----

	private static Item jsonItem(final JsonNode node) {
		return new Item() {
			@Override
			public String get(String path) {
				JsonNode found = at(node, path);
				return found.isMissingNode() || found.isNull() || found.isContainerNode() ? null : found.asText();
			}
		};
	}

	/** 점 경로를 따라 내려갑니다. 배열에서는 번호를 씁니다. */
	private static JsonNode at(JsonNode node, String path) {
		JsonNode current = node;
		for (String part : path.split("\\.")) {
			if (current.isArray() && part.matches("\\d+")) {
				current = current.path(Integer.parseInt(part));
			} else {
				current = current.path(part);
			}
		}
		return current;
	}

	/** 파일을 다 올리지 않고 점 경로가 있는지만 봅니다. 찾지 않는 값은 건너뜁니다. */
	private static boolean jsonHas(File file, String[] parts) throws IOException {
		try (JsonParser parser = new JsonFactory().createParser(file)) {
			JsonToken token = parser.nextToken();
			for (String part : parts) {
				boolean found = false;
				if (token == JsonToken.START_OBJECT) {
					while (!found && parser.nextToken() == JsonToken.FIELD_NAME) {
						String field = parser.currentName();
						token = parser.nextToken();
						if (field.equals(part)) {
							found = true;
						} else {
							parser.skipChildren();
						}
					}
				} else if (token == JsonToken.START_ARRAY && part.matches("\\d+")) {
					int wanted = Integer.parseInt(part);
					int index = 0;
					token = parser.nextToken();
					while (token != null && token != JsonToken.END_ARRAY && index < wanted) {
						parser.skipChildren();
						token = parser.nextToken();
						index++;
					}
					found = token != null && token != JsonToken.END_ARRAY;
				}
				if (!found) {
					return false;
				}
			}
			return true;
		}
	}

	private static JsonNode firstLine(File file) throws IOException {
		try (BufferedReader in = reader(file)) {
			String line = in.readLine();
			while (line != null && line.isBlank()) {
				line = in.readLine();
			}
			return line == null ? null : MAPPER.readTree(line);
		}
	}

	// ----- xml -----

	/**
	 * <pre>
	 * DOCTYPE과 바깥 참조를 막고 XML을 읽습니다.
	 * </pre>
	 */
	static Document parseXml(File file) throws IOException {
		try (InputStream in = Files.newInputStream(file.toPath())) {
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
			factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			factory.setXIncludeAware(false);
			factory.setExpandEntityReferences(false);
			return factory.newDocumentBuilder().parse(in);
		} catch (ParserConfigurationException e) {
			throw new IOException("XML 읽기를 준비하지 못했습니다: " + e.getMessage(), e);
		} catch (SAXException e) {
			throw new IOException(file.getName() + "을 XML로 읽지 못했습니다: " + e.getMessage(), e);
		}
	}

	private List<Element> xmlElements(File file) throws IOException {
		String[] parts = items.split("\\.");
		Element root = parseXml(file).getDocumentElement();
		List<Element> current = new ArrayList<Element>();
		if (root.getTagName().equals(parts[0])) {
			current.add(root);
		}
		for (int i = 1; i < parts.length; i++) {
			List<Element> next = new ArrayList<Element>();
			for (Element element : current) {
				next.addAll(children(element, parts[i]));
			}
			current = next;
		}
		return current;
	}

	private static List<Element> children(Element parent, String name) {
		List<Element> found = new ArrayList<Element>();
		for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
			if (node instanceof Element && ((Element) node).getTagName().equals(name)) {
				found.add((Element) node);
			}
		}
		return found;
	}

	private static Item xmlItem(final Element item) {
		return new Item() {
			@Override
			public String get(String path) {
				Element current = item;
				if (".".equals(path)) {
					return current.getTextContent();
				}
				for (String part : path.split("\\.")) {
					if (part.startsWith("@")) {
						String attribute = current.getAttribute(part.substring(1));
						return attribute.isEmpty() ? null : attribute;
					}
					List<Element> found = children(current, part);
					if (found.isEmpty()) {
						return null;
					}
					current = found.get(0);
				}
				return current.getTextContent();
			}
		};
	}

	static XMLStreamReader xmlStream(InputStream in) throws XMLStreamException {
		XMLInputFactory factory = XMLInputFactory.newInstance();
		factory.setProperty(XMLInputFactory.SUPPORT_DTD, Boolean.FALSE);
		factory.setProperty("javax.xml.stream.isSupportingExternalEntities", Boolean.FALSE);
		return factory.createXMLStreamReader(in);
	}

	/** 요소 경로(점으로 잇고 맨 바깥부터)가 나오는 데까지만 읽습니다. */
	private static boolean xmlHas(File file, String path) throws IOException, XMLStreamException {
		try (InputStream in = Files.newInputStream(file.toPath())) {
			XMLStreamReader xml = xmlStream(in);
			List<String> open = new ArrayList<String>();
			while (xml.hasNext()) {
				int event = xml.next();
				if (event == XMLStreamConstants.START_ELEMENT) {
					open.add(xml.getLocalName());
					if (String.join(".", open).equals(path)) {
						return true;
					}
				} else if (event == XMLStreamConstants.END_ELEMENT) {
					open.remove(open.size() - 1);
				}
			}
			return false;
		}
	}

	// ----- csv -----

	private void readCsv(File file, FindingSink sink, List<String> unmapped) throws IOException {
		try (BufferedReader in = reader(file)) {
			final List<String> header = csvRecord(in);
			if (header == null) {
				return;
			}
			for (List<String> row = csvRecord(in); row != null; row = csvRecord(in)) {
				if (row.size() == 1 && row.get(0).isEmpty()) {
					continue;
				}
				final List<String> values = row;
				emit(new Item() {
					@Override
					public String get(String path) {
						int index = header.indexOf(path);
						return index < 0 || index >= values.size() ? null : values.get(index);
					}
				}, sink, unmapped);
			}
		}
	}

	/**
	 * <pre>
	 * CSV 한 건을 읽습니다. 따옴표로 감싼 칸에는 쉼표와 줄바꿈이 들어갈 수 있고 ""은 따옴표 한 글자입니다. 끝이면 null입니다.
	 * </pre>
	 */
	static List<String> csvRecord(Reader in) throws IOException {
		int c = in.read();
		if (c < 0) {
			return null;
		}
		List<String> record = new ArrayList<String>();
		StringBuilder cell = new StringBuilder();
		boolean quoted = false;
		while (c >= 0) {
			if (quoted) {
				if (c != '"') {
					cell.append((char) c);
				} else {
					in.mark(1);
					int next = in.read();
					if (next == '"') {
						cell.append('"');
					} else {
						quoted = false;
						if (next >= 0) {
							in.reset();
						}
					}
				}
			} else if (c == '"' && cell.length() == 0) {
				quoted = true;
			} else if (c == ',') {
				record.add(cell.toString());
				cell.setLength(0);
			} else if (c == '\n') {
				break;
			} else if (c != '\r') {
				cell.append((char) c);
			}
			c = in.read();
		}
		record.add(cell.toString());
		return record;
	}

	/** 맨 앞의 BOM을 건너뛴 읽기 객체 */
	static BufferedReader reader(File file) throws IOException {
		BufferedReader in = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8);
		in.mark(1);
		if (in.read() != '\uFEFF') {
			in.reset();
		}
		return in;
	}

	/** 빈칸이 아닌 첫 글자. 없으면 0입니다. */
	static char firstChar(File file) throws IOException {
		try (BufferedReader in = reader(file)) {
			for (int c = in.read(); c >= 0; c = in.read()) {
				if (!Character.isWhitespace(c)) {
					return (char) c;
				}
			}
		} catch (java.nio.charset.MalformedInputException e) {
			return 0;
		}
		return 0;
	}

}
