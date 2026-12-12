package net.dstone.ai.tools.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.dstone.ai.tools.build.testserver.TestDriverJar;

/**
 * <pre>
 * 테스트 서버가 앱을 다시 올려도(context reload) 테스트 드라이버의 DB 연결과 커밋하지 않은 데이터가 그대로인지 봅니다.
 * Tomcat처럼 드라이버 jar는 위(공용) 로더에, JDBC 드라이버(H2)는 앱 로더에 두고, 앱 로더를 닫아 다시 올린 것을 흉내 냅니다.
 * </pre>
 */
public class TestDriverReloadTest {

	@TempDir
	Path dir;

	@Test
	void 앱을_다시_올려도_같은_연결로_조회하고_테스트_데이터가_남는다() throws Exception {
		File driverJar = TestDriverJar.ensure(this.dir.toFile());
		URL h2 = org.h2.Driver.class.getProtectionDomain().getCodeSource().getLocation();
		ClassLoader previous = Thread.currentThread().getContextClassLoader();
		URLClassLoader common = new URLClassLoader(new URL[] { driverJar.toURI().toURL() }, ClassLoader.getPlatformClassLoader());
		try {
			Driver driver = (Driver) Class.forName(TestDriverJar.DRIVER_CLASS, true, common).getDeclaredConstructor().newInstance();
			String real = "jdbc:h2:file:" + this.dir.resolve("db").toString().replace('\\', '/');
			// DDL은 테스트 드라이버가 막으므로 표는 먼저 직접 만들어 둡니다.
			Connection setup = new org.h2.Driver().connect(real, new Properties());
			setup.createStatement().execute("CREATE TABLE memo (id INT)");
			setup.close();
			String url = TestDriverJar.URL_PREFIX + real;

			URLClassLoader first = new URLClassLoader(new URL[] { h2 }, common);
			Thread.currentThread().setContextClassLoader(first);
			Connection connection = driver.connect(url, new Properties());
			Statement statement = connection.createStatement();
			statement.executeUpdate("INSERT INTO memo VALUES (1)");
			connection.close();
			first.close();

			URLClassLoader second = new URLClassLoader(new URL[] { h2 }, common);
			Thread.currentThread().setContextClassLoader(second);
			Connection again = driver.connect(url, new Properties());
			// 다시 올리기 전에는 쓰지 않은 형식(날짜, 구간, 도형)이라 드라이버가 이때 처음 클래스를 읽습니다.
			ResultSet rs = again.createStatement().executeQuery("SELECT DATE '2026-11-29', INTERVAL '1' DAY, UUID '12345678-1234-1234-1234-123456789012'");
			assertThat(rs.next()).isTrue();
			assertThat(String.valueOf(rs.getObject(1))).isEqualTo("2026-11-29");
			assertThat(rs.getObject(2)).isNotNull();
			assertThat(rs.getObject(3)).isNotNull();
			ResultSet kept = again.createStatement().executeQuery("SELECT COUNT(*) FROM memo");
			assertThat(kept.next()).isTrue();
			assertThat(kept.getInt(1)).as("커밋하지 않은 테스트 데이터").isEqualTo(1);
			again.close();
			second.close();
		} finally {
			Thread.currentThread().setContextClassLoader(previous);
			common.close();
		}
	}

	@Test
	void 등록한_URL과_앱_URL이_달라도_같은_DB면_찾는다() throws Exception {
		File driverJar = TestDriverJar.ensure(this.dir.toFile());
		try (URLClassLoader loader = new URLClassLoader(new URL[] { driverJar.toURI().toURL() }, ClassLoader.getPlatformClassLoader())) {
			java.lang.reflect.Method same = Class.forName(TestDriverJar.DRIVER_CLASS, true, loader).getDeclaredMethod("sameDatabase", String.class, String.class);
			same.setAccessible(true);
			assertThat(same.invoke(null, "jdbc:mysql://127.0.0.1:3306/app?serverTimezone=Asia/Seoul", "jdbc:mysql://localhost:3306/app?useSSL=false")).isEqualTo(true);
			assertThat(same.invoke(null, "jdbc:mysql://localhost:3306/app", "jdbc:mysql://localhost:3306/other")).isEqualTo(false);
			assertThat(same.invoke(null, "jdbc:sqlserver://db:1433;databaseName=a", "jdbc:sqlserver://db:1433;databaseName=b")).isEqualTo(false);
		}
	}

}
