package net.dstone.ai.tools.remediation.format;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * <pre>
 * 형식 부품들이 같이 쓰는 JSON 도우미입니다.
 * </pre>
 */
final class JsonShape {

	private JsonShape() {
	}

	/**
	 * <pre>
	 * JSON 객체 파일의 맨 바깥 칸 이름과 그 값의 종류를 돌려줍니다. 값 안쪽은 읽지 않고 건너뛰어서 큰 파일도 가볍습니다.
	 * JSON 객체가 아니거나 읽지 못하면 빈 맵입니다.
	 * </pre>
	 */
	static Map<String, JsonToken> topFields(File file) {
		Map<String, JsonToken> fields = new LinkedHashMap<String, JsonToken>();
		try (JsonParser parser = new JsonFactory().createParser(file)) {
			if (parser.nextToken() != JsonToken.START_OBJECT) {
				return fields;
			}
			while (parser.nextToken() == JsonToken.FIELD_NAME) {
				String name = parser.currentName();
				fields.put(name, parser.nextToken());
				parser.skipChildren();
			}
		} catch (IOException e) {
			fields.clear();
		}
		return fields;
	}

	/** 칸의 글자 값. 없거나 비었으면 null입니다. */
	static String text(JsonNode node, String field) {
		JsonNode value = node.path(field);
		if (value.isMissingNode() || value.isNull() || value.isContainerNode()) {
			return null;
		}
		String text = value.asText();
		return text.isEmpty() ? null : text;
	}

	/** 칸의 정수 값. 없으면 null입니다. */
	static Integer number(JsonNode node, String field) {
		JsonNode value = node.path(field);
		return value.isNumber() ? Integer.valueOf(value.asInt()) : null;
	}

}
