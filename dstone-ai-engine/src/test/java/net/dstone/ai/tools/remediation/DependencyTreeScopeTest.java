package net.dstone.ai.tools.remediation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * 라이브러리가 배포물에 들어가는지(dependencyScope)를 lock·package.json·의존성 트리에서 읽는지 확인합니다.
 * </pre>
 */
class DependencyTreeScopeTest {

	@Test
	void npm은_lock을_먼저_보고_없으면_package_json을_본다() throws Exception {
		assertThat(scope("lib-run", "pkg:npm/lib-run@1.0.0")).isEqualTo("runtime");
		assertThat(scope("lib-dev", "pkg:npm/lib-dev@1.0.0")).isEqualTo("dev");
		assertThat(scope("lib-dev-optional", "pkg:npm/lib-dev-optional@1.0.0")).isEqualTo("dev");
		assertThat(scope("nested", "pkg:npm/nested@1.0.0")).isEqualTo("dev");
		assertThat(scope("only-manifest", "pkg:npm/only-manifest@1.0.0")).isEqualTo("runtime");
		assertThat(scope("only-manifest-dev", "pkg:npm/only-manifest-dev@1.0.0")).isEqualTo("dev");
		assertThat(scope("absent", "pkg:npm/absent@1.0.0")).isNull();
	}

	@Test
	void maven은_의존성_트리의_범위를_본다() throws Exception {
		assertThat(scope("g:main", null)).isEqualTo("runtime");
		assertThat(scope("g:run", null)).isEqualTo("runtime");
		assertThat(scope("g:check", "pkg:maven/g/check@1.0")).isEqualTo("test");
		assertThat(scope("g:given", null)).isEqualTo("provided");
		assertThat(scope("g:absent", null)).isNull();
	}

	private static Object scope(String component, String purl) throws Exception {
		File root = new File(DependencyTreeScopeTest.class.getResource("/remediation/scope").toURI());
		Finding.Builder b = Samples.builder("1", "a", "R1", "x", null);
		b.targetKind = Finding.COMPONENT;
		b.component = component;
		b.componentVersion = "1.0.0";
		b.purl = purl;
		List<Finding> findings = new ArrayList<Finding>();
		findings.add(b.build());
		DependencyTree tree = DependencyTree.read(List.of(new File(root, "tree.txt")));
		return ComponentFacts.enrich(findings, root, new ArrayList<File>(), tree).findings().get(0).facts().get("dependencyScope");
	}

}
