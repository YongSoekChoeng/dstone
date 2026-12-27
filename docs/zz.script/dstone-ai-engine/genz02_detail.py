# -*- coding: utf-8 -*-
"""Z02 문서의 step 팝업에 들어가는 '자세한 설명'.

step마다 D[id] = dict(inp=[받는 것], do=[하는 일(차례대로)], out=[남기는 것], stop=[막히면·갈림길], ex='예', tip='헷갈리기 쉬운 점')
글 안의 `백틱`은 <code>로, {stepNN}은 그 step의 이름(「판정 확인」 같은 모양)으로 바뀐다.
정의 파일(finding-remediation-workflow.yml)과 Tool 소스를 읽고 쓴 글이다. step 동작을 바꾸면 여기도 같이 고친다.
"""

REQ = '작업 폴더의 요청서 `00.request.md`(입력으로 받은 폴더 경로 뒤에 `/00.request.md`를 붙인 파일)'


def read_section(heading, key, optional, use, empty=None, ex=None):
    d = dict(
        inp=[REQ],
        do=['요청서 안에서 `## %s` 제목을 찾는다. 글자가 똑같은 제목을 먼저 찾고, 없으면 번호·굵은 글씨 같은 꾸밈을 뗀 모양이 같은 제목을 찾는다.' % heading,
            '그 제목 다음 줄부터 같은 수준의 다음 `##` 제목 앞까지를 내용으로 잡는다. 앞뒤 빈 줄과 공백은 뗀다.',
            '내용 글을 그대로 `state.%s`에 담는다.' % key],
        out=['`state.%s`: 요청서에 적힌 글(문자열 하나). %s' % (key, use)],
    )
    if optional:
        d['stop'] = ['선택 칸이다(`optional: true`). 제목이 없거나 제목 아래가 비어 있으면 실패하지 않고 빈 글을 담고 다음으로 간다. %s' % (empty or ''),
                     '요청서 파일 자체를 읽지 못하면 선택 칸이어도 실패하고 Workflow가 FAIL로 끝난다.']
    else:
        d['stop'] = ['필수 칸이다. 요청서가 없거나, 제목이 없거나, 제목 아래가 비어 있으면 이 step이 실패하고 Workflow가 바로 FAIL로 끝난다(`onFailure: FAIL`).',
                     '글이 들어 있어도 값이 맞는지는 여기서 보지 않는다. 값 확인은 {step02}가 한다.']
    if ex:
        d['ex'] = ex
    return d


def pick_kind(kind, key, meaning, empty, ex):
    return dict(
        inp=['`state.listRows`: {step38}가 읽어 둔 `값 목록` 표. 한 줄이 `{kind, value}` 하나다.'],
        do=['표의 모든 줄 중 `kind`(종류 칸)가 정확히 `%s`인 줄만 남긴다.' % kind,
            '남은 줄에서 `value`(값 칸)만 뽑아 문자열 목록으로 만든다. 표에 같은 종류가 여러 줄이면 줄 순서대로 여러 개가 된다.'],
        out=['`state.%s`: %s 문자열 목록. 해당하는 줄이 없으면 빈 목록이다.' % (key, meaning)],
        stop=[empty],
        ex=ex,
    )


D = {}

# ---------------------------------------------------------------- 요청서 읽기
D['step01'] = read_section('프로젝트ID', 'projectId', False,
                           '뒤에서 세 군데에 쓴다. 사실 덧붙이기가 dstone-knowledge에서 이 프로젝트의 코드 분석 결과를 찾을 때, 판정·수정 Agent가 프로젝트 전용 Skill(`projects/<프로젝트ID>/**`)을 고를 때, 보고서 머리글.',
                           ex='요청서에 `## 프로젝트ID` 다음 줄로 `sample-project`라고 적혀 있으면 `state.projectId`는 `"sample-project"`가 된다.')
D['step33'] = read_section('가이드 문서 묶음', 'guideBundle', False,
                           '판정·수정·레시피 Agent가 "이 검출은 이렇게 고치는 것이 안전하다"는 근거 문서를 knowledge에서 찾을 때 이 이름의 문서 묶음 안에서만 찾는다.',
                           ex='`## 가이드 문서 묶음` 아래에 `security-guide`라고 적어 두면 Agent는 그 이름으로 올려 둔 수정 가이드 문서만 검색한다. 그 이름의 묶음이 아직 올라가 있지 않으면 Agent가 근거를 찾지 못한다.')
D['step34'] = read_section('소스 루트', 'sourceRoot', False,
                           '대상 앱 소스가 있는 폴더의 절대경로다. 이 Workflow는 이 폴더를 읽기만 하고 절대 고치지 않는다.',
                           ex='`D:/work/sample-app`처럼 절대경로를 적는다. 작업 폴더(입력)는 이 폴더 밖에 있어야 한다. 기준선·재점검 단계가 소스 전체를 작업 사본으로 복사하는데, 작업 폴더가 소스 안에 있으면 복사본이 복사본을 다시 복사하게 되기 때문이다.')
D['step35'] = read_section('빌드 명령', 'buildCommand', True,
                           '작업 사본(소스를 복사한 폴더) 안에서 그대로 실행하는 한 줄 명령이다.',
                           empty='빌드 명령이 없으면 기준선은 이미 있는 빌드 결과만 보고, 컴파일 확인은 고친 파일만 따로 컴파일해 보는 방식으로 줄어든다.',
                           ex='`mvn -o -q -DskipTests package`처럼 적는다. Windows면 `cmd.exe /c`로, Linux면 `/bin/sh -c`로 실행하므로 `.bat`·`.sh` 파일 경로를 적어도 된다. 비밀처럼 보이는 이름의 환경 변수는 명령에 넘기지 않는다.')
D['step36'] = read_section('재점검 명령', 'scanCommand', True,
                           '고친 뒤 점검 도구를 다시 돌려 "사라진 검출"을 세는 데 쓴다.',
                           empty='재점검 명령이 없으면 고친 효과(사라짐·남음·새로 생김)를 숫자로 세지 못하고 보고서에 "재점검과 비교는 건너뛰었다"고만 남는다.',
                           ex='명령 안에 `{workDir}`(고친 파일을 덮어쓴 작업 사본)와 `{scanDir}`(재점검 결과를 써야 할 폴더)를 적어 두면 실행할 때 실제 경로로 바뀐다. 예: `rescan.bat {workDir} {scanDir}`. 점검 도구가 다른 PC에 있으면 그 PC로 넘기는 명령을 적으면 된다.')
D['step37'] = read_section('판정 저장 폴더', 'storeDir', True,
                           '지난 실행에서 쌓아 둔 걸러내기 판정과 레시피를 읽고 쓰는 폴더다.',
                           empty='저장 폴더가 없으면 지난 판정을 쓰지 못하고(매번 모든 묶음을 새로 판정) 마지막의 저장 step도 아무것도 쓰지 않는다.',
                           ex='이 폴더에는 `finding-policy.json`(걸러내기 판정)과 시각 이름의 하위 폴더(레시피)가 쌓인다. 같은 앱을 계속 조치한다면 같은 폴더를 계속 적어 두는 것이 좋다.')
D['step77'] = read_section('확인 명령', 'checkCommand', True,
                           '조치가 끝난 뒤 마지막 작업 사본에서 돌려 "고치고 나서도 앱의 시험이 통과하는가"를 본다.',
                           empty='확인 명령이 없으면 {step28}가 `skipped`로 그냥 지나간다.',
                           ex='`mvn -o -q test`처럼 단위 시험을 돌리는 명령을 적는다.')

D['step38'] = dict(
    inp=[REQ + '의 `## 값 목록` 표'],
    do=['`## 값 목록` 제목 아래의 마크다운 표를 찾는다.',
        '표의 첫 줄(머리글)에서 `종류` 칸과 `값` 칸의 위치를 찾는다. 이 이름이 정확히 맞아야 한다.',
        '표의 각 줄을 `{kind: 종류 칸, value: 값 칸}` 한 건으로 바꿔 목록을 만든다.'],
    out=['`state.listRows`: `{kind, value}` 목록. 뒤의 "고르기" step들이 이 목록을 종류별로 나눈다.'],
    stop=['선택 칸이다. 표가 없으면 빈 목록이 담긴다. 그러면 뒤의 고르기 step이 모두 빈 목록을 얻고, 필수인 `예외 형식`이 비어 {step02}에서 걸린다.'],
    ex='표가 이렇게 적혀 있으면\n| 종류 | 값 |\n|---|---|\n| 저장소 | https://repo.example.com/maven2 |\n| 예외 형식 | sarif |\n목록은 `[{kind:"저장소", value:"https://repo.example.com/maven2"}, {kind:"예외 형식", value:"sarif"}]`이 된다.',
    tip='종류마다 요청서 칸을 따로 만들지 않고 표 하나로 받는다. 새 종류가 생겨도 요청서 모양이 바뀌지 않는다.')
D['step39'] = pick_kind('저장소', 'repositories', '라이브러리가 실제로 배포돼 있는지 확인할 저장소 주소(Maven 저장소, `npm:` 으로 시작하는 npm 저장소)의',
                        '비어 있으면(폐쇄망 등) 해결 버전이 실제로 배포돼 있는지 확인하지 않는다. 계산으로 나온 해결 버전을 그대로 믿는다.',
                        '`https://repo.example.com/maven2`, `npm:https://registry.example.com`처럼 적는다. 사실 덧붙이기와 라이브러리 버전 바꾸기가 "해결 버전 이상이면서 실제로 배포된 가장 낮은 정식 버전"을 고를 때 이 주소들을 조회한다.')
D['step40'] = pick_kind('라이브러리 폴더', 'libDirs', '빌드 파일 없이 jar를 폴더에 두고 쓰는 앱의 jar 폴더 경로',
                        '비어 있으면 jar만으로 현재 버전을 알아내는 경로는 쓰지 않고, 점검 결과와 빌드 파일이 알려 주는 버전만 쓴다.',
                        'jar 파일 안의 `MANIFEST.MF`·`pom.properties`에서 이름과 버전을 읽는 데 쓴다. 사실 덧붙이기와 레시피 적용(레시피가 타입을 풀 때 jar를 참고)이 이 폴더를 본다.')
D['step41'] = pick_kind('의존성 트리', 'dependencyFiles', '`dependency:tree` 같은 명령이 만든 의존성 트리 파일 경로',
                        '비어 있으면 "이 라이브러리가 어떤 직접 의존성을 통해 들어왔는가"를 알 수 없어, 조치 경로를 빌드 파일만 보고 추정한다.',
                        'Tool이 Maven을 직접 돌리지 않는다. 사람이 미리 만들어 둔 트리 파일을 읽어 "누가 이 라이브러리를 끌고 왔는지(조치 경로)"와 `dependencyScope`(runtime·dev·test·provided)를 알아낸다.')
D['step42'] = pick_kind('빌드 결과', 'outputPaths', '빌드 결과가 생기는 위치(class 폴더, jar, war)의',
                        '비어 있으면 기준선은 빌드 결과가 소스보다 새것인지 알 수 없다(`unknown`). 빌드 명령도 없으면 기준선이 신뢰도 낮음으로 나온다.',
                        '`target/classes`처럼 소스 루트 기준 상대경로로 적는다. 기준선이 "빌드 결과가 소스보다 새것인가"와 "소스에 있는데 class가 없는 것"을 볼 때 쓴다.')
D['step43'] = pick_kind('정책 파일', 'policyFiles', '고치지 않기로 미리 정해 둔 정책 파일(YAML) 경로',
                        '비어 있으면 요청서 정책 없이, 지난 실행에서 저장한 걸러내기 판정만 미리 적용된다.',
                        '정책 파일은 "이런 규칙·경로·레이어의 검출은 고치지 않는다"를 적은 파일이다. 여기에 걸린 검출은 판정(LLM)을 거치지 않고 곧바로 걸러내기로 처리된다. 파일 앞쪽 정책이 우선한다.')
D['step44'] = pick_kind('예외 형식', 'suppressionFormats', '걸러내기 결과를 어떤 예외 설정 파일로 쓸지 정한 형식 이름',
                        '이 목록은 필수다. 비어 있으면 {step02}에서 걸려 FAIL로 끝난다.',
                        '`findbugs-filter`, `dependency-check-xml`, `sonar-properties`, `sarif` 중에서 현장이 쓰는 점검 도구에 맞게 여러 줄 적는다. 걸러낸 검출은 각 형식으로 한 파일씩 만들어진다.')
D['step76'] = pick_kind('변환 규칙', 'mappingFiles', '이전 실행에서 승인한 변환 규칙 파일(또는 규칙이 든 폴더) 경로',
                        '비어 있어도 된다. 그러면 SARIF·Dependency-Check·SonarQube처럼 엔진이 이미 아는 형식만 바로 변환하고, 처음 보는 형식이 나오면 규칙 초안을 AI가 새로 쓴다.',
                        '처음 보는 형식은 AI가 변환 규칙을 쓰고 사람이 승인한다. 승인한 규칙은 `remediation/formats`에 남는다. 그 파일 경로를 이 칸에 적어 두면 다음 실행부터는 초안·승인 없이 곧바로 같은 규칙으로 변환한다.')

D['step02'] = dict(
    inp=['`state.projectId`, `state.guideBundle`, `state.sourceRoot`, `state.suppressionFormats`(앞 step들이 읽은 요청서 값)', '입력 폴더의 `scan` 폴더'],
    do=['꼭 있어야 하는 칸 네 개가 비어 있지 않은지 본다: 프로젝트ID, 가이드 문서 묶음, 소스 루트, 값 목록의 예외 형식.',
        '소스 루트 폴더와 `<작업 폴더>/scan` 폴더가 실제로 있는지 본다.',
        '걸린 항목이 하나도 없으면 `ok`, 하나라도 있으면 `problem`으로 길을 낸다.'],
    out=['`state.requestCheck`: 검사 결과와 걸린 항목 목록'],
    stop=['`ok` → {step03}로 간다.', '`problem` → 바로 FAIL로 끝난다. 아무 파일도 쓰지 않았고 LLM도 부르지 않았으므로 요청서를 고쳐 다시 시작하면 된다.'],
    tip='요청서 값 문제는 가장 앞에서 막는다. 판정에 돈과 시간을 쓴 뒤에 "예외 형식이 비어 있었다"를 알게 되면 낭비이기 때문이다.')

# ---------------------------------------------------------------- 기준선
D['step03'] = dict(
    inp=['`state.sourceRoot`(원본 소스)', '`state.buildCommand`(없을 수 있음)', '`state.outputPaths`(빌드 결과 위치 목록, 없을 수 있음)', '쓸 곳: `<작업 폴더>/remediation/baseline`'],
    do=['빌드 명령이 있으면 소스 루트 전체를 `baseline/work`로 복사하고, 그 사본 안에서 빌드 명령을 돌린다(최대 30분). 빌드 출력은 `baseline/build.log`에 남는다. 원본은 건드리지 않는다.',
        '빌드 명령이 없으면 원본에 이미 있는 빌드 결과만 본다.',
        '빌드 결과(`outputPaths`)가 소스 파일보다 새것인지 따진다: `fresh`(새것) / `stale`(소스가 더 새것) / `unknown`(알 수 없음).',
        '빌드가 실패했으면 빌드 출력에서 오류가 난 소스 파일을 찾아, 전체 소스 파일 수에 대한 비율(`errorRatio`)을 계산한다.',
        '소스에는 있는데 class가 없는 것(`missingClasses`)을 센다.',
        '신뢰도를 정한다. 아래 넷 중 하나라도 해당하면 `lowTrust`, 아니면 `ok`.'],
    out=['`state.baseline`: `freshness`, `errorRatio`, `errorFiles`, `sourceFiles`, `classCount`, `missingClasses`, `buildPassed`, `buildErrors`, `workDir`, `outputFile`',
         '`baseline/baseline.json`: 위 내용의 자세한 판(오류 난 파일 이름들, class 목록 등)'],
    stop=['`lowTrust`가 되는 경우: 빌드 결과가 소스보다 오래됨 / 오류 난 소스 비율이 한도(기본 5%)를 넘음 / 빌드가 실패했는데 어느 파일 때문인지 알 수 없음 / 빌드 명령도 없고 빌드 결과의 새로움도 알 수 없음.',
          '`ok` → {step75}로 간다.', '`lowTrust` → {step04}에서 사람이 계속할지 정한다.'],
    ex='소스 파일 200개 중 빌드 출력에서 오류가 난 파일이 4개면 `errorRatio`는 0.02(2%)라 한도 안이다. 12개면 0.06(6%)이라 `lowTrust`가 된다.',
    tip='이 기준선이 나중에 재점검 비교의 바탕이다. "고쳐서 사라졌다"와 "원래 점검 도구가 못 봤다"를 가르려면 고치기 전 빌드 결과가 믿을 만해야 한다.')
D['step04'] = dict(
    inp=['{step03}가 만든 `state.baseline`', '승인 화면에는 다음 네 가지가 안내로 나온다: 빌드 결과의 상태, 오류가 난 소스 비율, 빌드 오류, 상세 파일 경로'],
    do=['Workflow가 여기서 멈추고 실행 상태가 `WAITING_APPROVAL`이 된다. 실행 스레드는 놓아 주고, 사람이 결정하면 그 자리에서 이어 간다.',
        '담당 역할은 `ARCHITECT`다. 사람은 안내를 읽고 `계속` 또는 `중지`를 고른다.'],
    out=['`state.baselineApproval`: 사람이 고른 결정(과 적은 의견)'],
    stop=['`계속` → 신뢰도가 낮은 줄 알고 {step75}로 진행한다. 이후의 재점검 숫자(사라짐·새로 생김)는 부정확할 수 있다.',
          '`중지` → STOP으로 끝난다. 빌드 명령이나 소스를 손본 뒤 새로 실행하면 된다.'],
    tip='이 step은 기준선이 `lowTrust`일 때만 지나간다. `ok`면 {step03}가 곧장 {step75}로 간다.')

# ---------------------------------------------------------------- 결과 형식과 변환 규칙
D['step75'] = dict(
    inp=['`<작업 폴더>/remediation/formats` 폴더'],
    do=['이 폴더를 통째로 지운다. 폴더가 없으면 아무 일도 하지 않고 지나간다.'],
    out=['없음. 지워졌다는 사실만 남는다(state에 저장하지 않는다).'],
    stop=['지우지 못해도 실패로 보지 않고 {step05}로 간다(`onFailure`도 같은 곳).'],
    tip='처음 한 번만 지나는 길목이다. 변환 규칙을 승인한 뒤 {step05}로 돌아올 때는 이 step을 거치지 않으므로, 승인한 규칙은 지워지지 않는다. 지난 실행에서 승인하지 못하고 남은 초안이 이번 실행의 규칙으로 쓰이는 일을 막는 것이 목적이다.')
D['step05'] = dict(
    inp=['`<작업 폴더>/scan` 폴더 안의 결과 파일들', '`<작업 폴더>/remediation/formats`와 `state.mappingFiles`: 이미 있는 변환 규칙'],
    do=['`scan` 폴더의 결과 파일을 하나씩 열어 형식을 알아본다. SARIF, Dependency-Check JSON, SonarQube 이슈 JSON은 엔진이 안다. 변환 규칙 파일이 가리키는 형식도 안다.',
        '모르는 파일은 뼈대(경로마다 예시 값)를 뽑아 `outline`으로 남긴다. 다음 step에서 AI가 이것을 읽는다.',
        '결과를 셋 중 하나로 정한다: 모두 아는 형식이면 `known`, 모르는 파일이 하나라도 있으면 `unknown`, 결과 파일이 하나도 없으면 `empty`.'],
    out=['`state.detected`: `files`(파일마다 `path`, `format`, 모르는 파일은 `fullPath`와 `outline`)와 `route`'],
    stop=['`known` → {step08}로 바로 간다(변환 규칙 구간을 건너뛴다).', '`unknown` → {step06}에서 AI가 규칙 초안을 쓴다.', '`empty` → FAIL. 점검 결과가 없는 채로 조치할 수는 없다.'],
    ex='`scan`에 `a.sarif`(SARIF)와 `b.xml`(처음 보는 형식)이 있으면 `a.sarif`는 아는 형식, `b.xml`은 모르는 형식이라 전체 결과는 `unknown`이다.')
D['step06'] = dict(
    inp=['`state.detected.files`: 파일 목록(모르는 파일의 뼈대 포함)', '`output_dir`: `<작업 폴더>/remediation/formats`', '`instruction`(`${arrival}`): 사람이 변환 규칙 승인에서 `다시 작성`을 고르며 적은 의견. 처음에는 없다.', '`history`(`${decisions}`): 지금까지 사람이 내린 결정'],
    do=['`finding-format-agent`가 모르는 파일의 뼈대를 먼저 읽는다. 뼈대가 같은 파일은 규칙 하나로 묶는다.',
        '파일 첫머리의 항목 몇 개만 `readFileLines`로 읽어 각 값의 뜻을 확인한다. 파일 전체는 읽지 않는다.',
        '검출 한 건의 어느 경로가 규칙 id, 파일, 줄, 심각도, 메시지인지 적은 변환 규칙(YAML)을 쓴다. 파일에 없는 칸은 적지 않고, 비슷해 보이는 값으로 채우지도 않는다.',
        '심각도 표는 파일에서 실제로 본 값으로만 만든다. 숫자 범위(`"1-4": high`)로 맞출 수도 있다.',
        '규칙을 `formats/<형식 이름>.yml`로 저장한다.'],
    out=['`formats/*.yml`: 변환 규칙 파일', '`state.formatRules`: 쓴 규칙마다 `file`, `name`, `note`(어느 파일을 읽는 규칙인지, 옮기지 못한 칸이 있으면 무엇인지)'],
    stop=['AI가 실패하면 사유를 `state.formatError`에 담고 {step74}로 간다. 사람이 승인 화면에서 실패 사유를 본다.'],
    tip='이 Agent는 검출을 직접 옮기지 않는다. 옮기는 일은 {step08} Tool이 하고, AI는 "어디를 읽으면 되는지"를 적은 규칙만 쓴다. 규칙은 파일로 남아 사람이 보고 다음 실행에서 다시 쓸 수 있다.')
D['step74'] = dict(
    inp=['`<작업 폴더>/scan`, 방금 쓴 규칙(`remediation/formats`)과 `state.mappingFiles`', '`state.sourceRoot`(파일 경로를 소스 루트 기준 상대경로로 맞추는 데 쓴다)'],
    do=['규칙으로 결과 파일 전체를 시험 변환해 `formats-preview.jsonl`에 쓴다.',
        '파일별 변환 건수, 꼭 필요한 칸(규칙, 메시지, 위치)이 빠진 건수, 파일 경로를 소스 루트에 맞춘 비율, 표본 몇 건을 모은다.',
        '문제가 있으면 문제 목록(`problems`)을 만든다. 이때 `fix`가 작동해 `finding-format-agent`가 문제 목록을 받아 규칙을 한 번 고쳐 쓰고, 다시 시험한다.'],
    out=['`state.mappingCheck`: `files`, `problems`, `feedback`, `samples`, `ruleFiles`', '`formats-preview.jsonl`: 시험 변환 결과(미리보기)'],
    stop=['고친 뒤에도 문제가 남아 있어도 길은 같다. `ok`든 `problem`이든 {step07}로 간다. 남은 문제는 사람이 승인 화면에서 직접 본다.'],
    tip='사람에게 보이기 전에 기계로 걸러낼 수 있는 오류(칸 빠짐, 경로 불일치)를 먼저 걸러, 사람이 규칙의 뜻만 확인하게 한다.')
D['step07'] = dict(
    inp=['승인 화면 안내: 파일별 건수와 빠진 칸, 남은 문제, 표본, 규칙 파일 경로, 초안을 쓰지 못한 사유'],
    do=['Workflow가 멈추고 사람의 결정을 기다린다(담당 역할 `ARCHITECT`).',
        '사람은 표본을 보고 "이 규칙이 결과 파일의 칸을 제대로 읽는가"를 판단한다.'],
    out=['`state.mappingApproval`: 결정과 의견. `다시 작성`의 의견은 다음에 {step06}가 `${arrival}`로 받는다.'],
    stop=['`승인` → {step05}로 돌아간다. 이번에는 승인한 규칙이 `formats` 폴더에 있어 형식이 `known`이 되고, 변환 구간으로 넘어간다.',
          '`다시 작성` → {step06}로 간다. 어느 칸이 왜 틀렸는지 적어 두어야 AI가 고칠 수 있다. 횟수 한도는 없다(사람이 고르는 길이라서).',
          '`중지` → STOP으로 끝난다.'],
    tip='승인한 규칙은 이번 실행에서만 쓰이지 않는다. 요청서 `값 목록`의 `변환 규칙`에 그 파일 경로를 적어 두면 다음 실행부터 초안·승인 없이 바로 쓴다.')

# ---------------------------------------------------------------- 고정 형식 변환과 묶기
D['step08'] = dict(
    inp=['`<작업 폴더>/scan`의 결과 파일', '변환 규칙: `remediation/formats`, `state.mappingFiles`', '`state.sourceRoot`: 파일 경로를 소스 루트 기준 상대경로로 바꾸는 기준'],
    do=['결과 파일마다 맞는 형식 부품(SARIF, Dependency-Check JSON, SonarQube, 또는 승인한 변환 규칙)을 골라 읽는다.',
        '검출 한 건을 고정 형식 JSON 한 줄로 바꾼다. 칸: `id`, `tool`, `rule`, `ruleName`, `category`, `severity`, `level`(high·medium·low·info), `targetKind`(`source` 또는 `component`), `file`, `line`, `className`, `methodName`, `component`, `componentVersion`, `message`, `sourceKey`, `raw`.',
        '심각도는 도구마다 다른 값을 네 단계 `level`로 맞춘다.',
        '파일 경로는 소스 루트 기준 상대경로로 바꾼다. 못 맞춘 건은 경고로 센다.',
        '모든 줄을 `remediation/findings.jsonl`에 쓴다.'],
    out=['`remediation/findings.jsonl`: 검출 한 건 = 한 줄', '`state.converted`: `count`(전체 건수), `byTool`, `byLevel`, `files`(파일별 건수), 건너뛴 파일, 경고'],
    stop=['변환 자체가 실패하면(파일 읽기 불가 등) FAIL로 끝난다.'],
    tip='점검 도구마다 다른 모양을 아는 곳은 이 step 하나뿐이다. 뒤의 step은 위 고정 칸만 읽으므로 Tool이 도구 이름에 따라 달라지지 않는다. 검출이 만 건이어도 state에는 건수 요약만 담기고, 건 자체는 파일로 넘어간다.')
D['step09'] = dict(
    inp=['`state.converted.count`와 `state.converted.files`'],
    do=['변환한 검출이 0건이 아닌지 본다.', '결과 파일 가운데 검출 수를 알 수 없는 파일이 없는지 본다.'],
    out=['`state.convertCheck`: 검사 결과'],
    stop=['통과(`ok`) → {step10}.', '걸리면(`problem`) FAIL. 0건이면 점검 결과가 비었거나 형식을 잘못 읽은 것이고, 그 채로 계속하면 빈 보고서만 나오기 때문이다.'])
D['step10'] = dict(
    inp=['`remediation/findings.jsonl`', '`state.projectId`, `state.sourceRoot`', '`state.libDirs`, `state.dependencyFiles`, `state.repositories`'],
    do=['소스 검출(`targetKind: source`)마다 dstone-knowledge에서 코드 분석 결과를 읽어 `facts`에 적는다: 감싸는 클래스·메소드, 레이어(controller·service·dao 등), 여러 곳이 쓰는 공통 부품인지, HTTP 진입점과 그것을 부르는 화면의 HTTP 메소드, SQL 매퍼 연결. 모르는 것은 `facts.knowledgeUnknown`에 이유를 적는다.',
        '라이브러리 검출(`targetKind: component`)마다 현재 버전(빌드 파일, jar 폴더, 의존성 트리에서)과 점검 결과의 영향 범위로 해결 버전(`facts.fixVersion`)을 LLM 없이 계산한다.',
        '조치 경로(`facts.fixRoute`)를 구분한다: 버전 속성, 부모 pom·BOM, 하위 의존성 고정, npm `overrides`, 배포 폴더의 jar 교체.',
        '저장소가 있으면 해결 버전 이상으로 실제 배포된 가장 낮은 정식 버전(`publishedFixVersion`)을 찾고, 같은 계열에 없으면 `noPublishedFix`를 적는다.',
        '그 밖의 라이브러리 사실도 적는다: `dependencyScope`(runtime·dev·test·provided), `lockedVersion`·`lockedFixed`(잠긴 버전이 이미 해결판이고 영향 범위 밖인지), `noFixVersion`(해결 버전 자체를 모름).',
        '결과를 `enriched.jsonl`에 쓴다. dstone-knowledge는 읽기만 한다.'],
    out=['`remediation/enriched.jsonl`: 사실이 붙은 검출', '`state.enriched`: 사실을 채운 건수 요약'],
    stop=['소스 사실을 못 읽으면(knowledge 연결 없음 등) 그 검출은 `knowledgeUnknown`만 적히고 계속 간다. 라이브러리 사실도 알아내지 못하면 해당 칸만 비는 것이지 step이 실패하지는 않는다.'],
    ex='소스 검출 하나가 "입력값 검증 없음" 지적을 받았다면, 이 step이 그 메소드가 컨트롤러에 속하는지, 어떤 URL로 불리는지, 어느 화면이 그 URL을 호출하는지를 덧붙인다. 판정 Agent는 이 사실을 읽고 "이름을 바꾸면 화면이 깨진다" 같은 판단을 한다.',
    tip='Agent가 코드를 읽기 전에 기계가 알 수 있는 것은 미리 채운다. 그러면 Agent는 판단에 집중하고 호출 수가 줄어든다.')
D['step11'] = dict(
    inp=['`remediation/enriched.jsonl`'],
    do=['같은 위치(소스는 같은 파일의 같은 메소드, 메소드를 모르면 시작 줄이 같은 것 / 라이브러리는 같은 구성요소와 버전)에서 같은 "고칠 모양"인 검출을 한 건으로 합친다. 여러 점검 도구나 규칙이 같은 곳의 같은 문제를 각각 센 경우가 이 경우다.',
        '합친 건은 가장 심한 것(같으면 메소드를 아는 것, 앞 줄, 도구·규칙 이름 순)의 칸을 대표로 쓴다.',
        '원래 건은 모두 `facts.mergedFrom`에 남겨 둔다.',
        '결과를 `merged.jsonl`에 쓴다.'],
    out=['`remediation/merged.jsonl`', '`state.merged`: 합치기 전과 후의 건수'],
    stop=['실패하면 FAIL로 끝난다.'],
    ex='한 메소드의 169줄과 170줄에서 같은 규칙이 두 번 걸렸다면 한 건으로 합쳐진다. 건수는 줄지만 `mergedFrom`에 둘 다 남아, 레시피 적용과 재점검 비교는 원래 두 줄 단위로 이어서 한다.',
    tip='같은 문제를 여러 번 세면 묶음 건수가 부풀고 판정이 흔들린다.')
D['step12'] = dict(
    inp=['`remediation/merged.jsonl`', '`state.policyFiles`: 요청서의 정책 파일(앞의 것이 우선)', '`state.storeDir/finding-policy.json`: 지난 실행에서 저장한 걸러내기 판정(저장 폴더가 있고 파일이 있을 때)'],
    do=['정책 파일을 앞에서부터 읽고, 그 뒤에 저장 폴더의 지난 판정을 읽는다. 한 파일 안에서는 위의 정책이 먼저다.',
        '검출마다 정책의 `match`(규칙, 도구, 파일 경로 무늬, 심각도, facts, 지난 검출 id)에 맞는지 본다. 적은 조건이 모두 맞아야 하고, 값이 목록이면 그중 하나만 맞으면 된다. 처음 맞는 정책 하나만 적용한다.',
        '합친 건은 원래 건이 모두 규칙·도구·심각도·id 조건에 맞아야 걸린다. 하나만 맞는다고 다른 문제까지 걸러지면 안 되기 때문이다.',
        '맞은 검출에 `disposition`(처리 결과)을 쓰고, 사유와 정책 파일의 줄은 `facts.policy`에 남긴다.',
        '결과를 `policy.jsonl`에 쓴다.'],
    out=['`remediation/policy.jsonl`', '`state.policyApplied`: `disposition`별 건수, 읽은 저장 판정 파일(`storedPolicyFile`)'],
    stop=['정책 파일도 저장된 판정도 없으면 모든 검출의 `disposition`이 비어 모두 판정 대상이 된다. 실패는 아니다.'],
    tip='지난 판정을 저장만 하고 다시 읽지 않으면 쌓아 둔 것이 쓸모없다. 이 step이 있어서 같은 앱을 두 번째 조치할 때 같은 묶음은 LLM을 부르지 않고 걸러진다.')
D['step13'] = dict(
    inp=['`remediation/policy.jsonl`'],
    do=['검출을 `disposition`, `targetKind`, `fixUnit`이 모두 같은 것끼리 묶는다. `fixUnit`은 고치는 단위다: 라이브러리는 구성요소 하나, 소스는 "고칠 모양"(같은 규칙·같은 형태의 코드).',
        '묶음은 건수가 많은 순서(같으면 키 글자 순)로 번호(`G0001` …)를 붙인다. 무작위가 없어 같은 입력이면 늘 같은 묶음이 나온다.',
        '묶음마다 표본 3건을 뽑는다. 한 파일로 쏠리지 않도록 서로 다른 파일에서 고르게 뽑는다.',
        '`splitOnly` 설정으로 정책이 이미 정한 묶음(`policyGroups`)과 LLM이 판정할 묶음(`judgeGroups`)을 나눈다.',
        '묶음 목록은 `groups.json`에, 검출마다 묶음 표시를 붙인 목록은 `tagged.jsonl`에 쓴다.'],
    out=['`remediation/groups.json`: 묶음 목록(`id`, `key`, 건수, 파일 수, 표본)', '`remediation/tagged.jsonl`: 검출 + 묶음 표시. 뒤의 Agent와 Tool이 읽는 원본', '`state.grouped`: `judgeGroups`(판정할 묶음), `policyGroups`(정책으로 이미 정한 묶음)'],
    stop=['실패하면 FAIL로 끝난다.'],
    ex='검출 1,000건이 묶음 15개로 줄면, 다음 단계에서 판정 Agent는 1,000번이 아니라 15번만 호출된다. 이 Workflow가 "건 단위가 아니라 패턴 단위"로 일하는 이유다.')

# ---------------------------------------------------------------- 묶음 판정과 승인
D['step14'] = dict(
    inp=['`state.grouped.judgeGroups`: 판정할 묶음 목록(묶음 하나가 `${item}`)', '`tagged.jsonl`(검출과 사실), `state.sourceRoot`, `state.projectId`, `state.guideBundle`', '`instruction`(`${arrival}`): 묶음 승인에서 `다시 판정`을 고르며 사람이 적은 의견', '`history`(`${decisions}`): 사람이 이미 내린 결정'],
    do=['묶음마다 `finding-judge-agent`를 따로 한 번씩 부른다(`forEach`). 한 묶음의 실패가 나머지에 번지지 않는다.',
        'Agent는 표본 가운데 파일이 서로 다른 것을 골라 `readFileLines`로 코드를 직접 읽는다. 읽지 않은 코드를 근거로 적지 않는다.',
        '레이어·공통 부품 여부·매퍼와 화면 연결 같은 사실은 `tagged.jsonl`에서 찾는다. 이름이나 필드 모양을 바꾸는 조치가 매퍼·화면과 묶여 있으면 깨지므로 바꾸지 않는 쪽으로 판정한다.',
        '무엇이 안전한 고치기 방식인지는 `guide_bundle`의 문서를 knowledge로 검색해 확인한다.',
        '다섯 갈래 중 하나로 판정한다(걸러내기, 공통 조치, 기계적 변환, 개별 판단, 사람 조치). 확실하지 않으면 걸러내기로 하지 않는다. 걸러낸 것은 다음 회차부터 사람 눈에 띄지 않기 때문이다.',
        '라이브러리 묶음은 해결 버전으로 올리면 되는지, 이름이 잘못 걸린 오탐인지를 본다. 실제 적용될 버전(`publishedFixVersion`)이 있으면 그것을 적고, 배포된 해결판이 없거나(`noPublishedFix`) 해결 버전을 모르면(`noFixVersion`) 사람 조치로 하고 질문한다.'],
    out=['묶음마다 판정 하나: `id`, `branch`(갈래), `sampleId`(근거로 읽은 표본), `evidence`(확인한 사실, `파일:줄` 포함), `direction`(조치 방향), `needsRecipe`, `behaviorChange`(고치면 실행 결과가 달라질 수 있는가), 걸러내기면 `reason`·`match.rule`, 사람이 정할 것이 있으면 `questions`',
         '`state.judgements`: 묶음마다의 판정 모음(반복별 결과)'],
    stop=['Agent가 한 묶음에서 실패하면 사유는 `state.judgeError`에 남고, 그 묶음은 판정 없이 다음으로 간다. 판정이 빈 묶음은 {step15}가 걸러 다시 답하게 한다.',
          '이 step 직전에 `state.judgements`, `fixedVerdicts`, `judged`를 비운다. 사람이 `다시 판정`을 골라 돌아와도 지난 결과가 섞이지 않는다.'],
    tip='AI는 읽고 판단하는 일만 한다. 판정이 맞는 모양인지 검사하고 합치는 일은 Tool({step15})이 한다. 같은 묶음이 실행마다 걸러내기와 개별 판단을 오갈 수 있는데, 근거가 틀리지 않은 판단 차이라면 사람이 승인 화면에서 고른다.')
D['step15'] = dict(
    inp=['`groups.json`', '`state.judgements`(묶음 판정 Agent의 답)와 `state.fixedVerdicts.verdicts`(다시 받은 답, 있으면 뒤에 오는 같은 `id`가 이긴다)', '`tagged.jsonl`, `state.sourceRoot`(비밀값 가리기에 쓴다)'],
    do=['판정을 묶음 `id`로 `groups.json`의 묶음에 붙여 `judged.json`을 쓴다.',
        '정책으로 이미 정한 묶음에는 걸러내기 판정을 엔진이 붙인다(`preset`, 사유: "정해 둔 정책이나 지난 판정에 해당").',
        '필수 칸을 검사한다: 모든 판정에 `sampleId`·`evidence`·`direction`, 걸러내기에는 `reason`과 `match.rule`. 판정이 없는 묶음(`missing`)도 걸린다.',
        '`maskWhere`: 갈래가 `사람 조치`인 묶음의 검출이 가리키는 소스 줄에서 따옴표로 묶인 값과 설정 파일의 `이름: 값`을 모아, 판정의 모든 글 칸에서 `****`로 바꾼다. 비밀값이 사람에게 보이는 문서로 새는 것을 막는다.',
        '`rewrite`: 검출이 3곳 미만인 `기계적 변환`은 `개별 판단`으로 바꾼다(`needsRecipe: false`). 원래 갈래는 `rewrittenFrom`에 남는다.',
        '갈래별 묶음 목록을 만든다: `common`(공통 조치 + 소스), `recipe`(기계적 변환 + 레시피 필요 + 소스), `individual`(개별 판단 + 소스). 뒤의 `forEach` step들이 이 목록을 읽는다.',
        '갈래별 건수(`counts`)와 질문 모음(`collected`)을 정리한다.'],
    out=['`remediation/judged.json`: 판정이 붙은 묶음. 뒤의 모든 조치 step이 읽는 원본', '`state.judged`: `route`, `verdicts`, `counts`, `lists`, `collected`, `feedback`, `masked`(묶음별 가린 횟수만, 값은 없음)'],
    stop=['검사에 걸리면 `fix`가 작동한다. `finding-judge-agent`가 걸린 묶음만 다시 답하고(`previous`, `check_problems`로 무엇이 걸렸는지 받는다) 다시 검사한다. 최대 1번이다.',
          '그래도 걸리면 FAIL로 끝난다.'],
    ex='`사람 조치` 묶음의 판정 근거에 소스에서 옮겨 적은 비밀번호 값이 들어 있었다면, 이 step 뒤에는 `****`로 바뀌어 `judged.json`·판정 문서·질문 목록에 값이 남지 않는다.',
    tip='판정 문장이 흔들리는 문제를 프롬프트 한 줄 더하기로 막지 않고 Tool로 막는다. 필수 칸 검사, 비밀값 가리기, 작은 묶음 갈래 바꾸기가 모두 여기서 규칙으로 처리된다.')
D['step16'] = dict(
    inp=['`state.judged.collected`: 판정 Agent가 올린 질문 모음', '`remediation/decisions.json`: 결정 목록(있으면)', '`${decisions}`: 사람이 이미 답한 결정', '`remediation/judgement.md`의 `## 결정 필요 사항`·`## 확정한 결정` 절'],
    do=['질문 글에 `(G0001)`처럼 적힌 묶음 id로 질문이 어느 묶음에 대한 것인지 맞춘다.',
        '결정 목록에 항목으로 올린다. 같은 묶음의 같은 질문이 두 번 올라오지 않는다.',
        '사람이 이미 답한 것은 `확정한 결정`으로 옮긴다. 아직 답하지 않은 것은 `열림`으로 둔다.',
        '문서의 `## 결정 필요 사항` 절을 목록에 맞춰 다시 쓴다.'],
    out=['`remediation/decisions.json`: 결정 항목(`D-01` …, 상태 `열림`·`답함`·`기본안`·`기록`)', '`state.openDecisions`: 결정 필요 사항을 글로 정리한 것'],
    stop=['실패해도 다음({step54})으로 간다. 결정 목록만 비어 보일 뿐 판정 자체는 이미 `judged.json`에 있다.'],
    tip='"답하지 않은 결정"이 걸려 있는 라이브러리 묶음은 이후 {step19}가 버전을 올리지 않고 보류한다. 그래서 질문이 빠짐없이 목록에 오르는 것이 중요하다.')
D['step54'] = dict(
    inp=['`judged.json`', '`state.openDecisions`(결정 필요 사항 글)'],
    do=['판정한 묶음(정책으로 정한 것 제외)을 표로 그린다. 칸: 묶음, 대상, 건수, 갈래, 동작 변화, 조치 방향, 근거. 엔진이 갈래를 바꾼 묶음은 갈래 옆에 `(엔진이 바꿈: 원래 …)`가 붙는다.',
        '정책으로 이미 정한 묶음은 따로 목록으로 보인다. 없으면 "없음".',
        '`## 결정 필요 사항` 절을 붙여 `judgement.md`로 쓴다.'],
    out=['`remediation/judgement.md`: 사람이 읽는 판정 문서', '`state.judgementDocument`: 문서 내용(승인 화면 안내에 쓴다)'],
    stop=['문서를 그리지 못해도 {step17}로 간다.'],
    tip='사람이 읽는 문서는 판정 원본(`judged.json`)에서 Tool이 그린다. AI가 문서를 따로 쓰지 않으므로 원본과 문서가 어긋나지 않는다.')
D['step17'] = dict(
    inp=['승인 화면 안내: 판정 문서, 판정 확인에서 남은 문제, 판정하지 못한 묶음의 사유'],
    do=['Workflow가 멈추고 사람의 결정을 기다린다(`ARCHITECT`).',
        '사람은 `judgement.md`를 읽고 묶음마다 갈래와 근거가 맞는지 본다.',
        '결정 필요 사항에 답할 것이 있으면 의견 칸에 `[D-01] 질문 ==>> 답` 모양으로 적는다.'],
    out=['`state.groupApproval`: 사람의 선택과 의견'],
    stop=['`조치 진행` → {step55}로 간다. 의견에 적은 답이 결정 목록에 반영된다. 동작이 달라질 수 있는 레시피는 전체에 적용하지 않고, 답하지 않은 결정이 걸린 라이브러리와 동작 변화가 표시된 라이브러리는 답을 적기 전에는 버전을 올리지 않는다. 올리지 않기로 했다면 `다시 판정`에 그 답을 적는다.',
          '`다시 판정` → {step14}로 돌아간다. 어느 묶음이 왜 틀렸는지 적으면 의견(`${arrival}`)으로 전달된다. 횟수 한도는 없다.',
          '`중지` → STOP. 지금까지 만든 문서는 작업 폴더에 남는다.'],
    tip='버전 올림은 되돌리기 어렵고 실행 결과가 달라질 수 있어서, 사람이 답하기 전에는 올리지 않는다. 이 승인이 코드를 고치기 전의 마지막 확인이다.')
D['step55'] = dict(
    inp=['사람이 승인 의견에 적은 `[D-01] … ==>> 답` 줄들(`${decisions}`)', '`decisions.json`'],
    do=['적힌 답을 해당 결정 항목에 반영하고 상태를 `답함`으로 바꾼다.', '문서의 결정 절을 다시 쓴다.'],
    out=['`decisions.json` 갱신, `state.openDecisions` 갱신'],
    stop=['실패해도 {step18}로 간다.'],
    tip='{step19}가 이 결정 목록을 읽는다. 사람이 답한 라이브러리 묶음은 이번 실행에서 곧바로 버전이 올라가고, 답하지 않은 묶음은 보류로 남는다.')

# ---------------------------------------------------------------- 걸러내기·라이브러리·공통 부품
D['step18'] = dict(
    inp=['`judged.json`에서 갈래가 `걸러내기`인 묶음', '`tagged.jsonl`(그 묶음의 검출 위치)', '`state.suppressionFormats`: 쓸 예외 형식 목록'],
    do=['걸러내기 묶음의 모든 검출을 모은다. 이유(`reason`)는 판정이 적은 사유다.',
        '요청서의 예외 형식마다 파일 하나씩을 쓴다: `findbugs-filter`(SpotBugs 제외 필터), `dependency-check-xml`(억제 규칙), `sonar-properties`(Sonar 제외 설정), `sarif`(억제 항목이 든 SARIF).',
        '묶여 나오는 jar(`relatedDependencies`)도 함께 적는다. 어떤 예외가 의도보다 넓어 함께 걸리는 다른 검출 수(`collateral`)와, 이 형식으로는 못 적은 건(`uncovered`)을 센다.',
        '파일을 `remediation/suppressions` 아래에 쓴다.'],
    out=['`remediation/suppressions/*`: 형식별 예외 설정 파일. 점검 도구 설정에 사람이 직접 반영한다', '`state.suppression`: `suppressedFindings`(거른 검출 수), `files`(`format`, `file`, `entries`, `collateral`)'],
    stop=['쓰지 못하면 사유를 `state.suppressionError`에 남기고 다음({step19})으로 간다. 보고서의 "실행 중 실패"에 실린다.'],
    tip='걸러낸 이유가 예외 설정 안에 남기 때문에, 다음 점검에서 같은 알림이 다시 나오지 않고 이유도 사람이 찾아볼 수 있다. 원본 소스는 고치지 않는다.')
D['step19'] = dict(
    inp=['`judged.json`에서 갈래가 `공통 조치`이고 대상이 라이브러리(`component`)인 묶음', '`tagged.jsonl`(해결 버전, 조치 경로 등의 사실)', '`state.sourceRoot`, 쓸 곳 `dev-resources`', '`state.dependencyFiles`, `state.repositories`', '`decisions.json`(사람 답)', '보류 조건 `holdWhere: {behaviorChange: true}`'],
    do=['묶음마다 올릴 버전을 정한다: 해결 버전 이상이면서 저장소에 실제 배포된 가장 낮은 정식 버전. 같은 계열에 배포된 해결판이 없으면 올리지 않고 `noPublishedFix`(사람 조치)로 돌린다. 큰 버전(major) 올림은 건너뛴다.',
        '이미 설치될 버전이 해결판이면(`lockedFixed`) 건너뛴다(`alreadyFixed`).',
        '보류 여부를 따진다: 그 묶음에 답하지 않은 결정이 있거나(`openDecision`), 판정의 `behaviorChange`가 참인데 답한 결정이 없으면(`behaviorChange`) 올리지 않는다. 같은 가족 라이브러리가 다른 묶음에 있으면 함께 보류해 버전이 섞이지 않게 한다.',
        '조치 경로별로 빌드 파일을 고친다: pom의 버전 속성, 부모 pom·BOM, 하위 의존성 고정, `build.gradle`, npm `package.json`의 `overrides`. 빌드 파일 없이 jar를 두는 앱이면 직접 바꿔야 할 jar 목록(`jarReplace`)만 낸다.',
        '고친 파일은 원본이 아니라 `dev-resources`에 같은 상대경로로 쓴다.'],
    out=['`dev-resources/…/pom.xml` 같은 고친 빌드 파일', '`state.componentUpdate`: `updated`(올림: 라이브러리, 이전→이후 버전, 파일), `jarReplace`, `skipped`(이유), `held`(묶음, 라이브러리, 이유 `openDecision`·`behaviorChange`), `heldCount`'],
    stop=['실패하면 사유를 `state.componentError`에 남기고 {step20}로 간다.', '보류한 것은 보고서 "남은 일"에 올라간다. 사람이 결정에 답하면 같은 실행에서 이 step이 올린다.'],
    ex='라이브러리 `A`의 현재 버전이 1.2.3이고 해결 버전이 1.2.9인데, 저장소에는 1.2.8과 1.2.10만 배포돼 있다면 1.2.10으로 올린다. 같은 계열에 해결판이 하나도 없으면 올리지 않는다.',
    tip='빌드 파일 편집은 AI 레시피가 아니라 이 Tool이 맡는다. 해결 버전이 배포되지 않은 번호일 수 있어서 저장소를 직접 확인하는 일이 필요하기 때문이다.')
D['step20'] = dict(
    inp=['`state.judged.lists.common`: 공통 조치 + 소스 묶음 목록(묶음 하나가 `${item}`)', '`tagged.jsonl`, `state.sourceRoot`(읽기만), `dev-resources`(고친 파일을 쓸 곳)', '`${arrival}`, `${decisions}`'],
    do=['묶음마다 `finding-fix-agent`를 차례로 한 번씩 부른다(`sequential`: 같은 파일을 두 묶음이 고칠 수 있기 때문).',
        'Agent는 검출 위치를 `tagged.jsonl`에서 찾고, 고치기 전에 `knowledgeCallers`로 이 부품을 부르는 쪽을 확인한다. 부르는 방식이 달라지면 함께 깨지는 곳이 생긴다.',
        '지금 동작을 바꾸지 않는 방법을 고른다. 바꿔야만 고쳐지면 고치지 않고 `unresolved`에 적는다.',
        '`dev-resources`에 이미 있는 파일은 그 위에 고친다. 없으면 `copyFileWithReplace`로 원본을 옮긴 뒤 `editFileTexts`로 고친다. 앞 단계가 고친 내용을 잃지 않기 위해서다.'],
    out=['`dev-resources` 아래의 고친 소스 파일', '묶음마다 `changes`(고친 파일과 한 일, 고치지 않았으면 이유)와 `unresolved`(남은 것)', '`state.commonFixes`: 그 모음'],
    stop=['한 묶음이 실패하면 사유를 `state.commonError`에 남기고 나머지 묶음으로 계속 간다. 끝나면 {step65}로 간다.'],
    tip='공통 부품은 고치면 영향이 넓다. 그래서 레시피로 한꺼번에 바꾸지 않고 부르는 쪽을 확인하며 하나씩 고친다. 고친 결과는 뒤의 컴파일·재점검과 바뀐 줄 검토가 다시 본다.')

# ---------------------------------------------------------------- 레시피
D['step65'] = dict(
    inp=['`state.judged.lists.recipe`: 레시피로 고칠 묶음 목록'],
    do=['목록에 묶음이 하나라도 있는지 본다.'],
    out=['`state.recipeExists`: 검사 결과'],
    stop=['묶음이 하나라도 있으면 검사 결과가 `problem`이 되고 {step21}로 간다.',
          '묶음이 없으면 `ok`가 되고 레시피 구간 전체를 건너뛰어 {step25}로 간다.'],
    tip='검사 규칙의 이름이 `ok`·`problem`일 뿐 오류가 아니다. "레시피로 고칠 묶음이 없다"가 `ok`이고 "있다"가 `problem`이다. 고칠 묶음이 없는데 레시피 Agent를 부르는 낭비를 막는다.')
D['step21'] = dict(
    inp=['`state.judged.lists.recipe`의 묶음(하나가 `${item}`: `id`, `key`, 규칙, 표본, 조치 방향, 근거)', '`tagged.jsonl`, `state.sourceRoot`(읽기만), `recipe_dir`: `remediation/recipes`', '`store_dir`: 지난 회차 저장 폴더(있으면)'],
    do=['묶음마다 `finding-recipe-agent`를 한 번씩 부른다.',
        'Agent는 파일이 서로 다른 표본 몇 곳을 읽어 고치기 전 모양을 확인한다.',
        '앱에 이미 있는 부품(입력 거르기, 경로 확인, 기록 같은 것)이 있으면 새로 만들지 않고 그것을 knowledge로 찾아 쓴다.',
        '저장 폴더에 같은 모양의 지난 레시피가 있으면 먼저 참고한다.',
        '`find`(고치기 전 모양)와 `replace`(고친 뒤 모양)를 코드 그대로 적고, 바뀌는 부분은 `$이름` 빈칸으로 적는다. 빈칸의 타입, 둘러싼 곳, 검출의 사실로 조건을 걸어 다른 뜻의 코드까지 바꾸지 않게 좁힌다. 좁힐 수 없으면 레시피를 쓰지 않고 이유를 `note`에 적는다.',
        '결과가 달라질 수 있는 바꿈(예: 값을 새 객체로 감싸 빈 값이 달라지는 경우)에는 `mark: behaviorChange`를 붙인다.',
        '`recipes/<묶음 id>.yml`로 저장한다. 소스는 직접 고치지 않는다.'],
    out=['`remediation/recipes/<묶음 id>.yml`', '묶음마다 `{id, file, note}`', '`state.recipeWrites`'],
    stop=['실패하면 사유를 `state.recipeError`에 남기고 {step66}으로 간다. 레시피가 없는 묶음은 이후 표본 적용에서 `noRecipe`로 나와 보고서 "남은 일"에 올라간다.'],
    tip='"정해 둔 동작 목록에서 고르는" 방식이 아니라 코드 모양을 그대로 적게 한 것은, 새 모양이 나올 때마다 Java를 고치지 않아도 되는 범용성을 위해서다. 레시피는 Java와 스크립트 언어(JS·TS·Vue)만 고치고, 그 밖의 언어는 `noRecipe`다.')
D['step66'] = dict(
    inp=['`<작업 폴더>/remediation/sample` 폴더'],
    do=['표본 사본 폴더를 통째로 지운다. 없으면 그냥 지나간다.'],
    out=['없음'],
    stop=['실패해도 {step22}로 간다.'],
    tip='표본은 매번 새로 만든다. 레시피를 고쳐서 다시 표본을 만들 때 지난 표본 결과가 남아 있으면 안 되기 때문이다. 이 step은 레시피를 고친 뒤 되돌아오는 길(`recheck`)에서도 지나간다.')
D['step22'] = dict(
    inp=['`state.judged.lists.recipe`의 묶음마다(차례로)', '레시피 `recipes/<묶음 id>.yml`', '`tagged.jsonl`, `state.sourceRoot`, `baseOverlayDir`: 지금까지 바뀐 파일(`dev-resources`), `overlayDir`: `remediation/sample`(표본 결과를 쓸 곳), `state.libDirs`'],
    do=['`mode: sample`로 묶음의 검출 위치 가운데 고르게 몇 곳만 골라 레시피를 적용한다.',
        '지금까지 바뀐 파일(`dev-resources`)을 바탕으로 쓰므로 앞 조치(라이브러리, 공통 부품)의 결과 위에 겹쳐 적용된다.',
        '언어 부품(Java 또는 스크립트)이 코드를 읽어 `find` 모양과 맞는 곳을 찾고, 조건을 확인한 뒤 일치한 글자 범위만 `replace`로 바꿔 끼운다.',
        '못 고친 곳은 이유 코드로 센다: `noMatch`(모양이 안 맞음), `typeUnresolved`(타입을 알 수 없음), `brokenSyntax`(바꾼 뒤 괄호 짝이 달라짐 → 되돌림), `patternTooLoose`(고정 낱말 없는 너무 느슨한 `find`) 등.',
        '위치별 결과를 `recipes/<묶음 id>.sample.json`에 쓴다.'],
    out=['`remediation/sample` 아래의 고친 파일(원본과 같은 상대경로)', '`state.sampleApply`: 묶음마다 `fixed`(고침), `failed`, `failedAt`(`파일:줄 (이유)`), `noRecipe`, `recipeFailed`, `alreadyFixed`'],
    stop=['한 묶음이 실패하면 사유를 `state.sampleApplyError`에 남기고 다음 묶음으로 간다. 모두 끝나면 {step70}으로 간다.',
          '레시피가 비었거나 지원하지 않는 언어면 실패가 아니라 `noRecipe`로 돌려준다. 레시피 파일이 잘못되면 `recipeFailed`로 돌려준다(step 전체가 실패하지 않는다).'],
    tip='표본에만 먼저 적용해 보는 것은 틀린 레시피가 수백 곳에 번지는 일을 막으려는 것이다.')
D['step70'] = dict(
    inp=['`state.sampleApply`: 표본 적용 결과'],
    do=['아래 세 가지 문제가 없는지 본다.',
        '(1) 레시피를 적용하지 못한 묶음(`success: false`)',
        '(2) 레시피 파일을 읽지 못한 묶음(`recipeFailed`)',
        '(3) 레시피는 있는데 표본에서 한 곳도 고치지 못한 묶음(`fixed: 0`). 레시피가 비어 있는(`noRecipe`) 묶음은 문제로 보지 않는다.',
        '걸린 것이 있으면 `fix`가 작동한다. `finding-recipe-agent`가 걸린 내용(`problems`)과 표본 결과를 받아 레시피를 한 번 고쳐 쓴다. 최대 1번.',
        '고친 뒤에는 `recheck`로 {step66}으로 돌아가 표본을 지우고 다시 만든다(고친 레시피 시험).'],
    out=['`state.sampleApplyCheck`: 검사 결과와 `feedback`', '`state.recipeWrites`(고친 레시피 기록)'],
    stop=['걸린 것이 없으면 {step23}으로 간다.', '고쳐도 걸리면 그대로 {step23}으로 간다(표본 확인이 컴파일·재점검으로 한 번 더 본다).'],
    tip='레시피가 틀렸다면 표본 단계에서 한 번 배우게 한다.')
D['step23'] = dict(
    inp=['표본 결과 `remediation/sample`(`overlayDir`)와 지금까지 바뀐 `dev-resources`(`baseOverlayDir`)', '`tagged.jsonl`(조치 전 검출, `beforeFile`)', '`state.buildCommand`, `state.scanCommand`, 변환 규칙'],
    do=['소스 루트를 `verify-sample/work`로 복사한다.',
        '그 위에 먼저 `dev-resources`의 바뀐 파일을, 그 위에 표본 파일을 덮어쓴다.',
        '빌드 명령으로 빌드한다. 빌드 명령이 없으면 바뀐 파일만 따로 컴파일해 본다.',
        '재점검 명령이 있고 빌드가 성공했으면 재점검을 돌려 `{scanDir}`에 결과를 쓰게 하고, 조치 전 검출과 견준다.',
        '견준 결과를 센다: `gone`(사라짐), `remain`(남음), `added`(새로 생김), `uncompared`(재점검하지 않은 점검 도구의 건).',
        '빌드 성공 + 재점검 성공 + 새로 생긴 검출이 0이면 `ok`, 아니면 `problem`.'],
    out=['`state.sampleVerify`: `buildPassed`, `buildErrors`, `compared`, `gone`, `remain`, `added`, `addedTop`, `uncompared`, `notes`, `workDir`'],
    stop=['`ok` → {step24}로 간다.',
          '`problem` → `fix`로 `finding-recipe-agent`가 결과를 보고 레시피를 한 번 고쳐 쓰고 {step66}으로 돌아가 표본부터 다시 한다. 그래도 걸리면 전체 적용을 건너뛰고 {step25}로 간다.'],
    tip='표본이 컴파일과 재점검을 통과해야 전체에 적용한다. 재점검 명령이 없으면 "빌드만 통과하면 `ok`"가 된다.')
D['step24'] = dict(
    inp=['`state.judged.lists.recipe`의 묶음마다(차례로)', '레시피, `tagged.jsonl`, `state.sourceRoot`, `overlayDir`: `dev-resources`(이번에는 표본 폴더가 아니라 진짜 덧씌움 폴더)', '보류 조건 `behaviorChange`'],
    do=['`mode: all`로 묶음의 모든 검출 위치에 레시피를 적용해 `dev-resources`에 쓴다.',
        '묶음의 판정이나 레시피의 `mark`에 `behaviorChange`가 있으면 적용하지 않고 건너뛴다(`held`). 동작이 달라질 수 있으므로 사람이 확인하기 전에는 전체에 적용하지 않는다.',
        '이미 고쳐진 곳은 `alreadyFixed`, 고치지 못한 곳은 `failedAt`(`파일:줄 (이유)`, 20곳까지, 나머지는 `외 N곳`)으로 남긴다.',
        '위치별 결과를 `recipes/<묶음 id>.all.json`에 쓴다.'],
    out=['`dev-resources` 아래의 고친 소스 파일', '`state.fullApply`: 묶음마다 `fixed`, `failed`, `held`, `noRecipe`, `alreadyFixed`, `failedAt`'],
    stop=['실패하면 사유를 `state.fullApplyError`에 남기고 계속 간다. 끝나면 {step25}로 간다.',
          '`held` 묶음은 보고서 "동작이 달라질 수 있어 전체에 적용하지 않음"으로, `failedAt`은 "못 고친 곳"으로 보인다.'])
D['step25'] = dict(
    inp=['`state.judged.lists.individual`: 개별 판단 + 소스 묶음 목록(`rewrite`로 갈래가 바뀐 3곳 미만 묶음 포함)', '`tagged.jsonl`, `state.sourceRoot`(읽기만), `dev-resources`', '`${arrival}`, `${decisions}`'],
    do=['묶음마다 `finding-fix-agent`를 차례로 한 번씩 부른다.',
        'Agent는 묶음의 모든 검출 위치(표본만이 아니다)를 찾아, 위치마다 앞뒤 문맥을 읽고 하나씩 고친다. 한 곳의 모양을 다른 곳에 그대로 옮기지 않는다.',
        '고치기 전에 부르는 쪽을 확인하고, 동작이 달라지는 곳은 고치지 않고 `unresolved`에 위치와 이유를 적는다.',
        '`dev-resources`에 이미 있는 파일은 그 위에 고친다(앞 단계 결과를 잃지 않기 위해서).'],
    out=['`dev-resources` 아래의 고친 소스 파일', '`state.individualFixes`: 묶음마다 `changes`, `unresolved`'],
    stop=['한 묶음이 실패하면 사유를 `state.individualError`에 남기고 다음 묶음으로 간다. 끝나면 {step26}으로 간다.'],
    tip='검출이 1~2곳뿐인 묶음은 레시피를 만들고 표본을 확인하는 비용이 직접 고치는 비용보다 크다. 그래서 {step15}가 이쪽으로 바꿔 보낸다.')

# ---------------------------------------------------------------- 컴파일·재점검과 검토
D['step26'] = dict(
    inp=['`dev-resources`(지금까지 바뀐 모든 파일)', '`tagged.jsonl`(조치 전 검출)', '`state.buildCommand`, `state.scanCommand`, 변환 규칙'],
    do=['소스 루트를 `verify/work`로 복사하고 `dev-resources`의 바뀐 파일을 모두 덮어쓴다.',
        '빌드 명령으로 빌드한다. 실패하면 재점검은 하지 않는다.',
        '재점검 명령을 돌려 결과를 읽고 조치 전 검출과 견준다. 검출이 있으면 0이 아닌 코드로 끝나는 점검 도구도 있어서, 결과 파일이 있으면 종료 코드와 상관없이 계속 간다.',
        '`gone`(사라짐), `remain`(남음), `added`(새로 생김)를 센다. 재점검하지 않은 점검 도구의 건은 사라짐으로 세지 않고 `uncompared`로 센다.',
        '빌드 성공 + 재점검 성공 + 새로 생긴 검출 0이면 `ok`, 아니면 `problem`.'],
    out=['`state.fullVerify`: 위 숫자와 `buildErrors`, `addedTop`(새로 생긴 검출 상위), `notes`, `workDir`(작업 사본 경로)', '`remediation/verify`: 작업 사본·재점검 결과'],
    stop=['`problem`이면 `fix`로 `finding-fix-agent`가 걸린 오류와 새로 생긴 검출만 고친다(다른 곳은 손대지 않는다). 최대 1번이고 고친 뒤 다시 확인하지는 않는다.',
          '`ok`든 `problem`이든 {step73}으로 간다. 남은 문제는 막지 않고 보고서와 최종 승인에서 사람이 본다.'],
    ex='조치 전 검출 100건 중 사라짐 60, 남음 40, 새로 생김 0이면 "60건이 고쳐졌고 새 문제는 없다"는 뜻이다. 새로 생김이 3이면 고치다가 새 문제가 생긴 것이라 `problem`이다.',
    tip='고친 뒤에 새 문제가 생기는지를 가장 먼저 본다. 이 작업 사본의 경로를 뒤의 확인 명령({step28})이 그대로 쓴다.')
D['step73'] = dict(
    inp=['원본 `state.sourceRoot`와 덧씌움 `dev-resources`'],
    do=['`dev-resources`의 파일마다 같은 상대경로의 원본 파일과 견준다.', '바뀐 파일 목록(`changed`)과 바뀐 줄의 차이(`diff`)를 만든다.'],
    out=['`state.finalDiff`: `changed`(바뀐 파일), `diff`(바뀐 줄)'],
    stop=['바뀐 것이 있으면 `changed` → {step27}로 간다.', '바뀐 것이 없으면 `unchanged` → 검토할 것이 없으니 {step28}로 간다.', '실패해도 {step28}로 간다.'])
D['step27'] = dict(
    inp=['`state.finalDiff.changed`, `state.finalDiff.diff`', '`state.judged.lists`의 공통·레시피·개별 묶음(의도한 조치 방향을 알려 준다)', '`state.componentUpdate.updated`: 올린 라이브러리 목록(빌드 파일 버전 변경이 의도한 것임을 알려 준다)', '`overlay_dir`, `source_dir`'],
    do=['`finding-review-agent`가 바뀐 줄을 본다. 고치지 않는다.',
        '컴파일과 재점검이 못 보는 두 가지만 본다. (1) 바뀐 줄이 묶음의 조치 방향이 뜻한 일을 하는가. (2) 고치기 전과 실행 결과가 달라지는 곳이 있는가(예외가 나는 경우, 비교 결과, 순서, 빈 값의 처리).',
        '`diff`만으로 알 수 없으면 `overlay_dir`의 파일을 읽거나 부르는 쪽을 `knowledgeCallers`로 확인한다. 읽지 않은 것은 `확인 필요`로 적는다.',
        '빌드 파일의 버전 변경은 `components`(올림 결과)와 같은지만 본다. `components`에 있으면 검출을 고치려고 올린 것이다.'],
    out=['`state.review`: `summary`(검토 결론 한두 문장), `notes`(확인이 필요한 곳만: `file`(`파일:줄`), `kind`(`의도와 다름`·`동작 변화`·`확인 필요`), `detail`)'],
    stop=['실패하면 사유를 `state.reviewError`에 남기고 {step28}로 간다.'],
    tip='문제가 없으면 `notes`는 빈 목록이다. 컴파일·재점검이 통과해도 "뜻이 달라졌는지"는 기계가 모르기 때문에 마지막으로 AI가 한 번 읽는다.')
D['step28'] = dict(
    inp=['`state.checkCommand`: 요청서의 확인 명령', '`state.fullVerify.workDir`: {step26}에서 쓴 작업 사본(고친 파일이 덮여 있고 빌드까지 된 폴더)', '`state.sourceRoot`'],
    do=['명령이 없으면 `skipped`로 그냥 지나간다.',
        '있으면 작업 사본 안에서 명령을 돌린다(시간 제한 있음). 비밀처럼 보이는 이름의 환경 변수는 명령에 넘기지 않는다.',
        '종료 코드로 통과 여부(`passed`)를 판정하고, 전체 출력을 `check.log`에 쓴다.'],
    out=['`remediation/check.log`: 명령의 전체 출력', '`state.checkResult`: `exitCode`, `passed`, `timedOut`, `ran`, `message`, 출력 끝부분(`log`)'],
    stop=['`skipped`·`ok`·`problem` 모두 {step29}로 간다. 시험이 깨졌어도 Workflow가 멈추지 않고 보고서와 최종 승인에서 사람이 본다.'],
    ex='확인 명령을 `mvn -o -q test`로 적어 두었다면, 조치가 끝난 작업 사본에서 단위 시험이 돌아 "고친 뒤에도 앱의 시험이 통과하는가"를 알려 준다.')

# ---------------------------------------------------------------- 보고·저장·최종 승인
D['step29'] = dict(
    inp=['지금까지 state에 쌓인 결과 전부: 기준선, 변환 요약, 결정, 예외 설정, 라이브러리, 공통 부품, 개별 수정, 표본·전체 적용, 재점검, 바뀐 줄 검토, 확인 명령', '단계별 실패 사유 열한 가지(변환 규칙 초안, 묶음 판정, 예외 설정, 라이브러리 버전, 공통 부품, 레시피 만들기, 표본 적용, 전체 적용, 개별 수정, 걸린 곳 고치기, 바뀐 줄 검토)'],
    do=['위 값을 한 덩어리 JSON으로 모아 `report.json`에 쓴다. 값이 없는 칸(그 단계를 지나지 않은 경우)은 빈 값으로 둔다.',
        '실패 사유는 `errors` 목록에 단계 이름과 함께 모은다.'],
    out=['`remediation/report.json`: 보고서 원본', '`state.report`: 그 내용'],
    stop=['쓰지 못하면 FAIL로 끝난다(보고서가 없으면 이후 단계가 의미가 없다).'],
    tip='단계 하나가 실패해도 나머지 결과는 보고서에 실린다. 실행 중 실패를 숨기지 않고 `errors`에 적는 것이 이 원본의 목적이다.')
D['step30'] = dict(
    inp=['`report.json`(보고서 원본)와 `judged.json`'],
    do=['판정 요약에 쓸 갈래별 묶음 수를 센다.',
        '`judged.json`과 `report.json`에서 그릴 목록을 거른다: 판정한 묶음, 개별 판단 라이브러리, 사람 조치, 동작 변화로 적용하지 않은 묶음(`held`), `noRecipe`, 못 고친 곳이 있는 묶음, 실제 적용한 묶음, 실패한 단계, 결정 때문에 보류한 라이브러리, 동작 변화로 보류한 라이브러리.',
        '틀(템플릿)에 넣어 `report.md`를 그린다. 구성: 판정 요약, 예외 설정, 라이브러리 버전, 공통 부품, 레시피, 개별 수정, 컴파일·재점검, 확인 명령, 바뀐 줄 검토, 남은 일, 결정 필요 사항, 실행 중 실패.',
        '"남은 일"에는 개별 판단·사람 조치 묶음, 레시피로 고칠 수 없는 묶음, 동작 변화로 적용하지 않은 묶음, 레시피가 못 고친 곳, 버전을 올리지 않은 라이브러리(동작 변화·답하지 않은 결정)가 나온다. 아무것도 없을 때만 "남은 일이 없습니다."가 나온다.'],
    out=['`remediation/report.md`: 사람이 읽는 보고서', '`state.reportDocument`: 문서 내용(최종 승인 화면 안내에 쓴다)'],
    stop=['그리지 못해도 {step31}로 간다.'],
    tip='보고서도 AI가 쓰지 않고 Tool이 원본에서 그린다. 원본(`report.json`)을 고치면 문서가 같이 바뀐다.')
D['step31'] = dict(
    inp=['`judged.json`', '`state.storeDir`(없으면 아무것도 하지 않는다)', '`remediation/recipes`: 이번에 쓴 레시피', '`state.now`: 이번 실행의 시작 시각(`yyyyMMdd-HHmm`)'],
    do=['갈래가 `걸러내기`인 묶음의 판정(`match`, `reason`)을 `<저장 폴더>/finding-policy.json`에 합쳐 쓴다. 지난 것은 지우지 않고 합친다.',
        '이번 레시피를 `<저장 폴더>/recipes/<시작 시각>/` 아래에 복사해 쌓는다.'],
    out=['`<판정 저장 폴더>/finding-policy.json`', '`<판정 저장 폴더>/recipes/<시각>/*.yml`', '`state.stored`'],
    stop=['저장 폴더가 요청서에 없으면 저장하지 않고 지나간다.', '저장하지 못하면 사유를 `state.storeError`에 남기고 {step32}로 간다.'],
    tip='이 저장이 다음 실행의 {step12}(지난 판정 적용)와 {step21}(지난 레시피 참고)로 이어진다. 저장은 사람이 결과를 승인하기 전에 이뤄진다는 점에 유의한다.')
D['step32'] = dict(
    inp=['승인 화면 안내: 보고서 내용, 확인 명령 결과', '내려받을 수 있는 것: `dev-resources`(바뀐 파일, 원본 소스 루트 기준 상대경로 그대로)와 `remediation` 폴더의 문서'],
    do=['Workflow가 멈추고 사람의 결정을 기다린다(`ARCHITECT`).',
        '사람은 보고서와 바뀐 파일을 읽고, 원본에 반영할지 정한다. 원본에 반영하는 일은 이 Workflow가 하지 않는다. 사람이 내려받은 파일로 직접 한다.'],
    out=['`state.finalApproval`: 결정'],
    stop=['`승인` → END. 결과를 확정하고 끝낸다.', '`중지` → STOP. 반영하지 않고 끝낸다. 작업 폴더의 산출물은 그대로 남는다.'],
    tip='이 Workflow는 원본 소스를 고치지 않는다. 고친 파일은 모두 `dev-resources`에만 있고, 원본 반영은 사람의 몫이다.')
