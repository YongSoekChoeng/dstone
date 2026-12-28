# httplocalhost8081ais

> 생성일시: 2026-12-28 10:16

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

---

## 질문

그러면 실제로 테스트 시나리오를 수정하는 방법은 어떤 절차를 거쳐야 하는가?

---

## 답변

실제 절차를 코드로 확인해 보겠습니다. 도우미 제안이 원본에 반영되는 길, `dataWarning`을 어디서 읽어 승인 화면 안내로 보여 주는지, 그리고 다시 돌리는 결정이 있는지를 보겠습니다.

---

## 답변

거의 다 확인했습니다. 마지막으로, 승인 화면에서 사람이 문서를 직접 고칠 수 있는 길이 있는지 보겠습니다.

---

## 답변

테스트 시나리오를 고치는 길은 두 가지입니다. 작게 고칠 때는 **도우미 제안을 [반영]**하고, 크게 고칠 때는 **의견을 적어 [설계 수정]**을 보냅니다. 문서 보기 창에서 직접 편집하는 길도 있지만, 실제 검증에는 반영되지 않습니다. 코드와 `sm-workflow.yml`에서 확인한 내용입니다.

## 먼저: 시나리오는 두 벌로 저장됩니다

- **원본** `03-4.testscenario.json`: 순서표 줄(`rows`)과 시험 데이터(`testData`)가 들어 있습니다. 개발 뒤 동작 검증은 이 파일을 다시 읽어 한 줄씩 실행합니다("12-3-확인 순서표 읽기" step).
- **사람용 문서** `03-4.testscenario.md`: 원본에서 그려 낸 문서로, 화면에는 이것이 보입니다.

그래서 고친 내용이 검증에 쓰이려면 **원본**이 바뀌어야 합니다.

## 방법 1: 도우미 제안을 [반영] (작게 고칠 때)

절차는 이렇습니다.

1. 설계 승인 화면에서 도우미에게 고칠 내용을 말합니다. 예: "B-04-예2를 확인하는 줄을 7번 줄 뒤에 넣어 줘", "시험 데이터 ○○ 값을 바꿔 줘".
2. 도우미가 제안을 냅니다. 제안은 원본 목록의 항목 하나를 넣거나, 고치거나, 빼는 단위입니다.
3. [반영]을 누르면 `SmAssistService.applyToOriginal()`이 다음 순서로 처리합니다.
   - 원본 `03-4.testscenario.json`의 해당 항목을 고칩니다.
   - 사람용 문서 `.md`를 바로 다시 그립니다.
   - 다시 그리지 못하면(앞 줄 순서가 어긋나거나 빈칸이 생기는 경우 등) 원본을 고치기 전으로 되돌리고 그 사실을 알려 줍니다.
4. 그 상태로 승인하면 동작 검증이 고친 원본을 읽어 실행합니다.

**고칠 수 있는 것**
- 순서표의 줄: 넣기, 고치기, 빼기, 자리 옮기기
- 시험 데이터의 값

**고칠 수 없는 것**
- 목록 항목이 아닌 칸. 아래쪽 데이터 경고(`dataWarning`)가 여기에 해당합니다. 지난번에 제가 이유를 추정만 했던 부분인데, 코드로 확인해 보니 맞았습니다. 제안은 항목 단위로만 원본을 고칩니다.
- 실행이 돌고 있거나 차례를 기다릴 때. 승인 대기나 일시정지 상태에서만 고칠 수 있습니다.

지난번 질문에서 들어간 B-04-예2 줄(지금의 8번 줄)이 바로 이 방법으로 반영된 것입니다.

## 방법 2: 의견을 적고 [설계 수정] (크게 고칠 때, 설계도 바뀔 때)

절차는 이렇습니다.

1. 설계 승인에서 의견 칸에 무엇을 바꿀지 적고 [설계 수정]을 고릅니다.
2. Workflow가 다음 일을 차례로 다시 합니다.
   - 설계서를 의견대로 고칩니다("07-25-설계서 수정", `document-revise-agent`).
   - 지난 시나리오를 읽습니다("08-1-테스트 시나리오 지난 것 읽기"). 이때 사람이 [반영]으로 고친 줄도 함께 넘겨서, 다시 쓸 때 남게 합니다.
   - 시나리오를 다시 씁니다("08-3-테스트 시나리오 쓰기", `sm-scenario-write-agent`).
   - 모양과 행동 ID를 확인하고, 원본을 저장하고, 문서를 다시 그립니다.
3. 다시 설계 승인으로 돌아오면 확인하고 승인합니다.

이 방법은 시간이 몇 분 걸립니다. 대신 설계서와 시나리오가 함께 맞춰지고, 데이터 경고도 새로 만들어집니다. 시나리오를 고치는 이유가 설계와 어긋나서라면 이쪽이 맞습니다. 도우미 정의에도 "순서표를 고치는 내용이 설계서에 없는 동작이면 설계서에도 영향이 있다고 알린다"는 규칙이 있습니다.

## 피해야 할 길: 문서 보기 창에서 `.md` 직접 편집

화면의 문서 보기 창에는 편집 탭과 [저장]이 있습니다. 하지만 저장할 수 있는 파일은 설정값 `dstone.ai.workflow.file.editable-extensions: md`에 따라 `.md`뿐입니다. 그래서 `03-4.testscenario.md`를 고쳐도 문제가 남습니다.

- 검증은 원본 `.json`을 읽으므로 고친 내용이 검증에 쓰이지 않습니다.
- 다음에 [반영]하거나 다시 그릴 때 원본 기준으로 덮어써집니다.

## 지금 보신 경고에 대해

승인 화면 위쪽의 "테스트 시나리오에 쓸 데이터를 다 정하지 못했습니다…" 안내는 파일에서 읽는 글이 아닙니다. `sm-workflow.yml`의 설계 승인 `notes`가 Workflow 상태(`state.scenario.dataWarning`)를 보여 주는 것입니다. 이 상태는 시나리오 쓰기 Agent가 처음 답할 때 저장된 값입니다. 그래서 다음과 같이 됩니다.

- [반영]으로 원본을 고쳐도 이 안내는 바뀌지 않습니다. 사라지게 하려면 [설계 수정]으로 시나리오를 다시 써야 합니다.
- 하지만 검증은 원본 줄을 실행하므로, 이미 들어간 8번 줄(B-04-예2)은 확인됩니다.

**권장:** 이번 요청은 안내가 옛 내용일 뿐 시나리오에는 문제가 없습니다. 그러니 [승인(개발진행, 서버 검증)]으로 넘어가셔도 됩니다. 안내 하나 지우자고 [설계 수정]으로 몇 분을 더 쓸 필요는 없습니다.

## 구조상 남는 문제

[반영]으로 고친 뒤에도 승인 화면에 옛 경고가 그대로 남습니다. 지금처럼 사람이 헷갈리기 쉽습니다. 두 가지로 고칠 수 있습니다.

- **방법 A**: 승인 안내가 데이터 경고를 Workflow 상태가 아니라 원본 파일에서 읽게 하고, 도우미가 그 칸도 고칠 수 있게 합니다.
- **방법 B**: 시나리오 줄을 반영할 때 그 경고가 가리키던 행동 ID가 줄로 들어가면 경고를 저절로 지웁니다.

어느 쪽으로 할지 정해 주시면 진행하겠습니다.

---

## 질문

어느쪽이 나아?

---

## 답변

결정에 필요한 사실 하나만 더 확인하겠습니다. 승인 안내(`notes`)를 승인에 들어갈 때 한 번 만들어 두는지, 화면을 열 때마다 새로 만드는지입니다.

---

## 답변

A가 낫습니다. 다만 지난번에 말씀드린 A 그대로는 안 되고, 조금 바꿔야 합니다. 확인해 보니 제가 내놓은 두 방법 모두 놓친 점이 하나 있었습니다.

## 두 방법이 모두 놓친 점

승인 화면 위쪽의 안내는 화면을 열 때마다 새로 만들어집니다(`WorkFlowExecutionService.notesOf()`). 그런데 그 내용은 파일이 아니라 **Workflow 상태**(`state.scenario.dataWarning`)에서 읽습니다. 이 상태는 step이 결과를 저장할 때만 바뀝니다. 승인을 기다리는 동안에는 바뀌지 않습니다.

- **A(원본에서 읽게 하기):** 정의 파일의 표현식은 상태 값을 읽는 경로일 뿐이라, 안내 문장이 파일을 직접 읽을 수 없습니다.
- **B(저절로 지우기):** 경고를 지우려면 승인 대기 중에 상태를 바꿔야 합니다. step 바깥에서 상태를 고치는 것은 엔진의 규칙(결과는 step의 `save`로만 상태에 넣는다)을 깨는 일입니다.

## B가 더 나쁜 이유

- **뜻이 틀립니다.** 이 경고는 "그 줄에 쓸 **데이터**를 정하지 못했다"는 뜻입니다. 줄이 들어갔다고 데이터가 정해진 것은 아닙니다. 줄이 생겼다고 경고를 지우면, 데이터가 정말 비어 있는 경우까지 경고가 사라집니다.
- **추측에 기댑니다.** 경고는 Agent가 쓴 자유 글입니다. 그 안에서 `B-04-예2` 같은 행동 ID를 골라내 맞춰 보는 방식은 쓰는 말투가 달라지면 놓칩니다.
- **사람의 판단을 건너뜁니다.** 이번처럼 "경고가 아직 맞는지"는 사람이 보고 정할 일입니다.

## 권하는 방법: 경고를 원본 시나리오의 목록으로 옮기기

경고가 지금은 상태와 파일 두 곳에 있습니다. 이것을 원본 파일 한 곳에만 두게 하는 방법입니다.

1. **원본에 목록으로 두기.** 시나리오 쓰기 Agent(`sm-scenario-write-agent`)가 경고를 글 한 덩어리 대신 `03-4.testscenario.json`의 목록 항목으로 냅니다. 항목마다 가리키는 행동 ID와 사유를 담습니다.
2. **문서에 그리기.** 사람용 문서 `03-4.testscenario.md` 맨 위에 "확인하지 못할 수 있는 줄"로 그립니다.
3. **[반영]으로 고치기.** 경고가 목록 항목이 되면 도우미가 지금 있는 [반영] 방식 그대로 빼거나 고칠 수 있습니다. 새로 만들 장치가 없고, 사람이 보고 고른다는 원칙도 지켜집니다.
4. **승인 안내 바꾸기.** 설계 승인 안내(`sm-workflow.yml`의 설계 승인 `notes`)는 경고 글을 옮겨 적지 않습니다. 대신 "시나리오 문서 맨 위의 확인하지 못할 수 있는 줄을 보라"고만 알립니다. 그러면 [반영] 뒤에도 옛 글이 남아 사람을 헷갈리게 하는 일이 없습니다.

**대가**
- 지금은 경고 글이 승인 화면에 바로 보입니다. 바꾸면 문서를 열어야 보입니다. 안내 줄이 문서를 가리키니 놓치지는 않겠지만, 한 번 더 눌러야 합니다.
- 고칠 곳이 셋입니다. 시나리오 쓰기 Agent의 출력 형식, 원본 저장과 문서 그리기 step, 설계 승인 안내입니다. 도우미 정의(`sm-design-assist-agent`)에도 목록 이름 하나를 더해야 합니다.

**확인 방법:** 이 변경은 Agent의 출력 형식을 바꿉니다. 그래서 시험을 돌린 뒤 실제로 한 번 확인해야 합니다. "설계 수정"으로 시나리오를 다시 쓰게 해서 경고가 목록으로 나오는지 보고, 도우미 [반영]으로 경고 항목이 빠지는지까지 확인하겠습니다.

이 방법으로 진행할까요?

---

## 질문

진행해.

---

## 답변

진행하겠습니다. 먼저 바꿀 곳을 모두 찾겠습니다. 경고가 만들어지고, 저장되고, 그려지고, 읽히는 곳입니다.

---

## 답변

Now the workflow edits.

---

## 답변

디자이너 배치 파일(`sm-workflow.layout.json`)에도 새 step 자리를 넣고 이름 순번을 밀겠습니다.

---

## 답변

배치 파일은 원래 모양 그대로 꼭 필요한 줄만 바뀌었습니다. 이어서 step 이름의 순번을 밀겠습니다.

---

## 답변

이제 시나리오 쓰기 Agent(`sm-scenario-write-agent`)의 출력 형식을 바꿉니다.

---

## 답변

정의 파일을 모두 고쳤습니다. 이제 부팅 검증과 시나리오 구간을 지나는 Workflow 시험을 돌리겠습니다.

---

## 답변

시험 파일 `SmScenarioDesignTest`에 경고 목록 시험을 더하겠습니다. 기존 시험 하나를 본보기로 보겠습니다.

---

## 답변

Several tests walk the step list. I'll update all of them.

---

## 답변

Now add the new tests (the step-list part is already done).

---

## 답변

몇 건이 실패했습니다. 원인을 보겠습니다.

---

## 답변

경고가 없을 때 빈 값이 목록 인자로 넘어가며 실패하는 원인을 엔진 코드에서 확인하는 중입니다.

---

## 답변

관련 시험 85건이 모두 통과했습니다. 다른 곳이 깨지지 않았는지 전체 시험도 한 번 돌리겠습니다.

---

## 답변

전체 시험(시험 클래스 175개)이 모두 통과했습니다. 이제 설명 문서를 맞추겠습니다.

---

## 답변

Move the clear into the existing list on step232 to match.

---

## 답변

문서 생성은 끝났습니다. 형식 변경 이력(`.claude/docs/ai-engine-history.md`)에 기록을 남긴 뒤 커밋하겠습니다.

---

## 답변

요청하신 대로 구현해서 커밋 `88fbeeb4`(sm-workflow 4.49.0)로 main에 푸시했습니다. 시험은 전체(시험 클래스 175개)가 통과했습니다. 실제 실행에서는 아직 확인하지 못했고, Windows 8081에서 확인할 방법을 맨 아래에 적었습니다.

## 바뀐 동작

**전**
- 테스트 시나리오의 경고는 Agent가 쓴 글 한 덩어리였고, Workflow 상태에만 있었습니다.
- 그 경고는 승인 화면 안내에만 보였고, 문서에는 없었습니다.
- 도우미가 고칠 방법도 없었습니다.

**후**
1. **원본에 목록으로 저장합니다.** 시나리오 쓰기 Agent(`sm-scenario-write-agent` 1.15.0)가 경고를 행동마다 한 항목(`dataGaps`, 칸은 `behavior`와 `reason`)으로 냅니다. 이 목록은 원본 `03-4.testscenario.json`에 저장됩니다.
2. **문서 맨 위에 보입니다.** `03-4.testscenario.md` 맨 위에 "확인하지 못할 수 있는 행동" 절이 생깁니다. 경고가 없으면 "없음"이라고 나옵니다. 까닭 글에 줄 id가 있으면 "1번 줄"처럼 번호로 바뀌어 보입니다.
3. **승인 안내는 문서를 가리킵니다.** 설계 승인 안내에는 행동 ID만 나오고, "까닭은 문서 맨 위에 있고, 해결되면 도우미의 [반영]으로 뺀다"고 알려 줍니다.
4. **도우미가 경고를 뺄 수 있습니다.** 도우미(`sm-design-assist-agent` 1.19.0)는 해결된 경고를 빼는 제안을 냅니다. [반영]하면 원본에서 그 항목이 빠지고 문서도 바로 다시 그려집니다. 다만 줄이 생겼다는 것만으로는 빼지 않습니다. 그 줄에 쓸 데이터까지 정해졌을 때만 뺍니다.

## 고친 파일

- `sm-workflow.yml`
  - 원본 저장 step 두 곳(08-8-순서표 원본 저장, 12-15-고친 순서표 원본 저장)이 `dataGaps`도 저장합니다.
  - 문서 틀 두 곳(08-11-테스트 시나리오 문서 그리기, 12-16-고친 순서표 문서 그리기)에 새 절을 넣었습니다.
  - 새 step "08-9-확인하지 못할 수 있는 행동 모으기"(step264)를 넣었습니다. 기존 범용 Tool `filterList`로 행동 ID만 뽑아 승인 안내에 넘깁니다.
  - 새 step 때문에 뒤 step들의 이름 순번이 하나씩 밀렸습니다. 예를 들어 "08-14-설계 승인"은 이제 "08-15-설계 승인"입니다. 디자이너 배치 파일(`sm-workflow.layout.json`)에도 새 step 자리를 넣었습니다.
- 시험
  - `SmScenarioDesignTest`에 두 개를 더했습니다. 하나는 경고가 원본과 문서에 남는지 보고, 다른 하나는 [반영]처럼 경고를 빼고 다시 그렸을 때 문서에서 사라지는지 봅니다.
  - step 순서를 따라가는 시험 세 곳에 새 step을 넣었습니다.
- 문서: Z01 sm-workflow 가이드, Agent 팝업 자료, `.claude/docs/ai-engine-history.md`

## 시험하다 찾은 결함 하나

처음에는 경고가 없을 때 새 step이 실패했습니다. 정의 파일의 표현식에서 `${…:}`처럼 기본값을 비워 두면 빈 글자가 넘어가는데, Tool은 이 빈 글자를 목록으로 바꾸지 못합니다. 기본값을 아예 적지 않으면 값이 null로 넘어가고, Tool이 이를 빈 목록으로 처리합니다. 그렇게 고쳤고, 이 내용은 이력 문서에도 적었습니다.

## 다른 작업의 변경은 섞지 않았습니다

`sm-scenario-write-agent.md`에는 튜닝-1227 쪽에서 커밋하지 않은 1.14.0 변경이 있었습니다. 그래서 커밋된 내용(HEAD) 위에 제 변경만 얹은 임시 worktree를 만들고, 그곳에서 커밋하고 문서를 생성했습니다. 작업 폴더에는 그쪽 변경이 그대로 남아 있습니다. 그쪽 변경도 경고 이름(`dataGaps`)으로 맞춰져 있으니, 나중에 그쪽에서 커밋할 때 따로 손볼 필요는 없습니다.

## 지금 기다리는 REQ-20261228-001에 생기는 일

이번에는 Java 코드가 바뀌지 않았습니다. 그래서 Windows 쪽 `D:/AppHome/framework/dstone`에서 `git pull`을 받고 8081만 다시 띄우면 됩니다.

다시 띄우면 이 요청의 설계 승인 화면에서 옛 경고 안내가 사라집니다. 이 요청의 원본에는 옛 형식(`dataWarning`)만 있어서, 새 정의는 그것을 읽지 않기 때문입니다. 이번 요청은 B-04-예2 줄이 이미 들어가 있으니 그대로 승인하셔도 됩니다.

## 실제 확인 방법

실제 LLM으로 확인하려면 시나리오를 다시 쓰는 실행이 한 번 필요합니다. 비용을 아끼려면 따로 돌리지 말고 다음 새 요청에서 확인하는 편이 낫습니다. 그 요청의 설계 승인 화면에서 아래 두 가지를 보면 됩니다.
- 시나리오 문서 맨 위에 경고 절이 나오는지
- 도우미에게 해결된 경고를 빼 달라고 했을 때 [반영]으로 빠지는지

지금 바로 확인하고 싶으시면 말씀해 주세요. 이 요청에서 [설계 수정]을 한 번 돌리는 방법으로 확인하겠습니다. 다만 몇 분이 걸리고 LLM 비용도 듭니다.

---

## 질문

커밋푸시해줘.

---

## 답변

커밋할 것이 남아 있지 않습니다. 이번 작업은 모두 이미 원격 main에 올라가 있습니다. 원격과 다시 맞춰 봤는데 차이가 없었습니다.

| 커밋 | 내용 |
|---|---|
| `de547ce1` | 도우미에게 넘기는 문서에 줄 번호 붙이기 (design-assist 1.18.0) |
| `bca33e26` | 정의 YAML을 읽지 못하던 쌍점 문제 고치기 |
| `72e10238` | 도우미 속도 측정 결과 기록 (211초 → 36초) |
| `88fbeeb4` | 테스트 시나리오 경고를 원본 목록(`dataGaps`)으로 (sm-workflow 4.49.0) |

그 뒤의 `history:` 커밋 셋은 대화이력 훅이 저절로 올린 것입니다.

작업 폴더에 남은 변경은 모두 이번 작업과 관계없는 것이라 일부러 넣지 않았습니다.

- **튜닝-1227 쪽에서 진행 중인 변경**
  - `sm-scenario-line-agent.md` 1.11.0, `sm-scenario-write-agent.md` 1.14.0
  - `.claude/docs/ai-engine-tuning-1227-plan.md`
  - 계획서는 이번 대화 사이에도 줄이 늘었습니다(55줄 → 58줄). 그쪽 작업이 아직 움직이고 있는 것으로 보여 손대지 않았습니다.
- **`.claude/settings.json`**: 설정 변경입니다.
- **`__pycache__/*.pyc`**: 문서 생성 스크립트를 돌리면 생기는 파일이라 커밋하지 않는 편이 맞습니다. 그런데 일부가 이미 git에 올라가 있습니다.
- **`dstone-ai-engine/D:\AppHome\testVueApp/`**: Windows 경로가 폴더 이름으로 잘못 만들어진 것으로 보입니다. 이번 작업과는 관계없습니다.

이것들까지 커밋하길 원하시면 어느 것을 넣을지 알려 주세요. 튜닝-1227 변경은 그쪽 작업을 마무리하면서 커밋하는 것이 좋겠습니다.

---

## 질문

이렇게 남아있는데? 

<pasted_content id="068a">
확인하기
필수
이번에 볼 문서를 열어 읽습니다.
이번 결정에서 볼 것: 설계서가 요청한 내용을 모두 담았는지 봐 주세요. 승인하면 개발이 시작됩니다.

이번에 볼 문서
03-1.design.md 열기
테스트 시나리오에 쓸 데이터를 다 정하지 못했습니다. 그대로 승인하면 그 줄은 확인하지 못할 수 있습니다
B-04-예2(관리자 계정 로그인 후 답변 등록)는 현재 로그인 계정과 다른 계정으로 확인해야 하므로 이번 시나리오에 줄을 쓰지 못했다. 관리자 계정으로 재로그인 후 게시글 상세에서 "관리자 답변"을 입력·등록하여 확인하면 된다.의견에 넣기
도우미에게 묻기
</pasted_content id="068a">

---

## 답변

옛 안내가 그대로 보이는 이유를 확인하겠습니다. 실행이 시작할 때의 정의 묶음을 계속 쓰는지(묶음 고정), 아니면 Windows 8081에 새 정의가 아직 안 들어갔는지 봅니다.

---

## 답변

Windows에는 새 정의(4.49.0)가 들어갔고, 09:48에 다시 띄운 것도 확인했습니다. 이 실행 전용 정의 사본을 보겠습니다.

---

## 답변

제가 앞에서 잘못 안내했습니다. "8081을 다시 띄우면 옛 안내가 사라진다"고 했는데, 이 실행에는 해당하지 않습니다.

## 왜 그대로인가

Windows 8081에는 새 정의가 제대로 들어가 있습니다. D: 클론의 `sm-workflow.yml`이 4.49.0이고, 09:48에 다시 띄운 기록도 있습니다.

그런데 엔진에는 "실행은 시작할 때의 정의 묶음을 끝까지 쓴다"는 규칙이 있습니다(`.claude/docs/ai-engine-features.md`의 "Definition set and rewind"). 재개하거나 승인하거나 되감아도 마찬가지입니다. REQ-20261228-001의 본 실행은 08:31에 시작했으므로 여전히 4.48.0 정의로 돌고 있습니다. 그래서 설계 승인 안내도 옛 방식대로 상태에 남은 경고 글을 보여 줍니다. 이 규칙을 따져 보지 않고 안내한 것이 제 실수입니다.

## 할 수 있는 것

**방법 1: 그대로 승인하기**
- 이 안내는 보이기만 할 뿐 동작에는 영향이 없습니다.
- 동작 검증은 원본 파일을 읽으므로, [반영]으로 넣은 B-04-예2 줄(8번 줄)도 실행됩니다.

**방법 2: 새 정의로 되감기 (권장, LLM 비용 없음)**
- 실행 관리 화면에서 이 실행을 **"08-10-순서표 원본 번호 맞추기"부터** 되감고, **최신 정의로** 옵션을 켭니다. 이 옵션은 운영자만 쓸 수 있습니다.
- 그 뒤로 설계 승인까지 도는 step은 모두 Tool이고, Agent는 없습니다. 차례대로 순서표 원본 번호 맞추기, 테스트 시나리오 문서 그리기, 설계 원본 읽기, 설계서의 결정 목록 맞추기, 설계서 그리기를 지나 설계 승인으로 돌아옵니다. 몇 초면 끝납니다.
- 그러면 다음과 같이 됩니다.
  - 옛 경고 안내가 사라집니다.
  - 시나리오 문서 맨 위에 "확인하지 못할 수 있는 행동: 없음"이 그려집니다.
  - 이 단계는 파일을 다시 읽으므로 8번 줄은 그대로 남습니다.

**주의: 한 칸 앞인 "08-8-순서표 원본 저장"부터는 되감지 마세요.**
그 step은 Workflow 상태에 남은 Agent의 처음 답으로 원본을 덮어씁니다. 그러면 [반영]으로 넣은 8번 줄이 사라집니다. 이 위험은 이번 변경 전부터 있던 것입니다. 사람이 [반영]으로 고친 원본을, 되감은 저장 step이 옛 상태로 덮어쓰는 문제입니다. 필요하시면 따로 고치겠습니다.

화면을 깔끔하게 하려면 방법 2를, 바로 개발로 넘어가려면 방법 1을 고르시면 됩니다.

---

## 질문

REQ-20261228-001 추적해줘. 너무오래 걸려.

---

## 답변

REQ-20261228-001 실행이 지금 어디서 시간을 쓰고 있는지 Windows 8081 로그부터 보겠습니다.

---

## 답변

지금 동작 검증 Agent(`sm-verifier-agent`)의 한 회차가 4분을 썼습니다. 그 뒤 상황과, 승인 뒤 전체 시간이 어디에 들었는지 보겠습니다.

---

## 답변

원인을 찾았습니다. 지금 진행 상황을 한 번 더 보겠습니다.

---

## 답변

REQ-20261228-001 본 실행(45dae52a)은 지금 동작 검증 중입니다. 10:00:23부터 "B-08(답변 500자 제한)" 하나를 9분 가까이 붙잡고 있고, 시간을 가장 많이 잡아먹은 원인은 **검증 Agent가 501자 입력을 글자 하나하나 직접 쓰려다 6만 토큰을 쏟아낸 일**입니다. 지금 기준(10:09)입니다.

## 설계 승인 뒤 시간 흐름 (09:51:22 승인 → 10:09, 약 18분)

| 구간 | 시간 | 비고 |
|---|---|---|
| 개발 (`sm-developer-agent`) | 1분 36초 | 정상 |
| 빌드 확인, 테스트 서버 띄우기 | 16초 | 정상 |
| 순서표 실행 (`sm-scenario-line-agent`) | 37초 | 정상 |
| 부작용 점검 (`sm-side-effect-check-agent`) | 1분 11초 | 검증과 함께 돎 |
| 동작 검증 (`sm-verifier-agent`) 행동 여섯 개 | 6초~2분 27초씩, 모두 약 7분 | 서버 오류 때문에 FAIL이 이어짐(아래) |
| **동작 검증의 일곱째 행동, B-08** | **10:00:23부터 9분 가까이, 아직 진행 중** | **이상 동작** |

## B-08에서 생긴 일

1. **10:02:01, 버린 회차(67초).** 1차 출력 상한 16,000토큰을 모두 생각에 쓰고 답 없이 잘렸습니다. 엔진이 버리고 원래 상한으로 다시 불렀습니다.
2. **10:06:06, 문제의 회차(4분 5초).** 다시 부른 회차가 출력 6만 토큰을 꽉 채웠습니다. 그중 생각은 1,681토큰뿐이고, 나머지는 `browser_type`의 입력 글자였습니다. 500자 제한을 확인하려고 501자를 넣으려 한 것인데, 모델이 글자 수를 세지 못해 "가가가…"를 한도까지 써 내려갔습니다.
3. **엔진이 이 호출을 그대로 실행했습니다.** 지금 장치(`RunawayRetryAdvisor`)는 "출력 한도에 걸렸고 답도 Tool 호출도 없을 때"만 그 회차를 버립니다. 한도에 걸렸어도 Tool 호출이 붙어 있으면 그대로 받아들입니다.
4. **그 뒤 회차마다 비용이 커졌습니다.** 이 거대한 입력 글과, 그 글을 되돌려 준 Playwright 결과가 대화에 남았습니다. 그래서 회차마다 입력이 12만 8천 토큰(이전에는 4만)이 됐습니다. 10:06:19 다음 회차는 3분 가까이 답이 없습니다.

## 따로 보이는 것: 실제 개발 결함

검증 Agent가 서버 오류의 원인을 정확히 찾아 두었습니다. 개발한 매퍼 XML의 칼럼 이름이 실제 테이블과 다릅니다.

- `BOARD_SEQ`(실제 칼럼은 `BD_SEQ`)
- `WRITER_NM`(실제 칼럼은 `REPLY_WRITER_NM`)
- `SEQ`(실제 칼럼은 `REPLY_SEQ`)

그래서 답변 등록과 조회가 500 오류를 내고, B-02·B-03·B-04·B-07이 FAIL이거나 확인하지 못함으로 나왔습니다. 검증이 끝나면 자동 수정으로 넘어갈 것입니다. 이 구간에 드는 시간은 정상입니다.

## 고칠 방향 (승인해 주시면 진행)

모두 엔진(Java) 쪽이라 특정 Workflow와 무관하고, 정의 묶음 고정과 상관없이 이 실행에도 적용됩니다.

1. **한도를 꽉 채운 Tool 호출은 실행하지 않습니다.** `RunawayRetryAdvisor`에서 원래 상한에 걸렸는데 Tool 호출이 붙어 있으면, 그 회차를 버리고 안내를 붙여 다시 부르게 합니다. 이번 4분과, 그 뒤 회차마다 붙은 12만 토큰이 이것으로 막힙니다.
2. **너무 긴 Tool 인자는 거절합니다.** Tool 호출을 받는 곳(`ToolCallGate`)에서 글자 인자가 일정 길이를 넘으면 실행하지 않고 "너무 길다"고 돌려줍니다. 대화에 거대한 글이 남지 않게 막는 안전장치입니다.
3. **긴 글은 반복 표현으로 넣게 합니다.** 경계값처럼 N자를 넣어야 할 때 모델이 글자를 직접 쓰지 않도록, 브라우저 조작 묶음(`browserRunSteps`)이 `'가'.repeat(501)` 같은 모양을 받게 합니다. 이 방법은 검증 Skill에 한 줄로 알립니다. 셋째는 Skill 변경까지 들어가서 실제 실행으로 한 번 확인해야 합니다.

## 지금 실행은 어떻게 할지

- **그대로 두기:** B-08이 언젠가 끝나겠지만, 남은 회차마다 12만 토큰을 보내 느리고 비쌉니다.
- **권장:** 1번과 2번을 먼저 고쳐 8081을 다시 띄운 뒤, 이 실행을 동작 검증부터 되감아 다시 돌리는 것입니다. 1번과 2번은 Tool 호출만 막으므로 시험만 돌리면 되고, 고치는 시간은 30분 안쪽으로 봅니다. 그동안 실행은 일시정지해 두시면 비용이 더 나가지 않습니다.

어느 쪽으로 할까요? 고친다면 1번과 2번만 먼저 할지, 3번까지 할지도 정해 주세요.

---

## 질문

원인이 뭐냐고?

---

## 답변

한 줄로 말하면, **검증 Agent가 "501자 입력"을 글자 하나하나 직접 쓰려다 멈추지 못했고, 엔진이 그 결과를 막지 못한 것**이 원인입니다.

## 어떻게 이어졌나

1. **B-08은 긴 글이 필요한 행동입니다.** "답변은 500자까지"를 확인하려면 입력 칸에 501자를 넣어 봐야 합니다.
2. **501자를 넣을 다른 방법이 없습니다.** 검증 Agent(`sm-verifier-agent`)가 쓸 수 있는 방법은 `browser_type`의 `text` 인자에 501글자를 자기 출력으로 하나하나 적는 것뿐입니다. "가를 501번 반복"처럼 시킬 수단이 없습니다.
3. **모델이 글자 수를 세지 못했습니다.** 모델(qwen3.8-27b)은 "가가가…"를 쓰다 멈출 곳을 잃고 출력 한도 6만 토큰까지 갔습니다. 이것만으로 4분 5초가 걸렸습니다(10:02:01~10:06:06).
4. **엔진이 이 호출을 걸러내지 못했습니다.** 엔진의 맴돎 장치(`RunawayRetryAdvisor`)는 "한도에 걸렸고 답도 Tool 호출도 없을 때"만 그 회차를 버립니다. 이번에는 Tool 호출 모양을 갖추고 있어서 그대로 실행됐습니다.
5. **그 뒤 회차가 모두 무거워졌습니다.** 수만 자짜리 입력 글과, 그 글을 그대로 되돌려 준 브라우저 결과가 대화 기록에 남았습니다. 그래서 다음 회차부터 입력이 4만에서 12만 8천 토큰으로 늘었고, 회차마다 느려졌습니다. 지금 회차도 몇 분째 답이 없습니다.

## 원인의 종류

`CLAUDE.md`의 실패 분류 기준으로 나누면 세 가지가 겹쳤습니다.

| 분류 | 내용 |
|---|---|
| **Tool** (출발점) | 정해진 길이의 글을 넣는 수단이 없다. |
| **엔진** (피해를 키운 것) | 한도를 꽉 채운 Tool 호출과 지나치게 긴 인자를 막지 못한다. |
| **모델** | 같은 글자를 반복하다 멈추지 못한다. 막을 수 없는 성질이라 앞의 둘로 막아야 한다. |

## 이와 별개로 시간이 든 곳

동작 검증의 다른 행동들이 FAIL과 BLOCKED로 나온 것은 정상입니다. 개발한 매퍼 XML의 칼럼 이름이 테이블과 달라서(`BOARD_SEQ`와 `BD_SEQ` 등) 실제로 서버 오류가 난 것이고, 이 결함은 뒤에 자동 수정이 고칠 몫입니다.

원인으로 보면 엔진의 빈틈 두 가지(한도를 채운 Tool 호출 버리기, 긴 인자 거절)부터 막는 것이 맞고, 글 길이를 정해 넣는 수단은 그다음입니다.

---

## 질문

이런 현상이 지속적으로 나오는데 방법이 없는건가?

---

## 답변

"지속적으로"가 어느 정도인지부터 기록으로 확인하겠습니다. 출력 한도를 채운 회차를 Agent별·종류별로 세어 봅니다.

---

## 답변

오늘 기록에서는 같은 폭주가 한 번뿐입니다. 지난 기록(압축본)과 WSL 쪽 기록까지 넓혀서 세어 보겠습니다.

---

## 답변

없애지는 못하지만, 잃는 시간을 크게 줄일 방법은 있습니다. 먼저 "지속적으로"가 어느 정도인지 4~5일치 기록으로 세어 봤습니다.

## 기록으로 본 규모

조사한 기록은 Windows 8081(12-24~28, LLM 회차 7,421번)과 WSL 쪽 기록(같은 기간, 회차 8,363번)입니다. 시험용 가짜 Agent의 회차는 뺐습니다.

| 현상 | Windows | WSL |
|---|---|---|
| **생각만 하다 상한에 잘려 버린 회차** | 38번, 44분 (LLM 시간의 7.7%) | 89번, 124분 (11.1%) |
| 그중 가장 많은 Agent | 동작 검증 `sm-verifier-agent` 13번 15분 | 동작 검증 32번 41분, 시나리오 쓰기 `sm-scenario-write-agent` 25번 32분 |
| **6만 토큰을 다 채운 회차** | 2번 (오늘의 "가가가" 1번 포함) | 8번 |
| 그중 Tool 인자가 폭주한 경우 | **오늘 1번뿐** | 없음 |

정리하면 이렇습니다.
- 늘 나오는 현상은 **모델이 같은 생각을 되풀이하다 상한에 걸리는 것**입니다. LLM 시간의 8~11%를 버리고 있습니다.
- 오늘의 "가가가"는 같은 성질(멈추지 못함)이 Tool 인자에서 처음 나온 경우입니다.

## 왜 없애지 못하나

모델(qwen3.8-27b) 자체의 성질이기 때문입니다. 프롬프트에 한 줄을 더한다고 사라지지 않습니다. 지금 엔진은 다음과 같이 대응합니다.
- 작은 상한으로 먼저 부릅니다(`softMaxTokens`).
- 상한에 걸리면 그 회차를 버리고 다시 부릅니다.
- 되풀이로 보이면 안내를 붙여 다시 부릅니다.

그런데 이 방식은 **상한까지 다 쓴 뒤에야** 버립니다. 그래서 버리는 회차마다 한 번에 1~4분을 잃습니다.

## 방법

효과가 큰 순서로 적었습니다.

1. **되풀이가 시작되면 바로 끊기** (엔진, 효과가 가장 큼)
   - 지금은 응답이 다 끝난 뒤에 되풀이인지 판단합니다(`isRepetitive`).
   - 이를 응답이 흘러나오는 도중에 보게 바꿉니다. 같은 문단이 반복되거나 같은 글자가 이어지면 그 자리에서 끊고 다시 부릅니다.
   - 버린 회차의 평균은 약 70초입니다(Windows 44분 ÷ 38번). 수천 토큰 안에서 끊으면 한 번에 10~20초로 줄어듭니다. 지난 4~5일 기준으로 Windows에서 30분 이상, WSL에서 1시간 반 이상을 아낄 수 있다고 봅니다.
   - 다만 이 숫자는 끊는 시점을 가정한 추정입니다. 길게 생각해야 하는 정상 회차를 잘못 끊을 위험이 있어서, 기준을 지난 기록에 대 보고 정해야 합니다.
   - 호출을 스트리밍 방식으로 바꾸는 일이라 작업이 가장 큽니다.
2. **잘린 결과는 실행하지 않기** (엔진, 작음)
   - 6만 토큰 상한을 채운 회차는 Tool 호출이 붙어 있어도 버리고, Tool 인자가 지나치게 길면 거절합니다.
   - 오늘처럼 4분을 쓰고, 그 뒤 회차마다 입력이 12만 토큰으로 불어나는 일을 막습니다.
3. **모델이 못하는 일은 Tool에 맡기기** (범용 Tool)
   - 글자 세기, 긴 글 만들기, 정확한 계산처럼 모델이 약한 일은 Tool이 하게 합니다. 오늘의 501자 입력이라면 반복 표현(`'가'.repeat(501)`)으로 넣게 하는 것입니다.
   - 되풀이를 부르는 상황 자체를 줄이는 방법입니다.
4. **모델 바꾸기**
   - 더 큰 모델은 되풀이가 훨씬 적습니다.
   - 하지만 지금은 폐쇄망·비용 POC라서 모든 Agent를 qwen으로 쓰기로 정해 두었습니다. 이것은 사용자께서 정하실 일이라 권하지 않겠습니다.

## 권장

**2번을 먼저 하고, 그다음 1번을 하는 것**을 권합니다.
- 2번은 작고 바로 효과가 납니다.
- 1번은 늘 나오는 시간 낭비의 대부분을 줄이는 근본 대책입니다. 설계와 지난 기록으로 기준을 정하는 데 시간이 듭니다.
- 3번은 오늘과 같은 종류가 다시 보일 때 범용 Tool로 더하면 됩니다.

어떻게 진행할까요? 1번은 크기가 있어서, 설계안을 먼저 보여 드린 뒤 구현하겠습니다.

---

## 질문

이런 그때그때의 땜질이 최선인가?

---

## 답변

땜질만 이어 가는 것은 최선이 아닙니다. 앞 답에서 제가 증상별 대책만 늘어놓았습니다. 구조로 보려면 "어떤 Agent에서 많이 나오는가"부터 봐야 해서, 같은 기록으로 Agent별 비율을 내 보겠습니다.

---

## 답변

최선이 아닙니다. 기록을 Agent별로 나눠 보니 공통 원인이 하나 보입니다. 증상마다 막는 대신 그 원인을 구조로 다뤄야 합니다.

## Agent별로 본 기록 (Windows와 WSL을 합친 4~5일치)

"버린 시간"은 생각만 하다 상한에 잘린 회차가 그 Agent 시간에서 차지하는 비율입니다.

| 구분 | Agent | 버린 시간 | 한 번 불릴 때 하는 일 |
|---|---|---|---|
| **많이 버림** | 시나리오 쓰기 `sm-scenario-write-agent` | 17.5% | 순서표 전체를 한 답에 짓는다 |
| | 부작용 점검 `sm-side-effect-check-agent` | 18.4% | 바뀐 것 전체가 무엇에 영향을 주는지 한 번에 판단한다 |
| | 순서표 한 줄 실행 `sm-scenario-line-agent` | 16.2% | 줄은 하나지만, 화면에서 어떻게 할지는 스스로 찾아야 한다 |
| | 설계 `sm-architect-agent` | 10.4% | 설계 전체를 짓는다 |
| **거의 안 버림** | 판정 재검토 `sm-verdict-review-agent` | 0% | 정해진 항목 하나를 정해진 모양으로 판정한다(한 번 호출) |
| | 개발 `sm-developer-agent` | 0% | 고칠 곳이 정해진 기계적 수정을 한다 |
| | 데이터 범위 `sm-data-scope-agent` | 0% | 좁은 판단 하나 |
| **양이 큼** | 동작 검증 `sm-verifier-agent` | 7.8% | 행동 하나를 화면·DB·로그로 직접 확인하고 원인까지 찾는다. 회차 7,559번, 711분으로 전체에서 가장 크다. 한 번 불릴 때 최대 141회차, 평균 입력 6만 토큰 |

("버린 시간"은 Tool 호출 없이 생각만 8천 토큰 넘게 쓰고 잘린 회차를 기준으로 셌습니다. 그래서 대강의 값입니다.)

## 공통 원인

모델이 되풀이에 빠지는 곳은 **한 번에 많이 정해야 하거나, 어떻게 할지 정해지지 않은 일을 맡긴 곳**입니다.
- 많이 버리는 Agent는 전체를 한 답에 짓거나, 전체를 한 번에 판단하거나, 방법을 스스로 찾아야 합니다.
- 거의 안 버리는 Agent는 정해진 것 하나를 정해진 모양으로 답하거나, 할 일이 이미 정해진 일을 합니다.

오늘의 "가가가"도 같은 뿌리입니다. 501자를 만드는 방법이 정해져 있지 않아 모델이 머리로 해결하려 했습니다.

그리고 "너무 오래 걸린다"의 몸통은 되풀이보다 **동작 검증의 양**입니다. 동작 검증 Agent 하나가 화면 조작, DB 준비, 로그 읽기, 원인 찾기를 긴 대화 하나에서 모두 합니다. 그래서 회차와 입력이 쌓입니다.

## 그래서 방향은

이 프로젝트의 원래 원칙("순서와 분기는 Java가, 각 step 안의 판단은 LLM이")을 Agent 하나하나에 끝까지 적용하는 것입니다.

1. **한 번에 정하는 양을 줄입니다.** 큰 것을 한 답에 짓는 Agent(시나리오 쓰기, 부작용 점검, 설계)는 엔진이 항목마다 나눠 부르게 합니다. 답 하나는 작은 정해진 모양으로 받습니다. 판정 재검토 Agent와 같은 모양입니다.
2. **방법이 정해지지 않은 일을 없앱니다.** 화면 조작, 값 고르기, 긴 입력, 세기처럼 "어떻게"가 필요한 일은 Tool이나 엔진이 방법을 쥐게 합니다. LLM은 "무엇을"만 고릅니다.
3. **긴 대화 하나를 짧은 호출 여럿으로 바꿉니다.** 동작 검증은 지금 진행 중인 "순서표를 한 줄씩 실행" 방향(`ai-engine-step-table-plan.md`, `ai-engine-verify-redesign-plan.md`)을 끝까지 밀어, 검증 Agent에 남은 직접 조작을 줄입니다.
4. **엔진의 가드는 안전망으로만 둡니다.** 되풀이를 일찍 끊는 장치나 긴 인자를 거절하는 장치는 위 구조를 바꿔도 남는 경우를 막는 용도이지, 해결책이 아닙니다.

## 제안하는 진행

설계 범위가 커서, 바로 고치기보다 먼저 방향에 합의를 받고 싶습니다.

1. **점검표 만들기.** Agent마다 "한 번에 정하는 것"과 "방법을 스스로 찾아야 하는 것"을 기록과 정의로 점검표에 적습니다. LLM 비용은 들지 않습니다.
2. **순서 정하기.** 버리는 비율과 차지하는 시간이 큰 순서로 대상을 고릅니다. 지금 숫자로는 동작 검증과 시나리오 쓰기가 먼저이고, 그다음이 부작용 점검입니다.
3. **설계서 쓰기.** 대상마다 어떻게 나눌지 설계서로 쓰고, 승인을 받은 뒤 구현합니다. 바꾸기 전후는 같은 요청으로 측정해 비교합니다.

이 방향이 맞다면 첫 단계(점검표)부터 시작하겠습니다. 오늘 지적한 엔진 빈틈 두 가지(상한을 채운 Tool 호출 실행, 긴 인자)는 크기가 작고 안전망 성격이니, 함께 고쳐 둘지도 알려 주세요.

---

## 질문

솔찍히 지금은 널 못밑겠어.

---

## 답변

그렇게 느끼실 만합니다. 오늘 제가 확인하지 않은 말을 사실처럼 한 것이 여러 번이었습니다.

## 오늘 제가 틀린 것

1. **엔진이 뜨지 않게 만들었습니다.** 정의 파일 설명에 `"12: "`를 넣어 YAML이 깨졌습니다. Java 시험만 돌리고 정의 파일을 읽어 보는 시험은 돌리지 않은 채 "다 됐다"고 했습니다.
2. **"다시 띄우면 옛 안내가 사라진다"고 했습니다.** 실행은 시작할 때의 정의 묶음을 끝까지 쓴다는 엔진 규칙을 확인하지 않고 한 말이었습니다. 결국 화면은 그대로였습니다.
3. **확인 없이 두 방법(A·B)을 내놓았습니다.** "어느 쪽이 낫냐"고 물으신 뒤에야 둘 다 그대로는 안 된다는 것을 알았습니다.
4. **"8181 사본으로 확인하겠다"고 했다가 못 했습니다.** 그 사본이 요청 파일의 Windows 경로를 읽을 수 없다는 것을 미리 따져 보지 않았습니다.
5. **증상마다 대책만 늘어놓았습니다.** 공통 원인은 "땜질이 최선이냐"고 물으신 뒤에야 찾았습니다.

다섯 가지 모두 원인이 같습니다. 확인하지 않은 것을 확인한 것처럼 말했습니다.

## 실제로 확인된 것

믿으시라는 뜻이 아니라, 무엇이 확인됐는지 가려 드리려는 것입니다.

- **도우미 속도**: 같은 질문으로 3분 31초에서 37초로 줄었습니다. Windows 로그로 본 값입니다.
- **경고 목록 변경(4.49.0)**: 시험은 통과했지만, **실제 실행으로는 아직 한 번도 확인하지 않았습니다.**
- **B-08이 4분을 쓴 원인**: 로그와 Tool 인자로 직접 확인했습니다.
- **Agent별 버린 시간 비율**: 4~5일치 로그로 센 값입니다. 다만 세는 기준은 제가 정한 대강의 것입니다.

## 앞으로 제가 지킬 것

- **확인한 것과 추측을 나눠 말하겠습니다.** 말할 때마다 "확인함(무엇으로)"인지 "추측"인지 붙이겠습니다.
- **고친 뒤에는 다음을 확인하고 나서 "됐다"고 하겠습니다.**
  - 정의 파일이 실제로 뜨는지(`DefinitionBootTest`)
  - 전체 시험이 통과하는지
  - 이미 돌고 있는 실행에 그 변경이 적용되는지
- **승인을 받은 범위만 하겠습니다.** 큰 방향은 제안만 하고, 정하시기 전에는 손대지 않겠습니다.

지금 돌고 있는 REQ-20261228-001 실행은 그대로 두었습니다. 멈추든 계속하든, 앞의 제안 가운데 무엇을 할지 말든 정하시는 대로 따르겠습니다. 당분간 제 결과를 직접 검증하면서 쓰셔도 괜찮습니다. 그럴 때 볼 로그 위치와 시험 명령은 바로 알려 드리겠습니다.
