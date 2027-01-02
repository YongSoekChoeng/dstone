package net.dstone.ai.sm.chat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;

import net.dstone.ai.common.exception.KnowledgeCallException;
import net.dstone.ai.common.knowledge.KnowledgeClient;
import net.dstone.ai.sm.request.SmContent;
import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * 현업의 말과 가까운 지금 화면의 소스를 dstone-knowledge에서 찾습니다.
 * 도우미가 소스를 보지 못하면 실제로 없는 칸을 짐작해 그립니다(2027-01-02).
 * AI가 찾게 하면 부르는 횟수가 늘어, 서버가 한 번 찾아 넘깁니다. 어느 화면이 맞는지는 도우미가 내용을 보고 고릅니다.
 * </pre>
 */
@Component
public class SmScreenSources extends BaseObject {

	/** 도우미에게 넘기는 화면 수. 현업의 말로 찾으면 맞는 화면이 첫째가 아닐 때가 있어 몇 개를 함께 넘깁니다 */
	private static final int MAX_SCREENS = 4;
	/** 조각으로 찾으므로 한 화면이 여러 번 나옵니다 */
	private static final int SEARCH_COUNT = 10;
	private static final int MAX_QUERY = 500;
	private static final int MAX_SCREEN_CHARS = 8000;
	private static final int MAX_TOTAL_CHARS = 20000;

	@Autowired
	private KnowledgeClient knowledgeClient;

	/**
	 * @param known 앞에서 그림의 바탕으로 삼은 화면. 먼저 담습니다
	 * @param query 찾을 말. 비어 있으면 찾지 않고 known만 담습니다
	 * @return 화면마다 {path, content}. 분석하지 않은 시스템이거나 서버에 닿지 못하면 빈 목록입니다
	 */
	public List<Map<String, Object>> find(String projectId, List<String> known, String query) {
		List<Map<String, Object>> screens = new ArrayList<Map<String, Object>>();
		try {
			Set<String> paths = new LinkedHashSet<String>(known);
			if (!query.isBlank()) {
				this.search(projectId, query, paths);
			}
			if (paths.isEmpty()) {
				return screens;
			}
			long revision = this.knowledgeClient.latestRevision(projectId);
			int left = MAX_TOTAL_CHARS;
			for (String path : paths) {
				if (screens.size() >= MAX_SCREENS || left <= 0) {
					break;
				}
				String content = SmContent.cut(this.sourceOf(revision, path), Math.min(MAX_SCREEN_CHARS, left));
				if (content.isBlank()) {
					continue;
				}
				left -= content.length();
				Map<String, Object> screen = new LinkedHashMap<String, Object>();
				screen.put("path", path);
				screen.put("content", content);
				screens.add(screen);
			}
		} catch (KnowledgeCallException e) {
			this.info("지금 화면의 소스를 찾지 못했습니다: " + e.getMessage());
		}
		return screens;
	}

	private void search(String projectId, String query, Set<String> paths) throws KnowledgeCallException {
		Map<String, Object> body = new LinkedHashMap<String, Object>();
		body.put("query", SmContent.cut(query, MAX_QUERY));
		body.put("projectId", projectId);
		body.put("docTypes", List.of("VIEW"));
		body.put("topK", Integer.valueOf(SEARCH_COUNT));
		for (JsonNode hit : this.knowledgeClient.post("/api/search", body).path("hits")) {
			if (!hit.path("path").asText("").isEmpty()) {
				paths.add(hit.path("path").asText());
			}
		}
	}

	private String sourceOf(long revision, String path) {
		try {
			return this.knowledgeClient.get("/api/revisions/" + revision + "/source", Map.of("path", path)).path("text").asText("");
		} catch (KnowledgeCallException e) {
			// 그사이 지워진 화면 하나 때문에 나머지를 버리지 않습니다
			return "";
		}
	}

}
