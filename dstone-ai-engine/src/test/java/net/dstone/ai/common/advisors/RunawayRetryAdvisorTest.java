package net.dstone.ai.common.advisors;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.mockito.Mockito;

import net.dstone.ai.runtime.metrics.ExecutionMetrics;
import net.dstone.ai.runtime.metrics.GuardCounter;
import net.dstone.ai.runtime.tool.StepRef;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;

/**
 * <pre>
 * 출력 한도에 걸려 답도 Tool 호출도 없이 끝난 라운드를 한 번만 다시 부르는지 봅니다.
 * 응답 모양은 2026-11-22 실행 f2cf12b3의 실패 응답(finishReason=LENGTH, 본문 없음, 추론 글만 있음)을 본떴습니다.
 * </pre>
 */
public class RunawayRetryAdvisorTest {

	/** 받은 요청을 적어 두고, 준비한 응답을 차례로 돌려주는 가짜 체인입니다. */
	private static final class FakeChain implements CallAdvisorChain {
		final List<ChatClientRequest> requests = new ArrayList<ChatClientRequest>();
		final List<ChatResponse> answers;
		FakeChain(List<ChatResponse> answers) {
			this.answers = answers;
		}
		@Override
		public ChatClientResponse nextCall(ChatClientRequest request) {
			this.requests.add(request);
			ChatResponse answer = this.answers.get(this.requests.size() - 1);
			return ChatClientResponse.builder().chatResponse(answer).build();
		}
		@Override
		public List<CallAdvisor> getCallAdvisors() {
			return List.of();
		}
		@Override
		public CallAdvisorChain copy(CallAdvisor after) {
			return this;
		}
	}

	@Test
	void 버리고_다시_부른_라운드는_지표에_버림으로_센다() {
		ExecutionMetrics metrics = Mockito.mock(ExecutionMetrics.class);
		GuardCounter counter = new GuardCounter(metrics, new StepRef("e1", "step01"), "a");
		FakeChain chain = new FakeChain(List.of(runaway(), toolCall()));

		new RunawayRetryAdvisor("a").counter(counter).adviseCall(request(), chain);

		Mockito.verify(metrics).discarded(Mockito.eq(new StepRef("e1", "step01")), Mockito.eq("a"), Mockito.anyLong());
	}

	private static ChatResponse runaway() {
		AssistantMessage message = AssistantMessage.builder().content("")
			.properties(Map.of(ReasoningStripAdvisor.REASONING_CONTENT, "세션 설정이 빠져 있다. 이것이 원인이다. 세션 설정이 빠져 있다. 이것이 원인이다."))
			.build();
		return new ChatResponse(List.of(new Generation(message, ChatGenerationMetadata.builder().finishReason("LENGTH").build())));
	}

	private static ChatResponse toolCall() {
		AssistantMessage message = AssistantMessage.builder().content("")
			.toolCalls(List.of(new AssistantMessage.ToolCall("1", "function", "editFileTexts", "{}"))).build();
		return new ChatResponse(List.of(new Generation(message, ChatGenerationMetadata.builder().finishReason("TOOL_CALLS").build())));
	}

	private static ChatClientRequest request() {
		return ChatClientRequest.builder().prompt(new Prompt(List.<Message>of(new UserMessage("증상: 저장이 안 됨")))).build();
	}

	@Test
	void 객체를_달라고_했는데_글로만_끝나면_안내를_붙여_한_번_다시_부른다() {
		ChatClientRequest json = ChatClientRequest.builder().prompt(new Prompt(List.<Message>of(new UserMessage(
			"개발하십시오\n" + RunawayRetryAdvisor.JSON_HEADER + "\n{\"type\":\"object\",\"properties\":{}}")))).build();
		FakeChain chain = new FakeChain(List.of(prose("모든 작업이 완료되었습니다."), prose("{}")));
		ChatClientResponse response = new RunawayRetryAdvisor("a").adviseCall(json, chain);

		assertThat(chain.requests).hasSize(2);
		assertThat(response.chatResponse().getResult().getOutput().getText()).isEqualTo("{}");

		// JSON을 달라고 하지 않은 호출은 글이 정상입니다
		FakeChain text = new FakeChain(List.of(prose("답입니다")));
		new RunawayRetryAdvisor("a").adviseCall(request(), text);
		assertThat(text.requests).hasSize(1);
	}

	private static ChatResponse prose(String text) {
		AssistantMessage message = AssistantMessage.builder().content(text).build();
		return new ChatResponse(List.of(new Generation(message, ChatGenerationMetadata.builder().finishReason("STOP").build())));
	}

	@Test
	void 되풀이하다_한도에_걸린_라운드는_안내를_붙여_한_번_다시_부른다() {
		FakeChain chain = new FakeChain(List.of(runaway(), toolCall()));
		ChatClientResponse response = new RunawayRetryAdvisor("a").adviseCall(request(), chain);

		assertThat(chain.requests).hasSize(2);
		assertThat(response.chatResponse().getResult().getOutput().getToolCalls()).hasSize(1);
		List<Message> retried = chain.requests.get(1).prompt().getInstructions();
		assertThat(retried).hasSize(2);
		assertThat(retried.get(1).getText()).startsWith("[엔진 안내]").contains("세션 설정이 빠져 있다");
		// 받은 요청은 바꾸지 않는다(Tool 고리가 들고 있는 대화는 그대로)
		assertThat(chain.requests.get(0).prompt().getInstructions()).hasSize(1);
	}

	@Test
	void 다시_불러도_같으면_그대로_넘기고_호출당_세_번까지만_다시_부른다() {
		RunawayRetryAdvisor advisor = new RunawayRetryAdvisor("a");
		FakeChain chain = new FakeChain(List.of(runaway(), runaway(), runaway(), toolCall(), runaway(), toolCall(), runaway()));
		ChatClientResponse response = advisor.adviseCall(request(), chain);
		assertThat(chain.requests).hasSize(2);
		assertThat(RunawayRetryAdvisor.isRunaway(response.chatResponse())).isTrue();

		// 다음 라운드가 맴돌면 그 라운드도 한 번 다시 부른다. 세 번을 쓴 뒤에는 부르지 않는다
		advisor.adviseCall(request(), chain);
		assertThat(chain.requests).hasSize(4);
		advisor.adviseCall(request(), chain);
		assertThat(chain.requests).hasSize(6);
		advisor.adviseCall(request(), chain);
		assertThat(chain.requests).hasSize(7);
	}

	@Test
	void 정상_답과_Tool_호출과_답이_있는_LENGTH는_건드리지_않는다() {
		FakeChain chain = new FakeChain(List.of(toolCall()));
		new RunawayRetryAdvisor("a").adviseCall(request(), chain);
		assertThat(chain.requests).hasSize(1);

		AssistantMessage cut = AssistantMessage.builder().content("{\"causes\": [\"…").build();
		assertThat(RunawayRetryAdvisor.isRunaway(new ChatResponse(List.of(new Generation(cut, ChatGenerationMetadata.builder().finishReason("LENGTH").build())))))
			.isFalse();
		assertThat(RunawayRetryAdvisor.isRunaway(null)).isFalse();
	}

	private static ChatResponse cutToolCall() {
		AssistantMessage message = AssistantMessage.builder().content("")
			.toolCalls(List.of(new AssistantMessage.ToolCall("1", "function", "writeFile", "{\"text\": \"앞부분만"))).build();
		return new ChatResponse(List.of(new Generation(message, ChatGenerationMetadata.builder().finishReason("LENGTH").build())));
	}

	@Test
	void 인자를_쓰다_잘린_Tool_호출은_버리고_나눠서_부르라고_다시_부른다() {
		FakeChain chain = new FakeChain(List.of(cutToolCall(), toolCall()));
		ChatClientResponse response = new RunawayRetryAdvisor("a").adviseCall(request(), chain);
		assertThat(chain.requests).hasSize(2);
		assertThat(chain.requests.get(1).prompt().getInstructions().get(1).getText()).isEqualTo(RunawayRetryAdvisor.CUT_CALL_NOTE);
		assertThat(response.chatResponse().getResult().getOutput().getToolCalls().get(0).name()).isEqualTo("editFileTexts");
	}

	@Test
	void Tool_인자가_거듭_잘리면_실행하지_않고_출력_한도로_끝낸다() {
		FakeChain chain = new FakeChain(List.of(cutToolCall(), cutToolCall(), cutToolCall()));
		ChatClientResponse response = new RunawayRetryAdvisor("a").adviseCall(request(), chain);
		assertThat(chain.requests).hasSize(3);
		assertThat(response.chatResponse().getResult().getOutput().hasToolCalls()).isFalse();
		assertThat(RunawayRetryAdvisor.isLength(response.chatResponse())).isTrue();
	}

	private static ChatClientRequest requestWithOptions() {
		return ChatClientRequest.builder().prompt(new Prompt(List.<Message>of(new UserMessage("판정해 주세요")), ChatOptions.builder().model("m").build())).build();
	}

	private static ChatResponse answer(String text) {
		return new ChatResponse(List.of(new Generation(AssistantMessage.builder().content(text).build(),
			ChatGenerationMetadata.builder().finishReason("STOP").build())));
	}

	private static Integer maxTokensOf(ChatClientRequest request) {
		return request.prompt().getOptions().getMaxTokens();
	}

	@Test
	void 작은_상한에서_정상으로_끝나면_그대로_쓴다() {
		FakeChain chain = new FakeChain(List.of(answer("{\"pass\": true}")));
		ChatClientResponse response = new RunawayRetryAdvisor("a", Integer.valueOf(30000)).adviseCall(requestWithOptions(), chain);
		assertThat(chain.requests).hasSize(1);
		assertThat(maxTokensOf(chain.requests.get(0))).isEqualTo(Integer.valueOf(30000));
		assertThat(response.chatResponse().getResult().getOutput().getText()).isEqualTo("{\"pass\": true}");
	}

	@Test
	void 작은_상한에서_생각이_끊기면_그_끝을_붙여_원래_상한으로_다시_부르고_다음_라운드는_다시_작은_상한이다() {
		RunawayRetryAdvisor advisor = new RunawayRetryAdvisor("a", Integer.valueOf(30000));
		FakeChain chain = new FakeChain(List.of(runaway(), toolCall(), answer("끝")));
		advisor.adviseCall(requestWithOptions(), chain);
		assertThat(chain.requests).hasSize(2);
		assertThat(maxTokensOf(chain.requests.get(0))).isEqualTo(Integer.valueOf(30000));
		// 원래 상한(받은 요청의 값, 여기서는 provider 설정을 뜻하는 null)으로, 끊긴 생각의 끝을 붙여 다시 보낸다.
		// 작은 상한에서는 깊은 추론과 맴돎을 가릴 수 없어 "생각은 짧게"를 붙이지 않는다
		assertThat(maxTokensOf(chain.requests.get(1))).isNull();
		assertThat(chain.requests.get(1).prompt().getInstructions().get(1).getText()).isEqualTo(RunawayRetryAdvisor.CONTINUE_NOTE + "\n끊긴 생각의 끝부분:\n"
			+ "세션 설정이 빠져 있다. 이것이 원인이다. 세션 설정이 빠져 있다. 이것이 원인이다.");
		// 짧게 정상으로 끝났으니 작은 상한이 모자란 것이 아니었다. 다음 라운드도 작은 상한부터 쓴다
		advisor.adviseCall(requestWithOptions(), chain);
		assertThat(maxTokensOf(chain.requests.get(2))).isEqualTo(Integer.valueOf(30000));
	}

	@Test
	void 원래_상한에서_작은_상한보다_긴_답이_나왔으면_뒤로는_원래_상한이다() {
		ChatResponse longAnswer = new ChatResponse(List.of(new Generation(AssistantMessage.builder().content("긴 답").build(),
			ChatGenerationMetadata.builder().finishReason("STOP").build())),
			ChatResponseMetadata.builder().usage(new DefaultUsage(Integer.valueOf(100), Integer.valueOf(41000))).build());
		RunawayRetryAdvisor advisor = new RunawayRetryAdvisor("a", Integer.valueOf(30000));
		FakeChain chain = new FakeChain(List.of(runaway(), longAnswer, answer("끝")));
		advisor.adviseCall(requestWithOptions(), chain);
		advisor.adviseCall(requestWithOptions(), chain);
		assertThat(chain.requests).hasSize(3);
		assertThat(maxTokensOf(chain.requests.get(2))).isNull();
	}

	@Test
	void 작은_상한에서도_원래_상한에서도_맴돌면_그때_안내를_붙여_한_번_더_부른다() {
		FakeChain chain = new FakeChain(List.of(runaway(), runaway(), toolCall()));
		ChatClientResponse response = new RunawayRetryAdvisor("a", Integer.valueOf(30000)).adviseCall(requestWithOptions(), chain);
		assertThat(chain.requests).hasSize(3);
		assertThat(maxTokensOf(chain.requests.get(1))).isNull();
		assertThat(chain.requests.get(1).prompt().getInstructions().get(1).getText()).isEqualTo(RunawayRetryAdvisor.CONTINUE_NOTE + "\n끊긴 생각의 끝부분:\n"
			+ "세션 설정이 빠져 있다. 이것이 원인이다. 세션 설정이 빠져 있다. 이것이 원인이다.");
		assertThat(maxTokensOf(chain.requests.get(2))).isNull();
		assertThat(chain.requests.get(2).prompt().getInstructions().get(1).getText()).startsWith("[엔진 안내]");
		assertThat(response.chatResponse().getResult().getOutput().getToolCalls()).hasSize(1);
	}

	@Test
	void 작은_상한에서_답을_쓰다_잘리면_잘린_답을_버리고_안내_없이_원래_상한으로_다시_부른다() {
		AssistantMessage cut = AssistantMessage.builder().content("{\"pass\": tr").build();
		ChatResponse truncated = new ChatResponse(List.of(new Generation(cut, ChatGenerationMetadata.builder().finishReason("LENGTH").build())));
		RunawayRetryAdvisor advisor = new RunawayRetryAdvisor("a", Integer.valueOf(30000));
		FakeChain chain = new FakeChain(List.of(truncated, answer("{\"pass\": true}"), runaway(), answer("끝")));
		ChatClientResponse response = advisor.adviseCall(requestWithOptions(), chain);
		assertThat(chain.requests).hasSize(2);
		assertThat(maxTokensOf(chain.requests.get(1))).isNull();
		assertThat(chain.requests.get(1).prompt().getInstructions()).hasSize(1);
		assertThat(response.chatResponse().getResult().getOutput().getText()).isEqualTo("{\"pass\": true}");
		// 잘린 것은 맴돈 것이 아니라서, 뒤 라운드에서 맴돌면 지금처럼 한 번 다시 불러 준다
		advisor.adviseCall(requestWithOptions(), chain);
		assertThat(chain.requests).hasSize(4);
		assertThat(chain.requests.get(3).prompt().getInstructions().get(1).getText()).startsWith("[엔진 안내]");
	}

	private static ChatResponse looping() {
		StringBuilder reasoning = new StringBuilder("The code table insert for status 40 is missing from the plan.\n");
		for (int i = 0; i < 100; i++) {
			reasoning.append("I am also checking whether the release action pays every accumulated month.\n");
		}
		AssistantMessage message = AssistantMessage.builder().content("")
			.properties(Map.of(ReasoningStripAdvisor.REASONING_CONTENT, reasoning.toString())).build();
		return new ChatResponse(List.of(new Generation(message, ChatGenerationMetadata.builder().finishReason("LENGTH").build())));
	}

	@Test
	void 작은_상한에서_같은_말을_되풀이했으면_바로_안내와_반복을_뺀_생각을_붙인다() {
		RunawayRetryAdvisor advisor = new RunawayRetryAdvisor("a", Integer.valueOf(30000));
		FakeChain chain = new FakeChain(List.of(looping(), toolCall(), runaway(), toolCall()));
		advisor.adviseCall(requestWithOptions(), chain);
		assertThat(chain.requests).hasSize(2);
		assertThat(maxTokensOf(chain.requests.get(1))).isEqualTo(Integer.valueOf(30000));
		String note = chain.requests.get(1).prompt().getInstructions().get(1).getText();
		assertThat(note).startsWith("[엔진 안내]").contains("The code table insert for status 40");
		assertThat(note.split("accumulated month", -1)).hasSize(2);
		// 뒤 라운드는 다시 작은 상한부터 쓴다. 반복이 보이지 않으면 끊긴 생각의 끝을 붙여 원래 상한으로 올린다
		advisor.adviseCall(requestWithOptions(), chain);
		assertThat(chain.requests).hasSize(4);
		assertThat(maxTokensOf(chain.requests.get(2))).isEqualTo(Integer.valueOf(30000));
		assertThat(maxTokensOf(chain.requests.get(3))).isNull();
		assertThat(chain.requests.get(3).prompt().getInstructions().get(1).getText()).isEqualTo(RunawayRetryAdvisor.CONTINUE_NOTE + "\n끊긴 생각의 끝부분:\n"
			+ "세션 설정이 빠져 있다. 이것이 원인이다. 세션 설정이 빠져 있다. 이것이 원인이다.");
	}

	private static ChatClientRequest requestWithEffort(String effort) {
		OpenAiChatOptions options = OpenAiChatOptions.builder().model("m").temperature(Double.valueOf(0.2)).reasoningEffort(effort).build();
		return ChatClientRequest.builder().prompt(new Prompt(List.<Message>of(new UserMessage("판정해 주세요")), options)).build();
	}

	private static Double temperatureOf(ChatClientRequest request) {
		return request.prompt().getOptions().getTemperature();
	}

	private static String effortOf(ChatClientRequest request) {
		return ((OpenAiChatOptions) request.prompt().getOptions()).getReasoningEffort();
	}

	@Test
	void 되풀이하면_추론_세기를_한_단계_낮춰_작은_상한_다음_원래_상한으로_한_번씩만_부른다() {
		RunawayRetryAdvisor advisor = new RunawayRetryAdvisor("a", Integer.valueOf(30000));
		FakeChain chain = new FakeChain(List.of(looping(), looping(), looping(), toolCall()));
		ChatClientResponse response = advisor.adviseCall(requestWithEffort("high"), chain);
		assertThat(chain.requests).hasSize(3);
		assertThat(RunawayRetryAdvisor.isRunaway(response.chatResponse())).isTrue();
		assertThat(effortOf(chain.requests.get(0))).isEqualTo("high");
		assertThat(effortOf(chain.requests.get(1))).isEqualTo("medium");
		assertThat(maxTokensOf(chain.requests.get(1))).isEqualTo(Integer.valueOf(30000));
		assertThat(effortOf(chain.requests.get(2))).isEqualTo("medium");
		assertThat(maxTokensOf(chain.requests.get(2))).isNotEqualTo(Integer.valueOf(30000));
		// 맴돈 라운드를 다시 부를 때 온도를 올린다
		assertThat(temperatureOf(chain.requests.get(0))).isEqualTo(Double.valueOf(0.2));
		assertThat(temperatureOf(chain.requests.get(1))).isEqualTo(Double.valueOf(1.0));
		// 다음 라운드는 원래 세기지만 온도는 올린 채로 둔다
		advisor.adviseCall(requestWithEffort("high"), chain);
		assertThat(temperatureOf(chain.requests.get(3))).isEqualTo(Double.valueOf(1.0));
		assertThat(effortOf(chain.requests.get(3))).isEqualTo("high");
	}

	@Test
	void 같은_호출에서_또_되풀이하면_추론을_끄고_다시_부른다() {
		RunawayRetryAdvisor advisor = new RunawayRetryAdvisor("a", Integer.valueOf(30000));
		FakeChain chain = new FakeChain(List.of(looping(), toolCall(), looping(), answer("끝")));
		advisor.adviseCall(requestWithEffort("medium"), chain);
		advisor.adviseCall(requestWithEffort("medium"), chain);
		assertThat(effortOf(chain.requests.get(1))).isEqualTo("low");
		assertThat(effortOf(chain.requests.get(2))).isEqualTo("medium");
		assertThat(effortOf(chain.requests.get(3))).isEqualTo("none");
		assertThat(chain.requests.get(3).prompt().getInstructions().get(1).getText()).contains("The code table insert for status 40");
	}

	@Test
	void 작은_상한이_없어도_되풀이하면_세기를_낮추고_반복이_아니면_그대로_둔다() {
		FakeChain loop = new FakeChain(List.of(looping(), toolCall()));
		new RunawayRetryAdvisor("a").adviseCall(requestWithEffort("medium"), loop);
		assertThat(effortOf(loop.requests.get(1))).isEqualTo("low");

		// 더 낮출 세기가 없어도 온도는 올린다
		FakeChain lowest = new FakeChain(List.of(looping(), toolCall()));
		new RunawayRetryAdvisor("a").adviseCall(requestWithEffort("low"), lowest);
		assertThat(effortOf(lowest.requests.get(1))).isEqualTo("low");
		assertThat(temperatureOf(lowest.requests.get(1))).isEqualTo(Double.valueOf(1.0));

		FakeChain deep = new FakeChain(List.of(runaway(), toolCall()));
		new RunawayRetryAdvisor("a").adviseCall(requestWithEffort("high"), deep);
		assertThat(effortOf(deep.requests.get(1))).isEqualTo("high");
		assertThat(temperatureOf(deep.requests.get(1))).isEqualTo(Double.valueOf(0.2));
	}

	@Test
	void 되풀이_판정은_충분히_긴_글에서_절반_이상이_같은_문장일_때만_참이다() {
		StringBuilder varied = new StringBuilder();
		for (int i = 0; i < 200; i++) {
			varied.append("Step ").append(i).append(": reading another mapper file and checking its where clause.\n");
		}
		assertThat(RunawayRetryAdvisor.isRepetitive(varied.toString())).isFalse();
		assertThat(RunawayRetryAdvisor.isRepetitive("The same short thought is written twice here, nothing more.\nThe same short thought is written twice here, nothing more.")).isFalse();
		assertThat(RunawayRetryAdvisor.isRepetitive("The same sentence is repeated again and again by the model. ".repeat(200))).isTrue();
	}

	@Test
	void 옵션이_없는_요청에는_작은_상한을_쓰지_않는다() {
		FakeChain chain = new FakeChain(List.of(answer("끝")));
		new RunawayRetryAdvisor("a", Integer.valueOf(30000)).adviseCall(request(), chain);
		assertThat(chain.requests.get(0).prompt().getOptions()).isNull();
	}

	private static ChatResponse silent() {
		AssistantMessage message = AssistantMessage.builder().content("")
			.properties(Map.of(ReasoningStripAdvisor.REASONING_CONTENT, "B-01은 PASS다. 이제 최종 답을 쓰자."))
			.build();
		return new ChatResponse(List.of(new Generation(message, ChatGenerationMetadata.builder().finishReason("STOP").build())));
	}

	@Test
	void 생각만_하고_빈_답으로_끝나면_생각의_끝을_붙여_다시_부르고_호출당_세_번까지다() {
		RunawayRetryAdvisor advisor = new RunawayRetryAdvisor("a");
		FakeChain chain = new FakeChain(List.of(silent(), answer("끝"), silent(), silent(), silent(), silent()));
		ChatClientResponse response = advisor.adviseCall(request(), chain);
		assertThat(chain.requests).hasSize(2);
		assertThat(response.chatResponse().getResult().getOutput().getText()).isEqualTo("끝");
		assertThat(chain.requests.get(1).prompt().getInstructions().get(1).getText()).startsWith("[엔진 안내]").contains("이제 최종 답을 쓰자");
		// 남은 두 번을 쓰고 나면 빈 답을 그대로 넘긴다
		ChatClientResponse last = advisor.adviseCall(request(), chain);
		assertThat(chain.requests).hasSize(5);
		assertThat(RunawayRetryAdvisor.isSilentStop(last.chatResponse())).isTrue();
	}

	@Test
	void 빈_답_라운드의_기록에는_끝난_까닭과_생각_속_Tool_호출_수가_남는다() {
		assertThat(RunawayRetryAdvisor.discardedLog("a", silent(), "STOP")).contains("finishReason=STOP").contains("Tool 호출 모양=0곳")
			.contains("이제 최종 답을 쓰자");
		assertThat(RunawayRetryAdvisor.toolCallMarks("저장하자.\n<tool_call>\n{\"name\": \"writeFile\", \"arguments\": {\"filePath\": \"a.md\"}}\n</tool_call>"))
			.isEqualTo(1);
		assertThat(RunawayRetryAdvisor.toolCallMarks("{\"name\":\"readFileLines\",\"arguments\":{}} {\"name\":\"readFileLines\", \"arguments\" : {}}")).isEqualTo(2);
	}

	@Test
	void 작은_상한에_걸린_뒤_빈_답이_와도_다시_부른다() {
		FakeChain chain = new FakeChain(List.of(runaway(), silent(), answer("끝")));
		ChatClientResponse response = new RunawayRetryAdvisor("a", Integer.valueOf(30000)).adviseCall(requestWithOptions(), chain);
		assertThat(chain.requests).hasSize(3);
		assertThat(response.chatResponse().getResult().getOutput().getText()).isEqualTo("끝");
	}

	@Test
	void 버린_라운드의_기록에는_추론_글의_앞과_끝이_남는다() {
		assertThat(RunawayRetryAdvisor.discardedLog("a", runaway())).contains("agent=a").contains("세션 설정이 빠져 있다. 이것이 원인이다.");

		String longText = "앞" + "가".repeat(RunawayRetryAdvisor.LOG_HEAD_CHARS + RunawayRetryAdvisor.LOG_TAIL_CHARS) + "끝";
		AssistantMessage message = AssistantMessage.builder().content("").properties(Map.of(ReasoningStripAdvisor.REASONING_CONTENT, longText)).build();
		String log = RunawayRetryAdvisor.discardedLog("a",
			new ChatResponse(List.of(new Generation(message, ChatGenerationMetadata.builder().finishReason("LENGTH").build()))));

		assertThat(log).contains("----- 앞부분 -----\n앞").contains("(가운데 2자 생략)").endsWith("가끝");
	}

	@Test
	void 빈_답_첫_재시도는_온도를_올리고_세기를_낮추며_두_번째는_추론을_끄고_다음_라운드도_온도를_올린다() {
		RunawayRetryAdvisor advisor = new RunawayRetryAdvisor("a");
		FakeChain chain = new FakeChain(List.of(silent(), silent(), answer("끝"), answer("다음")));
		advisor.adviseCall(requestWithEffort("high"), chain);
		assertThat(chain.requests).hasSize(3);
		assertThat(temperatureOf(chain.requests.get(0))).isEqualTo(Double.valueOf(0.2));
		assertThat(effortOf(chain.requests.get(0))).isEqualTo("high");
		assertThat(temperatureOf(chain.requests.get(1))).isEqualTo(Double.valueOf(1.0));
		assertThat(effortOf(chain.requests.get(1))).isEqualTo("medium");
		assertThat(temperatureOf(chain.requests.get(2))).isEqualTo(Double.valueOf(1.0));
		assertThat(effortOf(chain.requests.get(2))).isEqualTo("none");
		// 같은 호출의 다음 라운드: 온도는 1.0, 세기는 원래대로
		advisor.adviseCall(requestWithEffort("high"), chain);
		assertThat(temperatureOf(chain.requests.get(3))).isEqualTo(Double.valueOf(1.0));
		assertThat(effortOf(chain.requests.get(3))).isEqualTo("high");
	}

	@Test
	void 앞에서_맴돈_적이_있으면_첫_빈_답_재시도부터_추론을_끈다() {
		RunawayRetryAdvisor advisor = new RunawayRetryAdvisor("a");
		FakeChain chain = new FakeChain(List.of(looping(), toolCall(), silent(), answer("끝")));
		advisor.adviseCall(requestWithEffort("medium"), chain);
		advisor.adviseCall(requestWithEffort("medium"), chain);
		assertThat(effortOf(chain.requests.get(3))).isEqualTo("none");
		assertThat(temperatureOf(chain.requests.get(3))).isEqualTo(Double.valueOf(1.0));
	}

	@Test
	void 요청_기록은_메시지와_옵션을_담고_Tool_호출도_예외없이_직렬화한다() {
		List<Message> messages = new ArrayList<Message>();
		messages.add(new UserMessage("확인해 주세요"));
		messages.add(AssistantMessage.builder().content("")
			.toolCalls(List.of(new AssistantMessage.ToolCall("1", "function", "readFile", "{\"p\":1}"))).build());
		messages.add(org.springframework.ai.chat.messages.ToolResponseMessage.builder()
			.responses(List.of(new org.springframework.ai.chat.messages.ToolResponseMessage.ToolResponse("1", "readFile", "결과"))).build());
		OpenAiChatOptions options = OpenAiChatOptions.builder().model("m").temperature(Double.valueOf(0.2)).reasoningEffort("high").maxTokens(100).build();
		String json = RunawayRetryAdvisor.requestJson(ChatClientRequest.builder().prompt(new Prompt(messages, options)).build());
		assertThat(json).contains("확인해 주세요").contains("readFile").contains("결과").contains("\"reasoningEffort\"").contains("high").contains("0.2");
		assertThat(json).doesNotContain("Authorization");
		assertThat(RunawayRetryAdvisor.requestJson(null)).isNull();
		// 파일 쓰기(스프링 없음)는 예외 없이 지나간다
		new RunawayRetryAdvisor("a").adviseCall(requestWithEffort("high"), new FakeChain(List.of(silent(), answer("끝"))));
	}

	@Test
	void 글자_하나를_되풀이한_라운드도_맴돈_것으로_보고_안내에는_되풀이를_줄여_붙인다() {
		String thought = "The rule applies to one column only. " + "가".repeat(6000);
		assertThat(RunawayRetryAdvisor.isRepetitive(thought)).isTrue();
		assertThat(RunawayRetryAdvisor.distinctTail(thought)).contains("The rule applies to one column only.").contains("6000번 되풀이").hasSizeLessThan(200);
	}

}
