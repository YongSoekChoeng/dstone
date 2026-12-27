package net.dstone.ai.tools.file;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;

import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.config.ConfigTool;
import net.dstone.ai.common.consts.Constants;
import net.dstone.ai.common.annotation.ReplaySafe;

/**
 * <pre>
 * 파일 목록/검색/읽기/쓰기/삭제 Tool입니다.
 *
 * 이 Tool들은 모두 "한 번에 돌려주는 양"에 상한을 둡니다.
 * Tool 결과는 그대로 대화 이력에 쌓여 다음 LLM 호출마다 다시 보내지기 때문에, 큰 결과를 통째로
 * 돌려주면 금방 모델의 컨텍스트 한도나 응답 대기 시간을 넘습니다. 큰 로그 파일 하나,
 * .git까지 들어간 프로젝트 루트 목록 하나로도 넘습니다.
 *
 * 그래서 이렇게 합니다.
 * - 목록(readFileListAll): 소스와 상관없는 폴더(.git, target 등)는 빼고, 개수 상한까지만 줍니다.
 * - 검색(searchInFiles): 키워드가 들어 있는 "파일:줄번호: 그 줄"만, 건수 상한까지만 줍니다.
 * - 읽기(readFile/readFileLines/readFileTail): 앞부분 또는 끝부분만 글자 수 상한까지 줍니다.
 *   readFileLines를 범위 없이 부르면 줄 수 상한(기본 300줄)까지만 줍니다.
 * 잘렸을 때는 결과에 그 사실과 "어떻게 좁히면 되는지"를 적어 모델이 다음 행동을 정할 수 있게 합니다.
 * </pre>
 */
@AiTool
public class FileTool {

	/** recordItem의 afterKey에 적으면 맨 앞이라는 뜻 */
	public static final String FIRST_PLACE = "^";
	/** recordItem의 기록 파일을 읽고 씁니다. */
	private static final ObjectMapper RECORDS = new ObjectMapper();

	/** 설정이 없을 때 쓰는 읽기 상한입니다(대략 1만 토큰 안팎). */
	private static final int DEFAULT_MAX_READ_CHARS = 30000;
	/** 설정이 없을 때, readFileLines를 범위 없이 부르면 이 줄 수까지만 줍니다. */
	private static final int DEFAULT_MAX_LINES_WITHOUT_RANGE = 300;
	/** 설정이 없을 때 쓰는 파일 목록 개수 상한입니다. */
	private static final int DEFAULT_MAX_LIST_FILES = 500;
	/** 설정이 없을 때, 파일이 이 개수를 넘으면 파일 이름 대신 폴더별 개수만 줍니다. */
	private static final int DEFAULT_LIST_SUMMARY_OVER = 100;
	/** 폴더별 개수로 줄 때 담는 폴더 수의 상한입니다. */
	private static final int MAX_SUMMARY_FOLDERS = 150;
	/** 설정이 없을 때 쓰는 검색 결과 건수 상한입니다. */
	private static final int DEFAULT_MAX_SEARCH_MATCHES = 100;
	/** 설정이 없을 때, 이보다 큰 파일은 검색에서 건너뜁니다(1MB). */
	private static final int DEFAULT_MAX_SEARCH_FILE_BYTES = 1024 * 1024;
	/** 검색 결과 한 줄이 이 글자 수를 넘으면 줄 전체 대신 일치한 곳 주변만 보여줍니다(한 줄짜리 거대한 파일 대비). */
	private static final int MAX_MATCH_LINE_CHARS = 200;
	/** 긴 줄에서 일치한 곳 하나를 보여 줄 때, 그 앞에 붙이는 글자 수입니다. */
	private static final int MATCH_EXCERPT_BEFORE = 120;
	/** 긴 줄에서 일치한 곳 하나를 보여 줄 때, 일치한 곳부터 보여 주는 글자 수입니다. */
	private static final int MATCH_EXCERPT_AFTER = 200;
	/**
	 * <pre>
	 * 긴 줄을 일치한 곳 주변만 잘라 보여 줄 때 붙이는 안내입니다({n}은 줄 전체 글자 수).
	 * 잘린 SQL 줄을 보고 "그 칸이 SQL에 없다"고 판단한 일이 있었습니다(2026-12-27).
	 * </pre>
	 */
	static final String PARTIAL_LINE_NOTE = "이 줄은 전체 {n}자라 일치한 곳 주변만 보였습니다. 보이지 않은 부분에 무엇이 있는지는 "
		+ "그 낱말로 다시 찾거나 readFileLines로 이 줄을 읽어 확인하세요";

	/** 긴 줄 하나에서 보여 주는 일치한 곳의 수입니다. 나머지는 몇 곳이 더 있는지만 알립니다. */
	private static final int MAX_MATCH_EXCERPTS = 5;
	/** 파일 하나를 콕 집어 검색할 때는 이 크기까지 검색합니다(10MB). 폴더 검색의 크기 상한보다 넉넉합니다. */
	private static final int MAX_SINGLE_SEARCH_FILE_BYTES = 10 * 1024 * 1024;
	/** 크기 때문에 건너뛴 파일은 결과에 이 개수까지 이름을 적습니다. */
	private static final int MAX_SKIPPED_FILES_LISTED = 10;
	/** 설정이 없을 때 목록/검색에서 빼는 폴더 이름들입니다(소스가 아닌 것들). */
	private static final String DEFAULT_EXCLUDE_DIRS = ".git,.svn,target,node_modules,.settings,.idea,.gradle,.metadata";

	@Autowired
	private Environment environment;

	@ReplaySafe(read = { "basePath" })
	@Tool(description = "basePath 디렉토리와 하위디렉토리의 파일목록을 절대경로로 반환한다(files). 사용자가 '파일목록 읽기' 등을 요청할 때 사용한다. "
		+ ".git, target 같은 폴더는 제외한다. 파일이 많으면 파일 이름 대신 폴더별 파일 수(folders)와 truncated=true, 안내(message)를 준다 - 그때는 필요한 하위 폴더를 basePath로 다시 호출한다. "
		+ "프로젝트 루트 전체를 조회하지 말고 소스 폴더로 좁혀서 호출하라. 특정 내용이 들어 있는 파일을 찾을 때는 이 Tool 대신 searchInFiles를 사용한다. 같은 경로를 다시 조회하지 마라.")
	public Map<String, Object> readFileListAll(@ToolParam(description = "조회할 디렉토리의 절대경로") String basePath) {
		Map<String, Object> result = new LinkedHashMap<>();
		List<String> files = new ArrayList<>();
		File base = this.toDirectory(basePath);
		if (base == null) {
			result.put("files", files);
			result.put("total", Integer.valueOf(0));
			result.put("truncated", Boolean.FALSE);
			result.put("message", "디렉토리를 찾을 수 없습니다: " + basePath);
			return result;
		}

		List<File> all = new ArrayList<>();
		this.collectFiles(base, this.excludeDirs(), all);
		// 파일이 많으면 파일 이름을 늘어놓지 않고 폴더별 개수만 줍니다(이유는 summarizeFolders의 설명 참고).
		if (all.size() > this.intProperty("list-summary-over", DEFAULT_LIST_SUMMARY_OVER)) {
			return this.summarizeFolders(all);
		}
		int max = this.intProperty("max-list-files", DEFAULT_MAX_LIST_FILES);
		for (File file : all) {
			if (files.size() >= max) {
				break;
			}
			files.add(this.toPath(file));
		}

		boolean truncated = all.size() > files.size();
		result.put("files", files);
		result.put("total", Integer.valueOf(all.size()));
		result.put("truncated", Boolean.valueOf(truncated));
		if (truncated) {
			result.put("message", "파일이 많아서 전체 " + all.size() + "개 중 " + files.size() + "개만 반환했습니다. "
				+ "더 좁은 하위 폴더를 basePath로 다시 호출하거나, 찾는 내용이 있으면 searchInFiles를 사용하세요.");
		}
		return result;
	}

	/**
	 * <pre>
	 * 파일이 많은 폴더를 조회했을 때, 파일 이름 대신 "폴더 경로 (그 폴더에 바로 들어 있는 파일 수)"만 돌려줍니다.
	 *
	 * 프로젝트 루트를 통째로 조회하면 파일 수백 개의 절대경로(4만 자)가 대화에 남아서, 그 뒤의 모든 LLM 호출에
	 * 다시 실려 가서 호출이 모두 그만큼 느려집니다.
	 * 프롬프트에 "루트를 조회하지 마라"고 적어도 지켜지지 않을 때가 있습니다.
	 * 폴더 구조만 보여 주면 모델은 필요한 폴더를 골라 다시 조회하고, 그때는 파일 이름이 나옵니다.
	 * </pre>
	 *
	 * @param all 조회한 폴더 아래의 모든 파일입니다(이름순).
	 */
	private Map<String, Object> summarizeFolders(List<File> all) {
		Map<String, Integer> counts = new LinkedHashMap<>();
		for (File file : all) {
			String folder = this.toPath(file.getParentFile());
			Integer count = counts.get(folder);
			counts.put(folder, Integer.valueOf(count == null ? 1 : count.intValue() + 1));
		}
		List<String> folders = new ArrayList<>();
		for (Map.Entry<String, Integer> entry : counts.entrySet()) {
			if (folders.size() >= MAX_SUMMARY_FOLDERS) {
				break;
			}
			folders.add(entry.getKey() + " (" + entry.getValue() + "개)");
		}

		Map<String, Object> result = new LinkedHashMap<>();
		result.put("files", new ArrayList<String>());
		result.put("folders", folders);
		result.put("total", Integer.valueOf(all.size()));
		result.put("truncated", Boolean.TRUE);
		String message = "파일이 " + all.size() + "개라서 파일 이름 대신 폴더별 파일 수(folders)만 반환했습니다. "
			+ "필요한 폴더 하나를 basePath로 다시 호출하면 파일 이름이 나옵니다. 찾는 내용이 있으면 searchInFiles를 사용하세요.";
		if (counts.size() > folders.size()) {
			message += " 폴더도 많아서 전체 " + counts.size() + "개 중 " + folders.size() + "개만 담았습니다.";
		}
		result.put("message", message);
		return result;
	}

	@ReplaySafe(read = { "basePath" })
	@Tool(description = "basePath 디렉토리와 하위디렉토리의 파일 내용에서 keyword가 들어 있는 줄을 찾아 '파일절대경로:줄번호: 그 줄 내용' 목록으로 반환한다(matches). "
		+ "basePath에 파일 경로를 주면 그 파일 하나에서만 찾는다(fileNamePattern은 보지 않는다). "
		+ "어떤 소스가 특정 컬럼명/테이블명/클래스명/메서드명/URL/문구를 쓰는지 찾을 때 사용한다. 파일을 하나씩 열어 보기 전에 먼저 이 Tool로 후보를 찾아라. "
		+ "keyword는 정규식이 아니라 단순 문자열이며 대소문자를 구분하지 않는다. 여러 개를 찾으려면 |로 이어 한 번에 부른다(예: imageSave|thumbnail|getFileDAO - 그중 하나라도 있는 줄). "
		+ "같은 파일이나 폴더에서 키워드마다 따로 부르지 마라. 찾은 줄의 앞뒤도 보려면 contextLines를 준다(readFileLines를 따로 부르지 않아도 된다). "
		+ "아주 긴 줄(압축된 js·css 등)은 줄 전체가 아니라 일치한 곳 주변만 '…(n번째 글자) 내용…'으로 보여 준다. 다른 곳을 보려면 keyword를 더 구체적으로 한다. "
		+ "폴더 검색은 크기 상한을 넘는 파일을 건너뛰고 skippedLargeFiles에 적는다. 필요하면 basePath에 그 파일 경로를 줘서 다시 찾는다. "
		+ "결과가 많으면 일부만 반환하고 truncated=true와 안내(message)를 준다 - "
		+ "그때는 keyword를 더 구체적으로 하거나 fileNamePattern/basePath로 범위를 좁혀 다시 호출한다.")
	public Map<String, Object> searchInFiles(
			@ToolParam(description = "검색을 시작할 디렉토리의 절대경로. 파일 하나에서만 찾으려면 그 파일의 절대경로") String basePath,
			@ToolParam(description = "찾을 문자열(정규식 아님, 대소문자 구분 안 함). 여러 개는 |로 이어 적는다. 예) imageSave|thumbnail") String keyword,
			@ToolParam(required = false, description = "검색할 파일명 패턴. 콤마로 여러 개 지정 가능. 예) *.java,*.xml  비워두면 모든 파일") String fileNamePattern,
			@ToolParam(required = false, description = "찾은 줄의 앞뒤로 함께 보여 줄 줄 수(0~10). 비우면 0(찾은 줄만)") Integer contextLines) {
		Map<String, Object> result = new LinkedHashMap<>();
		List<String> matches = new ArrayList<>();
		result.put("matches", matches);

		// basePath가 파일이면 그 파일 하나에서만 찾습니다. 모델이 "이 파일에서 찾아라"는 뜻으로 파일 경로를 줄 때가 많아서,
		// 폴더만 받으면 "찾을 수 없다"는 답을 받고 폴더로 다시 부르느라 LLM 호출이 한 번 더 듭니다.
		File singleFile = basePath == null || basePath.isBlank() ? null : new File(basePath.trim());
		boolean fileOnly = singleFile != null && singleFile.isFile();
		File base = fileOnly ? null : this.toDirectory(basePath);
		if (!fileOnly && base == null) {
			result.put("totalMatches", Integer.valueOf(0));
			result.put("truncated", Boolean.FALSE);
			result.put("message", "디렉토리나 파일을 찾을 수 없습니다: " + basePath);
			return result;
		}
		if (keyword == null || keyword.isBlank()) {
			result.put("totalMatches", Integer.valueOf(0));
			result.put("truncated", Boolean.FALSE);
			result.put("message", "keyword가 비어 있습니다. 찾을 문자열을 지정하세요.");
			return result;
		}

		List<File> all = new ArrayList<>();
		List<Pattern> namePatterns;
		if (fileOnly) {
			all.add(singleFile);
			namePatterns = this.toNamePatterns(null);
		} else {
			this.collectFiles(base, this.excludeDirs(), all);
			namePatterns = this.toNamePatterns(fileNamePattern);
		}
		int maxMatches = this.intProperty("max-search-matches", DEFAULT_MAX_SEARCH_MATCHES);
		int maxFileBytes = this.intProperty("max-search-file-bytes", DEFAULT_MAX_SEARCH_FILE_BYTES);
		// 키워드를 |로 여러 개 받습니다. 모델이 같은 파일에서 키워드마다 한 번씩 부르면 그만큼 LLM 호출이 늘기 때문입니다
		// (2026-11-20 실행 9294e45d: FileService.java 한 파일을 imageSave, thumbnail, public FileVO, getFileDAO로 따로 검색).
		List<String> lowerKeywords = new ArrayList<>();
		for (String part : keyword.split("\\|")) {
			if (!part.isBlank()) {
				lowerKeywords.add(part.trim().toLowerCase(Locale.ROOT));
			}
		}
		int around = contextLines == null ? 0 : Math.max(0, Math.min(MAX_SEARCH_CONTEXT_LINES, contextLines.intValue()));

		// 파일 하나를 콕 집었으면 큰 파일도 찾아 줍니다. 건너뛰었다는 안내를 받고 다시 부를 길이 있어야 합니다.
		int sizeLimit = fileOnly ? Math.max(maxFileBytes, MAX_SINGLE_SEARCH_FILE_BYTES) : maxFileBytes;
		int maxResultChars = this.intProperty("max-read-chars", DEFAULT_MAX_READ_CHARS);

		int totalMatches = 0;
		int searchedFiles = 0;
		int resultChars = 0;
		int skippedCount = 0;
		List<String> skipped = new ArrayList<>();
		for (File file : all) {
			if (!this.matchesName(file.getName(), namePatterns)) {
				continue;
			}
			if (file.length() > sizeLimit) {
				// 이미지·jar 같은 바이너리는 어차피 검색 대상이 아니라서 알리지 않습니다.
				if (!isBinary(file)) {
					skippedCount++;
					if (skipped.size() < MAX_SKIPPED_FILES_LISTED) {
						skipped.add(this.toPath(file) + " (" + (file.length() / 1024) + "KB)");
					}
				}
				continue;
			}
			String contents = this.readText(file);
			// 바이너리 파일이거나 읽지 못한 파일은 건너뜁니다.
			if (contents == null) {
				continue;
			}
			searchedFiles++;
			String[] lines = contents.split("\r?\n", -1);
			for (int i = 0; i < lines.length; i++) {
				if (!containsAny(lines[i].toLowerCase(Locale.ROOT), lowerKeywords)) {
					continue;
				}
				totalMatches++;
				if (matches.size() < maxMatches && resultChars < maxResultChars) {
					String match = around == 0 ? this.toPath(file) + ":" + (i + 1) + ": " + this.matchedPart(lines[i].trim(), lowerKeywords)
						: this.withContext(file, lines, i, around, lowerKeywords);
					matches.add(match);
					resultChars += match.length();
				}
			}
		}

		boolean truncated = totalMatches > matches.size();
		result.put("totalMatches", Integer.valueOf(totalMatches));
		result.put("searchedFiles", Integer.valueOf(searchedFiles));
		result.put("truncated", Boolean.valueOf(truncated));
		String message = "";
		if (truncated) {
			message = "일치하는 줄이 많아서 전체 " + totalMatches + "건 중 " + matches.size() + "건만 반환했습니다. "
				+ "keyword를 더 구체적으로 하거나 fileNamePattern/basePath로 범위를 좁혀 다시 호출하세요.";
		} else if (totalMatches == 0) {
			message = "일치하는 줄이 없습니다(검색한 파일 " + searchedFiles + "개). 다른 keyword나 다른 경로로 시도해 보세요.";
		}
		if (skippedCount > 0) {
			result.put("skippedLargeFiles", skipped);
			message += (message.isEmpty() ? "" : " ") + "크기 상한(" + (sizeLimit / 1024) + "KB)을 넘어 검색하지 않은 파일이 " + skippedCount + "개 있습니다(skippedLargeFiles). "
				+ (fileOnly ? "이 Tool로는 찾을 수 없습니다." : "그 안도 봐야 하면 basePath에 그 파일 경로를 줘서 다시 호출하세요.");
		}
		if (!message.isEmpty()) {
			result.put("message", message);
		}
		return result;
	}

	/** searchInFiles의 contextLines 최대값입니다. */
	private static final int MAX_SEARCH_CONTEXT_LINES = 10;

	/** 줄에 키워드 가운데 하나라도 들어 있는가(둘 다 소문자로 받습니다). */
	private static boolean containsAny(String lowerLine, List<String> lowerKeywords) {
		for (String keyword : lowerKeywords) {
			if (lowerLine.contains(keyword)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * <pre>
	 * 찾은 줄과 그 앞뒤 줄을 한 덩어리로 만듭니다. 찾은 줄에는 >를 붙입니다.
	 *   /src/A.java:12
	 *     11| ...
	 *   > 12| 찾은 줄
	 *     13| ...
	 * </pre>
	 */
	private String withContext(File file, String[] lines, int index, int around, List<String> lowerKeywords) {
		StringBuilder block = new StringBuilder();
		block.append(this.toPath(file)).append(":").append(index + 1);
		int from = Math.max(0, index - around);
		int to = Math.min(lines.length - 1, index + around);
		for (int i = from; i <= to; i++) {
			String text = i == index ? this.matchedPart(lines[i], lowerKeywords) : this.shorten(lines[i]);
			block.append("\n").append(i == index ? "> " : "  ").append(i + 1).append("| ").append(text);
		}
		return block.toString();
	}

	/**
	 * 파일을 읽지 못했을 때 돌려주는 문구의 앞부분입니다. "실패"로 시작해야 TOOL step이 실패로 판정합니다
	 * (runtime.step.ToolStepExecutor). 그렇지 않으면 이 문구가 파일 내용인 것처럼 다음 step으로 넘어갑니다.
	 */
	private static final String CANNOT_READ_MESSAGE = "실패: 파일을 읽을 수 없습니다(존재하지 않거나 읽기 권한이 없음): ";

	/**
	 * <pre>
	 * 파일을 읽습니다. 읽는 양은 설정값(dstone.ai.tool.file.max-read-chars, 기본 30000자)까지입니다.
	 * Java 코드에서 부를 때 쓰는 모양입니다(FileSetTool 등).
	 * </pre>
	 *
	 * @param fileFullPath 읽을 파일의 절대경로
	 */
	public String readFile(String fileFullPath) {
		return this.readFile(fileFullPath, null);
	}

	/**
	 * <pre>
	 * 파일을 읽습니다. 너무 크면 앞부분만 주고 잘렸다는 안내를 붙입니다.
	 *
	 * - maxChars를 비우면: 설정값(기본 30000자)까지 읽고, 넘으면 앞부분과 안내를 줍니다.
	 * - maxChars를 적으면: "통째로 필요하다"는 뜻입니다. 넘으면 자르지 않고 "실패: ..."로 답합니다.
	 * TOOL step이 문서를 통째로 다음 Agent에 넘길 때 maxChars를 적습니다.
	 * 문서가 잘린 채 넘어가면 Agent가 없는 부분을 지어내려다 같은 생각만 되풀이하기 때문입니다
	 * (2026-11-19, sm-workflow 개발 step이 30000자에서 잘린 앞 문서를 받고 출력 한도를 다 쓴 일).
	 * 엔진은 Tool 결과를 dstone.ai.tool.max-result-chars(기본 60000자)에서 한 번 더 자릅니다.
	 * 그래서 maxChars를 그보다 크게 적어도, 그 값을 넘는 파일은 실패입니다.
	 * 결과가 LLM 대화에 쌓이지 않는 TOOL step 전용 Tool(readFiles)은 이 상한이 없는 readWholeFile을 씁니다.
	 * </pre>
	 *
	 * @param fileFullPath 읽을 파일의 절대경로
	 * @param maxChars     통째로 받을 수 있는 최대 글자 수. 비우거나 0 이하면 설정값까지만 읽음
	 */
	@ReplaySafe(read = { "fileFullPath" })
	@Tool(description = "절대경로 fileFullPath의 파일을 읽어서 파일내용을 스트링형식으로 반환한다. 사용자가 '파일 읽기' 등을 요청할 때 사용한다. "
		+ "maxChars를 비우면 큰 파일은 앞부분만 반환하고 잘렸다는 안내를 붙인다. 로그처럼 끝부분이 중요한 큰 파일은 readFileTail을 사용한다. 같은 파일을 다시 읽지 마라.")
	public String readFile(
			@ToolParam(description = "읽을 파일의 절대경로(파일명 포함)") String fileFullPath,
			@ToolParam(required = false, description = "파일을 통째로 받아야 할 때만 적는 최대 글자 수. 파일이 이보다 크면 자르지 않고 실패한다. 보통은 비워 둔다") Integer maxChars) {
		String contents = this.readOrNull(fileFullPath);
		if (contents == null) {
			return CANNOT_READ_MESSAGE + fileFullPath;
		}
		if (maxChars != null && maxChars.intValue() > 0) {
			int whole = Math.min(maxChars.intValue(), this.maxResultChars());
			if (contents.length() > whole) {
				return "실패: 파일이 " + contents.length() + "자라서 통째로 읽을 수 없습니다(상한 " + whole + "자 = maxChars와 "
					+ Constants.Tool.POLICY_PREFIX + ".max-result-chars 가운데 작은 값). 파일을 줄이거나 두 값을 올리십시오: " + fileFullPath;
			}
			return contents;
		}
		int limit = this.intProperty("max-read-chars", DEFAULT_MAX_READ_CHARS);
		if (contents.length() <= limit) {
			return contents;
		}
		return contents.substring(0, limit)
			+ "\n\n...(파일이 커서 전체 " + contents.length() + "자 중 앞 " + limit + "자만 반환했습니다. 끝부분이 필요하면 readFileTail을 사용하세요.)";
	}

	/**
	 * <pre>
	 * 파일을 통째로 읽습니다. maxChars보다 크면 자르지 않고 "실패: ..."로 답합니다.
	 * max-result-chars(LLM에게 돌려주는 Tool 결과 상한)는 적용하지 않으므로, 결과가 state로 가는 TOOL step 전용 Tool에서만 부릅니다.
	 * </pre>
	 *
	 * @param fileFullPath 읽을 파일의 절대경로
	 * @param maxChars     통째로 받을 수 있는 최대 글자 수
	 */
	String readWholeFile(String fileFullPath, int maxChars) {
		String contents = this.readOrNull(fileFullPath);
		if (contents == null) {
			return CANNOT_READ_MESSAGE + fileFullPath;
		}
		if (contents.length() > maxChars) {
			return "실패: 파일이 " + contents.length() + "자라서 통째로 읽을 수 없습니다(상한 maxChars " + maxChars
				+ "자). 파일을 줄이거나 이 값을 올리십시오: " + fileFullPath;
		}
		return contents;
	}

	/**
	 * <pre>
	 * 파일을 "줄번호: 그 줄 내용" 모양으로 읽어 줍니다.
	 *
	 * readFile은 본문만 돌려주기 때문에, "몇 번째 줄에 무엇이 있다"를 확인하려는 모델은 줄을 1번부터 직접 세어야 합니다.
	 * 추론하는 모델은 줄을 세느라 출력 토큰 한도를 추론에 다 써서, 답을 한 글자도 쓰지 못하고 끝나기도 합니다.
	 * 줄 번호가 필요할 때는 이 Tool을 쓰게 합니다.
	 *
	 * readFile에 줄 번호를 붙이지 않고 Tool을 따로 둔 이유: 읽은 내용을 writeFile로 되쓰는 Agent가 있어서,
	 * 줄 번호가 파일 내용에 섞여 들어가면 안 되기 때문입니다.
	 * 줄 번호는 searchInFiles가 알려 주는 줄 번호와 같은 방식으로 셉니다.
	 * </pre>
	 */
	@ReplaySafe(read = { "fileFullPath" })
	@Tool(description = "절대경로 fileFullPath의 파일을 '줄번호: 그 줄 내용' 형식으로 읽어서 반환한다. 어느 줄에 무엇이 있는지(줄 번호) 확인하거나 문서에 줄 번호를 적을 때 사용한다. "
		+ "줄을 직접 세지 말고 이 Tool의 줄 번호를 그대로 써라. startLine/endLine으로 필요한 구간만 읽어라(searchInFiles가 알려 준 줄 번호의 앞뒤를 볼 때 좋다). "
		+ "startLine과 endLine을 둘 다 비우면 파일이 길 때 앞부분만 반환한다. "
		+ "구간이 크면 앞부분만 반환하고 어디까지 반환했는지 안내를 붙인다. 이 결과는 줄 번호가 붙어 있으므로 writeFile의 내용으로 그대로 쓰면 안 된다.")
	public String readFileLines(
			@ToolParam(description = "읽을 파일의 절대경로(파일명 포함)") String fileFullPath,
			@ToolParam(required = false, description = "읽기 시작할 줄 번호(1부터). 비워두면 첫 줄부터") Integer startLine,
			@ToolParam(required = false, description = "마지막으로 읽을 줄 번호(이 줄 포함). 비워두면 끝까지") Integer endLine) {
		// 범위를 하나도 주지 않으면 앞부분만 줍니다(이유는 readLinesWithoutRange의 설명 참고).
		if (startLine == null && endLine == null) {
			return this.readLinesWithoutRange(fileFullPath);
		}
		return this.readNumberedLines(fileFullPath, startLine, endLine);
	}

	/**
	 * <pre>
	 * readFileLines를 범위 없이 불렀을 때의 처리입니다.
	 * 파일이 max-lines-without-range(기본 300줄)보다 길면 그만큼만 주고, 범위를 정해 다시 부르라고 안내합니다.
	 *
	 * 왜 막는가:
	 * 프롬프트에 "필요한 범위만 읽는다"고 적어도, 실제 실행(sm-workflow, 2026-11-05)에서는 readFileLines 200번 중
	 * 146번이 범위 없이 불렸고 읽은 글자의 88%가 거기서 나왔습니다. 읽은 내용은 그 뒤의 LLM 호출마다 다시 실려 가므로
	 * 큰 파일 하나가 그 Agent 호출 전체를 느리게 만듭니다.
	 * 짧은 파일은 통째로 읽어도 되므로 줄 수로만 막습니다.
	 * </pre>
	 */
	private String readLinesWithoutRange(String fileFullPath) {
		int maxLines = this.intProperty("max-lines-without-range", DEFAULT_MAX_LINES_WITHOUT_RANGE);
		String contents = this.readOrNull(fileFullPath);
		if (contents == null) {
			return this.readNumberedLines(fileFullPath, null, null);
		}
		int totalLines = countLines(contents);
		if (totalLines <= maxLines) {
			return this.readNumberedLines(fileFullPath, null, null);
		}
		String head = this.readNumberedLines(fileFullPath, Integer.valueOf(1), Integer.valueOf(maxLines));
		return head + "\n(안내: startLine과 endLine 없이 불러서 앞 " + maxLines + "줄만 반환했습니다. 파일은 전체 " + totalLines + "줄입니다. "
			+ "searchInFiles로 필요한 위치를 찾은 뒤 startLine/endLine으로 그 구간만 읽으세요. 이어서 보려면 startLine=" + (maxLines + 1) + "로 다시 호출하세요.)";
	}

	/** 줄바꿈으로 끝나는 마지막 빈 조각은 세지 않은 줄 수입니다(readNumberedLines와 같은 방식). */
	private static int countLines(String contents) {
		String[] lines = contents.split("\r?\n", -1);
		int totalLines = lines.length;
		if (totalLines > 0 && lines[totalLines - 1].isEmpty()) {
			totalLines--;
		}
		return totalLines;
	}

	/**
	 * <pre>
	 * 파일을 "줄번호: 그 줄 내용" 모양으로 읽습니다. 범위가 없어도 줄 수로 자르지 않습니다(글자 수 상한만 있습니다).
	 * LLM이 아니라 엔진이 파일을 읽어 넘기는 Tool은 이 메서드를 씁니다.
	 * </pre>
	 *
	 * @param startLine 읽기 시작할 줄 번호(1부터). null이면 첫 줄부터
	 * @param endLine   마지막으로 읽을 줄 번호(이 줄 포함). null이면 끝까지
	 */
	public String readNumberedLines(String fileFullPath, Integer startLine, Integer endLine) {
		String contents = this.readOrNull(fileFullPath);
		if (contents == null) {
			return CANNOT_READ_MESSAGE + fileFullPath;
		}
		String[] lines = contents.split("\r?\n", -1);
		int totalLines = lines.length;
		// 파일이 줄바꿈으로 끝나면 마지막에 빈 조각이 하나 생깁니다. 그것은 줄로 세지 않습니다.
		if (totalLines > 0 && lines[totalLines - 1].isEmpty()) {
			totalLines--;
		}
		int from = startLine == null || startLine.intValue() < 1 ? 1 : startLine.intValue();
		int to = endLine == null || endLine.intValue() > totalLines ? totalLines : endLine.intValue();
		if (from > to) {
			return "읽을 줄이 없습니다(파일은 전체 " + totalLines + "줄, 요청한 구간은 " + from + "~" + (endLine == null ? "끝" : String.valueOf(endLine)) + "줄): " + fileFullPath;
		}

		int maxChars = this.intProperty("max-read-chars", DEFAULT_MAX_READ_CHARS);
		StringBuilder result = new StringBuilder();
		int lastLine = from - 1;
		for (int lineNo = from; lineNo <= to; lineNo++) {
			String numbered = lineNo + ": " + lines[lineNo - 1] + "\n";
			// 상한을 넘으면 멈춥니다. 다만 한 줄도 못 준 채로 끝나지 않도록 첫 줄은 넘더라도 줍니다.
			if (result.length() + numbered.length() > maxChars && lastLine >= from) {
				break;
			}
			result.append(numbered);
			lastLine = lineNo;
		}
		if (lastLine < to) {
			result.append("\n...(구간이 커서 ").append(from).append("~").append(lastLine).append("줄만 반환했습니다. 파일은 전체 ").append(totalLines)
				.append("줄입니다. 이어서 보려면 startLine=").append(lastLine + 1).append("로 다시 호출하세요.)");
		} else if (from > 1 || to < totalLines) {
			result.append("\n(").append(from).append("~").append(to).append("줄을 반환했습니다. 파일은 전체 ").append(totalLines).append("줄입니다.)");
		}
		return result.toString();
	}

	/**
	 * <pre>
	 * 마크다운 문서에서 제목 하나 아래의 내용만 꺼냅니다. 앞뒤 공백과 빈 줄은 뗍니다.
	 * 요청서 같은 문서의 한 항목(예: "## 소스경로" 아래 한 줄)을 TOOL step이 state에 담아 다음 step에 넘길 때 씁니다.
	 * 엔진이나 Tool이 특정 문서 양식을 알 필요가 없도록, 어느 제목을 읽을지는 Workflow가 정합니다.
	 *
	 * - heading은 '#'를 뺀 제목 글자입니다. 앞뒤 공백과 대소문자는 가리지 않습니다.
	 *   글자가 같은 제목이 없으면 꾸밈을 뗀 모양으로 한 번 더 찾습니다(sameHeading). 모델마다 제목에 번호("4. ")나
	 *   강조(**), 끝의 괄호 설명, 콜론을 붙이는 버릇이 달라서, 그것 때문에 절을 못 찾고 조용히 넘어가지 않게 하려는 것입니다.
	 * - 내용은 그 제목 다음 줄부터, 같은 수준이거나 더 높은 수준의 다음 제목 앞까지입니다(더 낮은 수준의 하위 제목은 내용에 포함).
	 * - 파일이 없거나 제목이 없거나 내용이 비어 있으면 "실패: ..."로 돌려줍니다. TOOL step은 이것을 실패로 봅니다.
	 * - optional이 true면 없어도 되는 절이라는 뜻이라, 제목이 없거나 내용이 비었을 때 빈 글을 돌려줍니다(파일을 못 읽는 것은 그대로 실패).
	 * </pre>
	 *
	 * @param fileFullPath 마크다운 파일의 절대경로
	 * @param heading      찾을 제목('#' 제외)
	 * @param optional     절이 없어도 되는지. 비우면 false
	 */
	@ReplaySafe(read = { "fileFullPath" })
	@Tool(description = "절대경로 fileFullPath의 마크다운 문서에서 제목 heading('#' 제외) 아래의 내용만 돌려준다. "
		+ "다음 같은 수준 이상의 제목 앞까지이며 앞뒤 공백은 뗀다. 제목이 없거나 내용이 비면 '실패: ...'를 돌려준다(optional이 true면 빈 글).")
	public String readMarkdownSection(
			@ToolParam(description = "마크다운 파일의 절대경로") String fileFullPath,
			@ToolParam(description = "찾을 제목. '#'는 빼고 적는다. 예: 소스경로") String heading,
			@ToolParam(required = false, description = "없어도 되는 절이면 true. 제목이 없거나 내용이 비어도 실패가 아니라 빈 글을 돌려준다") Boolean optional) {
		String contents = this.readOrNull(fileFullPath);
		if (contents == null) {
			return CANNOT_READ_MESSAGE + fileFullPath;
		}
		if (heading == null || heading.isBlank()) {
			return "실패: heading이 비어 있습니다.";
		}
		String wanted = heading.trim();
		String[] lines = contents.split("\r?\n", -1);
		// 글자가 같은 제목을 먼저, 없으면 꾸밈을 뗀 모양이 같은 제목을 찾는다
		int start = findHeading(lines, wanted, false);
		if (start < 0) {
			start = findHeading(lines, wanted, true);
		}
		int level = -1;
		StringBuilder section = new StringBuilder();
		for (int i = start < 0 ? lines.length : start; i < lines.length; i++) {
			String line = lines[i];
			int lineLevel = headingLevel(line);
			if (level < 0) {
				level = lineLevel;
				continue;
			}
			if (lineLevel > 0 && lineLevel <= level) {
				break;
			}
			section.append(line).append('\n');
		}
		String text = section.toString().strip();
		if (text.isEmpty() && Boolean.TRUE.equals(optional)) {
			return "";
		}
		if (level < 0) {
			return "실패: 제목 '" + wanted + "'이(가) 없습니다: " + fileFullPath;
		}
		if (text.isEmpty()) {
			return "실패: 제목 '" + wanted + "' 아래에 내용이 없습니다: " + fileFullPath;
		}
		return text;
	}

	/** 제목 줄의 위치. loose면 꾸밈을 뗀 모양으로 견줍니다. 없으면 -1 */
	private static int findHeading(String[] lines, String wanted, boolean loose) {
		for (int i = 0; i < lines.length; i++) {
			int lineLevel = headingLevel(lines[i]);
			if (lineLevel == 0) {
				continue;
			}
			String text = lines[i].substring(lineLevel).trim();
			if (loose ? sameHeading(text, wanted) : text.equalsIgnoreCase(wanted)) {
				return i;
			}
		}
		return -1;
	}

	/**
	 * <pre>
	 * 꾸밈을 뗀 제목이 같은지 봅니다. 떼는 것: 강조·코드 표시(* _ `), 앞의 번호("4.", "4.1", "4)", "IV.", "가.", 두 자리까지),
	 * 끝의 괄호 설명("(설명)", "（…）"), 끝의 콜론, 겹친 공백. 대소문자는 가리지 않습니다.
	 * 예: "## 4. **제목** (덧붙인 설명):" 은 "제목"과 같습니다. "제목 목록"은 다릅니다.
	 * </pre>
	 */
	static boolean sameHeading(String text, String wanted) {
		String a = plainHeading(text);
		return a.length() > 0 && a.equalsIgnoreCase(plainHeading(wanted));
	}

	/** 꾸밈을 뗀 제목 글자(sameHeading 참고). 표 머리줄 이름을 견줄 때도 씁니다 */
	static String plainHeading(String text) {
		String value = text == null ? "" : text.replace("*", "").replace("`", "").replace("_", " ").trim();
		value = value.replaceFirst("^(\\d{1,2}(\\.\\d{1,2})*[.)]?|[IVXivx]+[.)]|[가-하][.)])\\s+", "");
		value = value.replaceFirst("[:：]\\s*$", "").trim();
		value = value.replaceFirst("\\s*[(（][^()（）]*[)）]\\s*$", "").trim();
		value = value.replaceFirst("[:：]\\s*$", "").trim();
		return value.replaceAll("\\s+", " ");
	}

	/** 마크다운 제목 줄이면 '#'의 개수(1~6), 아니면 0을 돌려줍니다. "#" 다음에 공백이 있어야 제목입니다. */
	private static int headingLevel(String line) {
		int count = 0;
		while (count < line.length() && line.charAt(count) == '#') {
			count++;
		}
		if (count == 0 || count > 6 || (count < line.length() && line.charAt(count) != ' ' && line.charAt(count) != '\t')) {
			return 0;
		}
		return count;
	}

	@ReplaySafe(read = { "fileFullPath" })
	@Tool(description = "절대경로 fileFullPath 파일의 끝부분만 읽어서 반환한다. 로그 파일처럼 크고 최근 내용(끝부분)이 중요한 파일을 읽을 때 사용한다.")
	public String readFileTail(@ToolParam String fileFullPath) {
		String contents = this.readOrNull(fileFullPath);
		if (contents == null) {
			return CANNOT_READ_MESSAGE + fileFullPath;
		}
		int maxChars = this.intProperty("max-read-chars", DEFAULT_MAX_READ_CHARS);
		if (contents.length() <= maxChars) {
			return contents;
		}
		return "...(파일이 커서 전체 " + contents.length() + "자 중 끝 " + maxChars + "자만 반환했습니다.)\n\n"
			+ contents.substring(contents.length() - maxChars);
	}

	@ReplaySafe(write = { "baseDir", "fileFullPath" })
	@Tool(description = "작업 폴더 baseDir 안에 잘못 만든 파일 하나를 지운다. baseDir 밖의 파일과 폴더는 지우지 않는다. "
		+ "원본에서 없애야 하는 파일은 지우는 것이 아니라 삭제 목록에 적는다.")
	public String deleteWorkFile(@ToolParam(description = "작업 폴더의 절대경로") String baseDir,
			@ToolParam(description = "지울 파일의 절대경로(baseDir 아래)") String fileFullPath) {
		try {
			if (baseDir == null || baseDir.isBlank() || fileFullPath == null || fileFullPath.isBlank()) {
				return "실패: baseDir과 fileFullPath를 모두 적어야 합니다.";
			}
			java.nio.file.Path base = java.nio.file.Paths.get(baseDir.trim()).toAbsolutePath().normalize();
			java.nio.file.Path file = java.nio.file.Paths.get(fileFullPath.trim()).toAbsolutePath().normalize();
			if (!file.startsWith(base) || file.equals(base)) {
				return "실패: 작업 폴더(" + base + ") 아래의 파일만 지울 수 있습니다: " + file;
			}
			if (!java.nio.file.Files.isRegularFile(file)) {
				return "실패: 파일이 없습니다: " + file;
			}
			// 링크를 거쳐 작업 폴더 밖을 가리키는 것도 막는다
			if (!file.toRealPath().startsWith(base.toRealPath())) {
				return "실패: 작업 폴더 밖을 가리키는 파일입니다: " + file;
			}
			java.nio.file.Files.delete(file);
			return "지웠습니다: " + file;
		} catch (java.io.IOException e) {
			return "실패: 지우지 못했습니다: " + e.getMessage();
		}
	}

	@ReplaySafe(write = { "fileFullPath" })
	@Tool(description = "절대경로 filePath의 파일을 삭제한다. 사용자가 '파일 삭제' 등을 요청할 때 사용한다.")
	public void deleteFile(@ToolParam String fileFullPath) {
		net.dstone.common.utils.FileUtil.deleteFile(fileFullPath);
	}
	
	@ReplaySafe(write = { "fileFullPath" })
	@Tool(description = "절대경로 filePath의 디렉토리(폴더)를 삭제한다. 사용자가 '경로 삭제'/'폴더 삭제'/'디렉토리 삭제' 등을 요청할 때 사용한다.")
	public void deleteDir(@ToolParam String fileFullPath) {
		net.dstone.common.utils.FileUtil.deleteDir(fileFullPath);
	}


	/**
	 * <pre>
	 * 파일을 새로 쓰거나 덮어씁니다. 받은 내용을 한 글자도 바꾸지 않고 그대로 저장합니다.
	 *
	 * 내용을 줄 단위로 잘라서 저장하면 안 됩니다. 줄을 나누는 순간 줄바꿈이 사라지고(공통 StringUtil.toStrArray는 들여쓰기까지 지웁니다)
	 * 소스 파일이 한 줄로 붙어 버립니다. 그리고 긴 문서가 끊기는 것은 파일을 쓰는 쪽이 아니라 모델이 Tool 인자를 만드는 쪽의
	 * 출력 토큰 한도 때문이라, 여기서 나눠 써도 해결되지 않습니다(그 대책이 appendFile, replaceInFile, copyFileWithReplace입니다).
	 *
	 * 저장하지 못하면 "실패: ..."로 답합니다. 그래서 TOOL step이 저장 실패를 실패로 알아봅니다.
	 * </pre>
	 */
	@ReplaySafe(write = { "filePath" })
	@Tool(description = "절대경로 filePath(폴더+파일명)에 fileContents 내용으로 파일을 저장한다. 폴더가 없으면 만들고, 파일이 있으면 덮어쓴다. 저장 결과 안내 문구를 돌려준다. "
		+ "이미 있는 파일의 일부만 고칠 때는 이 Tool로 전체를 다시 쓰지 말고 replaceInFile이나 editFileTexts를 사용한다.")
	public String writeFile(@ToolParam(description = "저장할 파일의 절대경로(파일명 포함)") String filePath, @ToolParam (description = "파일 내용")String fileContents) {
		if (filePath == null || filePath.isBlank()) {
			return "실패: filePath가 비어 있습니다.";
		}
		File file = new File(filePath.trim());
		try {
			if (file.getParentFile() != null) {
				Files.createDirectories(file.getParentFile().toPath());
			}
			String contents = fileContents == null ? "" : fileContents;
			Files.write(file.toPath(), contents.getBytes(Charset.defaultCharset()), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
			return "저장했습니다. 파일은 전체 " + contents.length() + "자입니다: " + this.toPath(file);
		} catch (Exception e) {
			return "실패: 파일을 저장하지 못했습니다(" + e.getClass().getSimpleName() + ": " + e.getMessage() + "): " + filePath;
		}
	}
	
	/**
	 * <pre>
	 * JSON 목록에 항목 하나를 넣습니다. key 필드 값이 같은 항목이 있으면 바꾸고, 없으면 뒤에 붙입니다.
	 * list를 비우면 파일 전체가 목록입니다. list를 적으면 파일은 객체이고 그 이름의 칸이 목록입니다(다른 칸은 그대로 둡니다).
	 * 여러 건을 차례로 확인하는 Agent가 하나를 확인할 때마다 적어 두는 용도입니다. 마지막 답 하나에만 결과를 담으면,
	 * 그 답이 글로 끝나거나 실패할 때 확인한 것이 모두 사라집니다(REQ-20261218-001: 통과 9건 가운데 2건만 남음).
	 * 한 답에서 여러 번 불러도 서로 덮어쓰지 않도록 한 번에 하나씩 처리합니다.
	 * merge가 true면 같은 key의 항목에서 item에 적은 칸만 덮고 나머지 칸은 남깁니다(없는 항목이면 그대로 넣습니다).
	 * 목록의 차례에 뜻이 있으면 afterKey로 자리를 정합니다. 그 key의 항목 바로 뒤로 넣거나 옮기고, {@value #FIRST_PLACE}면 맨 앞입니다.
	 * </pre>
	 */
	@ReplaySafe(write = { "filePath" })
	@Tool(description = "filePath의 JSON 목록에 item 하나를 적는다. key 필드(기본 id) 값이 같은 항목이 있으면 바꾼다. "
		+ "list를 적으면 파일을 객체로 보고 그 이름의 목록에 적는다(객체의 다른 칸은 그대로, 파일이 없으면 만든다). 비우면 파일 전체가 목록이다. "
		+ "merge를 true로 하면 같은 key의 항목에서 item에 적은 칸만 덮고 다른 칸은 남긴다(없으면 추가). 비우면 항목을 통째로 바꾼다. "
		+ "afterKey를 적으면 key 값이 그것인 항목 바로 뒤로 넣거나 옮긴다(^면 맨 앞). 비우면 있던 자리를 두고, 새 항목은 맨 뒤에 붙인다. "
		+ "항목을 하나 확인할 때마다 바로 적어 둔다. 저장 결과 안내 문구를 돌려준다.")
	public synchronized String recordItem(@ToolParam(description = "기록 파일의 절대경로(파일명 포함)") String filePath,
			@ToolParam(description = "적을 항목(필드: 값)") Map<String, Object> item,
			@ToolParam(required = false, description = "같은 항목인지 가리는 필드. 비우면 id") String key,
			@ToolParam(required = false, description = "객체 파일 안의 목록 이름. 비우면 파일 전체가 목록") String list,
			@ToolParam(required = false, description = "true면 같은 항목의 적은 칸만 덮는다. 비우면 통째로 바꾼다") Boolean merge,
			@ToolParam(required = false, description = "이 key 값의 항목 바로 뒤에 둔다. ^면 맨 앞. 비우면 자리를 정하지 않는다") String afterKey) {
		String name = key == null || key.isBlank() ? "id" : key.trim();
		if (filePath == null || filePath.isBlank() || item == null || item.get(name) == null) {
			return "실패: filePath와 " + name + " 필드가 있는 item이 필요합니다.";
		}
		File file = new File(filePath.trim());
		try {
			String listName = list == null || list.isBlank() ? null : list.trim();
			Map<String, Object> document = null;
			List<Object> items = new ArrayList<>();
			if (listName == null) {
				if (file.isFile()) {
					items.addAll(RECORDS.readValue(Files.readString(file.toPath(), StandardCharsets.UTF_8), List.class));
				}
			} else {
				document = this.readRecordObject(file);
				if (document == null) {
					return "실패: 파일이 JSON 객체가 아니어서 list를 쓸 수 없습니다: " + filePath;
				}
				Object current = document.get(listName);
				if (current != null && !(current instanceof List)) {
					return "실패: " + listName + " 칸이 목록이 아닙니다: " + filePath;
				}
				if (current != null) {
					items.addAll((List<?>) current);
				}
				document.put(listName, items);
			}
			int at = -1;
			for (int i = 0; i < items.size(); i++) {
				if (isSameItem(items.get(i), name, item.get(name))) {
					at = i;
				}
			}
			Object written = item;
			if (at >= 0 && Boolean.TRUE.equals(merge)) {
				Map<Object, Object> merged = new LinkedHashMap<Object, Object>((Map<?, ?>) items.get(at));
				merged.putAll(item);
				written = merged;
			}
			String after = afterKey == null ? "" : afterKey.strip();
			if (after.isEmpty()) {
				if (at < 0) {
					items.add(written);
				} else {
					items.set(at, written);
				}
			} else {
				if (after.equals(String.valueOf(item.get(name)))) {
					return "실패: afterKey가 자기 자신입니다: " + after;
				}
				if (at >= 0) {
					items.remove(at);
				}
				int place = FIRST_PLACE.equals(after) ? 0 : -1;
				for (int i = 0; i < items.size() && !FIRST_PLACE.equals(after); i++) {
					if (isSameItem(items.get(i), name, after)) {
						place = i + 1;
					}
				}
				if (place < 0) {
					return "실패: afterKey의 항목이 없습니다: " + after;
				}
				items.add(place, written);
			}
			this.writeRecords(file, document == null ? items : document);
			return "기록했습니다(모두 " + items.size() + "건): " + item.get(name);
		} catch (Exception e) {
			return "실패: 기록하지 못했습니다(" + e.getClass().getSimpleName() + ": " + e.getMessage() + "): " + filePath;
		}
	}

	/** afterKey 없이 부르는 길입니다(자리를 정하지 않습니다). Tool로는 내놓지 않습니다. */
	public String recordItem(String filePath, Map<String, Object> item, String key, String list, Boolean merge) {
		return this.recordItem(filePath, item, key, list, merge, null);
	}

	/** merge 없이 부르는 길입니다(항목을 통째로 바꿉니다). Tool로는 내놓지 않습니다. */
	public String recordItem(String filePath, Map<String, Object> item, String key, String list) {
		return this.recordItem(filePath, item, key, list, null);
	}

	/**
	 * <pre>
	 * 글 목록(또는 객체 목록)을 JSON 목록에 새 번호를 매겨 더합니다. 번호를 만들 수 없는 곳(TOOL step)에서 recordItem 대신 씁니다.
	 * 만든 글이 같은 항목이 이미 있으면 건너뛰고, 번호는 목록에 있는 가장 큰 번호 다음부터 PREFIX-NN으로 매깁니다.
	 * format은 {칸 이름} 자리에 항목의 값을 넣는 것뿐입니다. 없는 칸은 빈 글자이고 조건이나 계산은 없습니다.
	 *
	 * YAML 예:
	 *   tool: addItems
	 *   with: { filePath: "${input}/out/note.json", list: notes, items: "${state.questions}", idPrefix: N, format: "{at} - {question}" }
	 * </pre>
	 */
	@ReplaySafe(write = { "filePath" })
	@Tool(description = "items의 글(객체면 format의 {칸}을 채운 글, format이 없으면 그 객체의 field 칸)을 filePath의 JSON 목록(list를 적으면 객체 파일의 그 목록)에 {id, field} 항목으로 더한다. "
		+ "같은 글이 있으면 건너뛰고 id는 idPrefix-NN으로 있는 가장 큰 번호 다음부터 매긴다. 저장 결과 안내 문구를 돌려준다.")
	public synchronized String addItems(@ToolParam(description = "기록 파일의 절대경로(파일명 포함)") String filePath,
			@ToolParam(required = false, description = "객체 파일 안의 목록 이름. 비우면 파일 전체가 목록") String list,
			@ToolParam(required = false, description = "더할 글 목록이나 객체 목록. 없으면 아무것도 하지 않는다") List<Object> items,
			@ToolParam(description = "번호 앞의 글자(예: N이면 N-01)") String idPrefix,
			@ToolParam(required = false, description = "글을 담는 칸. 비우면 text") String field,
			@ToolParam(required = false, description = "객체 항목으로 글을 만드는 모양. {칸} 자리에 값을 넣는다") String format) {
		if (filePath == null || filePath.isBlank() || idPrefix == null || idPrefix.isBlank()) {
			return "실패: filePath와 idPrefix가 필요합니다.";
		}
		String textField = field == null || field.isBlank() ? "text" : field.trim();
		List<String> texts = new ArrayList<String>();
		for (Object one : items == null ? new ArrayList<Object>() : items) {
			String text = textOfItem(one, textField, format);
			if (!text.isEmpty() && !texts.contains(text)) {
				texts.add(text);
			}
		}
		if (texts.isEmpty()) {
			return "더한 것이 없습니다.";
		}
		File file = new File(filePath.trim());
		try {
			String listName = list == null || list.isBlank() ? null : list.trim();
			Map<String, Object> document = null;
			List<Object> records = new ArrayList<Object>();
			if (listName == null) {
				if (file.isFile()) {
					records.addAll(RECORDS.readValue(Files.readString(file.toPath(), StandardCharsets.UTF_8), List.class));
				}
			} else {
				document = this.readRecordObject(file);
				if (document == null) {
					return "실패: 파일이 JSON 객체가 아니어서 list를 쓸 수 없습니다: " + filePath;
				}
				Object current = document.get(listName);
				if (current != null && !(current instanceof List)) {
					return "실패: " + listName + " 칸이 목록이 아닙니다: " + filePath;
				}
				if (current != null) {
					records.addAll((List<?>) current);
				}
				document.put(listName, records);
			}
			String prefix = idPrefix.trim() + "-";
			Pattern numbered = Pattern.compile(Pattern.quote(prefix) + "(\\d{1,9})");
			int max = 0;
			for (Object record : records) {
				if (record instanceof Map) {
					java.util.regex.Matcher matcher = numbered.matcher(String.valueOf(((Map<?, ?>) record).get("id")));
					if (matcher.matches()) {
						max = Math.max(max, Integer.parseInt(matcher.group(1)));
					}
				}
			}
			int added = 0;
			for (String text : texts) {
				boolean there = false;
				for (Object record : records) {
					there = there || isSameItem(record, textField, text);
				}
				if (there) {
					continue;
				}
				max++;
				added++;
				Map<String, Object> record = new LinkedHashMap<String, Object>();
				record.put("id", prefix + (max < 10 ? "0" : "") + max);
				record.put(textField, text);
				records.add(record);
			}
			if (added > 0) {
				this.writeRecords(file, document == null ? records : document);
			}
			return added + "건을 더했습니다(모두 " + records.size() + "건).";
		} catch (Exception e) {
			return "실패: 더하지 못했습니다(" + e.getClass().getSimpleName() + ": " + e.getMessage() + "): " + filePath;
		}
	}

	private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}]+)\\}");

	/** 더할 항목 하나의 글. 객체는 format의 {칸}을 채우고, format이 없으면 field 칸의 값 */
	private static String textOfItem(Object item, String field, String format) {
		if (!(item instanceof Map)) {
			return item == null ? "" : String.valueOf(item).strip();
		}
		Map<?, ?> map = (Map<?, ?>) item;
		if (format == null || format.isBlank()) {
			return map.get(field) == null ? "" : String.valueOf(map.get(field)).strip();
		}
		java.util.regex.Matcher matcher = PLACEHOLDER.matcher(format);
		StringBuilder text = new StringBuilder();
		boolean filled = false;
		while (matcher.find()) {
			Object value = map.get(matcher.group(1).strip());
			filled = filled || (value != null && !String.valueOf(value).isBlank());
			matcher.appendReplacement(text, java.util.regex.Matcher.quoteReplacement(value == null ? "" : String.valueOf(value)));
		}
		matcher.appendTail(text);
		// 채운 값이 하나도 없으면 더할 내용이 없는 항목으로 봅니다
		return filled ? text.toString().strip() : "";
	}

	/**
	 * <pre>
	 * recordItem으로 적은 목록에서 항목 하나를 뺍니다. 뺄 항목(파일, 목록)이 없으면 실패가 아니라 "없음: ..."으로 알립니다.
	 * </pre>
	 */
	@ReplaySafe(write = { "filePath" })
	@Tool(description = "filePath의 JSON 목록에서 key 필드(기본 id) 값이 keyValue인 항목을 뺀다. list를 적으면 객체 파일의 그 이름의 목록에서, 비우면 파일 전체 목록에서 뺀다. "
		+ "그런 항목이 없으면 '없음: ...'으로 알린다.")
	public synchronized String removeItem(@ToolParam(description = "기록 파일의 절대경로(파일명 포함)") String filePath,
			@ToolParam(description = "뺄 항목의 key 값") String keyValue,
			@ToolParam(required = false, description = "항목을 가리는 필드. 비우면 id") String key,
			@ToolParam(required = false, description = "객체 파일 안의 목록 이름. 비우면 파일 전체가 목록") String list) {
		String name = key == null || key.isBlank() ? "id" : key.trim();
		if (filePath == null || filePath.isBlank() || keyValue == null || keyValue.isBlank()) {
			return "실패: filePath와 keyValue가 필요합니다.";
		}
		File file = new File(filePath.trim());
		if (!file.isFile()) {
			return "없음: 파일이 없어 뺄 항목이 없습니다: " + filePath;
		}
		try {
			String listName = list == null || list.isBlank() ? null : list.trim();
			Map<String, Object> document = null;
			List<Object> items = new ArrayList<>();
			if (listName == null) {
				items.addAll(RECORDS.readValue(Files.readString(file.toPath(), StandardCharsets.UTF_8), List.class));
			} else {
				document = this.readRecordObject(file);
				if (document == null) {
					return "실패: 파일이 JSON 객체가 아니어서 list를 쓸 수 없습니다: " + filePath;
				}
				Object current = document.get(listName);
				if (current == null) {
					return "없음: " + listName + " 목록이 없습니다: " + keyValue;
				}
				if (!(current instanceof List)) {
					return "실패: " + listName + " 칸이 목록이 아닙니다: " + filePath;
				}
				items.addAll((List<?>) current);
				document.put(listName, items);
			}
			boolean removed = false;
			for (int i = items.size() - 1; i >= 0; i--) {
				if (isSameItem(items.get(i), name, keyValue)) {
					items.remove(i);
					removed = true;
				}
			}
			if (!removed) {
				return "없음: " + name + "가 " + keyValue + "인 항목이 없습니다.";
			}
			this.writeRecords(file, document == null ? items : document);
			return "뺐습니다(남은 " + items.size() + "건): " + keyValue;
		} catch (Exception e) {
			return "실패: 빼지 못했습니다(" + e.getClass().getSimpleName() + ": " + e.getMessage() + "): " + filePath;
		}
	}

	/**
	 * <pre>
	 * 원본(JSON) 항목 하나의 글 칸에서 일부만 바꿉니다. JSON 파일 안의 글은 줄바꿈이 이스케이프라 editFileTexts로는 맞지 않고,
	 * recordItem의 merge로 고치면 긴 글 전체를 다시 보내야 합니다.
	 * 규칙은 editFileTexts와 같습니다(before는 칸의 글에서 정확히 한 번, 줄바꿈·들여쓰기 차이는 맞춤, 아니면 아무것도 바꾸지 않음).
	 * </pre>
	 */
	@ReplaySafe(write = { "filePath" })
	@Tool(description = "filePath의 JSON 원본에서 key 필드(기본 id) 값이 keyValue인 항목의 field 글에서 before를 after로 바꾼다. 긴 글의 일부만 고칠 때 쓴다. "
		+ "list를 적으면 객체 파일의 그 이름의 목록에서, 비우면 파일 전체 목록에서 찾는다. before는 그 글에 정확히 한 번만 나와야 하고, 아니면 아무것도 바꾸지 않고 '실패: ...'로 답한다. "
		+ "줄바꿈은 실제 줄바꿈으로 적는다.")
	@SuppressWarnings("unchecked")
	public synchronized String editItemText(@ToolParam(description = "원본 JSON 파일의 절대경로(파일명 포함)") String filePath,
			@ToolParam(description = "고칠 항목의 key 값") String keyValue,
			@ToolParam(description = "고칠 글 칸의 이름") String field,
			@ToolParam(description = "바꿀 대상(지금 글에 있는 그대로)") String before,
			@ToolParam(required = false, description = "바꾼 뒤의 글. 비우면 지운다") String after,
			@ToolParam(required = false, description = "항목을 가리는 필드. 비우면 id") String key,
			@ToolParam(required = false, description = "객체 파일 안의 목록 이름. 비우면 파일 전체가 목록") String list) {
		String name = key == null || key.isBlank() ? "id" : key.trim();
		if (filePath == null || filePath.isBlank() || keyValue == null || keyValue.isBlank() || field == null || field.isBlank() || before == null || before.isEmpty()) {
			return "실패: filePath, keyValue, field, before가 필요합니다.";
		}
		File file = new File(filePath.trim());
		if (!file.isFile()) {
			return CANNOT_READ_MESSAGE + filePath;
		}
		synchronized (EDIT_LOCK) {
			try {
				String listName = list == null || list.isBlank() ? null : list.trim();
				Object root = RECORDS.readValue(Files.readString(file.toPath(), StandardCharsets.UTF_8), Object.class);
				Object items = listName == null ? root : root instanceof Map ? ((Map<?, ?>) root).get(listName) : null;
				if (!(items instanceof List)) {
					return "실패: " + (listName == null ? "파일이 JSON 목록이 아닙니다" : listName + " 목록이 없습니다") + ": " + filePath;
				}
				Map<String, Object> item = null;
				for (Object one : (List<?>) items) {
					if (isSameItem(one, name, keyValue)) {
						item = (Map<String, Object>) one;
					}
				}
				if (item == null) {
					return "실패: " + name + "가 " + keyValue + "인 항목이 없습니다: " + filePath;
				}
				Object current = item.get(field.trim());
				if (!(current instanceof String)) {
					return "실패: " + keyValue + "의 " + field + " 칸은 글이 아닙니다.";
				}
				String contents = (String) current;
				boolean crlf = contents.contains("\r\n");
				String from = toLineBreak(before, crlf);
				String to = toLineBreak(after == null ? "" : after, crlf);
				if (from.equals(to)) {
					return "실패: before와 after가 같아서 바꿀 것이 없습니다. 아무것도 바꾸지 않았습니다.";
				}
				int found = countOf(contents, from);
				String changed;
				String note = "";
				if (found == 1) {
					int at = contents.indexOf(from);
					changed = contents.substring(0, at) + to + contents.substring(at + from.length());
				} else {
					LooseMatch loose = found == 0 ? looseMatch(contents, before, after == null ? "" : after) : null;
					if (loose == null || loose.count != 1) {
						int count = loose == null ? found : loose.count;
						return "실패: before가 " + keyValue + "의 " + field + " 칸에 " + count + "번 나옵니다(정확히 한 번이어야 합니다). 아무것도 바꾸지 않았습니다. "
							+ (count == 0 ? nearestText(contents, before) : "앞뒤 줄을 더 포함해 한 곳만 가리키게 하세요.");
					}
					changed = contents.substring(0, loose.start) + loose.replacement + contents.substring(loose.end);
					note = " " + LOOSE_NOTICE;
				}
				item.put(field.trim(), changed);
				this.writeRecords(file, root);
				return "고쳤습니다: " + keyValue + "의 " + field + " 칸." + note;
			} catch (Exception e) {
				return "실패: 고치지 못했습니다(" + e.getClass().getSimpleName() + ": " + e.getMessage() + "): " + filePath;
			}
		}
	}

	/**
	 * <pre>
	 * 객체 파일의 칸을 쓰거나 덮습니다. 파일이 없으면 만듭니다.
	 * 항목(객체)을 담은 목록이 이미 있는 칸은 recordItem/removeItem의 몫이라 여기서는 덮지 않습니다. 비었거나 없는 칸에는 목록을 한 번에 처음 적을 수 있습니다. 글자만 늘어놓은 목록은 항목을 가릴 key가 없어 여기서 씁니다.
	 * 하나라도 쓸 수 없는 칸이 있으면 아무것도 쓰지 않습니다.
	 * </pre>
	 */
	@ReplaySafe(write = { "filePath" })
	@Tool(description = "filePath의 JSON 객체 파일에 fields의 칸을 쓴다(있으면 덮어쓰고 다른 칸은 그대로, 파일이 없으면 만든다). "
		+ "객체를 담은 목록은 비었거나 없는 칸에 처음 적을 때만 쓴다(항목마다 id를 둔다). 이미 항목이 있는 칸은 recordItem/removeItem으로 고친다. 저장 결과 안내 문구를 돌려준다.")
	public synchronized String setFields(@ToolParam(description = "JSON 객체 파일의 절대경로(파일명 포함)") String filePath,
			@ToolParam(description = "쓸 칸(이름: 값)") Map<String, Object> fields) {
		if (filePath == null || filePath.isBlank() || fields == null || fields.isEmpty()) {
			return "실패: filePath와 fields가 필요합니다.";
		}
		File file = new File(filePath.trim());
		try {
			Map<String, Object> document = this.readRecordObject(file);
			if (document == null) {
				return "실패: 파일이 JSON 객체가 아닙니다(목록 파일에는 recordItem을 쓰세요): " + filePath;
			}
			for (Map.Entry<String, Object> field : fields.entrySet()) {
				if (isItemList(document.get(field.getKey()))) {
					return "실패: " + field.getKey() + " 칸에는 항목이 이미 있습니다. recordItem/removeItem으로 고치세요. 아무것도 쓰지 않았습니다.";
				}
			}
			document.putAll(fields);
			this.writeRecords(file, document);
			return "저장했습니다: " + String.join(", ", fields.keySet());
		} catch (Exception e) {
			return "실패: 저장하지 못했습니다(" + e.getClass().getSimpleName() + ": " + e.getMessage() + "): " + filePath;
		}
	}

	/**
	 * <pre>
	 * JSON 목록의 모든 항목에서 fields 칸을 지웁니다. 다른 칸과 항목 순서는 그대로입니다.
	 * 결과 폴더를 비우고 처음부터 다시 만들 때, 항목에 남은 지난 진행 표시(상태, 메모)가 "이미 했다"로 읽히지 않게 하려고 씁니다.
	 * 파일이 없으면 지울 것이 없으므로 아무것도 하지 않습니다.
	 * </pre>
	 */
	@ReplaySafe(write = { "filePath" })
	@Tool(description = "filePath의 JSON 목록(list를 적으면 객체 파일의 그 이름의 목록, 비우면 파일 전체 목록)의 모든 항목에서 fields 칸을 지운다. "
		+ "다른 칸은 그대로다. 파일이 없으면 아무것도 하지 않는다. 지운 항목 수 안내 문구를 돌려준다.")
	public synchronized String clearItemFields(@ToolParam(description = "JSON 파일의 절대경로(파일명 포함)") String filePath,
			@ToolParam(required = false, description = "객체 파일 안의 목록 이름. 비우면 파일 전체가 목록") String list,
			@ToolParam(description = "지울 칸 이름들") List<String> fields) {
		if (filePath == null || filePath.isBlank() || fields == null || fields.isEmpty()) {
			return "실패: filePath와 fields가 필요합니다.";
		}
		File file = new File(filePath.trim());
		if (!file.isFile()) {
			return "지울 것이 없습니다(파일 없음): " + filePath;
		}
		try {
			Object document = RECORDS.readValue(Files.readString(file.toPath(), StandardCharsets.UTF_8), Object.class);
			Object target = document;
			if (list != null && !list.isBlank()) {
				target = document instanceof Map ? ((Map<?, ?>) document).get(list.trim()) : null;
			}
			if (!(target instanceof List)) {
				return "실패: 목록을 찾지 못했습니다" + (list == null || list.isBlank() ? "" : "(" + list + ")") + ": " + filePath;
			}
			int cleared = 0;
			for (Object item : (List<?>) target) {
				if (!(item instanceof Map)) {
					continue;
				}
				boolean touched = false;
				for (String field : fields) {
					if (((Map<?, ?>) item).containsKey(field)) {
						((Map<?, ?>) item).remove(field);
						touched = true;
					}
				}
				if (touched) {
					cleared++;
				}
			}
			this.writeRecords(file, document);
			return "지웠습니다: 항목 " + cleared + "개의 " + String.join(", ", fields);
		} catch (Exception e) {
			return "실패: 지우지 못했습니다(" + e.getClass().getSimpleName() + ": " + e.getMessage() + "): " + filePath;
		}
	}

	/** 객체 파일을 읽습니다. 파일이 없으면 빈 객체, 객체가 아니면 null입니다. */
	@SuppressWarnings("unchecked")
	private Map<String, Object> readRecordObject(File file) throws IOException {
		if (!file.isFile()) {
			return new LinkedHashMap<String, Object>();
		}
		Object value = RECORDS.readValue(Files.readString(file.toPath(), StandardCharsets.UTF_8), Object.class);
		return value instanceof Map ? (Map<String, Object>) value : null;
	}

	/** 기록 파일을 들여쓴 JSON(UTF-8)으로 씁니다. 폴더가 없으면 만듭니다. */
	private void writeRecords(File file, Object value) throws IOException {
		if (file.getParentFile() != null) {
			Files.createDirectories(file.getParentFile().toPath());
		}
		Files.writeString(file.toPath(), RECORDS.writerWithDefaultPrettyPrinter().writeValueAsString(value), StandardCharsets.UTF_8);
	}

	/** 항목의 name 필드 값이 expected와 같은지 글자로 견줍니다. */
	private static boolean isSameItem(Object item, String name, Object expected) {
		return item instanceof Map && String.valueOf(expected).equals(String.valueOf(((Map<?, ?>) item).get(name)));
	}

	/** 객체를 하나라도 담은 목록인지 봅니다. */
	private static boolean isItemList(Object value) {
		if (!(value instanceof List)) {
			return false;
		}
		for (Object one : (List<?>) value) {
			if (one instanceof Map) {
				return true;
			}
		}
		return false;
	}

	/**
	 * <pre>
	 * 파일 끝에 내용을 이어 붙입니다.
	 *
	 * 긴 문서를 writeFile 한 번으로 쓰면 모델의 출력 토큰 한도(max-tokens)에 걸려 인자가 중간에 끊깁니다.
	 * 추론을 하는 모델은 추론에 쓴 분량도 그 한도에 들어가서, 1만 자 남짓한 문서에서도 끊깁니다.
	 * 그래서 앞부분은 writeFile로, 나머지는 이 Tool로 나눠 쓰게 합니다.
	 * 글자셋은 writeFile과 같습니다(실행 환경의 기본 글자셋).
	 * </pre>
	 */
	@ReplaySafe(write = { "filePath" })
	@Tool(description = "절대경로 filePath 파일의 끝에 fileContents를 이어 붙인다(파일이 없으면 새로 만든다). 긴 문서를 나눠서 저장할 때 사용한다: "
		+ "writeFile로 앞부분을 저장한 뒤 이 Tool로 나머지를 순서대로 이어 붙인다. 줄바꿈은 자동으로 넣지 않으므로 fileContents의 첫머리에 필요한 줄바꿈을 직접 넣어라. "
		+ "저장한 뒤 파일의 전체 글자 수를 알려 준다.")
	public String appendFile(@ToolParam(description = "이어 붙일 파일의 절대경로(파일명 포함)") String filePath, @ToolParam(description = "이어 붙일 내용") String fileContents) {
		if (filePath == null || filePath.isBlank()) {
			return "실패: filePath가 비어 있습니다.";
		}
		File file = new File(filePath.trim());
		try {
			if (file.getParentFile() != null) {
				Files.createDirectories(file.getParentFile().toPath());
			}
			String contents = fileContents == null ? "" : fileContents;
			// 이미 있는 파일에 붙일 때는 그 파일의 글자셋과 줄바꿈 방식을 따릅니다. 따르지 않으면 EUC-KR 파일 끝의 한글이 깨지고,
			// CRLF 파일 끝에 LF 줄이 섞입니다. 새 파일이면 writeFile과 같게(실행 환경의 기본 글자셋, 받은 그대로) 씁니다.
			Charset charset = Charset.defaultCharset();
			if (file.isFile() && file.length() > 0) {
				byte[] existing = Files.readAllBytes(file.toPath());
				charset = charsetOf(existing);
				if (new String(existing, charset).contains("\r\n")) {
					contents = toLineBreak(contents, true);
				}
			}
			Files.write(file.toPath(), contents.getBytes(charset), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
			String saved = new String(Files.readAllBytes(file.toPath()), charset);
			return "이어 붙였습니다. 지금 파일은 전체 " + saved.length() + "자입니다: " + this.toPath(file);
		} catch (Exception e) {
			return "실패: 파일에 이어 붙이지 못했습니다(" + e.getClass().getSimpleName() + ": " + e.getMessage() + "): " + filePath;
		}
	}

	/**
	 * 파일을 읽고 고쳐서 다시 쓰는 Tool들이 같은 파일을 동시에 건드리지 않게 하는 잠금입니다(forEach step은 동시에 실행됩니다).
	 * 실행 관리 화면에서 문서를 고쳐 저장할 때(api.service.WorkFlowFileService)도 이 잠금을 함께 씁니다.
	 */
	public static final Object EDIT_LOCK = new Object();

	/**
	 * <pre>
	 * 파일에서 정확히 한 곳만 바꿉니다.
	 *
	 * 300줄짜리 파일의 한 줄을 고치려고 writeFile로 파일 전체를 다시 쓰면, 그 전체가 모델의 출력 토큰이 되어 한도에 걸리고
	 * 고치지 않을 부분까지 모델이 옮겨 적다가 바꿔 버릴 수 있습니다. 이 Tool은 바꿀 부분만 받습니다.
	 *
	 * - oldText가 파일에 정확히 한 번 나올 때만 바꿉니다. 없거나 여러 번 나오면 바꾸지 않고 "실패: ..."로 답합니다
	 *   (엉뚱한 곳을 바꾸는 것보다 안 바꾸는 쪽이 안전합니다).
	 * - 줄바꿈 방식만 다른 것은 맞춰 줍니다. 모델은 줄바꿈을 LF로 보내는데 Windows에서 만든 소스는 CRLF라서,
	 *   글자 그대로만 견주면 여러 줄짜리 oldText는 하나도 찾지 못합니다. newText의 줄바꿈도 파일의 방식으로 바꿉니다.
	 * - 파일의 글자셋을 그대로 지킵니다(UTF-8로 읽히면 UTF-8, 아니면 MS949).
	 * - 들여쓰기·공백만 다른 것도 맞춰 줍니다. 글자 그대로 못 찾으면 공백을 빼고 줄 단위로 다시 견주고,
	 *   딱 한 곳만 맞으면 파일의 들여쓰기에 맞춰 바꿉니다(looseMatch). 모델은 탭 개수를 잘 못 맞춥니다.
	 * - newText를 비우면 그 부분을 지웁니다.
	 * - 못 찾았을 때는 파일의 그 자리가 실제로 어떻게 생겼는지를 답에 붙입니다(nearestText).
	 *   "못 찾았다"만 돌려주면 모델이 같은 oldText를 그대로 다시 보내는 일을 되풀이합니다.
	 * - oldText와 newText가 같으면 바꾸지 않고 "실패: ..."로 답합니다. 할 일을 마친 모델이 아무것도 바뀌지 않는 호출을 이어 가는 것을 끊습니다.
	 * </pre>
	 */
	@ReplaySafe(write = { "filePath" })
	@Tool(description = "절대경로 filePath 파일에서 oldText를 newText로 바꾼다. 이미 있는 파일의 일부를 고칠 때 쓴다(파일 전체를 writeFile로 다시 쓰지 않는다). "
		+ "oldText는 파일에 정확히 한 번만 나와야 한다. 없거나 여러 번 나오면 아무것도 바꾸지 않고 '실패: ...'로 답한다 - 그때는 앞뒤 줄을 더 포함해 한 곳만 가리키게 한다. "
		+ "줄 단위로 적은 oldText는 들여쓰기·공백 개수가 파일과 조금 달라도 글자가 같으면 찾아서 파일의 들여쓰기에 맞춰 바꾼다. "
		+ "못 찾았을 때는 파일의 그 자리에 실제로 있는 글자를 답에 붙여 주니, 파일을 다시 읽지 말고 그 글자로 oldText를 고쳐 다시 부른다. "
		+ "줄바꿈 방식(CRLF/LF)의 차이는 자동으로 맞춘다. newText를 빈 글자로 주면 그 부분을 지운다. 줄을 끼워 넣으려면 oldText에 기준이 되는 줄을, newText에 그 줄과 새 줄을 함께 적는다.")
	public String replaceInFile(
			@ToolParam(description = "고칠 파일의 절대경로(파일명 포함)") String filePath,
			@ToolParam(description = "바꿀 대상. 파일에 있는 글자 그대로(들여쓰기와 줄바꿈 포함)") String oldText,
			@ToolParam(required = false, description = "바꾼 뒤의 글자. 비우면 oldText를 지운다") String newText) {
		if (filePath == null || filePath.isBlank()) {
			return "실패: filePath가 비어 있습니다.";
		}
		if (oldText == null || oldText.isEmpty()) {
			return "실패: oldText가 비어 있습니다. 파일 끝에 덧붙이려면 appendFile을 사용하세요.";
		}
		if (toLineBreak(oldText, false).equals(toLineBreak(newText == null ? "" : newText, false))) {
			return "실패: oldText와 newText가 같아서 바꿀 것이 없습니다. 아무것도 바꾸지 않았습니다. 할 일을 모두 마쳤으면 Tool을 더 부르지 말고 답하세요.";
		}
		File file = new File(filePath.trim());
		if (!file.isFile()) {
			return CANNOT_READ_MESSAGE + filePath;
		}
		synchronized (EDIT_LOCK) {
			try {
				byte[] bytes = Files.readAllBytes(file.toPath());
				Charset charset = charsetOf(bytes);
				String contents = new String(bytes, charset);
				String from = oldText;
				String to = newText == null ? "" : newText;
				int found = countOf(contents, from);
				if (found == 0) {
					// 줄바꿈 방식만 달라서 못 찾은 것일 수 있습니다. 파일의 방식에 맞춰 다시 찾아 봅니다.
					boolean crlfFile = contents.contains("\r\n");
					from = toLineBreak(oldText, crlfFile);
					to = toLineBreak(to, crlfFile);
					found = countOf(contents, from);
				}
				if (found == 0) {
					// 들여쓰기·공백만 다른 것일 수 있습니다. 공백을 빼고 견줘 한 곳만 맞으면 그 자리를 바꿉니다.
					LooseMatch loose = looseMatch(contents, oldText, newText == null ? "" : newText);
					if (loose.count == 1) {
						String changed = contents.substring(0, loose.start) + loose.replacement + contents.substring(loose.end);
						Files.write(file.toPath(), changed.getBytes(charset), StandardOpenOption.TRUNCATE_EXISTING);
						return "바꿨습니다(" + loose.line + "번째 줄부터). " + LOOSE_NOTICE + " 파일은 전체 " + changed.length() + "자입니다: " + this.toPath(file);
					}
					if (loose.count > 1) {
						return "실패: 들여쓰기·공백을 빼고 견주면 oldText가 파일에 " + loose.count + "번 나옵니다. 아무것도 바꾸지 않았습니다. 앞뒤 줄을 더 포함해 한 곳만 가리키게 하세요: " + this.toPath(file);
					}
					return "실패: oldText를 파일에서 찾지 못했습니다. 아무것도 바꾸지 않았습니다. 같은 oldText로 다시 부르지 마세요. "
						+ nearestText(contents, oldText) + "\n파일: " + this.toPath(file);
				}
				if (found > 1) {
					return "실패: oldText가 파일에 " + found + "번 나옵니다. 아무것도 바꾸지 않았습니다. 앞뒤 줄을 더 포함해 한 곳만 가리키게 하세요: " + this.toPath(file);
				}
				int at = contents.indexOf(from);
				String changed = contents.substring(0, at) + to + contents.substring(at + from.length());
				Files.write(file.toPath(), changed.getBytes(charset), StandardOpenOption.TRUNCATE_EXISTING);
				return "바꿨습니다(" + lineOf(contents, at) + "번째 줄부터). 파일은 전체 " + changed.length() + "자입니다: " + this.toPath(file);
			} catch (Exception e) {
				return "실패: 파일을 고치지 못했습니다(" + e.getClass().getSimpleName() + ": " + e.getMessage() + "): " + filePath;
			}
		}
	}

	/**
	 * <pre>
	 * 파일 하나의 여러 곳을 한 번에 고칩니다. "이 글자를 저 글자로"(before → after)와 "파일 끝에 덧붙이기"(append)를 섞어 담을 수 있습니다.
	 *
	 * - 하나라도 맞지 않으면(before가 없거나 여러 번 나옴) 아무것도 바꾸지 않고 "실패: ..."로 이유를 모두 알려 줍니다.
	 *   절반만 고쳐진 파일은 무엇이 적용됐는지 알기 어렵기 때문입니다.
	 * - dryRun이 true면 파일을 건드리지 않고 "고칠 수 있는지"만 답합니다. 사람에게 승인을 받기 전에 미리 확인할 때 씁니다.
	 * - edits가 비어 있으면 아무것도 하지 않고 성공으로 답합니다(목록을 forEach로 돌 때 고칠 것이 없는 항목이 섞여 있어도 됩니다).
	 * - 줄바꿈 방식(CRLF/LF)과 들여쓰기·공백의 차이는 맞춰 주고, 파일의 글자셋은 그대로 지킵니다(replaceInFile과 같습니다).
	 * - 덧붙이는 내용이 줄바꿈으로 시작하지 않으면 앞에 줄바꿈을 하나 넣습니다.
	 * </pre>
	 */
	@ReplaySafe(write = { "filePath" })
	@Tool(description = "절대경로 filePath 파일의 여러 곳을 한 번에 고친다. edits의 항목마다 before(파일에 정확히 한 번 나오는 글자)를 after로 바꾸고, append가 true인 항목은 after를 파일 끝에 덧붙인다. "
		+ "하나라도 맞지 않으면 아무것도 바꾸지 않고 '실패: ...'로 이유를 알려 준다. dryRun이 true면 파일을 바꾸지 않고 고칠 수 있는지만 확인한다.")
	public String editFileTexts(
			@ToolParam(description = "고칠 파일의 절대경로(파일명 포함)") String filePath,
			@ToolParam(required = false, description = "변경 목록. 항목마다 before(바꿀 대상. 파일에 있는 글자 그대로), after(바꾼 뒤의 글자), append(true면 before 없이 after를 파일 끝에 덧붙인다)") List<Map<String, Object>> edits,
			@ToolParam(required = false, description = "true면 파일을 바꾸지 않고 고칠 수 있는지만 확인한다") Boolean dryRun) {
		if (edits == null || edits.isEmpty()) {
			return "바꿀 것이 없습니다: " + filePath;
		}
		if (filePath == null || filePath.isBlank()) {
			return "실패: filePath가 비어 있습니다.";
		}
		File file = new File(filePath.trim());
		if (!file.isFile()) {
			return CANNOT_READ_MESSAGE + filePath;
		}
		synchronized (EDIT_LOCK) {
			try {
				byte[] bytes = Files.readAllBytes(file.toPath());
				Charset charset = charsetOf(bytes);
				String contents = new String(bytes, charset);
				boolean crlfFile = contents.contains("\r\n");
				String changed = contents;
				List<String> problems = new ArrayList<>();
				int looseCount = 0;
				for (int i = 0; i < edits.size(); i++) {
					Map<String, Object> edit = edits.get(i) == null ? Map.<String, Object>of() : edits.get(i);
					String after = toLineBreak(textOf(edit.get("after")), crlfFile);
					if (Boolean.TRUE.equals(edit.get("append"))) {
						changed = changed + (after.startsWith("\n") || after.startsWith("\r") ? after : (crlfFile ? "\r\n" : "\n") + after);
						continue;
					}
					String before = toLineBreak(textOf(edit.get("before")), crlfFile);
					if (before.isEmpty()) {
						problems.add((i + 1) + "번째 변경: before가 비어 있습니다(파일 끝에 덧붙이려면 append를 true로 적습니다).");
						continue;
					}
					int found = countOf(changed, before);
					if (found == 0) {
						// replaceInFile과 같습니다. 들여쓰기·공백만 다르면 공백을 빼고 견줘 한 곳만 맞을 때 그 자리를 바꿉니다.
						LooseMatch loose = looseMatch(changed, textOf(edit.get("before")), textOf(edit.get("after")));
						if (loose.count == 1) {
							changed = changed.substring(0, loose.start) + loose.replacement + changed.substring(loose.end);
							looseCount++;
							continue;
						}
						if (loose.count > 1) {
							problems.add((i + 1) + "번째 변경: 들여쓰기·공백을 빼고 견주면 before가 파일에 " + loose.count + "번 나옵니다. 앞뒤 줄을 더 포함해 한 곳만 가리키게 하세요.");
							continue;
						}
					}
					if (found != 1) {
						problems.add((i + 1) + "번째 변경: before가 파일에 " + found + "번 나옵니다(정확히 한 번이어야 합니다). "
							+ (found == 0 ? nearestText(changed, before) : "앞뒤 줄을 더 포함해 한 곳만 가리키게 하세요."));
						continue;
					}
					int at = changed.indexOf(before);
					changed = changed.substring(0, at) + after + changed.substring(at + before.length());
				}
				if (!problems.isEmpty()) {
					return "실패: 아무것도 바꾸지 않았습니다: " + this.toPath(file) + "\n" + String.join("\n", problems);
				}
				String looseNote = looseCount == 0 ? "" : " " + looseCount + "곳은 " + LOOSE_NOTICE;
				if (Boolean.TRUE.equals(dryRun)) {
					return "고칠 수 있습니다(" + edits.size() + "곳)" + (looseNote.isEmpty() ? "" : "." + looseNote) + ": " + this.toPath(file);
				}
				Files.write(file.toPath(), changed.getBytes(charset), StandardOpenOption.TRUNCATE_EXISTING);
				return "고쳤습니다(" + edits.size() + "곳)." + looseNote + " 파일은 전체 " + changed.length() + "자입니다: " + this.toPath(file);
			} catch (Exception e) {
				return "실패: 파일을 고치지 못했습니다(" + e.getClass().getSimpleName() + ": " + e.getMessage() + "): " + filePath;
			}
		}
	}

	/**
	 * <pre>
	 * 파일을 복사하면서 이름 바꿈 표대로 글자를 바꿉니다.
	 *
	 * 기존 기능을 본떠 새 파일을 만들 때, 달라지는 것의 대부분은 이름입니다(클래스, URL, 쿼리ID, 테이블).
	 * 그 치환을 모델에게 시키면 파일 전체를 다시 써야 하고 옛 이름을 한두 군데 남기기도 합니다. 정해진 치환은 코드가 합니다.
	 *
	 * - 긴 이름부터 맞춰 봅니다. "sampleBoard → faq"와 "/sample/board/sampleBoard.go → /sample/faq/faq.go"가 함께 있으면
	 *   긴 쪽이 먼저 들어맞아야 주소가 깨지지 않습니다.
	 * - 한 번 바꾼 자리는 다시 바꾸지 않습니다(앞에서부터 한 번만 훑습니다). "A → B", "B → C"가 함께 있어도 A가 C가 되지 않습니다.
	 * - 대상 파일이 이미 있으면 복사하지 않습니다. 덮어쓰면 기존 내용이 사라집니다.
	 * - 원본의 글자셋과 줄바꿈 방식은 그대로 갑니다.
	 * </pre>
	 */
	@ReplaySafe(read = { "sourcePath" }, write = { "targetPath" })
	@Tool(description = "절대경로 sourcePath 파일을 targetPath로 복사하면서 replacements의 이름 바꿈 표대로 글자를 바꾼다. 기존 파일을 본떠 새 파일을 만들 때 쓴다 - "
		+ "이름만 바뀌는 부분은 이 Tool이 하고, 빼거나 더할 부분만 그 뒤에 replaceInFile로 고친다. 긴 이름부터 맞추고 한 번 바꾼 자리는 다시 바꾸지 않는다. "
		+ "대소문자를 구분한다. targetPath에 파일이 이미 있으면 복사하지 않고 '실패: ...'로 답한다. 결과에 이름마다 몇 군데를 바꿨는지 알려 준다(0군데면 그 이름이 원본에 없었다는 뜻이다).")
	public String copyFileWithReplace(
			@ToolParam(description = "본뜰 원본 파일의 절대경로") String sourcePath,
			@ToolParam(description = "새로 만들 파일의 절대경로(파일명 포함)") String targetPath,
			@ToolParam(required = false, description = "이름 바꿈 표. 항목마다 from(원본에 있는 글자)과 to(바꿀 글자). 비우면 그대로 복사한다") List<Map<String, String>> replacements) {
		if (sourcePath == null || sourcePath.isBlank() || targetPath == null || targetPath.isBlank()) {
			return "실패: sourcePath와 targetPath를 모두 주어야 합니다.";
		}
		File source = new File(sourcePath.trim());
		File target = new File(targetPath.trim());
		if (!source.isFile()) {
			return CANNOT_READ_MESSAGE + sourcePath;
		}
		synchronized (EDIT_LOCK) {
			if (target.exists()) {
				return "실패: 대상 파일이 이미 있어서 복사하지 않았습니다(덮어쓰면 기존 내용이 사라집니다): " + this.toPath(target);
			}
			try {
				byte[] bytes = Files.readAllBytes(source.toPath());
				Charset charset = charsetOf(bytes);
				List<String[]> rules = toRules(replacements);
				int[] counts = new int[rules.size()];
				String changed = replaceOnePass(new String(bytes, charset), rules, counts);
				if (target.getParentFile() != null) {
					Files.createDirectories(target.getParentFile().toPath());
				}
				Files.write(target.toPath(), changed.getBytes(charset), StandardOpenOption.CREATE_NEW);

				StringBuilder result = new StringBuilder();
				result.append("복사했습니다. 파일은 전체 ").append(changed.length()).append("자입니다: ").append(this.toPath(target));
				for (int i = 0; i < rules.size(); i++) {
					result.append("\n- ").append(rules.get(i)[0]).append(" → ").append(rules.get(i)[1]).append(": ").append(counts[i]).append("군데");
				}
				return result.toString();
			} catch (Exception e) {
				return "실패: 파일을 복사하지 못했습니다(" + e.getClass().getSimpleName() + ": " + e.getMessage() + "): " + targetPath;
			}
		}
	}

	/** editFileLines의 action 값입니다. */
	private static final String ACTION_DELETE = "delete";
	private static final String ACTION_REPLACE = "replace";
	private static final String ACTION_INSERT_AFTER = "insertAfter";

	/**
	 * <pre>
	 * 파일을 줄 번호로 고칩니다. 여러 곳을 한 번에 받아서, 모두 맞을 때만 한꺼번에 적용합니다.
	 *
	 * 왜 줄 번호인가:
	 * replaceInFile은 지울 글자를 모델이 한 글자도 틀리지 않고 옮겨 적어야 합니다. 메서드 하나를 지우려면 그 메서드 전체가
	 * 모델의 출력이 되고, 들여쓰기 하나만 달라도 실패합니다. 줄 번호는 "40번째 줄부터 75번째 줄"이면 끝입니다.
	 * 그래서 모델이 Tool을 여러 번 부르며 고쳐 나갈 필요가 없고, 답 한 번(변경 목록)으로 끝낼 수 있습니다.
	 *
	 * 규칙:
	 * - 줄 번호는 모두 "고치기 전의 파일" 기준입니다(readFileLines가 보여 준 번호). 앞의 변경 때문에 번호가 밀리는 것은 여기서 계산합니다.
	 * - action은 delete(startLine~endLine 줄을 지움), replace(그 줄들을 newText로 바꿈), insertAfter(startLine 줄 뒤에 newText를 넣음. 0이면 맨 앞)입니다.
	 * - startText / endText를 주면 그 줄의 내용(앞뒤 공백 제외)과 같은지 확인합니다. 모델이 번호를 한 줄 밀려 읽는 실수를 여기서 잡습니다.
	 *   구간의 첫 줄이나 끝 줄이 빈 줄이면 그 안쪽의 글자가 있는 첫 줄 / 끝 줄과 견줘도 됩니다.
	 * - 하나라도 틀리면(번호가 범위 밖, 구간이 겹침, 확인 글자가 다름) 아무것도 바꾸지 않고 "실패: ..."로 이유를 모두 알려 줍니다.
	 *   절반만 적용된 파일은 그 뒤의 줄 번호가 모두 어긋나서 다시 고칠 수도 없기 때문입니다.
	 * - 파일의 글자셋과 줄바꿈 방식은 그대로 지킵니다.
	 * - 고친 뒤에 괄호의 짝이 고치기 전과 달라졌으면 답 끝에 "주의: ..."를 붙입니다(bracketNotice). 고친 것은 되돌리지 않습니다.
	 * </pre>
	 */
	@ReplaySafe(write = { "filePath" })
	@Tool(description = "절대경로 filePath 파일을 줄 번호로 고친다. 여러 곳을 edits에 한 번에 담는다. 줄 번호는 모두 고치기 전의 파일 기준이다(readFileLines가 보여 준 번호. 앞의 변경으로 밀리는 것은 계산하지 않는다). "
		+ "action이 delete면 startLine~endLine 줄을 지우고, replace면 그 줄들을 newText로 바꾸고, insertAfter면 startLine 줄 뒤에 newText를 넣는다(0이면 맨 앞). "
		+ "startText와 endText에 그 줄의 내용을 적으면 번호가 맞는지 확인해 준다. 하나라도 틀리면 아무것도 바꾸지 않고 '실패: ...'로 이유를 알려 준다. "
		+ "고친 뒤에 괄호의 짝이 고치기 전과 달라졌으면 결과 끝에 '주의: ...'를 붙인다.")
	public String editFileLines(
			@ToolParam(description = "고칠 파일의 절대경로(파일명 포함)") String filePath,
			@ToolParam(description = "변경 목록. 항목마다 action(delete/replace/insertAfter), startLine, endLine(insertAfter에는 필요 없음), newText(delete에는 필요 없음), "
				+ "startText(startLine 줄의 내용, 확인용), endText(endLine 줄의 내용, 확인용)") List<Map<String, Object>> edits) {
		if (filePath == null || filePath.isBlank()) {
			return "실패: filePath가 비어 있습니다.";
		}
		if (edits == null || edits.isEmpty()) {
			return "실패: edits가 비어 있어서 바꿀 것이 없습니다.";
		}
		File file = new File(filePath.trim());
		if (!file.isFile()) {
			return CANNOT_READ_MESSAGE + filePath;
		}
		synchronized (EDIT_LOCK) {
			try {
				byte[] bytes = Files.readAllBytes(file.toPath());
				Charset charset = charsetOf(bytes);
				String contents = new String(bytes, charset);
				List<String> problems = new ArrayList<String>();
				String changed = applyLineEdits(contents, edits, problems);
				if (!problems.isEmpty()) {
					StringBuilder message = new StringBuilder("실패: 변경 목록에 맞지 않는 항목이 있어서 아무것도 바꾸지 않았습니다: " + this.toPath(file));
					for (String problem : problems) {
						message.append("\n- ").append(problem);
					}
					return message.toString();
				}
				Files.write(file.toPath(), changed.getBytes(charset), StandardOpenOption.TRUNCATE_EXISTING);
				return "고쳤습니다(" + edits.size() + "곳). 파일은 " + lineCountOf(contents) + "줄에서 " + lineCountOf(changed) + "줄이 됐습니다: " + this.toPath(file)
					+ bracketNotice(contents, changed);
			} catch (Exception e) {
				return "실패: 파일을 고치지 못했습니다(" + e.getClass().getSimpleName() + ": " + e.getMessage() + "): " + filePath;
			}
		}
	}

	/**
	 * <pre>
	 * 줄 번호 변경 목록을 contents에 적용한 결과를 돌려줍니다. 맞지 않는 항목이 있으면 problems에 이유를 담고 contents를 그대로 돌려줍니다.
	 *
	 * 줄 번호가 밀리지 않게 하는 방법: 줄마다 "지울지", "이 줄 자리에 대신 넣을 글", "이 줄 뒤에 넣을 글"을 먼저 표시해 두고,
	 * 마지막에 첫 줄부터 한 번 훑으면서 새 내용을 만듭니다. 그래서 어떤 순서로 적혀 있어도 결과가 같습니다.
	 * </pre>
	 */
	static String applyLineEdits(String contents, List<Map<String, Object>> edits, List<String> problems) {
		boolean crlf = contents.contains("\r\n");
		String lineBreak = crlf ? "\r\n" : "\n";
		String[] lines = contents.split("\r?\n", -1);
		int totalLines = lines.length;
		// 파일이 줄바꿈으로 끝나면 마지막에 빈 조각이 하나 생깁니다. 그것은 줄로 세지 않습니다(readFileLines와 같은 방식).
		boolean endsWithLineBreak = totalLines > 0 && lines[totalLines - 1].isEmpty();
		if (endsWithLineBreak) {
			totalLines--;
		}

		boolean[] removed = new boolean[totalLines + 1];
		String[] replacedBy = new String[totalLines + 1];
		// insertedAfter[0]은 맨 앞에 넣을 글입니다.
		StringBuilder[] insertedAfter = new StringBuilder[totalLines + 1];

		for (int i = 0; i < edits.size(); i++) {
			Map<String, Object> edit = edits.get(i);
			String label = "edits[" + i + "]";
			if (edit == null) {
				problems.add(label + ": 내용이 비어 있습니다.");
				continue;
			}
			String action = textOf(edit.get("action"));
			Integer start = lineNumberOf(edit.get("startLine"));
			Integer end = lineNumberOf(edit.get("endLine"));
			String newText = edit.get("newText") == null ? "" : String.valueOf(edit.get("newText"));
			if (start == null) {
				problems.add(label + ": startLine이 숫자가 아닙니다.");
				continue;
			}

			if (ACTION_INSERT_AFTER.equals(action)) {
				if (start.intValue() < 0 || start.intValue() > totalLines) {
					problems.add(label + ": startLine " + start + "이 파일의 줄 범위(0~" + totalLines + ")를 벗어났습니다.");
					continue;
				}
				if (newText.isEmpty()) {
					problems.add(label + ": insertAfter인데 newText가 비어 있습니다.");
					continue;
				}
				if (start.intValue() > 0 && !sameLine(lines[start.intValue() - 1], textOf(edit.get("startText")))) {
					problems.add(label + ": " + start + "번째 줄은 startText와 다릅니다. 파일의 그 줄: " + lines[start.intValue() - 1].trim());
					continue;
				}
				if (insertedAfter[start.intValue()] == null) {
					insertedAfter[start.intValue()] = new StringBuilder();
				}
				insertedAfter[start.intValue()].append(wholeLines(newText, lineBreak));
				continue;
			}

			if (!ACTION_DELETE.equals(action) && !ACTION_REPLACE.equals(action)) {
				problems.add(label + ": action은 delete, replace, insertAfter 가운데 하나여야 합니다(받은 값: " + action + ").");
				continue;
			}
			if (end == null) {
				end = start;
			}
			if (start.intValue() < 1 || end.intValue() > totalLines || start.intValue() > end.intValue()) {
				problems.add(label + ": " + start + "~" + end + "줄이 파일의 줄 범위(1~" + totalLines + ")를 벗어났습니다.");
				continue;
			}
			// 구간의 가장자리에 있는 빈 줄은 건너뛰고 확인합니다. "뒤따르는 빈 줄까지 지운다"고 구간을 잡은 모델이
			// 확인 글자에는 빈 줄이 아니라 그 안쪽의 글자가 있는 줄(닫는 중괄호 등)을 적기 때문입니다.
			int firstText = start.intValue();
			while (firstText < end.intValue() && lines[firstText - 1].trim().isEmpty()) {
				firstText++;
			}
			int lastText = end.intValue();
			while (lastText > start.intValue() && lines[lastText - 1].trim().isEmpty()) {
				lastText--;
			}
			if (!sameLine(lines[start.intValue() - 1], textOf(edit.get("startText"))) && !sameLine(lines[firstText - 1], textOf(edit.get("startText")))) {
				problems.add(label + ": " + start + "번째 줄은 startText와 다릅니다. 파일의 그 줄: " + lines[firstText - 1].trim());
				continue;
			}
			if (!sameLine(lines[end.intValue() - 1], textOf(edit.get("endText"))) && !sameLine(lines[lastText - 1], textOf(edit.get("endText")))) {
				problems.add(label + ": " + end + "번째 줄은 endText와 다릅니다. 파일의 그 줄: " + lines[lastText - 1].trim());
				continue;
			}
			boolean overlapped = false;
			for (int lineNo = start.intValue(); lineNo <= end.intValue(); lineNo++) {
				if (removed[lineNo]) {
					overlapped = true;
					break;
				}
			}
			if (overlapped) {
				problems.add(label + ": " + start + "~" + end + "줄이 다른 항목의 구간과 겹칩니다.");
				continue;
			}
			for (int lineNo = start.intValue(); lineNo <= end.intValue(); lineNo++) {
				removed[lineNo] = true;
			}
			if (ACTION_REPLACE.equals(action) && !newText.isEmpty()) {
				replacedBy[start.intValue()] = wholeLines(newText, lineBreak);
			}
		}

		// 지우는 구간의 한가운데 뒤에 넣으라는 것은 어디에 넣으라는 뜻인지 알 수 없습니다(구간의 마지막 줄 뒤는 괜찮습니다).
		for (int lineNo = 1; lineNo < totalLines; lineNo++) {
			if (insertedAfter[lineNo] != null && removed[lineNo] && removed[lineNo + 1] && replacedBy[lineNo + 1] == null) {
				problems.add("insertAfter의 startLine " + lineNo + "이 지우거나 바꾸는 구간의 한가운데입니다.");
			}
		}
		if (!problems.isEmpty()) {
			return contents;
		}

		StringBuilder result = new StringBuilder(contents.length() + 256);
		if (insertedAfter[0] != null) {
			result.append(insertedAfter[0]);
		}
		for (int lineNo = 1; lineNo <= totalLines; lineNo++) {
			if (replacedBy[lineNo] != null) {
				result.append(replacedBy[lineNo]);
			}
			if (!removed[lineNo]) {
				result.append(lines[lineNo - 1]);
				// 마지막 줄이 줄바꿈 없이 끝나는 파일이면 그 모습을 지킵니다. 다만 그 뒤에 넣을 글이 있으면 줄바꿈을 넣어야 줄이 붙지 않습니다.
				if (lineNo < totalLines || endsWithLineBreak || insertedAfter[lineNo] != null) {
					result.append(lineBreak);
				}
			}
			if (insertedAfter[lineNo] != null) {
				result.append(insertedAfter[lineNo]);
			}
		}
		return result.toString();
	}

	/**
	 * <pre>
	 * 고친 뒤에 괄호의 짝이 고치기 전과 달라졌으면 그 사실을 알리는 안내를 만듭니다. 달라지지 않았으면 빈 글자입니다.
	 *
	 * 줄 단위로 지우다 보면 지운 줄에 닫는 괄호가 함께 들어 있는 일이 있습니다. 예를 들어 SQL의
	 *   AND (   title LIKE ...
	 *        OR writer_nm LIKE ...)     ← 이 줄을 지우면 닫는 괄호도 사라집니다
	 * 같은 경우입니다. XML로는 멀쩡하고 컴파일도 하지 않으니 사람이 눈으로 보기 전에는 드러나지 않습니다.
	 *
	 * 세는 방법은 단순합니다. 괄호 종류마다 "여는 것 - 닫는 것"을 고치기 전과 뒤에 세어 견줍니다.
	 * 글자열이나 주석 안의 괄호도 함께 세지만, 전과 후의 차이만 보므로 원래 있던 것은 영향을 주지 않습니다.
	 * 틀릴 수 있는 어림이라 고친 것을 되돌리지는 않고 알리기만 합니다.
	 * </pre>
	 */
	static String bracketNotice(String before, String after) {
		String[][] pairs = { { "(", ")" }, { "{", "}" }, { "[", "]" } };
		StringBuilder changedPairs = new StringBuilder();
		for (String[] pair : pairs) {
			int beforeGap = countOf(before, pair[0]) - countOf(before, pair[1]);
			int afterGap = countOf(after, pair[0]) - countOf(after, pair[1]);
			if (beforeGap == afterGap) {
				continue;
			}
			if (changedPairs.length() > 0) {
				changedPairs.append(", ");
			}
			int diff = afterGap - beforeGap;
			changedPairs.append(diff > 0 ? pair[1] : pair[0]).append(" 가 ").append(Math.abs(diff)).append("개 모자랍니다");
		}
		if (changedPairs.length() == 0) {
			return "";
		}
		return "\n주의: 괄호의 짝이 고치기 전과 달라졌습니다(" + changedPairs + "). 지운 줄에 괄호가 함께 들어 있었는지 사람이 확인해야 합니다.";
	}

	/** newText를 "온전한 줄들"로 만듭니다. 줄바꿈을 파일의 방식으로 맞추고, 끝에 줄바꿈이 없으면 붙입니다(다음 줄과 붙지 않게). */
	static String wholeLines(String newText, String lineBreak) {
		String text = toLineBreak(newText, "\r\n".equals(lineBreak));
		return text.endsWith(lineBreak) ? text : text + lineBreak;
	}

	/**
	 * <pre>
	 * 파일의 한 줄이 모델이 적어 준 확인 글자와 같은지 봅니다. 앞뒤 공백은 보지 않습니다.
	 * 확인 글자가 비어 있으면 확인하지 않습니다. 모델이 "12: 내용"처럼 줄 번호까지 옮겨 적은 것도 같은 것으로 봅니다.
	 * </pre>
	 */
	static boolean sameLine(String fileLine, String expected) {
		if (expected == null || expected.trim().isEmpty()) {
			return true;
		}
		String line = fileLine.trim();
		String text = expected.trim();
		if (line.equals(text)) {
			return true;
		}
		int colon = text.indexOf(':');
		if (colon > 0 && colon <= 6) {
			boolean numberOnly = true;
			for (int i = 0; i < colon; i++) {
				if (!Character.isDigit(text.charAt(i))) {
					numberOnly = false;
					break;
				}
			}
			return numberOnly && line.equals(text.substring(colon + 1).trim());
		}
		return false;
	}

	/** 줄 번호로 온 값을 숫자로 바꿉니다. JSON에서 온 값이라 숫자일 수도, 글자("12")일 수도 있습니다. 숫자가 아니면 null입니다. */
	public static Integer lineNumberOf(Object value) {
		if (value == null) {
			return null;
		}
		if (value instanceof Number) {
			return Integer.valueOf(((Number) value).intValue());
		}
		try {
			return Integer.valueOf(String.valueOf(value).trim());
		} catch (NumberFormatException e) {
			return null;
		}
	}

	/** null이면 빈 글자로 바꿉니다. */
	private static String textOf(Object value) {
		return value == null ? "" : String.valueOf(value);
	}

	/** 줄 수를 셉니다(readFileLines와 같은 방식. 끝의 줄바꿈 뒤는 줄로 세지 않습니다). */
	static int lineCountOf(String contents) {
		if (contents.isEmpty()) {
			return 0;
		}
		String[] lines = contents.split("\r?\n", -1);
		return lines[lines.length - 1].isEmpty() ? lines.length - 1 : lines.length;
	}

	/** 못 찾았을 때 답에 붙여 주는 "파일의 그 자리" 글자의 최대 줄 수와 최대 글자 수입니다. 길면 대화에 쌓여서 다음 호출마다 다시 보내집니다. */
	private static final int NEAREST_MAX_LINES = 20;
	private static final int NEAREST_MAX_CHARS = 1500;

	/**
	 * <pre>
	 * oldText를 못 찾았을 때, 파일에서 그 자리로 보이는 곳의 글자를 그대로 보여 주는 안내를 만듭니다.
	 *
	 * 못 찾는 까닭은 대개 둘 중 하나입니다.
	 *   1) 들여쓰기나 공백이 파일과 조금 다르다  → 파일의 실제 글자를 보여 주면 모델이 그대로 옮겨 다시 부릅니다.
	 *   2) 앞의 호출이 그 부분을 이미 바꿨다     → "첫 줄이 파일에 없다"고 알려 주면 같은 호출을 멈춥니다.
	 *
	 * 찾는 방법: oldText에서 글자가 있는 첫 줄을 골라, 앞뒤 공백을 뗀 모습이 같은 줄을 파일에서 찾습니다.
	 * 그런 줄이 한 곳이면 거기서부터 oldText의 줄 수만큼 보여 줍니다. 여러 곳이면 줄 번호만 알려 줍니다(어느 곳인지 알 수 없습니다).
	 * </pre>
	 */
	static String nearestText(String contents, String oldText) {
		String firstLine = "";
		String[] oldLines = toLineBreak(oldText, false).split("\n", -1);
		for (String oldLine : oldLines) {
			if (!oldLine.trim().isEmpty()) {
				firstLine = oldLine.trim();
				break;
			}
		}
		if (firstLine.isEmpty()) {
			return "oldText에 글자가 있는 줄이 없습니다. 바꿀 줄의 글자를 포함해 적으세요.";
		}
		String[] fileLines = toLineBreak(contents, false).split("\n", -1);
		List<Integer> found = new ArrayList<Integer>();
		for (int i = 0; i < fileLines.length; i++) {
			if (fileLines[i].trim().equals(firstLine)) {
				found.add(Integer.valueOf(i));
			}
		}
		if (found.isEmpty()) {
			return "oldText의 첫 줄(" + firstLine + ")부터 파일에 없습니다. 앞에서 이미 바꿨거나 지운 부분일 수 있습니다. "
				+ "이미 끝난 변경이면 다음 일로 넘어가고, 아니면 파일에 지금 있는 글자로 oldText를 다시 적으세요.";
		}
		if (found.size() > 1) {
			StringBuilder lineNumbers = new StringBuilder();
			for (Integer index : found) {
				if (lineNumbers.length() > 0) {
					lineNumbers.append(", ");
				}
				lineNumbers.append(index.intValue() + 1);
			}
			return "oldText의 첫 줄(" + firstLine + ")은 파일의 " + lineNumbers + "번째 줄에 있지만 그 뒤가 파일과 다릅니다. 들여쓰기와 공백까지 파일과 같아야 합니다.";
		}
		int start = found.get(0).intValue();
		int count = Math.min(oldLines.length, NEAREST_MAX_LINES);
		StringBuilder actual = new StringBuilder();
		for (int i = start; i < start + count && i < fileLines.length; i++) {
			if (actual.length() + fileLines[i].length() > NEAREST_MAX_CHARS) {
				break;
			}
			actual.append(fileLines[i]).append("\n");
		}
		return "oldText의 첫 줄은 파일의 " + (start + 1) + "번째 줄에 있지만 그 뒤가 파일과 다릅니다. 파일에는 그 줄부터 아래처럼 적혀 있습니다(이 글자를 그대로 써서 oldText를 다시 적으세요).\n"
			+ "-----\n" + actual + "-----";
	}

	/** 공백을 빼고 견줘서 바꿨을 때 모델에게 알려 주는 말입니다. */
	static final String LOOSE_NOTICE = "oldText의 들여쓰기·공백이 파일과 달라서, 공백을 빼고 견줘 찾은 한 곳을 파일의 들여쓰기에 맞춰 바꿨습니다.";

	/** 공백 묶음을 찾는 식입니다. */
	private static final Pattern SPACES = Pattern.compile("\\s+");

	/**
	 * <pre>
	 * looseMatch()의 결과입니다.
	 * count가 1일 때만 나머지 값이 쓸모 있습니다: contents의 [start, end)를 replacement로 바꾸면 됩니다.
	 * </pre>
	 */
	static final class LooseMatch {
		/** 공백을 빼고 견줬을 때 맞는 곳의 수입니다. */
		int count;
		/** 바꿀 범위의 시작 위치입니다. */
		int start;
		/** 바꿀 범위의 끝 위치입니다(이 위치는 포함하지 않습니다). */
		int end;
		/** 그 범위에 넣을 글자입니다. 들여쓰기와 줄바꿈은 파일에 맞춰 두었습니다. */
		String replacement;
		/** 바꾼 곳의 첫 줄 번호입니다(1부터). */
		int line;
	}

	/**
	 * <pre>
	 * 들여쓰기와 공백만 다른 oldText를 파일에서 찾습니다. oldText를 글자 그대로 못 찾았을 때만 씁니다.
	 *
	 * 왜 필요한가:
	 * 모델은 탭 3개와 4개, 공백 9칸과 10칸을 잘 구별하지 못합니다. 파일의 실제 글자를 보여 줘도
	 * 같은 틀린 들여쓰기로 다시 보내다가 Tool 한도를 다 쓴 일이 있습니다(sm-workflow step13, replaceInFile 87번).
	 * 그래서 들여쓰기는 Tool이 맞춥니다.
	 *
	 * 찾는 법:
	 *   줄 단위로 견줍니다. 각 줄의 앞뒤 공백을 떼고, 줄 안의 공백 묶음은 한 칸으로 줄여서 같으면 같은 줄로 봅니다.
	 *   oldText의 모든 줄이 파일의 이어진 줄들과 같아야 하고, 그런 곳이 딱 한 곳일 때만 바꿉니다.
	 *   글자가 하나라도 다르면 맞지 않는 것으로 봅니다(공백만 너그럽게 봅니다).
	 *
	 * 바꿀 글자(newText)를 만드는 법:
	 *   - newText의 줄이 oldText의 어떤 줄과 공백 말고 같으면, 그 줄은 파일의 원래 줄을 그대로 씁니다.
	 *   - 새로 들어온 줄은 들여쓰기만 바꿉니다. oldText에서 "모델이 쓴 들여쓰기 → 파일의 실제 들여쓰기" 짝을 모아 두고,
	 *     같은 들여쓰기를 쓴 줄이면 파일 쪽 들여쓰기로 바꿉니다. 짝이 없거나 한 들여쓰기가 두 가지로 갈리면 모델이 쓴 대로 둡니다.
	 *   - 줄바꿈은 파일의 방식(CRLF/LF)을 따릅니다.
	 * </pre>
	 *
	 * @param contents 파일 내용
	 * @param oldText  모델이 보낸 바꿀 대상
	 * @param newText  모델이 보낸 바꾼 뒤의 글자(빈 글자면 지우기)
	 */
	static LooseMatch looseMatch(String contents, String oldText, String newText) {
		LooseMatch result = new LooseMatch();
		String old = toLineBreak(oldText == null ? "" : oldText, false);
		String neu = toLineBreak(newText == null ? "" : newText, false);
		// 끝의 줄바꿈 하나는 "그 줄까지"라는 뜻이라 견줄 때 빼고, newText에서도 같이 뺍니다.
		if (old.endsWith("\n")) {
			old = old.substring(0, old.length() - 1);
			if (neu.endsWith("\n")) {
				neu = neu.substring(0, neu.length() - 1);
			}
		}
		String[] oldLines = old.split("\n", -1);
		boolean hasText = false;
		for (String oldLine : oldLines) {
			if (!oldLine.trim().isEmpty()) {
				hasText = true;
				break;
			}
		}
		if (!hasText) {
			return result;
		}

		// 파일을 줄로 나누고, 줄마다 시작 위치와 내용 끝 위치(줄바꿈 앞)를 기억합니다.
		List<int[]> fileLines = new ArrayList<int[]>();
		int from = 0;
		while (true) {
			int nl = contents.indexOf('\n', from);
			if (nl < 0) {
				fileLines.add(new int[] { from, contents.length() });
				break;
			}
			int contentEnd = nl > from && contents.charAt(nl - 1) == '\r' ? nl - 1 : nl;
			fileLines.add(new int[] { from, contentEnd });
			from = nl + 1;
		}
		String[] fileNorm = new String[fileLines.size()];
		for (int i = 0; i < fileNorm.length; i++) {
			fileNorm[i] = normalize(contents.substring(fileLines.get(i)[0], fileLines.get(i)[1]));
		}
		String[] oldNorm = new String[oldLines.length];
		for (int j = 0; j < oldLines.length; j++) {
			oldNorm[j] = normalize(oldLines[j]);
		}

		int at = -1;
		for (int i = 0; i + oldLines.length <= fileNorm.length; i++) {
			boolean same = true;
			for (int j = 0; j < oldLines.length; j++) {
				if (!fileNorm[i + j].equals(oldNorm[j])) {
					same = false;
					break;
				}
			}
			if (same) {
				result.count++;
				if (at < 0) {
					at = i;
				}
			}
		}
		if (result.count != 1) {
			return result;
		}

		// 모델이 쓴 들여쓰기 → 파일의 들여쓰기 짝을 모읍니다. 한 들여쓰기가 두 가지로 갈리면 쓰지 않습니다.
		String[] fileText = new String[oldLines.length];
		Map<String, String> indents = new LinkedHashMap<String, String>();
		List<String> conflicts = new ArrayList<String>();
		for (int j = 0; j < oldLines.length; j++) {
			int[] range = fileLines.get(at + j);
			fileText[j] = contents.substring(range[0], range[1]);
			if (oldLines[j].trim().isEmpty()) {
				continue;
			}
			String modelIndent = indentOf(oldLines[j]);
			String fileIndent = indentOf(fileText[j]);
			String known = indents.get(modelIndent);
			if (known == null) {
				indents.put(modelIndent, fileIndent);
			} else if (!known.equals(fileIndent) && !conflicts.contains(modelIndent)) {
				conflicts.add(modelIndent);
			}
		}

		String lineBreak = contents.contains("\r\n") ? "\r\n" : "\n";
		StringBuilder replacement = new StringBuilder();
		if (!neu.isEmpty()) {
			String[] newLines = neu.split("\n", -1);
			for (int k = 0; k < newLines.length; k++) {
				if (k > 0) {
					replacement.append(lineBreak);
				}
				replacement.append(reindent(newLines[k], oldNorm, fileText, indents, conflicts));
			}
		}

		result.start = fileLines.get(at)[0];
		result.end = fileLines.get(at + oldLines.length - 1)[1];
		// 지우기면 남는 빈 줄이 없게 그 줄의 줄바꿈까지 지웁니다.
		if (neu.isEmpty() && result.end < contents.length()) {
			result.end = contents.startsWith("\r\n", result.end) ? result.end + 2 : result.end + 1;
		}
		result.replacement = replacement.toString();
		result.line = at + 1;
		return result;
	}

	/** newText의 한 줄을 파일에 맞춥니다. looseMatch()의 설명을 보세요. */
	private static String reindent(String newLine, String[] oldNorm, String[] fileText, Map<String, String> indents, List<String> conflicts) {
		if (newLine.trim().isEmpty()) {
			return newLine;
		}
		String norm = normalize(newLine);
		for (int j = 0; j < oldNorm.length; j++) {
			if (oldNorm[j].equals(norm)) {
				return fileText[j];
			}
		}
		String modelIndent = indentOf(newLine);
		String fileIndent = indents.get(modelIndent);
		if (fileIndent == null || conflicts.contains(modelIndent)) {
			return newLine;
		}
		return fileIndent + newLine.substring(modelIndent.length());
	}

	/** 줄의 앞뒤 공백을 떼고, 줄 안의 공백 묶음을 한 칸으로 줄입니다. */
	private static String normalize(String line) {
		return SPACES.matcher(line.trim()).replaceAll(" ");
	}

	/** 줄 앞의 들여쓰기(공백과 탭)를 돌려줍니다. */
	private static String indentOf(String line) {
		int i = 0;
		while (i < line.length() && (line.charAt(i) == ' ' || line.charAt(i) == '\t')) {
			i++;
		}
		return line.substring(0, i);
	}

	/** 글자가 text 안에 겹치지 않게 몇 번 나오는지 셉니다. */
	static int countOf(String text, String part) {
		int count = 0;
		int from = 0;
		while (true) {
			int at = text.indexOf(part, from);
			if (at < 0) {
				return count;
			}
			count++;
			from = at + part.length();
		}
	}

	/** 줄바꿈을 한 가지 방식으로 맞춥니다. crlf가 true면 모두 CRLF로, 아니면 모두 LF로 바꿉니다. */
	public static String toLineBreak(String text, boolean crlf) {
		String lf = text.replace("\r\n", "\n");
		return crlf ? lf.replace("\n", "\r\n") : lf;
	}

	/** text의 index 자리가 몇 번째 줄인지 셉니다(1부터). */
	static int lineOf(String text, int index) {
		int line = 1;
		for (int i = 0; i < index && i < text.length(); i++) {
			if (text.charAt(i) == '\n') {
				line++;
			}
		}
		return line;
	}

	/**
	 * <pre>
	 * 이름 바꿈 표를 [from, to] 목록으로 바꿉니다. 긴 from이 앞에 오게 줄을 세웁니다(길이가 같으면 받은 순서대로).
	 * from이 비었거나, from과 to가 같거나, 앞에 이미 나온 from은 뺍니다.
	 * </pre>
	 */
	static List<String[]> toRules(List<Map<String, String>> replacements) {
		List<String[]> rules = new ArrayList<String[]>();
		if (replacements == null) {
			return rules;
		}
		for (Map<String, String> replacement : replacements) {
			if (replacement == null) {
				continue;
			}
			String from = replacement.get("from");
			String to = replacement.get("to");
			if (from == null || from.isEmpty() || from.equals(to)) {
				continue;
			}
			boolean duplicated = false;
			for (String[] rule : rules) {
				if (rule[0].equals(from)) {
					duplicated = true;
					break;
				}
			}
			if (duplicated) {
				continue;
			}
			// 자기보다 짧은 첫 규칙의 앞에 끼워 넣습니다. 그러면 긴 것이 앞에 오고, 길이가 같은 것은 받은 순서가 지켜집니다.
			int position = rules.size();
			for (int i = 0; i < rules.size(); i++) {
				if (rules.get(i)[0].length() < from.length()) {
					position = i;
					break;
				}
			}
			rules.add(position, new String[] { from, to == null ? "" : to });
		}
		return rules;
	}

	/**
	 * <pre>
	 * text를 앞에서부터 한 번만 훑으면서 규칙을 적용합니다. 자리마다 규칙을 순서대로(긴 것부터) 맞춰 보고,
	 * 맞으면 바꾼 뒤 그 뒤로 건너뜁니다. 그래서 바꾼 결과가 다른 규칙에 다시 걸리지 않습니다.
	 * counts[i]에는 i번째 규칙으로 바꾼 횟수가 담깁니다.
	 * </pre>
	 */
	static String replaceOnePass(String text, List<String[]> rules, int[] counts) {
		if (rules.isEmpty()) {
			return text;
		}
		StringBuilder result = new StringBuilder(text.length() + 64);
		int i = 0;
		while (i < text.length()) {
			boolean replaced = false;
			for (int r = 0; r < rules.size(); r++) {
				String from = rules.get(r)[0];
				if (text.startsWith(from, i)) {
					result.append(rules.get(r)[1]);
					counts[r]++;
					i += from.length();
					replaced = true;
					break;
				}
			}
			if (!replaced) {
				result.append(text.charAt(i));
				i++;
			}
		}
		return result.toString();
	}

	/** 파일의 글자셋을 고릅니다. UTF-8로 깨지지 않고 읽히면 UTF-8, 아니면 MS949(오래된 국내 프로젝트의 EUC-KR 소스)입니다. */
	public static Charset charsetOf(byte[] bytes) {
		try {
			StandardCharsets.UTF_8.newDecoder()
				.onMalformedInput(CodingErrorAction.REPORT)
				.onUnmappableCharacter(CodingErrorAction.REPORT)
				.decode(ByteBuffer.wrap(bytes));
			return StandardCharsets.UTF_8;
		} catch (CharacterCodingException e) {
			try {
				return Charset.forName("MS949");
			} catch (Exception unsupported) {
				return StandardCharsets.UTF_8;
			}
		}
	}

	/**
	 * <pre>
	 * 파일(또는 폴더)이 있으면 true, 없으면 false를 돌려줍니다. 내용은 읽지 않습니다.
	 *
	 * 없는 것도 정상 결과라서 실패로 돌려주지 않습니다. TOOL step은 이 값을 routes로 받아 갈 곳을 나눕니다.
	 *   tool: isFileExist
	 *   with: { filePath: "${input}/a.md" }
	 *   routes: { "true": 고치는step, "false": 새로쓰는step }
	 * 예전 sm-workflow는 readFileLines로 첫 줄을 읽어 보고 실패하면 onFailure로 나눴습니다. 그러면 처음 실행할 때마다
	 * 실행 이력에 실패가 남아 진짜 실패와 섞였습니다(2026-11-23).
	 * </pre>
	 *
	 * @param filePath 확인할 파일의 절대경로
	 */
	@ReplaySafe(read = { "filePath" })
	@Tool(description = "절대경로 filePath(폴더+파일명)의 파일이 있으면 true, 없으면 false를 반환한다. 파일 내용은 읽지 않는다. 파일이 있는지만 알면 될 때 사용한다.")
	public boolean isFileExist(@ToolParam(description = "확인할 파일의 절대경로(파일명 포함)") String filePath) {
		return net.dstone.common.utils.FileUtil.isFileExist(filePath);
	}


	/**
	 * <pre>
	 * 파일 내용을 읽습니다. 파일이 없으면 읽으려 하지 않고 바로 null을 돌려줍니다.
	 *
	 * 모델은 경로를 짐작해서 열어 보는 일이 잦습니다. 공통 FileUtil은 없는 파일을 열면 오류 내용을 통째로 찍기 때문에,
	 * 그때마다 로그에 긴 오류가 남아 진짜 오류처럼 보입니다. 없는 파일은 오류가 아니라 "없다"는 답입니다.
	 * </pre>
	 */
	private String readOrNull(String fileFullPath) {
		if (fileFullPath == null || fileFullPath.isBlank() || !new File(fileFullPath.trim()).isFile()) {
			return null;
		}
		return net.dstone.common.utils.FileUtil.readFile(fileFullPath.trim());
	}

	/** 경로가 실제로 있는 디렉토리면 File로, 아니면 null로 돌려줍니다. */
	private File toDirectory(String basePath) {
		if (basePath == null || basePath.isBlank()) {
			return null;
		}
		File base = new File(basePath.trim());
		if (!base.isDirectory()) {
			return null;
		}
		return base;
	}

	/**
	 * dir 아래의 파일을 하위 폴더까지 따라 내려가며 모읍니다.
	 * 제외 폴더(.git 등)는 아예 들어가지 않고, 심볼릭 링크도 따라가지 않습니다(같은 곳을 맴도는 것을 막기 위해).
	 * 이름순으로 정렬해서 모으기 때문에, 상한에 걸려 앞부분만 줄 때도 매번 같은 결과가 나옵니다.
	 */
	private void collectFiles(File dir, List<String> excludeDirs, List<File> collected) {
		File[] children = dir.listFiles();
		// 권한이 없어 못 읽는 폴더는 그냥 지나갑니다.
		if (children == null) {
			return;
		}
		Arrays.sort(children);
		for (File child : children) {
			if (Files.isSymbolicLink(child.toPath())) {
				continue;
			}
			if (child.isDirectory()) {
				if (!excludeDirs.contains(child.getName())) {
					this.collectFiles(child, excludeDirs, collected);
				}
			} else if (child.isFile()) {
				collected.add(child);
			}
		}
	}

	/** 모델에게 보여줄 경로입니다. Windows에서도 '/'로 통일합니다(JSON에서 '\'가 이스케이프되어 길어지는 것을 피합니다). */
	private String toPath(File file) {
		return file.getAbsolutePath().replace('\\', '/');
	}

	/** "*.java,*.xml" 같은 파일명 패턴을 정규식 목록으로 바꿉니다. 비어 있으면 빈 목록(= 모든 파일)입니다. */
	private List<Pattern> toNamePatterns(String fileNamePattern) {
		List<Pattern> patterns = new ArrayList<>();
		if (fileNamePattern == null || fileNamePattern.isBlank()) {
			return patterns;
		}
		for (String part : fileNamePattern.split(",")) {
			String glob = part.trim();
			if (glob.isEmpty()) {
				continue;
			}
			// '*'와 '?'만 와일드카드로 보고, 나머지 글자는 글자 그대로 비교합니다.
			StringBuilder regex = new StringBuilder();
			for (int i = 0; i < glob.length(); i++) {
				char c = glob.charAt(i);
				if (c == '*') {
					regex.append(".*");
				} else if (c == '?') {
					regex.append('.');
				} else {
					regex.append(Pattern.quote(String.valueOf(c)));
				}
			}
			patterns.add(Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE));
		}
		return patterns;
	}

	/** 파일명이 패턴 중 하나에 맞는지 봅니다. 패턴이 없으면 모든 파일이 대상입니다. */
	private boolean matchesName(String fileName, List<Pattern> patterns) {
		if (patterns.isEmpty()) {
			return true;
		}
		for (Pattern pattern : patterns) {
			if (pattern.matcher(fileName).matches()) {
				return true;
			}
		}
		return false;
	}

	/**
	 * 검색용으로 파일을 글자로 읽습니다. 바이너리 파일(이미지, class, jar 등)이거나 읽지 못하면 null입니다.
	 * 먼저 UTF-8로 읽어 보고, 깨지면 MS949(오래된 국내 프로젝트의 EUC-KR 소스)로 다시 읽습니다.
	 * 원본 소스를 읽는 다른 Tool(tools.knowledge.KnowledgeFeatureTool)도 같은 방식으로 읽으려고 공개합니다.
	 */
	public static String readText(File file) {
		byte[] bytes;
		try {
			bytes = Files.readAllBytes(file.toPath());
		} catch (Exception e) {
			return null;
		}
		// 앞부분에 0 바이트가 있으면 글자 파일이 아닌 것으로 봅니다.
		int probe = Math.min(bytes.length, 4096);
		for (int i = 0; i < probe; i++) {
			if (bytes[i] == 0) {
				return null;
			}
		}
		try {
			return StandardCharsets.UTF_8.newDecoder()
				.onMalformedInput(CodingErrorAction.REPORT)
				.onUnmappableCharacter(CodingErrorAction.REPORT)
				.decode(ByteBuffer.wrap(bytes)).toString();
		} catch (CharacterCodingException e) {
			try {
				return new String(bytes, Charset.forName("MS949"));
			} catch (Exception unsupported) {
				return new String(bytes, StandardCharsets.UTF_8);
			}
		}
	}

	/**
	 * <pre>
	 * 찾은 줄에서 보여 줄 부분을 만듭니다. 짧은 줄은 그대로 주고, 긴 줄은 일치한 곳마다 그 주변을 잘라 줍니다.
	 * 앞부분만 자르면 압축된 파일처럼 한 줄이 아주 긴 경우에 정작 일치한 곳이 보이지 않습니다.
	 * 먼저 키워드마다 처음 나온 곳을 담고, 자리가 남으면 나머지를 앞에서부터 담습니다.
	 * </pre>
	 *
	 * @param line          찾은 줄
	 * @param lowerKeywords 소문자로 바꾼 키워드들
	 */
	private String matchedPart(String line, List<String> lowerKeywords) {
		if (line.length() <= MAX_MATCH_LINE_CHARS) {
			return line;
		}
		String lower = line.toLowerCase(Locale.ROOT);
		List<Integer> firsts = new ArrayList<>();
		List<Integer> others = new ArrayList<>();
		for (String keyword : lowerKeywords) {
			int at = lower.indexOf(keyword);
			if (at >= 0) {
				firsts.add(Integer.valueOf(at));
			}
			while (at >= 0) {
				at = lower.indexOf(keyword, at + keyword.length());
				if (at >= 0) {
					others.add(Integer.valueOf(at));
				}
			}
		}
		Collections.sort(firsts);
		Collections.sort(others);
		List<Integer> candidates = new ArrayList<>(firsts);
		candidates.addAll(others);

		// 이미 담은 조각 안에서 보이는 곳은 다시 담지 않습니다.
		List<Integer> shown = new ArrayList<>();
		int hidden = 0;
		for (Integer position : candidates) {
			if (isShown(shown, position.intValue())) {
				continue;
			}
			if (shown.size() < MAX_MATCH_EXCERPTS) {
				shown.add(position);
			} else {
				hidden++;
			}
		}
		Collections.sort(shown);
		StringBuilder text = new StringBuilder();
		for (Integer position : shown) {
			// 소문자로 바꾸며 길이가 달라지는 글자가 있어도 범위를 벗어나지 않게 맞춥니다.
			int at = Math.min(position.intValue(), line.length());
			int from = Math.max(0, at - MATCH_EXCERPT_BEFORE);
			int to = Math.min(line.length(), at + MATCH_EXCERPT_AFTER);
			if (text.length() > 0) {
				text.append("  ");
			}
			text.append("…(").append(at + 1).append("번째 글자) ").append(line, from, to).append("…");
		}
		if (hidden > 0) {
			text.append("  (이 줄에 일치하는 곳이 ").append(hidden).append("곳 더 있습니다. keyword를 더 구체적으로 하세요)");
		}
		// 잘린 줄을 "그 낱말이 없다"로 읽지 않게, 일부만 보였다는 사실을 알립니다(2026-12-27).
		text.append("  (").append(PARTIAL_LINE_NOTE.replace("{n}", String.valueOf(line.length()))).append(")");
		return text.toString();
	}

	/** 그 자리가 이미 담기로 한 조각 안에서 보이는지 봅니다. */
	private static boolean isShown(List<Integer> shown, int position) {
		for (Integer start : shown) {
			if (position >= start.intValue() - MATCH_EXCERPT_BEFORE && position < start.intValue() + MATCH_EXCERPT_AFTER / 2) {
				return true;
			}
		}
		return false;
	}

	/** 파일 앞부분에 0 바이트가 있으면 글자 파일이 아닌 것으로 봅니다. 못 읽는 파일도 바이너리로 칩니다. */
	private static boolean isBinary(File file) {
		try (InputStream in = Files.newInputStream(file.toPath())) {
			byte[] head = in.readNBytes(4096);
			for (byte b : head) {
				if (b == 0) {
					return true;
				}
			}
			return false;
		} catch (IOException e) {
			return true;
		}
	}

	/** 검색 결과에서 일치한 줄의 앞뒤 줄이 너무 길면 앞부분만 남깁니다. */
	private String shorten(String line) {
		if (line.length() <= MAX_MATCH_LINE_CHARS) {
			return line;
		}
		return line.substring(0, MAX_MATCH_LINE_CHARS) + "...(전체 " + line.length() + "자 중 앞부분만)";
	}

	/** 목록/검색에서 뺄 폴더 이름들입니다(dstone.ai.tool.file.exclude-dirs, 콤마 구분. 없으면 기본값). */
	private List<String> excludeDirs() {
		String value = this.environment.getProperty(Constants.Tool.File.PREFIX + ".exclude-dirs");
		if (value == null || value.isBlank()) {
			value = DEFAULT_EXCLUDE_DIRS;
		}
		List<String> dirs = new ArrayList<>();
		for (String part : value.split(",")) {
			if (!part.trim().isEmpty()) {
				dirs.add(part.trim());
			}
		}
		return dirs;
	}

	/** dstone.ai.tool.file.{name} 숫자 설정을 읽습니다. 없거나 0 이하면 기본값을 씁니다. */
	private int intProperty(String name, int defaultValue) {
		Integer value = this.environment.getProperty(Constants.Tool.File.PREFIX + "." + name, Integer.class);
		if (value == null || value.intValue() <= 0) {
			return defaultValue;
		}
		return value.intValue();
	}

	/** 엔진이 Tool 결과를 자르는 글자 수입니다(dstone.ai.tool.max-result-chars). */
	private int maxResultChars() {
		Integer value = this.environment.getProperty(Constants.Tool.POLICY_PREFIX + ".max-result-chars", Integer.class);
		return value == null || value.intValue() <= 0 ? ConfigTool.DEFAULT_MAX_RESULT_CHARS : value.intValue();
	}

}
