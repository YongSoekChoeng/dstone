# appdstonedocs_아래의_파일

> 생성일시: 2026-12-12 09:16

## 질문

/app/dstone/docs 아래의 파일들을 정리해줘. 동일 모듈별로 넘버링+모듈명디렉토리 식으로 구성했으면 좋겠고 모듈과 상관없는 내용들은 별도로 구분되게 구성했으면 좋겠어. 네 생각을 먼저 말해줘.

---

## 답변

먼저 docs 아래 현황을 확인하겠습니다.

---

## 답변

# docs 정리안

## 현황에서 눈에 띄는 점
- 01~04는 모듈과 무관한 문서(색인, 환경, 빌드, 클라우드 구조)이고, 05~11이 모듈 문서입니다. 번호는 이미 이 순서로 나뉘어 있는데 한 폴더에 섞여 있습니다.
- 같은 모듈의 문서가 여러 파일로 흩어져 있습니다. ai-engine은 3개(`09.*-workflow`, `09.*-sm-workflow`, 본문)이고, knowledge는 3개(`11.*-rag`, `11.*-rules`, 본문)입니다.
- `01.index.md`와 `README.md`는 둘 다 색인 역할이라 겹칩니다.
- `images/`와 `data/`는 모듈 구분 없이 한 곳에 있습니다. saga 그림, jenkins 그림, 모듈별 Postman 컬렉션, rabbitmq 설정이 섞여 있습니다.
- `.html` 두 개는 `.md`에서 만든 산출물로 보이는데, 하나가 13MB입니다.

## 제안 구조
```
docs/
├── README.md                  ← 전체 색인 (01.index.md를 흡수)
├── 00.project/                ← 모듈과 무관한 내용
│   ├── environment.md         (현 02)
│   ├── build.md               (현 03)
│   ├── cloud-architecture.md  (현 04)
│   ├── software/              (설치 소프트웨어 목록)
│   ├── images/                (jenkins 그림)
│   └── data/                  (rabbitmq 설정, install-all-wsl.txt)
├── 05.dstone-common/
├── 06.dstone-boot/
├── 07.dstone-batch/           (+ postman 컬렉션)
├── 08.dstone-batchadmin/
├── 09.dstone-ai-engine/       (본문, workflow, sm-workflow, postman, 시드 데이터)
├── 10.dstone-saga/            (+ saga 그림)
├── 11.dstone-knowledge/       (본문, rag, rules)
└── temp/                      (그대로)
```

## 번호는 05~11을 그대로 두자는 의견
- 모듈 번호를 새로 매기면(common=01 등) 기존 참조가 모두 깨집니다. `CLAUDE.md`의 `docs/09 8.6절`, `docs/11 3장`, `.claude/docs/*`, 코드 주석, 스킬(`docs/02.environment.md`), 메모리에 이 번호가 퍼져 있습니다.
- 대신 번호 없는 `00.project`를 맨 앞에 두면, 01~04의 빈자리가 어색하긴 해도 "번호 없이 앞에 있는 것 = 공통"으로 읽힙니다.
- 01부터 다시 매기는 쪽이 더 깔끔하다고 생각하시면 그렇게 해도 됩니다. 그 경우 참조를 전부 일괄 치환해야 하니 작업량이 늘어납니다.

## 작업 방식
1. `git mv`로만 옮겨서 이력을 보존합니다.
2. 옮긴 뒤 `docs/` 경로를 참조하는 곳을 전수 검색해서 고칩니다. 대상은 `CLAUDE.md`, `.claude/docs`, 스킬, 각 모듈 README, 문서 안의 상대 링크와 이미지 경로, Jenkinsfile, 코드 주석, 메모리입니다.
3. `README.md` 색인을 새 구조로 다시 씁니다.
4. 링크가 깨지지 않았는지 확인한 뒤, 한 번에 커밋합니다.

## 정하실 것
1. **saga**: CLAUDE.md의 모듈 목록에는 없는 문서입니다. 독립 모듈 문서로 두면 됩니까, 아니면 boot/batch에 딸린 설계 문서입니까?
2. **`.html` 두 개**: `.md`에서 생성되는 산출물이면 git에서 빼고 `.gitignore`로 돌리는 게 좋다고 봅니다. 13MB가 이력에 계속 쌓이기 때문입니다. 생성 방법이 따로 있는지, 아니면 수작업으로 만든 파일인지 알려 주세요.
3. **`09.*-workflow.md`(12-07 이후 갱신 없음)와 `11.*-rag/rules.md`(11-18 이후 갱신 없음)**: 본문에 흡수됐거나 낡았을 수 있습니다. 옮기기 전에 내용을 대조해 보고, 중복이면 삭제를 제안하겠습니다. 이 확인은 승인 없이 지우지 않겠습니다.
4. **번호 체계**: 05~11 유지(추천)와 01부터 재번호 중 어느 쪽입니까?

답을 주시면 바로 진행하겠습니다.

---

## 질문

<pasted_content id="fa48">
  1. saga: CLAUDE.md의 모듈 목록에는 없는 문서입니다. 독립 모듈 문서로 두면 됩니까, 아니면 boot/batch에 딸린
     설계 문서입니까?
     => boot 에 딸린 문서.
  2. .html 두 개: .md에서 생성되는 산출물이면 git에서 빼고 .gitignore로 돌리는 게 좋다고 봅니다. 13MB가 이력에
     계속 쌓이기 때문입니다. 생성 방법이 따로 있는지, 아니면 수작업으로 만든 파일인지 알려 주세요.
     => dstone-ai-engine 모듈에 속한 문서.
  3. 09.*-workflow.md(12-07 이후 갱신 없음)와 11.*-rag/rules.md(11-18 이후 갱신 없음): 본문에 흡수됐거나 낡았을
     수 있습니다. 옮기기 전에 내용을 대조해 보고, 중복이면 삭제를 제안하겠습니다. 이 확인은 승인 없이 지우지
     않겠습니다.
     => 09는 dstone-ai-engine 관련 문서들이고 11은 dstone-knowledge 관련 문서들이야.
  4. 번호 체계: 05~11 유지(추천)와 01부터 재번호 중 어느 쪽입니까?
     => 깔끔하게 01부터 재번호 해줘.
</pasted_content id="fa48">

---

## 답변

먼저 `docs/` 경로를 참조하는 곳을 전부 찾겠습니다.

---

## 답변

참조 형태를 먼저 정리합니다.

---

## 답변

`01.index.md`와 `README.md`가 어떻게 겹치는지 확인합니다.

---

## 답변

구조와 이동표는 정해졌습니다. 씨앗 데이터 파일의 소속을 확인하고, 이동과 참조 갱신을 스크립트로 한 번에 처리하겠습니다.

---

## 답변

`.jsonl` 업로드는 knowledge의 RAG 문서에 나오는 기능이라 시드 파일은 knowledge 쪽으로 둡니다. 이제 스크립트를 작성합니다.

---

## 답변

이동이 끝났습니다. 비어 남은 폴더를 지우고 문자열 참조와 상대 링크를 갱신합니다.

---

## 답변

문자열 치환이 코드·설정 파일에도 닿았으니 결과가 맞는지 diff로 확인합니다.

---

## 답변

제 변경 파일에는 남의 수정이 섞이지 않았습니다. 이제 README 2절을 새 구조로 다시 쓰고 `01.index.md`를 흡수합니다.

---

## 답변

README의 두 설명을 실제 내용에 맞게 고치고, 옛 파일명이 남은 곳을 찾습니다.

---

## 답변

이제 `docs/` 전체의 상대 링크와 이미지 경로가 실제 파일을 가리키는지 검사합니다.

---

## 답변

README 1~5절에는 이동 전 기준의 상대 링크가 남아 있어서 고칩니다. 나머지 "깨짐"(`위`, `step26`, 정규식 조각)은 원래 링크가 아닌 오탐입니다.

---

## 답변

제 변경분만 골라 커밋합니다. 다른 세션이 작업 중인 파일 8개와 미추적 `TestServerService.java`는 제외합니다.

---

## 답변

`docs/` 정리를 끝내고 로컬에 커밋했습니다(`6733f9b1`, 푸시는 하지 않았습니다). 번호는 01부터 다시 매겼고, 파일 이동은 모두 `git mv`라 이력이 이어집니다.

## 새 구조
```
docs/
├── README.md                      전체 색인 (01.index.md를 합침)
├── 00.project/                    모듈과 무관한 문서
│   ├── 01.environment.md, 02.build.md, 03.cloud-architecture.md
│   ├── software/                  설치 가이드 17개
│   ├── images/                    jenkins 그림
│   └── data/                      rabbitmq 설정, install-all-wsl.txt
├── 01.dstone-common/
├── 02.dstone-boot/                dstone-boot.md, dstone-saga.md, images/saga-*.svg
├── 03.dstone-batch/               + data/ (Postman)
├── 04.dstone-batchadmin/
├── 05.dstone-ai-engine/           본문·workflow·sm-workflow (md/html), data/ (Postman)
├── 06.dstone-knowledge/           본문·rag·rules, data/ (RAG 시드 jsonl)
└── temp/                          그대로
```
- 말씀하신 대로 saga는 boot 아래에, `.html` 두 개는 ai-engine 아래에 두었습니다. `.html`은 `.gitignore`로 빼지 않고 그대로 추적합니다.
- `oracle-to-postgresql-rag-seed.jsonl`은 문서에서 참조하는 곳이 없습니다. `.jsonl` 업로드가 knowledge RAG 기능이라 knowledge 쪽에 두었으니, 다르면 알려 주세요.

## 참조 갱신
- 갱신한 곳은 `CLAUDE.md`, `.claude/docs`, `.claude/skills`, 그리고 ai-engine·knowledge·boot의 `conf`, `k8s`, SQL 주석입니다.
- 문서 안의 상대 링크와 `docs/09`, `docs/11` 같은 줄임 표기도 새 번호로 고쳤습니다. 그래서 `CLAUDE.md`의 `docs/09 8.6절`은 이제 `docs/05 8.6절`입니다.
- 사용자 메모리와 `.claude/settings.local.json`의 경로도 갱신했습니다.
- `docs/` 안의 상대 링크 281개를 검사했습니다. 남은 "깨짐" 후보는 원래 링크가 아닌 문자열(`위`, `step26`, 정규식 조각)뿐입니다.

## 주의할 점
1. **다른 Claude 세션이 같은 저장소에서 ai-engine 소스를 수정하고 있습니다.** `sm-workflow.yml`, `Constants.java`, `WorkFlowExecutor.java`, `TestServerTool.java` 등 8개 파일과 새 파일 `TestServerService.java`는 제 변경이 아니라서 커밋에서 뺐습니다. 제 치환이 닿은 파일에는 그쪽 수정이 섞이지 않았음을 확인했습니다.
2. 그 세션이 `CLAUDE.md`나 `.claude/docs/*`를 옛 번호(`docs/09` 등)로 다시 쓰면 참조가 되돌아갈 수 있습니다. 그쪽에 새 경로를 알려 주시는 게 안전합니다.
3. `09.dstone-ai-engine-workflow.md`와 `11.*-rag/rules.md`는 내용 대조 없이 위치만 옮겼습니다. 삭제는 하지 않았고, 중복인지 확인하는 일은 따로 진행할 수 있습니다.

---

## 질문

작업이 끝난거지 ?

---

## 답변

네, 요청하신 정리 작업은 끝났고 `6733f9b1`로 로컬에 커밋했습니다. 푸시는 하지 않았습니다.

남은 일이 두 가지 있고, 둘 다 선택 사항입니다.
- **푸시**: 원하시면 알려 주세요.
- **중복 문서 대조**: `dstone-ai-engine-workflow.md`와 knowledge의 `rag`·`rules` 문서를 본문과 비교해서, 중복이면 삭제를 제안하는 일입니다. 지금은 위치만 옮겼습니다.

다른 Claude 세션이 ai-engine 소스를 계속 고치고 있어서 작업 트리에 그쪽 변경이 남아 있습니다. 제 커밋에는 들어 있지 않습니다. 그 세션이 `CLAUDE.md`나 `.claude/docs`를 옛 번호(`docs/09` 등)로 다시 쓰면 참조가 되돌아갈 수 있으니, 그쪽에도 새 경로를 알려 주세요.

---

## 질문

푸시해줘.

---

## 답변

이미 푸시되어 있습니다. 제 커밋(`6733f9b1`)이 `origin/main`에 들어 있고, 추가로 푸시할 것은 없습니다.

다른 세션이나 자동 훅이 그 사이에 푸시한 것으로 보입니다. 이후 커밋은 `history:` 기록과 다른 세션의 ai-engine 작업(`c7baf6d6`)입니다.
