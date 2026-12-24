# localcommandcaveatTh

> 생성일시: 2026-12-24 10:47

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/clear</command-name>
            <command-message>clear</command-message>
            <command-args></command-args>

---

## 질문

<pasted_content id="d8a1">
dstone-ai-engine 에서
특정업무를 진행하려고 할 때 해당 업무의 참조자료를 LLM이 참조하게 하려면 
SM > 현업요청 > 고객요청서 작성 에서 첨부하면 되는가?
예) 
보험심사처리 에 심사규정록.pdf 첨부
</pasted_content id="d8a1">

---

## 답변

코드를 확인했습니다. 결론부터 말하면 **절반만 맞습니다.** 요청서에 붙인 파일도 LLM이 읽기는 하지만, 업무 규정집처럼 긴 참조자료를 맡기기에는 맞지 않습니다.

## 고객요청서에 첨부하면 생기는 일

PDF를 올리면 글자만 뽑아 요청에 저장합니다. 그 뒤로는 전달되는 곳마다 앞부분만 잘려서 갑니다.

| 어디로 가는가 | 전달되는 양 | 위치 |
|---|---|---|
| 올릴 때 뽑아 저장하는 글자 | 앞쪽 20,000자 | `SmAttachmentService.java` `MAX_TEXT` |
| 요청서 작성 대화 Agent(`sm-request-interview-agent`) | 파일 하나에 6,000자 | `SmChatService.java:45` `PROMPT_ATTACHMENT_CHARS` |
| 작업 나누기 초안 Agent(`sm-request-split-agent`) | 저장된 20,000자 전부 | `SmSplitService.draft()` |
| 본 작업 흐름(sm-workflow)이 받는 고객 요청서 문서 | 파일 하나에 **3,000자** ("…(뒷부분 생략)") | `SmDocumentWriter.java:21` `ATTACHMENT_CHARS` |

그래서 `심사규정록.pdf`가 수십 쪽이라면 요구사항 분석·설계·개발 Agent에게는 첫 몇 쪽만 요청서 안에 함께 들어가고 나머지는 보이지 않습니다. 원본 파일은 요청 폴더 `attachments/`에 남아 있지만, 이 파일을 다시 읽으라고 Agent에게 알려 주는 장치는 없습니다.

첨부가 맞는 경우는 **이번 요청에만 해당하는 짧은 자료**입니다. 화면 캡처, 변경할 양식, 요청 내용을 정리한 한두 쪽짜리 문서 같은 것들입니다.

## 규정집 같은 업무 참조자료를 두는 곳

**dstone-knowledge에 일반 문서로 올리세요.** Knowledge 화면의 문서 업로드 기능이나 `/api/documents`를 쓰면 됩니다.

- 문서를 조각으로 나눠 임베딩해 두고, Agent는 필요할 때 Tool로 검색해서 해당 부분만 읽습니다. 그래서 길이 제한이 없습니다.
- 지금 문서 Tool을 가진 SM Agent:
  - `sm-architect-agent`: `knowledgeListDocs`, `knowledgeSearchDocs`
  - `sm-developer-agent`, `sm-auto-fix-agent`: `knowledgeSearchDocs`, `knowledgeGetChunks`
- 자동 RAG는 없습니다(2026-11-14에 결정). 질문할 때마다 알아서 문서를 붙여 주지 않고, Agent가 Tool을 불러야만 읽습니다(`.claude/docs/ai-engine-features.md` 26줄).
- 올린 직후에는 영어 이름으로만 찾을 수 있고, 뜻으로 찾는 검색은 임베딩이 끝난 다음부터 됩니다.

## 알아 둘 빈틈

1. **요구사항 분석 Agent(`sm-requirement-analyze-agent`)에는 문서 Tool이 없습니다.** 규정이 요구사항 해석에 영향을 주더라도 이 단계에서는 규정집을 찾아보지 못하고, 설계 단계부터 찾아봅니다.
2. **Agent가 문서를 찾아볼지는 LLM이 정합니다.** 꼭 보게 하려면 정의 파일의 `execution.requiredTools`로 강제하는 방법이 있지만, 그러면 모든 요청에서 매번 검색하게 됩니다.
3. 요청서 본문에 "보험심사 규정은 Knowledge의 '심사규정록' 문서를 따른다"처럼 적어 두면 Agent가 어떤 문서를 찾을지 정하는 데 도움이 됩니다. 다만 확실하게 보장하지는 못합니다.

필요하면 다음 두 가지 중 하나를 검토해 볼 수 있습니다. 요구사항 분석 단계에 문서 Tool을 주는 방법과, 요청서에서 참조할 Knowledge 문서를 고르게 하는 방법입니다. 둘 다 정의 파일이나 화면을 바꾸는 일이라 먼저 의논하고 진행하겠습니다.

---

## 질문

다시 분석해줘. 너무 느린데?

---

## 답변

앞선 답에서 권한 방법은 Knowledge 문서 검색이었는데, 속도로 보면 이게 가장 느린 길이었습니다. 다시 정리합니다.

## 왜 느린가

`.claude/docs/ai-engine-speed-tuning-plan.md` 19줄의 측정 결과가 근거입니다. **LLM 시간은 라운드 수와 출력 토큰 수가 좌우하고, 입력 크기는 거의 상관없습니다.** 입력이 1만 토큰이든 12만 토큰이든, 출력이 적은 라운드는 중앙값이 1.2~1.8초입니다.

Knowledge 문서 Tool을 쓰면 Agent 하나가 대개 이렇게 움직입니다.

1. `knowledgeListDocs`로 어떤 문서가 있는지 본다 (1라운드)
2. `knowledgeSearchDocs`로 검색한다. 검색어를 바꿔 가며 여러 번 부르기도 한다 (1~3라운드)
3. `knowledgeGetChunks`로 잘린 뒷부분을 이어 읽는다 (1~2라운드)

이 과정을 설계·개발·자동 수정 Agent가 각자 되풀이하므로 라운드가 계속 늘어납니다. 같은 측정에서 "한 라운드에 Tool을 하나만 부르는 일이 대부분"이라는 결과도 나와서 이 방식에 불리합니다.

## 빠른 길: 처음부터 프롬프트에 넣기

입력 크기는 속도에 거의 영향이 없으므로, 규정을 **찾게 하지 말고 처음부터 읽혀 주는** 쪽이 빠릅니다.

| 방법 | 라운드 | 비고 |
|---|---|---|
| Knowledge 검색 (앞선 답) | Agent마다 3~6라운드 더 | 가장 느림. 문서가 아주 클 때만 맞음 |
| 프로젝트 Skill (`skills/projects/{프로젝트ID}/심사규정/SKILL.md`) | Skill을 부를 때 1라운드 | SM Agent들은 이미 `projects/**`를 허용하고 있어서 **정의 파일을 고칠 필요가 없음**. 다만 본문 말고 같은 폴더의 다른 파일까지 읽으면 `readFile` 라운드가 더 듦 |
| 요청서 본문에 핵심 규정 붙여 넣기 | 0라운드 | 이번 요청에만 해당. 요청서 문서에는 첨부 하나당 3,000자까지만 들어가므로(`SmDocumentWriter.java:21`) 첨부 말고 본문에 넣어야 함 |

**추천은 프로젝트 Skill입니다.** 규정집 PDF를 통째로 넣지 말고 이 업무에 쓰는 규정을 Markdown으로 추려 `SKILL.md` 본문에 넣습니다. `description`에는 "보험심사 처리 규정"처럼 언제 쓰는지를 적습니다. 그러면 Agent는 Skill 한 번 불러서 1라운드로 규정 전체를 받습니다.

## 걸리는 점

1. **0라운드(preload)는 지금 구조로는 안 됩니다.** `skills.preload`에는 폴더 패턴을 쓸 수 없어 부팅이 실패합니다. 범용 Agent 정의에 특정 프로젝트의 Skill 이름을 적으면 범용 규칙을 어기게 됩니다. 0라운드를 원하시면 "요청이나 프로젝트에 묶인 Skill을 엔진이 자동으로 preload"하는 기능을 새로 만들어야 합니다.
2. `skills/projects/{ID}/`는 git으로 관리됩니다. 고객사 규정집이 제품 저장소에 들어가지 않도록, 현장에서만 두거나 `.gitignore`로 빼는 방법을 정해야 합니다.
3. 요구사항 분석 Agent(`sm-requirement-analyze-agent`)가 Skill을 허용하는지는 아직 확인하지 않았습니다. 허용하지 않으면 이 단계에서는 규정을 못 봅니다.

혹시 "느리다"가 이 방법 얘기가 아니라 제 답변이 늦었다는 뜻이었다면 말씀해 주세요.

---

## 질문

<pasted_content id="d8a1">
되돌림 현상에 대한 설정을 알아본 결과 아래와 같은 보고가 있던데...
반복이 심한 agent 에 대해서 아래의 내용을 적용을 검토해봐.
-------------------------------------------------------------------------------
Qwen3.8-27B의 반복(루프) 문제에 대한 공식 권장값과 실제 보고된 원인을 먼저 확인하겠습니다.

가장 효과적인 방법은 thinking 토큰에 상한(thinking budget)을 거는 것입니다. 흔히 쓰는 반복 페널티는 이 모델에 잘 듣지 않습니다. 다만 Qwen의 공식 수정은 찾지 못했고, 상한도 루프를 고치기보다 강제로 끊는 방법입니다.

근거는 Hugging Face의 Qwen3.8-27B 토론에 올라온 사용자 보고입니다. 큰 코딩 작업에서 같은 검토를 되풀이하느라 thinking에만 2만~5만 5천 토큰, 45~80분 이상이 들었습니다. 페널티 1.05와 1.08은 소용없었고, 상한을 2048~16384로 고정하고 temperature 0.6, top_p 0.95를 함께 쓰자 멈췄다고 합니다. 한 사람의 결과이고 제가 본 것은 11월 19일자 사본이니, 실제 작업으로 검증해 보세요. 응답이 유난히 느린 증상도 이 루프 때문일 수 있습니다. huggingface

증상별 처방
증상    먼저 할 일
thinking에서 "아니, 잠깐" 식의 재검토를 반복    thinking 상한과 reasoning_effort: medium 적용, ROUTER 같은 단순 단계는 thinking 끄기
답변에서 같은 문장을 그대로 반복    presence_penalty를 0.5부터 조금씩 올리기
같은 tool을 같은 인자로 계속 호출    앱에서 2~3회 반복을 감지해 차단하고 안내 메시지 삽입
presence_penalty: 2까지 올릴 수 있지만, 높일수록 답변에 다른 언어가 끼어들 위험이 커집니다. huggingface
반복 감지: 에이전트에 감지기를 붙인 한 개발자는 시스템 메시지만으로 거의 매번 루프가 풀렸다고 합니다. news.ycombinator.com
-------------------------------------------------------------------------------
</pasted_content id="d8a1">

---

## 답변

맴돎 기록(RUNAWAY·SILENT 로그)을 Agent별로 세는 중입니다. 곧 정리하겠습니다.

---

## 답변

검토했습니다. 보고서에 나온 처방 대부분은 이미 엔진에 들어가 있거나 우리 환경에서 재 봤던 것입니다. 아직 시험하지 않았고 해 볼 만한 것은 하나, **기본 온도를 0.2에서 0.6으로 올리는 것**입니다.

## 어느 Agent가 많이 맴도나 (12-17 이후 버린 라운드 기록)

| Agent | WSL | Windows |
|---|---|---|
| 시나리오 쓰기 `sm-scenario-write-agent` | 120 | 13 |
| 설계 `sm-architect-agent` | 26 | 3 |
| 영향도 판정 `sm-impact-judge-agent` | - | 8 |
| 영향도 분석 `sm-analyze-impact-agent` | 9 | 3 |
| 동작 검증 `sm-verifier-agent` | 24 | 2 |
| 문서 수정 `document-revise-agent` | 7 | 5 |

시나리오 쓰기가 다른 Agent보다 압도적으로 많고, 그다음이 설계입니다.

## 보고서의 처방과 지금 상태

| 처방 | 지금 상태 | 판단 |
|---|---|---|
| thinking 상한 2048~16384 | 비슷한 장치가 있습니다. Agent별 `softMaxTokens`로 먼저 작은 상한을 걸고, 걸리면 원래 상한(6만)으로 다시 부릅니다(`RunawayRetryAdvisor`). 12-21에 시나리오 쓰기로 재 보니 추론 예산 8000은 3/12 → 2/12로 거의 효과가 없었고, `softMaxTokens` 16000은 정상적으로 길게 생각하던 라운드까지 잘라 오히려 느려져 24000으로 되돌렸습니다(`.claude/docs/ai-engine-tuning.md` 378~384줄) | 더 낮추지 않습니다 |
| `reasoning_effort: medium` | 맴도는 Agent는 대부분 이미 medium입니다. 맴돎이 보이면 엔진이 세기를 한 단계 낮추고 온도를 1.0으로 올려 다시 부르고, 두 번째로 맴돌면 추론을 끕니다(`RunawayRetryAdvisor.withLoopBreak`, 589줄) | 적용되어 있음 |
| 단순한 단계는 thinking 끄기 | 갈림길 판단 `sm-route-advisor-agent` 등은 `low`입니다 | 효과가 작습니다. 이런 Agent는 맴돈 기록이 거의 없습니다 |
| `presence_penalty` 0.5부터 | 12-21 시험에서 "반복 억제"는 3/12 → 1/11이었습니다. 11-22에는 페널티를 top_p 0.95·top_k 20과 함께 바꿨다가 설계서에서 코드 블록이 빠져 되돌렸습니다 | 보류합니다. 우리 문제는 답 글이 아니라 생각(추론) 안에서 되풀이하는 것이라, 보고서 기준으로도 맞는 처방이 아닙니다 |
| 같은 Tool·같은 인자 반복 감지 | 있습니다. 3번째에 안내를 넣고 5번째에 중단합니다(`RepeatCallGuardCallback`). 결론을 써 놓고 쓸모없는 호출을 붙이는 라운드는 끊습니다(`RedundantToolCallAdvisor`) | 적용되어 있음 |
| **temperature 0.6, top_p 0.95** | 맴도는 Agent는 모두 **0.2**입니다(정의 파일 front matter `temperature`) | **아직 시험하지 않음 → 해 볼 만함** |

## 온도 0.6을 해 볼 만한 이유

- Qwen 공식 권장은 thinking 모드에서 0.6이고, 낮은 온도가 반복을 부른다고 안내합니다. 지금 0.2는 그보다 꽤 낮습니다.
- 12-21 시험에서 온도 1.0은 맴돎 0/12로 가장 좋았지만, 한 건이 4~5분 넘게 걸렸습니다. 그래서 엔진은 1.0을 맴돈 **뒤에만** 씁니다. 0.6은 처음부터 맴돎을 줄이면서 답이 흔들릴 위험은 작은 중간값입니다.
- top_p 0.95는 같이 넣지 않습니다. 11-22에 top_p 0.95를 top_k 20과 함께 바꿨을 때 설계서의 코드가 빠졌습니다. 둘을 따로 재 보지 않아서 원인이 어느 쪽인지 모르므로, 온도만 바꿔서 재야 결과를 읽을 수 있습니다.

## 시험 방법 (돈이 적게 드는 쪽)

전체 실행 없이, 이미 남아 있는 맴돈 라운드의 요청 파일(`LOGS/dstone-ai-engine/llm/…-RUNAWAY-request.json`)을 온도만 바꿔 OpenRouter에 다시 보냅니다.

1. **시나리오 쓰기:** 맴돈 요청 4개를 0.2와 0.6으로 각각 3번씩 보내 맴돎 수와 시간을 비교합니다(12-21과 같은 틀이라 앞 결과와 나란히 볼 수 있습니다).
2. **설계:** 같은 방법으로 비교하고, 답에 코드 블록이 빠지지 않았는지도 확인합니다.
3. 좋아지면 두 Agent의 정의 파일에서 `temperature`만 0.6으로 바꾸고 버전을 올립니다. 나머지 Agent는 결과를 본 뒤 정합니다.

비용은 대략 요청 48건입니다. 맴도는 요청은 한 번에 최대 6만 토큰까지 출력하므로 적은 양은 아닙니다. 진행할까요?

---

## 질문

진행해.

---

## 답변

맴돈 라운드의 요청 파일을 다시 보낼 방법을 찾고 있습니다. 12-21 실험에서 쓴 스크립트가 남아 있는지 확인하는 중입니다.

---

## 답변

36건을 보내기 시작했습니다(동시에 6건씩). 끝나면 알림이 오니, 그때 결과를 표로 정리해 보고하겠습니다.

---

## 질문

<task-notification>
<task-id>b4xkdyckn</task-id>
<tool-use-id>toolu_01KoR5qdzRLnPjCNHwNmVMrm</tool-use-id>
<output-file>/tmp/claude-1000/-app-dstone/75cb5db5-dc34-4d4c-bc47-80f4d6f44695/tasks/b4xkdyckn.output</output-file>
<status>completed</status>
<summary>Background command "S=/tmp/claude-1000/s/489269662101/scratchpad; rm -f $S/res.jsonl; cd $S &amp;&amp; python3 -I $S/replay.py $S/res.jsonl 6; wc -l $S/res.jsonl" completed (exit code 0)</summary>
</task-notification>

---

## 답변

결과로 보면 두 Agent 모두 0.6 쪽이 낫습니다. 앞서 말씀드린 계획대로 두 정의 파일의 온도만 바꾸겠습니다.

---

## 답변

이제 측정 기록을 문서에 남기고, 시험용으로 꺼냈던 API 키 파일을 지웁니다.

---

## 답변

시험을 끝내고 두 Agent의 기본 온도를 0.2에서 0.6으로 바꿨습니다. 아직 커밋하지 않았습니다.

## 결과

예전에 맴돌았던 요청을 온도만 바꿔 다시 보냈습니다. 요청마다 3번씩, 첫 라운드만 봤습니다.

| | 온도 0.2 | 온도 0.6 |
|---|---|---|
| 시나리오 쓰기 `sm-scenario-write-agent`: 끝내지 못한 라운드 (요청 4개 × 3번) | 6/12 (한도에 걸림 4, 빈 답 2) | **3/12** (한도에 걸림 3) |
| 시나리오 쓰기 시간 합 | 371초 | 298초 |
| 설계 `sm-architect-agent`: 한도에 걸림 (요청 2개 × 3번) | 1/6 | **0/6** |
| 설계 시간 합 | 179초 | 167초 |
| 설계서 크기 (같은 요청에서 쓴 파일) | 18~28KB | 27~29KB |

- 0.6이 두 Agent 모두 나았습니다. 설계서가 짧아지거나 빠지는 일도 없었습니다.
- 다만 0.6에서도 시나리오 쓰기는 4번에 1번꼴로 맴돕니다. 맴돎을 고친 게 아니라 줄인 것입니다.
- 표본이 작고 첫 라운드만 봤습니다. 실제 실행에서 걸리는 시간과 문서 품질이 어떻게 바뀌는지는 아직 재지 않았습니다.
- 응답한 서버는 OpenRouter가 골랐습니다. 그중 한 곳(Wafer)은 출력 상한보다 적게 내고도 한도에 걸렸다고 끝낸 적이 있습니다.

## 바꾼 파일

- `dstone-ai-engine/conf/definitions/agents/sm/sm-scenario-write-agent.md`: `temperature` 0.2 → 0.6, 버전 1.6.0 → 1.7.0, 맨 위 변경 이력에 한 줄 추가
- `dstone-ai-engine/conf/definitions/agents/sm/sm-architect-agent.md`: 같은 내용으로 고치고 버전 3.5.0 → 3.6.0
- `.claude/docs/ai-engine-tuning.md`: 맨 끝에 "2026-12-24" 절 추가 (보고서의 처방별 판단, 측정 표, 재지 않은 것)

top_p 0.95는 넣지 않았습니다. 11-22에 top_k와 함께 바꿨다가 설계서에서 코드가 빠진 적이 있어서, 이번에는 온도만 바꿔 쟀습니다. 다른 Agent는 그대로 두었습니다.

## 쓴 것과 남은 것

- 쓴 요청은 36건입니다. 시험하려고 OpenRouter 키를 설정 파일에서 풀어 임시 파일로 꺼냈고, 끝난 뒤 지웠습니다.
- 지금 쓰시는 Windows 엔진(8081)은 Windows 쪽 저장소의 정의를 읽습니다. 그래서 커밋하고 그쪽에서 받은 뒤, 정의 다시 읽기나 재기동을 해야 반영됩니다.

커밋할까요? 아니면 다음 실제 실행에서 결과를 먼저 보시겠어요?

---

## 질문

커밋 푸시해줘.

---

## 답변

커밋 `b4e8e6ae`을 원격에 푸시했습니다. 들어간 파일은 셋입니다.

- `sm-scenario-write-agent.md`: 온도 0.6, 버전 1.7.0
- `sm-architect-agent.md`: 온도 0.6, 버전 3.6.0
- `.claude/docs/ai-engine-tuning.md`: 2026-12-24 측정 기록

Windows 엔진(8081)은 아직 예전 온도로 돌고 있습니다. Windows 쪽 저장소(`D:/AppHome/framework/dstone`)에서 받아 온 뒤 정의를 다시 읽히거나 엔진을 재기동해야 바뀐 온도가 적용됩니다.

---

## 질문

도우미 에이전트들도 점검한 건가?

---

## 답변

아니요, 도우미 Agent는 점검하지 않았습니다. 처음 Agent별 맴돎 수를 셀 때 로그 파일 이름에 적힌 Agent 이름으로 셌는데, 도우미는 Workflow 밖에서 불려 파일 이름에 Agent 이름이 없습니다. 그래서 목록에서 통째로 빠졌습니다.

이번에는 로그 안에 적힌 Agent 이름으로, 기간도 12-10 이후로 넓혀 다시 셌습니다.

| Agent | Windows (실사용) | WSL |
|---|---|---|
| 영향도 판정 `sm-impact-judge-agent` | 24 | 18 |
| 따라가 보기 `sm-scenario-walk-agent` | 18 | 62 |
| 문서 수정 `document-revise-agent` | 14 | - |
| 동작 검증 `sm-verifier-agent` | 13 | 49 |
| 시나리오 쓰기 `sm-scenario-write-agent` (이번에 고침) | 13 | 120 |
| **도우미 `sm-design-assist-agent`** | **11** | 0 |
| 설계 `sm-architect-agent` (이번에 고침) | 4 | 31 |

- 도우미는 맴돈 기록이 11건으로 적지 않습니다. 게다가 사람이 화면 앞에서 답을 기다리는 Agent라, 맴돌면 다른 Agent보다 느린 게 훨씬 크게 느껴집니다. 12-22에 도우미 점검 한 건이 4분 40초 걸렸는데, 그중 145초가 맴돈 라운드였습니다. 지금 설정은 온도 0.2, 추론 세기 medium, 작은 상한 22000입니다.
- 처음 표에서는 Windows의 영향도 판정(24건)과 따라가 보기(18건)도 실제보다 작게 잡혔습니다. 지금 보면 시나리오 쓰기보다 많이 맴돈 Agent들입니다.

도우미는 온도 0.2로 맴돌았던 요청 파일이 3개 남아 있습니다. 같은 방법으로 온도 0.2와 0.6을 3번씩 보내면 18건입니다. 영향도 판정, 따라가 보기, 문서 수정도 함께 잴까요? 남은 요청 파일 수를 확인해야 하지만, 넷을 다 하면 대략 60~70건입니다.

---

## 질문

응 진행해줘.

---

## 답변

66건을 보내기 시작했습니다(동시에 6건씩). 끝나면 결과를 정리해 보고하겠습니다.

---

## 질문

<task-notification>
<task-id>busnacx8g</task-id>
<tool-use-id>toolu_01JcDuDjo8412vKguKd5dXpd</tool-use-id>
<output-file>/tmp/claude-1000/-app-dstone/75cb5db5-dc34-4d4c-bc47-80f4d6f44695/tasks/busnacx8g.output</output-file>
<status>completed</status>
<summary>Background command "S=/tmp/claude-1000/s/489269662101/scratchpad; rm -f $S/res2.jsonl; cd $S &amp;&amp; python3 -I $S/replay2.py $S/res2.jsonl 6; wc -l $S/res2.jsonl; rm -f $S/key.txt" completed (exit code 0)</summary>
</task-notification>

---

## 답변

66건을 다 보냈습니다. 결론은 **이 네 Agent는 온도를 바꿔도 달라지는 게 없어서, 정의는 고치지 않았습니다.**

| Agent (다시 보낸 요청 수) | 온도 0.2: 못 끝낸 라운드 | 온도 0.6: 못 끝낸 라운드 | 시간 합 (0.2 → 0.6) |
|---|---|---|---|
| 도우미 `sm-design-assist-agent` (3) | 1/9 (빈 답) | 0/9 | 355 → 329초 |
| 영향도 판정 `sm-impact-judge-agent` (4) | 0/12 | 0/12 | 168 → 168초 |
| 따라가 보기 `sm-scenario-walk-agent` (3) | 0/9 | 0/9 | 46 → 44초 |
| 문서 수정 `document-revise-agent` (1) | 3/3 (모두 빈 답) | 2/3 (빈 답) | 234 → 235초 |

## 왜 바꾸지 않았나

- **도우미, 영향도 판정, 따라가 보기:** 실제 실행에서는 이 요청들에서 맴돌았는데, 온도 0.2 그대로 다시 보내도 거의 맴돌지 않았습니다. 같은 요청이라도 가끔씩만 맴도는 것이라, 이 정도 횟수로는 온도가 도움이 되는지 판단할 수 없습니다. 도우미의 1건만 보고 바꾸기에는 근거가 약합니다.
- **문서 수정:** 온도와 상관없이 빈 답이 되풀이됐습니다. 9천~2만 토큰을 생각하다가 문장 중간에서 그냥 끝나 버리고, 답도 Tool 호출도 내지 않았습니다. 온도로 풀 문제가 아닙니다. 지금은 엔진의 빈 답 재시도(`RunawayRetryAdvisor.silentRetryRequest`)가 이런 경우 온도를 1.0으로 올리고 추론 세기를 낮춰 다시 부릅니다. 같은 응답 서버(Tenstorrent)에서만 나왔기 때문에, 그 서버 탓인지 다른 서버에서도 나는지는 따로 확인해야 합니다.

## 남긴 것

- 측정 기록은 `.claude/docs/ai-engine-tuning.md` 2026-12-24 절 끝에 덧붙였습니다. **아직 커밋하지 않았습니다.**
- 시험용으로 꺼낸 API 키 파일은 끝난 뒤 지웠습니다.

이 Agent들에 효과가 있는지 보려면 실제 실행에서 온도 0.6으로 맴돎 수를 세는 수밖에 없습니다. 오늘 바꾼 두 Agent(시나리오 쓰기, 설계)의 효과도 다음 실제 실행에서 같이 확인할 수 있습니다. 문서 기록을 커밋할까요?

---

## 질문

아냐 됬어.

---

## 답변

알겠습니다, 커밋하지 않겠습니다. 방금 `.claude/docs/ai-engine-tuning.md`에 덧붙인 측정 기록은 커밋하지 않은 채로 남아 있습니다. 필요 없으면 `git checkout -- .claude/docs/ai-engine-tuning.md`로 되돌리면 되고, 앞서 푸시한 온도 변경(`b4e8e6ae`)은 그대로입니다.
