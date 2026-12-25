package net.dstone.ai.tools.remediation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * <pre>
 * 스크립트 언어 레시피 적용: 작은 파일을 만들어 RecipeTool로 고치고, 결과 파일과 위치별 결과를 확인합니다.
 * </pre>
 */
class ScriptPartTest {

	private static final String FILE = "web/list.ts";

	private static final String SOURCE = "const run = () => {\r\n" //
			+ "  items.forEach(x => { load() });\r\n" //
			+ "    load();   // load();\r\n" //
			+ "  void load();\r\n" //
			+ "  const text = 'load();' + `${load()};`;\r\n" //
			+ "  /* load(); */\r\n" //
			+ "  api.load(id).then(cb);\r\n" //
			+ "  const kept = load();\r\n" //
			+ "};\r\n";

	@TempDir
	Path temp;

	private String source = SOURCE;

	@Test
	void prefixesCallAndKeepsEveryOtherByte() throws IOException {
		Map<String, Object> block = run(recipe("'{ $F() }'", "'{ void $F() }'"), 2);
		assertEquals(1, block.get("fixed"));
		assertEquals(SOURCE.replace("x => { load() }", "x => { void load() }"), changed());

		Files.delete(temp.resolve("overlay").resolve(FILE));
		Map<String, Object> statement = run(recipe("$F();", "void $F();"), 3);
		assertEquals(1, statement.get("fixed"));
		assertEquals(SOURCE.replace("    load();   //", "    void load();   //"), changed());
	}

	@Test
	void alreadyFixedAndNoMatch() throws IOException {
		Map<String, Object> result = run(recipe("$F();", "void $F();") + "skipWhen: ['void $F();']\n", 4, 8);
		assertEquals(1, result.get("skipped"));
		assertEquals(Map.of("noMatch", 1), result.get("failedByReason"));
		assertEquals(false, Files.exists(temp.resolve("overlay").resolve(FILE)));
	}

	@Test
	void holeTakesMemberChain() throws IOException {
		Map<String, Object> result = run(recipe("$X.then($Y)", "$X.done($Y)"), 7);
		assertEquals(1, result.get("fixed"));
		assertEquals(SOURCE.replace("api.load(id).then(cb)", "api.load(id).done(cb)"), changed());
	}

	@Test
	void stringsAndCommentsAreNotMatched() throws IOException {
		Map<String, Object> result = run(recipe("load()", "save()"), 5, 6);
		assertEquals(Map.of("noMatch", 2), result.get("failedByReason"));
	}

	@Test
	void brokenResultIsRolledBack() throws IOException {
		Map<String, Object> result = run(recipe("'{ $F() }'", "'{ void $F()'"), 2);
		assertEquals(Map.of("brokenSyntax", 1), result.get("failedByReason"));
		assertEquals(List.of(), result.get("changedFiles"));
	}

	@Test
	void unsupportedConditionAndImports() throws IOException {
		Map<String, Object> typed = run(recipe("$X.then($Y)", "$X.done($Y)") + "where:\n  - { hole: X, type: a.B }\n", 7);
		assertEquals(Map.of("unsupportedCondition", 1), typed.get("failedByReason"));
		Map<String, Object> imported = run(recipe("$X.then($Y)", "$X.done($Y)") + "imports: [a.B]\n", 7);
		assertEquals(Map.of("unsupportedImports", 1), imported.get("failedByReason"));
	}

	@Test
	void holeOnlyPatternIsTooLoose() throws IOException {
		Map<String, Object> result = run(recipe("$X", "void $X"), 2, 3);
		assertEquals(Map.of("patternTooLoose", 2), result.get("failedByReason"));
		assertEquals(List.of(), result.get("changedFiles"));
	}

	@Test
	void prefixInsertionOnlyAtStatementStart() throws IOException {
		source = "useless(){\n  load()\n}\nconst x = load()\nitems.map(load())\n";
		Map<String, Object> result = run(recipe("$F()", "void $F()"), 2, 4, 5);
		assertEquals(1, result.get("fixed"));
		assertEquals(Map.of("noMatch", 2), result.get("failedByReason"));
		assertEquals(source.replace("  load()\n", "  void load()\n"), changed());
	}

	@Test
	void expressionRewriteStaysAllowedInsideExpression() throws IOException {
		source = "if (a == null) {\n}\n";
		Map<String, Object> result = run(recipe("$X == null", "$X === null"), 1);
		assertEquals(1, result.get("fixed"));
		assertEquals(source.replace("==", "==="), changed());
	}

	private static String recipe(String find, String replace) {
		return "id: R-1\nbundle: B\nlanguage: typescript\nfind: " + find + "\nreplace: " + replace + "\n";
	}

	private Map<String, Object> run(String recipe, int... lines) throws IOException {
		Path app = temp.resolve("app");
		Files.createDirectories(app.resolve(FILE).getParent());
		Files.writeString(app.resolve(FILE), source, StandardCharsets.UTF_8);
		Path recipeFile = temp.resolve("recipe.yml");
		Files.writeString(recipeFile, recipe, StandardCharsets.UTF_8);
		StringBuilder findings = new StringBuilder();
		for (int i = 0; i < lines.length; i++) {
			findings.append("{\"id\":\"f" + i + "\",\"targetKind\":\"source\",\"file\":\"" + FILE + "\",\"line\":" + lines[i]
					+ ",\"groupKey\":\"B\"}\n");
		}
		Path findingsFile = temp.resolve("findings.jsonl");
		Files.writeString(findingsFile, findings.toString(), StandardCharsets.UTF_8);
		return new RecipeTool().applyRecipe(recipeFile.toString(), findingsFile.toString(), app.toString(),
				temp.resolve("overlay").toString(), "all", null, temp.resolve("result.json").toString(), null, null, null, null,
				null);
	}

	private String changed() throws IOException {
		return Files.readString(temp.resolve("overlay").resolve(FILE), StandardCharsets.UTF_8);
	}

}
