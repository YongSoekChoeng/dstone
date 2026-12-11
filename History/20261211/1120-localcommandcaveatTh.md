# localcommandcaveatTh

> 생성일시: 2026-12-11 11:20

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/clear</command-name>
            <command-message>clear</command-message>
            <command-args></command-args>

---

## 질문

<pasted_content id="f877">
dstone-ai-engine 를 테스트 하기 위해 준비중이야.

<사전준비>
1. React, Vue 로 동작하는 테스트용 어플리케이션 작성.
2. 복잡한 업무로직이 적용된 어플리케이션 이어야함.
3. DB 설계도 완전하게 되어있어야 함. - 테스트용 데이터가 어느정도 들어가 있어야 함.

<목표>
1. 두 어플리케이션에 대해서 dstone-ai-engine 솔루션을 이용해서 신규 개발이 가능한지 검증.
2. 기존 구현된 기능과 관계가 있는 특정 기능 을 추가 할 때 유관한 기존 기능에 대해서 영향도를 제대로 파악하고 수정해주는지 검증.

<당면과제>
* 1번 기본틀이 갖추어진 두개의 프로젝트에 2번의 로직 녹이기. 쿼리변환 필수.
1. 어플리케이션 기본틀
    /app/testReactApp => React 어플리케이션. mysql(testReact) 사용.
    /app/testVueApp => Vue 어플리케이션. mysql(testVue) 사용.
2. 로직
    /app/hen => Nexacro 어플리케이션. 오라클 사용.

이 당면과제를 진행할 수 있을까?
</pasted_content id="f877">

---

## 답변

네, 진행할 수 있습니다. 다만 hen 전체를 옮기는 건 현실적이지 않아서 **핵심 업무 흐름 하나를 잘라 옮기는 방식**을 권합니다.

**확인한 상태**
- **testReactApp, testVueApp:** 같은 기능을 가진 한 쌍입니다. 로그인, 메뉴, 공통코드, 회원사, 로그인이력, 게시판이 있고, 서버는 Spring Boot + MyBatis + MySQL입니다. 업무로직은 거의 없습니다.
- **hen:** SQL 약 2,000개, 참조 테이블 약 325개(SQL에서 뽑은 근삿값)입니다. `(+)` 조인, `NVL`, `DECODE`, `CONNECT BY`, `LISTAGG` 같은 Oracle 문법이 많습니다.
- **환경:** MySQL 8.4, Java, Node, Maven, Docker가 있어 빌드와 실행에는 문제가 없어 보입니다.

**권장 범위**

**상품 → 계약 → 입금 → 수익금 계산·지급 → 해지/전환** (`hpd`, `hcp`, `hct`, `hcm` 일부)

앞 단계의 데이터와 규칙이 뒤 단계에 계속 쓰여서 영향도 검증에 잘 맞습니다. 규모는 테이블 30~40개, 화면 15~20개 정도로 예상합니다. 급여(`hhr`)도 복잡하지만 다른 업무와 덜 얽혀 있습니다.

**걸리는 점**

| 문제 | 대응 |
|---|---|
| hen에 DDL 파일이 안 보입니다 | SQL과 Java에서 테이블, 컬럼, 키를 역으로 설계합니다. 타입과 제약은 추정이 됩니다. |
| `FN_ID_CHK_DIGIT` 같은 DB 함수는 원본이 없습니다 | 호출하는 쪽을 보고 새로 만듭니다. |
| 테스트 데이터가 없습니다 | 업무 규칙에 맞는 가상 데이터를 만듭니다. hen 설정의 회사 DB에는 접속하지 않습니다. |
| 실제 업무 시스템의 코드로 보입니다 | 회사명, 상품명, 개인정보는 가상 이름으로 바꿉니다. |
| OZ 리포트, OCR, SSO 같은 외부 연동 | 제외하거나 가짜 응답으로 대체합니다. |

**검증을 위해 같이 준비할 것**
- **영향도 정답표:** "이 기능을 추가하면 어느 파일, 쿼리, 테이블을 고쳐야 하는가"를 미리 정해 둡니다. AI가 읽지 못하도록 앱 저장소 밖에 둡니다.
- **계산 기준값:** 수익금, 해지 정산 같은 계산은 입력과 기대 결과를 테스트로 남깁니다. 그래야 AI가 고친 뒤 기존 기능이 깨졌는지 알 수 있습니다.

**진행 순서**
1. hen의 흐름을 분석해 옮길 범위를 확정합니다.
2. MySQL 스키마와 가상 데이터를 만듭니다.
3. React 쪽을 먼저 구현하고 확인합니다.
4. 같은 서버 로직을 Vue 쪽에 적용합니다.
5. 신규 개발 과제, 영향도 과제, 정답표를 만듭니다.

**시작 전에 정해 주세요**
1. **hen의 테이블 정의서나 DDL을 받을 수 있나요?** 있으면 설계 정확도가 크게 올라갑니다.
2. **범위는 위의 계약·정산 흐름으로 할까요?**
3. **두 앱에 같은 로직을 넣을까요?** 저는 같은 로직을 권합니다. 지금도 한 쌍이라 AI 엔진 결과를 서로 비교할 수 있습니다.

DDL이 없고 나머지가 괜찮다면, 1단계 분석부터 하고 옮길 화면과 테이블 목록을 먼저 보여 드리겠습니다.
