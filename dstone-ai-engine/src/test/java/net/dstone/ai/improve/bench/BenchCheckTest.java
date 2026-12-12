package net.dstone.ai.improve.bench;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.dstone.ai.improve.bench.check.CheckBuild;
import net.dstone.ai.improve.bench.check.CheckError;

/** 확인 항목의 SQL·화면 빌드 통로(BenchCheckSql, BenchCheckBuild)의 서버 없이 볼 수 있는 부분을 시험합니다. */
class BenchCheckTest {

	@TempDir
	Path dir;

	@Test
	void 서버_안_연결의_글자_숫자를_숫자로_바꾼다() {
		assertThat(BenchCheckSql.numeric("1")).isEqualTo(new BigDecimal("1"));
		assertThat(BenchCheckSql.numeric("-12.50")).isEqualTo(new BigDecimal("-12.50"));
		assertThat(BenchCheckSql.numeric("007")).as("앞에 0이 있으면 글자").isEqualTo("007");
		assertThat(BenchCheckSql.numeric("1e5")).isEqualTo("1e5");
		assertThat(BenchCheckSql.numeric("A")).isEqualTo("A");
		assertThat(BenchCheckSql.numeric(null)).isNull();
	}

	@Test
	void 테스트_서버가_없으면_평가_DB를_직접_읽고_eval_밖의_db는_거부한다() {
		final List<String> asked = new ArrayList<String>();
		EvalDb fake = new EvalDb() {
			@Override
			public List<List<Object>> query(Map<String, Object> project, String sql, int maxRows) {
				asked.add(sql);
				List<List<Object>> rows = new ArrayList<List<Object>>();
				List<Object> row = new ArrayList<Object>();
				row.add(5L);
				rows.add(row);
				return rows;
			}
		};
		Map<String, Object> project = new HashMap<String, Object>();
		project.put("evalDbName", "testReact");
		BenchCheckSql sql = new BenchCheckSql(fake, project, null, null);
		assertThat(sql.query("eval", "SELECT 5")).hasSize(1);
		assertThat(asked).containsExactly("SELECT 5");
		try {
			sql.query("prod", "SELECT 1");
			throw new AssertionError("거부돼야 합니다");
		} catch (CheckError e) {
			assertThat(e.getMessage()).contains("eval");
		}
	}

	@Test
	void 화면_빌드_설정이_없는_프로젝트는_확인할_수_없다() throws Exception {
		File revision = Files.createDirectories(this.dir.resolve("rev")).toFile();
		File src = Files.createDirectories(revision.toPath().resolve("src")).toFile();
		CheckBuild build = new BenchCheckBuild(src, null, new LinkedHashSet<String>(), this.dir.resolve("work").toFile());
		try {
			build.build();
			throw new AssertionError("확인할 수 없어야 합니다");
		} catch (CheckError e) {
			assertThat(e.getMessage()).contains("화면 빌드 설정이 없는");
		}
	}

}
