package net.dstone.ai.improve.bench.check;

/**
 * <pre>
 * 확인 항목을 돌리다 "확인할 수 없는 상태"가 됐을 때 던집니다(통신 실패, 기대와 다른 응답 상태, 값을 못 꺼냄 등).
 * 값이 기대와 다른 것(FAIL)과 구분합니다. 이 오류가 나면 그 항목은 ERROR가 되고, 같은 묶음의 남은 항목은 NOT_RUN이 됩니다.
 * </pre>
 */
public class CheckError extends RuntimeException {

	private static final long serialVersionUID = 1L;

	/** 오류 때까지 얻은 실제 값(없으면 null). 결과 화면에 보여 줍니다. */
	private final String actual;

	public CheckError(String message) {
		this(message, null);
	}

	public CheckError(String message, String actual) {
		super(message);
		this.actual = actual;
	}

	public String actual() {
		return this.actual;
	}

}
