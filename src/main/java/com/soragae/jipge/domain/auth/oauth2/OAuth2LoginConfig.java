package com.soragae.jipge.domain.auth.oauth2;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.oauth2.client.OAuth2LoginConfigurer;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;

import com.soragae.jipge.global.config.FrontendProperties;

/**
 * 소셜 로그인(OAuth2 + OIDC) 경로와 처리 순서를 API 명세에 맞춘다(D-07).
 *
 * <pre>
 * GET {@value #AUTHORIZATION_BASE_URI}/google?returnTo=/경로   → 302 구글 로그인
 * GET {@value #CALLBACK_BASE_URI}/google?code=...&amp;state=... → 회원 확인·자동 가입 → 302 프론트엔드 화면
 * </pre>
 *
 * <p>이 빈은 Spring Security 7이 같은 타입의 {@code HttpSecurity#oauth2Login}에 자동으로 적용한다
 * ({@link com.soragae.jipge.global.config.SecurityConfig} 참고). 제공자 등록 정보(client id·secret, 콜백 주소)는
 * {@code spring.security.oauth2.client.registration.*} 설정에 둔다.
 *
 * <p>서버 세션을 쓰지 않는다. 로그인 과정의 인증 요청은 암호화한 쿠키에 두고({@link LoginRequestCookieRepository}),
 * 제공자가 발급한 토큰은 로그인 후 쓰지 않으므로 저장하지 않는다({@link DiscardingAuthorizedClientRepository}).
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(FrontendProperties.class)
public class OAuth2LoginConfig {

	/** 소셜 로그인 시작 경로. 뒤에 제공자 등록 ID({@code google})가 붙는다. */
	public static final String AUTHORIZATION_BASE_URI = "/api/v1/auth/oauth2";

	/** 제공자 콜백 경로. 뒤에 제공자 등록 ID가 붙으며, 제공자 콘솔에 등록한 리디렉션 URI와 같아야 한다. */
	public static final String CALLBACK_BASE_URI = AUTHORIZATION_BASE_URI + "/callback";

	@Bean
	public ReturnToAuthorizationRequestResolver returnToAuthorizationRequestResolver(
			ClientRegistrationRepository clientRegistrationRepository) {
		return new ReturnToAuthorizationRequestResolver(clientRegistrationRepository, AUTHORIZATION_BASE_URI);
	}

	@Bean
	public Customizer<OAuth2LoginConfigurer<HttpSecurity>> oauth2LoginCustomizer(
			ReturnToAuthorizationRequestResolver authorizationRequestResolver,
			LoginRequestCookieRepository authorizationRequestRepository, MemberOidcUserService oidcUserService,
			OAuth2LoginSuccessHandler successHandler, OAuth2LoginFailureHandler failureHandler) {
		return (oauth2Login) -> oauth2Login
			// 로그인 화면은 프론트엔드에 있다. 지정하지 않으면 Security가 /login에 기본 로그인 화면을 만든다.
			.loginPage(AUTHORIZATION_BASE_URI + "/google")
			.authorizationEndpoint((authorization) -> authorization.baseUri(AUTHORIZATION_BASE_URI)
				.authorizationRequestResolver(authorizationRequestResolver)
				.authorizationRequestRepository(authorizationRequestRepository))
			.redirectionEndpoint((redirection) -> redirection.baseUri(CALLBACK_BASE_URI + "/*"))
			.authorizedClientRepository(new DiscardingAuthorizedClientRepository())
			.userInfoEndpoint((userInfo) -> userInfo.oidcUserService(oidcUserService))
			.successHandler(successHandler)
			.failureHandler(failureHandler);
	}

}
