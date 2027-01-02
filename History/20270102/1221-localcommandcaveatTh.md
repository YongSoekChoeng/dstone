# localcommandcaveatTh

> 생성일시: 2027-01-02 12:21

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/model</command-name>
            <command-message>model</command-message>
            <command-args></command-args>

---

## 질문

<local-command-stdout>Set model to `Sonnet 5.5` and saved as your default for new sessions</local-command-stdout>

---

## 질문

한가지 물어볼께 rust 나 blood 를 이용하려고 한다면 지금 spring ai 로 구현된 부분을 새 언어로 수정하게 되는 것인가?

---

## 답변

먼저 확인할 게 있습니다. "blood"가 Rust 기반 딥러닝 프레임워크인 **Burn**을 말씀하신 거라고 가정하고 답합니다. 다른 걸 말씀하신 거라면 알려 주세요.

## 결론: 새 언어로 다시 쓰는 게 아닙니다

Spring AI와 Rust/Burn은 서로 다른 층에 있어서, 대체 관계가 아닙니다.

| 층 | 하는 일 | 지금 쓰는 것 |
|---|---|---|
| 호출·조립 층 | 프롬프트 조립, Tool 호출, Advisor, MCP, 모델 호출 | Spring AI (`ChatClient`, `AgentExecutor`) |
| 모델 실행 층 | 모델 가중치를 실제로 돌려 토큰을 만들기 | Anthropic·OpenRouter 같은 외부 provider (Ollama는 knowledge 임베딩용) |

Rust나 Burn은 **두 번째 층**, 곧 모델을 직접 돌리는 쪽에 들어갑니다. Spring AI는 첫 번째 층이라 그대로 둡니다.

## 현실적인 방법

**방법 1: Rust 서버를 모델 서버로 붙이기 (권장)**
- Rust로 만든 추론 서버(예: mistral.rs, candle 기반 서버)를 OpenAI 호환 API로 띄웁니다.
- ai-engine은 Agent별 provider 설정에 그 주소를 하나 더 등록하면 됩니다. Spring AI의 OpenAI provider에 `base-url`만 바꿔 붙이는 방식이라 **Java 코드는 거의 안 바뀝니다.**
- 폐쇄망·자사 비용 POC라는 현재 방향과도 잘 맞습니다. 같은 방식으로 knowledge의 임베딩 모델도 붙일 수 있습니다.

**방법 2: 특정 Tool만 Rust로 만들기**
- 무거운 계산이나 파싱처럼 빠르기가 중요한 부분만 별도 프로세스나 라이브러리로 두고, Java에서는 범용 Tool 하나가 그걸 부르게 합니다.
- 이때도 "Workflow 전용 Tool 금지" 규칙은 그대로 지켜야 합니다.

**방법 3: 엔진 전체를 Rust로 다시 쓰기 (비추천)**
- 다시 만들어야 하는 것이 많습니다. Workflow 실행기, 정의 파일 검증, 일시정지·재개, MyBatis로 쌓은 실행 이력, Tool, MCP 연동, 콘솔 화면이 모두 해당합니다.
- Spring AI가 해 주던 부분(Advisor, Tool 호출 루프, provider 추상화)도 직접 만들어야 합니다.
- 얻는 것에 비해 비용이 너무 큽니다.

## 주의할 점

- Burn은 학습·추론용 프레임워크라서, 바로 쓸 수 있는 LLM 서버가 아닙니다. 쓰려는 모델(예: qwen 계열)을 지원하는지, 도구 호출 형식을 내보내는지 먼저 확인해야 합니다.
- 지금 ai-engine은 도구 호출이 되는 모델이 필요해서, 서버가 OpenAI 호환 `tools` 형식을 지원하는지가 가장 중요한 조건입니다.

어떤 목적으로 Rust를 쓰려고 하시는지 알려 주시면 더 좁혀서 말씀드리겠습니다. 모델을 직접 호스팅하려는 건지, 속도가 문제인 건지, 아니면 Java 의존을 줄이려는 건지에 따라 답이 달라집니다.
