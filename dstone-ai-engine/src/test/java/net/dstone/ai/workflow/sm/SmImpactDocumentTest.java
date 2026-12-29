package net.dstone.ai.workflow.sm;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;

import net.dstone.ai.support.WorkflowStepper;
import net.dstone.ai.support.WorkflowTestBase;
import net.dstone.ai.tools.file.FileTool;
import net.dstone.ai.tools.knowledge.KnowledgeFeatureTool;

/** <pre>영향도 원본(02.impact.json)에서 영향도분석서를 그리는 길과 확정한 값의 검사를 LLM 없이 확인합니다.</pre> */
public class SmImpactDocumentTest extends WorkflowTestBase {

	private static final String NOW = "20261225-0900";

	@Autowired
	private FileTool fileTool;

	@TempDir
	Path workDir;

	@Test
	void 원본과_명세와_원장만으로_문서를_그린다() throws IOException {
		Path folder = Files.createDirectories(this.workDir.resolve(NOW));
		Path source = Files.createDirectories(this.workDir.resolve("source"));
		Files.writeString(source.resolve("A.java"), "l1\nl2\nl3\nl4\nl5\nl6\nl7\nl8\nl9\n", StandardCharsets.UTF_8);
		Map<String, Object> impact = SmImpactSample.empty();
		impact.put("classification", List.of(SmImpactSample.classification("CL-01", "R-01", "신규", "B-01")));
		impact.put("changes", List.of(SmImpactSample.map("id", "MOD-01", "behaviors", List.of("B-01"), "purpose", "목적", "file", "A.java",
			"location", "5", "change", "바꿈", "targetIds", List.of())));
		impact.put("newItems", List.of(SmImpactSample.map("id", "NEW-01", "title", "새 팝업", "behaviors", List.of("B-01"), "what", "설명 글",
			"where", List.of("A.java 3-4"), "references", List.of("A.java")),
			SmImpactSample.map("id", "NEW-02", "title", "새 API", "what", "둘째 설명")));
		impact.put("referenceProject", "otherApp");
		impact.put("referenceFeatures", List.of(SmImpactSample.map("id", "REF-01", "entry", "src/views/a.jsp", "why", "목록 화면"),
			SmImpactSample.map("id", "REF-02", "entry", "/api/a/list")));
		Files.writeString(folder.resolve("02.impact.json"), SmImpactSample.json(impact), StandardCharsets.UTF_8);
		Files.writeString(folder.resolve("01.customer_requirement.json"),
			"{\"requests\": [{\"id\": \"R-01\", \"title\": \"게시판\"}], \"behaviors\": [{\"id\": \"B-01\", \"when\": \"들어옴\"}]}", StandardCharsets.UTF_8);
		Files.writeString(folder.resolve("decisions.json"), "[{\"id\": \"D-01\", \"text\": \"이름을 정한다.\\n  (임시안) `AAA`\", \"status\": \"기본안\","
			+ " \"answer\": \"기본안대로\", \"by\": \"u1\", \"values\": [\"AAA\", \"BBB\"], \"documents\": [\"02.impact.md\"]},"
			+ " {\"id\": \"D-02\", \"text\": \"열린 것\", \"status\": \"열림\", \"documents\": [\"02.impact.md\"]}]", StandardCharsets.UTF_8);

		WorkflowStepper flow = this.flow();
		flow.jumpTo("step221");
		flow.step("step221");

		String path = folder.resolve("02.impact.md").toString();
		String text = Files.readString(folder.resolve("02.impact.md"), StandardCharsets.UTF_8);
		assertThat(text).contains("| R-01 | B-01(들어옴) | 신규 | 근거 |").contains("B-01 - A.java (2-8)").contains("l2\nl3").contains("| - | - | - | - | - | 없음 |")
			.contains("- [D-02] 열린 것").contains("- [D-01] 이름을 정한다.\n  (임시안) `AAA`\n  - 기본안: 기본안대로 (u1)\n  - 정하는 값: AAA, BBB");
		// 설명은 목록과 빈 줄로 떨어져야 '행동' 항목 안으로 이어 붙지 않는다
		assertThat(text).contains("### 새 팝업\n\n설명 글\n\n- 행동: B-01\n- 등록할 위치: A.java 3-4\n- 참고 파일: A.java\n\n### 새 API\n\n둘째 설명\n\n");
		// 다음 step이 '참고 기능' 절을 글로 읽어 시작점을 뽑는다
		String section = this.fileTool.readMarkdownSection(path, "참고 기능", Boolean.TRUE);
		List<String> entries = ReflectionTestUtils.invokeMethod(KnowledgeFeatureTool.class, "splitEntries", section);
		assertThat(entries).containsExactly("src/views/a.jsp", "/api/a/list");
		assertThat(section).contains("- 프로젝트: otherApp");
	}

	@Test
	void 참고_기능이_없으면_절을_두지_않고_원본을_비우면_옛_항목이_남지_않는다() throws IOException {
		Path folder = Files.createDirectories(this.workDir.resolve(NOW));
		Files.writeString(folder.resolve("02.impact.json"), SmImpactSample.json(SmImpactSample.empty()), StandardCharsets.UTF_8);

		WorkflowStepper flow = this.flow();
		flow.jumpTo("step221");
		flow.step("step221");
		assertThat(Files.readString(folder.resolve("02.impact.md"), StandardCharsets.UTF_8)).doesNotContain("## 참고 기능").contains("## 결정 필요 사항\n\n없음");

		// [영향도 재분석]은 원본을 비우고 처음부터 쓴다
		flow.jumpTo("step218");
		flow.step("step218");
		assertThat(folder.resolve("02.impact.json")).doesNotExist();
		assertThat(flow.currentStepId()).isEqualTo("step08");
	}

	@Test
	void 앞에서_확정한_값이_설계에_없으면_설계_검사에_걸린다() throws IOException {
		Path folder = Files.createDirectories(this.workDir.resolve(NOW));
		Files.writeString(folder.resolve("decisions.json"), "[{\"id\": \"D-01\", \"text\": \"가\", \"status\": \"답함\", \"documents\": [\"02.impact.md\"], \"values\": [\"MISSING_VALUE\", \"목록\"]},"
			+ " {\"id\": \"D-02\", \"text\": \"나\", \"status\": \"답함\", \"documents\": [\"02.impact.md\"]},"
			+ " {\"id\": \"D-03\", \"text\": \"답을 받지 않음\", \"status\": \"열림\", \"documents\": [\"02.impact.md\"], \"values\": [\"OPEN_VALUE\"]},"
			+ " {\"id\": \"D-04\", \"text\": \"설계에서 올린 것\", \"status\": \"기본안\", \"documents\": [\"03-1.design.md\"], \"values\": [\"DESIGN_VALUE\"]}]", StandardCharsets.UTF_8);
		Files.writeString(folder.resolve("03-1.design.json"), SmDesignSample.of("설계").replace("\"changes\": []", "\"changes\": [{\"id\": \"CHG-01\", \"title\": \"목록\"}]"),
			StandardCharsets.UTF_8);
		Files.writeString(folder.resolve("03-2.taskitems.json"), "{\"items\": []}", StandardCharsets.UTF_8);

		WorkflowStepper flow = this.flow();
		flow.put("spec", Map.of("behaviors", List.of()));
		flow.jumpTo("step230");
		flow.step("step230").step("step231");
		assertThat(flow.state("decisionValues")).isEqualTo(List.of("MISSING_VALUE", "목록"));
		flow.jumpTo("step206");
		// 고치는 Agent의 답은 비워 두어 검사 결과만 본다
		this.chatModel.answer("고친 파일 없음");
		flow.step("step206");
		assertThat(String.valueOf(flow.stateMap("designLinkCheck").get("problems"))).contains("MISSING_VALUE").doesNotContain("value=목록");
	}

	private WorkflowStepper flow() {
		WorkflowStepper flow = this.stepper("sm-workflow", this.workDir.toString().replace("\\", "/"));
		flow.put("now", NOW).put("projectId", "myApp").put("projectRevision", Map.of("sourceRoot", this.workDir.resolve("source").toString().replace("\\", "/")));
		return flow;
	}

}
