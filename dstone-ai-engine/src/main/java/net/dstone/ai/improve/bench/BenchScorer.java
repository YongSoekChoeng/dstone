package net.dstone.ai.improve.bench;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import net.dstone.ai.common.project.ProjectBuildService;
import net.dstone.ai.common.project.ProjectStore;
import net.dstone.ai.improve.bench.check.CheckBuild;
import net.dstone.ai.improve.bench.check.CheckContext;
import net.dstone.ai.improve.bench.check.CheckEngine;
import net.dstone.ai.improve.bench.check.CheckHttp;
import net.dstone.ai.improve.bench.check.CheckItem;
import net.dstone.ai.improve.bench.check.CheckResult;
import net.dstone.ai.improve.bench.check.CheckSql;
import net.dstone.ai.improve.bench.check.JdkCheckHttp;
import net.dstone.ai.tools.build.TestServerService;
import net.dstone.ai.tools.build.testserver.TestServerRegistry;
import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * 과제 하나의 한 회차를 채점합니다(설계 5.5의 6번).
 *   1. 평가 DB를 기준 리비전 상태로 초기화하고, 승인 정책이 반영했던 SQL(appliedSql)을 다시 반영합니다.
 *   2. 테스트 서버를 띄웁니다(기준 리비전 + 개발 결과 + 삭제 목록). 개발 결과가 없으면 기준 리비전 그대로입니다.
 *   3. 이 프로젝트의 회귀 묶음 → 이 과제의 묶음 순으로 확인 항목을 돌려 결과를 저장합니다.
 *   4. 서버를 내립니다(실패해도 반드시).
 * 서버가 뜨지 않으면 HTTP 항목은 ERROR가 되고(그 이유가 요약에 남음) SQL·화면 빌드 항목은 가능한 만큼 돕니다.
 * 판정은 CheckEngine(Java)이 하며 LLM은 쓰지 않습니다.
 * </pre>
 */
@Service
public class BenchScorer extends BaseObject {

	@Autowired
	private BenchStore store;
	@Autowired
	private EvalDb evalDb;
	@Autowired
	private TestServerService testServer;
	@Autowired
	private TestServerRegistry registry;
	@Autowired
	private ProjectStore projectStore;
	@Autowired
	private ProjectBuildService projectBuildService;

	private final CheckEngine engine = new CheckEngine();

	/**
	 * 한 회차를 채점합니다.
	 *
	 * @param project    AI_BENCH_PROJECT 한 행
	 * @param runId      평가 실행 ID(결과를 이 ID로 저장)
	 * @param taskId     과제 ID
	 * @param round      회차
	 * @param overlayDir 개발 결과 폴더(없으면 null: 기준 리비전 그대로)
	 * @param deleteList 삭제 목록 파일(없으면 null)
	 * @param appliedSql 승인 정책이 반영했던 SQL 글(없으면 null)
	 * @param workDir    화면 빌드 같은 작업 폴더
	 * @return 채점 요약
	 */
	public Summary score(Map<String, Object> project, String runId, String taskId, int round, File overlayDir, File deleteList, String appliedSql, File workDir) {
		Summary summary = new Summary();
		String projectId = (String) project.get("projectId");
		String key = "bench:" + runId + ":" + taskId + ":" + round;
		try {
			summary.dbMessage = this.evalDb.reset(project);
			if (appliedSql != null && !appliedSql.isBlank()) {
				this.evalDb.applyScript(project, appliedSql);
			}
			TestServerService.Result server = this.testServer.startServer(key, projectId, (String) project.get("baseRevision"),
				overlayDir == null ? null : overlayDir.getAbsolutePath(), deleteList == null ? null : deleteList.getAbsolutePath(), null);
			if (!server.success) {
				summary.serverMessage = "테스트 서버가 뜨지 않았습니다(" + server.cause + "): " + server.message;
			}
			CheckHttp http = server.success ? new JdkCheckHttp(server.url) : null;
			CheckSql sql = new BenchCheckSql(this.evalDb, project, this.registry, server.success ? server.dbAliases : null);
			CheckBuild build = this.buildOf(project, overlayDir, deleteList, workDir);
			this.store.clearResults(runId, taskId, round);
			for (Map<String, Object> group : this.store.groupsFor(projectId, taskId)) {
				String groupId = (String) group.get("groupId");
				boolean regression = group.get("taskId") == null;
				List<CheckItem> items = this.store.checkItems(groupId);
				// 묶음마다 새 상태(변수, 쿠키 저장소)로 돈다. 서버가 있으면 묶음마다 새 HTTP 통로를 만들어 로그인 세션이 묶음 안에서만 이어지게 한다
				CheckContext ctx = new CheckContext(server.success ? new JdkCheckHttp(server.url) : http, sql, build, this.projectStore);
				List<CheckResult> results = this.engine.run(items, ctx);
				this.store.saveResults(runId, taskId, round, groupId, results);
				summary.add(groupId, (String) group.get("name"), regression, results);
			}
		} catch (IllegalStateException e) {
			summary.error = e.getMessage();
		} finally {
			String problem = null;
			try {
				problem = this.testServer.stopServer(key);
			} catch (RuntimeException e) {
				problem = e.getMessage();
			}
			if (problem != null) {
				summary.serverMessage = (summary.serverMessage == null ? "" : summary.serverMessage + " / ") + "서버를 내리며 원복을 확인하지 못했습니다: " + problem;
			}
		}
		return summary;
	}

	/** 화면 빌드 통로(소스를 찾지 못하면 빌드 항목이 ERROR가 되도록 null) */
	private CheckBuild buildOf(Map<String, Object> project, File overlayDir, File deleteList, File workDir) {
		Map<String, Object> resolved = this.projectBuildService.resolve((String) project.get("projectId"), (String) project.get("baseRevision"));
		if (resolved == null || project.get("frontendDir") == null) {
			return null;
		}
		return new BenchCheckBuild(new File(String.valueOf(resolved.get("sourceRoot"))), overlayDir, deletedOf(deleteList), workDir);
	}

	/** 삭제 목록 파일(한 줄에 하나, # 줄은 주석) */
	static Set<String> deletedOf(File deleteList) {
		Set<String> deleted = new LinkedHashSet<String>();
		if (deleteList == null || !deleteList.isFile()) {
			return deleted;
		}
		try {
			for (String line : Files.readAllLines(deleteList.toPath(), StandardCharsets.UTF_8)) {
				String rel = line.trim().replace('\\', '/');
				if (!rel.isEmpty() && !rel.startsWith("#")) {
					deleted.add(rel);
				}
			}
		} catch (IOException e) {
			// 읽지 못하면 삭제 없음으로 본다(서버·화면 빌드가 그 결과를 드러낸다)
		}
		return deleted;
	}

	/** 한 회차의 채점 요약 */
	public static final class Summary {
		/** 평가 DB 초기화 안내 */
		public String dbMessage;
		/** 서버가 뜨지 않았거나 내릴 때 문제가 있었다면 그 안내 */
		public String serverMessage;
		/** 채점을 끝까지 하지 못한 이유(초기화 실패 등). 있으면 결과는 비어 있을 수 있다 */
		public String error;
		public int regressionPass;
		public int regressionTotal;
		public int acceptancePass;
		public int acceptanceTotal;
		public int manualPending;
		/** 묶음마다 {groupId, name, regression, results} */
		public List<Map<String, Object>> groups = new ArrayList<Map<String, Object>>();

		void add(String groupId, String name, boolean regression, List<CheckResult> results) {
			int pass = 0;
			for (CheckResult r : results) {
				if (CheckResult.PASS.equals(r.result())) {
					pass++;
				} else if (CheckResult.MANUAL_PENDING.equals(r.result())) {
					this.manualPending++;
				}
			}
			int countable = 0;
			for (CheckResult r : results) {
				if (!CheckResult.MANUAL_PENDING.equals(r.result())) {
					countable++;
				}
			}
			if (regression) {
				this.regressionPass += pass;
				this.regressionTotal += countable;
			} else {
				this.acceptancePass += pass;
				this.acceptanceTotal += countable;
			}
			Map<String, Object> row = new LinkedHashMap<String, Object>();
			row.put("groupId", groupId);
			row.put("name", name);
			row.put("regression", Boolean.valueOf(regression));
			row.put("results", results);
			this.groups.add(row);
		}
	}

}
