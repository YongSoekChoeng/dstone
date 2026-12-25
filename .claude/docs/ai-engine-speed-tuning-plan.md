# dstone-ai-engine 속도 개선 계획 (2026-12-23, 설계 Opus · 구현 Sonnet)

이 문서는 측정 근거, 전체 그림, 작업별 상세 설계를 함께 적는다. 구현하는 쪽(Sonnet)은 다음 순서로 읽고 일한다.
1. 1장(측정)과 2장(전체 그림)을 먼저 읽는다.
2. 3장의 규칙을 지킨다.
3. 4장의 순서대로 5장의 설계를 구현한다.

설계와 코드가 맞지 않으면(이 문서가 말한 클래스·메소드가 없거나 다르게 동작하면) 마음대로 고치지 말고 멈춰서 보고한다. 진행은 맨 아래 "진행 기록"에 한 줄씩 남긴다.

12-23 오전 판(단계 0~7)을 오후에 다시 짰다. 바뀐 점은 2장 표에 있다.

## 1. 측정 요약 (2026-12-23)

### 1.1 엔진 전체 (12-12 이후, 라운드 3,223개)

자료: Windows 엔진 `execution.log`(12-20, 12-22, 12-23), WSL 엔진 `execution.log`, `dstone_ai` DB의 `ai_workflow_execution_step_history`·`ai_workflow_execution_metric`. 모델은 모두 OpenRouter `qwen/qwen3.8-27b`.

- **기계 시간의 93%가 LLM이다.** 라운드 합계 21,956초, Tool 실행 1,536초.
- **LLM 시간은 출력(추론) 토큰과 라운드 수가 좌우한다. 입력 크기는 거의 상관없다.** 출력 500토큰 미만인 라운드는 입력이 1만이든 12만이든 중앙값 1.2~1.8초다. 그래서 속도 작업에서 입력 줄이기·압축은 다루지 않는다.
- 출력 5천 토큰이 넘는 라운드는 전체의 6%인데 시간의 42%를 쓴다. 그 출력이 생각인지 답인지는 지금 모른다(5.1에서 잰다).
- **버려지는 라운드가 LLM 시간의 17%다.** `RunawayRetryAdvisor`가 버리고 다시 부른 라운드로 3,785초다. 많은 순서는 `sm-scenario-write-agent`, `sm-impact-judge-agent`, `sm-scenario-line-agent`, `document-revise-agent`다.
- **한 라운드에 Tool을 하나만 부르는 일이 대부분이다.** `sm-scenario-line-agent` 95%, `sm-verifier-agent` 83%.
- `knowledgeSearch`는 중앙값 0.36초인데 가끔 57초가 걸린다.

### 1.2 한 바퀴 (실행 1613b608, 설계 승인 뒤 35분 12초)

| 구간 | 시간 |
|---|---|
| 개발·빌드·정적 확인 | 약 55초 |
| 요청하지 않은 동작 변화 확인(step127) | 346초. 코드만 읽고, 결과는 맨 끝의 '동작 검증(나머지)'와 승인 화면만 쓴다 |
| 테스트 서버 기동 확인(step29) | 12초 |
| **확인 순서표 한 줄씩 실행(step154)** | **803초**(23줄, 차례대로) |
| **동작 검증(행동별)(step35)** | **773초**(12건, 차례대로) |
| 동작 검증(나머지)·판정 다시 보기 | 약 2분 |

- 하루 21.7시간 가운데 기계가 일한 시간은 1.7시간이다. 나머지는 사람의 승인 대기다.

### 1.3 확인 순서표 한 줄씩 실행 (1613b608, 12-23 Windows 엔진 로그)

- 그날 두 번 돌았다. 재개발 뒤 다시 검증하느라 11:05~11:19(23줄)과 11:58~12:12(24줄)였고, 두 번 모두 약 13분이다. **두 번째의 줄 내용(화면·할 일·확인할 것)은 첫 번째와 글자까지 같았다.**
- 첫 번째: 왕복 272번, LLM 717초(구간의 90%), 줄당 12번, 왕복당 2.6초.

| 왕복의 종류 | 왕복 수 | LLM 시간 | 본 것 |
|---|---|---|---|
| 테스트 서버 확인(`startTestServer`) | 23 | 144초 | 줄마다 첫 왕복. 답은 매번 같다 |
| DB 조회·탐색 | 87 | 약 209초 | 테이블 이름을 짐작했다 틀려 목록을 찾았다. 같은 SQL을 연달아 두 번 보내기도 했다 |
| 화면 조작 | 117 | 약 163초 | 칸 채우기·선택·누르기·확인 창이 조작마다 한 왕복 |
| 화면 열기(`browser_navigate`) | 26 | 44초 | 줄마다 첫 화면으로 간 뒤 메뉴를 누른다 |
| 답 쓰기 | 25 | 168초 | 필요한 일 |

- **23줄은 화면·할 일 모양으로 7가지뿐이다.** 같은 화면에서 같은 일을 값만 바꿔 되풀이하는 줄이 16줄(구좌 추가 5줄, 산출 4줄, 해지 신청 10줄 등)이고, 이 16줄이 왕복 178번을 썼다.
- 출력 100토큰 남짓인 같은 크기의 왕복도 0.7초에서 9.4초까지 흔들렸다(provider 처리량).
- 줄 실행의 LLM 요청·응답 로그가 실행 폴더가 아니라 날짜 폴더 바로 아래(`llm/20261223/`)에 남았다. forEach 스레드의 실행 문맥 문제다(5.5에서 함께 고친다).

### 1.4 이미 있는 장치 (12-21, `ai-engine-test-data-write.md`)

- `TestServerRegistry`는 테스트 서버에서 성공한 쓰기·조회·브라우저 조작(Playwright 코드)·대화 상자 응답을 차례대로 기록한다. 기록마다 step id와 forEach 항목 id(`StepRef.itemId`, 항목 맵의 `id`)가 붙는다.
- `saveTestServerWrites`(step178)가 그 기록을 `test-writes.json`에 저장한다. 지금은 step35만 저장한다.
- `replayChecks`(`ReplayChecksTool`)는 기록을 엔진 안의 `browser_run_code_unsafe`로 다시 실행한다. 첫 실패에서 멈추고, 결과로 조회 결과와 마지막 화면을 준다. 동작 검증에서 7분이 3분으로 줄었고 판정은 네 번 모두 같았다.
- 순서표의 줄은 `id`가 없어(칸은 `line`) 기록에 item이 붙지 않는다. 그래서 줄 실행에는 이 장치를 쓰지 못하고 있다.

## 2. 전체 그림: 오전 안이 어떻게 바뀌었나

| 오전 안 | 지금 | 이유 |
|---|---|---|
| 단계 0 엔진이 속도를 직접 잼 | **그대로**(작업 1). `reasoning_tokens`를 더함 | 모든 효과를 같은 잣대로 재려면 먼저 있어야 한다 |
| 단계 1 서로 기대지 않는 step 동시 실행(`background`/`waitFor`) | **그대로**(작업 5). 거르기 step 옮기기를 더함 | 순서표 개선과 겹치지 않고, 바퀴마다 약 6분 |
| 단계 2-1 여러 범위 읽기 | **그대로**(작업 6) | 코드 읽는 Agent용, 순서표와 무관 |
| 단계 2-2 브라우저 조작 묶기 | **순서표 개선에 합침**(작업 4의 `browserRunSteps`) | 기록 재사용과 같은 Tool로 한다 |
| 단계 2-3 재료 SQL 여러 개 | **그대로**(작업 6) | |
| 단계 3 둘째 바퀴 재생 | **순서표 개선에 합침**(작업 4). 동작 검증에는 이미 있음 | 기존 `replayChecks`를 줄 실행에도 붙인다 |
| 단계 4 검증 안의 겹침 분석 | **그대로**(작업 7) | 동작 검증(773초) 차례 |
| 단계 5 provider·모델·추론 | **그대로**(작업 8), 사용자 결정 D1~D3 대기 | |
| 단계 6 `knowledgeSearch` 지연 | **그대로**(작업 9) | |
| 단계 7 사람 대기 | **그대로**(작업 9), 제안만 | |
| (새) 엔진이 먼저 부르는 Tool | 작업 2 | 줄마다·행동마다 `startTestServer` 왕복을 없앤다. 순서표, 동작 검증, 자동 수정에 모두 듣는다 |
| (새) DB Tool 길 안내 | 작업 3 | DB 탐색 왕복을 줄인다 |
| (새) 같은 화면 줄의 조작 기록 재사용 | 작업 4의 중심 | 1.3절. 되풀이 16줄 |

**하지 않는 것**
- 입력 토큰 줄이기(1.1절 근거). 비용 작업으로 따로 한다.
- `softMaxTokens`를 일괄로 낮추기(12-21 역효과), 스트리밍 중 되풀이 감지로 끊기(12-10에 버림).
- 확인 장치(step·Agent)를 빼서 빨라지게 하기.
- **확인 순서표를 한 줄씩 차례로 실행하는 원칙 되돌리기.** 27b에게 여러 줄의 순서를 글로 맡기면 14번 모두 지키지 못했고, 엔진이 순서를 쥐고 한 줄씩 주자 3번 모두 버그를 잡았다(`ai-engine-step-table-plan.md`). 그래서 줄 순서와 `sequential: true`, 호출 하나에 한 줄을 그대로 둔다. 묶음 실행은 **한 줄 안의 조작**만 묶는다. D4(시험 통로 여러 개)도 한 순서표의 줄을 나누는 뜻이 아니다.
- 지난 판정을 재생 성공만으로 이어받기. 판정은 매번 새로 본 화면·DB로 한다.
- 줄 실행 Agent의 DB 확인 빼기.

## 3. 지킬 규칙

### 3.1 저장소 규칙
- Java: 람다·메소드 참조·Lombok 금지, `@Autowired`, Javadoc 설명은 `<pre>`로 감싼다. 주석은 쉬운 한글로.
- 엔진·Tool·Skill·주석·문서에 특정 Workflow·앱·업무 낱말을 넣지 않는다. 값 종류(금액·날짜·이름)를 나열하지도 않는다. 값은 모두 인자로 받는다.
- YAML에 로직을 넣지 않는다. Workflow 전용 Tool을 만들지 않는다.
- 새 step이나 Agent를 덧붙여 문제를 막지 않는다. 새 step이 꼭 필요하면 멈추고 보고한다. step id는 `stepNN`, 새 step은 최댓값+1.
- 새 Tool이 바깥(DB·브라우저·프로세스)을 바꾸지 않으면 `@ReplaySafe(read, write)`를 붙이고 경로 인자를 빠짐없이 적는다. 바꾸면 붙이지 않는다.
- 정의를 고쳤으면 그 파일의 `version`과 머리 주석을 올린다. 결과를 말할 때는 그 실행의 `DEFINITION_SET_ID`가 고친 정의의 묶음인지 먼저 확인하고 함께 적는다.
- 8081(Windows)과 4081은 건드리지 않는다. 시험 엔진은 8181 사본으로 띄우고, 끝나면 PID로 끈다. 실행 중인 `target/*.jar`를 다시 빌드하지 않는다. 메모리를 많이 쓰는 일은 하나씩 한다.
- 엔진 DB(`dstone_ai`) 스키마 변경: `02-create-table-postgresql-dstone-ai.sql`을 고친다. 이미 있는 DB에 넣을 ALTER 문은 진행 기록에 적고 사용자에게 반영을 부탁한다. 직접 실행하지 않는다.
- 커밋·푸시는 사용자가 말할 때만 한다.
- 사용자에게는 한글로 말한다. step은 name으로(필요하면 id를 괄호로), Agent는 역할 이름과 id로, 실행은 요청 ID와 종류로 말한다. 뜻 없는 번호("3번 단계")로 말하지 않는다.
- 작업마다 `mvn test -DskipTests=false`(엔진 전체)를 돌려 실패 0을 확인한다.

### 3.2 측정 규칙 (OpenRouter 비용)
- 결정적 변경(엔진 기능, Tool 내부, 병렬화)은 단위 시험 + 실제 1회.
- Agent의 선택이 달라지는 변경(프롬프트, Tool 목록, Skill, 모델, 추론 세기)은 2회, 둘이 갈리면 3회. 앞 회차가 기준에 못 미치면 거기서 멈춘다.
- 전체 실행을 새로 돌리기 전에 값싼 방법부터 쓴다: 버린 라운드의 요청 파일 다시 보내기, step 재현테스트, `WorkflowStepper`.
- 속도를 잴 때는 품질도 같이 잰다. 판정(PASS/FAIL/BLOCKED, 줄의 done/matched)이 기준선과 달라졌으면 그 차이부터 설명한다.

### 3.3 사용자 결정이 필요한 것 (결정 전에는 하지 않는다)
- **D1 provider 경로**: OpenRouter provider 고르기(처리량 순, 양자화 조건). POC에만 해당한다.
- **D2 모델 나누기**: 판단이 기계적인 Agent를 더 빠른 공개 가중치 모델로 시험할지. 지금 정책은 "모든 Agent qwen3.8-27b"다.
- **D3 추론 세기**: Agent별로 낮춰 볼지. 12-20 계획에서는 사용자가 제외했다.
- **D4 시험 통로 여러 개**: 서로 기대지 않는 순서표·행동끼리 테스트 서버(또는 브라우저 문맥)를 나눠 돌릴지. 설계 조사만 먼저 한다.
- **D5 승인 대기 중 미리 하기**: 반려되면 LLM 비용을 버린다.
- **결정(2026-12-23, 사용자)**: 공급자와 모델은 지금 설정된 qwen 그대로 간다. D1, D2는 하지 않는다.

## 4. 작업 순서와 멈출 곳

| 순서 | 작업 | 종류 | AI 비용 | 멈춰서 보고할 곳 |
|---|---|---|---|---|
| 1 | 속도를 엔진이 직접 잼 | 엔진 | 없음 | 끝나면 기준선 표와 ALTER 문 |
| 2 | 엔진이 먼저 부르는 Tool(`preTools`) | 엔진 + 정의 | 실제 1회 | 5.2 "막음 확인"이 하나라도 안 맞으면 |
| 3 | DB Tool 길 안내 | Tool | 실제 1회(작업 4와 함께 재도 됨) | 없음 |
| 4 | 순서표 조작 기록 재사용 | 엔진 + Tool + 정의 + Skill | 2~3회 + 품질 시험 1회 | 4-1 조사 결과 보고 뒤 사용자 확인. 채택 조건 미달 |
| 5 | 서로 기대지 않는 step 동시 실행 | 엔진 + 정의 | 실제 1회 | 엔진 설계 메모를 남긴 뒤 진행. 실제 실행 전 비용 확인 |
| 6 | 여러 범위 읽기, 재료 SQL 여러 개 | Tool + Skill | 항목마다 2~3회 | `@ReplaySafe`가 목록 인자를 못 다루면 |
| 7 | 동작 검증 안의 겹침 분석과 기록 재사용 확장 | 분석 | 없음 | 분석 보고 뒤 |
| 8 | provider·모델·추론 | 측정 | 결정마다 | D1~D3 결정 전 하지 않음 |
| 9 | `knowledgeSearch` 지연, 사람 대기 | 분석 | 없음 | 보고만 |

작업이 끝날 때마다 이 문서의 진행 기록, `ai-engine-tuning.md`(측정값), `ai-engine-features.md`(새 엔진 기능), `docs/05.dstone-ai-engine/12.definition-api-operations.html`(키·Tool·API)을 고친다. sm-workflow를 바꾸면 `Z01.dstone-ai-engine-sm-workflow.html`도 고친다.

## 5. 상세 설계

루트는 `dstone-ai-engine/src/main/java/net/dstone/ai/`, 정의는 `dstone-ai-engine/conf/definitions/`다.

### 5.1 작업 1: 속도를 엔진이 직접 잰다 (AI 비용 없음)

**목표:** 이후 모든 작업의 효과를 같은 잣대로 잰다. 지금은 로그를 손으로 긁어야 한다.

**(1) metric 칸 더하기** — `AI_WORKFLOW_EXECUTION_METRIC`(키: 실행·step·Agent, 값은 누적)

| 칸 | 뜻 | 누가 아는가 |
|---|---|---|
| `LLM_MS` | 라운드 시간 합(지금 `ELAPSED_MS`는 Tool 시간까지 든 호출 전체) | `AgentCallStatsAdvisor`(라운드마다 `elapsedMs` 계산) |
| `MAX_ROUND_MS` | 가장 긴 라운드 | 같음 |
| `SINGLE_TOOL_ROUNDS` | Tool을 하나만 부른 라운드 수 | 같음(라운드의 Tool 요청 목록) |
| `REASONING_TOKENS` | 출력 가운데 생각에 쓴 토큰 | 같음. 아래 참고 |
| `DISCARDED_ROUNDS`, `DISCARDED_MS` | `RunawayRetryAdvisor`가 버린 라운드와 그 시간 | `RunawayRetryAdvisor` |

- 알리는 길은 `GuardCounter`(`runtime.metrics`)와 같은 모양으로 만든다. `ExecutionMetrics`가 실행·step·Agent별로 누적하고, `ExecutionMetricStore`가 저장한다. 먼저 `GuardCounter`가 어떻게 Advisor까지 전달되는지 따라가 보고 같은 길을 쓴다.
- `REASONING_TOKENS`: OpenRouter 응답의 `usage.completion_tokens_details.reasoning_tokens`다. Spring AI `Usage.getNativeUsage()`로 읽히는지 먼저 확인한다. 안 읽히면 응답 메시지의 생각 글(`ReasoningStripAdvisor`가 다루는 것)의 글자 수를 `REASONING_CHARS`로 대신 기록하고 진행 기록에 적는다. 라운드 로그 줄(`AgentCallStatsAdvisor` 155행 부근)에도 함께 적는다.
- 스키마: `02-…sql`의 CREATE에 칸을 더한다(BIGINT/INT NOT NULL DEFAULT 0, COMMENT 포함). `sqlmap/metrics/ExecutionMetricDao.xml`의 upsert도 고친다. 기존 DB용 ALTER 문은 진행 기록에 적는다. 칸이 없을 때 엔진이 어떻게 되는지는 기존 칸 추가 이력(git log의 같은 파일)을 보고 같은 방식으로 한다.
- 시험: `ExecutionMetricStoreDbTest`(있음)에 새 칸 누적을 더한다.

**(2) 실행 하나의 시간 보고** — 순수 Java 클래스 `runtime.metrics.ExecutionTiming`과 API `GET /api/ai/workflow/executions/{id}/timing`

- 입력: step 이력(`AI_WORKFLOW_EXECUTION_STEP_HISTORY`, 시작 = `EXECUTED_AT - DURATION_MS`)과 metric 행.
- 결과(JSON):
  - `elapsedMs`(첫 시작~마지막 끝), `machineMs`(step 구간의 합집합), `humanWaitMs`(APPROVAL step 이력 앞의 빈 구간 합)
  - `topSteps`(step별 시간 합 상위 10: stepId, name, 횟수, 합, 최대)
  - `loops`(같은 step이 두 번 이상 돈 것: stepId, 횟수)
  - `llmMs`, `discardedMs`, `toolMs`(= metric `ELAPSED_MS - LLM_MS` 합), `rounds`, `singleToolRounds`, `reasoningTokens`
- step name은 실행의 정의 사본(`CONTEXT_JSON`)에서 찾는다. 못 찾으면 id만 쓴다.
- 화면: 실행 관리의 실행 정보 줄 끝에 `기계 N분 · 대기 N분 · LLM N분(버림 N분)`을 붙인다. 줄을 늘리지 않는다.
- 시험: 지어낸 이력으로 겹치는 구간 합집합, 대기 계산, 바퀴 계산을 확인한다.

**(3) 기준선:** 이 API로 1613b608, ee4c1a6e, edc15615를 계산해 진행 기록에 표로 남긴다. 실행이 지워지면 다시 계산할 수 없으므로 표가 원본이다. 과거 실행에는 새 칸 값이 없으니 비워 둔다.

### 5.2 작업 2: 엔진이 먼저 부르는 Tool (`execution.preTools`)

**목표:** 줄 실행, 동작 검증, 자동 수정 Agent가 호출마다 첫 왕복으로 `startTestServer`를 부르는 것을 없앤다(1613b608 순서표에서만 23번, 144초). 같은 장치로 작업 4의 기록 찾기도 미리 부른다.

**왜 엔진 TOOL step 하나로는 안 되는가:** `TestServerRegistry`의 막음(테스트 DB 별칭만, 테스트 서버 화면만)은 `startTestServer`를 부른 **그 StepRef**(실행·step·forEach 순번)에 걸린다(`opened(stepRef, …)`, `views`). forEach 줄마다 StepRef가 다르므로, 줄마다 그 줄의 문맥에서 `startTestServer`가 불려야 막음이 걸린다. 이 막음을 그대로 두려면 Agent 호출 문맥 안에서 엔진이 대신 부르는 수밖에 없다.

**정의 키** — Agent front matter의 `execution` 아래:
```yaml
execution:
  preTools:
    - tool: startTestServer
      with:
        projectId: ${input.project_id}
        revision: ${input.revision:}
        overlayDir: ${input.base_dir}/dev-resources
```
- `with`의 표현식은 프롬프트 본문과 같은 규칙(`${input.x}`, `:기본값`)으로 이 호출의 입력에서 푼다. 다른 표현식은 레지스트리 검증에서 막는다.
- `tool`은 `tools.allowed`에 있어야 한다(레지스트리 검증, 부팅 실패). 그래야 실패했을 때 Agent가 다시 부를 수 있다. 예외: 5.4의 `recordedSteps`처럼 Agent에게 주지 않을 Tool은 `allowed`에 없어도 되게, 키 `visible: false`를 둔다(이때는 다시 부를 수 없음).

**엔진 동작** (`AgentExecutor`. Tool 콜백 목록을 만든 직후, 첫 LLM 호출 전)
1. `preTools`를 차례로, 이 호출을 위해 만든 **포장된 콜백**(예산·막음·`ToolCallGate`·기록 관찰자가 모두 걸린 것)의 `call(json, toolContext)`로 부른다. 그래야 `TestServerRegistry.opened`, 성공 기록(`succeeded`), Tool 로그, step 파일 기록이 Agent가 부른 것과 똑같이 남는다. `toolContext`도 Agent의 Tool 호출과 같은 것을 쓴다(StepRef·forEach 순번 포함). `visible: false`인 Tool은 목록에 없으므로 같은 포장을 그 Tool 하나에 대해 따로 만들어 부른다.
2. 결과를 사용자 메시지 끝에 붙인다:
   ```
   [엔진이 미리 부른 Tool]
   아래 Tool은 엔진이 이미 불렀습니다. 성공했으면 다시 부르지 마십시오.
   ### startTestServer
   <결과 글>
   ```
   결과 글은 Tool 결과 압축(`ToolResultCompactionAdvisor`) 대상이 아니다. 길이 상한은 설정 `dstone.ai.agent.pre-tools.max-chars`(기본 8000, preTool 하나마다)로 두고, 넘으면 자르고 잘랐다고 적는다.
3. 실패(결과가 `실패…` 또는 `success:false`)여도 Agent 호출은 그대로 한다. 붙인 글에 실패가 보이므로 Agent가 직접 다시 부른다.
4. 예산: preTools 호출도 `maxToolCalls`에 센다(지금 계산과 같은 길). 라운드에는 세지 않는다.
5. 재현테스트(`runtime.replay`)에서는 Agent가 부른 것과 같은 규칙을 따른다. `@ReplaySafe`가 없으면 막히고, 막힌 결과가 그대로 붙는다.
6. 로그: `AgentCallStatsAdvisor`와 같은 줄 모양으로 `agent[…] 미리 부른 Tool [startTestServer] Nms` 한 줄을 남긴다.

**막음 확인 (하나라도 다르면 멈추고 보고)**
- preTools로 `startTestServer`를 부른 줄 호출에서, 다른 서버 주소로 `browser_navigate`하면 거절되는가.
- `test-` 아닌 별칭으로 `dbQuery`하면 거절되는가.
- `toolPrerequisites`의 `startTestServer: [...]`가 풀리는가(succeeded에 들어갔는가).
- 비밀값 자리표시자가 그대로 동작하는가(`dstone.ai.tool.secret.allowed-tools`).

**정의 변경**
- `sm-scenario-line-agent`, `sm-verifier-agent`, `sm-auto-fix-agent`(그리고 `startTestServer`를 첫 Tool로 부르라고 적힌 다른 Agent. `grep -l "startTestServer" agents/`로 찾는다)에 `preTools`를 더한다.
- 본문의 "startTestServer를 먼저 부른다" 문장을 "엔진이 이미 불렀다(아래 [엔진이 미리 부른 Tool]). 실패했을 때만 다시 부른다"로 **바꾼다**(덧붙이지 않는다). `version`과 머리 주석을 올린다.
- `sm-verifier-agent`의 "startTestServer 바로 다음 Tool로 replayChecks"도 "첫 Tool로 replayChecks"로 맞춘다.

**시험(LLM 없음):** `ScriptedChatModel`로 Agent를 부르고 다음을 본다.
- 첫 요청의 사용자 메시지에 미리 부른 결과가 있는지
- 미리 부른 Tool 이름이 succeeded에 들어가 `toolPrerequisites`가 풀리는지
- preTools가 실패했을 때 Agent가 다시 부를 수 있는지
- 레지스트리 검증(`tools.allowed`에 없는 preTool, 허용되지 않는 표현식)

**측정:** 작업 4의 측정에 묶어서 잰다. 이것만 먼저 보려면 순서표 실행 1회로 줄당 왕복 수와 줄 done/matched를 기준선과 비교한다.

### 5.3 작업 3: DB Tool 길 안내 (결정적, Tool만)

**목표:** 줄 실행·동작 검증이 테이블·열 이름을 짐작했다 틀리면, 다음 왕복에서 `dbListTables`/`dbDescribeTable`을 부르는 대신 실패 글에서 바로 길을 보게 한다.

**`DbQueryTool.dbQuery` 실패 글 보강** (`tools/db/DbQueryTool.java`)
- 드라이버 오류에서 "없는 테이블"과 "없는 열"을 가려낸다. DB 종류별 오류 모양(MySQL `Table '…' doesn't exist`·`Unknown column '…'`, PostgreSQL `relation "…" does not exist`·`column "…" does not exist`, Oracle `ORA-00942`·`ORA-00904`)은 `tools.db.DbDialect`에만 둔다. 모르는 DB 종류면 보강하지 않는다.
- 없는 테이블: 같은 별칭의 테이블 목록(`dbListTables`가 쓰는 길)에서 이름이 비슷한 것을 최대 `dstone.ai.tool.db.suggest.max-tables`(기본 8)개 골라 "이름 - 설명" 한 줄씩 붙인다. 비슷함은 (1) 틀린 이름을 `_`로 나눈 낱말이 들어 있는 수, (2) 편집 거리 순으로 고른다. 테이블 목록은 별칭마다 한 번 읽어 실행 동안 캐시한다(`dbListTables`가 이미 캐시하면 그것을 쓴다).
- 없는 열: SQL에서 그 열이 붙은 테이블을 알 수 있으면(FROM의 테이블 하나, 또는 `별칭.열`의 별칭이 가리키는 테이블) 그 테이블의 열 목록(이름·설명)을 붙인다. 알 수 없으면 붙이지 않는다. 열 목록은 `dbDescribeTable`과 같은 길로 얻고 열 수 상한은 `dstone.ai.tool.db.suggest.max-columns`(기본 60)이다.
- 붙이는 글 머리: `참고: 이름이 비슷한 테이블` / `참고: <테이블>의 열`. 실패라는 사실은 바뀌지 않는다(`실패:`로 시작). `TestServerRegistry.isFailure` 판정이 그대로인지 시험으로 확인한다. 실패한 조회는 기록에 남지 않아야 한다.
- 메타데이터 조회라 표본 규칙과는 무관하지만, 결과 글자 수 상한을 둔다.

**같은 SQL 연달아 두 번**은 이번에 다루지 않는다. `RepeatCallGuardCallback`이 세 번째부터 막고 있고, 두 번째까지는 테스트 DB가 바뀌었을 수 있어 막으면 안 된다.

**시험:** DB 종류별 오류 글 분류(지어낸 메시지), 비슷한 이름 고르기, 열 목록 붙이기(기존 DB 시험 틀이 있으면 그것으로). 실제 효과는 작업 4 측정 때 `dbListTables`·`dbDescribeTable` 호출 수 변화로 본다.

### 5.4 작업 4: 순서표 조작 기록 재사용 (이번 계획의 중심)

**목표:** 확인 순서표 한 줄씩 실행(step154)에서
- (가) 같은 실행에서 앞 줄이 같은 화면에서 이미 찾은 조작을, 뒤 줄이 값만 바꿔 한 번에 실행한다.
- (나) 다음 바퀴에 글자까지 같은 줄은 지난 조작을 그대로 재생한다.

어느 쪽이든 **판정은 Agent가 새로 본 화면·DB로 한다.** 기대: 첫 바퀴 약 13분 → 7분, 다음 바퀴 → 4~5분(어림).

#### 4-1. 먼저 조사하고 보고 (구현 전, AI 비용 없음)
다음을 확인해 진행 기록에 적고 사용자에게 보고한다. 설계와 다르면 설계 변경안을 함께 낸다.
1. `browser_run_code_unsafe`의 결과 글에 코드가 돌려준 값(return)이 어떤 모양으로 실리는지. 실제 Playwright MCP로 한 번 확인한다. 4-4의 "넣은 값 읽어 오기"가 이것에 기댄다.
2. 대화 상자 문구(`dialog.message()`)를 코드 안에서 모아 돌려받을 수 있는지. `ReplayChecksTool.dialogPrelude`가 지금 어떻게 거는지 본다.
3. 1613b608의 12-23 순서표 기록이 Windows 엔진에 남아 있는지(실행 폴더·`test-writes.json`). 남아 있으면 step154의 브라우저 기록이 몇 개이고 그중 `replayable:false`가 몇 개인지 센다. 남아 있지 않으면 4-7 측정 때 새로 만든다.
4. 1613b608 줄 실행의 LLM 로그(`llm/20261223/` 바로 아래의 REQ/RES, `-SILENT-request.json`)에서 브라우저 조작 코드를 모아, 4-4의 허용 모양에 들지 않는 코드가 있는지 센다.

#### 4-2. 줄에 항목 id를 붙인다 (엔진, 결정적)
- forEach에 선택 키 `idField`를 더한다. 항목이 맵이고 `id`가 없을 때 이 필드의 값을 항목 id(`StepRef.itemId`)로 쓴다. 기본은 지금처럼 `id`다. `WorkFlowExecutor.runForEach`/`startIteration`에서 `StepRef.iterationOfThread(index, itemId)`에 넘기는 값을 정하는 곳을 고친다.
- step154에 `idField: line`을 준다. 줄 번호가 item이 되어 기록에 남는다.
- 레지스트리 검증: `idField`는 forEach step에만 쓸 수 있다.
- 디자이너(`workflow-designer.js`)의 키 목록·설명과 `12.definition-api-operations.html`의 step 키 표를 고친다.

#### 4-3. 기록 파일에 순서표 줄도 남긴다 (Tool, 결정적)
- step178(`saveTestServerWrites`)의 `stepIds`에 `step154`를 더한다.
- `TestServerWritesTool.merge`의 "이번에 다시 만든 항목" 판단 키를 `item`에서 `(step, item)`으로 바꾼다. 줄 번호 "3"과 행동 id가 섞여도 서로 지우지 않게 하려는 것이다. 옛 파일(step이 없는 기록)은 지금처럼 item만으로 본다.
- `saveTestServerWrites`에 선택 인자 `items`(항목 목록), `itemsStep`(그 항목을 돈 step id), `idField`, `itemFields`(남길 필드 이름 목록)를 더한다. 주면 항목마다 `{kind: "item", step: <itemsStep>, item: <id>, fields: {<필드>: 값}}` 기록을 함께 저장한다. 다음 바퀴에 "같은 줄인가"를 기계로 가리기 위해서다. 이 기록도 `(step, item)` 기준으로 이번 것이 지난 것을 바꾼다.
  - step178에는 `items: ${state.scenarioRows:}`, `itemsStep: step154`, `idField: line`, `itemFields: [screen, kind, task, expect]`를 준다.
- `ReplayChecksTool.recordsOf`와 기록을 읽는 다른 곳(`testServerWritesWithRecord` 등)은 `kind: "item"`을 건너뛴다.
- `ReplayChecksTool.replayChecks`에 선택 인자 `stepId`를 더한다. 주면 그 step의 기록만 고른다. 주지 않으면 지금과 같다.
- 시험: `TestServerWritesTool`/`ReplayChecksTool` 단위 시험에 `(step, item)` 합치기, item 기록 저장·건너뛰기, `stepId` 거르기를 더한다.

순서표가 다음 바퀴에 처음부터 다시 도는 조건은 바꾸지 않는다. step152의 `limit`(결정마다 한 번)과 테스트 서버 원복(승인 대기 때 rollback) 덕분에 다음 바퀴는 같은 출발점에서 시작한다. 그래서 지난 조작을 재생해도 된다.

#### 4-4. 범용 Tool `browserRunSteps` (새 Tool, 바깥을 바꿈 → `@ReplaySafe` 없음)
위치는 `tools/build/BrowserStepsTool.java`(`ReplayChecksTool` 옆)다. Agent에게 보인다.

```
browserRunSteps(
  projectId: string,
  revision?: string,
  steps: [ { code: string, dialog?: "accept" | "dismiss", promptText?: string } ]
) -> {
  ok: boolean,
  failedAt: int | null,          // 1부터
  steps: [ { n, ok, code, value?, dialogs?: [문구], url?, error? } ],
  consoleErrors?: [ ... ],       // 실행하는 동안 새로 생긴 것만
  snapshot: string,              // 마지막 화면, 상한 12000자
  message: string
}
```

- **받는 코드(엄격한 모양만):** 각 `code`는 다음 모양의 한 문장이어야 한다. 모양 검사는 새 클래스 `tools.build.PlaywrightStepCheck`에 둔다. `ReplayChecksTool`의 기존 검사(`URL_TEXT`, `GOTO_*`, `FORBIDDEN`)도 이 클래스로 옮겨 함께 쓰되, `ReplayChecksTool`의 판정 결과는 바뀌지 않게 한다(기존 시험 그대로 통과).
  - `await page.goto('<테스트 서버 주소 또는 {{testServer}}로 시작하는 주소>');`
  - `await page<찾기>.<동작>(<인자>);`
    - 찾기: `.getByRole('…', { name: '…'[, exact: true] })`, `.getByText('…')`, `.getByLabel('…')`, `.getByPlaceholder('…')`, `.getByTestId('…')`, `.getByTitle('…')`, `.locator('…')`, `.filter({ hasText: '…' })`, `.nth(n)`, `.first()`, `.last()`의 연결
    - 동작: `click()`, `dblclick()`, `fill('…')`, `selectOption('…' | ['…', …])`, `check()`, `uncheck()`, `press('…')`, `hover()`
  - 인자는 작은따옴표 문자열 리터럴, 숫자, 위의 옵션 객체만 허용한다. 백틱, `${`(비밀값 자리표시자 `${secret:…}` 하나만 예외), 세미콜론 두 개 이상, 줄바꿈, `page` 밖의 식별자는 거절한다. 거절된 단계는 `ok:false`이고 `error`에 이유를 적으며 실행하지 않는다.
  - 이 모양은 브라우저 MCP가 결과에 적는 코드(`### Ran Playwright code`) 모양과 같다. 기록을 거의 그대로 쓰게 하려는 것이다. 4-1의 4에서 허용 모양 밖의 코드가 많으면 목록을 보고하고 허용 범위를 함께 정한다.
- **실행:** 단계마다 엔진 안에서 `browser_run_code_unsafe`를 부른다. `ReplayChecksTool.replayBrowser`와 같은 길이다(`ToolExecutor.call(caller, stepRef, RUN_CODE, args)`, `wrapWithTimeout`, 비밀값 자리표시자 처리). 공통 부분은 새 컴포넌트 `tools.build.BrowserCodeRunner`로 뽑아 두 Tool이 같이 쓴다. 뽑을 때 `ReplayChecksTool`의 동작은 바꾸지 않는다.
  - `dialog`가 있으면 그 단계 코드 앞에 대화 상자 응답을 미리 건다(`dialogPrelude`와 같은 방식). 뜬 문구는 모아 `dialogs`로 돌려준다(방법은 4-1의 2 결과로 정한다). `dialog`가 없는데 대화 상자가 뜨면 그 단계는 실패로 하고 문구를 `error`에 적는다. 확인 창을 Agent 모르게 넘기지 않으려는 것이다.
  - `fill`·`selectOption`은 실행 뒤 같은 찾기로 `inputValue()`를 읽어 `value`로 돌려준다(4-1의 1 결과에 따라. 못 하면 빼고 보고).
  - 단계마다 결과 글의 `Page URL`을 `url`로 적는다.
  - 첫 실패에서 멈춘다. 끝나면(성공이든 실패든) `browser_snapshot`을 한 번 불러 `snapshot`에 담는다.
- **막음:**
  - 이 step에서 `startTestServer`가 성공해 있어야 한다. 곧 `TestServerService.endpoint(key, revision)`이 있고 `TestServerRegistry`에 이 StepRef의 view가 있어야 한다. 없으면 실행하지 않고 "먼저 startTestServer"를 돌려준다.
  - `goto`는 테스트 서버 주소만 허용한다. 화면을 아직 열지 않은 view(`opened=false`)에서 첫 단계가 `goto`가 아니면 거절한다. `goto`에 성공하면 view의 `opened`를 켠다(`TestServerRegistry`에 공개 메소드를 더한다).
  - `TestServerRegistry.check`는 `browser_`로 시작하는 Tool만 보므로 이 Tool에는 걸리지 않는다. 그래서 위 검사를 Tool 안에서 반드시 한다. Agent 정의의 `toolPrerequisites`에도 `startTestServer: [..., browserRunSteps]`를 더한다.
  - `dstone.ai.tool.secret.allowed-tools`: 엔진이 안에서 부르는 `browser_run_code_unsafe`에서 자리표시자가 실제 값으로 바뀌는지 확인한다(`ReplayChecksTool`과 같음). 바깥 Tool 입력에 자리표시자가 있다는 이유로 `ToolCallGate`가 실행을 막으면, 목록에 `browserRunSteps`를 더하고 결과에서 비밀값이 가려지는지 시험한다.
- **기록:** 성공한 단계마다 `TestServerRegistry.recordBrowser(home, "browserRunSteps", <서버 주소를 {{testServer}}로 바꾼 코드>, null, stepRef)`를 부르고, 대화 상자 응답은 `recordDialog`로 남긴다. 그래야 다음 줄·다음 바퀴가 이 조작도 기록으로 받는다. 비밀값 처리는 관찰자의 규칙과 같게 한다(자리표시자가 남아 있지 않으면 `replayable:false`).
- **Tool 설명(description)에 쓸 것:** "이번 호출의 할 일 안의 조작만 한 번에 실행한다. 여러 할 일을 한 번에 하지 않는다. 화면이 바뀐 뒤에야 보이는 요소는 다음 호출로 넘긴다. 결과의 단계별 value·dialogs·url과 마지막 화면을 보고 판정한다."
- 시험(브라우저 없이, `ToolExecutor`는 가짜로 바꿈):
  - `PlaywrightStepCheck`의 허용·거절 표. 허용 20개 이상, 거절 20개 이상(다른 주소, 백틱, `${` 주입, 두 문장, `evaluate`, `require`, 줄바꿈 등)
  - view가 없거나 화면을 열지 않았을 때 거절하는지
  - 첫 실패에서 멈추는지
  - 기록을 남기는지

#### 4-5. 범용 Tool `recordedSteps` (새 Tool, 읽기만 → `@ReplaySafe(read = {"filePath"})`)
위치는 `tools/build/RecordedStepsTool.java`다. preTools(`visible: false`)로만 쓰고 Agent의 Tool 목록에는 넣지 않는다.

```
recordedSteps(
  projectId: string, revision?: string,
  stepId: string,                     // 기록을 고를 step
  items: [map], idField: string,      // 이번 항목 목록과 id 필드
  current: string,                    // 이번 항목 id
  sameField: string,                  // 같은 화면으로 볼 필드
  compareFields: [string],            // 같은 항목으로 볼 필드들
  results?: [map],                    // 앞 항목들의 결과. 순서는 items와 같음
  doneField?: string,                 // results에서 끝까지 했는지 볼 필드
  filePath?: string,                  // 지난 바퀴 기록 파일
  maxSimilar?: int                    // 기본 2
) -> {
  sameItem: { found, identical, steps },
  similar: [ { id, fields: {compareFields 값}, steps: [ {kind, code? | sql? | accept?, promptText?} ] } ],
  message
}
```
- `sameItem`: `filePath`의 `kind:"item"` 기록에서 `(stepId, current)`를 찾아 `compareFields`를 이번 항목과 글자 그대로 비교한다. 지난 기록의 브라우저·조회·쓰기 단계가 하나 이상 있어야 `found`다.
- `similar`: 이번 바퀴 기록(`TestServerService.records(key, revision)`)에서 다음 조건을 모두 만족하는 항목의 기록이다.
  - step이 `stepId`다.
  - item이 `items` 가운데 이번 항목보다 **앞**이다.
  - `sameField` 값이 이번 항목과 같다.
  - `results[i][doneField]`가 false가 아니다(false면 뺀다).
  - 가까운 앞 항목부터 `maxSimilar`개를 고르고, 단계는 기록 순서대로 쓴다.
  - 쓰기(`write`)는 넣지 않는다. 앞 항목이 만든 데이터를 다시 만들면 안 되기 때문이다. 조회(`read`) SQL은 넣는다.
  - 글자 수 상한은 `dstone.ai.tool.test-server.recipe-max-chars`(기본 6000)이다.
- 항목·필드의 뜻을 모른다. 모두 인자로 받는다.
- 시험: 지어낸 기록·항목으로 같은 화면 고르기, 앞 항목만 고르기, done=false 빼기, 쓰기 빼기, 지난 파일과 글자 비교, 상한.

#### 4-6. 줄 실행 Agent, Skill, Workflow (Agent 선택이 바뀌는 변경)
**`sm-scenario-line-agent`** (version 올림, 머리 주석에 이유와 측정 근거)
- 입력 더하기: `replay_file?: string`(지난 바퀴 기록 파일), `rows?: any`(순서표 줄 전체), `record_step?: string`(이 줄들을 도는 step id. Agent는 특정 step id를 몰라야 하므로 Workflow가 넘긴다).
- `execution.preTools`:
  1. `startTestServer`(5.2)
  2. `recordedSteps`(`visible: false`): projectId `${input.project_id}`, revision `${input.revision:}`, stepId `${input.record_step:}`, items `${input.rows:}`, idField `line`, current `${input.line_no}`, sameField `screen`, compareFields `[screen, kind, task, expect]`, results `${input.earlier:}`, doneField `done`, filePath `${input.replay_file:}`.
     - 필드 이름(`line`, `screen` …)은 이 Agent의 입력 정의가 이미 쓰는 이름이라 새 결합이 아니다. `record_step`이나 `rows`가 비면 `recordedSteps`는 빈 결과를 돌려준다.
- `tools.allowed`에 `browserRunSteps`, `replayChecks`를 더한다. `toolPrerequisites`의 `startTestServer` 목록에도 더한다.
- 본문의 `[시작]`을 바꾸고 `[앞에서 한 조작 쓰기]` 절을 새로 둔다. 기존 `[하는 법]`과 부딪치는 문장은 고쳐 쓴다(덧대지 않는다).
  - `sameItem.identical`이 true이면 첫 Tool로 `replayChecks(filePath ${input.replay_file}, item ${input.line_no}, stepId ${input.record_step}, projectId, revision)`를 부른다. 결과의 조회 결과와 마지막 화면으로 확인할 것을 판정한다. 재생이 중간에 멈췄거나 판정하기에 모자라면 멈춘 지점부터 평소대로 한다. 멈춘 지점 앞의 조작은 이미 실행됐으므로 다시 하지 않는다.
  - 아니고 `similar`가 있으면, 그 단계들에서 **이번 줄의 할 일에 적힌 값으로 바꿀 곳만 바꿔** `browserRunSteps`로 한 번에 실행한다.
    - 할 일에 있는데 기록에 대응하는 단계가 없는 값이 있으면, 그 부분은 화면을 보고 따로 한다.
    - 기록에 있는데 이번 줄 할 일에 없는 조작은 넣지 않는다.
    - 화면이 바뀐 뒤에 보이는 요소(결과 행 등)는 결과의 마지막 화면을 보고 다음 호출로 한다.
  - `browserRunSteps` 결과에서 단계별 `value`가 할 일의 값과 같은지 확인하고, observed에 `넣은 값: 칸=값, …`을 적는다. 다르면 고쳐 넣고, 못 고치면 done=false다.
  - 둘 다 없거나 실패하면 지금처럼 화면을 보며 한다.
  - 판정 규칙(실제로 본 것으로만, 코드로 짐작 금지, 앞 줄이 저장한 일 반복 금지)은 그대로다.
- `browser-testing` Skill에 `browserRunSteps` 쓰는 법을 한 절로 둔다: 받는 코드 모양, 이번 할 일 안만, 대화 상자 `dialog` 주기, 결과 읽는 법. Skill 문장은 줄 실행에 묶이지 않게 범용으로 쓴다. 이 Skill을 preload하는 다른 Agent(`sm-verifier-agent`, `sm-auto-fix-agent`)에게도 Tool을 줄지는 작업 7에서 정한다.

**sm-workflow** (version 올림)
- step154: `idField: line`, `with`에 `replay_file: ${input}/${state.now}/test-writes.json`, `rows: ${state.scenarioRows}`, `record_step: step154`.
- step178: 4-3대로.
- 새 step은 없다.

#### 4-7. 측정과 채택 조건
- **기준 입력:** 1613b608의 24줄 순서표와 그 개발 결과. 8181 사본에서 테스트 서버 기동 확인(step29) 직전으로 되감아(또는 step 재현테스트로) step154를 돌린다. 되감으면 작업 폴더의 `test-writes.json`도 되돌아가므로, 재생을 잴 때는 앞 회차가 만든 파일을 따로 보관해 두었다가 다음 회차 전에 넣는다.
- **기준선(변경 전 정의) 1회:** 줄마다 done/matched, 왕복 수, 시간을 남긴다. 4-1의 3에서 1613b608 기록이 충분하면 그것을 기준선으로 쓰고 이 회차는 생략한다.
- **회차:**
  - 회차 A·B(첫 바퀴, 기록 없음): 앞 줄 기록 재사용 효과
  - 회차 C(A의 기록 파일을 넣고 다시): 같은 줄 재생 효과
  - 회차 D(품질 시험): 개발 결과 파일 하나를 일부러 바꿔(확인할 것 하나가 어긋나도록) C와 같은 조건으로 돌린다. 어떻게 바꿀지는 Sonnet이 정해 진행 기록에 적고, 측정 뒤 되돌린다.
- **채택 조건 (모두 만족해야 채택. 하나라도 못 미치면 정의를 이전 version으로 되돌리고 보고):**
  1. A·B·C에서 줄마다 done/matched가 기준선과 같다. 다르면 그 줄의 observed를 기준선과 나란히 놓고 원인을 설명한다.
  2. D에서 바꾼 곳의 줄이 matched=false로 잡힌다.
  3. 같은 화면이지만 칸·값이 다른 줄(1613b608에서는 구분이 다른 해지 신청 줄)에서 observed의 `넣은 값`이 할 일과 맞다.
  4. 기준선 observed에 줄 밖의 관찰(확인할 것과 무관한 이상)이 몇 건 있었는지 세고, A·B에서 줄었으면 보고한다(채택 여부는 사용자와 정함).
- **잴 것:** 줄마다 왕복 수, 기록을 쓴 줄 수(similar/replay), 기록이 어긋나 평소대로 돌아간 줄 수, 구간 시간(작업 1 보고), `dbListTables`/`dbDescribeTable` 호출 수(작업 3 효과).

### 5.5 작업 5: 서로 기대지 않는 step을 동시에 (`background`/`waitFor`)

**목표:** 요청하지 않은 동작 변화 확인(step127, 346초)을 테스트 서버 기동·순서표 실행·행동별 검증과 함께 돌린다. 바퀴마다 약 6분.

**정의 키**
- AGENT·TOOL step에 `background: true`: 엔진이 별도 스레드에서 시작하고 바로 `next`로 간다. `onFailure`와 `routes`는 둘 수 없다(레지스트리 검증). 실패는 `saveError`로 남긴다.
- 아무 step에 `waitFor: [stepId, …]`: 그 step을 시작하기 전에 해당 background step이 끝나기를 기다린다.

**엔진 동작** (`WorkFlowExecutor.run(…)`의 주 루프, 186행 부근)
- 실행마다 "돌고 있는 background step" 표(`stepId → Future`)를 둔다. 실행 객체가 아니라 실행기 안의 실행별 맵이다.
- background step 시작은 forEach와 같은 `WorkFlowThreadPools` 풀을 쓴다. 같은 실행에서 같은 background step이 아직 돌고 있으면, 그것이 끝난 뒤 새로 시작한다.
- 끝나면 자기 `save`/`saveError` 이름만 context에 쓴다. 지금 forEach 결과 저장이 어떻게 동기화되는지 먼저 보고 같은 방식(같은 잠금)으로 한다.
- 이력·스냅숏·metric·`ExecContext`(LLM 로그 폴더)·StepRef가 background 스레드에서도 주 스레드와 같게 남는지 확인한다. 12-17에 forEach 스레드의 LLM 로그가 실행 폴더 밖에 남은 문제가 있었고, 1613b608 줄 실행에서도 같은 일이 있었다(1.3절). 이번에 forEach와 background 둘 다 고친다.
- `waitFor`가 있는 step: 표에서 그 step의 Future를 기다린다. 이번 바퀴에 시작하지 않았으면 기다리지 않는다.
- APPROVAL·END·FAIL에 닿거나 일시정지될 때: 돌고 있는 background step을 모두 기다린 뒤 상태를 저장한다. 취소면 기다리지 않고 취소 신호를 전한다(forEach 취소와 같은 길).
- 엔진 재기동·되감기·재개: 끝나지 않은 background step은 실행하지 않은 것으로 본다. 되감기의 `savedNames` 계산에 background step도 넣는다.

**레지스트리 검증**
- background step이 저장하는 이름은, `waitFor`로 그 step을 기다리는 step과 그보다 뒤의 step만 읽을 수 있다. "뒤"는 정의의 `next` 그래프로 판단한다. 판단하기 어려운 경우(루프)는 경고가 아니라 부팅 실패로 하고, 정의를 단순하게 만든다.
- background step끼리, 또는 본 흐름과 같은 이름을 저장하면 부팅 실패.
- forEach·`fix`·`limit`과 함께 쓰는 것은 처음에는 막는다.

**sm-workflow 적용**
- 먼저 일회용 스크립트(`/app/dstone/temp/`, 커밋하지 않음)로 step마다 읽는 이름(`${state.x}`)과 쓰는 이름(`save…`)을 뽑는다. 1613b608의 실제 실행 순서에서 앞 step이 쓴 것을 뒤 step이 언제 처음 읽는지 표로 만든다.
- step127의 결과(`sideEffect`, `sideEffectError`)를 바로 읽는 곳은 거르기 step128·step129다. 그 결과(`sideEffectScope`·`sideEffectContent`)는 개발완료 승인(step19) 화면만 읽는다. 갈림 step130은 `reviewChanges.route`만 본다.
- 그래서 먼저 step128·129를 동작 검증(나머지)(step174) 뒤로 옮긴다. `next` 연결만 바꾸고 step은 늘리지 않는다. 옮긴 자리에서 `clear`(step126이 `sideEffect`를 비움)·되감기 규칙이 맞는지 확인한다.
- 그다음 step127을 `background: true`로, step174에 `waitFor: [step127]`을 준다. 옮기기 전후의 연결을 진행 기록에 그림으로 남긴다.
- 옮기기가 흐름을 바꾸는 것(다른 갈림에 영향)으로 보이면 멈추고 보고한다.
- 표에서 다른 후보가 나오면 목록만 보고하고 바꾸지 않는다.

**시험(LLM 없음):** sample Workflow `workflows/sample/sample-background-wait.yml`(TOOL step만)과 단위 시험으로 다음을 본다.
- 동시에 도는지(시작 시각)
- `waitFor`가 기다리는지, 승인 앞에서 기다리는지
- 실패가 `saveError`로 남는지
- 루프에서 둘째 바퀴가 첫 바퀴를 기다리는지
- 되감기 뒤 이름이 지워지는지, 재기동 뒤 끝나지 않은 것이 실행 안 함으로 보이는지
- 레지스트리 검증 실패 경우들

sm-workflow는 `SmVerifyLoopTest` 같은 기존 시험 틀로 흐름이 그대로 도는지 본다.

**측정:** 8181 사본에서 설계 승인 뒤로 되감아 1회. 작업 1 보고로 전후 경과를 비교하고, `sideEffect`가 동작 검증(나머지)와 승인 화면에 그대로 들어갔는지 본다.

#### 5.5 설계 메모 (2026-12-23, 구현 전) — 위 초안을 바꿈
초안의 "step128·129를 step174 뒤로 옮기기"는 `step130 changed → step19`(기본 검증) 경로가 step174를 지나지 않아 승인 화면 안내가 빠진다. 대신:
- 정의 키는 step이 아니라 `settings.background: [{steps: [...], waitBefore: [...]}]` 하나. 잇달아 있는 step 묶음(step127·128·129)을 통째로 뒤에서 돌리고 본 흐름은 묶음 밖의 다음 step(step130)으로 간다. 연결선은 바꾸지 않는다.
- 묶음은 state의 **사본**에서 돌고, 결과·이력은 기다리는 시점에 본 스레드가 합친다(공유 context를 다른 스레드가 고치지 않음).
- 기다리는 곳: `waitBefore` step 직전, 같은 묶음을 다시 띄우기 직전, 승인·일시정지·END·FAIL 직전.
- 띄운 묶음은 context의 `background`에 적어 두고, 합치지 못한 채 다시 시작하면 다시 띄운다.
- step 하나씩 실행(테스트, 재현)은 뒤에서 돌리지 않고 평소처럼 차례로.
- 부팅 검증: AGENT·TOOL만, forEach·routes·fix·limit·read 불가, 들어오는 곳은 첫 step만, 나가는 곳은 하나. 묶음이 저장하는 이름을 읽거나 쓰거나 비우는 step에 `waitBefore` 없이 닿을 수 있으면 기동 실패.
- sm-workflow: `waitBefore: [step174, step19]`.

### 5.6 작업 6: 한 라운드에 여러 일을 (코드 읽기·재료 SQL)

1. **여러 범위 읽기:** `FileTool.readFileRanges(ranges: [{fileFullPath, startLine, endLine}])`.
   - 결과는 범위마다 `readFileLines`와 같은 모양에 머리줄(파일·범위)을 붙여 잇는다. 범위 수·전체 글자 수 상한은 `dstone.ai.tool.file.ranges.*`로 두고, 넘으면 앞부분만 주고 안내한다.
   - `RereadGuardCallback`·`ReadHistory`가 범위마다 같은 규칙으로 판단하게 한다.
   - `@ReplaySafe(read = …)`가 목록 인자 안의 경로를 다루는지 먼저 본다. 못 다루면 어노테이션을 넓히는 방법을 보고하고 기다린다.
   - 대상: 코드를 읽는 Agent(`sm-impact-judge-agent`, `sm-scenario-walk-agent`, `sm-scenario-write-agent`, `sm-side-effect-check-agent`, `sm-design-assist-agent`, `sm-verifier-agent`, `document-revise-agent`, `sm-architect-agent`, `sm-analyze-impact-agent`)의 `tools.allowed`.
   - 쓰는 법은 `source-investigation` Skill에 한 문단으로 둔다("읽을 곳을 먼저 모은 뒤 한 번에 읽는다"). 겹치거나 부딪치는 문장은 고쳐 쓴다.
   - 측정: 영향 후보 판정 또는 따라가 보기의 step 재현테스트 2회. 라운드 수와 판정 일치를 본다.
2. **재료 SQL 여러 개:** `dbWrite`에 문장 목록 형태를 더한다. 문장마다 지금의 검사·행 수 상한·감사 기록을 그대로 적용하고, 첫 거절에서 멈추며, 앞 문장은 그대로 둔다. 한 문장 형태는 그대로 둔다. `TestServerRegistry.recordWrite`가 문장마다 남는지 시험한다.
3. **한 라운드의 여러 Tool 동시 실행**은 하지 않는다(Tool 시간 7%, 같은 MCP 서버 호출은 직렬화).

### 5.7 작업 7: 동작 검증 안의 겹침 분석과 기록 재사용 확장 (분석, AI 비용 없음)
- 1613b608과 ee4c1a6e의 행동별 검증 호출마다 Tool 호출을 나눈다: 재료 조사, 재료 만들기, 순서표가 이미 본 것을 다시 봄, 새로 봄, 기록, 재생. LLM 로그와 `test-writes.json`을 쓰고, 일회용 스크립트는 `/app/dstone/temp/`에 둔다.
- 작업 4의 결과를 보고, `sm-verifier-agent`에도 같은 화면 기록(지난 줄 실행이 그 화면을 어떻게 눌렀는지)과 `browserRunSteps`를 줄지 판단 근거를 낸다.
- 겹침이 크면 원인을 실패 분류(입력/Tool/Workflow 구조/Skill/프롬프트)로 나눠 보고한다. 구조 방향은 사용자와 정한 뒤 고친다. 프롬프트에 문장을 더해 막지 않는다.

### 5.8 작업 8: provider·모델·추론 (D1~D3 결정 뒤)
1. D1: `spring.ai.openai.chat.options.extra-body`에 OpenRouter provider 설정(처리량 순, 허용 양자화)을 넣은 판과 지금 판을 비교한다. 저장된 요청 파일 20개 안팎(Agent 섞어서)을 각각 2회 다시 보낸다. 잴 것: 초당 출력 토큰, 첫 토큰까지 시간, 답 모양(Tool 호출/빈 답/맴돎). 양자화 조건을 꼭 함께 둔다.
2. D2: 대상 Agent마다 step 재현테스트 2회로 판정 일치와 시간을 잰다(12-18 gemma-4-31b는 빨랐지만 얕았다). 판단이 기계적인 Agent부터.
3. D3: 같은 방법. 12-22에 `sm-design-assist-agent`는 low가 더 빠르지 않았다. 작업 1의 `REASONING_TOKENS`로 생각이 긴 Agent부터 고른다.
4. 폐쇄망 운영(vLLM 등)에서는 prefix caching이 켜져 있어야 1.1절의 "입력 크기와 무관"이 유지된다. 이 내용을 `12.definition-api-operations.html` 4부에 한 문단으로 적는다.

### 5.9 작업 9: Tool 지연과 사람 대기 (보고만)
- `knowledgeSearch`가 10초 넘게 걸린 호출의 시각과 dstone-knowledge 로그를 맞춰, 임베딩 모델이 메모리에서 내려간 뒤의 첫 호출인지 본다(`rag.EmbeddingGate`, Ollama `keep_alive`). 그렇다면 모델 유지 시간 설정이나 미리 데우기를 제안한다(`knowledge-search-incremental.md` 규칙).
- 사람 대기: (1) 승인 대기 중 결과가 바뀌지 않는 준비를 미리 하기, (2) 다음 Agent step을 미리 돌리기(D5), (3) "사람 차례"가 되면 바로 알림 보내기. 선택지와 비용만 정리한다. SM 화면 계획(`ai-engine-sm-screen-clarity-plan.md`)과 겹치는지 먼저 확인한다.

## 6. 기대 효과 (어림값. 효과는 작업 1 보고로 잰 값만 말한다)

| 작업 | 줄어드는 곳 | 어림 |
|---|---|---|
| 작업 2 | 줄·행동 호출마다 첫 왕복 | 순서표 약 1분, 동작 검증 약 0.5분 |
| 작업 3 | DB 탐색 왕복 | 순서표 약 0.5~1분 |
| 작업 4 | 순서표의 되풀이 줄, 다음 바퀴 | 첫 바퀴 13분 → 약 7분, 다음 바퀴 → 4~5분 |
| 작업 5 | 요청하지 않은 동작 변화 확인이 검증과 겹침 | 약 6분 |
| 작업 6 | 코드 읽는 Agent의 라운드 | 측정 뒤 |
| 작업 8 | 출력 속도 | 측정 전에는 말할 수 없음 |

1613b608의 설계 승인 뒤 35분은 작업 2~5를 모두 적용하면 약 20분으로 줄어든다(어림).

## 진행 기록

- 2026-12-23 오전 계획 작성(Opus). 코드는 바꾸지 않음.
- 2026-12-23 오후 보완(Opus): `reasoning_tokens` 기록을 더함. 긴 출력이 생각인지 답인지 갈라야 처방을 고를 수 있다.
- 2026-12-23 오후(Opus): 사용자가 순서표 한 줄씩 실행 구간을 가장 큰 병목으로 보고 먼저 고치기를 원함. 1613b608 로그로 측정함.
  - 두 바퀴 모두 13분이었고, 두 번째 줄이 글자까지 같았음
  - 왕복 272번 가운데 서버 확인 23번, DB 탐색 87번, 화면 조작 117번
  - 23줄이 7가지 모양이고, 되풀이 16줄이 왕복 178번을 썼음
- 2026-12-23 오후(Opus): 사용자 요청으로 전체 계획을 다시 짜고 상세 설계를 씀(이 판).
  - 기존 `replayChecks`·`TestServerRegistry` 기록 위에 순서표 재사용을 설계함(작업 2~4). 오전 안의 브라우저 묶기와 둘째 바퀴 재생은 작업 4에 합침.
  - step127 결과는 거르기 step128·129와 승인 화면만 읽는다는 것을 확인함
  - 순서표 줄에는 item id가 없음을 확인함
  - 구현은 Sonnet이 작업 1부터 한다.
- 2026-12-23 저녁(Sonnet): **작업 1 완료**(커밋 전). 전체 시험 660건 실패 0(60건은 실제 DB·LLM이 필요해 건너뜀).
  - 만든 것: metric 새 칸 5개(`MAX_ROUND_MS`, `SINGLE_TOOL_ROUNDS`, `REASONING_TOKENS`, `DISCARDED_ROUNDS`, `DISCARDED_MS`), `RunawayRetryAdvisor` 버림 기록, `runtime.metrics.ExecutionTiming`, `GET …/executions/{id}/timing`, 실행 화면 '걸린 시간' 옆 한 줄.
  - 설계와 다른 점: (1) `ELAPSED_MS`는 이미 LLM 라운드 시간 합이라 `LLM_MS` 칸을 만들지 않음(`llmMs` = `ELAPSED_MS` 합). (2) Tool 시간은 metric에 없어 `toolMs`를 빼고 `otherIdleMs`(전체-기계-대기)를 넣음. (3) `machineMs`는 동시 forEach에서 `llmMs`보다 작을 수 있음.
  - 새 칸은 임시 테이블에서 CREATE·ALTER(두 번)·upsert·select를 확인함. **기존 DB에는 ALTER를 아직 넣지 않았다.** 넣지 않고 새 jar를 띄우면 지표 저장이 실패(경고만)한다.
    ```sql
    ALTER TABLE AI_WORKFLOW_EXECUTION_METRIC
        ADD COLUMN IF NOT EXISTS MAX_ROUND_MS       BIGINT NOT NULL DEFAULT 0,
        ADD COLUMN IF NOT EXISTS SINGLE_TOOL_ROUNDS INT    NOT NULL DEFAULT 0,
        ADD COLUMN IF NOT EXISTS REASONING_TOKENS   BIGINT NOT NULL DEFAULT 0,
        ADD COLUMN IF NOT EXISTS DISCARDED_ROUNDS   INT    NOT NULL DEFAULT 0,
        ADD COLUMN IF NOT EXISTS DISCARDED_MS       BIGINT NOT NULL DEFAULT 0;
    ```
  - 화면 한 줄은 브라우저로 확인하지 않음(JS 문법 검사만).
  - 기준선(ALTER 전이라 API 대신 DB를 읽어 같은 `ExecutionTiming`으로 계산):

    | 실행 | 전체 | 기계 | 사람 대기 | 그 밖 | LLM 합 | 라운드 | 가장 오래 걸린 step |
    |---|---|---|---|---|---|---|---|
    | 1613b608 | 22.4시간 | 2.4시간 | 20.0시간 | 44초 | 2.6시간 | 1,479 | step35 47.6분(33회), step154 33.3분(56회), step171 18.8분 |
    | ee4c1a6e | 13.4시간 | 2.0시간 | 1.1분 | 11.4시간(되감기 사이) | 2.2시간 | 1,282 | step35 35.3분(17회), step154 33.8분(31회), step149 17.5분 |
    | edc15615 | 40.6분 | 37.7분 | 28초 | 2.5분 | 47.1분 | 439 | step171 10.3분, step35 9.8분, step154 9.2분 |

    과거 실행에는 버린 라운드·생각 토큰 값이 없다. 1.2절의 '하루 21.7시간 중 1.7시간'은 1613b608이 이어진 뒤 값이 더 늘어난 것이다.
- 2026-12-23 저녁(Sonnet): 사용자 지시로 `dstone_ai` DB에 위 ALTER를 직접 반영함. 실제 DB 저장 시험(`ExecutionMetricStoreDbTest`) 통과. 작업 2 시작.
- 2026-12-23 저녁(Sonnet): **작업 2 완료**(커밋 전). 전체 시험 663건 실패 0(60건 건너뜀).
  - 만든 것: `execution.preTools`(레지스트리 검증, `dstone.ai.agent.pre-tools.max-chars`), `PreToolsTest` 3건. 순서표 줄 Agent(`sm-scenario-line-agent` 1.5.0)와 동작 검증 Agent(`sm-verifier-agent` 4.4.0)에 `startTestServer`를 적용.
  - 자동 수정 Agent(`sm-auto-fix-agent`)는 뺐다. 첫 Tool로 부르지 않고, 파일을 고친 뒤 재현이 필요할 때만 서버를 띄운다.
  - 막음 확인(8181 사본, 임시 Workflow `pretools-check`, 실행 233be712, 순서표 줄 Agent 1회, 왕복 5회): 다른 주소 `browser_navigate` 거절, 테스트 DB가 아닌 별칭 `dbQuery` 거절, `test-` 별칭 조회와 브라우저 조작 실행(선행 조건 풀림), 비밀값 자리표시자로 로그인 성공, `startTestServer` 재호출 없음, 실행 끝에 서버 내림·원복. 모두 설계대로.
  - 미리 부른 `startTestServer`는 5.6초(첫 기동). 순서표 전체 실행으로 잰 속도·품질은 작업 4 측정에 묶는다.
- 2026-12-23 저녁(Sonnet): **작업 3 완료**(커밋 전). 전체 시험 666건 실패 0(60건 건너뜀), `DbSuggestTest` 3건.
  - 실제 MySQL 확인(8181 사본, TOOL step만 있는 임시 Workflow `dbhint-check`, LLM 비용 없음): 없는 테이블에는 비슷한 테이블과 설명, 없는 열(`별칭.열`, FROM 하나)에는 그 테이블의 열이 붙었다.
  - 설계와 다른 점: 테이블 목록을 캐시하지 않는다(실패했을 때만 읽고, 캐시하면 스키마가 바뀐 뒤 낡은 안내를 준다).
  - PostgreSQL·Oracle 오류 글은 지어낸 글로만 시험했다. 드라이버 오류 글이 영어가 아닌 설정(locale)이면 안내가 붙지 않는다.
  - 효과(`dbListTables`·`dbDescribeTable` 호출 수 변화)는 작업 4 측정 때 본다.
- 2026-12-23 저녁(Sonnet): **작업 4-1 조사 완료. 사용자 확인 전에는 4-2부터 구현하지 않는다.** Playwright MCP를 직접 불러 빈 페이지에서 확인했고, Windows 엔진의 기록·로그는 읽기만 했다.
  1. 반환값: 대화 상자가 없으면 결과 맨 위 `### Result` 아래에 JSON으로 실린다.
  2. 대화 상자: **설계대로는 안 된다.** 코드 안에서 `page.on('dialog')`로 받아도 MCP는 대화 상자가 뜨는 순간 반환값 없이 `### Modal state`로 돌아오고, 다음 `browser_run_code_unsafe`는 `does not handle the modal state`로 거절된다. 페이지 안에서 `window.alert`/`confirm`을 잠시 바꿔 두면 문구와 반환값이 모두 돌아온다(확인함, `prompt`는 확인하지 않음).
     - 같은 이유로 `replayChecks`도 대화 상자가 있는 기록은 그 다음 단계에서 멈출 수 있다(로그에서 실제 사례는 못 찾음).
  3. 1613b608의 `test-writes.json`(20261222-1411)은 166건이 모두 동작 검증(step35) 것이다. 순서표(step154) 기록은 저장 때 걸러져 남지 않는다. 4-3이 필요하다.
  4. 순서표 줄의 Tool 호출(Windows 실행 로그, 2026-12-23분) 520건: 브라우저 click 167, navigate 51, type 27, fill_form 26, select 9 / `dbQuery` 115, `dbDescribeTable` 23, `dbListTables` 18 / `startTestServer` 47(작업 2로 없어짐). 결과에 실린 코드의 동작은 click 165, fill 75, goto 51, selectOption 26, press 3이고, 허용 모양 밖은 `browser_wait_for`의 `setTimeout` 한 모양뿐이었다(앞부분이 잘린 문장 4건은 분류하지 못함). 대화 상자 처리 호출 8건.
  - 설계 변경안(4-4): 대화 상자는 `page.on` 대신 단계마다 페이지(프레임 포함)의 `window.alert`/`confirm`/`prompt`를 바꿔 받고 되돌린다. 그 단계 안에서 주소가 바뀐 뒤 뜨는 대화 상자는 받지 못하므로 그 단계를 실패로 하고 Agent가 `browser_handle_dialog`로 잇게 한다.
  - 측정(4-7) 입력 변경안: 1613b608은 작업 폴더가 Windows 경로라 WSL에서 돌리기 어렵다. WSL의 testVueApp I1 실행(edc15615, `/app/testRuns/testVueApp/I1/20261221-2034`)의 순서표를 기준 입력으로 쓰고, 기준선 1회를 새로 돌린다.
- 2026-12-23 밤: 사용자 승인으로 4-2~4-7 진행. 대화 상자는 변경안대로. **측정 입력은 REQ-20261222-001(1613b608)의 순서표를 쓴다**(위 '측정 입력 변경안'은 취소). 작업 폴더를 `temp/speed4/req`로 복사(원본은 그대로), 리비전 b9072fc95e83과 testVue DB가 Windows 실행과 같다.
- 2026-12-23 밤: 작업 4 구현(4-2~4-6) 뒤 측정 1회씩(기준, 새 정의). 채택 조건 미달과 시간 증가로 **정의를 되돌림**(코드는 남김). 상세는 `ai-engine-tuning.md`. 사용자 판단 대기.
- 2026-12-23 밤: 작업 5 구현(`settings.background`, sm-workflow 4.20.0의 step127~129). 테스트 682개 통과, 작은 LLM 실행 1회(임시 Workflow, 4f17c39b)로 동시 실행·이력·LLM 기록 위치 확인. **sm-workflow 실제 1바퀴는 비용 확인 대기.**
- 2026-12-23 밤: 작업 5 실제 1바퀴(edc15615 step126부터, 4.20.0): 9분 34초, 입력 183만 토큰, 동작 변화 확인 55초가 순서표와 겹쳐 돎. 결과가 동작 검증(나머지)·승인 앞에서 합쳐짐. 오류 없음.
- 2026-12-23 밤: 커밋·푸시(65a052fe). 작업 7·9 분석 완료(`ai-engine-tuning.md`). 작업 6은 권하지 않음.
