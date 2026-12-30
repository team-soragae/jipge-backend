package com.soragae.jipge.domain.auth.history;

/** 로그인 결과. {@code login_histories.result} 컬럼의 CHECK 제약과 같은 값이다. */
public enum LoginResult {

	/** 로그인 상태를 시작했다. 약관 동의 전 회원도 포함한다. */
	SUCCESS,

	/** 제공자 인증, 회원 처리, 로그인 상태 시작 중 하나가 실패했다. */
	FAIL,

	/** 사용자가 제공자 화면에서 로그인을 취소했다. */
	CANCELED

}
