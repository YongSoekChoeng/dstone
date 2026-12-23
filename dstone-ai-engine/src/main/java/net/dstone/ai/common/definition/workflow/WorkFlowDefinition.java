package net.dstone.ai.common.definition.workflow;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonProperty;

import net.dstone.ai.common.definition.SchemaDefinition;
import net.dstone.ai.common.definition.workflow.step.StepDefinition;
import net.dstone.ai.common.definition.workflow.step.StepLimit;
import net.dstone.ai.common.definition.workflow.step.ToolStepDefinition;

/**
 * <pre>
 * Workflow 하나 전체를 표현하는 클래스입니다. conf/definitions/workflows/**.yml 파일 하나하나가 이 클래스의
 * 값으로 채워지며, 이 작업은 net.dstone.ai.common.loader.YamlDefinitionLoader 가 담당합니다.
 * 사용자가 API로 어떤 Workflow를 실행해 달라고 요청하면, api.controller.WorkFlowController가 그
 * Workflow의 id로 이 정의를 찾아서 실제로 실행을 담당하는 runtime.workflow.WorkFlowExecutor에게 넘겨줍니다.
 *
 * ## 파일 모양
 *   id: sm-workflow
 *   version: 1.0.0
 *   description: 요구사항 분석부터 구현까지의 AI 개발 Workflow
 *   input: string, 작업 폴더 경로                  # 실행 요청의 input 모양(비워두면 글자 하나)
 *   settings:
 *     checkpoint: true
 *     maxIterations: 20
 *     onError: STOP
 *   state:                                       # step이 저장하는 이름 전부(이름: 설명)
 *     request: 요청서 내용
 *     analysis: 분석 결과
 *   files:                                       # (옵셔널) step이 read:로 새로 읽는 문서 묶음(이름: readFiles의 paths)
 *     docs:
 *       - { path: "${input}/design.md", name: design, maxChars: 100000, required: true }
 *   return: ${state.analysis}                    # (옵셔널) 최종 결과. 비워두면 state 전체
 *   steps:
 *     - id: step01
 *       ...
 *
 * ## 입력(input)
 * 실행 요청의 input에 담아야 하는 값의 모양입니다(common.definition.SchemaDefinition, 짧은 타입 표기 Picoschema).
 * 요청이 이 모양이 아니면 실행하기 전에 바로 거절합니다(HTTP 400). 비워두면 string입니다. step은 ${input}(또는 object면
 * ${input.필드})으로 이 값을 꺼내 씁니다.
 *
 * ## 상태(state)
 * step들이 save로 저장한 값이 모이는 곳입니다. 여기에 이 Workflow가 쓰는 이름을 전부 적습니다(이름: 설명).
 * 값의 모양은 적지 않습니다. 그 이름에 저장하는 step이 부르는 Agent의 output(또는 엔진이 정한 결과 모양)이 곧 그 모양이라,
 * 엔진이 거기서 알아냅니다. 선언하지 않은 이름에 저장하거나, 선언했는데 아무 step도 저장하지 않으면 엔진이 켜지지 않습니다.
 *
 * ## 설정(settings)
 * - maxIterations: 이 Workflow가 전체적으로 몇 번까지 step을 실행할 수 있는가를 정하는 상한선입니다.
 *   onFailure나 routes로 앞의 step으로 되돌아가는 루프가 끝없이 반복되지 않도록 막아줍니다.
 *   비워두면 Constants.WorkFlow.DEFAULT_MAX_ITERATIONS가 쓰입니다.
 * - checkpoint: step 하나가 끝날 때마다 실행 상태를 DB에 저장할지입니다. 엔진은 항상 저장하므로 true만 적을 수 있습니다.
 * - onError: step 실행기가 예외(외부 연결 실패 같은 시스템 오류)를 던졌을 때의 동작입니다. STOP(그 자리에서 실패로 끝냄)만 적을 수 있습니다.
 * - startTime: {save, format} 실행을 시작한 시각을 format(예: yyyyMMdd-HHmm)으로 적어 state.save에 둡니다.
 *   작업 폴더 이름처럼 실행마다 정해지는 값을 시각만 구하는 TOOL step 없이 쓰려는 것입니다. 첫 step 전에 한 번만 넣고,
 *   이미 값이 있으면(재개, 되감기) 바꾸지 않습니다. 이 이름은 어느 step에서나 읽을 수 있습니다.
 *
 * ## 문서 묶음(files)
 * 여러 Agent step이 같은 문서들을 읽어야 하고, 그 문서가 중간에 고쳐질 수 있을 때 씁니다. step에 read: [docs]를 적으면 엔진이 그 step 직전에
 * 범용 Tool readFiles로 묶음을 새로 읽어 같은 이름의 state(${state.docs.design})에 둡니다(read에는 묶음 이름 하나를 적습니다). 읽기만 하는 TOOL step을 흐름마다 따로 두지 않으려는 것입니다.
 * 묶음 이름은 state:에도 선언합니다. 읽기에 실패하면(필수 파일이 없거나 상한을 넘음) 그 step이 실패한 것으로 보고 onFailure로 갑니다.
 * 실행 이력과 step 기록에는 "step id.read"로 남습니다.
 *
 * ## 최종 결과(return)
 * Workflow가 성공으로 끝났을 때 돌려줄 값입니다. step의 with와 같은 표현식이고, 맵/리스트로 여러 값을 모아도 됩니다.
 * 값 전체가 표현식 하나면 읽어 온 값을 타입 그대로(객체, 리스트 등) 돌려줍니다. 비워두면 state 전체를 돌려줍니다.
 *
 * allowedCallers를 비워두면 누구나 이 Workflow를 실행할 수 있습니다. 값을 채워두면 그 목록에 있는
 * caller(ApiKeyAuthFilter가 요청에서 알아낸 호출 주체)만 실행할 수 있습니다.
 * </pre>
 *
 * @param id             (필수)Workflow를 가리키는 이름입니다.
 * @param version        (필수)이 Workflow 정의의 버전입니다(예: 1.0.0). 실행 기록에 함께 남습니다.
 * @param description    (옵셔널)Workflow가 무엇을 하는지 사람이 읽기 위한 설명입니다(예: 화면의 안내 문구로 쓰입니다).
 * @param allowedCallers (옵셔널)Workflow를 실행할 수 있도록 허락된 caller(호출 주체, tenant) 목록입니다.
 * @param input          (옵셔널)실행 요청의 input 모양입니다. 비워두면 string입니다.
 * @param settings       (옵셔널)실행 설정입니다.
 * @param state          (필수)step이 저장하는 state 이름 → 설명입니다(저장하는 step이 없는 Workflow면 비워둡니다).
 * @param files          (옵셔널)step이 read:로 새로 읽는 문서 묶음입니다(이름 → readFiles Tool의 paths 목록).
 * @param returnValue    (옵셔널)Workflow가 성공했을 때 돌려줄 최종 결과입니다. YAML 키는 return입니다. 비워두면 state 전체입니다.
 * @param steps          (필수)Workflow가 실행할 step들의 목록입니다. 각 항목은 type 값에 따라
 *                       common.definition.workflow.step 패키지의 record 하나로 읽힙니다.
 */
public record WorkFlowDefinition(
	String id
	, String version
	, String description
	, List<String> allowedCallers
	, SchemaDefinition input
	, Settings settings
	, Map<String, String> state
	, Map<String, List<Object>> files
	, @JsonProperty("return") Object returnValue
	, List<StepDefinition> steps
	) {

	/**
	 * workflow.settings 입니다.
	 *
	 * @param checkpoint    step마다 실행 상태를 저장할지입니다. 엔진은 항상 저장하므로 true만 적을 수 있습니다.
	 * @param maxIterations Workflow가 전체적으로 실행할 수 있는 step의 최대 횟수입니다.
	 * @param onError       시스템 오류가 났을 때의 동작입니다. STOP만 적을 수 있습니다.
	 * @param startTime     실행을 시작한 시각을 state에 넣을지입니다(save: state 이름, format: 날짜 모양).
	 * @param background    본 흐름과 함께 뒤에서 돌릴 step 묶음들입니다(Background).
	 */
	public record Settings(Boolean checkpoint, Integer maxIterations, String onError, StartTime startTime, List<Background> background) {
	}

	/**
	 * <pre>
	 * workflow.settings.background의 한 항목입니다. 본 흐름이 steps의 첫 step에 닿으면 묶음을 따로 돌리기 시작하고,
	 * 본 흐름은 묶음이 끝나면 가려던 step으로 바로 갑니다. 묶음의 결과는 waitBefore의 step 직전에 기다렸다가 state에 넣습니다.
	 * </pre>
	 *
	 * @param steps      잇달아 있는 step id들(순서대로)
	 * @param waitBefore 이 step들을 시작하기 전에 묶음이 끝나기를 기다립니다
	 */
	public record Background(List<String> steps, List<String> waitBefore) {
	}

	/** 뒤에서 돌릴 step 묶음들입니다. 적지 않았으면 빈 목록입니다. */
	public List<Background> backgrounds() {
		return this.settings == null || this.settings.background() == null ? List.of() : this.settings.background();
	}

	/**
	 * workflow.settings.startTime 입니다.
	 *
	 * @param save   시각을 저장할 state 이름(state:에 선언)
	 * @param format java.time.format.DateTimeFormatter 모양(예: yyyyMMdd-HHmm)
	 */
	public record StartTime(String save, String format) {
	}

	/** 시작 시각을 넣을 state 이름입니다. 적지 않았으면 null입니다. */
	public String startTimeState() {
		return this.settings == null || this.settings.startTime() == null ? null : this.settings.startTime().save();
	}

	/**
	 * 실행 요청의 input 모양(JSON Schema)입니다. input을 비워뒀으면 {type: string}입니다.
	 */
	public Map<String, Object> inputSchema() {
		return (this.input == null ? SchemaDefinition.string() : this.input).schema();
	}

	/**
	 * state에 선언한 이름 → 설명입니다. 비워뒀으면 빈 맵입니다.
	 */
	public Map<String, String> stateNames() {
		return this.state == null ? Map.of() : this.state;
	}

	/**
	 * Workflow가 전체적으로 실행할 수 있는 step의 최대 횟수입니다. 적지 않았으면 null입니다.
	 */
	public Integer maxIterations() {
		return this.settings == null ? null : this.settings.maxIterations();
	}


	/**
	 * <pre>
	 * 흐름이 stepId로 갔을 때 그 일을 처음 받을 수 있는 step들을 돌려줍니다.
	 * TOOL step은 문서를 읽는 것 같은 준비 단계라서 건너뜁니다. 이때 성공 길(next, 없으면 목록상 다음 step,
	 * routes를 적었으면 routes의 갈 곳 모두)과 실패 길(onFailure)을 둘 다 따라갑니다. "파일이 있으면 고치고, 없으면 새로 쓴다"처럼 TOOL step이 길을 가르기도 하고,
	 * 어느 길로 가든 사람의 결정(arrival)은 그대로 전해지기 때문입니다.
	 *
	 * 성공 길에서 찾은 step이 앞에 옵니다. END, FAIL이거나 찾지 못하면(없는 id, TOOL끼리 도는 고리) 빈 목록입니다.
	 *
	 * 승인 화면이 "이 결정을 고르면 누가 받는가"를 보여 줄 때와, 되감을 때 그 step으로 오게 했던 결정을 되살릴 때 씁니다.
	 * </pre>
	 *
	 * @param stepId 흐름이 가는 곳(step id, END, FAIL)
	 */
	public List<StepDefinition> receiversOf(String stepId) {
		List<StepDefinition> receivers = new ArrayList<>();
		this.collectReceivers(stepId, new HashSet<String>(), receivers);
		return receivers;
	}

	/**
	 * stepId부터 TOOL step을 건너뛰며 일을 받을 step을 모읍니다.
	 *
	 * @param stepId    지금 볼 곳
	 * @param visited   이미 본 step id(고리에서 멈추려고)
	 * @param receivers 찾은 step을 담을 목록
	 */
	private void collectReceivers(String stepId, Set<String> visited, List<StepDefinition> receivers) {
		int index = this.indexOf(stepId);
		if (index < 0 || !visited.add(stepId)) {
			return;
		}
		StepDefinition step = this.steps.get(index);
		// 횟수 한도를 넘으면 이 step 대신 limit.over가 일을 받으므로 그쪽도 따라갑니다.
		StepLimit limit = StepDefinition.limitOf(step);
		if (limit != null) {
			this.collectReceivers(limit.over(), visited, receivers);
		}
		if (!(step instanceof ToolStepDefinition)) {
			receivers.add(step);
			return;
		}
		// 고친 뒤 다른 step에서 다시 검사하는 fix면 그쪽도 따라갑니다.
		if (((ToolStepDefinition) step).fix() != null && ((ToolStepDefinition) step).fix().recheck() != null) {
			this.collectReceivers(((ToolStepDefinition) step).fix().recheck(), visited, receivers);
		}
		// routes를 적은 TOOL step은 Tool이 돌려준 값에 따라 어느 쪽으로든 갈 수 있으므로 모두 따라갑니다.
		Map<String, String> routes = StepDefinition.routesOf(step);
		if (routes != null) {
			for (String target : routes.values()) {
				this.collectReceivers(target, visited, receivers);
			}
		} else {
			String next = StepDefinition.nextOf(step);
			if (next == null && index + 1 < this.steps.size()) {
				next = this.steps.get(index + 1).id();
			}
			this.collectReceivers(next, visited, receivers);
		}
		this.collectReceivers(step.onFailure(), visited, receivers);
	}

	/** 문서 묶음을 읽을 때 부르는 범용 Tool입니다. */
	public static final String READ_TOOL = "readFiles";

	/** 실행 이력과 step 기록에서 문서 묶음 읽기를 가리키는 id의 끝말입니다(step17.read). */
	public static final String READ_ID_SUFFIX = ".read";

	/** files:에 적은 묶음 이름 → paths입니다. 비워뒀으면 빈 맵입니다. */
	public Map<String, List<Object>> fileSets() {
		return this.files == null ? Map.of() : this.files;
	}

	/**
	 * <pre>
	 * step의 read:를 TOOL step 모양으로 돌려줍니다. 엔진은 이것을 보통 TOOL step처럼 실행하고(readFiles 호출, step 기록),
	 * 결과는 묶음 이름의 state에 저장합니다. id는 "step id.read"입니다.
	 * </pre>
	 *
	 * @param stepId  read:를 적은 step의 id
	 * @param setName 읽을 묶음 이름(files:의 이름)
	 */
	public ToolStepDefinition readStep(String stepId, String setName) {
		Map<String, Object> input = new java.util.LinkedHashMap<String, Object>();
		input.put("paths", this.fileSets().get(setName));
		return new ToolStepDefinition(stepId + READ_ID_SUFFIX, setName + " 읽기", READ_TOOL, input, setName, null, null, null
			, null, null, null, null, null, null, null, null, null, null, null, null);
	}

	/**
	 * <pre>
	 * id로 step을 찾습니다. 실행 이력에 남는 "step id.fix"(TOOL step의 fix)와 "step id.read"(read:로 묶음 읽기)도 찾습니다.
	 * 재현 테스트처럼 이력의 줄에서 정의를 되찾을 때 씁니다. 없으면 null입니다.
	 * </pre>
	 *
	 * @param stepId 찾을 id
	 */
	public StepDefinition stepOf(String stepId) {
		if (stepId == null) {
			return null;
		}
		int index = this.indexOf(stepId);
		if (index >= 0) {
			return this.steps.get(index);
		}
		if (stepId.endsWith(net.dstone.ai.common.definition.workflow.step.StepFix.ID_SUFFIX)) {
			int parent = this.indexOf(stepId.substring(0, stepId.length() - net.dstone.ai.common.definition.workflow.step.StepFix.ID_SUFFIX.length()));
			if (parent >= 0 && this.steps.get(parent) instanceof ToolStepDefinition tool) {
				return tool.fixStep();
			}
		}
		if (stepId.endsWith(READ_ID_SUFFIX)) {
			int parent = this.indexOf(stepId.substring(0, stepId.length() - READ_ID_SUFFIX.length()));
			if (parent >= 0) {
				String set = StepDefinition.readOf(this.steps.get(parent));
				if (set != null) {
					return this.readStep(this.steps.get(parent).id(), set);
				}
			}
		}
		return null;
	}

	/** step id가 목록의 몇 번째인지 돌려줍니다. 없으면(END, FAIL, null 포함) -1입니다. */
	private int indexOf(String stepId) {
		if (stepId == null || this.steps == null) {
			return -1;
		}
		for (int i = 0; i < this.steps.size(); i++) {
			if (this.steps.get(i).id().equals(stepId)) {
				return i;
			}
		}
		return -1;
	}

}
