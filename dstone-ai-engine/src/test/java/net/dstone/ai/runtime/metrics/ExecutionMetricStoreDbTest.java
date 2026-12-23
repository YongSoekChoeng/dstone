package net.dstone.ai.runtime.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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

import net.dstone.ai.runtime.tool.StepRef;

/**
 * <pre>
 * 실행 지표 Dao(ExecutionMetricDao.xml)의 SQL을 실제 PostgreSQL에서 확인합니다. 기본으로는 건너뜁니다.
 * 돌리는 방법은 DefinitionSetStoreDbTest와 같습니다(-Ddstone.ai.test.realdb=true -Ddstone.ai.test.realdb.password=...).
 * 외래키 때문에 시험용 실행 행을 하나 넣고, 끝나면 지표 행과 함께 지웁니다.
 * </pre>
 */
@EnabledIfSystemProperty(named = "dstone.ai.test.realdb", matches = "true")
public class ExecutionMetricStoreDbTest {

	@Test
	void 더해_쓰고_다시_읽는다() throws Exception {
		DriverManagerDataSource dataSource = new DriverManagerDataSource(
			System.getProperty("dstone.ai.test.realdb.url", "jdbc:postgresql://localhost:5432/dstone_ai")
			, System.getProperty("dstone.ai.test.realdb.user", "dstone_ai")
			, System.getProperty("dstone.ai.test.realdb.password"));
		Configuration configuration = new Configuration(new Environment("test", new JdbcTransactionFactory(), dataSource));
		ClassPathResource xml = new ClassPathResource("sqlmap/metrics/ExecutionMetricDao.xml");
		new XMLMapperBuilder(xml.getInputStream(), configuration, xml.getPath(), configuration.getSqlFragments()).parse();
		SqlSessionFactory factory = new SqlSessionFactoryBuilder().build(configuration);
		ExecutionMetricStore real = new ExecutionMetricStore();
		Field field = net.dstone.ai.common.biz.BaseDao.class.getDeclaredField("sqlSessionCommon");
		field.setAccessible(true);
		field.set(real, new SqlSessionTemplate(factory));

		JdbcTemplate jdbc = new JdbcTemplate(dataSource);
		String executionId = UUID.randomUUID().toString();
		jdbc.update("INSERT INTO AI_WORKFLOW_EXECUTION (EXECUTION_ID, WORKFLOW_ID, SESSION_ID, STATUS) VALUES (?, 'dbtest', 'dbtest', 'DONE')", executionId);
		try {
			ExecutionMetrics metrics = new ExecutionMetrics();
			Field storeField = ExecutionMetrics.class.getDeclaredField("store");
			storeField.setAccessible(true);
			storeField.set(metrics, real);
			StepRef step = new StepRef(executionId, "step01");
			metrics.call(step, "agent-a", "model-x");
			metrics.round(step, "agent-a", "model-x", 100, 20, 5, 1, 50);
			metrics.discarded(step, "agent-a", 40);
			metrics.guardHit(step, "agent-a");
			metrics.stepEnded(executionId, "step01");
			metrics.call(step, "agent-a", null);
			metrics.round(step, "agent-a", null, 100, 20, 3, 0, 70);
			metrics.round(step, "agent-b", null, 7, 3, 0, 1);
			metrics.executionLeft(executionId);

			List<Map<String, Object>> rows = real.findByExecution(executionId);
			assertThat(rows).hasSize(2);
			Map<String, Object> a = rows.get(0);
			assertThat(a.get("agentId")).isEqualTo("agent-a");
			assertThat(((Number) a.get("calls")).intValue()).isEqualTo(2);
			assertThat(((Number) a.get("rounds")).intValue()).isEqualTo(2);
			assertThat(((Number) a.get("promptTokens")).longValue()).isEqualTo(200L);
			assertThat(((Number) a.get("toolCalls")).intValue()).isEqualTo(1);
			assertThat(((Number) a.get("singleToolRounds")).intValue()).isEqualTo(1);
			assertThat(((Number) a.get("maxRoundMs")).longValue()).isEqualTo(70L);
			assertThat(((Number) a.get("reasoningTokens")).longValue()).isEqualTo(8L);
			assertThat(((Number) a.get("discardedRounds")).intValue()).isEqualTo(1);
			assertThat(((Number) a.get("discardedMs")).longValue()).isEqualTo(40L);
			assertThat(((Number) a.get("guardHits")).intValue()).isEqualTo(1);
			assertThat(((Number) a.get("elapsedMs")).longValue()).isEqualTo(120L);
			assertThat(a.get("model")).isEqualTo("model-x"); // 두 번째에 null이 와도 앞의 모델을 지우지 않는다
			List<Map<String, Object>> totals = real.totalsOf(List.of(executionId));
			assertThat(totals).hasSize(1);
			assertThat(((Number) totals.get(0).get("promptTokens")).longValue()).isEqualTo(207L);
			assertThat(((Number) totals.get(0).get("completionTokens")).longValue()).isEqualTo(43L);
		} finally {
			jdbc.update("DELETE FROM AI_WORKFLOW_EXECUTION_METRIC WHERE EXECUTION_ID = ?", executionId);
			jdbc.update("DELETE FROM AI_WORKFLOW_EXECUTION WHERE EXECUTION_ID = ?", executionId);
		}
	}

}
