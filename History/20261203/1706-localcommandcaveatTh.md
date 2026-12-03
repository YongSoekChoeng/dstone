# localcommandcaveatTh

> 생성일시: 2026-12-03 17:06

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

---

## 질문

This session is being continued from a previous conversation that ran out of context. The summary below covers the earlier portion of the conversation.

<system-reminder>
<tools-used-before-summary>Bash, Edit, Read, Write</tools-used-before-summary>
</system-reminder>
Summary:
1. Primary Request and Intent:
   - The first question was whether `sm-request-interview-agent` cannot take HTML attachments. Answer: `SmAttachmentService.TYPES`, the extension whitelist, refused them. The agent itself does not care about the format.
   - Next, the user asked about parsing an attached HTML's functions (button clicks, etc.) and later about reading a zip of HTML, CSS, images and JS so the scripts' functions are read too. The user said "응 구현해줘" and it was implemented, with image option A: images in a zip are listed by name only.
   - "커밋 푸시해줘": done.
   - The user pasted a log of `MaxUploadSizeExceededException` ("이 오류 확인해줘"). It was investigated and fixed.
   - "상한은 20메가로 올려줘": done.
   - "커밋 푸시해줘": done.
   - Standing user rules (from CLAUDE.md and memory):
     - Respond in Korean.
     - No Java lambdas or method references.
     - No Lombok.
     - Javadoc descriptions go inside `<pre>`.
     - Friendly, plain Korean comments.
     - Generic tools and classes must not know any particular Workflow or app.
     - Work only in /app/dstone.
     - Do not rebuild a running jar in place.
     - Never store or log secrets.
     - Do not mention the eval-case feature.
     - When reporting changes, say which file and which part.

2. Key Technical Concepts:
   - Spring Boot 4 / Java 21. dstone-ai-engine is in the SM package `net.dstone.ai.sm`. The engine must not know SM.
   - jsoup is used for static HTML parsing.
   - Scripts are read as text only and never executed. The analysis covers:
     - function definitions (`function f(`, `a.b = function(`, `f: function(`, arrows)
     - event bindings (`$(sel).on/click/...`, `addEventListener`, delegated, aliases, `$(function(){})`, `window.onload`)
     - traces of calls up to depth 4, collecting quoted URLs, page navigation, form submit, and confirm/alert texts
   - Concatenated literals (`'/a/' + b`) and comments are ignored. The nonCode mask is borrowed from dstone-knowledge `ScriptFunctions`.
   - Zip handling:
     - entries are read in place, not extracted
     - unsafe paths and nested archives are skipped
     - caps on bytes actually read: 2MB per file, 30MB in total
     - entries are capped at 5000 and pages at 30
     - entry names fall back from UTF-8 to MS949
     - libraries and `.min.js` are skipped
     - bytes are decoded as UTF-8, falling back to MS949
   - The summary is capped at `SmChatService.PROMPT_ATTACHMENT_CHARS`, 6000 characters.
   - `spring.servlet.multipart.resolve-lazily: true` lets the controller's `@ExceptionHandler(MaxUploadSizeExceededException)` work. Without it the exception happens in DispatcherServlet before the handler, and DefaultHandlerExceptionResolver returns a 413 with no body.

3. Files and Code Sections:
   - `dstone-ai-engine/pom.xml`: added the dependency `org.jsoup:jsoup:1.22.2` with a comment.
   - New file `dstone-ai-engine/src/main/java/net/dstone/ai/common/webpage/ScriptIndex.java`:
     - Public API:
       - `add(String name, String text, boolean showName)`
       - `getBindings()` and `hasFunctions()`
       - `traceCode(String)`, `traceBinding(Binding)`, `traceCall(String)`
       - `static isAddress(String)` and `isPage(String)`
       - constant `LOAD = "(load)"`
     - `Trace` holds the sets `direct`, `deeper`, `urls`, `pages`, `submits`, `confirms`, `alerts` and `missing`, each capped at 8.
     - `lookup` tries the exact name, then the dotted tail, then the last segment if it is unique.
     - At depth 0, a call to an unknown function that is not built in goes into `missing`. The `BUILT_IN` set covers keywords, browser/jQuery names, Math, JSON, etc.
     - Nested binding bodies are masked in `collect`.
   - New file `.../common/webpage/HtmlScreenReader.java`:
     - `summarize(String path, Document doc, ScriptIndex scripts, List<String> notes)` writes these lines:
       - headline `[path] title / h1..`
       - `화면을 열 때:`
       - `입력:` (label via label[for] → wrapping label → th before the td → dt → placeholder/title/aria-label; radio/checkbox grouped by name)
       - `숨은 값:`
       - `동작:` (inline `on*` attributes, `javascript:` hrefs, bindings mapped through `doc.select(selector)`; a selector matching more than 5 elements is written once on its own line; a submit button with no handler shows `→ 폼 제출 form(action)`)
       - `폼:`, `표:`, `링크:`
     - `describe(trace)` joins parts with " · " and puts "→ " in front when there are no direct calls.
   - New file `.../common/webpage/WebBundleReader.java`:
     - `summarizeHtml(String fileName, byte[] bytes, int maxChars)` and `summarizeZip(File file, int maxChars) throws IOException`.
     - The zip header line is `화면 묶음(zip): HTML n개, 스크립트 n개, CSS n개, 그림 n개`, followed by image names and skipped entries.
     - It strips a common top folder and sorts pages with index/main first.
     - `<script src>` is resolved relative to the page, rooted, or by a unique suffix match.
     - Notes lines: 읽은 스크립트 / 라이브러리(읽지 않음) / 묶음에 없는 스크립트 (for a single HTML: 같이 올리지 않은 스크립트(HTML과 스크립트를 zip으로 묶어 올리면 함께 읽음)) / 외부 스크립트.
     - Each page gets a budget of max(1200, remaining / pages). Overflow ends with `…나머지 화면 N개는 생략: ...`. `cutLines` adds `…(나머지는 생략)`.
     - Package-visible static helpers: `safePath`, `normalize`, `open`, `isLibrary`, `decode`, `cutLines`.
   - `dstone-ai-engine/src/main/java/net/dstone/ai/sm/request/SmAttachmentService.java`:
     - TYPES now includes `html` and `htm` → `text/html`, and `zip` → `application/zip`.
     - The rejection message is now "...글자 파일, 화면(HTML, zip)만 올릴 수 있습니다."
     - The method is now `extract(File file, String mediaType, String fileName)`. It calls WebBundleReader with `SmChatService.PROMPT_ATTACHMENT_CHARS` and catches `IOException | RuntimeException`.
   - `dstone-ai-engine/src/main/java/net/dstone/ai/sm/chat/SmChatService.java`: `public static final int PROMPT_ATTACHMENT_CHARS = 6000;` now has a comment.
   - `dstone-ai-engine/conf/definitions/agents/sm/sm-request-interview-agent.md`: version 1.3.0 with a history comment. The `attachments.content` description now explains the screen summary.
   - `dstone-ai-engine/src/test/java/net/dstone/ai/common/webpage/WebBundleReaderTest.java`: 6 tests:
     - single HTML
     - tracing across files in a zip
     - CP949 entry names
     - an oversized script plus an unsafe path
     - the character limit
     - `safePath`
   - `dstone-ai-engine/src/main/java/net/dstone/ai/sm/api/SmController.java`:
     - new field `@Value("${spring.servlet.multipart.max-file-size:20MB}") private DataSize maxFileSize;`
     - `options` now returns `maxFileBytes`
     - `tooLarge()` returns 400 with "파일이 너무 큽니다. 파일 하나는 " + toMegabytes() + "MB까지 올릴 수 있습니다."
   - `dstone-ai-engine/conf/application.yml`: `max-file-size: 20MB`, `max-request-size: 21MB`, and `resolve-lazily: true`, with a comment.
   - `dstone-ai-engine/src/main/resources/static/ai/assets/js/sm-request.js`: `upload()` drops files larger than `options.maxFileBytes` and calls `Sm.fail(new Error("파일 하나는 NMB까지 올릴 수 있습니다: name(x.xMB)"))`. It returns early if no files are left.
   - Docs:
     - `docs/09.dstone-ai-engine.md`: the 8.8 attachment bullet (20MB, screen summary details), a `common.webpage` row in the package table, and the settings table (20MB/21MB, `resolve-lazily` row).
     - `.claude/docs/ai-engine-packages.md`: a `common.webpage` row.

4. Errors and fixes:
   - First test run:
     - The test put the detail page at the wrong path (order/order/detail.html). Fixed to myapp/order/detail.html.
     - `javascript:fnBack()` with no definition printed "(하는 일을 찾지 못함)". I added missing-function tracking for depth-0 calls that are not built in.
     - Lines with no direct call read badly. `describe` now prefixes "→ ".
   - `SmCompileCheckTest` fails, and it fails the same way with my changes stashed, so it was already failing.
   - The 413 with no message: fixed with resolve-lazily, the limit message, and the front-end pre-check.
   - Multipart is used only in SmAttachmentService, so resolve-lazily affects nothing else.

5. Problem Solving:
   - Verified:
     - `WebBundleReaderTest` passes.
     - `net.dstone.ai.sm.*Test` passes.
     - `DefinitionBootTest` passes; the agent definition loads.
     - `sm-request.js` parses (Function syntax check).
   - Not verified in the real UI. The engine needs a rebuild and restart. The Windows-side engine on 8081, used for testB2bApp, needs a redeploy and its `conf/application.yml` must carry the same values.

6. All user messages:
   - "sm-request-interview-agent 에이전트가 html 형식의 첨부는 못받는건가?"
   - "html 을 고객요청서의 첨부파일로 받아서 해당 html 의 기능(버튼클릭 등)을 파싱해내는 기술을 적용할 수는 없는건가?"
   - "그리고  html 과 사용하고 있는 자원(css, 이미지등)을 묶은 zip 파일을 풀어서 스크립트의 기능도 함께 파악하는 기능은 구현 가능할까?"
   - "응 구현해줘."
   - "커밋 푸시해줘."
   - (pasted) "2026-12-03 14:05:29  WARN [org.springframework.web.servlet.mvc.support.DefaultHandlerExceptionResolver] Resolved [org.springframework.web.multipart.MaxUploadSizeExceededException: Maximum upload size exceeded] 이 오류 확인해줘"
   - "상한은 20메가로 올려줘."
   - "커밋 푸시해줘."

7. Pending Tasks:
   - None. Everything asked for is committed and pushed:
     - 2808bd28 "업무 요청 첨부로 화면(HTML, zip)을 받아 기능을 요약한다"
     - 452aed82 "업무 요청 첨부 상한을 20MB로 올리고, 넘으면 화면에 이유를 알린다"
   - `main` is in sync with `origin/main`.

8. Current Work:
   - The last request was "커밋 푸시해줘." for the 413 fix and the 20MB limit. Commit 452aed82 covers `docs/09`, `conf/application.yml`, `SmController.java` and `sm-request.js`. It was pushed, and git status shows `## main...origin/main`.

9. Optional Next Step:
   - None required. If reporting, tell the user in Korean:
     - the commit and push are done (452aed82)
     - the change takes effect only after an engine rebuild/restart, including the Windows 8081 engine and its conf

If you need specific details from before compaction (like exact code snippets, error messages, or content you generated), read the full transcript at: /home/jysn007/.claude/projects/-app-dstone/7199e361-e90e-4c10-b0db-e770bce4257d.jsonl
Continue the conversation from where it left off without asking the user any further questions. Resume directly — do not acknowledge the summary, do not recap what was happening, do not preface with "I'll continue" or similar. Pick up the last task as if the break never happened.

The messages after this summary are the most recent messages from before compaction, kept verbatim. The summary was written without seeing them, so something it says has not happened yet may already have happened in them.

---

## 질문

이행아이디 b48716d5-c230-4f24-b996-1673b341ed07 추적좀 해줘. 오래걸려.

---

## 답변

실행 기록 DB에서 이 실행이 어디서 시간을 썼는지 찾아보겠습니다.

---

## 답변

비밀번호는 화면에 찍지 않고 바로 접속에만 씁니다.

---

## 답변

15:27:10 이후로 다음 step에서 4분째 머물러 있습니다. 어떤 step인지 정의에서 확인합니다.

---

## 답변

설계서 파일이 없으니 지금은 아키텍처 설계 step(`sm-architect-agent`)이 돌고 있습니다. Windows 엔진 로그에서 이 Agent의 LLM·Tool 호출을 봅니다.

---

## 답변

이 실행은 멈춘 게 아니라 아키텍처 설계 step(`sm-architect-agent`)에서 느려지고 있습니다. 가장 큰 원인은 LLM 한 번이 3분 넘게 답 없이 생각만 하다 버려진 것입니다. 15:31:58에 마지막으로 봤을 때도 실행 상태는 RUNNING이었고, heartbeat도 계속 갱신되고 있었습니다.

**흐름** (실행 기록 DB `ai_workflow_execution_step_history`)
| 시각 | step | 걸린 시간 |
|---|---|---|
| 15:24:22 ~ 15:25:40 | 요구사항 분석 검토·영향도 문서 손질 | 약 1분 20초 |
| 15:27:10 | 영향도 분석 승인 (arch1) | 사람 대기 |
| 15:27:10 ~ 지금 | 아키텍처 설계(`sm-architect-agent`) | 4분 넘게 진행 중, 아직 설계서(`03-1.design.md`) 없음 |

**아키텍처 설계 step의 LLM 호출** (Windows 엔진 로그 `D:/AppHome/framework/dstone/LOGS/dstone-ai-engine/execution/execution.log`)
| 회차 | 시간 | 출력 토큰 | 내용 |
|---|---|---|---|
| 1~4 | 각 2~5초 | 100~800 | 참고 파일 읽기 |
| **5** | **186초** | **60,000 (한도)** | **답도 Tool 호출도 없이 출력 한도까지 생각만 함** |
| 6 | 25초 | 4,448 | 엔진이 5회차를 버리고 다시 부름(`RunawayRetryAdvisor`). 이번엔 `common.js`를 읽음. 앞 라운드 추론 글이 17,548자였음 |
| 7 | 15:30:55에 보냄 | | 15:31:58에 봤을 때 1분 넘게 응답 대기 중 |

오늘 오전에 같은 Agent가 돈 두 번은 회차마다 1~25초였습니다. 이번 실행만 5회차에서 3분이 날아갔습니다.

**원인**
- 모델은 OpenRouter의 `qwen/qwen3.8-27b`이고, 이 Agent는 `reasoning: high`로 되어 있습니다(`conf/definitions/agents/sm/sm-architect-agent.md` 15줄).
- 출력 상한은 `max-tokens: 60000`입니다(Windows 쪽 `conf/application.yml` 127줄, `spring.ai.openai.chat.options`). 추론이 맴돌기 시작하면 이 상한을 다 채울 때까지 3분가량 끊기지 않습니다.
- 곁가지로, 2회차에서 Agent가 "경로가 다릅니다"라며 파일 목록을 다시 읽었습니다(실제 경로는 `src/src/main/...`). 영향도분석서의 파일 경로가 실제 소스 위치와 달라서 생긴 일로 보입니다. 다만 몇 초짜리라 느려진 원인은 아닙니다.
- 영향도 단계의 `readMarkdownSection`이 "'참고 기능' 제목이 없다"며 실패한 기록도 있습니다. 이건 원래 계속 진행하게 되어 있는 step이라 이번 지연과는 관계없습니다.

**줄이는 방법** (모두 범용 설정이고, 이 Workflow 전용 처리가 아닙니다)
1. `openai` `max-tokens`를 60000에서 16000 정도로 낮춥니다. 맴도는 라운드가 3분이 아니라 50초 안에 끊기고, 엔진이 바로 다시 부릅니다. 정상 라운드 가운데 가장 많이 쓴 것이 약 12,500토큰(오전 실행 7회차, 설계서를 쓴 라운드)이라 16000이면 여유가 있습니다.
2. 아키텍처 설계 Agent의 `reasoning`을 `high`에서 `medium`으로 낮춥니다. 추론 글 자체가 짧아집니다.

7회차가 끝나는지 계속 지켜볼까요? 아니면 1번 설정부터 바꿀까요?

---

## 질문

답도 툴호출도 없이 출력한도까지 생각만 한다 라는게 정상은 아닌거지?

---

## 답변

네, 정상이 아닙니다.

**정상 라운드는 둘 중 하나로 끝납니다.** Tool을 부르거나("이 파일을 읽겠다"), 최종 답(설계서)을 내놓습니다. 생각(reasoning)은 그중 하나를 정하기 위한 준비 단계일 뿐입니다. 이번 5회차는 186초 동안 60,000토큰을 쓰고도 아무것도 정하지 못한 채 상한에 걸려 잘렸습니다. 모델이 추론하다 같은 고민을 맴돈 것으로 보입니다. 다만 버린 라운드의 글은 로그에 남지 않아서 정말 반복이었는지까지는 확인하지 못했습니다.

**드물게 일어나는 일입니다.** Windows 엔진의 현재 로그와 백업 로그에 남아 있는 LLM 호출 3,401회 가운데 이렇게 끝난 것은 2번입니다.
- 2026-11-29 16:25 `sm-auto-fix-agent`
- 오늘 15:30 `sm-architect-agent`

엔진도 이 경우를 고장으로 봅니다. 그래서 `RunawayRetryAdvisor`가 그 라운드를 버리고 한 번 다시 부르게 되어 있고, 이번에도 6회차에서 정상으로 돌아왔습니다.

**잘 일어나는 조건**
- 270억 매개변수 정도의 작은 오픈 모델(qwen3.8-27b)에 추론을 `high`로 걸었을 때
- 입력이 길 때. 이번 5회차는 36,000토큰이었고, 파일을 여러 개 읽은 직후였습니다.

**문제가 커진 부분**
막을 방법은 사실상 없지만, 일어났을 때 3분을 날린 건 출력 상한 60,000이 너무 커서입니다. 정상 라운드는 많아야 12,500토큰 정도라 상한을 16,000 정도로 낮추면 같은 일이 생겨도 1분 안에 끊고 다시 부릅니다. 앞서 말한 1번 방법이 이것입니다.

---

## 질문

응 그거 적용해줘.

---

## 답변

잠깐 멈추겠습니다. 앞서 드린 숫자가 틀렸습니다. 그리고 같은 일이 한 번 더 일어났습니다.

---

## 답변

아직 적용하지 않았습니다. 확인해 보니 제가 앞서 드린 근거가 틀렸고, 16000으로 낮추면 정상 작업이 깨집니다.

**제 실수: 정상 라운드도 16,000토큰을 넘습니다**
"정상 라운드는 많아야 12,500토큰"이라고 했는데, 오전 실행 하나만 보고 한 말이었습니다. 로그 전체 3,400회를 다시 세어 보니 다음과 같습니다.
- 16,000토큰을 넘은 정상 라운드가 11번 있었습니다.
- 가장 큰 것은 39,915토큰입니다(`sm-developer-agent`, 오늘 08:56, `copyFileWithReplace` 호출).
- 아키텍처 설계 Agent가 설계서를 쓰는 라운드도 31,362토큰까지 갔습니다(12-02 17:14, `writeFile`).

상한을 16000으로 두면 이 라운드들이 잘려 실패합니다. 정상 라운드를 지키려면 상한이 4만 이상이어야 하는데, 그러면 60000에서 줄어드는 시간이 맴도는 라운드 한 번에 1분 남짓뿐입니다.

**같은 자리에서 한 번 더 맴돌았습니다**
지켜보던 7회차도 15:34:27에 212초 동안 60,000토큰을 쓰고 답 없이 끝났습니다. 그래서 엔진이 아키텍처 설계 Agent를 처음부터 다시 부르고 있습니다(재시도 1/2). 15:34:41에는 다시 파일을 읽는 중이었습니다.

두 번 모두 참고 파일을 다 읽은 직후, 설계서를 쓰기 직전에 일어났습니다. 그러니 운 나쁜 한 번이 아니라 이 입력에서 되풀이되는 현상입니다. 11-19에 영향도 분석 Agent(`sm-analyze-impact-agent`)가 겪은 일과 모양이 같습니다. 그때는 모델이 문서 전체를 머릿속(추론)에서 먼저 써 보고 규칙과 대조하기를 반복했습니다(`.claude/docs/ai-engine-tuning.md` 12줄). 상한을 낮춰도 맴도는 게 빨리 끊길 뿐 고쳐지지는 않습니다.

**대신 할 수 있는 것** (모두 `conf/definitions/agents/sm/sm-architect-agent.md`)
1. **추론 수준 낮추기:** `reasoning: high`를 `medium`으로 바꿉니다(15줄). 한 줄이라 가장 간단하고, 머릿속에서 길게 써 보는 일이 줄어듭니다. 다만 설계 품질이 조금 떨어질 수 있습니다.
2. **영향도 분석 Agent와 같은 저장 규칙 넣기:** 영향도 분석 Agent에는 "머릿속에서 초안을 쓰거나 규칙을 다시 확인하지 말고, `writeFile`로 바로 저장한 뒤 `editFileTexts`로 고친다"는 절을 넣었습니다. 아키텍처 설계 Agent는 `editFileTexts`를 쓸 수 있지만 이 절이 없습니다.
3. **상한을 45000으로 낮추기:** 정상 라운드는 지키면서 맴도는 라운드를 조금 일찍 끊습니다. 효과는 작습니다.

저는 2번을 권합니다. 영향도 분석 Agent에서 같은 증상에 썼던 방법이고, 추론 수준을 건드리지 않습니다. 어느 쪽으로 할까요?

---

## 질문

2번을 적용해줘.

---

## 답변

영향도 분석 Agent에 넣었던 저장 규칙이 지금은 Agent 파일에 없습니다. 공용 Skill로 옮겨졌는지 확인합니다.

---

## 답변

2번은 적용하지 않았습니다. 확인해 보니 이 규칙은 아키텍처 설계 Agent(`sm-architect-agent`)에 이미 들어가 있었고, 그런데도 맴돌았습니다. "아키텍처 설계 Agent에는 이 절이 없다"는 제 말이 틀렸습니다. 같은 규칙을 한 번 더 넣어도 효과가 없을 것으로 봅니다.

**확인한 것**
- 영향도 분석 Agent에 넣었던 "[저장하는 법]"은 그 뒤 공용 Skill `conf/definitions/skills/sm/document-writing/SKILL.md`의 "## 저장하는 법"으로 옮겨져 있습니다. 내용은 "머릿속에서 문서를 미리 써 보거나 다시 점검하지 말고 바로 writeFile을 부른다"입니다.
- 아키텍처 설계 Agent는 이 Skill을 `skills.preload`로 늘 받습니다(`sm-architect-agent.md` 53줄).
- 이번 실행에서 아키텍처 설계 Agent에 보낸 요청 로그에도 이 문장이 들어 있었습니다.

**지금 상황**
처음부터 다시 부른 2차 시도의 6회차가 15:34:41에 나갔습니다. 15:37:33에 봤을 때 3분 가까이 응답이 없었고, 설계서도 아직 없습니다. 같은 지점(참고 파일을 다 읽은 직후)이라 세 번째로 맴돌고 있을 가능성이 큽니다. 2차 시도까지 실패하면 이 step은 실패로 끝납니다(`maxAttempts: 2`).

**다음에 할 수 있는 것**
1. **추론 수준 낮추기:** `sm-architect-agent.md` 15줄의 `reasoning: high`를 `medium`으로 바꿉니다. 프롬프트 규칙으로는 막지 못했으니, 직접 손댈 수 있는 것 중에서는 이게 가장 효과를 기대할 만합니다.
2. **맴돈 내용을 남기게 엔진 고치기:** 버린 라운드는 지금 로그에 아무것도 남지 않아서, 모델이 무엇을 맴도는지 모른 채 처방하고 있습니다. `RunawayRetryAdvisor`가 버리는 라운드의 추론 글 끝부분을 LLM 로그 폴더에 남기게 하면 원인을 보고 고칠 수 있습니다. 범용 엔진 변경이고, 이번 실행에는 바로 효과가 없습니다.

1번으로 이번 요청을 먼저 통과시키고, 2번으로 원인을 볼 수 있게 해 두기를 권합니다. 1번은 Windows 엔진이 정의를 다시 읽어야 반영되고, 이번 실행에서는 아키텍처 설계 step을 다시 돌려야 적용됩니다.

어떻게 할까요?

---

## 질문

도대체 이런 불안정한 현상은 어디서 비롯되는 거야? 모델의 문제인거야? 아니면 엔진의 문제인거야?

---

## 답변

근본은 **모델**입니다. 그런데 매번 같은 자리에서 일어나는 건 **입력**이 방아쇠를 당기기 때문으로 보이고, 한 번 일어났을 때 피해를 키우는 건 **엔진**입니다. 셋이 겹쳐 있습니다.

**1. 모델: 맴도는 성질 자체는 모델에서 나옵니다**
- 추론형 모델은 생각을 끝내고 "Tool을 부를지, 답할지"를 스스로 정해야 합니다. 작은 모델(qwen3.8-27b)에 추론을 `high`로 걸고 입력이 길면(이번 36,000토큰), 결론을 내지 못하고 같은 점검을 되풀이하다 출력 한도까지 가는 일이 알려져 있습니다.
- 엔진은 모델이 무엇을 생각할지에 관여하지 못합니다. 그래서 "답도 Tool 호출도 없이 6만 토큰"을 쓴 주체는 모델입니다.
- 같은 엔진, 같은 Agent로 평소 3,400회 중 2번이었다는 점도 엔진이 늘 일으키는 고장은 아니라는 근거입니다.

**2. 입력: 이번 요청이 Agent 지시의 두 갈래 어디에도 맞지 않습니다** (가장 유력한 방아쇠지만, 아직 확인하지 못했습니다)
- `sm-architect-agent.md`의 [설계하는 법]은 두 경우만 다룹니다.
  - 수정사항: '변경 전'을 그대로 옮기고 '변경 후'를 적는다.
  - 신규기능: 참고 파일을 복사해 이름 바꿈 표를 만든다.
- 이번 영향도분석서(`02.impact.md`)는 제목이 "## 신규기능"입니다. 그런데 결정은 "이미 있는 `catalog.js`를 재사용하고 연결만 한다", "일부 정렬은 고친다", "제외 범위는 '준비 중'으로 처리한다"입니다. 결국 신규도 수정도 아닌, 기존 파일을 재사용하는 일입니다.
- 파일 경로도 어긋납니다. 분석서는 `src/main/...`이라고 적었지만 실제는 `src/src/main/...`이라, Agent가 매번 "경로가 다릅니다"라고 다시 찾았습니다.
- 11-19 영향도 분석 Agent 사례와 모양이 같습니다. 그때도 "신규인데 이미 있음"이라 어느 규칙에도 맞지 않았고, 모델이 문서를 머릿속에서 쓰고 규칙에 대조하기를 반복했습니다. 그때도 그 코드를 지우니 바로 통과했습니다.
- 그래서 매번 같은 지점, 즉 다 읽고 설계서를 쓰기 직전에 맴도는 것으로 봅니다.

**3. 엔진: 피해를 키우고, 원인을 가립니다**
- **같은 입력으로 다시 부릅니다.** 재시도(`RunawayRetryAdvisor`, `maxAttempts: 2`)는 같은 내용을 `temperature: 0.2`로 다시 보냅니다. 입력 때문에 생긴 맴돌기라면 다시 맴돌 가능성이 큽니다. 실제로 이번에 연달아 맴돌았습니다.
- **한도까지 기다립니다.** 출력 상한이 60,000이고 응답을 한꺼번에 받는 방식이라, 맴도는 걸 중간에 알아채지 못하고 한 번에 3분을 씁니다.
- **흔적을 버립니다.** 버린 라운드의 추론 글을 남기지 않아서, 2번이 맞는지 지금은 증명하지 못합니다.

**그래서**
- 모델을 바꾸거나 추론을 낮추면 빈도가 줄어듭니다.
- 입력의 모순(분류, 경로)을 없애면 방아쇠가 사라집니다.
- 엔진을 고치면 같은 일이 생겨도 덜 잃고, 원인을 볼 수 있습니다.

가장 먼저 할 일은 엔진이 버리는 라운드의 추론 글 끝부분을 남기게 하는 것입니다. 그래야 2번 추정을 확인하고, 프롬프트를 고칠지 Workflow를 고칠지 정할 수 있습니다. 진행할까요?

---

## 질문

네가 생각할 때 이런 현상을 피할 수 있을만한 모델이 뭐가 있을까? openrouter 에서 찾을 수 있어야 하고 현재 모델보다 성능을 뛰어나되 폐쇄망 운용이 가능해야 해.

---

## 답변

검색 결과를 정리했습니다. 결론부터 말하면, 이 현상을 **완전히 피하는 모델은 없습니다.** 큰 모델일수록 덜 맴돌 뿐이고, 폐쇄망에서는 모델이 클수록 GPU 부담이 커집니다. 아래 수치는 검색 요약에서 가져온 것이라 출처끼리 어긋나는 것이 있고, 제가 모델 카드 원문까지 확인하지는 못했습니다.

**후보** (모두 OpenRouter에 있고 가중치를 공개한 모델)

| 모델 | 크기(전체/한 번에 쓰는 매개변수) | 라이선스 | 폐쇄망 설치 규모 | 비고 |
|---|---|---|---|---|
| `deepseek/deepseek-v4.1-flash` | 약 552B / 16B (MoE) | MIT | 80GB GPU 여러 장(8장 안팎) | OpenRouter에서 Tool 호출 용도로 가장 많이 쓰임. 중국 모델이라 금융권 심의 부담. 11-21에 잠깐 골랐던 모델 |
| NVIDIA Nemotron 3 Ultra | 550B / 55B | NVIDIA 공개 라이선스 | 80GB GPU 여러 장 | 미국 모델. 오래 도는 Tool 사용 Agent용으로 학습. 검증된 비교 수치는 못 찾음 |
| `openai/gpt-oss-120b` | 117B / 5.1B | Apache 2.0 | 80GB GPU 1장 | 지금 qwen과 같은 규모. 미국 모델. 2025년 8월 모델이라 지금 qwen보다 낫다고 단정하기 어려움 |
| GLM-5.3, Kimi K3.1 Pro | 700B 이상 | 각자 조건이 붙은 라이선스 | 매우 큼 | 성능은 상위권이지만 POC 규모로는 과함 |

**뺀 것**
- **Nemotron 3 Super(120B):** Artificial Analysis 지수가 26으로, 지금 쓰는 Qwen3.8 27B(52)보다 낮습니다. 자체 설치 환경에서 Agent가 맴돈다는 사용자 보고도 있습니다.
- **Qwen3.8 최상위(2.4T) 공개판:** 너무 크고, 라이선스에 매출 조건이 붙습니다.

**제 생각**
- **성능이 확실히 위이면서 폐쇄망이 현실적인 후보:** DeepSeek V4.1 Flash입니다. 한 번에 쓰는 매개변수가 16B라 속도는 지금과 비슷하거나 빠를 것입니다. 대신 전체 가중치를 올릴 GPU가 여러 장 필요하고, 금융권에서는 중국 모델 심의가 걸림돌입니다.
- **심의가 걸림돌이라면:** Nemotron 3 Ultra(미국, GPU 여러 장)나 gpt-oss-120b(미국, GPU 1장)입니다. gpt-oss-120b는 지금보다 낫다는 보장이 없습니다.

**바꾸기 전에 해 볼 비교**
- 엔진은 Agent마다 `model.name`으로 모델을 고를 수 있습니다. 그래서 아키텍처 설계 Agent 하나만 이 후보들로 바꿔서, 오늘 맴돈 바로 그 입력(REQ-20261203-004의 아키텍처 설계 step)을 몇 번씩 돌려 보면 됩니다. 얼마나 자주 맴도는지와 설계서 품질을 실제로 비교할 수 있습니다.
- 앞서 말한 "버린 라운드의 추론 글 남기기"를 먼저 넣어 두면, 비교할 때 모델마다 왜 맴돌았는지도 함께 볼 수 있습니다.

Sources:
- [OpenRouter – Best AI Models for Tool Calling](https://openrouter.ai/collections/tool-calling-models)
- [BenchLM – Best LLMs for Agentic, December 2026](https://benchlm.ai/agentic)
- [BenchLM – LLM Agent Benchmarks (December 2026)](https://benchlm.ai/llm-agent-benchmarks)
- [OpenRouter models compared (October 2026)](https://thefrontierwire.com/articles/openrouter-models-compared/)
- [Wikipedia – Nemotron](https://en.wikipedia.org/wiki/Nemotron)
- [Qwen3.8-2.4T-A95B open weights](https://rits.shanghai.nyu.edu/ai/qwen3-8-2-4t-a95b-alibaba-open-weights-its-max-tier-flagship/)
- [eWeek – Qwen3.8-27B Apache 2.0, Max licensing limits](https://www.eweek.com/news/alibaba-qwen3-8-27b-license-apac-china/)
- [vLLM recipe – DeepSeek V4.1 Flash](https://recipes.vllm.ai/deepseek-ai/DeepSeek-V4.1-Flash)
- [The Next Web – DeepSeek V4.1-Flash launch](https://thenextweb.com/news/deepseek-v4-1-flash-launch-v4-pro-retired-price-cut)
- [NVIDIA – Nemotron 3 Ultra for long-running agents](https://developer.nvidia.com/blog/nvidia-nemotron-3-ultra-powers-faster-more-efficient-reasoning-for-long-running-agents/)
- [NVIDIA Nemotron 3 Ultra Technical Report](https://research.nvidia.com/labs/nemotron/files/NVIDIA-Nemotron-3-Ultra-Technical-Report.pdf)
- [Artificial Analysis – Qwen3.8 27B vs Nemotron 3 Super](https://artificialanalysis.ai/models/comparisons/qwen3-8-27b-vs-nvidia-nemotron-3-super-120b-a12b)
- [NVIDIA forum – Nemotron 3 Super fixes](https://forums.developer.nvidia.com/t/nemotron-3-super-improvements-and-fixes/364754)
- [OpenAI – Introducing gpt-oss](https://openai.com/index/introducing-gpt-oss/?facet=app&mode=light)
- [TechCrunch – gpt-oss launch](https://www.techcrunch.com/2025/08/05/openai-launches-two-open-ai-reasoning-models)
- [The New Stack – GLM-5.3 weights license](https://thenewstack.io/zai-glm-weights-license/)
- [Gigazine – GLM-5.3 open](https://gigazine.net/gsc_news/en/20260829-glm-5-3-open/)

---

## 질문

지금 이행아이디 b48716d5-c230-4f24-b996-1673b341ed07 추적해줘. 모델 바꿨어.

---

## 답변

모델이 `deepseek/deepseek-v4.1-flash`로 바뀐 것을 확인했습니다. 이 모델로 처음부터 다시 쓰고 있는 아키텍처 설계(`sm-architect-agent`)의 5회차가 15:56:06에 나갔는데, 15:58:56에 봤을 때 아직 응답이 없었습니다. 이 회차가 끝나는지 최대 5분 동안 로그를 지켜보고 있습니다.

**지금까지 흐름**
| 시각 | 일 |
|---|---|
| 15:37:56 | qwen 2차 시도의 6회차가 또 60,000토큰을 쓰고 답 없이 끝남(세 번째). 엔진이 그 라운드를 버리고 다시 부름 |
| 15:38:57 ~ 15:39:08 | qwen이 7~9회차에서 설계서를 썼습니다. 아키텍처 설계 step은 717초(약 12분) 걸려 성공 |
| 15:42:51 | 설계 승인에서 '설계 수정'을 고름. `document-revise-agent`가 63초 동안 고침 |
| 15:50:11 | 엔진 재시작(모델 교체) |
| 15:51:25 ~ 15:51:53 | 이전 설계서가 지워지고, 영향도 승인부터 다시 진행. 아키텍처 설계 step이 새 모델로 처음부터 시작 |

**새 모델(DeepSeek V4.1 Flash)로 돈 회차**
| 회차 | 시간 | 출력 토큰 | 내용 |
|---|---|---|---|
| 1 | 125초 | 17,732 | Skill 2개 불러오기와 파일 목록 보기 |
| 2 | 12초 | 2,443 | 파일 4개 읽기 |
| 3 | 57초 | 12,984 | 파일 여러 개 읽기 |
| 4 | 58초 | 15,283 | 검색 2번 |
| 5 | 15:56:06에 보냄 | | 응답 대기 중 |

아직 맴돌지는 않았습니다. 그런데 회차마다 생각을 아주 길게 합니다. Tool 몇 개를 부르는 단순한 결정에도 1만 토큰 넘게 쓰고 회차당 1~2분이 걸려서, qwen의 정상 회차(2~5초)보다 훨씬 느립니다. 추론 수준이 `high`인 채로 모델만 바꿨으니, 더 큰 모델이 `high`에서 생각을 더 길게 하는 것으로 보입니다.

5회차 결과가 나오면 이어서 알려 드리겠습니다.

---

## 질문

<task-notification>
<task-id>b17yk1n3y</task-id>
<tool-use-id>toolu_01TuxhrWmUnvPoJMrqxoRZwC</tool-use-id>
<output-file>/tmp/claude-1000/-app-dstone/3deaf866-728d-4500-8b11-bf7d4fcbc880/tasks/b17yk1n3y.output</output-file>
<status>completed</status>
<summary>Background command "Wait up to 5 minutes for next architect round" completed (exit code 0)</summary>
</task-notification>

---

## 답변

모델을 바꿨는데도 같은 일이 생겼습니다. DeepSeek V4.1 Flash로 돈 5회차가 199초 동안 60,000토큰을 쓰고 답도 Tool 호출도 없이 끝났습니다(15:59:25). 엔진이 그 라운드를 버리고 다시 부르는 중이고, 설계서는 아직 없습니다.

**바꾼 모델도 같은 자리에서 맴돌았습니다**
- qwen에서 세 번, DeepSeek에서 한 번 맴돌았고, 네 번 모두 같은 지점이었습니다. 참고 파일을 다 읽은 직후, 설계서를 쓰기 직전입니다.
- 평소에는 3,400회 중 2번 일어나던 일이 이 요청에서만 연달아 일어납니다. 그래서 원인이 모델 하나보다는 **이 입력과 지시가 만드는 상황**에 있다고 봅니다. 앞서 짚은 대로, 이번 일은 "신규기능"으로 분류됐지만 실제로는 "기존 `catalog.js` 재사용, 일부 수정, 제외 범위는 '준비 중'"이라, 아키텍처 설계 Agent 지시의 두 갈래(수정사항, 신규기능) 어디에도 맞지 않습니다. 다만 버린 라운드의 추론 글이 남지 않아 아직 증명은 못 했습니다.
- DeepSeek은 회차당 생각이 길어서(정상 회차도 1~2분, 1만 토큰 넘게) 오히려 더 느립니다.

**다음에 할 수 있는 것**
1. **버린 라운드의 추론 글을 남기게 엔진 고치기:** `RunawayRetryAdvisor`가 버리는 라운드의 추론 글 끝부분을 LLM 로그 폴더에 남기게 합니다. 무엇을 맴도는지 보면 지시를 어떻게 고칠지 정할 수 있습니다. 범용 엔진 변경이고, Windows 엔진에 다시 배포해야 효과가 납니다.
2. **이번 요청만 넘기기:**
   - 재시도가 성공할 수도 있습니다. qwen 때도 세 번 맴돈 뒤 결국 통과했습니다.
   - 또 실패하면, 설계 단계에서 '영향도 수정'을 골라 의견에 "기존 catalog.js를 연결하고 고치는 수정사항으로 다뤄 달라"고 적어 주는 방법이 있습니다. 분류 모순을 사람이 풀어 주는 것입니다.
3. **추론 수준 낮추기:** 아키텍처 설계 Agent의 `reasoning`을 `high`에서 `medium`으로 바꿉니다. 맴돌 여지와 회차당 시간이 함께 줄어듭니다.

1번을 바로 진행할까요? 재시도 결과도 계속 지켜볼 수 있습니다.

---

## 질문

설계 이이전트의  추론수준이 가장 높아야 하는거 아냐?

---

## 답변

그렇게 생각하기 쉽지만, 추론 수준을 높인다고 설계가 꼭 좋아지지는 않습니다. 오히려 이번처럼 설계서를 못 쓰게 만들기도 합니다.

**1. 추론 수준은 "얼마나 잘"이 아니라 "한 번에 얼마나 오래 생각하느냐"입니다**
- 설정이 바꾸는 것은 LLM 호출 한 번마다 답하기 전에 생각할 분량입니다.
- 아키텍처 설계 Agent는 한 번에 설계하지 않습니다. 파일 읽기, 검색, 저장, 수정을 10회 안팎으로 나눠서 합니다. 대부분의 회차는 "다음에 어느 파일을 읽을까" 정도의 결정이라 길게 생각할 필요가 없습니다.
- 설계의 정확도는 생각을 길게 하는 데서보다 실제 파일을 읽어 '변경 전'을 글자 그대로 옮기는 데서 나옵니다. 그리고 그건 Tool이 합니다.

**2. 생각과 설계서가 같은 출력 한도를 나눠 씁니다**
- 출력 상한 60,000토큰 안에 추론 글과 `writeFile`로 쓰는 설계서 내용이 함께 들어갑니다.
- 설계서를 쓰는 회차는 문서만으로 1만 7천~3만 토큰을 썼습니다(15:38:57 회차 16,805토큰, 12-02 회차 31,362토큰).
- `high`에서 생각이 길어지면 문서를 쓸 자리가 줄고, 끝내 생각만 하다 한도에 걸립니다. 오늘 네 번이 모두 설계서를 쓰기 직전 회차였다는 점과 맞아떨어집니다.

**3. 어려운 입력에서는 `high`가 맴돌 여지를 키웁니다**
- 지시의 두 갈래 어디에도 맞지 않는 입력을 받으면, 생각할 시간이 길수록 같은 고민을 되풀이할 시간도 길어집니다.
- 모순을 풀 정보가 없으면 오래 생각해도 결론이 나지 않습니다.

**그래서 제 생각은 이렇습니다**
- 설계가 가장 중요한 단계라는 데는 동의합니다. 다만 그 중요도는 추론 수준보다 입력(영향도분석서의 분류와 경로)과 지시(재사용·연결 같은 경우를 다루는 갈래)로 지키는 게 맞다고 봅니다.
- `medium`으로 낮춰서 설계서 품질이 떨어지는지는 해 보지 않고는 모릅니다. 이번 요청(REQ-20261203-004)의 아키텍처 설계 step을 `medium`으로 한 번 돌려서, `high`로 qwen이 쓴 설계서와 나란히 비교해 보시면 판단할 수 있습니다.
- `high`를 그대로 두시겠다면, 맴도는 원인을 고치는 쪽(버린 라운드 기록, 지시에 재사용 갈래 추가)으로 가면 됩니다.

어느 쪽으로 할까요?

---

## 질문

추론수준을 medium 으로 수정하자.

---

## 답변

추론 수준을 `high`에서 `medium`으로 낮췄습니다. 아직 커밋하지 않았고, Windows 엔진에도 반영되지 않았습니다.

**바꾼 곳**
- `dstone-ai-engine/conf/definitions/agents/sm/sm-architect-agent.md`
  - 15줄: `reasoning: high`를 `medium`으로 바꿈
  - 11줄: 버전을 2.7.0에서 2.8.0으로 올림
  - 10줄: 바꾼 이유를 변경 이력 주석으로 추가
- `docs/09.dstone-ai-engine-sm-workflow.md` 869줄: 아키텍처 설계 step의 버전과 추론 수준 표기를 함께 맞춤
- `.claude/docs/ai-engine-tuning.md` 끝: 오늘 추적 내용을 남김. 증상, 추정 원인, 조치, 바꾸지 않은 것(`max-tokens`), 남은 확인

**반영하려면**
- 지금 돌고 있는 Windows 엔진(8081)은 D: 쪽 정의 파일을 읽습니다. 커밋·푸시한 뒤 Windows 쪽에서 받아 엔진이 정의를 다시 읽어야 적용됩니다. 화면의 정의 편집으로 다시 읽히게 하거나 엔진을 재시작하면 됩니다.
- 이미 돌고 있는 실행 `b48716d5`의 아키텍처 설계 step에는 적용되지 않습니다. 새 설정으로 보려면 이 step을 다시 돌려야 합니다.

커밋하고 푸시할까요?

---

## 질문

응

---

## 답변

커밋하고 `main`에 푸시했습니다. 커밋은 `a0f167a2` "설계 Agent의 추론 수준을 medium으로 낮춘다"입니다.

이 커밋에는 아래 세 파일이 들어갔습니다.
- `sm-architect-agent.md`: 추론 수준 `medium`, 버전 2.8.0
- `docs/09.dstone-ai-engine-sm-workflow.md`: 표기 수정
- `.claude/docs/ai-engine-tuning.md`: 오늘 추적 기록

Windows 엔진(8081)에는 아직 반영되지 않았습니다. Windows 쪽에서 이 커밋을 받은 뒤, 엔진이 정의를 다시 읽게 하거나 재시작해야 적용됩니다.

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

<pasted_content id="f26a">
dstone-ai-engine 에서 아래의 내용 확인해줘.

1. 네가 할 수 있는 최대의 분석을 해서 sm-workflow-v2 라는 workflow를 만들 계획을 세워줘.
현재의 flow가 효율적인지, 그리고 개선점이 있으면 어떤 부분이 있는지?
* 내가 생각하는 개선점 후보.
- 게시판처럼 단순한 기능에 대한 처리는 문제가 없는데 조금이라도 창의적인 기능구성이 있는 요청에 대해서는 기대하는 성능이 안나오는 걸로 봐서 
  고객요구사항을 전산적으로 분류하는 설계단계에서 뭔가 비정형적인 요청이라도 정형적으로 정리정돈하는 기능이 들어가야 하지 않을까 싶어.
- 현재 모델(qwen3.8-27b) 의 성격 및 능력을 파악해서 약점을 보완.  

</pasted_content id="f26a">

---

## 답변

sm-workflow 전체를 분석해 v2 계획을 세우겠습니다. 정의 파일, 문서, 실행 기록 DB, 엔진 로그를 차례로 봅니다.

---

## 답변

흐름 정의는 파악했습니다. 이제 실제 실행 기록으로 어디서 시간과 실패가 나는지 봅니다.

---

## 답변

첨부 요약도 확인했습니다. 이제 엔진 로그 전체에서 모델(qwen3.8-27b)의 행동 통계를 뽑습니다.

---

## 답변

근거 자료는 충분히 모았습니다. 계획을 쓰기 전에, 쓸 수 있는 엔진 기능(Agent별 출력 상한, 구조화 출력, forEach, 기존 범용 Tool)을 확인합니다.

---

## 답변

계획 문서를 씁니다.

---

## 답변

sm-workflow-v2 계획을 `docs/temp/dstone-ai-sm-workflow-v2/01.계획.md`에 썼습니다. 아직 커밋하지 않았습니다. 근거는 Windows 엔진의 sm-workflow 실행 17건(사람 결정 기록 포함)과 엔진 로그의 LLM 호출 약 3,400회입니다.

**지금 흐름이 효율적인가**
- 기계 쪽은 효율적입니다. Agent가 일한 시간은 실행당 1~78분이고, Tool step은 합쳐도 5분 이하입니다.
- 실제 비용은 사람과의 재개발 왕복입니다.
  - 단순 게시판: 승인 3~7번으로 끝납니다.
  - 회의실 예약, 로그인 같은 상호작용 화면: 승인 14~27번, 개발 Agent 호출 11~31번, 길게는 65시간이 걸렸습니다.

**제안하신 개선점 1(요구 정형화): 데이터와 맞습니다**
재개발 의견을 종류별로 나눠 보니 대부분이 아래 셋이었습니다.
- **요청서에 함축됐지만 아무도 펼쳐 적지 않은 동작:** 빈 슬롯을 누르면 시간 채우기, 예약된 칸을 누르면 상세 채우기, 저장 뒤 자동 갱신 등
- **정해지지 않은 컨트롤 사양:** 날짜는 달력, 회의실은 드롭다운 등
- **요청서에 있었는데 빠진 것:** 중복 예약 차단, 층수 필터 등

지금의 요구사항 분석은 요청을 TASK 표 한 줄로만 옮깁니다. 입력 3,700토큰, 9초짜리로 가장 가벼운 단계입니다. 그래서 이런 동작이 어디에도 적히지 않고, 검증도 TASK 단위의 굵은 기준만 봅니다.

v2의 핵심은 이렇습니다.
- 요청을 **화면 → 이벤트 → 규칙 단위의 행동 명세(B-01…)**로 펼칩니다. 각 항목에 근거(명시/함축/추정)를 붙입니다.
- 유형별 체크리스트 Skill을 둡니다. 재개발 의견에서 나온 점검 항목을 그대로 씁니다.
- 설계, 태스크아이템, 시험 시나리오, 검증 결과가 모두 B-ID를 따라갑니다.
- 사람은 함축·추정 항목과 기본값이 붙은 질문만 봅니다. 지금 "임시안대로 합니다"라는 답이 들어간 결정이 20번입니다.

**제안하신 개선점 2(모델 약점 보완)**
qwen3.8-27b의 약점과 보완책입니다.
- **긴 Tool 루프:** 검증 Agent는 호출당 68라운드, 입력이 최대 13만 토큰까지 갑니다. → 화면·태스크 단위로 `forEach`해서 호출을 작게 나눕니다.
- **모호한 입력에서 맴돎:** → 신규/수정 이분법을 없애고 정할 수 없는 것은 질문으로 빼는 칸을 둡니다. 엔진은 버린 라운드를 기록하고 Agent별 출력 상한을 둡니다.
- **긴 자유 글쓰기:** → JSON 칸 채우기로 바꾸고 문서는 TOOL이 그립니다.
- **Kendo API를 지어냄:** → 문서를 TOOL step이 미리 읽어 넘깁니다.
- **판정 하나에 8,000토큰:** → 판정 Agent는 `reasoning: low`로 둡니다.

모델 교체는 구조를 고친 뒤에 판단하기를 권합니다. 오늘 deepseek도 같은 자리에서 맴돌았습니다.

**정하실 것** (문서 5장)
1. 요구 명세를 JSON 원본과 렌더링 문서로 둘지
2. 명세 승인을 따로 둘지, 영향도 승인에 합칠지
3. P1(요구 정형화)을 독립 Workflow로 먼저 시험할지
4. 엔진 보완(M1)을 먼저 따로 할지

**곁가지로 찾은 것**
제가 오늘 만든 첨부 화면 요약에 결함이 있습니다. `e.target.closest()` 같은 객체 메서드 호출을 "정의를 찾지 못한 함수"로 냅니다. 요청과 관계없는 화면(주문, 자산)의 동작까지 모두 적는 문제도 있습니다.

위 결정을 해 주시면 그 순서대로 진행하겠습니다.

---

## 질문

<pasted_content id="f26a">
정하실 것 (문서 5장)
1. 요구 명세를 JSON 원본과 렌더링 문서로 둘지
    => 무슨 뜻?
2. 명세 승인을 따로 둘지, 영향도 승인에 합칠지
    => 자세히 설명해줘.
3. P1(요구 정형화)을 독립 Workflow로 먼저 시험할지
    => OK. 그런데 아직은 아무 작업도 하지마.
4. 엔진 보완(M1)을 먼저 따로 할지
    => 어떤 보완이 필요한건가? 자세히 설명해줘.
</pasted_content id="f26a">

---

## 답변

아직 아무 작업도 하지 않았고, 말씀대로 지시가 있을 때까지 손대지 않겠습니다. 세 가지를 설명드립니다.

---

## 1. 요구 명세를 "JSON 원본 + 렌더링 문서"로 둔다는 뜻

요구사항 문서를 누가 어떤 모양으로 쓰느냐의 문제입니다.

**지금(v1):** Agent가 마크다운 문서(`01.customer_requirement.md`)를 직접 씁니다. 사람도 다음 Agent도 그 글을 읽습니다.

**제안(v2):** 두 겹으로 나눕니다.
- **원본(JSON):** Agent는 정해진 칸만 채웁니다. 화면 목록, 화면별 입력 칸과 그 종류, 행동 항목(B-01: 언제 / 무엇을 하면 / 무엇이 일어나는가 / 근거), 업무 규칙, 질문 같은 것입니다. 엔진은 칸이 빠졌거나 모양이 틀리면 바로 되돌립니다.
- **렌더링 문서(마크다운):** 원본을 Tool이 정해진 양식의 문서로 그려 냅니다. 사람은 이 문서를 읽습니다.

**이렇게 하는 이유**
- **qwen에 맞습니다.** 긴 글을 자유롭게 쓰다 맴도는 것보다 칸 채우기를 잘합니다.
- **기계가 검사할 수 있습니다.** "요청 항목마다 행동이 하나 이상 있는가", "입력 칸마다 종류(달력, 드롭다운…)를 정했는가"를 LLM 없이 Tool이 확인합니다.
- **끝까지 따라갈 수 있습니다.** B-ID가 설계, 태스크아이템, 시험, 검증 결과까지 붙어 다닙니다. "B-12(중복 예약 차단)가 설계에 반영됐나, 검증했나"를 기계가 셀 수 있습니다.

**대신 생기는 제약**
- 사람이 렌더링 문서를 직접 고치면 원본과 어긋납니다. 그래서 문서는 읽기 전용으로 두고, 고칠 것은 지금처럼 승인 의견으로 받아 Agent가 원본을 고치게 해야 합니다.
- 범용 Tool 두 개가 새로 필요합니다. JSON 검사와 JSON → 문서 그리기입니다.

---

## 2. 명세 승인을 따로 둘지, 영향도 승인에 합칠지

**지금 흐름(v1)**
```
요구사항 분석 → 리뷰(Agent, 자동) → 영향도 분석 → [영향도 승인: 사람 1차] → 설계 → [설계 승인: 사람 2차] → …
```
사람은 요구사항을 따로 승인하지 않고, 영향도 승인 때 처음 봅니다.

v2에서는 요구 명세에 "함축·추정 항목"과 "질문"이 생깁니다. 사람이 이것을 언제 확인하느냐가 문제입니다.

**방안 A: 명세 승인을 따로 둔다**
```
요구 정형화 → [명세 승인] → 영향도 분석 → [영향도 승인] → 설계 → [설계 승인]
```
- 좋은 점: 영향도와 설계가 확정된 명세 위에서 시작합니다. 명세가 틀려 뒤 단계를 버리는 일이 없습니다.
- 나쁜 점: 사람이 기다리는 지점이 하나 늘어납니다. 실행 기록에서 비용이 가장 큰 것이 바로 이 대기입니다.
- 나쁜 점: 이 시점에는 아직 소스를 보지 않았습니다. "이미 `catalog.js`가 있는데 재사용할까?" 같은 질문은 영향도 분석 뒤에야 나옵니다. 그래서 명세 승인에서 답한 뒤에도 영향도 승인에서 다시 묻게 됩니다.

**방안 B: 영향도 승인에 합친다**
```
요구 정형화 → (자동 검사·리뷰) → 영향도 분석 → [명세 + 영향도 승인] → 설계 → [설계 승인]
```
- 좋은 점: 사람이 기다리는 지점은 지금과 같습니다.
- 좋은 점: 질문이 더 정확해집니다. 명세의 질문과 소스를 보고 생긴 질문(재사용 여부 등)을 한 화면에서 한 번에 답합니다.
- 나쁜 점: 사람이 명세를 크게 바꾸면 영향도를 다시 해야 합니다. 다만 영향도 분석은 평균 1분 남짓이라 다시 돌려도 부담이 작습니다. 이 경우를 위해 승인 화면에 "명세 수정" 선택지를 두고, 고른 뒤에는 명세 수정 → 영향도 재분석 → 다시 승인으로 자동으로 돌게 합니다.

**제 의견:** B를 권합니다. 이유는 두 가지입니다. 사람 대기를 늘리지 않습니다. 그리고 소스를 본 뒤에야 나오는 질문까지 한 번에 묻습니다.

---

## 4. 엔진 보완(M1)에 필요한 것

오늘 아키텍처 설계에서 겪은 문제에서 나온 것들입니다. v2와 상관없이 v1에도 바로 효과가 있습니다.

**① 버린 라운드의 추론 글 남기기** (가장 먼저, 작음)
- 지금: 모델이 생각만 하다 출력 한도에 걸리면 `RunawayRetryAdvisor`가 그 라운드를 버리고 다시 부릅니다. 이때 생각한 내용이 어디에도 남지 않습니다. 그래서 오늘도 "입력 모순 때문일 것"이라는 추정만 하고 증명하지 못했습니다.
- 보완: 버리는 라운드의 추론 글 끝부분(몇천 자)과 토큰 수를 LLM 로그 폴더에 별도 파일로 남깁니다.
- 효과: 무엇을 맴도는지 보고, 원인이 입력인지 지시인지 모델인지 가를 수 있습니다.

**② Agent별 출력 상한 (`model.maxTokens`)**
- 지금: 출력 상한은 provider 설정 하나(`application.yml`의 openai `max-tokens: 60000`)라 모든 Agent가 같습니다.
  - 리뷰 Agent는 통과/불통과 판정 하나에 수천 토큰이면 충분한데 6만까지 갈 수 있습니다.
  - 반대로 설계서를 쓰는 Agent는 4만 가까이 필요합니다.
- 보완: Agent 정의의 `model:`에 `maxTokens`를 추가하고, 엔진이 호출할 때 그 값을 씁니다. 없으면 지금처럼 provider 값을 씁니다.
- 효과: 판정·분류 Agent는 맴돌아도 몇 초 만에 끊깁니다. 문서를 쓰는 Agent만 큰 상한을 받습니다.

**③ 맴돈 뒤 다시 부를 때 입력을 바꾸기**
- 지금: 엔진의 재시도는 두 가지입니다. 맴돈 라운드만 다시 부르는 것과, Agent를 처음부터 다시 부르는 것(`maxAttempts`)입니다. 둘 다 **같은 입력**을 다시 보냅니다. 입력 때문에 맴돈 거라면 또 맴돕니다. 오늘 연달아 맴돈 것이 그 모습입니다.
- 보완: 다시 부를 때 엔진 규칙 한 줄을 덧붙입니다. 예: "앞 시도는 생각만 하다 출력 한도에 걸렸습니다. 지금까지 읽은 것으로 바로 Tool을 부르거나 답하십시오. 정할 수 없는 것은 결정 필요 사항으로 남기십시오." 필요하면 추론 수준도 한 단계 낮춰 다시 부릅니다.
- 효과: 같은 자리에서 되풀이해 맴돌 가능성이 줄어듭니다.

**④ 한국어 규칙** (아주 작음, 낮은 우선순위)
- 지금: 개발 Agent 라운드의 절반 이상에서, Agent가 Tool 호출과 함께 하는 말이 영어로 바뀝니다. 아직 문서까지 영어가 된 경우는 보지 못했습니다.
- 보완: 엔진의 공통 규칙(`EnginePrompt.COMMON`)에 "말과 문서는 한국어로 쓴다"를 넣습니다.

**나중에 검토할 것: 맴돌기를 중간에 알아채기**
지금은 응답을 한꺼번에 받아서, 6만 토큰이 다 나올 때까지(약 3분) 맴도는 줄을 모릅니다. 스트리밍으로 받으면서 같은 문장이 되풀이되면 일찍 끊을 수 있습니다. 다만 변경이 커서 ①~③의 효과를 본 뒤에 판단하는 게 맞습니다.

**제 의견:** M1은 v2와 따로 먼저 하기를 권합니다. ①~③은 작고, v1에도 바로 효과가 있습니다. 특히 ①이 있어야 v2 시험에서 맴도는 일이 생겼을 때 원인을 볼 수 있습니다.

---

정리하면, 제 권고는 **1은 JSON 원본 + 읽기 전용 문서, 2는 방안 B(합침), 4는 먼저 따로**입니다. 지시하실 때까지 작업하지 않겠습니다.

---

## 질문

네생각에 이 조치로서 sm-workflow의 성능이 조금이라도 좋아질 것 같아?

---

## 답변

네, 좋아질 거라고 봅니다. 다만 어디서 얼마나 좋아질지는 확신의 정도가 서로 다릅니다. 나눠서 말씀드리겠습니다.

**거의 확실하게 좋아지는 것**
- **맴돌아서 버리는 시간 (M1):** 오늘처럼 한 번에 3분씩, 같은 입력으로 되풀이해 맴도는 손실이 줄어듭니다. 원인도 볼 수 있게 됩니다. 다만 이건 시간과 진단의 문제라, 결과물의 품질을 바꾸지는 않습니다.
- **명시된 요구의 누락을 찾는 것 (추적):** 요청서에 적혀 있던 중복 예약 차단, 삭제 차단, 층수 필터 같은 것이 빠졌을 때, B-ID 표로 "설계에 없음", "검증 안 함"이 기계적으로 드러납니다. 사람이 화면을 눌러 보고서야 아는 일이 줄어듭니다.

**좋아질 가능성이 높지만 크기는 모르는 것**
- **함축된 동작 펼치기 (요구 정형화):** 재개발 의견 중 가장 큰 덩어리를 겨냥합니다. 그런데 결국 qwen이 "빈 슬롯을 누르면 그 시간을 채워야 한다"를 스스로 떠올려야 합니다. 체크리스트가 "빈 곳을 눌렀을 때와 데이터가 있는 곳을 눌렀을 때를 나눴나?"처럼 질문을 던져 주니 지금보다는 훨씬 잘할 겁니다. 하지만 얼마나 잡을지는 해 봐야 압니다.
- **작게 나눠 맡기기 (`forEach`):** 문맥이 짧아져 앞에서 읽은 것을 놓치는 일은 줄 것입니다. 대신 새로운 문제가 생길 수 있습니다. 여러 호출이 같은 공통 파일을 각자 고치거나, 화면과 서버의 이름을 서로 다르게 맞추는 식입니다.
- **라이브러리 문서 미리 읽기:** Kendo 문서가 지식 저장소에 충분히 들어 있을 때만 효과가 있습니다.

**좋아지지 않는 것**
- **사람이 나중에 생각해 낸 요구:** 참석인원 ≤ 수용인원 같은 것입니다.
- **취향:** 열 너비 같은 것입니다.
- **프로젝트 관례·환경 문제:** 썸네일 경로, 테스트 서버 DB 드라이버 같은 것입니다.
- 이것들은 구조를 바꿔도 남습니다. 재개발이 0이 되지는 않습니다.

**나빠질 수 있는 것**
- **명세가 너무 커지는 것:** Agent가 함축을 과하게 펼치면 요청하지 않은 기능이 생기고, 질문이 늘어 사람 부담이 오히려 커질 수 있습니다.
- **단순 게시판이 느려지는 것:** step과 LLM 호출이 늘어나기 때문입니다. 유형 판정으로 짧게 지나가게 하려는 것이지만, 이것도 확인이 필요합니다.
- **흐름이 복잡해지는 것:** 지금도 step이 75개인데 더 늘어납니다.

**제 근거의 한계**
재개발 의견 분류는 실행 4건, 의견 약 35개를 제가 손으로 나눈 것입니다. 경향을 보기에는 충분하지만, 효과를 약속할 근거로는 부족합니다.

**그래서 큰 작업 전에 싸게 확인해 볼 방법이 있습니다**
회의실 예약 요청서 하나로 행동 명세만 만들어 봅니다. Agent 호출 몇 번이면 됩니다. 그 명세가 실제 재개발 의견 약 35개 중 몇 개를 미리 담고 있는지 세어 봅니다.
- 절반 이상 담으면 v2에 투자할 가치가 있습니다.
- 몇 개 못 담으면 정형화보다 다른 쪽(검증 강화, 모델)을 먼저 봐야 합니다.

계획의 M2를 가장 작게 해 보는 셈이라, 말씀하시면 그것부터 하겠습니다.
