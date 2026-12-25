package net.dstone.ai.tools.remediation;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import net.dstone.ai.tools.data.DataLogic;

/**
 * <pre>
 * 묶음 파일({..., groups: [...]})을 읽고 쓰고, 조건에 맞는 묶음을 고릅니다.
 * 조건(where)은 filterList와 같습니다: 필드(a.b처럼 안쪽도 됨)와 값이 모두 같아야 합니다.
 * </pre>
 */
public final class GroupDocument {

	private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

	private GroupDocument() {
	}

	/** 묶음 파일을 읽습니다. groups 목록이 없으면 IllegalArgumentException입니다. */
	@SuppressWarnings("unchecked")
	public static Map<String, Object> read(File file) throws IOException {
		Map<String, Object> document = MAPPER.readValue(file, Map.class);
		if (!(document.get("groups") instanceof List)) {
			throw new IllegalArgumentException("묶음 파일에 groups 목록이 없습니다: " + file);
		}
		return document;
	}

	public static void write(File file, Object document) throws IOException {
		Files.createDirectories(file.getAbsoluteFile().getParentFile().toPath());
		Files.writeString(file.toPath(), MAPPER.writeValueAsString(document), StandardCharsets.UTF_8);
	}

	/** 문서의 묶음 목록 */
	@SuppressWarnings("unchecked")
	public static List<Map<String, Object>> groups(Map<String, Object> document) {
		return (List<Map<String, Object>>) document.get("groups");
	}

	/** where에 맞는 묶음만 고릅니다. where가 없으면 모두입니다. */
	@SuppressWarnings("unchecked")
	public static List<Map<String, Object>> select(List<Map<String, Object>> groups, Map<String, Object> where) {
		if (where == null || where.isEmpty()) {
			return groups;
		}
		List<Map<String, Object>> selected = new ArrayList<Map<String, Object>>();
		for (Object group : DataLogic.filter(new ArrayList<Object>(groups), where, null, null, null, null, null)) {
			selected.add((Map<String, Object>) group);
		}
		return selected;
	}

	/** 점으로 이은 필드의 값. 없으면 null입니다. */
	public static Object get(Object item, String field) {
		Object current = item;
		for (String name : field.split("\\.")) {
			current = current instanceof Map ? ((Map<?, ?>) current).get(name) : null;
		}
		return current;
	}

	/** 값이 없거나 빈 글자, 빈 목록, 빈 맵인지 봅니다. */
	public static boolean isEmpty(Object value) {
		if (value instanceof List) {
			return ((List<?>) value).isEmpty();
		}
		if (value instanceof Map) {
			return ((Map<?, ?>) value).isEmpty();
		}
		return value == null || String.valueOf(value).isBlank();
	}

	/** 뒤 step에 넘길 작은 묶음: ids(검출 id 전부)처럼 긴 칸은 뺍니다. */
	public static Map<String, Object> brief(Map<String, Object> group) {
		Map<String, Object> brief = new LinkedHashMap<String, Object>(group);
		for (String name : new String[] { "ids", "groupKey", "originalCount", "tools" }) {
			brief.remove(name);
		}
		return brief;
	}

}
