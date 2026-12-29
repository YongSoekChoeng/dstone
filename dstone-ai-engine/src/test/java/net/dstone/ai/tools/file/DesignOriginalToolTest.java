package net.dstone.ai.tools.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import com.fasterxml.jackson.databind.ObjectMapper;


/** <pre>원본(JSON)을 검사하고(checkLinks) 일부를 고치고(editItemText) 문서를 그리는(renderTemplate) Tool의 새 기능을 서버 없이 확인합니다.</pre> */
class DesignOriginalToolTest {

	@TempDir
	Path dir;

	private final ObjectMapper mapper = new ObjectMapper();
	private FileTool fileTool;
	private DocumentTool documentTool;
	private final JsonCheckTool check = new JsonCheckTool();

	@BeforeEach
	void setUp() {
		this.fileTool = new FileTool();
		ReflectionTestUtils.setField(this.fileTool, "environment", new MockEnvironment());
		this.documentTool = new DocumentTool();
		ReflectionTestUtils.setField(this.documentTool, "fileTool", this.fileTool);
	}

	@Test
	@SuppressWarnings("unchecked")
	void 참조_검사는_목록_to와_absent와_present와_split을_지원한다() {
		Map<String, Object> sources = new LinkedHashMap<String, Object>();
		sources.put("design", Map.of("changes", List.of(Map.of("id", "CH-01", "after", "col SUS_DT", "behaviors", List.of("B-01", "B-02"))),
			"ddl", List.of(Map.of("id", "DDL-01", "sql", "ADD SUS_RSN")), "decisions", List.of(Map.of("values", List.of("SUS_DT", "SUS_RSN", "PAY_DT")))));
		sources.put("na", List.of(Map.of("behavior", "B-02, B-09")));
		sources.put("plan", Map.of("items", List.of(Map.of("changeRefs", List.of("CH-01", "DDL-01", "CH-09")))));
		sources.put("db", List.of(Map.of("id", "CH-01")));
		sources.put("empty", "");

		List<Map<String, Object>> rules = new ArrayList<Map<String, Object>>();
		rules.add(Map.of("from", "plan.items[].changeRefs[]", "to", List.of("design.changes[].id", "design.ddl[].id"), "kind", "exists", "message", "refs"));
		rules.add(Map.of("from", "design.changes[].behaviors[]", "to", "na[].behavior", "kind", "absent", "split", Boolean.TRUE, "message", "na"));
		rules.add(Map.of("from", "design.decisions[].values[]", "to", List.of("design.changes", "design.ddl"), "kind", "contains", "message", "values"));
		rules.add(Map.of("from", "db[].id", "to", "design.ddl[].sql", "kind", "present", "message", "present"));
		rules.add(Map.of("from", "db[].id", "to", "empty[].sql", "kind", "present", "message", "no-ddl"));

		Map<String, Object> result = this.check.checkLinks(sources, rules, null);

		assertThat(result.get("route")).isEqualTo("problem");
		List<String> found = new ArrayList<String>();
		for (Map<String, Object> problem : (List<Map<String, Object>>) result.get("problems")) {
			found.add(problem.get("rule") + ":" + problem.get("value"));
		}
		assertThat(found).containsExactly("refs:CH-09", "na:B-02", "values:PAY_DT", "no-ddl:");
	}

	@Test
	void 원본_항목의_글_일부만_고친다() throws Exception {
		Path file = this.dir.resolve("d.json");
		Files.writeString(file, "{\"changes\": [{\"id\": \"CH-01\", \"after\": \"a();\\n\\tb();\\n\\tc();\"}, {\"id\": \"CH-02\", \"after\": \"x x\"}]}",
			StandardCharsets.UTF_8);
		String path = file.toString();

		assertThat(this.fileTool.editItemText(path, "CH-01", "after", "    b();\n    c();", "    b();\n    z();", null, "changes")).startsWith("고쳤습니다");
		assertThat(this.after(file, 0)).isEqualTo("a();\n\tb();\n\tz();");

		String before = Files.readString(file);
		assertThat(this.fileTool.editItemText(path, "CH-02", "after", "x", "y", null, "changes")).startsWith("실패").contains("2번");
		assertThat(this.fileTool.editItemText(path, "CH-02", "after", "none", "y", null, "changes")).startsWith("실패");
		assertThat(this.fileTool.editItemText(path, "CH-09", "after", "x", "y", null, "changes")).startsWith("실패");
		assertThat(this.fileTool.editItemText(path, "CH-02", "title", "x", "y", null, "changes")).startsWith("실패");
		assertThat(Files.readString(file)).isEqualTo(before);
	}

	@Test
	void 문서를_그릴_때_거르고_차이를_붙이고_비면_지운다() throws Exception {
		File design = this.dir.resolve("d.json").toFile();
		Files.writeString(design.toPath(), "{\"changes\": [{\"id\": \"CH-01\", \"file\": \"" + this.dir.toString().replace("\\", "/")
			+ "/a/B.java\", \"before\": \"x\", \"after\": \"y\\n```\"}], \"ddl\": [{\"sql\": \"SELECT 1\"}]}");
		Path ledger = this.dir.resolve("l.json");
		Files.writeString(ledger, "[{\"id\": \"D-01\", \"status\": \"열림\", \"documents\": [\"a.md\"]}, {\"id\": \"D-02\", \"status\": \"답함\", \"documents\": [\"b.md\"]}]");
		String out = this.dir.resolve("out.md").toString();

		String text = this.documentTool.renderTemplate("{{#open}}{{id}}{{/open}}|{{#design.changes}}{{file}}\n````diff\n{{{diff}}}\n````{{/design.changes}}", null, out,
			Map.of("design", design.toString(), "ledger", ledger.toString()),
			null, null,
			List.of(Map.of("list", "ledger", "contains", Map.of("documents", "a.md"), "where", Map.of("status", "열림"), "outField", "open")),
			List.of(Map.of("list", "design.changes", "field", "file", "root", this.dir.toString())),
			List.of(Map.of("list", "design.changes", "beforeField", "before", "afterField", "after", "outField", "diff")), null);

		assertThat(text).startsWith("D-01|a/B.java").contains("-x").contains("+y").contains("+```");

		Path ddlDoc = this.dir.resolve("ddl.md");
		Map<String, String> sources = Map.of("design", design.toString());
		this.draw(ddlDoc, sources);
		assertThat(Files.readString(ddlDoc)).isEqualTo("SELECT 1");

		// 비면 지난 문서를 지우고, 원본을 읽지 못하면 그대로 둔다
		Files.writeString(design.toPath(), "{\"ddl\": []}");
		this.draw(ddlDoc, sources);
		assertThat(ddlDoc).doesNotExist();
		Files.writeString(ddlDoc, "keep");
		this.draw(ddlDoc, Map.of("design", this.dir.resolve("none.json").toString()));
		assertThat(ddlDoc).hasContent("keep");
	}

	private void draw(Path out, Map<String, String> sources) {
		this.documentTool.renderTemplate("{{#design.ddl}}{{{sql}}}{{/design.ddl}}", null, out.toString(), sources, null, null, null, null, null, "design.ddl");
	}

	private String after(Path file, int index) throws Exception {
		return this.mapper.readTree(file.toFile()).get("changes").get(index).get("after").asText();
	}

}
