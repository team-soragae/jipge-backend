package com.soragae.jipge.domain.auth.oauth2;

import java.io.IOException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;

import com.soragae.jipge.domain.auth.history.LoginHistoryService;
import com.soragae.jipge.domain.auth.history.LoginResult;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 소셜 로그인이 취소되거나 실패하면 로그인 화면으로 보내고, 프론트엔드가 안내 문구를 고를 수 있게 사유를 쿼리로 알린다
 * (API 명세 오류 표, 정책정의서 13절).
 *
 * <ul>
 *   <li>사용자가 제공자 화면에서 동의를 거부하면 제공자가 {@code error=access_denied}로 콜백한다 →
 *       {@link LoginFailure#OAUTH_CANCELED}</li>
 *   <li>그 밖의 실패(인증 요청을 찾을 수 없음, 토큰 교환·ID 토큰 검증 실패, 회원 조회·가입 실패) →
 *       {@link LoginFailure#OAUTH_FAILED}</li>
 * </ul>
 *
 * <p>로그인을 시작할 때 보관한 돌아갈 화면이 있으면 {@code returnTo}로 함께 넘긴다. 사용자가 다시 로그인하면 원래 보던
 * 화면으로 돌아갈 수 있다.
 *
 * <p>취소와 실패를 로그인 기록에 남긴다. 이 시점에는 어느 회원인지 알 수 없어 회원 없이 저장한다.
 */
@Component
public class OAuth2LoginFailureHandler implements AuthenticationFailureHandler {

	/** 로그인 화면 경로(API 명세 S06). */
	static final String LOGIN_PATH = "/login";

	private static final Logger log = LoggerFactory.getLogger(OAuth2LoginFailureHandler.class);

	private final LoginHistoryService loginHistoryService;

	private final LoginRedirector loginRedirector;

	public OAuth2LoginFailureHandler(LoginHistoryService loginHistoryService, LoginRedirector loginRedirector) {
		this.loginHistoryService = loginHistoryService;
		this.loginRedirector = loginRedirector;
	}

	@Override
	public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
			AuthenticationException exception) throws IOException {
		String errorCode = (exception instanceof OAuth2AuthenticationException oauth2Exception)
				? oauth2Exception.getError().getErrorCode() : exception.getClass().getSimpleName();
		LoginFailure failure = OAuth2ErrorCodes.ACCESS_DENIED.equals(errorCode) ? LoginFailure.OAUTH_CANCELED
				: LoginFailure.OAUTH_FAILED;

		// 오류 설명(description)에는 제공자가 돌려준 값이 섞일 수 있어 남기지 않고 오류 코드만 기록한다.
		log.warn("Social login failed: reason={}, oauth2Error={}", failure, errorCode);
		this.loginHistoryService.record(request, registrationIdOf(request), null,
				(failure == LoginFailure.OAUTH_CANCELED) ? LoginResult.CANCELED : LoginResult.FAIL);
		String returnTo = ReturnToAuthorizationRequestResolver.consumeReturnTo(request);
		this.loginRedirector.redirect(request, response, loginPath(failure, returnTo));
	}

	/** 콜백 주소({@code /api/v1/auth/oauth2/callback/google})의 마지막 부분이 제공자 이름이다. */
	private static String registrationIdOf(HttpServletRequest request) {
		String uri = request.getRequestURI();
		return uri.substring(uri.lastIndexOf('/') + 1);
	}

	/** 로그인 화면 경로. 실패 사유를 {@code error}로, 메인이 아닌 돌아갈 화면을 {@code returnTo}로 붙인다. */
	static String loginPath(LoginFailure failure, String returnTo) {
		return ReturnPaths.withReturnTo(LOGIN_PATH + "?error=" + failure.name(), returnTo);
	}

	/** 로그인 실패 사유. 로그인 화면의 {@code error} 쿼리 값이며 API 명세의 오류 코드와 같다. */
	public enum LoginFailure {

		/** 사용자가 로그인을 취소했다. */
		OAUTH_CANCELED,

		/** 제공자 인증 또는 회원 처리에 실패했다. */
		OAUTH_FAILED

	}

}
