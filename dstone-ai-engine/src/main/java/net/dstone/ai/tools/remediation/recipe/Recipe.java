package net.dstone.ai.tools.remediation.recipe;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * <pre>
 * 고치는 법 하나입니다. 고치기 전 모양(find)과 고친 뒤 모양(replace)을 코드 그대로, 빈칸($이름)을 넣어 적습니다.
 *
 *   id: R-01                 레시피 이름
 *   bundle: G0003            대상 묶음(묶음 id 또는 groupKey)
 *   language: java           java | javascript | typescript. 비우면 java
 *                            (javascript·typescript는 facts 조건만 되고 imports는 안 됩니다. ScriptPart)
 *   find: "$X.equals($Y)"
 *   replace: "$X.compareTo($Y) == 0"
 *   where:                   빈칸 조건과 둘러싼 곳 조건. 모두 맞아야 고칩니다
 *     - { hole: X, type: 완전한.타입이름 }          빈칸 식의 타입(하위 타입 포함)
 *     - { hole: V, from: fact, fact: 칸이름 }       검출 건의 facts 값으로 채우기
 *     - { method: 이름 }  { class: 이름 }  { annotation: 이름 }   둘러싼 메소드·클래스·어노테이션
 *   skipWhen: []             이미 고쳐진 모양(코드 모양)
 *   mark: behaviorChange     표시만 합니다. 자동 적용을 막을지는 Workflow가 정합니다
 *   imports: []              더할 import
 *
 * 파일 하나에 레시피 하나를 적거나, recipes: 아래 목록으로 여러 개를 적습니다.
 * </pre>
 */
public record Recipe(String id, String bundle, String language, String find, String replace, List<Condition> where,
		List<String> skipWhen, String mark, List<String> imports) {

	/**
	 * <pre>
	 * where 한 줄입니다. 적은 칸만 값이 있습니다.
	 * </pre>
	 */
	public record Condition(String hole, String type, String fact, String method, String className, String annotation) {
	}

	private static final List<String> KEYS = Arrays.asList("id", "bundle", "language", "find", "replace", "where", "skipWhen",
			"mark", "imports", "note");

	private static final List<String> CONDITION_KEYS = Arrays.asList("hole", "type", "from", "fact", "method", "class",
			"annotation");

	/**
	 * <pre>
	 * 레시피 파일을 읽습니다. 모르는 칸이 있으면 오타일 수 있으므로 실패합니다.
	 * </pre>
	 */
	public static List<Recipe> load(File file) throws IOException {
		Object loaded = new Yaml(new SafeConstructor(new LoaderOptions()))
				.load(Files.readString(file.toPath(), StandardCharsets.UTF_8));
		if (!(loaded instanceof Map)) {
			throw new IllegalArgumentException("레시피 파일의 모양이 아닙니다: " + file);
		}
		Map<?, ?> root = (Map<?, ?>) loaded;
		List<Recipe> recipes = new ArrayList<Recipe>();
		if (root.containsKey("recipes")) {
			for (Object item : list(root.get("recipes"), "recipes")) {
				recipes.add(one(map(item, "recipes")));
			}
		} else {
			recipes.add(one(root));
		}
		// 비어 있어도 됩니다. 레시피로 고칠 수 없다고 Agent가 판단한 묶음입니다(돌려받는 쪽이 noRecipe로 셉니다).
		return recipes;
	}

	private static Recipe one(Map<?, ?> map) {
		known(map, KEYS);
		List<Condition> where = new ArrayList<Condition>();
		for (Object item : list(map.get("where"), "where")) {
			Map<?, ?> condition = map(item, "where");
			known(condition, CONDITION_KEYS);
			String hole = text(condition.get("hole"));
			if (hole != null && hole.startsWith("$")) {
				hole = hole.substring(1);
			}
			String type = text(condition.get("type"));
			String fact = text(condition.get("fact"));
			Condition parsed = new Condition(hole, type, fact, text(condition.get("method")), text(condition.get("class")),
					text(condition.get("annotation")));
			boolean about = type != null || fact != null;
			boolean around = parsed.method() != null || parsed.className() != null || parsed.annotation() != null;
			if (about == around || (about && hole == null) || (fact != null && !"fact".equals(text(condition.get("from"))))) {
				throw new IllegalArgumentException("where 조건의 모양이 아닙니다: " + condition);
			}
			where.add(parsed);
		}
		List<String> skipWhen = new ArrayList<String>();
		for (Object item : list(map.get("skipWhen"), "skipWhen")) {
			skipWhen.add(String.valueOf(item));
		}
		List<String> imports = new ArrayList<String>();
		for (Object item : list(map.get("imports"), "imports")) {
			imports.add(String.valueOf(item).trim());
		}
		String language = text(map.get("language"));
		Recipe recipe = new Recipe(text(map.get("id")), text(map.get("bundle")), language == null ? "java" : language,
				text(map.get("find")), text(map.get("replace")), where, skipWhen, text(map.get("mark")), imports);
		if (recipe.id() == null || recipe.bundle() == null || recipe.find() == null || recipe.replace() == null) {
			throw new IllegalArgumentException("레시피에는 id, bundle, find, replace가 있어야 합니다: " + recipe.id());
		}
		return recipe;
	}

	private static void known(Map<?, ?> map, List<String> keys) {
		for (Object key : map.keySet()) {
			if (!keys.contains(String.valueOf(key))) {
				throw new IllegalArgumentException("모르는 칸입니다: " + key);
			}
		}
	}

	private static String text(Object value) {
		return value == null || String.valueOf(value).isBlank() ? null : String.valueOf(value).trim();
	}

	private static List<?> list(Object value, String name) {
		if (value == null) {
			return new ArrayList<Object>();
		}
		if (!(value instanceof List)) {
			throw new IllegalArgumentException(name + "은(는) 목록이어야 합니다.");
		}
		return (List<?>) value;
	}

	private static Map<?, ?> map(Object value, String name) {
		if (!(value instanceof Map)) {
			throw new IllegalArgumentException(name + "의 항목은 '이름: 값' 모양이어야 합니다: " + value);
		}
		return (Map<?, ?>) value;
	}

}
