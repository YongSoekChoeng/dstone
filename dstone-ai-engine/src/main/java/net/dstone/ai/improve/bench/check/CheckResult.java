package net.dstone.ai.improve.bench.check;

/**
 * <pre>
 * 확인 항목 하나의 결과입니다(AI_BENCH_CHECK_RESULT의 RESULT, ACTUAL, MESSAGE).
 * </pre>
 *
 * @param seq     묶음 안의 순서
 * @param name    항목 이름
 * @param result  PASS / FAIL / ERROR / NOT_RUN / MANUAL_PENDING
 * @param actual  실제 값(2,000자까지, 비밀값은 ****). 없으면 null
 * @param message 이유나 안내(없으면 null)
 */
public record CheckResult(int seq, String name, String result, String actual, String message) {

	public static final String PASS = "PASS";
	public static final String FAIL = "FAIL";
	public static final String ERROR = "ERROR";
	public static final String NOT_RUN = "NOT_RUN";
	public static final String MANUAL_PENDING = "MANUAL_PENDING";

}
