# pasted_content_idede

> 생성일시: 2026-12-12 07:50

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

---

## 질문

그럼 설계만 네가 진행해. 그리고 설계문서 완성되면 알려줘. 그러면 모델을 바꾸어서 진행해도 상관없다는 말이지?

---

## 답변

네, 그렇게 하겠습니다. 설계는 제가 하고, 문서에 Opus로 확인할 지점까지 적어 두겠습니다. 그러면 구현은 Sonnet으로 바꿔 진행하셔도 됩니다.

설계에 필요한 코드를 더 읽겠습니다. 정의를 읽는 경로, 실행 제출·승인 흐름, 테스트 서버, 토큰 기록, 프로젝트 정보를 봅니다.

---

## 답변

설계에 쓸 코드를 마저 읽고 있습니다. 테스트 서버를 채점에 다시 쓸 수 있는지 확인한 뒤 바로 문서를 쓰겠습니다.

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

문서는 다 썼습니다. 끊기면서 진행하는 방식을 문서에 반영하고, 진행 기록 파일과 메모리를 정리하겠습니다.

---

## 답변

Now memory: update the outdated eval memory and add the project pointer.

---

## 답변

설계 문서를 다 썼습니다. 이제 모델을 Sonnet으로 바꿔 구현을 진행하셔도 됩니다. 다만 Opus로 다시 봐야 하는 지점이 네 군데 있습니다. 그 지점에 닿으면 구현 세션이 멈추고 알리도록 진행 기록에 넣어 두었습니다.
- M1 정의 고정이 끝났을 때
- M2 반복 평가가 끝났을 때 (정답 격리, 평가 DB 초기화 안전장치)
- M3 실패 분류 20건이 쌓였을 때
- M5 진화가 끝났을 때

## 만든 문서

- **설계:** `docs/temp/dstone-ai-자기학습/04.설계-반복평가-학습-진화.md`
- **진행 기록:** `docs/temp/dstone-ai-자기학습/05.진행기록.md`. 작업을 2~3시간짜리 단위 약 25개로 나눈 체크리스트입니다.

코드를 더 읽으면서 처음 계획과 달라진 점이 있습니다.
- **진행 중인 실행이 정의 변경의 영향을 받는 범위가 더 넓었습니다.** 재개할 때만이 아니라 step 사이에서도 Agent와 Skill을 매번 최신으로 읽습니다. 그래서 M1에서 "실행 시작 시점의 정의 묶음"을 DB에 저장하고, 끝까지 그 묶음으로 돌게 합니다.
- **같은 묶음 장치로 진화 후보를 시험합니다.** 후보 정의로 만든 묶음을 평가 실행에만 쓰기 때문에, 운영 정의를 건드리지 않고 비교할 수 있습니다.
- **학습한 지식은 파일로 쓰지 않습니다.** DB에 두고, 검증된 항목만 프로젝트 Skill로 묶음에 넣습니다. 저장소에 앱 전용 내용이 쌓이지 않습니다.
- **정답을 Agent가 읽을 수 없게 막습니다.** 평가 화면이 쓰는 주소는 관리자 로그인이 필요한 경로에만 둡니다. DB 조회 Tool이 엔진 자신의 DB를 열거나 HTTP Tool이 엔진 자신의 주소를 부르려 하면 거부합니다.

## 출퇴근하며 끊기는 문제

설계 문서 12장에 방법을 넣었습니다.

1. **진행 상태는 `05.진행기록.md` 하나에만 둡니다.** 세션을 시작하면 이 파일부터 읽고, 작업 단위를 마칠 때마다 고칩니다. 중간에 끊기면 "하던 일" 칸에 어디까지 했는지 남깁니다.
2. **작업 단위는 2~3시간 이하로 잡고, 끝날 때마다 컴파일·테스트를 통과한 상태로 커밋합니다.** WSL을 꺼도 잃는 것은 진행 중이던 한 단위뿐입니다.
3. **오래 걸리는 LLM 실행은 엔진이 돌립니다.** 기준선 측정 같은 평가는 엔진이 결과를 DB에 남기므로, Claude Code를 켜 두고 지켜볼 필요가 없습니다.
4. **WSL을 꺼서 평가가 멈추면 [이어서 돌리기]를 누릅니다.** 끝난 회차는 건너뛰고 끊긴 회차부터 다시 합니다. 엔진이 뜰 때 자동으로 이어 가는 설정도 넣었습니다.
5. **새 세션에서는 이렇게만 말하시면 됩니다:** "`docs/temp/dstone-ai-자기학습/05.진행기록.md` 보고 이어서 진행"

메모리도 고쳤습니다. 옛 메모("평가 기능을 다시 제안하지 말 것")는 오늘 결정에 맞게 바꿨고, 설계 위치와 진행 방식을 새로 남겼습니다. 새 세션이 같은 질문을 반복하지 않습니다.

두 문서는 아직 커밋하지 않았습니다. Windows나 다른 곳에서도 보시려면 커밋·푸시할까요? `docs/temp`는 git으로 관리하는 폴더입니다.

설계 문서 13장의 결정 두 가지는 아직 답을 기다리고 있지만, 기본값으로 진행할 수 있습니다.
- 자동 승격 범위 (기본값: 학습은 검증되면 자동, 진화는 관리자가 승격)
- 지난 채점 결과 처리 (기본값: DB로 옮기지 않고 새 기능으로 기준선을 다시 잼)

---

## 질문

기억해. temp 는 언제든지 지워질 수 있는 디렉토리야. docs/temp/dstone-ai-자기학습 디렉토리를 당장 지우지 않겠지만 자료를 남길 때 temp 아래에 있는 것은 언제나 지워질 수 있다는 것을 염두에 두어야 해.

---

## 답변

기억해 두었습니다. 메모리의 docs/temp 항목을 이렇게 고쳤습니다. `docs/temp`도 git으로 관리하고 커밋에 넣습니다. 다만 temp 아래(`docs/temp`, `/app/dstone/temp`)는 언제든 지워질 수 있다고 보고, 오래 남길 자료(설계 확정본, 진행 기록, 결정 이력)는 temp 밖에 둡니다.

그런데 방금 만든 두 문서가 이 기준에 걸립니다.
- `docs/temp/dstone-ai-자기학습/04.설계-반복평가-학습-진화.md` (설계)
- `docs/temp/dstone-ai-자기학습/05.진행기록.md` (진행 기록)

둘 다 몇 주 동안 구현의 기준이 되고, 끊긴 세션이 이어받는 유일한 근거입니다. temp에 두면 지워질 때 진행 상태까지 함께 잃습니다. 그래서 temp 밖으로 옮기기를 제안합니다.

| 지금 | 옮길 곳 | 이유 |
|---|---|---|
| 04 설계 | `.claude/docs/ai-engine-improve.md` | 설계 9장에서 확정본을 이 파일에 두기로 했고, CLAUDE.md의 문서 표에도 이 형식으로 올라갑니다 |
| 05 진행 기록 | `.claude/docs/ai-engine-improve-progress.md` | 구현이 끝날 때까지 기준이 되는 파일입니다. 끝나면 요약만 남기고 정리합니다 |

`docs/temp/dstone-ai-자기학습`의 01~03은 지난 상담 기록이라 지금 자리에 그대로 둡니다.

이렇게 옮기고, 메모리와 문서 안의 경로도 함께 고칠까요?

---

## 질문

응 그렇게 해.

---

## 답변

문서는 다 옮겼고, 마지막으로 CLAUDE.md의 문서 표에 새 문서를 한 줄 추가합니다.

---

## 답변

두 문서를 temp 밖으로 옮겼습니다.

| 문서 | 새 위치 |
|---|---|
| 설계 | `.claude/docs/ai-engine-improve.md` |
| 진행 기록 | `.claude/docs/ai-engine-improve-progress.md` |

- **문서 안의 경로:** 두 문서가 서로를 가리키는 곳과 재개 명령을 새 경로로 고쳤습니다. `docs/temp/dstone-ai-자기학습`에는 지난 상담 기록 01~03만 남았습니다. 설계 문서에는 이 세 파일이 "참고용이고 지워질 수 있다"고 적었습니다.
- **CLAUDE.md:** `.claude/docs` 문서 표에 `ai-engine-improve.md` 한 줄을 넣었습니다. 새 세션이 이 문서가 있다는 것과 진행 기록부터 읽어야 한다는 것을 알게 됩니다.
- **메모리:** 설계 계획, 평가 기능, 자기학습 상담 메모의 경로를 모두 새 위치로 바꿨습니다.

`.claude/docs`는 git으로 관리되는 폴더라 커밋하면 남습니다. 아직 커밋은 하지 않았습니다.

앞으로 새 세션에서 이렇게 말씀하시면 됩니다.

> `.claude/docs/ai-engine-improve-progress.md` 보고 이어서 진행

첫 작업은 M0-1입니다. 진행 중이던 미커밋 작업을 마무리해서 커밋하는 단계입니다.

---

## 질문

이 작업을 진행할 동안 다른 기존 작업들을 진행할 텐데 겹치지는 않을까?

---

## 답변

겹칠 수 있습니다. 겹치는 곳은 **파일, 작업 폴더, 실행 환경** 세 갈래이고, 각각 피하는 방법이 있습니다.

## 1. 같은 파일을 고치는 경우

새 기능은 대부분 새 패키지(`improve`)와 새 화면이라 기존 작업과 부딪히지 않습니다. 겹치는 곳은 엔진 핵심 파일을 건드리는 두 단계뿐입니다.

| 단계 | 겹치는 파일 | 위험 |
|---|---|---|
| **M1** (1~1.5일) | `AgentExecutor`, `WorkFlowExecutionService`, Agent/Router/Supervisor step 실행기, `ReplayService`, `DefinitionReloader`, `AgentCallStatsAdvisor`, 가드 클래스들 | **높음.** 요즘 ai-engine 수정이 몰리는 파일입니다. 지금 미커밋 상태인 `AgentExecutor`, `RepeatCallGuardCallback`도 여기 들어 있습니다. |
| **M2-2** | `TestServerTool`(서비스로 분리), `ProjectRevisionTool`, `sm-workflow.yml`(step 하나 추가), `DbConnectionSetting`, `HttpCallTool` | 중간 |
| 그 밖 | 새 파일 위주 | 낮음 |

- **정의 파일(Agent md, Skill) 수정은 계속하셔도 됩니다.** M1이 끝나면 오히려 안전해집니다. 진행 중인 실행이 수정의 영향을 받지 않게 되기 때문입니다.
- **`sm-workflow.yml`에 step을 더할 때는 조심해야 합니다.** 양쪽이 동시에 "최댓값 + 1"로 step id를 잡으면 같은 id가 생깁니다. id는 커밋 직전에 다시 확인해서 정합니다.

## 2. 같은 작업 폴더를 쓰는 경우 (가장 큰 위험)

지금은 모든 작업이 `/app/dstone`의 `main` 한 곳에서 이뤄집니다. 두 작업을 번갈아 하면 커밋하지 않은 변경이 섞입니다. 한쪽을 커밋할 때 다른 쪽의 반쯤 된 코드가 같이 들어가거나, 다른 쪽 때문에 컴파일이 깨질 수 있습니다. 세션이 자주 끊기는 상황이라 더 쉽게 생깁니다.

**제안:** 엔진개선 작업은 git worktree로 따로 뺀 폴더(예: `/app/dstone-improve`, 브랜치 `improve`)에서 하고, 작업 단위가 끝날 때마다 `main`에 합칩니다. 기존 작업은 지금처럼 `/app/dstone`에서 합니다.
- 장점: 미커밋 변경이 섞이지 않습니다. 각자 빌드와 테스트가 깨지지 않습니다.
- 대가: 합칠 때 충돌이 나면 풀어야 합니다. M1 기간에 엔진 핵심 파일을 양쪽에서 고치면 충돌이 납니다.
- 메모리의 "/app/dstone에서만 작업" 규칙과 걸립니다. 이 규칙은 Windows 쪽 클론(D:)을 건드리지 말라는 뜻이었으니, WSL 안의 worktree는 예외로 둘지 정해 주셔야 합니다.

## 3. 실행 환경이 겹치는 경우

- **평가 DB:** 반복 평가는 과제마다 DB를 지우고 처음 상태로 되돌립니다. 지금 검증에 쓰는 `testReact`/`testVue` DB를 평가 DB로 쓰면, 사람이 그 앱으로 시험하는 도중에 DB가 날아갈 수 있습니다. 평가 전용 사본 DB(예: `testReact_eval`)를 따로 만들어 등록하기를 권합니다.
- **엔진 인스턴스:** 시험용 엔진은 지금 규칙대로 다른 포트에서 띄웁니다. 평소 SM 작업에 쓰시는 Windows 엔진(8081)과는 겹치지 않습니다.
- **WSL 메모리:** 평가가 엔진과 테스트 서버를 띄운 채 몇 시간 돌 수 있습니다. 그동안 다른 작업으로 무거운 빌드나 서버를 함께 띄우면 WSL이 멈출 수 있습니다. 긴 평가는 자리를 비울 때 돌리는 것이 좋습니다.
- **기준선:** 다른 작업으로 정의를 고치면 그전 기준선은 옛 버전의 수치가 됩니다. 평가가 어느 정의 묶음으로 돌았는지 기록되므로 헷갈리지는 않습니다. 비교할 때는 같은 묶음의 기준선을 다시 잽니다.

## 순서 제안

1. **M0-1을 먼저 끝냅니다.** 지금 미커밋인 검증 Agent 수정은 기존 작업이면서 엔진개선의 첫 단위이기도 합니다. 이걸 커밋해 두면 시작점이 깨끗해집니다.
2. **M1 기간(1~1.5일)에는 기존 작업에서 엔진 Java 파일을 고치지 않고, 정의 파일 수정만 합니다.**
3. 그 뒤에는 겹치는 파일이 적어 동시에 진행해도 됩니다.

정해 주실 것이 두 가지 있습니다.
1. **worktree:** 엔진개선을 worktree(`/app/dstone-improve`)로 분리할까요, 아니면 `/app/dstone` 한 곳에서 단위마다 바로 커밋하며 진행할까요?
2. **평가 DB:** 평가 전용 사본 DB를 따로 만들까요?

답을 주시면 설계 문서와 진행 기록에 반영하겠습니다.

---

## 질문

한곳에서 진행해. 그리고 사본db를 따로 만들 이유는 없을 것 같아.  테이블은 별도로 만들것 아난가?

---

## 답변

헷갈리게 말씀드린 것 같습니다. DB가 두 종류입니다.

| DB | 들어가는 것 | 지워지는가 |
|---|---|---|
| **엔진 DB** (`dstone_ai`, PostgreSQL) | 과제, 확인 항목, 평가 결과, 학습 기록 같은 **새 테이블** | 아니요. 말씀대로 별도 테이블이라 기존 것과 겹치지 않습니다. |
| **대상 앱 DB** (`testReact`, `testVue`, MySQL) | AI가 개발한 앱이 쓰는 업무 데이터 | **예.** 과제를 돌릴 때마다 처음 상태로 되돌립니다. 테이블을 지우고 `db/*.sql`을 다시 넣습니다. 지금 `resetdb.sh`가 하는 일과 같습니다. |

제가 사본을 말한 것은 두 번째, 대상 앱 DB 때문이었습니다. 평가가 도는 동안 사람이 같은 앱 DB로 시험하면 데이터가 지워집니다. 그런데 지금도 과제마다 `resetdb.sh`로 같은 DB를 지우고 계셨으니, 평가 중에는 그 앱으로 손 시험을 하지 않는다는 규칙만 지키면 사본 없이 충분합니다. 기존 DB를 그대로 쓰겠습니다.

설계 문서와 진행 기록에 두 결정을 반영하겠습니다.

---

## 답변

두 결정을 설계 문서, 진행 기록, 메모리에 모두 반영했습니다.

**한 작업 폴더에서 진행**

worktree나 브랜치를 따로 두지 않으니, 섞이지 않도록 규칙 다섯 가지를 설계 문서 12.1절에 넣었습니다. 진행 기록 맨 위에도 요약해 두었습니다.
1. 세션을 끝낼 때 커밋하지 않은 변경을 남기지 않습니다.
   - 단위가 덜 끝났으면 컴파일되는 데까지만 만들어 "진행 중"으로 커밋합니다.
   - 컴파일이 안 되면 `git stash`로 치우고 그 이름을 진행 기록에 적습니다.
2. 커밋할 때는 이 작업의 파일만 골라 넣습니다. 다른 작업의 미커밋 변경은 건드리지 않습니다.
3. M1 기간(1~1.5일)에는 다른 작업에서 엔진 Java 파일을 고치지 않습니다. 정의 파일 수정은 함께 해도 됩니다.
4. sm-workflow에 step을 더할 때는 커밋 직전에 step id 최댓값을 다시 확인합니다.
5. 평가가 도는 동안에는 대상 앱으로 손 시험을 하지 않고, 무거운 빌드나 서버를 함께 띄우지 않습니다.

**평가 DB**

`testReact`와 `testVue`를 그대로 쓰는 것으로 설계 5.8절을 고쳤습니다. 지금 `resetdb.sh`로 하던 방식과 같습니다.

문서 변경(설계, 진행 기록, CLAUDE.md 한 줄)은 아직 커밋하지 않았습니다. 지금 커밋해 둘까요? 새 규칙대로 이 작업의 파일만 골라 넣고, 진행 중인 다른 미커밋 변경(`AgentExecutor` 등)은 건드리지 않겠습니다.

---

## 질문

대상 앱 db는 어떻게해도 상관없어.

---

## 답변

알겠습니다. 대상 앱 DB(`testReact`, `testVue`)에는 제약을 두지 않겠습니다. 설계 문서, 진행 기록, 메모리에서 "평가 중에는 그 앱으로 손 시험을 하지 않는다"는 규칙을 뺐고, "대상 앱 DB는 평가가 언제든 지우고 다시 만들어도 된다"로 바꿨습니다.

다만 "평가 전용 DB 확인" 단추는 설계에 그대로 두었습니다. 이 개발 환경 때문이 아니라 제품 안전장치입니다. 고객 현장에서 이 기능을 쓸 때 실수로 고객 개발 DB가 평가 DB로 지정되면 테이블이 모두 지워질 수 있습니다. 여기서는 프로젝트를 등록할 때 한 번 누르면 끝입니다.

남은 규칙은 "평가 중에는 무거운 빌드나 서버를 함께 띄우지 않는다"뿐입니다. WSL 메모리 때문입니다.

문서 변경은 아직 커밋하지 않았습니다. 커밋할까요?

---

## 질문

응 그렇게 해.

---

## 답변

설계 문서를 커밋했습니다. 푸시는 하지 않았습니다.

- `ece73222`: 설계(`.claude/docs/ai-engine-improve.md`), 진행 기록(`.claude/docs/ai-engine-improve-progress.md`), CLAUDE.md 문서 표 한 줄
- `0cbfd4ed`: 진행 기록의 M0-1 상태 갱신

커밋하면서 확인해 보니, 대화 초반에 커밋되지 않았던 작업(`ToolCallLog`, `RepeatCallGuardCallback`, `sm-verifier-agent` 3.3.0 등)이 그사이 다른 세션에서 `06219f72`로 이미 커밋되어 있었습니다. 그래서 진행 기록의 M0-1을 "커밋은 됐음. 그 커밋 기준으로 테스트가 통과하는지 확인하고 기준 커밋을 적는다"로 바꿨습니다.

Sonnet으로 바꾸신 뒤 이렇게 시작하시면 됩니다.

> `.claude/docs/ai-engine-improve-progress.md` 보고 이어서 진행

푸시도 할까요?

---

## 질문

응

---

## 답변

푸시할 것이 남아 있지 않았습니다. 대화 이력 커밋을 남기는 Stop 훅이 그사이 함께 푸시했고, 원격(`origin/main`)에 두 커밋(`ece73222`, `0cbfd4ed`)이 올라가 있는 것을 확인했습니다.

이제 Sonnet으로 바꾸시고 이렇게 시작하시면 됩니다.

> `.claude/docs/ai-engine-improve-progress.md` 보고 이어서 진행

구현이 Opus로 다시 봐야 하는 지점에 닿으면 세션이 멈추고 알려 드립니다. 그 지점은 M1이 끝났을 때, M2가 끝났을 때, 실패 분류가 20건 쌓였을 때, M5가 끝났을 때입니다.

---

## 질문

지금 다른 세션으로 진행시켰어.

---

## 답변

네, 확인했습니다. 이 세션에서는 더 할 일이 없습니다. 같은 파일을 두 세션이 동시에 고치지 않도록 여기서는 아무것도 건드리지 않겠습니다.

다른 세션을 보실 때 이 세 가지를 확인하시면 됩니다.
- **첫 작업:** M0-1(테스트 통과 확인과 기준 커밋 기록)부터 시작했는지
- **Opus 확인 지점:** M1이 끝나면 멈추고 알려 오는지
- **세션을 닫기 전:** 진행 기록의 "지금 상태"와 "하던 일"을 고쳤는지

Opus 확인 지점에서 저를 다시 부르실 때는 이렇게 말씀하시면 됩니다.

> 진행 기록 보고 M1 리뷰해 줘

그러면 진행 기록과 그 단위의 커밋부터 읽고 시작하겠습니다.
