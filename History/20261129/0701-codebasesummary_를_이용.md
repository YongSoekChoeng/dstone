# codebasesummary_를_이용

> 생성일시: 2026-11-29 07:01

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
