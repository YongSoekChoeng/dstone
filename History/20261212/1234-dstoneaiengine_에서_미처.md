# dstoneaiengine_에서_미처

> 생성일시: 2026-12-12 12:34

## 질문

dstone-ai-engine 에서 미처 db에 반영되어있지 않은 부분 반영해줘. 패스워드는 db2admin!@ 야.

---

## 답변

Login expired · Please run /login

---

## 답변

Now let me check the current DB state.

---

## 답변

dstone-ai-engine DB(`dstone_ai`)에 빠져 있던 부분을 모두 반영했습니다. 반영 후 다시 확인해 보니 스키마 파일(02, 05~09)에 정의된 테이블과 컬럼 중 DB에 없는 것은 하나도 남지 않았습니다.

**반영한 내용**
- **새 테이블 14개**
  - 정의 묶음: `ai_definition_text`, `ai_definition_set`, `ai_definition_set_file`
  - 실행 지표: `ai_workflow_execution_metric`
  - 반복 평가: `ai_bench_*` 9개(project, task, check_group, check, policy, workflow, run, run_task, check_result)
  - 프로젝트 그룹: `ai_management_project_group`
- **컬럼 추가**
  - `ai_management_project`: `USER_DESCRIPTION`, `FRONT_DIR`, `FRONT_TOOL`, `FRONT_SCRIPT`, `FRONT_OUTPUT`
  - `ai_workflow_execution`: `DEFINITION_SET_ID`
- **메뉴**
  - 04 스크립트를 실행해 예전 `EVAL` 메뉴와 그 권한 연결을 지웠습니다.
  - 08 스크립트로 관리자 > 엔진개선 메뉴(`IMPROVE`, `IM_TASK`, `IM_BENCH`)를 만들고 ADMIN 권한에 연결했습니다.

**실행 방법**
- 02 → 04 → 03 → 05 → 06 → 07 → 08 → 09 순서로 한 트랜잭션 안에서 돌렸고, 오류 없이 커밋됐습니다.
- 02 스크립트는 62번째 줄부터만 실행했습니다. 앞부분에 있는 `AI_WORKFLOW_EXECUTION`, `AI_WORKFLOW_EXECUTION_STEP_HISTORY` 두 테이블과 인덱스는 `IF NOT EXISTS`가 없어 다시 실행하면 오류가 나는데, 둘 다 이미 DB에 있습니다.
- 03 스크립트는 `ON CONFLICT DO NOTHING`이라 이미 있는 사용자·메뉴·권한은 그대로 뒀습니다.

저장소 파일은 하나도 고치지 않았습니다. 이미 떠 있는 엔진은 새 테이블을 바로 쓸 수 있으니 재기동하지 않아도 됩니다. 다만 메뉴는 다시 로그인해야 사이드바에 나타납니다.
