package net.dstone.ai.common.project;

/**
 * <pre>
 * JDBC 주소를 비교하는 도우미입니다.
 * 엔진 자신의 DB(dstone_ai: 실행 기록, 평가 정답)를 Agent의 DB 조회나 평가 DB 초기화가 건드리지 않게 할 때 씁니다(엔진개선 설계 5.7).
 * log4jdbc 감싸기, ?옵션·;옵션, 127.0.0.1/localhost 표기 차이는 무시합니다.
 * </pre>
 */
public final class JdbcUrls {

	private JdbcUrls() {
	}

	/** log4jdbc 같은 감싸기를 벗긴 JDBC 주소 */
	public static String plain(String url) {
		return url == null ? "" : url.replace("jdbc:log4jdbc:", "jdbc:");
	}

	/** 두 JDBC 주소가 같은 데이터베이스를 가리키는지. 하나라도 비어 있으면 false */
	public static boolean sameDatabase(String a, String b) {
		if (a == null || b == null || a.isBlank() || b.isBlank()) {
			return false;
		}
		return normalize(a).equals(normalize(b));
	}

	/** 비교용으로 다듬은 주소(감싸기·옵션을 떼고 소문자) */
	public static String normalize(String url) {
		String text = plain(url).trim().toLowerCase();
		// ?옵션(MySQL·PostgreSQL)과 ;옵션(H2·SQL Server)을 떼고 주소만 비교한다
		for (char mark : new char[] { '?', ';' }) {
			int at = text.indexOf(mark);
			if (at >= 0) {
				text = text.substring(0, at);
			}
		}
		text = text.replace("127.0.0.1", "localhost").replace("[::1]", "localhost");
		while (text.endsWith("/")) {
			text = text.substring(0, text.length() - 1);
		}
		return text;
	}

}
