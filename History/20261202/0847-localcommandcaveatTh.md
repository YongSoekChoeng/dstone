# localcommandcaveatTh

> 생성일시: 2026-12-02 08:47

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/clear</command-name>
            <command-message>clear</command-message>
            <command-args></command-args>

---

## 질문

Workflow 실행 관리 화면해서 시작한 사람조건은 없애고 '관련자'라는 항목으로 인풋박스 like검색을 할 수 있었으면 좋겠어. 검색이 걸리는 조건은 현업, 설계자, 개발자, 전산관리 가리지 않고 어는 단계건 걸리면 조회되었으면 좋겠고 id이건 이름이건 모두 조회되었으면 좋겠어. 또한 실행목록에도 시작한사람부터 지금까지 모두 표현되었으면 좋겠고.

---

## 답변

실행 관리 화면과 관련 코드를 먼저 찾아보겠습니다.

---

## 답변

이제 구현합니다. 먼저 엔진의 확장 지점(관련자 인터페이스)을 만듭니다.

---

## 답변

Store·Service·Controller·SQL을 고칩니다.

---

## 답변

이제 SM 쪽 구현체(현업·전산·설계·개발)와 SQL, 화면을 고칩니다.

---

## 답변

`list()`는 Map 목록을 가정하므로, 실행 id 조회도 Map으로 받도록 SQL과 코드를 맞춥니다.

---

## 답변

Maven 컴파일은 오류 없이 끝났습니다. 문서를 고치고, 기존 관련 테스트와 JS 문법을 확인합니다.

---

## 답변

실행 관리 화면에서 "시작한 사람" 조건을 없애고, 그 자리에 "관련자" 입력박스를 넣었습니다. 코드는 컴파일됐고 기존 `WorkFlowPauseResumeTest`도 통과했습니다. 실제 DB 조회와 브라우저 화면은 아직 확인하지 못했습니다. 새로 짠 SQL(관련자 like 검색, 관련자 표시용 조회)을 실제 PostgreSQL로 돌려 보지 않았고, 화면은 JS 문법 검사만 했습니다.

**검색 (조회 조건)**
- 관련자 입력값이 아래 사람 중 한 명이라도 id나 이름에 포함되면(대소문자 무시) 그 실행이 조회됩니다.
  - 시작한 사람
  - 현업(요청자), 전산 담당, 설계자, 개발자
- 기본값이 "내 실행만"에서 "전체"로 바뀝니다. 읽기 권한이 없는 실행은 지금처럼 목록에서 빠집니다. 이 경우 "총 N건"은 걸러내기 전 건수입니다.

**실행 목록**
- 기존 "시작한 사람" 열이 "관련자" 열로 바뀌었습니다. 시작, 현업, 전산, 설계, 개발 순으로 `id(이름)`을 한 줄씩 보여 줍니다.

**구조**
- 엔진은 SM을 모르는 규칙을 지키려고, 엔진에 `ExecutionParticipants` 인터페이스를 두었습니다. SM 쪽의 `SmExecutionParticipants`가 현업·전산·설계·개발자를 알려 줍니다. 이후 다른 업무 Workflow도 같은 방식으로 관련자를 붙일 수 있습니다.
- API 파라미터 이름은 `requestedBy` 그대로고, 뜻이 "시작한 사람 일치"에서 "관련자 일부 일치"로 바뀌었습니다. 기존 호출 코드를 고치지 않아도 됩니다.

**수정한 파일**
- 엔진 인터페이스(신규): `common/security/ExecutionParticipants.java`, `common/security/ExecutionParticipant.java`
- SM 구현(신규): `sm/security/SmExecutionParticipants.java`
- 엔진 수정: `WorkFlowExecutionStore.java`, `WorkFlowExecutionService.java`, `WorkFlowExecutionController.java`, `WorkFlowExecutionSummary.java`
- SQL: `sqlmap/workflow/WorkFlowExecutionDao.xml`, `sqlmap/sm/SmDao.xml`
- 화면: `static/ai/admin/workflow/workflow.html`, `assets/js/workflow-admin.js`, `assets/css/main.css`
- 문서: `docs/09.dstone-ai-engine-workflow.md`, `.claude/docs/ai-engine-history.md`

실행 중인 8081 인스턴스는 건드리지 않았으니, 반영하려면 다시 빌드해서 띄워야 합니다. 재기동 후 화면에서 관련자 검색과 표시를 한번 확인해 주세요.

---

## 질문

커밋 푸시해줘.

---

## 답변

커밋하고 `main`에 푸시했습니다(`2762ba1a..89bb8516`). 이번 변경 파일 14개만 담았습니다.

---

## 질문

Workflow 실행 관리 화면의 실행목록 컬럼폭을 조정해줘. 라인이 떨어지지 않게. 관련자 항목이 길어질 수 있어서 무제일 수는 있으나 다른 컬럼들의 폭을 조금 줄이고 관련자는 적당히 넓게 하되 부족하면 ... 표시하고 풍선도움말로 전체를 보여주면 되지 않을까?

---

## 답변

실행 목록 컬럼폭 조정은 끝났고, 지금은 마무리 확인 중입니다. 문법 검사까지 마쳤습니다.

실행 목록 모든 칸이 한 줄로만 표시됩니다. 넘치는 글자는 `...`로 줄이고, 풍선 도움말로 전체를 보여 줍니다.

- **관련자**: 남는 폭을 모두 차지합니다. 한 줄로 `시작 id(이름) · 현업 … · 설계 …`처럼 이어서 보여 줍니다. 풍선 도움말에는 사람마다 한 줄씩 나옵니다.
- **실행 ID**: 17%입니다. 길면 `...`로 줄이고, 도움말에서 전체를 볼 수 있습니다.
- **Workflow**: 15%입니다. 이 칸에도 `...`와 도움말이 붙습니다.
- **상태**: 110px입니다.
- **현재 스텝**: 120px입니다.
- **수정시각**: 132px입니다.

수정한 파일은 `workflow.html`(colgroup), `workflow-admin.js`(관련자·ID·Workflow 칸 표시), `main.css`(한 줄 고정)입니다. 브라우저에서 보지는 못했습니다. 8081 인스턴스는 정적 파일이라 새로고침(Ctrl+F5)만으로 보일 수도 있지만, jar 안에서 서비스 중이면 재빌드가 필요합니다.

커밋·푸시는 아직 하지 않았습니다. 화면을 확인한 뒤 말씀해 주세요.

---

## 질문

커밋푸시해줘.

---

## 답변

커밋하고 `main`에 푸시했습니다(`b8a38c0f..d26dbf44`). 파일 3개(`workflow.html`, `main.css`, `workflow-admin.js`)만 담았습니다.
