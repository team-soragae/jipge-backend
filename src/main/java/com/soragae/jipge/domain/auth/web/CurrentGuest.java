package com.soragae.jipge.domain.auth.web;

/**
 * 비회원 쿠키를 보낸 비회원. 세션이 아직 유효한지는 확인하지 않은 값이므로, 비회원 데이터를 읽는 서비스가 확인한다.
 *
 * @param guestId 쿠키에 담긴 비회원 ID. 이 값을 아는 사람이 비회원 본인으로 처리되므로 로그에 남기지 않는다.
 */
public record CurrentGuest(String guestId) implements CurrentUser {

	@Override
	public String toString() {
		return "CurrentGuest[]";
	}

}
