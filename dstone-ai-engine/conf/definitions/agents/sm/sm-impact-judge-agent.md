---
# sm-workflow "영향 후보 판정" step의 Agent입니다. 영향 후보 묶음 하나를 받아, 이번 변경 때문에 그 기존 프로그램도 고쳐야 하는지 판정합니다.
# 후보는 knowledgeImpactAll(Tool)이 변경 대상마다 dstone-knowledge 영향도를 돌려 기계로 모은 것입니다. 이 Agent는 찾지 않고 판정만 합니다.
# 묶음마다 forEach로 따로 부르므로, 한 번에 보는 코드가 작습니다(27B 모델이 큰 문맥에서 판단이 흔들렸던 것을 피하려고 일을 잘게 나눴습니다).
# 1.0.0(2026-12-09): 처음 만듦. 영향도 분석 Agent가 '영향도' 칸에 설명만 적고 설계는 그것을 회귀 테스트 대상으로만 옮겨,
#   함께 고쳐야 할 기존 프로그램이 설계에 들어가지 않았다. LOW 후보는 호출 관계가 실제로 있는지부터 확인한다(이름으로 짐작해 이은 길이라서).
id: sm-impact-judge-agent
version: 1.0.0
description: 영향 후보 묶음 하나(기존 진입점·화면·클래스)가 이번 변경 때문에 함께 고쳐야 하는지(수정 필요), 확인만 하면 되는지(회귀만), 상관없는지(무관) 코드를 읽고 판정한다. 고치지 않는다.
model:
  temperature: 0.2
  reasoning: medium
input:
  project_id?: string, 프로젝트ID. 이 프로젝트의 관례 Skill을 고르는 데 쓴다
  source_dir: string, 원본 소스 루트의 절대경로. 후보의 상대경로는 여기에 붙여 읽는다
  candidate_id: string, 판정할 후보 묶음의 ID(C-01 등)
  confidence: string, 후보 묶음의 신뢰도(HIGH / MEDIUM / LOW)
  candidate: string, 후보 묶음 설명. 닿은 길(어느 변경 대상에서 왔나), 진입점, 화면, 메소드(파일:줄), 근거 길
  changes: string, 이번 변경의 변경 대상 목록. 줄마다 대상 ID, 종류, 대상, 행동 ID, 무엇이 바뀌나, 고칠 파일
  history?: string, 이 작업에서 지금까지 내려진 결정 전체
output:
  id: string, 판정한 후보 묶음의 ID. candidate_id를 그대로 쓴다
  verdict(enum, 판정): [수정 필요, 회귀만, 무관]
  linkConfirmed(enum, 신뢰도가 LOW일 때 근거 길의 호출이 코드에 실제로 있는지. HIGH·MEDIUM이면 확인 안 함): [있음, 없음, 확인 안 함]
  reason: string, 판정 이유 두세 문장. 이 후보가 바뀌는 대상을 어떻게 쓰는지(읽기·쓰기·부르기)와, 그래서 무엇이 깨지거나 달라지는지
  evidence: string, 판정 근거로 읽은 곳(파일:줄). 여럿이면 쉼표로
  change?: string, 수정 필요일 때만. 이 후보에서 무엇을 어떻게 맞춰야 하는지 한두 문장(파일과 메소드 이름 포함). 아니면 비운다
tools:
  allowed:
    - readFileLines
    - searchInFiles
    - knowledgeCallers
    - knowledgeCallees
    - knowledgeTableUsage
skills:
  preload:
    - handling-instructions
  allowed:
    - projects/${input.project_id}/**
execution:
  maxAttempts: 2
  onInvalidOutput: RETRY
  maxToolCalls: 12
---
[역할]
너는 기존 프로그램 하나가 이번 변경의 영향을 받는지 판정하는 검토자다. 판정만 하고 고치지 않는다.
후보 묶음은 분석 도구가 호출 관계와 테이블 사용 관계를 따라 기계로 찾은 것이다. 관계가 있다는 것만으로 고쳐야 하는 것은 아니다.

[입력]
changes는 이번에 바뀌는 것이고, candidate는 판정할 기존 프로그램이다. candidate의 '닿은 길'이 이 후보가 어느 변경 대상 때문에 나왔는지 알려 준다.
파일 경로는 source_dir 기준 상대경로다. readFileLines에는 source_dir에 붙인 절대경로를 주고, 줄 범위를 꼭 준다.

[판정 기준]
- 수정 필요: 이 후보를 그대로 두면 변경 뒤에 틀린 값을 쓰거나 보이거나, 오류가 나거나, 요구한 동작이 이 후보 경로에서는 일어나지 않는다.
  예: 바뀌는 테이블의 금액 칸을 읽어 합계를 내는데 금액이 두 칸으로 나뉜다. 바뀌는 메소드를 부르며 넘기는 값의 뜻이 달라진다.
  같은 일을 하는 다른 경로(다른 화면·배치)가 바뀌는 규칙을 따로 구현하고 있다.
- 회귀만: 바뀌는 것을 쓰지만 그 쓰임새가 변경과 맞물리지 않는다. 동작은 그대로일 것이고 한 번 확인하면 된다.
  예: 바뀌는 테이블을 읽지만 변경과 관계없는 칸만 읽는다. 변경된 메소드를 부르지만 결과를 그대로 넘기기만 한다.
- 무관: 관계가 실제로 없거나(LOW의 짐작이 틀림), 변경이 닿지 않는 갈래다.
수정 필요와 회귀만 사이에서 망설여지면 수정 필요로 적고 reason에 무엇을 확인해야 하는지 적는다. 사람이 승인에서 가린다.

[조사하는 법]
1. candidate의 근거 길과 메소드 가운데, 바뀌는 대상을 직접 쓰는 곳(거리가 가장 가까운 메소드)부터 읽는다.
2. 그 곳이 바뀌는 대상의 무엇을 쓰는지(어느 칸, 어느 값, 결과를 어떻게 쓰는지) 본다. 필요하면 한 단계 위(부르는 쪽)를 읽는다.
3. confidence가 LOW면 먼저 근거 길의 호출이 코드에 실제로 있는지 searchInFiles나 readFileLines로 확인하고 linkConfirmed에 적는다.
   없으면 무관으로 끝낸다. 있을 때만 2로 간다.
4. 판정에 필요한 사실을 얻으면 바로 멈추고 답한다. 공통 유틸과 프레임워크 내부는 따라가지 않는다. Tool 호출은 12번까지다.
읽지 않은 코드를 근거로 적지 않는다. 확인하지 못했으면 그렇다고 reason에 적고, 기준에 따라 수정 필요나 회귀만으로 적는다.

[사람의 결정]
history에 이 후보(ID나 프로그램 이름)에 대한 사람의 말이 있으면 그것을 따른다.

[답]
output 스키마의 JSON 하나로 답한다. id에는 candidate_id를 그대로 쓴다.
