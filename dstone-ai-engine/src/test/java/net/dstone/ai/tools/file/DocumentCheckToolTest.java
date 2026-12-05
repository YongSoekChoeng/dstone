package net.dstone.ai.tools.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * <pre>
 * compareIdsInFiles(문서끼리 ID 맞추기)와 checkTextsInFiles(옮겨 적은 코드가 파일에 있는지)를 서버 없이 확인합니다.
 * </pre>
 */
class DocumentCheckToolTest {

	@TempDir
	Path dir;

	private final DocumentCheckTool tool = new DocumentCheckTool();

	@Test
	void 기준_문서의_ID가_빠진_파일과_지어낸_ID를_알린다() throws Exception {
		Path spec = this.write("01.spec.md", "| B-01 | 저장 |\n| B-02 | 삭제 |\n| B-03 | 조회 |\n");
		Path impact = this.write("02.impact.md", "B-01 저장\nB-02 삭제\nB-03 조회\n");
		Path design = this.write("03-1.design.md", "B-01 변경\nB-03 변경\nB-09 엉뚱한 행동\n");

		String answer = this.tool.compareIdsInFiles(List.of(spec.toString(), impact.toString(), design.toString()), "B-\\d+");

		assertThat(answer).contains("- B-02: 03-1.design.md에 없음");
		assertThat(answer).contains("[기준에 없는데 다른 파일에만 있는 ID]\n- B-09: 03-1.design.md:3");
		assertThat(answer).contains("[모든 파일에 있는 ID] 2개: B-01, B-03");
	}

	@Test
	void 정규식이_틀리면_실패로_답한다() {
		assertThat(this.tool.compareIdsInFiles(List.of("/없음"), "B-(")).startsWith("실패:");
	}

	@Test
	void 글이_한_곳에만_있으면_그_줄을_알린다() throws Exception {
		Path source = this.write("A.java", "class A {\r\n\tvoid a() {\r\n\t\treturn;\r\n\t}\r\n}\r\n");

		String answer = this.tool.checkTextsInFiles(List.<Object>of(check(source, "\n\tvoid a() {\n\t\treturn;\n")));

		assertThat(answer).startsWith("확인 1건: 한 곳에 그대로 있음 1건, 문제 0건").contains("정확히 1곳 (2줄)");
	}

	@Test
	void 공백만_다르거나_여러_곳이거나_없는_것을_나눠_알린다() throws Exception {
		Path source = this.write("B.java", "void b() {\n    x = 1;\n}\nvoid c() {\n    x = 1;\n}\n");
		List<Object> checks = new ArrayList<Object>();
		checks.add(check(source, "void b() {\n  x  =  1;"));
		checks.add(check(source, "    x = 1;"));
		checks.add(check(source, "void b() {\n    y = 2;"));
		checks.add(check(this.dir.resolve("없는.java"), "x"));

		String answer = this.tool.checkTextsInFiles(checks);

		assertThat(answer).startsWith("확인 4건: 한 곳에 그대로 있음 0건, 문제 4건");
		assertThat(answer).contains("1) " + source + ": 그대로는 없음. 공백·들여쓰기만 다른 곳 1곳 (1줄)");
		assertThat(answer).contains("2) " + source + ": 2곳에 있음 (2,5줄)");
		assertThat(answer).contains("3) " + source + ": 없음. 첫 줄만 맞는 곳 1곳 (1줄)");
		assertThat(answer).contains("4) ").contains("파일이 없거나");
	}

	private static Map<String, Object> check(Path path, String text) {
		Map<String, Object> item = new LinkedHashMap<String, Object>();
		item.put("path", path.toString());
		item.put("text", text);
		return item;
	}

	private Path write(String name, String text) throws Exception {
		Path file = this.dir.resolve(name);
		Files.write(file, text.getBytes(StandardCharsets.UTF_8));
		return file;
	}

}
