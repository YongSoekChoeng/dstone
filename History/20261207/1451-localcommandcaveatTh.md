# localcommandcaveatTh

> 생성일시: 2026-12-07 14:51

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/clear</command-name>
            <command-message>clear</command-message>
            <command-args></command-args>

---

## 질문

dstone-ai-engine 에서 테스트서버에 대한 고민을 하고 있어.
현재는 테스트서버를 서버딴에서 띄우기 때문에 요청이 많아질 수록 서버의 메모리부하가 많아질 것 같아.
이 문제를 근본적으로 해결할 방법이 없을까?

---

## 답변

먼저 지금 테스트 서버가 어떻게 동작하는지 확인하겠습니다.

---

## 답변

지금 구조부터 확인했습니다. `TestServerTool.java:620` 부근을 보면 테스트 서버는 엔진이 `ProcessBuilder`로 띄우는 **별도 Tomcat JVM**입니다. 그래서 늘어나는 메모리는 엔진 힙이 아니라 엔진이 도는 **호스트의 메모리**입니다.

## 지금 상태

`conf/application.yml`의 `test-server` 설정을 보면 메모리에는 이미 상한이 있습니다.

| 설정 | 값 | 효과 |
|---|---|---|
| `max-servers` | 4 | 동시에 뜨는 서버는 4개까지이고, 넘으면 기다립니다 (`lock-wait-seconds` 1800) |
| `max-heap` | 1g | 서버 하나의 힙 상한 |
| `idle-minutes` | 10 | 승인 대기나 일시정지가 10분 넘으면 서버를 내립니다 |

그래서 요청이 늘어도 메모리가 끝없이 늘지는 않습니다. 대신 **기다리는 시간이 늘어납니다**. 서버 하나는 힙 1GB에 metaspace와 스레드 메모리까지 더해지니, 4개면 대략 5~6GB를 차지할 것으로 봅니다. 이 숫자는 추정이라 실제 RSS를 재 봐야 합니다.

근본 문제는 메모리가 넘치는 것 자체가 아닙니다. **테스트 서버를 돌리는 용량이 엔진 호스트 한 대에 묶여 있다**는 점입니다. 서버 수를 늘리려면 엔진 장비를 키우는 수밖에 없습니다. 엔진을 k8s Pod로 띄우면 자식 프로세스도 같은 cgroup에 들어갑니다. 그래서 테스트 서버가 메모리를 많이 쓰면 엔진까지 OOMKill될 수 있습니다. 지금 `k8s/` 매니페스트에는 resources 제한이 없어서 이 문제가 아직 드러나지 않았을 뿐입니다.

## 근본 해결: 테스트 서버 실행을 엔진 밖의 "테스트 러너"로 분리

엔진은 제어만 맡고, 테스트 서버는 따로 띄운 러너 노드에서 돌립니다. 용량이 부족하면 러너 장비만 추가하면 됩니다.

```
[ai-engine] ──(start / reflect / stop / rollback)──▶ [테스트 러너 A]  Tomcat × n
     │                                                [테스트 러너 B]  Tomcat × n
     └ 러너 선택: 빈 자리, 남은 메모리, 그 리비전이 이미 있는 러너 우선
```

설계할 때 걸리는 부분과 풀 방법은 다음과 같습니다.

| 걸리는 부분 | 방법 |
|---|---|
| 리비전 폴더가 큼 (testApp은 654MB) | 리비전은 한 번 만들면 바뀌지 않습니다. 러너는 `(프로젝트, 리비전)`별로 한 번만 받아 캐시하고, 호출마다 보내는 것은 개발 결과 overlay와 삭제 목록뿐입니다. 이 구조는 지금 `RunLayer`의 층 구조와 그대로 맞습니다 |
| Workflow·Agent가 서버 주소에 접속해야 함 | `startTestServer` 결과의 `url`을 러너 호스트 주소로 돌려줍니다. `browser_navigate`와 `dbQuery`(`TestDriverClient`의 제어 창구)는 러너 주소로 묶습니다. 지금 `TestServerRegistry`가 하는 묶기에서 주소만 바뀝니다 |
| 개발 DB 접속, 외부 접속 차단 | 러너 호스트에서 개발 DB에 접속할 수 있어야 합니다. `SandboxGuard`의 JVM 옵션 차단은 러너에서도 똑같이 동작합니다 |
| 소규모 현장 | 인터페이스 하나에 구현을 둘 둡니다: `LocalRunner`(지금처럼 엔진 안)와 `RemoteRunner`. 기본값은 Local이라 지금 동작은 바뀌지 않습니다 |
| 범용성 규칙 | 러너는 Workflow를 모르는 단순한 실행기로 둡니다. 받는 것은 리비전, overlay, JVM 옵션, 드라이버뿐입니다 |

러너를 별도 장비에 두면 보안도 나아집니다. 고객 코드가 엔진과 다른 호스트에서 돌기 때문입니다. k8s가 있는 현장이면 러너가 테스트 서버를 Pod로 띄우게 할 수도 있습니다. 다만 폐쇄망 현장에는 k8s가 없는 경우가 많으니, VM 위에서 도는 러너를 먼저 만드는 쪽을 권합니다.

## 분리와 상관없이 바로 할 수 있는 것

1. **승인 대기·일시정지가 되면 바로 서버 내리기** (`idle-minutes: 0`). 사람이 결정하는 동안은 몇 시간씩 걸리기도 하는데, 그동안 메모리를 붙잡고 있는 것이 가장 큰 낭비입니다. 원복은 이미 끝난 상태이고 다시 띄우는 데 12초 정도 걸립니다. 이렇게 하면 메모리를 쓰는 기준이 "진행 중인 요청 수"에서 "지금 서버가 필요한 step 수"로 줄어듭니다.
2. **테스트 서버 JVM 옵션 줄이기**: `-XX:+UseSerialGC`, `-XX:TieredStopAtLevel=1`, `-XX:MaxMetaspaceSize`를 씁니다. 같은 리비전을 여러 실행이 띄우는 일이 많다면 리비전별 AppCDS 아카이브를 만들어 클래스 메타데이터를 프로세스끼리 공유하게 할 수 있습니다.
3. **먼저 재기**: 서버 하나의 실제 RSS와, step 기준으로 서버가 동시에 몇 개 필요한지 재면 러너를 몇 대 둘지 정할 수 있습니다.

권하는 순서는 1~3을 먼저 적용하고 실측한 뒤, 러너 분리를 설계하는 것입니다. 원하시면 러너 분리 설계를 `docs/temp/dstone-ai-테스트관련재설계/02.테스트러너분리.md`에 정리하겠습니다. 프로토콜, 리비전 배포, 러너 선택, 장애 처리까지 넣겠습니다.
