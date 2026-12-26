package net.dstone.ai.runtime.agent;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import net.dstone.ai.common.definition.agent.AgentDefinition;
import net.dstone.ai.runtime.replay.ReplayGate;
import net.dstone.ai.runtime.tool.StepRef;

/**
 * <pre>
 * 같은 입력이면 지난 답을 다시 쓰는 장치입니다(dstone.ai.agent.reuse).
 *
 * 왜 두는가:
 * 비용 대부분은 LLM이 생각하는 양이고, 같은 일을 같은 조건에서 다시 생각하게 할 때 낭비가 납니다.
 * 같은 요청을 검토용으로 여러 번 돌리면 입력이 그대로인 판정을 매번 다시 했습니다.
 *
 * 언제 다시 쓰나(모두 맞아야 함):
 *   1. 열쇠가 같다. 열쇠 = Agent id·version·모델 + 시스템 프롬프트(입력을 채운 것) + 사용자 메시지 + 붙은 Tool 이름
 *      + 같은 실행·같은 step 안에서 같은 열쇠가 몇 번째로 나왔는가.
 *      몇 번째인지를 넣는 까닭: 같은 입력을 일부러 여러 번 따로 판정해 모으는 step이 있다. 그 판정들이 하나로 같아지면 안 된다.
 *      첫째 호출은 지난번 첫째 답을, 둘째 호출은 둘째 답을 쓴다.
 *   2. 지난번에 부른 Tool을 같은 차례, 같은 인자로 지금 다시 실행해 결과가 모두 같다.
 *      파일이 바뀌었거나 분석 결과·조회 결과가 달라졌으면 결과가 달라지므로 새로 부른다.
 * 그래서 LLM이 이번에 볼 것이 지난번과 똑같을 때만 다시 씁니다. 같은 문제를 한 번 더 푸는 것과 품질이 같습니다.
 *
 * 다시 쓰지 않는 호출(기록도 하지 않음):
 *   - Agent가 쓸 수 있는 Tool 가운데 하나라도 읽기 전용이 아니다(@ReplaySafe가 없거나 write 인자가 있음, MCP Tool 포함)
 *   - preTools, Sub Agent, 대화 기억(conversationId), 이미지, 이번 호출에서만 더 붙인 Tool이 있다
 *   - Workflow step 밖이거나 재현 테스트다
 *   - 첫 시도가 아니다(다시 부르기, salvage) - 그 답은 앞 시도의 사정이 섞여 있다
 *   - 설정에서 뺀 Agent(exclude-agents)
 *
 * 기록은 파일입니다({dir}/{Agent id}/{열쇠}.json). DB 구조를 바꾸지 않으려는 것입니다. keep-days가 지난 기록은 쓰지 않고 지웁니다.
 * </pre>
 */
@Component
public class AnswerReuse {

	private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

	/** 같은 실행·step에서 열쇠마다 나온 횟수를 세는 장부의 크기 상한. 넘으면 비운다(셈이 처음부터 다시 시작될 뿐 결과는 틀리지 않는다) */
	private static final int COUNTS_MAX = 20000;

	@Value("${dstone.ai.agent.reuse.enabled:true}")
	private boolean enabled;

	@Value("${dstone.ai.agent.reuse.dir:}")
	private String dir;

	@Value("${dstone.ai.agent.reuse.keep-days:30}")
	private int keepDays;

	@Value("${dstone.ai.agent.reuse.exclude-agents:}")
	private String excludeAgents;

	@Autowired
	private ReplayGate replayGate;

	/** "실행|step|열쇠" → 지금까지 나온 횟수 */
	private final Map<String, Integer> counts = new ConcurrentHashMap<String, Integer>();

	/** 파일 하나를 동시에 읽고 쓰지 않게 거는 잠금(열쇠 파일 경로마다) */
	private final Map<String, Object> fileLocks = new ConcurrentHashMap<String, Object>();

	private volatile long lastCleanup;

	/**
	 * <pre>
	 * 이 호출이 다시 쓰기 대상인지 봅니다. 아니면 기록도 하지 않습니다.
	 * </pre>
	 *
	 * @param agent          부를 Agent
	 * @param conversationId 대화방 id(있으면 대상이 아님)
	 * @param hasMedia       이미지 같은 파일을 함께 보내는가
	 * @param extraTools     이번 호출에서만 더 붙인 Tool
	 * @param stepRef        부른 step(없으면 대상이 아님)
	 * @param toolNames      Agent가 쓸 수 있는 Tool 이름(caller 화이트리스트를 거친 것)
	 */
	public boolean eligible(AgentDefinition agent, String conversationId, boolean hasMedia, List<String> extraTools, StepRef stepRef, List<String> toolNames) {
		if (!this.enabled || agent == null || stepRef == null || stepRef.replay() || stepRef.executionId() == null) {
			return false;
		}
		if ((conversationId != null && !conversationId.isEmpty()) || hasMedia || (extraTools != null && !extraTools.isEmpty())) {
			return false;
		}
		if (!agent.preTools().isEmpty() || !agent.subAgentIds().isEmpty() || this.excluded(agent.id())) {
			return false;
		}
		for (String name : toolNames) {
			if (!this.readOnly(name)) {
				return false;
			}
		}
		return true;
	}

	/** 다시 실행해도 바깥을 바꾸지 않는 Tool인가. Skill 본문을 받는 Tool은 읽기만 합니다. */
	boolean readOnly(String toolName) {
		return SkillTool.NAME.equals(toolName) || this.replayGate.readOnly(toolName);
	}

	private boolean excluded(String agentId) {
		if (this.excludeAgents == null) {
			return false;
		}
		for (String one : this.excludeAgents.split(",")) {
			if (one.trim().equals(agentId)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * <pre>
	 * 열쇠를 만듭니다. 몇 번째 호출인지는 넣지 않습니다(그것은 nextOccurrence()가 따로 셉니다).
	 * </pre>
	 */
	public static String keyOf(AgentDefinition agent, String model, String systemPrompt, String userMessage, List<String> toolNames) {
		List<String> names = new ArrayList<String>(toolNames);
		Collections.sort(names);
		StringBuilder text = new StringBuilder();
		text.append(agent.id()).append('\n').append(agent.version()).append('\n').append(model).append('\n');
		text.append(String.join(",", names)).append('\n');
		text.append(systemPrompt).append("\n\u0000\n").append(userMessage);
		return sha256(text.toString());
	}

	/**
	 * 같은 실행·같은 step에서 이 열쇠가 이번에 몇 번째(0부터)인지 돌려주고 하나 올립니다.
	 */
	public synchronized int nextOccurrence(StepRef stepRef, String key) {
		if (this.counts.size() > COUNTS_MAX) {
			this.counts.clear();
		}
		String countKey = stepRef.executionId() + "|" + stepRef.stepId() + "|" + key;
		Integer now = this.counts.get(countKey);
		int occurrence = now == null ? 0 : now.intValue();
		this.counts.put(countKey, Integer.valueOf(occurrence + 1));
		return occurrence;
	}

	/**
	 * <pre>
	 * 지난 답을 찾습니다. 없거나 keep-days가 지났으면 null입니다.
	 * </pre>
	 */
	public Sample load(String agentId, String key, int occurrence) {
		File file = this.fileOf(agentId, key);
		synchronized (this.lockOf(file)) {
			Map<String, Sample> samples = this.read(file);
			Sample sample = samples.get(String.valueOf(occurrence));
			if (sample == null || this.expired(sample)) {
				return null;
			}
			return sample;
		}
	}

	/**
	 * <pre>
	 * 답과 그때 부른 Tool의 차례를 남깁니다. 같은 자리에 있던 기록은 바꿉니다(그 기록은 다시 쓸 수 없었던 것입니다).
	 * 저장하지 못해도 호출 결과에는 영향이 없습니다.
	 * </pre>
	 */
	public void save(String agentId, String key, int occurrence, Object answer, List<Call> calls) {
		File file = this.fileOf(agentId, key);
		synchronized (this.lockOf(file)) {
			Map<String, Sample> samples = this.read(file);
			Sample sample = new Sample();
			sample.at = Instant.now().toString();
			sample.answer = answer;
			sample.calls = new ArrayList<Call>(calls);
			samples.put(String.valueOf(occurrence), sample);
			try {
				Files.createDirectories(file.getParentFile().toPath());
				Files.writeString(file.toPath(), JSON.writeValueAsString(samples), StandardCharsets.UTF_8);
			} catch (IOException e) {
				// 다시 쓸 기록을 남기지 못했을 뿐이다. 다음에는 새로 부른다
			}
		}
		this.cleanupOnceADay();
	}

	private Map<String, Sample> read(File file) {
		if (!file.isFile()) {
			return new LinkedHashMap<String, Sample>();
		}
		try {
			Map<String, Sample> samples = JSON.readValue(file, new TypeReference<LinkedHashMap<String, Sample>>() {
			});
			return samples == null ? new LinkedHashMap<String, Sample>() : samples;
		} catch (IOException e) {
			// 깨진 기록은 없는 것으로 본다(다음 저장이 덮어쓴다)
			return new LinkedHashMap<String, Sample>();
		}
	}

	private boolean expired(Sample sample) {
		if (this.keepDays <= 0 || sample.at == null) {
			return false;
		}
		try {
			return Instant.parse(sample.at).isBefore(Instant.now().minusSeconds(this.keepDays * 86400L));
		} catch (RuntimeException e) {
			return true;
		}
	}

	/** keep-days가 지난 기록 파일을 하루에 한 번 지웁니다. */
	private void cleanupOnceADay() {
		long now = System.currentTimeMillis();
		if (this.keepDays <= 0 || now - this.lastCleanup < 86400000L) {
			return;
		}
		this.lastCleanup = now;
		long limit = now - this.keepDays * 86400000L;
		File[] agents = this.baseDir().listFiles();
		if (agents == null) {
			return;
		}
		for (File agentDir : agents) {
			File[] files = agentDir.listFiles();
			if (files == null) {
				continue;
			}
			for (File file : files) {
				if (file.isFile() && file.lastModified() < limit) {
					file.delete();
				}
			}
		}
	}

	private File baseDir() {
		if (this.dir != null && !this.dir.trim().isEmpty()) {
			return new File(this.dir.trim());
		}
		return new File(new File(System.getProperty("user.home"), ".dstone-ai-engine"), "agent-reuse");
	}

	private File fileOf(String agentId, String key) {
		String safeAgent = agentId.replaceAll("[^A-Za-z0-9._-]", "_");
		return new File(new File(this.baseDir(), safeAgent), key + ".json");
	}

	private Object lockOf(File file) {
		Object lock = this.fileLocks.get(file.getPath());
		if (lock == null) {
			Object created = new Object();
			Object before = this.fileLocks.putIfAbsent(file.getPath(), created);
			lock = before == null ? created : before;
		}
		return lock;
	}

	static String sha256(String text) {
		try {
			byte[] sum = MessageDigest.getInstance("SHA-256").digest((text == null ? "" : text).getBytes(StandardCharsets.UTF_8));
			StringBuilder hex = new StringBuilder();
			for (int i = 0; i < sum.length; i++) {
				hex.append(String.format("%02x", Integer.valueOf(sum[i] & 0xff)));
			}
			return hex.toString();
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/** 지난 답 하나와 그때 부른 Tool의 차례입니다. */
	public static class Sample {
		public String at;
		public Object answer;
		public List<Call> calls = new ArrayList<Call>();
	}

	/** Tool 호출 하나(결과는 해시로만 남깁니다). */
	public static class Call {
		public String tool;
		public String args;
		public String result;

		public Call() {
		}

		Call(String tool, String args, String result) {
			this.tool = tool;
			this.args = args;
			this.result = result;
		}
	}

	/**
	 * <pre>
	 * Agent 호출 한 번에서 부른 Tool과 결과를 적는 장부입니다. 호출마다 새로 만듭니다(Spring 빈 아님).
	 * 읽기 전용이 아닌 Tool을 불렀거나 Tool이 예외로 끝났으면 다시 쓸 수 없는 호출로 표시합니다.
	 * </pre>
	 */
	public static class Trace {
		/** buildSpec()이 채우는 시스템 프롬프트 */
		String systemPrompt;
		/** 시험 삼아 만든 요청(다시 쓸 수 있는지 보려고)인가. 그러면 보낸 글을 기록하지 않습니다 */
		final boolean probe;
		/** 감싼 Tool(이름 → 포장). 다시 실행할 때 같은 포장을 거칩니다 */
		final Map<String, ToolCallback> callables = new LinkedHashMap<String, ToolCallback>();
		final List<String> toolNames = new ArrayList<String>();
		ToolContext toolContext;
		private final List<Call> calls = new ArrayList<Call>();
		private boolean unsafe;

		Trace(boolean probe) {
			this.probe = probe;
		}

		synchronized void add(String tool, String args, String result) {
			this.calls.add(new Call(tool, args, sha256(result)));
		}

		synchronized void markUnsafe() {
			this.unsafe = true;
		}

		synchronized boolean safe() {
			return !this.unsafe;
		}

		synchronized List<Call> calls() {
			return new ArrayList<Call>(this.calls);
		}
	}

	/**
	 * <pre>
	 * Tool을 감싸 부른 것과 결과(모델이 본 그대로)를 Trace에 적습니다. 가장 바깥에 두어 감시 장치가 바꾼 결과까지 적습니다.
	 * </pre>
	 */
	static class RecordingCallback implements ToolCallback {
		private final ToolCallback delegate;
		private final Trace trace;
		private final boolean readOnly;

		RecordingCallback(ToolCallback delegate, Trace trace, boolean readOnly) {
			this.delegate = delegate;
			this.trace = trace;
			this.readOnly = readOnly;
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
			return this.call(toolInput, null);
		}

		@Override
		public String call(String toolInput, ToolContext toolContext) {
			if (!this.readOnly) {
				this.trace.markUnsafe();
			}
			try {
				String result = toolContext == null ? this.delegate.call(toolInput) : this.delegate.call(toolInput, toolContext);
				this.trace.add(this.getToolDefinition().name(), toolInput, result);
				return result;
			} catch (RuntimeException e) {
				this.trace.markUnsafe();
				throw e;
			}
		}
	}

}
