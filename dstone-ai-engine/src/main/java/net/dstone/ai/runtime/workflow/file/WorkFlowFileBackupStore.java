package net.dstone.ai.runtime.workflow.file;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Repository;

import net.dstone.ai.common.biz.BaseDao;

/**
 * <pre>
 * AI_WORKFLOW_EXECUTION_FILE_BACKUP(step이 쓰기 전의 파일 내용)의 저장과 조회를 맡는 Dao입니다.
 * SQL은 resources/sqlmap/workflow/WorkFlowFileBackupDao.xml에 있습니다.
 *
 * 한 행의 키는 (실행, step, 기록 위치, 경로)입니다. 같은 step이 같은 파일을 여러 번 써도 처음 담은 내용이 남습니다.
 * 같은 step이 다시 돌면(루프, 되감기) 기록 위치가 달라져 그 회차의 처음 내용을 따로 담습니다.
 * </pre>
 */
@Repository
public class WorkFlowFileBackupStore extends BaseDao {

	private static final String NS = "net.dstone.ai.runtime.workflow.file.WorkFlowFileBackupStore.";

	/**
	 * 쓰기 전 내용을 담습니다. 같은 키의 행이 이미 있으면 그대로 둡니다(처음 것만 남김).
	 *
	 * @param executionId 실행 id
	 * @param backup      담을 값(afterHash와 시각 칸은 여기서 쓰지 않습니다)
	 * @param content     쓰기 전 내용(없던 파일이거나 담지 못했으면 null)
	 */
	public void save(String executionId, WorkFlowFileBackup backup, byte[] content) {
		Map<String, Object> param = this.key(executionId, backup.stepId(), backup.historyIndex(), backup.path());
		param.put("beforeHash", backup.beforeHash());
		param.put("content", content);
		param.put("skipReason", backup.skipReason());
		param.put("at", Timestamp.from(Instant.now()));
		this.sqlSessionCommon.insert(NS + "insertBackup", param);
	}

	/** 이 step이 쓴 뒤의 해시를 적습니다. */
	public void updateAfter(String executionId, String stepId, int historyIndex, String path, String afterHash) {
		Map<String, Object> param = this.key(executionId, stepId, historyIndex, path);
		param.put("afterHash", afterHash);
		param.put("at", Timestamp.from(Instant.now()));
		this.sqlSessionCommon.update(NS + "updateAfter", param);
	}

	/** 실행 한 건의 기록 전부를 돌려줍니다(내용은 빼고). */
	public List<WorkFlowFileBackup> list(String executionId) {
		List<Map<String, Object>> rows = this.sqlSessionCommon.selectList(NS + "selectBackupList", executionId);
		List<WorkFlowFileBackup> backups = new ArrayList<WorkFlowFileBackup>(rows.size());
		for (Map<String, Object> row : rows) {
			backups.add(new WorkFlowFileBackup(
				(String) row.get("stepId"),
				((Number) row.get("historyIndex")).intValue(),
				(String) row.get("filePath"),
				(String) row.get("beforeHash"),
				(String) row.get("skipReason"),
				(String) row.get("afterHash"),
				this.toInstant(row.get("createdAt")),
				this.toInstant(row.get("updatedAt"))));
		}
		return backups;
	}

	/** 담아 둔 쓰기 전 내용을 꺼냅니다(없으면 null). */
	public byte[] content(String executionId, WorkFlowFileBackup backup) {
		Map<String, Object> row = this.sqlSessionCommon.selectOne(NS + "selectContent",
			this.key(executionId, backup.stepId(), backup.historyIndex(), backup.path()));
		return row == null ? null : (byte[]) row.get("content");
	}

	/**
	 * 되돌린 파일의 구간 기록을 지웁니다.
	 *
	 * @param executionId 실행 id
	 * @param fromIndex   이 기록 위치부터 지웁니다
	 * @param paths       지울 파일 경로(비어 있으면 아무것도 하지 않습니다)
	 */
	public void delete(String executionId, int fromIndex, List<String> paths) {
		if (paths == null || paths.isEmpty()) {
			return;
		}
		Map<String, Object> param = new HashMap<String, Object>();
		param.put("executionId", executionId);
		param.put("fromIndex", Integer.valueOf(fromIndex));
		param.put("paths", paths);
		this.sqlSessionCommon.delete(NS + "deleteBackups", param);
	}

	private Map<String, Object> key(String executionId, String stepId, int historyIndex, String path) {
		Map<String, Object> param = new HashMap<String, Object>();
		param.put("executionId", executionId);
		param.put("stepId", stepId);
		param.put("historyIndex", Integer.valueOf(historyIndex));
		param.put("filePath", path);
		return param;
	}

	/** DB에서 읽은 시각(TIMESTAMPTZ)을 Instant로 바꿉니다. */
	private Instant toInstant(Object value) {
		if (value == null) {
			return null;
		}
		if (value instanceof Date) {
			return ((Date) value).toInstant();
		}
		if (value instanceof OffsetDateTime) {
			return ((OffsetDateTime) value).toInstant();
		}
		throw new IllegalStateException("시각으로 읽을 수 없는 값입니다: " + value.getClass().getName());
	}

}
