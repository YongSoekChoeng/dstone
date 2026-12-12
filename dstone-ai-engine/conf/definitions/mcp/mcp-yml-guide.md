### 1 MCP 서버 항목

`mcp/**/<server-id>.yml` 파일 맨 위에 감싸는 키 없이 바로 적는다(`common.definition.mcp.McpServerDefinition`).

| 항목 | 필수 | 설명 |
|---|---|---|
| `id` | ✅ | 서버 이름(로그 구분용) |
| `transport` | ✅ | `STDIO`(로컬 프로세스를 띄워 표준 입출력으로 대화) / `SSE`(원격 HTTP 서버에 접속) |
| `command` | STDIO | 서버를 실행할 명령어(예: `npx`) |
| `args` | STDIO | `command`에 넘길 인자 리스트 |
| `url` | SSE | 접속할 서버 URL |
| `workingDir` | | STDIO 서버 프로세스를 띄울 작업 폴더(없으면 만든다). 비우면 엔진의 작업 폴더. 상대 경로로 파일을 저장하는 서버는 꼭 적는다 |
| `allowedTools` | | 이 서버의 Tool 중 실제로 가져올 이름 목록. 비우면 전부 |
| `repeatableTools` | | 같은 인자로 연달아 불러 같은 결과가 나와도 정상인 Tool(기다리는 용도) 이름 목록. "반복 호출" 감지(`dstone.ai.agent.tool.repeat-guard`)에서 빠진다. 비우면 모두 센다 |
| `isolation` | | `shared`(기본): 엔진 전체가 접속 하나를 함께 쓴다. `execution`: Workflow 실행마다 접속(STDIO면 서버 프로세스)을 따로 두고, 실행이 루프를 벗어나면(끝남·실패·승인 대기·일시정지) 닫는다. 화면처럼 상태를 갖는 서버에 쓴다. Workflow 밖(채팅, Agent 한 번 평가)의 호출은 함께 쓰는 접속으로 간다 |
| `requestTimeoutSeconds` | | 요청 하나의 답을 기다리는 시간(초, 1 이상). 비우면 MCP 라이브러리 기본값 20초. 오래 걸리는 Tool이 있는 서버는 늘린다(`browser.yml`은 90) |

접속에 실패한 서버는 로그만 남기고 건너뛴다(엔진 기동은 계속된다).
`command`·`args`·`url`·`workingDir`의 `${이름}`은 `env*.properties` 값으로 바뀐다. 값이 비어 `${이름}`이 그대로 남으면 접속을 시도하지 않고
바로 건너뛴다(로그 "건너뜀 - 설정값이 비어 있습니다"). 설치한 환경에서만 쓰는 서버는 이렇게 환경 값으로 켜고 끈다(예: `common/browser.yml`).

caller별 접근 제어는 서버 단위가 아니라 다른 Tool과 똑같이 `dstone.ai.tool.allowed-by-caller`(Tool 이름 기준)로 한다.

**MCP 서버 예**: `definitions/mcp/common/browser.yml` — 설치해 둔 Playwright MCP를 `node`로 바로 띄우고(폐쇄망에서 내려받지 않게),
화면 재현에 필요한 Tool만 연다. 설치 경로는 `env*.properties` 값으로 받아, 설치하지 않은 환경에서는 건너뛴다.

### 2 MCP 서버 뼈대

**STDIO(로컬 프로세스)** — `definitions/mcp/<폴더>/<server-id>.yml`

```yaml
id: <server-id>
transport: STDIO
command: npx
args: ["-y", "<npm 패키지>", "${APP_HOME}/${APP_NAME}/<노출할 경로>"]
allowedTools: ["<tool1>", "<tool2>"]   # 비우면 전부
```

Windows에서는 `npx`가 실제로는 `npx.cmd`(배치 스크립트)라 `ProcessBuilder`가 바로 실행하지 못한다. 그래서 Windows용
`conf/env.properties`에 `MCP_STDIO_COMMAND_PREFIX=cmd.exe /c`를 넣어 두면 `ConfigMcp`가 커맨드 앞에 붙여서 실행한다.
YAML은 환경마다 고칠 필요가 없다.

**SSE(원격 서버)**

```yaml
id: <server-id>
transport: SSE
url: http://<host>:<port>
allowedTools: []                      # 비우면 전부
```
