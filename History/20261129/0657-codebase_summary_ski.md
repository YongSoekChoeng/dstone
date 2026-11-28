# codebase_summary_ski

> 생성일시: 2026-11-29 06:57

## 질문

codebase summary skill 을 이 프로젝트에 설치하는 방법은?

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


ARGUMENTS: codebase summary

---

## 답변

`codebase-summary`라는 이름의 스킬은 여러 사람이 각자 만들어 올려 둔 것이 있습니다. 아직 설치하지는 않았습니다.

## 설치 방법

프로젝트 루트에서 `-g` 없이 실행하면 이 프로젝트의 `.claude/skills/`에 설치됩니다.

```bash
cd /app/dstone
npx skills add smyrick/skills@codebase-summary -a claude-code --copy
```

- `-a claude-code`: Claude Code용으로 설치합니다.
- `--copy`: 심볼릭 링크 대신 파일을 복사합니다. 기존 스킬처럼 git으로 관리하기 좋습니다.
- `-g`를 붙이면 사용자 전역(`~/.claude/skills/`)에 설치되므로 빼야 합니다.

설치한 뒤에는 다음을 확인하세요.

1. `git status`로 추가된 파일을 확인합니다.
2. 잠금 파일 위치를 봅니다. 기존 파일은 `.claude/skills-lock.json`인데, CLI가 루트에 `skills-lock.json`을 새로 만들 수 있습니다. 그러면 내용을 기존 파일에 합치면 됩니다.
3. Claude Code를 다시 시작한 뒤 `/codebase-summary`로 호출합니다.

## 후보 비교

| 스킬 | 설치 수 | 특징 |
|---|---|---|
| `smyrick/skills@codebase-summary` (추천) | 28 | 기본은 읽기 전용이고 채팅으로 답합니다. 요청할 때만 `ARCHITECTURE.html` 같은 문서를 만들고, 주장마다 근거 파일을 답니다. |
| `rta-lab/codebase-summary-skill@codebase-summary` | 33 | Sub Agent를 병렬로 돌려 `SUMMARY.md`와 `summary.json`을 만듭니다. 검증 스크립트(`.cjs`)가 들어 있고, 토큰을 더 많이 쓸 것으로 보입니다. |
| `mikeyobrien/ralph-orchestrator@codebase-summary` | 23 | 이번에는 내용을 확인하지 못했습니다. |

두 후보 모두 설치 수가 적고, `gh`가 없어 GitHub 스타 수는 확인하지 못했습니다. 추천한 스킬도 `SKILL.md` 앞부분 90줄만 읽었으니, 설치하기 전에 나머지 파일까지 검토하는 편이 안전합니다.

## 설치하지 않는 방법

이미 설치된 repomix 플러그인으로도 코드베이스를 분석할 수 있습니다(`/repomix-explorer:explore-local`). `generate_skill` 도구를 쓰면 이 저장소를 설명하는 스킬을 직접 만들 수도 있습니다.

염두에 두신 스킬이 따로 있으면 `owner/repo`를 알려 주세요. 추천한 스킬로 괜찮다면 나머지 파일을 검토한 뒤 설치하겠습니다.
