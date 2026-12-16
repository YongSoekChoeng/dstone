package net.dstone.knowledge.scm;

import java.io.File;
import java.util.Date;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import jakarta.annotation.PreDestroy;
import net.dstone.common.config.ConfigProperty;
import net.dstone.common.core.BaseObject;
import net.dstone.common.utils.EncUtil;
import net.dstone.knowledge.api.dao.ProjectDao;
import net.dstone.knowledge.api.dao.RevisionDao;
import net.dstone.knowledge.api.service.AnalysisService;
import net.dstone.knowledge.api.service.ProjectService;
import net.dstone.knowledge.common.exception.ApiException;
import net.dstone.knowledge.common.util.ErrorText;

/**
 * <pre>
 * 프로젝트의 소스를 형상관리에서 받고, 새 커밋이 있으면 증분 분석을 시작합니다.
 * 주기 실행(ScmScheduler)과 화면의 "지금 받아서 분석"이 같은 길을 씁니다.
 *
 * 흐름:
 *   1) 그 폴더를 읽고 있는 분석이 있으면 받지 않고 5분 뒤에 다시 봅니다(WAITING).
 *   2) 받는다(clone / pull). 받는 동안 그 폴더의 분석 시작은 막힌다.
 *   3) 커밋이 지난번 그대로면 끝. 새 커밋이면 커밋을 리비전 라벨로 증분 분석을 시작한다.
 *   4) 그 커밋의 분석이 실패해 있으면 자동으로는 다시 돌리지 않는다(주기마다 같은 실패를 되풀이하게 된다).
 *      "지금 받아서 분석"을 누르면 그 리비전을 이어서 분석한다.
 *
 * 받는 일은 스레드 하나에서 차례로 합니다. 같은 저장소를 두 프로젝트가 나눠 쓰는 경우에 git 명령이 겹치지 않습니다.
 * </pre>
 */
@Service
public class ScmSyncService extends BaseObject {

	/** 지금은 못 받았을 때(분석 중) 다시 볼 때까지의 시간 */
	private static final long WAIT_MILLIS = 5L * 60L * 1000L;

	@Autowired
	private ProjectService projectService;

	@Autowired
	private AnalysisService analysisService;

	@Autowired
	private ProjectDao projectDao;

	@Autowired
	private RevisionDao revisionDao;

	@Autowired
	private ConfigProperty configProperty;

	private final ExecutorService executor = Executors.newSingleThreadExecutor();

	/**
	 * <pre>
	 * 사람이 누른 "지금 받아서 분석". 대기열에 넣고 바로 돌아옵니다.
	 * 형상관리하지 않는 프로젝트면 400, 이미 받고 있으면 409 입니다.
	 * </pre>
	 */
	public void requestSync(String projectId) {
		Map<String, Object> project = projectService.getProject(projectId);
		if (project.get("scmType") == null) {
			throw ApiException.badRequest("형상관리를 설정하지 않은 프로젝트입니다: " + projectId);
		}
		if (!submit(projectId, true)) {
			throw ApiException.conflict("이미 소스를 받고 있습니다: " + projectId);
		}
	}

	/** 받을 때가 된 프로젝트를 모두 대기열에 넣습니다. ScmScheduler 가 부릅니다. */
	public void submitDue() {
		for (String projectId : projectDao.selectDueScmProjectIds()) {
			submit(projectId, false);
		}
	}

	/** @return 이미 받고 있어서(또는 대기 중이라서) 넣지 않았으면 false */
	private boolean submit(final String projectId, final boolean manual) {
		if (!projectDao.markScmRunning(projectId)) {
			return false;
		}
		executor.execute(new Runnable() {
			@Override
			public void run() {
				sync(projectId, manual);
			}
		});
		return true;
	}

	private void sync(String projectId, boolean manual) {
		String cron = null;
		try {
			Map<String, Object> project = projectService.getProject(projectId);
			cron = (String) project.get("scmCron");
			String type = (String) project.get("scmType");
			if (type == null) {
				projectDao.finishScm(projectId, "OK", null, null, null);
				return;
			}
			String revision = update(projectId, project, type);
			if (revision == null) {
				waitAndRetry(projectId, "이 폴더를 분석하고 있어서 소스를 받지 않았습니다. 5분 뒤에 다시 봅니다.");
				return;
			}
			analyze(projectId, project, revision, manual, ScmSettings.nextRun(cron));
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (ScmException e) {
			fail(projectId, e.getMessage(), cron);
		} catch (Throwable t) {
			error("형상관리 동기화 실패: projectId=" + projectId + "\n" + ErrorText.stackTraceOf(t));
			fail(projectId, ErrorText.summaryOf(t), cron);
		}
	}

	/**
	 * @return 이 폴더의 최신 커밋. 분석이 폴더를 쓰고 있어서 받지 않았으면 null
	 */
	private String update(String projectId, Map<String, Object> project, String type) throws ScmException, InterruptedException {
		File source = new File(String.valueOf(project.get("localPath")));
		ScmClient client = new ScmClient(timeoutMinutes() * 60L);
		File root = client.workRoot(type, source);
		if (!analysisService.beginSourceUpdate(root)) {
			return null;
		}
		try {
			String username = (String) project.get("scmUsername");
			String enc = username == null ? null : projectDao.selectScmPasswordEnc(projectId);
			return client.update(type, source, (String) project.get("repository"), (String) project.get("branch")
					, username, enc == null ? null : EncUtil.decrypt(enc));
		} finally {
			analysisService.endSourceUpdate(root);
		}
	}

	private void analyze(String projectId, Map<String, Object> project, String revision, boolean manual, Date nextAt) {
		Map<String, Object> existing = revisionDao.selectRevisionByLabel(projectId, revision);
		Object status = existing == null ? null : existing.get("status");
		if (!manual && revision.equals(project.get("scmRevision"))) {
			if ("FAILED".equals(status) || "CREATED".equals(status)) {
				projectDao.finishScm(projectId, "FAILED", "커밋 " + revision + " 의 분석이 끝나지 못했습니다. [지금 받아서 분석]을 누르면 이어서 분석합니다.", null, nextAt);
			} else {
				projectDao.finishScm(projectId, "OK", "새 커밋이 없습니다 (" + revision + ").", null, nextAt);
			}
			return;
		}
		if ("READY".equals(status)) {
			projectDao.finishScm(projectId, "OK", "새 커밋이 없습니다 (" + revision + ").", revision, nextAt);
			return;
		}
		try {
			// 처음 보는 커밋이면 증분 분석, 끝나지 못한 리비전이면 이어서 분석
			Map<String, Object> started = analysisService.startAnalysis(projectId, revision, null, existing == null, null);
			projectDao.finishScm(projectId, "OK", "커밋 " + revision + " 의 분석을 시작했습니다 (" + started.get("analysisId") + ").", revision, nextAt);
		} catch (ApiException e) {
			if (e.getStatus() == HttpStatus.CONFLICT || e.getStatus() == HttpStatus.SERVICE_UNAVAILABLE) {
				waitAndRetry(projectId, "새 커밋 " + revision + " 을 받았지만 지금은 분석을 시작할 수 없습니다. 5분 뒤에 다시 봅니다. (" + e.getMessage() + ")");
			} else {
				throw e;
			}
		}
	}

	private void waitAndRetry(String projectId, String message) {
		projectDao.finishScm(projectId, "WAITING", message, null, new Date(System.currentTimeMillis() + WAIT_MILLIS));
	}

	private void fail(String projectId, String message, String cron) {
		try {
			warn("형상관리에서 받지 못했습니다: projectId=" + projectId + ", " + message);
			projectDao.finishScm(projectId, "FAILED", message, null, ScmSettings.nextRun(cron));
		} catch (Throwable t) {
			error("형상관리 결과를 기록하지 못했습니다: projectId=" + projectId + "\n" + ErrorText.stackTraceOf(t));
		}
	}

	private long timeoutMinutes() {
		String value = configProperty.getProperty("dstone.knowledge.scm.timeout-minutes");
		return value == null || value.trim().length() == 0 ? 30L : Long.parseLong(value.trim());
	}

	@PreDestroy
	public void shutdown() {
		executor.shutdownNow();
	}
}
