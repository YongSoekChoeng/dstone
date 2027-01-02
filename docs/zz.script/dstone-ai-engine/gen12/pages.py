# -*- coding: utf-8 -*-
"""개요·사람의 결정·사전 탭과 서버 코드 경로·진행 시나리오 탭."""
import re, html

# 구간별 (한 줄 요약, [설명 문단...])
SECTIONS = {
 1: ('요청서를 읽고, 이번 실행이 끝까지 쓸 프로젝트 소스(리비전)를 정한다.',
     ['입력은 요청서 한 장이다. 요청서의 `## 프로젝트ID`로 프로젝트를 찾고, 그 프로젝트의 소스를 형상관리에서 받아 빌드해 이 실행의 리비전으로 붙잡는다. 실행이 길어서 그사이 소스가 바뀌어도 분석한 코드와 검증하는 코드가 같아야 하기 때문이다.']),
 2: ('앞선 실행이 남긴 원본이 있으면 가져오고, 이 요청이 다루는 지금 화면과 코드를 모은다. 여기서 셋으로 갈린다.',
     ['명세를 쓰기 전에 지금 코드를 모은다. AI는 시작 화면만 고르고, 화면에서 SQL까지 따라가 모으는 일은 Tool이 한다. 모은 문서 하나(`02.current-code.md`)를 명세, 점검, 설계가 함께 읽는다.',
      '처음이면 명세를 쓰러 간다. 요청서가 바뀌었으면 이어받은 명세에 달라진 것만 맞춘다. 요청서가 그대로고 점검까지 마친 명세면 AI를 부르지 않고 바로 요구 명세 승인에 선다.']),
 3: ('요청서와 지금 코드를 함께 읽고 요청 항목·화면·질문·행동으로 펼쳐 저장하고, 연결을 기계로 검사하고, 문서로 그린다.',
     ['요구 명세의 원본은 JSON이고 사람과 뒤의 Agent가 읽는 문서는 그 JSON에서 그린다. 그래서 명세는 늘 같은 Agent가 JSON으로 고친다. 저장 뒤에는 ID 연결을 기계로 보고, 규칙 행동이 거르는 컬럼은 개발 DB의 값 분포를 통계로 본다.']),
 4: ('명세를 업무 담당자의 눈으로 두 번 점검해 찾은 것을 AI가 먼저 반영하고, 사람이 무엇을 만들지 승인한다. 첫 번째 사람의 결정이다.',
     ['첫 점검은 요청한 대로인지, 둘째 점검은 지금 하던 일이 바뀐 뒤에도 되는지를 본다. 찾은 것은 사람에게 시키지 않고 AI가 권하는 답대로 명세에 넣은 뒤, 무엇을 왜 고쳤는지 승인 화면에 보인다. 뜻과 다른 것만 의견에 적으면 된다.',
      '점검은 명세마다 한 번이다. 사람이 고친 뒤에는 다시 점검하지 않는다.']),
 5: ('확인할 순서를 나누고 설계의 틀을 쓴다.',
     ['설계에는 코드를 쓰지 않는다. 파일마다 할 일 한두 줄, 규칙마다 무엇을 보고 정하는지, 주소와 DDL, 본뜰 자리, 바뀌는 기존 대상만 적는다. 개발 Agent가 파일을 직접 읽고 쓰기 때문이다.',
      '무엇이 함께 영향받는지는 여기서 쫓지 않는다. 설계가 끝난 뒤 기계가 모은다.']),
 6: ('설계 원본의 모양, DDL, 초기 데이터, 참조를 기계로 검사한다. 걸리면 그 칸만 고친다.',
     ['LLM은 고칠 것이 있을 때만 부른다. 검사는 사람의 결정마다 한 번씩 고쳐 보고, 그래도 남으면 설계 승인 화면에 보인다.']),
 7: ('이 설계대로 바꾸면 함께 고쳐야 할 기존 프로그램을 모아 판정하고, 요구 명세의 예시를 설계대로 해 본다. 찾은 것은 한 번에 설계에 넣는다.',
     ['바뀌는 대상(`targets`)마다 영향도를 돌려 후보 묶음(C-ID)으로 모으고, 후보마다 세 번 판정해 가장 무거운 것 하나로 모은다. 판정은 수정 필요 / 사람이 정함 / 회귀만 / 무관이다.',
      '설계 점검은 영향 판정과 함께 뒤에서 돈다. 둘이 찾은 것을 한 글로 모아 설계를 한 번만 고친다.',
      '사람이 [설계 수정]을 고르면 이 구간에서 요구 명세와 설계를 함께 고친 뒤, 기계 검사와 영향 판정을 다시 지나 승인으로 돌아온다. 처음부터 다시 분석하지 않는다.']),
 8: ('결정 목록을 맞추고 설계서를 그려 설계자가 승인한다. 두 번째 사람의 결정이다.',
     ['개발 전에 고를 것이 맨 위에 온다. 여기가 틀리면 여러 파일이 한꺼번에 틀리므로 모두 답해야 개발로 넘어간다. 이어지는 규칙 표는 AI가 어떤 값을 보고 판단하고 계산하는지 보이는 자리다.']),
 9: ('개발을 시작하기 전에 DDL과 초기 데이터가 개발 DB에 있는지 본다.',
     ['개발자가 로컬에서 화면을 확인하려면 테이블과 데이터가 먼저 있어야 한다. 엔진은 DDL을 실행하지 않고, 사람이 반영했는지만 확인한다. 나중에 반영하기로 하고 개발을 먼저 할 수도 있다.']),
 10: ('전체를 한 번에 개발하고, 기계로 확인하고, AI가 두 가지를 검토한다.',
      ['개발 → 컴파일·화면 빌드 → 형식 → SQL 이름 → 요구대로 됐는지 검토(함께 달라진 동작도 찾음) 순서다. 기계가 찾은 오류와 맞지 않는 곳은 종류마다 한 번만 AI가 고치고, 남으면 사람에게 그대로 보인다.',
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
        '<p>운영 요청서 한 장(<code>00.request.md</code>)을 받아 <b>요구 명세 → 설계와 영향 확인 → 개발과 검토 → 개발자의 확인</b>까지 이어 가는 SM(운영 유지보수) 업무 Workflow다. 고비마다 사람이 결정하고, 나머지는 엔진·Agent·Tool이 한다. 기본 결정은 <b>요구 명세 승인, 설계 승인, 확인하고 완료</b> 셋이다. 고칠 것을 찾는 일은 승인 앞에서 AI가 마치고, 사람은 그 결과를 보고 고른다. 개발 DB에 DDL이 없을 때, 개발자가 설계 수정을 요청했을 때는 결정이 더해진다. 화면을 실제로 돌려 보는 일은 개발자가 자기 PC에서 한다.</p>\n'
        '  <p class="note">정의 파일: <code>dstone-ai-engine/conf/definitions/workflows/sm/sm-workflow.yml</code>(구간 상자는 <code>sm-workflow.layout.json</code>) · 엔진 전체: <a href="12.definition-api-operations.html">12 정의 파일·API·운영</a>. 이 페이지의 step 카드, 표, 버전은 정의 파일 %s 기준으로 생성한 것이다.</p>' % WF['version']))
    role = {'현업': '요청을 낸다', 'PM': '설계와 영향 범위를 확인한다', '설계자': '설계를 승인한다', '개발자': '개발 결과를 받는다'}
    rows = []
    for n, g in enumerate(GROUPS, 1):
        r, title = re.match(r'\[(.*?)\] (.*)', g['title']).groups()
        ap = ' '.join(chip(i) for i in g['steps'] if STEPS[i]['type'] == 'APPROVAL') or '<span class="muted">—</span>'
        rows.append('<tr><td><a href="#sec-%02d"><b>%02d</b> %s</a></td><td>%s</td><td>%s</td><td>%d</td><td>%s</td></tr>' % (n, n, title, r, md(SECTIONS[n][0]), len(g['steps']), ap))
    out.append(_box('구간 %d개와 맡은 역할' % len(GROUPS),
        '<p>구간은 디자이너의 구간 상자와 같고 앞의 역할이 그 구간을 맡는다(현업은 요청을 내고, PM은 설계와 영향 범위를 확인하고, 설계자는 설계를 승인하고, 개발자는 개발 결과를 받는다). step 이름 앞 번호는 <code>구간번호-구간 안 순서</code>다. step id(<code>stepNN</code>)는 한 번 정하면 바뀌지 않아 흐름 순서와 다르니 흐름 순서는 이름 앞 번호를 본다.</p>\n'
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
        '<tr><td>설계·DDL</td><td><code>03-1.design.json</code></td><td><code>03-1.design.md</code>, <code>03-3.ddl(데이터베이스).md</code></td><td>모양·참조·크기·DDL 문장·초기 데이터의 필수 칸, 바뀌는 대상의 이름(<code>knowledgeCheckTargets</code>)</td></tr>'
        '<tr><td>확인할 순서</td><td><code>03-2.taskitems.json</code></td><td><code>03-2.taskitems.md</code></td><td>참조(<code>checkLinks</code>)</td></tr>'
        '<tr><td>결정 항목</td><td><code>decisions.json</code></td><td>문서의 \'결정 필요 사항\' 절</td><td><code>syncDecisions</code></td></tr></table>\n'
        '  <p class="note">검사에 걸리면 같은 step의 <code>fix</code>가 가리킨 칸만 고치고 다시 검사한다(대부분 사람의 결정마다 1번). 그래도 남은 문제는 승인 화면에 보인다. 도우미의 [반영]도 원본의 항목을 고친 뒤 그리기 step만 다시 돌리고, 실패하면 원본을 되돌린다(<code>assist-originals</code>).</p>'))
    out.append(_box('사람 앞에 놓기 전에 AI가 점검한다 (04, 07 구간)',
        '<p>점검은 모두 <code>sm-plan-check-agent</code>가 한다. 이 시스템을 날마다 쓰는 업무 담당자의 눈으로, 이대로 만들면 받아 보고 "이게 아닌데"라고 할 곳을 찾는다.</p>'
        '<table class="grid"><tr><th>점검</th><th>무엇을 보나</th><th>찾으면</th></tr>'
        '<tr><td>' + chip('step304') + '</td><td>요청서의 그림과 문장에 명세를 한 줄씩 대 본다. 지어낸 것, 까닭 없이 없앤 지금 기능을 찾는다</td><td rowspan="2">' + chip('step309') + '</td></tr>'
        '<tr><td>' + chip('step305') + '</td><td>지금 할 수 있는 일을 하나씩, 바뀐 뒤의 예시 자료로 끝까지 해 본다</td></tr>'
        '<tr><td>' + chip('step312') + '</td><td>요구 명세의 예시를 설계대로 화면부터 하나씩 해 본다</td><td>' + chip('step316') + '</td></tr></table>'
        '<p class="note">찾은 것은 권하는 답대로 한 번 반영하고, 무엇을 고쳤는지 승인 화면에 보인다. 만드는 방법으로 풀 것(<code>forDesign</code>)은 명세에 넣지 않고 ' + chip('step324') + '이 모아 설계에 넘긴다. 점검은 새로 쓴 문서마다 한 번이고, 설계는 사람이 고친 뒤에도 한 번 한다. 설계 점검은 설계가 고치는 파일의 지금 내용을 함께 본다. 승인 화면의 도우미도 같은 Agent로 점검을 다시 부를 수 있다.</p>'))
    out.append(_box('설계는 틀만, 개발은 한 번에 (05~11 구간)',
        '<p>기본 길: ' + ' → '.join(chip(i) for i in ['step279', 'step12', 'step13', 'step265', 'step17', 'step18', 'step74', 'step19']) + '</p>'
        '<table class="grid"><tr><th>누가</th><th>무엇을 확인하나</th></tr>'
        '<tr><td>기계</td><td>컴파일, 화면 빌드, 형식, 개발 DB에 없는 테이블·칸 이름</td></tr>'
        '<tr><td>AI 검토</td><td>' + chip('step74') + ' 완료 기준마다 코드를 따라가 보고, 이번 수정으로 함께 달라진 기존 동작을 찾는다. 코드만 읽는다.</td></tr>'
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
├── .work-copy/${now}-dev/                 바뀐 줄 비교용 사본
└── ${now}/                                작업 폴더 = 실행 한 번
    ├── 01.customer_requirement.json       요구 명세 원본
    ├── 01.customer_requirement.md         명세 문서(그림)
    ├── 01.customer_requirement.basis/     명세를 쓸 때의 요청서 사본
    ├── 01-1.spec-check.json               명세 점검 결과(있으면 다시 점검하지 않음)
    ├── 01-2.features.json                 이 요청이 다루는 시작 화면
    ├── 01-3.data-scope.json               규칙이 거르는 값의 범위
    ├── 02.current-code.md                 지금 코드(명세·점검·설계가 함께 읽음)
    ├── 02-1.reference-code.md             본뜰 기능의 원본 코드(새 화면이 있을 때)
    ├── 03-1.design.json                   설계 원본 ★ DDL도 여기에
    ├── 03-1.design.md                     설계서(그림)
    ├── 03-2.taskitems.json                확인할 순서 원본(문서로는 그리지 않음)
    ├── 03-3.ddl(데이터베이스).md           DDL 문서(있을 때만, 그림)
    ├── 03-4.impact-candidates.md          영향 후보 묶음
    ├── 03-5.impact-judgement.md           후보 판정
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
            ('6.2.0', '나중에 정한 것이 최종. 요청서가 그대로면 검토한 명세를 다시 맞추지 않고, 앞선 실행에서 사람이 정한 것을 새 실행에 넘긴다(118개)'),
            ('7.0.0', '지금 코드를 먼저 모으고 명세를 쓴다. 명세와 설계를 사람 앞에 놓기 전에 AI가 점검해 고친다. 영향도 문서와 분석을 없애고 설계한 대로 영향을 확인한다. 설계 승인부터는 [설계 수정] 하나가 명세까지 고친다. 요청에 없는 변화를 따로 찾던 단계는 코드 검토에 합쳤다(106개)'),
            ('7.1.0', '검토를 마친 명세를 이어받아도 설계 전에 설계자가 요구 명세 승인을 받는다(105개)'),
            ('7.2.0', '설계 점검이 설계가 고치는 파일의 지금 내용을 모두 본다. 사람이 고친 설계도 한 번 점검한다(107개)'),
            ('7.3.0', '개발자가 고쳐 달라고 했거나 직접 고친 뒤에는 AI 검토를 다시 하지 않는다. 기계 확인만 하고, 바뀐 파일을 쓰는 확인 항목을 다시 볼 것으로 표시한다(109개)'),
            ('7.4.0', '고친 뒤의 [점검 요청]은 코드 검토 Agent가 바뀐 코드를 따라가 본다. 개발자가 확인하는 동안 뒤에서 돈다(109개)'),
            ('7.5.0', '승인 안내가 이 단계에서 사람이 볼 것을 말한다. 설계 점검은 명세 원본을 읽고, 할 수 있는 사람을 정한 일을 서버에서도 막는지까지 본다(109개)'),
            ('7.6.0', '점검이 찾은 것을 정할 사람으로 나눈다. 만드는 방법으로 풀 것은 명세에 넣지 않고 설계 Agent가 이어받는다(%d개)' % len(STEPS))]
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
    faq = [('step id가 왜 흐름 순서와 다른가?', 'id는 한 번 정하면 바꾸지 않는다. 진행 기록, 설정(`assist-stages` 등), 코드가 id로 step을 가리킨다. 새 step은 지금 최댓값+1을 쓴다. 흐름 순서는 이름 앞 번호를 본다.'),
           ('요구 명세 승인은 어디서 하나?', '요구 명세 승인에서 한다. 명세는 이미 AI가 두 번 점검해 고친 것이다. 질문에 답하지 않고 승인하면 기본안대로 가고, 다르게 정하려면 [요구사항 수정]을 고른다.'),
           ('결정 필요 사항에 답은 어떻게 쓰나?', '승인 의견에 적으면 `syncDecisions`가 결정 목록에 반영한다. 기본안이 없는 질문(고르는 질문)은 답해야 확정된다. 사람이 직접 고른 답이 있으면 같은 행동의 다른 항목은 기본안으로 확정하지 않는다.'),
           ('문서를 직접 고쳐도 되나?', '안 된다. 다음에 그릴 때 덮어쓴다. 승인 의견이나 도우미의 [반영]으로 원본을 고친다.'),
           ('AI가 화면을 돌려 보지는 않나?', '돌려 보지 않는다. 컴파일과 화면 빌드까지는 엔진이 하고, 화면은 개발자가 자기 PC에서 본다. AI 검토 둘은 코드만 읽으므로 화면이 어색한 것이나 실행해야 드러나는 오류는 못 잡는다. 엔진의 테스트 서버 Tool은 남아 있어 다른 Workflow에서 쓸 수 있다.'),
           ('AI는 오류를 몇 번 고치나?', '컴파일·형식·SQL 이름·검토의 맞지 않음마다 한 번이다(사람의 결정마다 다시 센다). 그래도 남으면 확인하고 완료 화면에 그대로 보이고 사람이 정한다.'),
           ('개발자가 직접 고친 코드는?', '확인하고 완료(또는 아이템 확인) 화면의 [로컬에서 고친 것 올리기]로 `dev-resources/`에 올린 뒤 [직접 고쳤음, 다시 확인]을 고른다. 개발은 하지 않고 확인만 다시 한다.'),
           ('설계를 고치면 개발한 것이 사라지나?', '사라지지 않는다. [설계 수정]은 개발 폴더를 비우지 않고, 내용이 바뀐 아이템만 다시 연다. [설계 다시 작성]만 처음부터 다시 한다.'),
           ('설계 승인에서 요구가 틀린 것을 알았다면?', '[설계 수정]에 평소 말로 적으면 된다. 무엇을 만들지가 달라지는 의견이면 요구 명세를 먼저 고치고, 걸린 설계와 확인할 순서를 함께 고친다.'),
           ('step을 더하려면?', '먼저 있는 step이나 Agent로 되는지 본다. 더할 때는 yml, `sm-workflow.layout.json`의 구간, `docs/zz.script/dstone-ai-engine/gen12/text_steps.py`의 설명을 더하고 이 문서를 다시 만든다. 로직은 YAML이 아니라 범용 Tool로 만든다.'),
           ('실행이 멈췄거나 중간부터 다시 하려면?', '승인 대기는 스레드를 놓고 DB에 상태만 남긴다. 일시정지·재개·되감기는 실행 관리 화면에서 한다. 되감기는 구간 안의 승인 의견을 빼지만 `decisions.json`은 되돌리지 않고, 구간 앞에서도 저장한 state 이름은 지우지 않는다. 자세한 것은 <a href="13.workflow-run-path.html">15</a>와 <a href="12.definition-api-operations.html">14</a>에 있다.')]
    return ('<!-- 사람의 결정·되풀이 -->\n<main class="tab" id="t5">\n'
        + _box('결정 필요 사항을 항목으로 관리한다',
            '<p>사람이 정할 질문의 원본은 작업 폴더의 <code>decisions.json</code>이다. <code>syncDecisions</code>가 설계 원본의 <code>decisions</code> 목록을 합치고, 승인 의견의 답을 반영하고, 문서의 \'결정 필요 사항\'·\'확정한 결정\' 절을 다시 쓴다. 같은 질문의 기준은 <b>대상 행동과 주제</b>라서 두 번 올라오지 않는다. 다음 실행이 이 파일을 이어받는다(<code>carry-over-documents</code>).</p>'
            '<p>부르는 자리: ' + ' · '.join(chip(i) for i in ['step159', 'step161']) + '</p>')
        + '<div class="box"><h2>사람이 결정하는 곳 (APPROVAL %d개)</h2><p class="note">선택지 이름은 정의 파일의 routes 키 그대로이고 승인 화면의 버튼이 된다. 뜻은 정의의 <code>hints</code>다. SM 화면에서 시작한 실행은 그 역할의 담당자(와 관리자)만 결정할 수 있다. [중지]는 실패가 아니라 종료(<code>STOP</code>)다.</p></div>\n' % len(ap)
        + '\n'.join(blocks)
        + _box('"수정"과 "다시 작성"의 차이',
            '<table class="grid"><tr><th></th><th>[설계 수정]</th><th>[설계 다시 작성]</th></tr><tr><td>누가</td><td><code>document-revise-agent</code>(범용 편집자)</td><td>설계를 처음 만든 <code>sm-architect-agent</code></td></tr><tr><td>하는 일</td><td>원본에서 의견에 적은 곳만 고치고 문서를 다시 그린다</td><td>옛 원본을 지우고 처음부터 조사해 새로 쓴다</td></tr><tr><td>지난 수정</td><td>남는다</td><td>사라질 수 있다</td></tr></table><p class="note">요구 명세 승인의 [요구사항 수정]은 명세를 만든 Agent가 지난 명세를 받아 고친다.</p>')
        + _box('앞 문서를 고치면 뒤 문서는?',
            '<p>설계가 나온 뒤에는 앞 문서만 따로 고치는 길이 없다. [설계 수정] 하나가 요구 명세와 설계, 확인할 순서를 한 번에 맞춘다(' + chip('step25') + '). 그 뒤 기계 검사와 영향 판정을 다시 지나 같은 승인으로 돌아온다. 뒤 문서를 새로 쓰지 않으므로 앞서 고친 것과 개발한 코드가 남는다.</p>')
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
    desc.update({'personEdits': '사람이 직접 고친 줄을 모으고, 그 뒤에 달라진 줄을 찾는다', 'touchedItems': '이번에 바뀐 파일을 함께 쓰는 완료 항목을 찾는다', 'markTouched': '지난 확인 목록에서 이번에 바뀐 파일을 쓰는 항목의 줄을 표시한다', 'nextItems': '목록에서 다음에 할 항목을 고르고, 확인한 뒤 바뀐 항목은 다시 연다', 'closeItems': '항목을 완료로 적고 지문을 남긴다', 'checkSqlNames': '바뀐 SQL의 테이블·칸 이름을 개발 DB 구조와 대조한다', 'deletePaths': '파일과 폴더를 한 번에 지운다', 'checkJson': '원본(JSON)의 모양을 검사한다', 'checkLinks': '원본 안팎의 ID 참조를 검사한다', 'labelIds': 'ID 목록에 이름을 붙이거나 글로 잇는다',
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
    t = t.replace('01.customer_requirement.json, 02.impact.md, decisions.json과 그 기준 사본 폴더', '01.customer_requirement.json, 점검 기록, 시작 화면 목록, decisions.json')
    t = t.replace('(01.customer_requirement.json, 02.impact.md)와', '(01.customer_requirement.json, 점검 기록, decisions.json)와')
    t = t.replace('<tr><td><code>assist-stages</code></td>', '<tr><td><code>assist-originals</code></td><td>도우미의 [반영]이 고치는 원본과 다시 그리는 step(설계·확인할 순서). 그리기에 실패하면 원본을 되돌린다</td></tr>\n  <tr><td><code>assist-stages</code></td>')
    t = t.replace('<code>pause()</code>/<code>resume()</code>/<code>rewind()</code> — 실행 관리 화면의 일시정지·재개·되감기.', '<code>pause()</code>/<code>resume()</code>/<code>rewind()</code> — 실행 관리 화면의 일시정지·재개·되감기. 되감기는 구간 안의 승인 의견을 결정 기록에서 빼고, <code>decisions.json</code> 같은 파일은 되돌리지 않는다.')
    return t


def scenario_tab(c):
    chip = c['chip']
    path = lambda ids: '<p class="path">%s</p>' % ' → '.join(chip(i) for i in ids.split())
    st = lambda n, color, title, ids, text, code, files: (
        '<div class="stage" data-n="%d" style="--sc:%s">\n  <h3>%s</h3>\n  %s\n  <p>%s</p>\n  <div class="grid3">\n    <div class="pane"><h4>불리는 서버 코드</h4><ul>%s</ul></div>\n    <div class="pane"><h4>상태·파일</h4><ul>%s</ul></div>\n  </div>\n</div>\n'
        % (n, color, title, path(ids) if ids else '', text, ''.join('<li>%s</li>' % x for x in code), ''.join('<li>%s</li>' % x for x in files)))
    k = lambda x: '<code>%s</code>' % x
    out = ['<!-- 진행 시나리오 -->\n<main class="tab" id="t4">\n', _box('시나리오: 요청 하나가 끝까지 가는 길',
        '<p>현업이 SM 화면에 짧은 요청 하나를 올렸다. 전산 담당자가 [검토용 분석 시작]을 눌러 요구 명세를 미리 만들어 보고 확정하자, 설계자와 개발자를 정해 <b>본 실행</b>을 시작한다고 하자. 영향 후보는 2묶음(C-01, C-02)이고, 개발자가 눌러 보니 한 군데가 안 됐다고 가정한다.</p>'
        '<p class="note">값과 이름은 구조를 보이려고 둔 자리표시자다. 지나가는 step과 불리는 클래스는 정의 파일과 서버 코드 그대로다.</p>'
        '<table class="grid"><tr><th>단계</th><th>사람</th><th>결과</th></tr>'
        '<tr><td>검토용 분석: 지금 코드 → 요구 명세 → 점검</td><td>전산 담당자</td><td>AI가 점검해 고친 명세를 읽고, 다른 것만 의견에 적어 고친 뒤 현업에 확정 요청</td></tr>'
        '<tr><td>본 실행: 이어받기 → ✋ 요구 명세 승인 → 설계 → 검사·영향 판정·점검 → ✋ 설계 승인</td><td>설계자</td><td>명세에서 바꿀 것을 정하고 승인(설계진행). 설계가 나오면 개발 전에 고를 것에 답하고 승인(개발진행, 한 번에)</td></tr>'
        '<tr><td>개발 준비 → 개발과 검토</td><td>—</td><td>한 번에 개발하고 기계 확인과 AI 검토를 마침</td></tr>'
        '<tr><td>✋ 확인하고 완료</td><td>개발자</td><td>안 된 것 고치기 → 다시 볼 것만 확인 → 승인(완료)</td></tr></table>'), '<div class="timeline">\n']
    out.append(st(0, '#334155', '검토용 분석 — 지금 코드를 모으고 명세를 쓴다 (01~04 구간)',
        'step01 step02 step120 step59 step80 step85 step291 step290 step293 step294 step295 step296 step297 step298 step79 step299 step03 step88 step289 step89 step125 step302 step92 step93 step94 step04 step303 step304 step305 step306 step307 step308 step309 step88',
        'AI가 이 요청이 다루는 화면을 고르면 Tool이 화면에서 SQL까지 코드를 모은다. 명세는 요청서와 이 코드를 함께 보고 쓴다. 점검이 찾은 것은 명세에 바로 반영하고, 저장과 검사를 한 번 더 지나 승인에서 멈춘다. 검토용 분석에서는 승인하지 않고 문서만 고친다.',
        [k('SmRunService.startReview()') + ' → ' + k('start()'), k('ProjectRevisionTool.resolveProjectRevision()'), k('KnowledgeFeatureTool.knowledgeFeatureCode()'), k('AgentExecutor.call()') + ', ' + k('DataTool.checkData()')],
        [k('02.current-code.md') + ', ' + k('state.currentCode'), k('01.customer_requirement.json / .md'), k('01-1.spec-check.json')]))
    out.append(st(1, '#ea580c', '본 실행 시작 · 이어받기와 ✋ 요구 명세 승인 (01~04 구간)',
        'step01 step02 step120 step59 step80 step85 step95 step287 step288 step292 step295 step296 step297 step298 step79 step299 step300 step93 step94 step04 step303 step09',
        '담당자가 [설계 시작]을 누르면 서버가 검토용 분석의 명세, 점검 기록, 시작 화면 목록, 결정 목록을 ' + k('carry-over/') + '로 넘긴다. 요청서가 그대로이고 점검까지 마친 명세이므로 AI를 부르지 않고 바로 요구 명세 승인에 선다. 화면 방식이나 질문의 답처럼 무엇을 만들지는 설계자가 여기서 정하고 [승인(설계진행)]을 고른다.',
        [k('SmRunService.startMain()') + ' → ' + k('carryOver()'), k('WorkFlowExecutionService.submitAsync()') + ' → ' + k('WorkFlowExecutor.run()'), k('DocumentCheckTool.diffFiles()')],
        ['실행: QUEUED → RUNNING', k('state.spec') + ', ' + k('state.requirement') + ' = 이어받은 명세', '요청 상태: 설계(DESIGN)']))
    out.append(st(2, '#0d9488', '설계와 검사 (05, 06 구간)', 'step49 step16 step279 step280 step12 step201 step202 step50 step237 step206',
        '확인할 순서를 나누고 아키텍트가 설계 원본을 쓴다. 이어서 모양, DDL, 초기 데이터, 참조를 기계로 본다.',
        [k('AgentExecutor.call()'), k('JsonCheckTool.checkJson()') + ', ' + k('checkLinks()'), k('StaticCheckTool.checkDocuments()')],
        [k('03-1.design.json') + ', ' + k('03-2.taskitems.json'), '필요하면 ' + k('03-3.ddl(데이터베이스).md')]))
    out.append(st(3, '#0d9488', '영향 판정과 설계 점검 (07 구간)',
        'step207 step310 step222 step98 step104 step311 step320 step321 step312 step313 step99 step165 step100 step166 step101 step167 step168 step102 step314 step315 step316 step201',
        '바뀌는 대상마다 영향도를 돌려 후보 C-01, C-02를 모으고 세 번씩 판정한다. 그동안 뒤에서 요구 명세의 예시를 설계대로 해 본다. C-02가 수정 필요이므로 점검이 찾은 것과 함께 설계에 한 번 반영하고, 기계 검사만 다시 지난다.',
        [k('KnowledgeImpactTool.knowledgeCheckTargets()') + ', ' + k('knowledgeImpactAll()'), k('WorkFlowExecutor.runForEach()') + ', ' + k('launch()/join()'), k('DataTool.pickByKey()')],
        [k('03-4.impact-candidates.md') + ', ' + k('03-5.impact-judgement.md'), k('state.madeCheck') + ', ' + k('state.madeDigest')]))
    out.append(st(4, '#0d9488', '✋ 설계 승인 (08 구간)', 'step317 step278 step159 step208 step13 step161 step210',
        '설계자가 개발 전에 고를 것에 답하고 파일마다 할 일을 읽은 뒤 [승인(개발진행, 한 번에)]를 고른다.',
        [k('DecisionSectionTool.syncDecisions()') + ', ' + k('DocumentTool.renderTemplate()'), k('SmAccessPolicy.decided()') + ': 요청 상태를 개발(DEVELOP)로'], [k('03-1.design.md'), '결정: 설계 승인 = 승인(개발진행, 한 번에)']))
    out.append(st(5, '#2563eb', '개발과 검토 (09~10 구간)', 'step60 step265 step70 step284 step17 step66 step285 step18 step53 step266 step322 step323 step277 step73 step74 step75 step128 step281',
        '반영할 DDL이 없어 바로 개발로 간다. 개발 Agent가 파일을 읽고 쓰고, 컴파일과 화면 빌드, 형식, SQL 이름을 기계로 본 뒤 AI가 요구대로 됐는지와 함께 달라진 기존 동작이 있는지를 코드로 따라가 본다.',
        [k('WorkItemTool.nextItems()'), k('AgentExecutor') + ' + ' + k('FileAccessRule'), k('SqlNameCheckTool.checkSqlNames()') + ', ' + k('FileSetTool.overlayDiff()')], [k('dev-resources/'), k('state.changeReview') + ', ' + k('state.sideEffectNotices')]))
    out.append(st(6, '#2563eb', '✋ 확인하고 완료 — 개발자가 자기 PC에서 (11 구간)', 'step19 step276 step70 step284 step17 step66 step285 step18 step53 step266 step322 step323 step281 step19',
        '개발자가 [로컬에 반영]으로 받아 확인 목록을 따라 눌러 본다. 한 군데가 안 돼서 증상을 적고 [안 된 것 고치기]를 고른다. 고친 뒤에는 기계 확인만 하고 바로 돌아오며, 다시 볼 것이 맨 위에 보인다. 모두 확인하면 [승인(완료)]을 고르고 끝난다.',
        [k('WorkFlowDeliverableService'), k('WorkFlowExecutionService.decide()')], ['결정: 안 된 것 고치기 → 승인(완료)', '요청 상태: 개발(DEVELOP) → 완료']))
    rows = [('검토용 분석 없이 바로 본 실행', 'step85', '지금 코드를 모으고 명세를 처음부터 쓴 뒤 ' + chip('step09') + '에서 멈춘다'),
            ('현업이 요청서를 고친 뒤 본 실행', 'step288', chip('step84') + '이 달라진 것만 명세에 맞추고 점검을 다시 한다'),
            ('요구 명세가 뜻과 다름', 'step09', '[요구사항 수정] → ' + chip('step27') + ' → 같은 승인'),
            ('설계를 보다가 요구가 틀린 것을 앎', 'step13', '[설계 수정] → ' + chip('step25') + '이 명세와 설계를 함께 고침 → 같은 승인'),
            ('새 칸을 만들어야 함(DDL)', 'step60', '개발자가 개발 DB에 반영한 뒤 [DDL 반영함]'),
            ('컴파일 오류를 AI가 한 번 고쳐도 남음', 'step66', '더 고치지 않고 ' + chip('step19') + '에 그대로 보인다'),
            ('개발자가 로컬에서 직접 고침', 'step19', '[직접 고쳤음, 다시 확인] → 확인만 다시 한다'),
            ('설계가 틀린 것을 개발하다 발견함', 'step19', '[설계 수정 요청] → ' + chip('step271') + '에서 설계자가 정한다')]
    out.append('</div>\n' + _box('이 시나리오에서 갈림길이 다르게 났다면', '<table class="grid"><tr><th>상황</th><th>갈림길</th><th>어디로</th></tr>%s</table>' % ''.join('<tr><td>%s</td><td>%s</td><td>%s</td></tr>' % (a, chip(b), d) for a, b, d in rows)) + '</main>\n\n')
    return ''.join(out)
