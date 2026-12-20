package net.dstone.ai.common.config;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.execution.ToolExecutionException;

import io.modelcontextprotocol.client.McpSyncClient;
import net.dstone.ai.common.consts.McpIsolation;
import net.dstone.ai.common.definition.mcp.McpServerDefinition;
import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.common.utils.LogUtil;

/**
 * <pre>
 * MCP 서버 하나의 접속들을 맡습니다.
 *
 * - 함께 쓰는 접속: 기동할 때 만들어 Tool 목록을 얻는 접속입니다. isolation이 shared인 서버와 Workflow 밖의 호출이 씁니다.
 * - 실행별 접속: isolation이 execution인 서버는 Workflow 실행이 처음 부를 때 접속을 새로 만들고, 실행이 루프를 벗어나면 닫습니다.
 *
 * 접속 하나에는 호출을 한 번에 하나씩만 보냅니다. 접속(STDIO면 프로세스의 표준 입출력 한 쌍)에 여러 스레드가 동시에 보내면
 * "Failed to enqueue message" 오류가 나기 때문입니다. 접속이 다르면 동시에 호출할 수 있습니다.
 * </pre>
 */
class McpServerSessions {

	/** 서버에 새로 접속하는 방법입니다. */
	interface Connector {
		/** 접속하고 초기화까지 마친 클라이언트를 돌려줍니다. */
		McpSyncClient connect(McpServerDefinition definition);
	}

	/** 접속 하나. 읽고 쓸 때는 이 객체를 잠급니다. */
	private static final class Session {
		private McpSyncClient client;
		private final Map<String, ToolCallback> tools = new HashMap<String, ToolCallback>();
		private boolean closed;
	}

	private final McpServerDefinition definition;
	private final Connector connector;
	private final Session shared = new Session();
	/** 실행 id → 그 실행의 접속 */
	private final Map<String, Session> executions = new ConcurrentHashMap<String, Session>();

	McpServerSessions(McpServerDefinition definition, Connector connector) {
		this.definition = definition;
		this.connector = connector;
	}

	/** 함께 쓰는 접속을 만들고, 서버가 내놓는 Tool 목록을 돌려줍니다. */
	List<ToolCallback> connectShared() {
		synchronized (this.shared) {
			this.open(this.shared);
			return new ArrayList<ToolCallback>(this.shared.tools.values());
		}
	}

	/**
	 * <pre>
	 * 부른 곳에 맞는 접속으로 Tool을 호출합니다.
	 * </pre>
	 *
	 * @param tool        함께 쓰는 접속에서 얻은 Tool(이름과 설명을 여기서 씁니다)
	 * @param toolInput   Tool 인자(JSON)
	 * @param toolContext 실행 id가 담긴 ToolContext. 없으면 null
	 */
	String call(ToolCallback tool, String toolInput, ToolContext toolContext) {
		return McpFileLinks.inline(this.dispatch(tool, toolInput, toolContext), this.definition.inlineFileLinks(), this.definition.workingDir());
	}

	private String dispatch(ToolCallback tool, String toolInput, ToolContext toolContext) {
		StepRef stepRef = StepRef.from(toolContext);
		if (this.definition.isolation() != McpIsolation.EXECUTION || stepRef == null) {
			synchronized (this.shared) {
				return invoke(this.shared.tools.get(tool.getToolDefinition().name()), toolInput, toolContext);
			}
		}
		String executionId = stepRef.executionId();
		while (true) {
			Session session = this.sessionOf(executionId);
			synchronized (session) {
				// 기다리는 사이에 닫힌 접속이면 새로 만듭니다.
				if (session.closed) {
					continue;
				}
				if (session.client == null) {
					try {
						this.open(session);
					} catch (RuntimeException e) {
						this.discard(executionId, session);
						throw new ToolExecutionException(tool.getToolDefinition(), e);
					}
					LogUtil.sysout("dstone-ai-engine mcp: [" + this.definition.id() + "] 실행 " + executionId + " 전용 접속을 열었습니다.");
				}
				try {
					return invoke(session.tools.get(tool.getToolDefinition().name()), toolInput, toolContext);
				} catch (RuntimeException e) {
					// Tool이 실패를 알린 것이면 접속은 그대로 둡니다. 서버가 응답하지 않으면 버려서 다음 호출이 새로 접속하게 합니다.
					if (!isAlive(session.client)) {
						LogUtil.sysout("dstone-ai-engine mcp: [" + this.definition.id() + "] 실행 " + executionId + " 전용 접속이 응답하지 않아 버립니다.");
						this.discard(executionId, session);
					}
					throw e;
				}
			}
		}
	}

	/** 이 실행의 전용 접속이 있으면 닫습니다. */
	void close(String executionId) {
		Session session = this.executions.remove(executionId);
		if (session == null) {
			return;
		}
		synchronized (session) {
			this.shutdown(session);
		}
		LogUtil.sysout("dstone-ai-engine mcp: [" + this.definition.id() + "] 실행 " + executionId + " 전용 접속을 닫았습니다.");
	}

	/** 함께 쓰는 접속까지 모두 닫습니다(엔진 종료). */
	void closeAll() {
		for (String executionId : new ArrayList<String>(this.executions.keySet())) {
			this.close(executionId);
		}
		synchronized (this.shared) {
			this.shutdown(this.shared);
		}
	}

	private Session sessionOf(String executionId) {
		Session session = this.executions.get(executionId);
		if (session == null) {
			Session created = new Session();
			session = this.executions.putIfAbsent(executionId, created);
			if (session == null) {
				session = created;
			}
		}
		return session;
	}

	private void open(Session session) {
		session.client = this.connector.connect(this.definition);
		for (ToolCallback callback : SyncMcpToolCallbackProvider.syncToolCallbacks(List.of(session.client))) {
			session.tools.put(callback.getToolDefinition().name(), callback);
		}
	}

	private void discard(String executionId, Session session) {
		this.executions.remove(executionId, session);
		this.shutdown(session);
	}

	private void shutdown(Session session) {
		session.closed = true;
		if (session.client == null) {
			return;
		}
		try {
			session.client.closeGracefully();
		} catch (RuntimeException e) {
			LogUtil.sysout("dstone-ai-engine mcp: [" + this.definition.id() + "] 접속을 닫지 못했습니다: " + e.getMessage());
		}
		session.client = null;
	}

	private static String invoke(ToolCallback callback, String toolInput, ToolContext toolContext) {
		return toolContext == null ? callback.call(toolInput) : callback.call(toolInput, toolContext);
	}

	private static boolean isAlive(McpSyncClient client) {
		try {
			client.ping();
			return true;
		} catch (RuntimeException e) {
			return false;
		}
	}

}
