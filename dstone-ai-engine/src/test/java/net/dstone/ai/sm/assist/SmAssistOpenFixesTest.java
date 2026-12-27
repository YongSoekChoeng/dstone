package net.dstone.ai.sm.assist;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * 현업요청 검토의 도우미가 분석 문서에 고칠 것이 있다고 했는데 아직 그대로인지 가리는지 확인합니다(SmAssistService.openFixesOf, 서버 없음).
 * [설계 시작]은 이 목록이 있으면 확인 창에서 먼저 보여 줍니다. 2026-12-28 담당자와 확인한 사실이 대화에만 남고 설계로 가지 않았습니다.
 * </pre>
 */
class SmAssistOpenFixesTest {

	@Test
	void 고칠_것이_있다고_한_뒤_문서가_그대로면_그_목록을_돌려준다() {
		List<Map<String, Object>> messages = List.of(this.user("그런 사용자는 없어요"),
			this.assistant(List.of("요구 명세에서 그 사용자를 다룬 행동을 뺄 것"), Map.of("01.spec.md", "h1")));

		assertThat(SmAssistService.openFixesOf(messages, Map.of("01.spec.md", "h1"))).containsExactly("요구 명세에서 그 사용자를 다룬 행동을 뺄 것");
	}

	@Test
	void 그_뒤로_분석_문서가_바뀌었으면_고친_것으로_본다() {
		List<Map<String, Object>> messages = List.of(this.assistant(List.of("행동을 뺄 것"), Map.of("01.spec.md", "h1", "02.impact.md", "i1")));

		assertThat(SmAssistService.openFixesOf(messages, Map.of("01.spec.md", "h2", "02.impact.md", "i1"))).isEmpty();
	}

	@Test
	void 가장_최근_답이_고칠_것_없음이면_빈_목록이다() {
		List<Map<String, Object>> messages = List.of(this.assistant(List.of("행동을 뺄 것"), Map.of("01.spec.md", "h1")),
			this.assistant(List.of(), Map.of("01.spec.md", "h1")));

		assertThat(SmAssistService.openFixesOf(messages, Map.of("01.spec.md", "h1"))).isEmpty();
	}

	@Test
	void 실패한_답과_사람의_말은_건너뛰고_앞의_답을_본다() {
		Map<String, Object> failed = new LinkedHashMap<String, Object>();
		failed.put("role", "assistant");
		failed.put("kind", "failed");
		failed.put("detail", Map.of());
		List<Map<String, Object>> messages = new ArrayList<Map<String, Object>>();
		messages.add(this.assistant(List.of("행동을 뺄 것"), Map.of("01.spec.md", "h1")));
		messages.add(failed);
		messages.add(this.user("고쳤나요?"));

		assertThat(SmAssistService.openFixesOf(messages, Map.of("01.spec.md", "h1"))).containsExactly("행동을 뺄 것");
	}

	private Map<String, Object> user(String body) {
		Map<String, Object> message = new LinkedHashMap<String, Object>();
		message.put("role", "user");
		message.put("kind", "chat");
		message.put("body", body);
		message.put("detail", Map.of());
		return message;
	}

	private Map<String, Object> assistant(List<String> fixes, Map<String, String> hashes) {
		Map<String, Object> detail = new LinkedHashMap<String, Object>();
		detail.put("documentFixes", fixes);
		detail.put("docHashes", hashes);
		Map<String, Object> message = new LinkedHashMap<String, Object>();
		message.put("role", "assistant");
		message.put("kind", "chat");
		message.put("detail", detail);
		return message;
	}

}
