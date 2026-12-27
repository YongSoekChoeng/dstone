# 요구와 시스템이 맞지 않을 때 끝까지 넘어가는 문제 (2026-12-28)

"요구 불일치 이어서" → 0장 상태표부터 이어서 한다.

## 0. 상태표

| 작업 | 상태 | 메모 |
|---|---|---|
| A1. 엔진: Agent `execution.writeScope` | 끝(커밋 전) | `WriteScope`, `WriteScopeGuardCallback`, `AgentRegistry.checkWriteScope`, `WriteScopeGuardTest` 7건 |
| A2. Workflow: 자동 수정에 태스크아이템 파일 목록 넘기기 | 끝(커밋 전) | step261·262, sm-auto-fix-agent 3.2.0 |
| A3. Workflow: 자동 수정이 사람에게 넘긴 FAIL은 다시 자동 수정에 안 보냄 | 끝(커밋 전) | step263, step240 notIn, step241 알림, step16 비움. `SmVerifyLoopTest` 37건 통과 |
| B. FAIL 원인에 "요구가 이 시스템과 맞지 않음" 더하기 | 끝(커밋 전) | sm-verifier-agent 4.12.0 designChange `요구확인`, step240·241. `SmVerifyLoopTest` 38건 |
| C-a. 도우미가 본 '분석 문서에서 고칠 것'을 [설계 시작] 전에 보이기 | 끝(커밋 전) | sm-design-assist-agent 1.17.0 `documentFixes`, `SmAssistService.openFixesOf`, `sm-work.js` 설계 시작 확인 창. `SmAssistOpenFixesTest` 4건 |
| C-b. 결정 카드에 "해당 없음(전제가 틀림)" 답 | 끝(커밋 전, 12-28 사용자 합의) | 5장. sm-workflow 4.48.0, sm-requirement-analyze-agent 3.5.0, reviewer 2.2.0, checkData `notContainedIn`, `sm-run.js` |
| 도우미 안내 결함(화면에 없는 "아래 의견 초안") | 끝(커밋 전) | C-a와 같이 1.17.0. request 화면에 있는 단추만 말하고 의견 글은 reply에 직접 |
| 문서 | 끝(커밋 전) | `12.definition-api-operations.html` writeScope 두 줄, Z01은 gen12.py·gen_agent_defs.py로 다시 만듦, layout.json에 step261~263 |
| 전체 테스트 | A·B 뒤 943건 통과(C-a 전). C-a 뒤에는 `SmAssist*`·`DefinitionBootTest`만 | |

판단 기준(사용자 12-28 "무한루프처럼 도는 프로그램이면 치명적 약점"): 장치마다 "틀린 목표를 받은 Agent가 상한까지 도는 고리"를
문장이 아니라 구조로 끊는지 본다. 끊는 곳은 셋이다. 한 번의 Agent 호출 안(A1), 자동 수정 회차 사이(A3), 검증 판정(B).

순서는 A → B → C. A는 앞 단계에서 무엇을 놓쳐도 공통 코드를 지키고, B·C는 같은 일이 덜 생기게 한다.
문장을 덧대지 않고 구조로 막는다(feedback: no-patchwork-steps). 측정은 경제적으로(결정적 변경은 시험 + 1회).

## 1. 사건 (REQ-20261228-001, testVueApp, "샘플게시판 답변형으로 수정")

- 검토용 분석의 `sm-requirement-analyze-agent`가 Q-02 답("로그인한 사용자만")에서 B-08(비로그인 사용자가 답변 등록을 시도할 때)을 '추정'으로 만들고
  Q-04(기본안: '로그인 후 답변을 달 수 있습니다' 문구)를 붙였다. 이 앱은 라우터 가드로 비로그인 사용자를 모든 메뉴에서 로그인 화면으로 보낸다.
- pm1이 현업요청 검토 화면 도우미에게 "비로그인 사용자는 없음"이라고 알렸고 도우미도 빼자고 했으나, 그 사실은 `ai_sm_assist_message`에만 남았다.
  pm1은 검토용 실행을 고치지 않고 [설계 시작] → `stopReviews`가 검토용 실행 `7a2607a1`을 끝내고 `carryOver`가 고치지 않은 문서를 넘겼다(경고 없음).
- 본 실행 `bd726b2c` 영향도 분석 승인(04:14)에서 arch1이 [요구사항 수정] + 결정 카드 빠른 단추 [문서에 적힌 기본안대로](`sm-run.js` 1151줄)
  → Q-04 답이 사람의 결정으로 기록되어 B-08 근거가 '추정'→'명시'로 올라갔다. 리뷰도 통과.
- 동작 검증 `sm-verifier-agent`는 "비로그인으로 가면 로그인 화면으로 넘어가 답변 칸에 닿을 수 없음(router/index.js:158)"을 정확히 봤지만
  판정은 FAIL, `designChange: 불필요`. step240(`result: FAIL`, `whereNot designChange: 필요`)이 그대로 `sm-auto-fix-agent`로 보냈다.
- `sm-auto-fix-agent`(step34)가 97라운드, 입력 580만 토큰(실행 전체 956만)을 쓰며 `LoginInterceptor.java`, `WebConfig.java`, `http.js`, `router/index.js`를
  고쳐 로그인 보호를 풀었다(작업 사본 `20261228-0359/dev-resources/`). 05:14 엔진 중단으로 실행 FAILED. 원본 소스는 안 바뀜.
- 시간: 사람 대기 약 35분, AI 약 35분(그중 자동 수정 18분+).

공통 원인: "요구가 틀렸을 수 있다"를 뒤 단계로 실어 나를 길이 없다. 모든 단계가 앞 문서를 정답으로 받아, 틀린 요구를 만나면 코드를 요구에 맞추려 한다.

## 2. 작업 A 조사 메모

- 쓰기 경로 인자는 이미 `@ReplaySafe(write = …)`에 선언되어 있다(`common/annotation/ReplaySafe.java`). `ReplayGate.writeArgsOf(toolName)`로 읽을 수 있다.
- 모든 Tool 호출은 `runtime/tool/ToolCallGate.invoke()`를 지나고, 실행 전 확인은 `ToolCallCheck` bean으로 끼운다(예: `TestServerRegistry`).
- Agent 정의의 비슷한 선례: `execution.requiredWrites`(`AgentDefinition`, `AgentRegistry.checkRequiredWrites`, `AgentExecutor.checkRequiredWrites`).
- 안: Agent `execution`에 쓰기 허용 범위(입력 표현식으로 적은 경로 목록)를 두고, 범위 밖 write 인자는 실행하지 않고
  "설계 변경 대상 밖의 파일입니다. 고쳐야 하면 unresolved에 적어 사람에게 넘기십시오"로 돌려준다.
  허용 목록은 태스크아이템 `items[].files`(source_dir 기준 상대경로)를 dev-resources 아래로 옮긴 것 + 설계 원본 + compile-check 등 작업 폴더.
  목록 만들기는 YAML 로직 금지 규칙 때문에 기존 범용 Tool(또는 새 범용 Tool)로 TOOL step에서 만든다.
- 남은 판단: 태스크아이템 밖이지만 꼭 필요한 파일(예: 빠진 매퍼)을 어떻게 다룰지. 원칙은 "설계에 없는 파일 = 설계 변경 = 사람"이다.

## 3. 작업 A 설계 (확정)

### A1. Agent `execution.writeScope` (엔진, 범용)
- 항목: `{path, files?}`. path는 `${input.…}` 표현식. `/`로 끝나면 폴더. files가 있으면 그 폴더 아래 이 상대경로들만(목록 안의 목록은 펼침).
  files가 없는 폴더는 그 아래 전부, 파일은 그 파일만. 폴더 경로 자체도 허용(deleteWorkFile의 baseDir 같은 경계 인자 때문).
- 막는 대상: 그 Tool의 쓰기 경로 = `@ReplaySafe(write)` 인자 ∪ `FileAccessRule`의 WRITE(MCP 쓰기 Tool). 쓰기 경로를 선언하지 않은 Tool은 막지 않는다.
- 범위 밖이면 실행하지 않고 "실패: … 범위 밖 … 고치지 말고 사람에게 넘길 것으로 답에 적으십시오"를 돌려준다.
  한 호출에서 범위 밖 시도가 3번을 넘으면 `AgentContractException`으로 그 호출을 끝낸다(고리 끊기). 자동 수정 step의 onFailure는 사람(개발완료 승인)으로 간다.
- 자리: `AgentExecutor.budgeted()`에서 횟수 세기 안쪽에 `WriteScopeGuardCallback`. 검증: `AgentRegistry`가 기동 때 표현식을 검사.

### A2. 자동 수정에 쓸 수 있는 파일 목록 (sm-workflow)
- 새 step: 태스크아이템 원본 읽기(readJson) → 파일 목록 잇기(joinLists spread) → step34. step30·step36의 "true" 경로를 새 step으로.
- `sm-auto-fix-agent` 입력 `write_files`, writeScope: 설계 원본, `dev-resources/`(files: write_files), compile-check/.

### A3. 회차 사이 (sm-workflow + sm-auto-fix-agent)
- 자동 수정 출력에 `handOver`({id, reason}): 범위 밖을 고쳐야 하거나 요구 자체가 시스템과 맞지 않아 사람이 정할 FAIL.
- step240은 handOver의 id를 notIn으로 뺀다 → 같은 FAIL로 자동 수정을 다시 돌지 않는다. step241은 handOver를 개발완료 승인 알림으로 보인다.

## 4. 작업 B (끝)

- `sm-verifier-agent` 4.12.0: FAIL의 `designChange`에 `요구확인`을 더했다. 기대 결과에 이르는 길이 지금 시스템에 없을 때(요구 명세의 행동이 시스템에서 일어날 수 없음) 고른다.
- step240이 `요구확인` FAIL을 자동 수정 대상에서 빼고, step241이 개발완료 승인 화면에 "요구가 지금 시스템과 맞지 않음"으로 한 줄씩 보인다.
- 검증 Agent가 `요구확인`을 놓쳐도 자동 수정 쪽 A1(writeScope)·A3(handOver)이 그다음 고리를 끊는다. B는 그 앞에서 덜 생기게 하는 장치다.

## 5. 작업 C

### C-a. 도우미가 본 '분석 문서에서 고칠 것'을 [설계 시작] 전에 보이기 (끝)

사건에서 사실이 사라진 곳은 [설계 시작]이다. `stopReviews`가 기다리던 검토용 실행을 끝내고 `carryOver`가 그때 문서를 그대로 넘긴다.
그래서 대화 내용을 설계 쪽으로 옮기는 새 통로를 만들지 않고, 그 문턱에서 "고칠 것이 남았다"를 보이게 했다.

- 도우미(`sm-design-assist-agent` 1.17.0)는 request 단계에서 분석 문서에 고칠 것이 있으면 `documentFixes`(최대 5개)에 담는다. 고쳐졌으면 비운다.
- `SmAssistService`는 request 단계의 답마다 `documentFixes`와 그때 문서 지문(`docHashes`)을 남긴다.
  `view()`가 `openFixes`를 돌려준다: 가장 최근 도우미 답의 `documentFixes`인데, 그 뒤로 분석 문서(요청서 빼고)의 지문이 바뀌었으면 빈 목록(`openFixesOf`).
- `sm-work.js`의 [설계 시작] 확인 창이 `openFixes`가 있으면 목록과 "먼저 [분석 문서 고치기]에서 [요구사항 수정]으로"를 보이고, 단추를 "고치지 않고 설계 시작"(위험 색)으로 바꾼다. 막지는 않는다.
- 도우미 안내 결함도 같이 고쳤다: request 화면에는 의견 칸이 없으니 [의견에 넣기]·"아래 의견 초안"을 말하지 않고 의견 글은 reply에 직접 적는다.

남는 빈틈: 도우미에게 점검을 받지 않았거나 도우미가 `documentFixes`를 놓치면 경고가 없다. 그때는 B·A가 뒤에서 끊는다.

### C-b. 결정 카드에 "해당 없음(전제가 틀림)" 답 (끝)

사건에서 arch1은 Q-04에 [문서에 적힌 기본안대로]를 눌렀고, 이 답이 B-08을 '추정'에서 '명시'로 올렸다. 질문의 전제(그런 사용자가 있다) 자체가 틀렸다고 답할 길이 없다.
더할 것은 결정 카드의 답 하나("해당 없음 - 이 경우는 일어나지 않음")이고, 그 답을 받은 결정은 묶인 행동을 요구 명세에서 빼거나 '해당 없음'으로 표시하게 한다.
바뀌는 곳이 `sm-run.js` 결정 카드, `decisions.json` 항목 모양(`syncDecisions`), 요구 명세를 고치는 Agent의 지시 읽기 셋이라, 구조 방향을 먼저 사용자와 정한다(no-patchwork-steps).

사용자 결정(12-28): AI가 짐작한 행동(근거 추정)은 설계자가 바로 빼고, 요청서나 사람이 정한 행동(명시·함축)은 요청한 쪽에 먼저 확인한다.

만든 것:
- 화면 `sm-run.js`: 행동 ID가 있는 결정 카드에 [해당 없음]. 근거는 `/runs/{id}/decisions`의 `basis`(설정 `decision-basis-file`·`decision-basis-list`, 원본의 behaviors에서 읽음)로 본다.
  `decision-removable-basis`(추정)면 의견에 `해당 없음(B-..): … 이유: `를 채우고 이유는 사람이 적는다. 그 밖이면 빼지 않고 확인 안내만 띄운다(검토용 실행은 [현업에게 질문], 본 실행은 멈추고 확인).
  `해당 없음(B-..)`이 든 의견은 요구 명세부터 고치는 결정(fix-chain의 첫 문서에서 시작)으로만 보낼 수 있다.
- `sm-requirement-analyze-agent` 3.5.0: 그 행동과 예시를 behaviors에서 빼고 `notApplicable{id, what, reason}`에 옮기며, 그 행동만 다룬 질문도 뺀다.
- sm-workflow 4.48.0: 연결 검사(step89)에 `notContainedIn`(as `해당 없음({value})`, inText `${decisions:}`) — 남았으면 fix로 한 번 고친다.
  요구 명세 문서에 '해당 없음으로 뺀 행동' 절, 개발완료 승인 알림(step241)에 뺀 행동 한 줄씩.
- `sm-requirement-analyze-reviewer-agent` 2.2.0: 뺀 행동을 '빠졌다'고 보지 않는다.
- 테스트: `DataLogicCheckRuleTest`(notContainedIn), `SmAssistBasisTest`, `SmDecisionFlowTest`(남으면 한 번 고치고 문서에 보임).

남는 빈틈: 화면 문구를 쓰지 않고 의견에 손으로 "해당 없음"을 적으면 기계 검사가 모른다(모양 `해당 없음(B-..)`만 찾음). 그때도 Agent는 [고칠 때] 규칙대로 뺄 수 있고, 남으면 B·A가 뒤에서 끊는다.

