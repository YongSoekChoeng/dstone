package net.dstone.ai.support;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.dstone.ai.runtime.workflow.file.WorkFlowFileBackup;
import net.dstone.ai.runtime.workflow.file.WorkFlowFileBackupStore;

/**
 * <pre>
 * 테스트에서 DB 대신 쓰는 "쓰기 전 내용" 저장소입니다. 운영 SQL(ON CONFLICT DO NOTHING)과 같은 동작을 메모리로 구현했습니다.
 * </pre>
 */
public class InMemoryWorkFlowFileBackupStore extends WorkFlowFileBackupStore {

	private static final class Row {
		private WorkFlowFileBackup backup;
		private byte[] content;
	}

	private final Map<String, Row> rows = new LinkedHashMap<String, Row>();

	private static String key(String executionId, String stepId, int historyIndex, String path) {
		return executionId + "\n" + stepId + "\n" + historyIndex + "\n" + path;
	}

	@Override
	public synchronized void save(String executionId, WorkFlowFileBackup backup, byte[] content) {
		String key = key(executionId, backup.stepId(), backup.historyIndex(), backup.path());
		if (this.rows.containsKey(key)) {
			return;
		}
		Row row = new Row();
		Instant now = Instant.now();
		row.backup = new WorkFlowFileBackup(backup.stepId(), backup.historyIndex(), backup.path(), backup.beforeHash(), backup.skipReason(), null, now, now);
		row.content = content;
		this.rows.put(key, row);
	}

	@Override
	public synchronized void updateAfter(String executionId, String stepId, int historyIndex, String path, String afterHash) {
		Row row = this.rows.get(key(executionId, stepId, historyIndex, path));
		if (row != null) {
			WorkFlowFileBackup old = row.backup;
			row.backup = new WorkFlowFileBackup(old.stepId(), old.historyIndex(), old.path(), old.beforeHash(), old.skipReason(), afterHash, old.createdAt(), Instant.now());
		}
	}

	@Override
	public synchronized List<WorkFlowFileBackup> list(String executionId) {
		List<WorkFlowFileBackup> result = new ArrayList<WorkFlowFileBackup>();
		for (Map.Entry<String, Row> entry : this.rows.entrySet()) {
			if (entry.getKey().startsWith(executionId + "\n")) {
				result.add(entry.getValue().backup);
			}
		}
		return result;
	}

	@Override
	public synchronized byte[] content(String executionId, WorkFlowFileBackup backup) {
		Row row = this.rows.get(key(executionId, backup.stepId(), backup.historyIndex(), backup.path()));
		return row == null ? null : row.content;
	}

	@Override
	public synchronized void delete(String executionId, int fromIndex, List<String> paths) {
		List<String> remove = new ArrayList<String>();
		for (Map.Entry<String, Row> entry : this.rows.entrySet()) {
			WorkFlowFileBackup backup = entry.getValue().backup;
			if (entry.getKey().startsWith(executionId + "\n") && backup.historyIndex() >= fromIndex && paths.contains(backup.path())) {
				remove.add(entry.getKey());
			}
		}
		for (String key : remove) {
			this.rows.remove(key);
		}
	}

}
