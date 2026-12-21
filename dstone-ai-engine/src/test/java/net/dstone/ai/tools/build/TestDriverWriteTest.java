package net.dstone.ai.tools.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.ResultSet;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.dstone.ai.tools.build.testserver.TestDriverClient;
import net.dstone.ai.tools.build.testserver.TestDriverJar;

/**
 * <pre>
 * 테스트 드라이버의 쓰기 창구(WRITE)를 확인합니다.
 * 엔진이 만든 재료가 앱의 연결에 바로 보이는지, 막아야 할 문장을 막는지, 되돌리기(ROLLBACK)가 재료까지 되돌리는지 봅니다.
 * </pre>
 */
public class TestDriverWriteTest {

	@TempDir
	Path dir;

	@Test
	void 쓴_재료는_앱이_보고_되돌리기로_사라진다() throws Exception {
		File driverJar = TestDriverJar.ensure(this.dir.toFile());
		File control = this.dir.resolve("control.txt").toFile();
		String previousControl = System.getProperty("dstone.testdriver.control");
		System.setProperty("dstone.testdriver.control", control.getAbsolutePath());
		ClassLoader previous = Thread.currentThread().getContextClassLoader();
		URL h2 = org.h2.Driver.class.getProtectionDomain().getCodeSource().getLocation();
		URLClassLoader common = new URLClassLoader(new URL[] { driverJar.toURI().toURL() }, ClassLoader.getPlatformClassLoader());
		URLClassLoader app = new URLClassLoader(new URL[] { h2 }, common);
		try {
			Driver driver = (Driver) Class.forName(TestDriverJar.DRIVER_CLASS, true, common).getDeclaredConstructor().newInstance();
			String real = "jdbc:h2:file:" + this.dir.resolve("db").toString().replace('\\', '/');
			// DDL은 테스트 드라이버가 막으므로 표와 기존 행은 먼저 직접 만들어 둡니다(앱이 만든 데이터 역할).
			Connection setup = new org.h2.Driver().connect(real, new Properties());
			setup.createStatement().execute("CREATE TABLE item (id INT, state VARCHAR(10))");
			for (int i = 1; i <= 60; i++) {
				setup.createStatement().execute("INSERT INTO item VALUES (" + i + ", 'A')");
			}
			setup.close();

			Thread.currentThread().setContextClassLoader(app);
			Connection appConnection = driver.connect(TestDriverJar.URL_PREFIX + real, new Properties());
			appConnection.createStatement().executeQuery("SELECT 1").close();
			TestDriverClient client = new TestDriverClient(control);

			// 기존 행 한 벌을 복사해 키와 조건 칸만 바꾼다
			TestDriverClient.QueryResult copied = client.write(real, "", "INSERT INTO item (id, state) SELECT id + 100, 'B' FROM item WHERE id = 1", 50);
			assertThat(copied.status).isEqualTo("OK");
			assertThat(copied.message).isEqualTo("1");
			assertThat(count(appConnection, "SELECT COUNT(*) FROM item WHERE state = 'B'")).as("앱이 커밋하지 않은 재료를 본다").isEqualTo(1);

			TestDriverClient.QueryResult changed = client.write(real, "", "UPDATE item SET state = 'C' WHERE id <= 3", 50);
			assertThat(changed.status).isEqualTo("OK");
			assertThat(changed.message).isEqualTo("3");

			// 상한을 넘는 문장은 그 문장만 되돌린다
			TestDriverClient.QueryResult tooMany = client.write(real, "", "UPDATE item SET state = 'D' WHERE id > 0", 50);
			assertThat(tooMany.status).isEqualTo("FAIL");
			assertThat(tooMany.message).contains("되돌렸습니다");
			assertThat(count(appConnection, "SELECT COUNT(*) FROM item WHERE state = 'D'")).isZero();
			assertThat(count(appConnection, "SELECT COUNT(*) FROM item WHERE state = 'C'")).as("앞에서 만든 재료는 남는다").isEqualTo(3);

			// 막는 문장
			assertThat(client.write(real, "", "DELETE FROM item", 50).message).contains("WHERE");
			assertThat(client.write(real, "", "DROP TABLE item", 50).status).isEqualTo("FAIL");
			assertThat(client.write(real, "", "SELECT * FROM item", 50).status).isEqualTo("FAIL");
			assertThat(client.write(real, "", "DELETE FROM item WHERE id = 1; DELETE FROM item WHERE id = 2", 50).status).isEqualTo("FAIL");

			// 시험이 끝나면 되돌린다
			assertThat(client.rollback()).isNull();
			assertThat(count(appConnection, "SELECT COUNT(*) FROM item WHERE state <> 'A'")).isZero();
			assertThat(count(appConnection, "SELECT COUNT(*) FROM item")).isEqualTo(60);
			appConnection.close();
		} finally {
			Thread.currentThread().setContextClassLoader(previous);
			if (previousControl == null) {
				System.clearProperty("dstone.testdriver.control");
			} else {
				System.setProperty("dstone.testdriver.control", previousControl);
			}
			app.close();
			common.close();
		}
	}

	private static int count(Connection connection, String sql) throws Exception {
		ResultSet rs = connection.createStatement().executeQuery(sql);
		try {
			rs.next();
			return rs.getInt(1);
		} finally {
			rs.close();
		}
	}

}
