package com.soragae.jipge.domain.auth.oauth2;

import java.io.IOException;

import org.springframework.stereotype.Component;

import com.soragae.jipge.global.config.FrontendProperties;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 소셜 로그인 콜백 처리를 마치고 브라우저를 프론트엔드 화면으로 보낸다.
 *
 * <p>로그인 과정의 상태는 서버 세션이 아니라 암호화한 쿠키에 두고({@link LoginRequestCookieRepository}), 로그인 상태는
 * JWT 쿠키(#9)로 유지하므로 여기서 정리할 서버 상태가 없다. 로그인 결과에 맞는 화면 주소를 만드는 일만 한다.
 */
@Component
public class LoginRedirector {

	private final FrontendProperties frontendProperties;

	public LoginRedirector(FrontendProperties frontendProperties) {
		this.frontendProperties = frontendProperties;
	}

	/**
	 * 프론트엔드 화면으로 302 리다이렉트한다.
	 *
	 * @param path {@code /}로 시작하는 프론트엔드 화면 경로(쿼리 포함 가능)
	 */
	public void redirect(HttpServletRequest request, HttpServletResponse response, String path) throws IOException {
		response.sendRedirect(this.frontendProperties.urlOf(path));
	}

}
