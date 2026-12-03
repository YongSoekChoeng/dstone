# localcommandcaveatTh

> 생성일시: 2026-12-03 14:08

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

---

## 질문

그리고  html 과 사용하고 있는 자원(css, 이미지등)을 묶은 zip 파일을 풀어서 스크립트의 기능도 함께 파악하는 기능은 구현 가능할까?

---

## 답변

구현할 수 있습니다. 앞에서 말한 HTML 추출기를 그대로 쓰고, 그 앞에 zip을 풀어 파일끼리 잇는 단계만 더하면 됩니다. 단일 HTML에서 가장 큰 한계가 "밖에 있는 `.js`를 못 본다"였는데, zip이면 그 부분이 풀립니다.

## 처리 흐름

1. **zip 읽기**: 디스크에 풀지 않고 `ZipFile`로 항목을 하나씩 읽습니다.
2. **HTML 찾기**: `.html`·`.htm`을 화면으로 봅니다. 여러 개면 화면마다 따로 요약합니다.
3. **자원 잇기**: HTML의 `<script src>`, `<link href>`, `<img src>`를 그 HTML 위치 기준의 상대 경로로 zip 안에서 찾습니다.
   - **`.js`**: 함수 정의를 모아 둡니다. 버튼 → `fnSave()` → (공통 js의) `gfnTransaction('/order/save.do')`처럼 다른 파일의 함수까지 따라가 주소를 찾습니다. dstone-knowledge `ScriptFunctions.java`가 공통 함수 본문을 읽어 두는 방식과 같습니다.
   - **화면 이동**: `<a href="detail.html">`나 `location.href='detail.html'`이 zip 안의 다른 HTML을 가리키면 "목록 → 상세" 같은 흐름으로 적습니다.
   - **`.css`**: 기능과 관계가 없어 읽지 않습니다.
   - **이미지**: 기본은 이름만 적습니다(아래 "결정할 것" 참고).
4. **결과**: 화면별 요약을 첨부 하나의 `content`로 묶어 Agent에 넘깁니다.

결과 예시는 이런 모양입니다.

```
[order/list.html] 주문 목록
  입력: 주문일자(orderDate), 거래처(custCd: A상사/B물산)
  버튼: [조회] → fnSearch() (list.js) → gfnAjax (common.js) → POST /order/list.do
        [상세] → location.href → order/detail.html
[order/detail.html] 주문 상세
  버튼: [저장] → fnSave() (detail.js) → POST /order/save.do (저장 전 confirm)
불러오는 라이브러리: jquery-3.7.1.min.js (분석 생략)
```

## 꼭 막아야 할 것 (보안·자원)

- **경로 탈출(zip slip)**: `../../` 같은 항목 이름은 무시합니다. 디스크에 풀지 않으면 위험이 거의 없습니다.
- **압축 폭탄**: 항목 수(예: 500개), 풀린 전체 크기(예: 50MB), 파일 하나 크기에 상한을 둡니다. 실제로 읽은 바이트 수로 셉니다.
- **zip 안의 zip**: 열지 않습니다.
- **스크립트 실행 금지**: 글자로만 읽습니다. 그 안의 지시문도 Agent 정의의 기존 규칙대로 자료로만 취급합니다.
- **한글 파일 이름**: Windows에서 만든 zip은 이름이 CP949인 경우가 많습니다. UTF-8로 먼저 열고, 실패하면 CP949로 다시 엽니다.

## 한계

- **라이브러리**: jQuery 같은 라이브러리나 `.min.js`는 함수가 수천 개라 잡음만 늘어납니다. 파일 이름(`*.min.js`, `jquery*`, `bootstrap*` …)과 한 줄 길이로 골라내고, 이름만 적습니다.
- **글자 수**: 화면이 많으면 20000자(`MAX_TEXT`)를 넘습니다. 화면마다 요약 길이에 상한을 두고, 넘으면 "나머지 N개 화면 생략"이라고 적습니다.
- **추측하지 않는 것**: 조립한 주소, 동적으로 붙인 이벤트, 빌드된 SPA 번들은 단일 HTML 때와 마찬가지로 파악하지 못합니다.

## 결정할 것: 이미지

zip 안의 이미지(화면 시안, 아이콘)를 Agent에 보낼지 정해야 합니다.

- **A. 이름만 적기**: 권장합니다. 가볍고, 아이콘 같은 잡음이 없습니다.
- **B. HTML이 실제로 쓰는 큰 이미지만 몇 장 보내기**: 예를 들어 3장까지 보냅니다. 지금 이미지 첨부와 같은 경로(`SmChatService`의 media)를 타므로 구현은 되지만, 대화 한 번의 비용이 커집니다.

## 고칠 곳

- **`SmAttachmentService.java`**: `TYPES`에 `html`·`htm`·`zip`을 추가하고, `extract()`에서 형식별로 새 추출기를 부르게 합니다.
- **새 범용 클래스 두 개** (SM을 모르게 만듭니다):
  - `HtmlScreenExtractor`: HTML 한 장과 "함수 이름 → 본문" 표를 받아 화면 요약을 만듭니다.
  - `WebBundleReader`: zip을 안전하게 읽고 HTML과 JS를 이어 위 추출기를 부릅니다.
- **`dstone-ai-engine/pom.xml`**: jsoup을 추가합니다.
- **`sm-request-interview-agent.md`**: `attachments.content` 설명을 한 줄 고칩니다.
- **단위 테스트**: 버튼 → 다른 js의 함수 → 주소 추적, zip slip, 크기 상한, CP949 이름을 확인합니다. 테스트용 zip은 테스트 안에서 만듭니다.

HTML 단일 파일과 zip을 한 번에 구현할까요? 이미지는 A(이름만)로 시작하는 쪽을 권합니다.

---

## 질문

응 구현해줘.

---

## 답변

구현에 들어가기 전에 관련 코드(첨부 서비스, pom, 패키지 구조, 테스트 위치)를 먼저 확인하겠습니다.

---

## 답변

참고할 로직을 확인했습니다. 다음으로 첨부가 요청 문서에 어떻게 쓰이는지와 화면 안내 문구를 확인하겠습니다.

---

## 답변

화면 쪽은 형식 제한이 없어 고칠 필요가 없습니다. 문서에 첨부 형식이 적힌 곳을 찾겠습니다.

---

## 답변

문서 위치(`docs/09` 779줄)를 확인했습니다. DB 칸 크기도 확인하겠습니다.

---

## 답변

pom의 의존성 쓰는 방식과 테스트 실행 설정을 확인하겠습니다.

---

## 답변

jsoup은 아직 없으니 pom에 추가하고, 범용 클래스 세 개를 `net.dstone.ai.common.webpage` 패키지에 만들겠습니다.

---

## 답변

이제 스크립트를 글자로만 읽어 함수 정의와 이벤트 연결을 모으는 `ScriptIndex`를 작성합니다.

---

## 답변

`ScriptIndex`가 끝났습니다. 다음은 화면 한 장을 요약하는 `HtmlScreenReader`입니다.

---

## 답변

다음은 zip을 안전하게 읽고 화면과 스크립트를 잇는 `WebBundleReader`입니다.

---

## 답변

Now SmAttachmentService and the shared character-limit constant.

---

## 답변

본 코드 연결을 마쳤습니다. 이제 단위 테스트를 작성합니다(테스트용 zip은 테스트 안에서 만듭니다).

---

## 답변

6개 테스트가 모두 통과했습니다. 코드 정리(`Arrays` import, 람다 여부 점검)를 하고 다시 확인하겠습니다.

---

## 답변

`Sm*Test` 패턴에 Workflow 테스트(`SmCompileCheckTest`)까지 걸렸습니다. 이번 변경이 원인인지 가리기 위해, 변경을 잠시 빼고 같은 테스트를 돌려 보겠습니다.

---

## 답변

Agent 정의를 고쳤습니다. 정의 파일 검증 테스트가 있는지 보고 돌려 보겠습니다.

---

## 답변

정의 검증도 통과했습니다. 문서를 고치겠습니다. 패키지 목록 문서에 `common` 하위 패키지가 적혀 있는지 먼저 봅니다.

---

## 답변

구현을 마쳤습니다. 이제 요청서에 HTML 한 장이나, HTML·스크립트·CSS·그림을 묶은 zip을 첨부할 수 있습니다. 서버는 스크립트를 실행하지 않고 글자로만 읽어 화면별 기능 요약을 만듭니다. `sm-request-interview-agent`는 이 요약을 첨부 내용으로 받습니다.

## 결과 예시 (테스트에서 나온 실제 출력)

```
화면 묶음(zip): HTML 2개, 스크립트 4개, CSS 1개, 그림 1개
[order/list.html] 주문 목록 / 주문 조회
읽은 스크립트: order/js/common.js, order/js/list.js
라이브러리(읽지 않음): jquery-3.7.1.min.js
화면을 열 때: → fnInit() [order/js/list.js] · 부름 gfnAjax() [order/js/common.js] · 주소 /order/codes.do
입력:
- 주문일자 (orderDate, 날짜, 필수)
- 거래처 (custCd, 고름, 선택: A상사/B물산)
숨은 값: tranId=ORD0100
동작:
- [조회] 버튼(#btnSearch) 클릭 → fnSearch() [order/js/list.js] · 부름 gfnAjax() [order/js/common.js] · 주소 /order/list.do · 알림 "주문일자를 입력하세요."
- [상세] 버튼(#btnDetail) 클릭 → 화면 이동 order/detail.html
[order/detail.html] 주문 상세
- [저장] 버튼(#btnSave) 클릭 → 폼 제출 frmOrder(POST /order/save.do) · 확인 "저장하시겠습니까?"
```

## 바꾼 파일

| 파일 | 내용 |
|---|---|
| `dstone-ai-engine/pom.xml` | jsoup 1.22.2 추가 |
| `common/webpage/ScriptIndex.java` (새 파일) | JS에서 함수 정의와 이벤트 연결(`$('#id').on/click`, `addEventListener`, 위임 방식, 변수에 담은 요소, `$(function(){})`)을 찾습니다. 다른 파일의 함수까지 4단계를 따라가 주소, 이동 화면, 폼 제출, confirm·alert 문구를 모읍니다 |
| `common/webpage/HtmlScreenReader.java` (새 파일) | 화면 한 장을 요약합니다. 입력 칸의 이름표는 label → 앞 칸의 `th` → placeholder 순으로 찾습니다. 숨은 값, 동작, 폼, 표 머리글, 링크도 적습니다 |
| `common/webpage/WebBundleReader.java` (새 파일) | zip을 디스크에 풀지 않고 읽습니다. `<script src>`는 화면 위치 기준으로 찾고, 6000자 상한 안에 맞춥니다 |
| `sm/request/SmAttachmentService.java` | `html`·`htm`·`zip` 형식을 받고, `extract()`에서 화면 요약을 만들게 했습니다 |
| `sm/chat/SmChatService.java` | `PROMPT_ATTACHMENT_CHARS`(6000자)를 public으로 바꿔 요약 길이 기준으로 함께 씁니다 |
| `sm-request-interview-agent.md` | 1.3.0. 첨부 내용(`attachments.content`) 설명 한 줄만 고쳤습니다 |
| `docs/09` 8.8절 첨부, 패키지 표 / `.claude/docs/ai-engine-packages.md` | 반영했습니다 |

새 클래스 세 개는 SM이나 특정 화면을 모르는 범용 코드라서 `common.webpage`에 두었습니다.

**보안·자원 보호**
- `../` 같은 안전하지 않은 경로와 zip 안의 zip은 건너뜁니다.
- 실제로 읽은 크기에 상한을 둡니다: 파일 하나 2MB, 전체 30MB.
- 라이브러리와 `.min.js`는 읽지 않습니다.
- Windows에서 만든 한글 이름 zip(CP949)도 읽습니다.

## 확인 결과

- `WebBundleReaderTest` 6개가 모두 통과했습니다. 파일을 건너가는 추적, 주석과 조립한 주소 제외, CP949 이름, 크기 상한, 경로 탈출 차단, 글자 수 상한을 확인합니다.
- `net.dstone.ai.sm` 테스트와 `DefinitionBootTest`(Agent 정의 검증)도 통과했습니다.
- `SmCompileCheckTest`는 1건이 실패합니다. 이번 변경을 빼고 돌려도 똑같이 실패하므로 원래 있던 문제입니다.

## 아직 안 한 것

- **실제 화면에서는 확인하지 못했습니다.** 반영하려면 ai-engine을 다시 빌드해 띄워야 합니다. 지금 testB2bApp에서 쓰는 엔진은 Windows 쪽(8081)이라 그쪽도 다시 배포해야 합니다.
- **커밋하지 않았습니다.**
- **이미지**: 말씀하신 대로 zip 안의 그림은 이름만 적고 Agent에 보내지 않습니다.

---

## 질문

커밋 푸시해줘.

---

## 답변

커밋하고 `main`에 푸시했습니다. 커밋은 `2808bd28` "업무 요청 첨부로 화면(HTML, zip)을 받아 기능을 요약한다"입니다.

이번에 바꾼 파일만 커밋에 넣었습니다. 새 클래스 세 개와 테스트, `pom.xml`, `SmAttachmentService`·`SmChatService`, Agent 정의, 문서 두 개입니다.

실제 엔진에는 아직 반영되지 않았습니다. 쓰려면 ai-engine을 다시 빌드해 띄워야 하고, testB2bApp에서 쓰는 Windows 쪽 엔진(8081)도 다시 배포해야 합니다.

---

## 질문

<pasted_content id="f26a">
2026-12-03 14:05:29  WARN [org.springframework.web.servlet.mvc.support.DefaultHandlerExceptionResolver] Resolved [org.springframework.web.multipart.MaxUploadSizeExceededException: Maximum upload size exceeded]

이 오류 확인해줘
</pasted_content id="f26a">

---

## 답변

고쳤습니다. `resolve-lazily`는 ai-engine 전체에 적용되므로, 파일을 받는 다른 컨트롤러가 영향을 받는지 확인하겠습니다.

---

## 답변

파일을 받는 곳은 SM 하나뿐이라 다른 화면에는 영향이 없습니다. 컴파일과 SM 테스트를 돌려 보겠습니다.

---

## 답변

테스트와 JS 문법 검사를 모두 통과했습니다. 문서의 설정 표에도 반영하겠습니다.

---

## 답변

업무 요청 화면에서 10MB 상한(`spring.servlet.multipart.max-file-size: 10MB`)을 넘는 파일을 올려서 난 오류입니다. 서버는 정상적으로 거절했습니다. 문제는 화면에 원인이 제대로 보이지 않는다는 점이었습니다.

로그를 보면 이 오류는 `SmController`의 처리기("파일이 너무 큽니다.")가 아니라 Spring 기본 처리기(`DefaultHandlerExceptionResolver`)가 받았습니다. Spring이 업로드 파일을 컨트롤러에 들어가기 전에 미리 읽기 때문에, 컨트롤러 안의 `@ExceptionHandler`까지 오지 못한 것입니다. 그래서 응답이 내용 없는 413으로 나갔고, 화면에는 "처리하지 못했습니다(413)."만 보였을 것입니다. 파일이 아주 크면 서버가 받다 말고 연결을 끊어 "Failed to fetch"가 보였을 수도 있습니다.

지난 작업에서 zip을 받게 했으니, 그림이 많이 든 화면 묶음 zip이 10MB를 넘었을 가능성이 큽니다. 로그가 Windows 쪽 엔진 것이라 어떤 파일이었는지는 확인하지 못했습니다.

## 고친 내용

| 파일 | 내용 |
|---|---|
| `dstone-ai-engine/conf/application.yml` | `spring.servlet.multipart.resolve-lazily: true`를 추가했습니다. 이제 파일을 컨트롤러 안에서 읽어 `SmController`의 처리기가 오류를 받습니다. 파일을 받는 곳은 SM 업로드 하나뿐이라 다른 기능에는 영향이 없습니다 |
| `SmController.java` | `tooLarge()`의 안내를 "파일이 너무 큽니다. 파일 하나는 10MB까지 올릴 수 있습니다."로 바꿨습니다. `/options` 응답에 `maxFileBytes`를 더했습니다 |
| `sm-request.js` `upload()` | 올리기 전에 크기를 확인합니다. 상한을 넘는 파일은 보내지 않고 "파일 하나는 10MB까지 올릴 수 있습니다: a.zip(14.2MB)"처럼 알립니다. 나머지 파일은 그대로 올립니다 |
| `docs/09` 설정 표 | `resolve-lazily` 줄을 추가했습니다 |

SM 테스트와 `WebBundleReaderTest`는 통과했고, `sm-request.js` 문법 검사도 통과했습니다. 실제 화면에서 큰 파일을 올려 보는 확인은 하지 못했습니다. 반영하려면 엔진을 다시 띄워야 하고, Windows 쪽 엔진에도 다시 배포해야 합니다. 이번 수정은 아직 커밋하지 않았습니다.

**결정할 것:** 화면 묶음 zip은 그림 때문에 10MB를 넘기 쉽습니다. 방법은 둘입니다.
- **상한 올리기:** 예를 들어 30MB로 올립니다. `max-file-size`와 `max-request-size`를 같이 올리면 됩니다. 크기는 커도 실제로 읽는 것은 HTML과 JS뿐이라 요약 처리에는 부담이 거의 없습니다.
- **그대로 두기:** 그림을 빼고 묶어 달라고 안내합니다. 요약에 그림은 어차피 이름만 들어갑니다.

상한을 올릴지, 그대로 두고 커밋할지 정해 주세요.

---

## 질문

상한은 20메가로 올려줘.

---

## 답변

첨부 파일 상한을 20MB로 올렸습니다.

**바꾼 곳**
- `dstone-ai-engine/conf/application.yml`: `max-file-size`를 `20MB`로, `max-request-size`를 `21MB`로 바꿨습니다. 같은 설정을 가진 다른 설정 파일(k8s 등)은 없습니다.
- `SmController.java`: 설정값이 없을 때 쓰는 기본값도 `20MB`로 맞췄습니다.
- `docs/09`: 첨부 설명과 설정 표를 `20MB` / `21MB`로 고쳤습니다.

화면의 크기 확인과 "몇 MB까지" 안내 문구는 설정값을 그대로 읽습니다. 그래서 따로 고칠 필요 없이 20MB로 나옵니다.

zip을 요약할 때 실제로 읽는 양의 상한(파일 하나 2MB, 전체 30MB)은 그대로 두었습니다. 읽는 것은 HTML과 JS뿐이라 20MB짜리 zip이어도 충분합니다.

반영하려면 엔진을 다시 띄워야 합니다. Windows 쪽 엔진(8081)이 쓰는 `conf/application.yml`에도 같은 값이 들어가야 합니다. 앞의 413 수정까지 포함해 아직 커밋하지 않았습니다.

---

## 질문

커밋 푸시해줘.

---

## 답변

커밋하고 `main`에 푸시했습니다. 커밋은 `452aed82` "업무 요청 첨부 상한을 20MB로 올리고, 넘으면 화면에 이유를 알린다"입니다.

이 커밋에는 상한을 20MB로 올린 변경과, 상한을 넘었을 때 화면에 이유가 보이게 한 413 수정이 함께 들어갔습니다. 바뀐 파일은 `application.yml`, `SmController.java`, `sm-request.js`, `docs/09`입니다.

엔진은 아직 다시 띄우지 않았습니다. 반영하려면 ai-engine을 다시 빌드해 띄워야 하고, Windows 쪽 엔진(8081)도 다시 배포해야 합니다.
