package net.dstone.ai.tools.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 지어낸 근거(없는 파일, 틀린 인용, 먼 줄)를 빼는지 봅니다. */
class EvidenceCheckToolTest {

	@TempDir
	Path dir;

	private final EvidenceCheckTool tool = new EvidenceCheckTool();

	@Test
	void 파일에_있는_인용만_남긴다() throws Exception {
		Path file = this.dir.resolve("A.java");
		StringBuilder text = new StringBuilder("int rate = 14;\n");
		for (int i = 0; i < 20; i++) {
			text.append("// 줄 ").append(i).append('\n');
		}
		Files.write(file, text.toString().getBytes(StandardCharsets.UTF_8));
		Map<String, Object> result = this.tool.checkEvidence(Arrays.<Object>asList(
			item(file.toString(), 1, "int  rate = 14;"), item(file.toString(), 0, "줄 19"), item(file.toString(), 1, "int rate = 15;"),
			item(file.toString(), 18, "int rate = 14;"), item(this.dir.resolve("none.java").toString(), 1, "x")), "high");
		assertThat((List<?>) result.get("evidence")).hasSize(2);
		assertThat(result.get("dropped")).isEqualTo(3);
		assertThat(result.get("confidence")).isEqualTo("HIGH");
	}

	@Test
	void 남는_근거가_없으면_신뢰도는_LOW() {
		assertThat(this.tool.checkEvidence(null, "HIGH").get("confidence")).isEqualTo("LOW");
	}

	private static Map<String, Object> item(String path, int line, String quote) {
		Map<String, Object> item = new LinkedHashMap<String, Object>();
		item.put("path", path);
		item.put("line", line);
		item.put("quote", quote);
		return item;
	}

}
