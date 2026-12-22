package net.dstone.ai.tools.build.sandbox;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * <pre>
 * 풀어 놓은 WAR의 lib 폴더에 SandboxGuard가 잡지 못하는 접속 라이브러리가 들어 있는지 jar 이름으로 봅니다.
 *
 * SandboxGuard는 일반 소켓만 잡습니다. NIO로 여는 Redis(Lettuce), Kafka, MongoDB, SQL Server 드라이버 등은
 * 그냥 원래 서버로 나갑니다. 그래서 들어 있으면 띄우지 않습니다. 들어 있기만 하고 쓰지 않는지는 기계가 알 수 없으므로,
 * 사람이 확인한 것만 설정 sandbox-trusted-libs에 프로젝트별로(프로젝트ID=jar 앞부분) 적어 넘어갑니다.
 *
 * Oracle 드라이버는 JVM 옵션으로 잡히므로(SandboxGuard) 이 검사에 넣지 않습니다.
 *
 * 다 잡는다는 뜻은 아닙니다. 이름을 바꾼 jar, 라이브러리 안의 네이티브 코드는 알아보지 못합니다.
 * </pre>
 */
public final class SandboxArtifact {

	private static final Pattern NIO_LIBRARY = Pattern.compile("^(mssql-jdbc|sqljdbc|db2jcc|jcc-|tibero|lettuce|netty-transport|netty-all|mongodb-driver|mongo-java-driver"
		+ "|kafka-clients|grpc-netty|httpasyncclient|reactor-netty|r2dbc-|hazelcast|aerospike|cassandra-driver|java-driver-core|spymemcached|xmemcached|zookeeper).*\\.jar$");

	private SandboxArtifact() {
	}

	/**
	 * lib 폴더에서 가드가 잡지 못하는 접속 라이브러리(NIO) jar를 찾습니다. 테스트 서버는 풀린 WAR를 쓰므로 jar 이름만 봅니다.
	 *
	 * @param libDir  WEB-INF/lib 같은 jar 폴더
	 * @param trusted 사람이 확인한 jar 이름의 앞부분들
	 */
	public static List<String> unguardedJars(File libDir, List<String> trusted) {
		List<String> found = new ArrayList<String>();
		File[] jars = libDir == null ? null : libDir.listFiles();
		if (jars == null) {
			return found;
		}
		for (File jar : jars) {
			String name = jar.getName().toLowerCase(Locale.ROOT);
			if (NIO_LIBRARY.matcher(name).matches() && !startsWithAny(name, trusted)) {
				found.add(jar.getName());
			}
		}
		return found;
	}

	private static boolean startsWithAny(String name, List<String> prefixes) {
		for (String prefix : prefixes) {
			if (!prefix.isBlank() && name.startsWith(prefix.trim().toLowerCase(Locale.ROOT))) {
				return true;
			}
		}
		return false;
	}

}
