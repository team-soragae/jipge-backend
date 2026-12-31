package com.soragae.jipge.domain.auth.oauth2;

import java.io.IOException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import com.soragae.jipge.domain.auth.history.LoginHistoryService;
import com.soragae.jipge.domain.auth.history.LoginResult;
import com.soragae.jipge.domain.auth.oauth2.OAuth2LoginFailureHandler.LoginFailure;
import com.soragae.jipge.domain.auth.service.AuthSessionService;
import com.soragae.jipge.domain.auth.service.GuestLoginMigrator;
import com.soragae.jipge.domain.member.dto.LoginMember;
import com.soragae.jipge.domain.member.entity.MemberStatus;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 소셜 로그인에 성공하면 로그인 상태를 유지할 세션 JWT·리프레시 쿠키를 발급하고, 회원의 가입 단계에 맞는 화면으로
 * 보낸다(API 명세, REQ-002, D-08).
 *
 * <ul>
 *   <li>필수 약관에 아직 동의하지 않은 회원({@link MemberStatus#PENDING})은 약관 동의 화면({@value #CONSENT_PATH}).
 *       돌아갈 화면이 있으면 {@code ?returnTo=}로 넘겨, 동의를 마친 뒤 그 화면으로 돌아가게 한다.</li>
 *   <li>그 밖의 회원은 로그인 전에 보던 화면({@code returnTo}), 없으면 메인 화면</li>
 * </ul>
 *
 * <p>약관 동의 전 회원에게도 쿠키를 발급한다. 약관 동의 API의 권한이 "회원(PENDING 포함)"이기 때문이다. 쿠키 발급에
 * 실패하면(Valkey 장애 등) 로그인하지 못한 것이므로 로그인 화면에 {@link LoginFailure#OAUTH_FAILED}로 알린다. 원인과
 * 관계없이 사용자가 JSON 오류 화면을 보지 않도록 모든 실행 중 예외를 이렇게 처리하고, 다시 로그인하면 원래 화면으로
 * 돌아갈 수 있게 {@code returnTo}를 함께 넘긴다.
 *
 * <p>비회원으로 대화하다 로그인했으면 그 대화를 회원 계정으로 옮긴다({@link GuestLoginMigrator}). 옮기지 못해도 로그인은
 * 진행한다.
 *
 * <p>쿠키를 발급했으면 성공, 발급하지 못했으면 실패로 로그인 기록을 남긴다({@link LoginHistoryService}).
 */
@Component
public class OAuth2LoginSuccessHandler implements AuthenticationSuccessHandler {

	/** 첫 로그인 약관 동의 화면 경로(API 명세 S04). */
	static final String CONSENT_PATH = "/consent";

	private static final Logger log = LoggerFactory.getLogger(OAuth2LoginSuccessHandler.class);

	private final AuthSessionService authSessionService;

	private final GuestLoginMigrator guestLoginMigrator;

	private final LoginHistoryService loginHistoryService;

	private final LoginRedirector loginRedirector;

	public OAuth2LoginSuccessHandler(AuthSessionService authSessionService, GuestLoginMigrator guestLoginMigrator,
			LoginHistoryService loginHistoryService, LoginRedirector loginRedirector) {
		this.authSessionService = authSessionService;
		this.guestLoginMigrator = guestLoginMigrator;
		this.loginHistoryService = loginHistoryService;
		this.loginRedirector = loginRedirector;
	}

	@Override
	public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
			Authentication authentication) throws IOException {
		if (!(authentication instanceof OAuth2AuthenticationToken token)
				|| !(authentication.getPrincipal() instanceof LoginMemberOidcUser user)) {
			throw new IllegalStateException("Unexpected social login principal: "
					+ authentication.getPrincipal().getClass().getName());
		}
		LoginMember loginMember = user.getLoginMember();
		String returnTo = ReturnToAuthorizationRequestResolver.consumeReturnTo(request);
		String target = (loginMember.status() == MemberStatus.PENDING) ? consentPath(returnTo) : returnTo;

		try {
			this.authSessionService.start(request, response, loginMember.memberId(), loginMember.role(), loginMember.status());
		}
		catch (RuntimeException ex) {
			log.error("Social login failed: could not start session, memberId={}", loginMember.memberId(), ex);
			this.loginHistoryService.record(request, token.getAuthorizedClientRegistrationId(), loginMember.memberId(),
					LoginResult.FAIL);
			this.loginRedirector.redirect(request, response,
					OAuth2LoginFailureHandler.loginPath(LoginFailure.OAUTH_FAILED, returnTo));
			return;
		}
		this.guestLoginMigrator.moveConversation(request, loginMember.memberId(), returnTo);
		this.loginHistoryService.record(request, token.getAuthorizedClientRegistrationId(), loginMember.memberId(),
				LoginResult.SUCCESS);

		log.info("Social login succeeded: memberId={}, status={}, newlyRegistered={}", loginMember.memberId(),
				loginMember.status(), loginMember.newlyRegistered());
		this.loginRedirector.redirect(request, response, target);
	}

	/** 약관 동의 화면 경로. 돌아갈 화면이 메인이 아니면 {@code returnTo} 쿼리로 넘긴다(이미 검증한 상대 경로). */
	static String consentPath(String returnTo) {
		return ReturnPaths.withReturnTo(CONSENT_PATH, returnTo);
	}

}
