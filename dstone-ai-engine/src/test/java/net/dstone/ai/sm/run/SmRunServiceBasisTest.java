package net.dstone.ai.sm.run;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * 이어받을 문서의 기준 사본 폴더 이름을 확인합니다. sm-workflow가 쓰는 폴더 이름(02.impact.basis/)과 같아야 합니다.
 * </pre>
 */
class SmRunServiceBasisTest {

	@Test
	void 확장자를_떼고_basis를_붙인다() {
		assertThat(SmRunService.basisFolderName("02.impact.md")).isEqualTo("02.impact.basis");
		assertThat(SmRunService.basisFolderName("01.customer_requirement.json")).isEqualTo("01.customer_requirement.basis");
		assertThat(SmRunService.basisFolderName("README")).isEqualTo("README.basis");
	}

}
