package com.soragae.jipge.global.config;

import java.util.regex.Pattern;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 프론트엔드 주소 설정값({@code jipge.frontend}). 서버가 브라우저를 프론트엔드 화면으로 리다이렉트할 때(소셜 로그인 후 등)
 * 경로 앞에 붙인다.
 *
 * <p>운영 환경은 Nginx가 한 도메인에서 프론트엔드와 {@code /api}를 함께 제공하므로 비워 두고 상대 경로로 이동한다.
 * 로컬 개발은 프론트엔드(Vite)와 서버의 포트가 달라 {@code http://localhost:5173}처럼 전체 주소를 넣는다.
 *
 * <p>값이 잘못되면 로그인 후 엉뚱한 주소로 이동하는데 원인을 찾기 어려우므로, 서버 시작 시점에 바로 실패하게 한다.
 *
 * @param baseUrl 프로토콜 + 호스트 + 포트. 경로와 끝의 {@code /}는 붙이지 않는다. 비어 있으면 상대 경로로 이동한다.
 */
@ConfigurationProperties("jipge.frontend")
public record FrontendProperties(String baseUrl) {

	/** 경로와 끝의 {@code /}가 없는 출처(프로토콜 + 호스트 + 포트). */
	static final Pattern ORIGIN = Pattern.compile("https?://[^/?#\\s]+");

	public FrontendProperties {
		if (baseUrl == null) {
			baseUrl = "";
		}
		if (!baseUrl.isEmpty() && !ORIGIN.matcher(baseUrl).matches()) {
			throw new IllegalArgumentException(
					"jipge.frontend.base-url must be empty or an origin like http://localhost:5173 without a path");
		}
	}

	/**
	 * 프론트엔드 화면 경로를 리다이렉트 주소로 바꾼다.
	 *
	 * @param path {@code /}로 시작하는 화면 경로
	 * @return 운영 환경이면 경로 그대로, 로컬 개발이면 프론트엔드 주소를 붙인 전체 주소
	 */
	public String urlOf(String path) {
		return this.baseUrl + path;
	}

}
