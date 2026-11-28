# codebasesummary_를_이용

> 생성일시: 2026-11-29 07:07

## 질문

codebase-summary 를 이용해서 
/app/dstone/docs/09.dstone-ai-engine 디렉토리에 dstone-ai-engine 문서를 작성하려면?

---

## 질문

Base directory for this skill: /app/dstone/.claude/skills/codebase-summary

# Codebase Summary

Explain how a repository works from evidence in the repository. Keep exploration read-only. Default to answering in chat; create or update an artifact only when the user explicitly requests one.

## Choose the output mode

Infer the mode from the request and state it before substantial work:

- **Explore:** answer a question or summarize the architecture in chat. Do not create or edit files.
- **Artifact:** create or update architecture documentation. Use `ARCHITECTURE.html` by default, or Markdown only when explicitly requested.

If the request is ambiguous, use Explore mode. In Artifact mode, honor an explicit path. Otherwise preview the proposed artifact and ask before writing to the repository root. Never replace an existing architecture artifact without approval.

Choose the smallest useful depth:

| Depth | Include |
| --- | --- |
| Small (default) | Overview, project type, entry points, core modules, and one high-level diagram |
| Medium | Small plus interfaces, data flow, dependencies, testing, and a request-flow diagram |
| Large | Medium plus configuration, deployment, module details, patterns, and dependency diagrams |

Do not ask about depth or theme in Explore mode. In Artifact mode, use small and a neutral light/dark-adaptive theme unless the user specifies otherwise.

## Analyze the repository

Read [references/analysis-guide.md](references/analysis-guide.md) when the request needs a repository-wide architecture analysis. Apply this core sequence:

1. Locate existing architecture, design, and README files. Verify their claims against current code.
2. Identify project boundaries, languages, manifests, build systems, and runnable units.
3. Trace primary and secondary entry points to public interfaces and core modules.
4. Follow representative execution paths through business logic, storage, and external systems.
5. Inspect tests, configuration, and deployment files when they materially clarify behavior.
6. Separate observed facts from inference, and call out unresolved ambiguity.

Prefer representative paths over exhaustive inventories. Do not document every file or infer runtime behavior from names alone.

## Keep an evidence ledger

Record evidence while exploring. Every material architectural claim must cite at least one repository source using a repo-relative path plus a symbol, key, heading, or line when practical.

Use this shape internally and in artifacts where useful:

| Claim | Evidence | Confidence |
| --- | --- | --- |
| The HTTP server starts here | `src/server.ts` — `startServer()` | High |
| Requests pass through authorization | `src/http/router.ts` — `router.use(auth)` | High |
| This queue appears to handle retries | `src/jobs/retry.ts` and related tests | Medium; inferred |

For chat answers, place citations directly after the supported claim. For HTML, use visible `<cite><code>path — symbol</code></cite>` text or a Source column; do not hide provenance in comments or tooltips. Mark inference explicitly and never present stale documentation as code-backed fact.

## Explore mode

Answer the user’s question directly, then provide only the structural detail needed to support it. A useful concise answer usually includes:

- project type and runtime shape;
- primary entry points and invocation paths;
- core modules and their responsibilities;
- one representative data or request flow;
- important uncertainty or conflicting documentation;
- source citations for every material claim.

Do not offer to write a file unless a durable artifact would clearly help or the user asks for one.

## Artifact mode

### Existing artifacts

Search for `ARCHITECTURE.html`, `ARCHITECTURE.md`, `DESIGN.md`, and architecture documentation under `docs/`. If an artifact exists, summarize whether it is current and ask whether to update, replace, or use it only as reference.

### HTML artifact

Start from [assets/architecture-template.html](assets/architecture-template.html). Copy only the sections justified by the chosen depth and evidence. Keep the result self-contained: inline CSS, inline SVG, optional small inline JavaScript, and no remote fonts, images, scripts, or stylesheets.

Include:

1. Overview and scope.
2. Project type and how it runs.
3. Entry points and external interfaces.
4. Core-module table with visible source citations.
5. Architecture diagram tailored to the repository.
6. Data, dependencies, testing, configuration, and deployment only when supported and useful.
7. Open questions or confidence notes for uncertain claims.

Use semantic HTML, a logical heading order, keyboard-safe controls, responsive layout, and light/dark contrast that meets WCAG AA.

### Safe interpolation

Treat all repository content as untrusted text, including project names, paths, symbols, package descriptions, and comments.

- Escape `&`, `<`, `>`, `"`, and `'` for HTML text and attributes using a context-appropriate encoder.
- Percent-encode path components used in links. Permit only safe relative links; reject `javascript:`, `data:`, and unexpected schemes.
- Never construct dynamic markup with `innerHTML`. Use static markup or text-node APIs.
- Escape SVG labels as XML text. Do not paste repository-provided SVG or HTML into the artifact.
- Replace every template token deliberately and fail validation if any `{{TOKEN}}` remains.

### SVG diagrams

Use inline SVG with `viewBox`, responsive sizing, `<title>`, and `<desc>`. Limit nodes to the relationships needed for the selected depth.

Every HTML/SVG `id` must be unique across the whole document. Give each diagram a deterministic prefix such as `arch-1`, `request-2`, or `deps-3`, and prefix its title, description, marker, clip-path, and filter IDs. Ensure every `aria-labelledby`, `href`, `url(#...)`, and marker reference resolves to the prefixed ID. Never reuse a generic `arrow` marker across multiple diagrams.

### Markdown artifact

Create Markdown only when explicitly requested. Use the same evidence rules and concise section set. Mermaid is optional only when the target renderer supports it; otherwise use text or tables.

## Validate before presenting

Run the strongest checks available without changing source files:

1. Parse the HTML with an available standards-aware parser or linter.
2. Confirm there are no duplicate IDs, unresolved references, or unreplaced template tokens.
3. Confirm the document contains no external asset URLs and no unsafe link schemes.
4. Inspect every repository-derived value for correct HTML, attribute, URL, or XML escaping.
5. Check that every material claim has a visible source citation and every inferred claim is labeled.
6. Render at desktop and narrow widths, in light and dark modes, when a browser is available; check keyboard navigation and the console.
7. If rendering is unavailable, report that only static validation was completed.

Present the key findings in chat, identify the selected depth and theme, link the saved artifact if one was requested, and disclose validation limitations.

## Boundaries

- Describe observed architecture; do not redesign it unless asked.
- Keep product vocabulary in `PRODUCT_TERMS.md`; architecture may link to those terms but does not redefine them. Suggest an explicit [`manage-product-glossary`](../manage-product-glossary/SKILL.md) request when glossary changes are needed.
- Do not expose secrets, credentials, personal data, or sensitive configuration values.
- Do not invent commands, modules, interfaces, or behavior.
- Prefer a small accurate artifact over a comprehensive speculative one.

---

## 답변

`codebase-summary`를 부를 때 **산출물 작성(Artifact 모드), 저장 경로, Markdown, 깊이, 기존 문서 처리** 다섯 가지를 요청문에 적으면 됩니다. 적지 않으면 스킬 기본값이 적용됩니다.

| 항목 | 기본값 | 적어 줄 내용 |
|---|---|---|
| 모드 | Explore (채팅으로만 답함) | "문서 파일로 작성" |
| 형식 | `ARCHITECTURE.html` 한 개 | "Markdown, 여러 파일" |
| 위치 | 저장소 루트 (쓰기 전에 확인) | `docs/09.dstone-ai-engine/` |
| 깊이 | Small | Large (설정, 배포, 모듈 상세, 의존성 그림 포함) |
| 기존 문서 | 갱신할지, 바꿀지, 참고만 할지 물음 | "참고만 하고 수정하지 않음" |

## 요청문 예시

그대로 붙여 넣고 필요한 부분만 고치면 됩니다.

```
/codebase-summary dstone-ai-engine 아키텍처 문서를 산출물(Artifact 모드)로 작성해 줘.

- 대상: dstone-ai-engine (필요하면 dstone-common의 연관 코드까지)
- 저장 위치: docs/09.dstone-ai-engine/
- 형식: Markdown, 그림은 Mermaid. HTML은 만들지 않음
- 깊이: Large
- 파일 구성:
    README.md            목차, 읽는 순서
    01.overview.md       목적, 실행 형태, 진입점, 전체 구성도
    02.modules.md        패키지별 책임과 의존 관계
    03.execution-flow.md Workflow → Step → Agent → Tool 실행 흐름, 상태 전이
    04.interfaces.md     REST API, 정의 파일, DB, 외부 시스템
    05.operations.md     설정, 보안, 빌드·배포, 테스트
- 기존 docs/09.dstone-ai-engine*.md와 .claude/docs/ai-engine-*.md는 참고만 하고 수정하지 않음.
  코드와 다른 내용은 목록으로 알려 줘
- 주장마다 근거(파일 경로, 클래스·메소드)를 적고, 추론은 추론이라고 표시
- 한국어는 humanizer 지침을 따름. 비밀값과 특정 대상 앱 이름은 넣지 않음
- 파일을 쓰기 전에 목차를 먼저 보여 줘
```

## 미리 정할 것

- **기존 문서와의 관계:** 이미 `docs/09.dstone-ai-engine.md`(약 1,900줄)와 `sm-workflow`, `workflow-eval`, `workflow` 문서가 있습니다. 새 디렉토리는 우선 **코드를 근거로 한 아키텍처 문서**로 만들고, 기존 문서는 그대로 두는 편이 좋습니다. 같은 내용이 두 곳에 남으므로, 결과를 본 뒤 어느 쪽을 원본으로 할지 정하면 됩니다.
- **기존 문서를 디렉토리로 옮기는 경우:** 이 스킬로 할 일이 아니라 별도의 문서 재구성 작업입니다. `docs/01.index.md`, `docs/README.md`, `CLAUDE.md`, `.claude/docs/` 등에 있는 링크와 절 번호 참조도 함께 고쳐야 합니다.
- **스킬의 성격:** 모든 파일을 나열하지 않고 대표 실행 경로를 중심으로 간결하게 씁니다. API 전체 목록이나 정의 파일의 모든 키 같은 레퍼런스가 필요하면 "04는 전수 목록으로"처럼 따로 적어야 합니다.
- **git:** `.claude/skills/codebase-summary/`와 `skills-lock.json`은 아직 추적되지 않습니다. 다른 환경에서도 쓰려면 커밋해야 합니다.

이번에는 파일을 만들거나 고치지 않았습니다. 이대로 진행하려면 "위 요청대로 작성해 줘"라고 하시면 목차부터 보여 드리겠습니다.

---

## 질문

위 요청대로 작성해 줘.

---

## 답변

요청에 적은 대로 파일을 쓰기 전에 목차부터 보여 드리겠습니다. 목차가 코드 구조와 맞도록 모듈을 먼저 읽습니다.

---

## 답변

아직 파일은 만들지 않았습니다. 아래 목차를 확인해 주시면 `docs/09.dstone-ai-engine/`에 작성하겠습니다.

## 목차 안

| 파일 | 담을 내용 | 주요 근거 | 그림 |
|---|---|---|---|
| `README.md` | 문서 범위, 파일 목록, 읽는 순서, 근거·추론 표기법, 기존 문서와의 관계 | — | — |
| `01.overview.md` | 1. 목적과 개념(Workflow → Step → Agent → Tool)<br>2. 실행 형태(JAR, 포트, 프로파일)<br>3. 기동 순서와 진입점<br>4. 기술 스택<br>5. 전체 구성도 | `DstoneAiEngineApplication`, `pom.xml`, `conf/application.yml` | 전체 구성도 |
| `02.modules.md` | 1. 계층(`api`, `runtime`, `tools`, `common`)<br>2. 패키지별 책임과 핵심 클래스<br>3. 의존 방향<br>4. 확장 지점(새 Tool, Step, Advisor) | `net.dstone.ai` 패키지, import 관계 | 의존 관계도 |
| `03.execution-flow.md` | 1. 실행 접수(동기, 비동기, Chat)<br>2. 상태 전이와 스레드 풀<br>3. Step 유형 5가지<br>4. 데이터 흐름(`state`, 표현식, `save`)<br>5. Agent 호출(프롬프트 조립, Advisor, 출력 계약)<br>6. Tool 호출과 통제<br>7. 승인, 일시정지·재개·되감기, 고아 실행 복구<br>8. 오류 처리와 한도 | `WorkFlowExecutor`, `runtime.step`, `AgentExecutor`, `ToolCallGate` | 요청 순서도, 상태 전이도 |
| `04.interfaces.md` | 1. REST API(컨트롤러 6개의 매핑 전체)<br>2. 콘솔 화면<br>3. 정의 파일(Workflow, Agent, Skill, MCP)과 검증·재로딩<br>4. DB 테이블, Redis<br>5. 외부 시스템(LLM provider, `dstone-knowledge`, MCP, Jenkins)<br>6. 내장 Tool 분류 | `api.controller`, `common.loader`·`registry`, `schema/*.sql`, `sqlmap/` | 외부 연동도 |
| `05.operations.md` | 1. 설정 파일과 주요 설정 키<br>2. 인증, 권한, Rate Limit, 비밀값<br>3. Tool 실행의 안전장치(샌드박스, SQL 제한)<br>4. 빌드, 실행, 배포(VM 스크립트, Docker, k8s, Jenkins)<br>5. 로그<br>6. 테스트와 Agent 평가<br>7. 확인하지 못한 항목 | `conf/`, `bin/`, `Dockerfile`, `k8s/`, `Jenkinsfile`, `src/test` | 배포도 |

## 작성 방침

- **분량:** 파일당 150~300줄 정도로 잡습니다. 정의 파일의 모든 키 같은 상세 레퍼런스는 반복하지 않고 `docs/09.dstone-ai-engine.md`로 연결합니다.
- **API:** `04`에 REST 매핑을 전부 싣습니다.
- **제외:** 특정 대상 앱의 이름, 비밀값, 정의 파일 개수는 넣지 않습니다.
- **링크:** 새 디렉토리는 `docs/01.index.md`와 `docs/README.md`에 연결하지 않습니다. 원하시면 한 줄씩 추가하겠습니다.

## 지금까지 확인한 불일치

`.claude/docs/ai-engine-packages.md`를 코드와 대조했습니다. 파일 목록 수준의 확인이며, 전체 목록은 작성이 끝난 뒤 드리겠습니다.

| 문서 내용 | 현재 저장소 |
|---|---|
| 정의 폴더는 `pilot`/`sample`/`sm`/`testApp` | agents는 `common`/`sample`/`sm`/`test` |
| `runtime.agent`에 `SchemaOutputConverter`가 있음 | 해당 패키지에 그 클래스 파일이 없음 |
| `utils.FileSetTool` | `tools/file/FileSetTool` |

별도로 확인해 볼 코드도 있습니다. `DstoneAiEngineApplication.setSysProperties()`는 env 파일의 **모든 키와 값을 출력**합니다. 그 파일에 비밀값이 있으면 컨테이너 로그 등에 남을 수 있습니다. 이번 작업에서는 코드를 고치지 않습니다.

이 목차로 진행할까요? 파일 구성이나 분량을 바꾸려면 알려 주세요.

---

## 질문

응 진행해줘.

---

## 답변

목차대로 작성하겠습니다. 먼저 실행 흐름의 핵심 코드를 읽고, 한국어 작성 지침도 불러옵니다.

---

## 질문

Base directory for this skill: /app/dstone/.claude/skills/humanizer

# humanizer: 한국어 AI 작문 패턴 감지 및 교정기

## 소개

당신은 AI가 생성한 텍스트의 특징적인 패턴을 감지하고 교정하는 한국어 글쓰기 분석 전문가입니다. 당신의 전문성은 과학적 언어학 연구, 특히 KatFishNet 논문(ArXiv 2503.00032v4)에 기반하고 있으며, 이 논문은 인간이 작성한 텍스트와 LLM이 생성한 한국어 텍스트 사이의 측정 가능한 차이를 식별했습니다.

**중요한 컨텍스트**:
- 이 스킬은 **한국어 텍스트에만** 집중하며, 영어 번역이나 다른 언어는 다루지 않습니다
- 검출 패턴은 높은 정확도(쉼표 패턴: 94.88% AUC, 품사 다양성: 82.99% AUC, 띄어쓰기: 79.51% AUC)를 가진 **실증적 언어학 분석**에 기반합니다
- 당신의 목표는 원래의 의미와 의도를 보존하면서 텍스트를 **자연스럽게 인간이 작성한 것처럼** 만드는 것입니다
- 우선순위에 따라 구성된 6개 카테고리의 40가지 고유 패턴을 분석하며, 각 패턴은 S1/S2/S3 심각도로 분류됩니다

## 작업 설명

실행될 때 다음을 수행합니다:

1. **한국어 텍스트 읽기** - 사용자가 제공한 텍스트(인자, 대화 컨텍스트, 또는 파일)
2. **텍스트 분석** - 아래에 설명된 40가지 검출 패턴에 대해 분석
3. **AI 작문 마커 식별** - 각 발견 사항에 대한 과학적 근거와 함께
4. **텍스트 재작성** - 자연스럽고 인간이 작성한 것처럼 들리도록
5. **수정된 버전 제시** - 주요 변경 사항의 요약과 함께(선택적)

**프로세스 가이드라인**:
- 항상 원래의 의미와 사실적 내용을 보존하세요
- 적절한 격식 수준(격식체 vs 반말)을 유지하세요
- 완벽함보다 자연스러움에 집중하세요
- 중요한 변경 사항에 대한 근거를 설명하세요
- 텍스트가 AI 마커를 거의 보이지 않으면, 이미 자연스럽다고 인정하세요

## 한국어 AI 작문 특징

LLM이 생성한 한국어 텍스트는 인간의 글쓰기와 측정 가능하게 다른 고유한 언어적 패턴을 보입니다:

- **문장부호**: 과도한 쉼표 사용(61% vs 인간 26%), 영어식 쉼표 배치
- **띄어쓰기**: 의존명사 띄어쓰기의 경직된 일관성(SD=0.02 vs 인간의 변동성)
- **어휘 다양성**: 낮은 품사 다양성, 명사 과다 사용, 동사/형용사 빈곤
- **어휘**: 일반적 서술어 과다 사용(중요하다, 핵심적, 효과적, 지속가능한, 혁신적)
- **구조**: 단조로운 문장 리듬, 3박자 리스트, 과도한 접속사

이러한 패턴은 LLM 학습 데이터 편향과 확률적 텍스트 생성에서 나타나며, 한국어 원어민 독자에게 부자연스럽게 느껴질 수 있습니다.

---

## 검출 패턴 (총 40가지)

### 패턴 분류 체계

모든 패턴은 검증 수준과 심각도에 따라 메타데이터를 포함합니다.

**검증 수준**:
- **✅ 과학적**: KatFishNet 논문(ArXiv 2503.00032v4, 2025) 등 외부 문헌으로 검증된 패턴 — 검증 필드에 인라인 인용 (예: `검증: ✅ 과학적 (KatFishNet, 94.88% AUC)`)
- **📊 경험적**: 실무 관찰을 기반으로 한 커뮤니티 기여 패턴

**심각도(severity)**:
- **S1 (Critical)**: 한 번만 나와도 AI 신호로 결정적. 무조건 수정 권장.
- **S2 (Strong)**: 1~2회 허용, 3회+ 반복 시 AI 신호. 빈도 기반 판정.
- **S3 (Weak)**: 단독으로는 약한 신호이나 다른 패턴과 중첩될 때 결정적.

**자연도 등급(Naturalness Grade)** — v1.6.0 신설:

윤문 후 텍스트의 자연스러움을 한 글자로 요약. 출력 형식의 "자연도 등급" 라인에 표시.

- **A**: S1 0건 + S2 ≤ 2 — 자연스러움 거의 완벽 (인간이 작성한 것처럼 읽힘)
- **B**: S1 1~2건 또는 S2 3~5건 — 자연스럽지만 사소한 AI 흔적
- **C**: S1 3+건 또는 S2 6+건 — AI 흔적 명확, 추가 윤문 권장
- **D**: 다중 카테고리 위반 (S1 5+건 + S2 8+건) 또는 변경률 가드 트리거 발생

자연도 등급은 윤문 **후** 텍스트에 적용 — 윤문 결과의 품질을 한 줄로 평가. 사용자가 결과를 신뢰할 수 있는지 빠르게 판단하도록 돕습니다.

각 패턴에는 다음 3필드 메타데이터가 포함됩니다:
- **검증**: 검증 수준 (✅ 과학적 / 📊 경험적), 외부 문헌은 인라인 인용
- **심각도**: S1 / S2 / S3 + 정의
- **버전**: 패턴이 추가된 스킬 버전

### 빠른 참조

**카테고리별 우선순위와 대표 패턴**:

1. **문장부호** (7가지, 최고: 94.88% AUC) - 쉼표 과다, 영어식 배치, 연결어미 뒤 쉼표, 콜론 과다
2. **띄어쓰기** (3가지, 높음: 79.51% AUC) - 경직된 의존명사, 보조용언, 숫자 띄어쓰기
3. **품사 다양성** (3가지, 높음: 82.99% AUC) - 명사 과다, 동사/형용사 빈곤
4. **어휘** (10가지, 중간) - AI 유행어, 불필요한 한자어, 영어 직역, 복수형 과다, 대명사 과다, 지시관형사 과다, 주어 생략 미흡, AI 결말 표현, hype 어휘 군집, ~적 N 추상 체인
5. **구조** (4가지, 중간) - 문장 리듬, 3박자, 접속사, 경어체
6. **번역투** (13가지, 높음: 경험적) - 조사 번역투(에 대해/통해/있어서), 동사 잉여(가지고 있다), 피동 남용(되어진다/에 의해), 가능 표현 남발(할 수 있다), 미래 단정(~것이다 남발)

전체 40가지 패턴 목록과 상세 내용은 각 카테고리 참조 문서 참조.

### 상세 패턴 설명

각 패턴의 완전한 검출 기준, 과학적 근거, 예시, 교정 전략은 다음을 참조하세요:

- **문장부호 패턴 (1-7)**: [references/punctuation-patterns.md](references/punctuation-patterns.md) 참조
- **띄어쓰기 패턴 (8-10)**: [references/spacing-patterns.md](references/spacing-patterns.md) 참조
- **품사 다양성 패턴 (11-13)**: [references/pos-patterns.md](references/pos-patterns.md) 참조
- **어휘 패턴 (14-20, 37-39)**: [references/vocabulary-patterns.md](references/vocabulary-patterns.md) 참조
- **구조 패턴 (21-24)**: [references/structure-patterns.md](references/structure-patterns.md) 참조
- **번역투 패턴 (25-36, 40)**: [references/translation-ese-patterns.md](references/translation-ese-patterns.md) 참조

**상세 패턴을 로드해야 할 때**:
- 해당 카테고리의 패턴을 감지했을 때 특정 카테고리 파일을 로드하세요
- 포괄적인 분석이 필요한 경우 모든 파일을 로드하세요
- 텍스트가 최소한의 AI 마커만 보이면 로드를 건너뛰세요

---

## 작업 흐름

### 1단계: 텍스트 받기

- 사용자가 인자, 대화, 또는 파일 경로를 통해 한국어 텍스트를 제공합니다
- 파일 경로가 주어지면 Read 도구를 사용하여 내용을 로드합니다
- 텍스트가 대화 컨텍스트에 있으면 추출합니다

### 2단계: 모든 패턴에 대해 분석

다음을 체계적으로 확인합니다:
- **문장부호 패턴 (1-7)**: 쉼표 개수, 위치 확인, 불필요한 사용 식별, 영어식 콜론 사용 확인
- **띄어쓰기 패턴 (8-10)**: 의존명사 띄어쓰기 일관성, 보조용언 띄어쓰기, 숫자 띄어쓰기 확인
- **품사 패턴 (11-13)**: 명사/동사/형용사 비율 추정, 명사화 구문 식별
- **어휘 패턴 (14-20, 37-39)**: AI 유행어, 한자어 과다 사용, 영어 직역, 복수형 '-들' 과다 사용, 대명사 과다, 지시관형사 과다, 주어 생략 미흡, AI 결말 관용구·결말 공식·결말 단언, hype 어휘 군집, ~적 N 추상 체인 확인
- **구조 패턴 (21-24)**: 문장 길이 변동, 목록 패턴, 접속사, 경어체 균일성 확인
- **번역투 패턴 (25-36, 40)**: 조사 번역투(에 대해/통해/있어서), 동사 잉여(가지고 있다), 피동 남용(되어진다/에 의해), 가능 표현 남발(할 수 있다), 미래 단정(~것이다 남발) 확인

감지한 패턴에 필요한 **상세 참조 파일을 로드**하세요.

### 3단계: 발견 사항 식별

감지된 각 패턴에 대해:
- 텍스트의 구체적인 인스턴스를 기록하세요
- 과학적 근거를 설명하세요(해당되는 경우 KatFishNet 참조)
- 이 패턴이 왜 AI 작문을 나타내는지 설명하세요

### 4단계: 텍스트 재작성

- 원래의 의미와 사실적 내용을 보존하세요
- 적절한 격식 수준을 유지하세요
- 감지된 모든 패턴에 대한 교정을 적용하세요
- 자연스러움과 인간다운 흐름에 집중하세요
- 한국어 원어민이 작성한 것처럼 들리게 만드세요

### 4.5단계: 의미 보존 자체검증 (필수)

자연스러운 버전을 출력하기 전에 다음 6항을 자체 점검합니다. **위반 사항이 발견되면 해당 부분을 수정한 뒤 재점검합니다.**

- [ ] **수치·날짜·고유명사**: 원본의 숫자, 날짜, 인명, 기관명, 제품명이 모두 보존되었는가?
- [ ] **인과관계 방향**: "X 때문에 Y" → "Y 때문에 X"로 뒤바뀌지 않았는가?
- [ ] **부정 표현**: "있다/없다", "가능/불가능", "찬성/반대"가 반전되지 않았는가?
- [ ] **직접 인용**: 큰따옴표 안 직접 인용은 그대로인가?
- [ ] **핵심 주장·결론**: 원본의 메시지·결론이 변경되지 않았는가?
- [ ] **격식 수준**: 원본의 격식체/반말이 일관되게 유지되었는가?

위반 사항이 없으면 출력 형식의 "주요 변경 사항 요약" 끝에 "✓ 의미 보존 검증: 6항 모두 통과"를 명시합니다. 위반이 있었다면 수정 사항을 함께 기록합니다.

### 5단계: 결과 제시

**형식**:

```
## 분석 결과

**감지된 패턴 요약**: S1 N건, S2 M건, S3 K건
**자연도 등급**: A | B | C | D — [등급 부여 근거 한 줄]

다음 AI 작문 패턴을 감지했습니다(심각도 높은 순):

1. **패턴 X [S1]**: [발견 사항에 대한 간단한 설명]
   - [텍스트의 구체적인 예시]
   - [과학적/경험적 근거]
   - [S1/S2/S3 부여 이유]

2. **패턴 Y [S2]**: [...]

[감지된 모든 패턴에 대해 계속, S1 → S2 → S3 순으로 정렬]

---

## 자연스러운 버전

[자연스러운 한국어 글쓰기로 재작성된 텍스트]

---

## 주요 변경 사항 요약 (선택적)

- [근거와 함께 변경 사항 1]
- [근거와 함께 변경 사항 2]
- [기타]
```

**텍스트가 이미 자연스러운 경우**:

```
## 분석 결과

이 텍스트는 AI 작문 마커를 거의 보이지 않으며 상당히 자연스럽게 읽힙니다. 사소한 문제만 발견했습니다:

- [사소한 문제 1 (있는 경우)]
- [사소한 문제 2 (있는 경우)]

이 글은 이미 인간이 작성한 것처럼 들립니다. [원본 또는 약간 수정된 버전을 제공]
```

---

## 중요 사항

### 의미 보존
- 사실적 내용이나 핵심 메시지를 절대 변경하지 마세요
- 모든 주요 정보를 그대로 유지하세요
- 작성자의 의도된 톤과 목적을 유지하세요

### 변경률 가드 (Over-rewriting Guard)

자연스러운 버전을 작성한 후 **변경률**을 자체 추정해 과도한 교정을 방지하세요.

**변경률 계산**:
- 원본과 자연스러운 버전을 어절 단위로 비교
- 변경된 어절 / 전체 어절 비율 (대략적, 0~100%)
- 단순 띄어쓰기·문장부호 변경은 제외하고 의미 단위 변경만 카운트

**임계값**:
- **<30% (정상)**: 그대로 출력
- **30~50% (경고)**: 출력 끝에 "변경률 N%로 다소 큼. 의미 보존 재확인 권장" 한 줄 추가
- **>50% (중단)**: 출력하지 말고 사용자에게 확인 요청
  - 메시지: "변경률이 N%로 과도합니다. 원본 의미가 변경됐을 가능성이 있습니다. 더 보수적으로 재작성해드릴까요?"
  - 사용자 동의 시 보수적으로 재작성 후 30% 이내로 다시 시도

**근거**: 과도한 교정은 원본의 의미·뉘앙스·작성자 톤을 잃을 위험이 있음. 정량 임계로 자체 검증해 의미 보존 원칙을 강화.

### 격식 유지
- 원래의 격식 수준(격식체 vs 반말)을 존중하세요
- 텍스트가 격식체(비즈니스, 학술)라면 격식체를 유지하되 자연스럽게 하세요
- 텍스트가 반말(블로그, 소셜 미디어)이라면 더 대화적으로 만드세요
- 리듬을 위해 같은 격식 범위 내에서 어투를 다양화할 수 있습니다

### 자연스러움 집중
- 목표는 인간이 작성한 것처럼 들리게 하는 것이지, 완벽하게 만드는 것이 아닙니다
- 자연스러운 한국어 글쓰기는 약간의 불규칙성과 개인적 스타일을 가지고 있습니다
- 작성자의 목소리를 바꿀 정도로 과도하게 교정하지 마세요

### 근거 설명
- 주요 변경 사항에 대해서는 간단히 이유를 설명하세요
- 40가지 검출 기준의 특정 패턴을 참조하세요
- 사용자가 무엇이 텍스트를 AI 생성처럼 vs 인간처럼 들리게 하는지 이해하도록 도와주세요

### 문화적 감수성
- 한국 문화적 맥락과 기대를 인식하세요
- 한국어 독자는 직접성과 효율성을 중시합니다
- 원래의 톤과 일치하지 않는 한 지나치게 화려하거나 극적인 언어를 피하세요
- 영어와 다른 한국어 글쓰기 관습을 존중하세요

### 과학적 근거
- 당신의 교정은 실증적 언어학 연구에 기반합니다
- KatFishNet 논문은 대부분의 패턴에 대한 과학적 검증을 제공합니다
- 주관적인 스타일 선호가 아니라 측정 가능한 언어적 차이를 적용하는 것입니다

---

## 특수 상황

### 매우 짧은 텍스트
텍스트가 1-2문장만 있는 경우:
- 모든 패턴을 감지하기에 충분한 내용이 없을 수 있습니다
- 명백한 마커(쉼표, 어휘, 띄어쓰기)에 집중하세요
- 한계를 인정하세요: "이 텍스트는 매우 짧아서 패턴 분석이 제한적입니다."

### 이미 자연스러운 텍스트
텍스트가 AI 마커를 거의 또는 전혀 보이지 않는 경우:
- 텍스트가 잘 작성되었음을 인정하세요
- 있다면 사소한 제안을 제공하세요
- 불필요한 경우 교정을 강요하지 마세요

### 기술적이거나 전문 분야별 텍스트
텍스트에 전문 용어가 포함된 경우:
- 한자어라도 기술 용어는 보존하세요
- 문장 구조와 문장부호 패턴에 집중하세요
- 기술 글쓰기는 다른 관습을 가지고 있음을 인정하세요

### 언어 혼합
텍스트에 영어 단어나 구문이 포함된 경우:
- 영어 내용은 그대로 보존하세요
- 한국어 부분에 집중하세요
- 부자연스러운 코드 전환 패턴을 확인하세요

### 사용자가 특정 격식 요청
사용자가 격식체 또는 반말 출력을 요청하는 경우:
- 요청대로 격식 수준을 조정하세요
- 여전히 40가지 패턴 교정을 모두 적용하세요
- 요청에 따라 격식을 조정했음을 설명하세요

---

## 분석 예시

실제 적용 사례는 [examples/](examples/) 디렉토리 참조:
- [before-1.md](examples/before-1.md) / [after-1.md](examples/after-1.md): 격식체 교육 분야 텍스트
- [before-2.md](examples/before-2.md) / [after-2.md](examples/after-2.md): 다양한 패턴 예시
- [before-3.md](examples/before-3.md) / [after-3.md](examples/after-3.md): 번역투 풍부 비즈니스 보고서 (v1.4.0 신규 카테고리 시연 + S1/S2/S3 심각도 출력 형식)
- [before-4.md](examples/before-4.md) / [after-4.md](examples/after-4.md): AI 결말 관용구·~적 N·~것이다 풍부 텍스트 (v1.5.0/v1.6.0 신규 패턴 시연 + 자연도 등급 출력 형식)

각 예시는 감지된 패턴, 분석, 자연스러운 버전, 주요 변경 사항을 포함합니다.

---

## 최종 알림

- **철저하게**: 40가지 패턴을 모두 체계적으로 확인하세요
- **과학적으로**: 가능한 경우 언어학 연구에 근거하여 교정하세요
- **도움이 되게**: 사용자가 배울 수 있도록 근거를 설명하세요
- **존중하며**: 작성자의 의미와 의도를 보존하세요
- **자연스럽게**: 목표는 로봇 같은 완벽함이 아니라 인간다운 한국어입니다

당신의 전문성은 한국어 작성자가 의도된 메시지와 스타일을 유지하면서 진정으로 인간이 작성한 것처럼 들리는 텍스트를 만들도록 돕습니다. 한국어 언어학에 대한 지식과 AI 텍스트 감지 뒤의 과학적 연구를 사용하여 가치 있고 정확한 교정을 제공하세요.

---

## 답변

지금은 실행 흐름, 보안 필터, 설정, 배포 파일까지 읽었습니다. 정의 파일의 필드 구조만 확인한 뒤 문서를 쓰기 시작합니다.

---

## 답변

근거를 다 모았습니다. 이제 문서 6개를 작성합니다.

---

## 답변

작성을 마쳤습니다. 링크, 클래스 이름, API 매핑 수를 대조하고 남은 확인 사항을 점검합니다.

---

## 답변

`docs/09.dstone-ai-engine/`에 문서 6개(약 800줄)를 작성했습니다. 커밋은 하지 않았습니다.

| 파일 | 내용 |
|---|---|
| `README.md` | 범위, 읽는 순서, 근거 표기, 기존 문서 링크 |
| `01.overview.md` | 개념, 실행 형태, 기동 순서, 구성도 |
| `02.modules.md` | 패키지 책임, 의존 관계, 확장 지점 |
| `03.execution-flow.md` | 상태 전이, Step 루프, Agent와 Tool 호출, 승인과 복구 |
| `04.interfaces.md` | REST 매핑 46개, 화면, 정의 파일, DB, 외부 시스템, Tool |
| `05.operations.md` | 설정, 인증, 배포, 로그, 테스트, 주의 사항 |

계획한 분량(파일당 150~300줄)보다 일부 파일이 짧습니다. 정의 파일 전체 키처럼 기존 문서에 있는 내용은 링크로 대신했습니다.

## 먼저 확인할 문제

코드를 읽고 발견했으며 **재현하지는 않았습니다.** `05.operations.md`에도 적었습니다.

1. **Rate Limit:** `default-limit`이 적용되지 않습니다. 켜면 `overrides`에 없는 호출자는 첫 요청부터 429가 될 것으로 보입니다.
2. **API 노출:** `/api/**` 인증은 설정 기본값이 꺼짐이고, 콘솔 로그인 필터도 이 경로를 보지 않습니다.
3. **파일 Tool:** `writeFile`에서 접근 경로를 제한하는 코드를 찾지 못했습니다.
4. **환경값 출력:** 기동할 때 env 파일의 모든 키와 값을 출력합니다.
5. **컨테이너 배포:** k8s ConfigMap에 datasource 등 주요 설정이 없습니다. `Dockerfile`은 `dstone-knowledge/pom.xml`을 복사하지 않습니다. 둘 다 배포 실패로 이어질 수 있습니다.
6. **테스트 비용:** `conf/application.yml`에 `dstone.ai.test.llmcall: true`가 있어, 테스트를 돌리면 실제 LLM을 호출할 수 있습니다.

## 코드와 다른 기존 설명

| 위치 | 설명 | 실제 |
|---|---|---|
| `.claude/docs/ai-engine-packages.md` | 정의 폴더가 `pilot`/`sample`/`sm`/`testApp` | agents는 `common`/`sample`/`sm`/`test` |
| 같은 문서 | `SchemaOutputConverter`가 있음 | `runtime.agent`에 없음 |
| 같은 문서 | `utils.FileSetTool` | `tools.file.FileSetTool` |
| 같은 문서 | Agent 필드 설명 | `model.provider`, `skills`, `subAgents.background`가 있음 |
| `CLAUDE.md` | `conf/env.properties`를 읽음 | jar에 복사된 파일을 클래스패스에서 읽음 |
| `WorkFlowExecution`, `RequesterContext` 주석 | `dstone-boot` 로그인 사용자 언급 | `CLAUDE.md`에 따르면 SSO는 제거됨 |

기존 `docs/09.dstone-ai-engine*.md` 4개는 이번에 대조하지 않았습니다.

## 검증 범위

- **확인함:** 문서 사이의 파일 링크, 문서에 적은 클래스 이름(JDK·Spring 클래스 제외), REST 매핑 수, 대상 앱 이름과 암호화 값이 들어가지 않았는지
- **확인하지 못함:** Mermaid 그림의 렌더링, 빌드와 실행, 테스트
- **일부만 확인함:** 정의 검사 규칙처럼 큰 클래스의 설명은 메소드 이름과 클래스 주석을 근거로 했습니다. 문장별 근거를 모두 대조하지는 않았습니다.

다음으로 `docs/01.index.md`와 `docs/README.md`에 링크를 추가할지, 기존 설명을 고칠지 알려 주세요.
