# dstone-ai-engine — Tool 루프 제어, sm-workflow 측정과 개선 기록

> CLAUDE.md에서 분리한 상세 메모입니다. 원문 그대로 옮겼으며, 필요한 작업일 때만 읽습니다.

Tool loop control and per-Agent reasoning (2026-10-07, done instead of adopting Spring AI Alibaba — its Graph runtime would only replace `WorkFlowExecutor`, which already has sequence/branch/forEach/loop/approval, and the useful parts (context editing, tool-call limits) were small enough to build on Spring AI itself). In Spring AI 2.0.1 the tool loop is an advisor (`ToolCallingAdvisor`, auto-registered, order `HIGHEST_PRECEDENCE + 300`; the memory advisor is +200, so it sits outside the loop), not something inside the chat model, so anything with a larger order runs once per LLM round. Three pieces, all attached per call in `AgentExecutor.buildSpec()`: (1) `runtime.agent.ToolCallBudgetCallback` wraps the Agent's Tools with one shared counter — limit = Agent YAML `maxToolCalls`, else `dstone.ai.agent.tool.max-calls` (100); from the last fifth on it appends "N calls left, save your result now" to Tool results (blocking without warning leaves the output file unsaved), past the limit it returns `실패: ...` without running the Tool, and after 3 such refusals it throws `AgentContractException` (step failure → `onFailure`); Sub Agent calls are not counted. (2) `runtime.agent.ToolResultCompactionAdvisor` (order −100, rules in the pure `ToolResultCompactor`): when the Tool results of the current turn add up to more than `dstone.ai.agent.tool.keep-result-chars` (200,000; 0 = off) it cuts the **oldest** ones to their first 300 chars plus a "call the Tool again if you need this" notice, never the latest result or results ≤ 600 chars; only the copy sent to the model is cut, and what is cut stays cut on later rounds (prompt cache). It is deliberately **not** a Spring bean — any `Advisor` bean would be injected into `ConfigChatClient.chatClient(...)` in place of the `defaultAdvisors` list bean and silently drop `LlmLoggerAdvisor`. (3) Spring AI's own limits (`spring.ai.tools.limits.*`, default 40 per Tool / 150 total, not per-Agent) are loosened in `conf/application.yml` (−1 / 300); when they do trip, Spring AI ends the loop with the text `Tool call limit exceeded…` as the answer (`finishReason=toolCallLimitExceeded`) and `AgentExecutor.textOf()` turns that into an `AgentContractException` instead of passing it on as the Agent's answer. Agent YAML `reasoning: none|low|medium|high` (unset = model default; **`none`, not `off` — YAML reads `off` as `false`**, a bad value fails boot) is mapped per provider in `ConfigChatClient.requestOptions(model, reasoning)`: openai/OpenRouter `reasoning_effort`, ollama think on/off, anthropic thinking disabled / budget 1024·2048·4096. Checked live on OpenRouter `qwen/qwen3.8-27b` with one small ordering question: unset 41.7 s (2,407 reasoning tokens), `none` 0.5 s (0 reasoning tokens), same answer — single runs, and the ollama/anthropic mappings have not been run. The budget (limit 2 → 2 real calls, refusal, the model wrapped up) and the compaction (keep 3,000 → oldest results cut, answer still right) were checked the same way with temporary Agents. `pilot-workflow` got a `step00` TOOL step that reads `00-request.md` without an LLM and hands it to the requirement/impact/architect/developer Agents as `input.request` (one LLM round saved per Agent; the reviewer still reads files itself; `재요구분석` routes back to `step00`), `maxToolCalls` 40 on the requirement/impact/review/architect Agents and 25 on the investigator, and `readFile`/`readFileLines`/`readFileTail` now answer `실패: 파일을 읽을 수 없습니다…` for an unreadable file so a TOOL step fails instead of passing that sentence on as file content. Not done on 2026-10-07 on purpose (partly done 2026-10-08, next paragraph): `reasoning` on the `pilot` Agents and LLM-free pre-collection of knowledge evidence (needs the requirement Agent to return entry points as structured output) — both change tuned prompts and must be measured on a real request with `dstone-knowledge` up.


**`sm-workflow` read/round pass (2026-11-05, measured on that day's 25 real Agent calls in the Windows instance's `execution.log`).** The cost is resending the whole conversation every LLM round, so rounds × Tool result size is what to cut (developer 35 rounds, context 14k → 94k tokens, 1.84M input tokens in one call). Findings: 146 of 200 `readFileLines` calls had no range (88% of the characters read); files were mostly re-read *across* steps (22 of 39 files read by ≥2 Agent calls in one run), not within one call; the architect made one Tool call per round and walked framework internals (`genexon.js`, kendo, `BaseVO` 32k chars); `sm-ready-agent` once called `getToDate` 12 times. Changes, all without adding steps: `step00` is a TOOL `getToDate` step (`save: now`; every later path is `${input}/${state.now}`, `state.ready` is gone; `sm-ready-agent.md` is no longer used but still on disk); the impact Agent writes a line range per target plus a '현재 코드' section (verbatim excerpts, ±3 lines, ≤40 lines each) into `02.impact.md` so the architect writes '변경 전' from it instead of reopening files; architect/impact/developer prompts ask for ranged reads and several independent Tool calls per answer, the architect must not follow framework/common-script internals, the developer no longer reads a copied file whole before editing; engine: `readFileLines` without `startLine`/`endLine` returns at most `dstone.ai.tool.file.max-lines-without-range` (300) lines with a notice (engine-side readers use the uncapped `FileTool.readNumberedLines`), `runtime.agent.RereadGuardCallback` + `ReadHistory` (per Agent call, `dstone.ai.agent.tool.reread-guard`, default true) answer a re-read of an already returned range with a notice instead of running the Tool (allowed again when the file's mtime/size changed, after a write Tool on that path, on partial overlap, or after `ToolResultCompactionAdvisor` cut results — it clears the history), `knowledgeSearch` hit body is `dstone.ai.tool.knowledge.max-content-chars` (conf 800, code default 1500), `searchInFiles` `max-search-matches` 50 in conf. `reasoning` was not changed: on qwen3.8-27b `low`/`medium` have no effect. Verified by `RereadGuardTest` (12, scripted) and the full suite (123 passing); **not yet run end to end with a real LLM**. Follow-up the same day after a real run (execution `5e47439d…`, step06: 12 rounds, 27 Tool calls, 253k input tokens, 63 s, no re-reads): the impact Agent (1.4.0) no longer opens reference files for a new feature — it lists their paths (from knowledge/search) and only reads the spot where something is registered; with no similar feature it writes "참고 기능 없음" plus one convention file per layer, and the architect (1.4.0) reads those and writes each new file's full content into the design; `searchInFiles` accepts a file path as `basePath` (searches that file only). The same run also showed that knowledge revision 58 of `testApp` still holds `sample/imageboard` files that are gone from the source, which cost three verification rounds — re-analyze after reverting source. The user's work folders are under `D:/WorkShop/00.SM`; `D:/AppHome/testApp/workshop/changes` is not used. Second follow-up the same day after two more real runs (`5bf95466…` work004 new feature, `b8c5325f…` work003 error fix + new feature; impact/architect steps were fine): (1) **reasoning was being re-sent** — Spring AI 2.0.1 `OpenAiChatModel` stores the answer's reasoning in `AssistantMessage` metadata `reasoningContent` and sends it back as `reasoning_content` on the next request, so every Tool-loop round carried all earlier reasoning (reviewer: round-1 output 31k tokens → round-2 input 2k → 33k); `common.advisors.ReasoningStripAdvisor` (order −110, per call, not a bean) removes that key from the copy sent to the model, `dstone.ai.agent.keep-reasoning` (default false) keeps it; only the openai jar uses that key. (2) The developer Agent (1.4.0) made one `replaceInFile` per round (32 rounds, 1.37M input tokens) because its prompt said "replaceInFile로 하나씩"; it now has no `replaceInFile`, puts all edits of a file into one `editFileTexts` call and calls several files in one answer (the other run, which happened to do that, took 13 rounds); it no longer checks targets with `isFileExist` before `copyFileWithReplace` (that Tool refuses an existing target), does not read reference originals, and does not re-read after a successful edit. The taskitems row-status update was kept as is (the user's choice). (3) `knowledgeSearch` result count is capped by `dstone.ai.tool.knowledge.max-top-k` (conf 5, code 10) — two `topK: 10` searches (18k chars) rode along 18 rounds. Not done at the user's choice: dropping the reviewer's `editFileTexts` status marking (it costs a second LLM round). Verified by `ReasoningStripAdvisorTest` (2, scripted) and the full suite (128 passing); not yet run end to end with a real LLM.

**`sm-workflow` efficiency pass (2026-11-03, after measuring 7 real runs).** Input is the work **folder** (a file path now fails at `step00`). Steps: `step00`/`02`/`07`/`10`/`11` TOOL `readFile` (documents reach Agents through `with`, so no LLM round is spent reading, and a document an Agent failed to save stops the run), `step01` requirement, `step03` reviewer (SUPERVISOR, `save: review`), `step04` APPROVAL only on review failure, `step05` impact, `step06` APPROVAL, `step08` architect, `step09` APPROVAL, `step12` developer. `feedback` carries the review reason and approval comments on a redo. Why each Agent's Tools are few: Tool definitions were up to 12× the prompt and go out every round; reviewer/architect/developer made 0 knowledge calls in every run, so only the impact Agent keeps knowledge Tools. The requirement Agent does no source investigation (it used to spend more knowledge calls than the impact step because its table asked for target files) and has no RAG: the RAG query was the file path, ran about once per LLM round (10–14 identical searches per Agent call) and injected ~7,800 chars of an unrelated uploaded design document. `maxAttempts` removed from architect/developer: with text output a retry only fires on budget/`LENGTH` failures and restarts the whole job. `common.advisors.AgentCallStatsAdvisor` (not a bean, per call, order −50, inside the Tool loop, call path only — not stream) logs one `dstone-ai-engine agent:` line per LLM round and a total (rounds, per-Tool counts, tokens, ms) — that is where to look when an Agent is slow; Tool arguments are not logged by it. It and `ConfigTool`'s per-call `dstone-ai-engine tool: [x] 호출 - 인자 ...` line go through a logger, because `LogUtil.sysout` writes to stdout and `bin/startApp.sh` sends stdout to `/dev/null`; other `sysout` lines are still lost in that setup. The first real run after this change was stopped: with file Tools only, the impact Agent read on to 38 rounds / 93 Tool calls (24 duplicates, 83k input tokens), tracing root causes into `genexon.js`/`BaseVO`, hence `maxToolCalls: 30`, range reads only and the 'stop at the call flow' prompt rules.

**`sm-analyze-impact-agent` reasoning loop (2026-11-19, Windows run `4c163653`, OpenRouter `qwen/qwen3.8-27b`, `reasoning: high`).** 4 of 7 step06 calls that day failed in the round right before writing: three hit `max-tokens` 60000 with no Tool call (`finishReason=LENGTH`, 3–4.5 min each), one ended `STOP` with 30,235 chars of reasoning and an empty answer (`requiredTools: writeFile` failed). The LLM log (`LOGS/dstone-ai-engine/llm/<date>/<workflow>/<executionId>/`, one REQ/RES per Agent call, only when `ConfigCallLog.IS_LLM_LOGGING_YN`) showed a loop: the model drafted the whole `02.impact.md` inside its reasoning and re-checked it against the prompt rule "신규기능은 참고 파일의 줄 범위를 적지 않는다" (547 lines, 107 distinct; `impact.md 작성.` ×32, that rule ×17). Trigger: the target source (`testApp`) had leftover imageboard code and a real DB table/menu while the request said "신규기능" and `schema.sql`/`seed.sql` had nothing, so the case fit neither 신규 nor 수정. All failures happened while that code existed; after it was deleted (11:13) the run passed. Fix (agent 1.5.0, user chose 1+2 of 3; `reasoning` left at `high`): a "[요구와 현행이 어긋날 때]" section (do not classify; write a '현행 확인' table of present/absent per layer incl. real DB; push the choice to '결정 필요 사항') and "[저장하는 법]" (no drafting or rule re-checking in the head — call `writeFile` right away, then fix parts with `editFileTexts`, added to `tools.allowed`). Not yet re-measured.

**`sm-developer-agent` loop on a truncated design (2026-11-19, same run `4c163653`, step14).** Not the source-state case above (the user copied old source into `testApp` at 11:28:47, but the failing round's request had gone out at 11:28:23 and no Tool ran after it). Cause: `03-1.design.md` was 34,019 chars and step11's TOOL `readFile` cut it at `max-read-chars` 30000, so `state.design` ended mid-`imageBoardRegi.jsp` with the "앞 30000자만" notice. Round 5 reasoning (318,612 chars, no text, `LENGTH` at 60000 tokens): one sentence repeated to the end — "the design document got truncated, so I need to reconstruct the complete imageBoardRegi.jsp…" (the agent has no `readFileTail`, and must not invent). Fix: `readFile(fileFullPath, maxChars?)` (per-call limit, blank = setting; the `max-result-chars` 60000 safety net still applies to TOOL steps too) and `sm-workflow` 1.3.1 reads `01`/`02`/`03-1`/`03-2` documents with `maxChars: 60000`. Checked on a spare-port copy: a 34,019-char file via TOOL step → 30,074 chars (cut) without `maxChars`, 34,019 with it. A design over 60,000 chars would still be cut.

**`sm-workflow` feedback wiring and the architect losing fixes (2026-11-19, run `4c163653`, 12:30–13:24).** The user rejected step15 (개발 승인) three times with [재설계] ("컴파일 오류", "전체선택 빠짐", "UPLOADS를 계속 import하는 이유?"), but step09's `feedback` was only `${state.designApproval.comment:}`, so the architect got the previous step10 comment ("설계 진행해줘." / "개발 진행해.") instead; the user had to repeat each comment at step10. The last run read "개발진행해" as the only feedback, decided nothing needed changing, skipped `writeFile` → `requiredTools` failure ×2 → FAILED. Meanwhile the architect re-wrote the whole design on every re-run ("이미 있으면 새 내용으로 덮어쓴다"): the 12:35 fix `kr.co.gnx.config.Constants.UPLOADS` was lost in the 13:04 rewrite (which also re-based the design on generated imageboard code the user had copied into `testApp`), and 13:10 guessed `kr.co.gnx.system.file.UPLOADS` from `FileService`'s folder after reading only the usage lines (160–210) of `MemberController`, not its import. Fix (sm-workflow 1.4.0, agents requirement 1.3.0 / impact 1.6.0 / architect 1.5.0 / developer 1.5.0): every feedback-taking step now lists **all** later judgments/approvals that can route back to it as `- 이름(stepNN): 결정 / 의견` lines (step06 gained step10, step09 gained step15); each of the four agents got a "[feedback 읽는 법]" block (empty lines = not yet, 승인/그대로 진행/통과 true = not a remark, only rework decisions are remarks, already-applied remarks are skipped, no remarks = first run); the architect fixes only the remarked parts with `editFileTexts` instead of rewriting, and must confirm import/package names with `searchInFiles` on the declaration or a reference import line. Engine: `execution.requiredTools` entries may be `a|b` (any one succeeds; each name checked against `tools.allowed`), and the architect uses `writeFile|editFileTexts`. Tests: `SmFeedbackTest` (resolves step09/step06 feedback from a state like the failing run), `RequiredToolsTest` +2. Operational note for the user: copying generated code into the analysed source tree makes later steps read it as existing code — restore the tree before re-running analysis/design.

**`sm-workflow` 1.7.0 — forward approval comments (2026-11-20, user: "승인자의 의견이 다음 스텝에 전달되어야 하는 것은 당연").** Until 1.6.0 feedback only listed later gates that can loop back, so a comment left when approving forward (step06 그대로 진행 → step07, step08 승인 → step10, step11 승인 → step15) never reached the next Agent, and the prompts said a '승인' line is "not a fix" anyway. Now each of those Agent steps gets `- [이 단계로 보냄] 이름(stepNN): 결정 / 의견` first, and the three Agents' `[feedback 읽는 법]` say: that line's comment is an instruction to apply (unless it only means "go ahead"); an approve-decision comment without the marker was for another step and is ignored. The marker is needed because e.g. step10 also receives step11's old 승인(개발진행) comment meant for the developer. Note `state` is never cleared, so a forward line keeps the last decision across loops (still meant for that step). Test: `SmFeedbackTest`.

**`sm-workflow` 1.5.0 — compile gate, delete list, target reset (2026-11-19, after the user asked "why is the failure rate so high").** Diagnosis given to the user: no verification inside the workflow (humans acted as compiler), redesign/redevelop regenerating everything, a weak default model (`qwen/qwen3.8-27b` free, reasoning loops), code written from partial reads, a polluted target (generated code copied into `testApp`, leftover DB rows), LLM logs off. Changes: `scripts/sm/compile-check.{sh,bat,ps1}` (copy source root from `../00.request.md` "## 소스경로" → overlay `dev-resources` → drop paths in `dev-resources/_delete-files.txt` → `mvn -B -q compile`; on failure only Maven's detailed `[ERROR]` block, paths made source-relative; ps1 is ASCII and redirects inside `cmd.exe` because PowerShell 5.1 turns JDK stderr warnings into terminating errors), registered as `sm-compile-check` in `dstone.ai.tool.shell.allowed-commands` **without an extension** — `ShellExecTool.platformPath()` picks `.bat`/`.cmd` on Windows and `.sh` elsewhere (the user asked for OS auto-detection instead of a `SCRIPT_EXT` env value) — shell timeout 600 s / output 12000. `sm-developer-agent` 1.6.0 runs it itself up to 3 times, writes deletions to `_delete-files.txt` instead of deleting, and must confirm undeclared classes/methods/imports with `searchInFiles`; new TOOL step15 runs it again (`save: compileResult`, `saveError: compileError`, both paths → step16 approval); `compileError` feeds step09/step14 feedback. `sm-architect-agent` 1.6.0 designs file deletions explicitly. `scripts/sm/reset-target.{sh,bat}` (dry-run by default; git stash of `src db` with `core.autocrlf=true` to match Git for Windows, optional DB backup+rebuild from `db/schema.sql`/`seed.sql` with `MYSQL_PWD`). Verified: compile-check on `testApp` + the day's generated code passes in WSL (18 s) and on Windows Maven (12 s, also via Java `ProcessBuilder` with a forward-slash path); an injected wrong import and a delete-list entry fail as expected; `SmCompileCheckTest` (3, real script + Maven on a temp project through the engine's `runShellScript`), `SmFeedbackTest` (3); reset `--apply` tested only on a clone (stash + restore hint), the DB part was not run (no MySQL password available). LLM logging (`ConfigCallLog.IS_LLM_LOGGING_YN`) was already `true` in the repo.

**Scripts made workflow-neutral (2026-11-19, same day; user: "이 어플리케이션을 특정한 workflow를 타겟으로 만들고 싶지 않아 … scripts의 경로위치도").** The first version (`scripts/sm/compile-check`, `scripts/sm/reset-target`) read `../00.request.md` "## 소스경로" itself and hard-coded `dev-resources` / `_delete-files.txt` / `testApp`. Now: scripts live in `dstone-ai-engine/conf/scripts/<purpose>/` (environment assets next to `conf/definitions`, not in the jar; `conf/scripts/README.md`) and take every value as an argument — `build/overlay-compile <source> <overlay> <work> [delete-list] [build-cmd]` (build command auto from `pom.xml` → Maven / `build.gradle(.kts)` → Gradle (Gradle untested), log in `<work>/build.log`, copy in `<work>/source`), `env/reset-target <source-dir> [--paths] [--db --db-name … --schema … --seed …] [--apply]` (no request parsing, no default DB, `MYSQL_USER`/`MYSQL_PWD` env). Registered name `overlay-compile` at `${APP_CONF_DIR}/scripts/build/overlay-compile` (extension chosen by OS). The workflow-specific knowledge moved into the definition: new generic Tool `FileTool.readMarkdownSection(fileFullPath, heading)` and a new `sm-workflow` step02 that stores `state.sourceDir`; everything after shifted by one (sm-workflow 1.6.0: compile check step16, approval step17), the compile step and `sm-developer-agent` 1.7.0 (`source_dir` input) pass `[sourceDir, …/dev-resources, …/compile-check, …/dev-resources/_delete-files.txt]`. Verified: 168 engine tests (2 pre-existing `RequesterContextTest` failures), Windows `.bat` via Java `ProcessBuilder` with the new arguments (fail with delete list + wrong import, then pass), reset `--apply` on a clone.

**Compile check became a Java Tool, no full build (2026-11-19, same day).** The user pointed out that copying the whole source and running `mvn compile` takes far too long on systems with tens of thousands of files (and the 600 s shell timeout would fail), that `target/classes` assumes Maven, and then ruled out full builds entirely. `conf/scripts/build/overlay-compile` and its `allowed-commands` entry/shell timeouts were removed; new generic Tool `tools.build.JavaCompileTool.compileJava(sourceRoot, overlayDir, outputDir, deleteList?, sourceDirs?, classesDirs?, libs?, release?, encoding?)` compiles only the overlay `.java` files in-process (`javax.tools`) against the original's class folders and dependency jars. Layout is given or detected (Maven: `target/classes` + `mvn dependency:build-classpath` cached per `pom.xml` mtime/size; Gradle: `build/classes/java/main`, deps via `libs`; Eclipse `.classpath`; `WEB-INF/classes|lib`); release from the class-file major version; jars de-duplicated by file name; `-proc:full` (JDK 23+ needs it for Lombok). Original sources are **not** on `-sourcepath` (javac would re-analyse sources newer than their classes). Dependents of modified classes (same package or import + word match) are compiled too (cap 300); uses of deleted classes are reported textually. Measured on `testApp` + 4 generated files: Windows JDK in-process ~0.6–1 s; in WSL 6–7 s, all of it from opening the 119 `WEB-INF/lib` jars over `/mnt/d` (9P) — not representative. `sm-workflow` 1.7.0 step16 and `sm-developer-agent` 1.8.0 use `compileJava`. Tests: `JavaCompileToolTest` (5, Eclipse layout: pass, missing import with line, broken dependent "(원본)", deleted-class use, no classes), `SmCompileCheckTest` (3, Maven via real mvn). The engine image for k8s is a JRE, so the Tool reports "no compiler" there.

**`conf/scripts` removed (2026-11-19, same day).** `env/reset-target` was MySQL-only and a test-environment helper, not an engine capability; the user: "범용적이지 않으면 이것도 제거해." The whole `dstone-ai-engine/conf/scripts` folder (README, `.gitattributes`) is gone. `runShellScript`'s OS-based extension choice (`ShellExecTool.platformPath`) stays as a generic feature. Cleaning the test target (generated code, DB rows) before re-running is manual.

**Eval set baseline vs sm-workflow 2.0.0 (2026-11-20, `SmAgentEvalTest`, OpenRouter, fixtures from run `9294e45d`).** Baseline = HEAD before the reliability pass (git worktree), after = commit `c6cbd627`. Times in s, Tool = tool calls the LLM requested (refused ones included), tokens = summed prompt tokens.

| case | baseline (n) | after (n=3) |
|---|---|---|
| requirement write | 12s, 1 tool, 4k tok (1) | 8–19s, 1 tool, 5k tok, 3/3 ok |
| impact write | 43–89s, 27–30 tools, 271–408k tok (3) | 47–67s, 24–34 tools, 295–564k tok, 3/3 ok |
| design write (architect) | 33s, 20 tools, 258k tok (1) | 109–168s, 44/49/96 tools, 1.64–3.31M tok, 3/3 ok — **regression** (searchInFiles 15/28/47, readFileLines 16–42; the required-tool reserve refused 1–3 calls in runs 2–3) |
| design revise | architect: 70–176s, 18–24 tools, 320–627k tok, 3/3 ok | `document-revise-agent`: 44/390/430s, 9–22 tools, 81–371k tok, 2/3 ok — run 1 failed twice with finishReason=LENGTH (61k output tokens incl. reasoning) |

Notes: the original `9294e45d` failure (99 calls, no save) did not reproduce in 3 baseline runs, so the pass is judged on cost/regressions, not on fixing that case. Confounds still open: baseline design write n=1; the revise Agent runs on the provider default model (`qwen/qwen3.8-27b`, reasoning medium) while the architect it replaced used `z-ai/glm-5.3-flash` — compare on the same model before concluding. Suspected causes of the design-write regression (unverified): the preloaded `source-investigation` rule "verify imports/declarations with searchInFiles" plus the on-demand `gnx-crud-screen` Skill steering the model into verifying every name; the old architect prompt's file-reading limits ("같은 파일을 두 번 열지 않는다", read reference files whole only for structure) were dropped.

**Round 2 — sm 2.1.0 (2026-11-20 14:10–14:40, same eval set, n=3 each).** Changes: designer/catalog show `skills.preload`; `source-investigation` rewritten as a "what you want → which knowledge Tool" table, "verify names" narrowed to names written verbatim; impact/architect 2.1.0 start with knowledge Tools when the request has a project ID; `document-revise-agent` 1.1.0 moved to the architect's model (`z-ai/glm-5.3-flash`, high); eval checks knowledge use on impact. The baseline worktree had been reading the **main** repo's `conf/definitions` via `APP_CONF_DIR` (its earlier 13:15/13:18 runs booted before the main definitions changed, so they stand); fixed by pointing the worktree's `env-wsl.properties` at its own conf, then ran baseline design write twice more.

| case | baseline | 2.0.0 | 2.1.0 |
|---|---|---|---|
| impact write | 3/3 ok, 27–30 tools, 271–408k tok, knowledge 8/12/9 | 3/3, 24–34, 295–564k, knowledge 0/1/1 | 3/3, 22–38, 265k/329k/935k, knowledge 3/2/10 |
| design write | **2/3 ok** (20/102/49 tools, 258k/1638k/670k tok; the failure = 102 calls, no save — the `9294e45d` pattern reproduced) | 3/3, 44/49/96, 1.6–3.3M | 3/3, 49/22/46, 1.83M/430k/1.83M |
| design revise | architect 3/3 (quality 5/5 ×3), 70–176s, 320–627k | revise agent 2/3, 44–430s | revise agent 3/3 by contract but **quality 2/3** (run 1 edited other docs only, main design unchanged; it read 28 whole source files with `readFile` → 1.85M tok), 35–91s |

Reading: the save guarantees work (no lost saves in 6 new-definition design runs vs 1/3 baseline failure); knowledge use on impact is back; cost per run is not lower and varies 4× run to run on this model. Open issues: (1) the revise agent uses `readFile` (given for its documents) on source files — give it `readFileLines` only; (2) `requiredTools` cannot express "the main document must change" — candidate generic engine option `execution.requiredWrites` (input field(s) whose paths must be written in the call, checked from the file-access records).

**Round 3–4 — design revise only (2026-11-20 14:50–15:23, n=3 each).** Round 3 = `document-revise-agent` 1.2.0 (`readFileLines` only, `requiredWrites: [${input.documents[0]}]`): 3/3 ok, quality 5/5 ×3, 106/176/459s, 16/13/49 tools, 223k/282k/1.83M tok — the 459s run made 35 `editFileTexts` calls, 31 byte-identical. Round 4 = + `RepeatFailureGuardCallback` and the quoted-failure fix: 3/3 ok, quality 5/5 ×3, 91/152/136s, 23/25/11 tools, 521k/732k/190k tok (the guard did not fire; no identical repeats occurred).

| design revise | ok / quality | time | tools | tokens |
|---|---|---|---|---|
| baseline (architect, glm) | 3/3, 5/5 ×3 | 70–176s | 18–24 | 320–627k |
| 2.1.0 revise agent | 3/3, quality 2/3 | 35–91s | 11–41 | 211k–1.85M |
| round 3 | 3/3, 5/5 ×3 | 106–459s | 13–49 | 223k–1.83M |
| round 4 | 3/3, 5/5 ×3 | 91–152s | 11–25 | 190–732k |

Design revise is now at baseline quality with comparable or lower cost and no outlier in 3 runs.


**Run `9dc51bb8` diagnosis + redevelop fixes kept in the design (2026-11-21, sm-workflow 2.1.0, `sm-developer-agent` 2.1.0).** User: "개발 결과가 겉보기엔 그럴듯하지만 실제로 안 돈다, 재개발을 반복해도 안 고쳐진다". Windows run (OpenRouter `qwen/qwen3.8-27b`), image board: 3× 재개발 + 1× 설계 수정 and the upload still sent nothing — `imageBoardView.jsp` did `selectedFile = e.files[0]; fd.append("file", selectedFile)`, but Kendo v2016.1.112's select event gives `{name, extension, size, rawFile}` (Kendo itself appends `rawFile`), so the part was the string "[object Object]" and `getFileNames()` was empty. The step18 revise named the right cause and wrote the same bug. Also the "등록자 not shown" fix from the 1st 재개발 was gone after 설계 수정: 재개발 patched only `dev-resources`, then step14 wiped it and step15 rebuilt from a design that never had the fix. Diagnosis given: design holds all code and the developer only transcribes (deviation = 보류), compile check covers only Java (JSP/JS/XML unchecked), redevelop fixes lost through step14, a new FormData approach instead of the project's `async.saveUrl` kendoUpload convention (`gnx-crud-screen` covers server-side upload only), weak model. Fix (user picked "keep fixes in the design" over "don't wipe", because a redesign can drop files that would then linger in `dev-resources`): step14 still wipes on every design approval; 재개발 → new step21/22 re-read `03-1`/`03-2` → step15; the developer, on 재개발, lets the human's instruction override the design and mirrors each `dev-resources` edit into `03-1.design.md` (same before/after; otherwise a 변경 전/후 pair; new/deleted files added to design and task list; one `## 수정 이력` line), output `designSynced`. Not yet verified with a real LLM run.

**`sm-troubleshooter-agent` 1.0.0 + sm-workflow 2.2.0 (2026-11-21).** User wants an escalation developer for results that compile but do not work. Constraints: the target customers run closed networks (finance), the POC runs in the same closed network at the company's cost → open-weight models only, sized for a modest server. User's choice: default Agents stay on `qwen/qwen3.8-27b`, the troubleshooter uses `model.name: openai/gpt-oss-120b` (117B/5.1B active, Apache 2.0, 131K context, OpenRouter id = HF `openai/gpt-oss-120b`), `reasoning: high`. (DeepSeek V4-Flash was briefly set as the default and reverted the same hour.) Route: step17 `전문가 해결` → step23/24 re-read `03-1`/`03-2` → step25 AGENT (`instruction: ${arrival}` = the symptom) → step16 compile → step17; `onFailure: step17`. Prompt: trace each symptom screen → Controller → SQL → table, diff against a working original feature, read library sources when an API is suspect (overrides `source-investigation`'s "don't follow common internals"), cite file:line or leave it in `unresolved`, don't repeat approaches from earlier 재개발, mirror every fix into the design (`requiredWrites: [${input.base_dir}/03-1.design.md]`). Tests: `SmDecisionFlowTest` scripted route + step25 run. Not yet run against the real model.

**`sm-troubleshooter-agent` eval, first run (2026-11-22 11:14, run id `20261122-111421`, model `openai/gpt-oss-120b` because the local definition still had `model.name` — the user had already reverted it to qwen on Windows, merged later).** Case `eval/sm/troubleshoot-delete` (real cause: DELETE `WHERE mb_id = #{mb_id}` never set). 증거없음: success in 215 s / 49 rounds / 48 calls, but 3/5 — it re-diagnosed the already-fixed `@RequestBody` error from `history` and missed `mb_id`. 시험환경(DB연결): failed after 962 s / 141 calls, 0/6, 0 × `dbQuery` — it copied the Korean work path `…/20261122-111421/전문가_해결_…` as `…-전문가_해결_…`, never found dev-resources and burned the budget (reserve guard stopped it). Fix in the harness: ASCII case folders (`troubleshoot-none|db|reproduce`). Lesson: Korean path segments are a real risk for path copying; keep work folders ASCII where we control them.

**Second run with qwen (2026-11-22 11:35, `20261122-113524`, ASCII folders) and a baseline.** New definitions (`sm-troubleshooter-agent` 1.2.0 + Skill `troubleshooting`): 증거없음 5/5 (78 s, 26 calls), DB연결 6/6 (51 s, 23 calls, 1 × `dbQuery`), 재현 8/9 (258 s, 45 calls: dbQuery → fix → `applyOverlay` → `runShellScript` → browser login/check/delete → `dbQuery`; the row was really deleted on the test server — note it was the shared `testApp` row `게시물1-1`; it skipped "reproduce before fixing"). Baseline = the 2026-11-22 morning definition (1.0.0, no Skill, qwen) on 증거없음 in a module copy: also 5/5 (100 s, 24 calls). **So this case does not discriminate**: in the fixture state (checkbox already fixed) `mb_id` is the most visible remaining fault, while the live runs failed in earlier states. n=1 each. The "checkbox does not stay checked" observation from my manual probe was most likely an artefact of a forced click — the Agent's normal browser clicks checked the row and the delete went through. Next: a discriminating case needs the dev-resources state from before the 10:29 run (not kept) or a new failing case; use repeated runs (n≥3).

**Runaway reasoning → one in-loop retry (2026-11-22, run `f2cf12b3` step22 17:14–17:19).** Failure class (per `ai-engine-agent-principles.md`): **model** — qwen3.8-27b found a real cause (`FileService.imageSave` needs `setUserSession`, missing in the new Service) and then repeated the same two sentences in `reasoningContent` until `finishReason=LENGTH` (round 12: 255 s, 60,000 output tokens, text empty, no tool call). `AgentExecutor.textOf` turned it into a step failure; everything read so far was lost (the `call()` retry would restart the conversation anyway). Fix: `common.advisors.RunawayRetryAdvisor` (order -60, inside the tool loop, outside `AgentCallStatsAdvisor` so both rounds are logged): a round with LENGTH + blank text + no tool calls is discarded and re-sent once per Agent call with the same messages plus a user note ("[엔진 안내] … 이미 내린 결론을 다시 쓰지 말고 Tool을 부르거나 답을 쓰라") and the first 800 chars of the discarded reasoning (keeps the finding). Uses `CallAdvisorChain.copy(this)` to call the inner chain twice; the note is only in that request copy. Off with `dstone.ai.agent.runaway-retry=false`. Tests: `RunawayRetryAdvisorTest` (response shape copied from the failed run). Not yet measured on a real rerun. While running the full suite, found a regression from the earlier `OverlayTool` mtime fix (same size + same mtime ms between source and overlay file left the source content); fixed by not copying overlay-owned paths in the source pass (also removes the double copy).

**qwen sampling params — tried and reverted (2026-11-22, user decision; `ef0ea570` was reverted, its commit message overstates the testing).** Current setting is the original one: `temperature 0.4`, no presence penalty, no top_p/top_k/min_p. Measured on WSL with eval cases restored from git into `/app/dstone/temp/eval` (volatile), two engine copies: (a) `troubleshoot-delete-db` ×5 per arm, all 6/6 — but the changed arm was temperature 0.6 + presence_penalty 1.0 + top_p 0.95 + top_k 20, **not** the combination that was committed; no 60k runaway round in either arm, so any effect on runaway reasoning is unknown. (b) `design-write` (architect, own temperature 0.2, so the global temperature was never exercised): top_p 1/top_k 0/no penalty 3/3 full code (32–40 KB, 4 java + 3 jsp blocks); top_p 0.95 + top_k 20 with penalty 2/2 and without penalty 2/2 had no java/jsp blocks (15–18 KB), yet passed the weak checks; penalty 1.0 with top_p 1/top_k 0 2/2 full code (35–40 KB). top_p and top_k were not varied separately, and the baseline emulated "unset" with explicit neutral values. **Never tested:** troubleshooter with temperature 0.6 + penalty only, developer and every other Agent with the penalty. Test those before enabling it again (the global penalty reaches every Agent on the openai provider). Useful findings: `spring.ai.openai.chat.options.*` incl. `extra-body` does reach the request body merged with per-Agent options (checked with a capture server); `-D` overrides of `extra-body` values arrive as strings (OpenRouter 400), use `SPRING_APPLICATION_JSON`; design-write checks should also require code blocks.


**sm-workflow 2.3.0 — fixes stopped getting lost (2026-11-22, diagnosis of runs `f2cf12b3` and `86b3660b`).** Failure class: workflow structure and engine, not prompts. (1) step09→10 and step05→07 rewrote existing documents, so fixes from 재개발/전문가 해결 vanished: step26/28 (`readFileLines` line 1 as an existence check, `onFailure` = write new) route existing documents to `document-revise-agent` (step27/29); a full rewrite is only the human's [설계 다시 작성]/[영향도 다시 작성]. (2) `step14` `saveError: compileError` clears the stale error. (3) step30 hands the reviewer's reason over with the human's decision; step06 got [다시 리뷰]. (4) `readFile` with an explicit `maxChars` fails instead of cutting (limit = min(maxChars, max-result-chars)); without it, unchanged. (5) `receiverOf` became `receiversOf` (follows `next` and `onFailure` through TOOL steps) so rewind to step10/07 still restores the decision.

Measured with qwen3.8-27b on a copy of `86b3660b`'s documents (47,435-char design holding 4 history lines of fixes; one change injected into the impact document), n=3 each:

| | history lines kept | `thumFileId` / `dataSource.get` / `setBoard_no(` kept | design size | changed lines |
|---|---|---|---|---|
| 2.2.0 step10 rewrite | 0/4 ×3 | 0/8, 0/4, 0/2 ×3 | 29–31k | 1,741–1,954 |
| 2.3.0 step27 revise | 4/4 ×3 | 8/8, 4/4, 2/2 ×3 | 47.6–47.7k | 9 ×3, change applied ×3 |

One revise run also added an unrequested scale cap (no upscaling). Only this one change shape was measured; a large requirement change through step27/29 and a full workflow run were not. Still open from the diagnosis: first-pass design quality, static and runtime gates before the development approval, project-convention Skill on site, eval checks that measure behaviour (developer-write scored 10/10 on a design with known runtime defects).

**sm-workflow 2.4.0 — verify before the development approval (2026-11-23).** User approved "clone a disposable DB per run and apply DDL only there", and asked that it not be app-specific. Design choices and why:
- separate DB server process, not a second schema on the same server: LLM DDL may say `DROP DATABASE` or `otherdb.table`.
- SOCKS guard via `JAVA_TOOL_OPTIONS` (`socksNonProxyHosts=` empty), not URL rewriting: addresses come from env vars, code, JNDI. Intercepts localhost on JDK 8/11/21/24 (Linux, Windows); NIO bypasses it, hence the artifact check (fail closed).
- exceptions are per project: an engine-wide `ojdbc` trust would have opened every Oracle project.
- `sm-auto-fix-agent` is separate from the troubleshooter so the unattended path cannot apply to the original or boot a server on the original DB. The per-step guard alone left a hole before `startSandboxServer` succeeded; closed the same day, see below.
- verifier contract is `browser_navigate|browser_snapshot`: navigate already returns a snapshot; requiring snapshot threw away correct answers (2/2).

Verified: attack test on both DB kinds (14 hostile scripts, original unchanged); Tool-path E2E on Nexacro WAR, two Spring Boot+MySQL SPAs, a WAR with legacy Spring, a Boot+PostgreSQL app, and an NIO app (refused); Windows binaries (MySQL 8.1, PostgreSQL 18.6) x JDK 8/11/21, and Windows 8.1 tools against MySQL 8.4.

Real LLM (qwen3.8-27b), synthetic memo app, entering at step16, graded by an independent HTTP test:

| case | n | result | time |
|---|---|---|---|
| no bug | 3 | 3/3 all PASS, nothing changed | 64-71 s |
| 3 planted bugs (column length, missing WHERE value, partial update loses a value) | 3 | all repaired within 2 fixes as seen from the screen; HTTP test 3/3, 3/3, 2/3 (one fix was only in the HTML, so the API still lost the value) | 210-239 s |

Not measured: a full run from a request, a large app with login, first-pass pass rate on several request types. Known gap: the verifier only tests through the screen.

**Same day, after 2.4.0 — guard holes and Oracle sandbox.**
- Holes found after the 2.4.0 commit: (1) the per-step guard began only after a successful start; (2) a Tool returning `{"success":false}` was recorded as succeeded, so `requiredTools: startSandboxServer` passed on a failed boot; (3) the shared browser could still show the original app. Fixes: `execution.toolPrerequisites`; the success record ignores `success:false` (only there: putting it in `FileAccessRule.isFailure` would make the repeat guard block compile → edit → recompile); `browser_*` waits for a navigate to the sandbox.
- ojdbc routes, measured with fake endpoints on JDK 8/11/21/24: 11.2, 21c, 23ai honour SOCKS; 12.2-19.25 use NIO unless `oracle.jdbc.javaNetNio=false` (an app setting true wins, hence the artifact scan). So `ojdbc` no longer needs a trusted-libs exception.
- Oracle = per-run PDB on a dedicated test CDB + Data Pump network import as the unprivileged schema user (privileged importer gets ORA-39149) + a TNS relay that rewrites SERVICE_NAME/SID. With javaNetNio=false the driver splits connect data into 255-byte DATA packets; the relay must reassemble.
- Verified on two disposable 23ai Free instances: 92 checks (16 driver jars x 4 URLs, 14 hostile scripts, orphan PDB cleanup, original unchanged), Tool-path boot of two Spring Boot apps (ojdbc 19.3 and 23.5, 57-61 s). Not verified: 19c/21c servers, mixed versions, non-UTF8 source.
- Rechecked after the reboot: a MySQL WAR carrying ojdbc6 + ojdbc8 boots through `startSandboxServer` with no `sandbox-trusted-libs` entry (HTTP 200, original DB and site refused, original checksum unchanged); the real-LLM verify loop (planted-bug memo case) still repairs all three bugs with the new guards, and no guard refused a normal step.

**First full runs from a request (2026-11-23, sm-workflow 2.4.0, qwen3.8-27b on OpenRouter).** Synthetic Spring Boot + MySQL app (employee list only), knowledge test instance on a disposable PostgreSQL, disposable source MySQL. Three requests that state the API contract: new table CRUD (memo, 12 checks), search + paging on the existing list (search, 9), business rules (notice: required fields, period check, only current notices, 11). Every approval chose the forward route (step06 그대로 진행, step08/11 승인); stopped at step17. Step ids here are the 2.4.0 numbering before the designer renumbered the workflow (commit b4d66c99, same day). Graded with no LLM: boot the result on a fresh sandbox clone, call the API, query the clone. "first" = the dev result right after the first step16, "final" = when the run stopped. 15 runs, two at a time. Harness and data are in temp only.

| request | reached step17 | first all-pass | final all-pass | time to step17 |
|---|---|---|---|---|
| memo | 4/5 | 3/5 | 4/5 | 566-854 s |
| search | 4/5 | 4/4 | 4/4 | 242-378 s |
| notice | 2/5 | 4/5 | 5/5 | 339-448 s |
| total | 10/15 | 11/14 | 13/14 | median ~7 min |

End to end (reached step17 and all checks pass): 10/15.

Failure classes:
- Engine / provider (5/15, the largest): one LLM call got no response for 5 min (`timeout: 5m`), okhttp cancelled the stream and the step failed, so the whole run stopped (step34 x4, step05 x1). The call before it was normal each time (14-19k input tokens). Not retried although `max-retries: 1`. Cause not settled: provider stall or a reasoning runaway (calls are not streamed and `max-tokens: 60000`, so a long generation sends no bytes; the longest successful call was 197 s). Candidates: retry a timed-out call once, lower the output cap for Tool-loop agents.
- Developer (3 of 14 first results): partial update lost the body (memo-4, memo-5), delete did nothing (memo-5), the list returned `start_date` instead of the promised `startDate` (notice-3). memo-5 and notice-3 were repaired by the auto-fix loop (1 and 2 rounds); memo-4 stopped on the timeout before its verification finished. One more first result (search-1) had a screen-only bug (department options hard-coded as `개발부`, DB holds `개발`); the API grader cannot see it, the verifier found and fixed it.
- Requirement review failed in 3 runs (memo-1, memo-5, notice-3), each time on a real ambiguity in the request (update keeps blanks vs title required; date format). The forward route was taken, so this measures "human ignores the review".
- Verifier: no false PASS seen (every run that reached step17 graded all-pass); each FAIL it raised was a real defect.

Limits: small app without login, requests spell out the API, the grader checks the API only, n=5 per request, approvals never send work back.

**LLM read-timeout retry (2026-11-23, after the full runs).** All 5 lost runs ended in `com.openai.errors.OpenAIInvalidDataException: Error reading response` <- `InterruptedIOException: timeout`: OpenRouter sends the 200 headers first, so the openai-java SDK treats a stalled body as bad data, not a retryable connection error, and `max-retries` never applies. `LlmCallGateAdvisor` (inside the Tool loop, one HTTP request per call) now resends that one request immediately, `dstone.ai.llm.gate.read-timeout-retries` (default 1), counted apart from the 429 retries; not when the thread is interrupted (cancel). Worst case for one round becomes 2 x `timeout`. Output cap was left at 60,000: not measured, and design/dev agents write large files through Tool arguments. Unit-tested only; the full runs were not repeated.

**Reference-code premises (2026-11-23, run 0bc967d2, image board on testApp).** The run took 40 min to the dev approval; 22 min of it was three verify passes. Both defects came from the architect (the developer copied the design faithfully): it took a Kendo grid `command` handler body (`this.dataItem`, `this` = grid) but called it from a template `onclick="f.call(this, event)"` (`this` = the a/img element), and it took the popup-opening screen from the member feature but the popup Controller from the sample board (which has no popup), so `json_string` sent by `genexon.PopWindowOpen` was never parsed. The verifier found them one per pass. Fix = generic `source-investigation` §4 (move the premises with the code: who calls it and how; take sender and receiver from the same reference feature) + project Skill `skills/projects/testApp/gnx-crud-screen` (app facts). Eval `conf/eval/testApp/design-imageboard` (not in git since 2026-11-24, recoverable from commit e9541f7a) (architect input copied from the run; graded with the new `fileNotMatches`/`fileMatches`), WSL test instance on 8181, n=3 each:

| definitions | call style ok | popup parses json_string | all pass | time |
|---|---|---|---|---|
| before | 2/3 | 2/3 (one invented `genexon.popData`) | 1/3 | 103-118 s |
| generic Skill only | 3/3 | 3/3 | 3/3 | 122-589 s |
| generic + project Skill | 3/3 | 3/3 | 3/3 | 101-877 s |

The long runs are not the Skill: the 877 s run had two calls of 303 s / 345 s with 172 / 6,498 output tokens (read timeout + resend), the 589 s run three 85-102 s calls with 11-15k output tokens. Grading pitfalls hit while building the case: a regex crossing into the next method passed a popup method that ignored `json_string`, and `json_string` missed `getJson_string()` — bound the match to the method and accept `[Jj]`. Verifier side (A2: 1st pass uploaded through the menu, 2nd/3rd opened the screen URL directly, never sent the upload and called it a headless limit → BLOCKED; A3: PASS with "미확인" in the evidence) got `test-environment` §4 and verifier 1.3.0 (partly tried = BLOCKED). Its eval `conf/eval/testApp/verify-imageboard-reverify` needs the Windows sandbox (Tomcat/Maven/Playwright) and was not run; its checks were confirmed only against the recorded 3rd-pass answer (fails all three answer checks as intended).

**sm-workflow 2.8.0 — reference feature code + static gates before humans (2026-11-25).** User asked why an image board takes so long and has so many defects. Diagnosis from runs daa7c276/ff9ec3c7/0bc967d2/9dc51bb8: 76% of wall time is human approval waits (118 min run, 89.7 min waiting), each defect a human finds costs a 20–40 min round trip; every image-board defect was a project-convention gap (old Kendo upload event, grid handler `this` premise, popup sender/receiver taken from different features, `setUserSession` precondition), plus format errors only seen at boot (unclosed fence in DDL doc). Changes (user picked A + B):
- A: dstone-knowledge `GET /revisions/{id}/feature?entry=` (`FeatureService`, `FeatureDao.xml`) walks screen → REQUESTS → handler → CALLS… → EXECUTES_SQL, handler → RENDERS → popup screen (2 hops), screen ← RENDERS ← opener; skips shared scripts (>2 screens), MODEL/UTIL layers and ≤3-line get/set; caps 8 screens/80 methods/40 SQL. Checked on testApp (member: list + popup + upload chain incl. `FileService.imageSave`), anybiz_prd, testVueApp (`{seq}` URLs), H-Energy (Nexacro, server chain only). ai-engine `KnowledgeFeatureTool.knowledgeFeatureCode` reads those line ranges from the source root into `02-1.reference-code.md` (default 56,000 chars because step49 reads it with `maxChars: 60000`; priority screen → popup screen → handler → depth-2 → SQL → deeper; omitted pieces are one list line each — per-piece headings ate ~20k chars and pushed the upload popup out). Impact agent 2.2.0 writes `## 참고 기능`; steps 46–49 build it; architect 2.3.0 gets `reference_code`/`reference_error`.
- B: `StaticCheckTool.checkDocuments` (unclosed fences, table cell counts, `SandboxDdl.problemOf`) after design (step50 → revise once, step52) and `checkSources` (XML + MyBatis duplicate ids, JSP scriptlet/taglib balance, `node --check` on JS without JSP code) after compile (step53 → developer once, step58); pending tasks → developer once (step54/55/57). Retries go through separate steps so stale `check_result` never reaches a fresh development.
- Eval (qwen3.8-27b, WSL copy on 8181, n=3 each), cases `design-imageboard-upload` (baseline) / `-ref` (same input + reference code for sampleBoard.jsp + member.jsp), 7 checks = old 4 + kendoUpload saveUrl / imageSave / no FormData: baseline 7,6,7 (the 6 used `FileService.fileSave` — check too narrow, not a defect), avg 261 s, 33 tool calls, 995k prompt tokens; ref 7,7,6 (the 6 is a real defect: grid handler body with `this.dataItem` called from `onclick .call(this)`, same as 0bc967d2), avg 90 s, 22 tool calls, 639k prompt tokens. **The case does not discriminate accuracy**: its impact document was already hand-curated with the member upload/popup line ranges. Cost drop is suggestive only (n=3, one 631 s baseline outlier). Not measured: a full run where the impact agent itself writes `## 참고 기능`, B on a real run.
- Found while testing: `conf/application.yml` has `dstone.ai.test.llmcall: true`, so scripted sm tests are skipped by default; with `-Ddstone.ai.test.llmcall=false` 6 tests in `SmDecisionFlowTest`/`SmKeepFixesTest` already failed before this change (step names now carry `NN-`, step06 routes renamed and `다시 리뷰` removed in fcc36ffd).
- Full run after the commit (2026-11-25, execution 55b0be49 on a WSL copy :8181 + knowledge copy :4181, qwen3.8-27b, image-board request on /app/testApp, every approval took the forward route within ~25 s): request → development approval in **16 min 07 s** (03:42:47 → 03:58:54). Impact agent wrote `## 참고 기능` (member.jsp + memberRegi.jsp, noted the thumbnail image popup had nothing to model on); step48 gathered 53,393 chars (40 pieces); the design followed every convention that broke earlier runs (kendoUpload saveUrl → `setUserSession` → `imageSave`, popup Controller parses `json_string`, no `.call(this)` + `this.dataItem`); step50 ok, step53 ok twice. First verification: 13 PASS, 1 BLOCKED (paging with 3 rows), 1 FAIL — exactly the part without a reference (image popup div appended to the parent frame but initialised with the iframe's `$`, and kendoWindow `content` given HTML instead of a URL); one auto-fix (223 s) fixed it, re-verification 14 PASS + 1 BLOCKED. Compare daa7c276 (2026-11-24): 28.6 min machine time and a false PASS a human had to catch. Issues seen: (1) step57 retried the developer for a pending item that only a human can apply (DDL on the real DB) and the model then called Skill `gnx-crud-screen` 5× → repeat guard, harmless (onFailure → step18); the pending-retry route cannot tell "unfinished" from "for a human". (2) `splitEntries` took the note line under `## 참고 기능` as an entry (fixed: only path/URL-like tokens). n=1.
- Fix for (1), sm-workflow 2.8.1 / `sm-developer-agent` 2.5.0: the developer also answers `unfinished` (pending items it simply did not get to); step54 reads `${state.develop.unfinished:0}`, so pending items that need a human decision or a DB change no longer trigger the retry, and a missing field means no retry. Scripted tests only (`SmStaticCheckTest`); not re-run with the real model.

## 2026-11-27: 실행 0fb4c669(회의실예약, "목록이 노출되지 않음") 기준선과 관측 보강

- 사례 두 개를 step 스냅숏으로 만들었다(초안 요청은 `/app/dstone/temp/eval-meetingroom/*.json`, 저장은 관리자 로그인이 필요해 `save-cases.sh`를 사람이 실행). 두 사례 모두 Windows 경로(`C:\Users\…\rev\3813184e7834\src`)와 Windows 쪽 테스트 서버를 쓰므로 Windows 엔진에서만 돈다.
  - `verify-meetingroom-reported-issue`(`sm-verifier-agent`, step35-9): 사람이 알린 오류를 따로 재현함 / 알린 오류를 PASS로 내지 않음 / TASK-01 ①을 PASS로 내지 않음 / dbQuery 1번 이상.
  - `develop-meetingroom-list-not-shown`(`sm-developer-agent`, step17-7): 답을 냄 / done 콜백의 첫 인자를 `[0]`으로 꺼냄 / `x && x.results ?` 모양을 남기지 않음.
- 기준선(그때 답으로 미리 채점, LLM 호출 없음): 검증 **2/4**(재현 기준 없음 ✗, TASK-01 ① PASS ✗, "알린 오류 PASS 아님"은 재현 줄이 없어 헛통과, dbQuery ✓), 개발 **0/3**(빈 답으로 실패).
- 고친 것(실패 분류): 입력 — `reported: ${state.developApproval.comment:}`(step35), `recent_changes: ${state.workChanges.diff:}`(step17·34). 범용 Tool — `checkDdlApplied`의 INSERT 행 확인, `fileChanges`의 `copyDir`/`diff`. 프롬프트 — 목록 기준은 화면에 행이 보여야 PASS(판단 기준이 모호했던 것만).
- 남은 측정: 배포 뒤 검증 사례는 사례 YAML의 `input:`에 `reported: 목록이 노출되지 않음.`을 더해 3번 이상 돌려 비교한다. 개발 사례는 그때의 diff를 스냅숏에서 되살리지 못해(Windows 쪽 스냅숏 폴더를 찾지 못함) `recent_changes` 없이 프롬프트 효과만 잰다. ④의 효과는 실제 실행의 재개발에서 본다.

## 2026-12-01: 실행 03a3a2b5, 검증 전에 거르기와 업로드 시험 파일

- 관측: 12-01 재개 뒤 약 15분 가운데 검증 3회가 약 8분, 자동 수정 2회가 약 3.5분. 2차 결함은 `href='javascript:imageBoardView(event)'`(눌러야 드러나는 오류)였고,
  확인 불가 9건 중 3건은 시험 파일이 그림 하나뿐이라서였다(허용 외 형식, 10MB 초과, 2개 선택).
- 고친 것(범용 Tool): `checkSources`가 href의 `javascript:` 주소에서 `event`를 쓰는 줄을 problem으로 낸다(step53 → step58에서 개발 Agent가 한 번 고침).
  `startTestServer` 결과의 업로드 시험 파일을 그림 2개·글자 파일·큰 그림(`upload-sample-large-mb`, 기본 11)으로 늘렸다.
- 한계: 함수가 `event`를 실제로 쓰지 않는 옛 코드도 걸린다(고치는 횟수가 1회라 흐름은 막지 않는다). 효과(검증·수정 회차 감소)는 다음 실행에서 본다.
- 남은 것: 3차 검증이 새 id(`알린 오류-1`)로 1건만 답해 누적 결과가 갱신되지 않은 원인.

**`sm-architect-agent` 2.8.0 — reasoning high → medium (2026-12-03, Windows run `b48716d5`, REQ-20261203-004 testB2bApp).**
- 증상: step12에서 설계서를 쓰기 직전 라운드가 답도 Tool 호출도 없이 `max-tokens` 60000을 다 썼다(186~212초씩). qwen3.8-27b에서 3번, `deepseek/deepseek-v4.1-flash`로 바꾼 뒤에도 1번 났다. 평소에는 로그 3,400라운드 중 2번뿐이었다.
- 추정 방아쇠(미확인, 버린 라운드의 추론 글이 남지 않음): 영향도분석서는 "신규기능"이었지만 결정은 기존 `catalog.js` 재사용·일부 수정이었다. 그래서 [설계하는 법]의 두 갈래 어디에도 맞지 않았다. 분석서 경로 `src/main/...`도 실제 `src/src/main/...`과 달랐다.
- 조치: `reasoning: medium`. 추론 글과 설계서(`writeFile` 내용, 1.7만~3.1만 토큰)가 같은 출력 한도를 나눠 쓰기 때문이다. `document-writing` Skill의 "머릿속에서 미리 써 보지 말고 바로 writeFile"은 이미 preload로 들어가 있었는데도 맴돌았다.
- 바꾸지 않은 것: `max-tokens` 60000. 정상 라운드가 최대 39,915토큰까지 쓴다(`sm-developer-agent`).
- 남은 것: 설계서 품질 비교(high로 쓴 qwen 설계서와 비교). 버린 라운드의 추론 글 끝을 `RunawayRetryAdvisor`가 남기게 하는 엔진 변경은 제안만 함.

## 2026-12-04: sm-workflow 3.0.0 요구 명세와 엔진 보완(M1)

- 맴돈 라운드의 추론 글: `RunawayRetryAdvisor`가 버리는 라운드를 LLM 로그에 `RUNAWAY`로 남긴다(토큰 수, 추론 앞 3천 자·끝 1만2천 자). 다음에 맴돌면 방아쇠를 로그로 확인한다.
- `model.maxTokens`: Agent별 출력 상한. 아직 어느 Agent에도 적지 않았다(정상 라운드가 최대 39,915토큰). 맴도는 Agent가 다시 나오면 RUNAWAY 로그를 본 뒤 줄여 본다.
- 공통 프롬프트에 "답과 문서는 한국어로". 1,168라운드 중 651이 영어였다.
- `sm-requirement-analyze-reviewer-agent` `reasoning: low`: 통과/불통과 하나에 평균 출력 8,000토큰, 38초(23회).
- 요구 명세 Agent 실측(qwen3.8-27b, 회의실 예약 요청서): Tool 없이 JSON 한 번, 43초, 행동 24·질문 8.

## 영향 후보 구간 실측 (2026-12-09, sm-workflow 3.2.0, qwen3.8-27b, HI-Japan 리비전 209)

요청: GAP-05(장기연납 연도 갱신) 기반 요청서, 요구 명세 1벌을 고정하고 영향도 분석부터 3회씩. 정답은 GAP 문서 5-8절에서 고른 11개 프로그램.
정답은 둘로 나뉜다. 고칠 것: `JABA1101`, 공제증명서(`JIMC1000`·`JICC0300`·`JIAC0000`), 감액 검사(`JIEC0100`·`JICC0300`), `JIMC0800`. 회귀만: `JABA1100`·`JABA1110`·수수료(`JMA`).

| | 기준선(3.1.0, 영향도 Agent만) | 새 흐름(3.2.0) |
|---|---|---|
| `knowledgeImpact` 호출 | 3회 모두 0번 | 대상마다 기계로 |
| 정답이 분석서·후보에 나옴 | 6 / 8 / 6 (11개 중) | 후보 121 / 143 / 140묶음, 판정 40, 미판정 80~102 |
| 판정 | - | 회귀만 25/16/20, 무관 15/24/20, **수정 필요 0/0/0** |
| 비용 | 영향도 Agent 47~130초 | 영향도 Agent 114~158초 + 판정 39~40회(입력 157만~227만 토큰, 호출 합계 550~876초, forEach 8개 병렬) |

- 회귀만 정답(`JABA1100`·`JABA1110`·`JMA`)은 판정에 오르면 회귀만으로 맞게 나왔다.
- 고칠 정답은 판정에 오른 것이 모두 회귀만·무관이었고, `JABA1101`·`JIEC0100`은 매번 미판정에 묻혔다.
- 실패 분류: **입력**(영향도 Agent의 변경 대상). GAP 문서에서 "고칠 것"은 해결 방법(보험료를 해마다 저장, 감액 검사 변경)에서 나온다. 영향도 Agent는 3회 모두 다른 대상(재계산하는 `JI_AGMT_ED_AMT_DET`, 테이블 통째로)을 적었고 대상도 매번 달랐다. 테이블 통째 대상과 `followWrites`가 후보를 120묶음 넘게 불렸다. 판정 Agent는 받은 대상에 비추어 SQL을 읽고 근거를 대며 판정했다(예: `JIAC0000D`가 바뀌는 테이블을 읽지 않음을 보이고 무관).
- **판정만 실험**(영향도 Agent를 빼고 GAP 문서의 해결 방법대로 손으로 쓴 대상 3개: METHOD 2, 새 칸이 생기는 TABLE 1): 후보 38묶음 모두 판정, 수정 필요 2/3/5.
  나온 것은 컬럼을 하나하나 적은 INSERT(`JICT0015D.insertJiEdAmtDue`)와 그것을 쓰는 계약 확정·이동 처리, 금액 `SUM`으로 계좌이체 자료를 만드는 SQL(`JIMC2000D.xml`, GAP 문서에도 없던 것) — 두 곳은 원본에서 확인했다.
  못 잡은 것(공제증명서의 연도 선택 입력, 감액 검사 규칙, 만기 조회 조건 재사용)은 요구가 새로 정하는 변경이라 데이터 흐름 판정으로는 나오지 않는다. 판정 Agent는 쓸 만하고, 병목은 변경 대상이라는 결론.
- **영향도 Agent 2.9.0**(변경 대상 고르는 순서: 값의 모양 먼저 → 데이터가 바뀌는 메소드만 → SQL·VO → 화면은 FILE, 10줄 이내, 대상 칸엔 확인한 이름만. 예시는 대상 앱과 무관하게) 실제 흐름 3회:
  후보 37/42/48묶음(미판정 0/2/7), 수정 필요 3/1/2, 회귀만 정답은 그대로 맞음. 영향도 Agent 50~68초, 판정 37~40회(입력 223만~304만 토큰), 영향 후보 구간 실제 시간 약 3분.
  대상은 COLUMN(`…JPY_ETQK_DDCT_CERT_PREM` 등)·STATEMENT로 좁아졌다. 다만 Agent는 "새 칸"이 아니라 "기존 칸 값을 다시 계산"하는 해결을 골라, GAP 문서 기준의 고칠 것(새 칸을 복사하는 INSERT 등)과는 다른 후보가 수정 필요로 나왔다. 그 판정은 아래 사람 검토를 보라.
  분석서 자체의 정답 언급은 2~3개로 줄었다(영향받는 곳을 쫓지 말라는 2.8.0 규칙 때문. 그 몫은 후보 구간이 맡는다).
- **사람 검토**(2.9.0 3회의 수정 필요 6건을 원본과 대조, Agent가 고른 해결 기준):
  그대로 고칠 곳이 맞은 것은 0건. 과잉 4건 — 바뀌는 SQL을 VO째 넘기기만 하는 DAO(`JICT0022D.java`, 2회), 계획 테이블을 실제 테이블로 옮기기만 하는 확정 처리(`JIAC0030S`, 다른 2회는 회귀만), 바뀐 값을 읽기만 하는 계좌이체 생성(`JIMC2000M`, Tool 한도로 SQL을 못 읽었다고 스스로 적음).
  쓸모 있는 2건(`JIAF0000M`, `JIEC0100M`)은 이유에서 진짜를 찾았다 — 이동 때 환급 보험료를 남은 미납 회차에 나눠 쓰는 기존 로직 `JIAC0050S#saveEdAmtDue`. 영향도 분석서는 R-01을 "재계산 로직 없음, 신규"로 적었지만 비슷한 분배가 이미 있어, 새 로직은 그 메소드를 고치거나 해지·환급 갈래와 겹치지 않게 해야 한다(GAP 문서의 감액 검사 `JICC0300`·`JIEC0100`과 같은 길).
  그런데 `JIAC0050S` 후보 묶음 자체는 3회 모두 회귀만이었다. 그 묶음엔 진입점이 없는 메소드(`updateBactXfrReqYnForFail`)만 들어 있고, `saveEdAmtDue`는 진입점 묶음 6곳 이상의 길 가운데에만 있었다. 판정 Agent가 공통 메소드를 진입점마다 따로 보니, 같은 사실을 어느 묶음에 붙일지가 회마다 달라 판정이 흔들렸다.
  실패 분류: **Tool**(`knowledgeImpactAll`의 후보 묶기). 프롬프트 문제가 아니다.
- **공통 메소드 묶음**(`ImpactCandidates.extractShared`: 진입점·화면 묶음 둘 이상이 거치는 메소드를 클래스별 SHARED 묶음으로 떼어 한 번만 판정, 같은 클래스의 CLASS 묶음도 합침)과 판정 Agent 1.1.0, 위 1회차 분석서의 변경 대상을 고정해 후보 구간만 3회:
  후보 41묶음(공통 10). 3회 모두 `JIAC0050S` 묶음에 `saveEdAmtDue`가 들어가 판정 Agent가 분배 로직을 읽었고, 과잉(`JICT0022D.java`, `JIAC0030S`)은 사라졌다.
  그러나 수정 필요 2/0/0 — 같은 분배 로직을 읽고 1회는 "같은 규칙을 따로 구현", 2회는 "값만 바뀌고 로직은 그대로"라며 회귀만. 실패 분류: **프롬프트**(판정 기준이 '자기 규칙으로 다시 계산해 쓰는 곳'을 어느 쪽으로 볼지 정하지 않음).
- **판정 Agent 1.2.0**(바뀌는 값을 읽어 자기 규칙으로 다시 계산·분배·합산해 쓰면, 그 규칙이 '무엇이 바뀌나'와 같은 종류일 때 수정 필요 — 쓰는 테이블이 달라도. 계산 없이 옮기거나 보여 주기만 하면 회귀만) 같은 조건 3회:
  수정 필요 1/3/3. `JIAC0050S`는 **3회 모두 수정 필요**. 나머지는 공제증명서 보험료를 조회 SQL에서 다시 계산하는 `JICT0022D.xml`(CASE WHEN), 납입 방법별로 계산하는 `JICC0300S`·`JICC0300M`(GAP 정답), 해지 때 그 칸 보존을 묻는 `JIEC0100M`(GAP 정답, 원본에선 결론 못 냄). 원본 대조로 확실한 과잉은 0건.
  비용은 판정 40회로 전과 같다(묶음 수가 37→41로 조금 늘었다).
- **영향도 분석부터 끝까지 3회**(영향도 Agent 2.9.0 그대로, 판정 Agent 1.2.0, 공통 메소드 묶음): 후보 186/57/46묶음(미판정 143/16/5), 수정 필요 0/1/0.
  좋은 점: 영향도 Agent가 3회 모두 `JIAC0050S#saveEdAmtDue`를 METHOD 변경 대상으로 직접 적었다(2회차는 "기존: 차액만 균등분배"까지). 변경 대상이라 후보에선 빠지지만 설계로 간다. 고치기 전 3회에선 1회만 적었다.
  나쁜 점: 2.9.0 규칙을 지키지 않는다. 칸 하나가 바뀌는데 TABLE 통째로 적은 것이 고치기 전 측정까지 6회 중 5회(테이블 하나에 메소드 141개가 닿는다), 없는 테이블 이름 1회(`JI_CCRT_CDT_ETQK`, Tool이 실패로 적음), 1회차는 대상 9줄에 TYPE(VO, 메소드 172개)까지. 앞서 "대상이 COLUMN으로 좁아졌다"는 것은 1회만 보고 한 일반화였다.
  그래서 판정에 오른 40묶음 대부분이 "바뀌는 테이블의 다른 칸을 읽는 곳"이라 회귀만·무관으로 끝났고, 공제증명서 계산(`JICC0300S`)은 대상이 공제증명서 칸을 가리키지 않아 회귀만이었다.
  실패 분류: **입력**(영향도 Agent의 변경 대상). 프롬프트 규칙은 이미 있고 모델이 따르지 않는다. 다음 후보는 기계 검사(이름이 분석 결과에 있나, TABLE인데 change에 그 테이블 칸 이름이 있나)로 되돌려 고치게 하는 것.
- **변경 대상 검사(sm-workflow 3.3.0, `knowledgeCheckTargets` → 걸리면 `document-revise-agent`가 표만 한 번 고침)로 끝까지 3회:**
  3회 모두 첫 검사에 걸렸다(모두 알림 'TABLE인데 칸 이름이 있음', 문제는 0). 한 번 고친 뒤 3회 모두 통과했고, **TABLE 통째 대상은 0**(전엔 6회 중 5회)이 되었다. 고친 표는 COLUMN·METHOD·STATEMENT뿐이다.
  후보 155/64/41묶음, 수정 필요 0/4/1. 원본 대조: 맞음 2(`JICC0300M` 공제증명서 보험료 계산 — GAP 정답, `JIMC0700M` 수동 입력을 넣을 분납입력 화면 — 요구가 정하는 변경인데 잡힘),
  과잉 3(2회차 `JMAJ0203S`·`JMAJ0307B` 수수료 계산, `JIMC0700B` 미경과 합계 — 바뀐 값을 읽어 계산·합산할 뿐이라 회귀만이 맞다. GAP 문서도 수수료는 회귀만). 과잉은 판정 Agent 1.2.0 기준에 넣은 '합산'이 원인이다.
  남은 것: (1) 영향도 Agent의 해결 방법이 회마다 다르다(미납 회차 칸 재계산 / 계약입출금상세 칸 / `saveEdAmtDue` 메소드) — 후보도 따라 달라진다. (2) 1회차는 계약 확정 메소드(`JIAC0030S#saveAgmtFxed`)를 METHOD 대상으로 적어, 그 메소드가 쓰는 테이블 21개를 읽는 곳까지 따라가 155묶음이 되었다(`followWrites`).
- **판정 기준 다듬기**(변경 대상 고정, A = 과잉이 나왔던 검사 2회차 대상, B = 첫 측정 1회차 대상, 각 3회):
  중간안('변경이 정하는 바로 그 값을 따로 정하는 곳만 수정 필요'): A의 과잉 3건은 3회 모두 회귀만이 됐지만, B 1회에서 분배 로직 `JIAC0050S`를 "입력만 달라진다"며 회귀만으로 놓쳤다(나머지 B 2회는 LLM 크레딧 소진 402로 무효).
  **1.4.0**(경계를 '만드는 값의 뜻'으로: 바뀌는 칸과 같은 뜻의 값을 자기 규칙으로 만들어 쓰면 수정 필요, 다른 뜻의 값(수수료·합계·통계)을 만들면 회귀만):
  A — 과잉 3건(`JMAJ0203S`·`JMAJ0307B`·`JIMC0700B`) 3회 모두 회귀만, 공제증명서 계산 `JICC0300M` 3회 모두 수정 필요(1.2.0은 1회).
  B — 공제증명서 계산 `JICC0300S` 3회 모두 수정 필요, 분배 로직은 3회 모두 잡혔다(`JIAC0050S` 2회, 1회는 그 위 공통 메소드 `JICC2000S`에 붙음).
  새로 나온 수정 필요(원본 대조, 대부분 확인할 가치가 있음): 같은 보험료 칸을 특정 회차에 직접 UPDATE하는 배치 `JMAJ0306B`, 공제증명서 칸을 비운 채 INSERT하는 `JIAM0200M`,
  합계보험료로 회계 금액 일치를 검사해 예외를 내는 `JABA1100M`(GAP 문서의 고칠 것 `JABA1101`과 같은 길), 합계보험료를 직접 계산해 같은 테이블에 쓰는 `JIAC0030S`, 조회 SQL에서 공제증명서 보험료를 다시 계산하는 `JICT0022D`.
  약한 것: DAO 묶음에 붙은 `JIPT0013D`(실제 고칠 곳은 `JICC0300S`), 같은 조회 SQL을 화면 쪽에서 다시 짚은 `JIMM0800S`. 수정 필요 회당 3~4건.
- 남은 과제: 요구가 새로 정하는 변경(입력 칸, 검사 규칙)은 판정으로 나오지 않는다 — 영향도·설계 단계 몫. 판정이 회마다 1~5건으로 흔들린다. 측정 자료는 `/app/dstone/temp/impact-exp/`(휘발성).

## 2026-12-10: 맴돈 라운드 9건 분류와 "바뀐 줄만 맞추기"(sm-workflow 3.5.0)

계기: Windows 실행 `cded406c`(testB2bApp REQ-20261209-001, `deepseek/deepseek-v4.1-flash`)의 '22-기존 영향도분석서 맞춤'(step38, `document-revise-agent`)이 16분 동안 돌다 실패했다.
이어받은 요구 명세는 수정 이력 한 줄 말고는 같았는데, 지시가 "요구사항분석서 전체에 영향도분석서 전체를 맞춰라"였다.
네 라운드 모두 출력 60,000토큰을 추론에만 쓰고 "Hmm, hmm…" 반복으로 끝났다(`RunawayRetryAdvisor`의 다시 부르기 포함, 재실행에서도 같음).

지금까지 남은 RUNAWAY 기록 9건(Windows `LOGS/dstone-ai-engine/llm`)의 분류:

| 실행·step | Agent | 일의 모양 | 다시 부른 라운드 |
|---|---|---|---|
| cded406c step38 ×4 | `document-revise-agent` | 끝없는 전체 대조(두 문서의 어긋난 곳 전부) | 0/4 회복 |
| 7e86ebd0 step106 | `document-revise-agent` | 정해진 한 줄을 고칠지 망설임 | 회복 |
| 20261210 09:51 | `sm-impact-judge-agent` | 후보 하나의 수정 필요/회귀만 망설임 | 회복 |
| 63886a0f step35 | `sm-verifier-agent` | 기준 하나를 BLOCKED로 둘지 망설임 | 회복 |
| 20261206 09:02 | `sm-design-assist-agent` | 열린 질문 찾기(끝이 느슨함) | 회복 |
| b0d75293 step17 | `sm-developer-agent` | 고칠 것이 코드가 아님(테스트 서버 문제)을 알았지만 출구가 없음 | 실패, 처음부터 다시 한 시도에서 성공 |

- 범위가 정해진 일의 망설임은 안내를 붙여 다시 부르면 4/4 회복했다. 끝없는 전체 대조는 0/4였고 모델을 바꿔도 같았다(12-03 아키텍트도 qwen 3번, deepseek 1번).
  실패 분류: **Workflow 구조**(계산으로 구할 목록을 LLM의 추론에 맡김). 원칙은 `ai-engine-agent-principles.md` 1장 "LLM에게 전부 찾아라/전부 대조하라를 맡기지 않는다".
- 엔진 재시도 정책(맴돈 시도는 처음부터 다시 하지 않고 바로 실패)은 넣지 않았다. 처음부터 다시 한 시도가 회복한 경우가 1건(step17) 있어 근거가 맞지 않는다.
  끝없는 대조를 없애면 남는 것은 회복이 잘 되는 망설임이라 지금 정책(라운드 안 1번 다시 부르기 + 시도 2번)을 유지한다.
- 고친 것(sm-workflow 3.5.0): 뒤 문서를 쓰거나 맞춘 직후 그때의 앞 문서를 기준 사본으로 남기고(`02.impact.basis/`, `03-1.design.basis/`),
  다음 맞춤 전에 범용 Tool `diffFiles`(`DocumentCheckTool`, 수정 이력 절은 뺌)로 차이를 구한다. 같으면 Agent를 부르지 않고, 다르면 바뀐 줄만 instruction에 넣는다.
  설계서는 영향도 승인 의견이 있으면 같아도 맞춘다(step117). 사본이 없으면 맞추지 않고 승인 화면에 알린다. SM 화면의 이어받기는 사본 폴더를 같은 실행에서 함께 옮긴다.
- 실측(deepseek-v4.1-flash, WSL 테스트 `WorkflowStepper`로 step07→111→112→38, 실제 문서 그대로):
  - 오늘 입력(명세 그대로): 0930 실행의 명세 md와 1032 실행의 명세 md를 수정 이력 절을 빼고 비교하면 같다 → `same`, step38을 부르지 않는다(LLM 0회).
  - 명세 한 곳을 바꾼 경우(B-25 라이선스 유효기간 1년→2년, 행동·근거·Q-04 세 줄) 3회: 3/3 성공, 22/37/23초, 출력 2,583/4,620/3,038토큰, 맴돈 라운드 0.
    3회 모두 영향도분석서의 Q-04와 Q-08 기본안("EXPIRE_DT는 배송완료일+1년")을 고쳤고, 1회는 R-05 구분 행과 '변경' 표의 B-25 행에도 2년 기준을 적었다. 그 밖의 줄은 바꾸지 않았다.
    전에는 같은 Agent가 같은 문서로 967초, 출력 97,654~149,802토큰을 쓰고 실패했다.
  - 시험 자료는 `/app/dstone/temp/step38-check/`(휘발성). 시험용 테스트 클래스는 확인 뒤 지웠다.
- 남은 것: '10-이어받은 요구 명세 맞춤'(step84)도 요청서와 이전 명세의 대조라 모양이 같다. 지금은 실패가 없고, 이전 요청서 사본이 carry-over에 없어 같은 방식을 쓰려면 SM 화면이 요청서 사본도 넘겨야 한다.

## 2026-12-10: 맴도는 라운드의 버리는 시간 줄이기 — 작은 상한부터 써 보기(`model.softMaxTokens`)

**측정.** Windows 엔진 `execution.log`(12-06·07·09·10, 라운드 1,461회, `AgentCallStatsAdvisor` 회차 줄). 출력 6만 토큰(한도)에 걸린 라운드가 12-10 하루에만 20번, 3,467초(58분)였다. Agent별 버린 시간: `document-revise-agent` 2,232초(대부분 3.5.0·3.6.0에서 구조로 없앤 맞춤·고치기), `sm-impact-judge-agent` 1,083초, `sm-verifier-agent`·`sm-requirement-analyze-reviewer-agent` 각 152초, `sm-design-assist-agent` 46초. 정상 라운드(6만 미만)의 출력 토큰 최댓값: 판정 14,613(61회), 리뷰 16,129(14회), 검증 15,188(457회), 도우미 20,521(196회), 개발 12,136(198회), 설계·영향도·문서 수정은 32,921~37,991.

**버린 방법 두 가지.**
- 되풀이 글을 일찍 알아채 끊기(스트리밍 중 추론 글 6천 자 창의 zlib 압축률). 정상 답 431건과 한도까지 간 추론 13건으로 재 보니, 압축률 0.04 미만은 13건 가운데 5건만 잡았고 그 5건 중 4건이 이미 구조로 고친 step38·106이었다. 남은 망설임(판정·리뷰·설계)은 "회귀만인가 수정 필요인가"를 말을 바꿔 오가서 글자 반복이 아니다. 정상으로 끝난 라운드 가운데도 한동안 글자 그대로 되풀이하다 스스로 빠져나온 것이 있어(검증 1건 0.027) 끊으면 품질을 건드린다. 게다가 Tool 고리를 스트리밍으로 바꿔야 해서 효과에 비해 크다.
- 출력 한도(`model.maxTokens`) 자체를 낮추기. 다시 부르는 라운드도 같은 상한이라 긴 정상 답이 잘릴 수 있다.

**고른 방법.** `model.softMaxTokens`: 라운드를 작은 상한으로 부르다가 걸리면 그 라운드를 버리고 원래 상한(6만)으로 다시 부르고, 그 뒤 라운드는 원래 상한이다(`RunawayRetryAdvisor`). 정상 답은 늘 원래 상한 안에서 받으므로 품질은 그대로다. 맴돈 라운드는 6만 대신 작은 상한만큼만 버린다(판정·리뷰는 3만 → 약 절반). 답이나 Tool 인자를 쓰다 잘린 경우도 잘린 답을 쓰지 않고 원래 상한으로 다시 부른다. 다시 부를 때는 안내를 붙이지 않는다(같은 날 사용자 질문으로 고침): 작은 상한에서는 맴돎과 깊은 추론을 가릴 수 없는데 "생각은 짧게" 안내가 깊은 추론을 얕게 만들 수 있어서다. 원래 상한에서도 맴돌면 그때 안내 붙여 한 번 더가 돈다. 대가는 맴돎이 두 번 연달아 나올 때 작은 상한만큼 더 걸리는 것. 값은 정상 최댓값의 두 배쯤: 판정 30,000, 리뷰 32,000, 검증 30,000, 도우미 40,000, 개발 25,000. 설계·영향도·문서 수정은 두 배가 6만을 넘어 두지 않았다.

**확인.** `RunawayRetryAdvisorTest` +5(작은 상한에서 정상이면 그대로, 맴돌면 안내 없이 원래 상한 후 계속 원래 상한, 원래 상한에서도 맴돌면 그때 안내, 잘리면 안내 없이 원래 상한 후 뒤 라운드의 맴돎은 지금처럼 한 번 더, 옵션 없는 요청엔 쓰지 않음). 실제 provider(OpenRouter deepseek-v4.1-flash)에서 상한 200으로 3회: 3회 모두 첫 라운드 `maxTokens=200 LENGTH`, 두 번째 `maxTokens=60000 STOP`, 답 정확(1060). 원래 상한이 provider 설정에서 왔을 때도 두 번째 요청에 6만이 실렸다. 실제 SM 흐름에서 줄어든 시간은 아직 재지 않았다.

## 2026-12-14: 빈 답 라운드도 기록하기(`-SILENT.log`)

**측정.** REQ-20261214-001 검토용 분석(실행 `f4945b4e`)에서 `87-영향도 분석`(step08)이 327초 걸렸다. 그 가운데 `sm-analyze-impact-agent`의 두 라운드가 정상 종료(STOP)했는데 답 글도 Tool 호출도 없어 버려졌다: 6회차 28초·6,079토큰(화면 파일 7개를 읽은 뒤), 8회차 138초·32,493토큰(14개 화면을 다 읽은 뒤, 다시 부르자 파일 검색 → `writeFile`). 12-11 이후 기록에서 3번, 모두 이 Agent였다. LENGTH가 아니라서 `softMaxTokens`로는 막을 수 없다.

**모자랐던 것.** LENGTH로 버린 라운드만 `RUNAWAY`로 남겨, 이 두 라운드의 추론 글은 어디에도 없었다(step 스냅숏 `trace.json`에도 Tool 호출만 있다). 그래서 원인 후보 둘 — (1) Tool 호출을 생각 칸에 적어 OpenRouter가 추론 글로 분류했다, (2) 결론만 생각에 적고 끝냈다 — 을 가릴 수 없었다.

**고친 것.** `RunawayRetryAdvisor`가 빈 답 라운드를 버릴 때 `-SILENT.log`(finishReason=STOP)를 남기고, 기록 머리에 추론 글 안의 Tool 호출 모양 수(`<tool_call>` 또는 `"arguments":`)를 적는다. 0이 아니면 (1)이다. `RunawayRetryAdvisorTest` +1.

**다음.** (1)이면 생각 끝의 Tool 호출을 꺼내 실행해 라운드를 살리고, (2)면 분석서의 '현재 코드' 절을 Tool이 채워 한 번에 쓰는 글을 줄인다. 재현은 Windows 엔진의 step 재현테스트로 같은 입력을 여러 번 돌려 본다(WSL 엔진은 `C:\` 경로를 격리 사본에 잇지 못한다).

## 2026-12-17: 출력 한도 맴돎의 원인은 지시 상충 (REQ-20261217-001, sm-workflow 4.1.0)

- Tool 한도에 걸린 것처럼 보였지만 실제로는 출력 한도(RUNAWAY)였다. 영향도 Agent 1번, walk Agent 3번에 빈 답 1번이었고 guard_hits는 0이었다. 영향도 Agent는 "새 상태 코드냐 별도 테이블이냐"를 31만 자 동안 되풀이했다.
- forEach 스레드의 RUNAWAY·SILENT 로그는 실행 폴더가 아니라 `llm/YYYYMMDD/` 바로 아래에 남는다(ExecContext가 스레드를 넘지 못함). 찾을 때 두 곳을 다 본다.
- 원인과 고친 것, 3회 재현 결과는 `ai-engine-scenario-redesign.md` 8절. 재현 3회에서 walk 출력 한도 0번, 영향도 1번(다시 불러 이어짐).
- Tool 한도 숫자는 이제 정의 설정 한 곳에만 있고, 엔진이 시스템 프롬프트에 알린다.

## 2026-12-18: 되풀이가 보이면 똑같은 재호출을 건너뛰기

REQ-20261218-001 검토용 분석의 따라가 보기 '요청한 결과' 관점이 621초 걸렸다. 결론(상태 코드 등록 누락, 여러 달 누적분 지급 방법 없음)을 앞에서 내고도
같은 문단을 되풀이했다. 작은 상한(4만) 101초 → 같은 요청을 6만으로 178초(또 되풀이) → 안내 붙인 재호출은 Tool을 불러 잠깐 풀렸다가 다시 6만을 다 씀 →
처음부터 재시도 → 작은 상한에 또 걸림 → 같은 요청 재호출이 4초 만에 성공.

- **바꾼 것(`RunawayRetryAdvisor`):** 작은 상한에 걸린 추론 글 끝 12,000자에서 똑같은 문장(40자 이상)이 글자 수로 절반 이상이면, 같은 요청 대신
  안내와 반복을 뺀 끝부분 4,000자를 붙여 부른다. 호출당 한 번인 안내 재호출은 쓰지 않은 것으로 둔다.
- **기준 근거:** 12-04~18의 버린 라운드 로그 대부분이 0.6~0.99였다. 0~0.49인 것도 몇 건 있고, 그것은 전처럼 안내 없이 다시 부른다.
- **확인한 것:** 단위 테스트. 실제 LLM으로 시간이 얼마나 주는지는 재지 않았다.

**조건별로 나누기(sm-workflow 4.3.0).** 요구 명세 Agent가 `doneConditions`(요청서 말 그대로, 1~5개)를 적고, step140이 조건마다 '요청한 결과' 호출을
하나씩 만든다. step은 늘지 않았다. 같은 요청(조건 2개)을 실제 LLM으로 3회 돌린 결과:

| | 고치기 전 | 고친 뒤 3회 |
|---|---|---|
| '요청한 결과' 관점 시간 | 621초(1회), 480초 넘게 못 끝냄(1회) | 84초, 49초, 54초 |
| 되풀이 | 두 실행 모두 | 없음 |
| 여러 달 누적분 지급 빠짐 | 잡음(1회) | 1/3 (나머지는 신규 해제 기능이 할 일로 보고 됨) |
| 상태 코드 이름(CTR_STUS) 빠짐 | 조건 판정에서는 '됨' | 2/3 |

- 상태 코드 행은 영향도분석서의 '신규' 절 등록 표에는 있다. 따라가 보기 Agent는 `## 변경 대상`·`## 구분` 표만 받아 "계획에 없다"고 본다. 이번 변경 전부터의 한계다.
- 적발률이 같은지는 이 표본으로 판단할 수 없다.

**판정 흔들림 손보기(같은 날, 같은 입력 3회).** `## 신규` 절을 step157이 읽어 `new_plan`으로 넘기고, lens-done에 "기존 처리를 그대로 불러서는 안 되고
행동에도 changes에도 메울 방법이 없으면 안 됨" 문장을 넣었다.

| | 전 | 후 |
|---|---|---|
| 상태 코드 이름 '계획에 없음'(과한 지적) | 2/3 | 0/3 |
| 여러 달 누적분 지급 빠짐 | 1/3 | 1/3 (나머지는 기존 승인 흐름을 달마다 부르거나 신규 해제 기능이 하면 된다고 봄) |
| 시간 | 84·49·54초 | 194·54·46초 |

- 194초 회차는 작은 상한에서 되풀이가 났고, 새 판정이 잡아 안내를 붙여 다시 불러 끝났다(실제 LLM에서 처음 확인).
- 판정 문장은 누적분 지급에 효과가 보이지 않았다. 더 문장을 더하지 않는다. 확실히 올리려면 요구 명세가 그 갈림을 질문(`questions`)으로 내는 쪽을 본다.

**따라가 보기 Agent의 모델·추론 강도 비교(같은 날).** `step141`만 같은 입력(6개 항목)으로 3회씩 WSL에서 돌렸다. 모델과 강도만 바꿨다.

| | qwen3.8-27b medium | qwen3.8-27b low | gpt-oss-120b | gemma-4-31b-it |
|---|---|---|---|---|
| 회차 시간(초) | 656·160·157 | 249·78·46 | 55·63·76 | 27·24·20 |
| 되풀이 | 6 | 1 | 0 | 0 |
| 출력 토큰 합 | 65만 | 19만 | 7만 | 4만 |
| 묶음 승인 전체 롤백을 알아챔 | 3/3 | 3/3 | 2/3 | 3/3 |
| 그 밖 | '지급 완료 표시 빠짐' 1/3 | 위 지적 0/3 | 새로 만들 것을 "없다"고 함(완료 조건 9건 중 5건) | 임시안을 결정으로 읽음, 얕게 봄 |

- **적용:** qwen 그대로 `reasoning: low`(1.5.0). 항목 하나가 249초 걸린 회차가 있어, 항목별 시간·토큰 한도는 남은 과제다.
- 요청 한 건의 결과이고 채점 기준도 그 요청에서 뽑았다. gpt-oss·gemma는 qwen에 맞춰 다듬은 지시문 그대로였다. Devstral Small 2는 OpenRouter에 없고 장비가 없어 재지 못했다.

## 2026-12-20: 문서 수정 Agent의 맴돎 (REQ-20261220-001, sm-workflow 4.8.0, document-revise 1.6.0)

'92-기존 영향도분석서 맞춤'(step38)이 437초 걸렸다. 6만 토큰 라운드 세 번(137·137·134초)을 버렸고 실제 수정은 25초였다. 고칠 곳 세 군데를 앞에서 찾아 놓고 "이제 고치자"를 되풀이했다.

| 원인 | 고친 것 |
|---|---|
| 지운 질문이 되살아나 문서와 수정 이력이 어긋남 | `==>> 답`으로 닫기(`ai-engine-decisions.md` 6절) |
| 답이 없는 질문과 값 분포까지 넘겨, 이 문서에 옮길지를 따짐 | `diffFiles`의 `ignoreSections`에 행동의 근거·데이터 범위·질문을 더함. 정해지면 행동 표가 바뀐다 |
| unified diff라 무엇이 바뀌었는지부터 따짐 | `diffFiles`의 `items`(표는 ID마다 바뀐 칸만, `RowChanges`) |
| 작은 상한이 없고 `reasoning: high` | `softMaxTokens: 30000`, `reasoning: medium` |
| 안내만 붙이고 같은 조건으로 다시 불러 또 맴돎 | `RunawayRetryAdvisor`: 되풀이가 보이면 추론 세기를 한 단계 낮추고 작은 상한으로 다시 부름(모든 Agent) |

같은 입력 재현(WSL 8181, qwen3.8-27b):

| | 작은 상한에 걸린 회차 | 시간(초) |
|---|---|---|
| 고치기 전(실제 실행) | - | 437 |
| 질문·데이터 범위를 함께 넘김 | 2/3 | 25, 나머지 둘은 132초를 넘겨 중단 |
| 지금 | 1/5 | 23·27·22·43·90 |

- 5회 모두 '한 건이 막힐 때' 질문이 확정으로 옮겨졌고, 명세의 질문을 옮겨 적은 회차는 없다. 1회는 시작일 자동 설정(B-01)을 "표현만 바뀜"으로 보고 반영하지 않았다(사유는 답에 적음).
- 작은 상한과 낮춘 세기만으로는 부족했다. 질문을 함께 넘긴 회차 하나는 낮춘 라운드도 또 걸렸다. 입력에서 판단거리를 빼는 쪽이 효과가 컸다.
- 되풀이 판정은 12월의 RUNAWAY 로그 47건 가운데 44건을 잡는다(나머지는 0.43·0.49·0.0).
- 재지 않은 것: 설계서 맞춤(step37)의 새 지시, sm-workflow 전체 실행.

## 2026-12-21: 시나리오 쓰기의 맴돎 — 앞 라운드의 생각이 남지 않는다 (scenario-write 1.6.0, Skill source-investigation)

`keep-reasoning: false`라 앞 라운드의 추론은 다음 라운드에 없다. 모델은 그것을 몰라서 Tool 결과를 받을 때마다 약 2만 토큰을 들여 표를 처음부터 다시 짰고, 그러다 맴돌았다.
추론을 남기는 설정은 출력이 1.5배로 늘어 쓰지 않으므로(2026-12-20), Tool을 부를 때마다 답 글에 '정한 것:' 메모를 남기게 했다.

맴돈 요청 4개를 설정마다 3번씩 다시 보낸 결과(맴돈 수):

| 그대로 | 온도 1.0 | 반복 억제 | 추론 예산 8000 | 추론 끔 |
|---|---|---|---|---|
| 3/12 | 0/12 | 1/11 | 2/12 | 0/12 |

- 온도만 올려 두는 것으로는 모자랐다(한 건 4~5분 이상). 추론을 처음부터 끄면 30초지만 데이터를 확인하지 않고 적고, 한 건은 빈 답이었다.
- 메모를 남기게 하자 끝난 5건이 2~4분 남짓이었다. 그러나 이 5건은 다른 설계서로 잰 값이다. 세 번째 전체 실행(2baef675)의 설계서로는 793초, 27만 토큰이 나와 메모만으로는 모자랐다.
- `softMaxTokens`를 16000으로 낮춘 것은 역효과였다. 길게 생각하던 정상 라운드가 잘려 처음부터 다시 생각했다. 24000으로 되돌렸다.
- 엔진이 생각을 잇게 했다. 생각하던 중 잘리면 끝부분 4000자를 붙여 이어 부르고(`RunawayRetryAdvisor`), 답 글 없이 Tool만 부른 라운드의 긴 생각은 끝부분 1500자를 남긴다(`ReasoningStripAdvisor`, `carry-reasoning-chars`).
  같은 입력으로 다시 잰 값은 293·447·452초(10~14줄)이고, 새 설계로 이어 돌린 전체 실행에서는 324초(12줄)였다.
- 설계서 형식 검사기(`StaticCheckTool.cellsOf`)가 `<br>`로 이은 코드 조각에서 여는 백틱이 하나 빠지면 그 뒤 칸을 모두 틀렸다고 셌다. 문서 수정 Agent가 멀쩡한 표의 칸을 7분 넘게 셌다. 처음에는 조각마다 짝을 맞추게만 고쳤는데, 이번에는 코드 안의 `` \` ``를 잘못 읽어 다른 표를 틀렸다고 했다(465초). 이제 읽는 방법 네 가지 중 하나라도 칸이 맞으면 통과시킨다(`fitsCells`).
- "조사가 끝났습니다"라고 적고도 파일을 하나씩 더 읽는 일은 남아 있다.
- 새 추론 끔(같은 호출에서 두 번째 맴돎)은 단위 테스트만 했다.
- 재지 못한 것: sm-workflow 전체 실행(LLM 크레딧 부족, 402).

## 2026-12-21: 동작 검증 14분의 내역과 Tool 결과 줄이기의 캐시 깨짐

세 번째 전체 실행(2baef675)의 동작 검증(`sm-verifier-agent`, 873초, LLM 80라운드, 입력 743만 토큰, Tool 104번)을 로그로 나눈 결과:

| 구간 | 시간 |
|---|---|
| 처음 조사(DB·소스, 맴돈 라운드 93초 포함) | 약 4분 |
| 로그아웃 상태 접근 시험 | 약 1분 20초 |
| 규칙 예시 하나의 재료: 묶음이 될 수 있는 행 15건을 화면에서 하나씩 상태 변경(열기·클릭 30라운드) | 약 5분 30초 |
| 묶음 만들기·일괄 처리 실행과 DB 확인 | 약 2분 |
| `recordItem` 기록 | 약 1분 |

- 그 예시(모든 행이 특정 상태인 묶음을 일괄 처리)는 시나리오 쓰기가 "여러 건을 미리 바꿔야 함"으로 줄을 쓰지 않아 검증이 혼자 준비했다. 묶음이 될 수 있는 행 15건을 모두 바꾼 뒤 묶음을 만들어 보니 실제로 든 행은 1건이었다. 조작이 실제로 집을 대상을 먼저 확인했으면 1건이면 됐다. 재료 만드는 방법은 어느 Skill에도 없어 `test-environment`에 "조작이 실제로 집는 대상만 바꾼다"는 절을 더해 시험했다(커밋하지 않음, 아래 결과).
- Tool 결과 줄이기(`ToolResultCompactionAdvisor`)는 라운드마다 전체 대화로 새로 계산해서, 합이 20만 자를 넘은 뒤로는 라운드마다 줄이는 위치가 한 칸씩 앞으로 옮겨 갔다. 위치가 그대로인 라운드는 출력 수백 토큰에 2~3초, 옮겨 간 라운드는 12~15초였다(입력 12만 토큰, 라운드 50~79). LLM 서버의 앞부분 캐시가 깨진 것으로 본다.
  → 줄인 자리를 호출이 끝날 때까지 기억해 똑같이 줄이고, 한도를 넘으면 한도의 60%까지 한 번에 줄인다(`TARGET_RATIO`). 이 실행에 대입하면 위치가 옮겨 가는 라운드가 약 12번에서 2번이 된다(어림값, 실제로 재지 않음). 시험 `ToolResultCompactorTest`.
- 같은 입력으로 테스트 서버 기동부터 3번(엔진 수정 + 위 Skill 절, 회차마다 작업 폴더를 원복):

  | | 동작 검증 시간 | 확인 못 함 | 여러 건이 필요한 예외 사례 |
  |---|---|---|---|
  | 1회 | 606초(시작 때 Tool 없이 답만 네 번 쓰다 다시 부름, 약 3분) | 2 | 묶음이 커서 못 한다며 포기 |
  | 2회 | 193초 | 7 | "새 묶음을 만들 수 없다"(사실과 다름)며 묶음이 필요한 기준을 모두 포기 |
  | 3회 | 341초 | 2 | 새 묶음을 만들고 든 행만 바꿔 예외 사례 모두 PASS |

  클릭 라운드는 대화가 10만 토큰을 넘어도 2~4초였다(캐시 유지). 시간 차이는 대부분 재료를 만들지 포기할지에서 나오고, 그 판단이 회차마다 다르다(규칙대로 한 것 1/3). 사용자 결정(12-21): Skill 절은 커밋하지 않고, 확인에 필요한 사례를 테스트 서버 연결에서 직접 만드는 방향으로 설계한다.

## 2026-12-21: 빈 답 라운드를 맴돎처럼 다루기 (설계, 거시 계획의 셋째)

### 본 것
한 실행(2baef675)에서 Tool을 오래 쓰는 Agent 하나가 하루에 '생각만 하고 빈 답' 라운드를 14번 냈다(LLM 로그 폴더의 `*-SILENT.log`).
- 모두 추론 글이 길고(1.7만~7.5만 자, 출력 5천~2.4만 토큰) 추론 안에 Tool 호출 모양은 0곳이다. Tool 호출을 생각 칸에 적은 것이 아니라 계획·판정 고민을 끝없이 하다 끝난 것이다.
- 절반은 호출 초반(입력 3만 토큰 안팎)에 나왔다. 확인 순서를 처음부터 다 짜거나, 기대 결과가 애매한 기준(요구 원문과 설계가 다른 것)을 놓고 "But wait, let me re-read"를 되풀이했다.
- 지금 빈 답 재시도(`RunawayRetryAdvisor.adviseCall`)는 안내와 생각 끝부분만 붙여 **같은 온도·같은 추론 세기**로 다시 부른다. 그래서 같은 고민으로 다시 빈 답이 나오고, 세 번이 차면 AgentExecutor가 호출을 처음부터 다시 시작했다(3단계 3회차 약 6분).
- 맴돎(출력 한도)에는 이미 온도 1.0·추론 낮춤·두 번째는 추론 끔을 쓰고, 다시 보낸 실험에서 맴돎이 0/12였다(위 "시나리오 쓰기의 맴돎" 표).

### 바꿀 것 (엔진, 범용. Agent·Workflow는 바꾸지 않음)
1. 빈 답 재시도에도 맴돎과 같은 조건 바꾸기를 쓴다. 첫 재시도는 온도 1.0과 추론 세기 한 단계 낮춤(`withLoopBreak(…, true)`)으로, 같은 호출의 두 번째부터는 추론을 끈다(`withEffort(…, REASONING_NONE)`). 온도 1.0은 그 Agent 호출의 남은 라운드에도 쓴다(맴돎과 같은 `looped` 표시를 공유).
   추론을 끄고 다시 부를 때 붙는 안내에는 이미 "생각의 끝부분"이 붙으므로 결론은 남는다.
2. 빈 답 재시도는 지금처럼 Tool 고리 안 같은 대화에서 한다. 세 번 한도는 그대로.
3. 버린 빈 답·맴돈 라운드의 **요청**을 같은 폴더에 `-SILENT-request.json` / `-RUNAWAY-request.json`으로 남긴다(메시지와 옵션. 비밀값이 들어갈 칸은 없지만 Authorization 같은 머리말은 남기지 않는다). 다음부터 이런 라운드를 실제 실행 없이 다시 보내 비교할 수 있게(측정 비용을 줄이려고).
4. Javadoc의 "생각만 하고 빈 답으로 끝난 라운드" 단락과 이 문서를 고친다.

### 재는 법 (비용 절감)
- 단위 시험: 빈 답 첫 재시도의 요청 옵션이 온도 1.0·낮춘 세기인지, 두 번째가 추론 끔인지, 다음 라운드 온도가 1.0인지, 요청 파일이 남는지.
- 실제 측정은 따로 하지 않고, 다음에 꼭 해야 하는 전체 실행(판정 확인 장치를 실제 흐름에서 보는 1회)에 묶어 빈 답 횟수·재시도 결과·잃은 시간을 함께 본다.

### 구현 (2026-12-21)
- `RunawayRetryAdvisor.silentRetryRequest`: 빈 답 첫 재시도는 안내 + `withLoopBreak(…, true)`(온도 1.0, 세기 한 단계 낮춤)이고 `looped`를 켠다. 같은 호출의 두 번째 이후 재시도, 또는 앞에서 이미 맴돈 적이 있으면(`looped`) 첫 재시도부터 `withEffort(…, REASONING_NONE)`. 남은 라운드는 `callRound`가 온도 1.0으로 부른다. 맴돎 쪽 로직은 그대로.
- 버린 라운드의 요청: `RunawayRetryAdvisor.requestJson`(메시지 역할·글·Tool 호출/결과, 모델·온도·세기·maxTokens, 8MB 초과·직렬화 실패는 null)을 `LlmLoggerAdvisor.writeExtraJson`으로 `-SILENT-request.json` / `-RUNAWAY-request.json`에 쓴다. 파일 이름은 `kind`로 정해지고 확장자만 달라 `write`에 확장자 인자를 더했다(기존 `.log` 동작 그대로). 기록 실패는 삼킨다.
- 시험: `RunawayRetryAdvisorTest`에 세 건(첫·두 번째 재시도 옵션과 다음 라운드 온도, 맴돈 뒤 첫 재시도 추론 끔, 요청 JSON 내용·쓰기 예외 없음). 실제 파일 쓰기는 Spring 없이 확인할 수 없어 예외 없이 지나가는 것까지만 본다.

## 2026-12-22: 도우미 검토가 4~5분 걸림 — 출력 상한만 줄이고 추론 강도는 그대로

**측정.** Windows 엔진 `execution.log`에서 현업요청 검토 화면의 도우미 점검 두 건을 봤다. 한 건은 4분 40초였고 LLM을 7번 불렀다. 둘째 라운드가 같은 생각을 되풀이하다 `softMaxTokens` 4만에 걸려 145초 뒤 버려졌다. 다른 한 건에는 생각만 하고 빈 답으로 끝난 라운드가 있었다. 버려진 라운드의 요청(`llm/20261222/…-RUNAWAY-request.json`)을 그대로 OpenRouter에 다시 보냈다.

| 추론 강도 | 횟수 | 걸린 시간 | 끝난 모양 |
|---|---|---|---|
| medium | 2 | 25초, 49초 | Tool 호출 1번, 빈 답 1번 |
| low | 4 | 66~90초 (생각 9천~1만 4천 토큰) | Tool 호출 2번, 빈 답 2번 |
| none | 2 | 5초, 126초 | Tool 호출 1번, 답 글이 상한까지 되풀이 1번 |

**결정.** 이 모델에서는 `low`가 더 빠르지 않다. 그래서 `sm-design-assist-agent` 1.9.0은 추론 강도를 medium으로 두고 `softMaxTokens`만 40000에서 22000으로 줄였다. 22000은 정상 라운드 최대 20521보다 조금 크다. 되풀이하는 라운드는 145초가 아니라 80초 안쪽에서 끊긴다.

**남은 것.** 생각만 하고 빈 답으로 끝나는 라운드가 다시 보낸 6번 가운데 3번이었다. 앞 라운드의 생각 끝부분을 다음 라운드에 붙여 보내는 것(`carry-reasoning-chars`)과 관계가 있는지 따로 봐야 한다. 화면 쪽에서는 도우미 점검을 '선택'으로 보이게 바꿨다. 사람이 매번 점검을 거치지 않게 하려는 것이다(`ai-engine-sm-screen-clarity-plan.md`).

## 2026-12-22: 생각 끝부분 남기기(`carry-reasoning-chars`)와 빈 답 — 도우미에서는 끔

**의심.** 위 측정에서 빈 답이 6번 중 3번이었다. 12-21에 넣은 '앞 라운드 생각의 끝부분 남기기'가 원인인지 봤다.

**기록.** Windows의 실제 빈 답(`-SILENT.log`) 10건 가운데 6건은 이 설정이 생기기 전(12-16~19)에 났다. 10건 중 7건이 `sm-design-assist-agent`였다. 빈 답 응답은 생각하던 문장 한가운데에서 끝나 있다. 그래서 이 설정이 빈 답의 근본 원인은 아니다.

**다시 보낸 결과** (추론 medium, 상한 22000).

| 표본 | 끝부분 남김 | 끝부분 뺌 |
|---|---|---|
| 맴돌다 버려진 라운드(남긴 끝부분이 "더 따져 봐야겠다"로 끝남) | 10번 중 빈 답 5번, 평균 62초 | 10번 모두 Tool 호출, 평균 38초 |
| 빈 답이었던 라운드(남긴 끝부분이 "다시 확인해야겠다"로 끝남) | 4번 모두 정상, 20~29초 | 4번 모두 정상, 15~75초 |

**해석.** 남긴 끝부분이 결론을 내기 전의 망설임이면, 모델은 그 고민을 다시 하다 생각 도중에 끝난다. 끝부분이 다음 할 일(확인)로 끝나면 차이가 없다. 이 설정은 긴 표를 짜는 Agent가 라운드마다 계획을 처음부터 다시 세우는 것을 막으려고 넣었으므로(12-21) 전체를 끄지 않는다.

**결정.** Agent 정의에서 덮어쓸 수 있게 했다(`execution.carryReasoningChars`, 0은 끔). `sm-design-assist-agent` 1.10.0에서 0으로 둔다. 도우미는 라운드가 짧은 조사 고리라 계획을 다시 세우는 손해가 작다.

**남은 것.** 끝부분을 남기는 다른 Agent에서도 망설임으로 끝난 끝부분이 빈 답을 부르는지는 재지 않았다. 빈 답 자체(생각 도중에 끝남)는 모델의 버릇이다. 엔진이 생각 끝부분과 안내를 붙여 최대 3번까지 다시 부르는 지금 방식을 유지한다.


## 2026-12-23 순서표 조작 기록 재사용 측정 (속도 계획 작업 4, 채택 안 함)

REQ-20261222-001의 순서표 24줄, WSL 8181 사본, qwen3.8-27b, 임시 Workflow `temp/speed4`(줄 실행과 기록 저장만). 각 1회.

| | 변경 전 (e43c12cb) | 새 정의 첫 회차 (7b50992b) |
|---|---|---|
| 걸린 시간 | 9분 19초 | 16분 56초 |
| LLM 왕복 | 251 | 144 |
| 입력 토큰 | 656만 | 379만 |
| 출력 토큰(그중 생각) | 12.0만(9.4만) | 17.1만(14.2만) |
| 버린 라운드 시간 | 29초 | 200초 |

- 왕복과 입력은 40%가량 줄었지만 시간은 늘었다. 시간은 왕복 수보다 출력 토큰에 비례했다.
- 늘어난 시간의 절반가량(약 300초)은 9~12번째 줄이다. 순서표의 전제가 시험 데이터와 맞지 않는 줄들이라 생각이 길어졌고, 두 번 상한에 걸려 버려졌다. 나머지 줄도 370초에서 528초로 늘었다.
- Tool 시간(전체에서 LLM 시간을 뺀 값)도 92초에서 176초로 늘었다. 묶음 실행의 대기(요청이 끝나길 기다림, 요소 5초 대기)가 후보다. 확인하지 않았다.
- 판정 차이: 9번째 줄(불일치 → 일치, 같은 화면 값을 두고 해석이 갈림), 10번째 줄(해 봄·불일치 → 못 함). 나머지 22줄은 같다.
- 채택 조건(줄마다 done·matched가 기준과 같을 것) 미달로 정의(줄 실행 Agent 1.6.0, browser-testing Skill, sm-workflow 4.20.0)를 되돌렸다. 엔진·Tool 코드는 남겼다. 기록 재사용(둘째 회차)과 결함 검출 측정은 하지 않았다.

## 2026-12-23 동작 검증의 겹침, 검색 지연 분석 (속도 계획 작업 7·9, AI 비용 없음)

**행동별 검증(step35)의 Tool 호출**, 1613b608(Windows, `execution.log`)의 225건. 일회용 스크립트 `temp/speed7/`.
- 91건은 `replayChecks`가 안에서 부른 코드 실행이다. 남는 것 가운데 화면 조작 약 70(그중 스냅숏 35), DB 조회 24, `dbWrite` 15, `replayChecks` 13, 파일 읽기 12.
- 순서표와의 겹침: 글자까지 같은 SQL 3/24, 순서표가 이미 본 테이블만 읽은 SQL 21/24. 화면 조작은 ref 입력이라 정확히 못 견준다(요소 이름이 같은 것 14건).
- 검증 호출끼리 같은 SQL 반복 7건.
- 시간은 겹침보다 출력에 있다: step35 누적 1613b608 325라운드·출력 54만 토큰·44분, ee4c1a6e 355라운드·38만 토큰·31분. 구조를 바꿀 만한 겹침은 보이지 않았다. `browserRunSteps`를 검증 Agent에 주는 것은 권하지 않는다(줄 실행 측정에서 시간이 늘었다).

**`knowledgeSearch` 지연**: 12-20~22의 140회 중앙값 0.4초, 10초 넘음 13회, 최대 57초. 12-23의 15회에서 느린 것(12.8, 9.9, 5.6초)은 모두 한동안 쉰 뒤 첫 호출이었다. 임베딩 모델이 메모리에서 내려간 것으로 보이며 dstone-knowledge 로그로는 확인하지 않았다. 실행당 수십 초 수준.

**사람 대기**: 작업 1 측정(1613b608)에서 경과 22.4시간 가운데 20.0시간.

## 2026-12-24: 맴도는 Agent의 기본 온도 0.2 → 0.6 (scenario-write 1.7.0, architect 3.6.0)

외부 보고(Qwen3.8-27B 토론: thinking 상한 + temperature 0.6, top_p 0.95)를 지금 장치와 맞춰 봤다. thinking 상한은 `softMaxTokens`와 12-21 측정(추론 예산 8000은 효과 없음, 16000 상한은 역효과)으로 이미 다뤘고, 같은 Tool 반복은 `RepeatCallGuardCallback`·`RedundantToolCallAdvisor`가 막는다. 시험하지 않은 것은 기본 온도뿐이었다(맴도는 Agent는 모두 0.2였다). top_p는 11-22에 top_k와 함께 바꿨다가 설계서 코드가 빠졌던 적이 있어 넣지 않았다.

12-17 이후 버린 라운드 기록은 시나리오 쓰기가 가장 많고(WSL 120건, Windows 13건), 그다음이 설계(WSL 26건, Windows 3건)다. 온도 0.2로 맴돌았던 요청(`*-RUNAWAY-request.json`)을 온도만 바꿔 OpenRouter에 3번씩 다시 보냈다. 한 라운드만 보냈고, 엔진 기록에 Tool 정의가 없어 12-20 중계기로 잡은 요청에서 가져와 붙였다(설계 전용 Tool 7개는 설명을 줄여 직접 썼다).

| | 0.2 | 0.6 |
|---|---|---|
| 시나리오 쓰기(요청 4개 × 3): 한도에 걸림 + 빈 답 | 4 + 2 = 6/12 | 3 + 0 = 3/12 |
| 시나리오 쓰기 시간 합 | 371초 | 298초 |
| 설계(요청 2개 × 3): 한도에 걸림 | 1/6 | 0/6 |
| 설계 시간 합 | 179초 | 167초 |
| 설계서 writeFile 인자 크기(같은 요청) | 18·28 KB | 27~29 KB |

- 표본이 작고 한 라운드만 본 결과다. provider(Wafer, ModelRun, Modal)는 OpenRouter가 골랐다. Wafer에서는 `max_tokens`보다 적은 출력(1.3만~1.5만)에서도 `length`로 끝난 적이 있다.
- 0.6에서도 시나리오 쓰기의 맴돎은 남는다. 낮추는 효과일 뿐 고치는 것은 아니다.
- 재지 않은 것: 다른 Agent, 전체 실행에서 바뀐 시간과 산출물 품질.

**같은 날, 나머지 맴도는 Agent(66건).** 처음 셀 때 로그 파일 이름으로 세어 Workflow 밖에서 불리는 도우미가 빠졌다. 로그 안의 `agent=`로 다시 세면(12-10 이후, Windows 실사용) 영향도 판정 24, 따라가 보기 18, 문서 수정 14, 동작 검증 13, 시나리오 쓰기 13, 도우미 11, 설계 4다. 같은 방법으로 온도 0.2로 버려졌던 요청을 3번씩 보냈다.

| Agent (요청 수) | 0.2: 한도에 걸림 / 빈 답 | 0.6: 한도에 걸림 / 빈 답 | 시간 합 0.2 → 0.6 |
|---|---|---|---|
| 도우미 `sm-design-assist-agent` (3) | 0 / 1 (9건 중) | 0 / 0 | 355 → 329초 |
| 영향도 판정 `sm-impact-judge-agent` (4) | 0 / 0 (12건 중) | 0 / 0 | 168 → 168초 |
| 따라가 보기 `sm-scenario-walk-agent` (3) | 0 / 0 (9건 중) | 0 / 0 | 46 → 44초 |
| 문서 수정 `document-revise-agent` (빈 답 요청 1) | 0 / 3 (3건 중) | 0 / 2 | 234 → 235초 |

- 앞의 셋은 온도 0.2에서도 맴돎이 다시 나지 않아 온도의 효과를 가릴 수 없다. 이 Agent들의 맴돎은 같은 요청에서도 드물게 나는 것으로 본다. 정의는 바꾸지 않았다.
- 문서 수정의 빈 답은 온도와 상관없이 되풀이된다. 9천~2만 토큰을 생각하다 문장 중간에서 `stop`으로 끝났다(상한 3만 안, provider Tenstorrent). 온도로 풀 문제가 아니다. 엔진의 빈 답 재시도(`RunawayRetryAdvisor.silentRetryRequest`)가 맡는 부류다.

## 2026-12-28: 도우미 질문 한 번에 3분 30초 — 받은 문서를 줄 번호 때문에 다시 읽음 (design-assist 1.18.0)

**측정.** Windows 엔진 `execution.log` 09:07~09:10, REQ-20261228-001 설계 승인 화면의 도우미 질문 한 건. LLM 10회(회차당 13~28초, 평균 약 21초, 출력은 거의 생각 2,500~5,200토큰, 입력은 대부분 캐시), `readFileLines` 9회(그중 2회는 `RereadGuardCallback`이 막음), 답은 마지막 회차 한 번. 읽은 파일은 모두 입력 `documents[].content`에 생략 없이 이미 들어 있던 문서(`03-1.design.json`, `03-4.testscenario.json` 등, 모두 약 4만 자)였다.

**원인.** `content`에 줄 번호가 없는데, 정의는 근거(`evidence.where`)를 "문서:줄"로, 사람에게는 줄 번호로 말하게 한다. 도우미는 줄 번호를 알아내려고 내용을 이미 아는 파일을 조금씩 다시 읽었다. 시간을 정하는 것은 회차 수다.

**고친 것.** `SmAssistService.numberLines()`가 `content`의 줄마다 `readFileLines`와 같은 모양(`12: 내용`)으로 번호를 붙인다. 정의의 `content` 설명에 "번호가 붙어 있다, 생략 표시가 없는 문서는 다시 읽지 않는다"를 적었다. 입력이 5~8% 늘지만 캐시로 읽힌다.

**결과(Windows 8081, 09:23, 같은 화면·같은 질문 한 번).** LLM 3회, `readFileLines` 2회(시나리오 원본의 86~106줄, 1~15줄), 36초(전에는 10회, 9회, 211초). 근거는 `03-4.testscenario.json:87-97`처럼 받은 번호를 그대로 썼다. 남은 두 번의 읽기는 이미 받은 문서를 한 번 더 맞춰 본 것이다. 회차당 11~14초로 짧아 더 줄이지 않았다. 처음 고친 정의에서는 설명 글 속 `"12: "`가 YAML 키로 읽혀 부팅이 실패했다. 정의 설명에는 `: `를 쓰지 않는다.

## 2026-12-29: 맴도는 답을 끝나기 전에 끊기 (`loop-cut`)

**계기.** `sm-data-scope-agent`의 한 라운드가 249초, 6만 토큰을 쓰고 버려졌다. `dbProfileColumns`가 같은 글자 500개로 된 값을 앞 200자까지 그대로 돌려줬고, 모델이 그 글자를 따라 쓰다 멈추지 못했다(추론 글의 끝 12,000자가 모두 그 글자). 문장 단위로 견주던 `isRepetitive`는 이런 되풀이를 놓쳤다.

**고친 것.**
- `common.llm.ChatStreamInterceptor`(OkHttp): 요청의 `stream`을 켜고, 조각을 `ChatStreamMerger`가 모아 한꺼번에 받은 답과 같은 JSON으로 돌려준다. 되풀이가 보이면 연결을 끊고 `finish_reason: length` + `loop_cut: true`로 돌려주므로 `RunawayRetryAdvisor`가 전과 같이 다시 부른다. Spring AI의 `stream()`은 조각을 합치는 방식이 `call()`과 달라 쓰지 않았다.
- `common.llm.RepeatedText`: 끝 4,000자의 압축률이 0.15보다 작고 맨 끝 80자가 앞에 똑같이 나온 적이 있으면 되풀이. 뒤 조건은 번호만 바꿔 나열하는 글을 빼려는 것이다.
- `DbQueryTool`: 같은 조각이 길게 이어진 값은 조각과 횟수로 줄여 보여 준다. `sm-data-scope-agent` 1.3.1에 `softMaxTokens: 12000`.

**감지 방법의 근거(12-18~29 기록).** 정상으로 분류된 긴 생각 787건 가운데 걸린 4건은 열어 보니 모두 실제로 맴돈 것이었다(잘못 끊는 것 0/783). 출력 한도까지 간 1,246건 가운데 927건(74%), 빈 답으로 끝난 195건 가운데 86건(44%)을 잡는다. 표현을 바꿔 가며 맴도는 것과 되풀이 없이 끝난 빈 답은 줄지 않는다. 한도 기록은 추론 글의 끝 12,000자만 남아 있어 그 부분으로 쟀다.

**실제 LLM(그 요청을 다시 보냄).** Tool 결과를 그대로 두면 5/5 맴돌았고 모두 17~31초에 끊겼다. 끊은 뒤 다시 부르기까지 더해 25초, 34초에 답이 나왔다(2회). Tool 결과의 되풀이를 줄이면 3/3 맴돌지 않았다.
