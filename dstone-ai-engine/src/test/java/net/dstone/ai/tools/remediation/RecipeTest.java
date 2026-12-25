package net.dstone.ai.tools.remediation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * <pre>
 * 레시피 적용: 가짜 Java 파일을 임시 폴더에 옮겨 놓고, 고친 결과와 위치별 결과를 확인합니다.
 * </pre>
 */
class RecipeTest {

	private static final String ORDER = "src/com/example/shop/Order.java";

	private static final String PAGE = "src/com/example/shop/Page.java";

	private static final String COMPARE = "id: R-1\n" + "bundle: B\n" + "find: $X.equals($Y)\n" + "replace: $X.compareTo($Y) == 0\n"
			+ "mark: behaviorChange\n" + "where:\n" + "  - { hole: X, type: java.math.BigDecimal }\n";

	@TempDir
	Path temp;

	private Path app;

	private Path overlay;

	@BeforeEach
	void copySources() throws IOException {
		app = temp.resolve("app");
		overlay = temp.resolve("overlay");
		Path from = new File("src/test/resources/remediation/recipe").toPath();
		for (String name : new String[] { ORDER, PAGE, "src/com/example/shop/Price.java" }) {
			Files.createDirectories(app.resolve(name).getParent());
			Files.copy(from.resolve(name), app.resolve(name));
		}
	}

	@Test
	void changesOnlyMatchingTypeAndKeepsEveryOtherByte() throws IOException {
		String original = read(app.resolve(ORDER));
		Map<String, Object> result = run(COMPARE, "all", finding(ORDER, line("return  total.equals"), null),
				finding(ORDER, line("return !total.equals"), null), finding(ORDER, line("samePrice") + 1, null),
				finding(ORDER, line("sameText") + 1, null), finding(ORDER, line("unknown(") + 1, null),
				finding(ORDER, line("done(") + 1, null), finding(ORDER, line("private BigDecimal"), null));

		assertEquals(2, result.get("fixed"));
		assertEquals(1, result.get("skipped"));
		assertEquals(4, result.get("failed"));
		assertEquals(Map.of("noMatch", 3, "typeUnresolved", 1), result.get("failedByReason"));
		List<?> failedAt = (List<?>) result.get("failedAt");
		assertTrue(failedAt.contains(ORDER + ":" + line("private BigDecimal") + " (noMatch)"), failedAt.toString());
		assertEquals("behaviorChange", result.get("mark"));
		assertEquals(List.of(ORDER), result.get("changedFiles"));
		// 바꾼 두 곳 말고는 원본과 같고, 원본 파일은 그대로입니다.
		assertEquals(original.replace("return  total.equals(other);", "return  total.compareTo(other) == 0;")
				.replace("return !total.equals(other);", "return !(total.compareTo(other) == 0);"), read(overlay.resolve(ORDER)));
		assertEquals(original, read(app.resolve(ORDER)));
	}

	@Test
	void sampleThenAllOnTopOfOverlay() throws IOException {
		String recipe = COMPARE + "imports: [java.util.Objects, java.math.BigDecimal]\n";
		String first = finding(ORDER, line("return  total.equals"), null);
		String second = finding(ORDER, line("return !total.equals"), null);

		Map<String, Object> sample = run(recipe, "sample", 1, first, second);
		assertEquals(1, sample.get("fixed"));

		Map<String, Object> all = run(recipe, "all", first, second);
		assertEquals(1, all.get("fixed"));
		assertEquals(1, all.get("skipped"));
		String changed = read(overlay.resolve(ORDER));
		assertTrue(changed.contains("return !(total.compareTo(other) == 0);"), changed);
		assertEquals(1, count(changed, "import java.util.Objects;"));
		assertEquals(1, count(changed, "import java.math.BigDecimal;"));
	}

	@Test
	void laterRecipeFindsLinesShiftedByEarlierOne() throws IOException {
		run(COMPARE + "imports: [java.util.Objects]\n", "all", finding(ORDER, line("return  total.equals"), null));

		Map<String, Object> result = run("id: R-2\nbundle: B\nfind: 'return a.equals(b);'\nreplace: 'return java.util.Objects.equals(a, b);'\n",
				"all", finding(ORDER, line("sameText") + 1, null));

		assertEquals(1, result.get("fixed"));
		String changed = read(overlay.resolve(ORDER));
		assertTrue(changed.contains("total.compareTo(other) == 0"), changed);
		assertEquals(1, count(changed, "java.util.Objects.equals(a, b)"));
		assertTrue(changed.indexOf("java.util.Objects.equals") > changed.indexOf("sameText"), changed);
	}

	@Test
	void annotationFilledFromFacts() throws IOException {
		String recipe = "id: R-3\nbundle: B\nfind: '@Route(value = $PATH)'\nreplace: '@Route(value = $PATH, verb = Verb.$VERB)'\n"
				+ "where:\n  - { hole: VERB, from: fact, fact: callerHttpMethod }\n";

		Map<String, Object> result = run(recipe, "all", finding(PAGE, line(PAGE, "\"/list\""), "GET"),
				finding(PAGE, line(PAGE, "\"/save\""), null));

		assertEquals(1, result.get("fixed"));
		assertEquals(Map.of("factMissing", 1), result.get("failedByReason"));
		assertEquals(read(app.resolve(PAGE)).replace("@Route(value = \"/list\")", "@Route(value = \"/list\", verb = Verb.GET)"),
				read(overlay.resolve(PAGE)));

		Map<String, Object> again = run(recipe, "all", finding(PAGE, line(PAGE, "\"/list\""), "GET"));
		assertEquals(1, again.get("skipped"));
	}

	@Test
	void skipWhenShapeAndEnclosingCondition() throws IOException {
		String recipe = "id: R-4\nbundle: B\nfind: return $V;\nreplace: return java.util.Optional.ofNullable($V).orElse(null);\n"
				+ "skipWhen: ['return null;']\nwhere:\n  - { method: list }\n";

		Map<String, Object> result = run(recipe, "all", finding(PAGE, line(PAGE, "return items()"), null),
				finding(PAGE, line(PAGE, "return null"), null));

		assertEquals(1, result.get("fixed"));
		assertEquals(1, result.get("skipped"));
	}

	@Test
	void heldRecipeIsSkippedAndEarlierOverlayIsBase() throws IOException {
		String recipe = "id: R-5\nbundle: B\nfind: return $V;\nreplace: return java.util.Optional.ofNullable($V).orElse(null);\nmark: careful\n";
		String found = finding(PAGE, line(PAGE, "return items()"), null);
		run(recipe, "all", found);
		Path recipeFile = temp.resolve("recipe.yml");
		Path findingsFile = temp.resolve("findings.jsonl");

		Map<String, Object> held = new RecipeTool().applyRecipe(recipeFile.toString(), findingsFile.toString(), app.toString(),
				temp.resolve("second").toString(), "all", null, temp.resolve("held.json").toString(), null, null, null,
				java.util.Arrays.asList("careful"), null);

		assertEquals(Boolean.TRUE, held.get("held"));
		assertEquals("careful", held.get("heldReason"));
		assertEquals(1, held.get("skipped"));
		assertFalse(Files.exists(temp.resolve("second")));

		// 앞 overlay에서 이미 고친 파일 위에 적용하므로 다시 고칠 곳이 없다
		Map<String, Object> based = new RecipeTool().applyRecipe(recipeFile.toString(), findingsFile.toString(), app.toString(),
				temp.resolve("third").toString(), "all", null, temp.resolve("based.json").toString(), null, null, overlay.toString(),
				null, null);

		assertEquals(0, based.get("fixed"));
	}

	private Map<String, Object> run(String recipe, String mode, String... findings) throws IOException {
		return run(recipe, mode, 3, findings);
	}

	private Map<String, Object> run(String recipe, String mode, int sampleSize, String... findings) throws IOException {
		Path recipeFile = temp.resolve("recipe.yml");
		Path findingsFile = temp.resolve("findings.jsonl");
		Files.writeString(recipeFile, recipe, StandardCharsets.UTF_8);
		List<String> lines = new ArrayList<String>();
		for (int i = 0; i < findings.length; i++) {
			lines.add(findings[i].replace("#ID", "f" + i));
		}
		Files.write(findingsFile, lines, StandardCharsets.UTF_8);
		return new RecipeTool().applyRecipe(recipeFile.toString(), findingsFile.toString(), app.toString(), overlay.toString(), mode,
				sampleSize, temp.resolve("result.json").toString(), null, null, null, null, null);
	}

	private String finding(String file, int line, String verb) {
		String facts = verb == null ? "" : ",\"facts\":{\"callerHttpMethod\":\"" + verb + "\"}";
		return "{\"id\":\"#ID\",\"targetKind\":\"source\",\"file\":\"" + file + "\",\"line\":" + line + ",\"groupKey\":\"B\"" + facts
				+ "}";
	}

	private int line(String text) throws IOException {
		return line(ORDER, text);
	}

	private int line(String file, String text) throws IOException {
		List<String> lines = Files.readAllLines(app.resolve(file), StandardCharsets.UTF_8);
		for (int i = 0; i < lines.size(); i++) {
			if (lines.get(i).contains(text)) {
				return i + 1;
			}
		}
		throw new IllegalArgumentException(text);
	}

	private static String read(Path path) throws IOException {
		return Files.readString(path, StandardCharsets.UTF_8);
	}

	private static int count(String text, String part) {
		return (text.length() - text.replace(part, "").length()) / part.length();
	}

}
