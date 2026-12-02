---
# 프로젝트 testB2bApp 화면의 모양 관례입니다. 원본의 docs/mockup/GIT_장비주문포털.html(디자인 목업)과
# static/css/portal.css, static/js/portal/ 의 코드로 확인한 것만 적습니다.
# 같은 폴더의 screen-check.yml은 checkSources(ruleSkills)가 읽는 화면 점검 규칙입니다. 관례를 바꾸면 둘을 같이 고칩니다.
name: b2b-portal-ui
description: 소스의 패키지가 com.test.b2b로 시작하는 프로젝트에서 화면을 새로 만들거나 화면 모양(마크업, CSS 클래스, 문구, 아이콘)을 고칠 때 쓴다. 화면을 그리는 방식, 디자인 토큰, 컴포넌트별 마크업, 쓰지 않는 것.
---
## 화면을 그리는 방식

- 디자인 원본은 `docs/mockup/GIT_장비주문포털.html`이다. CSS는 `static/css/portal.css`에 이미 다 옮겨져 있다. 새 화면은 **새 CSS를 만들기 전에 이 클래스부터 쓴다.**
- 화면은 `main.jsp` 한 장 안의 영역이다. JSP에는 빈 영역만 두고 내용은 JavaScript가 템플릿 문자열로 그린다.

```html
<main class="page" id="v-orders" hidden><div id="ordersBox"></div></main>
```

```js
box.innerHTML = `<div class="page-head"><div><h1>${l.ordersTitle}</h1></div></div> …`;
```

- 바꿀 화면은 `main.js`의 `view()`에서 고른다. 메뉴는 `NAV`, 아이콘은 `NAV_IC`에 있다.
- 클릭은 요소마다 걸지 않고 영역(`#ordersBox`)에 한 번 건 뒤 `e.target.closest('[data-…]')`로 나눈다. 버튼은 `data-` 속성으로 구분한다.

## 디자인 토큰

색과 모서리는 `portal.css` 맨 위의 변수만 쓴다. 새 색 코드를 쓰지 않는다.

| 변수 | 쓰는 곳 |
|---|---|
| `--ink` / `--paper` / `--mist` | 글자·기본 버튼 / 카드 바탕 / 화면 바탕·안내 상자 |
| `--line` / `--line-soft` / `--muted` | 입력칸 테두리 / 카드·표 줄 / 보조 글자 |
| `--red` | 강조 한 점(섹션 번호, 현재 단계, NEW). 넓은 면에 쓰지 않는다 |
| `--ok`·`--ok-bg`, `--warn`·`--warn-bg`, `--err`·`--err-bg`, `--run-bg` | 상태 배지와 오류 |
| `--r-in` 12px / `--r-card` 16px / `--r-photo` 32px | 입력·작은 상자 / 카드·표 / 큰 사진 카드 |

글꼴은 `fonts.css`의 Pretendard다. 큰 제목은 `font-family:var(--kr-display)`(NanumSquare), 영문 표시는 `var(--en-display)`(Montserrat)다.

## 컴포넌트

### 화면 머리, 카드

```html
<div class="page-head"><div><h1>제목</h1><p>설명</p></div><div class="row">오른쪽 버튼</div></div>
<div class="panel"><h2>${icon('truck')}카드 제목</h2><div class="panel-body">…</div></div>
<div class="stack">카드 여러 장을 세로로(간격 16px)</div>
```

번호를 붙인 카드 제목은 `<h2><span class="sec-no">01</span>제목</h2>`이다.

### 버튼

| 클래스 | 모양 |
|---|---|
| `btn` | 검은 알약. 화면의 주 동작 하나 |
| `btn ghost` | 흰 알약. 보조 동작, 취소 |
| `btn sm` | 작은 크기(표 안, 카드 안) |
| `btn block` | 폭 전체(폼 제출) |
| `link` | 밑줄 글자 버튼 |
| `icon-btn` | 둥근 아이콘 버튼(닫기 등) |
| `back` | 목록으로 돌아가기: `<button class="back" data-back>${icon('left')}${l.backOrders}</button>` |

### 목록 표

```html
<div class="panel"><div class="tbl-wrap"><table>
  <thead><tr><th>주문번호</th><th class="r">금액</th><th>상태</th></tr></thead>
  <tbody><tr class="clickable" data-od="${o.po}" tabindex="0">
    <td class="num">${o.po}</td><td class="r num">${money(v)}</td><td><span class="st ${o.status}">${l.s[o.status]}</span></td>
  </tr></tbody>
</table></div></div>
```

- 숫자 칸은 `num`(고정폭 숫자), 오른쪽 정렬은 `th.r`·`td.r`다. 금액은 `money()`로 쓴다.
- 줄을 눌러 상세로 가면 `tr.clickable`에 `tabindex="0"`을 주고, Enter·Space도 같은 동작을 하게 한다.
- 표는 꼭 `tbl-wrap`으로 감싼다. 좁은 화면(767px 이하)에서 가로로 밀린다.
- 상품이 들어간 칸은 `<div class="line-item"><div class="thumb">${ART[id]}</div><div><b>이름</b><br><span class="sku">품번</span></div></div>`이다.

### 상태 배지

`<span class="st 상태">글자</span>`. 상태 클래스와 색은 정해져 있다.

| 클래스 | 색 |
|---|---|
| `wait`, `soon`, `review` | 주황(대기, 만료 임박, 검토) |
| `paid`, `ship`, `sent` | 회색(진행 중) |
| `done`, `active` | 초록(완료, 사용 중) |
| `expired` | 빨강(만료) |

새 상태가 생기면 비슷한 뜻의 클래스를 고르고, 없으면 `portal.css`의 `.st.…` 줄에 이름만 더한다.

### 필터, 탭, 검색

```html
<div class="seg-tabs" role="tablist"><button data-otab="orders" aria-pressed="true">주문 3</button><button data-otab="quotes" aria-pressed="false">견적 0</button></div>
<div class="chips"><button data-of="all" aria-pressed="true">전체<small>3</small></button> … <div class="searchbox">${icon('search')}<input type="search"></div></div>
```

고른 것은 `aria-pressed="true"`로 나타낸다(CSS가 이것으로 색을 바꾼다). `class="on"`을 따로 만들지 않는다.

### 빈 목록

표 안이면 한 칸짜리 줄로, 표 밖이면 `empty` 상자로 그린다.

```html
<tbody><tr><td class="empty-row">${l.noOrders}</td></tr></tbody>
<div class="empty">${icon('cart')}<p>${l.cartEmpty}</p><button class="btn" data-go="catalog">${l.goCatalog}</button></div>
```

`empty-row`는 아직 `portal.css`에 없다. 목업과 `pending/orders.js`는 이 자리를 `style="text-align:center;padding:44px;color:var(--muted)"`로 썼다. 새로 만들 때는 `portal.css`의 `/* orders / assets */` 절에 `td.empty-row{text-align:center;padding:44px;color:var(--muted)}`를 더하고 클래스를 쓴다.

### 입력 폼

```html
<label class="field"><span>${l.receiver}</span><input name="receiver" value="${esc(v)}"><small class="help">${l.help}</small></label>
<div class="two">두 칸 나란히(좁은 화면에서는 한 칸)</div>
<div class="opt-list"><label class="opt"><input type="radio" name="pay" value="credit" checked><b>제목</b>설명</label></div>
```

- 잘못 넣은 칸은 `<label class="field invalid">`에 `<em>오류 문구</em>`를 더한다.
- 오류가 여럿이면 폼 위에 `<div class="err-sum" role="alert"><h3>제목</h3><ul><li><a href="#" data-focus="name">문구</a></li></ul></div>`를 둔다.

### 합계, 정보 목록, 안내

```html
<div class="sum"><span>${l.subtotal}</span><span class="num">${money(sub)}</span></div>
<div class="sum total"><span>${l.total}</span><span class="num">${money(total)}</span></div>
<dl class="kv"><dt>주문번호</dt><dd class="num">…</dd></dl>
<div class="meta">${icon('cal')}<span>안내 문구</span></div>
```

### 단계, 진행 기록

- 주문 절차의 단계는 `<ol class="progress"><li class="done"><i>✓</i>…</li><li class="on"><i>2</i>…</li><li><i>3</i>…</li></ol>`이다.
- 주문 상태 흐름은 `<ol class="timeline"><li class="on">…<small class="num">날짜</small></li><li class="on cur">…</li><li>…</li></ol>`이다.
- 배송 기록은 `<ul class="events"><li><b>내용</b><span class="num">시각</span></li></ul>`이다.

### 상세 화면 배치

목록에서 들어간 상세는 `od-head`(번호와 상태 배지), `od-meta`(보조 정보), `od-layout`(왼쪽 본문 + 오른쪽 360px 카드 묶음) 순서다. 완료 화면은 `done-card` 안에 `ok-ic`, 제목, `dl.kv`, `row` 버튼을 둔다.

### 확인창, 알림

- 되돌릴 수 없는 동작은 `common.js`의 `await ask(제목, 내용, 확인버튼글)`로 묻는다. `confirm()`을 쓰지 않는다.
- 결과 알림은 `toast(문구)`, 바로 갈 곳이 있으면 `toast(문구, 버튼글, 함수)`다. `alert()`을 쓰지 않는다.
- 상품 상세처럼 옆에서 열리는 것은 `drawer`, 짧은 입력은 `<dialog>`(main.jsp의 `#quoteDlg` 모양)다.

## 아이콘

- `icon('이름')`으로 쓴다. 이름은 `static/images/icons.svg`의 `i-이름`이다.
- 있는 것: building, user, lock, box, truck, globe, cart, search, grid, list, redo, phone, print, x, check, trash, zap, cal, key, file, left, bolt, quote.
- 없는 아이콘이 필요하면 목업의 `<symbol id="i-…">`에서 찾아 `icons.svg`에 옮긴다. 외부 아이콘 글꼴이나 이미지 주소를 쓰지 않는다.
- JSP에서 직접 쓸 때는 `<svg class="ic"><use href="${ctx}/images/icons.svg#i-search"/></svg>`처럼 `${ctx}`를 앞에 붙인다.

## 문구와 값

- 화면 글자는 `data.js`의 `T.ko`와 `T.en`에 같은 키로 둘 다 적고 `L().키`로 읽는다. JS·JSP에 한글 문구를 바로 쓰지 않는다. JSP의 고정 글자는 `data-t="키"`를 달면 `applyText()`가 채운다.
- 사용자가 넣은 값과 서버에서 온 글자는 `esc()`를 거쳐 넣는다. 금액은 `money()`, 숫자·날짜·번호 칸에는 `num` 클래스를 단다.

## 쓰지 않는 것

- `style="…"`로 직접 꾸미지 않는다. 필요한 모양은 `portal.css`에서 그 화면의 절(`/* cart */`, `/* orders / assets */` 등) 끝에 클래스로 더한다. 원본 코드(`pending/`)에 있던 `style`은 옮길 때 클래스로 바꾼다.
- 새 CSS 파일, 외부 CDN, 외부 글꼴 주소를 쓰지 않는다. 목업 머리의 Google Fonts `<link>`는 옮기지 않는다(`fonts.css`가 대신한다).
- 색 코드를 새로 쓰지 않는다. 토큰 변수를 쓴다.
- 레이아웃 그리드를 새로 만들면 `@media (max-width:1100px)`·`(max-width:767px)` 절에 한 칸 배치도 같이 적는다(`cart-layout`, `od-layout` 줄 참고).

## 화면 점검

`checkSources`에 `ruleSkills: projects/testB2bApp`을 주면 같은 폴더의 `screen-check.yml`로 위 관례를 본다. 지적은 원본에 없던 줄만 나온다.

- problems(고쳐야 함): 외부 주소의 자원
- warnings(고칠 수 있으면 고침): `portal.css`에 없는 클래스, `style` 속성, JS·JSP에 바로 쓴 한글 문구, `${ctx}` 없이 `/`로 시작하는 주소
