package net.dstone.ai.runtime.definitionset;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import net.dstone.ai.common.consts.Constants;
import net.dstone.ai.common.definition.agent.AgentDefinition;
import net.dstone.ai.common.definition.skill.SkillDefinition;
import net.dstone.ai.common.definition.workflow.WorkFlowDefinition;
import net.dstone.ai.common.loader.DefinitionFile;
import net.dstone.ai.common.loader.DefinitionText;
import net.dstone.ai.common.loader.YamlDefinitionLoader;
import net.dstone.ai.common.registry.AgentRegistry;
import net.dstone.ai.common.registry.SkillRegistry;
import net.dstone.ai.common.registry.WorkFlowRegistry;
import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecution;
import net.dstone.ai.common.exec.ExecContext;
import net.dstone.common.core.BaseObject;
import net.dstone.common.utils.LogUtil;

/**
 * <pre>
 * 정의 묶음(DefinitionSet)을 만들고, 저장하고, 다시 꺼내 주는 곳입니다.
 *
 * - current(): 지금 등록된 묶음. 기동할 때 정의 폴더를 읽어 만들고(SOURCE=BOOT) DB에 저장합니다.
 * - get(setId): 묶음 하나. 메모리(최근 20개)에 없으면 DB의 글자로 다시 만듭니다. 엔진을 다시 띄워도 옛 실행이 옛 정의로 돕니다.
 * - build(changes, source, label): 현재 묶음 위에 바꿀 파일을 얹어 검사하고 DB에 저장합니다. 등록은 하지 않습니다(진화 후보, 학습 검증용).
 * - publish(set): 그 묶음을 현재 묶음으로 바꿉니다.
 *
 * 묶음에 든 파일은 {APP_HOME}/LOGS/dstone-ai-engine/definition-sets/{묶음 id}/ 에 풀어 둡니다.
 * Skill의 참고 파일은 Agent가 readFile로 읽는데, 그때그때 그 시점의 파일을 읽게 하려는 것입니다(Skill의 baseDir이 이 폴더를 가리킵니다).
 *
 * 들어가는 것은 workflows/**.yml, agents/**.md, skills/** 아래 글자 파일 전부입니다.
 * MCP 정의는 기동할 때 연결하므로 묶음에 넣지 않고 해시만 남깁니다.
 * 파일 하나가 256KB를 넘으면 경고만 하고 묶음에서 뺍니다(그 파일만 바뀐 경우에는 묶음 id도 그대로입니다).
 * </pre>
 */
@Component
public class DefinitionSets extends BaseObject {

	/** 묶음에 넣는 파일 하나의 최대 크기(글자 바이트)입니다. 넘으면 뺍니다. */
	public static final int MAX_FILE_BYTES = 256 * 1024;

	/** 메모리에 들고 있는 묶음 수입니다. */
	private static final int CACHE_SIZE = 20;

	/** 묶음 폴더에 다 풀었다는 표시 파일입니다. */
	private static final String DONE_MARK = ".extracted";

	/** 기동할 때 지우는, 이보다 오래 쓰지 않은 묶음 폴더의 기준(일)입니다. 지운 폴더는 그 묶음을 다시 쓸 때 DB 글자로 다시 풉니다. */
	private static final int FOLDER_KEEP_DAYS = 7;

	@Autowired
	private YamlDefinitionLoader loader;
	@Autowired
	private SkillRegistry skillRegistry;
	@Autowired
	private AgentRegistry agentRegistry;
	@Autowired
	private WorkFlowRegistry workFlowRegistry;
	@Autowired
	private DefinitionSetStore store;

	/** 지금 등록된 묶음 */
	private volatile DefinitionSet current;

	/** 돌고 있는 실행(실행 id)이 쓰는 묶음. Sub Agent가 다른 스레드에서 돌아도 같은 묶음을 찾도록 스레드가 아니라 실행 id에 묶습니다. */
	private final Map<String, DefinitionSet> running = new java.util.concurrent.ConcurrentHashMap<String, DefinitionSet>();

	/** 최근에 쓴 묶음(오래 안 쓴 것부터 밀려납니다). 접근은 이 객체로 잠급니다. */
	private final Map<String, DefinitionSet> cache = new LinkedHashMap<String, DefinitionSet>(32, 0.75f, true) {
		private static final long serialVersionUID = 1L;

		@Override
		protected boolean removeEldestEntry(Map.Entry<String, DefinitionSet> eldest) {
			return this.size() > CACHE_SIZE;
		}
	};

	/**
	 * <pre>
	 * 기동할 때 정의 폴더로 BOOT 묶음을 만들어 현재 묶음으로 둡니다.
	 * DB에 저장하지 못해도(테이블이 아직 없는 경우 등) 기동은 막지 않습니다. 이때 묶음은 메모리에만 있습니다.
	 * </pre>
	 */
	@PostConstruct
	public void registerBoot() {
		DefinitionSet set = this.registerLive("BOOT", null);
		this.pruneFolders(set.id());
		LogUtil.sysout("dstone-ai-engine definitionset: 현재 묶음 = " + set.id() + " (파일 " + set.files().size() + "개)");
	}

	/**
	 * <pre>
	 * 정의 폴더의 지금 파일로 묶음을 만들어 DB에 저장하고 현재 묶음으로 바꿉니다.
	 * 정의 다시 읽기(DefinitionReloader)가 새 정의를 등록한 직후에 부릅니다. 내용이 그대로면 같은 id라 행이 늘지 않습니다.
	 * </pre>
	 *
	 * @param source 만든 이유(BOOT, RELOAD, DESIGNER, ROLLBACK)
	 * @param label  사람이 읽을 설명(없으면 null)
	 */
	public synchronized DefinitionSet registerLive(String source, String label) {
		DefinitionSet before = this.current;
		DefinitionSet set = this.assemble(this.readLiveFiles(), before == null ? null : before.id(), source, label, this.liveMcpHash(), false);
		this.current = set;
		return set;
	}

	/** 지금 등록된 묶음입니다. */
	public DefinitionSet current() {
		return this.current;
	}

	/**
	 * <pre>
	 * 실행이 쓸 묶음을 돌려줍니다. 실행에 묶음 id가 적혀 있으면 그 묶음이고, 비어 있으면(옛 실행, 시험용 실행) 현재 묶음입니다.
	 * </pre>
	 *
	 * @param execution Workflow 실행(null이면 현재 묶음)
	 */
	public DefinitionSet of(WorkFlowExecution execution) {
		return this.get(execution == null ? null : execution.definitionSetId());
	}

	/**
	 * 돌고 있는 실행에 묶음을 이어 둡니다. 실행이 끝나거나 멈추면 unbind()로 풉니다(WorkFlowExecutor가 맡습니다).
	 *
	 * @param executionId 실행 id
	 * @param set         그 실행이 쓸 묶음
	 */
	public void bind(String executionId, DefinitionSet set) {
		this.running.put(executionId, set);
	}

	/**
	 * 실행에 이어 둔 묶음을 풉니다.
	 *
	 * @param executionId 실행 id
	 */
	public void unbind(String executionId) {
		this.running.remove(executionId);
	}

	/**
	 * <pre>
	 * step이 속한 실행의 묶음을 돌려줍니다. 돌고 있는 실행에 이어 둔 것이 없으면(채팅, SM 보조 화면처럼 실행 밖의 호출) 현재 묶음입니다.
	 * AgentExecutor가 Skill과 Sub Agent를 찾을 때 씁니다.
	 * </pre>
	 *
	 * @param stepRef 지금 도는 step(없으면 null)
	 */
	public DefinitionSet forStep(StepRef stepRef) {
		DefinitionSet bound = stepRef == null || stepRef.executionId() == null ? null : this.running.get(stepRef.executionId());
		return this.extracted(bound == null ? this.current : bound);
	}

	/**
	 * <pre>
	 * 지금 스레드에서 돌고 있는 실행의 묶음을 돌려줍니다(Tool이 실행의 묶음을 알아야 할 때). 실행 안이 아니면 현재 묶음입니다.
	 * </pre>
	 */
	public DefinitionSet ofContext() {
		Object execution = ExecContext.getInstance().get("WorkFlowExecution");
		return this.of(execution instanceof WorkFlowExecution found ? found : null);
	}

	/**
	 * <pre>
	 * 묶음 하나를 돌려줍니다. 비어 있으면 현재 묶음입니다.
	 * 메모리에 없으면 DB의 글자로 다시 만듭니다. DB에도 없으면 IllegalArgumentException입니다.
	 * </pre>
	 *
	 * @param setId 묶음 id
	 */
	public DefinitionSet get(String setId) {
		if (setId == null || setId.isBlank()) {
			return this.extracted(this.current);
		}
		if (this.current != null && this.current.id().equals(setId)) {
			return this.extracted(this.current);
		}
		DefinitionSet cached;
		synchronized (this.cache) {
			cached = this.cache.get(setId);
		}
		return cached != null ? this.extracted(cached) : this.restore(setId);
	}

	/**
	 * <pre>
	 * 현재 묶음 위에 changes를 얹어 검사하고, 통과하면 DB에 저장한 묶음을 돌려줍니다. 등록(publish)은 하지 않습니다.
	 * 틀린 곳이 있으면 IllegalStateException이고 아무것도 저장하지 않습니다.
	 * </pre>
	 *
	 * @param changes 정의 폴더 기준 경로 → 새 내용(null이면 지움)
	 * @param source  만든 이유(BOOT, RELOAD, DESIGNER, LEARNING, CANDIDATE, ROLLBACK)
	 * @param label   사람이 읽을 설명(없으면 null)
	 */
	public synchronized DefinitionSet build(Map<String, String> changes, String source, String label) {
		DefinitionSet base = this.current;
		Map<String, String> files = new TreeMap<String, String>(base.files());
		for (Map.Entry<String, String> change : changes.entrySet()) {
			if (change.getValue() == null) {
				files.remove(change.getKey());
			} else {
				files.put(change.getKey(), change.getValue());
			}
		}
		return this.assemble(files, base.id(), source, label, base.mcpHash(), true);
	}

	/**
	 * 이 묶음을 현재 묶음으로 바꿉니다. 정의 다시 읽기(DefinitionReloader)가 새 정의를 등록한 직후에 부릅니다.
	 *
	 * @param set 현재 묶음으로 둘 묶음
	 */
	public void publish(DefinitionSet set) {
		this.current = set;
		LogUtil.sysout("dstone-ai-engine definitionset: 현재 묶음 = " + set.id() + " (" + set.source() + ")");
	}

	/** 메모리에 든 묶음을 모두 버립니다(현재 묶음은 남습니다). 엔진을 다시 띄운 것처럼 DB에서 다시 만드는지 시험할 때 씁니다. */
	public void clearCache() {
		synchronized (this.cache) {
			this.cache.clear();
		}
	}

	/**
	 * <pre>
	 * DB에 저장된 묶음을 다시 만듭니다. 파일 글자를 읽어 Skill → Agent → Workflow 순으로 검사합니다.
	 * </pre>
	 *
	 * @param setId 묶음 id
	 */
	private DefinitionSet restore(String setId) {
		Map<String, Object> head = this.store.selectSet(setId);
		if (head == null) {
			throw new IllegalArgumentException("정의 묶음을 찾을 수 없습니다: " + setId);
		}
		Map<String, String> files = this.store.selectFiles(setId);
		DefinitionSet set = this.compile(setId, (String) head.get("parentId"), (String) head.get("source"), (String) head.get("label")
			, (String) head.get("mcpHash"), files);
		synchronized (this.cache) {
			this.cache.put(setId, set);
		}
		return set;
	}

	/**
	 * 파일 목록으로 묶음을 만들고 저장합니다. 같은 내용이 이미 메모리에 있으면 그것을 돌려줍니다.
	 *
	 * @param strict true면 저장하지 못했을 때 예외를 던지고, false면 경고만 남깁니다
	 */
	private DefinitionSet assemble(Map<String, String> files, String parentId, String source, String label, String mcpHash, boolean strict) {
		String setId = computeId(files);
		synchronized (this.cache) {
			DefinitionSet cached = this.cache.get(setId);
			if (cached != null) {
				return cached;
			}
		}
		DefinitionSet set = this.compile(setId, parentId, source, label, mcpHash, files);
		try {
			this.store.save(set, null);
		} catch (RuntimeException e) {
			if (strict) {
				throw new IllegalStateException("정의 묶음 " + setId + "을 저장하지 못했습니다 - " + e.getMessage(), e);
			}
			LogUtil.sysout("dstone-ai-engine definitionset: [경고] 묶음 " + setId + "을 DB에 저장하지 못했습니다(메모리에만 둡니다) - " + e.getMessage());
		}
		synchronized (this.cache) {
			this.cache.put(setId, set);
		}
		return set;
	}

	/**
	 * <pre>
	 * 파일 글자들을 풀어 두고, Skill → Agent → Workflow 순으로 읽어 검사해 묶음 하나로 만듭니다.
	 * 검사 규칙은 정의 다시 읽기(DefinitionReloader)와 같습니다. 틀리면 IllegalStateException입니다.
	 * </pre>
	 */
	private DefinitionSet compile(String setId, String parentId, String source, String label, String mcpHash, Map<String, String> files) {
		Path dir = this.extract(setId, files);
		List<SkillDefinition> skillFiles = new ArrayList<SkillDefinition>();
		List<DefinitionFile<AgentDefinition>> agentFiles = new ArrayList<DefinitionFile<AgentDefinition>>();
		List<DefinitionFile<WorkFlowDefinition>> workflowFiles = new ArrayList<DefinitionFile<WorkFlowDefinition>>();
		for (Map.Entry<String, String> file : new TreeMap<String, String>(files).entrySet()) {
			String path = file.getKey();
			DefinitionText text = new DefinitionText(path, file.getValue());
			if (isKind(path, Constants.Definition.SKILL_DIR, Constants.Definition.SKILL_FILE)) {
				skillFiles.add(this.loader.parseSkill(text, dir));
			} else if (isKind(path, Constants.Definition.AGENT_DIR, Constants.Definition.AGENT_SUFFIX)) {
				agentFiles.add(new DefinitionFile<AgentDefinition>(path, this.loader.parseAgent(text)));
			} else if (isKind(path, Constants.Definition.WORKFLOW_DIR, Constants.Definition.WORKFLOW_SUFFIX)) {
				workflowFiles.add(new DefinitionFile<WorkFlowDefinition>(path, this.loader.parseWorkflow(text)));
			}
		}
		Map<String, SkillDefinition> skills = this.skillRegistry.check(skillFiles);
		Map<String, AgentDefinition> agents = this.agentRegistry.check(agentFiles, skills);
		Map<String, WorkFlowDefinition> workflows = this.workFlowRegistry.check(workflowFiles, agents);
		return new DefinitionSet(setId, parentId, source, label, mcpHash, files, workflows, agents, skills, dir.toString().replace('\\', '/'));
	}

	/** 파일이 그 종류(폴더 + 꼬리)에 드는지 */
	private static boolean isKind(String path, String dir, String suffix) {
		return path.startsWith(dir + "/") && path.endsWith(suffix);
	}

	/**
	 * <pre>
	 * 묶음의 파일을 폴더에 풀어 둡니다. 이미 다 풀려 있으면(표시 파일이 있으면) 건드리지 않습니다.
	 * 같은 id의 내용은 늘 같으므로 다시 풀 필요가 없습니다.
	 * </pre>
	 */
	private Path extract(String setId, Map<String, String> files) {
		Path dir = this.folderRoot().resolve(setId).normalize();
		try {
			if (Files.exists(dir.resolve(DONE_MARK))) {
				// 다시 쓰였다고 표시해 둡니다(오래된 폴더 정리의 기준이 이 시각입니다).
				Files.setLastModifiedTime(dir.resolve(DONE_MARK), java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()));
				return dir;
			}
			for (Map.Entry<String, String> file : files.entrySet()) {
				Path target = dir.resolve(file.getKey()).normalize();
				if (!target.startsWith(dir)) {
					throw new IllegalStateException("묶음 폴더 밖에는 풀 수 없습니다: " + file.getKey());
				}
				Files.createDirectories(target.getParent());
				Files.writeString(target, file.getValue(), StandardCharsets.UTF_8);
			}
			Files.writeString(dir.resolve(DONE_MARK), setId, StandardCharsets.UTF_8);
			return dir;
		} catch (IOException e) {
			throw new IllegalStateException("정의 묶음 " + setId + "을 " + dir + "에 풀지 못했습니다 - " + e.getMessage(), e);
		}
	}

	/**
	 * <pre>
	 * 묶음 폴더가 그대로 있는지 보고, 없으면(정리됐거나 다른 인스턴스가 지움) 다시 풉니다.
	 * Skill 참고 파일을 읽는 Agent가 없는 폴더를 보지 않게 하려는 것입니다. 있으면 파일 하나를 확인하는 비용뿐입니다.
	 * </pre>
	 */
	private DefinitionSet extracted(DefinitionSet set) {
		if (set != null && set.baseDir() != null && !Files.exists(Paths.get(set.baseDir(), DONE_MARK))) {
			this.extract(set.id(), set.files());
		}
		return set;
	}

	/**
	 * <pre>
	 * 오래 쓰지 않은 묶음 폴더를 지웁니다(현재 묶음은 남김). 기동할 때 한 번 부릅니다.
	 * 지워도 안전합니다: 그 묶음을 다시 쓰면 DB의 글자로 다시 풉니다. 지우다 실패한 것은 경고만 남깁니다.
	 * </pre>
	 *
	 * @param keepId 남길 묶음 id(현재 묶음)
	 */
	private void pruneFolders(String keepId) {
		Path root = this.folderRoot();
		if (!Files.isDirectory(root)) {
			return;
		}
		long limit = System.currentTimeMillis() - FOLDER_KEEP_DAYS * 24L * 60L * 60L * 1000L;
		int removed = 0;
		try (java.nio.file.DirectoryStream<Path> dirs = Files.newDirectoryStream(root)) {
			for (Path dir : dirs) {
				if (!Files.isDirectory(dir) || dir.getFileName().toString().equals(keepId)) {
					continue;
				}
				Path mark = dir.resolve(DONE_MARK);
				Path stamp = Files.exists(mark) ? mark : dir;
				if (Files.getLastModifiedTime(stamp).toMillis() < limit) {
					org.springframework.util.FileSystemUtils.deleteRecursively(dir);
					removed++;
				}
			}
		} catch (IOException e) {
			LogUtil.sysout("dstone-ai-engine definitionset: [경고] 오래된 묶음 폴더를 정리하지 못했습니다 - " + e.getMessage());
		}
		if (removed > 0) {
			LogUtil.sysout("dstone-ai-engine definitionset: " + FOLDER_KEEP_DAYS + "일 넘게 쓰지 않은 묶음 폴더 " + removed + "개를 지웠습니다.");
		}
	}

	/** 묶음 폴더들의 위치입니다: {APP_HOME}/LOGS/dstone-ai-engine/definition-sets */
	private Path folderRoot() {
		return Paths.get(System.getProperty("APP_HOME", "."), "LOGS", "dstone-ai-engine", "definition-sets").toAbsolutePath().normalize();
	}

	/** 정의 폴더의 workflows, agents, skills 파일을 글자로 읽습니다(256KB 넘는 파일은 경고하고 뺍니다). */
	private Map<String, String> readLiveFiles() {
		Map<String, String> files = new TreeMap<String, String>();
		List<DefinitionText> texts = new ArrayList<DefinitionText>();
		texts.addAll(this.loader.readTexts(Constants.Definition.WORKFLOW_DIR, Constants.Definition.WORKFLOW_SUFFIX));
		texts.addAll(this.loader.readTexts(Constants.Definition.AGENT_DIR, Constants.Definition.AGENT_SUFFIX));
		texts.addAll(this.loader.readAllTexts(Constants.Definition.SKILL_DIR));
		for (DefinitionText text : texts) {
			if (text.text().getBytes(StandardCharsets.UTF_8).length > MAX_FILE_BYTES) {
				LogUtil.sysout("dstone-ai-engine definitionset: [경고] " + text.path() + "은 256KB를 넘어 정의 묶음에서 뺍니다.");
				continue;
			}
			files.put(text.path(), text.text());
		}
		return files;
	}

	/** MCP 정의 파일들의 해시입니다. 파일이 없으면 null입니다. */
	private String liveMcpHash() {
		List<DefinitionText> texts = this.loader.readTexts(Constants.Definition.MCP_DIR, Constants.Definition.MCP_SUFFIX);
		if (texts.isEmpty()) {
			return null;
		}
		StringBuilder all = new StringBuilder();
		for (DefinitionText text : texts) {
			all.append(text.path()).append('\0').append(text.text()).append('\n');
		}
		return sha256(all.toString());
	}

	/**
	 * <pre>
	 * 묶음 id를 계산합니다. 정렬한 (경로, 내용 해시) 목록의 SHA-256 앞 16자입니다.
	 * 내용이 같으면 언제 어디서 만들어도 같은 id입니다.
	 * </pre>
	 *
	 * @param files 정의 폴더 기준 경로 → 파일 내용
	 */
	public static String computeId(Map<String, String> files) {
		StringBuilder all = new StringBuilder();
		for (Map.Entry<String, String> file : new TreeMap<String, String>(files).entrySet()) {
			all.append(file.getKey()).append('\0').append(sha256(file.getValue())).append('\n');
		}
		return sha256(all.toString()).substring(0, 16);
	}

	/**
	 * 글자의 SHA-256을 16진수 64자로 돌려줍니다.
	 *
	 * @param text 글자(UTF-8로 셉니다)
	 */
	public static String sha256(String text) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
			StringBuilder hex = new StringBuilder(64);
			for (byte b : digest) {
				hex.append(String.format("%02x", Integer.valueOf(b & 0xff)));
			}
			return hex.toString();
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256을 쓸 수 없습니다.", e);
		}
	}

}
