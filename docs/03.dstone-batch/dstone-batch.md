# dstone-batch

## 목차

- [1. 개요](#1-개요)
- [2. 핵심 특징](#2-핵심-특징)
- [3. 기술 스택](#3-기술-스택)
- [4. 프로젝트 구조](#4-프로젝트-구조)
- [5. 핵심 개념](#5-핵심-개념)
  - [5.1 잡(Job) 정의 패턴](#51-잡job-정의-패턴)
  - [5.2 BaseJobConfig 제공 메소드](#52-basejobconfig-제공-메소드)
  - [5.3 @AutoRegJob 동작 방식](#53-autoregjob-동작-방식)
- [6. 설정 (`conf/application.yml`)](#6-설정-confapplicationyml)
  - [6.1 다중 데이터소스](#61-다중-데이터소스)
  - [6.2 Spring Batch 설정](#62-spring-batch-설정)
  - [6.3 SCDF(Spring Cloud Data Flow) 태스크 등록 설정](#63-scdfspring-cloud-data-flow-태스크-등록-설정)
- [7. 잡 실행 방법](#7-잡-실행-방법)
  - [7.1 방법 1 - 패키지된 JAR 직접 실행 (`ScdfTaskRunner`)](#71-방법-1---패키지된-jar-직접-실행-scdftaskrunner)
  - [7.2 방법 2 - SCDF에 태스크로 등록 (현재 미설정)](#72-방법-2---scdf에-태스크로-등록-현재-미설정)
  - [7.3 방법 3 - REST API로 제어 (`RestApiRunner`, `dstone-batchadmin` 연동)](#73-방법-3---rest-api로-제어-restapirunner-dstone-batchadmin-연동)
- [8. 샘플 잡 목록](#8-샘플-잡-목록)
- [9. Spring Batch 아키텍처](#9-spring-batch-아키텍처)
- [10. 빌드](#10-빌드)
  - [10.1 VM 스타일 운영 (bin/*.sh)](#101-vm-스타일-운영-binsh)

## 1. 개요

`dstone-batch`는 Spring Boot와 Spring Batch를 기반으로 구축된 엔터프라이즈급 배치 처리 프레임워크입니다. 반복적인 잡(Job) 설정을 표준화하고, 개발자가 비즈니스 로직에 집중할 수 있도록 설계되었습니다.

> ⚠️ Spring Cloud Task/Spring Cloud Data Flow **프레임워크 자체는 의존성으로 포함돼 있지 않다**(`pom.xml`에 `spring-cloud-*` 아티팩트 없음). 뒤에 나오는 "SCDF 연동"은 dstone이 직접 작성한 `ScdfTaskRunner`가 평범한 `RestTemplate`로 외부 SCDF 서버의 REST API(`/tasks/definitions`)를 호출하는 코드일 뿐, Spring Cloud Task의 `@EnableTask`/`TaskRepository` 같은 프레임워크 기능은 쓰지 않는다 - 6.3절/7.2절 참고.

- **Artifact ID:** `dstone-batch`
- **Packaging:** JAR (독립 실행형)
- **Main Class:** `net.dstone.batch.common.DstoneBatchApplication`
- **기본 포트:** 6081

---

## 2. 핵심 특징

| 특징 | 설명 |
|---|---|
| 표준화된 잡 개발 | `BaseJobConfig` 추상 클래스를 상속하여 일관된 방식으로 잡 정의 |
| 자동 잡 등록 | `@AutoRegJob` 어노테이션으로 잡을 자동 탐지 및 등록 |
| 다중 스레드 처리 | `TaskExecutor` 기반 멀티스레드 청크 처리 |
| 병렬 플로우 실행 | `SplitFlow`를 활용한 여러 Flow의 병렬 실행 |
| 다중 데이터소스 | `common`, `sample` 두 개의 독립적인 데이터소스 지원 |
| 유연한 실행 환경 | 패키지된 JAR을 CLI 인자로 직접 실행하거나(7.1절), 그 정의를 외부 SCDF 서버에 REST로 등록해 SCDF가 대신 실행하게 할 수도 있음(7.2절, 현재 이 환경은 미설정) |
| 보안 설정 관리 | Jasypt를 이용한 DB 비밀번호 암호화 |

---

## 3. 기술 스택

| 영역 | 기술 |
|---|---|
| 코어 | Java 21, Spring Boot 4.1.x (Spring Framework 7), dstone-common |
| 배치 | Spring Batch 6.x (spring-boot-starter-batch) — `org.springframework.batch.core.job`/`.step`/`.listener`, `org.springframework.batch.infrastructure.item` 등으로 패키지가 재편됨(옛 `org.springframework.batch.core.Job`/`.item.*` 아님) |
| SCDF 연동 | ❌ Spring Cloud Task/Data Flow 의존성 없음 — `ScdfTaskRunner`가 `RestTemplate`로 외부 SCDF 서버 REST API만 직접 호출(6.3절/7.2절, 현재 미설정) |
| 데이터 | MyBatis, HikariCP, MySQL |
| AOP | AspectJ |
| 보안 | Jasypt (설정 암호화) |
| 빌드 | Maven (JAR 패키징) |

---

## 4. 프로젝트 구조

```
dstone-batch/
├── conf/                           # 외부 설정 파일
│   ├── application.yml             # 메인 설정
│   ├── env.properties              # 환경 변수 및 민감 정보
│   └── log4j2.xml                  # 로깅 설정
├── pom.xml
└── src/main/
    ├── java/net/dstone/batch/
    │   ├── common/                 # 프레임워크 핵심
    │   │   ├── DstoneBatchApplication.java   # 메인 진입점
    │   │   ├── annotation/
    │   │   │   └── AutoRegJob.java            # 자동 등록 어노테이션
    │   │   ├── config/
    │   │   │   ├── Config.java               # 메인 설정
    │   │   │   ├── ConfigDatasource.java     # 다중 데이터소스
    │   │   │   ├── ConfigTransaction.java    # 트랜잭션 관리
    │   │   │   ├── ConfigMapper.java         # MyBatis 매퍼
    │   │   │   ├── ConfigJob.java            # Spring Batch 잡 설정
    │   │   │   ├── ConfigAutoReg.java        # 잡 자동 등록 로직
    │   │   │   └── ConfigAspect.java         # AOP 설정
    │   │   ├── core/
    │   │   │   ├── BaseJobConfig.java         # 잡 설정 기반 추상 클래스
    │   │   │   ├── BaseTasklet.java           # Tasklet 기반 추상 클래스
    │   │   │   ├── BaseItem.java              # ItemReader/Processor/Writer 기반
    │   │   │   └── BasePartitioner.java       # Partitioner 기반 추상 클래스
    │   │   └── runner/
    │   │       ├── AbstractRunner.java        # 세 Runner의 공통 부모(트랜잭션ID 발급, JobParameters 조립)
    │   │       ├── ScdfTaskRunner.java        # @Component + ApplicationRunner - 패키지된 JAR(mainClass=DstoneBatchApplication) 기동 시
    │   │       │                              # spring.batch.job.names가 있으면 그 잡을 실행(7.1절). main()은 별도 - SCDF 서버에 태스크 정의를
    │   │       │                              # 등록하는 일회성 스크립트(7.2절, 이 환경은 미설정)
    │   │       ├── RestApiRunner.java         # @RestController "/batch/**" - dstone-batchadmin이 호출하는 REST 잡 제어 API
    │   │       └── SimpleBatchRunner.java     # 별도의 독립 main() - pom.xml의 mainClass(DstoneBatchApplication)가 아니라서
    │   │                                      # `java -jar dstone-batch.jar`로는 호출되지 않는, 별도 classpath 실행 전용 러너
    │   └── sample/jobs/            # 샘플 배치 잡
    │       ├── job001/             # sampleJob - 종합 예제
    │       ├── job002/             # 테이블 Insert/Delete
    │       ├── job003/             # 테이블 Update
    │       ├── job004/             # 파일 데이터 생성
    │       ├── job005/             # 파일 복사
    │       └── job006/             # Table↔File 변환
    └── resources/
        ├── schema/                 # Spring Batch/Task 테이블 생성 SQL
        └── sqlmap/                 # MyBatis 매퍼 XML
```

---

## 5. 핵심 개념

### 5.1 잡(Job) 정의 패턴

모든 배치 잡은 `BaseJobConfig`를 상속하고 `@AutoRegJob` 어노테이션을 선언합니다:

```java
@Component
@AutoRegJob(name = "sampleJob")   // 잡 고유 이름
public class SampleJobConfig extends BaseJobConfig {

    @Override
    public void configJob() throws Exception {
        // 1. Tasklet 기반 스텝
        this.addStep(this.createStep("01.스텝1"));

        // 2. 멀티스레드 청크(Chunk) 스텝
        this.addStep(this.createMultiThreadStep(
            "02.멀티스레드스텝",
            20,                      // 청크 크기(chunkSize)
            5,                       // 스레드 수(threadNum) - Spring Batch 6부터 throttleLimit(int)가 제거되어
                                      // taskExecutor 풀 크기로만 동시 스레드 수를 제어한다(SampleJobConfig 실제 코드 참고)
            new SampleItemReader<>(),
            new SampleItemProcessor(),
            new SampleItemWriter()
        ));

        // 3. 순차 Flow 추가
        this.addFlow(this.createSimpleFlow("03.심플플로우"));

        // 4. 병렬 Split Flow 추가
        this.addFlow(this.createSplitFlow("04.스플릿플로우"));
    }
}
```

### 5.2 BaseJobConfig 제공 메소드

`BaseJobConfig`(`net.dstone.batch.common.core.BaseJobConfig`)가 **실제로 제공하는** `protected` 메소드는 이 4개뿐이다 - `configJob()` 안에서 조립한 Step/Flow/Tasklet을 실행 순서대로 등록하는 역할만 한다:

| 메소드 | 설명 |
|---|---|
| `addStep(Step)` | 순차 실행 목록에 Step 추가 |
| `addFlow(Flow)` | 순차 실행 목록에 Flow 추가 |
| `addTasklet(Tasklet)` | 순차 실행 목록에 Tasklet 추가(내부적으로 `txManagerCommon`으로 Step을 만들어 등록) |
| `getInitJobParam(key[, defaultVal])` | 이 잡 실행에 전달된 파라미터 조회 |

> ⚠️ **`createStep`/`createMultiThreadStep`/`createSimpleFlow`/`createSplitFlow`/`createTasklet`은 `BaseJobConfig`가 주는 메소드가 아니다.** 5.1절 예제의 `this.createStep(...)`처럼 보이지만, 이 5개는 전부 `SampleJobConfig`(`job001`) 같은 **각 잡 구현 클래스가 자기 안에 직접 만들어 쓰는 `private` 헬퍼 메소드**다 - `StepBuilder`/`FlowBuilder`를 감싸는 흔한 패턴을 예제가 보여주는 것일 뿐, 상속으로 물려받는 게 아니다. 새 잡을 만들 때 이 패턴이 필요하면 `SampleJobConfig.java` 원본에서 그대로 복사해 쓰면 된다.

### 5.3 @AutoRegJob 동작 방식

`ConfigAutoReg.java`가 스캔하여 어노테이션이 붙은 클래스를 Spring Batch `JobRegistry`에 등록합니다.

- `auto-register-jobs: true`(이 환경의 현재 값, `conf/application.yml`) → 애플리케이션 기동 시 `@AutoRegJob`이 붙은 잡 전부를 `JobRegistry`에 일괄 등록 (`RestApiRunner`의 `/batch/**` REST 제어용)
- `auto-register-jobs: false` → 기동 시엔 등록하지 않고, 잡 실행 시점(`ScdfTaskRunner`가 `spring.batch.job.names`를 감지했을 때)에 그 잡 하나만 개별 등록(7.1절)

---

## 6. 설정 (`conf/application.yml`)

### 6.1 다중 데이터소스

| 데이터소스 | 용도 | 데이터베이스 | 풀 크기 |
|---|---|---|---|
| `common` | 배치 운영 DB (Spring Batch 메타데이터) | dataflow | max 50 |
| `sample` | 샘플/비즈니스 데이터 | sampleDB | max 100 |

```yaml
spring.datasource.common.hikari:
  driver-class-name: net.sf.log4jdbc.sql.jdbcapi.DriverSpy
  jdbc-url: jdbc:log4jdbc:mysql://${DB_HOST}:${DB_PORT}/dataflow
  username: ENC(...)
  password: ENC(...)
  minimum-idle: 2
  maximum-pool-size: 50
  connection-timeout: 30000
  max-lifetime: 1700000
```

### 6.2 Spring Batch 설정

```yaml
spring.batch:
  initialize-schema: NEVER    # 배치 테이블 자동 생성 비활성화 (수동 SQL 실행 필요)
  job.enabled: false          # 기동 시 자동 잡 실행 비활성화 (명시적 실행만 허용)
```

> 배치 테이블 초기 생성: `src/main/resources/schema/*.sql` 스크립트를 수동 실행. Spring Batch 6부터 시퀀스 테이블명이 `BATCH_JOB_SEQ` → `BATCH_JOB_INSTANCE_SEQ`로 바뀌어, 옛 스키마로 이미 생성된 DB는 `RENAME TABLE BATCH_JOB_SEQ TO BATCH_JOB_INSTANCE_SEQ;`가 필요하다(안 하면 Job 실행 시 "Could not increment ID for BATCH_JOB_INSTANCE_SEQ sequence table" 오류).

### 6.3 SCDF(Spring Cloud Data Flow) 태스크 등록 설정

`ScdfTaskRunner.registerJosToScdf()`(7.2절)가 외부 SCDF 서버에 태스크 정의를 등록할 때 이 값을 읽는다 - Spring Cloud Data Flow의 `@ConfigurationProperties`가 아니라 `ConfigProperty.getProperty("spring.cloud.dataflow.client.server-uri")`로 dstone이 직접 조회하는, dstone 자체 관례의 설정 키다:

```yaml
spring:
  cloud:
    dataflow:
      client:
        server-uri: http://<dataflow-server>:9393
```

> ⚠️ **이 환경의 `conf/application.yml`에는 이 키가 없다** — 즉 지금은 SCDF 연동이 설정돼 있지 않고, `ScdfTaskRunner.main()`을 실행해도 `server-uri`가 비어 등록 요청이 의미 있는 주소로 나가지 못한다. SCDF 서버를 실제로 붙이려는 SI 프로젝트가 이 키를 채워야 7.2절의 등록 절차가 동작한다.

---

## 7. 잡 실행 방법

### 7.1 방법 1 - 패키지된 JAR 직접 실행 (`ScdfTaskRunner`)

```bash
# 1. 빌드
mvn clean package

# 2. 특정 잡 실행
java -jar -Dspring.batch.job.names=sampleJob target/dstone-batch-1.0.0-SNAPSHOT.jar

# 3. 다른 잡 실행 예시
java -jar -Dspring.batch.job.names=tableDataGenType01Job target/dstone-batch-1.0.0-SNAPSHOT.jar
```

**실행 순서:**
1. `pom.xml`의 `spring-boot-maven-plugin` 설정이 `mainClass`를 `net.dstone.batch.common.DstoneBatchApplication`으로 고정해뒀기 때문에, `java -jar`는 항상 `DstoneBatchApplication.main()`부터 시작한다.
2. `setSysProperties()` → `conf/env.properties`를 System Properties로 로드
3. 이 Spring Boot 컨텍스트가 뜨면서 `@Component`로 등록된 `ScdfTaskRunner`(=`ApplicationRunner`)가 **항상 자동으로 실행**된다. `spring.batch.job.names` 값이 있으면 그 이름의 잡을 `configAutoReg` 등록 → 조회 → `startJobExecution`까지 동기로 수행하고, 없으면 아무 것도 하지 않고 넘어간다.

> ℹ️ 이름과 클래스 위치(`runner/SimpleBatchRunner.java`) 때문에 "로컬 단건 실행 = `SimpleBatchRunner`"로 오해하기 쉽지만, `SimpleBatchRunner`는 자기 자신만의 별도 `main()`을 가진 **독립된 클래스**이고 `pom.xml`의 `mainClass`는 이 클래스를 가리키지 않는다 - 위 `java -jar` 명령이 실제로 호출하는 러너는 `ScdfTaskRunner`다. `SimpleBatchRunner`를 쓰려면 `java -cp target/dstone-batch-1.0.0-SNAPSHOT.jar net.dstone.batch.common.runner.SimpleBatchRunner spring.batch.job.names=sampleJob`처럼 클래스를 직접 지정해 호출해야 한다.

### 7.2 방법 2 - SCDF에 태스크로 등록 (현재 미설정)

`ScdfTaskRunner`에는 7.1절의 `run()`(잡 실행)과 별개로, **SCDF 서버에 이 잡들을 태스크 정의로 등록해주는** 독립된 `main()`이 있다 - `registerJosToScdf()` → `registerAllJobToDataflow()`가 `@AutoRegJob`이 붙은 잡마다 `RestTemplate.postForEntity(<server-uri>/tasks/definitions, ...)`를 호출해 이미 등록돼 있지 않은 잡만 새로 등록한다(순수 REST 호출 - Spring Cloud Data Flow 클라이언트 라이브러리를 쓰지 않는다).

```bash
# server-uri(6.3절)가 채워진 conf/application.yml 기준
java -cp target/dstone-batch-1.0.0-SNAPSHOT.jar net.dstone.batch.common.runner.ScdfTaskRunner
```

1. 위 명령으로 태스크 정의를 SCDF 서버에 등록(1회성 - 이미 등록돼 있으면 건너뜀)
2. 이후 실제 실행/스케줄링/모니터링은 SCDF UI 또는 Shell에서 그 태스크 정의를 통해 SCDF가 담당

> ⚠️ 이 환경(`conf/application.yml`)에는 `spring.cloud.dataflow.client.server-uri`가 채워져 있지 않아, 지금 이 절차는 실제로 동작 검증된 적이 없다(6.3절 참고) - SCDF 서버를 붙이는 SI 프로젝트를 위한 훅으로 남아있는 코드다.

### 7.3 방법 3 - REST API로 제어 (`RestApiRunner`, `dstone-batchadmin` 연동)

`dstone-batchadmin`(8.문서)이 배치 서버를 원격 조작할 때 실제로 호출하는 창구다 - `auto-register-jobs: true`로 기동해 모든 `@AutoRegJob` 잡이 이미 `JobRegistry`에 올라가 있는 상태를 전제로 동작한다. `net.dstone.batch.common.runner.RestApiRunner`가 공통 경로 `/batch` 아래에 다음 엔드포인트를 제공한다:

| Method(전부 `@RequestMapping`, GET/POST 모두 허용) | 경로 | 설명 |
|---|---|---|
| | `/batch/healthCheck` | 헬스체크 - `BatchStatus.STARTED` 고정 응답 |
| | `/batch/registerJobs` | `@AutoRegJob`이 붙은 잡 **전체**를 `JobRegistry`에 등록 |
| | `/batch/registerJob/{jobName}` | 특정 잡 하나만 `JobRegistry`에 등록 |
| | `/batch/getJobs` | `JobRegistry`에 등록된 잡 이름 목록 조회 |
| | `/batch/startJob/{jobName}` | 잡 실행 - 미등록 상태면 먼저 자동 등록 후 실행 |
| | `/batch/stopJob/{jobExecutionId}` | 실행 중인 잡에 중지 신호 전송(현재 처리 중인 청크 완료 후 중지) |
| | `/batch/statusJob/{jobExecutionId}` | 실행 상태/시작·종료 시각 조회 |
| | `/batch/restartJob/{jobExecutionId}` | 실패한 실행을 이어서 재시작 |
| | `/batch/abandonJob/{jobExecutionId}` | 실행을 포기(Abandon) 처리 - 이력은 남기고 재시작 불가 상태로 전환 |
| | `/batch/unregisterJob/{jobName}` | `JobRegistry`에서 잡 등록 해제 |
| | `/batch/deleteJob/{jobExecutionId}` | `JobExecution`/`StepExecution` 이력을 DB에서 물리 삭제 |
| | `/batch/deleteJobInstance/{jobInstanceId}` | `JobInstance`와 그에 딸린 모든 실행 이력을 DB에서 통째로 물리 삭제 |

> 💡 **왜 `startJob`은 호출하자마자 `"status": "STARTED"`로 바로 응답할까?** `ConfigJob.java`가 `JobLauncher` 빈을 **두 개** 등록해두기 때문이다 - 기본 `jobLauncher`(`SyncTaskExecutor`, 잡이 끝날 때까지 호출 스레드가 블로킹, 옛 Spring Batch 기본 `SimpleJobLauncher`와 동일한 동작)와 `asyncJobLauncher`(`SimpleAsyncTaskExecutor`, 스레드를 새로 띄우고 즉시 리턴). `RestApiRunner.startJob()`은 `baseService.startJobExecution(..., true)`처럼 `asyncYn=true`로 호출해 **항상 async 쪽**을 쓰므로, HTTP 응답은 배치가 끝나길 기다리지 않고 곧바로 돌아온다 - 이후 진행 상황은 `statusJob`으로 폴링해서 확인해야 한다. 반대로 7.1절의 CLI 실행(`ScdfTaskRunner`)은 `asyncYn` 인자를 생략(`startJobExecution(transactionId, job, jobParameters)` 3-arg 오버로드, 기본값 `false`)해 **sync 쪽**을 쓰므로 프로세스가 잡 종료까지 대기했다가 끝난다.

```mermaid
sequenceDiagram
    participant Admin as dstone-batchadmin
    participant Rest as RestApiRunner(/batch/**)
    participant Svc as BaseService
    participant Async as asyncJobLauncher
    participant Reg as JobRegistry

    Admin->>Rest: POST /batch/startJob/{jobName}
    Rest->>Svc: isRegisteredJob? → registerJob(jobName)
    Svc->>Reg: (미등록 시) JobRegistry.register
    Rest->>Svc: startJobExecution(txId, job, params, asyncYn=true)
    Svc->>Async: jobLauncher.run(job, params)
    Async-->>Svc: JobExecution(STARTED) 즉시 리턴
    Svc-->>Rest: JobExecution
    Rest-->>Admin: 200 OK { status: STARTED, jobExecutionId }
    Note over Async: 실제 Step 실행은 별도 스레드에서 계속 진행
    Admin->>Rest: GET /batch/statusJob/{jobExecutionId} (폴링)
    Rest-->>Admin: 최신 상태/시작·종료시각
```

---

## 8. 샘플 잡 목록

| 잡 이름(`@AutoRegJob(name=...)`) | 디렉토리 | 설명 |
|---|---|---|
| `sampleJob` | `job001/` | Tasklet, Chunk, Flow, Split 종합 예제 |
| `tableDataGenType01Job` | `job002/` | Tasklet으로 테이블에 샘플 데이터 Insert |
| `tableDataGenType02Job` | `job002/` | Insert 전 기존 데이터를 먼저 Delete하는 변형 |
| `tableUpdateType01Job` | `job003/` | `TableItemReader`(프레임웍 공통 컴포넌트) 기반 Update |
| `tableUpdateType02Job` | `job003/` | `TableUpdateType01Job`의 변형(파라미터/조건 다름) |
| `tableUpdateType03Job` | `job003/` | 공통 `TableItemReader` 대신 `MyBatisPagingItemReaderBuilder`를 직접 써서 페이징 Reader를 구성하는 예제 |
| `fileDataGenJob` | `job004/` | 파일 데이터 생성 예제 |
| `fileCopyType01Job` | `job005/` | 파일 복사 예제 |
| `fileCopyType02Job` | `job005/` | `FileCopyType01Job`의 변형 |
| `fileToTableJob` | `job006/` | 파일 → 테이블 적재 변환 |
| `tableToFileJob` | `job006/` | 테이블 → 파일 추출 변환 |

> 실행 예시: `java -jar -Dspring.batch.job.names=tableUpdateType03Job target/dstone-batch-1.0.0-SNAPSHOT.jar` (7.1절) 또는 `POST /batch/startJob/tableUpdateType03Job`(7.3절).

---

## 9. Spring Batch 아키텍처

```
Job
├── Step 1 (Tasklet)
│     └── 단순 작업 단위
├── Step 2 (Chunk-Oriented)
│     ├── ItemReader   (데이터 읽기)
│     ├── ItemProcessor (데이터 변환/필터링)
│     └── ItemWriter   (데이터 저장)
└── Flow (여러 Step 묶음)
      └── SplitFlow (병렬 Flow)
```

**트랜잭션**: 각 청크(Chunk) 단위로 트랜잭션을 커밋하여 대용량 데이터 처리 시 안정성 확보

---

## 10. 빌드

```bash
cd dstone-batch
mvn clean package

# 실행 가능한 JAR 생성 위치
# target/dstone-batch-1.0.0-SNAPSHOT.jar
```

### 10.1 VM 스타일 운영 (bin/*.sh)

`dstone-batch`는 systemd에 등록하지 않고 `dstone-batch/bin/{startApp,stopApp,statusApp}.sh` 쉘 스크립트로만 기동/중지한다. 설계 배경과 CI/CD 연동은 [03.cloud-architecture.md](../00.project/03.cloud-architecture.md) 참고.

> 전체 모듈 빌드 명령, 배포 방식, CI/CD 파이프라인 종합 정리는 [02.build.md](../00.project/02.build.md) 참고.
