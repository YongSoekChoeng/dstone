package net.dstone.ai.tools.remediation.format;

import java.io.IOException;

import net.dstone.ai.tools.remediation.Finding;

/**
 * <pre>
 * 형식 부품이 읽어 낸 검출을 한 건씩 받는 곳입니다. 파일 전체를 목록으로 모으지 않으려고 둡니다.
 * </pre>
 */
public interface FindingSink {

	/** 검출 한 건 */
	void accept(Finding finding) throws IOException;

	/** 파일이 잘려 있는 것처럼, 변환은 되지만 사람이 알아야 하는 것 */
	void warn(String message);

}
