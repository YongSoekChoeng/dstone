# localcommandcaveatTh

> 생성일시: 2026-12-24 09:35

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
