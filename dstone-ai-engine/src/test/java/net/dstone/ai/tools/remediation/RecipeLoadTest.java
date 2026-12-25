package net.dstone.ai.tools.remediation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.dstone.ai.tools.remediation.recipe.Recipe;

/**
 * <pre>
 * Agent가 쓴 레시피 파일을 읽을 때 실패로 치지 않아야 하는 두 경우를 확인합니다.
 *   - 빈 목록: 레시피로 고칠 수 없다고 판단한 묶음
 *   - note 칸: 사람이 읽으라고 남긴 설명
 * </pre>
 */
public class RecipeLoadTest {

	@TempDir
	Path folder;

	@Test
	void 빈_레시피_목록은_오류가_아니다() throws Exception {
		File file = this.write("empty.yml", "# 고칠 수 없는 모양\nrecipes: []\n");
		assertThat(Recipe.load(file)).isEmpty();
	}

	@Test
	void note_칸은_읽고_넘어간다() throws Exception {
		File file = this.write("note.yml", "id: R-01\nbundle: G0001\nlanguage: java\nfind: \"$X.run()\"\nreplace: \"$X.start()\"\nnote: 설명입니다\n");
		List<Recipe> recipes = Recipe.load(file);
		assertThat(recipes).hasSize(1);
		assertThat(recipes.get(0).id()).isEqualTo("R-01");
	}

	private File write(String name, String text) throws Exception {
		Path path = this.folder.resolve(name);
		Files.writeString(path, text, StandardCharsets.UTF_8);
		return path.toFile();
	}
}
