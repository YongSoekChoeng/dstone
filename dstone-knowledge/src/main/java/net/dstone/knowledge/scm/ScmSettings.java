package net.dstone.knowledge.scm;

import java.time.ZonedDateTime;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

import net.dstone.common.utils.EncUtil;
import net.dstone.knowledge.api.dao.ProjectDao;
import net.dstone.knowledge.common.exception.ApiException;

/**
 * <pre>
 * 프로젝트의 형상관리 설정(요청의 scm)을 확인해서 저장할 모양으로 만듭니다.
 *
 *   {type: GIT|SVN, url?, branch?, username?, password?, cron?}
 *   - type 을 비우면 형상관리하지 않는 프로젝트가 됩니다. 나머지 값도 모두 지웁니다.
 *   - url: 소스 폴더에 이미 받아 둔 작업 폴더가 있으면 없어도 됩니다. 폴더가 비었을 때 여기서 받습니다.
 *   - password: 비워 두면 저장된 비밀번호를 그대로 씁니다. 다만 주소가 바뀌면 다시 받아야 합니다(옛 비밀번호를 새 서버로 보내지 않도록).
 *   - cron: Spring cron(초 분 시 일 월 요일). 비워 두면 자동으로 받지 않습니다.
 * </pre>
 */
@Component
public class ScmSettings {

	public static final String GIT = "GIT";
	public static final String SVN = "SVN";

	@Autowired
	private ProjectDao projectDao;

	/**
	 * <pre>
	 * 요청의 scm 값을 확인합니다. 잘못됐으면 400 입니다.
	 * </pre>
	 *
	 * @return ProjectDao.updateScm 에 그대로 넘길 값
	 */
	public Map<String, Object> check(String projectId, Object value) {
		if (value != null && !(value instanceof Map)) {
			throw ApiException.badRequest("scm은 {type, url, ...} 모양이어야 합니다.");
		}
		Map<?, ?> request = value == null ? new HashMap<Object, Object>() : (Map<?, ?>) value;
		Map<String, Object> scm = new HashMap<String, Object>();
		scm.put("projectId", projectId);
		String type = text(request, "type");
		if (type == null || "NONE".equals(type)) {
			scm.put("reset", Boolean.TRUE);
			return scm;
		}
		if (!GIT.equals(type) && !SVN.equals(type)) {
			throw ApiException.badRequest("형상관리 종류는 GIT 또는 SVN 입니다: " + type);
		}
		String url = text(request, "url");
		if (url != null) {
			checkUrl(url);
		}
		String branch = GIT.equals(type) ? text(request, "branch") : null;
		if (branch != null && (branch.startsWith("-") || !branch.matches("[^\\s~^:?*\\[\\\\]{1,200}"))) {
			throw ApiException.badRequest("브랜치 이름에 쓸 수 없는 글자가 있습니다: " + branch);
		}
		String cron = text(request, "cron");
		if (cron != null && (!CronExpression.isValidExpression(cron) || nextRun(cron) == null)) {
			throw ApiException.badRequest("주기(cron)가 올바르지 않습니다. 초 분 시 일 월 요일 순서로 적습니다(예: 0 0 2 * * *): " + cron);
		}

		Map<String, Object> saved = projectDao.selectProject(projectId);
		boolean sameTarget = saved != null && type.equals(saved.get("scmType")) && same(url, saved.get("repository"));
		String username = text(request, "username");
		String password = request.get("password") == null ? "" : String.valueOf(request.get("password"));
		String passwordEnc = null;
		if (username != null) {
			if (password.length() > 0) {
				passwordEnc = EncUtil.encrypt(password);
			} else {
				passwordEnc = saved == null ? null : projectDao.selectScmPasswordEnc(projectId);
				if (passwordEnc != null && !sameTarget) {
					throw ApiException.badRequest("저장소 종류나 주소를 바꿀 때는 형상관리 비밀번호를 다시 입력하세요.");
				}
			}
		}
		scm.put("type", type);
		scm.put("url", url);
		scm.put("branch", branch);
		scm.put("username", username);
		scm.put("passwordEnc", passwordEnc);
		scm.put("cron", cron);
		scm.put("nextAt", cron == null ? null : nextRun(cron));
		// 다른 저장소나 브랜치를 보게 됐으면 "마지막으로 분석한 커밋"은 뜻이 없다
		scm.put("reset", Boolean.valueOf(!sameTarget || !same(branch, saved.get("branch"))));
		return scm;
	}

	/** cron 의 다음 실행 시각. cron 이 없거나 다음 시각이 없으면 null */
	public static Date nextRun(String cron) {
		if (cron == null || cron.length() == 0) {
			return null;
		}
		ZonedDateTime next = CronExpression.parse(cron).next(ZonedDateTime.now());
		return next == null ? null : Date.from(next.toInstant());
	}

	private void checkUrl(String url) {
		if (url.startsWith("-") || url.matches(".*\\s.*") || url.contains("::")) {
			throw ApiException.badRequest("저장소 주소의 모양이 올바르지 않습니다.");
		}
		// https://계정:토큰@서버/... 처럼 적으면 비밀번호가 평문으로 저장되고 화면에도 보인다
		if (url.matches("(?i)^[a-z][a-z0-9+.-]*://[^/@]*:[^/@]*@.*") || url.matches("(?i)^https?://[^/@]*@.*")) {
			throw ApiException.badRequest("저장소 주소에는 계정이나 토큰을 넣지 말고 형상관리 계정·비밀번호 칸에 적으세요.");
		}
	}

	private boolean same(Object a, Object b) {
		return a == null ? b == null : a.equals(b);
	}

	private String text(Map<?, ?> request, String key) {
		Object value = request.get(key);
		if (value == null) {
			return null;
		}
		String text = String.valueOf(value).trim();
		return text.length() == 0 ? null : text;
	}
}
