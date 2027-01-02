package net.dstone.ai.sm.run;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

/** 요구 명세 원본에서 확정하기 전에 보일 것을 뽑는지 확인합니다. */
class SpecPlanTest {

	private final ObjectMapper json = new ObjectMapper();

	@Test
	void 화면마다_부탁한_말과_모습을_묶고_요청서에_없는_것은_따로_모은다() throws Exception {
		Map<String, Object> plan = SpecPlan.of(this.json.readValue("""
			{"questions": [{"id": "Q-01", "text": "문구는?", "default": "지울까요?"}],
			 "screens": [{"id": "S-01", "name": "목록", "controls": [{"label": "조회", "kind": "버튼", "rule": null, "basis": "명시"}, {"label": "줄 수", "kind": "글", "rule": "20줄", "basis": "추정"}]},
			             {"id": "S-02", "name": "안 바뀌는 화면", "controls": []}],
			 "behaviors": [{"id": "B-01", "screen": "S-01", "when": "열 때", "then": "보인다", "view": "  들여쓴 줄", "basis": "명시", "quote": "보여 주세요"},
			               {"id": "B-02", "screen": "S-01", "when": "지울 때", "then": "묻는다", "view": "", "basis": "추정", "quote": "", "fromQuestions": ["Q-01"]},
			               {"id": "B-03", "screen": "S-01", "when": "거절할 때", "then": "그대로다", "basis": "함축", "quote": "보여 주세요"},
			               {"id": "B-04", "screen": null, "when": "밤마다", "then": "모은다", "basis": "명시"}]}""", Map.class));
		String screens = this.json.writeValueAsString(plan.get("screens"));
		assertThat(screens).isEqualTo("[{\"name\":\"목록\",\"said\":[\"보여 주세요\"],\"views\":[{\"text\":\"  들여쓴 줄\",\"buttons\":[\"조회\"]}],"
			+ "\"does\":[{\"when\":\"열 때\",\"then\":\"보인다\"},{\"when\":\"지울 때\",\"then\":\"묻는다\"},{\"when\":\"거절할 때\",\"then\":\"그대로다\"}]},"
			+ "{\"name\":\"화면 밖에서 하는 일\",\"said\":[],\"views\":[],\"does\":[{\"when\":\"밤마다\",\"then\":\"모은다\"}]}]");
		assertThat(this.json.writeValueAsString(plan.get("assumed")))
			.isEqualTo("[{\"text\":\"문구는?\\n→ 지울까요?\"},{\"text\":\"목록의 줄 수: 20줄\"},{\"text\":\"거절할 때\\n→ 그대로다\"}]");
	}

	@Test
	void 빈_명세면_빈_목록이다() {
		assertThat(SpecPlan.of(Map.of()).toString()).isEqualTo("{screens=[], assumed=[]}");
	}
}
