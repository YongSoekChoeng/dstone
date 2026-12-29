package net.dstone.ai.tools.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** <pre>personEdits가 사람이 고친 줄을 모으고, 그 뒤에 달라진 것만 알리는지 봅니다.</pre> */
public class PersonEditToolTest {

	private final PersonEditTool tool = new PersonEditTool();

	@TempDir
	Path dir;

	@Test
	void 올린_기록이_없으면_알릴_것이_없다() {
		assertThat(this.run(0)).containsEntry("route", "none").containsEntry("count", 0).containsEntry("diff", "").containsEntry("lost", List.of());
	}

	@Test
	void 사람이_넣은_줄이_없어지거나_지운_줄이_다시_생기면_알린다() throws IOException {
		this.record("0001", "a\nold\n}\n", "a\nmine\n}\n");
		this.write("before/x.js", "a\nmine\n}\n");
		this.write("now/x.js", "a\n\t mine\nmore\n");
		// 들여쓰기만 바뀌거나 AI가 새 줄을 더한 것은 알리지 않는다
		Map<String, Object> kept = this.run(1);
		assertThat(kept).containsEntry("route", "kept").containsEntry("files", List.of("x.js"));
		assertThat((String) kept.get("diff")).contains("+mine", "-old");

		this.write("now/x.js", "a\nold\n");
		assertThat(this.run(1)).containsEntry("route", "changed")
			.containsEntry("lost", List.of("x.js: 직접 넣은 줄이 없어짐 - mine", "x.js: 직접 지운 줄이 다시 생김 - old"));
		// 다음 회차의 사본에는 이미 없으므로 같은 것을 되풀이하지 않는다
		this.write("before/x.js", "a\nold\n");
		assertThat(this.run(1)).containsEntry("route", "kept");
	}

	@Test
	void 사람이_스스로_다시_지운_줄은_알리지_않는다() throws IOException {
		this.record("0001", "a\n", "a\nmine\n");
		this.record("0002", "a\nmine\n", "a\n");
		this.write("before/x.js", "a\nmine\n");
		this.write("now/x.js", "a\n");
		assertThat(this.run(2)).containsEntry("route", "kept").containsEntry("count", 2);
	}

	@Test
	void 사본을_만든_뒤에_올린_줄도_AI가_지우면_알린다() throws IOException {
		this.record("0001", "a\n", "a\nmine\n");
		this.write("before/x.js", "a\n");
		this.write("now/x.js", "a\n");
		assertThat(this.run(0)).containsEntry("lost", List.of("x.js: 직접 넣은 줄이 없어짐 - mine"));
	}

	@Test
	void 기록은_번호를_이어_만든다() throws IOException {
		assertThat(PersonEditTool.nextRecord(this.dir.resolve("up")).getFileName()).hasToString("0001");
		assertThat(PersonEditTool.nextRecord(this.dir.resolve("up")).getFileName()).hasToString("0002");
	}

	private Map<String, Object> run(int seen) {
		return this.tool.personEdits(this.dir.resolve("up").toString(), this.dir.resolve("now").toString(), this.dir.resolve("before").toString(), seen);
	}

	private void record(String number, String before, String after) throws IOException {
		this.write("up/" + number + "/before/x.js", before);
		this.write("up/" + number + "/after/x.js", after);
	}

	private void write(String path, String text) throws IOException {
		Path file = this.dir.resolve(path);
		Files.createDirectories(file.getParent());
		Files.writeString(file, text);
	}

}
