# 반복 평가 · 학습 · 진화 진행 기록

설계: `.claude/docs/ai-engine-improve.md`. 세션을 시작하면 이 파일부터 읽고, 작업 단위를 마칠 때마다 고친다(설계 12장).

## 지금 상태

- **당분간 중지(2026-12-12 사용자 결정).** 사용자가 다시 하자고 할 때만 이어 한다.
- 마지막 갱신: 2026-12-12 (M3-1 코드 커밋 `cfdba097`, 사용자 요청으로 중지)
- 다음 할 일: M3-1 확인 마저 하기 — react-I2 2·3회차 실패 분석(`POST /console/management/improve/runs/e7a94437-…/analyze`, body {taskId, round}). 그 뒤 M3-2(실패 기록 화면)
- 하던 일(끊긴 경우): 분석 2건을 8181 사본에서 돌리다 중지(두 실행은 FAILED). 8081 엔진은 옛 jar를 열어 둔 채 도는데 `target/*.jar`가 지워져, 다시 띄우려면 `mvn package`부터(다른 세션의 작업 중인 코드가 끝난 뒤에). 남은 것: N4 3회차, 사람 확인 항목 판정, M2-3b 옛 결과 재채점과 `/app/testRuns`·`/app/testScenarios` 삭제(사용자에게 물을 것)
- 결정 대기: 설계 13장 두 건(기본값으로 진행 가능)

## 지킬 것 (설계 12.1)

- 다른 작업과 같은 `/app/dstone` `main`에서 한다. 세션을 끝낼 때 미커밋 변경을 남기지 않고, 이 작업의 파일만 골라 커밋한다.
- M1 기간에는 다른 작업에서 엔진 Java를 고치지 않는다(정의 파일은 괜찮음).
- 평가 DB는 `testReact`, `testVue`를 그대로 쓴다. 대상 앱 DB는 어떻게 해도 상관없다(사용자). 평가 중에는 무거운 빌드·서버를 함께 띄우지 않는다.

## 작업 단위

체크는 커밋까지 끝났을 때만 한다. 커밋 해시를 함께 적는다.

### M0 기준점
- [x] M0-1 기준점 확인 (기준 커밋 `06219f72`, 테스트 463건 실패·오류 0, 건너뜀 43). 12-12 미커밋이던 작업(`ToolCallLog`, `RepeatCallGuardCallback`, `sm-verifier-agent` 3.3.0 등)은 다른 세션에서 `06219f72`로 이미 커밋됨. 남은 일: 그 커밋 기준으로 `mvn test -DskipTests=false` 통과 확인, 기준 커밋 해시를 여기에 적기

### M1 정의 묶음 · 지표 (끝나면 Opus 리뷰)
- [x] M1-1 (커밋은 아래 기록) 테이블 3개 + `AI_WORKFLOW_EXECUTION.DEFINITION_SET_ID`, `DefinitionSet`·`DefinitionSets`(build/get/publish/current), 기동 시 BOOT 묶음 저장. 기준: 단위 테스트(같은 내용 → 같은 id, DB에서 다시 만들기)
- [x] M1-2 (커밋은 아래 기록) 실행이 묶음을 쓰게 바꾸기(WorkFlowExecutionService 등 설계 4.1 표 전부). 기준: 4.3의 1~4번 테스트
- [x] M1-3 (커밋은 아래 기록) `AI_WORKFLOW_EXECUTION_METRIC`, `ExecutionMetrics`, 가드 횟수, 실행 관리 화면에 토큰. 기준: 4.3의 5번 테스트 + sm-workflow 실제 1회
- [x] M1-R Opus 리뷰 (커밋은 아래 기록)

### M2 반복 평가 (M2-2 끝나면 Opus 리뷰)
- [x] M2-1a (커밋은 아래 기록) 테이블(5.2), DAO, 확인 항목 해석기(5.3) + 단위 테스트
- [x] M2-1b (커밋은 아래 기록) 메뉴 SQL, 평가 과제 화면. **[기준 리비전에서 돌려 보기]는 M2-2a 뒤로 미룸**(테스트 서버 기동이 `TestServerService`에 걸려 있음) → M2-2b 목록에 더함
- [x] M2-2a (커밋은 아래 기록) `TestServerService` 분리(Tool 동작 불변), sm-workflow 리비전 절 + `resolveProjectRevision(revision)`
- [x] M2-2b (커밋은 아래 기록) `BenchRunner`(초기화·제출·승인 정책·채점·이어서 돌리기·토큰 상한) + 평가 과제 화면의 [기준 리비전에서 돌려 보기](LLM 없이 기준 리비전 그대로 채점, 인수 항목이 통과하면 "변별력 없음" 표시) + `CheckSql`(평가 DB)·`CheckBuild`(화면 빌드) 구현 + 승인 정책 찾기(VISIT, 과제별 덮어쓰기)
- [x] M2-2c (커밋은 아래 기록) 반복 평가 화면(진행 표, 사람 확인 판정, 두 평가 비교)
- [x] M2-R (커밋은 아래 기록) Opus 리뷰 (정답 격리, DB 초기화 안전장치)
- [ ] M2-3a 이관 입력(testReactApp, testVueApp. 스크립트는 `/app/dstone/temp/`)
- [ ] M2-3b 옛 결과 3건 재채점 = `채점.md` 확인 → **사용자에게 묻고** `/app/testRuns`, `/app/testScenarios` 삭제

### 기준선
- [x] B-1 (평가 a72d4120, 아래 기록) 1과제 1회 실측: 입력 3.6M·출력 76K 토큰, 11분
- [x] B-2 핵심 6과제 × 3회 (평가 e7a94437, 17/18회차, 아래 "B-2 결과")

### M3 실패 분석 (분류 20건 뒤 Opus 확인)
- [ ] M3-1 테이블, 분류 코드 초기값, 실패 분석 Workflow·Agent·Skill, 증거 검사 Tool
- [ ] M3-2 실패 기록 화면(사람 분류 칸, 맞춤 비율)
- [ ] M3-R 20건 분류 비교 후 Opus 확인

### M4 학습
- [ ] M4-1 학습 항목 테이블, 후보 생성 Workflow, Java 검사(근거·기대값 누출·중복)
- [ ] M4-2 검증 평가, 판정, 가상 Skill 반영, 만료
- [ ] M4-3 학습 기록 화면, N2로 끝까지 한 번

### M5 진화 (끝나면 Opus 리뷰)
- [ ] M5-1 후보 테이블, 진화 Workflow·Agent, `CandidateGuard`
- [ ] M5-2 재현테스트 거르기, 비교 평가, 판정, 보고
- [ ] M5-3 개선 후보 화면, 승격·되돌리기·STALE
- [ ] M5-R Opus 리뷰

### 마무리
- [ ] 문서: `docs/05` 엔진개선 절, 설계 문서를 구현 결과에 맞게 고침, `CLAUDE.md` 한 줄, 진행 기록은 요약만 남기고 정리

## B-2 결과 (2026-12-12, 평가 e7a94437, react, 모든 Agent qwen3.8-27b)

토큰 합계 약 83M(상한 80M을 넘겨 N4 3회차 건너뜀). 값은 고친 채점기로 다시 채점한 것이다.

| 과제 | 회차 | 회귀(62) | 인수(자동) | 평균 토큰·시간 | 비고 |
|---|---|---|---|---|---|
| I1 법인 세율 | 3 | 62·62·62 | 1/1 | 4.3M·11분 | 자동은 화면 빌드뿐, 사람 확인 2건 |
| I2 예치이자 | 3 | 61·60·54 | 3/4 | 11.8M·20분 | 06 항목이 3회 모두 안 나옴, 회귀도 깨짐 |
| I4 최소 잔여구좌 | 3 | 62·62·62 | 6/6 | 1.8M·6분 | 사람 확인 1건 |
| I6 12/31 휴무 | 3 | 62·62·62 | 3/3 | 0.7M·5분 | DDL 문서 SQL은 채점 때 반영(승인 안 뜸) |
| N1 고객별 합계 | 3 | 62·62·62 | 1/1 | 3.2M·8분 | 자동은 화면 빌드뿐 |
| N4 휴일 등록 | 2 | 62·62 | 1/1 | 9.1M·18분 | 자동은 화면 빌드뿐 |

- 엔진의 자체 판정은 채점과 어긋남: I2 1회차는 자체 PASS 5건·FAIL 0인데 인수 실패 1건에 회귀도 깨짐. M3·M5에서 자체 판정을 성공 근거로 쓰지 말 것.
- 변별력: I1·N1·N4는 자동 항목이 화면 빌드뿐이라 사람 판정 전에는 성공률을 말할 수 없음.
- 이 18회차는 Agent의 `test-…` 조회가 커밋된 데이터만 보던 엔진으로 돌았다(`ff160e88`에서 고침). 이후 평가와 비교할 때 감안한다.
- 회귀에서 깨진 I2 항목: S2 월 산출 3건(19~21), S3 산출 4건(35~38), S4 일부해지 미리보기(47).

## 기록

(작업 단위를 마칠 때마다 날짜, 단위, 커밋, 메모를 한 줄씩 아래에 더한다.)

- 2026-12-12 M0-1: 기준 `06219f72`에서 `mvn test -DskipTests=false` 통과(463건, 건너뜀 43은 LLM 호출 테스트). 8081 실행 중이라 package 없이 test만 돌림.
- 2026-12-12 M1-1: 테이블 3개와 `DEFINITION_SET_ID` 열을 개발 DB(`dstone_ai`)에 직접 반영함(`05-upgrade-definition-set-…sql`, 새 DB용은 02 끝에 같은 내용). `runtime.definitionset`(`DefinitionSet`, `DefinitionSets`, `DefinitionSetStore`) + `sqlmap/definitionset/DefinitionSetDao.xml`. 기동 시 BOOT 묶음 저장(DB 실패는 경고만, 메모리에 둠). 테스트 473건 통과(건너뜀 44). 실제 DB SQL은 `DefinitionSetStoreDbTest`(옵트인: `-Ddstone.ai.test.realdb=true -Ddstone.ai.test.realdb.password=…`)로 1회 확인.
  - 설계와 다른 점: 256KB 넘는 파일은 해시만이 아니라 묶음에서 아예 뺌(경고). 묶음 파일은 `{APP_HOME}/LOGS/dstone-ai-engine/definition-sets/{id}/`에 풀고 BOOT 묶음도 Skill `baseDir`이 그 폴더를 가리킴(정의 폴더를 손으로 고쳐도 옛 묶음의 참고 파일이 안 바뀌게).
  - M1-2에서 할 것: 소비처 전환(4.1 표), `DefinitionReloader`가 install 뒤 `build`+`publish`(지금은 아무도 `publish`를 부르지 않음), 기동 때 BOOT 묶음의 Skill은 레지스트리 것과 별개 인스턴스임.
- 2026-12-12 M1-2: 실행이 시작할 때의 묶음을 끝까지 쓰게 함. `WorkFlowExecution.definitionSetId`(열·SQL 포함), `WorkFlowExecutionService`(묶음을 지정해 제출하는 `submitAsync(setId, workflowId, …)` 추가), `AgentStepExecutor`·`RouterStepExecutor`·`SupervisorStepExecutor`, `AgentExecutor`(Skill·Sub Agent), `WorkFlowDeliverableService`, `SmRunService`(351), `StaticCheckTool`, `DefinitionReloader`(등록 직후 `registerLive`로 새 묶음 만들고 현재로 바꿈). 시험: `DefinitionSetPinningTest` 4건(승인 대기 중 정의 변경, 캐시 비운 뒤, 지정 묶음의 Agent·백그라운드 Sub Agent 프롬프트). 전체 477건 통과(기본 모드·대본 모드 둘 다).
  - 설계와 다른 점 ①: `AgentExecutor`에 `DefinitionSet` 인자를 넘기지 않고, `WorkFlowExecutor.run`이 실행 id에 묶음을 이어 둠(`DefinitionSets.bind/unbind/forStep(StepRef)`). 스레드가 아니라 실행 id 기준이라 다른 스레드의 Sub Agent도 같은 묶음을 찾음. 실행 밖 호출(채팅, SM 보조 화면)은 `current()`.
  - ② `ReplayService`는 일부러 현재 묶음을 씀(정의를 고친 뒤 "고쳐졌나" 보는 기능이라 옛 묶음으로 고정하면 목적이 깨짐). 후보 묶음으로 재현하는 길은 M5에서 `setId` 인자로 더한다.
  - ③ `StaticCheckTool`의 `DefinitionSets`는 `@Lazy`(순환: AgentRegistry→ConfigTool→StaticCheckTool→DefinitionSets). `resumePoint` 등의 "정의 버전이 시작할 때와 다름" 경고는 묶음 id가 없는 옛 실행에서만 뜨게 되어 그대로 둠.
  - 주의: `conf/application.yml`의 `dstone.ai.test.llmcall: true`라서 기본 시험은 대본형 테스트 46건을 건너뜀. 대본형까지 돌리려면 `-Ddstone.ai.test.llmcall=false`.
  - 남은 것: 묶음 폴더(`LOGS/dstone-ai-engine/definition-sets/`)는 지우는 정책이 없음(M1-R에서 정리 여부 결정). 실제 sm-workflow 1회 실행 확인은 M1-3 끝에 함께 한다.
- 2026-12-12 M1-3: 실행 지표. `AI_WORKFLOW_EXECUTION_METRIC`를 개발 DB에 직접 반영(`06-upgrade-execution-metric-…sql`, 02 끝에도). `runtime.metrics`(`ExecutionMetrics`=StepEndListener, `ExecutionMetricStore`+`sqlmap/metrics/ExecutionMetricDao.xml`, `GuardCounter`). `AgentCallStatsAdvisor`가 회차마다 값을 더하고, 가드 5종(`RereadGuard`, `RepeatFailureGuard`, `RepeatCallGuard`, `ToolCallBudget`, `RedundantToolCallAdvisor`)이 막을 때 `GuardCounter.hit`. 실행 목록 API(`WorkFlowExecutionSummary`)에 `promptTokens/completionTokens/definitionSetId`, 실행 관리 화면은 기존 "현재 스텝" 칸에 토큰을 덧붙임(`현재 스텝 · 토큰`). 시험: `ExecutionMetricsTest` 4건(회차 3·Tool 2 각본), 옵트인 `ExecutionMetricStoreDbTest`(실제 DB UPSERT 확인), `ScriptedChatModel`이 회차마다 입력 100/출력 20 토큰을 알려 줌. 전체 482건 통과(대본 모드).
  - 실제 확인: 8181 사본(`target/classes` + 클래스패스, 힙 1GB)에서 `sample-agent-basic-echo`를 실제 LLM으로 1회 돌려 실행에 묶음 id(`80c0aa84…`)와 지표(1회차, 입력 215/출력 38, 모델 qwen/qwen3.8-27b)가 DB에 남고 목록 API에 토큰이 나오는 것까지 봄. **sm-workflow 실제 실행은 하지 않음**(토큰 비용이 커서 B-1에서 사용자 승인 후 한다). 사본은 내렸고 8081 엔진은 옛 jar 그대로.
  - 알아 둘 것: 모델 이름은 provider 응답의 모델명을 쓰고, 없으면 Agent 모델, 그것도 없으면 `provider:(기본)`. 엔진이 죽으면 step이 끝나지 않은 회차의 지표는 잃음(설계대로). 재현 실행(`replay-`)과 실행 밖 호출은 모으지 않음.
  - M1-R에서 볼 것: ① 묶음 폴더 정리 정책 ② 바인딩(실행 id) 방식과 `ReplayService`가 현재 묶음을 쓰는 결정 ③ `StaticCheckTool`의 `@Lazy` ④ 8081 엔진에 새 코드를 올리는 시점(jar 재빌드가 필요해 사용자가 엔진을 멈출 수 있을 때).
- 2026-12-12 M1-R (Opus): M1 세 커밋 검토. 방향(실행 id 바인딩, 재현은 현재 묶음, `@Lazy`)은 그대로 승인. 고친 것:
  - 묶음 폴더 정리: 기동 때 7일 넘게 쓰지 않은 폴더를 지움(현재 묶음 제외). 쓸 때마다 `.extracted` 시각을 갱신하고, `get()`/`forStep()`이 폴더가 없으면 DB 글자로 다시 풂 → 다른 인스턴스가 지워도 안전. 시험 1건 추가(`DefinitionSetsTest` 10건).
  - `StaticCheckTool.checkSources`가 `ToolContext`의 StepRef로 실행의 묶음을 찾음(백그라운드 Sub Agent 스레드에서도). 실행 밖 호출용 3인자 형태는 남김.
  - 실행 목록의 토큰 합계 조회 실패를 조용히 삼키지 않고 경고 로그.
  - 전체 483건 통과(대본 모드).
  - 남겨 둔 것(작음, 해당 단계에서 처리): ① `executeSync/submitAsync(workflow, …)`는 레지스트리의 Workflow 객체와 현재 묶음 id를 따로 읽어 그 사이에 다시 읽기가 끼면 어긋날 수 있음(마이크로초 창) ② `DefinitionReloader`가 등록한 뒤 `registerLive`가 디스크를 다시 읽으므로 그 사이 손으로 고친 파일이 섞일 수 있음 ③ 옛 묶음을 복원할 때 지금의 Tool 목록으로 검사하므로 Tool을 지운 뒤에는 그 묶음의 실행을 이어 갈 수 없음(이어 가도 못 도는 것이라 맞는 동작) ④ `GUARD_HITS`는 겹친 가드가 같은 호출을 두 번 셀 수 있어 상한값으로 읽을 것 ⑤ M5: `build()`가 늘 현재 묶음 위에 얹으므로 후보를 기준 묶음 위에 만들 `build(baseSetId, …)`와 재현의 `setId` 인자가 필요.
  - 8081 엔진 반영: jar 재빌드가 필요해 사용자가 엔진을 멈출 수 있을 때. 반영 전까지 8081은 묶음·지표 없이 옛 동작.
- 2026-12-12 8081 엔진 재기동(사용자 허락): jar를 다시 빌드해 새 코드로 올림. `sample-agent-basic-echo` 실제 실행으로 묶음 id·지표 기록 확인.
- 2026-12-12 M2-1a: 반복 평가 테이블 9개(`AI_BENCH_*`)를 개발 DB에 직접 반영(`07-upgrade-bench-…sql`, `02` 끝에도). `improve.bench.BenchStore`(+`sqlmap/improve/BenchDao.xml`)가 프로젝트·과제·확인 묶음/항목·승인 정책·Workflow 설정·확인 결과를 읽고 씀. 확인 항목 해석기는 `improve.bench.check`(`CheckEngine`, `CheckContext`, `CheckItem/Result/Error`, 통로 `CheckHttp`(`JdkCheckHttp`)·`CheckSql`·`CheckBuild`). `json-path`를 pom에 명시(버전은 Boot 관리).
  - 시험: `CheckEngineTest` 14건(로컬 HTTP 서버로 로그인·쿠키·값 꺼내기·변수·`then.get`·`expectStatus: error`, 비밀값 가리기, FAIL은 묶음을 안 멈춤/ERROR는 멈춤+NOT_RUN, SQL 읽기 전용 검사, 화면 빌드·MANUAL, 구조 비교·anyOrder, 2000자 자르기), 옵트인 `BenchStoreDbTest`(실제 DB, 행은 지움). 전체 498건 통과(대본 모드).
  - 설계에서 더한 것: ① 평가 DB 이름(`EVAL_DB_NAME`)을 바꾸면 `EVAL_DB_CONFIRMED_BY/AT`이 자동으로 지워짐(다른 DB를 지우기 전에 다시 확인) ② SQL 확인 항목은 SELECT/WITH 한 문장만(확인 항목이 데이터를 못 바꾸게) ③ `AI_BENCH_RUN_TASK.APPLIED_SQL` 열을 처음부터 만듦.
  - 해석기 규칙: HTTP는 `expectStatus` 기본 2xx(어긋나면 ERROR, 묶음 멈춤), `error`/숫자/`4xx`로 정하면 어긋날 때 FAIL(묶음 계속). `then.get`이 있으면 `extract`·`expect`는 그 GET 응답에 적용. `extract`는 목록이면 첫 값, 없으면 ERROR. `${이름}`이 값 전체이면 타입(숫자)을 유지.
  - 아직 없음(다음 단위): `BenchRunner`용 `AI_BENCH_RUN*` Dao, 평가 DB 연결로 `CheckSql`을 만드는 구현(M2-2b), 화면 빌드 `CheckBuild` 구현(M2-2b), 승인 정책 찾기 로직(M2-2b).
- 2026-12-12 M2-1b: 관리자 > 엔진개선 > 평가 과제. 메뉴 `IMPROVE`/`IM_TASK`를 개발 DB에 반영(`08-upgrade-improve-menu-…sql`, 03에도). 화면 `static/ai/admin/improve/task.html` + `assets/js/improve-task.js`(프로젝트 설정·평가 전용 확인 → 과제 → 확인 묶음·항목 편집 → 승인 정책·자체 판정 위치). API는 `improve.bench.BenchConfigController`(`/console/management/improve/**`, 관리자 세션만), 저장 전 검사는 `BenchConfigService`(기준 리비전은 OK인 것, 평가 DB는 프로젝트에 등록된 이름, Workflow 등록 여부, 항목 종류별 필수 값, 정책 `ACTION_JSON` 형식, ID 형식, 다른 프로젝트 ID 도용 거절).
  - 시험: `BenchConfigServiceTest` 7건, `BenchConfigControllerTest` 5건(MockMvc). 전체 510건 통과(대본 모드). 8181 사본에서 비로그인 요청이 401로 막히는 것까지 확인(정답 격리 5.7의 브라우저 경로).
  - **화면은 직접 열어 보지 못함**: 관리자 비밀번호가 초기값이 아니고(추측·임시 계정을 만들지 않음) 로그인 우회 설정도 없음. JS는 `node --check` 통과, API 키 이름은 실제 SQL 별칭과 대조함. 사용자가 8081(재기동 필요)에서 한 번 열어 보고 어긋나는 곳을 알려 주면 고친다.
  - 알아 둘 것: 메뉴 순서는 `IMPROVE`=94, 하위 화면은 941부터. 이후 화면(`IM_BENCH`, `IM_LEARN`, `IM_EVOLVE`)은 같은 두 SQL 파일에 더한다. 8081 엔진에는 jar 재빌드·재기동 전까지 이 화면이 없다.
- 2026-12-12 M2-2a: ① `tools.build.TestServerTool`의 구현 전체를 `TestServerService`(@Service, `StepEndListener`)로 옮기고 Tool은 위임만 남김. 서비스는 키를 인자로 받는다: `startServer(key, projectId, revision, overlayDir, deleteList, stepRef)`→`Result`, `isRunning(key)`, `stopServer(key)`(원복 확인 못 하면 이유, 아니면 null), `testAccountLine`, `static keyOf(stepRef, projectId)`. Tool의 키는 전과 같은 `keyOf`(실행 id, 없으면 adhoc-프로젝트ID)라 동작은 같고, 평가는 `bench:{RUN_ID}:{TASK_ID}:{ROUND}`를 넘긴다. `stepRef`가 null이면(평가) `TestServerRegistry.opened`를 부르지 않는다. 테스트의 static 도우미 참조는 `TestServerService`로 바꿈.
  - ② sm-workflow 3.7.0→3.8.0: step120(`012-요청서의 프로젝트 리비전 읽기`, `readMarkdownSection` optional, `state.requestedRevision`)을 step02와 step59 사이에 더함. step59의 `resolveProjectRevision`에 `revision` 인자: 값이 있으면 새로 받지 않고(refresh 무시) 그 리비전을 `resolveAndPin`, 빌드에 성공한 리비전이 아니면 다른 리비전으로 넘어가지 않고 실패.
  - 시험: `ProjectRevisionToolTest` 3건, `WorkFlowTest`에 리비전 절 2건, 기존 `TestServer*Test`·`TestDriverReloadTest` 통과. 전체 514건 통과(대본 모드).
  - **M2-2b가 알아 둘 것**: 평가는 서버를 띄운 뒤 반드시 `stopServer`로 내려야 한다(`executionLeft`는 실행 id 키만 정리하므로 `bench:` 키는 유휴 reaper가 아니면 남음). 실패해도 finally에서 내린다.
  - **문서 반영 대기**: `docs/`가 다른 작업에서 폴더를 재배치하는 중이라(이름 변경이 스테이징돼 있음) 이번에는 `docs/`를 고치지 않았다. 재배치 커밋 뒤에 `docs/05.dstone-ai-engine/13.sm-workflow-node-guide.html`(3.8.0 변경 이력, step120)와 `14.definition-api-operations.html`(TestServerService 분리)와 `.claude/docs/ai-engine-packages.md`를 고친다(최종 문서 단계에 합쳐도 됨).
  - 이 작업의 커밋은 내 파일만 경로로 지정해 했다. 작업 트리에는 다른 세션의 미커밋 변경(conf/application.yml, env*.properties, k8s, `.claude/docs/*`, `docs/` 재배치)이 있다.
- 2026-12-12 docs 반영: 재배치가 끝나 sm-workflow 3.8.0(step120, 요청서 `## 프로젝트리비전`)·`TestServerService`·엔진개선 패키지(`runtime.definitionset`, `runtime.metrics`, `improve.bench`)를 문서에 반영(커밋 `18003a3a`). `dstone-ai-engine-sm-workflow.html`(step 표 자동 생성)은 다시 만들지 않았다.
- **M2-2b 조사 메모**(코드 변경 없음, 사용량 한도로 중단):
  - 쓸 수 있는 기존 부품: 프로젝트 DB 접속은 `ProjectStore.connections()`(키 `프로젝트ID.DB이름` → url·username·복호화된 password·schema), 승인 결정은 `WorkFlowExecutionService.decide(executionId, decision, approved, approver, comment)`와 `pendingApproval(execution)`(`stepId`·결정 이름 목록), 평가용 제출은 `submitAsync(setId, workflowId, sessionId, caller, input, requestedBy)`, 테스트 서버는 `TestServerService.startServer/stopServer`(키 `bench:{RUN}:{TASK}:{ROUND}`), 화면 빌드는 `common.project.FrontendBuild`(`settingsOf`, `buildOverlay`), 비밀값은 `ProjectStore.secret("프로젝트ID.testPassword")`(`CheckContext`의 `SecretSource`로 그대로 넘기면 됨).
  - 만들 것(순서 제안): ① `BenchRunStore`(`AI_BENCH_RUN`/`RUN_TASK` Dao) + `PolicyResolver`(순수 로직, VISIT·과제별 덮어쓰기) ② `EvalDb`(평가 전용 확인 없으면 거부, 테이블·뷰 전부 삭제, `RESET_SCRIPTS` 실행, `CheckSql` 구현, `APPLY_SQL_FROM_FILES`) ③ `CheckBuild` 구현(`FrontendBuild`) ④ `BenchRunner`(단일 스레드, 요청 폴더 쓰기, 제출, 20초 폴링, 승인 정책, 토큰 상한, 채점, 이어서 돌리기, 기동 시 RUNNING→STOPPED) ⑤ [기준 리비전에서 돌려 보기] API·화면 버튼. 각 단위마다 시험과 커밋.
  - 주의: 평가 DB 지우기는 개발 DB를 건드린다. 시험은 가짜 DB로 하고 실제 초기화는 `testReact`/`testVue`에서 사용자 확인 뒤에만 한다. 서버는 실패해도 `finally`에서 `stopServer`.
- 2026-12-12 M2-2b ①: `improve.bench.BenchRunStore`(+`sqlmap/improve/BenchRunDao.xml`: `insertRun`, `transition(runId, from, to, reason)`=조건부 UPDATE, `putRunTask`, `updateRunTask`(넣은 키만 바뀜), `runTasks`, `tokenTotal`, `interruptRunTasks`)와 `PolicyResolver.find(policies, taskId, stepId, visit)`(과제 전용+정확한 차례 → 과제 전용+매번 → 기본(*)+정확한 차례 → 기본+매번). 시험: `PolicyResolverTest` 4건, 옵트인 `BenchRunStoreDbTest`(실제 DB, 행은 지움).
- 2026-12-12 M2-2b ②③: `improve.bench.EvalDb`(평가 DB 초기화·SQL 반영·직접 조회). 안전장치: 평가 전용 확인(`EVAL_DB_CONFIRMED_BY`)이 없으면 초기화·반영 거부, 엔진 자신의 DB(`spring.datasource.url`, `?`·`;` 옵션과 `log4jdbc:`·`127.0.0.1` 표기는 무시하고 비교)와 같으면 거부, MySQL·MariaDB·PostgreSQL·H2만 비움, 스크립트는 기준 리비전 소스 폴더 밖 경로 거부. 지우기는 JDBC 메타데이터로 뷰→테이블 순(MySQL은 FK 검사를 잠시 끔, PostgreSQL은 CASCADE), 스크립트는 Spring `ScriptUtils`로 실행. `BenchCheckSql`은 테스트 서버가 떠 있고 앱이 연결해 있으면 서버 안 같은 연결(`TestDriverClient`)로, 아니면 `EvalDb.query`로 읽으며 서버가 글자로 준 숫자는 숫자로 바꿈(앞에 0이 있으면 글자). `BenchCheckBuild`는 `FrontendBuild.buildOverlay`.
  - 시험: `EvalDbTest` 7건(H2 메모리 DB로 지우기·재생성·멱등, 확인 없음/엔진 DB/미등록 DB/소스 밖 경로 거부, 스크립트 실패 시 파일 이름), `BenchCheckTest` 3건. 실제 `testReact`/`testVue`의 초기화는 아직 하지 않음(사용자 확인 뒤).
  - `BenchRunner`가 알아 둘 것: `EvalDb.reset`은 `IllegalStateException`을 던진다(회차 ERROR 메시지로 쓰면 됨). 테스트 서버 DB 별칭은 `TestServerService.Result.dbAliases`, 연결 정보는 `TestServerRegistry`(빈).
- 2026-12-12 M2-2b ④-1: `improve.bench.BenchScorer.score(project, runId, taskId, round, overlayDir, deleteList, appliedSql, workDir)` → `Summary`(dbMessage, serverMessage, error, regression/acceptance 통과·전체, manualPending, 묶음별 결과). 순서: `EvalDb.reset` → appliedSql 재반영 → `TestServerService.startServer(key=bench:RUN:TASK:ROUND, stepRef=null)` → 회귀 묶음 먼저(`groupsFor`가 그 순서) 묶음마다 새 `CheckContext`로 `CheckEngine.run` → `saveResults` → `finally`에서 `stopServer`(원복 문제는 `serverMessage`에 남김). 서버가 안 뜨면 HTTP 항목은 ERROR, SQL·빌드 항목은 가능한 만큼 진행. 초기화 실패(`IllegalStateException`)는 `error`에 담고 서버는 띄우지 않음. 사람 판정(MANUAL_PENDING)은 통과/전체 합계에서 뺀다. `BenchScorerTest` 4건(목).
  - 주의: 이 파일은 세션 요약 전에 한 번 써 둔 것이 있었으나(미커밋) 덮어썼다. 지금 것이 기준이다.
- 2026-12-12 M2-2b ④-2·⑤ 완료: `improve.bench.BenchRunner`(단일 스레드 실행기, 설정 `dstone.ai.bench.poll-seconds`(20)·`resume-on-boot`(false))와 `BenchRunController`(`/console/management/improve`: `POST runs`, `POST projects/{id}/base-check`, `GET runs`, `GET runs/{id}`, `POST runs/{id}/resume|stop`).
  - 흐름: `start`가 평가 기록과 과제×회차 칸(WAITING)을 만들고 대기열에 넣음(평가 DB 확인이 없으면 `IllegalArgumentException`). 회차마다 DB 초기화 → `{작업루트}/bench/{RUN}/{TASK}/{ROUND}/00.request.md`(요청문 + `## 프로젝트ID` + `## 프로젝트리비전`, 정답·확인 항목 없음) → `submitAsync(setId, wf, …, requestedBy=engine-bench)` → 폴링. 승인 대기에서는 `PolicyResolver`로 정책을 찾아 할 일(`APPLY_SQL_FROM_FILES`: 이 실행이 WRITE한 파일 중 glob에 맞는 가장 최근 것의 ```sql 블록을 평가 DB에 반영, 반영한 SQL은 `APPLIED_SQL`에 누적)을 하고 `decide`. 정책 없음·고를 수 없는 결정 이름·할 일 실패는 POLICY_MISS(실행은 승인 대기 그대로). 실행이 FAILED면 그 회차 ERROR. DONE이면 토큰·시간·자체 판정(`AI_BENCH_WORKFLOW`의 경로를 컨텍스트에서 점(.)으로 내려가 PASS/FAIL/BLOCKED를 셈)을 기록하고 `BenchScorer`로 채점. 회차마다 토큰 합계가 상한을 넘으면 남은 회차 SKIPPED + 평가 STOPPED. POLICY_MISS 회차가 있어도 나머지는 계속 돌고 평가는 DONE.
  - 엔진 재기동: 기동 시 RUNNING·QUEUED였던 평가는 STOPPED("엔진 재기동"), 하던 회차는 ERROR("중단됨"). `resume`은 STOPPED→QUEUED로 되돌려 DONE·SKIPPED 칸을 건너뛰고 이어 돈다.
  - SCORE_ONLY(기준 리비전 확인 포함)는 제출·초기화 없이 채점만(채점기가 초기화함). `GET runs/{id}`가 기준 리비전 확인의 과제 묶음 PASS 항목에 `indistinct=true`를 붙인다(회귀 묶음은 제외). task.html 프로젝트 설정에 [기준 리비전에서 돌려 보기](평가 DB 확인 뒤에만 활성, 3초마다 결과 갱신) 추가.
  - 시험: `BenchRunnerTest` 14건(목: 정책 결정·채점, POLICY_MISS, 잘못된 결정 이름, 할 일 SQL 반영·실패, 토큰 상한, 채점만, 재기동, 확인 안 된 DB, 도우미 5개), `BenchRunControllerTest` 5건. 전체 552건 통과(4건 건너뜀 = 옵트인 DB 시험).
  - 아직 안 해 본 것: 실제 LLM·실제 `testReact`/`testVue` 초기화로 한 회차 돌리기(= B-1, 토큰 비용 보고·승인 필요), task.html 버튼을 브라우저에서 눌러 보기. 8081 엔진에는 아직 이 코드가 없음.
- 2026-12-12 M2-2c: 반복 평가 화면 `static/ai/admin/improve/bench.html` + `assets/js/improve-bench.js`(메뉴 `IM_BENCH`, `03`·`08` SQL에 추가, 개발 DB에는 `08` 반영함). 구성: 평가 시작(프로젝트·과제 체크·회수·토큰 상한·이름, 시작 전 확인 창) → 평가 목록(상태, 정의 묶음, [보기]/[이어서 돌리기]/[멈추기], 비교 칸 2개) → 상세(회차 표: 회귀·인수 통과/전체, 사람 확인 대기, 엔진 자체 판정, 토큰, 시간, 메시지 + 항목별 결과, 사람이 볼 항목은 [통과]/[실패]로 판정, "개발 전에도 통과함 - 변별력 없음" 표시) → 두 평가 비교(과제별 회귀·인수 통과율, 평균 토큰·시간, 끝난 회차만). 도는 평가가 있으면 5초마다 새로 읽음.
  - 서버: `POST runs/{id}/judge`(PASS/FAIL만, 사람이 볼 항목(MANUAL_PENDING)이거나 이미 사람이 판정한 항목만 바뀜: `BenchStore.judgeResult`), `GET runs/{id}` 응답에 `projectId`와 결과별 `regression` 추가. 시험 `BenchRunControllerTest` 6건. 전체 553건 통과(4건 건너뜀).
  - 안 해 본 것: 두 화면(task.html 버튼, bench.html)을 브라우저로 열어 보기(관리자 비밀번호를 몰라 못 엶). 8081 엔진에는 아직 이 코드가 없음.
  - 다음: **M2-R Opus 리뷰**(정답 격리: 요청 폴더·Agent가 읽는 곳에 정답이 새지 않는지 / 평가 DB 초기화 안전장치). 사용자에게 알리고 멈춘다.
- 2026-12-12 M2-R(Opus 리뷰, 발견 즉시 고침). 설계 5.5·5.7 고침. 개발 DB에 `09-upgrade-bench-review-…sql` 반영(지문 없는 옛 확인은 지워짐 → 평가 과제 화면에서 다시 확인해야 함).
  - 정답 격리: ① 설계에 있던 DB Tool의 엔진 DB 거부와 HTTP Tool의 엔진 자신 거부가 **구현돼 있지 않았음** → `DbQueryTool.connections()`가 `spring.datasource.url`과 같은 연결을 뺌, `HttpCallTool.isEngineItself`(같은 컴퓨터 + `server.port`) 거부. 공용 비교는 `common.project.JdbcUrls`(EvalDb에서 옮김). ② 승인 정책 의견은 `${decisions}`로 Agent에게 감 → 화면 안내. ③ 다른 회차 폴더 읽기는 막을 수 없어 감지만(READ 기록 → 회차 메시지 "주의: …"). ④ 파일 Tool은 경로 제한이 없음: **`/app/testScenarios/03-정답표.md`를 Agent가 읽을 수 있다** → B-1 전에 사용자에게 지우거나 옮길지 물을 것(M2-3b에서 지우기로 했던 것을 앞당길지). MyBatis DEBUG 로그를 켜면 확인 항목이 로그에 남음(기본 INFO라 안 남음).
  - DB 초기화 안전: ⑤ 확인이 DB 이름에만 묶여 있어 프로젝트관리에서 연결 주소를 바꾸면 다른 DB를 지울 수 있었음 → 확인할 때 연결 지문(`EVAL_DB_CONFIRMED_URL` = 다듬은 주소|계정)을 남기고 `EvalDb.open`에서 비교, 확인부터 엔진 DB·미등록 DB 거부. ⑥ MySQL 연결에 DB 이름이 없으면 JDBC가 모든 DB의 표를 돌려줌 → 거부. PostgreSQL 스키마 이름의 `_`·`%` 이스케이프, 지울 때 DB·스키마를 이름 앞에 붙임. ⑦ 다른 실행의 테스트 서버가 커밋 안 한 연결을 쥐고 있으면 MySQL DROP이 1년(lock_wait_timeout 기본)까지 기다림 → 세션 잠금 대기 30초. ⑧ Agent가 쓴 SQL을 평가 DB 계정 권한으로 그대로 실행했음(다른 DB `USE`·`DROP DATABASE`·`INTO OUTFILE` 가능) → `EvalDb.applyScript`가 문장마다 검사(허용 종류만, 다른 DB·스키마 대상 거부, 파일·서버 구문 거부), 하나라도 걸리면 아무것도 실행 안 함. 검사 중 DROP 목록의 두 번째 이름을 못 보던 정규식 결함도 시험으로 찾아 고침.
  - 실행기: ⑨ 기동 시 RUNNING을 모두 STOPPED로 바꿨음 → 같은 DB에 시험 사본(8181)을 띄우면 8081의 살아 있는 평가가 멈춤 처리됨 → heartbeat(`HEARTBEAT_AT`, 30초)와 3분 기준 정리(30초마다, 기동 직후 재기동도 3분 뒤 정리됨). ⑩ `decide`가 400(의견 필수 등)으로 거절돼도 null을 돌려 20초마다 영원히 다시 시도 → 409만 재시도, 나머지는 POLICY_MISS. ⑪ 실행이 PAUSED·멈춤이면 끝없이 기다림 → 회차 시간 상한(`round-timeout-minutes`, 240). ⑫ 마지막 회차에서 멈추기를 누르면 평가가 DONE으로 끝남 → STOPPED. ⑬ 옛 실행 다시 채점(SCORE_ONLY + executionId)이 지금 평가의 요청 폴더에서 결과를 찾음 → 그 실행의 입력 폴더에서 찾음(M2-3b에서 씀).
  - 시험: `EvalDbTest` 10건, `BenchRunnerTest` 18건, `BenchConfigServiceTest` 8건, `DbQueryToolTest`에 1건, 새 `HttpCallToolSelfTest` 1건, 옵트인 실제 DB 시험 2건(heartbeat·끊긴 평가 찾기, 지문 저장·지우기, 남은 행 없음). 전체 563건 통과(4건 건너뜀).
  - 남은 위험(고치지 않음): 파일 Tool 경로 제한 없음(엔진 범용 기능이라 평가 때문에 막지 않음), 다른 회차 폴더는 감지만, 실제 MySQL 초기화는 아직 안 해 봄(B-1 전 사용자 확인).
- 2026-12-12 M2-3a: `testReactApp`·`testVueApp`를 평가 프로젝트로 입력(개발 DB `AI_BENCH_*`). 입력은 앱 전용이라 저장소에 넣지 않고 `/app/dstone/temp/bench-import/gen_import.py`(→ `import.sql`)로 만들어 `psql`로 반영함(여러 번 실행해도 됨). 결과: 프로젝트 2, 과제 20(`react-N1`…`vue-I6`, 워크플로 `sm-workflow`), 묶음 22(앱마다 회귀 `reg-react` 1 + 과제별 인수 10), 확인 항목 198, 승인 정책 5(step06·09·13·19·61, 모두 task `*`·visit 1, step61은 `APPLY_SQL_FROM_FILES`). 자체 판정 경로는 `state.verificationAll`의 `result`.
  - 회귀 묶음은 옛 `regression.py` S1~S6 22개를 HTTP 항목으로 풀고(목록은 JSONPath 필터, 계약·신청·입금·송금결재 ID는 `extract`), 기준 앱(7205)을 실제로 띄워 옛 회귀가 22개 모두 통과하는 것을 다시 확인했다(앱 DB는 초기화해도 되는 시험용). 인수 묶음은 정답표에서 숫자·DB로 확인되는 것(I1·I2·I4·I6)은 HTTP/SQL로, 화면·구조 판단(N1~N4, I3, I5, 일부 I-항목)은 사람 확인(MANUAL)으로 뒀다.
  - 엔진 고침: `CheckEngine.judge`가 `expect[].path`의 `${변수}`를 풀지 않았다 → 풀도록 고침(`CheckEngineTest` +1, 15건). 전체 564건 통과(4건 건너뜀).
  - **아직 안 한 것**: 이 항목들을 기준 리비전으로 실제 돌려 본 적 없음(= M2-3b 채점 재현과 B-1). 항목 경로·필드 이름(`/api/cst/persons`, `/api/gds/products/...` 등)은 기준 앱의 컨트롤러를 보고 적었으나, regression.py에 없던 몇몇(S1의 일부 필드, S4 `?reqStusCd=01`)은 처음 돌릴 때 ERROR가 날 수 있어 M2-3b에서 맞춘다. 평가 DB 확인(`EVAL_DB_CONFIRMED_BY`)은 비어 있다 → 사람이 task.html에서 눌러야 한다.
  - 다음: M2-3b(옛 결과 3건을 SCORE_ONLY로 다시 채점해 `채점.md`와 비교).
- 2026-12-12 M2-3b(앞부분): 입력한 확인 항목을 실제 `CheckEngine`으로 기준 앱(리비전 그대로, 시험 포트 7205·7206)에 돌려 봄. 임시 실행기는 `temp/bench-import/run/Run.java`(저장소 밖, 엔진 클래스 + groups.json). 결과: 회귀 묶음 두 앱 모두 **62/62 통과**(S6 "앞 구간 종료일" 한 항목은 시작일 조건을 붙여 고침). 인수 묶음은 개발 전에 실패해야 맞는데 I2(예치이자 없음)·I4(남는 구좌 4가 거부 안 됨) FAIL로 변별력 확인. I1은 자동 항목 없이 사람 확인뿐(법인 전환 API가 기준 앱에 없어 정답표 값을 HTTP로 만들 수 없음).
  - **아직 안 한 것**: 옛 결과 3건을 오버레이로 다시 채점(SCORE_ONLY)해 `채점.md`와 견주기. 엔진(8081·새 코드)과 관리자 로그인, 평가 DB "평가 전용" 확인이 있어야 한다 → 사용자가 task.html에서 확인을 누르고 엔진을 새로 올린 뒤 이어간다. `/app/testRuns`·`/app/testScenarios` 삭제는 그 뒤 사용자에게 묻는다(정답표는 B-1 전에 옮기거나 지울지 먼저 묻는다).
- 2026-12-12 8081 엔진을 새 코드로 다시 올림(실행 중 작업 없음, 일시정지 2건만). **부팅 실패를 찾아 고침**: `BenchRunController`와 `BenchConfigController`가 둘 다 `BaseController`를 물려받아 같은 `/console/management/improve/proxy.do`가 겹침(Ambiguous mapping). 컨트롤러를 따로 만들어 쓰는 단위 시험은 못 잡는 종류 → `BenchRunController`는 자체 `ok()`·`bad()`가 있어 상속을 뺌. 앞으로 같은 접두 경로를 쓰는 컨트롤러를 더할 때는 `BaseController`를 물려받지 않는다. 기동 확인: 8081 `bench.html` 302(로그인 화면).
- 2026-12-12 사용자가 두 평가 프로젝트의 "평가 전용" 확인을 눌렀고(`EVAL_DB_CONFIRMED_BY=admin`, 지문 저장됨) `/app/testScenarios/03-정답표.md` 삭제를 허락해 지웠다(Agent가 읽을 수 있던 위험 제거). 옛 결과 3건 재채점은 실행 ID로 채점 칸을 만드는 API가 없어 보류(기준 앱 검증으로 확인 항목의 변별력은 이미 확인함). 지난 sm-workflow 실행의 토큰 기록은 없다(실행 지표는 M1 이후부터라 0건) → B-1 비용은 첫 실행에서 처음 얻는다. **다음: B-1(과제 1개·1회) 사용자 승인 대기.**
- 2026-12-12 B-1 시도(평가 336d2015, react-N4 1회, 상한 3,000,000): 약 15분(10:43~10:57 KST) 돌다 사용자가 중지(`STOPPED`, 회차 ERROR "중단됨(사용자 중지)"). 그때까지 승인 정책이 step61(DDL)까지 자동으로 진행했고 평가 DB에 DDL 문서의 `TBSY_RESOURCE` 삽입 3건을 반영함(= 정책·`APPLY_SQL_FROM_FILES` 동작 확인). 회차가 끝나지 않아 토큰·채점 값은 없음. **B-1 비용 측정은 아직 못 함 → 이어서 하려면 새 평가로 다시 시작**(`resume`은 ERROR 칸을 다시 돌지 않을 수 있어 새로 시작하는 쪽이 안전). 실행 041ab873의 토큰은 실행 지표 표에서 읽을 수 있다.
- 2026-12-12 B-1 완료(사용자가 "모든 작업 자동 진행"을 지시, 관리자 로그인·엔진 기동 포함). 첫 시도(2d27040e)는 MySQL이 꺼져 있어 평가 DB 초기화에서 ERROR(토큰 0). `systemctl start mysql` 뒤 다시 시작한 a72d4120(react-N4 1회): 회귀 62/62, 인수 1/1, 사람 확인 2건 대기, 11분, 입력 3,598,331·출력 76,160 토큰. step17 하나가 입력 1.83M(회차 38·Tool 60·가드 3)로 절반, 이어 step35 0.78M, step12 0.51M, step08 0.48M. 엔진 자체 판정은 BLOCKED 8(PASS 0). 토큰 상한은 회차가 끝난 뒤에만 검사하므로 3M 상한은 1회차 뒤 STOPPED로 표시됨(결과는 DONE 정상).
  - **B-2 과제 선택**(문서에 목록이 없어 정함): react-I2·I4·I6(자동 항목 4·6·3), I1, N1, N4. 자동 항목 수가 많은 쪽이 변별력이 있음. 3회, 상한 80M, 평가 e7a94437, 예상 약 3.5시간·입력 65M.
  - 알아 둘 것: WSL을 다시 켜면 MySQL이 자동으로 안 뜸(`sudo systemctl start mysql`; `/usr/local/bin/start-mysql.sh`는 sudo에 터미널이 필요해 실패). 평가 전에 확인할 것.
- 2026-12-12 B-2 중간 중단(사용자가 자리를 옮겨 시스템을 내림): 평가 e7a94437을 멈춤(STOPPED, 사용자 중지). 끝난 회차 11/18(I1·I2·I4 각 3회, I6 1~2회째까지 DONE 아님 확인 필요, N1 1회째는 ERROR "중단됨"). 엔진(8081)과 MySQL을 내림.
  - 중간 결과: I1 회귀 62/62·인수 0/3(입력 2.6M·7.3M·2.7M), I2 회귀 61·60·54/62·인수 0/5(8.4M·21.7M·4.5M, 회귀가 깨짐), I4 회귀 62/62·인수 6/6·사람 확인 1건(0.8M·2.0M·2.4M), I6 1회 회귀 62/62·인수 0/4(0.7M). 회차 간 토큰 편차가 큼(최대 약 5배).
  - **이어갈 때**: ① `sudo systemctl start mysql` ② `dstone-ai-engine/bin/startApp.sh` ③ 관리자로 로그인해 `POST /console/management/improve/runs/e7a94437-…/resume`(DONE 칸은 건너뜀, ERROR 칸은 다시 돌지 않을 수 있어 N1 1회는 확인).
- 2026-12-12 B-2 이어서: 채점기 결함을 고치고 끝난 12회차를 LLM 없이 다시 채점(커밋 `c165baee`, `897a94cd`). 그 전에 적은 "인수 0/N" 값은 버린다.
  - 화면 파일을 안 바꾼 회차는 화면 빌드가 ERROR가 되어 인수 항목이 하나도 안 돌았음 → 통과 처리, 빌드 ERROR는 묶음을 안 멈춤. [다시 채점] 추가.
  - `checkDdlApplied`는 CREATE·INSERT만 봐서 UPDATE만 있는 DDL 문서는 step61 승인 없이 지나감(I6) → 채점 때 그 SQL을 반영, 확인용 SELECT는 건너뜀. **sm-workflow 쪽 빈틈은 고치지 않음**(개발자에게 UPDATE 반영을 묻지 않음, B-2 뒤에 판단).
  - 확인 항목 자료 2건(DB와 `temp/bench-import/gen_import.py`): I6 SQL의 없는 컬럼(`ACC_DV_CD`는 상세 테이블), 회귀 37번은 690051·688266 둘 다 통과(I6를 구현하면 값이 바뀜).
  - **엔진 결함(미수정)**: 테스트 드라이버가 URL+계정을 글자 그대로 대조함. 프로젝트 DB 등록 URL(`localhost`, 옵션 다름)과 앱 URL(`127.0.0.1`)이 달라 NOCONN → 조용히 커밋된 데이터를 읽음. Agent의 `dbQuery`(`test-…`)와 채점 SQL 둘 다 해당. N1·N4가 끝난 뒤 고친다(B-2 18회차의 Agent 동작을 같게 두려고). 고치기 전의 B-2는 "Agent가 테스트 데이터를 못 보는 상태"의 기준선임.
- 2026-12-12 B-2 마무리: 테스트 드라이버가 등록 URL과 앱 URL이 달라도 같은 DB·계정의 연결을 찾게 고침(`ff160e88`). SQL 확인 항목의 문자열 기대값이 숫자 변환 때문에 틀리던 것 고침(`c432a90e`). 테스트 569건 통과(4건 건너뜀), 8081 엔진에 반영. 요청 처리 중 `dstone-ai-engine/bin/`에 브라우저 스냅샷 파일 4개가 생김(추적 안 함, 지우지 않음) — 브라우저 MCP의 저장 위치를 M3 뒤에 살핀다.
- 2026-12-12 M3-1: 테이블 `AI_IMPROVE_CATEGORY`·`AI_IMPROVE_FAILURE`(개발 DB 반영), `improve.analysis`, `tools.file.EvidenceCheckTool`, `workflows/improve/improve-failure-analysis.yml`·Agent·Skill, 분석·조회 API. 제 파일만 얹은 사본에서 571건 통과(4건 건너뜀). I2 1회차 분석이 확인 항목 결함(예치이자 코드를 '06'으로 고정)을 맞게 짚음. 그 실행은 `maxIterations` 부족으로 저장 전에 실패(고침), 입력 1.13M·출력 0.11M 토큰.
- 2026-12-12 B-2 정정: **I2가 실패 과제라는 앞의 "B-2 결과"는 틀림.** 확인 항목 2건(`acc-*-I2` 4, `reg-*` 38)을 코드값에 기대지 않게 고치고 재채점: 1회차 회귀 62/62·인수 4/4, 2회차 61/62·4/4, 3회차 54/62·3/4(기존 계약에도 예치이자가 생기고 세후 금액이 4,932). 2·3회차는 실제 결함으로 보임.

