# localcommandcaveatTh

> 생성일시: 2026-12-12 17:16

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/clear</command-name>
            <command-message>clear</command-message>
            <command-args></command-args>

---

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

dstone-ai-engine 에서 sm-workflow 의 step 지옥에서의 활로가 없을까?  지금 보면 한눈에 안들어 올 뿐만 아니라 이해도 잘 안되려고 해.

---

## 답변

마지막으로, 디자이너에 구간 상자를 접는 기능이 있는지만 확인하고 정리해 드릴게요.

---

## 답변

구간 상자 접기는 디자이너에 이미 있습니다. 그런데도 한눈에 안 들어온다면, 보는 방법보다 정의 자체가 문제입니다.

## 진단: step 106개 중 업무 단계는 30개 정도

`sm-workflow.yml`은 step 106개입니다(TOOL 75, AGENT 24, APPROVAL 6, SUPERVISOR 1). 사람이 업무로 이해해야 하는 것은 Agent와 승인을 합친 30개 정도입니다. 나머지 75개는 대부분 몇 가지 배관 패턴이 되풀이된 것입니다.

| 패턴 | 해당 step | 개수 |
|---|---|---|
| ① 파일이 있으면 복사(이어받기) | step80~83, 109, 110, 85 | 7 |
| ② 검사 → "걸린 게 있는지" → Agent가 고침 → 다시 검사 | 요구 명세 연결 89·90·91, 변경 대상 98·107·104·105·106, 설계 형식 50·52, 개발 형식 53·58, 크기 86·87, 보류 54·57, 변경 검토 73~76 | 약 22 |
| ③ 기준 사본 남기기 + diff로 맞출지 정하기 | 108, 111, 112, 38 / 113~117, 37 | 10 |
| ④ 컴파일 3종(Java·JSP·화면 빌드)을 두 번 | 18·96·118 / 77·97·119 | 6 |
| ⑤ Agent 앞에서 문서 다시 읽기 | 04, 10, 14, 20, 32, 41 | 6 |
| ⑥ 승인 화면용 요약 그리기 | 93, 94, 102, 103 | 4 |

이 여섯 가지가 약 55개입니다. 특히 ②번의 "있는지" step(90, 105, 116, 117, 36, 54, 75)은 route 값 하나를 만들려고 존재합니다. 이런 노드가 업무 노드와 같은 크기로 그려지니 흐름이 묻힙니다.

헤더 주석도 200줄이 넘습니다. 그만큼 "왜 이렇게 생겼는지"를 글로 설명해야 하는 구조라는 뜻입니다.

## 활로는 세 가지이고, 순서대로 하는 것을 권합니다

### 1. 반복 패턴을 엔진 기능으로 흡수하기 (효과가 가장 큼)

YAML에 로직을 넣지 않는다는 원칙은 그대로 두고, 패턴 자체를 엔진이 알게 합니다.

- **②번은 AGENT/TOOL step의 `check:` 속성으로 만듭니다.** 예를 들어 `check: {tool: checkData, with: …, fix: sm-requirement-analyze-agent, limit: 1}`처럼 씁니다. 그러면 검사, 판정, 고치기, 다시 검사가 노드 하나 안에서 끝납니다. 지금 있는 `limit`·`saveError` 의미도 그대로 옮길 수 있습니다. 22개가 7개로 줄어듭니다.
- **⑤번은 Agent `with`에서 파일을 읽는 표현으로 바꿉니다.** 이것은 로직이 아니라 값을 읽는 경로입니다. 파일이 없거나 `maxChars`를 넘으면 step 실패(`onFailure`)로 처리하면 지금과 같습니다. 6개가 0개로 줄어듭니다.
- **①·③·④번은 범용 Tool 하나씩으로 묶습니다.** 여러 파일을 "있으면 복사"하는 Tool, 사본 남기기와 비교를 한 번에 하는 Tool, 컴파일 종류를 목록으로 받는 Tool입니다. Workflow 전용 Tool이 아니므로 규칙에도 맞습니다.

이렇게 하면 106개가 50개 안팎으로 줄고, 남는 노드는 대부분 업무 단계입니다.

### 2. 하위 Workflow(SUB_WORKFLOW) 도입

`ai-engine-dataflow.md`에 `SUB_WORKFLOW`는 "일부러 또는 시간이 없어 구현하지 않음"으로 적혀 있습니다. 1번을 하고 나서도 크면 이 단계로 갑니다.

- 바깥 흐름은 준비 → 요구 명세 → 영향도 → 설계 → 개발 → 검증 → 개발 승인, 이렇게 15개 이하가 됩니다.
- 각 단계는 하위 Workflow 하나가 맡고, 크기는 10~15 step입니다.
- 비용이 큰 부분이 있습니다.
  - 하위 Workflow를 건너는 `state` 전달
  - 승인과 되감기·재개를 하위 Workflow 안팎으로 어떻게 넘길지
  - `${decisions:}` 범위
  - step 재현테스트

  엔진 작업으로는 이쪽이 훨씬 무겁습니다. 그래서 1번을 먼저 하는 편이 낫습니다. 1번을 해 두면 하위 Workflow로 나눌 때도 경계가 깔끔해집니다.

### 3. 화면에서 배관 노드 흐리게 보이기 (바로 할 수 있는 임시방편)

디자이너에 "업무 보기" 토글을 둡니다. 켜면 AGENT·APPROVAL·SUPERVISOR만 진하게 그리고, TOOL은 작은 점이나 연결선 위 라벨로 줄입니다. 정의는 건드리지 않으니 위험이 없습니다. 다만 근본 해결은 아닙니다.

## 제 추천

1번 중에서 ②번 `check:` 속성부터 하는 것을 권합니다. 줄어드는 양이 가장 크고, 같은 모양의 고리 7개가 한 가지 문법으로 통일되어 이해하기도 가장 쉬워집니다. 이렇게 진행해도 될지, 아니면 설계 문서를 먼저 써 볼지 알려 주세요.

설계를 시작한다면 sm-workflow를 지금 실행 결과와 비교해야 하므로, 같은 요청을 변경 전후로 돌려 보는 검증까지 함께 계획하겠습니다.

---

## 질문

지금 이 프롬프트에서 동그라미안의 숫자가 너무 작아서 안보여. 동그라미안의 숫자를 크게 표현해줘. 그리고 이건 앞으로 계속 기억해.

---

## 답변

동그라미 숫자(①②③)는 터미널에서 크게 키울 방법이 없어서, 앞으로는 아예 쓰지 않겠습니다. 대신 **패턴 1**, **(1)**처럼 일반 숫자로 씁니다. 이 규칙은 메모리에 저장해 두어서 다음 대화부터도 적용됩니다.

앞의 표를 일반 숫자로 다시 정리했습니다.

| 번호 | 패턴 | 해당 step | 개수 |
|---|---|---|---|
| **패턴 1** | 파일이 있으면 복사(이어받기) | step80~83, 109, 110, 85 | 7 |
| **패턴 2** | 검사 → "걸린 게 있는지" → Agent가 고침 → 다시 검사 | 89·90·91, 98·107·104·105·106, 50·52, 53·58, 86·87, 54·57, 73~76 | 약 22 |
| **패턴 3** | 기준 사본 남기기 + diff로 맞출지 정하기 | 108, 111, 112, 38 / 113~117, 37 | 10 |
| **패턴 4** | 컴파일 3종(Java·JSP·화면 빌드)을 두 번 | 18·96·118 / 77·97·119 | 6 |
| **패턴 5** | Agent 앞에서 문서 다시 읽기 | 04, 10, 14, 20, 32, 41 | 6 |
| **패턴 6** | 승인 화면용 요약 그리기 | 93, 94, 102, 103 | 4 |

추천도 그대로입니다. **패턴 2**(검사하고 고치는 고리)를 AGENT/TOOL step의 `check:` 속성 하나로 만드는 것부터 시작하면, 노드 약 22개가 7개로 줄어듭니다.
