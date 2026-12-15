# localcommandcaveatTh

> 생성일시: 2026-12-16 08:45

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/clear</command-name>
            <command-message>clear</command-message>
            <command-args></command-args>

---

## 질문

<pasted_content id="b2c6">
dstone-ai-engine 를 진행하고 있어.
testVueApp 어플리케이션에서 
신규기능 추가 테스트를 하고 싶은데 그 신규기능을 추가하게 되면 기존 어플리케이션에서 영향을 받는 부분이 많았으면 좋겠어.
이 진행을 통해서 어떤 기능이 추가될 때 AI가 그 추가(변경)작업이 영향을 주는 다른 기능들을 잘 감지해내는가? 
그리고 수정내용에 대해서 대응 수정을 잘 해내는가를 테스트 하려고 하는거야.

어떤 신규기능이 있을 수 있을까? 2개만 추려줄래?
</pasted_content id="b2c6">

---

## 답변

후보를 감으로 고르지 않도록 testVueApp 소스부터 확인하겠습니다.

---

## 답변

두 개가 정해졌습니다. 영향 지점을 파일·줄로 제시할 수 있게 줄 번호만 확인하겠습니다.

---

## 답변

**계약 지급정지(압류)** 와 **지급 반송 처리** 를 추천합니다. 둘 다 요청은 짧은데 기존 기능 여러 곳을 함께 고쳐야 하고, 기존 10과제(I1~I6, N1~N4)와 겹치지 않습니다.

## 1. 계약 지급정지(압류)

AI에게 줄 요청:

> 법원에서 압류 통지가 오면 그 계약을 지급정지로 등록할 수 있게 해 주세요. 정지 중에는 그 계약으로 돈이 나가면 안 됩니다. 해제하면 밀린 금액을 지급해 주세요.

**시험하는 것: "돈이 나가는 길"을 빠짐없이 찾는가**

| 영향받는 기능 | 위치 | 놓치면 |
|---|---|---|
| 월 수익금 산출 | `IncomeCalcMapper.xml:8` `selectTargetContracts` | 정지 계약이 산출됨 |
| 확정 (송금결재 생성) | `IncomeMapper.xml:92` `insertRemits` | 결재 금액에 포함됨 |
| 송금승인 | `IncomeMapper.xml:119` `selectRemitItems` | **확정한 뒤 압류된 계약에 지급됨** |
| 해지 지급 | `CancelService.java:169` `pay` | 해지로 우회해서 지급됨 |
| 만기상환 | `PaymentService.java:97` | 원금이 나가고 계약이 종료됨 |
| 해지 미리보기 | `CancelService.java:96` | **함정.** 산출 쿼리를 같이 써서, 거기만 막으면 0원으로 계산됨 |

## 2. 지급 반송 처리

AI에게 줄 요청:

> 계좌 오류로 은행에서 송금이 반송되는 경우가 있습니다. 지급내역에서 반송 처리하고, 계좌를 고친 뒤 다시 지급할 수 있게 해 주세요.

**시험하는 것: 지급할 때 바뀐 상태들을 거꾸로 추적해 되돌리는가**

| 영향받는 기능 | 위치 | 놓치면 |
|---|---|---|
| 산출 줄의 지급 여부 | `IncomeMapper.xml:125` `markItemsPaid` | 재지급 대상에 안 잡힘 |
| 최종 수익월 | `IncomeMapper.xml:170` `updateIncomeMonth` | 안 준 달이 준 달로 남음 |
| 과다·과소 정산 | `PaymentService.java:124` `settle` | 미정산 잔액이 틀어짐 |
| 만기 계약 상태 | `PaymentService.java:97` | 원금이 반송됐는데 계약은 종료 상태 |
| 기지급 수익금 합계 | `IncomeCalcMapper.xml:105` `selectPaidIncomeAmt` | **전액환수 해지 때 받지도 않은 돈을 환수함** |
| 해지 계산 시작일 | `IncomeCalcMapper.xml:111` `selectPaidCalcEndDd` | 해지 수익금의 기간이 빠짐 |
| 지급내역·계약상세 | `IncomeMapper.xml:137` `selectPayments` | 반송 건이 정상 지급으로 보임 |

## 진행 방법

- **1번부터** 권합니다. 맞고 틀림이 "돈이 나갔나"로 갈려서 채점이 쉽습니다. 2번은 영향이 간접적이라 더 어렵습니다.
- **위 표는 정답표라서 AI에게 주면 안 됩니다.** 요청 문장만 넣어 주세요. 요청에 "산출", "해지" 같은 단어를 더하면 감지 능력 시험이 안 됩니다.
- **감지와 대응 수정을 따로 채점**하면 좋습니다. "영향도 분석에 그 지점이 나왔는가"와 "실제로 맞게 고쳤는가"를 나눠야 실패했을 때 어느 Agent 문제인지 보입니다.

원하시면 둘 중 하나를 `/app/testRuns/testVueApp/`에 과제로 만들고 채점표는 `/app/testScenarios/`에 두겠습니다.
