# dstone-ai-engine 반복 평가 · 학습 · 진화 설계

- 작성: 2026-12-12 (설계 Opus, 구현은 Sonnet 예정)
- 상태: 설계 완료, 구현 전. 아래 "결정 대기" 두 건은 기본값으로 설계했고, 답이 오면 그 부분만 고친다.
- 앞선 상담 기록 `docs/temp/dstone-ai-자기학습/01~03`(연습 문제, 반사실 재실행, 결함 분류)은 참고만 한다. 지워질 수 있는 자료이고, 이 문서가 기준이다.
- 진행 상태: `.claude/docs/ai-engine-improve-progress.md`

## 0. 구현하는 사람이 먼저 읽을 것

1. 저장소 규칙을 그대로 지킨다. 람다·메서드 참조 금지, Lombok 금지, 새 DB 코드는 MyBatis `*Dao.xml` + `common.biz.BaseDao`, 주석 설명은 `<pre>`로 감싼 쉬운 한글, `@Autowired` 주입.
2. 엔진(`runtime`, `common`)은 평가·학습·진화를 모른다. 이 기능은 새 패키지 `net.dstone.ai.improve`에 두고, 엔진에는 범용 확장만 더한다(정의 묶음 고정, 지표 기록).
3. 엔진은 SM을 모른다는 원칙도 그대로다. `improve`는 Workflow 일반을 다룬다. sm-workflow 전용 값(step id, 산출물 경로 모양)은 코드가 아니라 DB의 평가 설정에 데이터로 들어간다.
4. 단계마다 끝나면 컴파일, `mvn test -DskipTests=false`, 문서 갱신을 한다. 실행 중인 `target/*.jar`는 그 자리에서 다시 빌드하지 않는다.
5. **Opus 확인 지점**(9장)에 닿으면 구현을 멈추고 사용자에게 알린다. 사용자가 모델을 바꿔 검토한다.

## 1. 왜 하는가

지금 품질 개선은 사람과 Claude Code가 손으로 한다. 실행 실패를 보고 분류하고, 정의 파일을 고치고, 같은 요청을 세 번 다시 돌려 비교한다. 4주 동안 정의 커밋이 150건 넘게 쌓였다. 이 일을 엔진 안으로 옮기는 것이 목표다.

그러려면 판정자가 먼저 있어야 한다. 엔진의 검증 Agent(`sm-verifier-agent`)가 PASS라고 한 것은 근거가 되지 못한다. 2026-12-11~12 채점에서 I2 세금 누락, I1 원금 과세, N1 합산 단위를 모두 PASS로 냈다. 그래서 순서는 **반복 평가 → 실패 분석 → 학습 → 진화**다.

## 2. 지금 있는 것과 빈 곳 (코드로 확인함)

### 2.1 그대로 쓰는 것

| 기능 | 위치 | 이 설계에서 쓰는 곳 |
|---|---|---|
| 정의 검사 후 바꿔 끼우기 | `common.registry.DefinitionReloader.apply(changes, write)` | 후보 검사(write=false), 승격(write=true) |
| step 스냅숏 | `runtime.workflow.snapshot.StepSnapshotRecorder` (`input/output/trace/tools/manifest.json`) | 실패 분석의 증거 |
| 재현테스트 | `runtime.replay.ReplayService` | 진화 후보를 싸게 먼저 걸러 내기 |
| 실행이 읽고 쓴 파일 | `AI_WORKFLOW_EXECUTION_FILE` | 결과 overlay 찾기, 증거 |
| 테스트 서버 | `tools.build.TestServerTool` (리비전 + overlay + 삭제 목록, DB는 원복 드라이버) | 채점 서버 |
| 화면 빌드 | `tools.build.FrontendBuildTool` | 채점의 화면 빌드 확인 |
| 프로젝트 정보 | `ai_management_project`, `_db`, `_revision` (테스트계정 `TEST_PASSWORD_ENC` 포함) | 평가 대상 프로젝트, 로그인 비밀값 |
| 승인 결정 | `WorkFlowExecutionService.decide(executionId, route, approved, approver, comment)` | 평가 실행의 자동 승인 |
| step 종료 알림 | `runtime.workflow.StepEndListener` | 지표를 step 끝에 저장 |
| 회차 통계 | `common.advisors.AgentCallStatsAdvisor` (회차·토큰·Tool 횟수, 지금은 로그만) | 지표 수집 |
| 프로젝트 Skill 골라 읽기 | Agent `skills.allowed: projects/${input.project_id}/**` | 학습한 지식을 전달하는 길 |

### 2.2 빈 곳

1. **진행 중인 실행이 정의 변경의 영향을 받는다.** 재개할 때만이 아니다.
   - `WorkFlowExecutionService`(228·306·333·390·454·692·717줄), `WorkFlowDeliverableService`(159), `SmRunService`(351), `ReplayService`(292·300)가 `workFlowRegistry.resolve()`로 **그때의 최신** Workflow를 읽는다.
   - `AgentStepExecutor`(50), `RouterStepExecutor`(51), `SupervisorStepExecutor`(53)가 step마다 최신 Agent를 읽는다.
   - `AgentExecutor`가 Skill(1107·1126)과 Sub Agent(1084·1087)를 부를 때마다 최신으로 읽는다.
   - 그래서 승인을 기다리는 사이, 또는 step 사이에 정의를 고치면 그 실행의 나머지가 새 정의로 돈다. 반복 평가에서 결과가 어느 버전의 것인지 말할 수 없다.
2. **실행이 어느 정의 버전으로 돌았는지 기록이 없다.** `AI_WORKFLOW_EXECUTION`에 버전 열이 없다.
3. **토큰·회차가 DB에 없다.** `AgentCallStats.begin()`을 부르는 곳이 없다.
4. **채점을 사람이 한다.** 자동인 것은 `regression.py` 22건뿐이고, 과제·정답·실행기가 저장소 밖 파일(`/app/testRuns`, `/app/testScenarios`)에 있다. 실행기는 step id, 앱 두 개, DB 비밀번호가 코드에 박혀 있다.

## 3. 용어: 학습과 진화

| | 학습 | 진화 |
|---|---|---|
| 바뀌는 것 | 실행 때 **읽는 지식**. 예: 이 프로젝트의 채번 테이블 위치, 상태코드 '30'의 뜻 | **일하는 방식**. 예: Agent md, 공통 Skill, Workflow yml, Tool 예산 |
| 영향 범위 | 프로젝트 하나 | 모든 프로젝트 |
| 저장 | DB `AI_LEARNING_ITEM`. 검증된 항목만 그 프로젝트의 가상 Skill(`projects/{ID}/engine-learned`)로 정의 묶음에 들어간다. 파일은 쓰지 않는다. | 정의 파일. 승격하면 `DefinitionReloader.apply(changes, true)`로 쓰고, 버전은 정의 묶음(4장)으로 남는다. |
| 증명 | 근거(파일:줄)가 실제로 있고, 원래 실패한 과제가 나아지며, 같은 프로젝트의 다른 과제가 나빠지지 않음 | 같은 과제 묶음을 지금 버전과 후보로 각각 N회 돌려 비교, 회귀 없음 |
| 승격 | 검증되면 자동 (결정 대기 ①) | 보고서를 보고 관리자가 [승격] (결정 대기 ①) |

Java 코드, 보안 설정, Tool 권한은 학습·진화 어느 쪽으로도 엔진이 바꾸지 못한다. 엔진은 "이런 엔진 수정이 필요해 보인다"는 보고만 남긴다.

## 4. M1: 정의 묶음 고정과 실행 지표

### 4.1 정의 묶음 (Definition Set)

**뜻:** Workflow·Agent·Skill 정의 전체의 한 시점 사본이다. 내용이 같으면 id도 같다.

- `SET_ID` = 정렬한 (경로, 내용 해시) 목록의 SHA-256 앞 16자.
- 들어가는 것: `workflows/**/*.yml`, `agents/**/*.md`, `skills/**` 아래 텍스트 파일 전부(SKILL.md와 참고 파일), 검증된 학습 항목으로 만든 가상 Skill.
- 빠지는 것: MCP 정의. MCP는 기동할 때 연결하므로 묶음에 넣지 않고, 해시만 기록한다.
- 파일 하나가 256KB를 넘으면 기동할 때 경고하고 해시만 넣는다(참고 파일이 큰 경우).

**저장 (PostgreSQL `dstone_ai`)**

```sql
CREATE TABLE IF NOT EXISTS AI_DEFINITION_TEXT (
    TEXT_HASH   VARCHAR(64) PRIMARY KEY,   -- 내용의 SHA-256
    TEXT        TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS AI_DEFINITION_SET (
    SET_ID         VARCHAR(16) PRIMARY KEY,
    PARENT_SET_ID  VARCHAR(16),            -- 이 묶음을 만들기 직전의 현재 묶음
    SOURCE         VARCHAR(20) NOT NULL,   -- BOOT / RELOAD / DESIGNER / LEARNING / CANDIDATE / ROLLBACK
    LABEL          VARCHAR(200),           -- 사람이 읽을 설명(예: "sm-verifier-agent 3.3.0 → 3.4.0")
    MCP_HASH       VARCHAR(64),
    CREATED_AT     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CREATED_BY     VARCHAR(100)
);
CREATE TABLE IF NOT EXISTS AI_DEFINITION_SET_FILE (
    SET_ID     VARCHAR(16) NOT NULL REFERENCES AI_DEFINITION_SET(SET_ID),
    PATH       VARCHAR(500) NOT NULL,      -- 정의 폴더 기준 경로
    TEXT_HASH  VARCHAR(64) NOT NULL REFERENCES AI_DEFINITION_TEXT(TEXT_HASH),
    PRIMARY KEY (SET_ID, PATH)
);
ALTER TABLE AI_WORKFLOW_EXECUTION ADD COLUMN IF NOT EXISTS DEFINITION_SET_ID VARCHAR(16);
```

내용은 해시로 한 번만 저장하므로, 묶음이 여러 개여도 바뀐 파일만큼만 늘어난다.

**새 클래스: `runtime.definitionset`**

- `DefinitionSet` (불변): `id()`, `workflows()`, `agents()`, `skills()` (각각 id → 검사를 마친 정의), `baseDir()`(Skill 참고 파일을 읽을 폴더), `resolveWorkflow(id, caller)`, `resolveAgent(id, caller)`, `findSkill(name)`, `isAgentAllowed(id, caller)`. 접근 검사 규칙은 지금 `WorkFlowRegistry.resolve`, `AgentRegistry.resolve/isAllowed`와 같다. 같은 코드를 정적 메서드로 빼서 둘이 함께 쓴다.
- `DefinitionSets` (bean)
  - `current()`: 지금 등록된 묶음.
  - `get(setId)`: 메모리 캐시(최근 20개)에 없으면 DB의 텍스트로 다시 만든다. 순서는 `DefinitionReloader`와 같다(Skill 검사 → Agent → Workflow). 다시 만든 묶음은 `{APP_HOME}/LOGS/dstone-ai-engine/definition-sets/{setId}/`에 파일로 풀어 둔다. Skill의 `baseDir`가 이 폴더를 가리켜야 Agent가 그 시점의 참고 파일을 `readFile`로 읽는다.
  - `build(changes, source, label)`: 현재 묶음 위에 changes(경로 → 내용, null은 삭제)를 얹어 검사하고, 통과하면 DB에 저장한 묶음을 돌려준다. **등록(install)하지 않는다.** 진화 후보와 학습 검증이 이것을 쓴다.
  - `publish(set)`: 현재 묶음으로 바꾼다. `DefinitionReloader`가 `install` 직후에 부른다.
- 기동 시: 레지스트리가 읽은 정의로 묶음을 만들고 저장해 `current`로 둔다(SOURCE=BOOT, 같은 내용이면 같은 id라 행이 늘지 않음).

**바꿀 곳**

| 파일 | 바꾸는 내용 |
|---|---|
| `WorkFlowExecutionService` | 제출할 때 `DEFINITION_SET_ID`에 현재 묶음(또는 지정한 묶음) 기록. 기존 실행을 다루는 모든 `workFlowRegistry.resolve(...)`(2.2의 줄)를 `definitionSets.of(execution).resolveWorkflow(...)`로. `submitAsync`에 `setId`를 받는 오버로드 추가(평가·후보 실행용). |
| `WorkFlowExecution`, `WorkFlowExecutionStore`, `WorkFlowExecutionDao.xml` | `definitionSetId` 필드와 열 |
| `AgentStepExecutor`, `RouterStepExecutor`, `SupervisorStepExecutor` | `agentRegistry.resolve` → 실행의 묶음 |
| `AgentExecutor` | Skill 목록·찾기, Sub Agent 찾기·허용 검사를 호출자가 넘긴 `DefinitionSet`으로. 공개 메서드에 `DefinitionSet` 인자를 받는 형태를 더하고, 기존 형태는 `current()`로 위임(채팅·SM 보조 화면). **ThreadLocal로 넘기지 않는다.** 백그라운드 Sub Agent는 다른 스레드에서 돌기 때문에 인자로 넘긴다. |
| `WorkFlowDeliverableService`, `SmRunService`(351), `ReplayService`(292·300·392) | 실행의 묶음으로 |
| `StaticCheckTool`(421) | Skill 목록을 실행의 묶음에서(StepRef의 실행 id로 찾음) |
| `DefinitionReloader.apply(write=true)` | install 뒤 `definitionSets.publish(...)`(SOURCE=RELOAD 또는 DESIGNER) |
| `resumePoint()` | "정의 버전이 시작할 때와 다름" 경고는 필요 없어지므로 뺀다. 묶음을 다시 만들 수 없을 때(텍스트 행 없음)만 막는다. |

- `DEFINITION_SET_ID`가 NULL인 옛 실행은 `current()`를 쓴다(지금 동작 그대로).
- 정의 목록 화면·디자이너·채팅은 지금처럼 현재 등록 정의를 본다.

### 4.2 실행 지표

```sql
CREATE TABLE IF NOT EXISTS AI_WORKFLOW_EXECUTION_METRIC (
    EXECUTION_ID       VARCHAR(36) NOT NULL REFERENCES AI_WORKFLOW_EXECUTION(EXECUTION_ID),
    STEP_ID            VARCHAR(100) NOT NULL,
    AGENT_ID           VARCHAR(200) NOT NULL,  -- Sub Agent도 따로 한 행
    MODEL              VARCHAR(200),
    CALLS              INT NOT NULL DEFAULT 0,  -- 이 step에서 이 Agent를 부른 횟수(재시도·forEach 포함)
    ROUNDS             INT NOT NULL DEFAULT 0,  -- LLM 회차
    PROMPT_TOKENS      BIGINT NOT NULL DEFAULT 0,
    COMPLETION_TOKENS  BIGINT NOT NULL DEFAULT 0,
    TOOL_CALLS         INT NOT NULL DEFAULT 0,
    GUARD_HITS         INT NOT NULL DEFAULT 0,  -- 반복·예산·재읽기 가드가 막은 횟수
    ELAPSED_MS         BIGINT NOT NULL DEFAULT 0,
    UPDATED_AT         TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (EXECUTION_ID, STEP_ID, AGENT_ID)
);
```

- `AgentCallStatsAdvisor`에 `StepRef`를 넘긴다(`AgentExecutor.buildSpec` 795줄에 이미 `stepRef`가 있다). 회차마다 bean `ExecutionMetrics`의 (실행, step, Agent) 칸에 더한다. 스레드와 상관없이 모이므로 백그라운드 Sub Agent도 잡힌다.
- 가드(`RepeatCallGuardCallback`, `ToolCallBudgetCallback`, `RereadGuardCallback`, `RedundantToolCallAdvisor`)가 막을 때 `ExecutionMetrics.guardHit(stepRef)`를 부른다.
- `StepEndListener.stepEnded`에서 그 step의 칸을 UPSERT(값을 더함)하고 메모리에서 지운다. 엔진이 죽어 못 쓴 회차는 잃는다. 이 손실은 문서에 적어 둔다.
- 실행 관리 화면의 기존 줄에 "토큰 입력 N / 출력 M"을 붙인다(줄을 늘리지 않는다).

### 4.3 M1 확인 방법

- 단위 테스트 (`WorkflowTestBase`, `ScriptedChatModel`)
  1. 승인 step이 있는 시험 Workflow를 돌려 승인 대기에 둔다 → 다음 step의 Agent 정의를 `DefinitionReloader.apply`로 바꾼다 → 승인한다 → 다음 step이 **옛** 프롬프트로 불렸는지 `ScriptedChatModel`이 받은 요청으로 확인한다.
  2. 같은 시험을 엔진 재기동 흉내(캐시 비우기) 뒤 다시 → DB 텍스트로 묶음을 다시 만들어 옛 정의로 도는지.
  3. 내용이 같은 정의를 두 번 reload해도 묶음 행이 하나인지.
  4. Sub Agent·Skill 참고 파일이 묶음의 폴더에서 읽히는지.
  5. 지표: 회차 3번, Tool 2번인 각본으로 돌려 `AI_WORKFLOW_EXECUTION_METRIC` 값이 맞는지.
- 테스트는 main의 `conf/definitions`를 그대로 쓰는 규칙이 있다. 시험 Workflow는 이미 있는 `workflows/test/`를 쓰고, 정의 변경은 테스트 안에서 `apply(changes, write=false)` 경로로 만든 묶음(`build`)을 써서 파일을 건드리지 않는다.
- 받아들임 기준: 위 5개 통과, 기존 테스트 전부 통과, 실제 sm-workflow 한 번이 끝까지 돌고 실행에 묶음 id와 지표가 남음.

## 5. M2: 반복 평가

### 5.1 원칙

- **판정은 Java가 한다.** HTTP 응답, SQL 결과, 빌드 성공 여부로만 판정한다. LLM이 판정하는 확인 항목은 만들지 않는다. 기계로 못 보는 것은 "사람 확인" 항목으로 두고, 결과 화면에서 사람이 판정을 입력한다.
- **정답은 Agent가 읽지 못한다.** 5.7절.
- **같은 조건을 다시 만든다.** 정의 묶음 고정(M1), 프로젝트 기준 리비전 고정, 평가 DB 초기화, 승인 정책 고정.
- **흔들림을 잰다.** 같은 과제를 N회(기본 3) 돌려 항목별 통과 횟수를 본다.

### 5.2 테이블

```sql
-- 평가에 쓰는 프로젝트 설정. 프로젝트관리(ai_management_project)에 등록된 프로젝트여야 한다.
CREATE TABLE IF NOT EXISTS AI_BENCH_PROJECT (
    PROJECT_ID         VARCHAR(50) PRIMARY KEY REFERENCES ai_management_project(PROJECT_ID) ON DELETE CASCADE,
    BASE_REVISION      VARCHAR(100) NOT NULL,   -- ai_management_project_revision.REVISION. 평가는 늘 이 리비전에서 시작
    EVAL_DB_NAME       VARCHAR(50)  NOT NULL,   -- ai_management_project_db.DB_NAME. 평가 전용 DB
    EVAL_DB_CONFIRMED_BY  VARCHAR(100),         -- "평가 전용, 지워도 됨"을 확인한 관리자. 비어 있으면 초기화 거부
    EVAL_DB_CONFIRMED_AT  TIMESTAMPTZ,
    RESET_SCRIPTS      TEXT NOT NULL,           -- 기준 리비전 소스 기준 SQL 파일 경로, 한 줄에 하나(예: db/01-schema.sql)
    OVERLAY_PATTERN    VARCHAR(300) NOT NULL,   -- 요청 폴더 기준. 가장 최근 것 하나(예: */dev-resources)
    DELETE_LIST_PATTERN VARCHAR(300),           -- 요청 폴더 기준(예: */dev-resources/_delete-files.txt)
    FRONTEND_DIR       VARCHAR(300),            -- 화면 빌드 폴더(소스 기준). 비면 화면 빌드 확인 안 함
    MEMO               TEXT,
    UPDATED_AT         TIMESTAMPTZ NOT NULL DEFAULT now(),
    UPDATED_BY         VARCHAR(100)
);
-- 과제: 요청 하나
CREATE TABLE IF NOT EXISTS AI_BENCH_TASK (
    TASK_ID        VARCHAR(50) PRIMARY KEY,     -- 예: testReactApp-I2
    PROJECT_ID     VARCHAR(50) NOT NULL REFERENCES AI_BENCH_PROJECT(PROJECT_ID) ON DELETE CASCADE,
    WORKFLOW_ID    VARCHAR(100) NOT NULL,
    TITLE          VARCHAR(200) NOT NULL,
    KIND           VARCHAR(20),                 -- 사람이 묶어 보는 분류(예: 신규 / 영향). 엔진은 해석하지 않음
    REQUEST_TEXT   TEXT NOT NULL,               -- 00.request.md에 그대로 쓸 내용
    USE_YN         CHAR(1) NOT NULL DEFAULT 'Y',
    MEMO           TEXT,                        -- 사람용(놓치기 쉬운 곳 등). Agent에게 가지 않음
    SORT_ORDER     INT NOT NULL DEFAULT 0,
    UPDATED_AT     TIMESTAMPTZ NOT NULL DEFAULT now(),
    UPDATED_BY     VARCHAR(100)
);
-- 확인 묶음: 차례대로 도는 확인 항목들. TASK_ID가 비면 그 프로젝트 모든 과제에 도는 회귀 묶음
CREATE TABLE IF NOT EXISTS AI_BENCH_CHECK_GROUP (
    GROUP_ID     VARCHAR(50) PRIMARY KEY,
    PROJECT_ID   VARCHAR(50) NOT NULL REFERENCES AI_BENCH_PROJECT(PROJECT_ID) ON DELETE CASCADE,
    TASK_ID      VARCHAR(50) REFERENCES AI_BENCH_TASK(TASK_ID) ON DELETE CASCADE,
    NAME         VARCHAR(200) NOT NULL,
    SORT_ORDER   INT NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS AI_BENCH_CHECK (
    GROUP_ID     VARCHAR(50) NOT NULL REFERENCES AI_BENCH_CHECK_GROUP(GROUP_ID) ON DELETE CASCADE,
    SEQ          INT NOT NULL,
    KIND         VARCHAR(20) NOT NULL,          -- HTTP / SQL / FRONTEND_BUILD / MANUAL
    NAME         VARCHAR(200) NOT NULL,         -- 결과 화면에 보일 이름(예: "PS00002 보너스 + 환급")
    SPEC_JSON    JSONB NOT NULL,                -- 5.3절
    PRIMARY KEY (GROUP_ID, SEQ)
);
-- 승인 정책: 평가 실행이 승인 대기에 서면 어떻게 결정할지. Workflow별 기본값 + 과제별 덮어쓰기
CREATE TABLE IF NOT EXISTS AI_BENCH_POLICY (
    WORKFLOW_ID  VARCHAR(100) NOT NULL,
    TASK_ID      VARCHAR(50) NOT NULL DEFAULT '*',   -- '*'는 Workflow 기본값
    STEP_ID      VARCHAR(100) NOT NULL,
    VISIT        INT NOT NULL DEFAULT 1,             -- 그 승인 step에 몇 번째 섰을 때인지(0이면 매번)
    ROUTE        VARCHAR(200) NOT NULL,              -- 고를 승인 단추 이름
    COMMENT      TEXT,                               -- 결정에 붙일 의견(없으면 비움)
    ACTION_JSON  JSONB,                              -- 결정 전에 할 일(5.4절). 없으면 NULL
    PRIMARY KEY (WORKFLOW_ID, TASK_ID, STEP_ID, VISIT)
);
-- Workflow별 평가 설정: 엔진 자체 판정을 어디서 읽는지
CREATE TABLE IF NOT EXISTS AI_BENCH_WORKFLOW (
    WORKFLOW_ID        VARCHAR(100) PRIMARY KEY,
    SELF_VERDICT_PATH  VARCHAR(300),   -- 실행 state에서 자체 판정 목록을 읽는 경로(예: state.verifyAll). 항목마다 result 필드
    SELF_VERDICT_FIELD VARCHAR(100)    -- 항목의 판정 필드 이름(예: result). 값 PASS/FAIL/BLOCKED 를 센다
);
-- 평가 실행 한 번(과제 여러 개 × N회)
CREATE TABLE IF NOT EXISTS AI_BENCH_RUN (
    RUN_ID             VARCHAR(36) PRIMARY KEY,
    PURPOSE            VARCHAR(20) NOT NULL,     -- BASELINE / CANDIDATE / LEARNING / SCORE_ONLY
    LABEL              VARCHAR(200),
    DEFINITION_SET_ID  VARCHAR(16) NOT NULL,
    ENGINE_BUILD       VARCHAR(100),             -- 엔진 jar 버전·빌드 시각(가능하면 git 커밋)
    REPEAT_COUNT       INT NOT NULL DEFAULT 3,
    TOKEN_LIMIT        BIGINT,                   -- 넘으면 남은 회차를 돌리지 않음
    CANDIDATE_ID       VARCHAR(36),              -- PURPOSE=CANDIDATE일 때
    LEARNING_ITEM_ID   VARCHAR(36),              -- PURPOSE=LEARNING일 때
    STATUS             VARCHAR(20) NOT NULL,     -- QUEUED / RUNNING / DONE / STOPPED / FAILED
    STOP_REASON        TEXT,
    CREATED_AT         TIMESTAMPTZ NOT NULL DEFAULT now(),
    CREATED_BY         VARCHAR(100),
    FINISHED_AT        TIMESTAMPTZ
);
CREATE TABLE IF NOT EXISTS AI_BENCH_RUN_TASK (
    RUN_ID         VARCHAR(36) NOT NULL REFERENCES AI_BENCH_RUN(RUN_ID) ON DELETE CASCADE,
    TASK_ID        VARCHAR(50) NOT NULL,
    ROUND          INT NOT NULL,
    EXECUTION_ID   VARCHAR(36),               -- 그 회차의 Workflow 실행
    STATUS         VARCHAR(20) NOT NULL,      -- WAITING / RUNNING / SCORING / DONE / POLICY_MISS / ERROR / SKIPPED
    MESSAGE        TEXT,                      -- 멈춘 이유(예: 정책에 없는 승인 step05, 단추 [...])
    WORKFLOW_STATUS VARCHAR(20),              -- 실행의 끝 상태
    SELF_PASS      INT, SELF_FAIL INT, SELF_BLOCKED INT,
    PROMPT_TOKENS  BIGINT, COMPLETION_TOKENS BIGINT,
    ELAPSED_MS     BIGINT,
    STARTED_AT     TIMESTAMPTZ, FINISHED_AT TIMESTAMPTZ,
    PRIMARY KEY (RUN_ID, TASK_ID, ROUND)
);
CREATE TABLE IF NOT EXISTS AI_BENCH_CHECK_RESULT (
    RUN_ID      VARCHAR(36) NOT NULL,
    TASK_ID     VARCHAR(50) NOT NULL,
    ROUND       INT NOT NULL,
    GROUP_ID    VARCHAR(50) NOT NULL,
    SEQ         INT NOT NULL,
    RESULT      VARCHAR(20) NOT NULL,         -- PASS / FAIL / ERROR(호출 자체 실패) / NOT_RUN(앞 항목 때문에 못 돎) / MANUAL_PENDING / MANUAL_PASS / MANUAL_FAIL
    ACTUAL      TEXT,                         -- 실제 값(2,000자까지)
    MESSAGE     TEXT,
    JUDGED_BY   VARCHAR(100),                 -- MANUAL 판정자
    PRIMARY KEY (RUN_ID, TASK_ID, ROUND, GROUP_ID, SEQ)
);
```

### 5.3 확인 항목 형식 (`SPEC_JSON`)

로직은 넣지 않는다. 값을 읽는 경로와 비교만 있다. 묶음 안에서 앞 항목이 꺼낸 값을 `${이름}`으로 쓴다. `${secret:testPassword}`는 프로젝트관리의 테스트계정 비밀번호로 바뀌고, 결과·로그에는 `****`로 남는다.

```json
{ "kind": "HTTP",
  "method": "POST", "path": "/api/cst/persons",
  "body": {"relPrsnNm": "시험고객", "custClsCd": "01"},
  "expectStatus": "2xx",                     // 기본 2xx. "error"는 4xx/5xx가 나야 통과(오류가 나야 하는 시험)
  "extract": {"person": "$[?(@.relPrsnNm=='시험고객')].relPrsnId"},   // 이 응답에서 값을 꺼내 묶음 변수로. 배열이면 첫 값
  "then": {"get": "/api/cst/persons"},       // 선택: 꺼낼 값을 다른 GET으로 읽을 때
  "expect": [ {"path": "$.invtAmt", "equals": 100000} ]
}
{ "kind": "SQL", "db": "eval",               // 평가 DB(테스트 서버와 같은 연결이라 커밋 안 된 값도 보임)
  "sql": "SELECT COUNT(*) FROM TB_X WHERE CUST_ID = '${person}'",
  "expect": [ {"path": "$[0][0]", "equals": 1} ] }
{ "kind": "FRONTEND_BUILD" }                 // AI_BENCH_PROJECT.FRONTEND_DIR을 빌드해 성공이면 통과
{ "kind": "MANUAL", "guide": "새 화면에서 새로고침해도 404가 나지 않는다" }
```

- 비교: `equals`(숫자·문자·JSON 배열/객체를 구조로 비교, 배열 순서 무시 옵션 `anyOrder`), `notEquals`, `exists`, `contains`.
- JSONPath는 `com.jayway.jsonpath:json-path`를 쓴다(Spring Boot가 버전 관리. pom에 추가).
- 묶음 안에서 HTTP 호출이 예상과 다르게 실패하면 그 항목은 ERROR, 남은 항목은 NOT_RUN이다. 다른 묶음은 계속 돈다.
- 화면 빌드 항목은 뒤 항목에 넘기는 값이 없으므로 ERROR여도 묶음을 멈추지 않는다. 화면 파일을 바꾸지 않은 결과는 통과로 본다(화면은 기준 리비전 그대로).
- 승인에서 SQL이 반영되지 않고 끝난 회차는 채점 전에 승인 정책의 파일 패턴에 맞는 SQL을 반영한다(`checkDdlApplied`는 CREATE·INSERT만 봐서 UPDATE만 있는 문서는 승인 없이 지나간다). 확인용 SELECT는 건너뛴다.
- [다시 채점]: 끝났거나 멈춘 평가의 DONE 회차를 지금의 확인 항목으로 LLM 없이 다시 채점한다. 사람이 판정한 항목은 남긴다. 채점 중 끊긴 회차를 이어 돌릴 때도 실행이 이미 끝났으면 채점만 한다.
- 로그인 세션: 묶음마다 쿠키 저장소 하나를 쓴다.
- **확인 항목 자체의 점검:** 과제를 등록하면 [기준 리비전에서 확인 항목 돌려 보기]로 LLM 없이 기준 리비전 그대로 채점한다. 회귀 묶음은 모두 통과해야 하고, 과제의 인수 묶음은 실패하는 것이 정상이다. 기준 리비전에서 통과하는 인수 항목에는 "개발 전에도 통과함 - 변별력 없음" 표시를 붙인다.

### 5.4 승인 정책의 "결정 전에 할 일" (`ACTION_JSON`)

지금은 DDL 반영 하나만 필요하다. 범용으로 만든다.

```json
{ "type": "APPLY_SQL_FROM_FILES",
  "files": "**/03-3*.md",          // 이 실행이 쓴 파일(AI_WORKFLOW_EXECUTION_FILE, WRITE) 중 경로 패턴. 가장 최근 것 기준
  "block": "sql",                   // ```sql 코드 블록만 모음
  "db": "eval" }
```

- 실행 결과는 `AI_BENCH_RUN_TASK.MESSAGE`에 반영 문장 수와 오류를 남긴다. 반영한 SQL 전체는 채점 때 다시 반영할 수 있게 회차 기록(`AI_BENCH_RUN_TASK`의 별도 열 `APPLIED_SQL TEXT`)에 둔다.
- 반영에 실패하면 단추를 고르지 않고 POLICY_MISS로 멈춘다.

### 5.5 실행 흐름 (`improve.bench.BenchRunner`)

평가 실행은 한 번에 하나만 돈다(평가 DB가 하나라서). `WorkFlowThreadPools`가 아니라 단일 스레드 실행기에 둔다.

**끊겨도 이어 간다.** 사용자가 WSL을 끄거나 엔진이 내려가는 일이 잦다.
- 평가를 맡은 엔진은 30초마다 `AI_BENCH_RUN.HEARTBEAT_AT`을 남긴다. 3분 넘게 소식이 없는 QUEUED·RUNNING 평가는 어느 엔진이든 30초마다 STOPPED("엔진 재기동")로 바꾸고 하던 회차는 ERROR("중단됨")로 둔다. 같은 DB에 시험 사본 엔진을 띄워도 살아 있는 평가는 건드리지 않는다.
- 한 회차는 `dstone.ai.bench.round-timeout-minutes`(기본 240분)를 넘기면 ERROR("시간 초과")로 끝내고 실행은 그대로 둔다. 결정이 409(먼저 결정됨)가 아닌 이유로 거절되면 다시 하지 않고 POLICY_MISS로 멈춘다.
- 화면의 [이어서 돌리기]는 DONE인 회차를 건너뛰고, 중단된 회차는 DB 초기화부터 새로 시작한다. 같은 RUN_ID에 이어서 기록하므로 결과 표가 하나로 모인다.
- 설정 `bench.resume-on-boot`(기본 false)를 켜면 엔진이 뜰 때 STOPPED("엔진 재기동") 평가를 자동으로 이어 간다.

과제 × 회차마다:

1. **초기화**: 평가 DB의 테이블·뷰를 모두 지우고 `RESET_SCRIPTS`를 기준 리비전 소스에서 차례로 실행한다. 확인자(`EVAL_DB_CONFIRMED_BY`)가 없으면 거부한다.
2. **요청 폴더**: `{작업 루트}/bench/{RUN_ID}/{TASK_ID}/{ROUND}/00.request.md`에 `REQUEST_TEXT`를 쓴다. `## 프로젝트ID`와 `## 프로젝트리비전` 절은 엔진이 붙인다. 정답·확인 항목은 이 폴더에 쓰지 않는다.
3. **제출**: `submitAsync(workflow, ..., setId=RUN의 DEFINITION_SET_ID, requestedBy="engine-bench")`.
4. **진행**: 20초마다 상태를 본다. 승인 대기면 정책을 찾아 결정하고(5.4의 할 일 먼저), 정책이 없으면 POLICY_MISS로 멈춘다. 실행은 FAILED로 끝내지 않고 승인 대기 그대로 둔다. 화면에서 사람이 이어서 결정할 수 있다.
5. **토큰 상한**: 회차가 끝날 때마다 평가 전체 합계를 보고, 넘었으면 남은 회차를 SKIPPED로 두고 STOPPED.
6. **채점**: 실행이 DONE이면 `OVERLAY_PATTERN`으로 결과 폴더를 찾고, DB를 다시 초기화한 뒤 반영했던 SQL을 다시 반영한다. 그다음 테스트 서버(기준 리비전 + overlay + 삭제 목록)를 띄우고 회귀 묶음 → 과제 묶음 순으로 확인한 뒤 서버를 내린다.
   - 테스트 서버는 Tool(`startTestServer`)이 아니라 서비스 메서드로 부른다. `TestServerTool`의 기동·정지 로직을 `TestServerService`로 빼고, Tool과 평가가 함께 쓴다. 평가의 서버 키는 `bench:{RUN_ID}:{TASK_ID}:{ROUND}`.
   - 테스트 서버는 DB 변경을 원복 드라이버로 받으므로, 채점 중 데이터 변경은 내릴 때 원복된다.
7. **자체 판정**: `AI_BENCH_WORKFLOW.SELF_VERDICT_PATH`가 있으면 실행 state에서 PASS/FAIL/BLOCKED 수를 세어 둔다.
8. **기록**: 회차의 토큰·시간은 M1 지표에서 합산한다.

"채점만 하기"(`PURPOSE=SCORE_ONLY`): 이미 끝난 실행 id를 주면 4번까지 건너뛰고 6번부터 한다. 옛 결과를 새 확인 항목으로 다시 채점할 때 쓴다(5.8절 이관 확인).

**sm-workflow 쪽 변경(정의 파일, 범용)**: step "003-프로젝트 리비전 정하기"가 지금은 `refresh: true`로 늘 새로 받는다. 요청서에 `## 프로젝트리비전` 절이 있으면 그 리비전을 쓰게 한다.
- 요청서에서 그 절을 읽는 TOOL step을 하나 더한다(`readMarkdownSection`, 없으면 빈 값. 새 step id는 지금 최댓값 + 1).
- `resolveProjectRevision`에 `revision` 인자를 더하고, 값이 있으면 refresh하지 않고 그 리비전으로 `resolveAndPin` 한다.
- 사람이 쓰는 요청서에도 쓸모 있는 기능("이 리비전 기준으로")이라 평가 전용이 아니다.

### 5.6 결과 지표 (반복 평가 화면)

과제 × 회차 표에 한 줄씩:
- 끝 상태, 빌드(서버/화면), 회귀 통과 수/전체, 인수 통과 수/전체, 사람 확인 대기 수
- 엔진 자체 판정(PASS/FAIL/BLOCKED)과 실제 판정의 어긋남: "엔진은 모두 PASS인데 인수 실패" 수
- 시간, 입력/출력 토큰

평가 전체 요약:
- 인수 통과율, 회귀 통과율, 완료율(DONE 비율), 첫 시도 통과율(재개발 결정 없이 통과)
- **흔들림**: 확인 항목마다 N회 중 통과 횟수. 0 < 통과 < N 인 항목의 비율
- 평균 시간, 토큰 합계, 통과 한 건당 토큰

두 평가 비교(같은 과제 묶음): 항목별 통과 횟수 차이, 새로 실패한 항목(회귀 의심), 새로 통과한 항목, 토큰·시간 차이.

### 5.7 정답 격리

| 경로 | 막는 방법 |
|---|---|
| DB 조회 Tool(`DbQueryTool`) | 프로젝트관리 DB와 설정의 연결만 연다. 엔진 자신의 DB(`spring.datasource.url`)와 같은 연결은 목록에서 뺀다(`DbQueryTool.connections()`, 비교는 `common.project.JdbcUrls`). |
| HTTP Tool(`HttpCallTool`) | `allowed-hosts`에 등록한 호스트만. 엔진 자신(같은 컴퓨터의 `server.port`)은 등록돼 있어도 거부한다(`isEngineItself`). |
| 브라우저 MCP | 엔진의 평가 API는 `/api/**`가 아니라 **`/console/management/improve/**`**에 둔다. `ConsoleLoginFilter`가 관리자 로그인만 통과시키므로(dstone-common, 106줄), 로그인 세션이 없는 브라우저는 읽지 못한다. |
| 파일 | 요청 폴더에는 요청문만 쓴다. 확인 항목·기대값은 파일로 쓰지 않는다. 파일 Tool은 경로 제한이 없으므로, 정답이 담긴 파일(옛 정답표 등)을 Agent가 읽을 수 있는 디스크에 두지 않는다. MyBatis DEBUG 로그를 켜면 확인 항목이 로그 파일에 남으므로 평가 중에는 켜지 않는다. |
| 다른 회차 | 앞 회차의 결과 폴더도 같은 디스크에 있어 막지는 못한다. 실행의 읽기 기록(`AI_WORKFLOW_EXECUTION_FILE` READ)에 다른 회차 폴더가 있으면 회차 메시지에 "주의: 다른 회차 폴더를 읽음"을 붙인다(검색 Tool로 훑은 것은 잡지 못함). |
| 승인 정책의 의견 | 결정과 함께 Agent에게 간다(`${decisions}`). 화면에 "정답을 쓰지 말라"는 안내를 둔다. |
| 실패 분석 Agent | 실패한 항목의 이름, 기대값, 실제값을 받는다. 개발 Agent가 아니므로 괜찮지만, 그 출력이 학습 항목이 될 때 기대값이 새지 않게 6.4절의 검사를 거친다. |

**평가 DB 안전장치(M2-R 리뷰 반영)**
- 확인(`EVAL_DB_CONFIRMED_BY`)과 함께 그때의 연결 지문(다듬은 주소|계정, `EVAL_DB_CONFIRMED_URL`)을 남긴다. 프로젝트관리에서 연결이 바뀌면 초기화·반영을 거부하고 다시 확인받는다. 엔진 자신의 DB는 확인부터 거부한다.
- 지우기는 연결의 현재 DB(MySQL)·기본 스키마(PostgreSQL)의 것만, 이름 앞에 DB·스키마를 붙여 지운다. 현재 DB를 알 수 없으면 거부한다. 잠금은 30초까지만 기다린다(다른 실행의 테스트 서버가 커밋하지 않은 연결을 쥐고 있으면 MySQL DROP이 끝없이 기다리므로).
- Agent가 쓴 SQL(`APPLY_SQL_FROM_FILES`, 채점 때 재반영)은 믿지 않는다. 문장을 모두 검사해 하나라도 걸리면 아무것도 실행하지 않는다: 테이블·뷰·인덱스·시퀀스 DDL, INSERT/UPDATE/DELETE/TRUNCATE, COMMENT ON만 받고, 대상에 다른 DB·스키마가 붙었거나 파일·서버를 건드리는 구문(INTO OUTFILE, LOAD_FILE, pg_read_file, RENAME TO 다른DB.표 등)이 있으면 거부한다. 그래도 평가 DB 계정에는 그 DB 권한만 주는 것을 권한다.

### 5.8 이관과 삭제 (`/app/testRuns`, `/app/testScenarios`)

1. 평가 프로젝트 등록: testReactApp, testVueApp. 평가 DB는 지금 쓰는 `testReact`, `testVue`를 그대로 쓴다(사본을 만들지 않음). 사용자: 대상 앱 DB는 어떻게 해도 상관없다(12-12). 평가 전용 확인(`EVAL_DB_CONFIRMED_BY`)은 고객 현장에서 실제 DB를 지우지 않게 하는 제품 안전장치라 그대로 둔다. 평가 DB 확인, `RESET_SCRIPTS` = `db/01-schema.sql … db/05-history.sql`, 기준 리비전 = 지금 커밋(`68b5fd8`, `10b3a69`)으로 빌드한 리비전.
2. 과제 20건: `02-AI-검증-과제.md`의 요청문.
3. 회귀 묶음: `regression.py`의 S1~S6을 HTTP 확인 항목으로 옮긴다. `items()`처럼 목록을 맵으로 바꾸는 곳은 항목을 나눠 하나씩 비교한다.
4. 인수 묶음: `03-정답표.md`의 기대 금액·확인 항목. 기존 API로 볼 수 없는 것(신규 화면의 동작 등)은 MANUAL.
5. 승인 정책: `run.py`의 규칙(요구 명세 리뷰 불통과 → "요구사항분석서 수정", 영향도 → "승인(설계진행)", 설계 → "승인(개발진행, 서버 검증)", 개발 → "승인(완료)", DDL 승인 → SQL 반영 후 "DDL 반영함").
6. **이관 확인**: `/app/testRuns/{앱}/{과제}/2*/`에 남은 옛 결과 3건을 "채점만 하기"로 다시 채점해서 `채점.md`의 회귀·인수 판정과 같은지 본다. 다르면 확인 항목을 고친다.
7. 확인되면 **사용자에게 묻고** 두 폴더를 지운다. 이관 내용은 앱 전용이므로 저장소에 넣지 않는다. 이관 입력에 쓰는 스크립트는 `/app/dstone/temp/`에 둔다.
8. 지난 채점 결과를 어떻게 남길지는 결정 대기 ②.

### 5.9 화면

관리자 > 엔진개선 아래 서브메뉴 넷. 메뉴 id: `IMPROVE`(묶음), `IM_TASK`, `IM_BENCH`, `IM_LEARN`, `IM_EVOLVE`. `03-create-data` SQL과 기존 DB에 넣을 upgrade SQL(`05-upgrade-improve-postgresql-dstone-ai.sql`)을 함께 만든다. 화면은 `static/ai/admin/improve/`에 두고 기존 관리 화면의 모양과 `console.js`를 쓴다.

- **평가 과제**: 왼쪽 프로젝트 목록 → 프로젝트 설정(평가 DB 확인 단추 포함) / 과제 목록 / 과제 상세(요청문, 인수 묶음 편집, [기준 리비전에서 돌려 보기]) / 회귀 묶음 편집 / 승인 정책 편집(step은 name으로 보이고 id는 작게).
- **반복 평가**: 평가 목록 → [새 평가](과제 고르기, 횟수, 토큰 상한, 정의 묶음=현재 기본, 예상 토큰 = 같은 과제 지난 평균 × 횟수) → 진행 표(5.6) → 항목 실패를 누르면 그 실행의 step 화면과 스냅숏으로 이동 → 사람 확인 항목 판정 입력 → 두 평가 비교.
- 학습 기록, 개선 후보: 6·7장.

### 5.10 M2 확인 방법

- 단위: 확인 항목 해석기(JSONPath 추출·비교·변수·secret 가리기·오류 처리), 승인 정책 찾기(VISIT, 과제별 덮어쓰기), 패턴으로 overlay 찾기, 평가 DB 확인 없이 초기화 거부.
- 통합: testReactApp으로 [기준 리비전에서 돌려 보기] → 회귀 22건 통과(지금 `regression.py`와 같은 결과).
- 실제: 과제 하나를 N=1로 처음부터 끝까지. 그다음 5.8의 이관 확인.
- 받아들임 기준: 옛 결과 3건의 재채점이 `채점.md`와 같음, 같은 평가를 다시 시작해도 같은 묶음·리비전으로 돎, 정답 격리 검사(5.7) 단위 테스트 통과.

## 6. M3·M4: 실패 분석과 학습

### 6.1 실패 분석은 Workflow로 만든다

엔진의 방식(Workflow → Step → Agent → Tool)을 그대로 쓴다. 정의는 `workflows/improve/improve-failure-analysis.yml`, Agent는 `agents/improve/improve-failure-analyst-agent.md`.

입력: 평가 회차(RUN_ID, TASK_ID, ROUND) 또는 실제 운영 실행 id + 사람의 재개발 의견.

1. TOOL: 실패 묶음 모으기. 실패한 확인 항목(이름, 기대, 실제), 실행의 step 목록과 각 step의 성공 여부, 승인 의견(`${decisions}`).
2. TOOL: 의심 step의 증거 목록. 스냅숏의 `input/output/tools.json`과 `AI_WORKFLOW_EXECUTION_FILE`의 경로만(내용은 Agent가 필요할 때 `readFile`).
3. AGENT `improve-failure-analyst-agent`: 분류와 원인. 출력 스키마는 6.2.
4. TOOL: 증거 검사. Agent가 적은 파일 경로·줄이 실제로 있는지, 인용한 문장이 그 파일에 있는지 Java가 확인한다. 없는 증거는 지우고, 증거가 하나도 남지 않으면 신뢰도를 LOW로 내린다.
5. TOOL: 저장(`AI_IMPROVE_FAILURE`).

실패 분석 Agent의 Skill은 `.claude/docs/ai-engine-agent-principles.md`의 실패 분류법을 옮긴 `skills/improve/failure-classification/SKILL.md`로 둔다.

### 6.2 실패 기록

```sql
CREATE TABLE IF NOT EXISTS AI_IMPROVE_CATEGORY (   -- 분류 코드. 행을 더하면 새 분류가 된다
    CATEGORY_CD  VARCHAR(30) PRIMARY KEY,           -- ENGINE / INPUT / TOOL / WORKFLOW / SKILL / MODEL / PROMPT 로 시작
    NAME         VARCHAR(100) NOT NULL,
    FIX_KIND     VARCHAR(20) NOT NULL,              -- LEARNING / DEFINITION / ENGINE_REPORT / NONE : 이 분류가 기본으로 가는 길
    DESCRIPTION  TEXT
);
CREATE TABLE IF NOT EXISTS AI_IMPROVE_FAILURE (
    FAILURE_ID      VARCHAR(36) PRIMARY KEY,
    RUN_ID VARCHAR(36), TASK_ID VARCHAR(50), ROUND INT,   -- 평가에서 왔을 때
    EXECUTION_ID    VARCHAR(36) NOT NULL,
    PROJECT_ID      VARCHAR(50),
    DEFINITION_SET_ID VARCHAR(16),
    STAGE_STEP_ID   VARCHAR(100),          -- 원인이 생긴 step
    CATEGORY_CD     VARCHAR(30) NOT NULL REFERENCES AI_IMPROVE_CATEGORY(CATEGORY_CD),
    SYMPTOM         TEXT NOT NULL,         -- 보이는 현상(실패한 확인 항목)
    DIRECT_CAUSE    TEXT,
    ROOT_CAUSE      TEXT,
    CONTRIBUTING    TEXT,
    PREVENTABLE     CHAR(1),               -- Y / N(외부 요인)
    EVIDENCE_JSON   JSONB NOT NULL,        -- [{path, line, quote, checked: true/false}]
    CONFIDENCE      VARCHAR(10) NOT NULL,  -- HIGH / MEDIUM / LOW
    FIX_KIND        VARCHAR(20) NOT NULL,
    FIX_PROPOSAL    TEXT,                  -- 무엇을 바꾸면 될지(사람용)
    ANALYZED_BY     VARCHAR(200) NOT NULL, -- agent id@version 또는 사람 id
    HUMAN_CATEGORY_CD VARCHAR(30),         -- 사람이 다시 분류했다면(맞춤 비율 계산용)
    STATUS          VARCHAR(20) NOT NULL,  -- NEW / LEARNING / CANDIDATE / REPORTED / CLOSED
    CREATED_AT      TIMESTAMPTZ NOT NULL DEFAULT now()
);
```

분류를 Agent에 맡기기 전에 맞춰 본다. 처음 20건은 사람(또는 Claude Code)도 분류하고(`HUMAN_CATEGORY_CD`), 둘이 맞는 비율을 학습 기록 화면에 보인다. 맞춤이 70% 미만이면 Agent 분류로는 학습·진화 후보를 자동으로 만들지 않는다(설정 `dstone.ai.improve.analysis.min-agreement`, 기본 0.7).

### 6.3 학습 항목

```sql
CREATE TABLE IF NOT EXISTS AI_LEARNING_ITEM (
    ITEM_ID          VARCHAR(36) PRIMARY KEY,
    PROJECT_ID       VARCHAR(50) NOT NULL,
    KIND             VARCHAR(30) NOT NULL,   -- CONVENTION(관례) / DATA_RULE(코드값·채번) / PITFALL(자주 틀리는 곳) / ENVIRONMENT
    TEXT             TEXT NOT NULL,          -- Agent가 읽을 문장. "언제 → 무엇을" 모양, 300자까지
    APPLIES_WHEN     TEXT,                   -- 적용 조건(사람·Agent용)
    EVIDENCE_JSON    JSONB NOT NULL,         -- 근거: 기준 리비전 소스의 파일:줄 + 인용
    SOURCE_REVISION  VARCHAR(100) NOT NULL,  -- 근거를 확인한 프로젝트 리비전
    ORIGIN_FAILURE_ID VARCHAR(36),
    STATUS           VARCHAR(20) NOT NULL,   -- HYPOTHESIS / VERIFYING / VERIFIED / REJECTED / EXPIRED / ROLLED_BACK
    CONFIDENCE       VARCHAR(10) NOT NULL,
    VERSION          INT NOT NULL DEFAULT 1,
    VERIFY_RUN_ID    VARCHAR(36),
    VERIFY_RESULT    TEXT,                   -- 검증 결과 요약(예: "원래 실패 0/3 → 3/3, 다른 과제 회귀 0")
    USE_COUNT        INT NOT NULL DEFAULT 0, -- 이 항목이 든 Skill을 Agent가 읽은 횟수
    CREATED_AT       TIMESTAMPTZ NOT NULL DEFAULT now(),
    VERIFIED_AT      TIMESTAMPTZ,
    REVIEW_AT        TIMESTAMPTZ             -- 이때 다시 확인(기본 90일 뒤)
);
CREATE TABLE IF NOT EXISTS AI_LEARNING_ITEM_HISTORY (   -- 상태·문장이 바뀔 때마다 한 행
    ITEM_ID VARCHAR(36) NOT NULL, VERSION INT NOT NULL, STATUS VARCHAR(20) NOT NULL,
    TEXT TEXT NOT NULL, REASON TEXT, CHANGED_BY VARCHAR(100), CHANGED_AT TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (ITEM_ID, VERSION, STATUS)
);
```

### 6.4 학습 흐름

1. **후보 만들기**: FIX_KIND=LEARNING인 실패 기록에서 `improve-learning-writer-agent`가 문장 하나를 만든다(Workflow `improve-learning`). 이어서 Java가 검사한다.
   - 근거 파일:줄과 인용이 기준 리비전 소스에 실제로 있는가
   - 그 과제의 확인 항목 기대값(숫자·문자 리터럴)이 문장에 들어 있지 않은가. 들어 있으면 정답을 외운 것이라 거부한다.
   - 300자 이하인가
   - 같은 프로젝트의 검증된 항목과 거의 같지 않은가(정규화한 문장이 같으면 기존 항목의 근거만 늘림)
   - 통과하면 HYPOTHESIS.
2. **검증**: 현재 묶음 + 이 항목을 넣은 가상 Skill로 `DefinitionSets.build(...)` → 평가 PURPOSE=LEARNING. 범위는 원래 실패한 과제 N=3과 같은 프로젝트의 다른 과제 2개 N=1(회귀 확인용, 최근 평가에서 통과했던 것 중 무작위).
3. **판정** (Java):
   - 원래 실패한 항목의 통과 횟수가 기준(최근 평가)보다 2회 이상 늘었고
   - 다른 과제에서 새로 실패한 항목이 없으면 VERIFIED
   - 아니면 REJECTED와 이유를 남긴다.
4. **반영**: VERIFIED가 되면(결정 대기 ①의 기본값은 자동) 그 프로젝트의 가상 Skill `projects/{ID}/engine-learned`를 검증된 항목으로 다시 만들고 새 묶음을 `publish`(SOURCE=LEARNING)한다. 다음 실행부터 Agent가 `skills.allowed: projects/${input.project_id}/**`로 골라 읽는다.
5. **만료**:
   - 프로젝트 리비전이 바뀌어 근거 파일:줄의 인용이 더는 없으면 EXPIRED로 내리고 Skill에서 뺀다. 평가를 시작할 때와 하루 한 번 검사한다.
   - `REVIEW_AT`이 지나면 다음 평가 때 다시 검증 대상에 넣는다.
6. **한도**: 프로젝트당 검증 항목 30개. 넘으면 USE_COUNT가 가장 적은 것부터 검토 대상으로 표시한다(자동 삭제는 하지 않음). qwen이 긴 Skill을 잘 못 쓰는 것을 고려한 한도다.

가상 Skill의 모양:

```markdown
---
name: <projectid>-engine-learned
description: <프로젝트명>에서 실행 결과로 확인된 관례와 자주 틀리는 곳. 이 프로젝트의 코드를 바꾸거나 설계할 때 읽는다.
---
- [DATA_RULE] 새 고객 데이터를 넣을 때 → TB_..._SEQ에 채번 행을 먼저 넣는다. (근거: src/.../XxxMapper.xml:42)
...
```

USE_COUNT는 Skill을 읽은 횟수로 센다(스냅숏의 `tools.json`에서 `skill` 호출 인자). 한 Skill 안의 항목별 사용은 알 수 없다. 이 한계는 화면에 적는다.

### 6.5 학습 기록 화면

- 프로젝트별 항목 목록: 상태, 종류, 문장, 근거(파일:줄 링크), 검증 결과, 사용 횟수, 만료일
- 단추: [되돌리기](VERIFIED → ROLLED_BACK, Skill에서 뺌), [다시 검증], [사람이 고쳐 쓰기](새 VERSION, 다시 검증)
- 실패 기록 탭: 분류, 증거, Agent 분류와 사람 분류(사람이 고를 수 있는 칸), 맞춤 비율

### 6.6 M3·M4 확인 방법

- 단위: 증거 검사(없는 줄·틀린 인용 제거), 기대값 누출 거부, 중복 합치기, 만료 판정, 가상 Skill이 묶음에 들어가는지.
- 실제:
  - 지난 평가의 실패 5건을 분석해 사람 분류와 비교한다.
  - N2(testVueApp 채번 행)로 학습 한 건을 끝까지 돌린다. 기준선이 2/3이라면 3/3이 되고 다른 과제 회귀가 없어야 VERIFIED.
- 받아들임 기준: 위가 재현됨, 같은 입력으로 학습 Workflow를 3번 돌려 같은 판정.

## 7. M5: 진화

### 7.1 후보

```sql
CREATE TABLE IF NOT EXISTS AI_EVOLUTION_CANDIDATE (
    CANDIDATE_ID      VARCHAR(36) PRIMARY KEY,
    BASE_SET_ID       VARCHAR(16) NOT NULL,     -- 만들 때의 현재 묶음
    CANDIDATE_SET_ID  VARCHAR(16),              -- build 통과 후
    CHANGES_JSON      JSONB NOT NULL,           -- {경로: 새 내용}. 화면은 줄 비교로 보여 줌
    TITLE             VARCHAR(200) NOT NULL,
    REASON            TEXT NOT NULL,            -- 어떤 실패들을 왜 이렇게 고치는지
    ORIGIN_FAILURE_IDS JSONB NOT NULL,
    RISK              VARCHAR(10) NOT NULL,     -- LOW(Skill 문장) / MEDIUM(Agent md 본문) / HIGH(Workflow yml, Agent front matter)
    STATUS            VARCHAR(20) NOT NULL,     -- DRAFT / CHECK_FAILED / REPLAYING / COMPARING / REPORTED / PROMOTED / REJECTED / ROLLED_BACK / STALE
    CHECK_MESSAGE     TEXT,                     -- 검사 탈락 이유
    REPLAY_RESULT     TEXT,                     -- 재현테스트 요약
    BASE_RUN_ID       VARCHAR(36),              -- 비교 기준 평가
    COMPARE_RUN_ID    VARCHAR(36),              -- 후보로 돌린 평가
    REPORT_JSON       JSONB,                    -- 7.4의 비교 결과
    DECIDED_BY        VARCHAR(100), DECIDED_AT TIMESTAMPTZ, DECISION_COMMENT TEXT,
    PROMOTED_SET_ID   VARCHAR(16),
    CREATED_AT        TIMESTAMPTZ NOT NULL DEFAULT now()
);
```

### 7.2 만드는 곳

Workflow `improve-evolution`, Agent `improve-evolver-agent`. 입력은 FIX_KIND=DEFINITION인 실패 기록 묶음이다. 같은 Agent·Skill을 가리키는 실패가 2건 이상일 때만 후보를 만든다(한 건짜리 고침은 학습으로 충분하거나 우연일 수 있다).

Agent 원칙(`ai-engine-agent-principles.md`)대로 프롬프트에 줄을 더하기 전에, 실패 분류가 Skill·Workflow 구조라면 그쪽을 고치게 한다.

### 7.3 검사 (Java, `improve.evolution.CandidateGuard`)

다음 중 하나라도 걸리면 CHECK_FAILED.

- `DefinitionSets.build(changes)` 실패(정의 검사 탈락)
- **금지 경로**: `workflows/improve/**`, `agents/improve/**`, `skills/improve/**`(자기 자신을 고치지 못함), `mcp/**`
- **금지 변경** (Agent front matter를 비교): `tools.allowed`·`mcp`·`subAgents`에 새 항목 추가, `model` 변경, `access`(호출 허용 목록) 변경
- Workflow yml: step 삭제, step id 변경(기존 id는 불변 규칙), `type: APPROVAL` step 삭제나 route 삭제
- 크기: Agent md 본문 증가 40줄 이하, 한 후보당 파일 3개 이하
- 같은 BASE에서 이미 같은 파일을 고치는 진행 중 후보가 있음

### 7.4 비교

1. **재현테스트로 먼저 거르기**: 원래 실패가 생긴 step을 `ReplayService`로 후보 묶음에서 3번 돌린다. 출력이 원래 실패 원인(실패 기록의 증상)을 그대로 반복하면 비싼 평가 없이 REJECTED. 이 판단에 LLM을 쓰지 않도록, 재현테스트 결과는 그 step의 출력 스키마 검사와 이어지는 결정적 검사(있을 때)로만 본다. 판단할 수단이 없으면 이 단계를 건너뛴다.
2. **평가**: 기준선 평가(BASE_RUN_ID, 현재 묶음, 같은 과제 묶음, N=3)가 최근 7일 안에 없으면 먼저 돌린다. 그다음 후보 묶음으로 같은 과제 묶음 N=3(COMPARE_RUN_ID).
3. **판정** (Java, 설정으로 조정):
   - 개선: 원래 실패 항목들의 통과 횟수 합이 2 이상 늘었다
   - 회귀 없음: 기준선에서 N/N 통과한 항목이 후보에서 한 번이라도 실패하면, 그 과제만 3회 더 돌린다. 그래도 실패가 있으면 회귀
   - 비용: 토큰 합계 증가 30% 이하(`dstone.ai.improve.evolution.max-token-increase`)
   - 셋 다 만족하면 REPORTED(추천), 아니면 REPORTED(비추천)와 이유. 비추천도 기각 기록으로 남는다.

### 7.5 승격과 되돌리기

- 결정 대기 ①의 기본값: 진화는 관리자가 [승격]해야 반영된다. 승격하면 `DefinitionReloader.apply(changes, write=true)`로 파일을 쓰고 새 묶음을 `publish`(SOURCE=CANDIDATE)한다.
- 승격할 때 BASE_SET_ID가 지금 현재 묶음과 다르면(그사이 다른 변경), 같은 파일을 건드린 변경이 있었는지 본다. 있으면 STALE로 두고 다시 비교하게 한다.
- [되돌리기]: 승격 직전 묶음의 해당 파일 내용으로 `apply`(SOURCE=ROLLBACK). 이력은 묶음 표에 남는다.
- 엔진이 정의 폴더에 쓰므로, 저장소에서 쓰는 개발 환경이라면 git에 변경이 보인다. 커밋은 사람이 한다.

### 7.6 개선 후보 화면

- 후보 목록: 상태, 위험도, 제목, 대상 파일, 근거 실패 수
- 상세: 이유, 줄 비교, 검사 결과, 재현테스트 결과, 비교 보고서(항목별 통과 횟수 기준선 → 후보, 새로 실패한 항목, 토큰·시간), [승격] / [기각] / [다시 비교]
- 승격 이력 탭: 언제 누가 무엇을, 어느 묶음에서 어느 묶음으로, [되돌리기]
- 엔진 수정 보고 탭: FIX_KIND=ENGINE_REPORT 실패 모음(사람이 Java를 고칠 거리)

### 7.7 M5 확인 방법

- 단위: CandidateGuard의 금지 항목마다 거부되는지, 판정 규칙(개선·회귀·비용 경계값), STALE 판정, 되돌리기 후 묶음 내용.
- 실제: 이미 알려진 검증 실패(`sm-verifier-agent`가 등록을 한 번만 함, 12-12 수정 전 버전)를 되살린 묶음을 기준으로 두고, 그 실패에서 후보를 만들어 비교·보고까지 끝까지 돌린다.
- 받아들임 기준: 보고서가 실제 차이를 보여 줌, 금지 변경 후보가 화면에 CHECK_FAILED로 남음, 승격·되돌리기 뒤 다음 실행의 묶음 id가 맞음.

## 8. 설정 (`application.yml`, `dstone.ai.improve.*`)

| 키 | 기본 | 뜻 |
|---|---|---|
| `enabled` | true | 엔진개선 기능 전체 |
| `bench.work-root` | `{작업 루트}/bench` | 평가 요청 폴더 |
| `bench.poll-seconds` | 20 | 진행 확인 간격 |
| `bench.default-repeat` | 3 | |
| `bench.default-token-limit` | 0(없음) | 새 평가 화면의 기본 상한 |
| `learning.auto-promote` | true (결정 대기 ①) | VERIFIED 되면 바로 Skill에 반영 |
| `learning.max-items-per-project` | 30 | |
| `learning.review-days` | 90 | |
| `analysis.min-agreement` | 0.7 | Agent 분류를 믿고 자동 후보를 만들 최소 맞춤 비율 |
| `evolution.auto-promote` | false (결정 대기 ①) | true여도 RISK=LOW만 자동 |
| `evolution.max-token-increase` | 0.3 | |
| `evolution.max-body-growth-lines` | 40 | |

## 9. 단계, 일정, Opus 확인 지점

| 단계 | 내용 | 개발 | Opus 확인 |
|---|---|---|---|
| M0 | 미커밋 작업(`ToolCallLog`, `RepeatCallGuardCallback`, `sm-verifier-agent` 3.3.0 등) 마무리·커밋. `bin/snap*.yml`, `bin/login.yml`은 커밋하지 않음 | 0.5일 | |
| M1 | 4장 | 1~1.5일 | **구현 후 리뷰**: 정의를 읽는 곳이 빠짐없이 묶음으로 바뀌었는지, Sub Agent 스레드 전달 |
| M2-1 | 5.2·5.3·5.9(평가 과제 화면) | 2일 | |
| M2-2 | 5.4~5.6, 반복 평가 화면, `TestServerService` 분리, sm-workflow 리비전 절 | 2~3일 | **구현 후 리뷰**: 정답 격리(5.7), 평가 DB 초기화 안전장치 |
| M2-3 | 5.8 이관 확인 → 사용자 확인 후 삭제 | 0.5일 | |
| 기준선 | 핵심 6과제 × 3회. **먼저 1과제 1회의 실제 토큰을 사용자에게 보고**하고 진행 | 0.5일 | |
| M3 | 6.1·6.2, 실패 기록 화면 | 2일 | **설계 확인**: 분류 결과 20건을 보고 분류 코드·FIX_KIND 연결을 조정 |
| M4 | 6.3~6.5 | 2~3일 | |
| M5 | 7장 | 3~4일 | **구현 후 리뷰**: CandidateGuard, 승격·되돌리기 |

단계마다 `docs/05.dstone-ai-engine/dstone-ai-engine.md`(새 절 "엔진개선")와 `CLAUDE.md`(한 줄 포인터)를 고친다. 이 문서는 설계 확정본이다. 구현 중 결정이 바뀌면 이 문서를 먼저 고치고, 진행 기록의 "기록"에 한 줄 남긴다.

## 10. 하지 않는 것

- 모델 라우팅 엔진: Agent별 `model.name`이 이미 있다. POC는 qwen 하나다.
- 컨텍스트 엔지니어링 엔진: Skill preload/allowed, 결과 압축 Advisor, 재읽기 가드가 이미 있다.
- 별도 산출물 저장소: 정의 묶음 + 스냅숏 + 실행 파일 표로 충분하다.
- 경험 벡터 RAG, LoRA: 12-06 분석에서 qwen이 쌓인 지식을 잘 못 쓴다는 결론. 지식은 짧은 Skill 문장으로만 전달한다.
- 오류 복구 엔진 새로 만들기: 자동 수정 step, 되감기, 재현테스트가 있다. 지표(자동 수정 뒤 통과율)로 재기만 한다.
- LLM 판정 확인 항목: 판정자가 흔들리면 비교가 의미 없다.

## 11. 위험

| 위험 | 대응 |
|---|---|
| 비용 | 토큰 상한, 예상 토큰 표시, 재현테스트로 먼저 거르기, 기준선 재사용(7일) |
| 과제가 적어 학습이 정답을 외움 | 기대값 누출 검사, 다른 과제 회귀 확인, 근거는 소스 파일:줄이어야 함 |
| 흔들림이 개선보다 큼 | 통과 횟수 차이 2 이상만 개선으로 봄. 기준선을 두 번 재서 흔들림 폭을 먼저 확인 |
| 평가 DB 초기화가 고객 DB를 지움 | 평가 전용 확인자 없으면 거부, 확인 화면에서 DB 이름 직접 입력, 감사 로그 |
| 정의 묶음 전환이 기존 동작을 깸 | NULL 묶음은 지금 동작 그대로, 기존 테스트 전부 통과, sm-workflow 실제 한 번 |
| 요구 해석 결함(사람 의견의 약 42%) | 이 설계로 줄이기 어렵다. 지표에 따로 보이게만 한다 |
| WSL 메모리 | 평가는 하나씩, 테스트 서버와 엔진 동시 기동 수 확인 |

## 12. 끊기면서 진행하는 방법

사용자는 출퇴근하며 WSL을 끄고, 몇 시간마다 접속을 닫는다. 그래서 세션 하나가 언제 끝나도 다음 세션이 바로 이어받게 한다.

1. **진행 기록**: `.claude/docs/ai-engine-improve-progress.md`가 유일한 진행 상태다. 세션을 시작하면 이 파일부터 읽고, 끝내기 전에(또는 작업 단위 하나를 마칠 때마다) 고친다. 대화 요약이나 기억에 기대지 않는다.
2. **작업 단위는 2~3시간 이하**: 9장의 단계를 진행 기록에 작업 단위로 쪼개 두었다. 단위마다 "끝났다고 볼 기준"이 있다.
3. **단위가 끝나면 커밋·푸시**: 컴파일과 테스트가 통과한 상태로만 커밋한다. 단위 중간에 끊기면 진행 기록의 "하던 일" 칸에 어디까지 했는지, 무엇이 아직 컴파일되지 않는지 적는다.
4. **오래 걸리는 LLM 실행은 엔진에 맡긴다**: 기준선 측정 같은 평가는 엔진이 돌리고 결과를 DB에 남긴다. Claude Code 세션이 지켜볼 필요가 없다. WSL을 끄면 멈추고, 켠 뒤 [이어서 돌리기]로 계속한다(5.5).
5. **재개 명령**: 새 세션에서 "`.claude/docs/ai-engine-improve-progress.md` 보고 이어서 진행"이라고 하면 된다.

### 12.1 다른 작업과 함께 진행할 때 (12-12 사용자 결정: 한 작업 폴더에서)

엔진개선은 다른 작업과 같은 `/app/dstone`의 `main`에서 한다. worktree나 브랜치를 따로 두지 않는다. 그래서 아래를 지킨다.

1. **세션을 끝낼 때 미커밋 변경을 남기지 않는다.** 작업 단위가 다 끝나지 않았으면 컴파일되는 상태까지만 만들어 커밋하고(메시지에 "진행 중" 표시), 진행 기록의 "하던 일"에 적는다. 컴파일조차 안 되면 `git stash`로 치우고 stash 이름을 진행 기록에 적는다.
2. **커밋할 때는 이 작업의 파일만 스테이징한다.** `git add -A`를 쓰지 않는다. 다른 작업의 미커밋 변경이 있으면 건드리지 않고 사용자에게 한 줄로 알린다.
3. **M1 기간(엔진 핵심 파일 수정)에는 다른 작업에서 엔진 Java를 고치지 않는다.** 겹치는 파일은 4.1의 표에 있다. 정의 파일(Agent md, Skill) 수정은 함께 해도 된다.
4. **sm-workflow에 step을 더할 때는 커밋 직전에 step id 최댓값을 다시 확인한다.** 다른 작업이 먼저 같은 id를 쓸 수 있다.
5. **평가가 도는 동안**에는 무거운 빌드나 서버를 함께 띄우지 않는다(WSL 메모리). 대상 앱 DB는 평가가 언제든 지우고 다시 만든다. 사용자가 상관없다고 했다.

## 13. 결정 대기

1. **자동 승격 범위**: 기본값 "학습은 검증되면 자동, 진화는 관리자 승격". 설정 두 개로 바꿀 수 있다.
2. **지난 채점 결과(`채점.md` 20과제)**: 기본값은 DB로 옮기지 않고 새 기능으로 기준선을 다시 잰다. 지난 결과는 과제의 `MEMO`에 요약 한두 줄만 남긴다.
