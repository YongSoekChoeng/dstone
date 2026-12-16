package net.dstone.knowledge.scm;

/**
 * <pre>
 * 형상관리에서 소스를 받지 못했습니다. 메시지는 화면에 그대로 보여 줍니다.
 * </pre>
 */
public class ScmException extends Exception {

	private static final long serialVersionUID = 1L;

	public ScmException(String message) {
		super(message);
	}
}
