package net.dstone.ai.tools.file;

import java.io.IOException;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;
import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * Agent가 근거로 적은 "파일 경로·줄·인용"이 실제로 있는지 확인합니다(TOOL step 전용). 지어낸 근거는 뺍니다.
 * 인용은 공백을 하나로 모아 비교하고, 적은 줄의 앞뒤 5줄 안에 있으면 맞는 것으로 봅니다. 줄이 없거나 0이면 파일 전체에서 찾습니다.
 * </pre>
 */
@AiTool(stepOnly = true)
public class EvidenceCheckTool extends BaseObject {

	private static final int AROUND = 5;
	private static final long MAX_BYTES = 5_000_000L;

	@ReplaySafe
	@Tool(description = "근거 목록[{path, line, quote}]에서 실제로 있는 것만 남긴다. {evidence, dropped, confidence}(남은 것이 없으면 confidence=LOW)")
	public Map<String, Object> checkEvidence(@ToolParam(required = false, description = "근거 목록") List<Object> evidence,
		@ToolParam(required = false, description = "근거를 낸 쪽이 말한 신뢰도(HIGH, MEDIUM, LOW)") String confidence) {
		List<Object> kept = new ArrayList<Object>();
		int dropped = 0;
		for (Object raw : evidence == null ? new ArrayList<Object>() : evidence) {
			if (raw instanceof Map<?, ?> item && found(item)) {
				kept.add(item);
			} else {
				dropped++;
			}
		}
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("evidence", kept);
		result.put("dropped", Integer.valueOf(dropped));
		result.put("confidence", kept.isEmpty() ? "LOW" : (confidence == null || confidence.isBlank() ? "MEDIUM" : confidence.trim().toUpperCase()));
		return result;
	}

	private static boolean found(Map<?, ?> item) {
		Object path = item.get("path");
		String quote = squash(item.get("quote"));
		if (path == null || quote.isEmpty()) {
			return false;
		}
		try {
			Path file = Path.of(String.valueOf(path).trim());
			if (!Files.isRegularFile(file) || Files.size(file) > MAX_BYTES) {
				return false;
			}
			List<String> lines;
			try {
				lines = Files.readAllLines(file, StandardCharsets.UTF_8);
			} catch (MalformedInputException e) {
				lines = Files.readAllLines(file, StandardCharsets.ISO_8859_1);
			}
			int line = item.get("line") instanceof Number number ? number.intValue() : 0;
			int from = line <= 0 ? 0 : Math.max(0, line - 1 - AROUND);
			int to = line <= 0 ? lines.size() : Math.min(lines.size(), line + AROUND);
			StringBuilder text = new StringBuilder();
			for (int i = from; i < to; i++) {
				text.append(lines.get(i)).append(' ');
			}
			return squash(text).contains(quote);
		} catch (IOException | RuntimeException e) {
			return false;
		}
	}

	private static String squash(Object value) {
		return value == null ? "" : String.valueOf(value).replaceAll("\\s+", " ").trim();
	}

}
