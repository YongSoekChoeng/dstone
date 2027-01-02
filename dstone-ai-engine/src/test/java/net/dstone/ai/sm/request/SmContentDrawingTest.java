package net.dstone.ai.sm.request;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * <pre>
 * 도우미가 그린 화면 모습을 말풍선에 보이고, 사용자가 확인할 때까지 '확인 필요'로 두는지 봅니다.
 * </pre>
 */
class SmContentDrawingTest {

	private static final String FIRST = "목록에 합계를 넣는다.\n\n[목록 화면]\n이름  합계\n가    10";
	private static final String SECOND = "목록에 합계를 넣는다.\n\n[목록 화면]\n이름  합계\n가    10\n  나  5";

	private final Map<String, Object> content = SmContent.create(SmContent.TALK);

	@Test
	void 바탕으로_삼은_화면과_그_화면에_없던_이름을_적어_두고_화면이_보낸_값은_쓰지_않는다() {
		List<Object> changes = this.desired("add", "바꾼다.\n\n[목록]\n이름 | 취소\n가 | [되돌리기]");
		SmContent.apply(this.content, changes);
		SmContent.rememberScreens(this.content, changes, List.of("a.jsp", "없는.jsp"), List.of(Map.of("path", "a.jsp", "content", "<h1>목록</h1> 이름, 취소일자"), Map.of("path", "b.jsp", "content", "되돌리기")));
		Map<String, Object> item = SmContent.items(this.content).get(0);
		assertThat(SmContent.screens(item)).containsExactly("a.jsp");
		assertThat(item.get("news")).isEqualTo(List.of("취소", "가", "되돌리기"));

		Map<String, Object> sent = new LinkedHashMap<String, Object>(item);
		sent.put("screens", List.of("/etc/passwd"));
		Map<String, Object> saved = SmContent.normalize(Map.of("items", List.of(sent)), this.content);
		assertThat(SmContent.screens(SmContent.items(saved).get(0))).containsExactly("a.jsp");

		// 맞다고 확인만 하면 표시가 그대로 남는다
		SmContent.rememberScreens(this.content, this.desired("confirm", null), List.of(), List.of());
		assertThat(SmContent.screens(item)).containsExactly("a.jsp");

		// 바탕이 없는 그림으로 바꾸면 지난 표시는 지운다
		SmContent.rememberScreens(this.content, changes, List.of(), List.of());
		assertThat(SmContent.screens(item)).isEmpty();
	}

	@Test
	void 새로_그린_모습은_말풍선에_보이고_확인_필요로_남는다() {
		List<Object> changes = this.desired("add", FIRST);
		assertThat(SmContent.withDrawing("그려 보았습니다.", this.content, changes)).isEqualTo("그려 보았습니다.\n\n[목록 화면]\n이름  합계\n가    10");
		SmContent.apply(this.content, changes);
		assertThat(this.field().get("status")).isEqualTo(SmContent.ASSUMED);
	}

	@Test
	void 확인하면_값은_그대로_두고_상태만_바꾼다() {
		SmContent.apply(this.content, this.desired("add", FIRST));
		assertThat(SmContent.apply(this.content, this.desired("confirm", null))).containsExactly("R-01.desired");
		assertThat(this.field().get("status")).isEqualTo(SmContent.CONFIRMED);
		assertThat(this.field().get("text")).isEqualTo(FIRST);
	}

	@Test
	void 확인한_뒤에_고쳐_그리면_다시_확인받는다() {
		SmContent.apply(this.content, this.desired("add", FIRST));
		SmContent.apply(this.content, this.desired("confirm", null));
		List<Object> changes = this.desired("update", SECOND);
		assertThat(SmContent.withDrawing("고쳤습니다.", this.content, changes)).contains("  나  5");
		SmContent.apply(this.content, changes);
		assertThat(this.field().get("status")).isEqualTo(SmContent.ASSUMED);
	}

	@Test
	void 같은_모습을_다시_쓰면_또_보이지_않고_확인도_받아들인다() {
		SmContent.apply(this.content, this.desired("add", FIRST));
		List<Object> changes = this.desired("update", FIRST.replace("    ", "  "));
		assertThat(SmContent.withDrawing("확인했습니다.", this.content, changes)).isEqualTo("확인했습니다.");
		SmContent.apply(this.content, changes);
		assertThat(this.field().get("status")).isEqualTo(SmContent.CONFIRMED);
	}

	@Test
	void 화면_모습이_없는_값은_전처럼_AI의_판단을_따른다() {
		List<Object> changes = this.desired("add", "8시 전에 온다. [저장] 단추는 그대로 둔다.");
		assertThat(SmContent.withDrawing("정리했습니다.", this.content, changes)).isEqualTo("정리했습니다.");
		SmContent.apply(this.content, changes);
		assertThat(this.field().get("status")).isEqualTo(SmContent.CONFIRMED);
	}

	@Test
	void 단추_줄보다_위에_있는_화면도_빠짐없이_보인다() {
		// 사용자가 화면 이름을 다른 괄호로 적거나 아예 적지 않아도, 단추([등록])에서 시작하지 않는다
		String angle = "<목록>\n이름 / 날짜\n가 / 1월\n  ↳ 나 / 2월\n\n[등록]\n\n<상세 팝업>\n이름: 가\n\n[수정][삭제]";
		assertThat(SmContent.drawing("목록이 바뀐다.\n\n" + angle)).isEqualTo(angle);
		assertThat(SmContent.drawing("목록이 바뀐다.\r\n\r\n이름 / 날짜\r\n가 / 1월\r\n\r\n[등록]")).isEqualTo("이름 / 날짜\r\n가 / 1월\r\n\r\n[등록]");
		assertThat(SmContent.drawing("<목록>\n이름\n\n[등록]")).isEqualTo("<목록>\n이름\n\n[등록]");
	}

	@Test
	void 문단만_나뉜_글은_그림이_아니다() {
		assertThat(SmContent.drawing("20건씩 보인다.\n\n[저장] 단추는 그대로 둔다.")).isEmpty();
	}

	@Test
	void 빈_칸을_확인하라는_답은_무시한다() {
		assertThat(SmContent.apply(this.content, this.desired("confirm", null))).isEmpty();
	}

	private List<Object> desired(String op, String value) {
		Map<String, Object> change = new LinkedHashMap<String, Object>();
		change.put("op", op);
		change.put("itemId", "R-01");
		change.put("field", "desired");
		change.put("value", value);
		change.put("status", SmContent.CONFIRMED);
		return List.<Object>of(change);
	}

	private Map<String, Object> field() {
		return SmContent.field(SmContent.items(this.content).get(0), "desired");
	}

}
