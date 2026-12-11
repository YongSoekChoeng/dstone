/**********************************************
정의 묶음(AI_DEFINITION_*)과 AI_WORKFLOW_EXECUTION.DEFINITION_SET_ID를 이미 만든 DB에 더한다.
**********************************************/
-- 2026-12-12 정의 묶음(Definition Set): Workflow·Agent·Skill 정의 전체의 한 시점 사본.
-- 내용이 같으면 SET_ID도 같다. 실행은 시작할 때의 묶음으로 끝까지 돈다(설계: .claude/docs/ai-engine-improve.md 4.1).
-- 여러 번 실행해도 된다.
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

ALTER TABLE AI_WORKFLOW_EXECUTION ADD COLUMN IF NOT EXISTS DEFINITION_SET_ID VARCHAR(16);

COMMENT ON TABLE  AI_DEFINITION_TEXT                  IS '정의 파일 내용. 내용의 해시로 한 번만 저장한다(묶음이 여러 개여도 바뀐 파일만큼만 늘어난다)';
COMMENT ON COLUMN AI_DEFINITION_TEXT.TEXT_HASH        IS '내용의 SHA-256(16진수 64자)';
COMMENT ON COLUMN AI_DEFINITION_TEXT.TEXT             IS '파일 내용(UTF-8 글자)';

COMMENT ON TABLE  AI_DEFINITION_SET                   IS '정의 묶음. 같은 내용이면 같은 SET_ID라 행이 늘지 않는다';
COMMENT ON COLUMN AI_DEFINITION_SET.SET_ID            IS '(경로, 내용 해시) 목록을 정렬해 SHA-256 한 값의 앞 16자';
COMMENT ON COLUMN AI_DEFINITION_SET.PARENT_SET_ID     IS '이 묶음을 만들기 직전의 현재 묶음';
COMMENT ON COLUMN AI_DEFINITION_SET.SOURCE            IS '만든 이유: BOOT/RELOAD/DESIGNER/LEARNING/CANDIDATE/ROLLBACK';
COMMENT ON COLUMN AI_DEFINITION_SET.LABEL             IS '사람이 읽을 설명(예: sm-verifier-agent 3.3.0 → 3.4.0)';
COMMENT ON COLUMN AI_DEFINITION_SET.MCP_HASH          IS 'MCP 정의 파일들의 해시. MCP는 기동 때 연결하므로 묶음에 넣지 않고 해시만 남긴다';
COMMENT ON COLUMN AI_DEFINITION_SET.CREATED_AT        IS '처음 만든 시각';
COMMENT ON COLUMN AI_DEFINITION_SET.CREATED_BY        IS '만든 사람(자동이면 비움)';

COMMENT ON TABLE  AI_DEFINITION_SET_FILE              IS '정의 묶음에 든 파일 목록(경로 → 내용 해시)';
COMMENT ON COLUMN AI_DEFINITION_SET_FILE.SET_ID       IS '정의 묶음 ID';
COMMENT ON COLUMN AI_DEFINITION_SET_FILE.PATH         IS '정의 폴더 기준 경로(예: agents/sm/sm-verifier-agent.md)';
COMMENT ON COLUMN AI_DEFINITION_SET_FILE.TEXT_HASH    IS '파일 내용의 해시(AI_DEFINITION_TEXT)';

COMMENT ON COLUMN AI_WORKFLOW_EXECUTION.DEFINITION_SET_ID IS '이 실행이 시작할 때 쓴 정의 묶음. 비어 있으면(옛 실행) 지금 등록된 정의를 쓴다';
