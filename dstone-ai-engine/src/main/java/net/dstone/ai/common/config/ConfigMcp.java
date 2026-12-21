package net.dstone.ai.common.config;

import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientSseClientTransport;
import io.modelcontextprotocol.client.transport.ServerParameters;
import io.modelcontextprotocol.client.transport.StdioClientTransport;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapperSupplier;
import io.modelcontextprotocol.spec.McpClientTransport;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import net.dstone.ai.common.consts.Constants;
import net.dstone.ai.common.definition.mcp.McpServerDefinition;
import net.dstone.ai.common.registry.McpServerRegistry;
import net.dstone.ai.runtime.workflow.StepEndListener;
import net.dstone.common.core.BaseObject;
import net.dstone.common.utils.LogUtil;
import net.dstone.common.utils.StringUtil;

/**
 * <pre>
 * conf/definitions/mcp/**.yml에 적어둔 MCP 서버들에 하나씩 접속해서, 
 * 그 서버가 제공하는 Tool을 common.config.ConfigTool의 ToolCallbackProvider에 합류시켜 주는 클래스입니다. 
 * 한번 합류되고 나면 원래부터 있던 로컬 @AiTool Tool과 구분 없이 똑같이 취급됩니다 
 * 
 * MCP 서버 중 하나가 접속에 실패하더라도(커맨드를 잘못 적었거나, URL이 응답하지 않는 경우 등) 앱
 * 전체의 기동이 막히지는 않습니다. 서버 하나하나를 try-catch로 감싸서 접속을 시도하고, 실패한
 * 서버는 로그만 남기고 건너뛰기 때문입니다.
 *
 * isolation: execution인 서버는 Workflow 실행마다 접속을 따로 두고, 실행이 루프를 벗어나면 닫습니다(McpServerSessions).
 *
 * ConfigTool이 이 클래스를 @Autowired로 의존하고 있기 때문에, 스프링은 ConfigTool을 초기화하기
 * 전에 이 클래스의 @PostConstruct 메소드(connect())가 먼저 끝나도록 순서를 보장해 줍니다. 즉
 * ConfigTool이 Tool 목록을 모을 때는 이미 MCP 서버 접속이 다 끝난 상태입니다.
 * </pre>
 */
@Component
public class ConfigMcp extends BaseObject implements StepEndListener {

	@Autowired
	private McpServerRegistry mcpServerRegistry;

	private final List<ToolCallback> toolCallbacks = new ArrayList<>();

	/** 정의 파일의 repeatableTools에 적혀 있고 실제로 등록된 Tool 이름들입니다(반복 호출 감지에서 빠집니다). */
	private final Set<String> repeatableToolNames = new HashSet<>();

	/** 정의 파일의 engineOnlyTools에 적혀 있고 실제로 등록된 Tool 이름들입니다(Agent에게는 보이지 않고 엔진 안에서만 부릅니다). */
	private final Set<String> engineOnlyToolNames = new HashSet<>();

	/** 접속에 성공한 서버마다의 접속 관리자입니다. */
	private final List<McpServerSessions> sessions = new ArrayList<>();

	@PostConstruct
	public void connect() {
		for (McpServerDefinition definition : this.mcpServerRegistry.all()) {
			String unresolved = this.unresolvedOf(definition);
			if (unresolved != null) {
				// 이 환경에 설치하지 않아 env*.properties 값을 비워 둔 서버입니다. 띄워 봐야 접속을 기다리다(약 20초) 실패하므로 바로 건너뜁니다.
				LogUtil.sysout("dstone-ai-engine mcp: [" + definition.id() + "] 건너뜀 - 설정값이 비어 있습니다(" + unresolved + "). 이 서버의 Tool은 등록되지 않습니다.");
				continue;
			}
			try {
				this.connectOne(definition);
			} catch (Exception e) {
				LogUtil.sysout("dstone-ai-engine mcp: [" + definition.id() + "] 접속 실패 - 이 서버의 Tool은 등록되지 않습니다. 원인: " + e.getMessage());
			}
		}
	}

	/**
	 * <pre>
	 * 정의의 command·args·url·workingDir에 치환되지 않은 ${이름}이 남아 있으면 그 글자를 돌려줍니다. 없으면 null입니다.
	 * 정의 파일을 읽을 때 env*.properties에 값이 없는 ${이름}은 그대로 남습니다(YamlDefinitionLoader).
	 * </pre>
	 *
	 * @param definition 살펴볼 MCP 서버 정의
	 */
	private String unresolvedOf(McpServerDefinition definition) {
		List<String> values = new ArrayList<>();
		values.add(definition.command());
		values.add(definition.url());
		values.add(definition.workingDir());
		if (definition.args() != null) {
			values.addAll(definition.args());
		}
		for (String value : values) {
			if (value != null) {
				Matcher matcher = UNRESOLVED.matcher(value);
				if (matcher.find()) {
					return matcher.group();
				}
			}
		}
		return null;
	}

	/** 치환되지 않고 남은 ${이름}입니다. */
	private static final Pattern UNRESOLVED = Pattern.compile("\\$\\{[A-Z0-9_]+\\}");

	/**
	 * <pre>
	 * MCP 서버 하나에 실제로 접속해서, 그 서버가 내놓는 Tool 중 허용된 것만 골라 등록합니다.
	 * </pre>
	 *
	 * @param definition 접속할 MCP 서버의 정의(주소, 접속 방식, 허용 Tool 목록 등)
	 */
	private void connectOne(McpServerDefinition definition) {
		try {
			this.debug("PATH=" + System.getenv("PATH"));
			this.debug("definition=" + definition);
			McpServerSessions server = new McpServerSessions(definition, new McpServerSessions.Connector() {
				@Override
				public McpSyncClient connect(McpServerDefinition target) {
					return ConfigMcp.this.newClient(target);
				}
			});
			List<ToolCallback> discovered = server.connectShared();
			this.sessions.add(server);

			int added = 0;
			for (ToolCallback callback : discovered) {
				if (this.isAllowed(definition, callback)) {
					this.toolCallbacks.add(new SessionToolCallback(callback, server));
					added++;
					if (this.isEngineOnly(definition, callback)) {
						this.engineOnlyToolNames.add(callback.getToolDefinition().name());
					}
					if (definition.repeatableTools() != null && definition.repeatableTools().contains(callback.getToolDefinition().name())) {
						this.repeatableToolNames.add(callback.getToolDefinition().name());
					}
				}
			}
			LogUtil.sysout("dstone-ai-engine mcp: [" + definition.id() + "] 접속 성공 - Tool " + discovered.size() + "개 중 " + added + "개 등록");
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	/** 서버에 접속하고 초기화까지 마친 클라이언트를 돌려줍니다. */
	private McpSyncClient newClient(McpServerDefinition definition) {
		McpClientTransport transport = this.buildTransport(definition);
		McpClient.SyncSpec spec = McpClient.sync(transport)
			.clientInfo(new McpSchema.Implementation("dstone-ai-engine", "1.0.0"));
		if (definition.requestTimeoutSeconds() != null) {
			spec.requestTimeout(Duration.ofSeconds(definition.requestTimeoutSeconds().longValue()));
		}
		McpSyncClient client = spec.build();
		try {
			client.initialize();
		} catch (RuntimeException e) {
			client.close();
			throw e;
		}
		return client;
	}

	@Override
	public void stepEnded(String executionId, String stepId) {
		// 같은 실행의 다음 step이 접속(브라우저의 로그인 상태 등)을 이어 쓰므로 step이 끝날 때는 닫지 않습니다.
	}

	@Override
	public void executionLeft(String executionId) {
		for (McpServerSessions server : this.sessions) {
			server.close(executionId);
		}
	}

	/** 엔진이 내려갈 때 띄운 MCP 서버를 모두 닫습니다. */
	@PreDestroy
	public void disconnect() {
		for (McpServerSessions server : this.sessions) {
			server.closeAll();
		}
	}

	/**
	 * <pre>
	 * MCP 서버 정의에 적힌 접속 방식(STDIO 또는 SSE)에 맞춰 실제 통신에 쓸 트랜스포트를 만들어 줍니다.
	 * </pre>
	 *
	 * @param definition 트랜스포트를 만들 대상이 되는 MCP 서버 정의
	 */
	private McpClientTransport buildTransport(McpServerDefinition definition) {
		McpJsonMapper jsonMapper = new JacksonMcpJsonMapperSupplier().get();
		return switch (definition.transport()) {
			case STDIO -> {
				ServerParameters params = this.buildStdioParams(definition);
				yield this.stdioTransport(params, jsonMapper, definition.workingDir());
			}
			case SSE -> HttpClientSseClientTransport.builder(definition.url()).jsonMapper(jsonMapper).build();
		};
	}

	/**
	 * <pre>
	 * STDIO 트랜스포트를 만듭니다. 작업 폴더가 적혀 있으면 그 폴더에서 서버 프로세스를 띄웁니다.
	 * MCP 라이브러리에는 작업 폴더 설정이 없어, 프로세스를 만드는 메소드를 덮어씁니다.
	 * </pre>
	 */
	private McpClientTransport stdioTransport(ServerParameters params, McpJsonMapper jsonMapper, String workingDir) {
		if (StringUtil.isEmpty(workingDir)) {
			return new StdioClientTransport(params, jsonMapper);
		}
		final File directory = new File(workingDir);
		if (!directory.isDirectory() && !directory.mkdirs()) {
			throw new IllegalStateException("MCP 서버의 작업 폴더를 만들 수 없습니다: " + workingDir);
		}
		return new StdioClientTransport(params, jsonMapper) {
			@Override
			protected ProcessBuilder getProcessBuilder() {
				return super.getProcessBuilder().directory(directory);
			}
		};
	}

	/**
	 * <pre>
	 * STDIO MCP 서버를 실제로 띄울 커맨드/인자를 조립합니다. 
	 * YAML에 적힌 command/args 그대로 쓰는 게 기본이지만, Constants.Mcp.STDIO_COMMAND_PREFIX_PROPERTY(MCP_STDIO_COMMAND_PREFIX) 시스템
	 * 프로퍼티가 설정되어 있으면(주로 Windows에서만 - conf/env.properties 참고) 그 값을 공백으로
	 * 쪼갠 토큰들을 커맨드/인자 맨 앞에 그대로 이어 붙입니다. 
	 * 예를 들어 이 값이 "cmd.exe /c"이면, YAML의 "command: npx, args: [-y, ...]"는 실제로는 "cmd.exe /c npx -y ..."로 실행됩니다. 
	 * npx처럼 .cmd/.bat인 커맨드는 Windows에서 cmd.exe 없이 ProcessBuilder가 곧바로 실행시킬 수 없기 때문입니다.
	 * </pre>
	 *
	 * @param definition 커맨드/인자를 조립할 MCP 서버 정의(STDIO 전용)
	 */
	private ServerParameters buildStdioParams(McpServerDefinition definition) {
		List<String> commandLine = new ArrayList<>();
		String prefix = System.getProperty(Constants.Mcp.STDIO_COMMAND_PREFIX_PROPERTY);
		if (!StringUtil.isEmpty(prefix)) {
			for (String token : prefix.trim().split("\\s+")) {
				commandLine.add(token);
			}
		}
		commandLine.add(definition.command());
		if (definition.args() != null) {
			commandLine.addAll(definition.args());
		}
		return ServerParameters.builder(commandLine.get(0))
			.args(commandLine.subList(1, commandLine.size()))
			.build();
	}

	/**
	 * <pre>
	 * 이 Tool을 실제로 등록해도 되는지 판단합니다. 정의에 allowedTools 목록이 비어 있으면 전부
	 * 허용하고, 목록이 있으면 그 이름 안에 들어있는 Tool만 허용합니다.
	 * </pre>
	 *
	 * @param definition allowedTools 화이트리스트를 갖고 있는 MCP 서버 정의
	 * @param callback    허용 여부를 판단할 대상 Tool
	 */
	private boolean isAllowed(McpServerDefinition definition, ToolCallback callback) {
		List<String> allowedTools = definition.allowedTools();
		if (allowedTools == null || allowedTools.isEmpty()) {
			return true;
		}
		return allowedTools.contains(callback.getToolDefinition().name()) || this.isEngineOnly(definition, callback);
	}

	/** 이 Tool이 정의의 engineOnlyTools(엔진 안에서만 부르는 Tool)에 든 것인지 봅니다. */
	private boolean isEngineOnly(McpServerDefinition definition, ToolCallback callback) {
		return definition.engineOnlyTools() != null && definition.engineOnlyTools().contains(callback.getToolDefinition().name());
	}

	/**
	 * <pre>
	 * MCP Tool 호출을 부른 곳에 맞는 접속으로 보내는 ToolCallback입니다. 접속 고르기와 차례 지키기는 McpServerSessions가 합니다.
	 * </pre>
	 */
	private static final class SessionToolCallback implements ToolCallback {

		/** 함께 쓰는 접속에서 얻은 원래 Tool입니다. 이름, 설명, 인자 형식을 여기서 가져옵니다. */
		private final ToolCallback delegate;
		private final McpServerSessions server;

		private SessionToolCallback(ToolCallback delegate, McpServerSessions server) {
			this.delegate = delegate;
			this.server = server;
		}

		@Override
		public ToolDefinition getToolDefinition() {
			return this.delegate.getToolDefinition();
		}

		@Override
		public ToolMetadata getToolMetadata() {
			return this.delegate.getToolMetadata();
		}

		@Override
		public String call(String toolInput) {
			return this.server.call(this.delegate, toolInput, null);
		}

		@Override
		public String call(String toolInput, ToolContext toolContext) {
			return this.server.call(this.delegate, toolInput, toolContext);
		}
	}

	/** 
	 * <pre>
	 * 접속에 성공한 MCP 서버들에서 모아온 Tool 전체 목록입니다. common.config.ConfigTool이 이 목록을 로컬 @AiTool Tool들과 합쳐서 씁니다. 
	 * </pre>
	 */
	public List<ToolCallback> toolCallbacks() {
		return List.copyOf(this.toolCallbacks);
	}

	/**
	 * <pre>
	 * 정의 파일의 repeatableTools에 적힌 MCP Tool 이름들입니다. 같은 인자로 연달아 불러도 "반복 호출"로 세지 않습니다.
	 * </pre>
	 */
	public Set<String> repeatableToolNames() {
		return Set.copyOf(this.repeatableToolNames);
	}

	/**
	 * <pre>
	 * 정의 파일의 engineOnlyTools에 적혀 있고 실제로 등록된 MCP Tool 이름들입니다.
	 * common.config.ConfigTool이 step 전용 Tool처럼 다뤄 Agent·LLM에게 보이지 않게 합니다.
	 * </pre>
	 */
	public Set<String> engineOnlyToolNames() {
		return Set.copyOf(this.engineOnlyToolNames);
	}

}
