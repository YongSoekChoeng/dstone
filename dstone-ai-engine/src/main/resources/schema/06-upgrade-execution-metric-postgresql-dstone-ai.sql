/**********************************************
Workflow 실행 지표(AI_WORKFLOW_EXECUTION_METRIC)를 이미 만든 DB에 더한다.
**********************************************/
-- 2026-12-12 Workflow 실행 지표: step 안에서 Agent가 쓴 회차, 토큰, Tool 횟수, 가드가 막은 횟수(설계: .claude/docs/ai-engine-improve.md 4.2).
-- Sub Agent도 따로 한 행이다. 엔진이 죽어 step 끝에 쓰지 못한 회차는 잃는다. 여러 번 실행해도 된다.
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
    UPDATED_AT         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (EXECUTION_ID, STEP_ID, AGENT_ID)
);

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
COMMENT ON COLUMN AI_WORKFLOW_EXECUTION_METRIC.UPDATED_AT         IS '마지막으로 값을 더한 시각';
