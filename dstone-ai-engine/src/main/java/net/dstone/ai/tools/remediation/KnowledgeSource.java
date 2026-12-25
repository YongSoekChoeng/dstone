package net.dstone.ai.tools.remediation;

import java.io.IOException;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * <pre>
 * 분석 결과를 읽어 오는 곳입니다. 실제로는 dstone-knowledge의 REST API이고(FindingFactTool이 KnowledgeClient로 잇습니다),
 * 순수 클래스가 서버 없이 시험되도록 읽기 하나만 둡니다.
 * </pre>
 */
public interface KnowledgeSource {

	JsonNode get(String path, Map<String, String> params) throws IOException;

}
