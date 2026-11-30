package net.dstone.ai.runtime.replay;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.runtime.workflow.snapshot.StepSnapshotRecorder;

/**
 * <pre>
 * step 스냅숏 폴더(StepSnapshotRecorder)를 화면에 보낼 모양으로 읽습니다. 읽기만 합니다.
 * 파일 내용은 파일마다, 그리고 합쳐서 상한까지만 담습니다. 응답 하나에 한 객체를 씁니다.
 * </pre>
 */
class ReplayRecordView {

	/** 파일 하나에서 담는 최대 바이트 */
	private static final int MAX_FILE_BYTES = 200 * 1024;

	/** 응답 하나에 담는 파일 내용의 최대 글자 수 합 */
	private static final int MAX_TOTAL_CHARS = 3 * 1024 * 1024;

	private static final ObjectMapper JSON = new ObjectMapper();

	private int used;

	/**
	 * <pre>
	 * 스냅숏 하나를 읽습니다: {name, round, startedAt, endedAt, input, output, error, inputs, trace, toolCounts, changes, reads, truncated}
	 * trace가 없는 예전 스냅숏은 tools.json의 호출 목록(결과 없음)을 trace 자리에 담고 oldFormat을 true로 둡니다.
	 * </pre>
	 */
	@SuppressWarnings("unchecked")
	Map<String, Object> read(Path dir, Map<String, Object> manifest) throws IOException {
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("name", dir.getFileName().toString());
		for (String key : new String[] { "round", "startedAt", "endedAt", "error", "inputs", "truncated" }) {
			result.put(key, manifest.get(key));
		}
		result.put("input", json(dir.resolve(StepSnapshotRecorder.INPUT_FILE)));
		result.put("output", json(dir.resolve(StepSnapshotRecorder.OUTPUT_FILE)));
		Object trace = json(dir.resolve(StepSnapshotRecorder.TRACE_FILE));
		result.put("oldFormat", Boolean.valueOf(trace == null));
		if (trace == null) {
			List<Map<String, Object>> calls = new ArrayList<Map<String, Object>>();
			Object tools = json(dir.resolve(StepSnapshotRecorder.TOOLS_FILE));
			if (tools instanceof Map<?, ?> map && map.get("calls") instanceof List<?> list) {
				for (Object item : list) {
					Map<String, Object> call = new LinkedHashMap<String, Object>((Map<String, Object>) item);
					call.put("kind", "tool");
					calls.add(call);
				}
			}
			trace = calls;
		}
		result.put("trace", trace);

		List<Map<String, Object>> files = (List<Map<String, Object>>) manifest.get("files");
		List<Map<String, Object>> changes = (List<Map<String, Object>>) manifest.get("changes");
		if (changes == null) {
			// 예전 스냅숏: 파일 Tool이 쓴 것만 압니다.
			changes = new ArrayList<Map<String, Object>>();
			for (Map<String, Object> file : files == null ? List.<Map<String, Object>>of() : files) {
				if (Boolean.TRUE.equals(file.get("write"))) {
					Map<String, Object> change = new LinkedHashMap<String, Object>(file);
					change.put("status", Boolean.TRUE.equals(file.get("deleted")) ? "deleted" : Boolean.TRUE.equals(file.get("existed")) ? "modified" : "created");
					changes.add(change);
				}
			}
		}
		List<Map<String, Object>> changed = new ArrayList<Map<String, Object>>();
		for (Map<String, Object> change : changes) {
			changed.add(this.change(String.valueOf(change.get("path")), String.valueOf(change.get("status")), stored(dir, change.get("before")), stored(dir, change.get("after"))));
		}
		result.put("changes", changed);

		List<Map<String, Object>> reads = new ArrayList<Map<String, Object>>();
		for (Map<String, Object> file : files == null ? List.<Map<String, Object>>of() : files) {
			if (Boolean.TRUE.equals(file.get("read"))) {
				Map<String, Object> read = new LinkedHashMap<String, Object>();
				read.put("path", file.get("path"));
				this.content(read, "content", stored(dir, file.get("before")));
				reads.add(read);
			}
		}
		result.put("reads", reads);
		return result;
	}

	/** 바뀐 파일 하나: {path, status, before, after}. 내용을 담지 못하면 beforeNote/afterNote에 이유를 둡니다. */
	Map<String, Object> change(String path, String status, Path before, Path after) throws IOException {
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("path", path);
		result.put("status", status);
		this.content(result, "before", before);
		this.content(result, "after", after);
		return result;
	}

	private void content(Map<String, Object> target, String key, Path file) throws IOException {
		target.put(key, null);
		if (file == null || !Files.isRegularFile(file)) {
			return;
		}
		long size = Files.size(file);
		if (size > MAX_FILE_BYTES) {
			target.put(key + "Note", "파일이 커서(" + (size / 1024) + "KB) 내용을 싣지 않았습니다");
			return;
		}
		if (this.used + size > MAX_TOTAL_CHARS) {
			target.put(key + "Note", "화면에 싣는 양이 상한을 넘어 내용을 싣지 않았습니다");
			return;
		}
		String text = decode(Files.readAllBytes(file));
		if (text == null) {
			target.put(key + "Note", "글자 파일이 아닙니다(" + size + "바이트)");
			return;
		}
		this.used += text.length();
		target.put(key, text);
	}

	/** 보관 경로를 스냅숏 폴더 안의 파일로 바꿉니다. 폴더 밖을 가리키면 null입니다. */
	static Path stored(Path dir, Object relative) {
		if (relative == null) {
			return null;
		}
		Path result = dir.resolve(String.valueOf(relative)).normalize();
		return result.startsWith(dir) ? result : null;
	}

	static Object json(Path file) throws IOException {
		return Files.isRegularFile(file) ? JSON.readValue(file.toFile(), Object.class) : null;
	}

	/** UTF-8, 아니면 MS949로 읽습니다. 둘 다 아니거나 NUL이 있으면 null입니다. */
	private static String decode(byte[] bytes) {
		for (byte b : bytes) {
			if (b == 0) {
				return null;
			}
		}
		for (Charset charset : new Charset[] { StandardCharsets.UTF_8, Charset.forName("MS949") }) {
			try {
				return charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
			} catch (CharacterCodingException e) {
				// 다음 글자셋으로
			}
		}
		return null;
	}

}
