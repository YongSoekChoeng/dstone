# -*- coding: utf-8 -*-
"""Z01 문서의 step 팝업에 붙는 '자세한 설명'을 정의 파일·Tool 소스·Agent 정의에서 뽑아 만든다.

손으로 쓴 설명(text_steps.py, cards.json)은 그대로 두고, 그 아래에 모든 step에 같은 모양으로 다음 칸을 붙인다.
    하는 일      TOOL은 @Tool 설명, AGENT는 정의의 description과 지침의 '하는 일' 목록
    받는 것      step이 넘기는 값마다 '무엇인가'(Tool 파라미터·Agent 입력의 설명)와 '어디서 오는가'(state 설명)
    남기는 것    save·saveEach·saveError, 비우는 값, Agent가 답하는 칸
    막히면·갈림길 다음 step, 분기값, 실패, 되풀이 한도, 고치기(fix), 목록 반복
원문(소스)에서 그대로 가져오므로 정의를 고치고 다시 돌리면 같이 바뀐다. 손으로 덧붙일 말은 EXTRA에 step id로 적는다.
"""
import re, json, glob, html

esc = lambda s: html.escape(str(s), quote=True)

# 설명이 붙지 않은 흔한 파라미터 이름
GENERIC = {'fileFullPath': '대상 파일(또는 폴더)의 절대경로', 'fileContents': '파일에 쓸 내용', 'filePath': '대상 파일의 절대경로'}

# 손으로 덧붙이는 말: id -> dict(ex=예, tip=알아 둘 점)
EXTRA = {}


# ---------------------------------------------------------------- Java 소스에서 Tool 설명 뽑기
def _literal(text):
    """이어 붙은 문자열 리터럴("a" + "b")을 하나로 만든다."""
    parts = re.findall(r'"((?:[^"\\]|\\.)*)"', text)
    return ''.join(p.replace('\\"', '"').replace('\\n', ' ').replace('\\\\', '\\') for p in parts)


def _balanced(src, start):
    """src[start]가 '('일 때 짝이 맞는 ')'의 위치를 돌려준다(문자열 안의 괄호는 무시)."""
    depth, i, n = 0, start, len(src)
    while i < n:
        c = src[i]
        if c == '"':
            i += 1
            while i < n and src[i] != '"':
                i += 2 if src[i] == '\\' else 1
        elif c == '(':
            depth += 1
        elif c == ')':
            depth -= 1
            if depth == 0:
                return i
        i += 1
    return -1


def parse_tools(root):
    tools = {}
    for f in glob.glob(root + '/src/main/java/net/dstone/ai/tools/**/*.java', recursive=True):
        src = open(f, encoding='utf-8').read()
        for m in re.finditer(r'^\t@Tool\(', src, re.M):
            a_end = _balanced(src, m.end() - 1)
            ann = src[m.end():a_end]
            desc = re.search(r'description\s*=\s*((?:"(?:[^"\\]|\\.)*"\s*\+?\s*)+)', ann)
            nm = re.search(r'\bname\s*=\s*"(\w+)"', ann)
            sig = re.compile(r'\s*public\s+[^=(]*?\s(\w+)\s*\(').match(src, a_end + 1)
            if not sig:
                continue
            p_start = sig.end() - 1
            p_end = _balanced(src, p_start)
            params = {}
            body = src[p_start + 1:p_end]
            for pm in re.finditer(r'@ToolParam\(', body):
                e = _balanced(body, pm.end() - 1)
                pann = body[pm.end():e]
                pd = re.search(r'description\s*=\s*((?:"(?:[^"\\]|\\.)*"\s*\+?\s*)+)', pann)
                after = re.compile(r'\s*(?:final\s+)?[\w<>\[\],.?& ]+?\s(\w+)\s*(?:,|$)', re.S).match(body, e + 1)
                if after:
                    params[after.group(1)] = (_literal(pd.group(1)) if pd else '', 'required = false' in pann or 'required=false' in pann)
            tools[nm.group(1) if nm else sig.group(1)] = (_literal(desc.group(1)) if desc else '', params)
    return tools


# ---------------------------------------------------------------- 값이 어디서 오는가
def clip(s, n):
    s = re.sub(r'\s+', ' ', str(s)).strip()
    return s if len(s) <= n else s[:n].rstrip() + '…'


def state_note(WF, name):
    d = (WF.get('state') or {}).get(name)
    return clip(d, 110) if d else ''


def source_text(v, WF, md):
    """with 값 하나가 어디서 오는지 한 줄로 푼다."""
    raw = v if isinstance(v, str) else json.dumps(v, ensure_ascii=False)
    refs = []
    for name in re.findall(r'\$\{state\.(\w+)', raw):
        if name not in refs:
            refs.append(name)
    bits = []
    if '${input}' in raw or '${input}/' in raw:
        bits.append('실행 입력(요청 폴더)')
    if '${item' in raw:
        bits.append('목록을 돌고 있는 항목 하나')
    if '${arrival' in raw:
        bits.append('사람이 앞 승인에서 적은 의견')
    if '${decisions' in raw:
        bits.append('지금까지 사람이 내린 결정')
    if '${now' in raw:
        bits.append('시작 시각')
    for name in refs:
        note = state_note(WF, name)
        bits.append('`state.%s`' % name + ('(%s)' % note if note else ''))
    return bits


# ---------------------------------------------------------------- 섹션
def li(items):
    return ''.join('<li>%s</li>' % x for x in items)


def sec(title, items, tag='ul'):
    if not items:
        return ''
    return '<div class="dsec"><b>%s</b><%s>%s</%s></div>' % (title, tag, li(items), tag)


def agent_steps(txt):
    """Agent 지침에서 '하는 일' 계열 절의 목록 줄을 뽑는다."""
    out = []
    for head in ('하는 일', '하는 법', '조사하는 법', '판정하는 법', '단계', '고칠 때'):
        m = re.search(r'^\[%s\]\s*\n(.*?)(?=^\[|\Z)' % head, txt, re.S | re.M)
        if m:
            for line in m.group(1).splitlines():
                line = line.strip()
                if re.match(r'^(\d+[.)]|[-*])\s+', line):
                    out.append(re.sub(r'^(\d+[.)]|[-*])\s+', '', line))
            if out:
                break
    return out[:12]


def flatten_output(schema, depth=0, out=None):
    out = [] if out is None else out
    if isinstance(schema, dict):
        for k, v in schema.items():
            key = re.sub(r'\?$', '', str(k))
            m = re.match(r'(\w+)\??\((.*?)\)$', str(k))
            if isinstance(v, dict):
                label = str(k)
                out.append('  ' * depth + label.split('(')[0] + (' — ' + m.group(2) if m else ''))
                flatten_output(v, depth + 1, out)
            else:
                out.append('  ' * depth + key + ': ' + clip(v, 110))
    return out


def build(i, ctx, resolve_labels):
    """step i의 자세한 설명 HTML."""
    STEPS, WF, AGENTS, TOOLINFO, md, chip, AGENT_TEXT = (ctx[k] for k in ('STEPS', 'WF', 'AGENTS', 'TOOLINFO', 'md', 'chip', 'AGENT_TEXT'))
    s = STEPS[i]
    t = s['type']
    o = []

    # ---- 하는 일
    do = []
    if t == 'TOOL':
        info = TOOLINFO.get(s['tool'])
        if info and info[0]:
            # Tool 설명은 LLM이 Tool을 고르는 문장이라 '사용자가 …를 요청할 때 사용한다' 같은 끝말은 사람에게 필요 없다
            text = re.sub(r"\s*사용자가 [^.]*?(?:요청|말)(?:할|하면) (?:때 )?사용한다\.", '', info[0]).strip()
            do.append(md(resolve_labels(text)))
    elif t in ('AGENT', 'SUPERVISOR'):
        path, fm = AGENTS[s['agent']]
        if fm.get('description'):
            do.append(md(resolve_labels(fm['description'])))
        for line in agent_steps(AGENT_TEXT.get(s['agent'], '')):
            do.append(md(resolve_labels(line)))
    o.append(sec('하는 일', do, 'ul' if t == 'TOOL' else 'ol'))

    # ---- 받는 것
    inp = []
    info = TOOLINFO.get(s.get('tool'), ('', {})) if t == 'TOOL' else ('', {})
    agent_in = {}
    if t in ('AGENT', 'SUPERVISOR'):
        for k, v in ((AGENTS[s['agent']][1].get('input') or {}).items()):
            km = re.match(r'^(\w+)\??\((?:\w+,\s*)?(.*)\)$', str(k))
            if km:  # 'documents(array, 설명)' 모양: 키 안에 설명이 들어 있다
                agent_in[km.group(1)] = '%s, %s' % ('array', km.group(2))
            else:
                agent_in[re.sub(r'\?$', '', k)] = v
    for name, v in (s.get('with') or {}).items():
        meaning = ''
        if t == 'TOOL' and name in info[1]:
            meaning = info[1][name][0]
        if t == 'TOOL' and not meaning:
            meaning = GENERIC.get(name, '')
        elif name in agent_in:
            meaning = re.sub(r'^\w+(\(.*?\))?,\s*', '', str(agent_in[name]))
        src = source_text(v, WF, md)
        raw = v if isinstance(v, str) else json.dumps(v, ensure_ascii=False)
        line = '<code>%s</code>' % esc(name)
        if meaning:
            line += ': ' + md(resolve_labels(clip(meaning, 160)))
        if src:
            line += ' <span class="dv">← %s</span>' % md(resolve_labels('; '.join(src)))
        elif raw:
            line += ' <span class="dv">← 고정값 <code>%s</code></span>' % esc(clip(raw, 100))
        inp.append(line)
    o.append(sec('받는 것', inp))

    # ---- 남기는 것
    out = []
    names = []
    for key, label in (('save', ''), ('saveEach', ' (목록 항목마다의 결과를 모은 목록)'), ('saveError', ' (실패했을 때의 사유)')):
        if s.get(key):
            names.append((s[key], label))
    f = s.get('fix') or {}
    for key, label in (('save', ' (고치기 Agent의 답)'), ('saveError', ' (고치기가 실패한 사유)')):
        if f.get(key):
            names.append((f[key], label))
    for name, label in names:
        note = state_note(WF, name)
        out.append('`state.%s`%s%s' % (name, label, (': ' + note) if note else ''))
    if s.get('clear'):
        out.append('이 step 직전에 비우는 값: ' + ', '.join('`state.%s`' % c for c in s['clear']))
    if t in ('AGENT', 'SUPERVISOR'):
        schema = AGENTS[s['agent']][1].get('output')
        lines = flatten_output(schema) if schema else []
        if lines:
            out.append('Agent가 답하는 칸:<pre class="dpre">%s</pre>' % esc('\n'.join(lines[:24])))
    if t == 'TOOL' and not names:
        out.append('state에 저장하지 않는다. 파일이나 다른 곳을 바꾸는 일만 한다.')
    o.append(sec('남기는 것', [md(resolve_labels(x)) if not x.startswith('Agent가') else resolve_labels(x) for x in out]))

    # ---- 막히면 · 갈림길
    go = []
    if t == 'APPROVAL':
        a = s.get('approval') or {}
        go.append('Workflow가 여기서 멈추고 사람의 선택을 기다린다. 담당 역할은 `%s`다. 선택이 오면 그 자리에서 이어 간다.' % a.get('approverRole', ''))
        hints = a.get('hints') or {}
        for k, v in s['routes'].items():
            go.append('`%s` → %s%s' % (k, chip(v), (' — ' + esc(hints[k])) if hints.get(k) else ''))
    else:
        if s.get('forEach'):
            go.append('`%s`의 항목마다 이 step을 한 번씩 실행한다%s.' % (s['forEach'], '(차례로, 앞 항목이 끝난 뒤 다음 항목)' if s.get('sequential') else '(서로 기다리지 않고 함께)'))
        if s.get('dependsOn'):
            go.append('항목 사이에 순서 조건이 있다(`dependsOn %s`). 앞 항목이 끝나야 뒤 항목이 시작된다.' % (s['dependsOn'] if isinstance(s['dependsOn'], str) else json.dumps(s['dependsOn'], ensure_ascii=False)))
        if s.get('read'):
            go.append('실행 직전에 `%s`를 파일에서 다시 읽어 최신 값으로 쓴다.' % s['read'])
        if s.get('next'):
            go.append('끝나면 → %s' % chip(s['next']))
        for k, v in (s.get('routes') or {}).items():
            key = str(k).lower() if isinstance(k, bool) else str(k)
            mean = {'ok': '검사나 실행이 통과했을 때', 'problem': '문제가 있다고 나왔을 때', 'true': '조건이 참일 때', 'false': '조건이 거짓일 때', 'skipped': '할 일이 없어 건너뛰었을 때'}.get(key.lower(), '')
            go.append('분기값 `%s`%s → %s' % (key, (' (%s)' % mean) if mean else '', chip(v)))
        if f:
            go.append('검사에 걸리면 고치기(`%s`)가 작동한다: `%s`가 걸린 곳을 고치고 다시 검사한다. `%s` 값이 같은 동안 최대 %s번이다.%s' % (
                f.get('name', 'fix'), f['agent'], f.get('scope', ''), f['max'], (' 고친 뒤에는 %s부터 다시 지난다.' % chip(f['recheck'])) if f.get('recheck') else ''))
        if s.get('limit'):
            l = s['limit']
            go.append('이 step을 지나는 횟수에 한도가 있다. `%s` 값이 같은 동안 %s번까지는 지나가고, 넘으면 → %s' % (l.get('scope', ''), l['max'], chip(l['over'])))
        if s.get('onFailure'):
            go.append('이 step이 실패하면 → %s' % chip(s['onFailure']))
        if s.get('maxToolCalls'):
            go.append('Agent가 Tool을 부를 수 있는 횟수는 최대 %s번이다. 넘으면 그 시점의 답으로 끝낸다.' % s['maxToolCalls'])
    o.append(sec('막히면 · 갈림길', [md(x) if '<' not in x else re.sub(r'`([^`]*)`', r'<code>\1</code>', x) for x in go]))

    ex = EXTRA.get(i, {})
    if ex.get('ex'):
        o.append('<div class="dex"><b>예</b> %s</div>' % md(ex['ex']))
    if ex.get('tip'):
        o.append('<div class="dtip"><b>알아 둘 점</b> %s</div>' % md(ex['tip']))
    body = ''.join(x for x in o if x)
    return '<div class="det">%s</div>' % body if body else ''
