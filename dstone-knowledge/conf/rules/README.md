# 의미 분석 규칙 (conf/rules)

프레임워크마다 다른 관례를 적는 곳이다. 어떤 애노테이션이 서비스인지, 어떤 호출의 몇 번째 인자가 SQL 이름인지 같은 것이다.

**찾고 싶은 코드를 생긴 그대로 적고, 그 옆에 뜻을 적는다.**

```yaml
layer:
  SERVICE: "@Service"                               # @Service 가 붙은 클래스는 서비스
  REPOSITORY: extends com.acme.fw.BaseDao           # BaseDao 를 상속하면 DAO
sql:
  - com.acme.fw.BaseDao#executeList(_, SQL)         # executeList 의 둘째 인자가 SQL 이름
entry:
  SCHEDULED: "@Scheduled(cron = KEY)"               # @Scheduled 메소드는 입구. cron 값이 주소 자리
screen:
  - { call: doRequestAjax(ID), to: "perform{ID}" }  # 화면의 doRequestAjax("A01") → performA01 메소드
```

자세한 설명과 예제는 `docs/06.dstone-knowledge/dstone-knowledge.md` 3장에 있다. 규칙마다 소스 → 처리기 → 테이블 → 조회 → 화면까지 따라가는 안내와 규칙 추가 작업 순서는 `docs/06.dstone-knowledge/dstone-knowledge-rules.md`에 있다.

## 폴더 = 우선순위

```text
conf/rules/
├─ projects/{프로젝트ID}/   ① 그 프로젝트만의 관례. 가장 먼저 본다
├─ common/                  ② 모든 프로젝트의 관례(Java, 서블릿, Spring, JPA, MyBatis, Vue / React)
└─ guess/                   ③ 짐작. 다른 규칙이 못 정한 것만 채운다(@Component, 이름 끝말)
```

- 한 클래스에 규칙 여럿이 맞으면 **① → ② → ③** 순서로 먼저 맞은 것이 이긴다. 같은 폴더 안에서는 애노테이션 → 상속 → 이름 순서다.
- `common/`, `guess/`는 모든 프로젝트에 쓴다. 해당하는 코드가 없으면 아무 일도 하지 않는다.
- `projects/hi-japan/`은 프로젝트 `HI-Japan`에만 쓴다(대소문자는 가리지 않는다). 같은 프레임워크를 쓰는 다른 프로젝트는 등록할 때 `"ruleSets": "hi-japan"`으로 빌려 쓴다.
- 파일 이름은 마음대로 지어도 된다. 규칙 이름은 경로다(`common/spring.yml` → `common/spring`).
- 서버가 뜰 때 모두 검사한다. 틀리면 **파일과 줄 번호, 올바른 예**를 알려 주며 서버가 뜨지 않는다.
- 분석할 때마다 다시 읽는다. 고친 뒤에는 `rerunFrom: "SEMANTIC"`으로 다시 돌리면 된다.

## 절마다 적는 법

| 절 | 알고 싶은 것 | 적는 모양 |
|---|---|---|
| `layer:` | 이 클래스는 어느 계층인가 | `계층: "@애노테이션"` / `extends 상위.타입` / `name *끝말` |
| `entry:` | 이 메소드는 입구인가 | `종류: "@애노테이션(속성 = KEY)"` / `상위.타입#메소드()` / `{ file, xml }` / `HTTP: { class, GET, ... }` |
| `inject:` `proxy:` | 주입받는 필드, 프록시가 끼는 메소드 | `"@Autowired"` |
| `sql:` | 이 호출은 어떤 SQL을 실행하나 | `_.메소드(SQL)` / `타입#메소드(_, SQL)` / `new 타입(SQL)` |
| `view:` | 이 호출은 어떤 JSP를 여나 | `{ call: new ModelAndView(VIEW), file: "{VIEW}.jsp" }` |
| `screen:` | 화면이 어느 서버 메소드를 부르나, 어느 화면을 여나 | `{ call: 함수(ID), to: "perform{ID}" }` / `{ field: 필드, to: ... }` / `{ open: 함수(ID), to: "{ID}.xml" }` / `{ url: 함수(_, URL) }` · `{ url: "url: URL" }` · `{ url: '<form action="URL">', context: /ctx }` · `{ url: axios.get(URL), verb: GET }` / `base: "baseURL: URL"` / `{ menu: { name: 키, path: 키 } }` |
| `jpa:` | JPA 엔티티와 쿼리 | `entity`, `table`, `naming`, `query`, `namedQuery`, `repository`, `jpql` |

### 패턴 글자

| 적는 법 | 뜻 |
|---|---|
| `"@Service"` | 애노테이션(단순 이름). `@`로 시작하므로 **따옴표로 감싼다** |
| `"@GetMapping(value\|path = URL)"` | 애노테이션과 값을 꺼낼 속성. 여럿이면 `\|`로 잇는다. `(KEY)`처럼 자리만 적으면 `value` 속성 |
| `extends a.b.Base` | 이 타입을 바로 상속(구현)한 클래스. 전체 이름으로 적는다 |
| `name *Dao` | 클래스 단순 이름. `*`는 아무 글자, `?`는 한 글자 |
| `_.selectList(SQL)` | 아무 객체의 selectList 호출 |
| `a.b.BaseDao#execute(_, SQL)` | BaseDao(하위 타입 포함)의 execute 호출. `_`는 보지 않는 인자 |
| `new QueryProperty(SQL)` | 생성자 호출 |
| `java.lang.Runnable#run()` | entry 에서는 "Runnable 을 구현한 클래스의 run()". `()`는 인자 0개, `(...)`는 인자 수를 보지 않음, `perform*`처럼 이름 글롭도 된다 |
| `URL` `KEY` `SQL` `VIEW` `ID` `CLASS` `METHOD` `VERB` | 값을 꺼낼 자리. 절마다 쓸 수 있는 자리가 정해져 있다 |

`[a, b]` 안에 쉼표가 든 호출(`#execute(_, SQL)`)을 적으면 YAML 이 쉼표에서 나눈다. 그런 것은 한 줄에 하나씩 `-`로 적는다.

### 화면 ID 다듬기 (`id:`)

거래 ID가 메소드 이름과 글자 그대로 같지 않을 때 쓴다. `match` → `case` → `map` 순서로 다듬는다.

```yaml
screen:
  # callService("SVC_ORDER_LIST") → svc_order_list 메소드
  - call: callService(ID)
    to: "{ID}"
    id: { match: '^SVC_(.*)$', replace: 'svc_$1', case: LOWER }
  # 거래 ID → 클래스.메소드 대응표. 이 규칙 파일이 있는 폴더에서 찾는다
  - call: callTx(ID)
    to: "{ID}"
    id: { map: tx-map.csv }
```

### 화면 주소 자리 (`url:`)

화면이 서버 주소를 적는 자리를 코드 모양 그대로 적는다. 그 자리의 주소가 진입점 주소와 똑같고 처리 메소드가 하나면 `HIGH`로 잇는다. 규칙이 없으면 "화면에 주소 글자가 있다"는 것만 보고 `MEDIUM`으로 잇는다.

```yaml
screen:
  # 함수 인자. 따옴표 글자, 또는 같은 함수 안에서 글자를 한 번만 대입한 변수만 읽는다
  # var strUrl = "/hhr/a.do"; this.gfn_Transaction(strSvc, strUrl, ...)
  - url: this.gfn_Transaction(_, URL)
  # 객체 속성. $.ajax({ url: "/a.ajax" }), Kendo read: { url: "/a.ajax?..." }
  - url: "url: URL"
  # HTML 태그 속성. 주소 앞에 컨텍스트 경로를 글자로 붙여 쓰면 context 로 뗀다
  - url: '<form action="URL">'
    context: /hi-japan
```

`?query`, `${ctx}`, `<%= … %>`는 떼고 맞춘다. 이어 붙인 주소(`"/a/" + id + ".do"`)와 여러 번 대입한 변수는 계산할 수 없어서 잇지 않는다.

### Vue / React 화면 (`verb:`, `base:`)

`common/spa.yml`에 axios와 fetch 모양이 들어 있다. 받는 객체는 보지 않으므로 `http.get(…)`, `apiClient.get<T>(…)`, `this.$http.get(…)`도 맞는다.

```yaml
screen:
  # 이 자리로 부르는 HTTP 메소드. 같은 주소의 GET 과 POST 를 가려 잇는다
  - { url: axios.get(URL), verb: GET }
  # verb 가 없는 함수 규칙은 다음 인자의 method: 'POST' 를 읽는다
  - url: fetch(URL)
  # 모든 주소 앞에 붙는 글자. 주소가 진입점과 그대로 맞지 않으면 앞에 붙여 다시 맞춘다
  - base: "baseURL: URL"        # axios.create({ baseURL: '/api' })
  - base: fetch(URL)            # fetch(API_BASE + path) 의 API_BASE 값
```

- 템플릿 글자와 이어 붙인 주소는 값이 들어가는 마디를 `{}`로 두고 진입점의 경로 변수와 맞춘다. `` `/boards/${seq}` ``와 `"/boards/" + seq`는 `/boards/{seq}`에 맞는다. 마디 일부만 값이면(`"/a/" + id + ".do"`) 잇지 않는다.
- 화면이 import 한 API 모듈, 훅, 컴포저블, 스토어 안의 호출도 `SpaLinker`가 import 를 따라가 찾는다. 이때는 `via = IMPORT`이고 신뢰도가 한 단계 낮다.
- baseURL 을 조건식으로 적었으면(`baseURL: import.meta.env.VITE_API ?? (DEV ? 'http://localhost:8080/api' : '/api')`) 식 안의 따옴표 글자를 다듬은 값이 **모두 같을 때만** 그 값(`/api`)을 쓴다. 식에는 따옴표 글자, `??`, `||`, `? :`, 괄호, 환경 변수(`import.meta.env.X`, `process.env.X`)만 있어야 하고, 같은 식을 한 번 대입한 변수(`const API_BASE = …`)도 읽는다. 이렇게 이은 관계에는 `baseFrom = CONDITIONAL`이 남는다(배포 때 환경 변수가 다른 값을 줄 수 있다).
- baseURL 이 프로젝트에 여럿이면 어느 것인지 몰라 한 단계 더 낮춘다. 프로젝트마다 다른 래퍼 함수(`request({ url })` 등)는 `projects/{ID}/`에 `url:`로 더 적는다.

## 결과에 남는 근거

규칙으로 만든 결과에는 그 규칙의 자리가 남는다.

- 진입점, 관계(INJECTS, EXECUTES_SQL, RENDERS, REQUESTS, INCLUDES), JPA statement, 메뉴 화면명: `properties_json.ruleAt` = `common/spring.yml:17`
- 계층: `analysis_symbol.properties_json`의 `layerRuleAt`(파일:줄)과 `layerBy`(적힌 모양, 예: `@Service`, `struts-config`, `JSP`)

"이 클래스가 왜 CONTROLLER 인가?"를 물으면 이 값을 보면 된다.

## 새 관례를 규칙으로 만드는 순서

1. **후보 보기**: `GET /api/revisions/{id}/rules/candidates` — 규칙이 아직 모르는 애노테이션, 상위 타입, SQL 이름을 받는 호출과 붙여 넣을 규칙 조각(`suggestion`)이 나온다. 계층과 진입점 종류는 짐작이니 꼭 고친다.
2. **시험 적용**: `POST /api/revisions/{id}/rules/trial`, 본문 `{"path": "projects/hen/backend.yml", "rules": "layer: ..."}` — SEMANTIC 을 한 트랜잭션 안에서 돌려 전후 차이를 알려 준 뒤 되돌린다. 본문 없이 부르면 지금 파일 그대로 돌린다.
3. **저장**: `conf/rules/projects/{프로젝트ID}/` 아래에 파일로 저장한다.
4. **반영**: `rerunFrom: "SEMANTIC"`으로 다시 분석한다. `GET /api/revisions/{id}/rules`가 분석할 때 쓴 규칙과 지금 파일을 견줘 준다.
