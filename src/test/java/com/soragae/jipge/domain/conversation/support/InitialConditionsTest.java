package com.soragae.jipge.domain.conversation.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.soragae.jipge.domain.member.dto.HousingProfileSnapshot;
import com.soragae.jipge.domain.member.entity.MaritalStatus;

import tools.jackson.databind.json.JsonMapper;

/** 프로필 값 중 조건과 의미가 같은 것만 새 대화의 조건으로 옮기는지 검증한다. */
class InitialConditionsTest {

	@Test
	void 희망_지역이_시군구_코드면_조건에_넣는다() {
		assertThat(InitialConditions.from(profileOf("11680")))
			.isEqualTo(new JsonMapper().readTree("""
					{"region":{"sigunguCodes":["11680"]}}"""));
	}

	@ParameterizedTest
	@ValueSource(strings = { "1168010100", "1168", "11-68", "" })
	void 희망_지역이_시군구_코드가_아니면_조건에_넣지_않는다(String regionCode) {
		assertThat(InitialConditions.from(profileOf(regionCode)).isEmpty()).isTrue();
	}

	@ParameterizedTest
	@EnumSource(MaritalStatus.class)
	void 혼인_상태를_판정_조건과_같은_값으로_넣는다(MaritalStatus maritalStatus) {
		HousingProfileSnapshot profile = new HousingProfileSnapshot(1, null, null, null, null, null, null, null, null,
				null, null, null, null, null, maritalStatus, null);

		assertThat(InitialConditions.from(profile).at("/person/maritalStatus").asString())
			.isEqualTo(maritalStatus.name());
	}

	private static HousingProfileSnapshot profileOf(String regionCode) {
		return new HousingProfileSnapshot(1, regionCode, null, null, null, null, null, null, null, null, null, null,
				null, null, null, null);
	}

}
