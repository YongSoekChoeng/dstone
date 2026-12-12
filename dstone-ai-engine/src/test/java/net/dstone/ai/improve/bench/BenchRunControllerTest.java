package net.dstone.ai.improve.bench;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** 평가 실행 API(BenchRunController)의 경로·응답 모양과 변별력 표시를 필터 없이 시험합니다. */
class BenchRunControllerTest {

	private MockMvc mvc;
	private BenchRunner runner;
	private BenchRunStore runStore;
	private BenchStore store;

	@BeforeEach
	void setUp() {
		this.runner = mock(BenchRunner.class);
		this.runStore = mock(BenchRunStore.class);
		this.store = mock(BenchStore.class);
		BenchRunController controller = new BenchRunController();
		ReflectionTestUtils.setField(controller, "runner", this.runner);
		ReflectionTestUtils.setField(controller, "runStore", this.runStore);
		ReflectionTestUtils.setField(controller, "store", this.store);
		this.mvc = MockMvcBuilders.standaloneSetup(controller).build();
	}

	@Test
	void 기준_리비전_확인을_시작하면_평가_ID를_돌려준다() throws Exception {
		when(this.runner.startBaseRevisionCheck(eq("app"), any(), any())).thenReturn("R1");
		this.mvc.perform(post("/console/management/improve/projects/app/base-check").contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.runId").value("R1"));
	}

	@Test
	void 시작할_수_없으면_400과_이유를_돌려준다() throws Exception {
		when(this.runner.start(any(), any(), any(), any(), anyInt(), any(), any(), any())).thenThrow(new IllegalArgumentException("평가 DB가 확인되지 않았습니다"));
		this.mvc.perform(post("/console/management/improve/runs").contentType(MediaType.APPLICATION_JSON).content("{\"projectId\":\"app\"}"))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("평가 DB가 확인되지 않았습니다"));
	}

	@Test
	void 이어서_돌리기가_거절되면_400이다() throws Exception {
		doThrow(new IllegalArgumentException("멈춘 평가만")).when(this.runner).resume("R1");
		this.mvc.perform(post("/console/management/improve/runs/R1/resume")).andExpect(status().isBadRequest());
		this.mvc.perform(post("/console/management/improve/runs/R2/stop")).andExpect(status().isOk());
		verify(this.runner).requestStop("R2");
	}

	@Test
	void 없는_평가는_404이고_있으면_기록과_결과를_함께_준다() throws Exception {
		when(this.runStore.run("none")).thenReturn(null);
		this.mvc.perform(get("/console/management/improve/runs/none")).andExpect(status().isNotFound());

		Map<String, Object> run = new HashMap<String, Object>();
		run.put("runId", "R1");
		run.put("purpose", "SCORE_ONLY");
		when(this.runStore.run("R1")).thenReturn(run);
		List<Map<String, Object>> tasks = new ArrayList<Map<String, Object>>();
		Map<String, Object> task = new HashMap<String, Object>();
		task.put("taskId", "T1");
		tasks.add(task);
		when(this.runStore.runTasks("R1")).thenReturn(tasks);
		Map<String, Object> def = new HashMap<String, Object>();
		def.put("projectId", "app");
		when(this.store.task("T1")).thenReturn(def);
		Map<String, Object> reg = new HashMap<String, Object>();
		reg.put("groupId", "G-REG");
		List<Map<String, Object>> groups = new ArrayList<Map<String, Object>>();
		groups.add(reg);
		when(this.store.groups("app")).thenReturn(groups);
		List<Map<String, Object>> results = new ArrayList<Map<String, Object>>();
		results.add(this.result("G-REG", "PASS"));
		results.add(this.result("G-T1", "PASS"));
		when(this.store.results("R1", null)).thenReturn(results);

		this.mvc.perform(get("/console/management/improve/runs/R1")).andExpect(status().isOk())
			.andExpect(jsonPath("$.tasks[0].taskId").value("T1"))
			.andExpect(jsonPath("$.results[0].indistinct").value(false))
			.andExpect(jsonPath("$.results[1].indistinct").value(true))
			.andExpect(jsonPath("$.results[0].regression").value(true))
			.andExpect(jsonPath("$.projectId").value("app"));
	}

	@Test
	void 사람_판정은_PASS_FAIL만_받고_사람이_볼_항목만_바꾼다() throws Exception {
		String url = "/console/management/improve/runs/R1/judge";
		String ok = "{\"taskId\":\"T1\",\"round\":1,\"groupId\":\"G1\",\"seq\":2,\"result\":\"PASS\"}";
		when(this.store.judgeResult(eq("R1"), eq("T1"), eq(1), eq("G1"), eq(2), eq("PASS"), any(), any())).thenReturn(true);
		this.mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(ok)).andExpect(status().isOk());
		this.mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(ok.replace("PASS", "MAYBE"))).andExpect(status().isBadRequest());
		this.mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content("{\"result\":\"PASS\"}")).andExpect(status().isBadRequest());
		this.mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(ok.replace("\"seq\":2", "\"seq\":3"))).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.message").value("사람이 확인할 항목이 아니라서 판정을 바꾸지 않았습니다."));
	}

	private Map<String, Object> result(String groupId, String result) {
		Map<String, Object> r = new HashMap<String, Object>();
		r.put("groupId", groupId);
		r.put("result", result);
		return r;
	}

	@Test
	void 변별력_표시는_기준_리비전_확인의_과제_묶음_통과_항목에만_붙는다() {
		Set<String> regression = new HashSet<String>();
		regression.add("G-REG");
		List<Map<String, Object>> results = new ArrayList<Map<String, Object>>();
		results.add(this.result("G-T1", "PASS"));
		results.add(this.result("G-T1", "FAIL"));
		Map<String, Object> baseRun = new HashMap<String, Object>();
		baseRun.put("purpose", "SCORE_ONLY");
		Map<String, Object> normalRun = new HashMap<String, Object>();
		normalRun.put("purpose", "BASELINE");
		List<Map<String, Object>> a = BenchRunController.markIndistinct(baseRun, results, regression);
		assertThat(a.get(0).get("indistinct")).isEqualTo(Boolean.TRUE);
		assertThat(a.get(1).get("indistinct")).isEqualTo(Boolean.FALSE);
		assertThat(BenchRunController.markIndistinct(normalRun, results, regression).get(0).get("indistinct")).as("일반 평가에는 표시하지 않음").isEqualTo(Boolean.FALSE);
	}

}
