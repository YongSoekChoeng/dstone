-- 2026-12-12 엔진개선 M2-R 리뷰 반영. 이미 만든 DB에서 실행한다(여러 번 실행해도 된다).
--  - 평가 DB를 확인할 때의 연결 지문: 프로젝트관리에서 연결 주소·계정이 바뀌면 초기화를 거부한다
--  - 평가 실행의 heartbeat: 같은 DB를 쓰는 다른 엔진(시험 사본)이 뜰 때, 살아 있는 평가를 멈춤으로 바꾸지 않게 한다
ALTER TABLE AI_BENCH_PROJECT ADD COLUMN IF NOT EXISTS EVAL_DB_CONFIRMED_URL VARCHAR(600);
ALTER TABLE AI_BENCH_RUN     ADD COLUMN IF NOT EXISTS HEARTBEAT_AT TIMESTAMPTZ;

-- 지문이 없는 옛 확인은 다시 받는다(어느 연결을 확인했는지 알 수 없어서)
UPDATE AI_BENCH_PROJECT SET EVAL_DB_CONFIRMED_BY = NULL, EVAL_DB_CONFIRMED_AT = NULL
 WHERE EVAL_DB_CONFIRMED_BY IS NOT NULL AND EVAL_DB_CONFIRMED_URL IS NULL;

COMMENT ON COLUMN AI_BENCH_PROJECT.EVAL_DB_CONFIRMED_URL IS '확인할 때의 연결 지문(주소|계정). 프로젝트관리에서 연결이 바뀌면 초기화를 거부한다';
COMMENT ON COLUMN AI_BENCH_RUN.HEARTBEAT_AT              IS '돌리는 엔진이 30초마다 남기는 시각. 3분 넘게 멈추면 다른 엔진이 STOPPED(엔진 재기동)로 정리한다';
