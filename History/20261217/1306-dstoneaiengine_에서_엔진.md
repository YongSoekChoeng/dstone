# dstoneaiengine_에서_엔진

> 생성일시: 2026-12-17 13:06

## 질문

dstone-ai-engine 에서 엔진개선 (반복 평가 · 학습 · 진화) 관련된 테이블들이 뭐가 있지?

---

## 답변

엔진개선용 테이블은 **15개**이고, 기존 테이블에 더한 컬럼이 1개 있습니다. PostgreSQL `dstone_ai` DB에 있습니다.

### 1. 정의 묶음: 어떤 정의로 돌았나
| 테이블 | 내용 |
|---|---|
| `AI_DEFINITION_SET` | 정의 묶음 (내용이 같으면 같은 `SET_ID`) |
| `AI_DEFINITION_SET_FILE` | 묶음에 든 파일 목록 (경로 → 내용 해시) |
| `AI_DEFINITION_TEXT` | 파일 내용 (해시별로 한 번만 저장) |

기존 `AI_WORKFLOW_EXECUTION`에는 `DEFINITION_SET_ID` 컬럼을 더해, 실행이 어떤 묶음으로 시작했는지 기록합니다.

### 2. 실행 지표: 얼마나 들었나
| 테이블 | 내용 |
|---|---|
| `AI_WORKFLOW_EXECUTION_METRIC` | step·Agent별 호출 수, 토큰, Tool 호출 수, 가드 횟수, 소요 시간 |

### 3. 반복 평가: 돌려 보고 채점
| 구분 | 테이블 | 내용 |
|---|---|---|
| 설정 | `AI_BENCH_PROJECT` | 평가 프로젝트 (기준 리비전, 평가 전용 DB, 초기화 스크립트) |
| | `AI_BENCH_TASK` | 평가 과제 (요청문 + Workflow) |
| | `AI_BENCH_CHECK_GROUP` | 확인 묶음 (과제별, 또는 프로젝트 공통 회귀) |
| | `AI_BENCH_CHECK` | 확인 항목 (HTTP / SQL / FRONTEND_BUILD / MANUAL) |
| | `AI_BENCH_POLICY` | 승인 대기에 섰을 때 누를 단추 |
| | `AI_BENCH_WORKFLOW` | 엔진의 자체 판정을 state 어디서 읽을지 |
| 결과 | `AI_BENCH_RUN` | 평가 1회 (과제 여러 개 × N회차) |
| | `AI_BENCH_RUN_TASK` | 과제 × 회차 결과 (상태, 토큰, 소요 시간) |
| | `AI_BENCH_CHECK_RESULT` | 과제 × 회차 × 확인 항목 채점 결과 |

### 4. 실패 분석: 왜 틀렸나
| 테이블 | 내용 |
|---|---|
| `AI_IMPROVE_CATEGORY` | 실패 분류 코드와 기본 처리 경로 |
| `AI_IMPROVE_FAILURE` | 실패 분석 기록 (증상, 원인, 증거, 수정 제안, 사람 분류) |

### 관계
```
AI_BENCH_PROJECT
 ├─ AI_BENCH_TASK
 └─ AI_BENCH_CHECK_GROUP ── AI_BENCH_CHECK

AI_BENCH_RUN ────────────── AI_DEFINITION_SET ── AI_DEFINITION_SET_FILE ── AI_DEFINITION_TEXT
 └─ AI_BENCH_RUN_TASK ───── AI_WORKFLOW_EXECUTION ── AI_WORKFLOW_EXECUTION_METRIC
     ├─ AI_BENCH_CHECK_RESULT
     └─ AI_IMPROVE_FAILURE ── AI_IMPROVE_CATEGORY
```

**학습(M4)과 진화(M5)용 테이블은 아직 없습니다.** 이 작업은 12-12에 M3-1에서 멈췄고, 학습 항목 테이블과 진화 후보 테이블은 그 뒤 단계입니다. `AI_BENCH_RUN`에 `LEARNING_ITEM_ID`, `CANDIDATE_ID` 컬럼만 미리 만들어 둔 상태입니다.

DDL은 `dstone-ai-engine/src/main/resources/schema/02-create-table-postgresql-dstone-ai.sql`의 292줄(지표), 363줄(정의 묶음), 520줄(반복 평가), 674줄(실패 분석)부터 보면 됩니다.
