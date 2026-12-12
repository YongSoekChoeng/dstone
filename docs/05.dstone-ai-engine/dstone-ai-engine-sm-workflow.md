# dstone-ai-engine — sm-workflow 노드별 해설

`sm-workflow`는 **고객의 운영 요청서 한 장을 받아 요구사항 → 영향도 → 설계 → 개발 → 컴파일 → 자동 검증**까지 이어 가고, 고비마다 사람(설계자·개발자)이 승인하는 Workflow다.
이 문서는 정의 파일 `dstone-ai-engine/conf/definitions/workflows/sm/sm-workflow.yml`의 노드(step) 하나씩 풀어 쓴다. 지도와 노드 해설은 **2.24.1** 기준이고, 요구 명세(구간 B)와 영향도 승인(step09)은 **3.0.0**에 맞췄다.
2.25~2.28에서 더한 노드(문서 이어받기 step80~85, 설계서 크기 확인 step86·87)는 지도에 아직 없다. 그 사이 바뀐 내용은 `.claude/docs/ai-engine-history.md`의 sm-workflow 절에 있다. 노드 이름 앞 번호도 판마다 다시 매겨져서, 정확한 번호는 yml 머리말의 [흐름 한눈에 보기]를 본다.

- 엔진 전체 개념과 정의 파일 문법은 [`dstone-ai-engine.md`](dstone-ai-engine.md), 실행이 어떤 클래스를 지나가는지는 [`dstone-ai-engine-workflow.md`](dstone-ai-engine-workflow.md)에 있다.
- 이 문서는 "sm-workflow가 무엇을, 왜, 어떤 순서로 하는가" 하나만 다룬다.
- 지금 정의(3.9.0)의 step 91개 전체, step마다 지나가는 서버 클래스·메소드, 진행 시나리오는 [`dstone-ai-engine-sm-workflow.html`](dstone-ai-engine-sm-workflow.html)에 있다. step 표는 정의 파일에서 뽑았다.
- 2.9.0(2026-11-26, 테스트 서버 재설계): 요청서의 `## 프로젝트ID`가 필수가 되고 소스는 프로젝트의 리비전([Build] 결과)에서 온다(step02·59). 서버 기동 전에 DDL 반영을 확인한다(step60·61). 격리 시험 서버(DB 복제)는 테스트 서버(개발 DB를 쓰고 원복)로 바뀌었고, 전문가 해결 경로(step22~24)는 없앴다.
- 2.9.1(2026-11-27, 호출 구조 정리): 2.9.0부터 중복이던 step47(요청서의 프로젝트ID 다시 읽기)을 지웠다. `name` 앞 번호를 "정상 흐름 먼저, 곁가지 뒤" 규칙으로 다시 매겼다(예: `영향도 분석` 45 → 10). 실행 관리의 진행 기록에서 줄마다 어디서 어떤 길로 왔는지 보인다.
- 2.10.0(2026-11-27, 관측 보강): DDL 반영 확인(step60)이 초기 데이터(INSERT) 행도 본다. 동작 검증(step35)이 사람이 개발 승인에서 알린 증상을 `reported`로 따로 받아 재현한다. step40이 바뀐 줄(diff)을 만들어 자동 수정(step34)과 개발(step17)에 넘긴다. 실행 0fb4c669에서 회의실 0건, 묻힌 "목록이 노출되지 않음", 잘못된 수정 이력을 믿은 재개발이 겹쳐 화면이 비었던 것을 막으려는 것이다.
- 2.11.0(2026-11-27, 노드 줄이기 58 → 48): 판정만 하던 step을 엔진 기능으로 옮겼다. 횟수 세기(step31·42·51·55·56, `countUp`)는 그 고리의 첫 step에 둔 `limit`이, 작업 시각(step00 `getToDate`)은 `settings.startTime`이, 검증 수준 분기 둘(step43·44)은 `routeValue` 하나(step43)가 맡는다. 설계서·목록을 따로 읽던 짝(step14·15, 20·21, 32·33)은 `readFiles` 하나로 읽어 `state.docs`에 둔다. Agent 호출과 Agent가 받는 내용은 그대로다.
- 2.12.0(2026-11-27, 문서 크기 상한): 설계서를 읽는 상한을 6만 자에서 10만 자로 올렸다(step14·20·32·41). 설계 뒤 step50이 크기도 보고(`sizeLimits`) 넘으면 step52가 한 번 줄인다. 그래도 넘어 step14가 실패하면 실행을 끝내지 않고 설계 승인(step13)으로 돌아간다. 실행 b11370e5에서 65,209자 설계서가 승인 뒤에 실패했다.
- 2.13.0(2026-11-27, 실행하면서 리비전 갱신): step59가 형상관리에서 새 소스를 받아 빌드한 리비전을 쓴다(`refresh: true`). [Build]를 잊어 옛 소스로 분석·개발하는 일을 막으려는 것이다. step48은 분석한 리비전이 소스 리비전과 다르면 경고를 남긴다(`sourceRevision`).
- 2.13.1(2026-11-27, 소스 위치 전달): 영향도(step08)·설계(step12)·문서 수정(step25·26·37·38) Agent가 `source_dir: ${state.projectRevision.sourceRoot}`를 받는다. 2.9.0에서 요청서의 소스경로를 없앤 뒤 이 Agent들은 원본 위치를 받지 못했고, 요구사항분석서에는 "소스경로 확인 필요"가 남았다.
- 2.14.0(2026-11-27, 검증 결과 누적): 동작 검증(step35)은 이번에 확인한 기준만 답하고, step62가 기준 id로 `state.verificationAll`에 겹쳐 쌓는다. 개발 폴더를 비울 때 step63이 함께 비운다. 검증 Agent는 알린 증상 → 바뀐 파일의 기준 → 지난 FAIL·BLOCKED → 나머지 순으로 본다. 실행 5def8189에서 한 회차가 기준 2건만 답해 지난 결과가 사라지자, 한 가지를 고친 재개발 뒤에 19건을 거의 다 다시 확인하다 Tool 한도를 다 썼다.
- 2.15.0(2026-11-28, 프로젝트 Skill 범위): Agent는 프로젝트 Skill 가운데 이번 프로젝트의 것(`projects/${input.project_id}/**`)만 후보로 받는다. 그래서 Agent step의 `with`에 `project_id`가 있다.
- 2.16.0(2026-11-28, 검증 낭비 줄이기): 검증 Agent는 알린 오류를 항상 먼저 보고, 바뀐 파일과 무관한 지난 PASS는 열지 않는다. 자동 수정 Agent는 고친 뒤 실패한 그 데이터로 다시 해 본다. 재개발할 때 검증 수준을 다시 고를 수 있고(step64 추가), step43의 "첫 검증에만"은 사람의 결정마다 다시 센다.
- 2.17.0(2026-11-28, 검증이 본 것을 믿을 수 있게): 화면이 있는 기준은 화면에서 본 것으로만 PASS를 낸다. 화면 들어가는 법(프로젝트 설정 `TEST_ENTRY_GUIDE`)을 테스트 서버 결과에 싣는다. 개발 Agent가 검증 결과를 받고, 재개발은 지시 항목마다 원인과 고친 곳(`reportedFixes`)을 답한다.
- 2.18.0(2026-11-28, 수정 없는 재개발 잡기): 개발 앞뒤의 `dev-resources`를 비교해 바뀐 파일이 없으면 한 번 더 개발시키고, 그래도 없으면 사람에게 묻는다(step65~70). 개발 Agent에는 PASS가 아닌 검증 결과만 넘긴다.
- 2.19.0~2.20.0(2026-11-28): 개발 승인 화면에 테스트 서버 주소를 보이고(`approval.links`), 개발 결과를 ZIP으로 받거나 로컬 폴더에 반영한다(`approval.deliverable`).
- 2.21.0(2026-11-28, 추측한 수정 드러내기): 개발 Agent가 확인하지 못한 것(`unresolved`)을 답하고 개발 승인 화면에 보인다(`approval.notes`). `searchInFiles`는 긴 줄의 일치한 곳 주변을 보여 주고, 건너뛴 큰 파일을 알린다.
- 2.22.0(2026-11-28, 검증 수준 둘): 검증 수준을 **서버 검증**과 **기본 검증** 둘로 정리했다. 서버 기동만 보던 step45는 없앴다.
- 2.23.0(2026-11-30, 재개발(기본 검증)의 변경 검토): 서버를 띄우지 않는 재개발에 변경 검토를 더했다(step71~77). `sm-change-reviewer-agent`가 사람의 의견 항목마다 바뀐 코드가 해결하는지 판정하고 직접 확인할 순서를 낸다. '안 고쳐짐'이면 한 번만 보완한다. 개발 승인 화면에 컴파일 오류, 검토 의견, 확인할 순서, 재개발이 고친 것과 반영하지 않은 지시를 보인다. 다른 세 선택지의 흐름은 그대로다. 디자이너에 구간 상자 9개를 두고, 늘어난 step에 맞춰 `name` 앞 순번을 다시 매겼다(23번 뒤가 바뀌었다. 예: 개발 25 → 27, 개발완료 승인 48 → 55).
- 2.24.0(2026-11-30, SM 화면 연결): 영향도 승인(step09) 앞에서도 참고 기능 코드를 모은다(step78·79). 승인하는 사람과 SM 화면의 검토용 실행이 `02-1.reference-code.md`를 볼 수 있게 하려는 것이다. 승인자는 설계 쪽(step06·09·13)이 `ARCHITECT`, 개발 쪽(step19·61·69)이 `DEVELOPER`다.
- 3.0.0(2026-12-04, 요구 명세): 요구사항 분석이 TASK 표 문서 대신 **요구 명세**(요청 항목 R, 화면 S와 컨트롤, 행동 B, 질문 Q)를 JSON으로 낸다. 원본은 `01.customer_requirement.json`이고 사람이 읽는 `01.customer_requirement.md`는 TOOL이 그린다(step88~94). ID 연결은 `checkData`가 기계로 보고(step89), 명세 승인은 영향도 승인(step09)이 겸한다. 승인 화면에는 요청서에 없던 행동(함축·추정)과 질문만 추려 보인다. 영향도는 요청 항목마다 신규 / 변경 / 재사용·연결 / 해당 없음을 고르고, 설계·검증은 행동 ID(B-..)로 따라간다. 사람이 개발완료 승인에서 돌려보낸 의견 대부분이 "요청서에 함축됐지만 아무 단계도 펼쳐 적지 않은 동작"이었다(`docs/temp/dstone-ai-sm-workflow-v2/01.계획.md`).
- 3.2.0(2026-12-09, 영향 후보): 영향도 승인 앞에 영향 후보 구간(step98~103)을 넣었다. 아래 [구간 C-2](#구간-c-2-영향-후보--step98step103). `name` 앞 번호는 26부터 6씩 밀렸다(영향도 승인 32).
- 3.4.0(2026-12-09, 산출물 모양에 기대지 않기): `## 변경 대상` 표를 칸 순서가 아니라 머리줄 이름으로 읽는다(`readMarkdownTable`의 `columns`). 제목에 번호·강조·끝 괄호가 붙어도 찾는다. 제목·표·칸이 없으면 빈 목록으로 넘기지 않고 이유를 붙여 결정마다 한 번 다시 쓰게 한다(step107), 그래도 못 읽으면 승인 화면에 보인다. 예전에는 모델이 제목에 번호를 붙이거나 칸 순서를 바꾸면 영향 후보 판정이 조용히 빠지거나 값이 엉뚱한 칸에 들어갔다. `name` 앞 번호는 27부터 1씩 밀렸다(영향도 승인 36).
- 3.3.0(2026-12-09, 변경 대상 검사): 영향 후보를 모으기 전에 `## 변경 대상` 표를 분석 결과에 비추어 검사한다(step104~106). 이름이 분석 결과에 없거나 10줄을 넘으면 문제, TABLE인데 '바뀌는 것'에 그 테이블 칸 이름이 있으면 알림이다. 걸리면 `document-revise-agent`가 표만 한 번 고치고, 남은 것은 영향도 승인 화면에 보인다. 영향도 Agent가 칸 하나가 바뀌는데 TABLE 통째로 적은 것이 6회 중 5회였다. `name` 앞 번호는 27부터 3씩 밀렸다(영향도 승인 35).
- 3.9.0(2026-12-12, 배관 step 줄이기 106 → 91): 흐름을 한눈에 보기 어렵게 하던 배관 step 15개를 범용 Tool과 routes로 흡수했다. Agent·승인 step과 각 Agent가 받는 값은 그대로다.
  - 결과에 `route`를 담는 Tool(`diffFiles`, `fileChanges`, 그리고 이번에 `route: ok|problem`을 더한 `checkData`·`knowledgeCheckTargets`)은 그 step에 routes를 바로 적는다. "걸린 게 있는지"만 보던 `routeValue` step 다섯(step90·105·112·116·67)을 지웠다.
  - 문서 이어받기의 "있는지 확인 → 복사" 여섯 step(step81~83·109·110과 step80의 확인)은 새 범용 Tool `copyFiles`(있는 것만 같은 상대경로로 복사) 하나(step80)가 한다. 설계서의 기준 사본 둘(step113·114)도 `copyFiles` 하나(step113)로 남긴다.
  - 컴파일 확인 셋(Java·JSP·화면 빌드, step18·96·118과 보완 뒤 step77·97·119)은 새 범용 Tool `checkBuild`가 차례로 부른다(step18, step77). 앞의 확인이 실패하면 거기서 멈추는 것도 전과 같다. 결과는 `state.buildResult`(`{java, jsp, front}`)다.
  - 엔진 문법을 늘리는 길(검사 → 고치기를 step 하나로 묶는 `check:` 속성)도 따져 봤지만 쓰지 않았다. 고치는 고리 7개 가운데 "고치기 → 다시 검사"로 바로 닫히는 것은 2개뿐이고(step52, 87), 나머지는 저장·다시 읽기·컴파일을 거쳐 돌아온다. 묶으면 Agent 호출 하나가 노드 안에 숨어 되감기·재현테스트·진행 기록의 단위가 흐려진다.
- 3.8.0(2026-12-12, 요청서가 리비전을 정함): 요청서에 `## 프로젝트리비전` 절이 있으면 step120이 읽어 `state.requestedRevision`에 두고, step59(`resolveProjectRevision`)가 새로 받지 않고 그 리비전을 쓴다. 빌드에 성공한 리비전이 아니면 다른 리비전으로 넘어가지 않고 실패한다. 절이 없으면 전과 같다(`refresh: true`로 새로 받음). 사람이 "이 리비전 기준으로"라고 할 때와, 반복 평가가 늘 같은 기준 리비전에서 시작할 때 쓴다.
- 3.6.0(2026-12-10, 고칠 수 있는 것만 고치게): 변경 대상이 상한(10줄)을 넘는 것은 더 이상 '변경 대상 고치기'(step106)에 보내지 않고 영향도 승인 화면에만 알린다(`knowledgeCheckTargets`의 `notice`). 11줄 모두 실제로 바뀌는 곳일 때 "10줄 안으로 줄이세요"를 받은 Agent가 빠져나갈 길 없이 네 라운드 모두 출력 한도까지 맴돌다 실행이 실패한 것이 계기다(REQ-20261209-001 검토용 분석). 기계 검사 뒤 고치기 step(91, 106, 107, 52, 87, 58)은 실패하면 고치기 전 상태로 이어 가고(`onFailure`), 사유는 `specFixError`·`impactFixError`·`designFixError`·`devFixError`로 다음 승인 화면(step06·09, 09, 13, 19)에 보인다.
- 3.5.0(2026-12-10, 바뀐 줄만 맞추기): 뒤 문서(영향도분석서, 설계서)를 앞 문서에 맞출 때 두 문서 전체 대조를 맡기지 않는다. 뒤 문서를 쓰거나 맞춘 직후 그때의 앞 문서를 기준 사본(`02.impact.basis/`, `03-1.design.basis/`)으로 남기고, 다음에는 범용 Tool `diffFiles`가 사본과 지금 앞 문서의 차이를 구한다. 차이가 없으면 맞춤 Agent를 부르지 않고, 있으면 바뀐 줄만 넘긴다(step108~117). 실행 cded406c에서 요구 명세가 그대로인데 전체 대조를 맡은 '기존 영향도분석서 맞춤'이 추론만 6만 토큰씩 쓰다 네 번 모두 실패한 것이 계기다. 아래 [구간 C](#구간-c-영향도-분석--step07step09-step38-step26-step7879)와 [구간 E](#구간-e-설계--step11step13-step37-step50step52-step25).
- 노드 이름은 yml의 `id`(`step01`~`step120`, 빈 번호가 있음)와 화면에 보이는 `name`(`01-고객요청서 읽기` …)을 함께 적는다. `id`는 한 번 정하면 바꾸지 않아서 번호가 흐름 순서와 다르다. **흐름 순서는 `name` 앞의 번호**를 보면 된다.

---

## 목차

1. [한 장으로 보기](#1-한-장으로-보기)
2. [먼저 알아 둘 것 — 노드 모양 읽는 법](#2-먼저-알아-둘-것--노드-모양-읽는-법)
3. [입력과 산출물 — 무엇을 읽고 무엇을 남기나](#3-입력과-산출물--무엇을-읽고-무엇을-남기나)
4. [전체 흐름 지도 (노드 65개)](#4-전체-흐름-지도-노드-65개)
5. [구간별 노드 해설](#5-구간별-노드-해설)
   - [구간 A. 준비](#구간-a-준비--step01step02-step59)
   - [구간 B. 요구사항 분석과 리뷰](#구간-b-요구사항-분석과-리뷰--step03step06-step39-step27)
   - [구간 C. 영향도 분석](#구간-c-영향도-분석--step07step09-step38-step26-step7879)
   - [구간 D. 본뜰 기능의 코드 모으기](#구간-d-본뜰-기능의-코드-모으기--step10-step46step49)
   - [구간 E. 설계](#구간-e-설계--step11step13-step37-step50step52-step25)
   - [구간 F. 개발](#구간-f-개발--step14-step16step17-step63-step65step70-step54-step57)
   - [구간 G. 컴파일과 형식 확인](#구간-g-컴파일과-형식-확인--step18-step53-step58)
   - [구간 H. 검증 수준 고르기](#구간-h-검증-수준-고르기--step28-step60-step61-step43-step64)
   - [구간 I. 자동 동작 검증과 자동 수정](#구간-i-자동-동작-검증과-자동-수정--step41-step40-step29step30-step32-step34step36)
   - [구간 J. 개발 승인과 그 뒤](#구간-j-개발-승인과-그-뒤--step19step20)
6. [사람이 고르는 선택지 모음 (APPROVAL 6개)](#6-사람이-고르는-선택지-모음-approval-6개)
7. [자동으로 되풀이하는 고리와 횟수 한도](#7-자동으로-되풀이하는-고리와-횟수-한도)
8. [실패하면 어디로 가나 (onFailure 정리)](#8-실패하면-어디로-가나-onfailure-정리)
9. [Agent · Skill · Tool 한눈에](#9-agent--skill--tool-한눈에)
10. [state 사전 (공용 메모장)](#10-state-사전-공용-메모장)
11. [실행 예시 세 가지](#11-실행-예시-세-가지)
12. [자주 묻는 것](#12-자주-묻는-것)
13. [노드 전체 색인](#13-노드-전체-색인)

---

## 1. 한 장으로 보기

사람의 SM(운영 유지보수) 업무 절차를 그대로 옮겼다고 보면 된다.

```mermaid
flowchart LR
    R["📄 요청서<br/>00.request.md"] --> A["① 요구사항<br/>정리·리뷰"]
    A --> B["② 영향도<br/>어디를 고치나"]
    B --> C["③ 설계<br/>어떻게 고치나"]
    C --> D["④ 개발<br/>dev-resources에"]
    D --> E["⑤ 컴파일·형식<br/>기계 검사"]
    E --> F["⑥ 자동 검증<br/>테스트 서버에서 눌러 봄"]
    F --> G{{"✋ 개발 승인"}}
    G -->|승인| H(("끝"))

    A -.->|"✋ 리뷰 불통과면<br/>사람이 결정"| A
    B -.->|"✋ 영향도 승인"| B
    C -.->|"✋ 설계 승인"| C
    F -.->|"FAIL이면 자동 수정<br/>(최대 2번)"| E
```

| 단계 | 누가 | 결과물 | 사람이 보는 곳 |
|---|---|---|---|
| ① 요구 명세 | `sm-requirement-analyze-agent`(JSON) → 저장·연결 검사·문서 그리기(TOOL) → 리뷰 `sm-requirement-analyze-reviewer-agent` | `01.customer_requirement.json`(원본), `01.customer_requirement.md`(그린 문서) | 리뷰가 불통과일 때, 그리고 **영향도 승인**(step09)에서 함께 |
| ② 영향도 | `sm-analyze-impact-agent` | `02.impact.md` | **영향도 승인**(step09) |
| ③ 설계 | `sm-architect-agent` | `03-1.design.md`, `03-2.taskitems.md`, `03-3.ddl(데이터베이스).md` | **설계 승인**(step13) |
| ④ 개발 | `sm-developer-agent` | `dev-resources/` (원본과 같은 경로) | — |
| ⑤ 기계 검사 | Tool `compileJava`, `checkSources` | 컴파일 결과, 형식 검사 결과 | — |
| ⑥ 자동 검증 | Tool `startTestServer` + `sm-verifier-agent`, 실패 시 `sm-auto-fix-agent` | 행동(B-ID)별 PASS·FAIL·BLOCKED | **개발 승인**(step19) |

**기본 결정은 세 번이다.** 영향도 승인, 설계 승인, 개발 승인이다. 요구사항 리뷰가 불통과일 때, 개발 DB에 반영할 DDL이 있을 때, 두 번 개발해도 바뀐 파일이 없을 때는 결정이 더해진다. [재개발]이나 문서 수정을 고르면 그만큼 다시 결정한다.
나머지는 엔진·Agent·Tool이 알아서 한다. ⑥은 설계 승인에서 **서버 검증**을 골랐을 때의 길이고, **기본 검증**이면 ⑤까지만 하고 개발 승인으로 간다. 다만 개발 승인에서 **재개발(기본 검증)**을 고르면 ⑤ 뒤에 변경 검토를 한 번 더 거친다(구간 H-2).

### 꼭 기억할 원칙 다섯 가지

| # | 원칙 | 왜 |
|---|---|---|
| 1 | **원본 소스는 절대 건드리지 않는다.** 결과는 작업 폴더의 `dev-resources/`에만 쌓는다. 지울 파일은 `_delete-files.txt`에 적기만 한다 | 사람이 검토하고 직접 반영하기 위해 |
| 2 | **문서는 TOOL이 읽어서 Agent에 넘긴다.** Agent가 파일을 다시 읽지 않는다 | LLM 호출을 아끼고, 파일이 없으면 TOOL이 실패해 거기서 멈추게 하려고 |
| 3 | **고치는 Agent와 처음 쓰는 Agent가 다르다.** `[~ 수정]`은 `document-revise-agent`, `[~ 다시 작성]`은 원래 Agent. 요구 명세만은 예외로, 원래 Agent가 지난 명세(`previous`)를 받아 고친다 | 처음 쓰기와 부분 고치기는 성격이 달라서 한 프롬프트에 넣으면 고칠 때도 처음부터 조사하다 한도를 다 썼다. 요구 명세는 JSON이라 문서 끝에 수정 이력을 덧붙이는 `document-revise-agent`가 고치면 깨진다 |
| 4 | **앞 문서가 바뀌어도 뒤 문서를 새로 쓰지 않고 맞춘다** | 새로 쓰면 재개발·자동 수정으로 고친 내용이 사라진다 |
| 5 | **설계서가 원본이다.** 개발 중 고친 것은 모두 설계서에도 옮겨 적는다 | 설계를 다시 승인하면 `dev-resources`를 비우고 설계서대로 처음부터 만들기 때문 |

---

## 2. 먼저 알아 둘 것 — 노드 모양 읽는 법

### 2.1 step 종류 다섯 가지 중 네 가지를 쓴다

```mermaid
flowchart LR
    T["TOOL<br/>Java Tool 실행<br/>(LLM 안 부름)"]:::tool
    TR[["TOOL + routes<br/>결과 값으로 길 나누기"]]:::route
    AG("AGENT<br/>LLM이 Tool을 써 가며 일함"):::agent
    SV{"SUPERVISOR<br/>LLM이 통과/불통과 판정"}:::sup
    AP{{"APPROVAL<br/>사람이 결정할 때까지 멈춤"}}:::appr

    classDef tool fill:#eef2f7,stroke:#5b6b82,color:#1f2937
    classDef route fill:#e0f2fe,stroke:#0369a1,color:#0c4a6e
    classDef agent fill:#dcfce7,stroke:#15803d,color:#14532d
    classDef sup fill:#fef3c7,stroke:#b45309,color:#78350f
    classDef appr fill:#fee2e2,stroke:#b91c1c,color:#7f1d1d
```

이 문서의 모든 그림은 위 모양과 색을 그대로 쓴다.

| 종류 | 이 Workflow에서 개수 | 하는 일 | 끝난 뒤 갈 곳 |
|---|---|---|---|
| TOOL | 33 | 파일 읽기, 컴파일, 테스트 서버 띄우기 같은 정해진 일 | `next`, 실패하면 `onFailure` |
| TOOL + `routes` | (위 33개 중 12) | 결과 값(`true`/`false`, `within`/`over`, `ok`/`problem`)으로 길을 나눈다 | `routes`의 값별 갈 곳 |
| AGENT | 16 | LLM이 Tool을 여러 번 불러 가며 문서·코드를 만든다 | `next`, 실패하면 `onFailure` |
| SUPERVISOR | 1 | LLM이 `{pass, reason}`만 돌려준다 | 통과면 `next`, 불통과면 `onFailure` |
| APPROVAL | 6 | 실행을 멈추고 사람이 고른 선택지(`routes`)로 간다 | 고른 선택지의 갈 곳 |

> **"분기용 TOOL"이 왜 이렇게 많나?** YAML에는 조건식을 넣지 않는 것이 규칙이다(`${...}`는 값을 읽는 경로일 뿐). 그래서 "파일이 있나", "FAIL이 있나", "어느 결정인가" 같은 판단을 범용 Tool(`isFileExist`, `containsValue`, `routeValue`, `checkDocuments`, `checkSources`)에 맡기고, 그 결과 값으로 `routes`를 나눈다. "몇 번째인가"는 2.11.0부터 Tool step이 아니라 엔진이 step의 `limit`으로 센다(7장).
> 검사하거나 비교하는 Tool이 결과에 `route`를 함께 담으면(`checkData`, `knowledgeCheckTargets`, `diffFiles`, `fileChanges`, `checkDocuments`, `checkSources`) 그 step에 `routes`를 바로 적는다. 결과를 다시 `routeValue`에 넘기는 step을 따로 두지 않는다(3.9.0).
> 이 판단 결과는 **실패가 아니라 정상 결과**라서 실행 이력에 빨간 줄이 남지 않는다. `onFailure`는 Tool이 정말로 고장났을 때만 쓴다.

### 2.2 노드 사이를 흐르는 세 가지 값

```mermaid
flowchart TB
    subgraph CTX["실행 컨텍스트 (실행 하나에 하나)"]
        IN["input<br/>요청서 폴더 경로<br/>예) D:/WorkShop/00.SM/work004"]
        ST["state<br/>step이 save로 남긴 값들<br/>(공용 메모장, 10장)"]
        DC["decisions / arrival<br/>사람의 승인과 리뷰 판정 기록"]
    end
    STEP["step의 with:<br/>${input} · ${state.x} · ${arrival:} · ${decisions:}"]
    IN --> STEP
    ST --> STEP
    DC --> STEP
    STEP -->|"save: 이름"| ST
    STEP -->|"APPROVAL · SUPERVISOR가 끝나면"| DC
```

- **`${input}`** — 실행할 때 넣은 요청서 폴더 경로. 65개 노드가 모두 이 경로 아래에서 일한다.
- **`${state.이름}`** — 앞 step이 `save:`로 저장한 값. 저장하지 않은 결과는 뒤에서 읽을 수 없다. 이름은 모두 yml 끝 `state:`에 선언돼 있다.
- **`${arrival:}`** — 이 step으로 오게 만든 **마지막 결정**(사람이 고른 선택지와 의견, 또는 리뷰 불통과 사유). Agent에는 `instruction`으로 들어간다.
- **`${decisions:}`** — 이 실행에서 지금까지 내려진 **결정 전체**. Agent에는 `history`로 들어간다.
- 끝의 `:`는 "값이 없으면 빈 글자"라는 뜻이다. `:`가 없는 `${arrival}`(step25·26·27)은 값이 꼭 있어야 한다. 사람이 고른 선택지로만 오는 step이라 그렇다.

Agent가 `instruction`과 `history`를 읽는 법은 Skill `handling-instructions`에 있다. 요점은 "instruction은 이번에 할 일, history는 참고만. 다만 지난 지시를 되돌리지는 않는다"이다.

---

## 3. 입력과 산출물 — 무엇을 읽고 무엇을 남기나

### 3.1 요청서 `00.request.md`

사람이 쓰는 유일한 입력이다. Workflow는 이 파일이 있는 **폴더 경로**를 입력으로 받는다.

```markdown
## 현업요청
(고객이 원하는 것. 자유롭게)

## 프로젝트ID          ← 필수. 프로젝트 관리에 등록한 ID. 소스(현재 리비전), DB, 테스트계정을 여기서 찾는다
myApp
```

| 절 | 읽는 노드 | 없으면 |
|---|---|---|
| `## 프로젝트ID` | step02 (`readMarkdownSection`), 여러 Agent | **실행이 실패한다**(step59가 프로젝트 관리에서 찾지 못해도 실패) |
| `## 프로젝트리비전` | step120 (`readMarkdownSection`, 없어도 됨) → step59 | 현재 리비전을 새로 받아 쓴다. 적었는데 빌드에 성공한 리비전이 아니면 **실행이 실패한다** |
| 요청서 전체 | step01 (`readFile`) → 거의 모든 Agent의 `request` | — |

> 계정과 비밀번호는 요청서에 적지 않는다. 화면 로그인용 테스트계정은 **프로젝트 관리**에 암호화해 둔다. `## 소스경로`·`## 시험환경`은 2.9.0부터 읽지 않는다.

### 3.2 작업 폴더와 산출물

실행할 때마다 `입력폴더/실행시각(yyyyMMdd-HHmm)` 작업 폴더가 생긴다(`settings.startTime`이 시각을 정한다).

```text
D:/WorkShop/00.SM/work004/                  ← ${input}
├── 00.request.md                            사람이 씀 (읽기만 한다)
├── .work-copy/20261125-0930/                 지난 검증 때 파일의 사본 (바뀐 줄 비교용, step40)
└── 20261125-0930/                           ← ${input}/${state.now} 작업 폴더
    ├── 01.customer_requirement.json         요구 명세 원본(요청 항목·화면·행동·질문)
    ├── 01.customer_requirement.md           요구 명세 문서(원본에서 그린 것)
    ├── 02.impact.md                         영향도분석서
    ├── 02-1.reference-code.md               본뜰 기능의 원본 코드 묶음
    ├── 03-1.design.md                       상세 설계서  ★ 모든 수정의 원본
    ├── 03-2.taskitems.md                    태스크아이템 목록 (개발 결과 완료/보류 기록)
    ├── 03-3.ddl(데이터베이스).md             DDL (있을 때만)
    ├── dev-resources/                       개발 결과. 원본 루트 기준 같은 경로
    │   ├── src/main/java/…/XxxController.java
    │   ├── src/main/webapp/…/xxx.jsp
    │   └── _delete-files.txt                원본에서 지울 파일 목록 (한 줄에 하나)
    └── compile-check/                       compileJava 출력 (검증 비교에서 제외)
```

### 3.3 누가 쓰고 누가 읽나 (산출물 × 노드)

| 파일 | 처음 쓰는 노드 | 고치는 노드 | 읽는 노드 |
|---|---|---|---|
| `00.request.md` | (사람) | — | step01, 02 |
| `01.customer_requirement.json` | step88(`writeJson`, 답은 step03) | step88(답은 step27, 39, 84, 91) | step95(이어받을 때) |
| `01.customer_requirement.md` | step92(`renderTemplate`) | step92(다시 그림) | step04 |
| `02.impact.md` | step08 | step26, step38 | step07(있나), step10, step46, step115(설계서 기준 사본과 비교) |
| `02.impact.basis/01.customer_requirement.md` | step108(영향도분석서를 쓰거나 맞춘 직후의 명세), step80(이어받기) | step108 | step111(지금 명세와 비교) |
| `03-1.design.basis/01.customer_requirement.md`, `02.impact.md` | step113, 114(설계서를 쓰거나 맞춘 직후의 앞 문서) | step113, 114 | step115(지금 앞 문서와 비교) |
| `02-1.reference-code.md` | step48 | — | step49 |
| `03-1.design.md` | step12 | step25, 37, 52 (문서 수정)<br/>step17·68·57·58·76 (재개발일 때)<br/>step34 (고친 것 기록) | step11(있나), 14, 20, 32, 41, 50 |
| `03-2.taskitems.md` | step12 | step17·68·57·58·76 (완료/보류 기록), step25·37·52 | step14, 20, 32, 41(`readFiles`), 50 |
| `03-3.ddl(데이터베이스).md` | step12 | step25, 37, 52, step34 | step50, step60(개발 DB에 반영됐는지 확인. 반영은 사람이 한다) |
| `dev-resources/` | step17 | step68, 57, 58, 76, 34 (step16이 비움) | step70, 66, 18, 53, 29, 40, 73, 74, 77, 19(결과 받기) |

---

## 4. 전체 흐름 지도 (노드 65개)

> **디자이너 화면에서는 9개 구간 상자로 보인다.** [모두 접기]를 누르면 구간 9개짜리 개요가 된다(`dstone-ai-engine.md`의 '디자이너의 구간'). 화면의 구간은 이 문서의 구간보다 조금 크게 묶었다.
> 사람과 Agent가 하는 일만 보려면 디자이너의 [업무 보기]를 켠다. step 91개 가운데 AGENT·승인·리뷰 31개만 남고 TOOL step 60개는 화살표 안에 접힌다. 왼쪽 줄기는 리뷰 → 영향 후보 판정 → 영향도 승인 → 설계 승인 → 개발 → 개발완료 승인이다(`dstone-ai-engine.md`의 '디자이너의 업무 보기').
>
> | 화면의 구간 | 이 문서의 구간 | step 수 |
> |---|---|---|
> | 준비 | A | 3 |
> | 요구 명세 | B | 13 |
> | 영향도 | C, D | 9 |
> | 설계 | E | 7 |
> | 개발 | F, G | 17 |
> | 검증 선택 | H | 5 |
> | 서버 검증 | I | 9 |
> | 변경 검토 | H-2 | 5 |
> | 개발완료 | J | 2 |

한 장에 모두 그렸다. 굵은 흐름만 따라가면 "요구사항 → 영향도 → 설계 → 개발 → 검증 → 승인"이다. 점선은 실패(`onFailure`)할 때 가는 길, 회색 점선 `한도 초과`는 그 step의 횟수 한도(`limit`)를 다 써서 실행하지 않고 가는 길이다.
구간별 확대 그림과 설명은 5장에 있다. 작업 시각은 노드가 아니라 `settings.startTime`이 첫 step 전에 `state.now`에 넣는다.

```mermaid
flowchart TD
    START((시작)) --> step01

    subgraph A["A. 준비"]
        step01["step01 · 01<br/>요청서 읽기<br/>readFile"]:::tool --> step02["step02 · 02<br/>프로젝트ID 읽기<br/>readMarkdownSection"]:::tool --> step120["step120 · 12<br/>요청서 리비전 읽기<br/>readMarkdownSection"]:::tool --> step59["step59 · 03<br/>리비전 정하기<br/>resolveProjectRevision"]:::tool
    end

    subgraph B["B. 요구사항"]
        step03("step03<br/>요구 명세 분석<br/>sm-requirement-analyze-agent"):::agent --> step88["step88<br/>명세 JSON 저장<br/>writeJson"]:::tool --> step89[["step89<br/>ID 연결 검사<br/>checkData"]]:::route
        step91("step91<br/>연결 고치기<br/>limit 결정마다 1번"):::agent
        step92["step92<br/>명세 문서 그리기<br/>renderTemplate"]:::tool --> step93["step93<br/>함축·추정 고르기"]:::tool --> step94["step94<br/>승인용 요약"]:::tool --> step04["step04<br/>명세 문서 읽기"]:::tool --> step05{"step05<br/>요구사항 리뷰<br/>reviewer-agent"}:::sup
        step06{{"step06<br/>리뷰 불통과 처리"}}:::appr
        step39("step39<br/>리뷰 지적대로 명세 수정<br/>sm-requirement-analyze-agent"):::agent
        step27("step27<br/>요구 명세 수정<br/>sm-requirement-analyze-agent"):::agent
    end

    subgraph C["C. 영향도"]
        step07[["step07 · 07<br/>영향도분석서 있나?<br/>isFileExist"]]:::route
        step38("step38 · 08<br/>기존 영향도 맞춤<br/>document-revise"):::agent
        step08("step08 · 09<br/>영향도 분석<br/>sm-analyze-impact-agent"):::agent
        step78["step78 · 10<br/>참고 기능 절 읽기"]:::tool
        step79["step79 · 10<br/>코드 모으기<br/>knowledgeFeatureCode"]:::tool
        step09{{"step09 · 10<br/>영향도 승인"}}:::appr
        step26("step26 · 60<br/>영향도분석서 수정<br/>document-revise"):::agent
    end

    subgraph D["D. 본뜰 기능 코드"]
        step10["step10 · 11<br/>영향도분석서 읽기"]:::tool --> step46["step46 · 12<br/>참고 기능 절 읽기"]:::tool --> step48["step48 · 13<br/>코드 모으기<br/>knowledgeFeatureCode"]:::tool --> step49["step49 · 14<br/>모은 코드 읽기"]:::tool
    end

    subgraph E["E. 설계"]
        step11[["step11 · 15<br/>설계서 있나?"]]:::route
        step37("step37 · 16<br/>기존 설계서 맞춤<br/>document-revise"):::agent
        step12("step12 · 17<br/>아키텍처 설계<br/>sm-architect-agent"):::agent
        step50[["step50 · 18<br/>설계 문서 형식 검사<br/>checkDocuments"]]:::route
        step52("step52 · 59<br/>형식만 고치기<br/>document-revise<br/>limit 결정마다 1번"):::agent
        step13{{"step13 · 19<br/>설계 승인"}}:::appr
        step25("step25 · 58<br/>설계서 수정<br/>document-revise"):::agent
    end

    subgraph F["F. 개발"]
        step14["step14 · 20<br/>설계서·목록 읽기<br/>readFiles"]:::tool --> step16["step16 · 21<br/>dev-resources 비우기"]:::tool --> step63["step63 · 22<br/>검증 결과 비우기<br/>mergeByKey"]:::tool
        step65["step65 · 23<br/>넘길 검증 결과 고르기<br/>filterList"]:::tool --> step71["step71 · 24<br/>지난 검토 의견 비우기"]:::tool --> step72["step72 · 25<br/>지난 보완 결과 비우기"]:::tool --> step70["step70 · 26<br/>개발 전 상태 남기기<br/>fileChanges"]:::tool --> step17("step17 · 27<br/>개발<br/>sm-developer-agent"):::agent
        step66[["step66 · 28<br/>바뀐 파일 확인<br/>fileChanges"]]:::route
        step68("step68 · 30<br/>수정 없는 개발 다시<br/>sm-developer-agent<br/>limit 결정마다 1번"):::agent
        step69{{"step69 · 31<br/>코드 수정 없음 승인"}}:::appr
        step54[["step54 · 32<br/>보류 0건?"]]:::route
        step57("step57 · 57<br/>보류 이어서 개발<br/>sm-developer-agent<br/>limit 결정마다 1번"):::agent
    end

    subgraph G["G. 컴파일·형식"]
        step18["step18 · 33<br/>컴파일 확인<br/>checkBuild(Java·JSP·화면)"]:::tool
        step53[["step53 · 34<br/>소스 형식 검사<br/>checkSources"]]:::route
        step58("step58 · 54<br/>형식 오류 고치기<br/>sm-developer-agent<br/>limit 결정마다 1번"):::agent
    end

    subgraph H["H. 검증 수준"]
        step28[["step28 · 35<br/>리비전이 있나?"]]:::route
        step60[["step60 · 36<br/>DDL·초기 데이터 확인<br/>checkDdlApplied"]]:::route
        step61{{"step61 · 53<br/>DDL 반영 승인 (개발자)"}}:::appr
        step43[["step43 · 37<br/>검증 수준 고르기<br/>routeValue(개발 승인)<br/>limit 결정마다 1번"]]:::route
        step64[["step64 · 52<br/>설계 승인에서 고른 수준<br/>routeValue"]]:::route
    end

    subgraph H2["H-2. 변경 검토"]
        step73[["step73 · 47<br/>바뀐 줄 확인<br/>fileChanges"]]:::route
        step74("step74 · 48<br/>변경 검토<br/>sm-change-reviewer-agent"):::agent
        step75[["step75 · 49<br/>안 고쳐짐 0건?"]]:::route
        step76("step76 · 50<br/>검토 지적 보완<br/>sm-developer-agent"):::agent
        step77["step77 · 51<br/>보완 뒤 컴파일<br/>checkBuild"]:::tool
    end

    subgraph I["I. 자동 검증·수정"]
        step41["step41 · 38<br/>설계서·목록 다시 읽기"]:::tool --> step40["step40 · 39<br/>바뀐 파일·줄 찾기<br/>fileChanges"]:::tool --> step29["step29 · 40<br/>테스트 서버 기동<br/>startTestServer"]:::tool
        step35("step35 · 41<br/>동작 검증<br/>sm-verifier-agent"):::agent
        step62["step62 · 42<br/>검증 결과 누적<br/>mergeByKey"]:::tool
        step36[["step36 · 43<br/>FAIL 있나?"]]:::route
        step30[["step30 · 44<br/>기동 실패가 코드 탓?"]]:::route
        step32["step32 · 45<br/>설계서·목록 다시 읽기<br/>limit 결정마다 2번"]:::tool --> step34("step34 · 46<br/>자동 수정<br/>sm-auto-fix-agent"):::agent
    end

    subgraph J["J. 개발 승인"]
        step19{{"step19 · 55<br/>개발 승인"}}:::appr
        step20["step20 · 56<br/>설계서·목록 다시 읽기"]:::tool
    end

    END((끝 END)):::fin
    FAIL((중지 FAIL)):::bad

    %% B
    step59 --> step03
    step05 -->|통과| step07
    step05 -->|불통과| step06
    step06 -->|그대로 진행| step07
    step06 -->|고객요청사항 재분석| step03
    step06 -->|요구사항분석서 수정| step39
    step06 -->|중지| FAIL
    step89 -->|ok| step92
    step89 -->|problem| step91
    step91 --> step88
    step91 -.->|한도 초과| step92
    step39 --> step88
    step27 --> step88
    %% C
    step07 -->|true| step38
    step07 -->|false| step08
    step38 --> step78
    step08 --> step78
    step78 --> step79 --> step09
    step78 -.->|실패| step09
    step09 -->|"승인(설계진행)"| step10
    step09 -->|영향도 수정| step26
    step09 -->|영향도 재분석| step08
    step09 -->|요구사항 수정| step27
    step09 -->|중지| FAIL
    step26 --> step78
    %% D
    step46 -.-> step11
    step48 -.-> step11
    step49 --> step11
    %% E
    step11 -->|true| step37
    step11 -->|false| step12
    step37 --> step50
    step12 --> step50
    step25 --> step50
    step50 -->|ok| step13
    step50 -->|problem| step52
    step52 --> step50
    step52 -.->|한도 초과| step13
    step13 -->|"승인 2종"| step14
    step13 -->|설계 수정| step25
    step13 -->|설계 다시 작성| step12
    step13 -->|영향도 수정| step26
    step13 -->|중지| FAIL
    %% F
    step63 --> step65
    step17 --> step66
    step66 -->|"first · changed"| step54
    step66 -->|unchanged| step68
    step68 --> step66
    step68 -.->|"한도 초과 · 실패"| step69
    step69 -->|재개발| step20
    step69 -->|그대로 검증| step54
    step69 -->|실패| FAIL
    step54 -->|"true(보류 0)"| step18
    step54 -->|false| step57
    step57 --> step18
    step57 -.->|한도 초과| step18
    %% G
    step18 -->|통과| step53
    step18 -.->|실패| step19
    step53 -->|ok| step86[["step86 · 설계서 크기 확인"]]
    step86 -->|ok| step28
    step86 -->|problem| step87["step87 · 설계서 크기 줄이기"]
    step87 --> step86
    step53 -->|problem| step58
    step58 --> step18
    step58 -.->|한도 초과| step28
    %% H
    step28 -->|있음| step60
    step28 -.->|빌드된 리비전 없음| step19
    step60 -->|"none · ok"| step43
    step60 -->|missing| step61
    step61 -->|DDL 반영함| step60
    step61 -->|테스트 없이 진행| step19
    step61 -->|중지| FAIL
    step43 -->|"재개발(서버 검증)"| step41
    step43 -->|"재개발(기본 검증)"| step73
    step43 -->|"그 밖의 결정"| step64
    step43 -.->|"한도 초과(자동 수정 뒤)"| step41
    step64 -->|서버 검증| step41
    step64 -->|기본 검증| step19
    %% H-2
    step73 -->|changed| step74
    step73 -.->|"바뀐 것 없음"| step19
    step74 --> step75
    step74 -.-> step19
    step75 -->|"true(0건)"| step19
    step75 -->|false| step76
    step76 --> step77
    step77 --> step19
    %% I
    step29 --> step35
    step29 -.->|기동 실패| step30
    step35 --> step62
    step62 --> step36
    step35 -.-> step19
    step36 -->|true| step32
    step36 -->|false| step19
    step30 -->|"true(code)"| step32
    step30 -->|"false(환경)"| step19
    step32 -.->|한도 초과| step19
    step34 --> step18
    step34 -.-> step19
    %% J
    step19 -->|"승인(완료)"| END
    step19 -->|"재개발 2종"| step20
    step19 -->|설계 수정| step25
    step19 -->|실패| FAIL
    step20 --> step65

    classDef tool fill:#eef2f7,stroke:#5b6b82,color:#1f2937
    classDef route fill:#e0f2fe,stroke:#0369a1,color:#0c4a6e
    classDef agent fill:#dcfce7,stroke:#15803d,color:#14532d
    classDef sup fill:#fef3c7,stroke:#b45309,color:#78350f
    classDef appr fill:#fee2e2,stroke:#b91c1c,color:#7f1d1d
    classDef fin fill:#15803d,stroke:#14532d,color:#ffffff
    classDef bad fill:#7f1d1d,stroke:#450a0a,color:#ffffff
```

> 그림에서 노드 이름은 `id · name 번호`다. 예를 들어 `step08 · 09`는 yml의 `id: step08`, 화면의 `name: 09-영향도 분석`이다.
> 문서를 읽는 TOOL(`readFile`, `readFiles`)이 실패하면 대부분 실행 전체가 멈춘다(`onFailure: FAIL`). 이 선은 그림을 단순하게 하려고 뺐다. 8장에 모아 두었다.

---

## 5. 구간별 노드 해설

각 노드를 아래 카드 모양으로 설명한다.

| 칸 | 뜻 |
|---|---|
| **종류** | TOOL / AGENT / SUPERVISOR / APPROVAL |
| **부르는 것** | Tool 이름이나 Agent id |
| **받는 값** | `with:`에 적힌 입력 |
| **남기는 값** | `save:` / `saveError:`로 남기는 state 이름 |
| **다음** | 성공·분기·실패 때 갈 곳 |

---

### 구간 A. 준비 — step01~step02, step120, step59

LLM을 한 번도 부르지 않고 필요한 값(작업 시각, 요청서, 프로젝트ID, 리비전)을 state에 올려 둔다.

```mermaid
flowchart LR
    IN[/"input<br/>요청서 폴더"/] --> ST["settings.startTime<br/>(노드 아님)"]:::eng
    ST -->|"state.now<br/>20261125-0930"| step01["step01<br/>readFile<br/>00.request.md"]:::tool
    step01 -->|"state.request<br/>요청서 전문"| step02["step02<br/>readMarkdownSection<br/>## 프로젝트ID"]:::tool
    step02 -->|"state.projectId<br/>myApp"| step120["step120<br/>readMarkdownSection<br/>## 프로젝트리비전(없어도 됨)"]:::tool
    step120 -->|"state.requestedRevision<br/>빈 값 또는 리비전"| step59["step59<br/>resolveProjectRevision"]:::tool
    step59 -->|"state.projectRevision<br/>리비전·소스 위치"| NEXT(["→ step03"])
    classDef tool fill:#eef2f7,stroke:#5b6b82,color:#1f2937
    classDef eng fill:#f3f4f6,stroke:#9ca3af,color:#374151,stroke-dasharray: 4 3
```

**작업 시각(`state.now`)** — 노드가 아니라 Workflow의 `settings.startTime`(`save: now`, `format: yyyyMMdd-HHmm`)이 첫 step 전에 넣는다(2.11.0, 예전에는 step00 `getToDate`).
작업 폴더 이름으로 쓰며, 이후 모든 산출물 경로가 `${input}/${state.now}/…`이다. 같은 요청서로 여러 번 실행해도 시각이 달라 폴더가 겹치지 않는다. 재개·되감기 때는 처음 넣은 값을 그대로 둔다.

#### step01 · `01-고객요청서 읽기`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `readFile` |
| 받는 값 | `fileFullPath: ${input}/00.request.md` |
| 남기는 값 | `request` |
| 다음 | step02 / 실패 → FAIL |

요청서 전체를 읽어 둔다. 거의 모든 Agent가 `request`로 받는다. **요청서가 없으면 여기서 멈춘다.**

#### step120 · `12-요청서의 프로젝트 리비전 읽기`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `readMarkdownSection`(`optional: true`) |
| 받는 값 | `fileFullPath: ${input}/00.request.md`, `heading: 프로젝트리비전` |
| 남기는 값 | `requestedRevision` |
| 다음 | step59 / 실패 → FAIL |

요청서의 `## 프로젝트리비전` 절 아래 글을 떼어 낸다. **절이 없으면 빈 값**이고 실패하지 않는다. 값이 있으면 step59가 `revision` 인자로 받아 새로 받지 않고 그 리비전을 쓴다.

#### step02 · `02-프로젝트ID 읽기`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `readMarkdownSection` |
| 받는 값 | `fileFullPath: ${input}/00.request.md`, `heading: 프로젝트ID` |
| 남기는 값 | `projectId` |
| 다음 | step120 / 실패 → FAIL |

요청서의 `## 프로젝트ID` 절 아래 글만 떼어 낸다. **이 절이 없으면 실행이 실패한다.**

#### step59 · `03-프로젝트 리비전 정하기`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `resolveProjectRevision` (TOOL step 전용) |
| 받는 값 | `projectId: ${state.projectId}`, `refresh: true`, `revision: ${state.requestedRevision}`(3.8.0, 요청서가 정한 리비전. 비면 무시) |
| 남기는 값 | `projectRevision` (`{route: ok \| none, revision, sourceRoot, kind, …}`) |
| 다음 | step03 / 실패 → FAIL |

형상관리에서 새 소스를 받아 빌드하고(프로젝트 관리의 [Build]와 같음, 새 커밋이 없으면 지난 리비전) 그 리비전을 받는다. 갱신이나 빌드에 실패하면 실행이 실패한다. 형상관리가 없는 프로젝트는 갱신하지 않고 현재 리비전을 받는다. 이 실행은 끝까지 `projectRevision.sourceRoot`(리비전에 복사한 소스)를 원본으로 쓴다. 그 사이 새 리비전이 생겨도 영향이 없고, 실행이 끝나기 전에는 그 리비전을 지우지 않는다. 새 커밋이 있으면 이 step은 빌드 시간만큼 걸린다. 빌드한 리비전이 없으면 `route: none`과 프로젝트의 소스 디렉토리를 돌려주고, 서버 기동 테스트만 하지 않는다(step28). 프로젝트ID가 프로젝트 관리에 없으면 실패한다.

---

### 구간 B. 요구 명세와 리뷰 — step03~step06, step88~step94, step39, step27

요청서를 **요구 명세**로 펼친다. 요청 항목(R-01…)마다 화면(S-01…)과 컨트롤, 행동(B-01…), 사람이 정할 질문(Q-01…)을 적는다. 뒤 단계(영향도, 설계, 개발, 검증)는 모두 행동 ID로 따라간다.
Agent는 JSON 칸을 채우고, 사람이 읽을 문서는 TOOL이 그린다. 이 모델(qwen3.8-27b)은 정해진 칸을 채우는 일은 잘하지만 긴 문서를 자유롭게 쓰면 빠뜨리거나 출력 한도에서 맴돌기 때문이다.

```mermaid
flowchart TD
    IN(["step02에서"]) --> step03("step03<br/>요구 명세 분석<br/>sm-requirement-analyze-agent"):::agent
    step03 -->|state.spec| step88["step88<br/>01.customer_requirement.json 저장<br/>writeJson"]:::tool
    step88 --> step89[["step89<br/>ID 연결 검사<br/>checkData"]]:::route
    step89 -->|"ok(문제 없음)"| step92
    step89 -->|problem| step91("step91<br/>연결 고치기<br/>sm-requirement-analyze-agent<br/>limit 결정마다 1번"):::agent --> step88
    step91 -.->|한도 초과| step92
    step92["step92<br/>01.customer_requirement.md 그리기<br/>renderTemplate"]:::tool --> step93["step93<br/>함축·추정 행동 고르기<br/>filterList"]:::tool --> step94["step94<br/>승인용 요약 그리기<br/>renderTemplate"]:::tool
    step94 --> step04["step04<br/>명세 문서 읽기<br/>readFile (6만 자)"]:::tool
    step04 -->|state.requirement| step05{"step05<br/>리뷰<br/>reviewer-agent"}:::sup
    step05 -->|"통과"| OUT(["→ step07 영향도"])
    step05 -->|"불통과 + 사유"| step06{{"step06<br/>리뷰 불통과 처리 결정<br/>(설계자)"}}:::appr
    step06 -->|그대로 진행| OUT
    step06 -->|고객요청사항 재분석| step03
    step06 -->|요구사항분석서 수정| step39("step39<br/>리뷰 지적대로 명세 수정<br/>sm-requirement-analyze-agent"):::agent
    step06 -->|중지| FAIL((FAIL)):::bad
    step39 --> step88
    OTHER(["step09의<br/>[요구사항 수정]"]) --> step27("step27<br/>요구 명세 수정<br/>sm-requirement-analyze-agent"):::agent --> step88

    classDef tool fill:#eef2f7,stroke:#5b6b82,color:#1f2937
    classDef agent fill:#dcfce7,stroke:#15803d,color:#14532d
    classDef sup fill:#fef3c7,stroke:#b45309,color:#78350f
    classDef appr fill:#fee2e2,stroke:#b91c1c,color:#7f1d1d
    classDef route fill:#e0f2fe,stroke:#0369a1,color:#0c4a6e
    classDef bad fill:#7f1d1d,stroke:#450a0a,color:#ffffff
```

#### step03 · `고객요청사항 분석`

| 항목 | 내용 |
|---|---|
| 종류 | AGENT — `sm-requirement-analyze-agent` (3.0.0) |
| 받는 값 | `request`, `instruction: ${arrival:}`, `history: ${decisions:}` |
| 남기는 값 | `spec` (요구 명세 JSON) |
| 다음 | step88 / 실패하면 실행 실패 |
| 쓸 수 있는 Tool | 없음. 답이 곧 명세다(`output` 스키마, 어긋나면 엔진이 한 번 다시 부름) |
| Skill | `handling-instructions`, `spec-checklist` |

요청서를 읽고 명세를 JSON으로 답한다. 칸은 이렇다.

| 칸 | 내용 |
|---|---|
| `requests` | 요청 항목. `id`(R-01), 이름, 요청서 원문, 유형(목록·등록형 / 화면 상호작용형 / 업무 규칙형 / 인증·권한형 / 연동·배치형) |
| `screens` | 화면과 팝업. 들어오는 길(`entries`, 넘겨받는 값 포함)과 컨트롤(`controls`: 칸·버튼·목록마다 종류, 기본값·필수·범위, 근거) |
| `behaviors` | 행동. 요청 항목(`req`), 화면, 종류(동작 / 규칙 / 표시), 언제(`when`), 하는 일(`then`), 문구, 근거(`basis`), 근거 설명(`why`), 확인 기준(`check`) |
| `questions` | 사람이 정할 것. 대상 ID, 질문, 답이 없을 때의 기본안(`default`) |
| `outOfScope`, `changes`, `notApplied` | 범위 밖, 수정 이력, 반영하지 않은 지시 |

- **근거(`basis`)**: 명시(요청서에 그 말이 있음), 함축(적힌 기능이 돌아가려면 꼭 필요함), 추정(요청서로 알 수 없어 흔한 방식으로 정함). 사람은 함축과 추정만 골라 본다.
- **펼치는 기준**은 Skill `spec-checklist`의 유형별 점검표다. 들어오는 길이 여럿인가, 빈 곳과 데이터가 있는 곳을 눌렀을 때를 나눴나, 저장 뒤 메시지·다시 불러오기, 칸마다 컨트롤 종류(달력, 몇 분 단위 선택, 드롭다운), 막는 조건과 문구 같은 것이다. 2026-11-27~12-03 실행에서 사람이 돌려보낸 재개발 의견에서 뽑았다.
- 정할 수 없는 업무 판단은 질문으로 올리고 기본안을 붙인다. 사람이 [승인]만 눌러도 기본안대로 간다. 지금까지 승인 의견의 상당수가 "임시안(채택안)대로"였던 것을 구조로 받은 것이다.
- **소스를 조사하지 않는다.** 그건 영향도 단계의 일이다.

같은 Agent가 고치는 일도 한다. 지난 명세를 `previous`로 받아 지시받은 곳만 고치고 전체를 다시 답한다(step27, 39, 84, 91). ID는 유지하고, 새 행동은 다음 번호를 받고, `changes`에 한 줄을 덧붙인다.
리뷰 불통과에서 [고객요청사항 재분석]을 고르면 step03으로 돌아와 **처음부터 다시** 쓴다.

> 실제 모델 확인(2026-12-04, qwen3.8-27b, 회의실 예약 요청서): 한 번에 43초, 스키마에 맞는 답이 처음부터 나왔고 ID 연결도 문제가 없었다. 요청 항목 4, 화면 3, 컨트롤 25, 행동 24(함축 5, 추정 2), 질문 8. 앞선 실행에서 사람이 재개발로 돌려보낸 동작(빈 슬롯 클릭 시 값 채우기, 슬롯 병합, 저장 뒤 갱신, 두 진입 경로, 시간 30분 단위 선택, 회의실 드롭다운, 겹침·삭제 차단, 층수 필터)이 행동이나 컨트롤로 들어 있었고, 참석인원 ≤ 수용인원은 질문으로 올라왔다. 요청서 한 장으로 본 것이라 효과를 단정하지는 않는다.

#### step88 · `요구 명세 저장`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `writeJson` |
| 하는 일 | `state.spec`을 `01.customer_requirement.json`에 들여쓴 JSON으로 저장 |
| 다음 | step89 / 실패 → FAIL |

#### step89 · `요구 명세 연결 검사`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL + routes — `checkData` (규칙은 yml에). 결과의 `route`로 바로 갈린다(3.9.0 전에는 step90 `routeValue`가 따로 있었다) |
| 남기는 값 | `specCheck` (`{ok, route, problems, text, feedback}`) |
| 다음 | `ok`(문제 없음) → step92 / `problem` → step91 / 실패 → step92 |

보는 것: 요청 항목·행동·화면 ID가 겹치지 않는가(`unique`), 행동의 `req`가 요청 항목에 있고 `screen`이 화면 목록에 있는가, 요청 항목과 화면마다 행동이 하나 이상 있는가(`allIn`을 양쪽으로).
LLM이 아니라 기계가 보므로 리뷰(step05)는 뜻만 본다.

#### step91 · `요구 명세 연결 고치기`

| 항목 | 내용 |
|---|---|
| 종류 | AGENT — `sm-requirement-analyze-agent`, `previous: ${state.spec}`, `check_problems: ${state.specCheck.feedback}` |
| 횟수 | `limit` 사람의 결정마다 1번. 다 쓰면 그대로 step92(남은 문제는 영향도 승인 화면에 보임) |
| 다음 | step88 (다시 저장하고 다시 검사) |

#### step92 · `요구 명세 문서 그리기`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `renderTemplate` (템플릿은 yml에) |
| 하는 일 | `state.spec`으로 `01.customer_requirement.md`를 그린다: 요약, 요청 항목 표, 화면별 컨트롤 표, 행동 표(확인 기준 포함), 행동의 근거, 질문 표, 범위 밖, 수정 이력 |
| 다음 | step93 / 실패 → FAIL |

템플릿 문법은 `{{이름}}`(표 칸에 맞게 줄바꿈·`|`를 바꿈), `{{{이름}}}`(그대로), `{{#목록}}…{{/목록}}`(항목마다), `{{^목록}}…{{/목록}}`(비었을 때) 넷뿐이다. 거르기·조건은 없어서, 고를 것은 앞 step이 고른다(step93).

#### step93 · `승인에 보일 함축·추정 행동 고르기` / step94 · `승인에 보일 명세 요약 그리기`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `filterList`(`whereNot: {basis: 명시}`) → `renderTemplate`(파일 없이 글만) |
| 남기는 값 | `specGuess`, `specDigest` |
| 다음 | step04 / 실패해도 step04 |

`specDigest`는 영향도 승인(step09)의 `notes`로 보인다. 한 줄에 하나씩 "B-07(함축) 언제 → 하는 일", "질문 Q-01: … → 답이 없으면 …".

#### step04 · `요구 명세 문서 읽기`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `readFile` (`maxChars: 60000`) |
| 남기는 값 | `requirement` |
| 다음 | step05 / 실패 → FAIL |

뒤 Agent(리뷰, 영향도, 설계, 검증)는 JSON이 아니라 이 그린 문서를 받는다. **문서가 6만 자를 넘어도 잘라 넘기지 않고 멈춘다.**

#### step05 · `고객요청사항 분석 리뷰`

| 항목 | 내용 |
|---|---|
| 종류 | SUPERVISOR — `sm-requirement-analyze-reviewer-agent` (2.0.0, `reasoning: low`) |
| 받는 값 | `request`, `requirement`, `history` |
| 남기는 값 | `review` (`{pass, reason}`) |
| 다음 | 통과 → step07 / 불통과 → step06 |

ID 연결은 step89가 이미 봤으므로 뜻만 본다.

| 검사 | 질문 |
|---|---|
| a | 요청서의 요구(문장, 번호 붙은 요구, 차단 조건, 필터, 문구)가 어느 행동에든 들어 있나 |
| b | 행동이 요청서와 뜻이 어긋나지 않나(함축·추정은 요청서에 없어도 되지만 부딪치면 안 됨) |
| c | 요청서에 그 말이 없는데 명시라고 적지 않았나 |
| d | 확인 기준을 그렇다/아니다로 확인할 수 있나 |

**판정만 돌려주고 문서는 고치지 않는다.** 추론은 `low`다. 2.x에서는 통과/불통과 하나를 내는 데 평균 출력 8,000토큰, 38초를 썼다.

#### step06 · `리뷰 불통과 처리 결정`

| 항목 | 내용 |
|---|---|
| 종류 | APPROVAL — 승인자 `ARCHITECT` |
| 남기는 값 | `reviewDecision` |

| 선택지 | 가는 곳 | 언제 고르나 |
|---|---|---|
| 그대로 진행 | step07 | 리뷰 지적이 사소하거나 틀렸을 때 |
| 고객요청사항 재분석 | step03 | 명세를 처음부터 다시 써야 할 때 |
| 요구사항분석서 수정 | step39 | 지적된 곳만 고치면 될 때 (보통 이것) |
| 중지 | FAIL | 요청 자체를 다시 받아야 할 때 |

#### step39 · `리뷰 지적에 따른 요구 명세 수정`

| 항목 | 내용 |
|---|---|
| 종류 | AGENT — `sm-requirement-analyze-agent` (`previous: ${state.spec}`) |
| instruction | 사람의 의견(`${arrival:}`) + 리뷰어 지적(`${state.review.reason:}`). **둘이 어긋나면 사람의 의견을 따른다** |
| 남기는 값 | `spec` |
| 다음 | step88 (저장 → 검사 → 그리기 → 다시 리뷰) |

#### step27 · `요구 명세 수정`

| 항목 | 내용 |
|---|---|
| 종류 | AGENT — `sm-requirement-analyze-agent` (`previous: ${state.spec}`) |
| instruction | `${arrival}` — 영향도 승인(step09)이나 개발 승인(step19)에서 [요구사항 수정]을 고르며 적은 의견. 질문에 기본안과 다르게 답하거나 행동을 고치고 빼고 더할 때 |
| 다음 | step88 → … → step05 리뷰부터 다시 |

요구 명세가 바뀌면 리뷰부터 다시 받는다. 리뷰를 통과하면 step07이 기존 영향도분석서를 발견하고 **새로 쓰지 않고 맞춘다**(구간 C).

> **`document-revise-agent`가 고치는 법** (step25·26·37·38·52 공통. 요구 명세는 위처럼 따로 고친다)
> 1. 고칠 문서를 한 번씩 읽는다.
> 2. 지시를 항목으로 나누고, 항목 하나를 고친 뒤 다음으로 넘어간다(조사가 필요 없는 항목부터). 중간에 Tool 한도가 끝나도 고친 것은 남는다.
> 3. 함께 맞춰야 할 문서(예: 설계서를 고치면 태스크 목록·DDL)도 같이 고친다.
> 4. 주 문서 끝 `## 수정 이력`에 `- {결정 이름}: 반영 - … / 반영하지 않음 - …` 한 줄을 남긴다.
> 주 문서(목록의 첫 번째)를 실제로 고쳤는지 엔진이 확인한다(`requiredWrites`).

---

### 구간 C. 영향도 분석 — step07~step09, step38, step26, step78·79

"**어디를** 고치고 **어디에** 영향이 가나"만 찾는다. "어떻게 고칠지"는 설계 단계가 정한다.

```mermaid
flowchart TD
    IN(["step05 통과 /<br/>step06 그대로 진행"]) --> step07[["step07 · 07<br/>02.impact.md 있나?<br/>isFileExist"]]:::route
    step07 -->|"false<br/>(처음)"| step08("step08 · 09<br/>영향도 분석<br/>sm-analyze-impact-agent"):::agent
    step07 -->|"true<br/>(이어받았거나 요구사항이 바뀌어 돌아옴)"| step111[["step111·112<br/>기준 사본과 지금 명세 비교<br/>diffFiles"]]:::route
    step111 -->|changed| step38("step38 · 08<br/>기존 영향도 맞춤(바뀐 줄만)<br/>document-revise-agent"):::agent
    step111 -->|"same / unknown"| step78
    step08 --> step108["step108<br/>기준 명세 사본 남기기"]
    step38 --> step108
    step108 --> step78["step78·79 · 10<br/>승인 전 참고 기능 코드 모으기"]
    step78 --> step09{{"step09 · 10<br/>영향도 분석 승인<br/>(설계자)"}}:::appr
    step09 -->|"승인(설계진행)"| OUT(["→ step10 구간 D"])
    step09 -->|영향도 수정| step26("step26 · 60<br/>영향도분석서 수정<br/>document-revise-agent"):::agent
    step09 -->|영향도 재분석| step08
    step09 -->|요구사항 수정| REQ(["→ step27 구간 B"])
    step09 -->|중지| FAIL((FAIL)):::bad
    step26 --> step78
    FROM(["step13·step19의<br/>[영향도 수정]"]) --> step26

    classDef route fill:#e0f2fe,stroke:#0369a1,color:#0c4a6e
    classDef agent fill:#dcfce7,stroke:#15803d,color:#14532d
    classDef appr fill:#fee2e2,stroke:#b91c1c,color:#7f1d1d
    classDef bad fill:#7f1d1d,stroke:#450a0a,color:#ffffff
```

#### step07 · `07-기존 영향도분석서 확인`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL + routes — `isFileExist` |
| 받는 값 | `filePath: ${input}/${state.now}/02.impact.md` |
| 다음 | `"true"` → step111 / `"false"` → step08 / 실패 → FAIL |

처음 실행이면 파일이 없으니 step08로 가서 새로 쓴다. 이어받았거나 요구사항을 고친 뒤 돌아온 경우엔 파일이 있으니 step111로 가서 **요구 명세에서 바뀐 줄이 있는지**부터 본다.
파일이 없는 것은 정상 결과라서 이력에 실패로 남지 않는다(2.4.1).

#### step08 · `09-영향도 분석`

| 항목 | 내용 |
|---|---|
| 종류 | AGENT — `sm-analyze-impact-agent` (2.10.0), `reasoning: high`, Tool 한도 40 |
| 받는 값 | `base_dir`, `request`, `source_dir: ${state.projectRevision.sourceRoot}`, `requirement`, `instruction`, `history` |
| 남기는 값 | `impactPath` (저장한 파일과 결정 필요 사항) |
| 다음 | step78 / 실패하면 실행 실패 |
| 쓸 수 있는 Tool | knowledge 6종(`knowledgeSearch`, `knowledgeImpact`, `knowledgeCallers`, `knowledgeCallees`, `knowledgeFindMethods`, `knowledgeTableUsage`), `searchInFiles`, `readFileLines`, DB 조회 4종, 쓰기 3종 |
| Skill | preload `handling-instructions`, `source-investigation`, `document-writing` / allowed `projects/${input.project_id}/**` |

`02.impact.md`에 쓰는 것:

| 절 | 내용 |
|---|---|
| 수정사항 표 | 번호 / 목적 / 대상 파일 절대경로 / 위치(줄 범위) / 변경 내용 / 영향도 |
| 현재 코드 | 고칠 곳마다 **읽은 원문을 그대로** 옮김(앞뒤 3줄, 40줄 이내). 설계는 이걸 보고 파일을 다시 열지 않는다 |
| 신규기능 | 참고 파일 목록(층별: 화면, Controller, Service, DAO, 쿼리, VO)과 등록 위치. 비슷한 기능이 없으면 "참고 기능 없음" + 층마다 관례 파일 하나 |
| `## 참고 기능` | **본뜰 기존 기능의 화면 경로(또는 대표 주소)**를 한 줄에 하나, 많아야 3개. 구간 D가 이것으로 코드를 모은다 (2.2.0) |
| 현행 확인 | 요구와 현실이 어긋날 때(신규라는데 이미 있음 등) 사실만 표로. 판단은 사람에게 |
| 결정 필요 사항 | 맨 끝 |

요청서에 프로젝트ID가 있으면 **knowledge Tool부터** 쓴다. 파일 검색만으로는 같은 사실을 여러 번 찾고 읽어야 해서 Tool 한도 안에 끝내지 못한다(Skill `source-investigation`의 "알고 싶은 것 → 쓸 Tool" 표).

#### step111 · `영향도분석서를 쓴 뒤 바뀐 요구 명세 찾기`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL + routes — `diffFiles`(범용). 결과의 `route`로 바로 갈린다(3.9.0 전에는 step112 `routeValue`가 따로 있었다) |
| 받는 값 | before `02.impact.basis/01.customer_requirement.md`(영향도분석서를 쓰거나 맞출 때의 명세), after `01.customer_requirement.md`(지금 명세), `ignoreSections: [수정 이력]` |
| 남기는 값 | `impactSpecDiff` (`{route, changed, missing, text, message, warning}`) |
| 다음 | `same` → step78 / `changed` → step38 / `unknown` → step78 |

**왜 있나.** 예전에는 영향도분석서가 있기만 하면 step38에 "요구사항분석서 전체에 영향도분석서 전체를 맞춰라"를 맡겼다. 끝나는 조건이 없는 일이라 하나를 고쳐도 "더 있나?"를 다시 보게 된다. 실행 cded406c(2026-12-10)에서는 이어받은 명세가 수정 이력 한 줄 말고는 같았는데도, deepseek-v4.1-flash가 추론만 6만 토큰을 쓰다 반복에 빠져 네 번 모두 실패했다. 바뀐 곳은 계산하면 하나로 정해지므로 Tool이 구한다.

- `same`: 명세가 영향도분석서를 쓸 때와 같다. 맞출 것이 없으니 Agent를 부르지 않는다.
- `unknown`: 기준 사본이 없다(이 방식 전의 실행에서 이어받은 문서). 대조를 맡기지 않고 넘어가며, 영향도 승인(step09) 화면에 "맞추지 않았다"는 안내(`impactSpecDiff.warning`)가 보인다.
- 리뷰 판정·리뷰 불통과 결정(`${arrival}`)은 명세에 대한 것이라 그 내용은 명세의 바뀐 줄에 이미 들어 있다. 그래서 의견만으로 step38을 부르지 않는다.

#### step38 · `22-기존 영향도분석서 맞춤`

| 항목 | 내용 |
|---|---|
| 종류 | AGENT — `document-revise-agent` |
| 고칠 문서 | `02.impact.md` |
| instruction | "영향도분석서를 쓴(또는 마지막으로 맞춘) 뒤 요구사항분석서가 아래처럼 바뀌었다. 바뀐 줄에 걸린 곳만 반영한다. 바뀌지 않은 부분은 다시 대조하지 않는다" + `${state.impactSpecDiff.text}` + `${arrival:}` |
| reference | `[요구사항분석서] ${state.requirement}` (바뀐 줄의 앞뒤 맥락용) |
| 다음 | step108 |

#### step108 · `24-영향도분석서의 기준 명세 남기기`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `writeFile` |
| 받는 값 | `${state.requirement}` → `02.impact.basis/01.customer_requirement.md` |
| 다음 | step78. 실패해도 step78(다음 비교가 `unknown`이 될 뿐이다) |

step08(새로 씀)과 step38(맞춤) 뒤에 돈다. [영향도 수정](step26)은 명세를 바꾸지 않으므로 사본을 새로 남기지 않는다. SM 화면이 다음 실행을 시작할 때 이 폴더를 `02.impact.md`와 **같은 실행에서** 함께 `carry-over/`로 옮기고, step80(`copyFiles`)이 작업 폴더로 가져온다. 다른 실행의 사본과 섞이면 바뀐 곳을 잘못 알게 되기 때문이다.

#### step78 · `10-승인 전 참고 기능 시작점 읽기` / step79 · `10-승인 전 참고 기능 코드 모으기`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `readMarkdownSection`, `knowledgeFeatureCode` |
| 받는 값 | `02.impact.md`의 `## 참고 기능`, 프로젝트ID, 리비전의 소스 위치 |
| 남기는 값 | `previewEntries`, `previewReference`, 실패하면 `previewError` |
| 다음 | step09. 실패해도 step09 |

구간 D(step46·48)와 같은 일을 승인 앞에서 한 번 한다. 승인하는 사람과 SM 화면의 검토용 실행이 `02-1.reference-code.md`를 함께 볼 수 있다. 승인 화면에서 영향도분석서를 고칠 수 있으므로 설계에 넘기는 문서는 승인 뒤에 다시 만든다. 본뜰 기능이 없는 것은 정상 결과라서 두 step 모두 `optional: true`다. `## 참고 기능` 절이 없거나 시작점이 없으면 성공으로 남기고 `02-1`을 만들지 않는다. `previewError`는 분석 서버에 닿지 못하는 것 같은 오류에만 남는다(2.24.1).

#### step09 · `10-영향도 분석 승인`

| 항목 | 내용 |
|---|---|
| 종류 | APPROVAL — `ARCHITECT` |
| 남기는 값 | `impactApproval` |
| 화면에 보이는 것(`notes`) | 요구 명세에서 요청서에 없던 행동(함축·추정)과 질문(`specDigest`), ID 연결 검사에서 남은 문제(`specCheck.feedback`), 참고 기능 코드를 모으지 못한 이유 |

3.0.0부터 이 승인이 **요구 명세 승인을 겸한다.** 승인을 하나 더 두면 사람의 대기가 한 번 늘어서다. 승인하는 사람은 `01.customer_requirement.md`(명세)와 `02.impact.md`(영향도)를 함께 본다.

| 선택지 | 가는 곳 | 하는 일 |
|---|---|---|
| 승인(설계진행) | step10 | 설계 단계로. 답하지 않은 질문은 기본안대로 |
| 영향도 수정 | step26 | 의견에 적은 곳만 고침 |
| 영향도 재분석 | step08 | 처음부터 다시 조사·작성 |
| 요구사항 수정 | step27 | 명세를 고치고(질문에 다르게 답하기, 행동 고치기·빼기·더하기) 리뷰부터 다시 |
| 중지 | FAIL | |

#### step26 · `60-영향도분석서 수정`

| 항목 | 내용 |
|---|---|
| 종류 | AGENT — `document-revise-agent` |
| 고칠 문서 | `02.impact.md` |
| instruction | `${arrival}` — step09·step13·step19에서 [영향도 수정]을 고르며 적은 의견 |
| 다음 | step78 → step09 (다시 승인받기) |

설계·개발 승인에서 [영향도 수정]을 골라도 여기로 온다. 영향도를 다시 승인하면 step11이 기존 설계서를 발견하고 **맞춤**(step37)으로 간다.

---

### 구간 C-2. 영향 후보 — step98~step107

바뀌는 기존 코드·데이터 때문에 **함께 고쳐야 할 기존 프로그램**을 기계로 모으고 Agent가 하나씩 판정한다. 찾는 일을 영향도 Agent의 재량에 두지 않는다.

```mermaid
flowchart LR
    step79 --> step98["step98 · 26<br/>변경 대상 표 읽기<br/>readMarkdownTable"]:::tool
    step98 --> step104["step104 · 28<br/>변경 대상 검사<br/>knowledgeCheckTargets"]:::tool
    step98 -.->|표·칸 없음| step107("step107 · 27<br/>변경 대상 표 다시 쓰기<br/>document-revise-agent"):::agent
    step107 -->|다시 읽기| step98
    step107 -.->|결정마다 1번 넘음| step09
    step104 -.->|실패| step99
    step104 -->|ok| step99
    step104 -->|problem| step106("step106 · 30<br/>변경 대상 고치기<br/>document-revise-agent"):::agent
    step106 -->|다시 읽고 검사| step98
    step106 -.->|결정마다 1번 넘음| step99
    step99["step99 · 31<br/>영향 후보 모으기<br/>knowledgeImpactAll"]:::tool --> step100("step100 · 32<br/>영향 후보 판정 (forEach)<br/>sm-impact-judge-agent"):::agent
    step99 -.->|실패| step100
    step100 --> step101["step101 · 33<br/>수정 필요 고르기<br/>filterList"]:::tool
    step101 --> step102["step102 · 34<br/>판정 문서<br/>renderTemplate"]:::tool
    step102 --> step103["step103 · 35<br/>승인 요약<br/>renderTemplate"]:::tool
    step103 --> step09{{"step09 · 36<br/>영향도 승인"}}:::appr
    classDef tool fill:#eef,stroke:#669
    classDef agent fill:#efe,stroke:#696
    classDef appr fill:#fee,stroke:#966
```

- **step98 `26-변경 대상 표 읽기`** — 영향도 Agent가 `02.impact.md`에 쓴 `## 변경 대상` 표(`ID | 종류 | 대상 | 고칠 파일 | 행동 ID | 바뀌는 것`)를 행 목록으로 읽는다(`state.impactTargets`). 칸은 순서가 아니라 머리줄 이름으로 찾으므로(`columns`), 모델이 칸 순서를 바꾸거나 칸을 더해도 값이 제 칸에 들어간다. 제목은 번호·강조·끝 괄호를 붙여도 찾는다. 바뀌는 것이 없으면 `| - | … | 없음 |` 한 줄이라 빈 목록이다.
- **step107 `27-변경 대상 표 다시 쓰기`** — 제목·표·약속한 칸이 없어 step98이 실패하면, 그 이유(`state.impactCandidatesError`: 어느 칸이 없는지와 표의 머리줄)와 약속한 머리줄을 `document-revise-agent`에 주어 표를 그 모양으로 옮기게 한다. 고친 뒤 step98로 돌아간다. 결정마다 한 번이고, 그래도 못 읽으면 영향도 승인으로 가서 이유를 보인다. 예전처럼 빈 목록으로 넘어가 영향 후보 판정이 조용히 빠지는 일을 막는다.
- **step104 `28-변경 대상 검사`** — `knowledgeCheckTargets`가 표의 줄마다 이름이 분석 결과에 있는지 본다(TABLE은 그 테이블을 쓰는 SQL, COLUMN은 SQL에 나온 칸, STATEMENT·METHOD·TYPE은 이름). 없으면 **문제**다. FILE을 뺀 줄이 10줄을 넘는 것은 문제로 세지 않고 `notice`로 영향도 승인 화면에만 보인다(어느 줄을 뺄지는 기계가 정할 수 없어서, 3.6.0). TABLE인데 '바뀌는 것'에 그 테이블의 칸 이름이 낱말로 들어 있으면 COLUMN으로 좁히라는 **알림**이다(새 칸이 생기는 것이면 그대로 두어도 된다). 고쳐 주지는 않고 고칠 글(`feedback`)만 낸다. 결과의 `route`로 바로 갈린다: 둘 다 없으면(`ok`) step99, 있으면(`problem`) step106(3.9.0 전에는 step105 `routeValue`가 따로 있었다).
- **step106 `30-변경 대상 고치기`** — `document-revise-agent`가 `feedback`대로 `02.impact.md`의 표(와 그 ID를 가리키는 칸)만 고친다. 코드를 처음부터 다시 분석하지 않는다. 고친 뒤 step98로 돌아가 다시 읽고 검사한다. 사람의 결정마다 한 번만 고치고(`limit`), 그래도 남은 것은 그대로 후보를 모으고 영향도 승인 화면에 보인다(`state.impactTargetCheck.feedback`). 고치기가 실패하면(계약에 맞는 답을 받지 못함) 실행을 끝내지 않고 고치기 전 표로 step99에 가며, 사유는 `state.impactFixError`로 승인 화면에 보인다(3.6.0).
- **step99 `31-영향 후보 모으기`** — `knowledgeImpactAll`이 대상마다 dstone-knowledge 영향도를 돌리고, 대상이 쓰는 테이블을 읽는 곳까지 따라간다. 진입점 클래스·화면·클래스 단위 묶음(C-ID)으로 모으되, 두 개 이상의 진입점·화면이 거치는 메소드는 클래스별 '공통 메소드 묶음'으로 떼어 한 번만 판정하게 하고(진입점 묶음엔 그 C-ID만 남긴다) 거리·신뢰도 순으로 40묶음(LOW는 15)까지만 판정 대상으로 두고, 나머지는 '판정하지 않은 후보'로, 분석이 잇지 못했을 수 있는 곳(리플렉션 등)은 건수와 예시로 `02-3.impact-candidates.md`에 적는다. 실패하면 이유를 `state.impactCandidatesError`에 두고, step100이 빈 판정을 남겨 지난 바퀴의 판정이 남지 않게 한다.
- **step100 `32-영향 후보 판정`** — `sm-impact-judge-agent`가 묶음마다(병렬) 수정 필요 / 회귀만 / 무관과 근거(파일:줄), 수정 필요면 고칠 것을 낸다. LOW 후보는 연결이 코드에 실제로 있는지부터 보고, 확신이 없으면 수정 필요 쪽으로 판정한다. 상태·구분 칸에 새 값이 생기면 기존 값으로 거르는 조건이 새 값의 행을 맞게 다루는지도 본다. 사람의 결정(`history`)에 C-ID가 있으면 그대로 따른다. 판정을 끝내지 못한 묶음은 실패로 기록된다(`state.impactJudgeRecords`).
- **step101~103** — 수정 필요만 골라 `state.impactMustChange`에 두고, 판정 문서 `02-4.impact-judgement.md`(판정 못 함 포함)와 승인 화면 요약(`state.impactDigest`: 수정 필요와 판정 못 함만)을 그린다.
- **그 뒤** — 영향도 승인에서 판정이 다르면 [영향도 수정]에 C-ID와 함께 적는다. 다시 step78 → step98로 와서 모으고 판정한다. 설계(step12)는 판정 문서를 `impact_judgement`로 받아 수정 필요 후보를 설계하고 C-ID를 남긴다. step50(`requiredTexts`)이 설계서에 없는 수정 필요 C-ID를 찾으면 step52가 '결정 필요 사항'에 적는다. 회귀만 후보는 설계서의 회귀 테스트 대상으로 간다.

### 구간 D. 본뜰 기능의 코드 모으기 — step10, step46~step49

**2.8.0에 새로 생긴 구간이다.** 새 기능을 설계할 때 "비슷하게 동작하는 기존 기능 하나"의 코드를 **화면부터 SQL까지 통째로** 모아 설계 Agent에 넘긴다.

> **왜 필요했나** — 설계 Agent가 참고 코드를 스스로 찾으면 화면은 A 기능에서, 받는 Controller는 B 기능에서 가져와 주고받는 형식이 어긋났다(실행 0bc967d2의 팝업). 업로드 부품이나 공통 서비스의 사전 조건 같은 프로젝트 관례를 모른 채 새로 짓기도 했다(실행 9dc51bb8). dstone-knowledge가 저장한 관계를 따라 모으면 **한 기능의 짝끼리만** 들어온다.

```mermaid
flowchart LR
    step09{{"step09<br/>승인(설계진행)"}}:::appr --> step10["step10 · 11<br/>02.impact.md 읽기"]:::tool
    step10 -->|state.impact| step46["step46 · 12<br/>## 참고 기능 절 읽기"]:::tool
    step46 -->|state.referenceEntries| step48["step48 · 13<br/>knowledgeFeatureCode<br/>→ 02-1.reference-code.md"]:::tool
    step48 --> step49["step49 · 14<br/>모은 코드 읽기"]:::tool
    step49 -->|state.referenceCode| step11(["→ step11 설계"])
    step46 -.->|"절 없음<br/>→ referenceError"| step11
    step48 -.->|"못 모음<br/>→ referenceError"| step11

    classDef tool fill:#eef2f7,stroke:#5b6b82,color:#1f2937
    classDef appr fill:#fee2e2,stroke:#b91c1c,color:#7f1d1d
```

**설계서 크기(sm-workflow 2.27.0).** 읽는 step은 설계서가 100000자를 넘으면 실패해 실행을 FAILED로 만든다. 재개발마다 개발 Agent가 설계서에 코드를 덧붙여 커지던 것을 두 가지로 막는다. 개발 Agent(`sm-developer-agent` 2.13.0)는 설계서에 없던 곳을 고쳐도 코드를 옮기지 않고 설명 한두 줄만 남기며, 형식 확인(step53) 뒤의 `설계서 크기 확인`(step86)이 상한을 넘은 설계서를 `설계서 크기 줄이기`(step87, `document-revise-agent`, 결정마다 1번)로 한 번 줄인다. 그래도 넘으면 그대로 두고 다음 step으로 간다.

**참고 프로젝트(sm-workflow 2.26.0).** 초기 프로젝트라 본뜰 기능이 없으면, 영향도 Agent(`sm-analyze-impact-agent` 2.6.0)가 프로젝트 관리의 '참고 프로젝트'(`state.projectRevision.referenceProjects`, 입력 `reference_projects`)에서 찾아 `## 참고 기능` 절에 `- 프로젝트: ID` 줄과 그 프로젝트의 화면 경로나 주소를 적는다. 두 `knowledgeFeatureCode` step(참고 기능 코드 모으기, 승인 전 참고 기능 코드 모으기)은 `allowedProjects`로 같은 목록을 받아 그 ID가 등록된 것인지 확인하고, 그 프로젝트의 분석 결과와 원문 API로 코드를 모은다. 등록되지 않은 ID이면 실패로 끝나 `referenceError`에 이유가 남고 설계는 참고 코드 없이 진행한다.

`knowledgeFeatureCode`가 따라가는 관계:

```mermaid
flowchart LR
    SCR["시작 화면<br/>(JSP 등)"] -->|호출| URL["주소<br/>/board/insert.do"]
    URL -->|매핑| M1["처리 메소드<br/>Controller"]
    M1 -->|호출| M2["바로 아래 메소드<br/>Service"]
    M2 -->|호출| M3["더 깊은 메소드<br/>DAO"]
    M3 -->|실행| SQL["SQL<br/>MyBatis 등"]
    M1 -->|여는| POP["팝업 화면"]
```

넣는 순서는 **시작 화면 → 팝업 화면 → 처리 메소드 → 바로 아래 메소드 → SQL → 더 깊은 메소드**다. 업로드 부품, 팝업 열기와 값 넘기기 같은 관례는 화면에 있기 때문이다. 글자 수 한도를 넘는 것은 위치만 적는다.

#### step10 · `11-영향도분석서 읽기`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `readFile` (6만 자) |
| 남기는 값 | `impact` |
| 다음 | step46 / 실패 → FAIL |

#### step46 · `12-참고 기능 시작점 읽기`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `readMarkdownSection` (`02.impact.md`의 `## 참고 기능`) |
| 남기는 값 | `referenceEntries` / 실패하면 `referenceError` |
| 다음 | step48 / 실패 → step11 |

#### step48 · `13-참고 기능 코드 모으기`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `knowledgeFeatureCode` |
| 받는 값 | `projectId: ${state.projectId}`(step02가 읽은 값), `sourceRoot: ${state.projectRevision.sourceRoot}`, `entries: ${state.referenceEntries}`, `outputFile: …/02-1.reference-code.md`, `sourceRevision: ${state.projectRevision.revision:}`(dstone-knowledge가 분석한 리비전과 다르면 결과와 문서 첫머리에 경고) |
| 남기는 값 | `referenceResult` (`{success, file, included, omitted, notFound, message}`) / 실패하면 `referenceError` |
| 다음 | step49 / 실패 → step11 |

dstone-knowledge의 분석 결과(관계)에서 위치를 얻고, 실제 코드는 **지금 원본 소스**에서 읽어 문서에 넣는다.

#### step49 · `14-참고 기능 코드 읽기`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `readFile` (6만 자) |
| 남기는 값 | `referenceCode` / 실패하면 `referenceError` |
| 다음 | step11 (성공이든 실패든) |

> **이 구간은 실패해도 멈추지 않는다.** 네 노드 모두 `onFailure: step11`이고 실패 이유를 `state.referenceError`에 둔다. 설계 Agent는 `reference_error`가 있으면 `reference_code`를 쓰지 않고 예전처럼 설계한다. 네 노드가 모두 성공하면 `referenceError`는 비어 있다(`saveError`는 성공하면 빈 값으로 덮어쓴다).

---

### 구간 E. 설계 — step11~step13, step37, step50~step52, step25

설계서·태스크 목록·DDL을 만들고, **사람에게 보여 주기 전에 기계로 형식을 검사**한 뒤 설계 승인을 받는다.

```mermaid
flowchart TD
    IN(["step49에서"]) --> step11[["step11 · 15<br/>03-1.design.md 있나?"]]:::route
    step11 -->|"false (처음)"| step12("step12 · 17<br/>아키텍처 설계<br/>sm-architect-agent"):::agent
    step11 -->|"true (앞 문서가 바뀌어 돌아옴)"| step115[["step115·116<br/>기준 사본과 지금 앞 문서 비교<br/>diffFiles"]]:::route
    step115 -->|changed| step37("step37 · 16<br/>기존 설계서 맞춤(바뀐 줄·의견만)<br/>document-revise-agent"):::agent
    step115 -->|"same / unknown"| step117[["step117<br/>승인 의견이 없나?"]]:::route
    step117 -->|"의견 있음"| step37
    step117 -->|"의견 없음"| step50
    step12 --> step113["step113·114<br/>기준 사본 남기기"]
    step37 --> step113
    step113 --> step50
    step25("step25 · 58<br/>설계서 수정<br/>document-revise-agent"):::agent --> step50

    subgraph CHK["사람에게 가기 전 형식 검사 (2.8.0)"]
        step50[["step50 · 18<br/>checkDocuments<br/>코드블록·표·DDL"]]:::route
        step52("step52 · 59<br/>형식만 고치기<br/>document-revise-agent<br/>limit 결정마다 1번"):::agent
        step50 -->|problem| step52
        step52 --> step50
    end

    step50 -->|ok| step13{{"step13 · 19<br/>설계 승인 (설계자)"}}:::appr
    step52 -.->|"한도 초과 (이미 1번 고침)"| step13
    step13 -->|"승인(개발진행, 서버 검증)<br/>승인(개발진행, 기본 검증)"| DEV(["→ step14 개발"])
    step13 -->|설계 수정| step25
    step13 -->|설계 다시 작성| step12
    step13 -->|영향도 수정| IMP(["→ step26"])
    step13 -->|중지| FAIL((FAIL)):::bad
    FROM(["step19의 [설계 수정]"]) --> step25

    classDef route fill:#e0f2fe,stroke:#0369a1,color:#0c4a6e
    classDef agent fill:#dcfce7,stroke:#15803d,color:#14532d
    classDef appr fill:#fee2e2,stroke:#b91c1c,color:#7f1d1d
    classDef bad fill:#7f1d1d,stroke:#450a0a,color:#ffffff
```

#### step11 · `15-기존 설계서 확인`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL + routes — `isFileExist` (`03-1.design.md`) |
| 다음 | `"true"` → step115 / `"false"` → step12 / 실패 → FAIL |

#### step115 · `설계서를 쓴 뒤 바뀐 앞 문서 찾기` / step117 · `설계서에 전할 승인 의견이 없는지`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL + routes — `diffFiles`(결과의 `route`로 바로 갈림, 3.9.0 전에는 step116 `routeValue`가 따로 있었다) → TOOL + routes — `containsValue` |
| 받는 값 | 짝 둘: `03-1.design.basis/01.customer_requirement.md` ↔ `01.customer_requirement.md`, `03-1.design.basis/02.impact.md` ↔ `02.impact.md`. `ignoreSections: [수정 이력]` |
| 남기는 값 | `designBasisDiff` |
| 다음 | `changed` → step37 / `same`·`unknown` → step117. step117은 `${arrival.comment:}`가 비었으면 step50, 있으면 step37 |

구간 C의 step111과 같은 까닭이다. 설계서를 쓴 뒤 앞 문서가 그대로이고 영향도 승인의 의견도 없으면 맞출 것이 없다. 의견이 있으면 그 의견이 할 일이 된다. 기준 사본이 없으면(`unknown`) 대조를 맡기지 않고, 설계 승인(step13) 화면에 안내(`designBasisDiff.warning`)가 보인다.

#### step12 · `17-아키텍처 설계`

| 항목 | 내용 |
|---|---|
| 종류 | AGENT — `sm-architect-agent` (2.8.0), `reasoning: medium`, Tool 한도 50 |
| 받는 값 | `base_dir`, `request`, `source_dir: ${state.projectRevision.sourceRoot}`, `requirement`, `impact`, `reference_code: ${state.referenceCode:}`, `reference_error: ${state.referenceError:}`, `instruction`, `history` |
| 남기는 값 | `architectPath` |
| 다음 | step113 / 실패하면 실행 실패 |
| 쓸 수 있는 Tool | 파일 읽기·검색·쓰기, knowledge 9종(코드 6 + 문서 3), DB 조회 4종 |
| Skill | preload `handling-instructions`, `source-investigation`, `document-writing` / allowed `projects/${input.project_id}/**` |

개발자가 **이 설계서만 보고 그대로 구현할 수 있게** 쓴다. 개발 단계는 설계서의 '변경 전'을 찾아 '변경 후'로 바꾸고, 참고 파일을 복사해 이름 바꿈 표대로 바꾸기만 한다. 설계서에 없는 것은 만들어지지 않는다.

| 만드는 파일 | 내용 |
|---|---|
| `03-1.design.md` | 설계 요약(5줄) / **변경 상세**(파일 · 위치 · 변경 전 · 변경 후 · 이유 · TASK) / API·DB(DDL)·예외 처리 / TASK별 확인 방법(화면 조작 순서와 기대 결과) / 회귀 테스트 대상 / **검증 방법 제안** / 결정 필요 사항 |
| `03-2.taskitems.md` | TASK / TASK-ITEM-01.. / 목적 / 대상 파일 / 변경 내용 / 선행 / 완료 기준 / 상태(대기). 아이템 하나가 바꾸는 파일 5개 이하 |
| `03-3.ddl(데이터베이스).md` | DDL이 있을 때만 |

설계하는 법 요점:

- **수정사항** — 영향도분석서의 '현재 코드'로 '변경 전'을 정한다. 한 곳에만 맞도록 앞뒤 줄을 포함해 **글자 그대로** 옮긴다. 기억이나 추정으로 적지 않는다.
- **신규기능** — `reference_code`가 있으면 참고 파일과 주고받는 짝(화면 ↔ Controller ↔ SQL, 팝업 여는 쪽 ↔ 팝업)을 **거기 함께 나온 것끼리** 고른다. 동작하는 방식은 바꾸지 않고 본뜬다. 이름 바꿈 표(클래스, 메서드, URL, 쿼리ID, 테이블, 컬럼… "참고 → 신규"), 빼는 것, 더하는 것을 적는다.
- **스스로 확정하지 않는 것** — 영향도 밖 파일, 아키텍처 규칙을 벗어나는 방식, 새 라이브러리, DB 구조 변경. 설계에 넣되 '결정 필요 사항'에 대안과 장단점을 적는다(요청서가 직접 요구한 테이블 신설은 예외).
- **검증 방법 제안** — 서버 검증 / 기본 검증 가운데 하나와 이유. 망설여지면 서버 검증. **고르는 건 사람이다**(step13).

#### step37 · `16-기존 설계서 맞춤`

| 항목 | 내용 |
|---|---|
| 종류 | AGENT — `document-revise-agent` |
| 고칠 문서 | `03-1.design.md`, `03-2.taskitems.md`, `03-3.ddl(데이터베이스).md` |
| instruction | "설계 문서를 쓴(또는 마지막으로 맞춘) 뒤 두 앞 문서에서 바뀐 줄은 아래와 같다. 바뀐 줄과 결정의 의견에 걸린 곳만 반영한다. 그 밖의 부분은 다시 대조하지 않는다. 재개발과 자동 수정으로 고친 내용(`## 수정 이력`)은 바뀐 줄과 어긋나지 않는 한 그대로 둔다" + `${state.designBasisDiff.text}` + `${arrival:}` |
| reference | 요구사항분석서 + 영향도분석서 전문(바뀐 줄의 앞뒤 맥락용) |
| 다음 | step113 |

#### step113·114 · `44-설계서의 기준 문서 남기기`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `writeFile` 두 번 |
| 받는 값 | `${state.requirement}` → `03-1.design.basis/01.customer_requirement.md`, `${state.impact}` → `03-1.design.basis/02.impact.md` |
| 다음 | step50. 실패해도 step50 |

#### step50 · `18-설계 문서 형식 확인`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL + routes — `checkDocuments` |
| 받는 값 | `files: [03-1.design.md, 03-2.taskitems.md]`, `ddlFile: 03-3.ddl(데이터베이스).md`, `sizeLimits`(설계서 100000, 목록 60000) |
| 남기는 값 | `docCheck` (`{route, problems, checked, skipped, message}`) |
| 다음 | `ok` → step13 / `problem` → step52 / 실패 → step13 |

서버를 띄우지 않고 몇 초 안에 잡을 수 있는 것을 본다.

| 검사 | 예 |
|---|---|
| 닫히지 않은 코드 블록 | ```` ``` ```` 짝이 안 맞음 |
| 칸이 어긋난 표 | 머리줄은 6칸인데 어떤 줄은 7칸(칸 안에 세로 막대가 들어감) |
| 글자 수가 상한을 넘은 문서(크기 초과) | 뒤의 읽는 step(step14)이 실패하기 전에, 사람이 승인하기 전에 알린다 |
| DDL을 DDL 반영 확인(step60)과 같은 규칙으로 읽기 | 실행 ff9ec3c7에서 DDL 문서 끝의 ```` ``` ```` 하나 때문에 기동이 두 번 실패했고, 사람은 승인할 때 못 봤다 |

#### step52 · `59-설계 문서 형식 고치기`

| 항목 | 내용 |
|---|---|
| 종류 | AGENT — `document-revise-agent` |
| 고칠 문서 | 설계 문서 셋 |
| instruction | "기계 검사가 찾은 것만 고친다. 형식 오류는 내용(코드, 표의 값, SQL)을 바꾸지 않는다. 크기 초과는 되풀이한 설명과 코드만 줄이고, 구현에 필요한 코드·이름·값은 빼지 않는다. 그래도 넘으면 요청을 나눠야 한다고 답한다. 닫히지 않은 블록은 닫는 줄을 넣거나 빈 여는 줄을 지운다. 표 칸 안의 세로 막대는 역슬래시를 붙여 쓰거나 `코드`로 감싼다" + `${state.docCheck.message}` |
| 횟수 한도 | `limit: {max: 1, scope: ${decisions:}, over: step13}` — 사람의 결정 하나마다 **한 번만** 고친다. 고쳐도 또 걸리면 실행하지 않고 그대로 설계 승인으로 간다(사람이 보고 판단). 2.11.0 전에는 step51(`countUp`)이 셌다 |
| 다음 | step50 (다시 검사) / 한도 초과 → step13 |

#### step13 · `19-설계 승인`

| 항목 | 내용 |
|---|---|
| 종류 | APPROVAL — `ARCHITECT` |
| 남기는 값 | `designApproval` (뒤에서 step43이 `decision`을 본다) |

| 선택지 | 가는 곳 | 하는 일 |
|---|---|---|
| **승인(개발진행, 서버 검증)** | step14 | 개발 후 **테스트 서버에서 검증** |
| **승인(개발진행, 기본 검증)** | step14 | 개발 후 **서버를 띄우지 않음**(컴파일·형식 확인만) |
| 설계 수정 | step25 | 의견에 적은 곳만 고침 |
| 설계 다시 작성 | step12 | 처음부터 다시 (고친 내용이 사라질 수 있음) |
| 영향도 수정 | step26 | 영향도를 고치고 다시 승인 → 설계 맞춤 |
| 중지 | FAIL | |

승인 두 가지는 모두 step14로 가지만, 어느 것을 골랐는지가 `designApproval`에 남아 **구간 H에서 검증 깊이를 가른다**(2.7.0).

#### step25 · `58-설계서 수정`

| 항목 | 내용 |
|---|---|
| 종류 | AGENT — `document-revise-agent` |
| 고칠 문서 | 설계 문서 셋 |
| instruction | `${arrival}` (step13 또는 step19의 [설계 수정] 의견) |
| reference | `${state.compileError:}` — 지난 컴파일 오류가 있으면 같이 본다 |
| 다음 | step50 → (형식 검사) → step13 |

---

### 구간 F. 개발 — step14, step16~step17, step63, step65~step70, step54, step57

설계서대로 `dev-resources/`에 코드를 만든다. **원본은 읽기만 한다.**

```mermaid
flowchart TD
    step13{{"step13<br/>설계 승인"}}:::appr --> step14["step14 · 20<br/>설계서·목록 읽기<br/>readFiles"]:::tool
    step14 -->|"state.docs<br/>{design, taskitems}"| step16["step16 · 21<br/>dev-resources 비우기<br/>deleteDir"]:::tool
    step16 -->|"compileError도 비움"| step63["step63 · 22<br/>검증 누적 결과 비우기<br/>mergeByKey"]:::tool
    step63 --> step65["step65 · 23<br/>PASS 아닌 검증 결과 고르기<br/>filterList"]:::tool
    RE(["step20<br/>재개발 · 설계서 다시 읽기"]) --> step65
    step65 -->|state.verificationOpen| step70["step70 · 26<br/>개발 전 파일 상태<br/>fileChanges"]:::tool
    step70 -->|state.devBefore| step17("step17 · 27<br/>개발<br/>sm-developer-agent"):::agent
    step17 -->|state.develop| step66[["step66 · 28<br/>바뀐 파일 확인<br/>fileChanges"]]:::route
    step66 -->|unchanged| step68("step68 · 30<br/>수정 없는 개발 다시<br/>sm-developer-agent<br/>limit 결정마다 1번"):::agent
    step68 --> step66
    step68 -.->|"한도 초과 · 실패"| step69{{"step69 · 31<br/>코드 수정 없음 승인"}}:::appr
    step69 -->|재개발| RE
    step69 -->|그대로 검증| step54
    step69 -->|실패| FAIL((FAIL)):::bad
    step66 -->|"first · changed"| step54[["step54 · 32<br/>보류 0건?<br/>containsValue"]]:::route
    step54 -->|"true"| step18(["→ step18 컴파일"])
    step54 -->|"false (보류 있음)"| step57("step57 · 57<br/>보류 이어서 개발<br/>sm-developer-agent<br/>limit 결정마다 1번"):::agent
    step57 -.->|한도 초과| step18
    step57 --> step18

    classDef tool fill:#eef2f7,stroke:#5b6b82,color:#1f2937
    classDef route fill:#e0f2fe,stroke:#0369a1,color:#0c4a6e
    classDef agent fill:#dcfce7,stroke:#15803d,color:#14532d
    classDef appr fill:#fee2e2,stroke:#b91c1c,color:#7f1d1d
    classDef bad fill:#7f1d1d,stroke:#450a0a,color:#ffffff
```

#### step14 · `20-설계서와 태스크아이템 목록 읽기`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `readFiles` (파일마다 `name`, `required: true`, `maxChars`는 설계서 100000·목록 60000) |
| 읽는 파일 | `03-1.design.md`(name `design`), `03-2.taskitems.md`(name `taskitems`) |
| 남기는 값 | `docs` → `${state.docs.design}`, `${state.docs.taskitems}` |
| 다음 | step16 / 실패 → step13 (둘 중 하나라도 없거나 상한을 넘으면. 진행 기록에 이유가 남고, [설계 수정]으로 고친다) |

2.11.0 전에는 `readFile` step 둘(step14, step15)이었다. 하나로 합쳐도 동작(없으면 실패, 크면 자르지 않고 실패)은 같다. 재개발(step20), 자동 수정(step32), 검증 전(step41)의 다시 읽기도 같은 모양이다.

#### step16 · `21-기존개발디렉토리초기화`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `deleteDir` (`dev-resources`) |
| 남기는 값 | `saveError: compileError` → 성공하면 `compileError`가 **빈 값**이 된다 |
| 다음 | step63 / 실패하면 실행 실패 |

설계를 승인하고 개발로 갈 때만 지난 개발 결과를 비운다. **설계서에서 빠진 파일이 개발 폴더에 남지 않게** 하려는 것이다. 지난 컴파일 오류도 함께 지워서 새 개발에 묵은 오류가 따라가지 않는다.
[재개발]은 이 노드를 지나지 않는다(step20 → step65). 있는 결과를 고치기 때문이다.

#### step63 · `22-검증 누적 결과 비우기`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `mergeByKey` (넘기는 목록 없이 `key: id`만 → 빈 목록) |
| 남기는 값 | `verificationAll` (빈 목록) |
| 다음 | step65 |

개발 폴더를 새로 만들면 지난 검증 결과는 더 이상 이 코드의 것이 아니다. 비우지 않으면 새로 만든 코드에 옛 PASS가 남는다(2.14.0).

#### step65 · `23-개발에 넘길 검증 결과 고르기(PASS 제외)`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `filterList` (`list: ${state.verificationAll}`, `whereNot: {result: PASS}`) |
| 남기는 값 | `verificationOpen` |
| 다음 | step71 / 실패해도 step71 |

개발 Agent에는 누적 검증 결과 가운데 **PASS가 아닌 것만** 넘긴다. 재개발이 검증이 이미 찾은 원인을 보고 고치게 하되, 지난 PASS를 보고 "이미 처리됐다"고 판단하지 않게 하려는 것이다(2.18.0, 실행 5def8189).

#### step71 · `24-지난 변경 검토 의견 비우기` / step72 · `25-지난 검토 보완 결과 비우기`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `mergeByKey` (넘기는 목록 없이 `key: id`만 → 빈 목록) |
| 남기는 값 | step71 `changeReview`, step72 `reviewFix` (빈 목록) |
| 다음 | step71 → step72 → step70 (실패해도 같음) |

지난 재개발의 검토 의견이 이번 개발 승인 화면에 남지 않게 한다. 모든 개발이 지나는 자리라서 어느 길로 다시 개발해도 비워진다(2.23.0).

#### step70 · `26-개발 전 개발 폴더 상태 남기기`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `fileChanges` (`basePath: …/dev-resources`, `copyDir: ${input}/.work-copy/실행 시각-dev`) |
| 남기는 값 | `devBefore` (파일 상태. 사본은 step73이 바뀐 줄을 만들 때 쓴다) |
| 다음 | step17 / 실패해도 step17 |

개발이 끝난 뒤 step66이 견줄 기준을 남긴다.

#### step17 · `27-개발`

| 항목 | 내용 |
|---|---|
| 종류 | AGENT — `sm-developer-agent` (2.14.0), `reasoning: medium`, Tool 한도 120 |
| 받는 값 | `project_id`, `base_dir`, `source_dir`, `request`, `design`, `taskitems`, `instruction`, `history`, `verification: ${state.verificationOpen:}`, `compile_error: ${state.compileError:}`, `recent_changes: ${state.workChanges.diff:}`(재개발 때 지난 검증 직전에 실제로 바뀐 줄) |
| 남기는 값 | `develop` (`{completed, pending, pendingReasons, unfinished, notApplied, reportedFixes, unresolved, taskitemsRecorded, designSynced}`) |
| 다음 | step66 / 실패 → FAIL |
| 쓸 수 있는 Tool | `readFileLines`, `isFileExist`, `writeFile`, `editFileTexts`, `appendFile`, `copyFileWithReplace`, `searchInFiles`, `knowledgeSearchDocs`, `knowledgeGetChunks`, `compileJava`, `checkSources` |
| Skill | preload `handling-instructions`, `source-investigation`, `troubleshooting` / allowed `projects/${input.project_id}/**` |

```mermaid
flowchart LR
    subgraph ONE["태스크아이템마다 (선행 순서대로)"]
        direction TB
        X{"어떤 변경?"}
        X -->|기존 파일 수정| E1["copyFileWithReplace(원본→dev-resources)<br/>→ editFileTexts(변경 전→변경 후)<br/>파일 하나는 한 번에"]
        X -->|"새 파일 + 참고 파일"| E2["copyFileWithReplace(참고, 새 경로, 이름 바꿈 표)<br/>→ 빼는 것/더하는 것 editFileTexts"]
        X -->|"새 파일, 참고 없음"| E3["writeFile 전체"]
        X -->|파일 삭제| E4["_delete-files.txt에 appendFile"]
        X -->|DDL·데이터만| E5["03-3에 SQL 있으면 '완료'<br/>(DB 반영은 사람)"]
    end
    ONE --> C["compileJava<br/>실패하면 고쳐서 최대 3번"]
    C --> S["checkSources<br/>XML·JSP·JS 형식, 최대 2번"]
    S --> R["03-2.taskitems.md에<br/>완료/보류 기록"]
```

- **설계서와 다르게 만들 이유가 생기면 바꾸지 말고 '보류'로 둔다.** 임의로 바꾼 것은 아무도 검토하지 않은 채 반영되기 때문이다.
- 설계서에 글자 그대로 없는 클래스·메서드·import를 쓰게 되면 선언을 찾아 확인한다. 못 찾으면 지어내지 말고 '보류'.
- **[재개발]일 때**: `dev-resources`의 지난 결과를 고친다. 사람의 지시가 설계서보다 앞선다. 고친 것은 `03-1.design.md`에도 같은 before/after로 옮기고 `## 수정 이력`에 `재개발: …` 한 줄을 남긴다(`designSynced: true`). 지시 항목마다 원인(파일:줄)과 고친 곳을 `reportedFixes`에 적는다. 사람이 증상을 알렸다면 코드에 기능이 있어도 "이미 구현돼 있다"로 끝내지 않는다. 원인을 확인하지 못한 수정은 `unresolved`에 사람이 확인할 방법과 함께 답하고(개발 승인 화면에 보인다), 이력 줄에 "(원인은 추정, 확인 안 됨)"을 붙인다(2.12.0). 나중에 설계를 다시 승인해 폴더를 비워도 고친 것이 사라지지 않는다.

#### step66 · `28-개발이 바꾼 파일 확인`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL + routes — `fileChanges` (`basePath: …/dev-resources`, `previous: ${state.devBefore.snapshot:}`). 결과의 `route`로 바로 갈린다(3.9.0 전에는 step67 `routeValue`가 따로 있었다) |
| 남기는 값 | `devChanges` (`route`: `first` / `changed` / `unchanged`) |
| 다음 | `first`·`changed` → step54 / `unchanged` → step68 / 실패 → step54 |

`dev-resources`의 파일만 견준다. 설계서와 태스크아이템 목록에 남긴 기록은 세지 않는다. 설계 승인 뒤의 새 개발은 파일이 모두 새로 생기므로 걸리지 않는다.

#### step68 · `30-수정 없는 개발 다시 시키기`

| 항목 | 내용 |
|---|---|
| 종류 | AGENT — `sm-developer-agent` |
| 받는 값 | step17과 같음(`recent_changes` 제외) + `check_result`: "바로 앞의 개발은 파일을 하나도 바꾸지 않고 끝났다. '완료' 표시와 수정 이력은 근거로 삼지 않는다. 지시 항목마다 증상이 나는 경로를 코드에서 다시 따라가 원인(파일:줄)을 찾아 고친다. 원인이 코드 밖이면 바꾸지 말고 `reportedFixes`에 근거를 적는다" |
| 남기는 값 | `develop` |
| 횟수 한도 | `limit: {max: 1, scope: ${decisions:}, over: step69}` |
| 다음 | step66 (다시 비교) / 실패·한도 초과 → step69 |

#### step69 · `31-코드 수정 없음 승인`

| 항목 | 내용 |
|---|---|
| 종류 | APPROVAL — `DEVELOPER` |
| 남기는 값 | `noChangeApproval` |

| 선택지 | 가는 곳 | 언제 |
|---|---|---|
| 재개발 | step20 → step65 → … → step17 | 증상이나 확인한 사실을 의견에 적어 다시 개발시킬 때 |
| 그대로 검증 | step54 | 고칠 것이 없다고 보고 지금 결과를 검증할 때 |
| 실패 | FAIL | |

#### step54 · `32-손대지 못한 보류가 없는지`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL + routes — `containsValue` (`value: ${state.develop.unfinished:0}`, `expected: "0"`) |
| 다음 | `"true"`(손대지 못한 보류 0건) → step18 / `"false"` → step57 / 실패 → step18 |

사람의 결정이나 DB 반영이 필요한 보류는 다시 불러도 할 일이 없어서 세지 않는다. 답에 `unfinished`가 없으면 0으로 본다.

#### step57 · `57-보류 이어서 개발`

| 항목 | 내용 |
|---|---|
| 종류 | AGENT — `sm-developer-agent` |
| 받는 값 | step17과 같음(`recent_changes` 제외) + `check_result`: "지난 개발이 손대지 못하고 '보류'로 남긴 태스크아이템이 있다. 그것을 이어서 구현한다. 사람의 결정이나 DB 반영이 필요해 보류한 것은 그대로 둔다" + `${state.develop.pendingReasons:}` |
| 남기는 값 | `develop` |
| 횟수 한도 | `limit: {max: 1, scope: ${decisions:}, over: step18}` — 사람의 결정 하나마다 한 번. 넘으면 실행하지 않고 컴파일 확인으로 간다(2.11.0 전에는 step55 `countUp`) |
| 다음 | step18 / 실패 → step18 / 한도 초과 → step18 |

Tool 한도에 걸려 일을 다 못 끝낸 경우를 사람에게 가기 전에 한 번 더 이어 준다. 지난 보류 이유는 **이 경로에서만** `check_result`로 넘긴다. step17로 다시 부르면 다음 설계 승인 때 묵은 지적이 따라가기 때문이다.

---

### 구간 G. 컴파일과 형식 확인 — step18, step53, step58

개발·재개발·자동 수정이 끝나면 **step18로 모인다.** 여기서 기계가 잡을 수 있는 것을 먼저 잡는다.

```mermaid
flowchart TD
    FROM1(["step54 · step57<br/>(개발)"]) --> step18
    FROM3(["step34<br/>(자동 수정)"]) --> step18
    step18["step18 · 33<br/>컴파일 확인<br/>checkBuild(Java → JSP → 화면 빌드)"]:::tool
    step18 -->|"통과<br/>buildResult"| step53[["step53 · 34<br/>checkSources<br/>XML·JSP·JS"]]:::route
    step18 -.->|"실패<br/>compileError"| step19{{"→ step19<br/>개발 승인"}}:::appr
    step53 -->|ok| step28(["→ step28 구간 H"])
    step53 -->|problem| step58("step58 · 54<br/>형식 오류 고치기<br/>sm-developer-agent<br/>limit 결정마다 1번"):::agent
    step58 -.->|한도 초과| step28
    step58 --> step18
    step58 -.->|실패| step28

    classDef tool fill:#eef2f7,stroke:#5b6b82,color:#1f2937
    classDef route fill:#e0f2fe,stroke:#0369a1,color:#0c4a6e
    classDef agent fill:#dcfce7,stroke:#15803d,color:#14532d
    classDef appr fill:#fee2e2,stroke:#b91c1c,color:#7f1d1d
```

#### step18 · `33-컴파일 확인`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `checkBuild`(범용, 3.9.0). `compileJava` → `compileJsp` → `buildFrontend`를 차례로 부르고, 앞의 확인이 실패하면 거기서 멈춘다 |
| 받는 값 | `sourceRoot: ${state.projectRevision.sourceRoot}`, `overlayDir: …/dev-resources`, `outputDir: …/compile-check`, `deleteList: …/dev-resources/_delete-files.txt` |
| 남기는 값 | `buildResult` (`{success, message, java, jsp, front}`. 하지 않은 확인은 빈 글자) / 실패하면 처음 실패한 확인의 메시지가 `compileError`, 통과하면 `compileError`는 빈 값 |
| 다음 | step53 / 실패 → **step19 (개발 승인)** |

3.8.0까지는 세 확인이 step 셋(step18 Java, step96 JSP, step118 화면 빌드)이었다. JSP는 Java 컴파일이 보지 않아서, 화면 빌드는 React·Vue처럼 화면을 따로 빌드하는 프로젝트를 위해 따로 본다(화면 빌드 설정이 없으면 건너뛴다).

원본 전체를 빌드하지 않는다. **원본이 만들어 둔 클래스 폴더와 의존성을 참조해** 바뀐 파일(과 그것을 쓰는 원본 파일)만 컴파일한다. 그래서 **원본을 한 번은 빌드해 두어야** 한다(없으면 그렇다고 실패로 알린다).

개발 Agent가 이미 스스로 컴파일해 고쳤지만(최대 3번), Workflow가 한 번 더 확인한다. 실패해도 사람에게 가서 오류를 보여 주고, 그 오류는 다음 재개발(`compile_error`)과 설계 수정(`reference`)에 전달된다.

#### step53 · `34-개발 결과 형식 확인`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL + routes — `checkSources` (`overlayDir: dev-resources`, `sourceDir: 리비전 소스 루트`, `ruleSkills: projects/{프로젝트ID}`) |
| 남기는 값 | `sourceCheck` (`{route, problems, warnings, checked, skipped, message}`) |
| 다음 | `ok` → step28 / `problem` → step58 / 실패 → step28 |

| 검사 대상 | 보는 것 |
|---|---|
| XML | 올바른 XML인지, MyBatis statement id 중복 |
| JSP | 스크립틀릿(`<% %>`) 짝, 선언한 taglib 접두어의 태그 짝 |
| JavaScript | `node --check` 구문 검사 (JSP 코드가 섞이지 않은 `<script>`만) |
| JSP·HTML·JS의 링크 | `href="javascript:…"` 주소에서 `event`를 쓰는 코드. 그때는 `event`가 없어 클릭 처리가 실패한다(함수가 `event`를 쓰지 않아도 걸린다) |
| 화면 관례(sm-workflow 2.28.0) | 프로젝트 Skill 폴더(`skills/projects/{프로젝트ID}/*/screen-check.yml`)에 규칙이 있을 때만. CSS에 없는 클래스, 외부 주소의 자원, `style` 속성, 프로젝트가 정한 금지 패턴. 원본에 있던 줄은 보지 않는다 |

**틀렸다고 확신할 수 있는 것만** problem으로 낸다. 화면 관례는 규칙 파일이 정한 수준대로 `error`면 problem, `warn`이면 `warnings`에 남기고 흐름은 막지 않는다. 확인할 수 없는 것은 `skipped`에 적는다. Java는 `compileJava`가 보므로 여기서 보지 않는다.

#### step58 · `54-형식 오류 고치기`

| 항목 | 내용 |
|---|---|
| 종류 | AGENT — `sm-developer-agent` |
| 받는 값 | step17과 같음(`recent_changes` 제외) + `check_result: ${state.sourceCheck.message}` |
| 남기는 값 | `develop` |
| 횟수 한도 | `limit: {max: 1, scope: ${decisions:}, over: step28}` — 사람의 결정 하나마다 한 번. 넘으면 실행하지 않고 다음(step28)으로 간다(2.11.0 전에는 step56 `countUp`) |
| 다음 | step18 (다시 컴파일) / 실패 → step28 / 한도 초과 → step28 |

---

### 구간 H. 검증 수준 고르기 — step28, step60, step61, step43, step64

모든 변경에 서버를 띄우고 화면을 누를 필요는 없다. 설계 승인(step13)이나 개발 승인(step19)에서 사람이 고른 검증 수준을 **그 결정 뒤 첫 검증에만** 적용한다. 자동 수정을 거쳐 다시 올 때는 서버 검증이다.

```mermaid
flowchart TD
    IN(["step53 ok /<br/>step58 한도 초과"]) --> step28[["step28 · 35<br/>빌드된 리비전이 있나?"]]:::route
    step28 -.->|"없음<br/>projectRevision.message"| step19{{"→ step19<br/>개발 승인"}}:::appr
    step28 -->|있음| step60[["step60 · 36<br/>DDL·초기 데이터 확인"]]:::route
    step60 -->|missing| step61{{"step61 · 53<br/>DDL 반영 승인"}}:::appr
    step61 -->|DDL 반영함| step60
    step61 -->|테스트 없이 진행| step19
    step60 -->|"none · ok"| step43[["step43 · 37<br/>검증 수준 고르기<br/>routeValue(developApproval.decision)<br/>limit 결정마다 1번"]]:::route
    step43 -.->|"한도 초과<br/>(자동 수정 뒤)"| FULL(["→ step41<br/>서버 검증"])
    step43 -->|"재개발(서버 검증)"| FULL
    step43 -->|"재개발(기본 검증)"| REV(["→ step73<br/>변경 검토"])
    step43 -->|"개발 승인 전 · 문서 수정 뒤"| step64[["step64 · 52<br/>설계 승인에서 고른 수준<br/>routeValue(designApproval.decision)"]]:::route
    step64 -->|"서버 검증"| FULL
    step64 -->|"기본 검증"| step19

    classDef tool fill:#eef2f7,stroke:#5b6b82,color:#1f2937
    classDef route fill:#e0f2fe,stroke:#0369a1,color:#0c4a6e
    classDef appr fill:#fee2e2,stroke:#b91c1c,color:#7f1d1d
```

| 마지막으로 고른 것 | 결정 뒤 첫 검증 | 자동 수정 뒤 다시 검증 |
|---|---|---|
| 설계 승인: 승인(개발진행, 서버 검증)<br/>개발 승인: 재개발(서버 검증) | 서버 검증 (구간 I 전체) | 서버 검증 |
| 설계 승인: 승인(개발진행, 기본 검증) | 서버 안 띄움 → 개발 승인 | (서버를 띄우지 않아 자동 수정이 없음) |
| 개발 승인: 재개발(기본 검증) | 서버 안 띄움 → 변경 검토(구간 H-2) → 개발 승인 | (같음) |

#### step28 · `35-테스트할 리비전이 있는지`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL+routes — `containsValue` (`${state.projectRevision.route:}`가 `ok`인지) |
| 다음 | `"true"` → step60 / `"false"` → step19 / 실패 → step19 |

테스트 서버는 프로젝트의 리비전([Build] 결과)으로 띄운다. 빌드한 리비전이 없으면 자동 검증을 할 수 없으니 **이유(`projectRevision.message`)를 남기고 사람에게** 간다. 검증하지 못한 것을 통과로 치지 않는다.

#### step60 · `36-DDL 반영 확인`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL+routes — `checkDdlApplied` (TOOL step 전용) |
| 받는 값 | `projectId`, `ddlFile: …/03-3.ddl(데이터베이스).md` |
| 남기는 값 | `ddlCheck` (`{route, missing, checked, missingRows, checkedRows, message}`) |
| 다음 | `none`·`ok` → step43 / `missing` → step61 / 실패 → step43 |

테스트 서버는 DDL을 실행하지 않는다. DDL 문서의 CREATE TABLE·ALTER TABLE ADD 대상이 개발 DB에 있는지 JDBC 메타데이터로 본다.
INSERT(초기 데이터)도 행마다 기본키로 찾아 본다(기본키를 모르면 리터럴 값이 있는 컬럼 전부, 값을 알 수 없으면 테이블에 행이 있는지만). 테이블은 있는데 데이터가 없으면 화면 목록이 비어 검증이 아무것도 볼 수 없기 때문이다(실행 0fb4c669: 회의실 0건인데 "모두 있습니다"로 통과).

#### step61 · `53-DDL 반영 승인`

| 항목 | 내용 |
|---|---|
| 종류 | APPROVAL — `DEVELOPER` |
| 남기는 값 | `ddlApproval` |
| 선택지 | **DDL 반영함** → step60(다시 확인) / **테스트 없이 진행** → step19 / 중지 → FAIL |

사람이 DDL 문서를 보고 개발 DB에 반영한 뒤 승인한다. 반영하면 다음 회차부터는 step60이 `ok`라 묻지 않는다.

#### step43 · `37-검증 수준 고르기(생략은 결정 뒤 첫 검증에만)`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL + routes — `routeValue` (`value: ${state.developApproval.decision:}`, `empty: 설계 승인`) |
| 횟수 한도 | `limit: {max: 1, scope: ${decisions:}, over: step41}` |
| 다음 | `재개발(서버 검증)` → step41 / `재개발(기본 검증)` → step73 / `설계 승인`·`설계 수정`·`영향도 수정`·`요구사항 수정` → step64 / 실패(모르는 값) → step41 / 한도 초과 → step41 |

`routeValue`는 값을 글자 그대로 돌려주고, step의 `routes`가 그 글자로 갈 곳을 고른다. 개발 승인을 아직 거치지 않았으면 값이 비어 `empty`에 적은 `설계 승인`이 된다.
"결정 뒤 첫 검증에만"은 엔진의 횟수 한도가 센다. scope가 결정 기록이라 사람이 새로 결정하면 다시 센다. 결정 없이 다시 온 경우(자동 수정 뒤)는 실행하지 않고 서버 검증(step41)으로 간다.

| 개발 승인의 선택 | 다시 개발한 뒤 첫 확인 |
|---|---|
| 재개발(서버 검증) | step41 서버 검증(검증 Agent) |
| 재개발(기본 검증) | 서버에 반영하지 않고 변경 검토(step73~77) 뒤 개발 승인. 결과를 받아 내 환경에서 확인한다(step19의 개발 결과 받기) |

routes의 순서는 정상 흐름(서버 검증)을 먼저 적었다. 디자이너가 이름 앞 번호를 매길 때 첫 route를 먼저 따라가기 때문이다.

#### step64 · `52-설계 승인에서 고른 검증 수준`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL + routes — `routeValue` (`value: ${state.designApproval.decision:}`) |
| 다음 | `승인(개발진행, 서버 검증)` → step41 / `승인(개발진행, 기본 검증)` → step19 / 실패(모르는 값) → step41 |

문서를 고치고 설계를 다시 승인한 경우도 여기서 새로 고른 수준을 따른다.

---

### 구간 H-2. 재개발(기본 검증)의 변경 검토 — step73~step77

서버를 띄우지 않으면 "알려 준 문제가 고쳐졌는가"를 볼 방법이 컴파일과 형식 검사뿐이었다. 엉뚱한 곳을 고쳐도 파일이 바뀌었으면 통과했다. 그래서 재개발(기본 검증)에서만 바뀐 코드를 한 번 검토한다(2.23.0). 설계 승인의 [승인(개발진행, 기본 검증)]은 검토하지 않는다.

```mermaid
flowchart TD
    IN(["step43<br/>재개발(기본 검증)"]) --> step73[["step73 · 47<br/>이번에 바뀐 줄"]]:::route
    step73 -->|changed| step74("step74 · 48<br/>sm-change-reviewer-agent"):::agent
    step73 -.->|"바뀐 것 없음 · 실패"| step19{{"→ step19<br/>개발 승인"}}:::appr
    step74 --> step75[["step75 · 49<br/>notFixed가 0인가"]]:::route
    step74 -.->|실패| step19
    step75 -->|"true"| step19
    step75 -->|"false"| step76("step76 · 50<br/>sm-developer-agent<br/>한 번만 보완"):::agent
    step76 --> step77["step77 · 51<br/>compileJava"]:::tool
    step77 --> step19

    classDef tool fill:#eef2f7,stroke:#5b6b82,color:#1f2937
    classDef route fill:#e0f2fe,stroke:#0369a1,color:#0c4a6e
    classDef agent fill:#dcfce7,stroke:#15803d,color:#14532d
    classDef appr fill:#fee2e2,stroke:#b91c1c,color:#7f1d1d
```

| id | 부르는 것 | 받는 값 → 남기는 값 | 다음 / 실패 |
|---|---|---|---|
| step73 | `fileChanges` | `devBefore.snapshot`과 step70의 사본 → `reviewChanges` (`changed`, `diff`) | `changed` step74, `first`·`unchanged` step19 / step19 |
| step74 | `sm-change-reviewer-agent` (1.0.0, `reasoning: medium`, Tool 한도 15) | `instruction: ${state.developApproval.comment:}`, `changed`, `diff`, `source_dir` → `changeReview` (`{report, howToCheck, notFixed}`) | step75 / step19 |
| step75 | `containsValue` | `changeReview.notFixed`가 `0`인가 | `"true"` step19, `"false"` step76 / step19 |
| step76 | `sm-developer-agent` | 사람의 의견, `check_result`(검토 의견), 이번에 바뀐 줄 → `reviewFix` | step77 / step77 |
| step77 | `checkBuild` | `buildResult`, `compileError` | step19 / step19 |

- 검토 Agent는 읽기 Tool 셋(`readFileLines`, `searchInFiles`, `isFileExist`)만 쓴다. 개발 Agent의 설명(`reportedFixes`, 설계서 수정 이력)은 **일부러 주지 않는다.** 틀린 설명을 받으면 그대로 믿기 쉽다.
- 판정은 해결로 보임 / 근거 부족 / 안 고쳐짐이다. 실행해 본 것이 아니므로 PASS·FAIL이 아니라 검토 의견이다. 근거를 짚을 수 없으면 '근거 부족'으로 낸다.
- 보완은 한 번이고 다시 검토하지 않는다. 승인 화면의 검토 의견은 **보완 전** 결과에 대한 것이라 `검토 뒤 보완한 것`과 함께 읽는다.
- 보완 뒤에는 step43을 다시 지나지 않는다. 지나면 이 결정의 한도(1번)를 이미 써서 서버 검증(step41)으로 넘어간다. 그래서 컴파일 step(step77)을 따로 뒀다.
- 컴파일(step18)에 실패하면 예전처럼 검토 없이 개발 승인으로 간다. DDL 반영 확인(step60·61)에서 '테스트 없이 진행'을 골라도 검토하지 않는다.

---

### 구간 I. 자동 동작 검증과 자동 수정 — step41, step40, step29~step30, step32, step34~step36

사람에게 개발 승인을 묻기 전에 **테스트 서버**에서 실제로 돌려 보고, 안 되면 사람 없이 고친다.

```mermaid
flowchart TD
    IN(["step43 · step64 서버 검증 /<br/>step43 한도 초과"]) --> step41["step41 · 38<br/>설계서·목록 다시 읽기<br/>readFiles"]:::tool
    step41 -->|"state.docs<br/>(자동 수정이 고친 최신)"| step40["step40 · 39<br/>fileChanges<br/>지난 검증 뒤 바뀐 파일·줄"]:::tool
    step40 -->|state.workChanges| step29["step29 · 40<br/>테스트 서버 기동<br/>startTestServer"]:::tool
    step29 -->|"뜸 (서버를 넘겨줌)"| step35("step35 · 41<br/>동작 검증<br/>sm-verifier-agent"):::agent
    step29 -.->|"안 뜸<br/>serverError"| step30[["step30 · 44<br/>cause == code?"]]:::route
    step30 -->|"false (environment)"| step19{{"→ step19<br/>개발 승인"}}:::appr
    step30 -->|"true (code)"| step32
    step35 -->|state.verification| step62["step62 · 42<br/>검증 결과 누적<br/>mergeByKey"]:::tool
    step62 -->|state.verificationAll| step36[["step36 · 43<br/>FAIL 있나?"]]:::route
    step35 -.->|"끝내지 못함<br/>verificationError"| step19
    step36 -->|"false (PASS·BLOCKED만)"| step19
    step36 -->|true| step32["step32 · 45<br/>설계서·목록 다시 읽기<br/>limit 결정마다 2번"]:::tool
    step32 -.->|한도 초과| step19
    step32 --> step34("step34 · 46<br/>자동 수정<br/>sm-auto-fix-agent"):::agent
    step34 -->|"고침"| step18(["→ step18 컴파일부터 다시"])
    step34 -.->|실패| step19

    classDef tool fill:#eef2f7,stroke:#5b6b82,color:#1f2937
    classDef route fill:#e0f2fe,stroke:#0369a1,color:#0c4a6e
    classDef agent fill:#dcfce7,stroke:#15803d,color:#14532d
    classDef appr fill:#fee2e2,stroke:#b91c1c,color:#7f1d1d
```

> **고리 한 바퀴** = step18 컴파일 → step53 형식 → step28 → step60 → step43(한도 초과) → step41 → step40 → step29 기동 → step35 검증 → step62 누적 → step36 → step32 → step34 자동 수정 → step18 …
> step32의 `limit`이 **사람의 결정 하나마다 최대 2번**으로 묶는다(2.11.0 전에는 step31 `countUp`). 사람이 개발 승인에서 [재개발] 등을 고르면 결정 기록이 바뀌어 다시 2번이 생긴다.

#### 테스트 서버가 하는 일 (`startTestServer`)

```mermaid
flowchart LR
    subgraph SRC["읽기만"]
        O1["리비전<br/>([Build] 결과)"]
        O2["고객사 개발 DB"]
    end
    subgraph RUN["실행 층 (실행마다)"]
        C1["dev-resources + 바꾼 설정<br/>(JDBC URL → 테스트 드라이버,<br/>원본 경로 → data)"]
        C3["Tomcat: 실행 층을 먼저,<br/>리비전을 나중에 겹쳐 기동"]
        C1 --> C3
    end
    O1 --> C3
    C3 -->|"테스트 드라이버<br/>커밋하지 않는 연결"| O2
    C3 --> R["결과: 접속주소, 테스트 DB 별칭(test-…),<br/>테스트계정, 원래 환경과 다른 점,<br/>실패면 cause: code | environment"]
```

- 앱의 DB 연결은 테스트 드라이버를 거친다. 커밋하지 않으므로 다른 연결에는 보이지 않고, 실행이 승인 대기에 들어가거나 끝나면 원복한다. 테스트 중 DDL은 실행하지 않는다. 그 밖의 외부 접속은 끊는다(`SandboxGuard`).
- 서버는 실행마다 하나라 step29가 띄운 서버를 step35·step34가 그대로 받는다. 다시 부르면 바뀐 파일만 반영한다(JSP 즉시, Java·설정은 context reload).
- 띄울 수 없으면(EJB·벤더 전용 기능, Tomcat·JDK 없음, DB URL을 찾지 못함) `cause: environment`로 실패한다. 자세한 것은 [`dstone-ai-engine.md` 11.2절](dstone-ai-engine.md).

#### step41 · `38-검증 전 설계서와 태스크아이템 목록 다시 읽기`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `readFiles` (`03-1.design.md`는 `required`, `03-2.taskitems.md`는 없어도 됨. 설계서 10만 자·목록 6만 자) |
| 남기는 값 | `docs` |
| 다음 | step40 / 실패 → step19 |

자동 수정은 설계서도 고친다. 검증 Agent가 **고치기 전 설계서**를 받지 않게 다시 읽는다(2.6.0).

#### step40 · `39-검증 전 바뀐 파일 확인(서버 기동 전)`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `fileChanges` |
| 받는 값 | `basePath: 작업 폴더`, `previous: ${state.workChanges.snapshot:}`, `excludeDirs: compile-check`, `copyDir: ${input}/.work-copy/${state.now}` |
| 남기는 값 | `workChanges` (`{first, changed, snapshot, summary, diff}`) |
| 다음 | step29 / 실패해도 step29 |

작업 폴더의 파일마다 해시를 떠 두고 지난번과 비교한다. 검증 Agent가 **바뀐 것과 지난번에 안 된 것만 깊게** 보게 하려는 것이다(회차마다 6~7분 들던 것을 줄이려고, 2.5.0).
작업 폴더 밖 `copyDir`에 지난 내용의 사본을 두고 바뀐 줄을 `diff`로 만든다(2.10.0). 자동 수정(step34)과 개발(step17)이 `recent_changes`로 받아, 지난 수정이 무엇을 바꿨는지 설계서 수정 이력(Agent의 설명)이 아니라 사실로 본다. 사본을 작업 폴더 밖에 두는 것은 Agent가 작업 폴더를 뒤지다 옛 코드를 읽지 않게 하려는 것이다.

#### step29 · `40-테스트 서버 기동 확인`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `startTestServer` |
| 남기는 값 | `serverCheck` / 실패하면 `serverError` |
| 다음 | step35 / 실패 → step30 |

리비전에 개발 결과를 얹어 테스트 서버를 띄운다(첫 기동 testApp 기준 약 12초). 이미 떠 있으면 바뀐 것만 반영한다.

#### step30 · `44-기동 실패가 개발 결과 탓인지`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL + routes — `containsValue` (`value: ${state.serverCheck.cause:}`, `expected: code`) |
| 다음 | `"true"` → step32 (자동 수정) / `"false"` → step19 / 실패 → step19 |

| `cause` | 뜻 | 가는 곳 |
|---|---|---|
| `code` | 개발 결과 때문에 빌드·기동 실패 (컴파일 오류, 잘못된 DDL, 빈 설정 등) | 자동 수정 |
| `environment` | EJB·벤더 전용 기능, Tomcat·JDK 없음, DB URL을 찾지 못함 등 | 사람에게 (이유는 `serverError`) |

#### step35 · `41-동작 검증`

| 항목 | 내용 |
|---|---|
| 종류 | AGENT — `sm-verifier-agent` (3.3.0), `reasoning: medium`, Tool 한도 120 |
| 받는 값 | `base_dir`, `source_dir`, `project_id`, `revision`, `requirement`(완료 기준), `design`(확인 방법), `history`, `reported: ${state.developApproval.comment:}`, `previous: ${state.verificationAll:}`, `changes: ${state.workChanges.summary:}` |
| 남기는 값 | `verification` (`scenarios[]`: `{id, task, result, steps, evidence}`, BLOCKED면 `blockedReason`·`remedy`도 내고 `evidence`는 비울 수 있다. 이번에 확인한 기준만. 환경 문제로 확인이 거의 막히면 `environmentProblem`) / 실패하면 `verificationError` |
| 다음 | step62 / 실패 → step19 |
| 중단됐을 때 | `execution.salvage: true`. 같은 호출 되풀이로 중단되거나 마지막 답이 JSON이 아니면, Tool 없이 한 번 더 불러 그때까지의 Tool 기록으로 답을 만든다. 못 본 기준은 BLOCKED로 남는다 |
| 쓸 수 있는 Tool | `startTestServer`, 파일 읽기·검색(`readFileTail` 포함), DB 조회 3종, `browser_*` 13종 (Playwright MCP). `stopTestServer`는 주지 않는다(서버는 엔진이 내림) |
| 꼭 해야 하는 것 | `startTestServer`를 부르고, 화면을 실제로 열어야 한다(`requiredTools`). 서버를 띄우기 전에는 DB 조회와 브라우저가 막힌다(`toolPrerequisites`) |
| Skill | preload `test-environment`, `browser-testing` / allowed `projects/${input.project_id}/**` |

`reported`(사람이 개발 승인에서 마지막으로 알린 증상)가 있으면 scenarios 맨 앞에 알린 것 한 건마다 "사람이 알린 오류: …" 기준(id `알린 오류-1`, `알린 오류-2` …)을 두고 가장 먼저 재현한다. 다른 기준이 PASS라는 것만으로 이 줄을 PASS로 내지 않는다. 목록·조회 기준은 화면에 행이 보여야 PASS이고, 비었으면 테스트 DB와 견줘 DB에도 없으면 BLOCKED(데이터 없음), DB에는 있는데 화면에 없으면 FAIL이다(2.2.0, 실행 0fb4c669).

화면이 있는 기준은 **사용자가 화면에서 본 것**(안내 글, 목록, 입력 값)으로 판정한다. 응답 본문, 로그, 소스는 원인을 찾는 근거일 뿐이다. 화면에 들어가는 순서는 Skill `browser-testing`과 프로젝트의 항상 읽는 Skill, 테스트 서버 결과의 화면 들어가는 법(프로젝트 설정 `TEST_ENTRY_GUIDE`)을 따른다. 안쪽 화면의 주소를 바로 열지 않는다.

완료 기준을 하나씩, 설계서의 'TASK별 확인 방법' 순서대로 **사람처럼 누른다.** 데이터를 바꾸는 기능은 화면 반응 · 다시 조회한 화면 · 테스트 DB의 행 세 가지를 본다. 자동 수정을 거쳐 다시 검증할 때는 서버를 내리지 않으므로 앞 회차의 테스트 데이터가 남아 있다(승인 대기에 들어가거나 실행이 끝날 때 원복).

| 판정 | 뜻 | 뒤에 일어나는 일 |
|---|---|---|
| **PASS** | 기대한 결과를 **직접 봤다** | (일부라도 못 해 봤으면 PASS가 아니라 BLOCKED) |
| **FAIL** | 해 봤고 기대와 다르다. 코드를 고치면 된다 | 자동 수정을 부른다 |
| **BLOCKED** | 못 해 봤거나, 시험 환경 차이로 설명된다(계정·권한 없음, 막힌 외부 접속, 웹앱 밖 폴더 404 등). 막은 것(`blockedReason`)과 푸는 방법(`remedy`)을 따로 적는다 | 고치지 않고 사람에게 |

다시 검증할 때(`previous`가 있을 때)는 Tool 한도 안에서 중요한 것부터 끝내도록 순서가 정해져 있다.

| 순서 | 기준 | 하는 일 |
|---|---|---|
| 1 | 사람이 알린 오류(`reported`, `previous`가 없어도) | 처음부터 확인 |
| 2 | 대상 파일이 `changes`에 듦(여러 기준이 함께 쓰는 파일이면 그것을 쓰는 기준 모두). 요구사항 문서가 바뀌었거나 `changes`를 모르면 모든 기준 | 처음부터 확인 |
| 3 | 지난번 FAIL·BLOCKED, `previous`에 없거나 기준 글이 바뀜 | 처음부터 확인 |
| — | 나머지(지난번 PASS이고 바뀐 파일과 무관) | **열지 않고 답에도 넣지 않는다**(지난 결과가 그대로 남는다) |

답에는 이번에 확인한 기준만 적고, 여러 기준을 한 항목으로 묶지 않는다. 설계서는 수정 이력 때문에 늘 바뀌므로, 설계서가 바뀐 것만으로 2번에 넣지 않는다.

#### step62 · `42-검증 결과 누적`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `mergeByKey` (`previous: ${state.verificationAll:}`, `current: ${state.verification.scenarios}`, `key: id`, `mark: carried`) |
| 남기는 값 | `verificationAll` (기준마다 마지막 판정. `carried: true`면 이번 회차에 다시 보지 않아 지난 결과를 남긴 것) |
| 다음 | step36 / 실패 → step19 |

같은 `id`(빈칸은 빼고 비교)는 이번 결과로 바뀌고, 이번에 답하지 않은 기준은 남고, 새 기준은 뒤에 붙는다. 회차마다 덮어쓰면, 한 번 짧게 답했을 때 지난 PASS가 사라져 다음 회차가 전부 다시 확인한다(2.14.0).
남은 FAIL도 FAIL로 세므로 자동 수정으로 간다. 자동 수정 Agent는 `carried`인 FAIL이 지금 코드에도 남아 있는지부터 확인한다.

#### step36 · `43-실패한 완료 기준이 있는지`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL + routes — `containsValue` (`value: ${state.verificationAll}`, `field: result`, `expected: FAIL`) |
| 다음 | `"true"` → step32 / `"false"` → step19 / 실패 → step19 |

#### step32 · `45-자동 수정 전 설계서와 태스크아이템 목록 다시 읽기`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `readFiles` (둘 다 `required`, 설계서 10만 자·목록 6만 자) |
| 남기는 값 | `docs` |
| 횟수 한도 | `limit: {max: 2, scope: ${decisions:}, over: step19}` — 사람의 결정 하나마다 자동 수정 최대 2번. 사람이 새로 결정하면 다시 2번 |
| 다음 | step34 / 실패 → step19 / 한도 초과 → step19 |

자동 수정 고리의 입구라 횟수 한도를 여기에 둔다(2.11.0 전에는 step31 `countUp`과 step32·33 `readFile` 둘).

#### step34 · `46-자동 수정`

| 항목 | 내용 |
|---|---|
| 종류 | AGENT — `sm-auto-fix-agent` (2.9.0), `reasoning: high`, Tool 한도 120 |
| 받는 값 | `base_dir`, `source_dir`, `project_id`, `revision`, `request`, `design`, `taskitems`, `boot_error: ${state.serverError:}`, `verification: ${state.verificationAll}`, `history`, `recent_changes: ${state.workChanges.diff:}` |
| 남기는 값 | `autoFix` (`{causes, changes, unresolved}`) |
| 다음 | step18 / 실패 → step19 |
| 꼭 해야 하는 것 | `03-1.design.md`에 기록(`requiredWrites`) |
| Skill | preload `troubleshooting`, `test-environment`, `browser-testing` / allowed `projects/${input.project_id}/**` |

- `boot_error`가 있으면 그것부터, 없으면 누적 검증 결과(`verificationAll`)의 FAIL을 고친다. **BLOCKED는 고치지 않는다.** FAIL도 환경 차이로 보이면 고치지 않고 `unresolved`에 남긴다.
- 원인은 Skill `troubleshooting`대로 **관측한 근거에서** 출발해 원본의 동작하는 기능과 비교한다.
- 실행해서 드러난 실패를 고쳤으면 실패한 값을 확인하고, 같은 파일의 같은 원인도 함께 고친 뒤, **실패한 그 데이터로 다시 해 본다.** 다시 못 해 봤으면 `unresolved`에 남긴다(2.16.0).
- DB 구조가 원인이면 `03-3.ddl(데이터베이스).md`의 sql 코드 블록을 고친다.
- 고친 것은 설계서에도 옮기고 `## 수정 이력`에 `- 자동 수정: (실패) → (원인) → (고친 것)`을 남긴다.
- 사람 없이 돌기 때문에 원본에 반영하는 Tool(`runShellScript` 등)은 **주지 않는다.** DB 구조가 원인이면 DDL 문서만 고치고 사람에게 반영을 남긴다(테스트 서버는 DDL을 실행하지 않음).

---

### 구간 J. 개발 승인과 그 뒤 — step19~step20

모든 길이 결국 여기로 모인다. 사람이 결과를 보고 끝낼지, 무엇을 다시 할지 고른다.

```mermaid
flowchart TD
    IN1(["컴파일 실패 step18"]) -.-> step19
    IN2(["검증 끝 step36 · 기본 검증 step64 · 변경 검토 step73~77 ·<br/>환경 탓 step30 · 횟수 다 씀 step32 ·<br/>리비전 없음 step28 · DDL 없이 진행 step61"]) --> step19
    step19{{"step19 · 55<br/>개발완료 승인 (개발자)"}}:::appr
    step19 -->|"승인(완료)"| END((END)):::fin
    step19 -->|실패| FAIL((FAIL)):::bad
    step19 -->|"재개발(서버 검증 · 기본 검증)"| step20["step20 · 56<br/>설계서·목록 다시 읽기<br/>readFiles"]:::tool
    step20 --> step65(["→ step65 → step71·72·70 → step17 개발<br/>(dev-resources 그대로 두고 고침)"])
    step19 -->|설계 수정| S25(["→ step25"])

    classDef tool fill:#eef2f7,stroke:#5b6b82,color:#1f2937
    classDef agent fill:#dcfce7,stroke:#15803d,color:#14532d
    classDef appr fill:#fee2e2,stroke:#b91c1c,color:#7f1d1d
    classDef fin fill:#15803d,stroke:#14532d,color:#ffffff
    classDef bad fill:#7f1d1d,stroke:#450a0a,color:#ffffff
```

#### step19 · `55-개발완료 승인`

| 항목 | 내용 |
|---|---|
| 종류 | APPROVAL — `DEVELOPER` |
| 남기는 값 | `developApproval` |

승인 전에 확인할 것: 태스크 목록의 완료/보류, `compileError`, `verificationAll`(기준마다 PASS·FAIL·BLOCKED와 근거), `serverError`·`projectRevision.message`·`ddlCheck`·`verificationError`, 자동 수정의 `unresolved`.

승인 화면 맨 위에 **환경 때문에 확인하지 못함(마지막 서버 검증)** 이나 **테스트 서버 기동 실패(마지막 시도)** 가 보이면 화면에서 확인한 결과가 없거나 모자란다. 코드를 다시 개발해도 풀리지 않으니 환경을 먼저 고친다. [47-코드 수정 없음 승인]에도 같은 내용이 보인다(3.0.1).

| 선택지 | 가는 곳 | 언제 |
|---|---|---|
| **승인(완료)** | END | 결과에 만족. `dev-resources`를 사람이 원본에 반영한다(ZIP 또는 [로컬에 반영]) |
| **재개발(서버 검증)** | step20 → step65 → … → step17 | 코드를 고치고 검증 Agent에게 다시 확인시킬 때. 의견에 고칠 것을 적는다 |
| **재개발(기본 검증)** | step20 → step65 → … → step17 | 코드를 고친 뒤 컴파일·형식 확인과 변경 검토를 거쳐 내 환경에서 볼 때. 의견에 어느 화면에서 무엇을 했더니 무엇이 보였고 무엇이 보여야 하는지 적는다 |
| 설계 수정 | step25 | 설계가 틀렸을 때. 영향도·요구사항이 틀렸을 때는 이 선택지를 두지 않는다(2026-12-02: 기록상 한 번도 쓰이지 않았고 영향도·요구사항 판단은 설계자의 몫이다). 그때는 설계자가 설계 승인에서 [영향도 수정], 영향도 승인에서 [요구사항 수정]을 고르거나 [실패]로 접고 새로 시작한다 |
| 실패 | FAIL | 이 요청을 접을 때 |

승인 화면에는 다음이 함께 보인다.

| 키 | 보이는 것 |
|---|---|
| `approval.hints` | 재개발 선택지에 마우스를 올리면 나오는 설명 |
| `approval.links` | **테스트 서버(마지막으로 반영한 코드)** 주소(`serverCheck.url`). 서버는 승인 대기 30분(기본) 뒤에 내려가고 입력한 데이터는 원복된다 |
| `approval.notes` | 값이 있는 것만 결정 목록 위에 보인다: 컴파일 오류, **변경 검토 의견**과 **직접 확인할 순서**(`changeReview`), 검토 뒤 보완한 것(`reviewFix`), 재개발이 고친 것(`develop.reportedFixes`), 반영하지 않은 지시(`develop.notApplied`), 확인하지 못한 것(`develop.unresolved`) |
| `approval.deliverable` | **개발 결과 받기**: `dev-resources`(바뀐 파일), `_delete-files.txt`, 작업 폴더의 md 문서를 ZIP으로 받거나 로컬 폴더에 반영한다. 맵핑은 프로젝트ID별로 저장된다. 쓰는 법과 브라우저 조건은 [`dstone-ai-engine.md` 11.3절](dstone-ai-engine.md) |

> **PASS도 LLM의 판정이다.** 그래서 마지막 승인은 사람이 한다. 화면으로만 테스트하므로 API를 바로 부르는 경로의 결함은 놓칠 수 있다.

#### step20 · `56-재개발 전 설계서와 태스크아이템 목록 다시 읽기`

| 항목 | 내용 |
|---|---|
| 종류 | TOOL — `readFiles` (둘 다 `required`, 설계서 10만 자·목록 6만 자) |
| 남기는 값 | `docs` |
| 다음 | **step65** / 실패 → FAIL |

지난 개발·자동 수정이 설계서와 목록을 고쳤을 수 있으니 최신을 다시 읽는다. **step16(폴더 비우기)을 거치지 않는다.** step69의 [재개발]도 여기로 온다.

## 6. 사람이 고르는 선택지 모음 (APPROVAL 6개)

```mermaid
flowchart LR
    subgraph S06["step06 리뷰 불통과"]
        a1[그대로 진행] --> t1[step07 영향도]
        a2[고객요청사항 재분석] --> t2[step03 처음부터]
        a3[요구사항분석서 수정] --> t3[step39 지적만 고침]
        a4[중지] --> t4[FAIL]
    end
    subgraph S09["step09 영향도 승인"]
        b1["승인(설계진행)"] --> u1[step10 → 설계]
        b2[영향도 수정] --> u2[step26]
        b3[영향도 재분석] --> u3[step08 처음부터]
        b4[요구사항 수정] --> u4[step27]
        b5[중지] --> u5[FAIL]
    end
```

```mermaid
flowchart LR
    subgraph S13["step13 설계 승인"]
        c1["승인(개발진행, 서버 검증)"] --> v1["step14 → 서버 검증"]
        c2["승인(개발진행, 기본 검증)"] --> v2["step14 → 기본 검증"]
        c4[설계 수정] --> v4[step25]
        c5[설계 다시 작성] --> v5[step12 처음부터]
        c6[영향도 수정] --> v6[step26]
        c7[중지] --> v7[FAIL]
    end
    subgraph S61["step61 DDL 반영 승인"]
        e1[DDL 반영함] --> x1[step60 다시 확인]
        e2[테스트 없이 진행] --> x2[step19]
        e3[중지] --> x3[FAIL]
    end
    subgraph S69["step69 코드 수정 없음 승인"]
        f1[재개발] --> y1[step20]
        f2[그대로 검증] --> y2[step54]
        f3[실패] --> y3[FAIL]
    end
    subgraph S19["step19 개발 승인"]
        d1["승인(완료)"] --> w1[END]
        d2["재개발(서버 검증 · 기본 검증)"] --> w2["step20 → 개발<br/>(기본 검증은 뒤에 변경 검토)"]
        d4[설계 수정] --> w4[step25]
        d5[영향도 수정] --> w5[step26]
        d6[요구사항 수정] --> w6[step27]
        d7[실패] --> w7[FAIL]
    end
```

### "수정"과 "다시 작성"의 차이

| | `[~ 수정]` | `[~ 재분석]` / `[~ 다시 작성]` |
|---|---|---|
| 누가 | `document-revise-agent` (범용 편집자) | 그 문서를 처음 만든 Agent |
| 하는 일 | 의견에 적은 곳만 고치고 나머지는 한 글자도 안 바꿈 | 처음부터 조사하고 다시 씀 |
| 지난 수정 | 남는다 (`## 수정 이력`도 쌓임) | **사라질 수 있다** |
| 언제 | 대부분 이것 | 방향 자체가 틀렸을 때만 |

### 앞 문서를 고치면 뒤 문서는?

```mermaid
flowchart LR
    R["요구사항 수정<br/>(step27/39)"] --> RV["리뷰 step05"] --> I{"02.impact.md<br/>있나? step07"}
    I -->|있음| IM["step38 맞춤<br/>(새로 안 씀)"] --> IA{{"영향도 승인"}}
    IA --> D{"03-1.design.md<br/>있나? step11"}
    D -->|있음| DM["step37 맞춤<br/>(수정 이력은 보존)"] --> DA{{"설계 승인"}}
```

뒤 문서를 새로 쓰면 재개발·자동 수정으로 고친 것이 사라진다. 그래서 **있으면 맞추고, 없을 때만 새로 쓴다**(2.3.0).

---

## 7. 자동으로 되풀이하는 고리와 횟수 한도

사람 승인 한 번에 20~40분이 걸린다(실행 daa7c276: 118분 중 76%가 승인 대기). 그래서 기계가 고칠 수 있는 건 사람에게 가기 전에 고치되, **무한히 돌지 않게** 고리의 첫 step에 횟수 한도(`limit`)를 둔다. 엔진이 그 step을 실행하기 전에 세고, 한도를 넘으면 실행하지 않고 `over`로 보낸다(2.11.0. 그 전에는 판정 전용 `countUp` step이 셌다).

| 고리 | 한도를 둔 노드 | 한도 | scope | 다 쓰면(`over`) |
|---|---|---|---|---|
| 설계 문서 형식 고치기 (step50 → 52 → 50) | step52 | 1 | 결정마다 | step13 설계 승인 |
| 수정 없는 개발 다시 시키기 (step66 → 68 → 66) | step68 | 1 | 결정마다 | step69 코드 수정 없음 승인 |
| 보류 이어서 개발 (step54 → 57 → 18) | step57 | 1 | 결정마다 | step18 컴파일 |
| 소스 형식 고치기 (step53 → 58 → 18) | step58 | 1 | 결정마다 | step28 검증 단계 |
| 자동 동작 검증 → 자동 수정 (step36/30 → 32 → 34 → 18) | step32 | **2** | 결정마다 | step19 개발 승인 |
| 검증 수준 고르기(생략은 결정 뒤 첫 검증에만) | step43 | 1 | 결정마다 | step41 서버 검증 |

재개발(기본 검증)의 검토와 보완(step73~77)은 되돌아가는 선이 없어 한도 없이 한 번만 돈다.

**`scope: ${decisions:}`의 뜻** — scope 값이 지난번과 다르면 처음부터 센다(`countUp`과 같은 규칙). 사람이 결정을 내릴 때마다 결정 기록이 바뀌므로, "사람의 결정 하나마다 N번"이 된다.
한도로 건너뛴 것도 실행 이력에 "횟수 한도(limit.max N번)를 다 써서 실행하지 않고 …로 갑니다" 한 줄(성공)로 남고, 다음 step은 진행 기록에 `← … · limit`으로 보인다.

```mermaid
sequenceDiagram
    participant H as 사람(설계자·개발자)
    participant L as step32 limit (max 2)
    participant F as 자동 수정 step34
    Note over L: 결정 기록 = [설계 승인]
    L->>F: 1/2 실행
    L->>F: 2/2 실행
    L-->>H: 한도 초과 → step19 개발 승인
    H->>L: [재개발(서버 검증)] 선택 → 결정 기록이 바뀜
    Note over L: 결정 기록 = [설계 승인, 재개발]
    L->>F: 1/2 실행 (다시 셈)
```

> 엔진 쪽 안전장치도 있다. `settings.maxIterations: 100`은 한 실행에서 step을 도는 총 횟수의 상한이다.

---

## 8. 실패하면 어디로 가나 (onFailure 정리)

"실패"는 Tool이 `실패:`를 돌려주거나 Agent가 계약(필수 Tool, 출력 모양)을 어긴 경우다. 횟수 한도(`limit`)로 건너뛰는 것은 실패가 아니다(7장). 네트워크 단절 같은 시스템 오류는 `settings.onError: STOP`에 따라 실행을 바로 멈춘다.

| 실패하면 | 노드 | 이유 |
|---|---|---|
| **실행 전체 실패** (`FAIL` 또는 `onFailure` 없음) | step01, 02, 04, 07, 10, 11, 20, 59 (문서 읽기·확인)<br/>step03, 08, 12, 16, 17, 25, 26, 27, 37, 38, 39, 52, 63 (문서·개발 Agent, 폴더·결과 비우기) | 앞 단계 산출물이 없으면 진행하는 것이 의미 없다. 이어서 실행(재개)으로 그 자리부터 다시 할 수 있다 |
| **설계로 건너뜀** (step11) | step46, 48, 49 | 본뜰 코드는 있으면 좋은 것. 이유만 `referenceError`에 남긴다 |
| **설계 승인으로** (step13) | step14, 50 | 문서가 없거나 상한을 넘으면 [설계 수정]으로 고친다. 형식 검사를 못 해도 사람이 본다 |
| **개발 쪽 다음 단계로** | step65 → step71, step71 → step72, step72 → step70, step70 → step17 | 비교·거르기·비우기는 덤 |
| **보완 뒤 컴파일로** (step77) | step76 | 보완하다 만 것도 컴파일은 본다 |
| **보류 확인으로** (step54) | step66, 67 | 바뀐 파일을 확인하지 못해도 진행한다 |
| **코드 수정 없음 승인으로** (step69) | step68 | 사람이 정한다 |
| **컴파일로** (step18) | step54, 57 | 보류 이어 하기는 덤 |
| **검증 단계로** (step28) | step53, 58 | 형식 검사·고치기는 덤 |
| **검증 수준 고르기로** (step43) | step60 | DDL 확인을 못 해도 검증은 한다 |
| **서버 검증으로** (step41) | step43, 64 | 판단이 안 되면(모르는 결정 값) 가장 깊은 검증으로 |
| **서버 기동으로** (step29) | step40 | 바뀐 파일 목록이 없으면 모두 처음부터 검증한다 |
| **코드 탓인지 보러** (step30) | step29 | 기동 실패의 원인을 가른다 |
| **개발 승인으로** (step19) | step18, 28, 30, 32, 34, 35, 36, 41, 62, 73, 74, 75, 77 | 사람에게 이유와 함께 보여 준다. **검증 못 한 것을 통과로 치지 않는다** |

---

## 9. Agent · Skill · Tool 한눈에

### 9.1 Agent 9종

| Agent id | 버전 | 쓰는 노드 | reasoning | Tool 한도 | 한마디로 |
|---|---|---|---|---|---|
| `sm-requirement-analyze-agent` | 3.0.0 | step03, 27, 39, 84, 91 | medium | — (Tool 없음) | 요청서 → 요구 명세(JSON) |
| `sm-requirement-analyze-reviewer-agent` | 2.0.0 | step05 | low | — | 빠짐·왜곡 판정만 |
| `sm-analyze-impact-agent` | 2.10.0 | step08 | high | 40 | 요청 항목마다 구분(신규/변경/재사용·연결/해당 없음), 어디를 고치고 어디에 영향이 |
| `sm-architect-agent` | 2.9.0 | step12 | medium | 50 | 그대로 구현할 수 있는 설계서(행동 ID별) |
| `sm-developer-agent` | 2.14.0 | step17, 68, 57, 58, 76 | medium | 120 | 설계서대로 dev-resources에 |
| `sm-change-reviewer-agent` | 1.0.0 | step74 | medium | 15 | 바뀐 코드가 의견을 해결하는지 검토 |
| `sm-verifier-agent` | 3.3.0 | step35 | medium | 120 | 테스트 서버에서 행동마다 눌러 보고 판정 |
| `sm-auto-fix-agent` | 2.9.0 | step34 | high | 120 | 사람 없이 FAIL 고치기 |
| `document-revise-agent` (공용) | 1.4.0 | step25, 26, 37, 38, 52 | high | 40 | 지시받은 곳만 고치는 편집자 |

모델은 모두 provider 기본 모델(폐쇄망 POC 기준 `qwen/qwen3.8-27b`)이고 `reasoning` 세기만 다르다.

### 9.2 Skill 6종 (`skills/sm/`)

| Skill | 내용 | preload하는 Agent |
|---|---|---|
| `handling-instructions` | instruction(이번 지시)과 history(지난 결정) 읽는 법 | 요구사항, 영향도, 설계, 개발, 문서 수정 |
| `document-writing` | 문서 저장법(5천 자 넘으면 나눠 쓰기, 고칠 땐 부분만) | 영향도, 설계, 문서 수정 |
| `spec-checklist` | 요청서를 화면·컨트롤·행동으로 펼칠 때 유형별로 물어볼 점검표 | 요구사항 |
| `source-investigation` | "알고 싶은 것 → 쓸 Tool" 표, knowledge Tool 우선, 조사는 필요한 만큼만 | 영향도, 설계, 개발, 문서 수정, 변경 검토 |
| `troubleshooting` | 증상별로 먼저 볼 것, 값 대조표, 고친 뒤 확인, 눌러도 반응이 없을 때(함수가 불리는지부터) | 개발, 자동 수정 |
| `test-environment` | 시험 환경 차이(BLOCKED)와 개발 결과 탓(FAIL) 가르기 | 검증, 자동 수정 |
| `browser-testing` | 화면에 들어가는 법, 눌러도 반응이 없을 때, iframe 안의 요소를 locator 표기로 지정 | 검증, 자동 수정 |

대상 프로젝트만의 관례는 `skills/projects/{프로젝트ID}/<이름>/SKILL.md`에 둔다. 요구사항·리뷰를 뺀 Agent가 이번 프로젝트의 것만 후보로 받아(`allowed: projects/${input.project_id}/**`) 필요할 때 부른다. 머리말에 `preload: true`를 적은 Skill은 처음부터 프롬프트에 붙는다(화면 들어가는 법, 참고할 문서 묶음처럼 일을 시작하기 전에 알아야 하는 것).

### 9.3 TOOL step이 쓰는 범용 Tool

| Tool | 노드 | 돌려주는 것 |
|---|---|---|
| `readFile` | step01, 04, 10, 49 | 파일 내용 (6만 자 넘으면 실패) |
| `readFiles` | step14, 20, 32, 41 | 설계서·태스크아이템 목록을 `{design, taskitems}`로(`required`면 없을 때 실패, `maxChars`를 넘으면 실패) |
| `readMarkdownSection` | step02, 46 | 마크다운 절 하나의 본문 |
| `isFileExist` | step07, 11 | `true` / `false` |
| `knowledgeFeatureCode` | step48 | 기능 하나의 코드를 모은 문서 |
| `checkDocuments` | step50 | `ok` / `problem` + 걸린 줄 |
| `deleteDir` | step16 | 폴더 삭제 |
| `containsValue` | step28, 30, 36, 54, 75 | `true` / `false` |
| `filterList` | step65 | 조건에 맞게 거른 목록(PASS가 아닌 검증 결과) |
| `mergeByKey` | step62, 63, 71, 72 | 지난 목록에 이번 목록을 key로 겹친 목록(넘기는 것이 없으면 빈 목록) |
| `routeValue` | step43, 64 | 값 그대로(승인의 결정) → `routes`가 고름 |
| `checkBuild` | step18, 77 | Java 컴파일 → JSP 컴파일 → 화면 빌드를 차례로 보고 `{java, jsp, front}`, 실패하면 처음 실패한 확인의 오류 |
| `copyFiles` | step80, 113 | 파일 목록을 같은 상대경로로 복사. `optional`이면 없는 파일은 건너뜀 `{copied, missing}` |
| `checkData` | step89 | 규칙에 걸린 것 `{ok, route(ok/problem), problems, feedback}` |
| `knowledgeCheckTargets` | step104 | 변경 대상 표의 문제·알림 `{ok, route(ok/problem), notice, feedback}` |
| `diffFiles` | step111, 115 | 기준 사본과 지금 문서의 바뀐 줄 `{route(same/changed/unknown), text, warning}` |
| `checkSources` | step53 | `ok` / `problem` + 걸린 파일:줄, 화면 관례의 `warnings` |
| `resolveProjectRevision` | step59 | 갱신한 프로젝트 리비전과 소스 위치 |
| `checkDdlApplied` | step60 | DDL의 테이블·컬럼과 INSERT 행이 개발 DB에 있는지 |
| `startTestServer` | step29 (검증·자동 수정 Agent도 부름) | 접속주소·테스트 DB 별칭·테스트계정 / 실패면 `cause` |
| `fileChanges` | step40, 66, 70, 73 | `{route, first, changed, snapshot, summary, diff}` |

작업 시각은 Tool이 아니라 `settings.startTime`, 횟수 세기는 Tool이 아니라 step의 `limit`이 맡는다(2.11.0 전에는 `getToDate`, `countUp`).

---

## 10. state 사전 (공용 메모장)

횟수 한도가 센 값은 state가 아니라 엔진 컨텍스트의 `limits`에 있다(7장).

| 이름 | 쓰는 노드 | 읽는 노드 | 내용 |
|---|---|---|---|
| `now` | `settings.startTime` | 거의 전부 (경로) | 작업 시각 `yyyyMMdd-HHmm` |
| `request` | step01 | Agent 대부분 | 요청서 전문 |
| `requirement` | step04 | 05, 08, 12, 35, 37, 38 | 요구 명세 문서(그린 것) |
| `spec` | step03, 27, 39, 84, 91, 95 | 88, 89, 92, 93, 94, 27, 39, 84, 91 | 요구 명세 원본(JSON) |
| `specCheck` | step89 | 90, 91, 09(notes) | ID 연결 검사 결과 |
| `specGuess`, `specDigest` | step93, 94 | 94, 09(notes) | 함축·추정 행동과 질문 요약 |
| `review` | step05 | step39 (`review.reason`) | `{pass, reason}` |
| `reviewDecision` | step06 | — | 리뷰 불통과 때 고른 것 |
| `impactPath` | step08 | — | 영향도 Agent의 답 |
| `impactApproval` | step09 | — | 영향도 승인 결과 |
| `impact` | step10 | 12, 37 | 영향도분석서 |
| `referenceEntries` | step46 | step48 | `## 참고 기능` 본문 |
| `projectId` | step02 | 59, 60, 29, 48, Agent step | 프로젝트ID |
| `referenceResult` | step48 | — | `{success, file, included, omitted, notFound, message}` |
| `referenceCode` | step49 | step12 | 본뜰 기능의 코드 문서 |
| `referenceError` | step46~49 | step12 | 코드를 못 모은 이유 (다 성공하면 빈 값) |
| `architectPath` | step12 | — | 설계 Agent의 답 |
| `docCheck` | step50 | step52 (`docCheck.message`) | 설계 문서 형식 검사 결과 |
| `designApproval` | step13 | 64 (`designApproval.decision`) | 설계 승인 결과 |
| `docs` | 14, 20, 32, 41 (`readFiles`) | 17, 68, 57, 58, 34, 35 (`docs.design`, `docs.taskitems`) | 설계서와 태스크 목록 (늘 최신으로 다시 읽음) |
| `develop` | 17, 68, 57, 58 | 54 (`unfinished`), 57 (`pendingReasons`), 19 (`unresolved`, `reportedFixes`, `notApplied`) | 개발 Agent의 답 |
| `buildResult` | step18, 77 | step19 (`front`) | 컴파일 확인 결과 `{java, jsp, front}` |
| `compileError` | step18, 77, 16 | 17, 68, 57, 58, 76, 25, 19 | 컴파일 오류 (통과하거나 step16이 비우면 빈 값) |
| `sourceCheck` | step53 | step58 (`sourceCheck.message`) | 소스 형식 검사 결과 |
| `projectRevision` | step59 | 08, 12, 17~18, 25~26, 28, 29, 34, 35, 37, 38, 48, 57, 58, 68, 19 | 리비전, 소스 위치(`sourceRoot`), 빌드한 리비전이 없으면 `route: none` |
| `ddlCheck` | step60 | (승인 화면) | DDL 반영 확인 결과 |
| `ddlApproval` | step61 | — | DDL 반영 승인의 결정 |
| `workChanges` | step40 | 40 (`snapshot`), 35 (`summary`), 17·34 (`diff`) | 지난 검증 뒤 바뀐 파일과 바뀐 줄 |
| `serverCheck` | step29 | step30 (`serverCheck.cause`), step19 (`serverCheck.url`) | 테스트 서버 기동 결과 `{success, cause, message, url, dbAliases}` |
| `serverError` | step29 | step34 (`boot_error`) | 테스트 서버 기동 실패 이유 |
| `verification` | step35 | step62 (`scenarios`) | 이번 회차에 확인한 기준의 판정 |
| `verificationAll` | step62 (step63이 비움) | 65, 34, 35 (`previous`), 36, 62 | 기준마다 마지막 판정(`carried`) |
| `verificationOpen` | step65 | 17, 68, 57, 58 (`verification`) | `verificationAll` 가운데 PASS가 아닌 것 |
| `devBefore` | step70 | step66, 73 (`snapshot`) | 개발 전 `dev-resources`의 파일 상태 |
| `devChanges` | step66 | step66 (`route`) | 개발이 바꾼 파일 |
| `noChangeApproval` | step69 | — | 코드 수정 없음 승인의 결정 |
| `verificationError` | step35 | (승인 화면) | 검증 Agent가 끝내지 못한 이유 |
| `autoFix` | step34 | — | 자동 수정 Agent의 답 |
| `reviewChanges` | step73 | step74, 76 | 재개발(기본 검증)에서 바뀐 파일과 줄 |
| `changeReview` | step74 (step71이 비움) | 75, 76, 19 | 검토 답 `{report, howToCheck, notFixed}` |
| `reviewFix` | step76 (step72가 비움) | 19 | 검토 지적을 보완한 개발 Agent의 답 |
| `developApproval` | step19 | 43 (`developApproval.decision`), 35 (`developApproval.comment` → `reported`) | 개발 승인 결과 |
| `revision` | 25, 26, 27, 37, 38, 39, 52 | — | 문서 수정 Agent의 답 |

---

## 11. 실행 예시 세 가지

### 11.1 가장 순탄한 길 — 승인 세 번으로 끝

```mermaid
sequenceDiagram
    autonumber
    actor PL as 사람(설계자·개발자)
    participant WF as Workflow 엔진
    participant AG as Agent들
    participant TL as Tool들
    WF->>TL: (startTime 시각) step01~02·59 요청서·프로젝트ID·리비전
    WF->>AG: step03 요구사항 작성
    WF->>AG: step05 리뷰 → 통과
    WF->>TL: step07 영향도분석서 없음(false)
    WF->>AG: step08 영향도 분석
    WF-->>PL: step09 영향도 승인 대기
    PL->>WF: 승인(설계진행)
    WF->>TL: step10, 46~49 본뜰 기능 코드 모음
    WF->>TL: step11 설계서 없음(false)
    WF->>AG: step12 설계
    WF->>TL: step50 형식 검사 ok
    WF-->>PL: step13 설계 승인 대기
    PL->>WF: 승인(개발진행, 서버 검증)
    WF->>TL: step14·16·63 읽기·폴더와 검증 결과 비우기 → step65·71·72·70
    WF->>AG: step17 개발 (보류 0)
    WF->>TL: step66·67 바뀐 파일 있음 → step54 보류 없음 → step18 컴파일 통과 → step53 ok
    WF->>TL: step28 리비전 있음 → step60 DDL 없음 → step43 → step64 서버 검증
    WF->>TL: step41 설계서·목록 · step40 바뀐 파일 · step29 테스트 서버 기동
    WF->>AG: step35 동작 검증 → 모두 PASS
    WF->>TL: step62 누적 → step36 FAIL 없음
    WF-->>PL: step19 개발 승인 대기
    PL->>WF: 승인(완료)
    Note over WF: END → DONE
```

### 11.2 자동 검증에서 FAIL → 자동 수정 → 통과

```mermaid
sequenceDiagram
    autonumber
    participant WF as Workflow 엔진
    participant SB as 테스트 서버
    participant VF as sm-verifier-agent
    participant FX as sm-auto-fix-agent
    WF->>SB: step29 기동
    WF->>VF: step35 (같은 서버를 받음)
    VF-->>WF: TASK-02 FAIL (등록 후 목록에 안 보임)
    WF->>WF: step62 누적 → step36 true → step32 한도 1/2 → step34
    WF->>FX: step32~34 자동 수정 (SQL 조건 누락 고침, 설계서 기록)
    WF->>WF: step18 컴파일 → step53 ok → step28 → step60 → step43 한도 초과(다시)
    WF->>WF: step41 설계서·목록 다시 읽기 → step40 바뀐 파일 = Mapper.xml
    WF->>SB: step29 바뀐 파일만 반영(Mapper.xml → context reload, DB 테스트 데이터는 남음)
    WF->>VF: step35 (TASK-02부터 확인, 답하지 않은 기준은 지난 결과 유지)
    VF-->>WF: 모두 PASS
    WF->>WF: step36 false → step19 개발 승인
```

### 11.3 DDL이 있는 개발

```mermaid
sequenceDiagram
    autonumber
    actor PL as 사람(설계자·개발자)
    participant WF as Workflow 엔진
    participant DB as 개발 DB
    WF->>DB: step60 checkDdlApplied (새 테이블 TB_IMAGE 없음)
    WF-->>PL: step61 DDL 반영 승인 대기
    PL->>DB: 03-3.ddl(데이터베이스).md를 보고 반영
    PL->>WF: DDL 반영함
    WF->>DB: step60 다시 확인 → ok
    WF->>WF: step43 → step64 … step29 테스트 서버 기동 → step35 검증
```

---

## 12. 자주 묻는 것

**Q. 원본 소스에 반영은 누가 하나?**
사람이 한다. Workflow는 `dev-resources/`(원본과 같은 경로)와 `_delete-files.txt`, DDL 문서만 남긴다. DB 변경도 사람이 `03-3.ddl(데이터베이스).md`를 보고 적용한다.

**Q. 문서가 상한을 넘었다.**
설계서는 10만 자, 나머지는 6만 자가 상한이다. 문서를 줄이거나 요청을 나눈다. 상한을 올리려면 `readFiles` step은 그 항목의 `maxChars`(와 step50의 `sizeLimits`)만, `readFile` step(step04·10·49)은 `max-result-chars`까지 함께 올린다. 설계서는 개발·자동 수정·검증 Agent의 입력에 통째로 들어가므로 모델의 컨텍스트를 보고 정한다. 잘린 문서로 진행하지 않으려고 일부러 실패시키는 것이다.

**Q. 프로젝트ID를 안 적으면?**
2.9.0부터는 실행이 시작하자마자 실패한다(step02). 프로젝트ID로 소스(리비전)·DB·테스트계정을 찾기 때문이다.

**Q. 프로젝트를 [Build]하지 않았으면?**
요구사항·영향도·설계·개발·컴파일 확인은 프로젝트의 소스 디렉토리로 진행한다. 서버 기동 테스트는 하지 않고 이유와 함께 개발 승인으로 간다(step28).

**Q. 검증이 PASS인데 사람이 해 보니 안 된다.**
개발 승인에서 [재개발(서버 검증)]이나 [재개발(기본 검증)]을 고르고 의견에 증상·재현 순서·오류 메시지를 적는다. 

**Q. 개발 결과를 내 환경에서 확인하려면?**
개발 승인 화면의 '개발 결과 받기'에서 [로컬에 반영]이나 ZIP으로 받는다. 서버를 띄우지 않고 이렇게만 확인하려면 [재개발(기본 검증)] 또는 설계 승인의 [승인(개발진행, 기본 검증)]을 고른다.

**Q. 재개발했는데 코드가 하나도 안 바뀌면?**
한 번 더 개발시키고(step68), 그래도 바뀐 파일이 없으면 [코드 수정 없음 승인](step69)에서 재개발, 그대로 검증, 실패 가운데 고른다.

**Q. 예전 버전으로 시작한 실행을 이어 가도 되나?**
step 구성이 바뀐 뒤에는 새로 시작하는 것이 안전하다. 재개는 step id로 자리를 찾으므로 같은 id가 다른 일을 할 수 있다.

**Q. step id 번호와 화면 순서가 왜 다른가?**
id는 한 번 정하면 바꾸지 않고, 새 step은 그때까지의 최댓값 + 1을 받는다(그래서 2.8.0에 더한 노드가 step46~58이고, 2.18.0에 더한 노드가 step65~70, 2.23.0이 step71~77이다). 흐름 순서는 `name` 앞 번호(`01-` … `63-`)로 본다. 디자이너가 [검사]·[저장] 때 다시 매기며, 정상 흐름을 끝까지 먼저 세우고(01~43, 자동 수정 44~46, 변경 검토 47~51, 55 개발 승인) 곁가지(재개발, 문서 수정, 리뷰 불통과 처리 등)는 그 뒤 번호를 받는다(2026-11-27). 되돌아가는 화살표(재분석, 수정 뒤 승인으로 돌아오기)는 순서를 셀 때 빼고, 여러 갈래가 합류하는 step은 갈래가 모두 끝난 뒤 번호를 받는다. 횟수 한도의 `limit.over`도 화살표로 센다(onFailure 다음).

**Q. 한 실행이 어디를 지나왔는지 어떻게 보나?**
실행 관리 > 진행 기록의 줄마다 step 이름 아래에 `← 앞 step · 고른 길`이 보인다. 고른 길은 승인 결정 이름, Tool이 돌려준 값(`true`, `changed` …), 실패로 왔으면 `실패`, 되감기면 `되감기`다. next로 이어졌으면 앞 step 이름만 나온다. 엔진이 step 이력(`AI_WORKFLOW_EXECUTION_STEP_HISTORY.ARRIVED_FROM`·`ARRIVED_VIA`)에 남긴 값이다.

---

## 13. 노드 전체 색인

| id | name | 종류 | 부르는 것 | 구간 | 다음 (성공 / 분기) | 실패 |
|---|---|---|---|---|---|---|
| step01 | 01-고객요청서 읽기 | TOOL | `readFile` | A | step02 | FAIL |
| step02 | 02-프로젝트ID 읽기 | TOOL | `readMarkdownSection` | A | step120 | FAIL |
| step03 | 09-고객요청사항 분석 | AGENT | `sm-requirement-analyze-agent` | B | step88 | 실행 실패 |
| step04 | 15-요구 명세 문서 읽기 | TOOL | `readFile` | B | step05 | FAIL |
| step05 | 16-고객요청사항 분석 리뷰 | SUPERVISOR | `sm-requirement-analyze-reviewer-agent` | B | 통과 step07 | 불통과 step06 |
| step06 | 89-리뷰 불통과 처리 결정 | APPROVAL | ARCHITECT | B | 07 / 03 / 39 / FAIL | — |
| step07 | 17-기존 영향도분석서 확인 | TOOL+routes | `isFileExist` | C | true step111 / false step08 | FAIL |
| step08 | 87-영향도 분석 | AGENT | `sm-analyze-impact-agent` | C | step108 | 실행 실패 |
| step09 | 30-영향도 분석 승인 | APPROVAL | ARCHITECT | C | 10 / 26 / 08 / 27 / FAIL | — |
| step10 | 31-영향도분석서 읽기 | TOOL | `readFile` | D | step46 | FAIL |
| step11 | 35-기존 설계서 확인 | TOOL+routes | `isFileExist` | E | true step115 / false step12 | FAIL |
| step12 | 39-아키텍처 설계 | AGENT | `sm-architect-agent` | E | step113 | 실행 실패 |
| step13 | 42-설계 승인 | APPROVAL | ARCHITECT | E | 14 / 14 / 25 / 12 / 26 / FAIL | — |
| step14 | 43-설계서와 태스크아이템 목록 읽기 | TOOL | `readFiles` | F | step16 | step13 |
| step16 | 44-기존개발디렉토리초기화 | TOOL | `deleteDir` | F | step63 | FAIL |
| step17 | 50-개발 | AGENT | `sm-developer-agent` | F | step66 | FAIL |
| step18 | 53-컴파일 확인(Java, JSP, 화면 빌드) | TOOL | `checkBuild` | G | step53 | step19 |
| step19 | 77-개발완료 승인 | APPROVAL | DEVELOPER | J | END / 20 / 20 / 25 / FAIL | — |
| step20 | 81-재개발 전 설계서와 태스크아이템 목록 다시 읽기 | TOOL | `readFiles` | J | step65 | FAIL |
| step25 | 82-설계서 수정 | AGENT | `document-revise-agent` | E | step50 | 실행 실패 |
| step26 | 84-영향도분석서 수정 | AGENT | `document-revise-agent` | C | step78 | 실행 실패 |
| step27 | 85-요구 명세 수정 | AGENT | `sm-requirement-analyze-agent` | B | step88 | 실행 실패 |
| step28 | 58-테스트할 리비전이 있는지 | TOOL+routes | `containsValue` | H | true step60 / false step19 | step19 |
| step29 | 63-테스트 서버 기동 확인 | TOOL | `startTestServer` | I | step35 | step30 |
| step30 | 67-기동 실패가 개발 결과 탓인지 | TOOL+routes | `containsValue` | I | true step32 / false step19 | step19 |
| step32 | 68-자동 수정 전 설계서와 태스크아이템 목록 다시 읽기 | TOOL | `readFiles` | I | step34 | step19 |
| step34 | 69-자동 수정 | AGENT | `sm-auto-fix-agent` | I | step18 | step19 |
| step35 | 64-동작 검증 | AGENT | `sm-verifier-agent` | I | step62 | step19 |
| step36 | 66-실패한 완료 기준이 있는지 | TOOL+routes | `containsValue` | I | true step32 / false step19 | step19 |
| step37 | 38-기존 설계서 맞춤 | AGENT | `document-revise-agent` | E | step113 | 실행 실패 |
| step38 | 86-기존 영향도분석서 맞춤 | AGENT | `document-revise-agent` | C | step108 | 실행 실패 |
| step39 | 90-리뷰 지적에 따른 요구 명세 수정 | AGENT | `sm-requirement-analyze-agent` | B | step88 | 실행 실패 |
| step40 | 62-검증 전 바뀐 파일 확인(서버 기동 전) | TOOL | `fileChanges` | I | step29 | step29 |
| step41 | 61-검증 전 설계서와 태스크아이템 목록 다시 읽기 | TOOL | `readFiles` | I | step40 | step19 |
| step43 | 60-검증 수준 고르기(생략은 결정 뒤 첫 검증에만) | TOOL+routes | `routeValue` | H | 재개발(서버 검증) step41 / 재개발(기본 검증) step73 / 설계 승인·설계 수정 step64 | step41 |
| step46 | 32-참고 기능 시작점 읽기 | TOOL | `readMarkdownSection` | D | step48 | step11 |
| step48 | 33-참고 기능 코드 모으기 | TOOL | `knowledgeFeatureCode` | D | step49 | step11 |
| step49 | 34-참고 기능 코드 읽기 | TOOL | `readFile` | D | step11 | step11 |
| step50 | 41-설계 문서 형식 확인 | TOOL+routes | `checkDocuments` | E | ok step13 / problem step52 | step13 |
| step52 | 83-설계 문서 형식 고치기 | AGENT | `document-revise-agent` | E | step50 | step13 |
| step53 | 54-개발 결과 형식 확인 | TOOL+routes | `checkSources` | G | ok step86 / problem step58 | step86 |
| step54 | 52-손대지 못한 보류가 없는지 | TOOL+routes | `containsValue` | F | true step18 / false step57 | step18 |
| step57 | 78-보류 이어서 개발 | AGENT | `sm-developer-agent` | F | step18 | step18 |
| step58 | 57-형식 오류 고치기 | AGENT | `sm-developer-agent` | G | step18 | step28 |
| step59 | 04-프로젝트 리비전 정하기 | TOOL | `resolveProjectRevision` | A | step80 | FAIL |
| step60 | 59-DDL 반영 확인 | TOOL+routes | `checkDdlApplied` | H | none·ok step43 / missing step61 | step43 |
| step61 | 76-DDL 반영 승인 | APPROVAL | DEVELOPER | H | 60 / 19 / FAIL | — |
| step62 | 65-검증 결과 누적 | TOOL | `mergeByKey` | I | step36 | step19 |
| step63 | 45-검증 누적 결과 비우기 | TOOL | `mergeByKey` | F | step65 | FAIL |
| step64 | 75-설계 승인에서 고른 검증 수준 | TOOL+routes | `routeValue` | H | 승인(개발진행, 서버 검증) step41 / 승인(개발진행, 기본 검증) step19 | step41 |
| step65 | 46-개발에 넘길 검증 결과 고르기(PASS 제외) | TOOL | `filterList` | F | step71 | step71 |
| step66 | 51-개발이 바꾼 파일 확인 | TOOL+routes | `fileChanges` | F | first·changed step54 / unchanged step68 | step54 |
| step68 | 79-수정 없는 개발 다시 시키기 | AGENT | `sm-developer-agent` | F | step66 | step69 |
| step69 | 80-코드 수정 없음 승인 | APPROVAL | DEVELOPER | F | 20 / 54 / FAIL | — |
| step70 | 49-개발 전 개발 폴더 상태 남기기 | TOOL | `fileChanges` | F | step17 | step17 |
| step71 | 47-지난 변경 검토 의견 비우기 | TOOL | `mergeByKey` | F | step72 | step72 |
| step72 | 48-지난 검토 보완 결과 비우기 | TOOL | `mergeByKey` | F | step70 | step70 |
| step73 | 70-검토할 바뀐 줄 확인 | TOOL+routes | `fileChanges` | H-2 | first·unchanged step19 / changed step74 | step19 |
| step74 | 71-변경 검토 | AGENT | `sm-change-reviewer-agent` | H-2 | step75 | step19 |
| step75 | 72-안 고쳐진 항목이 없는지 | TOOL+routes | `containsValue` | H-2 | true step19 / false step76 | step19 |
| step76 | 73-검토 지적 보완 | AGENT | `sm-developer-agent` | H-2 | step77 | step77 |
| step77 | 74-보완 뒤 컴파일 확인(Java, JSP, 화면 빌드) | TOOL | `checkBuild` | H-2 | step19 | step19 |
| step78 | 19-승인 전 참고 기능 시작점 읽기 | TOOL | `readMarkdownSection` | C | step79 | step09 |
| step79 | 20-승인 전 참고 기능 코드 모으기 | TOOL | `knowledgeFeatureCode` | C | step98 | step98 |
| step80 | 05-앞선 실행의 문서 이어받기 | TOOL | `copyFiles` | 이어받기 | step85 | FAIL |
| step84 | 08-이어받은 요구 명세 맞춤 | AGENT | `sm-requirement-analyze-agent` | 이어받기 | step88 | 실행 실패 |
| step85 | 06-요구 명세를 새로 쓸지 맞출지 | TOOL+routes | `isFileExist` | 이어받기 | true step95 / false step03 | FAIL |
| step86 | 55-설계서 크기 확인 | TOOL+routes | `checkDocuments` | G | ok step28 / problem step87 | step28 |
| step87 | 56-설계서 크기 줄이기 | AGENT | `document-revise-agent` | G | step86 | step28 |
| step88 | 10-요구 명세 저장 | TOOL | `writeJson` | B | step89 | FAIL |
| step89 | 11-요구 명세 연결 검사 | TOOL+routes | `checkData` | B | ok step92 / problem step91 | step92 |
| step91 | 91-요구 명세 연결 고치기 | AGENT | `sm-requirement-analyze-agent` | B | step88 | step92 |
| step92 | 12-요구 명세 문서 그리기 | TOOL | `renderTemplate` | B | step93 | FAIL |
| step93 | 13-승인에 보일 함축·추정 행동 고르기 | TOOL | `filterList` | B | step94 | step04 |
| step94 | 14-승인에 보일 명세 요약 그리기 | TOOL | `renderTemplate` | B | step04 | step04 |
| step95 | 07-이어받은 요구 명세 읽기 | TOOL | `readJson` | 이어받기 | step84 | step03 |
| step98 | 21-변경 대상 표 읽기 | TOOL | `readMarkdownTable` | C-2 | step104 | step107 |
| step99 | 23-영향 후보 모으기 | TOOL | `knowledgeImpactAll` | C-2 | step100 | step100 |
| step100 | 24-영향 후보 판정 | AGENT | `sm-impact-judge-agent` | C-2 | step101 | step101 |
| step101 | 25-수정 필요 후보 고르기 | TOOL | `filterList` | C-2 | step102 | step102 |
| step102 | 26-영향 판정 문서 그리기 | TOOL | `renderTemplate` | C-2 | step103 | step103 |
| step103 | 27-승인에 보일 영향 판정 요약 그리기 | TOOL | `renderTemplate` | C-2 | step09 | step09 |
| step104 | 22-변경 대상 검사 | TOOL+routes | `knowledgeCheckTargets` | C-2 | ok step99 / problem step106 | step99 |
| step106 | 28-변경 대상 고치기 | AGENT | `document-revise-agent` | C-2 | step98 | step99 |
| step107 | 29-변경 대상 표 다시 쓰기 | AGENT | `document-revise-agent` | C-2 | step98 | step09 |
| step108 | 88-영향도분석서의 기준 명세 남기기 | TOOL | `writeFile` | C | step78 | step78 |
| step111 | 18-영향도분석서를 쓴 뒤 바뀐 요구 명세 찾기 | TOOL+routes | `diffFiles` | C | same·unknown step78 / changed step38 | step78 |
| step113 | 40-설계서의 기준 문서 남기기 | TOOL | `copyFiles` | E | step50 | step50 |
| step115 | 36-설계서를 쓴 뒤 바뀐 앞 문서 찾기 | TOOL+routes | `diffFiles` | E | same·unknown step117 / changed step37 | step117 |
| step117 | 37-설계서에 전할 승인 의견이 없는지 | TOOL+routes | `containsValue` | E | true step50 / false step37 | step37 |
| step120 | 03-요청서의 프로젝트 리비전 읽기 | TOOL | `readMarkdownSection` | A | step59 | FAIL |

---

> 이 문서는 `sm-workflow.yml` **2.24.1** 기준이다. 노드를 더하거나 바꾸면 4장 지도, 해당 구간 그림, 7·8·10·13장 표를 함께 고친다.

