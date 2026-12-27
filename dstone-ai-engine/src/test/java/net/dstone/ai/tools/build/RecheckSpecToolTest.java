package net.dstone.ai.tools.build;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.test.util.ReflectionTestUtils;

import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.tools.db.DbQueryTool;
import net.dstone.ai.tools.file.FileTool;

/**
 * <pre>
 * 확인 명세로 다시 확인(recheckBySpec)과 명세 바로 확인(checkRecheckSpecs)을 서버·브라우저 없이 봅니다.
 * 다시 실행(replayChecks)과 조회(dbQuery)는 가짜로 바꿉니다.
 * </pre>
 */
public class RecheckSpecToolTest {

	private static final ObjectMapper JSON = new ObjectMapper();
	private static final String ALIAS = "test-main";
	private static final String SQL = "SELECT st FROM t WHERE name = '넣은값'";

	@TempDir
	Path dir;

	private ReplayChecksTool replay;
	private DbQueryTool db;
	private TestServerService service;
	private RecheckSpecTool tool;
	private ToolContext context;

	@BeforeEach
	void setUp() {
		this.replay = mock(ReplayChecksTool.class);
		this.db = mock(DbQueryTool.class);
		this.service = mock(TestServerService.class);
		FileTool files = mock(FileTool.class);
		when(files.writeFile(anyString(), anyString())).thenAnswer(new Answer<String>() {
			@Override
			public String answer(InvocationOnMock invocation) throws Exception {
				Files.writeString(Path.of((String) invocation.getArgument(0)), (String) invocation.getArgument(1), StandardCharsets.UTF_8);
				return "저장했습니다";
			}
		});
		Map<String, Object> endpoint = new LinkedHashMap<String, Object>();
		endpoint.put("url", "http://localhost:46627/");
		endpoint.put("aliases", List.of(ALIAS));
		when(this.service.endpoint(anyString(), any())).thenReturn(endpoint);
		when(this.db.dbQuery(anyString(), anyString(), any())).thenReturn("열: ST | AMT\n1) DONE | 52.00\n1행\n");
		this.replayAnswer(true);

		this.tool = new RecheckSpecTool();
		ReflectionTestUtils.setField(this.tool, "replayChecksTool", this.replay);
		ReflectionTestUtils.setField(this.tool, "dbQueryTool", this.db);
		ReflectionTestUtils.setField(this.tool, "service", this.service);
		ReflectionTestUtils.setField(this.tool, "fileTool", files);
		this.context = new ToolContext(StepRef.toolContextOf("", new StepRef("run", "step245")));
	}

	private void replayAnswer(boolean ok) {
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("found", Boolean.TRUE);
		result.put("ok", Boolean.valueOf(ok));
		result.put("steps", List.of(Map.of("n", 1), Map.of("n", 2), Map.of("n", 3)));
		result.put("failedAt", ok ? null : Integer.valueOf(2));
		result.put("snapshot", "- heading \"처리 완료\"\n- row \"넣은값  DONE\"");
		result.put("message", ok ? "모두 다시 실행" : "2번째 단계에서 멈춤");
		when(this.replay.replayChecks(anyString(), anyString(), anyString(), any(), any(), any())).thenReturn(result);
	}

	private static Map<String, Object> pass(String id, Object recheck) {
		Map<String, Object> one = new LinkedHashMap<String, Object>();
		one.put("id", id);
		one.put("task", id + " 확인");
		one.put("result", "PASS");
		one.put("evidence", "보였다");
		one.put("carried", Boolean.TRUE);
		if (recheck != null) {
			one.put("recheck", recheck);
		}
		return one;
	}

	private static List<Object> sqlSpec(Object expect) {
		Map<String, Object> spec = new LinkedHashMap<String, Object>();
		spec.put("alias", ALIAS);
		spec.put("sql", SQL);
		spec.put("expect", expect);
		return List.of(spec);
	}

	/** 행동 B-01(예시 B-01-예1)을 맡은 항목. attachByKey가 붙인 모양 그대로 */
	private static Map<String, Object> item(List<Object> previous, List<Object> lines) {
		Map<String, Object> target = new LinkedHashMap<String, Object>();
		target.put("id", "B-01");
		target.put("check", "첫째 확인");
		target.put("examples", List.of(Map.of("id", "B-01-예1", "expect", "끝남")));
		Map<String, Object> item = new LinkedHashMap<String, Object>();
		item.put("id", "B-01");
		item.put("target", target);
		item.put("previous", previous);
		item.put("line_results", lines);
		return item;
	}

	private Map<String, Object> run(List<Object> items) {
		return this.tool.recheckBySpec(items, null, List.of("target.id", "target.examples.id"), null, null, "/x/test-writes.json", "step35",
			"P", null, null, null, null, null, null, this.context);
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> list(Map<String, Object> result, String name) {
		return (List<Map<String, Object>>) result.get(name);
	}

	@Test
	void 명세가_모두_맞으면_항목을_빼고_지난_PASS를_이번_PASS로_낸다() {
		List<Object> previous = new ArrayList<Object>();
		previous.add(pass("B-01", sqlSpec(List.of(Map.of("ST", "DONE", "AMT", 52)))));
		previous.add(pass("B-01-예1", List.of(Map.of("screen", "처리 완료"))));

		Map<String, Object> result = this.run(List.of(item(previous, List.of())));

		assertThat(list(result, "items")).isEmpty();
		assertThat(list(result, "results")).hasSize(2);
		Map<String, Object> first = list(result, "results").get(0);
		assertThat(first).containsEntry("id", "B-01").containsEntry("result", "PASS").containsEntry("checkedBy", "engine").doesNotContainKey("carried");
		assertThat((String) first.get("evidence")).startsWith("엔진 다시 확인").contains("3단계").contains("보였다");
		// 다음 회차도 같은 명세로 다시 확인할 수 있게 명세를 그대로 둔다
		assertThat(first).containsKey("recheck");
		verify(this.replay).replayChecks("/x/test-writes.json", "B-01", "P", null, "step35", this.context);
		assertThat(list(result, "summary").get(0)).containsEntry("outcome", "passed");
	}

	@Test
	void 명세가_다르면_아무것도_내지_않고_항목을_그대로_넘긴다() {
		List<Object> previous = new ArrayList<Object>();
		previous.add(pass("B-01", sqlSpec(List.of(Map.of("ST", "READY")))));
		previous.add(pass("B-01-예1", sqlSpec(Map.of("count", 2))));

		Map<String, Object> result = this.run(List.of(item(previous, List.of())));

		assertThat(list(result, "items")).hasSize(1);
		assertThat(list(result, "items").get(0).get("line_results")).isEqualTo(List.of());
		assertThat(list(result, "results")).isEmpty();
		assertThat(list(result, "summary").get(0)).containsEntry("outcome", "specMismatch");
	}

	@Test
	void 다시_실행이_깨지면_명세를_보지_않고_항목을_그대로_넘긴다() {
		this.replayAnswer(false);
		List<Object> previous = new ArrayList<Object>();
		previous.add(pass("B-01", sqlSpec(Map.of("count", 1))));
		previous.add(pass("B-01-예1", sqlSpec(Map.of("count", 1))));

		Map<String, Object> result = this.run(List.of(item(previous, List.of())));

		assertThat(list(result, "items")).hasSize(1);
		assertThat(list(result, "results")).isEmpty();
		assertThat(list(result, "summary").get(0)).containsEntry("outcome", "replayFailed");
		verify(this.db, never()).dbQuery(anyString(), anyString(), any());
	}

	@Test
	void 일부만_맞으면_맞은_기준을_이미_판정한_목록에_붙여_넘긴다() {
		List<Object> previous = new ArrayList<Object>();
		previous.add(pass("B-01", sqlSpec(Map.of("count", 1))));
		previous.add(pass("B-01-예1", List.of(Map.of("screen", "다른 글"))));

		Map<String, Object> result = this.run(List.of(item(previous, List.of())));

		assertThat(list(result, "results")).hasSize(1);
		assertThat(list(result, "results").get(0)).containsEntry("id", "B-01");
		assertThat(list(result, "items")).hasSize(1);
		@SuppressWarnings("unchecked")
		List<Map<String, Object>> judged = (List<Map<String, Object>>) list(result, "items").get(0).get("line_results");
		assertThat(judged).hasSize(1);
		assertThat(judged.get(0)).containsEntry("id", "B-01").containsEntry("checkedBy", "engine");
		assertThat(list(result, "summary").get(0)).containsEntry("outcome", "partial");
	}

	@Test
	void 명세가_없거나_지난번_통과가_아닌_기준이_있으면_다시_실행하지_않는다() {
		List<Object> noSpec = new ArrayList<Object>();
		noSpec.add(pass("B-01", sqlSpec(Map.of("count", 1))));
		noSpec.add(pass("B-01-예1", null));
		List<Object> failed = new ArrayList<Object>();
		failed.add(pass("B-01", sqlSpec(Map.of("count", 1))));
		failed.add(pass("B-01-예1", sqlSpec(Map.of("count", 1))));
		Map<String, Object> finding = pass("발견-B-01-1", null);
		finding.put("result", "FAIL");
		failed.add(finding);
		List<Object> missing = new ArrayList<Object>();
		missing.add(pass("B-01", sqlSpec(Map.of("count", 1))));

		Map<String, Object> result = this.run(List.of(item(noSpec, List.of()), item(failed, List.of()), item(missing, List.of())));

		assertThat(list(result, "items")).hasSize(3);
		assertThat(list(result, "results")).isEmpty();
		for (Map<String, Object> one : list(result, "summary")) {
			assertThat(one).containsEntry("outcome", "skipped");
		}
		verify(this.replay, never()).replayChecks(anyString(), anyString(), anyString(), any(), any(), any());
	}

	@Test
	void 이번에_이미_통과로_판정된_기준은_두고_나머지만_명세로_본다() {
		List<Object> previous = new ArrayList<Object>();
		previous.add(pass("B-01", sqlSpec(Map.of("count", 1))));
		List<Object> lines = new ArrayList<Object>();
		lines.add(Map.of("id", "B-01-예1", "result", "PASS"));

		Map<String, Object> result = this.run(List.of(item(previous, lines)));

		assertThat(list(result, "items")).isEmpty();
		assertThat(list(result, "results")).hasSize(1);
		assertThat(list(result, "results").get(0)).containsEntry("id", "B-01");
	}

	@Test
	void 테스트_서버가_없으면_항목을_그대로_넘긴다() {
		when(this.service.endpoint(anyString(), any())).thenReturn(null);
		List<Object> previous = new ArrayList<Object>();
		previous.add(pass("B-01", sqlSpec(Map.of("count", 1))));
		previous.add(pass("B-01-예1", sqlSpec(Map.of("count", 1))));

		Map<String, Object> result = this.run(List.of(item(previous, List.of())));

		assertThat(list(result, "items")).hasSize(1);
		verify(this.replay, never()).replayChecks(anyString(), anyString(), anyString(), any(), any(), any());
	}

	@Test
	void 조회_결과를_칸으로_풀어_숫자는_숫자로_견준다() {
		Map<String, Object> parsed = RecheckSpecTool.parseRows("열: ST | AMT\n1) DONE | 52.00\n2) NEW | NULL\n2행\n");
		assertThat(RecheckSpecTool.compare(parsed, List.of(Map.of("amt", 52), Map.of("ST", "NEW")))).isNull();
		assertThat(RecheckSpecTool.compare(parsed, Map.of("count", 2))).isNull();
		assertThat(RecheckSpecTool.compare(parsed, Map.of("count", 3))).contains("행 수");
		assertThat(RecheckSpecTool.compare(parsed, List.of(Map.of("ST", "DONE"), Map.of("ST", "DONE")))).contains("기대한 행이 없음");
		assertThat(RecheckSpecTool.compare(RecheckSpecTool.parseRows("열: ST\n(결과 없음)\n"), Map.of("count", 0))).isNull();
		assertThat(RecheckSpecTool.compare(RecheckSpecTool.parseRows("열: ST\n1) A\n1행까지만 보였습니다. 더 있습니다\n"), Map.of("count", 1))).contains("상한");
	}

	@Test
	@SuppressWarnings("unchecked")
	void 명세_바로_확인은_맞지_않는_명세를_기록에서_지우고_이유를_남긴다() throws Exception {
		List<Object> records = new ArrayList<Object>();
		records.add(pass("B-01", sqlSpec(Map.of("count", 1))));
		records.add(pass("B-02", sqlSpec(Map.of("count", 5))));
		records.add(pass("B-03", List.of(Map.of("screen", "처리 완료"))));
		Map<String, Object> failed = pass("B-04", sqlSpec(Map.of("count", 1)));
		failed.put("result", "FAIL");
		records.add(failed);
		Path file = this.dir.resolve("verification-records.json");
		Files.writeString(file, JSON.writeValueAsString(records), StandardCharsets.UTF_8);

		Map<String, Object> result = this.tool.checkRecheckSpecs(file.toString(), "P", null, null, null, null, null, this.context);

		assertThat(result).containsEntry("checked", 3).containsEntry("kept", 2).containsEntry("dropped", 1);
		List<Map<String, Object>> saved = JSON.readValue(Files.readString(file), List.class);
		assertThat(saved.get(0)).containsKey("recheck");
		assertThat(saved.get(1)).doesNotContainKey("recheck").containsKey("recheckProblem");
		// 화면 명세는 지금 화면으로 견주지 않고 둔다
		assertThat(saved.get(2)).containsKey("recheck");
		// 통과가 아닌 기록의 명세는 지운다
		assertThat(saved.get(3)).doesNotContainKey("recheck");
		verify(this.db, never()).dbQuery(eq("other"), anyString(), any());
	}

}
