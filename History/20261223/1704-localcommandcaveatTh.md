# localcommandcaveatTh

> 생성일시: 2026-12-23 17:04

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

---

## 질문

<pasted_content id="caf6">
아래의 테이블들과 유관한 어플리케이션 기능이 뭘까?
ai_bench_*
ai_definition_*
ai_improve_*
</pasted_content id="caf6">

---

## 답변

화면과 호출 관계를 확인하고 답하겠습니다.

---

## 답변

**`ai_bench_*`와 `ai_improve_*`는 "관리자 > 엔진개선" 기능**이고, **`ai_definition_*`은 Workflow 실행의 핵심 기능**입니다. 마지막 것은 엔진개선과 별개입니다.

| 테이블 | 화면·기능 | 하는 일 | 지우면 |
|---|---|---|---|
| `ai_bench_*` (9개) | 엔진개선 > **평가 과제**, **반복 평가** | 같은 과제를 여러 번 돌려 확인 항목으로 채점하고, 결과 품질을 수치로 비교합니다 | 두 화면만 없어집니다 |
| `ai_improve_*` (2개) | 평가 결과의 **실패 분석** (`improve-failure-analysis` Workflow) | 실패 원인을 분류해 저장합니다. `category`는 분류 기준, `failure`는 분석 결과입니다 | 실패 분석만 없어집니다 |
| `ai_definition_*` (3개) | 화면 메뉴 없음. **Workflow 실행, 디자이너, 재현테스트**가 내부에서 씁니다 | Workflow·Agent·Skill 정의 파일을 묶음으로 저장하고, 각 실행이 시작할 때의 정의로 끝까지 돌게 합니다 | **Workflow 실행이 되지 않습니다** |

`ai_definition_*`의 세 테이블은 다음과 같이 나뉩니다.
- **`ai_definition_set`:** 정의 묶음 하나(언제, 왜 만들었는지)
- **`ai_definition_set_file`:** 묶음에 들어 있는 파일 목록
- **`ai_definition_text`:** 파일 내용. 같은 내용은 한 번만 저장합니다

이 테이블들 덕분에 엔진을 다시 띄우거나 디자이너에서 정의를 고쳐도, 진행 중이거나 일시정지한 실행은 옛 정의로 이어집니다. SM 업무 요청 화면의 실행, Agent 실행, 재현테스트도 이 묶음을 읽습니다.

정리하려면 `ai_bench_*`와 `ai_improve_*`를 한 묶음으로 보고, `ai_definition_*`은 남겨야 합니다. 평가 기능도 정의 묶음을 쓰지만, 의존 방향이 한쪽이라 평가 기능을 지워도 정의 묶음은 그대로 동작합니다.

---

## 질문

실패 분석 은 어디에 붙어있는 기능인가?

---

## 답변

실패 분석은 **반복 평가에 붙은 후속 기능**입니다. 평가에서 실패한 회차 하나를 골라 원인을 분석합니다. 다만 **화면에는 연결돼 있지 않고 API로만 실행**할 수 있습니다. 화면 스크립트에는 이 API를 부르는 곳이 없습니다.

**호출 흐름**
1. `POST /console/management/improve/runs/{runId}/analyze`에 `{taskId, round}`를 보냅니다(`BenchRunController.java:123`).
2. `BenchRunner.analyzeFailure`가 `improve-failure-analysis` Workflow를 시작합니다.
3. 이 Workflow가 실패 근거를 모으고, `improve-failure-analyst-agent`가 원인을 분류한 뒤, 근거를 확인해 `ai_improve_failure`에 저장합니다.
4. `GET /console/management/improve/failures`로 결과를 조회합니다.

그래서 **반복 평가가 없으면 실패 분석은 쓸 수 없습니다.** 분석 대상이 평가 실행의 회차이기 때문입니다. SM 업무 요청이나 일반 Workflow 실행이 실패해도 이 기능과는 연결되지 않습니다.

현재 `ai_improve_failure`는 0건입니다. 2026-12-12에 이 Workflow를 3번 실행한 기록은 있는데, 저장 결과가 남지 않은 이유는 확인하지 않았습니다.
