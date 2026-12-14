/**********************************************
dstone_ai 기본 데이터(사용자 관리). 02-create-table-postgresql-dstone-ai.sql 다음에 실행한다.
여러 번 실행해도 이미 있는 행은 그대로 둔다(ON CONFLICT DO NOTHING). 운영 중 바꾼 메뉴·권한을 덮어쓰지 않는다.

초기 관리자: admin / admin1234 (첫 로그인 때 비밀번호를 바꿔야 한다, PW_CHANGE_YN='Y')
그룹과 권한
  ADMIN(관리자)  → 권한 ADMIN(관리자 표시)   → 관리자 메뉴 전부
  BIZ(현업)      → 권한 SM_REQUEST           → SM > 현업요청(고객요청서 작성·목록)
  ITOPS(전산관리) → 권한 SM_OPS               → SM > 전산관리(검토·설계)
  DEV(개발)      → 권한 SM_DEV               → SM > 개발관리
개요, 채팅은 전산관리·개발·관리자에게 보인다. 현업(BIZ)에게는 업무 요청 화면만 보인다.
**********************************************/

INSERT INTO ai_management_user (USER_ID, USER_NAME, PASSWORD_ENC, USE_YN, PW_CHANGE_YN, CREATED_BY, UPDATED_BY) VALUES
    ('admin', '관리자', 'HzsuRlsZJZ/wYCXUD+jizdxofGHSszL9PiDbo9L0DcQ=', 'Y', 'Y', 'system', 'system')
ON CONFLICT (USER_ID) DO NOTHING;

INSERT INTO ai_management_group (GROUP_ID, GROUP_NAME, DESCRIPTION, SORT_ORDER) VALUES
    ('ADMIN', '관리자', '관리자 메뉴 전부', 10),
    ('BIZ',   '현업', '업무 요청을 올리는 사람', 20),
    ('ITOPS', '전산관리', '요청을 검토·승인하는 전산 담당', 30),
    ('DEV',   '개발', '개발과 개발 승인 담당', 40)
ON CONFLICT (GROUP_ID) DO NOTHING;

INSERT INTO ai_management_auth (AUTH_ID, AUTH_NAME, DESCRIPTION, ADMIN_YN, SORT_ORDER) VALUES
    ('ADMIN',      '관리자', '관리자 메뉴, 남의 Workflow 실행 조작', 'Y', 10),
    ('SM_REQUEST', 'SM 현업요청', 'SM > 현업요청', 'N', 20),
    ('SM_OPS',     'SM 전산관리', 'SM > 전산관리', 'N', 30),
    ('SM_DEV',     'SM 개발관리', 'SM > 개발관리', 'N', 40)
ON CONFLICT (AUTH_ID) DO NOTHING;

INSERT INTO ai_management_menu (MENU_ID, PARENT_ID, MENU_NAME, URL, ICON, SORT_ORDER, USE_YN, ALL_USERS_YN) VALUES
    ('HOME',        NULL,    '개요',               '/ai/index.html',                      'home',      10, 'Y', 'N'),
    ('CHAT',        NULL,    '채팅',               '/ai/chat/chat.html',                  'chat',      20, 'Y', 'N'),
    ('SM',          NULL,    'SM',                 NULL,                                  NULL,        30, 'Y', 'N'),
    ('SM_REQUEST',    'SM',         '현업요청',        NULL,                          NULL,     31, 'Y', 'N'),
    ('SM_REQ_WRITE',  'SM_REQUEST', '고객요청서 작성',  '/ai/sm/request-write.html',   'chat',   32, 'Y', 'N'),
    ('SM_REQ_LIST',   'SM_REQUEST', '고객요청서 목록',  '/ai/sm/request-list.html',    'list',   33, 'Y', 'N'),
    ('SM_OPS',        'SM',         '전산관리',        NULL,                          NULL,     34, 'Y', 'N'),
    ('SM_OPS_REVIEW', 'SM_OPS',     '현업요청 검토',    '/ai/sm/ops-review.html',      'book',   35, 'Y', 'N'),
    ('SM_OPS_DESIGN', 'SM_OPS',     '설계',            '/ai/sm/ops-design.html',      'flow',   36, 'Y', 'N'),
    ('SM_DEV',        'SM',         '개발관리',        NULL,                          NULL,     37, 'Y', 'N'),
    ('SM_DEV_WORK',   'SM_DEV',     '개발',            '/ai/sm/dev.html',             'tool',   38, 'Y', 'N'),
    ('ADMIN',       NULL,    '관리자',              NULL,                                  NULL,        90, 'Y', 'N'),
    ('WF_TEST',     'ADMIN', 'Workflow 테스트',     '/ai/workflow/workflow.html',          'play',      91, 'Y', 'N'),
    ('WF_EXEC',     'ADMIN', 'Workflow 실행관리',   '/ai/admin/workflow/workflow.html',    'list',      92, 'Y', 'N'),
    ('WF_DESIGNER', 'ADMIN', 'Workflow 디자이너',   '/ai/designer/designer.html',          'flow',      93, 'Y', 'N'),
    ('IMPROVE',     'ADMIN', '엔진개선',            NULL,                                  NULL,        94, 'Y', 'N'),
    ('IM_TASK',     'IMPROVE', '평가 과제',         '/ai/admin/improve/task.html',         'list',      941, 'Y', 'N'),
    ('IM_BENCH',    'IMPROVE', '반복 평가',         '/ai/admin/improve/bench.html',        'list',      942, 'Y', 'N'),
    ('MG_USER',     'ADMIN', '사용자관리',          '/ai/admin/management/user.html',      'user',      95, 'Y', 'N'),
    ('MG_GROUP',    'ADMIN', '사용자그룹관리',      '/ai/admin/management/group.html',     'user',      96, 'Y', 'N'),
    ('MG_MENU',     'ADMIN', '메뉴관리',            '/ai/admin/management/menu.html',      'list',      97, 'Y', 'N'),
    ('MG_AUTH',     'ADMIN', '권한관리',            '/ai/admin/management/auth.html',      'tool',      98, 'Y', 'N'),
    ('MG_PROJECT',  'ADMIN', '프로젝트관리',        '/ai/admin/management/project.html',   'folder',    99, 'Y', 'N')
ON CONFLICT (MENU_ID) DO NOTHING;

INSERT INTO ai_management_auth_menu (AUTH_ID, MENU_ID) VALUES
    ('ADMIN', 'WF_TEST'), ('ADMIN', 'WF_EXEC'), ('ADMIN', 'WF_DESIGNER'),
    ('ADMIN', 'IM_TASK'),
    ('ADMIN', 'IM_BENCH'),
    ('ADMIN', 'MG_USER'), ('ADMIN', 'MG_GROUP'), ('ADMIN', 'MG_MENU'), ('ADMIN', 'MG_AUTH'), ('ADMIN', 'MG_PROJECT'),
    ('SM_REQUEST', 'SM_REQ_WRITE'), ('SM_REQUEST', 'SM_REQ_LIST'),
    ('SM_OPS', 'HOME'), ('SM_OPS', 'CHAT'), ('SM_OPS', 'SM_OPS_REVIEW'), ('SM_OPS', 'SM_OPS_DESIGN'),
    ('SM_DEV', 'HOME'), ('SM_DEV', 'CHAT'), ('SM_DEV', 'SM_DEV_WORK'),
    ('ADMIN', 'HOME'), ('ADMIN', 'CHAT')
ON CONFLICT DO NOTHING;

INSERT INTO ai_management_group_auth (GROUP_ID, AUTH_ID) VALUES
    ('ADMIN', 'ADMIN'), ('BIZ', 'SM_REQUEST'), ('ITOPS', 'SM_OPS'), ('DEV', 'SM_DEV')
ON CONFLICT DO NOTHING;

INSERT INTO ai_management_group_user (GROUP_ID, USER_ID) VALUES
    ('ADMIN', 'admin')
ON CONFLICT DO NOTHING;

-- 엔진개선: 실패 분류 코드(FIX_KIND는 이 분류가 기본으로 가는 길)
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
