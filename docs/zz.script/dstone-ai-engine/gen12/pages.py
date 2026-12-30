# -*- coding: utf-8 -*-
"""개요·사람의 결정·사전 탭과 서버 코드 경로·진행 시나리오 탭."""
import re, html

# 구간별 (한 줄 요약, [설명 문단...])
SECTIONS = {
 1: ('요청서를 읽고, 이번 실행이 끝까지 쓸 프로젝트 소스(리비전)를 정한다.',
     ['입력은 요청서 한 장이다. 요청서의 `## 프로젝트ID`로 프로젝트를 찾고, 그 프로젝트의 소스를 형상관리에서 받아 빌드해 이 실행의 리비전으로 붙잡는다. 실행이 길어서 그사이 소스가 바뀌어도 분석한 코드와 검증하는 코드가 같아야 하기 때문이다.']),
 2: ('앞선 실행이 남긴 원본이 있으면 가져오고, 이어받은 요구 명세를 요청서에 맞춘다.',
     ['같은 요청을 앞서 돌린 적이 있으면 사람이 바로잡은 원본이 남아 있다. 이를 버리지 않고 SM 화면이 `carry-over/`에 넣어 둔 것을 가져온다. 명세를 이어받았으면 분석을 건너뛰고 요청서에서 달라진 곳만 맞춘다. 읽지 못하면 처음부터 분석한다. 영향도는 영향도 분석 구간이 보고 맞춘다.']),
 3: ('요청서를 요청 항목·화면·행동·질문으로 펼쳐 저장하고, 연결을 기계로 검사하고, 문서로 그려 리뷰한다. 리뷰가 불통과면 사람이 정한다.',
     ['요구 명세의 원본은 JSON이고 사람과 뒤의 Agent가 읽는 문서는 그 JSON에서 그린다. 그래서 명세는 늘 같은 Agent가 JSON으로 고친다. 저장 뒤에는 ID 연결을 기계로 보고, 규칙 행동이 거르는 컬럼은 개발 DB의 값 분포를 통계로 본다. 명세 승인은 따로 두지 않고 영향도 승인이 겸한다.']),
 4: ('영향도 원본을 쓰거나(없을 때) 바뀐 명세에 맞춰 고치고(있을 때), 검사한 원본에서 영향도 문서를 그린다. 승인하는 사람이 볼 참고 기능 코드도 모은다.',
     ['원본 `02.impact.json`에 구분·변경 대상·결정 질문을 항목으로 적고, `02.impact.md`는 그 원본에서 그린다. 새로 쓰기 전에 지난 원본을 지운다. 원본이 이미 있으면 새로 쓰지 않고, 쓸 때의 명세 사본과 지금 명세를 비교해 바뀐 줄만 Agent에 넘긴다.',
      '검사는 두 겹이다. 모양(`checkJson`)과 참조(`checkLinks`). 걸리면 같은 step의 `fix`가 그 칸만 고친다.']),
 5: ('영향도 원본의 계획(변경 대상, 구분)을 읽고 검사한 뒤, 계획대로 고치면 어떻게 되는지 관점마다 코드를 따라가 본다.',
     ['계획은 두 가지다. 기존 코드·데이터를 바꾸는 것은 `targets`, 새로 만들거나 잇는 것은 `classification`의 신규·재사용·연결이다. 사람이 정할 것은 원본의 `decisions`에 올리고, 계획에 빠진 행동은 같은 step의 `fix`가 더한다. 관점을 더할 때는 step이 아니라 Skill 하나와 시나리오 만들기 step의 부분 하나를 더한다.']),
 6: ('고칠 곳 때문에 같이 고쳐야 할 기존 프로그램을 기계로 모으고 후보마다 판정한다. 첫 번째 사람의 결정(영향도 승인)이 여기 있다.',
     ['변경 대상마다 영향도를 돌려 후보 묶음(C-ID)으로 모으고, 후보마다 세 번 판정해 가장 무거운 것 하나로 모은다. 판정은 수정 필요 / 사람이 정함 / 회귀만 / 무관이다. 수정 필요는 설계로, 회귀만은 동작 검증의 회귀 확인 대상으로 간다.',
      '영향도 승인은 요구 명세 승인을 겸한다. 승인한 뒤 답한 결정은 결정 목록에 반영하고 문서를 다시 그려 설계로 간다.']),
 7: ('확인할 순서를 나누고, 설계의 틀을 쓰고, 원본의 모양과 참조를 기계로 검사한다.',
     ['설계에는 코드를 쓰지 않는다. 여러 파일이 함께 지켜야 할 규칙, 파일마다 할 일 한두 줄, 주소와 DDL, 본뜰 자리만 적는다. 개발 Agent가 파일을 직접 읽고 쓰기 때문이다.',
      '원본이 이미 있으면 새로 쓰지 않고 바뀐 곳만 맞춘다.']),
 8: ('결정 목록을 맞추고 설계서를 그려 설계자가 승인한다. 두 번째 사람의 결정이다.',
     ['먼저 정할 규칙이 맨 위에 온다. 여기가 틀리면 여러 파일이 한꺼번에 틀리므로 모두 답해야 개발로 넘어간다. 이어지는 규칙 표는 AI가 어떤 값을 보고 판단하고 계산하는지 보이는 자리다.']),
 9: ('개발을 시작하기 전에 DDL과 초기 데이터가 개발 DB에 있는지 본다.',
     ['개발자가 로컬에서 화면을 확인하려면 테이블과 데이터가 먼저 있어야 한다. 엔진은 DDL을 실행하지 않고, 사람이 반영했는지만 확인한다. 나중에 반영하기로 하고 개발을 먼저 할 수도 있다.']),
 10: ('전체를 한 번에 개발하고, 기계로 확인하고, AI가 두 가지를 검토한다.',
      ['개발 → 컴파일·화면 빌드 → 형식 → SQL 이름 → 요구대로 됐는지 검토 → 요청에 없는 변화 찾기 순서다. 기계가 찾은 오류와 맞지 않는 곳은 종류마다 한 번만 AI가 고치고, 남으면 사람에게 그대로 보인다.',
       '아이템별 확인을 고르면 묶음 하나마다 이 구간을 돌고 아이템 확인에서 멈춘다.']),
 11: ('개발자가 자기 PC에서 확인 목록대로 눌러 보고 끝낸다. 세 번째 사람의 결정이다.',
      ['안 된 것은 표시해서 돌려보내고, 고쳐 오면 다시 볼 것만 본다. 설계가 틀렸으면 설계자에게 설계 수정을 요청한다.']),
}


def _box(title, body):
    return '<div class="box">\n  <h2>%s</h2>\n%s\n</div>\n' % (title, body)


def overview(c):
    WF, STEPS, GROUPS, chip, md, kind = c['WF'], c['STEPS'], c['GROUPS'], c['chip'], c['md'], c['kind']
    out = ['<!-- 한눈에 보기 -->\n<main class="tab on" id="t1">\n']
    out.append(_box('sm-workflow는 무엇을 하나',
        '<p>운영 요청서 한 장(<code>00.request.md</code>)을 받아 <b>요구 명세 → 영향도 → 설계 → 개발과 검토 → 개발자의 확인</b>까지 이어 가는 SM(운영 유지보수) 업무 Workflow다. 고비마다 사람이 결정하고, 나머지는 엔진·Agent·Tool이 한다. 기본 결정은 <b>영향도 승인, 설계 승인, 확인하고 완료</b> 셋이다. 명세 리뷰가 불통과일 때, 개발 DB에 DDL이 없을 때, 개발자가 설계 수정을 요청했을 때는 결정이 더해진다. 화면을 실제로 돌려 보는 일은 개발자가 자기 PC에서 한다.</p>\n'
        '  <p class="note">정의 파일: <code>dstone-ai-engine/conf/definitions/workflows/sm/sm-workflow.yml</code>(구간 상자는 <code>sm-workflow.layout.json</code>) · 엔진 전체: <a href="12.definition-api-operations.html">12 정의 파일·API·운영</a>. 이 페이지의 step 카드, 표, 버전은 정의 파일 %s 기준으로 생성한 것이다.</p>' % WF['version']))
    role = {'현업': '요청을 낸다', 'PM': '영향 범위를 확인한다', '설계자': '설계를 승인한다', '개발자': '개발 결과를 받는다'}
    rows = []
    for n, g in enumerate(GROUPS, 1):
        r, title = re.match(r'\[(.*?)\] (.*)', g['title']).groups()
        ap = ' '.join(chip(i) for i in g['steps'] if STEPS[i]['type'] == 'APPROVAL') or '<span class="muted">—</span>'
        rows.append('<tr><td><a href="#sec-%02d"><b>%02d</b> %s</a></td><td>%s</td><td>%s</td><td>%d</td><td>%s</td></tr>' % (n, n, title, r, md(SECTIONS[n][0]), len(g['steps']), ap))
    out.append(_box('구간 %d개와 맡은 역할' % len(GROUPS),
        '<p>구간은 디자이너의 구간 상자와 같고 앞의 역할이 그 구간을 맡는다(현업은 요청을 내고, PM은 영향 범위를 확인하고, 설계자는 설계를 승인하고, 개발자는 개발 결과를 받는다). step 이름 앞 번호는 <code>구간번호-구간 안 순서</code>다. step id(<code>stepNN</code>)는 한 번 정하면 바뀌지 않아 흐름 순서와 다르니 흐름 순서는 이름 앞 번호를 본다.</p>\n'
        '  <table class="grid"><tr><th>구간</th><th>역할</th><th>하는 일</th><th>step</th><th>사람의 결정</th></tr>%s</table>' % ''.join(rows)))
    old = c['BASE']
    flow = old[old.index('<pre class="mmd">flowchart TD'):]
    flow = flow[:flow.index('</pre>') + 6]
    out.append(_box('전체 흐름',
        '<p class="note">상자를 누르면 그 구간의 step 상세로 간다. 빨간 테두리의 둥근 상자에 사람이 결정하는 step이 있다. 점선은 앞으로 되돌아가거나 건너뛰는 길이다.</p>\n  ' + flow))
    out.append(_box('원본(JSON)과 사람이 읽는 문서',
        '<p>Agent가 만드는 산출물은 <b>원본(JSON)</b>에 쓰고, 사람이 읽는 <b>문서(Markdown)</b>는 그 원본에서 <code>renderTemplate</code>이 그린다. 문서는 사람도 Agent도 직접 고치지 않는다. 고칠 때는 원본을 고치고 다시 그린다. 같은 원본이면 같은 문서가 나오므로 기준 사본 비교도 그린 문서끼리 해도 된다.</p>\n'
        '  <table class="grid"><tr><th>산출물</th><th>원본</th><th>그린 문서</th><th>원본 검사</th></tr>'
        '<tr><td>요구 명세</td><td><code>01.customer_requirement.json</code></td><td><code>01.customer_requirement.md</code></td><td>ID 연결(<code>checkData</code>)</td></tr>'
        '<tr><td>영향도</td><td><code>02.impact.json</code></td><td><code>02.impact.md</code></td><td>모양·참조(<code>checkJson</code>, <code>checkLinks</code>), 변경 대상(<code>knowledgeCheckTargets</code>)</td></tr>'
        '<tr><td>설계·DDL</td><td><code>03-1.design.json</code></td><td><code>03-1.design.md</code>, <code>03-3.ddl(데이터베이스).md</code></td><td>모양·참조·크기·DDL 문장·초기 데이터의 필수 칸</td></tr>'
        '<tr><td>확인할 순서</td><td><code>03-2.taskitems.json</code></td><td><code>03-2.taskitems.md</code></td><td>참조(<code>checkLinks</code>)</td></tr>'
        '<tr><td>결정 항목</td><td><code>decisions.json</code></td><td>문서의 \'결정 필요 사항\' 절</td><td><code>syncDecisions</code></td></tr></table>\n'
        '  <p class="note">검사에 걸리면 같은 step의 <code>fix</code>가 가리킨 칸만 고치고 다시 검사한다(대부분 사람의 결정마다 1번). 그래도 남은 문제는 승인 화면에 보인다. 도우미의 [반영]도 원본의 항목을 고친 뒤 그리기 step만 다시 돌리고, 실패하면 원본을 되돌린다(<code>assist-originals</code>).</p>'))
    out.append(_box('시나리오 따라가 보기 (05 변경 계획 확인)',
        '<p>계획대로 고친 뒤 한 상황을 돌리면 어떻게 되는지, 관점마다 <code>sm-scenario-walk-agent</code>가 코드를 읽어 따라간다. 관점은 셋이다. <b>그대로 되나</b>는 계획에 없는 행동이 기존 코드로 정말 되는지, <b>옆의 건</b>은 규칙이 한 건을 막을 때 같이 묶여 처리되던 다른 건까지 멈추는지, <b>요청한 결과</b>는 완료 조건이 계획대로 나오는지 본다. 관점마다 조사하는 법과 판정은 Skill <code>sm/lenses/{관점 id}</code> 하나이고, 한 번 부를 때 하나만 붙는다.</p>\n'
        '  <p>흐름: ' + ' → '.join(chip(i) for i in ['step146', 'step157', 'step147', 'step140', 'step141', 'step142', 'step143', 'step144', 'step145']) + '</p>'))
    out.append(_box('설계는 틀만, 개발은 한 번에 (07~11 구간)',
        '<p>기본 길: ' + ' → '.join(chip(i) for i in ['step279', 'step12', 'step13', 'step265', 'step17', 'step18', 'step74', 'step127', 'step19']) + '</p>'
        '<table class="grid"><tr><th>누가</th><th>무엇을 확인하나</th></tr>'
        '<tr><td>기계</td><td>컴파일, 화면 빌드, 형식, 개발 DB에 없는 테이블·칸 이름</td></tr>'
        '<tr><td>AI 검토 두 번</td><td>' + chip('step74') + ' 완료 기준마다 코드를 따라가 본다. ' + chip('step127') + ' 요청하지 않았는데 달라진 동작을 찾는다. 둘 다 코드만 읽는다.</td></tr>'
        '<tr><td>개발자</td><td>' + chip('step19') + ' 자기 PC에서 실행해 확인 목록에 됨 / 안 됨을 표시한다.</td></tr></table>'
        '<p class="note">[안 된 것 고치기]를 고르면 ' + chip('step276') + '부터 다시 돌고, 돌아왔을 때는 이번 고침이 건드린 항목만 다시 볼 것으로 표시된다.</p>'))
    nk = {}
    for i in STEPS:
        nk[kind(i)] = nk.get(kind(i), 0) + 1
    legend = [('TOOL', 'TOOL', 'Java Tool을 부른다. LLM을 부르지 않는다(파일 읽기, 검사, 그리기, 컴파일, 서버 기동).'), ('ROUTE', 'TOOL·분기', 'Tool의 결과 값(true/false, same/changed, ok/problem…)으로 길을 나눈다. YAML에 조건식을 넣지 않는 규칙 때문에 판단은 범용 Tool이 한다.'),
              ('AGENT', 'AGENT', 'LLM이 Tool을 여러 번 불러 가며 원본·코드를 만든다.'), ('SUPERVISOR', 'SUPERVISOR', 'LLM이 <code>{pass, reason}</code>만 돌려준다. 불통과는 onFailure로 간다.'), ('APPROVAL', 'APPROVAL', '실행을 멈추고 사람이 고른 선택지(routes)로 간다.')]
    out.append(_box('노드 모양 읽는 법', ''.join('<div class="legend"><span class="badge k-%s">%s</span><span class="note">%s</span></div>' % (k, a, b) for k, a, b in legend)
        + '<p class="note">모두 %d개: TOOL %d(분기 %d 포함), AGENT %d, SUPERVISOR %d, APPROVAL %d. 검사 TOOL의 <code>fix</code>는 따로 step이 없고 그 step 안에서 돌며, 진행 기록에는 "step id.fix"로 남는다.</p>' % (
            len(STEPS), nk.get('TOOL', 0) + nk.get('ROUTE', 0), nk.get('ROUTE', 0), nk.get('AGENT', 0), nk.get('SUPERVISOR', 0), nk.get('APPROVAL', 0))))
    out.append('<div class="cols">\n' + _box('step 사이를 흐르는 값',
        '<ul><li><code>${input}</code> — 요청 폴더 경로. 모든 step이 이 아래에서 일한다.</li><li><code>${state.이름}</code> — 앞 step이 <code>save</code>로 남긴 값. 저장하지 않은 결과는 뒤에서 못 읽는다. 이름은 yml 끝 <code>state:</code>에 선언한다(%d개, <a href="#dic-state">사전</a>).</li>'
        '<li><code>${state.now}</code> — 실행 시각(yyyyMMdd-HHmm). <code>settings.startTime</code>이 첫 step 전에 넣는다. 작업 폴더 이름이 된다.</li><li><code>${arrival:}</code> — 이 step으로 오게 한 마지막 결정(승인 의견, 리뷰 판정). Agent에는 <code>instruction</code>으로 간다.</li><li><code>${decisions:}</code> — 이 실행의 결정 전체. Agent에는 <code>history</code>로 간다. <code>limit</code>의 scope도 이 값이라 "결정 하나마다 N번"으로 센다.</li></ul>' % len(WF['state']))
        + _box('꼭 기억할 원칙',
        '<ol><li>원본 소스는 건드리지 않는다. 결과는 <code>dev-resources/</code>에만 쌓고 지울 파일은 <code>_delete-files.txt</code>에 적는다.</li><li>산출물의 원본은 JSON이다. 문서는 원본에서 그리고 직접 고치지 않는다.</li><li>문서·원본은 TOOL이 읽어 Agent에 넘긴다. 파일이 없으면 TOOL이 실패해 거기서 멈추거나 정해 둔 길로 간다.</li>'
        '<li>앞 문서가 바뀌어도 뒤 문서는 새로 쓰지 않고 <b>바뀐 줄만</b> 맞춘다(기준 사본 + <code>diffFiles</code>).</li><li>기계로 잡을 수 있는 것은 사람에게 가기 전에 잡는다.</li><li>Agent 한 번에 시키는 일은 짧게 나눈다(행동 하나, 후보 하나, 줄 하나, 기준 하나).</li></ol>') + '</div>\n')
    out.append(_box('작업 폴더와 산출물', '<pre><code>' + html.escape("""${input}/                                  요청 폴더 (SM 화면이 만든다)
├── 00.request.md                          요청서. 사람이 쓰는 유일한 입력
├── carry-over/                            앞선 실행의 원본 (SmRunService.carryOver가 채움)
├── .work-copy/${now}/ , ${now}-dev/        바뀐 줄 비교용 사본
└── ${now}/                                작업 폴더 = 실행 한 번
    ├── 01.customer_requirement.json       요구 명세 원본
    ├── 01.customer_requirement.md         명세 문서(그림)
    ├── 02.impact.json                     영향도 원본
    ├── 02.impact.md                       영향도 문서(그림)
    ├── 02.impact.basis/                   원본을 쓸 때의 명세 사본
    ├── 02-1.reference-code.md             본뜰 기능의 원본 코드
    ├── 02-3.impact-candidates.md          영향 후보 묶음
    ├── 02-4.impact-judgement.md           후보 판정
    ├── 03-1.design.json                   설계 원본 ★ DDL도 여기에
    ├── 03-1.design.md                     설계서(그림)
    ├── 03-1.design.basis/                 설계를 쓸 때의 앞 문서 사본
    ├── 03-2.taskitems.json                확인할 순서 원본(문서로는 그리지 않음)
    ├── 03-3.ddl(데이터베이스).md           DDL 문서(있을 때만, 그림)
    ├── decisions.json                     결정 목록 (syncDecisions)
    ├── dev-resources/                     개발 결과. 원본 루트 기준 같은 경로
    │   └── _delete-files.txt              원본에서 지울 파일 목록
    └── compile-check/                     컴파일·빌드 출력""") + '</code></pre>'))
    hist = [('3.13.0', '요청하지 않은 동작 변화 확인(10 구간) 추가'), ('4.0.0 ~ 4.3.0', '시나리오 따라가 보기(05 구간). \'요청한 결과\' 관점 추가'), ('4.4.0', '결정 필요 사항을 항목(`decisions.json`)으로 관리'),
            ('4.12.0 ~ 4.18.0', '순서표 줄의 준비/확인, PASS 판정 다시 보기, 행동별·나머지 호출, `dbWrite`와 기록·재생, \'회귀만\' 후보의 구조화'), ('4.19.0 ~ 4.20.0', '구간을 역할별 16개로 재편, 동작 변화 확인을 뒤에서 돌림'),
            ('4.21.0', '승인의 [중지]가 실행을 실패가 아니라 종료(`STOP`, 상태 `CANCELLED`)로 끝냄'), ('4.22.0', '검증 결과 원본·문서(`05.verification.*`)'), ('4.23.0 ~ 4.26.0', '태스크아이템 → 설계·DDL → 영향도를 차례로 원본(JSON)과 그린 문서로 나눔'),
            ('4.27.0 ~ 4.29.0', '사람이 읽는 칸과 코드·DB 칸을 나눔, 순서표 원본화와 도우미 [반영], 시험 데이터를 이름으로 부름'), ('4.30.0 ~ 4.31.0', '크기 확인은 설계 원본을 본다. 기본안 없는 결정은 자동 확정하지 않음, DDL INSERT의 필수 칸 확인'),
            ('4.32.0', '설계 단계는 결정을 스스로 닫지 않음(`allowClose: false`), 기본안은 원장의 `default` 칸, 되감기에서 구간 안 승인 의견 제외'), ('4.33.0', '순서표 줄에 행동 여러 개, 글 속 줄 id를 번호로, `dbCheck` 필수, 행 수를 막지 않은 집계 거절'),
            ('5.0.0', '개발 아이템을 하나씩 개발하고 개발자가 로컬에서 확인하는 흐름으로 바꿈. 테스트 서버 확인은 개발완료 승인에서 고르는 선택 기능. 자동 수정과 보류·재개발 전용 step을 뺌(209개 → 178개)'),
            ('6.0.0', '설계는 틀만 쓰고 개발은 한 번에 한다. 화면 확인은 개발자의 PC에서 한다. 테스트 서버 확인 구간과 전체 점검 구간을 뺌(181개 → 111개). 규칙마다 무엇을 보고 정하는지 설계자가 확인하고, 개발자가 직접 고친 줄과 확인한 것을 설계 수정 뒤에도 지킴(115개)'),
            ('6.1.0', '차례나 묶음을 정하는 행동에 화면에 보이는 모습(`view`)을 그려 승인 화면에 보인다. 도우미는 정할 것을 수정 제안으로 낸다'),
            ('6.1.1', '뒤 단계로 넘긴 의견을 요구사항분석서에 적어 뒤 단계가 지시로 받는다. 승인 화면은 이런 의견을 단추 없이 접어 둔다'),
            ('6.2.0', '나중에 정한 것이 최종. 요청서가 그대로면 검토한 명세를 다시 맞추지 않고, 앞선 실행에서 사람이 정한 것을 새 실행에 넘긴다(118개)')]
    out.append(_box('버전 이력(요약)', '<p>큰 갈림만 적는다. 바뀐 이유와 측정은 <code>.claude/docs/ai-engine-sm-workflow-history.md</code>에 있다.</p><table class="grid"><tr><th>버전</th><th>바뀐 것</th></tr>%s</table>' % ''.join('<tr><td>%s</td><td>%s</td></tr>' % (a, md(b)) for a, b in hist)))
    out.append('</main>\n\n')
    return ''.join(out)


def decisions(c):
    STEPS, chip, md = c['STEPS'], c['chip'], c['md']
    ap = [i for i in STEPS if STEPS[i]['type'] == 'APPROVAL']
    order = lambda i: [int(x) for x in re.match(r'(\d+)-(\d+)', STEPS[i]['name']).groups()]
    ap.sort(key=order)
    blocks = ['<div class="box" id="appr-%s"><h3>%s · 담당 <code>%s</code></h3><table class="grid"><tr><th>선택지</th><th>가는 곳</th><th>뜻</th></tr>%s</table></div>' % (
        i, chip(i), STEPS[i]['approval']['approverRole'], c['approval_table'](STEPS[i])) for i in ap]
    loops = []
    for i in sorted(STEPS, key=order):
        s = STEPS[i]
        if s.get('limit'):
            loops.append('<tr><td>%s</td><td><code>limit</code></td><td>%s</td><td>다 쓰면 %s</td></tr>' % (chip(i), s['limit']['max'], chip(s['limit']['over'])))
        if s.get('fix'):
            f = s['fix']
            back = '고친 뒤 %s부터 다시' % chip(f['recheck']) if f.get('recheck') else '같은 step을 다시 검사'
            loops.append('<tr><td>%s</td><td><code>fix</code> %s</td><td>%s</td><td>%s. 다 쓰거나 실패하면 마지막 검사 결과로 원래 흐름</td></tr>' % (chip(i), f['agent'], f['max'], back))
    faq = [('step id가 왜 흐름 순서와 다른가?', 'id는 한 번 정하면 바꾸지 않는다. 진행 기록, 설정(`review-done-step` 등), 코드가 id로 step을 가리킨다. 새 step은 지금 최댓값+1을 쓴다. 흐름 순서는 이름 앞 번호를 본다.'),
           ('요구 명세 승인은 어디서 하나?', '따로 없고 영향도 승인이 겸한다. 질문에 답하지 않고 승인하면 기본안대로 가고, 다르게 정하려면 [요구사항 수정]을 고른다.'),
           ('결정 필요 사항에 답은 어떻게 쓰나?', '승인 의견에 적으면 `syncDecisions`가 결정 목록에 반영한다. 기본안이 없는 질문(고르는 질문)은 답해야 확정된다. 사람이 직접 고른 답이 있으면 같은 행동의 다른 항목은 기본안으로 확정하지 않는다.'),
           ('문서를 직접 고쳐도 되나?', '안 된다. 다음에 그릴 때 덮어쓴다. 승인 의견이나 도우미의 [반영]으로 원본을 고친다.'),
           ('AI가 화면을 돌려 보지는 않나?', '돌려 보지 않는다. 컴파일과 화면 빌드까지는 엔진이 하고, 화면은 개발자가 자기 PC에서 본다. AI 검토 둘은 코드만 읽으므로 화면이 어색한 것이나 실행해야 드러나는 오류는 못 잡는다. 엔진의 테스트 서버 Tool은 남아 있어 다른 Workflow에서 쓸 수 있다.'),
           ('AI는 오류를 몇 번 고치나?', '컴파일·형식·SQL 이름·검토의 맞지 않음마다 한 번이다(사람의 결정마다 다시 센다). 그래도 남으면 확인하고 완료 화면에 그대로 보이고 사람이 정한다.'),
           ('개발자가 직접 고친 코드는?', '확인하고 완료(또는 아이템 확인) 화면의 [로컬에서 고친 것 올리기]로 `dev-resources/`에 올린 뒤 [직접 고쳤음, 다시 확인]을 고른다. 개발은 하지 않고 확인만 다시 한다.'),
           ('설계를 고치면 개발한 것이 사라지나?', '사라지지 않는다. [설계 수정]과 [요구사항 수정]은 개발 폴더를 비우지 않고, 내용이 바뀐 아이템만 다시 연다. [설계 다시 작성]만 처음부터 다시 한다.'),
           ('새 관점이나 step을 더하려면?', '관점은 `skills/sm/lenses/{관점}` Skill 하나와 시나리오 만들기 step의 부분 하나를 더한다. step을 더할 때는 yml, `sm-workflow.layout.json`의 구간, `docs/zz.script/dstone-ai-engine/gen12/text_steps.py`의 설명을 더하고 이 문서를 다시 만든다. 로직은 YAML이 아니라 범용 Tool로 만든다.'),
           ('실행이 멈췄거나 중간부터 다시 하려면?', '승인 대기는 스레드를 놓고 DB에 상태만 남긴다. 일시정지·재개·되감기는 실행 관리 화면에서 한다. 되감기는 구간 안의 승인 의견을 빼지만 `decisions.json`은 되돌리지 않고, 구간 앞에서도 저장한 state 이름은 지우지 않는다. 자세한 것은 <a href="13.workflow-run-path.html">15</a>와 <a href="12.definition-api-operations.html">14</a>에 있다.')]
    return ('<!-- 사람의 결정·되풀이 -->\n<main class="tab" id="t5">\n'
        + _box('결정 필요 사항을 항목으로 관리한다',
            '<p>사람이 정할 질문의 원본은 작업 폴더의 <code>decisions.json</code>이다. <code>syncDecisions</code>가 영향도·설계 원본의 <code>decisions</code> 목록을 합치고, 승인 의견의 답을 반영하고, 문서의 \'결정 필요 사항\'·\'확정한 결정\' 절을 다시 쓴다. 같은 질문의 기준은 <b>대상 행동과 주제</b>라서 두 번 올라오지 않는다. 다음 실행이 이 파일을 이어받는다(<code>carry-over-documents</code>).</p>'
            '<p>부르는 자리: ' + ' · '.join(chip(i) for i in ['step133', 'step158', 'step160', 'step159', 'step161']) + '</p>')
        + '<div class="box"><h2>사람이 결정하는 곳 (APPROVAL %d개)</h2><p class="note">선택지 이름은 정의 파일의 routes 키 그대로이고 승인 화면의 버튼이 된다. 뜻은 정의의 <code>hints</code>다. SM 화면에서 시작한 실행은 그 역할의 담당자(와 관리자)만 결정할 수 있다. [중지]는 실패가 아니라 종료(<code>STOP</code>)다.</p></div>\n' % len(ap)
        + '\n'.join(blocks)
        + _box('"수정"과 "다시 작성"의 차이',
            '<table class="grid"><tr><th></th><th>[~ 수정]</th><th>[~ 재분석] / [~ 다시 작성]</th></tr><tr><td>누가</td><td><code>document-revise-agent</code>(범용 편집자)</td><td>그 문서를 처음 만든 Agent</td></tr><tr><td>하는 일</td><td>원본에서 의견에 적은 곳만 고치고 문서를 다시 그린다</td><td>옛 원본을 지우고 처음부터 조사해 새로 쓴다</td></tr><tr><td>지난 수정</td><td>남는다</td><td>사라질 수 있다</td></tr></table><p class="note">요구 명세는 예외다. [요구사항 수정]도 명세를 만든 Agent가 지난 명세를 받아 고친다.</p>')
        + _box('앞 문서를 고치면 뒤 문서는?',
            '<p>뒤 문서를 새로 쓰면 앞서 고친 것이 사라진다. 그래서 원본이 있으면 맞추고, 없을 때만 새로 쓴다. 쓰거나 맞춘 직후 기준이 된 앞 문서를 사본으로 남겨 두고(%s, %s), 다음에 사본과 지금 문서를 비교해(%s, %s) 바뀐 줄만 Agent에 넘긴다. 사본이 없으면 맞추지 않고 다음 승인 화면에 그렇다고 알린다.</p>' % (chip('step108'), chip('step113'), chip('step111'), chip('step115')))
        + _box('자동으로 되풀이하는 고리와 횟수 한도',
            '<p>기계가 고칠 수 있는 것은 사람에게 가기 전에 고치되, 무한히 돌지 않게 한도를 둔다. <code>limit</code>은 step을 실행하기 전에 세고 넘으면 실행하지 않고 <code>over</code>로 보낸다. <code>fix.max</code>는 고치기를 몇 번 부를지다. 둘 다 scope가 <code>${decisions:}</code>이라 <b>사람의 결정 하나마다</b> 다시 센다. 한 실행에서 step을 도는 총 횟수는 <code>settings.maxIterations: 300</code>이 막는다(개발과 검토 한 바퀴에 15번 안팎).</p><table class="grid"><tr><th>step</th><th>방식</th><th>한도</th><th>다시 하는 법 · 넘으면</th></tr>%s</table>' % ''.join(loops))
        + _box('실패하면 어디로 가나',
            '<p>"실패"는 Tool이 실패를 돌려주거나 Agent가 계약(필수 Tool, 출력 모양)을 어긴 경우다. routes로 갈리는 정상 결과와 한도로 건너뛴 것은 실패가 아니다. 외부 연결이 끊기는 시스템 오류는 <code>settings.onError: STOP</code>에 따라 실행을 바로 멈춘다. step마다 실패했을 때 가는 곳은 각 카드의 To에 있다. 앞 단계 산출물이 없으면 진행할 수 없는 step은 <code>FAIL</code>, 덤인 step(비교·고르기·그리기)은 원래 갈 곳으로 이어 가고 사유를 <code>saveError</code>에 남겨 승인 화면에 보인다. 검증하지 못한 것은 통과로 치지 않는다.</p>')
        + _box('자주 묻는 것', ''.join('<h3>%s</h3><p>%s</p>' % (q, md(a).replace('&lt;a href=', '<a href=').replace('&lt;/a&gt;', '</a>').replace('"&gt;', '">')) for q, a in faq))
        + '</main>\n\n')


def dictionary(c):
    WF, STEPS, AGENTS, TOOLS, chip, esc = c['WF'], c['STEPS'], c['AGENTS'], c['TOOLS'], c['chip'], c['esc']
    order = lambda i: [int(x) for x in re.match(r'(\d+)-(\d+)', STEPS[i]['name']).groups()]
    ids = sorted(STEPS, key=order)
    ag = {}
    for i in ids:
        s = STEPS[i]
        for a in (s.get('agent'), (s.get('fix') or {}).get('agent')):
            if a:
                ag.setdefault(a, []).append(i)
    rows, skills = [], set()
    for a, l in ag.items():
        path, fm = AGENTS[a]
        sk = fm.get('skills') or {}
        names = []
        if isinstance(sk, dict):
            for k in ('preload', 'allowed'):
                names += sk.get(k) or []
        skills.update(names)
        rows.append('<tr><td><code>%s</code></td><td><code>%s</code></td><td>%s</td><td>%s</td></tr>' % (a, path, ' '.join('<code>%s</code>' % esc(n) for n in names) or '—', ' '.join(chip(i) for i in l)))
    state = WF['state']
    names = [n if isinstance(n, str) else n.get('name') for n in (state if isinstance(state, list) else state.keys())]
    srows = []
    for n in sorted(names):
        saved = [i for i in ids if n in [STEPS[i].get(k) for k in ('save', 'saveError', 'saveEach')] or n in [(STEPS[i].get('fix') or {}).get(k) for k in ('save', 'saveError')]]
        pat = re.compile(r'state\.%s(?![A-Za-z0-9_])' % re.escape(n))
        used = [i for i in ids if pat.search(c['val']({k: STEPS[i].get(k) for k in ('with', 'fix', 'approval', 'forEach', 'maxToolCalls')}))]
        srows.append('<tr><td><code>%s</code></td><td>%s</td><td>%s</td></tr>' % (n, ' '.join(chip(i) for i in saved) or '<span class="muted">엔진</span>', ' '.join(chip(i) for i in used) or '<span class="muted">—</span>'))
    return ('<!-- 사전 -->\n<main class="tab" id="t6">\n'
        + _box('Agent %d개' % len(ag), '<p class="note">검사 step의 <code>fix</code>로 도는 것도 포함한다. Skill은 <code>dstone-ai-engine/conf/definitions/skills/</code> 아래에 있고, 프로젝트 Skill은 <code>skills/projects/{프로젝트ID}/</code>를 쓴다. Agent 정의 내용은 step 카드의 Agent id를 누르면 보인다.</p><table class="grid"><tr><th>Agent</th><th>정의 파일</th><th>Skill(preload·allowed)</th><th>쓰는 step</th></tr>%s</table>' % ''.join(rows))
        + _box('state %d개' % len(names), '<p class="note">yml 끝 <code>state:</code>에 선언한 이름과 저장하는 step, 읽는 step이다. Agent 정의 안에서만 읽는 값은 표에 나오지 않는다.</p><table class="grid" id="dic-state"><tr><th>이름</th><th>저장</th><th>읽음</th></tr>%s</table>' % ''.join(srows))
        + '</main>\n\n')


def server_tab(c):
    BASE, STEPS, TOOLS, chip, esc = c['BASE'], c['STEPS'], c['TOOLS'], c['chip'], c['esc']
    a = BASE.index('<main class="tab" id="t3">')
    b = BASE.index('<!-- 진행 시나리오 -->')
    t = BASE[a:b]
    desc = dict(re.findall(r'<tr><td><code>(\w+)</code></td><td><code>[\w.]+</code>.<code class="m">\w+\(\)</code></td><td class="note">(.*?)</td>', t))
    desc.update({'personEdits': '사람이 직접 고친 줄을 모으고, 그 뒤에 달라진 줄을 찾는다', 'touchedItems': '이번에 바뀐 파일을 함께 쓰는 완료 항목을 찾는다', 'nextItems': '목록에서 다음에 할 항목을 고르고, 확인한 뒤 바뀐 항목은 다시 연다', 'closeItems': '항목을 완료로 적고 지문을 남긴다', 'checkSqlNames': '바뀐 SQL의 테이블·칸 이름을 개발 DB 구조와 대조한다', 'deletePaths': '파일과 폴더를 한 번에 지운다', 'checkJson': '원본(JSON)의 모양을 검사한다', 'checkLinks': '원본 안팎의 ID 참조를 검사한다', 'labelIds': 'ID 목록에 이름을 붙이거나 글로 잇는다',
                 'stopTestServer': '이 실행의 테스트 서버를 내리고 시험 데이터를 되돌린다', 'numberItems': '차례대로 번호를 매기고 id 참조를 번호로 옮긴다', 'numberRefs': '글에 적힌 id를 번호로 바꾼다', 'addItems': '원본의 목록에 항목을 더한다', 'countBy': '값마다 개수를 센다',
                 'dbFindConnections': '볼 수 있는 DB 연결 별칭을 찾는다', 'checkDdlInserts': 'INSERT의 필수 칸 누락을 개발 DB 구조로 검사한다', 'knowledgeCheckTargets': '변경 대상을 분석 결과에 비추어 검사한다', 'syncDecisions': '원본의 결정 목록과 결정 원장(decisions.json)을 맞추고 답을 반영한다', 'attachByKey': '목록의 항목마다 그 항목의 것만 다른 목록에서 골라 붙인다', 'recheckBySpec': '지난 PASS를 지난 확인 절차 다시 실행과 확인 명세로 엔진이 확인한다', 'checkRecheckSpecs': '이번에 적힌 확인 명세 SQL을 바로 돌려 맞지 않는 것을 기록에서 뺀다', 'fillFromDependents': '빈 칸을 그 줄을 앞 줄로 삼는 뒤 줄들의 값으로 채운다'})
    use = {}
    order = lambda i: [int(x) for x in re.match(r'(\d+)-(\d+)', STEPS[i]['name']).groups()]
    for i in sorted(STEPS, key=order):
        if STEPS[i].get('tool'):
            use.setdefault(STEPS[i]['tool'], []).append(i)
    missing = [n for n in use if n not in desc]
    assert not missing, missing
    rows = ''.join('<tr><td><code>%s</code></td><td><code>%s</code>.<code class="m">%s()</code></td><td class="note">%s</td><td>%s</td></tr>' % (n, TOOLS[n][0], TOOLS[n][1], desc[n], ' '.join(chip(i) for i in l)) for n, l in use.items())
    x = t.index('<div class="box">\n  <h2>Tool → 서버 클래스</h2>')
    y = t.index('<div class="box">\n  <h2>정의를 바꿀 때')
    tools = ('<div class="box">\n  <h2>Tool → 서버 클래스</h2>\n  <p class="note">모두 <code>dstone-ai-engine/src/main/java/</code> 아래에 있다. TOOL step %d개가 Tool %d종을 부른다. Agent → 정의 파일 표는 <a href="#dic-state">사전 탭</a>에 있다.</p>\n  <table class="grid"><tr><th>Tool</th><th>클래스.메소드</th><th>하는 일</th><th>쓰는 step</th></tr>%s</table>\n</div>\n' % (sum(len(v) for v in use.values()), len(use), rows))
    t = t[:x] + tools + t[y:]
    t = t.replace('01.customer_requirement.json, 02.impact.md, decisions.json과 그 기준 사본 폴더', '01.customer_requirement.json, 02.impact.json, decisions.json과 그 기준 사본 폴더')
    t = t.replace('(01.customer_requirement.json, 02.impact.md)와', '(01.customer_requirement.json, 02.impact.json, decisions.json)와')
    t = t.replace('<tr><td><code>assist-stages</code></td>', '<tr><td><code>assist-originals</code></td><td>도우미의 [반영]이 고치는 원본과 다시 그리는 step(영향도·설계·태스크아이템·시나리오). 그리기에 실패하면 원본을 되돌린다</td></tr>\n  <tr><td><code>assist-stages</code></td>')
    t = t.replace('<code>pause()</code>/<code>resume()</code>/<code>rewind()</code> — 실행 관리 화면의 일시정지·재개·되감기.', '<code>pause()</code>/<code>resume()</code>/<code>rewind()</code> — 실행 관리 화면의 일시정지·재개·되감기. 되감기는 구간 안의 승인 의견을 결정 기록에서 빼고, <code>decisions.json</code> 같은 파일은 되돌리지 않는다.')
    return t


def scenario_tab(c):
    BASE, STEPS, chip = c['BASE'], c['STEPS'], c['chip']
    a = BASE.index('<!-- 진행 시나리오 -->')
    b = BASE.index('<div id="pop"')
    t = BASE[a:b]
    rep = [
     ('요구 명세 JSON, 영향도분석서, <code>decisions.json</code>과 기준 사본 폴더', '요구 명세 원본, 영향도 원본, <code>decisions.json</code>과 기준 사본 폴더'),
     ('영향도분석서가 있으므로 기준 사본과 지금 명세를 비교한다. 같으면 맞추지 않고 지나간다. 참고 기능 코드를 한 번 모으고, <code>## 변경 대상</code> 표를 읽어 검사한다.', '영향도 원본이 있으므로 기준 사본과 지금 명세를 비교한다. 같으면 맞추지 않고 지나간다. 원본을 검사해 영향도 문서를 그리고 참고 기능 코드를 한 번 모은 뒤, 원본의 변경 대상을 읽어 검사한다.'),
     ('<code>DocumentTool.readMarkdownTable()</code>', '<code>DocumentTool.renderTemplate()</code>, <code>JsonCheckTool.checkJson()</code>'),
     ('설계서가 없으므로 아키텍트가 새로 쓴다. 입력은 요구 명세, 영향도분석서, 판정 문서, 참고 코드다. \'수정 필요\' 후보 C-02를 설계에 넣고 C-ID를 남긴다. 설계가 끝나면 기준 사본을 남기고 형식을 기계로 본다(C-02가 설계서에 있는지 포함).', '설계 원본이 없으므로 아키텍트가 새로 쓴다. 입력은 요구 명세, 영향도 문서, 판정 문서, 참고 코드다. \'수정 필요\' 후보 C-02를 설계에 넣고 C-ID를 남긴다. 설계가 끝나면 기준 사본을 남기고 DDL 문서를 그린 뒤 원본의 모양·크기·참조를 기계로 본다(C-02가 설계에 있는지 포함).'),
     ('<code>03-1.design.md</code>, <code>03-2.taskitems.md</code>', '<code>03-1.design.json</code>, <code>03-2.taskitems.json</code>, <code>03-2.taskitems.md</code>'),
     ('이 분석서를 새로 쓴다', '이 영향도 원본을 새로 쓴다'),
     ('이 problem → 같은 step의 <code>fix</code>가 형식을 고침', '의 참조 검사에 걸림 → 같은 step의 <code>fix</code>가 설계 원본을 고침'),
    ]
    for x, y in rep:
        t = t.replace(x, y)
    # step 칩·이름은 지금 정의의 것으로 바꾼다(없어진 것은 없다)
    t = re.sub(r'<a class="chip k-\w+" href="#(step\d+)"[^>]*>.*?</a>', lambda m: chip(m.group(1)), t, flags=re.S)
    # 구간마다 지나는 정상 흐름(지금 연결선 기준)
    paths = [
        'step01 step02 step120 step59 step80 step85 step95 step287 step288 step84',
        'step88 step289 step89 step125 step92 step93 step94 step04 step05',
        'step07 step111 step219 step220 step224 step225 step221 step78 step79 step222 step98 step104 step133 step223 step146 step157 step147 step140 step141 step142 step143 step145',
        'step99 step165 step100 step166 step101 step167 step168 step226 step158 step227 step102 step103 step09 step160 step229',
        'step10 step49 step11 step16 step279 step280 step12 step113 step201 step202 step230 step231 step50 step237 step206',
        'step207 step278 step159 step208 step13 step161 step210',
        'step60 step265 step70 step284 step17 step66 step285 step18 step53 step266 step277 step73 step74 step75 step127 step128 step281',
        'step19 step276 step70 step284 step17 step66 step285 step18 step53 step266 step277 step73 step74 step75 step127 step128 step281 step19',
    ]
    found = re.findall(r'<p class="path">.*?</p>', t, re.S)
    assert len(found) == len(paths), (len(found), len(paths))
    for old, ids in zip(found, paths):
        t = t.replace(old, '<p class="path">%s</p>' % ' → '.join(chip(i) for i in ids.split()), 1)
    def label(i):
        return re.sub(r'^(\d+-\d+)-', r'\1 ', STEPS[i]['name'])
    t = re.sub(r'\d\d-\d+ [^<\d→]*?(?:\([^<]*?\))?[^<→]*? (step\d+)', lambda m: label(m.group(1)) + ' ' + m.group(1), t)
    t = re.sub(r'(<td>후보가 \'수정 필요\'인데 설계서에 없음</td>.*?</td><td>)<a class="chip.*?</a>', lambda m: m.group(1) + chip('step206'), t, count=1, flags=re.S)
    return t
