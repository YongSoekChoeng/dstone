package net.dstone.ai.tools.remediation;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * <pre>
 * 판정을 다음 실행에서 쓸 정책 파일에 합쳐 씁니다. 같은 matchKey 값이 있으면 새 것으로 바꿉니다.
 * 있던 파일을 읽지 못하면 덮어쓰지 않고 IllegalArgumentException을 냅니다.
 * </pre>
 */
final class PolicyStore {

	static final String FILE_NAME = "finding-policy.json";

	private PolicyStore() {
	}

	static Map<String, Object> save(File judgedFile, File storeDir, Map<String, Object> where, String disposition, String matchKey,
			File recipeDir, String recipeSubfolder) throws IOException {
		File file = new File(storeDir, FILE_NAME);
		Map<String, Object> policies = new LinkedHashMap<String, Object>();
		if (file.isFile()) {
			for (Object item : existing(file)) {
				policies.put(String.valueOf(GroupDocument.get(item, "match." + matchKey)), item);
			}
		}
		int saved = 0;
		for (Map<String, Object> group : GroupDocument.select(GroupDocument.groups(GroupDocument.read(judgedFile)), where)) {
			// 정책으로 이미 정해진 묶음과, 다음에 거를 조건이나 사유가 없는 묶음은 남기지 않습니다.
			if (Boolean.TRUE.equals(group.get("preset")) || GroupDocument.isEmpty(GroupDocument.get(group, "match." + matchKey))
					|| GroupDocument.isEmpty(group.get("reason"))) {
				continue;
			}
			Map<String, Object> policy = new LinkedHashMap<String, Object>();
			policy.put("match", group.get("match"));
			policy.put("disposition", disposition);
			policy.put("reason", group.get("reason"));
			policies.put(String.valueOf(GroupDocument.get(group, "match." + matchKey)), policy);
			saved++;
		}
		if (saved > 0) {
			Map<String, Object> document = new LinkedHashMap<String, Object>();
			document.put("policies", new ArrayList<Object>(policies.values()));
			GroupDocument.write(file, document);
		}
		int recipes = 0;
		File[] files = recipeDir == null ? null : recipeDir.listFiles();
		if (files != null) {
			File target = new File(new File(storeDir, "recipes"), recipeSubfolder == null ? "" : recipeSubfolder);
			for (File recipe : files) {
				if (recipe.isFile() && recipe.getName().endsWith(".yml")) {
					Files.createDirectories(target.toPath());
					Files.copy(recipe.toPath(), new File(target, recipe.getName()).toPath(), StandardCopyOption.REPLACE_EXISTING);
					recipes++;
				}
			}
		}
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("savedPolicies", saved);
		result.put("savedRecipes", recipes);
		result.put("policyFile", saved > 0 || file.isFile() ? file.getPath() : "");
		return result;
	}

	private static List<?> existing(File file) throws IOException {
		Object loaded = new Yaml(new SafeConstructor(new LoaderOptions())).load(Files.readString(file.toPath(), StandardCharsets.UTF_8));
		Object policies = loaded instanceof Map ? ((Map<?, ?>) loaded).get("policies") : null;
		if (!(policies instanceof List)) {
			throw new IllegalArgumentException("있던 정책 파일에 policies 목록이 없어 덮어쓰지 않습니다: " + file);
		}
		return (List<?>) policies;
	}

}
