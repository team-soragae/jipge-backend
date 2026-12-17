package com.soragae.jipge.domain.auth.oauth2;

import java.io.IOException;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.util.WebUtils;

import com.soragae.jipge.global.config.FrontendProperties;

import jakarta.servlet.SessionCookieConfig;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * 소셜 로그인 콜백 처리를 마치고 브라우저를 프론트엔드 화면으로 보낸다.
 *
 * <p>로그인 과정에서만 쓴 HTTP 세션(인증 요청의 state·nonce·PKCE 값, 돌아갈 경로, 제공자 토큰)을 무효화한다. 로그인
 * 상태는 세션이 아니라 JWT 쿠키(#9)로 유지하므로, 세션을 남겨 둘 이유가 없고 제공자 토큰을 서버 메모리에 남기지 않기
 * 위해서다. 무효화해도 브라우저의 세션 쿠키는 남으므로 함께 지운다.
 */
@Component
public class LoginRedirector {

	private static final String DEFAULT_SESSION_COOKIE = "JSESSIONID";

	private final FrontendProperties frontendProperties;

	public LoginRedirector(FrontendProperties frontendProperties) {
		this.frontendProperties = frontendProperties;
	}

	/**
	 * 로그인 세션과 세션 쿠키를 정리하고 프론트엔드 화면으로 302 리다이렉트한다.
	 *
	 * @param path {@code /}로 시작하는 프론트엔드 화면 경로(쿼리 포함 가능)
	 */
	public void redirect(HttpServletRequest request, HttpServletResponse response, String path) throws IOException {
		HttpSession session = request.getSession(false);
		if (session != null) {
			session.invalidate();
		}
		clearSessionCookie(request, response);
		response.sendRedirect(this.frontendProperties.urlOf(path));
	}

	/** 요청에 세션 쿠키가 있으면 같은 이름·경로로 {@code Max-Age=0}을 보내 지운다. */
	private static void clearSessionCookie(HttpServletRequest request, HttpServletResponse response) {
		SessionCookieConfig config = request.getServletContext().getSessionCookieConfig();
		String name = (config.getName() != null) ? config.getName() : DEFAULT_SESSION_COOKIE;
		if (WebUtils.getCookie(request, name) == null) {
			return;
		}
		String path = (config.getPath() != null) ? config.getPath()
				: (request.getContextPath().isEmpty() ? "/" : request.getContextPath());
		ResponseCookie cookie = ResponseCookie.from(name, "")
			.path(path)
			.maxAge(0)
			.httpOnly(true)
			.secure(request.isSecure())
			.sameSite("Lax")
			.build();
		response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
	}

}
