-- 2026-11-30 이전에 03 스크립트로 메뉴를 만든 DB 만 한 번 실행한다. 그 뒤에 03 스크립트를 다시 실행한다(새 메뉴와 연결이 더해진다).
-- SM 메뉴가 화면 하나에서 하위 화면 묶음으로 바뀌었고, 개요·채팅은 권한이 있는 사용자만 본다(현업 사용자에게는 업무 요청 화면만).
UPDATE ai_management_menu SET URL = NULL, ICON = NULL, SORT_ORDER = 31 WHERE MENU_ID = 'SM_REQUEST';
UPDATE ai_management_menu SET URL = NULL, ICON = NULL, SORT_ORDER = 34 WHERE MENU_ID = 'SM_OPS';
UPDATE ai_management_menu SET URL = NULL, ICON = NULL, SORT_ORDER = 37 WHERE MENU_ID = 'SM_DEV';
UPDATE ai_management_menu SET ALL_USERS_YN = 'N' WHERE MENU_ID IN ('HOME', 'CHAT');
DELETE FROM ai_management_auth_menu WHERE (AUTH_ID, MENU_ID) IN (('SM_REQUEST', 'SM_REQUEST'), ('SM_OPS', 'SM_OPS'), ('SM_DEV', 'SM_DEV'));
-- 설계자·개발자는 SM 실행 화면(/ai/sm/run.html)을 쓴다. Workflow 실행관리 메뉴 연결을 뺀다(이 줄은 여러 번 실행해도 된다).
DELETE FROM ai_management_auth_menu WHERE (AUTH_ID, MENU_ID) IN (('SM_OPS', 'WF_EXEC'), ('SM_DEV', 'WF_EXEC'));
-- 2026-12-07 Agent 평가 기능을 없앴다. 이전에 만든 DB 에서 한 번 실행한다(여러 번 실행해도 된다).
DELETE FROM ai_management_auth_menu WHERE MENU_ID = 'EVAL';
DELETE FROM ai_management_menu WHERE MENU_ID = 'EVAL';
DROP TABLE IF EXISTS AI_EVAL_RUN;
