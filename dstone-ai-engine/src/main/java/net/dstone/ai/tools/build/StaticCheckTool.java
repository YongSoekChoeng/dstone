package net.dstone.ai.tools.build;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.EntityResolver;
import org.xml.sax.InputSource;
import org.xml.sax.SAXParseException;

import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.consts.Constants;
import net.dstone.ai.common.definition.skill.SkillDefinition;
import net.dstone.ai.common.registry.SkillRegistry;
import net.dstone.ai.runtime.definitionset.DefinitionSets;
import net.dstone.ai.tools.build.sandbox.SandboxDdl;
import net.dstone.ai.tools.file.FileTool;
import net.dstone.common.config.ConfigProperty;
import net.dstone.common.core.BaseObject;
import net.dstone.common.utils.StringUtil;
import net.dstone.ai.common.annotation.ReplaySafe;

/**
 * <pre>
 * 서버를 띄우지 않고 몇 초 안에 잡을 수 있는 형식 오류를 찾습니다. 사람에게 보이거나 서버를 띄우기 전에 거르려는 것입니다.
 * 사람 승인 한 번이 20~40분이라(실행 daa7c276: 전체 118분 중 76%가 승인 대기), 기계로 잡을 수 있는 것은 그 전에 잡습니다.
 *
 *   checkDocuments  Markdown 문서: 닫히지 않은 코드 블록(```), 칸 수가 머리줄과 다른 표 줄, DDL 파일을 격리 서버와 같은 규칙으로 읽기
 *                   (실행 ff9ec3c7: DDL 문서 끝의 ``` 하나로 기동이 두 번 실패했고, 사람은 승인할 때 보지 못했다)
 *   checkSources    개발 결과 폴더: XML이 올바른지와 MyBatis statement id 중복, JSP의 스크립틀릿(<% %>)과 태그 라이브러리 태그의 짝,
 *                   JavaScript 구문(node --check), href의 javascript: 주소에서 event를 쓰는 코드. Java는 compileJava가 본다.
 *                   ruleSkills를 주면 프로젝트 Skill 폴더의 screen-check.yml로 화면 관례도 본다(ScreenCheck).
 *
 * 결과는 {route: ok | problem, problems, warnings, checked, skipped, message}입니다. 걸린 것이 있어도 Tool은 성공이고,
 * warnings는 알리기만 하고 route를 바꾸지 않습니다(화면 관례 가운데 수준을 warn으로 둔 것).
 * Workflow가 routes로 고치는 쪽과 넘어가는 쪽을 나눕니다(DataTool.checkData와 같은 모양).
 *
 * 틀렸다고 확신할 수 있는 것만 problem으로 냅니다. 확인할 수 없는 것은 건너뛰고 skipped에 적습니다.
 *   - JSP 안의 <script>는 JSP 코드(<% %>, ${...}, 태그)가 섞이지 않은 블록만 검사한다(섞이면 실행 전에는 JS가 아니다)
 *   - type이 JavaScript가 아닌 <script>(화면 템플릿 등)는 검사하지 않는다
 *   - 태그 짝은 그 JSP가 taglib으로 선언한 접두어의 태그만 본다
 *   - node가 없으면 JavaScript 검사는 건너뛴다(설정 dstone.ai.tool.static-check.node-command, 기본 node)
 *   - javascript: 주소 검사는 주석 줄과, 그 주소 안에서 함수를 새로 정의하는 것은 보지 않는다
 * 앱을 모릅니다. 확장자와 문법만 봅니다.
 * </pre>
 */
@AiTool
public class StaticCheckTool extends BaseObject {

	/** 파일 하나에서 알리는 최대 문제 수(나머지는 수만) */
	private static final int MAX_PROBLEMS_PER_FILE = 10;

	/** node --check 한 번의 최대 대기 초 */
	private static final int NODE_TIMEOUT_SECONDS = 20;

	private static final Pattern FENCE = Pattern.compile("^\\s{0,3}(```+|~~~+)(.*)$");
	private static final Pattern TAGLIB = Pattern.compile("<%@\\s*taglib\\b[^%]*?prefix\\s*=\\s*[\"']([A-Za-z0-9_-]+)[\"']");
	private static final Pattern SCRIPT_OPEN = Pattern.compile("(?is)<script\\b([^>]*)>");
	private static final Pattern SCRIPT_TYPE = Pattern.compile("(?is)\\btype\\s*=\\s*[\"']([^\"']*)[\"']");
	private static final Pattern SCRIPT_SRC = Pattern.compile("(?is)\\bsrc\\s*=");
	private static final Pattern MODULE_SYNTAX = Pattern.compile("(?m)^\\s*(import|export)\\s");
	private static final Pattern NODE_ERROR_LINE = Pattern.compile(":(\\d+)\\s*$");
	/** href의 javascript: 주소가 시작하는 곳. 1번 묶음은 값을 여는 따옴표(JavaScript 문자열 안이면 \" 모양) */
	private static final Pattern JAVASCRIPT_HREF = Pattern.compile("(?i)\\bhref\\s*=\\s*(\\\\?[\"'])\\s*javascript:");
	/** 주소 안에서 실행할 때의 코드가 아닌 부분: 서버·화면 템플릿 자리와 따옴표 안의 글 */
	private static final Pattern NOT_URL_CODE = Pattern.compile("<%.*?%>|\\$\\{[^}]*\\}|#[=:][^#]*#|&quot;.*?&quot;|&#39;.*?&#39;|\\\\'.*?\\\\'|'[^']*'|\"[^\"]*\"");
	/** 혼자 쓰인 event 이름(x.event, eventId, {event: 1}은 아니다) */
	private static final Pattern BARE_EVENT = Pattern.compile("(?<![\\w$.])event(?![\\w$])(?!\\s*:)");

	@Autowired
	private ConfigProperty configProperty;

	/** 정의 묶음은 Agent 등록소를 거쳐 이 Tool이 든 ConfigTool에 되돌아오므로(순환), 처음 쓸 때 가져옵니다. */
	@Lazy
	@Autowired
	private DefinitionSets definitionSets;

	/** node를 쓸 수 있는지(처음 한 번만 확인). null이면 아직 모름 */
	private volatile Boolean nodeAvailable;

	/** 문제 목록과 건너뛴 것 */
	static class Report {
		final List<String> problems = new ArrayList<String>();
		final List<String> warnings = new ArrayList<String>();
		final Set<String> skipped = new LinkedHashSet<String>();
		int checked;

		void add(String file, int line, String message) {
			problems.add(file + (line > 0 ? ":" + line : "") + " " + message);
		}

		/** 알리기만 하고 route는 바꾸지 않는 것 */
		void warn(String file, int line, String message) {
			warnings.add(file + (line > 0 ? ":" + line : "") + " " + message);
		}

		Map<String, Object> toResult(String what) {
			Map<String, Object> result = new LinkedHashMap<String, Object>();
			result.put("route", problems.isEmpty() ? "ok" : "problem");
			result.put("problems", problems);
			result.put("warnings", warnings);
			result.put("checked", Integer.valueOf(checked));
			result.put("skipped", new ArrayList<String>(skipped));
			StringBuilder message = new StringBuilder();
			if (problems.isEmpty()) {
				message.append(what).append(" ").append(checked).append("개에서 형식 오류를 찾지 못했습니다.");
			} else {
				message.append(what).append(" ").append(checked).append("개에서 형식 오류 ").append(problems.size()).append("건을 찾았습니다. 고칠 것:\n");
				for (int i = 0; i < problems.size(); i++) {
					message.append("- ").append(problems.get(i)).append('\n');
				}
			}
			if (!warnings.isEmpty()) {
				message.append(problems.isEmpty() ? "\n" : "").append("확인할 것 ").append(warnings.size()).append("건(흐름은 막지 않음. 프로젝트 관례대로 고칠 수 있으면 고친다):\n");
				for (int i = 0; i < warnings.size(); i++) {
					message.append("- ").append(warnings.get(i)).append('\n');
				}
			}
			if (!skipped.isEmpty()) {
				message.append(problems.isEmpty() && warnings.isEmpty() ? " " : "").append("검사하지 않은 것: ").append(String.join("; ", skipped));
			}
			result.put("message", message.toString().trim());
			return result;
		}
	}

	/* ============================== 문서 ============================== */

	@ReplaySafe(read = { "files", "ddlFile", "sizeLimits", "requiredTexts" })
	@Tool(description = "Markdown 문서들의 형식 오류를 찾는다: 닫히지 않은 코드 블록(```), 칸 수가 머리줄과 다른 표 줄. ddlFile을 주면 격리 시험 서버와 같은 규칙으로 DDL을 읽어 본다. sizeLimits를 주면 글자 수 상한을 넘은 문서도 찾는다. "
		+ "requiredTexts를 주면 문서에 꼭 있어야 할 글(ID 등)이 빠졌는지도 본다. "
		+ "{route: ok | problem, problems(파일:줄 내용), checked, skipped, message}를 돌려준다. 없는 문서는 건너뛴다.")
	public Map<String, Object> checkDocuments(
			@ToolParam(description = "검사할 Markdown 파일의 절대경로 목록") List<String> files,
			@ToolParam(required = false, description = "DDL 파일(.sql 또는 ```sql 블록이 든 .md)의 절대경로. 없으면 비운다") String ddlFile,
			@ToolParam(required = false, description = "글자 수 상한을 볼 문서. {path, maxChars} 항목의 목록. 없으면 비운다") List<Map<String, Object>> sizeLimits,
			@ToolParam(required = false, description = "문서에 꼭 있어야 할 글. {path, list(글이나 맵의 목록), field(맵이면 볼 필드, 점으로 안쪽), message} 항목의 목록. 없으면 비운다") List<Map<String, Object>> requiredTexts) {
		Report report = new Report();
		checkSizes(sizeLimits, report);
		checkRequiredTexts(requiredTexts, report);
		if (files != null) {
			for (int i = 0; i < files.size(); i++) {
				String path = files.get(i);
				if (StringUtil.isEmpty(path)) {
					continue;
				}
				File file = new File(path.trim());
				if (!file.isFile()) {
					report.skipped.add(file.getName() + "(없음)");
					continue;
				}
				String text = FileTool.readText(file);
				if (text == null) {
					report.skipped.add(file.getName() + "(글자 파일이 아님)");
					continue;
				}
				report.checked++;
				checkMarkdown(file.getName(), text, report);
			}
		}
		if (!StringUtil.isEmpty(ddlFile)) {
			File file = new File(ddlFile.trim());
			if (file.isFile()) {
				String text = FileTool.readText(file);
				if (text != null) {
					String problem = SandboxDdl.problemOf(file.getName(), text);
					if (problem != null) {
						report.add(file.getName(), 0, "DDL을 읽을 수 없음: " + problem);
					}
				}
			}
		}
		return report.toResult("문서");
	}

	/**
	 * <pre>
	 * 문서에 꼭 있어야 할 글이 빠졌는지 봅니다. 앞 단계가 정한 ID(예: 고쳐야 한다고 판정한 영향 후보 C-03)를
	 * 뒤 문서(설계서)가 빠뜨리지 않았는지 확인할 때 씁니다. 글자 그대로 들어 있는지만 봅니다.
	 * 항목마다 path(문서), list(글이나 맵의 목록), field(맵이면 그 필드의 값. 점으로 안쪽, 예: item.id), message(빠졌을 때 앞에 붙일 말)를 받습니다.
	 * 없는 문서와 빈 값은 건너뜁니다.
	 * </pre>
	 */
	static void checkRequiredTexts(List<Map<String, Object>> requiredTexts, Report report) {
		if (requiredTexts == null) {
			return;
		}
		for (int i = 0; i < requiredTexts.size(); i++) {
			Map<String, Object> item = requiredTexts.get(i);
			Object path = item == null ? null : item.get("path");
			Object list = item == null ? null : item.get("list");
			if (path == null || !(list instanceof List<?>)) {
				continue;
			}
			File file = new File(path.toString().trim());
			String text = file.isFile() ? FileTool.readText(file) : null;
			if (text == null) {
				report.skipped.add(file.getName() + "(없음)");
				continue;
			}
			String field = item.get("field") == null ? null : item.get("field").toString();
			String message = item.get("message") == null ? "꼭 있어야 할 글이 빠짐" : item.get("message").toString();
			List<?> values = (List<?>) list;
			for (int k = 0; k < values.size(); k++) {
				Object value = values.get(k);
				// field는 점으로 안쪽을 가리킨다(예: item.id)
				if (field != null) {
					String[] names = field.trim().split("\\.");
					for (int n = 0; n < names.length && value != null; n++) {
						value = value instanceof Map<?, ?> ? ((Map<?, ?>) value).get(names[n]) : null;
					}
				}
				String wanted = value == null ? "" : value.toString().trim();
				if (wanted.length() > 0 && !text.contains(wanted)) {
					report.add(file.getName(), 0, message + ": " + wanted);
				}
			}
		}
	}

	/** 글자 수가 상한을 넘은 문서. 없는 파일과 상한이 없는 항목은 건너뜁니다 */
	static void checkSizes(List<Map<String, Object>> sizeLimits, Report report) {
		if (sizeLimits == null) {
			return;
		}
		for (int i = 0; i < sizeLimits.size(); i++) {
			Map<String, Object> item = sizeLimits.get(i);
			Object path = item == null ? null : item.get("path");
			Object max = item == null ? null : item.get("maxChars");
			if (path == null || max == null) {
				continue;
			}
			File file = new File(path.toString().trim());
			String text = file.isFile() ? FileTool.readText(file) : null;
			int limit = Integer.parseInt(max.toString().trim());
			if (text != null && text.length() > limit) {
				report.add(file.getName(), 0, "크기 초과: " + text.length() + "자로 상한 " + limit + "자를 넘음");
			}
		}
	}

	/** 코드 블록 짝과 표 칸 수 */
	static void checkMarkdown(String name, String text, Report report) {
		String[] lines = text.replace("\r\n", "\n").split("\n", -1);
		int before = report.problems.size();
		String fence = null;
		int fenceLine = 0;
		int headerCells = -1;
		for (int i = 0; i < lines.length; i++) {
			String line = lines[i];
			Matcher m = FENCE.matcher(line);
			if (fence == null) {
				if (m.matches()) {
					fence = m.group(1);
					fenceLine = i + 1;
					headerCells = -1;
					continue;
				}
			} else {
				// 같은 글자로 같은 길이 이상, 뒤에 아무것도 없으면 닫힘
				if (m.matches() && m.group(1).charAt(0) == fence.charAt(0) && m.group(1).length() >= fence.length() && m.group(2).trim().isEmpty()) {
					fence = null;
				}
				continue;
			}
			String trimmed = line.trim();
			if (!trimmed.startsWith("|")) {
				headerCells = -1;
				continue;
			}
			int cells = cellsOf(trimmed);
			boolean separator = trimmed.matches("^\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?$");
			if (headerCells < 0) {
				headerCells = cells;
			} else if (!separator && !fitsCells(trimmed, headerCells) && report.problems.size() - before < MAX_PROBLEMS_PER_FILE) {
				report.add(name, i + 1, "표의 칸 수가 머리줄(" + headerCells + "칸)과 다름(" + cells + "칸). 칸 안의 |는 \\|로 쓰거나 `코드`로 감싼다");
			}
		}
		if (fence != null) {
			report.add(name, fenceLine, "코드 블록(" + fence + ")이 닫히지 않음. 블록이 문서 끝까지 이어져 그 뒤 내용이 코드로 읽힌다");
		}
	}

	/**
	 * <pre>
	 * 표 한 줄이 머리줄과 같은 칸 수로 읽히는지 봅니다. 코드 표시(`)를 읽는 방법 네 가지 중 하나라도 맞으면 맞는 줄로 봅니다.
	 *
	 * 코드를 <br>로 이어 적을 때 여는 `가 하나 빠지거나(`<br>}`<br>`), 코드 안의 `를 \`로 적는 일이 있습니다. 한 가지로만 읽으면 멀쩡한 표가
	 * 어긋났다고 나오고, 문서 수정 Agent가 고칠 것 없는 칸을 7분 넘게 셌습니다(실행 2baef675, 80a15caf).
	 * 감싸지 않은 |가 정말로 있는 줄은 어느 방법으로 읽어도 칸이 남으므로 그대로 잡힙니다.
	 * </pre>
	 */
	static boolean fitsCells(String row, int headerCells) {
		return countCells(row, false, true) == headerCells || countCells(row, true, true) == headerCells
				|| countCells(row, false, false) == headerCells || countCells(row, true, false) == headerCells;
	}

	/** 표 한 줄의 칸 수. \| 와 `코드` 안의 |는 칸을 나누지 않는다 */
	static int cellsOf(String row) {
		return countCells(row, false, true);
	}

	/**
	 * <pre>
	 * 표 한 줄의 칸 수를 셉니다.
	 * byPiece        true면 <br>로 나눈 조각마다 `의 짝을 맞추고, 짝이 맞지 않는 조각의 `는 글자로 봅니다.
	 * escapeInCode   true면 `코드` 안의 \`를 코드의 끝이 아니라 글자로 봅니다.
	 * </pre>
	 */
	private static int countCells(String row, boolean byPiece, boolean escapeInCode) {
		String value = row.trim();
		if (value.startsWith("|")) {
			value = value.substring(1);
		}
		if (value.endsWith("|") && !value.endsWith("\\|")) {
			value = value.substring(0, value.length() - 1);
		}
		int cells = 1;
		String[] pieces = byPiece ? value.split("<br\\s*/?>", -1) : new String[] { value };
		for (String piece : pieces) {
			String marks = escapeInCode ? piece.replace("\\`", "") : piece;
			boolean paired = !byPiece || (marks.length() - marks.replace("`", "").length()) % 2 == 0;
			boolean code = false;
			for (int i = 0; i < piece.length(); i++) {
				char c = piece.charAt(i);
				if (c == '\\' && (escapeInCode || !code)) {
					i++;
				} else if (c == '`' && paired) {
					code = !code;
				} else if (c == '|' && !code) {
					cells++;
				}
			}
		}
		return cells;
	}

	/* ============================== 소스 ============================== */

	@ReplaySafe(read = { "overlayDir", "sourceDir" })
	@Tool(description = "개발 결과 폴더의 형식 오류를 서버를 띄우지 않고 찾는다: XML이 올바른지와 MyBatis statement id 중복, JSP의 <% %>와 태그 라이브러리 태그의 짝, "
		+ "JavaScript 구문(.js 파일과 JSP 코드가 섞이지 않은 <script> 블록, node가 있을 때), href의 javascript: 주소에서 event를 쓰는 코드. Java는 compileJava로 본다. "
		+ "ruleSkills를 주면 그 Skill 폴더의 screen-check.yml로 화면 관례(없는 CSS 클래스, 외부 주소의 자원, style 속성, 금지 패턴)도 본다. 원본에 있던 줄은 지적하지 않는다. "
		+ "{route: ok | problem, problems(파일:줄 내용), warnings(알리기만 함), checked, skipped, message}를 돌려준다.")
	public Map<String, Object> checkSources(
			@ToolParam(description = "개발 결과 폴더의 절대경로(원본 루트 기준 같은 경로로 파일이 들어 있다)") String overlayDir,
			@ToolParam(required = false, description = "원본 소스 루트의 절대경로. 화면 관례 검사에서 CSS 정의를 읽고 원본에 있던 줄을 가리는 데 쓴다. 없으면 비운다") String sourceDir,
			@ToolParam(required = false, description = "화면 관례 규칙을 찾을 Skill 폴더(예: projects/프로젝트ID). 없으면 비운다") String ruleSkills,
			ToolContext toolContext) {
		return this.checkSources(overlayDir, sourceDir, this.loadScreenRules(ruleSkills, StepRef.from(toolContext)));
	}

	/** 실행 밖에서(시험 등) 부를 때 씁니다. 규칙 Skill은 지금 등록된 정의에서 찾습니다. */
	public Map<String, Object> checkSources(String overlayDir, String sourceDir, String ruleSkills) {
		return this.checkSources(overlayDir, sourceDir, this.loadScreenRules(ruleSkills, null));
	}

	/** 규칙을 이미 읽어 둔 checkSources(테스트도 이것을 부른다) */
	Map<String, Object> checkSources(String overlayDir, String sourceDir, List<Object> screenRules) {
		Report report = new Report();
		File root = StringUtil.isEmpty(overlayDir) ? null : new File(overlayDir.trim());
		if (root == null || !root.isDirectory()) {
			report.skipped.add("개발 결과 폴더가 없음: " + overlayDir);
			return report.toResult("파일");
		}
		List<File> files = new ArrayList<File>();
		collect(root, files);
		for (int i = 0; i < files.size(); i++) {
			File file = files.get(i);
			String name = relative(root, file);
			String lower = file.getName().toLowerCase(Locale.ROOT);
			String text;
			if (lower.endsWith(".xml") || lower.endsWith(".jsp") || lower.endsWith(".jspf") || lower.endsWith(".tag")
					|| lower.endsWith(".html") || lower.endsWith(".htm") || lower.endsWith(".js")) {
				text = FileTool.readText(file);
				if (text == null) {
					continue;
				}
			} else {
				continue;
			}
			report.checked++;
			if (lower.endsWith(".xml")) {
				checkXml(name, text, report);
			} else if (lower.endsWith(".js")) {
				this.checkJavaScript(name, text, 0, MODULE_SYNTAX.matcher(text).find(), report);
			} else {
				if (lower.endsWith(".jsp") || lower.endsWith(".jspf") || lower.endsWith(".tag")) {
					checkJsp(name, text, report);
				}
				this.checkScripts(name, text, report);
			}
			if (!lower.endsWith(".xml")) {
				checkJavaScriptUrls(name, text, report);
			}
		}
		if (screenRules != null && !screenRules.isEmpty()) {
			File source = StringUtil.isEmpty(sourceDir) ? null : new File(sourceDir.trim());
			if (source != null && !source.isDirectory()) {
				report.skipped.add("원본 소스 경로가 없음: " + sourceDir);
				source = null;
			}
			for (int i = 0; i < screenRules.size(); i++) {
				Object rules = screenRules.get(i);
				if (rules instanceof ScreenCheck.Rules) {
					ScreenCheck.run((ScreenCheck.Rules) rules, root, source, files, report);
				} else {
					report.skipped.add(String.valueOf(rules));
				}
			}
		}
		return report.toResult("파일");
	}

	/**
	 * <pre>
	 * Skill 폴더(예: projects/my-project) 아래 Skill들의 screen-check.yml을 읽습니다.
	 * 읽지 못한 파일은 그 이유를 글자로 넣어 skipped에 남게 합니다(규칙 파일의 오타를 숨기지 않으려고).
	 * </pre>
	 */
	List<Object> loadScreenRules(String ruleSkills, StepRef stepRef) {
		List<Object> result = new ArrayList<Object>();
		if (StringUtil.isEmpty(ruleSkills) || this.definitionSets == null) {
			return result;
		}
		String folder = ruleSkills.trim().replace('\\', '/');
		while (folder.endsWith("/") || folder.endsWith("*")) {
			folder = folder.substring(0, folder.length() - 1);
		}
		if (folder.isEmpty()) {
			return result;
		}
		List<String> entries = new ArrayList<String>();
		entries.add(folder + SkillRegistry.FOLDER_PATTERN_SUFFIX);
		List<SkillDefinition> skills = SkillRegistry.select(entries, (stepRef != null ? this.definitionSets.forStep(stepRef) : this.definitionSets.ofContext()).skills());
		for (int i = 0; i < skills.size(); i++) {
			SkillDefinition skill = skills.get(i);
			if (skill.baseDir() == null) {
				continue;
			}
			File file = new File(skill.baseDir(), ScreenCheck.RULE_FILE);
			if (!file.isFile()) {
				continue;
			}
			String origin = skill.name() + "/" + ScreenCheck.RULE_FILE;
			try {
				String text = FileTool.readText(file);
				result.add(ScreenCheck.parse(text == null ? "" : text, origin));
			} catch (Exception e) {
				result.add("화면 관례 규칙 " + origin + "을 읽지 못함(" + e.getMessage() + ")");
			}
		}
		return result;
	}

	/** XML이 올바른지(외부 DTD는 읽지 않음)와 MyBatis mapper의 statement id 중복 */
	static void checkXml(String name, String text, Report report) {
		Document document;
		try {
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setNamespaceAware(false);
			factory.setValidating(false);
			factory.setExpandEntityReferences(false);
			factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
			factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
			factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
			DocumentBuilder builder = factory.newDocumentBuilder();
			builder.setErrorHandler(null);
			builder.setEntityResolver(new EntityResolver() {
				@Override
				public InputSource resolveEntity(String publicId, String systemId) {
					return new InputSource(new ByteArrayInputStream(new byte[0]));
				}
			});
			// 글자로 넘긴다. 파일 첫 줄의 encoding 선언(EUC-KR 등)은 이미 FileTool.readText가 읽을 때 반영했다
			String xml = text.startsWith("\uFEFF") ? text.substring(1) : text;
			document = builder.parse(new InputSource(new StringReader(xml)));
		} catch (SAXParseException e) {
			report.add(name, e.getLineNumber(), "XML 형식 오류: " + e.getMessage());
			return;
		} catch (Exception e) {
			report.add(name, 0, "XML을 읽지 못함: " + e.getMessage());
			return;
		}
		Element root = document.getDocumentElement();
		if (root == null || !"mapper".equals(root.getTagName())) {
			return;
		}
		Set<String> ids = new HashSet<String>();
		NodeList children = root.getChildNodes();
		for (int i = 0; i < children.getLength(); i++) {
			Node node = children.item(i);
			if (node.getNodeType() != Node.ELEMENT_NODE) {
				continue;
			}
			String id = ((Element) node).getAttribute("id");
			if (!StringUtil.isEmpty(id) && !ids.add(id)) {
				report.add(name, 0, "MyBatis statement id가 두 번 나옴: " + id);
			}
		}
	}

	/**
	 * <pre>
	 * href="javascript:함수(event)"를 찾습니다. javascript: 주소로 실행할 때는 event가 없어(undefined)
	 * event.target 같은 코드가 실패합니다. 구문은 맞아서 node 검사에는 걸리지 않고, 눌러 봐야 드러납니다.
	 * JSP가 섞인 <script>의 문자열로 만드는 링크도 보려고 파일 전체를 줄 단위로 읽습니다.
	 * </pre>
	 */
	static void checkJavaScriptUrls(String name, String text, Report report) {
		String[] lines = blankComments(text.replace("\r\n", "\n")).split("\n", -1);
		int before = report.problems.size();
		for (int i = 0; i < lines.length && report.problems.size() - before < MAX_PROBLEMS_PER_FILE; i++) {
			String trimmed = lines[i].trim();
			if (trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*") || trimmed.startsWith("<!--")) {
				continue;
			}
			Matcher href = JAVASCRIPT_HREF.matcher(lines[i]);
			while (href.find()) {
				int end = lines[i].indexOf(href.group(1), href.end());
				String url = lines[i].substring(href.end(), end < 0 ? lines[i].length() : end);
				String code = NOT_URL_CODE.matcher(url).replaceAll("");
				if (!code.contains("function") && !code.contains("=>") && BARE_EVENT.matcher(code).find()) {
					report.add(name, i + 1, "href의 javascript: 주소에서 event를 씀. 이때는 event가 없어(undefined) 클릭 처리가 실패할 수 있다. "
						+ "onclick=\"함수(event)\"처럼 이벤트 속성에서 넘기고 href는 javascript:void(0)으로 둔다");
					break;
				}
			}
		}
	}

	/** <% %> 짝과, taglib으로 선언한 접두어 태그의 여닫기 짝 */
	static void checkJsp(String name, String text, Report report) {
		String body = blankComments(text.replace("\r\n", "\n"));
		int before = report.problems.size();
		// 1) 스크립틀릿
		int open = -1;
		for (int i = 0; i + 1 < body.length(); i++) {
			if (body.charAt(i) == '<' && body.charAt(i + 1) == '%') {
				if (open >= 0) {
					report.add(name, lineOf(body, i), "'<%'가 앞의 '<%'(" + lineOf(body, open) + "줄)를 닫기 전에 다시 열림");
					return;
				}
				open = i;
				i++;
			} else if (body.charAt(i) == '%' && body.charAt(i + 1) == '>' && open >= 0) {
				open = -1;
				i++;
			}
		}
		if (open >= 0) {
			report.add(name, lineOf(body, open), "'<%'를 닫는 '%>'가 없음");
			return;
		}
		// 2) 태그 라이브러리 태그
		Set<String> prefixes = new HashSet<String>();
		Matcher taglib = TAGLIB.matcher(body);
		while (taglib.find()) {
			prefixes.add(taglib.group(1));
		}
		if (prefixes.isEmpty()) {
			return;
		}
		String code = blankScriptlets(body);
		Deque<String[]> stack = new ArrayDeque<String[]>();
		int i = 0;
		while (i < code.length() && report.problems.size() - before < MAX_PROBLEMS_PER_FILE) {
			int lt = code.indexOf('<', i);
			if (lt < 0) {
				break;
			}
			boolean closing = lt + 1 < code.length() && code.charAt(lt + 1) == '/';
			int nameStart = closing ? lt + 2 : lt + 1;
			int colon = code.indexOf(':', nameStart);
			if (colon < 0 || !prefixes.contains(code.substring(nameStart, colon))) {
				i = lt + 1;
				continue;
			}
			int nameEnd = colon + 1;
			while (nameEnd < code.length() && (Character.isLetterOrDigit(code.charAt(nameEnd)) || code.charAt(nameEnd) == '-' || code.charAt(nameEnd) == '_')) {
				nameEnd++;
			}
			String tag = code.substring(nameStart, nameEnd);
			int end = endOfTag(code, nameEnd);
			if (end < 0) {
				report.add(name, lineOf(code, lt), "<" + tag + " 태그가 '>'로 끝나지 않음");
				return;
			}
			boolean selfClosing = code.charAt(end - 1) == '/';
			if (closing) {
				if (stack.isEmpty() || !stack.peek()[0].equals(tag)) {
					report.add(name, lineOf(code, lt), "</" + tag + ">의 짝이 맞지 않음" + (stack.isEmpty() ? "(연 태그 없음)" : "(열린 태그: <" + stack.peek()[0] + "> " + stack.peek()[1] + "줄)"));
					return;
				}
				stack.pop();
			} else if (!selfClosing) {
				stack.push(new String[] { tag, String.valueOf(lineOf(code, lt)) });
			}
			i = end + 1;
		}
		if (!stack.isEmpty()) {
			report.add(name, Integer.parseInt(stack.peek()[1]), "<" + stack.peek()[0] + ">를 닫는 태그가 없음");
		}
	}

	/** 태그의 끝 '>' 위치. 따옴표 안의 '>'는 건너뛴다 */
	private static int endOfTag(String code, int from) {
		char quote = 0;
		for (int i = from; i < code.length(); i++) {
			char c = code.charAt(i);
			if (quote != 0) {
				if (c == quote) {
					quote = 0;
				}
			} else if (c == '"' || c == '\'') {
				quote = c;
			} else if (c == '>') {
				return i;
			}
		}
		return -1;
	}

	/** JSP·HTML 안의 <script> 블록 가운데 JSP 코드가 섞이지 않은 JavaScript만 검사한다 */
	private void checkScripts(String name, String text, Report report) {
		String body = text.replace("\r\n", "\n");
		Matcher open = SCRIPT_OPEN.matcher(body);
		int from = 0;
		while (open.find(from)) {
			String attrs = open.group(1);
			int start = open.end();
			int close = body.toLowerCase(Locale.ROOT).indexOf("</script", start);
			if (close < 0) {
				report.add(name, lineOf(body, open.start()), "<script>를 닫는 </script>가 없음");
				return;
			}
			from = close + 1;
			if (SCRIPT_SRC.matcher(attrs).find()) {
				continue;
			}
			Matcher type = SCRIPT_TYPE.matcher(attrs);
			String typeValue = type.find() ? type.group(1).trim().toLowerCase(Locale.ROOT) : "";
			boolean module = "module".equals(typeValue);
			if (!typeValue.isEmpty() && !module && !typeValue.contains("javascript") && !typeValue.contains("ecmascript")) {
				continue;
			}
			String script = body.substring(start, close);
			if (script.trim().isEmpty()) {
				continue;
			}
			if (script.contains("<%") || script.contains("${") || script.contains("#{") || containsTag(script)) {
				report.skipped.add("JSP 코드가 섞인 <script>(서버에서 만들어진 뒤에야 JavaScript가 된다)");
				continue;
			}
			this.checkJavaScript(name, script, lineOf(body, start) - 1, module, report);
		}
	}

	/** <접두어:이름 모양의 태그가 들어 있는지 */
	private static boolean containsTag(String script) {
		return Pattern.compile("</?[A-Za-z][A-Za-z0-9_-]*:[A-Za-z]").matcher(script).find();
	}

	/**
	 * <pre>
	 * node --check로 구문만 봅니다(실행하지 않음). offset은 원본 파일에서 이 코드가 시작하는 줄의 앞 줄 수입니다.
	 * node를 쓸 수 없으면 건너뜁니다.
	 * </pre>
	 */
	private void checkJavaScript(String name, String code, int offset, boolean module, Report report) {
		if (!this.nodeAvailable()) {
			report.skipped.add("JavaScript 구문(node를 실행할 수 없음. 설정 " + Constants.Tool.StaticCheck.PREFIX + ".node-command)");
			return;
		}
		File temp = null;
		try {
			temp = File.createTempFile("dstone-static-check-", module ? ".mjs" : ".js");
			Files.write(temp.toPath(), code.getBytes(StandardCharsets.UTF_8));
			List<String> command = new ArrayList<String>(this.nodeCommand());
			command.add("--check");
			command.add(temp.getAbsolutePath());
			Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
			if (!process.waitFor(NODE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
				process.destroyForcibly();
				report.skipped.add(name + "의 JavaScript 구문(node가 " + NODE_TIMEOUT_SECONDS + "초 안에 끝나지 않음)");
				return;
			}
			String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			if (process.exitValue() == 0) {
				return;
			}
			report.add(name, offset + nodeErrorLine(output, temp.getName()), "JavaScript 구문 오류: " + nodeErrorMessage(output));
		} catch (Exception e) {
			report.skipped.add(name + "의 JavaScript 구문(" + e.getMessage() + ")");
		} finally {
			if (temp != null) {
				temp.delete();
			}
		}
	}

	/** node 출력 첫 줄 "...파일:12"의 줄 번호 */
	static int nodeErrorLine(String output, String tempName) {
		String[] lines = output.replace("\r\n", "\n").split("\n");
		for (int i = 0; i < lines.length; i++) {
			if (lines[i].contains(tempName)) {
				Matcher m = NODE_ERROR_LINE.matcher(lines[i].trim());
				if (m.find()) {
					return Integer.parseInt(m.group(1));
				}
			}
		}
		return 0;
	}

	/** node 출력에서 "SyntaxError: ..." 줄 */
	static String nodeErrorMessage(String output) {
		String[] lines = output.replace("\r\n", "\n").split("\n");
		for (int i = 0; i < lines.length; i++) {
			if (lines[i].contains("Error:")) {
				return lines[i].trim();
			}
		}
		return output.trim().length() > 300 ? output.trim().substring(0, 300) : output.trim();
	}

	private boolean nodeAvailable() {
		Boolean known = this.nodeAvailable;
		if (known != null) {
			return known.booleanValue();
		}
		boolean ok;
		try {
			List<String> command = new ArrayList<String>(this.nodeCommand());
			command.add("--version");
			Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
			ok = process.waitFor(NODE_TIMEOUT_SECONDS, TimeUnit.SECONDS) && process.exitValue() == 0;
			if (!ok) {
				process.destroyForcibly();
			}
		} catch (Exception e) {
			ok = false;
		}
		this.nodeAvailable = Boolean.valueOf(ok);
		return ok;
	}

	/** 설정의 node 명령(빈칸으로 나눈 토큰). 기본 node */
	private List<String> nodeCommand() {
		String value = this.configProperty == null ? null : this.configProperty.getProperty(Constants.Tool.StaticCheck.PREFIX + ".node-command");
		List<String> tokens = new ArrayList<String>();
		String[] parts = (StringUtil.isEmpty(value) ? "node" : value.trim()).split("\\s+");
		for (int i = 0; i < parts.length; i++) {
			if (!parts[i].isEmpty()) {
				tokens.add(parts[i]);
			}
		}
		return tokens;
	}

	/* ============================== 작은 도구 ============================== */

	/** JSP 주석(<%-- --%>)을 같은 길이의 빈칸으로 바꾼다(줄 번호를 지키려고 줄바꿈은 남김) */
	static String blankComments(String text) {
		return blank(text, "<%--", "--%>");
	}

	/** 스크립틀릿(<% %>)을 빈칸으로 바꾼다. 그 안의 '<'를 태그로 읽지 않으려고 */
	static String blankScriptlets(String text) {
		return blank(text, "<%", "%>");
	}

	private static String blank(String text, String open, String close) {
		StringBuilder sb = new StringBuilder(text);
		int from = 0;
		while (true) {
			int start = sb.indexOf(open, from);
			if (start < 0) {
				break;
			}
			int end = sb.indexOf(close, start + open.length());
			int stop = end < 0 ? sb.length() : end + close.length();
			for (int i = start; i < stop; i++) {
				if (sb.charAt(i) != '\n') {
					sb.setCharAt(i, ' ');
				}
			}
			from = stop;
		}
		return sb.toString();
	}

	private static int lineOf(String text, int index) {
		int line = 1;
		for (int i = 0; i < index && i < text.length(); i++) {
			if (text.charAt(i) == '\n') {
				line++;
			}
		}
		return line;
	}

	private static void collect(File dir, List<File> files) {
		File[] children = dir.listFiles();
		if (children == null) {
			return;
		}
		for (int i = 0; i < children.length; i++) {
			if (children[i].isDirectory()) {
				collect(children[i], files);
			} else {
				files.add(children[i]);
			}
		}
	}

	/** 개발 결과 폴더 기준 경로(ScreenCheck도 쓴다) */
	static String relativePath(File root, File file) {
		return relative(root, file);
	}

	private static String relative(File root, File file) {
		String rootPath = root.getAbsolutePath().replace('\\', '/');
		String path = file.getAbsolutePath().replace('\\', '/');
		return path.startsWith(rootPath + "/") ? path.substring(rootPath.length() + 1) : path;
	}

}
