
set JAVA_OPTS=-Xms512m -Xmx1024m
set JAR_FILE=../target/dstone-boot.war

rem 변수 이름을 SPRING_으로 시작하게 짓지 않는다. Spring이 환경 변수로 읽어 이 앱과 이 앱이 띄우는 프로세스의 프로필 값이 된다.
set PROFILE_OPTS=-Dspring.profiles.active=local

java %JAVA_OPTS% %PROFILE_OPTS% -jar %JAR_FILE% net.dstone.boot.DstoneBootApplication

rem set SCOUTER_OPTS=-javaagent:"D:\AppHome\framework\dstone-boot\WorkShop\03.Tools\02.Scouter\scouter\agent.java\scouter.agent.jar"
rem set SCOUTER_OPTS=%SCOUTER_OPTS% -Dscouter.config="D:\AppHome\framework\dstone-boot\WorkShop\03.Tools\02.Scouter\scouter\agent.java\conf\scouter.conf"
rem set SCOUTER_OPTS=%SCOUTER_OPTS% -Dobj_name=dstone

rem java %JAVA_OPTS% %PROFILE_OPTS% %SCOUTER_OPTS% -jar %JAR_FILE% net.dstone.boot.DstoneBootApplication
