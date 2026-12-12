package net.dstone.ai.improve.bench;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import net.dstone.ai.common.project.ProjectStore;
import net.dstone.ai.runtime.definitionset.DefinitionSet;
import net.dstone.ai.runtime.definitionset.DefinitionSets;
import net.dstone.ai.common.definition.workflow.WorkFlowDefinition;

/**
 * 반복 평가 설정 저장 전 검사(BenchConfigService)를 DB 없이 시험합니다. 저장소는 가짜(Mockito)입니다.
 */
class BenchConfigServiceTest {

	private BenchStore store;
	private ProjectStore projectStore;
	private BenchConfigService service;

	@BeforeEach
	void setUp() {
		this.store = mock(BenchStore.class);
		this.projectStore = mock(ProjectStore.class);
		DefinitionSets definitionSets = mock(DefinitionSets.class);
		DefinitionSet set = mock(DefinitionSet.class);
		Map<String, WorkFlowDefinition> workflows = new HashMap<String, WorkFlowDefinition>();
		workflows.put("wf", mock(WorkFlowDefinition.class));
		when(set.workflows()).thenReturn(workflows);
		when(definitionSets.current()).thenReturn(set);
		this.service = new BenchConfigService();
		ReflectionTestUtils.setField(this.service, "store", this.store);
		ReflectionTestUtils.setField(this.service, "projectStore", this.projectStore);
		ReflectionTestUtils.setField(this.service, "definitionSets", definitionSets);

		Map<String, Object> project = new HashMap<String, Object>();
		List<Map<String, Object>> dbs = new ArrayList<Map<String, Object>>();
		Map<String, Object> db = new HashMap<String, Object>();
		db.put("dbName", "testReact");
		dbs.add(db);
		project.put("dbs", dbs);
		when(this.projectStore.find("app")).thenReturn(project);
		Map<String, Object> ok = new HashMap<String, Object>();
		ok.put("status", "OK");
		Map<String, Object> failed = new HashMap<String, Object>();
		failed.put("status", "FAILED");
		when(this.projectStore.revision("app", "r1")).thenReturn(ok);
		when(this.projectStore.revision("app", "bad")).thenReturn(failed);
		// Mockito는 Map을 돌려주는 메서드에 null이 아니라 빈 맵을 주므로, "없음"은 이렇게 정해 둔다
		when(this.projectStore.find("ghost")).thenReturn(null);
		when(this.store.project("ghost")).thenReturn(null);
		when(this.store.task(anyString())).thenReturn(null);
		Map<String, Object> bench = new HashMap<String, Object>();
		bench.put("projectId", "app");
		when(this.store.project("app")).thenReturn(bench);
	}

	/** 저장을 시도하고, 검사에 걸리면 그 이유를 돌려줍니다(걸리지 않으면 null). */
	private String failure(String op, Map<String, Object> body) {
		try {
			if ("project".equals(op)) {
				this.service.saveProject(body, "admin");
			} else if ("task".equals(op)) {
				this.service.saveTask(body, "admin");
			} else if ("group".equals(op)) {
				this.service.saveGroup(body);
			} else if ("policy".equals(op)) {
				this.service.savePolicy(body);
			} else {
				this.service.confirmEvalDb((String) body.get("projectId"), "admin");
			}
			return null;
		} catch (IllegalArgumentException e) {
			return e.getMessage();
		}
	}

	private Map<String, Object> map(Object... kv) {
		Map<String, Object> m = new HashMap<String, Object>();
		for (int i = 0; i < kv.length; i += 2) {
			m.put((String) kv[i], kv[i + 1]);
		}
		return m;
	}

	private Map<String, Object> projectBody() {
		return this.map("projectId", "app", "baseRevision", "r1", "evalDbName", "testReact", "resetScripts", "db/01.sql", "overlayPattern", "*/dev");
	}

	@Test
	void 프로젝트는_리비전과_DB가_맞아야_저장한다() {
		this.service.saveProject(this.projectBody(), "admin");
		ArgumentCaptor<Map<String, Object>> saved = ArgumentCaptor.forClass(Map.class);
		verify(this.store).saveProject(saved.capture());
		assertThat(saved.getValue()).containsEntry("projectId", "app").containsEntry("updatedBy", "admin");

		Map<String, Object> noProject = this.projectBody();
		noProject.put("projectId", "ghost");
		assertThat(this.failure("project", noProject)).contains("프로젝트관리에 없는");
		Map<String, Object> badRev = this.projectBody();
		badRev.put("baseRevision", "bad");
		assertThat(this.failure("project", badRev)).contains("빌드에 성공한");
		Map<String, Object> badDb = this.projectBody();
		badDb.put("evalDbName", "prod");
		assertThat(this.failure("project", badDb)).contains("등록된 DB");
		Map<String, Object> noReset = this.projectBody();
		noReset.put("resetScripts", " ");
		assertThat(this.failure("project", noReset)).contains("초기화 스크립트");
	}

	@Test
	void 평가에_없는_프로젝트는_확인할_수_없다() {
		assertThat(this.failure("confirm", this.map("projectId", "ghost"))).contains("등록한 프로젝트가 아닙니다");
	}

	@Test
	void 확인할_때_연결_지문을_남기고_엔진_DB나_미등록_DB는_거부한다() {
		Map<String, Map<String, String>> connections = new HashMap<String, Map<String, String>>();
		Map<String, String> eval = new HashMap<String, String>();
		eval.put("url", "jdbc:log4jdbc:mysql://127.0.0.1:3306/evalA?useSSL=false");
		eval.put("username", "app");
		connections.put("app.evalA", eval);
		Map<String, String> engine = new HashMap<String, String>();
		engine.put("url", "jdbc:postgresql://localhost:5432/dstone_ai");
		engine.put("username", "dstone_ai");
		connections.put("app.engine", engine);
		when(this.projectStore.connections()).thenReturn(connections);
		ReflectionTestUtils.setField(this.service, "ownUrl", "jdbc:log4jdbc:postgresql://localhost:5432/dstone_ai");
		Map<String, Object> bench = new HashMap<String, Object>();
		bench.put("projectId", "app");
		bench.put("evalDbName", "evalA");
		when(this.store.project("app")).thenReturn(bench);

		this.service.confirmEvalDb("app", "admin");
		verify(this.store).confirmEvalDb("app", "admin", "jdbc:mysql://localhost:3306/evala|app");

		bench.put("evalDbName", "engine");
		assertThat(this.failure("confirm", this.map("projectId", "app"))).contains("엔진 자신의 DB");
		bench.put("evalDbName", "nothing");
		assertThat(this.failure("confirm", this.map("projectId", "app"))).contains("등록된 DB가 아닙니다");
	}

	@Test
	void 과제는_등록된_Workflow와_올바른_ID여야_한다() {
		Map<String, Object> ok = this.map("projectId", "app", "taskId", "app-T1", "workflowId", "wf", "title", "과제", "requestText", "요청");
		this.service.saveTask(ok, "admin");
		verify(this.store).saveTask(anyMap());

		Map<String, Object> noWorkflow = this.map("projectId", "app", "taskId", "app-T1", "workflowId", "nope", "title", "과제", "requestText", "요청");
		assertThat(this.failure("task", noWorkflow)).contains("등록된 Workflow가 아닙니다");
		Map<String, Object> badId = this.map("projectId", "app", "taskId", "한글 id", "workflowId", "wf", "title", "과제", "requestText", "요청");
		assertThat(this.failure("task", badId)).contains("영문·숫자");
		Map<String, Object> noText = this.map("projectId", "app", "taskId", "app-T2", "workflowId", "wf", "title", "과제");
		assertThat(this.failure("task", noText)).contains("요청문");

		when(this.store.task("other-T")).thenReturn(this.map("projectId", "other"));
		Map<String, Object> stolen = this.map("projectId", "app", "taskId", "other-T", "workflowId", "wf", "title", "과제", "requestText", "요청");
		assertThat(this.failure("task", stolen)).contains("다른 프로젝트");
	}

	@Test
	void 묶음은_항목_형식을_검사하고_통째로_바꾼다() {
		List<Map<String, Object>> good = new ArrayList<Map<String, Object>>();
		good.add(this.map("kind", "HTTP", "name", "목록", "specJson", "{\"path\":\"/api/x\"}"));
		good.add(this.map("kind", "MANUAL", "name", "눈", "specJson", "{\"guide\":\"확인\"}"));
		this.service.saveGroup(this.map("projectId", "app", "groupId", "reg-s1", "name", "회귀", "checks", good));
		verify(this.store).saveGroup(anyMap());
		verify(this.store).replaceChecks(eq("reg-s1"), anyList());

		this.assertBad(this.map("kind", "HTTP", "name", "x", "specJson", "{not json"), "JSON이 아닙니다");
		this.assertBad(this.map("kind", "HTTP", "name", "x", "specJson", "{}"), "path가 필요");
		this.assertBad(this.map("kind", "SQL", "name", "x", "specJson", "{\"db\":\"eval\"}"), "sql이 필요");
		this.assertBad(this.map("kind", "MANUAL", "name", "x", "specJson", "{}"), "guide");
		this.assertBad(this.map("kind", "PYTHON", "name", "x", "specJson", "{}"), "종류는");
		this.assertBad(this.map("kind", "HTTP", "name", " ", "specJson", "{\"path\":\"/a\"}"), "이름을 넣으세요");
		this.assertBad(this.map("kind", "HTTP", "name", "x", "specJson", "[1]"), "JSON 객체");
	}

	private void assertBad(Map<String, Object> check, String message) {
		List<Map<String, Object>> checks = new ArrayList<Map<String, Object>>();
		checks.add(check);
		Map<String, Object> body = this.map("projectId", "app", "groupId", "g-bad", "name", "묶음", "checks", checks);
		assertThat(this.failure("group", body)).contains(message);
	}

	@Test
	void 잘못된_묶음은_아무것도_저장하지_않는다() {
		List<Map<String, Object>> checks = new ArrayList<Map<String, Object>>();
		checks.add(this.map("kind", "HTTP", "name", "x", "specJson", "{}"));
		assertThat(this.failure("group", this.map("projectId", "app", "groupId", "g1", "name", "n", "checks", checks))).isNotNull();
		verify(this.store, never()).saveGroup(anyMap());
		verify(this.store, never()).replaceChecks(eq("g1"), anyList());
	}

	@Test
	void 묶음의_과제는_같은_프로젝트여야_한다() {
		when(this.store.task("other-T")).thenReturn(this.map("projectId", "other"));
		assertThat(this.failure("group", this.map("projectId", "app", "groupId", "g2", "name", "n", "taskId", "other-T"))).contains("이 프로젝트의 과제가 아닙니다");
		assertThat(this.failure("group", this.map("projectId", "app", "groupId", "g2", "name", "n", "taskId", "none"))).contains("이 프로젝트의 과제가 아닙니다");
	}

	@Test
	void 승인_정책은_할_일_형식을_검사한다() {
		Map<String, Object> basic = this.map("workflowId", "wf", "stepId", "step05", "route", "승인");
		this.service.savePolicy(basic);
		ArgumentCaptor<Map<String, Object>> saved = ArgumentCaptor.forClass(Map.class);
		verify(this.store).savePolicy(saved.capture());
		assertThat(saved.getValue()).containsEntry("taskId", "*").containsEntry("visit", Integer.valueOf(1));

		Map<String, Object> withAction = this.map("workflowId", "wf", "stepId", "step09", "route", "DDL 반영함", "visit", "0"
			, "actionJson", "{\"type\":\"APPLY_SQL_FROM_FILES\",\"files\":\"**/03-3*.md\",\"block\":\"sql\",\"db\":\"eval\"}");
		this.service.savePolicy(withAction);

		Map<String, Object> wrongType = this.map("workflowId", "wf", "stepId", "s", "route", "r", "actionJson", "{\"type\":\"RUN_SHELL\"}");
		assertThat(this.failure("policy", wrongType)).contains("APPLY_SQL_FROM_FILES");
		Map<String, Object> missing = this.map("workflowId", "wf", "stepId", "s", "route", "r", "actionJson", "{\"type\":\"APPLY_SQL_FROM_FILES\",\"files\":\"a\"}");
		assertThat(this.failure("policy", missing)).contains("block");
		Map<String, Object> badVisit = this.map("workflowId", "wf", "stepId", "s", "route", "r", "visit", -1);
		assertThat(this.failure("policy", badVisit)).contains("0(매번)");
		Map<String, Object> otherWorkflow = this.map("workflowId", "wf", "stepId", "s", "route", "r", "taskId", "app-T9");
		when(this.store.task("app-T9")).thenReturn(this.map("workflowId", "another"));
		assertThat(this.failure("policy", otherWorkflow)).contains("이 Workflow의 과제가 아닙니다");
	}

}
