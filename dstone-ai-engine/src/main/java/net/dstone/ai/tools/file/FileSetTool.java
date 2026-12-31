package net.dstone.ai.tools.file;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.consts.Constants;
import net.dstone.ai.common.annotation.ReplaySafe;

/**
 * <pre>
 * 파일 여러 개를 한 번에 다루는 Tool입니다. 어느 Workflow에서나 TOOL step으로 부릅니다.
 *
 * Agent가 "이 파일들을 봐야 한다"고 고른 뒤에 그 내용을 LLM 없이 한 번만 읽어 두고(state에 저장),
 * 뒤의 Agent들에게 input으로 넘기는 데 씁니다. Agent마다 같은 파일을 Tool로 다시 읽는 일이 없어집니다.
 *
 * stepOnly = true라서 LLM에게는 보이지 않고, 결과 길이 상한도 걸리지 않습니다(파일 내용처럼 큰 값을 그대로 돌려줍니다).
 * 파일 하나를 읽는 일은 readFile Tool(FileTool)을 그대로 거칩니다. 그래서 읽기 상한(dstone.ai.tool.file.max-read-chars)과
 * 큰 파일에 붙는 "잘렸다"는 안내가 똑같습니다.
 * </pre>
 */
@AiTool(stepOnly = true)
public class FileSetTool {

	/** 없어진 파일의 경로 앞에 붙이는 표시 */
	static final String DELETED_MARK = "(삭제) ";

	/** 목록의 항목이 맵일 때 경로가 들어 있는 키입니다. */
	private static final String PATH_KEY = "path";

	@Autowired
	private FileTool fileTool;

	/** 크기 상한 없이 읽습니다. */
	public Map<String, Object> readFiles(List<Object> paths) {
		return this.readFiles(paths, null);
	}

	/**
	 * <pre>
	 * 파일들을 읽어 둡니다. 있는 파일만, 같은 경로는 한 번만 읽습니다.
	 * 돌려주는 값: {files: {경로: 내용}, missing: [없는 파일의 경로], text: 전부 이은 글자 하나, (이름: 내용)...}
	 * text는 파일마다 "===== 파일: 경로 =====" 줄 아래에 내용을 둔 것으로, Agent의 input에 그대로 넣기 좋습니다.
	 * 있는 파일인데 읽지 못하면 실패입니다({success: false, message}).
	 *
	 * 항목을 맵으로 주면 파일마다 아래를 정할 수 있습니다. 여러 문서를 TOOL step 하나로 읽어 Agent마다 넘길 때 씁니다.
	 *   name:     결과에 이 이름으로도 내용을 둡니다(${state.저장이름.name}으로 읽음). files·missing·text는 쓸 수 없습니다.
	 *   maxChars: 통째로 받아야 하는 파일. 이보다 크면 자르지 않고 실패합니다.
	 *             readFile과 달리 max-result-chars에 묶이지 않습니다(결과가 LLM 대화가 아니라 state로 가기 때문).
	 *   required: true면 파일이 없을 때 실패합니다. 문서가 없는 채로 다음 Agent에 넘어가지 않게 합니다.
	 * YAML 예: 문서 두 개를 한 번에
	 *   tool: readFiles
	 *   with:
	 *     paths:
	 *       - { path: "${input}/a.md", name: first, maxChars: 60000, required: true }
	 *       - { path: "${input}/b.json", name: second, maxChars: 60000, required: true }
	 *   save: docs        → ${state.docs.first}, ${state.docs.second}
	 * </pre>
	 *
	 * @param paths         읽을 파일들. 경로 글자의 목록이어도 되고, {path, name, maxChars, required}가 든 항목의 목록이어도 됩니다.
	 * @param maxTotalChars 이은 글(text)에 담을 전체 글자 수. 넘게 되는 파일은 text에서 빼고 끝에 그 경로를 적습니다. 비우면 모두 담습니다.
	 */
	@ReplaySafe(read = { "paths" })
	@Tool(description = "파일 여러 개를 읽어 {files: {경로: 내용}, missing: [없는 경로], text: 전부 이은 글자}로 돌려준다. 있는 파일만, 같은 경로는 한 번만 읽는다. "
		+ "항목을 {path, name, maxChars, required}로 주면 name으로도 내용을 두고, maxChars를 넘거나 required인데 없으면 실패한다. "
		+ "maxTotalChars를 주면 text를 그 글자 수까지만 담고, 담지 못한 파일은 끝에 경로만 적는다.")
	public Map<String, Object> readFiles(@ToolParam(description = "읽을 파일의 절대경로 목록. 경로 글자이거나 {path, name, maxChars, required}가 든 항목") List<Object> paths,
			@ToolParam(required = false, description = "text에 담을 전체 글자 수. 비우면 모두") Integer maxTotalChars) {
		Map<String, String> contents = new LinkedHashMap<>();
		Map<String, String> named = new LinkedHashMap<>();
		List<String> missing = new ArrayList<>();
		for (Object item : paths == null ? List.of() : paths) {
			String path = this.pathOf(item);
			Map<?, ?> options = item instanceof Map ? (Map<?, ?>) item : Map.of();
			String name = options.get("name") == null ? null : options.get("name").toString().trim();
			if (name != null && (name.isEmpty() || RESERVED_NAMES.contains(name) || named.containsKey(name))) {
				return this.fail("readFiles의 name '" + name + "'는 쓸 수 없습니다(비었거나, files·missing·text이거나, 이미 쓴 이름).");
			}
			if (path == null || !this.fileTool.isFileExist(path)) {
				if (Boolean.parseBoolean(String.valueOf(options.get("required")))) {
					return this.fail("꼭 있어야 하는 파일이 없습니다: " + path);
				}
				missing.add(String.valueOf(path));
				continue;
			}
			String content = contents.get(path);
			if (content == null) {
				Integer maxChars = maxCharsOf(options.get("maxChars"));
				content = maxChars != null && maxChars.intValue() > 0
					? this.fileTool.readWholeFile(path, maxChars.intValue())
					: this.fileTool.readFile(path);
				if (content == null || content.startsWith(Constants.Outcome.FAIL_PREFIX)) {
					return this.fail(content == null ? "파일을 읽지 못했습니다: " + path : content);
				}
				contents.put(path, content);
			}
			if (name != null) {
				named.put(name, content);
			}
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("files", contents);
		result.put("missing", missing);
		result.put("text", joined(contents, maxTotalChars));
		result.putAll(named);
		return result;
	}

	/**
	 * <pre>
	 * 파일과 폴더 여러 개를 지웁니다. 폴더는 그 안의 것까지 지웁니다. 없는 것은 건너뜁니다.
	 * 다시 시작하기 전에 지난 결과를 한꺼번에 비울 때 씁니다. {deleted, message}를 돌려줍니다.
	 * 절대경로만 받고, 드라이브나 루트 바로 아래의 것은 지우지 않습니다. 값이 비어 경로가 짧아졌을 때 엉뚱한 폴더를 지우지 않으려는 것입니다.
	 * 하나라도 지울 수 없는 경로가 있으면 아무것도 지우지 않습니다.
	 * </pre>
	 */
	@ReplaySafe(write = { "paths" })
	@Tool(description = "파일과 폴더 여러 개를 지운다(폴더는 안의 것까지). 없는 것은 건너뛴다. {deleted, message}를 돌려준다.")
	public Map<String, Object> deletePaths(@ToolParam(description = "지울 파일이나 폴더의 절대경로 목록") List<String> paths) {
		List<File> targets = new ArrayList<File>();
		for (String path : paths == null ? new ArrayList<String>() : paths) {
			File target = new File(path == null ? "" : path.trim());
			java.nio.file.Path normal = target.toPath().normalize();
			if (!target.isAbsolute() || normal.getNameCount() < 3) {
				return this.fail("지울 수 없는 경로입니다: " + path);
			}
			if (target.exists()) {
				targets.add(target);
			}
		}
		List<String> deleted = new ArrayList<String>();
		for (File target : targets) {
			if (!this.deleteAll(target)) {
				return this.fail("지우지 못했습니다: " + target);
			}
			deleted.add(target.getPath().replace('\\', '/'));
		}
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("deleted", deleted);
		result.put("message", deleted.size() + "개를 지웠습니다.");
		return result;
	}

	/** 폴더면 안의 것부터 지웁니다. 다른 곳을 가리키는 링크는 링크만 지웁니다 */
	private boolean deleteAll(File target) {
		if (target.isDirectory() && !java.nio.file.Files.isSymbolicLink(target.toPath())) {
			File[] children = target.listFiles();
			for (File child : children == null ? new File[0] : children) {
				if (!this.deleteAll(child)) {
					return false;
				}
			}
		}
		return target.delete();
	}

	/**
	 * <pre>
	 * fromDir 아래 파일들을 toDir 아래 같은 상대경로로 복사합니다. 대상 파일이 있으면 덮어씁니다.
	 * 돌려주는 값: {copied: [복사한 상대경로], missing: [원본이 없던 상대경로], message}
	 *
	 * 쓰는 곳
	 *   - 앞선 실행의 문서 이어받기: 있는 것만 가져오고 없는 것은 건너뜁니다(optional: true).
	 *   - 문서의 기준 사본 남기기: 지금 문서를 사본 폴더로 복사해 두고, 다음에 diffFiles로 비교합니다.
	 * optional이 true가 아니면 원본이 하나라도 없을 때 실패합니다(아무것도 복사하지 않습니다).
	 * 상대경로는 fromDir·toDir 밖을 가리킬 수 없습니다(절대경로, ".." 금지).
	 *
	 * YAML 예: 앞선 실행의 문서가 있으면 작업 폴더로 가져오기
	 *   tool: copyFiles
	 *   with:
	 *     fromDir: ${input}/carry-over
	 *     toDir: ${input}/${state.now}
	 *     files: [a.md, b.json]
	 *     optional: true
	 * </pre>
	 *
	 * @param fromDir  원본 폴더의 절대경로
	 * @param toDir    대상 폴더의 절대경로(없으면 만듭니다)
	 * @param files    복사할 파일의 상대경로 목록(두 폴더 기준)
	 * @param optional true면 없는 원본은 건너뜁니다
	 */
	@ReplaySafe(read = { "fromDir" }, write = { "toDir" })
	@Tool(description = "fromDir 아래 파일들을 toDir 아래 같은 상대경로로 복사한다(있으면 덮어씀). {copied, missing, message}를 돌려준다. "
		+ "optional이 true면 없는 원본은 건너뛰고, 아니면 하나라도 없을 때 실패한다.")
	public Map<String, Object> copyFiles(
			@ToolParam(description = "원본 폴더의 절대경로") String fromDir,
			@ToolParam(description = "대상 폴더의 절대경로") String toDir,
			@ToolParam(description = "복사할 파일의 상대경로 목록") List<String> files,
			@ToolParam(required = false, description = "true면 없는 원본은 건너뛴다") Boolean optional) {
		if (fromDir == null || fromDir.isBlank() || toDir == null || toDir.isBlank()) {
			return this.fail("copyFiles에는 fromDir와 toDir가 있어야 합니다.");
		}
		File from = new File(fromDir.trim());
		File to = new File(toDir.trim());
		List<String> sources = new ArrayList<>();
		List<String> missing = new ArrayList<>();
		// 먼저 모두 확인하고 나서 복사합니다. 필수인 원본이 없으면 하나도 복사하지 않으려는 것입니다.
		for (String file : files == null ? List.<String>of() : files) {
			String relative = file == null ? "" : file.trim().replace('\\', '/');
			if (relative.isEmpty() || relative.startsWith("/") || new File(relative).isAbsolute() || Arrays.asList(relative.split("/")).contains("..")) {
				return this.fail("copyFiles의 files에는 폴더 안의 상대경로만 적을 수 있습니다: " + file);
			}
			if (new File(from, relative).isFile()) {
				sources.add(relative);
			} else if (Boolean.TRUE.equals(optional)) {
				missing.add(relative);
			} else {
				return this.fail("복사할 파일이 없습니다: " + new File(from, relative).getPath());
			}
		}
		for (String relative : sources) {
			File target = new File(to, relative);
			try {
				if (target.getParentFile() != null) {
					Files.createDirectories(target.getParentFile().toPath());
				}
				Files.copy(new File(from, relative).toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
			} catch (IOException e) {
				return this.fail("파일을 복사하지 못했습니다(" + e.getClass().getSimpleName() + ": " + e.getMessage() + "): " + target.getPath());
			}
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("copied", sources);
		result.put("missing", missing);
		result.put("message", sources.size() + "개 복사" + (missing.isEmpty() ? "" : ", 없어서 건너뜀 " + missing));
		return result;
	}

	/** readFiles 결과에 이미 있는 키라 name으로 쓸 수 없는 것들입니다. */
	private static final java.util.Set<String> RESERVED_NAMES = java.util.Set.of("files", "missing", "text");

	/** 항목의 maxChars 값을 숫자로 바꿉니다. 없거나 숫자가 아니면 null(설정값까지 읽고 넘으면 자름)입니다. */
	private static Integer maxCharsOf(Object value) {
		if (value instanceof Number number) {
			return Integer.valueOf(number.intValue());
		}
		try {
			return value == null ? null : Integer.valueOf(value.toString().trim());
		} catch (NumberFormatException e) {
			return null;
		}
	}

	/**
	 * 읽어 둔 파일들을 글자 하나로 잇습니다. 파일마다 "===== 파일: 경로 =====" 줄 아래에 내용을 둡니다.
	 *
	 * @param contents 경로 → 내용
	 */
	static String joined(Map<String, String> contents) {
		return joined(contents, null);
	}

	/** 전체가 maxTotalChars를 넘게 하는 파일은 빼고, 뺀 것을 끝에 적습니다. 적지 않으면 읽는 쪽이 없는 파일로 압니다. */
	static String joined(Map<String, String> contents, Integer maxTotalChars) {
		List<String> parts = new ArrayList<>();
		List<String> left = new ArrayList<>();
		int total = 0;
		for (Map.Entry<String, String> entry : contents.entrySet()) {
			if (maxTotalChars != null && maxTotalChars.intValue() > 0 && total + entry.getValue().length() > maxTotalChars.intValue()) {
				left.add(entry.getKey());
				continue;
			}
			total += entry.getValue().length();
			parts.add("===== 파일: " + entry.getKey() + " =====\n" + entry.getValue());
		}
		if (!left.isEmpty()) {
			parts.add("(크기 때문에 넣지 않은 파일: " + String.join(", ", left) + ")");
		}
		return String.join("\n\n", parts);
	}

	/** 목록의 항목에서 경로를 꺼냅니다. 글자면 그대로, 맵이면 path 값입니다. 없으면 null입니다. */
	private String pathOf(Object item) {
		Object path = item instanceof Map ? ((Map<?, ?>) item).get(PATH_KEY) : item;
		return path == null ? null : path.toString();
	}

	/** TOOL step이 실패로 알아보는 모양({success: false, message})을 만듭니다. */
	private Map<String, Object> fail(String message) {
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("success", false);
		result.put("message", message);
		return result;
	}


	/** 이 크기보다 큰 파일은 내용 대신 크기와 수정 시각으로 비교합니다(읽는 데 오래 걸리지 않게). */
	private static final long HASH_LIMIT_BYTES = 5L * 1024 * 1024;

	/** 바뀐 파일을 안내 글에 이 개수까지만 적습니다. */
	private static final int MAX_LISTED_CHANGES = 100;

	/** diff를 만들 때 이보다 큰 파일은 사본을 두지 않고 diff도 만들지 않습니다(글 파일이 아닐 가능성이 큼). */
	private static final long DIFF_FILE_LIMIT_BYTES = 512L * 1024;

	/** diff 글 전체의 상한(글자 수)입니다. 넘으면 잘라 내고 안내를 붙입니다. Agent 입력을 지나치게 키우지 않으려고. */
	private static final int MAX_DIFF_CHARS = 30000;

	/** 앞뒤 줄을 넓게 달라고 했을 때(overlayDiff의 contextLines)의 상한입니다. 파일을 따로 열어 보는 대신 받는 것이라 더 넉넉합니다. */
	private static final int MAX_WIDE_DIFF_CHARS = 60000;

	/** 앞뒤 줄 수를 정하지 않았을 때의 값입니다. */
	private static final int DEFAULT_CONTEXT_LINES = 2;

	/**
	 * <pre>
	 * 폴더 아래 파일들의 지금 상태(스냅샷)를 만들고, 지난번 스냅샷과 비교해 바뀐 파일을 알려 줍니다.
	 * 돌려주는 값: {route, first, changed: [상대경로], snapshot: {상대경로: 내용 해시}, summary: 사람·Agent가 읽을 한 덩어리 글}
	 * - route: first(비교할 지난 것이 없음) / changed(바뀐 파일 있음) / unchanged(바뀐 파일 없음). TOOL step이 routes로 갈 곳을 나눌 때 씁니다
	 * - first: previous가 비어 비교할 것이 없으면 true(changed는 빈 목록)
	 * - changed: 새로 생기거나, 내용이 바뀌거나, 없어진 파일(없어진 것은 "(삭제) 경로")
	 * 결과를 save해 두었다가 다음에 그 snapshot을 previous로 넘기면 "그 사이에 바뀐 것"이 됩니다.
	 * 비교는 내용 해시로 합니다(다시 써도 내용이 같으면 바뀌지 않은 것). 아주 큰 파일만 크기와 수정 시각으로 봅니다.
	 *
	 * copyDir을 주면 무엇이 바뀌었는지(diff)도 만듭니다. 결과에 diff(파일마다 "===== 경로" 아래 unified diff)가 더해집니다.
	 * 이 폴더에 지난번 내용의 사본을 두었다가 다음 호출 때 비교하고, 비교가 끝나면 지금 내용으로 바꿔 둡니다.
	 * Agent의 자기 설명이 아니라 실제로 바뀐 줄을 다음 Agent에게 넘기려는 것입니다(지난 수정이 무엇을 되돌렸는지 보임).
	 * copyDir이 basePath 안에 있으면 스냅샷에서 뺍니다. Agent가 작업 폴더를 뒤지다 옛 사본을 읽지 않게 basePath 밖에 두기를 권합니다.
	 *
	 * excludeFiles를 주면 그 파일들은 보지 않습니다(지난 스냅샷에 있던 것도 뺍니다). 이름만 적으면 어느 폴더에 있든 그 이름의 파일이고,
 * /가 든 값은 basePath 기준 상대경로 하나입니다. 작업 폴더 안에 생기는 보고용 파일이 바뀐 것으로 잡히지 않게 할 때 씁니다.
 *
 * only를 주면 그 파일들만 비교합니다(지난 스냅샷에서도 그것만 봄). 큰 폴더를 본 스냅샷을 그대로 두고 "코드만 바뀌었는가"처럼 좁혀 물을 때 씁니다.
	 *
	 * optional이 true면 폴더가 아직 없어도 빈 폴더로 봅니다. 첫 결과가 생기기 전의 상태를 남겨 둘 때 씁니다.
	 *
	 * keepCopy가 true면 사본을 바꾸지 않고 비교만 합니다. 작업을 시작할 때 만든 사본과 여러 번 견줄 때 씁니다.
	 *
	 * YAML 예: 지난 검증 뒤로 작업 폴더에서 바뀐 파일
	 *   tool: fileChanges
	 *   with: { basePath: "${input}/work", previous: "${state.workChanges.snapshot:}", excludeDirs: compile-check }
	 *   save: workChanges
	 * </pre>
	 *
	 * @param basePath    볼 폴더의 절대경로
	 * @param previous    지난번 결과의 snapshot. 처음이면 비움
	 * @param excludeDirs 보지 않을 폴더 이름(쉼표로 여럿). 빌드 결과처럼 매번 바뀌는 폴더를 뺀다
	 */
	public Map<String, Object> fileChanges(String basePath, Object previous, String excludeDirs) {
		return this.fileChanges(basePath, previous, excludeDirs, null, null);
	}

	/** 볼 파일을 좁히지 않는 호출입니다. */
	public Map<String, Object> fileChanges(String basePath, Object previous, String excludeDirs, String copyDir) {
		return this.fileChanges(basePath, previous, excludeDirs, copyDir, null);
	}

	/** 뺄 파일을 적지 않는 호출입니다. */
	public Map<String, Object> fileChanges(String basePath, Object previous, String excludeDirs, String copyDir, String only) {
		return this.fileChanges(basePath, previous, excludeDirs, copyDir, only, null);
	}

	/** 폴더가 꼭 있어야 하는 호출입니다. */
	public Map<String, Object> fileChanges(String basePath, Object previous, String excludeDirs, String copyDir, String only, String excludeFiles) {
		return this.fileChanges(basePath, previous, excludeDirs, copyDir, only, excludeFiles, null, null);
	}

	@ReplaySafe(read = { "basePath" }, write = { "copyDir" })
	@Tool(description = "폴더 아래 파일의 스냅샷을 만들고 지난 스냅샷(previous)과 비교해 바뀐 파일을 {route, first, changed, snapshot, summary, diff}로 돌려준다. route는 first, changed, unchanged 가운데 하나다. diff는 copyDir을 줄 때만.")
	public Map<String, Object> fileChanges(
			@ToolParam(description = "볼 폴더의 절대경로") String basePath,
			@ToolParam(required = false, description = "지난번 결과의 snapshot({상대경로: 해시}). 처음이면 비움") Object previous,
			@ToolParam(required = false, description = "보지 않을 폴더 이름. 쉼표로 여럿") String excludeDirs,
			@ToolParam(required = false, description = "지난 내용의 사본을 둘 폴더의 절대경로. 주면 바뀐 파일의 diff를 만든다") String copyDir,
			@ToolParam(required = false, description = "이것만 비교한다. basePath 기준 상대경로(폴더는 /로 끝)를 쉼표로 여럿. 비우면 모두") String only,
			@ToolParam(required = false, description = "보지 않을 파일. basePath 기준 상대경로나 파일 이름을 쉼표로 여럿. 이름만 주면 어느 폴더든 그 이름의 파일") String excludeFiles,
			@ToolParam(required = false, description = "true면 폴더가 아직 없어도 실패하지 않고 빈 폴더로 본다") Boolean optional,
			@ToolParam(required = false, description = "true면 copyDir의 사본과 비교만 하고 사본을 바꾸지 않는다. 사본이 없으면 diff를 만들지 않는다") Boolean keepCopy) {
		boolean exists = basePath != null && !basePath.isBlank() && new File(basePath.trim()).isDirectory();
		if (!exists && (basePath == null || basePath.isBlank() || !Boolean.TRUE.equals(optional))) {
			return this.fail("폴더가 없습니다: " + basePath);
		}
		List<String> excluded = new ArrayList<>();
		if (excludeDirs != null) {
			for (String name : excludeDirs.split(",")) {
				if (!name.isBlank()) {
					excluded.add(name.trim());
				}
			}
		}
		File root = new File(basePath.trim());
		File copyRoot = copyDir == null || copyDir.isBlank() ? null : new File(copyDir.trim());
		Map<String, String> snapshot = new TreeMap<>();
		try {
			if (exists) {
				collect(root, root, excluded, copyRoot, snapshot);
			}
		} catch (IOException e) {
			return this.fail("파일을 읽지 못했습니다: " + e.getMessage());
		}
		// 빈 스냅샷은 그때 파일이 하나도 없었다는 뜻이라, 비교할 것이 없는 처음과 다릅니다
		boolean first = !(previous instanceof Map);
		List<String> changed = new ArrayList<>();
		keepSelected(snapshot.keySet(), only);
		dropExcluded(snapshot.keySet(), excludeFiles);
		if (!first) {
			Map<?, ?> before = new LinkedHashMap<>((Map<?, ?>) previous);
			keepSelected(before.keySet(), only);
			dropExcluded(before.keySet(), excludeFiles);
			for (Map.Entry<String, String> entry : snapshot.entrySet()) {
				Object old = before.get(entry.getKey());
				if (old == null || !old.toString().equals(entry.getValue())) {
					changed.add(entry.getKey());
				}
			}
			for (Object key : before.keySet()) {
				if (!snapshot.containsKey(String.valueOf(key))) {
					changed.add(DELETED_MARK + key);
				}
			}
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("route", first ? "first" : (changed.isEmpty() ? "unchanged" : "changed"));
		result.put("first", first);
		result.put("changed", changed);
		result.put("snapshot", snapshot);
		result.put("summary", summary(first, changed));
		boolean keeping = Boolean.TRUE.equals(keepCopy);
		if (copyRoot != null && (!keeping || copyRoot.isDirectory())) {
			try {
				if (!first) {
					result.put("diff", diffText(root, copyRoot, changed));
				}
				if (!keeping) {
					refreshCopy(root, copyRoot, snapshot.keySet());
				}
			} catch (IOException e) {
				// diff는 덧붙이는 정보라, 만들지 못해도 바뀐 파일 목록은 그대로 돌려준다
				result.put("diff", "diff를 만들지 못했습니다: " + e.getMessage());
			}
		}
		return result;
	}

	/**
	 * <pre>
	 * 겹쳐 쓸 폴더(overlayDir)가 원본 폴더(baseDir)의 무엇을 바꾸는지 보여 줍니다.
	 * overlayDir에는 바꾼 파일만 "원본 기준 같은 상대경로"로 들어 있고, 지울 파일은 deleteList 파일에 한 줄에 하나씩 적혀 있습니다.
	 * 돌려주는 값: {route, changed: [내용이 달라진 기존 파일], added: [원본에 없는 새 파일], deleted: [지우는 기존 파일], diff}
	 * - route: changed(기존 파일을 고치거나 지움) / unchanged(새 파일만 있거나 아무것도 없음)
	 * - diff: 고친 파일과 지우는 파일만 "===== 경로" 아래 unified diff. 새 파일은 이전 동작이 없어서 목록에만 둡니다.
	 *
	 * YAML 예: 개발 결과가 기존 코드의 어느 줄을 바꿨는지
	 *   tool: overlayDiff
	 *   with: { baseDir: "${state.sourceRoot}", overlayDir: "${input}/dev-resources", deleteList: "${input}/dev-resources/_delete-files.txt" }
	 *
	 * 바뀐 줄만으로는 판단할 수 없는 Agent에게 줄 때는 contextLines와 includeAdded로 둘레의 코드와 새 파일까지 함께 담습니다.
	 * 담지 않으면 Agent가 파일을 하나씩 열어 보고, 생각하다가 파일을 더 달라고 할 때마다 같은 생각을 처음부터 다시 합니다.
	 * 글이 길어 상한을 넘으면 앞뒤 줄 수를 줄여 다시 만듭니다. 바뀐 줄이 잘리는 것보다 둘레가 좁은 편이 낫기 때문입니다.
	 * </pre>
	 *
	 * @param baseDir    원본 폴더의 절대경로
	 * @param overlayDir 바꾼 파일이 든 폴더의 절대경로
	 * @param deleteList 지울 파일 목록 파일의 절대경로. 없으면 지우는 파일이 없는 것
	 * @param only       이 파일들만 봅니다(원본 기준 상대경로). 비우면 모두
	 * @param contextLines 바뀐 줄 앞뒤로 함께 담을 줄 수. 비우면 2
	 * @param includeAdded true면 새 파일의 내용도 diff 뒤에 담습니다
	 */
	@ReplaySafe(read = { "baseDir", "overlayDir", "deleteList" })
	@Tool(description = "overlayDir(원본 기준 같은 경로로 바꾼 파일만 든 폴더)를 원본 baseDir와 비교해 {route, changed, added, deleted, diff}로 돌려준다. route는 changed(기존 파일을 고치거나 지움), unchanged 가운데 하나다.")
	public Map<String, Object> overlayDiff(
			@ToolParam(description = "원본 폴더의 절대경로") String baseDir,
			@ToolParam(description = "바꾼 파일이 든 폴더의 절대경로") String overlayDir,
			@ToolParam(required = false, description = "지울 파일 목록(한 줄에 상대경로 하나) 파일의 절대경로") String deleteList,
			@ToolParam(required = false, description = "이 파일들만 본다(원본 기준 상대경로 목록). 비우면 모두") List<String> only,
			@ToolParam(required = false, description = "바뀐 줄 앞뒤로 함께 담을 줄 수. 비우면 2") Integer contextLines,
			@ToolParam(required = false, description = "true면 새 파일의 내용도 diff 뒤에 담는다") Boolean includeAdded) {
		if (baseDir == null || baseDir.isBlank() || !new File(baseDir.trim()).isDirectory()) {
			return this.fail("폴더가 없습니다: " + baseDir);
		}
		if (overlayDir == null || overlayDir.isBlank() || !new File(overlayDir.trim()).isDirectory()) {
			return this.fail("폴더가 없습니다: " + overlayDir);
		}
		File base = new File(baseDir.trim());
		File overlay = new File(overlayDir.trim());
		File deleteFile = deleteList == null || deleteList.isBlank() ? null : new File(deleteList.trim());
		int context = contextLines == null || contextLines.intValue() < 0 ? DEFAULT_CONTEXT_LINES : contextLines.intValue();
		boolean wide = context > DEFAULT_CONTEXT_LINES || Boolean.TRUE.equals(includeAdded);
		int limit = wide ? MAX_WIDE_DIFF_CHARS : MAX_DIFF_CHARS;
		try {
			Map<String, Object> result = this.overlay(base, overlay, deleteFile, only, context, limit);
			while (context > DEFAULT_CONTEXT_LINES && String.valueOf(result.get("diff")).length() > limit) {
				context = Math.max(DEFAULT_CONTEXT_LINES, context / 3);
				result = this.overlay(base, overlay, deleteFile, only, context, limit);
			}
			StringBuilder text = new StringBuilder(String.valueOf(result.get("diff")));
			if (text.length() > limit) {
				text.setLength(limit);
				text.append("\n...(diff가 길어 ").append(limit).append("자에서 잘랐습니다. 나머지 파일은 직접 읽어 보십시오)\n");
			}
			if (Boolean.TRUE.equals(includeAdded)) {
				appendAdded(overlay, (List<?>) result.get("added"), text, limit);
			}
			result.put("diff", text.toString());
			return result;
		} catch (IOException e) {
			return this.fail("파일을 읽지 못했습니다: " + e.getMessage());
		}
	}

	/** 새 파일의 내용을 diff 뒤에 붙입니다. 상한을 넘는 파일은 이름만 알립니다. */
	private static void appendAdded(File overlay, List<?> added, StringBuilder text, int limit) throws IOException {
		for (Object path : added) {
			File file = new File(overlay, String.valueOf(path));
			text.append("===== ").append(path).append(" (새 파일)\n");
			if (file.length() > DIFF_FILE_LIMIT_BYTES || isBinary(file) || text.length() + file.length() > limit) {
				text.append("(길거나 글 파일이 아니라 넣지 않았습니다. 필요하면 직접 읽어 보십시오)\n");
				continue;
			}
			String body = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
			String[] lines = body.split("\n");
			text.append("@@ -0,0 +1,").append(lines.length).append(" @@\n");
			for (String line : lines) {
				text.append('+').append(line).append('\n');
			}
		}
	}

	/** overlayDiff의 본체입니다. diff는 자르지 않되, 상한을 넘은 뒤의 파일은 더 붙이지 않습니다. */
	private Map<String, Object> overlay(File base, File overlay, File deleteFile, List<String> only, int context, int limit) throws IOException {
		List<String> changed = new ArrayList<>();
		List<String> added = new ArrayList<>();
		List<String> deleted = new ArrayList<>();
		StringBuilder text = new StringBuilder();
		boolean full = false;
		Map<String, String> files = new TreeMap<>();
		collect(overlay, overlay, List.of(), null, files);
		for (String path : files.keySet()) {
			File now = new File(overlay, path);
			File old = new File(base, path);
			if (deleteFile != null && sameFile(now, deleteFile) || only != null && !only.isEmpty() && !only.contains(path)) {
				continue;
			}
			if (!old.isFile()) {
				added.add(path);
			} else if (Files.mismatch(old.toPath(), now.toPath()) >= 0) {
				String body;
				if (now.length() > DIFF_FILE_LIMIT_BYTES || old.length() > DIFF_FILE_LIMIT_BYTES || isBinary(now)) {
					body = "(크거나 글 파일이 아니라 diff를 만들지 않습니다)\n";
				} else {
					// 원본이 UTF-8이 아니어도 읽히게 ISO-8859-1로 읽지 않고, 깨진 글자만 대체 문자로 둔다
					body = LineDiff.diff(new String(Files.readAllBytes(old.toPath()), StandardCharsets.UTF_8), new String(Files.readAllBytes(now.toPath()), StandardCharsets.UTF_8), context);
					if (body.isEmpty()) {
						continue; // 줄바꿈 문자만 다른 것
					}
				}
				changed.add(path);
				if (!full) {
					text.append("===== ").append(path).append('\n').append(body);
					full = text.length() > limit;
				}
			}
		}
		if (deleteFile != null && deleteFile.isFile()) {
			for (String line : Files.readAllLines(deleteFile.toPath(), StandardCharsets.UTF_8)) {
				String path = line.trim().replace('\\', '/');
				if (path.isEmpty() || path.startsWith("/") || Arrays.asList(path.split("/")).contains("..") || !new File(base, path).isFile()
						|| only != null && !only.isEmpty() && !only.contains(path)) {
					continue;
				}
				deleted.add(path);
				if (!full) {
					text.append("===== ").append(path).append("\n(이 파일을 지웁니다)\n");
				}
			}
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("route", changed.isEmpty() && deleted.isEmpty() ? "unchanged" : "changed");
		result.put("changed", changed);
		result.put("added", added);
		result.put("deleted", deleted);
		result.put("diff", text.toString());
		return result;
	}

	/** 바뀐 파일마다 사본(지난 내용)과 지금 내용의 diff를 이어 붙입니다. 전체가 MAX_DIFF_CHARS를 넘으면 자릅니다. */
	private static String diffText(File root, File copyRoot, List<String> changed) throws IOException {
		StringBuilder text = new StringBuilder();
		for (String path : changed) {
			String body;
			if (path.startsWith(DELETED_MARK)) {
				body = "(이 파일이 없어졌습니다)\n";
				path = path.substring(DELETED_MARK.length());
			} else {
				File now = new File(root, path);
				File old = new File(copyRoot, path);
				if (now.length() > DIFF_FILE_LIMIT_BYTES || isBinary(now)) {
					body = "(크거나 글 파일이 아니라 diff를 만들지 않습니다)\n";
				} else {
					String before = old.isFile() ? Files.readString(old.toPath(), StandardCharsets.UTF_8) : "";
					body = (old.isFile() ? "" : "(새 파일이거나 지난 내용이 없습니다)\n") + LineDiff.diff(before, Files.readString(now.toPath(), StandardCharsets.UTF_8));
				}
			}
			text.append("===== ").append(path).append('\n').append(body);
			if (text.length() > MAX_DIFF_CHARS) {
				text.setLength(MAX_DIFF_CHARS);
				text.append("\n...(diff가 길어 ").append(MAX_DIFF_CHARS).append("자에서 잘랐습니다. 나머지 파일은 직접 읽어 보십시오)\n");
				break;
			}
		}
		return text.toString();
	}

	/** 사본 폴더를 비우고 지금 글 파일들을 복사해 둡니다(다음 호출의 "지난 내용"). */
	private static void refreshCopy(File root, File copyRoot, java.util.Set<String> paths) throws IOException {
		if (copyRoot.exists()) {
			org.springframework.util.FileSystemUtils.deleteRecursively(copyRoot);
		}
		for (String path : paths) {
			File source = new File(root, path);
			if (source.length() > DIFF_FILE_LIMIT_BYTES || isBinary(source)) {
				continue;
			}
			File target = new File(copyRoot, path);
			target.getParentFile().mkdirs();
			Files.copy(source.toPath(), target.toPath());
		}
	}

	/** 앞부분에 NUL 바이트가 있으면 글 파일이 아닌 것으로 봅니다. */
	private static boolean isBinary(File file) throws IOException {
		byte[] head = new byte[8192];
		int read;
		try (java.io.InputStream in = Files.newInputStream(file.toPath())) {
			read = in.read(head);
		}
		for (int i = 0; i < read; i++) {
			if (head[i] == 0) {
				return true;
			}
		}
		return false;
	}

	/** 바뀐 파일 목록을 읽기 좋은 글로 만듭니다. */
	private static String summary(boolean first, List<String> changed) {
		if (first) {
			return "처음 확인이라 비교할 지난 스냅샷이 없습니다.";
		}
		if (changed.isEmpty()) {
			return "지난 스냅샷 뒤로 바뀐 파일이 없습니다.";
		}
		StringBuilder text = new StringBuilder("지난 스냅샷 뒤로 바뀐 파일 " + changed.size() + "개:");
		for (int i = 0; i < changed.size() && i < MAX_LISTED_CHANGES; i++) {
			text.append("\n- ").append(changed.get(i));
		}
		if (changed.size() > MAX_LISTED_CHANGES) {
			text.append("\n- ...외 ").append(changed.size() - MAX_LISTED_CHANGES).append("개");
		}
		return text.toString();
	}

	/** 폴더 아래 파일을 "상대경로 → 해시"로 모읍니다. 뺄 폴더는 들어가지 않습니다. */
	/** only에 걸리지 않는 경로를 뺍니다. only가 비었거나, 적힌 파일이거나 적힌 폴더(/로 끝) 아래면 남깁니다. */
	private static void keepSelected(Set<?> paths, String only) {
		for (Iterator<?> it = paths.iterator(); it.hasNext();) {
			if (!selected(String.valueOf(it.next()), only)) {
				it.remove();
			}
		}
	}

	/** excludeFiles에 걸리는 경로를 뺍니다. /가 없는 값은 파일 이름이라 어느 폴더에 있든 걸립니다. */
	private static void dropExcluded(Set<?> paths, String excludeFiles) {
		if (excludeFiles == null || excludeFiles.isBlank()) {
			return;
		}
		String[] items = excludeFiles.split(",");
		for (Iterator<?> it = paths.iterator(); it.hasNext();) {
			String path = String.valueOf(it.next());
			String fileName = path.substring(path.lastIndexOf('/') + 1);
			for (String item : items) {
				String excluded = item.trim().replace('\\', '/');
				if (excluded.indexOf('/') < 0 ? fileName.equals(excluded) : path.equals(excluded)) {
					it.remove();
					break;
				}
			}
		}
	}

	private static boolean selected(String path, String only) {
		if (only == null || only.isBlank()) {
			return true;
		}
		for (String item : only.split(",")) {
			String name = item.trim();
			if (name.endsWith("/") ? path.startsWith(name) : path.equals(name)) {
				return true;
			}
		}
		return false;
	}

	private static void collect(File root, File dir, List<String> excluded, File copyRoot, Map<String, String> snapshot) throws IOException {
		File[] children = dir.listFiles();
		if (children == null) {
			return;
		}
		Arrays.sort(children);
		for (File child : children) {
			if (child.isDirectory()) {
				if (!excluded.contains(child.getName()) && !(copyRoot != null && sameFile(child, copyRoot))) {
					collect(root, child, excluded, copyRoot, snapshot);
				}
			} else if (child.isFile()) {
				String relative = root.toPath().relativize(child.toPath()).toString().replace('\\', '/');
				snapshot.put(relative, fingerprint(child));
			}
		}
	}

	/** 파일 하나의 해시입니다. 아주 큰 파일은 크기와 수정 시각입니다. */
	/** 두 경로가 같은 폴더인지 봅니다(상대경로·대소문자 표기가 달라도). */
	private static boolean sameFile(File a, File b) throws IOException {
		return a.getCanonicalFile().equals(b.getCanonicalFile());
	}

	private static String fingerprint(File file) throws IOException {
		if (file.length() > HASH_LIMIT_BYTES) {
			return "size:" + file.length() + ",modified:" + file.lastModified();
		}
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			return HexFormat.of().formatHex(digest.digest(Files.readAllBytes(file.toPath()))).substring(0, 16);
		} catch (NoSuchAlgorithmException e) {
			throw new IOException(e);
		}
	}
}
