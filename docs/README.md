# Dstone Framework — 문서 인덱스

## 목차

- [1. 프로젝트 개요](#1-프로젝트-개요)
  - [1.1 모듈 구성](#11-모듈-구성)
  - [1.2 모듈 의존 관계](#12-모듈-의존-관계)
  - [1.3 빠른 참조](#13-빠른-참조)
  - [1.4 빌드 순서](#14-빌드-순서)
- [2. 문서 목록](#2-문서-목록)
  - [2.1 처음 보는 순서](#21-처음-보는-순서)
  - [2.2 모듈별 문서](#22-모듈별-문서)
  - [2.3 개발 환경 / 인프라](#23-개발-환경--인프라-00project)
  - [2.4 다이어그램과 데이터 파일](#24-다이어그램과-데이터-파일)
- [3. 공통 아키텍처 패턴](#3-공통-아키텍처-패턴)
  - [3.1 설정 분리 구조](#31-설정-분리-구조)
  - [3.2 보안 (Jasypt 암호화)](#32-보안-jasypt-암호화)
  - [3.3 데이터베이스 (HikariCP + MyBatis + log4jdbc)](#33-데이터베이스-hikaricp--mybatis--log4jdbc)
  - [3.4 Spring Security 설정 방식](#34-spring-security-설정-방식)
- [4. 인프라 요구 사항](#4-인프라-요구-사항)
- [5. 클라우드 아키텍처 시뮬레이션](#5-클라우드-아키텍처-시뮬레이션)

이 디렉터리(`docs/`, 리포지토리 루트)가 dstone 프로젝트의 **단일 문서 저장소**다. 앞으로 새로 작성하거나 갱신하는 문서는 모두 여기에 둔다 (`dstone-boot/docs/`, `dstone-batch/docs/` 같은 모듈별 `docs/` 디렉터리는 더 이상 사용하지 않는다).

## 1. 프로젝트 개요

**dstone**은 Java 21 / Spring Boot 4.1(Spring Framework 7) 기반의 멀티모듈 엔터프라이즈 프레임워크다. 웹 애플리케이션 개발(`dstone-boot`), 대용량 배치 처리(`dstone-batch`), 배치 잡 운영 관리(`dstone-batchadmin`), Spring AI 기반 AI/MLOps 서빙(`dstone-ai-engine`)에 필요한 공통 기반(`dstone-common`)을 통합 제공한다.

- **Group ID:** `net.dstone`
- **Version:** `1.0.0-SNAPSHOT`
- **Java:** 21
- **Spring Boot:** 4.1.x (Spring Framework 7)
- **빌드 도구:** Maven (멀티모듈 POM)

### 1.1 모듈 구성

```
dstone/                         (루트 POM)
├── dstone-common/              공통 기반 라이브러리 (JAR)
├── dstone-boot/                웹 애플리케이션 프레임워크 (WAR) — kind(K8s)에 Pod로 배포
├── dstone-batch/                배치 처리 프레임워크 (JAR) — VM 스타일(bin/*.sh)로 운영
├── dstone-batchadmin/           배치 잡 관리 웹 애플리케이션 (WAR) — VM 스타일(bin/*.sh)로 운영
├── dstone-ai-engine/            Spring AI 기반 AI/MLOps 코어 엔진 (JAR) — kind(K8s)에 Pod로 배포(아직 미배포)
└── dstone-knowledge/            Java 정적 분석 · Knowledge Graph · RAG 데이터 생성 (JAR) — VM 스타일(bin/*.sh)로 운영
```

### 1.2 모듈 의존 관계

```
dstone-boot       ──┐
dstone-batch      ──┼──▶  dstone-common
dstone-batchadmin ──┤
dstone-ai-engine  ──┤
dstone-knowledge  ──┘
```

`dstone-common`은 독립 라이브러리로 나머지 다섯 모듈 모두에 포함된다. `dstone-batchadmin`은 `dstone-batch` 서버 인스턴스를 REST로 원격 제어할 뿐, 컴파일 의존성은 없다.

### 1.3 빠른 참조

| 모듈 | 포트 | Main Class | Packaging |
|---|---|---|---|
| dstone-boot | 7081 | `net.dstone.boot.DstoneBootApplication` | WAR |
| dstone-batch | 6081 | `net.dstone.batch.common.DstoneBatchApplication` | JAR |
| dstone-batchadmin | 5081 | `net.dstone.batchadmin.DstoneBatchAdminApplication` | WAR |
| dstone-ai-engine | 8081 | `net.dstone.ai.DstoneAiEngineApplication` | JAR |
| dstone-knowledge | 4081 | `net.dstone.knowledge.DstoneKnowledgeApplication` | JAR |

### 1.4 빌드 순서

```bash
# 1. 공통 라이브러리 먼저 설치 (다른 모듈이 의존)
cd dstone-common && mvn clean install

# 2. 각 모듈 빌드
cd dstone-boot && mvn clean package        # WAR
cd dstone-batch && mvn clean package       # JAR
cd dstone-batchadmin && mvn clean package  # WAR
cd dstone-ai-engine && mvn clean package   # JAR
cd dstone-knowledge && mvn clean package   # JAR

# 또는 루트에서 전체 빌드
mvn clean install
```

빌드 명령/산출물, VM 스타일(`bin/*.sh`) 및 컨테이너(kind) 배포, Jenkins CI/CD 파이프라인을 종합 정리한 문서는 [02.build.md](00.project/02.build.md) 참고.

## 2. 문서 목록

문서는 모듈마다 `NN.모듈명/` 폴더에 두고, 모듈과 상관없는 문서는 `00.project/`에 둔다. 모듈 폴더의 번호는 위 1.1 모듈 구성 순서와 같다. 폴더 안의 그림은 `images/`, 데이터 파일은 `data/`에 그 문서와 함께 둔다.

```
docs/
├── README.md                     이 문서 (전체 색인)
├── 00.project/                   모듈과 무관한 문서
│   ├── 01.environment.md         개발 환경, 설치 소프트웨어 목록
│   ├── 02.build.md               빌드, 배포, CI/CD
│   ├── 03.cloud-architecture.md  클라우드 구조 모사 설계
│   ├── software/                 소프트웨어별 설치 가이드
│   ├── images/                   Jenkins 파이프라인 그림
│   └── data/                     RabbitMQ 설정, WSL 설치 목록
├── 01.dstone-common/
├── 02.dstone-boot/               (+ SAGA 샘플 문서와 그림)
├── 03.dstone-batch/              (+ Postman 컬렉션)
├── 04.dstone-batchadmin/
├── 05.dstone-ai-engine/          (이해 가이드 HTML 00~14, Postman 컬렉션)
├── 06.dstone-knowledge/          (이해 가이드 HTML + RAG, 규칙 길잡이, 시드 데이터)
└── temp/                         작업 중 자료 (git 관리, 언제든 지워질 수 있음)
```

> 새 문서는 해당 폴더에 둔다. 새 모듈이 생기면 다음 번호의 폴더를 만들고 아래 표에 행을 추가한다. `CLAUDE.md`, `.claude/`, 각 모듈의 `conf/*`나 코드 주석이 `docs/` 경로를 직접 적어 두므로, 문서를 옮기거나 이름을 바꿀 때는 그곳도 함께 고친다.

### 2.1 처음 보는 순서

- **처음 이 프로젝트를 받았다면**: [환경](00.project/01.environment.md)에서 설치 목록을 보고, 필요한 [software/](00.project/software/) 문서를 따라 로컬 환경을 만든다.
- **특정 모듈의 기능과 API가 궁금하다면**: 아래 2.2의 모듈 문서로 바로 간다.
- **빌드, 배포, CI/CD가 궁금하다면**: [빌드](00.project/02.build.md)에서 명령과 산출물을 보고, 왜 그렇게 설계했는지는 [클라우드 구조](00.project/03.cloud-architecture.md)에서 본다.

### 2.2 모듈별 문서

| 문서 | 내용 |
|---|---|
| [01.dstone-common/dstone-common.md](01.dstone-common/dstone-common.md) | 공통 유틸리티, 설정, 보안, 환경 변수 |
| [02.dstone-boot/dstone-boot.md](02.dstone-boot/dstone-boot.md) | 웹 애플리케이션 프레임워크, 소스 코드 분석기, `dstone-ai-engine` 연동 채팅/RAG 문서업로드 화면 |
| [02.dstone-boot/dstone-saga.md](02.dstone-boot/dstone-saga.md) | boot의 SAGA + Outbox 샘플 기능 전체 실행 흐름(기동 초기화 → 사가 시작 → Outbox 릴레이 → Kafka 컨슈머 → 종결/보상) |
| [03.dstone-batch/dstone-batch.md](03.dstone-batch/dstone-batch.md) | Spring Batch 기반 배치 잡 개발 프레임워크 |
| [04.dstone-batchadmin/dstone-batchadmin.md](04.dstone-batchadmin/dstone-batchadmin.md) | 배치 잡 관리(모니터링·스케줄링·원격제어) 웹 애플리케이션 |
| [05.dstone-ai-engine/00.index.html](05.dstone-ai-engine/00.index.html) | `dstone-ai-engine` 이해 가이드의 첫 화면. 01~11은 시스템 개요, 아키텍처·패키지 맵, 실행·데이터 흐름, 설계 결정, 확장·장애 분석·변경 영향도 |
| [05.dstone-ai-engine/12.definition-api-operations.html](05.dstone-ai-engine/12.definition-api-operations.html) | 엔진 레퍼런스 — Workflow→Step→Agent→Tool, 정의 파일 키와 템플릿, API, `application.yml`, 운영 |
| [05.dstone-ai-engine/13.workflow-run-path.html](05.dstone-ai-engine/13.workflow-run-path.html) | Workflow 한 번이 지나가는 길 — [실행]부터 종료까지 요청이 지나는 클래스와 순서 |
| [05.dstone-ai-engine/14.class-method-reference.html](05.dstone-ai-engine/14.class-method-reference.html) | 클래스·메소드 사전과 업무·기능 설명서 |
| [05.dstone-ai-engine/Z01.dstone-ai-engine-sm-workflow.html](05.dstone-ai-engine/Z01.dstone-ai-engine-sm-workflow.html) | `sm-workflow` 개발자 가이드 — 구간별 step, 승인 선택지, 되풀이 한도, state 사전, 서버 코드 경로(`docs/zz.script/dstone-ai-engine/gen12.py`로 생성) |
| [05.dstone-ai-engine/Z02.dstone-ai-engine-finding-remediation-workflow.html](05.dstone-ai-engine/Z02.dstone-ai-engine-finding-remediation-workflow.html) | `finding-remediation-workflow` 개발자 가이드 — 구간별 step, 처리 갈래, 승인 선택지, 되풀이 한도, state·Tool 사전, 서버 코드 경로(`docs/zz.script/dstone-ai-engine/genz02.py`로 생성) |
| [06.dstone-knowledge/00.index.html](06.dstone-knowledge/00.index.html) | 이해 가이드 00~11 (HTML, 오프라인). 구조, 실행 흐름, 데이터 흐름, 확장·장애·변경 영향도, 복잡도 진단 |
| [06.dstone-knowledge/dstone-knowledge.md](06.dstone-knowledge/dstone-knowledge.md) | Java 애플리케이션 정적 분석 · Knowledge Graph · RAG 데이터 생성 모듈 (0절에 그림으로 보는 안내) |
| [06.dstone-knowledge/dstone-knowledge-rag.md](06.dstone-knowledge/dstone-knowledge-rag.md) | RAG: 문서 업로드·소스 분석 → 청킹 → 임베딩 → 검색 한 바퀴, 검색 화면 |
| [06.dstone-knowledge/dstone-knowledge-rules.md](06.dstone-knowledge/dstone-knowledge-rules.md) | 규칙(conf/rules): 규칙마다 소스 → 처리기 → 테이블 → 조회 → 화면 루트, 규칙 추가 작업 길잡이 |

### 2.3 개발 환경 / 인프라 (`00.project/`)

| 문서 | 내용 |
|---|---|
| [00.project/01.environment.md](00.project/01.environment.md) | WSL 개발 환경에 설치된 전체 소프트웨어 목록, 시작/정지 스크립트 운용, WSL export/import로 환경을 다른 PC로 옮기는 절차 |
| [00.project/02.build.md](00.project/02.build.md) | 빌드 명령, 산출물, VM 스타일/컨테이너 배포, CI/CD 파이프라인 종합 |
| [00.project/03.cloud-architecture.md](00.project/03.cloud-architecture.md) | dstone을 클라우드 아키텍처와 비슷하게 운용하기 위한 설계(쿠버네티스 배포, VM 스타일 운영, CI/CD) |

`00.project/software/`에는 [환경 문서 2절](00.project/01.environment.md#2-목록) 표에 나열된 소프트웨어별 설치·설정 문서가 있다. 파일명 번호는 설치 순서다.

| 문서 | 내용 |
|---|---|
| [01.jdk.md](00.project/software/01.jdk.md) | OpenJDK 21 설치 |
| [02.maven.md](00.project/software/02.maven.md) | Apache Maven 설치 |
| [03.git.md](00.project/software/03.git.md) | Git 설치 |
| [04.mysql.md](00.project/software/04.mysql.md) | MySQL Server 설치·계정/스키마 구성·서비스 시작/정지 |
| [05.postgresql.md](00.project/software/05.postgresql.md) | PostgreSQL 설치(+ pgvector) |
| [06.redis.md](00.project/software/06.redis.md) | Redis 설치·서비스 시작/정지 |
| [07.rabbitmq.md](00.project/software/07.rabbitmq.md) | RabbitMQ 설치·dstone용 vhost/사용자/큐/익스체인지 구성·서비스 시작/정지 |
| [08.kafka.md](00.project/software/08.kafka.md) | Apache Kafka(KRaft 모드) 설치·리스너 구성·서비스 시작/정지 |
| [09.kafbat-ui.md](00.project/software/09.kafbat-ui.md) | Kafka 관리 콘솔(Kafbat UI) 설치 |
| [10.docker.md](00.project/software/10.docker.md) | Docker CE + Compose plugin 설치·서비스 시작/정지 |
| [11.kubernetes.md](00.project/software/11.kubernetes.md) | kubectl + kind(로컬 K8s) 설치·클러스터/로컬 레지스트리 시작·정지 |
| [12.jenkins.md](00.project/software/12.jenkins.md) | Jenkins 설치·서비스 시작/정지 |
| [13.nodejs.md](00.project/software/13.nodejs.md) | Node.js + npm 설치 |
| [14.ollama.md](00.project/software/14.ollama.md) | Ollama(로컬 LLM/임베딩 런타임) 설치·RAG 임베딩(`bge-m3`) 연동·서비스 시작/정지 |
| [15.ollama-webui-lite.md](00.project/software/15.ollama-webui-lite.md) | Ollama 관리 콘솔 설치·CORS/IPv6 연동 이슈 해결 |
| [16.playwright-mcp.md](00.project/software/16.playwright-mcp.md) | Playwright MCP 설치 |
| [17.tomcat.md](00.project/software/17.tomcat.md) | Tomcat 설치 |

### 2.4 다이어그램과 데이터 파일

폴더별 `images/`의 SVG는 문서 본문에 삽입되므로 문서와 함께 보는 것을 권한다.

| 파일 | 소속 문서 | 내용 |
|---|---|---|
| [00.project/images/jenkins-job-setup-flow.svg](00.project/images/jenkins-job-setup-flow.svg) | [클라우드 구조](00.project/03.cloud-architecture.md) | Jenkins Pipeline Job 생성 절차 |
| [00.project/images/jenkins-boot-pipeline-flow.svg](00.project/images/jenkins-boot-pipeline-flow.svg) | [클라우드 구조](00.project/03.cloud-architecture.md) | `dstone-boot/Jenkinsfile` 스테이지(Docker 빌드/푸시 → kind 배포) |
| [00.project/images/jenkins-batch-pipeline-flow.svg](00.project/images/jenkins-batch-pipeline-flow.svg) | [클라우드 구조](00.project/03.cloud-architecture.md) | `dstone-batch`/`dstone-batchadmin` Jenkinsfile 스테이지(VM 스타일 재배포) |
| [02.dstone-boot/images/](02.dstone-boot/images/) (`saga-00` ~ `saga-06`, 7개) | [dstone-saga.md](02.dstone-boot/dstone-saga.md) | SAGA + Outbox 샘플의 단계별 실행 흐름 |

| 파일 | 내용 |
|---|---|
| [00.project/data/rabbitmq-basic-config.json](00.project/data/rabbitmq-basic-config.json) | RabbitMQ Definitions 파일 — [07.rabbitmq.md](00.project/software/07.rabbitmq.md)의 vhost/사용자/큐/익스체인지/바인딩 구성을 `rabbitmqctl import_definitions` 한 번으로 반영 |
| [00.project/data/install-all-wsl.txt](00.project/data/install-all-wsl.txt) | WSL 환경 일괄 설치 목록 |
| [03.dstone-batch/data/dstone-batch-postman-collection.json](03.dstone-batch/data/dstone-batch-postman-collection.json) | dstone-batch 샘플 잡 호출용 Postman 컬렉션 |
| [05.dstone-ai-engine/data/dstone-ai-engine-postman-collection.json](05.dstone-ai-engine/data/dstone-ai-engine-postman-collection.json) | dstone-ai-engine 채팅(일반/RAG-증강)·RAG 문서 업로드/삭제/검색 API 호출용 Postman 컬렉션 |
| [06.dstone-knowledge/data/oracle-to-postgresql-rag-seed.jsonl](06.dstone-knowledge/data/oracle-to-postgresql-rag-seed.jsonl) | Oracle → PostgreSQL 변환 예제 RAG 시드(`.jsonl` 업로드용) |

## 3. 공통 아키텍처 패턴

### 3.1 설정 분리 구조

```
conf/
├── env*.properties      → 환경별(local/dev/wsl/vm/k8s) 민감·호스트 설정. 클래스패스에 포함되어 빌드 시점에 선택됨
├── application.yml      → 애플리케이션 설정 (env*.properties 값을 ${...}로 참조), APP_CONF_DIR 경로에서 외부 로드
└── log4j2.xml           → 로깅 설정, 역시 APP_CONF_DIR에서 외부 로드
```

애플리케이션 기동 시 `setSysProperties()`가 `-Dspring.profiles.active=<profile>`에 대응하는 `env-<profile>.properties`(기본은 `env.properties`)를 클래스패스에서 읽어 System Properties로 먼저 등록하고, 그 안의 `APP_CONF_DIR` 값을 이용해 `application.yml`/`log4j2.xml`을 디스크에서 로드한다. 프로파일별 배포 대상은 [03.cloud-architecture.md](00.project/03.cloud-architecture.md#4-dstone-batch--dstone-batchadmin--vm-스타일)에 정리되어 있다.

### 3.2 보안 (Jasypt 암호화)

`application.yml`의 DB 비밀번호 등 민감 정보는 `ENC(...)` 형식으로 암호화한다. 복호화 키는 `dstone-common`의 `EncUtil.java`에 고정되어 있다(환경변수로 별도 주입하지 않음). 복호화 자체는 jasypt-spring-boot-starter(Boot 4 미지원으로 제거) 대신 `ConfigProperty`의 `EncPropertyEnvironmentPostProcessor`가 담당하며, `dstone-common`을 의존하는 모든 모듈에 자동 적용된다(모듈별 `ConfigEnc` 빈 불필요).

### 3.3 데이터베이스 (HikariCP + MyBatis + log4jdbc)

모든 모듈이 동일한 패턴으로 데이터소스를 구성한다:

```yaml
spring.datasource.<name>.hikari:
  driver-class-name: net.sf.log4jdbc.sql.jdbcapi.DriverSpy
  jdbc-url: jdbc:log4jdbc:mysql://${DB_HOST}:${DB_PORT}/<database>
  username: ENC(...)
  password: ENC(...)
```

각 모듈의 실제 테이블 생성 스크립트는 `src/main/resources/schema/*.sql`(dstone-boot/dstone-batch/dstone-batchadmin 각각에 있음)에 있다 — Spring Batch/Boot이 자동으로 스키마를 만들지 않으므로(`initialize-schema: NEVER`) 최초 1회 수동 실행해야 한다.

> `dstone-ai-engine`은 예외다: datasource가 하나뿐이라(`spring.datasource.*`, PostgreSQL+pgvector) `<name>` 세그먼트 없이 표준 Spring Boot 단일 datasource 자동설정을 그대로 쓴다. 벡터 테이블(`vector_store`)은 `spring.ai.vectorstore.pgvector.initialize-schema: true`로 앱이 직접 생성하지만, Workflow 실행 영속화 테이블(`AI_WORKFLOW_EXECUTION*`)은 다른 dstone 모듈과 동일하게 수동 스키마 SQL(`schema/01-create-table-postgresql-ai-workflow-execution.sql`)을 배포 전에 한 번 실행해야 한다. 상세: [12.definition-api-operations.html 11절](05.dstone-ai-engine/12.definition-api-operations.html#13-applicationyml-항목-설명).

### 3.4 Spring Security 설정 방식

```yaml
# dstone-boot: Spring Security 활성화
spring.security.enabled: true

# dstone-batch: Spring Security 비활성화 (Boot 4부터 org.springframework.boot.security.autoconfigure.* 로 패키지 이동)
spring.autoconfigure.exclude:
  - org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration
  - org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration
  - org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration
  - org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration

# dstone-batchadmin: 로그인은 필요하지만 URL별 권한 체크는 없는 단일 역할 내부 관리 도구
```

## 4. 인프라 요구 사항

| 인프라 | 용도 | 모듈 |
|---|---|---|
| MySQL | 메인 데이터 저장 | dstone-boot, dstone-batch, dstone-batchadmin |
| Redis | 세션 저장, 캐시 | dstone-boot, dstone-ai-engine(Phase 1부터, 대화 히스토리) |
| RabbitMQ | 메시지 큐 | dstone-boot |
| Kafka | SAGA/Outbox 샘플 기능의 이벤트 발행/구독 | dstone-boot (샘플 기능 한정) |
| Anthropic API (또는 다른 LLM provider) | Chat 모델 추론 | dstone-ai-engine |
| PostgreSQL | Workflow 실행 이력 (`dstone_ai` DB) | dstone-ai-engine |
| PostgreSQL + pgvector | 분석 결과 · 그래프 · 코드와 올린 문서의 청크/임베딩 저장 (`dstone_knowledge` DB) | dstone-knowledge |
| Ollama (또는 OpenAI) | 청크 임베딩 모델 추론 | dstone-knowledge |
| dstone-knowledge | 코드 분석 결과와 올린 문서 찾기(`KnowledgeTool`) | dstone-ai-engine (그 Tool을 쓸 때) |

WSL 환경 설치 방법은 [01.environment.md](00.project/01.environment.md)와 [software/](00.project/software/) 참고. `dstone-ai-engine`의 상세 아키텍처/설정/API는 [12.definition-api-operations.html](05.dstone-ai-engine/12.definition-api-operations.html) 참고.

## 5. 클라우드 아키텍처 시뮬레이션

`dstone-boot`과 `dstone-ai-engine`은 컨테이너화되어 로컬 `kind` 쿠버네티스 클러스터에 Pod로 배포되고(단, `dstone-ai-engine`은 매니페스트만 준비된 상태로 아직 실제 배포 전), `dstone-batch`/`dstone-batchadmin`은 systemd 없이 `bin/*.sh` 쉘 스크립트로 제어되는 VM 스타일 프로세스로 운영된다. MySQL/Redis/RabbitMQ/Kafka/PostgreSQL/Ollama는 클러스터 밖의 CSP 매니지드 서비스에 대응한다. 자세한 설계와 CI/CD 파이프라인 구성은 [03.cloud-architecture.md](00.project/03.cloud-architecture.md) 참고.
