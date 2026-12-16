package net.dstone.knowledge.scm;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;
import net.dstone.common.config.ConfigProperty;
import net.dstone.common.core.BaseObject;
import net.dstone.knowledge.api.dao.ProjectDao;
import net.dstone.knowledge.common.util.ErrorText;

/**
 * <pre>
 * 1분마다 "소스를 받을 때가 된 프로젝트"(analysis_project.scm_next_at)를 찾아 ScmSyncService 에 맡깁니다.
 * 주기는 프로젝트마다 화면에서 정하므로, 이 클래스는 시계 노릇만 합니다.
 * dstone.knowledge.scm.scheduler.enabled: false 면 돌지 않습니다.
 * </pre>
 */
@Component
public class ScmScheduler extends BaseObject implements ApplicationListener<ApplicationReadyEvent> {

	@Autowired
	private ScmSyncService scmSyncService;

	@Autowired
	private ProjectDao projectDao;

	@Autowired
	private ConfigProperty configProperty;

	private ScheduledExecutorService timer;

	@Override
	public synchronized void onApplicationEvent(ApplicationReadyEvent event) {
		if (timer != null) {
			return;
		}
		try {
			projectDao.markInterruptedScm("소스를 받는 도중에 서버가 내려갔습니다.");
		} catch (Exception e) {
			// DB가 아직 준비되지 않았을 수 있다. 기동은 막지 않는다.
			warn("받다 만 형상관리 상태를 정리하지 못했습니다: " + ErrorText.summaryOf(e));
		}
		if ("false".equalsIgnoreCase(configProperty.getProperty("dstone.knowledge.scm.scheduler.enabled"))) {
			info("형상관리 주기 실행을 끈 채로 뜹니다.");
			return;
		}
		timer = Executors.newSingleThreadScheduledExecutor();
		timer.scheduleWithFixedDelay(new Runnable() {
			@Override
			public void run() {
				try {
					scmSyncService.submitDue();
				} catch (Throwable t) {
					// 예외를 밖으로 내면 다음 주기부터 아예 돌지 않는다
					warn("형상관리 주기 실행 확인에 실패했습니다: " + ErrorText.summaryOf(t));
				}
			}
		}, 1L, 1L, TimeUnit.MINUTES);
	}

	@PreDestroy
	public synchronized void shutdown() {
		if (timer != null) {
			timer.shutdownNow();
		}
	}
}
