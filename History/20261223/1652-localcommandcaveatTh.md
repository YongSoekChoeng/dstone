# localcommandcaveatTh

> 생성일시: 2026-12-23 16:52

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/model</command-name>
            <command-message>model</command-message>
            <command-args></command-args>

---

## 질문

<local-command-stdout>Set model to `Sonnet 5.6` and saved as your default for new sessions</local-command-stdout>

---

## 질문

dstone-ai-engine 에서  지금 사용하지 않는 테이블 들을 모두 삭제해줄래?  기능소스도 모두.

---

## 답변

먼저 테이블 정의와 실제 사용처를 조사하겠습니다. 삭제는 되돌리기 어려우니, 목록을 확정한 뒤에 손대겠습니다.

---

## 답변

조사는 거의 끝났습니다. 반복 평가(엔진개선) 기능이 다른 코드와 얼마나 얽혀 있는지 마지막으로 확인합니다.

---

## 답변

알겠습니다. 아무것도 삭제하거나 바꾸지 않았습니다. 조회만 했습니다.

**확인한 내용**
- `dstone_ai` DB의 테이블 37개는 `02-create-table-postgresql-dstone-ai.sql`과 일치합니다. 스키마에서 빠진 채 DB에만 남은 옛 테이블은 없습니다.
- 37개 모두 코드에서 참조합니다.
- 데이터가 0건인 테이블은 `ai_improve_failure`(실패 분석 결과)와 `ai_management_project_group`(프로젝트별 그룹 지정) 두 개입니다. 둘 다 연결된 기능이 있어서 비어 있다고 지우면 그 기능이 깨집니다.
- `ai_sm_plan`은 1건뿐이지만 현업요청 검토 화면의 '작업 나누기'가 씁니다.
- 반복 평가·엔진개선 기능은 구현돼 있고 메뉴도 있습니다. 마지막 평가 실행과 실패 분석 실행은 2026-12-12입니다.

생각하신 "사용하지 않는 테이블"이 따로 있다면 테이블 이름이나 화면·기능 이름을 알려 주세요. 그 부분이 어디까지 얽혀 있는지 확인한 뒤 삭제 범위를 먼저 보여 드리겠습니다.
