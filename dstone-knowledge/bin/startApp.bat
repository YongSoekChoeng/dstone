
set JAVA_OPTS=-Xms512m -Xmx1024m
set JAR_FILE=../target/dstone-knowledge.jar

rem 변수 이름을 SPRING_으로 시작하게 짓지 않는다. Spring이 환경 변수로 읽어 이 앱과 이 앱이 띄우는 프로세스의 프로필 값이 된다.
set PROFILE_OPTS=-Dspring.profiles.active=local

rem 로그는 conf/log4j2.xml 에 적힌 대로 남는다: %APP_HOME%/LOGS/dstone-knowledge/execution/execution.log (APP_HOME 은 conf/env.properties)
java %JAVA_OPTS% %PROFILE_OPTS% -jar %JAR_FILE% net.dstone.knowledge.DstoneKnowledgeApplication
