# localcommandcaveatTh

> 생성일시: 2026-12-14 15:15

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/clear</command-name>
            <command-message>clear</command-message>
            <command-args></command-args>

---

## 질문

<pasted_content id="21e5">
/app/dstone/dstone-ai-engine/src/main/resources/schema/99-delete-ai-execution.sql 
에 
v_request_id    VARCHAR := 'REQ-20261214-001';
를 세팅해서 돌려도 sm > 설계  화면 목록에서 사라지지 않는데?
</pasted_content id="21e5">

---

## 답변

스크립트가 실패한 게 아니라, 애초에 그 목록에서는 빠지지 않게 되어 있습니다.

- **설계 목록의 기준은 업무 요청의 상태입니다.** `AI_SM_REQUEST.STATUS`가 `DESIGN`, `DEVELOP`, `DONE`인 요청을 보여 줍니다(`SmController.java:119`). 실행이 있는지는 보지 않습니다.
- **스크립트는 실행 데이터만 지웁니다.** 업무 요청서와 상태는 남깁니다(파일 머리말의 "남기는 것").

그리고 확인하다 보니 **스크립트에 빠진 처리가 하나 있습니다.** 본 실행을 지워도 요청은 `DESIGN`(또는 `DEVELOP`)에 남습니다. 그런데 이 상태에서 설계를 다시 시작하려면 끝난 본 실행이 있어야 합니다(`SmRunService.startMain`). 그래서 지금 그 요청은 **설계를 다시 시작할 수도 없습니다.**

원하는 결과에 따라 아래 중 하나를 `dstone_ai` DB에서 실행하시면 됩니다.

**1. 요청은 살리고 설계 전으로 되돌리기**

설계·개발 목록에서 빠지고, 전산관리 화면에서 설계를 다시 시작할 수 있습니다.

```sql
UPDATE AI_SM_REQUEST
   SET STATUS = 'CONFIRMED', UPDATED_AT = now()
 WHERE REQUEST_ID = 'REQ-20261214-001'
   AND STATUS IN ('DESIGN', 'DEVELOP', 'DONE');
```

**2. 요청까지 완전히 삭제하기**

실행 삭제 스크립트를 먼저 돌린 다음 실행합니다.

```sql
BEGIN;
DELETE FROM AI_SM_PLAN           WHERE REQUEST_ID = 'REQ-20261214-001';
DELETE FROM AI_SM_MESSAGE        WHERE REQUEST_ID = 'REQ-20261214-001';
DELETE FROM AI_SM_ASSIST_MESSAGE WHERE REQUEST_ID = 'REQ-20261214-001';
DELETE FROM AI_SM_ATTACHMENT     WHERE REQUEST_ID = 'REQ-20261214-001';
DELETE FROM AI_SM_FEEDBACK       WHERE REQUEST_ID = 'REQ-20261214-001';
DELETE FROM AI_SM_HISTORY        WHERE REQUEST_ID = 'REQ-20261214-001';
DELETE FROM AI_SM_REQUEST        WHERE REQUEST_ID = 'REQ-20261214-001';
COMMIT;
```

디스크의 요청 폴더는 남습니다. 지운 요청이 그날의 마지막 번호였다면 새 요청이 같은 ID를 다시 쓸 수 있으니, 폴더도 함께 지우는 편이 안전합니다.

`99-delete-ai-execution.sql`은 **본 실행이 하나도 남지 않으면 요청 상태를 `CONFIRMED`로 되돌리도록** 고치는 게 맞다고 봅니다. 원하시면 반영하겠습니다. 파일과 DB는 아직 아무것도 바꾸지 않았습니다.
