# -*- coding: utf-8 -*-
"""간단한 Java 소스 구조 파서(클래스/필드/메소드/Javadoc/애노테이션). 람다 등은 신경 쓰지 않고 중괄호만 맞춘다."""
import re


def skip_string(src, i):
    """src[i]가 따옴표일 때 닫는 따옴표 다음 위치를 돌려준다."""
    if src.startswith('"""', i):
        j = src.find('"""', i + 3)
        while j != -1 and src[j - 1] == '\\':
            j = src.find('"""', j + 1)
        return len(src) if j == -1 else j + 3
    q = src[i]
    j = i + 1
    n = len(src)
    while j < n:
        c = src[j]
        if c == '\\':
            j += 2
            continue
        if c == q:
            return j + 1
        if c == '\n':
            return j
        j += 1
    return n


def match_brace(src, i):
    """src[i]=='{' 의 짝 '}' 다음 위치."""
    depth = 0
    n = len(src)
    while i < n:
        c = src[i]
        if c == '"' or c == "'":
            i = skip_string(src, i)
            continue
        if c == '/' and i + 1 < n:
            if src[i + 1] == '/':
                k = src.find('\n', i)
                i = n if k == -1 else k
                continue
            if src[i + 1] == '*':
                k = src.find('*/', i + 2)
                i = n if k == -1 else k + 2
                continue
        if c == '{':
            depth += 1
        elif c == '}':
            depth -= 1
            if depth == 0:
                return i + 1
        i += 1
    return n


def line_of(src, pos):
    return src.count('\n', 0, pos) + 1


ANN_RE = re.compile(r'@(\w+(?:\.\w+)*)')


def split_annotations(header):
    """머리말 앞쪽의 애노테이션을 떼어 [(이름, 인자문자열)]과 나머지 문자열을 돌려준다."""
    anns = []
    i = 0
    n = len(header)
    while True:
        while i < n and header[i].isspace():
            i += 1
        if i < n and header[i] == '@' and not header.startswith('@interface', i):
            m = ANN_RE.match(header, i)
            if not m:
                break
            name = m.group(1)
            i = m.end()
            j = i
            while j < n and header[j].isspace():
                j += 1
            args = ''
            if j < n and header[j] == '(':
                depth = 0
                k = j
                while k < n:
                    c = header[k]
                    if c == '"':
                        k = skip_string(header, k)
                        continue
                    if c == '(':
                        depth += 1
                    elif c == ')':
                        depth -= 1
                        if depth == 0:
                            k += 1
                            break
                    k += 1
                args = header[j + 1:k - 1]
                i = k
            anns.append((name, args))
        else:
            break
    return anns, header[i:].strip()


def string_literals(s):
    """문자열 연결식에서 따옴표 리터럴을 이어 붙인 값."""
    out = []
    i = 0
    n = len(s)
    while i < n:
        if s[i] == '"':
            j = skip_string(s, i)
            lit = s[i + 1:j - 1]
            lit = lit.replace('\\"', '"').replace('\\n', '\n').replace('\\t', '\t').replace('\\\\', '\\')
            out.append(lit)
            i = j
        else:
            i += 1
    return ''.join(out)


def split_top(s, sep=','):
    """괄호·꺾쇠·따옴표 밖의 sep로 나눈다."""
    parts = []
    depth = 0
    cur = []
    i = 0
    n = len(s)
    while i < n:
        c = s[i]
        if c == '"':
            j = skip_string(s, i)
            cur.append(s[i:j])
            i = j
            continue
        if c in '(<[{':
            depth += 1
        elif c in ')>]}':
            depth -= 1
        if c == sep and depth == 0:
            parts.append(''.join(cur))
            cur = []
        else:
            cur.append(c)
        i += 1
    if ''.join(cur).strip():
        parts.append(''.join(cur))
    return parts


MODS = ('public', 'private', 'protected', 'static', 'final', 'abstract', 'synchronized', 'default', 'native',
        'transient', 'volatile', 'sealed', 'non-sealed', 'strictfp')


def split_modifiers(h):
    mods = []
    while True:
        h = h.lstrip()
        m = re.match(r'(' + '|'.join(MODS) + r')\b', h)
        if not m:
            break
        mods.append(m.group(1))
        h = h[m.end():]
    return mods, h.strip()


class Node(object):
    def __init__(self, kind):
        self.kind = kind  # class interface enum record annotation | method ctor field const
        self.name = ''
        self.doc = ''
        self.anns = []
        self.mods = []
        self.rtype = ''
        self.params = []   # [(anns, type, name)]
        self.header = ''
        self.line = 0
        self.children = []
        self.extends = ''
        self.implements = ''
        self.init = ''
        self.throws = ''
        self.comp = []     # record components
        self.trail = ''    # 줄 끝 주석


def parse_params(ptxt):
    out = []
    for p in split_top(ptxt):
        p = p.strip()
        if not p:
            continue
        anns, rest = split_annotations(p)
        rest = re.sub(r'\bfinal\s+', '', rest)
        m = re.match(r'(.+?)\s+(\w+)$', rest, re.S)
        if m:
            out.append((anns, re.sub(r'\s+', ' ', m.group(1)), m.group(2)))
        else:
            out.append((anns, '', rest))
    return out


def parse_header(header, kind_hint, doc, line, src_body=None):
    anns, rest = split_annotations(header)
    mods, rest = split_modifiers(rest)
    # 애노테이션이 modifiers 뒤에 오는 경우(드묾) 무시
    m = re.match(r'(@interface|class|interface|enum|record)\s+(\w+)(.*)$', rest, re.S)
    if m:
        k = m.group(1)
        node = Node('annotation' if k == '@interface' else k)
        node.name = m.group(2)
        tail = m.group(3)
        if k == 'record':
            # 컴포넌트
            pm = re.match(r'\s*(?:<.*?>)?\s*\(', tail, re.S)
            if pm:
                start = tail.index('(')
                depth = 0
                j = start
                while j < len(tail):
                    if tail[j] == '(':
                        depth += 1
                    elif tail[j] == ')':
                        depth -= 1
                        if depth == 0:
                            break
                    j += 1
                node.comp = parse_params(tail[start + 1:j])
                tail = tail[j + 1:]
        e = re.search(r'\bextends\s+(.+?)(?=\bimplements\b|\bpermits\b|$)', tail, re.S)
        if e:
            node.extends = re.sub(r'\s+', ' ', e.group(1)).strip()
        im = re.search(r'\bimplements\s+(.+?)(?=\bpermits\b|$)', tail, re.S)
        if im:
            node.implements = re.sub(r'\s+', ' ', im.group(1)).strip()
        node.anns, node.mods, node.doc, node.line = anns, mods, doc, line
        return node
    # 메소드/생성자
    p = rest.find('(')
    if p == -1:
        return None
    before = rest[:p].strip()
    depth = 0
    j = p
    while j < len(rest):
        if rest[j] == '"':
            j = skip_string(rest, j)
            continue
        if rest[j] == '(':
            depth += 1
        elif rest[j] == ')':
            depth -= 1
            if depth == 0:
                break
        j += 1
    ptxt = rest[p + 1:j]
    after = rest[j + 1:].strip()
    node = Node('method')
    # before: [<T>] 반환형 이름  /  생성자는 이름만
    gm = re.match(r'(<.*?>\s+)?(.*)$', before, re.S)
    before2 = gm.group(2) if gm else before
    tokens = re.match(r'(.*?)\s*(\w+)$', before2, re.S)
    if not tokens:
        return None
    node.name = tokens.group(2)
    node.rtype = re.sub(r'\s+', ' ', tokens.group(1)).strip()
    if node.rtype == '':
        node.kind = 'ctor'
    node.params = parse_params(ptxt)
    tm = re.match(r'throws\s+(.+)$', after, re.S)
    if tm:
        node.throws = re.sub(r'\s+', ' ', tm.group(1)).strip()
    node.anns, node.mods, node.doc, node.line = anns, mods, doc, line
    return node


def is_type_decl(h):
    a, rest = split_annotations(h)
    m, rest = split_modifiers(rest)
    return re.match(r'(@interface|class|interface|enum|record)\s+\w+', rest) is not None


def scan_body(src, i, end, base_line_src, owner_kind):
    items = []
    doc = ''
    n = end
    while i < n:
        c = src[i]
        if c.isspace() or c == ';':
            i += 1
            continue
        if src.startswith('/**', i):
            j = src.find('*/', i + 3)
            j = n if j == -1 else j + 2
            doc = src[i:j]
            i = j
            continue
        if src.startswith('/*', i):
            j = src.find('*/', i + 2)
            i = n if j == -1 else j + 2
            continue
        if src.startswith('//', i):
            j = src.find('\n', i)
            i = n if j == -1 else j
            continue
        start = i
        depth = 0
        stop = None
        while i < n:
            c = src[i]
            if c == '"' or c == "'":
                i = skip_string(src, i)
                continue
            if c == '/' and i + 1 < n and src[i + 1] in '/*':
                if src[i + 1] == '/':
                    k = src.find('\n', i)
                    i = n if k == -1 else k
                else:
                    k = src.find('*/', i + 2)
                    i = n if k == -1 else k + 2
                continue
            if c in '([':
                depth += 1
            elif c in ')]':
                depth -= 1
            elif depth == 0 and c in ';{=':
                stop = c
                break
            i += 1
        header = src[start:i]
        # 주석이 머리말에 섞여 들어가면 제거
        header_clean = re.sub(r'/\*.*?\*/', ' ', header, flags=re.S)
        header_clean = re.sub(r'//[^\n]*', ' ', header_clean)
        header_clean = header_clean.strip()
        # 선언의 시작 줄: 머리말에서 처음 비공백 위치
        lead = len(header) - len(header.lstrip())
        line = line_of(src, start + lead)
        if stop == ';':
            node = None
            if '(' in header_clean and not re.search(r'=', header_clean.split('(')[0]):
                node = parse_header(header_clean, 'method', doc, line)
            else:
                node = parse_field(header_clean, doc, line, '')
            if node:
                items.append(node)
            doc = ''
            i += 1
        elif stop == '=':
            # 필드 초기화: ;까지(중괄호·괄호 고려)
            j = i + 1
            d = 0
            while j < n:
                c = src[j]
                if c == '"' or c == "'":
                    j = skip_string(src, j)
                    continue
                if c == '/' and j + 1 < n and src[j + 1] in '/*':
                    if src[j + 1] == '/':
                        k = src.find('\n', j)
                        j = n if k == -1 else k
                    else:
                        k = src.find('*/', j + 2)
                        j = n if k == -1 else k + 2
                    continue
                if c in '({[':
                    d += 1
                elif c in ')}]':
                    d -= 1
                elif c == ';' and d == 0:
                    break
                j += 1
            init = src[i + 1:j].strip()
            node = parse_field(header_clean, doc, line, init)
            if node:
                items.append(node)
            doc = ''
            i = j + 1
        elif stop == '{':
            j = match_brace(src, i)
            body_start, body_end = i + 1, j - 1
            node = None
            if is_type_decl(header_clean):
                node = parse_header(header_clean, 'class', doc, line)
                if node:
                    if node.kind == 'enum':
                        node.children = parse_enum(src, body_start, body_end)
                    else:
                        node.children = scan_body(src, body_start, body_end, 0, node.kind)
            elif header_clean in ('', 'static') or header_clean.startswith('static ') and '(' not in header_clean:
                node = None
            else:
                node = parse_header(header_clean, 'method', doc, line)
                if node:
                    node.body = src[body_start:body_end]
            if node:
                items.append(node)
            doc = ''
            i = j
        else:
            break
    return items


def parse_field(header, doc, line, init):
    anns, rest = split_annotations(header)
    mods, rest = split_modifiers(rest)
    m = re.match(r'(.+?)\s+(\w+)\s*(\[\s*\])?$', rest, re.S)
    if not m:
        return None
    node = Node('field')
    node.rtype = re.sub(r'\s+', ' ', m.group(1)).strip()
    node.name = m.group(2)
    node.anns, node.mods, node.doc, node.line = anns, mods, doc, line
    node.init = init
    if 'static' in mods and 'final' in mods:
        node.kind = 'const'
    return node


def parse_enum(src, i, end):
    # 상수부: 첫 최상위 ; 까지
    depth = 0
    j = i
    semi = None
    while j < end:
        c = src[j]
        if c == '"' or c == "'":
            j = skip_string(src, j)
            continue
        if c == '/' and j + 1 < end and src[j + 1] in '/*':
            if src[j + 1] == '/':
                k = src.find('\n', j)
                j = end if k == -1 else k
            else:
                k = src.find('*/', j + 2)
                j = end if k == -1 else k + 2
            continue
        if c in '({[':
            depth += 1
        elif c in ')}]':
            depth -= 1
        elif c == ';' and depth == 0:
            semi = j
            break
        j += 1
    const_end = semi if semi is not None else end
    items = []
    # 상수: 이름 앞의 javadoc 포함
    seg = src[i:const_end]
    pos = 0
    doc = ''
    # 최상위에서 콤마 분리하되 javadoc은 보존
    cur_start = 0
    depth = 0
    k = 0
    pieces = []
    while k < len(seg):
        c = seg[k]
        if c == '"':
            k = skip_string(seg, k)
            continue
        if seg.startswith('/**', k) or seg.startswith('/*', k):
            e = seg.find('*/', k + 2)
            k = len(seg) if e == -1 else e + 2
            continue
        if seg.startswith('//', k):
            e = seg.find('\n', k)
            k = len(seg) if e == -1 else e
            continue
        if c in '({[':
            depth += 1
        elif c in ')}]':
            depth -= 1
        elif c == ',' and depth == 0:
            pieces.append(seg[cur_start:k])
            cur_start = k + 1
        k += 1
    pieces.append(seg[cur_start:])
    off = 0
    for p in pieces:
        dm = re.search(r'/\*\*.*?\*/', p, re.S)
        d = dm.group(0) if dm else ''
        q = re.sub(r'/\*.*?\*/', ' ', p, flags=re.S)
        q = re.sub(r'//[^\n]*', ' ', q).strip()
        q = re.sub(r'^(@\w+(\([^)]*\))?\s*)+', '', q)
        m = re.match(r'(\w+)\s*(\((.*)\))?', q, re.S)
        if m and m.group(1):
            nd = Node('const')
            nd.name = m.group(1)
            nd.doc = d
            nd.rtype = ''
            nd.init = (m.group(3) or '').strip()
            nd.mods = ['enum 상수']
            nd.line = line_of(src, i + src[i:const_end].find(p)) if p else 0
            items.append(nd)
    if semi is not None:
        items.extend(scan_body(src, semi + 1, end, 0, 'enum'))
    return items


def parse_file(path):
    with open(path, encoding='utf-8') as f:
        src = f.read()
    pm = re.search(r'^\s*package\s+([\w.]+)\s*;', src, re.M)
    pkg = pm.group(1) if pm else ''
    imports = re.findall(r'^\s*import\s+(?:static\s+)?([\w.*]+)\s*;', src, re.M)
    items = scan_body(src, 0, len(src), 0, 'file')
    # package/import 문장은 ';' 로 끝나므로 field 로 오인될 수 있다 → 걸러냄
    items = [x for x in items if x.kind in ('class', 'interface', 'enum', 'record', 'annotation')]
    return pkg, imports, items, src


def clean_doc(doc):
    """Javadoc → (본문, {param:{name:text}}, return, throws[], seeLines)"""
    if not doc:
        return '', {}, '', [], []
    body = doc.strip()
    body = re.sub(r'^/\*\*', '', body)
    body = re.sub(r'\*/$', '', body)
    lines = []
    for ln in body.split('\n'):
        ln = ln.rstrip()
        ln = re.sub(r'^\s*\*\s?', '', ln)
        lines.append(ln)
    text = '\n'.join(lines).strip('\n')
    text = re.sub(r'\{@(?:code|link|linkplain|literal)\s+([^}]*)\}', lambda m: m.group(1).replace('#', '.'), text)
    text = re.sub(r'</?(pre|p|ul|ol|b|i|em|strong|tt)\s*/?>', '', text, flags=re.I)
    text = re.sub(r'<li>', '• ', text, flags=re.I)
    text = re.sub(r'</li>', '', text, flags=re.I)
    text = re.sub(r'<br\s*/?>', '\n', text, flags=re.I)
    text = re.sub(r'</?code>', '', text, flags=re.I)
    text = re.sub(r'&lt;', '<', text)
    text = re.sub(r'&gt;', '>', text)
    text = re.sub(r'&amp;', '&', text)
    params = {}
    ret = ''
    throws = []
    main = []
    cur = None
    for ln in text.split('\n'):
        m = re.match(r'\s*@param\s+(\w+)\s*(.*)', ln)
        if m:
            cur = ('p', m.group(1))
            params[m.group(1)] = m.group(2).strip()
            continue
        m = re.match(r'\s*@return\s*(.*)', ln)
        if m:
            cur = ('r', None)
            ret = m.group(1).strip()
            continue
        m = re.match(r'\s*@throws\s+(\w+)\s*(.*)', ln)
        if m:
            cur = ('t', len(throws))
            throws.append([m.group(1), m.group(2).strip()])
            continue
        if re.match(r'\s*@(author|since|see|version|deprecated|apiNote|implNote)\b', ln):
            cur = ('x', None)
            continue
        if cur and cur[0] != 'x' and ln.strip():
            if cur[0] == 'p':
                params[cur[1]] += ' ' + ln.strip()
            elif cur[0] == 'r':
                ret += ' ' + ln.strip()
            elif cur[0] == 't':
                throws[cur[1]][1] += ' ' + ln.strip()
            continue
        if cur and not ln.strip():
            cur = None
        if cur is None:
            main.append(ln)
    return '\n'.join(main).strip(), params, ret.strip(), throws, []
