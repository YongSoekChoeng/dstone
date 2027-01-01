package net.dstone.ai.tools.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * <pre>
 * 할 일 목록을 하나씩 끝내 가는 Tool을 확인합니다: 고르는 차례, 한꺼번에 고르기, 완료 표시, 내용이 바뀐 항목 다시 열기.
 * </pre>
 */
class WorkItemToolTest {

	private final WorkItemTool tool = new WorkItemTool();

	@TempDir
	Path dir;

	private String plan;
	private String design;

	@BeforeEach
	void setUp() throws Exception {
		this.plan = this.write("plan.json", """
			{"items": [
			  {"id": "T1", "purpose": "가", "files": ["a.txt"], "changeRefs": ["C1"], "dependsOn": ["T2"], "status": "대기"},
			  {"id": "T2", "purpose": "나", "files": ["b.txt", "c.txt"], "changeRefs": ["C2"], "status": "대기"},
			  {"id": "T3", "purpose": "다", "files": ["d.txt"], "dependsOn": ["없는것"], "status": "대기"}
			]}""");
		this.design = this.write("design.json", """
			{"changes": [{"id": "C1", "after": "x", "title": "제목"}, {"id": "C2", "after": "y"}]}""");
	}

	private String write(String name, String text) throws Exception {
		Path file = this.dir.resolve(name);
		Files.writeString(file, text, StandardCharsets.UTF_8);
		return file.toString();
	}

	private Map<String, Object> compare() {
		return Map.of("fields", List.of("purpose", "files"), "refField", "changeRefs", "source", this.design, "lists", List.of("changes", "ddl"),
			"sourceFields", List.of("after"));
	}

	private Map<String, Object> next(String mode, Boolean includeDone) {
		return this.tool.nextItems(this.plan, "items", "완료", "대기", mode, List.of("한 번에"), includeDone, this.compare());
	}

	private Map<String, Object> close(String... ids) {
		return this.tool.closeItems(this.plan, "items", List.of(ids), "완료", null, this.compare());
	}

	@Test
	void 앞_항목이_끝난_것부터_하나씩_고르고_다_끝나면_none이다() {
		Map<String, Object> first = this.next("아이템별", null);
		assertThat(first).containsEntry("route", "items").containsEntry("ids", List.of("T2")).containsEntry("last", false);
		assertThat(first.get("writable")).isEqualTo(List.of("b.txt", "c.txt"));

		this.close("T2");
		Map<String, Object> second = this.next(null, null);
		assertThat(second).containsEntry("ids", List.of("T1")).containsEntry("done", 1).containsEntry("total", 3);
		assertThat(second.get("files")).isEqualTo(List.of("a.txt"));
		// 끝난 항목의 파일은 쓸 수 있고, 차례가 오지 않은 항목의 파일은 없다
		assertThat(second.get("writable")).isEqualTo(List.of("a.txt", "b.txt", "c.txt"));

		this.close("T1");
		assertThat(this.next(null, null)).containsEntry("ids", List.of("T3")).containsEntry("last", true);
		this.close("T3");
		assertThat(this.next(null, null)).containsEntry("route", "none").containsEntry("done", 3);
	}

	@Test
	void 한꺼번에_고르면_남은_것_모두이고_includeDone이면_끝난_것까지다() {
		this.close("T2");
		assertThat(this.next("한 번에", null)).containsEntry("ids", List.of("T1", "T3")).containsEntry("last", true);
		assertThat(this.next("아이템별", true)).containsEntry("ids", List.of("T1", "T2", "T3"));
	}

	@Test
	void 끝낸_뒤에_가리키는_설계가_바뀐_항목만_다시_연다() throws Exception {
		this.close("T1", "T2", "T3");
		// 지문에 넣지 않은 칸(제목)은 바뀌어도 그대로
		this.write("design.json", "{\"changes\": [{\"id\": \"C1\", \"after\": \"x\", \"title\": \"바뀐 제목\"}, {\"id\": \"C2\", \"after\": \"바뀜\"}]}");
		Map<String, Object> next = this.next(null, null);
		assertThat(next).containsEntry("reopened", List.of("T2")).containsEntry("ids", List.of("T2")).containsEntry("done", 2);
		assertThat(Files.readString(Path.of(this.plan))).contains("대기");
		// 한 번 연 항목은 이미 대기라 다시 연 것으로 세지 않는다
		assertThat(this.next(null, null)).containsEntry("reopened", List.of()).containsEntry("ids", List.of("T2"));
	}

	@Test
	void 파일이_없는_항목은_따로_멈추지_않고_다음_항목에_붙는다() throws Exception {
		this.plan = this.write("plan.json", """
			{"items": [
			  {"id": "T1", "purpose": "DB", "files": [], "changeRefs": ["C2"]},
			  {"id": "T2", "files": [], "changeRefs": ["C1"], "dependsOn": ["T1"]},
			  {"id": "T3", "files": ["b.txt"]},
			  {"id": "T4", "files": []}
			]}""");
		this.write("design.json", "{\"changes\": [{\"id\": \"C1\", \"after\": \"x\", \"file\": \"a.txt\"}, {\"id\": \"C2\", \"after\": \"y\"}]}");
		Map<String, Object> compare = new java.util.LinkedHashMap<String, Object>(this.compare());
		compare.put("sourceFile", "file");
		Map<String, Object> next = this.tool.nextItems(this.plan, "items", "완료", "대기", null, null, null, compare);
		// T2는 files가 비었지만 가리키는 설계 변경에 파일이 있다
		assertThat(next).containsEntry("ids", List.of("T1", "T2", "T4")).containsEntry("files", List.of("a.txt"));
		assertThat((List<?>) next.get("refs")).hasSize(2);
		assertThat(next).containsEntry("titles", List.of("T1 DB", "T2", "T4")).containsEntry("summary", "전체 4개 가운데 0개 끝남, 이번에 3개");
	}

	@Test
	void 완료라고만_적혀_있고_지문이_없으면_다시_연다() throws Exception {
		this.plan = this.write("plan.json", "{\"items\": [{\"id\": \"T1\", \"files\": [], \"status\": \"완료\"}]}");
		assertThat(this.next(null, null)).containsEntry("reopened", List.of("T1"));
		assertThat(this.tool.nextItems(this.plan, "items", "완료", "대기", null, null, null, null)).containsEntry("route", "items");
	}

	@Test
	void 서로_물려_있으면_첫_미완료_항목을_고른다() throws Exception {
		this.plan = this.write("plan.json", "{\"items\": [{\"id\": \"T1\", \"files\": [\"a.txt\"], \"dependsOn\": [\"T2\"]}, {\"id\": \"T2\", \"files\": [\"b.txt\"], \"dependsOn\": [\"T1\"]}]}");
		assertThat(this.next(null, null)).containsEntry("ids", List.of("T1"));
	}

	@Test
	void 완료로_적을_때_메모는_그_항목에만_남고_모르는_항목이면_아무것도_쓰지_않는다() throws Exception {
		List<Object> notes = List.of(Map.of("item", "T1", "text", "하나"), Map.of("item", "T1", "text", "둘"), Map.of("item", "T9", "text", "모름"));
		assertThat(this.tool.closeItems(this.plan, "items", List.of("T1"), "완료", notes, this.compare())).containsEntry("closed", List.of("T1"));
		assertThat(Files.readString(Path.of(this.plan))).contains("하나 / 둘").doesNotContain("모름");

		String before = Files.readString(Path.of(this.plan));
		assertThat(this.close("T2", "T9")).containsEntry("success", false);
		assertThat(Files.readString(Path.of(this.plan))).isEqualTo(before);
	}

	@Test
	void 파일이나_목록을_읽을_수_없으면_실패다() throws Exception {
		assertThat(this.tool.nextItems("/없는/파일.json", "items", "완료", "대기", null, null, null, null)).containsEntry("success", false);
		assertThat(this.tool.nextItems(this.plan, "없는목록", "완료", "대기", null, null, null, null)).containsEntry("success", false);
		this.plan = this.write("plan.json", "{\"items\": [{\"id\": \"T1\"}, {\"id\": \"T1\"}]}");
		assertThat(this.next(null, null)).containsEntry("success", false);
	}

	@Test
	void 바뀐_파일을_함께_쓰는_끝난_항목만_찾고_상태는_그대로_둔다() throws Exception {
		this.plan = this.write("plan.json", """
			{"items": [
			  {"id": "T1", "files": ["a.txt", "x/b.txt"], "status": "완료", "doneKey": "k"},
			  {"id": "T2", "files": ["c.txt"], "status": "완료"},
			  {"id": "T3", "files": ["a.txt"], "status": "대기"},
			  {"id": "T4", "files": ["d.txt"], "status": "대기"}
			]}""");
		String before = Files.readString(Path.of(this.plan));
		Map<String, Object> found = this.tool.touchedItems(this.plan, "items", "완료", List.of("T4"), List.of("d.txt", "(삭제) x/b.txt", "a.txt"), null);
		assertThat(found).containsEntry("ids", List.of("T1")).containsEntry("files", List.of("d.txt", "x/b.txt", "a.txt"));
		assertThat(((Map<?, ?>) ((List<?>) found.get("items")).get(0)).get("touched")).isEqualTo(List.of("a.txt", "x/b.txt"));
		assertThat(Files.readString(Path.of(this.plan))).isEqualTo(before);
		assertThat(this.tool.touchedItems(this.plan, "items", "완료", List.of("T4"), null, null)).containsEntry("ids", List.of()).containsEntry("files", List.of("d.txt"));
	}

	@Test
	void 값이_겹치는_설계와_어디에도_매이지_않은_설계를_잇고_남은_것과_전체인지를_알린다() throws Exception {
		String plan = this.write("plan2.json", """
			{"items": [{"id": "T1", "behaviors": ["B1", "B2"]}, {"id": "T2", "behaviors": ["B3"]}]}""");
		String design = this.write("design2.json", """
			{"changes": [{"id": "C1", "file": "a.txt", "behaviors": ["B2", "B3"]}, {"id": "C2", "file": "b.txt", "behaviors": ["B3"]}],
			 "ddl": [{"id": "D1", "sql": "s"}]}""");
		Map<String, Object> compare = Map.of("fields", List.of("behaviors"), "matchField", "behaviors", "source", design, "lists", List.of("changes", "ddl"),
			"sourceFields", List.of("file", "sql"), "sourceFile", "file");
		Map<String, Object> one = this.tool.nextItems(plan, "items", "완료", "대기", "", List.of("한 번에"), null, compare);
		assertThat(one).containsEntry("ids", List.of("T1")).containsEntry("files", List.of("a.txt")).containsEntry("all", Boolean.FALSE);
		assertThat(String.valueOf(one.get("refs"))).contains("C1", "D1").doesNotContain("C2");
		assertThat(String.valueOf(one.get("later"))).contains("T2").doesNotContain("T1");
		Map<String, Object> every = this.tool.nextItems(plan, "items", "완료", "대기", "한 번에", List.of("한 번에"), null, compare);
		assertThat(every).containsEntry("files", List.of("a.txt", "b.txt")).containsEntry("all", Boolean.TRUE).containsEntry("later", List.of());

		// 이어진 설계가 바뀌면 끝낸 것을 다시 연다. 이어지지 않은 것이 바뀌면 그대로다
		this.tool.closeItems(plan, "items", List.of("T1"), "완료", null, compare);
		this.write("design2.json", Files.readString(Path.of(design)).replace("b.txt", "bb.txt"));
		assertThat(this.tool.nextItems(plan, "items", "완료", "대기", "", null, null, compare)).containsEntry("ids", List.of("T2")).containsEntry("reopened", List.of());
		this.write("design2.json", Files.readString(Path.of(design)).replace("a.txt", "aa.txt"));
		assertThat(this.tool.nextItems(plan, "items", "완료", "대기", "", null, null, compare)).containsEntry("reopened", List.of("T1"));
	}

	@Test
	void 지난_확인_목록에서_바뀐_파일을_쓰는_줄을_표시하고_나머지_칸은_뺀다() throws Exception {
		String plan = this.write("plan3.json", """
			{"items": [{"id": "T1", "files": ["a.txt"]}, {"id": "T2", "files": ["b.txt"]}]}""");
		Map<String, Object> record = Map.of("lines", List.of(Map.of("item", "T1"), Map.of("item", "T2"), Map.of("item", "모름")), "old", "OLD", "more", "MORE");
		Map<String, Object> marked = this.tool.markTouched(plan, "items", record, "lines", List.of("more"), List.of("(삭제) a.txt"), "고침", List.of("고침"), null);
		assertThat(marked).containsEntry("route", "marked").containsEntry("more", "MORE").doesNotContainKey("old");
		assertThat(marked.get("lines")).isEqualTo(List.of(Map.of("item", "T1", "touched", true), Map.of("item", "T2", "touched", false), Map.of("item", "모름", "touched", true)));
		// 여러 번 고치면 바뀐 파일이 모인다
		assertThat(marked).containsEntry("changed", List.of("(삭제) a.txt"));
		Map<String, Object> again = this.tool.markTouched(plan, "items", marked, "lines", null, List.of("b.txt"), "고침", List.of("고침"), null);
		assertThat(again).containsEntry("changed", List.of("(삭제) a.txt", "b.txt"));
		// 무엇이 바뀌었는지 모르면 모두 다시 본다
		assertThat(String.valueOf(this.tool.markTouched(plan, "items", record, "lines", null, null, null, null, null))).doesNotContain("touched=false");
		// 표시할 때가 아니면 지난 답을 그대로 돌려준다
		assertThat(this.tool.markTouched(plan, "items", record, "lines", null, List.of(), "처음", List.of("고침"), null)).containsEntry("route", "none").containsEntry("old", "OLD");
		assertThat(this.tool.markTouched(plan, "items", null, "lines", null, List.of(), "고침", List.of("고침"), null)).isEqualTo(Map.of("route", "none"));
	}

}
