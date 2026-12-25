# -*- coding: utf-8 -*-
import sys
import os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import re
import os
import json
import html
try:
    import markdown
except ImportError:
    markdown = None
import yaml
from jparse import clean_doc, string_literals, split_top
from jindex import *
from texts import METHOD_DESC, PKG_DESC, FEATURES, KIND_KO, camel_words, guess_method_desc, guess_class_desc, guess_field_desc

E = html.escape


def esc(s):
    return E(str(s), quote=True)


classes, files = load_all()
agents, workflows, skills = load_defs()

# ------------------------------------------------------------------ 색인
simple2fq = {}
for fq, ci in classes.items():
    simple2fq.setdefault(ci.node.name, []).append(fq)


def nested_names(node, prefix, out):
    for c in node.children:
        if c.kind in ('class', 'interface', 'enum', 'record', 'annotation'):
            out.setdefault(c.name, []).append(prefix + '.' + c.name)
            nested_names(c, prefix + '.' + c.name, out)


NESTED = {}
for fq, ci in classes.items():
    nested_names(ci.node, fq, NESTED)


def cid(fq):
    return 'c-' + fq.replace('$', '.')


# 도구 사용처: 이름 -> [(workflow, step id, step name)] / 에이전트
tool_use_wf = {}
for wid, w in workflows.items():
    for s in w['d'].get('steps', []) or []:
        if s.get('type') == 'TOOL' and s.get('tool'):
            tool_use_wf.setdefault(s['tool'], []).append((wid, s['id'], s.get('name', '')))
tool_use_ag = {}
for aid, a in agents.items():
    t = (a['fm'].get('tools') or {})
    lst = t.get('allowed') if isinstance(t, dict) else None
    for x in lst or []:
        tool_use_ag.setdefault(str(x), []).append(aid)
step_raw = {wid: step_slices(w['raw']) for wid, w in workflows.items()}

def is_decl(code, name):
    return re.match(r'^\s*(?:(?:public|private|protected|static|final|abstract|synchronized|default)\s+)+[^=;(]*\b' + re.escape(name) + r'\s*\(', code) is not None



def find_refs(ci, node, kind):
    """멤버를 쓰는 곳 [(rel, line, text)] (자기 선언 줄 제외)."""
    f = files[ci.rel]
    name = node.name
    res = []
    own_names = ['.'.join([ci.node.name])]
    for rel, fi in files.items():
        if rel != ci.rel and fi['pkg'] != ci.pkg and ci.node.name not in fi['words'] and kind != 'ctor':
            continue
        if rel != ci.rel and kind in ('field',) and 'private' in node.mods:
            continue
        if rel != ci.rel and 'private' in node.mods:
            continue
        key = ci.node.name if kind == 'ctor' else name
        lines = fi['words'].get(key)
        if not lines:
            continue
        for ln in lines:
            code = fi['code_lines'][ln - 1]
            if kind in ('method',):
                if not re.search(r'\b%s\s*\(' % re.escape(name), code) and not re.search(r'::\s*%s\b' % re.escape(name), code):
                    continue
                if is_decl(code, name):
                    continue
                if rel == ci.rel and ln == node.line:
                    continue
            elif kind == 'ctor':
                if not re.search(r'\bnew\s+%s\b' % re.escape(key), code):
                    continue
            else:
                if rel == ci.rel and (ln == node.line):
                    continue
                if re.match(r'^\s*(?:(?:public|private|protected|static|final|volatile)\s+)+[^=;(]*\b%s\b\s*(=|;)' % re.escape(name), code):
                    continue
            res.append((rel, ln, fi['src_lines'][ln - 1].strip()))
    return res


def caller_label(rel):
    return files[rel]['pkg'] + '.' + files[rel]['top']


def short_text(t, n=150):
    t = re.sub(r'\s+', ' ', t).strip()
    return t if len(t) <= n else t[:n - 1] + '…'


# ------------------------------------------------------------------ 애노테이션 도우미
def ann_get(anns, *names):
    for a, args in anns:
        if a in names:
            return a, args
    return None


def ann_str(args, key=None):
    """애노테이션 인자에서 문자열 값. key 가 있으면 key=... 부분만."""
    if key:
        m = re.search(r'\b%s\s*=\s*' % key, args)
        if not m:
            return ''
        rest = args[m.end():]
        parts = split_top(rest)
        return string_literals(parts[0]) if parts else ''
    parts = split_top(args)
    if not parts:
        return ''
    first = parts[0]
    if re.match(r'\s*\w+\s*=', first) and not re.match(r'\s*(value|path)\s*=', first):
        return ''
    return string_literals(first)


MAPPING = {'GetMapping': 'GET', 'PostMapping': 'POST', 'PutMapping': 'PUT', 'DeleteMapping': 'DELETE', 'PatchMapping': 'PATCH', 'RequestMapping': 'ANY'}


def mapping_info(anns):
    for a, args in anns:
        if a in MAPPING:
            method = MAPPING[a]
            path = ann_str(args, 'value') or ann_str(args, 'path') or ann_str(args)
            if a == 'RequestMapping':
                mm = re.search(r'RequestMethod\.(\w+)', args)
                if mm:
                    method = mm.group(1)
            return method, path
    return None


def json_sample(typename, depth=0):
    t = re.sub(r'<.*', '', typename).strip()
    if t in ('String',):
        return '"문자열"'
    if t in ('int', 'Integer', 'long', 'Long'):
        return '0'
    if t in ('boolean', 'Boolean'):
        return 'false'
    if typename.startswith('List') or typename.startswith('Collection'):
        inner = re.search(r'<(.+)>', typename)
        return '[' + (json_sample(inner.group(1), depth + 1) if inner and depth < 2 else '') + ']'
    if typename.startswith('Map') or t == 'Object':
        return '{}'
    cand = None
    if t in simple2fq:
        cand = classes[simple2fq[t][0]].node
    elif t in NESTED:
        cand = find_nested(NESTED[t][0])
    if cand is not None and depth < 2:
        if cand.comp:
            fields = [(c[2], c[1]) for c in cand.comp]
        else:
            fields = [(c.name, c.rtype) for c in cand.children if c.kind == 'field' and 'static' not in c.mods]
        if fields:
            return '{' + ', '.join('"%s": %s' % (n, json_sample(ty, depth + 1)) for n, ty in fields[:8]) + '}'
    return '{}'


def find_nested(path):
    parts = path.split('.')
    for i in range(len(parts)):
        fq = '.'.join(parts[:i + 1])
        if fq in classes:
            node = classes[fq].node
            for nm in parts[i + 1:]:
                nxt = None
                for c in node.children:
                    if c.name == nm:
                        nxt = c
                node = nxt
                if node is None:
                    return None
            return node
    return None


# ------------------------------------------------------------------ 렌더링: 소스 탭
BADGE_KIND = {'class': 'C', 'interface': 'I', 'enum': 'E', 'record': 'R', 'annotation': '@'}
member_count = [0]
all_tools = []   # 도구 카탈로그
all_endpoints = []


def fmt_doc(text):
    if not text:
        return ''
    return '<div class="doc">%s</div>' % esc(text)


def row(label, content, cls=''):
    if not content:
        return ''
    return '<div class="row %s"><span class="lbl">%s</span><div class="val">%s</div></div>' % (cls, label, content)


def render_usage(refs, own_rel, limit=6, verb='부릅니다'):
    if not refs:
        return ''
    ext = [r for r in refs if r[0] != own_rel]
    inn = [r for r in refs if r[0] == own_rel]
    out = []
    seen = set()
    for rel, ln, txt in ext:
        lab = caller_label(rel)
        if lab in seen:
            continue
        seen.add(lab)
        if len(out) < limit:
            out.append('<li><a class="xl" href="#%s">%s</a> <span class="ln">:%d</span> <code>%s</code></li>' % (cid(lab), esc(lab.replace('net.dstone.ai.', '')), ln, esc(short_text(txt, 110))))
    html_ = ''
    if out:
        more = len(seen) - len(out)
        html_ += '<ul class="uses">' + ''.join(out) + '</ul>'
        if more > 0:
            html_ += '<div class="note">그 밖에 %d개 클래스에서 더 씁니다.</div>' % more
    if inn:
        html_ += '<div class="note">같은 파일 안에서 %d곳에서 %s(예: %d번째 줄 <code>%s</code>).</div>' % (len(inn), verb, inn[0][1], esc(short_text(inn[0][2], 100)))
    return html_


def sample_from_refs(refs, own_rel):
    ext = [r for r in refs if r[0] != own_rel] or refs
    if not ext:
        return ''
    # 호출처럼 보이는 줄을 우선(대입·return 포함)
    best = ext[0]
    rel, ln, txt = best
    return '<pre class="code">// %s:%d\n%s</pre>' % (esc(caller_label(rel).replace('net.dstone.ai.', '')), ln, esc(short_text(txt, 180)))


def tool_yaml_sample(name, params):
    real = tool_use_wf.get(name)
    if real:
        # sm-workflow 우선
        real.sort(key=lambda x: (x[0] != 'sm-workflow', x[0]))
        wid, sid, sname = real[0]
        raw = step_raw.get(wid, {}).get(sid, '')
        if raw:
            return '<div class="note">실제 정의 파일에서 쓰는 모습 — <b>%s</b>의 <code>%s</code> (%s)</div><pre class="code">%s</pre>' % (esc(wid), esc(sid), esc(sname), esc(raw))
    lines = ['- id: step10', '  name: 10-%s' % name, '  type: TOOL', '  tool: %s' % name]
    if params:
        lines.append('  with:')
        for p in params:
            lines.append('    %s: ${state.%s}' % (p[2], p[2]))
    lines += ['  save: result', '  next: step11', '  onFailure: FAIL']
    return '<div class="note">TOOL step으로 쓸 때의 모양(인자 이름은 그대로, 값만 상황에 맞게 바꿉니다)</div><pre class="code">%s</pre>' % esc('\n'.join(lines))


def render_method(ci, cls_node, m, idx, cls_id, outer_anns, cls_doc_sum):
    member_count[0] += 1
    mid = '%s-m%d' % (cls_id, idx)
    body_doc, pdoc, rdoc, tdoc, _ = clean_doc(m.doc)
    anns = m.anns
    tool = ann_get(anns, 'Tool')
    mp = mapping_info(anns)
    params_txt = ', '.join('%s %s' % (p[1], p[2]) for p in m.params)
    kind = m.kind
    badges = []
    vis = 'public' if 'public' in m.mods else 'private' if 'private' in m.mods else 'protected' if 'protected' in m.mods else ('public' if cls_node.kind == 'interface' else 'pkg')
    if tool:
        badges.append('<span class="bd tool">Tool</span>')
    if mp:
        badges.append('<span class="bd http">%s %s</span>' % (mp[0], esc(mp[1])))
    if 'static' in m.mods:
        badges.append('<span class="bd">static</span>')
    if ann_get(anns, 'Override'):
        badges.append('<span class="bd">override</span>')
    if ann_get(anns, 'Scheduled', 'EventListener', 'PostConstruct', 'Bean'):
        a = ann_get(anns, 'Scheduled', 'EventListener', 'PostConstruct', 'Bean')[0]
        badges.append('<span class="bd">@%s</span>' % a)
    if kind == 'ctor':
        badges.append('<span class="bd">생성자</span>')
    if ann_get(anns, 'ReplaySafe'):
        badges.append('<span class="bd">ReplaySafe</span>')
    # 설명
    tool_desc = string_literals(ann_str(tool[1], 'description') if False else '') if tool else ''
    if tool:
        # description = "..." + "..." 전체
        mm = re.search(r'description\s*=\s*(.*)$', tool[1], re.S)
        if mm:
            parts = split_top(mm.group(1))
            tool_desc = string_literals(parts[0]) if parts else ''
    summary_doc = doc_summary(body_doc) or (doc_summary(tool_desc) if tool_desc else '')
    guessed = False
    if not summary_doc and (cls_node.name + '.' + m.name) in METHOD_DESC:
        summary_doc = METHOD_DESC[cls_node.name + '.' + m.name]
    if not summary_doc:
        summary_doc = guess_method_desc(m.name, m.rtype, kind == 'ctor', cls_node.name)
        guessed = True
    sig = '%s(%s)' % (m.name, params_txt)
    summ = ('<span class="nm">%s</span><span class="rt"> → %s</span>' % (esc(sig), esc(m.rtype))) if m.rtype and kind != 'ctor' else '<span class="nm">%s</span>' % esc(sig)
    refs = []
    kk = 'ctor' if kind == 'ctor' else 'method'
    if vis != 'private' or True:
        refs = find_refs(ci, m, kk)
    # 파라미터 표
    prow = ''
    if m.params:
        trs = []
        for panns, ptype, pname in m.params:
            d = pdoc.get(pname, '')
            tp = ann_get(panns, 'ToolParam')
            req = ''
            if tp:
                dd = re.search(r'description\s*=\s*(.*)$', tp[1], re.S)
                if dd:
                    parts = split_top(dd.group(1))
                    d = d or (string_literals(parts[0]) if parts else '')
                if re.search(r'required\s*=\s*false', tp[1]):
                    req = '선택'
                else:
                    req = '필수'
            rb = ann_get(panns, 'RequestBody')
            pv = ann_get(panns, 'PathVariable')
            rp = ann_get(panns, 'RequestParam')
            if rb:
                req = '본문(JSON)'
            elif pv:
                req = '경로 변수'
            elif rp:
                req = '쿼리 파라미터'
            trs.append('<tr><td><code>%s</code></td><td><code>%s</code></td><td>%s</td><td>%s</td></tr>' % (esc(pname), esc(ptype), esc(req), esc(d)))
        prow = '<table class="pt"><tr><th>이름</th><th>타입</th><th>구분</th><th>설명</th></tr>%s</table>' % ''.join(trs)
    body = []
    body.append(row('한 줄 설명', esc(summary_doc) + (' <span class="guess">이름·구조로 짐작한 설명</span>' if guessed else '')))
    if body_doc and len(body_doc) > len(summary_doc) + 5:
        body.append(row('자세한 설명', fmt_doc(body_doc)))
    if tool_desc:
        body.append(row('LLM에게 보이는 Tool 설명', fmt_doc(tool_desc), 'toolrow'))
    body.append(row('서명', '<code>%s %s %s(%s)%s</code>' % (esc(' '.join(m.mods)), esc(m.rtype), esc(m.name), esc(params_txt), (' throws ' + esc(m.throws)) if m.throws else '')))
    body.append(row('입력', prow))
    ret = rdoc or ''
    if m.rtype and m.rtype != 'void' and kind != 'ctor':
        body.append(row('반환', '<code>%s</code> %s' % (esc(m.rtype), esc(ret))))
    if tdoc:
        body.append(row('예외', '<br>'.join('<code>%s</code> %s' % (esc(a), esc(b)) for a, b in tdoc)))
    # 업무에서의 의미
    biz = ''
    if tool:
        users = []
        for wid, sid, sname in tool_use_wf.get(m.name, []):
            users.append('<span class="chip">%s · %s %s</span>' % (esc(wid), esc(sid), esc(sname)))
        agu = ['<span class="chip">%s</span>' % esc(a) for a in tool_use_ag.get(m.name, [])]
        biz = 'Agent가 일을 하다가 직접 부르거나, Workflow의 TOOL step이 LLM 없이 직접 부르는 도구입니다.'
        if users:
            biz += '<br>TOOL step으로 쓰는 곳: ' + ' '.join(users[:8]) + (' 외 %d곳' % (len(users) - 8) if len(users) > 8 else '')
        if agu:
            biz += '<br>Agent가 쓸 수 있게 허용한 곳(tools.allowed): ' + ' '.join(agu)
        if not users and not agu:
            biz += '<br>지금 정의 파일에서 이름을 지정해 쓰는 곳은 없습니다(<code>tools.allowed: ["*"]</code>인 Agent는 모두 쓸 수 있습니다).'
        if ann_get(anns, 'ReplaySafe'):
            biz += '<br>@ReplaySafe — 파일 밖(DB·프로세스·외부 서버)을 바꾸지 않아 step 재현 시험에서 다시 실행해도 안전합니다.'
        all_tools.append((m.name, ci.fqcn, cls_node, m, summary_doc, mid))
    elif mp:
        full = ((outer_anns.get('prefix', '') + '/' + mp[1].lstrip('/')).replace('//', '/')).rstrip('/') or '/'
        biz = '화면이나 외부 시스템이 <code>%s %s</code> 로 부르는 진입점입니다.' % (esc(mp[0]), esc(full))
        all_endpoints.append((mp[0], full, ci.fqcn, m, summary_doc, mid))
    else:
        biz = esc(cls_doc_sum) if cls_doc_sum else ''
        if biz:
            biz = '<code>%s</code> 클래스의 역할(“%s”)을 이루는 한 부분입니다.' % (esc(cls_node.name), biz)
    body.append(row('업무에서의 의미', biz))
    # 쓰이는 곳
    if refs:
        body.append(row('쓰이는 곳', render_usage(refs, ci.rel)))
    else:
        why = ''
        if ann_get(anns, 'Override'):
            why = '상위 타입(인터페이스·부모 클래스)이 부르는 메소드라 직접 호출하는 줄이 없습니다.'
        elif tool:
            why = '프레임워크가 Tool 이름으로 호출합니다. 위의 “업무에서의 의미”에서 쓰는 곳을 보세요.'
        elif mp:
            why = '브라우저·외부 시스템이 HTTP로 호출합니다.'
        elif ann_get(anns, 'Bean', 'PostConstruct', 'EventListener', 'Scheduled'):
            why = '스프링이 알아서 호출합니다.'
        elif m.name == 'main':
            why = '프로그램 시작점입니다.'
        else:
            why = '다른 소스에서 직접 부르는 곳을 찾지 못했습니다(리플렉션·스프링 콜백, 또는 아직 쓰이지 않는 메소드일 수 있습니다).'
        body.append(row('쓰이는 곳', '<span class="note">%s</span>' % esc(why)))
    # 샘플
    sample = ''
    if tool:
        sample = tool_yaml_sample(m.name, m.params)
    elif mp:
        full = ((outer_anns.get('prefix', '') + '/' + mp[1].lstrip('/')).replace('//', '/')).rstrip('/') or '/'
        meth = mp[0] if mp[0] != 'ANY' else 'GET'
        cmd = "curl -X %s 'http://localhost:8081%s'" % (meth, full)
        body_param = [p for p in m.params if ann_get(p[0], 'RequestBody')]
        cmd += " \\\n  -H 'X-API-Key: <키>'"
        if body_param:
            cmd += " \\\n  -H 'Content-Type: application/json' \\\n  -d '%s'" % json_sample(body_param[0][1])
        sample = '<div class="note">호출 예(인증을 켠 경우 X-API-Key가 필요합니다. 화면에서는 로그인 세션으로 부릅니다)</div><pre class="code">%s</pre>' % esc(cmd)
    elif refs:
        sample = sample_from_refs(refs, ci.rel)
    body.append(row('사용 샘플', sample))
    body.append('<div class="src">%s:%d</div>' % (esc('src/main/java/' + ci.rel), m.line))
    ds = ' '.join([m.name, summary_doc, tool_desc[:80]]).lower()
    return ('<details class="m %s" id="%s" data-s="%s"><summary>%s%s<span class="sum">%s</span></summary><div class="mbody">%s</div></details>'
            % (vis, mid, esc(ds), ''.join(badges), summ, esc(summary_doc if len(summary_doc) < 110 else summary_doc[:108] + '…'), ''.join(body)))


def render_field(ci, cls_node, f, idx, cls_id, cls_doc_sum):
    member_count[0] += 1
    fid = '%s-f%d' % (cls_id, idx)
    body_doc, _, _, _, _ = clean_doc(f.doc)
    summary_doc = doc_summary(body_doc)
    guessed = False
    if not summary_doc:
        summary_doc = guess_field_desc(f.name, f.rtype, f.kind == 'const' and f.mods == ['enum 상수'], cls_node.name)
        guessed = True
    refs = find_refs(ci, f, 'field')
    vis = 'private' if 'private' in f.mods else 'public'
    kindlabel = 'enum 상수' if f.mods == ['enum 상수'] else ('상수' if f.kind == 'const' else '필드')
    badges = '<span class="bd">%s</span>' % kindlabel
    aut = ann_get(f.anns, 'Autowired', 'Value', 'Resource')
    if aut:
        badges += '<span class="bd">@%s</span>' % aut[0]
    sig = ('%s %s' % (f.rtype, f.name)).strip()
    body = [row('한 줄 설명', esc(summary_doc) + (' <span class="guess">이름·구조로 짐작한 설명</span>' if guessed else ''))]
    if body_doc and len(body_doc) > len(summary_doc) + 5:
        body.append(row('자세한 설명', fmt_doc(body_doc)))
    if f.mods != ['enum 상수']:
        body.append(row('선언', '<code>%s %s</code>' % (esc(' '.join(f.mods)), esc(sig))))
    if f.init:
        label = '값' if f.kind == 'const' else '초기값'
        if f.mods == ['enum 상수']:
            label = '생성 인자'
        body.append(row(label, '<code>%s</code>' % esc(short_text(f.init, 240))))
    if aut and aut[0] == 'Autowired':
        body.append(row('업무에서의 의미', '스프링이 <code>%s</code> 객체를 알아서 넣어 주는 협력 객체입니다. 이 클래스는 그 객체의 기능을 빌려 일합니다.' % esc(f.rtype)))
    elif aut and aut[0] == 'Value':
        body.append(row('업무에서의 의미', '설정 파일(application.yml)의 값 <code>%s</code>을(를) 읽어 담는 설정 필드입니다.' % esc(short_text(aut[1], 80))))
    elif f.kind == 'const' and f.mods != ['enum 상수']:
        body.append(row('업무에서의 의미', '코드 여러 곳에서 같은 값을 쓰려고 이름을 붙여 둔 상수입니다. 값을 바꿀 때 이 한 곳만 고치면 됩니다.'))
    elif f.mods == ['enum 상수']:
        body.append(row('업무에서의 의미', '<code>%s</code>가 가질 수 있는 값 가운데 하나입니다. 값은 코드에서 문자열 대신 이 이름으로 비교합니다.' % esc(cls_node.name)))
    else:
        body.append(row('업무에서의 의미', '<code>%s</code> 객체의 상태를 담는 값입니다.' % esc(cls_node.name)))
    if refs:
        body.append(row('쓰이는 곳', render_usage(refs, ci.rel, 4, '읽거나 씁니다')))
        body.append(row('사용 샘플', sample_from_refs(refs, ci.rel)))
    else:
        body.append(row('쓰이는 곳', '<span class="note">이 값을 읽는 다른 줄을 찾지 못했습니다(직렬화·리플렉션으로 읽거나 아직 쓰지 않는 값일 수 있습니다).</span>'))
    body.append('<div class="src">%s:%d</div>' % (esc('src/main/java/' + ci.rel), f.line))
    return ('<details class="m f %s" id="%s" data-s="%s"><summary>%s<span class="nm">%s</span><span class="sum">%s</span></summary><div class="mbody">%s</div></details>'
            % (vis, fid, esc((f.name + ' ' + summary_doc).lower()), badges, esc(sig), esc(short_text(summary_doc, 110)), ''.join(body)))


def render_class(ci, node, path, depth=0, parent_prefix=''):
    """path: fqcn(점 표기). 클래스 하나를 details로."""
    cls_id = cid(path)
    doc_text, _, _, _, _ = clean_doc(node.doc)
    summ = doc_summary(doc_text)
    guessed = False
    if not summ:
        summ = guess_class_desc(node.name, node.kind, node.extends, node.implements)
        guessed = True
    anns = node.anns
    prefix = ''
    rm = ann_get(anns, 'RequestMapping')
    if rm:
        prefix = ann_str(rm[1], 'value') or ann_str(rm[1], 'path') or ann_str(rm[1])
    outer = {'prefix': prefix}
    badges = '<span class="kd k%s">%s</span>' % (node.kind[0], KIND_KO.get(node.kind, node.kind))
    for a, args in anns:
        if a in ('Component', 'Service', 'RestController', 'Controller', 'Configuration', 'AiTool', 'Repository', 'ControllerAdvice', 'RestControllerAdvice'):
            badges += '<span class="bd stereo">@%s</span>' % a
    if 'abstract' in node.mods:
        badges += '<span class="bd">abstract</span>'
    members_f = [c for c in node.children if c.kind in ('field', 'const')]
    ctors = [c for c in node.children if c.kind == 'ctor']
    methods = [c for c in node.children if c.kind == 'method']
    nested = [c for c in node.children if c.kind in ('class', 'interface', 'enum', 'record', 'annotation')]
    body = []
    body.append(row('한 줄 설명', esc(summ) + (' <span class="guess">이름·구조로 짐작한 설명</span>' if guessed else '')))
    if doc_text and len(doc_text) > len(summ) + 5:
        body.append(row('자세한 설명', fmt_doc(doc_text)))
    ext = []
    if node.extends:
        ext.append('상속: <code>%s</code>' % esc(node.extends))
    if node.implements:
        ext.append('구현: <code>%s</code>' % esc(node.implements))
    if node.comp:
        ext.append('레코드 구성 요소: ' + ', '.join('<code>%s %s</code>' % (esc(c[1]), esc(c[2])) for c in node.comp))
    if ext:
        body.append(row('구조', '<br>'.join(ext)))
    # 이 클래스를 쓰는 곳
    users = []
    nm = node.name
    for rel, fi in files.items():
        if rel == ci.rel:
            continue
        if nm in fi['words'] and (fi['pkg'] != ci.pkg or True):
            users.append(rel)
    if depth == 0:
        if users:
            body.append(row('이 클래스를 쓰는 곳', ' '.join('<a class="chip lnk" href="#%s">%s</a>' % (cid(caller_label(r)), esc(files[r]['top'])) for r in users[:14]) + (' <span class="note">외 %d개</span>' % (len(users) - 14) if len(users) > 14 else '')))
        else:
            body.append(row('이 클래스를 쓰는 곳', '<span class="note">다른 소스에서 이름으로 직접 쓰는 곳이 없습니다(스프링이 만들어 넣거나 URL·설정으로만 쓰입니다).</span>'))
        body.append('<div class="src">%s (%d줄)</div>' % (esc('src/main/java/' + ci.rel), len(files[ci.rel]['src_lines'])))
    # 멤버 묶음
    idx = [0]

    def group(title, items, fn, open_=False):
        if not items:
            return ''
        parts = []
        for it in items:
            idx[0] += 1
            parts.append(fn(it, idx[0]))
        return '<details class="grp"%s><summary>%s <span class="cnt">%d</span></summary><div class="gbody">%s</div></details>' % (' open' if open_ else '', title, len(items), ''.join(parts))

    body.append(group('필드·상수', members_f, lambda f, i: render_field(ci, node, f, i, cls_id, summ)))
    body.append(group('생성자', ctors, lambda m, i: render_method(ci, node, m, i, cls_id, outer, summ)))

    def vis_of(m):
        if 'private' in m.mods:
            return 2
        if 'protected' in m.mods:
            return 1
        return 0

    pub = [m for m in methods if vis_of(m) == 0]
    prot = [m for m in methods if vis_of(m) == 1]
    priv = [m for m in methods if vis_of(m) == 2]
    body.append(group('공개 메소드', pub, lambda m, i: render_method(ci, node, m, i, cls_id, outer, summ), True))
    body.append(group('보호 메소드', prot, lambda m, i: render_method(ci, node, m, i, cls_id, outer, summ)))
    body.append(group('내부(private) 메소드', priv, lambda m, i: render_method(ci, node, m, i, cls_id, outer, summ)))
    if nested:
        inner = ''.join(render_class(ci, c, path + '.' + c.name, depth + 1) for c in nested)
        body.append('<details class="grp" open><summary>안에 든 타입 <span class="cnt">%d</span></summary><div class="gbody">%s</div></details>' % (len(nested), inner))
    cnt = len(members_f) + len(ctors) + len(methods)
    return ('<details class="c" id="%s" data-s="%s"><summary>%s<span class="nm">%s</span><span class="sum">%s</span><span class="cnt">%d</span></summary><div class="cbody">%s</div></details>'
            % (cls_id, esc((node.name + ' ' + summ).lower()), badges, esc(node.name), esc(short_text(summ, 120)), cnt, ''.join(body)))


def build_tree():
    # 패키지 트리
    base = 'net.dstone.ai'
    tree = {}
    for fq, ci in classes.items():
        rel_pkg = ci.pkg[len(base):].lstrip('.')
        parts = rel_pkg.split('.') if rel_pkg else []
        cur = tree
        for p in parts:
            cur = cur.setdefault(p, {})
        cur.setdefault('__classes__', []).append(fq)
    pcount = [0]

    def count_classes(t):
        return len(t.get('__classes__', [])) + sum(count_classes(v) for k, v in t.items() if k != '__classes__')

    def render_pkg(name, t, prefix):
        full = (prefix + '.' + name) if prefix else name
        desc = PKG_DESC.get(full, '')
        kids = ''.join(render_pkg(k, v, full) for k, v in sorted(t.items()) if k != '__classes__')
        cls = ''.join(render_class(classes[fq], classes[fq].node, fq) for fq in sorted(t.get('__classes__', []), key=lambda x: x.split('.')[-1]))
        n = count_classes(t)
        title = full if full else '(루트)'
        return ('<details class="p" data-s="%s"><summary><span class="pk">패키지</span><span class="nm">%s</span><span class="sum">%s</span><span class="cnt">%d</span></summary>'
                '<div class="pbody">%s%s%s</div></details>'
                % (esc((full + ' ' + desc).lower()), esc(title), esc(desc), n, ('<div class="pdesc">%s</div>' % esc(desc)) if desc else '', kids, cls))

    root_cls = ''.join(render_class(classes[fq], classes[fq].node, fq) for fq in sorted(tree.get('__classes__', [])))
    top = ''.join(render_pkg(k, v, '') for k, v in sorted(tree.items()) if k != '__classes__')
    return root_cls + top


# ------------------------------------------------------------------ 그림(mermaid → PNG)
import hashlib
import base64
import struct
import subprocess
GEN_DIR = os.path.dirname(os.path.abspath(__file__))
IMG_DIR = os.path.join(GEN_DIR, 'img')
MERMAID = {}


def mermaid_token(m):
    code = html.unescape(m.group(1)).strip() + '\n'
    key = hashlib.sha1(code.encode('utf-8')).hexdigest()[:16]
    MERMAID[key] = code
    return '@@MERMAID:%s@@' % key


def png_size(data):
    w, h = struct.unpack('>II', data[16:24])
    return w, h


def embed_mermaid(out):
    os.makedirs(IMG_DIR, exist_ok=True)
    lst = os.path.join(GEN_DIR, 'mermaid-list.json')
    with open(lst, 'w', encoding='utf-8') as f:
        json.dump([{'id': k, 'code': v} for k, v in MERMAID.items()], f, ensure_ascii=False)
    r = subprocess.run(['node', os.path.join(GEN_DIR, 'render.js'), lst, IMG_DIR], capture_output=True, text=True,
                       env=dict(os.environ, NODE_PATH='/opt/playwright-mcp/node_modules'))
    print(r.stdout.strip(), r.stderr.strip()[-500:])
    for key, code in MERMAID.items():
        p = os.path.join(IMG_DIR, key + '.png')
        src = '<details class="mmsrc"><summary>그림 원문(mermaid)</summary><pre><code>%s</code></pre></details>' % esc(code)
        if not os.path.exists(p):
            fig = '<div class="note">그림을 만들지 못해 원문만 둡니다.</div>' + src
        else:
            data = open(p, 'rb').read()
            w, h = png_size(data)
            fig = ('<figure class="diagram"><img alt="그림" loading="lazy" width="%d" height="%d" src="data:image/png;base64,%s"><div class="hint">그림을 누르면 원래 크기로 보거나 다시 맞춥니다.</div>%s</figure>'
                   % (w // 2, h // 2, base64.b64encode(data).decode('ascii'), src))
        out = out.replace('@@MERMAID:%s@@' % key, fig)
    return out


# ------------------------------------------------------------------ 업무 탭
def md_to_html(md_text):
    def fix_fences(t):
        # mermaid 는 원문 코드로
        return t
    h = markdown.markdown(md_text, extensions=['tables', 'fenced_code', 'sane_lists'])
    h = re.sub(r'<pre><code class="language-mermaid">(.*?)</code></pre>', mermaid_token, h, flags=re.S)
    h = re.sub(r'<a href="([^"#][^"]*?\.md[^"]*)">(.*?)</a>', r'<span class="mdlink" title="\1">\2</span>', h)
    h = re.sub(r'<a href="#[^"]*">(.*?)</a>', r'\1', h)
    return h


def split_md(md_text, level):
    """코드 펜스를 존중해 '#'*level 제목 기준으로 [(제목, 본문)] 쪼개기. 첫 제목 앞 내용은 ('', 본문)."""
    out = []
    cur_title = ''
    cur = []
    infence = False
    pat = re.compile(r'^' + '#' * level + r'\s+(.*)$')
    for ln in md_text.split('\n'):
        if ln.strip().startswith('```'):
            infence = not infence
        m = None if infence else pat.match(ln)
        if m:
            out.append((cur_title, '\n'.join(cur)))
            cur_title = m.group(1).strip()
            cur = []
        else:
            cur.append(ln)
    out.append((cur_title, '\n'.join(cur)))
    return out


def md_tree(md_text, level, max_level=4, open_first=False):
    parts = split_md(md_text, level)
    html_ = ''
    for i, (title, body) in enumerate(parts):
        if i == 0 and not title:
            if body.strip():
                html_ += '<div class="md">%s</div>' % md_to_html(body) if level >= max_level else ''
            if level < max_level:
                html_ += md_tree_intro(body)
            continue
        inner = md_tree(body, level + 1, max_level) if level < max_level else '<div class="md">%s</div>' % md_to_html(body)
        html_ += '<details class="s l%d" data-s="%s"><summary><span class="nm">%s</span></summary><div class="sbody">%s</div></details>' % (level, esc(title.lower()), esc(title), inner)
    return html_


def md_tree_intro(body):
    pre = split_md(body, 99)
    return ''


def md_section_tree(md_text, level, max_level):
    parts = split_md(md_text, level)
    out = ''
    for i, (title, body) in enumerate(parts):
        if i == 0 and not title:
            if body.strip():
                out += '<div class="md">%s</div>' % md_to_html(body)
            continue
        if level < max_level:
            inner = md_section_tree(body, level + 1, max_level)
        else:
            inner = '<div class="md">%s</div>' % md_to_html(body)
        out += '<details class="s l%d" data-s="%s"><summary><span class="nm">%s</span></summary><div class="sbody">%s</div></details>' % (level, esc(title.lower()), esc(title), inner)
    return out


def feature_table():
    rows = []
    for title, when, how, cls_list, extra in FEATURES:
        links = []
        for c in cls_list:
            fq = None
            for k in classes:
                if k.endswith('.' + c) or k == c:
                    fq = k
                    break
            if fq is None:
                print('WARN: feature class not found', c)
                continue
            links.append('<a class="chip lnk" href="#%s">%s</a>' % (cid(fq), esc(c)))
        rows.append('<tr><td><b>%s</b></td><td>%s</td><td>%s</td><td>%s</td><td>%s</td></tr>' % (esc(title), esc(when), how, ' '.join(links), extra))
    return '<table class="ft"><tr><th>업무 기능</th><th>언제 쓰나</th><th>어떻게 동작하나</th><th>핵심 클래스(눌러서 소스 보기)</th><th>관련 API·설정</th></tr>%s</table>' % ''.join(rows)


def tool_catalog():
    byclass = {}
    for name, fq, cn, m, summ, mid in all_tools:
        byclass.setdefault(fq, []).append((name, m, summ, mid))
    parts = []
    for fq in sorted(byclass, key=lambda x: x.split('.')[-1]):
        trs = ''
        for name, m, summ, mid in byclass[fq]:
            users = len(tool_use_wf.get(name, []))
            plist = ', '.join(('%s' % p[2]) for p in m.params) or '(없음)'
            trs += '<tr><td><a class="xl" href="#%s"><code>%s</code></a></td><td>%s</td><td><code>%s</code></td><td>%s</td></tr>' % (mid, esc(name), esc(short_text(summ, 150)), esc(plist), ('step %d곳' % users) if users else '')
        parts.append('<details class="s l3" data-s="%s"><summary><span class="nm">%s</span><span class="cnt">%d</span></summary><div class="sbody"><table class="ft"><tr><th>Tool 이름</th><th>하는 일</th><th>인자</th><th>TOOL step으로 쓰는 곳</th></tr>%s</table></div></details>'
                     % (esc(fq.lower()), esc(fq.split('.')[-1] + ' (' + fq.replace('net.dstone.ai.', '').rsplit('.', 1)[0] + ')'), len(byclass[fq]), trs))
    return ''.join(parts)


def endpoint_catalog():
    trs = ''
    for meth, path, fq, m, summ, mid in all_endpoints:
        trs += '<tr><td><span class="bd http">%s</span></td><td><code>%s</code></td><td>%s</td><td><a class="xl" href="#%s">%s.%s</a></td></tr>' % (meth, esc(path), esc(short_text(summ, 130)), mid, esc(fq.split('.')[-1]), esc(m.name))
    return '<table class="ft"><tr><th>방식</th><th>주소</th><th>하는 일</th><th>소스</th></tr>%s</table>' % trs


# ------------------------------------------------------------------ sm-workflow
def step_order_key(s):
    m = re.match(r'(\d+)', s.get('name', ''))
    return int(m.group(1)) if m else 999


def narrative_map():
    txt = open('/app/dstone/docs/09.dstone-ai-engine-sm-workflow.md', encoding='utf-8').read()
    secs = {}
    cur_ids = None
    buf = []
    infence = False
    for ln in txt.split('\n'):
        if ln.strip().startswith('```'):
            infence = not infence
        if not infence and re.match(r'^#{2,4}\s', ln):
            if cur_ids:
                body = '\n'.join(buf).strip()
                for i in cur_ids:
                    secs[i] = body
            m = re.match(r'^####\s+(.*)$', ln)
            cur_ids = re.findall(r'\bstep\d+\b', m.group(1)) if m else None
            buf = []
        else:
            buf.append(ln)
    if cur_ids:
        for i in cur_ids:
            secs[i] = '\n'.join(buf).strip()
    # 맨 앞의 항목표는 위에서 직접 생성하므로 뺀다
    for k, v in list(secs.items()):
        v = re.sub(r'^\s*\|\s*항목\s*\|.*?\n\n', '', v + '\n\n', count=1, flags=re.S) if v.lstrip().startswith('|') else v
        secs[k] = v.strip()
    return secs


TOOL_DESC = {}
for name, fq, cn, m, summ, mid in all_tools:
    TOOL_DESC[name] = (summ, fq, mid)


def val_text(v):
    if isinstance(v, (dict, list)):
        return yaml.safe_dump(v, allow_unicode=True, default_flow_style=False, sort_keys=False).strip()
    return str(v)


def render_step(wid, s, steps_by_id, incoming, state_desc, narr):
    sid = s['id']
    typ = s.get('type')
    target = s.get('tool') if typ == 'TOOL' else s.get('agent') if typ == 'AGENT' else s.get('supervisor') or s.get('agent') or ''
    # 한 줄 요약
    what = ''
    if typ == 'TOOL':
        td = TOOL_DESC.get(s.get('tool'))
        what = ('Java Tool <code>%s</code>을(를) LLM 없이 직접 실행합니다. ' % esc(s.get('tool'))) + (esc(short_text(td[0], 200)) if td else '')
    elif typ == 'AGENT':
        a = agents.get(s.get('agent'))
        what = 'LLM Agent <code>%s</code>에게 일을 맡깁니다. ' % esc(s.get('agent')) + (esc(short_text(str(a['fm'].get('description', '')), 220)) if a else '')
    elif typ == 'APPROVAL':
        ap = s.get('approval') or {}
        what = '사람의 결정을 기다리는 승인 지점입니다(담당 역할: <b>%s</b>). ' % esc(ap.get('approverRole', '')) + esc(short_text(str(ap.get('artifact', '')), 200))
    elif typ == 'SUPERVISOR':
        what = '여러 Agent 가운데 다음에 일할 Agent를 감독자가 고릅니다.'
    elif typ == 'ROUTER':
        what = '입력을 보고 갈 길을 하나 고르는 분류 step입니다.'
    rows = [row('하는 일', what)]
    if s.get('with'):
        rows.append(row('받는 값(with)', '<pre class="code">%s</pre>' % esc(val_text(s['with']))))
    if s.get('save'):
        sd = state_desc.get(s['save'], '')
        rows.append(row('결과 저장(save)', '<code>state.%s</code>%s' % (esc(s['save']), (' — ' + esc(sd)) if sd else '')))
    if s.get('saveError'):
        sd = state_desc.get(s['saveError'], '')
        rows.append(row('실패 내용 저장(saveError)', '<code>state.%s</code>%s' % (esc(s['saveError']), (' — ' + esc(sd)) if sd else '')))

    def link(t):
        if t in steps_by_id:
            st = steps_by_id[t]
            return '<a class="xl" href="#w-%s-%s">%s %s</a>' % (wid, t, esc(t), esc(st.get('name', '')))
        return '<code>%s</code>' % esc(t)

    if s.get('next'):
        rows.append(row('다음(next)', link(s['next'])))
    if s.get('routes'):
        trs = ''.join('<tr><td><code>%s</code></td><td>%s</td></tr>' % (esc(k), link(v)) for k, v in s['routes'].items())
        rows.append(row('갈림길(routes)', '<table class="pt"><tr><th>고른 값</th><th>가는 곳</th></tr>%s</table>' % trs))
    if s.get('onFailure'):
        rows.append(row('실패하면(onFailure)', link(s['onFailure'])))
    if s.get('limit'):
        lm = s['limit']
        rows.append(row('횟수 한도(limit)', '<code>%s</code>번까지(기준 <code>%s</code>). 넘으면 실행하지 않고 %s로 갑니다.' % (esc(lm.get('max')), esc(lm.get('scope', '')), link(lm.get('over', '')))))
    ap = s.get('approval')
    if ap:
        if ap.get('hints'):
            rows.append(row('선택지 안내(hints)', '<table class="pt"><tr><th>선택지</th><th>뜻</th></tr>%s</table>' % ''.join('<tr><td><code>%s</code></td><td>%s</td></tr>' % (esc(k), esc(v)) for k, v in ap['hints'].items())))
        if ap.get('notes'):
            rows.append(row('승인 화면에 보이는 참고(notes)', '<pre class="code">%s</pre>' % esc(val_text(ap['notes']))))
        for k in ('deliverable', 'links'):
            if ap.get(k):
                rows.append(row('승인 화면의 ' + k, '<pre class="code">%s</pre>' % esc(val_text(ap[k]))))
    inc = incoming.get(sid, [])
    if inc:
        rows.append(row('이 step으로 오는 곳', ' '.join('<a class="chip lnk" href="#w-%s-%s">%s</a>' % (wid, i, esc(i + ' ' + steps_by_id[i].get('name', ''))) for i in inc)))
    n = narr.get(sid)
    if n:
        rows.append(row('기존 해설서의 설명', '<div class="md">%s</div><div class="note">docs/09.dstone-ai-engine-sm-workflow.md에서 옮긴 글입니다. 판마다 번호·세부가 다를 수 있어 위 표(정의 파일 기준)가 우선입니다.</div>' % md_to_html(n)))
    raw = step_raw.get(wid, {}).get(sid)
    if raw:
        rows.append(row('정의 파일 원문', '<details class="raw"><summary>YAML 보기</summary><pre class="code">%s</pre></details>' % esc(raw)))
    badge = '<span class="bd st-%s">%s</span>' % (typ, typ)
    ds = (sid + ' ' + s.get('name', '') + ' ' + str(target)).lower()
    return ('<details class="m stp" id="w-%s-%s" data-s="%s"><summary>%s<span class="nm">%s</span><span class="sum">%s</span></summary><div class="mbody">%s</div></details>'
            % (wid, sid, esc(ds), badge, esc(sid + ' · ' + s.get('name', '')), esc(re.sub(r'<[^>]+>', '', what)[:100]), ''.join(rows)))


def render_workflow(wid, group_json=None, narr=None, open_=False):
    w = workflows[wid]
    d = w['d']
    steps = d.get('steps') or []
    steps_by_id = {s['id']: s for s in steps}
    incoming = {}
    for s in steps:
        tg = []
        if s.get('next'):
            tg.append(s['next'])
        tg += list((s.get('routes') or {}).values())
        if s.get('onFailure'):
            tg.append(s['onFailure'])
        if s.get('limit') and s['limit'].get('over'):
            tg.append(s['limit']['over'])
        for t in set(tg):
            incoming.setdefault(t, []).append(s['id'])
    state_desc = d.get('state') or {}
    narr = narr or {}
    head = []
    head.append(row('설명', fmt_doc(str(d.get('description', '')))))
    head.append(row('버전·설정', '버전 <code>%s</code> · settings <code>%s</code>' % (esc(d.get('version', '')), esc(json.dumps(d.get('settings', {}), ensure_ascii=False)))))
    head.append(row('입력', '<code>%s</code>' % esc(str(d.get('input', '')))))
    cnt = {}
    for s in steps:
        cnt[s['type']] = cnt.get(s['type'], 0) + 1
    head.append(row('step 구성', ' '.join('<span class="bd st-%s">%s %d</span>' % (k, k, v) for k, v in cnt.items()) + ' 합계 %d' % len(steps)))
    body = ''.join(head)
    if group_json:
        placed = set()
        for g in group_json:
            ss = [steps_by_id[i] for i in g['steps'] if i in steps_by_id]
            ss.sort(key=step_order_key)
            placed.update(s['id'] for s in ss)
            body += '<details class="s l3" data-s="%s"><summary><span class="grpc g-%s"></span><span class="nm">구간 · %s</span><span class="cnt">%d</span></summary><div class="sbody">%s</div></details>' % (
                esc(g['title']), esc(g.get('color', 'gray')), esc(g['title']), len(ss), ''.join(render_step(wid, s, steps_by_id, incoming, state_desc, narr) for s in ss))
        rest = [s for s in steps if s['id'] not in placed]
        if rest:
            body += '<details class="s l3"><summary><span class="nm">구간에 속하지 않은 step</span><span class="cnt">%d</span></summary><div class="sbody">%s</div></details>' % (len(rest), ''.join(render_step(wid, s, steps_by_id, incoming, state_desc, narr) for s in rest))
    else:
        ss = sorted(steps, key=step_order_key) if False else steps
        body += '<div class="sbody">%s</div>' % ''.join(render_step(wid, s, steps_by_id, incoming, state_desc, narr) for s in ss)
    # state 사전
    if state_desc:
        trs = ''.join('<tr><td><code>%s</code></td><td>%s</td></tr>' % (esc(k), esc(v)) for k, v in state_desc.items())
        body += '<details class="s l3"><summary><span class="nm">state 사전 — 단계 사이에 오가는 값 %d개</span></summary><div class="sbody"><table class="ft"><tr><th>이름</th><th>들어 있는 것</th></tr>%s</table></div></details>' % (len(state_desc), trs)
    return ('<details class="s l2 wf" id="w-%s" data-s="%s"%s><summary><span class="nm">%s</span><span class="cnt">%d</span></summary><div class="sbody">%s</div></details>'
            % (wid, esc(wid.lower()), ' open' if open_ else '', esc(wid), len(steps), body))


def header_comment(wid):
    raw = workflows[wid]['raw']
    lines = []
    for ln in raw.split('\n'):
        if ln.startswith('id:'):
            break
        if ln.startswith('#####'):
            continue
        lines.append(re.sub(r'^#\s?', '', ln))
    return '\n'.join(lines).strip()


def agent_cards():
    # 어디서 쓰는지
    used = {}
    for wid, w in workflows.items():
        for s in w['d'].get('steps', []) or []:
            if s.get('agent'):
                used.setdefault(s['agent'], []).append((wid, s['id'], s.get('name', '')))
    out = ''
    groups = {}
    for aid, a in agents.items():
        grp = a['path'].split('/')[3] if len(a['path'].split('/')) > 3 else ''
        groups.setdefault(grp, []).append(aid)
    for grp in sorted(groups):
        cards = ''
        for aid in sorted(groups[grp]):
            a = agents[aid]
            fm = a['fm']
            rows = [row('하는 일', esc(str(fm.get('description', ''))))]
            rows.append(row('버전·파일', '<code>%s</code> · <code>%s</code>' % (esc(fm.get('version', '')), esc(a['path']))))
            if aid in used:
                rows.append(row('쓰는 step', ' '.join('<a class="chip lnk" href="#w-%s-%s">%s %s</a>' % (wid, sid, esc(sid), esc(nm)) for wid, sid, nm in used[aid])))
            else:
                rows.append(row('쓰는 step', '<span class="note">정의된 Workflow의 step에서는 쓰지 않습니다(채팅 API나 다른 Agent가 부릅니다).</span>'))
            if fm.get('model'):
                rows.append(row('모델 설정', '<code>%s</code>' % esc(json.dumps(fm['model'], ensure_ascii=False))))
            if fm.get('input'):
                rows.append(row('입력(input)', '<pre class="code">%s</pre>' % esc(val_text(fm['input']))))
            if fm.get('output'):
                rows.append(row('출력(output)', '<pre class="code">%s</pre>' % esc(val_text(fm['output']))))
            if fm.get('tools'):
                rows.append(row('쓸 수 있는 Tool', '<pre class="code">%s</pre>' % esc(val_text(fm['tools']))))
            if fm.get('skills'):
                rows.append(row('Skill', '<pre class="code">%s</pre>' % esc(val_text(fm['skills']))))
            if fm.get('execution'):
                rows.append(row('실행 한도', '<code>%s</code>' % esc(json.dumps(fm['execution'], ensure_ascii=False))))
            rows.append(row('프롬프트 본문', '<details class="raw"><summary>펼치기 (%d자)</summary><pre class="code">%s</pre></details>' % (len(a['body']), esc(a['body'].strip()))))
            cards += '<details class="m ag" id="a-%s" data-s="%s"><summary><span class="bd st-AGENT">Agent</span><span class="nm">%s</span><span class="sum">%s</span></summary><div class="mbody">%s</div></details>' % (
                esc(aid), esc((aid + ' ' + str(fm.get('description', ''))).lower()), esc(aid), esc(short_text(str(fm.get('description', '')), 110)), ''.join(rows))
        out += '<details class="s l3" data-s="%s"><summary><span class="nm">%s</span><span class="cnt">%d</span></summary><div class="sbody">%s</div></details>' % (esc(grp), esc(grp or '(기타)'), len(groups[grp]), cards)
    return out


def skill_list():
    trs = ''
    for p, s in sorted(skills.items()):
        fm = s['fm']
        trs += '<tr><td><code>%s</code></td><td>%s</td></tr>' % (esc(p.replace('conf/', '')), esc(short_text(str(fm.get('description', '')), 220)))
    return '<table class="ft"><tr><th>Skill 경로</th><th>설명</th></tr>%s</table>' % trs


def main():
    tree_html = build_tree()
    for name, fq, cn, m, summ, mid in all_tools:
        TOOL_DESC[name] = (summ, fq, mid)
    layout = json.load(open(ROOT + '/conf/definitions/workflows/sm/sm-workflow.layout.json', encoding='utf-8'))
    narr = narrative_map()
    md = open('/app/dstone/docs/09.dstone-ai-engine.md', encoding='utf-8').read()
    # 목차 앞 머리말 제거(제목과 인용 블록만 유지)
    parts_md = split_md(md, 1)
    guide_html = ''
    for title, body in parts_md:
        if not title:
            continue
        guide_html += '<details class="s l1" data-s="%s"><summary><span class="nm">%s</span></summary><div class="sbody">%s</div></details>' % (esc(title.lower()), esc(title), md_section_tree(body, 2, 3))
    sm_wf = render_workflow('sm-workflow', layout.get('groups'), narr, True)
    samples = ''.join(render_workflow(w, None, None) for w in sorted(workflows) if w != 'sm-workflow')
    ntools = len(all_tools)
    tpl = open('/app/dstone/docs/zz.script/dstone-ai-engine/template.html', encoding='utf-8').read()
    nclasses = len(classes)
    out = tpl
    rep = {
        '{{SOURCE_TREE}}': tree_html,
        '{{FEATURE_TABLE}}': feature_table(),
        '{{GUIDE}}': guide_html,
        '{{SM_HEADER}}': esc(header_comment('sm-workflow')),
        '{{SM_WORKFLOW}}': sm_wf,
        '{{AGENTS}}': agent_cards(),
        '{{SKILLS}}': skill_list(),
        '{{SAMPLES}}': samples,
        '{{TOOLS}}': tool_catalog(),
        '{{ENDPOINTS}}': endpoint_catalog(),
        '{{N_CLASSES}}': str(nclasses),
        '{{N_MEMBERS}}': str(member_count[0]),
        '{{N_TOOLS}}': str(ntools),
        '{{N_AGENTS}}': str(len(agents)),
        '{{N_WF}}': str(len(workflows)),
        '{{N_STEPS}}': str(len(workflows['sm-workflow']['d']['steps'])),
        '{{N_EP}}': str(len(all_endpoints)),
        '{{TODAY}}': __import__('datetime').date.today().isoformat(),
    }
    for k, v in rep.items():
        out = out.replace(k, v)
    out = embed_mermaid(out)
    with open(os.environ.get('OUT', '/app/dstone/docs/09.dstone-ai-engine.html'), 'w', encoding='utf-8') as f:
        f.write(out)
    print('written', len(out), 'bytes; classes', nclasses, 'members', member_count[0], 'tools', ntools, 'endpoints', len(all_endpoints))


if __name__ == '__main__':
    main()
