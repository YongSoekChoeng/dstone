# 검출 목록 일괄 조치 Workflow 계획 (2026-12-25 설계 완료, 구현 전 · Opus 설계 · Sonnet 구현)

점검 도구가 낸 검출 목록(보안 취약점, 품질 결함, 라이브러리 CVE)을 받아 대상 앱의 소스·설정·빌드 파일을 고치는 Workflow 계획입니다.
**코드·정의 파일은 아직 없습니다.** 설계는 Opus가 했고, 구현은 Sonnet이 이 문서의 12장 작업 항목을 차례로 진행합니다(사용자 결정, 토큰 비용). 이어서 할 때는 14장부터 읽습니다.

- 12-24: 첫 논의. 방향만 정했습니다(건 단위가 아니라 패턴 단위, 범용 Workflow, 테스트 서버 확인은 선택).
- 12-25 오전: 시험 앱 한 개(129건)로 분포를 처음 봤습니다.
- 12-25 오후: 사용자 지적을 받아들였습니다. "한 현장의 분포에 맞춰 설계하지 말고, 필요한 경우를 모두 대응할 수 있게, 대응 방식이 충분히 똑똑해야 한다." 그래서 구조가 서로 다른 시험 앱 8개를 같은 도구로 점검해 13,429건을 모았고, 그 자료로 이 계획을 다시 세웠습니다.

## 1. 시험 자료

| 항목 | 내용 |
|---|---|
| 앱 | 8개. Spring Boot와 레거시 Spring, 사내 프레임워크, 빌드 파일 없이 배포 트리만 있는 앱, 리치 클라이언트 화면 연동, SPA 화면 |
| 도구 | SpotBugs + Find Security Bugs(class 분석), SonarQube Community(소스 분석), OWASP Dependency-Check(라이브러리 CVE) |
| 건수 | 13,429건 = SpotBugs 10,629 + SonarQube 2,025 + Dependency-Check 775 |
| 규칙 | 소스 검출 규칙 226개. 상위 약 25개가 85%를 차지하고, 124개 규칙은 한 앱에서만 나옴 |
| 위치 | 결과 원본은 점검 PC `C:\DEV\SEC\ZZ.Reports\<앱>\20261225-001\`, 기준 건수·분석 스크립트·규칙별 대응표는 `ZZ.Reports\00.분석자료\`(저장소 밖, 앱 이름 포함) |

## 2. 자료에서 알게 된 것

### 2.1 절반 넘게 코드를 고치지 않고 끝난다
처리 방식을 붙여 보면 이렇습니다(6장의 갈래, 규칙별 대응표 기준).

| 갈래 | 건수 | 비율 | 사람이 볼 묶음 |
|---|---|---|---|
| 걸러내기(참고용·중복·정책·구조 기준) | 7,542 | 56% | 약 50 |
| 공통 조치(공통 부품·설정·라이브러리) | 1,413 | 11% | 약 300 (라이브러리는 앱×라이브러리 단위) |
| 기계적 변환 | 3,033 | 23% | 약 60 |
| 개별 판단 | 1,367 | 10% | 파일 약 450 |
| 사람 조치(비밀값 교체) | 74 | 1% | 15 |

그래서 **가장 중요한 기능은 고치기가 아니라 거르기와 판정**입니다. 처음 계획은 고치는 쪽에 무게를 뒀는데, 순서를 바꿉니다.

### 2.2 같은 문제를 여러 번 센다
- **도구끼리 같은 위치를 센다.** HTTP 메서드를 제한하지 않은 진입점을 두 도구가 똑같이 878건씩 셉니다. 파일은 222개 모두 같은데 **줄 번호는 하나도 맞지 않습니다**(한쪽은 어노테이션 줄, 한쪽은 메소드 본문 줄). 그래서 위치는 줄이 아니라 **메소드 단위**로 맞춥니다.
- **규칙 이름이 달라도 고칠 모양이 같다.** 예외 스택을 표준 출력으로 찍는 한 줄을 한 도구는 "디버그 기능", 다른 도구는 "오류 메시지 노출"로 셉니다(겹치는 파일 51개). 그래서 묶기는 규칙 이름이 아니라 **고칠 코드 모양** 기준으로 한 번 더 합칩니다.

### 2.3 구조를 보면 한 번에 판정된다
- 내부 표현 노출, 직렬화 ID 누락, 이름 규칙 위반 같은 규칙은 검출의 **94~98%가 데이터 운반 클래스**에 몰려 있습니다. 클래스가 데이터 운반용인지는 dstone-knowledge가 이미 압니다(`analysis_symbol.layer`, `layer_confidence`). 구조 하나로 수천 건을 한 묶음으로 판정할 수 있습니다.
- 데이터 운반 클래스의 필드·메소드 이름은 **DB 칼럼, 매퍼 결과, 화면 필드와 묶인 계약**인 경우가 많습니다. 이름 규칙을 맞추려고 바꾸면 바인딩이 깨집니다. 바꿀지는 dstone-knowledge의 매퍼·화면 연결로 판단하고, 연결이 있으면 바꾸지 않습니다.

### 2.4 프로젝트 관례와 부딪치는 규칙이 있다
넓은 예외 선언(`throws Exception`), 필드 주입처럼 도구는 결함으로 보지만 프로젝트는 일부러 그렇게 쓰는 것, 그리고 생성자 예외·외부에 열린 필드처럼 고치는 위험이 얻는 것보다 큰 것을 합쳐 26%입니다. 이런 것은 고치지 않고 **프로젝트 정책**으로 받아들이고, 사유와 함께 점검 도구의 예외 설정으로 남깁니다. 한 번 정하면 다음 회차와 다른 프로젝트에서도 다시 씁니다.

### 2.5 위험한 것은 공통 부품에 모여 있다
경로 조작 검출의 89%, 약한 암호 설정의 100%가 공통·유틸 경로에 있고, 규칙마다 상위 3개 파일이 75~100%를 차지합니다. 공통 부품 한 곳을 고치면 호출하는 쪽 수십 곳이 같이 풀립니다.

### 2.6 기계적 변환에도 세 종류가 있다
| 종류 | 예 | 필요한 것 |
|---|---|---|
| 단순 | 죽은 대입·안 쓰는 private 메소드 지우기, 직렬화 ID 넣기, 기본 인코딩 명시 | 레시피만 |
| 문맥 필요 | 진입점에 HTTP 메서드 지정 | **호출하는 쪽이 어떤 메서드로 부르는지**. dstone-knowledge가 SPA 화면 호출의 메서드(`verb`)를 갖고 있고, 리치 클라이언트는 규칙 파일의 관례로 안다. 모르면 추측하지 않고 확인 필요로 남긴다 |
| 동작 변화 | 숫자 객체를 `equals`(자릿수까지 비교)에서 `compareTo`로 | 지금 동작이 바뀐다. 잠재 결함을 고치는 것일 수도 있지만 자동 적용하지 않고 '동작 변화' 표시를 붙여 사람이 정한다. 테스트 서버 확인 후보 |

### 2.7 사람만 할 수 있는 것이 있다
- **비밀값**: 소스에서 설정·환경 변수로 빼내는 것은 기계적으로 할 수 있지만, 이미 드러난 값을 **새 값으로 바꾸는 일은 사람이 합니다.** 보고서에는 위치만 적고 값은 옮기지 않습니다.
- **암호 방식 변경**: 저장된 데이터와 호환이 깨집니다. 방식 결정과 기존 데이터 이관은 사람이 정합니다.
- **라이브러리 major 변경**: API가 바뀝니다. 버전을 읽을 수 있었던 241건 중 208건은 같은 major 안에서 풀리고, 29건은 major 변경이 필요했습니다.

### 2.8 라이브러리 조치 경로는 여섯 가지다
같은 CVE라도 앱의 빌드 모양에 따라 고칠 곳이 다릅니다. 시험 자료에 여섯 가지가 모두 나왔습니다.
1. 직접 선언한 의존성의 버전
2. 버전 속성(`<spring.version>` 같은 속성 한 줄)
3. 부모 pom이나 BOM 버전(한 줄로 수십 건)
4. 하위 의존성 버전 고정(Maven `dependencyManagement`, Gradle constraint)
5. npm `overrides`
6. 빌드 파일 없이 배포 폴더의 jar 파일 교체

**해결 버전은 계산할 수 있습니다.** 결과 파일의 영향 범위(`versionEndExcluding`)와 현재 버전으로 최소 안전 버전을 LLM 없이 구합니다. 다만 jar 이름이나 패키지 정보(purl)가 없으면 현재 버전을 못 읽습니다(이번 자료의 절반 이상). 그런 것은 jar 안의 `MANIFEST.MF`·`pom.properties`로 보충합니다. 이름 매칭 오탐(다른 제품의 CPE에 걸린 것)도 실제로 나왔으므로 오탐 판정 묶음이 필요합니다.

### 2.9 점검할 수 있는 상태부터 만들어야 한다
시험 앱 8개 중 4개는 빌드 산출물이 소스보다 오래됐고, 2개는 보통 방법으로 빌드할 수 없었습니다(사설 저장소 차단, 소스에 없는 클래스 참조, 빌드 파일 없음). 오래된 class로 점검하면 이미 고친 것이 다시 나오고, 불완전한 class로 점검하면 결과가 왜곡됩니다.
그래서 Workflow 시작에 **기준선 단계**를 둡니다. 산출물이 소스보다 새것인지 확인하고, 프로젝트 설정의 빌드 방법으로 기준선 class를 만들고, 컴파일 오류 비율을 결과 신뢰도로 기록합니다. 조치 뒤의 컴파일 확인과 재점검도 같은 기준선으로 합니다(`JavaCompileTool`은 바뀐 파일만 원본 class에 겹쳐 컴파일하므로 기준선 class가 꼭 있어야 합니다).

### 2.10 재점검은 싸다
같은 PC에서 가장 큰 앱(class 약 2,200개, 33만 줄)도 SpotBugs 약 2분, SonarQube 약 3분, Dependency-Check(데이터 갱신 없이) 30초 안팎이었습니다. LLM 호출보다 훨씬 싸므로 **묶음마다 재점검으로 확인하는 것을 첫 단계에 넣습니다**(처음 계획은 두 번째 단계였습니다).
도구 한계도 같이 보고합니다. 예를 들어 이번 SonarQube Community 빌드에는 Java 보안 핫스팟 규칙이 0개라서 핫스팟 0건은 "없음"이 아니라 "안 봄"입니다.

### 2.11 규칙은 미리 코딩할 수 없다
규칙 226개 중 124개가 한 앱에서만 나왔습니다. 현장마다 또 다른 규칙이 나옵니다. 그래서 규칙별 처리를 Java나 정의 파일에 미리 적지 않습니다. **처리 방식은 실행 중에 Agent가 근거(가이드 문서, 코드 구조)를 보고 고르고, 사람이 승인한 판정과 레시피를 데이터로 쌓아** 다음 회차에 먼저 꺼내 씁니다.

## 3. 바뀐 결정

| 처음 계획 | 다시 세운 계획 | 근거 |
|---|---|---|
| 고치기가 중심 | 거르기와 판정이 중심, 고치기는 그 뒤 | 2.1 |
| 묶기는 규칙·파일 단위 | 위치는 메소드 단위, 묶기는 고칠 모양 단위로 한 번 더 합침 | 2.2 |
| 판정은 Agent가 묶음마다 | 구조 기준(레이어, 매퍼·화면 연결)으로 먼저 판정하고, 남은 것만 Agent | 2.3 |
| 오탐은 묶음마다 사람이 | 프로젝트 정책 파일로 남기고 다음에 재사용 | 2.4, 2.11 |
| 라이브러리 교체는 두 번째 단계 | 첫 단계. 해결 버전 계산과 여섯 가지 조치 경로 | 2.8 |
| 재점검은 두 번째 단계 | 첫 단계. 묶음마다 | 2.10 |
| 일괄 변환은 정해 둔 동작 목록 중 고르기 | 코드 모양 그대로 쓰는 레시피(7장) | 사용자 지적, 2.11 |
| JavaParser는 실제 분포를 보고 결정 | 레시피 엔진은 언어 부품을 끼우는 구조. 첫 부품은 Java(검출의 대부분) | 2.1 |
| 입력은 점검 결과 파일만 | 기준선 단계에서 빌드·신뢰도부터 확인 | 2.9 |
| 도구별 형식을 그대로 읽는 부품 네 개 | 입력은 두 겹: 바깥은 SARIF 권장, 안쪽은 고정 형식. 변환 step만 도구를 앎(5장) | 사용자: 현장은 도구를 한두 개만 쓴다 |
| 도구 간 중복 합치기가 중심 기능 | 선택 기능. 도구를 하나만 쓰면 거의 할 일이 없음 | 같은 이유 |
| AI와 Tool의 경계를 단계마다 감으로 | 기준을 먼저 정하고 step마다 이유를 적음(4장, 8장) | 사용자 질문 |

### 3.1 dstone-knowledge에 미리 있어야 할 것
| 자료 | 쓰는 곳 | 이 PC의 상태(12-25) |
|---|---|---|
| 수정 가이드 문서 묶음 | 묶음 판정·레시피 Agent의 근거(`knowledgeSearchDocs`). 요청서에 묶음 이름을 적음 | `security-guide`: KISA 진단가이드·개발보안 가이드(2021), OWASP Cheat Sheet 20개 |
| 대상 앱의 분석 결과 | 사실 덧붙이기(레이어, 메소드, 호출 관계, 매퍼·화면 연결, 진입점 HTTP 메서드) | 시험 앱 8개 중 6개 분석됨 |

knowledge의 분석 리비전은 점검한 소스와 같은 시점이어야 합니다(다르면 줄·메소드가 어긋남). 기준선 step이 리비전 시각과 소스 시각을 비교해 신뢰도에 넣습니다.
점검 결과, 점검 규칙 설명, 정책·판정·레시피는 knowledge에 올리지 않습니다. 건마다 정확히 맞춰야 하는 자료라 Tool과 데이터 파일이 다룹니다.

## 4. AI에게 맡길 것과 Tool로 할 것

### 4.1 기준
> **답이 하나로 정해지는 일은 Tool, 근거를 읽고 골라야 하는 일은 AI.**
> **AI가 고른 것은 데이터(판정·레시피·변환 규칙)로 남기고, 그 데이터를 실행하고 확인하는 것은 Tool.**

아래 중 하나라도 해당하면 Tool이 맡습니다.

| AI가 약한 곳 | 이 과제의 예 |
|---|---|
| 양: 1만 건을 한 번에 볼 수 없고, 나눠 보면 비용이 커진다 | 읽기, 세기, 묶기 |
| 정확한 계산: 세기·비교에서 그럴듯하게 틀린다 | 건수, 버전 비교, 해결 버전 |
| 같은 일을 똑같이 반복: 위치마다 조금씩 다르게 고친다 | 레시피를 모든 위치에 적용 |
| 안 보이는 사실: 주지 않은 사실은 지어낸다 | 타입, 레이어, 호출하는 HTTP 메서드, 매퍼·화면 연결 |
| 자기 검증: 자기가 고친 것을 맞다고 한다 | 고쳐졌는지는 컴파일·재점검이 판정 |
| 바깥에 남는 일: 통제돼야 한다 | 파일 쓰기, 빌드, 점검 도구 실행 |

아래에 해당하면 AI가 맡고, Tool로 만들지 않습니다.

| AI가 잘하는 곳 | 이 과제의 예 |
|---|---|
| 경우가 끝없이 많다 | 규칙 226개 중 124개가 한 앱에만 나옴 → 규칙별 처리를 미리 코딩하지 않음 |
| 글로 된 근거를 읽는다 | 수정 가이드 문서 |
| 처음 보는 코드를 이해한다 | 그 앱의 공통 부품·관례 찾기 |
| 근거를 따져 고른다 | 고칠지, 정책으로 받아들일지, 오탐인지 |
| 사람에게 설명한다 | 승인 화면의 묶음 설명, 보고서 글(수치는 Tool이 채움) |

### 4.2 경계는 고정이 아니다
AI에게 맡긴 일에서 같은 실수가 되풀이되면 Tool로 옮기고, Tool로 만들려는데 경우가 끝없이 늘면 AI에게 돌려줍니다. 고치기 전에는 `ai-engine-agent-principles.md`의 실패 분류(엔진/입력/Tool/Workflow 구조/Skill/모델/프롬프트)를 먼저 합니다.

## 5. 입력 형식: 두 겹

### 5.1 바깥: 현장에 권하는 형식 = SARIF
현장에는 "점검 결과는 SARIF 2.1.0으로 주세요"라고 안내합니다. 대부분의 점검 도구가 SARIF를 냅니다(SpotBugs `-sarif`, Dependency-Check `--format SARIF`). SARIF를 못 내는 도구는 그 도구의 형식 부품을 따로 둡니다. 첫 단계에서 따로 두는 것은 SonarQube issues JSON(`/api/issues/search` 응답) 하나입니다.
Dependency-Check SARIF에는 영향 범위(`versionEndExcluding` 등)도, 라이브러리 버전·purl·CWE도 없습니다(12-25 확인). 그래서 Dependency-Check만은 JSON(`--format JSON`)을 받습니다(`DependencyCheckJsonFormat`). SARIF만 넣어도 건수는 맞지만 해결 버전을 계산하지 못하고, 둘 다 넣으면 두 번 세므로 변환이 경고를 냅니다.
SpotBugs SARIF에는 지문(`fingerprints`)이 없어 `sourceKey`가 비어 있습니다. 전후 비교는 규칙+파일+메소드로 합니다.

### 5.2 안쪽: 고정 형식(검출 한 건 = JSON 한 줄, 파일은 JSON Lines)
변환 step만 도구를 압니다. 그 뒤의 step은 이 형식만 읽습니다.

| 칸 | 뜻 | 채우는 곳 |
|---|---|---|
| `id` | 회차 안에서 유일한 값(원본 키가 있으면 그것으로 만든 해시) | 변환 |
| `tool`, `toolVersion` | 점검 도구 이름·버전(값으로만 들고, 어떤 Tool도 이 값으로 분기하지 않음) | 변환 |
| `rule`, `ruleName`, `category`, `severity` | 규칙 id·이름, 도구가 준 분류, 심각도(원본 값) | 변환 |
| `level` | 심각도를 네 단계(`high`/`medium`/`low`/`info`)로 맞춘 값 | 변환(형식 부품마다 대응) |
| `targetKind` | `source`(소스 위치) / `component`(라이브러리) | 변환 |
| `file`, `line`, `endLine` | 소스 루트 기준 상대경로와 줄 | 변환 |
| `className`, `methodName` | 원본에 있으면 | 변환, 없으면 사실 덧붙이기 |
| `component`, `componentVersion`, `purl` | 라이브러리 이름·버전 | 변환, 비면 사실 덧붙이기(jar의 `MANIFEST.MF`·`pom.properties`) |
| `message` | 도구 메시지 | 변환 |
| `sourceKey` | 원본 안에서 같은 건을 가리키는 키(SARIF `fingerprints`/`partialFingerprints`, SonarQube `key`) | 변환 |
| `raw` | 원본 속성 중 뒤에서 쓸 수 있는 것(규칙 도움말 링크, CWE, 영향 범위) | 변환 |
| `facts` | 레이어·확실성, 메소드 단위 위치, 공통 부품 여부, 매퍼·화면 연결, 해결 버전·조치 경로 | 사실 덧붙이기 |
| `groupKey`, `disposition` | 묶음 키, 처리 결과(정책 거름·판정 갈래) | 묶기, 정책 적용 |

목록 파일은 작업 폴더의 `remediation/` 아래에 둡니다. state에는 파일 경로와 요약(건수, 묶음 목록)만 저장합니다. 1만 건 목록을 state에 넣지 않습니다.

## 6. 처리 갈래

| 갈래 | 세부 | 결과물 |
|---|---|---|
| 걸러내기 | 참고용 규칙 / 도구 간 중복 / 프로젝트 정책 / 구조 기준 / 오탐 | 점검 도구 예외 설정(도구별 형식) + 사유, 프로젝트 정책 파일 |
| 공통 조치 | 공통 부품 고치기 / 설정 바꾸기 / 라이브러리 버전 | 바뀐 파일. 공통 부품을 고쳐도 도구가 호출하는 쪽을 계속 세면 그 사유를 예외 설정에 남김 |
| 기계적 변환 | 단순 / 문맥 필요 / 동작 변화 | 레시피 + 바뀐 파일 + 못 고친 위치 목록 |
| 개별 판단 | 나머지 | Agent가 파일 단위로 고친 파일 |
| 사람 조치 | 비밀값 교체 / 호환성 결정 / major 업그레이드 | 결정 필요 사항(`ai-engine-decisions.md`)으로 넘김 |

## 7. 레시피와 레시피 적용 Tool

### 7.1 하는 일
고치는 법 하나를 받아 그 모양이 있는 모든 위치에 똑같이 적용합니다. 무엇을 어떻게 고칠지는 Agent가 정하고 사람이 승인합니다. 이 Tool은 옮겨 적기만 하고, 모양이 안 맞는 곳은 억지로 고치지 않고 "못 고침"으로 돌려줍니다.

### 7.2 레시피 모양
정해 둔 동작 목록에서 고르는 방식은 목록에 없는 모양이 나올 때마다 Java를 더해야 하므로 범용이 아닙니다. 대신 **고치기 전 모양과 고친 뒤 모양을 코드 그대로, 빈칸(`$이름`)을 넣어** 적습니다. 규칙 파일의 원칙("코드 모양 그대로 적는다")과 같습니다.

```yaml
id: R-03
bundle: B-12            # 대상 묶음
language: java
find: $X.equals($Y)
replace: $X.compareTo($Y) == 0
where:
  - { hole: X, type: <숫자 객체 타입> }
skipWhen: []            # 이미 고쳐진 모양
mark: behaviorChange    # 동작 변화 표시(자동 적용 금지 대상)
imports: []             # 더할 import
```

```yaml
find: "@RequestMapping(value = $PATH)"
replace: "@RequestMapping(value = $PATH, method = $VERB)"
where:
  - { hole: VERB, from: fact, fact: callerHttpMethod }   # 사실 덧붙이기가 채운 값. 없으면 그 위치는 '확인 필요'
```

`where`에 쓸 수 있는 것: 빈칸의 타입, 둘러싼 메소드·클래스·어노테이션, 검출 건의 `facts` 값. Tool은 레시피의 규칙 이름이나 도구 이름을 보지 않습니다.

### 7.3 '똑똑하다'의 조건
1. 문맥을 안다: 이름만 같은 다른 클래스의 메소드는 건드리지 않는다(Java는 타입 해석).
2. 앱에 있는 것을 먼저 쓴다: 이스케이프·경로 검증·로깅 같은 부품은 그 앱의 공통 부품을 찾아 빈칸에 넣는다(레시피 Agent가 knowledge로 찾음).
3. 스스로 확인한다: 표본 몇 곳 → 컴파일 → 그 파일만 재점검. 통과해야 전체에 적용.
4. 실패에서 한 번 배운다: 표본 실패 이유를 레시피 Agent에게 돌려줘 한 번 고친다. 그래도 안 맞는 곳은 개별 판단으로.
5. 다음에 다시 쓴다: 승인된 레시피·판정을 쌓아 두고 먼저 꺼내 쓴다.

### 7.4 언어 부품
| 부품 | 맡는 것 | 단계 |
|---|---|---|
| Java | 소스 대부분. JavaParser + `LexicalPreservingPrinter`(바꾼 곳만 다시 씀) | 첫 단계 |
| XML·설정 | 매퍼, 스프링·서블릿 설정, properties, yml(`SafeXml` + 줄 단위) | 두 번째 단계 |
| JSP·JS·TS | 화면. 외부 구조 검색·치환 도구를 부품으로 끼울지는 라이선스·폐쇄망 설치 확인 뒤 | 두 번째 단계 |

빌드 파일(pom·gradle·package.json) 편집은 레시피가 아니라 라이브러리 조치 Tool이 맡습니다(2.8의 여섯 경로).
OpenRewrite는 엔진은 Apache 2.0이지만 일부 레시피 묶음의 라이선스가 바뀌어 판매 제품에 넣기 어려울 수 있습니다. 쓰게 되면 그때 다시 확인합니다.

## 8. Workflow와 step

도표: claude.ai 아티팩트 "검출 목록 일괄 조치 Workflow"(흐름도와 step별 역할표, 사용자 계정에만 보임). 아래 표가 원본입니다.

- Workflow id(가칭): `finding-remediation-workflow`, 정의 파일 `conf/definitions/workflows/remediation/finding-remediation-workflow.yml`
- 입력: 작업 폴더 절대경로 하나(sm-workflow와 같은 방식). 폴더 안에 `00.request.md`(프로젝트ID, 가이드 문서 묶음 이름, 회차 범위, 빌드 방법, 재점검 명령, 테스트 서버 확인 여부)와 `scan/`(결과 파일들)
- 결과: 작업 폴더의 `dev-resources/`(바뀐 파일), `remediation/`(목록·묶음·판정·레시피·보고서 원본), 사람용 보고서
- step id는 `stepNN`으로 한 번 정하면 바꾸지 않습니다. 새 step은 최댓값+1. 흐름 순번은 name 앞의 `NN-`

| id | name | 종류 | 쓰는 것 | 단계 | 왜 이쪽인가 |
|---|---|---|---|---|---|
| step01 | 01-요청서 읽기 | TOOL | `readMarkdownSection`(기존) | 첫 | 칸을 그대로 읽는 일 |
| step02 | 02-요청서 확인 | TOOL | `checkData`(기존) | 첫 | 필수 칸·결과 파일 유무는 규칙. `problem`이면 FAIL |
| step03 | 03-기준선 만들기 | TOOL | `compileBaseline`(새) | 첫 | 산출물 신선도, 기준선 class, 오류 비율은 계산. routes `ok`/`lowTrust` |
| step04 | 04-신뢰도 낮음 승인 | APPROVAL | | 첫 | 오류가 많은 기준선으로 계속할지는 사람이(`lowTrust`일 때만). routes 계속/STOP |
| step05 | 05-결과 형식 알아보기 | TOOL | `detectFindingFormat`(새) | 첫 | 형식 판별은 답이 하나. routes `known`→step08, `unknown`→step06 |
| step06 | 06-새 형식 변환 규칙 초안 | AGENT | `finding-format-agent`(새) | 두 번째 | 처음 보는 형식 이해는 AI. 변환은 하지 않고 규칙 초안만 |
| step07 | 07-변환 규칙 승인 | APPROVAL | | 두 번째 | AI가 쓴 규칙이 1만 건에 적용되므로. 반려→step06 |
| step08 | 08-고정 형식으로 변환 | TOOL | `convertFindings`(새) | 첫 | 1만 건을 빠짐없이 똑같이 옮김 |
| step09 | 09-변환 확인 | TOOL | `checkData`(기존) | 첫 | 원본 건수와 같은지, 필수 칸이 찼는지 |
| step10 | 10-사실 덧붙이기 | TOOL | `enrichFindings`(새) | 첫 | 조회·계산. AI에게 맡기면 지어냄 |
| step11 | 11-중복 합치기 | TOOL | `mergeFindings`(새) | 첫 | 메소드 단위·고칠 모양 단위 합치기는 규칙 |
| step12 | 12-정책·지난 판정 적용 | TOOL | `applyFindingPolicy`(새) | 첫 | 이미 정한 것을 다시 씀 |
| step13 | 13-패턴으로 묶기 | TOOL | `groupFindings`(새) | 첫 | 묶고 세기는 계산 |
| step14 | 14-묶음 판정 | AGENT forEach | `finding-judge-agent`(새) | 첫 | 근거를 읽고 갈래를 고름. 판정 안 된 묶음만 |
| step15 | 15-판정 확인 | TOOL + fix | `checkData`(기존), fix `finding-judge-agent` | 첫 | 갈래 값·근거·표본 인용 확인. 모자라면 한 번 고침 |
| step16 | 16-결정 필요 사항 정리 | TOOL | `syncDecisions`(기존) | 첫 | 정책·동작 변화·사람 조치 묶음을 결정 항목으로 |
| step17 | 17-묶음 승인 | APPROVAL | | 첫 | 사람은 묶음 수십 개를 봄. 다시 판정→step14 |
| step18 | 18-예외 설정 쓰기 | TOOL | `writeSuppressions`(새) | 첫 | 승인된 판정을 도구별 예외 형식+사유로 |
| step19 | 19-라이브러리 버전 바꾸기 | TOOL | `updateBuildVersions`(새) | 첫 | 해결 버전·조치 경로는 이미 계산됨 |
| step20 | 20-공통 부품 고치기 | AGENT forEach | `finding-fix-agent`(새) | 첫 | 앱마다 다른 공통 부품 |
| step21 | 21-레시피 만들기 | AGENT forEach | `finding-recipe-agent`(새) | 첫 | 경우가 끝이 없음. 묶음마다 한 번 |
| step22 | 22-표본에 적용 | TOOL | `applyRecipe`(새, `mode: sample`) | 첫 | 옮겨 적기는 똑같아야 함 |
| step23 | 23-표본 확인 | TOOL + fix | `verifyChanges`(새), fix `finding-recipe-agent`, recheck step22 | 첫 | 컴파일·재점검이 판정 |
| step24 | 24-전체에 적용 | TOOL | `applyRecipe`(새, `mode: all`) | 첫 | 고침/건너뜀/못 고침 목록 |
| step25 | 25-개별 수정 | AGENT forEach | `finding-fix-agent`(새) | 두 번째 | 그 자리만의 문맥 |
| step26 | 26-전체 컴파일·재점검 | TOOL + fix | `verifyChanges`(새), fix `finding-fix-agent` | 첫 | 사라짐/남음/새로 생김은 도구가 판정 |
| step27 | 27-바뀐 줄 검토 | AGENT | `finding-review-agent`(새) | 첫 | 도구가 못 보는 의도만 |
| step28 | 28-테스트 서버 확인 | TOOL | 기존 검증 흐름 재사용 검토 | 두 번째 | 선택. 요청서·승인에서 고른 묶음만 |
| step29 | 29-보고서 원본 쓰기 | TOOL | `writeJson`(기존) | 첫 | 수치와 목록은 Tool이 채움 |
| step30 | 30-보고서 문서 그리기 | TOOL | `renderTemplate`(기존) | 첫 | 사람용 문서는 원본에서 그림 |
| step31 | 31-판정·레시피 저장 | TOOL | `writeJson`·`copyFiles`(기존) | 첫 | 다음 회차가 먼저 꺼내 씀 |
| step32 | 32-최종 승인 | APPROVAL | | 첫 | 원본 반영 여부는 사람이 |

모두 32개: AGENT 6, TOOL 22, APPROVAL 4. 첫 단계에서 step06·07·25·28은 건너뜁니다(routes로 우회하거나, 두 번째 단계에서 끼워 넣음).

## 9. 패키지와 클래스 설계

**모든 새 Tool은 `net.dstone.ai.tools.remediation` 아래에 둡니다**(사용자 결정, 12-25). 구조는 기존 Tool과 같습니다. Spring bean인 `XxxTool`(`@AiTool(stepOnly = true)`, 메소드마다 `@Tool`·`@ToolParam`, 바깥을 안 바꾸면 `@ReplaySafe(read, write)`)이 얇게 받고, 일은 Spring을 모르는 순수 클래스가 합니다(`data.DataTool` ↔ `data.DataLogic`, `file.DocumentTool` ↔ `file.MarkdownTemplate`와 같은 모양). 순수 클래스는 서버 없이 단위 시험합니다.

### 9.1 Tool 클래스(Spring bean, `@AiTool(stepOnly = true)`)
| 클래스 | Tool 메소드 | `@ReplaySafe` | 하는 일 |
|---|---|---|---|
| `FindingConvertTool` | `detectFindingFormat(scanDir)` | read `scanDir` | 파일마다 형식 판별 → `{files:[{path, format}], route: known/unknown}` |
| | `convertFindings(scanDir, outputFile, sourceRoot, mappingFile?)` | read `scanDir`,`sourceRoot`,`mappingFile` / write `outputFile` | 고정 형식 JSONL로 변환 → `{count, byTool, byLevel, outputFile}` |
| `FindingSetTool` | `mergeFindings(inputFile, outputFile, keys?)` | read/write | 메소드 단위 위치·고칠 모양으로 합치기 |
| | `applyFindingPolicy(inputFile, outputFile, policyFiles)` | read/write | 정책(참고용·프로젝트 정책·지난 판정) 적용 → `disposition` |
| | `groupFindings(inputFile, outputFile, keys, sampleSize)` | read/write | 묶음 파일 + state용 요약(묶음마다 건수·표본 몇 건) |
| | `compareFindings(beforeFile, afterFile, outputFile)` | read/write | 사라짐/남음/새로 생김 |
| `FindingFactTool` | `enrichFindings(inputFile, outputFile, projectId, sourceRoot, libDirs?)` | (knowledge 읽기뿐이면) read/write | knowledge 조회(레이어, 메소드, 공통 부품 여부, 매퍼·화면 연결, 호출 HTTP 메서드) + 구성요소 해결 버전·조치 경로 |
| `SuppressionTool` | `writeSuppressions(groupFile, decisionsFile, outputDir, formats)` | read/write | 승인된 걸러내기 판정 → 도구별 예외 파일 + 사유 |
| `BuildFileTool` | `updateBuildVersions(groupFile, sourceRoot, overlayDir)` | read `sourceRoot` / write `overlayDir` | 여섯 조치 경로로 빌드 파일 편집(바뀐 파일은 overlay에). jar 교체 경로는 목록만 냄 |
| `RecipeTool` | `applyRecipe(recipeFile, findingsFile, sourceRoot, overlayDir, mode, sampleSize)` | read/write | 레시피 적용 → `{fixed, skipped, failed, changedFiles}` |
| `RemediationCheckTool` | `compileBaseline(sourceRoot, outputDir, buildCommand?, libs?)` | 아님(빌드 실행) | 산출물 신선도, 기준선 class, 오류 비율 → routes `ok`/`lowTrust` |
| | `verifyChanges(sourceRoot, overlayDir, outputDir, scanCommand?, beforeFile, files?)` | 아님(재점검 실행) | `BuildCheckTool.checkBuild` → 재점검 명령(없으면 건너뜀) → 변환 → 비교 → routes `ok`/`problem` |

메소드 이름은 가칭입니다. 이미 있는 Tool 이름(`ConfigTool`이 모으는 전체 목록)과 겹치지 않는지 확인합니다.

### 9.2 순수 클래스
| 클래스 | 하는 일 |
|---|---|
| `Finding` | 고정 형식 한 건(record). 5.2의 칸 |
| `FindingFile` | JSONL 읽기·쓰기(한 줄씩, 전체를 문자열로 만들지 않음) |
| `FindingLevel` | 도구 심각도 → 네 단계 맞추기(형식 부품이 씀) |
| `FindingMerge` | 합치기 규칙(같은 파일 + 같은 메소드 + 같은 고칠 모양) |
| `FindingPolicy` | 정책 파일 모델과 맞추기(규칙·경로·구조 사실·지난 판정 id). 정책 파일 형식은 YAML |
| `FindingGroups` | 묶기(키 칸 목록), 묶음 요약, 표본 고르기(파일이 고르게 섞이게, 무작위 아님·결정적) |
| `FindingCompare` | 전후 비교(`sourceKey` → 없으면 규칙+파일+메소드) |
| `ComponentVersions` | 버전 비교, 영향 범위 → 최소 안전 버전, major 변경 여부, jar에서 이름·버전 읽기 |
| `BuildFileEdit` | pom(직접 선언, 버전 속성, 부모, `dependencyManagement`) / gradle / package.json(`overrides`) 편집. XML은 `SafeXml` |
| `BaselineCheck` | 산출물 신선도(소스 최신 시각 vs class·war·jar), 컴파일 오류 비율 계산 |

하위 패키지 두 개:
- `remediation.format`: 형식 부품. `FindingFormat`(인터페이스: `accepts(File)`, `read(File, FindingSink)`), `SarifFormat`, `SonarIssuesFormat`, 필요하면 `DependencyCheckJsonFormat`, 두 번째 단계 `MappedFormat`(승인된 변환 규칙 파일을 따르는 범용 부품). 부품 목록은 Spring bean 목록으로 모으지 않고 정적 목록으로 둡니다(형식이 늘면 한 줄 더함).
- `remediation.recipe`: `Recipe`(레시피 모델, YAML), `RecipeEngine`(표본/전체, 결과 목록), `LanguagePart`(인터페이스), `JavaPart`(JavaParser), `SuppressionFormats`(도구별 예외 파일 쓰기: SpotBugs 제외 필터 XML, Dependency-Check suppression XML, SonarQube `sonar.issue.ignore.multicriteria` 속성, SARIF `suppressions`)

### 9.3 지켜야 할 것(저장소 규칙)
- 람다·메서드 참조·Lombok 금지. 주석은 `<pre>…</pre>`로 감싸고 쉬운 한국어로(`friendly-comments`, `humanizer` Skill).
- 어떤 클래스도 점검 도구 이름·규칙 이름·프레임워크 이름으로 분기하지 않습니다. 예외는 형식 부품이 형식을 아는 것뿐입니다(`feedback_generic-tools-not-workflow-specific`).
- 의존성 주입은 `@Autowired` 필수 주입 스타일(`autowired-style-di`).
- JavaParser는 ai-engine pom에 없습니다. dstone-boot와 같은 버전(3.28.1)을 더합니다.
- 큰 목록은 파일로 주고받고 Tool 결과에는 요약만 담습니다(Tool 결과가 state와 실행 이력에 남기 때문).

## 10. 정의 파일

| 파일 | 내용 |
|---|---|
| `conf/definitions/workflows/remediation/finding-remediation-workflow.yml` | 8장 step 32개(첫 단계에서는 해당 step 우회) |
| `conf/definitions/agents/remediation/finding-judge-agent.md` | 묶음 하나 → 갈래·근거·조치 방향·레시피 필요 여부·동작 변화 여부. Tool: `knowledgeSearchDocs`, `knowledgeGetChunks`, `KnowledgeTool` 코드 Tool, `readFileLines` |
| `conf/definitions/agents/remediation/finding-recipe-agent.md` | 묶음 + 표본 → 레시피 YAML. fix로 다시 불릴 때는 실패 이유를 받아 한 번 고침 |
| `conf/definitions/agents/remediation/finding-fix-agent.md` | 공통 부품 수정, 개별 수정, 컴파일 오류 고치기(overlay에만 씀) |
| `conf/definitions/agents/remediation/finding-review-agent.md` | 바뀐 줄 목록 → 의도와 맞는지, 동작 변화 여부 |
| `conf/definitions/agents/remediation/finding-format-agent.md` | (두 번째 단계) 처음 보는 형식 표본 → 변환 규칙 초안 |
| `conf/definitions/skills/remediation/finding-recipe/SKILL.md` | 레시피 형식과 작성법. 레시피·수정·검토 Agent가 같이 씀(`skills.preload`) |
| 보고서 템플릿 | 보고서 원본 JSON → 사람용 Markdown(`renderTemplate`) |

Agent 프롬프트에 규칙·도구·프레임워크 이름을 넣지 않습니다. 근거는 가이드 문서 묶음(요청서에 이름)과 knowledge 조회 결과입니다. Agent를 지칭할 때는 역할 이름 옆에 id를 붙입니다.

## 11. 단계

| 단계 | 범위 | 덮는 비율(시험 자료) |
|---|---|---|
| 첫 단계 | 기준선, 변환(SARIF·SonarQube JSON), 사실 덧붙이기, 합치기·정책·묶기, 묶음 판정, 결정 필요 사항, 예외 설정, 라이브러리 조치, 공통 부품 수정, 단순 레시피(Java), 컴파일·재점검, 바뀐 줄 검토, 보고서, 판정·레시피 저장 | 약 82% |
| 두 번째 단계 | 처음 보는 형식(변환 규칙 Agent), 문맥 필요·동작 변화 레시피, 개별 수정, XML·화면 언어 부품, 테스트 서버 확인 | 나머지 |

## 12. 구현 작업 항목 (Sonnet용)

차례대로 합니다. 항목마다 끝나면 사용자에게 보고하고, 커밋은 사용자가 요청할 때만 합니다. 측정은 경제적으로 합니다(`feedback_economical-measurement`): 결정적 Tool은 단위 시험 + 시험 자료 한 번, Agent가 들어가면 실제 실행 1회.
**시험 자료**: 점검 PC `C:\DEV\SEC\ZZ.Reports\<앱>\20261225-001\` (WSL에서 `/mnt/c/DEV/SEC/ZZ.Reports/`). 앱·도구별 기준 건수는 `ZZ.Reports\00.분석자료\기준값.md`(저장소 밖, 앱 이름 포함이라 저장소에 넣지 않음). 저장소의 단위 시험은 작게 만든 범용 시험 파일만 씁니다(`src/test/resources/remediation/`).

| 작업 | 할 일 | 끝났다는 기준 | 막히는 결정 |
|---|---|---|---|
| 1. 준비 | 이 문서, `ai-engine-packages.md`(Tool·정의 규칙), `ai-engine-testing.md`, `ai-engine-features.md`의 "Step replay"를 읽는다. 기존 `DataTool`/`DataLogic`, `DocumentTool`, `BuildCheckTool`, `DecisionSectionTool` 구조를 본다 | 읽은 내용 요약을 사용자에게 한 단락으로 | 없음 |
| 2. SARIF 시험 자료 | `C:\DEV\SEC\SpotBugs\run-sb-app.bat`에 `-sarif` 출력, `DependencyCheck\run-dc-app.bat`에 `--format SARIF`를 더해 8개 앱을 다시 돌린다(LLM 없음, 메모리 때문에 한 번에 하나씩). Dependency-Check SARIF에 영향 범위가 있는지 확인 | SARIF 결과 건수가 기준값과 같다(다르면 이유를 기록) / 영향 범위 유무를 이 문서 5.1에 적는다 | 없음 |
| 3. 고정 형식·변환 | `Finding`, `FindingFile`, `FindingLevel`, `format.*`(SARIF, SonarQube JSON, 필요하면 Dependency-Check JSON), `FindingConvertTool` | 단위 시험 통과. 8개 앱 변환 건수가 기준값과 같다 | 없음 |
| 4. 합치기·정책·묶기·비교 | `FindingMerge`, `FindingPolicy`, `FindingGroups`, `FindingCompare`, `FindingSetTool` | 단위 시험 통과. 8개 앱 묶음 수와 상위 묶음을 사용자에게 보여 줌 | 정책 파일 저장 위치는 인자로 받으므로 막히지 않음 |
| 5. 구성요소 해결 버전 | `ComponentVersions` + `FindingFactTool`의 구성요소 부분 | 단위 시험 통과. 시험 자료에서 해결 버전을 계산한 비율과 major 변경 수를 보고 | 없음 |
| 6. knowledge 사실 | `FindingFactTool`의 소스 부분. 먼저 knowledge REST API로 레이어·메소드·호출 관계·매퍼·화면 연결·호출 HTTP 메서드를 얻을 수 있는지 확인 | 시험 앱 한 개(knowledge에 분석된 것)로 사실 칸이 채워짐 | **API가 모자라면 멈추고 사용자에게 묻는다**(dstone-knowledge에 읽기 API를 더하는 일은 따로 승인) |
| 7. 예외 설정 쓰기 | `recipe.SuppressionFormats`, `SuppressionTool` | 단위 시험 통과. 만든 예외 파일로 점검 도구를 다시 돌려 해당 건이 빠짐(도구 하나 이상) | 없음 |
| 8. 빌드 파일 편집 | `BuildFileEdit`, `BuildFileTool` | 여섯 경로 단위 시험. 시험 앱 하나에서 바꾼 pom으로 빌드 성공 + Dependency-Check 재점검에서 건수 감소 | 없음 |
| 9. 레시피 엔진 | ai-engine pom에 JavaParser 추가, `Recipe`, `RecipeEngine`, `LanguagePart`, `JavaPart`, `RecipeTool` | 단위 시험: 빈칸 맞추기, 타입 조건, 이미 고쳐진 모양 건너뛰기, import 추가, 바꾼 곳만 다시 씀, 못 고침 목록 | 없음 |
| 10. 기준선·확인 | `BaselineCheck`, `RemediationCheckTool`(`compileBaseline`, `verifyChanges`) | 시험 앱 하나에서 기준선 → 레시피 적용 → `verifyChanges`가 사라진 건을 셈 | 오류 많은 기준선의 기본 처리(13장 6번)는 step04 승인으로 두므로 막히지 않음 |
| 11. Agent·Skill | 10장 Agent 4개(첫 단계)와 Skill | 부팅 시 정의 검증 통과 | 13장 4번(정책 기본값)은 기본값 없음으로 시작 |
| 12. Workflow | 10장 YAML(첫 단계 step 28개), 보고서 템플릿 | 부팅 검증 통과. `WorkflowTestBase` + `ScriptedChatModel`로 서버 없이 한 바퀴 | 13장 2번(이름)은 가칭으로 시작 |
| 13. 실제 실행 | 시험 앱 하나(작은 것)로 실제 LLM 1회 | 묶음 판정·레시피·검토가 끝까지 돌고 보고서가 나옴. 실패는 `ai-engine-agent-principles.md`대로 분류해서 보고 | 비용이 드므로 시작 전에 사용자에게 알린다 |
| 14. 문서 | `docs/05.dstone-ai-engine/12.definition-api-operations.html`의 Tool·정의 레퍼런스, `ai-engine-packages.md`의 `tools` 줄, 이 문서의 진행 기록 | 사용자 확인 | 없음 |

작업 3·4·5·7·8·9는 서로 독립이라 순서를 바꿔도 됩니다. 작업 6은 knowledge API 확인 결과에 따라 범위가 바뀝니다.

## 13. 정해야 할 것(사용자 답 대기)
구현 첫 항목들은 이 답 없이 시작할 수 있게 짰습니다(12장 '막히는 결정' 칸).
1. 수정 가이드 문서(행안부·KISA 진단가이드, OWASP Cheat Sheet, 사내 가이드 등)와 dstone-knowledge 묶음 이름 → 요청서의 칸이므로 구현은 막히지 않음. 실제 실행(작업 13) 전에 필요
2. Workflow 이름: 범용 `finding-remediation-workflow`(권장, 가칭으로 진행)인지, 보안 전용 `vulnerability-scan-workflow`인지
3. 판정·레시피·정책을 쌓을 곳: 프로젝트별은 프로젝트 Skill 폴더(`skills/projects/{ID}/remediation/`) 아래 데이터 파일, 프로젝트와 무관한 레시피는 공용 묶음(권장)
4. 프로젝트 정책의 기본값: 관례와 부딪치는 규칙을 기본으로 받아들일 공용 정책 파일을 둘지, 프로젝트마다 물을지(기본값 없음으로 시작)
5. 동작 변화 묶음은 자동 적용 금지(권장, 그렇게 진행)
6. 기준선 빌드가 불완전한 앱: step04 승인에서 계속/멈춤을 사람이 고름(설계에 반영)
7. 실행 메뉴: 관리자 > Workflow 테스트(12-24 초안, 그렇게 진행)

## 14. 다음에 이어서 할 것 (12-26 기준, 1.2.0)
할 일로 정한 것은 모두 끝났다. 아래는 일부러 두었거나, 조건이 생기면 할 것이다.
1. **판정 차이(둠):** 검출 1건짜리 정규식 묶음은 걸러내기·개별 판단을 오간다. 근거가 틀리지 않은 판단 차이라 승인 화면에서 사람이 고른다. 작은 묶음의 기계적 변환 ↔ 개별 판단은 `rewrite`로 엔진이 정한다.
2. **심각도 칸(둠):** 변환 규칙 Agent가 위험 정도 칸 대신 확신도 칸을 고른다. 칸 이름만으로는 구분이 안 되고 도구 지식을 넣으면 범용 원칙에 어긋난다. 보고서 정렬에만 쓰인다.
3. **판정 Agent의 원래 답(사용자 결정 12-25, 끝남):** 비밀값 가리기는 사람에게 나가는 문서(judged.json·판정 문서·결정 목록·보고서)까지다. LLM 로그와 실행 이력은 운영자 기록으로 두고, 더 막아야 하면 보관 기간·폴더 권한으로 줄인다.
4. **마크업 레시피(하지 않음):** 레시피는 Java와 스크립트 언어만 고친다. XML·화면 템플릿은 `noRecipe`로 남은 일에 간다.
5. **테스트 서버 확인(사용자 결정 12-25, 하지 않음):** 빌드·재점검·확인 명령으로 본다. 다시 꺼내지 않는다.
6. 요청서 칸을 한 번에 읽는 범용 Tool이 생기면 요청서 읽기 step을 줄인다.

## 15. 진행 기록

### 12-25 오전 (Sonnet 구현, Opus 점검)
- **작업 1~7 끝남.** 시험 35개 통과(`mvn -o -q test -DskipTests=false -Dtest='Finding*Test,ComponentFactsTest,SourceFactsTest,SuppressionTest,BuildFileTest' -Dsurefire.failIfNoSpecifiedTests=false`). 실데이터 시험 `FindingConvertDataTest`는 속성을 줄 때만 돈다(`-Dremediation.scans=/app/dstone/temp/remediation-data/scans -Dremediation.sources=/app -Dremediation.libs=… -Dremediation.knowledge=http://localhost:4081 -Dremediation.projects=폴더=프로젝트ID,…`).
- **변환:** 8개 앱 13,429건이 기준값과 같다. Dependency-Check는 SARIF에 영향 범위가 없어 JSON을 받는다(5.1). 경로를 못 맞춘 건은 끝에서부터 같은 경로 조각 수로 맞춰 1,968 → 125건(남은 것은 같은 클래스가 두 곳에 있어 고를 수 없음).
- **사실 덧붙이기(knowledge, 기존 API로 충분):** 소스 검출 12,504건 중 클래스 96%, 메소드 87%, 레이어 88%. 화면의 HTTP 메서드는 화면 코드가 메서드를 적는 앱에서만 채워진다.
- **합치기:** 기본 키(위치 + 고칠 모양, 모양 표가 없으면 CWE, 없으면 규칙)로는 도구 간 합침이 0건이다(SonarQube 결과에 CWE가 없음). 위치만으로 합치면 1,135건이 합쳐지지만 다른 문제까지 합칠 수 있어 기본값이 아니다. **모양 표(`shapeFile`, 규칙 → 모양 이름)를 누가 만들지 정해야 한다** — 묶음 판정 Agent가 판정과 함께 제안하고 승인으로 쌓는 쪽을 검토(작업 11).
- **해결 버전:** 775건 중 81% 계산, major 변경 170건. 이름이 잘못 걸린 CVE는 해결 버전도 엉뚱하므로 묶음 판정(오탐 거르기) 뒤에만 쓴다. Tool은 mvn을 직접 돌리지 않고 `dependency:tree` 결과 파일을 `dependencyFiles`로 받는다. 트리 파일 없이 남는 '조치 경로 모름' 272건.
- **예외 설정:** 형식 네 가지(`findbugs-filter`, `dependency-check-xml`, `sonar-properties`, `sarif`). Dependency-Check로 실제 재점검해 한 앱에서 46 → 10건(고른 36건과 같음). 묶여 나오는 jar(`relatedDependencies`)도 함께 적는다. SpotBugs·SonarQube 예외 파일은 단위 시험만 했다.
- **설계와 달라진 인자:** `mergeFindings(shapeFile)`, `groupFindings(taggedFile)`, `writeSuppressions(findingsFile)`, `updateBuildVersions(findingsFile, allowMajor=false, dependencyFiles)`, `enrichFindings(dependencyFiles, commonCallers=5)`. 결정 파일 형식은 `{decisions:[{groupId|groupKey, disposition, suppress, reason}]}`.
- **새 클래스(9장 외):** `FindingConvert`, `SourceIndex`, `FindingShape`, `FindingMembers`, `Glob`, `BuildFiles`, `ComponentFacts`, `SourceFacts`, `KnowledgeSource`, `DependencyTree`, `XmlText`(dstone-common에 안전한 XML 도구가 없어 글자 위치만 찾는 작은 도구), `recipe.Suppression*`.

### 12-25 오후: 작업 8 마무리
- 시험 앱 사본에 Tool이 쓴 pom.xml·package.json을 덮어 빌드하니 **실패**했다. 검출 자료의 '이 버전부터 해결' 최솟값이 실제로 배포되지 않은 번호였다(한 라이브러리는 공개판이 그 앞에서 끝나고 뒤는 유료판, 다른 하나는 번호를 건너뜀).
- 사용자 결정(12-25): `updateBuildVersions`에 선택 인자 `repositories`를 더해 '해결 버전 이상이면서 배포된 가장 낮은 정식 버전'을 고른다. 같은 major에 없으면 고치지 않고 `noPublishedFix`(사람 조치)로, 저장소를 못 읽으면 `availabilityUnknown` 표시. 인자가 없으면 이전과 같다(폐쇄망). 읽는 일은 순수 클래스 `RepositoryVersions`.
- 손으로 배포된 버전으로 맞춘 사본은 빌드에 성공했고, `npm install --package-lock-only`로 lock을 갱신해 Dependency-Check로 다시 점검하니 **46 → 22건**. 남은 것: 같은 계열에 공개 해결판이 없는 라이브러리 17건(상위 프레임워크 major 올림이 필요), 영향 범위가 설명 글에만 있어(`noRange`) 해결 버전을 못 구한 4건, lock 갱신으로 새로 잡힌 1건.
- 구현 뒤 Tool이 쓴 파일 그대로(`repositories`에 공개 Maven·npm 저장소) 사본 빌드 성공. 인자 형식: 문자열 목록, 앞말 없음/`maven:`은 Maven(`http(s)://`·`file:`·로컬 저장소 폴더), `npm:`은 npm 레지스트리. 저장소 하나를 못 읽었고 나머지에 해결판이 없으면 `availabilityUnknown`.
- 알게 된 것: lock을 다시 만들면 다른 패키지 버전도 함께 움직여 새 검출이 생길 수 있다. 확인 단계(`verifyChanges`)의 '새로 생김'이 이것을 잡아야 한다.
- 재점검 자료: 점검 PC `ZZ.Reports/<앱>/20261225-upd/dependency-check/`(run.bat은 `-sup`의 것에서 `--suppression`만 뺌), 사본 `/app/dstone/temp/rem-test/upd`.

### 12-25 오후: 작업 9 레시피 엔진
- `recipe.Recipe`·`LanguagePart`·`JavaPart`·`RecipeEngine`·`LineMap`, `RecipeTool.applyRecipe(recipeFile, findingsFile, sourceRoot, overlayDir, mode, sampleSize?, outputFile, libDirs?, groupFile?)`. 시험 46개 통과.
- 설계와 달라진 것: `LexicalPreservingPrinter` 대신 일치한 글자 범위만 바꿔 끼우고 결과를 다시 파싱해 확인(나머지는 바이트 그대로). overlay에 고친 파일이 있으면 줄 번호를 옮겨 맞춤(`LineMap`). `replace` 모양이 이미 있으면 `skipWhen` 없이도 `alreadyFixed`. 타입 조건은 하위 타입도 맞음. 우선순위가 바뀔 자리는 괄호.
- `where`: `{hole,type}`, `{hole,from:fact,fact}`, `{method}`, `{class}`, `{annotation}`. 못 고침 이유: `noMatch`·`typeUnresolved`·`factMissing`·`factInvalid`·`commentInside`·`importConflict`·`resultUnparsable`·`parseError`·`fileMissing`·`outsideRoot`·`encoding`·`otherLanguage`·`noLine`.
- 한계: 빌드 때 생기는 메소드 같은 소스 밖 타입은 `typeUnresolved`, 어노테이션은 쓴 모양이 같아야 함, 문장 하나를 여러 문장으로 바꾸기는 못 함.
- 실데이터: 손으로 쓴 레시피 두 개로 한 묶음 세 곳 중 두 곳을 고침, 다시 돌리면 `alreadyFixed`.

### 12-25 오후: 작업 10 기준선·확인
- `BaselineCheck`, `WorkCopy`(작업 사본 복사·overlay 덮기·명령 실행, 9장 외), `RemediationCheckTool`(`@ReplaySafe` 없음). 시험 55개 통과.
- `compileBaseline(sourceRoot, outputDir, buildCommand?, outputPaths?, maxErrorRatio?=0.05, sourceExtensions?, timeoutSeconds?)` → `fresh`·`freshness`·`errorRatio`·`buildPassed`·`workDir`·…, route `ok`/`lowTrust`.
- `verifyChanges(sourceRoot, overlayDir, outputDir, beforeFile?, buildCommand?, scanCommand?, scanDir?, files?, timeoutSeconds?)` → `gone`·`remain`·`added`·`addedTop`·`uncompared`, route `ok`/`problem`.
- 설계와 달라진 것: 빌드는 원본이 아니라 작업 사본(`workDir`)에서 하므로 기준선 class도 `workDir`에 생긴다. 명령 자리표시자는 `{workDir}`·`{scanDir}`·`{sourceRoot}`(YAML에서 `${}`는 표현식이라 중괄호만). 비밀처럼 보이는 이름의 환경 변수는 명령에 넘기지 않는다. 재점검 결과에 없는 도구의 건은 '사라짐'이 아니라 `uncompared`.
- 실데이터: 시험 앱 기준선 `ok`, 레시피 적용 overlay 빌드 성공. 재점검 명령으로 사라진 건을 실제로 센 것은 아직 없다(단위 시험만).

### 12-25 오후: 작업 11·12 정의
- Agent 4개(`finding-judge-agent`·`finding-recipe-agent`·`finding-fix-agent`·`finding-review-agent`), Skill `remediation/finding-recipe`, Workflow `remediation/finding-remediation-workflow.yml`(보고서 템플릿은 YAML 안), 시험 `workflow/remediation/FindingRemediationWorkflowTest`(서버·LLM 없이 처음부터 최종 승인까지, 새 Tool 이름 겹침 없음, 부팅 검증 통과).
- 첫 구현은 Tool 사이 데이터 모양을 맞추는 준비 step 때문에 78개였다. 판정 결과가 state에만 있고 뒤 Tool은 묶음 파일을 받았기 때문이다. 판정을 묶음 파일에 붙이는 `applyJudgements`(→ `judged.json`)와 정책 저장 `saveFindingPolicy`를 두고, `writeSuppressions`·`updateBuildVersions`·`applyRecipe`가 `judged.json` + `where`(갈래 등)로 직접 고르게 해 **46개**로 줄였다(요청서 칸 읽기 12개는 여러 칸을 한 번에 읽는 기존 Tool이 없어 남김). `groupFindings` 결과에 `judgeGroups`·`policyGroups`, `applyRecipe`에 `baseOverlayDir`·`holdMarks`·`holdWhere`, `verifyChanges`에 `baseOverlayDir`.
- 요청서 칸: `## 프로젝트ID`·`## 가이드 문서 묶음`·`## 소스 루트`(필수), `## 빌드 명령`·`## 재점검 명령`·`## 판정 저장 폴더`(선택), `## 값 목록`(`종류 | 값`: 저장소, 라이브러리 폴더, 의존성 트리, 빌드 결과, 정책 파일, 예외 형식). 1단계에서 처음 보는 형식은 FAIL, `shapeFile`은 쓰지 않음.

### 12-25 오후: 작업 13 실제 LLM 1회
- 서버 대신 시험 틀에 실제 LLM 스위치를 켜서 돌렸다: `FindingRemediationRealRunTest`(`-Ddstone.ai.test.llmcall=true -Dremediation.workDir=<작업 폴더>`, 속성이 없으면 건너뜀, 승인은 계속/조치 진행/승인 순으로 자동). 시험 앱 하나, 검출 129건 → 합친 뒤 128건 → 묶음 15개. 작업 폴더 `/app/dstone/temp/rem-run-20261225/`.
- 첫 번째는 시험 틀의 승인 뒤 대기가 30초라 묶음 승인에서 끊겼다(그래서 시험 안에서 한 시간까지 기다림). 두 번째는 **처음부터 최종 승인까지 DONE**. 묶음 판정 15번(약 5분, LLM 140회, 입력 약 102만·출력 약 10만 토큰, qwen3.8-27b) 포함.
- 결과: 판정 갈래 걸러내기 4·공통 조치 5·기계적 변환 3·개별 판단 2·사람 조치 1. 예외 설정 64건(형식 4개). 라이브러리 7개 올림, 공개 해결판이 없는 10개는 `noPublishedFix`로 건너뜀. 사본 빌드 성공. 보고서·결정 필요 사항 3건·정책 저장까지 나옴.
- **결함(Tool, 고침):** 레시피 Agent는 언어 부품이 없는 묶음에 빈 레시피(`recipes: []`)를 바르게 썼는데 Tool이 실패로 돌려 순차 forEach가 첫 묶음에서 멈췄고, 다른 레시피는 설명용 `note` 칸 때문에 읽히지 않았다. 그래서 소스는 한 곳도 안 고쳐졌다. 빈 레시피·지원하지 않는 언어는 `noRecipe`, 레시피 파일 오류는 step 실패 대신 `recipeFailed`로 돌려주고, `note` 칸은 받는다. step70 조건과 보고서 줄도 맞췄다. 같은 레시피 3개를 고친 Tool에 넣어 2개 묶음이 한 곳씩 고쳐짐을 확인(LLM 재실행 없음, 결정적 변경이라 시험 + 실데이터 1회).
- **Agent 관찰(고치지 않음, 다음 실행에서 볼 것):** 판정은 근거·표본 인용이 충실했으나 두 번의 실행에서 한두 묶음의 갈래가 달랐다(같은 묶음이 걸러내기 ↔ 개별 판단, 기계적 변환 ↔ 개별 판단). 레시피 Agent가 쓴 방어적 복사 레시피는 `null` 입력에서 동작이 달라지는데 `behaviorChange`를 붙이지 않았다. 판정 Agent가 결정 필요 사항에 Tool이 고른 버전이 아니라 검출 자료의 버전을 적었다. 판정의 `behaviorChange`는 라이브러리 올림(step19)에 쓰이지 않는다.
- 재점검 명령은 이번에 주지 않아 사라진 건을 세지 않았다(점검 도구가 점검 PC에 있음).

### 12-25 밤: 마무리(Sonnet 구현, Opus 점검)
- **사용자 결정(12-25):** 라이브러리 버전 올림도 보류한다. 그 묶음에 답하지 않은 결정이 있거나(`openDecision`), 판정의 `behaviorChange`가 참인데 답한 결정이 없으면(`behaviorChange`) 올리지 않고 '남은 일'로 보낸다. 답을 적으면 같은 실행에서 올린다. 올리지 않기로 했으면 묶음 승인에서 '다시 판정'에 적는다(승인 안내문에 씀).
- `updateBuildVersions(holdWhere?, decisionsFile?)` → 결과 `held`(id, component, reason)·`heldCount`. 같은 가족 라이브러리가 다른 묶음에 있으면 함께 보류한다(버전이 섞이지 않게). 결정 목록 상태는 `열림`만 답하지 않음으로 본다(`답함`·`기본안`·`기록`은 답함). 순수 클래스 `UpdateHold`, 버전 고르기는 `UpdatePlan`으로 옮겨 사실 덧붙이기와 함께 쓴다.
- **판정 Agent가 실제 적용 버전을 보게 함(입력 문제로 분류):** `enrichFindings(repositories?)`가 `publishedFixVersion`·`noPublishedFix`·`publishedHighest`를 채운다. 판정 Agent 1.1.0은 그 버전을 적고, `noPublishedFix`면 사람 조치로 묻는다.
- **레시피의 빈 값 동작 변화(Skill 문제로 분류):** Skill `finding-recipe`와 레시피 Agent 1.1.0에 "값을 새 객체나 호출로 감싸는 모양은 빈 값·뜻밖의 종류일 때를 따져 behaviorChange" 한 줄.
- 남은 점: 보류한 라이브러리와 버전 속성·parent를 같이 쓰는 다른 라이브러리는 함께 올라갈 수 있다(`sharedWith`에 보이지만 막지 않음).
- 시험: 대상 시험 68개 통과(건너뜀 2).
- **실제 재점검(LLM 없음):** 실제 실행의 바뀐 파일(pom)로 `verifyChanges`를 직접 불러 Dependency-Check를 다시 돌렸다(재점검 명령은 점검 PC로 넘기는 임시 스크립트, `/app/dstone/temp/rem-run-20261225/rescan/`). 빌드 성공, Dependency-Check 46건 중 **사라짐 25 · 남음 21 · 새로 생김 0**, 다시 점검하지 않은 SpotBugs 66·SonarQube 16건은 `uncompared`. 남은 21건은 같은 계열 공개 해결판 없음 17, 해결 버전 모름 4.

### 아직 확인하지 않은 것
- 새 Tool들이 엔진 부팅 때 정상 등록되는지(이름 중복 포함) — 작업 12의 부팅 검증에서 함께 본다.
- `groupFindings` 요약은 묶음 전부와 표본을 담는다. 묶음이 170개를 넘는 앱에서는 state가 커지므로 Workflow를 짤 때 줄인다.
- 가이드 문서 묶음 `security-guide`는 임베딩까지 끝났다(3.1).

### 12-25 저녁: 2단계 세 부분 (Sonnet 구현, 점검 전)
- **처음 보는 형식:** `format.MappedFormat`(규칙 YAML: `name`·`tool`·`kind`·`accepts`·`items`·`fields`·`severity`), `format.FileOutline`, `FindingMappingCheck`, `checkFindingMapping`, `detectFindingFormat`·`convertFindings`·`verifyChanges`의 `mappingFiles`(`mappingFile`은 없앰). step75(초안 지우기) → step05 → step06 → step74(시험, 한 번 고침) → step07. 요청서 값 목록에 `변환 규칙`(step76). 저장 step은 규칙 파일을 옮기지 않아 보고서에 목록만 남긴다.
- **개별 수정:** `applyJudgements` 목록 `individual`, step25. `finding-fix-agent` 1.1.0.
- **확인 명령:** 테스트 서버 대신 `## 확인 명령`(step77)을 마지막 작업 사본에서 돌린다(step28, `runCheckCommand`).
- 시험 77개 통과(건너뜀 2). 실제 LLM은 돌리지 않았다.

### 12-25 밤: 세 번째 실제 실행(Opus 점검)
- 같은 시험 앱, 작업 폴더 `/app/dstone/temp/rem-run-20261225/work-b`(새 판정 저장 폴더). SpotBugs 결과를 SARIF 대신 XML로 넣어 처음 보는 형식 경로를 탔고, 재점검 명령(점검 PC로 넘기는 임시 스크립트)과 확인 명령(`mvn -o -q test`)을 줬다. **DONE**, 약 25분.
- **처음 보는 형식:** 변환 규칙 Agent가 규칙 하나(`spotbugs-xml.yml`)를 써 시험·승인을 거쳤다. 67건을 변환했고 경로를 못 맞춘 건 0(SARIF는 66건, 1건 차이의 원인은 아직 보지 않음. 합친 뒤 128건은 같다).
- **판정:** 묶음 15개는 앞과 같다. 갈래는 앞 두 번과 4묶음이 다르다(14장 2번). 판정 Agent는 Tool이 고를 버전(10.1.59)을 그대로 썼다.
- **라이브러리:** 8개 올림, 같은 계열 공개 해결판 없는 10개 `noPublishedFix`, 답하지 않은 결정이 걸린 1개 **보류**(의도대로).
- **레시피:** 레시피 4개 중 하나는 화면 언어라 `noRecipe`, 셋은 표본에서 고쳐졌다. 레시피 Agent는 방어적 복사에 빈 값 처리를 넣었고 하나에 `behaviorChange`를 붙였다(그 묶음은 전체 적용에서 보류). 그런데 표본 재점검 명령이 WSL과 Windows 사이 연결 오류로 끝나 표본 확인이 problem이 되었고, 설계대로 전체 적용을 건너뛰었다(환경 문제). 같은 레시피를 LLM 없이 Tool로 전체 적용하니 두 묶음이 고쳐지고(보류 1) 빌드 성공, Dependency-Check 사라짐 25·남음 21·새로 생김 0.
- **개별 수정:** 개별 판단 1묶음을 수정 Agent가 고쳤고 바뀐 줄 검토가 방향과 맞다고 봤다. 확인 명령 통과.
- **고친 것(정의):** 바뀐 줄 검토 Agent가 라이브러리 버전 변경을 '검출 범위 밖'으로 적었다 — 올림 결과를 받지 못해서다(Workflow 구조). step27에 `components`(올림 결과)를 넘기고 검토 Agent 1.1.0. 보고서 레시피 절에 표본 확인의 notes를 적어, 전체에 적용하지 않은 이유가 보이게 했다.
- **결함(아직 안 고침):** 판정 Agent가 결정 필요 사항에 소스의 비밀번호를 옮겨 적었다(14장 1번).
- 비용: 판정 15번 + 변환 규칙·레시피·개별 수정·검토 Agent, 이전 실행과 비슷한 규모.

### 12-25 밤: 비밀값 가리기, 라이브러리 판정 사실(Sonnet 구현, Opus 점검)
- **사용자 결정(12-25):** 판정 답에 소스의 값을 옮겨 적는 것은 프롬프트 문장 대신 Tool로 막는다. `applyJudgements(maskWhere?, sourceRoot?, findingsFile?)`가 조건에 맞는 묶음(Workflow는 `{branch: 사람 조치}`)의 검출 줄에서 따옴표 값과 설정 파일의 `이름: 값`을 모아, 판정의 모든 글 칸에서 `****`로 바꾼다(순수 클래스 `VerdictMask`, 결과 `masked`는 횟수만). 실제 자료에서 질문에 남은 소스 값 0. 임시 폴더의 지난 실행 문서·로그의 값도 가렸다.
- **갈래 흔들림 분류(입력 문제):** 라이브러리 묶음 하나를 판정만 세 번 돌리니(`FindingJudgeRepeatTest`, 판정 step만 되풀이) 공통 조치 1·걸러내기 2. 원인은 점검 도구가 선언된 범위(`^…`)를 보고 걸었는데 잠긴 버전은 이미 해결판이라는 것 — 판정 Agent가 lock을 읽은 회차만 걸러냈다. 사실로 넣었다: `dependencyScope`(runtime/dev/test/provided, npm lock·package.json, maven 트리), `lockedVersion`·`lockedVersions`·`lockedFixed`(설치 버전이 모두 해결판 이상이고 영향 범위 밖일 때만 true). `updateBuildVersions`는 `lockedFixed`면 `alreadyFixed`로 건너뛴다. 판정 Agent 1.3.0. 다시 세 번: **걸러내기 3/3**, 근거에 잠긴 버전을 적음.
- 시험: 대상 84개 통과(건너뜀 2).


### 12-25 밤: SpotBugs XML 67건·SARIF 66건 차이 확인(Opus 점검, Sonnet 구현)
- **원인:** 변환 차이가 아니다. 두 형식 모두 변환 67건, 합치기 뒤 66건이다. 같은 메소드의 같은 규칙 두 줄(169·170)이 `FindingMerge` 기준(파일·메소드·모양)대로 한 건이 됐고, 원래 건은 `facts.mergedFrom`에 남아 레시피 적용·재점검 비교까지 간다.
- **칸 차이:** 심각도 6건이 다르다(SARIF는 도구의 위험도 순위, AI가 쓴 XML 규칙은 확신도 칸). 보고서 정렬에만 쓰여 그대로 둔다.
- **빈 곳 고침:** 레시피가 못 고친 위치(위 예의 170줄, `noMatch`)가 보고서에 숫자로만 나왔다. `RecipeEngine` 요약에 `failedAt`(`파일:줄 (이유)`, 20곳까지, 나머지는 `외 N곳`)을 더하고 보고서에 "못 고친 곳"으로 보인다. Workflow 1.1.1.

### 12-25 밤: 네 번째 실제 실행(work-d, Opus 점검)
- DONE. 이번에는 표본 재점검이 통과해 레시피 전체 적용·재점검까지 갔다. LLM 23회, 입력 약 103만·출력 약 10만 토큰, LLM 구간 약 7분(앞 실행 32분).
- **준비 실수:** 작업 폴더에 지난 실행의 `dev-resources`(덧씌움 폴더)를 같이 복사해, 라이브러리 올림(0개, jackson `alreadyAtLeast`)·레시피 적용·재점검 숫자(25 사라짐/21 남음)가 지난 결과 위에서 돌았다. 이 부분은 무효. 새 작업 폴더에는 요청서와 `scan`만 넣는다.
- **유효한 것:** 변환 129건, 묶음 15개, 사람에게 나가는 문서에 소스 비밀값 0건, 보고서에 "못 고친 곳: …ContractService.java:170 (noMatch)"가 나온다.
- **판정 비교(work/work-b/work-d):** 같음 9개. 다름 6개 — spring-core 공통 조치→사람 조치(동작 변화), postcss 걸러내기/공통/걸러내기(잠긴 버전 사실 넣은 뒤 두 번 모두 걸러내기), 작은 소스 묶음 셋(값 꺼냈다 다시 감싸기 2건, 내부 배열 노출 1건, 정규식 1건)이 기계적 변환·개별 판단·걸러내기 사이를 오감. tomcat·log4j는 결정 질문이 생겨 `openDecision`으로 보류(시험은 질문에 답하지 않고 진행).
- **판정 Agent 빈 답(모델):** 마지막 묶음에서 두 번 모두 STOP인데 본문이 비어 계약 실패 → `15-판정 확인`의 다시 판정(step15.fix)이 채워 이어 갔다. 구조로 복구됨.

### 12-25 밤: 다섯 번째 실제 실행(work-e, 깨끗한 작업 폴더, Opus 점검·Sonnet 구현)
- DONE. LLM 18회, 입력 약 110만·출력 약 5만 토큰, LLM 구간 약 3분. 라이브러리 4개 올림(jackson 둘, log4j 둘), tomcat은 동작 변화로 보류, spring-core·mysql은 사람 조치(공개 해결판 없음). 표본·전체 재점검 모두 빌드 통과, 사라짐 6·남음 40·새로 생김 0. 확인 명령 통과. 개별 수정이 170줄까지 고침. 비밀값 0건.
- **빈 곳 1(고침):** 판정 저장 폴더에 남긴 걸러내기 정책을 다음 실행이 읽지 않았다(`policyFiles: []`) — 저장만 하고 다시 쓰지 않던 구조. `applyFindingPolicy(storeDir?)`가 `<storeDir>/finding-policy.json`을 요청의 정책 파일 뒤에 읽고(결과 `storedPolicyFile`), step12가 넘긴다. 맞은 묶음은 `judgeGroups`에서 빠져 판정 호출이 줄어든다.
- **빈 곳 2(고침):** 보고서 '남은 일'에 사람 조치만 나왔다. 레시피로 고칠 수 없는 묶음, 동작 변화로 레시피를 적용하지 않은 묶음, 레시피가 못 고친 곳, 버전을 올리지 않은 라이브러리(동작 변화·답하지 않은 결정)를 더했다. work-d·work-e 자료로 그려 확인. Workflow 1.1.2.
- 판정 비교(네 실행): 같음 8개. 흔들림은 작은 소스 묶음(정규식 1건은 이번에 걸러내기까지)과 라이브러리 셋(spring-core·mysql 공통 조치↔사람 조치, 모두 공개 해결판이 없는 경우).

### 12-25 밤: 사용자 결정 — 테스트 서버 확인은 하지 않는다
- 이 Workflow에는 개발 DB를 쓰는 테스트 서버 확인이 필요 없다(사용자 결정 12-25). 고친 결과는 빌드·재점검·요청서의 확인 명령으로 본다. 다시 꺼내지 않는다.
- 같은 날 진행하기로 한 것: 화면 코드(스크립트 언어) 레시피, 판정 흔들림 대응(해결 버전 모름 사실, 작은 묶음의 기계적 변환 → 개별 판단), 변환 규칙 심각도 범위, 확인은 전체 실행 1회.

### 12-25 밤: 스크립트 언어 레시피, 판정 흔들림, 심각도 범위(Sonnet 구현, Opus 점검)
- **스크립트 언어 레시피:** `recipe/ScriptPart`·`ScriptTokens`(낱말 단위 맞추기, 빈칸 = 이름 하나와 `.이름`·`(…)`·`[…]` 이어 붙임). 안전장치: 고친 뒤 괄호 짝이 달라지면 `brokenSyntax`로 되돌림, 고정 낱말 없는 find는 `patternTooLoose`, 빈칸 앞에 덧붙이는 레시피는 문장 시작에서만. 실제 실행에서 첫 레시피가 `find: "$X"`(빈칸뿐)였다 — 그 줄만 있어 맞았지만 `const x = load()`면 틀렸을 것이라 위 두 장치를 넣었고, 다음 실행은 `find: "$X()"`를 써 14곳 모두 고침. 레시피 Agent 1.1.1(좁히는 법을 언어별로).
- **판정 흔들림:** 라이브러리 `noFixVersion` 사실(UpdatePlan과 같은 조건 `hasNoFixVersion`), 판정 Agent 1.3.1. `applyJudgements(rewrite?)`로 3건 미만의 기계적 변환은 개별 판단(판정 문서에 "엔진이 바꿈"). 고친 뒤 전체 실행 1번 + 묶음 넷 다시 판정 3번: spring-core·mysql 사람 조치 4/4, 내부 배열 노출(1건) 처리 4/4 같음, 정규식(1건)은 걸러내기 2·개별 2 — 근거가 틀리지 않은 판단 차이라 둠(승인 화면에서 사람이 봄).
- **심각도 범위:** `MappedFormat` severity 표에 정수 범위 키. 변환 규칙 Skill에 '확신도가 아닌 위험 정도 칸'을 넣었으나 실제 실행에서 Agent는 여전히 확신도 칸을 골랐다(칸 이름만으로는 구분이 안 되고, 도구 지식을 넣는 것은 범용 원칙에 어긋남). 정렬에만 쓰여 그대로 둔다.
- **실제 실행 두 번(work-f, work-g):** 모두 DONE, 각 약 $0.18·$0.20(입력 약 110만, 출력 6만~7만, 공개 단가 입력 $0.06·출력 $1.96 / 100만). work-g: 라이브러리 7개 올림(tomcat 포함, 보류 0), 재점검 사라짐 25·남음 21·새로 생김 0, 빌드·확인 명령 통과, 비밀값 0건. Workflow 1.2.0, 시험 98건 통과.

### 12-27: Windows 실행 오류 수정과 개발자 가이드 상세화
- **Windows 경로 오류(Tool, 고침):** 판정 확인 step에서 "파일 이름, 디렉터리 이름 또는 볼륨 레이블 구문이 잘못되었습니다"가 났다. 라이브러리 검출의 `file` 칸이 `이름:버전`(예: npm 라이브러리)인데 `VerdictMask.collect`가 이것을 소스 경로로 `getCanonicalFile()`에 넘겼고, Windows는 `:`가 든 경로를 거절한다(Linux는 허용해 지금까지 드러나지 않았다). 경로가 될 수 없는 값은 건너뛰게 했다. 시험 `VerdictMaskTest`(NUL 문자로 같은 상황을 만듦, 고치기 전 실패 확인).
- **개발자 가이드(Z02) step 팝업:** step마다 "받는 것 / 하는 일(차례대로) / 남기는 것 / 막히면·갈림길 / 예 / 알아 둘 점"을 새로 넣었다. 글은 `docs/zz.script/dstone-ai-engine/genz02_detail.py`(step 54개 전부, 없으면 생성이 실패)에 있고 `genz02.py`가 카드에 그린다. 기존 "더 읽을 것·왜" 칸은 새 칸에 흡수해 팝업에서 뺐다. 번호만 적힌 참조(`15번`, `(07)`)는 step 이름으로 바꿨다(`{stepNN}` 표기나 `NN번`은 생성할 때 이름으로 바뀐다). 생성기가 Z01 틀의 옛 문구(`sm-workflow는 100`·옛 문서 목록)에 걸려 멈추던 것도 고쳤다.
