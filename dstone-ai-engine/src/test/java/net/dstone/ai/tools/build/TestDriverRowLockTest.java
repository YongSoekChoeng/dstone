package net.dstone.ai.tools.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.sql.SQLException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.dstone.ai.tools.build.testserver.TestDriverJar;

/**
 * <pre>
 * 테스트 드라이버가 개발 DB의 행 잠금 대기에 상한을 거는지 확인합니다(Holder.rowLockTimeoutSql, explainRowLock).
 * 여러 테스트 서버가 같은 개발 DB를 쓰면 다른 쪽이 잡은 행을 끝없이 기다리다 화면이 시간 초과로 끝나 개발 결과의 결함처럼 보였습니다.
 * 상한에 걸린 오류는 test-environment Skill이 환경 문제(BLOCKED)로 읽는 "dstone 테스트 DB … 잠금 대기" 글로 바뀌어야 합니다.
 * </pre>
 */
public class TestDriverRowLockTest {

	@TempDir
	Path dir;

	@Test
	void DB_종류에_맞는_상한_문장을_고르고_Oracle은_건드리지_않는다() throws Exception {
		Class<?> holder = this.holderClass();
		assertThat(invoke(holder, "rowLockTimeoutSql", "PostgreSQL", 10)).isEqualTo("SET lock_timeout = '10s'");
		assertThat(invoke(holder, "rowLockTimeoutSql", "MySQL", 10)).isEqualTo("SET SESSION innodb_lock_wait_timeout = 10");
		assertThat(invoke(holder, "rowLockTimeoutSql", "MariaDB", 7)).isEqualTo("SET SESSION innodb_lock_wait_timeout = 7");
		assertThat(invoke(holder, "rowLockTimeoutSql", "Oracle", 10)).isNull();
		assertThat(invoke(holder, "rowLockTimeoutSql", "H2", 10)).isNull();
		assertThat(invoke(holder, "rowLockTimeoutSql", null, 10)).isNull();
	}

	@Test
	void 상한에_걸린_오류는_환경_문제로_읽히는_글이_되고_다른_오류는_그대로다() throws Exception {
		Class<?> holder = this.holderClass();
		SQLException postgres = new SQLException("canceling statement due to lock timeout", "55P03", 0);
		SQLException explained = (SQLException) invoke(holder, "explainRowLock", postgres);
		assertThat(explained.getMessage()).startsWith("dstone 테스트 DB:").contains("잠금 대기", "개발 결과의 결함이 아닐 수 있습니다", "canceling statement");
		// 앱이 오류를 다루는 방식이 바뀌지 않게 SQLState와 오류 번호는 그대로 둔다
		assertThat(explained.getSQLState()).isEqualTo("55P03");
		assertThat(explained.getCause()).isSameAs(postgres);

		SQLException mysql = new SQLException("Lock wait timeout exceeded; try restarting transaction", "40001", 1205);
		SQLException wrappedMysql = (SQLException) invoke(holder, "explainRowLock", mysql);
		assertThat(wrappedMysql.getMessage()).contains("잠금 대기");
		assertThat(wrappedMysql.getErrorCode()).isEqualTo(1205);

		// 다른 오류 안에 들어 있어도 알아본다
		SQLException outer = new SQLException("update failed", "HY000", 0, mysql);
		assertThat(((SQLException) invoke(holder, "explainRowLock", outer)).getMessage()).contains("잠금 대기");

		SQLException other = new SQLException("duplicate key", "23505", 0);
		assertThat(invoke(holder, "explainRowLock", other)).isSameAs(other);
	}

	private Class<?> holderClass() throws Exception {
		File driverJar = TestDriverJar.ensure(this.dir.toFile());
		URLClassLoader loader = new URLClassLoader(new URL[] { driverJar.toURI().toURL() }, ClassLoader.getPlatformClassLoader());
		return Class.forName("net.dstone.ai.testdriver.Holder", true, loader);
	}

	private static Object invoke(Class<?> type, String name, Object... args) throws Exception {
		for (Method method : type.getDeclaredMethods()) {
			if (method.getName().equals(name) && method.getParameterCount() == args.length) {
				method.setAccessible(true);
				try {
					return method.invoke(null, args);
				} catch (InvocationTargetException e) {
					throw (Exception) e.getCause();
				}
			}
		}
		throw new NoSuchMethodException(name);
	}

}
