# claudedocsaiengineim

> 생성일시: 2026-12-12 08:21

## 질문

.claude/docs/ai-engine-improve-progress.md 보고 이어서 진행

---

## 답변

M0-1부터 진행합니다. 먼저 기준 커밋과 작업 트리 상태를 확인합니다.

---

## 답변

출력의 EXIT=0은 `tail`의 종료 코드입니다. 그래서 surefire 보고서로 실제 결과를 확인합니다.

---

## 답변

통과했습니다. 진행 기록을 고치고 이 파일만 커밋합니다.

---

## 답변

M0-1을 마쳤고 커밋했습니다(`50030729`).

- **기준점:** 기준 커밋 `06219f72`에서 `mvn test -DskipTests=false`를 돌렸습니다. 463건이 모두 통과했고 실패·오류는 0건입니다. 건너뛴 43건은 LLM을 부르는 테스트로 보입니다. 이 테스트들은 `-Ddstone.ai.test.llmcall=true`를 줘야 도는데, 건너뜀 사유는 따로 확인하지 않았습니다.
- **빌드 방식:** 8081 엔진이 `target/*.jar`로 떠 있어서 `package`는 하지 않고 `test`만 돌렸습니다.
- **진행 기록:** 진행 기록 파일의 상태를 "다음 할 일: M1-1"로 고쳤습니다.

다음은 M1-1입니다. 테이블 3개, `AI_WORKFLOW_EXECUTION.DEFINITION_SET_ID`, `DefinitionSet`·`DefinitionSets`, 기동 시 BOOT 묶음 저장이 들어갑니다. 설계 문서(`ai-engine-improve.md`)의 해당 장을 읽고 시작하겠습니다.

M1-1의 DDL은 테스트 중 막혀 있어서(CLAUDE.md 규칙) 사람이 DB에 반영해야 합니다. 설계 13장의 결정 대기 두 건은 기본값으로 진행해도 됩니다. 이대로 M1-1을 이어갈까요?

---

## 질문

DDL 직접 반영해. 패스워드는 db2admin!@ 야.

---

## 답변

알겠습니다. DDL은 제가 직접 반영하겠습니다. 비밀번호는 저장소나 메모리에 적지 않고 명령 실행에만 쓰겠습니다. 먼저 설계 문서에서 M1-1 부분을 읽습니다.

---

## 답변

M1-1 범위는 테이블 3개와 컬럼 추가, `DefinitionSet`·`DefinitionSets`, 기동 시 BOOT 묶음 저장입니다. 기존 레지스트리와 스키마 파일 구조를 살펴봅니다.

---

## 답변

스키마 파일의 코멘트 절, 로더, 기존 DAO 패턴을 확인합니다.

---

## 답변

SQL부터 작성하고 DB에 반영합니다. 먼저 어떤 계정에 이 비밀번호가 맞는지 확인합니다.

---

## 답변

`dstone_ai` 계정으로 접속됩니다. 이제 스키마 파일에 정의를 추가합니다. 끝의 코멘트 절 형식을 먼저 봅니다.

---

## 답변

새 DB용 `02` 파일 끝에 붙이고, 기존 DB용 `05` 업그레이드 파일을 같은 내용으로 둡니다. `IF NOT EXISTS`라 어느 쪽을 여러 번 돌려도 안전합니다.

---

## 답변

DDL은 반영됐습니다. 새 테이블 3개와 `DEFINITION_SET_ID` 컬럼이 생겼습니다. 이제 Java 쪽입니다. Skill 정의가 파일 위치를 들고 있는지 확인합니다.

---

## 답변

이제 `runtime.definitionset` 패키지를 만듭니다. 불변 객체 `DefinitionSet`부터 씁니다.

---

## 답변

`DefinitionSets` 본체를 씁니다. 기동 때 BOOT 묶음을 만들고, 캐시와 DB 복원, `build`, `publish`를 맡습니다.

---

## 답변

컴파일됩니다. 이제 단위 테스트를 씁니다. 기존 테스트 기반 클래스를 확인합니다.

---

## 답변

테스트 컨텍스트는 DB를 대역으로 바꿉니다. `TestEngineConfig`가 저장소를 어떻게 대신하는지 봅니다.

---

## 답변

`InMemoryDefinitionSetStore` 대역과 테스트를 씁니다. 먼저 기존 대역의 형태를 봅니다.

---

## 답변

실제 DB에서 SQL이 통과했고 시험 행도 지웠습니다. 전체 테스트를 돌려 기존 동작이 그대로인지 확인합니다.

---

## 답변

473건 통과(기존 463 + 새 10), 실패·오류 0입니다. 진행 기록을 고치고 이 작업의 파일만 골라 커밋합니다.

---

## 답변

M1-1을 마쳤고 커밋했습니다(`5f54c996`). 전체 테스트는 473건이 통과했고 실패·오류는 0건입니다.

**DB 반영**
- 알려주신 비밀번호가 `dstone_ai` 계정에 맞아서, 새 테이블 3개와 `AI_WORKFLOW_EXECUTION.DEFINITION_SET_ID` 컬럼을 개발 DB에 직접 만들었습니다.
- 비밀번호는 파일, 메모리, 커밋 어디에도 적지 않았습니다.
- 스키마는 `05-upgrade-definition-set-postgresql-dstone-ai.sql`(기존 DB용)과 `02` 파일 끝(새 DB용)에 같은 내용으로 두었습니다. `IF NOT EXISTS`라 여러 번 돌려도 됩니다.

**Java**
- `DefinitionSet`: 바뀌지 않는 정의 묶음입니다. 정의를 찾는 규칙은 기존 `WorkFlowRegistry`·`AgentRegistry`와 같은 코드를 씁니다.
- `DefinitionSets`: `current()`, `get(id)`, `build(changes, source, label)`, `publish(set)`를 둡니다. 기동 때 BOOT 묶음을 만들어 DB에 저장하고, DB 저장에 실패하면 경고만 남기고 메모리에 둡니다.
- 캐시에 없는 묶음은 DB의 글자로 다시 만듭니다.
- `DefinitionSetStore`와 `DefinitionSetDao.xml`을 새로 만들었습니다.

**테스트**
- 새 테스트 10건(`DefinitionSetsTest` 9건 + 옵트인 DB 테스트 1건)입니다.
- 같은 내용은 같은 id가 되고 행이 늘지 않습니다.
- 캐시를 비워도 DB 글자로 같은 묶음이 다시 만들어집니다.
- 틀린 정의는 저장 없이 오류가 납니다.
- 실제 PostgreSQL에서 SQL을 확인했고, 시험 행은 지웠습니다. 이 확인은 `dstone.ai.test.realdb=true`를 줘야 도는 옵트인 테스트입니다.

**설계와 다르게 한 점**
- 256KB를 넘는 파일은 "해시만 넣기"가 아니라 묶음에서 아예 뺍니다. 해시만 넣으려면 DB 외래키를 풀어야 했습니다. 지금 정의 폴더에는 해당하는 파일이 없고, 기동할 때 경고가 남습니다.
- BOOT 묶음의 Skill 폴더(`baseDir`)도 `LOGS/.../definition-sets/{id}/`를 가리킵니다. 정의 폴더를 손으로 고쳐도 옛 묶음의 참고 파일이 바뀌지 않게 하려는 것입니다.

아직 아무도 `publish()`를 부르지 않고 실행도 묶음을 쓰지 않습니다. 이 둘은 다음 단계인 M1-2에서 합니다. M1-2는 소비처 10여 곳을 묶음으로 바꾸는 큰 작업이라, 이어서 진행할지 알려주세요. 8081 엔진은 옛 jar 그대로이고, 새 테이블은 그 엔진에 영향이 없습니다.

---

## 질문

이어서 계속 진행해.

---

## 답변

M1-2를 시작합니다. 먼저 소비처를 전부 찾습니다.

---

## 답변

`WorkFlowExecution`에 `definitionSetId` 컴포넌트를 추가하고 저장소·SQL과 연결합니다.

---

## 답변

M1-2 진행 중입니다. `WorkFlowExecution`에 묶음 id 필드를 더했고, 이제 소비처를 하나씩 묶음 기준으로 바꿉니다.

---

## 답변

이제 `AgentExecutor`의 Skill·Sub Agent 조회를 바꿉니다.

---

## 답변

컴파일됩니다. 이제 `DefinitionReloader`가 정의를 등록한 직후에 새 묶음을 만들어 `publish`하도록 연결합니다.

---

## 답변

컴파일됩니다. 이제 설계 4.3의 1~4번 시험을 만들 차례입니다. 쓸 수 있는 시험용 Workflow와 대본 모델 사용법을 확인합니다.

---

## 답변

M1-2의 묶음 고정 시험이 돌지 않았습니다. 컴파일 오류인지 확인합니다.

---

## 답변

인자를 하나 빠뜨렸습니다. `caller`가 빠져서 다른 오버로드로 해석됐습니다.

---

## 답변

컨텍스트 로딩이 실패했습니다. 근본 원인을 찾습니다.

---

## 답변

핀 고정 시험 4건 중 2건(Agent·Sub Agent)이 건너뛰어졌습니다. 건너뛴 이유를 확인합니다.

---

## 답변

`conf/application.yml`에 `llmcall: true`가 있어서 대본형 시험이 건너뛰어집니다. 이 두 건을 대본 모드로 돌립니다. 실제 LLM은 부르지 않습니다.

---

## 답변

4건 모두 통과했습니다. 백그라운드 스레드의 Sub Agent도 실행의 묶음을 씁니다. 전체 테스트를 기본 설정과 대본 모드, 두 가지로 돌립니다.

---

## 답변

M1-2를 마쳤고 커밋했습니다(`a3a76feb`). 승인 대기 중에 정의를 바꿔도 그 실행은 시작할 때의 정의로 끝납니다. 전체 테스트는 477건이 통과했고 실패는 0건입니다.

**바꾼 것**
- `WorkFlowExecution`에 `definitionSetId`를 더했고, DB 열과 SQL도 연결했습니다. 이 값이 비어 있는 옛 실행은 지금 등록된 정의를 그대로 씁니다.
- Workflow를 찾는 곳(`WorkFlowExecutionService`, `WorkFlowDeliverableService`, `SmRunService`)과 Agent를 찾는 곳(AGENT·ROUTER·SUPERVISOR step 실행기)이 실행의 묶음을 씁니다.
- `AgentExecutor`의 Skill과 Sub Agent 조회, `StaticCheckTool`의 Skill 규칙 읽기도 실행의 묶음을 씁니다.
- `DefinitionReloader`가 정의를 등록한 직후 새 묶음을 만들어 현재 묶음으로 바꿉니다.
- 묶음을 지정해 실행하는 `submitAsync(setId, workflowId, …)`를 추가했습니다. 평가나 후보 시험이 쓸 길입니다.

**시험**
- `DefinitionSetPinningTest` 4건을 추가했습니다.
  - 승인을 기다리는 사이 승인 길을 뒤집은 정의를 등록해도, 승인한 실행은 옛 정의대로 DONE이 됩니다.
  - 새로 시작한 실행은 새 정의를 따릅니다.
  - 메모리 캐시를 비워 엔진을 다시 띄운 상황을 흉내 내도, DB의 글자로 옛 묶음을 다시 만들어 같게 돕니다.
  - 지정한 묶음으로 돌린 실행에서 Agent와, 백그라운드 스레드의 Sub Agent가 그 묶음의 프롬프트를 씁니다.
- 시험 중 `AgentRegistry`→`ConfigTool`→`StaticCheckTool`→`DefinitionSets`→`AgentRegistry` 순환이 드러났습니다. 운영에서도 기동이 막혔을 문제라, `StaticCheckTool`의 주입만 `@Lazy`로 끊었습니다.

**설계와 다르게 한 점 (진행 기록에도 적었습니다)**
1. `AgentExecutor`에 묶음 인자를 넘기지 않고, `WorkFlowExecutor.run`이 실행 id에 묶음을 이어 둡니다. 스레드가 아니라 실행 id 기준이라 다른 스레드의 Sub Agent도 같은 묶음을 찾습니다. 인자를 새로 넘기는 것보다 고칠 곳이 훨씬 적습니다.
2. 재현테스트(`ReplayService`)는 일부러 현재 묶음을 씁니다. 정의를 고친 뒤 고쳐졌는지 보는 기능이라, 옛 묶음으로 고정하면 목적이 깨집니다. 후보 묶음으로 재현하는 길은 M5에서 추가합니다.

**알아 둘 것**
- `conf/application.yml`의 `dstone.ai.test.llmcall: true` 때문에 기본 시험은 대본형 테스트 46건을 건너뜁니다. 그 테스트까지 보려면 `-Ddstone.ai.test.llmcall=false`를 줘야 하고, 이 모드에서도 전부 통과했습니다.
- 묶음 파일을 풀어 두는 `LOGS/dstone-ai-engine/definition-sets/` 폴더에는 지우는 정책이 아직 없습니다. M1-R 리뷰 때 정할 사항으로 남겼습니다.
- 8081 엔진은 아직 옛 jar입니다. 새 코드는 M1-3 끝의 sm-workflow 실제 실행 확인 때 다른 포트에 사본으로 띄워 확인합니다.

다음은 M1-3(실행 지표 테이블, `ExecutionMetrics`, 가드 횟수, 실행 관리 화면의 토큰 표시)입니다. 이어서 진행할까요?
