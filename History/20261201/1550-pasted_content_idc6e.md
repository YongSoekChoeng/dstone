# pasted_content_idc6e

> 생성일시: 2026-12-01 15:50

## 질문

<pasted_content id="c6e1">
아래의 디렉토리에 dstone-boot 프레임워크형식으로 개발하려고 해. 네 계획을 먼저 이야기 해줘.
dstone-boot 를 그대로 이용할 수 있다면 (dstone-common.jar, dstone-boot.jar) 형식으로 참조하게 해도 되고.
/app/testB2bApp
일단 가장 기본적인 형태로 만들었으면 해. 
추후 세부기능은 dstone-ai-engine 을 이용해서 개발을 진행하고자 해.
작업이 끝나면 아래의 깃허브에 올려줘.
깃허브 : git@github.com:YongSoekChoeng/testB2bApp.git
</pasted_content id="c6e1">

---

## 답변

먼저 대상 디렉터리와 `dstone-boot` 구조를 확인한 다음 계획을 말씀드리겠습니다.

---

## 답변

## testB2bApp 개발 계획

아직 아무 파일도 만들지 않았습니다.

### 확인한 상태
- `/app/testB2bApp`은 빈 디렉터리이고 git 저장소가 아닙니다.
- GitHub 저장소는 SSH로 접속되며, 조회되는 브랜치가 없어 빈 저장소로 보입니다.

### 참조 방식: `dstone-common`만 참조
`dstone-boot.jar`는 참조하지 않는 편이 낫습니다.
- `dstone-boot`는 실행용 WAR라서 라이브러리 jar를 만들려면 `dstone-boot`를 고쳐야 합니다.
- 분석기와 샘플 코드, 무거운 의존성(weka, tess4j, Google API 등)이 함께 따라옵니다.
- 데이터소스 3개(`common`/`sample`/`analyzer`)가 코드에 고정돼 있습니다.

그래서 `dstone-common.jar`는 참조하고, `dstone-boot`의 뼈대(Base 클래스, 설정, 로그인)만 새 패키지 `net.dstone.b2b`로 가져와 정리하겠습니다.

jar와 부모 pom은 프로젝트 안의 `repo/`(파일 Maven 저장소)에 넣겠습니다. 이렇게 하면 clone만 받아도 빌드되고, `dstone-ai-engine`이 다른 환경에서 리비전 빌드를 해도 라이브러리를 찾을 수 있습니다. jar는 갱신 스크립트로 다시 복사합니다.

### 구성

| 항목 | 내용 |
|---|---|
| 기술 | Java 21, Spring Boot 4.1, WAR, MyBatis, JSP |
| DB | MySQL, 새 스키마 `testb2bdb`와 전용 계정 |
| 포트 | 9081 |
| 기능 | 로그인/로그아웃, 초기 비밀번호 변경, 메인 레이아웃, 사용자 관리(조회·페이징·등록·수정·삭제) |
| 인증 | Spring Security, 비밀번호는 `EncUtil` 암호화 |
| 제외 | Redis, Kafka, RabbitMQ, WebSocket, 소셜 로그인, 분석기, 샘플 |
| 실행 | `bin/startApp.sh`, `stopApp.sh`, `statusApp.sh` |

사용자 관리는 이후 업무 화면을 만들 때 따라 할 **기준 예제**로 삼겠습니다. Controller → Service → Dao → Mapper XML → JSP 구조를 하나로 통일합니다.

### `dstone-ai-engine` 개발 대비
- 테스트 서버가 외장 Tomcat 11에 올려도 뜨도록 설정 파일 로딩을 맞춥니다. `dstone-boot`는 `main()`에서 설정 위치를 지정하므로 그대로 옮기면 안 됩니다.
- DB 생성·초기 데이터 SQL은 `db/`에 둡니다.
- `README.md`에 구조, 명명 규칙, 화면 추가 절차를 적습니다. 나중에 프로젝트 Skill의 바탕이 됩니다.
- AI 엔진의 프로젝트 등록과 Skill 작성은 이번 범위에서 빼고 다음 단계로 진행합니다.

### 진행 순서
1. 뼈대와 `pom.xml`을 만들고 빌드합니다.
2. DB 스크립트를 작성해 스키마를 만듭니다.
3. 로그인, 메인, 사용자 관리를 구현합니다.
4. 9081 포트에 띄워 화면과 API를 확인하고, 외장 Tomcat 기동도 점검합니다.
5. 비밀값이 평문으로 남지 않았는지 확인한 뒤 `main`에 커밋·푸시합니다. `dstone-boot` 설정에 있는 소셜 로그인 키 등은 옮기지 않습니다.

`/app/dstone`의 파일은 수정하지 않습니다.

### 확인해 주세요
1. **참조 방식:** `dstone-common`만 참조하고 jar를 `repo/`에 넣는 방식이 괜찮은가요?
2. **DB:** 로컬 MySQL에 `testb2bdb`와 계정을 새로 만들어도 되나요?
3. **기능 범위:** 위 기능이면 충분한가요? 거래처, 권한·메뉴 관리, 공통코드처럼 처음부터 필요한 것이 있으면 알려 주세요.

"그대로 진행"이라고 하시면 위 안대로 시작하겠습니다.
