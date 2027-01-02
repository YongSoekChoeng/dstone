package net.dstone.ai.sm.assist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * <pre>
 * 점검에 붙여 줄 소스를 고르는 것과, 점검이 찾은 것을 빠뜨리지 않고 글로 옮기는 것을 확인합니다.
 * </pre>
 */
class PlanCheckTest {

	@TempDir
	Path folder;

	@Test
	void readsOnlyFilesUnderTheRootOnce() throws Exception {
		Path root = Files.createDirectories(this.folder.resolve("src"));
		Files.createDirectories(root.resolve("a/b"));
		Files.writeString(root.resolve("a/b/One.java"), "class One");
		Files.writeString(this.folder.resolve("outside.txt"), "밖의 글");
		String text = PlanCheck.sourcesOf("| a/b/One.java(3) | a/b/One.java | a/b/None.java | a/../../outside.txt |", root.toFile());
		assertEquals("### a/b/One.java\nclass One\n\n", text);
		assertEquals("", PlanCheck.sourcesOf("a/b/One.java", null));
	}

	@Test
	void namesTheFilesLeftOutForSize() throws Exception {
		Path root = Files.createDirectories(this.folder.resolve("big/a")).getParent();
		String plan = "";
		for (int i = 0; i < 4; i++) {
			Files.writeString(root.resolve("a/F" + i + ".txt"), "x".repeat(50000));
			plan += "a/F" + i + ".txt ";
		}
		String text = PlanCheck.sourcesOf(plan, root.toFile());
		assertTrue(text.contains("...(뒷부분 생략)"));
		assertTrue(text.endsWith("(크기 때문에 넣지 않은 파일: a/F2.txt, a/F3.txt)\n"));
	}

	@Test
	void collectsBothAnswers() {
		PlanCheck.Found found = new PlanCheck.Found();
		PlanCheck.add(found, Map.of("findings", List.of(Map.of("problem", "가", "fix", "나", "why", "다"), Map.of("problem", " ", "fix", "", "why", ""))));
		PlanCheck.add(found, Map.of("usual", List.of(Map.of("did", "지우기", "then", "남는다", "open", "남은 것이 떠 있다", "fix", "함께 지운다"),
			Map.of("did", "보기", "then", "보인다", "open", "", "fix", "")), "clashes", List.of(Map.of("behavior", "라"))));
		PlanCheck.add(found, null);
		assertEquals(2, found.items.size());
		assertEquals("함께 지운다", found.items.get(1).get("fix"));
		assertEquals(List.of("지우기", "보기"), found.works);
		assertEquals(1, ((List<?>) found.clashes).size());
	}

	@Test
	void replyShowsEverythingOnlyWhereTheScreenDoesNot() {
		List<Map<String, Object>> issues = List.of(Map.of("title", "남은 것이 떠 있다", "fix", "함께 지운다"));
		PlanCheck.Found walked = new PlanCheck.Found();
		walked.works.add("지우기");
		String request = SmAssistService.checkReply(issues, true, "[고치기]에서 보내 주세요.\n\n- 함께 지운다", walked);
		assertTrue(request.contains("1. 남은 것이 떠 있다") && request.contains("- 함께 지운다") && request.contains("[고치기]"));
		PlanCheck.Found failed = new PlanCheck.Found();
		failed.missed.add("지금 하던 일");
		String run = SmAssistService.checkReply(issues, false, "보내 주세요.", failed);
		assertFalse(run.contains("떠 있다"));
		assertTrue(run.contains("확인하지 못한 것"));
		walked.checked.add("요청서와 다르게 만들어지는 곳");
		walked.missed.add("지금 하던 일(까닭)");
		// 확인한 것만 "찾지 못했다"고 하고, 다음에 누를 단추를 알린다
		String clean = SmAssistService.checkReply(List.of(), true, SmAssistService.nextStep(Map.of("status", "REVIEW")), walked);
		assertTrue(clean.startsWith("요청서와 다르게 만들어지는 곳을 찾지 못했습니다. 통과했다는 뜻은 아닙니다.") && clean.contains("확인하지 않은 것") && clean.contains("[현업에 확정 요청]") && clean.contains("지금 하던 일(까닭)"));
		assertFalse(clean.contains("[점검 요청]"));
	}

	@Test
	void marksOnlyTheLinesSentAsTheHelperWroteThem() {
		Map<String, Object> same = new java.util.HashMap<String, Object>(Map.of("text", "함께 지운다"));
		Map<String, Object> edited = new java.util.HashMap<String, Object>(Map.of("text", "함께 지우지 않는다"));
		SmAssistService.markAdvised(List.of(same, edited), List.of(Map.of("detail", Map.of("opinion", Map.of("text", "- 함께 지운다\n- 둘째"))), Map.of("detail", Map.of())));
		assertEquals(Boolean.TRUE, same.get("advised"));
		assertFalse(edited.containsKey("advised"));
	}

	/** 만드는 방법은 담당자가 정할 것과 나눈다. 업무 말로 적지 않은 것도 소스의 이름이 있으면 설계로 넘긴다 */
	@Test
	void keepsSourceTalkAwayFromTheReviewer() {
		PlanCheck.Found found = new PlanCheck.Found();
		PlanCheck.add(found, Map.of("usual", List.of(Map.of("did", "되돌리기", "then", "t", "open", "LAST_YM이 덮어써진다", "fix", "값을 남긴다"),
			Map.of("did", "막기", "then", "t", "open", "뒤의 일이 끝났으면 막을지 정하지 않았다", "fix", "iPhone 화면에서도 막는다"),
			Map.of("did", "답 없음", "then", "t", "open", "되돌릴 값이 없다", "fix", "")),
			"forDesign", List.of(Map.of("problem", "남은 값이 없다", "where", "a.xml:3"), Map.of("problem", " ", "where", ""))));
		PlanCheck.moveSourceTalk(found, "SET LAST_YM = #{ym}");
		assertEquals(1, found.items.size());
		assertEquals("뒤의 일이 끝났으면 막을지 정하지 않았다", found.items.get(0).get("title"));
		assertEquals(List.of(Map.of("problem", "남은 값이 없다", "where", "a.xml:3"), Map.of("problem", "LAST_YM이 덮어써진다", "where", "되돌리기"),
			Map.of("problem", "되돌릴 값이 없다", "where", "답 없음")), found.forDesign);
		String reviewer = SmAssistService.checkReply(List.of(), true, "", found);
		assertTrue(reviewer.contains("만드는 방법에 대한 것도 찾았습니다") && !reviewer.contains("LAST_YM"));
		assertTrue(SmAssistService.checkReply(List.of(), false, "", found).contains("- LAST_YM이 덮어써진다"));
	}

	@Test
	void tellsTheSecondCheckWhatIsAlreadyFixed() {
		PlanCheck.Found found = new PlanCheck.Found();
		assertEquals("", PlanCheck.fixesOf(found));
		PlanCheck.add(found, Map.of("findings", List.of(Map.of("problem", "가", "fix", "그대로 둔다", "why", ""), Map.of("problem", "정할 것", "fix", "", "why", ""))));
		assertEquals("- 그대로 둔다", PlanCheck.fixesOf(found));
	}

	@Test
	void offersTheOpinionUntilTheDocumentsChangeOrAreCheckedAgain() {
		Map<String, Object> opinion = Map.of("decision", "고치기", "text", "- 함께 지운다");
		Map<String, Object> check = Map.of("role", "assistant", "kind", "briefing", "detail", Map.of("opinion", opinion, "docHashes", Map.of("a.md", "1")));
		Map<String, Object> talk = Map.of("role", "assistant", "kind", "chat", "detail", Map.of());
		Map<String, Object> clean = Map.of("role", "assistant", "kind", "briefing", "detail", Map.of("docHashes", Map.of("a.md", "1")));
		assertEquals(opinion, SmAssistService.openOpinionOf(List.of(check, talk), Map.of("a.md", "1")));
		assertEquals(null, SmAssistService.openOpinionOf(List.of(check), Map.of("a.md", "2")));
		assertEquals(null, SmAssistService.openOpinionOf(List.of(check, clean), Map.of("a.md", "1")));
		assertEquals(null, SmAssistService.openOpinionOf(List.of(), Map.of()));
	}

	/** 도우미가 원본을 고치는 단계에서는 문서 목록에 원본만 있다. 그래도 사람용 문서를 찾아 점검해야 한다 */
	@Test
	void findsThePlanEvenWhenOnlyItsSourceIsListed(@org.junit.jupiter.api.io.TempDir java.nio.file.Path folder) throws java.io.IOException {
		java.nio.file.Files.writeString(folder.resolve("02.plan.md"), "# 계획");
		SmAssistService service = new SmAssistService();
		SmAssistService.Scene scene = new SmAssistService.Scene();
		SmAssistService.Doc source = new SmAssistService.Doc();
		source.name = "02.plan.json";
		scene.docs.add(source);
		scene.workFolder = folder.toFile();
		assertEquals("# 계획", service.planOf(scene, "02.plan.md").text);
		assertEquals(null, service.planOf(scene, "03.none.md"));
		assertEquals(null, service.planOf(scene, ""));
	}

	/** 예시를 따라간 점검은 findings에 모은 것만 보인다. 모아 적지 않았으면 예시마다 적은 것을 버리지 않는다 */
	@Test
	void showsOneProblemOnceWhenExamplesAreWalked() {
		Map<String, Object> work = Map.of("did", "예시 하나", "then", "막힌다", "open", "막히면 안 된다", "fix", "");
		PlanCheck.Found found = new PlanCheck.Found();
		found.made = true;
		PlanCheck.add(found, Map.of("findings", List.of(Map.of("problem", "막힌다", "fix", "푼다", "why", "예시 하나")), "usual", List.of(work, work)));
		assertEquals(1, found.items.size());
		assertEquals(2, found.works.size());
		PlanCheck.Found scattered = new PlanCheck.Found();
		scattered.made = true;
		PlanCheck.add(scattered, Map.of("findings", List.of(), "usual", List.of(work)));
		assertEquals("막히면 안 된다", scattered.items.get(0).get("title"));
		assertTrue(SmAssistService.checkReply(List.of(), false, "", found).contains("예시 2가지"));
	}

	@Test
	void readsEveryDocumentOfThePlanOrNone(@TempDir Path work) throws Exception {
		Files.writeString(work.resolve("a.json"), "가");
		SmAssistService service = new SmAssistService();
		SmAssistService.Scene scene = new SmAssistService.Scene();
		scene.workFolder = work.toFile();
		assertEquals("가", service.planText(scene, List.of("a.json")));
		assertEquals("", service.planText(scene, List.of("a.json", "b.json")));
		assertEquals("", service.planText(scene, List.of()));
		Files.writeString(work.resolve("b.json"), "나");
		assertEquals("## a.json\n가\n\n## b.json\n나\n\n", service.planText(scene, List.of("a.json", "b.json")));
	}
}
