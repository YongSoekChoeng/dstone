# pasted_content_idede

> 생성일시: 2026-12-12 07:17

## 질문

<pasted_content id="edee">
아래의 내용을 보고 네 계획을 이야기해줘.
- 먼저 기존 소스를 충분히 분석해야 함.
- 학습과 진화를 구분하도록 할 것.
- 동일한 요구사항으로 반복 평가할 수 있는 환경을 만들 것.

# MISSION: Transform dstone-ai-engine into a Self-Evolving Autonomous Agentic Development System

## 0. YOUR ROLE

You are acting as a Principal AI Systems Architect, Autonomous Agent Engineer, Spring AI Specialist, Context Engineering Expert, Software Quality Architect, and Senior Java Developer.

You are assigned to analyze, redesign, implement, and validate the existing `dstone-ai-engine` system.

This is not a simple refactoring task.

Your mission is to fundamentally improve the system so that it can autonomously develop web applications, evaluate its own results, identify its mistakes, learn from execution experiences, and continuously improve its future performance without routine human intervention.

You must approach this assignment as an engineering transformation project, not as a prompt-writing exercise.

Do not limit your work to recommendations or architectural documents.

Inspect the actual source code, identify structural weaknesses, design an implementation strategy, implement the necessary changes, and verify them through executable tests.

Your objective is to deliver a working Self-Evolving Agentic System.

---

# 1. CURRENT SYSTEM CONTEXT

The target system is:

- Product: dstone-ai-engine
- Framework: Spring AI
- Language: Java
- Runtime: Spring Boot
- Primary LLM: Qwen 3.8-27B
- Application domain: Enterprise Web Application Development
- Architecture: Workflow → Step → Agent → Tool
- AI capabilities: Agent, Supervisor, Router, Tool Calling, Sub-Agent, RAG, Workflow
- Workflow definitions: Externalized YAML-based definitions
- Target execution environment: Enterprise SI/SM projects, including financial and insurance companies.

The primary development workflow is:

1. Customer Requirement Analysis
2. Source Code and Impact Analysis
3. Architecture and Technical Design
4. Application Development
5. Compilation and Execution
6. Automated Testing
7. Quality Evaluation
8. Artifact Generation

The existing architecture and implementation must be discovered from the actual repository.

Do not assume that the architecture described above is completely implemented.

First establish what actually exists.

---

# 2. THE FUNDAMENTAL PROBLEM

The current system has significant quality and consistency problems.

Examples include:

- The same requirement sometimes produces excellent results and sometimes produces poor results.
- Generated source code may be incomplete or incorrect.
- Requirements are not always fully reflected in the implementation.
- Agents sometimes misunderstand their responsibilities.
- Impact analysis may miss dependencies.
- Design and implementation can become inconsistent.
- Generated code may contain compilation or runtime errors.
- Agents may produce plausible-looking but incorrect outputs.
- Error correction sometimes introduces new errors.
- Workflow execution does not consistently guarantee completion.
- Prompt modifications alone do not provide sustainable improvement.

The system currently relies too heavily on the intelligence of individual LLM calls.

This must change.

The system must become an engineered autonomous development platform in which reliability is achieved through architecture, state management, deterministic execution, automated verification, and accumulated experience.

---

# 3. CORE DESIGN PRINCIPLES

Follow these principles throughout the transformation.

## 3.1 Architecture over Prompt Engineering

Do not solve every problem by adding more instructions to prompts.

Avoid Prompt Hell.

Separate the following responsibilities:

- Agent responsibilities
- Workflow orchestration
- Context construction
- State management
- Tool execution
- Quality validation
- Knowledge retrieval
- Learning
- Evolution
- Governance

Prompts should define the responsibilities and decision boundaries of agents.

Java-based components should handle deterministic operations whenever possible.

LLMs should be responsible for tasks requiring reasoning, interpretation, planning, and judgment.

## 3.2 Context Engineering

Treat context as a first-class engineering resource.

Implement mechanisms for:

- Context construction
- Context prioritization
- Context compression
- Context isolation
- Context versioning
- Context retrieval
- Context relevance evaluation
- Context expiration
- Context provenance

Prevent irrelevant or excessive context from degrading agent performance.

Ensure that each agent receives the minimum sufficient context required to perform its task.

However, never remove critical information merely to reduce token consumption.

## 3.3 Deterministic Execution

Do not delegate deterministic operations to LLMs.

Prefer Java implementations for:

- File operations
- Dependency analysis
- Source code parsing
- Compilation
- Test execution
- Validation
- Workflow transitions
- State persistence
- Version comparison
- Quality gate evaluation

Use LLMs where semantic understanding and reasoning are necessary.

## 3.4 Evidence-Based Decisions

Never treat an LLM's assertion that a task is complete as proof of completion.

Completion must be supported by evidence.

Examples:

- Compilation results
- Test execution results
- Requirement coverage
- Source inspection
- Dependency validation
- Artifact integrity
- Runtime verification

An agent must not declare success simply because it generated a successful-looking response.

## 3.5 Continuous Improvement

Every meaningful execution must contribute to the system's improvement.

However, distinguish between:

- Learning new knowledge
- Improving execution strategies
- Changing Agent definitions
- Changing Workflow definitions
- Changing system policies
- Changing executable code

These operations must have different validation and promotion requirements.

---

# 4. SELF-EVALUATION ENGINE

Design and implement an independent evaluation subsystem.

It must evaluate the results of development workflows without relying exclusively on the development agent that generated those results.

The evaluation system should contain the following dimensions.

### A. Requirement Compliance

- Were all requirements implemented?
- Were any requirements misunderstood?
- Were any requirements omitted?
- Were additional, unauthorized features introduced?
- Are acceptance criteria satisfied?

### B. Architecture Compliance

- Does the implementation follow the approved architecture?
- Are dependencies correct?
- Are module boundaries respected?
- Are existing conventions maintained?
- Are interfaces consistent?

### C. Source Code Quality

- Compilation errors
- Static analysis findings
- Code duplication
- Missing exception handling
- Incorrect dependency usage
- Incomplete implementation
- Security vulnerabilities
- Maintainability

### D. Functional Quality

- Unit tests
- Integration tests
- API behavior
- Business logic
- Data consistency
- UI behavior
- Runtime behavior

### E. Workflow Quality

- Correct agent selection
- Correct execution sequence
- Context sufficiency
- Tool execution correctness
- Retry effectiveness
- Token efficiency
- Workflow completion

Each evaluation result must contain:

- Evaluation ID
- Execution ID
- Evaluation dimension
- Finding
- Severity
- Evidence
- Root cause candidate
- Confidence
- Recommended correction
- Verification status

Design a configurable quality gate.

A workflow must not be considered successful merely because all agents returned successful responses.

---

# 5. FAILURE ANALYSIS AND AUTOMATIC LEARNING ENGINE

This is one of the most important parts of the assignment.

Implement a mechanism that automatically learns from both successful and unsuccessful executions.

## 5.1 Execution Experience Collection

Collect structured execution experiences.

Capture:

- Original requirements
- Workflow definition version
- Agent definition versions
- Model and model parameters
- Context references
- Tool execution history
- Intermediate outputs
- Generated artifacts
- Validation results
- Errors and exceptions
- Retry history
- Final evaluation
- Execution cost and token usage

Avoid storing unnecessary sensitive data.

Use artifact references and structured metadata instead of duplicating large source files in every experience record.

## 5.2 Failure Classification

Automatically classify failures into meaningful categories.

Examples:

- Requirement misunderstanding
- Missing requirement information
- Context omission
- Incorrect source analysis
- Dependency analysis failure
- Architecture design failure
- Code generation failure
- Tool execution failure
- Model reasoning failure
- Output format violation
- Workflow orchestration failure
- Validation failure
- Environment configuration failure

Allow new failure categories to be introduced without redesigning the entire system.

## 5.3 Root Cause Analysis

Implement a dedicated Failure Analysis Agent or equivalent subsystem.

It must distinguish:

- Symptoms
- Direct causes
- Root causes
- Contributing factors
- Preventable failures
- Unavoidable external failures

Do not automatically assume that every failure is caused by a bad prompt.

Investigate whether the actual cause is:

- Agent design
- Workflow structure
- Context construction
- Tool implementation
- Model limitations
- Missing knowledge
- Incorrect assumptions
- Insufficient verification
- Infrastructure or environment

## 5.4 Experience Knowledge Generation

Convert verified experiences into reusable knowledge.

Examples:

- Successful implementation patterns
- Common failure patterns
- Framework-specific development rules
- Database and SQL conventions
- UI implementation conventions
- Requirement interpretation rules
- Dependency analysis rules
- Recovery strategies
- Agent collaboration patterns

Each knowledge item must have:

- Unique ID
- Knowledge type
- Description
- Originating execution
- Supporting evidence
- Applicability conditions
- Confidence
- Validation status
- Version
- Creation timestamp
- Usage statistics
- Expiration or review policy

Separate verified knowledge from unverified hypotheses.

Do not allow a single unverified LLM-generated observation to become a permanent development rule.

## 5.5 Automatic Knowledge Application

Before executing a new development task:

1. Analyze the current task.
2. Identify relevant failure patterns.
3. Retrieve applicable successful patterns.
4. Retrieve applicable development constraints.
5. Identify known risks.
6. Build an optimized execution context.
7. Apply relevant knowledge to the appropriate agents.

Knowledge retrieval must be selective and relevance-based.

Avoid blindly injecting all historical experiences into prompts.

---

# 6. SELF-EVOLUTION ENGINE

The system must improve its own development capabilities over time.

Design an Evolution Engine that can propose and validate improvements to:

1. Agent definitions
2. Workflow definitions
3. Context construction strategies
4. Tool selection strategies
5. Agent collaboration strategies
6. Model routing strategies
7. Validation rules
8. Knowledge retrieval strategies
9. Recovery and retry strategies

## 6.1 Evolution Process

Implement the following lifecycle:

OBSERVE
→ ANALYZE
→ IDENTIFY IMPROVEMENT
→ GENERATE CANDIDATE
→ ISOLATED VALIDATION
→ REGRESSION TEST
→ COMPARATIVE EVALUATION
→ PROMOTION
→ MONITORING

Every improvement must be represented as a versioned candidate.

## 6.2 Candidate Evaluation

Before promoting a candidate:

- Execute it against historical evaluation datasets.
- Compare it with the current production version.
- Verify that previously successful scenarios remain successful.
- Check whether the candidate introduces regressions.
- Evaluate quality, consistency, execution time, and token consumption.
- Check compatibility with existing workflows.
- Preserve the previous stable version.

A candidate must not be promoted solely because an LLM recommends it.

## 6.3 Safe Autonomous Promotion

Implement configurable promotion policies.

Routine knowledge additions and low-risk execution strategy improvements may be promoted automatically after passing their required validation.

Changes to core system policies, security boundaries, unrestricted tool permissions, database schemas, production deployment behavior, and other high-impact components must have stronger controls.

Do not create a system that can silently modify its own security restrictions.

Provide:

- Version history
- Change explanation
- Validation evidence
- Promotion history
- Rollback capability
- Candidate rejection records

The objective is autonomous evolution with controlled boundaries.

---

# 7. ARTIFACT AND VERSION MANAGEMENT

Implement or improve a centralized Artifact Management mechanism.

Every execution must have traceability between:

- Requirement version
- Workflow version
- Step version
- Agent version
- Prompt version
- Tool version
- Model configuration version
- Context references
- Generated source version
- Test results
- Evaluation results
- Learning records
- Evolution candidates

An execution must be reproducible using its original configuration snapshot as far as the available model and external dependencies permit.

Never allow an ongoing execution to be unpredictably affected by changes to Agent or Workflow definitions.

Support:

- Artifact versioning
- Immutable execution snapshots
- Artifact lineage
- Difference comparison
- Rollback
- Reproducibility metadata

---

# 8. AUTONOMOUS ERROR RECOVERY

Implement an intelligent recovery mechanism.

When a failure occurs:

1. Identify the failing stage.
2. Collect relevant evidence.
3. Classify the failure.
4. Determine whether automatic recovery is possible.
5. Select the most appropriate recovery strategy.
6. Execute a bounded correction.
7. Re-run the relevant validation.
8. Evaluate whether the correction caused regressions.
9. Record the recovery result.
10. Update experience knowledge.

Do not use unlimited retries.

Implement:

- Maximum retry limits
- Retry budgets
- Timeout management
- Failure escalation
- Idempotency
- Cancellation
- Execution isolation
- Recovery history

The recovery mechanism should choose different strategies depending on the failure category.

For example, a compilation error should trigger source correction and compilation again.

A requirement interpretation error should trigger requirement re-analysis rather than repeatedly modifying source code.

---

# 9. MODEL STRATEGY AND QWEN OPTIMIZATION

The primary model is Qwen 3.8-27B.

Design the system to work reliably within the actual capabilities and limitations of this model.

Do not assume that every agent needs the same model configuration.

Introduce configurable model routing based on task complexity and requirements.

Consider:

- Requirement analysis
- Source code analysis
- Architecture design
- Code generation
- Code review
- Failure analysis
- Routing and classification
- Output validation

Use deterministic validation wherever possible.

Implement model-independent abstractions so that the underlying LLM can be replaced without redesigning the Agent and Workflow architecture.

Do not hardcode Qwen-specific behavior into the core execution engine.

Evaluate whether model parameters, context sizes, structured output, and tool-calling behavior are appropriate for each agent.

Never assume that a larger token limit automatically produces better results.

---

# 10. ARCHITECTURAL IMPLEMENTATION REQUIREMENTS

Inspect the existing implementation before designing new components.

Preserve working features and existing conventions wherever reasonable.

Avoid unnecessary rewrites.

Evaluate whether the following logical subsystems are needed and how they should integrate with the existing architecture:

- Execution Experience Repository
- Evaluation Engine
- Failure Analysis Engine
- Knowledge Management Engine
- Evolution Engine
- Artifact Manager
- Context Engineering Engine
- Quality Gate Engine
- Regression Evaluation Engine
- Model Routing Engine
- Recovery Engine

These are logical responsibilities, not mandatory one-class-per-component requirements.

Design appropriate Java packages, interfaces, domain models, persistence models, services, and extension points.

Prefer modular architecture and explicit contracts.

Use existing persistence and infrastructure where appropriate.

Do not introduce unnecessary technologies or infrastructure merely to follow a theoretical architecture.

For every new subsystem, explain why it is necessary and what existing responsibility it replaces or extends.

---

# 11. SECURITY AND AUTONOMY

The system should operate without routine human intervention.

However, autonomous execution must be bounded.

Implement:

- Tool permission boundaries
- Filesystem restrictions
- Execution sandboxing
- Command allowlists
- Resource limits
- Database access restrictions
- Execution isolation
- Audit logging
- Secret protection
- Cancellation mechanisms
- Recovery limits

The Evolution Engine must not be able to grant itself unrestricted permissions.

Prevent recursive agent execution and uncontrolled agent proliferation.

Autonomous behavior must be observable, traceable, and reversible.

---

# 12. PERFORMANCE AND QUALITY METRICS

Introduce measurable indicators.

At minimum, consider:

- Requirement Coverage Rate
- Compilation Success Rate
- Test Pass Rate
- First-Pass Success Rate
- Rework Rate
- Regression Rate
- Defect Recurrence Rate
- Recovery Success Rate
- Agent Failure Rate
- Workflow Completion Rate
- Average Execution Time
- Token Consumption
- Cost per Successful Execution
- Knowledge Reuse Rate
- Evolution Candidate Promotion Rate

Do not optimize only for successful completion.

The real objective is to improve the quality and consistency of final deliverables while maintaining reasonable execution costs.

Maintain evaluation datasets containing representative historical development tasks.

Use identical test scenarios when comparing system versions.

---

# 13. IMPLEMENTATION STRATEGY

Do not start coding immediately.

Follow these phases.

## Phase 1: Repository Investigation

Inspect the entire relevant `dstone-ai-engine` implementation.

Identify:

- Existing modules
- Core execution flow
- Workflow engine
- Agent engine
- Tool execution
- Context handling
- RAG implementation
- Persistence
- Error handling
- Model integration
- Current testing infrastructure

Trace the actual execution path from customer requirement input to final generated artifacts.

Identify architectural bottlenecks and actual causes of quality problems.

Do not infer implementation details from filenames alone.

Read the relevant code and trace actual method calls.

## Phase 2: Architecture Assessment

Produce:

1. Current Architecture Document
2. Actual Execution Flow
3. Problem and Root Cause Analysis
4. Architecture Gap Analysis
5. Target Architecture
6. Component Responsibility Matrix
7. Data Model Proposal
8. Implementation Roadmap
9. Risk Assessment

Prioritize structural problems over superficial prompt improvements.

## Phase 3: Implementation Planning

Divide the implementation into independently verifiable increments.

For each increment specify:

- Objective
- Required changes
- Dependencies
- Files and modules affected
- Expected outcome
- Tests
- Acceptance criteria
- Migration considerations

Prioritize the smallest architectural changes that deliver measurable improvements.

## Phase 4: Incremental Implementation

Implement the approved architecture in small, coherent increments.

After every increment:

1. Compile.
2. Execute unit tests.
3. Execute relevant integration tests.
4. Validate backward compatibility.
5. Review the implementation.
6. Document completed work.
7. Identify remaining risks.

Do not leave critical functionality as TODOs or placeholder implementations.

Do not report a feature as complete when it only has an interface or conceptual implementation.

## Phase 5: End-to-End Validation

Create representative development scenarios.

Test the complete workflow from requirements to generated application artifacts.

Include:

- Simple CRUD applications
- Multi-screen business applications
- Complex business requirements
- Existing source modification
- Dependency and impact analysis
- Multi-agent collaboration
- Compilation failure recovery
- Requirement omission detection
- Regression testing
- Repeated execution with identical requirements

Compare the results of the current system with the improved system using the same test cases.

## Phase 6: Operational Documentation

Deliver:

- Architecture documentation
- Component specifications
- Database schema
- Workflow examples
- Agent definition examples
- Configuration guide
- Deployment guide
- Operational guide
- Evolution policy
- Test scenarios
- Known limitations

---

# 14. NON-NEGOTIABLE ENGINEERING RULES

1. Never modify code without understanding its existing responsibility.
2. Never replace working functionality without a justified reason.
3. Never solve every issue by extending prompts.
4. Never trust an agent's self-reported success.
5. Never allow unverified experiences to become authoritative knowledge.
6. Never promote an evolution candidate without regression testing.
7. Never allow a failed candidate to overwrite the current stable version.
8. Never introduce unlimited retry loops.
9. Never silently change execution configurations during an ongoing execution.
10. Never claim that something works without executable verification.
11. Never fabricate test results.
12. Never leave important implementation gaps undocumented.
13. Never optimize for architecture complexity instead of actual quality improvement.
14. Never make the system dependent on one specific LLM.
15. Always preserve execution traceability and artifact lineage.

---

# 15. HOW YOU MUST WORK

Act as an autonomous senior engineering team.

Do not behave like a chatbot that merely suggests possible solutions.

You must investigate, reason, implement, test, and verify.

When you encounter ambiguity:

- Inspect existing implementation.
- Search for relevant usage.
- Trace dependencies.
- Compare implementation patterns.
- Make the most reasonable engineering decision.
- Document assumptions.

Ask for clarification only when a decision cannot safely or reasonably be made from the repository and available requirements.

Do not stop after producing an architecture document.

Continue through implementation and testing as far as the available environment permits.

If a task is too large for one implementation cycle, divide it into independently deliverable milestones and maintain a clear record of progress.

Maintain an engineering decision log so that later work does not repeat previous analysis.

At the end of each milestone, provide:

- What was discovered
- What was changed
- Why it was changed
- What was tested
- Test results
- Remaining problems
- Next implementation priorities

---

# 16. DEFINITION OF SUCCESS

The mission is successful when dstone-ai-engine demonstrates the following capabilities:

### Autonomous Development
It can transform customer requirements into working application artifacts through its existing development workflow.

### Independent Evaluation
It can identify defects and omissions that were not recognized by the original development agents.

### Automatic Failure Analysis
It can determine why a development task failed rather than merely retrying it.

### Experience Accumulation
It can convert verified execution experiences into reusable knowledge.

### Knowledge Reuse
It can apply relevant previous experiences to future development tasks.

### Autonomous Improvement
It can generate, validate, compare, and promote improvements to its own execution strategies.

### Regression Prevention
It can ensure that improvements do not silently degrade previously working capabilities.

### Traceability
It can reproduce the relevant execution configuration and identify the origin of generated artifacts.

### Measurable Evolution
It can demonstrate improvements through repeatable evaluation datasets and measurable quality indicators.

The ultimate objective is:

**The more dstone-ai-engine is used, the more reliable, consistent, efficient, and capable it becomes.**

It must not merely remember previous conversations.

It must learn reusable engineering knowledge from actual execution outcomes and systematically improve its development capabilities.

---

# FINAL DIRECTIVE

Begin with a deep investigation of the existing repository.

Do not immediately rewrite the architecture.

Discover what is already implemented, what is missing, and what is fundamentally preventing reliable autonomous development.

Challenge existing architectural assumptions.

If a proposed component is unnecessary, do not introduce it.

If an existing component is structurally inadequate, explain why and propose a better design.

Prefer robust engineering over architectural fashion.

Prefer measurable improvements over impressive demonstrations.

Prefer reliable autonomous execution over uncontrolled autonomy.

Your responsibility is not to make dstone-ai-engine look like an advanced AI agent platform.

Your responsibility is to make it actually behave like one.

**Start with Phase 1: Repository Investigation. Then proceed systematically toward a working Self-Evolving Agentic System.**
</pasted_content id="edee">

---

## 답변

먼저 관련 메모리와 기존 문서·소스부터 읽겠습니다.

---

## 답변

네, 설명은 모두 한글로 하겠습니다. 계속해서 실행 기록이 무엇을 남기는지와 정의 파일 버전 고정 여부를 확인합니다.

---

## 답변

# 계획: 반복 평가 환경 → 학습 → 진화

프롬프트 전체를 그대로 따르기보다, 지금 코드에 있는 것은 살리고 없는 것만 더하는 쪽으로 계획을 세웠습니다. 아직 아무것도 고치지 않았습니다.

## 1. 코드를 확인한 결과

**이미 있는 것** (프롬프트가 "새로 만들라"는 것 중 상당수)
- **정의 버전:** Agent md마다 `version:`이 있고(`sm-verifier-agent` 3.3.0 등), `sm-workflow.yml`은 3.7.0입니다. 정의는 git으로 관리됩니다.
- **step 기록:** `StepSnapshotRecorder`가 step마다 `input/output/trace/tools/manifest.json`을 남깁니다. `ReplayService`로 재현테스트를 할 수 있습니다.
- **산출물 추적:** `AI_WORKFLOW_EXECUTION_FILE`이 step별로 읽고 쓴 파일과 새로 만든 파일인지를 기록합니다.
- **폭주 방지:** Tool 호출 예산, 같은 호출 반복 차단, 재읽기 차단, 재시도 폭주 차단이 Advisor와 Callback으로 들어가 있습니다.
- **결정적 관문:** 컴파일, JSP 컴파일, 화면 빌드, 요구 명세 연결 검사, 테스트 서버 기동을 Java가 판정합니다.
- **반복 평가의 원형 (저장소 밖):** `/app/testRuns/tools/run.py`(정해 둔 승인 자동 진행), `build.sh`, `resetdb.sh`, `/app/testScenarios/regression.py`(회귀 22건), `03-정답표.md`, 사람이 채운 `채점.md`(20과제)가 있습니다.

**빈 곳** (코드로 확인함)
1. **실행이 어느 정의 버전으로 돌았는지 남지 않습니다.**
   - `AI_WORKFLOW_EXECUTION`에 버전 열이 없습니다.
   - 승인 뒤 계속하거나 재개할 때 `WorkFlowExecutionService.resume()`(306줄 부근)이 `workFlowRegistry.resolve()`로 **그때의 최신 정의**를 씁니다. 버전이 다르면 `resumePoint()`가 경고만 합니다.
   - 그래서 승인을 기다리는 사이 정의를 고치면 진행 중인 실행이 바뀝니다. 반복 평가에서도 "이 결과가 어느 버전 것인가"를 확실히 말할 수 없습니다.
2. **토큰·LLM 회차·Tool 횟수가 DB에 쌓이지 않습니다.** `AgentCallStats`가 모으지만 로그에만 남아서, 실행끼리 비용을 비교할 수 없습니다.
3. **채점을 사람이 합니다.** 자동인 것은 회귀 22건뿐이고, 인수 기준은 손으로 확인했습니다. `채점.md`를 보면 엔진의 자체 검증이 실제와 어긋난 경우가 있습니다(I2 세금 누락, I1 원금 과세, N1 합산 단위를 PASS로 냄). 독립 판정이 필요하다는 근거입니다.
4. **`run.py`는 반복 평가에 쓰기에 약합니다.** step id와 앱 두 개가 코드에 박혀 있고, DB 비밀번호가 평문이며, 몇 번째 반복인지와 엔진 커밋을 기록하지 않습니다.
5. **개선은 지금 사람과 Claude Code가 손으로 합니다.** 정의 파일 커밋이 그 결과입니다.

## 2. 학습과 진화의 구분

| | 학습 (Learning) | 진화 (Evolution) |
|---|---|---|
| 바뀌는 것 | 실행 때 **읽는 지식**. 예: 이 프로젝트의 채번 테이블, 상태코드 '30'의 뜻, 수익금은 원천징수 대상 | **일하는 방식**. 예: Agent md, 공통 Skill, Workflow yml, Tool 예산, 모델 설정 |
| 영향 범위 | 프로젝트 하나 (`skills/projects/{ID}/`) | 모든 프로젝트 |
| 증명 방법 | 사실에 증거가 붙어 있고, 그 지식을 넣은 재실행에서 실패가 사라지며 다른 과제가 나빠지지 않음 | 반복 평가에서 같은 과제 묶음을 N회 돌려 기준선과 비교하고, 회귀가 없음 |
| 상태 | 가설 → 검증됨 → 폐기·만료 | 후보 → 비교 중 → 승격·기각 (기각 기록 보존) |
| 자동 승격 | 검증되면 자동 | 처음에는 **보고만** 하고 사람이 승인. Java·보안·Tool 권한은 자동 대상에서 아예 뺌 |

구분 기준은 "다른 프로젝트에 영향을 주는가"와 "무엇으로 증명하는가" 두 가지입니다. 둘 다 같은 반복 평가 환경을 판정자로 씁니다. 그래서 반복 평가 환경을 가장 먼저 만들어야 합니다.

## 3. 반복 평가 환경

**구조:** 실행기만 범용으로 만들고, 과제와 정답은 저장소 밖에 둡니다(판매용 정제 규칙).

- **과제 정의 파일 (`/app/testScenarios`, git 밖):**
  - 요청서
  - 대상 앱과 기준 커밋
  - DB 초기화 명령
  - 승인 정책: step id가 아니라 승인 단추 이름으로 적음
  - 채점 명령: 회귀 스크립트와 과제별 인수 검사(API·DB 행 확인)
- **실행기 (저장소에는 범용 코드만):**
  - 과제 묶음을 각 N회 돌립니다.
  - 엔진 커밋, 정의 버전 묶음, 몇 번째 반복인지를 결과에 남깁니다.
- **결과 표 (과제 × 회차):**
  - 빌드 / 회귀 / 인수 기준 / 엔진 자체 판정과 실제 판정이 맞는지
  - 시간 / 토큰 / LLM 회차
  - 같은 과제의 결과가 회차마다 얼마나 흔들리는지
- **한계 (먼저 말씀드립니다):**
  - 신규 화면 과제(N1~N4)는 회차마다 API 주소가 달라서, 지난번 인수 스크립트가 쓸모없었습니다. 인수 검사는 기존 API 결과나 DB 행으로 판정하고, 자동으로 못 하는 항목은 "사람 확인"으로 따로 표시합니다.
  - 한 번에 하나씩만 돌립니다(WSL 메모리 문제). 기준선은 핵심 6과제 × 3회 정도(밤 4~5시간)를 제안합니다.

## 4. 단계별 진행 (각 단계는 따로 확인 가능)

- **M0. 기준점 고정**
  - 진행 중이던 미커밋 작업(`ToolCallLog`, `RepeatCallGuardCallback`, `sm-verifier-agent` 3.3.0)을 마무리해 커밋합니다. 기준선은 고정된 커밋에서 재야 하기 때문입니다.
  - `bin/snap*.yml`, `login.yml`은 커밋하지 않습니다.
- **M1. 실행 재현성**
  - 실행을 시작할 때 쓰인 Workflow·Agent·Skill 정의의 버전과 내용 해시를 기록합니다.
  - 정의 사본을 실행 스냅숏에 보관하고, 승인 뒤 계속하거나 재개할 때 그 사본으로 돕니다.
  - step·실행 단위의 토큰, 회차, Tool 횟수, 가드 발동을 DB에 저장합니다(`AgentCallStats` 재사용).
  - 확인 방법: 승인을 기다리는 중에 정의를 바꿔도 실행이 옛 버전으로 끝나는지 보는 테스트.
- **M2. 반복 평가 실행기**
  - 위 3장 구조로 만들고, 현재 버전의 기준선을 잽니다.
  - 확인 방법: 같은 버전을 두 번 재서 흔들림 폭을 알아냅니다. 이보다 작은 차이는 개선으로 치지 않습니다.
- **M3. 독립 판정과 실패 분류 기록**
  - 실행기의 판정과 엔진 자체 판정을 비교한 표를 만듭니다.
  - 실패 하나마다 7분류(엔진/입력/Tool/Workflow 구조/Skill/모델/프롬프트), 증상, 원인 후보, 증거 경로를 구조화된 파일로 남깁니다.
  - 처음에는 사람과 제가 분류합니다. 그다음 실패 분석 Agent가 낸 분류를 사람 분류와 맞춰 보고, 맞는 비율을 확인한 뒤에야 맡깁니다.
- **M4. 학습 루프**
  - 실패 기록에서 프로젝트 지식 후보(가설)를 만듭니다. 증거, 적용 조건, 출처 실행을 붙입니다.
  - 해당 과제와 다른 과제를 재실행해 검증되면 프로젝트 Skill에 반영합니다. 아니면 폐기하고 기록을 남깁니다.
  - 지식을 꺼내 쓰는 방식은 지금 있는 Skill `allowed`(골라 읽기)를 씁니다. 모든 경험을 프롬프트에 붓지 않습니다.
- **M5. 진화 루프**
  - 정의 파일 diff를 후보로 만들고, 같은 과제 묶음을 N회 돌려 기준선과 비교합니다.
  - 승격 규칙: 판정이 개선되고, 회귀가 0이고, 토큰 증가가 한도 안이어야 합니다.
  - 버전 저장소와 되돌리기는 git을 씁니다. 새 인프라는 두지 않습니다.
  - Java diff 검사기가 `tools.allowed`, 보안·샌드박스 설정을 건드리는 후보를 거부합니다.
  - 12-12에 말씀드린 "확인 스크립트" 안은 여기서 후보 중 하나로 다룹니다.

## 5. 프롬프트 중 만들지 않을 것

- **모델 라우팅 엔진:** Agent별 `model.name`이 이미 있고, POC는 qwen 하나로 갑니다.
- **컨텍스트 엔지니어링 엔진:** Skill의 preload/allowed와 결과 압축 Advisor가 이미 있습니다.
- **별도 Artifact Manager:** git, 스냅숏, FILE 테이블에 M1의 버전 고정만 더하면 충분합니다.
- **경험 벡터 RAG, LoRA:** 12-06 분석에서 qwen이 쌓인 지식을 잘 쓰지 못한다는 결론이 나왔습니다.

## 6. 정해 주셔야 할 것

1. 12-07에 평가 기능을 엔진에서 지웠습니다. 이번 반복 평가 환경은 **엔진 기능이 아니라 바깥 실행기**로 두고, 정답은 엔진에 주지 않으려 합니다. 이렇게 해도 될까요?
2. 실행기 코드는 저장소에 범용으로 넣고, 과제·정답은 `/app/testScenarios`(git 밖)에 두는 구성이 맞나요?
3. 자동 승격 범위를 "학습은 검증되면 자동, 진화는 처음에 보고만"으로 시작해도 될까요?
4. 기준선 측정에 밤 시간과 GPU를 얼마나 쓸 수 있나요? 6과제 × 3회면 약 4~5시간입니다.

답을 주시면 M0부터 시작하겠습니다.

---

## 질문

<pasted_content id="edee">
1. 12-07에 평가 기능을 엔진에서 지웠습니다. 이번 반복 평가 환경은 엔진 기능이 아니라 바깥 실행기로 두고, 정답은 엔진에 주지 않으려 합니다. 이렇게 해도 될까요?
=> 아냐. 엔진 기능 안에 넣는게 좋을 것 같아. 
2. 실행기 코드는 저장소에 범용으로 넣고, 과제·정답은 /app/testScenarios(git 밖)에 두는 구성이 맞나요?
=> /app/testRuns, /app/testScenarios 등은 제거하고 내용은 db화 하는게 어때?
3. 자동 승격 범위를 "학습은 검증되면 자동, 진화는 처음에 보고만"으로 시작해도 될까요?
=> 이 정확한 의미를 모르겠어.
4. 기준선 측정에 밤 시간과 GPU를 얼마나 쓸 수 있나요? 6과제 × 3회면 약 4~5시간입니다.
=> OpenRouter를 사용중이라 물리적인 제약은 없을거야. 다만 호출이 많으면 비용이 문제겠지.
</pasted_content id="edee">

---

## 질문

[Request interrupted by user]

---

## 질문

아직 작업하지말고 질문에 대한 답부터 줘.

---

## 답변

네, 작업은 멈추고 답부터 드리겠습니다. 방금 한 것은 코드를 읽어 본 것뿐이고 바꾼 것은 없습니다.

## 1. 엔진 안에 넣기: 그렇게 하겠습니다

반복 평가를 엔진 기능으로 만들겠습니다. 다만 정답이 엔진 DB에 들어가므로 **Agent가 정답을 읽지 못하게 막는 것**이 꼭 필요합니다. 방금 확인한 바로는 이렇습니다.
- DB 조회 Tool(`DbQueryTool`)은 프로젝트관리에 등록한 DB와 설정에 적은 DB만 엽니다. 정답 테이블을 엔진 DB(`dstone_ai`)에 두고 그 DB를 접속 목록에 넣지 않으면 Agent가 읽을 길이 없습니다.
- 그래도 누가 실수로 등록하지 않도록, 정답 테이블은 Tool로 읽을 수 없다는 검사를 코드에 넣겠습니다.
- 채점은 Agent가 아니라 Java가 합니다. 정답은 채점하는 Java만 읽습니다.

12-07에 지운 평가 기능과 다른 점은 판정자입니다. 이번 기능은 "같은 요구사항을 여러 번 돌려 버전끼리 비교"하는 용도이고, 판정은 빌드·API 응답·DB 값으로 기계가 합니다.

## 2. `/app/testRuns`, `/app/testScenarios`를 DB로 옮기고 지우기: 좋습니다. 순서만 조심하겠습니다

옮기면 이렇게 들어갑니다.

| 지금 | DB로 옮긴 뒤 |
|---|---|
| `02-AI-검증-과제.md` 요청문 | 과제 테이블 (과제 ID, 프로젝트, 요청문) |
| `03-정답표.md` 기대 금액·확인 항목 | 확인 항목 테이블 (HTTP 호출이나 SQL, 기대값) |
| `regression.py` 회귀 22건 | 같은 확인 항목 형식으로 옮김 |
| `run.py` 승인 정책 | 과제의 승인 정책 (step id 대신 승인 단추 이름) |
| `build.sh`, `resetdb.sh` | 프로젝트관리 정보와 엔진의 테스트 서버 기능을 그대로 씀 |
| `채점.md`, `runs.log` | 지난 결과 기록으로 남길지 정해 주세요 (아래 질문) |

- 고객 앱 저장소(`/app/testReactApp`, `/app/testVueApp`)는 채점 대상이라 그대로 둡니다.
- 지우는 것은 되돌리기 어려우니 **DB로 옮김 → 새 기능으로 같은 결과가 나오는지 확인 → 그다음 삭제** 순서로 하고, 삭제 직전에 한 번 더 여쭙겠습니다.
- `regression.py`는 API를 차례로 부르면서 앞 결과를 다음 호출에 쓰는 흐름입니다. 그래서 확인 항목에 "앞 응답에서 값을 꺼내 쓰기"를 지원해야 하고, 이 부분이 이번 작업에서 가장 큽니다.

## 3. "학습은 자동, 진화는 보고만"이 뜻하는 것

예를 들어 설명하겠습니다.

**학습 (자동):** 엔진이 실패에서 프로젝트 하나에만 해당하는 사실을 찾아낸 경우입니다.
- 예: N2에서 채번 행을 빠뜨려 실패함 → 엔진이 "testVueApp은 새 데이터를 넣을 때 채번 테이블에 행을 추가해야 한다"는 문장을 만듦 → 이 문장을 넣고 N2와 다른 과제를 다시 돌림 → N2가 통과하고 다른 과제가 나빠지지 않음
- 그러면 **묻지 않고** testVueApp 프로젝트 Skill에 이 문장을 추가합니다.
- 다른 프로젝트에는 영향이 없고 되돌리기도 쉬워서 자동으로 해도 위험이 작습니다.

**진화 (보고만):** 엔진이 모든 프로젝트에 쓰이는 정의 파일을 고치려는 경우입니다.
- 예: "`sm-verifier-agent`가 등록을 한 번만 해서 결함을 놓친다" → 엔진이 Agent md 수정안을 만들고, 같은 과제 묶음을 지금 버전과 수정안으로 각각 3번씩 돌림
- 결과를 이런 보고로 보여 드립니다: "지금 4/6 → 수정안 5/6, 나빠진 과제 0, 토큰 8% 증가".
- **반영은 사용자님이 [승격]을 눌러야** 됩니다. 효과가 쌓여 믿을 만해지면 나중에 자동 범위를 넓힐 수 있습니다.

Java 코드, 보안 설정, Tool 권한은 어느 쪽이든 엔진이 스스로 바꾸지 못하게 합니다.

## 4. 비용: 횟수를 정하기 전에 한 번 재고 보고드리겠습니다

물리적 제약이 없다면 남는 것은 호출 비용입니다. 지금은 실행 한 번에 토큰을 얼마나 쓰는지 DB에 남지 않습니다. 참고로 11월 기록에서는 서버 검증 한 번에 입력이 약 600만 토큰이었습니다. 그래서 이렇게 하겠습니다.
1. 계획의 M1에서 실행마다 토큰을 기록합니다.
2. 과제 하나를 한 번 돌려 실제 비용을 확인하고 보고드립니다.
3. 반복 평가 한 회에 토큰 상한을 두고, 넘으면 멈추게 합니다.
4. 프롬프트 한 줄 정도의 작은 수정은 전체를 다시 돌리지 않고 재현테스트(해당 step만 다시 실행)로 먼저 걸러 비용을 줄입니다.

## 남은 질문 두 가지

1. 자동 범위를 위 3번처럼 "학습은 자동, 진화는 보고 후 사람 승격"으로 시작해도 될까요?
2. 지난 결과(`채점.md`의 20과제 사람 채점)를 DB에 "기준선 0"으로 옮길까요, 아니면 버리고 새 기능으로 다시 잴까요?

---

## 질문

이 모든 작업이 끝나면 사용자입장에서  달라지는 게 무엇인가? ui도 바뀌나?

---

## 답변

사용자 입장에서 달라지는 것은 **역할에 따라 다릅니다.** 지금 콘솔의 역할은 현업, 전산관리, 개발, 관리자 네 가지입니다.

## 현업·전산관리·개발 담당자: 화면은 거의 그대로입니다

고객요청서 작성, 요청 검토, 설계·개발 승인 화면과 순서는 바뀌지 않습니다. 달라지는 것은 결과의 질입니다.

- **같은 요청의 결과가 덜 흔들립니다.** 지금은 같은 과제를 세 번 돌리면 결과가 갈렸습니다(N2의 채번 행은 3회 중 2회만 넣음). 반복 평가로 이 흔들림을 숫자로 재고 줄여 나갑니다.
- **한 번 틀린 것을 덜 반복합니다.** 예를 들어 testVueApp의 채번 규칙을 한 번 배우면, 다음 요청부터는 개발 Agent가 그 프로젝트 지식을 읽고 시작합니다.
- **진행 중인 실행이 중간에 바뀌지 않습니다.** 지금은 승인을 기다리는 사이 관리자가 정의를 고치면, 승인 뒤 단계가 새 정의로 돕니다. 앞으로는 시작할 때의 정의로 끝까지 갑니다.

화면에 더하는 것은 작습니다. 정보는 기존 줄에 붙이고 줄을 늘리지 않습니다.
- 실행 화면에 "어느 버전으로 돌았는지"와 "토큰(비용)"
- 승인 화면에 "이번 실행에 쓰인 프로젝트 지식 N건". 무엇을 근거로 했는지 보여 주면 승인하는 사람이 결과를 믿기 쉬워집니다.

## 관리자: 새 메뉴가 생깁니다

관리자 메뉴 아래에 예를 들어 "엔진 개선" 묶음을 둡니다. 화면은 넷입니다.

| 화면 | 하는 일 | 지금은 |
|---|---|---|
| **평가 과제** | 프로젝트별로 과제(요청문)와 확인 항목(API 호출·SQL·기대값)을 등록 | `/app/testScenarios`의 md 파일과 `regression.py` |
| **반복 평가** | 과제 묶음을 골라 N회 실행, 버전끼리 결과표 비교, 비용 확인, 토큰 상한 설정 | `run.py`·`build.sh`를 손으로 돌리고 `채점.md`를 손으로 작성 |
| **학습 기록** | 엔진이 자동으로 더한 프로젝트 지식, 근거가 된 실행과 증거, 되돌리기 | 저와 사용자님이 Skill 파일을 손으로 수정 |
| **개선 후보** | 엔진이 제안한 Agent·Skill 수정안과 비교 보고서("4/6 → 5/6, 나빠진 과제 0, 토큰 +8%"), [승격]/[기각], 승격 이력과 되돌리기 | 실패를 보고 Claude Code와 함께 정의 파일을 고치고 3번 재실행 |

관리자에게 가장 크게 달라지는 점은 **지금 사람이 손으로 하는 개선 작업(실패 분석 → 정의 수정 → 3번 재실행 → 비교)을 엔진이 대신 돌리고, 관리자는 결과를 보고 승격만 정한다**는 것입니다.

## 미리 말씀드릴 한계

- 품질이 좋아진다고 장담하지는 않습니다. 좋아졌는지는 반복 평가 숫자로 보여 드리고, 숫자가 안 좋아지면 승격하지 않습니다.
- 반복 평가를 돌리는 만큼 OpenRouter 비용이 더 듭니다. 그래서 비용을 화면에 보이고 상한을 둡니다.
- 요청서 자체가 모호해서 생기는 결함은 줄이기 어렵습니다. 예를 들어 I2에서는 요청서에 세금 이야기가 없었습니다. 12월 분석에서 사람 의견의 약 42%가 이런 요구 해석 문제였습니다.

메뉴 이름과 위치, 그리고 승인 화면에 "적용된 프로젝트 지식"을 보일지는 정해 주시는 대로 맞추겠습니다.

---

## 질문

메뉴는 관리자>엔진개선 이렇게 되는건가? 그리고 그 화면에 4개의 섹션이 있는거고? 아니면 관리자>엔진개선> 밑에 4개의 서브메뉴인가?

---

## 답변

**관리자 > 엔진개선 아래에 서브메뉴 4개**를 두는 쪽을 추천합니다.

```
관리자
 ├ Workflow 테스트
 ├ Workflow 실행관리
 ├ Workflow 디자이너
 ├ 엔진개선            ← 묶음(누르면 펼쳐짐, 자체 화면 없음)
 │  ├ 평가 과제
 │  ├ 반복 평가
 │  ├ 학습 기록
 │  └ 개선 후보
 ├ 사용자관리
 └ …
```

이유는 세 가지입니다.
- **지금 콘솔이 이미 이 구조입니다.** 사이드바는 메뉴 표의 `PARENT_ID`로 트리를 그리고(`console.js` 111줄 부근), SM도 "SM > 현업요청 > 고객요청서 작성"처럼 3단입니다. 새 화면 틀을 만들 필요 없이 메뉴 행 5개만 더하면 됩니다.
- **화면마다 하는 일이 다릅니다.** 평가 과제는 등록·수정, 반복 평가는 실행과 결과 비교, 학습 기록은 조회와 되돌리기, 개선 후보는 승격 결정입니다. 한 화면의 섹션 네 개로 넣으면 목록과 상세가 겹쳐 길고 복잡해집니다.
- **권한을 메뉴별로 따로 줄 수 있습니다.** 예를 들어 개발 리더에게는 "학습 기록"과 "개선 후보"만 보이고, 과제·실행은 관리자만 다루게 할 수 있습니다.

네 화면은 서로 연결됩니다. 반복 평가 결과의 실패 건을 누르면 학습 기록이나 개선 후보로 넘어가는 식입니다. 그래서 따로 떨어져 있어도 흐름은 이어집니다.

엔진개선을 관리자 밖으로 빼서 SM과 같은 높이의 최상위 메뉴로 둘 수도 있습니다. 다만 지금은 관리자만 쓰는 기능이라 관리자 아래를 추천합니다.

---

## 질문

작업진행 시간 예측해줘.

---

## 답변

대략 **개발 15~20 작업일, 달력으로 3~4주**로 봅니다. 여기에 LLM 실행 시간이 따로 듭니다. 실행은 무인으로 돌릴 수 있어 대부분 밤에 맡길 수 있습니다.

| 단계 | 내용 | 개발 | LLM 실행 (무인) |
|---|---|---|---|
| M0 기준점 고정 | 미커밋 작업 마무리, 남은 검증 실패 2건을 고치고 3회 재실행, 커밋 | 0.5일 | 약 2시간 |
| M1 실행 재현성 | 시작할 때의 정의 사본으로 끝까지 실행, 토큰·회차를 DB에 기록 | 1~1.5일 | 확인용 1~2회 |
| M2-1 평가 과제 DB화 | 테이블, 확인 항목 형식(앞 응답 값 꺼내 쓰기 포함), 정답표·회귀 22건 옮기기, **평가 과제 화면** | 2일 | — |
| M2-2 반복 평가 실행기 | 승인 자동 진행, 테스트 서버로 빌드·기동·채점, N회 반복, 토큰 상한, **반복 평가 화면** | 2~3일 | — |
| M2-3 옮긴 것 확인과 삭제 | 옛 채점과 같은 결과가 나오는지 확인 → 여쭙고 `/app/testRuns`, `/app/testScenarios` 삭제 | 0.5일 | 과제 2~3개 |
| 기준선 측정 | 6과제 × 3회, 결과 분석, **실제 비용 보고** | 0.5일 | 약 4~5시간 |
| M3 독립 판정·실패 분류 | 엔진 판정과 실제 판정 비교, 실패 분류 기록, 실패 분석 Agent를 사람 분류와 맞춰 보기 | 2일 | 수 시간 |
| M4 학습 루프 | 지식 후보 생성 → 재실행으로 검증 → 프로젝트 Skill 반영, **학습 기록 화면** | 2~3일 | 후보당 1~2시간 |
| M5 진화 루프 | 정의 수정안 → 지금 버전과 비교 → 보고, 금지 항목 검사, **개선 후보 화면** | 3~4일 | 후보당 약 9시간 (6과제 × 3회 × 두 버전) |

문서(`docs/09` 등) 갱신은 단계마다 포함했습니다.

**쓸 수 있게 되는 시점**
- **약 1.5주 뒤 (M2와 기준선까지):** 반복 평가를 화면에서 돌릴 수 있습니다. 이때부터 정의를 고칠 때마다 "나아졌는지"를 숫자로 확인할 수 있어 첫 실질 효과가 나옵니다.
- **약 2.5주 뒤 (M4까지):** 프로젝트 지식이 자동으로 쌓이기 시작합니다.
- **3~4주 뒤 (M5까지):** 엔진이 개선안을 내고 비교 보고서를 붙여 승격을 요청합니다. 진화 후보 하나의 비교에 밤 하나가 듭니다.

**시간이 늘어날 수 있는 것**
- M2-1의 회귀 22건 이식이 가장 불확실합니다. API를 차례로 부르면서 앞 결과를 이어 쓰는 흐름이라, 확인 항목 형식을 한두 번 고칠 수 있습니다.
- M1에서 정의를 읽는 곳(재개, 승인 뒤 계속, 재현테스트, 디자이너)을 모두 실행 시작 때의 사본으로 바꾸다 보면 예상하지 못한 연결이 나올 수 있습니다.
- WSL이 멈추면 실행을 다시 돌려야 합니다. 그래서 실행은 하나씩만 돌립니다.
- 단계마다 사용자님 확인을 기다리는 시간은 넣지 않았습니다.

비용은 M1이 끝나야 실제 토큰을 알 수 있어서, 기준선을 재기 전에 과제 하나의 실측 비용을 먼저 보고드리겠습니다.

---

## 질문

이 내용개발은 sonnet5.5 로 진행하고 싶은데 괜찮은가?

---

## 답변

네, 괜찮습니다. 다만 Sonnet에 맡길 부분과 Opus로 확인할 부분을 나누기를 권합니다.

## Sonnet 5.5로 충분한 부분 (대부분)

이번 작업은 대부분 기존 틀을 따라 만드는 일입니다.
- 테이블과 MyBatis `*Dao.xml` + `BaseDao`
- 서비스와 컨트롤러
- 콘솔 화면 4개 (기존 `admin` 화면과 `console.js` 틀)
- 메뉴 행 추가
- 회귀 22건과 정답표 이식
- 문서 갱신

패턴이 저장소에 이미 있어서 Sonnet이 잘 따라 할 수 있습니다. 속도와 비용 면에서도 유리합니다.

## Opus로 한 번 더 보기를 권하는 부분

판단이 어렵고, 틀리면 나중에 고치기 비싼 곳입니다.

| 단계 | 이유 |
|---|---|
| M1 정의 사본 고정 | 정의를 읽는 경로(재개, 승인 뒤 계속, 재현테스트, 디자이너)를 빠짐없이 찾아야 합니다. 하나라도 놓치면 "진행 중 실행이 바뀌지 않는다"는 약속이 조용히 깨집니다. |
| M3 실패 분류 | 분류 기준과 증거를 어떻게 남길지가 학습·진화 전체의 바탕이 됩니다. |
| M5 승격 규칙과 금지 항목 검사 | 엔진이 자기 권한을 넓히지 못하게 막는 보안 경계입니다. |

방법은 Sonnet으로 구현한 뒤, 이 세 단계가 끝날 때마다 Opus로 바꿔 `/code-review`를 돌리거나 설계만 먼저 Opus로 정하는 것입니다. 모델은 `/model`로 바꿉니다.

## 시작 전에 꼭 해야 할 것: 결정 사항 남기기

새 세션은 이 대화를 기억하지 못합니다. 특히 지금 메모리에는 **"평가 기능은 12-07에 삭제됨, 다시 제안하지 않음"**이 남아 있습니다. 이대로면 Sonnet 세션이 이번 작업을 피하거나 사용자님께 다시 물을 수 있습니다. 그래서 시작 전에 아래를 남기겠습니다.

1. **메모리 수정:** 오늘(12-12) 사용자님이 반복 평가를 엔진 기능으로 넣기로 결정하셨다는 내용으로 고칩니다. "평가 사례 기능 금지" 메모는 이 결정에 맞게 바꿉니다.
2. **계획 문서 하나:** `docs/temp/dstone-ai-자기학습/04.계획-반복평가-학습-진화.md`에 오늘 정한 것을 담습니다.
   - 학습과 진화의 구분
   - 과제·정답을 DB로 옮기고 Agent가 읽지 못하게 막기
   - 메뉴: 관리자 > 엔진개선 > 서브메뉴 4개
   - 단계 M0~M5와 일정
   - 비용 상한
   - 아직 답을 기다리는 질문 2개 (자동 승격 범위, 지난 채점 결과를 기준선 0으로 둘지)

지금 이 두 가지를 해 둘까요? 그 뒤 Sonnet 세션에서 "04 계획 문서대로 M0부터 진행"이라고 하시면 바로 이어 갈 수 있습니다.
