# 동작 검증 재설계 실행 계획 (2026-12-20, 설계 Opus · 실행 Sonnet)

왜 하는지와 측정값은 `ai-engine-verify-redesign.md`에 있다. 먼저 읽는다. 이 문서는 무엇을 어디에 어떻게 고칠지만 적는다.
설계를 바꿔야 할 일이 생기면 고치지 말고 멈춰서 보고한다. 진행은 맨 아래 "진행 기록"에 한 줄씩 남긴다.

## 목표와 범위

- **목표는 솔루션(dstone-ai-engine, sm-workflow)의 완성도다.** testVueApp과 REQ-20261218-001은 시험 재료일 뿐이다. 대상 앱의 코드·문서·DB를 고치지 않는다.
- 엔진, Tool, 범용 Agent에 testVueApp의 이름(계약, 산출, 송금 등)을 넣지 않는다. 테스트 코드에도 지어낸 값을 쓴다.
- 새 step이나 Agent는 더하지 않는다.

## 지킬 규칙

- Java: 람다·메소드 참조·Lombok 금지, `@Autowired`, Javadoc 설명은 `<pre>`로 감싼다.
- 사용자에게는 한글로, step은 name으로, Agent는 역할 이름과 id로, 실행은 요청 ID와 종류로 말한다.
- 8081(Windows)과 4081은 건드리지 않는다. 시험 엔진은 8181에 사본으로 띄우고 PID로 끈다. `target/*.jar`를 실행 중인 채 다시 빌드하지 않는다. 메모리를 많이 쓰는 일은 하나씩 한다.
- 정의를 고쳤으면 그 파일의 `version`과 머리 주석을 올린다.
- **정의를 고친 뒤 실행 결과를 말할 때는 먼저 그 실행의 `DEFINITION_SET_ID`가 고친 정의의 묶음인지 확인하고, 그 id를 결과와 함께 적는다.**
- 커밋·푸시는 사용자가 말할 때만 한다.
- 시험 재료는 `/app/dstone/temp/verify-redesign-20261220/`에 있다(git 제외).
  - `lines-20261220.json`: 그날 38줄의 실행 기록(`saveEach` 모양)
  - `write-req.json`: 시나리오 쓰기 Agent의 실제 입력. 소스 경로는 WSL 것으로 바꿔 두었다

## 작업 1. 정의 묶음 (AI 비용 없음)

루트는 `dstone-ai-engine/src/main/java/net/dstone/ai/`.

1. `api/dto/WorkFlowRewindRequest`: `Boolean latestDefinition`을 더한다(없으면 false).
2. `api/service/WorkFlowExecutionService`
   - `rewindPoint`와 `rewind`에 `boolean latestDefinition`을 받는 형태를 더한다. 기존 형태는 false로 넘긴다.
   - true면 `definitionSets.current()`의 Workflow로 계산한다. `fromStep`이 없거나 step 종류가 다르면 되돌릴 수 없다고 답한다.
   - 지울 state 이름(`savedNames`)은 옛 정의와 새 정의 양쪽에서 모은다. 새 정의에서 없어진 step이 저장한 값도 지우기 위해서다.
   - 새 정의의 `state:`에 있는데 옛 정의에는 없고 지금 state에도 없는 이름은 경고로 알린다(막지 않는다).
   - `markQueued`가 성공한 뒤 `rewound.withDefinitionSet(현재 id)`로 저장하고, 컨텍스트의 `definition.version`도 바꾼다. `enqueue`에는 새 Workflow를 넘긴다.
   - 저장에 실패하면 지금처럼 FAILED로 남기되 묶음 id는 옛것이어야 한다.
3. `sqlmap/workflow/WorkFlowExecutionDao.xml`: `updateExecution`은 `DEFINITION_SET_ID`를 쓰지 않는다. 묶음만 바꾸는 UPDATE를 따로 더하고 되돌리기에서만 부른다. 상태 저장과 한 트랜잭션으로 묶는다.
4. `api/controller/WorkFlowExecutionController`: GET·POST `/rewind`가 값을 받는다. `latestDefinition=true`는 관리자나 화면 사용자가 없는 API 호출만 허용한다.
5. 사실과 다른 글 고치기: `resumePoint()`·`rewind()`의 주석과 "지금 정의로 이어 갑니다/다시 돕니다" 경고. 비교 대상은 `definitionSets.current()`의 버전이다.
   문구: "이 실행은 시작할 때의 정의(4.3.0)로 돕니다. 지금 정의는 4.6.0입니다."
6. `api/dto/WorkFlowExecutionDetail`: `definitionSetId`, `definitionVersion`, `currentDefinitionVersion`, `definitionLatest`를 더한다. `definitionLatest`는 버전이 아니라 묶음 id로 비교한다(버전을 안 올리고 Agent만 고쳐도 묶음은 달라진다).
7. 화면: `static/ai/admin/workflow/workflow.html`과 `assets/js/workflow-admin.js`
   - 실행 정보의 기존 줄에 정의 버전을 붙인다. 줄을 늘리지 않는다.
   - 다시 실행 패널에 체크 "지금 정의로 다시 시작"을 둔다. 묶음이 같으면 숨긴다. 바꾸면 미리보기를 다시 부른다. 기본은 꺼짐.
   - SM 화면(`sm-run.js`)에는 넣지 않는다. 정의를 고르는 일은 운영자의 일이다.
8. 테스트: `WorkFlowRewindTest`에 더한다. (a) 기본 되돌리기는 묶음 id가 그대로 (b) 고르면 묶음 id와 버전이 바뀌고 새 정의의 step이 돈다 (c) 새 정의에 없는 step이면 거절하고 실행은 그대로 (d) 재개는 옛 묶음 그대로.

## 작업 2. 판정과 건너뛰기 (AI 비용 없음)

1. `tools/data/DataLogic.judgeLines`와 `DataTool.judgeLines`: 선택 인자 `prepareField`, `prepareValue`를 더한다.
   - 준비 줄이 어긋나면(`done`은 true, `matched`는 false) 못 한 줄로 세고 이유를 `blockedReason`에 넣는다. 확인 줄이 어긋날 때만 FAIL이다.
   - 인자가 없거나 줄에 그 칸이 없으면 지금과 똑같다.
   - 확인 줄이 하나도 없는 행동은 PASS가 될 수 없다. BLOCKED로 두고 이유를 적는다.
   - 판정마다 `expected`를 더한다: 확인 줄의 `item.expect`를 줄 번호와 함께 이은 글.
2. 엔진 `forEach` + `sequential: true`에 선택 블록 하나를 더한다.
   ```yaml
   dependsOn:
     field: needs              # 항목 안의 칸. 앞 항목의 순번(1부터, 쉼표로). 없음·빈칸이면 기대는 것이 없다
     require: [done, matched]  # 그 앞 항목의 결과에서 모두 true여야 하는 칸
   ```
   - 자리: `AgentStepDefinition`·`ToolStepDefinition`·`SupervisorStepDefinition`, `StepDefinition`의 읽는 메소드, `WorkFlowRegistry` 검증(`sequential: true`일 때만, 두 칸 모두 필수), `WorkFlowExecutor.runForEach`, 디자이너 `workflow-designer.js`의 키 목록과 설명.
     `ToolStepDefinition`의 고치기용 변환과 `WorkFlowDefinition`의 생성자 호출도 같이 맞춘다.
   - 건너뛴 항목의 결과는 `require`의 칸을 모두 false로 둔 맵이다. 기록에는 `success: true`, `skipped: true`, `error: "앞 3번째 항목이 어긋나 실행하지 않았습니다."`를 둔다. 뒤 항목은 계속 본다. LLM도 실행 이력도 없다.
   - 이유에는 **처음 어긋난 항목의 번호**만 적는다. 앞 이유를 이어 붙이지 않는다(그날 기록은 줄마다 같은 글이 겹겹이 쌓였다).
   - 순번 칸을 숫자로 읽지 못하면 그 항목은 건너뛰지 않고 실행한다.
3. `tools/file/DocumentTool.readMarkdownTable`: 선택 인자 `optionalColumns`(키 목록)를 더한다. 그 칸이 표에 없으면 실패하지 않고 빈 글자로 둔다. '구분' 칸이 없는 옛 문서가 실행되지 않고 조용히 건너뛰어지는 일을 막는다.
4. 테스트: `DataTool`/`TableToolTest` 옆의 기존 테스트 클래스, `SampleForeachSequentialTest`, `SmScenarioDesignTest`.
5. 그날 기록으로 확인: `lines-20261220.json`에 구분을 붙여 `judgeLines`에 넣는다(일회용 코드, 커밋하지 않음). 준비는 13·14·15·17·18·20·21·22·27·28·33번 줄, 나머지는 확인.
   기대: FAIL 0건. 건너뛸 줄은 15·16·18·19·22·23·29·30·32·34·35번의 11줄.

**작업 1·2가 끝나면** 전체 테스트를 한 번 돌리고(`mvn test -DskipTests=false`) 결과를 보고한다. 여기서 멈추고, 작업 3의 AI 비용을 써도 되는지 사용자에게 묻는다.

## 작업 3. 시나리오 쓰기 (AI 비용 조금)

1. `sm-scenario-write-agent` 1.4.0
   - 1.2.0의 지시와 DB Tool을 되살린다(`git show 46e85a39`, `git show d6a12cd6`). 되돌린 이유였던 '빈 표'는 1.0.0이 낸 것이다.
   - 출력 `rows`에 `kind(enum, …): [준비, 확인]`을 더한다. 재료를 만들거나 있는지 보는 줄은 준비, 행동의 기대 결과를 보는 줄은 확인. 행동마다 확인 줄이 하나 이상이다.
   - [쓰는 법]의 줄 단위: 화면을 여는 데서 시작해, 화면을 새로 열어도 남는 결과(저장된 행, 알림, 조회 결과)를 본 데서 끝난다. 열기·입력·저장을 나누지 않는다.
   - [데이터 정하기]: 명세 예시의 이름·날짜·금액은 규칙을 설명하는 가상 값이다. 관계만 가져오고 값은 DB에서 고른다. 날짜는 고른 데이터의 기간에 맞춘다. 상태를 바꾸는 예시끼리 같은 키를 나눠 쓰지 않는다.
   - `expect`에는 명세의 기대 결과를 바꾸지 않고 쓰고, 어디서 보는지를 덧붙인다.
   - 문장을 덧대기만 하지 말고 겹치거나 부딪치는 옛 문장은 지운다. 특히 "한 줄은 조작 한 가지"와 "값을 지어내지 않고 고르는 조건으로 적는다".
   - DB 조회는 `dbQuery`의 `maxRows`를 5 이하로 하고 조건 없는 전체 조회·COUNT·GROUP BY를 금한다.
2. `sm-workflow` 4.7.0
   - `step150`: 꼭 있어야 하는 칸에 `kind`. `step151`: 표에 '구분' 칸, 표 앞에 '시험 데이터' 표(1.1.0 때의 모양을 `git show 46e85a39`에서 가져온다). `step159`로 이어지는 순서는 그대로.
   - `step13`(설계 승인)의 `notes`에 `dataWarning`을 보인다.
   - `step152`: 구분 칸을 `optionalColumns`로 읽는다. `step153`에는 `kind`를 요구하지 않는다(옛 문서).
   - `step154`: `dependsOn`. `step155`: `prepareField: item.kind`, `prepareValue: 준비`.
   - `sm-workflow.layout.json`의 서식을 통째로 바꾸지 않는다.
3. `sm-scenario-run` 1.1.0: 같은 칸과 `dependsOn`을 맞춘다.
4. 시험: `temp/ai-scenario-20261218b/definitions/workflows/sample/exp-write-scenario.yml`을 지금 정의의 사본에 얹어 8181 엔진에서 `write-req.json`으로 **3번**. 띄우는 법은 `temp/ai-experiment-20261218/runall.sh`.

**통과 기준(3번 모두)**
- 빈 표 0회, `checkSequenceRows` 통과.
- DB 조회를 한 번 이상 했고, 고른 키를 사람이 SQL로 다시 확인했을 때 적은 조건을 만족한다.
- 여는 조작이나 입력만 있는 줄 0개. 상태를 바꾸는 예시가 같은 키를 나눠 쓴 곳 0개. 2024년 예시 날짜를 그대로 쓴 곳 0개.

**멈출 조건:** 3번 가운데 1번이라도 빈 표가 나오거나 2번 이상 기준을 못 채우면, 프롬프트에 문장을 더하지 말고 실패를 분류해(엔진/입력/Tool/구조/Skill/모델/프롬프트) 보고한다. 이때 DB Tool만 뺀 판과 줄 단위만 바꾼 판을 1번씩 돌려 어느 쪽 탓인지 함께 낸다.

## 작업 4. 줄 실행과 검증 (AI 비용 중간, 작업 3 통과 뒤)

1. `sm-scenario-line-agent` 1.2.0
   - "이번 줄의 할 일을 하려고 앞 줄의 일을 다시 하거나 순서를 바꾸지 않는다"를 이렇게 바꾼다: 앞 줄이 **저장한** 일(등록, 확정, 승인)은 다시 하지 않는다. 저장되지 않은 화면 입력이 사라졌으면 이 줄에서 다시 넣는다.
   - 앞 줄이 어긋나면 하지 않는다는 지시는 엔진이 대신하므로 지운다.
2. `sm-verifier-agent` 3.7.0
   - `scenarios`에 `expected`(명세의 기대 결과 원문)를 더한다. 본 것이 원문과 다르면 PASS를 내지 않는다. 설계서가 원문과 다른 결과를 적었으면 원문을 따르고 그 차이를 `evidence`에 적는다.
   - `observed`가 '코드만'이면 PASS가 아니라는 지금 규칙은 그대로 둔다.
3. 검증 결과를 보여 주는 화면과 문서(개발완료 승인)에 `expected`를 `evidence` 옆에 보인다. 어디서 그리는지 먼저 찾고, 이미 일반 표로 모든 칸을 그리면 고치지 않는다.
4. 시험: 8181 엔진에서 작업 3이 쓴 시나리오로 `sm-scenario-run` **2번**. `dev-resources`는 `/mnt/c/Users/jysn007/.dstone-ai-engine/sm-requests/testVueApp/REQ-20261218-001/20261218-1752/`에서 `temp`로 복사해 쓴다(원본은 읽기만).

**통과 기준:** 맴돎(`RUNAWAY`) 0회. 입력이 사라져 못 한 줄 0개. 데이터 탓 FAIL 0건. 실행이 끝난 뒤 개발 DB가 원복됨.

## 작업 5. 새 실행 한 번 (AI 비용 큼, 사용자 승인 뒤)

사용자가 Windows 8081을 새 코드로 재기동한 뒤 새 요청으로 처음부터 돌린다. 시작 직후 묶음 id를 확인한다.
설계 승인부터 개발완료 승인 대기까지의 시간(사람이 기다린 시간 제외)을 46분과 비교하고, step별 시간을 표로 낸다.

## 문서

작업마다 함께 고친다: `docs/05.dstone-ai-engine/14.definition-api-operations.html`(forEach, 되돌리기 API), `Z01.dstone-ai-engine-sm-workflow.html`, `.claude/docs/ai-engine-features.md`(정의 묶음, sequential forEach 절), `ai-engine-history.md`.

## 사용자 결정 (2026-12-20)

- 정지된 계약이 낀 송금승인은 **승인하되, 정지된 계약은 빠진다는 메시지를 보여 준다.** 이것은 시험 앱의 요구사항이지 이 계획의 할 일이 아니다. 작업 5의 요청서에 이 결정을 적어 넣고, 솔루션이 이 문장을 화면 메시지와 확인 줄까지 이어 가는지 보는 데 쓴다.

## 이번에 하지 않는 것

- '막힌 것만 빼고 처리한다'고 정할 때 사용자에게 무엇을 알릴지 명세 단계에서 묻지 않았다. 작업 5에서도 빠지면 그때 의논한다.
- AI 생각 강도 낮추기(사용자가 제외함).

## 진행 기록

- 2026-12-20 계획 작성(Opus). 코드는 바꾸지 않음.
- 2026-12-20 작업 1·2 완료(Sonnet). 전체 테스트 664건 가운데 실패 0, 건너뜀 60. 38줄 기록 확인: 건너뛸 줄 11개가 기대와 같고 FAIL 0건. "처음 어긋난 항목"은 원인이 된 앞 줄 번호(건너뛴 줄을 거치면 그 원인)로 구현. 시험용 `sample-foreach-depends`를 더함. 묶음 바꾸기 UPDATE의 실제 DB 실행과 화면 확인은 아직(작업 4의 8181에서). 커밋 전. 작업 3은 AI 비용 승인 대기.
- 2026-12-20 작업 3 실행(Sonnet, 8181, 묶음 `b5c15d1e3e528ce7`). `exp-write-scenario` 3회(`31df09fa`·`03a0d1cd`·`9d4dc293`) 모두 14~16줄, 번호·앞 줄·빈 칸 문제 0, 2024년 날짜 0, 고른 키는 SQL 재확인에서 조건과 맞음. 남은 흠: 첫 회는 B-05 줄의 구분을 '준비'로 적어 확인 줄이 없음. '정지 전 미지급분'은 개발 DB에 데이터가 없는데 셋째 회만 `dataWarning`으로 알림(앞의 두 회는 202612 산출 줄로 대신해 통과처럼 보일 수 있음).
- 2026-12-20 작업 4 실행. 둘째 회 표로 `sm-scenario-run` 2회(`9b4a8a87`·`c45616a1`), 각 16줄 완주, RUNAWAY 0, 입력 소실 실패 0, 개발 DB 체크섬 동일. 첫 실행의 B-05 한 줄만 '목록이 비어 정렬·상태값을 못 봄'으로 matched=false(둘째 실행은 같은 화면을 matched=true). 데이터 원인 FAIL 0 기준에는 1건 모자람. 어긋난 앞 줄이 없어 건너뛰기는 실제 실행에서 돌지 않음. '지금 정의로 되감기'는 실제 DB에서 묶음이 `97389367d2f5249b`로 바뀌는 것 확인(AI 호출 없음). 화면(브라우저) 확인은 아직. 전체 테스트 664건 실패 0. 커밋 전, 작업 5는 8081 재기동 뒤.
