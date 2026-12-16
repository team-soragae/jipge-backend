package com.soragae.jipge.domain.member.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * {@link MemberProfile}의 닉네임 제약을 검증한다. DB({@code VARCHAR(30)})가 거부하기 전에 엔티티에서 막는지 확인한다.
 */
class MemberProfileTest {

	@Test
	void 닉네임은_최대_길이까지_저장할_수_있다() {
		// given
		String nickname = "가".repeat(MemberProfile.NICKNAME_MAX_LENGTH);

		// when
		MemberProfile profile = new MemberProfile(Member.createPending(), nickname, null, null);

		// then
		assertThat(profile.getNickname()).isEqualTo(nickname);
	}

	@Test
	void 닉네임_길이는_UTF16_길이가_아니라_문자_수로_센다() {
		// given: 이모지는 Java 문자열 길이로 2이지만 DB는 1자로 센다
		String nickname = "😀".repeat(MemberProfile.NICKNAME_MAX_LENGTH);

		// when
		MemberProfile profile = new MemberProfile(Member.createPending(), nickname, null, null);

		// then
		assertThat(profile.getNickname()).hasSize(MemberProfile.NICKNAME_MAX_LENGTH * 2);
	}

	@Test
	void 최대_길이를_넘는_닉네임은_거부한다() {
		// given
		String nickname = "가".repeat(MemberProfile.NICKNAME_MAX_LENGTH + 1);

		// when / then
		assertThatThrownBy(() -> new MemberProfile(Member.createPending(), nickname, null, null))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", " ", "\t" })
	void 비어_있는_닉네임은_거부한다(String nickname) {
		// when / then
		assertThatThrownBy(() -> new MemberProfile(Member.createPending(), nickname, null, null))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void 닉네임을_바꿀_때도_같은_제약을_적용한다() {
		// given
		MemberProfile profile = new MemberProfile(Member.createPending(), "집게", null, null);

		// when
		profile.changeNickname("소라게");

		// then
		assertThat(profile.getNickname()).isEqualTo("소라게");
		assertThatThrownBy(() -> profile.changeNickname(" ")).isInstanceOf(IllegalArgumentException.class);
	}

}
