# localcommandcaveatTh

> 생성일시: 2026-12-12 16:13

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/clear</command-name>
            <command-message>clear</command-message>
            <command-args></command-args>

---

## 질문

<pasted_content id="c94d">
이번에 진행하는 자가 학습 기능에 대해서 아래의 파일을 보고 파악하고 있어. 아래의 질문내용을 확인해줘.
답변을 하되 최대한 쉽고 자세하게 설명해줘.
<파일>
/app/dstone/docs/05.dstone-ai-engine/dstone-ai-engine-improve.md
<질문내용>
관리자>엔진개선>평가과제 화면에서
결과 폴더 패턴/삭제 목록 패턴 이란?
</pasted_content id="c94d">

---

## 답변

## 한 줄로 말하면

**"AI가 고친 결과물이 어디에 있는지"를 평가기에게 알려 주는 주소**입니다.

- **결과 폴더 패턴**: 새로 만들거나 고친 파일이 있는 곳
- **삭제 목록 패턴**: 지워야 할 파일 이름을 적어 둔 곳

## 왜 필요한가

AI는 원본 소스를 직접 고치지 않습니다. 고친 파일만 별도 폴더에 따로 둡니다.

채점할 때는 **원본(기준 리비전) 위에 그 파일들을 덮어쓰고**, 지울 파일은 뺀 다음 테스트 서버를 띄웁니다. 그래서 평가기가 두 가지를 알아야 합니다.

```
원본 소스  +  결과 폴더의 파일(덮어쓰기)  -  삭제 목록의 파일  =  채점 대상
```

결과 폴더 위치는 Workflow마다 다를 수 있어서, 코드에 박아 두지 않고 화면에서 설정합니다.

## 실제 폴더 모양 (`sm-workflow` 기준)

평가 한 회차를 돌리면 이렇게 생깁니다.

```
요청 폴더/                        ← 패턴은 여기서부터 따집니다
├── 00.request.md                 ← 요청문
└── 20261212-160000/              ← Workflow가 실행 때 만드는 폴더 (이름이 매번 다름)
    └── dev-resources/            ← ★ 결과 폴더
        ├── src/main/java/.../Customer.java    ← 고친 파일 (원본과 같은 경로)
        └── _delete-files.txt                  ← ★ 삭제 목록
```

그래서 값은 이렇게 넣습니다.

| 항목 | 넣는 값 |
|---|---|
| 결과 폴더 패턴 | `*/dev-resources` |
| 삭제 목록 패턴 | `*/dev-resources/_delete-files.txt` |

`*`는 **"이름이 뭐든 상관없는 폴더 한 단계"** 라는 뜻입니다. 날짜·시간 폴더 이름이 매번 달라지기 때문에 씁니다.

## 삭제 목록 파일의 내용

원본 소스 기준 경로를 한 줄에 하나씩 적습니다. `#`으로 시작하는 줄은 주석입니다.

```
# 더 이상 안 쓰는 화면
src/main/webapp/old/list.jsp
src/main/java/com/app/OldService.java
```

"파일이 없다"는 것은 덮어쓰기로 표현할 수 없어서 목록이 따로 필요합니다. `sm-workflow`의 개발 Agent가 지울 파일이 생기면 여기에 적습니다.

## 알아 둘 점

- **결과 폴더 패턴은 필수**이고, 삭제 목록 패턴은 비워도 됩니다. 비우면 삭제 없이 채점합니다.
- 패턴에 맞는 것이 여러 개면 **수정 시각이 가장 최근인 것 하나**만 씁니다.
- ⚠️ **패턴을 잘못 적어도 오류가 나지 않는 것으로 보입니다.** 코드상 결과 폴더를 못 찾으면 **원본 그대로** 채점합니다. 그러면 AI가 제대로 개발했어도 인수 항목이 전부 실패합니다. 인수 통과율이 유난히 0에 가깝다면 이 패턴부터 확인하세요.

마지막 항목이 걸린다면, 결과 폴더를 못 찾았을 때 회차 메시지에 경고를 붙이도록 고칠 수 있습니다. 고칠 곳은 `BenchRunner.java`의 회차 실행 부분(`latestMatch`를 부르는 418줄 근처)입니다.
