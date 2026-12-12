/**********************************************
반복 평가 테이블(AI_BENCH_*)을 이미 만든 DB에 더한다.
**********************************************/
-- 2026-12-12 반복 평가(AI_BENCH_*): 과제·확인 항목·승인 정책과 평가 실행 기록(설계: .claude/docs/ai-engine-improve.md 5.2).
-- 여러 번 실행해도 된다.

-- 평가에 쓰는 프로젝트 설정. 프로젝트관리(ai_management_project)에 등록된 프로젝트여야 한다.
CREATE TABLE IF NOT EXISTS AI_BENCH_PROJECT (
    PROJECT_ID            VARCHAR(50)  PRIMARY KEY REFERENCES ai_management_project(PROJECT_ID) ON DELETE CASCADE,
    BASE_REVISION         VARCHAR(100) NOT NULL,
    EVAL_DB_NAME          VARCHAR(50)  NOT NULL,
    EVAL_DB_CONFIRMED_BY  VARCHAR(100),
    EVAL_DB_CONFIRMED_AT  TIMESTAMPTZ,
    EVAL_DB_CONFIRMED_URL VARCHAR(600),
    RESET_SCRIPTS         TEXT         NOT NULL,
    OVERLAY_PATTERN       VARCHAR(300) NOT NULL,
    DELETE_LIST_PATTERN   VARCHAR(300),
    FRONTEND_DIR          VARCHAR(300),
    MEMO                  TEXT,
    UPDATED_AT            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UPDATED_BY            VARCHAR(100)
);

-- 과제: 요청 하나
CREATE TABLE IF NOT EXISTS AI_BENCH_TASK (
    TASK_ID       VARCHAR(50)  PRIMARY KEY,
    PROJECT_ID    VARCHAR(50)  NOT NULL REFERENCES AI_BENCH_PROJECT(PROJECT_ID) ON DELETE CASCADE,
    WORKFLOW_ID   VARCHAR(100) NOT NULL,
    TITLE         VARCHAR(200) NOT NULL,
    KIND          VARCHAR(20),
    REQUEST_TEXT  TEXT         NOT NULL,
    USE_YN        CHAR(1)      NOT NULL DEFAULT 'Y',
    MEMO          TEXT,
    SORT_ORDER    INT          NOT NULL DEFAULT 0,
    UPDATED_AT    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UPDATED_BY    VARCHAR(100)
);

-- 확인 묶음: 차례대로 도는 확인 항목들. TASK_ID가 비면 그 프로젝트 모든 과제에 도는 회귀 묶음
CREATE TABLE IF NOT EXISTS AI_BENCH_CHECK_GROUP (
    GROUP_ID    VARCHAR(50)  PRIMARY KEY,
    PROJECT_ID  VARCHAR(50)  NOT NULL REFERENCES AI_BENCH_PROJECT(PROJECT_ID) ON DELETE CASCADE,
    TASK_ID     VARCHAR(50)  REFERENCES AI_BENCH_TASK(TASK_ID) ON DELETE CASCADE,
    NAME        VARCHAR(200) NOT NULL,
    SORT_ORDER  INT          NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS AI_BENCH_CHECK (
    GROUP_ID   VARCHAR(50)  NOT NULL REFERENCES AI_BENCH_CHECK_GROUP(GROUP_ID) ON DELETE CASCADE,
    SEQ        INT          NOT NULL,
    KIND       VARCHAR(20)  NOT NULL,
    NAME       VARCHAR(200) NOT NULL,
    SPEC_JSON  JSONB        NOT NULL,
    PRIMARY KEY (GROUP_ID, SEQ)
);

-- 승인 정책: 평가 실행이 승인 대기에 서면 어떻게 결정할지. Workflow별 기본값('*') + 과제별 덮어쓰기
CREATE TABLE IF NOT EXISTS AI_BENCH_POLICY (
    WORKFLOW_ID  VARCHAR(100) NOT NULL,
    TASK_ID      VARCHAR(50)  NOT NULL DEFAULT '*',
    STEP_ID      VARCHAR(100) NOT NULL,
    VISIT        INT          NOT NULL DEFAULT 1,
    ROUTE        VARCHAR(200) NOT NULL,
    COMMENT      TEXT,
    ACTION_JSON  JSONB,
    PRIMARY KEY (WORKFLOW_ID, TASK_ID, STEP_ID, VISIT)
);

-- Workflow별 평가 설정: 엔진 자체 판정을 어디서 읽는지
CREATE TABLE IF NOT EXISTS AI_BENCH_WORKFLOW (
    WORKFLOW_ID         VARCHAR(100) PRIMARY KEY,
    SELF_VERDICT_PATH   VARCHAR(300),
    SELF_VERDICT_FIELD  VARCHAR(100)
);

-- 평가 실행 한 번(과제 여러 개 x N회)
CREATE TABLE IF NOT EXISTS AI_BENCH_RUN (
    RUN_ID             VARCHAR(36)  PRIMARY KEY,
    PURPOSE            VARCHAR(20)  NOT NULL,
    LABEL              VARCHAR(200),
    DEFINITION_SET_ID  VARCHAR(16)  NOT NULL,
    ENGINE_BUILD       VARCHAR(100),
    REPEAT_COUNT       INT          NOT NULL DEFAULT 3,
    TOKEN_LIMIT        BIGINT,
    CANDIDATE_ID       VARCHAR(36),
    LEARNING_ITEM_ID   VARCHAR(36),
    STATUS             VARCHAR(20)  NOT NULL,
    STOP_REASON        TEXT,
    CREATED_AT         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CREATED_BY         VARCHAR(100),
    FINISHED_AT        TIMESTAMPTZ,
    HEARTBEAT_AT       TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS AI_BENCH_RUN_TASK (
    RUN_ID             VARCHAR(36)  NOT NULL REFERENCES AI_BENCH_RUN(RUN_ID) ON DELETE CASCADE,
    TASK_ID            VARCHAR(50)  NOT NULL,
    ROUND              INT          NOT NULL,
    EXECUTION_ID       VARCHAR(36),
    STATUS             VARCHAR(20)  NOT NULL,
    MESSAGE            TEXT,
    WORKFLOW_STATUS    VARCHAR(20),
    SELF_PASS          INT,
    SELF_FAIL          INT,
    SELF_BLOCKED       INT,
    PROMPT_TOKENS      BIGINT,
    COMPLETION_TOKENS  BIGINT,
    ELAPSED_MS         BIGINT,
    APPLIED_SQL        TEXT,
    STARTED_AT         TIMESTAMPTZ,
    FINISHED_AT        TIMESTAMPTZ,
    PRIMARY KEY (RUN_ID, TASK_ID, ROUND)
);

CREATE TABLE IF NOT EXISTS AI_BENCH_CHECK_RESULT (
    RUN_ID     VARCHAR(36)  NOT NULL,
    TASK_ID    VARCHAR(50)  NOT NULL,
    ROUND      INT          NOT NULL,
    GROUP_ID   VARCHAR(50)  NOT NULL,
    SEQ        INT          NOT NULL,
    RESULT     VARCHAR(20)  NOT NULL,
    ACTUAL     TEXT,
    MESSAGE    TEXT,
    JUDGED_BY  VARCHAR(100),
    PRIMARY KEY (RUN_ID, TASK_ID, ROUND, GROUP_ID, SEQ)
);

COMMENT ON TABLE  AI_BENCH_PROJECT                       IS '반복 평가에 쓰는 프로젝트 설정(기준 리비전, 평가 전용 DB, 초기화 스크립트 등)';
COMMENT ON COLUMN AI_BENCH_PROJECT.BASE_REVISION         IS '평가가 늘 시작하는 리비전(ai_management_project_revision.REVISION)';
COMMENT ON COLUMN AI_BENCH_PROJECT.EVAL_DB_NAME          IS '평가 전용 DB 이름(ai_management_project_db.DB_NAME). 평가가 지우고 다시 만든다';
COMMENT ON COLUMN AI_BENCH_PROJECT.EVAL_DB_CONFIRMED_BY  IS '"평가 전용, 지워도 됨"을 확인한 관리자. 비어 있으면 DB 초기화를 거부한다';
COMMENT ON COLUMN AI_BENCH_PROJECT.EVAL_DB_CONFIRMED_URL IS '확인할 때의 연결 지문(주소|계정). 프로젝트관리에서 연결이 바뀌면 초기화를 거부한다';
COMMENT ON COLUMN AI_BENCH_PROJECT.RESET_SCRIPTS         IS '기준 리비전 소스 기준 초기화 SQL 파일 경로, 한 줄에 하나';
COMMENT ON COLUMN AI_BENCH_PROJECT.OVERLAY_PATTERN       IS '요청 폴더 기준 결과 폴더 패턴. 가장 최근 것 하나(예: */dev-resources)';
COMMENT ON COLUMN AI_BENCH_PROJECT.DELETE_LIST_PATTERN   IS '요청 폴더 기준 삭제 목록 파일 패턴';
COMMENT ON COLUMN AI_BENCH_PROJECT.FRONTEND_DIR          IS '화면 빌드 폴더(소스 기준). 비면 화면 빌드 확인 안 함';

COMMENT ON TABLE  AI_BENCH_TASK                          IS '평가 과제(요청 하나). 요청문과 Workflow를 가진다';
COMMENT ON COLUMN AI_BENCH_TASK.KIND                     IS '사람이 묶어 보는 분류. 엔진은 해석하지 않는다';
COMMENT ON COLUMN AI_BENCH_TASK.REQUEST_TEXT             IS '요청 폴더의 00.request.md에 그대로 쓸 내용';
COMMENT ON COLUMN AI_BENCH_TASK.MEMO                     IS '사람용 메모. Agent에게 가지 않는다';

COMMENT ON TABLE  AI_BENCH_CHECK_GROUP                   IS '확인 묶음. TASK_ID가 비면 그 프로젝트의 모든 과제에 도는 회귀 묶음';
COMMENT ON TABLE  AI_BENCH_CHECK                         IS '확인 항목(묶음 안에서 차례대로 돈다)';
COMMENT ON COLUMN AI_BENCH_CHECK.KIND                    IS 'HTTP / SQL / FRONTEND_BUILD / MANUAL';
COMMENT ON COLUMN AI_BENCH_CHECK.SPEC_JSON               IS '확인 내용. 로직 없이 값을 읽는 경로와 비교만 담는다(설계 5.3)';

COMMENT ON TABLE  AI_BENCH_POLICY                        IS '승인 정책: 평가 실행이 승인 대기에 서면 어떤 단추를 누를지';
COMMENT ON COLUMN AI_BENCH_POLICY.TASK_ID                IS '*는 Workflow 기본값, 과제 id면 그 과제만의 덮어쓰기';
COMMENT ON COLUMN AI_BENCH_POLICY.VISIT                  IS '그 승인 step에 몇 번째 섰을 때인지(0이면 매번)';
COMMENT ON COLUMN AI_BENCH_POLICY.ACTION_JSON            IS '결정 전에 할 일(예: DDL 반영). 없으면 NULL';

COMMENT ON TABLE  AI_BENCH_WORKFLOW                      IS 'Workflow별 평가 설정: 엔진의 자체 판정을 실행 state의 어디서 읽는지';

COMMENT ON TABLE  AI_BENCH_RUN                           IS '평가 실행 한 번(과제 여러 개 x N회). 한 번에 하나만 돈다';
COMMENT ON COLUMN AI_BENCH_RUN.PURPOSE                   IS 'BASELINE / CANDIDATE / LEARNING / SCORE_ONLY';
COMMENT ON COLUMN AI_BENCH_RUN.DEFINITION_SET_ID         IS '이 평가가 쓴 정의 묶음(AI_DEFINITION_SET)';
COMMENT ON COLUMN AI_BENCH_RUN.STATUS                    IS 'QUEUED / RUNNING / DONE / STOPPED / FAILED';
COMMENT ON COLUMN AI_BENCH_RUN.HEARTBEAT_AT              IS '돌리는 엔진이 30초마다 남기는 시각. 3분 넘게 멈추면 다른 엔진이 STOPPED(엔진 재기동)로 정리한다';

COMMENT ON TABLE  AI_BENCH_RUN_TASK                      IS '평가 실행 안의 과제 x 회차 한 건';
COMMENT ON COLUMN AI_BENCH_RUN_TASK.STATUS               IS 'WAITING / RUNNING / SCORING / DONE / POLICY_MISS / ERROR / SKIPPED';
COMMENT ON COLUMN AI_BENCH_RUN_TASK.APPLIED_SQL          IS '승인 정책이 반영한 SQL 전체(채점 때 다시 반영한다)';

COMMENT ON TABLE  AI_BENCH_CHECK_RESULT                  IS '확인 항목 채점 결과(과제 x 회차 x 항목)';
COMMENT ON COLUMN AI_BENCH_CHECK_RESULT.RESULT           IS 'PASS / FAIL / ERROR / NOT_RUN / MANUAL_PENDING / MANUAL_PASS / MANUAL_FAIL';
COMMENT ON COLUMN AI_BENCH_CHECK_RESULT.ACTUAL           IS '실제 값(2,000자까지, 비밀값은 ****)';
