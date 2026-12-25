# -*- coding: utf-8 -*-
"""소스 전체 색인: 클래스 목록, 호출 위치, 정의 파일 사용처."""
import os
import re
import glob
import yaml
from jparse import parse_file, skip_string, clean_doc, string_literals, split_annotations

ROOT = '/app/dstone/dstone-ai-engine'
JAVA = ROOT + '/src/main/java'
DEFS = ROOT + '/conf/definitions'


def strip_code(src):
    """주석과 문자열 내용을 지운 코드(줄 구조는 그대로)."""
    out = []
    i = 0
    n = len(src)
    while i < n:
        c = src[i]
        if c == '"' or c == "'":
            j = skip_string(src, i)
            out.append(c + c)
            out.append('\n' * src.count('\n', i, j))
            i = j
            continue
        if c == '/' and i + 1 < n and src[i + 1] == '/':
            j = src.find('\n', i)
            i = n if j == -1 else j
            continue
        if c == '/' and i + 1 < n and src[i + 1] == '*':
            j = src.find('*/', i + 2)
            j = n if j == -1 else j + 2
            out.append('\n' * src.count('\n', i, j))
            i = j
            continue
        out.append(c)
        i += 1
    return ''.join(out)


class ClassInfo(object):
    pass


def load_all():
    classes = {}      # fqcn -> ClassInfo
    files = {}        # rel path -> dict(pkg, src, lines, code_lines, words)
    order = []
    for p in sorted(glob.glob(JAVA + '/**/*.java', recursive=True)):
        pkg, imps, items, src = parse_file(p)
        rel = os.path.relpath(p, JAVA)
        code = strip_code(src)
        code_lines = code.split('\n')
        src_lines = src.split('\n')
        words = {}
        for ln, text in enumerate(code_lines, 1):
            for m in re.finditer(r'[A-Za-z_]\w*', text):
                words.setdefault(m.group(0), []).append(ln)
        files[rel] = dict(pkg=pkg, src=src, src_lines=src_lines, code_lines=code_lines, words=words,
                          imports=imps, items=items, rel=rel, top=os.path.basename(p)[:-5])
        for it in items:
            ci = ClassInfo()
            ci.node = it
            ci.pkg = pkg
            ci.rel = rel
            ci.fqcn = pkg + '.' + it.name
            ci.top = True
            classes[ci.fqcn] = ci
            order.append(ci.fqcn)
    return classes, files


def doc_summary(doc_text):
    t = doc_text.strip()
    if not t:
        return ''
    # 첫 문단의 첫 문장
    first = re.split(r'\n\s*\n', t)[0]
    first = re.sub(r'\s+', ' ', first).strip()
    first = re.sub(r'^[#\-=\s]+', '', first)
    m = re.search(r'(.+?[.!?。])(\s|$)', first)
    s = m.group(1) if m else first
    if len(s) > 150:
        s = s[:148] + '…'
    return s


# ---- 정의 파일 ----
def read_front_matter(path):
    txt = open(path, encoding='utf-8').read()
    m = re.match(r'---\s*\n(.*?)\n---\s*\n(.*)$', txt, re.S)
    if not m:
        return {}, txt
    fm = m.group(1)
    try:
        data = yaml.safe_load(fm)
    except Exception:
        data = {}
    return data or {}, m.group(2)


def load_defs():
    agents = {}
    for p in sorted(glob.glob(DEFS + '/agents/**/*.md', recursive=True)):
        fm, body = read_front_matter(p)
        if isinstance(fm, dict) and fm.get('id'):
            agents[fm['id']] = dict(fm=fm, body=body, path=os.path.relpath(p, ROOT), raw=open(p, encoding='utf-8').read())
    workflows = {}
    for p in sorted(glob.glob(DEFS + '/workflows/**/*.yml', recursive=True)):
        raw = open(p, encoding='utf-8').read()
        try:
            d = yaml.safe_load(raw)
        except Exception:
            continue
        if isinstance(d, dict) and d.get('id'):
            workflows[d['id']] = dict(d=d, raw=raw, path=os.path.relpath(p, ROOT))
    skills = {}
    for p in sorted(glob.glob(ROOT + '/conf/skills/**/SKILL.md', recursive=True) + glob.glob(DEFS + '/skills/**/SKILL.md', recursive=True)):
        fm, body = read_front_matter(p)
        if isinstance(fm, dict):
            skills[os.path.relpath(os.path.dirname(p), ROOT)] = dict(fm=fm, path=os.path.relpath(p, ROOT))
    return agents, workflows, skills


def step_slices(raw):
    """워크플로 yml 원문에서 step 하나씩의 원문 텍스트(id → text)."""
    out = {}
    lines = raw.split('\n')
    idx = [i for i, l in enumerate(lines) if re.match(r'^  - id:\s*(\S+)', l)]
    for k, i in enumerate(idx):
        j = idx[k + 1] if k + 1 < len(idx) else len(lines)
        # 다음 step 앞의 빈 줄/주석 정리, state: 같은 최상위 키 앞에서 자르기
        seg = lines[i:j]
        cut = len(seg)
        for q, l in enumerate(seg):
            if q > 0 and re.match(r'^\S', l):
                cut = q
                break
        text = '\n'.join(seg[:cut]).rstrip()
        sid = re.match(r'^  - id:\s*(\S+)', lines[i]).group(1)
        out[sid] = text
    return out
