package net.dstone.ai.common.consts;

import com.fasterxml.jackson.annotation.JsonCreator;

/**
 * <pre>
 * MCP 서버 접속을 누가 함께 쓰는지 정합니다(mcp/**.yml의 isolation).
 * </pre>
 */
public enum McpIsolation {

	/** 엔진 전체가 접속 하나를 함께 씁니다(기본값). */
	SHARED,
	/** Workflow 실행마다 접속(STDIO면 서버 프로세스)을 따로 둡니다. 브라우저처럼 화면 상태를 갖는 서버에 씁니다. */
	EXECUTION;

	/** YAML에는 소문자(shared, execution)로도 적을 수 있습니다. */
	@JsonCreator
	public static McpIsolation of(String value) {
		return McpIsolation.valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
	}

}
