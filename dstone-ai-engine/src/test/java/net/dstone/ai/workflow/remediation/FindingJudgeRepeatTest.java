package net.dstone.ai.workflow.remediation;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import net.dstone.ai.support.WorkflowStepper;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * 묶음 판정만 실제 LLM으로 몇 번 되풀이해 갈래가 같게 나오는지 봅니다.
 * 판정 Agent를 고친 뒤 전체 실행 대신 이것으로 싸게 확인합니다.
 * 사실 덧붙이기 ~ 묶기(LLM 없음)를 다시 돌린 뒤, 고른 묶음만 판정합니다.
 *   mvn test -DskipTests=false -Dtest=FindingJudgeRepeatTest -Ddstone.ai.test.llmcall=true \
 *       -Dremediation.workDir=/작업/폴더 -Dremediation.groups=G0001,G0002 -Dremediation.repeat=3 \
 *       -Dremediation.values=projectId=…;guideBundle=…;sourceRoot=…;libDirs=…;dependencyFiles=…;repositories=…
 * 작업 폴더에는 remediation/findings.jsonl(변환 결과)이 있어야 합니다. 그 폴더의 remediation/ 아래 파일을 다시 씁니다.
 * values의 목록 값은 쉼표로 나눕니다.
 * </pre>
 */
public class FindingJudgeRepeatTest extends WorkflowTestBase {

	private static final String WORKFLOW_ID = "finding-remediation-workflow";

	private static final List<String> LIST_VALUES = Arrays.asList("libDirs", "dependencyFiles", "repositories", "policyFiles");

	@Test
	@SuppressWarnings("unchecked")
	void 고른_묶음을_여러_번_판정한다() {
		String work = System.getProperty("remediation.workDir");
		assumeTrue(work != null && new File(work, "remediation/findings.jsonl").isFile(), "remediation.workDir 속성이 없어 건너뜁니다");
		assumeTrue(this.chatModel.isLlmCall(), "실제 LLM 스위치가 꺼져 있어 건너뜁니다");
		List<String> ids = Arrays.asList(System.getProperty("remediation.groups", "").split(","));
		int repeat = Integer.parseInt(System.getProperty("remediation.repeat", "3"));

		for (int round = 1; round <= repeat; round++) {
			WorkflowStepper flow = this.stepper(WORKFLOW_ID, work);
			for (String pair : System.getProperty("remediation.values", "").split(";")) {
				int at = pair.indexOf('=');
				if (at > 0) {
					String name = pair.substring(0, at).trim();
					String value = pair.substring(at + 1).trim();
					flow.put(name, LIST_VALUES.contains(name) ? Arrays.asList(value.split(",")) : value);
				}
			}
			if (flow.state("policyFiles") == null) {
				flow.put("policyFiles", new ArrayList<Object>());
			}
			flow.jumpTo("step10").step("step10").step("step11").step("step12").step("step13");

			Map<String, Object> grouped = new LinkedHashMap<String, Object>((Map<String, Object>) flow.state("grouped"));
			List<Object> picked = new ArrayList<Object>();
			for (Object group : (List<Object>) grouped.get("judgeGroups")) {
				if (ids.contains(String.valueOf(((Map<String, Object>) group).get("id")))) {
					picked.add(group);
				}
			}
			grouped.put("judgeGroups", picked);
			flow.put("grouped", grouped).step("step14");

			for (Object each : (List<Object>) flow.state("judgements")) {
				Object answer = each instanceof Map ? ((Map<String, Object>) each).get("result") : each;
				Object verdicts = answer instanceof Map ? ((Map<String, Object>) answer).get("verdicts") : answer;
				if (verdicts instanceof List) {
					for (Object verdict : (List<Object>) verdicts) {
						Map<String, Object> v = (Map<String, Object>) verdict;
						String evidence = String.valueOf(v.get("evidence"));
						System.out.println("[judgeRepeat] round " + round + " " + v.get("id") + " " + v.get("branch") + " behaviorChange=" + v.get("behaviorChange")
							+ " / " + (evidence.length() > 300 ? evidence.substring(0, 300) + "…" : evidence));
					}
				} else {
					System.out.println("[judgeRepeat] round " + round + " 답 없음: " + each);
				}
			}
		}
	}
}
