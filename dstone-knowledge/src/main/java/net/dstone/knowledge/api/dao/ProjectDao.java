package net.dstone.knowledge.api.dao;

import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Repository;

import net.dstone.knowledge.common.biz.BaseDao;

/**
 * <pre>
 * 분석 대상 프로젝트(analysis_project)를 다루는 Dao입니다.
 * </pre>
 */
@Repository("projectDao")
public class ProjectDao extends BaseDao {

	private static final String NS = "net.dstone.knowledge.api.dao.ProjectDao.";

	/** 프로젝트를 등록합니다. 같은 ID가 이미 있으면 내용을 고칩니다. */
	public void upsertProject(Map<String, Object> project) {
		sqlSessionCommon.insert(NS + "upsertProject", project);
	}

	/** 프로젝트 하나. 없으면 null */
	public Map<String, Object> selectProject(String projectId) {
		return sqlSessionCommon.selectOne(NS + "selectProject", projectId);
	}

	/** 프로젝트 목록 */
	public List<Map<String, Object>> selectProjectList() {
		return sqlSessionCommon.selectList(NS + "selectProjectList");
	}

	/** 형상관리 설정을 바꿉니다. {projectId, type, url, branch, username, passwordEnc, cron, nextAt, reset} */
	public void updateScm(Map<String, Object> scm) {
		sqlSessionCommon.update(NS + "updateScm", scm);
	}

	/** 저장된 형상관리 비밀번호(암호문). 없으면 null */
	public String selectScmPasswordEnc(String projectId) {
		return sqlSessionCommon.selectOne(NS + "selectScmPasswordEnc", projectId);
	}

	/** 소스를 받을 때가 된 프로젝트들 */
	public List<String> selectDueScmProjectIds() {
		return sqlSessionCommon.selectList(NS + "selectDueScmProjectIds");
	}

	/** 받기 시작으로 표시합니다. 이미 받고 있거나 형상관리하지 않는 프로젝트면 false */
	public boolean markScmRunning(String projectId) {
		return sqlSessionCommon.update(NS + "markScmRunning", projectId) > 0;
	}

	/** 받은 결과를 적습니다. revision 이 null 이면 "분석을 시작시킨 커밋"은 그대로 둡니다. */
	public void finishScm(String projectId, String status, String message, String revision, Date nextAt) {
		Map<String, Object> param = new HashMap<String, Object>();
		param.put("projectId", projectId);
		param.put("status", status);
		param.put("message", message);
		param.put("revision", revision);
		param.put("nextAt", nextAt);
		sqlSessionCommon.update(NS + "finishScm", param);
	}

	/** 서버가 내려가면서 "받는 중"으로 남은 프로젝트를 실패로 바꿉니다. */
	public void markInterruptedScm(String message) {
		sqlSessionCommon.update(NS + "markInterruptedScm", message);
	}

	/** 분석이 대기 중이거나 돌고 있는 프로젝트의 소스 폴더들 */
	public List<String> selectActiveJobLocalPaths() {
		return sqlSessionCommon.selectList(NS + "selectActiveJobLocalPaths");
	}

}
