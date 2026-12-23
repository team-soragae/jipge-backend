package com.soragae.jipge.global.config;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import com.soragae.jipge.global.logging.RequestIds;

/**
 * 프론트엔드(다른 출처)의 브라우저 요청을 허용하는 CORS 설정.
 *
 * <ul>
 *   <li>{@code X-Request-ID}를 노출 헤더로 등록해 프론트엔드가 응답의 요청 ID를 읽을 수 있게 한다.</li>
 *   <li>소셜 로그인 후 쿠키(Refresh Token 등)를 주고받을 수 있도록 인증 정보를 허용한다.</li>
 *   <li>{@code addCorsMappings}(MVC 단계)를 쓰면 Spring Security가 OPTIONS 사전 요청을 먼저 401로 막을 수 있어,
 *       Security보다 앞선 필터로 처리한다. 사전 요청은 이 필터에서 응답이 끝나므로 Security의 CORS는 끈다
 *       ({@link SecurityConfig} 참고).</li>
 *   <li>허용되지 않은 출처의 403 응답은 브라우저 스크립트가 본문을 읽을 수 없으므로 공통 오류 형식으로 바꾸지 않는다.</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(CorsProperties.class)
public class CorsConfig {

	/** 요청 추적 필터 다음, Spring Security(-100)보다 앞. CORS로 거부된 요청의 로그에도 요청 ID가 남는다. */
	static final int FILTER_ORDER = Ordered.HIGHEST_PRECEDENCE + 10;

	/** CSRF 이중 제출 헤더(API 명세 "CSRF"). */
	private static final String CSRF_HEADER = "X-CSRF-Token";

	private static final Duration PREFLIGHT_MAX_AGE = Duration.ofHours(1);

	@Bean
	public CorsConfigurationSource corsConfigurationSource(CorsProperties properties) {
		CorsConfiguration configuration = new CorsConfiguration();
		configuration.setAllowedOrigins(properties.allowedOrigins());
		configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
		configuration.setAllowedHeaders(
				List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE, RequestIds.HEADER, CSRF_HEADER));
		configuration.setExposedHeaders(List.of(RequestIds.HEADER));
		configuration.setAllowCredentials(true);
		configuration.setMaxAge(PREFLIGHT_MAX_AGE);

		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/**", configuration);
		return source;
	}

	@Bean
	public FilterRegistrationBean<CorsFilter> corsFilter(CorsConfigurationSource corsConfigurationSource) {
		FilterRegistrationBean<CorsFilter> registration = new FilterRegistrationBean<>(
				new CorsFilter(corsConfigurationSource));
		registration.setOrder(FILTER_ORDER);
		return registration;
	}

}
