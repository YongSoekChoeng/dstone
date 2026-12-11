package net.dstone.ai.support;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

import net.dstone.ai.runtime.definitionset.DefinitionSet;
import net.dstone.ai.runtime.definitionset.DefinitionSetStore;

/**
 * <pre>
 * 테스트에서 DB 대신 쓰는 정의 묶음 저장소입니다. 묶음을 메모리 맵에 둡니다.
 * 운영 저장소의 SQL(ON CONFLICT, JOIN)은 PostgreSQL 전용이라 같은 동작을 메모리로 다시 구현했습니다.
 * </pre>
 */
public class InMemoryDefinitionSetStore extends DefinitionSetStore {

	private final Map<String, Map<String, Object>> heads = new HashMap<String, Map<String, Object>>();
	private final Map<String, Map<String, String>> files = new HashMap<String, Map<String, String>>();
	private int saveCount;

	@Override
	public synchronized void save(DefinitionSet set, String createdBy) {
		this.saveCount++;
		if (this.heads.containsKey(set.id())) {
			return;
		}
		Map<String, Object> head = new LinkedHashMap<String, Object>();
		head.put("id", set.id());
		head.put("parentId", set.parentId());
		head.put("source", set.source());
		head.put("label", set.label());
		head.put("mcpHash", set.mcpHash());
		this.heads.put(set.id(), head);
		this.files.put(set.id(), new TreeMap<String, String>(set.files()));
	}

	@Override
	public synchronized boolean exists(String setId) {
		return this.heads.containsKey(setId);
	}

	@Override
	public synchronized int countFiles(String setId) {
		Map<String, String> found = this.files.get(setId);
		return found == null ? 0 : found.size();
	}

	@Override
	public synchronized Map<String, Object> selectSet(String setId) {
		return this.heads.get(setId);
	}

	@Override
	public synchronized Map<String, String> selectFiles(String setId) {
		Map<String, String> found = this.files.get(setId);
		return found == null ? new TreeMap<String, String>() : new TreeMap<String, String>(found);
	}

	/** 저장된 묶음 수(행 수) */
	public synchronized int setCount() {
		return this.heads.size();
	}

	/** save()를 부른 횟수(같은 묶음을 다시 저장하려 한 것도 센다) */
	public synchronized int saveCount() {
		return this.saveCount;
	}

}
