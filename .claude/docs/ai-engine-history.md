# dstone-ai-engine — 형식 변경과 검증 이력

> CLAUDE.md에서 분리한 상세 메모입니다. 원문 그대로 옮겼으며, 필요한 작업일 때만 읽습니다.

2026-10-18 format change, verified the same day: boot of the packaged jar (28 Agents, 20 Workflows, 0 warnings), LLM-free runs (tool chain, forEach + 400 on bad input, retry loop, edit report, MCP, APPROVAL pause/400/resume), two LLM calls with structured output, and 11 deliberately broken definitions each rejected with the intended message; the definitions were converted by a script that compiled the new Picoschema back to JSON Schema and compared it with every old schema file (all equal up to `$schema`/`title`, empty `items`, and object-without-properties → `any`). `pilot-workflow` was boot-checked only after the change. Two definitions changed meaning slightly: `sample-loop-retry-until-valid` saves the whole TOOL input (`saveInput: checkedInput`, read as `${state.checkedInput.sql}`) because sub-path saves are gone, and `sm-workflow` step00_02 saves the whole ROUTER result to `classify` (it used to save it under `classify.route`), so its return is the route name.


Verified live end-to-end on 2026-09-15 (real Anthropic calls, local Redis/PostgreSQL+pgvector/Ollama): `POST /api/ai/chat` with a plain question and with a tool-calling question (`getCurrentDateTime`), and the `oracle-to-postgresql` sample Workflow (`analyze`→`convert`→`validate` AGENT/AGENT/TOOL steps) both synchronously (`/execute`) and via the async `/submit`+`/status/{jobId}` contract — an Oracle `NVL(...)`/`ROWNUM` query converted correctly to PostgreSQL `COALESCE(...)`/`LIMIT` and passed syntax validation on the first pass in both cases. (`oracle-to-postgresql` itself was replaced on 2026-09-21 by a broader 9-Agent/13-Workflow test-coverage set under `resources/{agents,workflows}/` — see `docs/05.dstone-ai-engine/12.definition-api-operations.html` §7.8 for the current sample list.) The 2026-09-28 contract-model redesign was re-verified the same way against all 15 sample Workflows' boot validation plus live runs (tool chain, forEach, MCP `directory_tree`→`read_text_file` forEach, APPROVAL resume, structured-output chain, retry loop with an object-in/object-out Agent, ROUTER, SUPERVISOR fail path, chat API with string/object Agents) and 11 deliberately broken YAMLs, each rejected at boot with the intended message. The 2026-09-29 switch from `{{ }}` to `${ jq }` was verified the same way: all 15 sample Workflows boot with no warnings, LLM-free runs (tool chain, forEach success/fail, MCP forEach with jq string concat, APPROVAL resume, gated tools) and local-Ollama LLM runs (retry loop, ROUTER + object-input `sample-role-reply-agent` filling prompt `{role}`, SUPERVISOR, structured-output chain, basic echo) all end `DONE`, and 14 deliberately broken/edge YAMLs (old `{{ }}`, mixed `${ }`, jq syntax, hyphen/reserved step ids, unknown step/field, unreachable reference, `$item` outside forEach, path-style `forEach`, bad target, unresolved env → boot failure; unknown schema field → warning; a retry-loop back-reference → accepted). The 2026-10-09 format change (jq removed, state model, definition files) was verified with: `mvn -pl dstone-ai-engine test` (61 tests — expression rules, every shipped Workflow/Agent/prompt/schema passing boot validation, the `pilot` logic against the pre-change jq outputs, the `pilot` Tools through the JSON Tool-call path), a boot of the packaged jar on a spare port with real local Tools and the MCP filesystem server (all 18 Workflows registered, **no warnings**), and LLM-free live runs — tool chain, forEach success/failure, the retry-loop Workflow with a valid SQL (nested default `${state.fixed.sql:${input}}`), gated tools, MCP `directory_tree` → `read_text_file` forEach with text interpolation, APPROVAL pause → 400 on a comment-less reject → 400 on an unknown decision → resume with the old-style `{approved: true}` body, and the routes loop (`다시` → asked again → `완료`). The generic-Tool change of the same day was verified with 64 unit tests, a boot of the packaged jar on a spare port (19 Workflows, no warnings), the LLM-free `sample-tool-edit-report` Workflow live (partial failure and all-success inputs) and one full `pilot-workflow` run with an LLM (see the `pilot` paragraph); that run exposed two real defects which are fixed: the template class-loader problem above, and `ToolExecutor.unwrapMcpContent` turning a local Tool's empty list `[]` into an empty string (a forEach over it then failed with "not a list"). Apart from that one `pilot-workflow` run, **no Workflow or Agent that needs an LLM was run after the change** (Redis and the LLM provider were not used in that session): AGENT/SUPERVISOR/ROUTER steps, `onInvalidOutput: RETRY`, `model.temperature`, `execution.timeoutSeconds` and the whole `pilot-workflow` are boot-checked and unit-tested only.

2026-12-16: sm-workflow 4.0.0, `sm-scenario-walk-agent` 1.2.0, Skill `sm/lenses/{unchanged,batch,done}`, `DataTool.joinLists` — 분석 단계 확인 장치를 시나리오 따라가기 한 벌로. 3.12~3.15에서 놓친 사례마다 step·Agent를 하나씩 더해(바꾸지 않는 행동 step121~123, 같이 멈춤 132~136, 완료 조건 137~139) step이 98개가 됐고, 사용자가 덧붙이기 방식을 멈추게 했다. 세 확인은 모두 "계획대로 고친 뒤 이 상황을 돌리면 어떻게 되나"이고 상황(관점)만 다르다. 그래서 관점을 데이터로 두었다: step140(`joinLists`)이 행동마다 관점(그대로 되나 / 옆의 건 / 요청한 결과)과 Tool 한도를 붙여 시나리오 목록을 만들고, step141이 시나리오마다 `sm-scenario-walk-agent`를 부른다(`maxToolCalls: ${item.budget}`, `skills.allowed: sm/lenses/${input.lens}/**`로 그 관점의 Skill만 붙음). 결과는 step142~145가 펼치고, 사람이 정할 것은 `결정 필요 사항`에, 계획 빠짐은 fix로 변경 대상 표에, '확인 못 함'은 관점과 상관없이 승인 화면 알림으로 보낸다(3.15에서는 완료 조건의 '확인 못 함'이 조용히 사라졌다). 98 → 94 step, Agent 3 → 1. 측정(같은 기록 입력, `temp/scenario-bench`, 자세한 숫자는 `ai-engine-scenario-redesign.md` 7절): 관점을 한 Skill에 모은 안(B)·행동마다 관점을 묶은 안(A)·중립 역할 문장 안(C)은 도중 주기 변경(O-1)에서 옛 Agent(7/10)보다 낮았다(A 1/3, C 4/10). 원인은 옛 Agent의 "반례를 찾는 것이 일이다" 같은 역할 문장이 묽어진 것이라 역할을 관점 Skill로 그대로 옮긴 안 D를 썼다(7/10). 완료 조건(O-3)은 이 모델에서 판정이 흔들리는 사례였고, 틀린 답은 기간을 정하는 if 조건을 빼고 읽은 것이라 `lens-done`에 "대상·기간을 정하는 코드는 조건까지 따라가며 장면의 날짜를 넣어 구해 본다"를 더했다(Skill 고침, step 추가 없음).

2026-12-16: sm-workflow 3.15.0, `sm-done-check-agent` 1.0.0, `sm-design-assist-agent` 1.6.0 — 완료 조건과 요청 상태. 3.14 실사용 건이 확정까지 갔지만, 요청서의 완료 조건 하나는 변경 대상 어디에서도 만들어지지 않고 기존 코드로도 되지 않았다(앞 처리가 묶음 전체에 완료 표시를 남겨 나중 처리가 대상을 못 찾음). 행동·후보·규칙 단위 확인에는 처음부터 끝까지 이어 보는 곳이 없었다(Workflow 구조) → step137~139. 도우미는 같은 때 확정된 요청에 확정 요청을 하라고 안내했다(입력에 상태가 없음, 입력) → `request_status`.

2026-12-16: sm-workflow 3.14.1, `sm-blast-radius-agent` 1.1.0 — 답한 파급 질문이 다시 올라감. 3.14.0 첫 실사용에서 질문 → 현업 답 → B-07·T-05 반영까지 됐는데, [요구사항 수정]으로 돌아온 회차에 Agent가 문서의 "(B-07) … (결정됨)"을 받고도 답 자체인 B-07을 '같이 멈춤'으로 되물었다(직전 회차는 '이미 정해짐'). "이미 물었나"는 기계로 볼 수 있는 일이라 `filterList`에 `notInText`를 더해 Agent 앞에서 빼고(문서 읽기 step133을 step132 앞으로 옮김), 판정 '이미 정해짐'은 '이미 올라옴'과 '사람이 정함'으로 나눴다. 새 인자라 재빌드 없이 정의만 받으면 부팅 검증에 걸린다.

2026-12-16: sm-workflow 3.14.0 — 막힐 때 같이 멈추는 처리. REQ-20261216-001(압류 계약 지급정지)에서 조합 단위 송금승인(반복문 + 한 트랜잭션)이 압류 계약 1건 때문에 통째로 막히는 것이 검토용 분석 3회 모두 `결정 필요 사항`에 오르지 않았다. 호출자는 영향 후보에 있었고 판정 Agent가 그 줄을 읽었지만 "예외를 그대로 전파하므로 수정 불필요(회귀만)"로 답했다. 질문이 "고쳐야 하나"였고 '회귀만' 기준에 "결과를 그대로 넘기기만 한다"가 있으며, 진입점 8개가 한 묶음이었다(Workflow 구조). 도우미는 같은 문제를 찾았지만 채팅에만 남았다(이번에 손대지 않음). step132~136을 더했다: 규칙 행동 고르기 → `sm-blast-radius-agent`(행동마다) → '같이 멈춤'의 질문을 `replaceInFile`로 `결정 필요 사항`에 올림. Java 변경 없음. 확인: 구현 시점에는 정의 검증과 기존 테스트 실행까지이고, 새 테스트는 `llmcall: true` 설정에서 건너뛰어지며 실제 LLM 3회 확인은 사용자가 한다. 확인할 것: 위 요청을 사람의 힌트 없이 3회 돌려 3회 모두 조합 송금 질문이 오르는지, 막는 규칙이 없는 요청에 질문이 생기지 않는지.

2026-12-16: sm-workflow 3.13.1 — 동작 변화 확인을 지나지 않던 길. 자동 수정(step34)은 step18로 돌아가 원래 확인을 지나지만, 검토 지적 보완(step76 → 77)은 곧장 개발완료 승인으로 갔고, 컴파일·자동 수정이 실패해 승인으로 갈 때는 고치기 전 코드의 경고가 남았다. step77 → step126, 확인 뒤 갈림 step130(보완이면 step19), 실패 길은 step131(경고를 지우고 확인하지 못함 표시). 연결만 바꿔 LLM 없는 테스트로 확인.

2026-12-16: sm-workflow 3.13.0 — 교차 확인에서 남은 범용 결함 2건. (1) 명세 질문의 기본안과 데이터 범위 질문의 기본안이 반대: `sm-data-scope-agent`가 명세의 질문을 입력으로 받지 못한 것(입력 문제). step125에 `questions`를 넘긴다(Agent 1.1.0). 같은 명세로 3회: 반대 질문 0, 기본안대로 표시 2/3. (2) 새 분기가 기존 조건보다 앞에 놓여 빼 두던 대상까지 바뀜: 요청서·명세·검증 기준이 모두 "요청한 것"에서 출발해 아무도 보지 않았다(Workflow 구조). 바뀐 코드에서 출발하는 step126~129를 더했다: 범용 Tool `overlayDiff` → `sm-side-effect-check-agent` → `filterList` 둘 → 개발완료 승인 notes. 만들면서 확인한 것: 원본 조건이 거짓인 경우를 출력 칸(`guards`)으로 강제하지 않으면 그 경우를 빠뜨리고, 범위 변화와 "요청했는가"를 한 enum으로 물으면 찾아 놓고도 "요청한 변경"으로 분류한다. 그래서 `scope`와 `content`를 나누고 알릴 것은 filterList가 고른다. 12-15 I1의 저장된 개발 결과 7개로 3회: 결함 코드 9/9 적발, 과세 조건 안에 들어간 코드에 과세 경고 0. 전체 실행 3회(testReactApp I1, 프로젝트 Skill 없이): 결함 없는 1회는 경고 없음, 결함 있는 2회는 모두 개발완료 승인에 경고. 남는 한계: 명세 질문의 기본안이 시킨 변화(반올림 등)는 요청한 변경으로 본다, 조건이 SQL·설정·먼 파일에 있는 경우는 확인하지 않았다.

2026-12-15: 교차 확인 2 — 범용 쪽 시도와 엔진 결함. (1) testReactApp Skill을 빼고 공용 Skill만 고쳐 I1을 3회 돌렸다: `source-investigation`에 "기존 조건 안에서 바꾼다", `spec-checklist`의 대상 밖에 "같은 처리가 다루는 다른 종류". 결과 1/3만 법인 분기가 과세 조건 안(그 회차는 법인 세금만 반올림으로 바꿈 - 명세 질문의 기본안 "반올림"이 기존 10원 미만 버림과 어긋남), 2/3은 같은 결함. 명세의 대상 밖 예시에 원금·환급은 3회 모두 없었다(명세 Agent는 코드를 보지 않는다). 효과가 약한 줄은 모든 호출의 토큰만 늘리므로 되돌렸다. 기계로 잡으려면 "새 분기가 기존 조건을 앞지름"을 보는 검사가 필요하다(미결). (2) 엔진 결함: 요청서의 리비전 `3813184e7834`가 지수 표기 숫자로 읽혀 `Infinity`가 됐다(`ToolStepExecutor.parse`가 Tool 답을 JSON으로 읽음). 숫자로 읽혀도 원래 글자와 똑같이 되돌아오지 않으면 글자로 둔다(`3.10`, `1e3`도). `ToolStepExecutorParseTest`. 테스트 594건 통과.
2026-12-15: 질문의 기본안을 따르는 행동(sm-workflow 3.12.1, `sm-requirement-analyze-agent` 3.2.0). 교차 확인 testApp L1(로그인 5회 잠금)·testB2bApp S1(재고 초과 담기 금지) 각 1회에서 새 장치(바꾸지 않는 행동 확인, 데이터 범위, 확인 안 된 것)는 모두 돌았다. testApp 개발 결과는 요청대로였다. testB2bApp은 질문 Q-02의 기본안("장바구니에서 수량을 늘릴 때도 제한")이 행동으로 들어가지 않아 아무도 만들지 않았다. 프롬프트에 이미 "행동은 기본안대로"가 있었으므로(규칙 위반이라 프롬프트 한 줄로는 안 잡힘) 기계 검사로 바꿨다: 행동에 `fromQuestions`(기본안을 따르는 질문 ID)를 두고, 명세 검사(step89)가 `allIn`으로 질문마다 따르는 행동이 있는지 본다. 없으면 같은 step의 fix가 명세 Agent에게 한 번 고치게 한다. 실제 LLM 3회(같은 요청서): 3회 모두 모든 질문에 따르는 행동이 있었고, 수량 변경 질문이 나온 2회는 모두 수량 변경 행동(B-03)을 만들었다. `SmDecisionFlowTest`에 고치기 테스트. 테스트 597건 통과. 미결: 질문 기본안끼리 또는 데이터 범위 질문과의 충돌(Q-01 "재고 0은 담지 못함" ↔ Q-D2 "재고 0은 대상 밖"), DB 가림 규칙의 `pwd` 오탐(`pwd_err_nbtm`).
2026-12-15: 교차 확인 1 — testReactApp I1(법인 세율), WSL에 띄운 새 엔진 사본(8181). 새 장치는 실제 실행에서 동작했다: 규칙 행동의 예시(개인 고객을 대상 밖으로), 데이터 범위(고객 구분 개인 57·법인 3), 개발완료 승인의 "확인 안 된 것"(코드만 PASS 1건, BLOCKED 1~2건). 바꾸지 않는 행동 확인은 두 행동이 모두 변경 대상이라 돌지 않았다(정상). 그러나 지난번(12-11)과 같은 결함이 다시 나왔다: 법인 분기를 과세 조건(`rateName != null`)보다 앞에 두어 법인의 원금상환·환급에도 15.4%를 뗀다. 분류: 앱의 업무 사실(수익률이 있는 수익금 종류만 과세)을 엔진이 알 길이 없음 → 프로젝트 Skill `projects/testReactApp/testreactapp-basics`를 새로 만들어 과세·비과세 종류(코드·DB로 확인)를 적었다. 같은 요청 3회: 3회 모두 법인 분기가 과세 조건 안에 들어갔다. 3회차는 법인 분기에서 수익률 칸(`yearIncomeRt`)에 세율 0.14를 넣었다(1/3, 남김). 범용 쪽 빈틈 둘은 고치지 않고 남김: 명세의 대상 밖 예시가 같은 계산이 다루는 다른 종류(항목·유형)를 떠올리지 못함, 개발이 기존 조건을 앞질러 새 분기를 넣는 것을 잡는 장치가 없음.
2026-12-15: 방법 2 — 규칙 행동의 데이터 범위. 범용 Tool `DbQueryTool.dbProfileColumns`(컬럼마다 전체·값 있는 행 수, 값별 건수 상위 20·최대 50, 컬럼 10개까지, 테이블·컬럼 이름은 메타데이터에서 찾은 것만 따옴표로, 가리는 컬럼은 건수만, 두 조회 모두 `dbQuery`를 거쳐 가드·읽기 전용·테스트 DB 별칭이 같다; `TestServerRegistry.DB_TOOLS`에도 넣음). 새 Agent `sm-data-scope-agent` 1.0.0(값마다 대상/대상 밖/모름, 모름은 질문 Q-D1…). step89 → step125 → step92. 명세 문서는 `data: {spec, dataScope}`로 받고 템플릿을 `{{#spec}}`으로 감싸 바깥의 `dataScope`를 읽는다. 처음 설계는 질문을 `mergeByKey`로 명세 질문에 합치는 것이었으나 step을 늘리지 않으려고 문서·승인 요약에서 나란히 보이게 했다(답은 결정 기록으로 명세 Agent와 이 Agent가 함께 받는다). 실제 LLM(qwen3.8-27b)으로 REQ-20261215-001 명세와 testVueApp 개발 DB를 넣어 3회: 1.0.0은 코멘트 없는 지급주기 코드에 명세의 말(매월/분기/매년)을 순서대로 붙여 뜻을 지어냈다(실제 뜻은 같은 이름의 상품 마스터 컬럼 코멘트). 프롬프트(1.0.1, 뜻을 모르면 대상 여부도 모름)로 3회 중 1회 남아, Tool이 코멘트 없는 컬럼에 같은 이름 컬럼의 코멘트를 함께 주게 했다. 그 뒤 3회 모두 04 매월·05 분기·03 매년은 대상, 01 만기(21건)와 빈 값(92건)은 모름으로 질문에 올렸다. 테스트 592건 통과.
2026-12-15: 방법 3·4(sm-workflow 3.12.0) — 바꾸지 않는 행동 확인과 확인 근거의 종류. 영향도 Agent가 변경 대상 표에 넣지 않은 행동("기존 코드가 이미 한다")은 아무도 확인하지 않았고, 검증 Agent의 PASS에는 코드만 읽고 낸 것이 섞일 수 있었다. 범용 Tool만 늘렸다: `filterList`에 `notIn`·`notInField`(다른 목록에 나온 값의 항목 빼기, 쉼표로 이은 값은 나눔), `checkData`에 `none` 규칙과 규칙별 `notice: true`(걸린 줄을 `notices`로만, route는 ok; `DataLogic.checkAll`). sm-workflow: step104 → step121(변경 대상에 없는 행동 고르기) → step122(`sm-claim-check-agent` 1.0.0 forEach, 기존 코드로 됨/안 됨/확인 못 함, Tool 10번) → step123(`none`: 안 됨은 문제 → fix로 `document-revise-agent`가 변경 대상 표에 줄을 더하고 step98부터 다시, 확인 못 함·실패는 알림) → step99. 영향도 승인(step09) 알림에 남은 것. `sm-verifier-agent`에 `observed`(화면/응답·DB 조회/코드만), 코드만은 PASS 아님. step62 → step124(누적 결과의 코드만 PASS·BLOCKED를 알림으로) → step36, 개발완료 승인(step19) 알림 맨 위 "확인 안 된 것". step 79 → 83개. 실제 LLM(qwen3.8-27b)으로 REQ-20261215-001(testVueApp 지급주기 변경)의 명세를 넣어 step121·122를 3회: 3회 모두 B-03을 "안 됨"으로, 근거는 같은 곳(IncomeCalculator 63·100줄, 늘 현재 주기로 계산). 그 실행의 설계가 놓친 결함이다. 검증 Agent의 observed는 테스트 서버가 필요해 실제 LLM으로 돌려 보지 않았다. 테스트 591건 통과.
2026-12-15: 방법 1·5 — 규칙 행동의 예시 표와 명시 행동의 인용. B-03(기간 도중의 주기 변경)과 주기가 없는 계약처럼 규칙 한 문장에서 빠지는 사례를 명세 단계에서 적게 한다. `sm-requirement-analyze-agent` 3.1.0: `behaviors[].examples`(id `B-05-예1`, case, given, when, expect)와 `quote`. Skill `spec-checklist`에 "규칙 행동의 예시"(경계, 도중에 바뀜, 대상 밖). `checkData`에 범용 규칙 `notEmpty`·`containedIn`(`DataLogic`, `label`, 빈칸 무시)을 더하고 step89가 "규칙 행동은 예시 필수", "명시는 인용 필수", "인용은 요청서·결정·수정 이력에 그대로"를 본다(걸리면 step89의 fix). 문서(step92)에 인용과 예시 표, `sm-architect-agent` 3.2.0은 예시마다 확인 방법, `sm-verifier-agent` 3.4.0은 예시 ID마다 판정. 실제 LLM(qwen3.8-27b) 같은 요청 3회: 3회 모두 규칙 행동 2개에 예시 2~3줄(도중에 바뀜·일시납 대상 밖 포함), 인용 원문 그대로, 고치기 없이 통과. 설계·검증 Agent의 변경은 실제 LLM으로 돌려 보지 않았다. 테스트 586건 통과.

2026-12-15: sm-workflow 3.11.0과 엔진 키 다섯 — step 91개 → 79개, 성능은 그대로. 사용자가 방법 1~5(예시 표·데이터 분포·바꾸지 않는 행동 확인·확인 근거 종류·인용 확인)를 넣기 전에 step이 늘지 않게 줄이자고 했다. 검사 뒤에 따로 두던 고치기 step을 검사 TOOL step의 `fix`로 옮겼다(`StepFix`: `agent`·`with`·`when`(failure/problem)·`max`·`scope`·`save`·`saveError`·`recheck`. `WorkFlowExecutor.fixIfNeeded()`가 `countUp`과 같은 규칙으로 세고, 고친 뒤 `recheck`로 가거나 그 자리에서 다시 검사한다. 이력에는 `검사 step id.fix`). 문서 다시 읽기 step은 Workflow `files:`(묶음 이름 → `readFiles` paths)와 AGENT·TOOL의 `read:`로(`readFileSet()`, 이력에 `step id.read`, 못 읽으면 step 실패), state 비우기 step은 `clear:`로 옮겼다. AGENT step에 `maxToolCalls`(숫자나 표현식, 이 step만의 Tool 한도)와 `saveNotice`(한도를 다 써서 마무리했다는 알림, `ToolBudget`)를 더했다. 사용자가 "겹치는 읽기는 세지 않기"는 같은 기록을 계속 읽는 루프를 열 수 있다고 해서 빼었다. `WorkFlowRegistry`는 `fix`(forEach 금지, recheck가 자기 자신이 아님, Agent 입력 모양), `read`(묶음이 files·state에 있음), `clear`(state에 있음), `maxToolCalls`(1 이상)를 부팅 때 본다. `filterList`의 `list`는 비어도 된다(비운 값을 받는 step65). 없앤 step: 91·107·106·52·87·58(고치기 → 각 검사의 fix), 20·32·41(다시 읽기 → step17·34·35의 read, step32의 limit은 step34로), 63·71·72(비우기 → step16·65의 clear). 멈춰 있던 실행이 없앤 step에서 재개되지는 않는다(REQ-20261215-001은 step19라 영향 없음). 새 예시 `sample-step-fix.yml`과 `SampleStepFixTest`, SM 테스트를 새 구조로 고침. 전체 테스트 582건 통과(`-Ddstone.ai.test.llmcall=false`, 건너뜀 4). 실제 LLM으로 sm-workflow를 돌려 보지는 않았다. 12·13번 노드 안내서는 3.10.0 그림 위에 옛 step → 새 키 대조표만 붙였다.

2026-12-14: sm-workflow 3.10.0 — 고치는 길을 놓치지 않게. REQ-20261214-001 본 실행에서 설계 승인 중에 대상 화면(해지관리)을 늘리려 했는데 [요구사항 수정]이 없어 [설계 수정]·[영향도 수정]으로 갔고, 요구 명세에는 끝내 빠졌다. 도우미는 없는 [요구사항 수정]을 안내했고, 문서 수정 Agent는 "반영하지 않은 지시: 없음"이라고 답했다. (1) 설계 승인과 개발완료 승인에 [요구사항 수정](step27). (2) 결정 카드를 진행·고치기·중지로 묶고 사용자 말 제목과 바뀌는 문서를 보임(`fix-decisions`). (3) 새 `sm-route-advisor-agent` 1.0.0이 적은 의견을 읽고 시작할 문서를 추천, 뒤 문서부터 고치려 하면 되물음. (4) 승인 화면에 마지막 결정 뒤 반영하지 못한 요청을 표시, `document-revise-agent` 1.5.0은 목록 밖 문서의 지시를 반영 안 함으로 적음. (5) `sm-design-assist-agent` 1.3.0은 없는 단추를 안내하지 않음. 테스트 94건 통과(건너뜀 25), 화면은 가짜 데이터로 chrome-headless-shell 캡처. 추천 Agent와 프롬프트 변경은 실제 LLM으로 확인하지 않았다. 이미 진행 중인 실행은 옛 정의 묶음을 써서 새 길이 없다.

2026-12-13: sm-workflow 3.9.1과 SM 화면 — 요구 명세의 질문(Q-xx)이 현업에게 가는 길과 기본안을 받아들인 기록. REQ-20261213-001에서 보내기 전 점검(`sm-request-review-agent` 1.2.0)을 화면 세부를 묻지 않게 완화하면서, 그 빈 곳을 받치는 분석의 질문이 사람 손에만 기대고 있었다. (1) 현업요청 검토(`sm-work.js`)가 검토용 분석의 `01.customer_requirement.md` '결정 필요 사항' 표를 읽어 질문마다 [질문 칸에 넣기]를 보인다. 초안은 `[Q-01] 질문` + 기본안이고, [쉬운 말로 바꾸기]는 번호를 떼었다 다시 붙이며, 현업 화면(`sm-list.js`)은 번호를 숨긴다. 답은 요청서의 '추가 확인'에 들어가고, step84(08-이어받은 요구 명세 맞춤) 지시가 번호로 그 질문에 잇는다. (2) 승인 화면(`sm-run.js`)에서 답하지 않은 결정 필요 사항을 보낼 때 항목을 보여 주고, 본 실행이면 '(답하지 않음) 문서에 적힌 기본안(임시안)대로 진행합니다.'를 승인 의견에 승인자 이름으로 남긴다(검토용 실행은 남기지 않음). 승인을 막지는 않는다. 같은 날 3.9.2: [질문 칸에 넣기]가 칸을 덮어쓰지 않고 덧붙이게 했다(여러 질문을 한 번에 보냄). 번호는 질문 안 어디에 있어도 읽고(보냄 표시, 현업 화면에서 숨기기, step84 지시), [쉬운 말로 바꾸기]는 번호가 여럿이면 둔 채로 다듬고 빠지면 바꾸지 않는다. 현업 답하기 화면도 바꿨다(`sm-list.js` `answerForm`): 질문을 번호마다 나누고 '예:' 줄과 '정하지 않으시면'을 단추로, 답하지 않은 질문은 확인 뒤 제안대로, 답에 번호를 붙인다. 묶어 보낸 질문이 답 칸 하나, 기본안에 기호와 고른 이유가 남아 부자연스러웠다. `sm-request-question-agent` 1.1.0으로 이번 질문 초안을 6번 다듬어 번호 유지 6/6, 굵게 0/6, 기호 0/6, 마지막 규칙(문장 안 고르기에도 '예:' 줄) 뒤 3번은 질문 9개 모두 단추가 나왔다. 말투("~하나?", "~것인가?")는 아직 섞인다. 화면 JS는 `node --check`와 표 읽기 함수만 확인했고, 실제 실행으로는 아직 써 보지 않았다.

2026-12-12: 디자이너 업무 보기와 화살표 사이에 step 넣기(`workflow-designer.js`, `designer.html`, `main.css`는 knowledge 사본도). 사용자가 sm-workflow가 한눈에 안 들어온다고 했고, step 수를 더 줄이는 것(엔진 `files:` 등)보다 보기를 바꾸는 쪽을 골랐다. 업무 보기는 AGENT·SUPERVISOR·ROUTER·APPROVAL만 노드로 두고 TOOL step을 화살표 안에 접는 보기 전용 그림이다(91 → 31). 처음에는 흐름 순번으로 정상 길을 골랐더니 줄기가 '동작 검증 → 자동 수정 → 변경 검토'로 곁가지를 탔다. 순번에 곁가지가 섞여 있어서, 줄기를 START에서 END까지 꼭 지나는 노드(하나씩 빼 보고 END에 못 닿으면 줄기)로 바꿨다. 업무 노드 사이의 길을 모두 세면 2만 5천 개(개발 하나에 7천)라 닿는 곳마다 가장 짧은 정상·예외 길 하나씩만 BFS로 구한다(sm 149쌍, 8ms). 기본으로 보이는 선은 55개(전체 168). 검증: 서버 없이 정적 서버 + API 흉내 + chrome-headless-shell을 CDP로 몰아 업무 보기 그리기, 노드·선 누르기, [전체 보기에서 보기](숨은 step 6개 선택·확대), step 넣기(step66 → step121 → step54, 구간 자동 포함)와 되돌리기, 업무 보기에서 Delete 막힘을 확인했다. conf의 모든 Workflow 21개로 계산 함수에 예외가 없음을 Node로 확인했다. 실제 엔진 서버와 사람 손으로는 아직 써 보지 않았다.

2026-12-12: sm-workflow 3.9.0 — 배관 step 줄이기(106 → 91). 사용자가 "step 지옥이라 한눈에 안 들어온다"고 해서, Agent·승인 step과 Agent가 받는 값은 그대로 두고 배관 step 15개를 범용 Tool과 routes로 흡수했다. 엔진·디자이너는 바꾸지 않았다. (1) `checkData`·`knowledgeCheckTargets`가 `route: ok|problem`을 돌려줘서, 결과에 route가 있는 Tool(`diffFiles`, `fileChanges` 포함)은 그 step에 routes를 바로 적는다 — `routeValue` step90·105·112·116·67 삭제. (2) 새 범용 Tool `FileSetTool.copyFiles(fromDir, toDir, files, optional)` — 이어받기의 확인·복사 step81~83·109·110을 step80 하나로, 설계 기준 사본 step113·114를 step113 하나로. (3) 새 범용 Tool `BuildCheckTool.checkBuild` — Java → JSP → 화면 빌드를 차례로, 앞이 실패하면 멈춤(step18·96·118 → step18, step77·97·119 → step77). state `compileResult`·`jspCompileResult`·`frontBuildResult`는 `buildResult`(`{java, jsp, front}`) 하나로. 검사 → 고치기를 묶는 엔진 `check:` 속성은 고치는 고리 7개 가운데 바로 닫히는 것이 2개(step52, 87)뿐이고 Agent 호출이 노드 안에 숨어 되감기·재현테스트 단위가 흐려져서 하지 않았다. `name` 순번은 디자이너 알고리즘 그대로 01~91로 다시 매겼고, layout.json은 지운 노드만 뺐다(step120은 위치가 없어 디자이너에서 [자동 배치]→[저장] 필요). 전체 테스트 577건 통과(`llmcall=false`, DB 테스트 4건 skip), 새 테스트 `FileSetToolCopyFilesTest` 4건·`DataLogicCheckResultTest` 2건.

2026-12-11: 화면 빌드(React·Vue) 지원, sm-workflow 3.7.0. 새 범용 Tool `buildFrontend`(step118·119), 프로젝트관리 `FRONT_DIR` 등 4개 칸, [Build]의 의존성 설치·화면 빌드, 테스트 서버에 새 화면 반영. testReactApp의 명의변경·지급 보류 요청에서 TypeScript 오류가 개발완료 승인까지 갔고, 테스트 서버에 새 화면이 없어 서버 검증이 거의 BLOCKED였다. 전체 453건 통과(`llmcall=false`). `sm-developer-agent` 2.16.0, `sm-auto-fix-agent` 2.11.0.

2026-12-11: `JavaCompileTool`이 `-parameters`로 컴파일한다(Java 8 이상). testReactApp 법인 세율 요청의 본 실행(9631deb2) 서버 검증에서, 다시 컴파일돼 테스트 서버에 얹힌 `ContractController`만 `@RequestParam` 이름을 몰라 500(`Name for argument ... not specified`)이 났다. Spring Boot 빌드는 이 옵션이 켜져 있다. `JavaCompileToolTest` +1, 전체 450건 통과(`llmcall=false`).

2026-12-11: sm-workflow 3.6.1, 빈 답 되살리기. testReactApp 예치이자 요청의 본 실행(c55b2e25)에서 `sm-verifier-agent`가 확인을 거의 마치고(테스트 DB에 코드 행이 없어 BLOCKED로 내야 하는 상황) 같은 문장을 되풀이해 `softMaxTokens`에 걸렸고, 원래 상한으로 다시 부른 라운드는 추론 글에 "final answer를 쓰자"까지 적고 답 글 없이 STOP으로 끝났다. 처음부터 다시 부른 시도도 같아 20분 뒤 확인 0건. 분류는 엔진: `RunawayRetryAdvisor`가 "STOP + 답 글 없음 + Tool 호출 없음 + 추론 글 있음"이면 같은 대화에 추론 글 끝 4,000자를 붙여 다시 부른다(호출당 3번까지. 처음에는 1번이었으나, 실행 361f91f5에서 검증 Agent가 한 번 살아난 뒤 90초 만에 다시 빈 답을 내 늘렸다. 같은 실행에서 영향도 분석의 빈 답은 1번으로 살아났다). 함께, 검증이 실패해도 개발완료 승인에 아무 표시가 없던 것을 `notes`의 `${state.verificationError:}`로 보이게 했다. 프롬프트는 고치지 않았다. 전체 449건 통과(`llmcall=false`). 실제 LLM에서의 효과는 같은 요청을 다시 돌려 확인한다.

2026-12-10: 사용자 화면 개선(SM 화면과 Workflow 실행관리, 디자이너는 사용자가 범위에서 뺌). 시안 `temp/ai-ui-mockup-20261210/index.html`을 같이 다듬은 뒤 구현했다. 결정의 결과가 보이지 않는 것이 문제여서, 엔진에 `ApprovalOutlookService`를 두고 상세 응답에 `pendingApproval.routeOutcomes`(결정마다 흐름 모양·다음 승인·AI step·보통 걸리는 시간)와 `approvalMap`(승인 관문 지도)을 더했다. 정의 그래프와 지난 실행 50건으로 계산하며 정의 파일에 적는 것은 없다. SM 결정 화면은 확인하기 → 답하기 → 결정하기, 도우미는 모든 화면에서 오른쪽 420px 고정 칸, 되돌리기 어려운 일은 `Sm.confirmBox`/`promptBox`로 묻는다. 새 요청은 시스템 카드로 고르고, 보내기 전에 시스템을 바꿀 수 있다(첨부 폴더 이동, 이력). 프로젝트관리에 `USER_DESCRIPTION`(현업에게 보이는 설명)과 `ai_management_project_group`(이 시스템을 쓰는 그룹, 비우면 모두에게 보임)을 더했다. 8181 시험 서버에서 시스템 바꾸기·이력·400 거절·삭제 정리를 확인했다. 테스트 `ApprovalOutlookServiceTest`(3), 전체 `mvn test` 447건 통과(실패 0, 건너뜀 43). 실제 LLM으로 Workflow를 돌려 보지는 않았다.

2026-12-10: sm-workflow 3.5.0 — 뒤 문서 맞추기에 바뀐 줄만 넘긴다. 실행 cded406c의 '22-기존 영향도분석서 맞춤'(step38)이 요구 명세가 그대로인데도 "전체를 맞춰라"를 받아 deepseek-v4.1-flash에서 네 라운드 모두 출력 한도까지 맴돌다 실패했다(재실행도 같음). 새 범용 Tool `DocumentCheckTool.diffFiles`(짝마다 기준 사본↔지금 문서 줄 단위 diff, `ignoreSections`, `{route: same|changed|unknown, changed, missing, text, message, warning}`). 새 step: 영향도 108(기준 명세 사본 쓰기, step08·38 뒤), 109·110(이어받기에서 사본 가져오기), 111·112(비교 → same/unknown이면 step78, changed면 step38), 설계 113·114(사본 쓰기, step12·37 뒤), 115·116(비교), 117(`containsValue`로 `${arrival.comment:}`가 비었는지 — 의견이 있으면 같아도 step37). step37·38의 instruction은 바뀐 줄(`${state.*Diff.text}`)과 결정만 준다. 사본이 없으면(`unknown`) 맞추지 않고 step09/step13 notes에 `warning`이 보인다. `SmRunService.carryOver`는 문서의 `{이름}.basis/` 폴더를 같은 실행에서 함께 옮긴다(`basisFolderName`). 테스트: `DocumentCheckToolTest`(+3), `SmKeepFixesTest`(맞춤 4건 고치고 5건 더함), `SmDecisionFlowTest`·`RequiredToolsTest`(경로), `SmRunServiceBasisTest`; 전체 437건 통과(`-Ddstone.ai.test.llmcall=false` — `conf/application.yml`이 `llmcall: true`라 덮어써야 각본 테스트가 돈다). 실제 LLM 3회 측정과 맴돈 기록 9건 분류는 `ai-engine-tuning.md` 같은 날짜 절. 원칙은 `ai-engine-agent-principles.md` 1장에 더했다. `name` 앞 번호는 기존 step과 겹치며 디자이너가 [저장] 때 다시 매긴다.

2026-12-10: Agent 정의 `model.softMaxTokens` 추가(`AgentDefinition.Model`, `AgentRegistry` 검증 — 1 이상, `maxTokens`보다 작게; `AgentExecutor.softMaxTokens`가 원래 상한(`maxTokens` 또는 `spring.ai.{provider}.chat.options.max-tokens`)보다 작을 때만 넘김). `RunawayRetryAdvisor`가 그 상한으로 라운드를 부르다 걸리면 원래 상한으로 다시 부른다. 판정·리뷰·검증·도우미·개발 Agent에 값을 넣고 patch 버전을 올렸다(1.4.1, 2.0.2, 3.1.1, 1.2.1, 2.15.1). 측정과 버린 대안은 `ai-engine-tuning.md` 같은 날짜 절. 전체 443건 통과.

2026-12-10: sm-workflow 3.6.0 — 고칠 수 있는 것만 고치게. REQ-20261209-001 검토용 분석에서 '변경 대상 고치기'(step106)가 "11줄을 10줄 안으로"를 받았는데 11줄 모두 실제로 바뀌는 곳이어서(모델도 추론에서 그렇게 결론 냄) 빠져나갈 길이 없었고, 네 라운드 모두 6만 토큰을 쓰고 실패했다(987초). step106에 onFailure가 없어 실행 전체가 FAILED. `KnowledgeImpactTool.knowledgeCheckTargets`는 줄 수 초과를 problems에서 빼고 `overLimit`·`notice`로 돌려준다. 기계 검사 뒤 고치기 step 6개(91, 106, 107, 52, 87, 58)를 점검: 52·87은 이미 "그래도 넘으면 더 줄이지 않고 답에 적는다"는 출구가 있었고, 91·107·58은 고칠 수 있는 문제만 넘긴다. 6개 모두 `onFailure`(고치기 전 상태로 이어 감)와 `saveError`(`specFixError`·`impactFixError`·`designFixError`·`devFixError`, 승인 화면 notes)를 달았다. 엔진은 예외(시스템 오류)는 onFailure로 보내지 않고, 폭주·계약 위반(업무 실패)만 보낸다. 원칙은 `ai-engine-agent-principles.md` 1장. 테스트: `KnowledgeImpactToolTest`(+1, 기존 1건 수정), `SmImpactJudgeTest`(+1, requiredWrites 위반으로 실패시켜 step99로 감); 전체 439건 통과. 12-01 이후 Windows 폭주 기록 10건 분류: 끝없는 일 4(3.5.0으로 해결), 답이 없는 일 2(이번), 망설임 4(다시 불러 회복), 바깥 원인 1.

2026-12-10: 결정·재개·되감기 응답의 500. `WorkFlowExecutionService.decide/resume/rewind`가 대기열에 넣은 객체를 그대로 돌려줬는데, 실행 스레드가 같은 컨텍스트 Map을 곧바로 고쳐서 컨트롤러가 응답을 만들다(`ConfigCallLog`의 `toString`, `pendingApproval`) `ConcurrentModificationException`이 났다. 결정은 이미 들어가 실행이 이어 도는데 화면은 실패를 받아 [결정 보내기]가 되살아났고, 사용자는 다시 눌러야 하나 헷갈렸다(REQ-20261209-001 검토용 분석, 12:32). 이제 세 메소드는 넣은 뒤 DB에서 새로 읽은 상태를 돌려준다(`afterEnqueue`). SM 실행 화면(`sm-run.js`)은 보내는 동안 단추를 "보내는 중…"으로 바꾸고 결정 선택을 막으며, 실패 응답을 받으면 단추를 되살리지 않고 실행 상태를 다시 읽는다(되감기도 같다). 같은 날 디자이너 저장으로 step `name` 순번이 세 자리로 바뀌어, `SmDecisionFlowTest`의 받는 곳 단정은 순번을 정규식(`\d+-`)으로 본다.

2026-12-09: sm-workflow 3.4.0 — Agent가 쓴 Markdown을 Tool이 데이터로 읽는 곳이 모델의 쓰는 버릇에 기대지 않게 했다. 사용자가 "모델을 바꾸면 산출물 모양이 바뀌는데 Tool이 모양을 고정으로 전제하지 않나"를 물어 sm-workflow의 TOOL step을 모두 훑었다. Agent의 자유 글을 Tool이 데이터로 읽는 곳은 `02.impact.md`의 `## 변경 대상` 표(step98)와 `## 참고 기능` 절(step46, 78) 둘뿐이고(나머지 Agent는 JSON 스키마로 답하고 문서는 `renderTemplate`이 그림), 둘 다 어긋나면 **실패 없이** 조용히 비거나 값이 엉뚱한 칸에 들어갔다(step98이 `optional: true`와 칸 순서 `keys`). 고친 것: `FileTool.readMarkdownSection`은 글자가 같은 제목이 없으면 꾸밈(번호·강조·끝 괄호·콜론)을 뗀 모양으로 한 번 더 찾는다(`readMarkdownTable`도 이것으로 제목을 찾음). `DocumentTool.readMarkdownTable`은 `keys`(칸 순서)를 없애고 `columns`(키 → 머리줄 이름)로 바꿨다. 약속한 칸이 없으면 실패하고 어느 칸이 없는지와 머리줄을 알려 준다. step98은 `optional`을 뗐고, 실패하면 새 step107(`document-revise-agent`, 결정마다 1번)이 이유와 약속한 머리줄을 받아 표를 옮겨 쓰며, 그래도 못 읽으면 영향도 승인에 이유가 보인다. 실측: 지금까지 실제 모델이 쓴 `02.impact.md` 65개 중 표가 있는 33개를 예전·새 방식으로 읽어 33개 모두 같은 값(회귀 없음, 32개는 표가 생기기 전 판). 같은 33개를 모델이 흔히 바꾸는 모양 다섯 가지(제목 번호, 제목 강조, 제목 끝 괄호, 칸 순서, 칸 하나 더함)로 바꿨을 때 예전 방식은 다섯 가지 모두 33개 전부 조용히 빔·어긋남, 새 방식은 전부 맞게 읽음. 이름 자체가 다른 두 가지(`## 변경 대상 목록`, 머리줄 '대상'→'이름')는 새 방식이 33개 모두 실패로 알려 step107로 간다(예전은 제목이 다르면 조용히 빔, 칸 이름만 다르면 순서로 맞게 읽었음 — 이것은 다시 쓰기 한 번을 더 쓰는 대신 어긋남을 숨기지 않는 쪽을 골랐다). 테스트: `FileToolReadTest`(꾸민 제목), `DocumentToolTest`(머리줄 이름, 없는 칸), `SmImpactJudgeTest`(다시 쓰기 한 번 뒤 다시 읽기, 두 번째는 승인으로). 실제 LLM으로 step107을 돌려 보지는 않았다. `name` 앞 번호는 27부터 1씩 밀렸다.
2026-12-07: sm-workflow 3.1.0, `sm-developer-agent` 2.15.0, `sm-auto-fix-agent` 2.10.0 — JSP 컴파일 확인(`compileJsp`). 실행 `9cef4427`(testApp 답변형 게시판, 기본 검증 재개발 3번, 약 1시간)에서 재개발 2번째가 `replyBoardView.jsp`의 스크립틀릿이 요청 속성 `result`를 선언 없이 Java 변수로 써서 `JasperException: result cannot be resolved to a variable`이 났다. 기본 검증의 `compileJava`는 `.java`만 보므로 "컴파일 통과"였고, 사람이 화면을 열어서야 드러났다(첫 재개발 의견도 원인 확인 없이 추측한 이스케이프 수정이었다). `JspCompileTool`(범용): 웹 루트의 글자 파일만 작업 폴더로 복사하고 변경 파일을 덮은 뒤, `compile_lib_dirs`(프로젝트 관리의 서버 제공 jar 폴더)의 Tomcat Jasper `JspC`를 따로 만든 클래스로더에서 돌린다. JspC는 Ant(`Task`, `BuildException`)와 Tomcat bin의 `tomcat-juli.jar`(로깅)를 필요로 하는데 Tomcat lib에 없어서, 이 둘만 엔진에서 가져오게 했다(pom에 `org.apache.ant:ant` 1.10.15 추가). 줄 번호가 든 오류는 예외가 아니라 JULI 로그(`org.apache.jasper`)로 나와서 도는 동안 모아 요약·본문·Stacktrace의 중복을 걷어 냈다. 처음 만든 판은 JspC가 `/`로 시작하는 경로를 절대경로로 보고 "파일이 없다"는 오류를 로그로만 내서 **가짜 통과**가 났다 — 그래서 오류가 없어도 JSP 수만큼 `.class`가 만들어졌는지 확인하고, 바뀐 JSP가 없으면 웹 루트를 찾기 전에 통과시킨다(웹 프로젝트가 아니어도 step이 막히지 않게). 테스트 `JspCompileToolTest`(5, Tomcat lib가 없으면 건너뜀), `SmCompileCheckTest`는 step18 → step96 → step53으로 고쳤다. 전체 `mvn test` 414건 통과(실패 0, 건너뜀 37). 실제 LLM으로 Workflow를 돌려 보지는 않았다. step96·97의 이름 앞 순번(49, 70)은 기존 step과 겹치며 디자이너가 [저장] 때 다시 매긴다.
2026-12-04: sm-workflow 3.0.1, `sm-verifier-agent` 3.1.0. Run `b0d75293`: every behavior was BLOCKED (test server answered 500), routing correctly went to the developer approval (step19), but the approval notes showed nothing about verification, so rework was chosen again and again and the developer Agent had nothing to fix. The verifier now answers `environmentProblem`; step19 and step69 notes show it and `serverError`. Routing is unchanged (the human decides). Not run with a real model.

2026-12-04: sm-workflow 3.0.0 — requirement spec (user approved the plan's decisions 1/2/4, applied directly to sm-workflow instead of a separate v2). `sm-requirement-analyze-agent` 3.0.0 answers a JSON spec (requests R, screens S + controls, behaviors B with basis 명시/함축/추정 and check, questions Q with default), no tools, preload Skill `spec-checklist`; it also does every revision (step27/39/84/91 pass `previous`) because `document-revise-agent` appends a 수정 이력 section that would break JSON. New steps step88 writeJson `01.customer_requirement.json` → step89 checkData (unique/allIn both ways) → step90 routeValue → step91 fix (limit 1 per decision) → step92 renderTemplate `01.customer_requirement.md` → step93 filterList (not 명시) → step94 renderTemplate `specDigest` → step04; step95 readJson for carry-over (`carry-over-documents` now `01.customer_requirement.json, 02.impact.md`; old .md carry-over is not read). Spec approval merged into step09 (notes show 함축·추정 behaviors, questions, leftover ID problems). Reviewer 2.0.0 (meaning only, reasoning low), impact 2.7.0 (구분 신규/변경/재사용·연결/해당 없음 per request item, behavior ID columns), architect 2.9.0 (per B-ID design + '행동별 확인 방법'), verifier 3.0.0 (scenario id = B-ID). Engine M1: `model.maxTokens`, `RUNAWAY` log of discarded rounds, Korean-answer line in `EnginePrompt.COMMON`. New generic stepOnly `DocumentTool` (`writeJson`/`readJson`/`renderTemplate`, `MarkdownTemplate` mustache subset). Also fixed `SmCompileCheckTest` expecting step86 after step53 (stale since 8584ebdc). Real-model check (qwen3.8-27b, meeting-room request): valid JSON first try in 43 s, 24 behaviors / 8 questions, covering the earlier rework comments.

2026-11-20: `pilot-workflow` + 12 `agents/pilot/**` deleted (user decision; design notes live in git history, the old `ai-engine-pilot-workflow.md` was removed). sm-workflow 2.0.0 (decision record, revise Agent, Skills) — see `ai-engine-features.md` "Agent reliability pass" and `ai-engine-dataflow.md` "Decision record".


2026-11-23: TOOL step `routes` (user: a file that is missing on the first run is a normal flow, it should not be logged as a failure). The Tool's scalar result picks the route (`ToolStepExecutor.succeeded()`; value not in `routes` → step failure → `onFailure`). Registry `checkToolRoutes` (≥1 route, no `next`, no `forEach`); `receiversOf()` follows TOOL routes; designer: TOOL edges can be `routes` (no mixing with `next`, last route removed → key removed). No new Tool: the existing `FileTool.isFileExist` (true/false) is used — its description was fixed (it said "저장"). sm-workflow 2.4.1: step07/step11 `readFileLines` + `onFailure` → `isFileExist` + `routes: {"true", "false"}` + `onFailure: FAIL`. Tests: `SmKeepFixesTest` (missing file → history success, result `false`), `DefinitionReloadTest` (`next` + `routes` rejected); full suite 247 run, 0 failures. Other success/failure-as-branch steps (`countUp` step31, `containsValue`) left as they are.

2026-11-24: the rest of the success/failure-as-branch steps (user: some TOOL steps in sm-workflow show '실패' that are not failures). `DataTool.containsValue` now returns `true`/`false` (was `{success, message}`); `countUp` returns `{route: within|over, count, scope, message}` (no `success`). `ToolStepExecutor.succeeded()`: when the output is a map, `routes` pick by its `route` field (same shape as ROUTER `{route, reason}`). sm-workflow 2.6.1: step30/step36 `routes: {"true", "false"}`, step31 `routes: {within, over}`, all keep `onFailure: step19` for real Tool errors; layout keys `|next|` → `|route|…`. `SmVerifyLoopTest` asserts history `success` for step30 (environment), step31 (limit used up), step36 (no FAIL). Full suite with `-Ddstone.ai.test.llmcall=false`: 259 run, 3 failures, all in `SmDecisionFlowTest` and pre-existing (expected step names without the `NN-` prefix). Left as failures on purpose: step18 compile error, step29 sandbox boot, step28 missing 프로젝트ID (auto verification not done — reason goes to the approval).

2026-11-25: sm-workflow 2.8.2 — verification level names renamed for first-time users (user: "기동만 확인"/"컴파일만" are developer jargon; chose scheme B): `승인(개발진행, 전체 확인)` / `간이 확인` / `최소 확인` (were `승인(개발진행)` / `기동만 확인` / `컴파일만`). New generic `approval.hints` (decision name → text, `ApprovalStepDefinition.Approval.hints`, registry rejects keys not in routes, `PendingApproval.hints`) shown as a tooltip on the decision row in the approval list (`workflow-admin.js`, dotted underline `.has-hint`). Names are also routing keys (step13 routes, step43/44 `expected`), so a run already waiting at step13 with an old name needs re-deciding. Tests: `SmVerifyLoopTest` renamed, `SampleApprovalRoutesLoopTest` checks hints.
2026-11-24: sm-workflow 2.7.0 — verification level chosen at design approval (user: "너무 확실해서 격리/테스트서버테스트를 진행하지 않아도 되는 요청건은 skip"; re-runs go to screen verification). step13 routes `승인(개발진행, 기동만 확인)` / `승인(개발진행, 컴파일만)` → step14. step28 → step42 `countUp(previous verifyRound, max 1)` (within = first verification) → step43/44 `containsValue(designApproval.decision)` → compile-only to step19, start-only to step45 (`startSandboxServer`, next step19, onFailure step30), else step41. The branch sits after step28 because nothing may go between step29 and step35 (server hand-over is one step). Human decides, not the model (run daa7c276: the verifier had marked a broken popup PASS). `sm-architect-agent` 2.2.0 writes a `검증 방법 제안` section. A compile failure that went to step19 and came back still counts as first (nothing was verified). Tests: `SmVerifyLoopTest` (+4).


2026-11-24: Step snapshot + eval case maker (user: "진행 기록에 [Agent 평가추가] 버튼을 두어 자동으로 등록"). The hard part of a case is the work folder as it was at that step (later steps change the same files; `AI_WORKFLOW_EXECUTION_FILE` keeps paths only). New `runtime.workflow.snapshot.StepSnapshotRecorder`: `WorkFlowExecutor.call()` → `runSnapshotted()` wraps non-forEach AGENT/SUPERVISOR steps (`beginStep`/`endStep`), `run()` saves `_start` (Workflow input) when `currentIndex == 0` and none exists, `WorkFlowFileRecorder.missingBefore/record` → `beforeTool` (first-touch copy) / `afterTool` (tool counts, written set). Layout `{root}/{workflowId}/{executionId}/{stepId}-{round}/` (input/output/tools/manifest.json, `inputs/{key}/` whole input dirs under `max-dir-bytes/files`, `files/before|after`); retention sweep once a day on execution start. `runtime.eval.EvalCaseBuilder` + `EvalController /api/ai/eval/drafts/{snapshots,step,execution,preview,save}` (save admin-only, refuses existing id): input paths → `${workDir}`/`${requestDir}`, project `sourceDir` → `${param.sourceDir}`, project id → `${param.projectId}`, long/multi-line values → `input/{key}.txt` + `${fixture:}`; preview overlays `files/after` (Workflow: current request folder) and scores with the snapshot answer/tool counts (http/dbQuery and Workflow toolUsed = not previewed). Workflow case without `_start` (older runs): current folder minus files this execution created (+ warning for modified originals). `EvalWorkspace.fill(…, strict=false)` for work/ files and `${fixture:}` text so target-app EL like `${param.id}` no longer fails a case. UI `assets/js/eval-case-maker.js` + `css/eval-case-maker.css` (symptom → where → shape; A…B + "one item"/"same line" builds the regex; "▶ 읽어 보면" sentence; basic ✓ / core ✗ verdicts). Tests: `EvalCaseBuilderTest` (4); full suite 270 run, 0 failures; dialog driven in headless Chromium with a stubbed API (no live engine run).

2026-11-23: test server hand-off (user: step29 too slow; "작업이 끝나면 성공이건 실패건 서버는 down"). Measured on run 6d1784d8: each verify round booted the sandbox twice — step29 TOOL (88 s / 99 s) then `sm-verifier-agent`'s own `startSandboxServer` in step35 (105 s / 107 s), because the server died with step29. Now `TestServerTool.stepEnded()` keeps a server one more step (`carried`), `start()` returns it as-is when `canReuse` (same execution, different step, same kind, same `fingerprintOf` = input paths + size/mtime of overlay tree, DDL, delete list, process alive), otherwise stops and boots anew; the step that took it over stops it at its end. New `StepEndListener.executionLeft()` (default no-op) is called from `WorkFlowExecutor.run()`'s outer `finally` (END, FAIL, exception, approval wait, pause) and stops every server of that execution; `EvalRunner` calls it too. Tests: `TestServerCarryTest` (no real server; package-private `track`/`isRunning`); full suite 251 run, 0 failures. Not yet measured live.

2026-11-23: sm-workflow 2.5.0 after diagnosing run 6d1784d8 (verify round 6–7 min re-checking all 9 criteria; second auto-fix spent 17.6 min on an upload-image 404 that was an environment gap — the app stores uploads outside the webapp and the real server exposes `/Upload` through a web-server setting the sandbox lacks — and ended with `finishReason=LENGTH`, 152k output tokens, no files written). (1-a) project management field "시험 서버 정적 경로" (`TEST_STATIC_PATHS`, `/url=folder` lines, `ProjectStore.parseStaticPaths`), `TestServerTool.addStaticContexts` writes `conf/Catalina/localhost/{name}.xml` (source-internal folders mapped to the sandbox copy). (1-b) `startSandboxServer` message ends with "원래 환경과 다른 점"; new Skill `sm/test-environment` preloaded by `sm-verifier-agent` 1.2.0 (+`isFileExist`) and `sm-auto-fix-agent` 1.2.0: environment gaps → BLOCKED / not fixed. (2-a) new generic stepOnly Tool `FileSetTool.fileChanges` (content-hash snapshot diff) + step40 before step29 (not between 29 and 35: hand-off lasts one step), verifier gets `previous` + `changes` and re-checks deeply only FAIL/BLOCKED, changed-criteria and criteria whose files changed. Tests: `FileSetToolChangesTest`, `ProjectStaticPathsTest`, `TestServerToolTest` static contexts; full suite 256 run, 0 failures. testApp project row: test account was already `admin`; static path `/Upload=D:/AppHome/testApp/uploadData/GX_CMS4_PRD/Upload` set. Not measured live yet (Windows instance needs rebuild/restart); no eval case created (eval cases live only in temp/ since product hygiene).
2026-11-24: sm-workflow 2.6.0 after an outside review of the sm definitions (three online AI reviews, checked against engine code). `sm-requirement-analyze-reviewer-agent` 1.3.0 returns only `{pass, reason}` and no longer edits `01.customer_requirement.md` (re-review failed to find the '대기' cell it had already rewritten, and appended '점검 사유' sections leaked into the impact/design input); `sm-requirement-analyze-agent` 2.0.2 drops the `상태(대기)` column; step05 no longer passes `base_dir`. New step41 (readFile `03-1.design.md`) between step28 and step40, so step35 gets the design after auto-fix (step34) / troubleshooter (step24) edits instead of the copy read in step32/step22. `revision` state comment fixed. Review claims rejected after checking: step30 reading `sandboxCheck.cause` works (a failed Tool step still saves its output); step16 `saveError: compileError` is intentional (success stores null and clears it); Ollama `num_ctx` not relevant (provider is OpenRouter).
2026-11-24 (same day): checked the local run history (7 sm-workflow runs, 2026-11-20..23) before deciding three review follow-ups. All 26 compile checks passed; all 6 developer outputs with `pending > 0` were DB-only items ("DDL/menu INSERT must be applied by a person"), none was unwritten code; `notApplied` was always empty and no before-mismatch was recorded. So: no design sync for first-development compile fixes, no "skip auto-verify when pending" route (it would have skipped the verification that found real bugs in 6d1784d8), no design-lint for now. Done instead: `sm-developer-agent` 2.3.0 marks DB-only items '완료' with "DB 반영 필요(03-3)" when the SQL is in `03-3.ddl(데이터베이스).md` (still '보류' if not); testApp Skill `gnx-crud-screen` gained "팝업 저장과 세션 값" (popup form ajaxForm multipart + VO binding vs grid `@RequestBody` models → 415 when mixed; session values filled in the Controller; MemberController upload rewrites the session `mb_id`, do not copy it) and "그리드 체크박스" (no checkbox grid in the source; `selectable` adds no checkbox column), all checked against the testApp source. Not measured with a real LLM run yet.

2026-11-27: 호출 구조 정리 1단계(사용자: "sm-workflow 호출구조가 너무 복잡하고 역추적이 힘들다"). ① 엔진: `AI_WORKFLOW_EXECUTION_STEP_HISTORY`에 `ARRIVED_FROM`·`ARRIVED_VIA`를 더했다. `WorkFlowExecutor`가 다음 step을 정한 뒤 `WorkFlowContext.setArrivedFrom(step, via)`로 컨텍스트에 적고(via = 고른 route 이름, 실패면 `onFailure`, next면 null), 다음 step의 이력 행에 함께 남긴다. 컨텍스트에 두므로 승인 대기·일시정지·재시작 뒤에도 이어진다. 되감기는 `via=rewind`. 진행 기록 화면이 줄마다 "← 앞 step · 길"을 보인다. 기존 DB는 `02-create-table-postgresql-dstone-ai.sql`의 `ALTER … ADD COLUMN IF NOT EXISTS` 두 줄을 사람이 반영한다. ② 디자이너 순번: `flowOrderSteps`가 onFailure부터 깊이 우선으로 따라가 실패 경로가 앞 번호를 받았다(`58-영향도 분석`, `52-아키텍처 설계`). 이제 첫 step에서의 거리로 되돌아가는 화살표를 빼고, 들어오는 화살표가 다 끝난 step만 차례를 받으며, 첫 갈래(routes 첫째·next)를 끝까지 먼저 따라간다. 정상 흐름이 앞 번호, 곁가지가 뒤 번호를 받는다. ③ sm-workflow 2.9.1: step47(요청서 `## 프로젝트ID` 다시 읽기)을 지웠다. 2.9.0부터 step02가 같은 값을 필수로 읽어 중복이었다. 이름 순번을 ②의 규칙으로 다시 매겼고, 헤더 주석을 "흐름 한눈에 보기 + 현재 규칙"으로 줄였다. 헤더에서 뺀 근거: 참고 기능(2.8.0)은 보내는 쪽과 받는 쪽을 다른 기능에서 가져온 실행 0bc967d2와 프로젝트 관례를 모르고 새로 지은 실행 9dc51bb8 때문에 생겼다. 보류 재호출에서 사람·DB 반영이 필요한 보류를 세지 않는 것(2.8.1)은 실행 55b0be49 때문이다. 전문가 해결 경로(sm-troubleshooter-agent)는 2.9.0에서 없앴다. 다음 단계(판정 전용 step을 엔진의 횟수 제한·값 분기로 흡수, 문서 다시 읽기 통합, 수정 경로 허브)는 흐름이 바뀌므로 평가 기준선을 뜬 뒤에 한다.

2026-11-27(같은 날): 관측 보강, sm-workflow 2.10.0(사용자: Sonnet이 제안한 성능 향상 네 가지를 모두 진행). 실행 0fb4c669에서 회의실 테이블이 0건(DDL 문서의 INSERT 미반영)인데 DDL 확인이 "모두 있습니다"로 통과했고, 사람이 알린 "목록이 노출되지 않음"이 결정 기록 속에 묻혀 검증에서 따로 확인되지 않았으며, 재개발은 틀린 수정 이력을 믿고 엉뚱한 곳을 쫓았다. ① 평가 기준선: step35-9·step17-7 사례 초안과 미리 채점(`ai-engine-tuning.md`). ② `DdlCheckTool`: INSERT 행을 기본키(없으면 리터럴 컬럼 전부)로 `SELECT COUNT(*)`해 `missingRows`로 알린다. 첫 컬럼만 보면 `tbsy_resource(mb_id='PRD', …)`처럼 다른 행과 맞아 버려서 기본키로 찾는다. ③ `sm-verifier-agent` 2.2.0: `reported` 입력과 "사람이 알린 오류:" 기준, 목록 기준은 행이 보여야 PASS. ④ `FileSetTool.fileChanges(copyDir)` + `LineDiff`: 지난 내용 사본과 비교한 unified diff. step40이 작업 폴더 밖 `${input}/.work-copy/${state.now}`에 사본을 두고, `sm-developer-agent` 2.6.0·`sm-auto-fix-agent` 2.2.0이 `recent_changes`로 받는다. 대역 모드(`-Ddstone.ai.test.llmcall=false`)로 sm 테스트를 돌리다 이름을 글자 그대로 비교하던 기대값(예전 순번)을 고쳤다. `SmDecisionFlowTest`의 전문가 해결 테스트는 2.9.0에서 없앤 step24를 시험해 실패해서 지웠다(사용자 결정).

2026-11-27(같은 날): 노드 줄이기, sm-workflow 2.11.0(58 → 48개, 사용자: "성능을 하향시키지 않고 step 노드를 줄이는 방법" → "모두 진행"). 판정만 하던 TOOL step을 엔진 기능으로 옮겼고 Agent 호출과 Agent가 받는 내용은 그대로다. ① 엔진 `limit`(AGENT·TOOL, `StepLimit {max, scope, over}`): 실행 전에 `DataLogic.countUp` 규칙으로 세고 넘으면 실행하지 않고 `over`로(이력에 성공 한 줄, 다음 step은 `via=limit`, 센 값은 컨텍스트 `limits`, 되감기 clearState 때 구간 것을 지움). step31·42·51·55·56(`countUp`)이 없어지고 한도는 고리의 첫 step(step32·43·52·57·58)으로. 57·58을 개발 step17로 합치는 안은 버렸다: 한도를 걸 "그 경로에만 있는 step"이 57·58이라 둘 다 할 수 없고(처음 제안의 -11은 2개를 두 번 센 것), 합치면 묵은 지적이 새 개발에 섞인다(실행 55b0be49). ② `settings.startTime {save, format}`: step00(`getToDate`) 없음. ③ 범용 Tool `routeValue`: 검증 수준 분기 step43·44 → step43 하나(routes 순서는 전체 확인 먼저, 디자이너 순번 때문). ④ `readFiles` 항목 `{path, name, maxChars, required}`: 설계서·목록 읽기 짝(14·15, 20·21, 32·33)과 step41을 하나로, `state.design`/`taskitems` → `state.docs.design`/`docs.taskitems`. step41은 예전처럼 목록이 없어도 넘어가게 목록을 required로 두지 않았다. 디자이너: "한도 초과" 화살표(`limitOver`), 설정 칸 `limit.*`, 흐름 순서에 `limit.over` 포함. 새 샘플 `sample-step-limit`(LLM 없음)와 테스트, `FileSetToolReadFilesTest`. 대역 모드 sm 테스트 47건과 전체 324건 통과, 디자이너 순번이 정의 이름과 48개 모두 일치.

2026-11-27(같은 날): sm-workflow 2.12.0 문서 크기 상한(실행 b11370e5: 설계서 65,209자가 설계 승인 뒤 step14의 6만 자에 걸려 FAILED). 사용자 결정: 설계서 상한 10만 자(150,000 제안보다 낮춤), 태스크별 분할 개발은 하지 않음(수정·재개발 때 태스크 사이 결합 위험). `FileTool.readWholeFile`로 `readFiles`의 `maxChars`를 `max-result-chars`에서 풀었고(LLM이 부르는 `readFile`은 그대로), `checkDocuments`에 `sizeLimits`를 더했다. step14 실패 → step13.

2026-11-27(같은 날): sm-workflow 2.14.0 검증 결과 누적(실행 5def8189, 사용자: "한 가지만 지적하고 [재개발]을 선택했는데 전체를 다시 개발하는 듯하다" → 제안 1·2 진행). 개발은 파일 하나(41초)였고 비용은 검증이었다(101라운드, 누적 입력 642만 토큰, Tool 한도 120 소진). 원인은 직전 회차가 기준 2건만 답해 `state.verification`의 지난 결과가 덮어써진 것. 범용 Tool `mergeByKey`, step62(누적)·step63(비우기), `sm-verifier-agent` 2.3.0(기준 id, 확인 순서, 이번에 본 것만 답), `sm-auto-fix-agent` 2.3.0(carried FAIL은 먼저 확인). 같은 실행에서 본 BLOCKED 오판(원인 코드를 찾고도 BLOCKED)과 [재개발(알린 오류만)] 선택지는 하지 않았다. LLM으로 하는 효과 측정(토큰·시간 전후 비교)은 아직 없다.

2026-11-28: sm-workflow 2.15.0 프로젝트 Skill을 현재 프로젝트 것만(사용자: "projects/**를 선택하면 해당 프로젝트의 skill만 자동 등록" → 1단계만 진행). `skills.allowed`의 폴더 지정에 `${input.…}`을 쓸 수 있게 하고(`SkillRegistry.resolveEntries`), sm Agent와 `document-revise-agent`는 `projects/${input.project_id}/**`로 바꿨다. Agent step의 `with`에 `project_id`를 더했다. `project_id`가 없는 호출(예전 평가 사례 등)에는 프로젝트 Skill이 후보에 없다. 다른 프로젝트의 Skill을 골라 참고하게 하는 2단계(프로젝트 설정에 등록)는 하지 않았다.

2026-11-28: 개발·자동 수정에 올린 문서 Tool, testApp Skill 보강(실행 5def8189, 사용자: "kendo rag문서를 충분히 활용하고 있나" → 제안 1·2 진행). 이 실행에서 문서 검색은 설계 Agent의 2회(DatePicker, Grid)뿐이었고, 사람이 처음 알린 오류(시간 목록 undefined)는 검색하지 않은 DropDownList 설정이었다. `sm-developer-agent`·`sm-auto-fix-agent`에 `knowledgeSearchDocs`·`knowledgeGetChunks`를 주고, `gnx-crud-screen`에 "bmap 값 꺼내기"(NULL → 빈 문자열)와 "드롭다운과 그리드 template" 절을 더했다. 효과는 아직 측정하지 않았다. 재개발·자동 수정에서 Agent가 프로젝트 Skill을 부르지 않는 문제는 남아 있다.

2026-11-28: sm-workflow 2.16.0 검증 낭비 줄이기와 재개발 검증 수준(실행 5def8189, 사용자: 제안 A~D 적용). 동작 검증이 24분(8회)으로 가장 컸고, 누적 결과가 빈 회차는 알린 오류보다 다른 기준을 먼저 보다 Tool 한도를 썼으며, 자동 수정은 재현 없이 끝나 같은 줄이 다시 실패했다. A·B `sm-verifier-agent` 2.5.0(알린 오류를 항상 먼저, 바뀐 파일과 무관한 지난 PASS는 열지 않음. 함께 쓰는 파일이 바뀌면 그것을 쓰는 기준은 본다), C `sm-auto-fix-agent` 2.6.0(실패한 값 확인, 같은 원인 함께 수정, 같은 데이터로 재현), D 개발 승인에 `재개발(간이 확인)`·`재개발(최소 확인)`(step43이 개발 승인 선택, step64가 설계 승인 선택. 한도 scope를 결정 기록으로). 효과는 아직 평가 사례로 비교하지 않았다. 검증 스크립트 재실행(E)은 하지 않았다.

2026-11-28: `sm-verifier-agent` 2.6.0, BLOCKED의 이유와 해결 방법(사용자: "왜 PASS가 아닌 BLOCKED인지, 해결방법도 함께 표시되었으면"). 시나리오에 `blockedReason`·`remedy`(선택 필드, BLOCKED일 때만)를 더했다. `mergeByKey`가 쌓는 누적 결과에도 같이 남는다. 실제 LLM이 채우는지는 아직 확인하지 않았다.

2026-11-28: sm-workflow 2.17.0 검증이 본 것을 믿을 수 있게(실행 5def8189, 사용자: 제안 1~7 적용). 06시대 검증은 첫 화면에서 메뉴로 들어가 확인창을 처리했는데, 07:18·08:02·08:10 검증은 안쪽 화면 주소를 바로 열었다. 팝업 틀의 초기화 스크립트가 바깥 창 함수를 찾다 오류가 나 화면 스크립트가 연결되지 않았다고 판단되며(코드와 로그 대조, 직접 재현은 안 함), 검증과 자동 수정은 이를 "확인창이 자동으로 닫힌다"는 환경 차이로 보았다. 또 응답 본문의 스크립트만 보고 PASS를 낸 기준이 있었고, 개발 Agent는 검증 결과를 받지 않았으며, 알린 오류 여러 건이 같은 id였다. (1) 프로젝트 설정 `TEST_ENTRY_GUIDE`를 `startTestServer` 결과에 실음 (2)(3) Skill `browser-testing`·`test-environment` (4)(7) `sm-verifier-agent` 2.7.0 (5) step17·57·58에 `verification` (6) `sm-developer-agent` 2.9.0 `reportedFixes`. `sm-auto-fix-agent` 2.7.0은 받는 Skill이 바뀌어 버전만 올림. 효과는 아직 평가 사례로 비교하지 않았다. 제안 8(troubleshooting의 거절 사유 표시·권한 검사)은 사례로 필요성을 확인한 뒤로 미뤘다.

2026-11-28: 프로젝트 Skill에 `preload: true`(사용자: 프로젝트 관리와 프로젝트 Skill이 겹친다, Skill을 작업 뒤에 읽는 문제). 같은 날 넣은 `TEST_ENTRY_GUIDE` 칸을 되돌리고 개발 DB 컬럼도 지웠다. 실행 5def8189에서 개발(07:59)은 27번 호출 중 26번째, 검증은 168번 중 89번째와 75번 중 75번째에 프로젝트 Skill을 읽었고, kendo 문서 묶음은 설계에서만 2회 검색됐다. `preload: true`인 Skill은 후보로 받는 Agent의 시스템 프롬프트에 붙고 Skill Tool 목록에서 빠진다(`SkillRegistry.filter`, `AgentExecutor.preloadedSkills`). testApp은 `testapp-basics`(화면 들어가는 법, 묶음 kendo와 검색 시점)를 새로 두고, `source-investigation`·`troubleshooting`에 문서 묶음 쓰는 법을 더했다. Agent 5개 버전 올림. 검색이 실제로 일어나는지와 결과가 나아지는지는 아직 재지 않았다.

2026-11-28: sm-workflow 2.18.0 수정 없는 재개발 잡기(실행 5def8189, 사용자: 설계 1 적용). 07:17과 09:08 재개발이 코드를 하나도 바꾸지 않고 "이미 구현됨"으로 끝났고, 안내문(2.9.0 규칙)으로는 막지 못했다. 09:08에는 넘겨받은 지난 PASS가 그 판단을 거들었다. `fileChanges`에 `route`, `filterList`에 `whereNot`을 더하고 step65·70·66·67·68·69를 넣었다. `sm-developer-agent` 2.11.0은 PASS가 아닌 검증 결과만 받는다. 실제 LLM 실행으로는 아직 확인하지 않았다.

2026-11-28: 개발 결과 받기의 로컬 맵핑 화면 다시 만듦(사용자: 직관적이지 않다). 경로 입력과 별칭 칸을 없애고 `프로젝트 폴더 하나`/`폴더별로` 중에서 고른다. 폴더별 목록은 생성 파일의 공통 폴더에서 갈라지는 지점으로 만들고(`groupsOf`), 고른 폴더가 맞는지와 미리보기를 바로 보인다. 저장 형식(`prefix`, `handle`)은 그대로다. 받기 스크립트가 없어도 실행 상세는 보인다(Eclipse가 새 js를 `target/classes`에 복사하지 않아 상세 조회 전체가 실패한 일).

2026-11-28: sm-workflow 2.20.0 개발 결과 받기(사용자 제안: `재개발(서버 없이)` 결과를 로컬에서 바로 확인). 승인 step에 범용 키 `approval.deliverable`, API `…/deliverable`·`…/deliverable/zip`, 화면 `workflow-deliverable.js`(ZIP, 로컬 맵핑, 비교 후 반영, 백업 ZIP). step19에 적용. 테스트 `SmDeliverableTest`, 화면은 헤드리스 Chromium에서 폴더 선택을 OPFS로 바꿔 확인(실제 폴더 선택 창과 권한 창은 미확인). 시험할 때 주의: Playwright의 시크릿 컨텍스트에서는 IndexedDB의 OPFS 핸들을 읽다가 브라우저가 꺼져 `launchPersistentContext`로 돌렸다.

2026-11-28: sm-workflow 2.19.0 재개발 선택지 이름과 테스트 서버 주소(실행 5def8189, 사용자 결정). `재개발`/`재개발(간이 확인)`/`재개발(최소 확인)`을 `재개발(자동 검증)`/`재개발(직접 확인)`/`재개발(서버 없이)`로 바꿨다. "간이 확인"이 대충 본다는 말로 읽혀 직접 확인용이라는 것이 묻혔고, "최소 확인"을 고른 회차는 고친 코드가 서버에 없는데 화면이 안 바뀐다고 보게 됐다. 승인 step에 범용 키 `approval.links`(표시 이름 → 표현식, http·https만)를 더해 개발 승인 화면에 `serverCheck.url`을 보인다. 설계 승인의 선택지 이름은 그대로다. 남은 것: 직접 확인에서 기동에 실패해 자동 수정을 거치면 다음 확인은 자동 검증(step43 한도 초과 → step41)이다.

2026-11-28: sm-workflow 2.21.0 "눌러도 반응 없음"을 추측으로 고치지 않게(실행 42359899, 사용자: 제안 1~3 적용). 삭제 버튼을 세 번 고쳤지만 모두 불리지 않는 함수 안(확인창)이었다. 원인은 Kendo 그리드에서 command 이름 `destroy`는 class가 `k-grid-delete`인데 사용자 `click`은 `a.k-grid-destroy`에 연결하는 것(라이브러리 코드로 확인, 화면 재현은 안 함). Agent의 `searchInFiles`는 1MB 넘는 `kendo.all.min.js`를 말없이 건너뛰고 긴 줄은 앞 200자만 보여 줘 근거를 볼 수 없었다. (1) `searchInFiles`: 긴 줄은 일치한 곳 주변(곳마다 앞 120·뒤 200자, 줄마다 5곳), 건너뛴 파일은 `skippedLargeFiles`, 파일 지정 시 10MB. 실제 `kendo.grid.min.js`에서 연결 선택자와 기본 class가 보이는 것을 확인. (2) `troubleshooting` Skill 6절. (3) `sm-developer-agent` 2.12.0 출력 `unresolved`, 범용 키 `approval.notes`, step19에 적용. `sm-auto-fix-agent` 2.8.1(버전만). `mvn test` 342건 통과(실패 0, 건너뜀 33). 실제 LLM이 이 변경으로 원인을 찾는지는 아직 평가하지 않았다. 프로젝트 Skill에는 일부러 Kendo 함정을 적지 않았다(범용 변경만으로 찾는지 보려는 것). 같은 실행에서 확인했지만 고치지 않은 것: MCP 요청 제한 20초, 테스트 서버 context reload 뒤 DB 드라이버 클래스로더, `WEB-INF` JSP 수정에도 reload.

2026-11-28: sm-workflow 2.22.0 검증 수준을 둘로(사용자 지시). 설계 승인 `전체 확인`→`서버 검증`, `최소 확인`→`기본 검증`, `간이 확인` 삭제. 개발 승인 `재개발(자동 검증)`→`재개발(서버 검증)`, `재개발(서버 없이)`→`재개발(기본 검증)`, `재개발(직접 확인)` 삭제. 서버 기동만 보던 step45를 없애고 이름 앞 번호를 당겼다. 안내문(hints)을 다시 썼고 `sm-architect-agent` 2.7.0은 둘 중 하나를 제안한다(화면 없는 배치·연동·쿼리 변경은 서버 검증). 옛 이름으로 결정해 둔 진행 중 실행은 step43·64가 값을 몰라 onFailure(step41 서버 검증)로 간다.

2026-11-29: 테스트 환경 결함 셋(실행 42359899, 사용자: "모두 진행해"). ① context reload 뒤 `NoClassDefFoundError`(`com/mysql/cj/result/SqlDateValueFactory`): 테스트 드라이버가 물리 연결을 웹앱 클래스로더의 JDBC 드라이버로 열어, 로더가 멈추면 늦게 읽는 클래스를 못 읽었다. `Holder.driverLoader`가 웹앱 로더의 경로로 별도 로더를 만들어 쓴다(연결을 새로 열면 커밋하지 않은 테스트 데이터가 사라져 이 방식). 실제 Tomcat 9에서 MySQL 8.0.33과 log4jdbc(+logback)로 전후 비교. log4jdbc의 로깅은 별도 로더에서 따로 초기화된다. ② `WEB-INF` 아래 JSP 계열만 바뀌면 reload하지 않는다(`TestServerTool.needsReload`). ③ MCP 정의 `requestTimeoutSeconds`(browser 90). 기본 20초에서는 `browser_wait_for` 25초가 실패.

2026-11-30: sm-workflow 2.23.0 재개발(기본 검증)에 변경 검토(사용자 승인). 서버 없이 재개발하면 알려 준 문제가 고쳐졌는지 보는 단계가 없었다(11-29 A/B 실험에서도 원인이 아닌 곳을 고치거나 "이미 구현됨"으로 넘긴 사례). step43의 `재개발(기본 검증)`이 step19 대신 step73(`fileChanges`로 이번에 바뀐 줄) → step74 `sm-change-reviewer-agent` 1.0.0 → step75(`notFixed` 0인지) → step76 개발 Agent 한 번 보완 → step77 컴파일 → step19로 간다. 검토 Agent에는 개발 Agent의 설명을 주지 않는다. 지난 검토 결과는 step71·72가 개발 전에 비운다. step19 `approval.notes`에 컴파일 오류, 검토 의견, 확인할 순서, `reportedFixes`, `notApplied`를 더했다(값이 있으면 네 선택지 모두에서 보인다). `mvn test -Ddstone.ai.test.llmcall=false` 통과. 실제 LLM으로는 돌려 보지 않았다.

2026-11-30: 디자이너 구간 상자와 접기(사용자 승인, 63개 노드를 한눈에 보기 어려워서). `<id>.layout.json`의 `groups`(`{title, color, steps}`)를 `workflow-designer.js`가 상자로 그리고, 접으면 노드 하나로 줄인다. 모두 접으면 세로 개요(가로로 놓으면 43% 배율이라 글자가 안 읽혀 세로로 바꿈). 서버는 배치 내용을 그대로 저장해 Java 변경은 없다. 그림(위치·선·구간)만 되돌릴 때는 YAML 글자를 다시 만들지 않는다(전에는 본문 주석이 사라질 수 있었다). `sm-workflow`는 구간 9개로 노드를 다시 배치하고, 디자이너 규칙대로 `name` 순번을 다시 매겼다. 확인은 headless Chromium + 정의 API를 흉내 낸 임시 서버(만들기·이름·색·풀기·되돌리기·접기·저장 값 보존). 실제 엔진 화면에서는 보지 않았다.

2026-11-30: 구간을 아는 자동 배치(사용자 선택). 구간이 있을 때 [자동 배치]가 상자를 겹쳐 놓았고(`sm-workflow` 36쌍 중 16쌍), 위치 없는 노드가 4개 이상이면 열 때 확인 없이 자동 배치했다. `workflow-designer.js` `arrangeGroupCells`가 구간별 덩어리를 칸에 놓고 선은 기존 통로 규칙(`planEdges`)을 쓴다. headless Chromium(화면 폭 1366·1700·2400)에서 상자·노드 겹침 0, 남의 상자에 든 노드 0, step 위를 지나는 선 0. 구간 없는 Workflow의 배치 값은 이전과 같다. `sm-workflow.layout.json`은 폭 1700 전체 화면에서 만든 자동 배치 결과로 바꿨다(사용자 승인. 전체 맞춤 배율 43% → 65%).

2026-11-30: SM 업무 요청 화면(`net.dstone.ai.sm`, `static/ai/sm/*.html`, `assets/js/sm-*.js`)과 sm-workflow 2.24.0(승인 전 참고 코드 수집 step78·79, `approverRole` ARCHITECT/DEVELOPER).

2026-11-30: SM 설계자·개발자용 실행 화면 `ai/sm/run.html`(사용자 지적: 관리자 화면으로 넘어감). `workflow-admin.js`의 `detailOnly`로 상세를 다시 쓴다. `ITOPS`·`DEV`에서 `WF_EXEC`를 빼고 `SmApiGuardFilter`가 SM 밖의 변경 호출을 막는다.

2026-11-30: sm-workflow 2.24.1. 승인 전 참고 코드 수집(step78·79)이 본뜰 기능이 없을 때 "실패"로 보이던 것을 고쳤다. `readMarkdownSection`, `knowledgeFeatureCode`에 `optional` 인자를 더했다. 승인 뒤 step46·48은 그대로다.

2026-11-30: SM 실행 화면(`sm/run.html`)을 전용 화면으로 다시 만들었다(사용자 요청: 결정 필요 사항을 놓치지 않게, 관리자용이 아닌 정돈된 UI). `workflow-admin.js`의 `detailOnly`와 상세 마크업 복사는 없앴고 문서 팝업·결과 받기 스크립트만 같이 쓴다.

2026-12-01: sm-workflow 2.25.0. 검토용 실행에서 고친 분석 문서가 [설계 시작] 때 버려지던 것을 고쳤다(요청 `REQ-20261201-009`, 실행 `2b4a9da2`). 요청 폴더의 `carry-over/` 문서를 가져와 맞추는 step80~85를 더했고, 전산 담당자가 검토용 실행에 의견을 주어 문서를 고칠 수 있게 했다. step id는 그대로이고 name 순번만 다시 매겼다.

2026-12-01: sm-workflow 2.25.1. 검토에서 사람이 바로잡은 분석서를 요구사항 리뷰가 "요청서에 없는 내용"으로 불통과시켰다(실행 `2b4a9da2`). 리뷰 Agent가 사람의 결정을 받지 못한 입력 문제라, 결정 기록을 넘기고 '수정 이력'도 근거로 보게 했다(Agent 1.4.0). 전산 담당자에게 [그대로 진행]을 허용했다.

2026-12-01: sm-workflow 2.25.2. 실제 LLM 시험에서 `리뷰 지적에 따른 요구사항분석서 수정`이 예전 리뷰 지적을 따라 앞서 사람이 정한 내용(분리 보관 1년, 회원등급 범위 제외)을 되돌렸다. 지시에 앞선 사람의 결정도 리뷰 지적보다 우선한다고 적었다.

## 2026-12-02 — 실행 관리 "관련자" 검색
실행 관리 화면의 [내 실행만] 체크를 없애고 "관련자" 입력(like, id·이름)으로 바꿨다. API 파라미터는 그대로 `requestedBy`지만 뜻이 "시작한 사람 일치"에서 "관련자 일부 일치"로 바뀌었다. 엔진은 SM을 모르므로 `common.security.ExecutionParticipants`(검색 `executionIdsOf`, 표시 `participantsOf`)를 두고 `sm.security.SmExecutionParticipants`가 요청의 현업·전산·설계·개발자를 알려 준다. 실행 목록 항목에 `participants`(시작한 사람이 맨 앞)가 추가되어 목록에 모두 표시된다. 기본값이 "내 실행만"에서 "전체"로 바뀌었고, 읽기 권한이 없는 실행은 기존처럼 목록에서 빠진다(전체 건수는 거르기 전 값).

## 2026-12-10 — 실행 관리에 요청 ID 열
실행 관리 목록에 "요청 ID" 열을 더했다. 엔진은 SM을 모르므로 `ExecutionParticipants`에 `referencesOf`(기본 빈 값)를 더하고 `SmExecutionParticipants`가 `AI_SM_RUN`의 요청 번호를 알려 준다. 실행 목록 항목에 `reference`가 추가됐고, "관련자" 검색(`selectRunIdsByParticipant`)이 요청 번호도 일부 일치로 찾는다. 업무에 딸리지 않은 실행은 "-"로 보인다.

## 2026-12-02 — 화면 관례 점검(sm-workflow 2.28.0)
개발 단계의 화면 품질이 낮다는 사용자 지적에서 시작했다. 개발 Agent는 화면을 볼 수 없고 검증은 기능만 본다. 사용자가 고른 순서는 ② 프로젝트 UI Skill + ③ 정적 점검이고, UI 전담 Agent(Sub Agent보다 Workflow step 권장)는 그 효과를 본 뒤 정한다.
- `checkSources`에 `sourceDir`, `ruleSkills`를 더했다. `ruleSkills`(예: `projects/testB2bApp`) 아래 Skill 폴더의 `screen-check.yml`을 `tools.build.ScreenCheck`가 읽어 없는 CSS 클래스, 외부 주소의 자원, `style` 속성, 금지 패턴을 본다. 원본의 같은 경로 파일에 글자가 같은 줄은 지적하지 않는다. `error`는 `problems`(기존 '형식 오류 고치기'로 감), `warn`은 새 `warnings`(흐름을 막지 않음).
- 프로젝트 Skill `skills/projects/testB2bApp/b2b-portal-ui`(목업 `docs/mockup/GIT_장비주문포털.html` 기준 UI 카탈로그)와 규칙 파일. `sm-developer-agent` 2.14.0, `sm-auto-fix-agent` 2.9.0이 같은 인자를 넘긴다.
- 실측(`pending/`의 orders·cart·assets·quote·screen을 새 화면 파일로 옮긴 상황): error 0, warn 18(`style` 17, 바로 쓴 한글 문구 1 — 모두 Skill 관례상 맞는 지적). 처음 돌렸을 때 긴 문자열에서 정규식이 `StackOverflowError`를 냈고(소유 수량자로 고침), `classList.toggle('a', id==='b')`의 비교값을 클래스로 읽었다(인자 하나가 통째로 따옴표 글자일 때만 봄). 테스트 `ScreenCheckTest`(6). 규칙 파일이 Skill 참고 자료로 세져 Agent 9개에 'readFile 없음' 경고가 나서 `SkillTool.hasReferenceFiles`가 `screen-check.yml`(`Constants.Definition.SCREEN_CHECK_FILE`)을 빼게 했다. 실제 LLM으로 Workflow를 돌려 보지는 않았다.

## 2026-12-11 testReactApp 10과제에서 드러난 결함 수정
- 반복 호출: 결과가 매번 달라 감지를 피한 `browser_navigate` 반복(100회 이상)이 있었다. 같은 인자 호출만 세는 상한(12 안내, 20 중단)을 더했다. 일시정지는 step이 끝나야 적용된다(바꾸지 않음).
- 객체를 요구한 호출이 중괄호 없는 글로 끝나면 같은 대화로 한 번 다시 부른다(`RunawayRetryAdvisor`).
- `dbTableInfo`가 `DATETIME(19)`처럼 표시 길이를 붙이던 것을 문자·이진·DECIMAL에만 붙인다.
- `compileJava`: 작업 폴더는 있고 변경 폴더가 없으면(데이터만 바꾼 작업) 통과로 건너뛴다.
- `deleteWorkFile` 추가(작업 폴더 안의 파일만). sm 개발·자동 수정 Agent가 받는다.
- sm 설계 Agent: 데이터 INSERT/UPDATE도 03-3에 적는다.
- 남은 것: 데이터만 바꾼 작업의 테스트 DB 반영·검증, Agent 변경의 실제 실행 3회 확인.

## 2026-12-15 knowledgeFeatureCode 시작점 읽기 (REQ-20261215-001)

- 증상: 설계 실행의 "33-참고 기능 코드 모으기"가 "시작점에 맞는 화면이나 주소를 분석 결과에서 찾지 못했습니다"로 실패하고 참고 코드 없이 설계로 넘어갔다.
- 원인 둘: 영향도분석서 줄이 "`절대경로` (계약 목록, `/ctr/contracts`)"라서 괄호 설명 안의 쉼표에서 줄이 갈려 `/ctr/contracts`)` 같은 조각이 시작점이 됐고, 절대경로는 분석 결과(상대경로만 있음)에서 찾지 못했다.
- 고침: `KnowledgeFeatureTool.splitEntries`가 공백 뒤 괄호 설명을 먼저 뺀다(`(group)/page.tsx` 같은 경로는 그대로). `relativeToRoot`가 sourceRoot 아래 절대경로를 상대경로로 바꾼다(`\`·`/`와 대소문자 무시). 단위 테스트 2건 추가(8건 통과).
- 확인: 실행 중인 엔진은 Windows 쪽이라 새 코드가 반영되려면 재시작해야 한다. 같은 요청을 다시 돌려 "33-참고 기능 코드 모으기"가 통과하는지 확인할 것.

## 2026-12-17 sm-workflow 4.1.0 — 계획을 둘로, 지시 상충 정리 (REQ-20261217-001)

- 변경 대상 표(기존 것)와 구분 표의 신규·재사용·연결(새로 만듦)을 둘 다 계획으로 읽는다: step146·147 추가, `sm-scenario-walk-agent` 1.3.0(`kinds`), `lens-done`·`lens-unchanged`, step145 fix 지시.
- `knowledgeCheckTargets`: 같은 대상 두 줄이면 합치라고 알림, 새 테이블·메소드 안내 문구를 영향도 규칙에 맞춤.
- `document-writing` 임시안 규칙, `sm-analyze-impact-agent` 2.11.0, `sm-architect-agent` 3.2.1("영향도분석서 어디에도 없는 파일").
- Tool 한도 숫자를 프롬프트 본문에서 빼고 엔진이 알림(`EnginePrompt.toolBudget`). data-scope 1.1.1, impact-judge 1.5.1, change-reviewer 1.0.1, design-assist 1.7.2.
- 측정은 `ai-engine-scenario-redesign.md` 8절.

## 2026-12-18 대용량 DB에서 값 분포 조회 — `dbProfileColumns`·`dbValueExists`, data-scope 1.2.0, sm-workflow 4.1.1

- 문제: `dbProfileColumns`가 컬럼마다 `COUNT(*)`와 `GROUP BY` 조회를 조건 없이 보냈다. 결과를 20줄로 자르는 `setMaxRows`는 DB가 다 읽은 뒤의 일이라 테이블 전체를 읽는 비용은 그대로였다(30초 제한에 걸리거나 개발 DB에 부담).
- 정한 방향(사용자 결정, 12-18): 분포는 통계를 쓸 수 있으면 통계, 못 쓰면 표본 GROUP BY. 개별 값 확인은 DBMS에 맞는 `LIMIT`/`ROWNUM`으로 한 건만 찾고 멈춘다. MySQL·PostgreSQL·Oracle 모두 대용량일 수 있다.
- 구현: DB 종류별 문장은 DB에 접속하지 않는 `tools.db.DbDialect`에 모았다. 표본은 `FROM (SELECT 컬럼 FROM 테이블 LIMIT N)`처럼 **안쪽**에 건다(GROUP BY 바깥의 LIMIT은 다 읽은 뒤에 자른다). Oracle은 12c 미만도 되도록 `ROWNUM`. 통계는 PostgreSQL `pg_stats`(많이 나오는 값과 비율), MySQL 8 단일값 히스토그램(`base64:type…` 문자열을 되돌림), Oracle `FREQUENCY`/`TOP-FREQUENCY` 히스토그램(글자 컬럼은 `ENDPOINT_ACTUAL_VALUE`가 있을 때만; 없으면 값을 알 수 없어 표본으로). 통계가 없거나 값 목록을 못 주거나 조회가 실패하면 표본으로 간다. 모르는 DB 종류는 읽는 양을 막을 방법이 없어 값을 보지 않는다(H2·MariaDB는 LIMIT만 같아 표본만).
- `dbValueExists`(새 범용 Tool): 값(NULL 포함)마다 한 건만 찾는다. 색인의 첫 컬럼이면 테이블 전체에서, 아니면 앞쪽 N건 안에서만 찾고 "그 밖은 모름"으로 답한다. 값은 따옴표·역슬래시·제어문자가 없는 짧은 글자만 받는다. `getIndexInfo`는 approximate=true(Oracle은 false면 통계를 새로 모으려 한다).
- 설정 `dstone.ai.tool.db.profile-sample-rows`(기본 10000). 결과 첫 줄에 통계인지 표본인지(표본이면 N건과 전체 추정 행 수)가 적힌다. 테스트 DB 별칭(`test-…`)은 커밋하지 않은 데이터를 봐야 해서 통계를 건너뛰고 표본만 본다.
- `sm-data-scope-agent` 1.2.0: 안 보인 값을 "없음"으로 쓰지 않고, NULL 허용 컬럼에서 빈 값이 안 보이면 `dbValueExists`로 확인하며, `values` 앞에 `[통계]`/`[표본 N건]`을 남긴다. 문서 문구(sm-workflow 4.1.1)도 "정확한 전체 숫자가 아님"으로 고쳤다.
- 확인한 것: H2 단위 테스트(`DbQueryToolTest` 11건, `DbDialectTest` 12건), 전체 630건 통과. 로컬 PostgreSQL에서 통계 머리말·값 목록·행 수 추정 SQL을 읽기 전용으로 실행해 값과 비율이 나오는 것을 봤다. 로컬 MySQL 8.4.13에서는 임시 스키마(끝나고 삭제)에 히스토그램을 만들어 같은 세 SQL을 실행했다. 이 서버에는 기존 히스토그램이 하나도 없었다(MySQL 히스토그램은 사람이 `ANALYZE TABLE … UPDATE HISTOGRAM`을 해야 생긴다). 처음 만든 값 목록 SQL은 `JSON_TABLE(cs.HISTOGRAM, '$.buckets[*]' …)`가 "Incorrect arguments to JSON_TABLE"로 실패해서 `JSON_TABLE(JSON_EXTRACT(cs.HISTOGRAM, '$.buckets'), '$[*]' …)`로 고쳤다. `JSON_TABLE`이 주는 문자열 값은 이미 풀려 있어(`base64:type254:` 모양이 아님) 해독 함수는 안전장치로만 남았다.
- **확인하지 못한 것**: Oracle의 통계 SQL(문법과 값 해석, 특히 글자 컬럼의 `ENDPOINT_ACTUAL_VALUE`)은 실제 DB에서 돌려 보지 못했다. 실패하면 표본으로 가므로 결과가 틀리진 않지만 통계 경로가 안 쓰인다. 바뀐 Agent 지침은 실제 LLM으로 같은 입력을 3회 이상 돌려 보지 않았다(`ai-engine-agent-principles.md`). 빈 값 확인이 모름 질문을 늘릴 수 있다.

## 2026-12-20 자동 수정 뒤 재검증 생략, 부작용 점검 답 양식 (sm-workflow 4.5.0, side-effect-check 1.0.1)
- 계기: REQ-20261218-001. 승인부터 승인 대기까지 기계 시간 46분. 자동 수정이 코드를 고치지 않고 설계서 수정 이력만 남겼는데 부작용 점검·서버 검증을 처음부터 다시 돌았다.
- step162: 자동 수정 뒤 `dev-resources/`와 DDL이 그대로면 개발 승인으로 간다. `fileChanges`에 비교 대상을 좁히는 `only` 인자를 더했다.
- 부작용 점검: `guards`는 원본에 있던 조건만 적는다. 새로 넣은 조건에는 적을 원본 조건이 없어 출력 한도(60,000토큰)까지 두 번 맴돌았다.
- 재현 3회(같은 입력): 출력 한도 0회, 181·121·68초. 송금 건이 '승인됨'으로 남는 부작용은 3회 모두 알리지 않았다(고치기 전 실행은 2번 중 1번 알림). 관찰 필요.
- 남은 것: 자동 수정이 아무것도 쓰지 않으면(requiredWrites) 코드가 그대로여도 '확인하지 않았습니다' 경고가 붙는다.

## 2026-12-20 검증 결과 유실, 시험 데이터 먼저 정하기 (sm-workflow 4.6.0, verifier 3.6.0, scenario-write 1.1.0)
- 계기: REQ-20261218-001. 검증 Agent가 마지막 답을 글로 써서, JSON 변환 호출이 ID가 적힌 2건만 옮기고 통과한 7건을 잃었다. 화면에는 앞 회차의 FAIL이 남았다.
- 검증 Agent는 기준마다 `recordItem`으로 적고, step163(`takeRecords`)·step164가 누적 결과에 겹친다. 검증이 실패해도 적은 것은 남는다.
- 시나리오 작성 Agent가 개발 DB에서 쓸 데이터를 찾아 '시험 데이터' 표와 각 줄에 실제 값을 적는다. 못 찾으면 설계 승인 화면에 알린다. 이름만 적었더니 줄 실행이 데이터 없는 계약을 골라 6분을 판정 없이 썼다.
- 확인하지 못한 것: 실제 LLM 실행. Agent가 `recordItem`을 빠짐없이 부르는지, 고른 데이터가 맞는지는 다음 실행에서 본다.

## 2026-12-20 시나리오 실행 호출 줄이기 (scenario-write 1.2.0, scenario-line 1.1.0, verifier 3.6.0)
- 줄 단위를 '조작 한 가지'에서 '확인할 결과가 나올 때까지'로 바꿨다(REQ-20261218-001: 35줄 가운데 창 열기·값 입력 줄이 9개쯤).
- `startTestServer`는 덮어쓸 파일이 그대로면 컴파일 없이 바로 답한다(줄마다 평균 4.2초). Agent의 호출 자체는 남긴다(브라우저·DB를 테스트 서버로 묶는 잠금이 이 호출에 걸림).
- Playwright MCP(0.0.86)는 조작 뒤 화면을 파일로만 남긴다(`--snapshot-mode`로 못 바꿈). MCP 정의 `inlineFileLinks`로 결과에 넣어 `browser_snapshot` 호출(104번)을 줄인다. 링크 모양은 WSL에서 실제 MCP를 띄워 확인했다.
- 확인하지 못한 것: 실제 LLM 실행의 시간 변화, Windows의 링크 모양. 조작 결과에 화면이 들어가 대화가 길어지는 영향.

## 2026-12-20 시나리오 지시 되돌림 (scenario-write 1.3.0)
- 1.1.0·1.2.0 적용 뒤 첫 실행(REQ-20261218-001): 495초 뒤 `{"rows":[]}`. 3만·6만 토큰 생각이 두 번 끊겼고, 마지막 답은 "Here is the test scenario." 한 줄, DB 조회 0번.
- 지시와 '시험 데이터' 표를 되돌렸다. 지난 생각을 빼고 보내는 것(ReasoningStrip) 때문에 표가 사라진다는 것은 추정이다. 이 변경이 원인인지도 비교 실행으로 확인하지 않았다.

## 2026-12-20 정정: 위 4.5.0·4.6.0의 실행 측정은 옛 정의의 것
- REQ-20261218-001 본 실행은 정의 묶음 `66435b316cb23543`(sm-workflow 4.3.0)에 고정돼 재개·되돌리기 뒤에도 옛 정의로 돌았다. 빈 표를 낸 것은 scenario-write 1.0.0이며 1.1.0·1.2.0은 실행된 적이 없다.
- 분석과 설계안: `ai-engine-verify-redesign.md`.

## 2026-12-20 동작 검증 재설계 작업 1·2 (엔진, AI 비용 없음)
- 되돌리기에 "지금 정의로 다시 시작"(`latestDefinition`)을 더했고, 실행 상세에 정의 버전·묶음을 보인다. "지금 정의로 돕니다"라던 사실과 다른 주석·경고를 고쳤다.
- `judgeLines`에 `prepareField`/`prepareValue`·`expected`, sequential forEach에 `dependsOn`, `readMarkdownTable`에 `optionalColumns`.
- 그날 38줄 기록에 구분을 붙여 확인: 건너뛸 줄 11개(15·16·18·19·22·23·29·30·32·34·35), FAIL 0건(B-02 셋과 B-04 셋은 BLOCKED).

## 2026-12-20 동작 검증 재설계 작업 3·4 (정의)
- `sm-workflow` 4.7.0, `sm-scenario-run` 1.1.0: 순서표에 `구분`(준비·확인) 열, 시험 데이터 표, `dependsOn`(done·matched), `judgeLines`의 `prepareField`.
- `sm-scenario-write-agent` 1.4.0(DB 조회로 시험 데이터 정하기), `sm-scenario-line-agent` 1.2.0(저장되지 않은 입력은 다시 넣음), `sm-verifier-agent` 3.7.0(`expected`는 요구 명세 원문).
- 측정값은 `ai-engine-verify-redesign-plan.md` 진행 기록. 개발 승인 화면은 검증 근거를 그리지 않아 `expected`를 보이는 화면은 만들지 않았다.

## 2026-12-20 문서 맞춤의 맴돎 줄이기 (sm-workflow 4.8.0, document-revise 1.6.0)
- `syncDecisions`가 항목 아래의 `==>> 답`을 읽어 확정한다. `diffFiles`에 `items`(바뀐 항목 목록)를 더했다. step37·38은 diff 대신 이것을 받고, 근거·데이터 범위·질문 절은 비교하지 않는다.
- `RunawayRetryAdvisor`: 되풀이한 라운드는 추론 세기를 한 단계 낮춰 작은 상한 → 원래 상한 순서로 한 번씩 다시 부른다(openai 옵션만).
- 원인과 재현 결과는 `ai-engine-tuning.md` 같은 날짜 절. 전체 테스트 668건 실패 0(건너뜀 60).

## 2026-12-20 영향 후보 판정에 '사람이 정함', 세 번 판정해 합치기 (sm-workflow 4.9.0, impact-judge 1.6.0, architect 3.3.0)
- 왜: 새 값이나 새 규칙 때문에 동작이 달라지는데 맞는지 요구에 말이 없는 후보는 고를 칸이 없었다. 같은 입력에서 판정이 '수정 필요'와 '회귀만'을 오갔다. 또 한 번만 판정하면 물어야 할 것을 3번 중 1번쯤 놓쳐서, 후보마다 세 번 따로 판정하고 합친다.
- 판정에 '사람이 정함'이 생겼다(수정 필요 / 사람이 정함 / 회귀만 / 무관). 판정은 질문 목록 `questions`(`at` 파일:줄, `question`)도 낸다. 판정 Agent의 `softMaxTokens`는 30000에서 16000으로 낮췄다(정상 라운드 최대 8247토큰). 설계 Agent(architect 3.3.0)는 '사람이 정함' 후보에 답이 있으면 따르고, 없으면 지금 동작을 두고 결정 필요 사항에 적는다.
- 흐름: step99 → step165(34-1, `joinLists`로 같은 목록 세 번) → step100(34, forEach, 결과 `impactJudgeVotes`) → step166(34-2, 새 범용 Tool `DataTool.pickByKey`로 후보마다 하나, 결과 `impactJudgeRecords`) → step101(35) → step167(35-1, 질문 모으기 `impactQuestions`) → step168(35-2, 결정 필요 사항에 올리기) → step158(35-3, 올린 결정 합치기) → step102.
- step158은 전에 step144(31) 바로 뒤(31-1)에 있었는데 위 자리로 옮겼다. 이제 step144는 step145로 바로 간다.
- `syncDecisions`의 `topics`에 `impact`('영향 후보 확인 — 파일:줄')를 더했다. 같은 곳의 질문은 한 항목이 되고, 이미 답한 질문은 다시 열리지 않는다.
- `DataTool.pickByKey(list, key, field, order)`: 같은 key마다 order에서 앞선 값의 항목 하나만 남긴다(stepOnly, `@ReplaySafe`). 로직은 `DataLogic.pickByKey`.

## 2026-12-20 분석 서버가 아는 사실을 엔진이 먼저 넘긴다 (impact-judge 1.7.0, `knowledgeImpactAll`, dstone-knowledge `/column-conditions`)
- 왜: 판정 Agent가 분석 지식을 한 번도 조회하지 않고(18번 모두) 파일만 뒤지다, 새 상태값이 빠지는 SQL을 놓쳤다. 어떤 SQL이 그 칸을 읽는지는 분석 서버가 이미 준 답에 있었는데 `ImpactCandidates`가 이름만 남기고 버렸다. 원칙: 분석 서버가 아는 사실은 엔진이 찾아 넘기고, 모델은 판단만 한다.
- `ImpactCandidates`: 메소드 목록을 12개에서 자르던 것을 없앰('외 N개' 없음, 클래스마다 한 줄). '변경 대상을 직접 쓰는 메소드'와 그 까닭, '바뀌는 칸의 값에 따라 동작이 갈리는 곳'(파일:줄과 코드)을 맨 앞에 적는다.
- 새 API `GET /revisions/{id}/column-conditions`: 컬럼을 고정값과 견주는 SQL 줄(include 조각까지)과 그 값을 읽는 Java 줄. 큰 앱 3개에서 1.5초 안.
- 호출 관계 조회(`/callers`, `/callees`)의 상한을 5단계에서 50단계로(`CallGraphService`, `KnowledgeTool`). HI-Japan에서 부르는 쪽이 5단계를 넘는 메소드가 14%였고 말없이 빠졌다. 끝까지 따라가도 시간은 같다. 기능 한 묶음(`FeatureService`)의 6단계 제한도 같이 풂(메소드·SQL 수 상한은 그대로).
- 승인 답이 결정 목록에 저장되지 않던 결함: `${decisions}`는 글로 풀려 오는데 `DecisionSectionTool`이 목록일 때만 읽었다. `DecisionText.parse`로 되돌려 읽는다.
- 시간 초과로 끊긴 LLM 요청을 다시 보낼 때 기다리는 시간을 세 배로(`LlmCallGateAdvisor`, `read-timeout-retry-factor`). provider가 느린 때(초당 약 50토큰, 평소의 1/5) 설계서를 쓰던 요청이 같은 5분으로 두 번 끊겨 실행이 실패했다.
- `softMaxTokens`: scenario-walk 22000, analyze-impact 26000, architect 36000(정상 라운드 최대의 두 배쯤). 앞 라운드의 추론을 남기는 설정(`keep-reasoning: true`)은 설계로 2회씩 비교해 출력이 1.5배로 늘고 한 번은 6만까지 맴돌아 쓰지 않는다.

## 2026-12-20 설계·시나리오·검증이 결함을 통과시킨 원인 (sm-workflow 4.10.0, scenario-write 1.5.0, architect 3.4.0, verifier 3.8.0)
- 전체 실행(80a15caf)에서 개발은 설계대로 됐지만 설계에 결함이 있었고, 검증은 그것을 보고도 PASS를 냈다. 실패를 나누면 정의 오류 둘, 프롬프트 빈틈 둘이다.
- 정의 오류 1: `sm-scenario-write-agent` 1.4.0(커밋 bd06bb89)이 [조사하는 법] 절을 통째로 잃고 앞 문장이 "새로 만들지 않고"에서 끊겨 있었다. 시나리오 26줄에 확인할 데이터를 만드는 앞 조작이 하나도 없었다. 절을 되살리고, 한 번만 되는 조작·안 보이는 버튼·묶음에 들어 있는 키인지를 보는 지시를 더했다.
- 정의 오류 2: 검증 Agent가 다시 확인해 적은 PASS를 순서표의 낡은 FAIL이 덮었다. 겹치는 순서를 순서표(step156) → 검증 중 적은 것(step164)으로 바꿨다. step을 더하지 않았다.
- 설계: 기존 처리를 본떠 새 메소드를 만들며 종류별 마무리·앞선 승인·부르는 쪽의 저장을 빠뜨렸다. [기존 처리와 맞추는 법]과 설계서의 '기존 처리와 대조' 절을 더했다.
- 검증: 화면 안내가 실제와 다른 것을 찾고도 PASS의 참고로만 적었다. 기준 밖에서 찾은 잘못을 '발견-1'(FAIL)로 따로 내게 했다.

## 2026-12-21 새 코드가 빠뜨린 뒤처리를 찾아 자동 수정까지 잇기 (sm-workflow 4.11.0, architect 3.5.0, side-effect-check 1.1.0, verifier 3.9.0)
- 전체 실행(80a15caf)의 실제 결함 셋(해제 지급에서 만기 종료·이력 누락, 지급월 미갱신, 제외 건수 안내 안 나옴)을 개발 뒤 코드 확인이 찾지 못했다. 바뀐 줄의 전후만 봤기 때문이다.
- `sm-side-effect-check-agent`: 저장을 하는 새 메소드를 같은 저장을 하던 기존 처리와 견준다(`copies`, scope '뒤처리 빠짐'). 결함이 있던 코드로 다시 돌려 끝난 6건 중 5건이 셋을 모두 냈다. 나머지 한 건은 둘을 대조표에만 적고 알림으로 옮기지 않았다.
- 그래서 답을 통째로 동작 검증에 넘긴다(step35 `code_findings`). 사실이면 '발견-n' FAIL이 되어 자동 수정이 고친다. 전에는 승인 화면에만 보였다. 결함이 남은 코드(80a15caf)를 step127부터 다시 돌려 확인했다. 코드 확인이 준 둘과 검증이 찾은 하나가 발견-1~3 FAIL이 됐고, 자동 수정이 셋을 모두 고쳤고, 다시 돈 검증에서 셋 다 PASS였다.
- `sm-architect-agent`: 새 메소드가 저장할 테이블마다 이미 저장하는 메소드를 찾아 계산부터 마무리까지 한 벌인 메소드를 부르게 했다. 5건 중 4건이 기존 지급을 달마다 그대로 불렀다(전에는 8건 중 3건쯤). 남은 문제: 요구 명세의 행동끼리 문구가 어긋나도 '결정 필요 사항'에 올리지 않는다.
- 세 번째 전체 실행(2baef675): 설계가 기존 지급을 달·회차마다 그대로 불렀고, 시나리오 12줄과 검증이 PASS 15·FAIL 0·BLOCKED 2(일반 권한 계정이 없음)로 끝났다. 코드를 직접 읽어도 결함이 없었다.
- architect 3.5.0의 `toolPrerequisites`(`writeFile` 전에 `knowledgeTableUsage`)는 지켜지지만, 설계를 다 쓴 뒤 첫 저장이 거절되고서야 부르는 일이 있어 효과가 작다. 이미 있는 컬럼 대신 새 컬럼을 만들자는 설계도 막지 못했다.
- 남은 문제: 동작 검증이 여러 대상을 화면에서 하나씩 바꿔 재료를 만든다(15건, 874초). 시나리오 한 줄 판정이 '확인할 것'에 적힌 일부(목록의 시작일)가 없는데도 통과시켰다.
- 시험 주의: 설계를 나란히 돌리면 Agent가 옆 실행의 설계서를 찾아 베낄 수 있다(1건 확인, 채점에서 뺌). 산출 폴더를 서로 떨어뜨린다.

## 2026-12-22 sm-workflow 4.19.0 — 구간을 역할별로 다시 나누고 흐름 순번을 구간번호-순서로 (동작 변화 없음)
- 디자이너에서 보기 좋게 정리한 것뿐이다. 흐름·next·with·state와 step id는 그대로다.
- 구간(`sm-workflow.layout.json`의 groups)을 11개에서 16개로 바꿨다. 제목 앞에 [현업]·[PM]·[설계자]·[개발자]를 붙이고 역할마다 색 하나(주황·청록·보라·파랑)를 쓴다. 구간 상자가 겹치지 않게 노드 위치를 다시 놓았고, 화살표의 꺾는 점은 지워 연결점만 남겼다(디자이너가 길을 다시 찾는다).
- step name 앞 번호를 `구간번호-구간 안 순서-`(예: `13-4-동작 검증(행동별)`)로 다시 매겼다. 구간 안 순서는 본 흐름 뒤에 되돌아와 고치는 step이 온다.
- 남은 일: 디자이너의 [검사]·[저장]이 하는 이름 앞 순번 맞추기(`numberStepNames`, 앞 번호 한 겹만 떼고 전체 한 줄 번호를 붙임)는 이 모양을 모른다. 이 Workflow를 디자이너에서 저장하면 이름이 다시 바뀐다.

## 2026-12-23 sm-workflow 4.19.2 (동작 변화 없음)

- 개발완료 승인(step19)의 [설계 수정]·[요구사항 수정] 선택 카드에 설명을 더했다. 설계 수정은 설계 승인, 요구사항 수정은 영향도 분석 승인과 설계 승인에서 설계자가 이어받고 현업에게는 가지 않는다.
- 설계 승인(step13)의 [영향도 수정]·[요구사항 수정] 카드에도 같은 설명을 더했다. 둘 다 영향도 분석 승인을 거쳐 설계를 새로 쓰고 이 승인으로 돌아온다.

## 2026-12-22 미사용 정리와 sm-workflow 4.19.1 (동작 변화 없음)

- 지운 정의: Workflow `sm-scenario-run`(시험 `SmScenarioRunTest`만 썼음), `test-workflow`와 그 Agent 둘(`input-check-agent`, `test-supervisor-agent`, 서로만 참조).
- 지운 Java: `AgentCallStats`(begin을 부르는 곳이 없어 `AgentCallStatsAdvisor`의 add는 늘 빈손이었음), `ConfigCallLog.buildToolParamInfo`, `KnowledgeClient.isConfigured`, `ScriptIndex.hasFunctions`, `WorkFlowThreadPools.running`, `SandboxPaths.rewrite`·`unguardedDatabase`(와 그 보조 코드), `KnowledgeCallException`의 `status()`·`reason()`·상태 필드.
- sm-workflow 4.19.1: 지운 Workflow를 가리키던 머리 주석만 고침.
- 같은 날 이어서(시험에서만 쓰던 사본과 안 부르던 Tool): 지운 사본은 `AgentRegistry.isAllowed`(시험은 `isAllowedIn`으로), `DataLogic.check`(시험은 `checkAll`+`checkResult`로), `SandboxPaths.shift`(시험은 `shiftRaw`로), `SandboxArtifact.unguarded`와 WAR 안 클래스·Oracle 스위치 훑기(시험은 풀린 lib 폴더에 `unguardedJars`로). 시험이 보던 경우는 그대로 옮겼다. 지운 Tool은 `FileSetTool.readItemFiles`, `DataTool.countUp`(step의 `limit`이 대신함, 계산은 `DataLogic.countUp`이 엔진 안에서 계속 씀), `DateTimeTool.getToDate`. 정의·`application.yml`에서 부르는 곳이 없음을 지우기 직전에 다시 확인했다.

## 2026-12-24 sm-workflow 4.24.0 — 설계서·DDL 원본화

- 설계서를 `03-1.design.json` 원본으로 둔다. 설계 Agent(`sm-architect-agent` 4.0.0)는 목록을 `setFields`로, 설계 변경(`CH-NN`, 영향 후보 `C-NN`과 겹치지 않음)을 `recordItem`으로 적고, `03-1.design.md`와 `03-3.ddl(데이터베이스).md`는 Workflow가 그린다(step200~216). 코드는 표 밖 diff. DDL 파일 이름을 Agent가 틀리는 일이 없어진다.
- 원본 모양 검사(`checkJson`)와 참조 검사(`checkLinks`: 행동 ID, 태스크아이템 `changeRefs`·`dependsOn`, '해당 없음' 행동 제외, DB 반영 변경이 있으면 DDL 필수, 결정 `values`)를 하고 걸리면 같은 step의 fix가 그 칸만 고친다. 재현에서 '해당 없음' 행동이 설계에 든 것을 잡아 한 번에 고쳤다.
- 개발·자동 수정·동작 검증·시나리오·설계 도우미 Agent는 원본 JSON을 받는다. 새 범용 부품: `FileTool.editItemText`, `checkLinks` 확장(`to` 목록, `absent`, `present`, `split`), `renderTemplate` 확장, 도우미 `render-steps`.
- 실제 LLM 재현(설계 1회, 개발 1회, $1.04): 설계 185초·출력 6.4만, 개발 파일 14개가 옛 설계와 같음. 시나리오 Agent는 출력이 옛 재현의 2.5배(8.2만→20만)로 늘어 원인을 따로 비교한다. 결정의 실제 값 연결과 완료 조건 접두어는 영향도 단계로.

## 2026-12-24 sm-workflow 4.23.0 — 태스크아이템 원본화

`sm-architect-agent` 3.7.0, `sm-developer-agent` 2.18.0, `sm-auto-fix-agent` 2.13.0, `document-revise-agent` 1.7.0, `sm-design-assist-agent` 1.11.0, Skill `document-writing`. Agent는 `03-2.taskitems.json`에 항목으로 적고 `03-2.taskitems.md`는 `renderTemplate`이 그린다(step195~199). 도우미 [반영]은 원본 항목을 고치고 다시 그린다(`dstone.ai.sm.assist-originals`). 실제 LLM 재현(설계 2회, 개발 1회)에서 원본 검사 한 번에 통과. 자세한 것은 `ai-engine-document-source-plan.md` 진행 기록.

## 2026-12-24 sm-workflow 4.22.0 — 동작 검증 결과를 요청 폴더에 문서로
- 검증 Agent가 적는 기록 파일은 `takeRecords`(step163)가 읽고 지워서 요청 폴더에 결과가 남지 않았고, 사람이 읽을 결과 문서도 없었다. `확인 안 된 것 모으기`(step124) 뒤에 step188~194를 더해 `05.verification.json`(누적 결과 그대로)과 `05.verification.md`를 만든다. 개수는 새 범용 Tool `countBy`, ID 이름은 `labelIds`로 붙인다. 만들다 실패해도 검증 흐름은 그대로다.
- 두 파일이 다음 회차의 바뀐 파일 확인(step40)에 섞이면 상한이 있는 diff에서 코드가 밀린다. `fileChanges`에 범용 인자 `excludeFiles`를 더해 step40에서 뺐다. 디자이너 배치에도 step188~194를 넣었다.

## 2026-12-24 sm-workflow 4.21.1 (동작 변화 없음)
- 4.19.2에서 빠졌던 영향도 분석 승인(step09)의 [영향도 수정]·[영향도 재분석]·[요구사항 수정] 카드에도 언제 고르는지와 누가 이어받는지 설명을 더했다. 셋 다 이 승인으로 돌아와 설계자가 다시 확인하고, 현업에게는 가지 않는다.
- 리뷰 불통과 처리(step06)는 카드 설명이 하나도 없었다. 네 카드 모두에 더했다. [중지]·[실패] 카드 설명은 모든 승인에서 같은 문장으로 맞췄다. 이제 모든 승인의 모든 결정에 `hints`가 있다.
- 화면(`sm-run.js`): '고칠 것이 있음' 카드는 `fix-decisions`의 짧은 제목만 보이고 `hints`는 보이지 않았다. 4.19.2에서 넣은 설명이 화면에 안 나온 진짜 이유다(정의 묶음 고정 때문만이 아니었다). 이제 제목 아래에 `hints`를 보인다. 그만두는 결정은 점선 아래 작은 카드였는데, 다른 카드와 같은 모양으로 '작업을 그만두려면' 묶음에 둔다.
- [영향도 재분석]은 소스부터 다시 조사해 가장 오래 걸린다(12-24 재분석 한 번이 약 7분). 분석서 전체를 믿기 어려울 때만 고르고, 질문에 답하거나 일부만 고칠 때는 [승인(설계진행)]·[영향도 수정]·[요구사항 수정]을 고르도록 안내했다.

## 2026-12-23 '중지'를 실패가 아니라 '종료'로 (sm-workflow 4.21.0)
- 승인에서 [중지]를 고른 실행과, SM 화면이 검토용 실행을 끝낼 때(같은 결정)가 `FAILED`로 남아 고장처럼 보였다.
- 흐름을 끝내는 예약어에 `STOP`을 더했다. 상태는 `CANCELLED`, 화면 이름은 '종료'. 실패처럼 멈춘 step부터 다시 실행·되감기할 수 있고, 프로젝트 리비전 보관 기간도 실패와 같다.
- `sm-workflow`의 [중지] 4곳을 `FAIL` → `STOP`. 과거 실행 22건(`route '중지'`로 `FAILED`)은 DB에서 `CANCELLED`로 바꿨다.
- 옛 정의 묶음에 고정된 실행(이미 승인을 기다리던 것 포함)은 [중지]를 고르면 예전처럼 `FAILED`가 된다.

## 2026-12-24 테스트 서버를 설정으로 끄기 (sm-workflow 4.25.0)
- `dstone.ai.tool.test-server.enabled`(기본 true). 승인 결정에 거는 `approval.requires`(결정 이름 → 설정 키)를 엔진에 더했고, 꺼지면 설계 승인·개발 승인의 서버 검증 선택지가 사라진다. `startTestServer`도 꺼져 있으면 띄우지 않고 환경 탓 실패를 돌려준다.
- 범용 Tool `readSettings`(`tools.data.SettingsTool`)로 설정값을 읽어, `step217`이 `state.settings`에 담고 `sm-architect-agent` 4.1.0이 `test_server`로 받는다. 꺼져 있으면 검증 방법 제안은 기본 검증뿐이다.
- 정의 묶음에 고정된 실행은 옛 흐름(step01 다음이 step02)으로 계속 돈다.

## 2026-12-25 영향도분석서 원본화 (sm-workflow 4.26.0)
- 영향도분석서를 Agent가 Markdown으로 쓰면 뒤 step이 표를 다시 읽어야 했고, 도우미 [반영]과 사람의 답이 문서 글을 직접 고쳐 모양이 어긋났다. 원본을 `02.impact.json`(Tool로 항목 단위 기록)으로 바꾸고 `02.impact.md`는 `renderTemplate`이 그린다(step218~231).
- 참고 코드는 Agent가 옮겨 적지 않고 `slices`가 소스에서 읽어 붙인다(범위마다 40줄까지).
- 결정 항목은 원본의 `decisions` 목록을 `syncDecisions`에 `items`로 넘긴다. 확정한 값이 설계에 빠지면 설계 검사에 걸린다(step230·231 → step206). 도우미는 결정 목록을 고치지 못한다(`locked-lists`).
- 범용 부품: `sliceLines`(renderTemplate `slices`), `addItems`, `locked-lists`, `hidden-documents`.
- 정의 묶음에 고정된 실행은 옛 흐름으로 계속 돈다.


## 2026-12-25 사람이 읽는 칸과 코드·DB 칸 나누기 (sm-workflow 4.27.0)
- 판정 이유, 시나리오 '확인할 것', 검증 '본 것'에 메소드·테이블·칸 이름이 섞여 업무 담당자가 읽기 어려웠다. 기존 칸(`reason`, `expect`, `evidence`, `observed`)은 사람용으로 두고 새 칸(`detail`, `dbCheck`, `dbEvidence`, `dbObserved`)을 더했다. 칸 이름을 그대로 둬서 옛 state와 문서가 그대로 읽힌다.
- 판정 문서(02-4)는 표 아래 '판정 상세'에 `detail`을 그린다. 시나리오 표에는 'DB 확인' 열(step152는 없어도 읽음), 검증 문서에는 'DB·서버 확인' 줄. PASS 다시 보기(step171)도 `dbEvidence`를 받는다.
- 시나리오를 쓰기 전에 step232가 `dbFindConnections`(새 범용 Tool)로 볼 수 있는 DB 별칭을 넘긴다. 비면 Agent는 값을 '없음'으로 두고 경고만 적는다(DB가 없을 때 스키마·시드 파일을 수십 번 뒤지던 것).
- Agent: impact-judge 1.8.0, scenario-write 1.9.0, scenario-line 1.6.0, verifier 4.6.0, verdict-review 1.3.0. 재현 수치는 `ai-engine-document-source-plan.md` 진행 기록.

## 2026-12-25 테스트 시나리오 원본화, 도우미 [반영] (sm-workflow 4.28.0)

- 순서표는 줄 번호가 곧 순서이자 '앞 줄' 참조라 항목 단위로 고칠 수 없었다. 줄에 바뀌지 않는 id를 주고 번호는 새 범용 Tool `numberItems`가 배열 차례대로 매긴다. `recordItem`에는 끼우고 옮기는 자리 `afterKey`를 더했다.
- 원본 `03-4.testscenario.json`, 문서 `03-4.testscenario.md`(step151이 원본에서 그림). 새 step233(번호 매기기), 236(행동 ID 확인), 234(저장), 235(번호 맞추기, strict). 확인을 지난 것만 저장하므로 실패하면 지난 원본과 문서가 남는다.
- step152는 원본을 읽는다. md만 있는 옛 실행이 새 정의로 넘어오면 순서표를 실행하지 않고, 사유를 개발완료 승인(step19) 화면에 보인다. 옛 정의에 고정된 실행은 전처럼 md를 쓴다.
- 문서 표에서 'DB 확인'·'근거' 열을 빼고, 표 아래에 'DB에서 함께 볼 줄'과 '조사 없이 추측한 줄'을 둔다. 값은 원본에 남아 줄 Agent가 받는다.
- 도우미 [반영]: `assist-originals`에 순서표를 더했다. 반영은 step235, 151을 돌리며 앞 줄을 잃거나 칸이 비면 원본을 되돌린다.
- Agent: `sm-scenario-write-agent` 1.10.0(id, needs는 id), `sm-design-assist-agent` 1.14.0(순서표 항목 제안, `afterKey`, 태스크아이템 `items`).
- 화면: 도우미 대화와 제안 카드는 줄 id 대신 지금 문서의 줄 번호를 보인다(`assist-originals[].item-numbers`, `sm.assist.AssistNumbers`). 저장값과 반영은 id 그대로다. 뒤 줄이 가리키는 줄을 빼라는 제안은 그리기 전에 짧은 안내로 거절한다.


## 2026-12-25 순서표의 시험 데이터는 이름으로 (sm-workflow 4.29.0)

- DB를 못 볼 때 시나리오 Agent가 계약 키를 지어 줄에 적었다. 줄은 `testData`의 `name`만 부르고 값은 `value`에만 둔다. step154가 `test_data`를 줄 Agent에 넘기고, 값이 '없음'이면 줄 Agent가 테스트 DB에서 골라 `이름=키`로 뒤 줄에 넘긴다.
- `dbCheck`를 필수 칸으로 바꿨다. 저장 값이 바뀌어야 하거나 바뀌면 안 되는 줄은 채우고, 화면을 열거나 고르기만 하는 줄은 빈 글자다.
- 4.28.0의 줄 실행 결함(`line_no` 문자열, 원본의 번호는 숫자)을 고쳤다.
- Agent: `sm-scenario-write-agent` 1.11.0, `sm-scenario-line-agent` 1.7.0, `sm-design-assist-agent` 1.15.0. 재현 수치는 `ai-engine-document-source-plan.md`.

## 2026-12-25 산출물 원본화 마무리 (sm-workflow 4.30.0)

- 개발 뒤 설계 크기 확인(step86)이 그린 `03-1.design.md`를 보고 Agent가 그 md를 줄였다. 바로 뒤 step211이 원본에서 다시 그려 줄인 내용이 사라졌다. 이제 원본 `03-1.design.json`의 크기를 보고(step14가 읽기에 실패하는 상한과 같은 10만 자), fix가 항목 Tool로 원본을 줄인다. 줄이는 순서는 `history`, 되풀이한 설명, 이미 반영된 `changes[].before`(고칠 곳을 찾을 몇 줄은 남김)다.
- 도우미 [반영]: 글의 before·after로 문서를 바꾸던 길과 `withTabEscapes`를 지웠다. 원본 항목 제안만 반영한다. 원본 없이 읽은 문서는 고칠 수 없는 문서이고, 옛 제안을 [반영]하면 "이 실행은 옛 형식이라 반영할 수 없습니다. 의견으로 적어 주세요."로 거절한다. `sm-design-assist-agent` 1.16.0. `DecisionSectionTool`의 md 절 읽기와 `DocumentTool.readMarkdownTable`은 남긴다.
- Java·JS·화면 안내와 주석, Agent·Skill 본문의 특정 앱·업무 낱말을 구조 표현으로 바꿨다. 샘플 Workflow·Agent의 소재는 그대로다. 본문을 바꾼 Agent는 버전을 올렸다. 실제 LLM 재현은 하지 않았고 다음 전체 실행에서 함께 확인한다.
- 도우미(현업요청 검토)의 `request_status`가 검토용 분석을 이미 했는지(`SmRunService.analysisState`)를 반영한다. 분석이 끝났는데도 [검토용 분석 시작]을 "할 수 있는 일"로 적어, 점검 답이 이미 한 분석을 다시 누르라고 안내했다. 지금 요청 내용으로 분석했으면 이 단추를 권하지 않고 다음 일을 [현업에 확정 요청]으로 말한다. 화면이 확정 요청을 주 단추로 바꾸는 기준(CURRENT)과 같다. Agent 본문은 그대로이고 실제 LLM 재현은 엔진을 다시 띄운 뒤 점검 요청 한 번으로 확인한다.

## 2026-12-26 [튜닝-1226] 동작 검증 되풀이 구간 (sm-workflow 4.35.0 ~ 4.38.0)

계획과 진행 기록은 `ai-engine-verify-loop-plan.md`.
- 4.35.0: 전체 실행 상한(`settings.maxIterations`) 100 → 300. REQ-20261226-001이 거의 끝난 상태에서 상한에 걸려 실패로 끝났다.
- 4.36.0: 자동 수정 앞에서 FAIL을 가른다(step240·241). 설계 원본을 바꿔야 풀리는 FAIL은 자동 수정에 보내지 않고 개발완료 승인 화면 notes 맨 위에 보인다. `sm-verifier-agent` 4.8.0, `sm-auto-fix-agent` 3.1.0(설계의 결정을 바꿔야만 풀리면 고치지 않고 unresolved에).
- 4.37.0: 자동 수정 뒤 다시 검증할 때 고친 파일에 걸린 항목만 다시 확인한다(step242·243, 범용 Tool `pickTouched`). 행동은 설계 원본 `changes[].file`·`behaviors`로, 회귀 대상은 영향도 판정 기록의 파일 이름으로 고른다. 지난 판정이 PASS가 아니거나 어디에도 걸리지 않는 파일이 바뀌면 모두. 개발을 다시 하면(step16) 고친 파일 기록을 비운다.
- 4.38.0: 가르는 칸을 `designFollowed`(설계대로인가) → `designChange`(기준을 맞추려면 설계 원본에 적힌 것을 바꿔야 하는가: 필요/불필요/모름). 측정 실행에서 설계가 정하지 않은 화면 코드의 빠짐이 "설계대로"로 적혀 사람에게 갔다. `sm-verifier-agent` 4.9.0.
- 엔진: 같은 입력이면 지난 답 다시 쓰기(`runtime.agent.AnswerReuse`, `dstone.ai.agent.reuse.*`, features 문서 "Answer reuse"). 테스트 드라이버 행 잠금 대기 상한(`db-row-lock-timeout-seconds`, 기본 10초). 테스트 서버(대상 앱)는 엔진의 `SPRING_` 환경 변수를 물려받지 않는다(`TestServerService.withoutSpringEnv`). `startApp.bat`의 변수 이름은 `PROFILE_OPTS`, bat·cmd는 `.gitattributes`로 CRLF.
- 측정: 지난 실행을 되감아 잰 것은 쓸 수 없었다. 되감기의 clearState가 누적 결과(`verificationAll`)를 지우지 않아 앞 시도의 판정이 이어졌다. 다음 실제 요청에서 잰다(사용자 결정).
- 4.39.0: 순서표 줄의 확인할 것에 따옴표로 적힌 문구가 줄 답의 화면 관측(`observed`)에 없으면 그 기준을 순서표로 PASS라 하지 않는다(step155 `judgeLines` `quotesOnScreen`, 그 기준은 행동별 동작 검증이 다시 본다). `sm-scenario-line-agent` 1.9.0은 콘솔·응답·로그를 `otherObserved`에 따로 적는다. 측정 실행에서 콘솔에만 찍힌 오류 문구가 "문구가 표시된다"의 PASS가 됐다(사용자 결정 (가): 구조로 막기). 지난 실행의 줄 답 7개에 대입해 정상 줄이 막히지 않음을 확인했다. 그 실행의 해당 줄은 옛 Agent가 콘솔 문구를 observed에 섞어 적어 이 검사만으로는 걸리지 않으므로, 효과는 다음 실제 요청에서 본다.
- 4.40.0(2026-12-27): 개발 폴더를 비운 뒤(step16) 태스크아이템 원본의 status·note를 비운다(새 step244 "09-3-태스크아이템 진행 표시 비우기", 새 범용 Tool `FileTool.clearItemFields`, 뒤 09-x 이름은 하나씩 밀림). 측정 실행(REQ-20261226-002)에서 [설계 수정] → 설계 승인 → 개발 때 폴더는 비었는데 지난 '완료'가 남아 `sm-developer-agent`가 새 변경(CH-21)만 만들고 36초 만에 끝났고, FAIL이 1건에서 5건으로 늘었다(사용자 결정: 폴더를 비울 때 완료 표시도 비움).

## 2026-12-27 검증 수준 갈래 결함, 기본 검증의 확인 순서, 구간 정리 (sm-workflow 4.41.0)

- 결함: 개발완료 승인에서 [요구사항 수정]을 고르고 새 설계 승인에서 기본 검증을 골라도 서버 검증으로 갔다. 검증 수준 고르기(step43)가 지난 개발 승인 선택을 먼저 보는데, 갈래에 '요구사항 수정'이 없어 실패로 보고 `onFailure: step40`(서버 검증)을 따랐다. '설계 수정'처럼 설계 승인의 선택(step64)을 따르게 했다. 테스트 서버를 끈 환경(`dstone.ai.tool.test-server.enabled=false`)에서는 서버 기동이 환경 탓 실패로 끝나 개발완료 승인에 "테스트 서버 기동 실패"가 잘못 보였다. 시험 `SmVerifyLoopTest` 1건 추가.
- 테스트 시나리오는 서버 없이 쓴다(설계 단계, 프로젝트 DB 연결만 씀). 서버 없이 확인할 때 쓸 순서표라서 건너뛰지 않고, 설계 승인과 개발완료 승인의 기본 검증 안내에 `03-4.testscenario.md`를 가리키는 문장을 넣었다.
- 구간 정리: 디자이너는 저장할 때 구간 목록(`layout.json`의 `groups.steps`) 차례로 이름 번호를 다시 붙인다. 요청 접수(01-2 두 개), 설계, 테스트 시나리오·설계 승인, 개발, 실패 처리·변경 검토 구간의 목록 차례와 이름 번호가 서로 달라, 저장하면 번호가 뒤섞일 상태였다. 목록을 흐름 차례(들어오는 곳 → 본 흐름 → 되돌아와 고치는 step은 끝)로 맞추고 이름을 그 차례로 다시 매겼다. step id는 그대로다. 189개 step이 모두 한 구간에 들어 있다. 머리 주석의 흐름 요약에 빠져 있던 step(환경 설정, 영향도 원본 검사·그리기, 결정 원장, 자동 수정 뒤 문서 그리기 등)을 넣었다.

## 2026-12-27 회차별 재료 기록 (sm-workflow 4.42.0, [튜닝-1227])

- `TestServerWritesTool.saveTestServerWrites`에 선택 인자 `historyDir`를 더했다. 주면 이번 회차 기록 전부(모든 step, 합치기 전)를 그 폴더에 `yyyyMMdd-HHmmss.json`으로 따로 남긴다. `test-writes.json`은 항목마다 마지막 회차 것만 남아 회차끼리 견줄 수 없었다.
- step178(이번 회차 확인용 재료 저장)이 `${input}/${state.now}/test-writes-rounds`를 준다. 흐름은 그대로다.
- 시험: `TestServerWritesToolTest`에 따로 남기기·같은 초 두 번·주지 않으면 안 남김을 더했다.

## 2026-12-28 테스트 시나리오 경고를 원본 목록으로 (sm-workflow 4.49.0, sm-scenario-write-agent 1.15.0, sm-design-assist-agent 1.19.0)

- 원인(REQ-20261228-001 설계 승인): 쓰기 Agent의 경고 `dataWarning`(글 한 덩어리)이 Workflow 상태에만 있었고, 설계 승인 안내는 화면을 열 때마다 그 상태를 읽는다(`WorkFlowExecutionService.notesOf`). 도우미 [반영]으로 B-04-예2 줄을 넣어 해결해도 안내에 옛 글이 남았고, 도우미 제안은 원본 목록의 항목만 고치므로 고칠 길도 없었다. 문서(`03-4.testscenario.md`)에는 경고가 아예 그려지지 않았다.
- 형식: 쓰기 Agent 출력 `dataWarning?: string` → `dataGaps?(array)`의 `{behavior, reason}`(행동마다 한 항목). 원본 저장(08-8-순서표 원본 저장, 12-15-고친 순서표 원본 저장)이 `dataGaps`로 담고, 문서 두 틀(08-11-테스트 시나리오 문서 그리기, 12-16-고친 순서표 문서 그리기) 맨 위에 "확인하지 못할 수 있는 행동" 절을 그린다(글 속 줄 id는 번호로).
- 승인 안내: 새 step 08-9-확인하지 못할 수 있는 행동 모으기(step264, `filterList` `pick: behavior`)가 행동 ID만 `scenarioGapBehaviors`에 담고, 안내는 "까닭은 문서 맨 위, 해결되면 도우미 [반영]으로 뺀다"고 가리킨다. 08-2-시험 데이터를 볼 DB 연결 확인(step232)이 시나리오를 새로 쓰기 시작할 때 지운다. 뒤 step 이름 순번은 하나씩 밀었다(08-15-설계 승인 등).
- 도우미: 경고 목록을 `key: behavior`로 뺄 수 있다. 줄이 있고 데이터도 정해졌을 때만 빼고, 줄이 있다는 것만으로는 빼지 않는다.
- 함정: 목록 인자에 `${state.x:}`(빈 기본값)를 주면 빈 글자가 넘어가 Tool 인자 변환이 실패한다. 없을 수 있는 목록은 기본값 없이 `${state.x}`(null → 빈 목록)로 준다.
- 옛 원본의 `dataWarning`은 읽지 않는다(문서에 안 보이고 안내도 없다). 시험: `SmScenarioDesignTest` 2개 추가(그리기, [반영]처럼 빼고 다시 그리기), 전체 175개 클래스 통과. 실제 LLM 실행 확인은 아직.

## 2026-12-28 시점 조건 재료와 빠진 앞 단계 (sm-scenario-write-agent 1.13.0, sm-scenario-line-agent 1.10.0, sm-workflow 4.46.0, [튜닝-1227] 10장)

- 원인(측정 2, 946f6445): 검증 Agent 시간의 75%가 규칙 행동 넷에 들었다. 순서표가 (1) 기한이 지나야 하는 사례를 방금 만든 대상(기한 1년 뒤)으로 짜 dataWarning에 미뤘고, (2) 앞 처리와 뒤 처리 사이의 단계 하나를 빠뜨려 뒤 줄 둘이 done=false로 막혔다. 막힌 행동은 검증 Agent가 행동마다 바퀴마다 흐름을 처음부터 직접 돌았다.
- 쓰기 Agent 1.13.0: 시점·기간 조건은 이미 조건을 채운 기존 데이터 → 없으면 행 묶음을 복사해 키와 시점 칸만 옮기는 DB 준비 줄 → 그래도 안 되면 dataWarning. 재현 3회(step149, 같은 입력) 모두 시점 재료를 얻었다. 빠진 앞 단계는 1/3에서 다시 나왔고, testData가 빈 채 이름을 부른 것이 1/3(이전부터 있던 흔들림). 시간은 385~682초(전 320초).
- 줄 Agent 1.10.0 + Workflow 4.46.0: 줄이 못 한 까닭을 `blockedBy`(없음/재료 없음/앞 단계 빠짐/그 밖)로 가른다. 앞 단계 빠짐이 있으면 12-7~12-18(step249~260)이 막힌 줄과 까닭을 쓰기 Agent에 넘겨 순서표를 한 번 고치고, 번호·준비 줄 행동 ID·모양·행동 ID 확인 뒤 원본·문서를 다시 쓰고, `stopTestServer`로 시험 데이터를 되돌린 뒤 모양 확인부터 다시 돈다. 결정마다 1번(`limit`), 어느 단계든 실패하면 고치기 전 줄 결과로 행동별 판정에 간다.
- 막힌 줄부터만 다시 도는 안은 쓰지 않았다: 앞 줄이 테스트 서버에 남긴 데이터가 그대로 있어야 하는데, 고친 순서표의 새 줄이 막힌 줄 앞 어디에 들어갈지 모르고 forEach 일부만 도는 기능도 없다. 되돌리고 처음부터 도는 편이 데이터가 맞다.
- 시험: `SmScenarioLineFixTest` 2개, 전체 931개 통과. 실제 실행 측정은 아직.

## 2026-12-28 버린 라운드: 부작용 점검 상한 올림, 검증 상한 낮춤 (sm-side-effect-check-agent 1.1.1, sm-verifier-agent 4.11.1, [튜닝-1227] 측정 2 뒤 분석)

- 자료: WSL 회차 기록 12-24~28과 `llm/**/*-SILENT.log` 429건. 측정 2(946f6445)에서 버린 21회 1,201초는 빈 답(생각 도중 STOP) 약 600초, 1차 상한 걸림 약 600초였다.
- 빈 답: 429건 모두 생각 문장 한가운데에서 STOP으로 끝났고, 생각 안에 Tool 호출 모양은 0이었다. 다시 부르면 바로 짧게 행동한다. 분류는 모델이며, 지금 재시도 방식을 그대로 둔다(12-22 결론과 같음).
- `sm-side-effect-check-agent`: 정상 답 라운드가 생각만 1만 4천~2만 1천 토큰을 써서(정상 최대 23,986) 1차 상한 24000 바로 아래였다. 걸린 6회는 되풀이가 아니었는데, 잘린 뒤 처음부터 다시 생각했다. 규칙('정상 최대의 두 배쯤')대로 48000으로 올렸다.
- `sm-verifier-agent`: 걸린 10회 모두 같은 생각을 되풀이했다. 정상 1,908라운드 중 16000을 넘은 것은 1회(최대 19,709)였다. 30000에서 16000으로 낮춰 되풀이를 약 1만 4천 토큰 일찍 끊는다. 이번에는 두 배 규칙 대신 기록으로 정했다(잘린 정상 라운드는 생각 이어 가기로 이어 부른다).
- `sm-architect-agent`·`sm-scenario-write-agent`는 모의 계산에서 상한을 낮추면 손해라 두었다.
- 기대: 측정 2 기준으로 실행마다 약 285초(버린 시간의 약 24%, LLM 시간의 약 3%). 실제 효과는 다음 전체 실행에서 본다.

## 2026-12-27 준비 줄의 행동 ID를 엔진이 채움 (sm-workflow 4.45.0, [튜닝-1227] 효과 확인 실측)

- 증상: 효과 확인 실측(실행 0f33cd84)에서 `sm-scenario-write-agent`가 준비 줄 12개의 behavior를 비웠다. 모양 확인(step150)이 고치기까지 두 번 막았고, 순서표 원본(03-4.testscenario.json)이 만들어지지 않아 동작 검증이 순서표 없이 돌았다(줄 실행 Agent 0회).
- 원인: 준비 줄은 재료만 만들어 "무엇을 확인하는 줄인지"가 줄 안에 없다. 프롬프트에 "준비 줄은 그 재료를 쓰는 행동의 ID다"가 이미 있었지만 지켜지지 않았다. 그 답은 줄의 앞 줄 참조(needs)로 기계가 구할 수 있다. 분류: Workflow 구조(기계가 할 일을 Agent에 맡김).
- 고침: `TableTool.fillFromDependents`(범용: 빈 칸을, 그 줄을 앞 줄로 삼는 뒤 줄들의 같은 칸 값으로 채움. 뒤 줄도 비면 그 뒤를 따라감, whereField로 채울 줄을 고름). step248 "08-5-준비 줄의 행동 ID 채우기"를 번호 매기기(step233)와 모양 확인(step150) 사이에 두었다. 고치기 뒤 다시 번호를 매길 때도 지난다. 뒤 08-x 이름은 하나씩 밀림.
- 시험: `TableToolTest` 1건, `SmScenarioDesignTest` 1건(준비 줄 behavior가 원본에 채워짐), 순서 목록에 step248.

## 2026-12-27 잘린 검색 결과와 빠진 서버 안내가 부른 오진, 줄 실행 Agent 1차 상한 (sm-scenario-line-agent 1.9.1, [튜닝-1227] 실측 2 뒤 분석)

- 증상: 실측 2(실행 8f5e830d) 첫 검증에서 `sm-verifier-agent`가 개발 결함(필드 이름이 열 이름 자동 변환과 맞지 않음)을 "테스트 서버가 원래 리비전 코드로 돈다, 서버 로그의 SQL에 새 칸이 없다"로 보고 BLOCKED 7을 냈다.
- 원인(step 기록 `step35[2]-1/trace.json`): `searchInFiles`가 1,162자 SQL 줄을 일치한 곳 주변 200자로만 보여 새 칸(582번째 글자)이 안 보였고, 잘렸다는 말이 없었다. `startTestServer` 안내에는 리비전과 "바뀐 화면을 빌드해 올렸습니다"만 있어 서버 코드도 덮었다는 사실이 빠져 있었다. 분류: Tool + 엔진(사실 안내).
- 고침: `FileTool.matchedPart`가 긴 줄을 잘라 보일 때 "이 줄은 전체 n자라 일치한 곳 주변만 보였습니다…"를 붙이고, 앞뒤 줄 자르기(`shorten`)도 전체 길이를 적는다. `RunLayer.build`가 개발 결과 가운데 서버에 놓은 파일 수(Java 소스, 리소스, 웹 파일)를 세어 "개발 결과를 리비전 위에 덮어 띄웠습니다(…)"를 안내(notes)에 넣는다. 다시 쓰는 서버의 안내에도 같이 실린다.
- 버린 라운드 18번(1,284초) 분석: 다시 부른 라운드는 18/18 바로 행동했다. 줄 실행 Agent의 1차 상한만 규칙('정상 최대의 두 배쯤')에서 벗어나 있어(3만, 정상 상위 1% 3,526) 8천으로 낮췄다. 검증 Agent의 상한은 규칙대로라 두었다.
- 시험: `FileToolSearchTest`(긴 줄 안내), `TestServerToolTest`(덮어 띄운 안내, 개발 결과가 없으면 안내 없음).

## 2026-12-27 적어 둔 기록이 답의 근거를 지우던 것 (sm-workflow 4.44.0, sm-verifier-agent 4.11.0, [튜닝-1227] 실측 2)

- 증상: 실측 2 첫 바퀴(WSL 사본 8181, 실행 7fc079b9) 첫 검증이 PASS 6·FAIL 2·BLOCKED 11. BLOCKED 10건이 PASS 판정 다시 보기에서 "evidence·dbEvidence가 비어 있다"로 내려갔다.
- 원인: 검증 Agent가 recordItem에 `id, result, steps, recheck`만 적었고, 4.10.0 규칙대로 마지막 답도 짧게 썼다. 적어 둔 결과 겹치기(step164)는 항목을 통째로 바꾸므로 근거가 어디에도 남지 않았다. 답에 근거가 있던 기준도 짧은 기록에 덮였다. 분류: Workflow 구조(통째로 겹치기) + 프롬프트(답 줄이기).
- 고침: step247 "14-5-적어 둔 결과에 빠진 칸 채우기"(`mergeByKey`, previous = 이번 회차 답, current = 누적 결과, `overlay: true`). 누적 결과의 칸이 이기고 빠진 칸만 이번 답에서 채운다. 이번 답에 없는 항목은 그대로. 뒤 14-x 이름은 하나씩 밀림. `sm-verifier-agent` 4.11.0은 답 줄이기를 되돌리고(`task`, `observed` 다시 필수), `recheck`만 기록에 둔다.
- 시험: `SmVerifyLoopTest` 1건 추가(기록에 빠진 칸은 이번 답에서 채운다), `SmEngineRecheckTest` 답에 필수 칸. 전체 926건 통과.

## 2026-12-27 확인 명세로 지난 PASS를 엔진이 다시 확인, 검증 답 줄이기 (sm-workflow 4.43.0, sm-verifier-agent 4.10.0, [튜닝-1227] 1부·2부)

- 근거(계획서 `ai-engine-tuning-1227-plan.md` 2·5장): 둘째 바퀴부터 지난 PASS를 Agent가 다시 보는 몫이 실행 입력의 21~29%였고, 다시 본 PASS가 BLOCKED로 흔들렸다. 다시 실행(`replayChecks`)이 성공해도 Agent는 평균 17라운드를 더 돌았다(무엇을 견줄지를 다시 정함). 검증 Agent는 같은 결과를 recordItem과 마지막 답에 두 번 써서 답 라운드가 LLM 시간의 23%였다.
- 1부: 새 Tool 클래스 `tools.build.RecheckSpecTool`(stepOnly). `recheckBySpec`은 항목의 기준이 모두 지난 PASS이고 확인 명세(`recheck`: `[{alias, sql, expect}]` 또는 `[{screen}]`)가 있으면 `replayChecks`로 지난 절차를 다시 실행하고 명세를 견준다. 모두 맞으면 PASS(근거 머리 '엔진 다시 확인', `checkedBy: engine`)로 내고 항목을 Agent 목록에서 뺀다. 일부만 맞으면 맞은 것을 `line_results`에 붙여 넘기고, 깨지거나 안 맞으면 그대로 넘긴다(길 A). FAIL은 내지 않는다. `checkRecheckSpecs`는 이번 회차 기록의 SQL 명세를 바로 돌려 맞지 않는 것을 지운다.
- Workflow: step245 "13-7-확인 명세로 지난 PASS 다시 확인"(13-6 고르기 뒤), step246 "13-11-이번 회차 확인 명세 바로 확인"(답 잇기 뒤), step35 forEach는 `${state.engineRecheck.items:${state.verifyItems}}`, 답 잇기(step175)가 엔진 PASS를 앞에 잇고, PASS 판정 다시 보기(step169)는 `checkedBy: engine`을 뺀다. 뒤 13-x 이름은 하나씩 밀림.
- 2부: `sm-verifier-agent` 4.10.0. recordItem 항목에 모든 칸(PASS면 `recheck`), 마지막 답은 기록한 기준을 `id, result, steps`만(`task`, `observed`를 선택 칸으로). 나머지 칸은 적어 둔 결과 겹치기(step164)가 채운다. 기록을 빼먹은 기준만 칸을 모두 적는다. 계획서의 "답 잇기 앞 기록 읽기 step"은 step164가 이미 같은 일(기록이 이김)을 해서 새로 두지 않았다. 확인 명세 쓰는 법은 프롬프트 [확인 명세] 절.
- 시험: `RecheckSpecToolTest` 9건(맞음·다름·다시 실행 깨짐·일부만·명세 없음·이미 판정·서버 없음·결과 풀기·명세 바로 확인), `SmEngineRecheckTest` 2건(맞은 항목은 Agent를 부르지 않고 일부면 붙여 부름·엔진 PASS는 다시 보기에서 뺌, 서버 없으면 그대로), `SmVerifyLoopTest` 4건을 새 흐름에 맞춤. 실제 LLM 측정은 실측 2.

## 2027-01-01 지금 코드 모으기에 import한 스크립트를 넣음

- 문제: 계약 화면의 설계가 화면과 서버만 고치고 그 사이의 API 스크립트를 빠뜨렸다. 같은 요청의 다른 설계는 넣었으니 운에 맡겨진 셈이었다. `knowledgeFeatureCode`가 만든 문서에 그 파일이 없었다.
- 원인: dstone-knowledge `FeatureService.expandScreens`가 `<script src>`로 넣은 스크립트(`SCRIPT_SRC`)만 `scripts`에 담고 `import`한 것(`IMPORT`)은 버렸다. Vue·React 화면 전체에 해당한다.
- 고침: `IMPORT`도 담는다. 여러 화면이 함께 쓰는 스크립트를 빼는 규칙은 `SCRIPT_SRC`에만 적용한다. `import`는 화면이 실제로 부르는 함수를 따라 이은 것이라, 화면 여럿이 써도 그 기능의 파일이다. `KnowledgeFeatureTool.piecesOf`는 같은 스크립트를 한 번만 넣고 쓰는 화면을 제목에 모두 적는다.
- 견준 방안: 설계가 고치는 파일이 직접 부르는 파일을 설계 점검에 모두 넘기기. 지난 설계 33건에서 보통 14개 파일, 약 2만 자가 늘고 10건이 9만 자를 넘어 택하지 않았다.
- 남은 한계: 설계가 파일을 보고도 빠뜨리면 점검은 변경 목록에 있는 파일만 받으므로 볼 수 없다.

## 2027-01-01 지금 코드 모으기에서 짧은 조회 메소드 아래 SQL이 빠지던 것

- 문제: REQ-20270101-001의 '지금 코드' 문서에 목록을 읽는 서비스 메소드와 그 SQL이 없었다. 목록이 요청의 중심이었다.
- 원인: dstone-knowledge `FeatureService.isAccessor`가 이름(get/set/is)과 길이(3줄 이하)만 보고 값만 꺼내는 메소드로 여겨 따라가지 않았다. SQL로 넘겨주기만 하는 서비스 메소드도 같은 모양이다.
- 고침: 따라갈 관계(다른 메소드, SQL, 화면)가 있으면 값만 꺼내는 메소드로 보지 않는다(`FeatureDao.selectMethods`의 `callsOther`).
- 견준 결과(9개 프로젝트, 화면 98개): SQL 586개 → 647개, 메소드 1,941개 → 2,073개. 상한에 걸린 화면은 5개로 같다. 이미 상한에 걸리던 화면에서만 들어가는 것이 조금 바뀐다(12개).
