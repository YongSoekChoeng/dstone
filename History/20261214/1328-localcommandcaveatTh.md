# localcommandcaveatTh

> 생성일시: 2026-12-14 13:28

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/clear</command-name>
            <command-message>clear</command-message>
            <command-args></command-args>

---

## 질문

<pasted_content id="8b2c">
/app/dstone/dstone-ai-engine/src/main/resources/schema/ 안의 sql 들 정리해줘. 아래의 세개 파일로.
01-init-postgresql-dstone-ai.sql
02-create-table-postgresql-dstone-ai.sql
03-create-data-postgresql-dstone-ai.sql

또 99-delete-ai-execution.sql 파일을 만들어서 
v_execution_id 혹은 v_request_id 만 세팅하면 해당 execution 관련 데이터를 삭제해주는 pl-sql 만들어줘.
</pasted_content id="8b2c">

---

## 답변

이제 빈 DB에 새 스크립트를 실행해 개발 DB(`dstone_ai`)와 스키마를 비교하고, 삭제 스크립트는 개발 DB 사본에서만 시험합니다.

---

## 답변

스키마 비교와 삭제 시험 모두 통과했습니다. 지워진 `04`~`10`을 가리키던 주석과 문서를 고친 뒤 커밋하고 푸시합니다.

---

## 답변

정리해서 커밋하고 `main`에 푸시했습니다(`8c53c1a9`).

**스키마 폴더** (`dstone-ai-engine/src/main/resources/schema/`)

| 파일 | 내용 |
|---|---|
| `01-init-…` | 그대로입니다. |
| `02-create-table-…` | `ALTER`와 `04`~`10`의 변경분을 `CREATE TABLE`에 합쳤습니다. 영역 7개로 다시 묶었고, SM·실패 분석 테이블에 코멘트를 달았습니다. |
| `03-create-data-…` | 내용은 그대로이고 주석 한 줄만 다듬었습니다. |
| `99-delete-ai-execution.sql` | 새로 만들었습니다. |

`04`~`10`은 삭제했고, 이를 가리키던 매퍼 주석과 문서 2개(`14`, `17`)도 고쳤습니다.

**삭제 스크립트 사용법**

`DECLARE`의 `v_execution_id`나 `v_request_id` 중 하나만 채워 실행합니다.

```bash
psql -h localhost -U dstone_ai -d dstone_ai -v ON_ERROR_STOP=1 -f 99-delete-ai-execution.sql
```

- **지우는 것:** 실행 기록(step·파일 목록·지표), 그 실행에서 오간 SM 도우미 대화, 관련된 반복 평가 결과와 실패 분석입니다.
- **남기는 것:** 업무 요청서와 그 상태, 정의 묶음, 디스크의 작업 폴더입니다. 요청 ID로 지워도 요청 상태는 되돌리지 않습니다.
- **안전장치:** 대기 중이거나 도는 중인 실행이 있으면 아무것도 지우지 않습니다.

**확인한 것**
- 임시 PostgreSQL에서 `02`·`03`을 두 번 실행해도 오류가 없었습니다.
- 새 `02`로 만든 스키마는 정리 전 `02`와 같습니다.
- 삭제 스크립트는 개발 DB 사본에서 실행 1건, 요청 단위, 평가 실행, 차단되는 경우를 시험했습니다. 개발 DB의 데이터는 건드리지 않았습니다.

**알아 두실 점**
- **오래된 DB:** 이제 `02`를 다시 실행해도 빠진 컬럼이 붙지 않습니다. Windows 쪽처럼 변경분을 다 적용하지 않은 DB가 있으면 git 이력(`16351c1c`)의 `04`~`10`을 써야 합니다.
- **개발 DB와의 차이:** 개발 DB에는 쓰지 않는 컬럼 `AI_BENCH_PROJECT.FRONTEND_DIR`이 남아 있습니다.
- **관리자 메뉴:** 개발 DB는 `ADMIN` 권한에 SM 메뉴가 연결돼 있지만 `03`에는 없습니다. 새로 설치할 때도 관리자에게 SM 메뉴가 보여야 하면 `03`에 추가하겠습니다.

---

## 질문

개발 db라는게 뭐야? 지금 db는 하나잖아 ?

---

## 답변

맞습니다, DB는 하나입니다. 제가 "개발 DB"라고 부른 것은 지금 쓰시는 이 `dstone_ai`(WSL의 PostgreSQL, `localhost:5432`)입니다. 따로 있는 DB처럼 읽히게 써서 헷갈리게 했습니다.

앞서 "Windows 쪽처럼 변경분을 다 적용하지 않은 DB가 있으면"이라고 한 것은 확인하지 않고 한 말이었습니다. Windows 쪽 설정도 `localhost:5432`를 가리키고, 이 DB에 정리 전 `02`에 없던 빠진 컬럼도 없으니 따로 하실 일은 없습니다.

앞의 주의점을 이 DB 기준으로 다시 적으면 이렇습니다.
- **스키마:** 새 `02`와 같습니다. 다른 점은 쓰지 않는 컬럼 `AI_BENCH_PROJECT.FRONTEND_DIR`이 하나 남아 있다는 것뿐이고, 그대로 둬도 동작에는 영향이 없습니다.
- **관리자 메뉴:** 지금 DB의 `ADMIN` 권한에는 SM 메뉴가 연결돼 있는데 `03`에는 없습니다. 이 DB를 새로 만들면 그 연결이 빠지니, 유지하시려면 `03`에 추가하겠습니다.

---

## 질문

관리자는 모든 메뉴 접근이 가능해야해

---

## 답변

관리자는 이제 메뉴를 따로 연결하지 않아도 모든 메뉴에 접근합니다. 커밋해서 푸시했습니다(`834e4c6c`).

- **동작:** 관리자 권한(`ADMIN_YN='Y'`)이 있으면 사용 중인 메뉴가 모두 보이고 열립니다. AI 화면과 Knowledge 화면에 똑같이 적용되고, 새로 추가하는 메뉴도 바로 보입니다.
- **권한관리 화면:** 관리자 권한을 고르면 메뉴 선택 칸이 사라지고, 목록에는 "전체"로 표시됩니다.
- **`03` 기본 데이터:** 필요 없어진 `ADMIN` 메뉴 연결은 지웠습니다. 앞서 말씀드린 SM 메뉴 누락도 이걸로 해결됩니다.
- **지금 DB:** 기존 연결 행은 남아 있지만 동작에는 영향이 없어 건드리지 않았습니다.

**적용하려면** `dstone-common`을 먼저 빌드한 뒤 `dstone-ai-engine`과 `dstone-knowledge`를 다시 빌드해서 재기동해야 합니다. 실행 중인 앱은 건드리지 않았습니다.

메뉴 조회 SQL은 DB에서 확인했고 JavaScript는 문법 검사만 했습니다. 바뀐 권한관리 화면은 브라우저로 열어 보지 않았으니 재기동 후 한 번 봐 주세요.
