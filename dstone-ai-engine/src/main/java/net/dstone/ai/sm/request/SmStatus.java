package net.dstone.ai.sm.request;

/**
 * <pre>
 * 업무 요청의 상태입니다. 화면에 보여 주는 말은 화면(assets/js/sm-common.js)이 정합니다.
 * DRAFT → REVIEW ⇄ FEEDBACK → CONFIRM_WAIT → CONFIRMED → DESIGN → DEVELOP → DONE
 * </pre>
 */
public final class SmStatus {

	public static final String DRAFT = "DRAFT";
	public static final String REVIEW = "REVIEW";
	public static final String FEEDBACK = "FEEDBACK";
	public static final String CONFIRM_WAIT = "CONFIRM_WAIT";
	public static final String CONFIRMED = "CONFIRMED";
	public static final String DESIGN = "DESIGN";
	public static final String DEVELOP = "DEVELOP";
	public static final String DONE = "DONE";
	public static final String REJECTED = "REJECTED";
	public static final String CANCELED = "CANCELED";

	private SmStatus() {
	}

}
