package net.dstone.ai.tools.remediation.recipe;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import net.dstone.ai.tools.remediation.Finding;
import net.dstone.ai.tools.remediation.FindingFile;
import net.dstone.ai.tools.remediation.FindingGroups;
import net.dstone.ai.tools.remediation.FindingMembers;

/**
 * <pre>
 * 레시피를 대상 묶음의 검출 위치에 적용합니다. 바뀐 파일만 overlay 폴더에 쓰고 원본(sourceRoot)은 읽기만 합니다.
 *
 * - 대상: 묶음 파일이 있으면 id나 groupKey가 bundle인 묶음의 검출, 없으면 groupKey가 bundle인 검출.
 *   합친 검출은 원래 건(facts.mergedFrom)의 줄마다 한 위치입니다.
 * - overlay에 이미 있는 파일은 그것을 읽어 그 위에 고칩니다. 검출의 줄은 원본 기준이라 LineMap으로 옮깁니다.
 * - sample 모드는 여러 파일에서 고르게 몇 위치만 고칩니다.
 * - 못 고친 곳은 결과의 failedAt에 "파일:줄 (이유)"로 담습니다. 20곳이 넘으면 나머지는 "외 N곳"으로 적습니다.
 * </pre>
 */
public final class RecipeEngine {

	public static final String SAMPLE = "sample";

	public static final String ALL = "all";

	private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

	private static final Pattern PACKAGE = Pattern.compile("(?m)^\\s*package\\s+([\\w.$]+)\\s*;");

	private static final Charset LEGACY = Charset.forName("MS949");

	private static final int FAILED_AT_LIMIT = 20;

	private static final List<String> SCRIPT_LANGUAGES = List.of("javascript", "typescript");

	private RecipeEngine() {
	}

	/** 적용할 때 받는 것. groupFile, libDirs는 없어도 됩니다. */
	public record Request(File recipeFile, File findingsFile, File groupFile, File sourceRoot, File overlayDir, String mode,
			int sampleSize, File outputFile, List<File> libDirs, File baseOverlayDir, List<String> holdMarks,
			Map<String, Object> holdWhere) {
	}

	/**
	 * <pre>
	 * 목록 전체는 outputFile에 쓰고, 돌려주는 값에는 건수, 못 고친 곳(failedAt), 바뀐 파일만 담습니다.
	 * </pre>
	 */
	public static Map<String, Object> run(Request request) throws IOException {
		if (!SAMPLE.equals(request.mode()) && !ALL.equals(request.mode())) {
			throw new IllegalArgumentException("mode는 sample 또는 all입니다: " + request.mode());
		}
		Path source = request.sourceRoot().getCanonicalFile().toPath();
		Path overlay = request.overlayDir().getCanonicalFile().toPath();
		if (source.startsWith(overlay)) {
			throw new IllegalArgumentException("overlayDir은 원본과 다른 폴더여야 합니다: " + overlay);
		}
		List<Recipe> recipes = Recipe.load(request.recipeFile());
		List<File> jars = jars(request.libDirs());
		List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
		Set<String> changed = new LinkedHashSet<String>();
		List<Map<String, Object>> summaries = new ArrayList<Map<String, Object>>();
		List<String> unsupported = new ArrayList<String>();
		for (Recipe recipe : recipes) {
			// 언어 부품이 없는 레시피는 적용하지 않고 이름만 남깁니다(실패로 치면 다른 묶음까지 멈춥니다).
			boolean java = "java".equals(recipe.language());
			if (!java && !SCRIPT_LANGUAGES.contains(recipe.language())) {
				unsupported.add(recipe.id() + ":" + recipe.language());
				continue;
			}
			String held = held(recipe, request);
			List<Map<String, Object>> mine;
			if (held != null) {
				mine = hold(recipe, request, held);
			} else {
				LanguagePart part = java ? javaPart(recipe, request, source, overlay, jars) : new ScriptPart(recipe);
				mine = apply(recipe, part, request, source, overlay, changed);
			}
			items.addAll(mine);
			Map<String, Object> summary = summary(recipe, mine);
			if (held != null) {
				summary.put("held", Boolean.TRUE);
				summary.put("heldReason", held);
			}
			summaries.add(summary);
		}

		Map<String, Object> result = new LinkedHashMap<String, Object>();
		if (summaries.size() == 1) {
			result.putAll(summaries.get(0));
		} else {
			Map<String, Object> total = summary(null, items);
			result.putAll(total);
			result.put("recipes", summaries);
		}
		if (summaries.isEmpty()) {
			result.putAll(summary(null, items));
		}
		result.put("noRecipe", Boolean.valueOf(summaries.isEmpty()));
		result.put("recipeFailed", Boolean.FALSE);
		result.put("unsupported", unsupported);
		result.put("mode", request.mode());
		result.put("changedFiles", new ArrayList<String>(changed));
		result.put("outputFile", request.outputFile().getPath());

		Map<String, Object> document = new LinkedHashMap<String, Object>(result);
		document.put("items", items);
		Files.createDirectories(request.outputFile().getAbsoluteFile().getParentFile().toPath());
		Files.writeString(request.outputFile().toPath(), MAPPER.writeValueAsString(document), StandardCharsets.UTF_8);
		return result;
	}

	private static LanguagePart javaPart(Recipe recipe, Request request, Path source, Path overlay, List<File> jars)
			throws IOException {
		// 고친 파일의 선언이 먼저 보이도록 overlay를 앞에 둡니다.
		List<File> roots = new ArrayList<File>(sourceRoots(overlay, null));
		if (request.baseOverlayDir() != null) {
			roots.addAll(sourceRoots(request.baseOverlayDir().getCanonicalFile().toPath(), null));
		}
		roots.addAll(sourceRoots(source, overlay));
		return new JavaPart(recipe, roots, jars);
	}

	/** 적용하지 않기로 한 레시피면 그 이유를, 아니면 null을 돌려줍니다. */
	private static String held(Recipe recipe, Request request) throws IOException {
		if (request.holdMarks() != null && recipe.mark() != null && request.holdMarks().contains(recipe.mark())) {
			return recipe.mark();
		}
		if (request.holdWhere() == null || request.groupFile() == null) {
			return null;
		}
		for (JsonNode group : MAPPER.readTree(request.groupFile()).path("groups")) {
			if (!recipe.bundle().equals(group.path("id").asText()) && !recipe.bundle().equals(group.path("groupKey").asText())) {
				continue;
			}
			for (Map.Entry<String, Object> entry : request.holdWhere().entrySet()) {
				if (String.valueOf(entry.getValue()).equals(group.path(entry.getKey()).asText(""))) {
					return entry.getKey();
				}
			}
		}
		return null;
	}

	/** 대상 위치를 모두 '건너뜀'으로 적습니다. */
	private static List<Map<String, Object>> hold(Recipe recipe, Request request, String reason) throws IOException {
		List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
		for (List<Target> targets : targets(recipe, request).values()) {
			for (Target target : targets) {
				Map<String, Object> item = new LinkedHashMap<String, Object>();
				item.put("recipeId", recipe.id());
				item.put("id", target.id);
				item.put("file", target.file);
				item.put("line", target.line);
				item.put("result", LanguagePart.SKIPPED);
				item.put("reason", reason);
				items.add(item);
			}
		}
		return items;
	}

	private static Map<String, Object> summary(Recipe recipe, List<Map<String, Object>> items) {
		int fixed = 0;
		int skipped = 0;
		int failed = 0;
		Map<String, Integer> reasons = new TreeMap<String, Integer>();
		List<String> failedAt = new ArrayList<String>();
		for (Map<String, Object> item : items) {
			if (LanguagePart.FIXED.equals(item.get("result"))) {
				fixed++;
				continue;
			}
			if (LanguagePart.SKIPPED.equals(item.get("result"))) {
				skipped++;
				continue;
			}
			failed++;
			String reason = String.valueOf(item.get("reason"));
			Integer count = reasons.get(reason);
			reasons.put(reason, count == null ? 1 : count + 1);
			if (failedAt.size() < FAILED_AT_LIMIT) {
				Object line = item.get("line");
				String place = line == null ? String.valueOf(item.get("file")) : item.get("file") + ":" + line;
				failedAt.add(place + " (" + reason + ")");
			}
		}
		if (failed > FAILED_AT_LIMIT) {
			failedAt.add("외 " + (failed - FAILED_AT_LIMIT) + "곳");
		}
		Map<String, Object> summary = new LinkedHashMap<String, Object>();
		if (recipe != null) {
			summary.put("recipeId", recipe.id());
			if (recipe.mark() != null) {
				summary.put("mark", recipe.mark());
			}
		}
		summary.put("fixed", fixed);
		summary.put("skipped", skipped);
		summary.put("failed", failed);
		summary.put("failedByReason", reasons);
		summary.put("failedAt", failedAt);
		return summary;
	}

	private static List<Map<String, Object>> apply(Recipe recipe, LanguagePart part, Request request, Path source, Path overlay,
			Set<String> changed) throws IOException {
		Map<String, List<Target>> byFile = targets(recipe, request);
		if (SAMPLE.equals(request.mode())) {
			List<Target> picked = FindingGroups.spread(new ArrayList<List<Target>>(byFile.values()), request.sampleSize());
			byFile = new TreeMap<String, List<Target>>();
			for (Target target : picked) {
				if (!byFile.containsKey(target.file)) {
					byFile.put(target.file, new ArrayList<Target>());
				}
				byFile.get(target.file).add(target);
			}
		}
		List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
		for (Map.Entry<String, List<Target>> entry : byFile.entrySet()) {
			Path base = request.baseOverlayDir() == null ? null : request.baseOverlayDir().getCanonicalFile().toPath();
			List<LanguagePart.Outcome> outcomes = file(part, entry.getKey(), entry.getValue(), source, base, overlay, changed);
			for (int i = 0; i < entry.getValue().size(); i++) {
				Target target = entry.getValue().get(i);
				Map<String, Object> item = new LinkedHashMap<String, Object>();
				item.put("recipeId", recipe.id());
				item.put("id", target.id);
				item.put("file", target.file);
				item.put("line", target.line);
				item.put("result", outcomes.get(i).result());
				if (outcomes.get(i).reason() != null) {
					item.put("reason", outcomes.get(i).reason());
				}
				items.add(item);
			}
		}
		return items;
	}

	/** 파일 하나를 한 번 읽고, 바뀌었으면 한 번 씁니다. */
	private static List<LanguagePart.Outcome> file(LanguagePart part, String name, List<Target> targets, Path source, Path base,
			Path overlay, Set<String> changed) throws IOException {
		Path original = source.resolve(name).normalize();
		Path copy = overlay.resolve(name).normalize();
		String problem = null;
		if (!original.startsWith(source) || !copy.startsWith(overlay)) {
			problem = "outsideRoot";
		} else if (!part.accepts(name)) {
			problem = "otherLanguage";
		} else if (!Files.isRegularFile(original) || !original.toRealPath().startsWith(source)) {
			problem = "fileMissing";
		}
		Text before = null;
		Text current = null;
		if (problem == null) {
			before = Text.read(original);
			Path earlier = base == null ? null : base.resolve(name).normalize();
			if (Files.isRegularFile(copy)) {
				current = Text.read(copy);
			} else {
				current = earlier != null && earlier.startsWith(base) && Files.isRegularFile(earlier) ? Text.read(earlier) : before;
			}
			if (before == null || current == null) {
				problem = "encoding";
			}
		}
		List<LanguagePart.Outcome> outcomes = new ArrayList<LanguagePart.Outcome>();
		if (problem != null) {
			for (int i = 0; i < targets.size(); i++) {
				outcomes.add(new LanguagePart.Outcome(LanguagePart.FAILED, problem));
			}
			return outcomes;
		}
		LineMap map = current == before ? null : LineMap.of(before.content, current.content);
		List<LanguagePart.Position> positions = new ArrayList<LanguagePart.Position>();
		List<Integer> placed = new ArrayList<Integer>();
		for (int i = 0; i < targets.size(); i++) {
			Target target = targets.get(i);
			outcomes.add(new LanguagePart.Outcome(LanguagePart.FAILED, "noLine"));
			if (target.line == null) {
				continue;
			}
			int[] range = { target.line, target.endLine };
			if (map != null) {
				range = map.range(target.line, target.endLine);
			}
			positions.add(new LanguagePart.Position(range[0], range[1], target.facts));
			placed.add(i);
		}
		if (positions.isEmpty()) {
			return outcomes;
		}
		LanguagePart.Applied applied = part.apply(current.content, positions);
		for (int i = 0; i < placed.size(); i++) {
			outcomes.set(placed.get(i), applied.outcomes().get(i));
		}
		if (!applied.content().equals(current.content)) {
			Files.createDirectories(copy.getParent());
			current.write(copy, applied.content());
			changed.add(name);
		}
		return outcomes;
	}

	/** 파일 → 위치 목록. 파일 이름 순, 파일 안에서는 줄 순이라 늘 같습니다. */
	private static Map<String, List<Target>> targets(Recipe recipe, Request request) throws IOException {
		Set<String> ids = request.groupFile() == null ? null : groupIds(request.groupFile(), recipe.bundle());
		Map<String, List<Target>> byFile = new TreeMap<String, List<Target>>();
		try (FindingFile.Reader reader = FindingFile.reader(request.findingsFile())) {
			for (Finding finding = reader.next(); finding != null; finding = reader.next()) {
				boolean mine = ids == null ? recipe.bundle().equals(finding.groupKey()) : ids.contains(finding.id());
				if (!mine || !Finding.SOURCE.equals(finding.targetKind()) || finding.file() == null) {
					continue;
				}
				if (!byFile.containsKey(finding.file())) {
					byFile.put(finding.file(), new ArrayList<Target>());
				}
				for (Map<String, Object> member : FindingMembers.of(finding)) {
					Object line = member.get("line");
					Integer start = line instanceof Number ? Integer.valueOf(((Number) line).intValue()) : null;
					int end = start == null ? 0 : start.intValue();
					if (start != null && start.equals(finding.line()) && finding.endLine() != null) {
						end = Math.max(end, finding.endLine());
					}
					byFile.get(finding.file())
							.add(new Target(String.valueOf(member.get("id")), finding.file(), start, end, finding.facts()));
				}
			}
		}
		for (List<Target> list : byFile.values()) {
			Collections.sort(list);
		}
		return byFile;
	}

	private static Set<String> groupIds(File groupFile, String bundle) throws IOException {
		JsonNode groups = MAPPER.readTree(groupFile).path("groups");
		for (JsonNode group : groups) {
			if (bundle.equals(group.path("id").asText()) || bundle.equals(group.path("groupKey").asText())) {
				Set<String> ids = new HashSet<String>();
				for (JsonNode id : group.path("ids")) {
					ids.add(id.asText());
				}
				return ids;
			}
		}
		throw new IllegalArgumentException("묶음 파일에 없는 묶음입니다: " + bundle);
	}

	/** 폴더마다 Java 파일 하나의 package 선언을 보고 소스 루트를 찾습니다. */
	private static List<File> sourceRoots(Path folder, Path exclude) throws IOException {
		Set<String> roots = new LinkedHashSet<String>();
		if (!Files.isDirectory(folder)) {
			return new ArrayList<File>();
		}
		Set<Path> seen = new HashSet<Path>();
		Files.walkFileTree(folder, new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attributes) {
				return dir.equals(exclude) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
				if (!file.toString().endsWith(".java") || !seen.add(file.getParent())) {
					return FileVisitResult.CONTINUE;
				}
				Text text = Text.read(file);
				Path root = file.getParent();
				Matcher matcher = text == null ? null : PACKAGE.matcher(text.content);
				if (matcher != null && matcher.find()) {
					Path packagePath = Path.of(matcher.group(1).replace('.', '/'));
					if (!root.endsWith(packagePath)) {
						return FileVisitResult.CONTINUE;
					}
					for (int i = 0; i < packagePath.getNameCount(); i++) {
						root = root.getParent();
					}
				}
				roots.add(root.toString());
				return FileVisitResult.CONTINUE;
			}
		});
		List<String> sorted = new ArrayList<String>(roots);
		Collections.sort(sorted);
		List<File> result = new ArrayList<File>();
		for (String root : sorted) {
			result.add(new File(root));
		}
		return result;
	}

	private static List<File> jars(List<File> folders) throws IOException {
		List<File> jars = new ArrayList<File>();
		if (folders == null) {
			return jars;
		}
		for (File folder : folders) {
			if (!folder.isDirectory()) {
				throw new IllegalArgumentException("라이브러리 폴더가 없습니다: " + folder);
			}
			File[] files = folder.listFiles();
			List<File> sorted = new ArrayList<File>();
			Collections.addAll(sorted, files);
			Collections.sort(sorted);
			for (File file : sorted) {
				if (file.isFile() && file.getName().endsWith(".jar")) {
					jars.add(file);
				}
			}
		}
		return jars;
	}

	/** 파일의 글자와 인코딩. 읽은 인코딩 그대로 다시 씁니다. */
	private static final class Text {
		private final String content;
		private final Charset charset;
		private final boolean bom;

		private Text(String content, Charset charset, boolean bom) {
			this.content = content;
			this.charset = charset;
			this.bom = bom;
		}

		/** UTF-8도 MS949도 아니면 null */
		private static Text read(Path path) throws IOException {
			byte[] bytes = Files.readAllBytes(path);
			for (Charset charset : new Charset[] { StandardCharsets.UTF_8, LEGACY }) {
				try {
					String content = charset.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
					boolean bom = content.startsWith("\uFEFF");
					return new Text(bom ? content.substring(1) : content, charset, bom);
				} catch (CharacterCodingException e) {
					continue;
				}
			}
			return null;
		}

		private void write(Path path, String newContent) throws IOException {
			Files.write(path, ((bom ? "\uFEFF" : "") + newContent).getBytes(charset));
		}
	}

	private static final class Target implements Comparable<Target> {
		private final String id;
		private final String file;
		private final Integer line;
		private final int endLine;
		private final Map<String, Object> facts;

		private Target(String id, String file, Integer line, int endLine, Map<String, Object> facts) {
			this.id = id;
			this.file = file;
			this.line = line;
			this.endLine = endLine;
			this.facts = facts;
		}

		@Override
		public int compareTo(Target other) {
			int order = Integer.compare(line == null ? 0 : line.intValue(), other.line == null ? 0 : other.line.intValue());
			return order != 0 ? order : id.compareTo(other.id);
		}
	}

}
