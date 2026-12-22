package net.dstone.ai.common.exception;

/**
 * <pre>
 * dstone-knowledge를 부르다 실패했을 때 던지는 예외입니다.
 * getMessage()는 "실패: ..."로 시작하는 문구라서 Tool이 LLM에게 그대로 돌려줄 수 있습니다.
 * </pre>
 */
public class KnowledgeCallException extends Exception {

	private static final long serialVersionUID = 1L;

	public KnowledgeCallException(String message) {
		super(message);
	}

}
