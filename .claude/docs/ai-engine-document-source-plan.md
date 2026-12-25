# SM 산출물을 원본(JSON)과 사람용 문서로 나누기 — 설계와 실행 계획 (2026-12-24)

상태: **구현·전체 실행·문서 끝(4.22.0~4.33.0, 2026-12-25).** 남은 것은 맨 끝 "다음에 이어서 할 것"의 결정 원장 파일 복원과 동작 검증 비용(방향을 사용자와 정한 뒤). 설계 Opus · 구현 Sonnet. 이어서 할 때 이 문서를 먼저 읽고, 맨 끝 "진행 기록"에 적는다.

## 1. 왜 바꾸나

### 1.1 본 것 (2026-12-24, Windows 실행 두 개)

`REQ-20261223-001/20261224-0800`(영향도·설계 승인까지)과 `REQ-20261222-001`의 실행 `1613b608`(개발·동작 검증까지)의 산출물을 사람이 읽는 눈으로 판정했다.

| 문서 | 판정 | 걸린 것 |
|---|---|---|
| 요청서 `00.request.md` | 쉬움 | 기본안 문장의 따옴표 겹침 |
| 요구 명세 `01.customer_requirement.md` | 쉬운 편 | 답이 난 질문이 남음 |
| 본뜰 기능의 코드 `02-1.reference-code.md` | 개발자에게 쉬움 | - |
| 영향도분석서 `02.impact.md` | 보통 | 절대경로, ID만 나열, 엔진 말투(`arch1`, `history [2]`, `==>>`, `instruction`), 구분 표와 변경 대상의 어긋남 |
| 영향 후보 `02-3.impact-candidates.md` | 어려움 | 패키지 전체 이름이 이어진 "닿은 길", 풀이 없는 거리·신뢰도, 서버 오류 문장 |
| 영향 후보 판정 `02-4.impact-judgement.md` | 보통 | 이유 칸이 메소드 이름으로 가득한 문단, `changes`·`pass-through` |
| 설계서 `03-1.design.md` | 어려움 | 코드 30줄 넘게 표 칸에 `<br>`로 이음, 가상 사례 값(C-1001) 그대로 |
| 태스크아이템 `03-2.taskitems.md` | 어려움 | 내용 없이 "설계서 몇 줄" 가리킴, 칸마다 절대경로 넷 |
| DDL `03-3.ddl(데이터베이스).md` | 아주 쉬움 | - |
| 테스트 시나리오 `03-4.testscenario.md` | 보통 | 확인할 것에 코드 설명, `dataWarning`·`noop`, 행동 ID가 틀린 줄(10번째 줄 `B-05-예1`인데 내용은 `B-08-예2`) |
| 결정 항목 `decisions.json`(화면에 보임) | 어긋남 | D-01 임시안 이름 `PAY_SUSP_NTFC_DD`/`PAY_SUSP_RSN`을 "기본안대로" 확정했는데 설계서·DDL은 `SUSD_NTF_DD`/`SUSD_RSN` |
| 동작 검증 기록 `verification-records.json` | 보통 | `observed`가 16건 모두 `화면`, 컬럼 이름과 코드 값 위주의 근거, `replayChecks 13단계`, 기준이 바뀐 지난 PASS가 그대로 남음, 요청 폴더에 남지 않음(`takeRecords`가 읽고 지운다) |

### 1.2 뿌리

영향도분석서·설계서·태스크아이템은 Agent가 마크다운으로 직접 쓰고(`writeFile`/`appendFile`/`editFileTexts`), 뒤 step과 Tool이 같은 파일을 읽는다(`readMarkdownTable`, `readMarkdownSection`, `checkDocuments`의 `cellsOf`, `syncDecisions`의 절 읽기). 한 파일이 **기계 입력**과 **사람이 승인할 문서**를 함께 맡으니 기계 쪽 요구(절대경로, 코드 원문을 칸에, 엔진 표시)가 늘 이긴다.

그 결과 사람이 읽기 어렵고, 마크다운 형식을 지키느라 생기는 고치기 고리도 있다. step50 `fix`(86-설계 문서 형식 고치기)의 지시 대부분이 닫히지 않은 코드 블록, 칸 수 어긋남, 크기 초과다. 문서끼리 어긋남(결정과 설계, 시나리오 줄과 근거)도 글끼리라 기계로 잡을 수 없다.

### 1.3 이미 맞는 모양

요구 명세가 본보기다. `sm-requirement-analyze-agent`가 출력 스키마로 답하고 → step88 `writeJson`이 `01.customer_requirement.json`에 저장 → step92 `renderTemplate`이 사람용 `01.customer_requirement.md`를 그린다. 고칠 때도 원본을 고치고 다시 그린다. 테스트 시나리오(`state.scenario` → step151)와 영향 후보 판정(step102)도 그리기는 이미 이렇게 한다.

## 2. 목표 구조

**원칙: 원본은 기계가, 문서는 원본에서 그린다.**

- 원본: 작업 폴더의 `*.json`. Agent는 원본에만 쓴다. 뒤 step·Tool·Agent의 정밀 입력도 원본이다.
- 사람용 문서: 같은 이름의 `*.md`. `renderTemplate`만 쓴다. 사람도 Agent도 고치지 않는다. 고칠 때는 원본을 고치고 다시 그린다.
- 다시 그리기는 결정적이다. 같은 원본이면 같은 문서다. 그래서 기준 사본 비교(`diffFiles`)는 그린 문서끼리 비교해도 된다.

### 2.1 문서별 적용 (모든 산출물)

| 문서 | 지금 | 바뀐 뒤 원본 | 할 일 |
|---|---|---|---|
| 요청서 `00.request.md` | DB → `SmDocumentWriter` | 그대로(DB) | 그리기 규칙만: 기본안 따옴표 |
| 요구 명세 | JSON → 그림 | 그대로 | 그리기 규칙만: 답이 난 질문 처리, ID 이름 |
| 본뜰 기능의 코드 `02-1` | Tool이 모아 씀 | 그대로 | 그리기 규칙만: 경로 상대화 |
| 영향도분석서 `02` | Agent가 md | `02.impact.json` | 원본화(가장 큼) |
| 영향 후보 `02-3` | Tool이 md | 후보 목록은 이미 state | 사람용은 요약만, 상세는 판정 Agent 입력 전용 |
| 영향 후보 판정 `02-4` | state → 그림 | 그대로 | 그리기 규칙만: 이유 한 줄 + 근거 위치 |
| 설계서 `03-1` | Agent가 md | `03-1.design.json` | 원본화 |
| 태스크아이템 `03-2` | Agent가 md | `03-2.taskitems.json` | 원본화(가장 작음, 먼저) |
| DDL `03-3` | Agent가 md | 설계 원본의 `ddl` 칸 | 설계서 원본에서 함께 그림 |
| 테스트 시나리오 `03-4` | state → 그림 → **md를 다시 읽음**(step152) | `03-4.testscenario.json` | 원본 저장, step152를 원본 읽기로, 줄 검사 |
| 결정 항목 `decisions.json` | 원본(Tool이 md 절에서 합침) | 그대로 | 들어오는 길만 바꿈(원본 문서의 `decisions` 목록에서), 확정 값 칸 |
| 동작 검증 기록 | 원본(JSON) → state, 파일은 지움 | 그대로 | 사람용 `05.verification.md` 새로 그림 |
| 개발 코드 `dev-resources/` | 코드 | 그대로 | 대상 아님(코드 주석 규칙은 Agent Skill 몫) |

## 3. 엔진에 더할 범용 부품

전부 범용이다. 특정 Workflow·문서·업무의 낱말을 Tool·주석·설명에 쓰지 않는다. 문서 모양(스키마, 템플릿, 검사 규칙)은 Workflow 정의에 둔다.

### 3.1 원본에 쓰는 Tool (`tools.file`, `@ReplaySafe(write = {"filePath"})`)

`FileTool.recordItem`을 넓히고 둘을 더한다.

| Tool | 하는 일 |
|---|---|
| `recordItem(filePath, item, key?, list?)` | `list`가 있으면 파일을 객체로 보고 그 이름의 목록에 넣거나 바꾼다. 없으면 지금처럼 파일 전체가 목록이다(하위 호환) |
| `removeItem(filePath, keyValue, key?, list?)` | 목록에서 항목 하나를 뺀다 |
| `setFields(filePath, fields)` | 객체 파일의 목록이 아닌 칸(요약 같은 것)을 쓴다 |

- Agent는 항목을 하나 정할 때마다 바로 적는다. 긴 문서를 한 번에 쓰다 출력 한도에 걸려 다 잃는 일이 없다(지금 `document-writing` Skill이 writeFile/appendFile 나누기로 막는 것).
- 코드처럼 긴 값도 Tool 인자는 이미 JSON으로 전달되므로 지금 `writeFile`의 `fileContents`와 위험이 같다.

### 3.2 원본 검사 Tool

| Tool | 하는 일 |
|---|---|
| `checkJson(filePath, schema)` | Picoschema(엔진이 Agent 출력 검사에 쓰는 것 재사용)로 원본을 검사해 `{route: ok|problem, problems[]}`를 돌려준다. 마크다운 형식 검사를 대신한다 |
| `checkLinks(sources, rules)` | 원본끼리 참조를 맞춘다. 규칙 = `{from: 문서.목록[].칸, to: 문서.목록[].칸, kind: exists|equals|contains, message}`. 예: 설계 변경의 행동 ID가 명세에 있는가, 시나리오 줄의 행동 ID가 근거의 행동과 같은가, 확정한 결정의 값이 설계 원본에 들어 있는가 |

### 3.3 그리기 전 준비 Tool

`MarkdownTemplate`은 지금 원칙(조건식·계산 없음, 앞 TOOL step이 고른다)을 지킨다. 그래서 표시용 값은 그리기 전 TOOL step이 만든다.

| Tool | 하는 일 |
|---|---|
| `labelIds(items, field, dictionary, idField?, nameField?, outField)` | 항목의 ID 칸(글자 하나 또는 목록)을 `B-10(이미 정지된 계약 재등록 차단)`처럼 이름 붙인 글로 만들어 `outField`에 넣는다. 사전은 다른 원본의 목록 |
| `diffPairs(items, beforeField, afterField, outField, context?)` | 항목마다 변경 전·후로 unified diff 글을 만든다. LLM이 diff를 쓰지 않는다 |
| `relativePaths(items, field, root, outField?)` | 절대경로를 루트 기준 상대경로로 바꾼다(옛 원본·Tool 결과용. 새 원본은 처음부터 상대경로) |

### 3.4 경로 규칙

- 원본의 파일 경로는 **기준 소스 루트 기준 상대경로**(`/` 구분)로 저장한다.
- 파일을 여는 Agent·Tool에는 `source_dir`(이미 모든 해당 Agent 입력에 있음)를 함께 준다. 절대경로가 필요한 Tool 인자는 Agent가 `source_dir` + 상대경로로 만든다. 지금 `03-2`의 절대경로는 개발 Agent가 `source_dir`로 다시 계산하고 있어 바꿔도 동작이 같아야 한다 — 태스크아이템 단계에서 확인한다.

### 3.5 사람용 문서 그리기 규칙 (모든 템플릿 공통)

1. 맨 위에 "한눈에": 개수와 결론(고칠 파일 수, 새 API 수, 판정 결과 분포, 열린 결정 수). 원본에서 센다(`countBy` 같은 기존 Tool이 없으면 3.3에 하나 더).
2. ID는 처음 나올 때 이름을 붙인다(`labelIds`). ID만 나열한 칸을 두지 않는다.
3. 코드는 표 밖. 표에는 파일·위치·이유·행동만, 그 아래 파일마다 diff 코드 블록.
4. 경로는 상대경로.
5. 엔진 표시(`by`, `key`, `arch1`, `history [n]`, `==>>`, `dataWarning`, `noop`, step id, Tool 이름)는 원본에만 둔다.
6. 같은 접두어가 다른 것을 가리키지 않게 한다. 지금 `D-`가 완료 조건(명세)과 결정 항목 둘 다다 → 결정 항목은 `Q-`(명세 질문과 합치지는 않음, 접두어만) 또는 완료 조건을 `DONE-`로. **사용자 결정 항목(5절).**
7. 가상 사례 값과 실제 시험 값을 섞지 않는다. 설계의 예시 표는 명세 예시 ID만 가리키고 값은 시나리오의 시험 데이터를 보라고 한다.

## 4. 문서별 상세

스키마는 초안이다. 칸 이름은 영어 camelCase, 화면 글은 한국어. 구현 때 지금 md의 절을 하나씩 대조해 빠진 칸이 없게 한다(지금 템플릿·Skill·step이 읽는 절 이름을 grep으로 모두 찾아 대응표를 진행 기록에 남긴다).

### 4.1 태스크아이템 `03-2.taskitems.json` (먼저)

```
{ items: [ { id: "TASK-ITEM-01", behaviors: ["B-02", ...], purpose, files: ["db/03-biz-schema.sql", ...],
             changeRefs: ["CH-03", ...],   // 설계 원본의 변경 항목 id. 설계 원본화 전에는 글(change)로 둔다
             change, dependsOn: ["TASK-ITEM-01"], doneWhen, status: "대기|진행|완료|보류" } ] }
```

- 쓰는 곳: step12 `sm-architect-agent`(지금 `03-2.taskitems.md`를 writeFile). 바뀐 뒤 `recordItem(list: items)`.
- 읽는 곳: step14 `readFiles`(개발 Agent 입력 `taskitems`) → 원본 JSON을 넘긴다. step68·step57·step76·step34의 `taskitems` 입력도 같다. step50 `checkDocuments` → `checkJson`.
- 고치는 곳: step25·step37 `document-revise-agent`, step50 `fix` → 원본을 `recordItem`/`removeItem`으로.
- 그리는 곳: 새 step(번호 = 최댓값+1, 지금 최댓값 step187) `renderTemplate` → `03-2.taskitems.md`. `labelIds`(행동 이름), 상대경로.
- 사람용 칸: 번호 · 목적 · 바꿀 파일(상대경로) · 행동(이름 붙임) · 먼저 할 일 · 완료 기준 · 상태. "설계서 몇 줄 참고"는 없애고, 설계 원본화 뒤에는 설계 변경 항목의 이름을 붙인다.

### 4.2 설계서 `03-1.design.json` (+ DDL)

```
{ summary: [..], changes: [ { id: "CH-01", file, location, before, after, reason, behaviors: [..] } ],
  renames: [..], legacyMapping: [ { existing, newBehavior, ifNotWhy } ],
  apis: [ { method, url, request, response } ], ddl: [ { title, sql } ], exceptions: [..],
  checks: [ { behavior, steps, expect } ], examples: [ { exampleId, howToGetData, howToCheck } ],
  regression: [ { candidateId, name, verdict, whatToCheck } ], verifyProposal,
  decisions: [ { text, options?, provisional?, values?: [..] } ], history: [..] }
```

- `before`/`after`는 원문 그대로(지금 표 칸의 `<br>` 대신 진짜 줄바꿈). 사람용은 `diffPairs`로 그린다.
- `regression[].whatToCheck`: 지금 "회귀만"만 있던 칸에 무엇을 다시 볼지 한 줄(판정 원본의 이유에서 가져오거나 Agent가 적음).
- DDL은 `ddl`에서 `03-3.ddl(데이터베이스).md`를 그린다(파일 이름·화면 설정 `decision-documents-design`은 그대로).
- 쓰는 곳: step12(지금 writeFile/appendFile/editFileTexts) → `recordItem`/`setFields`. `sm-architect-agent`의 `requiredWrites`·`requiredTools`가 파일 이름을 가리키면 함께 바꾼다(3.5.0의 "knowledgeTableUsage 전에는 writeFile을 막는다"는 recordItem으로).
- 읽는 곳: step14(개발 입력 `design`), step35·step174(`design_file`), step149(시나리오 `design`), step127, step34, step86 `checkDocuments`(크기) — 정밀 입력은 원본, 이해용은 그린 문서. Agent마다 진행 기록에 무엇을 줬는지 적는다.
- 검사: step50을 `checkJson` + `checkLinks`로. 지금 `requiredTexts`(수정 필요 판정 후보가 설계에 있는가)는 `checkLinks`(판정 원본 `mustChange[].id` ⊂ 설계 `regression[].candidateId` 또는 `changes`)로.
- 결정: `decisions` 목록 → `syncDecisions`(4.5).

### 4.3 영향도분석서 `02.impact.json`

```
{ classification: [ { request, behaviors, kind: "신규|변경|재사용·연결|해당 없음", reason } ],
  targets: [ { id: "T-01", type, target, file, behaviors, change } ],
  changes: [ { behaviors, purpose, file, location, change, targetId } ],
  newItems: [ { title, what, where: [..], references: [..] } ],
  referenceFeatures: [ { file, why } ], decisions: [..], notApplied: [..], history: [..] }
```

- **"현재 코드" 절은 원본에 두지 않는다.** `changes[].file`+`location`으로 그리기 전 TOOL step이 원본 소스에서 줄을 읽어 넣는다(`readFileLines` 범용, 여러 개면 새 범용 `readFileSlices`). LLM이 코드를 옮겨 쓰지 않아 출력 토큰이 줄고 옮겨 적다 틀리는 일이 없다.
- 쓰는 곳: step08 `sm-analyze-impact-agent`, step26·step38 `document-revise-agent`.
- (구현하며 바꾼 것, 2026-12-25) step46·78·157은 그린 `02.impact.md`의 '참고 기능'·'신규' 절을 그대로 읽는다. 템플릿이 '참고 기능'을 `- 진입점 (이유)` 줄과 `- 프로젝트: ID` 줄로만 그려야 하며 단위 시험으로 지킨다.
- 읽는 곳(지금 md를 읽는 step 전부): step07·step78·step98·step104·step133·step146·step157·step144·step145·step168·step158·step160·step10·step115·step113·step46. 표·절 읽기는 원본 읽기(`readJson` + 기존 `joinLists`/`filterList`)로. `replaceInFile`로 결정 절에 올리던 step144·step168은 `recordItem(list: decisions)`로.
- `checkLinks`: 구분이 "해당 없음"인 행동이 `targets`/`changes`에 있으면 문제.
- 이어받기: `carry-over-documents`(application.yml `dstone.ai.sm.carry-over-documents`)에 `02.impact.json`을 더한다. 옛 요청(md만 있음)의 처리는 **사용자 결정(5절)**.

### 4.4 영향 후보 `02-3`, 판정 `02-4`

- 후보 문서 `02-3.impact-candidates.md`는 판정 Agent의 재료다. 사람용은 요약(후보 수, 판정 결과 분포, 분석이 못 이은 곳 수)만 `02-4` 맨 위에 넣고, `02-3`은 화면 문서 목록에서 뺀다. **사용자 결정(5절).** 서버 오류 문장(`실패: …(테이블 목록: /tables)`)은 "분석이 못 이은 곳"으로 세고 글은 원본에만.
- 판정 원본(지금 `state` 안): `reason`을 한 줄 결론 `summary`와 상세 `detail`로 나눈다(`sm-impact-judge-agent` 출력 스키마). 사람용은 `summary` + 근거 위치. 상세는 접거나 뺀다.

### 4.5 결정 항목 `decisions.json`

- `DecisionSectionTool.syncDecisions`에 원본 목록 입력(`items`: 원본 문서의 `decisions`)을 더한다. md 절 읽기는 옛 문서용으로 남긴다.
- 항목에 `values`(임시안이나 답의 확정 값 목록, 예: 새 이름)를 더한다. Agent가 `decisions`에 적을 때 함께 적는다(`document-writing` Skill의 임시안 규칙에 칸 하나).
- `==>> 답` 닫기(`ai-engine-decisions.md` 6절)는 원본의 `closedBy: "B-06"` 칸으로.
- `checkLinks`: 상태가 기본안·답함인 항목의 `values`가 뒤 문서 원본(설계 `changes`·`ddl`)에 들어 있는가. **1.1의 D-01 어긋남을 이것이 잡는다.**
- 사람용 '결정 필요 사항'·'확정한 결정' 절은 템플릿이 그린다. `by`는 사람이면 이름, 기본안이면 "답이 없어 기본안대로"처럼 사람 말로.

### 4.6 테스트 시나리오 `03-4`

- step149 답(`state.scenario`)을 `writeJson`으로 `03-4.testscenario.json`에 저장하는 step을 더한다. step152 `readMarkdownTable`은 원본 읽기로.
- `checkLinks`: 줄의 `item`(행동·예시 ID)이 줄의 근거·확인할 것이 가리키는 행동과 같은가 — 줄 출력에 `evidenceBehaviors`가 없으면, 줄 Agent 출력 스키마의 `item`과 명세의 예시 ID 집합 검사로 시작하고(존재), 내용 일치는 `sm-scenario-write-agent` 출력에 칸을 하나 더해 잡는다.
- 사람용 '확인할 것' 칸에서 코드 설명을 빼려면 Agent 출력이 화면 결과(`expect`)와 코드 근거(`basis`)를 나눠야 한다 — 지금 `expect`에 섞여 있다. 출력 스키마에서 나눈다.

### 4.7 동작 검증 결과 `05.verification.md` (새 문서)

- 검증 결과가 겹쳐진 뒤(step164 근처, 정확한 자리는 구현 때 확인) `renderTemplate`으로 그린다. 원본은 `state.verificationAll`. 같은 내용을 `05.verification.json`으로도 저장해 요청 폴더에 남긴다(`takeRecords`가 기록 파일을 지우는 것은 그대로).
- 항목마다 **최신 판정만 본문**, 기준이 바뀌어 덮인 지난 판정은 "이력". 기준이 바뀐 것은 `expected`가 다른 같은 `id`로 가린다.
- `observed` 값(화면 / 응답·DB 조회 / 코드만)은 칸 대신 표시 하나로 쓰고, "코드만"인 것은 맨 위 "확인 안 된 것"에 모은다(지금 승인 화면이 하는 것과 같게).
- `evidence`를 사람이 본 것(`seen`: 화면 문구·금액)과 DB 근거(`dbEvidence`)로 나눈다(`sm-verifier-agent` 출력 스키마). `회귀-C-01` 같은 ID에는 후보 이름을 붙인다.
- 화면 설정: `assist-documents-develop`과 개발 승인 문서 목록에 더한다.

### 4.8 도우미 [반영]

지금 `SmAssistService.applyProposal`은 md 글의 before→after 바꾸기다. 그린 문서를 고치면 다음 그리기에서 사라지므로 원본을 고쳐야 한다.

- 안(추천): 제안을 항목 단위로 — `{document, list, key, item}` 또는 `{document, list, remove}`. `applyProposal`이 `recordItem`/`removeItem`과 같은 일을 하고(공용 코드로 묶음), 다시 그리기를 부른다. `sm-design-assist-agent` 출력 스키마, `sm-run.js`의 제안 표시를 함께 바꾼다.
- 다른 안: 원본 문서는 [반영] 없이 의견으로만 보낸다.
- **사용자 결정(5절).** 요구 명세는 지금도 도우미가 직접 고치지 않는다(`assist-editable-*`에 없음).

### 4.9 Agent·Skill

- `document-writing` Skill: "원본에 항목으로 적는 법"(recordItem·removeItem·setFields, 항목마다 바로 적기, 경로는 상대경로)을 더하고, writeFile/appendFile 나누기 절은 마크다운을 쓰는 Agent용으로 남긴다. 표 칸 `|` 이스케이프, 코드 블록 닫기 같은 형식 규칙은 원본 Agent에게 필요 없다.
- 바뀌는 Agent: `sm-architect-agent`, `sm-analyze-impact-agent`, `document-revise-agent`(범용이므로 "원본 JSON이면 항목 Tool로"를 Skill·지시로, Agent 본문에 문서 이름을 적지 않음), `sm-impact-judge-agent`(출력 칸), `sm-scenario-write-agent`(출력 칸), `sm-verifier-agent`(출력 칸), `sm-design-assist-agent`(제안 모양), 정밀 입력을 받는 `sm-developer-agent`·`sm-auto-fix-agent`(입력 설명).
- Agent 정의를 바꿀 때마다 버전을 올리고 맨 위 이력에 이유를 적는다. Agent가 실패하면 `ai-engine-agent-principles.md`대로 먼저 분류한다.

## 5. 사용자 결정 (2026-12-24, 여섯 가지 모두 추천안으로 정함)

아래 표의 '추천' 열이 정해진 것이다. 다른 안은 쓰지 않는다.

| 결정 | 추천 | 다른 안 |
|---|---|---|
| 도우미 [반영] 방식 | 항목 단위로 원본을 고침 | 원본 문서는 의견으로만 |
| 옛 요청 이어받기(`02.impact.md`만 있음) | 이어받지 않고 새로 분석(단순, 옛 요청은 시험 재료뿐) | 옛 md를 참고 문서로 넘겨 원본으로 다시 쓰게 함 |
| 사람용 문서의 코드 | diff | 변경 후 전체 |
| 정밀 입력을 받는 Agent(개발·자동 수정·검증·시나리오)에 줄 것 | 원본 JSON | 그린 문서 |
| `02-3` 후보 문서 | 화면 목록에서 빼고 요약만 `02-4`에 | 지금처럼 보이되 요약 절만 위에 |
| 겹치는 접두어 `D-` | 완료 조건을 다른 접두어로(명세 출력 스키마) | 결정 항목 접두어를 바꿈 |

## 6. 실행 단계 (순서대로, 단계마다 측정하고 진행 기록)

각 단계는 **구현 → 단위 테스트(`mvn test -DskipTests=false`) → 서버 없는 Workflow 테스트(`WorkflowTestBase`/`ScriptedChatModel`) → 실제 LLM 재현**의 순서다. 실제 LLM 재현은 WSL 사본(다른 포트, 예 8181, 실행 중인 jar를 그 자리에서 다시 빌드하지 않음)에서 step 재현테스트나 `WorkflowStepper`로 한다. 회차: 결정적 변경은 시험 + 1회, Agent 출력이 바뀌는 변경은 2회(갈리면 3회), 앞 회차가 불합격이면 멈춘다(`feedback_economical-measurement`).

### 단계: 공용 부품
3절의 Tool과 `syncDecisions` 원본 입력. 단위 테스트만(파일 쓰기·검사·diff·이름 붙이기, 하위 호환: `list` 없는 `recordItem`, md 절 읽는 `syncDecisions`). Workflow는 아직 바꾸지 않는다.

### 단계: 결함 먼저 (구조와 별개로 바로 이익)
- (옮김) 시나리오 원본화는 '도우미 [반영]' 단계로 옮겼다. 도우미가 지금 `03-4.testscenario.md`를 직접 고치므로(`assist-editable-design`), step152가 원본을 먼저 읽게 되면 도우미 수정이 실행에 닿지 않는다.
- 검증 결과 문서(4.7)의 저장·그리기(출력 칸 나누기는 뒤 단계). 실행 `1613b608`의 기록으로 그려 보고 사용자에게 보여 준다.

### 단계: 태스크아이템 원본화 (4.1)
- 합격: REQ-20261223-001 설계 단계를 재현(step12부터 설계 승인 앞까지) 2회 — 항목 수·행동 연결이 옛 md와 같거나 나음, 설계 단계 시간·출력 토큰이 늘지 않음, 형식 고치기 고리(step50 fix) 호출 0, 개발 step17 재현 1회에서 같은 파일을 고침.
- 사람용 문서를 사용자에게 보여 주고 읽기 판정을 받는다.

### 단계: 설계서 원본화 (4.2 + 4.5의 values 검사)
- 합격: 같은 재현 2회 — `changes` 수와 파일이 옛 설계서와 대응, DDL 동일, `checkLinks`가 D-01 같은 어긋남을 심어 둔 입력에서 잡음, 맴돎(RUNAWAY) 수가 오늘 기준(`ai-engine-tuning.md` 2026-12-24)보다 늘지 않음.

### 단계: 영향도 원본화 (4.3, 4.4)
- 가장 많은 step이 바뀐다. 시나리오 따라가 보기(step141)와 판정(step100)이 받는 입력이 같아야 한다 — 바꾸기 전 입력 JSON을 스냅숏에서 떠 두고, 바꾼 뒤 같은 값이 나오는지 비교(LLM 없이).
- 합격: 검토용 분석(영향도 승인까지) 재현 2회, 판정·시나리오 결과가 바꾸기 전 범위 안.

### 단계: 출력 칸 나누기 (4.4 판정 summary, 4.6 expect/basis, 4.7 seen/dbEvidence)
Agent 출력 스키마만 바꾸는 단계. 각 Agent를 재현 2회.

### 단계: 도우미 [반영] (4.8, 결정에 따라)
화면 시험 포함(브라우저로 제안 → 반영 → 다시 그린 문서 확인).

### 단계: 마무리
- 전체 실행 1회(요청 하나, 개발 승인까지).
- 문서: `docs/05.dstone-ai-engine/12.definition-api-operations.html`(sm 산출물·Tool 레퍼런스), `.claude/docs/ai-engine-features.md`·`ai-engine-history.md`(sm-workflow 절), `CLAUDE.md` 표에 이 문서 한 줄(이미 넣음), `docs/05` 8.x 절의 산출물 설명.
- 다 쓴 옛 경로(md 절 읽기 전용 분기)는 옛 요청 처리 결정에 따라 지우거나 남긴다.

## 7. 구현하는 쪽(Sonnet)이 지킬 것

- `CLAUDE.md`의 ai-engine 규칙 전부. 특히: YAML에 로직 없음, Workflow 전용 Tool 금지, 새 Tool은 범용·`@ReplaySafe` 경로 인자 빠짐없이, `ChatClient`는 `AgentExecutor`로, 정의 개수 단정 테스트 금지.
- 저장소 규칙: 람다·메서드 참조 금지, Lombok 금지, 주석은 쉬운 한글(`friendly-comments`), JavaDoc 설명은 `<pre>…</pre>`, 한국어 문장은 humanizer 지침.
- step id는 `stepNN`, 한 번 정하면 바꾸지 않고 새 step은 최댓값+1(지금 step187). 흐름 순번은 `name` 앞 `NN-`. 사용자에게 step을 말할 때는 name으로.
- 모든 Tool·주석·문서·측정 설명에 특정 앱·업무 낱말을 쓰지 않는다(이 계획서의 1절 예시는 판정 근거로만 남긴 것).
- sm-workflow를 바꿀 때마다 `version`을 올리고 이유는 `ai-engine-history.md`에.
- 5절 결정이 필요한 단계에 닿으면 멈추고 사용자에게 묻는다. 커밋은 사용자가 시킬 때만.
- 단계가 끝날 때마다 아래 "진행 기록"에: 바꾼 파일(메소드·step), 시험 결과(숫자), 남은 것.

## 8. 하지 않는 것

- 다 쓴 마크다운을 다시 읽어 사람용 사본을 따로 만드는 길(덧대기). 칸 모양이 바뀔 때마다 깨지고 문서끼리 어긋남은 못 잡는다.
- 사람용 문서를 사람이나 Agent가 직접 고치게 두기.
- 개발 코드(`dev-resources`)의 모양 바꾸기.

## 진행 기록

### 단계: 공용 부품 (2026-12-24, 커밋 2f4a97f1)

- `FileTool`: `recordItem`에 `list` 인자, 새 `removeItem`·`setFields`.
- 새 `JsonCheckTool`(`checkJson`, `checkLinks`: exists·contains), 새 `ItemViewTool`(`labelIds`, `diffPairs`, `relativePaths`), `LineDiff.diff(before, after, context)`.
- `DecisionSectionTool.syncDecisions`: `items` 원본 입력, 항목의 `values`. 열린 항목은 새 값, 닫힌 항목은 고정, 직접 답하면 임시안 값을 지운다.
- 시험: `net.dstone.ai.tools.file.*Test` 81건 모두 통과. 서버 기동·Workflow 테스트·실제 LLM은 하지 않았다.
- 남은 것: `checkLinks`의 `equals`(짝짓는 기준이 정해지지 않아 미구현), `decisions[].options`는 읽지 않음, `setFields`는 글자 목록은 쓰고 객체 목록만 막는다(설계의 "목록이 아닌 칸"과 다름).

**설계자 검토(2026-12-24).** 코드를 diff로 읽음: 람다·업무 낱말 없음, 하위 호환(`list` 없는 `recordItem`, `items` 없는 `syncDecisions`) 테스트로 고정. 직접 다시 돌림: `tools.file` 테스트 포함 704건 실패 0, 새 Tool이 든 채 스프링 기동 `SampleAgentSkillTest` 8건 통과(Tool 이름 겹침 없음).
- 받아들임: `setFields`가 글자 목록은 쓰는 것(요약 같은 칸 때문), `values` 규칙(열린 항목은 새 값, 닫힌 항목 고정, 직접 답하면 임시안 값 지움).
- 다음에 할 것: `checkLinks`에 규칙 칸 `required: true`(from이 아무 값도 못 고르면 problem — 경로 오타가 ok로 지나가는 것 막기). `equals`는 쓰는 곳이 생길 때 짝 기준과 함께 정한다. `decisions[].options`는 결정 화면 단계에서.
- 주의: 같은 때 다른 세션이 `SmAssistService.java`와 `SmAssistTabEscapeTest.java`를 고치고 있다. 이 계획의 작업이 아니다. 섞어 커밋하지 않는다.

### 단계: 결함 먼저 (2026-12-24, sm-workflow 4.22.0, 커밋 35663a9c)

- `JsonCheckTool.checkLinks`: 규칙 칸 `required`(from이 값을 하나도 못 고르면 problem, value는 빈 글, where는 from 경로).
- 새 범용 `DataTool.countBy(list, field, values)` → `{total, by}`(`DataLogic.countBy`). 템플릿이 목록 길이를 세지 못해서 더했다.
- `sm-workflow` 4.22.0: step124 → step188~194(14-15 ~ 14-21) → step36. `05.verification.json`·`05.verification.md`를 만든다. 어느 step이 실패해도 step36으로 간다. ID 이름은 행동 `when`, 예시 `case`, 회귀 대상 `title`.
- `application.yml` `assist-documents-develop`에 `05.verification.md`. 개발 승인의 `decision-documents-*` 설정은 없어 더하지 않았다(결정 항목이 없는 문서).
- 시험: 고른 묶음 217건 중 실패 12건. 바꾸기 전 정의·시험으로 돌려도 같은 12건이 실패한다(`SmDecisionFlowTest` 7, `SmKeepFixesTest` 3, `RequiredToolsTest` 1, `SmStaticCheckTest` 1). `tools.file` 테스트와 `SampleAgentSkillTest`는 통과. 실제 LLM은 부르지 않았다.
- 실제 기록 16건으로 그린 문서: `temp/doc-source/05.verification.md`.
- 남은 것: (1) 두 파일이 작업 폴더에 생겨, 다음 회차의 바뀐 파일 확인(step40)의 `summary`·`diff`에 섞인다. diff는 3만 자에서 잘리고 `05.*`가 `dev-resources`보다 앞이라 코드 diff가 밀릴 수 있다. (2) 재개발 뒤 검증을 건너뛰면 지난 회차의 문서가 남는다. (3) 디자이너 배치(`sm-workflow.layout.json`)에 새 step이 없다. (4) `steps` 데이터 속 Tool 이름은 그대로다(출력 칸 나누기 단계).

**설계자 검토 후속 (2026-12-24, 커밋 전).**
- `FileSetTool.fileChanges`에 선택 인자 `excludeFiles`(파일 이름 또는 상대경로, 지난 스냅샷에서도 뺌). step40에 `05.verification.json, 05.verification.md`. `FileSetToolChangesTest` 1건 추가.
- `sm-workflow.layout.json`: step188~194를 '[개발자] 판정 정리' 상자에 세로로 넣고 화살표 연결점을 맞춤(JSON 파싱 확인, 화면으로는 보지 않음).
- 시험: 217건 중 실패 12건(기존 것과 같은 목록).
- 지난 회차 문서: 지금 시각이나 회차를 읽는 경로가 없어(`state.now`는 실행 시작 시각) 머리에 "만든 때"는 적지 않았다. 재개발 진입(step65 앞뒤)에서 기존 `deleteFile`/`deleteWorkFile`을 TOOL step 둘로 부르면 지울 수 있다(조사만, 미구현).
- `countBy` 문서는 마무리 단계에서.

### 단계: 태스크아이템 원본화 (2026-12-24, sm-workflow 4.23.0, 커밋 26a56040, 재현 설계 2회·개발 1회 통과)

- `sm-workflow` 4.23.0. step195(설계 새로 쓰기 전 원본 삭제, step11 false·step13 '설계 다시 작성'에서) · step196(`checkJson`, 걸리면 fix 1번) → step197(그리기) · step198(개발 뒤, step86·step77) · step199(컴파일 실패 길, step18·step77). step50의 마크다운 검사에서 태스크아이템을 뺐다. step40 `excludeFiles`에 `03-2.taskitems.md`.
- `recordItem`에 `merge`, `recordItem`·`removeItem`·`setFields`를 `synchronized`와 `FileAccessRule` WRITE로. `renderTemplate`에 `sources`·`labels`·`counts`(읽지 못한 원본은 `data.unread`).
- 도우미 [반영]: `dstone.ai.sm.assist-originals`(document·source·render-step). 원본이 있으면 항목(`list`·`key`·`item`·`remove`)을 고치고 실행에 고정된 정의의 그리기 step을 돌린다. 실패하면 원본을 되돌린다. 원본이 없는 옛 실행은 전처럼 마크다운을 고친다.
- 절 대응표(옛 md 표의 열 → 원본 칸 → 그린 문서):

| 옛 md | 원본 칸 | 그린 문서 |
|---|---|---|
| 번호 | `id` | 항목 제목 |
| 목적 | `purpose` | 항목 제목 |
| 행동 ID | `behaviors` | 행동(명세의 `when`을 붙임) |
| 대상 파일 절대경로 | `files`(source_dir 기준 상대경로, DB만이면 빈 목록) | 바꿀 파일 |
| 변경 내용 | `change` | 할 일 |
| 선행 태스크아이템 | `dependsOn` | 먼저 할 항목 |
| 완료 기준 | `doneWhen` | 완료 기준 |
| 상태(`완료 - 설명`) | `status` + `note` | 상태 |
| 수정 이력 | `history` | 수정 이력 |
| (없음) | — | 한눈에(상태별 건수) |

- 옛 md를 읽던 곳: `files.docs`(step25·37의 documents, step14 `readFiles`), step50 `checkDocuments`, step57·step68의 지시 글 → 모두 원본(json)으로 바꿨다. step188~194는 태스크아이템을 읽지 않아 그대로다.
- 시험: 서버 없는 테스트(아래 최종 보고의 수). 예시 `temp/doc-source/03-2.taskitems.md`(REQ-20261223-001 산출물을 손으로 옮긴 원본에서 그림, 80줄).
- 남은 것: 실제 LLM 재현(합격 기준은 6절), `changeRefs`(설계 원본화 뒤), 행동 ID·선행 항목 존재 검사(`checkLinks`, 설계서 단계에서).

### 단계: 설계서 원본화 (2026-12-24, sm-workflow 4.24.0, 커밋 b1869ac7, 재현 설계 1회·개발 1회 통과)

- 원본 `03-1.design.json`. `03-1.design.md`(step208·210)와 `03-3.ddl(데이터베이스).md`(step201·212·215)는 원본에서 그린다. 새 step은 200~216. DDL은 원본의 `ddl[]`이고, DB 반영이 필요한 변경(`dbChange`)이 있는데 비면 problem이다.
- 원본 검사: 모양 step202, 참조 step206(행동 ID, `changeRefs`, 해당 없음, `dbChange`, 결정의 `values`, 수정 필요 후보).
- 범용 부품: `FileTool.editItemText`, `checkLinks`(`to` 목록, `absent`·`present`, `split`), `renderTemplate`(`filters`·`relative`·`diffs`·`removeIfEmpty`), `syncDecisions`의 `items`, 도우미 `render-steps`. `setFields`는 없거나 빈 칸에는 항목 목록도 쓴다.
- Agent: 개발·자동 수정·동작 검증·시나리오·설계 도우미는 모두 원본(JSON)을 읽는다. 그린 문서는 사람과 리뷰어용이다.
- 미룬 것: 완료 조건 D- 접두어, 결정 D-01과 `values`의 실제 연결(영향도 단계).
- 서버 없는 테스트: 729건 통과(2건 건너뜀, 다른 세션 작업이 들어오기 전).
- 실제 재현(testVueApp 스냅샷):
  - 설계 1회: step12 185초, 19회차, 출력 63.8k, Tool 51회(상한 80), RUNAWAY 0, $0.20. step206이 '해당 없음' 행동을 잡아 fix 1번(9회차, $0.03). 바꿀 파일 14개가 옛 설계와 같고, DDL은 같은 테이블·같은 구성이다. 2회차는 합격이 분명해 생략(사용자 지시: 크레딧 절약).
  - 컬럼 이름은 실행마다 다르다(전 재현 포함). 결정 원장의 임시안 둘째 줄이 영향도분석서의 '확정한 결정' 절에 안 그려져 설계 Agent가 임시안 이름을 보지 못한다. 영향도 원본화에서 고친다.
  - 시나리오 Agent: 31회차까지 출력 200k(옛 재현 11회차 82k)라 중간에 멈췄다($0.51). 첫 회차 입력은 22k → 29k(설계 글 27k자 → JSON 42k자), 소스 읽기 Tool 7회 → 44회, 상한 재시도 2번. 한 번 본 것이라 원인을 JSON 입력으로 단정하지 않는다. 정의는 고치지 않았다.
  - 개발 1회: 첫 회는 `sm-developer-agent`의 [원본을 지키는 법]·[구현하는 법] 절이 편집 중 지워진 채 돌아 무효(테스트는 잡지 못함). 절을 되살린 뒤 72초, 34회차, 출력 13.9k, Tool 65회, 실패 0, $0.13. 설계 변경 20건의 after가 그대로 반영, 파일 14개 일치.

### 설계서 원본화 뒤: 시나리오 Agent 비용 원인 (2026-12-24)

- 설계서 재현에서 `sm-scenario-write-agent`가 출력 20만 토큰(옛 재현 8.2만), 31라운드에도 끝나지 않았다. 같은 설계를 그린 md로 준 비교 1회($0.11)는 9라운드에 끝나 '원본 JSON 때문'으로 보였으나 틀린 결론이었다.
- 로그(`LOGS/dstone-ai-engine/llm/20261224/sm-workflow/b7341dd0-…/134110-step149-…-RUNAWAY-request.json`)를 보면 두 실행 모두 `dbListConnections`가 "등록된 DB가 없습니다"였다(서버 없는 재현 도구는 엔진 DB에 붙지 않아 프로젝트 DB 목록이 없다). JSON 쪽은 "소스와 스키마 파일로 찾겠다"며 시드 SQL을 수십 번 뒤졌고, md 쪽은 시험 데이터 값을 '없음'으로 두고 끝냈다. 갈린 것은 DB가 없을 때의 선택이지 입력 형식이 아니다(Agent 정의 변경도 입력 설명 두 줄뿐).
- 사용자 결정(2026-12-24): 결정 4(시나리오 Agent에도 원본 JSON)는 유지한다. 빈틈은 'DB를 못 쓸 때의 처리'다. 지시문을 덧붙이지 않고 구조로: Workflow가 시나리오 Agent를 부르기 전에 DB 연결 유무를 TOOL step으로 확인해 입력으로 넘기고, 없으면 Agent는 시험 데이터 값을 '없음'으로 두고 경고만 적는다. '출력 칸 나누기' 단계에서 시나리오 Agent를 손볼 때 함께 하고, 측정도 그 1회에 합친다.
- 재현 도구에는 대상 앱 DB가 없다. DB를 쓰는 Agent(시나리오, 동작 검증)의 재현 결과는 실제 운영과 다를 수 있으니 해석할 때 먼저 확인한다.

### 단계: 영향도 원본화 (2026-12-25, sm-workflow 4.26.0, 재현 검토용 분석 1회 통과)

- 원본 `02.impact.json`, `02.impact.md`는 `renderTemplate`(step221, `slices`로 현재 코드)이 그린다. 새 step은 218~231(비우기 218, 모양 219, 읽기 220·226~229, 해당 없음 224, 참조 225, 그리기 221, ID 이름 222·223, 확정한 값 230·231 → step206). step144·168은 `addItems`.
- 범용 부품: `ItemViewTool.sliceLines`, `renderTemplate`의 `slices`, `FileTool.addItems`(+`FileAccessRule`), `assist-originals`의 `locked-lists`, `dstone.ai.sm.hidden-documents`(`02-3`). `carry-over-documents`는 `02.impact.json`.
- Agent·Skill: `sm-analyze-impact-agent` 3.0.0(maxToolCalls 70), `sm-architect-agent` 4.2.0, `sm-requirement-analyze-agent` 3.4.0(완료 조건 `DONE-`), `sm-design-assist-agent` 1.13.0, `handling-instructions`.
- 서버 없는 테스트(`llmcall=false`): 작업 전 732건 실패 0(건너뜀 2), 작업 후 742건 실패 0(건너뜀 2).
- 입력 동등성(옛 실행 639141a9의 영향도분석서를 원본으로 옮겨 그린 뒤 비교): 시나리오 11개(관점·행동), 변경 대상, 구분, 신규 안, 열린 결정, step99 `targets`가 모두 같다. step165·100은 바꾸지 않았고, step100 입력 15건의 후보 글과 변경 글이 step99 결과와 같음만 확인했다. 신규 절은 통째로 `newItems` 한 항목에 옮겼으므로 '신규 안'의 같음은 그리는 경로만 확인한 것이다.
- 옛 문서에는 '해당 없음' 행동 B-07이 변경 대상 T-01에 들어 있어 새 참조 검사(step225)가 잡는다. 의도한 검사다.
- 실제 LLM 재현 1회(2026-12-25, step08~영향도 승인 앞, step99는 옛 결과, 자료 `/app/dstone/temp/doc-source/impact-replay-1/`): 통과, 비용 약 $0.43, 310초. 영향도 Agent 19회차(입력 932k·출력 32k, 옛 425k·19k보다 많다. `recordItem`으로 적느라 회차가 는다), 시나리오 69회차(973k·39k), 판정 85회차(916k·69k). 모양 검사(step219)·참조 검사(step225)는 문제 없이 한 번에 지나 고치기가 돌지 않았다. 고칠 곳 7곳의 위치는 모두 4~14줄로 좁게 잡혀 40줄에서 잘린 것이 없다. '확정한 결정'에 결정 전문과 답이 나온다. 원본 항목 수: 구분 6, 변경 대상 9(T-09는 `removeItem`, 번호는 다시 매기지 않음), 고칠 곳 7, 신규 3, 결정 2.
- 재현에서 찾아 고친 것: '신규' 절의 설명(`what`)이 '행동' 목록 바로 다음 줄에 붙어 마크다운에서 목록 항목 안으로 이어졌다. step221 템플릿에서 설명을 목록 앞에 두고 빈 줄로 떼었고, `SmImpactDocumentTest`에 단정을 더했다.
- 남겨 둔 것(이번 변경 전부터): 기본안으로 확정된 결정의 `answer`가 "답: (답하지 않음) …"으로 저장돼 '확정한 결정'에 "답함: 답: (답하지 않음)"으로 보인다. 현재 코드는 범위마다 40줄에서 잘린다(잘린 줄 수는 문서에 적힌다). `docs/05`의 `14.class-method-reference.html`·`assets/*.js`는 갱신하지 않았다.

### 마무리 — 코드 작업 (2026-12-25, sm-workflow 4.30.0, 커밋 0c03c27c)

- 크기 확인(step86): 검사 대상을 `03-1.design.json`으로 바꾸고, fix가 원본을 항목 Tool로 줄인다. 흐름은 step86 검사 → 넘으면 fix(결정마다 1번) → 그 자리에서 다시 검사 → step198 → 211 → 212(원본에서 다시 그림)다. fix가 실패하거나 그래도 넘으면 그대로 step198로 간다. 줄인 뒤 참조 검사(step206)는 다시 돌지 않는다.
- 도우미 [반영]: 글을 바꾸던 길, `withTabEscapes`, `SmAssistTabEscapeTest`, Agent의 before·after 출력을 지웠다. 옛 제안은 안내와 함께 거절한다.
- 업무 낱말: Java·JS·화면 안내, Workflow의 낡은 주석, Agent·Skill 본문을 고쳤다. `sm-architect-agent`의 '변경 대상' 절 언급은 `impact` 입력이 원본에서 그린 `02.impact.md`라 그대로 뒀다.
- 서버 없는 시험: 758건, 실패 0, 건너뜀 2(작업 전 760. 지운 탭 시험 4건, 더한 시험 2건: 크기 초과 → 원본 축소 → 다시 그리기, 옛 제안 거절). 실제 LLM은 부르지 않았다.
- 남은 것: 전체 실행 1회(Agent·Skill 문구 확인 포함), `docs/05`의 나머지 갱신, `ai-engine-features.md`.

### 단계: 출력 칸 나누기 (2026-12-25, sm-workflow 4.27.0, 커밋 c3b1aa1a)

- 4.4·4.7의 `summary/detail`, `seen/dbEvidence` 대신 기존 칸을 사람용으로 두고 새 칸만 더했다(사용자 승인 2026-12-25). `reason`+`detail`, `expect`+`dbCheck`, `evidence`+`dbEvidence`, `observed`+`dbObserved`.
- 바꾼 곳: Agent 다섯(impact-judge 1.8.0, scenario-write 1.9.0, scenario-line 1.6.0, verifier 4.6.0, verdict-review 1.3.0). step102(판정 상세 절), step151(DB 확인 열), step152(`dbCheck`, 선택 칸), step154(`db_check`), step171(`dbEvidence`), step194(DB·서버 확인 줄), step149·150 fix(`db_aliases`), 새 step232(`08-9-시험 데이터를 볼 DB 연결 확인`, layout 포함). `DbQueryTool.dbFindConnections(prefix)`, `DataLogic.judgeLines`(`dbEvidence`). `docs/05` 14 Tool 표.
- 서버 없는 시험: 748건, 실패 0, 건너뜀 2(작업 전 742건).
- 실제 재현(qwen3.8-27b, 각 1회, 자료 `/app/dstone/temp/doc-source/split-replay/`, 모두 $0.373):

| 재현 | 회차 | 입력/출력 토큰 | 비용 | 결과 |
|---|---|---|---|---|
| 판정(step100~103, 5건×3) | 75 | 809k / 98k | $0.240 | 통과. 5건 모두 회귀만(지난 재현과 같음). 이유 평균 약 120자(전 344자), 메소드·테이블·칸 이름 없음. 출력은 지난 69k보다 많음 |
| 시나리오(DB 없음, step148~151) | 7 | 267k / 32k | $0.079 | 통과. 32줄, '확인할 것'에 테이블·칸 이름 0, `dbCheck` 4줄, 값 '없음'과 경고, 파일 뒤지기 없음 |
| 줄 실행 2줄 + 행동별 모으기(8181 사본) | 15 | 194k / 2k | 검증과 합쳐 $0.039 | 통과. `observed`에 테이블 이름 없음, 1번 줄의 계약번호를 2번 줄이 받아 씀, `dbEvidence`가 모임 |
| 동작 검증 1건 + 다시 보기(8181 사본) | 13 + 1 | 300k / 2k, 2k / 1k | (위에 포함, 첫 실행 $0.015 별도) | 통과. `evidence`에 테이블·칸 이름 없음, `dbEvidence` 분리, 다시 보기 keep |

- 줄·검증 재현은 DDL이 없는 기존 화면을 읽기만 하는 줄과 기준으로 했다(dev-resources 없음). 지난 실행의 줄을 그대로 돌린 것이 아니다. 첫 실행은 실험용 입력의 `line`을 숫자로 넣어 줄 실행이 시작하지 못했고, 검증 기준에 'DB 값과 같다'를 더해 다시 돌렸다.
- 남은 것: (1) 판정 이유에 가끔 클래스 이름(후보 이름)과 변경 대상 번호(T-nn)가 들어간다(재현 15표 중 클래스 이름 1표). (2) 검증의 `steps`('확인한 순서')에는 테이블 이름과 Tool 이름이 그대로 나온다. (3) 시나리오 '근거' 열과 'DB 확인' 열은 원본화 때 감춘다. (4) DB 연결이 있는 상태의 시나리오 작성은 재현하지 않았다. 별칭 등록만 보고 접속은 확인하지 않는다. (5) `14.class-method-reference.html`은 갱신하지 않았다.

### 단계: 도우미 [반영] (2026-12-25, sm-workflow 4.28.0, 커밋 5e846d7e, 재현 2회, LLM 약 $0.49)

- 테스트 시나리오를 원본(`03-4.testscenario.json`)과 그린 문서로 나눴다. 실행도 원본을 읽는다(step152). 줄은 고정 id로 가리키고, 줄 번호와 '앞 줄'은 `numberItems`가 매긴다. `recordItem`에 `afterKey`를 더해 도우미가 줄 하나를 끼우거나 옮긴다.
- 도우미 [고칠 곳]에 시나리오 원본과 태스크아이템 `items`를 넣었다. Agent: `sm-scenario-write-agent` 1.10.0, `sm-design-assist-agent` 1.14.0.
- 'DB 확인'·'근거' 열은 표에서 뺐다. 표 아래에 'DB에서 함께 볼 줄'과 '조사 없이 추측한 줄'만 적는다.
- 시나리오 원본이 없는 옛 실행이 새 정의로 넘어오면 step19 안내에 사유와 함께 '[설계 수정]으로 설계를 다시 거치라'고 적는다. 옛 문서를 대신 읽지 않는다.
- 시험: 전체 760건, 실패 0, 건너뜀 2.
- 시나리오 쓰기 재현 1회: 통과(31줄, 시험 데이터 6건 '없음'과 경고, `needs`가 모두 풀림). 15라운드, 입력 718k·출력 172k, $0.380. 직전 기준(7라운드, $0.079)보다 훨씬 비쌌다. 빈 답 1회, 출력 상한 1회, JSON 아닌 끝 2회, 준비 줄의 `behavior`에 '—'를 적어 고치기 1회가 있었다. 1회라 이번 변경 때문인지는 가리지 못했다.
- 재현에서 본 두 가지(글 속 줄 id, '—')를 막는 문장을 두 Agent 프롬프트에 더했다. 더한 뒤는 재현하지 않았다.
- 도우미 대화 1번: 2라운드, 약 $0.011, `afterKey: S02` 제안.
- 화면 시험(8181 사본, 임시 스키마, 시나리오 문서 그리기와 설계 승인만 남긴 시험용 Workflow): 카드의 지금/바꾼 뒤 → [반영] → 번호 다시 매김 → 참조 없는 줄 빼기 성공 → 뒤 줄이 가리키는 줄 빼기는 409로 거절되고 원본·문서 그대로. 사진 `temp/doc-source/assist-replay/shots/`.
- 화면 흠 두 가지를 고쳤다. 대화와 제안 카드는 id 대신 지금 문서의 줄 번호를 보이고(`item-numbers`, `AssistNumbers`), 뒤 줄이 가리키는 줄 빼기는 짧게 거절한다. 전체 762건 실패 0, 8181 화면 확인(`shots/08`, `09`). 도우미가 붙은 승인이 지난 뒤의 옛 대화에는 id가 그대로 보인다.
- 시나리오 쓰기 2차 재현: 8라운드, 입력 332k·출력 43k, $0.103, 빈 답 1회, 28줄, `behavior` 빈칸 0, 고치기 0, id 새기 0('근거' 1줄 제외). 품질 문제 두 가지: DB를 못 보는데 계약 키 값(CT_001 등)을 줄에 지어 적었고, `dbCheck`가 28줄 모두 비었다(1차는 22줄). 고치지 않았다.
- 판정(2026-12-25, 사용자 동의): 이 단계는 합격으로 커밋한다. 첫 재현의 비용 급등은 생각에 2만 토큰 넘게 쓰다 출력 상한에 걸린 한 번의 흔들림이었고(최종 답 글은 줄당 약 180~240토큰, 고정 id가 늘리는 양은 줄당 몇 토큰), 2차는 기준 수준이다. 두 품질 문제는 다음 할 일로 넘긴다.
- **다음 할 일 — 시나리오 작성의 DB 없을 때 품질**: 같은 입력 두 번에서 결과가 크게 갈렸다(`dbCheck` 22줄/0줄, 지어낸 키 0줄/25줄). 앞 재현들은 명세 예시 ID(`C-1001`)를 썼고, 지어낸 값은 2차가 처음이다. 프롬프트에 문장을 더하기 전에 `ai-engine-agent-principles.md`대로 실패를 분류한다(입력·모델 흔들림·프롬프트). 지어낸 값은 구조로 막는 쪽을 먼저 본다(예: 시험 데이터 값이 '없음'인데 줄에 그 데이터의 구체 키가 적히면 기계 검사로 잡기). 실제 운영은 DB가 있으므로 DB 있는 상태의 재현으로도 확인한다.
- 남은 것: (3) 화면에서 고친 원본으로 실제 검증을 돌려 보지는 않았다. (4) `13.sm-workflow-node-guide.html`·`04.execution-flow.html`은 갱신하지 않았다. (5) `layout.json`은 겹침만 확인했고 디자이너 화면으로 보지 않았다.

### 단계: 시나리오 작성 품질 (2026-12-25, sm-workflow 4.29.0, 커밋 9f7bbe3a, LLM 약 $0.34)

- 실패 분류: 지어낸 키는 칸 설명이 줄에 '실제 값'과 키 모양 예시를 요구한 것(프롬프트)에 흔들림이 겹쳤다. `dbCheck` 0줄은 선택 칸에 채우는 기준이 없었던 것이다(같은 입력에 4, 22, 0줄).
- 바꾼 것: 줄은 시험 데이터를 `name`으로만 부르고 값은 `testData.value`에만 둔다. step154가 `test_data`를 넘기고, 줄 Agent는 값이 '없음'이면 테스트 DB에서 한 건을 골라 `이름=키`로 이어 준다. `dbCheck`는 필수 칸(채울 줄은 칸 설명에). Agent: scenario-write 1.11.0, scenario-line 1.7.0, design-assist 1.15.0.
- 함께 고친 결함: 4.28.0부터 원본의 줄 번호가 숫자인데 줄 Agent의 `line_no`가 문자열이라 줄 실행이 모든 줄에서 입력 검사에 걸렸다. `any`로 바꿨다.
- 시험: 760건, 실패 0, 건너뜀 2. 자료 `/app/dstone/temp/doc-source/scenario-quality/`.

| 재현 | 회차 | 입력/출력 토큰 | 비용 | 결과 |
|---|---|---|---|---|
| DB 없음(step148~151) | 15(고치기 8 포함) | 560k / 69k | $0.170 | 합격(흠 있음). 27줄, 줄과 이름에 키 0. `dbCheck`: 저장 값을 건드리는 20줄 중 16줄, 화면만 여는 7줄 중 1줄. 글에 줄 id가 3번 샘 |
| DB 있음(step148~, 설정으로 별칭 주입) | 21에서 중단(작성 17 + 고치기 4) | 813k / 51k | $0.149 | 불합격(회차 20 한도, 문서까지 못 감). 첫 작성 23줄: 고른 키 2개는 DB에 있고 줄에는 키 0. 고객 이름 값 1건이 줄에 적힘, 저장하는 줄 1개의 `dbCheck` 빔, COUNT·GROUP BY 조회 1건(기존 지시 위반) |
| 줄 실행 2줄(8181 사본, `exp-line`, `step154` 원문) | 13 | 186k / 3k | $0.017 | 통과(흠 2). 숫자 `line_no`와 `test_data`로 입력 오류 없이 시작, 1번 줄이 '없음'인 이름의 키를 골라 2번 줄이 그 키를 씀. 고를 때 `maxRows` 1이 아니라 5, `observed`에 `이름=키` 대신 '대표 대상 키: …' |

- 줄 실행의 줄은 (a) 결과의 두 줄에서 '확인할 것'만 지금 화면(개발 전)에 맞게 바꾸고 `dbCheck`를 넣었다.

**다음 할 일.** 아래는 문장을 덧붙여 막지 않고, 실패를 먼저 분류한 뒤 구조로 고친다(`ai-engine-agent-principles.md`).

- `behavior` 한 칸에 ID를 둘 적어 고치기가 반복된다(회차가 늘어난 주원인).
- 글에 줄 id가 샌다.
- `dbCheck`가 일부 줄에서 빠진다.
- DB 있는 재현에서 금지한 집계 조회(COUNT, GROUP BY)가 1건 나왔다.
- 규칙 충돌: '같은 조작이면 다시 누르지 않는다', '다른 행동은 한 줄에 묶지 않는다', '예시마다 따로 줄'이 로그인 사용자만 다른 예시에서 부딪혀 같은 생각을 되풀이했다.
- 줄 실행: 값을 고를 때 `maxRows` 1, `observed`의 `이름=키` 모양이 지시대로 되지 않았다.

**알아 둘 것.**

- 대상 앱 개발 DB `testVue`에 `SUSD_NTF_DD`, `SUSD_RSN` 칸이 남아 있다. 설계의 칸 이름과 달라 DB 있는 재현의 `dbCheck`가 그 이름을 따랐다.
- `LOGS/dstone-ai-engine/snapshot`에는 재현마다 대상 앱 소스 사본이 쌓이고, 그 안에 대상 앱 접속 비밀번호가 든 설정·SQL 파일이 있다.

### 단계: 전체 실행 이어서 하기와 설계 결함 두 건 (2026-12-25 오후, sm-workflow 4.31.0)

설계 승인 대기에서 멈췄던 WSL 전체 실행(요청 `REQ-20261225-001`, 본 실행 `de616394`)을 이어 갔다. 구현은 Opus가 먼저 했고(분담 위반, 사용자 지적), 화면 보완과 검토는 Sonnet이 했다.

**결함 두 건의 실패 분류와 수정**

- 밀린 금액 처리가 빠진 설계: 입력 결함(화면). 기본안이 없는 고르는 질문(D-05~D-09)에도 화면이 '기본안대로'를 기록했고, 설계 Agent가 없는 기본안 'D-09 (b)'를 지어 읽었다. 화면과 `syncDecisions`에 같은 규칙(`hasDefault`: 글에 `(임시안)`이나 `기본안`)을 넣었다. 상세는 `ai-engine-decisions.md` 8절.
- DDL INSERT의 필수 칸 `MB_ID` 누락: Tool 빈틈. 설계 Agent에게 DB 구조를 볼 길이 없었다. 프롬프트를 고치지 않고, 설계 뒤에 `DdlCheckTool.checkDdlInserts`(step237, '07-25-초기 데이터의 필수 칸 확인')를 넣었다. 걸리면 fix가 원본의 ddl을 고친다.
- 묶음 처리 질문의 note를 '기본안: 지금 구조대로 둡니다.'로 바꿨다(같은 규칙에 걸리게).
- 서버 없는 시험: 822건, 실패 0, 건너뜀 4.

**실행 경과 (정의 묶음 `728a0f26`, 4.31.0)**

| 단계 | LLM 비용 | 판정 |
|---|---|---|
| 되돌리기(step226부터, TOOL만) → 영향도 승인 | 0 | D-01~D-04 기본안, D-05~D-09 열림 |
| 설계·시나리오 → 설계 승인 | 약 $0.70 | 합격(흠). B-07을 `PaymentService#pay`로 자동 처리, DDL에 `MB_ID`('PRD', 기존 데이터와 같음). step237 ok(Agent가 처음부터 넣어 fix는 돌지 않음) |
| 개발 → DDL 반영 승인 | 약 $0.05 | 컴파일 통과. DDL은 사람 대신 반영 |
| 첫 동작 검증(줄 실행 11줄 + 행동별 검증) | 약 $1.10 | 24건 중 PASS 10, FAIL 8, BLOCKED 6. 원인은 개발 결함(화면 날짜 YYYY-MM-DD를 VARCHAR(8)에 넣음). 부작용 점검이 '해제 직후 자동 지급이 지급 차단에 걸림'을 찾음 |
| 자동 수정 → 재검증 | 약 $1.57 | 재검증 B-01~B-06 PASS. 판정 다시 보기(step171) 중 비용 상한 $5에 닿아 PAUSED |

- 비용이 몰린 곳은 동작 검증이다. `sm-verifier-agent` $1.89(이번 회차 LLM의 약 55%), `sm-side-effect-check-agent` $0.46. 검증 두 번의 입력이 약 2,700만 토큰이다.
- 되돌리기에서 배운 것: (1) 되돌리기는 결정 원장(`decisions.json`)을 되돌리지 않는다. (2) `clearState`는 구간 앞에서도 저장되는 이름(`impactData`)까지 지워, 동기화가 원본 대신 문서 절을 읽고 임시안 항목을 지웠다. (3) 되돌린 뒤에도 지난 승인 의견이 `${decisions}`에 남아 다시 적용된다.
- 정리: 대상 앱 개발 DB는 DDL을 되돌려 실행 전과 구조·행 수·checksum이 같다. 8181·테스트 서버 종료, 임시 계정 `zz_fullrun` 비활성·그룹 해제, 이번 회차 스냅숏의 대상 앱 소스 사본 48곳 삭제.

### 단계: 전체 실행에서 본 흠 (2026-12-25 저녁, 커밋 8b82434e·39ec13ee, sm-workflow 4.32.0, LLM 0)

설계 Opus · 구현 Sonnet. 서버 없는 시험 844건, 실패 0, 건너뜀 4. 화면은 `node --check`만 했고 브라우저로 보지 않았다.

- 승인 확인 창: `ApprovalOutlookService`가 다음 승인까지 가장 짧은 길의 AI step만 담아, 설계를 건너뛰는 갈림길 때문에 '테스트 시나리오 쓰기 약 1분'이 나왔다. 닿는 길의 AI step을 모두 담고(`aiStepsToward`), 오래 걸린 적이 있으면 `longMinutes`도 보인다.
- 되감기 `clearState`: 구간 앞에서 돈 step도 저장한 이름은 지우지 않고 경고만 한다(step별 state 이력이 없어 이전 값으로 되돌리지는 못함).
- 설계 쪽 결정 맞추기(step159·161)는 `allowClose: false`. AI가 `closedBy`에 적은 안은 임시안으로 남아 다음 승인에서 확인받는다. 앞 문서가 정한 답도 설계 단계에서는 다시 확인받는 대가가 있다.
- 기본안은 원장 항목의 `default` 칸으로 본다(칸 없는 옛 항목만 글로 판단). 화면은 새 SM API `GET /console/sm/requests/{requestId}/runs/{executionId}/decisions`로 원장을 받는다.
- 되감기는 구간 안의 승인 의견을 뺀다(`historyIndex`, 미리보기 `droppedDecisions`). 남은 것: `decisions.json` 파일 복원은 하지 않았다(step 파일 기록에 쓰기 전 내용이 없어 새 저장소가 필요). 결정 목록이 줄면 `scope: ${decisions:}`로 센 횟수가 다시 세어질 수 있다. 새 SM API와 옛 결정의 시각 판별 길에는 시험이 없다.
- 동작 검증 비용 분석(로그만, `temp/full-run-20261225/verify-cost-analysis.md`): 세 바퀴 $3.68 중 `sm-verifier-agent` $2.81. 입력의 약 31%가 항목과 무관한 지난 자료(previous·prepared·earlier 통째), 약 25%가 클릭마다 붙는 페이지 스냅샷. 재검증이 이미 PASS인 항목도 다시 돈다. 권장 순서: 항목 자료만 넘기기(약 $0.35~0.40) → 지난 스냅샷 줄이기(엔진, 약 $0.30). 사용자와 방향을 정한 뒤 한다.

### 단계: 시나리오 작성의 남은 흠을 장치로 (2026-12-25, sm-workflow 4.33.0, 커밋 ed27228c, 재현 2건 합격, LLM 약 $0.11)

| 흠 | 실패 분류 | 바꾼 것 |
|---|---|---|
| behavior 한 칸에 ID 둘 | Workflow 구조(한 줄에 ID 하나만 받는데 한 조작이 두 행동을 보여 줌) | 쉼표로 여러 ID 허용(step236 `split`, `judgeLines`) |
| 글 속 줄 id | Tool 빈틈(번호로 바꾸는 곳이 `needs` 칸뿐) | 그릴 때 `renderTemplate` `textFields`, 실행 전에 step238 `numberRefs`. 원본은 id 유지. 막던 문장은 뺌 |
| dbCheck 누락 | Workflow 구조(빈칸이 정상 답) | step150 필수 칸, 볼 것이 없으면 `없음`. `dbChange`는 SQL 반영 여부라 실행 중 저장을 가리지 못해 쓰지 않음(빠진 막기 줄은 `dbChange` 변경에 걸리지 않음) |
| 막지 않은 집계 | Tool 빈틈 | `DbAggregateGuard` |
| 줄 나누기 규칙 충돌 | 프롬프트 | 차례를 정한 규칙 하나로 다시 씀 |
| maxRows, `이름=키` | 프롬프트(모양을 글로만 정함) | 줄 Agent 출력 `keys[]`. `maxRows`는 결과 줄 수일 뿐이라 장치를 두지 않음 |

서버 없는 시험 859건, 실패 0, 건너뜀 5. 실제 재현(각 1회, 자료 `/app/dstone/temp/doc-source/scenario-quality/`):

| 재현 | 회차 | 입력/출력 토큰 | 비용 | 결과 |
|---|---|---|---|---|
| 시나리오 쓰기(DB 있음, step148~151) | 19 | 726k / 23k | $0.089 | 합격. 지난번($0.149, 회차 한도에서 멈춤)보다 싸고 끝까지 감. 14줄, 행동 여러 개 줄 3, 글·문서에 줄 id 0, `dbCheck` 빈 줄 0('없음' 7), 모양 확인 고치기 1번. 막지 않은 집계 1건을 Tool이 거절했고 Agent가 고쳐 씀. 시험 데이터 키 2개 |
| 줄 실행 2줄(8181 사본, `exp-line`에 step238 추가) | 13 | 197k / 2k | $0.016 | 합격. 1번 줄 `keys[]`에 고른 키, 2번 줄이 그 키를 받아 씀, 화면·DB 일치 |

- 남은 것: `dbCheck` '없음'이 맞는지는 Agent 판단이다. 조건을 좁힌 COUNT도 거절되므로 다른 Agent가 처음 한 번 고쳐 쓸 수 있다. 줄 14개가 행동을 모두 덮는지는 따로 세지 않았다.

### 단계: 동작 검증 입력 줄이기 (2026-12-25, sm-workflow 4.34.0, `sm-verifier-agent` 4.7.0, LLM 0)

- 배경: 검증 한 바퀴 $1.1~1.4. `sm-verifier-agent` 입력의 31%가 호출 입력값, 45%가 대화에 쌓인 Tool 결과였다(`temp/full-run-20261225/verify-cost-analysis.md`).
- 바꾼 것: 행동별 검증(step35) 앞에 `attachByKey` step239, `earlier`는 `previousFields`, 지난 화면 스냅샷은 `SnapshotTrimAdvisor`. 장치 설명은 `ai-engine-dataflow.md`.
- 계산(지난 실행의 마지막 state, 대상 12건, JSON 글자 수 합): `previous` 225,924 → 15,528, `prepared` 374,016 → 31,180, `earlier` 57,605 → 17,727. 다시 검증하는 회차 기준이고 `line_results`는 state가 비워져 계산하지 못했다.
- 스냅샷(엔진 로그의 라운드별 입력 토큰으로 모의 계산): `sm-verifier-agent` 입력 3,258만 토큰 가운데 약 537만(16.5%). 모두 상한 추정이며 실제 LLM 측정은 아직이다.

- 실측(2026-12-25 밤, 커밋 c0b884b0의 jar, 정의 4.34.0): 지난 본 실행을 마지막 검증 회차 시작점(step40)으로 되감아 같은 상태에서 다시 돌렸다. LLM 약 $0.88(순서표 줄 실행 $0.48 포함).
  - 행동별 검증(step35)의 `sm-verifier-agent`: 137라운드·입력 949만·$0.756 → 40라운드·입력 141만·$0.167(약 78% 줄음). 라운드당 입력 6.9만 → 3.5만 토큰.
  - 나머지 검증(step174): $0.166 → $0.147. 변경 대상이 아니라 비슷하다.
  - 순서표 줄 실행은 지난 회차에 첫 줄이 맞지 않아 8줄을 건너뛰었고($0), 이번에는 4.33.0대로 11줄을 모두 돌아 $0.48이 들었다. 그만큼 행동별 검증이 다시 볼 기준이 줄었으므로 위 감소분 전부가 이번 변경 몫은 아니다.
  - 판정: 결과 누적 뒤 26건이 지난 회차의 다시 보기 전 판정과 같다(PASS 25·FAIL 1, FAIL은 발견-3 그대로). 지난 최종의 BLOCKED 3은 다시 보기에서 생긴 것이고, 이번에는 다시 보기 도중 멈춰 비교하지 않았다.
  - 스냅샷 줄이기가 실제로 몇 번 동작했는지는 로그가 없어 세지 못했다.
- 되감기 파일 복원 실측: 새 테이블(`AI_WORKFLOW_EXECUTION_FILE_BACKUP`, dstone_ai에 반영)에 이번 실행의 쓰기 전 내용이 담겼고, step174로 되감자 미리보기 `restoredFiles` 2개가 나오고 실제로 되돌아갔다(`verification-records.json`은 없던 상태에서 4,040바이트로, `test-writes.json`은 46,445 → 36,519바이트).
- 정리: 대상 앱 개발 DB의 DDL을 되돌려 실행 전 지문과 같음, 8181·테스트 서버 종료, 요청 `REQ-20261225-001`과 두 실행의 DB 행·작업 폴더·pins·runs 삭제, 임시 계정 `zz_fullrun` 삭제, jar·라이브러리 사본 삭제.

## 다음에 이어서 할 것 (2026-12-25 오후 정리)

**산출물 원본화 작업은 2026-12-25 밤에 끝났다.** 아래 네 항목과 검증 비용 줄이기·되감기 파일 복원(4.34.0, c0b884b0)까지 마쳤다. 문서 생성 스크립트는 사용자 결정으로 저장소에 넣지 않는다.

1. **전체 실행 마무리: 끝남(2026-12-25 18:08, DONE).** 사용자가 상한을 $10으로 올렸다. 재개 뒤 판정 다시 보기(PASS 17·FAIL 5·BLOCKED 3) → 두 번째 자동 수정(밀린 금액 지급 금액 오류) → 세 번째 검증·부작용 점검·다시 보기 → 개발완료 승인 [승인(완료)](재개발은 검증 한 바퀴 약 $1.5라 고르지 않음). 최종 26건 PASS 22, FAIL 1(발견-3: 해제 뒤 자동 지급이 승인 처리를 부르지 않음), BLOCKED 3(계정 권한·계약 상태 조건을 근거로 확인 못 함). 재개 뒤 LLM 약 $1.55, 누적 $6.62. 정리: 개발 DB DDL 되돌림(실행 전 지문과 같음), 8181 종료(테스트 서버도 내려감), 비용 감시 종료, 임시 계정 `zz_fullrun` 행 삭제, 이 실행 스냅숏의 소스 사본 삭제, `run/dstone-ai-engine.jar` 삭제. 알아 둘 것: BLOCKED 셋은 다시 보기 Agent가 '조건을 갖춘 대상인지' 관측을 요구한 것이라 검증 재료(계정 권한 확인) 쪽 빈틈이다. 다른 실행들의 스냅숏에는 대상 앱 설정 사본이 여전히 남아 있다(이번 작업 범위 밖).
2. **흠: 처리함(4.32.0, 위 절).** 남은 것은 `decisions.json` 파일 복원(새 저장소 필요)과 동작 검증 비용(방향을 사용자와 정한 뒤). 옛 메모:  설계 Agent가 스스로 고른 임시안을 `closedBy`로 닫아 '답함(문서에 적힌 답)'으로 보임. D-14 다른 안 글의 'D-09 기본안 b'. 영향도 승인 확인 창의 'AI가 할 일: 테스트 시나리오 쓰기 … 약 1분'(실제는 설계부터 약 15분). `hasDefault`가 '기본안이 없다'는 글도 있음으로 봄. 되돌리기의 원장·`clearState` 문제. 동작 검증 비용.
3. **문서 작업: 끝남(2026-12-25 저녁, c1e9e949).** 12번에 13번을 합쳐 4.33.0(step 183개) 기준으로 새로 쓰고 13번을 지웠다. 17번·`class-index.js`·`sm-agent-defs.js`를 다시 만들었다. 생성 스크립트는 `docs/zz.script/dstone-ai-engine/`(`gen12.py`, `gen12/`, `regen17.py`, 새 `gen_agent_defs.py`)에 있고 temp라 언제든 지워질 수 있다. 13번에 있던 state 뜻 설명은 자동 표로 바뀌며 빠졌다. 옛 메모:  04·05·08·09·14번과 `ai-engine-features.md`는 12-25 오후에 반영했다(02ed00fc, Sonnet 작성·Opus 점검). 남은 것은 12번에 13번(노드 가이드)을 합쳐 새로 쓰기(사용자 결정)와, 마지막에 17번·`class-index.js`·`sm-agent-defs.js` 다시 만들기(`docs/zz.script/dstone-ai-engine/regen17.py`, 메모리 많이 쓰니 하나씩)다. 흐름이 바뀔 수 있어 전체 실행을 마친 뒤 한다.
4. **시나리오 작성 품질: 처리함(4.33.0, 위 절).** 옛 메모: ('시나리오 작성 품질' 절의 다음 할 일): behavior에 ID 둘, 글 속 줄 id, dbCheck 일부 누락, 대상 앱 DB 집계 조회, 규칙 충돌, 줄 실행의 maxRows·`이름=키`. 이번 실행에서도 '정상계약'를 같은 조사 오류는 다시 보지 않았다.

크레딧 규칙(사용자 지시, 따로 말이 없으면 늘): 실제 LLM 재현은 바뀐 step까지만 1회, 애매할 때만 2회, 앞 회차 불합격이면 멈춤. 단가 입력 $0.06/100만, 출력 $1.96/100만 토큰.

