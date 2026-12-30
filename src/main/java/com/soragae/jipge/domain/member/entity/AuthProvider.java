package com.soragae.jipge.domain.member.entity;

import java.util.Arrays;
import java.util.Optional;

/**
 * 소셜 로그인 제공자. {@code member_identities.provider} 컬럼의 CHECK 제약과 같은 값이며 문자열 이름 그대로 저장한다.
 *
 * <p>제공자를 추가할 때는 새 버전 마이그레이션에서 CHECK 제약을 먼저 넓혀야 한다. 그러지 않으면 새 값을 저장할 때
 * DB가 거부한다.
 */
public enum AuthProvider {

	/** 구글 OAuth. 제공자 계정 ID는 ID 토큰의 {@code sub}다. */
	GOOGLE;

	/** 로그인 주소에 쓰는 제공자 이름({@code google})에 해당하는 값을 찾는다. 지원하지 않는 이름이면 비어 있다. */
	public static Optional<AuthProvider> fromRegistrationId(String registrationId) {
		return Arrays.stream(values()).filter((provider) -> provider.name().equalsIgnoreCase(registrationId)).findFirst();
	}

}
