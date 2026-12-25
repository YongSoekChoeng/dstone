# -*- coding: utf-8 -*-
import re

KIND_KO = {'class': '클래스', 'interface': '인터페이스', 'enum': '열거형', 'record': '레코드', 'annotation': '애노테이션'}

PKG_DESC = {
    '': 'dstone-ai-engine의 루트 패키지입니다. 스프링 부트 시작 클래스가 있습니다.',
    'api': 'HTTP로 들어오는 요청의 입구입니다. 컨트롤러가 요청을 받아 서비스에 넘기고, DTO가 주고받는 데이터의 모양을 정합니다.',
    'api.controller': '화면과 외부 시스템이 부르는 REST 컨트롤러 모음(채팅, 정의 조회·편집, Workflow 실행, 재현, 프로젝트).',
    'api.dto': '요청·응답으로 오가는 데이터 묶음(레코드/DTO)입니다. JSON과 1:1로 대응합니다.',
    'api.service': '컨트롤러 뒤에서 실제 업무를 처리하는 서비스입니다. 실행 제출·승인·되감기, 정의 편집, 산출물 내려받기 등.',
    'common': '엔진 전체가 함께 쓰는 공통 부품입니다.',
    'common.advisors': 'LLM 호출 앞뒤에 끼어드는 Advisor 모음. 호출 기록, 반복 호출 차단, 추론 과정 제거, Tool 결과 압축 등을 합니다.',
    'common.annotation': 'Tool을 표시하는 애노테이션(@AiTool, @ReplaySafe, @RepeatableTool)과 Tool 분류(ToolCategory).',
    'common.biz': 'MyBatis로 DB를 쓰는 DAO의 공통 부모(BaseDao).',
    'common.config': '스프링 설정 클래스 모음. ChatClient, Redis, MyBatis, MCP, Tool 스캔, 호출 로그(AOP) 등을 조립합니다.',
    'common.consts': '상수와 열거형(step 종류, 실행 상태, MCP 전송 방식 등). 문자열 대신 이름으로 비교하게 해 줍니다.',
    'common.definition': '정의 파일(Workflow·Agent·Skill·MCP)을 읽어 담는 불변 객체들과 입출력 스키마(SchemaDefinition).',
    'common.definition.agent': 'Agent 정의(agents/**/*.md의 머리말+프롬프트)를 담는 객체.',
    'common.definition.mcp': 'MCP 서버 정의(mcp/**/*.yml)를 담는 객체.',
    'common.definition.skill': 'Skill 정의(skills/**/SKILL.md)를 담는 객체.',
    'common.definition.workflow': 'Workflow 정의(workflows/**/*.yml)를 담는 객체.',
    'common.definition.workflow.step': 'Workflow의 step 종류별 정의(AGENT, TOOL, ROUTER, SUPERVISOR, APPROVAL)와 횟수 한도(StepLimit).',
    'common.exception': '엔진이 던지는 예외들과 LLM 제공자 오류를 사람이 읽기 쉬운 말로 바꾸는 도구.',
    'common.exec': '실행 한 번의 신원·위치 정보(ExecContext)와 외부 프로세스 실행기(ExternalProcessRunner).',
    'common.expression': '${...} 표현식을 계산하는 ContextResolver와 프롬프트에 끼워 넣을 글 만들기.',
    'common.knowledge': 'dstone-knowledge(코드 분석·RAG 서버)와 HTTP로 통신하는 클라이언트.',
    'common.loader': '정의 파일을 디스크에서 읽어 객체로 바꾸는 로더.',
    'common.project': '프로젝트 관리(소스 위치, DB, 빌드·리비전)의 저장과 빌드 서비스.',
    'common.registry': '읽은 정의를 id로 찾아 주는 레지스트리와, 파일이 바뀌었을 때 다시 읽는 DefinitionReloader. 부팅 때 정의 검증도 여기서 합니다.',
    'common.schema': '입출력 계약을 쓰는 간단한 표기(Picoschema)를 JSON Schema로 바꾸고, 값을 검증합니다.',
    'common.security': 'API 키 인증, 호출 빈도 제한, 요청한 사람 식별, 실행 접근 권한 정책.',
    'common.session': 'Redis에 대화 기록을 저장하는 ChatMemoryRepository 구현.',
    'common.webpage': '첨부된 화면(HTML/ZIP)을 실행하지 않고 읽어 요약하는 도구.',
    'runtime': 'Workflow·Agent·Tool을 실제로 돌리는 실행부입니다.',
    'runtime.agent': 'Agent 한 번의 LLM 호출을 책임지는 AgentExecutor와, Tool 호출을 감시하는 각종 가드(예산·반복·재읽기).',
    'runtime.prompt': '엔진이 모든 Agent 프롬프트에 붙이는 고정 규칙 문구.',
    'runtime.replay': 'step 재현 시험: 한 step을 그때의 입력으로 샌드박스에서 다시 돌려 보는 기능.',
    'runtime.step': 'step 종류별 실행기(AGENT, SUPERVISOR, ROUTER, TOOL, APPROVAL)와 결과 포장(StepOutcome).',
    'runtime.tool': 'TOOL step이 LLM 없이 Tool을 부르는 ToolExecutor, 모든 Tool 호출이 지나는 ToolCallGate.',
    'runtime.workflow': 'Workflow를 처음부터 끝까지 진행시키는 WorkFlowExecutor와 실행용 스레드 풀.',
    'runtime.workflow.execution': '실행 한 건의 상태·컨텍스트·기록과 DB 저장(WorkFlowExecutionStore), 서버 재시작 뒤 복구.',
    'runtime.workflow.file': 'step이 읽고 쓴 파일을 기록해 화면의 문서 팝업에서 보여 주는 기능.',
    'runtime.workflow.snapshot': 'step 입력·출력의 스냅숏(step 재현테스트의 재료)과 파일 변경 비교(FileChanges).',
    'sm': 'SM(운영 요청 처리) 업무 화면 전용 코드. 엔진은 SM을 모르고, 이 패키지만 SM을 압니다.',
    'sm.api': 'SM 화면이 부르는 REST 컨트롤러.',
    'sm.assist': '요청서 작성 보조(설계 도우미) 서비스.',
    'sm.chat': 'SM 화면의 Agent 대화(질문·점검·다듬기).',
    'sm.common': 'SM 설정과 저장소.',
    'sm.request': '요청서 초안·상태·문서·첨부 파일 처리.',
    'sm.run': '요청서를 sm-workflow로 실행하는 서비스(검토용 실행과 본 실행).',
    'sm.security': 'SM 업무 권한(설계 담당·개발 담당)과 사용자.',
    'sm.split': '큰 요청서를 여러 작은 요청으로 쪼개는 기능.',
    'runtime.definitionset': '정의 묶음. Workflow·Agent·Skill 정의 전체의 한 시점 사본(DefinitionSet)을 만들어 DB에 저장하고 꺼내 줍니다. 실행은 시작할 때의 묶음을 끝까지 쓰므로 승인을 기다리는 사이 정의를 고쳐도 옛 실행은 옛 정의로 돕니다.',
    'runtime.metrics': '실행 지표 모으기. (실행, step, Agent)별 LLM 회차·토큰·Tool 요청 수·가드가 막은 횟수·걸린 시간을 모아 step이 끝날 때 DB에 더해 씁니다.',
    'tools': 'Agent와 TOOL step이 부르는 도구 모음. 하위 패키지마다 한 분야입니다.',
    'tools.build': '컴파일, DDL 점검, 정적 점검, 테스트 서버 기동 같은 빌드·검증 도구.',
    'tools.build.sandbox': '개발 결과를 원본과 분리해 안전하게 다루는 샌드박스 경로·산출물·DDL 가드.',
    'tools.build.testserver': '테스트 서버(Tomcat 등) 기동·슬롯·드라이버·실행 계층 관리.',
    'tools.data': '목록 필터, 값 합치기, JSON 쓰기, 데이터 검사 같은 범용 데이터 처리 Tool.',
    'tools.db': '프로젝트 DB 조회 Tool과 위험 SQL 차단.',
    'tools.file': '파일 읽기/쓰기/검색, 마크다운 문서 읽기·템플릿, 문서 형식 검사.',
    'tools.http': '외부 HTTP 호출 Tool.',
    'tools.jenkins': 'Jenkins 빌드 실행 Tool.',
    'tools.knowledge': 'dstone-knowledge의 코드 검색·기능 코드 모으기·문서 읽기 Tool.',
    'tools.project': '프로젝트 리비전 정하기 Tool.',
    'tools.python': '파이썬 스크립트 실행 Tool.',
    'tools.sample': '샘플 Tool(현재 시각).',
    'tools.shell': '셸 명령 실행 Tool.',
    'tools.sql': 'SQL 문법 검사 Tool.',
    'tools.system': '시스템 정보 Tool.',
}

# (업무 기능, 언제 쓰나, 어떻게 동작하나, 핵심 클래스, 관련 API·설정)
FEATURES = [
    ('Workflow 실행', '여러 단계로 된 업무(요청 분석 → 설계 → 개발 → 검증)를 정해 둔 순서대로 자동 진행하고 싶을 때',
     'YAML에 적은 step을 Java 상태 기계가 하나씩 진행합니다. 순서·분기·forEach 병렬·재시도 루프·승인 대기를 Java가 정하고, 각 step 안의 판단만 LLM이 합니다. step 하나가 끝날 때마다 DB에 저장해 멈춘 곳부터 이어 갑니다.',
     ['WorkFlowExecutor', 'WorkFlowThreadPools', 'WorkFlowExecutionStore', 'WorkFlowExecutionService'],
     '<code>POST /api/ai/workflow/{id}/execute</code>, <code>POST /api/ai/workflow/{id}/submit</code>(비동기), <code>GET /api/ai/workflow/executions/{executionId}</code>'),
    ('값 전달(표현식과 state)', 'step 사이에 결과를 넘기거나, 입력에 이전 결과를 끼워 넣을 때',
     '결과는 step의 <code>save</code> 이름으로 state에 저장되고, 뒤 step은 <code>${state.이름.필드}</code>로 읽습니다. 표현식은 값을 읽는 일만 하고 계산·조건은 Java Tool이 맡습니다.',
     ['ContextResolver', 'WorkFlowContext', 'PromptText', 'DecisionText'], '정의 파일의 <code>with</code>, <code>save</code>'),
    ('Agent 호출', 'LLM에게 역할을 주고 한 가지 일을 시킬 때',
     'Agent는 .md 파일(머리말 + 프롬프트)입니다. AgentExecutor가 입력을 스키마로 검증하고, Skill·Tool을 붙여 LLM을 부르고, 답을 출력 스키마로 확인합니다. Tool 호출 횟수·반복·재읽기는 가드가 막습니다.',
     ['AgentExecutor', 'AgentRegistry', 'AgentStepExecutor', 'ToolCallBudgetCallback', 'RepeatCallGuardCallback', 'LlmCallGate'],
     '<code>POST /api/ai/chat</code>, <code>conf/definitions/agents/**</code>'),
    ('Tool 호출', 'LLM이 파일 읽기·DB 조회·컴파일 같은 일을 하거나, Workflow가 LLM 없이 직접 시킬 때',
     '@AiTool이 붙은 클래스의 @Tool 메소드가 도구입니다. 시작할 때 ConfigTool이 찾아 등록하고, LLM 경로와 TOOL step 경로가 모두 ToolCallGate를 지나며 한도·기록·재현 규칙이 적용됩니다.',
     ['ConfigTool', 'ToolExecutor', 'ToolCallGate', 'ToolStepExecutor', 'AiTool'], '<code>tools/**</code> 패키지, Tab2의 “Tool 카탈로그”'),
    ('사람의 승인', '설계·개발 결과를 사람이 확인하고 다음으로 갈지 정할 때',
     'APPROVAL step에서 실행이 WAITING_APPROVAL로 멈추고, 담당 역할의 사람이 선택지(승인·수정·재작성·중지 등)와 의견을 보냅니다. 선택에 따라 routes의 다음 step으로 갑니다. 의견은 엔진이 <code>${arrival}</code>·<code>${decisions}</code>로 뒤 step에 전달합니다.',
     ['ApprovalStepExecutor', 'WorkFlowExecutionService', 'PendingApproval', 'WorkFlowDecisionRequest', 'ExecutionAccessPolicy'],
     '<code>POST /api/ai/workflow/executions/{executionId}/decision</code>'),
    ('일시정지·재개·되감기', '돌고 있는 실행을 잠시 멈추거나, 지난 step으로 돌아가 다시 하고 싶을 때',
     '일시정지는 step 사이에서만 걸립니다. 재개는 멈춘 step부터, 되감기는 고른 step 앞의 state로 되돌려 다시 진행합니다. 서버가 재시작되어도 DB의 상태에서 이어집니다.',
     ['WorkFlowExecutionService', 'WorkFlowExecutionRecovery', 'ResumePoint', 'RewindPoint', 'EngineInstance'],
     '<code>POST …/executions/{executionId}/pause</code>, <code>…/resume</code>, <code>…/rewind</code>'),
    ('정의 파일 읽기·검증·무재시작 편집', 'Workflow·Agent를 고치고 서버 재시작 없이 반영하고 싶을 때',
     '시작할 때 YamlDefinitionLoader가 정의를 읽고 레지스트리가 id 중복·없는 참조·스키마 오류를 검사합니다. 화면(디자이너)에서 고치면 DefinitionService가 검증 후 저장하고 DefinitionReloader가 다시 읽습니다.',
     ['YamlDefinitionLoader', 'WorkFlowRegistry', 'AgentRegistry', 'DefinitionReloader', 'DefinitionService', 'DefinitionRenamer'],
     '<code>/api/ai/definitions/**</code> (check·save·delete·rename·reload)'),
    ('step 재현 시험', 'Agent·Tool을 고친 뒤 지난 실행의 step을 같은 입력으로 다시 돌려 결과를 비교할 때',
     'StepSnapshotRecorder가 step의 입력·출력을 남기고, ReplayService가 샌드박스에서 같은 입력으로 다시 실행합니다. 밖을 바꾸는 Tool은 @ReplaySafe가 없으면 막습니다.',
     ['ReplayService', 'ReplaySandbox', 'ReplayGate', 'StepSnapshotRecorder'], '<code>/api/ai/replay/executions/{executionId}</code>, <code>/api/ai/replay/jobs/{replayId}</code>'),
    ('프로젝트 관리·리비전', '고객 프로젝트의 소스·DB·빌드 정보를 등록하고, 실행마다 같은 소스 버전을 쓰게 할 때',
     '프로젝트(소스 위치, 형상관리, 개발 DB, 테스트 계정)를 저장하고, [Build]가 소스를 받아 빌드해 리비전으로 보관합니다. Workflow는 resolveProjectRevision으로 리비전을 고정해 끝까지 씁니다.',
     ['ProjectStore', 'ProjectBuildService', 'ProjectController', 'ProjectRevisionTool'], '<code>/api/ai/projects</code>'),
    ('테스트 서버 기동·검증', '개발 결과를 실제로 띄워 화면과 DB로 동작을 확인할 때',
     '리비전과 개발 결과를 합쳐 Tomcat을 띄우고, 개발 DB는 커밋하지 않는 연결로 써서 끝나면 원복합니다. 검증 Agent가 브라우저·DB Tool로 확인합니다.',
     ['TestServerTool', 'TestServerRegistry', 'TestServerSlots', 'TomcatBase', 'DbQueryTool'], '<code>startTestServer</code> Tool'),
    ('컴파일·형식 검사', '사람이 보기 전에 기계로 잡을 수 있는 오류를 먼저 잡을 때',
     'JavaCompileTool이 바뀐 파일만 컴파일하고, StaticCheckTool·ScreenCheck가 XML·JSP·JS 형식을, DocumentCheckTool이 문서 표·코드블록·DDL을 검사합니다.',
     ['JavaCompileTool', 'StaticCheckTool', 'ScreenCheck', 'DocumentCheckTool', 'DdlCheckTool'], ''),
    ('파일 기록과 문서 팝업', '실행 중 step이 만든 문서를 화면에서 바로 보고 싶을 때',
     'WorkFlowFileRecorder가 step이 읽고 쓴 파일을 기록하고, WorkFlowFileService가 화면 팝업·ZIP 내려받기를 처리합니다.',
     ['WorkFlowFileRecorder', 'WorkFlowFileStore', 'WorkFlowFileService', 'WorkFlowDeliverableService'], ''),
    ('코드 분석·RAG 연동', 'Agent가 기존 소스의 구조(화면→주소→메소드→SQL)를 알아야 할 때',
     'KnowledgeClient가 dstone-knowledge에 HTTP로 묻고, KnowledgeTool·KnowledgeFeatureTool·KnowledgeDocTool이 Agent·TOOL step용 도구로 감쌉니다.',
     ['KnowledgeClient', 'KnowledgeTool', 'KnowledgeFeatureTool', 'KnowledgeDocTool'], '<code>dstone.ai.tool.knowledge.*</code>'),
    ('MCP 서버 연결', '외부 MCP 서버의 도구를 Agent가 쓰게 할 때',
     'mcp/*.yml에 적은 서버에 ConfigMcp가 연결하고, 가져온 도구는 일반 Tool과 같은 방식으로 등록됩니다.',
     ['ConfigMcp', 'McpServerRegistry', 'McpServerSessions', 'McpServerDefinition'], '<code>conf/definitions/mcp/**</code>'),
    ('인증·호출 제한·권한', 'API를 보호하고, 누가 실행을 조작·승인할 수 있는지 정할 때',
     'ApiKeyAuthFilter(X-API-Key), RateLimitFilter(빈도 제한)가 요청을 거릅니다. 실행 조작·승인은 ExecutionAccessPolicy가 정하고, SM 업무는 SmAccessPolicy로 연결합니다.',
     ['ApiKeyAuthFilter', 'RateLimitFilter', 'RequesterContext', 'ExecutionAccessPolicy', 'SmAccessPolicy'],
     '<code>dstone.ai.security.*</code>'),
    ('채팅 API와 대화 기억', 'Workflow 없이 Agent와 바로 대화할 때',
     'ChatController가 Agent를 골라 AgentExecutor로 부르고, 대화 기록은 Redis(RedisChatMemoryRepository)에 세션별로 보관합니다.',
     ['ChatController', 'RedisChatMemoryRepository', 'AgentExecutor'], '<code>GET/POST /api/ai/chat</code>'),
    ('SM 요청 처리 화면', '현업이 요청서를 쓰고 sm-workflow를 돌려 결과를 확인하는 업무 화면',
     'SmController가 화면 요청을 받아 요청서·첨부를 저장하고(SmRequestService), SmRunService가 검토용·본 실행으로 sm-workflow를 시작합니다. 엔진은 SM을 모르고 이 패키지가 연결합니다.',
     ['SmController', 'SmRequestService', 'SmRunService', 'SmSplitService', 'SmAssistService', 'SmChatService'], '<code>/console/sm/**</code>'),
]


def camel_words(name):
    return re.sub(r'([a-z0-9])([A-Z])', r'\1 \2', name).split()


_VERB = [
    ('get', '을(를) 돌려줍니다'), ('is', '인지 확인해 true/false로 알려 줍니다'), ('has', '이(가) 있는지 확인합니다'),
    ('set', '을(를) 설정합니다'), ('find', '을(를) 찾아 돌려줍니다'), ('search', '을(를) 검색합니다'),
    ('list', ' 목록을 돌려줍니다'), ('load', '을(를) 읽어 옵니다'), ('read', '을(를) 읽습니다'), ('save', '을(를) 저장합니다'),
    ('store', '을(를) 저장합니다'), ('put', '을(를) 넣어 둡니다'), ('write', '을(를) 씁니다'), ('delete', '을(를) 지웁니다'),
    ('remove', '을(를) 지웁니다'), ('create', '을(를) 새로 만듭니다'), ('build', '을(를) 조립해 만듭니다'), ('make', '을(를) 만듭니다'),
    ('validate', '이(가) 올바른지 검사합니다'), ('check', '을(를) 점검합니다'), ('resolve', '을(를) 해석해 실제 값을 정합니다'),
    ('run', '을(를) 실행합니다'), ('execute', '을(를) 실행합니다'), ('start', '을(를) 시작합니다'), ('stop', '을(를) 멈춥니다'),
    ('parse', '을(를) 해석해 구조로 바꿉니다'), ('to', '(으)로 바꿉니다'), ('as', '(으)로 바꿔 줍니다'), ('update', '을(를) 고칩니다'),
    ('mark', '표시를 남깁니다'), ('apply', '을(를) 적용합니다'), ('handle', '을(를) 처리합니다'), ('process', '을(를) 처리합니다'),
    ('init', '을(를) 준비합니다'), ('add', '을(를) 더합니다'), ('append', '을(를) 뒤에 덧붙입니다'), ('count', ' 개수를 셉니다'),
    ('notify', '을(를) 알립니다'), ('call', '을(를) 호출합니다'), ('send', '을(를) 보냅니다'), ('render', '을(를) 그려 문자열로 만듭니다'),
    ('format', '을(를) 보기 좋은 형태로 바꿉니다'), ('normalize', '을(를) 일정한 형태로 맞춥니다'), ('merge', '을(를) 합칩니다'),
    ('copy', '을(를) 복사합니다'), ('clear', '을(를) 비웁니다'), ('reset', '을(를) 처음 상태로 되돌립니다'), ('close', '을(를) 닫습니다'),
    ('open', '을(를) 엽니다'), ('wait', '을(를) 기다립니다'), ('log', '을(를) 기록합니다'), ('filter', '을(를) 걸러냅니다'),
    ('collect', '을(를) 모읍니다'), ('extract', '을(를) 뽑아 냅니다'), ('compile', '을(를) 컴파일합니다'), ('verify', '을(를) 확인합니다'),
    ('should', '해야 하는지 판단합니다'), ('can', '할 수 있는지 판단합니다'), ('on', ' 일이 생겼을 때 불립니다'), ('with', '을(를) 더해 새 값을 만듭니다'),
    ('ensure', '이(가) 갖춰져 있게 합니다'), ('try', '을(를) 시도합니다'), ('pick', '을(를) 고릅니다'), ('select', '을(를) 고릅니다'),
]


def guess_method_desc(name, rtype, is_ctor, cls):
    if is_ctor:
        return '<%s> 객체를 만들 때 필요한 값을 받아 채웁니다.' % cls
    ws = camel_words(name)
    if not ws:
        return name + ' 기능입니다.'
    v = ws[0].lower()
    rest = ''.join(ws[1:])
    for verb, tail in _VERB:
        if v == verb:
            if rest:
                return '“%s”%s' % (rest[0].lower() + rest[1:], tail)
            return '이 클래스의 %s 동작입니다.' % verb
    return '%s 기능을 수행합니다.' % name


def guess_field_desc(name, rtype, is_enum_const, cls):
    if is_enum_const:
        return '%s의 값 하나(%s).' % (cls, name)
    ws = camel_words(name)
    return '%s 타입의 값 “%s”입니다.' % (rtype, name)


def guess_class_desc(name, kind, ext, impl):
    if name.endswith('Controller'):
        return 'HTTP 요청을 받아 서비스에 넘기는 컨트롤러입니다.'
    if name.endswith('Service'):
        return '업무 처리를 맡는 서비스입니다.'
    if name.endswith('Tool'):
        return 'Agent·TOOL step이 부르는 도구 모음입니다.'
    if name.endswith('Store'):
        return '데이터를 저장하고 읽어 오는 저장소입니다.'
    if name.endswith('Registry'):
        return '정의를 id로 찾아 주는 보관소입니다.'
    if name.endswith('Executor'):
        return '무언가를 실제로 실행하는 클래스입니다.'
    if name.endswith('Request'):
        return '요청으로 받는 데이터 묶음입니다.'
    if name.endswith('Response') or name.endswith('Result') or name.endswith('Summary') or name.endswith('Detail'):
        return '응답으로 돌려주는 데이터 묶음입니다.'
    if name.endswith('Definition'):
        return '정의 파일의 내용을 담는 객체입니다.'
    if name.endswith('Filter'):
        return '요청이 컨트롤러에 닿기 전에 지나가는 필터입니다.'
    if name.endswith('Advisor'):
        return 'LLM 호출 앞뒤에 끼어드는 Advisor입니다.'
    if name.startswith('Config'):
        return '스프링 설정을 조립하는 클래스입니다.'
    if kind == 'enum':
        return '정해진 값들 중 하나를 고르게 하는 열거형입니다.'
    if kind == 'record':
        return '값 묶음을 담는 레코드입니다.'
    if kind == 'interface':
        return '구현체가 지켜야 할 약속(인터페이스)입니다.'
    return '%s 클래스입니다.' % name


# 소스에 설명(Javadoc)이 없는 메소드를 손으로 채운 사전. 키는 "소속 클래스 이름.메소드 이름"(안쪽 클래스는 안쪽 이름만).
# 소스에 Javadoc이 생기면 그쪽이 먼저 쓰이므로 여기서 지워도 됩니다. 새 메소드가 짐작 설명으로 나오면 여기에 더합니다.
PKG_DESC.update({
    'tools.remediation': '검출 목록(정적 분석·의존성 점검 결과)을 읽어 묶고, 판정에 쓸 사실을 모으고, 고친 뒤 확인하는 검출 목록 일괄 조치 Tool입니다.',
    'tools.remediation.format': '검출 결과 파일 형식별 읽기(SARIF, 고정 형식, 매핑으로 읽는 형식)입니다. 읽은 것을 한 가지 검출 항목 모양으로 바꿉니다.',
    'tools.remediation.recipe': '정해진 고치기 규칙(recipe)과 검출 억제 주석을 파일에 적용하는 부분입니다. 언어별 처리를 따로 둡니다.',
})

METHOD_DESC = {
    'McpFileLinks.inline': 'MCP 도구 결과(JSON 목록)에서 지정한 이름의 파일 링크를 찾아, 작업 폴더 안의 실제 파일 내용을 그 자리에 풀어 넣습니다. 바꿀 것이 없거나 읽지 못하면 받은 결과를 그대로 돌려줍니다.',
    'McpFileLinks.inlineText': '글 한 덩어리 안의 [이름](경로) 링크 중 지정한 이름의 것을 찾아, 작업 폴더 밖이거나 파일이 아니면 건너뛰고, 읽을 수 있으면 파일 내용으로 바꿔 넣습니다. 너무 긴 파일은 잘라서 넣습니다.',
    'McpServerSessions.dispatch': 'MCP Tool 호출 한 번을 어느 접속으로 보낼지 정해 실행합니다. 접속을 나누지 않는 서버는 공용 접속 하나를 차례로 쓰고, 실행(execution)별 접속이면 그 실행 전용 접속을 만들어 씁니다.',
    'DecisionText.close': '지금까지 모은 의견 글을 앞뒤 공백을 떼어 결정 항목의 comment에 담습니다. 결정이나 글이 없으면 아무것도 하지 않습니다.',
    'StepRef.hashCode': '같은 step인지 가릴 때 실행 id·step id·반복 순번만 씁니다. 항목 id는 equals처럼 여기서도 뺍니다.',
    'ToolCallObserver.after': 'Tool 호출이 끝난 뒤 불립니다. Tool 이름, 받은 인자, 결과(비밀값은 가려짐), 부른 실행과 step을 알려 줍니다. Workflow 밖에서 불렸다면 step 정보는 null입니다.',
    'WorkFlowExecutionStore.setDataSource': '스프링이 DataSource를 넣어 줄 때 불립니다. 실행 상태를 저장할 때 쓸 트랜잭션 도구를 이 DataSource로 만들어 둡니다.',
    'ReplayChecksTool.cut': '글이 주어진 길이보다 길면 그 길이까지만 잘라 돌려줍니다.',
    'ReplayChecksTool.oneLine': '줄바꿈을 공백으로 바꿔 한 줄로 만듭니다. 로그 한 줄에 담을 때 씁니다.',
    'ReplayChecksTool.intProperty': '테스트 서버 설정에서 이름에 맞는 정수 값을 읽습니다. 없거나 1보다 작으면 기본값을 씁니다.',
    'ReplayChecksTool.callerOf': 'Tool을 부른 사람(호출자) 식별값을 ToolContext에서 꺼냅니다. 없으면 빈 글입니다.',
    'ReplayChecksTool.stringList': '목록이 오면 원소를 모두 글로 바꾼 목록으로, 목록이 아니면 빈 목록으로 돌려줍니다.',
    'ReplayChecksTool.shorten': '글이 길면 앞부분만 두고 끝에 "…(생략)"을 붙입니다. 글이 없으면 빈 글입니다.',
    'TestServerService.append': '파일이나 폴더 하나의 경로·크기·수정 시각을 이어 붙여 "지문" 글을 만듭니다. 폴더는 안쪽까지 이름 순서대로 돌며, 소스가 바뀌었는지 가릴 때 씁니다.',
    'TestServerRegistry.sortBySequence': '재료 기록 목록을 쓴 순서(seq)대로, 같으면 시각(at) 순으로 줄 세웁니다.',
    'TestServerRegistry.sequenceOf': '기록 하나에서 쓴 순번(seq)을 숫자로 꺼냅니다. 없으면 0입니다.',
    'TableTool.text': '표의 줄에서 칸 하나를 앞뒤 공백 없는 글로 꺼냅니다. 칸이 없으면 빈 글입니다.',
    'TableTool.toInt': '값을 정수로 읽습니다. 비었거나 숫자가 아니면 null입니다.',
    'DbQueryTool.quote': '테이블·컬럼 이름 안의 따옴표 문자를 빼고, DB 종류에 맞는 따옴표로 감쌉니다. 이름에 섞인 따옴표로 SQL이 깨지는 일을 막습니다.',
    'DecisionSectionTool.syncDecisions': '문서의 결정 필요 사항 절과 결정 목록 파일을 서로 맞춥니다. 절의 항목을 목록에 합치고, 승인 의견의 답을 반영한 뒤, 열린 항목과 답한 항목을 각 절에 다시 그려 문서에 씁니다. 결과는 목록을 글로 풀어 돌려줍니다.',
    'DecisionSectionTool.crlf': '문서가 CRLF 줄바꿈을 쓰는지 파일 바이트로 직접 확인합니다. 읽지 못하면 아니라고 봅니다.',
    'DecisionSectionTool.answers': '승인 의견 글에서 "- 항목" 줄과 그 아래 "==>> 답" 줄을 짝지어 [항목, 답] 목록으로 뽑습니다.',
    'DecisionSectionTool.find': '의견에 적힌 항목 제목에 해당하는 결정을 목록에서 찾습니다. [D-번호]가 있으면 번호로, 없으면 종류·대상 키로 찾습니다.',
    'DecisionSectionTool.hasExplicit': '같은 대상에 대해 사람이 직접 고른 답이 이미 있는 다른 항목이 있는지 확인합니다.',
    'DecisionSectionTool.byId': '결정 목록에서 번호(D-nn)가 같은 항목을 찾습니다. 없으면 null입니다.',
    'DecisionSectionTool.byKey': '결정 목록에서 같은 질문을 가르는 키가 같은 항목을 찾습니다. 없으면 null입니다.',
    'DecisionSectionTool.nextId': '가장 큰 번호 다음 번호를 D-nn 모양으로 새로 만듭니다.',
    'DecisionSectionTool.documentsOf': '결정 항목이 나온 문서 목록을 꺼냅니다.',
    'DecisionSectionTool.draw': '결정 목록을 보고 문서의 절을 다시 그립니다. 열린 항목은 결정 필요 사항 절에, 답한 항목과 기록은 확정한 결정 절에 적습니다. 다시 그린 전체 글을 돌려줍니다.',
    'DecisionSectionTool.listing': '결정 목록을 "- [번호] (상태: 답) 내용" 줄로 풀어 글 하나로 돌려줍니다. 옵션을 켜면 종류가 정해지지 않은 열린 항목은 뺍니다.',
    'Keys.about': '항목 첫 줄에서 정규식으로 대상(무엇에 대한 질문인지)을 읽습니다. 정규식이 없거나 맞지 않으면 null입니다.',
    'Keys.key': '항목 첫 줄로 같은 질문을 가르는 키를 만듭니다. 종류에 맞으면 "종류|값", 맞는 종류가 없으면 공백을 뺀 글로 만듭니다.',
    'Section.find': '문서에서 제목이 맞는 절을 찾아 그 범위와 항목을 읽어 둡니다. 코드 블록 안의 제목은 건너뜁니다.',
    'Section.read': '절 본문을 줄마다 읽어 항목 글, 표 여부, "없음" 아래 기록을 나눠 담습니다.',
    'Section.add': '읽던 항목 하나를 마무리해 항목 목록이나 기록 목록에 넣습니다. "없음"으로 시작하는 항목은 넣지 않습니다.',
    'DocumentCheckTool.cut': '바뀐 곳을 적은 글이 너무 길면 한도에서 자르고 "나머지는 파일을 직접 읽어 보십시오" 안내를 붙입니다.',
    'FileSetTool.selected': '"only" 인자(쉼표로 나눈 파일 또는 폴더 목록)에 이 경로가 들어 있는지 봅니다. 비어 있으면 모두 선택으로 봅니다. 폴더는 "/"로 끝나게 적습니다.',
    'RowChanges.changed': '같은 ID의 표 줄이 바뀐 것을 "칸 이름: 전 → 후" 줄로 적습니다. 바뀌지 않은 칸은 적지 않습니다.',
    'RowChanges.one': '짝이 없는 줄 하나를 절 이름과 함께 "새로 생김" 또는 "없어짐" 같은 말을 붙여 적습니다.',
    'RowChanges.cells': '마크다운 표의 한 줄을 칸 목록으로 쪼갭니다. 양 끝의 | 와 칸 앞뒤 공백은 떼고, \\| 는 칸 구분으로 보지 않습니다.',
    'ImpactCandidates.keepLine': '영향 후보에 도달한 메소드일 때만, 그 메소드의 근거 줄(파일:줄, 코드 한 줄, 어디서 왔는지)을 목록에 모아 둡니다.',
}
