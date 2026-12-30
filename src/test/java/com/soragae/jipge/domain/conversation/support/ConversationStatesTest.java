package com.soragae.jipge.domain.conversation.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.soragae.jipge.domain.conversation.support.ConversationStates.ShownResult;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 결과 카드를 {@code shownResults}에 합치는 규칙을 검증한다. */
class ConversationStatesTest {

	private static final ShownResult REPORT = new ShownResult("cmp_1", "res_1", "RiskReportCard", 3);

	private final JsonMapper jsonMapper = new JsonMapper();

	@Test
	void 목록_뒤에_더하고_원래_상태는_바꾸지_않는다() {
		// given
		JsonNode state = jsonMapper.readTree("{\"shownResults\":[{\"componentId\":\"cmp_0\"}]}");

		// when
		JsonNode merged = ConversationStates.withShownResults(state, List.of(REPORT, REPORT));

		// then
		assertThat(merged).isEqualTo(jsonMapper.readTree("""
				{"shownResults":[{"componentId":"cmp_0"},
				 {"componentId":"cmp_1","resultId":"res_1","type":"RiskReportCard","stateVersion":3}]}"""));
		assertThat(state.get("shownResults")).hasSize(1);
	}

	@Test
	void 목록이_없거나_null이면_새로_만든다() {
		for (String state : List.of("{}", "{\"shownResults\":null}")) {
			assertThat(ConversationStates.withShownResults(jsonMapper.readTree(state), List.of(REPORT)).get("shownResults"))
				.hasSize(1);
		}
	}

	@Test
	void 목록이_배열이_아니거나_더할_카드가_없으면_그대로_둔다() {
		JsonNode unknown = jsonMapper.readTree("{\"shownResults\":{\"a\":1}}");
		JsonNode empty = jsonMapper.readTree("{\"conditions\":{}}");

		assertThat(ConversationStates.withShownResults(unknown, List.of(REPORT))).isEqualTo(unknown);
		assertThat(ConversationStates.withShownResults(empty, List.of())).isEqualTo(empty);
	}

}
