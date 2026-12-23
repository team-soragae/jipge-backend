package com.soragae.jipge.global.config;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.CsrfConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;

/**
 * Spring Security 공통 설정.
 *
 * <p>인증은 Spring이 발급하는 JWT 쿠키로 하므로(D-08) Security의 세션 기반 기본 기능은 끄고 필요한 것만 연결한다.
 * <ul>
 *   <li>로그인·권한은 필터가 아니라 Controller의 {@code CurrentMember} 파라미터가 확인하므로 여기서는 모든 요청을 허용한다.
 *       만료된 세션 쿠키가 재발급·로그아웃 요청에도 실려 와서 필터에서 일괄 거부할 수 없기 때문이다.</li>
 *   <li>CSRF 검사는 회원 인증 도메인이 {@code Customizer<CsrfConfigurer<HttpSecurity>>} 빈으로 제공한다. 이 빈이 없는
 *       웹 계층 슬라이스 테스트에서는 명세와 다른 Security 기본 검사(세션 토큰 방식)가 켜지지 않게 끈다.</li>
 *   <li>인증 결과({@code SecurityContext})를 HTTP 세션에 저장하지 않고 요청 안에서만 쓴다. 세션에 저장하면
 *       {@code JSESSIONID}만으로 로그인 상태가 유지되어 JWT 쿠키와 별개의 인증 수단이 생기기 때문이다.</li>
 *   <li>HTTP 세션을 만들지 않는다(STATELESS). 소셜 로그인 과정의 상태도 암호화한 쿠키에 두므로 서버에 세션이 쌓이지
 *       않는다.</li>
 *   <li>기본 로그인 화면, HTTP Basic, 로그아웃 엔드포인트, 요청 저장(로그인 후 원래 요청 재실행)은 쓰지 않는다.
 *       로그인 후 이동할 화면은 소셜 로그인 처리에서 {@code returnTo}로 정한다.</li>
 *   <li>CORS는 Security보다 앞선 필터({@link CorsConfig})가 처리한다. Spring Security 7은 CORS 설정 빈이 있으면
 *       {@code http.cors()}를 자동으로 적용하는데, 이 필터가 사전 요청(OPTIONS)까지 이미 처리하므로 Security 쪽은 끈다.</li>
 * </ul>
 *
 * <p>소셜 로그인 설정은 회원 인증 도메인이 {@code Customizer<OAuth2LoginConfigurer<HttpSecurity>>} 빈으로 제공하며,
 * Spring Security 7이 같은 타입의 {@code HttpSecurity} 메서드({@code oauth2Login})에 자동으로 적용한다. 그래서 공통
 * 설정은 도메인 코드에 의존하지 않고, 웹 계층 슬라이스 테스트처럼 해당 빈이 없으면 소셜 로그인 없이 동작한다.
 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

	@Bean
	public SecurityFilterChain securityFilterChain(HttpSecurity http,
			ObjectProvider<Customizer<CsrfConfigurer<HttpSecurity>>> csrfCustomizer) {
		if (csrfCustomizer.getIfAvailable() == null) {
			http.csrf(AbstractHttpConfigurer::disable);
		}
		http.cors(AbstractHttpConfigurer::disable)
			.httpBasic(AbstractHttpConfigurer::disable)
			.formLogin(AbstractHttpConfigurer::disable)
			.logout(AbstractHttpConfigurer::disable)
			.requestCache(AbstractHttpConfigurer::disable)
			.sessionManagement((session) -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.securityContext((context) -> context
				.securityContextRepository(new RequestAttributeSecurityContextRepository()))
			.authorizeHttpRequests((authorize) -> authorize.anyRequest().permitAll());
		return http.build();
	}

}
