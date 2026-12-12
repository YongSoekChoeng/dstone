-- 엔진개선 M3: 실패 분석 기록. 기존 DB(dstone_ai)에 한 번 실행한다(새 DB는 02·03에 같은 내용이 있다).
-- 설계: .claude/docs/ai-engine-improve.md 6.2절

-- 분류 코드. 행을 더하면 새 분류가 된다. FIX_KIND는 이 분류가 기본으로 가는 길(LEARNING / DEFINITION / ENGINE_REPORT / NONE)
CREATE TABLE IF NOT EXISTS AI_IMPROVE_CATEGORY (
    CATEGORY_CD  VARCHAR(30)  PRIMARY KEY,
    NAME         VARCHAR(100) NOT NULL,
    FIX_KIND     VARCHAR(20)  NOT NULL,
    DESCRIPTION  TEXT
);

CREATE TABLE IF NOT EXISTS AI_IMPROVE_FAILURE (
    FAILURE_ID        VARCHAR(36)  PRIMARY KEY,
    RUN_ID            VARCHAR(36),
    TASK_ID           VARCHAR(50),
    ROUND             INT,
    EXECUTION_ID      VARCHAR(36)  NOT NULL,
    PROJECT_ID        VARCHAR(50),
    DEFINITION_SET_ID VARCHAR(16),
    STAGE_STEP_ID     VARCHAR(100),
    CATEGORY_CD       VARCHAR(30)  NOT NULL REFERENCES AI_IMPROVE_CATEGORY(CATEGORY_CD),
    SYMPTOM           TEXT         NOT NULL,
    DIRECT_CAUSE      TEXT,
    ROOT_CAUSE        TEXT,
    CONTRIBUTING      TEXT,
    PREVENTABLE       CHAR(1),
    EVIDENCE_JSON     JSONB        NOT NULL,
    CONFIDENCE        VARCHAR(10)  NOT NULL,
    FIX_KIND          VARCHAR(20)  NOT NULL,
    FIX_PROPOSAL      TEXT,
    ANALYZED_BY       VARCHAR(200) NOT NULL,
    HUMAN_CATEGORY_CD VARCHAR(30),
    STATUS            VARCHAR(20)  NOT NULL,
    CREATED_AT        TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS IX_AI_IMPROVE_FAILURE_RUN ON AI_IMPROVE_FAILURE (RUN_ID, TASK_ID, ROUND);

INSERT INTO AI_IMPROVE_CATEGORY (CATEGORY_CD, NAME, FIX_KIND, DESCRIPTION) VALUES
    ('ENGINE',        '엔진이 보장해야 할 것',       'ENGINE_REPORT', '저장, 횟수, 재시도, 값 전달처럼 코드로 보장할 수 있는 것이 빠짐'),
    ('CHECK',         '확인 항목·채점의 결함',       'ENGINE_REPORT', '개발 결과가 아니라 확인 항목이나 채점이 틀림'),
    ('INPUT',         '필요한 정보를 못 받음',       'DEFINITION',    'with 입력이나 TOOL step이 넘겨야 할 정보가 빠짐'),
    ('TOOL',          '도구의 문제',                 'ENGINE_REPORT', '범용 Tool이 쓰기 불편하거나 결과가 틀림'),
    ('WORKFLOW',      'Workflow 구조',               'DEFINITION',    '성격이 다른 일을 한 Agent가 하거나 확인 step이 없음'),
    ('SKILL',         '여러 Agent가 같이 쓸 방법',   'DEFINITION',    '기술·방법 지식이 Skill에 없음'),
    ('SKILL_PROJECT', '프로젝트 지식',               'LEARNING',      '이 프로젝트의 관례·코드값·채번 위치를 몰라 틀림'),
    ('MODEL',         '모델 능력',                   'NONE',          '정보와 지시가 충분한데 모델이 못 함'),
    ('PROMPT',        '프롬프트의 판단 기준',        'DEFINITION',    '판단 기준이 모호해 Agent가 다른 쪽을 고름')
ON CONFLICT (CATEGORY_CD) DO NOTHING;
