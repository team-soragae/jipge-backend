package com.soragae.jipge.global.config;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * CORS 설정값({@code jipge.cors}). 허용 출처는 환경 변수 {@code CORS_ALLOWED_ORIGINS}에 쉼표로 구분해 넣는다.
 *
 * <p>값이 잘못되면 브라우저 요청이 모두 막히는데 원인을 찾기 어려우므로, 서버 시작 시점에 바로 실패하게 한다.
 *
 * @param allowedOrigins 허용 출처(프로토콜 + 호스트 + 포트) 목록. 인증 정보(쿠키)를 허용하므로 {@code *}는 쓸 수 없다.
 *        브라우저가 보내는 {@code Origin}과 글자 그대로 비교하므로 경로나 끝의 {@code /}가 있으면 안 된다.
 */
@ConfigurationProperties("jipge.cors")
public record CorsProperties(List<String> allowedOrigins) {

	public CorsProperties {
		if (allowedOrigins == null || allowedOrigins.isEmpty()) {
			throw new IllegalArgumentException("jipge.cors.allowed-origins must not be empty");
		}
		if (allowedOrigins.contains("*")) {
			throw new IllegalArgumentException(
					"jipge.cors.allowed-origins must not contain '*' because credentials are allowed");
		}
		for (String origin : allowedOrigins) {
			if (!FrontendProperties.ORIGIN.matcher(origin).matches()) {
				throw new IllegalArgumentException("jipge.cors.allowed-origins must be origins like "
						+ "http://localhost:3000 without a path or trailing slash: " + origin);
			}
		}
		allowedOrigins = List.copyOf(allowedOrigins);
	}

}
