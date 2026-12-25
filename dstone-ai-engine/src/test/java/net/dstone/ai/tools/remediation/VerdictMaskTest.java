package net.dstone.ai.tools.remediation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * <pre>
 * 판정 글에 옮겨 적힌 소스의 값을 가리는지 확인합니다. 값은 모두 시험용 가짜입니다.
 * </pre>
 */
class VerdictMaskTest {

	@TempDir
	Path work;

	@Test
	void 고른_묶음의_질문과_근거에서_값을_가린다() throws Exception {
		Map<String, Object> result = apply("사람 조치", true);

		String judged = Files.readString(work.resolve("judged.json"), StandardCharsets.UTF_8);
		assertThat(judged).doesNotContain("fake-value-1234").doesNotContain("fake-yml-9876").contains("(G0001) **** 값을 바꿀까요")
				.contains("설정 값 ****");
		assertThat(String.valueOf(result.get("collected"))).doesNotContain("fake-").contains("****");
		assertThat(String.valueOf(result.get("verdicts"))).doesNotContain("fake-");
		assertThat((Map<?, ?>) result.get("masked")).isEqualTo(Map.of("G0001", 4));
	}

	@Test
	void 조건에_맞지_않는_묶음은_그대로_둔다() throws Exception {
		Map<String, Object> result = apply("개별 판단", true);

		assertThat(String.valueOf(result.get("collected"))).contains("fake-value-1234");
		assertThat((Map<?, ?>) result.get("masked")).isEmpty();
	}

	@Test
	void 인자가_없으면_그대로다() throws Exception {
		Map<String, Object> result = apply("사람 조치", false);

		assertThat(String.valueOf(result.get("collected"))).contains("fake-value-1234");
		assertThat(result).doesNotContainKey("masked");
	}

	private Map<String, Object> apply(String branch, boolean mask) throws IOException, URISyntaxException {
		File root = new File(VerdictMaskTest.class.getResource("/remediation/mask").toURI());
		File findings = work.resolve("tagged.jsonl").toFile();
		FindingFile.writeAll(findings, Arrays.asList(Samples.source("1", "a", "R1", "src/Sample.java", "connect", 3),
				Samples.source("2", "a", "R1", "src/application.yml", null, 2)));
		File groups = work.resolve("groups.json").toFile();
		GroupDocument.write(groups, Map.of("groups", List.of(Map.of("id", "G0001", "ids", List.of("1", "2")))));

		Map<String, Object> verdict = new LinkedHashMap<String, Object>();
		verdict.put("id", "G0001");
		verdict.put("branch", branch);
		verdict.put("evidence", "fake-value-1234 를 그대로 넘기고 설정 값 fake-yml-9876");
		verdict.put("direction", "설정에서 읽는다");
		verdict.put("questions", List.of(Map.of("text", "(G0001) fake-value-1234 값을 바꿀까요, fake-yml-9876 도요?")));

		return new FindingSetTool().applyJudgements(groups.getPath(), List.<Object>of(verdict),
				work.resolve("judged.json").toString(), null, null, null, null, null, null, null, "questions",
				mask ? Map.<String, Object>of("branch", "사람 조치") : null, mask ? root.getPath() : null,
				mask ? findings.getPath() : null, null);
	}

}
