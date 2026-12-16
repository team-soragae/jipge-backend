package com.soragae.jipge.domain.member.entity;

/**
 * 회원 가입 단계. {@code members.status} 컬럼의 CHECK 제약과 같은 값이며 문자열 이름 그대로 저장한다.
 */
public enum MemberStatus {

	/** 첫 로그인으로 자동 가입했지만 필수 약관에 아직 모두 동의하지 않은 상태다. 동의 화면으로 보낸다. */
	PENDING,

	/** 필수 약관 3종(SERVICE, PRIVACY, AGE_14)에 모두 동의해 서비스를 이용할 수 있는 상태다. */
	ACTIVE

}
