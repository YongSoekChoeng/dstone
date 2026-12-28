# httplocalhost8081ais

> 생성일시: 2026-12-28 09:24

## 질문

http://localhost:8081/ai/sm/run.html?from=design&requestId=REQ-20261228-001&executionId=45dae52a-49ce-4d14-9687-44ea5226b344 화면에서 도우미에게 질문을 던졌는데 시간이 너무 걸려.

---

## 답변

도우미 질문의 LLM 요청 기록(09:07 요청 → 09:10 응답, 약 3분 반)을 찾아 원인을 보는 중입니다.

---

## 답변

LLM 호출 10회차 기록을 확인했고, 지금은 처음 보낸 입력에 무엇이 들어 있었는지 보고 있습니다.

---

## 답변

## 원인: 도우미가 화면에 이미 넘겨받은 문서를 줄 번호를 알아내려고 다시 읽었습니다

09:07:20에 보낸 질문("관리자 계정은 없다고 설계를 바꿨는데 테스트 시나리오에 왜 이 경고가 남아 있나")에 답이 나오기까지 약 3분 30초가 걸렸습니다. 실행 기록에서 도우미 Agent(`sm-design-assist-agent`)가 일한 내용은 다음과 같습니다.

| 항목 | 값 |
|---|---|
| LLM 호출 | 10번 (한 번에 13~28초, 평균 약 21초) |
| 한 번 호출할 때 시간을 잡아먹은 것 | 생각 출력 2,500~5,200토큰. 입력은 대부분 캐시에서 읽어 영향이 거의 없었습니다 |
| Tool 사용 | `readFileLines`를 9번 불렀고, 그중 2번은 이미 읽은 곳을 또 읽으려다 엔진이 막았습니다 (`03-4.testscenario.json` 87~94줄, `03-1.design.json` 127~130줄) |
| 실제로 쓴 답 | 1번 (마지막 호출) |

결국 시간은 **호출 횟수**에서 나왔습니다. 한 번 호출할 때마다 20초 정도 생각하는데, 그런 호출이 Tool을 부를 때마다 하나씩 늘어 10번이 되었습니다.

그런데 이번에 읽은 파일은 모두 도우미가 처음 받은 입력에 **이미 전문이 들어 있던 문서**입니다.
- `SmAssistService.documentsInput()`(`dstone-ai-engine/src/main/java/net/dstone/ai/sm/assist/SmAssistService.java` 978줄 부근)이 `documents[].content`에 문서 일곱 개, 모두 약 4만 자를 넣어 보냈습니다. 길어서 잘린 문서는 없었습니다(기록에 "뒷부분 생략"이 한 번도 나오지 않습니다).
- 그런데 이 `content`에는 **줄 번호가 없습니다.**
- 반면 Agent 정의(`conf/definitions/agents/sm/sm-design-assist-agent.md`)는 근거를 `evidence.where`에 "문서 이름:줄"로 적게 하고(76줄), 사람에게는 "지금 문서의 줄 번호로 말하라"고 합니다(193줄).

그래서 도우미는 내용을 이미 알면서도 줄 번호를 알아내려고 같은 파일을 `readFileLines`로 조금씩 다시 읽었습니다. 실제로 답의 근거에는 `03-1.design.json:91`, `03-4.testscenario.json:93`처럼 줄 번호가 들어갔습니다. 질문이 어려웠던 탓이 아니라, 입력 모양과 답 모양이 맞지 않아 생긴 헛걸음입니다.

## 고칠 방법 (제안)

1. **넘기는 문서에 줄 번호를 붙입니다.** `SmAssistService.documentsInput()`이 `content`를 만들 때 줄마다 `91| …`처럼 번호를 붙입니다. 이렇게 하면 도우미가 따로 읽지 않아도 줄 번호를 바로 적을 수 있습니다.
2. **입력 설명을 한 줄 고칩니다.** Agent 정의의 `content` 설명(64줄)에 "줄 번호가 붙어 있다. 생략 표시가 없는 문서는 다시 읽지 않는다"를 적습니다. 그러면 파일 Tool은 잘린 문서나 소스를 볼 때만 쓰게 됩니다.

**기대 효과:** 이번 질문이라면 Tool 호출 9번이 거의 사라지고 LLM 호출이 한두 번으로 줄어듭니다. 시간은 3분 30초에서 20~45초 정도가 될 것으로 봅니다. 한 번 호출에 21초쯤 걸린다는 이번 기록을 바탕으로 잡은 값입니다. 다만 소스 확인이 필요한 질문이면 그만큼 호출이 늘어납니다. 대가로 입력 글자 수가 5~8% 늘지만, 이 입력은 캐시로 읽히므로 시간에는 거의 영향이 없습니다.

**확인 방법:** 경제적으로 하기 위해 시험을 먼저 돌리고, 같은 질문으로 도우미를 한 번만 다시 불러 호출 횟수와 시간을 비교합니다. 지금 8081은 Windows 쪽 인스턴스라서 실제 확인은 WSL 사본(8181)에서 하겠습니다.

이대로 진행할까요?

---

## 질문

응 이대로 진행해. 그리고 커밋 푸시해.

---

## 답변

readFileLines와 같은 모양(`줄번호: 내용`)으로 줄 번호를 붙이도록 `SmAssistService`를 고치는 중입니다.

---

## 답변

Now the Agent definition: the input description and the version history.

---

## 답변

코드와 정의는 고쳤고, 이제 빌드하고 8181 사본에서 확인해 보겠습니다. 먼저 8181에 무엇이 떠 있는지 봅니다.

---

## 답변

Windows 쪽 요청 파일은 WSL에서도 읽힙니다. 먼저 컴파일하고 시험을 돌리겠습니다.

---

## 답변

시험은 모두 통과했습니다. 바뀐 내용을 다룰 문서가 있는지 확인하겠습니다.

---

## 답변

고쳐서 커밋 `de547ce1`로 main에 푸시했습니다. 다만 실제로 빨라졌는지는 아직 확인하지 못했습니다. 아래 "직접 해 주실 일"을 해 주시면 그때 잴 수 있습니다.

## 고친 내용

이제 도우미가 받는 문서에 처음부터 줄 번호가 붙어 있습니다. 그래서 근거에 "문서:줄"을 적으려고 같은 파일을 다시 읽을 필요가 없습니다.

1. **문서에 줄 번호 붙이기**: `dstone-ai-engine/src/main/java/net/dstone/ai/sm/assist/SmAssistService.java`
   - `numberLines()`를 새로 만들었습니다. 줄마다 `readFileLines`와 같은 `12: 내용` 모양으로 번호를 붙입니다.
   - `documentsInput()`이 이 함수를 써서 `content`를 채웁니다. 문서가 길어 일부만 넣을 때는 넣은 앞부분에만 번호를 붙이고, 생략 안내는 지금처럼 끝에 남깁니다.
2. **도우미 정의**: `dstone-ai-engine/conf/definitions/agents/sm/sm-design-assist-agent.md`, 1.17.0에서 1.18.0으로 올렸습니다.
   - `content` 설명에 "줄 번호가 붙어 있다. 생략 표시가 없는 문서는 파일 Tool로 다시 읽지 않는다"를 적었습니다.
3. **시험과 문서**
   - 시험 `SmAssistNumberLinesTest`를 새로 만들었습니다. 이 시험을 포함해 `SmAssist*Test` 일곱 개, 28건이 모두 통과했습니다.
   - 설명 문서의 Agent 팝업 자료(`docs/05.dstone-ai-engine/assets/sm-agent-defs.js`)를 다시 뽑았습니다.
   - 이번 측정과 원인을 `.claude/docs/ai-engine-tuning.md` 끝에 "2026-12-28" 절로 남겼습니다.

작업 폴더에는 이번 일과 관계없는, 커밋하지 않은 변경이 있었습니다. 시나리오 Agent 정의 두 개와 튜닝-1227 계획서입니다. 이것들은 커밋에 넣지 않았습니다. 팝업 자료를 다시 뽑을 때도 그 두 정의는 커밋된 내용으로 넣었습니다.

## 아직 확인하지 못한 것

처음에는 WSL 사본(8181)에서 같은 질문으로 확인하겠다고 했는데, 해 보니 할 수 없었습니다.
- 이 요청의 문서 경로가 `C:/Users/...` 모양의 Windows 경로라서, WSL에서 띄운 엔진은 이 요청을 그대로 다시 열 수 없습니다.
- 지금 8181에 떠 있는 것도 튜닝-1227 작업용 사본입니다(`temp/ae-1227`).

그래서 빨라졌는지는 Windows 8081에서 확인해야 합니다.

## 직접 해 주실 일

1. Windows 쪽 `D:/AppHome/framework/dstone`에서 `git pull`을 받고 dstone-ai-engine을 다시 빌드한 뒤 8081을 다시 띄워 주세요.
2. 같은 화면에서 도우미에게 같은 질문을 한 번 해 주세요.
3. 질문하셨다고 말씀해 주시면 `execution.log`에서 LLM을 몇 번 불렀고 시간이 얼마나 걸렸는지 비교해 드리겠습니다. 지난번 3분 30초가 20~45초 정도로 줄 것으로 예상합니다.

---

## 질문

에러가 나는데? 

<pasted_content id="068a">

Error starting ApplicationContext. To display the condition evaluation report re-run your application with 'debug' enabled.
2026-12-28 09:20:12 ERROR [org.springframework.boot.SpringApplication] Application run failed
org.springframework.beans.factory.UnsatisfiedDependencyException: Error creating bean with name 'chatController': Unsatisfied dependency expressed through field 'agentRegistry': Error creating bean with name 'agentRegistry': Invocation of init method failed
    at org.springframework.beans.factory.annotation.AutowiredAnnotationBeanPostProcessor$AutowiredFieldElement.resolveFieldValue(AutowiredAnnotationBeanPostProcessor.java:767)
    at org.springframework.beans.factory.annotation.AutowiredAnnotationBeanPostProcessor$AutowiredFieldElement.inject(AutowiredAnnotationBeanPostProcessor.java:748)
    at org.springframework.beans.factory.annotation.InjectionMetadata.inject(InjectionMetadata.java:146)
    at org.springframework.beans.factory.annotation.AutowiredAnnotationBeanPostProcessor.postProcessProperties(AutowiredAnnotationBeanPostProcessor.java:493)
    at org.springframework.beans.factory.support.AbstractAutowireCapableBeanFactory.populateBean(AbstractAutowireCapableBeanFactory.java:1444)
    at org.springframework.beans.factory.support.AbstractAutowireCapableBeanFactory.doCreateBean(AbstractAutowireCapableBeanFactory.java:602)
    at org.springframework.beans.factory.support.AbstractAutowireCapableBeanFactory.createBean(AbstractAutowireCapableBeanFactory.java:525)
    at org.springframework.beans.factory.support.AbstractBeanFactory.lambda$doGetBean$0(AbstractBeanFactory.java:333)
    at org.springframework.beans.factory.support.DefaultSingletonBeanRegistry.getSingleton(DefaultSingletonBeanRegistry.java:371)
    at org.springframework.beans.factory.support.AbstractBeanFactory.doGetBean(AbstractBeanFactory.java:331)
    at org.springframework.beans.factory.support.AbstractBeanFactory.getBean(AbstractBeanFactory.java:196)
    at org.springframework.beans.factory.support.DefaultListableBeanFactory.instantiateSingleton(DefaultListableBeanFactory.java:1225)
    at org.springframework.beans.factory.support.DefaultListableBeanFactory.preInstantiateSingleton(DefaultListableBeanFactory.java:1191)
    at org.springframework.beans.factory.support.DefaultListableBeanFactory.preInstantiateSingletons(DefaultListableBeanFactory.java:1121)
    at org.springframework.context.support.AbstractApplicationContext.finishBeanFactoryInitialization(AbstractApplicationContext.java:994)
    at org.springframework.context.support.AbstractApplicationContext.refresh(AbstractApplicationContext.java:621)
    at org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext.refresh(ServletWebServerApplicationContext.java:143)
    at org.springframework.boot.SpringApplication.refresh(SpringApplication.java:756)
    at org.springframework.boot.SpringApplication.refreshContext(SpringApplication.java:445)
    at org.springframework.boot.SpringApplication.run(SpringApplication.java:321)
    at org.springframework.boot.builder.SpringApplicationBuilder.run(SpringApplicationBuilder.java:154)
    at net.dstone.ai.DstoneAiEngineApplication.main(DstoneAiEngineApplication.java:54)
Caused by: org.springframework.beans.factory.BeanCreationException: Error creating bean with name 'agentRegistry': Invocation of init method failed
    at org.springframework.beans.factory.annotation.InitDestroyAnnotationBeanPostProcessor.postProcessBeforeInitialization(InitDestroyAnnotationBeanPostProcessor.java:220)
    at org.springframework.beans.factory.support.AbstractAutowireCapableBeanFactory.applyBeanPostProcessorsBeforeInitialization(AbstractAutowireCapableBeanFactory.java:426)
    at org.springframework.beans.factory.support.AbstractAutowireCapableBeanFactory.initializeBean(AbstractAutowireCapableBeanFactory.java:1807)
    at org.springframework.beans.factory.support.AbstractAutowireCapableBeanFactory.doCreateBean(AbstractAutowireCapableBeanFactory.java:603)
    at org.springframework.beans.factory.support.AbstractAutowireCapableBeanFactory.createBean(AbstractAutowireCapableBeanFactory.java:525)
    at org.springframework.beans.factory.support.AbstractBeanFactory.lambda$doGetBean$0(AbstractBeanFactory.java:333)
    at org.springframework.beans.factory.support.DefaultSingletonBeanRegistry.getSingleton(DefaultSingletonBeanRegistry.java:371)
    at org.springframework.beans.factory.support.AbstractBeanFactory.doGetBean(AbstractBeanFactory.java:331)
    at org.springframework.beans.factory.support.AbstractBeanFactory.getBean(AbstractBeanFactory.java:201)
    at org.springframework.beans.factory.support.DefaultListableBeanFactory.resolveBean(DefaultListableBeanFactory.java:1232)
    at org.springframework.beans.factory.support.DefaultListableBeanFactory.doResolveDependency(DefaultListableBeanFactory.java:1711)
    at org.springframework.beans.factory.support.DefaultListableBeanFactory.resolveDependency(DefaultListableBeanFactory.java:1658)
    at org.springframework.beans.factory.annotation.AutowiredAnnotationBeanPostProcessor$AutowiredFieldElement.resolveFieldValue(AutowiredAnnotationBeanPostProcessor.java:764)
    ... 21 more
Caused by: java.lang.IllegalStateException: agents/sm/sm-design-assist-agent.md가 올바른 YAML이 아닙니다 - mapping values are not allowed here
 in 'string', line 65, column 33:
        content: string, 내용. 줄마다 "12: " 모양으로 줄 번호가 붙어 있다(번호는 글이 아니다) ... 
                                    ^
</pasted_content id="068a">

---

## 답변

원인은 제가 정의 파일에 넣은 `"12: "`입니다. YAML에서는 줄 중간에 `: `(쌍점과 띄어쓰기)가 오면 값이 아니라 새 키로 읽혀서 정의 파일 전체를 읽지 못했습니다. 쌍점이 없는 문장으로 바꾸고, 이번에는 정의 파일을 실제로 읽어 보는 시험까지 돌리겠습니다.

---

## 답변

Python으로 읽어 보니 YAML은 이제 문제없이 읽힙니다. 엔진이 부팅할 때 정의 파일을 확인하는 시험(`DefinitionBootTest`)도 돌리겠습니다.

---

## 답변

부팅 시험이 통과했습니다. 팝업 자료를 다시 뽑고 커밋·푸시합니다.

---

## 답변

제 실수였습니다. 고쳐서 커밋 `bca33e26`으로 푸시했습니다.

## 무엇이 잘못됐나

도우미 정의 `dstone-ai-engine/conf/definitions/agents/sm/sm-design-assist-agent.md`의 `content` 설명(65줄)에 `"12: " 모양으로`라는 글을 넣었습니다. YAML은 줄 중간에 쌍점과 띄어쓰기(`: `)가 나오면 그 자리를 새 키의 시작으로 읽습니다. 그래서 정의 파일 전체가 올바른 YAML이 아니게 됐고, 부팅할 때 Agent 정의를 읽는 `agentRegistry`가 실패해 엔진이 뜨지 않았습니다.

앞서 돌린 시험은 Java 쪽 `SmAssist*Test`뿐이었습니다. 정의 파일을 읽어 보는 시험은 돌리지 않아서 이 실수를 놓쳤습니다.

## 고친 것

- 설명을 쌍점이 없는 "줄마다 맨 앞에 줄 번호가 붙어 있다"로 바꿨습니다. 뜻은 같습니다.
- 이번에는 정의 파일 쪽도 확인했습니다.
  - Python으로 YAML을 직접 읽어 봤더니 오류 없이 읽혔습니다.
  - 부팅할 때처럼 정의를 확인하는 `DefinitionBootTest`도 통과했습니다.
- 설명 문서의 Agent 팝업 자료 `docs/05.dstone-ai-engine/assets/sm-agent-defs.js`에서도 같은 글을 고쳤습니다.

Java 코드(`SmAssistService.numberLines()`)는 그대로입니다. 그 코드가 문서에 붙이는 줄 번호 모양은 계속 `12: 내용`입니다.

## 다시 해 주실 일

1. Windows 쪽 `D:/AppHome/framework/dstone`에서 `git pull`을 다시 받아 주세요. 정의 파일만 바뀌었으니 다시 빌드할 필요는 없습니다. 8081만 다시 띄우면 됩니다.
2. 같은 화면에서 도우미에게 같은 질문을 해 주세요.
3. 질문하셨다고 알려 주시면 `execution.log`에서 LLM을 몇 번 불렀고 얼마나 걸렸는지 보고, 지난번 3분 30초와 비교해 드리겠습니다.

---

## 질문

질문을 했어.

---

## 답변

질문이 아직 진행 중입니다(09:23:57에 2회차). 새 코드가 문서에 줄 번호를 붙여 보냈는지, 무엇을 읽고 있는지 확인하겠습니다.

---

## 답변

줄 번호는 제대로 붙어서 갔습니다. 그런데도 도우미가 `03-4.testscenario.json`을 다시 읽고 있습니다. 끝날 때까지 기다린 뒤 이유를 보겠습니다.

---

## 답변

같은 질문에 대한 답이 **3분 31초에서 37초로** 줄었습니다. 기대했던 20~45초 안에 들어왔습니다.

## 고치기 전과 후

Windows 8081 `execution.log`에서 지난번(09:07)과 이번(09:23) 질문을 비교했습니다.

| | 고치기 전 | 고친 뒤 |
|---|---|---|
| LLM 호출 | 10번 | 3번 |
| 파일 다시 읽기(`readFileLines`) | 9번 (그중 2번은 엔진이 막음) | 2번 |
| 한 번 호출할 때 생각한 양 | 2,500~5,200토큰 | 1,500~1,800토큰 |
| 걸린 시간 | 211초 | 36초 |

새 코드가 일곱 개 문서 모두에 `1: …`, `2: …`처럼 줄 번호를 붙여 보낸 것도 요청 기록에서 확인했습니다. 도우미는 근거를 `03-4.testscenario.json:87-97`처럼 받은 번호 그대로 적었습니다. 호출 횟수뿐 아니라 한 번 호출할 때 생각하는 양도 절반 아래로 줄었습니다. 줄 번호를 찾느라 헤매던 생각이 없어진 것으로 보입니다.

다시 읽기가 아직 두 번 남아 있습니다. 둘 다 이미 받은 테스트 시나리오(86~106줄, 1~15줄)를 한 번 더 맞춰 본 것입니다. 한 번에 11~14초씩이라 이번에는 더 손대지 않았습니다.

측정 결과는 `.claude/docs/ai-engine-tuning.md`의 "2026-12-28" 절에 적어 커밋 `72e10238`로 푸시했습니다.

## 도우미 답에서 눈에 띈 점

도우미의 답은 다음과 같았습니다.
- 지난번 제안을 반영해서 B-04-예2를 확인하는 줄(시나리오 8번 줄)은 이미 들어가 있다.
- 다만 시나리오 원본 아래쪽의 데이터 경고(`dataWarning`, 105줄)에 "줄을 쓰지 못했다"는 옛 문구가 그대로 남아 있다.
- 이 경고는 참고용이라 실행에는 지장이 없으니 그냥 승인해도 된다.

내용은 맞습니다. 그런데 도우미는 이 옛 문구를 고치자는 제안을 내지 않았습니다. 그래서 승인 화면에는 사실과 다른 경고가 계속 보일 것입니다.

이유는 이렇게 추정합니다. 도우미의 제안은 원본 문서의 목록에 든 항목만 고칠 수 있는데, 이 경고는 목록 항목이 아닌 칸이라 고칠 길이 없었던 것 같습니다. 다만 코드로 확인해 본 것은 아닙니다.

필요하시면 이 경고 문구를 도우미가 고칠 수 있게 할지, 아니면 줄을 반영할 때 저절로 지워지게 할지 살펴보겠습니다.
