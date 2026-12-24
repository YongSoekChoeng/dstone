# localcommandcaveatTh

> 생성일시: 2026-12-24 09:27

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
