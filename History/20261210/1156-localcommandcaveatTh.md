# localcommandcaveatTh

> 생성일시: 2026-12-10 11:56

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/clear</command-name>
            <command-message>clear</command-message>
            <command-args></command-args>

---

## 질문

<command-message>find-skills</command-message>
<command-name>/find-skills</command-name>

---

## 질문

Base directory for this skill: /home/jysn007/.claude/skills/find-skills

# Find Skills

This skill helps you discover and install skills from the open agent skills ecosystem.

## When to Use This Skill

Use this skill when the user:

- Asks "how do I do X" where X might be a common task with an existing skill
- Says "find a skill for X" or "is there a skill for X"
- Asks "can you do X" where X is a specialized capability
- Expresses interest in extending agent capabilities
- Wants to search for tools, templates, or workflows
- Mentions they wish they had help with a specific domain (design, testing, deployment, etc.)

## What is the Skills CLI?

The Skills CLI (`npx skills`) is the package manager for the open agent skills ecosystem. Skills are modular packages that extend agent capabilities with specialized knowledge, workflows, and tools.

**Key commands:**

- `npx skills find [query] [--owner <owner>]` - Search for skills interactively or by keyword, optionally scoped to a GitHub owner
- `npx skills add <package>` - Install a skill from GitHub or other sources
- `npx skills update` - Update all installed skills

**Browse skills at:** https://skills.sh/

## How to Help Users Find Skills

### Step 1: Understand What They Need

When a user asks for help with something, identify:

1. The domain (e.g., React, testing, design, deployment)
2. The specific task (e.g., writing tests, creating animations, reviewing PRs)
3. Whether this is a common enough task that a skill likely exists

### Step 2: Check the Leaderboard First

Before running a CLI search, check the [skills.sh leaderboard](https://skills.sh/) to see if a well-known skill already exists for the domain. The leaderboard ranks skills by total installs, surfacing the most popular and battle-tested options.

For example, top skills for web development include:
- `vercel-labs/agent-skills` — React, Next.js, web design (100K+ installs each)
- `anthropics/skills` — Frontend design, document processing (100K+ installs)

### Step 3: Search for Skills

If the leaderboard doesn't cover the user's need, run the find command:

```bash
npx skills find [query] [--owner <owner>]
```

For example:

- User asks "how do I make my React app faster?" → `npx skills find react performance`
- User asks "can you help me with PR reviews?" → `npx skills find pr review`
- User asks "I need to create a changelog" → `npx skills find changelog`

### Step 4: Verify Quality Before Recommending

**Do not recommend a skill based solely on search results.** Always verify:

1. **Install count** — Prefer skills with 1K+ installs. Be cautious with anything under 100.
2. **Source reputation** — Official sources (`vercel-labs`, `anthropics`, `microsoft`) are more trustworthy than unknown authors.
3. **GitHub stars** — Check the source repository. A skill from a repo with <100 stars should be treated with skepticism.

### Step 5: Present Options to the User

When you find relevant skills, present them to the user with:

1. The skill name and what it does
2. The install count and source
3. The install command they can run
4. A link to learn more at skills.sh

Example response:

```
I found a skill that might help! The "react-best-practices" skill provides
React and Next.js performance optimization guidelines from Vercel Engineering.
(185K installs)

To install it:
npx skills add vercel-labs/agent-skills@react-best-practices

Learn more: https://skills.sh/vercel-labs/agent-skills/react-best-practices
```

### Step 6: Offer to Install

If the user wants to proceed, you can install the skill for them:

```bash
npx skills add <owner/repo@skill> -g -y
```

The `-g` flag installs globally (user-level) and `-y` skips confirmation prompts.

## Common Skill Categories

When searching, consider these common categories:

| Category        | Example Queries                          |
| --------------- | ---------------------------------------- |
| Web Development | react, nextjs, typescript, css, tailwind |
| Testing         | testing, jest, playwright, e2e           |
| DevOps          | deploy, docker, kubernetes, ci-cd        |
| Documentation   | docs, readme, changelog, api-docs        |
| Code Quality    | review, lint, refactor, best-practices   |
| Design          | ui, ux, design-system, accessibility     |
| Productivity    | workflow, automation, git                |

## Tips for Effective Searches

1. **Use specific keywords**: "react testing" is better than just "testing"
2. **Try alternative terms**: If "deploy" doesn't work, try "deployment" or "ci-cd"
3. **Check popular sources**: Many skills come from `vercel-labs/agent-skills` or `ComposioHQ/awesome-claude-skills`

## When No Skills Are Found

If no relevant skills exist:

1. Acknowledge that no existing skill was found
2. Offer to help with the task directly using your general capabilities
3. Suggest the user could create their own skill with `npx skills init`

Example:

```
I searched for skills related to "xyz" but didn't find any matches.
I can still help you with this task directly! Would you like me to proceed?

If this is something you do often, you could create your own skill:
npx skills init my-xyz-skill
```

---

## 답변

어떤 작업에 쓸 스킬을 찾으시나요? `/find-skills`만 입력하셔서 검색어를 알 수 없습니다.

분야나 작업을 알려 주시면 `npx skills find <검색어>`로 찾아서 설치 수가 많고 출처가 믿을 만한 것만 골라 안내하겠습니다.

- **분야**: 테스트, 배포, 문서화, 코드 리뷰, 디자인 등
- **작업**: 예를 들어 "Spring Boot 테스트 자동화", "변경 이력 문서 작성"

이미 설치된 스킬로 되는 작업도 있습니다. 한국어 문서 교정은 `humanizer`와 `grammar-checker`, 배포 구조는 `cloud-architecture-wsl`이 맡습니다.

---

## 질문

pptx 제안서용 skill 찾아줘.

---

## 답변

검색해 보니 제안서 전용 스킬은 설치 수가 적었고, 범용 pptx 스킬 중에 쓸 만한 것이 있었습니다.

**추천: `anthropics/skills@pptx`** (27.5만 설치, Anthropic 공식)
- .pptx 파일을 만들고 읽고 고칠 수 있습니다. 템플릿(.potx), 레이아웃, 발표자 노트도 다룹니다.
- 이미 설치되어 있습니다. 스킬 목록의 `anthropic-skills:pptx`가 이것이라서 따로 설치하지 않아도 됩니다.
- 설치 명령(재설치용): `npx skills add anthropics/skills@pptx`
- https://skills.sh/anthropics/skills/pptx

**다른 후보**
| 스킬 | 설치 수 | 성격 |
|---|---|---|
| `jimliu/baoyu-skills@baoyu-slide-deck` | 3.3만 | 주제를 주면 슬라이드 덱을 구성해 줍니다. 스타일이 다양합니다. |
| `slidevjs/slidev@slidev` | 1.5만 | Markdown 기반 Slidev용입니다. .pptx가 아니라 웹 슬라이드가 나옵니다. |
| `openharmonyinsight/openharmony-skills@ohos-req-review-ppt-gen` | 46 | 요구사항 검토 PPT용입니다. 설치 수가 적고 OpenHarmony 전용이라 제안서에는 맞지 않습니다. |

제안서는 구성(목차, 배경, 해결안, 일정, 비용)이 중요합니다. 그래서 `anthropic-skills:pptx`로 파일을 만들고, 한국어 문구는 `humanizer`로 다듬는 조합을 권합니다.

`baoyu-slide-deck`도 설치해 볼까요? 아니면 제안서 주제를 알려 주시면 바로 만들어 보겠습니다.

---

## 질문

frontend-design 스킬은 어떤 기능인가?

---

## 답변

`frontend-design`은 새 UI를 만들거나 기존 UI를 고칠 때 시각 디자인의 방향을 잡도록 돕는 스킬입니다. 이미 설치되어 있습니다.

**하는 일**
- 미적 방향을 정합니다. 미니멀, 에디토리얼, 레트로 같은 콘셉트를 먼저 정하고 시작합니다.
- 타이포그래피를 정합니다. 폰트 조합, 크기 위계, 자간과 행간을 다룹니다.
- 색상, 간격, 레이아웃, 모션 같은 선택을 의도적으로 하게 합니다.
- 흔한 템플릿 느낌을 피하게 합니다. 기본 폰트에 보라색 그라데이션을 얹은 식의 결과물을 막는 것이 핵심입니다.

**쓰는 경우**
- 랜딩 페이지, 대시보드, 컴포넌트, 화면 목업을 새로 만들 때
- 기존 화면의 디자인을 다시 잡을 때

**dstone에서 쓸 때 주의할 점**
- AI·Knowledge 콘솔은 `console.css`, `main.css`를 두 앱이 똑같이 복사해서 씁니다. 디자인을 바꾸면 두 앱을 같이 고쳐야 합니다.
- 판매용 제품이라서 특정 앱에 묶인 샘플은 저장소에 넣지 않습니다.

이 스킬은 코드 로직이 아니라 보이는 모양을 다룹니다. 콘솔 화면을 손볼 계획이 있으면 말씀해 주세요.

---

## 질문

humanizer 스킬은 뭔가?

---

## 답변

`humanizer`는 AI가 쓴 듯한 한국어 문장을 사람이 쓴 것처럼 자연스럽게 고치는 스킬입니다. 이미 설치되어 있습니다.

**하는 일**
- AI 글의 전형적인 패턴 40가지를 찾아 심각도(S1/S2/S3)로 나눠 분석합니다. 한국어 AI 텍스트 탐지 연구(KatFishNet 논문)를 근거로 삼았습니다.
- 고치는 대상은 다음과 같습니다.
  - 쉼표 과다, 띄어쓰기가 지나치게 규칙적인 문장
  - AI가 즐겨 쓰는 어휘
  - 번역투: "에 대해", "통해", "되어진다" 등
  - 불필요한 대명사와 복수형
  - 구조가 단조로운 문장 배열
- 의미와 기술적 정확성은 그대로 두고 문체만 바꿉니다.

**쓰는 경우**
- Java 주석과 JavaDoc, README, Markdown 문서, 설계서, 사용자 안내 문구를 새로 쓰거나 고칠 때
- ChatGPT, Claude, Gemini가 쓴 한국어 글에서 AI 느낌을 빼고 싶을 때

**dstone에서의 위치**
- 이 저장소의 `CLAUDE.md` "Korean Writing Policy"가 한국어 문장을 쓰거나 고칠 때 이 스킬을 따르게 정해 두었습니다. 그래서 한국어 작업에서는 자동으로 적용됩니다.
- 코드, SQL, API, 식별자는 문체 개선을 이유로 바꾸지 않습니다.

비슷한 스킬로 `grammar-checker`가 있습니다. `humanizer`는 문체를 자연스럽게 만들고, `grammar-checker`는 맞춤법·띄어쓰기·문법 오류를 잡습니다.
