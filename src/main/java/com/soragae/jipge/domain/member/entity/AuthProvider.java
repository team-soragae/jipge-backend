package com.soragae.jipge.domain.member.entity;

/**
 * 소셜 로그인 제공자. {@code member_identities.provider} 컬럼의 CHECK 제약과 같은 값이며 문자열 이름 그대로 저장한다.
 *
 * <p>제공자를 추가할 때는 새 버전 마이그레이션에서 CHECK 제약을 먼저 넓혀야 한다. 그러지 않으면 새 값을 저장할 때
 * DB가 거부한다.
 */
public enum AuthProvider {

	/** 구글 OAuth. 제공자 계정 ID는 ID 토큰의 {@code sub}다. */
	GOOGLE

}
