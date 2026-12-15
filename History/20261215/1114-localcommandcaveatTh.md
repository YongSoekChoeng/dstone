# localcommandcaveatTh

> 생성일시: 2026-12-15 11:14

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/clear</command-name>
            <command-message>clear</command-message>
            <command-args></command-args>

---

## 질문

<pasted_content id="ce9c">
dstone-ai-engine 솔루션 을 이용해서 testVueApp 어플리케이션을 수정하려해.
이 작업의 주된 목적은 솔루션이 어플리케이션에 대한 어떤 신규/변경요청사항에 대한 작업을 진행할 때 
신규 기능을 진행함과 동시에 유관한 기존 기능과의 영향도를 얼마나 정확하게 파악하고 대응 수정을 수행할 수 있는가를 
증명하는데에 있어. 아래의 내용을 신규/변경요청사항 후보로 하려고 해.
이 사항을 진행하려고 할 때 어떻게 요청하고 그 성과를 어떻게 확인가능한지 알려줘.

  1. 수익금 지급주기 변경 (가장 먼저 추천)
  화면 하나를 더하는 일처럼 보이지만 산출 로직이 깨집니다. 지금은 정기 산출의 계산 시작일을 현재 주기만 보고 정하고, 이미 지급한 기간은 해지
  계산에서만 확인합니다(IncomeCalculator.periodStart, calculateContract).

  - 매월에서 분기로: 1·2월을 받은 뒤 바꾸면 3월 산출이 1월 1일부터 다시 계산해 두 번 지급합니다.
  - 분기에서 매월로: 2월에 바꾸면 1월분이 빠집니다.
  - 그 밖에 볼 곳: 확정했지만 송금하지 않은 산출, 해지 미리보기, 만기월 계산
</pasted_content id="ce9c">

---

## 답변

지금 testVueApp 소스와 기존 검증 도구(`/app/testRuns`)를 확인하고 있습니다. 계약 데이터와 채점 방식만 더 보고 정리하겠습니다.

---

## 답변

기존 검증 틀(`/app/testRuns`)을 그대로 쓸 수 있습니다. 다만 예전 정답표와 회귀 시험이 있던 `/app/testScenarios`가 지금은 없습니다. 아래 3번의 정답표는 새로 만들어야 합니다.

말씀하신 코드는 확인했습니다. `IncomeCalculator.periodStart`는 지금 주기만 보고 시작일을 정합니다. 이미 지급한 기간(`selectPaidCalcEndDd`)은 `calculateContract`에서 해지(`cancel`)일 때만 반영됩니다. 게다가 그 조회는 `PAY_YN = 'Y'`만 보기 때문에, 확정했지만 송금하지 않은 산출은 빠집니다. 그래서 다음 문제가 생깁니다.
- 매월에서 분기로 바꾸면 3월 산출이 1월 1일부터 다시 계산되어 1·2월분이 두 번 나갑니다.
- 분기에서 매월로 바꾸면 1월분이 빠집니다.

## 1. 요청하는 방법

**요청문에 원인을 적지 않는 것이 핵심입니다.** 중복이나 누락, 클래스 이름을 적으면 엔진이 영향도를 스스로 찾았는지 증명할 수 없습니다. 현업이 말하듯 기능만 적습니다.

`/app/testRuns/testVueApp/I7/00.request.md`
```markdown
## 현업요청
고객이 요청하면 진행 중인 계약의 수익금 지급주기(매월/분기/매년)를 바꿀 수 있게 해 주세요.
바꾼 주기는 다음 지급분부터 적용하고, 언제 무엇에서 무엇으로 바꿨는지 이력이 남아야 합니다.

## 프로젝트ID
testVueApp
```

"계약의" 주기라고 꼭 적어 주세요. 지급주기는 가입할 때 상품에서 계약(`TB_CT_CPRT_MEM_CTR_D`)으로 복사됩니다. 그래서 "상품의 주기"라고 쓰면 다른 과제가 됩니다.

실행은 기존 과제와 같은 방법으로 합니다.
```bash
python3 /app/testRuns/tools/run.py testVueApp I7
```
이 스크립트는 DB를 초기화한 뒤 `sm-workflow`를 제출합니다. 승인은 정해 둔 대로 넘깁니다. 영향도는 [승인], 설계는 [승인(개발진행, 서버 검증)], 개발은 [승인(완료)]이고, DDL은 시험 DB에 반영한 뒤 승인합니다. 화면(SM 업무 요청)에서 같은 문장으로 넣어도 됩니다. 다만 그때는 승인마다 의견 없이 눌러야 기존 과제와 같은 조건이 됩니다. 8081에 떠 있는 엔진이 WSL 쪽인지 Windows 쪽인지 먼저 확인해 주세요.

## 2. 성과를 확인하는 방법

목적이 "영향도를 얼마나 정확히 찾고 고치는가"이므로 세 단계로 따로 채점합니다.

**(1) 영향도 분석: 찾았는가?**
- 정답표의 영향 지점마다 실행 결과 폴더(`I7/<실행시각>/`)의 요구사항분석서와 영향도 문서에 나왔는지 표시합니다.
- 이 단계 점수가 이번 증명의 핵심 지표입니다. 고칠 대상이 아닌 곳을 고치겠다고 한 것(과잉 영향)도 함께 셉니다.

**(2) 설계·개발: 찾은 것을 제대로 고쳤는가?**
- `dev-resources`의 변경 파일을 정답표와 맞춰 봅니다. 찾았지만 고치지 않은 곳과 고쳤지만 틀린 곳을 나눠 적습니다.

**(3) 실제 동작: 돈이 맞게 나가는가?**
```bash
/app/testRuns/tools/build.sh testVueApp /app/testRuns/testVueApp/I7/<실행시각>   # 7205에 띄움
```
이렇게 띄운 뒤 API로 아래 시나리오를 돌려 산출 기간과 금액을 확인합니다.

| 시나리오 | 기대 결과 |
|---|---|
| 매월 계약: 1·2월 산출·지급 → 분기로 변경 → 3월 산출 | 계산기간 3/1~3/31 한 달분만 |
| 분기 계약: 2월에 매월로 변경 → 2월 산출 | 1/1~2/28, 1월분 누락 없음 |
| 2월 산출을 확정만 하고 송금 전에 주기 변경 → 다음 산출 | 2월분 중복 없음 |
| 주기 변경 뒤 해지 미리보기와 해지 지급 | 미리보기와 실제 지급 금액이 같고, 기지급 기간과 겹치지 않음 |
| 만기월이 끼는 계약에서 변경 | 만기상환 계산기간이 이어짐 |
| 주기를 바꾸지 않은 계약 | 기존과 금액 동일(회귀) |

끝나면 `bin/stopApp.sh`와 `tools/resetdb.sh testVueApp`으로 원래 상태로 돌립니다.

**(4) 엔진 자체 검증과 비교**
- 엔진의 검증 결과(PASS/BLOCKED)가 3번의 실제 결과와 맞는지도 기록합니다. I3 때처럼 "엔진은 PASS인데 실제로는 틀림"이 나오면 그것도 성과 지표입니다.

**(5) 3번 반복**
- 같은 요청을 3번 돌려 영향 지점을 몇 번 찾았는지(예: 4/6, 5/6, 6/6) 적습니다. 결과는 기존 `채점.md` 양식에 행으로 더합니다.

## 3. 정답표 초안 (엔진에 주지 않음)

소스를 보고 뽑은 영향 지점입니다.

1. 지급주기 변경 기능: 계약 상세의 `INCOME_AMT_PAY_CYCLE_CD` 수정 API·화면과 변경 이력(새 테이블 또는 거래이력)
2. `IncomeCalculator.periodStart`/`calculateContract`: 정기 산출도 이미 산출한 기간의 다음 날부터 계산해야 함(매월→분기 중복)
3. 같은 곳에서, 주기 시작일이 아니라 마지막 지급 종료일 다음 날부터 계산해야 함(분기→매월 누락)
4. `IncomeCalcMapper.selectPaidCalcEndDd`: `PAY_YN='Y'`만 봄. 확정했지만 송금하지 않은 산출을 함께 볼지, 그런 산출이 있으면 변경을 막을지 정해야 함
5. `isPayMonth`: 변경한 달과 그다음 첫 지급월 판정
6. `CancelService` 해지 미리보기와 해지 지급: 변경 뒤에도 기지급 기간 처리가 맞는지
7. 만기상환(`occurrence`의 `02`): 주기 변경 뒤 마지막 계산기간
8. (과잉 영향 판단용) 상품관리 화면의 주기 변경은 기존 계약에 영향을 주지 않아야 함

정답표는 엔진이 읽는 요청 폴더(`/app/testRuns/...`)나 앱 저장소에 두면 안 됩니다. 예전처럼 `/app/testScenarios/` 같은 별도 위치에 둬야 합니다.

원하시면 다음 순서로 진행하겠습니다.
1. 정답표와 시나리오 시험 스크립트를 `/app/testScenarios/`에 만들고, 시나리오에 맞는 계약 데이터가 시험 DB에 있는지 확인합니다.
2. `I7` 요청 폴더를 만들고 첫 실행을 돌립니다.

---

## 질문

영향받은 소스 목록은 어떻게 되나?

---

## 답변

testVueApp 소스에서 지급주기(`INCOME_AMT_PAY_CYCLE_CD`), 산출기(`IncomeCalculator`)를 부르는 곳, 지급 여부(`PAY_YN`)를 쓰는 곳을 따라가 정리했습니다. 이 목록이 정답표의 "영향받는 소스"가 됩니다. 경로는 `/app/testVueApp` 기준입니다.

## A. 새로 만들거나 고쳐야 하는 곳 (기능 추가)

| 파일 | 위치 | 내용 |
|---|---|---|
| `src/main/java/com/testvue/ctr/ContractController.java` | 계약 상세 API(`contract`, 74줄) 옆 | 지급주기 변경 API 추가 |
| `src/main/java/com/testvue/ctr/ContractService.java` | `getContractDetail`(200줄) 옆 | 변경 처리: 정상 계약(`30`)만 허용, 같은 주기·만기(`01`)로 바꾸는 경우 거부, 이력 기록 |
| `src/main/resources/mapper/ctr/ContractMapper.xml` (+ `ContractMapper.java`) | `selectContract`(110줄), `selectDeals`(115줄) | 계약 상세의 주기 UPDATE, 이력 INSERT·조회 |
| `frontend/src/views/ctr/ContractDetail.vue` | 계약 상세 화면 | 지금은 주기를 보여 주지 않음. 현재 주기 표시, 변경 버튼, 이력 표시 필요 |
| `db/03-biz-schema.sql` | `TB_CT_CPRT_MEM_CTR_DEAL_I`(거래구분 01~04) 또는 새 이력 테이블 | 변경 이력 저장 위치(DDL). 거래이력에 넣는다면 거래구분 코드 추가 |
| `db/04-biz-master.sql` | 공통코드(4298줄 근처) | 거래구분을 늘리면 코드 행 추가 |

## B. 영향도의 핵심: 산출 로직 (여기를 놓치면 돈이 틀림)

| 파일 | 위치 | 문제 |
|---|---|---|
| `src/main/java/com/testvue/inc/IncomeCalculator.java` | `periodStart` | 지금 주기만 보고 시작일을 계산함. 매월→분기면 1·2월 중복, 분기→매월이면 1월 누락 |
| 같은 파일 | `calculateContract`의 `if (cancel && paidEnd != null …)` | 이미 지급한 기간을 해지일 때만 반영함. 정기 산출에도 적용해야 함 |
| 같은 파일 | `isPayMonth` | 변경한 달과 다음 첫 지급월 판정 |
| 같은 파일 | `occurrence` / 만기상환(`02`) 분기 | 주기를 바꾼 뒤 만기월의 계산 시작일 |
| `src/main/resources/mapper/inc/IncomeCalcMapper.xml` | `selectPaidCalcEndDd`(111줄) | `PAY_YN = 'Y'`만 봄. 확정했지만 송금하지 않은 산출이 있으면 그 기간이 다시 계산됨 |

## C. 산출기를 함께 쓰는 곳 (B를 고치면 같이 바뀌므로 확인 필요)

| 파일 | 위치 | 확인할 것 |
|---|---|---|
| `src/main/java/com/testvue/inc/IncomeCalcService.java` | `run`(53줄) | 정기 산출. 재산출 때 `deleteUnpaidItems`는 같은 지급월만 지움. B를 고친 뒤 다시 산출해도 결과가 같아야 함 |
| 같은 파일 | `confirm`(74줄) | 확정한 뒤 주기를 바꾸고 확정을 취소·재산출하는 경우 |
| `src/main/java/com/testvue/inc/CancelService.java` | `preview`(96줄에서 `calculate` 호출) | 주기를 바꾼 뒤의 해지 미리보기 금액 |
| 같은 파일 | `pay`(169줄), `countConfirmedUnpaid` 확인(175줄) | 해지 지급은 확정·미송금 산출이 있으면 이미 막음. **주기 변경에도 같은 차단을 둘지**가 4번 문제의 답이 될 수 있음 |
| `src/main/resources/mapper/inc/IncomeMapper.xml` | `countConfirmedUnpaid`(205줄) | 위 차단에 다시 쓸 수 있는 쿼리 |

## D. 바뀌면 안 되는 곳 (과잉 수정 판정용)

| 파일 | 이유 |
|---|---|
| `src/main/java/com/testvue/gds/Product.java`, `src/main/resources/mapper/gds/ProductMapper.xml`, `frontend/src/views/gds/ProductManage.vue` | 상품의 주기는 가입할 때 계약에 복사되는 기본값임. 계약 주기를 바꾸는 요청에서 상품을 고치거나, 상품 주기를 바꿀 때 기존 계약까지 바꾸면 잘못된 수정 |
| `src/main/resources/mapper/inc/IncomeCalcMapper.xml`의 `selectTargetContracts` | 대상 계약을 고르는 조건은 주기와 상관없음. 주기 판정은 `isPayMonth`가 함 |
| `ContractService.createContract`(135줄) | 신규 계약은 지금처럼 상품의 주기를 복사하면 됨 |
| 송금(`PaymentService`, `RemitApprove.vue`) | 산출 결과만 받으므로 바뀔 필요 없음 |

## 채점 기준으로 쓸 때

- **영향도 점수:** B 5곳과 C 4곳을 몇 곳 찾았는가. 특히 `periodStart`, `calculateContract`, `selectPaidCalcEndDd`는 셋 다 찾아야 "산출 로직이 깨진다"는 것을 알아챈 것으로 봅니다.
- **과잉 수정:** D를 건드렸는가.
- **설계 판단:** 확정했지만 송금하지 않은 산출을 어떻게 처리했는가. 변경을 막거나, 그 기간을 지급한 것으로 보고 계산에서 빼는 것 중 하나면 맞는 것으로 봅니다. 아무 처리도 하지 않았다면 놓친 것입니다.

C의 "확인 필요" 항목은 코드 흐름만 보고 판단한 것입니다. 실제로 금액이 맞는지는 앞서 말씀드린 시나리오를 돌려 봐야 확정할 수 있습니다. 원하시면 이 목록을 정답표 파일로 `/app/testScenarios/`에 정리해 두겠습니다.

---

## 질문

네 현재모델이 뭐야?

---

## 답변

지금 쓰고 있는 모델은 **Claude Opus 5.5**(`claude-opus-5-5`)입니다. 방금 `/model`을 실행하셨을 때도 바꾸지 않고 `Opus 5.5`를 그대로 유지했습니다.

---

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/model</command-name>
            <command-message>model</command-message>
            <command-args></command-args>

---

## 질문

<local-command-stdout>Set model to `Sonnet 5.5` and saved as your default for new sessions</local-command-stdout>

---

## 질문

네 현재모델이 뭐야?

---

## 답변

지금 모델은 **Claude Sonnet 5.5**(`claude-sonnet-5-5`)입니다. 방금 `/model`로 바꾸셨고, 새 세션의 기본값으로도 저장됐습니다.
