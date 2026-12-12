package net.dstone.ai.improve.bench;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * 평가 실행 기록 Dao(BenchRunDao.xml)의 SQL을 실제 PostgreSQL에서 확인합니다. 기본으로는 건너뜁니다.
 * 돌리는 방법은 DefinitionSetStoreDbTest와 같습니다. 시험용 행은 끝나면 지웁니다.
 */
@EnabledIfSystemProperty(named = "dstone.ai.test.realdb", matches = "true")
public class BenchRunStoreDbTest {

	private static final String RUN = "benchrun-dbtest";

	@Test
	void 실행_기록을_만들고_상태를_조건부로_바꾼다() throws Exception {
		DriverManagerDataSource dataSource = new DriverManagerDataSource(
			System.getProperty("dstone.ai.test.realdb.url", "jdbc:postgresql://localhost:5432/dstone_ai")
			, System.getProperty("dstone.ai.test.realdb.user", "dstone_ai")
			, System.getProperty("dstone.ai.test.realdb.password"));
		Configuration configuration = new Configuration(new Environment("test", new JdbcTransactionFactory(), dataSource));
		ClassPathResource xml = new ClassPathResource("sqlmap/improve/BenchRunDao.xml");
		new XMLMapperBuilder(xml.getInputStream(), configuration, xml.getPath(), configuration.getSqlFragments()).parse();
		SqlSessionFactory factory = new SqlSessionFactoryBuilder().build(configuration);
		BenchRunStore store = new BenchRunStore();
		Field field = net.dstone.ai.common.biz.BaseDao.class.getDeclaredField("sqlSessionCommon");
		field.setAccessible(true);
		field.set(store, new SqlSessionTemplate(factory));

		JdbcTemplate jdbc = new JdbcTemplate(dataSource);
		jdbc.update("DELETE FROM AI_BENCH_RUN WHERE RUN_ID = ?", RUN);
		try {
			Map<String, Object> run = new HashMap<String, Object>();
			run.put("runId", RUN);
			run.put("purpose", "BASELINE");
			run.put("label", "시험");
			run.put("definitionSetId", "0123456789abcdef");
			run.put("repeatCount", 3);
			run.put("tokenLimit", 1000L);
			run.put("status", "QUEUED");
			run.put("createdBy", "tester");
			store.insertRun(run);
			assertThat(store.run(RUN).get("status")).isEqualTo("QUEUED");

			assertThat(store.staleRuns(3)).as("막 만든 평가는 끊긴 것이 아니다").extracting("runId").doesNotContain(RUN);
			jdbc.update("UPDATE AI_BENCH_RUN SET CREATED_AT = now() - interval '10 minutes' WHERE RUN_ID = ?", RUN);
			assertThat(store.staleRuns(3)).as("10분 소식이 없으면 끊긴 것").extracting("runId").contains(RUN);
			store.touch(java.util.Collections.singleton(RUN));
			assertThat(store.staleRuns(3)).as("heartbeat를 남기면 다시 산 것").extracting("runId").doesNotContain(RUN);
			assertThat(store.run(RUN).get("heartbeatAt")).isNotNull();
			assertThat(store.transition(RUN, "QUEUED", "RUNNING", null)).isTrue();
			assertThat(store.transition(RUN, "QUEUED", "RUNNING", null)).as("이미 바뀐 상태에서 또 바꾸면 거절").isFalse();
			assertThat(store.runsByStatus("RUNNING")).extracting("runId").contains(RUN);

			store.putRunTask(RUN, "T1", 1, "WAITING", null);
			store.putRunTask(RUN, "T1", 2, "WAITING", null);
			Map<String, Object> change = new HashMap<String, Object>();
			change.put("status", "RUNNING");
			change.put("executionId", "exec-1");
			store.updateRunTask(RUN, "T1", 1, change);
			change = new HashMap<String, Object>();
			change.put("status", "DONE");
			change.put("promptTokens", 600L);
			change.put("completionTokens", 150L);
			store.updateRunTask(RUN, "T1", 1, change);
			List<Map<String, Object>> tasks = store.runTasks(RUN);
			assertThat(tasks).hasSize(2);
			assertThat(tasks.get(0).get("executionId")).as("값을 안 준 칸은 그대로").isEqualTo("exec-1");
			assertThat(tasks.get(0).get("startedAt")).isNotNull();
			assertThat(tasks.get(0).get("finishedAt")).isNotNull();
			assertThat(tasks.get(1).get("finishedAt")).isNull();
			assertThat(store.tokenTotal(RUN)).isEqualTo(750L);

			change = new HashMap<String, Object>();
			change.put("status", "RUNNING");
			store.updateRunTask(RUN, "T1", 2, change);
			store.interruptRunTasks(RUN);
			assertThat(store.runTasks(RUN).get(1).get("status")).isEqualTo("ERROR");
			assertThat(store.runTasks(RUN).get(0).get("status")).as("끝난 회차는 그대로").isEqualTo("DONE");

			assertThat(store.transition(RUN, "RUNNING", "STOPPED", "엔진 재기동")).isTrue();
			Map<String, Object> done = store.run(RUN);
			assertThat(done.get("stopReason")).isEqualTo("엔진 재기동");
			assertThat(done.get("finishedAt")).isNotNull();
			assertThat(store.runs(5)).extracting("runId").contains(RUN);
		} finally {
			jdbc.update("DELETE FROM AI_BENCH_RUN WHERE RUN_ID = ?", RUN);
		}
	}

}
