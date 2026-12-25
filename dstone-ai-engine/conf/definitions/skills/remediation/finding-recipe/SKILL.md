---
# 검출 일괄 조치의 레시피 형식입니다. 실제 규칙은 tools.remediation.recipe의 Recipe, JavaPart가 정합니다. 그쪽을 바꾸면 여기도 고칩니다.
name: finding-recipe
description: 검출을 똑같이 고치는 레시피(YAML)의 형식, 작성법, 못 고침 이유의 뜻. 레시피를 쓰거나 읽기 전에 따른다.
---
## 레시피가 하는 일
고치기 전 모양(find)과 고친 뒤 모양(replace)을 코드 그대로 적으면, 도구가 묶음의 검출 위치에서 구조가 같은 곳만 바꾼다. `$이름`은 무엇이든 받는 빈칸이다. 모양이 안 맞는 곳은 억지로 고치지 않고 못 고침으로 남긴다.

## 형식
파일 하나에 레시피 하나를 적는다. `recipes:` 아래에 여러 개를 적어도 된다. 여기 없는 칸을 적으면 실패한다.

| 칸 | 뜻 |
|---|---|
| id | 레시피 이름(필수) |
| bundle | 대상 묶음 id(필수) |
| language | 지금은 java만. 비우면 java |
| find | 고치기 전 모양(필수). 식, 문장, 어노테이션, 멤버 중 하나 |
| replace | 고친 뒤 모양(필수). find의 빈칸이나 facts로 채운 빈칸만 쓴다 |
| where | 아래 조건 목록. 모두 맞아야 고친다 |
| skipWhen | 이미 고쳐진 모양의 목록 |
| mark | 동작이 달라질 수 있으면 `behaviorChange` |
| imports | 더할 import의 목록(완전한 이름) |

where 한 줄은 다음 가운데 하나다.

```yaml
where:
  - { hole: X, type: 완전한.타입이름 }            # 빈칸 식의 타입(하위 타입 포함)
  - { hole: V, from: fact, fact: 칸이름 }         # 검출의 facts 값으로 빈칸 채우기
  - { method: 메소드이름 }                        # 둘러싼 메소드
  - { class: 클래스이름 }                         # 둘러싼 클래스
  - { annotation: 어노테이션이름 }                # 둘러싼 어노테이션
```

facts 칸 이름은 검출 목록(findings_file)의 facts에 있는 것만 쓴다. 예: layer, methodName, httpMethod, callerHttpMethod. 값이 없는 위치는 고치지 않는다.

## 예
```yaml
id: R-G0003
bundle: G0003
find: "$X.equals($Y)"
replace: "$X.compareTo($Y) == 0"
where:
  - { hole: X, type: java.math.BigDecimal }
mark: behaviorChange
```

규칙 이름을 맨 위 주석(`# rules: ...`)으로 적어 두면 다음 회차에 찾아 쓰기 쉽다.

## 쓸 때 주의
- 고친 뒤 모양이 이미 있는 곳은 건너뛴다. 따로 skipWhen을 적지 않아도 된다.
- 어노테이션은 소스에 쓰인 모양과 같아야 맞는다.
- 문장 하나를 여러 문장으로 바꾸지는 못한다. 그런 것은 개별 판단으로 남긴다.
- 이름만 같은 다른 클래스의 메소드까지 바뀔 수 있으면 타입 조건을 건다.
- 값을 새 객체나 호출로 감싸는 모양(복사, 변환, 래퍼)은 값이 비었거나(null) 뜻밖의 종류일 때 어떻게 되는지 확인한다. 지금과 달라질 수 있으면 `mark: behaviorChange`를 적는다.

## 못 고침 이유
| 이유 | 뜻과 할 일 |
|---|---|
| noMatch | 검출 줄에 find 모양이 없다. 실제 코드를 읽고 모양을 맞춘다 |
| typeUnresolved | 타입 조건이 있는데 타입을 알 수 없다. 빌드 때 생기는 코드 같은 소스 밖 타입이면 조건을 둘러싼 곳 조건으로 바꾼다 |
| factMissing / factInvalid | 채울 facts 값이 없거나 이름 모양이 아니다. 그 위치는 확인이 필요하다 |
| commentInside | 바꿀 범위 안에 주석이 있다 |
| importConflict | 같은 단순 이름의 다른 import가 있다 |
| resultUnparsable | 바꾼 결과를 다시 읽을 수 없다. replace 모양을 고친다 |
| parseError / encoding | 파일을 읽지 못했다 |
| fileMissing / outsideRoot / noLine / otherLanguage | 대상 위치 자체의 문제다. 레시피로는 못 고친다 |

mode가 sample이면 고르게 몇 곳만 고치고, all이면 전부 고친다. 결과의 `alreadyFixed`는 건너뜀이다.
