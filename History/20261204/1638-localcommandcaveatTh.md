# localcommandcaveatTh

> 생성일시: 2026-12-04 16:38

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/model</command-name>
            <command-message>model</command-message>
            <command-args></command-args>

---

## 질문

<local-command-stdout>Set model to `Opus 5.5` and saved as your default for new sessions</local-command-stdout>

---

## 질문

<pasted_content id="7742">
dstone-ai-engine 를 작업중이야.

테스트 방법에 대한 질문이야.
테스트를 개발서버 하나로 진행할 수 있는 방법이 있을까?
</pasted_content id="7742">

---

## 질문

[Request interrupted by user]

---

## 질문

<pasted_content id="7742">
dstone-ai-engine 를 작업중이야.

테스트 방법에 대한 질문이야.
테스트를 여러요청들이 있어도 개발서버 하나로 진행할 수 있는 방법이 있을까?
</pasted_content id="7742">

---

## 답변

`dstone-ai-engine`은 지금도 엔진이 도는 개발 장비 한 대에서 테스트합니다. 다만 요청(실행)마다 Tomcat JVM을 하나씩 띄웁니다(`max-servers: 4`, 힙 1g씩). "하나로"를 어떤 뜻으로 묻는지에 따라 답이 셋으로 나뉩니다.

## 1. 테스트 서버를 한 번에 하나만 띄우기: 설정만 바꾸면 됩니다

`conf/application.yml`의 `dstone.ai.tool.test-server.max-servers`를 `1`로 바꾸면 됩니다.
- 여러 요청이 와도 서버는 하나만 뜹니다. 나머지 요청은 온 순서대로 기다리고, 대기 상한은 `lock-wait-seconds: 1800`입니다.
- 승인 대기나 일시정지로 쉬는 서버가 있으면, 기다리는 요청을 위해 그 서버를 내리고 자리를 넘깁니다. 쉬던 실행은 이어질 때 서버를 다시 띄웁니다. 이때 DB는 승인 대기에 들어갈 때 이미 원복돼 있어서 잃는 데이터가 없습니다.
- 단점은 처리량입니다. 앞 요청의 검증과 자동 수정 루프가 길면 뒤 요청이 그만큼 기다립니다. 기다리는 동안에도 실행 슬롯(`workflow.pool.max-running`)을 차지합니다.

메모리가 걱정이라면 이 방법이 가장 쉽고 안전합니다.

## 2. JVM 하나에 여러 요청을 함께 올리기: 엔진을 고쳐야 합니다

Tomcat 하나 안에 실행마다 `Service`(포트)를 따로 두는 방식입니다. 실행마다 포트가 다르니 컨텍스트 경로는 원래대로 쓸 수 있습니다. 다만 지금 구조에서는 다음을 고쳐야 합니다.

| 문제 | 이유 | 고칠 곳 |
|---|---|---|
| DB 데이터가 실행끼리 섞임 | 테스트 드라이버는 JVM 안에서 "URL·계정마다 물리 연결 하나"를 씁니다. 그래서 한 실행이 원복하면 다른 실행의 테스트 데이터까지 지워집니다 | `testdriver/TestDriver`·`Holder`의 연결 키에 실행 ID를 넣고, `Control`의 ROLLBACK·STATUS도 실행 단위로 바꿈 |
| 하나가 죽으면 모두 죽음 | OOM, 무한 루프, `System.exit`, reload 실패 뒤 JVM 재시작이 모든 실행에 번집니다. 같이 올라간 실행은 DB도 함께 원복됩니다 | 막을 방법은 없고, 결과의 "원래 환경과 다른 점"에 적는 정도만 할 수 있음 |
| 앱끼리 부딪힘 | 고정 포트를 여는 캐시, Quartz 같은 스케줄러, JMX 이름, 같은 로그 파일 경로가 실행마다 중복됩니다 | 앱마다 경우가 달라 범용으로 막기 어려움 |
| 우회 연결 검사가 틀어짐 | 지금은 "JVM의 DB 연결 수가 드라이버가 연 물리 연결 수보다 많은가"로 봅니다. 실행이 여럿 섞이면 이 기준이 맞지 않습니다 | `SandboxGuard` 쪽 집계 기준 |
| Spring Boot 앱은 안 됨 | 내장 WAS라 실행마다 JVM이 따로 있어야 합니다 | 해당 없음 |

절약되는 것은 Tomcat 바탕 메모리 정도입니다. 앱 클래스는 웹앱 클래스로더마다 다시 올라가니, 힙은 실행 수만큼 늘어납니다. 고칠 범위와 한 실행의 장애가 모두에게 번지는 위험에 비해 얻는 게 적어서 권하지 않습니다.

## 3. 고객사가 실제로 쓰는 개발 서버(사람들이 함께 쓰는 WAS)에 올리기: 권하지 않습니다

11-26 재설계 때 일부러 없앤 경로입니다(설계 문서 `docs/temp/dstone-ai-테스트관련재설계/01.설계.md` 결정 C2, 7.4절).
- 검증이 끝나지 않은 AI 개발 결과가 사람들이 함께 쓰는 서버에 올라갑니다.
- 그 서버의 앱은 커밋하는 원래 드라이버로 DB를 쓰므로 테스트 데이터를 원복할 수 없습니다.
- 여러 요청이 같은 서버에 차례로 덮어 올리면, 어느 결과를 검증했는지도 알 수 없게 됩니다.

## 제안

"장비 한 대, 서버 하나"가 목표라면 1번을 권합니다. 고칠 코드가 없고, 지금 구조의 실행별 격리와 원복 보장도 그대로 남습니다. `max-servers: 1`로 바꾸면서 `lock-wait-seconds`를 실행 하나가 검증과 자동 수정을 마치는 시간보다 넉넉히 잡으면 됩니다. `idle-minutes`를 줄이면 다른 요청이 기다리지 않을 때도 쉬는 서버를 더 빨리 내려 메모리를 돌려받습니다. 기다리는 요청이 있을 때는 이 값과 관계없이 쉬는 서버를 바로 내립니다.

이 방향이 맞다면 `application.yml` 설정과 `docs/09` 11.2절 문구를 이렇게 맞춰 둘까요?
