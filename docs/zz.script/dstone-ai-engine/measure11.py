# -*- coding: utf-8 -*-
"""11-code-complexity-report.html 의 수치를 지금 소스에서 다시 잰다(순환 의존, 큰 클래스, 긴 메소드, 인자 많은 메소드).
사용법: python3 measure11.py   (읽기만 한다. 문서는 사람이 이 결과를 보고 고친다)
"""
import os, sys, re
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from jindex import load_all
classes, files = load_all()
by = {}
for fq, ci in classes.items():
    by.setdefault(ci.node.name, ci)
names = set(by)
G = {}
for n in names:
    ws = files[by[n].rel]['words']
    G[n] = set(x for x in names if x != n and x in ws)
# Tarjan
idx = {}; low = {}; st = []; on = set(); sccs = []; c = [0]
sys.setrecursionlimit(10000)
def sc(v):
    idx[v] = low[v] = c[0]; c[0] += 1; st.append(v); on.add(v)
    for w in G[v]:
        if w not in idx:
            sc(w); low[v] = min(low[v], low[w])
        elif w in on:
            low[v] = min(low[v], idx[w])
    if low[v] == idx[v]:
        comp = []
        while True:
            w = st.pop(); on.discard(w); comp.append(w)
            if w == v: break
        if len(comp) > 1: sccs.append(sorted(comp))
for v in sorted(names):
    if v not in idx: sc(v)
print('== 순환(타입 이름 참조 기준)')
for s in sorted(sccs, key=lambda x: -len(x)):
    print(len(s), ', '.join(s))
print('== 큰 클래스(줄 수, 상위 15)')
rows = sorted(((len(files[ci.rel]['src_lines']), n) for n, ci in by.items()), reverse=True)[:15]
for r in rows: print(r)
print('== 메소드 줄 수 상위 15, 인자 8개 이상')
ms = []
def walk(node, rel, pre):
    for ch in node.children:
        if ch.kind in ('method', 'ctor'):
            ln = getattr(ch, 'end_line', None)
            ms.append((ch, pre + node.name, rel))
        elif ch.kind in ('class', 'interface', 'enum', 'record', 'annotation'):
            walk(ch, rel, pre + node.name + '.')
for n, ci in by.items(): walk(ci.node, ci.rel, '')
print([a for a in dir(ms[0][0]) if not a.startswith('_')])
def span(rel, line):
    code = '\n'.join(files[rel]['code_lines'][line - 1:])
    k = code.find('{'); semi = code.find(';')
    if k < 0 or (0 <= semi < k):
        return 1
    d = 0
    for pos in range(k, len(code)):
        if code[pos] == '{': d += 1
        elif code[pos] == '}':
            d -= 1
            if d == 0:
                return code.count('\n', 0, pos) + 1
    return 1
rows = []
for ch, owner, rel in ms:
    rows.append((span(rel, ch.line), owner + '.' + ch.name, len(ch.params)))
print('길이 상위'); [print(r) for r in sorted(rows, reverse=True)[:15]]
print('인자 많은'); [print(r) for r in sorted(rows, key=lambda r: -r[2])[:8]]
print('메소드 수', len(rows))
# 패키지 순환
pk = lambda n: by[n].pkg[len('net.dstone.ai'):].lstrip('.').split('.')[0]
E_ = set()
for a in names:
    for b in G[a]:
        if pk(a) != pk(b): E_.add((pk(a), pk(b)))
print('패키지 최상위 간선 양방향:', sorted(set(tuple(sorted(e)) for e in E_ if (e[1], e[0]) in E_)))
cr = {}
for a in names:
    for b in G[a]:
        if pk(a) == 'common' and pk(b) == 'runtime': cr.setdefault((a, b), 0)
print('common→runtime 참조', len(cr), sorted(cr)[:12])
rc = [(a, b) for a in names for b in G[a] if pk(a) == 'runtime' and pk(b) == 'tools']
tr = [(a, b) for a in names for b in G[a] if pk(a) == 'tools' and pk(b) == 'runtime']
print('runtime→tools', len(rc), 'tools→runtime', len(tr))
