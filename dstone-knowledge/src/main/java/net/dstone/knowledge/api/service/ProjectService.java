package net.dstone.knowledge.api.service;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import net.dstone.common.core.BaseObject;
import net.dstone.knowledge.api.dao.ProjectDao;
import net.dstone.knowledge.common.exception.ApiException;
import net.dstone.knowledge.analysis.pass08.semantic.rule.RuleException;
import net.dstone.knowledge.analysis.pass08.semantic.rule.RuleFiles;
import net.dstone.knowledge.scm.ScmSettings;

/**
 * <pre>
 * 분석 대상 프로젝트를 등록하고 조회합니다.
 * </pre>
 */
@Service
public class ProjectService extends BaseObject {

	@Autowired
	private ProjectDao projectDao;

	@Autowired
	private RuleFiles ruleFiles;

	@Autowired
	private ProjectDbService projectDbService;

	@Autowired
	private ScmSettings scmSettings;

	/**
	 * <pre>
	 * 프로젝트를 등록합니다. 같은 projectId가 이미 있으면 내용을 고칩니다.
	 *
	 * 소스는 이 서버가 직접 읽을 수 있는 로컬 폴더여야 합니다(localPath). 형상관리 저장소 주소를 적은 프로젝트만 폴더가 아직 없어도 됩니다.
	 * ruleSets 에는 빌려 쓸 다른 프로젝트의 규칙(conf/rules/projects 아래 폴더 이름 hi-japan, 또는 파일 hi-japan/backend)을 적습니다.
	 * scm(선택)을 보내면 형상관리 설정을 통째로 바꿉니다(ScmSettings). 보내지 않으면 저장된 설정을 건드리지 않습니다.
	 * dbConnections(선택, 목록)를 보내면 DB 접속 정보를 통째로 바꿉니다. 보내지 않으면 저장된 접속 정보를 건드리지 않습니다.
	 * </pre>
	 */
	public Map<String, Object> saveProject(Map<String, Object> request) {
		String projectId = text(request, "projectId");
		String localPath = text(request, "localPath");
		if (projectId == null) {
			throw ApiException.badRequest("projectId는 필수입니다.");
		}
		// URL 경로에 그대로 들어가는 값이라 쓸 수 있는 글자를 제한한다.
		if (!projectId.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,99}")) {
			throw ApiException.badRequest("projectId는 영문/숫자로 시작하고 영문, 숫자, '.', '_', '-'만 쓸 수 있습니다(100자 이내).");
		}
		if (localPath == null) {
			throw ApiException.badRequest("localPath(소스가 있는 폴더 경로)는 필수입니다.");
		}
		// 형상관리 설정도 잘못됐으면 프로젝트를 저장하지 않도록 먼저 확인한다
		boolean withScm = request.containsKey("scm");
		Map<String, Object> scm = withScm ? scmSettings.check(projectId, request.get("scm")) : null;
		File source = new File(localPath);
		if (!source.isDirectory()) {
			// 저장소 주소를 적었으면 폴더는 아직 없어도 된다. 처음 받을 때 만든다.
			boolean willClone = scm != null && scm.get("type") != null && scm.get("url") != null && !source.exists() && source.isAbsolute();
			if (!willClone) {
				throw ApiException.badRequest("localPath가 없거나 폴더가 아닙니다: " + localPath);
			}
		}

		// DB 접속 정보가 잘못됐으면 프로젝트도 저장하지 않도록 먼저 확인한다
		boolean withDb = request.containsKey("dbConnections");
		List<Map<String, Object>> dbConnections = withDb ? projectDbService.check(request.get("dbConnections")) : null;

		Map<String, Object> project = new HashMap<String, Object>();
		project.put("projectId", projectId);
		String projectName = text(request, "projectName");
		project.put("projectName", projectName == null ? projectId : projectName);
		project.put("localPath", localPath);
		project.put("rootPackages", text(request, "rootPackages"));
		project.put("javaVersion", text(request, "javaVersion"));
		project.put("sourceEncoding", text(request, "sourceEncoding"));
		project.put("classpath", text(request, "classpath"));
		project.put("ruleSets", ruleSets(request == null ? null : request.get("ruleSets")));
		project.put("description", text(request, "description"));
		projectDao.upsertProject(project);
		if (withDb) {
			projectDbService.replace(projectId, dbConnections);
		}
		if (withScm) {
			projectDao.updateScm(scm);
		}
		return getProject(projectId);
	}

	public List<Map<String, Object>> getProjectList() {
		return projectDao.selectProjectList();
	}

	/** 프로젝트를 조회합니다. DB 접속 정보(비밀번호는 ****)를 dbConnections 로 붙입니다. 없으면 404 예외를 던집니다. */
	public Map<String, Object> getProject(String projectId) {
		Map<String, Object> project = projectDao.selectProject(projectId);
		if (project == null) {
			throw ApiException.notFound("등록되지 않은 프로젝트입니다: " + projectId);
		}
		project.put("dbConnections", projectDbService.list(projectId));
		return project;
	}

	/**
	 * <pre>
	 * 빌려 쓸 다른 프로젝트의 규칙 이름을 확인하고 "a,b" 모양으로 돌려줍니다. 비었으면 null.
	 * "a, b" 글자로 받아도, ["a", "b"] 목록으로 받아도 됩니다. conf/rules/projects 에 없는 이름이면 400 입니다.
	 * </pre>
	 */
	private String ruleSets(Object value) {
		Object text = value instanceof List ? join((List<?>) value) : value;
		List<String> names = RuleFiles.borrowNames(text);
		if (names.isEmpty()) {
			return null;
		}
		try {
			ruleFiles.checkBorrowNames(join(names));
		} catch (RuleException e) {
			throw ApiException.badRequest(e.getMessage());
		}
		return join(names);
	}

	/** 쉼표로 이어 붙입니다(앞뒤 공백 제거). */
	private String join(List<?> values) {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < values.size(); i++) {
			sb.append(i == 0 ? "" : ",").append(String.valueOf(values.get(i)).trim());
		}
		return sb.toString();
	}

	/** 요청 값 하나를 문자열로 꺼냅니다. 없거나 비어 있으면 null */
	private String text(Map<String, Object> request, String key) {
		Object value = request == null ? null : request.get(key);
		if (value == null) {
			return null;
		}
		String text = String.valueOf(value).trim();
		return text.length() == 0 ? null : text;
	}

}
