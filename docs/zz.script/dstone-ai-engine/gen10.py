# -*- coding: utf-8 -*-
"""10-change-impact.html 의 '클래스별' 부분을 지금 소스로 다시 만든다.

사용법 (한 번에 하나만 돌린다):
    python3 gen10.py            # docs/05.dstone-ai-engine/10-change-impact.html 을 덮어쓴다
    OUT=/경로/10.html python3 gen10.py   # 다른 곳에 쓴다
    python3 gen10.py --compare  # 쓰지 않고 옛 문서와 클래스별 개수만 견준다
하는 일:
  - CORE 클래스(아래 CORE 목록) 마다 소스의 식별자 참조(import·같은 패키지 타입 이름)를 모아
    '부르는 쪽 / 쓰는 쪽 / 한 단계 건너 / 테스트 / 상속·선언 / 주고받는 record·enum' 표와 mermaid 그림을 만든다.
  - '바꿀 때 주의' 글은 사람이 쓴 것이라 기존 문서에서 그대로 가져온다(새 CORE 클래스는 WARN 사전에 더한다).
  - h2 '클래스별' 앞(머리)과 '코드 밖에서 이어지는 영향' 이후(꼬리)는 기존 문서를 그대로 쓴다.
CORE 목록을 바꾸려면 아래 CORE 에 클래스 이름을 더하거나 뺀다.
"""
import os, re, sys, glob, html
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from jindex import load_all, strip_code, ROOT

DOC = '/app/dstone/docs/05.dstone-ai-engine/10-change-impact.html'
OUT = os.environ.get('OUT', DOC)
TEST = ROOT + '/src/test/java'
E = html.escape

CORE = ['WorkFlowExecutor', 'WorkFlowExecutionService', 'WorkFlowExecution', 'WorkFlowContext', 'WorkFlowExecutionStore',
        'StepDefinition', 'WorkFlowDefinition', 'AgentDefinition', 'WorkFlowRegistry', 'AgentRegistry', 'AgentExecutor',
        'ConfigTool', 'ToolCallGate', 'DefinitionSets', 'ContextResolver', 'AgentStepExecutor', 'ToolStepExecutor',
        'SupervisorStepExecutor', 'RouterStepExecutor', 'ApprovalStepExecutor', 'StepOutcome']
MAXG = 9   # 그림에 그릴 이웃 수(한쪽)

classes, files = load_all()
by_name = {}
for fq, ci in classes.items():
    by_name.setdefault(ci.node.name, []).append(ci)
top_names = set(by_name)


def words_of(path):
    src = open(path, encoding='utf-8').read()
    ws = set(re.findall(r'[A-Za-z_]\w*', strip_code(src)))
    return ws


tests = {}   # 테스트 파일 이름 -> (상대경로, 단어 집합)
for p in sorted(glob.glob(TEST + '/**/*.java', recursive=True)):
    tests[os.path.basename(p)[:-5]] = (os.path.relpath(p, TEST), words_of(p))

file_of = {}    # 단순 이름 -> files 항목(첫 번째)
for n, cis in by_name.items():
    file_of[n] = files[cis[0].rel]


def uses_of(n):
    ws = file_of[n]['words']
    return sorted(x for x in top_names if x != n and x in ws)


USES = dict((n, uses_of(n)) for n in top_names)
USERS = dict((n, []) for n in top_names)
for n, us in USES.items():
    for u in us:
        USERS[u].append(n)


def kind_of(n):
    return by_name[n][0].node.kind


def ordered(names):
    core = sorted(x for x in names if x in CORE)
    rest = sorted(x for x in names if x not in CORE)
    return core + rest


def src_link(n):
    rel = by_name[n][0].rel
    path = 'dstone-ai-engine/src/main/java/' + rel
    return '<a class="src" href="../../%s" title="%s">%s</a>' % (path, path, n)


def list_html(names):
    return ', '.join(src_link(x) for x in names) if names else '없음'


def declare(n):
    node = by_name[n][0].node
    parts = []
    if node.extends:
        parts.append('extends ' + (node.extends if isinstance(node.extends, str) else ', '.join(node.extends)))
    if node.implements:
        parts.append('implements ' + (node.implements if isinstance(node.implements, str) else ', '.join(node.implements)))
    out = []
    subs = sorted(x for x in top_names if x != n and by_name[x][0].node.extends and n in str(by_name[x][0].node.extends)
                  or x != n and by_name[x][0].node.implements and n in str(by_name[x][0].node.implements))
    if subs:
        out.append('구현/하위: ' + ', '.join(subs))
    if parts:
        out.append('선언: <code>%s</code>' % E(' '.join(parts)))
    if node.kind == 'record' and getattr(node, 'comp', None):
        out.append('선언: <code>( %s )</code>' % E(' , '.join('%s %s' % (p[1], p[2]) for p in node.comp)))
    return ' · '.join(out) if out else '없음'


def mermaid(n, users, deps):
    lines = ['flowchart LR', 'T["%s"]:::t' % n]
    shown_u = users[:MAXG]
    shown_d = deps[:MAXG]
    for u in shown_u:
        lines.append('n_u%s["%s"] --> T' % (u, u))
    if len(users) > MAXG:
        lines.append('um["외 %d개"] --> T' % (len(users) - MAXG))
    for d in shown_d:
        lines.append('T --> n_d%s["%s"]' % (d, d))
    if len(deps) > MAXG:
        lines.append('T --> dm["외 %d개"]' % (len(deps) - MAXG))
    lines.append('classDef t fill:#fde7c7,stroke:#c0782a,stroke-width:2px')
    return '<div class="diagram"><pre class="mermaid">%s</pre></div>' % E('\n'.join(lines), quote=False)


def section(n, warn):
    users = ordered(USERS[n])
    deps = ordered(USES[n])
    two = sorted(set(x for u in users for x in USERS[u]) - set(users) - set([n]))
    tst = sorted(t for t, (rel, ws) in tests.items() if n in ws)
    exch = [d for d in deps if kind_of(d) in ('record', 'enum')]
    th = '<th style="width:250px">%s</th>'
    rows = [
        (th % ('직접 호출·참조하는 클래스 (확인됨, %d)' % len(users)), list_html(users)),
        (th % ('이 클래스가 쓰는 클래스 (확인됨, %d)' % len(deps)), list_html(deps)),
        (th % '구현·상속 관계', declare(n)),
        (th % '주고받는 record·enum', ', '.join(exch) if exch else '없음'),
        (th % ('한 단계 건너 영향 (잠재, %d)' % len(two)), ', '.join(two) if two else '없음'),
        (th % ('직접 참조하는 테스트 (%d)' % len(tst)), ', '.join(tst) if tst else '직접 참조하는 테스트 없음'),
    ]
    tbl = '<table>' + ''.join('<tr>%s<td>%s</td></tr>' % r for r in rows) + '</table>'
    w = '<div class="warn"><b>바꿀 때 주의</b>: %s</div>' % warn if warn else ''
    return '<h3 id="i-%s">%s <span class="tag CORE">CORE</span></h3>%s%s\n%s\n' % (n, n, mermaid(n, users, deps), tbl, w)


def main():
    old = open(DOC, encoding='utf-8').read()
    warns = {}
    for m in re.finditer(r'<h3 id="i-(\w+)">(.*?)(?=<h3 id="i-|<h2 id="nocode")', old, re.S):
        w = re.search(r'<div class="warn"><b>바꿀 때 주의</b>: (.*?)</div>', m.group(2), re.S)
        warns[m.group(1)] = w.group(1) if w else ''
    missing = [c for c in CORE if c not in top_names]
    if missing:
        print('소스에 없는 CORE:', missing)
    if '--compare' in sys.argv:
        for c in CORE:
            if c in top_names:
                print(c, len(USERS[c]), len(USES[c]))
        return
    head = old[:old.index('<h3 id="i-')]
    today = __import__('datetime').date.today().isoformat()
    head = re.sub(r'(바꾸면 어디를 확인해야 하는지 정리합니다\.)( \(\d{4}-\d{2}-\d{2} 소스 기준, 전체 \d+개 클래스 가운데 CORE \d+개\))?',
                  lambda m: m.group(1) + ' (%s 소스 기준, 전체 %d개 클래스 가운데 CORE %d개)' % (today, len(top_names), len(CORE)), head, count=1)
    tail = old[old.index('<h2 id="nocode"'):]
    body = ''.join(section(c, warns.get(c, '')) for c in CORE if c in top_names)
    open(OUT, 'w', encoding='utf-8').write(head + body + tail)
    print('written', OUT, len(CORE) - len(missing))


if __name__ == '__main__':
    main()
