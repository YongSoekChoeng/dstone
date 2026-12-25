package net.dstone.ai.tools.remediation.recipe;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.Range;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.comments.Comment;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.ArrayAccessExpr;
import com.github.javaparser.ast.expr.AssignExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.CastExpr;
import com.github.javaparser.ast.expr.ConditionalExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.InstanceOfExpr;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.MethodReferenceExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.SimpleName;
import com.github.javaparser.ast.expr.UnaryExpr;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.metamodel.PropertyMetaModel;
import com.github.javaparser.resolution.TypeSolver;
import com.github.javaparser.resolution.types.ResolvedReferenceType;
import com.github.javaparser.resolution.types.ResolvedType;
import com.github.javaparser.symbolsolver.JavaSymbolSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.CombinedTypeSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.JarTypeSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.JavaParserTypeSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.ReflectionTypeSolver;

/**
 * <pre>
 * Java 소스에 레시피를 적용합니다.
 *
 * find 모양을 식·문장·어노테이션·멤버로 읽어, 빈칸($이름)은 아무것이나 받는 자리로 두고 구조가 같은 곳을 찾습니다.
 * 고칠 때는 찾은 곳의 글자 범위만 replace 글자로 바꿔 끼웁니다. 빈칸에는 원본 글자를 그대로 넣으므로
 * 나머지 줄·공백·주석은 한 글자도 바뀌지 않습니다. 억지로 고치지 않고, 확실하지 않으면 이유를 적어 남깁니다.
 *
 *   alreadyFixed        이미 고쳐진 모양
 *   noMatch             줄 범위에 모양과 조건이 맞는 곳이 없음
 *   typeUnresolved      타입 조건이 있는데 타입을 알아내지 못함
 *   factMissing         채울 facts 값이 없음
 *   factInvalid         facts 값이 이름 모양이 아님
 *   commentInside       바꾸면 주석이 사라짐
 *   importConflict      같은 짧은 이름의 다른 import가 있음
 *   parseError          파일을 읽지 못함
 *   resultUnparsable    바꾼 결과가 Java가 아님(파일 전체를 되돌림)
 * </pre>
 */
public final class JavaPart implements LanguagePart {

	private static final Pattern NAME_VALUE = Pattern.compile("[A-Za-z0-9_$.]+");

	private final Recipe recipe;

	private final JavaParser parser;

	private final JavaParser plain = new JavaParser(configuration());

	private final Node find;

	private final Node replacement;

	private final List<Node> skipShapes = new ArrayList<Node>();

	public JavaPart(Recipe recipe, List<File> sourceRoots, List<File> jars) throws IOException {
		this.recipe = recipe;
		CombinedTypeSolver solver = new CombinedTypeSolver();
		// JDK 타입만 reflection으로 봅니다. 엔진이 가진 라이브러리가 대상 앱의 타입으로 섞이지 않습니다.
		solver.add(new ReflectionTypeSolver());
		for (File root : sourceRoots) {
			solver.add(new JavaParserTypeSolver(root.toPath(), configuration()));
		}
		for (File jar : jars) {
			solver.add(new JarTypeSolver(jar.toPath()));
		}
		this.parser = new JavaParser(configuration().setSymbolResolver(new JavaSymbolSolver((TypeSolver) solver)));
		this.find = pattern(recipe.find(), "find");
		this.replacement = pattern(recipe.replace(), "replace");
		for (String shape : recipe.skipWhen()) {
			skipShapes.add(pattern(shape, "skipWhen"));
		}
		check();
	}

	private static ParserConfiguration configuration() {
		return new ParserConfiguration().setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21);
	}

	/** 식 → 문장 → 어노테이션 → 멤버 순으로, 읽히는 모양으로 읽습니다. */
	private Node pattern(String code, String name) {
		List<ParseResult<? extends Node>> tries = new ArrayList<ParseResult<? extends Node>>();
		tries.add(plain.parseExpression(code));
		tries.add(plain.parseStatement(code));
		tries.add(plain.parseAnnotation(code));
		tries.add(plain.parseBodyDeclaration(code));
		for (ParseResult<? extends Node> result : tries) {
			if (result.isSuccessful() && result.getResult().isPresent()) {
				return result.getResult().get();
			}
		}
		throw new IllegalArgumentException("레시피의 " + name + " 모양을 Java로 읽지 못했습니다: " + code);
	}

	/** replace의 빈칸은 find나 facts 조건에서 채워져야 합니다. */
	private void check() {
		Set<String> found = holes(find);
		for (Recipe.Condition condition : recipe.where()) {
			if (condition.type() != null && !found.contains("$" + condition.hole())) {
				throw new IllegalArgumentException("타입 조건의 빈칸이 find에 없습니다: " + condition.hole());
			}
		}
		Set<String> known = new LinkedHashSet<String>(found);
		for (Recipe.Condition condition : recipe.where()) {
			if (condition.fact() != null) {
				known.add("$" + condition.hole());
			}
		}
		for (String hole : holes(replacement)) {
			if (!known.contains(hole)) {
				throw new IllegalArgumentException("replace의 빈칸을 채울 곳이 없습니다: " + hole);
			}
		}
	}

	private static Set<String> holes(Node node) {
		Set<String> holes = new LinkedHashSet<String>();
		for (Node each : all(node)) {
			if (each instanceof SimpleName && ((SimpleName) each).getIdentifier().startsWith("$")) {
				holes.add(((SimpleName) each).getIdentifier());
			}
		}
		return holes;
	}

	private static List<Node> all(Node root) {
		List<Node> nodes = new ArrayList<Node>();
		nodes.add(root);
		for (int i = 0; i < nodes.size(); i++) {
			nodes.addAll(nodes.get(i).getChildNodes());
		}
		return nodes;
	}

	@Override
	public boolean accepts(String fileName) {
		return fileName.endsWith(".java");
	}

	@Override
	public Applied apply(String content, List<Position> positions) {
		Outcome[] outcomes = new Outcome[positions.size()];
		ParseResult<CompilationUnit> parsed = parser.parse(content);
		if (!parsed.isSuccessful() || !parsed.getResult().isPresent()) {
			return all(content, outcomes, new Outcome(FAILED, "parseError"));
		}
		CompilationUnit unit = parsed.getResult().get();
		Source source = new Source(content);

		List<Match> candidates = new ArrayList<Match>();
		List<Node> fixedShapes = new ArrayList<Node>();
		List<Node> skipped = new ArrayList<Node>();
		for (Node node : all(unit)) {
			if (!node.getRange().isPresent()) {
				continue;
			}
			Map<String, Node> bound = new LinkedHashMap<String, Node>();
			if (matches(find, node, bound)) {
				candidates.add(new Match(node, bound));
			}
			// replace가 빈칸 하나뿐이면 아무 곳이나 맞으므로 이미 고쳐진 모양으로 보지 않습니다.
			if (!isHole(replacement) && matches(replacement, node, new LinkedHashMap<String, Node>())) {
				fixedShapes.add(node);
			}
			for (Node shape : skipShapes) {
				if (matches(shape, node, new LinkedHashMap<String, Node>())) {
					skipped.add(node);
				}
			}
		}

		Map<Node, Match> chosen = new IdentityHashMap<Node, Match>();
		for (int i = 0; i < positions.size(); i++) {
			Position position = positions.get(i);
			List<Match> mine = new ArrayList<Match>();
			String reason = null;
			boolean already = false;
			for (Match match : candidates) {
				if (!touches(match.node, position)) {
					continue;
				}
				if (inside(match.node, fixedShapes) || overlaps(match.node, skipped)) {
					already = true;
					continue;
				}
				String problem = condition(match);
				if (problem == null) {
					String[] filled = facts(position);
					if (filled[0] == null) {
						if (match.facts == null) {
							match.facts = factValues(position);
						}
						if (lostComment(match)) {
							reason = "commentInside";
						} else {
							mine.add(match);
						}
					} else {
						reason = filled[0];
					}
				} else if (!"noMatch".equals(problem)) {
					reason = problem;
				}
			}
			if (!mine.isEmpty()) {
				for (Match match : mine) {
					chosen.put(match.node, match);
				}
				outcomes[i] = new Outcome(FIXED, null);
			} else if (reason != null) {
				outcomes[i] = new Outcome(FAILED, reason);
			} else {
				for (Node node : fixedShapes) {
					already = already || touches(node, position);
				}
				for (Node node : skipped) {
					already = already || touches(node, position);
				}
				outcomes[i] = already ? new Outcome(SKIPPED, "alreadyFixed") : new Outcome(FAILED, "noMatch");
			}
		}
		if (chosen.isEmpty()) {
			return new Applied(content, list(outcomes));
		}

		List<String> imports = new ArrayList<String>();
		for (String name : recipe.imports()) {
			Boolean needed = needsImport(unit, name);
			if (needed == null) {
				return fail(content, outcomes, "importConflict");
			}
			if (needed.booleanValue()) {
				imports.add(name);
			}
		}
		String result = rewrite(source, 0, content.length(), new ArrayList<Match>(chosen.values()), null);
		result = addImports(result, imports);
		if (!plain.parse(result).isSuccessful()) {
			return fail(content, outcomes, "resultUnparsable");
		}
		return new Applied(result, list(outcomes));
	}

	private static Applied all(String content, Outcome[] outcomes, Outcome outcome) {
		for (int i = 0; i < outcomes.length; i++) {
			outcomes[i] = outcome;
		}
		return new Applied(content, list(outcomes));
	}

	/** 파일을 바꾸지 못하게 됐을 때, 고치려던 위치를 모두 실패로 바꿉니다. */
	private static Applied fail(String content, Outcome[] outcomes, String reason) {
		for (int i = 0; i < outcomes.length; i++) {
			if (FIXED.equals(outcomes[i].result())) {
				outcomes[i] = new Outcome(FAILED, reason);
			}
		}
		return new Applied(content, list(outcomes));
	}

	private static List<Outcome> list(Outcome[] outcomes) {
		List<Outcome> list = new ArrayList<Outcome>();
		Collections.addAll(list, outcomes);
		return list;
	}

	// ---- 맞추기 ----

	private static boolean isHole(Node node) {
		if (node instanceof NameExpr) {
			return ((NameExpr) node).getNameAsString().startsWith("$");
		}
		if (node instanceof SimpleName) {
			return ((SimpleName) node).getIdentifier().startsWith("$");
		}
		if (node instanceof ClassOrInterfaceType) {
			ClassOrInterfaceType type = (ClassOrInterfaceType) node;
			return type.getNameAsString().startsWith("$") && !type.getScope().isPresent() && !type.getTypeArguments().isPresent();
		}
		return false;
	}

	private static String holeName(Node node) {
		if (node instanceof NameExpr) {
			return ((NameExpr) node).getNameAsString();
		}
		return node instanceof SimpleName ? ((SimpleName) node).getIdentifier() : ((ClassOrInterfaceType) node).getNameAsString();
	}

	/** 모양(pattern)과 노드의 구조가 같은지 보고, 빈칸에 걸린 노드를 bound에 담습니다. 주석은 보지 않습니다. */
	private static boolean matches(Node pattern, Node node, Map<String, Node> bound) {
		if (isHole(pattern)) {
			boolean fits = pattern instanceof NameExpr ? node instanceof Expression : pattern.getClass() == node.getClass();
			if (!fits) {
				return false;
			}
			Node old = bound.get(holeName(pattern));
			if (old == null) {
				bound.put(holeName(pattern), node);
				return true;
			}
			return old.toString().equals(node.toString());
		}
		if (pattern.getClass() != node.getClass()) {
			return false;
		}
		for (PropertyMetaModel property : pattern.getMetaModel().getAllPropertyMetaModels()) {
			if ("comment".equals(property.getName())) {
				continue;
			}
			Object left = unwrap(property.getValue(pattern));
			Object right = unwrap(property.getValue(node));
			if (left == null || right == null) {
				if (left != right) {
					return false;
				}
			} else if (left instanceof NodeList) {
				NodeList<?> lefts = (NodeList<?>) left;
				NodeList<?> rights = (NodeList<?>) right;
				if (lefts.size() != rights.size()) {
					return false;
				}
				for (int i = 0; i < lefts.size(); i++) {
					if (!matches(lefts.get(i), rights.get(i), bound)) {
						return false;
					}
				}
			} else if (left instanceof Node) {
				if (!matches((Node) left, (Node) right, bound)) {
					return false;
				}
			} else if (!left.equals(right)) {
				return false;
			}
		}
		return true;
	}

	private static Object unwrap(Object value) {
		return value instanceof Optional ? ((Optional<?>) value).orElse(null) : value;
	}

	private static boolean touches(Node node, Position position) {
		Range range = node.getRange().get();
		return range.begin.line <= position.endLine() && range.end.line >= position.line();
	}

	/** node가 목록의 어느 노드 자신이거나 그 안에 있습니다. */
	private static boolean inside(Node node, List<Node> others) {
		for (Node other : others) {
			if (other.getRange().get().contains(node.getRange().get())) {
				return true;
			}
		}
		return false;
	}

	private static boolean overlaps(Node node, List<Node> others) {
		for (Node other : others) {
			if (other.getRange().get().contains(node.getRange().get()) || node.getRange().get().contains(other.getRange().get())) {
				return true;
			}
		}
		return false;
	}

	/** 맞으면 null, 조건이 다르면 noMatch, 타입을 모르면 typeUnresolved */
	private String condition(Match match) {
		for (Recipe.Condition condition : recipe.where()) {
			if (condition.method() != null && !enclosing(match.node, condition.method(), null, null)) {
				return "noMatch";
			}
			if (condition.className() != null && !enclosing(match.node, null, condition.className(), null)) {
				return "noMatch";
			}
			if (condition.annotation() != null && !enclosing(match.node, null, null, condition.annotation())) {
				return "noMatch";
			}
		}
		for (Recipe.Condition condition : recipe.where()) {
			if (condition.type() == null) {
				continue;
			}
			Node bound = match.bound.get("$" + condition.hole());
			if (!(bound instanceof Expression)) {
				return "typeUnresolved";
			}
			try {
				if (!isType(((Expression) bound).calculateResolvedType(), condition.type())) {
					return "noMatch";
				}
			} catch (RuntimeException e) {
				return "typeUnresolved";
			} catch (StackOverflowError e) {
				return "typeUnresolved";
			}
		}
		return null;
	}

	private static boolean isType(ResolvedType type, String wanted) {
		if (!type.isReferenceType()) {
			return type.describe().equals(wanted);
		}
		ResolvedReferenceType reference = type.asReferenceType();
		if (reference.getQualifiedName().equals(wanted)) {
			return true;
		}
		for (ResolvedReferenceType ancestor : reference.getAllAncestors()) {
			if (ancestor.getQualifiedName().equals(wanted)) {
				return true;
			}
		}
		return false;
	}

	private static boolean enclosing(Node node, String method, String className, String annotation) {
		for (Node each = node; each != null; each = each.getParentNode().orElse(null)) {
			if (method != null && each instanceof MethodDeclaration) {
				return ((MethodDeclaration) each).getNameAsString().equals(method);
			}
			if (className != null && each instanceof TypeDeclaration) {
				TypeDeclaration<?> type = (TypeDeclaration<?>) each;
				if (type.getNameAsString().equals(className)
						|| className.equals(type.getFullyQualifiedName().orElse(null))) {
					return true;
				}
			}
			if (annotation != null && (each instanceof MethodDeclaration || each instanceof TypeDeclaration)) {
				NodeList<AnnotationExpr> annotations = each instanceof MethodDeclaration
						? ((MethodDeclaration) each).getAnnotations()
						: ((TypeDeclaration<?>) each).getAnnotations();
				for (AnnotationExpr found : annotations) {
					if (found.getName().getIdentifier().equals(annotation) || found.getNameAsString().equals(annotation)) {
						return true;
					}
				}
			}
		}
		return false;
	}

	/** {문제 이름 또는 null} */
	private String[] facts(Position position) {
		for (Recipe.Condition condition : recipe.where()) {
			if (condition.fact() == null) {
				continue;
			}
			String value = factValue(position, condition.fact());
			if (value == null) {
				return new String[] { "factMissing" };
			}
			if (!NAME_VALUE.matcher(value).matches()) {
				return new String[] { "factInvalid" };
			}
		}
		return new String[] { null };
	}

	private Map<String, String> factValues(Position position) {
		Map<String, String> values = new LinkedHashMap<String, String>();
		for (Recipe.Condition condition : recipe.where()) {
			if (condition.fact() != null) {
				values.put("$" + condition.hole(), factValue(position, condition.fact()));
			}
		}
		return values;
	}

	private static String factValue(Position position, String name) {
		Object value = position.facts() == null ? null : position.facts().get(name);
		if (value instanceof List && ((List<?>) value).size() == 1) {
			value = ((List<?>) value).get(0);
		}
		return value == null || String.valueOf(value).isBlank() ? null : String.valueOf(value);
	}

	/** 빈칸으로 옮겨지지 않는 주석이 바꿀 범위에 있으면, 바꿀 때 사라집니다. */
	private boolean lostComment(Match match) {
		Set<String> kept = holes(replacement);
		for (Comment comment : match.node.getAllContainedComments()) {
			boolean moved = false;
			for (Map.Entry<String, Node> entry : match.bound.entrySet()) {
				moved = moved || (kept.contains(entry.getKey())
						&& entry.getValue().getRange().get().contains(comment.getRange().get()));
			}
			if (!moved) {
				return true;
			}
		}
		return false;
	}

	// ---- 바꿔 끼우기 ----

	/** content의 begin~end 글자를, 그 안의 가장 바깥 match들을 바꾼 것으로 돌려줍니다. */
	private String rewrite(Source source, int begin, int end, List<Match> matches, Match self) {
		List<Match> within = new ArrayList<Match>();
		for (Match match : matches) {
			if (match != self && source.begin(match.node) >= begin && source.end(match.node) <= end) {
				within.add(match);
			}
		}
		Collections.sort(within, new Comparator<Match>() {
			@Override
			public int compare(Match left, Match right) {
				int order = Integer.compare(source.begin(left.node), source.begin(right.node));
				return order != 0 ? order : Integer.compare(source.end(right.node), source.end(left.node));
			}
		});
		StringBuilder out = new StringBuilder();
		int at = begin;
		for (Match match : within) {
			if (source.begin(match.node) < at) {
				continue;
			}
			out.append(source.content, at, source.begin(match.node));
			out.append(render(source, match, matches));
			at = source.end(match.node);
		}
		out.append(source.content, at, end);
		return out.toString();
	}

	private String render(Source source, Match match, List<Match> matches) {
		String template = recipe.replace().strip();
		Source shape = new Source(recipe.replace());
		List<Node> holes = new ArrayList<Node>();
		for (Node node : all(replacement)) {
			// NameExpr 안의 SimpleName처럼 겹치는 것은 안쪽(SimpleName) 하나만 셉니다.
			if (node instanceof SimpleName && ((SimpleName) node).getIdentifier().startsWith("$")) {
				holes.add(node);
			}
		}
		Collections.sort(holes, new Comparator<Node>() {
			@Override
			public int compare(Node left, Node right) {
				return Integer.compare(shape.begin(right), shape.begin(left));
			}
		});
		StringBuilder out = new StringBuilder(recipe.replace());
		for (Node hole : holes) {
			String name = ((SimpleName) hole).getIdentifier();
			String text = match.facts.get(name);
			if (text == null) {
				Node bound = match.bound.get(name);
				text = rewrite(source, source.begin(bound), source.end(bound), matches, match);
				Node owner = hole.getParentNode().orElse(null);
				if (owner instanceof NameExpr && weak(bound) && tight(owner)) {
					text = "(" + text + ")";
				}
			}
			out.replace(shape.begin(hole), shape.end(hole), text);
		}
		template = out.toString().strip();
		if (weak(replacement) && tight(match.node)) {
			template = "(" + template + ")";
		}
		return template;
	}

	/** 다른 식 안에 그대로 넣으면 계산 순서가 달라질 수 있는 식 */
	private static boolean weak(Node node) {
		return node instanceof BinaryExpr || node instanceof ConditionalExpr || node instanceof AssignExpr
				|| node instanceof CastExpr || node instanceof UnaryExpr || node instanceof LambdaExpr
				|| node instanceof InstanceOfExpr;
	}

	/** 이 자리는 약한 식을 괄호 없이 두면 안 됩니다. 인자·대입·return 같은 자리는 괜찮습니다. */
	private static boolean tight(Node node) {
		Node parent = node.getParentNode().orElse(null);
		if (parent instanceof BinaryExpr || parent instanceof UnaryExpr || parent instanceof CastExpr
				|| parent instanceof InstanceOfExpr) {
			return true;
		}
		if (parent instanceof ConditionalExpr) {
			return ((ConditionalExpr) parent).getCondition() == node || node instanceof ConditionalExpr;
		}
		if (parent instanceof MethodCallExpr) {
			return ((MethodCallExpr) parent).getScope().orElse(null) == node;
		}
		if (parent instanceof FieldAccessExpr) {
			return ((FieldAccessExpr) parent).getScope() == node;
		}
		if (parent instanceof MethodReferenceExpr) {
			return true;
		}
		return parent instanceof ArrayAccessExpr && ((ArrayAccessExpr) parent).getName() == node;
	}

	// ---- import ----

	/** 더해야 하면 true, 이미 있거나 필요 없으면 false, 같은 짧은 이름의 다른 import가 있으면 null */
	private static Boolean needsImport(CompilationUnit unit, String name) {
		boolean isStatic = name.startsWith("static ");
		String full = isStatic ? name.substring(7).trim() : name;
		boolean star = full.endsWith(".*");
		if (star) {
			full = full.substring(0, full.length() - 2);
		}
		int dot = full.lastIndexOf('.');
		String owner = dot < 0 ? "" : full.substring(0, dot);
		String simple = full.substring(dot + 1);
		for (ImportDeclaration imported : unit.getImports()) {
			if (imported.isStatic() != isStatic) {
				continue;
			}
			String other = imported.getNameAsString();
			if (imported.isAsterisk() ? other.equals(star ? full : owner) : !star && other.equals(full)) {
				return Boolean.FALSE;
			}
			if (!star && !imported.isAsterisk() && other.endsWith("." + simple)) {
				return null;
			}
		}
		String own = unit.getPackageDeclaration().isPresent() ? unit.getPackageDeclaration().get().getNameAsString() : "";
		return Boolean.valueOf(isStatic || star || !(owner.equals("java.lang") || owner.equals(own)));
	}

	private String addImports(String content, List<String> imports) {
		if (imports.isEmpty()) {
			return content;
		}
		CompilationUnit unit = plain.parse(content).getResult().orElse(null);
		if (unit == null) {
			return content;
		}
		String newline = content.contains("\r\n") ? "\r\n" : "\n";
		Node after = null;
		if (!unit.getImports().isEmpty()) {
			after = unit.getImports().get(unit.getImports().size() - 1);
		} else if (unit.getPackageDeclaration().isPresent()) {
			after = unit.getPackageDeclaration().get();
		}
		StringBuilder lines = new StringBuilder();
		for (String name : imports) {
			lines.append("import ").append(name).append(';').append(newline);
		}
		Source source = new Source(content);
		if (after == null) {
			return lines + content;
		}
		int line = after.getRange().get().end.line;
		int at = source.lineStart(line + 1);
		String gap = unit.getImports().isEmpty() ? newline : "";
		String lead = at == content.length() && !content.endsWith("\n") ? newline : "";
		return content.substring(0, at) + lead + gap + lines + content.substring(at);
	}

	/** 줄·칸 위치를 글자 위치로 바꿉니다. */
	private static final class Source {
		private final String content;
		private final List<Integer> starts = new ArrayList<Integer>();

		private Source(String content) {
			this.content = content;
			starts.add(0);
			for (int i = 0; i < content.length(); i++) {
				char c = content.charAt(i);
				if (c == '\n' || (c == '\r' && (i + 1 >= content.length() || content.charAt(i + 1) != '\n'))) {
					starts.add(i + 1);
				}
			}
		}

		private int lineStart(int line) {
			return line > starts.size() ? content.length() : starts.get(line - 1);
		}

		private int begin(Node node) {
			Range range = node.getRange().get();
			return lineStart(range.begin.line) + range.begin.column - 1;
		}

		private int end(Node node) {
			Range range = node.getRange().get();
			return lineStart(range.end.line) + range.end.column;
		}
	}

	private static final class Match {
		private final Node node;
		private final Map<String, Node> bound;
		private Map<String, String> facts;

		private Match(Node node, Map<String, Node> bound) {
			this.node = node;
			this.bound = bound;
		}
	}

}
