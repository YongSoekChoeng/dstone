# pasted_content_idf61

> 생성일시: 2026-12-13 10:15

## 질문

<pasted_content id="f61e">
dstone-ai-engine 솔루션의 문서화를 아래의 가이드대로 아웃풋 디렉토리에 만들어줘.
<아웃풋 디렉토리>
/app/dstone/docs/99.dstone-ai-engine

<가이드>
# Claude Code 작업 지시서: AI Source Understanding & Knowledge Documentation

## 1. 역할(Role)
너는 다음 역할을 동시에 수행하는 시니어 소프트웨어 아키텍트이자 Java/Spring 전문 개발자, 코드 분석 전문가, 기술 문서 설계 전문가다.
단순히 소스코드를 설명하는 문서를 만드는 것이 목적이 아니다.
현재 개발되어 있는 소프트웨어의 전체 구조와 설계 의도, 실제 실행 메커니즘, 데이터 흐름, 클래스 간 관계를 정확하게 분석하여 개발자가 짧은 시간 안에 시스템을 이해하고, 유지보수 및 기능 확장을 수행할 수 있도록 하는 **Software Understanding Knowledge Base**를 구축하는 것이 최종 목표다.
특히 개발자가 모든 소스코드를 직접 읽지 않더라도 다음 질문에 답할 수 있어야 한다.

1. 이 시스템은 전체적으로 어떻게 구성되어 있는가?
2. 각 패키지와 클래스는 왜 존재하는가?
3. 특정 기능은 실제로 어떤 순서로 실행되는가?
4. 각 클래스와 메소드 사이에 어떤 데이터가 전달되는가?
5. 이 구조를 이렇게 설계한 이유는 무엇인가?
6. 특정 클래스를 수정하면 어떤 부분에 영향을 주는가?
7. 새로운 기능을 추가하려면 어디를 어떻게 수정해야 하는가?
8. 문제가 발생했을 때 어디부터 추적해야 하는가?

## 2. 작업 기본 원칙

다음 원칙을 반드시 준수한다.

### 2.1 실제 소스코드 기반 분석

- 추측이나 일반적인 Spring 개발 패턴을 근거로 설명하지 않는다.
- 실제 프로젝트 소스코드를 직접 확인한다.
- 클래스, 메소드, 인터페이스, 설정 파일 간의 실제 관계를 추적한다.
- 호출 관계는 실제 코드에서 확인된 경우에만 표시한다.
- 확인하지 못한 내용은 반드시 '확인 필요'로 표시한다.
- 설명에 사용된 주요 클래스와 메소드에는 파일 경로와 메소드명을 명시한다.
- 중요한 설명에는 가능한 한 소스 위치(파일 및 라인)를 표시한다.

### 2.2 이해하기 쉬운 설명

모든 설명은 해당 시스템을 처음 접하는 개발자도 이해할 수 있도록 작성한다.

- 전문 용어는 처음 등장할 때 쉬운 설명을 추가한다.
- 복잡한 클래스 구조는 실제 업무 상황에 비유하여 설명한다.
- 클래스가 무엇을 하는지뿐 아니라 왜 필요한지도 설명한다.
- 유사한 역할을 수행하는 클래스의 차이점을 비교한다.
- 지나치게 추상적인 설명 대신 실제 실행 사례를 사용한다.

### 2.3 시각화 우선

가능한 모든 구조와 흐름을 시각화한다.

Mermaid를 적극적으로 활용한다.

- flowchart: 전체 업무 흐름
- sequenceDiagram: 클래스 간 호출 순서
- classDiagram: 클래스 및 인터페이스 관계
- graph: 의존관계
- stateDiagram: 상태 전이
- erDiagram: 데이터 관계

단순히 그림을 만드는 것이 아니라 실제 소스코드와 일치하는 그림을 작성한다.

### 2.4 과도한 정보 나열 금지

모든 클래스를 동일한 깊이로 설명하지 않는다.

다음 기준으로 중요도를 구분한다.

- CORE: 시스템의 핵심 동작을 담당하는 클래스
- IMPORTANT: 핵심 기능을 지원하는 클래스
- SUPPORT: 보조 기능 및 유틸리티
- INFRASTRUCTURE: 외부 연동 및 기술 인프라

핵심 클래스는 상세하게 설명하고 보조 클래스는 간결하게 설명한다.

---

## 3. 분석 작업

다음 순서로 작업한다.

### STEP 1. 프로젝트 전체 구조 파악

프로젝트의 전체 디렉터리 및 패키지 구조를 조사한다.

분석 항목:

- 프로젝트 모듈 구조
- 주요 패키지 구성
- 패키지별 책임
- 주요 설정 파일
- 실행 진입점
- 외부 라이브러리 및 프레임워크
- 주요 기술 스택
- 핵심 클래스 목록

산출물:
`01-system-overview.html`

반드시 전체 시스템 구조를 하나의 다이어그램으로 표현한다.

### STEP 2. 아키텍처 및 클래스 관계 분석

전체 소스코드를 분석하여 실제 아키텍처를 파악한다.

다음 항목을 분석한다.

- 계층별 책임
- 패키지 간 의존관계
- 클래스 간 의존관계
- 인터페이스와 구현체 관계
- 주요 설계 패턴
- DI 및 Bean 생성 구조
- 이벤트 및 비동기 처리 구조
- 외부 시스템 연동 구조

특히 불필요하게 복잡한 의존관계나 책임이 중복되는 클래스가 있는지 확인한다.

산출물:
`02-architecture-map.html`
`03-package-class-map.html`

### STEP 3. 핵심 기능의 실제 실행 과정 분석

이 작업을 가장 중요하게 수행한다.

주요 기능을 선정하고 실제 실행 흐름을 추적한다.

예를 들어 Spring Boot 웹 애플리케이션이라면 다음 경로를 분석한다.

사용자 요청 → Controller → Service → Domain/Engine → 외부 연동 → Repository → Response

단, 실제 프로젝트 구조에 맞춰 분석한다.

각 기능별로 다음을 설명한다.

1. 기능의 목적
2. 실행 시작점
3. 최초 호출 클래스 및 메소드
4. 이후 호출되는 클래스 및 메소드
5. 각 단계의 실제 수행 내용
6. 단계별 입력 데이터
7. 단계별 출력 데이터
8. 데이터 변환 과정
9. 조건 분기
10. 예외 및 오류 처리
11. 최종 결과 생성 과정

각 실행 흐름은 다음과 같이 표현한다.

- 전체 실행 흐름도
- 클래스 간 Sequence Diagram
- 단계별 상세 설명
- 핵심 소스코드 위치
- 실제 데이터 전달 예시

산출물:
`04-execution-flow.html`

### STEP 4. 데이터 흐름 분석

시스템에서 사용되는 주요 데이터 객체의 생명주기를 추적한다.

분석 대상:

- Request / Response DTO
- Entity / Domain Object
- Context / State
- Configuration
- Session / Memory
- 외부 API 데이터
- DB 저장 데이터

특히 다음을 설명한다.

- 데이터가 처음 생성되는 위치
- 데이터가 전달되는 경로
- 데이터가 변환되는 과정
- 데이터가 저장되는 위치
- 데이터가 소멸하거나 초기화되는 시점

산출물:
`05-data-flow.html`

### STEP 5. 핵심 개념 및 설계 의도 분석

핵심 클래스 및 인터페이스의 설계 의도를 분석한다.

각 핵심 개념에 대해 다음 내용을 작성한다.

- 개념의 정의
- 도입 목적
- 관련 클래스
- 클래스 간 역할 분담
- 실제 동작 방식
- 이 구조를 사용한 이유
- 이 구조가 없을 경우 발생할 수 있는 문제
- 다른 유사 개념과의 차이

가능하면 실제 소스코드의 구현을 근거로 설명한다.

설계 의도를 소스만으로 확정할 수 없는 경우에는 '구현상 확인되는 역할'과 '추정되는 설계 목적'을 구분한다.

산출물:
`06-core-concepts.html`
`07-design-decisions.html`

### STEP 6. 기능 확장 및 유지보수 가이드

개발자가 새로운 기능을 추가할 때 참고할 수 있는 가이드를 작성한다.

다음 질문에 답할 수 있어야 한다.

- 새로운 기능은 어느 패키지에 추가해야 하는가?
- 어떤 클래스를 구현해야 하는가?
- 어떤 인터페이스를 사용해야 하는가?
- 기존 기능과 연결하려면 어디를 수정해야 하는가?
- 설정 파일은 무엇을 변경해야 하는가?
- 기존 기능에 영향을 주지 않으려면 무엇을 주의해야 하는가?

실제 프로젝트에서 사용하고 있는 구현 패턴을 기준으로 설명한다.

산출물:
`08-extension-guide.html`

### STEP 7. 디버깅 및 장애 분석 가이드

주요 기능별 장애 발생 시 추적 방법을 작성한다.

각 기능별로 다음을 설명한다.

- 장애가 발생할 수 있는 위치
- 확인해야 하는 로그
- 주요 예외 발생 지점
- 추적해야 하는 클래스 및 메소드
- 확인해야 하는 설정
- 관련 테스트 코드

산출물:
`09-troubleshooting.html`

### STEP 8. 변경 영향도 분석

핵심 클래스별 변경 영향도를 분석한다.

다음 관계를 파악한다.

- 해당 클래스를 호출하는 클래스
- 해당 클래스가 호출하는 클래스
- 해당 클래스에 의존하는 인터페이스 및 구현체
- 연관된 데이터 객체
- 관련 설정
- 영향받을 수 있는 테스트

변경 영향도를 그래프로 표현한다.

실제 영향이 확인된 항목과 잠재적 영향 항목을 구분한다.

산출물:
`10-change-impact.html`

---

## 4. 시나리오 기반 설명

각 핵심 기능에 대해 최소 하나 이상의 현실적인 사용 시나리오를 만든다.

예를 들어 사용자가 특정 기능을 요청했다고 가정하고 다음 순서로 설명한다.

1. 사용자가 어떤 요청을 했는가?
2. 시스템은 어느 지점에서 요청을 수신하는가?
3. 어떤 클래스가 최초로 실행되는가?
4. 어떤 데이터가 생성되는가?
5. 다음 단계에서는 어떤 처리가 진행되는가?
6. 어떤 조건에 따라 실행 경로가 달라지는가?
7. 최종 결과는 어떻게 만들어지는가?

단순한 가상 시나리오 설명에 그치지 말고 실제 코드의 실행 구조에 대응시킨다.

가능하다면 실제 테스트 코드나 실제 구현에 사용되는 입력값을 활용한다.

---

## 5. HTML 문서 작성 규칙

모든 문서는 HTML로 작성한다.

요구사항:

- 가독성이 좋은 현대적인 기술 문서 디자인
- 목차 및 문서 간 이동 기능
- 반응형 레이아웃
- Mermaid 다이어그램 지원
- 코드 영역의 Syntax Highlighting
- 클래스 및 메소드 검색이 편리한 구조
- 중요한 내용은 시각적으로 구분
- 서로 연관된 문서 간 링크 제공

외부 CDN에 의존하지 않도록 가능하면 필요한 라이브러리를 프로젝트 내부에 포함하거나 오프라인에서도 볼 수 있는 구조를 사용한다.

모든 문서는 `docs/code-understanding/` 아래에 작성한다.

최상위 문서인 `00.index.html`은 전체 문서의 목차이자 시스템 이해를 위한 시작점으로 구성한다.

---

## 6. 문서 품질 검증

문서 생성이 끝났다고 작업을 종료하지 않는다.

다음 사항을 확인한다.

1. 문서에 언급된 클래스와 메소드가 실제 존재하는가?
2. 호출 순서가 실제 코드와 일치하는가?
3. Mermaid 다이어그램이 실제 구조와 일치하는가?
4. 클래스의 책임을 잘못 설명하지 않았는가?
5. 데이터 전달 관계가 정확한가?
6. 잘못된 추측이 사실처럼 표현되지 않았는가?
7. 문서 간 설명이 서로 모순되지 않는가?
8. 링크가 정상적으로 연결되는가?
9. 오프라인에서도 문서를 확인할 수 있는가?

가능한 범위에서 실제 소스와 대조하여 검증한다.

검증하지 못한 항목은 명확하게 표시한다.

---

## 7. 추가 작업: 소스 복잡도 및 이해도 진단

문서 작성과 별도로 현재 소스코드의 복잡도 문제를 진단한다.

다음 항목을 조사한다.

- 지나치게 많은 클래스로 분리된 구조
- 불필요한 추상화
- 과도한 인터페이스 및 구현체
- 중복된 책임
- 불필요한 호출 계층
- 깊은 메소드 호출 구조
- 순환 의존성
- 과도하게 많은 파라미터 전달
- 복잡한 상태 관리
- 이해하기 어려운 명명 규칙

각 문제에 대해 다음을 정리한다.

| 항목 | 설명 |
|---|---|
| 대상 | 관련 패키지 및 클래스 |
| 문제점 | 현재 구조의 문제 |
| 발생 원인 | 확인된 원인 또는 추정 |
| 영향 | 유지보수 및 이해도에 미치는 영향 |
| 개선 방향 | 권장 구조 |
| 우선순위 | Critical / High / Medium / Low |

특히 기능 구현을 위해 불필요한 복잡성이 추가된 부분이 있는지 확인한다.

단, 이번 작업에서는 기존 소스코드를 임의로 수정하거나 리팩터링하지 않는다. 진단 결과와 개선 제안만 작성한다.

산출물:
`11-code-complexity-report.html`

---

## 8. 최종 결과물

최종적으로 다음 문서들을 제공한다.

- 00.index.html
- 01.system-overview.html
- 02.architecture-map.html
- 03.package-class-map.html
- 04.execution-flow.html
- 05.data-flow.html
- 06.core-concepts.html
- 07.design-decisions.html
- 08.extension-guide.html
- 09-troubleshooting.html
- 10-change-impact.html
- 11-code-complexity-report.html

모든 문서는 서로 연결되어야 한다.

## 9. 최종 작업 보고

작업 완료 후 다음 내용을 보고한다.

1. 분석한 전체 패키지 및 클래스 규모
2. 분석한 핵심 기능
3. 확인된 주요 아키텍처
4. 발견된 복잡성 문제
5. 문서화하지 못한 영역 및 이유
6. 추가로 확인이 필요한 사항
7. 향후 유지보수에 유용한 개선 제안

## 10. 최종 목표

이번 작업의 성공 기준은 문서의 분량이 아니다.

개발자가 이 문서들을 이용하여 다음 작업을 수행할 수 있어야 한다.

- 시스템 전체 구조를 빠르게 이해한다.
- 특정 기능의 실행 흐름을 추적할 수 있다.
- 핵심 클래스의 역할과 존재 이유를 설명할 수 있다.
- 새로운 기능을 추가할 위치를 판단할 수 있다.
- 기존 코드를 수정할 때 영향 범위를 파악할 수 있다.
- 장애 발생 시 어디부터 디버깅해야 하는지 알 수 있다.

**가장 중요한 원칙은 '소스코드를 설명하는 문서'가 아니라 '소스코드를 이해하고 다룰 수 있게 만드는 지식 체계'를 구축하는 것이다.**

작업은 실제 프로젝트를 충분히 탐색하고 분석한 후 진행한다. 분석이 끝나기 전에 문서부터 작성하지 않는다. 기존 프로젝트 파일과 개발 코드에는 영향을 주지 않는다.
</pasted_content id="f61e">

---

## 답변

요청하신 문서를 만들기 전에 먼저 소스를 충분히 분석하겠습니다. 가이드 본문에는 `docs/code-understanding/`이 적혀 있지만, 직접 지정하신 `/app/dstone/docs/99.dstone-ai-engine`에 만들겠습니다. 문서는 한국어로 쓰고 기존 소스는 건드리지 않습니다.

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

확인이 끝났습니다. 영향도·복잡도 장에 쓸 수치(패키지 순환, 큰 메소드, 파라미터 수)를 계산하겠습니다.

---

## 답변

이제 문서 생성기를 만듭니다. 공통 스타일과 스크립트, 소스 위치 자동 연결, 클래스 검색 색인을 먼저 만들고 본문을 장별로 씁니다.

---

## 질문

This session is being continued from a previous conversation that ran out of context. The summary below covers the earlier portion of the conversation.

<system-reminder>
<tools-used-before-summary>Bash, Read, Skill</tools-used-before-summary>
</system-reminder>
Summary:
1. Primary Request and Intent:
The user pasted (in a `<pasted_content id="f61e">` block, introduced by their own words) a work order. Their own words: "dstone-ai-engine 솔루션의 문서화를 아래의 가이드대로 아웃풋 디렉토리에 만들어줘. <아웃풋 디렉토리> /app/dstone/docs/99.dstone-ai-engine". So the pasted guide is to be followed. The guide says (verbatim essentials):

Role: senior architect / Java-Spring expert / code analyst / tech-doc designer. Goal: a **Software Understanding Knowledge Base** so a developer can answer: (1) overall structure, (2) why each package/class exists, (3) actual execution order of a feature, (4) what data passes between classes/methods, (5) why designed this way, (6) impact of modifying a class, (7) where/how to add features, (8) where to start tracing problems.

Principles (2.x): analyze actual source (no guessing from generic Spring patterns); only show call relations verified in code; mark unverified things '확인 필요'; give file path + method name (and line numbers where possible) for important explanations; explain terms for newcomers, use work analogies, compare similar classes, use real examples; use Mermaid heavily (flowchart, sequenceDiagram, classDiagram, graph, stateDiagram, erDiagram) matching real code; don't list everything equally — classify CORE / IMPORTANT / SUPPORT / INFRASTRUCTURE, detail CORE, brief for support.

Analysis steps and outputs:
- STEP1 `01-system-overview.html`: module/package structure, package responsibilities, config files, entry points, libs/frameworks, tech stack, core class list; whole-system architecture in ONE diagram.
- STEP2 `02-architecture-map.html`, `03-package-class-map.html`: layer responsibilities, package deps, class deps, interfaces/impls, design patterns, DI/bean creation, events/async, external integration; check for needlessly complex deps or duplicated responsibilities.
- STEP3 (most important) `04-execution-flow.html`: for each main feature: purpose, start point, first class/method, subsequent calls, what each step does, input/output per step, data transformations, branches, error handling, final result; each flow with overall flowchart, sequence diagram, step detail, source locations, real data example.
- STEP4 `05-data-flow.html`: Request/Response DTO, Entity/Domain, Context/State, Configuration, Session/Memory, external API data, DB data: where created, path, transformation, storage, disposal/reset.
- STEP5 `06-core-concepts.html`, `07-design-decisions.html`: per concept: definition, purpose, classes, role split, actual operation, why this structure, problems without it, difference from similar concepts; separate '구현상 확인되는 역할' from '추정되는 설계 목적'.
- STEP6 `08-extension-guide.html`: which package, which class/interface, what to modify, config changes, cautions; based on actual patterns.
- STEP7 `09-troubleshooting.html`: per feature: failure locations, logs, exception points, classes/methods to trace, settings, related tests.
- STEP8 `10-change-impact.html`: per core class: callers, callees, interfaces/impls, data objects, settings, affected tests; graph; distinguish confirmed vs potential impact.
- Section 4: each core feature needs at least one realistic scenario (request → receiving point → first class → data → next step → branch conditions → final result), mapped to real code, ideally using real test inputs.
- Section 5: all HTML; modern readable tech-doc design; TOC and inter-doc navigation; responsive; Mermaid; code syntax highlighting; easy search for classes/methods; visual emphasis; cross-links; NO external CDN dependency (include libs locally, work offline). Guide says write under `docs/code-understanding/` BUT the user's own message specified `/app/dstone/docs/99.dstone-ai-engine` — use the user's directory (I already told the user this). `00.index.html` is the TOC and starting point.
- Section 6 quality verification: mentioned classes/methods exist; call order matches code; Mermaid matches structure; responsibilities correct; data flows correct; no guesses presented as fact; no contradictions between docs; links work; works offline; verify against source; mark unverified.
- Section 7 `11-code-complexity-report.html`: investigate over-split classes, needless abstraction, excessive interfaces, duplicated responsibilities, needless call layers, deep call chains, circular dependencies, excessive parameter passing, complex state, hard names. For each problem a table: 대상 | 문제점 | 발생 원인(confirmed or estimated) | 영향 | 개선 방향 | 우선순위(Critical/High/Medium/Low). Do NOT modify/refactor source; diagnosis and proposals only.
- Section 8 final file list (use exactly, note mixed naming): 00.index.html, 01.system-overview.html, 02.architecture-map.html, 03.package-class-map.html, 04.execution-flow.html, 05.data-flow.html, 06.core-concepts.html, 07.design-decisions.html, 08.extension-guide.html, 09-troubleshooting.html, 10-change-impact.html, 11-code-complexity-report.html. All interlinked.
- Section 9 final report (in Korean to user): (1) analyzed package/class scale, (2) core features analyzed, (3) main architecture confirmed, (4) complexity problems found, (5) areas not documented and why, (6) items needing further confirmation, (7) improvement suggestions.
- Section 10: success = developer can understand/trace/explain/extend/assess impact/debug; "소스코드를 설명하는 문서가 아니라 소스코드를 이해하고 다룰 수 있게 만드는 지식 체계". Analyze sufficiently before writing; do not affect existing project files and code.

2. Key Technical Concepts:
Java 21, Spring Boot 4.1 / Spring Framework 7, Spring AI 2.0.1 (ChatClient, Advisors, ToolCallback, MethodToolCallbackProvider, MCP client), spring-ai-agent-utils, MyBatis, PostgreSQL (dstone_ai), Redis (chat memory, rate limit), Jasypt via dstone-common, providers anthropic/openai(OpenRouter base-url, model qwen/qwen3.8-27b)/ollama; Workflow → Step → Agent → Tool model; step types AGENT/SUPERVISOR/ROUTER/TOOL/APPROVAL (sealed interface StepDefinition); Picoschema → JSON Schema; `${...}` read-only expressions; state model; definition sets (content-hash versioned snapshot); pause/resume/rewind; step snapshot + replay; SM business layer; repeated evaluation ("bench") and failure analysis; test server (Tomcat) tooling.

Module facts: dstone-ai-engine main = 258 Java files (~56,335 lines counted over main), 112 test Java files. Root package net.dstone.ai; port 8081; packaging jar; depends on dstone-common. pom has `<skipTests>true</skipTests>` (run `mvn test -DskipTests=false`). dstone-ai-engine/pom deps: json-path, dstone-common, actuator, spring-ai-tika-document-reader, jsoup, ant, spring-ai-starter-model-{anthropic,openai,ollama}, json-schema-validator, jackson yaml, spring-ai-starter-mcp-client, spring-ai-agent-utils, spring-boot-starter-test, h2, bcprov.

3. Files and Code Sections:

Tooling created (scratchpad /tmp/claude-1000/s/973712172621/scratchpad/):
- inv.py → inv.json: per-class inventory (path, package, name, type, lines, doc (first javadoc, 600 chars), annotations, imports, @Autowired inj types, public/protected methods with line numbers, deps (project classes referenced), users (reverse deps), kind main/test). Use it for class map and change-impact tables. (Note: keys are FQCN; paths relative to /app/dstone/.) Caveat: `deps` regex heuristic — verify important ones.
- show.py: `python3 -I /tmp/claude-1000/s/973712172621/scratchpad/show.py <files>` prints Java with block comments stripped, line numbers kept, imports removed.
- Saved inventory listing output: /home/jysn007/.claude/projects/-app-dstone/a466affe-95c1-4b54-b5cd-7a2b0f87a065/tool-results/b5vckjgzc.txt (all classes per package with line counts, inbound count, first javadoc).

Offline libs available to copy into docs/99.dstone-ai-engine/assets/:
- /home/jysn007/.npm/_npx/e258c78485ce3160/node_modules/mermaid/dist/mermaid.min.js (check version/license)
- /app/dstone/dstone-ai-engine/src/main/resources/static/ai/assets/lib/highlight.min.js, highlight-github.min.css, highlight.LICENSE.txt
- node, npm present at /usr/bin (node can be used to validate mermaid syntax if possible; browser verification possibly via playwright — not yet checked).

/app/dstone/docs/99.dstone-ai-engine exists and is EMPTY. Existing docs: docs/05.dstone-ai-engine/ (dstone-ai-engine.md, .html, -workflow.md, -sm-workflow.md/.html, -improve.md, data/). .claude/docs/ai-engine-*.md (packages, dataflow, features, testing, tuning, history, improve...) available for reference but source is primary.

Package inventory (main; count/lines): root(1/117: DstoneAiEngineApplication); api.controller(6/1227: ChatController, DefinitionController, ProjectController, ReplayController, WorkFlowController, WorkFlowExecutionController); api.dto(31/891); api.service(7/2875: ApprovalOutlookService, ContextShortener, DefinitionRenamer, DefinitionService 689, WorkFlowDeliverableService, WorkFlowExecutionService 945, WorkFlowFileService); common.advisors(8/1521: AgentCallStats(+Advisor), LlmCallGateAdvisor, LlmLoggerAdvisor, ReasoningStripAdvisor, RedundantToolCallAdvisor, RunawayRetryAdvisor, ToolResultCompactionAdvisor); common.annotation(4: AiTool, RepeatableTool, ReplaySafe, ToolCategory); common.biz BaseDao; common.config(10/2239: Config, ConfigCallLog(AOP logging) 519, ConfigChatClient, ConfigConsole, ConfigMapper, ConfigMcp, ConfigProviders, ConfigRedis, ConfigTool, McpServerSessions); common.consts(Constants, McpIsolation, McpTransport, StepType, WorkFlowExecutionStatus); common.definition(SchemaDefinition, agent/AgentDefinition, mcp/McpServerDefinition, skill/SkillDefinition, workflow/WorkFlowDefinition, workflow/step/{StepDefinition, AgentStepDefinition, SupervisorStepDefinition, RouterStepDefinition, ToolStepDefinition, ApprovalStepDefinition, StepLimit}); common.exception(AgentContractException, EmptyAnswerException, ExpressionException, KnowledgeCallException, ProviderErrorMessage); common.exec(ExecContext (thread-local context), ExternalProcessRunner); common.expression(ContextResolver, DecisionText, PromptText); common.knowledge KnowledgeClient; common.loader(DefinitionFile, DefinitionText, YamlDefinitionLoader); common.project(4/2277: FrontendBuild, JdbcUrls, ProjectBuildService 1314, ProjectStore); common.registry(AgentRegistry 720, DefinitionReloader, McpServerRegistry, SkillRegistry, WorkFlowRegistry 1077); common.schema(JsonSchemaUtil, Picoschema); common.security(ApiKeyAuthFilter, CallerContext, ExecutionAccess, ExecutionAccessPolicy, ExecutionParticipant(s), RateLimitFilter, RequesterContext); common.session RedisChatMemoryRepository; common.webpage(HtmlScreenReader, ScriptIndex, WebBundleReader); improve.analysis(FailureStore, FailureTool); improve.bench(11/2875: BenchCheckBuild, BenchCheckSql, BenchConfigController, BenchConfigService, BenchRunController, BenchRunStore, BenchRunner 853, BenchScorer, BenchStore, EvalDb, PolicyResolver); improve.bench.check(CheckBuild, CheckContext, CheckEngine, CheckError, CheckHttp, CheckItem, CheckResult, CheckSql, JdkCheckHttp); runtime.agent(13/3547: AgentExecutor 1228, JsonAnswer, LlmCallGate, ReadHistory, RepeatCallGuardCallback, RepeatFailureGuardCallback, RereadGuardCallback, SkillTool, SubAgentTasks, SubAgentToolCallback, ToolCallBudgetCallback, ToolCallLog, UnknownToolGuard); runtime.definitionset(DefinitionSet, DefinitionSetStore, DefinitionSets); runtime.metrics(ExecutionMetricStore, ExecutionMetrics, GuardCounter); runtime.prompt EnginePrompt; runtime.replay(ReplayGate, ReplayRecordView, ReplaySandbox, ReplayService); runtime.step(AgentStepExecutor, ApprovalStepExecutor, RouterStepExecutor, StepOutcome, SupervisorStepExecutor, ToolStepExecutor); runtime.tool(SecretSource, StepRef, ToolCallCheck, ToolCallGate, ToolExecutor, ToolOutcome); runtime.workflow(StepEndListener, WorkFlowExecutor 846, WorkFlowThreadPools); runtime.workflow.execution(EngineInstance, StepHistoryEntry, WorkFlowContext, WorkFlowExecution, WorkFlowExecutionRecovery, WorkFlowExecutionStore 533); runtime.workflow.file(FileAccessRule, WorkFlowFileEntry, WorkFlowFileRecorder, WorkFlowFileStore); runtime.workflow.snapshot(FileChanges, StepSnapshotRecorder 922); sm.api(SmController), sm.assist(SmAssistService 866), sm.chat(SmChatService), sm.common(SmSettings, SmStore), sm.request(SmAttachmentService, SmContent, SmDocumentWriter, SmRequestService, SmStatus), sm.run(SmRunService), sm.security(SmAccessPolicy, SmApiGuardFilter, SmExecutionParticipants, SmUser), sm.split(SmPlan, SmSplitService); tools(ExternalProcessTool), tools.build(9/5026: BuildCheckTool, DdlCheckTool, FrontendBuildTool, JavaCompileTool, JspCompileTool, ScreenCheck, StaticCheckTool, TestServerService 1302, TestServerTool), tools.build.sandbox(SandboxArtifact, SandboxDdl, SandboxGuard, SandboxPaths), tools.build.testserver(RunLayer, TestDriverClient, TestDriverJar, TestServerRegistry, TestServerSlots, TomcatBase, WasCheck), tools.data(DataLogic, DataTool), tools.db(DbConnectionSetting, DbQueryTool, DbSqlGuard), tools.file(DocumentCheckTool, DocumentTool, EvidenceCheckTool, FileSetTool, FileTool 1963, LineDiff, MarkdownTemplate), tools.http HttpCallTool, tools.jenkins JenkinsTriggerBuildTool, tools.knowledge(ImpactCandidates, KnowledgeDocTool, KnowledgeFeatureTool, KnowledgeImpactTool, KnowledgeTool), tools.project ProjectRevisionTool, tools.python PythonExecTool, tools.sample DateTimeTool, tools.shell ShellExecTool, tools.sql SqlSyntaxTool, tools.system SystemTool.

Core runtime facts verified from source (paths under src/main/java/net/dstone/ai):

runtime/workflow/WorkFlowExecutor.java: fields L84-105 (DefinitionSets, Agent/Supervisor/Router/Tool/ApprovalStepExecutor, WorkFlowThreadPools, WorkFlowExecutionStore, List<StepEndListener>, StepSnapshotRecorder). run() L129; run(stepLimit) L149 & runStepWith L167 are test-only (WorkflowStepper). private run L183: definitionSets.bind(executionId) + ExecContext put; startTime into state L197; snapshot beginExecution at index 0; version-change warn L207; while loop: pause check L224-229 (executionStore.isPauseRequested → paused), maxIterations L234 (Constants.WorkFlow.DEFAULT_MAX_ITERATIONS), countLimit L249/L711 (uses DataLogic.countUp → limit.over), runForEach/runOne L261-264, exceptions → persistFailed immediately (no onFailure) L267-273, notifyStepEnded L276; pending → waitingApproval L282; WorkFlowContext.saveOutput L292; nextStepId L299/L774 (failure→onFailure or FAIL; routes→routes.get(route) else throw; next; sequential; END); noteDecision L308/L683 (LLM step success clears arrival; APPROVAL/SUPERVISOR record decision); setArrivedFrom L313; END→ return value = workflow.returnValue resolved or state copy L323-335; FAIL L336; save currentStep + advanceTo + update L343-347; finally notifyExecutionLeft(resumable if WAITING_APPROVAL/PAUSED), ExecContext remove, unbind L352-358. runForEach L442: forEach resolved list, CompletableFuture.supplyAsync on threadPools.forEachExecutor(), StepRef.iterationOfThread, history "stepNN[i]", save lists + records(item,input,result,error,success). call() L542 resolveInput→runSnapshotted→withCall; ExpressionException → failure outcome. runStep L623: exhaustive switch on sealed StepDefinition.

api/service/WorkFlowExecutionService.java: executeSync L88/97 (checkRoom→newExecution→insert→enqueue→future.get), submitAsync L125/134/155(set-pinned), checkRoom L167 (503), enqueue L191 (RejectedExecution: delete new row or mark FAILED), runQueued L211 (markStarted conditional update), decide L248 (status WAITING_APPROVAL else 409; resolve from execution's definition set; decision must be in approval.decisionRoutes() else 400; approved boolean → APPROVED/REJECTED; requireCommentOnReject; markQueued; recordApproval; update; enqueue; afterEnqueue re-reads from DB to avoid ConcurrentModificationException (2026-12-10 incident)), pause L304 (pauseQueued or requestPause), resume L322 + resumePoint L352 (PAUSED/FAILED only; find step by id not index; warnings), rewind L406 (clearState, clearLimitCounts, clearApproval, restoreArrival, setArrivedFrom(null,"rewind"), rewound(); deletes only files created by run; fileStore.deleteSteps), rewindPoint L473, pendingApproval L713, approvalMap L739, checkInput L911 (JsonSchemaUtil.validate), newExecution L931 (context via WorkFlowContext.create, setDefinitionSet).

runtime/agent/AgentExecutor.java: call L186/190 (maxAttempts from execution.onInvalidOutput=RETRY; retryNote with previous answer ≤20000 chars; checkRequiredTools "a|b" alternatives; checkRequiredWrites; salvage when execution.salvage; one extra retry for EmptyAnswerException), callWithMedia L248, callForSchema L298 (supervisor/router), stream L334 (string output only), toUserMessage L363, ask L387 (string → raw; else questionOf appends JSON schema instructions; convert; if fail and not cut off → reshape L472 one extra no-tool call with EnginePrompt.RESHAPE), salvage L521, textOf L573 (toolCallLimitExceeded and LENGTH/empty → exceptions), convert L619 (code fence, JsonAnswer.find, validate), buildSpec L662-846 order: model → ConfigProviders.clientOf(provider) → MessageChatMemoryAdvisor if conversationId → system = EnginePrompt.compose(engineRule, PromptText.render(prompt)+preloaded skills) → tools: availableTools (ConfigTool.toolCallbacks(caller, agent.toolNames)) + extraTools∩addable + Skill tool + budgeted wrappers (order inner→outer: RereadGuard → RepeatFailureGuard → RepeatCallGuard → ToolCallBudgetCallback) + sub-agent callbacks → ToolResultCompactionAdvisor (keep-result-chars) → ReasoningStripAdvisor → RedundantToolCallAdvisor → RunawayRetryAdvisor → AgentCallStatsAdvisor → LlmCallGateAdvisor → ConfigChatClient.requestOptions(provider, model, reasoning, temperature, timeout, maxTokens) → caller advisor placeholder (no-op lambda-like code at L832-843, no effect — complexity finding). subAgentCallbacks L1086 (depth 1, max-calls 10), skillsOf L1117, preloadedSkills L1135, newTasks L1165, backgroundPool L1179.

Step executors: AgentStepExecutor.run L50 (resolve agent from definition set; AgentContractException → failure); SupervisorStepExecutor L53 (JsonSchemaUtil.verdict {pass,reason}; fail→failure with output); RouterStepExecutor L51 (routeDecision schema of route names → routed); ToolStepExecutor L58 (ToolExecutor.call; {success:false} → failure; "실패:" prefix (Constants.Outcome.FAIL_PREFIX) → failure; routes by output.route or scalar); ApprovalStepExecutor L38 (no decision → waitingApproval; else clearApproval and routed(decision)). StepOutcome record(success,pending,input,output,error,route,durationMs,items).

runtime/tool: ToolExecutor.call L43 (configTool.findByName(caller,name) else IllegalStateException; CONTEXT_DIRECT_CALL; unwraps JSON string / MCP content list). ToolCallGate.invoke L99: ToolCallCheck beans → replay (ReplayGate.check if executionId starts "replay-") → ${secret:ref} resolution only for tools in dstone.ai.tool.secret.allowed-tools (browser_type,browser_fill_form), else error unless direct call → delegate.call → restore sandbox → mask secrets. StepRef record(executionId, stepId, iteration) with ThreadLocal iteration.

common/config/ConfigTool.java: @PostConstruct discover L98 (beans with @AiTool; stepOnly separated; MCP tools from ConfigMcp; every callback wrapped in LimitedToolCallback (maxResultChars default 60000; stepOnly unlimited); LimitedToolCallback detects cut-off JSON args, records files via WorkFlowFileRecorder, goes through ToolCallGate). toolCallbacks(caller, names) L197 excludes stepOnly; allowedToolNames(caller) from dstone.ai.tool.allowed-by-caller (no policy → all).

WorkFlowContext keys: input, state, definition{id,version}, currentStep, approvals{stepId:{decision,approver,comment}}, decisions[list], arrival, arrivedFrom{step,via}, limits. ContextResolver roots: input, state, arrival, decisions, forEach vars; `${path:default}`; no logic.

WorkFlowThreadPools: run pool fixed size max-running (default 8, yml 12) with LinkedBlockingQueue max-queued 50; forEach pool for-each-threads 8. WorkFlowExecutionRecovery: on ApplicationReadyEvent sweep + heartbeat 30s, stale 120s, sweep 60s → executionStore.failOrphans.
LlmCallGate: per-provider Semaphore (default 6; openai 10 in yml), acquire timeout 600s, 429 retries 3 with backoff 2000..30000ms, read-timeout retries 1 (LlmCallGateAdvisor ORDER 0).
ConfigProviders: SUPPORTED anthropic/openai/ollama; clientOf builds ChatClient with defaultAdvisors. ConfigChatClient adds LlmLoggerAdvisor at highest precedence; requestOptions sets openai timeout per call. RedisChatMemoryRepository: list per conversation with TTL (session max-messages 20, ttl 86400).

Definitions: DefinitionSets (@PostConstruct registerBoot; current/of(execution)/bind/unbind/forStep/get with LRU cache 20; build(changes) strict; publish; restore from DB; compile: extract files to ${APP_HOME}/LOGS/dstone-ai-engine/definition-sets/{setId} then SkillRegistry.check→AgentRegistry.check→WorkFlowRegistry.check; setId = first 16 hex of SHA-256 over sorted (path, content hash); 256KB per-file max; 7-day folder pruning). DefinitionReloader.apply(changes, write) checks all, writes atomically (temp+move), installs into registries, registerLive("DESIGNER"/"RELOAD"). YamlDefinitionLoader: location dstone.ai.definition.location (default file:${APP_CONF_DIR}/definitions); agents/skills = front matter + body; unknown keys fail with friendly message; `${ENV}` uppercase placeholders resolved. WorkFlowRegistry.check/validate (L158, L231), validateStepShape L461, checkAgentCall L564, checkStateUsed L744, checkReference L825. AgentRegistry.check L118, checkTools/RequiredTools/RequiredWrites/ToolPrerequisites/SubAgents/Skills.

Records: WorkFlowDefinition(id,version,description,allowedCallers,input,settings{checkpoint,maxIterations,onError,startTime{save,format}},state map,return,steps); receiversOf L152. AgentDefinition(id,version,role,description,model{provider,name,temperature,reasoning,maxTokens,softMaxTokens},prompt,input,output,tools{allowed},skills{allowed,preload},subAgents{agents,background},allowedCallers,execution{maxAttempts,timeoutSeconds,onInvalidOutput,maxToolCalls,requiredTools,requiredWrites,toolPrerequisites,salvage}). WorkFlowExecution record (executionId,workflowId,caller,sessionId,status,currentStepIndex,context,output,errorMessage,createdAt,updatedAt,requestedBy,definitionSetId), immutable transitions queue/started/queued/advanceTo/done/failed/waitingApproval/paused/rewound; conversationIdOf(step)= sessionId:stepId only if memory:true. Statuses: QUEUED/RUNNING/WAITING_APPROVAL/PAUSED/DONE/FAILED/CANCELLED (schema comment; verify CANCELLED usage in enum). Note: WorkFlowDefinition Settings has `checkpoint` and `onError` fields — check whether used (possible dead config).

Security: ApiKeyAuthFilter (@Order 1) shouldNotFilter if auth disabled or /actuator; console session user without key → CONSOLE_CALLER "dstone-ai-screen"; else X-API-Key lookup → CallerContext. RateLimitFilter (@Order 2) Redis INCR (note: `limit` stays 0 for callers without override — defaultLimit computed but apparently never assigned to `limit` (L105-113: `int limit = 0; if (resolved.containsKey(caller)) limit = ...; if (count > limit) reject`) → when ratelimit enabled, any caller without override is rejected on first request. THIS IS A LIKELY BUG to verify and report; also key = (caller != null ? caller : "anon:") + remoteAddr.). ExecutionAccess: policy (SmAccessPolicy) else owner check via RequesterContext.checkOwner (only for operate/download; read unrestricted without policy). RequesterContext: session user, else X-Dstone-User only if request passed API key (CallerContext set). ConsoleLoginFilter (dstone-common/src/main/java/net/dstone/common/web/console): filters only "/", "/console/**", "/ai/**" — `/api/**` NOT covered; /console/management/** admin only. SmApiGuardFilter restricts SM-only users from /api/ai/**.

Controllers & endpoints:
- ChatController /api/ai/chat: GET list agents; POST chat (L110: validate, resolve session, agentRegistry.resolve(caller), checkInput, checkTools, agentExecutor.call); POST /stream SSE.
- WorkFlowController /api/ai/workflow: GET, /overview, /{id}/steps, POST /{id}/execute (L134), /{id}/submit (L161), GET /status/{executionId} (L188).
- WorkFlowExecutionController /api/ai/workflow/executions: list L101, detail L153, decision L170, pause L199, resume L216, rewind GET L235/POST L253, files L270, files/content GET L286/POST L314, deliverable L334, deliverable/zip L350.
- DefinitionController /api/ai/definitions: catalog, GET /{kind}/{id}, POST /{kind}/check|save|delete|rename, /reload — NO admin check in controller (grep showed none).
- ProjectController /api/ai/projects: options, build (admin), build status/log, list, get, save (admin), delete (admin) — admin via RequesterContext.isAdmin.
- ReplayController /api/ai/replay: GET/POST /executions/{id}, GET/DELETE /jobs/{id}.
- SmController /console/sm (requests CRUD, messages, attachments, check, document, send, feedback, confirm-request, confirm, revise, reject, cancel, review-run, main-run, documents, assist, plan, split-draft).
- BenchConfigController & BenchRunController /console/management/improve (options, projects, tasks, groups, policies, workflow-settings, runs, resume, rescore, stop, analyze, judge, failures, base-check).

DB schema (sqlmap under resources/sqlmap/{workflow,sm,project,definitionset,metrics,improve}; schema/01..10): AI_WORKFLOW_EXECUTION (incl. PAUSE_REQUESTED, REQUESTED_BY, OWNER_INSTANCE, HEARTBEAT_AT, DEFINITION_SET_ID, CONTEXT_JSON jsonb, RESULT_TEXT), AI_WORKFLOW_EXECUTION_STEP_HISTORY (ARRIVED_FROM/VIA), AI_WORKFLOW_EXECUTION_FILE, AI_WORKFLOW_EXECUTION_METRIC, AI_DEFINITION_TEXT/SET/SET_FILE, AI_SM_{REQUEST,PLAN,MESSAGE,ASSIST_MESSAGE,ATTACHMENT,FEEDBACK,RUN,HISTORY}, AI_BENCH_{PROJECT,TASK,CHECK_GROUP,CHECK,POLICY,WORKFLOW,RUN,RUN_TASK,CHECK_RESULT}, AI_IMPROVE_{CATEGORY,FAILURE}, ai_management_{user,group,group_user,auth,group_auth,menu,auth_menu,project,project_db,project_group,project_revision}. Schema scripts run manually.

Tools (@Tool methods; * = @ReplaySafe): FailureTool(stepOnly): collectFailure, saveFailure; BuildCheckTool(stepOnly): checkBuild; DdlCheckTool(stepOnly): checkDdlApplied*; FrontendBuildTool: buildFrontend; JavaCompileTool: compileJava*; JspCompileTool: compileJsp*; StaticCheckTool: checkDocuments*, checkSources*; TestServerTool: startTestServer, stopTestServer, getTestAccount; DataTool(stepOnly): filterList*, containsValue*, routeValue*, countUp*, mergeByKey*, checkData*; DbQueryTool: dbListConnections*, dbListTables*, dbDescribeTable*, dbQuery*; DocumentCheckTool: compareIdsInFiles*, checkTextsInFiles*, diffFiles*; DocumentTool(stepOnly): writeJson*, readJson*, renderTemplate*, readMarkdownTable*; EvidenceCheckTool(stepOnly): checkEvidence*; FileSetTool(stepOnly): readFiles*, copyFiles*, readItemFiles*, fileChanges*; FileTool: readFileListAll*, searchInFiles*, readFile*, readFileLines*, readMarkdownSection*, readFileTail*, deleteWorkFile*, deleteFile*, deleteDir*, writeFile*, appendFile*, replaceInFile*, editFileTexts*, copyFileWithReplace*, editFileLines*, isFileExist*; HttpCallTool: httpGet; JenkinsTriggerBuildTool: triggerBuild; KnowledgeDocTool: knowledgeListDocs/SearchDocs/GetChunks*; KnowledgeFeatureTool: knowledgeFeatureCode*; KnowledgeImpactTool(stepOnly): knowledgeImpactAll*, knowledgeCheckTargets*; KnowledgeTool: knowledgeListProjects/Search/FindMethods/Callers/Callees/TableUsage/Impact/Datasources*; ProjectRevisionTool(stepOnly): resolveProjectRevision; PythonExecTool: runPythonScript; DateTimeTool: getCurrentDateTime*, getToDate*; ShellExecTool: runShellScript; SqlSyntaxTool: validateSqlSyntax*; SystemTool: getSystemProperty*.

Workflows (conf/definitions/workflows): sm/sm-workflow.yml (91 steps; input = absolute folder path containing 00.request.md; main path: step01 read request → step02 project id → step120 → step59 resolveProjectRevision → step80 carry over → step85 → step03 requirement analyze (sm-requirement-analyze-agent) → step88 writeJson → step89 checkData (step91 fix, limit 1) → step92 render → step93/94 → step04 → step05 SUPERVISOR (fail→step06 APPROVAL) → step07.. → step08 impact analyze → step108 → step78/79 feature code → step98/104 targets → step99 knowledgeImpactAll → step100 judge (forEach candidates) → step101-103 → step09 APPROVAL (routes 승인(설계진행)/영향도 수정/영향도 재분석/요구사항 수정/중지) → step10,46,48,49,11 → step12 architect → step113 → step50 checkDocuments → step13 APPROVAL design (승인(개발진행, 서버 검증)/(기본 검증)/설계 수정/...) → step14 readFiles → step16 deleteDir → step63,65,71,72,70 → step17 developer → step66 fileChanges → step54/57 → step18 checkBuild → step53 checkSources → step86 → step28 → step60 checkDdlApplied → step43/64 verification level → step41/40 → step29 startTestServer → step35 verifier → step62 → step36 → step32/34 auto-fix (limit 2) → step73/74 change review (basic verification) → step76/77 → step19 APPROVAL 개발완료 (승인(완료)→END, 재개발..., 설계 수정, 실패). Note step ids are non-sequential (stepNN with numeric name prefixes). Also improve/improve-failure-analysis.yml (collectFailure → improve-failure-analyst-agent → checkEvidence → saveFailure), sample/* (≈22: basic-echo, model-override, provider-override, skill, subagent-background, subagent-delegate, tool-calling, approval-pause-resume, approval-routes-loop, foreach-parallel, loop-retry-until-valid, router-multiway, step-limit, structured-output-chain, supervisor-verdict-gate, tool-chain-basic (no LLM cost), tool-edit-report, tool-gated-external), test/test-workflow.yml. Agents under agents/{common,improve,sample,sm,test}; skills under skills/{improve,sample,sm,projects}; mcp/common/browser.yml.
Note: test-workflow.yml step02 refers to agent 'test-supervisor-agent' but the agents/test folder listing showed only input-check-agent.md and test-step02-agent.md — check whether test-step02-agent has id test-supervisor-agent.

SM flow: SmStatus DRAFT→REVIEW⇄FEEDBACK→CONFIRM_WAIT→CONFIRMED→DESIGN→DEVELOP→DONE (also REJECTED, CANCELED). SmRunService.start L231: writeDocument(00.request.md) → carryOver previous docs → workFlowRegistry.resolve(settings.workflowId) → executionService.submitAsync(input=folder path, caller CONSOLE_CALLER) → AI_SM_RUN insert. startReview L100 (REVIEW runs, never approve into design), startMain L207, sync L373 maps execution state to request status, workFolderOf L285. SmAccessPolicy implements ExecutionAccessPolicy (covers executions linked in AI_SM_RUN). SM settings under dstone.ai.sm.* in application.yml.

Other areas: ReplayService (detail L196, start L417, runJob L473, only @ReplaySafe tools via ReplayGate, sandbox copy); WorkFlowFileRecorder; BenchRunner (start L172, startBaseRevisionCheck, resume, analyzeFailure L244, rescore L278, runRound L415, follow L533, decide via approval policy L583; single thread sequential); TestServerService (startServer L198, stopServer, stepEnded/executionLeft implement StepEndListener, launch L365, reap L796; slots, DB rollback via test driver jar).

application.yml (conf/application.yml) highlights: port 8081, cookie DSTONE_AI_SESSION 120m, datasource dstone_ai (ENC password — never copy secrets into docs), excludes Spring Security + Rabbit/Kafka autoconfig, spring.ai.model.chat=openai, max-total-tool-calls 300; dstone.ai.definition.edit-enabled=true; workflow.file.edit-enabled=true; snapshot enabled, replay enabled; pool max-running 12; security.auth.enabled=false, ratelimit.enabled=false; test.llmcall=true; knowledge base-url; db.max-rows 100; file limits.

env.properties key names (values not read): APP_HOME APP_NAME APP_CONF_DIR REDIS_HOST REDIS_PORT DB_HOST DB_PORT KNOWLEDGE_HOST KNOWLEDGE_PORT MCP_STDIO_COMMAND_PREFIX AI_ENGINE_PUBLIC_URL KNOWLEDGE_PUBLIC_URL PLAYWRIGHT_* TEST_SERVER_* PROJECT_BUILD_SCRIPT TOMCAT_HOME_* JAVA_HOME_* (no passwords among keys). DstoneAiEngineApplication.setSysProperties L66 loads env{-profile}.properties from CLASSPATH (ClassLoader.getResource) and logs every key[value] L99.

Tests (src/test/java/net/dstone/ai): support/{ScriptedChatModel, WorkflowTestBase, WorkflowStepper, InMemoryExecutionStore etc., TestEngineConfig, TestChatProviders}; definition/{DefinitionBootTest, DefinitionReloadTest, SkillSelectTest}; workflow/{execution/{PauseResume,Rewind,File}, replay/StepReplayTest, sample/*, sm/{WorkFlowTest, SmVerifyLoopTest, SmKeepFixesTest, RequiredToolsTest, SmChangeReviewTest, SmStaticCheckTest, SmCompileCheckTest, SmDecisionFlowTest, SmImpactJudgeTest, SmDeliverableTest}}; runtime/agent/* (guards, LlmCallGate, JsonAnswer...), runtime/definitionset/*, runtime/tool/ToolCallGateSecretTest, tools/*, improve/bench/*, common/*, sm/*.

4. Errors and fixes:
- AgentExecutor Read was truncated at line 725 → read lines 726-1228 separately.
- Some Bash outputs were too large and persisted → read the saved file with Read.
No user corrections so far. The system once asked to give a brief progress note after long silence; I did.

5. Problem Solving:
Candidate findings for 11-code-complexity-report / troubleshooting (verify before stating):
- `/api/**` unauthenticated when dstone.ai.security.auth.enabled=false (default in yml) since ConsoleLoginFilter doesn't cover /api/**; DefinitionController save/delete has no admin check and edit-enabled=true; combined with powerful tools → High/Critical for network-exposed deployments (confirmed by code: filter paths + no isAdmin in DefinitionController; verify DefinitionService/ DefinitionController for any check, lines ~91-135, and the `e.isForbidden()` cases).
- RateLimitFilter defaultLimit never applied (L75 computed, L105-113 `limit=0` unless override) → verify by rereading; likely bug.
- SystemTool.getSystemProperty is an LLM-callable, @ReplaySafe, non-stepOnly tool exposing any system property; used only by agents/test/input-check-agent; exposed to agents with tools "*".
- Startup logs all env property values (DstoneAiEngineApplication L99).
- AgentExecutor size (1228 lines), buildSpec with 12 parameters, call() 9 params; dead no-op advisor block L832-843; step-type switch repetition across StepDefinition helper methods; 8 positional-field WorkFlowExecution copy constructors; large classes (FileTool 1963, ProjectBuildService 1314, TestServerService 1302, WorkFlowRegistry 1077); WorkFlowExecutionService does file deletion + label rendering; WorkFlowExecutor imports tools.data.DataLogic (runtime→tools dependency); check for package cycles using inv.json (e.g., common.config ↔ runtime.*, common.registry ↔ runtime.definitionset); Settings.checkpoint/onError possibly unused (grep); WorkFlowExecutor catch-rethrow `catch (Exception e) {throw e;}` L350; api.service holds domain logic used by sm.
Keep docs application-agnostic (product hygiene: no testApp etc. specifics).

6. All user messages:
- Single user message: "dstone-ai-engine 솔루션의 문서화를 아래의 가이드대로 아웃풋 디렉토리에 만들어줘. <아웃풋 디렉토리> /app/dstone/docs/99.dstone-ai-engine <가이드> # Claude Code 작업 지시서: AI Source Understanding & Knowledge Documentation ... [full guide summarized in section 1]" (pasted content id f61e).

Standing constraints (from CLAUDE.md / memory / system):
- Respond in Korean for every user-facing message (HARD RULE), including progress notes and final report.
- Korean writing policy: follow humanizer skill (invoked already this session): natural Korean, no translationese, concise; don't alter code/identifiers.
- Work only in /app/dstone (never D: clone). Do not modify existing source/project files; only create docs in output dir (and temp files in scratchpad).
- Never include secrets (passwords, keys, ENC values) in docs; "Jasypt ... never log a password". "You must treat information you learn about the user and their project as private."; don't send project info to external services; don't publish artifacts (local HTML files requested).
- Do not spawn agents unless the user asks.
- Commit only if the user asks. If committing, end message with "Co-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>".
- No circled digits (①②③) — use "(1)" or "패턴 1".
- When referring to workflow steps to the user, use step name rather than bare id; refer to ai-engine agents with role name + id.
- Product hygiene: only refined, application-agnostic content in repo; samples only in /app/dstone/temp/.
- CLAUDE.md: keep CLAUDE.md short; docs folder changes — check whether other docs need updates (maybe mention, docs/README.md index could list 99 folder but guide says not to affect existing files — don't edit).
- docs/temp is git-managed but volatile; output dir docs/99.dstone-ai-engine is not temp.
- Today's date 2026-12-13.
- Don't use lambdas if writing Java (not applicable).
- Run Python on untrusted files with -I (used).

7. Pending Tasks:
- Finish remaining analysis (small gaps): verify RateLimitFilter bug, package cycles via inv.json, WorkFlowExecutionStore methods/sql, KnowledgeClient, ConfigMcp/McpServerSessions, SkillTool/SubAgentToolCallback, guard callbacks, StepSnapshotRecorder, DefinitionService, SmRequestService/SmChatService/SmAssistService, BenchRunner/TestServerService overview, log locations (conf/log4j2.xml, ConfigCallLog), test support (ScriptedChatModel/WorkflowTestBase) for scenario inputs, sample workflow YAML for real data examples, static UI JS → API mapping (briefly).
- Write 12 HTML files + assets (mermaid.min.js, highlight.min.js, css, shared style/nav JS with search) in /app/dstone/docs/99.dstone-ai-engine, offline-capable.
- Verify: all mentioned classes/methods/paths exist (scripted check against inv.json/source), line numbers correct, internal links resolve, Mermaid diagrams parse (try rendering/validating with node or headless browser), no external URLs/CDN, no secrets, no app-specific content.
- Final Korean report with items from guide section 9.

8. Current Work:
Analysis phase (guide STEP 1–3 reading), no documents written yet; output directory still empty; no existing files modified (only scratchpad files inv.py, inv.json, show.py created). Last user-facing text before tools: told the user I was reading table structures, SM business flow, test server/replay/bench areas. Last commands checked authorization: confirmed ConsoleLoginFilter covers only "/", "/console/**", "/ai/**"; ProjectController has isAdmin checks; DefinitionController grep shows no admin checks; FileTool.writeFile (L704-711) writes any absolute path given (no root restriction seen in the grep — verify in FileTool before claiming).

9. Optional Next Step:
Continue the analysis gaps (first verify the RateLimitFilter defaultLimit issue and FileTool path restriction, compute package dependency cycles from inv.json), then write the documents. Per the guide: "작업은 실제 프로젝트를 충분히 탐색하고 분석한 후 진행한다. 분석이 끝나기 전에 문서부터 작성하지 않는다. 기존 프로젝트 파일과 개발 코드에는 영향을 주지 않는다." Start writing with shared assets (CSS/nav/search JS, copied mermaid/highlight libs), ideally via a Python generator script in the scratchpad that pulls class tables/line numbers from inv.json so references are accurate, then 04.execution-flow.html as the most important document, then the others, then run verification checks.

If you need specific details from before compaction (like exact code snippets, error messages, or content you generated), read the full transcript at: /home/jysn007/.claude/projects/-app-dstone/a466affe-95c1-4b54-b5cd-7a2b0f87a065.jsonl
Continue the conversation from where it left off without asking the user any further questions. Resume directly — do not acknowledge the summary, do not recap what was happening, do not preface with "I'll continue" or similar. Pick up the last task as if the break never happened.

The messages after this summary are the most recent messages from before compaction, kept verbatim. The summary was written without seeing them, so something it says has not happened yet may already have happened in them.

---

## 답변

문서 생성기가 준비됐습니다. 가장 중요한 04장(실행 흐름)부터 쓰기 위해 핵심 메소드를 다시 확인하겠습니다.

---

## 답변

실행 흐름 확인을 마쳤고, 확인한 코드를 바탕으로 04장(실행 흐름)을 쓰고 있습니다.

---

## 답변

00–04장은 만들었고, 지금 05~07장(데이터 흐름, 핵심 개념, 설계 결정)을 쓰고 있습니다.

---

## 답변

08·09장까지 만들었고, 10장(변경 영향도)과 11장(복잡도 진단)을 쓰고 있습니다.

---

## 답변

문서 12개를 모두 만들었고, 지금 그림이 제대로 그려지는지와 링크가 깨지지 않았는지 브라우저로 검사하고 있습니다.

---

## 질문

[Image: original 1440x3400, displayed at 1091x2576. Multiply coordinates by 1.32 to map to original image.]

---

## 답변

검사를 마쳤습니다. 마지막으로 표현 하나를 확정하고, 비밀값이나 특정 앱 이름이 섞이지 않았는지 확인합니다.

---

## 답변

`/app/dstone/docs/99.dstone-ai-engine`에 문서 12개를 만들었습니다. `00.index.html`을 브라우저로 열면 되고, 인터넷 없이도 열립니다. 가이드의 `docs/code-understanding/` 대신 말씀하신 폴더를 썼고, 기존 소스는 고치지 않았으며 커밋하지 않았습니다.

헤드리스 브라우저에서 확인하니 그림은 모두 그려지고 깨진 링크는 없었습니다. 문서가 링크한 클래스와 메소드는 소스와 대조했습니다. 설명 문장까지 모두 다시 대조한 것은 아닙니다.

**1. 분석 규모**
main Java 파일 258개(약 5만 6천 줄), 테스트 파일 112개입니다. 모든 클래스를 정독하지는 않았습니다. 핵심 실행 경로는 직접 읽었고, 나머지는 Javadoc과 참조 분석으로 정리했습니다.

**2. 분석한 핵심 기능**
기동, Workflow 실행, Agent 호출, Tool 호출, 승인·재개·되감기, Chat, 정의 편집, SM 업무 요청, step 재현테스트, 반복 평가, 테스트 서버 11개입니다.

**3. 확인한 구조**
순서는 Java가 정하고 판단만 LLM이 합니다(Workflow → Step → Agent → Tool). 엔진 쪽 패키지는 `sm`과 `improve`를 참조하지 않아 업무 화면과 평가를 떼어 낼 수 있습니다.

**4. 발견한 문제** (코드를 읽고 확인한 것이며, 실행해서 재현하지는 않았습니다)

| 우선순위 | 문제 |
|---|---|
| Critical | 지금 설정은 API Key 인증이 꺼져 있고 `/api/**`에 로그인 검사가 없습니다. 정의 저장 API에는 관리자 확인도 없습니다. 망에 노출된 서버라면 누구나 정의를 바꾸고 실행할 수 있습니다. |
| High | 호출 한도(`ratelimit.enabled`)를 켜면 `overrides`에 없는 caller는 첫 요청부터 429를 받습니다. 기본 한도를 읽고도 적용하지 않습니다(`RateLimitFilter`의 `doFilterInternal`). |
| High | `FileTool`의 `writeFile`, `deleteFile`, `deleteDir`은 아무 절대경로나 받습니다. |
| Medium | 순환 의존, 큰 클래스(`AgentExecutor` 1,228줄), `ExecContext`의 동기화 없는 전역 Map, 기동 로그에 환경 값 전부 출력 |

**5. 얕게 다룬 영역**
화면 JavaScript, `tools.build`의 컴파일·정적 검사 내부, `sm.assist`와 `sm.split`, 평가 채점 세부는 역할 수준으로만 적었습니다. 핵심 흐름에서 벗어나는 부분입니다. `sm-workflow`의 step별 설명은 기존 `docs/05.dstone-ai-engine` 문서에 있어 큰 흐름만 그렸습니다.

**6. 더 확인할 것**
- 실행 이력, 지표, LLM 로그를 지우는 기능은 찾지 못했습니다.
- 순환 의존 목록은 스크립트로 뽑은 것이라 일부는 타입 이름만 참조한 것일 수 있습니다.
- `conf/application.yml`의 `dstone.ai.test.llmcall`이 `true`입니다. 그대로 테스트를 돌리면 실제 LLM을 호출해 비용이 듭니다.

**7. 개선 제안**
`RateLimitFilter` 수정이 가장 간단하고 효과가 분명합니다. 그다음은 배포 기본값에서 인증을 켜고 정의 편집 API에 관리자 확인을 넣는 것, 파일 Tool에 허용 폴더를 두는 것 순서를 권합니다.

문서의 줄 번호는 오늘 소스 기준이라 코드가 바뀌면 어긋납니다. 그때는 메소드 이름으로 찾으시면 됩니다.
