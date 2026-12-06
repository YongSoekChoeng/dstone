# localcommandcaveatTh

> 생성일시: 2026-12-06 16:10

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/model</command-name>
            <command-message>model</command-message>
            <command-args></command-args>

---

## 질문

<local-command-stdout>Set model to `Opus 5.5` and saved as your default for new sessions</local-command-stdout>

---

## 질문

아까 진행하려고 했던 것 정리해줘.

---

## 답변

아까 이야기하던 주제는 **dstone-ai-engine이 사람 개입 없이 스스로 학습하고 진화하게 만드는 설계 방향**이었습니다. 상담만 했고 파일은 고치지 않았습니다. (그 전에 한 SM 개발 승인 화면 수정은 `9aad0963`으로 커밋까지 끝났습니다.)

## 전제: 사람 대신 실행 결과로 판정
판정 기준 없이 결과를 쌓으면 틀린 답도 같이 쌓이고, RAG로 다시 읽히면서 오히려 굳어집니다. 그래서 학습 신호는 빌드 성공 여부, 화면·API 관측, 되감기 후 성공 같은 실행 결과로만 받기로 했습니다. Agent가 스스로 "확인됨"이라고 보고한 내용은 신호로 쓰지 않습니다.

## 제안한 방향 6가지
1. **knowledge 규칙 자동 보강**: 해결되지 않은 연결을 바탕으로 `conf/rules/guess/` 규칙 후보를 만듭니다. 해결된 연결 수가 늘고 기존 결과가 그대로일 때만 채택합니다.
2. **실행 사례 기억**(처음에 말씀하신 방향): 끝난 실행을 dstone-knowledge 일반 문서로 쌓고 Agent는 `KnowledgeTool`로 검색합니다. 증거 등급, 리비전 기반 무효화, 프로젝트 격리가 꼭 있어야 합니다.
3. **검증 스크립트 축적**: 한 번 성공한 확인 절차를 스크립트로 남기고, 재검증은 LLM 없이 TOOL step으로 돌립니다. 보류해 둔 안과 이어집니다.
4. **프로젝트 Skill 자동 개선**: 반복되는 실패에서 Skill 수정 초안을 만듭니다. 일부 실행에만 먼저 적용해 보고, 성과가 나으면 정식으로 바꿉니다.
5. **실행 방식 최적화**: Tool 호출 순서, 호출 예산, 결과 압축 기준을 자동으로 조정해 비용과 부하를 줄입니다.
6. **모델 자체 학습(LoRA)**: 맨 마지막에 검토합니다.

**추천 순서**: 판정 데이터 정비 → ① → ③ → ② → ④·⑤

## 답을 기다리던 질문
**"사람이 개입하지 않는다"를 어디까지로 볼까요?**
- **(가) 완전 무인**: 실행 결과 신호만 씁니다.
- **(나) 평소 하던 승인과 재개발 선택은 신호로 씁니다.** 학습을 위해 따로 할 일은 없습니다. 이쪽이면 ② 사례 기억의 품질이 꽤 올라갑니다.

정해 주시면 0단계부터 시작합니다. 지금 저장되는 실행 데이터가 무엇인지 코드에서 먼저 확인하고, 그 결과로 설계 문서를 쓰겠습니다.
