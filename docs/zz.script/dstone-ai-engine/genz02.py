# -*- coding: utf-8 -*-
"""Z02.dstone-ai-engine-finding-remediation-workflow.html 을 정의 파일에서 만든다.

    python3 genz02.py     # 문서와 assets/remediation-agent-defs.js 를 덮어쓴다

자료: finding-remediation-workflow.yml, agents/remediation/*.md, Java 소스(Tool 클래스), genz02_text.py(손으로 쓴 글).
틀(CSS·팝업·스크립트)은 Z01 문서에서 가져온다. step을 더하거나 바꾸면 genz02_text.py 를 고치고 다시 돌린다.
설명이 없는 step이 있으면 실패한다.
"""
import os, re, sys, json, html, glob
import yaml
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import genz02_text as X
import genz02_detail as DET

ROOT = '/app/dstone/dstone-ai-engine'
DOCS = '/app/dstone/docs/05.dstone-ai-engine'
OUT = DOCS + '/Z02.dstone-ai-engine-finding-remediation-workflow.html'
DEFS_OUT = DOCS + '/assets/remediation-agent-defs.js'
BASE = open(DOCS + '/Z01.dstone-ai-engine-sm-workflow.html', encoding='utf-8').read()
# Z01 틀의 문서 목록이 옛 이름이거나 Z01·Z02 항목이 빠져 있을 수 있어, 목록을 이 문서가 기대하는 모양으로 맞춘다
BASE = re.sub(r'<li><a href="12\.dstone-ai-engine-sm-workflow\.html">[^<]*</a></li>\s*', '', BASE)
if 'href="Z02.dstone-ai-engine-finding-remediation-workflow.html"' not in BASE:
    BASE = BASE.replace('<li><a href="14.class-method-reference.html">14 클래스·메소드 사전</a></li>',
                        '<li><a href="14.class-method-reference.html">14 클래스·메소드 사전</a></li>\n'
                        '<li><a href="Z01.dstone-ai-engine-sm-workflow.html">Z01 sm-workflow 개발자 가이드</a></li>\n'
                        '<li><a href="Z02.dstone-ai-engine-finding-remediation-workflow.html">Z02 finding-remediation-workflow 개발자 가이드</a></li>')
WF = yaml.safe_load(open(ROOT + '/conf/definitions/workflows/remediation/finding-remediation-workflow.yml', encoding='utf-8'))
STEPS = {s['id']: s for s in WF['steps']}
esc = lambda s: html.escape(str(s), quote=True)
R = 'net.dstone.ai.runtime.'


def step_label(i):
    return '「%s」' % re.sub(r'^\d+(?:-\d+)?-', '', STEPS[i]['name'])


def md(s):
    # {stepNN}과 옛 글의 'NN번'은 번호 대신 step 이름으로 바꾼다(번호만으로는 뜻을 알 수 없다)
    s = re.sub(r'\{(step\d+)\}', lambda m: step_label(m.group(1)), s)
    s = re.sub(r'(?<![\d.])(\d{2})번', lambda m: step_label('step' + m.group(1)) if ('step' + m.group(1)) in STEPS else m.group(0), s)
    return re.sub(r'`([^`]*)`', lambda m: '<code>%s</code>' % m.group(1), s.replace('<', '&lt;').replace('>', '&gt;'))


def route_only(x):
    """To 칸과 겹치는 줄('`ok` → …로 간다.')인지"""
    plain = re.sub(r'[`「」]|\{step\d+\}', '', x)
    return len(plain) <= 60 and '→' in x and re.search(r'간다|FAIL|STOP|끝난다|END|진행한다|돌아간다', x) is not None


def detail(i, what):
    d = DET.D[i]
    # 한 줄 설명(what)을 '하는 일'의 첫 문장으로 합치고, To와 겹치는 갈림길 줄은 뺀다. 조건·결과를 설명하는 줄은 하는 일 끝에 잇는다
    steps = list(d.get('do') or []) + [x for x in (d.get('stop') or []) if not route_only(x)]
    o = ['<div class="det">']
    o.append('<div class="dsec"><b>하는 일</b><p class="dlead">%s</p>%s</div>' % (md(what), '<ol>%s</ol>' % ''.join('<li>%s</li>' % md(x) for x in steps) if steps else ''))
    for key, title in (('inp', '받는 것'), ('out', '남기는 것')):
        if d.get(key):
            o.append('<div class="dsec"><b>%s</b><ul>%s</ul></div>' % (title, ''.join('<li>%s</li>' % md(x) for x in d[key])))
    if d.get('ex'):
        o.append('<div class="dex"><b>예</b> %s</div>' % md(d['ex']))
    if d.get('tip'):
        o.append('<div class="dtip"><b>알아 둘 점</b> %s</div>' % md(d['tip']))
    o.append('</div>')
    return ''.join(o)


# ---------------------------------------------------------------- Tool, Agent 자료
TOOLS = {}
for f in glob.glob(ROOT + '/src/main/java/net/dstone/ai/tools/**/*.java', recursive=True):
    src = open(f, encoding='utf-8').read()
    cls = f[len(ROOT + '/src/main/java/'):-5].replace('/', '.')
    for m in re.finditer(r'^\t@Tool\b(.*?)^\s*public\s+[^=(]*?\s(\w+)\s*\(', src, re.S | re.M):
        nm = re.search(r'\bname\s*=\s*"(\w+)"', m.group(1))
        TOOLS[nm.group(1) if nm else m.group(2)] = (cls, m.group(2))

AGENTS = {}
for f in sorted(glob.glob(ROOT + '/conf/definitions/agents/remediation/*.md')):
    txt = open(f, encoding='utf-8').read()
    fm = yaml.safe_load(txt.split('---')[1])
    AGENTS[os.path.basename(f)[:-3]] = (os.path.relpath(f, ROOT), fm, txt)

# ---------------------------------------------------------------- 구간
GROUPS = [dict(title=t, steps=ids, color=c, ssum=s, intro=i) for t, ids, c, s, i in X.SECTIONS]
placed = [i for g in GROUPS for i in g['steps']]
if sorted(placed) != sorted(STEPS) or len(placed) != len(set(placed)):
    sys.exit('구간에 빠졌거나 겹친 step: %s / %s' % (sorted(set(STEPS) - set(placed)), sorted(set(placed) - set(STEPS))))
for i in STEPS:
    if i not in X.T:
        sys.exit('설명이 없는 step: %s %s' % (i, STEPS[i]['name']))
    if i not in DET.D:
        sys.exit('자세한 설명이 없는 step: %s %s' % (i, STEPS[i]['name']))
SEC_OF = {i: n + 1 for n, g in enumerate(GROUPS) for i in g['steps']}
SIDE = {'step75', 'step66'}


def kind(i):
    s = STEPS[i]
    return 'ROUTE' if s['type'] == 'TOOL' and s.get('routes') else s['type']


def short(i):
    return re.sub(r'^(\d+(?:-\d+)?)-', r'\1 ', STEPS[i]['name'])


def chip(i):
    if i == 'END':
        return '<span class="chip end">END</span>'
    if i in ('FAIL', 'STOP'):
        return '<span class="chip fail">%s</span>' % i
    return '<a class="chip k-%s" href="#%s" title="%s">%s <small>%s</small></a>' % (kind(i), i, esc(STEPS[i]['name']), esc(short(i)), i)


def edges(i):
    s = STEPS[i]
    out = []
    if s.get('next'):
        out.append(('', '다음', s['next']))
    for k, v in (s.get('routes') or {}).items():
        out.append((' r', str(k).lower() if isinstance(k, bool) else str(k), v))
    if s.get('onFailure'):
        out.append((' f', '실패', s['onFailure']))
    if (s.get('fix') or {}).get('recheck'):
        out.append((' l', '고친 뒤', s['fix']['recheck']))
    return out


FROM = {}
for i in STEPS:
    for cls, lbl, to in edges(i):
        if to in STEPS and lbl != '고친 뒤' and (i, lbl) not in FROM.setdefault(to, []):
            FROM[to].append((i, lbl))


def val(v):
    return v if isinstance(v, str) else json.dumps(v, ensure_ascii=False)


def clip(s, n=400):
    return s if len(s) <= n else s[:n] + '…'


def meta(s):
    p = []
    if s.get('forEach'):
        p.append('목록 반복 <code>forEach %s</code>' % esc(s['forEach']) + (' · 차례로' if s.get('sequential') else ''))
    for k in ('save', 'saveError', 'saveEach'):
        if s.get(k):
            p.append('%s <code>%s</code>' % (k, esc(s[k])))
    if s.get('clear'):
        p.append('비우는 state <code>%s</code>' % esc(', '.join(s['clear'])))
    if s.get('fix'):
        f = s['fix']
        t = '고치기 <code>fix</code> <code>%s</code>(<code>%s</code>) 최대 %s번' % (esc(f.get('name', '')), f['agent'], f['max'])
        if f.get('recheck'):
            t += ' · 고친 뒤 ' + chip(f['recheck'])
        if f.get('saveError'):
            t += ' · 실패 사유 <code>%s</code>' % f['saveError']
        p.append(t)
    if s.get('routes') and s['type'] != 'APPROVAL':
        p.append('분기값 ' + ' '.join('<code>%s</code>' % esc(k) for k in s['routes']))
    return '<div class="meta">%s</div>' % ' · '.join(p) if p else ''


def row(who, code, m='', note=''):
    return '<tr><td class="who">%s</td><td><code>%s</code>%s</td><td class="note">%s</td></tr>' % (who, code, ' <code class="m">%s</code>' % m if m else '', note)


def server(i):
    s = STEPS[i]
    rows = []
    if s.get('forEach'):
        rows.append(row('엔진', R + 'workflow.WorkFlowExecutor', 'runForEach()', '목록 항목마다 step을 한 번씩 실행하고 결과를 모음' + (' (sequential이면 차례로)' if s.get('sequential') else '')))
    t = s['type']
    if t == 'TOOL':
        cls, m = TOOLS[s['tool']]
        rows += [row('엔진', R + 'step.ToolStepExecutor', 'run()', '인자를 JSON으로 바꿔 Tool을 부르고 success·route로 결과를 판정' + (' (routes → succeeded())' if s.get('routes') else '')),
                 row('엔진', R + 'tool.ToolExecutor', 'call()', 'common.config.ConfigTool.findByName()으로 Tool을 찾아 직접 호출'),
                 row('Tool', cls, m + '()', X.TOOL_NOTE.get(s['tool'], ''))]
    elif t == 'AGENT':
        rows += [row('엔진', R + 'step.AgentStepExecutor', 'run()', 'common.registry.AgentRegistry.resolve()로 정의를 찾음'),
                 row('엔진', R + 'agent.AgentExecutor', 'call() → buildSpec() → ask()', 'Skill preload, Tool 예산, 출력 계약 검사, LLM 호출'),
                 row('정의', AGENTS[s['agent']][0], '', '프롬프트와 쓸 Tool·Skill')]
    else:
        rows += [row('엔진', R + 'step.ApprovalStepExecutor', 'run()', 'WorkFlowContext.approval()에 결정이 있으면 그 route로, 없으면 대기'),
                 row('엔진', R + 'workflow.WorkFlowExecutor', 'waitingApproval()', 'WAITING_APPROVAL로 저장하고 실행 스레드를 놓음'),
                 row('엔진', 'net.dstone.ai.api.service.WorkFlowExecutionService', 'decide()', '사람이 고른 결정을 받아 멈췄던 APPROVAL부터 이어 감')]
        return ''.join(rows)
    if s.get('fix'):
        rows.append(row('엔진', R + 'workflow.WorkFlowExecutor', 'fixIfNeeded()', '검사에 걸리면 "%s.fix" AGENT로 고치고 다시 검사' % i))
    rows.append(row('엔진', R + 'workflow.execution.WorkFlowContext', 'saveOutput()', 'save·saveError로 state에 저장'))
    return ''.join(rows)


def approval_table(s):
    a = s.get('approval') or {}
    hints = a.get('hints') or {}
    return ''.join('<tr><td><code>%s</code></td><td>%s</td><td>%s</td></tr>' % (esc(k), chip(v), esc(hints.get(k, ''))) for k, v in s['routes'].items())


def card(i):
    s = STEPS[i]
    what, more, why = X.T[i]
    tgt = s.get('tool') or s.get('agent') or ''
    k = kind(i)
    q = esc(('%s %s %s %s %s' % (i, s['name'], tgt, re.sub(r'<[^>]+>', '', md(what)), re.sub(r'<[^>]+>', '', detail(i, what)))).lower())
    o = ['<div class="card k-%s" id="%s" data-q="%s">' % (k, i, q),
         '<div class="ch"><span class="badge k-%s">%s</span><span class="sid">%s</span><span class="sname">%s</span><span class="tgt">%s</span></div>' % (k, 'TOOL·분기' if k == 'ROUTE' else k, i, esc(s['name']), tgt),
         ]
    # 더 읽을 것(more)·왜(why)는 자세한 설명(detail)에 모두 풀어 썼으므로 카드에는 싣지 않는다
    o.append(detail(i, what))
    if meta(s):
        o.append(meta(s))
    if FROM.get(i):
        o.append('<div class="go in"><b class="dir">From</b><ul>%s</ul></div>' % ''.join('<li>%s<span class="via">%s</span></li>' % (chip(a), esc(l)) for a, l in FROM[i]))
    a = s.get('approval')
    if a:
        o.append('<details class="args" open><summary>고를 수 있는 선택지 (%d) · 담당 <code>%s</code></summary><table>%s</table></details>' % (len(s['routes']), a['approverRole'], approval_table(s)))
        notes = a.get('notes') or {}
        if notes:
            o.append('<details class="args"><summary>승인 화면 안내 (%d) · 값이 있을 때만 보인다</summary><table>%s</table></details>' % (len(notes), ''.join('<tr><td>%s</td></tr>' % esc(n) for n in notes)))
    w = s.get('with') or {}
    if w:
        o.append('<details class="args"><summary>넘기는 값 (%d)</summary><table>%s</table></details>' % (len(w), ''.join('<tr><td><code>%s</code></td><td><code>%s</code></td></tr>' % (esc(n), esc(clip(val(v)))) for n, v in w.items())))
    o.append('<details class="srv"><summary>서버 클래스 · 메소드</summary><table class="chain">%s</table></details>' % server(i))
    if s['type'] != 'APPROVAL' and edges(i):
        o.append('<div class="go to"><b class="dir">To</b><ul>%s</ul></div>' % ''.join('<li><span class="lbl%s">%s</span>%s</li>' % (c, esc(l), chip(t)) for c, l, t in edges(i)))
    o.append('</div>')
    return '\n'.join(o)


def node(i):
    return '<a class="node k-%s" href="#%s"><small>%s</small>%s</a>' % (kind(i), i, i, esc(short(i)))


def section(n, g):
    main = [i for i in g['steps'] if i not in SIDE]
    side = [i for i in g['steps'] if i in SIDE]
    o = ['<section class="sec" id="sec-%02d" style="--sc:%s"><h2><span class="sk">%02d</span>%s <small>· step %d개</small></h2>' % (n, g['color'], n, esc(g['title']), len(g['steps'])),
         '<p class="ssum">%s</p>' % md(g['ssum']),
         ''.join('<p class="note">%s</p>' % md(p) for p in g['intro']),
         '<div class="strip">%s</div>' % '<span class="arr">→</span>'.join(node(i) for i in main)]
    if side:
        o.append('<div class="strip side"><span class="sl">곁가지(준비·정리)</span>%s</div>' % ''.join(node(i) for i in side))
    o.append('<div class="cards">%s</div></section>' % '\n'.join(card(i) for i in g['steps']))
    return '\n'.join(o)


# ---------------------------------------------------------------- 사전 자료
def step_text(s):
    return json.dumps(s, ensure_ascii=False, default=str)


SAVES = {}
READS = {}
for sid, s in STEPS.items():
    for k in ('save', 'saveEach', 'saveError'):
        if s.get(k):
            SAVES.setdefault(s[k], []).append(sid)
    f = s.get('fix') or {}
    for k in ('save', 'saveError'):
        if f.get(k):
            SAVES.setdefault(f[k], []).append(sid)
for name in WF['state']:
    pat = re.compile(r'\bstate\.%s\b' % re.escape(name))
    for sid, s in STEPS.items():
        if pat.search(step_text(s)):
            READS.setdefault(name, []).append(sid)


def chips(ids):
    seen = []
    for i in ids:
        if i not in seen:
            seen.append(i)
    return ' '.join(chip(i) for i in sorted(seen, key=lambda x: (SEC_OF[x], GROUPS[SEC_OF[x] - 1]['steps'].index(x)))) or '<span class="muted">—</span>'


def agent_users(a):
    return [i for i, s in STEPS.items() if s.get('agent') == a or (s.get('fix') or {}).get('agent') == a]


def agent_rows():
    o = []
    for a, (path, fm, txt) in AGENTS.items():
        sk = fm.get('skills') or {}
        tl = (fm.get('tools') or {}).get('allowed') or []
        o.append('<tr><td><code>%s</code><br><small>%s</small></td><td><code>%s</code></td><td>%s</td><td>%s</td><td>%s</td></tr>' % (
            a, esc(fm.get('version', '')), esc(path),
            esc(', '.join((sk.get('preload') or []))) or '—',
            esc(', '.join(tl)),
            chips(agent_users(a))))
    return ''.join(o)


def tool_rows():
    use = {}
    for i, s in STEPS.items():
        if s['type'] == 'TOOL':
            use.setdefault(s['tool'], []).append(i)
    o = []
    for t in sorted(use, key=lambda x: (TOOLS[x][0], x)):
        cls, m = TOOLS[t]
        o.append('<tr><td><code>%s</code></td><td><code>%s</code>.<code class="m">%s()</code></td><td class="note">%s</td><td>%s</td></tr>' % (t, cls, m, esc(X.TOOL_NOTE.get(t, '')), chips(use[t])))
    return ''.join(o), len(use)


def state_rows():
    return ''.join('<tr><td><code>%s</code></td><td class="note">%s</td><td>%s</td><td>%s</td></tr>' % (n, esc(d), chips(SAVES.get(n, [])), chips(READS.get(n, []))) for n, d in WF['state'].items())


# ---------------------------------------------------------------- 탭
count = lambda t: sum(1 for s in STEPS.values() if s['type'] == t)
ROUTES = sum(1 for i in STEPS if kind(i) == 'ROUTE')
APPROVALS = [i for i, s in STEPS.items() if s['type'] == 'APPROVAL']


def mmd(text):
    return '<div class="seqwrap"><pre class="mmd">%s</pre></div>' % esc(text)


FLOW = '''flowchart TD
  S01["01 요청서 읽기·확인<br/>칸 15개 + 확인"] --> S03["03 기준선<br/>빌드 확인"]
  S03 --> S05{"05 결과 형식<br/>알아보기"}
  S03 -.->|"신뢰도 낮음"| S04(["✋ 04 신뢰도 낮음 승인"]) -.-> S05
  S05 -->|"아는 형식"| S08["08 고정 형식 변환"]
  S05 -.->|"처음 보는 형식"| S06["06 변환 규칙 초안(AI)<br/>06-2 시험"] -.-> S07(["✋ 07 변환 규칙 승인"]) -.->|"승인"| S05
  S08 --> S10["09~13 확인 · 사실 · 합치기<br/>정책 · 묶기"] --> S14["14 묶음 판정(AI)<br/>15 판정 확인 · 16 결정 정리"] --> S17(["✋ 17 묶음 승인"])
  S17 -.->|"다시 판정"| S14
  S17 -->|"조치 진행"| S18["18 예외 설정<br/>19 라이브러리 · 20 공통 부품(AI)"] --> S21["21~24 레시피<br/>AI가 쓰고 표본 → 전체"] --> S25["25 개별 수정(AI)"] --> S26["26 컴파일·재점검"] --> S27["27 바뀐 줄 검토(AI)<br/>28 확인 명령"] --> S29["29~31 보고서 · 저장"] --> S32(["✋ 32 최종 승인"]) --> E([END])
  S21 -.->|"표본 실패"| S25'''


def tab1():
    secs = ''.join('<tr><td><a href="#sec-%02d"><b>%02d</b> %s</a></td><td>%s</td><td>%d</td><td>%s</td></tr>' % (
        n, n, esc(g['title']), md(g['ssum']), len(g['steps']),
        ' '.join(chip(i) for i in g['steps'] if STEPS[i]['type'] == 'APPROVAL') or '<span class="muted">—</span>') for n, g in enumerate(GROUPS, 1))
    branches = ''.join('<tr><td><b>%s</b></td><td>%s</td><td>%s</td></tr>' % (b, md(m), md(r)) for b, m, r in X.BRANCHES)
    fields = ''.join('<tr><td><code>%s</code></td><td>%s</td><td>%s</td></tr>' % (esc(n), r, md(d)) for n, r, d in X.REQUEST_FIELDS)
    who = ''.join('<tr><td>%s</td><td>%s</td></tr>' % a for a in [
        ('<b>AI(Agent 5개)</b>', '처음 보는 형식의 변환 규칙 쓰기(<code>finding-format-agent</code>), 묶음 판정(<code>finding-judge-agent</code>), 레시피 쓰기(<code>finding-recipe-agent</code>), 공통 부품·개별 수정·걸린 곳 고치기(<code>finding-fix-agent</code>), 바뀐 줄 검토(<code>finding-review-agent</code>). 읽고 판단하는 일만 맡는다.'),
        ('<b>Tool</b>', '그 밖의 모든 일. 변환, 사실 덧붙이기, 합치기, 묶기, 판정 검사, 예외 설정, 라이브러리 버전, 레시피 적용, 컴파일·재점검, 문서 그리기, 저장. 같은 입력이면 같은 결과가 나온다.'),
        ('<b>사람(승인 4번)</b>', '기준선 신뢰도, 변환 규칙, 묶음 판정, 최종 결과를 승인한다.')])
    ver = ''.join('<tr><td><b>%s</b></td><td>%s</td></tr>' % a for a in [
        ('1.0.0', '1단계 완성. 점검 결과 변환, 사실·합치기·묶기, 묶음 판정과 승인, 예외 설정, 라이브러리 버전, 공통 부품, 레시피(Java), 컴파일·재점검, 보고서, 판정 저장.'),
        ('1.1.0', '라이브러리 버전 올림 보류(답하지 않은 결정, 동작 변화), 배포된 해결 버전 확인, 처음 보는 형식의 변환 규칙 Agent, 개별 수정, 확인 명령.'),
        ('1.1.1', '레시피가 못 고친 위치를 보고서에 "못 고친 곳"으로 표시(`failedAt`).'),
        ('1.1.2', '저장한 판정을 다음 실행이 다시 읽음(「정책·지난 판정 적용」이 `storeDir`을 읽음). 보고서 "남은 일"에 레시피로 고칠 수 없는 묶음, 못 고친 곳, 버전을 올리지 않은 라이브러리까지 모두 표시.'),
        ('1.2.0', '스크립트 언어(JS·TS·Vue) 레시피, 검출 3곳 미만인 기계적 변환을 개별 판단으로 바꾸는 `rewrite`, 해결 버전을 모르는 라이브러리는 사람 조치, 변환 규칙의 심각도 숫자 범위.')])
    return '''<!-- 한눈에 보기 -->
<main class="tab on" id="t1">
<div class="box">
  <h2>finding-remediation-workflow는 무엇을 하나</h2>
  <p>점검 도구(SpotBugs, Dependency-Check, SonarQube 등)가 낸 <b>검출 목록</b>을 받아 같은 패턴끼리 <b>묶고</b>, 묶음마다 <b>어떻게 처리할지 판정</b>하고, 사람이 승인한 만큼 <b>고치고</b>, 컴파일과 재점검으로 <b>확인</b>해 <b>보고서</b>를 만드는 Workflow다. 사람은 기준선 신뢰도, 변환 규칙, 묶음 판정, 최종 결과를 승인한다.</p>
  <p>검출을 한 건씩 고치지 않는 것이 핵심이다. 실제 자료에서는 절반 넘는 검출이 코드를 고치지 않고 끝났고(걸러내기), 라이브러리 한 줄이나 공통 부품 하나가 수십 건을 한꺼번에 푼다. 그래서 먼저 <b>묶은 뒤 갈래를 정하고</b>, 같은 모양은 <b>레시피 하나로</b> 고친다.</p>
  <p class="note">정의 파일: <code>dstone-ai-engine/conf/definitions/workflows/remediation/finding-remediation-workflow.yml</code> · Agent: <code>agents/remediation/</code> · Skill: <code>skills/remediation/</code> · Tool: <code>net.dstone.ai.tools.remediation</code> · 설계와 진행 기록: <code>.claude/docs/ai-engine-finding-remediation-plan.md</code> · 엔진 전체: <a href="12.definition-api-operations.html">12 정의 파일·API·운영</a>. 이 페이지의 step 카드, 표, 버전은 정의 파일 %s 기준으로 생성한 것이다.</p>
</div>
<div class="box">
  <h2>구간 %d개</h2>
  <p>구간은 이 문서가 step을 읽기 쉽게 묶은 것이다(정의 파일에는 구간 상자가 없다). step 이름 앞 번호가 흐름 순서이고, step id(<code>stepNN</code>)는 한 번 정하면 바뀌지 않아 순서와 다르다.</p>
  <table class="grid"><tr><th>구간</th><th>하는 일</th><th>step</th><th>사람의 결정</th></tr>%s</table>
</div>
<div class="box">
  <h2>전체 흐름</h2>
  <p class="note">둥근 상자는 사람이 결정하는 step이다. 점선은 앞으로 되돌아가거나 건너뛰는 길이다. "(AI)"가 붙은 곳만 LLM을 부르고 나머지는 모두 Tool이다.</p>
  %s
</div>
<div class="box">
  <h2>처리 갈래 다섯 가지</h2>
  <p>판정 Agent는 묶음마다 아래 다섯 갈래 중 하나를 고른다. 이 이름이 뒤 step의 <code>where</code> 조건과 보고서의 구분이 된다.</p>
  <table class="grid"><tr><th>갈래</th><th>뜻</th><th>누가 어떻게 처리하나</th></tr>%s</table>
  <p class="note">동작이 달라질 수 있는 조치(<code>behaviorChange</code>)는 자동으로 적용하지 않는다. 레시피는 표본까지만, 라이브러리는 사람이 답하기 전까지 올리지 않고 보고서 "남은 일"로 보낸다.</p>
</div>
<div class="box">
  <h2>AI와 Tool의 경계</h2>
  <table class="grid"><tr><th>누가</th><th>맡는 일</th></tr>%s</table>
</div>
<div class="box">
  <h2>입력: 작업 폴더와 요청서 칸</h2>
  <p>입력은 작업 폴더의 절대경로 하나다. 폴더 안에 <code>00.request.md</code>(요청서)와 <code>scan/</code>(점검 결과 파일)을 둔다. 작업 폴더는 소스 루트 밖에 있어야 한다(기준선과 확인 단계가 소스를 작업 사본으로 복사한다).</p>
  <table class="grid"><tr><th>요청서 칸</th><th></th><th>뜻</th></tr>%s</table>
  <p class="note">처음 보는 점검 결과 형식은 변환 규칙 초안을 AI가 쓰고 사람이 승인한다. 승인한 규칙(<code>remediation/formats</code>)은 <code>변환 규칙</code> 칸에 적어 다음 실행부터 다시 쓴다. 정책 파일에는 고치지 않기로 미리 정한 것만 적는다.</p>
</div>
<div class="box">
  <h2>작업 폴더와 산출물</h2>
  <pre><code>%s</code></pre>
  <p class="note">고친 파일은 원본에 쓰지 않는다. <code>dev-resources</code>에만 쓰고, 원본 반영은 최종 승인 뒤 사람이 내려받아 직접 한다.</p>
</div>
<div class="box">
  <h2>꼭 기억할 원칙</h2>
  <ul>
    <li><b>정의에 로직을 넣지 않는다.</b> YAML에는 값을 읽는 경로(<code>${...}</code>)와 리터럴만 있다. 필터, 검사, 문서 그리기는 Tool이 한다.</li>
    <li><b>점검 도구를 아는 곳은 변환 step 하나뿐이다.</b> 그 뒤의 Tool은 고정 형식 칸만 읽고 도구 이름이나 규칙 이름으로 나누지 않는다.</li>
    <li><b>큰 목록은 state에 넣지 않는다.</b> 파일(<code>remediation/*.jsonl</code>)로 넘기고 state에는 경로와 요약만 둔다.</li>
    <li><b>판정 문장의 흔들림은 구조로 막는다.</b> 필수 칸 검사, 작은 묶음 갈래 바꾸기, 해결 버전 사실 덧붙이기를 Tool이 한다.</li>
    <li><b>소스의 비밀값은 사람에게 나가는 문서에 남기지 않는다.</b> 사람 조치 묶음의 판정 글에서 소스의 값을 <code>****</code>로 바꾼다. LLM 로그와 실행 이력은 운영자만 보는 기록이라 가리지 않는다.</li>
    <li><b>표본이 통과해야 전체에 적용한다.</b> 틀린 레시피가 여러 곳에 번지는 일을 막는다.</li>
    <li><b>남은 문제는 숨기지 않는다.</b> 고치지 못한 것은 막지 않고 보고서 "남은 일"과 최종 승인 화면에 모두 올린다.</li>
    <li><b>고친 결과는 빌드·재점검·확인 명령으로 본다.</b> 테스트 서버는 쓰지 않는다.</li>
  </ul>
</div>
<div class="box">
  <h2>버전 이력(요약)</h2>
  <table class="grid"><tr><th>버전</th><th>바뀐 것</th></tr>%s</table>
</div>
</main>
''' % (WF['version'], len(GROUPS), secs, mmd(FLOW), branches, who, fields, esc(X.WORKDIR), ''.join(ver.replace('`', '')))


def tab2():
    toc = ''.join('<a href="#sec-%02d" style="border-color:%s">%02d %s <small>%d</small></a>' % (n, g['color'], n, esc(g['title']), len(g['steps'])) for n, g in enumerate(GROUPS, 1))
    return '''<!-- step 지도·상세 -->
<main class="tab" id="t2">
<div class="box">
  <h2>step 지도와 상세</h2>
  <p>구간마다 점선 상자가 <b>정상 흐름</b>이고, 아래 <b>곁가지</b> 줄은 준비·정리 step이다. step을 누르면 상세 카드가 팝업으로 뜬다. 카드 오른쪽 위의 Agent id를 누르면 그 Agent의 설정과 프롬프트를 볼 수 있다.
  팝업에서 <b>From</b>(오는 곳)·<b>To</b>(갈 곳) 칩을 누르면 그 step으로 바뀐다. <b>← 이전</b>은 직전에 본 step으로 돌아가고, <b>◀ ▶</b>(키보드 ← →)로 같은 구간의 앞뒤 step을 본다. 닫을 때는 Esc를 누른다. 카드의 <b>서버 클래스 · 메소드</b>를 펼치면 엔진이 그 step을 돌릴 때 지나가는 클래스가 보인다.</p>
  <p class="note">step 이름은 <code>구간번호-구간 안 순서-이름</code>이고 흐름 순서는 이 번호를 따른다. 설계의 step01~32에 준비 step을 step33부터 붙였고, 지운 번호는 다시 쓰지 않아 id와 순서가 다르다.</p>
<div class="toc">%s</div>
</div>
%s
</main>
''' % (toc, '\n'.join(section(n, g) for n, g in enumerate(GROUPS, 1)))


def tab5():
    appr = ''
    for i in APPROVALS:
        s = STEPS[i]
        a = s['approval']
        appr += '<div class="box" id="appr-%s"><h3>%s · 담당 <code>%s</code></h3><p class="note">%s</p><table class="grid"><tr><th>선택지</th><th>가는 곳</th><th>뜻</th></tr>%s</table></div>' % (
            i, chip(i), a['approverRole'], esc(a['artifact']), approval_table(s))
    loops = ''.join('<tr><td>%s</td><td>%s</td><td>%s</td><td>%s</td><td>%s</td></tr>' % (n, chip(i), md(w), c, md(e)) for n, i, w, c, e in X.LOOPS)
    ploops = ''.join('<tr><td>%s</td><td>%s</td><td>%s</td></tr>' % (chip(i), md(n), md(w)) for i, n, w in X.PEOPLE_LOOPS)
    fails = ''.join('<tr><td>%s</td><td>%s</td></tr>' % (md(a), md(b)) for a, b in X.FAIL_NOTES)
    faq = ''.join('<tr><td><b>%s</b></td><td>%s</td></tr>' % (md(q), md(a)) for q, a in [
        ('판정이 마음에 안 들면?', '묶음 승인에서 `다시 판정`을 고르고 어느 묶음이 왜 틀렸는지 적는다. 모든 묶음을 의견과 함께 다시 판정한다. 걸러내기가 틀렸다면 정책 파일에서 빼거나 판정 저장 폴더의 `finding-policy.json`에서 지운다.'),
        ('라이브러리를 올리지 말아야 한다면?', '`다시 판정`에 그 답을 적어 갈래를 바꾼다. 답을 적지 않고 `조치 진행`을 고르면 결정에 답하지 않은 묶음은 올리지 않고 "남은 일"로 간다.'),
        ('같은 요청으로 다시 실행하면?', '판정 저장 폴더를 적었다면 지난번에 걸러낸 묶음은 판정 없이 걸러내고, 판정 호출이 그만큼 줄어든다. 작업 폴더는 새로 만들고 요청서와 `scan/`만 넣는다. 지난 실행의 `dev-resources`를 같이 복사하면 라이브러리 올림과 재점검 숫자가 지난 결과 위에서 돌아 틀리게 나온다.'),
        ('레시피가 일부만 고쳤다면?', '보고서 "레시피" 절의 "못 고친 곳"에 파일:줄과 이유가 나온다(`noMatch` 등). 이유 코드의 뜻은 Skill `finding-recipe`의 "못 고침 이유" 표에 있다.'),
        ('원본 소스에 반영되나?', '아니다. 바뀐 파일은 `dev-resources`에만 있다. 최종 승인 뒤 내려받아 직접 반영한다.')])
    return '''<!-- 사람의 결정·되풀이 -->
<main class="tab" id="t5">
<div class="box">
  <h2>결정 필요 사항을 항목으로 관리한다</h2>
  <p>판정 Agent가 사람이 정할 질문(<code>questions</code>)을 올리면 <code>syncDecisions</code>가 작업 폴더의 <code>decisions.json</code>에 항목으로 맞추고 문서의 "결정 필요 사항"·"확정한 결정" 절을 다시 쓴다. 같은 묶음의 같은 질문은 두 번 올라오지 않는다. 사람은 묶음 승인 의견에 <code>[D-01] 질문 ==&gt;&gt; 답</code> 모양으로 답을 적는다.</p>
  <p>부르는 자리: %s · %s. 답은 라이브러리 버전 올림(<a class="chip k-TOOL" href="#step19">19 라이브러리 버전 바꾸기 <small>step19</small></a>)이 읽어, 답하지 않은 결정이 걸린 묶음은 올리지 않는다.</p>
</div>
<div class="box"><h2>사람이 결정하는 곳 (APPROVAL %d개)</h2><p class="note">선택지 이름은 정의 파일의 routes 키 그대로이고 승인 화면의 버튼이 된다. 뜻은 정의의 <code>hints</code>다. [중지]는 실패가 아니라 종료(<code>STOP</code>)다. 담당은 모두 <code>ARCHITECT</code>다.</p></div>
%s
<div class="box">
  <h2>사람이 고르면 되돌아가는 길</h2>
  <table class="grid"><tr><th>step</th><th>길</th><th>뜻</th></tr>%s</table>
</div>
<div class="box">
  <h2>자동으로 되풀이하는 고리와 횟수 한도</h2>
  <p>검사 step이 걸리면 엔진이 <code>fix</code>에 적은 Agent를 한 번 불러 고치고 다시 검사한다. 모두 한 번만이다. 고치기가 실패하거나 한도를 다 쓰면 마지막 검사 결과로 원래 흐름을 따른다.</p>
  <table class="grid"><tr><th>고리</th><th>검사 step</th><th>누가 무엇을 하나</th><th>최대</th><th>그래도 걸리면</th></tr>%s</table>
  <p class="note">Workflow 전체로는 <code>maxIterations: 200</code>(step 실행 횟수 상한)이다. <code>forEach</code> 안의 항목은 한 번으로 센다.</p>
</div>
<div class="box">
  <h2>실패하면 어디로 가나</h2>
  <p>Tool이 던진 예외(외부 연결 실패 등)는 <code>onFailure</code>로 보내지 않고 그 자리에서 FAILED로 끝난다. <code>onFailure</code>는 "값이 틀렸다"는 업무 실패용이다. 아래는 정의에 적힌 <code>onFailure</code> 길이다.</p>
  <table class="grid"><tr><th>무엇이 실패하면</th><th>어떻게 되나</th></tr>%s</table>
</div>
<div class="box">
  <h2>자주 묻는 것</h2>
  <table class="grid"><tr><th>질문</th><th>답</th></tr>%s</table>
</div>
</main>
''' % (chip('step16'), chip('step55'), len(APPROVALS), appr, ploops, loops, fails, faq)


def tab6():
    trows, tn = tool_rows()
    pure = ''.join('<tr><td><code>%s</code></td><td class="note">%s</td></tr>' % (esc(a), md(b)) for a, b in X.PURE_CLASSES)
    return '''<!-- 사전 -->
<main class="tab" id="t6">
<div class="box">
  <h2>Agent %d개</h2>
  <p class="note">검사 step의 <code>fix</code>로 도는 것도 포함한다. Skill은 <code>dstone-ai-engine/conf/definitions/skills/</code> 아래에 있다(<code>remediation/finding-format</code>, <code>remediation/finding-recipe</code>, 공통 <code>handling-instructions</code>). 프로젝트 Skill은 <code>skills/projects/{프로젝트ID}/</code>를 쓴다. Agent 정의 내용은 step 카드의 Agent id를 누르면 보인다.</p>
  <table class="grid"><tr><th>Agent</th><th>정의 파일</th><th>Skill(preload)</th><th>허용 Tool</th><th>쓰는 step</th></tr>%s</table>
</div>
<div class="box">
  <h2>Tool %d종</h2>
  <p class="note">TOOL step %d개가 부른다. <code>readMarkdownSection</code>·<code>deleteDir</code>(<code>FileTool</code>)을 뺀 나머지는 <code>@AiTool(stepOnly = true)</code>라 Agent가 직접 부르지 못하고 step만 부른다. <code>readMarkdownSection</code>·<code>filterList</code>·<code>checkData</code>·<code>renderTemplate</code> 같은 범용 Tool은 다른 Workflow도 쓴다. 위치는 <code>dstone-ai-engine/src/main/java/</code> 아래다.</p>
  <table class="grid"><tr><th>Tool</th><th>클래스.메소드</th><th>하는 일</th><th>쓰는 step</th></tr>%s</table>
</div>
<div class="box">
  <h2>state %d개</h2>
  <p class="note">yml 끝 <code>state:</code>에 선언한 이름과 저장하는 step, 읽는 step이다. Agent 정의 안에서만 읽는 값은 표에 나오지 않는다.</p>
  <table class="grid" id="dic-state"><tr><th>이름</th><th>뜻</th><th>저장</th><th>읽음</th></tr>%s</table>
</div>
<div class="box">
  <h2>Tool 안쪽의 순수 클래스</h2>
  <p class="note">Tool 클래스는 입출력만 맡고 일은 순수 클래스(<code>net.dstone.ai.tools.remediation</code> 아래)가 한다. 순수 클래스는 Spring과 파일 경로만 알고 Workflow는 모른다.</p>
  <table class="grid"><tr><th>클래스</th><th>하는 일</th></tr>%s</table>
</div>
</main>
''' % (len(AGENTS), agent_rows(), tn, count('TOOL'), trows, len(WF['state']), state_rows(), pure)


def tab3():
    m = re.search(r'<div class="seqwrap"><pre class="mmd">sequenceDiagram.*?</pre></div>', BASE, re.S)
    seq = m.group(0)
    seq = seq.replace('participant UI as SM 화면 / 실행 관리', 'participant UI as 호출하는 쪽(API · 콘솔)')
    seq = re.sub(r'  participant SM as SmController&lt;br/&gt;SmRunService\n', '  participant WC as WorkFlowController\n', seq)
    seq = re.sub(r'  UI-&gt;&gt;SM: POST /console/sm/requests/\{id\}/main-run\n  SM-&gt;&gt;SM: startMain\(\) → start\(\): writeDocument\(\), carryOver\(\)\n  SM-&gt;&gt;SV: submitAsync\(workflow, input=요청 폴더\)\n',
                 '  UI-&gt;&gt;WC: POST /api/ai/workflow/{id}/submit (input=작업 폴더)\n  WC-&gt;&gt;SV: submitAsync(workflow, input)\n', seq)
    if 'participant SM' in seq or 'Sm' in seq:
        sys.exit('시퀀스 그림에 SM 낱말이 남았다')
    lines = ''.join('<tr><td><code>%s</code></td><td><code>%s</code>.<code class="m">%s()</code></td><td class="note">%s</td><td>%s</td></tr>' % (t, TOOLS[t][0], TOOLS[t][1], esc(X.TOOL_NOTE.get(t, '')), chips([i for i, s in STEPS.items() if s.get('tool') == t])) for t in sorted({s['tool'] for s in STEPS.values() if s['type'] == 'TOOL'}, key=lambda x: (TOOLS[x][0], x)))
    engine = re.search(r'<div class="box">\s*<h3>2\. 대기열과 실행.*?</div>\s*</div>\s*(?=<div class="box">)', BASE, re.S)
    parts = re.findall(r'<div class="box">\s*<h3>[234]\. .*?</div>(?=\s*<div class="box">|\s*</div>\s*<div class="box">)', BASE[BASE.index('<main class="tab" id="t3">'):], re.S)
    mid = ''.join(parts)
    mid = re.sub(r'\(sm-workflow는 \d+\)', '(이 Workflow는 200)', mid).replace('<h3>3. step 루프', '<h3>2. step 루프').replace('<h3>2. 대기열', '<h3>1. 대기열').replace('<h3>4. step 종류별', '<h3>3. step 종류별')
    if 'sm-workflow' in mid or 'SM' in mid:
        sys.exit('엔진 설명에 SM 낱말이 남았다: %s' % re.findall(r'.{30}(?:sm-workflow|SM).{30}', mid)[:3])
    return '''<main class="tab" id="t3">
<div class="box">
  <h2>실행 한 번이 지나가는 서버 코드</h2>
  <p>이 Workflow에는 전용 화면이 없다. 콘솔의 Workflow 실행 화면이나 API(<code>POST /api/ai/workflow/finding-remediation-workflow/submit</code>, 입력은 작업 폴더의 절대경로)로 시작한다. 실행은 요청 스레드가 아니라 <code>WorkFlowThreadPools</code>의 풀에서 돈다. 승인 step에 닿으면 스레드를 놓고 DB에 상태만 남긴 채 사람을 기다린다. 승인 결정은 <code>POST /api/ai/workflow/executions/{id}/decision</code>으로 보낸다.</p>
  %s
</div>
<div class="cols wide">
<div class="box">
  <h3>0. 시작 — <code>api.controller.WorkFlowController</code></h3>
  <ul>
    <li><code>submit()</code>은 바로 응답하고(<code>executionId</code>), <code>execute()</code>는 끝날 때까지 기다린다. 이 Workflow는 사람 승인을 기다리므로 <code>submit()</code>을 쓴다.</li>
    <li>엔진은 이 Workflow가 무엇을 하는지 모른다. 점검 결과 변환, 판정, 레시피는 모두 정의 파일과 <code>tools.remediation</code> Tool에 있다.</li>
    <li>결과 확인은 <code>GET /api/ai/workflow/executions/{id}</code>(step별 이력)와 <code>…/files</code>(작업 폴더의 파일). 최종 승인 화면은 <code>deliverable</code>(<code>dev-resources</code>와 <code>remediation</code> 폴더)을 내려받게 한다.</li>
  </ul>
</div>
%s
</div>
<div class="box">
  <h2>Tool → 서버 클래스</h2>
  <p class="note">모두 <code>dstone-ai-engine/src/main/java/</code> 아래에 있다. TOOL step %d개가 Tool %d종을 부른다.</p>
  <table class="grid"><tr><th>Tool</th><th>클래스.메소드</th><th>하는 일</th><th>쓰는 step</th></tr>%s</table>
</div>
</main>
''' % (seq, mid, count('TOOL'), len({s['tool'] for s in STEPS.values() if s['type'] == 'TOOL'}), lines)


def tab4():
    rows = [
        ('1~2', '요청서 읽기·확인', '—', '프로젝트ID, 소스 루트, 예외 형식 같은 칸을 읽고 폴더를 확인'),
        ('3', '기준선', '(필요하면 ✋)', '소스를 작업 사본에서 빌드해 기준선을 만든다. 신뢰도가 낮으면 승인을 받는다'),
        ('5~9', '결과 형식 알아보기 · 변환', '(처음 보는 형식이면 ✋)', '아는 형식이면 바로 변환. 점검 결과 129건이 고정 형식으로 옮겨졌다'),
        ('10~13', '사실 · 합치기 · 정책 · 묶기', '—', '합친 뒤 128건. 같은 메소드의 같은 규칙 두 줄이 한 건이 되었다. 묶음 15개'),
        ('14~16', '묶음 판정', '—', '걸러내기 4 · 공통 조치 3 · 사람 조치 3 · 기계적 변환 1 · 개별 판단 4. 이 가운데 개별 판단 3개는 엔진이 기계적 변환에서 바꾼 것(검출 3곳 미만)'),
        ('17', '✋ 묶음 승인', '검토자', '판정 문서를 보고 `조치 진행`. 결정 필요 사항은 의견에 답을 적어도 되고 안 적어도 된다'),
        ('18~20', '예외 설정 · 라이브러리 · 공통 부품', '—', '걸러내기 4묶음은 예외 설정으로, 라이브러리 7개는 빌드 파일 버전을 올렸다. 배포된 해결판이 없는 것은 사람 조치로 남았다'),
        ('21~24', '레시피', '—', '레시피 1개를 AI가 쓰고, 표본에 적용해 통과한 뒤 전체에 적용했다'),
        ('25', '개별 수정', '—', '개별 판단 묶음을 AI가 하나씩 고쳤다'),
        ('26~28', '컴파일 · 재점검 · 검토 · 확인 명령', '—', '빌드 성공. 라이브러리 검출 사라짐 25 · 남음 21 · 새로 생김 0. 확인 명령 통과'),
        ('29~31', '보고서 · 저장', '—', '`report.md`에 사람 조치 묶음과 남은 일이 나오고, 걸러낸 판정이 저장 폴더에 쌓인다'),
        ('32', '✋ 최종 승인', '검토자', '`dev-resources`와 보고서를 내려받아 원본에 반영한다. 승인 → END'),
    ]
    tb = ''.join('<tr><td style="white-space:nowrap">%s</td><td>%s</td><td>%s</td><td>%s</td></tr>' % (a, b, c, md(d)) for a, b, c, d in rows)
    alt = ''.join('<tr><td>%s</td><td>%s</td></tr>' % (md(a), md(b)) for a, b in [
        ('기준선 오류 비율이 한도를 넘었다면', '`lowTrust`로 「신뢰도 낮음 승인」에서 사람이 정한다. `계속`을 고르면 재점검 숫자가 부정확할 수 있음을 알고 진행한다.'),
        ('점검 결과가 처음 보는 형식이었다면', '「결과 형식 알아보기」가 `unknown`을 내면 「새 형식 변환 규칙 초안」에서 규칙 초안을 쓰고, 「변환 규칙 시험」을 거쳐 「변환 규칙 승인」을 받은 뒤 「결과 형식 알아보기」로 돌아와 이번에는 아는 형식으로 변환한다.'),
        ('「판정 확인」에서 필수 칸이 비었다면', '같은 Agent가 걸린 묶음만 한 번 다시 답한다. 그래도 걸리면 FAIL이다.'),
        ('승인에서 `다시 판정`을 골랐다면', '의견을 `instruction`·`history`로 넘겨 모든 묶음을 다시 판정한다.'),
        ('레시피 표본이 통과하지 못했다면', '레시피 Agent가 한 번 고친 뒤 표본을 다시 만든다. 그래도 걸리면 전체 적용을 건너뛰고 보고서에 "표본 확인" 사유가 남는다.'),
        ('레시피가 동작 변화(`behaviorChange`)로 표시되었다면', '표본까지만 하고 전체에는 적용하지 않는다. 보고서 "남은 일"에 올라가고 사람이 결정한다.'),
        ('라이브러리 묶음에 답하지 않은 결정이 있다면', '그 묶음의 버전을 올리지 않고(`openDecision`) 같은 계열 라이브러리도 함께 보류한다. 승인 의견에 답을 적으면 같은 실행에서 올린다.'),
        ('재점검에서 새로 생긴 검출이 있다면', '`finding-fix-agent`가 한 번 고친다. 남으면 보고서 "컴파일·재점검"에 건수가 나오고 최종 승인에서 사람이 본다.'),
        ('요청서에 재점검 명령이 없다면', '사라진 검출을 세지 않는다(`uncompared`). 빌드 성공 여부만 확인한다.')])
    return '''<!-- 진행 시나리오 -->
<main class="tab" id="t4">
<div class="box">
  <h2>시나리오: 점검 결과 하나가 끝까지 가는 길</h2>
  <p>실제 LLM으로 돌린 실행 한 번의 모양이다(시험용 앱 하나, 소스 검출과 라이브러리 검출). LLM 호출 19회, 입력 약 109만·출력 약 7만 토큰, 비용 약 $0.20, 처음부터 최종 승인까지 끝났다.</p>
  <p class="note">숫자는 한 번의 실행에서 나온 값이다. 점검 결과와 판정은 앱과 모델에 따라 달라진다. 지나가는 step과 갈림길, 불리는 클래스는 정의 파일과 서버 코드 그대로다.</p>
<pre><code># 00.request.md  (작업 폴더에 직접 쓴다)
## 프로젝트ID
(프로젝트 관리에 등록한 ID)

## 가이드 문서 묶음
(수정 가이드 문서 묶음 이름)

## 소스 루트
(대상 앱 소스의 절대경로)

## 빌드 명령
(작업 사본에서 돌릴 빌드 명령)

## 값 목록
| 종류 | 값 |
|---|---|
| 예외 형식 | dependency-check-xml |
| 예외 형식 | findbugs-filter |
| 저장소 | (Maven 저장소 주소) |</code></pre>
  <table class="grid"><tr><th>#</th><th>단계</th><th>사람</th><th>결과</th></tr>%s</table>
</div>
<div class="box">
  <h2>이 시나리오에서 갈림길이 다르게 났다면</h2>
  <table class="grid"><tr><th>달라진 것</th><th>이후</th></tr>%s</table>
</div>
</main>
''' % (tb, alt)


def build():
    head = BASE[:BASE.index('<header class="top">')]
    head = head.replace('<title>dstone-ai-engine sm-workflow 개발자 가이드</title>', '<title>dstone-ai-engine finding-remediation-workflow 개발자 가이드</title>')
    header = BASE[BASE.index('<header class="top">'):BASE.index('</header>') + 9]
    header = header.replace('<h1>sm-workflow 개발자 가이드</h1>', '<h1>finding-remediation-workflow 개발자 가이드</h1>')
    header = re.sub(r'<span class="meta">.*?</span>', '<span class="meta">정의 <code style="background:#374151;color:#e5e7eb">finding-remediation-workflow.yml</code> version %s · step %d개 · TOOL %d(분기 %d 포함) · AGENT step %d(Agent 정의 %d종) · APPROVAL %d · 구간 %d개</span>'
                    % (WF['version'], len(STEPS), count('TOOL'), ROUTES, count('AGENT'), len(AGENTS), count('APPROVAL'), len(GROUPS)), header, count=1, flags=re.S)
    tail = BASE[BASE.index('<div id="pop"'):]
    tail = tail.replace('assets/sm-agent-defs.js', 'assets/remediation-agent-defs.js').replace('window.SM_AGENT_DEFS', 'window.AGENT_DEFS')
    head = head.replace('</style>', '.det{margin:8px 0;font-size:13px;color:#1f2937}\n.det .dsec{margin:8px 0}\n.det .dlead{margin:4px 0 6px;line-height:1.6}\n.det .dsec>b{display:block;font-size:12px;color:#1d4ed8;border-bottom:1px solid #dbeafe;margin-bottom:3px;padding-bottom:1px}\n.det ul,.det ol{margin:3px 0;padding-left:20px}\n.det li{margin:3px 0;line-height:1.55}\n.det .dex{background:#f0fdf4;border:1px solid #bbf7d0;border-radius:6px;padding:5px 9px;margin:6px 0;white-space:pre-wrap;line-height:1.55}\n.det .dtip{background:#eff6ff;border:1px solid #bfdbfe;border-radius:6px;padding:5px 9px;margin:6px 0;line-height:1.55}\n.det .dex>b,.det .dtip>b{margin-right:6px}\n' + '</style>', 1)
    out = head + header + '\n\n' + tab1() + tab2() + tab5() + tab6() + tab3() + tab4() + tail
    for bad in ('sm-workflow', 'SM 화면', 'step183'):
        if bad in out.replace('Z01 sm-workflow 개발자 가이드', '').replace('Z01.dstone-ai-engine-sm-workflow.html', ''):
            sys.exit('SM 낱말이 남았다: ' + bad + ' → ' + re.findall(r'.{40}' + re.escape(bad) + r'.{40}', out)[0])
    open(OUT, 'w', encoding='utf-8').write(out)
    defs = {a: {'path': p, 'text': t} for a, (p, fm, t) in AGENTS.items()}
    body = json.dumps(dict(sorted(defs.items())), ensure_ascii=False, indent=1).replace('</', '<\\/')
    open(DEFS_OUT, 'w', encoding='utf-8').write('// conf/definitions/agents/remediation/*.md 사본. Z02.dstone-ai-engine-finding-remediation-workflow.html의 Agent 상세 팝업이 읽는다. Agent 정의를 고치면 다시 뽑는다(genz02.py).\nwindow.AGENT_DEFS = ' + body + ';\n')
    print('steps', len(STEPS), 'agents', len(AGENTS), 'state', len(WF['state']), 'bytes', len(out))


build()
