/**********************************************
Workflow 실행 데이터 삭제 (dstone_ai 데이터베이스에서 실행)

아래 DECLARE의 두 값 중 하나만 채우고 파일 전체를 실행한다.
  v_execution_id : 그 실행 1건
  v_request_id   : 업무 요청(REQ-yyyyMMdd-NNN)에서 시작한 실행 전부

  psql -h localhost -U dstone_ai -d dstone_ai -v ON_ERROR_STOP=1 -f 99-delete-ai-execution.sql

지우는 것
  AI_WORKFLOW_EXECUTION과 step 기록·파일 목록·지표, AI_SM_RUN, AI_SM_ASSIST_MESSAGE(그 실행에서 오간 대화),
  AI_IMPROVE_FAILURE, AI_BENCH_RUN_TASK와 그 채점 결과
남기는 것
  업무 요청서와 요청의 대화·첨부·이력·상태(AI_SM_REQUEST 등), 여러 실행이 같이 쓰는 정의 묶음(AI_DEFINITION_*),
  디스크의 작업 폴더와 산출물 파일

대기 중(QUEUED)이거나 도는 중(RUNNING)인 실행이 있으면 아무것도 지우지 않는다. 화면에서 일시정지한 뒤 실행한다.
DO 블록 하나가 한 트랜잭션이라 중간에 실패하면 전부 원래대로 남는다.
**********************************************/
DO $$
DECLARE
    v_execution_id  VARCHAR := '';   -- 예: 'cded406c-0000-0000-0000-000000000000'
    v_request_id    VARCHAR := '';   -- 예: 'REQ-20261214-001'

    v_ids           VARCHAR[];
    v_busy          TEXT;
    v_count         BIGINT;
BEGIN
    v_execution_id := NULLIF(TRIM(v_execution_id), '');
    v_request_id   := NULLIF(TRIM(v_request_id), '');

    IF (v_execution_id IS NULL) = (v_request_id IS NULL) THEN
        RAISE EXCEPTION 'v_execution_id와 v_request_id 중 하나만 채우세요.';
    END IF;

    -- 지울 실행 ID 모으기
    IF v_execution_id IS NOT NULL THEN
        v_ids := ARRAY[v_execution_id];
    ELSE
        SELECT ARRAY_AGG(EXECUTION_ID) INTO v_ids FROM AI_SM_RUN WHERE REQUEST_ID = v_request_id;
    END IF;

    IF v_ids IS NULL THEN
        RAISE NOTICE '요청 %에서 시작한 실행이 없습니다.', v_request_id;
        RETURN;
    END IF;

    -- 도는 실행을 지우면 엔진이 지운 행에 계속 쓰려다 실패한다
    SELECT STRING_AGG(EXECUTION_ID || '(' || STATUS || ')', ', ') INTO v_busy
      FROM (SELECT EXECUTION_ID, STATUS FROM AI_WORKFLOW_EXECUTION WHERE EXECUTION_ID = ANY (v_ids) FOR UPDATE) E
     WHERE STATUS IN ('QUEUED', 'RUNNING');
    IF v_busy IS NOT NULL THEN
        RAISE EXCEPTION '아직 끝나지 않은 실행이 있습니다: %', v_busy;
    END IF;

    -- 반복 평가: 채점 결과는 FK가 없어 RUN_TASK보다 먼저 지운다
    DELETE FROM AI_BENCH_CHECK_RESULT C
     USING AI_BENCH_RUN_TASK T
     WHERE C.RUN_ID = T.RUN_ID AND C.TASK_ID = T.TASK_ID AND C.ROUND = T.ROUND
       AND T.EXECUTION_ID = ANY (v_ids);
    GET DIAGNOSTICS v_count = ROW_COUNT;
    RAISE NOTICE 'AI_BENCH_CHECK_RESULT              : %', v_count;

    DELETE FROM AI_BENCH_RUN_TASK WHERE EXECUTION_ID = ANY (v_ids);
    GET DIAGNOSTICS v_count = ROW_COUNT;
    RAISE NOTICE 'AI_BENCH_RUN_TASK                  : %', v_count;

    DELETE FROM AI_IMPROVE_FAILURE WHERE EXECUTION_ID = ANY (v_ids);
    GET DIAGNOSTICS v_count = ROW_COUNT;
    RAISE NOTICE 'AI_IMPROVE_FAILURE                 : %', v_count;

    DELETE FROM AI_SM_ASSIST_MESSAGE WHERE EXECUTION_ID = ANY (v_ids);
    GET DIAGNOSTICS v_count = ROW_COUNT;
    RAISE NOTICE 'AI_SM_ASSIST_MESSAGE               : %', v_count;

    DELETE FROM AI_SM_RUN WHERE EXECUTION_ID = ANY (v_ids);
    GET DIAGNOSTICS v_count = ROW_COUNT;
    RAISE NOTICE 'AI_SM_RUN                          : %', v_count;

    DELETE FROM AI_WORKFLOW_EXECUTION_METRIC WHERE EXECUTION_ID = ANY (v_ids);
    GET DIAGNOSTICS v_count = ROW_COUNT;
    RAISE NOTICE 'AI_WORKFLOW_EXECUTION_METRIC       : %', v_count;

    DELETE FROM AI_WORKFLOW_EXECUTION_FILE WHERE EXECUTION_ID = ANY (v_ids);
    GET DIAGNOSTICS v_count = ROW_COUNT;
    RAISE NOTICE 'AI_WORKFLOW_EXECUTION_FILE         : %', v_count;

    DELETE FROM AI_WORKFLOW_EXECUTION_STEP_HISTORY WHERE EXECUTION_ID = ANY (v_ids);
    GET DIAGNOSTICS v_count = ROW_COUNT;
    RAISE NOTICE 'AI_WORKFLOW_EXECUTION_STEP_HISTORY : %', v_count;

    DELETE FROM AI_WORKFLOW_EXECUTION WHERE EXECUTION_ID = ANY (v_ids);
    GET DIAGNOSTICS v_count = ROW_COUNT;
    RAISE NOTICE 'AI_WORKFLOW_EXECUTION              : %', v_count;
END
$$;
