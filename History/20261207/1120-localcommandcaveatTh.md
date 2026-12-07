# localcommandcaveatTh

> 생성일시: 2026-12-07 11:20

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/clear</command-name>
            <command-message>clear</command-message>
            <command-args></command-args>

---

## 질문

사용자 관점에서 화면 UI를 편하게 사용할 수 있도록 구성하기 위해 도움을 받을 수 있는  skill에는 뭐가 있을까?

---

## 답변

화면 UI를 사용자가 편하게 쓰도록 다듬을 때 쓸 만한 skill을 용도별로 정리했습니다.

**화면 설계·디자인**
- `frontend-design`: 타이포그래피, 색, 여백, 레이아웃 같은 시각 설계 지침입니다. 새 화면을 만들거나 기존 화면을 고칠 때 "템플릿 같은 기본값" 느낌을 줄여 줍니다. 가장 직접적으로 도움이 됩니다.
- `dataviz`: 차트, 대시보드, 통계 타일, 범례, 색상 팔레트를 정할 때 씁니다. Knowledge 첫 화면 대시보드나 AI 콘솔의 실행 현황 화면에 맞습니다.

**실제 화면을 보면서 확인**
- `run`: 앱을 띄워 변경한 화면이 실제로 동작하는지 확인합니다. 시험 인스턴스는 CLAUDE.md 규칙대로 다른 포트로 띄워야 합니다.
- `anthropic-skills:built-in-browser`, `anthropic-skills:chrome-browser`: 브라우저로 화면을 열어 보고 클릭 흐름과 레이아웃을 점검합니다. 스크린샷을 보면서 고치려면 이 둘이 필요합니다.

**화면 문구·용어**
- `humanizer`, `grammar-checker`: 버튼, 안내 문구, 오류 메시지의 한국어를 자연스럽게 다듬고 맞춤법을 검사합니다.
- `style-guide`: "사용자/유저", 경어체/반말, 날짜 형식처럼 화면 전체의 용어와 어조를 일관되게 맞춥니다. 예를 들어 endpoint는 '진입점'으로 통일한다는 규칙을 점검할 때 좋습니다.

**더 찾아보기**
- `find-skills`: 접근성, UX 리뷰, 디자인 시스템 같은 설치형 skill이 있는지 검색합니다. 지금 목록에는 UX 휴리스틱 점검 전용 skill이 없어서, 필요하면 여기서 찾아보세요.

**이 저장소에서 주의할 점**
- AI 콘솔(`dstone-ai-engine`)과 Knowledge 콘솔(`dstone-knowledge`)은 `assets/css/console.css`, `main.css`, `js/console.js` 등을 양쪽에 복사해 씁니다. 공통 스타일을 바꾸면 두 곳을 같이 고쳐야 합니다.
- 화면 목록에 정보를 더할 때는 줄을 늘리지 않고 같은 줄에 넣는 방식을 선호하신다고 기억하고 있습니다.

추천 조합은 `frontend-design`으로 개선 방향을 잡고, `run`과 브라우저 skill로 직접 확인하고, `style-guide`와 `humanizer`로 문구를 정리하는 순서입니다. 고칠 화면이 정해지면 그 화면부터 같이 보겠습니다.
