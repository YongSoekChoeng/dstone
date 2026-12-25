package net.dstone.ai.tools.remediation;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiFunction;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * <pre>
 * 소스 검출에 분석 결과(dstone-knowledge)의 사실을 덧붙입니다. 목록은 리비전 단위로 한 번씩만 받아 두고 씁니다.
 *
 *   typeName, methodName, methodStart, methodEnd   검출 줄을 감싸는 클래스와 메소드(가장 안쪽 것)
 *   layer, layerConfidence                          그 클래스의 레이어와 확실성
 *   callerTypes, commonComponent                    그 클래스를 부르는 다른 클래스 수와, 기준 이상이면 공통 부품
 *   httpMethod, httpPath, screens                   메소드가 HTTP 진입점일 때
 *   callerHttpMethod                                그 진입점을 부르는 화면이 모두 같은 HTTP 메소드로 부를 때만
 *   sqlMappers, mapperStatements                    그 클래스가 실행하는 매퍼 파일, 그 클래스를 파라미터·결과 타입으로 쓰는 SQL
 *   statement                                       매퍼 파일 안의 검출이면 그 SQL
 *   knowledgeUnknown                                모르는 것의 이유 목록. 칸이 비었다고 "없다"는 뜻이 아닙니다
 *
 * 원래 className·methodName은 바꾸지 않습니다. 다시 점검한 결과와 견줄 때(FindingCompare) 값이 달라지면 안 됩니다.
 * 분석한 뒤에 파일 내용이 바뀌었으면 줄 번호를 믿을 수 없어 그 파일에는 아무것도 채우지 않습니다.
 * </pre>
 */
public class SourceFacts {

	/** facts 안에서 모르는 이유를 두는 이름 */
	static final String UNKNOWN = "knowledgeUnknown";

	private static final List<String> NAMES = Arrays.asList("typeName", "methodName", "methodStart", "methodEnd", "layer",
			"layerConfidence", "callerTypes", "commonComponent", "httpMethod", "httpPath", "screens", "callerHttpMethod",
			"sqlMappers", "mapperStatements", "statement", UNKNOWN);

	private static final int PAGE_SIZE = 500;

	private static final int LIST_LIMIT = 20;

	private final KnowledgeSource knowledge;
	private final String base;
	private final File sourceRoot;
	private final int commonCallers;

	private long revisionId;
	private String revisionTime;
	/** 경로 → 분석할 때의 checksum(sha256) */
	private final Map<String, String> checksums = new HashMap<String, String>();
	private final Map<String, List<JsonNode>> typesByPath = new HashMap<String, List<JsonNode>>();
	private final Map<String, List<JsonNode>> methodsByPath = new HashMap<String, List<JsonNode>>();
	private final Map<String, List<JsonNode>> statementsByPath = new HashMap<String, List<JsonNode>>();
	private final Map<String, List<String>> statementsByType = new HashMap<String, List<String>>();
	private final Map<String, JsonNode> programs = new HashMap<String, JsonNode>();
	private final Map<String, Set<String>> callers = new HashMap<String, Set<String>>();
	private final Map<String, Set<String>> mapperFiles = new HashMap<String, Set<String>>();
	private final Set<String> graphTypes = new LinkedHashSet<String>();
	private boolean graphTruncated;
	/** 파일마다 "분석한 뒤 바뀌었는지" */
	private final Map<String, Boolean> changed = new HashMap<String, Boolean>();
	/** 메소드 ID → 화면이 부르는 HTTP 메소드. 모르면 null */
	private final Map<String, String> verbs = new HashMap<String, String>();

	private SourceFacts(KnowledgeSource knowledge, String projectId, File sourceRoot, int commonCallers) throws IOException {
		this.knowledge = knowledge;
		this.sourceRoot = sourceRoot;
		this.commonCallers = commonCallers;
		for (JsonNode revision : knowledge.get("/api/projects/" + projectId + "/revisions", null)) {
			if ("READY".equals(revision.path("status").asText()) && revision.path("revisionId").asLong() > revisionId) {
				revisionId = revision.path("revisionId").asLong();
				revisionTime = revision.path("createdAt").asText();
			}
		}
		if (revisionId <= 0) {
			throw new IOException("분석이 끝난 리비전이 없는 프로젝트입니다: " + projectId);
		}
		this.base = "/api/revisions/" + revisionId;
	}

	/** 채운 목록과 요약 */
	public record Result(List<Finding> findings, Map<String, Object> summary) {
	}

	/**
	 * <pre>
	 * commonCallers는 공통 부품으로 보는 '부르는 클래스 수'의 아래 한계입니다.
	 * 요약에는 리비전 번호와 시각, 소스의 가장 새 파일 시각, 분석 뒤에 바뀐 파일 수, 채운 건수, 모르는 이유별 건수를 담습니다.
	 * </pre>
	 */
	public static Result enrich(List<Finding> findings, KnowledgeSource knowledge, String projectId, File sourceRoot,
			int commonCallers) throws IOException {
		SourceFacts facts = new SourceFacts(knowledge, projectId, sourceRoot, commonCallers);
		facts.load();
		return facts.apply(findings);
	}

	private void load() throws IOException {
		for (JsonNode file : pages("/files", "files")) {
			checksums.put(file.path("path").asText(), file.path("checksum").asText());
		}
		for (JsonNode type : pages("/symbols", "types")) {
			add(typesByPath, type.path("path").asText(), type);
		}
		for (JsonNode method : pages("/methods", "methods")) {
			if (!method.path("isSynthetic").asBoolean()) {
				add(methodsByPath, method.path("path").asText(), method);
			}
		}
		for (JsonNode statement : pages("/mappers", "statements")) {
			add(statementsByPath, statement.path("file").asText(), statement);
			Set<String> types = new LinkedHashSet<String>();
			types.add(statement.path("parameterType").asText(""));
			types.add(statement.path("resultType").asText(""));
			for (String type : types) {
				if (!type.isEmpty()) {
					add(statementsByType, type, statement.path("namespace").asText() + "." + statement.path("statementId").asText());
				}
			}
		}
		for (JsonNode program : pages("/programs", "rows")) {
			programs.put(program.path("methodId").asText(), program);
		}
		readGraph();
	}

	private List<JsonNode> pages(String path, String field) throws IOException {
		List<JsonNode> items = new ArrayList<JsonNode>();
		for (int page = 1;; page++) {
			Map<String, String> params = new LinkedHashMap<String, String>();
			params.put("page", String.valueOf(page));
			params.put("size", String.valueOf(PAGE_SIZE));
			JsonNode response = knowledge.get(base + path, params);
			JsonNode list = response.path(field);
			for (JsonNode item : list) {
				items.add(item);
			}
			if (list.size() == 0 || items.size() >= response.path("total").asInt()) {
				return items;
			}
		}
	}

	/** 전체 맵 한 번으로 클래스 사이의 호출과 클래스가 실행하는 매퍼를 읽습니다. */
	private void readGraph() throws IOException {
		JsonNode graph = knowledge.get(base + "/graph", null);
		graphTruncated = graph.path("truncated").asBoolean();
		Map<String, String> mapperPaths = new HashMap<String, String>();
		for (JsonNode node : graph.path("nodes")) {
			if ("TYPE".equals(node.path("kind").asText())) {
				graphTypes.add(node.path("id").asText());
			} else if ("MAPPER".equals(node.path("kind").asText())) {
				mapperPaths.put(node.path("id").asText(), node.path("path").asText());
			}
		}
		for (JsonNode edge : graph.path("edges")) {
			String type = edge.path("type").asText();
			String from = edge.path("from").asText();
			String to = edge.path("to").asText();
			if (type.startsWith("CALLS") && !from.equals(to)) {
				addSet(callers, to, from);
			} else if ("EXECUTES_SQL".equals(type) && mapperPaths.containsKey(to)) {
				addSet(mapperFiles, from, mapperPaths.get(to));
			}
		}
	}

	private Result apply(List<Finding> findings) throws IOException {
		List<Finding> result = new ArrayList<Finding>();
		Map<String, Integer> unknown = new TreeMap<String, Integer>();
		int sources = 0;
		int methodFilled = 0;
		int typeFilled = 0;
		int layerFilled = 0;
		int common = 0;
		int entryPoints = 0;
		int callerVerbs = 0;
		for (Finding finding : findings) {
			if (!Finding.SOURCE.equals(finding.targetKind())) {
				result.add(finding);
				continue;
			}
			sources++;
			Finding.Builder b = finding.toBuilder();
			b.facts.keySet().removeAll(NAMES);
			List<String> reasons = new ArrayList<String>();
			fill(b, finding, reasons);
			if (!reasons.isEmpty()) {
				b.facts.put(UNKNOWN, reasons);
				for (String reason : reasons) {
					unknown.merge(reason, 1, SUM);
				}
			}
			methodFilled += b.facts.containsKey("methodName") ? 1 : 0;
			typeFilled += b.facts.containsKey("typeName") ? 1 : 0;
			layerFilled += b.facts.containsKey("layer") ? 1 : 0;
			common += Boolean.TRUE.equals(b.facts.get("commonComponent")) ? 1 : 0;
			entryPoints += b.facts.containsKey("httpMethod") ? 1 : 0;
			callerVerbs += b.facts.containsKey("callerHttpMethod") ? 1 : 0;
			result.add(b.build());
		}
		int changedFiles = 0;
		for (Boolean value : changed.values()) {
			changedFiles += value.booleanValue() ? 1 : 0;
		}
		Map<String, Object> summary = new LinkedHashMap<String, Object>();
		summary.put("revisionId", revisionId);
		summary.put("revisionTime", revisionTime);
		summary.put("sourceLatestTime", latestSourceTime());
		summary.put("changedFiles", changedFiles);
		summary.put("sourceFindings", sources);
		summary.put("typeFilled", typeFilled);
		summary.put("methodFilled", methodFilled);
		summary.put("layerFilled", layerFilled);
		summary.put("commonComponent", common);
		summary.put("entryPoint", entryPoints);
		summary.put("callerHttpMethod", callerVerbs);
		summary.put("unknown", unknown);
		return new Result(result, summary);
	}

	private void fill(Finding.Builder b, Finding finding, List<String> reasons) throws IOException {
		String file = finding.file();
		if (file == null || !checksums.containsKey(file)) {
			reasons.add("notAnalyzed");
			return;
		}
		if (changed(file)) {
			reasons.add("sourceChanged");
			return;
		}
		statement(b, finding);
		JsonNode method = finding.line() == null ? null : innermost(methodsByPath.get(file), finding.line());
		JsonNode type = finding.line() == null ? topType(typesByPath.get(file)) : innermost(typesByPath.get(file), finding.line());
		if (type == null) {
			// 클래스가 없는 파일(화면, 설정 따위)이거나 줄이 클래스 밖입니다.
			reasons.add("noType");
			return;
		}
		String fqn = type.path("fqn").asText();
		String id = type.path("symbolId").asText();
		b.facts.put("typeName", fqn);
		if (type.hasNonNull("layer")) {
			b.facts.put("layer", type.path("layer").asText());
			b.facts.put("layerConfidence", type.path("layerConfidence").asText());
		} else {
			reasons.add("noLayer");
		}
		if (graphTruncated) {
			reasons.add("graphTruncated");
		} else if (graphTypes.contains(id)) {
			int count = callers.containsKey(id) ? callers.get(id).size() : 0;
			b.facts.put("callerTypes", count);
			b.facts.put("commonComponent", count >= commonCallers);
		} else {
			reasons.add("notInGraph");
		}
		if (mapperFiles.containsKey(id)) {
			b.facts.put("sqlMappers", limited(new TreeSet<String>(mapperFiles.get(id))));
		}
		Set<String> statements = new TreeSet<String>();
		for (String name : new String[] { fqn, type.path("simpleName").asText() }) {
			if (statementsByType.containsKey(name)) {
				statements.addAll(statementsByType.get(name));
			}
		}
		if (!statements.isEmpty()) {
			b.facts.put("mapperStatements", limited(statements));
		}
		if (method == null) {
			return;
		}
		String signature = method.path("signature").asText();
		int parameters = signature.indexOf('(');
		b.facts.put("methodName", parameters < 0 ? signature : signature.substring(0, parameters));
		b.facts.put("methodStart", method.path("lineStart").asInt());
		b.facts.put("methodEnd", method.path("lineEnd").asInt());
		entryPoint(b, method.path("methodId").asText(), reasons);
	}

	private void entryPoint(Finding.Builder b, String methodId, List<String> reasons) throws IOException {
		JsonNode program = programs.get(methodId);
		if (program == null || !"HTTP".equals(program.path("endpointType").asText())) {
			return;
		}
		String httpMethod = program.path("httpMethod").asText();
		b.facts.put("httpMethod", httpMethod);
		b.facts.put("httpPath", program.path("path").asText());
		List<String> screens = new ArrayList<String>();
		for (JsonNode screen : program.path("screens")) {
			screens.add(screen.asText());
		}
		if (!screens.isEmpty()) {
			b.facts.put("screens", limited(screens));
			String verb = callerVerb(methodId);
			if (verb != null) {
				b.facts.put("callerHttpMethod", verb);
				return;
			}
		}
		// 부르는 화면을 못 찾았거나, 화면이 어떤 메소드로 부르는지 모릅니다.
		reasons.add(screens.isEmpty() ? "noCallerScreen" : "callerVerbUnknown");
	}

	/** 그 진입점을 바로 부르는 화면들의 HTTP 메소드. 모두 적혀 있고 하나로 같을 때만 돌려줍니다. */
	private String callerVerb(String methodId) throws IOException {
		if (verbs.containsKey(methodId)) {
			return verbs.get(methodId);
		}
		Map<String, String> params = new LinkedHashMap<String, String>();
		params.put("methodId", methodId);
		params.put("depth", "1");
		JsonNode impact = knowledge.get(base + "/impact", params);
		Set<String> found = new LinkedHashSet<String>();
		boolean complete = impact.path("screens").size() > 0 && !impact.path("truncated").asBoolean();
		for (JsonNode screen : impact.path("screens")) {
			String verb = null;
			for (JsonNode step : screen.path("chain")) {
				if (step.path("evidence").hasNonNull("verb")) {
					verb = step.path("evidence").path("verb").asText();
					break;
				}
			}
			complete = complete && verb != null;
			if (verb != null) {
				found.add(verb);
			}
		}
		String result = complete && found.size() == 1 ? found.iterator().next() : null;
		verbs.put(methodId, result);
		return result;
	}

	private void statement(Finding.Builder b, Finding finding) {
		List<JsonNode> statements = statementsByPath.get(finding.file());
		if (statements == null || finding.line() == null) {
			return;
		}
		JsonNode chosen = null;
		for (JsonNode statement : statements) {
			int start = statement.path("lineStart").asInt();
			if (start <= finding.line() && (chosen == null || start > chosen.path("lineStart").asInt())) {
				chosen = statement;
			}
		}
		if (chosen != null) {
			b.facts.put("statement", chosen.path("namespace").asText() + "." + chosen.path("statementId").asText());
		}
	}

	private boolean changed(String path) {
		Boolean known = changed.get(path);
		if (known == null) {
			File file = new File(sourceRoot, path);
			try {
				MessageDigest digest = MessageDigest.getInstance("SHA-256");
				known = !file.isFile()
						|| !HexFormat.of().formatHex(digest.digest(Files.readAllBytes(file.toPath()))).equals(checksums.get(path));
			} catch (IOException e) {
				known = Boolean.TRUE;
			} catch (NoSuchAlgorithmException e) {
				throw new IllegalStateException(e);
			}
			changed.put(path, known);
		}
		return known.booleanValue();
	}

	/** 분석한 파일들 가운데 지금 가장 새로 고쳐진 시각(빌드 산출물·로그는 분석 대상이 아니라 빠집니다). */
	private String latestSourceTime() {
		long latest = 0;
		for (String path : checksums.keySet()) {
			latest = Math.max(latest, new File(sourceRoot, path).lastModified());
		}
		return latest == 0 ? null
				: LocalDateTime.ofInstant(Instant.ofEpochMilli(latest), ZoneId.systemDefault()).withNano(0).toString().replace('T', ' ');
	}

	/** 줄을 감싸는 것 가운데 범위가 가장 좁은 것 */
	private static JsonNode innermost(List<JsonNode> items, int line) {
		JsonNode found = null;
		if (items != null) {
			for (JsonNode item : items) {
				int start = item.path("lineStart").asInt();
				int end = item.path("lineEnd").asInt();
				if (start <= line && line <= end
						&& (found == null || end - start < found.path("lineEnd").asInt() - found.path("lineStart").asInt())) {
					found = item;
				}
			}
		}
		return found;
	}

	/** 줄 없는 검출(파일 전체)은 바깥 클래스가 하나일 때만 그 클래스입니다. */
	private static JsonNode topType(List<JsonNode> types) {
		JsonNode found = null;
		int count = 0;
		if (types != null) {
			for (JsonNode type : types) {
				if (!type.hasNonNull("outerSymbolId")) {
					found = type;
					count++;
				}
			}
		}
		return count == 1 ? found : null;
	}

	private static List<String> limited(Collection<String> values) {
		List<String> list = new ArrayList<String>(values);
		return list.size() > LIST_LIMIT ? new ArrayList<String>(list.subList(0, LIST_LIMIT)) : list;
	}

	private static <T> void add(Map<String, List<T>> map, String key, T value) {
		if (!map.containsKey(key)) {
			map.put(key, new ArrayList<T>());
		}
		map.get(key).add(value);
	}

	private static void addSet(Map<String, Set<String>> map, String key, String value) {
		if (!map.containsKey(key)) {
			map.put(key, new LinkedHashSet<String>());
		}
		map.get(key).add(value);
	}

	private static final BiFunction<Integer, Integer, Integer> SUM = new BiFunction<Integer, Integer, Integer>() {
		@Override
		public Integer apply(Integer left, Integer right) {
			return left + right;
		}
	};

}
