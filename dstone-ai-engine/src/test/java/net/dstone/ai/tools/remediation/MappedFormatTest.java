package net.dstone.ai.tools.remediation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.dstone.ai.tools.remediation.format.MappedFormat;

class MappedFormatTest {

	private static final File FIXTURES = new File("src/test/resources/remediation/mapped").getAbsoluteFile();

	@TempDir
	Path temp;

	private File scan;
	private File source;
	private File output;

	@BeforeEach
	void prepare() throws IOException {
		this.scan = this.temp.resolve("scan").toFile();
		this.source = this.temp.resolve("app").toFile();
		this.output = this.temp.resolve("out.jsonl").toFile();
		this.scan.mkdirs();
		File one = new File(this.source, "sample/One.java");
		one.getParentFile().mkdirs();
		Files.writeString(one.toPath(), "package sample;\nclass One {\n}\n", StandardCharsets.UTF_8);
	}

	private void copy(String name) throws IOException {
		Files.copy(new File(FIXTURES, name).toPath(), new File(this.scan, name).toPath());
	}

	private Map<String, Object> convert(String... rules) throws IOException {
		Object[] paths = new Object[rules.length];
		for (int i = 0; i < rules.length; i++) {
			paths[i] = new File(FIXTURES, rules[i]).getPath();
		}
		return FindingConvert.convert(this.scan, this.output, this.source, Arrays.asList(paths));
	}

	@Test
	void jsonWithSeverityTableConstantsAndMissingFields() throws IOException {
		copy("sample.json");
		Map<String, Object> summary = convert("json.yml");

		List<Finding> found = FindingFile.readAll(this.output);
		assertEquals(2, found.size());
		assertEquals("list-tool", found.get(0).tool());
		assertEquals("high", found.get(0).level());
		assertEquals("sample/One.java", found.get(0).file());
		assertEquals(Integer.valueOf(2), found.get(0).line());
		assertEquals("[CWE-79]", String.valueOf(found.get(0).raw().get("cwe")));
		assertEquals("source", found.get(1).targetKind());
		assertEquals(null, found.get(1).message());
		assertEquals(null, found.get(1).line());
		assertEquals("info", found.get(1).level());
		assertTrue(String.valueOf(summary.get("warnings")).contains("severity 표"));
	}

	@Test
	void severityRangesWithExactKeyFirst() throws IOException {
		Files.writeString(this.scan.toPath().resolve("ranked.json"), "{\"entries\":[" + entry("1") + "," + entry("4") + ","
				+ entry("7") + "," + entry("20") + "," + entry("21") + "," + entry("x") + "]}");
		File rule = rangeRule("{ \"1-4\": high, 5-9: medium, \"10-20\": low, \"7\": low }");
		Map<String, Object> summary = FindingConvert.convert(this.scan, this.output, this.source, Arrays.asList(rule.getPath()));

		List<String> levels = new java.util.ArrayList<String>();
		for (Finding finding : FindingFile.readAll(this.output)) {
			levels.add(finding.level());
		}
		assertEquals(Arrays.asList("high", "high", "low", "low", "info", "info"), levels);
		assertTrue(String.valueOf(summary.get("warnings")).contains("21, x"));
	}

	@Test
	void badSeverityRangeIsLoadError() throws IOException {
		for (String table : new String[] { "{ \"9-1\": high }", "{ \"1-x\": high }", "{ \"1-\": high }" }) {
			File rule = rangeRule(table);
			IllegalArgumentException error = assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
				@Override
				public void execute() {
					MappedFormat.load(rule);
				}
			});
			assertTrue(error.getMessage().contains("severity의 범위"), error.getMessage());
		}
	}

	private static String entry(String rank) {
		return "{\"code\":\"R\",\"text\":\"m\",\"path\":\"sample/One.java\",\"line\":1,\"rank\":\"" + rank + "\"}";
	}

	private File rangeRule(String table) throws IOException {
		File rule = this.temp.resolve("range.yml").toFile();
		Files.writeString(rule.toPath(), "name: ranked\nkind: json\naccepts: { hasPath: entries }\nitems: entries\n"
				+ "fields: { rule: code, message: text, file: path, line: line, severity: rank }\nseverity: " + table + "\n");
		return rule;
	}

	@Test
	void jsonLinesWithComponents() throws IOException {
		copy("sample.jsonl");
		convert("jsonl.yml");

		List<Finding> found = FindingFile.readAll(this.output);
		assertEquals(2, found.size());
		assertEquals("component", found.get(0).targetKind());
		assertEquals("line-report", found.get(0).tool());
		assertEquals("1.1", found.get(1).componentVersion());
	}

	@Test
	void csvWithQuotedCells() throws IOException {
		copy("sample.csv");
		convert("csv.yml");

		List<Finding> found = FindingFile.readAll(this.output);
		assertEquals(2, found.size());
		assertEquals("has, comma and \"quote\"\nsecond", found.get(0).message());
		assertEquals("high", found.get(0).level());
		assertEquals(Integer.valueOf(3), found.get(0).line());
		assertEquals(null, found.get(1).line());
	}

	@Test
	void xmlWithAttributes() throws IOException {
		copy("sample.xml");
		convert("xml.yml");

		List<Finding> found = FindingFile.readAll(this.output);
		assertEquals(2, found.size());
		assertEquals("X1", found.get(0).rule());
		assertEquals("one", found.get(0).message());
		assertEquals("low", found.get(1).level());
		assertEquals("sample/One.java", found.get(1).file());
	}

	@Test
	void unknownFilesGetOutlineAndFolderOfRulesMakesThemKnown() throws IOException {
		copy("sample.json");
		copy("sample.csv");
		copy("sample.xml");
		Map<String, Object> unknown = FindingConvert.detect(this.scan);
		assertEquals("unknown", unknown.get("route"));
		String text = String.valueOf(unknown.get("files"));
		assertTrue(text.contains("report.entries[].code=K1"), text);
		assertTrue(text.contains("header=[code, detail, path, row, weight]"), text);
		assertTrue(text.contains("report.group.entry.@code=X1"), text);

		Map<String, Object> known = FindingConvert.detect(this.scan,
				Arrays.asList(FIXTURES.getPath(), this.temp.resolve("none").toString()));
		assertEquals("known", known.get("route"), String.valueOf(known));
	}

	@Test
	void checkCountsAndReportsProblems() throws IOException {
		copy("sample.json");
		copy("sample.xml");
		Map<String, Object> result = FindingMappingCheck.check(this.scan, Arrays.asList(new File(FIXTURES, "json.yml").getPath()),
				this.source, this.output, 2);

		assertEquals("problem", result.get("route"));
		Map<?, ?> file = (Map<?, ?>) ((List<?>) result.get("files")).get(0);
		assertEquals(2, file.get("count"));
		assertEquals(1, file.get("missingMessage"));
		assertEquals(1, file.get("missingLocation"));
		assertEquals(2, file.get("matchedPaths"));
		assertTrue(String.valueOf(result.get("feedback")).contains("sample.xml: 맞는 변환 규칙이 없습니다"));
		assertEquals(2, ((List<?>) result.get("samples")).size());

		Files.delete(new File(this.scan, "sample.json").toPath());
		Map<String, Object> ok = FindingMappingCheck.check(this.scan, Arrays.asList(new File(FIXTURES, "xml.yml").getPath()),
				this.source, this.output, 1);
		assertEquals("ok", ok.get("route"), String.valueOf(ok.get("problems")));
	}

	@Test
	void wrongRuleIsReported() throws IOException {
		final File rule = this.temp.resolve("bad.yml").toFile();
		Files.writeString(rule.toPath(), "name: bad\nkind: json\naccepts: { fileGlob: \"*\" }\nfields: { unknownField: x }\n",
				StandardCharsets.UTF_8);
		IllegalArgumentException error = assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
			@Override
			public void execute() {
				MappedFormat.load(rule);
			}
		});
		assertTrue(error.getMessage().contains("unknownField"));
		assertTrue(String.valueOf(FindingConvert.detect(this.scan, rule.getPath()).get("mappingErrors")).contains("unknownField"));
	}

}
