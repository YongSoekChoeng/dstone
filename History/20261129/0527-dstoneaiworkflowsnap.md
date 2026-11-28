# dstoneaiworkflowsnap

> 생성일시: 2026-11-29 05:27

## 질문

dstone.ai.workflow.snapshot.enabled 가 true 가 아니라면 화면상에서 평가사례 만들기 버튼 안보이게 처리 해줘.

---

## 답변

상태를 화면에 알려 주는 API를 하나 추가하고, 꺼져 있으면 평가 사례 버튼 두 개를 숨기도록 고치겠습니다.

---

## 답변

`dstone.ai.workflow.snapshot.enabled`가 `true`가 아니면 실행 관리 화면에서 평가 사례 만들기 버튼이 보이지 않도록 고쳤습니다. 컴파일과 JS 문법 검사는 통과했지만, 앱을 띄워 화면에서 확인하지는 않았습니다.

**숨기는 버튼**
- 진행 기록의 [평가 사례로 만들기]
- 실행 머리의 [Workflow 평가 사례로 만들기]. 이 버튼은 스냅숏 없이도 사례를 만들 수 있지만, "평가 사례 만들기 버튼"으로 보고 함께 숨겼습니다. 계속 보여야 하면 말씀해 주세요.

**바꾼 내용**
- `EvalController.java`: 스냅숏이 켜져 있는지 알려 주는 `GET /api/ai/eval/drafts/status`를 추가했습니다.
- `workflow.html`, `workflow-admin.js`: 두 버튼은 기본으로 숨기고, 응답의 `snapshotEnabled`가 `true`일 때만 보여 줍니다. 상태를 확인하지 못해도 숨긴 채로 둡니다.
- 문서: `docs/09.dstone-ai-engine.md`, `docs/09.dstone-ai-engine-workflow-eval.md`, `.claude/docs/ai-engine-features.md`에 반영했습니다.

설정 항목을 아예 적지 않으면 기존 기본값이 `true`라서 버튼이 보입니다. `false`처럼 `true`가 아닌 값을 적으면 숨겨집니다.

화면에 적용하려면 `dstone-ai-engine`을 다시 빌드해 재기동(k8s면 재배포)해야 합니다. 커밋은 하지 않았습니다.
