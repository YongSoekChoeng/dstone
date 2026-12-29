package net.dstone.ai.tools.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** <pre>JSON 원본의 모양과 서로의 참조를 검사하는 Tool을 서버 없이 확인합니다.</pre> */
class JsonCheckToolTest {

	@TempDir
	Path dir;

	private final JsonCheckTool tool = new JsonCheckTool();

	private String file(String name, String json) throws Exception {
		Path path = this.dir.resolve(name);
		Files.writeString(path, json, StandardCharsets.UTF_8);
		return path.toString();
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> problems(Map<String, Object> result) {
		return (List<Map<String, Object>>) result.get("problems");
	}

	private static final Map<String, Object> SCHEMA = Map.of("rows(array)", Map.of("id", "string", "n?", "integer"), "kind(enum)", List.of("a", "b"));

	@Test
	void 모양이_맞으면_ok_아니면_어디가_틀렸는지_준다() throws Exception {
		assertThat(this.tool.checkJson(this.file("a.json", "{\"rows\":[{\"id\":\"a\"}],\"kind\":\"a\",\"more\":1}"), SCHEMA))
			.containsEntry("route", "ok");

		Map<String, Object> result = this.tool.checkJson(this.file("b.json", "{\"rows\":[{\"id\":1}],\"kind\":\"z\"}"), SCHEMA);
		assertThat(result).containsEntry("route", "problem");
		assertThat(problems(result)).hasSize(2);
		assertThat(problems(result)).anyMatch(one -> String.valueOf(one.get("path")).contains("rows"));
		assertThat(problems(result)).allMatch(one -> one.get("message") != null);
	}

	@Test
	void 파일_문제는_problem이고_틀린_스키마는_실패다() throws Exception {
		assertThat(this.tool.checkJson(this.dir.resolve("none.json").toString(), "string")).containsEntry("route", "problem");
		assertThat(this.tool.checkJson(this.file("c.json", "{"), "string")).containsEntry("route", "problem");
		assertThat(this.tool.checkJson(this.file("d.json", "\"a\""), "text")).containsEntry("success", false);
	}

	private static Map<String, Object> rule(String from, String to, String kind) {
		return Map.<String, Object>of("from", from, "to", to, "kind", kind, "message", "m");
	}

	@Test
	void exists는_값마다_상대에_있어야_한다() throws Exception {
		String a = this.file("a.json", "{\"rows\":[{\"ref\":\"x\"},{\"ref\":[\"y\",\"z\"]},{\"other\":1}]}");
		Map<String, Object> sources = Map.of("a", a, "b", List.of(Map.of("id", "x"), Map.of("id", "y")));

		Map<String, Object> result = this.tool.checkLinks(sources, List.of(rule("a.rows[].ref", "b[].id", "exists")), null);

		assertThat(result).containsEntry("route", "problem");
		assertThat(problems(result)).containsExactly(Map.of("rule", "m", "value", "z", "where", "a.rows[1].ref[1]"));
		assertThat(this.tool.checkLinks(sources, List.of(rule("b[].id", "a.rows[].ref", "exists")), null)).containsEntry("route", "ok");
	}

	@Test
	void contains는_상대_글_안에_글자_그대로_있어야_한다() {
		Map<String, Object> sources = Map.of("a", Map.of("values", List.of("AB_C", "D_E")),
			"b", Map.of("rows", List.of(Map.of("text", "x AB_C y"), Map.of("more", Map.of("t", "D E")))));

		Map<String, Object> result = this.tool.checkLinks(sources, List.of(rule("a.values", "b.rows[]", "contains")), null);

		assertThat(problems(result)).containsExactly(Map.of("rule", "m", "value", "D_E", "where", "a.values[1]"));
	}

	@Test
	void required면_from이_아무것도_고르지_못할_때도_problem이다() {
		Map<String, Object> sources = Map.of("a", Map.of("rows", List.of(Map.of("ref", "x"), Map.of("ref", " "))), "b", List.of(Map.of("id", "x")));
		Map<String, Object> wrongPath = new LinkedHashMap<String, Object>(rule("a.row[].ref", "b[].id", "exists"));
		assertThat(this.tool.checkLinks(sources, List.of(wrongPath), null)).containsEntry("route", "ok");

		wrongPath.put("required", true);
		Map<String, Object> result = this.tool.checkLinks(sources, List.of(wrongPath), null);
		assertThat(result).containsEntry("route", "problem");
		assertThat(problems(result)).containsExactly(Map.of("rule", "m", "value", "", "where", "a.row[].ref"));

		Map<String, Object> filled = new LinkedHashMap<String, Object>(rule("a.rows[].ref", "b[].id", "exists"));
		filled.put("required", true);
		assertThat(this.tool.checkLinks(sources, List.of(filled), null)).containsEntry("route", "ok");
	}

	@Test
	void 못_읽은_원본은_problem이고_틀린_규칙은_실패다() {
		Map<String, Object> sources = Map.of("a", this.dir.resolve("none.json").toString());

		Map<String, Object> result = this.tool.checkLinks(sources, List.of(rule("a.x", "a.y", "exists")), null);

		assertThat(result).containsEntry("route", "problem");
		assertThat(problems(result)).hasSize(1);
		assertThat(this.tool.checkLinks(sources, List.of(rule("a.x", "a.y", "equals")), null)).containsEntry("success", false);
		assertThat(this.tool.checkLinks(sources, List.of(rule("a.x", "z.y", "exists")), null)).containsEntry("success", false);
		assertThat(this.tool.checkLinks(sources, List.of(), null)).containsEntry("success", false);
	}

	@Test
	void unique는_두_번_나온_값을_limit는_너무_긴_목록을_잡는다() {
		Map<String, Object> sources = Map.of("p", Map.of("rows", List.of(
			Map.of("id", "R1", "refs", List.of("a", "b", "c"), "status", "x"),
			Map.of("id", "R2", "refs", List.of("c"), "status", "x"),
			Map.of("id", "R3", "refs", List.of("d", "e", "f"), "status", "y"))));

		Map<String, Object> twice = this.tool.checkLinks(sources, List.of(Map.of("from", "p.rows[].refs[]", "kind", "unique", "message", "m")), null);
		assertThat(problems(twice)).containsExactly(Map.of("rule", "m", "value", "c", "where", "p.rows[0].refs[2], p.rows[1].refs[0]"));

		Map<String, Object> limit = new LinkedHashMap<String, Object>(Map.of("from", "p.rows[]", "kind", "limit", "count", "refs", "max", 2, "message", "m"));
		assertThat(problems(this.tool.checkLinks(sources, List.of(limit), null))).hasSize(2);
		limit.put("where", Map.of("status", "x"));
		assertThat(problems(this.tool.checkLinks(sources, List.of(limit), null))).containsExactly(Map.of("rule", "m", "value", "R1: 3개(2개까지)", "where", "p.rows[0].refs"));
		limit.remove("max");
		assertThat(this.tool.checkLinks(sources, List.of(limit), null)).containsEntry("success", false);
	}

	@Test
	void where로_고른_항목만_상대에_있는지_보고_filled는_빈_칸을_잡는다() {
		Map<String, Object> sources = Map.of("s", Map.of("rows", List.of(Map.of("id", "A", "kind", "x"), Map.of("id", "B", "kind", "y"))),
			"d", Map.of("rows", List.of(Map.of("id", "C", "note", " "), Map.of("id", "D", "note", "ok"))));
		Map<String, Object> exists = Map.of("from", "s.rows[].id", "to", "d.rows[].id", "kind", "exists", "message", "m", "where", Map.of("kind", "x"));
		assertThat(problems(this.tool.checkLinks(sources, List.of(exists), null))).containsExactly(Map.of("rule", "m", "value", "A", "where", "s.rows[0].id"));
		Map<String, Object> filled = new LinkedHashMap<String, Object>(Map.of("from", "d.rows[]", "kind", "filled", "field", "note", "message", "m"));
		assertThat(problems(this.tool.checkLinks(sources, List.of(filled), null))).containsExactly(Map.of("rule", "m", "value", "C", "where", "d.rows[0].note"));
		filled.remove("field");
		assertThat(this.tool.checkLinks(sources, List.of(filled), null)).containsEntry("success", false);
	}

	@Test
	void file은_폴더_아래_실제로_있는_파일의_상대경로인지_본다() throws Exception {
		Files.createDirectories(this.dir.resolve("root/front/src/views"));
		Files.writeString(this.dir.resolve("root/front/src/views/List.vue"), "x");
		Files.writeString(this.dir.resolve("outside.txt"), "x");
		String root = this.dir.resolve("root").toString();
		Map<String, Object> sources = Map.of("p", Map.of("rows", List.of(
			Map.of("file", "front/src/views/List.vue", "kind", "old"),
			Map.of("file", "src/front/src/views/List.vue", "kind", "old"),
			Map.of("file", "src/views/List.vue", "kind", "old"),
			Map.of("file", "front/none.js", "kind", "old"),
			Map.of("file", "front/none.js", "kind", "old"),
			Map.of("file", "", "kind", "old"),
			Map.of("file", "front/src", "kind", "old"),
			Map.of("file", "../outside.txt", "kind", "old"),
			Map.of("file", "front/later.js", "kind", "new"))));
		Map<String, Object> rule = Map.of("from", "p.rows[].file", "kind", "file", "message", "m", "where", Map.of("kind", "old"));

		assertThat(problems(this.tool.checkLinks(sources, List.of(rule), root))).containsExactly(
			Map.of("rule", "m (실제로 있는 경로: front/src/views/List.vue)", "value", "src/front/src/views/List.vue", "where", "p.rows[1].file"),
			Map.of("rule", "m (실제로 있는 경로: front/src/views/List.vue)", "value", "src/views/List.vue", "where", "p.rows[2].file"),
			Map.of("rule", "m", "value", "front/none.js", "where", "p.rows[3].file, p.rows[4].file"),
			Map.of("rule", "m", "value", "front/src", "where", "p.rows[6].file"),
			Map.of("rule", "m", "value", "../outside.txt", "where", "p.rows[7].file"));
		// 볼 폴더를 모르면 file 규칙은 보지 않는다. 없는 폴더면 보지 않았다고 남긴다
		assertThat(this.tool.checkLinks(sources, List.of(rule), "")).containsEntry("route", "ok");
		assertThat(this.tool.checkLinks(sources, List.of(rule), root + "/none")).containsEntry("route", "ok").containsKey("notice");
	}

}
