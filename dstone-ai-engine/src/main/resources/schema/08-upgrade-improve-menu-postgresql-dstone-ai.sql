-- 2026-12-12 관리자 > 엔진개선 메뉴(반복 평가·학습·진화). 이미 만든 DB에서 실행한다(여러 번 실행해도 된다).
-- 화면이 늘 때마다 이 파일과 03 스크립트에 같이 더한다.
INSERT INTO ai_management_menu (MENU_ID, PARENT_ID, MENU_NAME, URL, ICON, SORT_ORDER, USE_YN, ALL_USERS_YN) VALUES
    ('IMPROVE', 'ADMIN',   '엔진개선',  NULL,                          NULL,   94,  'Y', 'N'),
    ('IM_TASK', 'IMPROVE', '평가 과제', '/ai/admin/improve/task.html', 'list', 941, 'Y', 'N'),
    ('IM_BENCH', 'IMPROVE', '반복 평가', '/ai/admin/improve/bench.html', 'list', 942, 'Y', 'N')
ON CONFLICT (MENU_ID) DO NOTHING;

INSERT INTO ai_management_auth_menu (AUTH_ID, MENU_ID) VALUES
    ('ADMIN', 'IM_TASK'),
    ('ADMIN', 'IM_BENCH')
ON CONFLICT DO NOTHING;
