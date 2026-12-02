# localcommandcaveatTh

> 생성일시: 2026-12-02 09:13

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/clear</command-name>
            <command-message>clear</command-message>
            <command-args></command-args>

---

## 질문

<pasted_content id="a467">
dstone-ai-engine 에서 아래건을 진행중이야.
요청번호 : REQ-20261201-010
화면 : 전산관리 > 설계

현재 이 건은 [승인 전 참고 기능 코드 모으기]에서 실패했고 설계승인을 기다리고 있는데
설계자의 경우 [영향도 분석 승인] 과 [설계 승인] 이 두가지에 대한 승인작업을 하는데 현재 어떤 승인인지 딱 봐서는 몰라.
이런 모호성이 없었으면 좋겠어.
그리고 현재는 [영향도 분석 승인]단계인데 바로 앞전 step에서 오류가 났던 상황이거든. 이 부분에 대한 내용을 알아 볼 수 있는 방법이 없어.
</pasted_content id="a467">

---

## 답변

먼저 설계 화면과 두 승인 단계가 어떻게 그려지는지 찾아보겠습니다.

---

## 답변

지금은 승인 화면(`sm-run.js`)이 단계 이름과 직전 오류를 어떻게 보여주는지 읽고 있습니다.

---

## 답변

수정은 끝냈지만 실행해 보지는 못했습니다. 수정한 두 파일은 아래와 같습니다.

**1. 두 승인 구분**
- `conf/definitions/workflows/sm/sm-workflow.yml`의 두 승인 step에 `artifact` 안내 문구를 추가했습니다. 승인 화면 제목 밑에 이 문구가 한 줄로 나옵니다.
  - 영향도 분석 승인: "1차 승인 · 영향도분석서를 확인하고 설계를 시작할지 결정합니다. (다음은 설계 승인)"
  - 설계 승인: "2차 승인 · 설계서와 태스크아이템을 확인하고 개발을 시작할지 결정합니다. (영향도 분석 승인은 끝남)"
- `src/main/resources/static/ai/assets/js/sm-run.js`의 `approvalPanel()`에서 `pending.artifact`를 제목 밑에 보여 주도록 했습니다. 제목 앞의 "18-", "27-" 같은 순번도 떼어 냈습니다.

**2. 직전 step 오류**
- 영향도 분석 승인(step09)에 `notes`를 추가했습니다. 값은 `${state.previewError:}`입니다. 앞 step(승인 전 참고 기능 코드 모으기)이 실패하면 이유가 승인 화면에 경고 박스로 나옵니다. 성공했으면 박스가 나오지 않습니다.
- 안내 문구에 "영향도 분석과는 별개이며, 승인은 그대로 할 수 있습니다"를 넣었습니다. 이 실패는 `optional` 처리라 승인에 영향이 없기 때문입니다.

REQ-20261201-010 건에서 이 오류를 보려면 두 가지가 필요합니다.
- 서버를 새 정의와 JS로 다시 기동합니다. 지금 실행 중인 jar가 있으면 CLAUDE.md 규칙대로 제자리에서 다시 빌드하지 말고 사본을 다른 포트로 띄워 확인하세요.
- 그 실행의 `previewError`에 값이 이미 저장돼 있어야 합니다. 이번에 실패했다면 저장돼 있을 것입니다.

정의 검증이나 화면 확인은 아직 하지 않았습니다. 사본을 띄워 확인할까요?

---

## 질문

응

---

## 답변

사본으로 검증해 보겠습니다. 먼저 실행 중인 인스턴스와 빌드 환경을 확인합니다.

---

## 답변

8081에서 돌고 있는 인스턴스는 없습니다. 정의 검증 테스트부터 돌립니다.

---

## 답변

정의 검증은 통과했습니다. `sm-workflow`가 오류 없이 로드됩니다. JS 문법도 확인합니다.

---

## 답변

정의 검증과 JS 문법 검사는 통과했습니다. 화면에 실제로 어떻게 보이는지는 아직 못 봤습니다.

- **정의 검증**: `DefinitionBootTest`가 통과했습니다. `sm-workflow`가 새 `artifact`와 `notes`를 받아들이고 로드됩니다.
- **JS 문법**: `sm-run.js`는 `node --check`를 통과했습니다.
- **미확인**: 사본을 띄워 REQ-20261201-010 승인 화면을 열어 보지는 않았습니다. 지금 8081에서 돌아가는 인스턴스가 없어서, 직접 확인하려면 서버를 새로 기동해야 합니다. 기동하면 제목 밑의 1차·2차 승인 문구와, 참고 기능 코드 모으기 실패 경고 박스가 보이는지 보세요.

커밋은 하지 않았습니다. 변경은 `sm-workflow.yml`과 `sm-run.js` 두 파일입니다. 커밋할까요?

---

## 질문

응 커밋푸시해줘.

---

## 답변

커밋하고 `main`에 푸시했습니다(`df984642`). 두 파일(`sm-workflow.yml`, `sm-run.js`)만 포함했습니다.

---

## 질문

artifact 는 뭐지?

---

## 답변

`artifact`는 APPROVAL step 정의(`approval.artifact`)에 적는 선택 항목으로, "이 승인이 무엇을 승인하는 것인지"를 나타내는 이름입니다. `ApprovalStepDefinition` 주석에는 "화면에 보여 줄 이름", `PendingApproval` 주석에는 "무엇을 승인하는지 YAML에 적어 둔 이름"으로 설명돼 있습니다. 서버는 이 값을 승인 대기 응답(`pendingApproval.artifact`)에 그대로 실어 보냅니다.

- **원래 쓰임**: 예시 주석에는 `artifact: analysis-document`처럼 문서 종류를 가리키는 짧은 이름으로 나와 있습니다.
- **화면 사용**: 지금까지 `sm-run.js`는 이 값을 어디에도 쓰지 않았습니다. 워크플로우 디자이너(`workflow-designer.js`)의 속성 입력란에만 나옵니다. 그래서 제가 `approvalPanel()`에서 제목 밑에 보여 주도록 연결했습니다.
- **제가 한 일**: 이름 대신 한 줄 안내 문장을 넣었습니다("1차 승인 · 영향도분석서를 확인하고 …"). 필드의 원래 취지(짧은 이름)와는 다르게 쓴 셈입니다.

원래 취지에 맞추려면 `artifact`는 `영향도분석서`, `설계서`처럼 짧은 이름만 두고, 1차·2차 같은 설명은 `hints`나 `notes`로 옮기는 방법이 있습니다. 어느 쪽이 좋을까요?

---

## 질문

approval.approverRole 이 강제하는 제어기능이 있나?

---

## 답변

엔진 자체는 강제하지 않습니다. 강제는 `ExecutionAccessPolicy`를 구현한 SM 모듈(`SmAccessPolicy`)이 합니다.

**엔진 (`WorkFlowExecutionController.decision`, 148~150줄)**
- `approverRole`은 값을 읽어 정책에 넘기기만 합니다. 이 값으로 직접 막지는 않습니다.
- 정책 bean이 없으면 누구든 결정할 수 있습니다.

**SM (`SmAccessPolicy.denyDecide`, 82~100줄)**
- `approverRole`이 `architectRole`이면 요청의 `architectId`와 같은 사용자만 결정할 수 있습니다. 아니면 "이 단계는 설계자(…)가 결정합니다."로 거부합니다.
- `developerRole`이면 `developerId`와 같은 사용자만 결정할 수 있습니다.
- 두 역할 값은 `SmSettings`에서 읽습니다.
- 어느 쪽도 아니면(role이 null이거나 다른 값) 전산 담당자·관리자 쪽 규칙(`denyOperate`)으로 넘어갑니다.
- 검토용 실행(REVIEW)은 role과 상관없이 중지·수정·확인 결정만 허용합니다.

**화면 쪽 사용**
- 위 정책의 `denyOperate`가 정하는 단계 담당자도 `approverRole`을 참고합니다(`isDeveloperStage`).
- 요청 목록의 "내가 맡은 일" 구분은 `SmRunService`가 `pendingRole`로 만듭니다. 설계·개발 화면의 `mine()`이 이 값을 씁니다.
- `sm-run.js`의 "다른 담당자의 차례" 표시도 같은 값을 따릅니다.

두 승인이 같은 `ARCHITECT`이므로 role만으로는 두 승인을 가를 수 없습니다. 가르려면 `artifact` 같은 별도 표시가 필요합니다.

---

## 질문

18-영향도 분석 승인 스텝에서 요구사항 수정 옵션이 필요할 수 있을까?

---

## 답변

이미 있습니다. 18-영향도 분석 승인에는 `요구사항 수정`이 선택지로 들어 있습니다(`sm-workflow.yml` 346줄). 현재 선택지는 다음과 같습니다.

- 승인(설계진행)
- 영향도 수정
- 영향도 재분석
- 요구사항 수정
- 중지

**동작**
- `요구사항 수정`을 고르면 step27(69-고객요구사항분석서 수정, `document-revise-agent`)로 갑니다. 이 Agent가 `01.customer_requirement.md`를 의견대로 고칩니다.
- 이어서 step04로 가서 요구사항 뒤 단계(영향도 분석 등)를 다시 진행합니다.

**나머지 두 곳**
- 509줄(개발 쪽 승인)에도 `요구사항 수정`이 있습니다.
- 741줄(검증 수준 분기)에서는 `요구사항 수정`이 step64로 갑니다.
- 설계 승인(27-설계 승인)에는 없습니다. 설계 승인에는 `영향도 수정`까지만 있습니다.

설계 승인에도 요구사항 수정이 필요한 경우가 있다면 선택지를 추가할 수 있습니다. 어떤 상황을 생각하셨나요?
