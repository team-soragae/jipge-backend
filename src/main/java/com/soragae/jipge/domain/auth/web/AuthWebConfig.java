package com.soragae.jipge.domain.auth.web;

import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.soragae.jipge.domain.auth.internal.ServiceTokenInterceptor;
import com.soragae.jipge.domain.auth.internal.ServiceTokenVerifier;
import com.soragae.jipge.domain.auth.token.SessionTokenService;

/**
 * {@link CurrentMember} 파라미터 처리와 내부 API 서비스 토큰 검사를 Spring MVC에 등록한다.
 *
 * <p>웹 계층 슬라이스 테스트({@code @WebMvcTest})는 이 설정은 불러오지만 인증 빈은 만들지 않는다. 그래서 인증 빈이 모두
 * 있을 때만 등록하며, 없으면 {@link CurrentMember} 파라미터를 쓸 수 없을 뿐 다른 동작은 그대로다.
 */
@Configuration(proxyBeanMethods = false)
public class AuthWebConfig implements WebMvcConfigurer {

	private final ObjectProvider<AuthCookies> authCookies;

	private final ObjectProvider<SessionTokenService> sessionTokenService;

	private final ObjectProvider<ServiceTokenVerifier> serviceTokenVerifier;

	public AuthWebConfig(ObjectProvider<AuthCookies> authCookies,
			ObjectProvider<SessionTokenService> sessionTokenService,
			ObjectProvider<ServiceTokenVerifier> serviceTokenVerifier) {
		this.authCookies = authCookies;
		this.sessionTokenService = sessionTokenService;
		this.serviceTokenVerifier = serviceTokenVerifier;
	}

	/** JWK Set은 공개키라 토큰 없이 연다(API 명세). */
	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		ServiceTokenVerifier verifier = this.serviceTokenVerifier.getIfAvailable();
		if (verifier != null) {
			registry.addInterceptor(new ServiceTokenInterceptor(verifier))
				.addPathPatterns("/internal/**")
				.excludePathPatterns("/internal/v1/jwks");
		}
	}

	@Override
	public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
		AuthCookies cookies = this.authCookies.getIfAvailable();
		SessionTokenService tokens = this.sessionTokenService.getIfAvailable();
		if (cookies != null && tokens != null) {
			resolvers.add(new CurrentMemberArgumentResolver(cookies, tokens));
		}
	}

}
