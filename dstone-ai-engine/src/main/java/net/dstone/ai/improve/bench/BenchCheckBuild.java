package net.dstone.ai.improve.bench;

import java.io.File;
import java.io.IOException;
import java.util.Set;

import net.dstone.ai.common.project.FrontendBuild;
import net.dstone.ai.improve.bench.check.CheckBuild;
import net.dstone.ai.improve.bench.check.CheckError;

/**
 * <pre>
 * FRONTEND_BUILD 확인 항목이 쓰는 CheckBuild입니다. 기준 리비전 소스에 개발 결과(overlay)를 얹어 화면을 빌드합니다
 * (FrontendBuildTool과 같은 FrontendBuild를 씁니다). 화면 빌드 설정이 없는 프로젝트는 확인할 수 없으므로 CheckError입니다.
 * </pre>
 */
public class BenchCheckBuild implements CheckBuild {

	/** 화면 빌드 한 번의 최대 초 */
	private static final long TIMEOUT_SECONDS = 600L;

	private final File sourceRoot;
	private final File overlay;
	private final Set<String> deleted;
	private final File workDir;

	/**
	 * @param sourceRoot 기준 리비전 소스 루트
	 * @param overlay    개발 결과 폴더(없으면 null: 기준 리비전 그대로 빌드)
	 * @param deleted    삭제 목록(원본 루트 기준 상대경로)
	 * @param workDir    빌드 작업 폴더
	 */
	public BenchCheckBuild(File sourceRoot, File overlay, Set<String> deleted, File workDir) {
		this.sourceRoot = sourceRoot;
		this.overlay = overlay;
		this.deleted = deleted;
		this.workDir = workDir;
	}

	@Override
	public Outcome build() {
		try {
			FrontendBuild.Settings settings = FrontendBuild.settingsOf(this.sourceRoot.getParentFile());
			if (settings == null) {
				throw new CheckError("화면 빌드 설정이 없는 프로젝트입니다(프로젝트관리의 화면 폴더를 넣고 [Build]를 다시 하세요).");
			}
			File over = this.overlay == null ? new File(this.workDir, "no-overlay") : this.overlay;
			FrontendBuild.Outcome outcome = FrontendBuild.buildOverlay(this.sourceRoot, settings, over, this.deleted, new File(this.workDir, "front"), TIMEOUT_SECONDS);
			// 화면 파일을 바꾸지 않았으면 화면은 기준 리비전 그대로다(기준 리비전은 [Build]에서 빌드됐다). 백엔드만 고친 결과가 여기에 온다
			if (FrontendBuild.OK.equals(outcome.status) || FrontendBuild.SKIPPED.equals(outcome.status)) {
				return new Outcome(true, outcome.message);
			}
			if (FrontendBuild.FAILED.equals(outcome.status)) {
				return new Outcome(false, outcome.message);
			}
			throw new CheckError("화면 빌드를 확인하지 못했습니다: " + outcome.message);
		} catch (IOException e) {
			throw new CheckError("화면 빌드를 확인하지 못했습니다: " + e.getMessage());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new CheckError("화면 빌드가 중단됐습니다.");
		}
	}

}
