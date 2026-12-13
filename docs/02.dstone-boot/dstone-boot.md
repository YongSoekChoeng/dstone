# dstone-boot

## 목차

- [1. 개요](#1-개요)
- [2. 기술 스택](#2-기술-스택)
- [3. 패키지 구조](#3-패키지-구조)
- [4. 설정 (`conf/application.yml`)](#4-설정-confapplicationyml)
  - [4.1 서버 설정](#41-서버-설정)
  - [4.2 다중 데이터소스](#42-다중-데이터소스)
  - [4.3 세션 및 캐시](#43-세션-및-캐시)
  - [4.4 소셜 로그인](#44-소셜-로그인)
  - [4.5 파일 업로드](#45-파일-업로드)
- [5. 소스 코드 분석기 (Analyzer)](#5-소스-코드-분석기-analyzer)
  - [5.1 분석 흐름](#51-분석-흐름)
  - [5.2 주요 클래스](#52-주요-클래스)
  - [5.3 분석 대상 및 추출 정보](#53-분석-대상-및-추출-정보)
- [6. 보안 (Spring Security)](#6-보안-spring-security)
- [7. AOP (Aspect-Oriented Programming)](#7-aop-aspect-oriented-programming)
- [8. 샘플 코드](#8-샘플-코드)
- [9. 빌드 및 실행](#9-빌드-및-실행)
  - [9.1 컨테이너 / 쿠버네티스 배포](#91-컨테이너--쿠버네티스-배포)
- [10. AI · 코드 분석 화면과의 관계 🔗](#10-ai--코드-분석-화면과의-관계-)

## 1. 개요

`dstone-boot`는 Spring Boot 기반의 통합 웹 애플리케이션 프레임워크입니다. 두 가지 주요 기능을 하나의 애플리케이션으로 제공합니다.

1. **웹 애플리케이션 프레임워크**: 다중 데이터베이스, 소셜 로그인, 메시징(RabbitMQ), WebSocket 등 현대적인 웹 애플리케이션 개발에 필요한 공통 기능과 유틸리티를 통합
2. **소스 코드 분석 도구**: Java 웹 애플리케이션의 소스 코드(Java, JSP, MyBatis XML)를 정적 분석하여 아키텍처와 의존성을 시각적으로 매핑

- **Artifact ID:** `dstone-boot`
- **Packaging:** WAR
- **Main Class:** `net.dstone.boot.DstoneBootApplication`
- **기본 포트:** 7081

---

## 2. 기술 스택

| 영역 | 기술 |
|---|---|
| 코어 | Java 21, Spring Boot 4.1.x (Spring Framework 7), dstone-common |
| 웹 | Spring MVC, JSP/JSTL, jQuery |
| 보안 | Spring Security, OAuth2 (Google/Naver/Kakao) |
| 데이터 | MyBatis, HikariCP, MySQL / Oracle / PostgreSQL / H2 |
| 캐시/세션 | Redis (Lettuce), Spring Session |
| 메시징 | RabbitMQ, WebSocket |
| 코드 분석 | javaparser 3.28.1, JSQLParser 4.7, ClassGraph 4.8.165, jsoup 1.11.3 |
| AOP | AspectJ (aspectjrt, aspectjweaver, aspectjtools) |
| API 문서 | springdoc-openapi 3.1.1 (OpenAPI 3, springfox는 2020년 마지막 릴리스 이후 방치되어 Spring Framework 7 비호환이라 교체됨) |
| 규칙 엔진 | Easy Rules 4.1.0 |
| 외부 연동 | Google Drive API, Google Sheets API |
| 기타 | Weka (머신러닝), Tess4j (OCR), ByteBuddy, Lombok |
| 빌드 | Maven (WAR 패키징) |

---

## 3. 패키지 구조

```
src/main/java/net/dstone/boot/
├── DstoneBootApplication.java          # 메인 진입점 (SpringBootServletInitializer 상속)
├── analyzer/                           # 소스 코드 분석 기능(웹 계층)
│   ├── controller/                     # AnalysisController(분석 요청)·ConfigurationController(분석 설정 화면)·ReportController(리포트)
│   ├── service/                        # ConfigurationService·ReportService
│   ├── dao/                            # ConfigurationDao·ReportDao(MyBatis)
│   ├── cud/                            # 분석 결과 CRUD(AnalyzerCudDao + Tb*CudVo 9종)
│   ├── taskitem/                       # AnalysisItem - 비동기 분석 작업 단위
│   └── vo/                             # 분석 결과 VO(AnalysisVo/OverAllVo/SysVo)
└── common/
    ├── config/                         # 애플리케이션 설정
    │   ├── Config.java                 # 메인 설정
    │   ├── ConfigDatasource.java       # 다중 데이터소스 설정
    │   ├── ConfigTransaction.java      # 트랜잭션 관리(AOP 기반 txAdvisorCommon)
    │   ├── ConfigMapper.java           # MyBatis 매퍼 설정
    │   ├── ConfigRedis.java            # Redis 설정
    │   ├── ConfigRabbitMQ.java         # RabbitMQ 설정
    │   ├── ConfigKafka.java            # Kafka 설정(SAGA/Outbox 샘플용, spring.kafka.enabled 조건)
    │   ├── ConfigMessaging.java        # OutboxAppender/OutboxRelay/SagaOrchestrator 빈 구성(10절 참고)
    │   ├── ConfigAspect.java           # AOP/AspectJ 설정
    │   ├── ConfigSecurity.java         # Spring Security 설정(URL 권한/로그인/로그아웃, 소셜 로그인 포함) — 6절
    │   ├── ConfigSwagger.java          # springdoc-openapi 설정
    │   ├── ConfigWebMvc.java           # Spring MVC 설정
    │   └── ConfigWebSocket.java        # WebSocket 설정
    ├── security/                       # ConfigSecurity가 참조하는 인증/인가 구현체
    │   ├── Custom*Handler/Provider/Filter.java  # 로그인 성공·실패, 접근거부, 인증 필터/프로바이더
    │   ├── dao/ · svc/                 # CustomUserDao·CustomUserService(사용자/권한 조회)
    │   ├── vo/                         # CustomUserDetails
    │   └── web/                       # CustomSecurityController
    ├── web/                           # LoginSession - 로그인 사용자를 세션에 넣고, Redis 세션을 사용자 id로 찾아 중복 로그인 처리
    ├── messaging/                      # SAGA + Outbox 패턴 샘플 기능의 dstone-boot측 배선 — dstone-saga.md 전체 참고
    │   ├── saga/                       # SagaDao·SagaTransactionService(Impl) - dstone-common의 SagaOrchestrator를 트랜잭션 AOP 경계 안에서 호출
    │   └── outbox/                     # OutboxDao·OutboxRelayScheduler - dstone-common의 OutboxRelay를 주기적으로(@Scheduled) 실행
    ├── tools/
    │   ├── analyzer/                   # AppAnalyzer - 핵심 분석 엔진
    │   ├── bizgen/ · datagen/          # BizGenerator/DataGenerator - 코드/데이터 생성 유틸
    │   └── rule/                       # RuleEngine(Easy Rules 래퍼)
    └── biz/                           # BaseController/BaseService/BaseDao/BaseVo - 공통 계층 베이스 클래스

src/main/java/net/dstone/boot/sample/  # 기능별 샘플
    ├── admin/                          # 관리자 화면 샘플(AdminController/Service/Dao)
    ├── analyze/                        # 분석 샘플(BaseBiz/BaseController 등 - analyzer와 별개의 독자 샘플 계층)
    ├── cud/                            # CRUD 샘플
    ├── google/                         # Google Drive/Sheets API 연동 샘플
    ├── kafka/                          # Kafka 프로듀서/컨슈머 샘플(KafkaController/Service, SAGA 샘플과 별개)
    ├── kakao/                          # 카카오 소셜 로그인 샘플
    ├── market/                         # 커머스(구매/판매) 도메인 모델링 샘플
    ├── naver/                          # 네이버 소셜 로그인 샘플
    ├── rabbitmq/                       # RabbitMQ 발행/구독 샘플
    ├── rule/                           # Easy Rules 규칙 구현체 샘플(AgeTestRule/PositionTestRule)
    ├── saga/                           # SAGA+Outbox 주문 처리 샘플(OrderSagaController/Step01~03*Service/OrderSagaReplyListener) — 상세: dstone-saga.md
    ├── swagger/                        # Swagger(springdoc-openapi) API 문서 샘플
    ├── user/                           # 사용자 관리 샘플
    └── vo/                             # 샘플 공용 VO

src/main/webapp/                        # 웹 리소스 (JSP, CSS, JS)
```

---

## 4. 설정 (`conf/application.yml`)

### 4.1 서버 설정

```yaml
server:
  port: 7081
  tomcat:
    max-threads: 200
    min-spare-threads: 10
    max-connections: 10000
  servlet:
    encoding:
      charset: UTF-8
      force-response: true
  ssl:
    enabled: false    # TLS/SSL 활성화 시 true로 변경
```

### 4.2 다중 데이터소스

세 개의 독립적인 데이터소스를 운영합니다:

| 데이터소스 | 용도 | 데이터베이스 |
|---|---|---|
| `common` | 메인 애플리케이션 | sampleDB |
| `sample` | 샘플 데이터 | sampleDB |
| `analyzer` | 분석 결과 저장 | analyzeDB |

### 4.3 세션 및 캐시

```yaml
spring:
  session:
    data:
      redis:
        namespace: dstone:session   # Redis 세션 키 앞부분
        repository-type: indexed    # 사용자 id로 세션 찾기(중복 로그인) + 만료 이벤트
  data.redis:
    enabled: true
    client-type: lettuce
    host: ${REDIS_HOST}
    port: ${REDIS_PORT}
```

세션은 Spring Session으로 Redis에 둔다(2026-11-18). Boot 4부터 세션 자동설정은 따로 된 모듈(`spring-boot-session-data-redis`)이라 `pom.xml`에 `spring-boot-starter-session-data-redis`(logback 제외)를 넣었다. 그전에는 라이브러리만 있고 자동설정이 없어서, 설정과 달리 Tomcat 메모리 세션이었다. Boot 3.0에서 없어진 `spring.session.store-type`도 지웠다.

- 쿠키 이름(`JSESSIONID`)과 만료(`120m`)는 `server.servlet.session` 값을 그대로 쓴다.
- 세션에 넣는 값은 직렬화할 수 있어야 한다(`CustomUserDetails`, Spring Security 컨텍스트, OAuth 토큰 문자열).
- 중복 로그인: 컨테이너 세션 이벤트가 오지 않으므로 `HttpSessionListener`(예전 `SessionListener`, `ConfigListener`)를 없애고 `common.web.LoginSession`이 Redis에서 사용자 id로 세션을 찾는다(`findByPrincipalName`). 로그인할 때 사용자 id를 `PRINCIPAL_NAME_INDEX_NAME` 속성으로 넣어 둔다. `USER_LOGIN_PRIVILEGE_KIND`가 `L`(기본)이면 먼저 로그인한 세션을 지우고, `E`면 이번 로그인을 막는다. 서버를 여러 개 띄워도 같이 동작한다.
- 확인(2026-11-18, 시험 사본 17081): 로그인 뒤 `dstone:session:sessions:*`와 사용자 색인 키 생성, 같은 사용자 재로그인 시 앞 세션이 로그인 화면으로 돌아감, 재기동 뒤에도 로그인 유지, 로그아웃 시 세션 삭제.

### 4.4 소셜 로그인

```yaml
# Naver OAuth2
naver:
  client-id: ...
  client-secret: ...

# Kakao OAuth2
kakao:
  client-id: ...

# Google OAuth2
google:
  client-id: ...
  client-secret: ...
```

### 4.5 파일 업로드

```yaml
spring.servlet.multipart:
  location: ${FILE_UPLOAD_ROOT}
  max-file-size: 100MB
  max-request-size: 100MB
```

---

## 5. 소스 코드 분석기 (Analyzer)

`dstone-boot`의 핵심 차별화 기능입니다. 지정된 경로의 Java 웹 애플리케이션 소스 코드를 정적 분석하여 구조와 의존성을 파악합니다.

### 5.1 분석 흐름

```
사용자 (웹 UI)
    │
    ▼ 분석 경로 지정 & 시작
AnalysisController
    │
    ▼ 비동기 처리 (UI 블로킹 없음)
AppAnalyzer (핵심 엔진)
    │
    ├── Java 파일 파싱    → javaparser    (클래스, 메소드, 어노테이션, 호출 관계)
    ├── JSP 파일 파싱     → jsoup         (화면 구조, URL 링크)
    └── MyBatis XML 파싱  → JSQLParser    (SQL 쿼리, 테이블 CRUD 관계)
    │
    ▼ 분석 결과 저장
analyzer 데이터베이스 (H2 / MySQL)
    │
    ▼ 웹 UI 조회 및 시각화
ReportController
```

### 5.2 주요 클래스

| 클래스 | 역할 |
|---|---|
| `net.dstone.boot.analyzer.controller.AnalysisController` | 분석 작업 웹 요청 처리(비동기 시작/진행상태 조회) |
| `net.dstone.boot.common.tools.analyzer.AppAnalyzer` | 실제 소스 코드 분석 엔진 |
| `net.dstone.boot.analyzer.controller.ConfigurationController` / `analyzer.service.ConfigurationService` | 분석 대상 경로·데이터소스 등 분석 설정 관리 화면 |
| `net.dstone.boot.analyzer.controller.ReportController` / `analyzer.service.ReportService` | 분석 결과 리포트 조회/시각화 |

### 5.3 분석 대상 및 추출 정보

| 파일 유형 | 파싱 라이브러리 | 추출 정보 |
|---|---|---|
| `.java` | javaparser 3.28.1 | 클래스 계층, 메소드 호출 관계, URL 매핑, 어노테이션 |
| `.jsp` | jsoup 1.11.3 | 화면 구조, 스크립트릿, URL 링크 |
| `.xml` (MyBatis) | JSQLParser 4.7 | SQL 쿼리, 파라미터, CRUD 대상 테이블 |

---

## 6. 보안 (Spring Security)

```yaml
spring.security.enabled: true
```

- **자체 인증/인가**: `ConfigSecurity.java`에서 URL별 접근 권한 설정
- **소셜 로그인**: Google, Naver, Kakao OAuth2 지원
- **세션 관리**: Redis 기반 분산 세션 (`dstone:session` 네임스페이스, 4.3절)
- **SSL/TLS**: `application.yml`의 `server.ssl` 설정으로 활성화 가능

---

## 7. AOP (Aspect-Oriented Programming)

`ConfigAspect.java`에서 AspectJ `@Around` 어드바이스로 계층별 호출 로그를 남깁니다(실행 시간 측정은 하지 않음):

| 대상 | 포인트컷 | 하는 일 |
|---|---|---|
| Controller | `net.dstone.boot..*Controller.*(..)` | 호출 시작/종료를 `START`/`END` 구분선과 함께 로깅, 응답 헤더 `successYn`을 `"Y"`로 기본 세팅(예외 발생 시 아래 `DsExceptionResolver`가 `"N"`으로 되돌림) |
| Service | `net.dstone.boot..*Service*.*(..)` | 호출 로그만 남김 |
| DAO | `net.dstone.boot..*Dao.*(..)` | 호출 로그 + `@NoAspectLog`가 붙은 메소드는 `ThreadContext`에 `SUPPRESS_SQL_LOG=Y`를 세팅해 log4jdbc의 SQL 로그를 일시적으로 끔 |

세 어드바이스 모두 `@annotation(net.dstone.common.annotation.NoAspectLog)`가 붙은 메소드는 (DAO의 SQL-로그-억제 용도를 제외하면) 로깅 대상에서 제외한다.

**예외 공통 처리는 AOP가 아니다.** 컨트롤러에서 발생한 예외를 공통 응답(`successYn=N` 등)으로 바꿔주는 것은 `ConfigWebMvc.configureHandlerExceptionResolvers()`에 등록된 `net.dstone.common.exception.resolver.DsExceptionResolver`(`dstone-common`)가 하는 일이며, `ConfigAspect`/AspectJ와는 별개의 Spring MVC `HandlerExceptionResolver` 메커니즘이다.

---

## 8. 샘플 코드

`src/main/java/net/dstone/boot/sample/` 경로에 다음 기능별 샘플을 제공합니다:

| 패키지 | 설명 |
|---|---|
| `admin/` | 관리자 화면(회원/그룹/권한 관리) 예제 |
| `analyze/` | 소스 분석 결과 활용 예제 |
| `cud/` | MyBatis CRUD 연동 예제 |
| `google/` | Google Drive/Sheets API 연동 |
| `kafka/` | Kafka 프로듀서/컨슈머 기본 발행·구독 예제 |
| `kakao/` | 카카오 소셜 로그인 구현 |
| `market/` | 구매자/판매자/상품 도메인 모델링(다형성) 예제 |
| `naver/` | 네이버 소셜 로그인 구현 |
| `rabbitmq/` | RabbitMQ 발행/구독 예제 |
| `rule/` | Easy Rules 규칙 엔진 적용 |
| `saga/` | **SAGA + Outbox 패턴** 주문 처리 샘플(재고차감→결제→주문확정, 실패 시 자동 보상) — 전체 실행 흐름은 [dstone-saga.md](dstone-saga.md)에 단계별 시퀀스 다이어그램으로 정리되어 있다 |
| `swagger/` | Swagger(springdoc-openapi) API 문서 자동화 |
| `user/` | 사용자 관리 예제 |

---

## 9. 빌드 및 실행

```bash
# 빌드 (WAR, executable)
cd dstone-boot
mvn clean package

# 로컬 실행 (내장 Tomcat)
java -jar target/dstone-boot.war

# 외부 Tomcat 배포 시 WAR 파일을 webapps/에 배포
```

### 9.1 컨테이너 / 쿠버네티스 배포

`dstone-boot`은 `dstone-boot/Dockerfile`(멀티스테이지 리액터 빌드)로 이미지를 만들어 로컬 `kind` 클러스터에 Pod로 배포한다(`dstone-boot/k8s/`). 상세 설계와 절차는 [03.cloud-architecture.md](../00.project/03.cloud-architecture.md) 참고.

---

## 10. AI · 코드 분석 화면과의 관계 🔗

AI 화면과 코드 분석(Knowledge) 화면은 2026-11-18부터 각 앱이 직접 내려주고, 2026-11-22부터는 로그인도 각 앱이 직접 받는다.
이 모듈에 있던 SSO(`/sso/go.do`, 로그인 때 다른 앱용 사용자 정보를 Redis 세션에 넣던 것, `interface.sso` 설정, 왼쪽 메뉴의 두 링크)는 없앴다.

- AI 화면: `dstone-ai-engine`(`/ai/login.html`). 설명은 [14.definition-api-operations.html 8.6절](../05.dstone-ai-engine/14.definition-api-operations.html#86-staticai--ai-콘솔-화면)
- 코드 분석 화면: `dstone-knowledge`(`/knowledge/login.html`). 설명은 [dstone-knowledge.md](../06.dstone-knowledge/dstone-knowledge.md)

이 모듈의 로그인 세션(Redis, `LoginSession`)은 이 모듈만 쓴다.

> 전체 모듈 빌드 명령, 배포 방식, CI/CD 파이프라인 종합 정리는 [02.build.md](../00.project/02.build.md) 참고.
