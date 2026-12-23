package com.soragae.jipge.domain.auth.web;

import java.util.Set;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.CsrfConfigurer;
import org.springframework.security.config.annotation.web.configurers.ExceptionHandlingConfigurer;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

import com.soragae.jipge.domain.auth.token.AuthProperties;
import com.soragae.jipge.global.exception.CommonErrorCode;
import com.soragae.jipge.global.response.ErrorResponseWriter;

import jakarta.servlet.http.HttpServletRequest;

/**
 * CSRF 이중 제출 검사(API 명세 "CSRF", NFR-002). 바꾸는 요청(POST·PUT·PATCH·DELETE)은 {@value #COOKIE} 쿠키와 같은 값을
 * {@value #HEADER} 헤더로 보내야 한다. 다른 사이트는 쿠키를 읽을 수 없어 헤더를 채우지 못한다.
 *
 * <ul>
 *   <li>프론트엔드가 값을 읽어 헤더에 넣어야 하므로 이 쿠키만 {@code HttpOnly}가 아니다. FastAPI도 같은 쿠키와 헤더를
 *       비교하므로 쿠키 값을 그대로 보낸다(Security 기본값인 XOR 변환을 쓰지 않는다).</li>
 *   <li>내부 API({@code /internal})는 브라우저가 호출하지 않고 쿠키로 인증하지도 않으므로 검사하지 않는다.</li>
 *   <li>구글로 로그인하면 Security가 쿠키를 지운다. 프론트엔드는 화면을 처음 열 때 {@code GET /api/v1/auth/csrf}로 받는다.</li>
 * </ul>
 *
 * <p>Spring Security 7은 {@code Customizer<...Configurer<HttpSecurity>>} 빈을 {@code HttpSecurity}에 자동으로 적용한다.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(CsrfConfig.CsrfProperties.class)
public class CsrfConfig {

	static final String COOKIE = "XSRF-TOKEN";

	static final String HEADER = "X-CSRF-Token";

	private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

	@Bean
	public Customizer<CsrfConfigurer<HttpSecurity>> csrfCustomizer(CsrfProperties csrfProperties,
			AuthProperties authProperties) {
		CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
		repository.setCookieName(COOKIE);
		repository.setHeaderName(HEADER);
		repository.setCookiePath("/");
		// Nginx가 HTTPS를 끝내면 서버에는 HTTP로 보이므로, 요청이 아니라 설정값으로 Secure를 정한다.
		repository.setCookieCustomizer(
				(cookie) -> cookie.secure(authProperties.cookie().secure()).sameSite("Lax"));
		return (csrf) -> csrf.csrfTokenRepository(repository)
			.csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
			.requireCsrfProtectionMatcher((request) -> csrfProperties.enforced() && requiresToken(request));
	}

	private static boolean requiresToken(HttpServletRequest request) {
		String path = request.getRequestURI().substring(request.getContextPath().length());
		return !SAFE_METHODS.contains(request.getMethod()) && !path.startsWith("/internal/");
	}

	@Bean
	public Customizer<ExceptionHandlingConfigurer<HttpSecurity>> accessDeniedCustomizer(ErrorResponseWriter writer) {
		return (handling) -> handling
			.accessDeniedHandler((request, response, exception) -> writer.write(request, response,
					(exception instanceof CsrfException) ? CommonErrorCode.CSRF_INVALID
							: CommonErrorCode.FORBIDDEN_RESOURCE));
	}

	/**
	 * CSRF 검사 설정.
	 *
	 * @param enforced 검사할지. 기본은 켜짐이며, 프론트엔드가 토큰을 보내기 전까지 local 프로필에서만 끈다.
	 */
	@ConfigurationProperties("jipge.csrf")
	public record CsrfProperties(boolean enforced) {

	}

}
