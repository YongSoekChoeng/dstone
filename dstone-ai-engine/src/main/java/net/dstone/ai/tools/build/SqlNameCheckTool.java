package net.dstone.ai.tools.build;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.EntityResolver;
import org.xml.sax.InputSource;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;
import net.dstone.ai.common.project.ProjectStore;
import net.dstone.ai.tools.file.FileTool;
import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * 개발 결과의 SQL 매퍼(XML)에 적힌 테이블·칸 이름이 개발 DB에 실제로 있는지 봅니다(TOOL step 전용).
 * 이름이 틀린 SQL은 컴파일과 형식 확인을 그대로 지나가고, 화면에서 눌러 봐야 드러납니다.
 *
 * - 원본과 달라진 문장만 봅니다. 원래 있던 SQL은 이번에 고칠 것이 아닙니다.
 * - DB는 구조(메타데이터)만 봅니다. 행은 읽지 않고 SQL을 실행하지도 않습니다.
 * - 프로젝트에 DB가 여럿이면 어느 하나에라도 있으면 맞는 이름입니다. 문장이 어느 DB로 가는지는 여기서 알 수 없습니다.
 * - 아직 반영하지 않은 DDL 문서(ddlFile)에 나오는 이름은 문제로 치지 않고 pending으로 알립니다.
 * - 실행할 때 정해지는 이름, 다른 스키마나 DB 링크의 이름은 대조하지 못한 것(unknown)으로 셉니다.
 * DB에 접속하지 못하면 막지 않습니다(route none과 이유).
 * 결과: {route: none | ok | problem, problems, pending, unknown, checked, message}
 * </pre>
 */
@AiTool(stepOnly = true)
public class SqlNameCheckTool extends BaseObject {

	/** 문장으로 보는 태그 */
	private static final Set<String> STATEMENTS = Set.of("select", "insert", "update", "delete", "statement", "procedure", "selectkey");
	/** 문제를 이만큼만 적습니다 */
	private static final int MAX_PROBLEMS = 50;

	@Autowired
	private ProjectStore projectStore;

	@ReplaySafe(read = { "overlayDir", "sourceDir", "ddlFile" })
	@Tool(description = "개발 결과 폴더의 SQL 매퍼 XML에서 원본과 달라진 문장의 테이블·칸 이름이 프로젝트의 개발 DB에 있는지 구조만 보고 확인한다. "
		+ "{route: none | ok | problem, problems, pending, unknown, checked, message}")
	public Map<String, Object> checkSqlNames(@ToolParam(description = "프로젝트ID") String projectId,
		@ToolParam(description = "개발 결과 폴더의 절대경로(원본 루트 기준 같은 경로로 파일이 들어 있다)") String overlayDir,
		@ToolParam(required = false, description = "원본 소스 루트의 절대경로. 비우면 모든 문장을 본다") String sourceDir,
		@ToolParam(required = false, description = "아직 반영하지 않았을 수 있는 DDL 문서의 절대경로") String ddlFile) {
		File overlay = overlayDir == null ? null : new File(overlayDir.strip());
		if (overlay == null || !overlay.isDirectory()) {
			return result("none", List.of(), List.of(), 0, 0, "개발 결과 폴더가 없습니다.");
		}
		Map<String, String> statements;
		try {
			statements = changedStatements(overlay.toPath(), sourceDir);
		} catch (IOException e) {
			return result("none", List.of(), List.of(), 0, 0, "개발 결과 폴더를 읽지 못했습니다: " + e.getMessage());
		}
		if (statements.isEmpty()) {
			return result("none", List.of(), List.of(), 0, 0, "바뀐 SQL이 없습니다.");
		}
		List<Connection> connections = new ArrayList<Connection>();
		try {
			List<Schema> schemas = new ArrayList<Schema>();
			for (Map<String, String> db : this.projectDbs(projectId)) {
				Connection connection = DriverManager.getConnection(db.get("url"), db.get("username"), db.get("password"));
				connections.add(connection);
				schemas.add(new Schema(connection, db.get("schema")));
			}
			if (schemas.isEmpty()) {
				return result("none", List.of(), List.of(), 0, 0, "프로젝트 관리에 이 프로젝트의 DB가 없어 SQL의 이름을 확인하지 못했습니다.");
			}
			return compare(statements, schemas, readDdl(ddlFile));
		} catch (SQLException | RuntimeException e) {
			// 접속 정보나 DB의 문제이지 개발 결과의 문제가 아닙니다
			return result("none", List.of(), List.of(), 0, 0, "개발 DB를 볼 수 없어 SQL의 이름을 확인하지 못했습니다: " + e.getMessage());
		} finally {
			for (Connection connection : connections) {
				try {
					connection.close();
				} catch (SQLException e) {
					this.warn("DB 연결을 닫지 못했습니다: " + e.getMessage());
				}
			}
		}
	}

	private static Map<String, Object> compare(Map<String, String> statements, List<Schema> schemas, String ddl) throws SQLException {
		List<String> problems = new ArrayList<String>();
		List<String> pending = new ArrayList<String>();
		int unknown = 0;
		int checked = 0;
		for (Map.Entry<String, String> statement : statements.entrySet()) {
			SqlNames names = SqlNames.of(statement.getValue());
			unknown += names.unknown;
			for (Map.Entry<String, Set<String>> table : names.tables.entrySet()) {
				List<Set<String>> found = new ArrayList<Set<String>>();
				for (Schema schema : schemas) {
					Set<String> columns = schema.columns(table.getKey());
					if (columns != null) {
						found.add(columns);
					}
				}
				if (found.isEmpty()) {
					if (table.getKey().indexOf('.') >= 0) {
						// 다른 스키마의 테이블은 이 접속으로 보이지 않을 수 있습니다
						unknown++;
					} else if (mentions(ddl, table.getKey())) {
						addOnce(pending, table.getKey());
					} else {
						problems.add(statement.getKey() + ": 테이블 " + table.getKey() + "이(가) DB에 없습니다.");
					}
					continue;
				}
				checked++;
				for (String column : table.getValue()) {
					boolean exists = false;
					for (Set<String> columns : found) {
						// 칸을 알려 주지 않는 객체(동의어 등)는 있는 것으로 봅니다
						exists = exists || columns.isEmpty() || columns.contains(column.toUpperCase(Locale.ROOT));
					}
					if (exists) {
						checked++;
					} else if (mentions(ddl, column)) {
						addOnce(pending, table.getKey() + "." + column);
					} else {
						problems.add(statement.getKey() + ": 칸 " + table.getKey() + "." + column + "이(가) DB에 없습니다.");
					}
				}
			}
		}
		int total = problems.size();
		if (total > MAX_PROBLEMS) {
			problems = new ArrayList<String>(problems.subList(0, MAX_PROBLEMS));
			problems.add("외 " + (total - MAX_PROBLEMS) + "건");
		}
		StringBuilder message = new StringBuilder();
		message.append(total == 0 ? "바뀐 SQL의 테이블·칸 이름이 개발 DB와 맞습니다(이름 " + checked + "개 대조)."
			: "바뀐 SQL에 개발 DB에 없는 이름이 있습니다: " + String.join(" ", problems));
		if (!pending.isEmpty()) {
			message.append(" DDL 문서에는 있고 DB에는 아직 없는 이름: ").append(String.join(", ", pending)).append('.');
		}
		if (unknown > 0) {
			message.append(" 실행할 때 정해지거나 다른 스키마의 이름이라 대조하지 못한 것 ").append(unknown).append("개.");
		}
		return result(total == 0 ? "ok" : "problem", problems, pending, unknown, checked, message.toString());
	}

	/** 여러 SQL이 같은 이름을 쓰면 한 번만 적습니다. */
	private static void addOnce(List<String> names, String name) {
		if (!names.contains(name)) {
			names.add(name);
		}
	}

	private static Map<String, Object> result(String route, List<String> problems, List<String> pending, int unknown, int checked, String message) {
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("route", route);
		result.put("problems", problems);
		result.put("pending", pending);
		result.put("unknown", Integer.valueOf(unknown));
		result.put("checked", Integer.valueOf(checked));
		result.put("message", message);
		return result;
	}

	private List<Map<String, String>> projectDbs(String projectId) {
		List<Map<String, String>> dbs = new ArrayList<Map<String, String>>();
		if (projectId != null) {
			for (Map.Entry<String, Map<String, String>> entry : this.projectStore.connections().entrySet()) {
				if (entry.getKey().startsWith(projectId.strip() + ".") && entry.getValue().get("url") != null && !entry.getValue().get("url").isBlank()) {
					dbs.add(entry.getValue());
				}
			}
		}
		return dbs;
	}

	private static String readDdl(String ddlFile) {
		File file = ddlFile == null || ddlFile.isBlank() ? null : new File(ddlFile.strip());
		try {
			return file == null || !file.isFile() ? "" : Files.readString(file.toPath(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			return "";
		}
	}

	private static boolean mentions(String ddl, String name) {
		return !ddl.isEmpty() && Pattern.compile("(?iu)(?<![\\w$#])" + Pattern.quote(name) + "(?![\\w$#])").matcher(ddl).find();
	}

	/* ------------------------------ 매퍼에서 문장 꺼내기 ------------------------------ */

	/** "파일 이름 문장ID" → SQL 글. 원본의 같은 파일에 같은 글로 있는 문장은 뺍니다. */
	private static Map<String, String> changedStatements(final Path overlay, String sourceDir) throws IOException {
		final List<Path> files = new ArrayList<Path>();
		Files.walkFileTree(overlay, new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
				if (attrs.isRegularFile() && file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".xml")) {
					files.add(file);
				}
				return FileVisitResult.CONTINUE;
			}
		});
		Map<String, String> changed = new TreeMap<String, String>();
		for (Path file : files) {
			String relative = overlay.relativize(file).toString().replace('\\', '/');
			Map<String, String> before = sourceDir == null || sourceDir.isBlank() ? Map.of() : statements(new File(sourceDir.strip(), relative));
			for (Map.Entry<String, String> statement : statements(file.toFile()).entrySet()) {
				if (!statement.getValue().equals(before.get(statement.getKey()))) {
					changed.put(relative + " " + statement.getKey(), statement.getValue());
				}
			}
		}
		return changed;
	}

	/** 매퍼 XML의 문장들(문장 ID → SQL 글). 매퍼가 아니거나 읽지 못하면 비어 있습니다(형식 오류는 checkSources가 알립니다). */
	static Map<String, String> statements(File file) {
		Map<String, String> statements = new LinkedHashMap<String, String>();
		String text = file.isFile() ? FileTool.readText(file) : null;
		if (text == null || !(text.contains("<mapper") || text.contains("<sqlMap"))) {
			return statements;
		}
		Element root;
		try {
			root = parse(text).getDocumentElement();
		} catch (Exception e) {
			return statements;
		}
		if (!"mapper".equals(root.getTagName()) && !"sqlMap".equals(root.getTagName())) {
			return statements;
		}
		Map<String, Element> fragments = new LinkedHashMap<String, Element>();
		for (Element child : children(root)) {
			if ("sql".equals(child.getTagName())) {
				fragments.put(child.getAttribute("id"), child);
			}
		}
		for (Element child : children(root)) {
			if (STATEMENTS.contains(child.getTagName().toLowerCase(Locale.ROOT))) {
				String id = child.getAttribute("id");
				StringBuilder sql = new StringBuilder();
				append(child, fragments, new HashSet<String>(), sql);
				statements.put(statements.containsKey(id) ? id + "(" + child.getAttribute("databaseId") + ")" : id, sql.toString());
				for (Element key : children(child)) {
					if ("selectkey".equalsIgnoreCase(key.getTagName())) {
						StringBuilder keySql = new StringBuilder();
						append(key, fragments, new HashSet<String>(), keySql);
						statements.put(id + "(selectKey)", keySql.toString());
					}
				}
			}
		}
		return statements;
	}

	/** 태그 안의 글을 이어 붙입니다. 동적 SQL의 갈래는 모두 담고, 태그가 더하는 글자(SET, WHERE, 앞머리)도 넣습니다. */
	private static void append(Node node, Map<String, Element> fragments, Set<String> open, StringBuilder sql) {
		NodeList children = node.getChildNodes();
		for (int i = 0; i < children.getLength(); i++) {
			Node child = children.item(i);
			if (child.getNodeType() == Node.TEXT_NODE || child.getNodeType() == Node.CDATA_SECTION_NODE) {
				sql.append(child.getNodeValue());
				continue;
			}
			if (child.getNodeType() != Node.ELEMENT_NODE) {
				continue;
			}
			Element element = (Element) child;
			String tag = element.getTagName();
			if ("selectkey".equalsIgnoreCase(tag) || "bind".equals(tag) || "property".equals(tag)) {
				continue;
			}
			sql.append(' ');
			if ("include".equals(tag)) {
				String id = element.getAttribute("refid");
				id = id.substring(id.lastIndexOf('.') + 1);
				if (fragments.containsKey(id) && open.add(id)) {
					append(fragments.get(id), fragments, open, sql);
					open.remove(id);
				} else {
					// 다른 파일의 조각은 무엇이 들었는지 모릅니다
					sql.append(SqlNames.UNKNOWN);
				}
			} else {
				String prefix = "set".equals(tag) ? "SET" : "where".equals(tag) ? "WHERE" : "foreach".equals(tag) ? element.getAttribute("open")
					: element.hasAttribute("prefix") ? element.getAttribute("prefix") : element.getAttribute("prepend");
				sql.append(prefix).append(' ');
				append(element, fragments, open, sql);
				sql.append(' ').append("foreach".equals(tag) ? element.getAttribute("close") : element.getAttribute("suffix"));
			}
			sql.append(' ');
		}
	}

	private static List<Element> children(Element parent) {
		List<Element> elements = new ArrayList<Element>();
		NodeList children = parent.getChildNodes();
		for (int i = 0; i < children.getLength(); i++) {
			if (children.item(i).getNodeType() == Node.ELEMENT_NODE) {
				elements.add((Element) children.item(i));
			}
		}
		return elements;
	}

	private static Document parse(String text) throws Exception {
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
		factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
		factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
		DocumentBuilder builder = factory.newDocumentBuilder();
		builder.setErrorHandler(null);
		builder.setEntityResolver(new EntityResolver() {
			@Override
			public InputSource resolveEntity(String publicId, String systemId) {
				return new InputSource(new ByteArrayInputStream(new byte[0]));
			}
		});
		return builder.parse(new InputSource(new StringReader(text.startsWith("\uFEFF") ? text.substring(1) : text)));
	}

	/* ------------------------------ DB 구조 ------------------------------ */

	/** 접속 하나의 테이블 구조. 한 번 본 테이블은 다시 묻지 않습니다. */
	private static final class Schema {
		private final DatabaseMetaData meta;
		private final String catalog;
		private final String schema;
		private final Map<String, Set<String>> seen = new LinkedHashMap<String, Set<String>>();

		Schema(Connection connection, String schema) throws SQLException {
			this.meta = connection.getMetaData();
			this.catalog = connection.getCatalog();
			this.schema = schema == null || schema.isBlank() ? null : schema.strip();
		}

		/** 테이블의 칸 이름들(대문자). 테이블이 없으면 null, 있는데 칸을 알려 주지 않으면 빈 집합입니다. */
		Set<String> columns(String name) throws SQLException {
			String key = name.toUpperCase(Locale.ROOT);
			if (!this.seen.containsKey(key)) {
				this.seen.put(key, this.read(name));
			}
			return this.seen.get(key);
		}

		private Set<String> read(String name) throws SQLException {
			int dot = name.lastIndexOf('.');
			String table = name.substring(dot + 1);
			String owner = dot < 0 ? null : name.substring(name.lastIndexOf('.', dot - 1) + 1, dot);
			// 앞에 붙인 이름은 DB 종류에 따라 스키마이거나 카탈로그입니다
			String[][] places = owner != null ? new String[][] { { this.catalog, owner }, { this.catalog, owner.toUpperCase(Locale.ROOT) }, { owner, null } }
				: this.schema == null ? new String[][] { { this.catalog, null } }
					: new String[][] { { this.catalog, this.schema }, { this.catalog, this.schema.toUpperCase(Locale.ROOT) }, { this.catalog, null } };
			for (String[] place : places) {
				for (String t : new String[] { table, table.toUpperCase(Locale.ROOT), table.toLowerCase(Locale.ROOT) }) {
					Set<String> columns = new HashSet<String>();
					try (ResultSet rs = this.meta.getColumns(place[0], place[1], t, null)) {
						while (rs.next()) {
							// '_'는 아무 글자와도 맞는 문자라 비슷한 이름의 다른 테이블이 섞여 옵니다
							if (t.equalsIgnoreCase(rs.getString("TABLE_NAME"))) {
								columns.add(rs.getString("COLUMN_NAME").toUpperCase(Locale.ROOT));
							}
						}
					}
					if (!columns.isEmpty()) {
						return columns;
					}
					try (ResultSet rs = this.meta.getTables(place[0], place[1], t, null)) {
						while (rs.next()) {
							if (t.equalsIgnoreCase(rs.getString("TABLE_NAME"))) {
								return columns;
							}
						}
					}
				}
			}
			return null;
		}
	}

}
