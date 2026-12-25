# -*- coding: utf-8 -*-
"""14.class-method-reference.html 의 ① 탭(클래스·메소드 트리)과 assets/class-index.js 를 지금 소스로 다시 만든다.

사용법 (메모리를 많이 쓰니 한 번에 하나만):
    python3 regen17.py            # 14번 문서와 class-index.js 를 덮어쓴다
    OUT_DIR=/경로 python3 regen17.py   # 다른 폴더에 결과만 쓴다(문서 폴더는 그대로)
하는 일:
  1) build.py 의 build_tree() 로 패키지→클래스→메소드 트리를 만든다(소스·Javadoc·texts.py 의 PKG_DESC 를 읽음).
  2) 기존 14 문서의 <div id="tree1"> ... </div> 안만 바꾸고, 머리 안내의 클래스·멤버 수를 갱신한다.
  3) class-index.js(검색 색인)를 다시 쓴다.
② 탭(업무·기능 설명서)은 3.x 때 만든 사본이라 건드리지 않는다. 새 패키지가 생기면 texts.py 의 PKG_DESC 에 설명을 더한다.
"""
import os, re, sys, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import build

DOC_DIR = '/app/dstone/docs/05.dstone-ai-engine'
OUT_DIR = os.environ.get('OUT_DIR', DOC_DIR)


def main():
    tree = build.build_tree()
    src = open(DOC_DIR + '/14.class-method-reference.html', encoding='utf-8').read()
    a = src.index('<div id="tree1">') + len('<div id="tree1">')
    b = src.index('</section>', a)
    # tree1 닫는 </div> 는 section 끝 바로 앞
    tail = src[a:b]
    k = tail.rstrip().rfind('</div>')
    new = src[:a] + '\n  ' + tree + '\n  ' + tail[k:] + src[b:]
    new = re.sub(r'클래스 \d+개, 필드·메소드 \d+개', '클래스 %d개, 필드·메소드 %d개' % (len(build.classes), build.member_count[0]), new, count=1)
    # ② 탭(옛 사본)의 링크 중 메소드 번호가 달라져 끊긴 것은 클래스로 연결한다
    ids = set(re.findall(r' id="([^"]+)"', new))

    def fix(m):
        target = m.group(1)
        if target in ids:
            return m.group(0)
        return 'href="#%s"' % re.sub(r'-[mf]\d+$', '', target)
    new = re.sub(r'href="#(c-[^"]+)"', fix, new)
    os.makedirs(OUT_DIR + '/assets', exist_ok=True)
    open(OUT_DIR + '/14.class-method-reference.html', 'w', encoding='utf-8').write(new)
    # 검색 색인: 파일마다 {n, p, f, m(생성자·메소드 이름, 안쪽 타입 포함)}
    def names(node, out):
        for c in node.children:
            if c.kind in ('method', 'ctor'):
                out.append(c.name)
            elif c.kind in ('class', 'interface', 'enum', 'record', 'annotation'):
                names(c, out)
    idx = []
    for fq, ci in sorted(build.classes.items(), key=lambda kv: kv[0].split('.')[-1]):
        m = []
        names(ci.node, m)
        pkg = ci.pkg[len('net.dstone.ai'):].lstrip('.')
        idx.append({'n': ci.node.name, 'p': pkg, 'f': '../../dstone-ai-engine/src/main/java/' + ci.rel, 'm': m})
    open(OUT_DIR + '/assets/class-index.js', 'w', encoding='utf-8').write('window.CLASS_INDEX=' + json.dumps(idx, ensure_ascii=False, separators=(',', ':')) + ';\n')
    print('index', len(idx))
    print('classes', len(build.classes), 'members', build.member_count[0], 'bytes', len(new))


if __name__ == '__main__':
    main()
