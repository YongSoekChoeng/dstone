package net.dstone.ai.sm.common;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import net.dstone.common.utils.StringUtil;

/**
 * <pre>
 * SM 업무 요청 화면의 설정(application.yml의 dstone.ai.sm.*)입니다.
 * Workflow와 Agent의 이름을 여기서 받으므로, 다른 정의를 쓰려면 설정만 바꿉니다.
 * </pre>
 */
@Component
public class SmSettings {

	@Autowired
	private Environment environment;

	/** 요청 폴더를 두는 곳. 비우면 사용자 홈 아래 */
	public File requestRoot() {
		String root = this.get("request-root", "");
		return StringUtil.isEmpty(root) ? new File(System.getProperty("user.home"), ".dstone-ai-engine/sm-requests") : new File(root);
	}

	/** 검토용 실행이 이 승인 step까지 가면 분석을 마친 것으로 봅니다(요구 명세 승인) */
	public String reviewDoneStep() {
		return this.get("review-done-step", "step09");
	}

	public String workflowId() {
		return this.get("workflow-id", "sm-workflow");
	}

	public String interviewAgent() {
		return this.get("interview-agent", "sm-request-interview-agent");
	}

	public String reviewAgent() {
		return this.get("review-agent", "sm-request-review-agent");
	}

	public String questionAgent() {
		return this.get("question-agent", "sm-request-question-agent");
	}

	/** 승인 step의 approverRole 가운데 설계자가 결정하는 값 */
	public String architectRole() {
		return this.get("architect-role", "ARCHITECT");
	}

	/** 승인 step의 approverRole 가운데 개발자가 결정하는 값 */
	public String developerRole() {
		return this.get("developer-role", "DEVELOPER");
	}

	/** 설계자의 결정이 이 글자로 시작하면 개발 단계로 넘어간 것으로 봅니다 */
	public String developDecisionPrefix() {
		return this.get("develop-decision-prefix", "승인(개발진행");
	}

	/** 검토용 실행을 끝낼 때 고르는 결정 */
	public String stopDecision() {
		return this.get("stop-decision", "중지");
	}

	/** 검토용 실행에서 고를 수 있는 문서 수정 결정 */
	public List<String> reviewReviseDecisions() {
		return this.list("review-revise-decisions", "요구사항 수정");
	}

	/** 다음 실행이 이어받는 문서의 파일 이름 */
	public List<String> carryOverDocuments() {
		return this.list("carry-over-documents", "01.customer_requirement.json, 01.customer_requirement.md, 01-1.spec-check.json, 01-2.features.json, 01-3.data-scope.json");
	}

	/** 요구 명세 원본(JSON). 확정하기 전에 보일 것을 여기서 뽑습니다 */
	public String specDocument() {
		return this.get("spec-document", "01.customer_requirement.json");
	}

	/** 화면의 문서 목록에서 감추는 파일 이름. 파일은 그대로 만듭니다 */
	public List<String> hiddenDocuments() {
		return this.list("hidden-documents", "");
	}

	/** 도우미 Agent */
	public String assistAgent() {
		return this.get("assist-agent", "sm-design-assist-agent");
	}

	/**
	 * <pre>
	 * 승인이 아닌 화면(지금은 request)에서 도우미에게 알려 줄, 그 화면에서 할 수 있는 일입니다(assist-actions-{단계}).
	 * 승인 단계는 승인의 결정이 이 자리를 채우므로 두지 않습니다. 비우면 빈 글입니다.
	 * </pre>
	 */
	public String assistActions(String stage) {
		return this.get("assist-actions-" + stage, "");
	}

	/**
	 * <pre>
	 * 도우미가 붙는 승인 step과 그 단계 이름(spec, impact, design, develop). "step id: 단계"를 쉼표로 잇습니다.
	 * 단계 이름마다 assist-documents-{단계}, assist-editable-{단계}, assist-folders-{단계}, assist-state-{단계}를 둡니다.
	 * </pre>
	 */
	public Map<String, String> assistStages() {
		Map<String, String> stages = new LinkedHashMap<String, String>();
		for (String pair : this.list("assist-stages", "step09: spec, step13: design, step271: design, step19: develop, step61: develop, step269: develop")) {
			int colon = pair.indexOf(':');
			if (colon > 0) {
				stages.put(pair.substring(0, colon).trim(), pair.substring(colon + 1).trim());
			}
		}
		return stages;
	}

	/** 이 단계에서 도우미가 받는 문서의 파일 이름(앞의 것이 먼저 나온 문서). 작업 폴더에 없으면 요청 폴더에서 찾습니다 */
	public List<String> assistDocuments(String stage) {
		return this.list("assist-documents-" + stage, "");
	}

	/**
	 * <pre>
	 * 승인 step마다 '결정 필요 사항'을 펼쳐 보일 문서의 파일 이름입니다(decision-documents-{단계}). 단계 이름은 assist-stages를 씁니다.
	 * 적지 않은 step은 담지 않으며, 화면은 가장 최근에 쓴 문서를 펼칩니다.
	 * </pre>
	 */
	public Map<String, List<String>> decisionDocuments() {
		Map<String, List<String>> documents = new LinkedHashMap<String, List<String>>();
		for (Map.Entry<String, String> stage : this.assistStages().entrySet()) {
			List<String> names = this.list("decision-documents-" + stage.getValue(), "");
			if (!names.isEmpty()) {
				documents.put(stage.getKey(), names);
			}
		}
		return documents;
	}

	/**
	 * <pre>
	 * 결정 카드의 [해당 없음]이 항목의 대상(행동 ID 등)이 어디서 나왔는지 읽을 원본 파일 이름입니다(작업 폴더 기준, decision-basis-file).
	 * 원본의 decision-basis-list 목록에서 id가 같은 항목의 basis를 읽습니다. 비우면 근거를 읽지 않고, 화면은 바로 빼지 않게 안내합니다.
	 * </pre>
	 */
	public String decisionBasisFile() {
		return this.get("decision-basis-file", "");
	}

	/** 근거를 읽을 원본 안의 목록 이름(decision-basis-list) */
	public String decisionBasisList() {
		return this.get("decision-basis-list", "");
	}

	/** 설계자가 [해당 없음]으로 바로 뺄 수 있는 근거 값(decision-removable-basis, 쉼표로 여럿). 그 밖의 근거는 요청한 쪽의 확인이 먼저입니다 */
	public List<String> decisionRemovableBasis() {
		return this.list("decision-removable-basis", "");
	}

	/** [점검 요청]에서 분석 문서를 쓰는 사람의 눈으로 확인하는 Agent */
	public String planCheckAgent() {
		return this.get("plan-check-agent", "sm-plan-check-agent");
	}

	/** 그 확인에서 볼 문서의 파일 이름들(plan-check-document-{단계}). 비운 단계나 문서가 아직 없을 때는 도우미가 점검합니다 */
	public List<String> planCheckDocuments(String stage) {
		return this.list("plan-check-document-" + stage, "");
	}

	/** 그 확인에서 볼 지금 코드를 모아 둔 문서(plan-check-sources-{단계}). 비우거나 문서가 없으면 볼 문서에 적힌 파일을 읽습니다 */
	public String planCheckSources(String stage) {
		return this.get("plan-check-sources-" + stage, "");
	}

	/** 볼 문서대로 하나씩 해 볼 예시가 적힌 문서(plan-check-examples-{단계}). 비우면 요청서와 견줍니다 */
	public String planCheckExamples(String stage) {
		return this.get("plan-check-examples-" + stage, "");
	}

	/** 점검이 찾은 것을 고치는 결정(plan-check-decision-{단계}). 비우면 요구부터 고치는 결정입니다 */
	public String planCheckDecision(String stage) {
		return this.get("plan-check-decision-" + stage, "");
	}

	/**
	 * <pre>
	 * 결정 카드의 '고칠 것이 있음' 묶음에 쓰는 안내입니다. 모양: {chain: [문서…], ends: {승인 step id: 문서}, decisions: {결정: {start, title, how}}}
	 * chain은 만드는 순서(fix-chain), ends는 그 승인까지 만들어진 마지막 문서(fix-end-{단계}),
	 * decisions는 어느 문서부터 고치는 결정인지(fix-decisions, "결정=문서=제목"을 ;로 여럿)입니다.
	 * </pre>
	 */
	public Map<String, Object> fixGuide() {
		Map<String, String> ends = new LinkedHashMap<String, String>();
		for (Map.Entry<String, String> stage : this.assistStages().entrySet()) {
			String end = this.get("fix-end-" + stage.getValue(), "").trim();
			if (!end.isEmpty()) {
				ends.put(stage.getKey(), end);
			}
		}
		Map<String, Map<String, String>> decisions = new LinkedHashMap<String, Map<String, String>>();
		for (String entry : this.get("fix-decisions", "").split(";")) {
			String[] parts = entry.split("=", 4);
			if (parts.length < 3) {
				continue;
			}
			Map<String, String> one = new LinkedHashMap<String, String>();
			one.put("start", parts[1].trim());
			one.put("title", parts[2].trim());
			one.put("how", parts.length > 3 ? parts[3].trim() : "");
			decisions.put(parts[0].trim(), one);
		}
		Map<String, Object> guide = new LinkedHashMap<String, Object>();
		guide.put("chain", this.list("fix-chain", ""));
		guide.put("ends", ends);
		guide.put("decisions", decisions);
		return guide;
	}

	/**
	 * <pre>
	 * 담당자에게는 보이지 않고 관리자만 보낼 수 있는 결정입니다(admin-only-decisions, "step id: 결정"을 쉼표로 여럿).
	 * 비용이 큰 결정을 현장마다 막을 때 씁니다. 적지 않으면 막는 결정이 없습니다.
	 * </pre>
	 */
	public Map<String, List<String>> adminOnlyDecisions() {
		Map<String, List<String>> decisions = new LinkedHashMap<String, List<String>>();
		for (String pair : this.list("admin-only-decisions", "")) {
			int colon = pair.indexOf(':');
			if (colon <= 0) {
				continue;
			}
			String stepId = pair.substring(0, colon).trim();
			if (!decisions.containsKey(stepId)) {
				decisions.put(stepId, new ArrayList<String>());
			}
			decisions.get(stepId).add(pair.substring(colon + 1).trim());
		}
		return decisions;
	}

	/** 이 승인 step의 이 결정이 관리자 전용인가. forEach 안의 step id는 꼬리표([..])를 떼고 봅니다 */
	public boolean adminOnly(String stepId, String decision) {
		List<String> decisions = stepId == null ? null : this.adminOnlyDecisions().get(stepId.replaceAll("\\[.*$", ""));
		return decisions != null && decisions.contains(decision);
	}

	/** 이 단계에서 도우미의 제안으로 바로 고칠 수 있는 문서의 파일 이름 */
	public List<String> assistEditable(String stage) {
		return this.list("assist-editable-" + stage, "");
	}

	/**
	 * <pre>
	 * 원본(JSON)에서 그려 내는 문서의 목록입니다(assist-originals).
	 * 도우미의 제안은 그린 문서가 아니라 원본을 고치고, renderStep이나 renderSteps(그 실행 정의의 TOOL step)를 돌려 문서를 다시 그립니다.
	 * lockedLists에 적은 원본 목록은 도우미의 제안으로 고치지 않습니다(다른 곳의 기록과 함께 움직이는 목록).
	 * </pre>
	 */
	public List<AssistOriginal> assistOriginals() {
		return Binder.get(this.environment).bind("dstone.ai.sm.assist-originals", Bindable.listOf(AssistOriginal.class))
			.orElse(Collections.<AssistOriginal>emptyList());
	}

	/**
	 * <pre>
	 * 문서에 번호로 보이는 목록 하나의 설정입니다. 항목은 안에서는 id로 가리키고 사람에게는 번호로 보입니다.
	 * </pre>
	 *
	 * @param list   원본의 목록 이름
	 * @param field  번호를 담은 칸
	 * @param ref    다른 항목의 id를 적는 칸. 가리키는 항목이 있으면 빼지 못합니다. 없으면 비웁니다
	 * @param hidden 화면에 보이지 않을 칸(번호를 옮겨 적은 칸 등)
	 */
	public record ItemNumber(String list, String field, String ref, List<String> hidden) {
	}

	/**
	 * @param document   사람이 보는 문서의 파일 이름
	 * @param source     그 문서의 원본 JSON 파일 이름(작업 폴더)
	 * @param renderStep  원본에서 문서를 그리는 TOOL step id (하나일 때)
	 * @param renderSteps 원본 하나에서 문서를 여럿 그릴 때의 TOOL step id 목록. 적으면 renderStep 대신 씁니다
	 * @param lockedLists 도우미가 고칠 수 없는 원본의 목록 이름
	 * @param itemNumbers 문서에 번호로 보이는 목록. 화면에는 항목 id 대신 그 번호를 보입니다
	 */
	public record AssistOriginal(String document, String source, String renderStep, List<String> renderSteps, List<String> lockedLists,
		List<ItemNumber> itemNumbers) {

		/** list가 번호로 보이는 목록이면 그 설정, 아니면 null */
		public ItemNumber numberOf(String list) {
			if (this.itemNumbers != null && list != null) {
				for (ItemNumber number : this.itemNumbers) {
					if (number.list().equals(list.trim())) {
						return number;
					}
				}
			}
			return null;
		}

		/** 도우미가 고칠 수 없는 목록인가 */
		public boolean locked(String list) {
			return this.lockedLists != null && list != null && this.lockedLists.contains(list.trim());
		}

		/** 문서를 그릴 때 돌릴 step들 */
		public List<String> steps() {
			if (this.renderSteps != null && !this.renderSteps.isEmpty()) {
				return this.renderSteps;
			}
			return this.renderStep == null ? Collections.<String>emptyList() : Collections.singletonList(this.renderStep);
		}
	}

	/**
	 * <pre>
	 * 승인 화면의 경고 가운데 앞 단계를 다시 돌리면 풀리는 것입니다(rerun-notices).
	 * 화면이 그 경고 아래에 [button]을 보이고, 누르면 step으로 되감습니다. 적지 않으면 경고만 보입니다.
	 * </pre>
	 */
	public List<RerunNotice> rerunNotices() {
		return Binder.get(this.environment).bind("dstone.ai.sm.rerun-notices", Bindable.listOf(RerunNotice.class))
			.orElse(Collections.<RerunNotice>emptyList());
	}

	/**
	 * @param state  경고에 적힌 사유가 든 state 이름
	 * @param step   다시 시작할 step id
	 * @param button 단추 이름
	 * @param guide  누르기 전에 알릴 말
	 */
	public record RerunNotice(String state, String step, String button, String guide) {
	}

	/** 이 단계에서 도우미에게 파일 목록을 알려 줄 작업 폴더 아래의 폴더 이름 */
	public List<String> assistFolders(String stage) {
		return this.list("assist-folders-" + stage, "");
	}

	/** 이 단계에서 도우미에게 함께 넘기는 실행 결과의 state 이름 */
	public List<String> assistState(String stage) {
		return this.list("assist-state-" + stage, "");
	}

	/** 이 단계의 [점검 요청]에서 코드를 따라가 볼 때 쓰는 step(앞은 입력을 모으는 TOOL, 마지막은 AGENT). 비면 코드 점검을 하지 않습니다 */
	public List<String> codeCheckSteps(String stage) {
		return this.list("code-check-steps-" + stage, "");
	}

	/** 코드 점검이 찾은 것을 고치는 결정. 이 결정이 없는 승인에서는 코드 점검을 하지 않습니다 */
	public String codeCheckDecision(String stage) {
		return this.get("code-check-decision-" + stage, "");
	}

	private List<String> list(String key, String fallback) {
		List<String> values = new ArrayList<String>();
		for (String value : this.get(key, fallback).split(",")) {
			if (!value.trim().isEmpty()) {
				values.add(value.trim());
			}
		}
		return values;
	}

	private String get(String key, String fallback) {
		String value = this.environment.getProperty("dstone.ai.sm." + key);
		return StringUtil.isEmpty(value) ? fallback : value.trim();
	}

}
