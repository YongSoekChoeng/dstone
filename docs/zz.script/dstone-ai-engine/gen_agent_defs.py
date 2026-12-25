# -*- coding: utf-8 -*-
"""assets/sm-agent-defs.js (12번 문서의 Agent 상세 팝업 자료)를 agents/{sm,common}/*.md 에서 다시 뽑는다."""
import os, glob, json
ROOT = '/app/dstone/dstone-ai-engine'
OUT = '/app/dstone/docs/05.dstone-ai-engine/assets/sm-agent-defs.js'
defs = {}
for folder in ('sm', 'common'):
    for f in sorted(glob.glob(ROOT + '/conf/definitions/agents/%s/*.md' % folder)):
        defs[os.path.basename(f)[:-3]] = {'path': os.path.relpath(f, ROOT), 'text': open(f, encoding='utf-8').read()}
head = '// conf/definitions/agents/{sm,common}/*.md 사본. Z01.dstone-ai-engine-sm-workflow.html의 Agent 상세 팝업이 읽는다. Agent 정의를 고치면 다시 뽑는다(gen_agent_defs.py).\n'
body = json.dumps(dict(sorted(defs.items())), ensure_ascii=False, indent=1).replace('</', '<\\/')
open(OUT, 'w', encoding='utf-8').write(head + 'window.SM_AGENT_DEFS = ' + body + ';\n')
print('agents', len(defs))
