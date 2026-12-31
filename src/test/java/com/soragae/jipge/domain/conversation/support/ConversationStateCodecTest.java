package com.soragae.jipge.domain.conversation.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.soragae.jipge.global.crypto.SensitiveDataCipher;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 대화 상태의 소득·자산만 암호화되고 그대로 되돌아오는지 검증한다. 값은 모두 합성 데이터다. */
class ConversationStateCodecTest {

	private static final String STATE = """
			{"conditions":{"budget":{"monthlyRentMaxKrw":600000},"income":{"householdMonthlyKrw":2512345},
			"asset":{"generalKrw":31234567,"ownsHome":false},
			"originHousehold":{"size":4,"monthlyIncomeKrw":6123456,"totalAssetsKrw":412345678},
			"benefit":{"basicLivelihoodRecipient":true,"housingBenefitRentKrw":298765}},
			"shownResults":[],"pendingQuestion":null,"summary":null,"profileSaveAsked":["income.householdMonthlyKrw"]}""";

	private final JsonMapper jsonMapper = new JsonMapper();

	private final ConversationStateCodec codec = new ConversationStateCodec(new SensitiveDataCipher(new byte[32]),
			jsonMapper);

	@Test
	void 소득_자산_원가구_수급_정보만_암호화하고_되돌리면_원래_상태와_같다() {
		JsonNode state = jsonMapper.readTree(STATE);

		String stored = codec.encode("c_1", state);

		assertThat(stored)
			.doesNotContain("2512345", "31234567", "ownsHome", "6123456", "412345678", "basicLivelihood", "298765")
			.contains("\"monthlyRentMaxKrw\":600000");
		assertThat(codec.decode("c_1", stored)).isEqualTo(state);
		// 넘겨받은 상태는 바꾸지 않는다
		assertThat(state).isEqualTo(jsonMapper.readTree(STATE));
	}

	@Test
	void 같은_조건은_암호문이_달라도_되돌려_비교하면_바뀌지_않은_것이다() {
		JsonNode state = jsonMapper.readTree(STATE);
		String first = codec.encode("c_1", state);
		String second = codec.encode("c_1", state);

		assertThat(first).isNotEqualTo(second);
		assertThat(ConversationStates.conditionsChanged(codec.decode("c_1", first), codec.decode("c_1", second)))
			.isFalse();
	}

	@Test
	void 다른_대화의_암호문은_읽을_수_없다() {
		String stored = codec.encode("c_1", jsonMapper.readTree(STATE));

		assertThatThrownBy(() -> codec.decode("c_2", stored)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void 조건이_없거나_비어_있거나_암호화_전에_저장한_값도_읽는다() {
		for (String json : new String[] { "{}", "{\"conditions\":null}", "{\"conditions\":{\"income\":null}}" }) {
			JsonNode state = jsonMapper.readTree(json);
			assertThat(codec.decode("c_1", codec.encode("c_1", state))).isEqualTo(state);
		}
		assertThat(codec.decode("c_1", STATE)).isEqualTo(jsonMapper.readTree(STATE));
	}

}
