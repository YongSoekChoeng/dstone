# -*- coding: utf-8 -*-
"""Z01.dstone-ai-engine-sm-workflow.html 을 정의 파일에서 다시 만든다(옛 13 노드별 해설을 합친 한 문서).

    python3 gen12.py            # 문서를 덮어쓴다 (assets/sm-agent-defs.js 는 gen_agent_defs.py 로 따로)

자료: sm-workflow.yml·layout.json·agents/*.md·Java 소스(Tool 클래스), gen12/base.html(모양·서버 코드 경로·진행 시나리오 글),
gen12/cards.json(step 설명), gen12/text_steps.py(덮어쓰는 step 설명), gen12/pages.py(개요·사람의 결정·사전 글).
step을 더하거나 바꾸면 text_steps.py 에 설명을 고치고 다시 돌린다. 설명이 없는 step이 있으면 실패한다.
"""
import os, re, sys, json, html, glob
import yaml
HERE = os.path.dirname(os.path.abspath(__file__)) + '/gen12'
sys.path.insert(0, HERE)
from text_steps import T
from detail_fix import FIX
import pages
import detail_steps

ROOT = '/app/dstone/dstone-ai-engine'
DOC = '/app/dstone/docs/05.dstone-ai-engine/Z01.dstone-ai-engine-sm-workflow.html'
WF = yaml.safe_load(open(ROOT + '/conf/definitions/workflows/sm/sm-workflow.yml', encoding='utf-8'))
LAYOUT = json.load(open(ROOT + '/conf/definitions/workflows/sm/sm-workflow.layout.json', encoding='utf-8'))
BASE = open(HERE + '/base.html', encoding='utf-8').read()
OLD = json.load(open(HERE + '/cards.json', encoding='utf-8'))
STEPS = {s['id']: s for s in WF['steps']}
COLORS = {'orange': '#ea580c', 'teal': '#0d9488', 'purple': '#7c3aed', 'blue': '#2563eb', 'gray': '#64748b'}
esc = lambda s: html.escape(str(s), quote=True)


def md(s):
    return re.sub(r'`([^`]*)`', lambda m: '<code>%s</code>' % m.group(1), s.replace('<', '&lt;').replace('>', '&gt;'))


def plain(s):
    return html.unescape(re.sub(r'<[^>]+>', '', s))


# ---------------------------------------------------------------- Tool -> 클래스.메소드
TOOLS = {}
for f in glob.glob(ROOT + '/src/main/java/net/dstone/ai/tools/**/*.java', recursive=True):
    src = open(f, encoding='utf-8').read()
    cls = f[len(ROOT + '/src/main/java/'):-5].replace('/', '.')
    for m in re.finditer(r'^\t@Tool\b(.*?)^\s*public\s+[^=(]*?\s(\w+)\s*\(', src, re.S | re.M):
        nm = re.search(r'\bname\s*=\s*"(\w+)"', m.group(1))
        TOOLS[nm.group(1) if nm else m.group(2)] = (cls, m.group(2))

AGENTS = {}
AGENT_TEXT = {}
for f in glob.glob(ROOT + '/conf/definitions/agents/*/*.md'):
    txt = open(f, encoding='utf-8').read()
    fm = yaml.safe_load(txt.split('---')[1]) if txt.startswith('---') else {}
    AGENTS[os.path.basename(f)[:-3]] = (os.path.relpath(f, ROOT), fm)
    AGENT_TEXT[os.path.basename(f)[:-3]] = txt.split('---', 2)[2] if txt.startswith('---') else txt
TOOLINFO = detail_steps.parse_tools(ROOT)

# 이름 앞 번호('04-7')만 적힌 참조는 step 이름으로 바꿔 보인다(번호만으로는 뜻을 알 수 없다)
PREFIX = {}
_dup = set()
for _s in WF['steps']:
    _m = re.match(r'(\d+-\d+)-(.*)', _s['name'])
    if _m:
        if _m.group(1) in PREFIX:
            _dup.add(_m.group(1))
        PREFIX[_m.group(1)] = _m.group(2)
for _k in _dup:
    del PREFIX[_k]


def resolve_labels(s):
    # 'step59'처럼 번호만 적힌 참조도 이름으로(링크·id·칩 안의 것은 건드리지 않는다)
    s = re.sub(r'(?<![#\w">])step(\d+)(?!\d)', lambda m: '「%s」' % re.sub(r'^\d+(?:-\d+)?-', '', STEPS['step' + m.group(1)]['name']) if ('step' + m.group(1)) in STEPS else m.group(0), s)
    return re.sub(r'(?<![\d.\-])(\d{2}-\d{1,2})(?![\d\-])', lambda m: '「%s」' % PREFIX[m.group(1)] if m.group(1) in PREFIX else m.group(0), s)

# ---------------------------------------------------------------- 구간·순서
GROUPS = [dict(g, steps=list(g['steps'])) for g in LAYOUT['groups']]
# '[역할] 제목' 이 아니라 '(선택) 제목' 인 구간은 '선택'을 역할 자리에 보인다
for _g in GROUPS:
    _g['title'] = re.sub(r'^\((.*?)\) ', r'[\1] ', _g['title'])
placed = {i for g in GROUPS for i in g['steps']}
ORPHANS = [i for i in STEPS if i not in placed]


def order_key(i):
    m = re.match(r'(\d+)-(\d+)', STEPS[i]['name'])
    return (int(m.group(1)), int(m.group(2))) if m else (99, 99)


for i in ORPHANS:  # layout.json 에 빠진 step은 이름 앞 구간 번호로 넣는다
    GROUPS[order_key(i)[0] - 1]['steps'].append(i)
for g in GROUPS:
    g['steps'].sort(key=order_key)
SEC_OF = {i: n + 1 for n, g in enumerate(GROUPS) for i in g['steps']}
SIDE = set()
for m in re.finditer(r'<div class="strip side">(.*?)</div>', BASE, re.S):
    SIDE.update(re.findall(r'href="#(step\d+)"', m.group(1)))


def kind(i):
    s = STEPS[i]
    return 'ROUTE' if s['type'] == 'TOOL' and s.get('routes') else s['type']


def short(i):
    return re.sub(r'^(\d+-\d+)-', r'\1 ', STEPS[i]['name'])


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
    if s.get('limit'):
        out.append((' l', '한도 넘음', s['limit']['over']))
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
    if s.get('dependsOn'):
        p.append('앞 항목 조건 <code>dependsOn %s</code>' % esc(val(s['dependsOn'])))
    if s.get('read'):
        p.append('실행 직전에 다시 읽음 <code>read: %s</code>' % esc(s['read']))
    if s.get('maxToolCalls'):
        p.append('Tool 한도 <code>%s</code>' % esc(s['maxToolCalls']))
    for k in ('save', 'saveInput', 'saveError', 'saveEach'):
        if s.get(k):
            p.append('%s <code>%s</code>' % (k, esc(s[k])))
    if s.get('clear'):
        p.append('비우는 state <code>%s</code>' % esc(', '.join(s['clear'])))
    if s.get('limit'):
        l = s['limit']
        p.append('한도 <code>limit</code> %s번(<code>%s</code>)' % (l['max'], esc(l.get('scope', ''))))
    if s.get('fix'):
        f = s['fix']
        t = '고치기 <code>fix</code> <code>%s</code>(<code>%s</code>) 최대 %s번(<code>%s</code>)' % (esc(f.get('name', '')), f['agent'], f['max'], esc(f.get('scope', '')))
        if f.get('recheck'):
            t += ' · 고친 뒤 ' + chip(f['recheck'])
        if f.get('saveError'):
            t += ' · 실패 사유 <code>%s</code>' % f['saveError']
        p.append(t)
    if s.get('routes') and s['type'] != 'APPROVAL':
        p.append('분기값 ' + ' '.join('<code>%s</code>' % esc(str(k).lower() if isinstance(k, bool) else k) for k in s['routes']))
    return '<div class="meta">%s</div>' % ' · '.join(p) if p else ''


def row(who, code, m='', note=''):
    return '<tr><td class="who">%s</td><td><code>%s</code>%s</td><td class="note">%s</td></tr>' % (who, code, ' <code class="m">%s</code>' % m if m else '', note)


R = 'net.dstone.ai.runtime.'


def server(i):
    s = STEPS[i]
    rows = []
    if s.get('forEach'):
        rows.append(row('엔진', R + 'workflow.WorkFlowExecutor', 'runForEach()', '목록 항목마다 step을 한 번씩 차례로 실행하고 결과를 모음'))
    t = s['type']
    if t == 'TOOL':
        cls, m = TOOLS[s['tool']]
        rows += [row('엔진', R + 'step.ToolStepExecutor', 'run()', '인자를 JSON으로 바꿔 Tool을 부르고 success·route로 결과를 판정' + (' (routes → succeeded())' if s.get('routes') else '')),
                 row('엔진', R + 'tool.ToolExecutor', 'call()', 'common.config.ConfigTool.findByName()으로 Tool을 찾아 직접 호출'),
                 row('Tool', cls, m + '()')]
    elif t in ('AGENT', 'SUPERVISOR'):
        ex = 'AgentStepExecutor' if t == 'AGENT' else 'SupervisorStepExecutor'
        rows += [row('엔진', R + 'step.' + ex, 'run()', 'common.registry.AgentRegistry.resolve()로 정의를 찾음'),
                 row('엔진', R + 'agent.AgentExecutor', 'call() → buildSpec() → ask()' if t == 'AGENT' else 'callForSchema()', 'Skill preload, Tool 예산, 출력 계약 검사, LLM 호출'),
                 row('정의', AGENTS[s['agent']][0], '', '프롬프트와 쓸 Tool·Skill')]
    else:
        m = re.search(r'id="step09".*?<table class="chain">(.*?)</table>', BASE, re.S)
        return m.group(1)
    if s.get('fix'):
        rows.append(row('엔진', R + 'workflow.WorkFlowExecutor', 'fixIfNeeded()', '검사에 걸리면 "%s.fix" AGENT로 고치고 다시 검사' % i))
    rows.append(row('엔진', R + 'workflow.execution.WorkFlowContext', 'saveOutput()', 'save·saveError로 state에 저장'))
    return ''.join(rows)


def prose(i):
    old = OLD.get(i, {'what': '', 'more': [], 'why': '', 'detail': ''})
    what, more, why = old['what'], old['more'], old['why']
    if i in T:
        w, m, y = T[i]
        if w is not None:
            what, why = md(w), md(y)
        elif y:
            why = md(y)
        if m:
            more = [md(x) for x in m]
        elif w is not None:
            more = []
    if not what:
        sys.exit('설명이 없는 step: %s %s' % (i, STEPS[i]['name']))
    detail = old['detail']
    for a, b in FIX.get(i, []):
        detail = detail.replace(a, b)
    what, more, why, detail = resolve_labels(what), [resolve_labels(x) for x in more], resolve_labels(why), resolve_labels(detail)
    return what, more, why, detail


def approval_table(s):
    a = s.get('approval') or {}
    hints = a.get('hints') or {}
    return ''.join('<tr><td><code>%s</code></td><td>%s</td><td>%s</td></tr>' % (esc(k), chip(v), esc(hints.get(k, ''))) for k, v in s['routes'].items())


def step_detail(i, what, more):
    return detail_steps.build(i, dict(STEPS=STEPS, WF=WF, AGENTS=AGENTS, TOOLINFO=TOOLINFO, md=md, chip=chip, AGENT_TEXT=AGENT_TEXT), resolve_labels, what, more)


def card(i):
    s = STEPS[i]
    what, more, why, detail = prose(i)
    tgt = s.get('tool') or s.get('agent') or ''
    q = esc(('%s %s %s %s %s' % (i, s['name'], tgt, plain(what), plain(step_detail(i, what, more)))).lower())
    k = kind(i)
    o = ['<div class="card k-%s" id="%s" data-q="%s">' % (k, i, q),
         '<div class="ch"><span class="badge k-%s">%s</span><span class="sid">%s</span><span class="sname">%s</span><span class="tgt">%s</span></div>' % (k, 'TOOL·분기' if k == 'ROUTE' else k, i, esc(s['name']), tgt)]
    if detail:
        o.append(detail)
    if why:
        o.append('<div class="why">💡 %s</div>' % why)
    o.append(step_detail(i, what, more))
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
    role, title = re.match(r'\[(.*?)\] (.*)', g['title']).groups()
    main = [i for i in g['steps'] if i not in SIDE]
    side = [i for i in g['steps'] if i in SIDE]
    ssum, intro = pages.SECTIONS[n]
    o = ['<section class="sec" id="sec-%02d" style="--sc:%s"><h2><span class="sk">%02d</span>%s <small>[%s] · step %d개</small></h2>' % (n, COLORS[g['color']], n, title, role, len(g['steps'])),
         '<p class="ssum">%s</p>' % md(ssum),
         ''.join('<p class="note">%s</p>' % md(p) for p in intro),
         '<div class="strip">%s</div>' % '<span class="arr">→</span>'.join(node(i) for i in main)]
    if side:
        o.append('<div class="strip side"><span class="sl">곁가지(되돌아가 고치는 길)</span>%s</div>' % ''.join(node(i) for i in side))
    o.append('<div class="cards">%s</div></section>' % '\n'.join(card(i) for i in g['steps']))
    return '\n'.join(o)


ctx = dict(WF=WF, STEPS=STEPS, GROUPS=GROUPS, AGENTS=AGENTS, TOOLS=TOOLS, chip=chip, esc=esc, md=md, kind=kind, approval_table=approval_table, BASE=BASE, val=val)


def build():
    head = BASE[:BASE.index('<header class="top">')]
    head = re.sub(r'<li[^>]*><a href="13\.sm-workflow-node-guide\.html">[^<]*</a></li>', '', head)
    if '.det{' not in head:
        head = head.replace('</style>', '.det{margin:8px 0;font-size:13px;color:#1f2937}\n.det .dsec{margin:8px 0}\n.det .dlead{margin:4px 0 6px;line-height:1.6}\n.det .dsec>b{display:block;font-size:12px;color:#1d4ed8;border-bottom:1px solid #dbeafe;margin-bottom:3px;padding-bottom:1px}\n.det ul,.det ol{margin:3px 0;padding-left:20px}\n.det li{margin:3px 0;line-height:1.55}\n.det .dv{color:#6b7280;font-size:12px}\n.det .dpre{margin:4px 0;padding:6px 8px;background:#f3f4f6;color:#374151;border-radius:6px;font-size:12px;white-space:pre-wrap;line-height:1.5}\n.det .dex{background:#f0fdf4;border:1px solid #bbf7d0;border-radius:6px;padding:5px 9px;margin:6px 0;white-space:pre-wrap;line-height:1.55}\n.det .dtip{background:#eff6ff;border:1px solid #bfdbfe;border-radius:6px;padding:5px 9px;margin:6px 0;line-height:1.55}\n' + '</style>', 1)
    count = lambda t: sum(1 for s in STEPS.values() if s['type'] == t)
    routes = sum(1 for i in STEPS if kind(i) == 'ROUTE')
    header = BASE[BASE.index('<header class="top">'):BASE.index('</header>') + 9]
    header = re.sub(r'<span class="meta">.*?</span>\n', '<span class="meta">정의 <code style="background:#374151;color:#e5e7eb">sm-workflow.yml</code> version %s · step %d개 · TOOL %d(분기 %d 포함) · AGENT %d · SUPERVISOR %d · APPROVAL %d · 구간 %d개</span>\n'
                    % (WF['version'], len(STEPS), count('TOOL'), routes, count('AGENT'), count('SUPERVISOR'), count('APPROVAL'), len(GROUPS)), header, flags=re.S)
    header = re.sub(r'<button data-tab="t3">.*?</nav>', '<button data-tab="t5">사람의 결정·되풀이</button>\n    <button data-tab="t6">사전(Agent·Tool·state)</button>\n    <button data-tab="t3">서버 코드 경로</button>\n    <button data-tab="t4">진행 시나리오</button>\n  </nav>', header, flags=re.S)
    intro = re.search(r'<main class="tab" id="t2">\n(.*?)\s*<div class="toc">', BASE, re.S).group(1)
    t2 = ('<!-- step 지도·상세 -->\n<main class="tab" id="t2">\n' + intro + '\n<div class="toc">%s</div>\n</div>\n%s\n</main>\n\n'
          % (''.join('<a href="#sec-%02d" style="border-color:%s">%02d %s <small>%d</small></a>' % (n, COLORS[g['color']], n, g['title'].split('] ')[1], len(g['steps'])) for n, g in enumerate(GROUPS, 1)),
             '\n'.join(section(n, g) for n, g in enumerate(GROUPS, 1))))
    t3 = pages.server_tab(ctx)
    t4 = pages.scenario_tab(ctx)
    tail = BASE[BASE.index('<div id="pop"'):]
    out = head + header + '\n\n' + pages.overview(ctx) + t2 + pages.decisions(ctx) + pages.dictionary(ctx) + t3 + t4 + tail
    open(DOC, 'w', encoding='utf-8').write(out)
    print('steps', len(STEPS), 'orphans(layout에 없음)', ORPHANS, 'bytes', len(out))


build()
