package net.dstone.ai.tools.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.dstone.ai.tools.build.sandbox.SandboxGuard;
import net.dstone.ai.tools.build.testserver.RunLayer;
import net.dstone.ai.tools.build.testserver.TestDriverJar;
import net.dstone.ai.tools.build.testserver.TomcatBase;

/**
 * <pre>
 * 테스트 서버의 부품을 서버 없이 봅니다: server.xml·Context 파일, DB 주소 읽기, 실행 층(URL·경로 바꾸기, 바뀐 것만 옮기기).
 * server.xml 모양은 Windows 개발 PC의 Tomcat 9처럼, Host 안에 사람이 등록한 다른 앱 Context가 있는 경우를 본떴습니다.
 * </pre>
 */
public class TestServerToolTest {

	private static final String SERVER_XML = "<Server port=\"8005\" shutdown=\"SHUTDOWN\">\n"
		+ "  <Service name=\"Catalina\">\n"
		+ "    <Connector port=\"8080\" protocol=\"HTTP/1.1\" connectionTimeout=\"20000\" redirectPort=\"8443\" />\n"
		+ "    <!-- <Connector port=\"8443\" protocol=\"HTTP/1.1\" SSLEnabled=\"true\" /> -->\n"
		+ "    <!-- <Context path=\"/old\" docBase=\"C:/old\" /> -->\n"
		+ "    <Connector protocol=\"AJP/1.3\" port=\"8009\" redirectPort=\"8443\" />\n"
		+ "    <Engine name=\"Catalina\" defaultHost=\"localhost\">\n"
		+ "      <Host name=\"localhost\" appBase=\"webapps\" unpackWARs=\"true\" autoDeploy=\"true\">\n"
		+ "        <Context path=\"/webapp\" docBase=\"C:/somewhere/webapp\" reloadable=\"true\" />\n"
		+ "        <Context path=\"/other\" docBase=\"C:/other\"><Resource name=\"jdbc/x\" /></Context>\n"
		+ "      </Host>\n"
		+ "    </Engine>\n"
		+ "  </Service>\n"
		+ "</Server>\n";

	@Test
	void server_xml은_포트를_바꾸고_AJP와_다른_앱_Context를_뺀다() {
		String patched = TomcatBase.patchServerXml(SERVER_XML, 51234);
		assertThat(patched).contains("<Server port=\"-1\"").contains("<Connector port=\"51234\" protocol=\"HTTP/1.1\"");
		assertThat(patched).doesNotContain("port=\"8009\"").doesNotContain("docBase=\"C:/somewhere/webapp\"").doesNotContain("jdbc/x");
		assertThat(patched).contains("<!-- <Context path=\"/old\" docBase=\"C:/old\" /> -->");
		assertThat(patched).contains("<Host name=\"localhost\" appBase=\"webapps\"");
	}

	@Test
	void 콘솔_인코딩을_UTF8로_바꾸거나_덧붙인다() {
		assertThat(TomcatBase.patchConsoleEncoding("a=1\njava.util.logging.ConsoleHandler.encoding = MS949\nb=2\n"))
			.contains("java.util.logging.ConsoleHandler.encoding = UTF-8").doesNotContain("MS949").contains("b=2");
		assertThat(TomcatBase.patchConsoleEncoding("a=1")).endsWith("java.util.logging.ConsoleHandler.encoding = UTF-8\n");
	}

	@TempDir
	Path dir;

	@Test
	void Context_파일은_실행_층을_먼저_리비전을_나중에_겹친다() throws IOException {
		File run = this.dir.resolve("run").toFile();
		File rev = this.dir.resolve("rev/webapp").toFile();
		write(new File(rev, "index.jsp"), "x");
		write(new File(rev, "WEB-INF/lib/a.jar"), "x");
		write(new File(rev, "WEB-INF/classes/sqlmap/LoginDao.xml"), "x");
		TomcatBase.JndiResource jndi = new TomcatBase.JndiResource();
		jndi.name = "jdbc/main";
		jndi.url = "jdbc:mysql://db:3306/app";
		jndi.username = "app";
		jndi.password = "p&w";
		String xml = TomcatBase.contextXml(new File(run, "webapp"), new File(run, "classes"), rev, new File(rev, "WEB-INF/lib"), List.of(jndi));
		assertThat(xml).contains("webAppMount=\"/index.jsp\"").contains("webAppMount=\"/WEB-INF/lib\"").doesNotContain(new File(rev, "WEB-INF/classes").getAbsolutePath());
		assertThat(xml).contains("PreResources").contains("webAppMount=\"/WEB-INF/classes\"").contains("PostResources");
		assertThat(xml.indexOf("PreResources")).isLessThan(xml.indexOf("PostResources"));
		assertThat(xml).contains("url=\"jdbc:dstonetest:jdbc:mysql://db:3306/app\"").contains("password=\"p&amp;w\"").contains("RewriteValve");
		assertThat(TomcatBase.contextName("/")).isEqualTo("ROOT");
		assertThat(TomcatBase.contextName("/a/b")).isEqualTo("a#b");
	}

	@Test
	void 화면_파일만_바뀌면_WEB_INF_아래라도_앱을_다시_올리지_않는다() {
		List<String> none = List.of();
		assertThat(TestServerService.needsReload(List.of("list.jsp", "WEB-INF/views/list.jsp", "WEB-INF/views/part.JSPF", "WEB-INF/tags/a.tag"), none)).isFalse();
		assertThat(TestServerService.needsReload(List.of("js/app.js"), none)).isFalse();
		assertThat(TestServerService.needsReload(List.of("WEB-INF/views/list.jsp", "WEB-INF/web.xml"), none)).isTrue();
		assertThat(TestServerService.needsReload(List.of("WEB-INF/lib/a.jar"), none)).isTrue();
		assertThat(TestServerService.needsReload(none, List.of("a/Keep.class"))).isTrue();
	}

	@Test
	void JDBC_URL에서_DB_주소를_읽는다() {
		assertThat(TestServerService.endpointsOf("jdbc:mysql://localhost:3306/app?x=1")).containsExactly(new SandboxGuard.Endpoint("localhost", 3306));
		assertThat(TestServerService.endpointsOf("jdbc:log4jdbc:postgresql://db/app")).containsExactly(new SandboxGuard.Endpoint("db", 5432));
		assertThat(TestServerService.endpointsOf("jdbc:oracle:thin:@db:1521:ORCL")).containsExactly(new SandboxGuard.Endpoint("db", 1521));
		assertThat(TestServerService.endpointsOf("jdbc:oracle:thin:@//db2/svc")).containsExactly(new SandboxGuard.Endpoint("db2", 1521));
		assertThat(TestServerService.endpointsOf("jdbc:oracle:thin:@(DESCRIPTION=(ADDRESS=(PROTOCOL=TCP)(HOST=a)(PORT=1530))(CONNECT_DATA=(SERVICE_NAME=S)))"))
			.containsExactly(new SandboxGuard.Endpoint("a", 1530));
		assertThat(TestServerService.endpointsOf("jdbc:mysql://h1:3306,h2:3307/app")).hasSize(2);
	}

	@Test
	void 예외_설정은_적은_프로젝트에만_걸린다() {
		String setting = "shop=ojdbc8, shop=lettuce, stock=kafka-clients";
		assertThat(TestServerService.forProject(setting, "shop")).isEqualTo("ojdbc8,lettuce");
		assertThat(TestServerService.forProject(setting, "sho")).isEmpty();
	}

	@Test
	void 실행_층은_URL과_원본_경로를_바꾸고_웹_파일과_리소스를_제자리에_둔다() throws IOException {
		File rev = this.dir.resolve("rev").toFile();
		File src = new File(rev, "src");
		write(new File(src, "src/main/resources/globals.xml"), "<e key=\"Url\">jdbc:mysql://localhost:3306/testApp?useSSL=false&amp;a=b</e>\n"
			+ "<e key=\"Driver\">com.mysql.cj.jdbc.Driver</e>\n<e key=\"Up\">/app/testApp/uploadData</e>");
		write(new File(src, "src/main/resources/context-ds.xml"), "<jee:jndi-lookup jndi-name=\"jdbc/main\" />");
		write(new File(src, "src/main/webapp/WEB-INF/web.xml"), "<res-ref-name>jdbc/main</res-ref-name>");
		write(new File(src, "src/main/java/a/Keep.java"), "class Keep {}");
		File overlay = this.dir.resolve("dev").toFile();
		write(new File(overlay, "src/main/webapp/list.jsp"), "<p>new</p>");
		write(new File(overlay, "src/main/resources/sqlmap/catalog/EquipmentDao.xml"), "<new/>");
		write(new File(src, "target/classes/sqlmap/login/LoginDao.xml"), "<login/>");
		write(new File(src, "target/classes/sqlmap/catalog/EquipmentDao.xml"), "<old/>");
		File deleteList = this.dir.resolve("delete.txt").toFile();
		write(deleteList, "src/main/webapp/old.jsp\n");
		// conf/의 설정을 빌드가 classpath에 담은 모양: 소스의 리소스 폴더에는 없고 빌드 결과에만 있다
		write(new File(src, "target/classes/application.yml"), "url: jdbc:mysql://localhost:3306/testApp?useSSL=false\ndriver: com.mysql.cj.jdbc.Driver\n");
		RunLayer.Spec spec = new RunLayer.Spec();
		spec.revDir = rev;
		spec.revSrc = src;
		spec.webRoot = new File(src, "target/app");
		spec.classesDir = new File(src, "target/classes");
		spec.originalSource = "/app/testApp";
		spec.dataDir = this.dir.resolve("run/data").toFile();
		spec.overlayDir = overlay;
		spec.deleteList = deleteList;
		spec.stageDir = this.dir.resolve("run/stage").toFile();
		spec.dbUrls.add("jdbc:mysql://localhost:3306/testApp?useSSL=false");
		spec.jndiNames.add("jdbc/main");

		RunLayer.Result result = RunLayer.build(spec, null);

		assertThat(result.codeProblem).isNull();
		assertThat(Files.readString(new File(spec.stageDir, "classes/application.yml").toPath(), StandardCharsets.UTF_8))
			.contains("jdbc:dstonetest:jdbc:mysql://localhost:3306/testApp").contains(TestDriverJar.DRIVER_CLASS);
		assertThat(result.urlsFound).containsExactly("jdbc:mysql://localhost:3306/testApp?useSSL=false");
		String globals = Files.readString(new File(spec.stageDir, "classes/globals.xml").toPath(), StandardCharsets.UTF_8);
		assertThat(globals).contains("jdbc:dstonetest:jdbc:mysql://localhost:3306/testApp?useSSL=false&amp;a=b")
			.contains(TestDriverJar.DRIVER_CLASS).contains(spec.dataDir.getAbsolutePath().replace('\\', '/') + "/uploadData");
		assertThat(result.driversFound).containsExactly("com.mysql.cj.jdbc.Driver");
		assertThat(Files.readString(new File(spec.stageDir, "classes/context-ds.xml").toPath(), StandardCharsets.UTF_8)).contains("java:comp/env/jdbc/main");
		assertThat(new File(spec.stageDir, "webapp/WEB-INF/web.xml")).as("web.xml의 res-ref-name은 바꾸지 않아 바뀐 파일이 아님").doesNotExist();
		assertThat(new File(spec.stageDir, "webapp/list.jsp")).isFile();
		assertThat(Files.readString(new File(spec.stageDir, "webapp/WEB-INF/rewrite.config").toPath(), StandardCharsets.UTF_8)).contains("^/old\\.jsp$ - [G]");

		// 새 매퍼가 하나 들어와도 리비전의 매퍼가 같은 폴더에 남고, 같은 파일은 개발 결과가 덮는다
		assertThat(new File(spec.stageDir, "classes/sqlmap/login/LoginDao.xml")).hasContent("<login/>");
		assertThat(new File(spec.stageDir, "classes/sqlmap/catalog/EquipmentDao.xml")).hasContent("<new/>");
		// 개발 결과를 덮어 띄웠다는 것을 안내에 적는다(리비전만 보고 원래 코드로 돈다고 오해하지 않게)
		assertThat(result.notes).contains("개발 결과를 리비전 위에 덮어 띄웠습니다(설정·SQL 등 리소스 1개, 웹 파일 1개). "
			+ "서버는 개발 결과 코드로 돕니다. 소스를 읽을 때는 개발 결과 폴더의 파일이 리비전의 같은 파일보다 우선입니다.");

		File live = this.dir.resolve("run/webapp").toFile();
		assertThat(RunLayer.sync(new File(spec.stageDir, "webapp"), live)).containsExactlyInAnyOrder("list.jsp", "WEB-INF/rewrite.config");
		assertThat(RunLayer.sync(new File(spec.stageDir, "webapp"), live)).isEmpty();
		write(new File(spec.stageDir, "webapp/list.jsp"), "<p>changed</p>");
		assertThat(RunLayer.sync(new File(spec.stageDir, "webapp"), live)).containsExactly("list.jsp");
	}

	@Test
	void 변수_기본값과_127_0_0_1로_쓴_DB_주소도_테스트_드라이버로_바꾼다() throws IOException {
		File rev = this.dir.resolve("rev2").toFile();
		File src = new File(rev, "src");
		write(new File(src, "src/main/resources/application.yml"), "url: jdbc:mysql://${DB_HOST:127.0.0.1}:${DB_PORT:3306}/shop?serverTimezone=Asia/Seoul\n"
			+ "outer: ${DB_URL:jdbc:mysql://${DB_HOST:localhost}:3306/shop}\n"
			+ "other: jdbc:mysql://${DB_HOST:otherhost}:3306/shop\n"
			+ "nodefault: jdbc:mysql://${DB_HOST}:3306/shop\n");
		RunLayer.Spec spec = new RunLayer.Spec();
		spec.revDir = rev;
		spec.revSrc = src;
		spec.classesDir = new File(src, "target/classes");
		spec.dataDir = this.dir.resolve("run2/data").toFile();
		spec.stageDir = this.dir.resolve("run2/stage").toFile();
		spec.boot = true;
		spec.dbUrls.add("jdbc:mysql://localhost:3306/shop");

		RunLayer.Result result = RunLayer.build(spec, null);

		assertThat(Files.readString(new File(spec.stageDir, "classes/application.yml").toPath(), StandardCharsets.UTF_8))
			.contains("url: jdbc:dstonetest:jdbc:mysql://localhost:3306/shop?serverTimezone=Asia/Seoul\n")
			.contains("outer: ${DB_URL:jdbc:dstonetest:jdbc:mysql://localhost:3306/shop}\n")
			.contains("other: jdbc:mysql://${DB_HOST:otherhost}:3306/shop\n")
			.contains("nodefault: jdbc:mysql://${DB_HOST}:3306/shop\n");
		assertThat(result.urlsFound).containsExactly("jdbc:mysql://localhost:3306/shop");
		assertThat(result.bootDatasource).isTrue();
		assertThat(String.join("\n", result.notes)).as("개발 결과가 없으면 덮었다는 안내도 없다").doesNotContain("개발 결과를 리비전 위에");
	}

	private static void write(File file, String text) throws IOException {
		Files.createDirectories(file.getParentFile().toPath());
		Files.writeString(file.toPath(), text, StandardCharsets.UTF_8);
	}

	@Test
	void 업로드_시험_파일은_그림_둘과_글자_파일과_큰_그림이다(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
		java.util.List<String> lines = TestServerService.writeUploadSamples(dir.resolve("output").toFile(), 2);
		assertThat(lines).hasSize(4);
		java.io.File out = dir.resolve("output").toFile();
		assertThat(javax.imageio.ImageIO.read(new java.io.File(out, "dstone-upload-sample.png"))).isNotNull();
		assertThat(javax.imageio.ImageIO.read(new java.io.File(out, "dstone-upload-sample-2.png"))).isNotNull();
		assertThat(new java.io.File(out, "dstone-upload-sample.txt")).isFile();
		java.io.File large = new java.io.File(out, "dstone-upload-sample-large.png");
		assertThat(large.length()).isEqualTo(2L * 1024 * 1024);
		assertThat(javax.imageio.ImageIO.read(large)).isNotNull();
		assertThat(TestServerService.writeUploadSamples(out, 0)).hasSize(3);
	}

}
