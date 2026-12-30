package com.soragae.jipge.domain.auth.web;

/**
 * 요청을 보낸 회원 또는 비회원. 권한이 "회원·비회원"인 API의 Controller 파라미터로 선언한다
 * ({@link CurrentMemberArgumentResolver}).
 *
 * <pre>{@code
 * switch (user) {
 *   case CurrentMember member -> service.create(member.requireActive().memberId());
 *   case CurrentGuest guest -> guestService.create(guest.guestId());
 * }
 * }</pre>
 */
public sealed interface CurrentUser permits CurrentMember, CurrentGuest {

}
