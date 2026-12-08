# localcommandcaveatTh

> 생성일시: 2026-12-09 08:00

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/clear</command-name>
            <command-message>clear</command-message>
            <command-args></command-args>

---

## 질문

<pasted_content id="ec8f">
dstone-ai-engine 에서 리치클라이언트 나 UI용 3th party 라이브러리(예를들어 kendo)를 사용하게 되면 제너레이팅되는 클라이언트용 소스가 품질이 낮은 것 같아. 
여기에 대한 보완책이 없을까? 
LLM이 스크립트를 자체적으로 분석해서 이해할 수는 없어?
이 문제를 최대한 자세히 심도있게 고민해봐. 
</pasted_content id="ec8f">

---

## 답변

요청을 정리하면, 생성된 화면 코드의 품질이 낮은 원인을 엔진 구조에서 찾고 보완책을 고민해 달라는 것으로 이해했습니다. 먼저 지금 ai-engine이 화면 코드를 어떻게 만드는지부터 확인하겠습니다.

---

## 답변

# 리치 클라이언트·UI 라이브러리 화면 코드의 품질 문제와 보완책

## 결론

품질이 낮은 이유는 프롬프트보다 구조에 있습니다. 지금 화면 코드는 **모델이 원래 알고 있는 지식으로 쓰고, 문법만 기계로 확인하며, 실제로 동작하는지는 마지막 동작 검증에서야 사람과 브라우저가 봅니다.** Kendo 같은 라이브러리에서는 이 세 단계가 모두 약합니다.

"LLM이 스크립트를 스스로 분석할 수 있나"에는 **조건부로 가능하다**고 답하겠습니다. 다만 개발할 때마다 라이브러리를 통째로 읽히는 방식은 안 됩니다. 한 번 분석해서 결과물로 남기고, 요청이 들어오면 그 결과물을 찾아 쓰고, 마지막에 실행해서 확인해야 효과가 납니다.

---

## 1. 왜 품질이 낮은가

testApp 실행 기록(`.claude/docs/ai-engine-history.md`, `ai-engine-tuning.md`)에 남은 실제 결함을 원인별로 나눴습니다.

| 원인 | 실제 사례 | 지금 막는 장치 |
|---|---|---|
| **① 모델 지식의 한계** — Kendo는 상용이라 학습 데이터가 React보다 훨씬 적습니다. 버전(2016.1)도 오래됐고, 27B 모델이라 더 불리합니다 | 실행 5def8189: `kendoDropDownList`에 문자열 배열과 `dataTextField`를 같이 줘서 항목이 `undefined`로 표시됨 | 없음(이 결함은 사람이 찾음) |
| **② 프로젝트 래퍼** — 실제 화면은 Kendo를 직접 쓰기보다 `genexon.js`(4,737줄)를 거칩니다. 이 래퍼는 모델이 처음 보는 코드입니다 | 실행 0bc967d2: `genexon.PopWindowOpen`이 보낸 `json_string`을 팝업 Controller가 풀지 않음. 설계 Agent가 없는 함수 `genexon.popData`를 지어냄 | 프로젝트 Skill `gnx-crud-screen`에 사람이 사후에 적음 |
| **③ 실행해야 드러나는 동작** — `this` 바인딩, CSS class로 이벤트를 연결하는 방식, 설정 객체 안의 의미 | 실행 42359899: command `destroy`의 class는 `k-grid-delete`인데 `a.k-grid-destroy`에 연결함. 세 번 고쳤지만 모두 헛수고 | `checkSources`는 `node --check`로 **문법만** 봄 |
| **④ 근거를 볼 수 없음** — 라이브러리 파일은 2.6MB짜리 압축본이고, 올린 문서는 **더 새 버전**입니다 | `searchInFiles`가 1MB가 넘는 `kendo.all.min.js`를 아무 말 없이 건너뜀(11-28에 고침) | 문서 검색은 있지만 버전이 다름 |
| **⑤ 조사를 하지 않음** — 찾아보라고 프롬프트에 적어도 Agent가 부르지 않습니다 | 실행 5def8189: 문서 검색은 설계에서 2번뿐. 결함이 난 DropDownList는 검색하지 않음 | `testapp-basics`의 "아는 것 같아도 찾는다" 문구(효과는 측정하지 않음) |

지금까지는 결함이 하나 나올 때마다 프로젝트 Skill에 한 절씩 더하는 방식으로 대응했습니다(`gnx-crud-screen`의 "드롭다운과 그리드 template", "그리드 행 클릭과 팝업" 등). 이 방식은 **이미 한 번 겪은 함정만 막습니다.** 아직 안 써 본 위젯에서는 같은 일이 또 일어납니다.

---

## 2. LLM이 스크립트를 스스로 분석할 수 있나

testApp에 들어 있는 파일로 직접 시험해 봤습니다.

| 대상 | 크기 | 통째로 읽기 | 부분적으로 쓰기 |
|---|---|---|---|
| `kendo.all.min.js` | 2.6MB, 압축본 | 불가능(변수명이 다 사라짐) | — |
| **`kendo.all.min.js.map`의 `sourcesContent`** | **원본 `kendo.all.js` 16만 줄(710만 자)이 그대로 들어 있음** | 불가능(대략 200만 토큰) | **가능**: 원본이라 검색해서 국소적으로 읽을 수 있음 |
| 압축본 안의 위젯 정의 | `options:{name:"…"}` 블록 124개 | — | **기계로 추출 가능**: 속성 이름은 압축해도 남음 |
| `genexon.js` | 14만 자(약 4만 토큰), 사람이 쓴 코드 | 한 번은 가능 | 함수 단위로 읽으면 충분함 |
| 기존 JSP의 사용 예 | genexon 함수 16종, `kendoXxx` 위젯 6종 | — | 정답 예시로 쓸 수 있음 |

압축본에서 실제로 뽑은 결과입니다. **이 프로젝트가 쓰는 버전 그대로의 정보**입니다.

```
options:{name:"DropDownList",…,dataTextField:"",dataValueField:"",optionLabel:"",cascadeFrom:"",…},
events:["open","close",…,"select","filtering","dataBinding","dataBound","cascade"]
destroy:{text:"Delete",imageClass:"k-delete",className:"k-grid-delete",…}
```

실행 42359899에서 세 번 헛수고했던 `k-grid-delete` 문제의 답이 이 한 줄에 있습니다.

정리하면 이렇습니다.

- **할 수 있는 것**: 읽을 수 있는 래퍼를 함수 단위로 분석하기, 특정 질문 하나에 대한 국소 조사("destroy 버튼의 class가 무엇인가"), 기존 화면에서 사용 패턴을 모으기, 위젯의 옵션과 이벤트 목록을 기계로 뽑기
- **할 수 없는 것**: 라이브러리 전체를 매 요청마다 읽고 "이해하기". 토큰이 너무 많고, 27B 모델은 긴 거리의 추론이 약합니다. 무엇보다 이벤트, `this`, 런타임 상태 같은 **동적인 동작은 코드를 읽어서는 확신할 수 없고 실행해 봐야 압니다.**

그래서 방향은 **모델이 아는 것에 기대지 말고, 근거와 실행 결과에 기대게 하는 것**입니다.

---

## 3. 보완책

메모리 지침대로 각 안을 **범용(엔진·Tool·범용 Skill)**과 **프로젝트(Skill·규칙 데이터)**로 나눴습니다. 엔진과 Tool은 Kendo도 testApp도 몰라야 합니다.

### 안 1. 버전이 맞는 라이브러리 근거 — 비용 작음

- **범용**: knowledge에 "라이브러리 원본 올리기"를 둡니다. 원본 파일이 있으면 그것을, 압축본만 있으면 source map의 `sourcesContent`를 꺼내 **함수와 위젯 단위로 잘라** 문서 묶음에 넣습니다. 그러면 지금 쓰는 `knowledgeSearchDocs`로 **실제 버전의 코드와 주석**을 찾을 수 있습니다.
- **프로젝트**: `testapp-basics`의 참고 문서 안내를 "새 버전 문서"에서 "`kendo-src-2016.1` 묶음이 정답, 문서는 보조"로 바꿉니다.
- 효과: 원인 ④가 사라지고 원인 ①이 줄어듭니다. "문서에만 있는 옵션은 확인 필요"라는 지금의 애매한 규칙이 필요 없어집니다.

### 안 2. 사용 예를 엔진이 미리 찾아 주기 — 원인 ⑤ 해결

- 지금은 Agent가 알아서 검색하기를 바라는 구조입니다. 이것을 **개발 step 앞의 TOOL step**으로 바꿉니다.
- **범용 Tool**(가칭 `collectUsages`): 설계서에 나온 식별자(`kendoDropDownList`, `genexon.PopWindowOpen` 등)를 받아 원본 소스에서 쓰인 곳(파일:줄과 앞뒤 설정 객체)을 모읍니다. 그리고 안 1의 묶음에서 그 위젯의 옵션 정의도 같이 붙여 `state`에 저장합니다.
- **Workflow**: `sm-developer-agent`, `sm-auto-fix-agent` 입력에 넣습니다.
- **어떤 식별자를 찾을지**(`kendo\w+`, `genexon\.\w+`)는 프로젝트 Skill이 정합니다.
- CLAUDE.md 원칙("순서는 Java가, 판단은 LLM이")에도 맞습니다. 근거 수집은 판단이 아니라 순서의 일이기 때문입니다.

### 안 3. 래퍼 API 카드: "LLM이 스크립트를 분석하는" 현실적인 형태

- knowledge의 `ScriptFunctions`는 이미 공통 스크립트의 함수 정의, 본문 범위, 호출 위치를 뽑습니다(`knowledge-screens-rich-client.md`).
- **오프라인 일괄 작업**(범용 Workflow 하나): 함수마다 LLM에게 "본문 + 기존 호출 2~3곳 + 안에서 부르는 Kendo 위젯의 옵션 정의"를 주고 카드를 쓰게 합니다. 카드에는 목적, 인자, 서버로 보내는 모양(`json_string`처럼), 내부에서 쓰는 위젯과 옵션, `this`와 콜백 같은 주의점이 들어갑니다.
- 사람이 검토한 뒤 **프로젝트 Skill의 참조 파일**(예: `skills/projects/testApp/gnx-crud-screen/genexon-api.md`)로 둡니다.
- 지금처럼 결함이 난 뒤에 한 절씩 적는 대신, **처음부터 래퍼 전체를 덮습니다.** 새 현장에 들어갈 때도 같은 작업을 돌리면 되므로 판매용 제품으로서의 가치도 큽니다.
- 주의할 점: 카드는 LLM이 쓴 글입니다. knowledge의 "계산하고 추측하지 않는다" 원칙에 따라 **검토 전과 후를 표시**하고, 근거(파일:줄)를 꼭 남기게 합니다.

### 안 4. 화면 연기 검사(smoke) Tool — 효과가 가장 큼

- 원인 ③은 읽어서는 못 잡습니다. 지금 JS 쪽에는 `compileJava`·`compileJsp`에 해당하는 **실행 확인이 없습니다.**
- **범용 Tool**(가칭 `screenSmokeCheck`): 테스트 서버(`startTestServer`)에 headless 브라우저로 들어가 바뀐 화면을 엽니다. 그리고 다음을 **LLM 판단 없이** 돌려줍니다.
  - 콘솔 오류와 잡히지 않은 예외
  - 실패한 요청(4xx, 5xx)
  - 초기화된 위젯 수(`[data-role]`)
- 들어가는 순서(로그인 → `index.go` → 메뉴)는 프로젝트 Skill이 줍니다. 지금 `testapp-basics`의 "화면 들어가는 법"이 그대로 쓰입니다.
- `sm-developer-agent`가 `compileJsp` 다음에 스스로 부르게 합니다. 그러면 지금 `sm-verifier-agent`가 한 바퀴에 하나씩 찾던 결함(실행 0bc967d2: 검증 3번에 22분)의 상당수가 개발 단계에서 걸립니다.
- 한계: 눌러야 드러나는 결함(삭제 버튼 같은 것)은 이 검사로 못 잡습니다. 이런 것은 동작 검증의 몫으로 남습니다. 다만 "드롭다운에 undefined가 보임"은 위젯이 그린 글자를 확인하는 선택 항목을 두면 잡을 수 있습니다.
- 비용: 개발하는 동안 테스트 서버가 떠 있어야 하고, 한 번에 수십 초가 더 걸립니다. 브라우저는 browser MCP가 이미 쓰고 있어 새로 설치할 것은 없습니다.

### 안 5. 함정을 프롬프트 대신 규칙으로

- `checkSources`의 `screen-check.yml` 방식(testB2bApp에서 이미 씀)을 Kendo에도 씁니다.
- **범용**: 규칙 종류를 하나 더합니다. "위젯 X에 그 위젯의 옵션 목록에 없는 키를 쓰면 경고"입니다. 옵션 목록은 안 1에서 기계로 뽑은 데이터를 씁니다. 모델이 지어낸 옵션이 여기서 바로 걸립니다.
- **프로젝트**: 이미 겪은 함정을 `forbid` 패턴으로 적습니다. 예: template 함수 안의 `this.field`, `k-grid-destroy`, `confirm(`.
- 이것이 메모리에 남겨 둔 "자기 학습" 논의의 다음 후보("확인 기준을 실행 검사로")와 같은 방향입니다. **결함 하나 → 결정적 규칙 하나**로 쌓으면 모델이 바뀌어도 남습니다.

### 안 6. 쓰는 방식 바꾸기: 처음부터 쓰지 말고 참고 화면을 복제한 뒤 고치기

- 리치 클라이언트 화면은 몇 가지 모양(그리드 CRUD, 팝업 폼, 업로드)이 되풀이됩니다. 작은 모델은 백지에서 쓸 때 가장 많이 틀립니다.
- **범용 Skill**(`source-investigation`): 화면은 설계에서 고른 참고 화면을 `copyFileWithReplace`로 복제한 뒤 **달라지는 곳(컬럼, 필드, 주소)만 고치는** 것을 기본으로 합니다.
- 한 단계 더 나가면, LLM은 화면 명세(컬럼과 필드 목록)만 쓰고 프로젝트 템플릿이 코드를 만드는 방식도 있습니다. 품질은 가장 안정되지만, 현장마다 템플릿을 관리해야 하고 표준 모양에서 벗어난 화면에는 못 씁니다. 안 1~5의 효과를 본 다음에 판단해도 됩니다.

### (참고) 모델

Agent별 provider 지정 기능이 있어서 화면 개발과 자동 수정만 더 큰 모델로 돌릴 수 있습니다. 하지만 폐쇄망 POC라는 제약이 있고, 11-22에 되돌린 이력도 있습니다. 그래서 안 1~6으로 모델 의존도를 먼저 낮추는 쪽을 권합니다.

---

## 4. 권하는 순서

1. **안 1 + 안 2**: 비용이 작고, 근거 자체가 없는 상태를 없앱니다.
2. **안 4**: 화면 품질에 가장 크게 효과를 냅니다.
3. **안 5**: 안 1의 추출 데이터를 재사용합니다. 이후로는 결함이 나올 때마다 규칙으로 쌓습니다.
4. **안 3**: 새 현장에 들어갈 때 쓸 도구로 정리합니다.
5. **안 6**: 앞의 효과를 측정한 뒤 판단합니다.

효과는 CLAUDE.md 원칙대로 같은 입력을 3번 이상 다시 돌려서 확인하는 것이 좋겠습니다. 실행 5def8189(DropDownList undefined), 42359899(삭제 버튼), 0bc967d2(`this`, `json_string`)의 입력을 재현테스트로 돌려 전후를 비교하는 방식입니다.

**하지 않을 것**:
- Kendo 함정을 프롬프트에 계속 한 줄씩 더하기
- 실행 중에 라이브러리 전체를 LLM에게 읽히기
- 새 버전 문서를 정답으로 쓰기

어느 안부터 구체적인 설계로 넘어갈지 정해 주시면 진행하겠습니다. 팀과 공유할 문서가 필요하면 페이지로 정리해 드릴 수도 있습니다.

---

## 질문

dstone-knowledge 를 보강해서 ui(스크립트)분석 하는 방법은 어떤가? 그리고 이 정보를 dstone-ai-engine 에서 사용하고...

---

## 답변

knowledge가 지금 스크립트를 어디까지 분석하는지, ai-engine이 knowledge에서 무엇을 가져다 쓰는지부터 확인하겠습니다.

---

## 답변

# knowledge에서 UI 스크립트를 분석하고 ai-engine이 그 결과를 쓰는 방안 검토

## 결론

좋은 방향이고, 지난번에 제안한 안 1·2·3·5를 담을 자리로 가장 자연스럽습니다. 이유는 세 가지입니다.

- **역할 나눔이 지금 구조와 맞습니다.** knowledge는 "계산한 사실"을 만들고, ai-engine은 그것을 Tool로 꺼내 씁니다. Java 쪽은 이미 이렇게 돌아가고 있고, 스크립트 쪽만 비어 있습니다.
- **한 번 분석하면 모든 실행이 같이 씁니다.** LLM이 매번 `genexon.js`를 읽을 필요가 없어지고, 버전도 실제 배포된 파일 기준으로 맞습니다.
- **판매용 제품으로서 가치가 큽니다.** 국내 SI 현장에는 Kendo 외에도 IBSheet, AUIGrid, RealGrid, Wijmo 같은 화면 라이브러리가 흔합니다. "현장 라이브러리와 공통 스크립트를 분석해서 AI가 그 관례대로 개발한다"는 차별점이 됩니다.

다만 정적 분석으로 런타임 결함까지 다 잡을 수는 없습니다. 지난번 안 4(화면 연기 검사)는 이 안과 별개로 필요합니다. 근거와 설계를 아래에 적었습니다.

---

## 1. 지금 knowledge가 스크립트를 어디까지 보는가

| 항목 | 현재 | 위치 |
|---|---|---|
| `.js` 파일 수집 | SCAN이 `SCRIPT`로 분류하지만 내용은 읽지 않음 | `analysis/pass01/scan/FileClassifier.java` |
| 공통 함수 정의와 호출 | 정규식과 중괄호 세기로 찾음. **SEMANTIC 단계 메모리 안에서만 쓰고 저장하지 않음** | `pass08/semantic/screen/ScriptFunctions.java` |
| 쓰는 곳 | 화면 → 서버 호출(`REQUESTS`), 화면 → 팝업(`INCLUDES`) 연결에만 씀 | `ScreenLinker.java` |
| Vue/React | import, export, 서버 호출 규칙 | `SpaModules`, `SpaLinker` |
| ai-engine이 받는 것 | 메소드 단위의 호출 관계·영향도, 참고 기능 묶음(화면~SQL) | `KnowledgeTool`, `KnowledgeFeatureTool` |

정리하면 스크립트 함수는 **찾기는 하지만 저장하지 않습니다.** 그래서 "`genexon.initKendoUI_ddl`을 쓰는 화면은?", "이 함수는 무엇을 받나?" 같은 질문에 답할 데이터가 없습니다. 위젯 사용 예와 라이브러리 정보는 아예 없습니다.

---

## 2. 무엇을 뽑을 것인가: 네 개의 층

testApp 파일로 확인해 보니, 네 층 모두 **LLM 없이 기계로 뽑을 수 있는 것**이 대부분입니다.

### 층 1. 스크립트 함수(정의와 호출)

- 함수 이름, 파일, 줄 범위, 매개변수, 바로 앞의 주석
- 화면 → 함수, 함수 → 함수의 호출 관계
- 효과: `knowledgeCallers`와 `knowledgeImpact`가 스크립트 함수에도 그대로 동작합니다. 예를 들어 "`genexon.PopWindowOpen`을 고치면 영향받는 화면은?"에 답할 수 있습니다.

### 층 2. 래퍼의 계약: 가장 가치가 큼

`genexon.js`를 보면, 래퍼의 실제 API는 함수 인자보다 **HTML 속성**입니다.

```js
genexon._initKendoUI_ddl = function(obj) {
    var ddcode      = $(obj).attr("ddcode");
    var optionLabel = $(obj).attr("optionLabel");
    var cascadeFrom = $(obj).attr("cascadeFrom");
    ...
```

함수 본문 안의 따옴표 리터럴만 모아도 다음 정보가 나옵니다.

- 읽는 속성: `$(x).attr("…")`, `data-…`
- 읽는 옵션 키: `opts.xxx`
- 만드는 위젯과 넘기는 옵션 키: `.kendoDropDownList({…})`
- 부르는 서버 주소

"이름은 계산하고 추측하지 않는다"는 원칙과도 맞습니다. 결과는 대략 이런 모양입니다.

```
genexon.initKendoUI_ddl(selector)
  읽는 속성: ddcode, optionLabel, cascadeFrom, filter, pageSize …  (genexon.js:1507~)
  만드는 위젯: kendoDropDownList {dataTextField, dataValueField, dataSource …}
  부르는 주소: /commoncode/getCommonCode.ajax
  쓰는 화면: member.jsp:42 …
```

### 층 3. 라이브러리 카탈로그(실제 배포된 버전)

- 지난번에 확인했듯이 압축본에서도 `options:{name:"DropDownList", …}`, `events:[…]`, command의 `className:"k-grid-delete"`를 뽑을 수 있습니다(위젯 124개). source map의 `sourcesContent`에는 원본 `kendo.all.js`도 들어 있습니다.
- 라이브러리마다 코드 모양이 다르므로, **추출 방식은 규칙 파일에 적습니다**(`conf/rules/common/kendo.yml` 같은 곳). 엔진은 Kendo를 모르고, 제품에는 자주 쓰는 라이브러리의 규칙을 기본으로 넣어 둡니다.
- 버전 문자열(`kendo.version`)도 같이 저장합니다.

### 층 4. 위젯 사용 예 색인

- 화면마다 `$("#x").kendoGrid({…})`, `data-role="…"`, 래퍼 호출을 파일:줄과 옵션 키·리터럴 값으로 저장합니다.
- 효과: "이 프로젝트에서 DropDownList는 어떻게 쓰나?"에 **실제 코드 조각**으로 답할 수 있습니다. 새 버전 문서보다 훨씬 믿을 만한 근거입니다.

### (선택) 층 5. LLM이 쓴 함수 설명 카드

- 층 1~4의 사실(본문, 계약, 호출 예)을 근거로 붙여서 LLM이 함수마다 설명을 씁니다.
- **`analysis_*`에는 넣지 않습니다.** 이 테이블은 계산한 원본만 두는 곳이기 때문입니다. 카드는 RAG 문서 쪽에 "생성됨/검토됨" 표시와 함께 두고, 함수 본문의 해시가 바뀌면 다시 만듭니다.
- 층 1~4만으로도 효과가 크므로, 이 층은 나중에 판단해도 됩니다.

---

## 3. knowledge 쪽 구현 설계

### 파서

지금의 정규식과 중괄호 세기 방식은 함수 경계를 찾는 데는 충분합니다. 하지만 층 2·4에는 부족합니다. 설정 객체의 키, 호출 인자, 함수 안의 `$(obj).attr()`처럼 **구조**를 봐야 하기 때문입니다.

- 레거시 리치 클라이언트 코드는 대부분 ES5이므로, **Rhino의 AST 파서**(순수 Java, MPL 2.0, 폐쇄망에서도 문제없음)를 권합니다. 파싱이 실패하면 지금의 정규식 방식으로 돌아갑니다.
- JSP 안의 `<script>`에는 `<%= %>`와 `${}`가 섞여 있습니다. 이 부분을 **같은 길이의 자리표시자로 가린 뒤** 파싱해야 줄 번호가 유지됩니다. 지금 `StaticCheckTool`은 이런 블록을 아예 건너뜁니다.
- Vue/React(TS, JSX)는 지금처럼 `SpaModules`에 둡니다. 범위를 넓히지 않습니다.

### 저장

| 층 | 저장할 곳 | 근거 |
|---|---|---|
| 1 | `analysis_symbol`(파일 = kind `SCRIPT_MODULE`), `analysis_method`(함수), `analysis_relation`(CALLS) | 기존 호출 그래프 Tool이 그대로 동작함. `parameters_json`과 `properties_json`은 그대로 쓸 수 있음 |
| 2 | `analysis_method.properties_json`(attrs, options, widgets, urls, `ruleAt`) | 함수에 딸린 사실임 |
| 3 | `analysis_resource`(type `UI_WIDGET`: name, 버전, options, events, classNames) | 이미 범용 키·값 테이블이 있음 |
| 4 | `analysis_resource`(type `UI_USAGE`) 또는 `analysis_relation`(화면 → 위젯) | 화면별·위젯별 조회 |

`kind`의 주석이 Java 기준으로 적혀 있으므로, 스키마 주석과 `docs/11`은 같이 고쳐야 합니다. DDL을 바꿀 때는 CLAUDE.md 원칙대로 사람이 반영합니다.

### 단계와 규칙

- **SCAN**: 라이브러리 파일을 `LIBRARY`로 분류합니다. 경로나 이름 규칙(`*.min.js`, vendor 폴더)은 규칙 파일에서 정합니다. LIBRARY는 카탈로그만 뽑고, 일반 스크립트 분석과 청크·임베딩 대상에서는 뺍니다. 7MB짜리 원본이 RAG에 들어가면 검색 품질이 떨어지기 때문입니다.
- **DECLARE 계열에 스크립트 Pass 하나**: 파일 하나씩 파싱하고, 층 1·2·4의 행을 쓴 뒤 AST를 버립니다. DB 기반 파이프라인 원칙을 지킵니다.
- **규칙 파일에 새 절**: 예를 들어 `ui:` 절에 위젯 생성 모양, 속성 읽기 모양, 라이브러리 카탈로그 추출 모양을 적고, 처리기를 하나 둡니다. 원칙대로 절 하나에 처리기 하나이고, 결과에는 `ruleAt`를 남깁니다.
- `ScreenLinker`의 `ScriptFunctions`는 나중에 저장된 층 1을 읽도록 바꿀 수 있습니다. 다만 처음에는 건드리지 말고 두 결과를 비교만 하는 쪽이 안전합니다.
- 증분 분석과 전체 분석의 결과가 같아야 한다는 규칙도 지켜야 합니다. `.js`를 새로 읽게 되므로 처음 한 번은 새 리비전이 필요합니다.

---

## 4. ai-engine에서 쓰는 세 가지 경로

### 경로 A. 참고 기능 묶음에 스크립트를 붙이기: 가장 먼저, 비용 작음

지금 `KnowledgeFeatureTool`은 참고 기능을 화면부터 SQL까지 모아 Markdown으로 씁니다. 여기에 두 가지를 더합니다.

- 그 화면이 부르는 **공통 함수의 계약(층 2)**
- 그 화면이 쓰는 **위젯의 카탈로그(층 3)**

설계와 개발 Agent가 이미 이 묶음을 읽고 있어서, 새 Tool 없이 바로 효과가 납니다. 실행 0bc967d2의 결함(`json_string`을 팝업 쪽에서 풀지 않음)이 이 경로로 줄어들 것으로 봅니다.

### 경로 B. 새 knowledge Tool과 엔진의 사전 수집

- `knowledgeScriptFunction(name)`: 정의, 계약, 쓰는 화면, 호출 예 2~3개를 돌려줍니다.
- `knowledgeWidgetUsages(widget, option?)`: 이 프로젝트의 사용 예와 이 버전의 옵션·이벤트를 돌려줍니다.
- Agent가 알아서 부르기를 기다리지 않습니다. 개발 앞에 **TOOL step**을 두고, 설계서에 나온 식별자로 위의 Tool을 먼저 불러 `state`에 넣습니다(지난번 안 2). 실행 5def8189에서 문서 검색이 설계 단계 2번뿐이었던 문제가 여기서 해결됩니다.
- 어떤 식별자를 찾을지(`kendo\w+`, `genexon\.\w+`)는 프로젝트 Skill이 정합니다. Tool과 엔진은 Kendo도 genexon도 모릅니다.

### 경로 C. 생성된 코드를 카탈로그로 검사하기: 지어낸 것을 기계로 잡음

개발 결과는 dev-resources에 있어서 knowledge가 분석하지 않은 코드입니다. 그래서 검사는 이렇게 나눕니다.

- knowledge에 **"코드 조각을 이 프로젝트 카탈로그로 점검하는 API"**를 둡니다. 파서와 카탈로그를 가진 쪽에서 판단하기 위해서입니다.
- ai-engine의 `checkSources`는 바뀐 파일을 보내고 결과를 warnings와 problems에 합칩니다.
- 이 검사로 잡을 수 있는 것:
  - **없는 래퍼 함수 호출**(실행 0bc967d2의 `genexon.popData`)
  - 위젯에 없는 옵션
  - 래퍼가 읽지 않는 속성(오타)
  - 라이브러리가 쓰지 않는 class 선택자(실행 42359899의 `k-grid-destroy`)

---

## 5. 한계와 위험

| 한계 | 설명 | 대응 |
|---|---|---|
| 런타임 동작 | `this` 바인딩, 데이터 모양(문자열 배열 + `dataTextField` → undefined)은 정적으로 일부만 잡힘 | 자주 나오는 것만 규칙으로 두고, 나머지는 화면 연기 검사(지난번 안 4)로 잡음 |
| 동적 이름 | `gx[fn]()`, `$(s)[widgetName](opts)` | 원칙대로 세기만 하고 연결하지 않음 |
| 라이브러리 추출 | 라이브러리마다 모양이 다르고, source map이 없으면 일부만 추출됨 | 규칙 파일로 라이브러리마다 추가하고, 안 되는 부분은 문서 업로드로 보완 |
| 래퍼의 다양성 | 현장마다 래퍼 스타일이 다름(속성, 옵션 객체, prototype) | 층 1은 범용, 층 2의 모양은 규칙 파일로 |
| 비용 | 파서 도입, 스키마 변경, 새 리비전, 문서 갱신 | 아래처럼 단계를 나눔 |
| 정확도 검증 | 잘못 뽑은 계약은 LLM을 오히려 확신하게 만듦 | HI-Japan 때처럼 독립 grep 결과와 숫자를 맞춰 보고, 샘플 앱 README에 기댓값을 둠 |

---

## 6. 권하는 순서

1. **knowledge 층 1 + 층 4**: 스크립트 함수와 위젯 사용을 저장합니다. testApp에서 grep 결과와 개수를 맞춰 봅니다(지금 확인한 값: genexon 함수 16종, 위젯 6종).
2. **ai-engine 경로 A**: `KnowledgeFeatureTool` 묶음에 붙입니다. 바로 효과를 측정할 수 있습니다.
3. **knowledge 층 2 + 층 3**(규칙 파일 `ui:` 절, Kendo 규칙)과 **경로 C**(점검 API와 `checkSources` 연결)
4. **경로 B**: Tool 두 개와 개발 앞의 수집 step
5. 효과를 본 뒤 층 5(설명 카드)를 판단합니다.

효과 측정은 지난번처럼 실행 5def8189, 42359899, 0bc967d2의 입력을 재현테스트로 3번 이상 다시 돌려 전후를 비교하는 방식을 권합니다.

진행하신다면 1단계부터 `docs/11` 기준으로 상세 설계(테이블 컬럼, 규칙 파일 모양, Pass 위치)를 먼저 정리해서 보여 드리겠습니다. 스키마를 바꾸는 작업이 들어가므로 구현 전에 확인을 받겠습니다.

---

## 질문

clear

---

## 답변

대화를 비우려면 앞에 슬래시를 붙여 `/clear`를 입력해 주세요. 지금처럼 "clear"만 쓰면 일반 메시지로 전달되고 대화 내용은 그대로 남습니다.

지금까지 정리한 UI 스크립트 분석 방안은 저장소나 메모리에 따로 기록하지 않았습니다. 그래서 비우고 나면 다음 대화에서는 이어서 볼 수 없습니다. 남겨 두려면 비우기 전에 말씀해 주세요. 메모리나 `docs/temp/`에 요약해 두겠습니다.
