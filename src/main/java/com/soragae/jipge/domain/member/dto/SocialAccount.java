package com.soragae.jipge.domain.member.dto;

import org.jspecify.annotations.Nullable;

import com.soragae.jipge.domain.member.entity.AuthProvider;

/**
 * 소셜 로그인 제공자가 확인해 준 계정 정보. 가입할 때 회원 프로필의 초기값으로 쓴다.
 *
 * <p>제공자가 준 값은 길이·형식을 보장하지 않으므로, 회원 도메인이 저장하기 전에 정리한다
 * ({@link com.soragae.jipge.domain.member.service.MemberRegistrationService} 참고).
 *
 * @param provider 소셜 로그인 제공자
 * @param providerUid 제공자가 발급한 계정 고유 ID(구글은 ID 토큰의 {@code sub})
 * @param name 계정 이름. 제공자가 주지 않으면 {@code null}이다.
 * @param email 제공자가 소유를 확인한 이메일. 확인되지 않았거나 없으면 {@code null}이다.
 * @param profileImageUrl 프로필 이미지 주소. 저장하지 않는다. 없으면 {@code null}이다.
 */
public record SocialAccount(AuthProvider provider, String providerUid, @Nullable String name, @Nullable String email,
		@Nullable String profileImageUrl) {

	/** 로그에는 계정 식별값과 개인정보를 남기지 않도록 제공자 이름만 노출한다. */
	@Override
	public String toString() {
		return "SocialAccount[provider=" + provider + "]";
	}

}
