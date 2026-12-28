# localcommandcaveatTh

> 생성일시: 2026-12-29 08:46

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

dstone-ai-engine 로 finding-remediation-workflow 를 테스트하기 위한 방법을 쉽고 자세하게  알려줘.

---

## 답변

먼저 계획서와 정의 파일에서 실제 테스트 방법을 확인하겠습니다.

---

## 답변

Workflow의 입력 모양과 요청서 형식을 확인하겠습니다.

---

## 답변

`finding-remediation-workflow`를 테스트하는 방법은 세 가지입니다. 비용이 작은 것부터 순서대로 쓰시면 됩니다. 아래 내용은 계획서(`.claude/docs/ai-engine-finding-remediation-plan.md`), 정의 파일, 시험 클래스를 읽고 정리했습니다. 테스트를 직접 돌려 본 것은 아니고, `temp/rem-run-20261225/` 안의 지난 실행 폴더가 지금도 있는지만 확인했습니다.

## 방법 1. 서버·LLM 없이 구조만 확인하기 (무료, 가장 먼저)

정의 파일이나 Tool을 고친 뒤에는 이것부터 돌립니다. LLM 호출이 없어서 비용이 들지 않습니다.

```bash
cd /app/dstone/dstone-ai-engine
mvn -o -q test -DskipTests=false \
  -Dtest='FindingRemediationWorkflowTest,Finding*Test,ComponentFactsTest,SourceFactsTest,SuppressionTest,BuildFileTest,Recipe*Test,BaselineCheckTest,RemediationCheckTest,VerdictMaskTest' \
  -Dsurefire.failIfNoSpecifiedTests=false
```

- `FindingRemediationWorkflowTest`는 `ScriptedChatModel`로 Agent 답을 미리 정해 두고, 처음부터 최종 승인까지 흐름을 돌립니다. 부팅 시 정의 검증과 Tool 이름 겹침도 이때 확인됩니다.
- 나머지는 Tool을 하나씩 확인하는 단위 시험입니다. 변환, 합치기, 묶기, 예외 설정, 레시피, 기준선 같은 것들입니다.
- `pom.xml`이 기본으로 테스트를 건너뛰므로 `-DskipTests=false`가 꼭 있어야 합니다.
- 계획서에는 마지막 기록 기준으로 98건 통과라고 되어 있습니다. 정의 개수를 테스트에서 단정하지 않는 것이 규칙입니다.

## 방법 2. 실제 LLM으로 끝까지 한 번 돌리기 (비용 발생)

실제 서버를 띄우지 않고 시험 틀(`FindingRemediationRealRunTest`)로 돌리는 방식입니다. 지난 실행은 한 번에 약 $0.18~0.20, 5~25분 걸렸습니다.

**1) 작업 폴더를 준비합니다.** 소스 루트 밖에 둬야 합니다. 폴더 안에는 두 가지를 둡니다.

- `00.request.md`: 요청서
- `scan/`: 점검 결과 파일들(SARIF, SonarQube JSON, Dependency-Check JSON 등)

요청서는 `## 제목` 아래에 값을 적는 모양입니다. 지난 실행(`temp/rem-run-20261225/work-g/00.request.md`)을 복사해 고치면 쉽습니다.

| 칸 | 필수 | 내용 |
|---|---|---|
| `## 프로젝트ID` | 필수 | knowledge에 분석된 프로젝트 ID |
| `## 가이드 문서 묶음` | 필수 | 가이드 문서 묶음 이름 |
| `## 소스 루트` | 필수 | 대상 앱 소스 경로 |
| `## 빌드 명령` | 선택 | 예: `mvn -o -q -DskipTests package` |
| `## 재점검 명령` | 선택 | `{workDir}`, `{scanDir}` 자리표시를 쓸 수 있음 |
| `## 확인 명령` | 선택 | 조치 뒤 작업 사본에서 돌릴 명령. 예: `mvn -o -q test` |
| `## 판정 저장 폴더` | 선택 | 지난 판정을 다시 쓰는 폴더 |
| `## 값 목록` | 예외 형식만 필수 | `\| 종류 \| 값 \|` 표. 종류는 저장소, 라이브러리 폴더, 의존성 트리, 빌드 결과, 정책 파일, 변환 규칙, 예외 형식 |

**2) 선행 조건을 확인합니다.**
- dstone-knowledge(4081)가 떠 있어야 하고, 대상 프로젝트가 분석되어 있어야 합니다. 지금 4081은 떠 있습니다.
- LLM 키가 `conf/env.properties`에 있어야 합니다.
- 메모리를 많이 쓰는 작업이므로 다른 무거운 작업과 겹치지 않게 합니다.

**3) 실행합니다.**
```bash
cd /app/dstone/dstone-ai-engine
mvn test -DskipTests=false -Dtest=FindingRemediationRealRunTest \
  -Ddstone.ai.test.llmcall=true \
  -Dremediation.workDir=/app/dstone/temp/<새 작업 폴더>
```
- 승인은 자동으로 고릅니다. 신뢰도 낮음은 '계속', 묶음 승인은 '조치 진행', 최종은 '승인'입니다.
- 승인마다 그때까지의 state 요약이 출력됩니다.
- `remediation.workDir`를 안 주면 테스트가 그냥 건너뜁니다.

**4) 결과를 봅니다.**
- `remediation/`: 검출 목록, 묶음, 판정, 레시피, 예외 설정, 보고서
- `dev-resources/`: 바뀐 파일
- 보고서에서 재점검으로 사라진 건과 남은 건, 새로 생긴 건, 빌드와 확인 명령 통과 여부를 봅니다.

**주의할 점**
- 같은 입력으로 반복할 때는 `판정 저장 폴더`를 새 폴더로 바꿔야 합니다. 안 바꾸면 지난 판정을 재사용해서 LLM을 다시 부르지 않습니다.
- 실패하면 프롬프트를 고치기 전에 원인부터 분류합니다(엔진, 입력, Tool, Workflow 구조, Skill, 모델, 프롬프트). 기준은 `ai-engine-agent-principles.md`입니다.
- Agent를 고쳤을 때 확인하는 방법은 한 번 먼저 돌려 보고, 애매할 때만 한 번 더 돌리는 것입니다. 이렇게 하면 비용이 덜 듭니다.

## 방법 3. 화면에서 직접 실행하기

실제 사용 모양 그대로 확인하고 싶을 때 씁니다.

1. 시험용 사본을 다른 포트로 띄웁니다. 실행 중인 `target/*.jar`를 그 자리에서 다시 빌드하면 안 됩니다. 지금 8081은 비어 있고 8181만 떠 있으니, 8181을 쓰는 사본이 맞는지 먼저 확인하세요.
2. 브라우저에서 `http://localhost:<포트>/ai/workflow/workflow.html`을 엽니다. 로그인은 `admin`/`admin1234`이거나, 이미 바꾸셨다면 바꾼 비밀번호입니다.
3. Workflow 목록에서 `finding-remediation-workflow`를 고르고, 입력칸에 작업 폴더의 절대경로 하나만 넣어 실행합니다.
4. 중간에 승인 요청이 뜨면 화면에서 직접 고릅니다. 여기서 처음 보는 형식의 변환 규칙, 묶음별 조치, 결정 필요 사항을 실제로 판단해 볼 수 있습니다.
5. 도중에 멈춘 실행은 일시정지, 재개, 되감기를 쓸 수 있습니다. 실행 이력은 '실행 관리' 화면에서 봅니다.

## 어떤 방법을 쓸지

| 상황 | 권장 |
|---|---|
| Tool이나 정의 파일을 고쳤을 때 | 방법 1 |
| Agent 프롬프트나 Skill을 고쳤을 때 | 방법 1을 통과한 뒤 방법 2를 한 번 |
| 승인 화면이나 사용 흐름을 확인할 때 | 방법 3 |
| 처음 해 보는 경우 | 방법 1 → 방법 2(지난 `work-g` 요청서를 복사해서) |

## 확인해 둘 것

- 지난 실행에 쓴 시험 앱과 점검 결과는 `temp/rem-run-20261225/`에 있습니다. `temp/`는 언제든 지워질 수 있고 git에 올라가지 않습니다. 새 시험 재료는 `temp/` 아래에만 만들고, 저장소에는 범용 시험 파일만 둡니다.
- 현재 git에는 `sm-workflow` 쪽 수정이 많이 쌓여 있지만, 이 Workflow(`workflows/remediation/`)는 수정 목록에 보이지 않았습니다. 다만 목록이 잘려 있어서 `git status`로 한 번 확인해 보세요.

원하시면 새 시험용 요청서와 작업 폴더를 `temp/` 아래에 만들어 방법 1부터 같이 돌려 보겠습니다.

---

## 질문

00.request.md 에 적을 내용을 자세히 설명해줘.

---

## 답변

실제 Workflow가 요청서를 어떻게 읽고 검사하는지 확인하고 설명하겠습니다.

---

## 답변

# `00.request.md` 작성 가이드

`finding-remediation-workflow.yml`의 step01~step77(요청서 읽기)과 step02(요청서 확인), 그리고 지난 실행의 요청서 `temp/rem-run-20261225/work-g/00.request.md`를 근거로 정리했습니다.

## 1. 기본 규칙

- 위치는 작업 폴더 바로 아래 `<작업폴더>/00.request.md`입니다. Workflow 입력으로 이 작업 폴더의 절대경로 하나를 넘깁니다.
- 칸은 `## 제목` 줄과 그 아래 내용으로 이루어집니다. 제목 글자가 정확히 같아야 읽힙니다. 예를 들어 `## 소스 루트`를 `## 소스루트`로 쓰면 못 찾습니다.
- 첫 줄의 `# 검출 목록 일괄 조치 요청서` 같은 큰 제목은 읽는 쪽에서 쓰지 않습니다. 있어도 없어도 됩니다.
- 경로는 모두 절대경로로 씁니다. 예외는 `빌드 결과`로, 소스 루트 기준 상대경로입니다.
- 작업 폴더는 소스 루트 바깥에 둡니다. 기준선과 확인 단계가 소스를 작업 사본으로 복사하기 때문입니다.
- 작업 폴더에는 `scan/` 폴더도 있어야 합니다. 점검 결과 파일은 여기에 넣고, 요청서에는 따로 적지 않습니다.

## 2. 필수 칸 (비어 있으면 step02에서 실패)

### `## 프로젝트ID`
- dstone-knowledge에 분석되어 있는 프로젝트의 ID입니다.
- 소스 위치, 레이어, 호출 관계, 매퍼·화면 연결 같은 사실을 knowledge에서 조회할 때 이 ID를 씁니다.
- 예: `testReactApp`

### `## 가이드 문서 묶음`
- 판정 Agent가 근거로 삼을 가이드 문서 묶음의 이름입니다. 보안 가이드가 대표적입니다.
- knowledge에 올려 둔 문서 묶음 이름과 같아야 합니다.
- 예: `security-guide`

### `## 소스 루트`
- 대상 앱 소스의 최상위 폴더(절대경로)입니다. 폴더가 실제로 있어야 하고, 없으면 step02가 "폴더가 없습니다"로 막습니다.
- 예: `/app/dstone/temp/rem-run-20261225/app`

### `## 값 목록` 안의 `예외 형식` 행 (최소 1개)
- 칸 자체는 없어도 되지만, 이 표에 `예외 형식` 행이 하나도 없으면 step02가 막습니다. 사실상 필수입니다.

## 3. 선택 칸 (없어도 되고, 있으면 단계가 더 깊어짐)

### `## 빌드 명령`
- 기준선을 만들 때 소스를 한 번 빌드하는 명령입니다. 작업 사본에서 실행됩니다.
- 예: `mvn -o -q -DskipTests package`
- 없으면 빌드 없이 기존 산출물을 씁니다. 산출물이 소스보다 오래됐으면 점검 결과를 믿기 어려우니 가능하면 적습니다.

### `## 재점검 명령`
- 조치를 적용한 뒤 점검 도구를 다시 돌려서 건수가 줄었는지 확인하는 명령입니다.
- `{workDir}`(조치가 적용된 작업 사본)와 `{scanDir}`(새 점검 결과를 쓸 폴더) 자리표시를 쓸 수 있습니다. 예: `/경로/rescan.sh {workDir} {scanDir}`
- 이 명령이 있어야 보고서에 "사라진 건 / 남은 건 / 새로 생긴 건"이 나옵니다. 지난 실행에서는 점검 도구가 Windows PC에 있어서 넘겨 주는 스크립트를 썼습니다.
- 없으면 재점검 없이 빌드·확인만 합니다.

### `## 확인 명령`
- 조치 후 작업 사본에서 돌릴 명령입니다. 단위 시험 명령이 전형적입니다. 예: `mvn -o -q test`
- 요청서에서는 이 명령으로 고친 결과가 깨지지 않았는지 봅니다. 테스트 서버 확인은 하지 않기로 했으므로(12-25 결정) 이 칸이 그 역할을 대신합니다.

### `## 판정 저장 폴더`
- 묶음 판정과 레시피를 저장해 두는 폴더입니다. 같은 패턴이 다시 나오면 지난 판정을 재사용해서 LLM 호출을 줄입니다.
- 새로 시험할 때는 폴더를 비우거나 새 폴더를 쓰세요. 이전 판정이 남아 있으면 Agent를 안 거치고 넘어갑니다.

### `## 값 목록`
`| 종류 | 값 |` 두 열짜리 표입니다. 같은 종류를 여러 행에 적을 수 있습니다.

| 종류 | 값 | 설명 |
|---|---|---|
| `저장소` | 배포 버전을 확인할 저장소 주소 | 라이브러리 해결 버전을 계산할 때 씁니다. Maven은 주소만, npm은 `npm:` 접두어를 붙입니다. |
| `라이브러리 폴더` | jar가 들어 있는 폴더 | 현재 쓰는 라이브러리 목록을 확인할 때 씁니다. |
| `의존성 트리` | 의존성 트리 출력 파일 | 어느 의존성이 끌고 오는지를 보고 조치 경로를 정합니다. |
| `빌드 결과` | 컴파일 결과 위치(소스 루트 기준 상대경로) | 예: `target/classes` |
| `정책 파일` | 고치지 않기로 한 것을 적은 정책 파일 | 여기 걸린 검출은 판정하지 않고 예외 설정에 남깁니다. |
| `변환 규칙` | 승인했던 변환 규칙 파일이나 폴더 | 처음 보는 형식의 점검 결과를 지난번 승인한 규칙으로 바로 변환하게 합니다. |
| `예외 형식` | 만들 예외 설정 형식 | **필수.** `sarif`, `dependency-check-xml`, `findbugs-filter`, `sonar-properties` 중에서 고릅니다. 현장에서 쓰는 도구에 맞춰 여러 행을 적습니다. |

## 4. 작성 예시 (지난 실행 요청서를 바탕으로 정리)

```markdown
# 검출 목록 일괄 조치 요청서

## 프로젝트ID
testReactApp

## 가이드 문서 묶음
security-guide

## 소스 루트
/app/dstone/temp/rem-run-20261225/app

## 빌드 명령
mvn -o -q -DskipTests package

## 재점검 명령
/app/dstone/temp/rem-run-20261225/rescan/rescan.sh {workDir} {scanDir}

## 확인 명령
mvn -o -q test

## 판정 저장 폴더
/app/dstone/temp/rem-run-20261225/store-new

## 값 목록
| 종류 | 값 |
|---|---|
| 저장소 | https://repo.maven.apache.org/maven2 |
| 저장소 | npm:https://registry.npmjs.org |
| 라이브러리 폴더 | /app/dstone/temp/remediation-data/libs/testReactApp |
| 의존성 트리 | /app/dstone/temp/rem-test/tree.txt |
| 빌드 결과 | target/classes |
| 예외 형식 | sarif |
| 예외 형식 | dependency-check-xml |
| 예외 형식 | findbugs-filter |
| 예외 형식 | sonar-properties |
```

## 5. 처음 시험할 때 권하는 최소 구성

가장 단순하게 시작하려면 아래만 있어도 step02를 통과합니다.

```markdown
## 프로젝트ID
(분석된 프로젝트 ID)

## 가이드 문서 묶음
(문서 묶음 이름)

## 소스 루트
(소스 절대경로)

## 값 목록
| 종류 | 값 |
|---|---|
| 예외 형식 | sarif |
```

빌드·재점검·확인 명령이 없으면 보고서의 "컴파일·재점검"과 "확인 명령" 항목이 빈 채로 나옵니다. 흐름 확인이 목적이면 이 구성으로 충분합니다. 조치가 실제로 효과가 있었는지까지 보려면 빌드·재점검·확인 명령을 추가하세요.

## 6. 자주 하는 실수

| 증상 | 원인 |
|---|---|
| step02에서 "요청서에 꼭 있어야 하는 칸이 비었습니다" | 필수 3칸 중 하나가 비었거나, `예외 형식` 행이 없음 |
| step02에서 "폴더가 없습니다" | 소스 루트 경로 오타, 또는 작업 폴더에 `scan/`이 없음 |
| 선택 칸을 적었는데 무시됨 | `## ` 제목 글자가 다름(띄어쓰기 포함) |
| 값 목록이 비어 읽힘 | 표 머리가 `\| 종류 \| 값 \|`이 아님 |
| 새 시험인데 LLM이 안 불림 | `판정 저장 폴더`에 지난 판정이 남아 있어 재사용됨 |

## 7. 확인하지 못한 부분

- `재점검 명령`의 자리표시가 `{workDir}`, `{scanDir}` 두 개라는 것은 지난 요청서와 스크립트 사용례로 확인했습니다. 다른 자리표시가 더 있는지는 `RemediationCheckTool` 소스를 보지 않아 모릅니다.
- `정책 파일`의 내부 형식은 이번에 확인하지 않았습니다. 필요하시면 `FindingPolicy` 쪽을 읽고 정책 파일 작성법도 따로 설명하겠습니다.

원하시면 지금 `temp/` 아래에 새 작업 폴더와 요청서를 만들어 드리겠습니다. 그때 프로젝트 ID와 소스 경로, 그리고 `scan/`에 넣을 점검 결과 파일 위치를 알려 주시면 됩니다.
