package net.dstone.ai.tools.remediation.recipe;

import java.util.List;

/**
 * <pre>
 * 점검 도구의 예외 설정 형식 하나입니다. 자기가 다루는 도구와, 한 항목이 어디까지 걸러내는지를 스스로 압니다.
 * </pre>
 */
public interface SuppressionFormat {

	/** formats 인자로 고르는 이름 */
	String name();

	/** 만드는 파일 이름 */
	String fileName();

	/** 이 도구의 검출을 적을 수 있는지 */
	boolean handles(String tool);

	/**
	 * <pre>
	 * 그 검출을 거르는 설정의 범위입니다. 같은 범위는 파일에 한 번만 적습니다. 이 형식으로 적을 수 없으면 null입니다.
	 * </pre>
	 */
	String scope(Suppression item);

	/** 이 검출이 걸릴 수 있는 범위들. 거르지 않기로 한 검출이 함께 걸리는지 세는 데 씁니다. */
	List<String> scopesMatching(Suppression item);

	/** 범위마다 하나씩 모은 항목으로 파일 내용을 만듭니다. 항목의 reason은 그 범위의 사유를 모두 이어 붙인 것입니다. */
	String write(List<Suppression> items);

}
