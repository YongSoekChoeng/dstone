---
# 새 결과 형식의 변환 규칙 형식입니다. 실제 규칙은 tools.remediation.format.MappedFormat이 정합니다. 그쪽을 바꾸면 여기도 고칩니다.
name: finding-format
description: 점검 결과 파일을 고정 형식으로 옮기는 변환 규칙(YAML)의 형식과 작성법. 변환 규칙을 쓰거나 고치기 전에 따른다.
---
## 규칙이 하는 일
결과 파일의 항목 하나에서 어느 칸을 어디서 가져올지 적는다. 계산식은 없다. 경로, `=상수`, 값 표만 쓴다. 파일 하나에 규칙 하나이고 확장자는 `.yml`이다.

## 형식
| 칸 | 뜻 |
|---|---|
| name | 형식 이름(필수). 영문 소문자와 `-` |
| tool | 검출의 도구 칸에 적을 이름. 비우면 name |
| kind | `json`, `jsonl`, `csv`, `xml` (필수) |
| accepts | 이 규칙으로 읽을 파일 조건(필수). `fileGlob`(파일 이름 무늬), `hasPath`(이 경로가 있으면). 적은 것은 모두 맞아야 한다 |
| items | 항목 목록의 위치. json은 배열까지의 점 경로(맨 바깥이 배열이면 비운다), xml은 맨 바깥부터의 요소 경로(필수). jsonl은 줄, csv는 행이 항목이라 쓰지 않는다 |
| fields | 칸 이름: 항목 안의 경로 또는 `=상수`(필수) |
| severity | 원본 값: `high` `medium` `low` `info` 가운데 하나. 원본 값이 정수면 범위 키(`"1-4": high`, 양 끝 포함)로도 적는다. 값과 꼭 같은 키가 범위보다 먼저다. 표에 없는 값은 info |

여기 없는 칸을 적으면 실패한다.

fields의 칸: `rule`, `ruleName`, `category`, `severity`, `message`, `file`, `line`, `endLine`, `className`, `methodName`, `component`, `componentVersion`, `purl`, `sourceKey`, `targetKind`, `cwe`, `helpUri`, `toolVersion`.

- `targetKind`는 `source`(소스 위치) 또는 `component`(라이브러리). 비우면 component 값이 있고 file 값이 없는 항목만 component다.
- `file`은 도구가 적은 경로 그대로 둔다. 소스 루트 기준으로 맞추는 일은 도구가 한다.
- 검출마다 `rule`, `message`, 그리고 위치(`file`과 `line`, 또는 `component`)가 있어야 한다.

## severity로 쓸 칸
severity에는 도구가 매긴 위험 정도(심각도·위험 순위) 칸을 쓴다. 확신도·신뢰도처럼 '얼마나 확실한가'를 뜻하는 칸은 쓰지 않는다. 둘 다 있으면 위험 정도 칸이다. 숫자 순위는 범위 키("1-4": high)로 적는다.

## 경로 적는 법
- json·jsonl: 항목 기준 점 경로. 배열 안은 번호로 적는다(`tags.0`). 뼈대의 `[]`는 배열이라는 표시이고 items에는 `[]`를 빼고 적는다.
- xml: 항목 요소 기준 `자식.손자.@속성`. 속성만이면 `@속성`, 요소 자체의 글자는 `.`. 같은 이름이 여럿이면 첫 번째를 쓴다.
- csv: 머리줄의 이름 그대로.
- hasPath: json·jsonl은 맨 바깥부터의 점 경로, xml은 맨 바깥부터의 요소 경로, csv는 머리줄 이름.

## 예
```yaml
name: list-report
tool: list-tool
kind: json
accepts: { fileGlob: "*.json", hasPath: "entries" }
items: "entries"
fields:
  rule: "code"
  message: "text"
  file: "where.path"
  line: "where.line"
  severity: "weight"
  targetKind: "=source"
severity: { A: high, B: medium, C: low }
```
