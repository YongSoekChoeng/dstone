package net.dstone.ai.improve.bench;

import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * 반복 평가 설정 API(BenchConfigController)의 경로와 응답 모양을 필터 없이 시험합니다.
 * 관리자만 열리는 것은 dstone-common의 ConsoleLoginFilter가 맡으므로 여기서 보지 않습니다(8181 사본에서 비로그인 401을 확인함).
 */
class BenchConfigControllerTest {

	private MockMvc mvc;
	private BenchStore store;
	private BenchConfigService service;

	@BeforeEach
	void setUp() {
		this.store = mock(BenchStore.class);
		this.service = mock(BenchConfigService.class);
		BenchConfigController controller = new BenchConfigController();
		ReflectionTestUtils.setField(controller, "store", this.store);
		ReflectionTestUtils.setField(controller, "service", this.service);
		this.mvc = MockMvcBuilders.standaloneSetup(controller).build();
	}

	@Test
	void 목록은_JSON_배열로_나온다() throws Exception {
		List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
		Map<String, Object> row = new HashMap<String, Object>();
		row.put("projectId", "app");
		rows.add(row);
		when(this.store.projects()).thenReturn(rows);
		this.mvc.perform(get("/console/management/improve/projects")).andExpect(status().isOk()).andExpect(jsonPath("$[0].projectId").value("app"));
	}

	@Test
	void 묶음_목록에는_항목이_함께_나온다() throws Exception {
		List<Map<String, Object>> groups = new ArrayList<Map<String, Object>>();
		Map<String, Object> group = new HashMap<String, Object>();
		group.put("groupId", "g1");
		groups.add(group);
		List<Map<String, Object>> checks = new ArrayList<Map<String, Object>>();
		Map<String, Object> check = new HashMap<String, Object>();
		check.put("seq", 1);
		checks.add(check);
		when(this.store.groups("app")).thenReturn(groups);
		when(this.store.checks("g1")).thenReturn(checks);
		this.mvc.perform(get("/console/management/improve/projects/app/groups")).andExpect(status().isOk())
			.andExpect(jsonPath("$[0].groupId").value("g1")).andExpect(jsonPath("$[0].checks[0].seq").value(1));
	}

	@Test
	void 저장은_ok를_돌려주고_검사에_걸리면_400과_이유() throws Exception {
		this.mvc.perform(post("/console/management/improve/tasks").contentType(MediaType.APPLICATION_JSON).content("{\"taskId\":\"t1\"}"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.ok").value(true));
		verify(this.service).saveTask(anyMap(), eq(null));

		doThrow(new IllegalArgumentException("요청문을 넣으세요.")).when(this.service).saveTask(anyMap(), eq(null));
		this.mvc.perform(post("/console/management/improve/tasks").contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("요청문을 넣으세요."));
	}

	@Test
	void 정책_지우기는_네_값을_모두_받는다() throws Exception {
		this.mvc.perform(delete("/console/management/improve/policies?workflowId=wf&taskId=*&stepId=step05&visit=1")).andExpect(status().isOk());
		verify(this.store).deletePolicy("wf", "*", "step05", 1);
		this.mvc.perform(delete("/console/management/improve/policies?workflowId=wf&taskId=*&stepId=step05")).andExpect(status().isBadRequest());
	}

	@Test
	void 정책_조회는_정책과_설정을_함께_준다() throws Exception {
		when(this.store.policies("wf")).thenReturn(new ArrayList<Map<String, Object>>());
		Map<String, Object> setting = new HashMap<String, Object>();
		setting.put("selfVerdictPath", "state.verifyAll");
		when(this.store.workflowSetting("wf")).thenReturn(setting);
		this.mvc.perform(get("/console/management/improve/policies?workflowId=wf")).andExpect(status().isOk())
			.andExpect(jsonPath("$.setting.selfVerdictPath").value("state.verifyAll")).andExpect(jsonPath("$.policies").isArray());
	}

}
