# localcommandcaveatTh

> 생성일시: 2026-12-13 10:36

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/clear</command-name>
            <command-message>clear</command-message>
            <command-args></command-args>

---

## 질문

<pasted_content id="19b5">
TO-BE 문서 체계를 메인(중심)으로 AS-IS 문서를 합쳐줘.
특히 sm-workflow 는 반드시 들어가야 해.
12.dstone-ai-engine-sm-workflow.html 이렇게 하면 어떨까?
그리고 최종적으로 기존 05.dstone-ai-engine 를 제거하고 99.dstone-ai-engine 를 05.dstone-ai-engine 로 옮긴 후 99.dstone-ai-engine 를 삭제하고
커밋 푸시해줘.

<AS-IS 문서>
/app/dstone/docs/05.dstone-ai-engine
<TO-BE 문서>
/app/dstone/docs/99.dstone-ai-engine
</pasted_content id="19b5">

---

## 답변

기존 05 문서를 TO-BE 문서 체계의 12~17번 페이지로 옮기고 있습니다. 지금은 Markdown 변환 스크립트를 만드는 중입니다.

---

## 답변

폴더는 옮겼고, 이제 옛 경로를 가리키는 참조를 고치고 있습니다. 방금 스크립트는 임시 경로가 비어 있어 실패해서 다시 돌립니다.

---

## 답변

`05.dstone-ai-engine`을 새 HTML 가이드(00~17) 하나로 합치고 `99` 폴더는 없앴습니다. 커밋 `526d9d57`로 `main`에 푸시했습니다. 링크 검사에서 깨진 링크는 없었고, mermaid 그림이 있는 페이지는 모두 정상으로 그려졌습니다.

| 번호 | 페이지 | 원래 문서 |
|---|---|---|
| 00~11 | 이해 가이드 | 기존 `99` 폴더 |
| 12 | `12.dstone-ai-engine-sm-workflow.html` (말씀하신 이름) | sm-workflow HTML 가이드 |
| 13 | sm-workflow 노드별 해설 | `dstone-ai-engine-sm-workflow.md` |
| 14 | 정의 파일·API·운영 레퍼런스 | `dstone-ai-engine.md` |
| 15 | Workflow 한 번이 지나가는 길 | `dstone-ai-engine-workflow.md` |
| 16 | 엔진개선(반복 평가) | `dstone-ai-engine-improve.md` |
| 17 | 클래스·메소드 사전 | `dstone-ai-engine.html` |

- **함께 고친 것:** 모든 페이지 목차와 00번 첫 화면에 12~17을 넣었습니다. `CLAUDE.md`, `docs/README.md`, `.claude/docs`, 다른 모듈 문서, 스키마 SQL 주석의 경로도 새 이름으로 바꿨습니다. 원본 목차에서 이미 깨져 있던 링크 몇 개도 바로잡았습니다.
- **Markdown 원본:** 네 파일은 HTML로 바꾼 뒤 지웠습니다. 앞으로는 HTML을 직접 고쳐야 하고, 원본은 git 이력에 남아 있습니다.
- **17번은 예전 내용입니다:** 옛 HTML을 거의 그대로 옮긴 것이라 지금 소스와 다른 곳이 있습니다(예: step 93개로 적혀 있지만 12번 기준은 91개). 03번과 겹치기도 해서, 필요 없으면 빼 드리겠습니다.
- **남겨 둔 것:** `docs/temp`의 설계 메모에 있는 옛 경로(`docs/09.…`)는 고치지 않았습니다.
