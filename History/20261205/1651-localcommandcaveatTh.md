# localcommandcaveatTh

> 생성일시: 2026-12-05 16:51

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/model</command-name>
            <command-message>model</command-message>
            <command-args></command-args>

---

## 질문

<local-command-stdout>Set model to `Opus 5.5` and saved as your default for new sessions</local-command-stdout>

---

## 질문

설계도우미에 대해서 지금 테스트 중인데... 말이 너무 어렵게 나오는 것 같아. 그리고 설계도우미는 화면이 뜰 때 자동적으로 동작하나?
아니면 [보내기]버튼을 클릭할 때만 동작하나?

---

## 답변

실제로 나온 도우미 답을 확인하려고 DB를 조회해 보겠습니다.

---

## 답변

## 1. 언제 동작하나요?

**화면을 열기 전에 이미 자동으로 동작합니다.** [보내기]를 눌러야만 움직이는 게 아닙니다. 도우미가 돌아가는 경우는 세 가지입니다.

| 시점 | 하는 일 | 코드 위치 |
|---|---|---|
| 실행이 영향도 분석 승인(step09)이나 설계 승인(step13)에서 멈출 때 | 문서를 먼저 훑어보고 첫 말(briefing)을 뒤에서 만듦 | `SmAssistTrigger.executionLeft()` → `SmAssistService.arrived()` (274줄) |
| 실행 화면을 열 때 | 지금 문서로 만든 첫 말이 없을 때만 만들기 시작함. 문서 내용과 단계로 지문을 만들고, 지문이 같으면 다시 부르지 않음 | `SmAssistService.view()` (133줄) |
| [보내기]를 누를 때 | 사람이 한 말에 답함(chat) | `SmAssistService.talk()` (152줄) |

[다시 확인] 버튼은 지문이 같아도 첫 말을 다시 만듭니다. 그래서 화면을 열었을 때 이미 첫 말이 와 있거나 "준비 중"으로 보였다면 정상입니다.

## 2. 말이 어렵게 나오는 이유

모델 탓이라기보다 프롬프트가 일부러 그렇게 시키고 있습니다. `dstone-ai-engine/conf/definitions/agents/sm/sm-design-assist-agent.md` 본문을 보면:

- `[역할]`: "상대는 시스템을 잘 아는 전산 담당자나 설계자"
- `[말투]`: "시스템 용어(파일, 메소드, 테이블)를 그대로 쓴다. **상대는 전문가다.**"
- `[mode] briefing`: "확인한 것 / 걸리는 점"으로 나누고 B-ID 연결, 문서와 시스템 대조 결과를 모두 말하라고 함

상대를 전문가로 두고 용어를 그대로 쓰라고 했으니 B-ID, 메소드명, 경로가 섞인 압축된 문장이 나오는 게 당연합니다. 실패를 분류하면 **프롬프트** 문제입니다.

## 고치는 방안 (같은 파일의 `[말투]` 절과 `[mode] briefing`)

- 결론을 한 문장으로 먼저 말한다. 예: "넘겨도 될 것 같습니다" / "두 군데를 먼저 보셔야 합니다"
- 걸리는 점은 **무엇이 문제이고 그래서 무엇을 하면 되는지**를 평범한 말로 적는다. B-ID·파일 경로·메소드명은 문장 끝 괄호나 evidence에만 둔다
- 한 항목은 한두 문장으로 쓰고, 줄임말이나 내부 용어(B-ID, 지문 같은 말)는 풀어서 말한다
- 확인해서 문제가 없는 항목은 "확인한 것"에 하나씩 늘어놓지 않고 한 줄로 묶는다

이렇게 바꾸면 버전을 1.0.1로 올리고 머리 주석에 변경 이유를 한 줄 적겠습니다.

진행하기 전에 하나만 여쭙겠습니다. 지금 화면에 나온 답 가운데 특히 어렵다고 느낀 문장을 한두 개 붙여 주실 수 있나요? 용어가 문제인지, 문장이 길고 빽빽한 게 문제인지, 양이 많은 게 문제인지에 따라 어디를 고칠지가 달라집니다. 저장된 답을 DB에서 직접 보려 했는데 dstone_ai DB 비밀번호가 없어 조회하지 못했습니다. 예시 없이 위 방안대로 바로 고쳐도 된다고 하시면 그렇게 하겠습니다.
