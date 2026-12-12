package net.dstone.ai.improve.bench;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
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

import net.dstone.ai.improve.bench.check.CheckItem;
import net.dstone.ai.improve.bench.check.CheckResult;

/**
 * <pre>
 * 반복 평가 Dao(BenchDao.xml)의 SQL을 실제 PostgreSQL에서 확인합니다. 기본으로는 건너뜁니다.
 * 돌리는 방법은 DefinitionSetStoreDbTest와 같습니다(-Ddstone.ai.test.realdb=true -Ddstone.ai.test.realdb.password=...).
 * 외래키 때문에 시험용 프로젝트 행(ai_management_project)을 하나 넣고, 끝나면 모두 지웁니다.
 * </pre>
 */
@EnabledIfSystemProperty(named = "dstone.ai.test.realdb", matches = "true")
public class BenchStoreDbTest {

	private static final String PID = "benchdbtest";

	private Map<String, Object> map(Object... keyValues) {
		Map<String, Object> m = new HashMap<String, Object>();
		for (int i = 0; i < keyValues.length; i += 2) {
			m.put((String) keyValues[i], keyValues[i + 1]);
		}
		return m;
	}

	@Test
	void 설정을_저장하고_다시_읽는다() throws Exception {
		DriverManagerDataSource dataSource = new DriverManagerDataSource(
			System.getProperty("dstone.ai.test.realdb.url", "jdbc:postgresql://localhost:5432/dstone_ai")
			, System.getProperty("dstone.ai.test.realdb.user", "dstone_ai")
			, System.getProperty("dstone.ai.test.realdb.password"));
		Configuration configuration = new Configuration(new Environment("test", new JdbcTransactionFactory(), dataSource));
		ClassPathResource xml = new ClassPathResource("sqlmap/improve/BenchDao.xml");
		new XMLMapperBuilder(xml.getInputStream(), configuration, xml.getPath(), configuration.getSqlFragments()).parse();
		SqlSessionFactory factory = new SqlSessionFactoryBuilder().build(configuration);
		BenchStore store = new BenchStore();
		Field field = net.dstone.ai.common.biz.BaseDao.class.getDeclaredField("sqlSessionCommon");
		field.setAccessible(true);
		field.set(store, new SqlSessionTemplate(factory));

		JdbcTemplate jdbc = new JdbcTemplate(dataSource);
		jdbc.update("DELETE FROM ai_management_project WHERE PROJECT_ID = ?", PID);
		jdbc.update("INSERT INTO ai_management_project (PROJECT_ID, PROJECT_NAME) VALUES (?, '평가 DB 시험')", PID);
		try {
			// 프로젝트: 평가 DB 이름이 바뀌면 확인이 지워진다
			store.saveProject(this.map("projectId", PID, "baseRevision", "r1", "evalDbName", "evalA", "resetScripts", "db/01.sql\ndb/02.sql"
				, "overlayPattern", "*/dev-resources", "updatedBy", "tester"));
			assertThat(store.project(PID).get("evalDbConfirmedBy")).isNull();
			store.confirmEvalDb(PID, "admin", "jdbc:mysql://localhost:3306/evala|app");
			assertThat(store.project(PID).get("evalDbConfirmedBy")).isEqualTo("admin");
			assertThat(store.project(PID).get("projectName")).isEqualTo("평가 DB 시험");
			store.saveProject(this.map("projectId", PID, "baseRevision", "r2", "evalDbName", "evalA", "resetScripts", "db/01.sql"
				, "overlayPattern", "*/dev-resources", "frontendDir", "web"));
			Map<String, Object> same = store.project(PID);
			assertThat(same.get("evalDbConfirmedBy")).as("같은 DB 이름이면 확인이 남는다").isEqualTo("admin");
			assertThat(same.get("evalDbConfirmedUrl")).isEqualTo("jdbc:mysql://localhost:3306/evala|app");
			assertThat(same.get("baseRevision")).isEqualTo("r2");
			store.saveProject(this.map("projectId", PID, "baseRevision", "r2", "evalDbName", "evalB", "resetScripts", "db/01.sql"
				, "overlayPattern", "*/dev-resources"));
			assertThat(store.project(PID).get("evalDbConfirmedBy")).as("다른 DB 이름이면 확인이 지워진다").isNull();
			assertThat(store.project(PID).get("evalDbConfirmedUrl")).as("지문도 함께 지워진다").isNull();
			assertThat(store.projects()).extracting("projectId").contains(PID);

			// 과제, 묶음(회귀가 먼저), 항목
			store.saveTask(this.map("taskId", PID + "-T1", "projectId", PID, "workflowId", "wf", "title", "과제1", "requestText", "요청문", "useYn", "Y", "sortOrder", 1));
			store.saveTask(this.map("taskId", PID + "-T2", "projectId", PID, "workflowId", "wf", "title", "과제2", "requestText", "요청문2", "useYn", "Y", "sortOrder", 2));
			store.saveGroup(this.map("groupId", PID + "-g-task1", "projectId", PID, "taskId", PID + "-T1", "name", "인수", "sortOrder", 1));
			store.saveGroup(this.map("groupId", PID + "-g-task2", "projectId", PID, "taskId", PID + "-T2", "name", "다른 과제 인수", "sortOrder", 1));
			store.saveGroup(this.map("groupId", PID + "-g-reg", "projectId", PID, "name", "회귀", "sortOrder", 5));
			List<Map<String, Object>> groups = store.groupsFor(PID, PID + "-T1");
			assertThat(groups).extracting("groupId").containsExactly(PID + "-g-reg", PID + "-g-task1");

			List<Map<String, Object>> checks = new ArrayList<Map<String, Object>>();
			checks.add(this.map("kind", "HTTP", "name", "목록", "specJson", "{\"path\":\"/api/x\",\"expect\":[{\"path\":\"$.a\",\"equals\":1}]}"));
			checks.add(this.map("kind", "MANUAL", "name", "눈으로", "specJson", "{\"guide\":\"확인\"}"));
			store.replaceChecks(PID + "-g-reg", checks);
			store.replaceChecks(PID + "-g-reg", checks.subList(0, 1));
			store.replaceChecks(PID + "-g-reg", checks);
			List<CheckItem> items = store.checkItems(PID + "-g-reg");
			assertThat(items).hasSize(2);
			assertThat(items.get(0).seq()).isEqualTo(1);
			assertThat(items.get(1).kind()).isEqualTo("MANUAL");
			assertThat(items.get(0).specJson()).contains("\"/api/x\"");

			// 승인 정책(액션 있음/없음), Workflow 설정
			store.savePolicy(this.map("workflowId", "wf", "taskId", "*", "stepId", "step05", "visit", 1, "route", "승인"));
			store.savePolicy(this.map("workflowId", "wf", "taskId", PID + "-T1", "stepId", "step09", "visit", 0, "route", "DDL 반영함"
				, "actionJson", "{\"type\":\"APPLY_SQL_FROM_FILES\",\"files\":\"**/03-3*.md\",\"block\":\"sql\",\"db\":\"eval\"}"));
			store.savePolicy(this.map("workflowId", "wf", "taskId", "*", "stepId", "step05", "visit", 1, "route", "승인(바꿈)"));
			List<Map<String, Object>> policies = store.policies("wf");
			assertThat(policies).hasSize(2);
			assertThat(policies.get(0).get("route")).isEqualTo("승인(바꿈)");
			assertThat(policies.get(0).get("actionJson")).isNull();
			assertThat((String) policies.get(1).get("actionJson")).contains("APPLY_SQL_FROM_FILES");
			store.saveWorkflowSetting(this.map("workflowId", "wf", "selfVerdictPath", "state.verifyAll", "selfVerdictField", "result"));
			assertThat(store.workflowSetting("wf").get("selfVerdictPath")).isEqualTo("state.verifyAll");

			// 확인 결과
			store.saveResults("run-x", PID + "-T1", 1, PID + "-g-reg", Arrays.asList(
				new CheckResult(1, "목록", "PASS", "$.a=1", null), new CheckResult(2, "눈으로", "MANUAL_PENDING", null, "확인")));
			store.saveResults("run-x", PID + "-T1", 1, PID + "-g-reg", Arrays.asList(new CheckResult(1, "목록", "FAIL", "$.a=2", "기대 1")));
			List<Map<String, Object>> results = store.results("run-x", null);
			assertThat(results).hasSize(2);
			assertThat(results.get(0).get("result")).isEqualTo("FAIL");
			store.clearResults("run-x", PID + "-T1", 1);
			assertThat(store.results("run-x", PID + "-T1")).isEmpty();

			// 프로젝트를 지우면 과제·묶음·항목이 따라 지워진다
			store.deleteProject(PID);
			assertThat(store.project(PID)).isNull();
			assertThat(store.task(PID + "-T1")).isNull();
			assertThat(store.checks(PID + "-g-reg")).isEmpty();
		} finally {
			jdbc.update("DELETE FROM AI_BENCH_CHECK_RESULT WHERE RUN_ID = 'run-x'");
			jdbc.update("DELETE FROM AI_BENCH_POLICY WHERE WORKFLOW_ID = 'wf'");
			jdbc.update("DELETE FROM AI_BENCH_WORKFLOW WHERE WORKFLOW_ID = 'wf'");
			jdbc.update("DELETE FROM ai_management_project WHERE PROJECT_ID = ?", PID);
		}
	}

}
