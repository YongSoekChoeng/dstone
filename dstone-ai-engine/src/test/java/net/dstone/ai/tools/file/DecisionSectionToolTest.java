package net.dstone.ai.tools.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.common.expression.DecisionText;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

/** <pre>결정 목록과 문서의 '결정 필요 사항' 절을 맞추는 Tool을 서버 없이 확인합니다.</pre> */
class DecisionSectionToolTest {

	private static final String ABOUT = "\\((B-\\d+)\\)";
	private static final List<Map<String, Object>> TOPICS = List.of(
		Map.<String, Object>of("name", "batch", "pattern", "\\((B-\\d+)\\) 한 건이 막힐 때"));

	@TempDir
	Path dir;

	private final DecisionSectionTool tool = new DecisionSectionTool();

	private Path document;
	private Path ledger;

	@BeforeEach
	void setUp() {
		FileTool fileTool = new FileTool();
		ReflectionTestUtils.setField(fileTool, "environment", new MockEnvironment());
		ReflectionTestUtils.setField(this.tool, "fileTool", fileTool);
		this.document = this.dir.resolve("02.impact.md");
		this.ledger = this.dir.resolve("decisions.json");
	}

	private String write(String text) throws Exception {
		Files.writeString(this.document, text, Charset.defaultCharset());
		return text;
	}

	private String read() throws Exception {
		return Files.readString(this.document, Charset.defaultCharset());
	}

	private String sync(List<Object> history) {
		return this.tool.syncDecisions(this.document.toString(), this.ledger.toString(), "결정 필요 사항", "확정한 결정", history, ABOUT, TOPICS, null, null, null);
	}

	private static List<Object> history(String comment) {
		List<Object> history = new ArrayList<Object>();
		history.add(Map.of("approver", "arch1", "comment", comment));
		return history;
	}

	@Test
	void 같은_대상과_종류의_질문은_하나로_합친다() throws Exception {
		this.write("# 분석\n\n## 결정 필요 사항\n\n- **(B-02) 한 건이 막힐 때 어떻게**: 가\n- **(B-02) 한 건이 막힐 때 어떻게**: 나\n\n## 끝\n\n본문\n");

		this.sync(null);

		assertThat(this.read()).containsOnlyOnce("(B-02)").contains("- [D-01] ").contains("## 끝\n\n본문");
	}

	@Test
	void 답한_항목은_확정_절로_옮기고_다시_적혀도_돌아오지_않는다() throws Exception {
		this.write("## 결정 필요 사항\n\n- **(B-02) 한 건이 막힐 때 어떻게**: 가\n");
		this.sync(null);
		List<Object> history = history("[답]\n- [D-01] (B-02) 한 건이 막힐 때 어떻게: 가\n  ==>> (b) 막힌 건만 뺀다");

		this.sync(history);
		assertThat(this.read()).contains("## 결정 필요 사항\n\n없음").contains("## 확정한 결정").contains("답: (b) 막힌 건만 뺀다 (arch1)");

		String once = this.read();
		this.write(once.replace("없음", "- **(B-02) 한 건이 막힐 때 어떻게**: 다시 씀"));
		this.sync(history);
		assertThat(this.read()).isEqualTo(once);
	}

	@Test
	void 항목_아래에_답을_적으면_확정하고_줄만_지우면_되살린다() throws Exception {
		this.write("## 결정 필요 사항\n\n- (B-02) 한 건이 막힐 때 어떻게: 가\n");
		this.sync(null);
		String asked = this.read();

		this.write("## 결정 필요 사항\n\n없음\n");
		this.sync(null);
		assertThat(this.read()).isEqualTo(asked);

		this.write(asked.stripTrailing() + "\n  ==>> 막힌 건만 뺀다(근거: B-06)\n");
		this.sync(null);
		String answered = this.read();
		assertThat(answered).contains("## 결정 필요 사항\n\n없음").contains("[D-01] (B-02) 한 건이 막힐 때 어떻게: 가\n  - 답: 막힌 건만 뺀다(근거: B-06) (문서에 적힌 답)");
		this.sync(null);
		assertThat(this.read()).isEqualTo(answered);

		// 사람이 답하면 그 답이 이긴다
		this.sync(history("- [D-01] (B-02) 한 건이 막힐 때 어떻게\n  ==>> 전체를 멈춘다"));
		assertThat(this.read()).contains("답: 전체를 멈춘다 (arch1)").doesNotContain("막힌 건만 뺀다");
	}

	@Test
	void 직접_고른_답이_있으면_같은_대상의_기본안은_확정하지_않는다() throws Exception {
		this.write("## 결정 필요 사항\n\n- **(B-02) 한 건이 막힐 때 어떻게**: 가\n- (임시안) (B-02) 지급 차단 단위: 에러 반환\n");
		this.sync(null);

		this.sync(history("- (B-02) 한 건이 막힐 때 어떻게: 가\n  ==>> 막힌 건만 뺀다\n- (B-02) 지급 차단 단위: 에러 반환\n  ==>> 문서에 적힌 기본안(임시안)대로 합니다."));

		assertThat(this.read()).contains("- [D-02] (임시안) (B-02) 지급 차단 단위").contains("기본안은 확정하지 않았습니다");
		this.sync(null);
		assertThat(this.read()).containsOnlyOnce("기본안은 확정하지 않았습니다");
	}

	@Test
	void 기본안이_없는_고르는_질문은_기본안대로로_확정하지_않는다() throws Exception {
		this.write("## 결정 필요 사항\n\n- (B-03) 해제 뒤 처리: (a) 바로 처리 (b) 다음 정기 처리\n- (임시안) (B-04) 상태 코드: 40\n");
		this.sync(null);

		String comment = "- (B-03) 해제 뒤 처리: (a) 바로 처리 (b) 다음 정기 처리\n  ==>> (답하지 않음) 문서에 적힌 기본안(임시안)대로 진행합니다.\n"
			+ "- (임시안) (B-04) 상태 코드: 40\n  ==>> (답하지 않음) 문서에 적힌 기본안(임시안)대로 진행합니다.";
		this.sync(history(comment));

		String text = this.read();
		// 고르는 질문은 열린 채로 남고, 임시안이 있는 항목만 기본안으로 확정된다
		assertThat(text.substring(0, text.indexOf("## 확정한 결정"))).contains("해제 뒤 처리");
		assertThat(text.substring(text.indexOf("## 확정한 결정"))).contains("상태 코드").doesNotContain("해제 뒤 처리");
		assertThat(DecisionSectionTool.hasDefault("(B-03) 해제 뒤 처리: (a) 바로 (b) 나중")).isFalse();
		assertThat(DecisionSectionTool.hasDefault("**(B-04) 한 건이 막힐 때**: (a) (b) 기본안: 지금 구조대로 둡니다.")).isTrue();
	}

	@Test
	void 고른_것만_돌려줄_때_사람이_정하지_않은_임시안은_뺀다() throws Exception {
		this.write("## 결정 필요 사항\n\n- **(B-02) 한 건이 막힐 때 어떻게**: 가\n- (임시안) (B-02) 지급 차단 단위: 에러 반환\n");

		String listed = this.tool.syncDecisions(this.document.toString(), this.ledger.toString(), "결정 필요 사항", "확정한 결정", null, ABOUT, TOPICS, Boolean.TRUE, null, null);

		assertThat(listed).contains("한 건이 막힐 때").doesNotContain("지급 차단 단위");
	}

	@Test
	void 종류에_정한_덧붙일_글은_한_번만_붙인다() throws Exception {
		List<Map<String, Object>> topics = List.of(
			Map.<String, Object>of("name", "batch", "pattern", "\\((B-\\d+)\\) 한 건이 막힐 때", "note", "답이 없으면 그대로."));
		this.write("## 결정 필요 사항\n\n- (B-02) 한 건이 막힐 때 어떻게\n");

		for (int i = 0; i < 2; i++) {
			this.tool.syncDecisions(this.document.toString(), this.ledger.toString(), "결정 필요 사항", "확정한 결정", null, ABOUT, topics, null, null, null);
		}

		assertThat(this.read()).containsOnlyOnce("답이 없으면 그대로.");
	}

	@Test
	void 없음_아래의_기록은_확정_절로_옮긴다() throws Exception {
		this.write("## 결정 필요 사항\r\n\r\n없음(모두 확정됨)\r\n\r\n- B-02 지급 단위: 건별\r\n");

		this.sync(null);
		String once = this.read();
		this.sync(null);

		assertThat(once).contains("없음\r\n\r\n## 확정한 결정\r\n\r\n- [D-01] B-02 지급 단위: 건별");
		assertThat(this.read()).isEqualTo(once);
	}

	@Test
	void 문서가_없거나_표면_문서는_그대로다() throws Exception {
		assertThat(this.sync(null)).isEmpty();
		String table = this.write("## 결정 필요 사항\n\n| ID | 질문 |\n|---|---|\n| Q-1 | 가 |\n");
		this.sync(null);
		assertThat(this.read()).isEqualTo(table);
	}

	private String syncItems(List<Object> items, List<Object> history) {
		return this.tool.syncDecisions(this.document.toString(), this.ledger.toString(), "결정 필요 사항", "확정한 결정", history, ABOUT, TOPICS, null, items, null);
	}

	@Test
	void 먼저_정할_규칙은_표시만_남기고_다시_맞춰도_한_번만_올라온다() throws Exception {
		Files.writeString(this.document, "# 설계\n\n## 결정 필요 사항\n없음\n\n## 확정한 결정\n없음\n");
		List<Object> items = List.of(Map.of("text", "소유를 무엇으로 가리는가", "key", true, "provisional", "등록자 코드"));

		this.syncItems(items, List.of());
		this.syncItems(items, List.of());

		assertThat(this.saved()).hasSize(1);
		assertThat(this.saved().get(0)).containsEntry("first", true);
	}

	private String syncClosing(List<Object> items, List<Object> history, boolean allowClose) {
		return this.tool.syncDecisions(this.document.toString(), this.ledger.toString(), "결정 필요 사항", "확정한 결정", history, ABOUT, TOPICS, null, items,
				Boolean.valueOf(allowClose));
	}

	@Test
	void 닫지_못하는_자리의_closedBy는_임시안으로_열어_둔다() throws Exception {
		List<Object> items = List.of(Map.of("text", "(B-04) 단위", "closedBy", "건별로 처리", "values", List.of("z")));

		String listing = this.syncClosing(items, null, false);

		assertThat(listing).contains("[D-01] (열림) (B-04) 단위 (임시안)").contains("- 임시안: 건별로 처리");
		assertThat(this.saved().get(0)).containsEntry("status", "열림").containsEntry("default", "건별로 처리");

		// 사람이 다음 승인에서 확인하면 그때 확정한다
		this.syncClosing(items, history("- [D-01] (B-04) 단위\n  ==>> 문서에 적힌 기본안(임시안)대로 합니다."), false);
		assertThat(this.saved().get(0)).containsEntry("status", "기본안");
	}

	@Test
	void 이미_닫힌_항목은_닫지_못하는_자리에서도_그대로다() throws Exception {
		List<Object> items = List.of(Map.of("text", "(B-04) 단위", "closedBy", "B-06"));
		this.syncClosing(items, null, true);

		this.syncClosing(items, null, false);

		assertThat(this.saved().get(0)).containsEntry("status", "답함").containsEntry("answer", "B-06");
	}

	@Test
	void 기본안_칸이_비었으면_글에_기본안이라는_말이_있어도_기본안대로_확정하지_않는다() throws Exception {
		List<Object> items = List.of(Map.of("text", "(B-02) 방식은? 기본안이 없다"));
		this.syncItems(items, null);
		assertThat(this.saved().get(0)).containsEntry("default", "");

		this.syncItems(items, history("- [D-01] (B-02) 방식은? 기본안이 없다\n  ==>> 문서에 적힌 기본안(임시안)대로 합니다."));

		assertThat(this.saved().get(0)).containsEntry("status", "열림");
	}

	@Test
	void 종류에_정한_기본안은_칸과_첫_줄에_적는다() throws Exception {
		List<Map<String, Object>> topics = List.of(Map.<String, Object>of("name", "batch", "pattern", "\\((B-\\d+)\\) 한 건이 막힐 때",
				"default", "지금대로 둡니다."));

		this.tool.syncDecisions(this.document.toString(), this.ledger.toString(), "결정 필요 사항", "확정한 결정", null, ABOUT, topics, null,
				List.of((Object) Map.of("text", "(B-02) 한 건이 막힐 때 어떻게")), null);

		assertThat(this.saved().get(0)).containsEntry("default", "지금대로 둡니다.")
				.containsEntry("text", "(B-02) 한 건이 막힐 때 어떻게 기본안: 지금대로 둡니다.");
	}

	@Test
	void default_칸이_없는_예전_항목은_글로_본다() {
		assertThat(DecisionSectionTool.hasDefault(new java.util.HashMap<String, Object>(Map.of("text", "방식 (임시안)")))).isTrue();
		assertThat(DecisionSectionTool.hasDefault(new java.util.HashMap<String, Object>(Map.of("text", "(a) 또는 (b)")))).isFalse();
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> saved() throws Exception {
		return new ObjectMapper().readValue(Files.readString(this.ledger, Charset.defaultCharset()), List.class);
	}

	@Test
	void 원본_목록을_주면_절_대신_합치고_문서는_그대로다() throws Exception {
		String text = this.write("## 결정 필요 사항\n\n- (B-09) 문서에만 있는 것\n");
		List<Object> items = List.of(
			Map.of("text", "(B-02) 한 건이 막힐 때 어떻게", "values", List.of("a")),
			Map.of("text", "(B-03) 이름", "provisional", Boolean.TRUE, "values", List.of("x", "y")),
			Map.of("text", "(B-04) 단위", "closedBy", "B-06", "values", List.of("z")));

		this.syncItems(items, null);
		String listing = this.syncItems(items, null);

		assertThat(this.read()).isEqualTo(text);
		assertThat(listing).doesNotContain("B-09").contains("[D-02] (열림) (B-03) 이름 (임시안)").contains("[D-03] (답함: B-06) (B-04) 단위");
		assertThat(this.saved()).hasSize(3);
		assertThat(this.saved().get(1).get("values")).isEqualTo(List.of("x", "y"));
		assertThat(this.saved().get(2).get("values")).isEqualTo(List.of("z"));
	}

	@Test
	void 기본안으로_확정한_값은_바뀌지_않고_직접_답하면_임시안_값을_지운다() throws Exception {
		List<Object> first = List.of(
			Map.of("text", "(B-02) 가", "provisional", Boolean.TRUE, "values", List.of("a")),
			Map.of("text", "(B-03) 나", "provisional", Boolean.TRUE, "values", List.of("b")));
		this.syncItems(first, null);
		List<Object> history = history("- [D-01] (B-02) 가\n  ==>> 문서에 적힌 기본안(임시안)대로 합니다.\n- [D-02] (B-03) 나\n  ==>> 다른 것으로");
		this.syncItems(first, history);
		List<Object> changed = List.of(
			Map.of("text", "(B-02) 가", "values", List.of("c")),
			Map.of("text", "(B-03) 나", "provisional", Boolean.TRUE, "values", List.of("b")));

		this.syncItems(changed, history);

		assertThat(this.saved().get(0).get("values")).isEqualTo(List.of("a"));
		assertThat(this.saved().get(1)).doesNotContainKey("values");

		this.syncItems(List.of(Map.of("text", "(B-03) 나", "values", List.of("d"))), history);
		assertThat(this.saved().get(1).get("values")).isEqualTo(List.of("d"));
	}

	@Test
	void 글로_풀린_결정에서도_답을_읽는다() throws Exception {
		this.write("# 문서\n\n## 결정 필요 사항\n\n- (B-02) 한 건이 막힐 때 어떻게: 가\n- (B-03) 이름: 나(임시안)\n");
		this.sync(null);
		List<Object> records = new ArrayList<Object>();
		records.add(Map.of("step", "step05", "name", "리뷰", "kind", "SUPERVISOR", "decision", "통과", "comment", "모두 맞다"));
		records.add(Map.of("step", "step09", "name", "영향도 승인", "kind", "APPROVAL", "decision", "승인(설계진행)", "approver", "arch1",
			"comment", "[결정 필요 사항에 대한 답 - 02.impact.md]\n- [D-01] (B-02) 한 건이 막힐 때 어떻게: 가\n  ==>> (b) 막힌 건만 뺀다\n"
				+ "- [D-02] (B-03) 이름: 나(임시안)\n  ==>> (답하지 않음) 문서에 적힌 기본안(임시안)대로 진행합니다."));
		// Workflow에서 ${decisions}로 넘기면 Tool은 목록이 아니라 이 글을 받는다
		String text = DecisionText.of(records);
		String listing = this.tool.syncDecisions(this.document.toString(), this.ledger.toString(), "결정 필요 사항", "확정한 결정", text, ABOUT, TOPICS, null, null, null);
		assertThat(listing).contains("[D-01] (답함: (b) 막힌 건만 뺀다)").contains("[D-02] (기본안");
		assertThat(this.read()).contains("## 확정한 결정").contains("답: (b) 막힌 건만 뺀다 (arch1)");
	}

}
