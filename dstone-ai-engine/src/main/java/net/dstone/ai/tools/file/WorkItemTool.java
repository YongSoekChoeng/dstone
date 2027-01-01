package net.dstone.ai.tools.file;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;

/**
 * <pre>
 * 할 일 목록(JSON 원본의 목록)을 하나씩 끝내 가는 Workflow를 위한 Tool입니다. 어느 Workflow에서나 TOOL step으로 부릅니다.
 *
 *   nextItems    다음에 할 항목을 고른다(하나, 또는 남은 것 모두)
 *   closeItems   끝난 항목을 완료로 적는다
 *   markTouched  지난 확인 목록에서 이번에 바뀐 파일을 함께 쓰는 줄을 표시한다
 *
 * 완료로 적을 때 그 항목이 어떤 내용이었는지 지문(doneKey)을 함께 남깁니다. nextItems는 고르기 전에 지문을 다시 계산해 보고,
 * 다르면 끝낸 뒤에 할 일의 내용이 바뀐 것이므로 그 항목을 다시 엽니다. 무엇이 바뀌었는지를 Agent의 판단에 맡기지 않으려는 것입니다.
 *
 * 지문에 넣을 것은 compare로 정합니다.
 *   compare:
 *     fields: [purpose, files]            # 항목 자신의 칸
 *     refField: changeRefs                # 항목이 가리키는 다른 원본의 ID가 든 칸(선택)
 *     matchField: behaviors               # refField 대신, 이 칸의 값이 하나라도 겹치는 다른 원본의 항목을 잇는다(선택)
 *                                         # 다른 원본의 항목에 이 칸이 비어 있으면 모든 항목에 잇는다(함께 쓰는 것)
 *     source: /작업폴더/design.json        # 그 다른 원본
 *     lists: [changes, ddl]               # 그 원본에서 ID를 찾을 목록들(항목의 id 칸)
 *     sourceFields: [file, after, sql]    # 가리킨 항목에서 지문에 넣을 칸
 *     sourceFile: file                    # 가리킨 항목에서 다루는 파일이 적힌 칸(선택). 항목의 files에 더한다
 * 두 Tool에 같은 compare를 넘겨야 합니다. 비우면 지문을 쓰지 않고 상태만 봅니다.
 * </pre>
 */
@AiTool(stepOnly = true)
public class WorkItemTool {

	public static final String ROUTE_ITEMS = "items";
	public static final String ROUTE_NONE = "none";
	public static final String ROUTE_MARKED = "marked";
	/** markTouched가 확인 목록을 만든 뒤로 바뀐 파일을 모아 두는 칸 */
	private static final String CHANGED = "changed";

	/** 완료로 적을 때 남기는 지문의 칸 이름 */
	public static final String DONE_KEY = "doneKey";

	private static final String ID = "id";
	private static final String STATUS = "status";
	private static final String NOTE = "note";

	private static final ObjectMapper MAPPER = new ObjectMapper();

	/**
	 * <pre>
	 * 다음에 할 항목을 골라 {route: items|none, items, refs, ids, titles, files, writable, later, total, done, reopened, last, all, summary}로 돌려줍니다.
	 *   items     고른 항목(지문 칸은 뺌)
	 *   refs      고른 항목이 가리키는 다른 원본의 항목(compare.source)
	 *   titles    사람이 읽을 이름(ID와 목적)
	 *   files     고른 항목이 다루는 파일(가리키는 항목의 파일 포함)
	 *   writable  files에 이미 끝난 항목의 파일을 더한 것(차례가 오지 않은 항목의 파일은 없음)
	 *   reopened  끝낸 뒤에 내용이 바뀌어 이번에 다시 연 항목의 ID
	 *   later     이번에 고르지 않은 남은 항목
	 *   last      고른 것을 끝내면 남는 항목이 없는가
	 *   all       목록의 항목을 모두 골랐는가
	 *
	 * 목록 순서대로 보고, 먼저 끝나야 하는 항목(dependsOn)이 모두 끝난 첫 항목을 고릅니다.
	 * 서로 물려 있어 그런 항목이 없으면 첫 미완료 항목을 고릅니다. 목록을 잘못 적었다고 작업이 멈추지 않게 하려는 것입니다.
	 * 다루는 파일이 없는 항목(다른 곳에 반영하기만 하는 것)은 만들 것이 없으므로 따로 고르지 않고 이번에 고른 항목에 붙입니다.
	 * mode가 allModes 가운데 하나면 남은 항목을 모두, includeDone이면 끝난 항목까지 모두 고릅니다.
	 * </pre>
	 */
	@ReplaySafe(read = { "filePath", "compare" }, write = { "filePath" })
	@Tool(description = "filePath의 JSON 원본에 있는 할 일 목록(list)에서 다음에 할 항목을 고른다. {route: items|none, items, refs, ids, titles, files, writable, later, total, done, reopened, last, all, summary}. "
		+ "완료 뒤에 내용이 바뀐 항목은 다시 연다.")
	public Map<String, Object> nextItems(
			@ToolParam(description = "할 일 목록이 든 JSON 객체 파일의 절대경로") String filePath,
			@ToolParam(description = "목록 이름. 항목마다 id, status, files, dependsOn 칸을 본다") String list,
			@ToolParam(description = "끝난 항목의 status 값") String doneValue,
			@ToolParam(description = "다시 연 항목에 적을 status 값") String openValue,
			@ToolParam(required = false, description = "고르는 방식. allModes에 있는 값이면 남은 항목을 모두 고른다") String mode,
			@ToolParam(required = false, description = "남은 항목을 모두 고르는 mode 값들") List<String> allModes,
			@ToolParam(required = false, description = "true면 끝난 항목까지 모두 고른다") Boolean includeDone,
			@ToolParam(required = false, description = "지문에 넣을 것 {fields, refField 또는 matchField, source, lists, sourceFields, sourceFile}") Map<String, Object> compare) {
		synchronized (FileTool.EDIT_LOCK) {
			try {
				Map<String, Object> document = readObject(filePath);
				List<Map<String, Object>> items = itemsOf(document, list, filePath);
				if (items.isEmpty()) {
					return failure("할 일 목록이 비었습니다(" + list + "): " + filePath);
				}
				Map<String, Map<String, Object>> linked = linkedItems(compare);
				Set<String> done = new LinkedHashSet<String>();
				List<String> reopened = new ArrayList<String>();
				for (Map<String, Object> item : items) {
					if (!doneValue.equals(text(item.get(STATUS)))) {
						continue;
					}
					if (compare != null && !fingerprint(item, compare, linked).equals(text(item.get(DONE_KEY)))) {
						item.put(STATUS, openValue);
						item.remove(DONE_KEY);
						reopened.add(text(item.get(ID)));
						continue;
					}
					done.add(text(item.get(ID)));
				}
				if (!reopened.isEmpty()) {
					write(filePath, document);
				}
				List<Map<String, Object>> picked = new ArrayList<Map<String, Object>>();
				if (Boolean.TRUE.equals(includeDone)) {
					picked.addAll(items);
				} else if (mode != null && allModes != null && allModes.contains(mode.strip())) {
					picked.addAll(open(items, done));
				} else {
					picked.addAll(next(items, done, compare, linked));
				}
				return result(items, picked, done, reopened, compare, linked);
			} catch (IOException | IllegalArgumentException e) {
				return failure(e.getMessage());
			}
		}
	}

	/**
	 * <pre>
	 * ids의 항목을 완료로 적고 지문을 남깁니다. notes({item: 항목 ID, text})가 있으면 그 항목의 note 칸에 적습니다.
	 * notes에 없는 항목의 note는 그대로 둡니다. 목록에 없는 ID는 적을 곳이 없어 실패로 알립니다.
	 * </pre>
	 */
	@ReplaySafe(read = { "filePath", "compare" }, write = { "filePath" })
	@Tool(description = "filePath의 JSON 원본에 있는 할 일 목록(list)에서 ids의 항목을 완료로 적는다. {closed: [...]}를 돌려준다.")
	public Map<String, Object> closeItems(
			@ToolParam(description = "할 일 목록이 든 JSON 객체 파일의 절대경로") String filePath,
			@ToolParam(description = "목록 이름") String list,
			@ToolParam(description = "완료로 적을 항목의 ID들") List<String> ids,
			@ToolParam(description = "끝난 항목의 status 값") String doneValue,
			@ToolParam(required = false, description = "항목에 남길 메모 목록 [{item: 항목 ID, text}]") Object notes,
			@ToolParam(required = false, description = "지문에 넣을 것. nextItems에 넘긴 것과 같아야 한다") Map<String, Object> compare) {
		if (ids == null || ids.isEmpty()) {
			return failure("완료로 적을 항목의 ID(ids)가 없습니다.");
		}
		synchronized (FileTool.EDIT_LOCK) {
			try {
				Map<String, Object> document = readObject(filePath);
				List<Map<String, Object>> items = itemsOf(document, list, filePath);
				Map<String, Map<String, Object>> linked = linkedItems(compare);
				Map<String, String> noteOf = notesByItem(notes);
				List<String> closed = new ArrayList<String>();
				for (Map<String, Object> item : items) {
					String id = text(item.get(ID));
					if (!ids.contains(id)) {
						continue;
					}
					item.put(STATUS, doneValue);
					if (noteOf.containsKey(id)) {
						item.put(NOTE, noteOf.get(id));
					}
					if (compare != null) {
						item.put(DONE_KEY, fingerprint(item, compare, linked));
					}
					closed.add(id);
				}
				List<String> unknown = new ArrayList<String>(ids);
				unknown.removeAll(closed);
				if (!unknown.isEmpty()) {
					return failure("목록에 없는 항목이라 완료로 적지 않았습니다: " + String.join(", ", unknown));
				}
				write(filePath, document);
				Map<String, Object> result = new LinkedHashMap<String, Object>();
				result.put("closed", closed);
				return result;
			} catch (IOException | IllegalArgumentException e) {
				return failure(e.getMessage());
			}
		}
	}

	/**
	 * <pre>
	 * 이번에 바뀐 파일(changed)을 함께 쓰는 '끝난 항목'을 찾습니다. {items, ids, files}를 돌려줍니다.
	 *   items  겹친 끝난 항목. 항목의 칸에 touched(겹친 파일)를 더한 것
	 *   files  이번 항목(ids)의 파일과 changed를 합친 것. 바뀐 줄을 모을 때 씁니다
	 * 뒤 항목이 앞 항목의 코드를 고쳐도 앞 항목은 '완료' 그대로라, 확인한 것이 깨졌는지 아무도 보지 않았습니다.
	 * 상태는 바꾸지 않습니다. 파일을 함께 쓰는 항목은 많아서, 그때마다 다시 열면 끝나지 않습니다.
	 * </pre>
	 */
	@ReplaySafe(read = { "filePath", "compare" })
	@Tool(description = "filePath의 JSON 원본에 있는 할 일 목록(list)에서, changed의 파일을 함께 쓰는 끝난 항목을 찾아 {items, ids, files}로 돌려준다. ids의 항목은 뺀다. 상태는 바꾸지 않는다.")
	public Map<String, Object> touchedItems(
			@ToolParam(description = "할 일 목록이 든 JSON 객체 파일의 절대경로") String filePath,
			@ToolParam(description = "목록 이름") String list,
			@ToolParam(description = "끝난 항목의 status 값") String doneValue,
			@ToolParam(required = false, description = "이번에 하는 항목의 ID들") List<String> ids,
			@ToolParam(required = false, description = "이번에 바뀐 파일들(항목의 files와 같은 상대경로)") List<String> changed,
			@ToolParam(required = false, description = "nextItems에 넘긴 것과 같은 compare. 가리키는 항목의 파일까지 볼 때 쓴다") Map<String, Object> compare) {
		try {
			Map<String, Map<String, Object>> linked = linkedItems(compare);
			Set<String> changedFiles = new LinkedHashSet<String>();
			for (String file : texts(changed)) {
				changedFiles.add(pathOf(file));
			}
			List<String> own = texts(ids);
			Set<String> files = new LinkedHashSet<String>();
			List<Map<String, Object>> touched = new ArrayList<Map<String, Object>>();
			List<String> touchedIds = new ArrayList<String>();
			for (Map<String, Object> item : itemsOf(readObject(filePath), list, filePath)) {
				String id = text(item.get(ID));
				Set<String> itemFiles = filesOf(item, compare, linked);
				if (own.contains(id)) {
					files.addAll(itemFiles);
					continue;
				}
				List<String> both = new ArrayList<String>();
				for (String file : itemFiles) {
					if (changedFiles.contains(pathOf(file))) {
						both.add(file);
					}
				}
				if (both.isEmpty() || !doneValue.equals(text(item.get(STATUS)))) {
					continue;
				}
				Map<String, Object> copy = new LinkedHashMap<String, Object>(item);
				copy.remove(DONE_KEY);
				copy.put("touched", both);
				touched.add(copy);
				touchedIds.add(id);
			}
			files.addAll(changedFiles);
			Map<String, Object> result = new LinkedHashMap<String, Object>();
			result.put("items", touched);
			result.put("ids", touchedIds);
			result.put("files", new ArrayList<String>(files));
			return result;
		} catch (IOException | IllegalArgumentException e) {
			return failure(e.getMessage());
		}
	}

	/**
	 * <pre>
	 * 지난 답(record)의 확인 목록(field)에서, 줄이 속한 항목(item)이 이번에 바뀐 파일(changed)을 쓰면 touched: true로 표시합니다.
	 *   marked  표시했다. {route, field의 목록}과 keep에 적은 칸만 돌려준다. 지난 답의 나머지 칸은 이번 것이 아니므로 뺀다
	 *   none    표시하지 않았다. mode가 modes에 없거나 확인 목록이 비었다. record를 그대로 돌려준다
	 * 확인 목록을 새로 만들지 않고 이어 쓸 때, 사람이 다시 볼 줄을 알려 주려는 것입니다.
	 * changed에는 확인 목록을 만든 뒤로 바뀐 파일을 모두 모읍니다(지난 답의 changed에 이번 것을 더함). 여러 번 고친 뒤 한꺼번에 살필 때 씁니다.
	 * 파일을 함께 쓴다는 것은 영향이 있을 수 있다는 뜻일 뿐이라 줄을 빼거나 판정하지 않습니다.
	 * 놓치지 않게, 어느 항목의 것인지 모르는 줄이나 changed를 모르는 때에는 모두 touched로 봅니다.
	 * </pre>
	 */
	@ReplaySafe(read = { "filePath", "compare" })
	@Tool(description = "지난 답(record)의 확인 목록(field)에서 이번에 바뀐 파일(changed)을 쓰는 항목의 줄에 touched를 표시한다. {route: marked|none, 목록, changed: 지금까지 바뀐 파일 모두}를 돌려준다. 파일은 바꾸지 않는다.")
	public Map<String, Object> markTouched(
			@ToolParam(description = "할 일 목록이 든 JSON 객체 파일의 절대경로") String filePath,
			@ToolParam(description = "목록 이름") String list,
			@ToolParam(required = false, description = "확인 목록이 든 지난 답. 없으면 route가 none") Object record,
			@ToolParam(description = "record에서 확인 목록이 든 칸 이름. 줄마다 item(항목 ID)을 본다") String field,
			@ToolParam(required = false, description = "표시했을 때 함께 남길 record의 칸 이름들") List<String> keep,
			@ToolParam(required = false, description = "이번에 바뀐 파일들(항목의 files와 같은 상대경로)") List<String> changed,
			@ToolParam(required = false, description = "이번에 어떻게 왔는지") String mode,
			@ToolParam(required = false, description = "표시할 mode 값들. 비우면 언제나 표시한다") List<String> modes,
			@ToolParam(required = false, description = "nextItems에 넘긴 것과 같은 compare. 가리키는 항목의 파일까지 볼 때 쓴다") Map<String, Object> compare) {
		Map<String, Object> before = copyOf(record);
		Object checks = before.get(field);
		boolean wanted = modes == null || modes.isEmpty() || modes.contains(text(mode));
		if (!wanted || !(checks instanceof List) || ((List<?>) checks).isEmpty()) {
			before.put("route", ROUTE_NONE);
			return before;
		}
		try {
			Set<String> changedFiles = new LinkedHashSet<String>();
			for (String file : texts(changed)) {
				changedFiles.add(pathOf(file));
			}
			Map<String, Map<String, Object>> linked = linkedItems(compare);
			Set<String> untouched = new LinkedHashSet<String>();
			for (Map<String, Object> item : itemsOf(readObject(filePath), list, filePath)) {
				boolean touched = changed == null;
				for (String file : filesOf(item, compare, linked)) {
					touched = touched || changedFiles.contains(pathOf(file));
				}
				if (!touched) {
					untouched.add(text(item.get(ID)));
				}
			}
			List<Object> marked = new ArrayList<Object>();
			for (Object check : (List<?>) checks) {
				if (check instanceof Map) {
					Map<String, Object> line = copyOf(check);
					line.put("touched", Boolean.valueOf(!untouched.contains(text(line.get("item")))));
					marked.add(line);
				} else {
					marked.add(check);
				}
			}
			Map<String, Object> result = new LinkedHashMap<String, Object>();
			result.put("route", ROUTE_MARKED);
			for (String name : texts(keep)) {
				if (before.containsKey(name)) {
					result.put(name, before.get(name));
				}
			}
			result.put(field, marked);
			Set<String> all = new LinkedHashSet<String>();
			if (before.get(CHANGED) instanceof List<?> earlier) {
				for (Object file : earlier) {
					all.add(text(file));
				}
			}
			all.addAll(texts(changed));
			if (!all.isEmpty()) {
				result.put(CHANGED, new ArrayList<String>(all));
			}
			return result;
		} catch (IOException | IllegalArgumentException e) {
			return failure(e.getMessage());
		}
	}

	/** 객체가 아니면 빈 것으로 봅니다 */
	private static Map<String, Object> copyOf(Object value) {
		Map<String, Object> copy = new LinkedHashMap<String, Object>();
		if (value instanceof Map) {
			for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
				copy.put(String.valueOf(entry.getKey()), entry.getValue());
			}
		}
		return copy;
	}

	/** 견줄 수 있게 맞춘 경로. 없어진 파일은 fileChanges가 앞에 표시를 붙이므로 뗍니다 */
	private static String pathOf(String file) {
		String path = file.replace('\\', '/').strip();
		return path.startsWith(FileSetTool.DELETED_MARK) ? path.substring(FileSetTool.DELETED_MARK.length()) : path;
	}

	/* ------------------------------ 고르기 ------------------------------ */

	private static List<Map<String, Object>> open(List<Map<String, Object>> items, Set<String> done) {
		List<Map<String, Object>> open = new ArrayList<Map<String, Object>>();
		for (Map<String, Object> item : items) {
			if (!done.contains(text(item.get(ID)))) {
				open.add(item);
			}
		}
		return open;
	}

	/** 앞 항목이 모두 끝난 첫 미완료 항목과, 다루는 파일이 없는 미완료 항목들(목록 순서). 모두 끝났으면 비어 있습니다. */
	private static List<Map<String, Object>> next(List<Map<String, Object>> items, Set<String> done, Map<String, Object> compare, Map<String, Map<String, Object>> linked) {
		Set<String> ended = new LinkedHashSet<String>(done);
		List<Map<String, Object>> open = new ArrayList<Map<String, Object>>();
		List<Map<String, Object>> withoutFiles = new ArrayList<Map<String, Object>>();
		for (Map<String, Object> item : open(items, done)) {
			if (filesOf(item, compare, linked).isEmpty()) {
				withoutFiles.add(item);
				ended.add(text(item.get(ID)));
			} else {
				open.add(item);
			}
		}
		Map<String, Object> next = open.isEmpty() ? null : open.get(0);
		for (Map<String, Object> item : open) {
			boolean ready = true;
			for (String before : texts(item.get("dependsOn"))) {
				// 목록에 없는 ID를 기다리면 영영 차례가 오지 않으므로, 목록에 있는 것만 봅니다
				ready = ready && (ended.contains(before) || !has(items, before));
			}
			if (ready) {
				next = item;
				break;
			}
		}
		List<Map<String, Object>> picked = new ArrayList<Map<String, Object>>();
		for (Map<String, Object> item : items) {
			if (item == next || withoutFiles.contains(item)) {
				picked.add(item);
			}
		}
		return picked;
	}

	/** 항목이 다루는 파일: files 칸과, 가리키는 항목의 파일 칸(compare.sourceFile) */
	private static Set<String> filesOf(Map<String, Object> item, Map<String, Object> compare, Map<String, Map<String, Object>> linked) {
		Set<String> files = new LinkedHashSet<String>(texts(item.get("files")));
		String fileField = compare == null ? "" : text(compare.get("sourceFile"));
		if (!fileField.isEmpty()) {
			for (Map<String, Object> ref : refsOf(item, compare, linked)) {
				files.addAll(texts(ref.get(fileField)));
			}
		}
		return files;
	}

	/** 항목이 가리키는 다른 원본의 항목들 */
	private static List<Map<String, Object>> refsOf(Map<String, Object> item, Map<String, Object> compare, Map<String, Map<String, Object>> linked) {
		List<Map<String, Object>> refs = new ArrayList<Map<String, Object>>();
		if (compare == null) {
			return refs;
		}
		String matchField = text(compare.get("matchField"));
		if (!matchField.isEmpty()) {
			List<String> own = texts(item.get(matchField));
			for (Map<String, Object> target : linked.values()) {
				List<String> values = texts(target.get(matchField));
				if (values.isEmpty() || !java.util.Collections.disjoint(values, own)) {
					refs.add(target);
				}
			}
			return refs;
		}
		for (String id : texts(item.get(text(compare.get("refField"))))) {
			if (linked.containsKey(id)) {
				refs.add(linked.get(id));
			}
		}
		return refs;
	}

	private static boolean has(List<Map<String, Object>> items, String id) {
		for (Map<String, Object> item : items) {
			if (id.equals(text(item.get(ID)))) {
				return true;
			}
		}
		return false;
	}

	private static Map<String, Object> result(List<Map<String, Object>> items, List<Map<String, Object>> picked, Set<String> done, List<String> reopened,
			Map<String, Object> compare, Map<String, Map<String, Object>> linked) {
		List<Map<String, Object>> shown = new ArrayList<Map<String, Object>>();
		List<String> ids = new ArrayList<String>();
		List<String> titles = new ArrayList<String>();
		Set<Map<String, Object>> refs = new LinkedHashSet<Map<String, Object>>();
		Set<String> files = new LinkedHashSet<String>();
		for (Map<String, Object> item : picked) {
			Map<String, Object> copy = new LinkedHashMap<String, Object>(item);
			copy.remove(DONE_KEY);
			shown.add(copy);
			ids.add(text(item.get(ID)));
			titles.add((text(item.get(ID)) + " " + text(item.get("purpose"))).strip());
			files.addAll(filesOf(item, compare, linked));
			refs.addAll(refsOf(item, compare, linked));
		}
		Set<String> writable = new LinkedHashSet<String>(files);
		Set<String> after = new LinkedHashSet<String>(done);
		after.addAll(ids);
		List<Map<String, Object>> later = new ArrayList<Map<String, Object>>();
		for (Map<String, Object> item : items) {
			if (done.contains(text(item.get(ID)))) {
				writable.addAll(filesOf(item, compare, linked));
			} else if (!ids.contains(text(item.get(ID)))) {
				later.add(item);
			}
		}
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("route", picked.isEmpty() ? ROUTE_NONE : ROUTE_ITEMS);
		result.put("items", shown);
		result.put("refs", new ArrayList<Map<String, Object>>(refs));
		result.put("ids", ids);
		result.put("titles", titles);
		result.put("files", new ArrayList<String>(files));
		result.put("writable", new ArrayList<String>(writable));
		result.put("later", later);
		result.put("total", Integer.valueOf(items.size()));
		result.put("done", Integer.valueOf(done.size()));
		result.put("reopened", reopened);
		result.put("last", Boolean.valueOf(after.size() == items.size()));
		result.put("all", Boolean.valueOf(ids.size() == items.size()));
		result.put("summary", "전체 " + items.size() + "개 가운데 " + done.size() + "개 끝남" + (picked.isEmpty() ? "" : ", 이번에 " + picked.size() + "개"));
		return result;
	}

	/* ------------------------------ 지문 ------------------------------ */

	/** compare.source의 lists에 있는 항목을 ID로 찾을 수 있게 모읍니다. 원본을 읽지 못하면 모두 바뀐 것으로 보이므로 실패로 알립니다. */
	private static Map<String, Map<String, Object>> linkedItems(Map<String, Object> compare) throws IOException {
		Map<String, Map<String, Object>> linked = new LinkedHashMap<String, Map<String, Object>>();
		String source = compare == null ? "" : text(compare.get("source"));
		if (source.isEmpty()) {
			return linked;
		}
		Map<String, Object> document = readObject(source);
		for (String list : texts(compare.get("lists"))) {
			if (document.get(list) == null) {
				continue;
			}
			for (Map<String, Object> item : itemsOf(document, list, source)) {
				linked.put(text(item.get(ID)), item);
			}
		}
		return linked;
	}

	private static String fingerprint(Map<String, Object> item, Map<String, Object> compare, Map<String, Map<String, Object>> linked) throws IOException {
		Map<String, Object> basis = new TreeMap<String, Object>();
		basis.put("item", fields(item, texts(compare.get("fields"))));
		Map<String, Object> refs = new TreeMap<String, Object>();
		for (String ref : texts(item.get(text(compare.get("refField"))))) {
			refs.put(ref, "없음");
		}
		for (Map<String, Object> target : refsOf(item, compare, linked)) {
			refs.put(text(target.get(ID)), fields(target, texts(compare.get("sourceFields"))));
		}
		basis.put("refs", refs);
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			return HexFormat.of().formatHex(digest.digest(MAPPER.writeValueAsBytes(basis))).substring(0, 16);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	private static Map<String, Object> fields(Map<String, Object> item, List<String> names) {
		Map<String, Object> picked = new TreeMap<String, Object>();
		for (String name : names) {
			Object value = item.get(name);
			// 빈 목록·빈 글과 칸이 없는 것은 같은 뜻입니다
			if (value != null && !"".equals(value) && !(value instanceof List && ((List<?>) value).isEmpty())) {
				picked.put(name, value);
			}
		}
		return picked;
	}

	/* ------------------------------ 파일과 값 ------------------------------ */

	@SuppressWarnings("unchecked")
	private static Map<String, Object> readObject(String filePath) throws IOException {
		File file = new File(filePath == null ? "" : filePath.strip());
		if (!file.isFile()) {
			throw new IllegalArgumentException("JSON 파일이 없습니다: " + filePath);
		}
		Object value;
		try {
			value = MAPPER.readValue(Files.readString(file.toPath(), StandardCharsets.UTF_8), Object.class);
		} catch (com.fasterxml.jackson.core.JsonProcessingException e) {
			throw new IllegalArgumentException("JSON 모양이 아닙니다(" + e.getOriginalMessage() + "): " + filePath);
		}
		if (!(value instanceof Map)) {
			throw new IllegalArgumentException("JSON 객체가 아닙니다: " + filePath);
		}
		return (Map<String, Object>) value;
	}

	private static void write(String filePath, Map<String, Object> document) throws IOException {
		Files.writeString(new File(filePath.strip()).toPath(), MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(document), StandardCharsets.UTF_8);
	}

	/** 목록의 항목들. 항목이 객체가 아니거나 ID가 비었거나 겹치면 어느 것을 끝냈는지 가릴 수 없어 실패로 알립니다. */
	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> itemsOf(Map<String, Object> document, String list, String filePath) {
		Object value = list == null ? null : document.get(list.strip());
		if (!(value instanceof List)) {
			throw new IllegalArgumentException("목록을 찾지 못했습니다(" + list + "): " + filePath);
		}
		List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
		Set<String> ids = new LinkedHashSet<String>();
		for (Object item : (List<?>) value) {
			String id = item instanceof Map ? text(((Map<?, ?>) item).get(ID)) : "";
			if (id.isEmpty() || !ids.add(id)) {
				throw new IllegalArgumentException("항목의 id가 비었거나 겹칩니다(" + list + (id.isEmpty() ? "" : ", " + id) + "): " + filePath);
			}
			items.add((Map<String, Object>) item);
		}
		return items;
	}

	private static Map<String, String> notesByItem(Object notes) {
		Map<String, String> byItem = new LinkedHashMap<String, String>();
		if (notes instanceof List) {
			for (Object note : (List<?>) notes) {
				String item = note instanceof Map ? text(((Map<?, ?>) note).get("item")) : "";
				String line = note instanceof Map ? text(((Map<?, ?>) note).get("text")) : "";
				if (!item.isEmpty() && !line.isEmpty()) {
					byItem.put(item, byItem.containsKey(item) ? byItem.get(item) + " / " + line : line);
				}
			}
		}
		return byItem;
	}

	private static List<String> texts(Object value) {
		List<String> texts = new ArrayList<String>();
		if (value instanceof List) {
			for (Object one : (List<?>) value) {
				if (!text(one).isEmpty()) {
					texts.add(text(one));
				}
			}
		} else if (!text(value).isEmpty()) {
			texts.add(text(value));
		}
		return texts;
	}

	private static String text(Object value) {
		return value == null ? "" : String.valueOf(value).strip();
	}

	private static Map<String, Object> failure(String message) {
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("success", Boolean.FALSE);
		result.put("message", message);
		return result;
	}

}
