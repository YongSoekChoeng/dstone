package net.dstone.ai.improve.bench;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

import net.dstone.ai.common.project.ProjectBuildService;
import net.dstone.ai.common.project.ProjectStore;
import net.dstone.ai.improve.bench.check.CheckItem;
import net.dstone.ai.tools.build.TestServerService;
import net.dstone.ai.tools.build.testserver.TestServerRegistry;

/** 한 회차 채점(BenchScorer)의 흐름을 목으로 시험합니다: 초기화→SQL 재반영→서버→묶음 순서대로 확인→서버 내림. */
class BenchScorerTest {

	@TempDir
	Path dir;

	private BenchScorer scorer;
	private BenchStore store;
	private EvalDb evalDb;
	private TestServerService server;
	private Map<String, Object> project;

	private Map<String, Object> group(String id, String name, String taskId) {
		Map<String, Object> g = new HashMap<String, Object>();
		g.put("groupId", id);
		g.put("name", name);
		g.put("taskId", taskId);
		return g;
	}

	@BeforeEach
	void setUp() {
		this.scorer = new BenchScorer();
		this.store = mock(BenchStore.class);
		this.evalDb = mock(EvalDb.class);
		this.server = mock(TestServerService.class);
		ReflectionTestUtils.setField(this.scorer, "store", this.store);
		ReflectionTestUtils.setField(this.scorer, "evalDb", this.evalDb);
		ReflectionTestUtils.setField(this.scorer, "testServer", this.server);
		ReflectionTestUtils.setField(this.scorer, "registry", mock(TestServerRegistry.class));
		ReflectionTestUtils.setField(this.scorer, "projectStore", mock(ProjectStore.class));
		ReflectionTestUtils.setField(this.scorer, "projectBuildService", mock(ProjectBuildService.class));
		this.project = new HashMap<String, Object>();
		this.project.put("projectId", "app");
		this.project.put("baseRevision", "r1");
		this.project.put("evalDbName", "evalDb");
		List<Map<String, Object>> groups = new ArrayList<Map<String, Object>>();
		groups.add(this.group("G-REG", "회귀", null));
		groups.add(this.group("G-T1", "과제", "T1"));
		when(this.store.groupsFor("app", "T1")).thenReturn(groups);
		List<CheckItem> manual = new ArrayList<CheckItem>();
		manual.add(new CheckItem(1, "MANUAL", "눈으로 본다", "{\"guide\":\"화면 확인\"}"));
		List<CheckItem> http = new ArrayList<CheckItem>();
		http.add(new CheckItem(1, "HTTP", "목록 호출", "{\"method\":\"GET\",\"path\":\"/x\"}"));
		when(this.store.checkItems("G-REG")).thenReturn(manual);
		when(this.store.checkItems("G-T1")).thenReturn(http);
	}

	@Test
	void 서버가_뜨지_않아도_결과를_남기고_서버_정리를_부른다() {
		TestServerService.Result failed = new TestServerService.Result();
		failed.success = false;
		failed.cause = "code";
		failed.message = "컴파일 실패";
		when(this.server.startServer(any(), any(), any(), any(), any(), any())).thenReturn(failed);
		when(this.evalDb.reset(this.project)).thenReturn("초기화 완료");

		BenchScorer.Summary summary = this.scorer.score(this.project, "RUN1", "T1", 2, null, null, "ALTER TABLE X ADD Y INT;", this.dir.toFile());

		assertThat(summary.error).isNull();
		assertThat(summary.serverMessage).contains("컴파일 실패");
		assertThat(summary.groups).hasSize(2);
		assertThat(summary.groups.get(0).get("regression")).isEqualTo(Boolean.TRUE);
		assertThat(summary.groups.get(1).get("regression")).isEqualTo(Boolean.FALSE);
		assertThat(summary.manualPending).isEqualTo(1);
		assertThat(summary.regressionTotal).as("사람 판정 항목은 합계에 넣지 않는다").isZero();
		assertThat(summary.acceptancePass).isZero();
		InOrder order = inOrder(this.evalDb, this.server, this.store);
		order.verify(this.evalDb).reset(this.project);
		order.verify(this.evalDb).applyScript(this.project, "ALTER TABLE X ADD Y INT;");
		order.verify(this.server).startServer(eq("bench:RUN1:T1:2"), eq("app"), eq("r1"), any(), any(), any());
		order.verify(this.store).clearResults("RUN1", "T1", 2);
		order.verify(this.store).saveResults(eq("RUN1"), eq("T1"), eq(2), eq("G-REG"), anyList());
		order.verify(this.store).saveResults(eq("RUN1"), eq("T1"), eq(2), eq("G-T1"), anyList());
		order.verify(this.server).stopServer("bench:RUN1:T1:2");
	}

	@Test
	void 초기화에_실패하면_서버를_띄우지_않고_이유를_남기며_그래도_정리한다() {
		when(this.evalDb.reset(this.project)).thenThrow(new IllegalStateException("확인되지 않아"));
		BenchScorer.Summary summary = this.scorer.score(this.project, "RUN1", "T1", 1, null, null, null, this.dir.toFile());
		assertThat(summary.error).contains("확인되지 않아");
		assertThat(summary.groups).isEmpty();
		verify(this.server, never()).startServer(any(), any(), any(), any(), any(), any());
		verify(this.server).stopServer("bench:RUN1:T1:1");
	}

	@Test
	void 서버를_내릴_때_문제가_있으면_안내에_남긴다() {
		TestServerService.Result failed = new TestServerService.Result();
		failed.message = "x";
		when(this.server.startServer(any(), any(), any(), any(), any(), any())).thenReturn(failed);
		when(this.server.stopServer(any())).thenReturn("DB 원복 실패");
		BenchScorer.Summary summary = this.scorer.score(this.project, "RUN1", "T1", 1, null, null, null, this.dir.toFile());
		assertThat(summary.serverMessage).contains("DB 원복 실패");
	}

	@Test
	void 삭제_목록_파일을_읽는다() throws Exception {
		File list = this.dir.resolve("delete.txt").toFile();
		Files.writeString(list.toPath(), "# 메모\nsrc/A.java\r\n\n  src\\B.java \n");
		assertThat(BenchScorer.deletedOf(list)).containsExactly("src/A.java", "src/B.java");
		assertThat(BenchScorer.deletedOf(null)).isEmpty();
		assertThat(BenchScorer.deletedOf(new File(this.dir.toFile(), "none.txt"))).isEmpty();
	}

}
