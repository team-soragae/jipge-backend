package com.soragae.jipge.domain.member.entity;

/**
 * 회원 권한. {@code members.role} 컬럼의 CHECK 제약과 같은 값이며 문자열 이름 그대로 저장한다.
 */
public enum MemberRole {

	/** 일반 회원. 가입하면 이 권한으로 시작한다. */
	USER,

	/** 관리자. 관리자 기능 접근을 허용한다. */
	ADMIN

}
