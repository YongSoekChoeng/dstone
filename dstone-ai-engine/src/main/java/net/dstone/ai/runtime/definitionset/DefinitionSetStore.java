package net.dstone.ai.runtime.definitionset;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Repository;

import net.dstone.ai.common.biz.BaseDao;

/**
 * <pre>
 * 정의 묶음(AI_DEFINITION_SET, AI_DEFINITION_SET_FILE, AI_DEFINITION_TEXT)의 저장과 조회를 맡는 Dao입니다.
 * SQL은 resources/sqlmap/definitionset/DefinitionSetDao.xml에 있습니다.
 *
 * ## 테이블정의
 *  <b>(AI_DEFINITION_TEXT - 정의 파일 내용, 해시로 한 번만 저장)</b>
 *     TEXT_HASH      내용의 SHA-256(KEY)
 *     TEXT           내용
 *  <b>(AI_DEFINITION_SET - 정의 묶음)</b>
 *     SET_ID         묶음 id(KEY)
 *     PARENT_SET_ID  만들기 직전의 현재 묶음
 *     SOURCE         BOOT/RELOAD/DESIGNER/LEARNING/CANDIDATE/ROLLBACK
 *     LABEL          사람이 읽을 설명
 *     MCP_HASH       MCP 정의 해시
 *  <b>(AI_DEFINITION_SET_FILE - 묶음에 든 파일)</b>
 *     SET_ID, PATH(KEY)   TEXT_HASH 파일 내용의 해시
 * </pre>
 */
@Repository
public class DefinitionSetStore extends BaseDao {

	private static final String NS = "net.dstone.ai.runtime.definitionset.DefinitionSetStore.";

	/** 한 번에 넣는 행 수(쿼리 파라미터 한도를 넘지 않게 나눕니다). */
	private static final int CHUNK = 100;

	/**
	 * <pre>
	 * 묶음을 저장합니다. 이미 같은 id의 묶음이 파일까지 다 들어 있으면 아무것도 하지 않습니다.
	 * 순서는 내용 → 묶음 → 파일입니다. 도중에 끊기면 파일 수가 모자라므로 다음에 다시 채웁니다.
	 * </pre>
	 *
	 * @param set 저장할 묶음
	 * @param createdBy 만든 사람(없으면 null)
	 */
	public void save(DefinitionSet set, String createdBy) {
		if (this.countFiles(set.id()) == set.files().size() && this.exists(set.id())) {
			return;
		}
		List<Map<String, Object>> texts = new ArrayList<Map<String, Object>>();
		List<Map<String, Object>> files = new ArrayList<Map<String, Object>>();
		for (Map.Entry<String, String> entry : set.files().entrySet()) {
			String hash = DefinitionSets.sha256(entry.getValue());
			Map<String, Object> text = new HashMap<String, Object>();
			text.put("textHash", hash);
			text.put("text", entry.getValue());
			texts.add(text);
			Map<String, Object> file = new HashMap<String, Object>();
			file.put("setId", set.id());
			file.put("path", entry.getKey());
			file.put("textHash", hash);
			files.add(file);
		}
		for (int from = 0; from < texts.size(); from += CHUNK) {
			Map<String, Object> param = new HashMap<String, Object>();
			param.put("list", texts.subList(from, Math.min(texts.size(), from + CHUNK)));
			this.sqlSessionCommon.insert(NS + "insertTexts", param);
		}
		Map<String, Object> head = new HashMap<String, Object>();
		head.put("setId", set.id());
		head.put("parentSetId", set.parentId());
		head.put("source", set.source());
		head.put("label", set.label());
		head.put("mcpHash", set.mcpHash());
		head.put("createdBy", createdBy);
		this.sqlSessionCommon.insert(NS + "insertSet", head);
		for (int from = 0; from < files.size(); from += CHUNK) {
			Map<String, Object> param = new HashMap<String, Object>();
			param.put("list", files.subList(from, Math.min(files.size(), from + CHUNK)));
			this.sqlSessionCommon.insert(NS + "insertFiles", param);
		}
	}

	/** 묶음 행이 있는지 */
	public boolean exists(String setId) {
		Long count = this.sqlSessionCommon.selectOne(NS + "countSet", setId);
		return count != null && count.longValue() > 0;
	}

	/** 묶음에 들어 있는 파일 행 수 */
	public int countFiles(String setId) {
		Long count = this.sqlSessionCommon.selectOne(NS + "countFiles", setId);
		return count == null ? 0 : count.intValue();
	}

	/**
	 * 묶음 머리 정보를 읽습니다(id, parentId, source, label, mcpHash). 없으면 null입니다.
	 *
	 * @param setId 묶음 id
	 */
	public Map<String, Object> selectSet(String setId) {
		return this.sqlSessionCommon.selectOne(NS + "selectSet", setId);
	}

	/**
	 * 묶음의 파일을 경로 순으로 읽습니다(경로 → 내용).
	 *
	 * @param setId 묶음 id
	 */
	public Map<String, String> selectFiles(String setId) {
		List<Map<String, Object>> rows = this.sqlSessionCommon.selectList(NS + "selectFiles", setId);
		Map<String, String> files = new LinkedHashMap<String, String>();
		for (Map<String, Object> row : rows) {
			files.put((String) row.get("path"), (String) row.get("text"));
		}
		return files;
	}

}
