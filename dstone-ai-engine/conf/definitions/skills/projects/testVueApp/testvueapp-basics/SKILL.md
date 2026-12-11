---
# 프로젝트 testVueApp에서 일을 시작하기 전에 꼭 알아야 하는 것만 둡니다. preload: true라서 testVueApp을 다루는 Agent의 프롬프트에 처음부터 붙습니다.
# 모든 호출의 토큰에 들어가므로 짧게 유지합니다.
# 2026-12-12: 상담이력 개발이 새 채번 이름을 쓰면서 채번 행을 넣지 않아 두 번째 등록부터 중복 키 오류가 났다.
name: testvueapp-basics
description: 프로젝트 testVueApp의 채번 규칙. 항상 읽는다.
preload: true
---
## 새 ID 채번

ID는 `CommonBizService.nextId(채번이름, 접두어)`로 만들고, 채번이름마다 `TB_CM_SEQ_M`에 행이 하나 있어야 한다.

- 새 채번이름을 쓰면 DDL에 `INSERT INTO TB_CM_SEQ_M (SEQ_NM, LAST_NO) VALUES ('채번이름', 0);`을 함께 넣는다. 채번이름은 10자 이내다.
- 행이 없어도 `nextId`는 오류 없이 번호를 돌려주므로, 첫 등록은 되고 두 번째부터 중복 키 오류가 난다.
