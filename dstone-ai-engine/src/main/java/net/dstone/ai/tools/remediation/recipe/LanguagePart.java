package net.dstone.ai.tools.remediation.recipe;

import java.util.List;
import java.util.Map;

/**
 * <pre>
 * 언어 하나를 맡는 부품입니다. 파일 내용 하나에 레시피를 적용해, 고친 내용과 위치마다의 결과를 돌려줍니다.
 * 파일을 읽고 쓰는 일은 RecipeEngine이 합니다.
 * </pre>
 */
public interface LanguagePart {

	String FIXED = "fixed";

	String SKIPPED = "skipped";

	String FAILED = "failed";

	/** 이 부품이 맡는 파일인지 봅니다. */
	boolean accepts(String fileName);

	/**
	 * <pre>
	 * positions와 같은 순서로 결과를 돌려줍니다. 고친 것이 없으면 content는 받은 그대로입니다.
	 * </pre>
	 */
	Applied apply(String content, List<Position> positions);

	/** 검출 위치 하나. line~endLine은 지금 내용 기준입니다. */
	record Position(int line, int endLine, Map<String, Object> facts) {
	}

	/** 위치 하나의 결과. reason은 fixed면 null입니다. */
	record Outcome(String result, String reason) {
	}

	record Applied(String content, List<Outcome> outcomes) {
	}

}
