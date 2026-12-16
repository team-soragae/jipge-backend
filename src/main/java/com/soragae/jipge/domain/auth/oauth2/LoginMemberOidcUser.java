package com.soragae.jipge.domain.auth.oauth2;

import java.io.Serial;

import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import com.soragae.jipge.domain.member.dto.LoginMember;

/**
 * 제공자가 확인한 OIDC 사용자에 우리 서비스의 회원 정보를 더한 로그인 결과. 로그인 성공 처리에서 회원 ID와 가입 단계를
 * 꺼내 쓰며, 이 객체는 콜백 요청 안에서만 쓰고 세션에 보관하지 않는다.
 */
public class LoginMemberOidcUser extends DefaultOidcUser {

	@Serial
	private static final long serialVersionUID = 1L;

	private final transient LoginMember loginMember;

	public LoginMemberOidcUser(OidcUser oidcUser, LoginMember loginMember) {
		super(oidcUser.getAuthorities(), oidcUser.getIdToken(), oidcUser.getUserInfo(), IdTokenClaimNames.SUB);
		this.loginMember = loginMember;
	}

	public LoginMember getLoginMember() {
		return this.loginMember;
	}

}
