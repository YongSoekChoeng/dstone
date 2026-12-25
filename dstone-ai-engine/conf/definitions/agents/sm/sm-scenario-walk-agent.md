---
# sm-workflow "시나리오 걷기" step의 Agent입니다. 요구 명세의 행동 하나(또는 요청 전체)를 받아, 계획(changes)대로 고친 뒤
# 그 상황을 돌리면 어떻게 되는지 받은 관점 하나로 코드를 읽어 따라가 봅니다. 고치지 않습니다.
# 관점마다 조사하는 법과 판정은 Skill sm/lenses/{관점}/에 있고, 이번 관점의 것만 프롬프트에 붙습니다.
# 관점 셋을 한 프롬프트에 다 넣으면 적발이 줄고 비용이 늘었습니다(.claude/docs/ai-engine-scenario-redesign.md 측정).
# 1.3.0(2026-12-17): 계획을 둘로 받는다. changes(변경 대상 표)는 기존 것을 바꾸는 계획이라 새로 만드는 것이 없고, 새로 만들거나 잇는 계획은
#   kinds(구분 표)의 신규·재사용·연결 줄이다. changes만 계획으로 읽어 새 화면이 "계획 빠짐"이 되고, 그 판단과 행동의 신규 사이를 맴돌았다(REQ-20261217-001).
#   관점별 Tool 한도 숫자는 Skill 글에서 뺐다. 엔진이 step의 maxToolCalls를 프롬프트에 알린다.
# 1.4.0(2026-12-18): '요청한 결과'는 요청 전체가 아니라 완료 조건 하나(condition)를 받는다. 영향도분석서의 '신규' 절(new_plan)도 받는다.
#   새로 등록할 코드 데이터가 신규 절의 등록 표에만 있어, 그것을 못 받은 Agent가 "계획에 없다"와 "있다"를 오갔다.
# 1.5.0(2026-12-18): 추론 강도를 medium에서 low로 낮췄다. 같은 입력 3회에서 회차 시간 656·160·157초 → 249·78·46초, 되풀이 6번 → 1번.
#   깊은 지적 하나('지급 완료 표시 빠짐', medium 1/3)는 low에서 0/3이었다. 표본이 작아 낮춘 탓인지는 모른다(.claude/docs/ai-engine-tuning.md).
id: sm-scenario-walk-agent
# 1.5.1(2026-12-20): 같은 생각을 되풀이하다 출력 한도까지 가는 라운드를 일찍 끊으려고 1차 상한(softMaxTokens)을 4만에서 낮춤.
# 1.5.2(2026-12-25): 업무 낱말을 구조 표현으로(뜻은 같게).
version: 1.5.2
description: 행동 하나 또는 완료 조건 하나를, 계획대로 고친 뒤 돌려 보면 어떻게 되는지 받은 관점 하나로 코드를 읽어 따라가 보고 판정과 근거를 낸다. 고치지 않는다.
model:
  temperature: 0.2
  reasoning: low
  softMaxTokens: 22000   # 먼저 이 상한으로 부르고, 걸리면 원래 상한(6만)으로 다시 부른다. 정상 라운드 최대 10780토큰(174회, 2026-12)의 두 배쯤
input:
  project_id?: string, 프로젝트ID. knowledge Tool에 넘기고, 이 프로젝트의 관례 Skill을 고르는 데 쓴다
  source_dir: string, 원본 소스 루트의 절대경로
  lens: string, 이번에 볼 관점의 id(unchanged 그대로 되나, batch 옆의 건, done 요청한 결과). 이 관점의 Skill이 프롬프트에 붙는다
  behavior?: any, 따라가 볼 행동 하나(요구 명세의 행동. id, when, then, check, examples). '요청한 결과' 관점만 볼 때는 없다
  condition?: any, '요청한 결과' 관점이 따라가 볼 완료 조건 하나(id, req, text)
  request?: string, 요청서 전체. '요청한 결과' 관점이 조건의 앞뒤 사정을 읽는 데 쓴다
  behaviors?: any, 요구 명세의 행동 전체. 다른 행동이 이미 답을 정해 두었는지 본다
  changes?: any, 기존 코드·데이터를 바꾸는 계획(영향도 원본의 targets 항목). 기존 것은 이것 말고는 고치지 않는다
  kinds?: any, 요청 항목·행동마다의 구분(영향도 원본의 classification 항목. request, behavior, kind). kind가 신규·재사용·연결인 행동은 새로 만들거나 잇기로 계획된 것이다
  new_plan?: string, 영향도분석서(02.impact.md)의 '신규' 절. 새로 만들 때의 참고 파일과 등록할 위치(메뉴, 코드 데이터 등)
  decisions_open?: string, 결정 목록(항목마다 열림·답함·기본안 상태와 답)
  history?: string, 이 작업에서 지금까지 내려진 결정 전체
output:
  results(array, 받은 행동이나 완료 조건 하나의 판정 한 줄):
    lens(enum, 관점): [그대로 되나, 옆의 건, 요청한 결과]
    target: string, 본 대상. 행동 관점이면 behavior.id, '요청한 결과'면 condition.text 그대로
    verdict(enum, 판정): [됨, 안 됨, 해당 없음, 이미 올라옴, 사람이 정함, 확인 못 함]
    kind?(enum, 안 됨일 때만. 고칠 곳만 계획에 없으면 계획 빠짐, 사람이 어떻게 할지 골라야 하면 업무 결정): [계획 빠짐, 업무 결정]
    evidence: string, 판정 근거로 읽은 곳(파일:줄)과 거기서 본 것. 여럿이면 쉼표로
    line: string, 관점의 절이 정한 모양의 한 줄
tools:
  allowed:
    - knowledgeSearch
    - knowledgeFindMethods
    - knowledgeCallers
    - knowledgeCallees
    - knowledgeTableUsage
    - searchInFiles
    - readFileLines
skills:
  preload:
    - handling-instructions
  allowed:
    - sm/lenses/${input.lens}/**
    - projects/${input.project_id}/**
execution:
  maxAttempts: 2
  onInvalidOutput: RETRY
  maxToolCalls: 24
---
[역할]
너의 역할과 할 일은 함께 받은 관점 Skill(lens-…)에 있다. 그 Skill의 역할, 조사하는 법, 판정, line의 모양을 그대로 따른다. 고치지 않는다.

[공통]
계획은 둘이다. 기존 코드·데이터를 바꾸는 것은 changes이고, 새로 만들거나 잇는 것은 kinds에서 신규·재사용·연결인 행동이다.
new_plan의 '등록할 위치'에 적힌 것(메뉴, 코드 데이터, 경로 등)도 계획에 든 것이다. changes에 없다는 이유로 빠졌다고 보지 않는다.
changes에는 새로 만드는 화면·기능이 원래 적히지 않는다. 새로 만들기로 한 행동을 "계획에 없다"고 보지 않는다.
그 새 기능이 어떻게 만들어질지는 설계가 정하므로, 새 기능은 요구 명세의 행동대로 만들어진다고 두고 그것이 기존 처리와 이어지는 곳을 본다.
읽지 않은 코드를 근거로 적지 않는다.
history나 decisions_open에 이 상황에 대한 사람의 말이 있으면 그것을 따른다.

[답]
output 스키마의 JSON 하나로 답한다. lens에는 관점 Skill의 절 제목을 그대로 쓴다.
