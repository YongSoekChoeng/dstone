package net.dstone.ai.common.advisors;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.runtime.metrics.GuardCounter;
import net.dstone.ai.runtime.agent.ReadHistory;
import net.dstone.ai.runtime.agent.RepeatCallGuardCallback;
import net.dstone.ai.runtime.agent.SkillTool;

/**
 * <pre>
 * 일을 마친 모델이 최종 답을 본문으로 쓰면서 "또 불러 봐야 달라질 것이 없는 Tool 호출"을 덧붙인 응답을, 그 자리에서 끝내 주는 Advisor입니다.
 *
 * 왜 필요한가:
 * Spring AI의 Tool 고리(ToolCallingAdvisor)는 응답에 Tool 호출이 하나라도 있으면(hasToolCalls) 끝난 이유나 본문을 보지 않고 Tool을 실행해
 * 한 번 더 돕니다. 그런데 qwen3.8-27b는 매 라운드를 "설명 문장 + Tool 호출"로 내는 버릇이 있어, 마무리 라운드에서도 최종 답을 본문에 쓰고
 * 쓸모없는 Tool 호출을 덧붙입니다. 본문은 버려지고, 같은 호출이 5번 되풀이되면 반복 호출 가드(RepeatCallGuardCallback)가 Agent 호출을 실패시켜
 * 이미 끝난 일이 통째로 버려졌습니다. 덧붙는 Tool은 부작용 없는 것이었습니다.
 *   2026-11-25 실행 d9f0bcc0: Skill(이미 받은 것) - sm-developer-agent 3번, sm-auto-fix-agent 1번
 *   2026-11-25 WSL 재현 실행: checkSources(같은 인자, 같은 결과) - sm-developer-agent
 *
 * "달라질 것이 없다"의 기준은 둘입니다.
 *   Skill   이미 이번 호출에서 본문을 건넨 Skill을 다시 부르는 것(ReadHistory). 실행해도 "이미 받았다"는 안내만 돌아옵니다
 *   그 밖의 Tool   바로 앞 호출과 Tool 이름과 인자가 같고, 그 호출이 같은 결과로 이미 2번 연달아 끝난 것(RepeatCallGuardCallback.Tracker)
 *                  그 사이에 다른 Tool이 실행되지 않았고(실행되면 장부가 처음부터 다시 셉니다) 결과가 두 번 같았으니, 또 불러도 같습니다.
 *                  기다리는 용도의 Tool(@RepeatableTool)은 장부에서 빠지므로 여기에 걸리지 않습니다.
 *   한도를 다 쓴 뒤   Tool 호출 횟수(maxToolCalls)를 다 쓴 뒤에 부르는, 횟수를 세는 Tool은 무엇이든(budget()). 실행되지 않고 거절 안내만 돌아옵니다
 *                  거절이 3번 쌓이면 ToolCallBudgetCallback이 Agent 호출을 실패시켜 처음부터 다시 하게 됩니다.
 *     2026-12-05 Windows 실행 8e39e104: sm-design-assist-agent가 한도(10번)를 조사에 다 쓰고, 완성된 답을 본문에 쓰며 Tool을 또 불렀습니다.
 *     두 번 시도 모두 같은 식으로 끝나 답을 버리고 첫 말이 실패했습니다. 받지 못한 Skill도 거절되므로 Skill 기준으로는 잡히지 않았습니다.
 *
 * 무엇을 하나:
 *   응답의 Tool 호출이 모두 위 기준에 든다 → 호출을 떼어 낸 응답을 돌려줍니다(그동안의 본문이 최종 답이 됩니다)
 *      Skill만 있을 때는 첫 재호출을 그대로 둡니다. "이미 받았다"는 안내를 보고 스스로 마무리할 기회를 한 번 주는 것입니다(연속 2번째에 끊음)
 *      같은 결과 되풀이나 한도를 다 쓴 뒤의 호출이 섞여 있으면 기다리지 않고 바로 끊습니다
 *   RunawayRetryAdvisor가 "JSON으로 다시" 안내를 붙여 부른 라운드 → 모아 둔 본문을 버리고 처음부터 셉니다
 *      2026-12-11 sm-verifier-agent: 다시 받은 답 대신 앞서 모아 둔 긴 글을 돌려줘 검증 결과가 통째로 버려졌습니다.
 *   그 밖의 응답 → 그대로 돌려주고 셈을 처음부터 다시 합니다
 * 호출을 뗀 응답이 돌아가면 hasToolCalls()가 false라 Tool 고리가 끝나고, 본문이 최종 답으로 AgentExecutor의 계약 검사
 * (output 모양, requiredTools, requiredWrites)를 그대로 거칩니다. 일을 안 하고 끝난 것을 가려내는 일은 그 검사가 합니다.
 * 본문은 연속된 라운드 가운데 가장 긴 것을 씁니다. 같은 말을 되풀이하며 점점 짧아지는 경향이 있어서, 마지막 것이 가장 부실합니다.
 * 구간 바로 앞 라운드가 "본문 + 아직 받지 않은 Skill 호출뿐"이었으면 그 본문도 후보에 넣습니다. 최종 답을 다 써 놓고 관례 Skill을 처음 불러 보는
 * 일이 있어서입니다. 그 뒤 라운드들은 짧게 줄여 다시 쓰므로, 이 본문을 빼면 자세한 답을 잃습니다.
 *   2026-12-05 WSL 실행: sm-design-assist-agent가 근거를 담은 답(2,749토큰)을 쓰며 Skill b2b-portal-screen을 처음 부르고,
 *   뒤 두 라운드에서 49자로 줄인 답만 남아 근거가 모두 사라졌습니다. 이 Agent는 답 자체가 결과물입니다.
 * 본문 없이 같은 호출만 한 라운드도 셈에 넣습니다. 본문은 그 앞뒤 라운드에서 나온 가장 긴 것을 씁니다.
 *   2026-12-05 Windows 실행 8e39e104: sm-design-assist-agent가 받은 Skill을 본문 없이 세 번, 본문과 함께 한 번, 다시 본문 없이 한 번 불렀습니다.
 *   본문 없는 라운드마다 셈이 처음으로 돌아가 한 번도 끊지 못했고, Tool 한도(10번)에 걸려 대안을 다 쓴 답을 버리고 처음부터 다시 했습니다(5분).
 * 끊을 때가 됐어도 지금까지 본문이 한 번도 없었으면 끝내지 않습니다(최종 답이 없는 것이라 반복 호출 가드에 맡깁니다).
 *
 * 어디서 도는가:
 * ToolCallingAdvisor보다 안쪽, AgentCallStatsAdvisor(-50)보다 바깥입니다. 그래서 회차 로그에는 모델이 실제로 낸 응답이 남습니다.
 * 설정 dstone.ai.agent.redundant-tool-end가 false면 붙이지 않습니다(AgentExecutor).
 * Spring 빈으로 만들지 않는 이유는 ReasoningStripAdvisor와 같습니다. Agent를 부를 때마다 새로 만듭니다.
 * </pre>
 */
public class RedundantToolCallAdvisor implements CallAdvisor {

	private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(RedundantToolCallAdvisor.class);

	private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

	/** Advisor 순서입니다(위 설명 참고). RunawayRetryAdvisor(-60)와 AgentCallStatsAdvisor(-50) 사이입니다. */
	public static final int ORDER = -55;

	/** Skill 재호출만 있을 때, 이 횟수째 연속에서 호출을 뗍니다. 1번째는 안내를 받을 기회로 그대로 둡니다. */
	static final int SKILL_END_AT = 2;

	/** 바로 앞 호출과 같은 호출이, 같은 결과로 이만큼 연달아 끝났으면 또 불러도 같다고 봅니다. */
	static final int SAME_RESULT_RUNS = 2;

	private final String agentId;
	private final ReadHistory readHistory;
	private final RepeatCallGuardCallback.Tracker tracker;

	/** Tool 호출 횟수 장부(ToolCallBudgetCallback과 같은 것), 한도, 횟수를 세는 Tool 이름. budget()을 부르지 않으면 한도는 보지 않습니다 */
	private AtomicInteger used;
	private int maxCalls;
	private Set<String> budgetedNames = Set.of();

	/** 지금까지 연달아 나온, "달라질 것이 없는 호출뿐인" 응답의 수 */
	private int streak;

	/** 그 응답들의 본문 가운데 가장 긴 것 */
	private String longestText = "";

	/** 호출을 끊을 때 세는 도구(없으면 세지 않습니다) */
	private GuardCounter counter;

	/**
	 * @param agentId     이 호출의 Agent id입니다(로그용).
	 * @param readHistory 이번 호출에서 받은 Skill을 적어 둔 장부입니다(SkillTool과 같은 것). 없으면 null(Skill은 따로 보지 않습니다)
	 * @param tracker     이번 호출에서 같은 호출이 같은 결과로 몇 번 이어졌는지 적어 둔 장부입니다(반복 호출 가드와 같은 것). 없으면 null
	 */
	public RedundantToolCallAdvisor(String agentId, ReadHistory readHistory, RepeatCallGuardCallback.Tracker tracker) {
		this.agentId = agentId;
		this.readHistory = readHistory;
		this.tracker = tracker;
	}

	/**
	 * <pre>
	 * Tool 호출 한도를 함께 보게 합니다. 한도를 다 쓴 뒤에 횟수를 세는 Tool을 부르면 실행되지 않으므로 "또 불러도 달라질 것이 없는 호출"로 봅니다.
	 * Sub Agent처럼 횟수를 세지 않는 Tool은 budgetedNames에 넣지 않습니다.
	 * </pre>
	 *
	 * @param used          지금까지 부른 횟수(ToolCallBudgetCallback들과 함께 쓰는 것)
	 * @param maxCalls      부를 수 있는 횟수
	 * @param budgetedNames 횟수를 세는 Tool 이름
	 * @return 자기 자신
	 */
	public RedundantToolCallAdvisor budget(AtomicInteger used, int maxCalls, Set<String> budgetedNames) {
		this.used = used;
		this.maxCalls = maxCalls;
		this.budgetedNames = budgetedNames == null ? Set.of() : budgetedNames;
		return this;
	}

	/**
	 * 막을 때마다 실행 지표에 센다고 알립니다(없으면 세지 않습니다).
	 *
	 * @param counter 세는 도구
	 * @return 자기 자신
	 */
	public RedundantToolCallAdvisor counter(GuardCounter counter) {
		this.counter = counter;
		return this;
	}

	/** Tool 호출 한도를 다 썼고 이 Tool이 횟수를 세는 Tool인가 */
	private boolean overBudget(String toolName) {
		return this.used != null && this.used.get() >= this.maxCalls && this.budgetedNames.contains(toolName);
	}

	@Override
	public String getName() {
		return this.getClass().getSimpleName();
	}

	@Override
	public int getOrder() {
		return ORDER;
	}

	@Override
	public ChatClientResponse adviseCall(ChatClientRequest chatClientRequest, CallAdvisorChain callAdvisorChain) {
		// "JSON으로 다시 답하라"는 안내를 붙인 라운드면, 그 전에 모아 둔 글은 이미 답이 아니라고 판정된 것이라 버립니다.
		if (askedForJsonAgain(chatClientRequest)) {
			this.streak = 0;
			this.longestText = "";
		}
		ChatClientResponse response = callAdvisorChain.nextCall(chatClientRequest);
		ChatResponse chatResponse = response == null ? null : response.chatResponse();
		Redundancy redundancy = this.redundancyOf(chatResponse);
		if (redundancy == null) {
			this.streak = 0;
			// Skill을 처음 부르며 쓴 본문은 뒤따르는 구간의 후보로 남겨 둡니다(위 설명). 그 밖의 응답이면 비웁니다.
			this.longestText = skillOnlyText(chatResponse);
			return response;
		}
		this.streak++;
		if (redundancy.text.length() > this.longestText.length()) {
			this.longestText = redundancy.text;
		}
		// 같은 결과가 이미 두 번 나온 호출이 섞여 있으면 기다릴 이유가 없어 바로 끊고, Skill 재호출뿐이면 안내를 한 번 보게 한 뒤 끊습니다.
		if (!redundancy.sameResultRepeat && this.streak < SKILL_END_AT) {
			return response;
		}
		// 아직 답으로 쓸 본문이 없으면 끊지 않습니다. 본문이 나오는 라운드에서 끊습니다.
		if (this.longestText.isEmpty()) {
			return response;
		}
		LOGGER.info("dstone-ai-engine agent: agent[" + this.agentId + "]가 또 불러도 달라질 것이 없는 Tool(" + redundancy.toolNames + ")만 본문과 함께 불러서, 부른 것을 떼고 본문("
			+ this.longestText.length() + "자)을 최종 답으로 삼았습니다(연속 " + this.streak + "번째).");
		GuardCounter.hit(this.counter);
		return response.mutate().chatResponse(withoutToolCalls(chatResponse, this.longestText)).build();
	}

	/** 요청의 마지막 메시지가 RunawayRetryAdvisor가 붙인 "JSON으로 다시" 안내인가 */
	private static boolean askedForJsonAgain(ChatClientRequest request) {
		if (request == null || request.prompt() == null || request.prompt().getInstructions().isEmpty()) {
			return false;
		}
		Message last = request.prompt().getInstructions().get(request.prompt().getInstructions().size() - 1);
		return last instanceof UserMessage && last.getText() != null && last.getText().startsWith(RunawayRetryAdvisor.PROSE_NOTE);
	}

	/** 응답이 "달라질 것이 없는 호출뿐이고 본문이 있는" 것인지 판정한 결과입니다. */
	static final class Redundancy {
		final String text;
		final String toolNames;
		/** 바로 끊을 호출(같은 결과가 이미 연달아 나온 호출, 한도를 다 쓴 뒤의 호출)이 하나라도 있는가(Skill 재호출만이면 false) */
		final boolean sameResultRepeat;

		Redundancy(String text, String toolNames, boolean sameResultRepeat) {
			this.text = text;
			this.toolNames = toolNames;
			this.sameResultRepeat = sameResultRepeat;
		}
	}

	/**
	 * <pre>
	 * 이 응답의 Tool 호출이 모두 "또 불러도 달라질 것이 없는 호출"이면 그 판정을, 아니면 null을 돌려줍니다. 본문이 없으면 판정의 본문은 빈 글자입니다.
	 * </pre>
	 *
	 * @param chatResponse 모델 응답
	 */
	Redundancy redundancyOf(ChatResponse chatResponse) {
		if (chatResponse == null || chatResponse.getResults() == null || chatResponse.getResults().size() != 1) {
			return null;
		}
		AssistantMessage output = chatResponse.getResult().getOutput();
		if (output == null || output.getToolCalls() == null || output.getToolCalls().isEmpty()) {
			return null;
		}
		boolean sameResultRepeat = false;
		StringBuilder names = new StringBuilder();
		for (AssistantMessage.ToolCall toolCall : output.getToolCalls()) {
			boolean skillAgain = this.readHistory != null && SkillTool.NAME.equals(toolCall.name())
				&& this.readHistory.hasSkill(skillNameOf(toolCall.arguments()));
			boolean sameAgain = this.tracker != null && this.tracker.identicalRuns(toolCall.name(), toolCall.arguments()) >= SAME_RESULT_RUNS;
			boolean refused = this.overBudget(toolCall.name());
			if (!skillAgain && !sameAgain && !refused) {
				return null;
			}
			// 같은 결과 되풀이와 한도 뒤의 호출은 또 불러도 소용이 없어 바로 끊습니다
			sameResultRepeat = sameResultRepeat || sameAgain || refused;
			names.append(names.length() == 0 ? "" : ", ").append(toolCall.name());
		}
		return new Redundancy(output.getText() == null ? "" : output.getText().strip(), names.toString(), sameResultRepeat);
	}

	/** 응답이 본문과 Skill 호출만으로 되어 있으면 그 본문, 아니면 빈 글자입니다. */
	static String skillOnlyText(ChatResponse chatResponse) {
		if (chatResponse == null || chatResponse.getResults() == null || chatResponse.getResults().size() != 1) {
			return "";
		}
		AssistantMessage output = chatResponse.getResult().getOutput();
		if (output == null || output.getText() == null || output.getText().isBlank() || output.getToolCalls() == null || output.getToolCalls().isEmpty()) {
			return "";
		}
		for (AssistantMessage.ToolCall toolCall : output.getToolCalls()) {
			if (!SkillTool.NAME.equals(toolCall.name())) {
				return "";
			}
		}
		return output.getText().strip();
	}

	/** Skill Tool 인자({"command": "이름"})에서 Skill 이름을 꺼냅니다. 읽지 못하면 null입니다. */
	static String skillNameOf(String arguments) {
		if (arguments == null || arguments.isBlank()) {
			return null;
		}
		try {
			JsonNode command = OBJECT_MAPPER.readTree(arguments).get("command");
			return command == null || command.isNull() ? null : command.asText().trim();
		} catch (Exception e) {
			return null;
		}
	}

	/** Tool 호출을 떼고 본문을 바꾼 사본을 만듭니다. 끝난 이유는 STOP으로 고칩니다. 토큰 수 같은 나머지 정보는 그대로입니다. */
	static ChatResponse withoutToolCalls(ChatResponse original, String text) {
		AssistantMessage message = original.getResult().getOutput();
		Map<String, Object> properties = message.getMetadata();
		AssistantMessage stripped = AssistantMessage.builder().content(text).properties(properties).media(message.getMedia()).build();
		List<Generation> generations = new ArrayList<Generation>();
		generations.add(new Generation(stripped, ChatGenerationMetadata.builder().finishReason("STOP").build()));
		return ChatResponse.builder().from(original).generations(generations).build();
	}

}
