---
name: build-check
description: 고친 코드의 컴파일(Java, JSP, 화면 빌드)과 형식을 확인하고 오류를 고치는 차례. 코드를 쓰거나 고친 Agent가 끝내기 전에 본다.
---
Tool에 넘길 값(sourceRoot, overlayDir, outputDir, deleteList, ruleSkills)은 본문에 적힌 것을 쓰고, 적히지 않은 인자는 비운다.

1. compileJava를 부른다. 실패하면 오류 줄을 보고 고친 파일을 바로잡아 다시 부른다. 최대 3번. 그래도 실패하면 남은 오류를 답에 적는다.
   클래스 파일이나 컴파일러가 없다는 것처럼 코드와 상관없는 실패면 다시 부르지 않는다.
2. JSP(.jsp)를 바꿨으면 compileJsp도 부른다. classesDirs는 [outputDir/classes]다. 최대 3번.
   스크립틀릿의 변수는 요청 속성이 아니라 Java 변수라서, request.getAttribute로 꺼내 선언해야 한다.
   Jasper나 jar를 찾지 못했다는 실패는 코드와 상관없으니 다시 부르지 않는다.
3. 화면 소스(.tsx, .ts, .vue, package.json 등)를 바꿨으면 buildFrontend도 부른다. 실패하면 오류의 파일:줄을 고친다. 최대 3번.
   "확인하지 못했습니다"는 코드를 고쳐 푸는 것이 아니니 그 내용을 답에 적고 넘어간다.
   새 라이브러리는 꼭 필요할 때만 package.json의 dependencies에 저장소 버전(^1.2.3)으로 넣는다. scripts와 설정 파일(*.config.*, tsconfig.json)은 바꾸지 않는다.
4. checkSources(overlayDir, sourceDir는 sourceRoot와 같은 값, ruleSkills)로 XML, JSP, JavaScript 형식과 프로젝트의 화면 관례를 확인한다.
   route가 problem이면 problems의 파일:줄을 고쳐 다시 부른다. 최대 2번. 남은 것은 답에 적는다.
   warnings는 흐름을 막지 않는다. problems를 고칠 때 관례대로 고칠 수 있는 것만 함께 고치고, warnings만 남았으면 다시 부르지 않는다.

통과는 동작을 확인했다는 뜻이 아니다. 답에 "정상 동작한다"라고 쓰지 않는다.
