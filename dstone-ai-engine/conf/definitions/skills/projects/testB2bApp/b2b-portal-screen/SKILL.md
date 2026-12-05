---
# 프로젝트 testB2bApp(패키지 com.test.b2b, Spring Boot + MyBatis + JSP)의 관례입니다. 원본의 README.md와 소스로 확인한 것만 적습니다.
name: b2b-portal-screen
description: 소스의 패키지가 com.test.b2b로 시작하는 프로젝트에서 화면·Controller·Service·Dao·MyBatis 매퍼·화면 JavaScript를 찾거나 만들거나 고칠 때 쓴다. 층별 파일 위치, 부모 클래스, 쓰면 안 되는 클래스와 라이브러리, 설정과 DDL의 관례.
---
## 층별 위치

참고 기능은 `system/health`(web → service → dao → 매퍼)다. 새 기능은 이 모양을 따르고 달라지는 점만 만든다.

| 층 | 위치(소스경로 기준) | 관례 |
|---|---|---|
| Controller | src/main/java/com/test/b2b/{업무}/{기능}/web/{이름}Controller.java | @Controller, `B2bController` 상속. 데이터 응답은 @ResponseBody |
| Service | .../{업무}/{기능}/service/{이름}Service.java | @Service, `B2bService` 상속 |
| Dao | .../{업무}/{기능}/dao/{이름}Dao.java | @Repository, `B2bDao` 상속. `sqlSessionCommon.selectOne("네임스페이스.ID", 파라메터)` |
| 매퍼 | src/main/resources/sqlmap/{업무}/{이름}Dao.xml | namespace는 Dao의 전체 클래스 이름. 파일명이 `Dao.xml`로 끝나야 읽힌다. `mapUnderscoreToCamelCase=true` |
| 화면 | src/main/webapp/WEB-INF/views/{화면}.jsp | 주소는 `${ctx}`를 앞에 붙인다(main.jsp) |
| 정적 자원 | src/main/resources/static/{css,js,images,fonts} | 외부 CDN을 쓰지 않고 파일로 둔다 |

## 쓰면 안 되는 것

- `net.dstone.common.biz.BaseController`를 상속하지 않는다. `/proxy.do` 매핑이 따라와 주소가 겹치고 프록시가 열린다.
- `net.dstone.common.biz.BaseService`를 상속하지 않는다. 뺀 라이브러리(WebFlux)가 필요해 기동에 실패한다.
- `pom.xml`에서 뺀 Redis, Kafka, RabbitMQ, WebFlux와 그것을 쓰는 `dstone-common` 클래스를 쓰지 않는다. 넣으면 테스트 서버가 뜨지 않는다. 꼭 필요하면 사람에게 알린다.
- `repo/`의 jar는 직접 고치지 않는다.

## 로그인

- 로그인 상태는 세션의 `LoginUser`(`LoginUser.SESSION_KEY`)다. Controller에서는 `@SessionAttribute`로 받는다.
- 새 주소는 `LoginCheckInterceptor`가 기본으로 막는다. 로그인 없이 열 주소만 `ConfigWebMvc`에 더한다.
- Spring Security는 쓰지 않는다. 계정 확인은 `login/service/LoginService`에 만든다.
- 세션 값을 JSP에 찍을 때는 `HtmlUtils.htmlEscape`로 바꿔 넘긴다(MainController).

## 화면 JavaScript

- `static/js/portal/`의 파일은 main.jsp에 적힌 순서(art, data, common, promo, catalog, drawer, main. login.jsp는 data, common, login)로 읽는 일반 스크립트다. 전역 이름을 함께 쓰므로 겹치지 않게 한다.
- 화면 문구는 `data.js`의 `T.ko`, `T.en`에 둘 다 적는다. 화면에서는 `L().키`로 읽는다.
- 아이콘은 `static/images/icons.svg`에 두고 `icon('이름')`으로 쓴다.
- 새 화면(장바구니, 주문 등)은 `static/js/portal/pending/`의 원본 코드와 `docs/mockup`의 마크업을 바탕으로 옮긴다. `main.js`의 `view()`와 "준비 중" 처리에 연결하고, main.jsp에 영역과 script를 더한다. `pending/`의 파일을 그대로 연결하지 않는다.
- `pending/`의 원본은 화면 모양과 동작만 본뜬다. 그 안의 예시 데이터(`seedAssets()` 등)와 localStorage 저장은 화면 원형용이라 옮기지 않는다.
  데이터는 카탈로그처럼 서버에서 읽는다: `data.js`의 `loadProducts()`가 `fetch(ctx + '/catalog/equipment.do')`로 받고, 서버는 `catalog/equipment`의 Controller → Service → Dao → `sqlmap/catalog/EquipmentDao.xml`이다.

## 설정과 DB

- 설정은 `conf/`에 있고 WAR에 함께 담긴다.
- DB는 MySQL `testB2b` 하나다. `conf/application.yml`의 jdbc-url은 `${...}` 없이 글자 그대로 둔다(테스트 서버가 이 글자를 찾아 바꾼다).
- 테이블 생성·변경 SQL은 `db/`에 번호를 붙여 파일로 둔다. 사람이 개발 DB에 반영한다.
- 비밀번호는 `ENC(...)`로만 적는다. `net.dstone.common.utils.EncUtil`로 만든다.
