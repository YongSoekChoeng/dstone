/**********************************************
dstone_ai 테이블 생성. 01-init-postgresql-dstone-ai.sql로 데이터베이스를 만든 뒤 그 안에서 실행한다.
실행 순서: 01 → 02 → 03

코드가 스키마를 자동 생성하지 않으므로 배포 전에 DBA/운영자가 직접 실행한다.
컬럼을 더할 때는 CREATE TABLE에 넣고, 그 절의 COMMENT ON에도 적는다.

RAG용 vector_store 테이블은 없다. 문서의 저장, 임베딩, 검색은 dstone-knowledge가 맡는다.
**********************************************/


/**********************************************
1. 콘솔 사용자·메뉴 (ai_management_*)

AI 화면의 로그인과 메뉴 권한. 규칙은 dstone-common의 ConsoleManagementService, SQL은 sqlmap/console/ConsoleManagementDao.xml.
  사용자 ─(그룹 소속)→ 사용자그룹 ─(권한 부여)→ 권한 ─(메뉴 연결)→ 메뉴
  메뉴는 "모두에게 보임(ALL_USERS_YN)"이거나 사용자의 그룹이 가진 권한에 연결되어 있으면 보인다. ADMIN_YN 권한을 가진 사람은 관리자다.
  비밀번호는 EncUtil.encrypt로 암호화해 저장하고 로그인할 때 EncUtil.decrypt로 풀어 비교한다. 5번 연달아 틀리면 잠기고, 관리자가 초기화하면 풀린다.
**********************************************/

CREATE TABLE IF NOT EXISTS ai_management_user (
    USER_ID           VARCHAR(50)  PRIMARY KEY,
    USER_NAME         VARCHAR(100) NOT NULL,
    PASSWORD_ENC      VARCHAR(500) NOT NULL,
    USE_YN            CHAR(1)      NOT NULL DEFAULT 'Y',
    PW_CHANGE_YN      CHAR(1)      NOT NULL DEFAULT 'Y',
    LOGIN_FAIL_COUNT  INT          NOT NULL DEFAULT 0,
    LAST_LOGIN_AT     TIMESTAMPTZ,
    CREATED_AT        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CREATED_BY        VARCHAR(50),
    UPDATED_AT        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UPDATED_BY        VARCHAR(50)
);

CREATE TABLE IF NOT EXISTS ai_management_group (
    GROUP_ID          VARCHAR(50)  PRIMARY KEY,
    GROUP_NAME        VARCHAR(100) NOT NULL,
    DESCRIPTION       VARCHAR(500),
    SORT_ORDER        INT          NOT NULL DEFAULT 0,
    CREATED_AT        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UPDATED_AT        TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS ai_management_group_user (
    GROUP_ID          VARCHAR(50)  NOT NULL REFERENCES ai_management_group(GROUP_ID) ON DELETE CASCADE,
    USER_ID           VARCHAR(50)  NOT NULL REFERENCES ai_management_user(USER_ID) ON DELETE CASCADE,
    PRIMARY KEY (GROUP_ID, USER_ID)
);

CREATE TABLE IF NOT EXISTS ai_management_auth (
    AUTH_ID           VARCHAR(50)  PRIMARY KEY,
    AUTH_NAME         VARCHAR(100) NOT NULL,
    DESCRIPTION       VARCHAR(500),
    ADMIN_YN          CHAR(1)      NOT NULL DEFAULT 'N',
    SORT_ORDER        INT          NOT NULL DEFAULT 0,
    CREATED_AT        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UPDATED_AT        TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS ai_management_group_auth (
    GROUP_ID          VARCHAR(50)  NOT NULL REFERENCES ai_management_group(GROUP_ID) ON DELETE CASCADE,
    AUTH_ID           VARCHAR(50)  NOT NULL REFERENCES ai_management_auth(AUTH_ID) ON DELETE CASCADE,
    PRIMARY KEY (GROUP_ID, AUTH_ID)
);

CREATE TABLE IF NOT EXISTS ai_management_menu (
    MENU_ID           VARCHAR(50)  PRIMARY KEY,
    PARENT_ID         VARCHAR(50),
    MENU_NAME         VARCHAR(100) NOT NULL,
    URL               VARCHAR(300),
    ICON              VARCHAR(30),
    SORT_ORDER        INT          NOT NULL DEFAULT 0,
    USE_YN            CHAR(1)      NOT NULL DEFAULT 'Y',
    ALL_USERS_YN      CHAR(1)      NOT NULL DEFAULT 'N',
    CREATED_AT        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UPDATED_AT        TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS ai_management_auth_menu (
    AUTH_ID           VARCHAR(50)  NOT NULL REFERENCES ai_management_auth(AUTH_ID) ON DELETE CASCADE,
    MENU_ID           VARCHAR(50)  NOT NULL REFERENCES ai_management_menu(MENU_ID) ON DELETE CASCADE,
    PRIMARY KEY (AUTH_ID, MENU_ID)
);

COMMENT ON TABLE  ai_management_user             IS '콘솔 사용자. 비밀번호는 EncUtil 로 암호화해 저장';
COMMENT ON COLUMN ai_management_user.USER_ID     IS '아이디';
COMMENT ON COLUMN ai_management_user.USER_NAME   IS '이름';
COMMENT ON COLUMN ai_management_user.PASSWORD_ENC  IS '비밀번호(EncUtil.encrypt 암호문)';
COMMENT ON COLUMN ai_management_user.USE_YN      IS '사용 여부(N이면 로그인 불가)';
COMMENT ON COLUMN ai_management_user.PW_CHANGE_YN IS '다음 로그인 때 비밀번호를 바꿔야 하는지(관리자가 만들거나 초기화하면 Y)';
COMMENT ON COLUMN ai_management_user.LOGIN_FAIL_COUNT IS '연달아 틀린 횟수(5번이면 잠김)';
COMMENT ON COLUMN ai_management_user.LAST_LOGIN_AT IS '마지막 로그인 시각';
COMMENT ON TABLE  ai_management_group            IS '사용자그룹';
COMMENT ON TABLE  ai_management_group_user       IS '사용자그룹에 속한 사용자';
COMMENT ON TABLE  ai_management_auth             IS '권한. 메뉴를 묶어 그룹에 준다';
COMMENT ON COLUMN ai_management_auth.ADMIN_YN    IS '관리자 권한인지(관리 화면·API, 남의 실행 조작)';
COMMENT ON TABLE  ai_management_group_auth       IS '사용자그룹이 가진 권한';
COMMENT ON TABLE  ai_management_menu             IS '왼쪽 메뉴. URL 이 없으면 묶음 제목';
COMMENT ON COLUMN ai_management_menu.PARENT_ID   IS '상위 메뉴(묶음) ID';
COMMENT ON COLUMN ai_management_menu.ICON        IS '아이콘 이름(assets/js/console.js 의 ICONS)';
COMMENT ON COLUMN ai_management_menu.ALL_USERS_YN IS '로그인한 모두에게 보이는지';
COMMENT ON TABLE  ai_management_auth_menu        IS '권한이 여는 메뉴';


/**********************************************
2. 프로젝트 관리 (ai_management_project*)

작업 대상 프로젝트. 화면은 관리자 > 프로젝트관리, API는 /api/ai/projects.
프로젝트 DB는 여러 개 둘 수 있고 DB Tool이 "프로젝트ID.DB이름" 별칭으로 접속한다. 계정은 읽기 권한만 있는 것을 쓴다.
비밀번호는 EncUtil로 암호화해 저장하고 API는 어떤 경우에도 돌려주지 않는다(****).
리비전은 [Build] 한 번에 1행이다. STATUS: BUILDING / OK / FAILED / INPUT(산출물 구조를 못 찾아 사람이 입력해야 함).
**********************************************/

CREATE TABLE IF NOT EXISTS ai_management_project (
    PROJECT_ID        VARCHAR(50)   PRIMARY KEY,
    PROJECT_NAME      VARCHAR(200)  NOT NULL,
    DESCRIPTION       TEXT,
    SOURCE_DIR        VARCHAR(1000),
    SCM_TYPE          VARCHAR(20),
    SCM_URL           VARCHAR(1000),
    JAVA_VERSION      VARCHAR(10),
    TEST_USER_ID      VARCHAR(100),
    TEST_PASSWORD_ENC VARCHAR(500),
    USE_YN            CHAR(1)       NOT NULL DEFAULT 'Y',
    CREATED_AT        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CREATED_BY        VARCHAR(50),
    UPDATED_AT        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    UPDATED_BY        VARCHAR(50),
    -- 2026-11-23 추가. 시험 서버 정적 경로: 원래 환경에서 웹서버나 다른 설정이 열어 주는 "주소 → 폴더"를 한 줄에 하나씩 "/주소=폴더"로 적는다.
    -- 예: 앱이 웹앱 밖 폴더에 저장한 업로드 파일을 /Upload 주소로 여는 경우. 임시 시험 서버(WAR + Tomcat)가 그 주소를 그 폴더로 연다.
    -- 폴더가 원본 소스 안이면 격리 시험 서버에서는 사본 쪽 폴더로 바꿔 연다(앱이 쓰는 경로도 사본으로 바뀌므로).
    TEST_STATIC_PATHS  TEXT,
    -- 형상관리 계정. 비밀번호(토큰)는 EncUtil 로 암호화하고 API 는 돌려주지 않는다.
    SCM_USERNAME       VARCHAR(200),
    SCM_PASSWORD_ENC   TEXT,
    -- 원래 WAS. 테스트 서버는 Tomcat(또는 Spring Boot 내장 서버)으로 바꿔 띄운다.
    WAS_CONTAINER      VARCHAR(20),
    WAS_VERSION        VARCHAR(30),
    CONTEXT_PATH       VARCHAR(200),
    -- 리비전 빌드([Build] 버튼, common.project.ProjectBuildService). 명령은 종류별로 정해져 있고 BUILD_ARGS 는 그 뒤에 붙는 인자다.
    -- SHELL 이면 BUILD_ARGS 가 dstone.ai.tool.shell.allowed-commands 에 등록된 이름이다.
    -- BUILD_WEB_ROOT 등 넷은 산출물 구조를 자동으로 못 찾을 때만 넣는다(리비전 소스 루트 기준 상대경로).
    BUILD_TYPE         VARCHAR(10),
    BUILD_ARGS         VARCHAR(1000),
    BUILD_WEB_ROOT     VARCHAR(1000),
    BUILD_CLASSES_DIR  VARCHAR(1000),
    BUILD_LIB_DIR      VARCHAR(1000),
    BUILD_SOURCE_DIRS  VARCHAR(1000),
    -- 서버(Tomcat 등)가 제공해 프로젝트 안에 없는 jar 폴더(예: servlet-api). 컴파일 확인이 클래스패스에 더한다. 절대경로, 쉼표·줄바꿈으로 구분
    COMPILE_LIB_DIRS   VARCHAR(2000),
    -- 현업에게 보이는 설명. SM 새 요청 시작 화면의 시스템 카드에 나온다(DESCRIPTION 은 관리자용).
    USER_DESCRIPTION   VARCHAR(200),
    -- 참고 프로젝트: 설계 Agent가 본뜰 기능을 찾을 때 이 프로젝트 말고도 보게 할 다른 프로젝트(dstone-knowledge에 분석해 둔 것).
    -- 한 줄에 하나, '프로젝트ID: 용도' 모양(용도는 생략해도 된다). 초기 프로젝트라 본뜰 기능이 적을 때 쓴다.
    REFERENCE_PROJECTS VARCHAR(2000),
    -- 화면 빌드(React·Vue 등). FRONT_DIR이 비면 쓰지 않습니다.
    FRONT_DIR          VARCHAR(500),
    FRONT_TOOL         VARCHAR(10),
    FRONT_SCRIPT       VARCHAR(100),
    FRONT_OUTPUT       VARCHAR(500),
    CURRENT_REVISION   VARCHAR(100)
);

CREATE TABLE IF NOT EXISTS ai_management_project_db (
    PROJECT_ID        VARCHAR(50)   NOT NULL REFERENCES ai_management_project(PROJECT_ID) ON DELETE CASCADE,
    DB_SEQ            INT           NOT NULL,
    DB_NAME           VARCHAR(50)   NOT NULL,
    JDBC_URL          VARCHAR(1000) NOT NULL,
    USERNAME          VARCHAR(200),
    PASSWORD_ENC      TEXT,
    SCHEMA_NAME       VARCHAR(200),
    DESCRIPTION       VARCHAR(500),
    SORT_ORDER        INT           NOT NULL DEFAULT 0,
    CREATED_AT        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    UPDATED_AT        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    -- 앱이 JNDI 로 DB 를 찾을 때 이 DB 와 짝짓는 이름(예: jdbc/myDS)
    JNDI_NAME         VARCHAR(200),
    PRIMARY KEY (PROJECT_ID, DB_SEQ),
    UNIQUE (PROJECT_ID, DB_NAME)
);

CREATE TABLE IF NOT EXISTS ai_management_project_group (
    PROJECT_ID        VARCHAR(50)   NOT NULL REFERENCES ai_management_project(PROJECT_ID) ON DELETE CASCADE,
    GROUP_ID          VARCHAR(50)   NOT NULL REFERENCES ai_management_group(GROUP_ID) ON DELETE CASCADE,
    PRIMARY KEY (PROJECT_ID, GROUP_ID)
);

CREATE TABLE IF NOT EXISTS ai_management_project_revision (
    PROJECT_ID    VARCHAR(50)  NOT NULL REFERENCES ai_management_project(PROJECT_ID) ON DELETE CASCADE,
    REVISION      VARCHAR(100) NOT NULL,
    SCM_REVISION  VARCHAR(100),
    STATUS        VARCHAR(10)  NOT NULL,
    KIND          VARCHAR(10),
    WEB_ROOT      VARCHAR(1000),
    CLASSES_DIR   VARCHAR(1000),
    LIB_DIR       VARCHAR(1000),
    MAIN_CLASS    VARCHAR(300),
    MESSAGE       TEXT,
    REQUESTED_BY  VARCHAR(100),
    STARTED_AT    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    FINISHED_AT   TIMESTAMPTZ,
    PRIMARY KEY (PROJECT_ID, REVISION)
);

COMMENT ON TABLE  ai_management_project              IS '작업 대상 프로젝트';
COMMENT ON COLUMN ai_management_project.PROJECT_ID   IS '프로젝트ID(요청서의 프로젝트ID, DB 별칭 앞부분)';
COMMENT ON COLUMN ai_management_project.PROJECT_NAME IS '프로젝트명';
COMMENT ON COLUMN ai_management_project.DESCRIPTION  IS '프로젝트 설명';
COMMENT ON COLUMN ai_management_project.SOURCE_DIR   IS '소스 디렉토리(절대경로)';
COMMENT ON COLUMN ai_management_project.SCM_TYPE     IS '형상관리 종류(GIT/SVN/NONE …)';
COMMENT ON COLUMN ai_management_project.SCM_URL      IS '형상관리 URL';
COMMENT ON COLUMN ai_management_project.USE_YN       IS '사용 여부';
COMMENT ON COLUMN ai_management_project.SCM_USERNAME     IS '형상관리 계정';
COMMENT ON COLUMN ai_management_project.SCM_PASSWORD_ENC IS 'EncUtil 로 암호화한 형상관리 비밀번호(토큰). API 는 돌려주지 않는다';
COMMENT ON COLUMN ai_management_project.WAS_CONTAINER    IS '원래 WAS(BOOT/TOMCAT/JEUS/WEBLOGIC/WEBSPHERE)';
COMMENT ON COLUMN ai_management_project.WAS_VERSION      IS '원래 WAS 버전';
COMMENT ON COLUMN ai_management_project.CONTEXT_PATH     IS '원래 서버의 컨텍스트 경로(비우면 벤더 설정에서 읽음)';
COMMENT ON COLUMN ai_management_project.BUILD_TYPE       IS '빌드 종류(MAVEN/GRADLE/ANT/SHELL/NONE)';
COMMENT ON COLUMN ai_management_project.BUILD_ARGS       IS '정해진 빌드 명령 뒤에 붙는 인자. SHELL 이면 등록된 스크립트 이름';
COMMENT ON COLUMN ai_management_project.CURRENT_REVISION IS '테스트 서버가 쓰는 현재 리비전';
COMMENT ON TABLE  ai_management_project_db           IS '프로젝트가 쓰는 DB 접속 정보(여러 개). DB Tool 별칭은 프로젝트ID.DB이름';
COMMENT ON COLUMN ai_management_project_db.DB_SEQ    IS '프로젝트 안의 번호';
COMMENT ON COLUMN ai_management_project_db.DB_NAME   IS 'DB 이름(영문·숫자·_-). 별칭의 뒷부분';
COMMENT ON COLUMN ai_management_project_db.JDBC_URL  IS 'JDBC URL';
COMMENT ON COLUMN ai_management_project_db.USERNAME  IS '접속 계정(읽기 전용 권장)';
COMMENT ON COLUMN ai_management_project_db.PASSWORD_ENC IS 'EncUtil 로 암호화한 비밀번호. API 는 돌려주지 않는다';
COMMENT ON COLUMN ai_management_project_db.SCHEMA_NAME IS '스키마';
COMMENT ON COLUMN ai_management_project_db.JNDI_NAME IS '앱이 JNDI 로 찾는 이름(테스트 서버가 이 DB 와 짝지음)';
COMMENT ON TABLE  ai_management_project_revision          IS '리비전 빌드 기록([Build] 한 번 = 1행)';


/**********************************************
3. Workflow 실행 (AI_WORKFLOW_EXECUTION*)

- EXECUTION: 실행 1건 = 1행
- STEP_HISTORY: 거쳐 간 step마다 1행(같은 step을 다시 돌면 또 쌓인다)
- FILE: step이 읽고 쓴 파일 목록. 같은 (실행, step, 경로, 동작)은 한 행으로 합친다. 파일 내용은 저장하지 않는다
- METRIC: step·Agent별 LLM 사용 지표. Sub Agent도 따로 한 행이다
이 테이블을 지울 때는 99-delete-ai-execution.sql을 쓴다.
**********************************************/

CREATE TABLE IF NOT EXISTS AI_WORKFLOW_EXECUTION (
    EXECUTION_ID        VARCHAR(36) PRIMARY KEY,
    WORKFLOW_ID         VARCHAR(100) NOT NULL,
    CALLER              VARCHAR(100),
    SESSION_ID          VARCHAR(100) NOT NULL,
    STATUS              VARCHAR(20) NOT NULL,      -- QUEUED/RUNNING/WAITING_APPROVAL/PAUSED/DONE/FAILED/CANCELLED
    CURRENT_STEP_INDEX  INT NOT NULL DEFAULT 0,
    CONTEXT_JSON        JSONB NOT NULL DEFAULT '{}',
    RESULT_TEXT         TEXT,
    ERROR_MESSAGE       TEXT,
    CREATED_AT          TIMESTAMPTZ NOT NULL DEFAULT now(),
    UPDATED_AT          TIMESTAMPTZ NOT NULL DEFAULT now(),
    PAUSE_REQUESTED     BOOLEAN NOT NULL DEFAULT FALSE, -- 사람이 일시정지를 요청함(다음 step 전에 멈춘다)
    REQUESTED_BY        VARCHAR(100),              -- 실행을 시작한 사용자(dstone-boot 로그인 id). 화면의 "내 실행"과 조작 권한에 쓴다
    OWNER_INSTANCE      VARCHAR(100),              -- 이 실행을 돌리는(또는 대기열에 넣은) 엔진 인스턴스 id
    HEARTBEAT_AT        TIMESTAMPTZ, -- OWNER_INSTANCE가 살아 있다고 마지막으로 알린 시각
    DEFINITION_SET_ID  VARCHAR(16)
);
CREATE INDEX IF NOT EXISTS IDX_AI_WORKFLOW_EXECUTION_STATUS ON AI_WORKFLOW_EXECUTION(STATUS);
CREATE INDEX IF NOT EXISTS IDX_AI_WORKFLOW_EXECUTION_CREATED ON AI_WORKFLOW_EXECUTION(CREATED_AT DESC, EXECUTION_ID);
CREATE INDEX IF NOT EXISTS IDX_AI_WORKFLOW_EXECUTION_REQUESTED_BY ON AI_WORKFLOW_EXECUTION(REQUESTED_BY, CREATED_AT DESC);

CREATE TABLE IF NOT EXISTS AI_WORKFLOW_EXECUTION_STEP_HISTORY (
    ID                BIGSERIAL PRIMARY KEY,
    EXECUTION_ID      VARCHAR(36) NOT NULL REFERENCES AI_WORKFLOW_EXECUTION(EXECUTION_ID),
    STEP_ID           VARCHAR(100) NOT NULL,
    STEP_TYPE         VARCHAR(20) NOT NULL,
    STEP_REF          VARCHAR(200),
    SUCCESS           BOOLEAN NOT NULL,
    DURATION_MS       BIGINT,
    OUTPUT_SUMMARY    TEXT,
    FAILURE_REASON    TEXT,
    EXECUTED_AT       TIMESTAMPTZ NOT NULL DEFAULT now(),
    ARRIVED_FROM      VARCHAR(100),
    ARRIVED_VIA       VARCHAR(200)
);
CREATE INDEX IF NOT EXISTS IDX_AI_WORKFLOW_EXECUTION_STEP_HISTORY_EXEC ON AI_WORKFLOW_EXECUTION_STEP_HISTORY(EXECUTION_ID);

CREATE TABLE IF NOT EXISTS AI_WORKFLOW_EXECUTION_FILE (
    EXECUTION_ID   VARCHAR(36) NOT NULL REFERENCES AI_WORKFLOW_EXECUTION(EXECUTION_ID),
    STEP_ID        VARCHAR(100) NOT NULL,
    FILE_PATH      VARCHAR(1000) NOT NULL,
    ACTION         VARCHAR(10) NOT NULL,              -- READ / WRITE
    ACCESS_COUNT   INT NOT NULL DEFAULT 1,
    FIRST_AT       TIMESTAMPTZ NOT NULL DEFAULT now(),
    LAST_AT        TIMESTAMPTZ NOT NULL DEFAULT now(),
    CREATED        BOOLEAN,                           -- WRITE일 때 이 step이 새로 만든 파일이면 true(이 열이 생기기 전 기록은 NULL)
    PRIMARY KEY (EXECUTION_ID, STEP_ID, FILE_PATH, ACTION)
);

CREATE TABLE IF NOT EXISTS AI_WORKFLOW_EXECUTION_FILE_BACKUP (
    EXECUTION_ID    VARCHAR(100)  NOT NULL,
    STEP_ID         VARCHAR(200)  NOT NULL,
    HISTORY_INDEX   INT           NOT NULL,
    FILE_PATH       VARCHAR(2000) NOT NULL,
    BEFORE_HASH     VARCHAR(64),
    CONTENT         BYTEA,
    SKIP_REASON     VARCHAR(500),
    AFTER_HASH      VARCHAR(64),
    CREATED_AT      TIMESTAMPTZ   NOT NULL,
    UPDATED_AT      TIMESTAMPTZ   NOT NULL,
    PRIMARY KEY (EXECUTION_ID, STEP_ID, HISTORY_INDEX, FILE_PATH)
);

CREATE TABLE IF NOT EXISTS AI_WORKFLOW_EXECUTION_METRIC (
    EXECUTION_ID       VARCHAR(36)  NOT NULL REFERENCES AI_WORKFLOW_EXECUTION(EXECUTION_ID),
    STEP_ID            VARCHAR(100) NOT NULL,
    AGENT_ID           VARCHAR(200) NOT NULL,
    MODEL              VARCHAR(200),
    CALLS              INT          NOT NULL DEFAULT 0,
    ROUNDS             INT          NOT NULL DEFAULT 0,
    PROMPT_TOKENS      BIGINT       NOT NULL DEFAULT 0,
    COMPLETION_TOKENS  BIGINT       NOT NULL DEFAULT 0,
    TOOL_CALLS         INT          NOT NULL DEFAULT 0,
    GUARD_HITS         INT          NOT NULL DEFAULT 0,
    ELAPSED_MS         BIGINT       NOT NULL DEFAULT 0,
    MAX_ROUND_MS       BIGINT       NOT NULL DEFAULT 0,
    SINGLE_TOOL_ROUNDS INT          NOT NULL DEFAULT 0,
    REASONING_TOKENS   BIGINT       NOT NULL DEFAULT 0,
    DISCARDED_ROUNDS   INT          NOT NULL DEFAULT 0,
    DISCARDED_MS       BIGINT       NOT NULL DEFAULT 0,
    UPDATED_AT         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (EXECUTION_ID, STEP_ID, AGENT_ID)
);

COMMENT ON TABLE  AI_WORKFLOW_EXECUTION                      IS 'Workflow 실행 1건의 현재 상태 (실행 1건 = 1행)';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION.EXECUTION_ID         IS '실행 ID (UUID)';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION.WORKFLOW_ID          IS '실행한 Workflow 정의 ID';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION.CALLER               IS '호출자 (X-API-Key 로 확인한 호출 시스템)';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION.SESSION_ID           IS '대화 세션 ID. 재개할 때 대화 히스토리를 이어 가는 키';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION.STATUS               IS '상태: QUEUED/RUNNING/WAITING_APPROVAL/PAUSED/DONE/FAILED/CANCELLED';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION.CURRENT_STEP_INDEX   IS '다음에 실행할(또는 멈춘) step 의 순번';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION.CONTEXT_JSON         IS '실행 문맥 (JSON): input, state, 정의 사본 등. 재개·되감기에 쓴다';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION.RESULT_TEXT          IS '최종 결과';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION.ERROR_MESSAGE        IS '실패했을 때의 오류 메시지';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION.CREATED_AT           IS '요청 시각';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION.UPDATED_AT           IS '마지막 상태 변경 시각';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION.PAUSE_REQUESTED      IS '사람이 일시정지를 요청했는지 (다음 step 전에 멈춘다)';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION.REQUESTED_BY         IS '실행을 시작한 사용자 (AI 콘솔 로그인 id). 화면의 "내 실행"과 조작 권한에 쓴다';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION.OWNER_INSTANCE       IS '이 실행을 돌리는(또는 대기열에 넣은) 엔진 인스턴스 id';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION.HEARTBEAT_AT         IS 'OWNER_INSTANCE 가 살아 있다고 마지막으로 알린 시각. 오래되면 고아 실행으로 정리한다';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION.DEFINITION_SET_ID IS '이 실행이 시작할 때 쓴 정의 묶음. 비어 있으면(옛 실행) 지금 등록된 정의를 쓴다';
COMMENT ON TABLE  AI_WORKFLOW_EXECUTION_STEP_HISTORY                 IS 'Workflow 실행이 거쳐 간 step 기록. 같은 step 을 다시 돌면 행이 또 쌓인다';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_STEP_HISTORY.ID              IS '기록 ID (일련번호)';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_STEP_HISTORY.EXECUTION_ID    IS '실행 ID';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_STEP_HISTORY.STEP_ID         IS 'step id (step00~step99)';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_STEP_HISTORY.STEP_TYPE       IS 'step 종류: AGENT/SUPERVISOR/ROUTER/TOOL/APPROVAL';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_STEP_HISTORY.STEP_REF        IS 'step 이 부른 Agent id 나 Tool 이름';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_STEP_HISTORY.SUCCESS         IS '성공 여부';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_STEP_HISTORY.DURATION_MS     IS '걸린 시간 (밀리초)';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_STEP_HISTORY.OUTPUT_SUMMARY  IS '성공했을 때의 결과 요약';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_STEP_HISTORY.FAILURE_REASON  IS '실패 사유';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_STEP_HISTORY.EXECUTED_AT     IS '실행 시각';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_STEP_HISTORY.ARRIVED_FROM    IS '이 step으로 오기 직전에 끝난 step id(첫 step·되감기는 NULL)';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_STEP_HISTORY.ARRIVED_VIA     IS '그 step에서 온 길: 고른 route 이름, onFailure, rewind(next로 왔으면 NULL)';
COMMENT ON TABLE  AI_WORKFLOW_EXECUTION_FILE                 IS 'Workflow 실행 중 step 이 읽고 쓴 파일 목록. 같은 (실행, step, 경로, 동작)은 한 행. 파일 내용은 저장하지 않는다';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_FILE.EXECUTION_ID    IS '실행 ID';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_FILE.STEP_ID         IS 'step id';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_FILE.FILE_PATH       IS '파일 경로';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_FILE.ACTION          IS '동작: READ/WRITE';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_FILE.ACCESS_COUNT    IS '접근 횟수';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_FILE.FIRST_AT        IS '처음 접근한 시각';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_FILE.LAST_AT         IS '마지막으로 접근한 시각';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_FILE.CREATED         IS 'WRITE 일 때 이 step 이 새로 만든 파일인지. 재실행 때 이 파일만 지운다 (이 열이 생기기 전 기록은 NULL)';

COMMENT ON TABLE  AI_WORKFLOW_EXECUTION_FILE_BACKUP                IS 'step 이 파일을 쓰기 전의 내용. 되감기가 이것으로 파일을 되돌린다';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_FILE_BACKUP.EXECUTION_ID   IS '실행 ID';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_FILE_BACKUP.STEP_ID        IS 'step id';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_FILE_BACKUP.HISTORY_INDEX  IS '쓸 때까지 실행 기록에 쌓인 줄 수';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_FILE_BACKUP.FILE_PATH      IS '파일 경로';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_FILE_BACKUP.BEFORE_HASH    IS '쓰기 전 내용의 SHA-256. 없던 파일은 -, 담지 못했으면 NULL';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_FILE_BACKUP.CONTENT        IS '쓰기 전 내용(없던 파일이거나 담지 못했으면 NULL)';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_FILE_BACKUP.SKIP_REASON    IS '담지 못한 이유';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_FILE_BACKUP.AFTER_HASH     IS '이 step 이 마지막으로 쓴 뒤의 SHA-256. 그 뒤 다른 곳에서 바뀌었는지 가린다';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_FILE_BACKUP.CREATED_AT     IS '처음 담은 시각';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_FILE_BACKUP.UPDATED_AT     IS '마지막으로 바꾼 시각';
COMMENT ON TABLE  AI_WORKFLOW_EXECUTION_METRIC                    IS 'Workflow 실행의 step·Agent별 지표. step이 끝날 때 값을 더해 쓴다(같은 step을 또 돌면 더해진다)';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_METRIC.EXECUTION_ID       IS '실행 ID';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_METRIC.STEP_ID            IS 'step id';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_METRIC.AGENT_ID           IS '부른 Agent id(Sub Agent도 따로 한 행)';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_METRIC.MODEL              IS '쓴 모델';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_METRIC.CALLS              IS '이 step에서 이 Agent를 부른 횟수(재시도, forEach 포함)';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_METRIC.ROUNDS             IS 'LLM 회차';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_METRIC.PROMPT_TOKENS      IS '입력 토큰';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_METRIC.COMPLETION_TOKENS  IS '출력 토큰';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_METRIC.TOOL_CALLS         IS '모델이 요청한 Tool 호출 수';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_METRIC.GUARD_HITS         IS '반복·예산·재읽기 가드가 막거나 안내로 바꾼 횟수';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_METRIC.ELAPSED_MS         IS 'LLM 회차에 걸린 시간 합(밀리초)';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_METRIC.MAX_ROUND_MS       IS '가장 오래 걸린 LLM 회차(밀리초)';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_METRIC.SINGLE_TOOL_ROUNDS IS 'Tool을 하나만 요청한 회차 수';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_METRIC.REASONING_TOKENS   IS '출력 토큰 가운데 생각에 쓴 토큰(provider가 알려 줄 때만)';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_METRIC.DISCARDED_ROUNDS   IS '버리고 다시 부른 회차 수(ROUNDS에도 들어 있음)';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_METRIC.DISCARDED_MS       IS '버린 회차에 걸린 시간 합(ELAPSED_MS에도 들어 있음)';
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_METRIC.UPDATED_AT         IS '마지막으로 값을 더한 시각';


/**********************************************
4. 정의 묶음 (AI_DEFINITION_*)

Workflow·Agent·Skill 정의 전체의 한 시점 사본. 내용이 같으면 SET_ID도 같고, 실행은 시작할 때의 묶음으로 끝까지 돈다.
**********************************************/

CREATE TABLE IF NOT EXISTS AI_DEFINITION_TEXT (
    TEXT_HASH   VARCHAR(64) PRIMARY KEY,
    TEXT        TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS AI_DEFINITION_SET (
    SET_ID         VARCHAR(16) PRIMARY KEY,
    PARENT_SET_ID  VARCHAR(16),
    SOURCE         VARCHAR(20) NOT NULL,
    LABEL          VARCHAR(200),
    MCP_HASH       VARCHAR(64),
    CREATED_AT     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CREATED_BY     VARCHAR(100)
);

CREATE TABLE IF NOT EXISTS AI_DEFINITION_SET_FILE (
    SET_ID     VARCHAR(16)  NOT NULL REFERENCES AI_DEFINITION_SET(SET_ID),
    PATH       VARCHAR(500) NOT NULL,
    TEXT_HASH  VARCHAR(64)  NOT NULL REFERENCES AI_DEFINITION_TEXT(TEXT_HASH),
    PRIMARY KEY (SET_ID, PATH)
);

COMMENT ON TABLE  AI_DEFINITION_TEXT                  IS '정의 파일 내용. 내용의 해시로 한 번만 저장한다(묶음이 여러 개여도 바뀐 파일만큼만 늘어난다)';
COMMENT ON COLUMN AI_DEFINITION_TEXT.TEXT_HASH        IS '내용의 SHA-256(16진수 64자)';
COMMENT ON COLUMN AI_DEFINITION_TEXT.TEXT             IS '파일 내용(UTF-8 글자)';
COMMENT ON TABLE  AI_DEFINITION_SET                   IS '정의 묶음. 같은 내용이면 같은 SET_ID라 행이 늘지 않는다';
COMMENT ON COLUMN AI_DEFINITION_SET.SET_ID            IS '(경로, 내용 해시) 목록을 정렬해 SHA-256 한 값의 앞 16자';
COMMENT ON COLUMN AI_DEFINITION_SET.PARENT_SET_ID     IS '이 묶음을 만들기 직전의 현재 묶음';
COMMENT ON COLUMN AI_DEFINITION_SET.SOURCE            IS '만든 이유: BOOT/RELOAD/DESIGNER/LEARNING/CANDIDATE/ROLLBACK';
COMMENT ON COLUMN AI_DEFINITION_SET.LABEL             IS '사람이 읽을 설명(예: sm-developer-agent 3.3.0 → 3.4.0)';
COMMENT ON COLUMN AI_DEFINITION_SET.MCP_HASH          IS 'MCP 정의 파일들의 해시. MCP는 기동 때 연결하므로 묶음에 넣지 않고 해시만 남긴다';
COMMENT ON COLUMN AI_DEFINITION_SET.CREATED_AT        IS '처음 만든 시각';
COMMENT ON COLUMN AI_DEFINITION_SET.CREATED_BY        IS '만든 사람(자동이면 비움)';
COMMENT ON TABLE  AI_DEFINITION_SET_FILE              IS '정의 묶음에 든 파일 목록(경로 → 내용 해시)';
COMMENT ON COLUMN AI_DEFINITION_SET_FILE.SET_ID       IS '정의 묶음 ID';
COMMENT ON COLUMN AI_DEFINITION_SET_FILE.PATH         IS '정의 폴더 기준 경로(예: agents/sm/sm-developer-agent.md)';
COMMENT ON COLUMN AI_DEFINITION_SET_FILE.TEXT_HASH    IS '파일 내용의 해시(AI_DEFINITION_TEXT)';


/**********************************************
5. SM 업무 요청 (AI_SM_*)

net.dstone.ai.sm. 요청서의 원본은 AI_SM_REQUEST이고 00.request.md는 저장할 때마다 다시 만든다.
**********************************************/

CREATE TABLE IF NOT EXISTS AI_SM_REQUEST (
    REQUEST_ID          VARCHAR(30)  PRIMARY KEY,                -- REQ-yyyyMMdd-NNN
    TITLE               VARCHAR(200) NOT NULL,
    PROJECT_ID          VARCHAR(50)  NOT NULL,
    STATUS              VARCHAR(20)  NOT NULL,                   -- DRAFT/REVIEW/FEEDBACK/CONFIRM_WAIT/CONFIRMED/DESIGN/DEVELOP/DONE/REJECTED/CANCELED
    REQUESTER_ID        VARCHAR(50)  NOT NULL,
    OPS_ID              VARCHAR(50),                             -- 전산관리 담당자
    ARCHITECT_ID        VARCHAR(50),                             -- 설계자
    DEVELOPER_ID        VARCHAR(50),                             -- 개발자
    CONTENT_JSON        TEXT         NOT NULL,                   -- 요청 항목(R-01 …)
    SEND_REASON         VARCHAR(1000),                           -- 빈 내용이 있는데 보낸 사유
    CONFIRMED_DOCUMENT  TEXT,                                    -- 확정 시점의 00.request.md
    CONFIRMED_AT        TIMESTAMPTZ,
    REVISION            INT          NOT NULL DEFAULT 0,         -- 동시 저장 확인용
    CREATED_AT          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UPDATED_AT          TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS AI_SM_PLAN (
    REQUEST_ID          VARCHAR(30)  PRIMARY KEY,                -- AI_SM_REQUEST
    PLAN_JSON           TEXT         NOT NULL,                   -- 공통 사항, 기능, 단계, 제외, 현업 질문, 전산 메모
    REVISION            INT          NOT NULL,                   -- 동시 저장 확인용
    UPDATED_BY          VARCHAR(50)  NOT NULL,
    UPDATED_AT          TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS AI_SM_MESSAGE (
    MESSAGE_ID          BIGSERIAL    PRIMARY KEY,
    REQUEST_ID          VARCHAR(30)  NOT NULL,
    ROLE                VARCHAR(20)  NOT NULL,                   -- user / assistant
    AUTHOR_ID           VARCHAR(50),
    ITEM_ID             VARCHAR(10),
    BODY                TEXT         NOT NULL,
    CHOICES_JSON        TEXT,                                    -- 질문의 선택지
    CREATED_AT          TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS IDX_AI_SM_MESSAGE ON AI_SM_MESSAGE (REQUEST_ID, MESSAGE_ID);

CREATE TABLE IF NOT EXISTS AI_SM_ASSIST_MESSAGE (
    MESSAGE_ID          BIGSERIAL    PRIMARY KEY,
    REQUEST_ID          VARCHAR(30)  NOT NULL,
    EXECUTION_ID        VARCHAR(64)  NOT NULL,                   -- 대화가 오간 실행
    STEP_ID             VARCHAR(50)  NOT NULL,                   -- 그때 기다리던 승인 step
    STAGE               VARCHAR(20)  NOT NULL,                   -- request / spec / impact / design / develop. request 는 EXECUTION_ID, STEP_ID 가 빈 글
    ROLE                VARCHAR(20)  NOT NULL,                   -- user / assistant
    KIND                VARCHAR(20)  NOT NULL,                   -- chat / briefing(도우미가 먼저 건 말) / failed(답을 만들지 못함)
    AUTHOR_ID           VARCHAR(50),
    BODY                TEXT         NOT NULL,
    DETAIL_JSON         TEXT,                                    -- 근거, 수정 제안(처리 결과 포함), 의견 초안, 질문 초안
    DOC_HASH            VARCHAR(64),                             -- 첫 말을 만들 때 본 문서들의 지문
    CREATED_AT          TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS IDX_AI_SM_ASSIST_MESSAGE ON AI_SM_ASSIST_MESSAGE (REQUEST_ID, MESSAGE_ID);

CREATE TABLE IF NOT EXISTS AI_SM_ATTACHMENT (
    ATTACHMENT_ID       BIGSERIAL    PRIMARY KEY,
    REQUEST_ID          VARCHAR(30)  NOT NULL,
    ITEM_ID             VARCHAR(10),
    FILE_NAME           VARCHAR(300) NOT NULL,
    STORED_NAME         VARCHAR(300) NOT NULL,                   -- 요청 폴더의 attachments 아래 파일 이름
    MEDIA_TYPE          VARCHAR(100) NOT NULL,
    FILE_SIZE           BIGINT       NOT NULL,
    CONTENT_TEXT        TEXT,                                    -- 문서에서 뽑은 글, 이미지는 AI 가 읽은 설명
    CREATED_AT          TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS AI_SM_FEEDBACK (
    FEEDBACK_ID         BIGSERIAL    PRIMARY KEY,
    REQUEST_ID          VARCHAR(30)  NOT NULL,
    ITEM_ID             VARCHAR(10),
    QUESTION            TEXT         NOT NULL,
    ANSWER              TEXT,
    ASKED_BY            VARCHAR(50)  NOT NULL,
    ASKED_AT            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    ANSWERED_AT         TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS AI_SM_RUN (
    EXECUTION_ID        VARCHAR(36)  PRIMARY KEY,                -- AI_WORKFLOW_EXECUTION
    REQUEST_ID          VARCHAR(30)  NOT NULL,
    RUN_TYPE            VARCHAR(10)  NOT NULL,                   -- REVIEW(검토용 분석) / MAIN(설계·개발)
    STARTED_BY          VARCHAR(50)  NOT NULL,
    REQUEST_REVISION    INT,                                     -- 실행을 시작할 때의 AI_SM_REQUEST.REVISION
    CREATED_AT          TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS AI_SM_HISTORY (
    HISTORY_ID          BIGSERIAL    PRIMARY KEY,
    REQUEST_ID          VARCHAR(30)  NOT NULL,
    STATUS              VARCHAR(20)  NOT NULL,
    NOTE                VARCHAR(1000),
    ACTOR_ID            VARCHAR(50),
    CREATED_AT          TIMESTAMPTZ  NOT NULL DEFAULT now()
);

COMMENT ON TABLE  AI_SM_REQUEST IS 'SM 업무 요청서(원본). 00.request.md는 저장할 때마다 이 행으로 다시 만든다';
COMMENT ON TABLE  AI_SM_PLAN IS '업무 요청의 작업 나누기 단계표(요청당 1행)';
COMMENT ON TABLE  AI_SM_MESSAGE IS '업무 요청 작성·검토의 대화';
COMMENT ON TABLE  AI_SM_ASSIST_MESSAGE IS 'SM 도우미의 대화(검토 화면, 실행의 승인 단계). 요청 하나에 한 줄기로 이어진다';
COMMENT ON TABLE  AI_SM_ATTACHMENT IS '업무 요청의 첨부 파일 정보. 파일은 요청 폴더의 attachments에 있다';
COMMENT ON TABLE  AI_SM_FEEDBACK IS '전산 담당이 요청자에게 묻는 질문과 답';
COMMENT ON TABLE  AI_SM_RUN IS '업무 요청에서 시작한 Workflow 실행';
COMMENT ON TABLE  AI_SM_HISTORY IS '업무 요청의 상태 변경 이력';
