# [튜닝-1226] 동작 검증 되풀이 구간 개선 계획 (2026-12-26)

작업 이름은 **[튜닝-1226]**이다. 사용자가 "튜닝-1226 작업 이어서 진행해"라고 하면 0장부터 읽고 이어서 한다.

sm-workflow의 "동작 검증 → 자동 수정 → 다시 검증" 구간을 고친다. 테스트 DB 행 잠금 상한, 같은 입력의 답 재사용(엔진 공통)도 함께 한다.
계획과 구현을 모두 Opus가 한다(2026-12-26 사용자 지시). 토큰이 모자라 보이면 구현을 Sonnet 하위 Agent에게 다시 맡길 수 있다. 그때는 이 문서와 0장의 상태를 그대로 넘긴다.
OpenRouter 크레딧은 가장 적게 쓴다(3.2절).

## 0. 이어서 할 때 (먼저 읽기)

1. 이 문서의 0.1 상태표와 7장 진행 기록의 마지막 줄을 본다.
2. `git status`와 `git log -5`로 커밋하지 않은 변경이 있는지 본다. 진행 중이던 작업의 파일이 바뀌어 있으면, 7장에 적힌 "다음 할 일"부터 잇는다.
3. 한 작업이 끝날 때마다 0.1 상태표와 7장을 고친다. 세션이 끊겨도 여기만 보면 이어서 할 수 있어야 한다.
4. 커밋·푸시는 사용자가 시킬 때만 한다.

### 0.1 상태표

| 순서 | 작업 | 상태 |
|---|---|---|
| 1 | 작업 1 전체 상한 300 | 끝 (sm-workflow 4.35.0, 커밋·푸시됨) |
| 2 | 작업 2 FAIL 원인 가르기 | 끝 (sm-workflow 4.36.0, verifier 4.8.0, auto-fix 3.1.0, 커밋·푸시됨) |
| 3 | 작업 7 테스트 DB 행 잠금 상한 | 끝 (커밋·푸시됨) |
| 4 | 작업 6 같은 입력이면 지난 답 다시 쓰기 (6-1 조사 → 6-2 구현) | 끝 (커밋·푸시됨) |
| 5 | 작업 3 다시 검증할 범위 고르기 (3-1 조사 → D3 사용자 결정 → 3-2 구현) | 끝 (sm-workflow 4.37.0, 커밋·푸시됨) |
| 6 | 작업 4 실제 실행으로 측정 | 되감기 측정은 쓸 수 없어 중단, 다음 실제 요청에서 잰다(사용자 결정) |
| 7 | 작업 5 문서 | 끝 (history 4.35~4.38) |

## 1. 왜 고치나 (근거: 요청 REQ-20261226-001의 본 실행 `f1ba1ca2`)

### 1.1 일어난 일

| 시각 | 일 |
|---|---|
| 16:24 | [DDL 반영함] 뒤 테스트 서버 기동, 확인 순서표 실행 |
| 16:41 | 1차 검증 24건: PASS 18, FAIL 3, BLOCKED 3 |
| 16:41~16:45 | 자동 수정 1회차: FAIL 3건을 고침 |
| 16:46~16:55 | 2차 검증: PASS 22, FAIL 2 |
| 16:55~16:57 | 자동 수정 2회차: 화면 파일 하나의 오류 처리를 고침 |
| 16:57:30 | 3차 검증 직전 `settings.maxIterations = 100` 초과로 FAILED |

### 1.2 문제 셋

1. **전체 상한이 정상 경로보다 짧다.**
   한 번 이어서 돌 때 step을 100번 넘게 실행하면 멈춘다(`WorkFlowExecutor.java:256`). forEach는 1번으로 센다.
   검증 한 바퀴는 step 50~60번이고 자동 수정은 두 번까지 허락된다(`step34` `limit.max: 2`). 그래서 허락된 경로 끝까지 가려면 약 180번이 필요하다.
   12-24(`639141a9`)에도 같은 이유로 실패했다. 실제로 루프를 막는 것은 step마다 붙은 `limit`다.
2. **FAIL의 원인을 가리지 않고 모두 자동 수정으로 보낸다.**
   1차의 B-03 FAIL은 코드가 설계대로였는데도 요구 명세 기준을 맞출 수 없는 경우였다. 명세 기준과 사람의 결정이 서로 어긋났다.
   그런데 자동 수정 Agent가 메소드의 반환 모양과 API 응답을 바꿔 스스로 정했다. 사람이 정할 설계 결정이 사람 눈을 거치지 않았다.
3. **한 곳을 고쳐도 모든 항목을 다시 LLM으로 본다.**
   2차 검증은 행동별 검증 15건과 판정 검토 17건을 모두 다시 불렀다. 걸린 시간은 약 14분이다.
   `sm-verifier-agent`의 출력 설명에 "지난 PASS이고 바뀐 파일과 무관하면 빈 목록"이 있어 일부는 6~7초에 끝났다. 하지만 그 판단도 LLM 호출 하나를 쓴다.

### 1.3 비용 (단가: 입력 $0.06, 출력 $1.96 / 100만 토큰, `ai_workflow_execution_metric`)

| step | Agent | 호출 | 비용 |
|---|---|---|---|
| step35 동작 검증(행동별) | sm-verifier-agent | 30 | $1.12 |
| step34 자동 수정 | sm-auto-fix-agent | 2 | $0.59 |
| step127 동작 변화 확인 | sm-side-effect-check-agent | 2 | $0.41 |
| step174 동작 검증(나머지) | sm-verifier-agent | 2 | $0.22 |
| step154 순서표 한 줄씩 | sm-scenario-line-agent | 7 | $0.21 |
| step171 PASS 판정 다시 보기 | sm-verdict-review-agent | 38 | $0.17 |
| 실행 전체 | | | $3.83 |

검증 구간이 약 $2.7이다. 다시 검증하는 한 바퀴(2차)는 약 $0.9~1.0으로 잡는다.

## 2. 목표와 하지 않을 것

- 목표
  - 허락된 경로가 상한에 걸리지 않는다.
  - 설계대로인데 기준을 못 맞춘 FAIL은 자동 수정이 아니라 사람(개발완료 승인)에게 간다.
  - 다시 검증할 때 LLM은 바뀐 것에 걸린 항목만 본다.
- 하지 않을 것
  - 확인 순서표를 한 줄씩 엔진이 실행하는 원칙은 바꾸지 않는다(`ai-engine-step-table-plan.md`).
  - 모델·provider·추론 세기는 바꾸지 않는다(속도 계획 D1~D3).
  - 프롬프트에 한 줄씩 덧붙여 고치지 않는다. 결과 모양과 흐름(구조)으로 고친다.

## 3. 지킬 규칙

### 3.1 저장소 규칙
- 새 step id는 지금 최댓값(`step239`) 다음부터 쓴다. 한 번 정하면 바꾸지 않는다. 흐름 순번은 name 앞의 `NN-`로 맞춘다.
- Workflow 전용 Tool을 만들지 않는다. 순서: 정의 수정 → 기존 범용 Tool → 새 범용 Tool. 새 Tool은 특정 Workflow나 업무 낱말을 모른다.
- YAML에는 값 읽는 경로만 둔다. 거르기·비교는 TOOL step의 Java Tool이 한다.
- Java는 람다·메서드 참조를 쓰지 않고 Lombok도 쓰지 않는다. 주석은 쉬운 한국어로 쓰고 설명은 `<pre>`로 감싼다.
- 정의를 바꾸면 버전을 올리고 맨 위 이력 주석에 까닭을 한 줄 적는다(sm-workflow 4.34.0, sm-verifier-agent 4.7.0, sm-auto-fix-agent 3.0.1에서 시작).
- 문서: `docs/05.dstone-ai-engine/12.definition-api-operations.html`, `assets/sm-agent-defs.js`(정의 사본), 이 계획서의 진행 기록.

### 3.2 OpenRouter 크레딧 규칙 (사용자 지시)
- 결정적 변경(작업 1, Tool, 흐름)은 서버 없는 시험(`WorkflowTestBase`, `ScriptedChatModel`, 단위 시험)으로 끝내고 실제 LLM을 부르지 않는다.
- Agent 출력이 바뀌는 변경(작업 2)과 범위 고르기(작업 3)는 **실제 실행 한 번에 함께** 잰다(작업 4). 애매할 때만 한 번 더 한다.
- 앞 회차가 불합격이면 다시 돌리지 않고 멈춰 원인부터 분류한다(`ai-engine-agent-principles.md`).
- 재는 범위는 바뀐 구간까지만이다. 앞 단계(분석·설계·개발)는 다시 돌리지 않는다.

## 4. 작업

### 작업 1: 전체 상한을 정상 경로보다 크게 (결정적, $0)
- `sm-workflow.yml`의 `settings.maxIterations`를 100에서 300으로 올린다. 이력 주석에 근거(한 바퀴 50~60번, 허락된 경로 약 180번, 12-24·12-26 실패)를 적는다.
- 확인: 엔진 부팅 정의 검증 시험(기존 레지스트리 시험)이 통과한다.

### 작업 2: 자동 수정 앞에서 FAIL 원인 가르기

**결과 모양 (sm-verifier-agent)**
- `scenarios[]`에 FAIL일 때만 쓰는 칸 둘을 더한다.
  - `designFollowed(enum: 예, 아니오, 모름)`: 지금 코드가 설계서(03-1)에 적힌 대로인가.
  - `designRef?: string`: 그 판단의 근거가 된 설계 항목 id. 설계서에 해당 항목이 없으면 '없음'.
- 설명은 판단 기준만 적는다. "설계대로 만들었는데도 기대 결과가 나오지 않으면 예, 설계와 다르게 만들었거나 설계가 말하지 않는 곳의 코드 실수면 아니오."
- 분류는 Agent가 하지만 길을 고르는 것은 엔진이다. Agent에게 "자동 수정하지 말라" 같은 흐름 지시는 주지 않는다.

**흐름 (sm-workflow)**
- 검증 결과를 센 뒤(`step191`) 거르기 step 둘을 둔다(기존 `filterList`).
  - FAIL이면서 `designFollowed`가 예가 아닌 것 → `fixTargets`
  - FAIL이면서 `designFollowed`가 예인 것 → `designConflicts`
- `step36`(실패한 기준이 있는지)은 `verificationAll` 대신 `fixTargets`를 본다. 비었으면 개발완료 승인(`step19`)으로 간다.
- 자동 수정(`step34`)에는 `fixTargets`만 고칠 대상으로 넘긴다. 나머지 결과가 판단에 필요하면 파일 경로로 넘긴다. Sonnet이 지금 `verification` 입력을 어디에 쓰는지 먼저 확인한다.
- `designConflicts`는 개발완료 승인의 `notes`에 한 줄로 보인다. 문구 예: "설계대로 만들었지만 기준을 맞추지 못한 것 - [설계 수정] 또는 재개발 의견으로 정하세요".
- 결정 필요 사항(`decisions.json`, `syncDecisions`)에도 올릴지는 Sonnet이 `syncDecisions`의 입력 모양을 확인한 뒤 Opus가 정한다. 기존 Tool로 되면 올리고, 새 Tool이 필요하면 notes만 둔다.
- 자동 수정 Agent 정의에는 "설계를 바꿔야만 고칠 수 있으면 고치지 않고 unresolved에 둔다"가 있는지 확인한다. 없으면 입력 설명과 함께 맞춘다(같은 구조의 짝이라 덧붙임이 아니다).

**시험 ($0)**
- `WorkflowTestBase` + `ScriptedChatModel`로 검증 Agent가 예·아니오가 섞인 답을 내게 한다. 확인할 것: 아니오만 자동 수정에 가는지, 예는 자동 수정을 부르지 않고 개발완료 승인 notes에 보이는지, 둘 다 없으면 바로 승인으로 가는지.

### 작업 3: 다시 검증할 범위를 엔진이 고르기

**3-1. 조사 후 보고 (구현 전, $0)**
Sonnet이 저장소와 `f1ba1ca2`의 기록(DB, 작업 폴더)만 읽고 아래를 보고한다. Opus가 보고를 보고 3-2의 방식을 정한다.
1. 확인 대상(행동·예시·회귀 대상)마다 "걸린 파일"을 결정적으로 얻을 수 있는가.
   - 행동 → 태스크아이템(`03-2.taskitems.json`)의 행동 id와 파일 칸
   - 회귀 대상 → 영향 후보 판정 기록의 파일
   - 얻지 못하는 대상이 몇 건인가. 얻지 못하면 늘 LLM으로 보낸다.
2. "지난 검증 뒤 바뀐 파일"은 어디서 얻는가(`step162` `fileChanges`의 `changed`).
3. 2차 검증에서 지난 PASS이고 바뀐 파일과 무관해 빈 답으로 끝난 호출이 몇 건이고 몇 초·얼마였는가. `step35[n]` 이력과 metric으로 센다.
4. 이월한 PASS를 결과에 합치는 장치가 있는가. `mergeByKey`의 carried, `step62` 누적, `step169` "이번 회차 PASS"만 다시 보기.
5. 동작 변화 확인(`step127`)을 바뀐 파일만으로 줄일 수 있는가. 지금은 원본 대비 전체 diff를 본다. 줄일 수 있으면 3-3으로 따로 둔다.

**3-2. 구현 (3-1 보고를 Opus가 승인한 뒤)**
- 대상을 둘로 나눈다.
  - LLM으로 볼 것: 지난 결과가 없음, 지난 결과가 PASS가 아님, 걸린 파일이 바뀐 파일과 겹침, 걸린 파일을 모름.
  - 이월할 것: 지난 PASS이고 걸린 파일을 알며 바뀐 파일과 겹치지 않음.
- 겹침 판단은 기존 범용 Tool로 되는지 먼저 본다. 안 되면 새 범용 Tool 하나를 둔다. 예: 목록의 각 항목이 가진 값 목록과 주어진 값 목록이 겹치는지로 나누는 Tool. 패키지는 기존 목록 Tool 곁에 두고 `@ReplaySafe`(읽기만)를 붙인다.
- `step35`는 LLM으로 볼 것만 forEach 한다. 이월한 것은 지난 결과를 그대로(carried) 결과에 합친다. PASS 다시 보기(`step171`)는 이번 회차 PASS만 보므로 이월분은 자연히 빠진다(3-1의 4로 확인).
- 첫 검증(지난 결과 없음)은 지금과 같이 모두 LLM으로 본다.
- `sm-verifier-agent`의 "지난 PASS이고 바뀐 파일과 무관하면 빈 목록" 설명은 엔진이 거른 뒤에도 남는 경우(걸린 파일을 모름)를 위해 그대로 둔다.

**시험 ($0)**
- 새 Tool 단위 시험. 겹침, 안 겹침, 값 없음은 LLM 쪽으로 보내는지 본다.
- `WorkflowTestBase`: 2회차에 바뀐 파일 하나를 주고, 그 파일에 걸린 대상만 검증 Agent가 불리는지 본다. 이월 PASS가 결과 문서와 개수에 들어가는지도 본다.

### 작업 4: 실제 실행 한 번으로 작업 1~3을 함께 잰다 (OpenRouter 사용)

- **대상(사용자 결정 D1):** 권장은 REQ-20261226-001이 끝난 뒤 그 실행을 'DDL 반영 승인'(step61)까지 되감는 것이다.
  - 되감으면 자동 수정이 쓴 파일이 그 전으로 복원된다(`WorkFlowFileBackups`). 그래서 1차 검증의 조건(B-03 설계 충돌 FAIL)이 다시 생긴다.
  - 그 요청의 최종 개발 결과(자동 수정 반영본)는 되감기 전에 사람이 받아 두어야 한다.
  - 작업 폴더와 소스 경로가 Windows 쪽이라 Windows 엔진(8081)에서 한다. 사용자가 git pull·빌드·재기동한 뒤 진행한다.
- **순서**
  1. 되감기 후 [DDL 반영함]. DDL은 이미 개발 DB에 있다.
  2. 1차 검증. B-03처럼 설계대로인 FAIL은 개발완료 승인 notes로 가는가(작업 2). 코드 실수 FAIL만 자동 수정에 가는가.
  3. 개발완료 승인에서 사람이 [재개발(서버 검증)]을 고르고 B-03 의견을 적는다.
  4. 자동 수정 뒤 다시 검증에서 바뀐 파일에 걸린 대상만 LLM으로 보는가(작업 3, step243). 사람이 재개발을 고른 뒤 첫 검증은 step16이 고친 파일 기록을 비워 모두 본다. 걸린 시간과 비용을 1.3절과 비교한다.
  5. 상한에 걸리지 않고 승인까지 가는가(작업 1).
- **작업 6의 측정 (추가)**: 위 되감기 실행만으로는 작업 6을 잴 수 없다. 재사용 효과는 분석 단계에서 나고, 답은 기능이 들어간 뒤의 실행부터 쌓이기 때문이다. 그래서 측정을 셋으로 나눈다.
  - (가) 위 되감기 실행: 작업 1·2·3·7 (약 $1.6~1.9)
  - (나) 같은 요청의 검토용 분석 한 번: 다시 쓸 답을 쌓는다 (약 $0.5)
  - (다) 입력을 바꾸지 않고 검토용 분석 한 번 더: 판정·따라가 보기가 LLM 없이 끝나고 결과가 (나)와 같은지 (약 $0.1~0.2)
  - (가)가 불합격이면 (나)(다)는 돌리지 않는다.
- **합격 기준**
  - 설계 충돌 FAIL이 자동 수정에 가지 않는다.
  - 자동 수정 뒤 다시 검증의 `step35` 호출 수가 15보다 적고, 이월 PASS(carried)가 결과에 남는다.
  - 2차 바퀴 비용이 $0.9보다 확실히 낮다.
- **불합격이면** 다시 돌리지 않는다. 실패를 분류(엔진/입력/Tool/Workflow 구조/Skill/모델/프롬프트)해 보고하고 사용자와 정한다.

### 작업 6: 같은 입력이면 지난 답을 다시 쓰기 (엔진 공통, 2026-12-26 추가)

**근거 (12-19 이후 sm-workflow 실행 17건, 12-26 LLM 응답 로그 232건)**
- 끝까지 가는 요청은 보통 $4~8이다. REQ-20261226-001은 검토용 분석 세 번(약 $1.4)과 본 실행($3.83)으로 약 $5.2를 썼다.
- 비용 대부분은 출력이고, 출력의 82%가 추론 토큰이다. 입력은 82%가 캐시로 처리돼 줄여도 남는 것이 적다. 그래서 비용은 "같은 일을 몇 번 다시 생각하게 하느냐"가 정한다.
- 같은 일을 다시 생각한 곳: 영향 후보 판정 24건(`sm-impact-judge-agent`)을 검토용 3번과 본 실행 2번 돌려 약 $1.2를 썼다. 시나리오 따라가 보기 5건(`sm-scenario-walk-agent`)도 같은 횟수로 약 $0.35를 썼다. 대부분 입력이 그대로였다.

**설계 방향 (조사 뒤 확정)**
- 엔진이 Agent 호출마다 재사용 열쇠를 남긴다. 열쇠 = Agent 정의 버전 + 풀어 낸 입력 값 + 그 호출이 Tool로 읽은 파일들의 내용 해시. 읽은 파일은 이미 기록된다(`FileAccessRule`, `ReadHistory`).
- 다음 호출의 열쇠가 같으면 LLM을 부르지 않고 지난 답을 쓴다. 하나라도 다르면 늘 새로 부른다.
- 품질이 그대로인 까닭: 입력과 읽은 내용이 같을 때 다시 부르는 것은 같은 문제를 한 번 더 푸는 것일 뿐이다.
- 다시 쓰지 않는 호출
  - DB·테스트 서버·브라우저·분석 서버처럼 그때그때 상태를 보는 Tool을 부른 호출(동작 검증 등. 그쪽은 작업 3이 맡는다)
  - 바깥을 바꾸는 Tool을 부른 호출
  - 실패했거나 계약 검사(`requiredTools` 등)를 못 넘은 답
- 켜고 끄는 설정과 Agent별 제외 설정을 둔다. 다시 쓴 호출은 step 기록과 metric에 "재사용"으로 남겨 사람이 알 수 있게 한다.

**6-1. 조사 후 보고 (구현 전, $0)**
Sonnet이 저장소와 기록만 읽고 보고한다.
1. 지금 sm-workflow의 Agent마다 쓰는 Tool이 "읽은 파일만으로 결과가 정해지는 것"인지, 상태를 보는 Tool이 섞이는지.
   분석 서버(knowledge) Tool은 같은 리비전이면 결과가 같은지 확인하고, 같다면 리비전을 열쇠에 넣어 포함할지 Opus가 정한다.
2. 읽은 파일 기록이 호출 단위로 모이는지, 해시를 언제 잡을지(호출이 끝날 때 읽은 내용 기준).
3. 열쇠와 답을 둘 곳. 실행을 넘어서 쓰려면 DB 테이블이 필요하고, DDL은 사람이 반영한다.
4. REQ-20261226-001 기록으로 셈: 재사용이 있었다면 몇 건, 얼마가 줄었을지.

**6-2. 구현 (6-1 보고를 Opus가 승인한 뒤)**
- 엔진 공통 장치로 둔다(`AgentExecutor` 경로). 특정 Workflow나 Agent 이름을 코드에 두지 않는다.
- 시험($0): 같은 열쇠면 `ScriptedChatModel`이 불리지 않는지, 읽은 파일 하나가 바뀌면 다시 불리는지, 상태를 보는 Tool을 쓴 호출은 남기지 않는지.
- 측정은 작업 4의 실제 실행 한 번에 함께 넣는다(되감기 뒤 다시 도는 구간에서 재사용 건수와 비용). 따로 실행하지 않으므로 OpenRouter 비용은 늘지 않는다.

**기대 효과(추정):** 요청 하나 약 $5.2 → 작업 3과 합쳐 약 $3.3~3.9(25~35% 감소). 현업 질문이 오가 검토용 분석을 여러 번 돌리는 요청일수록 크다.

**하지 않을 것:** 추론 세기 낮추기, 모델 바꾸기, 긴 대화의 앞부분 자르기. 모두 판단 품질을 건드리고, 입력은 이미 캐시로 싸다.

### 작업 7: 테스트 DB 행 잠금에 대기 상한 두기 (결정적, $0, 2026-12-26 추가)

**근거**
- 테스트 드라이버(`resources/testdriver/*.javasrc`)는 연결 하나를 autocommit 끄고 잡고 있다가 끝에 ROLLBACK 한다. 단위별 잠금(`db-lock-wait-seconds: 30`)은 엔진 안의 잠금이다.
- DB 자체의 행 잠금 대기에는 상한이 없다. PostgreSQL·Oracle은 기본으로 끝없이 기다리고 MySQL은 50초를 기다린다.
- 여러 설계자가 같은 개발 DB를 쓰면, 한 테스트 서버가 잡은 행을 다른 서버가 기다리다 화면 시간 초과로 FAIL처럼 보인다. `test-environment` Skill은 드라이버 자신의 잠금 대기 오류만 BLOCKED로 읽는다.

**방향**
- 드라이버가 연결을 잡을 때 DB 종류에 맞게 행 잠금 대기 상한을 건다. 권장 10초, 설정으로 바꿀 수 있게 한다. DB 종류별 문장은 한곳에 모은다.
  - PostgreSQL: `SET lock_timeout`
  - MySQL: `SET SESSION innodb_lock_wait_timeout`
  - Oracle: 세션 단위 설정이 없어 제외한다(지금 동작 유지).
- 상한에 걸린 오류는 드라이버 잠금 대기 오류와 같은 모양의 메시지로 바꿔, Skill이 BLOCKED(환경 문제)로 읽게 한다. Skill 문구를 고쳐야 하는지 먼저 확인한다.

**시험 ($0)**
- 드라이버 단위 시험: 연결을 잡으면 상한 문장이 실행되는지, Oracle에서는 실행하지 않는지, 상한 오류가 BLOCKED 모양으로 바뀌는지.
- 가능하면 로컬 PostgreSQL에서 두 연결로 같은 행을 잡아 10초 뒤 오류가 나는지 본다(시험용 임시 테이블, 끝나면 지움).

### 작업 5: 문서
- `12.definition-api-operations.html`의 sm-workflow 검증 구간 설명, 정의 사본(`sm-agent-defs.js`), 이 계획서의 진행 기록.
- `CLAUDE.md` 문서 표에 이 계획서 한 줄(이미 넣음).

## 5. 사용자 결정

| 항목 | 내용 | 권장 |
|---|---|---|
| D1 측정 대상 | REQ-20261226-001 실행을 끝난 뒤 되감기 / 새 요청으로 처음부터 | 되감기. 새 요청은 분석·설계까지 다시 돌아 약 $2 더 든다 |
| D2 설계 충돌을 어디로 | 개발완료 승인 notes(+가능하면 결정 필요 사항) / 설계 승인으로 되돌림 | 개발완료 승인. [설계 수정]이 이미 거기 있다 |
| D3 3-2의 방식 | 3-1 보고 뒤 Opus가 제안하고 사용자가 정한다 | - |

## 6. 시간과 비용 (Opus가 직접 구현할 때)

| 순서 | 작업 | 예상 시간 | 예상 비용 (OpenRouter) |
|---|---|---|---|
| 1 | 전체 실행 상한을 100에서 300으로 | 10분 | $0 |
| 2 | 자동 수정 전에 FAIL 원인 가르기 | 2시간 | $0 |
| 3 | 테스트 DB 행 잠금에 대기 상한 | 2~2.5시간 | $0 |
| 4 | 같은 입력이면 지난 답 다시 쓰기 (조사 + 구현) | 3~3.5시간 | $0 |
| 5 | 다시 검증할 범위를 엔진이 고르기 (조사 + 구현) | 3~4시간 | $0 |
| 6 | 실제 실행으로 효과 측정 (가)(나)(다) | 1.5~2시간 | $2.2~2.6 |
| 7 | 문서 반영 | 30분 | $0 |
| | 합계 | 약 12~14.5시간 | 약 $2.2~2.6 (다시 재면 최대 $3.8) |

Claude 쪽은 구독 사용량이라 달러로 잡지 않는다.

## 7. 진행 기록

- 2026-12-26: 사용자 지시로 이번 구현은 Sonnet 하위 Agent가 아니라 Opus(계획 작성자)가 직접 한다. 순서는 작업 1 → 2 → 7(테스트 DB 행 잠금 상한, 추가 예정) → 6 → 3 → 4 → 5로 바꿀 예정이다. 착수는 사용자 지시를 기다린다.
- 2026-12-26: 작업 이름을 [튜닝-1226]으로 정함. 0장(이어서 할 때)과 작업 7을 넣고, 시간·비용 표를 Opus 직접 구현 기준으로 고침. 사용자 지시로 착수. 다음 할 일: 작업 1.
- 2026-12-26 작업 1 끝: `sm-workflow.yml` `settings.maxIterations` 100→300, 4.35.0 이력 주석. 문서 `Z01.dstone-ai-engine-sm-workflow.html` 두 곳과 생성 스크립트 `docs/zz.script/dstone-ai-engine/gen12/pages.py` 한 곳을 고침. `DefinitionBootTest`(1), `SmVerifyLoopTest`(27) 통과. 다음 할 일: 작업 2(먼저 step34·step36·step191·step19 정의와 sm-verifier-agent·sm-auto-fix-agent의 입출력 확인).
- 2026-12-26 작업 2 끝.
  - `sm-workflow.yml` 4.36.0: step240(`filterList`, FAIL이면서 `designFollowed`가 예가 아닌 것 → `fixTargets`), step241(`checkData` none 규칙, 설계대로인 FAIL → `designConflicts.notices`)을 문서 step(step188~194) 뒤, step36 앞에 둠. step188~194의 next/onFailure를 step36 → step240으로. step36은 `fixTargets`를 봄. step34의 `verification`은 `fixTargets`. step19 notes 맨 앞에 설계 충돌 줄. state에 `fixTargets`, `designConflicts`. layout에 두 노드와 구간(판정 정리)을 더함.
  - D2는 권장대로 개발완료 승인 notes로 정함. 결정 필요 사항(`syncDecisions`)에는 올리지 않음: 그 목록은 설계 단계의 결정 원장이고, 개발완료 승인에 이미 [설계 수정]·[요구사항 수정]이 있어 새 Tool 없이 길이 닫힌다.
  - `sm-verifier-agent` 4.8.0: 출력에 `designFollowed?(예, 아니오, 모름)`, `designRef?`. [판정]의 FAIL 줄이 "개발 결과를 고치면 되는 것"이라 설계 충돌과 어긋나서, 설계 변경과 견줘 두 칸을 적는 문장으로 바꿈.
  - `sm-auto-fix-agent` 3.1.0: verification 설명(고칠 FAIL만 옴), 짝 규칙 "설계 원본에 적힌 결정을 다르게 바꿔야만 맞출 수 있으면 고치지 않고 unresolved"(DDL 규칙과 겹치지 않게 DB는 뺌).
  - 시험: `SmVerifyLoopTest` 29건(새 2건: 설계대로인 FAIL만 남으면 승인 화면, 아니오·칸 없음만 자동 수정 프롬프트에 감), sm 시험 252건, `DefinitionBootTest` 통과.
  - 문서: `gen12/text_steps.py`에 step240·241·36·34와 빠져 있던 step239 설명, `gen12/pages.py`에 `attachByKey` 설명, `gen12/base.html` 상한 300. `gen12.py`·`gen_agent_defs.py`로 Z01과 `sm-agent-defs.js`를 다시 만듦.
  - 다음 할 일: 작업 7(테스트 드라이버 `resources/testdriver/*.javasrc`, `Holder`의 연결 잡는 곳, `test-environment` Skill의 BLOCKED 문구 확인부터).
- 2026-12-26 작업 7 끝.
  - `resources/testdriver/.../Holder.javasrc`: 물리 연결을 열 때 autocommit을 끄기 전에 `applyRowLockTimeout`(PostgreSQL `SET lock_timeout`, MySQL·MariaDB `SET SESSION innodb_lock_wait_timeout`, Oracle·그 밖은 걸지 않음. DB 종류는 `getDatabaseProductName`). 앱 문장(StatementHandler)과 엔진의 조회·쓰기 창구의 오류는 `explainRowLock`이 55P03·1205를 "dstone 테스트 DB … (행 잠금 대기)" 글로 바꿈(SQLState·오류 번호·cause는 그대로).
  - `TestServerService.startProcess`: `-Ddstone.testdriver.rowLockTimeoutSeconds` 넘김. `application.yml` `db-row-lock-timeout-seconds: 10`(0이면 끔).
  - Skill `test-environment`: 잠금 대기 줄의 원인에 행 잠금을 더함(판정 줄은 그대로 BLOCKED).
  - 시험: 새 `TestDriverRowLockTest` 2건, `TestDriverWriteTest`, `DefinitionBootTest` 통과. PostgreSQL에서 `SET lock_timeout = '10s'` 문장 확인. 두 연결로 같은 행을 잡는 실제 시험은 개발 DB에 표를 만들어야 해서 하지 않음(오류 코드 판정은 단위 시험으로 봄).
  - 문서: `12.definition-api-operations.html` 테스트 드라이버 절과 설정 표.
  - 다음 할 일: 작업 6-1 조사(AgentExecutor의 호출 경로, 읽은 파일 기록 `FileAccessRule`·`ReadHistory`, sm-workflow Agent별 Tool 성격, 저장 위치).
- 2026-12-26 작업 6-1 조사 결과(설계를 고침).
  - 열쇠를 "읽은 파일의 해시"로 잡으면 모자란다. 대상 Agent는 폴더 전체를 찾는 `searchInFiles`와 분석 서버 Tool(`knowledge*`)을 쓴다. `ReadHistory`는 파일 읽기 Tool만 적는다.
  - 고친 설계: 열쇠 = Agent id·version·모델 + 시스템 프롬프트(입력을 채운 것) + 사용자 메시지 + 붙은 Tool 이름 + **같은 실행·같은 step 안에서 같은 열쇠의 몇 번째 호출인가**.
    기록 = 답 + 그 호출이 부른 Tool의 차례(이름, 인자, 결과 해시). 재사용 = 기록된 Tool을 같은 포장(감시 장치 포함)으로 차례대로 다시 실행해 결과가 모두 같을 때만 지난 답을 쓴다. 하나라도 다르면 늘 새로 부른다.
  - 몇 번째 호출인지를 넣는 까닭: 영향 후보 판정(step165·step100)은 같은 후보를 일부러 세 번 따로 판정해 모은다. 몇 번째인지 없이 다시 쓰면 세 판정이 같아져 판정의 다양성이 사라진다(품질 저하). 첫째 호출은 지난번 첫째 답, 둘째는 둘째 답을 쓴다.
  - 기록하지 않는 호출: Tool 하나라도 `@ReplaySafe`가 없거나 write 인자가 있음(MCP·브라우저·DB 쓰기·recordItem 등), preTools가 있는 Agent, Sub Agent를 부름, 대화 기억(conversationId)·이미지가 있음, 첫 시도가 아님(다시 부르기·salvage).
  - 대상 Agent의 Tool은 모두 `@ReplaySafe`이고 write가 없다: `sm-impact-judge-agent`(readFileLines, searchInFiles, knowledgeCallers·Callees·TableUsage), `sm-scenario-walk-agent`(knowledgeSearch·FindMethods 등), `sm-side-effect-check-agent`(readFileLines, searchInFiles, isFileExist). `sm-analyze-impact-agent`는 recordItem 등 쓰기가 있어 기록하지 않는다.
  - 저장: DDL을 피하려고 엔진 작업 폴더 아래 파일(Agent별 폴더, 열쇠 해시 파일). 엔진이 여러 대면 대마다 따로 쌓인다(같은 DB를 써도). 오래된 기록은 지운다.
- 2026-12-26 작업 6-2 구현(전체 시험 결과 확인 전).
  - 새 `runtime/agent/AnswerReuse.java`(열쇠·몇 번째 호출·파일 기록·keep-days, `RecordingCallback`, `Trace`). `ReplayGate.readOnly(toolName)` 추가.
  - `AgentExecutor.call()`: 대상이면 `reuseCheck()`가 시험용 요청(probe)을 만들어 지난 Tool을 다시 실행하고 결과가 모두 같으면 지난 답을 돌려줌(LLM 안 부름, trace에 role "reuse"로 남김). 아니면 첫 시도의 Tool 호출을 적어 성공한 답을 저장. probe는 보낸 글·호출 지표를 남기지 않음.
  - 대상: Agent가 쓸 수 있는 Tool이 모두 읽기 전용(Skill 포함)이고 preTools·Sub Agent·대화 기억·이미지·추가 Tool이 없으며 Workflow step 안(재현 테스트 아님).
  - 설정 `dstone.ai.agent.reuse.{enabled: true, dir, keep-days: 30, exclude-agents}`(application.yml). 시험 전체는 `WorkflowTestBase`에서 끔.
  - 시험: 새 `AnswerReuseTest` 3건 통과(다른 실행에서 같은 입력이면 LLM 없이 세 판정이 지난 세 답, 읽은 파일이 바뀌면 그 판정만 새로, 입력이 바뀌면 모두 새로). step100은 forEach를 함께 돌려 차례는 정해지지 않음(세 답의 묶음은 그대로).
  - 다음 할 일: 전체 시험 결과 확인 → 문서(12번 문서 엔진 설정·features 문서) → 작업 3-1 조사.
  - 전체 시험 899건 통과(실패 0, 건너뜀 5).
- 2026-12-26 작업 6 문서: `ai-engine-features.md` 끝에 Answer reuse 절, `12.definition-api-operations.html` 엔진 설정 표, CLAUDE.md 문서 표. 다음 할 일: 작업 3-1 조사.
- 2026-12-26 작업 3-1 조사(REQ-20261226-001 실패 실행).
  - 지금: 자동 수정 뒤 다시 검증하면 step35가 확인 대상 15개(행동 8 + 회귀 7)를 모두 다시 돈다. step35 한 호출 평균 31초, 입력 32만·출력 9천 토큰(30호출 922초, 입력 973만).
  - 고친 파일: 둘째 바퀴 4개(RemitApprove.vue, ContractService.java, IncomeController.java, PaymentService.java), 셋째 바퀴 1개(PayCycleChange.vue).
  - 태스크아이템의 files는 빠짐이 있다(PayCycleChange.vue가 어느 항목에도 없음). 설계 원본 `changes[].file`·`behaviors`는 25개 모두 있고 PayCycleChange.vue → B-07도 있다 → 행동 고르기는 설계 원본으로.
  - 검증 결과(evidence 등)에는 파일 이름이 거의 없다(24건 중 2건) → 결과 글로 맞추는 방식은 못 씀.
  - 회귀 대상은 영향도 판정 기록(item.brief 등)에 닿은 파일 이름이 있다. 둘째 바퀴 7개 모두, 셋째 바퀴 C-01·C-09만 걸림.
  - 대입: 둘째 바퀴 15 → 12(B-02·B-06·B-08 이어받기), 셋째 바퀴 15 → 3(B-07, 회귀-C-01, 회귀-C-09). 셋째 바퀴에서 약 6분, 입력 약 390만 토큰 절약.
  - D3 선택지: (가) 설계 원본 연결 + 회귀 기록 이름 + 지난 FAIL·BLOCKED는 늘 + 어디에도 안 걸린 파일·DDL이 바뀌면 전부(권장), (나) 지난 FAIL·BLOCKED만 다시, (다) 지금처럼 전부.
  - 구현 모양(가): 새 범용 Tool(목록 항목마다 연결된 열쇠가 바뀐 것에 걸리는지 고르기) + step186 뒤에 고르기 step, 고르지 않은 항목은 step62 mergeByKey가 지난 결과를 이어받음(carried). 첫 검증과 사람이 재개발한 뒤는 전부.
- 2026-12-26 D3 사용자 결정: (가) 고친 파일로 고르기.
- 2026-12-26 작업 3-2 구현(sm-workflow 4.37.0).
  - 새 범용 Tool `pickTouched`(`tools/data/DataTool`·`DataLogic`): links(파일↔id)·mentionFields(파일 이름)·recheck(지난 결과 없음/통과 아님)로 고르고, changed가 비었거나 어디에도 안 걸린 파일이 있으면 모두 돌려줌. changed는 빈 글자(`${…:}`)도 받음.
  - 정의: step239 → step242(설계 원본 다시 읽기, readJson → designData) → step243(pickTouched, links = designData.changes file/behaviors, mentionFields = target.brief·evidence·title, recheck = previous의 result가 PASS 아님) → step35. step16(개발 다시)이 fixChanges를 비움. 13-5~13-8 이름을 13-7~13-10으로 밀어 냄. 레이아웃 노드 두 개 추가.
  - 시험: `DataLogicPickTouchedTest` 4건, `SmVerifyLoopTest` 31건(새 2건: 고친 파일에 걸린 항목만, 개발 다시 하면 기록 비움) 통과.
  - 문서: gen12 text_steps(step242, 243)·pages(pickTouched) → Z01 다시 생성, 12번 문서 Tool 표에 pickTouched.
  - 다음 할 일: 전체 시험 확인 → 작업 4 측정 준비(사용자가 Windows 8081 엔진 pull·빌드·재기동).
  - 전체 시험 905건 통과(실패 0, 건너뜀 5). 다음 할 일: 사용자 허락 받아 커밋·푸시 → Windows 8081 pull·빌드·재기동 → 작업 4 측정 (가).
- 2026-12-26 커밋·푸시 9c47e8e2(사용자 허락). 다음 할 일: 사용자가 Windows 8081 pull·빌드·재기동 → 작업 4 측정 (가) REQ-20261226-001을 'DDL 반영 승인'까지 되감기(그 전에 최종 개발 결과 받아 두기).
- 2026-12-26 19:00 작업 4 (가) 진행 상황(이어서 할 때 여기부터).
  - Windows 엔진 조작은 WSL에서 cmd.exe/powershell.exe로 한다(사용자 허락). 빌드: `cmd.exe /c "cd /d D:\AppHome\framework\dstone\dstone-ai-engine && mvn -q -o clean package -DskipTests"`, 기동: powershell `Start-Process cmd.exe /c startApp.bat -WorkingDirectory ...\bin -WindowStyle Hidden`, 중지: `stopApp.bat`. D: 클론의 수정 표시는 줄바꿈 차이뿐(pull 막히면 `git diff --ignore-cr-at-eol`로 확인 뒤 그 파일만 checkout).
  - 로그인: scratchpad의 login-dev1.json·login-admin.json으로 `/console/login`(쿠키 cj-*.txt). 비밀번호는 출력하지 않는다.
  - 백업: 되감기 전 요청 폴더 → `/app/dstone/temp/tuning-1226/REQ-20261226-001-before-rewind`.
  - 1차 시도: 본 실행 f1ba1ca2를 step61로 되감기(clearState, latestDefinition, 정의 묶음 7ef8f42c594f77c9) → [DDL 반영함] → 테스트 서버 기동 실패(엔진을 startApp.bat으로 띄워 SPRING_PROFILES_ACTIVE='-Dspring.profiles.active=local'을 대상 앱이 물려받음, 환경 문제) → 자동 수정으로 감 → PAUSED로 멈춤(19:07).
  - 고침 343d84ba: TestServerService가 SPRING_ 환경 변수를 빼고, startApp.bat 세 개의 변수 이름을 PROFILE_OPTS로. Windows pull·빌드 끝, 엔진 다시 기동 중.
  - 다음 할 일: 엔진 기동 확인 → f1ba1ca2를 다시 step61로 되감기(clearState, latestDefinition) → dev1로 [DDL 반영함] → 진행 지켜보기. 1차 시도의 자동 수정 비용은 측정에서 뺀다.
  - 따로 볼 것: 환경 탓인 기동 실패(프로필 값 오류)를 기동 실패 판정(step30)이 '개발 결과 탓'으로 보내 자동 수정이 돌았다.
- 2026-12-26 19:44 측정 (가) 2차 시도 시작. bat 문제 두 가지 더 고침: 한글 rem 줄 제거(528d489f), .gitattributes에 *.bat CRLF(ae5665a5). Windows 엔진은 WMI(Invoke-CimMethod Win32_Process Create)로 띄워야 WSL 호출이 끝나도 살아 있다.
  - f1ba1ca2를 step61로 다시 되감기(clearState, latestDefinition, 묶음 7ef8f42c594f77c9) → dev1 [DDL 반영함] 19:44:55. 측정 구간은 step history id 19475 뒤부터. 테스트 서버 기동 정상.
- 2026-12-26 20:08 (가) 2차 시도 결과: 첫 검증 FAIL 2(B-07, B-07-예1), BLOCKED 2(B-03, B-03-예4). B-07은 원인이 화면 코드(PayCycleChange.vue save()에 catch 없음)인데 검증 Agent가 서버 설계 항목(CH-12)과 견줘 designFollowed 예 → 자동 수정 안 함(지난번엔 자동 수정이 88초에 고침). 분류: 정의(질문 문구가 "설계대로인가"라 기능 전체로 읽힘).
  - 고침 fce71cc5(sm-workflow 4.38.0, sm-verifier-agent 4.9.0, sm-auto-fix-agent 3.1.1): 칸을 designChange(기준을 맞추려면 설계 원본에 적힌 것을 바꿔야 하는가: 필요/불필요/모름)로. 원인 코드 위치를 먼저 적게 함.
  - 3차 시도 20:12: 다시 step61로 되감기(묶음 0916acea0979e461) → [DDL 반영함]. 측정 구간은 history id 19561 뒤.
- 2026-12-26 20:23 (가) 3차 시도 결과: FAIL 0, BLOCKED 1 → 개발완료 승인에서 대기. 측정으로 쓸 수 없다(측정 중단, 사용자 판단 대기).
  - 되감기 조건이 깨끗하지 않았다: clearState는 "그 step 뒤에서 처음 저장한 이름"만 지운다. verificationAll은 원래 실행의 첫 검증에서 처음 저장돼 남았고, 앞 시도들의 판정이 carried로 이어졌다. 검증 Agent는 2.5.0부터 지난 PASS는 다시 열지 않으므로 step35 15건 중 13건이 몇 초 만에 빈 답.
  - B-07: 순서표 줄 실행(`sm-scenario-line-agent`)이 "콘솔에만 오류, 화면 문구 없음"을 PASS로 적었고, 순서표 판정이 앞서 B-07이 PASS가 됨(지난 실행에선 FAIL). 기존부터 있던 판정 품질 문제(분류: Agent 판정, 따로 논의).
  - B-07 원인 파일 PayCycleChange.vue는 원래 실행의 자동 수정이 만든 것이라 되감기로 지워졌다(dev-resources에 없음, 원본 앱의 화면 그대로).
  - 오늘 측정 토큰(누적 metric의 증가분, 대략): 입력 약 1,300만, 출력 약 58만. 비용 추정 약 $1.5~2(정확한 값은 OpenRouter 기록).
- 2026-12-26 사용자 결정: 측정은 다음 실제 요청에서 잰다. B-07 판정 문제는 원인 조사 후 보고.
  - 조사: 줄 실행(`sm-scenario-line-agent`)의 observed는 "콘솔에 'Error: (기대 문구)'가 표시, 화면에는 문구 없음"인데 matched=true. PASS 다시 보기(`sm-verdict-review-agent`, step171)도 keep. 리뷰 규칙 2("기대 결과를 직접 본 관측이 없다")가 있는데도 기대 문구가 글자로 들어 있어 넘어갔다. 분류: 정의 빈틈("표시된다"의 관측이 무엇인지 정해 두지 않음) + 모델 판정.
  - 작업 5 문서: ai-engine-history에 4.35~4.38 항목.
- 2026-12-26 B-07 판정 문제 (가) 구조로 막기 구현: sm-workflow 4.39.0, `sm-scenario-line-agent` 1.9.0(otherObserved), `judgeLines` quotesOnScreen(따옴표 문구가 observed에 없으면 그 줄 BLOCKED → omitBlocked로 동작 검증에 맡김). 시험 132건 통과, 지난 줄 답 7개 대입에서 오탐 없음. 효과 확인은 다음 실제 요청(측정과 함께).
- 2026-12-26 361ee4d6 Windows 반영(pull·빌드·8081 기동). D: 클론 pull은 scratchpad winpull.sh(줄바꿈만 다른 파일을 되돌린 뒤 pull)로. 남은 일: 다음 실제 요청에서 측정(작업 1~3·6·7과 줄 판정 4.39.0 효과).
- 2026-12-26 밤 측정(REQ-20261226-002 만기 자동 갱신, testVueApp, 정답표는 AI에 주지 않음). 검토 2회 + 본 실행 1회(98분, LLM 131회, 입력 42.8M·출력 1.29M, 검토 포함 합계 약 47M·1.47M).
  - 작업 2(FAIL 가르기) 확인: 첫 검증 B-02(화면 표시 누락, 설계에 없음)와 마지막 B-03-예1(예시 기대값이 설계 의도와 다름)이 designChange=필요로 자동 수정을 건너뛰고 승인 화면에 올라옴(step241 notice).
  - 작업 3(다시 볼 범위): 사람이 고른 재개발 뒤라 fixChanges가 비어 10건 모두 다시 봄(설계대로). 자동 수정 뒤 좁히기는 이번에 자동 수정이 끝까지 못 가 측정 못 함.
  - 작업 4(지난 답 재사용): 검토 2회째 1건, 본 실행 1건만 적중. 두 번째 검토는 step84(이어받은 요구 명세 맞춤)로 입력이 달라지고, 토큰의 66%인 sm-verifier-agent는 브라우저 Tool이라 대상이 아님. SM에서는 효과가 작다.
  - 줄 판정(4.39.0): 화면 밖 문구로 PASS된 줄 없음(해당 사례가 안 나와 효과 미확정).
  - 새 결함: [설계 수정] → 설계 승인 → step16(09-2-기존개발디렉토리초기화)이 dev-resources를 지우는데 03-2.taskitems.json의 status '완료'는 남아, sm-developer-agent가 새 CH-21만 만들고 나머지를 건너뜀(36초) → FAIL 1→5. 자동 수정(step34)은 browser_navigate 같은 인자 20번 반복으로 중단되었으나 파일은 되살림. 사용자 결정 대기: 폴더를 지울 때 태스크아이템 status·note도 비우기(권장) / 설계 수정 뒤 폴더를 지우지 않기.
  - 정답표 대비: 만기상환 분기·영업일 시작일·기준금리·송금 집계는 짚음. 판매기간 끝난 상품, 누진 누적·해지 조건, 상태 코드와 계약조회·해지관리 화면은 영향도·설계 모두 놓침.
- 2026-12-27 4.40.0 설계 수정 뒤 재개발 결함 수정(step244 clearItemFields, 사용자 결정). 시험 통과 후 커밋·Windows 반영.
- 2026-12-27 모델 비교(qwen/qwen4-35b-a3b, fp8 provider 고정, REQ-20261227-001 같은 시나리오): 비용 약 $1.9(검토 $0.05 + 본 실행 $1.86), 본 실행 4시간 40분에도 끝나지 않음(재개발 1회 뒤 FAIL 1: 만기일 하루 늦음). 요구사항 과잉 추정 5건, 한자 섞임, 결정 항목 12개(기준선 1개). 검증 Agent 라운드 2,384(기준선 598). 결론: 품질 탈락, 모델은 사용자 결정. provider 고정을 위해 `ConfigChatClient.openAiExtraBodyListPostProcessor`(29d8a1fe)로 extra-body 목록 바인딩을 고침.
- 2026-12-27 라운드 구조 분석(실행 로그 `AgentCallStatsAdvisor` 줄, 12-22·12-24 sm-workflow와 12-25 검출 목록 일괄 조치, 크레딧 0): 매 라운드 다시 보내는 같은 앞부분이 입력의 54~70%, Tool 하나만 부른 라운드 43~57%, 출력 중 생각 81~85%. 엔진은 앞부분을 바꾸지 않게 이미 만들어져 있고(ReasoningStrip·Compaction·SnapshotTrim), 캐시가 안 맞은 원인은 OpenRouter가 provider를 흩은 것(기준선 캐시 적중 약 11%, provider 고정한 qwen4는 약 95%). 다음 할 일: 모델·provider 순서 사용자 결정 → 라운드 줄에 캐시 읽은 토큰 추가 → 검토용 분석 1회로 적중 확인. 효과 작음으로 하지 않을 것: 단일 라운드 합치기(11~12%), 안 쓰는 Tool 정의 빼기(Tool 정의의 17%), 생각 줄이기(품질 위험).
- 2026-12-27 캐시 확인(REQ-20261227-002 검토용 분석 272fc37d, qwen3.8, order near-ai 맨 앞, 라운드 줄 캐시 기록 dfc3892b): 입력 2.68M 중 캐시 2.24M(84%), 비용 $0.324(Near AI 단가로 계산한 값 $0.327과 맞음, 캐시 없으면 $0.376). 그러나 걸린 시간 15분 31초(기준선 1737823f 6분 52초, LLM 1,744초 대 688초). 응답 조회 결과 이번은 모두 Near AI, 기준선은 Wafer·Reka·Inferact·ModelRun 등에 흩어짐. provider별 출력 속도 시험(입력 약 4K, 출력 1,500, 2회씩): Wafer 288, Reka 216, Tenstorrent 163, PrimeIntellect 146, DeepInfra 137, Near AI 95, Chutes 85 토큰/초. 본 실행 한 번(입력 42.8M, 캐시 84%, 출력 1.29M) 어림 비용: Near AI $2.7, Chutes $3.3, Tenstorrent $4.3, Wafer $4.7, Reka $4.7, DeepInfra $4.8. OpenRouter에서는 시간이 출력 속도로 정해지고 캐시는 비용만 줄인다. 순서는 사용자 결정 대기.
