package net.dstone.ai.workflow.sample;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import net.dstone.ai.common.consts.WorkFlowExecutionStatus;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * sample-foreach-depends: sequential forEach의 dependsOn입니다. LLM을 부르지 않습니다.
 * 기댄 앞 항목이 어긋난 항목만 건너뛰고(실행 이력 없음), 원인은 처음 어긋난 항목의 순번으로 남는지 봅니다.
 * </pre>
 */
public class SampleForeachDependsTest extends WorkflowTestBase {

	@Test
	@SuppressWarnings("unchecked")
	void 기댄_항목이_어긋나면_건너뛰고_나머지는_계속_본다() {
		WorkFlowExecution execution = this.run("sample-foreach-depends", this.json("{\"rows\": ["
			+ "{\"name\": \"a\", \"needs\": \"없음\", \"bad\": false},"
			+ "{\"name\": \"b\", \"needs\": \"1\", \"bad\": true},"
			+ "{\"name\": \"c\", \"needs\": \"2\", \"bad\": false},"
			+ "{\"name\": \"d\", \"needs\": \"1, 3\", \"bad\": false},"
			+ "{\"name\": \"e\", \"needs\": \"1\", \"bad\": false},"
			+ "{\"name\": \"f\", \"needs\": \"앞 줄\", \"bad\": false}]}"));

		assertThat(execution.status()).isEqualTo(WorkFlowExecutionStatus.DONE);
		assertThat(this.stepIds(execution)).containsExactly("checkEach[0]", "checkEach[1]", "checkEach[4]", "checkEach[5]");
		List<Map<String, Object>> rows = (List<Map<String, Object>>) this.state(execution).get("rows");
		assertThat(rows).hasSize(6);
		assertThat(rows.get(2).get("skipped")).isEqualTo(Boolean.TRUE);
		assertThat(rows.get(2).get("success")).isEqualTo(Boolean.TRUE);
		assertThat(rows.get(2).get("error")).isEqualTo("앞 2번째 항목이 어긋나 실행하지 않았습니다.");
		assertThat((Map<String, Object>) rows.get(2).get("result")).containsEntry("ok", Boolean.FALSE);
		// 넷째는 건너뛴 셋째에 기대지만 원인은 처음 어긋난 둘째다
		assertThat(rows.get(3).get("error")).isEqualTo("앞 2번째 항목이 어긋나 실행하지 않았습니다.");
		assertThat(rows.get(4).get("skipped")).isNull();
		assertThat(rows.get(5).get("skipped")).isNull();
	}

}
