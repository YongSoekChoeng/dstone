package net.dstone.ai.runtime.definitionset;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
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

import net.dstone.ai.common.definition.agent.AgentDefinition;
import net.dstone.ai.common.definition.skill.SkillDefinition;
import net.dstone.ai.common.definition.workflow.WorkFlowDefinition;

/**
 * <pre>
 * 정의 묶음 Dao(DefinitionSetDao.xml)의 SQL을 실제 PostgreSQL에서 확인합니다. 기본으로는 건너뜁니다.
 *
 * 돌리려면 아래 값을 시스템 프로퍼티로 줍니다(비밀번호는 코드나 파일에 두지 않습니다).
 *   -Ddstone.ai.test.realdb=true -Ddstone.ai.test.realdb.password=...
 *   (선택) -Ddstone.ai.test.realdb.url=jdbc:postgresql://localhost:5432/dstone_ai  -Ddstone.ai.test.realdb.user=dstone_ai
 *
 * 테스트 컨텍스트는 DB를 대역으로 바꾸므로(WorkflowTestBase), 여기서는 Spring 없이 MyBatis에 이 XML만 올립니다.
 * 시험용 행(내용이 매번 다른 글자)을 넣고, 끝나면 지웁니다. 나머지 테스트는 같은 일을 메모리 대역으로 확인합니다.
 * </pre>
 */
@EnabledIfSystemProperty(named = "dstone.ai.test.realdb", matches = "true")
public class DefinitionSetStoreDbTest {

	@Test
	void 저장하고_다시_읽는다() throws Exception {
		DriverManagerDataSource dataSource = new DriverManagerDataSource(
			System.getProperty("dstone.ai.test.realdb.url", "jdbc:postgresql://localhost:5432/dstone_ai")
			, System.getProperty("dstone.ai.test.realdb.user", "dstone_ai")
			, System.getProperty("dstone.ai.test.realdb.password"));
		Configuration configuration = new Configuration(new Environment("test", new JdbcTransactionFactory(), dataSource));
		ClassPathResource xml = new ClassPathResource("sqlmap/definitionset/DefinitionSetDao.xml");
		new XMLMapperBuilder(xml.getInputStream(), configuration, xml.getPath(), configuration.getSqlFragments()).parse();
		SqlSessionFactory factory = new SqlSessionFactoryBuilder().build(configuration);
		DefinitionSetStore real = new DefinitionSetStore();
		Field field = net.dstone.ai.common.biz.BaseDao.class.getDeclaredField("sqlSessionCommon");
		field.setAccessible(true);
		field.set(real, new SqlSessionTemplate(factory));

		String unique = UUID.randomUUID().toString();
		Map<String, String> files = new TreeMap<String, String>();
		files.put("agents/dbtest/a-" + unique + ".md", "첫째 파일 " + unique);
		files.put("skills/dbtest/b/SKILL.md", "같은 내용 " + unique);
		files.put("skills/dbtest/b/ref.txt", "같은 내용 " + unique);
		String setId = DefinitionSets.computeId(files);
		DefinitionSet set = new DefinitionSet(setId, null, "CANDIDATE", "DB 시험", null, files
			, new HashMap<String, WorkFlowDefinition>(), new HashMap<String, AgentDefinition>(), new HashMap<String, SkillDefinition>(), "/tmp/none");
		JdbcTemplate jdbc = new JdbcTemplate(dataSource);
		try {
			real.save(set, "tester");
			real.save(set, "tester"); // 두 번째는 아무것도 하지 않는다
			assertThat(real.exists(setId)).isTrue();
			assertThat(real.countFiles(setId)).isEqualTo(3);
			assertThat(real.selectFiles(setId)).isEqualTo(files);
			assertThat(real.selectSet(setId).get("label")).isEqualTo("DB 시험");
			assertThat(real.selectSet(setId).get("parentId")).isNull();
			// 같은 글자 두 파일은 내용 행 하나를 같이 쓴다
			Integer texts = jdbc.queryForObject("SELECT COUNT(*) FROM AI_DEFINITION_TEXT WHERE TEXT LIKE ?", Integer.class, "%" + unique);
			assertThat(texts).isEqualTo(2);
		} finally {
			jdbc.update("DELETE FROM AI_DEFINITION_SET_FILE WHERE SET_ID = ?", setId);
			jdbc.update("DELETE FROM AI_DEFINITION_SET WHERE SET_ID = ?", setId);
			jdbc.update("DELETE FROM AI_DEFINITION_TEXT WHERE TEXT LIKE ?", "%" + unique);
		}
		assertThat(real.exists(setId)).isFalse();
	}

}
