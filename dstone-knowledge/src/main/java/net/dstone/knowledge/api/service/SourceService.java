package net.dstone.knowledge.api.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import net.dstone.common.core.BaseObject;
import net.dstone.knowledge.analysis.common.EncodingDetector;
import net.dstone.knowledge.api.dao.RelationDao;
import net.dstone.knowledge.common.exception.ApiException;
import net.dstone.knowledge.common.util.ErrorText;
import net.dstone.knowledge.common.util.HashText;

/**
 * <pre>
 * 분석한 파일의 원문을 돌려줍니다. 다른 서버(dstone-ai-engine)가 소스 폴더를 몰라도 본뜰 코드를 읽게 하려는 것입니다.
 *
 * 원문은 DB에 따로 저장하지 않습니다. 분석할 때 읽은 프로젝트 폴더(localPath)에서 그대로 읽습니다.
 *   - 그 리비전에 있는 파일만 읽습니다(경로로 찾으므로 프로젝트 폴더 밖은 닿지 않고, 한 번 더 폴더 안인지 확인합니다).
 *   - 분석한 뒤에 파일이 바뀌었으면(checksum 이 다르면) 그래도 읽되 changed = true 로 알립니다(줄 번호가 어긋날 수 있습니다).
 *   - 못 읽으면 예외 대신 available = false 와 까닭을 돌려줍니다.
 * </pre>
 */
@Service
public class SourceService extends BaseObject {

	/** 이보다 큰 파일은 읽지 않는다 */
	private static final long MAX_SOURCE_BYTES = 5L * 1024 * 1024;

	/** 한 번에 돌려주는 최대 줄 수 */
	private static final int MAX_LINES = 3000;

	@Autowired
	private RelationDao relationDao;

	@Autowired
	private EncodingDetector encodingDetector;

	/**
	 * @param path 프로젝트 루트 기준 상대 경로(analysis_file.path)
	 * @param from 시작 줄(1부터). 0 이하이면 1
	 * @param to   끝 줄. 0 이하이면 끝까지(최대 MAX_LINES 줄)
	 */
	public Map<String, Object> getSource(long revisionId, String path, int from, int to) {
		if (path == null || path.trim().length() == 0) {
			throw ApiException.badRequest("path 를 주십시오.");
		}
		Map<String, Object> file = relationDao.selectSourceFileByPath(revisionId, path.trim());
		if (file == null) {
			throw ApiException.notFound("이 리비전에 없는 파일입니다: " + path);
		}
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("path", file.get("path"));
		String localPath = (String) file.get("localPath");
		byte[] bytes;
		try {
			if (localPath == null || localPath.trim().length() == 0) {
				throw new IllegalStateException("프로젝트 폴더가 등록되어 있지 않습니다.");
			}
			Path root = Paths.get(localPath).toRealPath();
			Path source = root.resolve((String) file.get("path")).normalize();
			if (!source.startsWith(root) || !Files.isRegularFile(source)) {
				throw new IllegalStateException("프로젝트 폴더에 파일이 없습니다.");
			}
			if (Files.size(source) > MAX_SOURCE_BYTES) {
				throw new IllegalStateException("파일이 너무 커서 읽지 않습니다.");
			}
			bytes = Files.readAllBytes(source);
		} catch (Exception e) {
			result.put("available", Boolean.FALSE);
			result.put("message", "소스를 읽지 못했습니다. " + ErrorText.summaryOf(e));
			return result;
		}
		boolean changed = file.get("checksum") != null && !HashText.sha256(bytes).equals(file.get("checksum"));
		String[] lines = encodingDetector.decode(bytes, (String) file.get("encoding")).split("\\r?\\n", -1);
		int start = Math.max(1, from);
		int end = to <= 0 ? lines.length : Math.min(to, lines.length);
		boolean cut = false;
		if (end - start + 1 > MAX_LINES) {
			end = start + MAX_LINES - 1;
			cut = true;
		}
		StringBuilder text = new StringBuilder();
		for (int no = start; no <= end; no++) {
			text.append(lines[no - 1]).append('\n');
		}
		result.put("available", Boolean.TRUE);
		result.put("changed", Boolean.valueOf(changed));
		result.put("lineCount", Integer.valueOf(lines.length));
		result.put("from", Integer.valueOf(start));
		result.put("to", Integer.valueOf(end));
		result.put("cut", Boolean.valueOf(cut));
		if (changed) {
			result.put("message", "분석한 뒤에 파일이 바뀌어 줄 번호가 어긋날 수 있습니다.");
		}
		result.put("text", text.toString());
		return result;
	}
}
