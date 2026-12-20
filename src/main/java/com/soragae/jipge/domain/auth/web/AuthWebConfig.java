package com.soragae.jipge.domain.auth.web;

import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.soragae.jipge.domain.auth.token.SessionTokenService;

/**
 * {@link CurrentMember} 파라미터 처리를 Spring MVC에 등록한다.
 *
 * <p>웹 계층 슬라이스 테스트({@code @WebMvcTest})는 이 설정은 불러오지만 인증 빈은 만들지 않는다. 그래서 인증 빈이 모두
 * 있을 때만 등록하며, 없으면 {@link CurrentMember} 파라미터를 쓸 수 없을 뿐 다른 동작은 그대로다.
 */
@Configuration(proxyBeanMethods = false)
public class AuthWebConfig implements WebMvcConfigurer {

	private final ObjectProvider<AuthCookies> authCookies;

	private final ObjectProvider<SessionTokenService> sessionTokenService;

	public AuthWebConfig(ObjectProvider<AuthCookies> authCookies,
			ObjectProvider<SessionTokenService> sessionTokenService) {
		this.authCookies = authCookies;
		this.sessionTokenService = sessionTokenService;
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
