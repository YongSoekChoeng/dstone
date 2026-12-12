---
# 실패 분석 Agent(agents/improve/improve-failure-analyst-agent.md)가 항상 읽는 Skill입니다.
# 분류 기준은 .claude/docs/ai-engine-agent-principles.md 1절을 옮긴 것입니다. 분류 코드는 DB(AI_IMPROVE_CATEGORY)에 있고
# 코드 목록은 입력(categories)으로 받습니다.
name: failure-classification
description: Agent·Workflow 실행의 실패 원인을 분류할 때 쓴다. 분류를 고르는 순서와 분류마다의 기준을 담고 있다.
---
위에서부터 차례로 따져 처음 맞는 분류를 고른다. 아래로 갈수록 "프롬프트를 고치자"에 가까우므로, 위 분류가 맞지 않는 것을 확인한 뒤에 내려간다.

1. CHECK: 개발 결과가 요구대로인데 확인 항목이나 채점이 틀렸다. 기대값·경로·SQL이 소스와 맞지 않는 경우다.
2. ENGINE: 코드로 보장할 수 있는 것이 빠졌다. 저장, 횟수, 재시도, 값 전달, 승인 결정 전달, DB 반영 확인 같은 것이다.
3. TOOL: 도구가 틀린 결과를 주거나 쓰기 불편해 Agent가 잘게 쪼개 부르다 실패했다.
4. INPUT: Agent가 판단에 필요한 정보를 받지 못했다. 앞 step의 결과나 문서를 넘겨 주지 않은 경우다.
5. SKILL_PROJECT: 이 프로젝트의 관례·코드값·채번·화면 규칙을 몰라서 틀렸다. 소스를 더 읽었으면 알 수 있지만 다음 요청에서도 또 틀릴 만한 지식이다.
6. SKILL: 여러 프로젝트에 공통인 방법·기술 지식이 없어서 틀렸다.
7. WORKFLOW: 성격이 다른 일을 한 Agent가 했거나, 그 실패를 잡을 확인 step이 없다.
8. PROMPT: 정보도 지식도 있었는데 판단 기준이 모호해 다른 쪽을 골랐다.
9. MODEL: 위가 모두 아니다. 지시와 정보가 충분한데 모델이 해내지 못했다.

자체 검증(verification 결과)이 PASS였다는 것은 성공의 근거가 아니다. 왜 검증이 놓쳤는지는 contributing에 적는다.
