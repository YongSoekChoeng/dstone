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

	/**
	 * <pre>
	 * 현업의 답이나 확정을 기다리는 상태면 전산 쪽이 바꿀 수 없는 이유, 아니면 null
	 * 현업이 보고 판단하는 내용이 그사이 달라지지 않게 합니다.
	 * </pre>
	 */
	public static String lockReason(Object status) {
		if (CONFIRM_WAIT.equals(status)) {
			return "현업의 확정을 기다리고 있어 바꿀 수 없습니다. 현업이 확정하거나 수정을 요청하면 다시 할 수 있습니다.";
		}
		if (FEEDBACK.equals(status)) {
			return "현업의 답변을 기다리고 있어 바꿀 수 없습니다. 현업이 답하면 다시 할 수 있습니다.";
		}
		return null;
	}

}
