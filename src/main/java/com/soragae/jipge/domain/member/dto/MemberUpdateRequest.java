package com.soragae.jipge.domain.member.dto;

import org.hibernate.validator.constraints.CodePointLength;
import org.jspecify.annotations.Nullable;

import com.soragae.jipge.domain.member.entity.MemberProfile;

import jakarta.validation.constraints.Pattern;

/**
 * 내 정보 수정 요청({@code PATCH /api/v1/me}). 보내지 않은 항목은 {@code null}이며 저장된 값을 그대로 둔다.
 *
 * <p>닉네임 기준은 {@link MemberProfile#changeNickname(String)}과 같다. 여기서 걸러야 500이 아니라 422로 응답한다.
 *
 * @param nickname 새 닉네임. 공백만으로 이루어질 수 없으며, 길이는 코드 포인트 수로 센다.
 * @param onboardingCompleted {@code true}면 첫 로그인 온보딩을 마친 것으로 기록한다.
 */
public record MemberUpdateRequest(
		@Pattern(regexp = NOT_BLANK, flags = Pattern.Flag.DOTALL, message = "공백일 수 없습니다") @CodePointLength(
				max = MemberProfile.NICKNAME_MAX_LENGTH) @Nullable String nickname,
		@Nullable Boolean onboardingCompleted) {

	/**
	 * {@link String#isBlank()}가 아닌 문자열. {@code @NotBlank}는 보내지 않은 항목({@code null})도 거부하고, 전각 공백처럼
	 * {@code isBlank()}가 공백으로 보는 문자를 통과시키므로 쓰지 않는다.
	 */
	private static final String NOT_BLANK = "\\p{javaWhitespace}*+\\P{javaWhitespace}.*";

}
