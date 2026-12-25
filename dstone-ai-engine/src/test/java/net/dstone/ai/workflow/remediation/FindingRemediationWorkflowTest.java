package net.dstone.ai.workflow.remediation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.fasterxml.jackson.databind.JsonNode;

import net.dstone.ai.common.consts.WorkFlowExecutionStatus;
import net.dstone.ai.common.knowledge.KnowledgeClient;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.support.ScriptedChatModel;
import net.dstone.ai.support.WorkflowTestBase;
import net.dstone.ai.tools.remediation.Finding;

/**
 * <pre>
 * 검출 목록 일괄 조치 Workflow를 LLM과 분석 서버 없이 처음부터 최종 승인까지 한 바퀴 돌립니다.
 * 작은 가짜 작업 폴더(src/test/resources/remediation/workflow)를 임시 폴더에 옮겨 씁니다.
 * 묶음은 걸러내기, 레시피, 공통 부품, 동작이 달라지는 레시피, 정책으로 정한 것 다섯 가지입니다.
 * </pre>
 */
public class FindingRemediationWorkflowTest extends WorkflowTestBase {

	private static final String WORKFLOW_ID = "finding-remediation-workflow";

	@TempDir
	Path folder;

	@MockitoBean
	KnowledgeClient knowledgeClient;

	@Test
	void 새_Tool이_겹치는_이름_없이_등록된다() {
		for (String name : Arrays.asList("detectFindingFormat", "convertFindings", "enrichFindings", "mergeFindings", "applyFindingPolicy",
				"groupFindings", "applyJudgements", "checkFindingMapping", "runCheckCommand", "saveFindingPolicy", "compareFindings", "writeSuppressions", "updateBuildVersions", "applyRecipe", "compileBaseline",
				"verifyChanges")) {
			assertThat(this.hasTool(name)).as(name).isTrue();
		}
		List<String> names = this.configTool.toolNames();
		assertThat(names).doesNotHaveDuplicates();
	}

	@Test
	void 요청서에서_최종_승인까지_한_바퀴_돈다() throws Exception {
		assumeFalse(this.chatModel.isLlmCall());
		Path source = this.folder.resolve("app");
		Path work = this.folder.resolve("work");
		Path store = this.folder.resolve("store");
		this.prepare(source, work, store);
		this.knowledge();
		this.judgements();
		this.recipes(work);
		// 공통 부품 고치기와 바뀐 줄 검토
		this.chatModel.answerWhen("RULE_SHARED", "{\"changes\":[\"고칠 것이 없습니다\"],\"unresolved\":[]}");
		this.chatModel.answer("{\"notes\":[],\"summary\":\"조치 방향대로 바뀌었습니다\"}");

		WorkFlowExecution execution = this.run(WORKFLOW_ID, path(work));

		assertThat(execution.errorMessage()).isNull();
		assertThat(execution.status()).isEqualTo(WorkFlowExecutionStatus.WAITING_APPROVAL);
		assertThat(this.pendingApproval(execution).stepId()).isEqualTo("step17");
		Map<?, ?> grouped = (Map<?, ?>) this.state(execution).get("grouped");
		assertThat((List<?>) grouped.get("judgeGroups")).hasSize(4);
		assertThat((List<?>) grouped.get("policyGroups")).hasSize(1);

		execution = this.decide(execution, "조치 진행", null);

		assertThat(execution.errorMessage()).isNull();
		assertThat(execution.status()).isEqualTo(WorkFlowExecutionStatus.WAITING_APPROVAL);
		assertThat(this.pendingApproval(execution).stepId()).isEqualTo("step32");
		assertThat(this.stepIds(execution)).contains("step15", "step15.fix", "step18", "step19", "step20[0]", "step22[0]", "step22[1]", "step23", "step24[0]", "step24[1]",
				"step26", "step27", "step30", "step31").doesNotContain("step04");

		// 걸러내기 판정과 정책으로 정한 것은 예외 설정에 남는다
		Map<?, ?> suppression = (Map<?, ?>) this.state(execution).get("suppression");
		assertThat(suppression.get("suppressedFindings")).isEqualTo(5);
		// 동작이 달라지는 레시피는 표본까지만이고 전체에는 적용하지 않는다
		String changed = Files.readString(work.resolve("dev-resources/sample/Service.java"), StandardCharsets.UTF_8);
		assertThat(changed).contains("e.toString();").doesNotContain("e.printStackTrace();").contains("left.equals(right)");
		assertThat(work.resolve("remediation/report.md")).content(StandardCharsets.UTF_8)
				.contains("| 걸러내기 | 1 |", "고침 3", "전체에 적용하지 않음: G0002", "## 실행 중 실패\n없음");
		assertThat(store.resolve("finding-policy.json")).content(StandardCharsets.UTF_8).contains("RULE_NOTE");
		// 원본은 그대로다
		assertThat(Files.readString(source.resolve("sample/Service.java"), StandardCharsets.UTF_8)).contains("e.printStackTrace();");
		assertThat(this.chatModel.remaining()).isZero();

		execution = this.decide(execution, "승인", null);

		assertThat(execution.status()).isEqualTo(WorkFlowExecutionStatus.DONE);
	}

	@Test
	void 처음_보는_형식은_규칙_초안을_승인받고_개별_수정과_확인_명령을_거친다() throws Exception {
		assumeFalse(this.chatModel.isLlmCall());
		Path source = this.folder.resolve("app");
		Path work = this.folder.resolve("work");
		Path store = this.folder.resolve("store");
		this.prepare(source, work, store);
		this.knowledge();
		Files.delete(work.resolve("scan/result.sarif"));
		Files.writeString(work.resolve("scan/list.json"), "{\"entries\":["
				+ "{\"code\":\"RULE_LINE\",\"text\":\"시험 검출\",\"path\":\"sample/Service.java\",\"at\":6}]}", StandardCharsets.UTF_8);
		Files.writeString(work.resolve("00.request.md"),
				Files.readString(work.resolve("00.request.md"), StandardCharsets.UTF_8) + "\n## 확인 명령\ntest -f {workDir}/sample/Service.java\n",
				StandardCharsets.UTF_8);

		// 변환 규칙 초안: 파일을 쓰고 답합니다
		String marker = "새 결과 형식의 변환 규칙을 쓰는 개발자";
		String rule = path(work.resolve("remediation/formats/list-report.yml"));
		String yaml = "name: list-report\\nkind: json\\naccepts: { hasPath: entries }\\nitems: entries\\n"
				+ "fields: { rule: code, message: text, file: path, line: at }\\n";
		this.chatModel.answerToolCallsWhen(marker, "writeFile", "{\"filePath\":\"" + rule + "\",\"fileContents\":\"" + yaml + "\"}");
		this.chatModel.answerWhen(marker, "{\"formats\":[{\"name\":\"list-report\",\"file\":\"" + rule + "\",\"note\":\"시험\"}]}");

		WorkFlowExecution execution = this.run(WORKFLOW_ID, path(work));

		assertThat(execution.errorMessage()).isNull();
		assertThat(this.pendingApproval(execution).stepId()).isEqualTo("step07");
		assertThat(((Map<?, ?>) this.state(execution).get("mappingCheck")).get("route")).isEqualTo("ok");

		// 검출 한 건의 표본 id는 내용으로 정해집니다
		Finding.Builder expected = new Finding.Builder();
		expected.tool = "list-report";
		expected.rule = "RULE_LINE";
		expected.message = "시험 검출";
		expected.file = "sample/Service.java";
		expected.line = 6;
		this.chatModel.answerWhen("RULE_LINE", "{\"verdicts\":[" + verdict("G0001", "개별 판단", expected.build().hashId(), false, false, "") + "]}");
		execution = this.decide(execution, "승인", null);
		assertThat(execution.errorMessage()).isNull();
		assertThat(this.pendingApproval(execution).stepId()).isEqualTo("step17");

		// 개별 수정이 overlay에 파일을 쓰고, 바뀐 줄 검토가 봅니다
		String overlay = path(work.resolve("dev-resources/sample/Service.java"));
		this.chatModel.answerToolCalls("writeFile", "{\"filePath\":\"" + overlay + "\",\"fileContents\":\"package sample;\\n\"}");
		this.chatModel.answer("{\"changes\":[\"한 곳을 고쳤습니다\"],\"unresolved\":[]}", "{\"notes\":[],\"summary\":\"검토했습니다\"}");
		execution = this.decide(execution, "조치 진행", null);

		assertThat(execution.errorMessage()).isNull();
		assertThat(this.pendingApproval(execution).stepId()).isEqualTo("step32");
		assertThat(this.stepIds(execution)).contains("step06", "step74", "step07", "step25[0]", "step27", "step28").doesNotContain("step20[0]");
		assertThat(((Map<?, ?>) this.state(execution).get("checkResult")).get("route")).isEqualTo("ok");
		assertThat(work.resolve("remediation/report.md")).content(StandardCharsets.UTF_8)
				.contains("이번에 승인한 변환 규칙", "## 개별 수정\n- 한 곳을 고쳤습니다", "## 확인 명령\n- 결과: 통과");
		assertThat(this.chatModel.remaining()).isZero();

		execution = this.decide(execution, "승인", null);
		assertThat(execution.status()).isEqualTo(WorkFlowExecutionStatus.DONE);
	}

	/** 가짜 작업 폴더를 임시 폴더에 옮기고 요청서의 자리를 채웁니다. */
	private void prepare(Path source, Path work, Path store) throws Exception {
		File fixture = new File(MODULE_DIR, "src/test/resources/remediation/workflow");
		Files.createDirectories(source.resolve("sample"));
		Files.createDirectories(work.resolve("scan"));
		Files.copy(new File(fixture, "source/sample/Service.java").toPath(), source.resolve("sample/Service.java"));
		Files.copy(new File(fixture, "scan/result.sarif").toPath(), work.resolve("scan/result.sarif"));
		Files.copy(new File(fixture, "policy.yml").toPath(), work.resolve("policy.yml"));
		String request = Files.readString(new File(fixture, "00.request.md").toPath(), StandardCharsets.UTF_8)
				.replace("{{sourceRoot}}", path(source))
				.replace("{{storeDir}}", path(store))
				.replace("{{policyFile}}", path(work.resolve("policy.yml")));
		Files.writeString(work.resolve("00.request.md"), request, StandardCharsets.UTF_8);
	}

	/** 분석 서버 대역: 분석 리비전 하나가 있고 내용은 비어 있습니다. */
	private void knowledge() throws Exception {
		final JsonNode revisions = this.objectMapper.readTree("[{\"status\":\"READY\",\"revisionId\":1}]");
		final JsonNode empty = this.objectMapper.readTree("{}");
		when(this.knowledgeClient.get(anyString(), any())).thenAnswer(new Answer<JsonNode>() {
			@Override
			public JsonNode answer(InvocationOnMock invocation) {
				String url = invocation.getArgument(0);
				return url.endsWith("/revisions") ? revisions : empty;
			}
		});
	}

	/**
	 * <pre>
	 * 묶음 id는 건수가 많은 순서입니다: NOTE 4건(G0001), COMPARE 3건, TRACE 3건(건수가 같으면 규칙 이름순), SHARED 2건, ECHO 1건.
	 * 건수가 적은 기계적 변환은 개별 판단으로 바뀌므로 레시피 묶음은 3건 이상입니다.
	 * 표본 id는 검출 내용의 해시라 가짜 작업 폴더가 그대로면 늘 같습니다.
	 * 첫 답 하나에서 표본 id를 빠뜨려, 판정 확인이 걸러 내고 다시 답하게 하는 길도 지나갑니다.
	 * </pre>
	 */
	private void judgements() {
		this.chatModel.answerWhen("RULE_NOTE", "{\"verdicts\":[" + noteVerdict("") + "]}");
		this.chatModel.answerWhen("RULE_TRACE", "{\"verdicts\":[" + traceVerdict() + "]}");
		this.chatModel.answerWhen("RULE_SHARED", "{\"verdicts\":[" + sharedVerdict() + "]}");
		this.chatModel.answerWhen("RULE_COMPARE", "{\"verdicts\":[" + compareVerdict() + "]}");
		this.chatModel.answerWhen("RULE_NOTE",
				"{\"verdicts\":[" + noteVerdict("fc6e52e400af0970") + "," + traceVerdict() + "," + sharedVerdict() + "," + compareVerdict() + "]}");
	}

	private static String noteVerdict(String sampleId) {
		return verdict("G0001", "걸러내기", sampleId, false, false, ",\"reason\":\"참고용 알림\",\"match\":{\"rule\":[\"RULE_NOTE\"]}");
	}

	private static String traceVerdict() {
		return verdict("G0003", "기계적 변환", "a1be905a0ca3b5e6", true, false, "");
	}

	private static String sharedVerdict() {
		return verdict("G0004", "공통 조치", "2be3dc9a7e5468cb", false, false, "");
	}

	private static String compareVerdict() {
		return verdict("G0002", "기계적 변환", "b127dfb095dc0a7f", true, true,
				",\"questions\":[{\"text\":\"(G0002) 비교 방식을 바꿀까요? (a) 바꾼다 (b) 둔다\"}]");
	}

	private void recipes(Path work) throws Exception {
		this.recipe(work, "G0003", "RULE_TRACE", "id: R-G0003\\nbundle: G0003\\nfind: \\\"$X.printStackTrace()\\\"\\nreplace: \\\"$X.toString()\\\"\\n");
		this.recipe(work, "G0002", "RULE_COMPARE",
				"id: R-G0002\\nbundle: G0002\\nfind: \\\"$X.equals($Y)\\\"\\nreplace: \\\"$X == $Y\\\"\\nmark: behaviorChange\\n");
	}

	private void recipe(Path work, String group, String marker, String yaml) {
		String file = path(work.resolve("remediation/recipes/" + group + ".yml"));
		this.chatModel.answerToolCallsWhen(marker, "writeFile", "{\"filePath\":\"" + file + "\",\"fileContents\":\"" + yaml + "\"}");
		this.chatModel.answerWhen(marker, "{\"recipes\":[{\"id\":\"" + group + "\",\"file\":\"" + file + "\",\"note\":\"시험\"}]}");
	}

	private static String verdict(String id, String branch, String sampleId, boolean needsRecipe, boolean behaviorChange, String more) {
		return "{\"id\":\"" + id + "\",\"branch\":\"" + branch + "\",\"sampleId\":\"" + sampleId + "\",\"evidence\":\"Service.java:1\","
				+ "\"direction\":\"시험 방향\",\"needsRecipe\":" + needsRecipe + ",\"behaviorChange\":" + behaviorChange + more + "}";
	}

	private static String path(Path path) {
		return path.toString().replace('\\', '/');
	}

}
