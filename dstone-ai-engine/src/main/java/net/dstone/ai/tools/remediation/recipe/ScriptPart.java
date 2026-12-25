package net.dstone.ai.tools.remediation.recipe;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * <pre>
 * C와 닮은 스크립트 코드의 부품입니다. 구문 나무 대신 낱말(ScriptTokens) 순서를 맞춥니다. 파일을 읽고 쓰지 않습니다.
 *
 * - 모양: find를 낱말로 자르고, $대문자로 시작하는 이름(과 facts 조건의 빈칸)은 빈칸입니다.
 * - 빈칸: 이름·글자 하나나 (…) 한 덩어리, 그 뒤에 이어지는 .이름 ?.이름 […] (…)까지 한 덩어리를 받습니다.
 * - '.' 바로 뒤에서는 맞추지 않습니다. ';'로 끝나는 모양은 문장이 시작하는 자리에서만 맞춥니다.
 * - find가 빈칸으로 시작하는데 replace가 그 빈칸 앞에 낱말을 덧붙이면, 그때도 문장이 시작하는 자리에서만 맞춥니다.
 * - find에 고정 낱말이 하나도 없으면 아무것도 고치지 않습니다(patternTooLoose).
 * - 위치: 모양의 첫 낱말이 검출 줄 범위에 있어야 합니다. 범위 안의 맞는 곳은 모두 고칩니다.
 * - 바꾸기: 맞은 범위만 바꾸고 나머지는 한 글자도 바꾸지 않습니다. 괄호를 따로 더하지 않으므로
 *   앞뒤 연산자와 묶이는 순서는 레시피를 쓰는 쪽이 살펴야 합니다.
 * - 조건은 facts 채우기만 됩니다. 타입·둘러싼 곳 조건은 unsupportedCondition, imports는 unsupportedImports입니다.
 * - 고친 뒤 괄호 짝이 원래와 달라지거나 낱말로 읽지 못하면 파일 전체를 되돌립니다(brokenSyntax).
 * </pre>
 */
final class ScriptPart implements LanguagePart {

	private static final List<String> EXTENSIONS = Arrays.asList(".js", ".jsx", ".mjs", ".cjs", ".ts", ".tsx", ".vue");

	/** 빈칸이 받지 않는 예약어 */
	private static final Set<String> RESERVED = new HashSet<String>(Arrays.asList("await", "async", "new", "typeof", "void",
			"delete", "return", "throw", "yield", "else", "if", "for", "while", "do", "switch", "case", "const", "let", "var",
			"function", "in", "of", "instanceof"));

	private static final Pattern NAME_VALUE = Pattern.compile("[A-Za-z0-9_$.]+");

	private static final Pattern HOLE = Pattern.compile("\\$[A-Z][A-Za-z0-9_$]*");

	private final Recipe recipe;

	private final Set<String> factHoles = new LinkedHashSet<String>();

	private final List<ScriptTokens.Token> find;

	private final List<ScriptTokens.Token> replacement;

	private final List<List<ScriptTokens.Token>> skipShapes = new ArrayList<List<ScriptTokens.Token>>();

	/** find 맨 앞 빈칸의 앞에 replace가 낱말을 덧붙입니다. */
	private final boolean prefixes;

	ScriptPart(Recipe recipe) {
		this.recipe = recipe;
		for (Recipe.Condition condition : recipe.where()) {
			if (condition.fact() != null) {
				factHoles.add("$" + condition.hole());
			}
		}
		this.find = pattern(recipe.find(), "find");
		this.replacement = pattern(recipe.replace(), "replace");
		for (String shape : recipe.skipWhen()) {
			skipShapes.add(pattern(shape, "skipWhen"));
		}
		Set<String> known = new LinkedHashSet<String>(factHoles);
		for (ScriptTokens.Token token : find) {
			known.add(token.text());
		}
		for (ScriptTokens.Token token : replacement) {
			if (isHole(token) && !known.contains(token.text())) {
				throw new IllegalArgumentException("replace의 빈칸을 채울 곳이 없습니다: " + token.text());
			}
		}
		this.prefixes = isHole(find.get(0)) && addsBefore(find.get(0).text());
	}

	private static List<ScriptTokens.Token> pattern(String code, String name) {
		ScriptTokens tokens = ScriptTokens.of(code);
		if (tokens.failed() || tokens.tokens().isEmpty()) {
			throw new IllegalArgumentException("레시피의 " + name + " 모양을 읽지 못했습니다: " + code);
		}
		return tokens.tokens();
	}

	/** replace에서 이 빈칸보다 앞에 고정 낱말이 있습니다. */
	private boolean addsBefore(String hole) {
		boolean fixed = false;
		for (ScriptTokens.Token token : replacement) {
			if (token.text().equals(hole)) {
				return fixed;
			}
			fixed = fixed || !isHole(token);
		}
		return false;
	}

	@Override
	public boolean accepts(String fileName) {
		for (String extension : EXTENSIONS) {
			if (fileName.endsWith(extension)) {
				return true;
			}
		}
		return false;
	}

	@Override
	public Applied apply(String content, List<Position> positions) {
		String unsupported = unsupported();
		if (unsupported != null) {
			return every(content, positions.size(), new Outcome(FAILED, unsupported));
		}
		ScriptTokens source = ScriptTokens.of(content);
		if (source.failed()) {
			return every(content, positions.size(), new Outcome(FAILED, "parseError"));
		}
		List<ScriptTokens.Token> tokens = source.tokens();
		List<Match> candidates = matches(find, tokens);
		// replace가 빈칸 하나뿐이면 아무 곳이나 맞으므로 이미 고쳐진 모양으로 보지 않습니다.
		boolean onlyHole = replacement.size() == 1 && isHole(replacement.get(0));
		List<Match> fixedShapes = onlyHole ? new ArrayList<Match>() : matches(replacement, tokens);
		List<Match> skipped = new ArrayList<Match>();
		for (List<ScriptTokens.Token> shape : skipShapes) {
			skipped.addAll(matches(shape, tokens));
		}

		List<Outcome> outcomes = new ArrayList<Outcome>();
		Set<Match> chosen = new LinkedHashSet<Match>();
		for (Position position : positions) {
			List<Match> mine = new ArrayList<Match>();
			String reason = null;
			boolean already = false;
			for (Match match : candidates) {
				int line = tokens.get(match.first).line();
				if (line < position.line() || line > position.endLine()) {
					continue;
				}
				if (inside(match, fixedShapes) || overlaps(match, skipped)) {
					already = true;
					continue;
				}
				String problem = factProblem(position);
				if (problem == null) {
					if (match.facts == null) {
						match.facts = factValues(position);
					}
					if (lostComment(match, source)) {
						reason = "commentInside";
					} else {
						mine.add(match);
					}
				} else {
					reason = problem;
				}
			}
			if (!mine.isEmpty()) {
				chosen.addAll(mine);
				outcomes.add(new Outcome(FIXED, null));
			} else if (reason != null) {
				outcomes.add(new Outcome(FAILED, reason));
			} else {
				already = already || touches(fixedShapes, tokens, position) || touches(skipped, tokens, position);
				outcomes.add(already ? new Outcome(SKIPPED, "alreadyFixed") : new Outcome(FAILED, "noMatch"));
			}
		}
		if (chosen.isEmpty()) {
			return new Applied(content, outcomes);
		}

		List<Match> ordered = new ArrayList<Match>(chosen);
		Collections.sort(ordered);
		String result = rewrite(content, tokens, 0, content.length(), ordered, null);
		ScriptTokens after = ScriptTokens.of(result);
		if (after.failed() || !Arrays.equals(source.balance(), after.balance())) {
			return every(content, positions.size(), new Outcome(FAILED, "brokenSyntax"));
		}
		return new Applied(result, outcomes);
	}

	private String unsupported() {
		for (Recipe.Condition condition : recipe.where()) {
			if (condition.fact() == null) {
				return "unsupportedCondition";
			}
		}
		if (!recipe.imports().isEmpty()) {
			return "unsupportedImports";
		}
		for (ScriptTokens.Token token : find) {
			if (!isHole(token)) {
				return null;
			}
		}
		return "patternTooLoose";
	}

	private static Applied every(String content, int count, Outcome outcome) {
		return new Applied(content, new ArrayList<Outcome>(Collections.nCopies(count, outcome)));
	}

	// ---- 맞추기 ----

	private boolean isHole(ScriptTokens.Token token) {
		return token.kind() == ScriptTokens.Kind.NAME
				&& (HOLE.matcher(token.text()).matches() || factHoles.contains(token.text()));
	}

	/** 낱말 위치마다 한 번씩 맞춰 봅니다. */
	private List<Match> matches(List<ScriptTokens.Token> shape, List<ScriptTokens.Token> tokens) {
		List<Match> found = new ArrayList<Match>();
		for (int i = 0; i < tokens.size(); i++) {
			if (!startsHere(shape, tokens, i)) {
				continue;
			}
			Map<String, int[]> bound = new LinkedHashMap<String, int[]>();
			int end = match(shape, 0, tokens, i, bound);
			if (end > i) {
				found.add(new Match(i, end - 1, bound));
			}
		}
		return found;
	}

	private boolean startsHere(List<ScriptTokens.Token> shape, List<ScriptTokens.Token> tokens, int at) {
		if (at == 0) {
			return true;
		}
		ScriptTokens.Token before = tokens.get(at - 1);
		ScriptTokens.Token head = shape.get(0);
		if (before.is(".") || before.is("?.")) {
			return false;
		}
		if (head.kind() == ScriptTokens.Kind.PUNCT) {
			return true;
		}
		boolean named = before.kind() != ScriptTokens.Kind.PUNCT;
		if (isHole(head)) {
			// 이름 뒤의 (…)는 그 이름의 호출이고, new 뒤의 이름은 만들 대상입니다.
			if ((tokens.get(at).is("(") && (named || before.is(")") || before.is("]"))) || "new".equals(before.text())) {
				return false;
			}
		}
		if (shape.get(shape.size() - 1).is(";") || (prefixes && shape == find)) {
			return statementStart(tokens, at);
		}
		return true;
	}

	/** at(0보다 큼)이 문장이 시작하는 자리입니다. */
	private static boolean statementStart(List<ScriptTokens.Token> tokens, int at) {
		ScriptTokens.Token before = tokens.get(at - 1);
		if (before.is(";") || before.is("{") || before.is("}") || before.is(")") || "else".equals(before.text())
				|| "do".equals(before.text())) {
			return true;
		}
		// 세미콜론 없이 줄을 바꿔 문장을 끝낸 경우
		return before.endLine() < tokens.get(at).line()
				&& (before.kind() != ScriptTokens.Kind.PUNCT || before.is("]") || before.is(":"));
	}

	/** shape[s..]가 tokens[t..]에 맞으면 끝(다음 칸), 아니면 -1. 빈칸은 긴 것부터 받아 보고 안 되면 줄입니다. */
	private int match(List<ScriptTokens.Token> shape, int s, List<ScriptTokens.Token> tokens, int t, Map<String, int[]> bound) {
		if (s == shape.size()) {
			return t;
		}
		if (t >= tokens.size()) {
			return -1;
		}
		ScriptTokens.Token wanted = shape.get(s);
		if (!isHole(wanted)) {
			return wanted.text().equals(tokens.get(t).text()) ? match(shape, s + 1, tokens, t + 1, bound) : -1;
		}
		int[] old = bound.get(wanted.text());
		if (old != null) {
			int length = old[1] - old[0];
			if (t + length > tokens.size()) {
				return -1;
			}
			for (int i = 0; i < length; i++) {
				if (!tokens.get(old[0] + i).text().equals(tokens.get(t + i).text())) {
					return -1;
				}
			}
			return match(shape, s + 1, tokens, t + length, bound);
		}
		List<Integer> ends = operandEnds(tokens, t);
		for (int i = ends.size() - 1; i >= 0; i--) {
			Map<String, int[]> tried = new LinkedHashMap<String, int[]>(bound);
			tried.put(wanted.text(), new int[] { t, ends.get(i) });
			int end = match(shape, s + 1, tokens, ends.get(i), tried);
			if (end >= 0) {
				bound.putAll(tried);
				return end;
			}
		}
		return -1;
	}

	/** at에서 시작하는 덩어리가 끝날 수 있는 곳들. 짧은 것부터입니다. */
	private static List<Integer> operandEnds(List<ScriptTokens.Token> tokens, int at) {
		List<Integer> ends = new ArrayList<Integer>();
		ScriptTokens.Token head = tokens.get(at);
		int end;
		if (head.is("(")) {
			end = closing(tokens, at);
		} else if (head.kind() != ScriptTokens.Kind.PUNCT && !RESERVED.contains(head.text())) {
			end = at + 1;
		} else {
			return ends;
		}
		while (end >= 0) {
			ends.add(end);
			if (end >= tokens.size()) {
				break;
			}
			ScriptTokens.Token next = tokens.get(end);
			if (next.is("(") || next.is("[")) {
				end = closing(tokens, end);
				continue;
			}
			if ((!next.is(".") && !next.is("?.")) || end + 1 >= tokens.size()) {
				break;
			}
			ScriptTokens.Token member = tokens.get(end + 1);
			if (member.kind() == ScriptTokens.Kind.NAME) {
				end = end + 2;
			} else if (next.is("?.") && (member.is("(") || member.is("["))) {
				end = closing(tokens, end + 1);
			} else {
				break;
			}
		}
		return ends;
	}

	/** 여는 괄호의 짝 다음 칸. 짝이 없으면 -1 */
	private static int closing(List<ScriptTokens.Token> tokens, int open) {
		List<String> waiting = new ArrayList<String>();
		for (int i = open; i < tokens.size(); i++) {
			ScriptTokens.Token token = tokens.get(i);
			if (token.is("(")) {
				waiting.add(")");
			} else if (token.is("[")) {
				waiting.add("]");
			} else if (token.is("{")) {
				waiting.add("}");
			} else if (token.is(")") || token.is("]") || token.is("}")) {
				if (waiting.isEmpty() || !waiting.remove(waiting.size() - 1).equals(token.text())) {
					return -1;
				}
				if (waiting.isEmpty()) {
					return i + 1;
				}
			}
		}
		return -1;
	}

	/** match가 목록의 어느 것 안에 있습니다. */
	private static boolean inside(Match match, List<Match> others) {
		for (Match other : others) {
			if (other.first <= match.first && other.last >= match.last) {
				return true;
			}
		}
		return false;
	}

	private static boolean overlaps(Match match, List<Match> others) {
		for (Match other : others) {
			if ((other.first <= match.first && other.last >= match.last)
					|| (match.first <= other.first && match.last >= other.last)) {
				return true;
			}
		}
		return false;
	}

	private static boolean touches(List<Match> matches, List<ScriptTokens.Token> tokens, Position position) {
		for (Match match : matches) {
			if (tokens.get(match.first).line() <= position.endLine() && tokens.get(match.last).endLine() >= position.line()) {
				return true;
			}
		}
		return false;
	}

	// ---- facts ----

	private String factProblem(Position position) {
		for (Recipe.Condition condition : recipe.where()) {
			String value = factValue(position, condition.fact());
			if (value == null) {
				return "factMissing";
			}
			if (!NAME_VALUE.matcher(value).matches()) {
				return "factInvalid";
			}
		}
		return null;
	}

	private Map<String, String> factValues(Position position) {
		Map<String, String> values = new LinkedHashMap<String, String>();
		for (Recipe.Condition condition : recipe.where()) {
			values.put("$" + condition.hole(), factValue(position, condition.fact()));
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

	// ---- 바꿔 끼우기 ----

	/** 빈칸으로 옮겨지지 않는 주석이 바꿀 범위에 있으면, 바꿀 때 사라집니다. */
	private boolean lostComment(Match match, ScriptTokens source) {
		List<ScriptTokens.Token> tokens = source.tokens();
		Set<String> kept = new HashSet<String>();
		for (ScriptTokens.Token token : replacement) {
			kept.add(token.text());
		}
		for (int[] comment : source.comments()) {
			if (comment[0] < tokens.get(match.first).start() || comment[1] > tokens.get(match.last).end()) {
				continue;
			}
			boolean moved = false;
			for (Map.Entry<String, int[]> entry : match.bound.entrySet()) {
				moved = moved || (kept.contains(entry.getKey()) && tokens.get(entry.getValue()[0]).start() <= comment[0]
						&& tokens.get(entry.getValue()[1] - 1).end() >= comment[1]);
			}
			if (!moved) {
				return true;
			}
		}
		return false;
	}

	/** content의 begin~end 글자를, 그 안의 가장 바깥 match들을 바꾼 것으로 돌려줍니다. */
	private String rewrite(String content, List<ScriptTokens.Token> tokens, int begin, int end, List<Match> matches, Match self) {
		StringBuilder out = new StringBuilder();
		int at = begin;
		for (Match match : matches) {
			int start = tokens.get(match.first).start();
			int stop = tokens.get(match.last).end();
			if (match == self || start < at || stop > end) {
				continue;
			}
			out.append(content, at, start);
			out.append(render(content, tokens, matches, match));
			at = stop;
		}
		out.append(content, at, end);
		return out.toString();
	}

	private String render(String content, List<ScriptTokens.Token> tokens, List<Match> matches, Match match) {
		StringBuilder out = new StringBuilder(recipe.replace());
		for (int i = replacement.size() - 1; i >= 0; i--) {
			ScriptTokens.Token hole = replacement.get(i);
			if (!isHole(hole)) {
				continue;
			}
			String text = match.facts.get(hole.text());
			if (text == null) {
				int[] bound = match.bound.get(hole.text());
				text = rewrite(content, tokens, tokens.get(bound[0]).start(), tokens.get(bound[1] - 1).end(), matches, match);
			}
			out.replace(hole.start(), hole.end(), text);
		}
		return out.toString().strip();
	}

	/** 맞은 곳 하나. first~last는 낱말 번호, bound는 빈칸마다 {첫 낱말, 끝 다음}입니다. 앞선 것, 긴 것 순으로 놓입니다. */
	private static final class Match implements Comparable<Match> {
		private final int first;
		private final int last;
		private final Map<String, int[]> bound;
		private Map<String, String> facts;

		private Match(int first, int last, Map<String, int[]> bound) {
			this.first = first;
			this.last = last;
			this.bound = bound;
		}

		@Override
		public int compareTo(Match other) {
			int order = Integer.compare(first, other.first);
			return order != 0 ? order : Integer.compare(other.last, last);
		}
	}

}
