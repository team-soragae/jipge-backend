package com.soragae.jipge.domain.member.entity;

/**
 * 약관 유형. {@code terms.type} 컬럼의 CHECK 제약과 같은 값이며 문자열 이름 그대로 저장한다.
 *
 * <p>선언 순서가 약관 목록의 표시 순서다.
 */
public enum TermsType {

	/** 서비스 이용약관(필수). */
	SERVICE,

	/** 개인정보 수집·이용 동의(필수). */
	PRIVACY,

	/** 만 14세 이상 확인(필수). 약관 본문이 없다. 동의하지 않으면 회원을 삭제한다. */
	AGE_14,

	/** 민감정보(소득·자산) 수집·이용 동의(선택). 소득·자산을 처음 저장할 때 받고 철회할 수 있다. */
	SENSITIVE

}
