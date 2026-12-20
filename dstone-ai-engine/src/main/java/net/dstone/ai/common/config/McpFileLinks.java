package net.dstone.ai.common.config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * <pre>
 * MCP Tool 결과의 파일 링크([이름](./파일))를 그 파일 내용으로 바꿉니다(정의의 inlineFileLinks에 적힌 이름만).
 * Playwright MCP는 클릭·이동 뒤의 화면을 파일로만 저장하고 링크를 돌려줘, 모델이 화면을 보려고 매번 한 번 더 불렀습니다.
 * 서버의 작업 폴더 밖을 가리키는 링크는 바꾸지 않습니다.
 * </pre>
 */
final class McpFileLinks {

	/** 파일 하나에서 가져오는 최대 글자 수입니다. */
	static final int MAX_CHARS = 30000;

	private static final ObjectMapper MAPPER = new ObjectMapper();

	private McpFileLinks() {
	}

	static String inline(String result, List<String> labels, String workingDir) {
		if (result == null || labels == null || labels.isEmpty() || workingDir == null || workingDir.isBlank()) {
			return result;
		}
		try {
			Object parsed = MAPPER.readValue(result, Object.class);
			if (!(parsed instanceof List)) {
				return result;
			}
			boolean changed = false;
			for (Object content : (List<?>) parsed) {
				if (content instanceof Map && ((Map<?, ?>) content).get("text") instanceof String) {
					@SuppressWarnings("unchecked")
					Map<String, Object> map = (Map<String, Object>) content;
					String text = (String) map.get("text");
					String inlined = inlineText(text, labels, workingDir);
					changed = changed || !inlined.equals(text);
					map.put("text", inlined);
				}
			}
			return changed ? MAPPER.writeValueAsString(parsed) : result;
		} catch (Exception e) {
			// 모양이 다른 결과는 손대지 않습니다.
			return result;
		}
	}

	private static String inlineText(String text, List<String> labels, String workingDir) throws Exception {
		Path root = new File(workingDir).getCanonicalFile().toPath();
		StringBuilder out = new StringBuilder(text);
		for (String label : labels) {
			Matcher matcher = Pattern.compile("\\[" + Pattern.quote(label) + "\\]\\(([^)\\n]+)\\)").matcher(out.toString());
			if (!matcher.find()) {
				continue;
			}
			File file = new File(matcher.group(1));
			Path path = (file.isAbsolute() ? file : new File(root.toFile(), matcher.group(1))).getCanonicalFile().toPath();
			if (!path.startsWith(root) || !Files.isRegularFile(path)) {
				continue;
			}
			String body = Files.readString(path, StandardCharsets.UTF_8);
			if (body.length() > MAX_CHARS) {
				body = body.substring(0, MAX_CHARS) + "\n(길어서 잘랐습니다. 필요하면 전체를 다시 요청하십시오)";
			}
			out.replace(matcher.start(), matcher.end(), "\n```\n" + body + "\n```");
		}
		return out.toString();
	}

}
