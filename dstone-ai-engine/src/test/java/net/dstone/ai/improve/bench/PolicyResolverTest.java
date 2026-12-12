package net.dstone.ai.improve.bench;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** 승인 정책 찾기(과제별 덮어쓰기, 차례, 매번)를 시험합니다. */
class PolicyResolverTest {

	private Map<String, Object> policy(String taskId, String stepId, int visit, String route) {
		Map<String, Object> p = new HashMap<String, Object>();
		p.put("taskId", taskId);
		p.put("stepId", stepId);
		p.put("visit", Integer.valueOf(visit));
		p.put("route", route);
		return p;
	}

	private String route(List<Map<String, Object>> list, String task, String step, int visit) {
		Map<String, Object> found = PolicyResolver.find(list, task, step, visit);
		return found == null ? null : (String) found.get("route");
	}

	@Test
	void 과제_전용이_기본값을_덮어쓴다() {
		List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
		list.add(this.policy("*", "step05", 1, "기본"));
		list.add(this.policy("T1", "step05", 1, "T1 전용"));
		assertThat(this.route(list, "T1", "step05", 1)).isEqualTo("T1 전용");
		assertThat(this.route(list, "T2", "step05", 1)).isEqualTo("기본");
	}

	@Test
	void 정확한_차례가_매번보다_앞선다() {
		List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
		list.add(this.policy("*", "step13", 0, "매번"));
		list.add(this.policy("*", "step13", 2, "두 번째만"));
		assertThat(this.route(list, "T1", "step13", 1)).isEqualTo("매번");
		assertThat(this.route(list, "T1", "step13", 2)).isEqualTo("두 번째만");
		assertThat(this.route(list, "T1", "step13", 3)).isEqualTo("매번");
	}

	@Test
	void 과제_전용_매번이_기본값의_정확한_차례보다_앞선다() {
		List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
		list.add(this.policy("*", "step09", 1, "기본 첫 번째"));
		list.add(this.policy("T1", "step09", 0, "T1 매번"));
		assertThat(this.route(list, "T1", "step09", 1)).isEqualTo("T1 매번");
		assertThat(this.route(list, "T2", "step09", 1)).isEqualTo("기본 첫 번째");
	}

	@Test
	void 정책이_없으면_null이다() {
		List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
		list.add(this.policy("*", "step05", 1, "기본"));
		assertThat(PolicyResolver.find(list, "T1", "step99", 1)).isNull();
		assertThat(PolicyResolver.find(list, "T1", "step05", 2)).as("차례가 안 맞고 매번도 없다").isNull();
		assertThat(PolicyResolver.find(new ArrayList<Map<String, Object>>(), "T1", "step05", 1)).isNull();
	}

}
