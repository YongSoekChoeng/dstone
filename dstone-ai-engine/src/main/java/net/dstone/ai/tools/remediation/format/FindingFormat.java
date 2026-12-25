package net.dstone.ai.tools.remediation.format;

import java.io.File;
import java.io.IOException;

/**
 * <pre>
 * 점검 결과 파일 형식 하나를 읽는 부품입니다. 어떤 형식인지 아는 것은 이 부품뿐이고, 그 뒤 단계는 Finding만 봅니다.
 * </pre>
 */
public interface FindingFormat {

	/** 형식 이름(결과에 적는 값) */
	String name();

	/** 이 파일이 내 형식이면 true. 파일 전체를 메모리에 올리지 않고 첫머리 모양으로 봅니다. */
	boolean accepts(File file);

	/** 파일의 검출을 한 건씩 sink에 넘깁니다. */
	void read(File file, FindingSink sink) throws IOException;

}
