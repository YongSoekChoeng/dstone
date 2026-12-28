package net.dstone.ai.workflow.sm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.dstone.ai.tools.data.DataLogic;
import net.dstone.ai.tools.file.FileTool;
import net.dstone.ai.common.consts.WorkFlowExecutionStatus;
import net.dstone.ai.support.ScriptedChatModel;
import net.dstone.ai.support.WorkflowStepper;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * sm-workflow의 [테스트 서버로 확인]이 확인 순서표(03-4.testscenario.md)를 쓰고 읽는 길을 봅니다(LLM 없음).
 * - 순서표가 없으면 쓰고, 쓰지 못하면 순서표 없이 이어 간다(step152, 149).
 * - 쓰기 전에 볼 수 있는 DB 별칭을 확인해 쓰기 Agent에 넘긴다(step232).
 * - 줄에 번호를 매기고(step233) 준비 줄의 빈 행동 ID를 뒤 줄에서 채우고(step248) 모양과 행동 ID를 확인한 뒤(step150, 236) 원본으로 저장해(step234, 235) 문서를 그린다(step151).
 * - 쓰기 Agent가 남긴 경고(dataGaps)는 원본 목록으로 저장해 문서 맨 위에 그린다.
 *   도우미 [반영]처럼 원본에서 경고 항목을 빼고 다시 그리면 문서에서 사라진다.
 * - 동작 검증은 원본을 한 줄씩 읽는다(step152).
 * 쓰기 Agent의 조사와 도우미의 고치기는 실제 LLM이 필요해서 여기서 다루지 않습니다.
 * </pre>
 */
public class SmScenarioDesignTest extends WorkflowTestBase {

	private static final String WORKFLOW_ID = "sm-workflow";

	private static final String NOW = "20261218-1200";

	@TempDir
	Path workDir;

	private WorkflowStepper atStep(String stepId) {
		WorkflowStepper flow = this.stepper(WORKFLOW_ID, this.workDir.toString().replace("\\", "/"));
		flow.put("now", NOW).put("request", "## 현업요청\n해제 시 지급").put("requirement", "# 요구사항").put("sourceDir", "/app/myApp");
		return flow.jumpTo(stepId);
	}

	private static Map<String, Object> row(String id, String behavior, String needs) {
		Map<String, Object> row = new LinkedHashMap<String, Object>();
		row.put("id", id);
		row.put("behavior", behavior);
		row.put("kind", "확인");
		row.put("screen", "화면" + id);
		row.put("task", "[버튼] " + id);
		row.put("expect", "확인 " + id);
		row.put("dbCheck", "S01".equals(id) ? "DB 확인 1" : "없음");
		row.put("needs", needs);
		row.put("basis", "S02".equals(id) ? "추측" : "근거");
		return row;
	}

	/** 요구 명세 원본(행동 B-01과 그 예시)을 작업 폴더에 둡니다. */
	private void spec() throws IOException {
		Path folder = Files.createDirectories(this.workDir.resolve(NOW));
		Files.writeString(folder.resolve("01.customer_requirement.json"),
			"{\"behaviors\": [{\"id\": \"B-01\", \"examples\": [{\"id\": \"B-01-예1\"}]}]}", StandardCharsets.UTF_8);
	}

	private static Map<String, Object> scenario(Object... rows) {
		Map<String, Object> scenario = new LinkedHashMap<String, Object>();
		scenario.put("rows", new ArrayList<Object>(List.of(rows)));
		return scenario;
	}

	/** step233부터 문서를 그린 뒤까지 갑니다. */
	private WorkflowStepper draw(Map<String, Object> scenario) {
		WorkflowStepper flow = this.atStep("step233");
		flow.put("scenario", scenario).put("projectId", "myApp");
		for (String stepId : List.of("step233", "step248", "step150", "step236", "step234", "step235", "step151")) {
			assertThat(flow.currentStepId()).as("" + flow.state("scenarioCheck") + flow.state("scenarioLinkCheck")).isEqualTo(stepId);
			flow.step(stepId);
		}
		return flow;
	}

	private Path file(String name) {
		return this.workDir.resolve(NOW).resolve(name);
	}

	@Test
	void 볼_수_있는_DB가_없으면_빈_목록으로_쓰기에_간다() {
		WorkflowStepper flow = this.atStep("step232");
		flow.put("projectId", "noSuchProject").put("dbAliases", List.of("old.db"));
		flow.step("step232");
		assertThat(flow.currentStepId()).isEqualTo("step149");
		assertThat((List<?>) flow.state("dbAliases")).isEmpty();
	}

	@Test
	void 확인한_DB_별칭은_쓰기_Agent_입력으로_간다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		// 쓰기 step은 설계 원본과 태스크아이템 원본이 있어야 실행한다
		Path folder = Files.createDirectories(this.workDir.resolve(NOW));
		Files.writeString(folder.resolve("03-1.design.json"), "{}", StandardCharsets.UTF_8);
		Files.writeString(folder.resolve("03-2.taskitems.json"), "{}", StandardCharsets.UTF_8);
		WorkflowStepper flow = this.atStep("step149");
		flow.put("projectId", "myApp").put("projectRevision", Map.of("sourceRoot", "/app/myApp")).put("dbAliases", List.of("myApp.ALIAS_MARK"));
		this.chatModel.answer("{\"rows\":[]}");
		flow.step("step149");
		assertThat(this.chatModel.prompts()).as("실행 오류: " + flow.state("scenarioError")).isNotEmpty();
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("myApp.ALIAS_MARK");
	}

	@Test
	void 줄은_차례대로_번호를_받고_원본과_문서로_남는다() throws IOException {
		this.spec();
		WorkflowStepper flow = this.draw(scenario(row("S01", "B-01", "없음"), row("S02", "B-01-예1", "S01")));
		// 다 쓰면 원본을 다시 읽으러 돌아간다
		assertThat(flow.currentStepId()).isEqualTo("step152");

		String text = Files.readString(this.file("03-4.testscenario.md"), StandardCharsets.UTF_8);
		assertThat(text).contains("| 1 | B-01 | 확인 | 화면S01 | [버튼] 1번 줄 | 확인 1번 줄 | 없음 |");
		assertThat(text).contains("| 2 | B-01-예1 | 확인 | 화면S02 | [버튼] 2번 줄 | 확인 2번 줄 | 1 |");
		assertThat(text).contains("- 1번 줄: DB 확인 1").doesNotContain("2번 줄:").doesNotContain("근거");
		assertThat(text.substring(text.indexOf("## 조사 없이 추측한 줄"))).contains("- 2번 줄").doesNotContain("없음");
		assertThat(Files.readString(this.file("03-4.testscenario.json"), StandardCharsets.UTF_8))
			.contains("\"needs\" : \"S01\"", "\"needsLines\" : \"1\"", "\"line\" : 2", "DB 확인 1", "추측");

		flow.jumpTo("step152");
		flow.step("step152");
		assertThat(flow.currentStepId()).isEqualTo("step153");
		flow.step("step153");
		assertThat(flow.currentStepId()).isEqualTo("step238");
		flow.step("step238");
		// 다음은 테스트 서버 기동이고, 그 뒤에 한 줄씩 실행한다
		assertThat(flow.currentStepId()).isEqualTo("step29");
		List<?> read = (List<?>) ((Map<?, ?>) flow.state("scenarioFile")).get("rows");
		assertThat(((Map<?, ?>) read.get(0)).get("dbCheck")).isEqualTo("DB 확인 1");
		assertThat(((Map<?, ?>) read.get(1)).get("needsLines")).isEqualTo("1");
	}

	@Test
	void 요구_명세에_없는_행동을_가리키면_다시_쓰고_다시_번호를_매긴다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		this.spec();
		WorkflowStepper flow = this.atStep("step233");
		flow.put("scenario", scenario(row("S01", "B-99", "없음"))).put("projectId", "myApp")
			.put("projectRevision", Map.of("sourceRoot", "/app/myApp"));
		Files.writeString(this.file("03-1.design.json"), "{}", StandardCharsets.UTF_8);
		Files.writeString(this.file("03-2.taskitems.json"), "{}", StandardCharsets.UTF_8);
		flow.put("docs", Map.of("design", "{}"));
		this.chatModel.answer("{\"rows\":[{\"id\":\"S01\",\"behavior\":\"B-01\",\"kind\":\"확인\",\"screen\":\"FIXED\",\"task\":\"t\",\"expect\":\"e\",\"needs\":\"없음\",\"basis\":\"b\",\"dbCheck\":\"없음\"}]}");
		flow.step("step233");
		flow.step("step248");
		flow.step("step150");
		flow.step("step236");
		assertThat(flow.currentStepId()).as("" + flow.state("scenarioFixError") + flow.state("scenarioLinkCheck")).isEqualTo("step233");
		for (String stepId : List.of("step233", "step248", "step150", "step236", "step234", "step235", "step151")) {
			flow.step(stepId);
		}
		assertThat(Files.readString(this.file("03-4.testscenario.md"), StandardCharsets.UTF_8)).contains("FIXED");
	}

	@Test
	void 앞_줄이_뒤를_가리키면_지난_원본을_그대로_둔다() throws IOException {
		this.spec();
		Files.writeString(this.file("03-4.testscenario.json"), "OLD", StandardCharsets.UTF_8);
		WorkflowStepper flow = this.atStep("step233");
		flow.put("scenario", scenario(row("S01", "B-01", "S02"), row("S02", "B-01", "없음"))).put("projectId", "myApp")
			.put("scenarioFixError", "x");
		flow.step("step233");
		flow.step("step248");
		flow.step("step150");
		assertThat(flow.currentStepId()).isNotEqualTo("step236");
		assertThat(Files.readString(this.file("03-4.testscenario.json"), StandardCharsets.UTF_8)).isEqualTo("OLD");
	}

	@Test
	void 줄_실행_Agent는_시험_데이터의_이름과_값을_받는다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		Path folder = Files.createDirectories(this.workDir.resolve(NOW));
		Files.writeString(folder.resolve("03-4.testscenario.json"),
			"{\"rows\": [{\"id\": \"S01\", \"behavior\": \"B-01\", \"kind\": \"확인\", \"screen\": \"화면\", \"task\": \"대상 A 선택\", \"expect\": \"e\", \"needs\": \"없음\"}],"
				+ " \"testData\": [{\"name\": \"NAME_MARK\", \"condition\": \"조건\", \"value\": \"VALUE_MARK\", \"basis\": \"b\"}]}", StandardCharsets.UTF_8);
		// 번호는 실제 실행처럼 numberItems가 매긴다
		WorkflowStepper flow = this.atStep("step235");
		flow.put("projectId", "noSuchProject");
		flow.step("step235");
		flow.jumpTo("step152");
		flow.step("step152");
		flow.step("step153");
		flow.step("step238");
		// 다음은 테스트 서버 기동이고, 그 뒤에 한 줄씩 실행한다
		assertThat(flow.currentStepId()).isEqualTo("step29");
		this.chatModel.answer("{\"done\":false,\"matched\":false,\"observed\":\"x\"}");
		flow.jumpTo("step154");
		flow.step("step154");
		assertThat(this.chatModel.prompts()).as("" + flow.errorMessage() + flow.state("scenarioLines") + flow.state("scenarioAnswers")).isNotEmpty();
		assertThat(ScriptedChatModel.textOf(this.chatModel.prompts().get(0))).contains("test_data", "NAME_MARK", "VALUE_MARK");
	}

	@Test
	void 줄에_키가_적힌_옛_원본도_번호를_맞추고_문서로_그린다() throws IOException {
		Path folder = Files.createDirectories(this.workDir.resolve(NOW));
		// 옛 원본: 줄에 키가 있고 dbCheck와 testData가 없다
		Files.writeString(folder.resolve("03-4.testscenario.json"),
			"{\"rows\": [{\"id\": \"S01\", \"behavior\": \"B-01\", \"kind\": \"확인\", \"screen\": \"화면\", \"task\": \"K-0001 선택\", \"expect\": \"e\", \"needs\": \"없음\"}]}",
			StandardCharsets.UTF_8);
		WorkflowStepper flow = this.atStep("step235");
		flow.step("step235");
		assertThat(flow.currentStepId()).isEqualTo("step151");
		flow.step("step151");
		String text = Files.readString(this.file("03-4.testscenario.md"), StandardCharsets.UTF_8);
		assertThat(text).contains("| 1 | B-01 | 확인 | 화면 | K-0001 선택 | e | 없음 |", "줄은 데이터를 이 이름으로 부릅니다").doesNotContain("각 줄에도 같은 값");
		flow.jumpTo("step152");
		flow.step("step152");
		assertThat(flow.currentStepId()).isEqualTo("step153");
	}

	@Test
	void 경고는_원본_목록으로_남아_문서에_그려지고_빼면_사라진다() throws IOException {
		this.spec();
		Map<String, Object> scenario = scenario(row("S01", "B-01", "없음"));
		scenario.put("dataGaps", List.of(Map.of("behavior", "B-01-예1", "reason", "S01과 다른 계정이 있어야 한다")));
		WorkflowStepper flow = this.draw(scenario);

		assertThat(gapsSection()).contains("- B-01-예1: 1번 줄과 다른 계정이 있어야 한다").doesNotContain("없음");
		assertThat(Files.readString(this.file("03-4.testscenario.json"), StandardCharsets.UTF_8)).contains("\"dataGaps\"", "S01과 다른 계정");

		// 도우미 [반영]처럼 원본에서 항목을 빼고 assist-originals의 render-steps(step235, step151)로 다시 그린다
		String path = this.file("03-4.testscenario.json").toString().replace("\\", "/");
		assertThat(new FileTool().removeItem(path, "B-01-예1", "behavior", "dataGaps")).doesNotStartWith("실패");
		flow.jumpTo("step235");
		flow.step("step235");
		flow.step("step151");
		assertThat(gapsSection()).contains("- 없음").doesNotContain("B-01-예1");
	}

	/** 문서 맨 위의 '확인하지 못할 수 있는 행동' 절입니다. */
	private String gapsSection() throws IOException {
		String text = Files.readString(this.file("03-4.testscenario.md"), StandardCharsets.UTF_8);
		return text.substring(text.indexOf("## 확인하지 못할 수 있는 행동"), text.indexOf("## 시험 데이터"));
	}

	@Test
	void 글에_적힌_줄_id는_문서와_줄_실행에서_번호가_되고_원본은_그대로다() throws IOException {
		this.spec();
		Map<String, Object> first = row("S01", "B-01, B-01-예1", "없음");
		Map<String, Object> second = row("S02", "B-01", "S01");
		second.put("task", "S01에서 연 창을 닫는다 (화면 S-01, KS01X는 그대로)");
		second.put("expect", "S01과 같다");
		second.put("dbCheck", "S01이 만든 행이 그대로");
		Map<String, Object> scenario = scenario(first, second);
		scenario.put("testData", List.of(Map.of("name", "대상", "condition", "S02에서 쓸 수 있음", "value", "없음", "basis", "b")));
		WorkflowStepper flow = this.draw(scenario);

		String text = Files.readString(this.file("03-4.testscenario.md"), StandardCharsets.UTF_8);
		assertThat(text).contains("| 1 | B-01, B-01-예1 |", "1번 줄에서 연 창을 닫는다 (화면 S-01, KS01X는 그대로)", "1번 줄과 같다",
			"- 2번 줄: 1번 줄이 만든 행이 그대로", "| 대상 | 2번 줄에서 쓸 수 있음 |");
		assertThat(Files.readString(this.file("03-4.testscenario.json"), StandardCharsets.UTF_8)).contains("S01에서 연 창");

		flow.jumpTo("step152");
		flow.step("step152");
		flow.step("step153");
		flow.step("step238");
		// 다음은 테스트 서버 기동이고, 그 뒤에 한 줄씩 실행한다
		assertThat(flow.currentStepId()).isEqualTo("step29");
		assertThat(((Map<?, ?>) ((List<?>) flow.state("scenarioLineRows")).get(1)).get("task")).isEqualTo("1번 줄에서 연 창을 닫는다 (화면 S-01, KS01X는 그대로)");
	}

	@Test
	void 준비_줄의_빈_행동_ID는_그_재료를_쓰는_뒤_줄에서_채워_원본으로_남는다() throws IOException {
		this.spec();
		Map<String, Object> make = row("S01", "", "없음");
		make.put("kind", "준비");
		Map<String, Object> approve = row("S02", "", "S01");
		approve.put("kind", "준비");
		WorkflowStepper flow = this.draw(scenario(make, approve, row("S03", "B-01", "S02"), row("S04", "B-01-예1", "S01")));

		// 준비 줄 1은 뒤 줄 2(빈칸이라 그 뒤 3까지)와 4가 쓰고, 준비 줄 2는 3이 쓴다
		String json = Files.readString(this.file("03-4.testscenario.json"), StandardCharsets.UTF_8);
		assertThat(json).contains("\"behavior\" : \"B-01, B-01-예1\"", "\"behavior\" : \"B-01\"");
	}

	@Test
	void DB에서_볼_것이_없는_줄은_문서의_DB_절에_나오지_않고_빈칸은_걸린다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		this.spec();
		Map<String, Object> blank = row("S01", "B-01", "없음");
		blank.put("dbCheck", "");
		WorkflowStepper flow = this.atStep("step233");
		flow.put("scenario", scenario(blank)).put("projectId", "myApp").put("scenarioFixError", "x");
		flow.step("step233");
		flow.step("step248");
		flow.step("step150");
		assertThat(String.valueOf(flow.state("scenarioCheck"))).contains("dbCheck");
	}

	@Test
	void 여러_행동을_확인하는_줄은_행동마다_판정에_들어간다() {
		List<Object> lines = new ArrayList<Object>();
		lines.add(line(1, "B-01, B-02", true, true));
		lines.add(line(2, "B-02", true, false));
		List<Object> records = DataLogic.judgeLines(lines, "item.behavior", false);
		assertThat(records).hasSize(2);
		assertThat(records.get(0).toString()).contains("id=B-01", "result=PASS");
		assertThat(records.get(1).toString()).contains("id=B-02", "result=FAIL");
	}

	private static Map<String, Object> line(int no, String behavior, boolean done, boolean matched) {
		Map<String, Object> item = new LinkedHashMap<String, Object>();
		item.put("line", Integer.valueOf(no));
		item.put("behavior", behavior);
		item.put("task", "[버튼] " + no);
		Map<String, Object> answer = new LinkedHashMap<String, Object>();
		answer.put("done", Boolean.valueOf(done));
		answer.put("matched", Boolean.valueOf(matched));
		answer.put("observed", "본 것 " + no);
		Map<String, Object> record = new LinkedHashMap<String, Object>();
		record.put("item", item);
		record.put("result", answer);
		record.put("success", Boolean.TRUE);
		return record;
	}

	@Test
	void 순서표_결과는_행동별_판정으로_모아_검증_결과보다_앞세운다() {
		List<Object> lines = new ArrayList<Object>();
		lines.add(line(1, "B-01", true, true));
		lines.add(line(2, "B-02", true, false));
		lines.add(line(3, "B-03", false, false));
		Map<String, Object> old = new LinkedHashMap<String, Object>();
		old.put("id", "B-02");
		old.put("result", "PASS");
		List<Object> verification = new ArrayList<Object>();
		verification.add(old);
		WorkflowStepper flow = this.atStep("step155");
		flow.put("scenarioLines", lines).put("verificationAll", verification);

		flow.step("step155");
		assertThat(flow.currentStepId()).isEqualTo("step176");
		flow.jumpTo("step156");
		flow.step("step156");
		assertThat(flow.currentStepId()).isEqualTo("step164");

		List<?> all = (List<?>) flow.state("verificationAll");
		assertThat(all).hasSize(2);
		assertThat(((Map<?, ?>) all.get(0)).get("result")).isEqualTo("FAIL");
		assertThat(((Map<?, ?>) all.get(1)).get("id")).isEqualTo("B-01");
		assertThat(((Map<?, ?>) all.get(1)).get("result")).isEqualTo("PASS");
	}

	@Test
	void 순서표가_없으면_쓰고_쓰지_못하면_순서표_없이_서버를_띄운다() {
		assumeFalse(this.chatModel.isLlmCall());
		WorkflowStepper flow = this.atStep("step152");
		flow.put("projectId", "noSuchProject").put("projectRevision", Map.of("sourceRoot", "/app/myApp"));
		flow.step("step152");
		assertThat(flow.currentStepId()).isEqualTo("step232");
		flow.step("step232");
		// 설계 원본이 없어 쓰기가 실패한다
		flow.step("step149");
		assertThat(String.valueOf(flow.state("scenarioError"))).contains("03-1.design.json");
		assertThat(flow.currentStepId()).isEqualTo("step29");

		// 줄이 없으면 줄 실행과 판정 모으기는 그냥 지나가고 동작 검증으로 간다
		flow.jumpTo("step154");
		flow.step("step154");
		flow.step("step155");
		assertThat(flow.status()).as(flow.errorMessage()).isNotEqualTo(WorkFlowExecutionStatus.FAILED);
		assertThat(flow.currentStepId()).isEqualTo("step176");
	}

	@Test
	void 쓴_순서표의_모양이_틀리면_같은_결정_안에서_다시_쓰지_않는다() throws IOException {
		assumeFalse(this.chatModel.isLlmCall());
		this.spec();
		Files.writeString(this.file("03-1.design.json"), "{}", StandardCharsets.UTF_8);
		Files.writeString(this.file("03-2.taskitems.json"), "{}", StandardCharsets.UTF_8);
		WorkflowStepper flow = this.atStep("step152");
		flow.put("projectId", "noSuchProject").put("projectRevision", Map.of("sourceRoot", "/app/myApp"));
		String wrong = "{\"rows\":[{\"id\":\"S01\",\"behavior\":\"B-01\",\"kind\":\"확인\",\"screen\":\"s\",\"task\":\"t\",\"expect\":\"e\",\"needs\":\"S09\",\"basis\":\"b\",\"dbCheck\":\"없음\"}]}";
		for (int i = 0; i < 6; i++) {
			this.chatModel.answer(wrong);
		}
		int steps = 0;
		while (!"step29".equals(flow.currentStepId()) && steps++ < 30) {
			flow.step(flow.currentStepId());
		}
		assertThat(flow.currentStepId()).isEqualTo("step29");
		// 처음 쓰기 한 번과 고치기 한 번뿐이다
		assertThat(this.chatModel.prompts()).hasSize(2);
	}

}
