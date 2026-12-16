package com.soragae.jipge.domain.auth.oauth2;

import java.io.IOException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import com.soragae.jipge.domain.member.dto.LoginMember;
import com.soragae.jipge.domain.member.entity.MemberStatus;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 소셜 로그인에 성공하면 회원의 가입 단계에 맞는 화면으로 보낸다(API 명세, REQ-002).
 *
 * <ul>
 *   <li>필수 약관에 아직 동의하지 않은 회원({@link MemberStatus#PENDING})은 약관 동의 화면({@value #CONSENT_PATH})</li>
 *   <li>그 밖의 회원은 로그인 전에 보던 화면({@code returnTo}), 없으면 메인 화면</li>
 * </ul>
 *
 * <p>로그인 상태를 유지할 세션 JWT·리프레시 쿠키 발급은 #9에서 이 처리 안에 추가한다.
 */
@Component
public class OAuth2LoginSuccessHandler implements AuthenticationSuccessHandler {

	/** 첫 로그인 약관 동의 화면 경로(API 명세 S04). */
	static final String CONSENT_PATH = "/consent";

	private static final Logger log = LoggerFactory.getLogger(OAuth2LoginSuccessHandler.class);

	private final LoginRedirector loginRedirector;

	public OAuth2LoginSuccessHandler(LoginRedirector loginRedirector) {
		this.loginRedirector = loginRedirector;
	}

	@Override
	public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
			Authentication authentication) throws IOException {
		if (!(authentication.getPrincipal() instanceof LoginMemberOidcUser user)) {
			throw new IllegalStateException("Unexpected social login principal: "
					+ authentication.getPrincipal().getClass().getName());
		}
		LoginMember loginMember = user.getLoginMember();
		String returnTo = ReturnToAuthorizationRequestResolver.consumeReturnTo(request);
		String target = (loginMember.status() == MemberStatus.PENDING) ? CONSENT_PATH : returnTo;

		log.info("Social login succeeded: memberId={}, status={}, newlyRegistered={}", loginMember.memberId(),
				loginMember.status(), loginMember.newlyRegistered());
		this.loginRedirector.redirect(request, response, target);
	}

}
