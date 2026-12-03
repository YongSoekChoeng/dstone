# localcommandcaveatTh

> 생성일시: 2026-12-03 13:19

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/clear</command-name>
            <command-message>clear</command-message>
            <command-args></command-args>

---

## 질문

sm-request-interview-agent 에이전트가 html 형식의 첨부는 못받는건가?

---

## 답변

에이전트 문제가 아닙니다. 업로드 단계에서 서버가 HTML 파일을 거절합니다. 그래서 `sm-request-interview-agent`까지 첨부가 전달되지 않습니다.

**원인: `SmAttachmentService.java`가 받는 확장자를 정해 두고 있음**

- `dstone-ai-engine/src/main/java/net/dstone/ai/sm/request/SmAttachmentService.java:38-57`의 `TYPES` 맵에 등록된 확장자만 받습니다.
  - 이미지: png, jpg, jpeg, gif, webp
  - 문서: pdf, doc, docx, xls, xlsx, ppt, pptx, hwp, hwpx
  - 글자 파일: txt, md, csv
- `add()` 메소드(90~94줄)는 이 맵에 없는 확장자를 400 오류로 돌려보냅니다. 오류 문구는 "올릴 수 없는 형식입니다. 이미지, PDF, 오피스 문서, 글자 파일만 올릴 수 있습니다."입니다. `.html`이나 `.htm`도 여기에 해당합니다.
- 화면(`static/ai/assets/js/sm-request.js`)에는 파일 형식을 거르는 설정(`accept`)이 없습니다. 파일 선택은 되지만 올리는 순간 서버가 거절합니다.

Agent 정의(`conf/definitions/agents/sm/sm-request-interview-agent.md`)는 형식을 따지지 않습니다. 첨부는 `content`(뽑아 둔 글)로만 받습니다.

**HTML을 받게 하려면**

`TYPES`에 `TYPES.put("html", "text/html");`과 `TYPES.put("htm", "text/html");` 두 줄을 넣으면 됩니다. 글자는 `extract()`가 쓰는 Tika(`TikaDocumentReader`)가 HTML에서 본문만 뽑습니다. 이 방식에는 한계가 있습니다.

- 태그와 스크립트, 스타일은 빠집니다. 화면 모양(배치, 버튼 위치)은 Agent에게 전달되지 않습니다.
- 화면 HTML을 그대로 Agent에 넘기려면 Tika로 뽑지 말고 원문을 읽는 별도 처리가 필요합니다. 이때도 20000자 제한(`MAX_TEXT`)은 그대로입니다.

지금 바로 쓰려면 화면은 캡처 이미지로 올리면 됩니다. 소스가 필요하면 확장자를 `.txt`로 바꿔 올리면 원문 그대로 전달됩니다.

`html`·`htm`을 받도록 고칠까요? 고친다면 Tika로 본문만 뽑을지, 원문을 그대로 넘길지 정해 주세요.
