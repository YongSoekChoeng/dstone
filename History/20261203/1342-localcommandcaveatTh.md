# localcommandcaveatTh

> 생성일시: 2026-12-03 13:42

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/clear</command-name>
            <command-message>clear</command-message>
            <command-args></command-args>

---

## 질문

sm-request-interview-agent 에이전트가 html 형식의 첨부는 못받는건가?

---

## 답변

에이전트 문제가 아닙니다. 업로드 단계에서 서버가 HTML 파일을 거절합니다. 그래서 `sm-request-interview-agent`까지 첨부가 전달되지 않습니다.

**원인: `SmAttachmentService.java`가 받는 확장자를 정해 두고 있음**

- `dstone-ai-engine/src/main/java/net/dstone/ai/sm/request/SmAttachmentService.java:38-57`의 `TYPES` 맵에 등록된 확장자만 받습니다.
  - 이미지: png, jpg, jpeg, gif, webp
  - 문서: pdf, doc, docx, xls, xlsx, ppt, pptx, hwp, hwpx
  - 글자 파일: txt, md, csv
- `add()` 메소드(90~94줄)는 이 맵에 없는 확장자를 400 오류로 돌려보냅니다. 오류 문구는 "올릴 수 없는 형식입니다. 이미지, PDF, 오피스 문서, 글자 파일만 올릴 수 있습니다."입니다. `.html`이나 `.htm`도 여기에 해당합니다.
- 화면(`static/ai/assets/js/sm-request.js`)에는 파일 형식을 거르는 설정(`accept`)이 없습니다. 파일 선택은 되지만 올리는 순간 서버가 거절합니다.

Agent 정의(`conf/definitions/agents/sm/sm-request-interview-agent.md`)는 형식을 따지지 않습니다. 첨부는 `content`(뽑아 둔 글)로만 받습니다.

**HTML을 받게 하려면**

`TYPES`에 `TYPES.put("html", "text/html");`과 `TYPES.put("htm", "text/html");` 두 줄을 넣으면 됩니다. 글자는 `extract()`가 쓰는 Tika(`TikaDocumentReader`)가 HTML에서 본문만 뽑습니다. 이 방식에는 한계가 있습니다.

- 태그와 스크립트, 스타일은 빠집니다. 화면 모양(배치, 버튼 위치)은 Agent에게 전달되지 않습니다.
- 화면 HTML을 그대로 Agent에 넘기려면 Tika로 뽑지 말고 원문을 읽는 별도 처리가 필요합니다. 이때도 20000자 제한(`MAX_TEXT`)은 그대로입니다.

지금 바로 쓰려면 화면은 캡처 이미지로 올리면 됩니다. 소스가 필요하면 확장자를 `.txt`로 바꿔 올리면 원문 그대로 전달됩니다.

`html`·`htm`을 받도록 고칠까요? 고친다면 Tika로 본문만 뽑을지, 원문을 그대로 넘길지 정해 주세요.

---

## 질문

html 을 고객요청서의 첨부파일로 받아서 해당 html 의 기능(버튼클릭 등)을 파싱해내는 기술을 적용할 수는 없는건가?

---

## 답변

할 수 있습니다. 화면 HTML을 실행하지 않고 구조만 읽어 기능 목록으로 바꾸는 정적 파싱이 현실적입니다. 지금은 업로드 단계에서 HTML이 막혀 있고, 풀더라도 Tika로는 본문 글자만 남아 버튼이나 이벤트 정보가 빠집니다. 그래서 HTML용 추출을 따로 두어야 합니다.

## 방법별 비교

| 방법 | 내용 | 판단 |
|---|---|---|
| **① 정적 파싱 (jsoup)** | DOM에서 입력 항목, 버튼, 폼, 표를 뽑고, `<script>` 안에서 버튼에 연결된 함수와 그 함수가 부르는 주소를 찾아 정리된 글로 바꿉니다 | **추천.** 가볍고 폐쇄망에서도 돌아갑니다 |
| ② 헤드리스 브라우저 (Playwright 등) | 실제로 띄워서 버튼을 눌러 봅니다 | 비추천. 사용자가 올린 스크립트를 서버에서 실행해야 하고, 무겁고, 서버 API가 없으면 어차피 동작하지 않습니다 |
| ③ HTML 원문을 그대로 Agent에 전달 | LLM이 직접 읽습니다 | 비추천. 태그와 스타일 때문에 20000자 제한(`MAX_TEXT`)을 금방 넘습니다. qwen3.8-27b가 잡음 속에서 이벤트 연결까지 따라가기는 어렵습니다 |

## ①로 뽑을 수 있는 것

- **화면**: `<title>`, `h1`~`h3`
- **입력 항목**: `label`과 `input`·`select`·`textarea`의 `name`·`type`, 필수 여부, `select`의 선택지
- **버튼과 동작**:
  - `<button onclick="fnSave()">저장</button>`처럼 직접 단 이벤트
  - `<script>` 안의 `addEventListener`, `$('#btnSave').on('click', …)`, `$('#btnSave').click(…)`로 id에 연결된 함수
  - 그 함수 본문에 따옴표로 적힌 주소(`fetch`, `$.ajax`의 `url`, `form.action`, `location.href`)
- **폼**: `action`, `method`
- **표**: 머리글(`th`)

예를 들어 Agent에 넘어가는 `content`는 이런 모양이 됩니다.

```
화면: 주문 등록
입력: 주문일자(orderDate, date, 필수), 거래처(custCd, select: A상사/B물산)
버튼: [조회] → fnSearch() → POST /order/list.do
      [저장] → fnSave() → POST /order/save.do (저장 전 confirm)
표: 주문번호 | 거래처 | 금액
```

## 못 하는 것

- **밖에 있는 `.js`**: `<script src>`로 불러오는 공통 스크립트는 같이 올리지 않으면 볼 수 없습니다. 이 경우 함수 이름까지만 나옵니다.
- **주소를 조립하는 경우**: `'/order/' + type + '.do'`처럼 계산하는 주소는 추측하지 않고 비워 둡니다. dstone-knowledge가 따옴표 리터럴만 인정하는 것과 같은 원칙입니다.
- **빌드된 화면**: React·Vue의 빌드 결과물(번들)은 HTML에 내용이 거의 없어서 얻을 것이 없습니다.
- **WebSquare·Nexacro**: 이런 화면은 `.xml`이라 다른 방식으로 읽어야 합니다.

## 참고

- **dstone-knowledge**: 화면 글자에서 주소나 공통 함수를 찾는 로직이 이미 있습니다. `pass08/semantic/screen`의 `ScreenScript.java`, `ScriptFunctions.java`, `JspLinker.java`입니다. 다만 분석이 끝난 프로젝트의 진입점에 잇는 용도라서, 첨부 하나를 요약하는 데 그대로 쓰기는 어렵습니다. 함수 본문 범위를 찾는 방식(문자열·주석 안의 중괄호는 세지 않기)은 가져다 쓸 수 있습니다.
- **jsoup**: 지금 dstone-boot에만 있고 ai-engine에는 없습니다. ai-engine pom에 추가해야 합니다.
- **이미 분석한 화면**: 올린 HTML이 dstone-knowledge가 분석한 대상 시스템의 화면이라면, 파싱보다 knowledge 검색으로 "이 버튼이 어느 메소드·SQL까지 가는지" 찾는 편이 더 정확합니다.

## 적용한다면 고칠 곳

1. **`SmAttachmentService.java`**:
   - `TYPES`에 `html`·`htm`을 추가합니다.
   - `extract()`에서 `text/html`이면 Tika 대신 새 추출기를 부르게 합니다.
2. **새 범용 클래스**(예: `HtmlScreenExtractor`): HTML 글자를 받아 위 요약을 돌려줍니다. SM도 Workflow도 모르게 만들어 두면 나중에 범용 Tool로도 쓸 수 있습니다.
3. **`sm-request-interview-agent.md`**: `attachments.content` 설명에 "HTML이면 화면 기능 요약"이라는 한 줄만 더합니다.

①번 방식으로 진행할까요?
