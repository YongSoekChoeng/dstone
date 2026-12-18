# smworkflow_의_step125

> 생성일시: 2026-12-18 09:50

## 질문

sm-workflow 의 step125 에 대해서 설명해줘.

---

## 답변

**step125 "12-규칙 행동의 데이터 범위 확인"**은 `sm-workflow.yml:425`에 있는 AGENT step입니다. 요구 명세를 만든 뒤, 명세 문서를 그리기 전에 실행됩니다.

**하는 일**
- 요구 명세의 행동 중 `kind`가 "규칙"인 것만 봅니다. 규칙이 하나도 없으면 Tool을 부르지 않고 빈 목록으로 답합니다.
- 규칙이 거르는 컬럼(코드, 구분, 상태 등)을 찾아 개발 DB에서 실제 값 분포를 봅니다.
- 값마다 "대상 / 대상 밖 / 모름"으로 표시합니다.
- 모름인 값은 질문(`Q-D1`, `Q-D2`…)으로 올립니다. 질문마다 기본안이 붙고, 영향도 승인 화면에서 사람이 답합니다. 명세 자체는 고치지 않습니다.
- 빈 값(NULL)과 규칙에 나오지 않는 코드가 모름이 되는 경우가 많습니다.

**흐름**
- 앞 step: 요구 명세 연결을 검사하는 step(`save: specCheck`)입니다. 성공해도 실패해도 step125로 옵니다.
- 입력
  - `project_id`
  - `source_dir`(`projectRevision.sourceRoot`)
  - `behaviors`(`state.spec.behaviors`)
  - `questions`(명세가 이미 올린 질문)
  - `history`(`decisions`, 사람의 결정)
- 저장
  - 성공하면 `state.dataScope`에 `{columns, questions, note}`를 저장합니다.
  - 실패하면 `state.dataScopeError`에 사유를 저장합니다.
- 다음 step: 성공해도 실패해도 step92(요구 명세 문서 그리기)로 갑니다. 실패해도 명세 문서는 데이터 범위 없이 그려집니다.
- 쓰이는 곳: step92 문서의 "데이터 범위" 절, 그리고 영향도 승인의 질문(`dataQuestions`, 578줄 근처)입니다.

**Agent: `sm-data-scope-agent` (v1.1.1, `agents/sm/sm-data-scope-agent.md`)**
- Tool: `dbListConnections`, `dbListTables`, `dbDescribeTable`, `dbProfileColumns`, `knowledgeTableUsage`, `knowledgeSearch`. 호출은 최대 12번입니다.
- 코드의 뜻은 Tool 결과(컬럼 코멘트, 코드 테이블)에서 본 것만 적습니다. 코멘트가 없으면 같은 이름 컬럼이 있는 마스터 테이블에서 찾습니다. 뜻을 못 찾으면 코드값만 적고 대상 여부도 모름으로 둡니다. 1.0.1에서 뜻을 지어내던 문제를 고친 규칙입니다.
- 명세의 질문에 이미 기본안이 있는 값은 그 기본안대로 표시하고 다시 묻지 않습니다. 1.1.0에서 명세는 값을 막는다고 하고 이 Agent는 대상 밖이라고 해서 기본안이 서로 반대로 가던 문제를 고친 규칙입니다.
- `history`에 값을 넣거나 빼라는 결정이 있으면 그대로 따르고 질문하지 않습니다.
- DB를 볼 수 없거나 컬럼을 못 찾으면 `columns`를 빈 목록으로 두고 `note`에 이유를 한 문장 적습니다.

**설계 배경**
이 step이 생기기 전에는 규칙 문장만 보고 설계했기 때문에, 실제 데이터에 있는 대상 밖 값(규칙에 없는 코드, 빈 값)을 아무도 다루지 않았습니다(Agent 1.0.0 주석 기준).
